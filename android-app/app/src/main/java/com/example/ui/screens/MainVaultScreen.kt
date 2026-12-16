package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.notifications.VaultNotificationHelper
import com.example.ui.AppTab
import com.example.ui.SyncStatus
import com.example.ui.VaultUiState
import com.example.ui.VaultViewModel
import com.example.ui.components.AmbientPetalsOverlay
import com.example.ui.components.EmojiBurstOverlay
import com.example.ui.components.NeglectWebOverlay
import com.example.ui.components.watercolorRoseBackground
import com.example.ui.theme.AmberSyncing
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.SageOnline
import com.example.ui.theme.ToastBackground
import com.example.ui.theme.ToastText
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun MainVaultRoute(viewModel: VaultViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val palette = LocalRomanticPalette.current

    var hasNotificationPermission by remember {
        mutableStateOf(VaultNotificationHelper.hasNotificationPermission(context))
    }
    var isBatteryUnrestricted by remember {
        mutableStateOf(VaultNotificationHelper.isIgnoringBatteryOptimizations(context))
    }

    val batterySettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isBatteryUnrestricted = VaultNotificationHelper.isIgnoringBatteryOptimizations(context)
    }

    val requestIgnoreBatteryOptimizations: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
                batterySettingsLauncher.launch(intent)
            } catch (_: Exception) {
                try {
                    batterySettingsLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                }
            }
        }
        isBatteryUnrestricted = VaultNotificationHelper.isIgnoringBatteryOptimizations(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || VaultNotificationHelper.hasNotificationPermission(context)
        if (hasNotificationPermission) {
            viewModel.onNotificationPermissionGranted()
        }
    }

    val requestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasNotificationPermission = VaultNotificationHelper.hasNotificationPermission(context)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.preparePhotoFromUri(uri)
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val captured = pendingCameraUri
        pendingCameraUri = null
        if (success && captured != null) {
            viewModel.preparePhotoFromUri(captured)
        }
    }

    val launchCameraCapture: () -> Unit = {
        val uri = createTempCameraUri(context)
        pendingCameraUri = uri
        cameraCaptureLauncher.launch(uri)
    }

    LaunchedEffect(state.isUnlocked, state.devicePrefs.rememberedPin, state.devicePrefs.useWebOtaMode) {
        val shouldPromptNotif = state.isUnlocked ||
            (state.devicePrefs.useWebOtaMode && state.devicePrefs.rememberedPin.isNotBlank())
        if (shouldPromptNotif) {
            hasNotificationPermission = VaultNotificationHelper.hasNotificationPermission(context)
            if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(state.toastEvent?.id) {
        if (state.toastEvent != null) {
            delay(3200L)
            viewModel.clearToast()
        }
    }

    // Opción 1: Modo Híbrido Web OTA desde GitHub + Notificaciones Nativas de Android
    if (state.devicePrefs.useWebOtaMode) {
        WebOtaHostScreen(
            otaManager = viewModel.otaManager,
            otaInfo = state.otaInfo,
            isCheckingOta = state.isCheckingOta,
            otaReloadToken = state.otaReloadToken,
            devicePrefs = state.devicePrefs,
            hasNotificationPermission = hasNotificationPermission,
            activeTab = state.activeTab,
            webUiUnlocked = state.webUiUnlocked,
            reactionsCount = state.webReactionsCount,
            messagesCount = state.webMessagesCount,
            photosCount = state.webPhotosCount,
            pendingScrollTarget = state.pendingWebScrollTarget,
            toastEvent = state.toastEvent,
            onSelectTab = viewModel::selectTab,
            onWebPrefsSynced = viewModel::onWebPrefsSynced,
            onWebUiStateChanged = viewModel::onWebUiStateChanged,
            onCheckOtaNow = { viewModel.checkOtaUpdates(silentIfUpToDate = false) },
            onOpenNativeControlSheet = viewModel::openNativeOtaSheet,
            onConsumeScrollTarget = viewModel::consumeWebScrollTarget,
            onWebSeenSnapshot = viewModel::onWebSeenSnapshot
        )

        if (state.showNativeOtaSheet) {
            LaunchedEffect(Unit) {
                isBatteryUnrestricted = VaultNotificationHelper.isIgnoringBatteryOptimizations(context)
            }
            NativeOtaControlSheet(
                otaInfo = state.otaInfo,
                isCheckingOta = state.isCheckingOta,
                lastOtaMessage = state.lastOtaMessage,
                devicePrefs = state.devicePrefs,
                hasNotificationPermission = hasNotificationPermission,
                isBatteryUnrestricted = isBatteryUnrestricted,
                onCheckOtaNow = { viewModel.checkOtaUpdates(silentIfUpToDate = false) },
                onResetOtaBundle = viewModel::resetOtaToBundled,
                onToggleAutoCheckOta = viewModel::setAutoCheckOta,
                onToggleUseWebOtaMode = viewModel::setUseWebOtaMode,
                onRequestNotificationPermission = requestNotificationPermission,
                onUpdateNotificationSettings = viewModel::updateNotificationSettingsQuick,
                onToggleFastNotifications = viewModel::setFastNotificationsEnabled,
                onRequestIgnoreBatteryOptimizations = requestIgnoreBatteryOptimizations,
                onTestNotification = viewModel::triggerTestNotification,
                onDismiss = viewModel::closeNativeOtaSheet
            )
        }
        return
    }

    if (state.isCheckingRememberedPin) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .watercolorRoseBackground(palette),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = palette.rosePrimary)
        }
        return
    }

    if (!state.isUnlocked) {
        LockScreen(
            isUnlocking = state.isUnlocking,
            errorMessage = state.lockError,
            showPetals = state.devicePrefs.showPetals,
            onUnlock = viewModel::unlock
        )
        return
    }

    BackHandler(enabled = state.activeTab != AppTab.HOME) {
        viewModel.selectTab(AppTab.HOME)
    }

    UnlockedVaultShell(
        state = state,
        hasNotificationPermission = hasNotificationPermission,
        onSelectTab = viewModel::selectTab,
        onSyncNow = { viewModel.syncNow(announceNew = true) },
        onOpenIdentity = viewModel::openIdentityDialog,
        onOpenSettings = viewModel::openSettingsDialog,
        onLockNow = viewModel::lockNow,
        onExitNeglectPreview = { viewModel.setPreviewNeglectLevel(null) },
        onRequestNotificationPermission = requestNotificationPermission,
        onSendReaction = viewModel::sendReaction,
        onReplayLatestReaction = viewModel::replayLatestReaction,
        onSendMessage = viewModel::sendMessage,
        onDeleteMessage = viewModel::deleteMessage,
        onToggleItemReaction = viewModel::toggleItemReaction,
        onAddItemReply = viewModel::addItemReply,
        onDeleteItemReply = viewModel::deleteItemReply,
        onPickPhoto = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        },
        onTakePhoto = launchCameraCapture,
        onUpdateDraftCaption = viewModel::updatePendingPhotoCaption,
        onPublishDraft = viewModel::publishPendingPhoto,
        onCancelDraft = viewModel::cancelPendingPhoto,
        onEnsurePhotoLoaded = viewModel::ensurePhotoLoaded,
        onOpenLightbox = viewModel::openLightbox,
        onDeletePhoto = viewModel::deletePhoto,
        onBurstFinished = viewModel::clearBurst
    )

    if (state.showIdentityDialog) {
        IdentityPickerDialog(
            profiles = state.shared.profiles,
            currentAuthor = state.devicePrefs.authorName,
            onSelectProfile = viewModel::selectOrCreateProfile,
            onDeleteProfile = viewModel::deleteProfile,
            onDismiss = viewModel::dismissIdentityDialog
        )
    }

    if (state.showSettingsDialog) {
        SettingsDialog(
            shared = state.shared,
            devicePrefs = state.devicePrefs,
            previewNeglectLevel = state.previewNeglectLevel,
            hasNotificationPermission = hasNotificationPermission,
            isSaving = state.isSavingSettings,
            onSelectPreviewNeglectLevel = viewModel::setPreviewNeglectLevel,
            onRequestNotificationPermission = requestNotificationPermission,
            onTestNotification = viewModel::triggerTestNotification,
            onClearTestData = viewModel::clearTestProfilesAndReactions,
            onSwitchToWebOtaMode = { viewModel.setUseWebOtaMode(true) },
            onSave = viewModel::saveSettings,
            onDismiss = viewModel::closeSettingsDialog
        )
    }

    state.lightboxPhoto?.let { photo ->
        PhotoLightboxDialog(
            photo = photo,
            localFile = state.photoFiles[photo.id],
            onDismiss = viewModel::closeLightbox
        )
    }
}

