// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Isolated-process private browser for Android 9+. Its WebView profile never shares the normal
 * cookie/database directory and is erased when the task closes.
 */
public final class PrivateActivity extends Activity {
    private static final String TAG = "PrivateActivity";

    private static final int FILE_CHOOSER_REQUEST = 501;
    private static final String HOME = "https://median-private.invalid/";
    private static final long INITIAL_NAVIGATION_ACK_MS = 450L;
    private static final byte[] EMPTY = new byte[0];
    private static boolean privateDataDirectoryConfigured;
    private final AdBlockEngine adBlock = new AdBlockEngine();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable cookieResetFallback = new Runnable() {
        @Override public void run() { markCookieResetComplete(); }
    };
    private ExecutorService startupExecutor;
    private FilterSubscriptionStore filterStore;
    private FrameLayout webContainer;
    private WebView webView;
    private String homeToken;
    private EditText address;
    private ProgressBar progress;
    private volatile String pageHost = "";
    private String startedPageUrl = "";
    private boolean trustedHome;
    private boolean activityResumed;
    private volatile boolean activityDestroyed;
    private final StartupReadiness startupReadiness = new StartupReadiness(
            StartupReadiness.VIEW | StartupReadiness.FILTERS |
                    StartupReadiness.COOKIES | StartupReadiness.RESUMED);
    private final InitialNavigationGuard initialNavigationGuard = new InitialNavigationGuard();
    private boolean filterRulesReady;
    private boolean cookieResetStarted;
    private boolean cookieResetComplete;
    private boolean privateProfileReady;
    private String pendingInput;
    private String pendingEngine = "google";
    private Object predictiveBackCallback;
    private ValueCallback<Uri[]> fileChooserCallback;
    private WebView fileChooserView;
    private String fileChooserDocumentUrl = "";
    private boolean edgeNavigationEnabled;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT < 28) { finish(); return; }
        if (!ensurePrivateDataDirectory()) {
            Toast.makeText(this, getString(R.string.private_toast_isolated_dir_failed), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // 系统栏底色与隐私窗口深色底一致（E-18）：引用 Theme 的 dark token，不再私养一套色值。
        getWindow().setStatusBarColor(Theme.BACKGROUND_DARK);
        getWindow().setNavigationBarColor(Theme.BACKGROUND_DARK);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        edgeNavigationEnabled = getSharedPreferences("median_browser_v2", MODE_PRIVATE)
                .getBoolean("edge_navigation", true);
        startupExecutor = BackgroundExecutor.create(1, 4, "median-private-startup", false);
        beginFilterRuleLoad();
        buildUi();
        registerPredictiveBack();
        postAfterAttachedFrame(new Runnable() {
            @Override public void run() { initializePrivateWebView(); }
        });
    }

    private static synchronized boolean ensurePrivateDataDirectory() {
        // Keep the API boundary local: this method must never touch the normal profile on O.
        if (android.os.Build.VERSION.SDK_INT < 28) return false;
        if (privateDataDirectoryConfigured) return true;
        try {
            WebView.setDataDirectorySuffix("median_private");
            privateDataDirectoryConfigured = true;
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private void beginFilterRuleLoad() {
        try {
            startupExecutor.execute(new Runnable() {
                @Override public void run() {
                    FilterSubscriptionStore loadedStore = null;
                    String customRules = getSharedPreferences("median_browser_v2", MODE_PRIVATE)
                            .getString("custom_filter_rules", "");
                    try {
                        loadedStore = new FilterSubscriptionStore(getApplicationContext());
                        adBlock.updateRules(customRules, loadedStore.readEnabledRuleSources());
                    } catch (RuntimeException loadError) {
                        if (loadedStore != null) loadedStore.close();
                        loadedStore = null;
                        adBlock.updateRules(customRules, Collections.<String>emptyList());
                    }
                    final FilterSubscriptionStore completedStore = loadedStore;
                    if (activityDestroyed) {
                        if (completedStore != null) completedStore.close();
                        return;
                    }
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed || isFinishing()) {
                                if (completedStore != null) completedStore.close();
                                return;
                            }
                            filterStore = completedStore;
                            filterRulesReady = true;
                            startupReadiness.set(StartupReadiness.FILTERS, true);
                            completePrivateProfileReset();
                        }
                    });
                    ExecutorService completedExecutor = startupExecutor;
                    if (completedExecutor != null) completedExecutor.shutdown();
                }
            });
        } catch (RejectedExecutionException ignored) {
            if (!activityDestroyed) finishAndRemoveTask();
        }
    }

    /** Creates the private WebView directly, without an optional provider-callback gate. */
    private void initializePrivateWebView() {
        if (activityDestroyed || isFinishing() || webView != null || webContainer == null) return;
        WebView created = null;
        try {
            created = new WebView(this);
            created.setBackgroundColor(Theme.BACKGROUND_DARK);
            created.setFocusable(true);
            created.setFocusableInTouchMode(true);
            created.setClickable(true);
            created.setVerticalScrollBarEnabled(false);
            webView = created;
            configure(created);
            webContainer.removeAllViews();
            webContainer.addView(created, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (activityResumed) created.onResume();
            startupReadiness.set(StartupReadiness.VIEW, true);
            beginCookieReset();
            completePrivateProfileReset();
        } catch (RuntimeException creationError) {
            webView = null;
            if (created != null) try { created.destroy(); } catch (RuntimeException ignored) {}
            Toast.makeText(this, getString(R.string.private_toast_engine_init_failed), Toast.LENGTH_LONG).show();
            finishAndRemoveTask();
        }
    }

    private void beginCookieReset() {
        if (cookieResetStarted || webView == null || activityDestroyed) return;
        cookieResetStarted = true;
        try {
            CookieManager.getInstance().removeAllCookies(new ValueCallback<Boolean>() {
                @Override public void onReceiveValue(Boolean value) { markCookieResetComplete(); }
            });
        } catch (RuntimeException ignored) {
            markCookieResetComplete();
            return;
        }
        // Some vendor WebView builds lose the callback; the idempotent fallback prevents a blank page.
        handler.postDelayed(cookieResetFallback, 1500L);
    }

    private void markCookieResetComplete() {
        if (activityDestroyed || cookieResetComplete) return;
        cookieResetComplete = true;
        startupReadiness.set(StartupReadiness.COOKIES, true);
        handler.removeCallbacks(cookieResetFallback);
        completePrivateProfileReset();
    }

    private void completePrivateProfileReset() {
        if (privateProfileReady || activityDestroyed || isFinishing() || webView == null ||
                !cookieResetComplete || !filterRulesReady || !startupReadiness.claimPost()) return;
        Runnable complete = new Runnable() {
            @Override public void run() {
                if (!startupReadiness.begin() || activityDestroyed || isFinishing() || webView == null) return;
                finishPrivateProfileReset();
            }
        };
        postAfterAttachedFrame(complete);
    }

    private void postAfterAttachedFrame(final Runnable action) {
        final View target = webContainer;
        if (target == null) {
            handler.post(action);
        } else if (target.isAttachedToWindow()) {
            target.postOnAnimation(action);
        } else {
            target.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    view.removeOnAttachStateChangeListener(this);
                    view.postOnAnimation(action);
                }
                @Override public void onViewDetachedFromWindow(View view) {}
            });
        }
    }

    private void finishPrivateProfileReset() {
        privateProfileReady = true;
        CookieManager.getInstance().flush();
        clearPrivateProfileMetadata();
        webView.clearCache(true);
        String queuedInput = pendingInput;
        String queuedEngine = pendingEngine;
        pendingInput = null;
        pendingEngine = "google";
        if (queuedInput == null || queuedInput.trim().length() == 0) showHome();
        else loadInput(queuedInput, queuedEngine);
    }

    private void buildUi() {
        // 隐私窗口固定为深色外观：它是一个隔离会话，深色是「这不是普通窗口」的视觉信号之一。
        // 颜色统一引用 Theme 的 dark 侧取值，避免这里再养一套私有调色板（F-06/F-08/F-09）。
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BACKGROUND_DARK);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(7), dp(8), dp(7));
        BrowserIconView mask = icon(BrowserIconView.SHIELD, getString(R.string.private_a11y_shield));
        address = new EditText(this);
        address.setSingleLine(true);
        address.setHint(getString(R.string.private_search_hint));
        address.setHintTextColor(Theme.MUTED_DARK);
        address.setTextColor(Theme.TEXT_DARK);
        address.setTextSize(Theme.TEXT_ADDRESS_SP);
        // 常驻强调色描边：浅色网页加载后正文盖住深色顶栏，描边+盾形徽标让隐私模式仍然可辨识。
        GradientDrawable addressField = new GradientDrawable();
        addressField.setColor(Theme.FIELD_DARK);
        addressField.setCornerRadius(dp(22));
        addressField.setStroke(dp(1), Theme.ACCENT_DARK);
        address.setBackground(addressField);
        address.setPadding(dp(15), 0, dp(15), 0);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        BrowserIconView close = icon(BrowserIconView.CLOSE, getString(R.string.private_a11y_close));
        top.addView(mask, new LinearLayout.LayoutParams(dp(42), dp(44)));
        top.addView(address, new LinearLayout.LayoutParams(0, dp(44), 1f));
        top.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.ACCENT_DARK));
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        webContainer = new FrameLayout(this);
        webContainer.setBackgroundColor(Theme.BACKGROUND_DARK);
        LinearLayout startupSurface = new LinearLayout(this);
        startupSurface.setOrientation(LinearLayout.VERTICAL);
        startupSurface.setGravity(Gravity.CENTER);
        TextView startupName = new TextView(this);
        startupName.setText("median");
        startupName.setTextColor(Theme.TEXT_DARK);
        startupName.setTextSize(23f);
        startupName.setGravity(Gravity.CENTER);
        startupName.setLetterSpacing(0.08f);
        startupSurface.addView(startupName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView startupStatus = new TextView(this);
        startupStatus.setText(getString(R.string.private_status_creating));
        startupStatus.setTextColor(Theme.MUTED_DARK);
        startupStatus.setTextSize(12f);
        startupStatus.setGravity(Gravity.CENTER);
        startupStatus.setPadding(0, dp(8), 0, 0);
        startupSurface.addView(startupStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        webContainer.addView(startupSurface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(webContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        BrowserIconView back = icon(BrowserIconView.BACK, getString(R.string.chrome_action_back));
        BrowserIconView forward = icon(BrowserIconView.FORWARD, getString(R.string.chrome_action_forward));
        BrowserIconView home = icon(BrowserIconView.HOME, getString(R.string.private_a11y_home));
        BrowserIconView reload = icon(BrowserIconView.RELOAD, getString(R.string.chrome_action_reload));
        BrowserIconView info = icon(BrowserIconView.INFO, getString(R.string.private_a11y_info));
        BrowserIconView[] actions = new BrowserIconView[] { back, forward, home, reload, info };
        for (BrowserIconView action : actions) bottom.addView(action, new LinearLayout.LayoutParams(0, dp(52), 1f));
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        setContentView(root);
        installSystemBarInsets(root);

        address.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    loadInput(address.getText().toString());
                    address.clearFocus();
                    return true;
                }
                return false;
            }
        });
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finishAndRemoveTask(); } });
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (webView != null && webView.canGoBack()) webView.goBack(); } });
        forward.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (webView != null && webView.canGoForward()) webView.goForward(); } });
        home.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showHome(); } });
        reload.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (webView != null && privateProfileReady) webView.reload(); } });
        info.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(PrivateActivity.this, R.style.MedianAlertDialogDark).setTitle(getString(R.string.private_dialog_title))
                        .setMessage(getString(R.string.private_dialog_message))
                        .setPositiveButton(getString(R.string.chrome_action_got_it), null).show();
            }
        });
    }

    private void installSystemBarInsets(final View target) {
        if (target == null || android.os.Build.VERSION.SDK_INT < 30) return;
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        android.view.WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) controller.setSystemBarsAppearance(0,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        target.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View view, android.view.WindowInsets insets) {
                // The listener is registered only on R+, and may be invoked independently.
                if (android.os.Build.VERSION.SDK_INT < 30) return insets;
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            }
        });
        target.requestApplyInsets();
    }

    /** 路径图标按钮：与主界面 BrowserIconView 同源，替换掉跨 ROM 字形不一的 Unicode 字符（F-08）。 */
    private BrowserIconView icon(int icon, String description) {
        BrowserIconView view = new BrowserIconView(this, icon);
        view.setTintColor(Theme.TEXT_DARK);
        view.setContentDescription(description);
        return view;
    }

    private void configure(final WebView target) {
        WebSettings settings = target.getSettings();
        WebViewPolicy.applySecureDefaults(settings, WebSettings.LOAD_NO_CACHE);
        settings.setSupportMultipleWindows(false);
        String mobileUa = WebViewPolicy.mobileUserAgent(settings.getUserAgentString());
        if (!mobileUa.equals(settings.getUserAgentString())) settings.setUserAgentString(mobileUa);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(target, false);

        EdgeNavigationController.attach(target, new EdgeNavigationController.Callback() {
            @Override public boolean isEnabled() { return edgeNavigationEnabled; }
            @Override public boolean canGoBack() { return webView == target && target.canGoBack(); }
            @Override public boolean canGoForward() { return webView == target && target.canGoForward(); }
            @Override public void goBack() { if (webView == target) target.goBack(); }
            @Override public void goForward() { if (webView == target) target.goForward(); }
        });

        target.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || !request.isForMainFrame()) return false;
                String url = request.getUrl().toString();
                watchInitialNetworkNavigation(view, url);
                return handle(url);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                watchInitialNetworkNavigation(view, url);
                return handle(url);
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (activityDestroyed || view != webView) return;
                if (fileChooserCallback != null && fileChooserView == view) finishFileChooser(null);
                startedPageUrl = navigationDocumentUrl(url);
                if (InternalNavigationPolicy.shouldClearHomeTrust(isHome(url), url)) trustedHome = false;
                pageHost = host(url);
                if (!address.hasFocus()) address.setText(isHome(url) ? "" : url);
                refreshEdgeGestureExclusion();
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String accept = request == null ? "" : request.getRequestHeaders().get("Accept");
                return request != null && adBlock.shouldBlock(request.getUrl(), pageHost, accept, request.isForMainFrame())
                        ? new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(EMPTY)) : null;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return adBlock.shouldBlock(url, pageHost)
                        ? new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(EMPTY)) : null;
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                if (!activityDestroyed && view == webView)
                    Toast.makeText(PrivateActivity.this, getString(R.string.private_toast_ssl_failed), Toast.LENGTH_SHORT).show();
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (activityDestroyed || view != webView) return;
                if (!startedPageUrl.equals(navigationDocumentUrl(url))) return;
                initialNavigationGuard.acknowledge(url);
                refreshEdgeGestureExclusion();
                if (isHome(url)) verifyTrustedHome(view);
                String css = adBlock.cosmeticCssForHost(pageHost);
                if (css.length() > 0) view.evaluateJavascript("(function f(){var p=document.head||document.documentElement;if(!p){setTimeout(f,30);return;}var s=document.getElementById('__median_adblock');if(!s){s=document.createElement('style');s.id='__median_adblock';s.textContent=" + JSONObject.quote(css) + ";p.appendChild(s);}})();", null);
            }
        });
        target.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsPrompt(final WebView view, String url, String message,
                                                final String defaultValue, JsPromptResult result) {
                if (homeToken != null && homeToken.equals(message)) {
                    boolean accepted = result != null && view == webView && trustedHome &&
                            isHome(view.getUrl()) && defaultValue != null &&
                            defaultValue.startsWith("median://");
                    if (result != null) result.confirm("");
                    if (accepted) view.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed && view == webView && trustedHome && isHome(view.getUrl()))
                                handle(defaultValue);
                        }
                    });
                    return true;
                }
                return super.onJsPrompt(view, url, message, defaultValue, result);
            }
            @Override public void onProgressChanged(WebView view, int value) {
                if (activityDestroyed || view != webView) return;
                if (value > 10) initialNavigationGuard.acknowledge(view.getUrl());
                progress.setVisibility(value < 100 ? View.VISIBLE : View.GONE);
                progress.setProgress(value);
            }
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request) { if (request != null) request.deny(); }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                finishFileChooser(null);
                fileChooserCallback = callback;
                fileChooserView = view;
                fileChooserDocumentUrl = navigationDocumentUrl(view == null ? null : view.getUrl());
                try { startActivityForResult(params.createIntent(), FILE_CHOOSER_REQUEST); return true; }
                catch (Exception e) {
                    finishFileChooser(null);
                    Toast.makeText(PrivateActivity.this, getString(R.string.private_toast_file_picker_unavailable), Toast.LENGTH_SHORT).show();
                    return true;
                }
            }
        });
        target.setDownloadListener(new android.webkit.DownloadListener() {
            @Override public void onDownloadStart(String url, String userAgent, String disposition, String mime, long size) {
                Toast.makeText(PrivateActivity.this, getString(R.string.private_toast_download_blocked), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean handle(String url) {
        if (url == null) return false;
        Uri parsed;
        try { parsed = Uri.parse(url); } catch (RuntimeException ignored) { return true; }
        if ("median".equalsIgnoreCase(parsed.getScheme())) {
            if (!InternalNavigationPolicy.canHandleCommand(trustedHome, false)) return true;
            String action = parsed.getHost();
            if ("search".equals(action))
                loadInput(parsed.getQueryParameter("q"), parsed.getQueryParameter("engine"));
            else if ("bookmarks".equals(action))
                Toast.makeText(this, getString(R.string.private_toast_bookmark_blocked), Toast.LENGTH_SHORT).show();
            return true;
        }
        String scheme = parsed.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            try { NetworkSecurity.parseHttpUrl(url); return false; }
            catch (Exception invalid) {
                Toast.makeText(this, getString(R.string.private_toast_invalid_url), Toast.LENGTH_SHORT).show();
                return true;
            }
        }
        if ("about:blank".equalsIgnoreCase(url)) return false;
        if ("data".equalsIgnoreCase(scheme) || "about".equalsIgnoreCase(scheme)) {
            Toast.makeText(this, getString(R.string.private_toast_opaque_target_blocked), Toast.LENGTH_SHORT).show();
            return true;
        }
        confirmExternal(url);
        return true;
    }

    private void loadInput(String input) {
        loadInput(input, "google");
    }

    private void loadInput(String input, String engine) {
        String value = input == null ? "" : input.trim();
        if (value.length() == 0) return;
        if (webView == null || !privateProfileReady) {
            pendingInput = value;
            pendingEngine = engine == null ? "google" : engine;
            return;
        }
        trustedHome = false;
        if (OmniboxInput.isExplicitHttpUrl(value)) {
            try { loadNetworkUrl(UrlCleaner.cleanTracking(NetworkSecurity.parseHttpUrl(value).toString())); }
            catch (Exception invalid) { Toast.makeText(this, getString(R.string.private_toast_url_insecure), Toast.LENGTH_SHORT).show(); }
        } else if (OmniboxInput.looksLikeWebAddress(value)) {
            try { loadNetworkUrl(UrlCleaner.cleanTracking(NetworkSecurity.parseHttpsUrl(OmniboxInput.withDefaultHttpsScheme(value)).toString())); }
            catch (Exception invalid) { search(value, engine); }
        } else search(value, engine);
    }

    private void search(String query, String engine) {
        if (webView == null || !privateProfileReady) return;
        try {
            String encoded = URLEncoder.encode(query == null ? "" : query, "UTF-8");
            if ("baidu".equals(engine)) loadNetworkUrl("https://www.baidu.com/s?wd=" + encoded);
            else if ("bing".equals(engine)) loadNetworkUrl("https://www.bing.com/search?q=" + encoded);
            else loadNetworkUrl("https://www.google.com/search?q=" + encoded);
        } catch (Exception ignored) {
            if (BuildConfig.DEBUG) Log.w(TAG, "构建搜索地址失败", ignored);
        }
    }

    private void loadNetworkUrl(String url) {
        if (webView == null || !privateProfileReady || !isNetworkUrl(url)) return;
        webView.getSettings().setBlockNetworkLoads(false);
        watchInitialNetworkNavigation(webView, url);
        webView.loadUrl(url);
    }

    private void watchInitialNetworkNavigation(final WebView target, String url) {
        if (target == null || target != webView || !privateProfileReady || !isNetworkUrl(url)) return;
        try { NetworkSecurity.parseHttpUrl(url); }
        catch (Exception invalid) { return; }
        long generation = initialNavigationGuard.arm(url);
        if (generation != 0L) scheduleInitialNavigationRetry(target, generation, INITIAL_NAVIGATION_ACK_MS);
    }

    private void scheduleInitialNavigationRetry(final WebView target, final long generation, long delayMs) {
        if (generation == 0L) return;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (activityDestroyed || target != webView || !activityResumed ||
                        initialNavigationGuard.pendingGeneration() != generation) return;
                if (!target.isAttachedToWindow()) {
                    scheduleInitialNavigationRetry(target, generation, 220L);
                    return;
                }
                String retryUrl = initialNavigationGuard.claimRetry(generation);
                if (retryUrl.length() == 0) return;
                target.getSettings().setBlockNetworkLoads(false);
                if (retryUrl.equals(target.getUrl())) target.reload();
                else target.loadUrl(retryUrl);
            }
        }, Math.max(0L, delayMs));
    }

    private static boolean isNetworkUrl(String url) {
        return url != null && (url.regionMatches(true, 0, "https://", 0, 8) ||
                url.regionMatches(true, 0, "http://", 0, 7));
    }

    private static String navigationDocumentUrl(String url) {
        if (url == null) return "";
        int fragment = url.indexOf('#');
        return fragment < 0 ? url : url.substring(0, fragment);
    }

    private String homeToken() {
        if (homeToken == null) homeToken = UrlCleaner.randomToken();
        return homeToken;
    }

    private void showHome() {
        if (webView == null || !privateProfileReady) return;
        pageHost = "";
        trustedHome = true;
        webView.loadDataWithBaseURL(HOME, HomePage.html("google", Collections.<BrowserDataStore.Bookmark>emptyList(), true, homeToken()), "text/html", "UTF-8", HOME);
    }

    private void verifyTrustedHome(final WebView view) {
        if (view == null || activityDestroyed || view != webView) return;
        view.evaluateJavascript("(function(){var m=document.querySelector('meta[name=median-home-token]');return !!m&&m.content===" +
                JSONObject.quote(homeToken()) + ";})();", new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                try {
                    if (activityDestroyed || view != webView) {
                        trustedHome = false;
                        return;
                    }
                    trustedHome = "true".equals(value) && webView == view && isHome(view.getUrl());
                } catch (RuntimeException ignored) {
                    trustedHome = false;
                }
            }
        });
    }

    private void confirmExternal(final String url) {
        new AlertDialog.Builder(this, R.style.MedianAlertDialogDark).setTitle(getString(R.string.private_dialog_leave_title))
                .setMessage(getString(R.string.private_dialog_leave_message))
                .setPositiveButton(getString(R.string.chrome_action_continue), new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        try {
                            Intent intent;
                            if (url.regionMatches(true, 0, "intent:", 0, 7)) {
                                Intent parsed = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                                if (parsed.getData() == null) throw new IllegalArgumentException(getString(R.string.private_error_external_url_invalid));
                                intent = new Intent(Intent.ACTION_VIEW, parsed.getData());
                            } else intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                            intent.addCategory(Intent.CATEGORY_BROWSABLE);
                            intent.setComponent(null);
                            intent.setPackage(null);
                            intent.setSelector(null);
                            int unsafeGrants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
                            intent.setFlags(intent.getFlags() & ~unsafeGrants);
                            intent.setClipData(null);
                            startActivity(intent);
                        } catch (Exception ignored) { Toast.makeText(PrivateActivity.this, getString(R.string.private_toast_open_failed), Toast.LENGTH_SHORT).show(); }
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
    }

    private static boolean isHome(String url) { return UrlCleaner.isInternalPage(url, "median-private.invalid"); }

    private static String host(String url) {
        try { String value = Uri.parse(url).getHost(); return value == null ? "" : value; }
        catch (Exception ignored) { return ""; }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST && fileChooserCallback != null) {
            Uri[] result = null;
            try { result = WebChromeClient.FileChooserParams.parseResult(resultCode, data); }
            catch (RuntimeException ignored) {
                if (BuildConfig.DEBUG) Log.w(TAG, "解析文件选择结果失败", ignored);
            }
            WebView chooserView = fileChooserView;
            String current = chooserView == null ? null : chooserView.getUrl();
            if (chooserView == null || chooserView != webView || activityDestroyed ||
                    !fileChooserDocumentUrl.equals(navigationDocumentUrl(current))) result = null;
            finishFileChooser(result);
        }
    }

    private void finishFileChooser(Uri[] result) {
        ValueCallback<Uri[]> callback = fileChooserCallback;
        fileChooserCallback = null;
        fileChooserView = null;
        fileChooserDocumentUrl = "";
        if (callback != null) try { callback.onReceiveValue(result); } catch (RuntimeException ignored) {
            if (BuildConfig.DEBUG) Log.w(TAG, "回传文件选择结果失败", ignored);
        }
    }

    private void handlePrivateBack() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else finishAndRemoveTask();
    }

    private void refreshEdgeGestureExclusion() {
        WebView target = webView;
        if (target == null) return;
        EdgeNavigationController.updateSystemGestureExclusion(target, edgeNavigationEnabled,
                target.canGoBack(), target.canGoForward());
    }

    private void registerPredictiveBack() {
        if (android.os.Build.VERSION.SDK_INT < 33 || predictiveBackCallback != null) return;
        registerPredictiveBackApi33();
    }

    @android.annotation.TargetApi(33)
    private void registerPredictiveBackApi33() {
        final android.window.OnBackInvokedCallback callback = new android.window.OnBackInvokedCallback() {
            @Override public void onBackInvoked() { handlePrivateBack(); }
        };
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        predictiveBackCallback = callback;
    }

    private void unregisterPredictiveBack() {
        if (android.os.Build.VERSION.SDK_INT < 33 || predictiveBackCallback == null) return;
        try {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) predictiveBackCallback);
        } catch (RuntimeException ignored) {}
        predictiveBackCallback = null;
    }

    @Override public void onBackPressed() {
        handlePrivateBack();
    }

    @Override protected void onPause() {
        activityResumed = false;
        startupReadiness.set(StartupReadiness.RESUMED, false);
        if (webView != null) try { webView.onPause(); } catch (RuntimeException ignored) {}
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        edgeNavigationEnabled = getSharedPreferences("median_browser_v2", MODE_PRIVATE)
                .getBoolean("edge_navigation", true);
        refreshEdgeGestureExclusion();
        activityResumed = true;
        if (webView != null) try { webView.onResume(); } catch (RuntimeException ignored) {}
        startupReadiness.set(StartupReadiness.RESUMED, true);
        completePrivateProfileReset();
        long pendingNavigation = initialNavigationGuard.pendingGeneration();
        if (pendingNavigation != 0L && webView != null)
            scheduleInitialNavigationRetry(webView, pendingNavigation, 250L);
    }

    @Override protected void onDestroy() {
        activityResumed = false;
        activityDestroyed = true;
        unregisterPredictiveBack();
        handler.removeCallbacksAndMessages(null);
        if (startupExecutor != null) startupExecutor.shutdownNow();
        startupExecutor = null;
        finishFileChooser(null);
        if (webView != null) {
            WebView closing = webView;
            webView = null;
            try { closing.stopLoading(); closing.onPause(); closing.clearHistory(); closing.clearCache(true); } catch (RuntimeException ignored) {}
            closing.setWebChromeClient(null);
            closing.setWebViewClient(null);
            if (closing.getParent() instanceof ViewGroup) ((ViewGroup) closing.getParent()).removeView(closing);
            closing.destroy();
        }
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        clearPrivateProfileMetadata();
        if (filterStore != null) filterStore.close();
        super.onDestroy();
    }

    private void clearPrivateProfileMetadata() {
        WebStorage.getInstance().deleteAllData();
        GeolocationPermissions.getInstance().clearAll();
        try {
            WebViewDatabase database = WebViewDatabase.getInstance(this);
            database.clearHttpAuthUsernamePassword();
            database.clearFormData();
        } catch (RuntimeException ignored) {
            if (BuildConfig.DEBUG) Log.w(TAG, "清除隐私配置数据失败", ignored);
        }
    }
}
