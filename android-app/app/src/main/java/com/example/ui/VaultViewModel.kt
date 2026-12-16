package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DevicePrefs
import com.example.data.ItemReply
import com.example.data.MessageItem
import com.example.data.OtaBundleInfo
import com.example.data.OtaCheckResult
import com.example.data.PhotoItem
import com.example.data.ReactionItem
import com.example.data.SharedVaultState
import com.example.data.UnlockedSession
import com.example.data.VaultRepository
import com.example.data.VaultStateUtils
import com.example.data.WebOtaManager
import com.example.notifications.VaultNotificationHelper
import com.example.notifications.VaultSyncScheduler
import org.json.JSONObject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class AppTab {
    HOME,
    REACTIONS,
    MESSAGES,
    PHOTOS
}

enum class SyncStatus {
    ONLINE,
    SYNCING,
    SAVING,
    SAVED,
    OFFLINE
}

data class BurstEvent(
    val id: Long = System.nanoTime(),
    val emoji: String
)

data class ToastEvent(
    val id: Long = System.nanoTime(),
    val message: String
)

data class PendingPhotoDraft(
    val dataUrl: String,
    val previewBytes: ByteArray,
    val caption: String = ""
)

data class VaultUiState(
    val isCheckingRememberedPin: Boolean = true,
    val isUnlocked: Boolean = false,
    val hasLoadedSharedState: Boolean = false,
    val isUnlocking: Boolean = false,
    val lockError: String? = null,
    val activeTab: AppTab = AppTab.HOME,
    val shared: SharedVaultState = SharedVaultState(),
    val devicePrefs: DevicePrefs = DevicePrefs(),
    val syncStatus: SyncStatus = SyncStatus.ONLINE,
    val dayNumber: Int = VaultStateUtils.computeDayNumber(SharedVaultState.DEFAULT_START_DATE),
    val liveClock: String = VaultStateUtils.formatLiveClock(),
    val inactiveDays: Int = 0,
    val neglectLevel: Int = 0,
    val previewNeglectLevel: Int? = null,
    val photoFiles: Map<String, File> = emptyMap(),
    val loadingPhotoIds: Set<String> = emptySet(),
    val pendingPhotoDraft: PendingPhotoDraft? = null,
    val isUploadingPhoto: Boolean = false,
    val isSendingReaction: Boolean = false,
    val isSendingMessage: Boolean = false,
    val isSavingSettings: Boolean = false,
    val showIdentityDialog: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val lightboxPhoto: PhotoItem? = null,
    val burstEvent: BurstEvent? = null,
    val toastEvent: ToastEvent? = null,
    val isForegroundVisible: Boolean = true,
    val otaInfo: OtaBundleInfo = OtaBundleInfo(),
    val isCheckingOta: Boolean = false,
    val lastOtaMessage: String? = null,
    val otaReloadToken: Long = 0L,
    val showNativeOtaSheet: Boolean = false,
    val pendingWebScrollTarget: String? = null,
    val webUiUnlocked: Boolean = false,
    val webReactionsCount: Int = 0,
    val webMessagesCount: Int = 0,
    val webPhotosCount: Int = 0,
    val webNeglectLevel: Int = 0
) {
    val effectiveNeglectLevel: Int
        get() = when {
            devicePrefs.useWebOtaMode -> if (webUiUnlocked) webNeglectLevel.coerceIn(0, 4) else 0
            !isUnlocked -> 0
            previewNeglectLevel != null -> previewNeglectLevel.coerceIn(0, 4)
            !hasLoadedSharedState -> 0
            else -> neglectLevel.coerceIn(0, 4)
        }

    val displayInactiveDays: Int
        get() = when {
            previewNeglectLevel != null && previewNeglectLevel > 0 -> previewNeglectLevel + 1
            else -> inactiveDays
        }
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = VaultRepository(appContext)
    val otaManager: WebOtaManager
        get() = repository.otaManager

    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    private var session: UnlockedSession? = null
    private var stateSha: String? = null
    private var pollJob: Job? = null
    private var telemetryHeartbeatJob: Job? = null
    private var clockJob: Job? = null
    private var isSyncInFlight = false
    private var lastReturnPingMs: Long = 0L
    private var lastAutoOtaCheckMs: Long = 0L
    private var pendingAuthorAction: ((String) -> Unit)? = null

    init {
        VaultNotificationHelper.ensureChannels(appContext)
        _uiState.update { it.copy(otaInfo = repository.otaManager.getCurrentInfo()) }
        viewModelScope.launch { repository.prefsStore.getOrCreateDeviceId() }
        observePreferences()
        startClockTicker()
        tryAutoUnlock()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            repository.prefsStore.prefsFlow.collect { prefs ->
                _uiState.update { it.copy(devicePrefs = prefs) }
            }
        }
    }

    private fun startClockTicker() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            while (isActive) {
                val cur = _uiState.value
                val startDate = cur.shared.startDate
                val inactiveDays = if (cur.isUnlocked && cur.hasLoadedSharedState) {
                    VaultStateUtils.computeInactivityDays(cur.shared)
                } else {
                    0
                }
                val neglect = if (cur.isUnlocked && cur.hasLoadedSharedState) {
                    VaultStateUtils.computeNeglectLevel(cur.shared)
                } else {
                    0
                }
                _uiState.update {
                    it.copy(
                        dayNumber = VaultStateUtils.computeDayNumber(startDate),
                        liveClock = VaultStateUtils.formatLiveClock(),
                        inactiveDays = inactiveDays,
                        neglectLevel = neglect
                    )
                }
                delay(1000L)
            }
        }
    }

    private fun tryAutoUnlock() {
        viewModelScope.launch {
            val prefs = repository.prefsStore.getSnapshot()
            if (prefs.rememberedPin.isNotBlank()) {
                unlockInternal(prefs.rememberedPin, remember = true, isAuto = true)
            } else {
                _uiState.update { it.copy(isCheckingRememberedPin = false) }
            }
        }
    }

    fun unlock(pin: String, remember: Boolean) {
        viewModelScope.launch {
            unlockInternal(pin, remember, isAuto = false)
        }
    }

    private suspend fun unlockInternal(pin: String, remember: Boolean, isAuto: Boolean) {
        _uiState.update { it.copy(isUnlocking = true, lockError = null) }
        try {
            val unlocked = repository.unlockWithPin(pin)
            session = unlocked

            if (remember) {
                repository.prefsStore.setRememberedPin(unlocked.pin)
                val prefs = _uiState.value.devicePrefs
                if (prefs.notificationsEnabled) {
                    VaultSyncScheduler.scheduleAll(appContext, fastMode = prefs.fastNotificationsEnabled)
                }
            } else {
                repository.prefsStore.setRememberedPin("")
                VaultSyncScheduler.cancelAll(appContext)
            }

            val cachedState = repository.loadCachedLocalState(unlocked.keyPair)
            if (cachedState != null) {
                _uiState.update {
                    it.copy(
                        shared = cachedState,
                        hasLoadedSharedState = true,
                        dayNumber = VaultStateUtils.computeDayNumber(cachedState.startDate),
                        inactiveDays = VaultStateUtils.computeInactivityDays(cachedState),
                        neglectLevel = VaultStateUtils.computeNeglectLevel(cachedState)
                    )
                }
                preloadCachedPhotos(cachedState.photos)
            }

            _uiState.update {
                it.copy(
                    isCheckingRememberedPin = false,
                    isUnlocked = true,
                    isUnlocking = false,
                    lockError = null
                )
            }

            syncNow(announceNew = false)

            val currentAuthor = repository.prefsStore.getSnapshot().authorName.trim()
            val profiles = _uiState.value.shared.profiles
            val hasSavedAuthor = currentAuthor.isNotEmpty() &&
                profiles.any { it.equals(currentAuthor, ignoreCase = true) }
            if (!hasSavedAuthor) {
                _uiState.update { it.copy(showIdentityDialog = true) }
            }

            startForegroundPolling()
            startTelemetryHeartbeat()
            if (!_uiState.value.devicePrefs.useWebOtaMode) {
                reportTelemetry("visit", "Ingreso desde App Android")
            }
            if (_uiState.value.devicePrefs.autoCheckOta &&
                System.currentTimeMillis() - lastAutoOtaCheckMs > 180_000L
            ) {
                lastAutoOtaCheckMs = System.currentTimeMillis()
                checkOtaUpdates(silentIfUpToDate = true)
            }
        } catch (_: Exception) {
            session = null
            _uiState.update {
                it.copy(
                    isCheckingRememberedPin = false,
                    isUnlocked = false,
                    isUnlocking = false,
                    lockError = if (isAuto) null else "Clave incorrecta • Intenta de nuevo 🌷"
                )
            }
        }
    }

    fun lockNow() {
        pollJob?.cancel()
        telemetryHeartbeatJob?.cancel()
        session = null
        stateSha = null
        viewModelScope.launch {
            repository.prefsStore.clearLockSession()
            VaultSyncScheduler.cancelAll(appContext)
            _uiState.update {
                it.copy(
                    isUnlocked = false,
                    hasLoadedSharedState = false,
                    inactiveDays = 0,
                    neglectLevel = 0,
                    previewNeglectLevel = null,
                    lockError = null,
                    showIdentityDialog = false,
                    showSettingsDialog = false,
                    lightboxPhoto = null
                )
            }
        }
    }

    fun setForegroundVisible(visible: Boolean) {
        _uiState.update { it.copy(isForegroundVisible = visible) }
        val cur = _uiState.value
        if (visible) {
            if (cur.devicePrefs.useWebOtaMode) {
                if (cur.devicePrefs.autoCheckOta &&
                    (session != null || cur.devicePrefs.rememberedPin.isNotBlank()) &&
                    System.currentTimeMillis() - lastAutoOtaCheckMs > 180_000L
                ) {
                    lastAutoOtaCheckMs = System.currentTimeMillis()
                    checkOtaUpdates(silentIfUpToDate = true)
                }
                val activeSession = session
                if (activeSession != null && cur.devicePrefs.rememberedPin.isNotBlank()) {
                    viewModelScope.launch {
                        try {
                            repository.fetchAndDiffRemoteStateIfModified(activeSession, cur.shared)
                        } catch (_: Exception) {
                        }
                    }
                }
            } else if (cur.isUnlocked) {
                syncNow(announceNew = true)
                val now = System.currentTimeMillis()
                if (now - lastReturnPingMs > 60_000L) {
                    lastReturnPingMs = now
                    reportTelemetry("return", "Volvió a la app")
                }
            }
        } else {
            if (cur.devicePrefs.rememberedPin.isNotBlank() && cur.devicePrefs.notificationsEnabled) {
                VaultSyncScheduler.scheduleAll(appContext, fastMode = cur.devicePrefs.fastNotificationsEnabled)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun navigateFromNotificationTab(tabName: String?) {
        if (tabName.isNullOrBlank()) return
        val tab = when (tabName) {
            VaultNotificationHelper.TAB_REACTIONS -> AppTab.REACTIONS
            VaultNotificationHelper.TAB_MESSAGES -> AppTab.MESSAGES
            VaultNotificationHelper.TAB_PHOTOS -> AppTab.PHOTOS
            VaultNotificationHelper.TAB_HOME -> AppTab.HOME
            else -> AppTab.HOME
        }
        _uiState.update {
            it.copy(
                activeTab = tab,
                pendingWebScrollTarget = tabName
            )
        }
        if (_uiState.value.isUnlocked && !_uiState.value.devicePrefs.useWebOtaMode) {
            syncNow(announceNew = true)
        }
    }

    fun consumeWebScrollTarget() {
        _uiState.update { it.copy(pendingWebScrollTarget = null) }
    }

    fun onWebUiStateChanged(
        unlocked: Boolean,
        reactionsCount: Int,
        messagesCount: Int,
        photosCount: Int,
        neglectLevel: Int
    ) {
        _uiState.update {
            it.copy(
                webUiUnlocked = unlocked,
                webReactionsCount = reactionsCount.coerceAtLeast(0),
                webMessagesCount = messagesCount.coerceAtLeast(0),
                webPhotosCount = photosCount.coerceAtLeast(0),
                webNeglectLevel = neglectLevel.coerceIn(0, 4),
                activeTab = if (!unlocked) AppTab.HOME else it.activeTab
            )
        }
    }

    fun onWebPrefsSynced(deviceJson: String, sessionPin: String) {
        viewModelScope.launch {
            try {
                val current = repository.prefsStore.getSnapshot()
                var webAuthor = current.authorName
                var webRememberedPin = current.rememberedPin
                var webDeviceId = current.deviceId

                if (deviceJson.isNotBlank()) {
                    val obj = JSONObject(deviceJson)
                    if (obj.has("authorName")) webAuthor = obj.optString("authorName", "").trim()
                    if (obj.has("rememberedPin")) webRememberedPin = obj.optString("rememberedPin", "").trim()
                    if (obj.has("deviceId")) {
                        val parsedDevId = obj.optString("deviceId", "").trim()
                        if (parsedDevId.isNotEmpty()) webDeviceId = parsedDevId
                    }
                }

                if (webDeviceId.isNotEmpty() && webDeviceId != current.deviceId) {
                    repository.prefsStore.setDeviceId(webDeviceId)
                }
                if (webAuthor != current.authorName) {
                    repository.prefsStore.setAuthorName(webAuthor)
                }
                if (webRememberedPin != current.rememberedPin) {
                    repository.prefsStore.setRememberedPin(webRememberedPin)
                }

                if (webRememberedPin.isNotBlank() && current.notificationsEnabled) {
                    VaultSyncScheduler.scheduleAll(appContext, fastMode = current.fastNotificationsEnabled)
                } else if (webRememberedPin.isBlank()) {
                    VaultSyncScheduler.cancelAll(appContext)
                }

                val effectivePin = webRememberedPin.ifBlank { sessionPin.trim() }
                if (effectivePin.isNotBlank() && (session == null || session?.pin != effectivePin)) {
                    try {
                        val unlocked = repository.unlockWithPin(effectivePin)
                        session = unlocked
                        // Establish notification baseline silently if not yet set
                        if (!current.hasNotificationBaseline) {
                            repository.fetchAndDiffRemoteState(
                                session = unlocked,
                                localState = SharedVaultState(),
                                isBackgroundCheck = true
                            )
                        }
                        if (current.autoCheckOta &&
                            System.currentTimeMillis() - lastAutoOtaCheckMs > 180_000L
                        ) {
                            lastAutoOtaCheckMs = System.currentTimeMillis()
                            checkOtaUpdates(silentIfUpToDate = true)
                        }
                    } catch (_: Exception) {
                        // Invalid PIN attempt in WebView; ignore silently
                    }
                } else if (effectivePin.isBlank()) {
                    session = null
                }
            } catch (_: Exception) {
                // Malformed JSON from bridge; ignore
            }
        }
    }

    fun checkOtaUpdates(silentIfUpToDate: Boolean = false) {
        if (_uiState.value.isCheckingOta) return
        viewModelScope.launch {
            val prefs = repository.prefsStore.getSnapshot()
            val activeSession = session ?: prefs.rememberedPin.takeIf { it.isNotBlank() }?.let { pin ->
                try {
                    repository.unlockWithPin(pin).also { session = it }
                } catch (_: Exception) {
                    null
                }
            }
            if (activeSession == null) {
                if (!silentIfUpToDate) {
                    showToast("Desbloquea primero con tu clave para buscar actualizaciones OTA 🔑")
                }
                return@launch
            }

            _uiState.update { it.copy(isCheckingOta = true) }
            val result = repository.otaManager.checkForUpdates(
                cfg = activeSession.repoConfig,
                branch = prefs.otaBranch
            )
            when (result) {
                is OtaCheckResult.Updated -> {
                    _uiState.update {
                        it.copy(
                            otaInfo = result.info,
                            isCheckingOta = false,
                            lastOtaMessage = "Actualizado a ${result.info.shortSha} (${result.downloadedFilesCount} archivos)",
                            otaReloadToken = System.currentTimeMillis()
                        )
                    }
                    showToast("✨ Interfaz actualizada desde GitHub (${result.info.shortSha})")
                }
                is OtaCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            otaInfo = result.info,
                            isCheckingOta = false,
                            lastOtaMessage = "Ya tienes la versión más reciente de GitHub ✓"
                        )
                    }
                    if (!silentIfUpToDate) {
                        showToast("Ya tienes la última versión de GitHub ✓")
                    }
                }
                is OtaCheckResult.Failed -> {
                    _uiState.update {
                        it.copy(
                            otaInfo = result.info,
                            isCheckingOta = false,
                            lastOtaMessage = result.reason
                        )
                    }
                    if (!silentIfUpToDate) {
                        showToast(result.reason)
                    }
                }
            }
        }
    }

    fun resetOtaToBundled() {
        viewModelScope.launch {
            val info = repository.otaManager.resetToBundledSnapshot()
            _uiState.update {
                it.copy(
                    otaInfo = info,
                    lastOtaMessage = "Restaurada la versión incluida en el APK",
                    otaReloadToken = System.currentTimeMillis()
                )
            }
            showToast("Versión de respaldo restaurada ✓")
        }
    }

    fun openNativeOtaSheet() {
        _uiState.update {
            it.copy(
                showNativeOtaSheet = true,
                otaInfo = repository.otaManager.getCurrentInfo()
            )
        }
    }

    fun closeNativeOtaSheet() {
        _uiState.update { it.copy(showNativeOtaSheet = false) }
    }

    fun onWebSeenSnapshot(snapshotJson: String) {
        if (snapshotJson.isBlank()) return
        viewModelScope.launch {
            try {
                val obj = JSONObject(snapshotJson)
                fun readSet(key: String): Set<String> {
                    val arr = obj.optJSONArray(key) ?: return emptySet()
                    val out = LinkedHashSet<String>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotEmpty()) out.add(s)
                    }
                    return out
                }
                val prefs = repository.prefsStore.getSnapshot()
                val rIds = readSet("reactionIds")
                val mIds = readSet("messageIds")
                val pIds = readSet("photoIds")
                val repIds = readSet("replyIds")
                val itemKeys = readSet("itemReactionKeys")
                val lastReaction = obj.optString("lastSeenReactionId", "").trim()
                    .ifEmpty { prefs.lastSeenReactionId }

                repository.prefsStore.updateSeenIds(
                    reactionIds = prefs.seenReactionIds + rIds,
                    messageIds = prefs.seenMessageIds + mIds,
                    photoIds = prefs.seenPhotoIds + pIds,
                    lastSeenReactionId = lastReaction,
                    replyIds = prefs.seenReplyIds + repIds,
                    itemReactionKeys = prefs.seenItemReactionKeys + itemKeys
                )
            } catch (_: Exception) {
            }
        }
    }

    fun setFastNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.prefsStore.setFastNotificationsEnabled(enabled)
            val prefs = repository.prefsStore.getSnapshot()
            if (prefs.notificationsEnabled && prefs.rememberedPin.isNotBlank()) {
                VaultSyncScheduler.scheduleAll(appContext, fastMode = enabled)
            }
        }
    }

    fun setAutoCheckOta(enabled: Boolean) {
        viewModelScope.launch {
            repository.prefsStore.setAutoCheckOta(enabled)
        }
    }

    fun setUseWebOtaMode(useOta: Boolean) {
        viewModelScope.launch {
            repository.prefsStore.setUseWebOtaMode(useOta)
            _uiState.update { it.copy(showNativeOtaSheet = false, showSettingsDialog = false) }
            if (!useOta && !_uiState.value.isUnlocked) {
                val pin = repository.prefsStore.getSnapshot().rememberedPin
                if (pin.isNotBlank()) {
                    unlockInternal(pin, remember = true, isAuto = true)
                }
            }
        }
    }

    fun updateNotificationSettingsQuick(
        enabled: Boolean,
        reactions: Boolean,
        messages: Boolean,
        photos: Boolean
    ) {
        viewModelScope.launch {
            repository.prefsStore.updateNotificationSettings(
                enabled = enabled,
                reactions = reactions,
                messages = messages,
                photos = photos
            )
            val pin = repository.prefsStore.getSnapshot().rememberedPin
            val fastMode = repository.prefsStore.getSnapshot().fastNotificationsEnabled
            if (enabled && pin.isNotBlank()) {
                VaultSyncScheduler.scheduleAll(appContext, fastMode = fastMode)
            } else {
                VaultSyncScheduler.cancelAll(appContext)
            }
        }
    }

    private fun startForegroundPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                val cur = _uiState.value
                if (cur.isUnlocked && cur.isForegroundVisible && !cur.devicePrefs.useWebOtaMode) {
                    syncNow(announceNew = true)
                }
            }
        }
    }

    private fun startTelemetryHeartbeat() {
        telemetryHeartbeatJob?.cancel()
        telemetryHeartbeatJob = viewModelScope.launch {
            while (isActive) {
                delay(60_000L)
                val cur = _uiState.value
                if (cur.isUnlocked && cur.isForegroundVisible && !cur.devicePrefs.useWebOtaMode) {
                    val activeSession = session ?: continue
                    repository.telemetry.reportEvent(activeSession, "heartbeat")
                }
            }
        }
    }

    private fun reportTelemetry(eventType: String, detail: String = "") {
        val activeSession = session ?: return
        viewModelScope.launch {
            repository.telemetry.reportEvent(activeSession, eventType, detail)
        }
    }

    fun syncNow(announceNew: Boolean = true) {
        val activeSession = session ?: return
        if (isSyncInFlight) return
        viewModelScope.launch {
            isSyncInFlight = true
            _uiState.update { it.copy(syncStatus = SyncStatus.SYNCING) }
            try {
                val diff = repository.fetchAndDiffRemoteState(
                    session = activeSession,
                    localState = _uiState.value.shared,
                    isBackgroundCheck = false
                )
                stateSha = diff.stateSha
                _uiState.update {
                    it.copy(
                        shared = diff.state,
                        hasLoadedSharedState = true,
                        dayNumber = VaultStateUtils.computeDayNumber(diff.state.startDate),
                        inactiveDays = VaultStateUtils.computeInactivityDays(diff.state),
                        neglectLevel = VaultStateUtils.computeNeglectLevel(diff.state),
                        syncStatus = SyncStatus.ONLINE
                    )
                }

                val prefs = _uiState.value.devicePrefs
                if (announceNew) {
                    diff.newestReactionForBurst?.let { reaction ->
                        triggerBurst(reaction.emoji)
                        val notePart = if (reaction.note.isNotBlank()) ": \"${reaction.note}\"" else ""
                        showToast("${reaction.author} envió ${reaction.emoji}$notePart")
                    }
                    if (prefs.notificationsEnabled) {
                        if (prefs.notifyReactions) {
                            diff.newReactionsFromPartner.take(2).forEach {
                                VaultNotificationHelper.notifyReaction(appContext, it)
                            }
                            diff.newItemReactionsFromPartner.take(2).forEach { ev ->
                                VaultNotificationHelper.notifyItemReaction(
                                    context = appContext,
                                    kind = ev.kind,
                                    emoji = ev.emoji,
                                    author = ev.author,
                                    key = ev.key
                                )
                                showToast("${ev.emoji} ${ev.author} reaccionó a ${if (ev.kind == "photo") "una fotico" else "un mensajito"}")
                            }
                        }
                        if (prefs.notifyMessages) {
                            diff.newMessagesFromPartner.take(2).forEach { msg ->
                                VaultNotificationHelper.notifyMessage(appContext, msg)
                                showToast("💌 Nuevo mensajito de ${msg.author}")
                            }
                            diff.newItemRepliesFromPartner.take(2).forEach { ev ->
                                VaultNotificationHelper.notifyItemReply(
                                    context = appContext,
                                    kind = ev.kind,
                                    author = ev.reply.author,
                                    text = ev.reply.text,
                                    replyId = ev.reply.id
                                )
                                showToast("💬 ${ev.reply.author} respondió a ${if (ev.kind == "photo") "una fotico" else "un mensajito"}")
                            }
                        }
                        if (prefs.notifyPhotos) {
                            diff.newPhotosFromPartner.take(2).forEach { photo ->
                                val file = try {
                                    repository.loadOrFetchPhotoFile(activeSession, photo)
                                } catch (_: Exception) {
                                    null
                                }
                                if (file != null) {
                                    _uiState.update { st ->
                                        st.copy(photoFiles = st.photoFiles + (photo.id to file))
                                    }
                                }
                                VaultNotificationHelper.notifyPhoto(appContext, photo, file)
                                showToast("📸 ${photo.author} publicó una fotico nueva")
                            }
                        }
                    }
                }

                preloadCachedPhotos(diff.state.photos)
                diff.state.photos.forEach { ensurePhotoLoaded(it) }
            } catch (_: Exception) {
                _uiState.update { it.copy(syncStatus = SyncStatus.OFFLINE) }
            } finally {
                isSyncInFlight = false
            }
        }
    }

    private fun preloadCachedPhotos(photos: List<PhotoItem>) {
        val existing = mutableMapOf<String, File>()
        for (p in photos) {
            repository.photoCache.getCachedPhotoFile(p.id)?.let { existing[p.id] = it }
        }
        if (existing.isNotEmpty()) {
            _uiState.update { it.copy(photoFiles = it.photoFiles + existing) }
        }
    }

    fun ensurePhotoLoaded(photo: PhotoItem) {
        val activeSession = session ?: return
        val current = _uiState.value
        if (current.photoFiles.containsKey(photo.id) || current.loadingPhotoIds.contains(photo.id)) {
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(loadingPhotoIds = it.loadingPhotoIds + photo.id) }
            try {
                val file = repository.loadOrFetchPhotoFile(activeSession, photo)
                if (file != null) {
                    _uiState.update { it.copy(photoFiles = it.photoFiles + (photo.id to file)) }
                }
            } catch (_: Exception) {
                // Keep quiet on transient load failure
            } finally {
                _uiState.update { it.copy(loadingPhotoIds = it.loadingPhotoIds - photo.id) }
            }
        }
    }

    private fun requireAuthor(action: (String) -> Unit) {
        val currentAuthor = _uiState.value.devicePrefs.authorName.trim()
        if (currentAuthor.isNotEmpty()) {
            action(currentAuthor)
        } else {
            pendingAuthorAction = action
            _uiState.update { it.copy(showIdentityDialog = true) }
        }
    }

    fun openIdentityDialog() {
        pendingAuthorAction = null
        _uiState.update { it.copy(showIdentityDialog = true) }
    }

    fun dismissIdentityDialog() {
        pendingAuthorAction = null
        _uiState.update { it.copy(showIdentityDialog = false) }
    }

    fun selectOrCreateProfile(name: String, isBrandNew: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.prefsStore.setAuthorName(clean)
            _uiState.update { it.copy(showIdentityDialog = false) }

            val exists = _uiState.value.shared.profiles.any { it.equals(clean, ignoreCase = true) }
            if (isBrandNew || !exists) {
                mutateState("Guardar perfil $clean") { st ->
                    val low = clean.lowercase(Locale.ROOT)
                    val nextDeleted = st.deletedProfiles.filterNot { it.equals(low, ignoreCase = true) }
                    val nextProfiles = if (st.profiles.any { it.equals(clean, ignoreCase = true) }) {
                        st.profiles
                    } else {
                        st.profiles + clean
                    }
                    st.copy(profiles = nextProfiles, deletedProfiles = nextDeleted)
                }
            }

            reportTelemetry("profile", "Seleccionó perfil: $clean")

            val pending = pendingAuthorAction
            pendingAuthorAction = null
            pending?.invoke(clean)
        }
    }

    fun deleteProfile(nameToDelete: String) {
        viewModelScope.launch {
            val currentAuthor = _uiState.value.devicePrefs.authorName
            if (currentAuthor.equals(nameToDelete, ignoreCase = true)) {
                repository.prefsStore.setAuthorName("")
            }
            mutateState("Eliminar perfil $nameToDelete") { st ->
                val low = nameToDelete.lowercase(Locale.ROOT)
                st.copy(
                    profiles = st.profiles.filterNot { it.equals(nameToDelete, ignoreCase = true) },
                    deletedProfiles = (st.deletedProfiles + low).distinct().takeLast(100)
                )
            }
        }
    }

    fun sendReaction(emoji: String, note: String) {
        val cleanEmoji = emoji.trim().ifEmpty { "🌹" }
        val cleanNote = note.trim()
        requireAuthor { author ->
            viewModelScope.launch {
                _uiState.update { it.copy(isSendingReaction = true) }
                triggerBurst(cleanEmoji)
                val newReaction = ReactionItem(
                    id = VaultStateUtils.generateUid("r"),
                    emoji = cleanEmoji,
                    note = cleanNote,
                    author = author,
                    createdAt = VaultStateUtils.nowIsoUtc()
                )
                val ok = mutateState("Cariño $cleanEmoji") { st ->
                    st.copy(
                        reactions = (listOf(newReaction) + st.reactions).take(60),
                        lastActivityAt = newReaction.createdAt
                    )
                }
                if (ok) {
                    _uiState.update { it.copy(previewNeglectLevel = null) }
                    showToast("Cariño $cleanEmoji enviado")
                    reportTelemetry("reaction", "$cleanEmoji ${cleanNote.take(40)}".trim())
                }
                _uiState.update { it.copy(isSendingReaction = false) }
            }
        }
    }

    fun replayLatestReaction() {
        val latest = _uiState.value.shared.reactions.firstOrNull() ?: return
        triggerBurst(latest.emoji)
    }

    fun sendMessage(text: String, mood: String) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return
        requireAuthor { author ->
            viewModelScope.launch {
                _uiState.update { it.copy(isSendingMessage = true) }
                val newMessage = MessageItem(
                    id = VaultStateUtils.generateUid("m"),
                    text = cleanText,
                    mood = mood,
                    author = author,
                    hearts = 0,
                    createdAt = VaultStateUtils.nowIsoUtc()
                )
                val ok = mutateState("Nuevo mensaje") { st ->
                    st.copy(
                        messages = listOf(newMessage) + st.messages,
                        lastActivityAt = newMessage.createdAt
                    )
                }
                if (ok) {
                    _uiState.update { it.copy(previewNeglectLevel = null) }
                    triggerBurst("💌")
                    showToast("Mensaje guardado 💌")
                    reportTelemetry("message", cleanText.take(50))
                }
                _uiState.update { it.copy(isSendingMessage = false) }
            }
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            mutateState("Eliminar mensaje") { st ->
                st.copy(
                    messages = st.messages.filterNot { it.id == messageId },
                    deletedIds = (st.deletedIds + messageId).distinct().takeLast(250)
                )
            }
        }
    }

    fun toggleItemReaction(kind: String, itemId: String, emoji: String) {
        val cleanEmoji = emoji.trim().take(8)
        if (cleanEmoji.isEmpty()) return
        requireAuthor { author ->
            viewModelScope.launch {
                val nowIso = VaultStateUtils.nowIsoUtc()
                var wasAdded = false
                val ok = mutateState("Reacción $cleanEmoji") { st ->
                    if (kind == "photo") {
                        st.copy(
                            photos = st.photos.map { photo ->
                                if (photo.id != itemId) {
                                    photo
                                } else {
                                    val (updatedMap, added) = VaultStateUtils.toggleReactionInMap(
                                        photo.reactions,
                                        cleanEmoji,
                                        author
                                    )
                                    wasAdded = added
                                    photo.copy(
                                        reactions = updatedMap,
                                        lastInteractionAt = nowIso
                                    )
                                }
                            },
                            lastActivityAt = nowIso
                        )
                    } else {
                        st.copy(
                            messages = st.messages.map { msg ->
                                if (msg.id != itemId) {
                                    msg
                                } else {
                                    val (updatedMap, added) = VaultStateUtils.toggleReactionInMap(
                                        msg.reactions,
                                        cleanEmoji,
                                        author
                                    )
                                    wasAdded = added
                                    msg.copy(
                                        reactions = updatedMap,
                                        lastInteractionAt = nowIso
                                    )
                                }
                            },
                            lastActivityAt = nowIso
                        )
                    }
                }
                if (ok) {
                    _uiState.update { it.copy(previewNeglectLevel = null) }
                    if (wasAdded) {
                        triggerBurst(cleanEmoji)
                        reportTelemetry("reaction", "Reaccionó $cleanEmoji en $kind")
                    }
                }
            }
        }
    }

    fun addItemReply(kind: String, itemId: String, text: String) {
        val cleanText = text.trim().take(400)
        if (cleanText.isEmpty()) return
        requireAuthor { author ->
            viewModelScope.launch {
                val nowIso = VaultStateUtils.nowIsoUtc()
                val newReply = ItemReply(
                    id = VaultStateUtils.generateUid("rep"),
                    author = author,
                    text = cleanText,
                    createdAt = nowIso
                )
                val ok = mutateState("Responder $kind") { st ->
                    if (kind == "photo") {
                        st.copy(
                            photos = st.photos.map { photo ->
                                if (photo.id != itemId) {
                                    photo
                                } else {
                                    photo.copy(
                                        replies = (photo.replies + newReply).takeLast(100),
                                        lastInteractionAt = nowIso
                                    )
                                }
                            },
                            lastActivityAt = nowIso
                        )
                    } else {
                        st.copy(
                            messages = st.messages.map { msg ->
                                if (msg.id != itemId) {
                                    msg
                                } else {
                                    msg.copy(
                                        replies = (msg.replies + newReply).takeLast(100),
                                        lastInteractionAt = nowIso
                                    )
                                }
                            },
                            lastActivityAt = nowIso
                        )
                    }
                }
                if (ok) {
                    _uiState.update { it.copy(previewNeglectLevel = null) }
                    showToast("Respuesta enviada 💬")
                    reportTelemetry("message", "Respondió en $kind: ${cleanText.take(40)}")
                }
            }
        }
    }

    fun deleteItemReply(kind: String, itemId: String, replyId: String) {
        viewModelScope.launch {
            val nowIso = VaultStateUtils.nowIsoUtc()
            val ok = mutateState("Eliminar respuesta") { st ->
                val nextDeleted = (st.deletedIds + replyId).distinct().takeLast(250)
                if (kind == "photo") {
                    st.copy(
                        photos = st.photos.map { photo ->
                            if (photo.id != itemId) {
                                photo
                            } else {
                                photo.copy(
                                    replies = photo.replies.filterNot { it.id == replyId },
                                    lastInteractionAt = nowIso
                                )
                            }
                        },
                        deletedIds = nextDeleted
                    )
                } else {
                    st.copy(
                        messages = st.messages.map { msg ->
                            if (msg.id != itemId) {
                                msg
                            } else {
                                msg.copy(
                                    replies = msg.replies.filterNot { it.id == replyId },
                                    lastInteractionAt = nowIso
                                )
                            }
                        },
                        deletedIds = nextDeleted
                    )
                }
            }
            if (ok) {
                showToast("Respuesta eliminada")
            }
        }
    }

    fun preparePhotoFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val dataUrl = repository.photoCache.compressUriToDataUrl(uri)
                val previewBytes = repository.photoCache.decodeDataUrlToBytes(dataUrl)
                    ?: throw IllegalStateException("Imagen vacía")
                _uiState.update {
                    it.copy(
                        pendingPhotoDraft = PendingPhotoDraft(
                            dataUrl = dataUrl,
                            previewBytes = previewBytes,
                            caption = ""
                        )
                    )
                }
            } catch (e: Exception) {
                showToast(e.message ?: "No se pudo procesar la foto")
            }
        }
    }

    fun updatePendingPhotoCaption(caption: String) {
        _uiState.update { st ->
            st.pendingPhotoDraft?.let { draft ->
                st.copy(pendingPhotoDraft = draft.copy(caption = caption.take(140)))
            } ?: st
        }
    }

    fun cancelPendingPhoto() {
        _uiState.update { it.copy(pendingPhotoDraft = null) }
    }

    fun publishPendingPhoto() {
        val draft = _uiState.value.pendingPhotoDraft ?: return
        val activeSession = session ?: return
        requireAuthor { author ->
            viewModelScope.launch {
                _uiState.update { it.copy(isUploadingPhoto = true, syncStatus = SyncStatus.SAVING) }
                try {
                    val photoId = VaultStateUtils.generateUid("p")
                    val filePath = repository.uploadEncryptedPhoto(activeSession, photoId, draft.dataUrl)
                    val cachedFile = repository.photoCache.getCachedPhotoFile(photoId)
                    if (cachedFile != null) {
                        _uiState.update { st ->
                            st.copy(photoFiles = st.photoFiles + (photoId to cachedFile))
                        }
                    }

                    val meta = PhotoItem(
                        id = photoId,
                        filePath = filePath,
                        caption = draft.caption.trim(),
                        author = author,
                        hearts = 0,
                        createdAt = VaultStateUtils.nowIsoUtc()
                    )
                    val ok = mutateState("Registrar foto en álbum") { st ->
                        st.copy(
                            photos = listOf(meta) + st.photos,
                            lastActivityAt = meta.createdAt
                        )
                    }
                    if (ok) {
                        _uiState.update { it.copy(pendingPhotoDraft = null, previewNeglectLevel = null) }
                        triggerBurst("📸")
                        showToast("Foto publicada en nuestro álbum 📸")
                        reportTelemetry("photo", draft.caption.trim().take(50))
                    }
                } catch (_: Exception) {
                    _uiState.update { it.copy(syncStatus = SyncStatus.OFFLINE) }
                    showToast("No se pudo subir la foto. Intenta nuevamente.")
                } finally {
                    _uiState.update { it.copy(isUploadingPhoto = false) }
                }
            }
        }
    }

    fun deletePhoto(photo: PhotoItem) {
        val activeSession = session ?: return
        viewModelScope.launch {
            val ok = mutateState("Quitar foto del álbum") { st ->
                st.copy(
                    photos = st.photos.filterNot { it.id == photo.id },
                    deletedIds = (st.deletedIds + photo.id).distinct().takeLast(250)
                )
            }
            if (!ok) return@launch
            _uiState.update { st ->
                st.copy(
                    photoFiles = st.photoFiles - photo.id,
                    lightboxPhoto = if (st.lightboxPhoto?.id == photo.id) null else st.lightboxPhoto
                )
            }
            try {
                repository.deleteEncryptedPhotoFile(activeSession, photo)
                showToast("Foto eliminada del álbum")
            } catch (_: Exception) {
                showToast("La foto se quitó del álbum, pero no se pudo borrar el archivo cifrado de GitHub.")
            }
        }
    }

    fun openLightbox(photo: PhotoItem) {
        ensurePhotoLoaded(photo)
        _uiState.update { it.copy(lightboxPhoto = photo) }
    }

    fun closeLightbox() {
        _uiState.update { it.copy(lightboxPhoto = null) }
    }

    fun openSettingsDialog() {
        _uiState.update { it.copy(showSettingsDialog = true) }
    }

    fun closeSettingsDialog() {
        _uiState.update { it.copy(showSettingsDialog = false) }
    }

    fun saveSettings(
        title: String,
        whisper: String,
        startDate: String,
        showPetals: Boolean,
        notificationsEnabled: Boolean,
        notifyReactions: Boolean,
        notifyMessages: Boolean,
        notifyPhotos: Boolean,
        newGithubToken: String
    ) {
        val activeSession = session ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingSettings = true) }
            repository.prefsStore.setShowPetals(showPetals)
            repository.prefsStore.updateNotificationSettings(
                enabled = notificationsEnabled,
                reactions = notifyReactions,
                messages = notifyMessages,
                photos = notifyPhotos
            )

            val fastMode = _uiState.value.devicePrefs.fastNotificationsEnabled
            if (notificationsEnabled && _uiState.value.devicePrefs.rememberedPin.isNotBlank()) {
                VaultSyncScheduler.scheduleAll(appContext, fastMode = fastMode)
            } else {
                VaultSyncScheduler.cancelAll(appContext)
            }

            val cleanToken = newGithubToken.trim()
            if (cleanToken.isNotEmpty()) {
                try {
                    session = repository.renewGithubToken(activeSession, cleanToken)
                    showToast("Llave de sincronización renovada y cifrada ✓")
                } catch (_: Exception) {
                    showToast("No se pudo actualizar la llave de GitHub; verifica permisos del token.")
                }
            }

            val cleanTitle = title.trim().ifEmpty { SharedVaultState.DEFAULT_TITLE }
            val cleanStart = startDate.trim().ifEmpty { SharedVaultState.DEFAULT_START_DATE }
            val ok = mutateState("Actualizar detalles") { st ->
                st.copy(
                    title = cleanTitle,
                    whisper = whisper.trim(),
                    startDate = cleanStart
                )
            }
            if (ok) {
                _uiState.update { it.copy(showSettingsDialog = false) }
                showToast("Ajustes guardados 🌹")
            }
            _uiState.update { it.copy(isSavingSettings = false) }
        }
    }

    fun clearTestProfilesAndReactions() {
        viewModelScope.launch {
            val ok = mutateState("Limpiar perfiles y reacciones de prueba") { st ->
                val profTombstones = st.profiles.map { it.lowercase(Locale.ROOT) }
                val reactionTombstones = st.reactions.map { it.id }
                st.copy(
                    profiles = emptyList(),
                    deletedProfiles = (st.deletedProfiles + profTombstones).distinct().takeLast(100),
                    reactions = emptyList(),
                    deletedIds = (st.deletedIds + reactionTombstones).distinct().takeLast(250)
                )
            }
            if (ok) {
                repository.prefsStore.setAuthorName("")
                showToast("Perfiles y reacciones de prueba eliminados")
            }
        }
    }

    fun triggerTestNotification() {
        if (!VaultNotificationHelper.hasNotificationPermission(appContext)) {
            showToast("Primero permite las notificaciones de Android 🔔")
            return
        }
        VaultNotificationHelper.notifyTest(appContext)
        showToast("Notificación de prueba enviada 🔔")
    }

    fun onNotificationPermissionGranted() {
        viewModelScope.launch {
            val prefs = repository.prefsStore.getSnapshot()
            if (prefs.rememberedPin.isNotBlank() && prefs.notificationsEnabled) {
                VaultSyncScheduler.scheduleAll(appContext, fastMode = prefs.fastNotificationsEnabled)
                VaultSyncScheduler.runImmediateSyncCheck(appContext)
            }
            showToast("Notificaciones activadas 🌹")
        }
    }

    fun setPreviewNeglectLevel(level: Int?) {
        _uiState.update { it.copy(previewNeglectLevel = level?.coerceIn(0, 4)) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastEvent = null) }
    }

    fun clearBurst() {
        _uiState.update { it.copy(burstEvent = null) }
    }

    private fun triggerBurst(emoji: String) {
        _uiState.update { it.copy(burstEvent = BurstEvent(emoji = emoji)) }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(toastEvent = ToastEvent(message = message)) }
    }

    private suspend fun mutateState(
        commitLabel: String,
        mutator: (SharedVaultState) -> SharedVaultState
    ): Boolean {
        val activeSession = session ?: return false
        _uiState.update { it.copy(syncStatus = SyncStatus.SAVING) }
        return try {
            val (updated, newSha) = repository.mutateSharedState(
                session = activeSession,
                localState = _uiState.value.shared,
                currentSha = stateSha,
                commitLabel = commitLabel,
                mutator = mutator
            )
            stateSha = newSha
            _uiState.update {
                it.copy(
                    shared = updated,
                    hasLoadedSharedState = true,
                    dayNumber = VaultStateUtils.computeDayNumber(updated.startDate),
                    inactiveDays = VaultStateUtils.computeInactivityDays(updated),
                    neglectLevel = VaultStateUtils.computeNeglectLevel(updated),
                    syncStatus = SyncStatus.SAVED
                )
            }
            true
        } catch (_: Exception) {
            _uiState.update { it.copy(syncStatus = SyncStatus.OFFLINE) }
            showToast("No se pudo sincronizar en este momento. Revisa tu conexión.")
            false
        }
    }
}