@Composable
private fun UnlockedVaultShell(
    state: VaultUiState,
    hasNotificationPermission: Boolean,
    onSelectTab: (AppTab) -> Unit,
    onSyncNow: () -> Unit,
    onOpenIdentity: () -> Unit,
    onOpenSettings: () -> Unit,
    onLockNow: () -> Unit,
    onExitNeglectPreview: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSendReaction: (String, String) -> Unit,
    onReplayLatestReaction: () -> Unit,
    onSendMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onToggleItemReaction: (kind: String, itemId: String, emoji: String) -> Unit,
    onAddItemReply: (kind: String, itemId: String, text: String) -> Unit,
    onDeleteItemReply: (kind: String, itemId: String, replyId: String) -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onUpdateDraftCaption: (String) -> Unit,
    onPublishDraft: () -> Unit,
    onCancelDraft: () -> Unit,
    onEnsurePhotoLoaded: (com.example.data.PhotoItem) -> Unit,
    onOpenLightbox: (com.example.data.PhotoItem) -> Unit,
    onDeletePhoto: (com.example.data.PhotoItem) -> Unit,
    onBurstFinished: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    val neglectLevel = state.effectiveNeglectLevel

    Box(
        modifier = Modifier
            .fillMaxSize()
            .watercolorRoseBackground(palette)
    ) {
        AmbientPetalsOverlay(enabled = state.devicePrefs.showPetals)

        // Progressive cobwebs & moody vignette layer behind interactive cards (same z-index idea as CSS)
        NeglectWebOverlay()

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                VaultTopBar(
                    authorName = state.devicePrefs.authorName,
                    syncStatus = state.syncStatus,
                    onOpenIdentity = onOpenIdentity,
                    onSyncNow = onSyncNow,
                    onOpenSettings = onOpenSettings,
                    onLockNow = onLockNow
                )
            },
            bottomBar = {
                VaultBottomBar(
                    activeTab = state.activeTab,
                    reactionsCount = state.shared.reactions.size,
                    messagesCount = state.shared.messages.size,
                    photosCount = state.shared.photos.size,
                    onSelectTab = onSelectTab
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (neglectLevel > 0) {
                        item(key = "neglect_notice") {
                            NeglectNoticeBanner(
                                neglectLevel = neglectLevel,
                                inactiveDays = state.displayInactiveDays,
                                isPreview = state.previewNeglectLevel != null,
                                onExitPreview = onExitNeglectPreview
                            )
                        }
                    }

                    when (state.activeTab) {
                        AppTab.HOME -> {
                            item(key = "notif_banner") {
                                NotificationStatusCard(
                                    hasPermission = hasNotificationPermission,
                                    hasRememberedPin = state.devicePrefs.rememberedPin.isNotBlank(),
                                    notificationsEnabled = state.devicePrefs.notificationsEnabled,
                                    onRequestPermission = onRequestNotificationPermission,
                                    onOpenSettings = onOpenSettings
                                )
                            }
                            item(key = "hero_counter") {
                                HeroDayCounterCard(
                                    shared = state.shared,
                                    dayNumber = state.dayNumber,
                                    liveClock = state.liveClock
                                )
                            }
                            item(key = "home_reactions_preview") {
                                ReactionsSectionCard(
                                    reactions = state.shared.reactions,
                                    isSending = state.isSendingReaction,
                                    onSendReaction = onSendReaction,
                                    onReplayLatest = onReplayLatestReaction,
                                    showFullHistory = false
                                )
                            }
                        }

                        AppTab.REACTIONS -> {
                            item(key = "reactions_full") {
                                ReactionsSectionCard(
                                    reactions = state.shared.reactions,
                                    isSending = state.isSendingReaction,
                                    onSendReaction = onSendReaction,
                                    onReplayLatest = onReplayLatestReaction,
                                    showFullHistory = true
                                )
                            }
                        }

                        AppTab.MESSAGES -> {
                            item(key = "messages_full") {
                                MessagesSectionContent(
                                    messages = state.shared.messages,
                                    currentAuthor = state.devicePrefs.authorName,
                                    isSending = state.isSendingMessage,
                                    onSendMessage = onSendMessage,
                                    onDeleteMessage = onDeleteMessage,
                                    onToggleReaction = { id, emoji -> onToggleItemReaction("message", id, emoji) },
                                    onAddReply = { id, text -> onAddItemReply("message", id, text) },
                                    onDeleteReply = { id, repId -> onDeleteItemReply("message", id, repId) }
                                )
                            }
                        }

                        AppTab.PHOTOS -> {
                            item(key = "photos_full") {
                                PhotosSectionContent(
                                    photos = state.shared.photos,
                                    currentAuthor = state.devicePrefs.authorName,
                                    photoFiles = state.photoFiles,
                                    loadingPhotoIds = state.loadingPhotoIds,
                                    pendingDraft = state.pendingPhotoDraft,
                                    isUploading = state.isUploadingPhoto,
                                    onPickFromGallery = onPickPhoto,
                                    onTakeCameraPhoto = onTakePhoto,
                                    onUpdateDraftCaption = onUpdateDraftCaption,
                                    onPublishDraft = onPublishDraft,
                                    onCancelDraft = onCancelDraft,
                                    onEnsurePhotoLoaded = onEnsurePhotoLoaded,
                                    onOpenLightbox = onOpenLightbox,
                                    onDeletePhoto = onDeletePhoto,
                                    onToggleReaction = { id, emoji -> onToggleItemReaction("photo", id, emoji) },
                                    onAddReply = { id, text -> onAddItemReply("photo", id, text) },
                                    onDeleteReply = { id, repId -> onDeleteItemReply("photo", id, repId) }
                                )
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }

        EmojiBurstOverlay(
            burstEvent = state.burstEvent,
            onFinished = onBurstFinished
        )

        AnimatedVisibility(
            visible = state.toastEvent != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 94.dp, start = 20.dp, end = 20.dp)
        ) {
            state.toastEvent?.let { toast ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ToastBackground,
                    shadowElevation = 10.dp
                ) {
                    Text(
                        text = toast.message,
                        style = MaterialTheme.typography.labelMedium,
                        color = ToastText,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultTopBar(
    authorName: String,
    syncStatus: SyncStatus,
    onOpenIdentity: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onLockNow: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenIdentity)
                    .testTag("identity_pill_button"),
                shape = RoundedCornerShape(999.dp),
                color = palette.surfaceCard,
                border = BorderStroke(1.dp, palette.borderSoft),
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "🌷",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = authorName.ifBlank { stringResource(R.string.choose_my_name) },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = palette.roseDeep,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.writing_as),
                        tint = palette.textMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val (dotColor, statusText) = when (syncStatus) {
                    SyncStatus.ONLINE -> SageOnline to stringResource(R.string.sync_online)
                    SyncStatus.SYNCING -> AmberSyncing to stringResource(R.string.sync_syncing)
                    SyncStatus.SAVING -> AmberSyncing to stringResource(R.string.sync_saving)
                    SyncStatus.SAVED -> SageOnline to stringResource(R.string.sync_saved)
                    SyncStatus.OFFLINE -> palette.textMuted to stringResource(R.string.sync_offline)
                }

                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onSyncNow)
                        .testTag("sync_now_button"),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surfaceSolid,
                    border = BorderStroke(1.dp, palette.borderSoft)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = palette.surfaceSolid,
                    border = BorderStroke(1.dp, palette.borderSoft)
                ) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.cd_open_settings),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = palette.surfaceSolid,
                    border = BorderStroke(1.dp, palette.borderSoft)
                ) {
                    IconButton(
                        onClick = onLockNow,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("lock_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = stringResource(R.string.cd_lock_app),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VaultBottomBar(
    activeTab: AppTab,
    reactionsCount: Int,
    messagesCount: Int,
    photosCount: Int,
    onSelectTab: (AppTab) -> Unit
) {
    val palette = LocalRomanticPalette.current
    NavigationBar(
        containerColor = palette.surfaceSolid.copy(alpha = 0.96f),
        tonalElevation = 6.dp
    ) {
        NavigationBarItem(
            selected = activeTab == AppTab.HOME,
            onClick = { onSelectTab(AppTab.HOME) },
            modifier = Modifier.testTag("nav_home"),
            icon = {
                Icon(
                    imageVector = if (activeTab == AppTab.HOME) Icons.Filled.Home else Icons.Outlined.Home,
                    contentDescription = stringResource(R.string.nav_home)
                )
            },
            label = { Text(stringResource(R.string.nav_home)) },
            colors = navItemColors()
        )

        NavigationBarItem(
            selected = activeTab == AppTab.REACTIONS,
            onClick = { onSelectTab(AppTab.REACTIONS) },
            modifier = Modifier.testTag("nav_reactions"),
            icon = {
                BadgedBox(
                    badge = {
                        if (reactionsCount > 0) {
                            Badge(containerColor = palette.roseLight, contentColor = palette.roseDeep) {
                                Text(reactionsCount.coerceAtMost(99).toString())
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (activeTab == AppTab.REACTIONS) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Outlined.FavoriteBorder
                        },
                        contentDescription = stringResource(R.string.nav_reactions)
                    )
                }
            },
            label = { Text(stringResource(R.string.nav_reactions)) },
            colors = navItemColors()
        )

        NavigationBarItem(
            selected = activeTab == AppTab.MESSAGES,
            onClick = { onSelectTab(AppTab.MESSAGES) },
            modifier = Modifier.testTag("nav_messages"),
            icon = {
                BadgedBox(
                    badge = {
                        if (messagesCount > 0) {
                            Badge(containerColor = palette.roseLight, contentColor = palette.roseDeep) {
                                Text(messagesCount.coerceAtMost(99).toString())
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (activeTab == AppTab.MESSAGES) {
                            Icons.Filled.Mail
                        } else {
                            Icons.Outlined.MailOutline
                        },
                        contentDescription = stringResource(R.string.nav_messages)
                    )
                }
            },
            label = { Text(stringResource(R.string.nav_messages)) },
            colors = navItemColors()
        )

        NavigationBarItem(
            selected = activeTab == AppTab.PHOTOS,
            onClick = { onSelectTab(AppTab.PHOTOS) },
            modifier = Modifier.testTag("nav_photos"),
            icon = {
                BadgedBox(
                    badge = {
                        if (photosCount > 0) {
                            Badge(containerColor = palette.roseLight, contentColor = palette.roseDeep) {
                                Text(photosCount.coerceAtMost(99).toString())
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (activeTab == AppTab.PHOTOS) {
                            Icons.Filled.PhotoLibrary
                        } else {
                            Icons.Outlined.PhotoLibrary
                        },
                        contentDescription = stringResource(R.string.nav_photos)
                    )
                }
            },
            label = { Text(stringResource(R.string.nav_photos)) },
            colors = navItemColors()
        )
    }
}

@Composable
private fun navItemColors(): androidx.compose.material3.NavigationBarItemColors {
    val palette = LocalRomanticPalette.current
    return NavigationBarItemDefaults.colors(
        selectedIconColor = palette.roseDeep,
        selectedTextColor = palette.roseDeep,
        indicatorColor = palette.roseLight,
        unselectedIconColor = palette.textMuted,
        unselectedTextColor = palette.textMuted
    )
}

private fun createTempCameraUri(context: Context): Uri {
    val capturesDir = File(context.cacheDir, "captures").apply { if (!exists()) mkdirs() }
    val photoFile = File(capturesDir, "capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        photoFile
    )
}
