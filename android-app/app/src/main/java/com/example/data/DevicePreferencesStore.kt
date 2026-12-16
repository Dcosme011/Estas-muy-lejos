package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "estas_muy_lejos_prefs_v1"
)

data class DevicePrefs(
    val authorName: String = "",
    val rememberedPin: String = "",
    val customEncryptedConfigJson: String = "",
    val showPetals: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val notifyReactions: Boolean = true,
    val notifyMessages: Boolean = true,
    val notifyPhotos: Boolean = true,
    val hasNotificationBaseline: Boolean = false,
    val seenReactionIds: Set<String> = emptySet(),
    val seenMessageIds: Set<String> = emptySet(),
    val seenPhotoIds: Set<String> = emptySet(),
    val seenReplyIds: Set<String> = emptySet(),
    val seenItemReactionKeys: Set<String> = emptySet(),
    val lastSeenReactionId: String = "",
    val lastBackgroundSyncMs: Long = 0L,
    val cachedEncryptedStateEnvelope: String = "",
    val deviceId: String = "",
    val useWebOtaMode: Boolean = true,
    val autoCheckOta: Boolean = true,
    val otaBranch: String = "main",
    val fastNotificationsEnabled: Boolean = true,
    val lastStateEtag: String = ""
)

class DevicePreferencesStore(private val context: Context) {

    private object Keys {
        val AUTHOR_NAME = stringPreferencesKey("author_name")
        val REMEMBERED_PIN = stringPreferencesKey("remembered_pin")
        val CUSTOM_ENCRYPTED_CONFIG = stringPreferencesKey("custom_encrypted_config")
        val SHOW_PETALS = booleanPreferencesKey("show_petals")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val NOTIFY_REACTIONS = booleanPreferencesKey("notify_reactions")
        val NOTIFY_MESSAGES = booleanPreferencesKey("notify_messages")
        val NOTIFY_PHOTOS = booleanPreferencesKey("notify_photos")
        val HAS_NOTIFICATION_BASELINE = booleanPreferencesKey("has_notification_baseline")
        val SEEN_REACTION_IDS = stringSetPreferencesKey("seen_reaction_ids")
        val SEEN_MESSAGE_IDS = stringSetPreferencesKey("seen_message_ids")
        val SEEN_PHOTO_IDS = stringSetPreferencesKey("seen_photo_ids")
        val SEEN_REPLY_IDS = stringSetPreferencesKey("seen_reply_ids")
        val SEEN_ITEM_REACTION_KEYS = stringSetPreferencesKey("seen_item_reaction_keys")
        val LAST_SEEN_REACTION_ID = stringPreferencesKey("last_seen_reaction_id")
        val LAST_BG_SYNC_MS = longPreferencesKey("last_bg_sync_ms")
        val CACHED_ENCRYPTED_STATE = stringPreferencesKey("cached_encrypted_state")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val USE_WEB_OTA_MODE = booleanPreferencesKey("use_web_ota_mode")
        val AUTO_CHECK_OTA = booleanPreferencesKey("auto_check_ota")
        val OTA_BRANCH = stringPreferencesKey("ota_branch")
        val FAST_NOTIFICATIONS_ENABLED = booleanPreferencesKey("fast_notifications_enabled")
        val LAST_STATE_ETAG = stringPreferencesKey("last_state_etag")
    }

    val prefsFlow: Flow<DevicePrefs> = context.vaultDataStore.data.map { p ->
        DevicePrefs(
            authorName = p[Keys.AUTHOR_NAME] ?: "",
            rememberedPin = p[Keys.REMEMBERED_PIN] ?: "",
            customEncryptedConfigJson = p[Keys.CUSTOM_ENCRYPTED_CONFIG] ?: "",
            showPetals = p[Keys.SHOW_PETALS] ?: true,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            notifyReactions = p[Keys.NOTIFY_REACTIONS] ?: true,
            notifyMessages = p[Keys.NOTIFY_MESSAGES] ?: true,
            notifyPhotos = p[Keys.NOTIFY_PHOTOS] ?: true,
            hasNotificationBaseline = p[Keys.HAS_NOTIFICATION_BASELINE] ?: false,
            seenReactionIds = p[Keys.SEEN_REACTION_IDS] ?: emptySet(),
            seenMessageIds = p[Keys.SEEN_MESSAGE_IDS] ?: emptySet(),
            seenPhotoIds = p[Keys.SEEN_PHOTO_IDS] ?: emptySet(),
            seenReplyIds = p[Keys.SEEN_REPLY_IDS] ?: emptySet(),
            seenItemReactionKeys = p[Keys.SEEN_ITEM_REACTION_KEYS] ?: emptySet(),
            lastSeenReactionId = p[Keys.LAST_SEEN_REACTION_ID] ?: "",
            lastBackgroundSyncMs = p[Keys.LAST_BG_SYNC_MS] ?: 0L,
            cachedEncryptedStateEnvelope = p[Keys.CACHED_ENCRYPTED_STATE] ?: "",
            deviceId = p[Keys.DEVICE_ID] ?: "",
            useWebOtaMode = p[Keys.USE_WEB_OTA_MODE] ?: true,
            autoCheckOta = p[Keys.AUTO_CHECK_OTA] ?: true,
            otaBranch = (p[Keys.OTA_BRANCH] ?: "main").ifBlank { "main" },
            fastNotificationsEnabled = p[Keys.FAST_NOTIFICATIONS_ENABLED] ?: true,
            lastStateEtag = p[Keys.LAST_STATE_ETAG] ?: ""
        )
    }

