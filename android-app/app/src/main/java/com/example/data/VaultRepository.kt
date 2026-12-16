package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class UnlockedSession(
    val pin: String,
    val keyPair: VaultKeyPair,
    val repoConfig: VaultRepoConfig
)

data class NewItemReplyEvent(
    val kind: String,
    val itemId: String,
    val reply: ItemReply
)

data class NewItemReactionEvent(
    val kind: String,
    val itemId: String,
    val emoji: String,
    val author: String,
    val key: String
)

data class SyncDiffResult(
    val state: SharedVaultState,
    val stateSha: String?,
    val newReactionsFromPartner: List<ReactionItem>,
    val newMessagesFromPartner: List<MessageItem>,
    val newPhotosFromPartner: List<PhotoItem>,
    val newItemRepliesFromPartner: List<NewItemReplyEvent> = emptyList(),
    val newItemReactionsFromPartner: List<NewItemReactionEvent> = emptyList(),
    val newestReactionForBurst: ReactionItem?
)

class VaultRepository(
    context: Context,
    val prefsStore: DevicePreferencesStore = DevicePreferencesStore(context),
    val photoCache: PhotoCacheStore = PhotoCacheStore(context),
    private val github: GitHubVaultClient = GitHubVaultClient()
) {
    val telemetry: VaultTelemetryClient = VaultTelemetryClient(context, prefsStore, github)
    val otaManager: WebOtaManager = WebOtaManager(context, github)

    companion object {
        const val STATE_PATH = "vault/state.json"

        fun collectAllReplyIds(state: SharedVaultState): Set<String> {
            val out = LinkedHashSet<String>()
            state.messages.forEach { m -> m.replies.forEach { out.add(it.id) } }
            state.photos.forEach { p -> p.replies.forEach { out.add(it.id) } }
            return out
        }

        fun collectAllItemReactionKeys(state: SharedVaultState): Set<String> {
            val out = LinkedHashSet<String>()
            state.messages.forEach { m ->
                m.reactions.forEach { (emoji, authors) ->
                    authors.forEach { author ->
                        out.add("${m.id}|$emoji|${author.trim().lowercase(java.util.Locale.ROOT)}")
                    }
                }
            }
            state.photos.forEach { p ->
                p.reactions.forEach { (emoji, authors) ->
                    authors.forEach { author ->
                        out.add("${p.id}|$emoji|${author.trim().lowercase(java.util.Locale.ROOT)}")
                    }
                }
            }
            return out
        }
    }

    suspend fun unlockWithPin(pin: String): UnlockedSession = withContext(Dispatchers.Default) {
        val cleanPin = pin.trim()
        if (cleanPin.isEmpty()) throw SecurityException("Ingresa tu clave secreta.")
        val keys = CryptoVault.deriveKeys(cleanPin)
        val prefs = prefsStore.getSnapshot()
        val configJson = prefs.customEncryptedConfigJson.ifBlank {
            otaManager.readOtaEncryptedConfigJson().orEmpty().ifBlank {
                CryptoVault.DEFAULT_ENCRYPTED_VAULT_CONFIG_JSON
            }
        }
        val envelope = EncryptedEnvelope.fromJsonString(configJson)
        val decryptedCfgJson = CryptoVault.decryptJsonString(envelope, keys)
        val parsedCfg = VaultRepoConfig.fromJsonString(decryptedCfgJson)
        val secretToken = GitHubVaultClient.configuredSecretToken()
        val effectiveCfg = if (parsedCfg.token.isBlank() && secretToken != null) {
            parsedCfg.copy(token = secretToken)
        } else {
            parsedCfg
        }
        UnlockedSession(pin = cleanPin, keyPair = keys, repoConfig = effectiveCfg)
    }

    suspend fun loadCachedLocalState(keyPair: VaultKeyPair): SharedVaultState? = withContext(Dispatchers.Default) {
        val prefs = prefsStore.getSnapshot()
        if (prefs.cachedEncryptedStateEnvelope.isBlank()) return@withContext null
        try {
            val env = EncryptedEnvelope.fromJsonString(prefs.cachedEncryptedStateEnvelope)
            val json = CryptoVault.decryptJsonString(env, keyPair)
            SharedVaultState.fromJsonString(json)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchAndDiffRemoteState(
        session: UnlockedSession,
        localState: SharedVaultState,
        isBackgroundCheck: Boolean
    ): SyncDiffResult = withContext(Dispatchers.IO) {
        val prefs = prefsStore.getSnapshot()
        val file = github.getFile(session.repoConfig, STATE_PATH)
        diffFromRemoteFile(session, localState, prefs, file, isBackgroundCheck)
    }

    suspend fun fetchAndDiffRemoteStateIfModified(
        session: UnlockedSession,
        localState: SharedVaultState
    ): SyncDiffResult? = withContext(Dispatchers.IO) {
        val prefs = prefsStore.getSnapshot()
        if (!prefs.hasNotificationBaseline || prefs.lastStateEtag.isBlank()) {
            return@withContext fetchAndDiffRemoteState(session, localState, isBackgroundCheck = true)
        }
        when (val cond = github.getFileIfModified(session.repoConfig, STATE_PATH, prefs.lastStateEtag)) {
            is GitHubConditionalResult.NotModified -> null
            is GitHubConditionalResult.NotFound ->
                diffFromRemoteFile(session, localState, prefs, null, isBackgroundCheck = true)
            is GitHubConditionalResult.Modified ->
                diffFromRemoteFile(session, localState, prefs, cond.file, isBackgroundCheck = true)
        }
    }

    private suspend fun diffFromRemoteFile(
        session: UnlockedSession,
        localState: SharedVaultState,
        prefs: DevicePrefs,
        file: GitHubFileResult?,
        isBackgroundCheck: Boolean
    ): SyncDiffResult {
        val merged: SharedVaultState
        val newSha: String?

        if (file == null) {
            val initialState = localState.copy(lastActivityAt = VaultStateUtils.nowIsoUtc())
            val env = CryptoVault.encryptJsonString(initialState.toJsonString(), session.keyPair)
            newSha = github.putFile(
                cfg = session.repoConfig,
                path = STATE_PATH,
                contentString = env.toJsonString(),
                commitMessage = "Inicializar rincón cifrado"
            )
            merged = initialState
            prefsStore.setCachedEncryptedStateEnvelope(env.toJsonString())
        } else {
            if (file.etag.isNotBlank()) {
                prefsStore.setLastStateEtag(file.etag)
            }
            newSha = file.sha
            val env = EncryptedEnvelope.fromJsonString(file.text)
            val remoteJson = CryptoVault.decryptJsonString(env, session.keyPair)
            val remoteState = SharedVaultState.fromJsonString(remoteJson)
            merged = VaultStateUtils.mergeStates(localState, remoteState)
            prefsStore.setCachedEncryptedStateEnvelope(file.text)
        }

        val myName = prefs.authorName.trim()
        fun isFromPartner(author: String): Boolean {
            if (myName.isEmpty()) return true
            return !author.trim().equals(myName, ignoreCase = true)
        }

        val newReactions: List<ReactionItem>
        val newMessages: List<MessageItem>
        val newPhotos: List<PhotoItem>
        val newItemReplies = mutableListOf<NewItemReplyEvent>()
        val newItemReactions = mutableListOf<NewItemReactionEvent>()

        if (!prefs.hasNotificationBaseline) {
            // First sync on this device: establish baseline without firing old notifications
            newReactions = emptyList()
            newMessages = emptyList()
            newPhotos = emptyList()
        } else {
            newReactions = merged.reactions.filter { r ->
                !prefs.seenReactionIds.contains(r.id) && isFromPartner(r.author)
            }
            newMessages = merged.messages.filter { m ->
                !prefs.seenMessageIds.contains(m.id) && isFromPartner(m.author)
            }
            newPhotos = merged.photos.filter { p ->
                !prefs.seenPhotoIds.contains(p.id) && isFromPartner(p.author)
            }

            // Detect new partner replies & reactions on messages and photos
            merged.messages.forEach { m ->
                m.replies.forEach { rep ->
                    if (!prefs.seenReplyIds.contains(rep.id) && isFromPartner(rep.author)) {
                        newItemReplies.add(NewItemReplyEvent(kind = "message", itemId = m.id, reply = rep))
                    }
                }
                m.reactions.forEach { (emoji, authors) ->
                    authors.forEach { author ->
                        val key = "${m.id}|$emoji|${author.trim().lowercase(java.util.Locale.ROOT)}"
                        if (!prefs.seenItemReactionKeys.contains(key) && isFromPartner(author)) {
                            newItemReactions.add(
                                NewItemReactionEvent(
                                    kind = "message",
                                    itemId = m.id,
                                    emoji = emoji,
                                    author = author,
                                    key = key
                                )
                            )
                        }
                    }
                }
            }
            merged.photos.forEach { p ->
                p.replies.forEach { rep ->
                    if (!prefs.seenReplyIds.contains(rep.id) && isFromPartner(rep.author)) {
                        newItemReplies.add(NewItemReplyEvent(kind = "photo", itemId = p.id, reply = rep))
                    }
                }
                p.reactions.forEach { (emoji, authors) ->
                    authors.forEach { author ->
                        val key = "${p.id}|$emoji|${author.trim().lowercase(java.util.Locale.ROOT)}"
                        if (!prefs.seenItemReactionKeys.contains(key) && isFromPartner(author)) {
                            newItemReactions.add(
                                NewItemReactionEvent(
                                    kind = "photo",
                                    itemId = p.id,
                                    emoji = emoji,
                                    author = author,
                                    key = key
                                )
                            )
                        }
                    }
                }
            }
        }

        val newestReaction = merged.reactions.firstOrNull()
        val shouldBurst = newestReaction != null &&
            prefs.lastSeenReactionId.isNotEmpty() &&
            newestReaction.id != prefs.lastSeenReactionId &&
            !isBackgroundCheck

        val allReactionIds = prefs.seenReactionIds + merged.reactions.map { it.id }
        val allMessageIds = prefs.seenMessageIds + merged.messages.map { it.id }
        val allPhotoIds = prefs.seenPhotoIds + merged.photos.map { it.id }
        val allReplyIds = prefs.seenReplyIds + collectAllReplyIds(merged)
        val allItemReactionKeys = prefs.seenItemReactionKeys + collectAllItemReactionKeys(merged)

        prefsStore.updateSeenIds(
            reactionIds = allReactionIds,
            messageIds = allMessageIds,
            photoIds = allPhotoIds,
            lastSeenReactionId = newestReaction?.id ?: prefs.lastSeenReactionId,
            replyIds = allReplyIds,
            itemReactionKeys = allItemReactionKeys
        )

        return SyncDiffResult(
            state = merged,
            stateSha = newSha,
            newReactionsFromPartner = newReactions,
            newMessagesFromPartner = newMessages,
            newPhotosFromPartner = newPhotos,
            newItemRepliesFromPartner = newItemReplies,
            newItemReactionsFromPartner = newItemReactions,
            newestReactionForBurst = if (shouldBurst) newestReaction else null
        )
    }

    suspend fun mutateSharedState(
        session: UnlockedSession,
        localState: SharedVaultState,
        currentSha: String?,
        commitLabel: String,
        mutator: (SharedVaultState) -> SharedVaultState
    ): Pair<SharedVaultState, String?> = withContext(Dispatchers.IO) {
        var sha = currentSha
        var lastError: Exception? = null

        repeat(2) { attempt ->
            try {
                val latestFile = github.getFile(session.repoConfig, STATE_PATH)
                val baseState = if (latestFile != null) {
                    sha = latestFile.sha
                    val env = EncryptedEnvelope.fromJsonString(latestFile.text)
                    val remoteState = SharedVaultState.fromJsonString(
                        CryptoVault.decryptJsonString(env, session.keyPair)
                    )
                    VaultStateUtils.mergeStates(localState, remoteState)
                } else {
                    localState
                }

                val updated = mutator(baseState)
                val encryptedEnvelope = CryptoVault.encryptJsonString(updated.toJsonString(), session.keyPair)
                val envelopeJson = encryptedEnvelope.toJsonString()
                val returnedSha = github.putFile(
                    cfg = session.repoConfig,
                    path = STATE_PATH,
                    contentString = envelopeJson,
                    commitMessage = commitLabel,
                    sha = sha
                )

                prefsStore.setCachedEncryptedStateEnvelope(envelopeJson)
                val prefs = prefsStore.getSnapshot()
                prefsStore.updateSeenIds(
                    reactionIds = prefs.seenReactionIds + updated.reactions.map { it.id },
                    messageIds = prefs.seenMessageIds + updated.messages.map { it.id },
                    photoIds = prefs.seenPhotoIds + updated.photos.map { it.id },
                    lastSeenReactionId = updated.reactions.firstOrNull()?.id ?: prefs.lastSeenReactionId,
                    replyIds = prefs.seenReplyIds + collectAllReplyIds(updated),
                    itemReactionKeys = prefs.seenItemReactionKeys + collectAllItemReactionKeys(updated)
                )
                return@withContext updated to (returnedSha ?: sha)
            } catch (e: GitHubConflictException) {
                lastError = e
                if (attempt == 1) throw e
            }
        }
        throw (lastError ?: IllegalStateException("No se pudo guardar el estado."))
    }

    suspend fun loadOrFetchPhotoFile(
        session: UnlockedSession,
        photo: PhotoItem
    ): File? = withContext(Dispatchers.IO) {
        photoCache.getCachedPhotoFile(photo.id)?.let { return@withContext it }
        if (photo.filePath.isBlank()) return@withContext null
        val file = github.getFile(session.repoConfig, photo.filePath) ?: return@withContext null
        val env = EncryptedEnvelope.fromJsonString(file.text)
        val decryptedJson = CryptoVault.decryptJsonString(env, session.keyPair)
        val obj = JSONObject(decryptedJson)
        val dataUrl = obj.optString("dataUrl", "")
        if (dataUrl.isEmpty()) return@withContext null
        photoCache.savePhotoFromDataUrl(photo.id, dataUrl)
    }

    suspend fun uploadEncryptedPhoto(
        session: UnlockedSession,
        photoId: String,
        dataUrl: String
    ): String = withContext(Dispatchers.IO) {
        val filePath = "vault/photos/$photoId.json"
        val payload = JSONObject().apply {
            put("id", photoId)
            put("dataUrl", dataUrl)
        }.toString()
        val encrypted = CryptoVault.encryptJsonString(payload, session.keyPair)
        github.putFile(
            cfg = session.repoConfig,
            path = filePath,
            contentString = encrypted.toJsonString(),
            commitMessage = "Subir foto cifrada"
        )
        photoCache.savePhotoFromDataUrl(photoId, dataUrl)
        filePath
    }

    suspend fun deleteEncryptedPhotoFile(session: UnlockedSession, photo: PhotoItem) = withContext(Dispatchers.IO) {
        photoCache.deleteCachedPhoto(photo.id)
        if (photo.filePath.isBlank()) return@withContext
        val remote = github.getFile(session.repoConfig, photo.filePath)
        if (remote != null && remote.sha.isNotEmpty()) {
            github.deleteFile(
                cfg = session.repoConfig,
                path = photo.filePath,
                sha = remote.sha,
                commitMessage = "Eliminar foto cifrada"
            )
        }
    }

    suspend fun renewGithubToken(
        session: UnlockedSession,
        newToken: String
    ): UnlockedSession = withContext(Dispatchers.IO) {
        val nextCfg = session.repoConfig.copy(token = newToken.trim())
        val env = CryptoVault.encryptJsonString(nextCfg.toJsonString(), session.keyPair)
        val envJson = env.toJsonString()
        val jsBody = "// Configuración sincronizada cifrada extremo a extremo (PBKDF2-HMAC-SHA256)\n" +
            "window.ENCRYPTED_VAULT_CONFIG = $envJson;\n"

        val mainVault = github.getFile(nextCfg, "vault-config.js", branchOverride = "main")
        github.putFile(
            cfg = nextCfg,
            path = "vault-config.js",
            contentString = jsBody,
            commitMessage = "Renovar configuración cifrada",
            sha = mainVault?.sha,
            branchOverride = "main"
        )
        prefsStore.setCustomEncryptedConfigJson(envJson)
        session.copy(repoConfig = nextCfg)
    }
}
