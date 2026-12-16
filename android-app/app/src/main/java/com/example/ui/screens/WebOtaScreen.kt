package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.DevicePrefs
import com.example.data.OtaBundleInfo
import com.example.data.WebOtaManager
import com.example.notifications.VaultNotificationHelper
import com.example.ui.AppTab
import com.example.ui.ToastEvent
import com.example.ui.theme.AmberSyncing
import com.example.ui.theme.LocalRomanticPalette
import com.example.ui.theme.SageOnline
import com.example.ui.theme.ToastBackground
import com.example.ui.theme.ToastText
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val BRIDGE_SCRIPT_TAG = """
<style id="apkModeNavStyle">
  html.apk-mode .app-shell {
    padding-top: 10px !important;
    padding-bottom: 24px !important;
  }
  html.apk-mode .apk-tab-hidden {
    display: none !important;
  }
  html.apk-mode[data-apk-tab="home"] .recent-reactions-strip {
    display: none !important;
  }
  html.apk-mode .section-card {
    margin-top: 14px;
  }
</style>
<script>
(function() {
  if (window.__ESTAS_MUY_LEJOS_BRIDGE_INSTALLED__) return;
  window.__ESTAS_MUY_LEJOS_BRIDGE_INSTALLED__ = true;
  var PREFS_KEY = "estas_muy_lejos_device_v2";
  var SESSION_PIN_KEY = "estas_muy_lejos_pin_session_v1";
  var IGNORE_KEY = "estas_muy_lejos_ignore_telemetry_v1";

  try {
    document.documentElement.classList.add("apk-mode");
    document.documentElement.dataset.apkTab = "home";
    localStorage.removeItem(IGNORE_KEY);
  } catch (e) {}

  try {
    if (window.AndroidVaultBridge && typeof window.AndroidVaultBridge.getBootstrapStateJson === "function") {
      var boot = JSON.parse(window.AndroidVaultBridge.getBootstrapStateJson() || "{}");
      window.ESTAS_MUY_LEJOS_APK = {
        isApk: true,
        source: "apk",
        hasNativeNavbar: true,
        model: boot.model || "",
        osVersion: boot.osVersion || "",
        appVersion: boot.appVersion || "1.0"
      };
      var existing = {};
      try { existing = JSON.parse(localStorage.getItem(PREFS_KEY) || "{}") || {}; } catch (e) { existing = {}; }
      var changed = false;
      if (boot.deviceId && !existing.deviceId) { existing.deviceId = boot.deviceId; changed = true; }
      if (boot.authorName && !existing.authorName) { existing.authorName = boot.authorName; changed = true; }
      if (boot.rememberedPin && !existing.rememberedPin) { existing.rememberedPin = boot.rememberedPin; changed = true; }
      if (changed) {
        localStorage.setItem(PREFS_KEY, JSON.stringify(existing));
      }
    }
  } catch (e) {}

  window.__apkCurrentTab = "home";

  function applyApkTab(tabName, silent) {
    try {
      var tab = (tabName === "reactions" || tabName === "messages" || tabName === "photos") ? tabName : "home";
      window.__apkCurrentTab = tab;
      document.documentElement.classList.add("apk-mode");
      document.documentElement.dataset.apkTab = tab;

      var shell = document.getElementById("appShell");
      if (!shell) return;

      var hero = shell.querySelector(".hero-card");
      if (hero) {
        hero.classList.toggle("apk-tab-hidden", tab !== "home");
      }

      var cards = shell.querySelectorAll(".section-card");
      for (var i = 0; i < cards.length; i++) {
        var card = cards[i];
        var role = card.dataset.apkSection || "";
        if (!role) {
          if (card.querySelector("#emojiGrid, #reactionsCountBadge, #reactionForm")) {
            role = "reactions";
          } else if (card.querySelector("#messagesList, #messagesCountBadge, #messageForm")) {
            role = "messages";
          } else if (card.querySelector("#polaroidGrid, #photosCountBadge, #photoFileInput")) {
            role = "photos";
          } else {
            role = "extra";
          }
          card.dataset.apkSection = role;
        }

        var visible = false;
        if (role === "reactions") {
          visible = (tab === "home" || tab === "reactions");
        } else if (role === "messages") {
          visible = (tab === "messages");
        } else if (role === "photos") {
          visible = (tab === "photos");
        } else {
          visible = (tab === "home");
        }
        card.classList.toggle("apk-tab-hidden", !visible);
      }

      if (!silent) {
        try { window.scrollTo(0, 0); } catch (e) {}
        try {
          window.dispatchEvent(new CustomEvent("apk:tabchange", { detail: { tab: tab } }));
        } catch (e) {}
      }
    } catch (e) {}
  }

  window.__setApkTab = function(tabName, silent) {
    applyApkTab(tabName, Boolean(silent));
  };

  function notifyNativePrefs() {
    try {
      if (!window.AndroidVaultBridge || typeof window.AndroidVaultBridge.onWebPrefsChanged !== "function") return;
      var devJson = localStorage.getItem(PREFS_KEY) || "";
      var sessPin = sessionStorage.getItem(SESSION_PIN_KEY) || "";
      window.AndroidVaultBridge.onWebPrefsChanged(devJson, sessPin);
    } catch (e) {}
  }

  function parseBadgeCount(id) {
    var el = document.getElementById(id);
    if (!el) return 0;
    var m = (el.textContent || "").match(/\d+/);
    return m ? (parseInt(m[0], 10) || 0) : 0;
  }

  var lastUiSig = "";
  var uiSyncTimer = null;

  function syncUiStateToNative() {
    try {
      var appShell = document.getElementById("appShell");
      var unlocked = Boolean(appShell && !appShell.classList.contains("hidden"));
      var rCount = parseBadgeCount("reactionsCountBadge");
      var mCount = parseBadgeCount("messagesCountBadge");
      var pCount = parseBadgeCount("photosCountBadge");
      var neglect = parseInt((document.body && document.body.dataset && document.body.dataset.neglectLevel) || "0", 10) || 0;

      if (unlocked) {
        applyApkTab(window.__apkCurrentTab || "home", true);
      }

      var sig = [unlocked ? 1 : 0, rCount, mCount, pCount, neglect].join("|");
      if (sig === lastUiSig) return;
      lastUiSig = sig;

      if (window.AndroidVaultBridge && typeof window.AndroidVaultBridge.onWebUiStateChanged === "function") {
        window.AndroidVaultBridge.onWebUiStateChanged(unlocked, rCount, mCount, pCount, neglect);
      }
    } catch (e) {}
  }

  function scheduleUiSync() {
    if (uiSyncTimer) return;
    uiSyncTimer = setTimeout(function() {
      uiSyncTimer = null;
      syncUiStateToNative();
    }, 80);
  }

  var origSetItem = Storage.prototype.setItem;
  Storage.prototype.setItem = function(k, v) {
    if (k === IGNORE_KEY) return;
    origSetItem.apply(this, arguments);
    if (k === PREFS_KEY || k === SESSION_PIN_KEY) {
      setTimeout(notifyNativePrefs, 30);
    }
  };

  var origRemoveItem = Storage.prototype.removeItem;
  Storage.prototype.removeItem = function(k) {
    origRemoveItem.apply(this, arguments);
    if (k === PREFS_KEY || k === SESSION_PIN_KEY) {
      setTimeout(notifyNativePrefs, 30);
    }
  };

  function startObserver() {
    try {
      if (!document.body || window.__apkObserverInstalled) return;
      window.__apkObserverInstalled = true;
      var observer = new MutationObserver(scheduleUiSync);
      observer.observe(document.body, {
        attributes: true,
        attributeFilter: ["class", "data-neglect-level"],
        subtree: true,
        childList: true,
        characterData: true
      });
      applyApkTab(window.__apkCurrentTab || "home", true);
      syncUiStateToNative();
    } catch (e) {}
  }

  function reportFileInputCapture(input) {
    try {
      if (!input || input.tagName !== "INPUT" || input.type !== "file") return;
      var hasCapture = input.hasAttribute("capture");
      var capVal = hasCapture ? (input.getAttribute("capture") || "environment") : "";
      if (window.AndroidVaultBridge && typeof window.AndroidVaultBridge.onFileInputClicked === "function") {
        window.AndroidVaultBridge.onFileInputClicked(hasCapture, capVal);
      }
    } catch (e) {}
  }

  try {
    var origInputClick = HTMLInputElement.prototype.click;
    HTMLInputElement.prototype.click = function() {
      reportFileInputCapture(this);
      return origInputClick.apply(this, arguments);
    };
  } catch (e) {}

  document.addEventListener("click", function(ev) {
    try {
      var el = ev.target;
      if (!el) return;
      if (el.tagName === "INPUT" && el.type === "file") {
        reportFileInputCapture(el);
        return;
      }
      if (el.closest) {
        var lbl = el.closest("label");
        if (lbl) {
          var targetInput = lbl.control || lbl.querySelector('input[type="file"]');
          if (targetInput) reportFileInputCapture(targetInput);
        }
      }
    } catch (e) {}
  }, true);

  window.addEventListener("DOMContentLoaded", function() {
    startObserver();
    setTimeout(notifyNativePrefs, 350);
    setTimeout(syncUiStateToNative, 450);
  });

  window.addEventListener("load", function() {
    startObserver();
    setTimeout(syncUiStateToNative, 200);
  });
})();
</script>
"""

