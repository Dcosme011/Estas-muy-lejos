package com.dcosme.estasmylejos;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {

    private static final String APP_URL = "https://dcosme011.github.io/Estas-muy-lejos/";
    private static final String ALLOWED_HOST = "dcosme011.github.io";
    private static final String APK_VERSION_NAME = "1.0.1";
    private static final long LOAD_TIMEOUT_MS = 15000L;

    private WebView webView;
    private LinearLayout loadingOverlay;
    private LinearLayout offlineOverlay;
    private TextView offlineDetailText;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean pageHasError = false;
    private final Runnable loadTimeoutRunnable = () -> {
        if (!isFinishing() && loadingOverlay != null && loadingOverlay.getVisibility() == View.VISIBLE) {
            showErrorOverlay("La carga tardó demasiado. Verifica tu conexión.");
        }
    };

    private ValueCallback<Uri[]> pendingFileCallback;
    private Uri pendingCameraUri;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            ValueCallback<Uri[]> cb = pendingFileCallback;
            Uri camUri = pendingCameraUri;
            pendingFileCallback = null;
            pendingCameraUri = null;
            if (cb == null) return;

            Uri[] results = null;
            if (result.getResultCode() == Activity.RESULT_OK) {
                Intent data = result.getData();
                if (data != null && data.getData() != null) {
                    results = new Uri[] { data.getData() };
                } else if (camUri != null) {
                    results = new Uri[] { camUri };
                }
            }
            cb.onReceiveValue(results);
        });

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
            if (granted) {
                launchCameraCapture();
            } else {
                clearPendingFileCallback();
            }
        });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        loadingOverlay = findViewById(R.id.loadingOverlay);
        offlineOverlay = findViewById(R.id.offlineOverlay);
        offlineDetailText = findViewById(R.id.offlineDetailText);
        Button btnRetry = findViewById(R.id.btnRetryOffline);

        btnRetry.setOnClickListener(v -> startLoadingMainUrl());

        configureWebView();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
            hideLoadingOverlay();
        } else {
            startLoadingMainUrl();
        }
    }

    private void startLoadingMainUrl() {
        pageHasError = false;
        offlineOverlay.setVisibility(View.GONE);
        loadingOverlay.setVisibility(View.VISIBLE);
        armLoadTimeout();
        webView.loadUrl(APP_URL);
    }

    private void armLoadTimeout() {
        mainHandler.removeCallbacks(loadTimeoutRunnable);
        mainHandler.postDelayed(loadTimeoutRunnable, LOAD_TIMEOUT_MS);
    }

    private void cancelLoadTimeout() {
        mainHandler.removeCallbacks(loadTimeoutRunnable);
    }

    private void hideLoadingOverlay() {
        cancelLoadTimeout();
        if (loadingOverlay != null) {
            loadingOverlay.setVisibility(View.GONE);
        }
    }

    private void showErrorOverlay(String detail) {
        pageHasError = true;
        cancelLoadTimeout();
        if (loadingOverlay != null) {
            loadingOverlay.setVisibility(View.GONE);
        }
        if (offlineDetailText != null && detail != null && !detail.isEmpty()) {
            offlineDetailText.setText(detail);
        }
        if (offlineOverlay != null) {
            offlineOverlay.setVisibility(View.VISIBLE);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        webView.setBackgroundColor(Color.parseColor("#FDF7F9"));

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        String osRel = sanitizeAscii(Build.VERSION.RELEASE, "Android");
        String deviceName = sanitizeAscii(buildDeviceModelLabel(), "Android");
        String baseUa = settings.getUserAgentString();
        settings.setUserAgentString(
            baseUa + " EstasMuyLejosAPK/" + APK_VERSION_NAME + " (Android " + osRel + "; " + deviceName + ")"
        );

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String host = uri.getHost();
                if (host != null && host.equalsIgnoreCase(ALLOWED_HOST)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageHasError = false;
                offlineOverlay.setVisibility(View.GONE);
                armLoadTimeout();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (!pageHasError) {
                    hideLoadingOverlay();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    CharSequence desc = error != null ? error.getDescription() : "";
                    int code = error != null ? error.getErrorCode() : 0;
                    showErrorOverlay("No se pudo cargar la página (" + code + "): " + desc);
                }
            }

            @Override
            public void onReceivedHttpError(
                WebView view,
                WebResourceRequest request,
                WebResourceResponse errorResponse
            ) {
                if (request != null && request.isForMainFrame() && errorResponse != null && errorResponse.getStatusCode() >= 400) {
                    showErrorOverlay("Error HTTP " + errorResponse.getStatusCode() + " al abrir la web.");
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                int primary = error != null ? error.getPrimaryError() : -1;
                showErrorOverlay("Error de seguridad SSL (" + primary + "). Revisa la fecha y hora del celular o cambia de red.");
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                showErrorOverlay("El visor web se reinició. Toca Reintentar.");
                return true;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress >= 75 && !pageHasError) {
                    hideLoadingOverlay();
                }
            }

            @Override
            public boolean onShowFileChooser(
                WebView view,
                ValueCallback<Uri[]> filePathCallback,
                FileChooserParams fileChooserParams
            ) {
                clearPendingFileCallback();
                pendingFileCallback = filePathCallback;

                if (fileChooserParams != null && fileChooserParams.isCaptureEnabled()) {
                    if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                        launchCameraCapture();
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
                    }
                    return true;
                }

                launchGalleryPicker();
                return true;
            }
        });
    }

    private String sanitizeAscii(String raw, String fallback) {
        if (raw == null) return fallback;
        String cleaned = raw.replaceAll("[^a-zA-Z0-9 ._/-]", " ").replaceAll("\\s+", " ").trim();
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private String buildDeviceModelLabel() {
        String manufacturer = Build.MANUFACTURER != null ? Build.MANUFACTURER.trim() : "";
        String model = Build.MODEL != null ? Build.MODEL.trim() : "";
        if (!manufacturer.isEmpty() && model.toLowerCase().startsWith(manufacturer.toLowerCase())) {
            return model;
        }
        String joined = (manufacturer + " " + model).trim();
        return joined.isEmpty() ? "Android" : joined;
    }

    private void launchCameraCapture() {
        try {
            File camDir = new File(getCacheDir(), "camera");
            if (!camDir.exists() && !camDir.mkdirs()) {
                clearPendingFileCallback();
                return;
            }
            File photoFile = File.createTempFile("foto_", ".jpg", camDir);
            Uri uri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                photoFile
            );
            pendingCameraUri = uri;

            Intent captureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            captureIntent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            captureIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            fileChooserLauncher.launch(captureIntent);
        } catch (IOException | RuntimeException e) {
            clearPendingFileCallback();
        }
    }

    private void launchGalleryPicker() {
        try {
            Intent pickIntent = new Intent(Intent.ACTION_GET_CONTENT);
            pickIntent.addCategory(Intent.CATEGORY_OPENABLE);
            pickIntent.setType("image/*");
            fileChooserLauncher.launch(Intent.createChooser(pickIntent, "Elegir foto"));
        } catch (RuntimeException e) {
            clearPendingFileCallback();
        }
    }

    private void clearPendingFileCallback() {
        if (pendingFileCallback != null) {
            pendingFileCallback.onReceiveValue(null);
            pendingFileCallback = null;
        }
        pendingCameraUri = null;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        cancelLoadTimeout();
        clearPendingFileCallback();
        super.onDestroy();
    }
}