    suspend fun getSnapshot(): DevicePrefs = prefsFlow.first()

    suspend fun getOrCreateDeviceId(): String {
        val current = getSnapshot().deviceId.trim()
        if (current.isNotEmpty()) return current
        val generated = VaultStateUtils.generateUid("dev")
        context.vaultDataStore.edit { it[Keys.DEVICE_ID] = generated }
        return generated
    }

    suspend fun setDeviceId(id: String) {
        val clean = id.trim()
        if (clean.isNotEmpty()) {
            context.vaultDataStore.edit { it[Keys.DEVICE_ID] = clean }
        }
    }

    suspend fun setUseWebOtaMode(useOta: Boolean) {
        context.vaultDataStore.edit { it[Keys.USE_WEB_OTA_MODE] = useOta }
    }

    suspend fun setAutoCheckOta(autoCheck: Boolean) {
        context.vaultDataStore.edit { it[Keys.AUTO_CHECK_OTA] = autoCheck }
    }

    suspend fun setOtaBranch(branch: String) {
        context.vaultDataStore.edit { it[Keys.OTA_BRANCH] = branch.trim().ifBlank { "main" } }
    }

    suspend fun setAuthorName(name: String) {
        context.vaultDataStore.edit { it[Keys.AUTHOR_NAME] = name.trim() }
    }

    suspend fun setRememberedPin(pin: String) {
        context.vaultDataStore.edit { it[Keys.REMEMBERED_PIN] = pin.trim() }
    }

    suspend fun setCustomEncryptedConfigJson(json: String) {
        context.vaultDataStore.edit { it[Keys.CUSTOM_ENCRYPTED_CONFIG] = json }
    }

    suspend fun setShowPetals(show: Boolean) {
        context.vaultDataStore.edit { it[Keys.SHOW_PETALS] = show }
    }

    suspend fun updateNotificationSettings(
        enabled: Boolean,
        reactions: Boolean,
        messages: Boolean,
        photos: Boolean
    ) {
        context.vaultDataStore.edit {
            it[Keys.NOTIFICATIONS_ENABLED] = enabled
            it[Keys.NOTIFY_REACTIONS] = reactions
            it[Keys.NOTIFY_MESSAGES] = messages
            it[Keys.NOTIFY_PHOTOS] = photos
        }
    }

    suspend fun updateSeenIds(
        reactionIds: Set<String>,
        messageIds: Set<String>,
        photoIds: Set<String>,
        lastSeenReactionId: String,
        replyIds: Set<String> = emptySet(),
        itemReactionKeys: Set<String> = emptySet()
    ) {
        context.vaultDataStore.edit {
            it[Keys.HAS_NOTIFICATION_BASELINE] = true
            it[Keys.SEEN_REACTION_IDS] = reactionIds.toList().takeLast(200).toSet()
            it[Keys.SEEN_MESSAGE_IDS] = messageIds.toList().takeLast(400).toSet()
            it[Keys.SEEN_PHOTO_IDS] = photoIds.toList().takeLast(400).toSet()
            it[Keys.SEEN_REPLY_IDS] = replyIds.toList().takeLast(500).toSet()
            it[Keys.SEEN_ITEM_REACTION_KEYS] = itemReactionKeys.toList().takeLast(500).toSet()
            if (lastSeenReactionId.isNotEmpty()) {
                it[Keys.LAST_SEEN_REACTION_ID] = lastSeenReactionId
            }
        }
    }

    suspend fun setLastBackgroundSyncMs(epochMs: Long) {
        context.vaultDataStore.edit { it[Keys.LAST_BG_SYNC_MS] = epochMs }
    }

    suspend fun setCachedEncryptedStateEnvelope(envelopeJson: String) {
        context.vaultDataStore.edit { it[Keys.CACHED_ENCRYPTED_STATE] = envelopeJson }
    }

    suspend fun clearLockSession() {
        context.vaultDataStore.edit {
            it[Keys.REMEMBERED_PIN] = ""
        }
    }

    suspend fun setFastNotificationsEnabled(enabled: Boolean) {
        context.vaultDataStore.edit { it[Keys.FAST_NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setLastStateEtag(etag: String) {
        context.vaultDataStore.edit { it[Keys.LAST_STATE_ETAG] = etag.trim() }
    }
}