private class AndroidVaultJsBridge(
    private val getDevicePrefs: () -> DevicePrefs,
    private val onWebPrefsChangedCallback: (deviceJson: String, sessionPin: String) -> Unit,
    private val onWebUiStateChangedCallback: (unlocked: Boolean, reactionsCount: Int, messagesCount: Int, photosCount: Int, neglectLevel: Int) -> Unit,
    private val onFileInputClickedCallback: (captureRequested: Boolean, captureMode: String) -> Unit,
    private val onWebSeenSnapshotCallback: (snapshotJson: String) -> Unit
) {
    @JavascriptInterface
    fun getBootstrapStateJson(): String {
        val prefs = getDevicePrefs()
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val fullModel = when {
            model.isEmpty() -> manufacturer.ifEmpty { "Android" }
            manufacturer.isEmpty() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
        return JSONObject().apply {
            put("deviceId", prefs.deviceId)
            put("authorName", prefs.authorName)
            put("rememberedPin", prefs.rememberedPin)
            put("model", fullModel)
            put("osVersion", Build.VERSION.RELEASE ?: "")
            put("appVersion", BuildConfig.VERSION_NAME)
        }.toString()
    }

    @JavascriptInterface
    fun onWebPrefsChanged(deviceJson: String, sessionPin: String) {
        onWebPrefsChangedCallback(deviceJson, sessionPin)
    }

    @JavascriptInterface
    fun onWebUiStateChanged(
        unlocked: Boolean,
        reactionsCount: Int,
        messagesCount: Int,
        photosCount: Int,
        neglectLevel: Int
    ) {
        onWebUiStateChangedCallback(unlocked, reactionsCount, messagesCount, photosCount, neglectLevel)
    }

    @JavascriptInterface
    fun onFileInputClicked(captureRequested: Boolean, captureMode: String) {
        onFileInputClickedCallback(captureRequested, captureMode)
    }

    @JavascriptInterface
    fun onWebSeenSnapshot(snapshotJson: String) {
        onWebSeenSnapshotCallback(snapshotJson)
    }
}

private fun AppTab.toWebTabKey(): String = when (this) {
    AppTab.HOME -> "home"
    AppTab.REACTIONS -> "reactions"
    AppTab.MESSAGES -> "messages"
    AppTab.PHOTOS -> "photos"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebOtaHostScreen(
    otaManager: WebOtaManager,
    otaInfo: OtaBundleInfo,
    isCheckingOta: Boolean,
    otaReloadToken: Long,
    devicePrefs: DevicePrefs,
    hasNotificationPermission: Boolean,
    activeTab: AppTab,
    webUiUnlocked: Boolean,
    reactionsCount: Int,
    messagesCount: Int,
    photosCount: Int,
    pendingScrollTarget: String?,
    toastEvent: ToastEvent?,
    onSelectTab: (AppTab) -> Unit,
    onWebPrefsSynced: (deviceJson: String, sessionPin: String) -> Unit,
    onWebUiStateChanged: (unlocked: Boolean, reactionsCount: Int, messagesCount: Int, photosCount: Int, neglectLevel: Int) -> Unit,
    onCheckOtaNow: () -> Unit,
    onOpenNativeControlSheet: () -> Unit,
    onConsumeScrollTarget: () -> Unit,
    onWebSeenSnapshot: (String) -> Unit
) {
    val palette = LocalRomanticPalette.current
    val context = LocalContext.current
    val latestPrefs by rememberUpdatedState(devicePrefs)
    val latestOnWebPrefsSynced by rememberUpdatedState(onWebPrefsSynced)
    val latestOnWebUiStateChanged by rememberUpdatedState(onWebUiStateChanged)
    val latestOnWebSeenSnapshot by rememberUpdatedState(onWebSeenSnapshot)
    val latestActiveTab by rememberUpdatedState(activeTab)

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val lastFileInputCapture = remember { AtomicBoolean(false) }
    val lastFileInputClickMs = remember { AtomicLong(0L) }

    // Zero-permission Android Photo Picker for <input type="file" accept="image/*">
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (cb != null) {
            cb.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        }
    }

    // Zero-permission system Camera capture for <input type="file" accept="image/*" capture="...">
    val cameraCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val cb = pendingFileCallback
        val capturedUri = pendingCameraUri
        pendingFileCallback = null
        pendingCameraUri = null
        if (cb != null) {
            cb.onReceiveValue(if (success && capturedUri != null) arrayOf(capturedUri) else null)
        }
    }

    // Reload WebView whenever a new OTA bundle is downloaded or reset
    LaunchedEffect(otaReloadToken) {
        if (otaReloadToken > 0L) {
            webViewRef?.let { wv ->
                wv.clearCache(true)
                wv.loadUrl(WebOtaManager.ENTRY_URL)
            }
        }
    }

    // Sync selected native bottom navbar tab into the WebView immediately
    LaunchedEffect(activeTab, webViewRef, webUiUnlocked) {
        if (webUiUnlocked) {
            val tabKey = activeTab.toWebTabKey()
            webViewRef?.evaluateJavascript(
                "window.__setApkTab && window.__setApkTab('$tabKey', false);",
                null
            )
        }
    }

    // Handle tap on a native Android notification -> switch tab & sync inside WebView
    LaunchedEffect(pendingScrollTarget, webViewRef) {
        val target = pendingScrollTarget ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val targetTab = when (target) {
            VaultNotificationHelper.TAB_REACTIONS -> AppTab.REACTIONS
            VaultNotificationHelper.TAB_MESSAGES -> AppTab.MESSAGES
            VaultNotificationHelper.TAB_PHOTOS -> AppTab.PHOTOS
            else -> AppTab.HOME
        }
        onSelectTab(targetTab)
        val tabKey = targetTab.toWebTabKey()
        val js = """
            (function() {
              try {
                if (window.__setApkTab) window.__setApkTab("$tabKey", false);
                var syncBtn = document.getElementById("btnSyncNow");
                if (syncBtn) syncBtn.click();
              } catch(e) {}
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
        onConsumeScrollTarget()
    }

    BackHandler(enabled = canGoBack || (webUiUnlocked && activeTab != AppTab.HOME)) {
        if (canGoBack) {
            webViewRef?.goBack()
        } else {
            onSelectTab(AppTab.HOME)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            pendingCameraUri = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgTop)
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact native top bar for OTA status, instant update check, and Android notifications
            OtaCompactTopBar(
                otaInfo = otaInfo,
                isCheckingOta = isCheckingOta,
                hasNotificationPermission = hasNotificationPermission,
                notificationsEnabled = devicePrefs.notificationsEnabled,
                hasRememberedPin = devicePrefs.rememberedPin.isNotBlank(),
                onCheckOtaNow = onCheckOtaNow,
                onOpenControlSheet = onOpenNativeControlSheet
            )

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .then(if (!webUiUnlocked) Modifier.navigationBarsPadding() else Modifier)
                    .testTag("ota_webview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            allowFileAccess = false
                            allowContentAccess = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            mediaPlaybackRequiresUserGesture = false
                            userAgentString = "$userAgentString EstasMuyLejosAPK/${BuildConfig.VERSION_NAME}"
                        }

                        addJavascriptInterface(
                            AndroidVaultJsBridge(
                                getDevicePrefs = { latestPrefs },
                                onWebPrefsChangedCallback = { devJson, sessPin ->
                                    latestOnWebPrefsSynced(devJson, sessPin)
                                },
                                onWebUiStateChangedCallback = { unlocked, rCount, mCount, pCount, neglect ->
                                    latestOnWebUiStateChanged(unlocked, rCount, mCount, pCount, neglect)
                                },
                                onFileInputClickedCallback = { captureRequested, _ ->
                                    lastFileInputCapture.set(captureRequested)
                                    lastFileInputClickMs.set(System.currentTimeMillis())
                                },
                                onWebSeenSnapshotCallback = { snapshotJson ->
                                    latestOnWebSeenSnapshot(snapshotJson)
                                }
                            ),
                            "AndroidVaultBridge"
                        )

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url ?: return null
                                if (url.host.equals(WebOtaManager.VIRTUAL_HOST, ignoreCase = true)) {
                                    return otaManager.openAssetResponse(
                                        rawPath = url.encodedPath ?: "/",
                                        htmlHeadInjection = BRIDGE_SCRIPT_TAG
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val url = request?.url ?: return false
                                // Keep virtual host inside WebView
                                if (url.host.equals(WebOtaManager.VIRTUAL_HOST, ignoreCase = true)) {
                                    return false
                                }
                                val scheme = url.scheme?.lowercase() ?: ""
                                if (scheme == "http" || scheme == "https") {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, url).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                    }
                                }
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                canGoBack = view?.canGoBack() == true
                                val tabKey = latestActiveTab.toWebTabKey()
                                view?.evaluateJavascript(
                                    "window.__setApkTab && window.__setApkTab('$tabKey', true);",
                                    null
                                )
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                pendingFileCallback?.onReceiveValue(null)
                                pendingFileCallback = filePathCallback

                                val recentJsCapture = lastFileInputCapture.getAndSet(false) &&
                                    (System.currentTimeMillis() - lastFileInputClickMs.get()) < 2500L
                                val shouldOpenCamera =
                                    (fileChooserParams?.isCaptureEnabled == true) || recentJsCapture

                                if (shouldOpenCamera) {
                                    try {
                                        val captureUri = createWebTempCameraUri(context)
                                        pendingCameraUri = captureUri
                                        cameraCaptureLauncher.launch(captureUri)
                                        return true
                                    } catch (_: ActivityNotFoundException) {
                                        pendingCameraUri = null
                                    } catch (_: Exception) {
                                        pendingCameraUri = null
                                    }
                                }

                                return try {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                    true
                                } catch (_: Exception) {
                                    pendingFileCallback?.onReceiveValue(null)
                                    pendingFileCallback = null
                                    false
                                }
                            }
                        }

                        webViewRef = this
                        loadUrl(WebOtaManager.ENTRY_URL)
                    }
                }
            )

            AnimatedVisibility(
                visible = webUiUnlocked,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                VaultBottomBar(
                    activeTab = activeTab,
                    reactionsCount = reactionsCount,
                    messagesCount = messagesCount,
                    photosCount = photosCount,
                    onSelectTab = onSelectTab
                )
            }
        }

        // Native toast overlay (for OTA status & Android notifications)
        AnimatedVisibility(
            visible = toastEvent != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = if (webUiUnlocked) 94.dp else 26.dp,
                    start = 20.dp,
                    end = 20.dp
                )
        ) {
            toastEvent?.let { toast ->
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
private fun OtaCompactTopBar(
    otaInfo: OtaBundleInfo,
    isCheckingOta: Boolean,
    hasNotificationPermission: Boolean,
    notificationsEnabled: Boolean,
    hasRememberedPin: Boolean,
    onCheckOtaNow: () -> Unit,
    onOpenControlSheet: () -> Unit
) {
    val palette = LocalRomanticPalette.current
    val notifHealthy = hasNotificationPermission && notificationsEnabled && hasRememberedPin

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = palette.surfaceSolid.copy(alpha = 0.96f),
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenControlSheet)
                    .testTag("ota_status_pill"),
                shape = RoundedCornerShape(999.dp),
                color = palette.surfaceSoft,
                border = BorderStroke(1.dp, palette.borderSoft)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isCheckingOta) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = palette.rosePrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = "Estado OTA",
                            tint = palette.roseDeep,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    val otaLabel = when {
                        isCheckingOta -> "Buscando OTA..."
                        otaInfo.hasDownloadedBundle -> "Web OTA • ${otaInfo.shortSha}"
                        else -> "Web OTA • Base"
                    }
                    Text(
                        text = otaLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onCheckOtaNow,
                    enabled = !isCheckingOta,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("ota_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Buscar actualización OTA",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenControlSheet)
                        .testTag("open_native_control_sheet"),
                    shape = RoundedCornerShape(999.dp),
                    color = if (notifHealthy) palette.surfaceSoft else palette.roseLight,
                    border = BorderStroke(
                        1.dp,
                        if (notifHealthy) palette.borderSoft else palette.rosePrimary
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (notifHealthy) SageOnline else AmberSyncing)
                        )
                        Icon(
                            imageVector = if (notifHealthy) {
                                Icons.Outlined.NotificationsActive
                            } else {
                                Icons.Outlined.NotificationsOff
                            },
                            contentDescription = "Notificaciones y OTA",
                            tint = palette.roseDeep,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (notifHealthy) "Avisos" else "Activar avisos",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.roseDeep
                        )
                    }
                }
            }
        }
    }
}

private fun createWebTempCameraUri(context: Context): Uri {
    val capturesDir = File(context.cacheDir, "captures").apply { if (!exists()) mkdirs() }
    val photoFile = File(capturesDir, "web_capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        photoFile
    )
}

