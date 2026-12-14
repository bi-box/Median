// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

import static com.xinyv.median.ByteFormat.humanBytes;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.app.DownloadManager;
import android.app.PictureInPictureParams;
import android.print.PrintManager;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Parcel;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.util.Rational;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.ViewPropertyAnimator;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.JsPromptResult;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebResourceError;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.WebViewNavigationWarmupCompat;
import androidx.webkit.WebViewStartupCompat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.security.MessageDigest;
import java.util.Iterator;

public final class MainActivity extends Activity implements Runnable {
    private static final String TAG = "MainActivity";
    private static final int FILE_CHOOSER_REQUEST = 401;
    private static final int BACKUP_EXPORT_REQUEST = 402;
    private static final int BACKUP_IMPORT_REQUEST = 403;
    private static final int WEB_PERMISSION_REQUEST = 404;
    private static final int GEOLOCATION_PERMISSION_REQUEST = 405;
    private static final int VAULT_UNLOCK_REQUEST = 406;
    private static final long VAULT_UNLOCK_WINDOW_MS = 105_000L;
    private static final int FULL_BACKUP_EXPORT_REQUEST = 407;
    private static final int FULL_BACKUP_IMPORT_REQUEST = 408;
    private static final int HOME_WALLPAPER_REQUEST = HomeCustomizationController.REQUEST_WALLPAPER;
    private static final int HOME_LOGO_REQUEST = HomeCustomizationController.REQUEST_LOGO;
    private static final int QR_SCAN_REQUEST = 411;
    private static final int DOWNLOAD_DIRECTORY_REQUEST = 412;
    private static final String PREFS = "median_browser_v2";
    private static final String HOME_URL = "https://median.invalid/";
    private static final String QR_URL = "https://median.invalid/scan";
    private static final String ERROR_URL = "https://median.invalid/error";
    private static final String STATE_WEBVIEW = "median.webview.state";
    private static final String STATE_TABS = "median.tabs.state";
    private static final String PREF_STARTUP_DIAGNOSTIC = "startup_diagnostic_v1";
    private static final int MAX_TABS = 64;
    // Automatic subscription refresh is useful after startup, but its network traffic should not
    // compete with the first page's remaining resources.
    private static final long FILTER_SUBSCRIPTION_IDLE_DELAY_MS = 3200L;
    // A cold Chromium provider can take longer than one frame to dispatch its first callback.
    // Retrying at 450 ms often opens a second socket before the original request is accepted;
    // wait long enough for the normal acknowledgement path and keep the retry one-shot.
    private static final long INITIAL_NAVIGATION_ACK_MS = 1400L;
    private static final int MAX_WEBVIEW_STATE_BYTES = 262144;
    private static final int MAX_TAB_METADATA_BYTES = 262144;
    private static final int MAX_SAVED_TAB_URL_CHARS = 16384;
    private static final int MAX_SAVED_TAB_TITLE_CHARS = 256;
    // The bridge is transported through window.prompt. Reject oversized messages before
    // JSONObject allocates a tree on the UI thread.
    private static final int SCRIPT_BRIDGE_MAX_MESSAGE_CHARS = 256 * 1024;
    private static final int SCRIPT_ASSET_MAX_BYTES = 8 * 1024 * 1024;
    private static final long SCRIPT_ASSET_TOTAL_MAX_BYTES = 32L * 1024L * 1024L;
    private static final byte[] EMPTY_RESPONSE = new byte[0];
    private static final String MODE_PERFORMANCE = "performance";
    private static final String MODE_STANDARD = "standard";
    private static final String MODE_POWER_SAVE = "power_save";

    // Track user navigation to prevent unwanted home page redirects
    private boolean userHasNavigated = false;
    /** A-12: rows the address bar suggestion strip may show, and per-source cap while merging. */
    private static final int ADDRESS_SUGGESTION_LIMIT = 5;
    private static final int ADDRESS_SUGGESTION_SOURCE_LIMIT = 3;

    private static final int SHEET_ROW_NAVIGATE = 0;
    private static final int SHEET_ROW_ACTION = 1;
    private static final int SHEET_ROW_TOGGLE_OFF = 2;
    private static final int SHEET_ROW_TOGGLE_ON = 3;
    // Rendered but inert: the action needs a loaded page or a different context.
    private static final int SHEET_ROW_DISABLED = 4;
    // Plain explanatory line: no switch, no chevron, no tap.
    private static final int SHEET_ROW_NOTE = 5;
    private static final int SHEET_TAG_SURFACE = 1;
    private static final int SHEET_TAG_HANDLE = 2;
    private static final int SHEET_TAG_PRIMARY = 3;
    private static final int SHEET_TAG_MUTED = 4;
    private static final int SHEET_TAG_ACCENT = 5;
    private static final int SHEET_TAG_ROW = 6;
    private static final int SHEET_TAG_PLAIN_SURFACE = 7;
    // C-03: a form sheet's input row and its submit button. Both need their own repaint rule: a
    // field sits on the field ramp (one step off the sheet surface), a submit button is filled.
    private static final int SHEET_TAG_FIELD = 8;
    private static final int SHEET_TAG_BUTTON = 9;
    /** A-10: vertical breathing room a chrome bar keeps above and below the address pill. */
    private static final int CHROME_ROW_PAD_DP = 4;
    // C-07: a sheet that is rebuilt (deep link return, toggle re-open) resumes where the user
    // left it. Keyed by title+subtitle, capped so long sessions cannot accumulate panels.
    private static final int SHEET_SCROLL_MEMORY_MAX = 16;
    // B-08: 设置内搜索的关键词→入口映射。关键词只放拼音/英文：本文件的裸中文字面量必须为 0
    // （E-19 / gate S1），中文别名走 settings_search_alias_*，只参与匹配、绝不当 UI 文案。
    // 落点标签一律取既有资源原文（结果行显示「显示方式」这类入口名，不另拼描述）。
    private static final String[][] SETTINGS_SEARCH_MAP = {
            { "ziti font", "display" },
            // 本应用没有代理设置页：proxy/daili 落到最近的网络类入口「浏览与搜索」。
            { "daili proxy", "network" },
            { "xiazai download", "downloads" },
            { "zhuti theme", "theme" },
            { "yinsi privacy", "privacy" },
    };
    // B-11: one wording per situation. Four variants of "there is no page" used to disagree
    // across the protection panel, page tools and site settings.
    private String unavailableNeedPage() { return getString(R.string.chrome_value_need_page); }
    private String unavailableUnsupported() { return getString(R.string.chrome_value_need_network_page); }
    private static final String PREF_COMMUNITY_NOTICE_SHOWN = "community_notice_shown_v1";
    private static final String GITHUB_URL = "https://github.com/bi-box/Median";
    private static final String TELEGRAM_URL = "https://telegram.me/MedianBeta";
    private String communityInfo() {
        return getString(R.string.settings_about_community_info, GITHUB_URL, TELEGRAM_URL);
    }

    // Palette lives in Theme so the browser chrome, the download centre and the private window
    // cannot drift apart again. These aliases keep the call sites readable.
    private static final int WHITE = Theme.BACKGROUND_LIGHT;
    private static final int TEXT = Theme.TEXT_LIGHT;
    private static final int MUTED = Theme.MUTED_LIGHT;
    private static final int SURFACE = Theme.SURFACE_LIGHT;
    private static final int BLUE = Theme.ACCENT_LIGHT;
    private static final int DARK_WEB = Theme.WEB_DARK;
    private static final int DARK_SHEET = Theme.SHEET_DARK;
    private static final int DARK_OVERLAY = Theme.SCRIM_PAGE;
    private static final int LIGHT_OVERLAY = 0x4D000000;
    private static final int DARK_BACKGROUND = Theme.BACKGROUND_DARK;
    private static final int DARK_CARD = Theme.CARD_DARK;
    private static final int DARK_SURFACE = Theme.SURFACE_DARK;
    private static final int DARK_TEXT = Theme.TEXT_DARK;
    private static final int DARK_MUTED = Theme.MUTED_DARK;
    private static final int DARK_ACCENT = Theme.ACCENT_DARK;

    private FrameLayout rootFrame;
    private FrameLayout browserChrome;
    /**
     * Chrome top bar. A FrameLayout, not the icon row itself, so the 2dp progress bar can sit at
     * its bottom edge and inherit every translation/alpha/visibility change (A-13); the icon row
     * inside keeps the horizontal weight layout.
     */
    private FrameLayout topBar;
    private LinearLayout topBarRow;
    private LinearLayout bottomBar;
    private View statusBarBackground;
    private View navigationBarBackground;
    private FrameLayout webContainer;
    private WebView webView;
    private EditText addressBar;
    private LinearLayout addressPill;
    private ProgressBar progressBar;
    private BrowserIconView backButton;
    private BrowserIconView forwardButton;
    private BrowserIconView tabButton;
    private BrowserIconView shieldButton;
    private BrowserIconView refreshButton;
    private View startupSurface;
    private TextView startupStatus;
    private ValueCallback<Uri[]> fileChooserCallback;
    private WebView fileChooserView;
    private String fileChooserDocumentUrl = "";
    private String homeToken;
    private String adPickToken;
    private String qrToken;
    private String errorToken;
    // Inline find bar: the platform's find dialog is a system-drawn strip with no match counter.
    private View findBar;
    private TextView findCounter;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final java.util.LinkedHashMap<String, Integer> sheetScrollMemory =
            new java.util.LinkedHashMap<String, Integer>(SHEET_SCROLL_MEMORY_MAX, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
                    return size() > SHEET_SCROLL_MEMORY_MAX;
                }
            };
    private ExecutorService startupExecutor;
    private StartupDataLoader startupDataLoader;
    private ExecutorService webViewStartupExecutor;
    private String webViewStartupDiagnostic;
    private ThreadPoolExecutor navigationExecutor;
    private ExecutorService scriptExecutor;
    private ExecutorService scriptNetworkExecutor;
    private UserScriptNetwork userScriptNetwork;
    private boolean activityResumed;
    private volatile boolean activityDestroyed;
    private boolean startupReady;
    private final long startupStartedAt = SystemClock.elapsedRealtime();
    private long startupReadyAt;
    private long startupNavigationAt;
    private volatile long scriptRegistrationGeneration;
    private final StartupReadiness startupReadiness = new StartupReadiness(
            StartupReadiness.VIEW | StartupReadiness.DATA | StartupReadiness.FILTERS | StartupReadiness.RESUMED);
    private Bundle startupSavedState;
    private String startupExternalUrl = "";
    private String startupScriptToken = "";
    private List<UserScriptStore.DocumentStartPayload> startupScriptPayloads = Collections.emptyList();
    private boolean startupScriptPayloadsApplied;
    private String pendingStartupInput;
    // The first navigation must not wait for the large local stores. Their decoded snapshots
    // are attached later on the UI thread and only refresh data that is actually visible.
    private boolean startupFastPosted;
    private boolean startupFastStarted;
    private boolean startupDataReady;
    private boolean startupCustomRulesReady;
    private boolean startupSessionPending;
    private long lastExecutorBusyToastAt;
    private boolean deferredStartupPending;
    private boolean deferredStartupComplete;
    private final Runnable deferredStartup = new Runnable() {
        @Override public void run() {
            deferredStartupPending = false;
            if (deferredStartupComplete || isFinishing() || !activityResumed) return;
            // Local rules start alongside provider initialization. Only subscription network
            // refresh waits for the completed page's idle window.
            if (!pageFinished || !isNetworkPage(currentPageUrl)) return;
            deferredStartupComplete = true;
            updateFilterSubscriptions(true);
        }
    };
    private View customView;
    private View activeOverlay;
    private View activeOverlayPanel;
    private boolean activeOverlaySheet;
    private boolean overlayDismissInProgress;
    // The close animation of the overlay being removed. Back during that window finishes the
    // close immediately instead of being dropped (C-06).
    private View overlayDismissingView;
    private View overlayDismissingPanel;
    private Runnable overlayDismissCompletion;
    private Runnable activeOverlayBackAction;
    private Runnable activeOverlayDismissAction;
    private Object predictiveBackCallback;
    private HomeCustomizationController homeCustomizationController;
    private Runnable bookmarkFolderRootBackAction;
    /**
     * Bookmark list page (D-03) state that has to survive the page being pushed off screen by a
     * sheet or dialog: the in-place refresh hook, the folder/query it shows, and the ListView
     * scroll offset so deleting one bookmark does not throw the list back to the top.
     */
    private static final class BookmarkPageState {
        FrameLayout overlay;
        ListView list;
        Runnable refresh;
        String folderId = BookmarkFolderStore.ROOT;
        String query = "";
        int scrollPosition;
        int scrollTop;
    }
    private BookmarkPageState bookmarkPageState;

    /**
     * Values carried through the bookmark editor's folder-picker round trip (C-05). The picker is a
     * second sheet, and this Activity keeps a single active overlay, so the editor cannot stay
     * mounted underneath it; the typed name/URL and the chosen folder survive here instead.
     */
    private static final class BookmarkEditorState {
        BrowserDataStore.Bookmark existing;
        String returnFolder = BookmarkFolderStore.ROOT;
        String folderId = BookmarkFolderStore.ROOT;
        String title = "";
        String url = "";
    }

    /**
     * One address-bar candidate (A-12). The ranking inputs are recorded while collecting so the
     * merge is a single comparator: exact prefix first, then how often the user went there, then
     * how recently.
     */
    private static final class AddressSuggestion {
        final String title;
        final String url;
        final boolean prefixMatch;
        final int visits;
        final long recency;

        AddressSuggestion(String title, String url, boolean prefixMatch, int visits, long recency) {
            this.title = title;
            this.url = url;
            this.prefixMatch = prefixMatch;
            this.visits = visits;
            this.recency = recency;
        }
    }

    private static final Comparator<AddressSuggestion> ADDRESS_SUGGESTION_ORDER =
            new Comparator<AddressSuggestion>() {
                @Override public int compare(AddressSuggestion a, AddressSuggestion b) {
                    if (a.prefixMatch != b.prefixMatch) return a.prefixMatch ? -1 : 1;
                    if (a.visits != b.visits) return a.visits > b.visits ? -1 : 1;
                    if (a.recency != b.recency) return a.recency > b.recency ? -1 : 1;
                    return 0;
                }
            };

    private Runnable filterCenterBackAction;
    private Runnable scriptCenterBackAction;
    private Runnable passwordMenuBackAction;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private int previousOrientation;
    private int previousSystemUi;

    private final AdBlockEngine adBlock = new AdBlockEngine();
    private AdBlockRuleLoader adBlockRuleLoader;
    private NavigationConnectionHints connectionHints;
    private UserScriptStore scriptStore;
    private final MediaResourceSniffer mediaSniffer = new MediaResourceSniffer();
    private long liveMediaCaptureSequence = -1L;
    private BrowserServices services;
    private BrowserDataStore dataStore;
    private BookmarkFolderStore bookmarkFolders;
    private HomeImageStore homeImages;
    private FaviconStore favicons;
    private SearchEngineStore searchEngines;
    private SiteSettingsStore siteSettingsStore;
    private DeviceProfile deviceProfile;
    private SharedPreferences prefs;
    private volatile boolean adBlockEnabled;
    private boolean desktopMode;
    private boolean nightMode;
    /** Follow system / light / dark. Resolved into {@link #nightMode} on create and on config change. */
    private String themeMode = ThemeMode.SYSTEM;
    private boolean edgeNavigationEnabled;
    private boolean httpsOnly;
    private boolean restoreTabs;
    private boolean acceptThirdPartyCookies;
    private String searchEngine;
    private volatile String performanceMode;
    private volatile Set<String> siteExceptions;
    private int blockedAtPageStart;
    private volatile boolean scriptDownloadInProgress;
    private final ConcurrentHashMap<WebView, String> scriptBridgeTokens = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, Long> scriptDocumentGenerations = new ConcurrentHashMap<WebView, Long>();
    private final ConcurrentHashMap<WebView, List<ScriptHandler>> scriptHandlers =
            new ConcurrentHashMap<WebView, List<ScriptHandler>>();
    private final ConcurrentHashMap<WebView, String> scriptTabIds = new ConcurrentHashMap<WebView, String>();
    private final ScriptTabStateStore scriptTabValues = new ScriptTabStateStore();
    private long scriptTabSequence;
    private final Set<WebView> documentStartScriptViews = ConcurrentHashMap.newKeySet();
    private volatile boolean filterUpdateInProgress;
    private boolean autoPictureInPicture;
    private boolean immersiveScrollChrome;
    private boolean clearDataOnExit;
    private boolean exitDataCleared;
    private boolean chromeHiddenByScroll;
    private boolean immersivePageLayout;
    private boolean immersiveGestureActive;
    private boolean immersiveGestureDirectionLocked;
    private boolean immersiveGestureVertical;
    private float immersiveGestureDownX;
    private float immersiveGestureDownY;
    private float immersiveGestureY;
    private float immersiveGestureOffset;
    private boolean immersiveGestureStartHidden;
    private boolean keyboardVisible;
    private int legacyKeyboardOverlap;
    private int systemKeyboardBottom;
    private boolean systemKeyboardVisible;
    private int systemInsetLeft;
    private int systemInsetTop;
    private int systemInsetRight;
    private int systemInsetBottom;
    private boolean cleanTrackingParameters;
    private boolean passwordAutofillEnabled;
    /**
     * A-10: window height in dp from {@code Configuration.screenHeightDp}. Everything that reserves
     * space for the chrome derives from it, so a rotated/split-screen window cannot end up with two
     * different bar heights on screen. Refreshed in {@link #onConfigurationChanged}.
     */
    private int screenHeightDp;
    private boolean passwordSavePromptsEnabled;
    private final CookieFlushScheduler cookieFlushScheduler = new CookieFlushScheduler();
    private boolean compatibilityDialogShowing;
    private String lastCompatibilityOfferHost = "";
    private long lastCompatibilityOfferAt;
    private boolean rendererRecoveryPending;
    // #53: renderer death on the scanner page is recovered by replacing the WebView and showing the
    // static failure page. Remember the cause across the UI-thread handoff to recoverFromRendererLoss().
    private boolean qrRendererFailurePending;
    private boolean qrRendererFailureCrashed;
    // A crash failure page must not auto-retry capture on every resume; a fresh menu entry clears it.
    private boolean qrScannerCrashFailureShown;
    // WebView request callbacks run off the UI thread. Never call WebView methods there.
    private volatile String currentPageUrl = HOME_URL;
    private volatile String currentPageHost = "";
    private boolean homeThemeRepairPending;
    private final ConcurrentHashMap<WebView, String> pageHosts = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, String> startedPageUrls = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, Boolean> adBlockActiveByView = new ConcurrentHashMap<WebView, Boolean>();
    private final ConcurrentHashMap<WebView, String> mobileUserAgents = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, String> appliedSiteSettings = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, InitialNavigationGuard> initialNavigationGuards =
            new ConcurrentHashMap<WebView, InitialNavigationGuard>();
    private final ConcurrentHashMap<WebView, NavigationGestureGuard> navigationGestureGuards =
            new ConcurrentHashMap<WebView, NavigationGestureGuard>();
    private final ConcurrentHashMap<WebView, String> navigationSourceDocuments = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, MainFrameNavigationContext> mainFrameNavigationContexts =
            new ConcurrentHashMap<WebView, MainFrameNavigationContext>();
    private final ConcurrentHashMap<WebView, String> popupSourceDocuments = new ConcurrentHashMap<WebView, String>();
    private final ConcurrentHashMap<WebView, Object> cosmeticInjected = new ConcurrentHashMap<WebView, Object>();
    private final Set<WebView> unresponsiveWebViews = ConcurrentHashMap.newKeySet();
    private final Set<WebView> trustedHomeViews = ConcurrentHashMap.newKeySet();
    private final Set<WebView> customHomeViews = ConcurrentHashMap.newKeySet();
    // Every showHome() render takes a new monotonic document generation; the per-view map says which
    // generation the view's current document has. A probe issued for an older generation must not
    // revoke the trust that the newer document established (r9: a restored document's probe killed the
    // freshly rendered home page's trust). Written on the UI thread, read from renderer callbacks.
    private long homeDocGeneration;
    private final ConcurrentHashMap<WebView, Long> homeDocGens = new ConcurrentHashMap<WebView, Long>();
    private final Set<WebView> adPickerViews = ConcurrentHashMap.newKeySet();
    private static final class AdPickerSession {
        final String documentUrl;
        AdPickerSession(String url) { documentUrl = navigationDocumentUrl(url); }
    }
    private final ConcurrentHashMap<WebView, AdPickerSession> adPickerSessions = new ConcurrentHashMap<WebView, AdPickerSession>();
    private final Set<WebView> qrScannerViews = ConcurrentHashMap.newKeySet();
    // Views currently showing the local error page, with the URL that actually failed.
    private final Set<WebView> errorViews = ConcurrentHashMap.newKeySet();
    private final Map<WebView, String> errorUrls = new ConcurrentHashMap<>();
    // A-05b: the error document is loaded with loadDataWithBaseURL, so the history slot keeps the
    // failed navigation's position but not its URL. This record survives leaving the page, which is
    // what back/forward needs to restore the address bar (see ErrorPageUrlSync).
    private final Map<WebView, Map<Integer, String>> errorSlotUrls = new ConcurrentHashMap<>();
    // Everything ErrorPage.html() needs beyond the URL, kept so a live theme switch can rebuild
    // the document instead of reloading the copy generated for the previous nightMode.
    private static final class ErrorPageState {
        final String description;
        final int code;
        final boolean sslFailure;
        ErrorPageState(int code, String description, boolean sslFailure) {
            this.code = code;
            this.description = description == null ? "" : description;
            this.sslFailure = sslFailure;
        }
    }
    private final Map<WebView, ErrorPageState> errorPages = new ConcurrentHashMap<>();
    // Survives the map entry (retry/navigation) so the chrome never shows an empty address while
    // the error page is on screen.
    private String lastFailedUrl = "";
    private final Set<String> faviconFetchQueued = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<WebView, String> renderedHomeKeys = new ConcurrentHashMap<WebView, String>();
    private String cachedHomeKey = "";
    private String cachedHomeHtml = "";

    private volatile long navigationSequence;
    private boolean pageCommitted;
    private boolean pageFinished;
    private PreparedInjection preparedInjection;
    private long injectedStartSequence = -1;
    private long injectedEndSequence = -1;
    private boolean chromeUpdatePending;
    private boolean progressUpdatePending;
    private boolean hotTrimPending;
    private int pendingProgress = 100;
    private int renderedProgress = -1;
    private String renderedAddress;
    /** Tab ring across the chrome: the WebView swallows TAB, so the toolbar needs an entry (E-06). */
    private View[] chromeFocusRing;
    /** True while the omnibox text came from a keystroke rather than from navigation. */
    private boolean addressBarEdited;
    /** Suppresses the TextWatcher while the app itself writes into the omnibox. */
    private boolean addressBarSyncing;
    /** A-12 suggestion strip; built once with the chrome and only re-filled while the user types. */
    private FrameLayout addressSuggestionHost;
    private LinearLayout addressSuggestionList;
    private Boolean renderedBackEnabled;
    private Boolean renderedForwardEnabled;
    private Integer renderedTabCount;
    private Boolean renderedShieldActive;
    private PermissionRequest pendingPermissionRequest;
    private String[] pendingWebPermissionResources;
    private WebView pendingPermissionView;
    private String pendingPermissionOrigin;
    private GeolocationPermissions.Callback pendingGeolocationCallback;
    private String pendingGeolocationOrigin;
    private WebView pendingGeolocationView;
    private Runnable pendingVaultAction;
    private Runnable pendingVaultCancelAction;
    private long vaultUnlockedUntil;
    private PasswordVault.Credential stagedCredential;
    private long stagedCredentialAt;
    private String lastCredentialOfferKey = "";
    private long lastCredentialOfferAt;
    private final Runnable vaultLock = new Runnable() {
        @Override public void run() {
            vaultUnlockedUntil = 0L;
            if (stagedCredential != null) stagedCredential.clear();
            stagedCredential = null;
            stagedCredentialAt = 0L;
            if (services != null) services.lockVault();
        }
    };

    private static final class PreparedInjection {
        final long sequence;
        final String url;
        final String startScript;
        final String endScript;

        PreparedInjection(long sequence, String url, String startScript, String endScript) {
            this.sequence = sequence;
            this.url = url;
            this.startScript = startScript;
            this.endScript = endScript;
        }
    }

    private static final class BrowserTab {
        String scriptTabId;
        String title;
        String url = HOME_URL;
        Bundle state;
        WebView liveView;
        long lastActiveAt;
        boolean pinned;
    }

    private final ArrayList<BrowserTab> tabs = new ArrayList<BrowserTab>();
    private final ArrayList<BrowserTab> closedTabs = new ArrayList<BrowserTab>();
    private int currentTabIndex = 0;

    @Override
    protected void onCreate(Bundle state) {
        // Select the real Activity theme before WebView or window content is constructed. WebView
        // reads isLightTheme to expose prefers-color-scheme to websites.
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        // Theme is tri-state: follow the system by default, with explicit light/dark overrides.
        // The legacy boolean is migrated once, keeping users who had forced dark.
        themeMode = ThemeMode.migrate(prefs.contains(ThemeMode.PREF_KEY),
                prefs.getString(ThemeMode.PREF_KEY, null),
                prefs.contains(ThemeMode.LEGACY_PREF_KEY),
                prefs.getBoolean(ThemeMode.LEGACY_PREF_KEY, false));
        nightMode = ThemeMode.isDark(themeMode, systemInDarkMode());
        setTheme(nightMode ? R.style.AppThemeDark : R.style.AppTheme);
        super.onCreate(state);
        // Prepare the provider before any WebView API, in parallel with native UI and disk work.
        beginWebViewStartup();
        Window window = getWindow();
        // Use modern surface colors instead of harsh white/black
        int startupChrome = nightMode ? 0xFF0A0D12 : 0xFFFAFBFC;
        window.setStatusBarColor(startupChrome);
        window.setNavigationBarColor(startupChrome);
        int layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        window.getDecorView().setSystemUiVisibility(layoutFlags | (nightMode ? 0 :
                (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            // DEFAULT letterboxes a fullscreen window around the camera cutout on some
            // devices. Showing/hiding the status bar would then still resize the page.
            attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }

        deviceProfile = DeviceProfile.detect(this);
        migrateLegacyLogoExample();
        homeImages = new HomeImageStore(this);
        favicons = new FaviconStore(this);
        searchEngines = new SearchEngineStore(prefs);
        adBlockEnabled = prefs.getBoolean("adblock", true);
        startupCustomRulesReady = !adBlockEnabled;
        startupReadiness.set(StartupReadiness.FILTERS, startupCustomRulesReady);
        desktopMode = prefs.getBoolean("desktop", false);
        edgeNavigationEnabled = prefs.getBoolean("edge_navigation", true);
        httpsOnly = prefs.getBoolean("https_only", true);
        restoreTabs = HomeOpenPolicy.restoresLast(prefs.getString("home_open_mode", ""),
                prefs.getBoolean("restore_tabs", false));
        acceptThirdPartyCookies = prefs.getBoolean("accept_third_party_cookies", false);
        searchEngine = prefs.getString("search_engine", "google");
        if (!searchEngines.contains(searchEngine)) searchEngine = "google";
        performanceMode = prefs.getString("performance_mode", MODE_STANDARD);
        autoPictureInPicture = prefs.getBoolean("auto_picture_in_picture", false);
        immersiveScrollChrome = prefs.getBoolean("immersive_scroll_chrome", true);
        clearDataOnExit = prefs.getBoolean("clear_data_on_exit", false);
        cleanTrackingParameters = prefs.getBoolean("clean_tracking_parameters", true);
        passwordAutofillEnabled = prefs.getBoolean("password_autofill", true);
        passwordSavePromptsEnabled = prefs.getBoolean("password_save_prompts", true);
        if (!MODE_PERFORMANCE.equals(performanceMode) && !MODE_POWER_SAVE.equals(performanceMode)) performanceMode = MODE_STANDARD;
        siteExceptions = new HashSet<String>(prefs.getStringSet("site_exceptions", new HashSet<String>()));
        services = new BrowserServices(this);
        startupExecutor = BackgroundExecutor.create(2, 8, "median-startup", false);
        navigationExecutor = BackgroundExecutor.create(1, 2, "median-navigation", true);
        scriptExecutor = BackgroundExecutor.create(1, 64, "median-work", false);
        scriptNetworkExecutor = BackgroundExecutor.create(3, 96, "median-network", false);
        connectionHints = new NavigationConnectionHints(uiHandler, prefs, adBlock,
                new NavigationConnectionHints.Host() {
                    @Override public boolean isCurrentPageCallback(WebView source, long sequence) {
                        return !exitDataCleared && MainActivity.this.isCurrentPageCallback(source, sequence);
                    }
                    @Override public boolean isAdBlockEnabled() { return adBlockEnabled; }
                });
        adBlockRuleLoader = new AdBlockRuleLoader(adBlock, prefs, services, uiHandler,
                new AdBlockRuleLoader.TaskQueue() {
                    @Override public boolean execute(Runnable task) { return executeTask(scriptExecutor, task); }
                }, new AdBlockRuleLoader.Listener() {
                    @Override public void onPublished(boolean notifyUser) { onAdBlockRulesLoaded(notifyUser); }
                    @Override public void onFailed() { onAdBlockRulesLoadFailed(); }
                });
        // Publish the small custom-rule snapshot first, then compile cached subscriptions in
        // the same background task. Neither operation waits for onPageFinished or uses the UI.
        rebuildAdBlockRulesAsync(false);

        BrowserTab first = new BrowserTab();
        tabs.add(first);
        // Start both disk decoders before constructing the view hierarchy and WebView. Previously
        // the synchronous Chromium startup completed first, so the advertised parallel path was
        // actually serialized on every cold launch.
        beginStartupLoad(state, getIntent());
        buildUi();
        registerPredictiveBack();
    }

    /**
     * Uses the provider's supported async protocol when available. The callback is always posted
     * to the main looper, so onCreate finishes building the native surface before it is delivered.
     */
    private void beginWebViewStartup() {
        webViewStartupExecutor = BackgroundExecutor.createStartup(1, 32, "median-webview-startup");
        WebViewStartupCompat.startUpWebView(webViewStartupExecutor, new WebViewStartupCompat.Callback() {
            @Override public void onSuccess(WebViewStartupCompat.Result result) {
                finishWebViewStartupExecutor();
                if (activityDestroyed || isFinishing()) return;
                webViewStartupDiagnostic = result.usedAsyncStartup()
                        ? getString(R.string.settings_compat_startup_async)
                        : getString(R.string.settings_compat_startup_compatible);
                if (result.getTotalTimeInUiThreadMillis() != null)
                    webViewStartupDiagnostic += " · UI " + result.getTotalTimeInUiThreadMillis() + " ms";
                if (result.getMaxTimePerTaskInUiThreadMillis() != null)
                    webViewStartupDiagnostic += getString(R.string.settings_compat_startup_max_task,
                            result.getMaxTimePerTaskInUiThreadMillis());
                postAfterUiTransition(new Runnable() {
                    @Override public void run() { initializeInitialWebView(); }
                });
            }

            @Override public void onFailure(Throwable error) {
                finishWebViewStartupExecutor();
                if (activityDestroyed || isFinishing()) return;
                // A real provider startup failure makes further WebView API calls unsafe.
                // Keep the native surface visible rather than retrying new WebView here.
                if (startupStatus != null) startupStatus.setText(getString(R.string.settings_compat_startup_failed));
            }
        });
    }

    private void finishWebViewStartupExecutor() {
        if (webViewStartupExecutor != null) webViewStartupExecutor.shutdown();
        webViewStartupExecutor = null;
    }

    /** Constructs the view only after provider preparation, or on the older-provider fallback. */
    private void initializeInitialWebView() {
        if (activityDestroyed || isFinishing() || webView != null || webContainer == null) return;

        webView = createConfiguredWebView();
        // Keep the startup surface until view construction has actually succeeded.
        if (startupSurface != null && startupSurface.getParent() == webContainer) {
            Motion.fadeOutStartup(startupSurface, reduceMotion(), new Runnable() {
                @Override public void run() {
                    if (startupSurface != null && startupSurface.getParent() == webContainer) {
                        webContainer.removeView(startupSurface);
                        startupSurface = null;
                    }
                }
            });
        } else {
            webContainer.removeAllViews();
        }

        final WebView initialView = webView;
        // Keep the startup surface above the newly created view until its short fade completes.
        webContainer.addView(initialView, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // WebView already renders through the provider's hardware pipeline. A temporary forced
        // layer duplicates its backing surface and delays the first useful frame on cold startup,
        // so let the view draw immediately while the startup surface fades away.
        initialView.setAlpha(1f);

        // configureWebView() runs before this field is assigned, so its generic renderer policy
        // cannot yet know that this is the visible tab. Promote it immediately after binding;
        // otherwise the first homepage/network navigation may run at background priority.
        applyPerformanceMode(webView);
        BrowserTab first = tabs.get(0);
        bindWebViewToTab(first, webView);
        first.lastActiveAt = SystemClock.uptimeMillis();
        if (activityResumed) webView.onResume();
        // Do not start a placeholder navigation here. maybeStartFastStartup() owns the first
        // useful navigation and can run before the background stores have finished decoding.
        startupReadiness.set(StartupReadiness.VIEW, true);
        updateChrome();
        maybeStartFastStartup();
        maybeCompleteStartup();
    }

    /** Starts the first useful page as soon as the native view and Activity are resumed. */
    private void maybeStartFastStartup() {
        if (startupReady || startupFastStarted || startupFastPosted || webView == null || !activityResumed ||
                !startupCustomRulesReady)
            return;
        startupFastPosted = true;
        final Runnable launch = new Runnable() {
            @Override public void run() {
                if (activityDestroyed || isFinishing() || webView == null || !activityResumed) {
                    startupFastPosted = false;
                    return;
                }
                startupFastPosted = false;
                startupFastStarted = true;
                Bundle savedState = startupSavedState;
                String externalUrl = startupExternalUrl;
                startupSavedState = null;
                startupExternalUrl = "";
                completeStartup(savedState, externalUrl);
            }
        };
        // An attached WebView is ready to accept the first navigation now. A second queue hop
        // adds main-thread latency without warming Chromium or improving renderer readiness.
        // Keep the attach-aware frame fallback for OEMs that resume before the first attach.
        if (webView.isAttachedToWindow()) launch.run();
        else postAfterUiTransition(launch);
    }

    /** Decodes larger user state away from the first-frame path. */
    private void beginStartupLoad(final Bundle savedState, Intent intent) {
        final String externalUrl = isExternalHttpIntent(intent) ? intent.getData().toString() : "";
        if (externalUrl.length() > 0) WebViewNavigationWarmupCompat.enqueueForStartup(externalUrl);
        startupSavedState = savedState;
        startupExternalUrl = externalUrl;
        startupDataLoader = new StartupDataLoader(getApplicationContext(), prefs, uiHandler,
                new StartupDataLoader.TaskQueue() {
                    @Override public boolean execute(Runnable task) { return executeTask(startupExecutor, task); }
                }, new StartupDataLoader.Listener() {
                    @Override public void onConnectionHintsReady(ConnectionHintsStore hints) {
                        if (activityDestroyed || exitDataCleared || !connectionHints.publishRestored(hints)) return;
                        if (webView != null && !pageFinished && isNetworkPage(currentPageUrl)) {
                            prepareNavigationConnections(currentPageUrl);
                            installConnectionHintScript(webView, currentPageUrl, true);
                        }
                    }

                    @Override public boolean onLoaded(StartupDataLoader.Result load) {
                        if (activityDestroyed || isFinishing()) return false;
                        dataStore = load.data;
                        bookmarkFolders = load.folders;
                        siteSettingsStore = load.sites;
                        scriptStore = load.scripts;
                        connectionHints.publishRestored(load.connectionHints);
                        startupScriptToken = load.scriptToken;
                        startupScriptPayloads = load.scriptPayloads;
                        startupDataReady = true;
                        startupReadiness.set(StartupReadiness.DATA, true);
                        onStartupDataReady();
                        maybeCompleteStartup();
                        return true;
                    }

                    @Override public void onFailed() {
                        if (activityDestroyed || isFinishing()) return;
                        toast(getString(R.string.settings_compat_local_data_unreadable));
                        finishAfterTransition();
                    }

                    @Override public void onWorkersFinished() {
                        if (startupExecutor != null) startupExecutor.shutdown();
                    }
                });
        startupDataLoader.start();
    }

    private void maybeCompleteStartup() {
        if (startupReady || startupFastPosted || startupFastStarted || webView == null ||
                !startupReadiness.claimPost()) return;
        postAfterUiTransition(new Runnable() {
            @Override public void run() {
                if (!startupReadiness.begin() || activityDestroyed || isFinishing() || webView == null) return;
                Bundle savedState = startupSavedState;
                String externalUrl = startupExternalUrl;
                startupSavedState = null;
                startupExternalUrl = "";
                completeStartup(savedState, externalUrl);
            }
        });
    }

    private void completeStartup(Bundle savedState, String externalUrl) {
        startupReady = true;
        startupReadyAt = SystemClock.elapsedRealtime();
        if (startupDataReady) installPreparedDocumentStartUserScripts(webView);
        boolean restoredTabs = restoreTabMetadata(savedState);
        BrowserTab active = tabs.get(currentTabIndex);
        Bundle webViewState = savedState == null ? null :
                (savedState.containsKey(STATE_WEBVIEW) ? savedState.getBundle(STATE_WEBVIEW) :
                        savedState.containsKey(STATE_TABS) ? null : savedState);
        String directInput = StartupNavigationPolicy.preferredInput(pendingStartupInput, externalUrl);
        pendingStartupInput = null;
        if (directInput.length() > 0) {
            // Typed input is newer than an external launch intent. Loading the homepage/session
            // first and this destination immediately afterwards recreates the cold-start race
            // fixed above, so execute only the selected direct navigation.
            startupSessionPending = false;
            loadInput(directInput);
        } else if (restoreWebViewState(webView, webViewState)) {
            startupSessionPending = false;
            active.url = webView.getUrl() == null ? HOME_URL : webView.getUrl();
            if (isHomeUrl(active.url)) {
                // A restored WebView can contain the placeholder homepage rendered before the
                // bookmark stores finished loading. Always rebuild internal home pages from the
                // now-ready stores so long-idle/process-death restores cannot show stale/empty data.
                renderedHomeKeys.remove(webView);
                showHome();
            } else if (isQrScannerUrl(active.url)) {
                showQrScannerPage();
            } else if (isNetworkPage(active.url)) {
                currentPageUrl = active.url;
                currentPageHost = hostOf(active.url);
                prepareNetworkDestination(webView, active.url, currentPageHost);
                watchInitialNetworkNavigation(webView, active.url);
            } else if (isOfflineUrl(active.url)) {
                currentPageUrl = active.url;
                currentPageHost = "";
                prepareOfflineDestination(webView, active.url);
            } else {
                currentPageUrl = active.url;
                currentPageHost = "";
                applyPageAccessPolicy(webView, active.url);
                appliedSiteSettings.remove(webView);
            }
        } else if (restoredTabs) {
            // Activity recreation is independent of the fresh-launch homepage preference.
            // Metadata also retains the selected URL if Chromium could not save its history.
            startupSessionPending = false;
            if (isHomeUrl(active.url)) showHome();
            else if (isQrScannerUrl(active.url)) showQrScannerPage();
            else loadNetworkUrl(webView, active.url);
        } else {
            startupSessionPending = restoreTabs && dataStore == null;
            if (!restoreStartupSession()) {
                active.url = configuredHomeUrl();
                if (isHomeUrl(active.url)) showHome();
                else loadNetworkUrl(webView, active.url);
            }
        }
        requestChromeUpdate();
        showCommunityNoticeOnFirstLaunch(savedState);
    }

    private boolean restoreStartupSession() {
        if (!restoreTabs || dataStore == null || webView == null) return false;
        List<BrowserDataStore.SessionTab> saved = dataStore.restoreSession();
        if (saved.isEmpty()) return false;
        // A restored session is a navigation too: nothing typed before it may own the omnibox.
        resetAddressEditing();
        tabs.clear();
        for (BrowserDataStore.SessionTab item : saved) {
            BrowserTab restored = new BrowserTab();
            restored.title = item.title;
            restored.url = item.url;
            restored.pinned = item.pinned;
            tabs.add(restored);
        }
        currentTabIndex = Math.min(dataStore.restoredSessionIndex(), tabs.size() - 1);
        BrowserTab active = tabs.get(currentTabIndex);
        bindWebViewToTab(active, webView);
        active.lastActiveAt = SystemClock.uptimeMillis();
        if (isHomeUrl(active.url)) showHome();
        else loadNetworkUrl(webView, active.url);
        return true;
    }

    /** Publishes decoded stores after first paint without replacing an active user navigation. */
    private void onStartupDataReady() {
        if (activityDestroyed || webView == null) return;
        installPreparedDocumentStartUserScripts(webView);
        if (startupSessionPending && isHomeUrl(currentPageUrl) && isHomeUrl(webView.getUrl())) {
            startupSessionPending = false;
            if (restoreStartupSession()) {
                requestChromeUpdate();
                return;
            }
        }
        // The cache key includes every persisted site setting. Publishing the stores does not
        // invalidate an identical default policy; avoid resending settings during the first load.
        // A real site override changes the key and is still applied below.
        // Only apply settings or show home if the current page matches what WebView is actually showing
        // AND the user hasn't navigated away from the initial state
        String actualUrl = webView.getUrl();
        if (!pageFinished && isNetworkPage(currentPageUrl)) prepareNavigationConnections(currentPageUrl);
        if (isNetworkPage(currentPageUrl) && isNetworkPage(actualUrl)) {
            applySiteSettings(webView, currentPageHost);
        } else if (!userHasNavigated && isHomeUrl(currentPageUrl) && isHomeUrl(actualUrl)) {
            showHome();
        }
    }

    /** Network refresh yields to page completion; local filtering is already initialized. */
    private void scheduleDeferredStartupWork() {
        if (!startupReady) return;
        if (deferredStartupComplete || deferredStartupPending) return;
        deferredStartupPending = true;
        uiHandler.postDelayed(deferredStartup, FILTER_SUBSCRIPTION_IDLE_DELAY_MS);
    }

    private boolean executeTask(ExecutorService executor, Runnable task) {
        if (executor == null || executor.isShutdown() || task == null) return false;
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException ignored) {
            long now = SystemClock.uptimeMillis();
            if (!activityDestroyed && now - lastExecutorBusyToastAt > 2500L) {
                lastExecutorBusyToastAt = now;
                uiHandler.post(new Runnable() {
                    @Override public void run() { if (!activityDestroyed) toast(getString(R.string.chrome_toast_worker_busy)); }
                });
            }
            return false;
        }
    }

    private boolean requireStartupReady() {
        if (startupReady) return true;
        long now = SystemClock.uptimeMillis();
        if (now - lastExecutorBusyToastAt > 1200L) {
            lastExecutorBusyToastAt = now;
            toast(getString(R.string.settings_compat_restoring_local_data));
        }
        return false;
    }

    private String homeToken() {
        if (homeToken == null) homeToken = UrlCleaner.randomToken();
        return homeToken;
    }

    private String adPickToken() {
        if (adPickToken == null) adPickToken = UrlCleaner.randomToken();
        return adPickToken;
    }

    private String qrToken() {
        if (qrToken == null) qrToken = UrlCleaner.randomToken();
        return qrToken;
    }

    private String errorToken() {
        if (errorToken == null) errorToken = UrlCleaner.randomToken();
        return errorToken;
    }

    /**
     * 2.1.5 wrote its editor example into real preferences before the user
     * pressed Save. Repair only the exact inconsistent legacy state once.
     */
    private void migrateLegacyLogoExample() {
        final String migrationKey = "home_logo_example_migrated_v216";
        if (prefs.getBoolean(migrationKey, false)) return;
        String code = LogoMarkup.clean(prefs.getString("home_logo_code", ""));
        String title = HomePageConfig.cleanTitle(prefs.getString("home_title", HomePageConfig.DEFAULT_TITLE));
        SharedPreferences.Editor editor = prefs.edit().putBoolean(migrationKey, true);
        if (LogoMarkup.LEGACY_GRADIENT_EXAMPLE.equals(code) && HomePageConfig.DEFAULT_TITLE.equals(title)) {
            editor.remove("home_logo_code");
            if ("custom".equals(prefs.getString("home_logo_style", "median")))
                editor.putString("home_logo_style", "median");
        }
        editor.apply();
    }

    private void buildUi() {
        screenHeightDp = getResources().getConfiguration().screenHeightDp;
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        int chromeBackground = nightMode ? DARK_BACKGROUND : WHITE;
        int chromeSurface = nightMode ? DARK_SURFACE : SURFACE;
        int chromeText = nightMode ? DARK_TEXT : TEXT;
        int chromeHint = nightMode ? DARK_MUTED : Theme.HINT_LIGHT;

        browserChrome = new FrameLayout(this);
        browserChrome.setBackgroundColor(chromeBackground);
        rootFrame.addView(browserChrome, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        topBar = new FrameLayout(this);
        topBar.setBackgroundColor(chromeBackground);
        topBarRow = new LinearLayout(this);
        topBarRow.setOrientation(LinearLayout.HORIZONTAL);
        topBarRow.setGravity(Gravity.CENTER_VERTICAL);
        // A compact bar keeps the 48dp pill only as long as it still fits with 4dp of breathing
        // room above and below; the row padding is what is left over, so padding + pill == bar.
        topBarRow.setPadding(dp(12), dp(chromeRowPadDp()), dp(12), dp(chromeRowPadDp()));
        topBar.addView(topBarRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        addressPill = new LinearLayout(this);
        addressPill.setOrientation(LinearLayout.HORIZONTAL);
        addressPill.setGravity(Gravity.CENTER_VERTICAL);
        addressPill.setPadding(dp(4), 0, dp(4), 0);
        addressPill.setBackground(roundRect(Theme.field(nightMode), 999));
        addressPill.setElevation(0.5f * getResources().getDisplayMetrics().density);
        // 地址栏是 chrome 上唯一没有可读名字的控件：读屏只剩一句输入框提示音，UI 自动化也找不到它。
        // 名字给在外层 pill 上而不是 EditText 上：后者会把 content-desc 当成整段文本念出来，
        // 顶掉当前的网址。
        addressPill.setContentDescription(getString(R.string.chrome_a11y_address_bar));

        shieldButton = iconButton(BrowserIconView.SHIELD, getString(R.string.chrome_title_protection));
        addressPill.addView(shieldButton, new LinearLayout.LayoutParams(dp(addressPillIconDp()), dp(addressPillIconDp())));

        addressBar = new EditText(this);
        addressBar.setSingleLine(true);
        addressBar.setTextSize(15.5f);
        addressBar.setTextColor(chromeText);
        addressBar.setHintTextColor(chromeHint);
        addressBar.setHint(getString(R.string.chrome_address_hint));
        addressBar.setSelectAllOnFocus(true);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setBackgroundColor(Color.TRANSPARENT);
        addressBar.setPadding(dp(8), 0, dp(8), 0);
        addressPill.addView(addressBar, new LinearLayout.LayoutParams(0, dp(addressPillDp()), 1f));

        refreshButton = iconButton(BrowserIconView.RELOAD, getString(R.string.chrome_action_reload));
        addressPill.addView(refreshButton, new LinearLayout.LayoutParams(dp(addressPillIconDp()), dp(addressPillIconDp())));
        topBarRow.addView(addressPill, new LinearLayout.LayoutParams(0, dp(addressPillDp()), 1f));

        topBar.setElevation(dp(8));
        browserChrome.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chromeBarHeight(), Gravity.TOP));

        // The progress bar rides inside the top bar at its bottom edge, so it covers the last 2dp
        // of the bar instead of the first 2dp of the page and follows the bar without any manual
        // translation bookkeeping (A-13).
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(nightMode ? DARK_ACCENT : BLUE));
        progressBar.setVisibility(View.GONE);
        topBar.addView(progressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(Theme.PROGRESS_DP), Gravity.BOTTOM));

        webContainer = new FrameLayout(this);
        webContainer.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        startupSurface = new LinearLayout(this);
        ((LinearLayout) startupSurface).setOrientation(LinearLayout.VERTICAL);
        ((LinearLayout) startupSurface).setGravity(Gravity.CENTER);
        startupSurface.setPadding(dp(24), dp(24), dp(24), dp(24));
        startupSurface.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        ImageView startupMark = new ImageView(this);
        startupMark.setImageResource(R.drawable.ic_launcher_foreground);
        startupMark.setContentDescription("Median");
        startupMark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        ((LinearLayout) startupSurface).addView(startupMark, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView startupName = new TextView(this);
        startupName.setText("median");
        startupName.setTextColor(chromeText);
        startupName.setTextSize(23f);
        startupName.setGravity(Gravity.CENTER);
        startupName.setLetterSpacing(0.08f);
        ((LinearLayout) startupSurface).addView(startupName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        startupStatus = new TextView(this);
        startupStatus.setText(getString(R.string.chrome_status_engine_starting));
        startupStatus.setTextColor(nightMode ? DARK_MUTED : MUTED);
        startupStatus.setTextSize(12f);
        startupStatus.setGravity(Gravity.CENTER);
        startupStatus.setPadding(0, dp(8), 0, 0);
        ((LinearLayout) startupSurface).addView(startupStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        webContainer.addView(startupSurface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Apply smooth fade-in animation to startup screen
        Motion.fadeInStartup(startupSurface, reduceMotion(), null);

        FrameLayout.LayoutParams pageParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        pageParams.topMargin = chromeBarHeight();
        pageParams.bottomMargin = chromeBarHeight();
        browserChrome.addView(webContainer, 0, pageParams);

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(dp(10), dp(4), dp(10), dp(4));
        bottomBar.setBackgroundColor(chromeBackground);
        bottomBar.setElevation(dp(8));

        backButton = iconButton(BrowserIconView.BACK, getString(R.string.chrome_action_back));
        forwardButton = iconButton(BrowserIconView.FORWARD, getString(R.string.chrome_action_forward));
        BrowserIconView home = iconButton(BrowserIconView.HOME, getString(R.string.chrome_action_home));
        tabButton = iconButton(BrowserIconView.TABS, getString(R.string.chrome_action_tabs));
        BrowserIconView menu = iconButton(BrowserIconView.MENU, getString(R.string.chrome_action_menu));
        BrowserIconView[] bottomButtons = new BrowserIconView[] { backButton, forwardButton, home, tabButton, menu };
        for (BrowserIconView button : bottomButtons) bottomBar.addView(button, new LinearLayout.LayoutParams(0, bottomBarButtonHeight(), 1f));
        installChromeFocusRing(addressBar, shieldButton, refreshButton, backButton, forwardButton,
                home, tabButton, menu);
        browserChrome.addView(bottomBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chromeBarHeight(), Gravity.BOTTOM));

        statusBarBackground = new View(this);
        navigationBarBackground = new View(this);
        statusBarBackground.setBackgroundColor(chromeBackground);
        navigationBarBackground.setBackgroundColor(chromeBackground);
        statusBarBackground.setElevation(dp(8));
        navigationBarBackground.setElevation(dp(8));
        browserChrome.addView(statusBarBackground, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        browserChrome.addView(navigationBarBackground, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM));

        buildAddressSuggestions();

        setContentView(rootFrame);
        installSystemBarInsets(rootFrame);

        addressBar.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH ||
                        (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    loadInput(addressBar.getText().toString());
                    hideKeyboard();
                    addressBar.clearFocus();
                    return true;
                }
                return false;
            }
        });
        // Only real keystrokes own the address text. Focus alone must stay syncable, otherwise a
        // link click or tab switch while the cursor sits in the omnibox leaves the old URL on
        // screen (A-05). Programmatic writes are guarded so they do not look like user edits.
        addressBar.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable text) {
                if (AddressBarSync.marksUserEdit(addressBarSyncing)) {
                    addressBarEdited = true;
                    refreshAddressSuggestions();
                } else if (!addressBarEdited) {
                    // Our own write while the strip is open makes the listed candidates stale.
                    hideAddressSuggestions();
                }
            }
        });
        addressBar.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) showBrowserChrome(false);
                Motion.focusPill(addressPill, hasFocus, reduceMotion());
                applyAddressPillFocus(hasFocus);
                if (hasFocus) {
                    // Entering edit mode starts from a clean slate: the pre-filled URL is not
                    // an edit, so the first navigation still refreshes the field.
                    addressBarEdited = false;
                    String url = currentPageUrl;
                    if (isInternalBrowserUrl(url) || "about:blank".equalsIgnoreCase(url))
                        setAddressBarText("");
                    else if (url != null && !url.contentEquals(addressBar.getText()))
                        setAddressBarText(url);
                    addressBar.selectAll();
                } else {
                    addressBarEdited = false;
                    updateAddressBar();
                }
            }
        });
        refreshButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView == null) return;
                if (pageLoading()) {
                    // Tapping the slot while a page is loading stops it; long press keeps reload.
                    webView.stopLoading();
                    renderedProgress = -1;
                    syncRefreshButton();
                    toast(getString(R.string.chrome_toast_load_stopped));
                    return;
                }
                if (errorViews.contains(webView) && isErrorUrl(currentPageUrl)) {
                    String failed = errorUrls.get(webView);
                    // A-05b: only "the error page is on screen" is cleared here; the failure record
                    // stays so returning to this history slot still shows the failed URL.
                    errorViews.remove(webView);
                    if (failed != null) loadInput(failed);
                    return;
                }
                if (isHomeUrl(currentPageUrl)) {
                    renderedHomeKeys.remove(webView);
                    showHome();
                } else if (isQrScannerUrl(currentPageUrl)) showQrScannerPage();
                else reloadWebView(webView);
            }
        });
        refreshButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (webView == null) return true;
                webView.stopLoading();
                toast(getString(R.string.chrome_toast_load_stopped));
                return true;
            }
        });
        shieldButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showProtectionPanel(); }
        });
        backButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView != null && webView.canGoBack()) {
                    goBackWebView(webView);
                    scheduleRestoredHomeRepair(webView);
                }
            }
        });
        forwardButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView != null && webView.canGoForward()) goForwardWebView(webView);
            }
        });
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openConfiguredHome(); }
        });
        home.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (consumeLongPressHint()) toast(getString(R.string.chrome_toast_long_press_new_tab));
                newTab();
                return true;
            }
        });
        tabButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTabs(); }
        });
        tabButton.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (consumeLongPressHint()) toast(getString(R.string.chrome_toast_long_press_new_tab));
                newTab();
                return true;
            }
        });
        menu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMainMenu(); }
        });
        // 光标本来就在地址栏里时，第二次点不会再触发 selectAllOnFocus，于是新输入会追加到旧地址
        // 后面拼成一条假 URL（A-05 的相邻症状）。只要当前不是用户编辑态，点一下就整段选中，
        // 让下一键输入替掉它；用户已在自己输入（dirty）时不动光标，免得抢走他正在改的那一段。
        addressBar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!addressBarEdited) addressBar.selectAll();
            }
        });
        applyChromeTheme();
    }


    /**
     * px height of one chrome bar (A-10). Every gap that has to clear the chrome — page margins,
     * drag travel, sheet bottom margin, suggestion strip — calls this instead of a literal.
     */
    private int chromeBarHeight() {
        return dp(Theme.chromeBarHeightDp(screenHeightDp, Theme.CHROME_BAR_DP));
    }

    /** dp height of the address pill: the bar keeps at least {@link #CHROME_ROW_PAD_DP} above and below. */
    private int addressPillDp() {
        return Math.min(Theme.ADDRESS_PILL_DP,
                Theme.chromeBarHeightDp(screenHeightDp, Theme.CHROME_BAR_DP) - 2 * CHROME_ROW_PAD_DP);
    }

    /** Row padding left over beside the pill, so padding + pill always adds up to the bar height. */
    private int chromeRowPadDp() {
        return (Theme.chromeBarHeightDp(screenHeightDp, Theme.CHROME_BAR_DP) - addressPillDp()) / 2;
    }

    /** Pill buttons shrink with the pill; 44dp in the compact bar still meets the touch minimum. */
    private int addressPillIconDp() {
        return Math.min(Theme.ICON_TARGET_DP, addressPillDp());
    }

    /**
     * Bottom icons fill the bar's content box: bar minus its 4+4dp padding. That is the 48dp touch
     * target in portrait and 44dp in the compact bar, so the glyphs sit close to the screen edge
     * instead of floating in the middle of a 64dp slab.
     */
    private int bottomBarButtonHeight() {
        return dp(Math.min(Theme.ICON_TARGET_DP,
                Theme.chromeBarHeightDp(screenHeightDp, Theme.CHROME_BAR_DP) - 2 * CHROME_ROW_PAD_DP));
    }

    /**
     * Re-applies the A-10 chrome geometry after the window changed shape. Rotation and split-screen
     * arrive through {@link #onConfigurationChanged} (the manifest handles those config changes), so
     * the bar heights, the pill inside them and the page insets have to be re-measured by hand.
     */
    private void applyChromeMetrics() {
        int barHeight = chromeBarHeight();
        if (topBar != null) {
            FrameLayout.LayoutParams topParams = (FrameLayout.LayoutParams) topBar.getLayoutParams();
            topParams.height = barHeight;
            topBar.setLayoutParams(topParams);
            if (topBarRow != null) {
                topBarRow.setPadding(dp(12), dp(chromeRowPadDp()), dp(12), dp(chromeRowPadDp()));
            }
            if (addressPill != null) {
                LinearLayout.LayoutParams pillParams = (LinearLayout.LayoutParams) addressPill.getLayoutParams();
                pillParams.height = dp(addressPillDp());
                addressPill.setLayoutParams(pillParams);
                for (int i = 0; i < addressPill.getChildCount(); i++) {
                    View child = addressPill.getChildAt(i);
                    LinearLayout.LayoutParams childParams = (LinearLayout.LayoutParams) child.getLayoutParams();
                    if (child == addressBar) {
                        childParams.height = dp(addressPillDp());
                    } else {
                        childParams.width = dp(addressPillIconDp());
                        childParams.height = dp(addressPillIconDp());
                    }
                    child.setLayoutParams(childParams);
                }
            }
        }
        if (bottomBar != null) {
            FrameLayout.LayoutParams bottomParams = (FrameLayout.LayoutParams) bottomBar.getLayoutParams();
            bottomParams.height = barHeight;
            bottomBar.setLayoutParams(bottomParams);
            int buttonHeight = bottomBarButtonHeight();
            for (int i = 0; i < bottomBar.getChildCount(); i++) {
                View child = bottomBar.getChildAt(i);
                LinearLayout.LayoutParams childParams = (LinearLayout.LayoutParams) child.getLayoutParams();
                childParams.height = buttonHeight;
                child.setLayoutParams(childParams);
            }
        }
        if (addressSuggestionHost != null) {
            FrameLayout.LayoutParams stripParams = (FrameLayout.LayoutParams) addressSuggestionHost.getLayoutParams();
            stripParams.topMargin = barHeight;
            stripParams.bottomMargin = barHeight;
            addressSuggestionHost.setLayoutParams(stripParams);
        }
        updatePageMargins();
    }

    private void installSystemBarInsets(final View target) {
        if (target == null) return;
        target.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View view, android.view.WindowInsets insets) {
                int imeBottom;
                boolean imeVisible;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                            android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    systemInsetLeft = bars.left;
                    systemInsetTop = bars.top;
                    systemInsetRight = bars.right;
                    systemInsetBottom = bars.bottom;
                    imeBottom = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                    imeVisible = insets.isVisible(android.view.WindowInsets.Type.ime());
                } else {
                    systemInsetLeft = insets.getStableInsetLeft();
                    systemInsetTop = insets.getStableInsetTop();
                    systemInsetRight = insets.getStableInsetRight();
                    systemInsetBottom = insets.getStableInsetBottom();
                    if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                        android.view.DisplayCutout cutout = insets.getDisplayCutout();
                        systemInsetLeft = Math.max(systemInsetLeft, cutout.getSafeInsetLeft());
                        systemInsetTop = Math.max(systemInsetTop, cutout.getSafeInsetTop());
                        systemInsetRight = Math.max(systemInsetRight, cutout.getSafeInsetRight());
                        systemInsetBottom = Math.max(systemInsetBottom, cutout.getSafeInsetBottom());
                    }
                    // On these releases adjustResize already removes the keyboard area from
                    // the window. Do not subtract its height a second time as root padding.
                    imeVisible = insets.getSystemWindowInsetBottom() > systemInsetBottom + dp(100);
                    imeBottom = 0;
                }
                systemKeyboardBottom = imeBottom;
                systemKeyboardVisible = imeVisible;
                applyPageInsets();
                return Build.VERSION.SDK_INT >= 30 ? insets : insets.consumeSystemWindowInsets();
            }
        });
        if (Build.VERSION.SDK_INT < 30) {
            target.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                private final android.graphics.Rect visibleFrame = new android.graphics.Rect();
                private final int[] location = new int[2];
                @Override public void onGlobalLayout() {
                    if (activityDestroyed) return;
                    target.getWindowVisibleDisplayFrame(visibleFrame);
                    target.getLocationOnScreen(location);
                    int overlap = Math.max(0, location[1] + target.getHeight() - visibleFrame.bottom);
                    // FULLSCREEN makes adjustResize ineffective on Android 8-10. Subtract
                    // only the keyboard portion still covering this window, not one already
                    // removed by the system. Status/nav changes never cross this threshold.
                    int next = overlap > dp(100) ? overlap : 0;
                    if (next == legacyKeyboardOverlap) return;
                    legacyKeyboardOverlap = next;
                    applyPageInsets();
                }
            });
        }
        target.requestApplyInsets();
    }

    private void applyPageInsets() {
        if (rootFrame == null) return;
        boolean fullSurface = immersivePageLayout || customView != null || isInPictureInPictureMode();
        keyboardVisible = systemKeyboardVisible || legacyKeyboardOverlap > 0;
        int imeBottom = Math.max(systemKeyboardBottom, legacyKeyboardOverlap);
        int top = fullSurface ? 0 : systemInsetTop;
        int bottom = fullSurface || keyboardVisible ? imeBottom : systemInsetBottom;
        if (rootFrame.getPaddingLeft() != systemInsetLeft || rootFrame.getPaddingTop() != top ||
                rootFrame.getPaddingRight() != systemInsetRight || rootFrame.getPaddingBottom() != bottom) {
            rootFrame.setPadding(systemInsetLeft, top, systemInsetRight, bottom);
        }
        updateChromeInsets();
    }

    /**
     * Full-page overlays are matched to {@link #rootFrame}, which gives up its status-bar padding
     * while the page is chrome-less (immersive). Without this delta their header starts at y=0, so
     * the title sits under the status bar and the close icon there is not tappable at all (P1).
     * Sheets are bottom-anchored and already add the same delta to their panel margins.
     */
    private int overlayTopInset() {
        if (rootFrame == null) return systemInsetTop;
        return Math.max(0, systemInsetTop - rootFrame.getPaddingTop());
    }

    private void updateChromeInsets() {
        if (topBar == null || bottomBar == null) return;
        int top = immersivePageLayout ? systemInsetTop : 0;
        int bottom = immersivePageLayout && !keyboardVisible ? systemInsetBottom : 0;
        FrameLayout.LayoutParams topParams = (FrameLayout.LayoutParams) topBar.getLayoutParams();
        FrameLayout.LayoutParams bottomParams = (FrameLayout.LayoutParams) bottomBar.getLayoutParams();
        if (topParams.topMargin != top) {
            topParams.topMargin = top;
            topBar.setLayoutParams(topParams);
        }
        if (bottomParams.bottomMargin != bottom) {
            bottomParams.bottomMargin = bottom;
            bottomBar.setLayoutParams(bottomParams);
        }
        // The progress bar is a child of the top bar now (A-13), so it needs no margin of its own.
        updateSystemBarBackgrounds();
        updatePageMargins();
    }

    private void updateSystemBarBackgrounds() {
        if (statusBarBackground == null || navigationBarBackground == null) return;
        FrameLayout.LayoutParams status = (FrameLayout.LayoutParams) statusBarBackground.getLayoutParams();
        FrameLayout.LayoutParams navigation = (FrameLayout.LayoutParams) navigationBarBackground.getLayoutParams();
        if (status.height != systemInsetTop) {
            status.height = systemInsetTop;
            statusBarBackground.setLayoutParams(status);
        }
        int bottom = keyboardVisible ? 0 : systemInsetBottom;
        if (navigation.height != bottom) {
            navigation.height = bottom;
            navigationBarBackground.setLayoutParams(navigation);
        }
        int visible = immersivePageLayout && !chromeHiddenByScroll && !isInPictureInPictureMode() ?
                View.VISIBLE : View.INVISIBLE;
        statusBarBackground.setVisibility(visible);
        navigationBarBackground.setVisibility(visible);
    }

    private void updatePageMargins() {
        if (webContainer == null) return;
        // Changing the viewport while WebView is tracking a finger changes its scroll
        // geometry mid-gesture. Commit the new space after UP/CANCEL instead.
        if (immersiveGestureActive && immersivePageLayout && !keyboardVisible &&
                customView == null && !isInPictureInPictureMode()) return;
        boolean fullscreen = isInPictureInPictureMode() || (immersivePageLayout && chromeHiddenByScroll);
        int top = fullscreen ? 0 : chromeBarHeight() + (immersivePageLayout ? systemInsetTop : 0);
        int bottom = fullscreen ? 0 : chromeBarHeight() +
                (immersivePageLayout && !keyboardVisible ? systemInsetBottom : 0);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) webContainer.getLayoutParams();
        if (params.topMargin == top && params.bottomMargin == bottom) return;
        // Native space is required here: an overlay makes a page's first and last
        // controls unreachable at its scroll limits. Resize once per chrome state,
        // never on scroll callbacks or on every toolbar animation frame.
        params.topMargin = top;
        params.bottomMargin = bottom;
        webContainer.setLayoutParams(params);
    }

    private void updateImmersivePageLayout() {
        if (webContainer == null || rootFrame == null) return;
        boolean next = immersiveScrollChrome && isNetworkPage(currentPageUrl);
        if (next == immersivePageLayout) return;
        immersivePageLayout = next;
        immersiveGestureActive = false;
        updatePageMargins();
        updateChromeInsets();
        applyPageInsets();
        if (!next) showBrowserChrome(false);
        else setImmersiveSystemBars(chromeHiddenByScroll);
        rootFrame.requestApplyInsets();
    }

    /** Keeps the page edge-to-edge while the scroll chrome is hidden. */
    private void setImmersiveSystemBars(boolean hidden) {
        hidden = hidden || customView != null || isInPictureInPictureMode();
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int bars = android.view.WindowInsets.Type.statusBars() |
                        android.view.WindowInsets.Type.navigationBars();
                controller.setSystemBarsBehavior(
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (hidden) controller.hide(bars); else controller.show(bars);
            }
            return;
        }

        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        int immersiveFlags = View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        flags &= ~immersiveFlags;
        // Root padding owns safe areas on every page. Keep these flags in ordinary mode
        // too, otherwise the system and root would both subtract the bar insets.
        flags |= View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (hidden) flags |= immersiveFlags;
        else {
            if (nightMode) {
                flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    private BrowserIconView iconButton(int icon, String description) {
        BrowserIconView button = new BrowserIconView(this, icon);
        button.setContentDescription(description);
        // Platform selectable drawables retain the Activity's original theme. Drawing the
        // bounded pressed halo in BrowserIconView keeps theme switches deterministic and avoids
        // a drawable allocation for every toolbar icon.
        button.setBackground(null);
        return button;
    }

    /**
     * Exposes a two-state row/tile as a real switch to assistive tech: role plus checked state,
     * instead of only wording the state into the content description (E-12).
     */
    private void applySwitchRole(View view, final boolean checked) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(checked);
            }
        });
    }

    /** Ties the chrome controls into one Tab ring in visual order. */
    private void installChromeFocusRing(View... views) {
        for (View view : views) if (view.getId() == View.NO_ID) view.setId(View.generateViewId());
        for (int i = 0; i < views.length; i++) {
            views[i].setNextFocusForwardId(views[(i + 1) % views.length].getId());
        }
        chromeFocusRing = views;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_TAB && event.getAction() == KeyEvent.ACTION_DOWN
                && chromeFocusRing != null && chromeFocusRing.length > 0
                && activeOverlay == null) {
            View focused = getCurrentFocus();
            // Two cases the platform cannot solve here: (1) inside the ring the default
            // traversal stalls on the last chrome stop instead of wrapping, and (2) the WebView
            // swallows TAB for in-page focus, so eleven TABs never left the page. Both are
            // handled explicitly so the chrome is always reachable from the keyboard (E-06).
            // The find bar owns TAB while it is up, otherwise the two would fight over the cursor.
            if (isInsideFindBar(focused)) return super.dispatchKeyEvent(event);
            int index = chromeFocusStopIndex(focused);
            int step = event.isShiftPressed() ? -1 : 1;
            int start = index >= 0 ? index : (event.isShiftPressed() ? chromeFocusRing.length : -1);
            if (requestChromeFocus(start, step)) return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * Moves focus to the next usable chrome stop. Disabled controls (back/forward on a first
     * page) cannot take focus, so a fixed one-step jump would stall on them.
     */
    private boolean requestChromeFocus(int from, int step) {
        if (chromeFocusRing == null || chromeFocusRing.length == 0) return false;
        for (int i = 1; i <= chromeFocusRing.length; i++) {
            int index = ((from + step * i) % chromeFocusRing.length + chromeFocusRing.length)
                    % chromeFocusRing.length;
            View stop = chromeFocusRing[index];
            if (stop.isEnabled() && stop.isFocusable() && stop.getVisibility() == View.VISIBLE
                    && stop.requestFocus()) {
                return true;
            }
        }
        return false;
    }

    private boolean isInsideFindBar(View view) {
        for (View current = view; current != null; ) {
            if (current == findBar) return true;
            android.view.ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    /** Ring index of the focused chrome control, or -1 when focus belongs to the page. */
    private int chromeFocusStopIndex(View view) {
        if (view == null || chromeFocusRing == null) return -1;
        for (int i = 0; i < chromeFocusRing.length; i++) if (chromeFocusRing[i] == view) return i;
        return -1;
    }

    private WebView createConfiguredWebView() {
        WebView view = new WebView(this);
        // The window already uses hardware acceleration. A permanent View layer adds
        // a full-viewport texture on top of Chromium's own compositor, including hot tabs.
        styleWebView(view);
        configureWebView(view);
        pageHosts.put(view, "");
        return view;
    }

    /** Observe actual finger direction; resize, fling and script scrolls are not gestures. */
    private void observeImmersiveTouch(WebView source, MotionEvent event) {
        if (source != webView || activityDestroyed || event == null) return;
        int action = event.getActionMasked();
        // A sheet, custom video view, or window transition may appear between DOWN and CANCEL.
        // Consume the terminal event for our bookkeeping before checking those transient modes.
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            boolean wasActive = immersiveGestureActive;
            boolean startHidden = immersiveGestureStartHidden;
            float offset = immersiveGestureOffset;
            immersiveGestureActive = false;
            if (wasActive) {
                boolean eligible = immersivePageLayout && activeOverlay == null && customView == null &&
                        !isInPictureInPictureMode();
                if (action == MotionEvent.ACTION_UP && eligible) settleImmersiveChrome(offset >= .5f, true);
                else resetImmersiveChromeVisual(startHidden);
            }
            if (!immersivePageLayout || activeOverlay != null || customView != null ||
                    isInPictureInPictureMode()) return;
        }
        if (!immersivePageLayout || activeOverlay != null || customView != null ||
                isInPictureInPictureMode()) return;
        if (action == MotionEvent.ACTION_DOWN) {
            immersiveGestureActive = true;
            immersiveGestureDirectionLocked = false;
            immersiveGestureVertical = false;
            immersiveGestureDownX = event.getRawX();
            immersiveGestureDownY = event.getRawY();
            immersiveGestureY = event.getRawY();
            immersiveGestureStartHidden = chromeHiddenByScroll;
            immersiveGestureOffset = chromeOffsetFromViews(chromeHiddenByScroll);
            cancelChromeAnimationsForGesture();
            applyChromeGestureOffset(immersiveGestureOffset);
        } else if (event.getPointerCount() > 1 && immersiveGestureActive) {
            immersiveGestureActive = false;
            resetImmersiveChromeVisual(immersiveGestureStartHidden);
            updatePageMargins();
        } else if (action == MotionEvent.ACTION_MOVE && immersiveGestureActive) {
            float rawX = event.getRawX();
            float rawY = event.getRawY();
            float dx = rawX - immersiveGestureDownX;
            float dy = rawY - immersiveGestureDownY;
            float deltaY = rawY - immersiveGestureY;
            immersiveGestureY = rawY;
            if (!immersiveGestureDirectionLocked) {
                float slop = Math.max(dp(8), ViewConfiguration.get(source.getContext()).getScaledTouchSlop());
                if (Math.hypot(dx, dy) <= slop) return;
                immersiveGestureDirectionLocked = true;
                immersiveGestureVertical = Math.abs(dy) > Math.abs(dx) * 1.2f;
                if (!immersiveGestureVertical) {
                    immersiveGestureActive = false;
                    resetImmersiveChromeVisual(immersiveGestureStartHidden);
                    return;
                }
                // Consume only movement beyond slop when the direction first locks.
                deltaY = Math.signum(dy) * (Math.abs(dy) - slop);
            }
            if (immersiveGestureVertical) {
                float travel = Math.max(chromeBarHeight(), Math.max(topBar.getHeight(), bottomBar.getHeight()));
                // Clamp each increment: overscroll must not create a dead zone on reversal.
                immersiveGestureOffset = clamp01(immersiveGestureOffset - deltaY / travel);
                applyChromeGestureOffset(immersiveGestureOffset);
            }
        }
    }

    private void hideBrowserChrome() {
        settleImmersiveChrome(true, false);
    }

    private void showBrowserChrome(boolean animate) {
        if (topBar == null || bottomBar == null || isInPictureInPictureMode()) return;
        if (animate && immersivePageLayout) {
            settleImmersiveChrome(false, true);
            return;
        }
        immersiveGestureActive = false;
        resetImmersiveChromeVisual(false);
        setImmersiveSystemBars(false);
    }

    private void settleImmersiveChrome(boolean hidden, boolean force) {
        if (!immersivePageLayout || topBar == null || bottomBar == null ||
                isInPictureInPictureMode() || (!force && hidden == chromeHiddenByScroll)) return;
        float offset = chromeOffsetFromViews(chromeHiddenByScroll);
        chromeHiddenByScroll = hidden;
        updateSystemBarBackgrounds();
        setImmersiveSystemBars(hidden);
        long duration = Math.max(60L, Math.round((reduceMotion() ? 80L : 180L) *
                Math.abs((hidden ? 1f : 0f) - offset)));
        cancelViewAnimationIfRunning(topBar);
        cancelViewAnimationIfRunning(bottomBar);
        cancelViewAnimationIfRunning(progressBar);
        applyChromeGestureOffset(offset);
        // updatePageMargins() used to run before the slide started, so the page's layout height
        // changed on the animation's first frame and the content jumped the full 2x64dp while the
        // bars were still moving (A-06). Commit the resize after the bars have landed: the slide
        // is pure translation, the layout change happens once at rest.
        topBar.animate().translationY(hidden ? -topBar.getHeight() : 0f).alpha(hidden ? 0f : 1f).setDuration(duration)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        updatePageMargins();
                        if (chromeHiddenByScroll) {
                            topBar.setVisibility(View.INVISIBLE);
                            topBar.setTranslationY(0f);
                            topBar.setAlpha(1f);
                        }
                    }
                }).start();
        bottomBar.animate().translationY(hidden ? bottomBar.getHeight() : 0f).alpha(hidden ? 0f : 1f).setDuration(duration)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (chromeHiddenByScroll) {
                            bottomBar.setVisibility(View.INVISIBLE);
                            bottomBar.setTranslationY(0f);
                            bottomBar.setAlpha(1f);
                        }
                    }
                }).start();
        if (progressBar != null) {
            syncChromeProgress(offset);
            if (!hidden && renderedProgress >= 0 && renderedProgress < 100) {
                progressBar.setProgress(renderedProgress);
                progressBar.setVisibility(View.VISIBLE);
                progressBar.animate().alpha(1f).setDuration(duration).start();
            } else {
                progressBar.setVisibility(View.GONE);
            }
        }
    }

    private float chromeOffsetFromViews(boolean hidden) {
        if (topBar == null || bottomBar == null) return 0f;
        if (topBar.getVisibility() != View.VISIBLE && bottomBar.getVisibility() != View.VISIBLE)
            return hidden ? 1f : 0f;
        float topHeight = Math.max(1f, topBar.getHeight());
        float bottomHeight = Math.max(1f, bottomBar.getHeight());
        float topOffset = -topBar.getTranslationY() / topHeight;
        float bottomOffset = bottomBar.getTranslationY() / bottomHeight;
        return clamp01((topOffset + bottomOffset) * .5f);
    }

    private void cancelChromeAnimationsForGesture() {
        cancelViewAnimationIfRunning(topBar);
        cancelViewAnimationIfRunning(bottomBar);
        cancelViewAnimationIfRunning(progressBar);
        topBar.setVisibility(View.VISIBLE);
        bottomBar.setVisibility(View.VISIBLE);
    }

    /** Cancel only an active property animation and detach stale callbacks first. */
    private static void cancelViewAnimationIfRunning(View view) {
        if (view == null) return;
        ViewPropertyAnimator animator = view.animate();
        // ViewPropertyAnimator has no isRunning() API. Clearing callbacks before
        // cancel() makes this safe for both an active and an already-idle animator.
        animator.setListener(null).setUpdateListener(null).withEndAction(null).cancel();
    }

    private void applyChromeGestureOffset(float offset) {
        if (topBar == null || bottomBar == null) return;
        offset = clamp01(offset);
        topBar.setVisibility(View.VISIBLE);
        bottomBar.setVisibility(View.VISIBLE);
        topBar.setTranslationY(-topBar.getHeight() * offset);
        bottomBar.setTranslationY(bottomBar.getHeight() * offset);
        topBar.setAlpha(1f - offset);
        bottomBar.setAlpha(1f - offset);
        syncChromeProgress(offset);
    }

    private void syncChromeProgress(float offset) {
        if (progressBar == null) return;
        // No translation any more: the bar is a child of the top bar, so the bar's own animation
        // carries it and only the loading-state visibility is left here (A-13).
        boolean loading = renderedProgress >= 0 && renderedProgress < 100 &&
                !isInPictureInPictureMode() && customView == null;
        progressBar.setVisibility(loading && offset < 1f ? View.VISIBLE : View.GONE);
    }

    private void resetImmersiveChromeVisual(boolean hidden) {
        hidden = hidden && immersivePageLayout;
        chromeHiddenByScroll = hidden;
        cancelChromeAnimationsForGesture();
        applyChromeGestureOffset(hidden ? 1f : 0f);
        if (hidden || isInPictureInPictureMode() || customView != null) {
            topBar.setVisibility(View.INVISIBLE);
            bottomBar.setVisibility(View.INVISIBLE);
            topBar.setTranslationY(0f);
            bottomBar.setTranslationY(0f);
            topBar.setAlpha(1f);
            bottomBar.setAlpha(1f);
        }
        updatePageMargins();
        updateSystemBarBackgrounds();
    }

    private float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private void bindWebViewToTab(BrowserTab tab, WebView view) {
        if (tab == null || view == null) return;
        tab.liveView = view;
        scriptTabIds.put(view, scriptTabId(tab));
    }

    private String scriptTabId(BrowserTab tab) {
        if (tab.scriptTabId == null) tab.scriptTabId = "t" + Long.toString(++scriptTabSequence, 36);
        return tab.scriptTabId;
    }

    private void styleWebView(WebView view) {
        view.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setClickable(true);
        view.setVerticalScrollBarEnabled(false);
        view.setHorizontalScrollBarEnabled(false);
        view.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        view.setDrawingCacheEnabled(false);
        resetWebViewTransform(view);
    }

    /** WebView owns its input surface. Never animate or leave transforms on that surface. */
    private void resetWebViewTransform(WebView view) {
        if (view == null) return;
        cancelViewAnimationIfRunning(view);
        view.setAlpha(1f);
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        view.setScaleX(1f);
        view.setScaleY(1f);
    }

    private WebView acquireWebView() {
        return createConfiguredWebView();
    }

    private int liveWebViewCount() {
        int count = 0;
        for (BrowserTab tab : tabs) if (tab.liveView != null) count++;
        return count;
    }

    private BrowserTab tabForView(WebView view) {
        if (view == null) return null;
        for (BrowserTab tab : tabs) if (tab.liveView == view) return tab;
        return null;
    }

    private String pageHostFor(WebView view) {
        if (view == webView) return currentPageHost;
        String value = pageHosts.get(view);
        return value == null ? "" : value;
    }

    private void updateTabForView(WebView view, String url, String title) {
        BrowserTab tab = tabForView(view);
        if (tab == null) return;
        if (url != null) tab.url = url;
        if (title != null && title.length() > 0) tab.title = title;
    }


    private interface SheetHandler {
        void onItem(int index);
    }

    private final class SettingsDialogReturn implements DialogInterface.OnClickListener, DialogInterface.OnCancelListener {
        private final Runnable action;
        SettingsDialogReturn(Runnable action) { this.action = action; }
        @Override public void onClick(DialogInterface dialog, int which) { continueSettingsPanel(action); }
        @Override public void onCancel(DialogInterface dialog) { continueSettingsPanel(action); }
    }

    private final class HomeOpenDialogReturn implements DialogInterface.OnClickListener, DialogInterface.OnCancelListener {
        private final boolean customization;
        HomeOpenDialogReturn(boolean customization) { this.customization = customization; }
        @Override public void onClick(DialogInterface dialog, int which) { continueHomeOpenSettings(customization); }
        @Override public void onCancel(DialogInterface dialog) { continueHomeOpenSettings(customization); }
    }

    /** Gives the handle and title strip a forgiving drag path without stealing list-row gestures. */
    private void installSheetDrag(final View target, final View panel) {
        installSheetDrag(target, panel, null, null);
    }

    /**
     * Bottom-sheet drag. {@code scroll} gates the gesture so a list can still scroll: a downward
     * drag only owns the panel while the list is at the top. {@code overlay} fades with the finger
     * so the dismissal reads as one movement instead of a jump at the end.
     */
    private void installSheetDrag(final View target, final View panel, final ScrollView scroll, final View overlay) {
        if (target == null || panel == null) return;
        final float touchSlop = Math.max(dp(8), ViewConfiguration.get(target.getContext()).getScaledTouchSlop());
        target.setOnTouchListener(new View.OnTouchListener() {
            // The target is a child of panel. Use raw coordinates so panel translation does not
            // feed back into the next event's local coordinates while the finger is down.
            float downRawX;
            float downRawY;
            float downPanelTranslation;
            long downAt;
            boolean dragging;
            boolean cancelled;

            @Override public boolean onTouch(View view, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    cancelViewAnimationIfRunning(panel);
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    downPanelTranslation = panel.getTranslationY();
                    downAt = event.getEventTime();
                    dragging = false;
                    cancelled = false;
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    if (!dragging && !cancelled && scroll != null && dy > 0 && scroll.canScrollVertically(-1)) {
                        // The list is not at the top: let it scroll instead of dragging the sheet.
                        cancelled = true;
                    }
                    if (!dragging && !cancelled && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        // Lock after slop. Only a clearly downward gesture owns the panel; this
                        // keeps a title tap, horizontal control swipe, or upward scroll intact.
                        dragging = dy > touchSlop && dy > Math.abs(dx) * 1.12f;
                        if (!dragging) cancelled = true;
                    }
                    if (dragging) {
                        // Keep the surface under the finger. The measured height works for short
                        // landscape panels and avoids a second hidden threshold.
                        float maximum = panel.getHeight() > 0 ? panel.getHeight() : dp(480);
                        float translation = Math.max(0f, Math.min(maximum, downPanelTranslation + dy));
                        panel.setTranslationY(translation);
                        if (overlay != null && overlay == activeOverlay) {
                            float progress = maximum <= 0f ? 0f : Math.min(1f, translation / maximum);
                            overlay.setAlpha(Math.max(.35f, 1f - .65f * progress));
                        }
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    float dx = event.getRawX() - downRawX;
                    float dy = event.getRawY() - downRawY;
                    long elapsed = Math.max(1L, event.getEventTime() - downAt);
                    float dismissDistance = Math.max(dp(64), panel.getHeight() > 0 ? panel.getHeight() * .25f : dp(120));
                    boolean quickDismiss = dy >= dp(24) && dy * 1000f / elapsed >= dp(820);
                    boolean close = dragging && (dy >= dismissDistance || quickDismiss) &&
                            dy > Math.abs(dx) * 1.05f;
                    if (close && panel == activeOverlayPanel) dismissOverlay();
                    else if (dragging) {
                        if (overlay != null && overlay == activeOverlay) {
                            overlay.animate().alpha(1f).setDuration(reduceMotion() ? 70L : 130L).start();
                        }
                        panel.animate().translationY(0f).setDuration(reduceMotion() ? 80L : 150L).start();
                    }
                    dragging = false;
                    cancelled = false;
                    return true;
                }
                if (action == MotionEvent.ACTION_CANCEL) {
                    if (dragging && overlay != null && overlay == activeOverlay) {
                        overlay.animate().alpha(1f).setDuration(reduceMotion() ? 60L : 110L).start();
                    }
                    if (dragging)
                        panel.animate().translationY(0f).setDuration(reduceMotion() ? 80L : 120L).start();
                    dragging = false;
                    cancelled = false;
                    return true;
                }
                return true;
            }
        });
    }

    /** Shared denial path for auth, Web permission and geolocation dialogs. */
    private static final class DenyDialog implements DialogInterface.OnClickListener, DialogInterface.OnCancelListener {
        private final Object request;
        private final String origin;
        DenyDialog(Object request, String origin) { this.request = request; this.origin = origin; }
        @Override public void onClick(DialogInterface dialog, int which) { deny(); }
        @Override public void onCancel(DialogInterface dialog) { deny(); }
        private void deny() {
            if (request instanceof HttpAuthHandler) ((HttpAuthHandler) request).cancel();
            else if (request instanceof PermissionRequest) ((PermissionRequest) request).deny();
            else ((GeolocationPermissions.Callback) request).invoke(origin, false, false);
        }
    }

    private void showActionSheet(String title, String subtitle, String[] items, int[] icons, final SheetHandler handler) {
        showActionSheet(title, subtitle, items, icons, null, null, null, null, handler);
    }

    private void showActionSheet(String title, String subtitle, String[] items, int[] icons,
                                 int[] rowKinds, String[] sectionHeaders, final Runnable backAction,
                                 final SheetHandler handler) {
        showActionSheet(title, subtitle, items, icons, rowKinds, sectionHeaders, backAction, null, handler);
    }

    private void showActionSheet(String title, String subtitle, String[] items, int[] icons,
                                 int[] rowKinds, String[] sectionHeaders, final Runnable backAction,
                                 final Runnable dismissAction, final SheetHandler handler) {
        dismissOverlayForNavigation();
        // A second-level surface covers the suggestion strip, so the rows must not stay tappable
        // behind it (A-12).
        hideAddressSuggestions();
        final int sheetSurface = nightMode ? DARK_SHEET : WHITE;
        final int sheetText = nightMode ? DARK_TEXT : TEXT;
        final int sheetMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Theme.SCRIM_SHEET);
        overlay.setClickable(true);
        // The scrim is the first TalkBack stop in every sheet. Unlabeled it was announced as a
        // nameless button that dismisses on activation, i.e. an accidental close (E-13).
        overlay.setContentDescription(getString(R.string.chrome_a11y_close_panel));
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setTag(SHEET_TAG_SURFACE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(roundRect(sheetSurface, 20));
        panel.setPadding(dp(8), dp(7), dp(8), dp(8));
        // The panel only swallows taps that miss a row. As a clickable ViewGroup it was a
        // nameless focus stop; an unconsumed touch listener does the same job silently (E-13).
        panel.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });
        panel.setElevation(dp(12));

        View handle = new View(this);
        handle.setTag(SHEET_TAG_HANDLE);
        handle.setBackground(sheetHandleDrawable());
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(Theme.SHEET_HANDLE_WIDTH_DP), dp(Theme.SHEET_HANDLE_HEIGHT_DP));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.setMargins(0, 0, 0, 0);
        panel.addView(handle, handleParams);
        // Closing is the header button's job; the handle cannot be activated, so announcing
        // "pull down to close" gave TalkBack a control that never responds (E-17).
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        installSheetDrag(handle, panel);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(backAction == null ? dp(10) : 0, 0, dp(2), dp(2));
        if (backAction != null) {
            BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.chrome_action_back_one_level));
            back.setTintColor(sheetText);
            header.addView(back, new LinearLayout.LayoutParams(dp(Theme.SHEET_HEADER_BUTTON_DP), dp(Theme.SHEET_HEADER_BUTTON_DP)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { navigateOverlayBack(); }
            });
        }
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(this);
        heading.setTag(SHEET_TAG_PRIMARY);
        heading.setText(title);
        heading.setTextColor(sheetText);
        heading.setTextSize(18f);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titles.addView(heading);
        if (subtitle != null && subtitle.length() > 0) {
            TextView sub = new TextView(this);
            sub.setTag(SHEET_TAG_MUTED);
            sub.setText(subtitle);
            sub.setTextColor(sheetMuted);
            sub.setTextSize(12f);
            sub.setPadding(0, dp(2), 0, 0);
            titles.addView(sub);
        }
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.chrome_action_close));
        close.setTintColor(sheetText);
        header.addView(close, new LinearLayout.LayoutParams(dp(Theme.SHEET_HEADER_BUTTON_DP), dp(Theme.SHEET_HEADER_BUTTON_DP)));
        panel.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // The title strip is a generous drag target. Child buttons still receive their own taps,
        // while a swipe that starts beside them behaves like the native bottom-sheet gesture.
        installSheetDrag(header, panel);

        ScrollView scroll = new SheetScrollView(this, panel, new SheetScrollView.Host() {
            @Override public void onSheetDragMove(float fraction) {
                if (overlay == activeOverlay) overlay.setAlpha(Math.max(.35f, 1f - .65f * fraction));
            }

            @Override public void onSheetDragSettle(boolean dismiss) {
                if (overlay == activeOverlay) {
                    overlay.animate().alpha(1f).setDuration(reduceMotion() ? 70L : 130L).start();
                }
                if (dismiss) dismissOverlay();
                else if (panel == activeOverlayPanel) {
                    panel.animate().translationY(0f).setDuration(reduceMotion() ? 80L : 150L).start();
                }
            }
        }, reduceMotion());
        scroll.setTag(SHEET_TAG_PLAIN_SURFACE);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(sheetSurface);
        final String scrollKey = (title == null ? "" : title) + '\n' + (subtitle == null ? "" : subtitle);
        Integer rememberedScroll = sheetScrollMemory.get(scrollKey);
        if (rememberedScroll != null && rememberedScroll.intValue() > 0) {
            final int restoreScrollY = rememberedScroll.intValue();
            // The panel is not measured yet, so the offset can only be applied after layout.
            scroll.post(new Runnable() {
                @Override public void run() { scroll.scrollTo(0, restoreScrollY); }
            });
        }
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                sheetScrollMemory.put(scrollKey, Integer.valueOf(scrollY));
            }
        });
        LinearLayout list = new LinearLayout(this);
        list.setTag(SHEET_TAG_PLAIN_SURFACE);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(2), 0, dp(2));
        list.setBackgroundColor(sheetSurface);
        scroll.addView(list);
        int rowsHeight = 0;
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            String section = sectionHeaders != null && i < sectionHeaders.length ? sectionHeaders[i] : null;
            if (section != null && section.trim().length() > 0) {
                TextView sectionLabel = new TextView(this);
                sectionLabel.setTag(SHEET_TAG_ACCENT);
                sectionLabel.setText(section.trim());
                sectionLabel.setTextColor(Theme.accentText(nightMode));
                sectionLabel.setTextSize(11.5f);
                sectionLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                sectionLabel.setGravity(Gravity.BOTTOM | Gravity.START);
                sectionLabel.setPadding(dp(12), dp(5), dp(8), dp(3));
                sectionLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                list.addView(sectionLabel, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));
                rowsHeight += 24;
            }
            String item = items[i] == null ? "" : items[i];
            int detailBreak = item.indexOf('\n');
            String primaryText = detailBreak < 0 ? item : item.substring(0, detailBreak);
            String detailText = detailBreak < 0 ? "" : item.substring(detailBreak + 1).trim();
            final int rowKind = rowKinds != null && i < rowKinds.length ? rowKinds[i] : SHEET_ROW_NAVIGATE;
            final boolean toggleRow = rowKind == SHEET_ROW_TOGGLE_OFF || rowKind == SHEET_ROW_TOGGLE_ON;
            final boolean noteRow = rowKind == SHEET_ROW_NOTE;
            // 不能做的动作就置灰：D-10 在首位点「上移」、末位点「下移」时，行本身不该可点。
            final boolean disabledRow = rowKind == SHEET_ROW_DISABLED;
            // Fixed 48/60dp rows overlapped each other at font_scale 2.0; grow the row with the
            // text instead of clipping it (the label is still single-line).
            int rowHeight = (detailText.length() == 0 ? 48 : 60) + fontScaleExtra(detailText.length() == 0 ? 12 : 18);
            rowsHeight += rowHeight;
            LinearLayout row = new LinearLayout(this);
            row.setTag(SHEET_TAG_ROW);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), 0, dp(6), 0);
            // Never inherit a selectable drawable from the Activity's original theme. Explicitly
            // painting the row surface prevents stale dark rounded blocks after a live theme
            // switch; BrowserIconView supplies the small pressed affordance independently.
            row.setBackgroundColor(sheetSurface);
            row.setForeground(null);
            row.setStateListAnimator(null);
            row.setBackgroundTintList(null);
            row.setClickable(!noteRow && !disabledRow);
            row.setFocusable(!noteRow && !disabledRow);
            BrowserIconView icon = iconButton(icons != null && i < icons.length ? icons[i] : BrowserIconView.MENU, primaryText);
            icon.setClickable(false);
            icon.setTintColor(disabledRow ? sheetMuted : sheetText);
            row.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(rowHeight)));
            TextView label = new TextView(this);
            // Tagged muted so a live theme switch keeps a note looking like reference text.
            label.setTag(noteRow ? SHEET_TAG_MUTED : SHEET_TAG_PRIMARY);
            label.setText(primaryText);
            label.setTextColor(noteRow ? sheetMuted : sheetText);
            label.setTextSize(14.5f);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (detailText.length() > 0) {
                LinearLayout labels = new LinearLayout(this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(Gravity.CENTER_VERTICAL);
                labels.setPadding(dp(5), 0, dp(3), 0);
                labels.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView detail = new TextView(this);
                detail.setTag(SHEET_TAG_MUTED);
                detail.setText(detailText);
                detail.setTextColor(sheetMuted);
                detail.setTextSize(12f);
                detail.setSingleLine(true);
                detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
                detail.setPadding(0, dp(2), 0, 0);
                labels.addView(detail, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                row.addView(labels, new LinearLayout.LayoutParams(0, dp(rowHeight), 1f));
            } else {
                label.setGravity(Gravity.CENTER_VERTICAL);
                label.setPadding(dp(5), 0, dp(3), 0);
                row.addView(label, new LinearLayout.LayoutParams(0, dp(rowHeight), 1f));
            }
            if (toggleRow) {
                final Switch toggle = new Switch(this);
                toggle.setChecked(rowKind == SHEET_ROW_TOGGLE_ON);
                toggle.setShowText(false);
                toggle.setClickable(false);
                toggle.setFocusable(false);
                toggle.setMinimumWidth(0);
                int[][] states = new int[][] {
                        new int[] { android.R.attr.state_checked }, new int[] {}
                };
                toggle.setThumbTintList(new ColorStateList(states, new int[] {
                        BLUE, nightMode ? 0xffbdc1c6 : 0xff757575
                }));
                // Opaque track: 46% alpha blue only reached ~1.8:1 against the row surface.
                toggle.setTrackTintList(new ColorStateList(states, new int[] {
                        nightMode ? 0xff2c4a77 : 0xffa9c6f2, nightMode ? 0xff505459 : 0xffbdc1c6
                }));
                row.addView(toggle, new LinearLayout.LayoutParams(dp(54), dp(rowHeight)));
                // No state suffix here: the row label already carries it when present ("全局广告
                // 拦截：已开启"), and the switch itself exposes its checked state.
                row.setContentDescription(primaryText);
                applySwitchRole(row, toggle.isChecked());
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean next = !toggle.isChecked();
                        toggle.setChecked(next);
                        v.setContentDescription(primaryText);
                        applySwitchRole(v, next);
                        handler.onItem(index);
                    }
                });
            } else {
                // Only "go deeper" rows get the chevron; inline actions, disabled rows and notes do not.
                if (rowKind != SHEET_ROW_ACTION && !noteRow && !disabledRow) {
                    // A drawn chevron instead of the "›" glyph so it mirrors under RTL (E-15).
                    BrowserIconView chevron = new BrowserIconView(this, BrowserIconView.CHEVRON);
                    chevron.setTag(SHEET_TAG_MUTED);
                    chevron.setTintColor(sheetMuted);
                    chevron.setClickable(false);
                    chevron.setFocusable(false);
                    chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    row.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
                } else {
                row.setPadding(dp(6), 0, dp(14), 0);
                }
                if (!noteRow && !disabledRow) {
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dismissOverlayForNavigation();
                            handler.onItem(index);
                        }
                    });
                }
                if (disabledRow) {
                    // 与 dashboard 的 SHEET_ROW_DISABLED 同一语言：整体降透明度 + 读屏说明不可用。
                    row.setAlpha(.45f);
                    row.setContentDescription(
                            getString(R.string.menu_sheet_a11y_disabled_row, primaryText));
                }
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(rowHeight));
            list.addView(row, rowParams);
        }
        // Rows are the focus targets; the scrolling container itself is not (E-13). Focusable
        // is cleared as well because a keyboard-focusable container still surfaces as a bare
        // node in the accessibility tree.
        scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scroll.setFocusable(false);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int safeTop = Math.max(0, systemInsetTop - rootFrame.getPaddingTop());
        int safeBottom = Math.max(0, systemInsetBottom - rootFrame.getPaddingBottom());
        int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * sheetHeightFraction()) - safeTop - safeBottom;
        int desiredHeight = dp(100 + rowsHeight);
        int panelHeight = Math.min(maxHeight, desiredHeight);
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight, Gravity.BOTTOM);
        panelParams.setMargins(dp(6), safeTop, dp(6), dp(6) + safeBottom);
        overlay.addView(panel, panelParams);
        rootFrame.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = panel;
        activeOverlaySheet = true;
        activeOverlayBackAction = backAction;
        activeOverlayDismissAction = dismissAction;
        overlayDismissInProgress = false;
        // Repaint the fully-built hierarchy so no platform drawable from a previous theme
        // survives a live night-mode switch.
        themeSheetTree(panel);
        Motion.showSheet(overlay, panel, reduceMotion());
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); }
        });
    }

    /**
     * A modal overlay owns the screen: the chrome and page behind it must leave the accessibility
     * focus order, otherwise TalkBack walks into content the user cannot see (E-13).
     */
    private void setBackgroundAccessibilityHidden(boolean hidden) {
        if (browserChrome == null) return;
        int mode = hidden ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
        browserChrome.setImportantForAccessibility(mode);
        // WebView hosts its own virtual accessibility tree (Chromium), which keeps exposing
        // page nodes even when an ancestor is hidden; the WebView itself has to be told.
        if (webView != null) webView.setImportantForAccessibility(mode);
    }

    /**
     * Drops the bookmark list page's live refresh hook and records where the list sat, so the next
     * build of the same folder resumes at the same row instead of jumping to the top.
     */
    private void bookmarkPageRememberScroll() {
        BookmarkPageState state = bookmarkPageState;
        if (state == null || state.refresh == null) return;
        // Another overlay on top means the page itself is still mounted and keeps its state.
        if (state.overlay != null && state.overlay != activeOverlay) return;
        if (state.list != null) {
            state.scrollPosition = state.list.getFirstVisiblePosition();
            View first = state.list.getChildAt(0);
            state.scrollTop = first == null ? 0 : first.getTop();
        }
        // Only the numbers survive; the page views must not stay reachable from the Activity.
        state.overlay = null;
        state.list = null;
        state.refresh = null;
    }

    private void dismissOverlay() {
        if (activeOverlay == null) return;
        bookmarkPageRememberScroll();
        final View removing = activeOverlay;
        final View panel = activeOverlayPanel;
        final boolean sheet = activeOverlaySheet;
        final Runnable dismissAction = activeOverlayDismissAction;
        setBackgroundAccessibilityHidden(false);
        activeOverlay = null;
        activeOverlayPanel = null;
        activeOverlayBackAction = null;
        activeOverlayDismissAction = null;
        activeOverlaySheet = false;
        overlayDismissInProgress = true;
        final Runnable completion = new Runnable() {
            @Override public void run() {
                // Both the animation end action and a back press during the animation land here.
                if (overlayDismissingView != removing) return;
                overlayDismissingView = null;
                overlayDismissingPanel = null;
                overlayDismissCompletion = null;
                if (removing.getParent() instanceof ViewGroup) ((ViewGroup) removing.getParent()).removeView(removing);
                overlayDismissInProgress = false;
                if (!activityDestroyed && dismissAction != null) dismissAction.run();
            }
        };
        overlayDismissingView = removing;
        overlayDismissingPanel = panel;
        overlayDismissCompletion = completion;
        Motion.hideOverlay(removing, panel, sheet, reduceMotion(), completion);
    }

    /**
     * C-06: the close animation takes ~120 ms; a second back press inside it used to be swallowed.
     * Finish the close now (the animation never completes on its own after being cancelled), so
     * the next press is answered. The key itself must not fall through to the navigation chain.
     */
    private void finishOverlayDismissNow() {
        View removing = overlayDismissingView;
        if (removing != null) cancelViewAnimationIfRunning(removing);
        if (overlayDismissingPanel != null) cancelViewAnimationIfRunning(overlayDismissingPanel);
        Runnable completion = overlayDismissCompletion;
        if (completion != null) completion.run();
        overlayDismissInProgress = false;
    }

    private void dismissOverlayForNavigation() {
        if (activeOverlay == null) return;
        bookmarkPageRememberScroll();
        View removing = activeOverlay;
        View panel = activeOverlayPanel;
        setBackgroundAccessibilityHidden(false);
        activeOverlay = null;
        activeOverlayPanel = null;
        activeOverlayBackAction = null;
        activeOverlayDismissAction = null;
        activeOverlaySheet = false;
        overlayDismissInProgress = false;
        cancelViewAnimationIfRunning(removing);
        cancelViewAnimationIfRunning(panel);
        if (removing.getParent() instanceof ViewGroup) ((ViewGroup) removing.getParent()).removeView(removing);
    }

    private void navigateOverlayBack() {
        if (activeOverlay == null) return;
        Runnable action = activeOverlayBackAction;
        if (action == null) {
            dismissOverlay();
            return;
        }
        dismissOverlayForNavigation();
        action.run();
    }

    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback != null) return;
        registerPredictiveBackApi33();
    }

    @android.annotation.TargetApi(33)
    private void registerPredictiveBackApi33() {
        final android.window.OnBackInvokedCallback callback = new android.window.OnBackInvokedCallback() {
            @Override public void onBackInvoked() { handleBrowserBack(); }
        };
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        predictiveBackCallback = callback;
    }

    private void unregisterPredictiveBack() {
        if (Build.VERSION.SDK_INT < 33 || predictiveBackCallback == null) return;
        unregisterPredictiveBackApi33();
    }

    @android.annotation.TargetApi(33)
    private void unregisterPredictiveBackApi33() {
        try {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) predictiveBackCallback);
        } catch (RuntimeException ignored) {
        }
        predictiveBackCallback = null;
    }

    /** Installs the cold-start payload already assembled on the background startup thread. */
    private void installPreparedDocumentStartUserScripts(WebView target) {
        // Store readiness and view readiness can arrive in either order. Keep the prepared
        // payload until both exist, then consume it once: a later startup callback must not
        // remove a registration just because the token/payload fields were already cleared.
        if (target == null || !startupDataReady || startupScriptPayloadsApplied) return;
        startupScriptPayloadsApplied = true;
        String token = startupScriptToken;
        List<UserScriptStore.DocumentStartPayload> payloads = startupScriptPayloads;
        startupScriptToken = "";
        startupScriptPayloads = Collections.emptyList();
        installDocumentStartUserScripts(target, token, payloads);
    }

    private void installDocumentStartUserScripts(WebView target) {
        // configureWebView() runs before the first WebView is assigned to the Activity. Reuse
        // its background-prepared payload instead of copying and registering it a second time
        // on the UI thread; subsequent tabs keep the normal per-view token/registration path.
        if (!startupReady && webView == null) {
            installPreparedDocumentStartUserScripts(target);
            return;
        }
        if (target == null || scriptStore == null || !scriptStore.hasEnabledScripts()) {
            removeDocumentStartUserScripts(target);
            return;
        }
        String token = UrlCleaner.randomToken();
        List<UserScriptStore.DocumentStartPayload> payloads = scriptStore.buildDocumentStartPayloads(token);
        installDocumentStartUserScripts(target, token, payloads);
    }

    /** UI-only registration; expensive payload assembly is performed before this call. */
    private void installDocumentStartUserScripts(WebView target, String token,
                                                 List<UserScriptStore.DocumentStartPayload> payloads) {
        removeDocumentStartUserScripts(target);
        if (target == null || token == null || token.length() < 32 || payloads == null || payloads.isEmpty() ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
        ArrayList<ScriptHandler> handlers = new ArrayList<ScriptHandler>(payloads.size());
        try {
            for (UserScriptStore.DocumentStartPayload payload : payloads) {
                if (payload == null || payload.source.length() == 0 || payload.allowedOriginRules.isEmpty()) continue;
                handlers.add(WebViewCompat.addDocumentStartJavaScript(target, payload.source,
                        payload.allowedOriginRules));
            }
            if (handlers.isEmpty()) return;
            scriptBridgeTokens.put(target, token);
            scriptHandlers.put(target, Collections.unmodifiableList(handlers));
            documentStartScriptViews.add(target);
        } catch (RuntimeException error) {
            for (ScriptHandler handler : handlers) {
                try { handler.remove(); } catch (RuntimeException e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "回滚已注册用户脚本失败", e);
                }
            }
            scriptBridgeTokens.remove(target);
            scriptHandlers.remove(target);
            documentStartScriptViews.remove(target);
        }
    }

    private void removeDocumentStartUserScripts(WebView target) {
        if (target == null) return;
        List<ScriptHandler> handlers = scriptHandlers.remove(target);
        if (handlers != null) for (ScriptHandler handler : handlers)
            if (handler != null) try { handler.remove(); } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "注销用户脚本注册失败", e);
            }
        cancelScriptRequests(target);
        scriptBridgeTokens.remove(target);
        documentStartScriptViews.remove(target);
    }

    private void refreshUserScriptRegistrations(boolean reloadActive) {
        final ArrayList<WebView> live = new ArrayList<WebView>();
        for (BrowserTab tab : tabs) if (tab.liveView != null && !live.contains(tab.liveView)) live.add(tab.liveView);
        final boolean reload = reloadActive;
        final long generation = ++scriptRegistrationGeneration;
        final UserScriptStore store = scriptStore;
        Runnable prepare = new Runnable() {
            @Override public void run() {
                final String[] tokens = new String[live.size()];
                final ArrayList<List<UserScriptStore.DocumentStartPayload>> payloads =
                        new ArrayList<List<UserScriptStore.DocumentStartPayload>>(live.size());
                for (int i = 0; i < live.size(); i++) payloads.add(Collections.<UserScriptStore.DocumentStartPayload>emptyList());
                if (store != null && store.hasEnabledScripts()) for (int i = 0; i < live.size(); i++) {
                    tokens[i] = UrlCleaner.randomToken();
                    payloads.set(i, store.buildDocumentStartPayloads(tokens[i]));
                }
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (activityDestroyed || generation != scriptRegistrationGeneration) return;
                        for (int i = 0; i < live.size(); i++)
                            installDocumentStartUserScripts(live.get(i), tokens[i], payloads.get(i));
                        if (reload && webView != null && isNetworkPage(webView.getUrl())) {
                            reloadWebView(webView);
                            toast(getString(R.string.menu_script_toast_permissions_updated));
                        }
                    }
                });
            }
        };
        if (!executeTask(scriptExecutor, prepare)) {
            for (WebView view : live) installDocumentStartUserScripts(view);
            if (reload && webView != null && isNetworkPage(webView.getUrl())) reloadWebView(webView);
        }
    }

    private void cancelScriptRequests(WebView target) {
        String token = scriptBridgeTokens.get(target);
        if (userScriptNetwork != null) userScriptNetwork.cancel(token);
    }

    private long scriptDocumentGeneration(WebView target) {
        Long generation = target == null ? null : scriptDocumentGenerations.get(target);
        return generation == null ? 0L : generation;
    }

    private void advanceScriptDocumentGeneration(WebView target) {
        if (target == null) return;
        long previous = scriptDocumentGeneration(target);
        scriptDocumentGenerations.put(target, previous == Long.MAX_VALUE ? 1L : previous + 1L);
    }

    private void configureWebView(final WebView target) {
        initialNavigationGuards.put(target, new InitialNavigationGuard());
        navigationGestureGuards.put(target, new NavigationGestureGuard(
                ViewConfiguration.get(this).getScaledTouchSlop()));
        mainFrameNavigationContexts.put(target, new MainFrameNavigationContext());
        WebSettings settings = target.getSettings();
        WebViewPolicy.applySecureDefaults(settings, WebSettings.LOAD_DEFAULT);
        settings.setLoadsImagesAutomatically(true);
        settings.setLoadWithOverviewMode(false);
        settings.setUseWideViewPort(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        // target=_blank and user-gesture popups are promoted to real browser tabs.
        settings.setSupportMultipleWindows(true);
        settings.setTextZoom(systemTextZoom());
        String initialUserAgent = settings.getUserAgentString();
        String mobileUserAgent = WebViewPolicy.mobileUserAgent(initialUserAgent);
        mobileUserAgents.put(target, mobileUserAgent);
        applyDesktopMode(target, settings, initialUserAgent);
        applyPerformanceMode(target, settings);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(target, acceptThirdPartyCookies);
        // Configure the native renderer before any URL can be loaded. No page-wide JavaScript or
        // DOM traversal is involved in dark mode.
        applyDarkMode(target, settings);
        installDocumentStartUserScripts(target);

        EdgeNavigationController.attach(target, new EdgeNavigationController.Callback() {
            @Override public void onTouchEvent(MotionEvent event) {
                observeNavigationTouch(target, event);
                observeImmersiveTouch(target, event);
            }
            @Override public boolean isEnabled() { return edgeNavigationEnabled; }
            @Override public boolean canGoBack() { return target.canGoBack(); }
            @Override public boolean canGoForward() { return target.canGoForward(); }
            @Override public void goBack() {
                goBackWebView(target);
                scheduleRestoredHomeRepair(target);
            }
            @Override public void goForward() { goForwardWebView(target); }
        });
        target.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View ignored) { return handleWebViewLongPress(target); }
        });

        if (Build.VERSION.SDK_INT >= 29) {
            RendererWatchdog.attach(target, getMainExecutor(), new RendererWatchdog.Callback() {
                @Override public void onUnresponsive(final WebView view, final RendererWatchdog.Terminator terminateRenderer) {
                    if (view == null || !unresponsiveWebViews.add(view)) return;
                    uiHandler.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (!unresponsiveWebViews.remove(view) || isFinishing()) return;
                            if (!terminateRenderer.terminate()) {
                                try { view.stopLoading(); } catch (RuntimeException ignored) {}
                            }
                            toast(getString(R.string.chrome_toast_page_unresponsive));
                        }
                    }, 4500L);
                }

                @Override public void onResponsive(WebView view) {
                    if (view != null) unresponsiveWebViews.remove(view);
                }
            });
        }

        target.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                clearMainFrameRequest(view);
                if (adPickerSessions.containsKey(view)) {
                    clearMainFrameNavigation(view);
                    return true;
                }
                // Check using the source document before destination settings replace its host.
                // Native touch state also protects providers using the legacy callback.
                if (shouldBlockPageNavigation(view, url, false, false)) return true;
                rememberAcceptedTouchNavigation(view, url, false, false);
                rememberMainFrameNavigation(view, url);
                if (view != webView) return false;
                if (isNetworkPage(url)) {
                    prepareNetworkDestination(view, url);
                    watchInitialNetworkNavigation(view, url);
                }
                return handleNavigation(view, url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (adPickerSessions.containsKey(view)) {
                    clearMainFrameNavigation(view);
                    return true;
                }
                if (request == null) return false;
                // Subframe navigation must never change the active page host or its
                // WebSettings. Doing so breaks SPA controls while scrolling still works.
                if (!request.isForMainFrame()) return false;
                clearMainFrameRequest(view);
                String url = request.getUrl().toString();
                if (shouldBlockPageNavigation(view, url, request.hasGesture(), request.isRedirect())) return true;
                rememberAcceptedTouchNavigation(view, url, request.hasGesture(), request.isRedirect());
                rememberMainFrameNavigation(view, url);
                if (view != webView) return false;
                if (isNetworkPage(url)) {
                    prepareNetworkDestination(view, url);
                    watchInitialNetworkNavigation(view, url);
                }
                return handleNavigation(view, url);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
                return interceptRequest(view, url);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request == null) return null;
                return interceptRequest(view, request);
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                super.onLoadResource(view, url);
                // shouldInterceptRequest() already observes media candidates off the UI
                // thread. onLoadResource is a redundant UI-thread callback for every static
                // asset; scanning it here makes image/script-heavy pages compete with Chromium
                // for the frame budget. The explicit media probe still covers DOM/blob players
                // when the media center is opened.
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                // A-05b: a restored error document arrives as a data: URL (see restoredErrorPageUrl),
                // so recognise it before the "leaving the error page" bookkeeping below.
                String restoredErrorUrl = restoredErrorPageUrl(view, url);
                if (restoredErrorUrl != null) {
                    url = ERROR_URL;
                    // The error page is on screen again, so its own channel is armed again: without
                    // this a back/forward return shows the page but retry/back/home/copy do nothing.
                    errorViews.add(view);
                    errorUrls.put(view, restoredErrorUrl);
                }
                // Any real navigation leaves the local error page behind; keeping its state made
                // the reload button replay the old failed URL after a successful load.
                if (url != null && !isErrorUrl(url)) {
                    errorViews.remove(view);
                    errorUrls.remove(view);
                    Map<Integer, String> slots = ErrorPageUrlSync.afterRealDocument(
                            errorSlotUrls.get(view), historyIndex(view));
                    if (slots != null) errorSlotUrls.put(view, slots);
                }
                if (view == webView) dismissFindBar();
                // A committed navigation describes a different destination than the open candidate
                // list (back/forward clicks never pass through loadInput). Keep the omnibox text
                // untouched, but retire the rows so they cannot be tapped onto the new page.
                if (view == webView) hideAddressSuggestions();
                // URL changes from pushState/replaceState keep this generation. A real main-frame
                // navigation advances it before cancelling requests from the outgoing document.
                advanceScriptDocumentGeneration(view);
                NavigationGestureGuard gestureGuard = navigationGestureGuards.get(view);
                String initiatingDocument = protectedNavigationSourceDocument(view);
                long startedAt = SystemClock.uptimeMillis();
                // POST may skip override, and some providers start the page before the
                // request callback. Preserve a verified drag before replacing source state.
                if (gestureGuard != null && gestureGuard.hasRecentDrag(initiatingDocument, startedAt) &&
                        navigationProtectionActive(navigationSourceHost(view, initiatingDocument))) {
                    gestureGuard.onNavigationAccepted(initiatingDocument, url, true, false, startedAt);
                    rememberMainFrameNavigation(view, url);
                }
                MainFrameNavigationContext navigationContext = mainFrameNavigationContexts.get(view);
                if (navigationContext != null) navigationContext.onPageStarted(url);
                if (gestureGuard != null) gestureGuard.onPageStarted(url);
                popupSourceDocuments.remove(view);
                rememberNavigationSourceDocument(view, url);
                if (view == webView) showBrowserChrome(false);
                // A chooser belongs to the document that opened it. If that document
                // navigates before Android returns a result, never deliver the selected
                // URI to the replacement page.
                if (fileChooserCallback != null && fileChooserView == view) finishFileChooser(null);
                String startedHost = hostOf(url);
                cacheFavicon(startedHost, favicon);
                startedPageUrls.put(view, navigationDocumentUrl(url));
                unresponsiveWebViews.remove(view);
                adPickerViews.remove(view);
                adPickerSessions.remove(view);
                if (isQrScannerUrl(url)) qrScannerViews.add(view); else qrScannerViews.remove(view);
                cancelScriptRequests(view);
                if (InternalNavigationPolicy.shouldClearHomeTrust(isHomeUrl(url), url)) {
                    trustedHomeViews.remove(view);
                    customHomeViews.remove(view);
                    homeDocGens.remove(view);
                }
                boolean offline = isOfflineUrl(url);
                if (offline) prepareOfflineDestination(view, url);
                else if (isInternalBrowserUrl(url)) prepareHomeDestination(view);
                else {
                    applyPageAccessPolicy(view, url);
                    applySiteSettings(view, startedHost);
                    // POST and history/provider navigations can bypass shouldOverrideUrlLoading.
                    prepareNavigationConnections(url);
                    installConnectionHintScript(view, url, true);
                }
                updateTabForView(view, url, view.getTitle());
                cosmeticInjected.remove(view);
                if (url != null) {
                    pageHosts.put(view, startedHost);
                    adBlockActiveByView.put(view, Boolean.valueOf(isAdBlockActiveForHost(startedHost)));
                }
                if (view != webView) return;
                // Cancel queued work from the previous document before arranging any early
                // cosmetic task for this one. The old ordering could enqueue the task and then
                // immediately clear it in advanceNavigationSequence().
                advanceNavigationSequence();
                if (url != null) {
                    currentPageUrl = url;
                    currentPageHost = startedHost;
                    if (stagedCredential != null && !currentPageHost.equalsIgnoreCase(stagedCredential.host)) {
                        stagedCredential.clear();
                        stagedCredential = null;
                        stagedCredentialAt = 0L;
                    }
                    mediaSniffer.beginPage(url);
                }
                // Stop the previous document's terminal fade before the new page
                // starts reporting progress. Regular progress updates must not
                // cancel this animation on every callback.
                cancelViewAnimationIfRunning(progressBar);
                blockedAtPageStart = adBlock.getBlockedCount();
                if (view == webView && refreshButton != null) {
                    cancelViewAnimationIfRunning(refreshButton);
                    refreshButton.animate().rotationBy(180f).setDuration(reduceMotion() ? 100L : 220L).start();
                }
                pageCommitted = false;
                pageFinished = false;
                preparedInjection = null;
                schedulePageEnhancements(url, navigationSequence);
                if (url != null && isAdBlockActiveForHost(currentPageHost) &&
                        adBlock.requiresEarlyCosmetic(currentPageHost)) {
                    // Let document-start user scripts claim the navigation worker first; CSS
                    // construction remains off the UI thread and can follow in the same window.
                    scheduleCosmeticInjection(view, currentPageHost);
                }
                requestChromeUpdate();
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                super.onPageCommitVisible(view, url);
                retireMainFrameNavigation(view, url);
                String expectedDocument = startedPageUrls.get(view);
                if (expectedDocument != null && !expectedDocument.equals(navigationDocumentUrl(url))) return;
                NavigationGestureGuard gestureGuard = navigationGestureGuards.get(view);
                if (gestureGuard != null) gestureGuard.onNavigationCommitted(url);
                InitialNavigationGuard guard = initialNavigationGuards.get(view);
                if (guard != null && guard.acknowledge(url) && view == webView && startupNavigationAt != 0L)
                    recordStartupNavigation(getString(R.string.settings_compat_nav_committed), url);
                if (view != webView) return;
                pageCommitted = true;
                injectPreparedStart(navigationSequence);
                // Cached rules compile independently of this callback. Only their network
                // refresh waits for the completed document's idle window.
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                retireMainFrameNavigation(view, url);
                // History can restore the cached home document without onPageStarted. Its
                // last started URL then still belongs to the page we just left; authenticate
                // the restored document before that stale-callback guard returns.
                String settledUrl = view.getUrl() == null ? url : view.getUrl();
                if (isHomeUrl(settledUrl)) verifyTrustedHome(view);
                String expectedDocument = startedPageUrls.get(view);
                if (expectedDocument != null && !expectedDocument.equals(navigationDocumentUrl(url))) {
                    if (view == webView && homeThemeRepairPending &&
                            (isHomeUrl(url) || isHomeUrl(view.getUrl()))) {
                        view.post(new Runnable() {
                            @Override public void run() {
                                if (!activityDestroyed && webView == view &&
                                        isHomeUrl(currentPageUrl) && isHomeUrl(view.getUrl()) && homeThemeRepairPending)
                                    showHome(true);
                            }
                        });
                    }
                    return;
                }
                NavigationGestureGuard gestureGuard = navigationGestureGuards.get(view);
                if (gestureGuard != null) gestureGuard.onNavigationCommitted(url);
                if (isHomeUrl(url) || isHomeUrl(settledUrl)) {
                    // A back gesture can restore a homepage document generated before the
                    // latest theme switch. Native chrome already reflects the new mode, so
                    // replace that stale document before it becomes visible as a mixed page.
                    if (view == webView && (homeThemeRepairPending || !isHomeRenderCurrent(view))) {
                        view.post(new Runnable() {
                            @Override public void run() {
                                if (!activityDestroyed && webView == view &&
                                        isHomeUrl(currentPageUrl) && isHomeUrl(view.getUrl()) &&
                                        (homeThemeRepairPending || !isHomeRenderCurrent(view)))
                                    showHome(true);
                            }
                        });
                        return;
                    }
                }
                InitialNavigationGuard guard = initialNavigationGuards.get(view);
                if (guard != null && guard.acknowledge(settledUrl) && view == webView && startupNavigationAt != 0L)
                    recordStartupNavigation(getString(R.string.settings_compat_nav_finished), settledUrl);
                updateTabForView(view, settledUrl, view.getTitle());
                if (settledUrl != null) {
                    String finishedHost = hostOf(settledUrl);
                    pageHosts.put(view, finishedHost);
                    adBlockActiveByView.put(view, Boolean.valueOf(isAdBlockActiveForHost(finishedHost)));
                    if (isNetworkPage(settledUrl) && isAdBlockActiveForHost(finishedHost)) {
                        // An explicit site rule may already have been scheduled at page start.
                        // Keep that ticket for the same document so the CSS is built only once;
                        // generic subscription selectors still start at page finish.
                        boolean earlyCosmetic = adBlock.requiresEarlyCosmetic(finishedHost);
                        if (!earlyCosmetic || cosmeticInjected.get(view) == null) {
                            if (!earlyCosmetic) cosmeticInjected.remove(view);
                            scheduleCosmeticInjection(view, finishedHost);
                        }
                    }
                }
                if (view != webView) return;
                if (settledUrl != null) {
                    currentPageUrl = settledUrl;
                    currentPageHost = hostOf(settledUrl);
                }
                pageFinished = true;
                pageCommitted = true;
                // onPageFinished can precede window load. The media scheduler verifies the
                // actual load end, then an idle/frame boundary, before wrapping fetch/XHR.
                scheduleLiveMediaCapture(view, settledUrl, navigationSequence);
                if (view == webView && isNetworkPage(settledUrl)) scheduleDeferredStartupWork();
                collectConnectionHints(view, settledUrl, navigationSequence);
                if (refreshButton != null) refreshButton.animate().rotation(0f).setDuration(120L).start();
                injectPreparedStart(navigationSequence);
                injectPreparedEnd(navigationSequence);
                if (dataStore != null && !isInternalBrowserUrl(settledUrl))
                    dataStore.recordVisit(view.getTitle(), settledUrl);
                updateCurrentTab(settledUrl, view.getTitle());
                persistSession();
                requestChromeUpdate();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                // pushState/replaceState can change the page identity without onPageStarted.
                // Keep this separate from startedPageUrls, which also guards page callbacks.
                if (url != null) rememberNavigationSourceDocument(view, url);
                updateTabForView(view, url, view.getTitle());
                if (url != null) pageHosts.put(view, hostOf(url));
                // Cached history restoration may also skip onPageFinished. A URL alone does
                // not grant command access: the probe checks the document's private token.
                if (isHomeUrl(view.getUrl())) verifyTrustedHome(view);
                if (view != webView) return;
                String previousUrl = currentPageUrl;
                if (url != null) {
                    currentPageUrl = url;
                    currentPageHost = hostOf(url);
                }
                String historyUrl = url == null ? view.getUrl() : url;
                if ((isHomeUrl(historyUrl) || isHomeUrl(view.getUrl())) &&
                        (homeThemeRepairPending || !isHomeRenderCurrent(view))) {
                    // History restoration may use the provider's cached document and skip
                    // onPageFinished. Repair the stale themed homepage at the history callback.
                    view.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed && webView == view &&
                                    isHomeUrl(currentPageUrl) && isHomeUrl(view.getUrl()) &&
                                    (homeThemeRepairPending || !isHomeRenderCurrent(view))) showHome(true);
                        }
                    });
                    return;
                }
                updateCurrentTab(url, view.getTitle());
                requestChromeUpdate();
            }

            public boolean onRenderProcessGone(final WebView view, android.webkit.RenderProcessGoneDetail detail) {
                // A renderer callback can arrive after a tab was closed or frozen. Such a
                // detached view must not tear down the surviving tab set during recovery.
                if (activityDestroyed || view == null || tabForView(view) == null) return true;
                // #53: a renderer that died on the scanner page must not be reused, and reloading the
                // capture page in the replacement would only start the crash loop over. Remember why it
                // died so recoverFromRendererLoss() can render the static failure page in a fresh WebView.
                if (isQrScannerUrl(view.getUrl())) {
                    qrRendererFailurePending = true;
                    qrRendererFailureCrashed = detail == null || detail.didCrash();
                }
                if (!rendererRecoveryPending) {
                    rendererRecoveryPending = true;
                    uiHandler.post(new Runnable() {
                        @Override public void run() { recoverFromRendererLoss(); }
                    });
                }
                return true;
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                if (view == webView && !activityDestroyed) {
                    toast(getString(R.string.chrome_toast_cert_failed));
                    String failed = error == null ? currentPageUrl : error.getUrl();
                    String current = view.getUrl();
                    // No compat dialog here: the local error page is shown right below and two
                    // stacked prompts for one failure felt like a bug.
                    final String sslFailed = failed;
                    if (sslFailed != null && !isInternalBrowserUrl(sslFailed) && isNetworkPage(sslFailed)) {
                        view.post(new Runnable() {
                            @Override public void run() {
                                if (activityDestroyed || view != webView) return;
                                showErrorPage(view, sslFailed, 0, "", true);
                            }
                        });
                    }
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame() && request.getUrl() != null)
                    retireMainFrameNavigation(view, request.getUrl().toString());
                if (view != webView || request == null || !request.isForMainFrame() || error == null) return;
                final String failed = request.getUrl() == null ? currentPageUrl : request.getUrl().toString();
                final int code = error.getErrorCode();
                // ERROR_UNKNOWN is what a cancelled navigation reports, so it must not paint an
                // error page over a page the user stopped on purpose.
                if (code == WebViewClient.ERROR_UNKNOWN) {
                    if (failed != null && compatibilityRelevantError(code))
                        maybeOfferCompatibilityMode(failed, getString(R.string.menu_toast_home_load_failed, code));
                    return;
                }
                if (failed == null || isInternalBrowserUrl(failed) || !isNetworkPage(failed)) return;
                final CharSequence detail = error.getDescription();
                view.post(new Runnable() {
                    @Override public void run() {
                        if (activityDestroyed || view != webView) return;
                        showErrorPage(view, failed, code, detail == null ? "" : detail.toString(), false);
                    }
                });
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view, final android.webkit.HttpAuthHandler handler, String host, String realm) {
                if (view != webView || handler == null) { if (handler != null) handler.cancel(); return; }
                final String expectedUrl = view.getUrl();
                final String expectedHost = host == null ? "" : host.toLowerCase(Locale.US);
                final EditText username = new EditText(MainActivity.this);
                username.setHint(getString(R.string.chrome_auth_username_hint));
                username.setSingleLine(true);
                final EditText password = new EditText(MainActivity.this);
                password.setHint(getString(R.string.chrome_auth_password_hint));
                password.setSingleLine(true);
                password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                LinearLayout fields = new LinearLayout(MainActivity.this);
                fields.setOrientation(LinearLayout.VERTICAL);
                fields.setPadding(dp(18), 0, dp(18), 0);
                fields.addView(username);
                fields.addView(password);
                DenyDialog deny = new DenyDialog(handler, null);
                AlertDialog dialog = new AlertDialog.Builder(MainActivity.this).setTitle(getString(R.string.chrome_auth_dialog_title))
                        .setMessage(host + (realm == null || realm.length() == 0 ? "" : " · " + realm)).setView(fields)
                        .setPositiveButton(getString(R.string.chrome_auth_login), new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                String current = view.getUrl();
                                if (activityDestroyed || view != webView || !sameCredentialDocument(expectedUrl, current) ||
                                        !expectedHost.equalsIgnoreCase(hostOf(current))) {
                                    handler.cancel();
                                    toast(getString(R.string.chrome_toast_auth_page_changed));
                                    return;
                                }
                                handler.proceed(username.getText().toString(), password.getText().toString());
                            }
                        }).setNegativeButton(getString(R.string.chrome_action_cancel), deny).setOnCancelListener(deny).create();
                secureDialog(dialog);
                dialog.show();
            }
        });

        target.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (view == webView) {
                    // A queued or merely accepted navigation commonly reports exactly 10%.
                    // Crossing that boundary proves the main-frame load made forward progress.
                    InitialNavigationGuard guard = initialNavigationGuards.get(view);
                    if (newProgress > 10 && guard != null && !guard.isAcknowledged()) {
                        String url = view.getUrl();
                        if (guard.acknowledge(url) && startupNavigationAt != 0L)
                            recordStartupNavigation(getString(R.string.settings_compat_nav_answered), url);
                    }
                    scheduleProgressUpdate(newProgress);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                updateTabForView(view, view.getUrl(), title);
                if (view == webView) requestChromeUpdate();
            }

            @Override
            public void onReceivedIcon(WebView view, android.graphics.Bitmap icon) {
                cacheFavicon(hostOf(view == null ? null : view.getUrl()), icon);
            }

            @Override
            public boolean onJsPrompt(final WebView view, String url, String message,
                                      final String defaultValue, JsPromptResult result) {
                if (handleErrorPagePrompt(view, message, defaultValue, result)) return true;
                if (handleQrScannerPrompt(view, message, defaultValue, result)) return true;
                if (handleAdPickerPrompt(view, message, defaultValue, result)) return true;
                if (message != null && (message.startsWith("__MEDIAN_CREDENTIAL__") ||
                        message.startsWith("__MEDIAN_AUTOFILL__"))) {
                    // Legacy page-controlled password markers are inert. Do not parse them or
                    // let them reach Chromium's prompt UI.
                    if (result != null) result.confirm("");
                    return true;
                }
                if (homeToken != null && homeToken.equals(message)) {
                    // Commands belong to the document that emitted them. Besides the existing token /
                    // trust / built-in-home checks, the emitting view must currently own the live
                    // home document generation — a restored, not yet re-rendered home page has none
                    // (0) and is refused until showHome() issues a generation.
                    final long commandGen = homeDocGens.getOrDefault(view, 0L);
                    final long activeGen = homeDocGens.getOrDefault(webView, 0L);
                    boolean homeDocument = isHomeUrl(view.getUrl());
                    boolean accepted = result != null && view == webView && homeDocument &&
                            HomeTrustPolicy.allowCommand(trustedHomeViews.contains(view),
                                    customHomeViews.contains(view), homeDocument,
                                    HomeTrustPolicy.validGeneration(activeGen) && commandGen == activeGen) &&
                            defaultValue != null && defaultValue.startsWith("median://");
                    if (result != null) result.confirm("");
                    if (accepted) view.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed || view != webView || !isHomeUrl(view.getUrl()) ||
                                    !trustedHomeViews.contains(view) || customHomeViews.contains(view)) return;
                            if (commandGen != homeDocGens.getOrDefault(view, 0L)) return;
                            handleNavigation(view, defaultValue);
                        }
                    });
                    return true;
                }
                if (handleScriptBridgePrompt(view, url, message, result)) return true;
                return super.onJsPrompt(view, url, message, defaultValue, result);
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (target != webView) { callback.onCustomViewHidden(); return; }
                enterFullscreen(view, callback);
            }

            @Override
            public void onHideCustomView() {
                if (target == webView) exitFullscreen();
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                handleWebPermissionRequest(target, request);
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (request != null && request == pendingPermissionRequest) {
                    pendingPermissionRequest = null;
                    pendingWebPermissionResources = null;
                    pendingPermissionView = null;
                    pendingPermissionOrigin = null;
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                handleGeolocationRequest(target, origin, callback);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (adPickerSessions.containsKey(view)) return false;
                SiteSettingsStore.SiteSettings site = siteSettingsStore == null
                        ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(pageHostFor(view));
                int popups = site.get(SiteSettingsStore.POPUPS);
                if (popups == SiteSettingsStore.BLOCK || (!isUserGesture && popups != SiteSettingsStore.ALLOW) ||
                        resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) return false;
                // A drag is not an intentional request for a new window. Explicit per-site
                // ALLOW continues to permit automatic popups as the user requested.
                NavigationGestureGuard gestureGuard = navigationGestureGuards.get(view);
                String sourceDocument = navigationSourceDocument(view);
                if (popups != SiteSettingsStore.ALLOW && isUserGesture &&
                        navigationProtectionActive(navigationSourceHost(view, sourceDocument)) &&
                        gestureGuard != null && gestureGuard.hasRecentDrag(sourceDocument, SystemClock.uptimeMillis())) return false;
                if (tabs.size() >= MAX_TABS) {
                    if (isUserGesture) toast(getString(R.string.chrome_toast_tab_limit_reached, MAX_TABS));
                    return false;
                }
                BrowserTab tab = new BrowserTab();
                WebView popup = createConfiguredWebView();
                if (sourceDocument.length() > 0) popupSourceDocuments.put(popup, sourceDocument);
                bindWebViewToTab(tab, popup);
                tab.lastActiveAt = SystemClock.uptimeMillis();
                tabs.add(tab);
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                activateTab(tabs.size() - 1);
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                BrowserTab tab = tabForView(window);
                if (tab == null) return;
                int index = tabs.indexOf(tab);
                if (index == currentTabIndex) {
                    closeCurrentTab();
                } else if (index >= 0) {
                    tabs.remove(index);
                    destroyTabView(tab, false);
                    if (index < currentTabIndex) currentTabIndex--;
                    renderedTabCount = null;
                    persistSession();
                    requestChromeUpdate();
                }
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (view != webView) {
                    try { if (callback != null) callback.onReceiveValue(null); } catch (RuntimeException ignored) {}
                    return true;
                }
                finishFileChooser(null);
                fileChooserCallback = callback;
                fileChooserView = view;
                fileChooserDocumentUrl = navigationDocumentUrl(view.getUrl());
                Intent intent;
                try {
                    intent = params.createIntent();
                } catch (Exception e) {
                    intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                }
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception e) {
                    finishFileChooser(null);
                    toast(getString(R.string.chrome_toast_no_file_picker));
                    return true;
                }
            }
        });

        target.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                                  String mimetype, long contentLength) {
                if (adPickerSessions.containsKey(target)) return;
                if (looksLikeUserScript(url)) {
                    installScriptFromUrl(url);
                    return;
                }
                enqueueDownload(target, url, userAgent, contentDisposition, mimetype, contentLength);
            }
        });

    }

    private boolean handleWebViewLongPress(final WebView source) {
        WebView.HitTestResult hit = source == null ? null : source.getHitTestResult();
        if (hit == null) return false;
        int type = hit.getType();
        final boolean image = type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        boolean link = type == WebView.HitTestResult.SRC_ANCHOR_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        final String url = hit.getExtra();
        if ((!image && !link) || !isNetworkPage(url)) return false;
        if (!image && looksLikeUserScript(url)) {
            showActionSheet(getString(R.string.menu_script_link_title), hostOf(url),
                    new String[] { getString(R.string.menu_script_install_review), getString(R.string.menu_script_copy_url), getString(R.string.menu_action_open_new_tab) },
                    new int[] { BrowserIconView.SCRIPT, BrowserIconView.PLUS, BrowserIconView.TABS },
                    new SheetHandler() {
                        @Override public void onItem(int which) {
                            if (which == 0) installScriptFromUrl(url);
                            else if (which == 1) {
                                ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                if (manager != null) manager.setPrimaryClip(ClipData.newPlainText("UserScript", url));
                                toast(getString(R.string.menu_script_url_copied));
                            } else openUrlInNewTab(url, true);
                        }
                    });
            return true;
        }
        String[] items = new String[] { getString(R.string.menu_action_open_new_tab), getString(R.string.menu_action_open_background_tab), getString(R.string.downloads_action_copy_url), getString(R.string.menu_action_share_url),
                image ? getString(R.string.menu_action_download_image) : getString(R.string.menu_action_download_link), getString(R.string.menu_action_external_downloader) };
        int[] icons = new int[] { BrowserIconView.PLUS, BrowserIconView.TABS, BrowserIconView.PLUS,
                BrowserIconView.SHARE, BrowserIconView.STORAGE, BrowserIconView.STORAGE };
        showActionSheet(image ? getString(R.string.menu_link_sheet_image_title) : getString(R.string.menu_link_sheet_title), hostOf(url), items, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) openUrlInNewTab(url, true);
                else if (which == 1) openUrlInNewTab(url, false);
                else if (which == 2) {
                    android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) manager.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.chrome_clip_label_link), url));
                    toast(getString(R.string.menu_toast_url_copied));
                } else if (which == 3) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_TEXT, url);
                    try { startActivity(Intent.createChooser(share, getString(R.string.menu_action_share_link))); } catch (Exception e) { toast(getString(R.string.menu_toast_no_share_app)); }
                } else if (which == 4) {
                    String ua = source.getSettings().getUserAgentString();
                    enqueueDownload(source, url, ua, null, image ? "image/*" : "application/octet-stream");
                } else sendToExternalDownloader(url);
            }
        });
        return true;
    }

    private void openUrlInNewTab(String url, boolean foreground) {
        if (!isNetworkPage(url)) return;
        if (tabs.size() >= MAX_TABS) { toast(getString(R.string.chrome_toast_tab_limit_max, MAX_TABS)); return; }
        BrowserTab tab = new BrowserTab();
        tab.url = url;
        String host = hostOf(url);
        tab.title = host.length() == 0 ? getString(R.string.menu_tabs_title_new) : host;
        tabs.add(tab);
        if (foreground) activateTab(tabs.size() - 1);
        else {
            renderedTabCount = null;
            persistSession();
            requestChromeUpdate();
            toast(getString(R.string.menu_toast_opened_background));
        }
    }

    private void enqueueDownload(WebView source, String url, String userAgent,
                                 String contentDisposition, String mimetype) {
        enqueueDownload(source, url, userAgent, contentDisposition, mimetype, 0L);
    }

    private void enqueueDownload(WebView source, String url, String userAgent,
                                 String contentDisposition, String mimetype, long expectedTotalBytes) {
        enqueueDownloadAdvanced(url, userAgent, contentDisposition, mimetype, "",
                downloadContextHeaders(source, url), false, expectedTotalBytes);
    }

    private boolean enqueueDownloadAdvanced(String url, String userAgent, String contentDisposition,
                                            String mimetype, String preferredName, Map<String, String> extraHeaders) {
        return enqueueDownloadAdvanced(url, userAgent, contentDisposition, mimetype, preferredName, extraHeaders, false);
    }

    private boolean enqueueDownloadAdvanced(String url, String userAgent, String contentDisposition,
                                            String mimetype, String preferredName, Map<String, String> extraHeaders,
                                            boolean publicOnly) {
        return enqueueDownloadAdvanced(url, userAgent, contentDisposition, mimetype, preferredName,
                extraHeaders, publicOnly, 0L);
    }

    private boolean enqueueDownloadAdvanced(String url, String userAgent, String contentDisposition,
                                            String mimetype, String preferredName, Map<String, String> extraHeaders,
                                            boolean publicOnly, long expectedTotalBytes) {
        try {
            url = NetworkSecurity.parseHttpUrl(url).toString();
        } catch (Exception invalidUrl) {
            toast(getString(R.string.downloads_toast_http_only));
            return false;
        }
        Uri directory = DownloadDirectory.selectedTree(this);
        if (directory != null && !DownloadDirectory.hasWriteGrant(this, directory)) {
            toast(getString(R.string.downloads_directory_error_grant_expired));
            return false;
        }
        DownloadStore.Item duplicate = services.downloads().findBlockingDuplicate(url, 15000L);
        if (duplicate != null) {
            if (DownloadStore.STATUS_FAILED.equals(duplicate.status))
                toast(getString(R.string.downloads_toast_duplicate_failed));
            else if (DownloadStore.STATUS_PAUSED.equals(duplicate.status))
                toast(getString(R.string.downloads_toast_duplicate_paused));
            else toast(getString(R.string.downloads_toast_duplicate_active));
            return false;
        }
        String filename = uniqueDownloadName(DownloadFileTypes.resolveName(
                url, contentDisposition, mimetype, "", preferredName));
        String resolvedMime = DownloadFileTypes.resolveMime(filename, mimetype, "");
        try {
            long expected = Math.max(0L, expectedTotalBytes);
            enqueueAdaptiveFallback(url, userAgent, filename, resolvedMime, extraHeaders, publicOnly, expected);
            toast(expected > 0L
                    ? getString(R.string.downloads_toast_started_size, filename, humanBytes(expected))
                    : getString(R.string.downloads_toast_started, filename));
            return true;
        } catch (Exception failure) {
            toast(getString(R.string.downloads_toast_stopped, safeMessage(failure)));
        }
        return false;
    }

    private void enqueueAdaptiveFallback(String url, String userAgent, String filename, String mime,
                                         Map<String, String> extraHeaders, boolean publicOnly,
                                         long expectedTotalBytes) throws Exception {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 409);
        boolean wifiOnly = prefs.getBoolean("download_wifi_only", false);
        boolean allowRoaming = prefs.getBoolean("download_allow_roaming", false);
        boolean chargingOnly = prefs.getBoolean("download_charging_only", false);
        String persistedHeaders = downloadHeadersJson(extraHeaders);
        long id = services.downloads().addAdaptive(url, filename, mime,
                userAgent == null ? "" : userAgent, persistedHeaders,
                wifiOnly, allowRoaming, chargingOnly, publicOnly, expectedTotalBytes);
        try {
            Intent service = new Intent(this, AdaptiveDownloadService.class);
            service.setAction(AdaptiveDownloadService.ACTION_DOWNLOAD);
            service.putExtra(AdaptiveDownloadService.EXTRA_ID, id);
            service.putExtra(AdaptiveDownloadService.EXTRA_URL, url);
            service.putExtra(AdaptiveDownloadService.EXTRA_NAME, filename);
            service.putExtra(AdaptiveDownloadService.EXTRA_MIME, mime);
            service.putExtra(AdaptiveDownloadService.EXTRA_USER_AGENT, userAgent == null ? "" : userAgent);
            String cookie = CookieManager.getInstance().getCookie(url);
            service.putExtra(AdaptiveDownloadService.EXTRA_COOKIE, cookie == null ? "" : cookie);
            service.putExtra(AdaptiveDownloadService.EXTRA_HEADERS, persistedHeaders);
            service.putExtra(AdaptiveDownloadService.EXTRA_WIFI_ONLY, wifiOnly);
            service.putExtra(AdaptiveDownloadService.EXTRA_ALLOW_ROAMING, allowRoaming);
            service.putExtra(AdaptiveDownloadService.EXTRA_CHARGING_ONLY, chargingOnly);
            service.putExtra(AdaptiveDownloadService.EXTRA_PUBLIC_ONLY, publicOnly);
            service.putExtra(AdaptiveDownloadService.EXTRA_TOTAL_BYTES, expectedTotalBytes);
            startForegroundService(service);
        } catch (Exception error) {
            services.downloads().remove(id);
            throw error;
        }
    }

    private Map<String, String> downloadContextHeaders(WebView source, String downloadUrl) {
        HashMap<String, String> headers = new HashMap<String, String>();
        String pageUrl = source == null || source.getUrl() == null ? "" : source.getUrl();
        try {
            URL page = NetworkSecurity.parseHttpUrl(pageUrl);
            URL download = NetworkSecurity.parseHttpUrl(downloadUrl);
            if (NetworkSecurity.sameOrigin(page, download)) headers.put("Referer", page.toString());
            else if (!"https".equalsIgnoreCase(page.getProtocol()) || "https".equalsIgnoreCase(download.getProtocol())) {
                String origin = page.getProtocol() + "://" + page.getHost();
                int port = page.getPort();
                if (port >= 0 && port != page.getDefaultPort()) origin += ":" + port;
                headers.put("Referer", origin + "/");
            }
        } catch (Exception e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "构造下载 Referer 失败", e);
        }
        return headers;
    }

    private String uniqueDownloadName(String requested) {
        String name = DownloadFileTypes.sanitize(requested);
        if (name.length() == 0) name = "download.bin";
        HashSet<String> used = new HashSet<String>();
        for (DownloadStore.Item item : services.downloads().getAll()) used.add(item.filename.toLowerCase(Locale.US));
        if (!used.contains(name.toLowerCase(Locale.US))) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i <= 999; i++) {
            String candidate = base + " (" + i + ")" + extension;
            if (!used.contains(candidate.toLowerCase(Locale.US))) return candidate;
        }
        return base + '-' + System.currentTimeMillis() + extension;
    }

    private String downloadHeadersJson(Map<String, String> headers) {
        JSONObject object = new JSONObject();
        if (headers == null) return object.toString();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            String name = header.getKey() == null ? "" : header.getKey().trim();
            String value = header.getValue() == null ? "" : header.getValue();
            if (!NetworkSecurity.validHeader(name, value) || NetworkSecurity.isForbiddenRequestHeader(name) ||
                    NetworkSecurity.isCredentialHeader(name) || "user-agent".equalsIgnoreCase(name)) continue;
            try { object.put(name, value); } catch (Exception e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "编码下载请求头失败", e);
            }
        }
        return object.toString();
    }

    private boolean handleScriptBridgePrompt(final WebView source, String pageUrl, String message, JsPromptResult result) {
        final String prefix = "__MEDIAN_BRIDGE__";
        if (message == null || !message.startsWith(prefix)) return false;
        if (message.length() > SCRIPT_BRIDGE_MAX_MESSAGE_CHARS) {
            result.confirm(bridgeError("request too large"));
            return true;
        }
        String response;
        try {
            JSONObject request = new JSONObject(message.substring(prefix.length()));
            String token = request.optString("t", "");
            final String scriptId = request.optString("s", "");
            String action = request.optString("a", "");
            JSONObject args = request.optJSONObject("p");
            if (args == null) args = new JSONObject();
            String currentUrl = source == null ? "" : source.getUrl();
            String expectedToken = source == null ? null : scriptBridgeTokens.get(source);
            if (source == null || expectedToken == null || token.length() < 32 || !token.equals(expectedToken) ||
                    currentUrl == null || !scriptStore.isRunnable(scriptId) || !scriptStore.matchesUrl(scriptId, currentUrl)) {
                response = bridgeError("unauthorized");
            } else if (!scriptStore.allowsApi(scriptId, action)) {
                response = bridgeError("grant denied");
            } else if ("getValue".equals(action)) {
                String key = args.optString("k", "");
                boolean exists = services.scriptValues().contains(scriptId, key);
                String value = services.scriptValues().getJson(scriptId, key, args.optString("d", "null"));
                response = new JSONObject().put("ok", true).put("exists", exists).put("v", value).toString();
            } else if ("setValue".equals(action)) {
                response = bridgeOk(services.scriptValues().setJson(scriptId, args.optString("k", ""), args.optString("v", "null")));
            } else if ("deleteValue".equals(action)) {
                response = bridgeOk(services.scriptValues().delete(scriptId, args.optString("k", "")));
            } else if ("listValues".equals(action)) {
                response = new JSONObject().put("ok", true).put("v", new JSONArray(services.scriptValues().listJson(scriptId))).toString();
            } else if ("getTab".equals(action)) {
                String tabId = scriptTabIds.get(source);
                String raw = tabId == null ? "{}" : scriptTabValues.get(scriptId + "|" + tabId);
                Object value = new JSONTokener(raw == null ? "{}" : raw).nextValue();
                if (!(value instanceof JSONObject)) value = new JSONObject();
                response = new JSONObject().put("ok", true).put("v", value).toString();
            } else if ("saveTab".equals(action)) {
                String tabId = scriptTabIds.get(source);
                String raw = args.optString("v", "{}");
                Object value = raw.length() <= 1024 * 1024 ? new JSONTokener(raw).nextValue() : null;
                boolean allowed = tabId != null && value instanceof JSONObject;
                if (allowed) allowed = scriptTabValues.put(scriptId + "|" + tabId, raw);
                response = bridgeOk(allowed);
            } else if ("getTabs".equals(action)) {
                JSONObject values = new JSONObject();
                String tabKeyPrefix = scriptId + "|";
                for (Map.Entry<String, String> entry : scriptTabValues.entries()) {
                    if (!entry.getKey().startsWith(tabKeyPrefix)) continue;
                    try {
                        Object value = new JSONTokener(entry.getValue()).nextValue();
                        if (value instanceof JSONObject)
                            values.put(entry.getKey().substring(tabKeyPrefix.length()), value);
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) Log.w(TAG, "解析脚本标签页数据失败", e);
                    }
                }
                String currentTab = scriptTabIds.get(source);
                if (currentTab != null && !values.has(currentTab)) values.put(currentTab, new JSONObject());
                response = new JSONObject().put("ok", true).put("v", values).toString();
            } else if ("openTab".equals(action)) {
                String url = args.optString("u", "");
                boolean allowed = isHttpUrl(url);
                if (allowed) openUrlInNewTab(url, args.optBoolean("active", true));
                response = bridgeOk(allowed);
            } else if ("clipboard".equals(action)) {
                android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                String value = args.optString("v", "");
                boolean allowed = source == webView && activityResumed && manager != null;
                if (allowed) manager.setPrimaryClip(android.content.ClipData.newPlainText("UserScript", value));
                response = bridgeOk(allowed);
            } else if ("notification".equals(action)) {
                String text = args.optString("text", "");
                String notice = args.optString("title", "Median") + (text.length() == 0 ? "" : "：" + text);
                toast(UiText.ellipsize(notice, 240));
                response = bridgeOk(true);
            } else if ("cookie".equals(action)) {
                response = userScriptNetwork().handleCookie(currentUrl, args);
            } else if ("download".equals(action)) {
                String url = args.optString("u", "");
                boolean allowed = isHttpUrl(url) && scriptStore.canConnect(scriptId, url, currentUrl);
                Map<String, String> headers = jsonStringMap(args.optJSONObject("h"));
                boolean pageIsLocal = false;
                try { pageIsLocal = NetworkSecurity.isObviouslyLocalHost(NetworkSecurity.normalizedHost(NetworkSecurity.parseHttpUrl(currentUrl))); }
                catch (Exception e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "解析当前页面地址失败", e);
                }
                response = bridgeOk(allowed && enqueueDownloadAdvanced(url, source.getSettings().getUserAgentString(), null,
                        "application/octet-stream", args.optString("n", ""), headers, !pageIsLocal));
            } else if ("xhr".equals(action)) {
                response = userScriptNetwork().request(source, token, scriptId, args, currentUrl,
                        scriptDocumentGeneration(source));
            } else if ("xhrAbort".equals(action)) {
                userScriptNetwork().abort(token, args.optString("i", ""));
                response = bridgeOk(true);
            } else response = bridgeError("unknown action");
        } catch (Exception e) {
            response = bridgeError("bad request");
        }
        result.confirm(response);
        return true;
    }

    /** Allocate privileged networking only when a userscript actually uses it. */
    private UserScriptNetwork userScriptNetwork() {
        if (userScriptNetwork == null) {
            userScriptNetwork = new UserScriptNetwork(uiHandler, new UserScriptNetwork.Host() {
                @Override public boolean executeNetworkTask(Runnable task) {
                    if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown())
                        throw new RejectedExecutionException(getString(R.string.menu_script_error_network_unavailable));
                    return executeTask(scriptNetworkExecutor, task);
                }
                @Override public boolean canConnect(String scriptId, String url, String pageUrl) {
                    return scriptStore.canConnect(scriptId, url, pageUrl);
                }
                @Override public boolean isCurrentRequestDocument(WebView source, String token,
                        String scriptId, long documentGeneration) {
                    if (activityDestroyed || source == null) return false;
                    String expected = scriptBridgeTokens.get(source);
                    String current = source.getUrl();
                    return expected != null && token.equals(expected) &&
                            documentGeneration == scriptDocumentGeneration(source) &&
                            scriptStore.matchesUrl(scriptId, current);
                }
                @Override public void scheduleCookieFlush() { MainActivity.this.scheduleCookieFlush(); }
            });
        }
        return userScriptNetwork;
    }

    private void scheduleCookieFlush() {
        cookieFlushScheduler.schedule();
    }

    private static Map<String, String> jsonStringMap(JSONObject object) {
        HashMap<String, String> result = new HashMap<String, String>();
        if (object == null) return result;
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            result.put(key, object.optString(key, ""));
        }
        return result;
    }

    private static String bridgeOk(boolean ok) {
        try { return new JSONObject().put("ok", ok).toString(); }
        catch (Exception ignored) { return ok ? "{\"ok\":true}" : "{\"ok\":false}"; }
    }

    private static String bridgeError(String error) {
        try { return new JSONObject().put("ok", false).put("error", error).toString(); }
        catch (Exception ignored) { return "{\"ok\":false}"; }
    }

    private static boolean isHttpUrl(String value) {
        try {
            URL parsed = NetworkSecurity.parseHttpUrl(value);
            return !"median.invalid".equalsIgnoreCase(parsed.getHost());
        } catch (Exception ignored) { return false; }
    }

    private WebResourceResponse interceptRequest(WebView source, String requestUrl) {
        Uri uri = null;
        try { uri = Uri.parse(requestUrl); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "解析请求地址失败", e);
        }
        WebResourceResponse homeAsset = interceptHomeAsset(source, uri);
        if (homeAsset != null) return homeAsset;
        String pageHost = pageHostFor(source);
        if (cachedAdBlockActive(source, pageHost) &&
                (uri == null ? adBlock.shouldBlock(requestUrl, pageHost) : adBlock.shouldBlock(uri, pageHost))) {
            return blockedResponse();
        }
        observeMediaIfLikely(source, uri, "", pageHost);
        return null;
    }

    private WebResourceResponse interceptRequest(WebView source, Uri requestUri) {
        WebResourceResponse homeAsset = interceptHomeAsset(source, requestUri);
        if (homeAsset != null) return homeAsset;
        String pageHost = pageHostFor(source);
        if (cachedAdBlockActive(source, pageHost) && adBlock.shouldBlock(requestUri, pageHost)) {
            return blockedResponse();
        }
        observeMediaIfLikely(source, requestUri, "", pageHost);
        return null;
    }

    private WebResourceResponse interceptRequest(WebView source, WebResourceRequest request) {
        Uri requestUri = request.getUrl();
        boolean mainFrame = request.isForMainFrame();
        WebResourceResponse homeAsset = interceptHomeAsset(source, requestUri);
        if (homeAsset != null) return homeAsset;
        if (customHomeViews.contains(source) && !mainFrame && requestUri != null &&
                ("http".equalsIgnoreCase(requestUri.getScheme()) || "https".equalsIgnoreCase(requestUri.getScheme())) &&
                !"median.invalid".equalsIgnoreCase(requestUri.getHost())) return blockedResponse();
        String pageHost = pageHostFor(source);
        // The context only applies to the main-frame request that starts a navigation. Avoid
        // taking its synchronized lock for every image/script/font/subframe callback; busy pages
        // can dispatch hundreds of those while the navigation ticket remains untouched.
        MainFrameNavigationContext navigationContext = mainFrame ? mainFrameNavigationContexts.get(source) : null;
        MainFrameNavigationContext.Snapshot initiating = mainFrame &&
                navigationContext != null && requestUri != null
                ? navigationContext.take(requestUri.toString(), true) : null;
        NavigationGestureGuard gestureGuard = mainFrame ? navigationGestureGuards.get(source) : null;
        // Request callbacks run off the UI thread. Read only cached source state here;
        // WebView.getUrl() is forbidden and destination settings may already be applied.
        String sourceDocument = "";
        long requestAt = mainFrame ? SystemClock.uptimeMillis() : 0L;
        if (mainFrame) {
            sourceDocument = popupSourceDocuments.get(source);
            if (sourceDocument == null || sourceDocument.length() == 0)
                sourceDocument = navigationSourceDocuments.get(source);
            if (sourceDocument == null) sourceDocument = "";
            if (gestureGuard != null)
                sourceDocument = gestureGuard.navigationSourceDocument(sourceDocument, requestAt);
        }
        String sourceHost = mainFrame ? hostOf(sourceDocument) : "";
        String ruleHost = initiating != null ? initiating.sourceHost :
                mainFrame && sourceHost.length() > 0 ? sourceHost : pageHost;
        boolean adBlockActive = initiating != null ? initiating.protectionEnabled && adBlockEnabled :
                mainFrame && sourceHost.length() > 0 ? navigationProtectionActive(sourceHost) :
                        cachedAdBlockActive(source, pageHost);
        // Request.getRequestHeaders() crosses the WebView provider boundary. Read it for rules
        // that need resource type and for a narrow set of extensionless media endpoints. The
        // performance preset never changes blocking or navigation protection.
        boolean readAccept = shouldReadAcceptHeader(requestUri, mainFrame);
        // Only extensionless media header probes need URL classification before blocking.
        // Reuse that result after blocking; ordinary static assets are scanned just once and
        // blocked assets never pay for optional media discovery.
        boolean mediaUrlClassified = source == webView && !mainFrame && requestUri != null && readAccept;
        boolean inspectMedia = mediaUrlClassified && MediaResourceSniffer.isLikelyMediaRequest(
                requestUri.getEncodedPath(), requestUri.getEncodedQuery(), "");
        boolean mediaHeaderNeeded = mediaUrlClassified && MediaResourceSniffer.shouldProbeMediaHeaders(
                requestUri.getEncodedPath(), requestUri.getEncodedQuery(), inspectMedia);
        boolean needHeaders = mainFrame ||
                (adBlockActive && adBlock.requiresRequestHeaders() && readAccept) ||
                mediaHeaderNeeded;
        Map<String, String> requestHeaders = needHeaders ? request.getRequestHeaders() : null;
        String accept = readAccept ? requestHeader(requestHeaders, "Accept") : "";
        if (adBlockActive && adBlock.shouldBlock(requestUri, ruleHost, accept, mainFrame)) {
            boolean preserveDocument = mainFrame && gestureGuard != null && requestUri != null &&
                    gestureGuard.shouldBlockNavigation(sourceDocument, requestUri.toString(), request.hasGesture(),
                            request.isRedirect(), requestAt);
            if (preserveDocument)
                gestureGuard.onNavigationBlocked(sourceDocument, requestUri.toString(), requestAt);
            return preserveDocument ? blockedNavigationResponse() : blockedResponse();
        }
        if (mainFrame && adBlockActive && gestureGuard != null && requestUri != null) {
            String targetUrl = requestUri.toString();
            if (gestureGuard.shouldBlockNavigation(sourceDocument, targetUrl, request.hasGesture(),
                    request.isRedirect(), requestAt) &&
                    !adBlock.isExplicitlyAllowed(requestUri, ruleHost, "text/html", true)) {
                gestureGuard.onNavigationBlocked(sourceDocument, targetUrl, requestAt);
                return blockedNavigationResponse();
            }
            gestureGuard.onNavigationAccepted(sourceDocument, targetUrl, request.hasGesture(),
                    request.isRedirect(), requestAt);
        }
        if (source == webView && requestUri != null) {
            if (!mediaUrlClassified) inspectMedia = MediaResourceSniffer.isLikelyMediaRequest(
                    requestUri.getEncodedPath(), requestUri.getEncodedQuery(), "");
            String mediaHint = mediaRequestHint(requestHeaders, accept);
            if (inspectMedia || MediaResourceSniffer.isMediaMimeHint(mediaHint))
                observeMediaCandidate(source, requestUri, mediaHint, pageHost);
        }
        return null;
    }

    private boolean cachedAdBlockActive(WebView source, String pageHost) {
        if (source == null) return isAdBlockActiveForHost(pageHost);
        Boolean cached = adBlockActiveByView.get(source);
        if (cached != null) return cached.booleanValue();
        boolean active = isAdBlockActiveForHost(pageHost);
        adBlockActiveByView.put(source, Boolean.valueOf(active));
        return active;
    }

    private static String requestHeader(Map<String, String> headers, String wanted) {
        if (headers == null || headers.size() == 0) return "";
        String exact = headers.get(wanted);
        if (exact != null) return exact;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (wanted.equalsIgnoreCase(entry.getKey())) return entry.getValue() == null ? "" : entry.getValue();
        }
        return "";
    }

    private static String mediaRequestHint(Map<String, String> headers, String accept) {
        String destination = requestHeader(headers, "Sec-Fetch-Dest");
        if ("video".equalsIgnoreCase(destination)) return "video/*";
        if ("audio".equalsIgnoreCase(destination)) return "audio/*";
        String range = requestHeader(headers, "Range");
        if (range.regionMatches(true, 0, "bytes=", 0, 6) &&
                (accept == null || accept.length() == 0 || "*/*".equals(accept.trim())))
            return "application/x-median-range";
        return accept == null ? "" : accept;
    }

    private static boolean shouldReadAcceptHeader(Uri uri, boolean mainFrame) {
        if (mainFrame) return true;
        if (uri == null) return false;
        // Keep this request-interception filter allocation-free for the common static assets.
        // Encoded paths are sufficient for suffix classification and avoid Uri's decode step.
        String path = uri.getEncodedPath();
        if (path == null) return true;
        return !(endsWithIgnoreCase(path, ".png") || endsWithIgnoreCase(path, ".jpg") ||
                endsWithIgnoreCase(path, ".jpeg") || endsWithIgnoreCase(path, ".gif") ||
                endsWithIgnoreCase(path, ".webp") || endsWithIgnoreCase(path, ".svg") ||
                endsWithIgnoreCase(path, ".avif") || endsWithIgnoreCase(path, ".css") ||
                endsWithIgnoreCase(path, ".js") || endsWithIgnoreCase(path, ".mjs") ||
                endsWithIgnoreCase(path, ".woff") || endsWithIgnoreCase(path, ".woff2") ||
                endsWithIgnoreCase(path, ".ttf") || endsWithIgnoreCase(path, ".otf") ||
                endsWithIgnoreCase(path, ".ico") || endsWithIgnoreCase(path, ".json") ||
                endsWithIgnoreCase(path, ".xml") || endsWithIgnoreCase(path, ".rss") ||
                endsWithIgnoreCase(path, ".atom") || endsWithIgnoreCase(path, ".html") ||
                endsWithIgnoreCase(path, ".htm") || endsWithIgnoreCase(path, ".mp4") ||
                endsWithIgnoreCase(path, ".webm") || endsWithIgnoreCase(path, ".m3u8") ||
                endsWithIgnoreCase(path, ".mpd") || endsWithIgnoreCase(path, ".mp3") ||
                endsWithIgnoreCase(path, ".m4a") || endsWithIgnoreCase(path, ".aac") ||
                endsWithIgnoreCase(path, ".ogg") || endsWithIgnoreCase(path, ".opus") ||
                endsWithIgnoreCase(path, ".wav") || endsWithIgnoreCase(path, ".m4s") ||
                endsWithIgnoreCase(path, ".ts"));
    }

    private static boolean endsWithIgnoreCase(String value, String suffix) {
        int start = value.length() - suffix.length();
        return start >= 0 && value.regionMatches(true, start, suffix, 0, suffix.length());
    }

    private void observeMediaIfLikely(WebView source, Uri uri, String accept, String pageHost) {
        if (source != webView || uri == null) return;
        if (!MediaResourceSniffer.isLikelyMediaRequest(uri.getEncodedPath(), uri.getEncodedQuery(), accept)) return;
        observeMediaCandidate(source, uri, accept, pageHost);
    }

    /** Records a candidate after its URL has already passed the cheap path/query filter. */
    private void observeMediaCandidate(WebView source, Uri uri, String accept, String pageHost) {
        if (source != webView || uri == null) return;
        mediaSniffer.observe(uri.toString(), accept, pageHost, "request", 0, 0, 0d);
    }

    private boolean isCurrentLiveMediaDocument(WebView target, String documentUrl, long sequence) {
        if (!isCurrentPageCallback(target, sequence) || !isNetworkPage(documentUrl)) return false;
        String current = target.getUrl();
        String started = startedPageUrls.get(target);
        return isNetworkPage(current) && documentUrl.equals(navigationDocumentUrl(current)) &&
                started != null && documentUrl.equals(navigationDocumentUrl(started));
    }

    /** Small load-state query; no resource/DOM scans or persistent observers before load. */
    private static String liveMediaLoadGateScript(String documentUrl, long sequence, boolean install) {
        String key = JSONObject.quote(sequence + ":" + documentUrl);
        return "(function(){try{var k=" + key + ",u=" + JSONObject.quote(documentUrl) + ";" +
                "function current(){return String(location.href).split('#')[0]===u;}" +
                "function loaded(){if(document.readyState!=='complete')return false;var p=window.performance,n,e;" +
                "if(!p)return false;try{if(typeof p.getEntriesByType==='function')n=p.getEntriesByType('navigation');}catch(_){}" +
                // A modern entry with loadEventEnd=0 is still loading; never replace it with
                // the legacy value. Old providers without navigation entries use Timing 1.
                "if(n&&n.length)e=n[0].loadEventEnd;else e=p.timing&&p.timing.loadEventEnd;" +
                "return typeof e==='number'&&isFinite(e)&&e>0;}" +
                "if(!current()||!loaded())return 0;var g=window.__medianMediaLoadGate;" +
                "if(!g||g.k!==k||g.d!==document){" + (install ? "return 0;" :
                "g={k:k,d:document,ready:false};window.__medianMediaLoadGate=g;" +
                // Deferred JS only signals readiness. Native code rechecks the active view,
                // navigation and Activity before submitting the synchronous install payload.
                "var mark=function(){if(window.__medianMediaLoadGate===g&&g.d===document&&current()&&loaded())g.ready=true;};" +
                "if(typeof window.requestIdleCallback==='function')window.requestIdleCallback(mark,{timeout:1000});" +
                "else if(typeof window.requestAnimationFrame==='function')window.requestAnimationFrame(function(){window.requestAnimationFrame(mark);});" +
                "return 0;") + "}if(!g.ready)return 0;" +
                (install ? MediaProbeScript.install() : "") + "return 1;}catch(e){return 0;}})();";
    }

    private void installLiveMediaCapture(WebView target, String documentUrl, long sequence) {
        if (!isCurrentLiveMediaDocument(target, documentUrl, sequence)) return;
        try { target.evaluateJavascript(liveMediaLoadGateScript(documentUrl, sequence, true), null); }
        catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "安装媒体捕获门脚本失败", e);
        }
    }

    /** Waits for real load completion and idle/double-rAF, with a finite polling budget. */
    private void scheduleLiveMediaCapture(final WebView target, final String documentUrl,
                                          final long expectedSequence) {
        final String expectedDocument = navigationDocumentUrl(documentUrl);
        if (!isCurrentLiveMediaDocument(target, expectedDocument, expectedSequence) ||
                liveMediaCaptureSequence == expectedSequence) return;
        liveMediaCaptureSequence = expectedSequence;
        uiHandler.postDelayed(new Runnable() {
            private int checks;
            @Override public void run() {
                if (!isCurrentLiveMediaDocument(target, expectedDocument, expectedSequence)) return;
                checks++;
                final Runnable retry = this;
                try {
                    target.evaluateJavascript(liveMediaLoadGateScript(expectedDocument, expectedSequence, false),
                            new ValueCallback<String>() {
                        @Override public void onReceiveValue(String value) {
                            if (!isCurrentLiveMediaDocument(target, expectedDocument, expectedSequence)) return;
                            if ("1".equals(value)) installLiveMediaCapture(target, expectedDocument, expectedSequence);
                            else if ("0".equals(value) && checks < 24) {
                                uiHandler.postDelayed(retry, checks < 4 ? 500L : 2000L);
                            }
                        }
                    });
                } catch (RuntimeException e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "调度媒体捕获门脚本失败", e);
                }
            }
        }, 250L);
    }

    /** Copies WebView-owned icon pixels before handing the bounded write to the worker queue. */
    private void cacheFavicon(final String host, android.graphics.Bitmap icon) {
        if (icon == null || host == null || host.length() == 0 || favicons == null ||
                scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown()) return;
        final android.graphics.Bitmap copy;
        try { copy = icon.copy(android.graphics.Bitmap.Config.ARGB_8888, false); }
        catch (RuntimeException error) { return; }
        if (!executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                boolean stored = false;
                try {
                    // File metadata checks can block on cold storage; keep them off the UI
                    // callback that receives the page favicon.
                    if (!activityDestroyed && !favicons.has(host)) stored = favicons.put(host, copy);
                } finally { copy.recycle(); }
                if (stored && !activityDestroyed) uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!activityDestroyed && webView != null && isHomeUrl(webView.getUrl()))
                            refreshHomeFavicon(webView, host);
                    }
                });
            }
        })) {
            copy.recycle();
        }
    }

    private WebResourceResponse interceptHomeAsset(WebView source, Uri uri) {
        if (source == null || uri == null ||
                !"https".equalsIgnoreCase(uri.getScheme()) ||
                !"median.invalid".equalsIgnoreCase(uri.getHost())) return null;
        // 图标是只读的本机小图、不含任何用户数据，所以放在信任校验之前：冷启恢复时旧主页文档的
        // token 探针会异步把刚建立的信任清掉，新文档的 <img> 请求正好落进这个窗口（真机实测
        // 探针 false → 4 个 /favicon 请求 → 探针 true）。要求信任只会把请求退回真实网络
        // （median.invalid 必然失败），图标退化占位字母且 alreadyRendered 不会再重绘。
        if ("/favicon".equals(uri.getPath())) return faviconResponse(uri.getQueryParameter("host"));
        if (!trustedHomeViews.contains(source)) return null;
        if ("/home-custom".equals(uri.getPath())) {
            if (!customHomeViews.contains(source)) return blockedResponse();
            String html = prefs == null ? "" : prefs.getString("home_custom_html", "");
            if (!CustomHomeHtml.valid(html)) return blockedResponse();
            byte[] data = CustomHomeHtml.document(html).getBytes(StandardCharsets.UTF_8);
            return new WebResourceResponse("text/html", "UTF-8", new ByteArrayInputStream(data));
        }
        if (homeImages == null) return blockedResponse();
        HomeImageStore.Kind kind;
        if ("/home-wallpaper".equals(uri.getPath())) kind = HomeImageStore.Kind.WALLPAPER;
        else if ("/home-logo".equals(uri.getPath())) kind = HomeImageStore.Kind.LOGO;
        else return null;
        try {
            InputStream input = homeImages.open(kind);
            return input == null ? blockedResponse() : new WebResourceResponse(homeImages.mime(kind), null, input);
        } catch (Exception ignored) {
            return blockedResponse();
        }
    }

    /**
     * 主页图标的只读响应。no-store 是必需的：一次 404（图标当时还没有）会毒化 Blink 里同 URL
     * 的图片条目，之后即使 PNG 已经落盘，同一个 url 也不会再渲染（真机实测）。
     */
    private WebResourceResponse faviconResponse(String host) {
        Map<String, String> headers = new HashMap<String, String>(2);
        headers.put("Cache-Control", "no-store");
        InputStream input = favicons == null ? null : favicons.open(host);
        if (input == null) return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                headers, new ByteArrayInputStream(EMPTY_RESPONSE));
        return new WebResourceResponse("image/png", null, 200, "OK", headers, input);
    }

    private void scheduleCosmeticInjection(final WebView source, final String pageHost) {
        if (source == null || pageHost == null || pageHost.length() == 0) return;
        // YouTube is intentionally excluded from cosmetic filtering because generic selectors
        // can interfere with its player. Avoid even scheduling an empty cleanup script there.
        if (!adBlock.cosmeticFilteringAllowed(pageHost)) return;
        final String documentUrl = startedPageUrls.get(source);
        if (documentUrl == null || !isNetworkPage(documentUrl)) return;
        // Generic subscription selectors are useful after the document has painted, but a large
        // CSS payload can compete with the first interactive frame. Explicit user selectors keep
        // their document-start path; generic selectors yield briefly to first paint.
        final long uiDelay = adBlock.requiresEarlyCosmetic(pageHost) ? 0L : 120L;
        final Object ticket = new Object();
        if (cosmeticInjected.putIfAbsent(source, ticket) != null) return;
        if (!executeTask(navigationExecutor, new Runnable() {
            @Override public void run() {
                if (cosmeticInjected.get(source) != ticket || activityDestroyed ||
                        !documentUrl.equals(startedPageUrls.get(source)) ||
                        !pageHost.equalsIgnoreCase(pageHostFor(source))) {
                    cosmeticInjected.remove(source, ticket);
                    return;
                }
                final String css = adBlock.cosmeticCssForHost(pageHost);
                // Quote and assemble the payload off the UI thread. JSONObject.quote scans the
                // whole CSS string and was visible as a main-thread hitch on large subscriptions.
                final String script = "(function(){var u=" + JSONObject.quote(documentUrl) + ",c=" + JSONObject.quote(css) +
                        ",n=0;function f(){if(location.href.split('#')[0]!==u)return;var p=document.head||document.documentElement;" +
                        "if(!p){if(++n<10)setTimeout(f,30);return;}var s=document.getElementById('__median_adblock');" +
                        "if(!c){if(s)s.remove();return;}if(!s){s=document.createElement('style');s.id='__median_adblock';p.appendChild(s);}if(s.textContent!==c)s.textContent=c;}f();})();";
                Runnable apply = new Runnable() {
                    @Override public void run() {
                        if (cosmeticInjected.get(source) != ticket) return;
                        if (activityDestroyed || tabForView(source) == null ||
                                !documentUrl.equals(startedPageUrls.get(source)) ||
                                !documentUrl.equals(navigationDocumentUrl(source.getUrl())) ||
                                !pageHost.equalsIgnoreCase(pageHostFor(source)) || !isAdBlockActiveForHost(pageHost)) {
                            cosmeticInjected.remove(source, ticket);
                            return;
                        }
                        try { source.evaluateJavascript(script, null); }
                        catch (RuntimeException ignored) { cosmeticInjected.remove(source, ticket); }
                        // Keep the ticket settled for this document so blocked subresources do not
                        // enqueue another CSS build.
                    }
                };
                if (uiDelay == 0L) uiHandler.post(apply); else uiHandler.postDelayed(apply, uiDelay);
            }
        })) cosmeticInjected.remove(source, ticket);
    }

    private void refreshCosmeticFilters() {
        if (activityDestroyed) return;
        for (BrowserTab tab : tabs) {
            WebView source = tab.liveView;
            if (source == null || !isNetworkPage(source.getUrl())) continue;
            String host = hostOf(source.getUrl());
            if (!isAdBlockActiveForHost(host)) continue;
            cosmeticInjected.remove(source);
            scheduleCosmeticInjection(source, host);
        }
    }

    private WebResourceResponse blockedResponse() {
        return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(EMPTY_RESPONSE));
    }

    private WebResourceResponse blockedNavigationResponse() {
        // A 204 cancels main-frame navigation without committing an empty replacement
        // document. This also covers POST requests that skip the override callback.
        return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                Collections.<String, String>emptyMap(), new ByteArrayInputStream(EMPTY_RESPONSE));
    }

    private void observeNavigationTouch(WebView source, MotionEvent event) {
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        if (guard == null || event == null) return;
        String document = navigationSourceDocument(source);
        long now = SystemClock.uptimeMillis();
        int action = event.getActionMasked();
        int pointers = event.getPointerCount();
        if (action == MotionEvent.ACTION_DOWN) {
            guard.onDown(document, now, event.getX(), event.getY(), pointers);
        } else if (action == MotionEvent.ACTION_MOVE) {
            guard.onMove(document, now, event.getX(), event.getY(), pointers);
        } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            guard.reset();
        } else if (action == MotionEvent.ACTION_UP) {
            guard.onUp(document, now, pointers);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            guard.onCancel(document, now);
        }
    }

    private String navigationSourceDocument(WebView source) {
        if (source == null) return "";
        String opener = popupSourceDocuments.get(source);
        if (opener != null && opener.length() > 0) return opener;
        String remembered = navigationSourceDocuments.get(source);
        if (remembered != null && remembered.length() > 0) return remembered;
        String current = source.getUrl();
        return current == null ? "" : navigationDocumentUrl(current);
    }

    private void rememberNavigationSourceDocument(WebView source, String url) {
        String document = navigationDocumentUrl(url);
        String previous = navigationSourceDocuments.put(source, document);
        if (document.equals(previous)) return;
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        if (guard != null) guard.migrateDocument(previous, document);
    }

    private String protectedNavigationSourceDocument(WebView source) {
        String document = navigationSourceDocument(source);
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        return guard == null ? document : guard.navigationSourceDocument(document, SystemClock.uptimeMillis());
    }

    private void rememberAcceptedTouchNavigation(WebView source, String targetUrl,
                                                  boolean hasGesture, boolean serverRedirect) {
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        if (guard == null) return;
        String document = protectedNavigationSourceDocument(source);
        if (navigationProtectionActive(navigationSourceHost(source, document)))
            guard.onNavigationAccepted(document, targetUrl, hasGesture, serverRedirect, SystemClock.uptimeMillis());
    }

    private String navigationSourceHost(WebView source, String document) {
        String host = hostOf(document);
        if (host.length() > 0) return host;
        return pageHostFor(source);
    }

    private boolean navigationProtectionActive(String sourceHost) {
        return sourceHost != null && sourceHost.length() > 0 && isAdBlockActiveForHost(sourceHost);
    }

    private void rememberMainFrameNavigation(WebView source, String targetUrl) {
        String sourceHost = navigationSourceHost(source, protectedNavigationSourceDocument(source));
        rememberMainFrameNavigation(source, targetUrl, sourceHost, navigationProtectionActive(sourceHost));
    }

    private void rememberMainFrameNavigation(WebView source, String targetUrl, String sourceHost,
                                              boolean protectionEnabled) {
        MainFrameNavigationContext context = mainFrameNavigationContexts.get(source);
        if (context != null) context.arm(targetUrl, sourceHost, protectionEnabled);
    }

    private void clearMainFrameRequest(WebView source) {
        MainFrameNavigationContext context = mainFrameNavigationContexts.get(source);
        if (context != null) context.clear();
    }

    private void clearMainFrameNavigation(WebView source) {
        clearMainFrameRequest(source);
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        if (guard != null) guard.reset();
    }

    private void retireMainFrameNavigation(WebView source, String url) {
        MainFrameNavigationContext context = mainFrameNavigationContexts.get(source);
        if (context != null) context.clearForUrl(url);
    }

    private void reloadWebView(WebView target) {
        clearMainFrameNavigation(target);
        prepareHistoryConnectionHints(target, 0);
        target.reload();
    }

    private void goBackWebView(WebView target) {
        if (target == webView) resetAddressEditing();
        clearMainFrameNavigation(target);
        prepareHistoryConnectionHints(target, -1);
        target.goBack();
    }

    /**
     * The error page's own back button: steps over the failed navigation the error document was
     * rendered for, and over the error documents of earlier attempts (see
     * {@link ErrorPageUrlSync#backStepsToPreviousDocument}).
     *
     * @return false when the WebView has no earlier real document, so the caller shows the home page
     */
    private boolean goBackToPreviousDocument(WebView target) {
        int steps = errorPageBackSteps(target);
        if (steps <= 0) return false;
        if (target == webView) resetAddressEditing();
        clearMainFrameNavigation(target);
        prepareHistoryConnectionHints(target, -steps);
        target.goBackOrForward(-steps);
        return true;
    }

    private int errorPageBackSteps(WebView target) {
        android.webkit.WebBackForwardList list = target == null ? null : target.copyBackForwardList();
        if (list == null) return 0;
        List<String> historyUrls = new ArrayList<String>(list.getSize());
        for (int i = 0; i < list.getSize(); i++) {
            android.webkit.WebHistoryItem item = list.getItemAtIndex(i);
            historyUrls.add(item == null ? null : item.getUrl());
        }
        return ErrorPageUrlSync.backStepsToPreviousDocument(historyUrls, list.getCurrentIndex(),
                errorSlotUrls.get(target));
    }

    private void goForwardWebView(WebView target) {
        if (target == webView) resetAddressEditing();
        clearMainFrameNavigation(target);
        prepareHistoryConnectionHints(target, 1);
        target.goForward();
    }

    private void prepareHistoryConnectionHints(WebView target, int offset) {
        if (target == null) return;
        String url = null;
        if (offset == 0) url = target.getUrl();
        else {
            android.webkit.WebBackForwardList history = target.copyBackForwardList();
            int index = history.getCurrentIndex() + offset;
            if (index >= 0 && index < history.getSize()) url = history.getItemAtIndex(index).getUrl();
        }
        if (isNetworkPage(url)) {
            prepareNavigationConnections(url);
            installConnectionHintScript(target, url);
        } else removeConnectionHintScript(target);
    }

    private boolean shouldBlockPageNavigation(WebView source, String targetUrl, boolean hasGesture,
                                               boolean serverRedirect) {
        if (source == null || !isNetworkPage(targetUrl)) return false;
        String sourceDocument = protectedNavigationSourceDocument(source);
        String sourceHost = navigationSourceHost(source, sourceDocument);
        if (!navigationProtectionActive(sourceHost)) return false;
        Uri target;
        try { target = Uri.parse(targetUrl); } catch (RuntimeException ignored) { return false; }
        NavigationGestureGuard guard = navigationGestureGuards.get(source);
        long navigationAt = SystemClock.uptimeMillis();
        // Main-frame document rules are evaluated against the page that initiated the request.
        if (adBlock.shouldBlock(target, sourceHost, "text/html", true)) {
            if (guard != null && guard.shouldBlockNavigation(sourceDocument, targetUrl, hasGesture,
                    serverRedirect, navigationAt))
                guard.onNavigationBlocked(sourceDocument, targetUrl, navigationAt);
            return true;
        }
        if (guard == null ||
                !guard.shouldBlockNavigation(sourceDocument, targetUrl, hasGesture, serverRedirect,
                        navigationAt)) return false;
        // A navigation heuristic must also respect scoped @@ document allow rules.
        boolean navigationAllowed = adBlock.isExplicitlyAllowed(target, sourceHost, "text/html", true);
        if (!navigationAllowed)
            guard.onNavigationBlocked(sourceDocument, targetUrl, navigationAt);
        return !navigationAllowed;
    }

    private boolean handleNavigation(WebView source, String url) {
        return handleNavigation(source, url, false);
    }

    /**
     * @param userTypedCommand the same internal URL, but typed into the omnibox by the user
     *     instead of emitted by a document. {@link InternalNavigationPolicy} only trusts the
     *     built-in homepage because a webpage could otherwise forge a command; an explicit
     *     keystroke-and-Enter is that trust decision already (D-09: median://bookmark-new).
     */
    private boolean handleNavigation(WebView source, String url, boolean userTypedCommand) {
        if (url == null) return false;
        if (!startupReady && url.startsWith("median://")) {
            requireStartupReady();
            return true;
        }
        Uri parsed;
        try { parsed = Uri.parse(url); } catch (RuntimeException ignored) { return true; }
        if ("median".equalsIgnoreCase(parsed.getScheme())) {
            if (!userTypedCommand && !InternalNavigationPolicy.canHandleCommand(
                    source != null && trustedHomeViews.contains(source),
                    source != null && customHomeViews.contains(source))) {
                // Internal schemes from ordinary webpages are blocked silently. A legitimate
                // homepage click must never punish the user because WebView exposed a pending URL.
                return true;
            }
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if ("engine".equals(host)) {
                setSearchEngine(uri.getQueryParameter("name"));
            } else if ("search".equals(host)) {
                String engine = uri.getQueryParameter("engine");
                String query = uri.getQueryParameter("q");
                setSearchEngine(engine);
                loadInput(query);
            } else if ("open".equals(host)) {
                loadInput(uri.getQueryParameter("url"));
            } else if ("bookmarks".equals(host)) {
                openBookmarkManager(null);
            } else if ("bookmark-new".equals(host)) {
                // D-09 cross-lane contract: the homepage empty state links straight here, so the
                // user lands in the editor instead of a list page plus a second tap. The protocol
                // string is fixed as median://bookmark-new on both sides; no variants.
                if (bookmarkFolders != null) showBookmarkEditor(null, "", "", BookmarkFolderStore.ROOT);
            } else if ("folders".equals(host)) {
                openBookmarkManager(null);
            } else if ("folder".equals(host)) {
                bookmarkFolderRootBackAction = null;
                showBookmarkFolder(uri.getQueryParameter("id"));
            } else if ("shortcut-actions".equals(host)) {
                // 主页快捷项长按（D-10）。命令仍走同一条 token + trustedHomeViews 校验路径
                // （见 onJsPrompt），且只接受已存在的快捷项：不解析任意 URL、不新开游离通道。
                String folderId = uri.getQueryParameter("folder");
                String targetUrl = uri.getQueryParameter("url");
                showHomeShortcutActions(homeShortcutFor(folderId != null && folderId.length() > 0
                        ? "f:" + folderId : targetUrl));
            }
            return true;
        }
        if (isReservedInternalHost(url)) {
            retireMainFrameNavigation(source, url);
            // Only pages rendered by Median itself may occupy the private internal origin.
            return !isHomeUrl(url) && !isQrScannerUrl(url);
        }
        if (looksLikeUserScript(url)) {
            retireMainFrameNavigation(source, url);
            installScriptFromUrl(url);
            return true;
        }
        if (isNetworkPage(url)) {
            String cleaned = shouldCleanTracking(hostOf(url)) ? UrlCleaner.cleanTracking(url) : url;
            if (!url.equals(cleaned)) {
                loadNetworkUrlFromPage(source, cleaned);
                toast(getString(R.string.chrome_toast_tracking_removed));
                return true;
            }
        }
        if (shouldUpgradeHttp(url)) {
            loadNetworkUrlFromPage(source, "https://" + url.substring(7));
            return true;
        }
        if (isNetworkPage(url) || "about:blank".equalsIgnoreCase(url) || isOfflineUrl(url)) return false;
        if (url.regionMatches(true, 0, "data:", 0, 5) || url.regionMatches(true, 0, "about:", 0, 6)) { toast(getString(R.string.chrome_toast_opaque_target_blocked)); return true; }
        confirmExternalNavigation(url);
        return true;
    }

    private boolean isOfflineUrl(String url) {
        try {
            Uri uri = Uri.parse(url);
            String name = uri.getLastPathSegment();
            return "content".equalsIgnoreCase(uri.getScheme()) && OfflineContentProvider.AUTHORITY.equals(uri.getAuthority()) &&
                    name != null && name.matches("[A-Za-z0-9._-]+") && name.endsWith(".mht");
        } catch (RuntimeException ignored) { return false; }
    }

    private String homeOpenMode() {
        return HomeOpenPolicy.normalize(prefs.getString("home_open_mode", ""),
                prefs.getBoolean("restore_tabs", false));
    }

    private String normalizeConfiguredHomeUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() == 0 || value.length() > 2048) return "";
        if (!OmniboxInput.isExplicitHttpUrl(value)) {
            if (!OmniboxInput.looksLikeWebAddress(value)) return "";
            value = OmniboxInput.withDefaultHttpsScheme(value);
        }
        try { value = NetworkSecurity.parseHttpUrl(value).toString(); }
        catch (Exception invalid) { return ""; }
        if ("median.invalid".equalsIgnoreCase(Uri.parse(value).getHost())) return "";
        if (shouldUpgradeHttp(value)) value = "https://" + value.substring(7);
        try { return NetworkSecurity.parseHttpUrl(value).toString(); }
        catch (Exception invalid) { return ""; }
    }

    private String configuredHomeUrl() {
        String custom = normalizeConfiguredHomeUrl(prefs.getString("home_custom_url", ""));
        return HomeOpenPolicy.usesCustomUrl(homeOpenMode(), false, custom) ? custom : HOME_URL;
    }

    private String homeOpenBehaviorLabel() {
        String mode = homeOpenMode();
        if (HomeOpenPolicy.KEEP_LAST.equals(mode)) return getString(R.string.settings_home_value_keep_last);
        if (HomeOpenPolicy.OPEN_CUSTOM_URL.equals(mode)) {
            String custom = normalizeConfiguredHomeUrl(prefs.getString("home_custom_url", ""));
            return custom.length() == 0 ? getString(R.string.chrome_value_custom_home_unset)
                    : getString(R.string.chrome_value_custom_home, hostOf(custom));
        }
        return getString(R.string.settings_home_open_home);
    }

    private void openConfiguredHome() {
        String target = configuredHomeUrl();
        if (isHomeUrl(target)) showHome();
        else {
            updateCurrentTab(target, getString(R.string.chrome_action_home));
            loadInput(target);
        }
    }

    /** Applies page-type access independently from performance tuning or the previously visible URL. */
    private void applyPageAccessPolicy(WebView target, String url) {
        if (target == null) return;
        boolean offline = isOfflineUrl(url);
        WebSettings settings = target.getSettings();
        settings.setAllowContentAccess(offline);
        settings.setBlockNetworkLoads(offline);
    }

    /** Restores the trusted local homepage baseline after restrictive site or MHTML settings. */
    private void prepareHomeDestination(WebView target) {
        if (target == null) return;
        removeConnectionHintScript(target);
        clearMainFrameNavigation(target);
        applyPageAccessPolicy(target, HOME_URL);
        appliedSiteSettings.remove(target);
        WebSettings settings = target.getSettings();
        target.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try { WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false); }
            catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "关闭算法反色失败", e);
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            try { settings.setForceDark(WebSettings.FORCE_DARK_OFF); }
            catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "设置主页强制深色失败", e);
            }
        }
        settings.setJavaScriptEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setBlockNetworkImage(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setTextZoom(systemTextZoom());
    }

    /** MHTML can read only its own provider content and cannot execute archived JavaScript. */
    private void prepareOfflineDestination(WebView target, String url) {
        if (target == null || !isOfflineUrl(url)) return;
        removeConnectionHintScript(target);
        clearMainFrameNavigation(target);
        applyPageAccessPolicy(target, url);
        // A cached settings key must never suppress re-applying JavaScript/image policy when the
        // user returns to the same online host.
        appliedSiteSettings.remove(target);
        WebSettings settings = target.getSettings();
        settings.setJavaScriptEnabled(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setBlockNetworkImage(false);
    }

    /** Clears any offline-page state before WebView accepts an HTTP(S) main-frame request. */
    private void prepareNetworkDestination(WebView target, String url) {
        if (target == null || !isNetworkPage(url)) return;
        prepareNetworkDestination(target, url, hostOf(url));
    }

    private void prepareNetworkDestination(WebView target, String url, String host) {
        trustedHomeViews.remove(target);
        customHomeViews.remove(target);
        homeDocGens.remove(target);
        applyPageAccessPolicy(target, url);
        applySiteSettings(target, host);
        installConnectionHintScript(target, url);
    }

    private void removeConnectionHintScript(WebView target) {
        connectionHints.removeConnectionHintScript(target);
    }

    private void installConnectionHintScript(WebView target, String url) {
        connectionHints.installConnectionHintScript(target, url);
    }

    private void installConnectionHintScript(WebView target, String url, boolean applyToCurrentDocument) {
        connectionHints.installConnectionHintScript(target, url, applyToCurrentDocument);
    }

    private void collectConnectionHints(WebView source, String url, long sequence) {
        connectionHints.collectConnectionHints(source, url, sequence);
    }

    private void clearConnectionHints() {
        connectionHints.clearConnectionHints();
    }

    private void prepareNavigationConnections(String url) {
        connectionHints.prepareNavigationConnections(url);
    }

    /** Prepares the destination settings before issuing an HTTP(S) navigation. */
    private void loadNetworkUrl(WebView target, String url) {
        clearMainFrameNavigation(target);
        String host = hostOf(url);
        loadNetworkUrl(target, url, host, navigationProtectionActive(host));
    }

    private void loadNetworkUrlFromPage(WebView source, String url) {
        String sourceHost = navigationSourceHost(source, protectedNavigationSourceDocument(source));
        rememberAcceptedTouchNavigation(source, url, false, false);
        loadNetworkUrl(source, url, sourceHost, navigationProtectionActive(sourceHost));
    }

    private void loadNetworkUrl(WebView target, String url, String sourceHost, boolean protectionEnabled) {
        if (target == null || url == null) return;
        String host = hostOf(url);
        if (host.length() == 0 || !(url.regionMatches(true, 0, "https://", 0, 8) ||
                url.regionMatches(true, 0, "http://", 0, 7))) return;

        // Let Chromium prepare its own reusable connection while the destination's settings and
        // navigation bookkeeping are applied. This is an origin hint for an accepted navigation.
        prepareNavigationConnections(url);

        // Mark that user has navigated when loading a network URL
        if (target == webView && !isHomeUrl(url)) {
            userHasNavigated = true;
        }

        rememberMainFrameNavigation(target, url, sourceHost, protectionEnabled);
        prepareNetworkDestination(target, url, host);
        watchInitialNetworkNavigation(target, url);
        if (target == webView) {
            currentPageUrl = url;
            currentPageHost = host;
        }
        startedPageUrls.remove(target);
        target.loadUrl(url);
    }

    private void watchInitialNetworkNavigation(final WebView target, String url) {
        if (target == null || target != webView || !startupReady) return;
        // Every caller has already accepted an HTTP(S) main-frame destination. Re-parsing it into
        // java.net.URL here only allocates on the first-navigation path and cannot make loadUrl safer.
        InitialNavigationGuard guard = initialNavigationGuards.get(target);
        if (guard == null) {
            InitialNavigationGuard created = new InitialNavigationGuard();
            InitialNavigationGuard existing = initialNavigationGuards.putIfAbsent(target, created);
            guard = existing == null ? created : existing;
        }
        long generation = guard.arm(url);
        if (generation != 0L) {
            if (startupNavigationAt == 0L) startupNavigationAt = SystemClock.elapsedRealtime();
            // A cold Chromium provider can spend a short interval before it dispatches
            // onPageStarted. Recovery remains bounded, while startedPageUrls prevents a second
            // socket once the provider has accepted the request.
            scheduleInitialNavigationRetry(target, generation, INITIAL_NAVIGATION_ACK_MS);
        }
    }

    private void scheduleInitialNavigationRetry(final WebView target, final long generation, long delayMs) {
        if (generation == 0L) return;
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (activityDestroyed || target != webView) return;
                InitialNavigationGuard guard = initialNavigationGuards.get(target);
                if (guard == null || guard.pendingGeneration() != generation || !activityResumed) return;
                // onPageStarted means the provider accepted the document, but it can remain at
                // the initial 10% progress for a slow origin. Reloading an already-started page
                // here creates a second connection and is the main source of cold-start stalls.
                if (startedPageUrls.get(target) != null) return;
                String providerUrl = target.getUrl();
                if (target.getProgress() > 10 && providerUrl != null &&
                        providerUrl.equals(currentPageUrl) && isNetworkPage(providerUrl)) {
                    // Some WebView versions update getUrl() before dispatching onPageStarted.
                    // Treat that state as an acknowledgement instead of issuing a duplicate
                    // socket request during the cold provider window.
                    if (guard.acknowledge(providerUrl))
                        recordStartupNavigation(getString(R.string.settings_compat_nav_accepted), providerUrl);
                    return;
                }
                // Several System WebView builds publish the destination URL before their first
                // progress callback. That is already an accepted navigation; reloading it here
                // creates a second socket and can make a cold page appear to take several
                // seconds. Retire the watchdog and let the provider finish its queued request.
                if (providerUrl != null && providerUrl.equals(currentPageUrl) &&
                        isNetworkPage(providerUrl)) {
                    if (guard.acknowledge(providerUrl))
                        recordStartupNavigation(getString(R.string.settings_compat_nav_accepted), providerUrl);
                    return;
                }
                if (!target.isAttachedToWindow()) {
                    scheduleInitialNavigationRetry(target, generation, 220L);
                    return;
                }
                String retryUrl = guard.claimRetry(generation);
                if (retryUrl.length() == 0) return;
                recordStartupNavigation(getString(R.string.settings_compat_nav_reloaded), retryUrl);
                String retryHost = hostOf(retryUrl);
                clearMainFrameNavigation(target);
                prepareNetworkDestination(target, retryUrl, retryHost);
                currentPageUrl = retryUrl;
                currentPageHost = retryHost;
                if (retryUrl.equals(target.getUrl())) reloadWebView(target);
                else target.loadUrl(retryUrl);
            }
        }, Math.max(0L, delayMs));
    }

    /** Persists one privacy-safe cold-start record for the built-in compatibility report. */
    private void recordStartupNavigation(String result, String url) {
        if (prefs == null || startupNavigationAt == 0L) return;
        long now = SystemClock.elapsedRealtime();
        PackageInfo provider = WebView.getCurrentWebViewPackage();
        String webViewVersion = provider == null ? getString(R.string.chrome_value_unknown)
                : provider.packageName + " " + provider.versionName;
        String report = getString(R.string.settings_compat_startup_report, result,
                Math.max(0L, startupReadyAt - startupStartedAt),
                Math.max(0L, startupNavigationAt - startupStartedAt),
                Math.max(0L, now - startupStartedAt),
                hostOf(url),
                webViewVersion,
                startupDiagnostic(),
                WebViewNavigationWarmupCompat.getDiagnosticReport());
        prefs.edit().putString(PREF_STARTUP_DIAGNOSTIC, report).apply();
    }

    /** The startup mode label as it reads before any startup callback has landed. */
    private String startupDiagnostic() {
        return webViewStartupDiagnostic == null
                ? getString(R.string.settings_compat_startup_compatible) : webViewStartupDiagnostic;
    }

    private void loadInput(String input) {
        if (input == null) return;
        // Any navigation retires the candidate list: the rows describe the page we are leaving.
        resetAddressEditing();
        if (!startupReady) {
            pendingStartupInput = input;
            return;
        }
        startupSessionPending = false;
        String text = input.trim();
        if (text.length() == 0) return;
        if (text.regionMatches(true, 0, "median://", 0, 9)) {
            // A command typed into the omnibox is the user speaking directly, not a page forging
            // a jump, so it goes through the same dispatch with the user-typed provenance set.
            handleNavigation(webView, text, true);
            // We did not navigate: put the omnibox back on the page that is still on screen.
            updateAddressBar();
            return;
        }
        boolean explicitHttp = OmniboxInput.isExplicitHttpUrl(text);
        if (explicitHttp) {
            try { text = NetworkSecurity.parseHttpUrl(text).toString(); }
            catch (Exception invalidUrl) { toast(getString(R.string.chrome_toast_invalid_url)); return; }
        }
        if (shouldUpgradeHttp(text)) text = "https://" + text.substring(7);
        if (explicitHttp || "about:blank".equals(text)) {
            if (explicitHttp) {
                if (shouldCleanTracking(hostOf(text))) text = UrlCleaner.cleanTracking(text);
                loadNetworkUrl(webView, text);
            } else {
                clearMainFrameNavigation(webView);
                trustedHomeViews.remove(webView);
                customHomeViews.remove(webView);
                homeDocGens.remove(webView);
                applyPageAccessPolicy(webView, text);
                currentPageUrl = text;
                currentPageHost = "";
                webView.loadUrl(text);
            }
        } else if (OmniboxInput.looksLikeWebAddress(text)) {
            String candidate;
            try { candidate = NetworkSecurity.parseHttpsUrl(OmniboxInput.withDefaultHttpsScheme(text)).toString(); }
            catch (Exception invalidUrl) { toast(getString(R.string.chrome_toast_invalid_url)); return; }
            loadNetworkUrl(webView, candidate);
        } else {
            loadSearch(text, searchEngine);
        }
    }

    private void loadSearch(String query, String engine) {
        if (query == null || query.trim().length() == 0) return;
        try {
            String q = URLEncoder.encode(query.trim(), "UTF-8");
            String url = searchEngines.template(engine).replace("%s", q);
            loadNetworkUrl(webView, url);
        } catch (Exception e) {
            toast(getString(R.string.chrome_toast_search_url_failed));
        }
    }

    private void showHome() {
        showHome(false);
    }

    /** Renders the local home page, optionally resetting stale themed history. */
    private void showHome(boolean resetHistory) {
        if (webView == null) return;
        prepareHomeDestination(webView);
        currentPageUrl = HOME_URL;
        // Advance the document generation before anything else: trust this render establishes is
        // bound to the new document only, and probes issued for the document it replaces lose their
        // authority. This must happen even when alreadyRendered skips the reload below — that branch
        // still re-asserts trust, so it needs a generation of its own to be revocable at all.
        long docGeneration = ++homeDocGeneration;
        homeDocGens.put(webView, Long.valueOf(docGeneration));
        trustedHomeViews.add(webView);
        HomePageConfig config = homePageConfig();
        if (config.customHtmlEnabled) customHomeViews.add(webView);
        else customHomeViews.remove(webView);
        List<BrowserDataStore.Bookmark> bookmarks = dataStore == null
                ? Collections.<BrowserDataStore.Bookmark>emptyList() : dataStore.bookmarks();
        List<HomePage.Shortcut> shortcuts = homeShortcuts(bookmarks);
        String renderKey = homeRenderKey(config, shortcuts);
        boolean alreadyRendered = renderKey.equals(renderedHomeKeys.get(webView)) &&
                isHomeUrl(webView.getUrl()) && trustedHomeViews.contains(webView);
        if (!alreadyRendered) {
            if (!renderKey.equals(cachedHomeKey)) {
                cachedHomeHtml = HomePage.html(searchEngine, bookmarks, nightMode, homeToken(), config,
                        searchEngines.customEngines(), shortcuts, faviconVersions(shortcuts));
                cachedHomeKey = renderKey;
            }
            renderedHomeKeys.put(webView, renderKey);

            if (resetHistory) {
                // A theme switch rebuilds the local document. WebView otherwise keeps the
                // previous themed home entry in its back stack, so an edge-back immediately
                // after the switch resurrects the old black/white document behind the new
                // native chrome. Only that explicit transition resets history; ordinary home
                // refreshes keep the user's navigation stack intact.
                try {
                    webView.stopLoading();
                    webView.clearHistory();
                } catch (RuntimeException e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "主题切换时清空前进历史失败", e);
                }
            }
            // A null history URL becomes about:blank. On back, the visible home still has
            // its search form but fails the native home-origin check, so commands are lost.
            webView.loadDataWithBaseURL(HOME_URL, cachedHomeHtml, "text/html", "UTF-8", HOME_URL);
        }
        // Optional icon downloads are best-effort and never part of the render critical path.
        if (startupReady) scheduleHomeFaviconPrefetch(webView, shortcuts, renderKey);
        currentPageHost = "";
        if (webView != null) pageHosts.put(webView, "");
        homeThemeRepairPending = false;
        updateCurrentTab(HOME_URL, getString(R.string.chrome_action_home));
        requestChromeUpdate();
    }

    /**
     * 主页快捷栏手动排序（D-10）：JSON 数组，元素为书签 URL 或 "f:<folderId>"，上限 64 项。
     * 旧安装没有这个键 → 空数组 → 完全按 createdAt 降序，与改动前一致，不需要数据迁移。
     */
    private static final String HOME_SHORTCUT_ORDER = "home_shortcut_order";
    private static final int HOME_SHORTCUT_ORDER_LIMIT = 64;

    private List<String> homeShortcutOrder() {
        ArrayList<String> result = new ArrayList<String>();
        String raw = prefs == null ? "" : prefs.getString(HOME_SHORTCUT_ORDER, "");
        if (raw == null || raw.length() == 0) return result;
        try {
            JSONArray parsed = new JSONArray(raw);
            for (int i = 0; i < parsed.length() && result.size() < HOME_SHORTCUT_ORDER_LIMIT; i++) {
                String key = String.valueOf(parsed.optString(i, "")).trim();
                // 重复项只认第一个：手写/导入的坏数据不能把同一格显示两次。
                if (key.length() > 0 && !result.contains(key)) result.add(key);
            }
        } catch (RuntimeException | org.json.JSONException malformed) {
            result.clear();
        }
        return result;
    }

    /** 一条快捷项在排序偏好里的键：书签用 URL，文件夹用 f:<id>（两者不会碰撞）。 */
    private static String homeShortcutKey(HomePage.Shortcut item) {
        if (item == null) return "";
        return item.folder ? "f:" + item.id : item.url;
    }

    /** 把当前显示顺序整体落盘（排序偏好只保存顺序，不保存内容）。 */
    private void saveHomeShortcutOrder(List<HomePage.Shortcut> ordered) {
        JSONArray keys = new JSONArray();
        if (ordered != null) for (HomePage.Shortcut item : ordered) {
            if (keys.length() >= HOME_SHORTCUT_ORDER_LIMIT) break;
            String key = homeShortcutKey(item);
            if (key.length() > 0) keys.put(key);
        }
        prefs.edit().putString(HOME_SHORTCUT_ORDER, keys.toString()).apply();
        refreshHomeAfterLibraryChange();
    }

    /** 单项移出主页时只剔除它自己，其余顺序原样保留（否则删一格就把整栏顺序重置）。 */
    private void dropHomeShortcutOrder(String key) {
        if (key == null || key.length() == 0) return;
        List<String> order = homeShortcutOrder();
        if (!order.remove(key)) return;
        JSONArray keys = new JSONArray();
        for (String item : order) keys.put(item);
        prefs.edit().putString(HOME_SHORTCUT_ORDER, keys.toString()).apply();
    }

    private List<HomePage.Shortcut> homeShortcuts(List<BrowserDataStore.Bookmark> bookmarks) {
        ArrayList<HomePage.Shortcut> result = new ArrayList<HomePage.Shortcut>();
        if (bookmarks != null) for (BrowserDataStore.Bookmark item : bookmarks) {
            String parent = bookmarkFolders == null ? BookmarkFolderStore.ROOT : bookmarkFolders.parentForUrl(item.url);
            if (parent.length() == 0)
                result.add(new HomePage.Shortcut(false, "", item.title, item.url, item.createdAt));
        }
        if (bookmarkFolders != null) for (BookmarkFolderStore.Folder folder : bookmarkFolders.homeFolders())
            result.add(new HomePage.Shortcut(true, folder.id, folder.name, "", folder.createdAt));
        final List<String> order = homeShortcutOrder();
        Collections.sort(result, new java.util.Comparator<HomePage.Shortcut>() {
            @Override public int compare(HomePage.Shortcut a, HomePage.Shortcut b) {
                // 排过序的按偏好下标优先；没列进偏好（新书签、旧安装）的按 createdAt 降序追加。
                int left = order.indexOf(homeShortcutKey(a));
                int right = order.indexOf(homeShortcutKey(b));
                if (left >= 0 || right >= 0) {
                    if (left < 0) return 1;
                    if (right < 0) return -1;
                    if (left != right) return left < right ? -1 : 1;
                }
                return a.createdAt == b.createdAt ? 0 : (a.createdAt > b.createdAt ? -1 : 1);
            }
        });
        return result;
    }

    /** Favicon downloads are deliberately lazy and bounded so opening the home page never waits. */
    private void scheduleHomeFaviconPrefetch(final WebView target, List<HomePage.Shortcut> shortcuts,
                                             final String renderKey) {
        if (target == null || shortcuts == null || favicons == null || scriptNetworkExecutor == null ||
                scriptNetworkExecutor.isShutdown() || activityDestroyed) return;
        int scheduled = 0;
        for (HomePage.Shortcut item : shortcuts) {
            if (scheduled >= 12) break;
            if (item == null || item.folder) continue;
            final String host = HomePage.faviconHostForUrl(item.url);
            if (host.length() == 0 || favicons.has(host) || !faviconFetchQueued.add(host)) continue;
            scheduled++;
            if (!executeTask(scriptNetworkExecutor, new Runnable() {
                @Override public void run() {
                    boolean stored = false;
                    try { stored = favicons.fetchAndStore(host); }
                    finally { faviconFetchQueued.remove(host); }
                    if (!stored || activityDestroyed) return;
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed || target != webView || !isHomeUrl(target.getUrl()) ||
                                    !trustedHomeViews.contains(target) ||
                                    !renderKey.equals(renderedHomeKeys.get(target))) return;
                            refreshHomeFavicon(target, host);
                        }
                    });
                }
            })) faviconFetchQueued.remove(host);
        }
    }

    /** 主机 → 图标文件版本。只做本机文件 stat（每屏最多 12 项），不触发任何网络。 */
    private Map<String, Long> faviconVersions(List<HomePage.Shortcut> shortcuts) {
        Map<String, Long> versions = new HashMap<String, Long>();
        if (favicons == null || shortcuts == null) return versions;
        for (HomePage.Shortcut item : shortcuts) {
            if (item == null || item.folder) continue;
            String host = HomePage.faviconHostForUrl(item.url);
            if (host.length() == 0 || versions.containsKey(host)) continue;
            long version = favicons.version(host);
            if (version > 0L) versions.put(host, Long.valueOf(version));
        }
        return versions;
    }

    private void refreshHomeFavicon(WebView target, String host) {
        if (target == null || host == null || host.length() == 0) return;
        // 版本位必须变：同一个 /favicon?host=X&v=<旧值> 已被 Blink 记住「失败」或旧图时不会再取。
        long storedVersion = favicons == null ? 0L : favicons.version(host);
        final String version = HomePage.faviconVersionSuffix(
                storedVersion > 0L ? storedVersion : SystemClock.uptimeMillis());
        String script = "(function(h){var a=document.querySelectorAll('img[data-favicon-host]'),i,x,f;" +
                "for(i=0;i<a.length;i++){x=a[i];if(x.getAttribute('data-favicon-host')===h){" +
                "x.hidden=false;x.src='/favicon?host='+encodeURIComponent(h)+'" + version + "';" +
                "f=x.nextElementSibling;if(f)f.hidden=true;}}})(" + JSONObject.quote(host) + ");";
        try { target.evaluateJavascript(script, null); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "刷新主页图标失败", e);
        }
    }

    private String homeRenderKey(HomePageConfig value, List<HomePage.Shortcut> shortcuts) {
        StringBuilder key = new StringBuilder(512);
        key.append(searchEngine).append('|').append(searchEngines.signature()).append('|').append(nightMode).append('|')
                .append(value.title).append('|').append(value.subtitle).append('|')
                .append(value.logoStyle).append('|').append(value.logoCode).append('|')
                .append(value.logoMode).append('|').append(value.logoLetterSpacing).append('|')
                .append(value.logoGradientAngle).append('|').append(value.logoFontSize).append('|')
                .append(value.logoFontWeight).append('|').append(value.logoImageWidth).append('|')
                .append(value.logoImageHeight).append('|').append(value.logoImageRadius).append('|')
                .append(value.accent).append('|').append(value.wallpaperDim).append('|')
                .append(value.wallpaperBlur).append('|').append(value.wallpaperFit).append('|')
                .append(value.searchStyle).append('|').append(value.layout).append('|')
                .append(value.tileShape).append('|').append(value.shortcutColumns).append('|')
                .append(value.showSearch).append('|').append(value.showEngines).append('|')
                .append(value.showShortcuts).append('|').append(value.showCornerBrand).append('|')
                .append(value.showClock).append('|').append(value.customHtmlEnabled).append('|')
                .append(value.hasWallpaper).append('|').append(value.hasLogo).append('|')
                .append(value.customHtmlVersion).append('|').append(value.wallpaperVersion).append('|')
                .append(value.logoVersion).append('|').append(value.customCss.length()).append(':')
                .append(value.customCss.hashCode());
        int count = Math.min(12, shortcuts == null ? 0 : shortcuts.size());
        for (int i = 0; i < count; i++) {
            HomePage.Shortcut item = shortcuts.get(i);
            key.append('|').append(item.folder).append(':').append(item.id).append('\u001f')
                    .append(item.title).append('\u001f').append(item.url);
        }
        // 上面的循环只盖住前 12 项，单靠身份串无法反映「顺序」：把偏好串也计入，否则重排、
        // 或移动第 12 项之后的快捷项都不会触发重绘（D-10 最容易漏的一处）。
        key.append("|order:");
        for (String entry : homeShortcutOrder()) key.append(entry).append('\u001f');
        return key.toString();
    }

    private boolean isHomeRenderCurrent(WebView view) {
        if (view == null) return false;
        String rendered = renderedHomeKeys.get(view);
        if (rendered == null) return false;
        List<BrowserDataStore.Bookmark> bookmarks = dataStore == null
                ? Collections.<BrowserDataStore.Bookmark>emptyList() : dataStore.bookmarks();
        return rendered.equals(homeRenderKey(homePageConfig(), homeShortcuts(bookmarks)));
    }

    private void scheduleRestoredHomeRepair(final WebView target) {
        if (target == null || target != webView || activityDestroyed) return;
        Runnable repair = new Runnable() {
            @Override public void run() {
                if (activityDestroyed || webView != target || !isHomeUrl(target.getUrl())) return;
                verifyTrustedHome(target);
                if (!homeThemeRepairPending && isHomeRenderCurrent(target)) return;
                showHome(true);
            }
        };
        target.postDelayed(repair, 180L);
        target.postDelayed(repair, 520L);
    }

    private HomePageConfig homePageConfig() {
        String customHtml = prefs.getString("home_custom_html", "");
        boolean customHtmlEnabled = prefs.getBoolean("home_custom_html_enabled", false) &&
                CustomHomeHtml.valid(customHtml);
        boolean hasLogo = homeImages != null && homeImages.has(HomeImageStore.Kind.LOGO);
        String logoMode = prefs.getString("home_logo_mode", "");
        if (!"text".equals(logoMode) && !"image".equals(logoMode) && !"none".equals(logoMode))
            logoMode = hasLogo ? "image" : "text";
        return HomePageConfig.createPersonalized(
                prefs.getString("home_title", HomePageConfig.DEFAULT_TITLE),
                prefs.getString("home_subtitle", ""),
                prefs.getString("home_logo_style", "median"),
                prefs.getString("home_logo_code", ""),
                prefs.getInt("home_logo_letter_spacing", 0),
                prefs.getInt("home_logo_gradient_angle", 90),
                prefs.getString("home_accent", "blue"),
                prefs.getInt("home_wallpaper_dim", 28),
                prefs.getInt("home_wallpaper_blur", 0),
                prefs.getString("home_wallpaper_fit", "cover"),
                prefs.getString("home_search_style", "solid"),
                prefs.getString("home_layout", "center"),
                prefs.getString("home_tile_shape", "rounded"),
                prefs.getInt("home_shortcut_columns", 4),
                prefs.getBoolean("home_show_search", true),
                prefs.getBoolean("home_show_engines", true),
                prefs.getBoolean("home_show_shortcuts", true),
                prefs.getBoolean("home_show_corner", false),
                prefs.getBoolean("home_show_clock", false),
                customHtmlEnabled,
                homeImages != null && homeImages.has(HomeImageStore.Kind.WALLPAPER),
                hasLogo,
                prefs.getLong("home_custom_html_version", 0L),
                homeImages == null ? 0L : homeImages.version(HomeImageStore.Kind.WALLPAPER),
                homeImages == null ? 0L : homeImages.version(HomeImageStore.Kind.LOGO),
                logoMode,
                prefs.getInt("home_logo_font_size", 47),
                prefs.getInt("home_logo_font_weight", 720),
                prefs.getInt("home_logo_image_width", 132),
                prefs.getInt("home_logo_image_height", 96),
                prefs.getInt("home_logo_image_radius", 0),
                prefs.getString("home_custom_css", ""));
    }

    private void verifyTrustedHome(final WebView view) {
        if (view == null || activityDestroyed || tabForView(view) == null) return;
        // The probe answers for the document that is current now. A later showHome() renders a new
        // document and bumps the generation; the callback must then keep its hands off that newer
        // document's trust (r9: the restored document's failing probe revoked the trust of the home
        // page that had just replaced it, so /home-* assets and median:// commands fell through).
        final long probeGen = homeDocGens.getOrDefault(view, 0L);
        String probe = "(function(){var m=document.querySelector('meta[name=median-home-token]');return !!m&&m.content===" +
                JSONObject.quote(homeToken()) + ";})();";
        view.evaluateJavascript(probe, new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                try {
                    // The renderer may finish the probe after this tab was switched, frozen,
                    // or closed. Ignore that result instead of resurrecting a stale trusted view.
                    if (activityDestroyed || tabForView(view) == null) {
                        trustedHomeViews.remove(view);
                        customHomeViews.remove(view);
                        return;
                    }
                    long currentGen = homeDocGens.getOrDefault(view, 0L);
                    if (!"true".equals(value)) {
                        if (!HomeTrustPolicy.canRevoke(probeGen, currentGen)) {
                            logStaleHomeProbe(probeGen, currentGen);
                            return;
                        }
                        trustedHomeViews.remove(view);
                        customHomeViews.remove(view);
                        return;
                    }
                    if (!HomeTrustPolicy.canGrant(probeGen, currentGen)) {
                        logStaleHomeProbe(probeGen, currentGen);
                        return;
                    }
                    if (!isHomeUrl(view.getUrl())) {
                        trustedHomeViews.remove(view);
                        customHomeViews.remove(view);
                        return;
                    }
                    trustedHomeViews.add(view);
                    if (homePageConfig().customHtmlEnabled) customHomeViews.add(view);
                    else customHomeViews.remove(view);
                } catch (RuntimeException ignored) {
                    trustedHomeViews.remove(view);
                    customHomeViews.remove(view);
                }
            }
        });
    }

    /** Renderer-thread safe: touches no view state, only a debug line about a dropped probe. */
    private void logStaleHomeProbe(long probeGen, long currentGen) {
        if (BuildConfig.DEBUG) {
            // ASCII on purpose: E-19 only allowlists user-visible/诊断文案 patterns in
            // tools/cjk_allowlist.txt, and this line is logcat-only.
            Log.d(TAG, "dropped stale home probe probeGen=" + probeGen + " currentGen=" + currentGen);
        }
    }

    private void schedulePageEnhancements(final String url, final long sequence) {
        if (!isNetworkPage(url)) return;
        final WebView target = webView;
        final boolean ensureScripts = scriptStore != null && scriptStore.hasEnabledScripts();
        final String bridgeToken = target == null || scriptBridgeTokens.get(target) == null ? "" :
                scriptBridgeTokens.get(target);
        // Cosmetic CSS has its own document-scoped path; this worker only prepares userscripts.
        if (!ensureScripts) return;
        navigationExecutor.execute(new Runnable() {
            @Override public void run() {
                if (sequence != navigationSequence) return;
                try { Process.setThreadPriority(scriptThreadPriority()); } catch (RuntimeException ignored) {}
                StringBuilder start = new StringBuilder(4096);
                // A number of OEM providers advertise document-start support and accept a
                // registration, but occasionally fail to execute it. Every registered payload
                // sets a per-script page marker; this post-commit payload only runs missing
                // scripts, so working providers stay fast while broken providers recover.
                String startScripts = ensureScripts ? scriptStore.buildInjection(url, true, bridgeToken) : "";
                if (startScripts.length() > 0) start.append(startScripts);
                if (sequence != navigationSequence) return;
                final PreparedInjection prepared = new PreparedInjection(sequence, url, start.toString(),
                        ensureScripts ? scriptStore.buildInjection(url, false, bridgeToken) : "");
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (sequence != navigationSequence || webView == null) return;
                        preparedInjection = prepared;
                        if (pageCommitted) injectPreparedStart(sequence);
                        if (pageFinished) injectPreparedEnd(sequence);
                    }
                });
            }
        });
    }

    private long advanceNavigationSequence() {
        long next = ++navigationSequence;
        if (navigationExecutor != null) navigationExecutor.getQueue().clear();
        return next;
    }

    private void injectPreparedStart(long sequence) {
        PreparedInjection prepared = preparedInjection;
        if (prepared == null || prepared.sequence != sequence || injectedStartSequence == sequence) return;
        injectedStartSequence = sequence;
        if (prepared.startScript.length() > 0) executeUserScriptPayload(prepared.startScript);
    }

    private void injectPreparedEnd(final long sequence) {
        final PreparedInjection prepared = preparedInjection;
        if (prepared == null || prepared.sequence != sequence || injectedEndSequence == sequence) return;
        injectedEndSequence = sequence;
        Runnable inject = new Runnable() {
            @Override public void run() {
                if (sequence == navigationSequence && prepared.endScript.length() > 0 && webView != null) {
                    executeUserScriptPayload(prepared.endScript);
                }
                if (sequence == navigationSequence) preparedInjection = null;
            }
        };
        if (MODE_POWER_SAVE.equals(performanceMode)) uiHandler.postDelayed(inject, 160L); else inject.run();
    }

    private void executeUserScriptPayload(String payload) {
        final WebView active = webView;
        if (active == null || payload == null || payload.length() == 0) return;
        try {
            active.evaluateJavascript(payload, null);
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "注入用户脚本失败", e);
        }
    }

    private boolean isAdBlockActive(String url) {
        return isAdBlockActiveForHost(hostOf(url));
    }

    private boolean isAdBlockActiveForHost(String host) {
        if (!adBlockEnabled) return false;
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null ? null : siteSettingsStore.forHost(host);
        if (site != null && site.compatibilityMode()) return false;
        return matchingSiteException(host) == null;
    }

    private String matchingSiteException(String host) {
        Set<String> exceptions = siteExceptions;
        if (host == null || host.length() == 0) return null;
        String candidate = host.toLowerCase(Locale.US);
        while (candidate.length() > 0) {
            if (exceptions.contains(candidate)) return candidate;
            int dot = candidate.indexOf('.');
            if (dot < 0) break;
            candidate = candidate.substring(dot + 1);
        }
        return null;
    }

    private void startAdPicker() {
        if (webView == null || !isNetworkPage(currentPageUrl) || currentHost().length() == 0) {
            toast(getString(R.string.chrome_toast_ad_pick_need_page));
            return;
        }
        if (!validAdPickerHost(currentHost())) {
            toast(getString(R.string.chrome_toast_ad_rule_local_only));
            return;
        }
        if (!isAdBlockActiveForHost(currentHost())) {
            toast(getString(R.string.chrome_toast_ad_block_site_off));
            return;
        }
        dismissOverlayForNavigation();
        final WebView source = webView;
        final AdPickerSession session = new AdPickerSession(source.getUrl());
        adPickerSessions.put(source, session);
        adPickerViews.add(source);
        try {
            source.evaluateJavascript(AdPickerScript.build(adPickToken()), new ValueCallback<String>() {
                @Override public void onReceiveValue(String result) {
                    if (adPickerSessions.get(source) != session) return;
                    if (!"true".equals(result)) {
                        finishAdPickerSession(source, session);
                        if (!"false".equals(result)) toast(getString(R.string.chrome_toast_ad_pick_unavailable));
                    }
                }
            });
            source.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        } catch (RuntimeException error) {
            finishAdPickerSession(source, session);
            toast(getString(R.string.chrome_toast_ad_pick_unavailable));
        }
    }

    private boolean isAdPickerSessionCurrent(WebView source, AdPickerSession session) {
        return !activityDestroyed && source != null && source == webView && session != null &&
                adPickerSessions.get(source) == session &&
                session.documentUrl.equals(navigationDocumentUrl(source.getUrl()));
    }

    private void finishAdPickerSession(WebView source, AdPickerSession session) {
        if (source == null || session == null || !adPickerSessions.remove(source, session)) return;
        adPickerViews.remove(source);
        try { source.evaluateJavascript("if(window.__medianAdPicker)window.__medianAdPicker.cancel();delete window.__medianAdSelection;", null); }
        catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "取消广告选择器失败", e);
        }
    }

    private boolean handleAdPickerPrompt(final WebView source, String message, String value,
                                         JsPromptResult result) {
        if (!adPickToken().equals(message)) return false;
        final AdPickerSession session = source == null ? null : adPickerSessions.get(source);
        boolean accepted = result != null && isAdPickerSessionCurrent(source, session) &&
                adPickerViews.remove(source) && isNetworkPage(source.getUrl());
        if (result != null) result.confirm("");
        if (!accepted) { finishAdPickerSession(source, session); return true; }
        try {
            JSONObject picked = new JSONObject(value == null ? "{}" : value);
            if (picked.optBoolean("cancel", false)) { finishAdPickerSession(source, session); return true; }
            final String selector = picked.optString("selector", "").trim();
            final String label = picked.optString("text", "").trim();
            final String host = hostOf(source.getUrl());
            if (!validAdPickerHost(host)) {
                toast(getString(R.string.menu_ad_picker_toast_no_stable_rule));
                finishAdPickerSession(source, session);
                return true;
            }
            if (picked.optBoolean("manual", false)) {
                showManualAdPickerDialog(source, host, session);
                return true;
            }
            if (selector.length() == 0 || selector.length() > 512 ||
                    selector.indexOf('\n') >= 0 || selector.indexOf('\r') >= 0) {
                toast(getString(R.string.menu_ad_picker_toast_no_stable_rule));
                finishAdPickerSession(source, session);
                return true;
            }
            validateAdPickerSelector(source, host, selector, label, true, session);
        } catch (Exception error) {
            finishAdPickerSession(source, session);
            toast(getString(R.string.menu_ad_picker_toast_read_failed));
        }
        return true;
    }

    private void showManualAdPickerDialog(final WebView source, final String host, final AdPickerSession session) {
        if (!isAdPickerSessionCurrent(source, session)) { finishAdPickerSession(source, session); return; }
        final boolean[] advancing = { false };
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(15f);
        input.setHint(getString(R.string.menu_ad_picker_hint));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        input.setTextColor(nightMode ? DARK_TEXT : TEXT);
        input.setHintTextColor(nightMode ? DARK_MUTED : MUTED);
        input.setBackground(roundRect(nightMode ? DARK_SURFACE : SURFACE, 10));
        final AlertDialog dialog = new AlertDialog.Builder(this,
                nightMode ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)
                .setTitle(getString(R.string.menu_ad_picker_title))
                .setMessage(getString(R.string.menu_ad_picker_message))
                .setView(input)
                .setPositiveButton(getString(R.string.menu_ad_picker_check), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        String selector = input.getText().toString().trim();
                        if (selector.length() == 0 || selector.length() > 512 ||
                                selector.indexOf('\n') >= 0 || selector.indexOf('\r') >= 0) {
                            input.setError(getString(R.string.menu_ad_picker_error_selector_length));
                            return;
                        }
                        advancing[0] = true;
                        dialog.dismiss();
                        validateAdPickerSelector(source, host, selector,
                                getString(R.string.menu_ad_picker_value_manual), false, session);
                    }
                });
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                if (!advancing[0]) finishAdPickerSession(source, session);
            }
        });
        dialog.show();
    }

    private void validateAdPickerSelector(final WebView source, final String host,
                                          final String selector, final String label,
                                          final boolean requirePickedIdentity, final AdPickerSession session) {
        if (!isAdPickerSessionCurrent(source, session)) { finishAdPickerSession(source, session); return; }
        try {
            source.evaluateJavascript(AdPickerScript.validate(selector, requirePickedIdentity), new ValueCallback<String>() {
                @Override public void onReceiveValue(String rawCount) {
                    if (!isAdPickerSessionCurrent(source, session)) { finishAdPickerSession(source, session); return; }
                    int count = parseJavascriptInt(rawCount);
                    if (count < 1) {
                        finishAdPickerSession(source, session);
                        toast(count < 0
                                ? getString(R.string.menu_ad_picker_error_selector_invalid)
                                : getString(requirePickedIdentity
                                        ? R.string.menu_ad_picker_toast_page_changed
                                        : R.string.menu_ad_picker_error_no_match));
                        return;
                    }
                    // A broad manual selector is useful, but cap it so an accidental `div` or
                    // `*` cannot turn one tap into a page-wide blank screen.
                    if (count > 200) {
                        finishAdPickerSession(source, session);
                        toast(getString(R.string.menu_ad_picker_error_match_count, count));
                        return;
                    }
                    confirmAdPickerRule(source, host, selector, label, count, requirePickedIdentity, session);
                }
            });
        } catch (RuntimeException error) {
            finishAdPickerSession(source, session);
            toast(getString(R.string.menu_ad_picker_toast_cannot_check));
        }
    }

    private static int parseJavascriptInt(String raw) {
        if (raw == null) return -1;
        try { return Integer.parseInt(raw.trim()); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private boolean validAdPickerHost(String host) {
        if (host == null || host.length() == 0 || host.length() > 253 ||
                "median.invalid".equalsIgnoreCase(host)) return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_' || c == ':')) return false;
        }
        return true;
    }

    private void confirmAdPickerRule(final WebView source, final String host, final String selector,
                                     String label, int matchCount, final boolean requirePickedIdentity,
                                     final AdPickerSession session) {
        String preview = label.length() == 0
                ? getString(R.string.menu_ad_picker_selected_element) : label;
        preview = UiText.ellipsize(preview, 80);
        final boolean[] saving = { false };
        AlertDialog confirmation = new AlertDialog.Builder(this,
                nightMode ? R.style.MedianAlertDialogDark : R.style.MedianAlertDialogLight)
                .setTitle(getString(R.string.menu_ad_picker_confirm_title))
                .setMessage(preview + getString(R.string.menu_ad_picker_confirm_rule_prefix) + host
                        + "##" + selector
                        + getString(R.string.menu_ad_picker_confirm_match, matchCount))
                .setPositiveButton(getString(R.string.menu_ad_picker_action_mark),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (!isAdPickerSessionCurrent(source, session)) {
                            toast(getString(R.string.menu_ad_picker_toast_page_changed_again));
                            finishAdPickerSession(source, session);
                            return;
                        }
                        saving[0] = true;
                        try {
                            source.evaluateJavascript(AdPickerScript.hide(selector, requirePickedIdentity), new ValueCallback<String>() {
                                @Override public void onReceiveValue(String rawCount) {
                                    boolean current = isAdPickerSessionCurrent(source, session);
                                    finishAdPickerSession(source, session);
                                    if (!current) return;
                                    int hidden = parseJavascriptInt(rawCount);
                                    if (hidden < 1 || hidden > 200) {
                                        toast(getString(R.string.menu_ad_picker_toast_element_changed));
                                        return;
                                    }
                                    if (!appendCustomFilterRule(host + "##" + selector)) {
                                        toast(getString(R.string.menu_ad_picker_toast_not_saved));
                                        return;
                                    }
                                    rebuildAdBlockRulesAsync(false);
                                    toast(getString(R.string.menu_ad_picker_toast_hidden, hidden));
                                }
                            });
                        } catch (RuntimeException error) {
                            finishAdPickerSession(source, session);
                            toast(getString(R.string.menu_ad_picker_toast_hide_failed));
                        }
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), null)
                .create();
        confirmation.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                if (!saving[0]) finishAdPickerSession(source, session);
            }
        });
        confirmation.show();
    }

    private boolean appendCustomFilterRule(String rule) {
        String raw = prefs.getString("custom_filter_rules", "");
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (rule.equals(line.trim())) {
                return true;
            }
        }
        String next = raw.trim().length() == 0 ? rule : raw.replaceFirst("\\s+$", "") + "\n" + rule;
        if (next.getBytes(StandardCharsets.UTF_8).length > 256 * 1024) {
            toast(getString(R.string.menu_filter_toast_rules_limit));
            return false;
        }
        prefs.edit().putString("custom_filter_rules", next).apply();
        return true;
    }

    private void showProtectionPanel() {
        showProtectionPanel(null);
    }

    private void showProtectionPanel(final Runnable backAction) {
        if (!requireStartupReady()) return;
        final String host = currentHost();
        final String matchedException = matchingSiteException(host);
        final boolean sitePaused = host.length() > 0 && matchedException != null;
        final boolean blockingActive = adBlockEnabled;
        int pageBlocked = Math.max(0, adBlock.getBlockedCount() - blockedAtPageStart);
        String subtitle = host.length() == 0 ? getString(R.string.chrome_subtitle_on_home)
                : host + (blockingActive ? getString(R.string.chrome_value_blocked_count, pageBlocked) : getString(R.string.chrome_value_blocker_off));
        String[] items = new String[] {
                getString(R.string.chrome_row_global_block) + (adBlockEnabled ? getString(R.string.settings_value_on) : getString(R.string.settings_value_off)),
                host.length() == 0 ? unavailableNeedPage() : (!blockingActive ? getString(R.string.chrome_row_site_block_global_off) : (sitePaused ? getString(R.string.chrome_row_site_block_resume) : getString(R.string.chrome_row_site_block_pause))),
                host.length() == 0 ? getString(R.string.menu_item_mark_ad) + "\n" + unavailableNeedPage()
                        : getString(R.string.chrome_row_mark_ad_detail),
                getString(R.string.chrome_row_filters, services.filters().enabledCount()) + (blockingActive ? "" : getString(R.string.chrome_value_filters_inactive)),
                getString(R.string.chrome_row_scripts, enabledScriptCount()),
                getString(R.string.chrome_row_scripts_for_site),
                getString(R.string.chrome_row_custom_rules)
        };
        int[] icons = new int[] { BrowserIconView.SHIELD, BrowserIconView.SHIELD,
                BrowserIconView.CLEAN, BrowserIconView.STORAGE, BrowserIconView.SCRIPT,
                BrowserIconView.SEARCH, BrowserIconView.STORAGE };
        int[] kinds = new int[] {
                adBlockEnabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                host.length() == 0 || !blockingActive ? SHEET_ROW_ACTION :
                        (sitePaused ? SHEET_ROW_TOGGLE_OFF : SHEET_ROW_TOGGLE_ON),
                SHEET_ROW_ACTION, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                SHEET_ROW_ACTION, SHEET_ROW_NAVIGATE
        };
        showActionSheet(getString(R.string.chrome_title_protection), subtitle, items, icons, kinds, null, backAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) {
                    adBlockEnabled = !adBlockEnabled;
                    prefs.edit().putBoolean("adblock", adBlockEnabled).apply();
                    adBlockActiveByView.clear();
                    dismissOverlayForNavigation();
                    if (webView != null && isNetworkPage(currentPageUrl)) reloadWebView(webView);
                    showProtectionPanel(backAction);
                } else if (which == 1 && host.length() > 0 && blockingActive) {
                    HashSet<String> updated = new HashSet<String>(siteExceptions);
                    if (matchedException != null) updated.remove(matchedException); else updated.add(host);
                    siteExceptions = updated;
                    prefs.edit().putStringSet("site_exceptions", new HashSet<String>(updated)).apply();
                    adBlockActiveByView.clear();
                    dismissOverlayForNavigation();
                    if (webView != null && isNetworkPage(currentPageUrl)) reloadWebView(webView);
                    showProtectionPanel(backAction);
                } else if (which == 1) {
                    toast(host.length() == 0 ? getString(R.string.chrome_toast_site_exception_needs_page) : getString(R.string.chrome_toast_blocker_needs_enable));
                    showProtectionPanel(backAction);
                } else if (which == 2) {
                    if (host.length() == 0) {
                        toast(getString(R.string.chrome_toast_mark_ad_needs_page));
                        showProtectionPanel(backAction);
                    } else startAdPicker();
                } else if (which == 3) {
                    showFilterCenter(new Runnable() {
                        @Override public void run() { showProtectionPanel(backAction); }
                    });
                } else if (which == 4) {
                    showScriptCenter(new Runnable() {
                        @Override public void run() { showProtectionPanel(backAction); }
                    });
                } else if (which == 5) {
                    String target = host.length() == 0 ? "https://greasyfork.org/zh-CN/scripts" : "https://greasyfork.org/zh-CN/scripts/by-site/" + host;
                    loadNetworkUrl(webView, target);
                } else if (which == 6) {
                    showCustomFilterRules(new Runnable() {
                        @Override public void run() { showProtectionPanel(backAction); }
                    });
                }
            }
        });
    }

    private void rebuildAdBlockRulesAsync(final boolean notifyUser) {
        if (!activityDestroyed) adBlockRuleLoader.request(!startupReady, notifyUser);
    }

    /** Rule loader dispatches only current-generation results on the UI thread. */
    private void onAdBlockRulesLoaded(final boolean notifyUser) {
        if (!startupCustomRulesReady) {
            startupCustomRulesReady = true;
            startupReadiness.set(StartupReadiness.FILTERS, true);
            maybeStartFastStartup();
            maybeCompleteStartup();
        }
        refreshCosmeticFilters();
        if (notifyUser) {
            AdBlockEngine.Stats stats = adBlock.getStats();
            toast(getString(R.string.menu_filter_toast_compiled, stats.networkRules, stats.cosmeticRules));
            if (webView != null) reloadWebView(webView);
        }
    }

    private void onAdBlockRulesLoadFailed() {
        // Keep the last published rules and release the startup gate on an explicit failure.
        startupCustomRulesReady = true;
        startupReadiness.set(StartupReadiness.FILTERS, true);
        toast(getString(R.string.menu_filter_toast_load_failed));
        maybeStartFastStartup();
        maybeCompleteStartup();
    }

    private void updateFilterSubscriptions(final boolean automatic) {
        if (filterUpdateInProgress) {
            if (!automatic) toast(getString(R.string.menu_filter_toast_already_updating));
            return;
        }
        filterUpdateInProgress = true;
        if (!automatic) toast(getString(R.string.menu_filter_toast_updating));
        services.filters().updateEnabled(automatic, new FilterSubscriptionStore.Callback() {
            @Override public void onComplete(int updated, int unchanged, int failed, String message) {
                filterUpdateInProgress = false;
                if (updated > 0) rebuildAdBlockRulesAsync(false);
                if (!automatic) {
                    String result = getString(R.string.menu_filter_toast_result, updated, unchanged);
                    if (failed > 0) result += getString(R.string.menu_filter_toast_result_failed, failed)
                            + (message.length() == 0 ? ""
                            : getString(R.string.menu_filter_toast_result_detail, message));
                    if (updated > 0) result += getString(R.string.menu_filter_toast_result_rules);
                    toast(result);
                }
            }
        });
    }

    private void showFilterCenter() {
        showFilterCenter(filterCenterBackAction);
    }

    private void showFilterCenter(final Runnable backAction) {
        filterCenterBackAction = backAction;
        final List<FilterSubscriptionStore.Subscription> subscriptions = services.filters().getAll();
        final AdBlockEngine.Stats stats = adBlock.getStats();
        String[] items = new String[subscriptions.size() + 4];
        int[] icons = new int[items.length];
        items[0] = filterUpdateInProgress
                ? getString(R.string.settings_filter_status_updating)
                : getString(R.string.menu_filter_action_update_all);
        items[1] = getString(R.string.menu_filter_action_add);
        items[2] = getString(R.string.menu_filter_action_edit_rules);
        for (int i = 0; i < subscriptions.size(); i++) {
            FilterSubscriptionStore.Subscription item = subscriptions.get(i);
            String state = getString(item.enabled ? R.string.settings_home_value_enabled
                    : R.string.settings_home_value_disabled);
            String count = item.ruleCount > 0
                    ? getString(R.string.menu_filter_row_rules, item.ruleCount)
                    : getString(R.string.menu_filter_row_not_downloaded);
            items[i + 3] = getString(R.string.menu_filter_row, item.name, state, count,
                    item.error.length() == 0 ? "" : getString(R.string.menu_filter_row_suffix_failed));
        }
        items[items.length - 1] = getString(R.string.menu_filter_diagnostics_row,
                stats.networkRules, stats.cosmeticRules);
        for (int i = 0; i < icons.length; i++) icons[i] = i == 1 ? BrowserIconView.PLUS : (i == items.length - 1 ? BrowserIconView.INFO : BrowserIconView.SHIELD);
        showActionSheet(getString(R.string.menu_filter_center_title), getString(R.string.menu_filter_center_subtitle),
                items, icons, null, null, backAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) {
                    updateFilterSubscriptions(false);
                    showFilterCenter();
                }
                else if (which == 1) showAddFilterSubscription();
                else if (which == 2) showCustomFilterRules();
                else if (which == subscriptions.size() + 3) showFilterDiagnostics();
                else {
                    int index = which - 3;
                    if (index >= 0 && index < subscriptions.size()) showFilterSubscriptionActions(subscriptions.get(index));
                }
            }
        });
    }

    private void showFilterSubscriptionActions(final FilterSubscriptionStore.Subscription item) {
        boolean custom = item.id.startsWith("custom-");
        String[] actions = custom
                ? new String[] { item.enabled ? getString(R.string.menu_filter_subscription_disable) : getString(R.string.menu_filter_subscription_enable), getString(R.string.menu_filter_subscription_update_all), getString(R.string.menu_filter_subscription_delete) }
                : new String[] { item.enabled ? getString(R.string.menu_filter_subscription_disable) : getString(R.string.menu_filter_subscription_enable), getString(R.string.menu_filter_subscription_update_all) };
        int[] icons = custom
                ? new int[] { BrowserIconView.SHIELD, BrowserIconView.RELOAD, BrowserIconView.CLOSE }
                : new int[] { BrowserIconView.SHIELD, BrowserIconView.RELOAD };
        int[] kinds = custom
                ? new int[] { item.enabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                        SHEET_ROW_ACTION, SHEET_ROW_ACTION }
                : new int[] { item.enabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                        SHEET_ROW_ACTION };
        String subtitle = item.error.length() == 0 ? item.url
                : getString(R.string.menu_filter_subtitle_error, item.url, item.error);
        showActionSheet(item.name, subtitle, actions, icons, kinds, null,
                new Runnable() { @Override public void run() { showFilterCenter(); } }, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) {
                    dismissOverlayForNavigation();
                    services.filters().setEnabled(item.id, !item.enabled);
                    rebuildAdBlockRulesAsync(true);
                    showFilterCenter();
                } else if (which == 1) {
                    updateFilterSubscriptions(false);
                    showFilterCenter();
                } else {
                    confirmDeleteFilterSubscription(item);
                }
            }
        });
    }

    private void confirmDeleteFilterSubscription(final FilterSubscriptionStore.Subscription item) {
        final SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showFilterSubscriptionActions(item); }
        });
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_filter_delete_title))
                .setMessage(item.name + "\n" + item.url)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        services.filters().remove(item.id);
                        rebuildAdBlockRulesAsync(true);
                        showFilterCenter();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void showAddFilterSubscription() {
        final EditText name = new EditText(this);
        name.setHint(getString(R.string.menu_filter_name_hint));
        name.setSingleLine(true);
        final EditText url = new EditText(this);
        url.setHint("https://example.com/filter.txt");
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), 0, dp(18), 0);
        content.addView(name);
        content.addView(url);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.menu_filter_add_title))
                .setMessage(getString(R.string.menu_filter_add_message))
                .setView(content).setPositiveButton(getString(R.string.menu_filter_add_action), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), null).create();
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface ignored) { showFilterCenter(); }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) { dialog.dismiss(); showFilterCenter(); }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        try {
                            services.filters().add(name.getText().toString(), url.getText().toString().trim());
                            dialog.dismiss();
                            showFilterCenter();
                            updateFilterSubscriptions(false);
                        } catch (Exception e) { url.setError(safeMessage(e)); }
                    }
                });
            }
        });
        dialog.show();
    }

    private void showFilterDiagnostics() {
        AdBlockEngine.Stats stats = adBlock.getStats();
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showFilterCenter(); }
        });
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_filter_diagnostics_title))
                .setMessage(getString(R.string.menu_filter_diag_message, stats.networkRules,
                        stats.cosmeticRules, stats.sourceLines,
                        getString(stats.capacityLimited
                                ? R.string.menu_filter_diag_capacity_limited
                                : R.string.menu_filter_diag_capacity_ok),
                        stats.inspectedRequests, stats.blockedRequests, stats.allowedRequests))
                .setPositiveButton(getString(R.string.chrome_action_confirm), back).setOnCancelListener(back).show();
    }

    private void showCustomFilterRules() {
        showCustomFilterRules(new Runnable() {
            @Override public void run() { showFilterCenter(); }
        });
    }

    private void showCustomFilterRules(final Runnable returnAction) {
        final EditText input = new EditText(this);
        input.setText(prefs.getString("custom_filter_rules", ""));
        input.setHint(getString(R.string.menu_filter_rules_hint));
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(8);
        input.setMaxLines(14);
        input.setHorizontallyScrolling(false);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.chrome_row_custom_rules))
                .setMessage(getString(R.string.menu_filter_rules_message))
                .setView(input).setPositiveButton(getString(R.string.chrome_action_save), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), null).create();
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface ignored) { continueSettingsPanel(returnAction); }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) { dialog.dismiss(); continueSettingsPanel(returnAction); }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        String raw = input.getText().toString();
                        if (raw.getBytes(StandardCharsets.UTF_8).length > 256 * 1024) {
                            input.setError(getString(R.string.menu_filter_error_rules_too_large));
                            return;
                        }
                        prefs.edit().putString("custom_filter_rules", raw).apply();
                        dialog.dismiss();
                        rebuildAdBlockRulesAsync(true);
                        continueSettingsPanel(returnAction);
                    }
                });
            }
        });
        dialog.show();
    }

    /** A compact icon dashboard for the browser menu and settings root. */
    private void showDashboardSheet(String title, String subtitle, String[] items, int[] icons,
                                   int[] rowKinds, int columns, int[] sectionStarts,
                                   String[] sectionTitles, final Runnable backAction,
                                   final Runnable footerAction, String footerText, int footerIcon,
                                   final SheetHandler handler, String searchHint) {
        dismissOverlayForNavigation();
        // Landscape turns the sheet's spare width into columns instead of a taller scroll area (C-08).
        if (isLandscape()) columns = 4;
        final int sheetSurface = nightMode ? DARK_SHEET : WHITE;
        final int sheetText = nightMode ? DARK_TEXT : TEXT;
        final int sheetMuted = nightMode ? DARK_MUTED : MUTED;
        final int tileSurface = nightMode ? DARK_CARD : SURFACE;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Theme.SCRIM_SHEET);
        overlay.setClickable(true);
        overlay.setContentDescription(getString(R.string.chrome_a11y_close_panel));
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setTag(SHEET_TAG_SURFACE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(roundRect(sheetSurface, 20));
        panel.setPadding(dp(10), dp(7), dp(10), dp(10));
        // The panel only swallows taps that miss a row. As a clickable ViewGroup it was a
        // nameless focus stop; an unconsumed touch listener does the same job silently (E-13).
        panel.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });
        panel.setElevation(dp(12));

        View handle = new View(this);
        handle.setTag(SHEET_TAG_HANDLE);
        handle.setBackground(sheetHandleDrawable());
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(Theme.SHEET_HANDLE_WIDTH_DP), dp(Theme.SHEET_HANDLE_HEIGHT_DP));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(handle, handleParams);
        // Closing is the header button's job; the handle cannot be activated, so announcing
        // "pull down to close" gave TalkBack a control that never responds (E-17).
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        installSheetDrag(handle, panel);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (backAction != null) {
            BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.chrome_action_back_one_level));
            back.setTintColor(sheetText);
            header.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { navigateOverlayBack(); }
            });
        }
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(this);
        heading.setTag(SHEET_TAG_PRIMARY);
        heading.setText(title);
        heading.setTextColor(sheetText);
        heading.setTextSize(18f);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titles.addView(heading);
        if (subtitle != null && subtitle.length() > 0) {
            TextView sub = new TextView(this);
            sub.setTag(SHEET_TAG_MUTED);
            sub.setText(subtitle);
            sub.setTextColor(sheetMuted);
            sub.setTextSize(12f);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(2), 0, 0);
            titles.addView(sub);
        }
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.chrome_action_close));
        close.setTintColor(sheetText);
        header.addView(close, new LinearLayout.LayoutParams(dp(44), dp(48)));
        panel.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        installSheetDrag(header, panel);

        ScrollView scroll = new SheetScrollView(this, panel, new SheetScrollView.Host() {
            @Override public void onSheetDragMove(float fraction) {
                if (overlay == activeOverlay) overlay.setAlpha(Math.max(.35f, 1f - .65f * fraction));
            }

            @Override public void onSheetDragSettle(boolean dismiss) {
                if (overlay == activeOverlay) {
                    overlay.animate().alpha(1f).setDuration(reduceMotion() ? 70L : 130L).start();
                }
                if (dismiss) dismissOverlay();
                else if (panel == activeOverlayPanel) {
                    panel.animate().translationY(0f).setDuration(reduceMotion() ? 80L : 150L).start();
                }
            }
        }, reduceMotion());
        scroll.setTag(SHEET_TAG_PLAIN_SURFACE);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setBackgroundColor(sheetSurface);
        LinearLayout content = new LinearLayout(this);
        content.setTag(SHEET_TAG_PLAIN_SURFACE);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(1), dp(5), dp(1), dp(2));
        content.setBackgroundColor(sheetSurface);
        scroll.addView(content);

        final float extraFontScale = Math.max(0f, getResources().getConfiguration().fontScale - 1f);
        // Three typography tiers instead of five (E-14): a 15sp/13sp title, one 12sp secondary
        // line that also carries the on/off state, and an 11sp spaced group heading. The tile
        // heights keep a per-tier reserve for font_scale > 1 so nothing is clipped at 2.0.
        final int tileHeightDp = Math.round((columns == 2 ? 84 : 104) + extraFontScale * 56);
        final int sectionHeightDp = Math.round(29 + extraFontScale * 18);
        int contentHeightDp = 0;
        if (searchHint != null) {
            // B-08：搜索行常驻在 tiles 之上；结果行随输入增长，交给外层的 ScrollView 滚动。
            LinearLayout searchBlock = new LinearLayout(this);
            searchBlock.setOrientation(LinearLayout.VERTICAL);
            searchBlock.setPadding(dp(4), dp(1), dp(4), dp(4));
            installSettingsSearch(searchBlock, searchHint);
            content.addView(searchBlock, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            contentHeightDp += Theme.ICON_TARGET_DP + 6;
        }
        LinearLayout row = null;
        int itemsInRow = 0;
        int sectionIndex = 0;
        for (int i = 0; i < items.length; i++) {
            boolean startsSection = sectionStarts != null && sectionIndex < sectionStarts.length &&
                    i == sectionStarts[sectionIndex];
            if (startsSection) {
                if (row != null && itemsInRow > 0) {
                    while (itemsInRow < columns) {
                        row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(tileHeightDp), 1f));
                        itemsInRow++;
                    }
                    content.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(tileHeightDp)));
                    contentHeightDp += tileHeightDp;
                    row = null;
                    itemsInRow = 0;
                }
                String section = sectionTitles != null && sectionIndex < sectionTitles.length
                        ? sectionTitles[sectionIndex] : "";
                sectionIndex++;
                TextView label = new TextView(this);
                label.setTag(SHEET_TAG_ACCENT);
                label.setText(section);
                label.setTextColor(Theme.accentText(nightMode));
                label.setTextSize(11f);
                label.setLetterSpacing(0.04f);
                label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                label.setGravity(Gravity.CENTER_VERTICAL);
                label.setPadding(dp(5), dp(5), dp(5), dp(2));
                content.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(sectionHeightDp)));
                contentHeightDp += sectionHeightDp;
            }

            if (row == null) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
            }
            final int index = i;
            String item = items[i] == null ? "" : items[i];
            int detailBreak = item.indexOf('\n');
            String primary = detailBreak < 0 ? item : item.substring(0, detailBreak);
            String detail = detailBreak < 0 ? "" : item.substring(detailBreak + 1).trim();
            int kind = rowKinds != null && i < rowKinds.length ? rowKinds[i] : SHEET_ROW_NAVIGATE;
            boolean toggle = kind == SHEET_ROW_TOGGLE_ON || kind == SHEET_ROW_TOGGLE_OFF;
            boolean checked = kind == SHEET_ROW_TOGGLE_ON;
            boolean disabled = kind == SHEET_ROW_DISABLED;

            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(columns == 2 ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            tile.setGravity(columns == 2 ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
            tile.setPadding(columns == 2 ? dp(10) : dp(5), dp(7), columns == 2 ? dp(8) : dp(5), dp(7));
            int tileColor = toggle && checked ? (nightMode ? 0xff203654 : 0xffe8f0fe) : tileSurface;
            tile.setBackground(roundRect(tileColor, 15));
            tile.setForeground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(nightMode ? 0x356b9bea : 0x2e1a73e8),
                    null, roundRect(Color.WHITE, 15)));
            // A tile that cannot do anything on this screen is dimmed and inert instead of
            // accepting the tap and answering with a toast.
            tile.setClickable(!disabled);
            tile.setFocusable(!disabled);
            tile.setEnabled(!disabled);
            if (disabled) {
                tile.setAlpha(.45f);
                tile.setForeground(null);
            }
            tile.setMinimumWidth(dp(48));
            tile.setMinimumHeight(dp(48));
            boolean detailShowsState = detail.contains(getString(R.string.settings_value_on))
                    || detail.contains(getString(R.string.settings_value_off));
            tile.setContentDescription(primary + (detail.length() == 0 ? "" : "，" + detail) +
                    (toggle && !detailShowsState
                            ? getString(checked ? R.string.menu_sheet_a11y_state_on
                            : R.string.menu_sheet_a11y_state_off) : "") +
                    (disabled ? getString(R.string.menu_sheet_a11y_disabled) : ""));

            BrowserIconView icon = iconButton(icons != null && i < icons.length
                    ? icons[i] : BrowserIconView.MENU, primary);
            icon.setClickable(false);
            icon.setFocusable(false);
            if (toggle && checked) icon.setTag(SHEET_TAG_ACCENT);
            icon.setTintColor(toggle && checked ? (nightMode ? DARK_ACCENT : BLUE) : sheetText);
            if (disabled) icon.setTintColor(sheetMuted);
            LinearLayout.LayoutParams iconParams = columns == 2
                    ? new LinearLayout.LayoutParams(dp(32), dp(32))
                    : new LinearLayout.LayoutParams(dp(29), dp(29));
            if (columns == 3) iconParams.gravity = Gravity.CENTER_HORIZONTAL;
            if (columns != 2 || !toggle) tile.addView(icon, iconParams);

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setGravity(columns == 2 ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
            labels.setPadding(columns == 2 && !toggle ? dp(9) : 0, 0, 0, 0);
            LinearLayout.LayoutParams labelsParams = columns == 2
                    ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            if (columns == 3) labelsParams.topMargin = dp(5);

            TextView label = new TextView(this);
            label.setTag(SHEET_TAG_PRIMARY);
            label.setText(primary);
            label.setTextColor(sheetText);
            label.setTextSize(columns == 2 ? 15f : 13f);
            label.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            label.setGravity(columns == 2 ? Gravity.START : Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            if (detail.length() > 0) {
                TextView detailLabel = new TextView(this);
                detailLabel.setTag(SHEET_TAG_MUTED);
                detailLabel.setText(detail);
                detailLabel.setTextColor(sheetMuted);
                detailLabel.setTextSize(12f);
                detailLabel.setGravity(columns == 2 ? Gravity.START : Gravity.CENTER);
                detailLabel.setSingleLine(true);
                detailLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
                detailLabel.setPadding(0, dp(2), 0, 0);
                labels.addView(detailLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (toggle) {
                // The on/off state is a secondary line, not a fourth font size: same 12sp slot as
                // any other detail, with the accent colour carrying "on" (E-14).
                TextView state = new TextView(this);
                state.setTag(SHEET_TAG_MUTED);
                state.setText(getString(checked ? R.string.settings_value_on : R.string.settings_value_off));
                state.setTextColor(checked ? Theme.accentText(nightMode) : sheetMuted);
                state.setTextSize(12f);
                state.setGravity(columns == 2 ? Gravity.START : Gravity.CENTER);
                state.setSingleLine(true);
                state.setPadding(0, dp(2), 0, 0);
                labels.addView(state, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            tile.addView(labels, labelsParams);
            if (toggle && columns == 2) {
                Switch stateSwitch = new Switch(this);
                stateSwitch.setChecked(checked);
                stateSwitch.setShowText(false);
                stateSwitch.setClickable(false);
                stateSwitch.setFocusable(false);
                stateSwitch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                stateSwitch.setMinimumWidth(0);
                int[][] states = new int[][] {
                        new int[] { android.R.attr.state_checked }, new int[] {}
                };
                stateSwitch.setThumbTintList(new ColorStateList(states, new int[] {
                        nightMode ? DARK_ACCENT : BLUE,
                        nightMode ? 0xffbdc1c6 : 0xff757575
                }));
                // Opaque track: the previous 46% alpha blue only reached ~1.8:1 against the tile,
                // so an "on" switch read as a stray dot.
                stateSwitch.setTrackTintList(new ColorStateList(states, new int[] {
                        nightMode ? 0xff2c4a77 : 0xffa9c6f2,
                        nightMode ? 0xff505459 : 0xffbdc1c6
                }));
                tile.addView(stateSwitch, new LinearLayout.LayoutParams(dp(54), dp(48)));
            }
            if (toggle) applySwitchRole(tile, checked);
            if (disabled) {
                tile.setOnClickListener(null);
            } else {
                tile.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        dismissOverlayForNavigation();
                        handler.onItem(index);
                    }
                });
            }

            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(0, dp(tileHeightDp - 6), 1f);
            int horizontalGap = dp(columns == 2 ? 5 : 4);
            tileParams.setMargins(horizontalGap, dp(3), horizontalGap, dp(3));
            row.addView(tile, tileParams);
            itemsInRow++;
            if (itemsInRow == columns || i == items.length - 1) {
                while (itemsInRow < columns) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(tileHeightDp), 1f));
                    itemsInRow++;
                }
                content.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(tileHeightDp)));
                contentHeightDp += tileHeightDp;
                row = null;
                itemsInRow = 0;
            }
        }
        // Rows are the focus targets; the scrolling container itself is not (E-13). Focusable
        // is cleared as well because a keyboard-focusable container still surfaces as a bare
        // node in the accessibility tree.
        scroll.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scroll.setFocusable(false);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (footerAction != null) {
            LinearLayout footer = new LinearLayout(this);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setPadding(dp(12), 0, dp(12), 0);
            footer.setBackground(roundRect(nightMode ? 0xff203654 : 0xffe8f0fe, 14));
            footer.setForeground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(nightMode ? 0x356b9bea : 0x2e1a73e8),
                    null, roundRect(Color.WHITE, 14)));
            footer.setClickable(true);
            footer.setFocusable(true);
            footer.setMinimumHeight(dp(50));
            footer.setContentDescription(footerText);
            BrowserIconView footerImage = iconButton(footerIcon, footerText);
            footerImage.setTag(SHEET_TAG_ACCENT);
            footerImage.setClickable(false);
            footerImage.setFocusable(false);
            footerImage.setTintColor(nightMode ? DARK_ACCENT : BLUE);
            footer.addView(footerImage, new LinearLayout.LayoutParams(dp(30), dp(30)));
            TextView footerLabel = new TextView(this);
            footerLabel.setTag(SHEET_TAG_PRIMARY);
            footerLabel.setText(footerText);
            footerLabel.setTextColor(sheetText);
            footerLabel.setTextSize(14f);
            footerLabel.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            footerLabel.setPadding(dp(10), 0, 0, 0);
            footer.addView(footerLabel, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            BrowserIconView chevron = new BrowserIconView(this, BrowserIconView.CHEVRON);
            chevron.setTag(SHEET_TAG_MUTED);
            chevron.setTintColor(sheetMuted);
            chevron.setClickable(false);
            chevron.setFocusable(false);
            chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            footer.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
            LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            footerParams.setMargins(dp(4), dp(7), dp(4), 0);
            panel.addView(footer, footerParams);
            footer.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    dismissOverlayForNavigation();
                    footerAction.run();
                }
            });
        }

        int safeTop = Math.max(0, systemInsetTop - rootFrame.getPaddingTop());
        int safeBottom = Math.max(0, systemInsetBottom - rootFrame.getPaddingBottom());
        int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * sheetHeightFraction()) - safeTop - safeBottom;
        int desiredHeight = dp(120 + contentHeightDp + (footerAction == null ? 0 : 57));
        int panelHeight = Math.min(maxHeight, desiredHeight);
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, panelHeight, Gravity.BOTTOM);
        // The chrome bar stays mounted behind the scrim, so the dashboard footer (「浏览器设置」) used
        // to sit exactly on top of the bottom bar's menu button: tapping the footer's edge opened the
        // settings page instead. Clear the taller of the system inset and the chrome bar (D5).
        int panelBottomMargin = dp(6) + Math.max(safeBottom, chromeBarHeight());
        panelParams.setMargins(dp(6), safeTop, dp(6), panelBottomMargin);
        overlay.addView(panel, panelParams);
        if (searchHint != null) {
            // B-08：搜索行在面板顶部，而面板高度是按建面板时的窗口算的。软键盘弹出后 rootFrame
            // 只增长 padding（高度不变），底部对齐的固定高度面板会把搜索行整行挤出屏幕（实测 dump
            // 里整行消失）。overlay 的可用高度一变就重算面板高度，把搜索行按在可见区内。
            final FrameLayout.LayoutParams sheetParams = panelParams;
            final int sheetDesiredHeight = desiredHeight;
            final int sheetTopMargin = dp(6) + safeTop;
            overlay.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                     int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (panel.getParent() == null) {
                        overlay.removeOnLayoutChangeListener(this);
                        return;
                    }
                    int available = bottom - top - sheetTopMargin - panelBottomMargin;
                    // 地板只保证「顶部手柄 + 标题行 + 搜索行」不被裁掉，其余交给 ScrollView；
                    // 地板取大了，横屏 + 软键盘这种极矮窗口会把标题与关闭按钮顶出屏幕。
                    int height = Math.min(sheetDesiredHeight, Math.max(dp(120), available));
                    if (height != sheetParams.height) {
                        sheetParams.height = height;
                        panel.setLayoutParams(sheetParams);
                    }
                }
            });
        }
        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = panel;
        activeOverlaySheet = true;
        activeOverlayBackAction = backAction;
        activeOverlayDismissAction = null;
        overlayDismissInProgress = false;
        themeSheetTree(panel);
        Motion.showSheet(overlay, panel, reduceMotion());
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });
    }

    private void showMainMenu() {
        if (!requireStartupReady()) return;
        startupSessionPending = false;
        // B-13: on the home page the menu is about the page itself, not about a performance mode.
        String subtitle = currentHost().length() == 0
                ? getString(R.string.chrome_action_home)
                : getString(R.string.menu_subtitle_host_performance, currentHost(), modeShortLabel());
        boolean bookmarked = dataStore != null && dataStore.isBookmarked(currentPageUrl);
        String[] items = new String[] {
                getString(R.string.menu_item_new_tab),
                getString(R.string.menu_item_tab_tools),
                getString(R.string.menu_bookmarks_history),
                getString(R.string.menu_item_downloads),
                bookmarked ? getString(R.string.menu_item_manage_bookmarks) : getString(R.string.menu_bookmarks_add),
                getString(R.string.chrome_title_protection),
                getString(R.string.menu_item_desktop_site),
                getString(R.string.menu_item_theme, ThemeMode.label(themeMode)),
                getString(R.string.menu_item_ad_block),
                getString(R.string.menu_item_page_tools),
                getString(R.string.menu_item_scan_qr),
                getString(R.string.menu_item_private_window)
        };
        int[] icons = new int[] {
                BrowserIconView.PLUS, BrowserIconView.TABS, BrowserIconView.HISTORY,
                BrowserIconView.DOWNLOAD, BrowserIconView.BOOKMARK, BrowserIconView.SHIELD,
                BrowserIconView.DESKTOP, BrowserIconView.APPEARANCE, BrowserIconView.SHIELD,
                BrowserIconView.PAGE_TOOLS, BrowserIconView.QR, BrowserIconView.PRIVATE
        };
        // 添加书签 / 页面工具 需要一张真实网页；在主页或内部页上直接置灰，
        // 而不是让用户点了以后收到「当前页面不能添加书签」这类事后报错。
        final boolean pageActionsAvailable = isNetworkPage(currentPageUrl);
        int[] kinds = new int[] {
                SHEET_ROW_ACTION, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                pageActionsAvailable ? SHEET_ROW_ACTION : SHEET_ROW_DISABLED, SHEET_ROW_NAVIGATE,
                desktopMode ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                // 主题是三态（跟随系统/浅色/深色），不是布尔开关：点击循环切换，状态写在副标题里。
                SHEET_ROW_ACTION,
                adBlockEnabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                pageActionsAvailable ? SHEET_ROW_NAVIGATE : SHEET_ROW_DISABLED,
                SHEET_ROW_ACTION, SHEET_ROW_ACTION
        };
        showDashboardSheet("Median", subtitle, items, icons, kinds, 3,
                new int[] { 0, 6, 9 }, new String[] { getString(R.string.menu_section_common), getString(R.string.menu_section_quick_toggles), getString(R.string.menu_section_tools) },
                null, new Runnable() {
                    @Override public void run() { showBrowserSettings(); }
                }, getString(R.string.menu_action_browser_settings), BrowserIconView.SETTINGS, new SheetHandler() {
            @Override public void onItem(int which) {
                switch (which) {
                    case 0: newTab(); break;
                    case 1: showTabTools(); break;
                    case 2: showBrowserLibrary(); break;
                    case 3: showDownloadCenter(); break;
                    case 4: toggleCurrentBookmark(); break;
                    case 5:
                        showProtectionPanel(new Runnable() {
                            @Override public void run() { showMainMenu(); }
                        });
                        break;
                    case 6:
                        desktopMode = !desktopMode;
                        prefs.edit().putBoolean("desktop", desktopMode).apply();
                        applyDesktopMode();
                        reloadWebView(webView);
                        showMainMenu();
                        break;
                    case 7:
                        cycleThemeMode();
                        showMainMenu();
                        break;
                    case 8:
                        adBlockEnabled = !adBlockEnabled;
                        prefs.edit().putBoolean("adblock", adBlockEnabled).apply();
                        adBlockActiveByView.clear();
                        if (webView != null && isNetworkPage(currentPageUrl)) reloadWebView(webView);
                        toast(adBlockEnabled ? getString(R.string.chrome_toast_ad_block_on) : getString(R.string.chrome_toast_ad_block_off));
                        showMainMenu();
                        break;
                    case 9: showPageTools(); break;
                    case 10: startQrScan(); break;
                    case 11: openPrivateWindow(); break;
                    default: break;
                }
            }
        }, null);
    }

    private void openPrivateWindow() {
        if (Build.VERSION.SDK_INT < 28) {
            toast(getString(R.string.menu_toast_private_window_unsupported));
            return;
        }
        try { startActivity(new Intent(this, PrivateActivity.class)); }
        catch (Exception e) { toast(getString(R.string.menu_toast_private_window_failed)); }
    }

    private void toggleCurrentBookmark() {
        String url = currentPageUrl;
        if (!isNetworkPage(url)) {
            toast(unavailableText(url));
            return;
        }
        BrowserDataStore.Bookmark existing = dataStore.bookmark(url);
        if (existing != null) {
            showBookmarkActions(existing, bookmarkFolders == null ? BookmarkFolderStore.ROOT : bookmarkFolders.parentForUrl(url));
            return;
        }
        showBookmarkEditor(null, webView.getTitle(), url, BookmarkFolderStore.ROOT);
    }

    private void showBrowserLibrary() {
        showBrowserLibrary(new Runnable() {
            @Override public void run() { showMainMenu(); }
        });
    }

    private void showBrowserLibrary(final Runnable backAction) {
        String[] items = new String[] {
                getString(R.string.menu_library_bookmarks_summary, dataStore.bookmarks().size()),
                getString(R.string.menu_library_history_summary, dataStore.historyCount()),
                getString(R.string.menu_library_offline_summary, services.offlinePages().getAll().size()),
                getString(R.string.menu_library_export_bookmarks),
                getString(R.string.menu_library_import_bookmarks),
                getString(R.string.menu_library_export_full_backup),
                getString(R.string.menu_library_import_full_backup)
        };
        int[] icons = new int[] { BrowserIconView.PLUS, BrowserIconView.HISTORY,
                BrowserIconView.STORAGE, BrowserIconView.SHARE, BrowserIconView.STORAGE,
                BrowserIconView.KEY, BrowserIconView.KEY };
        showActionSheet(getString(R.string.menu_bookmarks_history), getString(R.string.menu_library_subtitle), items, icons, null, null,
                backAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) openBookmarkManager(new Runnable() {
                    @Override public void run() { showBrowserLibrary(); }
                });
                else if (which == 1) showHistoryList("");
                else if (which == 2) showOfflinePages();
                else if (which == 3) beginBackupExport();
                else if (which == 4) beginBackupImport();
                else if (which == 5) beginFullBackupExport();
                else beginFullBackupImport();
            }
        });
    }

    private void showBookmarkList(boolean ignored) { openBookmarkManager(null); }

    private void openBookmarkManager(Runnable rootBackAction) {
        bookmarkFolderRootBackAction = rootBackAction;
        showBookmarkFolder(BookmarkFolderStore.ROOT);
    }

    /**
     * D-03: the bookmark list is a full-screen page built like {@link #showHistoryList} — one
     * recyclable ListView row per folder/bookmark, a search field, an empty state and a count in
     * the title. The old generic action sheet rebuilt every row as a new view on every open and
     * could not search or report counts.
     *
     * <p>The page stays the single navigation surface for the folder tree: entering a subfolder or
     * clearing the search re-targets the mounted page in place, while folder/bookmark actions still
     * open the existing action sheets on top of it.
     */
    private void showBookmarkFolder(String requestedId) {
        if (dataStore == null || bookmarkFolders == null) return;
        String target = requestedId == null ? BookmarkFolderStore.ROOT : requestedId;
        if (bookmarkFolders.folder(target) == null) target = BookmarkFolderStore.ROOT;
        final BookmarkPageState mounted = bookmarkPageState;
        if (mounted != null && mounted.refresh != null && mounted.overlay != null
                && mounted.overlay == activeOverlay) {
            mounted.folderId = target;
            mounted.refresh.run();
            return;
        }
        // The sheet/dialog that called us is still on screen as the active overlay; drop it before
        // the page takes the screen (same order the history page uses).
        dismissOverlayForNavigation();
        final BookmarkPageState previous = mounted;
        final boolean restore = previous != null && previous.folderId.equals(target);
        final BookmarkPageState state = new BookmarkPageState();
        state.folderId = target;
        state.query = restore ? previous.query : "";

        final int pageBackground = nightMode ? DARK_BACKGROUND : WHITE;
        final int cardBackground = nightMode ? DARK_CARD : WHITE;
        final int pageText = nightMode ? DARK_TEXT : TEXT;
        final int pageMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(pageBackground);
        overlay.setFocusableInTouchMode(true);
        // The page background only swallows stray taps; as a clickable view it appeared as an
        // unlabeled focus stop ahead of the real content (E-13).
        overlay.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(8) + overlayTopInset(), dp(14), dp(12));
        overlay.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.menu_offline_a11y_back));
        back.setTintColor(pageText);
        header.addView(back, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        final TextView title = new TextView(this);
        title.setTextSize(22f);
        title.setTextColor(pageText);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(54), 1f));
        // Creating bookmarks, creating subfolders and renaming/deleting the current folder all
        // live behind one icon so the header keeps the reachable width the history page has.
        BrowserIconView manage = iconButton(BrowserIconView.MENU, getString(R.string.menu_bookmarks_manage));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.menu_bookmarks_a11y_close));
        manage.setTintColor(pageText);
        close.setTintColor(pageText);
        header.addView(manage, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        header.addView(close, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        page.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        LinearLayout searchPill = new LinearLayout(this);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(dp(12), 0, dp(4), 0);
        searchPill.setBackground(roundRect(nightMode ? 0xff303337 : SURFACE, 20));
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setText(state.query);
        search.setHint(getString(R.string.menu_bookmarks_search_hint_folder));
        search.setHintTextColor(pageMuted);
        search.setTextColor(pageText);
        search.setTextSize(14.5f);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(0, 0, dp(6), 0);
        searchPill.addView(search, new LinearLayout.LayoutParams(0, dp(Theme.ICON_TARGET_DP), 1f));
        BrowserIconView runSearch = iconButton(BrowserIconView.SEARCH, getString(R.string.menu_bookmarks_search_action));
        runSearch.setTintColor(pageText);
        searchPill.addView(runSearch, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(Theme.ICON_TARGET_DP));
        searchParams.setMargins(dp(2), 0, dp(2), dp(10));
        page.addView(searchPill, searchParams);

        final ArrayList<Object> rows = new ArrayList<Object>();
        final BaseAdapter[] adapterHolder = new BaseAdapter[1];
        final FrameLayout body = new FrameLayout(this);
        // Declared before the row classes because a folder row re-enters the same page in place.
        final ListView list = new ListView(this);
        final Runnable[] rebuildRef = new Runnable[1];

        // Empty state doubles as the way to add the first bookmark; a toast would only tell the
        // user the folder is empty without offering the action.
        final LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        final TextView emptyHint = new TextView(this);
        emptyHint.setTextColor(pageMuted);
        emptyHint.setTextSize(14f);
        emptyHint.setGravity(Gravity.CENTER);
        empty.addView(emptyHint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView emptyAction = new TextView(this);
        emptyAction.setText(target.equals(BookmarkFolderStore.ROOT)
                ? getString(R.string.home_shortcut_add) : getString(R.string.menu_bookmarks_new));
        emptyAction.setTextColor(WHITE);
        emptyAction.setTextSize(15f);
        emptyAction.setGravity(Gravity.CENTER);
        emptyAction.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        emptyAction.setBackground(roundRect(nightMode ? DARK_ACCENT : BLUE, 22));
        emptyAction.setForeground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(nightMode ? 0x356b9bea : 0x2e1a73e8),
                null, roundRect(Color.WHITE, 22)));
        emptyAction.setClickable(true);
        emptyAction.setFocusable(true);
        emptyAction.setMinimumHeight(dp(44));
        emptyAction.setContentDescription(emptyAction.getText());
        LinearLayout.LayoutParams emptyActionParams = new LinearLayout.LayoutParams(dp(148), dp(44));
        emptyActionParams.setMargins(0, dp(14), 0, 0);
        empty.addView(emptyAction, emptyActionParams);
        empty.setVisibility(View.GONE);

        final class FolderRow {
            final LinearLayout root;
            final TextView primary;
            final TextView secondary;
            final BrowserIconView more;

            FolderRow() {
                root = new LinearLayout(MainActivity.this);
                root.setOrientation(LinearLayout.HORIZONTAL);
                root.setGravity(Gravity.CENTER_VERTICAL);
                root.setPadding(dp(16), dp(7), dp(7), dp(7));
                root.setElevation(dp(1));
                root.setClickable(true);
                LinearLayout labels = new LinearLayout(MainActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(Gravity.CENTER_VERTICAL);
                primary = new TextView(MainActivity.this);
                primary.setTextColor(pageText);
                primary.setTextSize(15.5f);
                primary.setSingleLine(true);
                primary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                secondary = new TextView(MainActivity.this);
                secondary.setTextColor(pageMuted);
                secondary.setTextSize(12.5f);
                secondary.setSingleLine(true);
                secondary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(primary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));
                labels.addView(secondary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(23)));
                root.addView(labels, new LinearLayout.LayoutParams(0, dp(58), 1f));
                more = iconButton(BrowserIconView.MENU, getString(R.string.menu_bookmarks_folder_actions));
                more.setTintColor(pageText);
                more.setFocusable(false);
                root.addView(more, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
            }

            void bind(final BookmarkFolderStore.Folder folder) {
                int count = bookmarkFolders.bookmarkCountInTree(folder.id);
                root.setBackground(roundRect(nightMode ? 0xff1b2432 : SURFACE, 18));
                primary.setText(folder.name);
                secondary.setText(getString(R.string.menu_bookmarks_folder_row_summary, count,
                        folder.showOnHome ? getString(R.string.menu_bookmarks_folder_row_on_home) : ""));
                root.setContentDescription(getString(R.string.menu_bookmarks_folder_row_a11y, folder.name, count));
                root.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        state.folderId = folder.id;
                        state.query = "";
                        search.setText("");
                        rebuildRef[0].run();
                        list.setSelection(0);
                    }
                });
                more.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        dismissOverlayForNavigation();
                        showBookmarkFolderActions(folder);
                    }
                });
            }
        }

        final class BookmarkRow {
            final LinearLayout root;
            final TextView primary;
            final TextView secondary;
            final BrowserIconView more;

            BookmarkRow() {
                root = new LinearLayout(MainActivity.this);
                root.setOrientation(LinearLayout.HORIZONTAL);
                root.setGravity(Gravity.CENTER_VERTICAL);
                root.setPadding(dp(16), dp(7), dp(7), dp(7));
                root.setElevation(dp(1));
                root.setClickable(true);
                LinearLayout labels = new LinearLayout(MainActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(Gravity.CENTER_VERTICAL);
                primary = new TextView(MainActivity.this);
                primary.setTextColor(pageText);
                primary.setTextSize(15.5f);
                primary.setSingleLine(true);
                primary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                secondary = new TextView(MainActivity.this);
                secondary.setTextColor(pageMuted);
                secondary.setTextSize(12.5f);
                secondary.setSingleLine(true);
                secondary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(primary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));
                labels.addView(secondary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(23)));
                root.addView(labels, new LinearLayout.LayoutParams(0, dp(58), 1f));
                more = iconButton(BrowserIconView.MENU, getString(R.string.menu_bookmarks_actions));
                more.setTintColor(pageText);
                more.setFocusable(false);
                root.addView(more, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
            }

            void bind(final BrowserDataStore.Bookmark item) {
                // Search spans subfolders, so the row has to say which folder a hit came from.
                String where = bookmarkFolders.path(bookmarkFolders.parentForUrl(item.url));
                root.setBackground(roundRect(cardBackground, 18));
                primary.setText(item.title);
                secondary.setText(state.query.length() == 0
                        ? hostOf(item.url) : hostOf(item.url) + " · " + where);
                root.setContentDescription(item.title + "，" + hostOf(item.url));
                root.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        dismissOverlayForNavigation();
                        loadInput(item.url);
                    }
                });
                more.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        dismissOverlayForNavigation();
                        showBookmarkActions(item, state.folderId);
                    }
                });
            }
        }

        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int position) { return rows.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public int getViewTypeCount() { return 3; }
            @Override public int getItemViewType(int position) {
                Object value = rows.get(position);
                if (value instanceof String) return 0;
                return value instanceof BookmarkFolderStore.Folder ? 1 : 2;
            }
            @Override public boolean isEnabled(int position) { return !(rows.get(position) instanceof String); }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                Object value = rows.get(position);
                if (value instanceof String) {
                    TextView section = convertView instanceof TextView ? (TextView) convertView : new TextView(MainActivity.this);
                    section.setText((String) value);
                    section.setTextColor(BLUE);
                    section.setTextSize(12f);
                    section.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    section.setGravity(Gravity.BOTTOM | Gravity.START);
                    section.setPadding(dp(8), 0, dp(8), dp(7));
                    return section;
                }
                if (value instanceof BookmarkFolderStore.Folder) {
                    FolderRow row;
                    if (convertView == null || !(convertView.getTag() instanceof FolderRow)) {
                        row = new FolderRow();
                        row.root.setTag(row);
                        convertView = row.root;
                    } else row = (FolderRow) convertView.getTag();
                    row.bind((BookmarkFolderStore.Folder) value);
                    return convertView;
                }
                BookmarkRow row;
                if (convertView == null || !(convertView.getTag() instanceof BookmarkRow)) {
                    row = new BookmarkRow();
                    row.root.setTag(row);
                    convertView = row.root;
                } else row = (BookmarkRow) convertView.getTag();
                row.bind((BrowserDataStore.Bookmark) value);
                return convertView;
            }
        };
        adapterHolder[0] = adapter;
        list.setAdapter(adapter);
        list.setBackgroundColor(Color.TRANSPARENT);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(9));
        list.setPadding(0, 0, 0, dp(20));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable rebuild = new Runnable() {
            @Override public void run() {
                rows.clear();
                String query = state.query;
                String folderId = state.folderId;
                BookmarkFolderStore.Folder current = bookmarkFolders.folder(folderId);
                String folderName = current == null ? getString(R.string.menu_bookmarks_panel_title) : current.name;
                ArrayList<BookmarkFolderStore.Folder> folders = new ArrayList<BookmarkFolderStore.Folder>();
                ArrayList<BrowserDataStore.Bookmark> bookmarks = new ArrayList<BrowserDataStore.Bookmark>();
                if (query.length() == 0) {
                    folders.addAll(bookmarkFolders.foldersIn(folderId));
                    for (BrowserDataStore.Bookmark item : dataStore.bookmarks())
                        if (folderId.equals(bookmarkFolders.parentForUrl(item.url))) bookmarks.add(item);
                } else {
                    for (BrowserDataStore.Bookmark item : dataStore.bookmarks()) {
                        if (!bookmarkFolderInTree(bookmarkFolders.parentForUrl(item.url), folderId)) continue;
                        if (bookmarkMatchesQuery(item, query)) bookmarks.add(item);
                    }
                }
                if (!folders.isEmpty()) {
                    rows.add(getString(R.string.menu_bookmarks_section_folders));
                    rows.addAll(folders);
                }
                if (!bookmarks.isEmpty()) {
                    rows.add(query.length() == 0 ? getString(R.string.menu_bookmarks_section_sites)
                            : getString(R.string.menu_bookmarks_section_sites_with_subfolders));
                    rows.addAll(bookmarks);
                }
                boolean noItems = folders.isEmpty() && bookmarks.isEmpty();
                empty.setVisibility(noItems ? View.VISIBLE : View.GONE);
                emptyHint.setText(query.length() == 0
                        ? (current == null
                                ? getString(R.string.menu_bookmarks_empty_none)
                                : getString(R.string.menu_bookmarks_empty_folder, folderName))
                        : getString(R.string.menu_bookmarks_empty_search, query));
                emptyAction.setVisibility(query.length() == 0 ? View.VISIBLE : View.GONE);
                title.setText(query.length() == 0
                        ? getString(R.string.menu_bookmarks_title_folder, folderName,
                                folders.size() + bookmarks.size())
                        : getString(R.string.menu_bookmarks_title_search, bookmarks.size()));
                back.setContentDescription(query.length() == 0
                        ? (BookmarkFolderStore.ROOT.equals(folderId)
                                ? getString(R.string.menu_bookmarks_a11y_back_library)
                                : getString(R.string.menu_bookmarks_a11y_back_folder))
                        : getString(R.string.menu_bookmarks_a11y_exit_search));
                if (adapterHolder[0] != null) adapterHolder[0].notifyDataSetChanged();
            }
        };
        rebuildRef[0] = rebuild;
        rebuild.run();

        View.OnClickListener searchAction = new View.OnClickListener() {
            @Override public void onClick(View view) {
                state.query = search.getText().toString().trim();
                rebuild.run();
                list.setSelection(0);
                hideKeyboard();
                search.clearFocus();
            }
        };
        runSearch.setOnClickListener(searchAction);
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView view, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                        (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    state.query = search.getText().toString().trim();
                    rebuild.run();
                    list.setSelection(0);
                    hideKeyboard();
                    search.clearFocus();
                    return true;
                }
                return false;
            }
        });
        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                showBookmarkEditor(null, "", "", state.folderId);
            }
        });
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                // The icon shares the hardware back chain (activeOverlayBackAction): search, then
                // parent folder, then whatever opened the page. A separate dismissOverlay() branch
                // made the arrow drop the whole page while its label promised "返回书签与历史".
                navigateOverlayBack();
            }
        });
        manage.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openBookmarkFolderMenu(state.folderId); }
        });
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });

        state.overlay = overlay;
        state.list = list;
        state.refresh = rebuild;
        bookmarkPageState = state;
        if (restore && (previous.scrollPosition > 0 || previous.scrollTop != 0)) {
            final int restorePosition = previous.scrollPosition;
            final int restoreTop = previous.scrollTop;
            list.post(new Runnable() {
                @Override public void run() { list.setSelectionFromTop(restorePosition, restoreTop); }
            });
        }

        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = page;
        activeOverlaySheet = false;
        activeOverlayBackAction = new Runnable() {
            @Override public void run() {
                // navigateOverlayBack already removed the overlay, so re-open the page in the target
                // state: search first, then the parent folder, then whatever opened the page.
                if (state.query.length() > 0) {
                    state.query = "";
                    showBookmarkFolder(state.folderId);
                } else if (!BookmarkFolderStore.ROOT.equals(state.folderId)) {
                    BookmarkFolderStore.Folder current = bookmarkFolders.folder(state.folderId);
                    showBookmarkFolder(current == null ? BookmarkFolderStore.ROOT : current.parentId);
                } else if (bookmarkFolderRootBackAction != null) {
                    bookmarkFolderRootBackAction.run();
                }
            }
        };
        activeOverlayDismissAction = null;
        Motion.showPage(overlay, page, reduceMotion());
    }

    /** Folder creation/settings/deletion for the bookmark page's current folder (one entry point). */
    private void openBookmarkFolderMenu(final String folderId) {
        if (bookmarkFolders == null) return;
        final BookmarkFolderStore.Folder current = bookmarkFolders.folder(folderId);
        ArrayList<String> labels = new ArrayList<String>();
        ArrayList<Integer> iconList = new ArrayList<Integer>();
        ArrayList<Integer> kindList = new ArrayList<Integer>();
        labels.add(getString(R.string.menu_bookmarks_new) + "\n" + getString(R.string.menu_bookmarks_new_hint)); iconList.add(BrowserIconView.PLUS); kindList.add(SHEET_ROW_ACTION);
        labels.add(getString(R.string.menu_bookmarks_folder_new)); iconList.add(BrowserIconView.STORAGE); kindList.add(SHEET_ROW_ACTION);
        if (current != null) {
            labels.add(getString(R.string.menu_bookmarks_folder_settings)); iconList.add(BrowserIconView.SETTINGS); kindList.add(SHEET_ROW_ACTION);
            labels.add(getString(R.string.menu_bookmarks_folder_delete_current)); iconList.add(BrowserIconView.CLOSE); kindList.add(SHEET_ROW_ACTION);
        }
        String[] items = labels.toArray(new String[labels.size()]);
        int[] icons = new int[iconList.size()];
        int[] kinds = new int[kindList.size()];
        for (int i = 0; i < icons.length; i++) {
            icons[i] = iconList.get(i).intValue();
            kinds[i] = kindList.get(i).intValue();
        }
        // The page keeps its scroll position across this round trip (bookmarkPageRememberScroll).
        dismissOverlayForNavigation();
        showActionSheet(getString(R.string.menu_bookmarks_manage), bookmarkFolders.path(folderId), items, icons, kinds, null,
                new Runnable() { @Override public void run() { showBookmarkFolder(folderId); } },
                new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showBookmarkEditor(null, "", "", folderId);
                        else if (which == 1) showBookmarkFolderEditor(null, folderId);
                        else if (current != null && which == 2) showBookmarkFolderEditor(current, current.parentId);
                        else if (current != null) confirmDeleteBookmarkFolder(current, false);
                    }
                });
    }

    /**
     * D-10：主页快捷项长按菜单。排序偏好落 home_shortcut_order 后立即重绘主页；首位/末位没有
     * 可移动空间时对应行按 SHEET_ROW_DISABLED 置灰，而不是点了才回一句「不能移」。
     */
    private void showHomeShortcutActions(final HomePage.Shortcut item) {
        if (item == null || activityDestroyed || dataStore == null) return;
        final List<HomePage.Shortcut> ordered = homeShortcuts(dataStore.bookmarks());
        final String key = homeShortcutKey(item);
        int found = -1;
        for (int i = 0; i < ordered.size(); i++)
            if (key.equals(homeShortcutKey(ordered.get(i)))) { found = i; break; }
        final int position = found;
        final boolean canMoveUp = position > 0;
        final boolean canMoveDown = position >= 0 && position < ordered.size() - 1;
        String[] items = new String[] {
                getString(R.string.menu_shortcut_pin_top),
                getString(R.string.menu_shortcut_move_up),
                getString(R.string.menu_shortcut_move_down),
                item.folder ? getString(R.string.menu_shortcut_edit_folder)
                        : getString(R.string.menu_shortcut_edit_bookmark),
                item.folder ? getString(R.string.menu_shortcut_remove_folder)
                        : getString(R.string.menu_shortcut_remove_bookmark)
        };
        int[] icons = new int[] {
                BrowserIconView.MENU, BrowserIconView.MENU, BrowserIconView.MENU,
                BrowserIconView.SETTINGS, BrowserIconView.CLOSE
        };
        int[] kinds = new int[] {
                canMoveUp ? SHEET_ROW_ACTION : SHEET_ROW_DISABLED,
                canMoveUp ? SHEET_ROW_ACTION : SHEET_ROW_DISABLED,
                canMoveDown ? SHEET_ROW_ACTION : SHEET_ROW_DISABLED,
                SHEET_ROW_ACTION, SHEET_ROW_ACTION
        };
        showActionSheet(item.title, item.folder ? getString(R.string.menu_shortcut_subtitle_folder) : item.url,
                items, icons, kinds, null,
                null, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which <= 2) {
                            if (position < 0) return;
                            int target;
                            if (which == 0) target = 0;
                            else if (which == 1) {
                                if (!canMoveUp) return;
                                target = position - 1;
                            } else {
                                if (!canMoveDown) return;
                                target = position + 1;
                            }
                            ArrayList<HomePage.Shortcut> next =
                                    new ArrayList<HomePage.Shortcut>(ordered);
                            HomePage.Shortcut moving = next.remove(position);
                            next.add(Math.min(target, next.size()), moving);
                            // 整串顺序落盘（不存内容）+ 清缓存重绘：主页立刻反映新顺序。
                            saveHomeShortcutOrder(next);
                        } else if (which == 3) {
                            editHomeShortcut(item);
                        } else {
                            removeHomeShortcut(item);
                        }
                    }
                });
    }

    /** 复用既有编辑器：书签走 C-05 表单 sheet，文件夹仍走文件夹编辑器（保存后回到文件夹页）。 */
    private void editHomeShortcut(final HomePage.Shortcut item) {
        if (item.folder) {
            BookmarkFolderStore.Folder folder = bookmarkFolders == null
                    ? null : bookmarkFolders.folder(item.id);
            if (folder != null) showBookmarkFolderEditor(folder, folder.parentId);
            return;
        }
        BrowserDataStore.Bookmark existing = dataStore.bookmark(item.url);
        if (existing == null) return;
        showBookmarkEditor(existing, existing.title, existing.url, bookmarkFolders == null
                ? BookmarkFolderStore.ROOT : bookmarkFolders.parentForUrl(existing.url));
    }

    /**
     * 「移除」：文件夹只关掉主页显示（书签与文件夹都不删）；书签没有单独的主页标记——
     * 主页快捷栏就是「全部书签」层，所以只能删除书签，删前必须确认。
     */
    private void removeHomeShortcut(final HomePage.Shortcut item) {
        if (item == null || dataStore == null) return;
        if (item.folder) {
            BookmarkFolderStore.Folder folder = bookmarkFolders == null
                    ? null : bookmarkFolders.folder(item.id);
            if (folder == null) return;
            bookmarkFolders.update(folder.id, folder.name, folder.parentId, false);
            dropHomeShortcutOrder(homeShortcutKey(item));
            refreshHomeAfterLibraryChange();
            toast(getString(R.string.menu_shortcut_toast_removed, folder.name));
            return;
        }
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_shortcut_remove_title))
                .setMessage(getString(R.string.menu_shortcut_remove_message, item.title))
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        dataStore.removeBookmark(item.url);
                        if (bookmarkFolders != null) bookmarkFolders.removeUrl(item.url);
                        dropHomeShortcutOrder(homeShortcutKey(item));
                        refreshHomeAfterLibraryChange();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
    }

    /** 按排序键找回快捷项（长按命令只传键，不传任意 URL）。 */
    private HomePage.Shortcut homeShortcutFor(String key) {
        if (key == null || key.length() == 0 || dataStore == null) return null;
        for (HomePage.Shortcut item : homeShortcuts(dataStore.bookmarks()))
            if (key.equals(homeShortcutKey(item))) return item;
        return null;
    }

    /** True when {@code folderId} is {@code ancestorId} or sits below it ({@code ""} is the root). */
    private boolean bookmarkFolderInTree(String folderId, String ancestorId) {
        if (ancestorId == null || ancestorId.length() == 0) return true;
        HashSet<String> seen = new HashSet<String>();
        String current = folderId == null ? "" : folderId;
        while (current.length() > 0 && seen.add(current)) {
            if (current.equals(ancestorId)) return true;
            BookmarkFolderStore.Folder folder = bookmarkFolders.folder(current);
            current = folder == null ? "" : folder.parentId;
        }
        return false;
    }

    /** Title or URL contains the query (matching mid-string covers the prefix case as well). */
    private static boolean bookmarkMatchesQuery(BrowserDataStore.Bookmark item, String query) {
        String needle = query.toLowerCase(Locale.ROOT);
        return (item.title != null && item.title.toLowerCase(Locale.ROOT).contains(needle))
                || (item.url != null && item.url.toLowerCase(Locale.ROOT).contains(needle));
    }

    private void showBookmarkActions(final BrowserDataStore.Bookmark item, final String returnFolder) {
        showActionSheet(item.title, item.url,
                new String[] { getString(R.string.menu_bookmarks_action_open_site),
                        getString(R.string.menu_shortcut_edit_bookmark),
                        getString(R.string.menu_bookmarks_action_delete) },
                new int[] { BrowserIconView.SEARCH, BrowserIconView.SETTINGS, BrowserIconView.CLOSE },
                new int[] { SHEET_ROW_ACTION, SHEET_ROW_NAVIGATE, SHEET_ROW_ACTION }, null,
                new Runnable() { @Override public void run() { showBookmarkFolder(returnFolder); } },
                new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) loadInput(item.url);
                        else if (which == 1) showBookmarkEditor(item, item.title, item.url,
                                bookmarkFolders.parentForUrl(item.url));
                        else confirmDeleteBookmark(item, returnFolder);
                    }
                });
    }

    private void confirmDeleteBookmark(final BrowserDataStore.Bookmark item, final String returnFolder) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_bookmarks_delete_title)).setMessage(item.title)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        dataStore.removeBookmark(item.url);
                        bookmarkFolders.removeUrl(item.url);
                        refreshHomeAfterLibraryChange();
                        showBookmarkFolder(returnFolder);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { showBookmarkActions(item, returnFolder); }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) { showBookmarkActions(item, returnFolder); }
                }).show();
    }

    /**
     * C-05: the bookmark editor is a self-drawn sheet like the rest of the library surfaces. The
     * platform dialog had no pull-down-to-close gesture and looked nothing like the sheets that open
     * it, and its `setError` popped a second floating bubble over the field.
     *
     * <p>The folder picker replaces the sheet (this Activity keeps one active overlay), so a reopen
     * has to restore what the user typed from here rather than from the view tree.
     */
    private void showBookmarkEditor(final BrowserDataStore.Bookmark existing, String initialTitle,
                                    String initialUrl, final String initialFolder) {
        BookmarkEditorState state = new BookmarkEditorState();
        state.existing = existing;
        String folder = bookmarkFolders.folder(initialFolder) == null ? BookmarkFolderStore.ROOT : initialFolder;
        state.returnFolder = folder;
        state.folderId = folder;
        state.title = initialTitle == null ? "" : initialTitle;
        state.url = initialUrl == null ? "" : initialUrl;
        showBookmarkEditorSheet(state);
    }

    private void showBookmarkEditorSheet(final BookmarkEditorState state) {
        final int sheetSurface = nightMode ? DARK_SHEET : WHITE;
        final int sheetMuted = nightMode ? DARK_MUTED : MUTED;
        final EditText titleField = formField(getString(R.string.menu_bookmarks_field_title), state.title);
        final EditText urlField = formField(getString(R.string.menu_bookmarks_field_url), state.url);
        // Validation lands here instead of on EditText.setError: the platform bubble floats over
        // the field, hides the sheet header and never goes away when the user keeps typing.
        final TextView error = new TextView(this);
        error.setTextColor(Theme.danger(nightMode));
        error.setTextSize(12.5f);
        error.setPadding(dp(4), dp(6), dp(4), 0);
        error.setVisibility(View.GONE);

        final TextView folderLabel = new TextView(this);
        folderLabel.setTag(SHEET_TAG_PRIMARY);
        folderLabel.setText(getString(R.string.menu_bookmarks_field_folder, bookmarkFolders.path(state.folderId)));
        folderLabel.setTextColor(nightMode ? DARK_TEXT : TEXT);
        folderLabel.setTextSize(14.5f);
        folderLabel.setSingleLine(true);
        folderLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout folderRow = new LinearLayout(this);
        folderRow.setTag(SHEET_TAG_ROW);
        folderRow.setOrientation(LinearLayout.HORIZONTAL);
        folderRow.setGravity(Gravity.CENTER_VERTICAL);
        folderRow.setPadding(dp(6), 0, dp(10), 0);
        folderRow.setClickable(true);
        folderRow.setFocusable(true);
        BrowserIconView folderIcon = iconButton(BrowserIconView.STORAGE, getString(R.string.menu_bookmarks_folder_choose));
        folderIcon.setTag(SHEET_TAG_MUTED);
        folderIcon.setTintColor(sheetMuted);
        folderIcon.setClickable(false);
        folderRow.addView(folderIcon, new LinearLayout.LayoutParams(dp(38), dp(48)));
        folderRow.addView(folderLabel, new LinearLayout.LayoutParams(0, dp(48), 1f));
        BrowserIconView folderChevron = new BrowserIconView(this, BrowserIconView.CHEVRON);
        folderChevron.setTag(SHEET_TAG_MUTED);
        folderChevron.setTintColor(sheetMuted);
        folderChevron.setClickable(false);
        folderChevron.setFocusable(false);
        folderChevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        folderRow.addView(folderChevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
        folderRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                state.title = titleField.getText().toString();
                state.url = urlField.getText().toString();
                showBookmarkFolderPicker(state);
            }
        });

        TextView cancel = formButton(getString(R.string.chrome_action_cancel), false);
        final TextView save = formButton(getString(R.string.chrome_action_save), true);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        actionParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(cancel, actionParams);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        saveParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(save, saveParams);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(10), dp(2), dp(10), dp(6));
        form.addView(titleField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams urlParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        urlParams.setMargins(0, dp(8), 0, 0);
        form.addView(urlField, urlParams);
        form.addView(error, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        form.addView(folderRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        form.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Cancelling (button, header back or scrim tap) has to land back on the folder the editor
        // was opened from, not close the whole library layer (D-03).
        final Runnable cancelAction = new Runnable() {
            @Override public void run() { showBookmarkFolder(state.returnFolder); }
        };
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String normalized = normalizeConfiguredHomeUrl(urlField.getText().toString());
                if (normalized.length() == 0) { showFormError(error, getString(R.string.menu_bookmarks_error_invalid_url)); return; }
                String name = titleField.getText().toString().trim();
                if (name.length() == 0) name = hostOf(normalized);
                if (state.existing == null) {
                    BrowserDataStore.Bookmark added = dataStore.addBookmark(name, normalized);
                    if (added == null) { showFormError(error, getString(R.string.menu_bookmarks_error_duplicate)); return; }
                    bookmarkFolders.setParentForUrl(added.url, state.folderId);
                } else {
                    if (!dataStore.updateBookmark(state.existing.url, name, normalized)) {
                        showFormError(error, getString(R.string.menu_bookmarks_error_invalid_or_exists));
                        return;
                    }
                    bookmarkFolders.updateUrl(state.existing.url, normalized);
                    bookmarkFolders.setParentForUrl(normalized, state.folderId);
                }
                dismissOverlayForNavigation();
                // D-03: the home shortcut bar caches its render, so the list must not be shown with
                // a stale count behind it.
                refreshHomeAfterLibraryChange();
                showBookmarkFolder(state.folderId);
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });
        showFormSheet(state.existing == null ? getString(R.string.menu_bookmarks_new)
                        : getString(R.string.menu_bookmarks_edit),
                bookmarkFolders.path(state.folderId), form, cancelAction, cancelAction);
    }

    /** Inline validation line for a form sheet (replaces the floating platform error bubble). */
    private static void showFormError(TextView error, String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        error.announceForAccessibility(message);
    }

    /**
     * C-05: the folder picker is a choice sheet, so it shares the ✓ current-selection row language
     * with the other single-choice settings instead of opening a platform radio list.
     */
    private void showBookmarkFolderPicker(final BookmarkEditorState state) {
        final ArrayList<BookmarkFolderStore.Folder> folders = new ArrayList<BookmarkFolderStore.Folder>(bookmarkFolders.allFolders());
        Collections.sort(folders, new java.util.Comparator<BookmarkFolderStore.Folder>() {
            @Override public int compare(BookmarkFolderStore.Folder a, BookmarkFolderStore.Folder b) {
                return bookmarkFolders.path(a.id).compareToIgnoreCase(bookmarkFolders.path(b.id));
            }
        });
        String[] names = new String[folders.size() + 1];
        names[0] = getString(R.string.menu_bookmarks_all_with_home, getString(R.string.menu_bookmarks_all));
        int checked = 0;
        for (int i = 0; i < folders.size(); i++) {
            names[i + 1] = bookmarkFolders.path(folders.get(i).id);
            if (folders.get(i).id.equals(state.folderId)) checked = i + 1;
        }
        // Both exits return to the editor with the typed values intact; the picker is a leaf.
        final Runnable reopenEditor = new Runnable() {
            @Override public void run() { showBookmarkEditorSheet(state); }
        };
        showChoiceSheet(getString(R.string.downloads_directory_action_choose),
                getString(R.string.menu_bookmarks_folder_choose_subtitle), names, checked,
                reopenEditor, reopenEditor, new ChoiceHandler() {
            @Override public void onChoice(int index) {
                state.folderId = index == 0 ? BookmarkFolderStore.ROOT : folders.get(index - 1).id;
                showBookmarkEditorSheet(state);
            }
        });
    }

    /** One rounded input row of a form sheet; the platform EditText chrome would break the surface. */
    private EditText formField(String hint, String value) {
        EditText field = new EditText(this);
        field.setTag(SHEET_TAG_FIELD);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setText(value);
        field.setTextSize(15.5f);
        field.setTextColor(nightMode ? DARK_TEXT : TEXT);
        field.setHintTextColor(nightMode ? DARK_MUTED : MUTED);
        field.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 14));
        field.setPadding(dp(14), dp(11), dp(14), dp(11));
        return field;
    }

    /** Filled/outlined action button for a form sheet's bottom row. */
    private TextView formButton(String label, boolean primary) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(15f);
        button.setGravity(Gravity.CENTER);
        button.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        button.setClickable(true);
        button.setFocusable(true);
        if (primary) {
            button.setTag(SHEET_TAG_BUTTON);
            button.setTextColor(WHITE);
            button.setBackground(roundRect(nightMode ? DARK_ACCENT : BLUE, 14));
            button.setForeground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x2effffff), null, roundRect(Color.WHITE, 14)));
        } else {
            button.setTag(SHEET_TAG_BUTTON);
            button.setTextColor(nightMode ? DARK_TEXT : TEXT);
            button.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 14));
        }
        return button;
    }

    /**
     * Text-field sheet shell (C-05). {@link #showActionSheet} can only lay out rows, so a form needs
     * the same handle/header/drag/theme steps with a free content view; the panel hugs its content
     * because the form is short and a fixed height would waste the space the keyboard leaves.
     */
    private void showFormSheet(String title, String subtitle, View content,
                               final Runnable backAction, final Runnable dismissAction) {
        dismissOverlayForNavigation();
        // A form sheet covers the suggestion strip, so its rows must not stay tappable behind it.
        hideAddressSuggestions();
        final int sheetSurface = nightMode ? DARK_SHEET : WHITE;
        final int sheetText = nightMode ? DARK_TEXT : TEXT;
        final int sheetMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Theme.SCRIM_SHEET);
        overlay.setClickable(true);
        overlay.setContentDescription(getString(R.string.chrome_a11y_close_panel));
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setTag(SHEET_TAG_SURFACE);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(roundRect(sheetSurface, 20));
        panel.setPadding(dp(8), dp(7), dp(8), dp(8));
        panel.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });
        panel.setElevation(dp(12));

        View handle = new View(this);
        handle.setTag(SHEET_TAG_HANDLE);
        handle.setBackground(sheetHandleDrawable());
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(
                dp(Theme.SHEET_HANDLE_WIDTH_DP), dp(Theme.SHEET_HANDLE_HEIGHT_DP));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(handle, handleParams);
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        installSheetDrag(handle, panel);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(backAction == null ? dp(10) : 0, 0, dp(2), dp(2));
        if (backAction != null) {
            BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.chrome_action_back_one_level));
            back.setTintColor(sheetText);
            header.addView(back, new LinearLayout.LayoutParams(
                    dp(Theme.SHEET_HEADER_BUTTON_DP), dp(Theme.SHEET_HEADER_BUTTON_DP)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { navigateOverlayBack(); }
            });
        }
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(this);
        heading.setTag(SHEET_TAG_PRIMARY);
        heading.setText(title);
        heading.setTextColor(sheetText);
        heading.setTextSize(18f);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titles.addView(heading);
        if (subtitle != null && subtitle.length() > 0) {
            TextView sub = new TextView(this);
            sub.setTag(SHEET_TAG_MUTED);
            sub.setText(subtitle);
            sub.setTextColor(sheetMuted);
            sub.setTextSize(12f);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(2), 0, 0);
            titles.addView(sub);
        }
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.chrome_action_close));
        close.setTintColor(sheetText);
        header.addView(close, new LinearLayout.LayoutParams(
                dp(Theme.SHEET_HEADER_BUTTON_DP), dp(Theme.SHEET_HEADER_BUTTON_DP)));
        panel.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        installSheetDrag(header, panel);

        panel.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int safeTop = Math.max(0, systemInsetTop - rootFrame.getPaddingTop());
        int safeBottom = Math.max(0, systemInsetBottom - rootFrame.getPaddingBottom());
        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        panelParams.setMargins(dp(6), safeTop, dp(6), dp(6) + safeBottom);
        overlay.addView(panel, panelParams);
        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = panel;
        activeOverlaySheet = true;
        activeOverlayBackAction = backAction;
        activeOverlayDismissAction = dismissAction;
        overlayDismissInProgress = false;
        themeSheetTree(panel);
        Motion.showSheet(overlay, panel, reduceMotion());
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); }
        });
    }

    private void showBookmarkFolderEditor(final BookmarkFolderStore.Folder existing, final String parentId) {
        // C-05 收尾：文件夹编辑器原本是本 Activity 里最后一个平台对话框（CheckBox + 平台按钮），
        // 与书签编辑器/文件夹选择器的自绘 form sheet 语言不一致。这里改成同一个 showFormSheet，
        // 校验走行内 error 行（平台 setError 气泡会浮在 header 上且一直不消失）。
        final EditText name = formField(getString(R.string.menu_bookmarks_folder_field_name), existing == null ? "" : existing.name);
        final CheckBox home = new CheckBox(this);
        home.setTag(SHEET_TAG_ACCENT);
        home.setText(getString(R.string.menu_bookmarks_folder_show_on_home));
        home.setTextSize(14.5f);
        home.setTextColor(nightMode ? DARK_TEXT : TEXT);
        home.setButtonTintList(android.content.res.ColorStateList.valueOf(nightMode ? DARK_ACCENT : BLUE));
        home.setChecked(existing != null && existing.showOnHome);
        home.setPadding(dp(6), dp(10), dp(6), dp(4));
        final TextView error = new TextView(this);
        error.setTextColor(Theme.danger(nightMode));
        error.setTextSize(12.5f);
        error.setPadding(dp(4), dp(6), dp(4), 0);
        error.setVisibility(View.GONE);

        TextView cancel = formButton(getString(R.string.chrome_action_cancel), false);
        TextView save = formButton(getString(R.string.chrome_action_save), true);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        actionParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(cancel, actionParams);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, dp(46), 1f);
        saveParams.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(save, saveParams);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(10), dp(2), dp(10), dp(6));
        form.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams homeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        homeParams.setMargins(0, dp(8), 0, 0);
        form.addView(home, homeParams);
        form.addView(error, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        form.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 取消（按钮/header back/遮罩）都要回落到打开编辑器的那一层文件夹页，而不是整层关掉（D-03）。
        final Runnable backAction = new Runnable() {
            @Override public void run() { showBookmarkFolder(parentId); }
        };
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String title = name.getText().toString().trim();
                if (title.length() == 0) { showFormError(error, getString(R.string.menu_bookmarks_folder_error_name_required)); return; }
                boolean saved = existing == null
                        ? bookmarkFolders.create(title, parentId, home.isChecked()) != null
                        : bookmarkFolders.update(existing.id, title, existing.parentId, home.isChecked());
                if (!saved) { showFormError(error, getString(R.string.menu_bookmarks_folder_error_save_failed)); return; }
                dismissOverlayForNavigation();
                refreshHomeAfterLibraryChange();
                showBookmarkFolder(parentId);
            }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });
        showFormSheet(existing == null ? getString(R.string.menu_bookmarks_folder_new)
                        : getString(R.string.menu_bookmarks_folder_edit),
                bookmarkFolders.path(parentId), form, backAction, backAction);
    }

    private void showBookmarkFolderActions(final BookmarkFolderStore.Folder folder) {
        showActionSheet(folder.name, bookmarkFolders.path(folder.id),
                new String[] { getString(R.string.menu_bookmarks_folder_action_rename),
                        getString(R.string.menu_bookmarks_folder_action_delete) },
                new int[] { BrowserIconView.SETTINGS, BrowserIconView.CLOSE },
                new int[] { SHEET_ROW_NAVIGATE, SHEET_ROW_ACTION }, null,
                new Runnable() { @Override public void run() { showBookmarkFolder(folder.id); } },
                new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showBookmarkFolderEditor(folder, folder.parentId);
                        else confirmDeleteBookmarkFolder(folder, true);
                    }
                });
    }

    private void confirmDeleteBookmarkFolder(final BookmarkFolderStore.Folder folder, final boolean returnToActions) {
        if (folder == null || bookmarkFolders.folder(folder.id) == null) {
            toast(getString(R.string.menu_bookmarks_folder_missing));
            showBookmarkFolder(folder == null ? BookmarkFolderStore.ROOT : folder.parentId);
            return;
        }
        int nested = bookmarkFolders.descendantFolderCount(folder.id);
        int bookmarks = bookmarkFolders.bookmarkCountInTree(folder.id);
        StringBuilder message = new StringBuilder(
                getString(R.string.menu_bookmarks_folder_delete_intro, folder.name));
        if (nested > 0) message.append(getString(R.string.menu_bookmarks_folder_delete_nested, nested));
        if (bookmarks > 0) message.append(getString(R.string.menu_bookmarks_folder_delete_sites, bookmarks));
        message.append(getString(R.string.chrome_value_period));
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_bookmarks_folder_delete_title)).setMessage(message.toString())
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (!bookmarkFolders.remove(folder.id)) {
                            toast(getString(R.string.menu_bookmarks_folder_delete_failed));
                        } else {
                            refreshHomeAfterLibraryChange();
                            toast(getString(R.string.menu_bookmarks_folder_deleted));
                        }
                        showBookmarkFolder(folder.parentId);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (returnToActions) showBookmarkFolderActions(folder); else showBookmarkFolder(folder.id);
                    }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) {
                        if (returnToActions) showBookmarkFolderActions(folder); else showBookmarkFolder(folder.id);
                    }
                }).show();
    }

    private void refreshHomeAfterLibraryChange() {
        cachedHomeKey = "";
        renderedHomeKeys.clear();
        if (isHomeUrl(currentPageUrl)) showHome();
    }

    /**
     * Date-group heading for the history page: "今天/昨天/前天", then the weekday for the rest of the
     * current week, then "3月5日" ("2025年3月5日" for another year). Pinned to Chinese like
     * {@link #historyRelativeTime} — the platform medium date format rendered "Tue, Mar 3" here,
     * i.e. the group header was the only English run in an otherwise Chinese list (D6).
     */
    private String historyGroupLabel(long visitedAt, long now) {
        java.util.Calendar day = java.util.Calendar.getInstance();
        day.setTimeInMillis(now);
        day.set(java.util.Calendar.HOUR_OF_DAY, 0);
        day.set(java.util.Calendar.MINUTE, 0);
        day.set(java.util.Calendar.SECOND, 0);
        day.set(java.util.Calendar.MILLISECOND, 0);
        long todayStart = day.getTimeInMillis();
        day.add(java.util.Calendar.DAY_OF_YEAR, -1);
        long yesterdayStart = day.getTimeInMillis();
        day.add(java.util.Calendar.DAY_OF_YEAR, -1);
        long dayBeforeStart = day.getTimeInMillis();
        if (visitedAt >= todayStart) return getString(R.string.menu_history_group_today);
        if (visitedAt >= yesterdayStart) return getString(R.string.menu_history_group_yesterday);
        if (visitedAt >= dayBeforeStart) return getString(R.string.menu_history_group_day_before);
        java.util.Calendar stamp = java.util.Calendar.getInstance();
        stamp.setTimeInMillis(visitedAt);
        java.util.Calendar current = java.util.Calendar.getInstance();
        current.setTimeInMillis(now);
        boolean sameWeek = stamp.get(java.util.Calendar.WEEK_OF_YEAR)
                == current.get(java.util.Calendar.WEEK_OF_YEAR);
        if (sameWeek && stamp.get(java.util.Calendar.YEAR) == current.get(java.util.Calendar.YEAR))
            return new java.text.SimpleDateFormat(
                    getString(R.string.menu_history_date_pattern_weekday), Locale.getDefault())
                    .format(stamp.getTime());
        return stamp.get(java.util.Calendar.YEAR) == current.get(java.util.Calendar.YEAR)
                ? new java.text.SimpleDateFormat(
                        getString(R.string.menu_history_date_pattern_month_day), Locale.getDefault())
                        .format(stamp.getTime())
                : new java.text.SimpleDateFormat(
                        getString(R.string.menu_history_date_pattern_year_month_day), Locale.getDefault())
                        .format(stamp.getTime());
    }

    private void showHistoryList(final String query) {
        if (dataStore == null) return;
        dismissOverlayForNavigation();
        final int pageBackground = nightMode ? DARK_BACKGROUND : WHITE;
        final int cardBackground = nightMode ? DARK_CARD : WHITE;
        final int pageText = nightMode ? DARK_TEXT : TEXT;
        final int pageMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(pageBackground);
        overlay.setFocusableInTouchMode(true);
        // The page background only swallows stray taps; as a clickable view it appeared as an
        // unlabeled focus stop ahead of the real content (E-13).
        overlay.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(8) + overlayTopInset(), dp(14), dp(12));
        overlay.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.menu_offline_a11y_back));
        back.setTintColor(pageText);
        header.addView(back, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        // The count lives in its own muted label under the heading: "历史记录  最近 16 条 · 共
        // 16 条" in one bold run wrapped onto two lines and overlapped the search field (D-06).
        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setGravity(Gravity.CENTER_VERTICAL);
        final TextView title = new TextView(this);
        title.setText(getString(R.string.menu_history_title));
        title.setTextSize(20f);
        title.setTextColor(pageText);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleBlock.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView countLabel = new TextView(this);
        countLabel.setTextSize(12.5f);
        countLabel.setTextColor(pageMuted);
        countLabel.setSingleLine(true);
        countLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBlock.addView(countLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(titleBlock, new LinearLayout.LayoutParams(0, dp(54), 1f));
        BrowserIconView clear = iconButton(BrowserIconView.DELETE, getString(R.string.menu_history_clear_all));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.menu_offline_a11y_close));
        clear.setTintColor(pageText);
        close.setTintColor(pageText);
        header.addView(clear, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        header.addView(close, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        page.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        LinearLayout searchPill = new LinearLayout(this);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(dp(12), 0, dp(4), 0);
        searchPill.setBackground(roundRect(nightMode ? 0xff303337 : SURFACE, 20));
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setText(query == null ? "" : query);
        search.setHint(getString(R.string.menu_history_search_hint));
        search.setHintTextColor(pageMuted);
        search.setTextColor(pageText);
        search.setTextSize(14.5f);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(0, 0, dp(6), 0);
        searchPill.addView(search, new LinearLayout.LayoutParams(0, dp(Theme.ICON_TARGET_DP), 1f));
        BrowserIconView runSearch = iconButton(BrowserIconView.SEARCH, getString(R.string.menu_history_search_action));
        runSearch.setTintColor(pageText);
        searchPill.addView(runSearch, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(Theme.ICON_TARGET_DP));
        searchParams.setMargins(dp(2), 0, dp(2), dp(10));
        page.addView(searchPill, searchParams);

        final ArrayList<Object> rows = new ArrayList<Object>();
        final BaseAdapter[] adapterHolder = new BaseAdapter[1];
        final String[] activeQuery = new String[] { query == null ? "" : query.trim() };
        // How many history entries the page actually holds (section headers excluded), and where
        // the list sat before a row sheet pushed the page off screen (D-05/D-06).
        final int[] loadedCount = new int[] { 0 };
        final int[] savedScroll = new int[] { -1, 0 };
        final boolean[] savedSearchFocus = new boolean[] { false };
        // `list` and the row hooks are created below the local row class that uses them (bind()
        // only dereferences them from a click), so they are handed over through one-cell holders.
        final ListView[] listHolder = new ListView[1];
        final HistoryRowOps[] rowOpsHolder = new HistoryRowOps[1];
        final FrameLayout body = new FrameLayout(this);
        final TextView empty = new TextView(this);
        empty.setTextColor(pageMuted);
        empty.setTextSize(14f);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));

        final class HistoryRow {
            final LinearLayout root;
            final TextView primary;
            final TextView secondary;
            final BrowserIconView more;

            HistoryRow() {
                root = new LinearLayout(MainActivity.this);
                root.setOrientation(LinearLayout.HORIZONTAL);
                root.setGravity(Gravity.CENTER_VERTICAL);
                root.setPadding(dp(16), dp(7), dp(7), dp(7));
                root.setElevation(dp(1));
                root.setClickable(true);
                LinearLayout labels = new LinearLayout(MainActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(Gravity.CENTER_VERTICAL);
                primary = new TextView(MainActivity.this);
                primary.setTextColor(pageText);
                primary.setTextSize(15.5f);
                primary.setSingleLine(true);
                primary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                secondary = new TextView(MainActivity.this);
                secondary.setTextColor(pageMuted);
                secondary.setTextSize(12.5f);
                secondary.setSingleLine(true);
                secondary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(primary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));
                labels.addView(secondary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(23)));
                root.addView(labels, new LinearLayout.LayoutParams(0, dp(58), 1f));
                more = iconButton(BrowserIconView.MENU, getString(R.string.menu_history_actions));
                more.setTintColor(pageText);
                more.setFocusable(false);
                root.addView(more, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
            }

            void bind(final BrowserDataStore.HistoryItem item) {
                root.setBackground(roundRect(cardBackground, 18));
                primary.setText(item.title);
                String relative = historyRelativeTime(item.visitedAt, System.currentTimeMillis());
                String visits = item.visits > 1 ? getString(R.string.menu_history_visits_suffix, item.visits) : "";
                secondary.setText(hostOf(item.url) + " · " + relative + visits);
                root.setContentDescription(item.title + "，" + hostOf(item.url));
                root.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        dismissOverlayForNavigation();
                        loadInput(item.url);
                    }
                });
                more.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        // Remember where the page was before its row sheet takes the screen; the
                        // page is re-attached unchanged afterwards instead of being rebuilt.
                        savedScroll[0] = listHolder[0] == null ? 0 : listHolder[0].getFirstVisiblePosition();
                        View firstRow = listHolder[0] == null ? null : listHolder[0].getChildAt(0);
                        savedScroll[1] = firstRow == null ? 0 : firstRow.getTop();
                        savedSearchFocus[0] = search.hasFocus();
                        showHistoryItemActions(item, activeQuery[0], rowOpsHolder[0]);
                    }
                });
            }
        }

        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int position) {
                // Bounds-checked together with the accessors below: after an in-place delete the
                // framework can still ask for one stale position per frame (see rebindList).
                return position >= 0 && position < rows.size() ? rows.get(position) : null;
            }
            @Override public long getItemId(int position) { return position; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int position) {
                return position >= 0 && position < rows.size() && rows.get(position) instanceof String ? 0 : 1;
            }
            @Override public boolean isEnabled(int position) {
                // ListView.dispatchDraw() asks this for every cached child while drawing dividers,
                // using the item count reported by notifyDataSetChanged(); the children of the
                // longer, pre-delete list are still in place for that one frame. Answer "not
                // selectable" instead of throwing out of a draw (P0 history-delete crash).
                return position >= 0 && position < rows.size() && !(rows.get(position) instanceof String);
            }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                if (position < 0 || position >= rows.size()) {
                    // Same stale window: a gone, non-recycled stand-in keeps this frame empty and
                    // cannot leak a real row's text into a position that no longer exists.
                    TextView placeholder = new TextView(MainActivity.this);
                    placeholder.setVisibility(View.GONE);
                    return placeholder;
                }
                Object value = rows.get(position);
                if (value instanceof String) {
                    TextView section = convertView instanceof TextView ? (TextView) convertView : new TextView(MainActivity.this);
                    section.setText((String) value);
                    section.setTextColor(BLUE);
                    section.setTextSize(12f);
                    section.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    section.setGravity(Gravity.BOTTOM | Gravity.START);
                    section.setPadding(dp(8), 0, dp(8), dp(7));
                    return section;
                }
                HistoryRow row;
                if (convertView == null || !(convertView.getTag() instanceof HistoryRow)) {
                    row = new HistoryRow();
                    row.root.setTag(row);
                    convertView = row.root;
                } else row = (HistoryRow) convertView.getTag();
                row.bind((BrowserDataStore.HistoryItem) value);
                return convertView;
            }
        };
        adapterHolder[0] = adapter;
        ListView list = new ListView(this);
        listHolder[0] = list;
        list.setAdapter(adapter);
        list.setBackgroundColor(Color.TRANSPARENT);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(9));
        list.setPadding(0, 0, 0, dp(20));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        body.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Title and empty state are derived from the rows themselves, so an in-place delete keeps
        // the header honest without touching the rest of the page (D-05/D-06).
        final Runnable syncChrome = new Runnable() {
            @Override public void run() {
                boolean searching = activeQuery[0].length() > 0;
                // recentHistory() is capped at 200 entries, so the header names the loaded window
                // next to the real total instead of showing a count the list cannot match (D-06).
                countLabel.setText(searching
                        ? getString(R.string.menu_history_count_search, loadedCount[0])
                        : getString(R.string.menu_history_count_window, loadedCount[0],
                                dataStore.historyCount()));
                empty.setText(searching ? getString(R.string.menu_history_empty_search)
                        : getString(R.string.menu_history_empty));
                empty.setVisibility(loadedCount[0] == 0 ? View.VISIBLE : View.GONE);
            }
        };

        // Re-attaches the page that is already built. Rebuilding it (the old behaviour) replayed
        // the page animation, dropped the search focus and jumped the list back to the top (D-05).
        final Runnable resumePage = new Runnable() {
            @Override public void run() {
                if (activityDestroyed) return;
                if (overlay.getParent() instanceof ViewGroup) ((ViewGroup) overlay.getParent()).removeView(overlay);
                rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                setBackgroundAccessibilityHidden(true);
                activeOverlay = overlay;
                activeOverlayPanel = page;
                activeOverlaySheet = false;
                activeOverlayBackAction = new Runnable() {
                    @Override public void run() { showBrowserLibrary(); }
                };
                activeOverlayDismissAction = null;
                overlay.setAlpha(1f);
                if (savedSearchFocus[0]) search.requestFocus();
                if (savedScroll[0] >= 0) {
                    final int restorePosition = Math.min(savedScroll[0], Math.max(0, rows.size() - 1));
                    final int restoreTop = savedScroll[1];
                    list.post(new Runnable() {
                        @Override public void run() {
                            if (activeOverlay == overlay) list.setSelectionFromTop(restorePosition, restoreTop);
                        }
                    });
                }
            }
        };
        final Runnable clearRows = new Runnable() {
            @Override public void run() {
                rows.clear();
                loadedCount[0] = 0;
                syncChrome.run();
                rebindList(listHolder[0], adapterHolder[0], 0, 0);
            }
        };
        final HistoryRowOps rowOps = new HistoryRowOps() {
            @Override public void resume() { resumePage.run(); }

            @Override public void removeEntry(BrowserDataStore.HistoryItem item) {
                int index = -1;
                for (int i = 0; i < rows.size(); i++) {
                    if (rows.get(i) == item) { index = i; break; }
                }
                if (index < 0) return;
                rows.remove(index);
                loadedCount[0] = Math.max(0, loadedCount[0] - 1);
                // A date header whose last entry just went away would otherwise stay behind.
                if (index >= rows.size() || rows.get(index) instanceof String) {
                    if (index > 0 && rows.get(index - 1) instanceof String) rows.remove(index - 1);
                }
                if (loadedCount[0] == 0) rows.clear();
                syncChrome.run();
                // Keep the row the user was looking at where it was (D-05); the anchor was taken
                // when the row's action sheet opened.
                rebindList(listHolder[0], adapterHolder[0],
                        Math.max(0, savedScroll[0]), savedScroll[1]);
            }
        };
        rowOpsHolder[0] = rowOps;

        final Runnable rebuild = new Runnable() {
            @Override public void run() {
                rows.clear();
                List<BrowserDataStore.HistoryItem> items = dataStore.recentHistory(200, activeQuery[0]);
                long now = System.currentTimeMillis();
                String lastSection = "";
                for (BrowserDataStore.HistoryItem item : items) {
                    String section = historyGroupLabel(item.visitedAt, now);
                    if (!section.equals(lastSection)) {
                        rows.add(section);
                        lastSection = section;
                    }
                    rows.add(item);
                }
                loadedCount[0] = items.size();
                syncChrome.run();
                // A search can shrink the row list too, so it gets the same treatment as a delete.
                rebindList(listHolder[0], adapterHolder[0], 0, 0);
            }
        };
        rebuild.run();

        View.OnClickListener searchAction = new View.OnClickListener() {
            @Override public void onClick(View view) {
                activeQuery[0] = search.getText().toString().trim();
                rebuild.run();
                hideKeyboard();
                search.clearFocus();
            }
        };
        runSearch.setOnClickListener(searchAction);
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView view, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                        (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    activeQuery[0] = search.getText().toString().trim();
                    rebuild.run();
                    hideKeyboard();
                    search.clearFocus();
                    return true;
                }
                return false;
            }
        });
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { navigateOverlayBack(); }
        });
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (dataStore.historyCount() == 0) { toast(getString(R.string.menu_history_toast_already_empty)); return; }
                confirmClearHistory(clearRows);
            }
        });

        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = page;
        activeOverlaySheet = false;
        activeOverlayBackAction = new Runnable() {
            @Override public void run() { showBrowserLibrary(); }
        };
        activeOverlayDismissAction = null;
        Motion.showPage(overlay, page, reduceMotion());
    }

    /**
     * A ListView keeps the children of its last layout pass together with the adapter position
     * each one came from, and {@link ListView#dispatchDraw} asks {@code isEnabled()} for every one
     * of them while drawing dividers. {@code notifyDataSetChanged()} only updates the item count,
     * so for that frame the cached children still describe the longer, pre-delete list and the
     * divider loop indexes one row past its end — that is how deleting a history entry crashed the
     * app (P0). Re-attaching the adapter drops the cached children synchronously, so no draw can
     * reach a removed row; the scroll anchor is applied right away so an in-place update still
     * leaves the page where it was (D-05).
     */
    private void rebindList(ListView list, BaseAdapter adapter, int anchorPosition, int anchorTop) {
        if (list == null || adapter == null) return;
        list.setAdapter(adapter);
        list.setSelectionFromTop(Math.max(0, Math.min(anchorPosition, adapter.getCount() - 1)), anchorTop);
    }

    /**
     * Row-level hooks a history row keeps after its action sheet closes (D-05): the page is
     * re-attached as it was, and a deleted entry leaves the adapter in place instead of asking
     * for a rebuild of the whole overlay.
     */
    private interface HistoryRowOps {
        void resume();

        void removeEntry(BrowserDataStore.HistoryItem item);
    }

    /**
     * Row time in Chinese. The app ships one Chinese UI, but {@code DateUtils.getRelativeTimeSpanString}
     * follows the system locale: on this en-US AVD it printed "2 days ago" / "Oct 29, 2026" inside an
     * otherwise Chinese list (D6), and the same leak would hit any user whose phone is not zh. Same
     * buckets as DateUtils, pinned to Chinese.
     */
    private String historyRelativeTime(long visitedAt, long now) {
        long minutes = Math.max(0L, now - visitedAt) / 60000L;
        if (minutes < 1L) return getString(R.string.menu_history_relative_just_now);
        if (minutes < 60L) return getString(R.string.menu_history_relative_minutes, minutes);
        long hours = minutes / 60L;
        if (hours < 24L) return getString(R.string.menu_history_relative_hours, hours);
        long days = hours / 24L;
        if (days == 1L) return getString(R.string.menu_history_group_yesterday);
        if (days == 2L) return getString(R.string.menu_history_group_day_before);
        if (days < 7L) return getString(R.string.menu_history_relative_days, days);
        java.util.Calendar then = java.util.Calendar.getInstance();
        then.setTimeInMillis(visitedAt);
        java.util.Calendar today = java.util.Calendar.getInstance();
        today.setTimeInMillis(now);
        // Cross-year rows keep the year: the group header says "2025年11月3日", a bare "11月3日" row would
        // read as this year (V1a P2-1).
        String pattern = getString(then.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR)
                ? R.string.menu_history_date_pattern_month_day
                : R.string.menu_history_date_pattern_year_month_day);
        return new java.text.SimpleDateFormat(pattern, Locale.getDefault())
                .format(new java.util.Date(visitedAt));
    }

    private void showHistoryItemActions(final BrowserDataStore.HistoryItem item, final String query,
                                        final HistoryRowOps rowOps) {
        String relative = historyRelativeTime(item.visitedAt, System.currentTimeMillis());
        // Back (in the sheet or on the hardware key) and a dismissed scrim both land back on the
        // page, which is still mounted — reaching for showHistoryList() here was what rebuilt it.
        final Runnable returnToPage = rowOps == null ? null : new Runnable() {
            @Override public void run() { rowOps.resume(); }
        };
        showActionSheet(item.title, hostOf(item.url) + " · " + relative,
                new String[] { getString(R.string.menu_history_action_open),
                        getString(R.string.menu_action_open_new_tab),
                        getString(R.string.menu_history_action_copy),
                        getString(R.string.menu_history_action_delete) },
                new int[] { BrowserIconView.SEARCH, BrowserIconView.PLUS,
                        BrowserIconView.SHARE, BrowserIconView.DELETE },
                new int[] { SHEET_ROW_ACTION, SHEET_ROW_ACTION, SHEET_ROW_ACTION, SHEET_ROW_ACTION },
                null, returnToPage, returnToPage, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) loadInput(item.url);
                        else if (which == 1) openUrlInNewTab(item.url, true);
                        else if (which == 2) {
                            ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (manager != null) manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.menu_history_clip_label), item.url));
                            toast(getString(R.string.chrome_toast_url_copied));
                            if (rowOps != null) rowOps.resume();
                            else showHistoryList(query);
                        } else {
                            // Delete the row the user picked, not every visit of the same URL.
                            dataStore.removeHistoryEntry(item.url, item.visitedAt);
                            toast(getString(R.string.menu_history_toast_deleted));
                            if (rowOps != null) {
                                rowOps.removeEntry(item);
                                rowOps.resume();
                            } else showHistoryList(query);
                        }
                    }
                });
    }

    private void confirmClearHistory() {
        confirmClearHistory(null);
    }

    private void confirmClearHistory(final Runnable returnAction) {
        SettingsDialogReturn back = new SettingsDialogReturn(returnAction);
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_history_clear_title)).setMessage(getString(R.string.menu_history_clear_message))
                .setPositiveButton(getString(R.string.menu_history_clear_action), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        dataStore.clearHistory();
                        webView.clearHistory();
                        clearConnectionHints();
                        toast(getString(R.string.menu_history_cleared));
                        continueSettingsPanel(returnAction);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void beginBackupExport() {
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "Median-bookmarks.json");
            startActivityForResult(intent, BACKUP_EXPORT_REQUEST);
        } catch (Exception e) { toast(getString(R.string.chrome_toast_no_file_saver)); }
    }

    private void beginBackupImport() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                    "application/json", "text/html", "application/xhtml+xml",
                    "application/x-netscape-bookmark", "text/plain"
            });
            startActivityForResult(intent, BACKUP_IMPORT_REQUEST);
        } catch (Exception e) { toast(getString(R.string.chrome_toast_no_file_picker)); }
    }

    private void beginFullBackupExport() {
        persistSession();
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "Median-encrypted-backup.json");
            startActivityForResult(intent, FULL_BACKUP_EXPORT_REQUEST);
        } catch (Exception e) { toast(getString(R.string.chrome_toast_no_file_saver)); }
    }

    private void beginFullBackupImport() {
        if (filterUpdateInProgress || scriptDownloadInProgress) { toast(getString(R.string.menu_backup_toast_tasks_running)); return; }
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            startActivityForResult(intent, FULL_BACKUP_IMPORT_REQUEST);
        } catch (Exception e) { toast(getString(R.string.chrome_toast_no_file_picker)); }
    }

    private void showSiteSettings() {
        final String host = currentHost();
        if (host.length() == 0) { toast(unavailableText(currentPageUrl)); return; }
        final SiteSettingsStore.SiteSettings settings = siteSettingsStore.forHost(host);
        String[] items = new String[] {
                getString(R.string.settings_site_row_compatibility),
                getString(R.string.settings_site_row_content),
                getString(R.string.settings_site_row_permissions),
                getString(R.string.settings_site_row_display),
                getString(R.string.settings_site_action_reset),
                getString(R.string.settings_site_action_clear_data)
        };
        int[] icons = new int[] { BrowserIconView.SPEED, BrowserIconView.SHIELD,
                BrowserIconView.KEY, BrowserIconView.APPEARANCE, BrowserIconView.RELOAD, BrowserIconView.CLOSE };
        int[] kinds = new int[] {
                settings.compatibilityMode() ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                SHEET_ROW_ACTION, SHEET_ROW_ACTION
        };
        showActionSheet(getString(R.string.settings_site_title), getString(R.string.settings_site_subtitle, host), items, icons,
                kinds, null, new Runnable() {
                    @Override public void run() { showPrivacyDataSettings(); }
                }, new SheetHandler() {
            @Override public void onItem(int which) {
                if (!host.equalsIgnoreCase(currentHost())) {
                    dismissOverlayForNavigation();
                    toast(getString(R.string.menu_site_page_changed));
                    return;
                }
                if (which == 0) {
                    toggleCompatibilityMode(host, settings);
                    postAfterUiTransition(new Runnable() {
                        @Override public void run() { showSiteSettings(); }
                    });
                }
                else if (which == 1) showSiteContentSettings(host);
                else if (which == 2) showSitePermissionSettings(host);
                else if (which == 3) showSiteDisplaySettings(host);
                else if (which == 4) confirmResetSiteSettings(host);
                else confirmClearCurrentSiteData();
            }
        });
    }

    /**
     * B-14: resetting a site throws away every per-site choice at once and cannot be undone, so it
     * asks first — same "irreversible action needs a confirmation" rule as delete/clear.
     */
    private void confirmResetSiteSettings(final String host) {
        final Runnable returnHere = new Runnable() {
            @Override public void run() { showSiteSettings(); }
        };
        SettingsDialogReturn back = new SettingsDialogReturn(returnHere);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_site_reset_title))
                .setMessage(getString(R.string.menu_site_reset_message, host))
                .setPositiveButton(getString(R.string.chrome_action_reset), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (!host.equalsIgnoreCase(currentHost())) {
                            toast(getString(R.string.menu_site_page_changed));
                            return;
                        }
                        siteSettingsStore.clear(host);
                        adBlockActiveByView.clear();
                        applySiteSettings(webView, host);
                        reloadWebView(webView);
                        toast(getString(R.string.menu_site_reset_done));
                        // The panel behind the dialog still shows the old values; rebuild it.
                        continueSettingsPanel(returnHere);
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), back)
                .setOnCancelListener(back)
                .show();
    }

    private void showSiteContentSettings(final String host) {
        final SiteSettingsStore.SiteSettings settings = siteSettingsStore.forHost(host);
        String[] items = new String[] {
                getString(R.string.settings_site_item_javascript, triStateLabel(settings.get(SiteSettingsStore.JAVASCRIPT), getString(R.string.settings_site_value_follow_global))),
                getString(R.string.settings_site_item_images, triStateLabel(settings.get(SiteSettingsStore.IMAGES), getString(R.string.settings_site_value_follow_global))),
                getString(R.string.settings_site_item_third_party_cookie, triStateLabel(settings.get(SiteSettingsStore.THIRD_PARTY_COOKIES), getString(R.string.settings_site_value_follow_global))),
                getString(R.string.settings_site_item_popups, triStateLabel(settings.get(SiteSettingsStore.POPUPS), getString(R.string.settings_site_value_user_trigger))),
                getString(R.string.settings_site_item_autoplay, triStateLabel(settings.get(SiteSettingsStore.AUTOPLAY), getString(R.string.settings_site_value_needs_user))),
                getString(R.string.settings_site_item_tracking, triStateLabel(settings.get(SiteSettingsStore.TRACKING_PROTECTION),
                        cleanTrackingParameters ? getString(R.string.settings_site_value_follow_global_on) : getString(R.string.settings_site_value_follow_global_off)))
        };
        int[] icons = new int[] { BrowserIconView.SCRIPT, BrowserIconView.INFO, BrowserIconView.COOKIE,
                BrowserIconView.SHIELD, BrowserIconView.SPEED, BrowserIconView.CLEAN };
        int[] kinds = actionKinds(items.length);
        showActionSheet(getString(R.string.settings_site_content_title), getString(R.string.settings_site_content_subtitle, host), items, icons,
                kinds, null, new Runnable() {
                    @Override public void run() { showSiteSettings(); }
                }, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (!host.equalsIgnoreCase(currentHost())) {
                            dismissOverlayForNavigation();
                            toast(getString(R.string.menu_site_page_changed));
                            return;
                        }
                        int key = which == 0 ? SiteSettingsStore.JAVASCRIPT :
                                which == 1 ? SiteSettingsStore.IMAGES :
                                which == 2 ? SiteSettingsStore.THIRD_PARTY_COOKIES :
                                which == 3 ? SiteSettingsStore.POPUPS :
                                which == 4 ? SiteSettingsStore.AUTOPLAY : SiteSettingsStore.TRACKING_PROTECTION;
                        settings.set(key, nextTriState(settings.get(key)));
                        saveSiteSettingsAndReturn(host, settings, new Runnable() {
                            @Override public void run() { showSiteContentSettings(host); }
                        });
                    }
                });
    }

    private void showSitePermissionSettings(final String host) {
        final SiteSettingsStore.SiteSettings settings = siteSettingsStore.forHost(host);
        String[] items = new String[] {
                getString(R.string.settings_site_permission_location, triStateLabel(settings.get(SiteSettingsStore.LOCATION), getString(R.string.settings_site_value_ask_always))),
                getString(R.string.settings_site_permission_camera, triStateLabel(settings.get(SiteSettingsStore.CAMERA), getString(R.string.settings_site_value_ask_always))),
                getString(R.string.settings_site_permission_microphone, triStateLabel(settings.get(SiteSettingsStore.MICROPHONE), getString(R.string.settings_site_value_ask_always)))
        };
        int[] icons = new int[] { BrowserIconView.SHIELD, BrowserIconView.SHIELD, BrowserIconView.SHIELD };
        showActionSheet(getString(R.string.settings_site_permissions_title), getString(R.string.settings_site_permissions_subtitle, host), items, icons,
                actionKinds(items.length), null, new Runnable() {
                    @Override public void run() { showSiteSettings(); }
                }, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (!host.equalsIgnoreCase(currentHost())) {
                            dismissOverlayForNavigation();
                            toast(getString(R.string.menu_site_page_changed));
                            return;
                        }
                        int key = which == 0 ? SiteSettingsStore.LOCATION :
                                which == 1 ? SiteSettingsStore.CAMERA : SiteSettingsStore.MICROPHONE;
                        settings.set(key, nextTriState(settings.get(key)));
                        saveSiteSettingsAndReturn(host, settings, new Runnable() {
                            @Override public void run() { showSitePermissionSettings(host); }
                        });
                    }
                });
    }

    private void showSiteDisplaySettings(final String host) {
        final SiteSettingsStore.SiteSettings settings = siteSettingsStore.forHost(host);
        String[] items = new String[] {
                getString(R.string.settings_site_display_desktop, triStateLabel(settings.get(SiteSettingsStore.DESKTOP), getString(R.string.settings_site_value_follow_global))),
                getString(R.string.settings_site_display_dark, triStateLabel(settings.get(SiteSettingsStore.DARK), getString(R.string.settings_site_value_follow_global))),
                getString(R.string.settings_site_display_text_zoom, settings.textZoom())
        };
        int[] icons = new int[] { BrowserIconView.DESKTOP, BrowserIconView.APPEARANCE, BrowserIconView.SEARCH };
        showActionSheet(getString(R.string.settings_site_display_title), host, items, icons, actionKinds(items.length), null,
                new Runnable() {
                    @Override public void run() { showSiteSettings(); }
                }, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (!host.equalsIgnoreCase(currentHost())) {
                            dismissOverlayForNavigation();
                            toast(getString(R.string.menu_site_page_changed));
                            return;
                        }
                        if (which < 2) {
                            int key = which == 0 ? SiteSettingsStore.DESKTOP : SiteSettingsStore.DARK;
                            settings.set(key, nextTriState(settings.get(key)));
                        }
                        else {
                            showTextZoomDialog(host, settings, new Runnable() {
                                @Override public void run() { showSiteDisplaySettings(host); }
                            });
                            return;
                        }
                        if (which == 1) {
                            siteSettingsStore.save(host, settings);
                            appliedSiteSettings.remove(webView);
                            applySiteSettings(webView, host);
                            postAfterUiTransition(new Runnable() {
                                @Override public void run() { showSiteDisplaySettings(host); }
                            });
                            return;
                        }
                        saveSiteSettingsAndReturn(host, settings, new Runnable() {
                            @Override public void run() { showSiteDisplaySettings(host); }
                        });
                    }
                });
    }

    private static int[] actionKinds(int count) {
        int[] result = new int[Math.max(0, count)];
        java.util.Arrays.fill(result, SHEET_ROW_ACTION);
        return result;
    }

    private void saveSiteSettingsAndReturn(String host, SiteSettingsStore.SiteSettings settings,
                                           Runnable returnAction) {
        if (!host.equalsIgnoreCase(currentHost())) {
            toast(getString(R.string.menu_site_page_changed));
            return;
        }
        siteSettingsStore.save(host, settings);
        adBlockActiveByView.clear();
        applySiteSettings(webView, host);
        reloadWebView(webView);
        postAfterUiTransition(returnAction);
    }


    private void toggleCompatibilityMode(String host, SiteSettingsStore.SiteSettings settings) {
        if (host == null || host.length() == 0 || settings == null) return;
        if (settings.compatibilityMode()) {
            settings.compatibilityMode(false);
            siteSettingsStore.save(host, settings);
            adBlockActiveByView.clear();
            applySiteSettings(webView, host);
            reloadWebView(webView);
            toast(getString(R.string.settings_site_toast_compatibility_off));
            return;
        }
        enableCompatibilityForHost(host, true);
    }

    private void enableCompatibilityForHost(String host, boolean reload) {
        if (host == null || host.length() == 0 || siteSettingsStore == null) return;
        SiteSettingsStore.SiteSettings settings = siteSettingsStore.forHost(host);
        settings.compatibilityMode(true);
        siteSettingsStore.save(host, settings);
        adBlockActiveByView.clear();
        if (webView != null) applySiteSettings(webView, host);
        if (reload && webView != null) reloadWebView(webView);
        toast(getString(R.string.settings_site_toast_compatibility_on));
    }

    private static boolean compatibilityRelevantError(int errorCode) {
        return errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ||
                errorCode == WebViewClient.ERROR_REDIRECT_LOOP ||
                errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME ||
                errorCode == WebViewClient.ERROR_UNKNOWN;
    }

    private void maybeOfferCompatibilityMode(final String failedUrl, String reason) {
        if (isFinishing() || !activityResumed || compatibilityDialogShowing ||
                failedUrl == null || failedUrl.length() == 0 || !isNetworkPage(failedUrl)) return;
        final String host = hostOf(failedUrl);
        if (host.length() == 0 || siteSettingsStore == null) return;
        SiteSettingsStore.SiteSettings existing = siteSettingsStore.forHost(host);
        if (existing.compatibilityMode()) return;
        long now = SystemClock.uptimeMillis();
        if (host.equals(lastCompatibilityOfferHost) && now - lastCompatibilityOfferAt < 15000L) return;
        lastCompatibilityOfferHost = host;
        lastCompatibilityOfferAt = now;
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.settings_site_compat_title))
                .setMessage(getString(R.string.settings_site_compat_message, reason, host))
                .setPositiveButton(getString(R.string.settings_site_compat_retry), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        enableCompatibilityForHost(host, false);
                        if (webView != null) loadNetworkUrl(webView, failedUrl);
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), null);
        if (failedUrl.regionMatches(true, 0, "https://", 0, 8)) {
            builder.setNeutralButton(getString(R.string.settings_site_compat_http_retry), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    enableCompatibilityForHost(host, false);
                    if (webView != null) loadNetworkUrl(webView, "http://" + failedUrl.substring(8));
                }
            });
        }
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dialog) { compatibilityDialogShowing = false; }
        });
        compatibilityDialogShowing = true;
        dialog.show();
    }

    private void showTextZoomDialog(final String host, final SiteSettingsStore.SiteSettings settings,
                                    final Runnable returnAction) {
        final int[] values = new int[] { 80, 90, 100, 110, 125, 150, 175, 200 };
        String[] labels = new String[values.length];
        int checked = 2;
        for (int i = 0; i < values.length; i++) { labels[i] = values[i] + "%"; if (values[i] == settings.textZoom()) checked = i; }
        showChoiceSheet(getString(R.string.settings_site_text_zoom_title), getString(R.string.settings_site_text_zoom_subtitle, host), labels, checked,
                new Runnable() {
                    @Override public void run() { continueSettingsPanel(returnAction); }
                }, new ChoiceHandler() {
            @Override public void onChoice(int which) {
                if (!host.equalsIgnoreCase(currentHost())) {
                    toast(getString(R.string.menu_site_page_changed));
                    continueSettingsPanel(returnAction);
                    return;
                }
                settings.textZoom(values[which]);
                siteSettingsStore.save(host, settings);
                applySiteSettings(webView, host);
                reloadWebView(webView);
                continueSettingsPanel(returnAction);
            }
        });
    }

    private void confirmClearCurrentSiteData() {
        final String url = currentPageUrl;
        final String host = currentHost();
        if (url == null || host.length() == 0) return;
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showSiteSettings(); }
        });
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_site_clear_data_title)).setMessage(getString(R.string.menu_site_clear_data_message, host))
                .setPositiveButton(getString(R.string.chrome_action_clear), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        CookieManager cookies = CookieManager.getInstance();
                        String raw = cookies.getCookie(url);
                        if (raw != null) {
                            String[] pairs = raw.split(";");
                            for (String pair : pairs) {
                                int equals = pair.indexOf('=');
                                String name = (equals < 0 ? pair : pair.substring(0, equals)).trim();
                                if (name.length() > 0) {
                                    String expired = name + "=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/";
                                    cookies.setCookie(url, expired);
                                    cookies.setCookie(url, expired + "; Secure");
                                    String domain = host;
                                    while (domain.indexOf('.') > 0) {
                                        cookies.setCookie(url, expired + "; Domain=" + domain);
                                        cookies.setCookie(url, expired + "; Domain=." + domain);
                                        cookies.setCookie(url, expired + "; Secure; Domain=." + domain);
                                        domain = domain.substring(domain.indexOf('.') + 1);
                                    }
                                }
                            }
                            cookies.flush();
                        }
                        Uri uri = null;
                        try { uri = Uri.parse(url); } catch (RuntimeException e) {
                            if (BuildConfig.DEBUG) Log.w(TAG, "解析待清理站点地址失败", e);
                        }
                        if (uri != null) {
                            String origin = uri.getScheme() + "://" + uri.getAuthority();
                            android.webkit.WebStorage.getInstance().deleteOrigin(origin);
                            android.webkit.GeolocationPermissions.getInstance().clear(origin);
                        }
                        if (webView != null && host.equalsIgnoreCase(currentHost())) reloadWebView(webView);
                        toast(getString(R.string.menu_site_clear_data_done));
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private void startQrScan() {
        if (!requireStartupReady()) return;
        dismissOverlayForNavigation();
        showQrScannerPage();
    }

    /**
     * Renders the local error page for a failed main-frame navigation. The WebView keeps the
     * failed URL for retry, while the address bar still shows what the user tried to open.
     */
    private void showErrorPage(WebView source, String failedUrl, int errorCode, String description,
                               boolean sslFailure) {
        if (source == null || failedUrl == null || failedUrl.length() == 0) return;
        if (isErrorUrl(failedUrl) || isInternalBrowserUrl(failedUrl)) return;
        errorViews.add(source);
        errorUrls.put(source, failedUrl);
        errorSlotUrls.put(source, ErrorPageUrlSync.withFailure(
                errorSlotUrls.get(source), historyIndex(source), failedUrl));
        errorPages.put(source, new ErrorPageState(errorCode, description, sslFailure));
        lastFailedUrl = failedUrl;
        prepareHomeDestination(source);
        currentPageUrl = ERROR_URL;
        currentPageHost = hostOf(failedUrl);
        pageHosts.put(source, currentPageHost);
        trustedHomeViews.remove(source);
        customHomeViews.remove(source);
        homeDocGens.remove(source);
        qrScannerViews.remove(source);
        renderedHomeKeys.remove(source);
        source.loadDataWithBaseURL(ERROR_URL,
                ErrorPage.html(errorToken(), nightMode, failedUrl, errorCode, description, sslFailure),
                "text/html", "UTF-8", ERROR_URL);
        // The failed request never reports 100%, so the progress state has to be settled here,
        // otherwise the chrome keeps offering "stop" for a page that is already finished.
        renderedProgress = 100;
        syncRefreshButton();
        updateCurrentTab(ERROR_URL, sslFailure ? getString(R.string.chrome_value_insecure_connection)
                : getString(R.string.chrome_value_page_failed));
        requestChromeUpdate();
        updateAddressBar();
    }

    /**
     * A-05b: System WebView drops the base URL when a {@code loadDataWithBaseURL} document is restored
     * from history, so a back/forward return to the local error page arrives as a {@code data:text/html}
     * URL. The failure record of that history slot names the URL the error page was rendered for;
     * documents we did not record are left untouched.
     *
     * @return the failed URL that this slot was rendered for, or null when this is not a restored error page
     */
    private String restoredErrorPageUrl(WebView view, String url) {
        if (url == null || !url.startsWith("data:text/html")) return null;
        Map<Integer, String> slots = errorSlotUrls.get(view);
        return slots == null ? null : slots.get(Integer.valueOf(historyIndex(view)));
    }

    /** The WebView's current history slot; -1 when the list is not available yet. */
    private static int historyIndex(WebView view) {
        android.webkit.WebBackForwardList list = view.copyBackForwardList();
        return list == null ? -1 : list.getCurrentIndex();
    }

    /** Regenerates the error document in the current theme; the token channel stays the same. */
    private void renderErrorPage() {
        if (webView == null) return;
        String failedUrl = errorUrls.get(webView);
        ErrorPageState state = errorPages.get(webView);
        if (failedUrl == null || state == null) {
            reloadWebView(webView);
            return;
        }
        webView.loadDataWithBaseURL(ERROR_URL,
                ErrorPage.html(errorToken(), nightMode, failedUrl, state.code, state.description,
                        state.sslFailure),
                "text/html", "UTF-8", ERROR_URL);
    }

    private boolean handleErrorPagePrompt(final WebView source, String message, String value,
                                          JsPromptResult result) {
        if (!errorToken().equals(message)) return false;
        // A-05b: a restored error document reports a data: URL, and the "on screen" flag was cleared
        // when the user left the page. Both spellings of "this WebView shows the error page" count.
        String restored = source == null ? null : restoredErrorPageUrl(source, source.getUrl());
        boolean accepted = result != null && source != null && source == webView &&
                (errorViews.contains(source) || restored != null) &&
                (isErrorUrl(source.getUrl()) || restored != null);
        if (result != null) result.confirm("");
        if (!accepted) return true;
        final String action = value == null ? "" : value.trim();
        final String failed = restored != null ? restored : errorUrls.get(source);
        source.post(new Runnable() {
            @Override public void run() {
                if (activityDestroyed || source != webView) return;
                // A-05b: leaving the error page (retry, back, home) clears "on screen"; the failure
                // record survives so back/forward to this history slot still names the failed URL.
                if (ErrorPage.ACTION_RETRY.equals(action) && failed != null) {
                    errorViews.remove(source);
                    loadInput(failed);
                } else if (ErrorPage.ACTION_BACK.equals(action)) {
                    errorViews.remove(source);
                    // A-05b: the error document is its own history entry stacked on the failed
                    // navigation, so a plain goBack() replays the request that just failed and
                    // repaints this page (the button looked dead). Step over the failed entries.
                    if (goBackToPreviousDocument(source)) scheduleRestoredHomeRepair(source);
                    else showHome();
                } else if (ErrorPage.ACTION_HOME.equals(action)) {
                    errorViews.remove(source);
                    showHome();
                } else if (ErrorPage.ACTION_COPY.equals(action) && failed != null) {
                    ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.chrome_clip_label_url), failed));
                    toast(getString(R.string.chrome_toast_url_copied));
                }
            }
        });
        return true;
    }

    private boolean isErrorUrl(String url) {
        if (!UrlCleaner.isHttpsOrigin(url, "median.invalid")) return false;
        try {
            Uri uri = Uri.parse(url);
            return "/error".equals(uri.getPath()) && uri.getQuery() == null;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void showQrScannerPage() {
        qrScannerCrashFailureShown = false;
        showQrScannerView(qrScannerBlockedReason());
    }

    /** Renders the scanner page, or its static failure page when failureDetail is non-null. */
    private void showQrScannerView(String failureDetail) {
        if (webView == null) return;
        WebView source = webView;
        prepareHomeDestination(source);
        currentPageUrl = QR_URL;
        currentPageHost = "";
        pageHosts.put(source, "");
        qrScannerViews.add(source);
        trustedHomeViews.remove(source);
        customHomeViews.remove(source);
        homeDocGens.remove(source);
        renderedHomeKeys.remove(source);
        source.loadDataWithBaseURL(QR_URL, failureDetail == null
                        ? QrScannerPage.html(qrToken(), nightMode)
                        : QrScannerPage.failureHtml(qrToken(), nightMode, getString(R.string.menu_item_scan_qr), failureDetail),
                "text/html", "UTF-8", QR_URL);
        updateCurrentTab(QR_URL, getString(R.string.menu_item_scan_qr));
        requestChromeUpdate();
    }

    /** Failure copy when the scanner page must not open a camera at all, or null when it may. */
    private String qrScannerBlockedReason() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return getString(R.string.menu_qr_blocked_camera_permission);
        try {
            CameraManager cameras = (CameraManager) getSystemService(CAMERA_SERVICE);
            // FEATURE_CAMERA_ANY is advertised even by images whose camera cannot be opened (measured
            // on AVD median-ui), so the device list is the only signal with any discriminating power.
            if (cameras == null || cameras.getCameraIdList().length == 0)
                return getString(R.string.menu_qr_blocked_no_camera);
        } catch (Exception error) {
            return getString(R.string.menu_qr_blocked_camera_error);
        }
        return null;
    }

    private boolean handleQrScannerPrompt(final WebView source, String message, String value,
                                          JsPromptResult result) {
        if (!qrToken().equals(message)) return false;
        boolean accepted = result != null && source != null && source == webView &&
                isQrScannerUrl(source.getUrl()) && qrScannerViews.contains(source);
        if (result != null) result.confirm("");
        if (!accepted) return true;
        try {
            JSONObject payload = new JSONObject(value == null ? "{}" : value);
            if (payload.optBoolean("cancel", false)) {
                qrScannerViews.remove(source);
                source.post(new Runnable() {
                    @Override public void run() { returnFromQrScanner(); }
                });
            } else if (payload.optBoolean("external", false)) {
                qrScannerViews.remove(source);
                source.post(new Runnable() {
                    @Override public void run() {
                        if (!launchExternalQrScanner()) {
                            toast(getString(R.string.menu_qr_toast_external_unavailable));
                            showQrScannerPage();
                        }
                    }
                });
            } else if (payload.optBoolean("settings", false)) {
                // F-12: a revoked camera permission is the one failure the page can walk the user
                // out of. The page stays mounted and re-arms itself when the activity resumes.
                source.post(new Runnable() {
                    @Override public void run() { openAppDetailsSettings(); }
                });
            } else {
                final String scanned = payload.optString("value", "").trim();
                if (scanned.length() == 0 || scanned.length() > 16 * 1024) {
                    toast(getString(R.string.menu_qr_toast_empty_payload));
                    source.post(new Runnable() {
                        @Override public void run() { if (source == webView) showQrScannerPage(); }
                    });
                } else {
                    qrScannerViews.remove(source);
                    source.post(new Runnable() {
                        @Override public void run() { showQrResult(scanned); }
                    });
                }
            }
        } catch (Exception error) {
            toast(getString(R.string.menu_qr_toast_read_failed));
            if (source != null) source.post(new Runnable() {
                @Override public void run() { if (source == webView) showQrScannerPage(); }
            });
        }
        return true;
    }

    /** Opens this app's system settings page — the only place a revoked permission can be fixed. */
    private void openAppDetailsSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.fromParts("package", getPackageName(), null));
            startActivity(intent);
        } catch (Exception e) {
            toast(getString(R.string.chrome_toast_settings_unavailable));
        }
    }

    private boolean launchExternalQrScanner() {
        String[] actions = new String[] {
                "com.google.zxing.client.android.SCAN",
                "com.srowen.bs.android.SCAN"
        };
        for (String action : actions) {
            Intent scan = new Intent(action);
            scan.putExtra("SCAN_MODE", "QR_CODE_MODE");
            scan.putExtra("PROMPT_MESSAGE", getString(R.string.menu_item_scan_qr));
            try {
                startActivityForResult(scan, QR_SCAN_REQUEST);
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private void showQrResult(final String value) {
        String preview = value.replace('\n', ' ').replace('\r', ' ');
        preview = UiText.ellipsize(preview, 180);
        final boolean link = isHttpUrl(value);
        // F-13: text payloads longer than the preview could not be read at all before. A long
        // non-URL result gets an explicit "查看全文" row instead of losing its tail silently.
        final boolean longText = !link && value.length() > 60;
        ArrayList<String> labelList = new ArrayList<String>();
        ArrayList<Integer> iconList = new ArrayList<Integer>();
        if (longText) {
            labelList.add(getString(R.string.menu_qr_action_full_text));
            iconList.add(Integer.valueOf(BrowserIconView.INFO));
        }
        if (link) {
            labelList.add(getString(R.string.menu_qr_action_open_link));
            iconList.add(Integer.valueOf(BrowserIconView.SEARCH));
            labelList.add(getString(R.string.menu_action_open_new_tab));
            iconList.add(Integer.valueOf(BrowserIconView.PLUS));
            labelList.add(getString(R.string.menu_qr_action_copy));
            iconList.add(Integer.valueOf(BrowserIconView.SHARE));
            labelList.add(getString(R.string.menu_qr_action_search));
            iconList.add(Integer.valueOf(BrowserIconView.SEARCH));
        } else {
            labelList.add(getString(R.string.menu_qr_action_search));
            iconList.add(Integer.valueOf(BrowserIconView.SEARCH));
            labelList.add(getString(R.string.menu_qr_action_copy));
            iconList.add(Integer.valueOf(BrowserIconView.SHARE));
            labelList.add(getString(R.string.menu_qr_action_rescan));
            iconList.add(Integer.valueOf(BrowserIconView.QR));
        }
        String[] items = labelList.toArray(new String[labelList.size()]);
        int[] icons = new int[iconList.size()];
        for (int i = 0; i < icons.length; i++) icons[i] = iconList.get(i).intValue();
        final int firstAction = longText ? 1 : 0;
        final Runnable rescan = new Runnable() {
            @Override public void run() { showQrScannerPage(); }
        };
        showActionSheet(getString(R.string.menu_qr_sheet_title), preview, items, icons, null, null, rescan,
                rescan, new SheetHandler() {
            @Override public void onItem(int which) {
                if (longText && which == 0) { showQrFullText(value); return; }
                int action = which - firstAction;
                if (link && action == 0) loadInput(value);
                else if (link && action == 1) openUrlInNewTab(value, true);
                else if ((link && action == 2) || (!link && action == 1)) {
                    ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.menu_qr_sheet_title), value));
                    toast(getString(R.string.menu_qr_toast_copied));
                    returnFromQrScanner();
                } else if (!link && action == 2) {
                    showQrScannerPage();
                } else {
                    loadInput(value);
                }
            }
        });
    }

    /** Hand-built scrollable view for a QR payload that does not fit the sheet subtitle (F-13). */
    private void showQrFullText(final String value) {
        final int pageText = nightMode ? DARK_TEXT : TEXT;
        ScrollView scroll = new ScrollView(this);
        TextView body = new TextView(this);
        body.setText(value);
        body.setTextColor(pageText);
        body.setTextSize(14f);
        body.setTextIsSelectable(true);
        body.setPadding(dp(16), dp(12), dp(16), dp(12));
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout holder = new FrameLayout(this);
        holder.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(getResources().getDisplayMetrics().heightPixels * .55f)));
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_qr_full_text_title)).setView(holder)
                .setPositiveButton(getString(R.string.chrome_action_close), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { showQrResult(value); }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) { showQrResult(value); }
                }).show();
    }

    private void returnFromQrScanner() {
        if (webView == null) return;
        qrScannerViews.remove(webView);
        if (isQrScannerUrl(webView.getUrl()) && webView.canGoBack()) goBackWebView(webView);
        else if (isQrScannerUrl(webView.getUrl())) showHome();
    }

    private void resumeQrScannerIfNeeded() {
        if (webView == null || !isQrScannerUrl(webView.getUrl()) || !qrScannerViews.contains(webView)) return;
        if (qrScannerCrashFailureShown) return;
        // The failure page (#53) deliberately has no capture code, so it also has no restart hook. Once the
        // blocking reason is gone (user granted CAMERA in system settings and came back), re-open the scanner
        // instead of silently staying on "camera permission is off".
        if (qrScannerBlockedReason() == null) { showQrScannerPage(); return; }
        try { webView.evaluateJavascript("window.__medianRestartScanner&&window.__medianRestartScanner();", null); }
        catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "重启扫码页失败", e);
        }
    }

    private void showPageTools() {
        if (isInternalBrowserUrl(currentPageUrl)) { toast(unavailableText(currentPageUrl)); return; }
        int offlineCount = services.offlinePages().getAll().size();
        PageAssistant assistant = services.assistant();
        // IA 决策（B-03）：页面工具只保留真·页面动作，按"读 / 分享 / 取证"三区排列；纯 chrome
        // 动作（收起工具栏、系统浏览器打开）搬到 设置›浏览与搜索，那里才是它们的家。
        String[] items = new String[] {
                getString(R.string.menu_page_tools_find),
                getString(R.string.menu_page_tools_reader),
                assistant.isSpeaking() ? getString(R.string.menu_page_tools_read_aloud_stop) : getString(R.string.menu_page_tools_read_aloud),
                getString(R.string.menu_page_tools_structure),
                getString(R.string.menu_page_tools_share),
                getString(R.string.menu_page_tools_copy_url),
                getString(R.string.menu_page_tools_copy_clean_url),
                getString(R.string.menu_page_tools_translate),
                getString(R.string.menu_page_tools_print),
                getString(R.string.menu_page_tools_save_offline),
                getString(R.string.menu_page_tools_offline_library, offlineCount),
                getString(R.string.menu_page_tools_tls),
                getString(R.string.menu_page_tools_media_center, mediaSniffer.size()),
                getString(R.string.menu_page_tools_script_commands)
        };
        String[] sections = new String[] {
                getString(R.string.menu_page_tools_section_read), null, null, null,
                getString(R.string.menu_page_tools_section_share), null, null, null, null,
                getString(R.string.menu_page_tools_section_evidence), null, null, null, null
        };
        int[] icons = new int[] { BrowserIconView.SEARCH, BrowserIconView.INFO, BrowserIconView.SPEED, BrowserIconView.INFO,
                BrowserIconView.SHARE, BrowserIconView.PLUS, BrowserIconView.SHIELD, BrowserIconView.INFO,
                BrowserIconView.STORAGE, BrowserIconView.STORAGE, BrowserIconView.STORAGE,
                BrowserIconView.SHIELD, BrowserIconView.SPEED, BrowserIconView.SCRIPT };
        showActionSheet(getString(R.string.menu_item_page_tools), currentHost(), items, icons, null, sections, null, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) showFindBar();
                else if (which == 1) toggleReaderMode();
                else if (which == 2) toggleReadAloud();
                else if (which == 3) showPageInfo();
                else if (which == 4) sharePage();
                else if (which == 5) copyPageUrl();
                else if (which == 6) copyCleanPageUrl();
                else if (which == 7) translatePage();
                else if (which == 8) printPage();
                else if (which == 9) saveOfflinePage();
                else if (which == 10) showOfflinePages();
                else if (which == 11) showTlsInfo();
                else if (which == 12) probeAndShowMediaCenter();
                else showPageScriptCommands();
            }
        });
    }

    private void openCurrentPageInSystemBrowser() {
        if (!isNetworkPage(currentPageUrl)) { toast(getString(R.string.menu_toast_no_page)); return; }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(currentPageUrl));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception e) { toast(getString(R.string.menu_toast_no_system_browser)); }
    }

    private void toggleReaderMode() {
        if (webView == null || !isNetworkPage(currentPageUrl)) { toast(getString(R.string.menu_toast_reader_unsupported)); return; }
        final WebView source = webView;
        final long sequence = navigationSequence;
        services.assistant().toggleReader(source, nightMode, new PageAssistant.Callback<String>() {
            @Override public void onResult(String value, Exception error) {
                if (!isCurrentPageCallback(source, sequence)) return;
                if (error != null) toast(getString(R.string.menu_toast_reader_failed, safeMessage(error)));
                else if ("none".equals(value)) toast(getString(R.string.menu_toast_reader_no_content));
                else toast("on".equals(value) ? getString(R.string.menu_toast_reader_on) : getString(R.string.menu_toast_reader_off));
            }
        });
    }

    private void toggleReadAloud() {
        final PageAssistant assistant = services.assistant();
        if (assistant.isSpeaking()) { assistant.stop(); toast(getString(R.string.menu_toast_read_aloud_stopped)); return; }
        final WebView source = webView;
        final long sequence = navigationSequence;
        assistant.speak(source, new PageAssistant.Callback<Boolean>() {
            @Override public void onResult(Boolean value, Exception error) {
                if (!isCurrentPageCallback(source, sequence)) {
                    assistant.stop();
                    return;
                }
                if (error == null && Boolean.TRUE.equals(value)) toast(getString(R.string.menu_toast_read_aloud_start));
                else toast(error == null ? getString(R.string.menu_toast_read_aloud_failed)
                        : getString(R.string.menu_toast_read_aloud_detail_failed, safeMessage(error)));
            }
        });
    }

    private void showPageInfo() {
        if (webView == null) return;
        final WebView source = webView;
        final long sequence = navigationSequence;
        services.assistant().pageInfo(source, new PageAssistant.Callback<JSONObject>() {
            @Override public void onResult(JSONObject info, Exception error) {
                if (!isCurrentPageCallback(source, sequence)) return;
                if (error != null || info == null) { toast(getString(R.string.menu_toast_page_info_failed)); return; }
                new AlertDialog.Builder(MainActivity.this).setTitle(getString(R.string.menu_page_info_title))
                        .setMessage(getString(R.string.menu_page_info_message,
                                info.optString("title", ""),
                                info.optString("lang", getString(R.string.menu_value_undeclared)),
                                info.optString("charset", ""),
                                info.optLong("characters", 0L),
                                info.optLong("words", 0L),
                                info.optInt("links", 0),
                                info.optInt("images", 0),
                                info.optInt("forms", 0),
                                info.optInt("scripts", 0),
                                info.optString("url", "")))
                        .setPositiveButton(getString(R.string.chrome_action_confirm), null).show();
            }
        });
    }

    private void showTlsInfo() {
        final String url = currentPageUrl;
        final WebView source = webView;
        final long sequence = navigationSequence;
        if (url == null || !url.regionMatches(true, 0, "https://", 0, 8) ||
                scriptExecutor == null || scriptExecutor.isShutdown()) {
            toast(getString(R.string.menu_tls_not_https));
            return;
        }
        final String userAgent = source == null ? null : source.getSettings().getUserAgentString();
        toast(getString(R.string.menu_tls_probing));
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                TlsInspector.Result value = null;
                Exception failure = null;
                try { value = TlsInspector.inspect(url, userAgent); } catch (Exception e) { failure = e; }
                final TlsInspector.Result result = value;
                final Exception error = failure;
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (!isCurrentPageCallback(source, sequence) || !url.equals(currentPageUrl)) return;
                        if (error != null) { toast(getString(R.string.menu_tls_check_failed, safeMessage(error))); return; }
                        new AlertDialog.Builder(MainActivity.this).setTitle(getString(R.string.menu_tls_title))
                                .setMessage(result.summary()).setPositiveButton(getString(R.string.chrome_action_confirm), null).show();
                    }
                });
            }
        });
    }

    private void saveOfflinePage() {
        if (webView == null || !isNetworkPage(currentPageUrl)) { toast(getString(R.string.menu_offline_toast_http_only)); return; }
        toast(getString(R.string.menu_offline_toast_saving));
        services.offlinePages().save(webView, webView.getTitle(), currentPageUrl, new OfflinePageStore.Callback() {
            @Override public void onComplete(OfflinePageStore.Entry entry, Exception error) {
                if (activityDestroyed) return;
                toast(error == null
                        ? getString(R.string.menu_offline_toast_saved, humanBytes(entry.size))
                        : getString(R.string.menu_offline_toast_save_failed, safeMessage(error)));
            }
        });
    }

    /**
     * F-10: the offline library is a full-screen list page built like the history page (one
     * recyclable row per archive, an empty state with a way forward), not a bare item dialog.
     */
    private void showOfflinePages() {
        final List<OfflinePageStore.Entry> entries = services.offlinePages().getAll();
        dismissOverlayForNavigation();
        final int pageBackground = nightMode ? DARK_BACKGROUND : WHITE;
        final int cardBackground = nightMode ? DARK_CARD : WHITE;
        final int pageText = nightMode ? DARK_TEXT : TEXT;
        final int pageMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(pageBackground);
        overlay.setFocusableInTouchMode(true);
        // The page background only swallows stray taps; as a clickable view it appeared as an
        // unlabeled focus stop ahead of the real content (E-13).
        overlay.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(8) + overlayTopInset(), dp(14), dp(12));
        overlay.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        BrowserIconView back = iconButton(BrowserIconView.BACK, getString(R.string.menu_offline_a11y_back));
        back.setTintColor(pageText);
        header.addView(back, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(getString(R.string.menu_offline_title));
        title.setTextSize(22f);
        title.setTextColor(pageText);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f));
        TextView count = new TextView(this);
        count.setText(String.valueOf(entries.size()));
        count.setTextSize(13f);
        count.setTextColor(pageMuted);
        count.setGravity(Gravity.CENTER);
        count.setContentDescription(getString(R.string.menu_offline_a11y_count, entries.size()));
        count.setPadding(dp(8), dp(1), dp(8), dp(1));
        count.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 11));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countParams.setMargins(dp(9), 0, 0, 0);
        titleRow.addView(count, countParams);
        header.addView(titleRow, new LinearLayout.LayoutParams(0, dp(54), 1f));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.menu_offline_a11y_close));
        close.setTintColor(pageText);
        header.addView(close, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        page.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        final FrameLayout body = new FrameLayout(this);
        final class OfflineRow {
            final LinearLayout root;
            final TextView primary;
            final TextView secondary;
            final BrowserIconView more;

            OfflineRow() {
                root = new LinearLayout(MainActivity.this);
                root.setOrientation(LinearLayout.HORIZONTAL);
                root.setGravity(Gravity.CENTER_VERTICAL);
                root.setPadding(dp(16), dp(7), dp(7), dp(7));
                root.setElevation(dp(1));
                root.setClickable(true);
                LinearLayout labels = new LinearLayout(MainActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(Gravity.CENTER_VERTICAL);
                primary = new TextView(MainActivity.this);
                primary.setTextColor(pageText);
                primary.setTextSize(15.5f);
                primary.setSingleLine(true);
                primary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                secondary = new TextView(MainActivity.this);
                secondary.setTextColor(pageMuted);
                secondary.setTextSize(12.5f);
                secondary.setSingleLine(true);
                secondary.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(primary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));
                labels.addView(secondary, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(23)));
                root.addView(labels, new LinearLayout.LayoutParams(0, dp(58), 1f));
                more = iconButton(BrowserIconView.MENU, getString(R.string.menu_offline_a11y_actions));
                more.setTintColor(pageText);
                more.setFocusable(false);
                root.addView(more, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
            }

            void bind(final OfflinePageStore.Entry entry) {
                root.setBackground(roundRect(cardBackground, 18));
                String host = hostOf(entry.url);
                primary.setText(safeTitle(entry.title, entry.url));
                CharSequence saved = android.text.format.DateUtils.getRelativeTimeSpanString(
                        entry.createdAt, System.currentTimeMillis(),
                        android.text.format.DateUtils.MINUTE_IN_MILLIS);
                secondary.setText(getString(R.string.menu_offline_row_secondary,
                        host.length() == 0 ? getString(R.string.menu_offline_value_offline) : host,
                        humanBytes(entry.size), saved));
                root.setContentDescription(safeTitle(entry.title, entry.url) + "，" + host);
                root.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { openOfflineEntry(entry); }
                });
                more.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) { showOfflineActions(entry); }
                });
            }
        }

        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int position) { return entries.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                OfflineRow row;
                if (convertView == null || !(convertView.getTag() instanceof OfflineRow)) {
                    row = new OfflineRow();
                    row.root.setTag(row);
                    convertView = row.root;
                } else row = (OfflineRow) convertView.getTag();
                row.bind(entries.get(position));
                return convertView;
            }
        };
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setBackgroundColor(Color.TRANSPARENT);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(9));
        list.setPadding(0, 0, 0, dp(20));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        body.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // The old empty state was a toast, which told the user nothing about how to get here.
        LinearLayout emptyState = new LinearLayout(this);
        emptyState.setOrientation(LinearLayout.VERTICAL);
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setPadding(dp(24), dp(24), dp(24), dp(24));
        TextView emptyText = new TextView(this);
        emptyText.setText(getString(R.string.menu_offline_empty));
        emptyText.setTextColor(pageMuted);
        emptyText.setTextSize(14f);
        emptyText.setGravity(Gravity.CENTER);
        emptyState.addView(emptyText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView emptyAction = new TextView(this);
        emptyAction.setText(getString(R.string.menu_offline_empty_action));
        emptyAction.setTextColor(Theme.accentText(nightMode));
        emptyAction.setTextSize(15f);
        emptyAction.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        emptyAction.setGravity(Gravity.CENTER);
        emptyAction.setPadding(dp(18), dp(10), dp(18), dp(10));
        emptyAction.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 16));
        emptyAction.setClickable(true);
        LinearLayout.LayoutParams emptyActionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        emptyActionParams.setMargins(0, dp(16), 0, 0);
        emptyState.addView(emptyAction, emptyActionParams);
        emptyState.setVisibility(entries.size() == 0 ? View.VISIBLE : View.GONE);
        body.addView(emptyState, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { navigateOverlayBack(); }
        });
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dismissOverlay(); }
        });
        // "去保存网页" saves the page in front of the user when there is one to save; otherwise
        // it drops back to the home page, which is where saving starts from anyway.
        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (isNetworkPage(currentPageUrl)) { dismissOverlay(); saveOfflinePage(); }
                else { dismissOverlay(); showHome(); }
            }
        });

        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = page;
        activeOverlaySheet = false;
        activeOverlayBackAction = new Runnable() {
            @Override public void run() { showBrowserLibrary(); }
        };
        activeOverlayDismissAction = null;
        Motion.showPage(overlay, page, reduceMotion());
    }

    private void openOfflineEntry(final OfflinePageStore.Entry entry) {
        String offlineUrl = services.offlinePages().uriFor(entry).toString();
        prepareOfflineDestination(webView, offlineUrl);
        webView.loadUrl(offlineUrl);
    }

    private void showOfflineActions(final OfflinePageStore.Entry entry) {
        String[] items = new String[] { getString(R.string.menu_offline_action_open),
                getString(R.string.menu_offline_action_open_original),
                getString(R.string.menu_offline_action_share),
                getString(R.string.menu_offline_action_delete) };
        showActionSheet(entry.title, entry.url, items, new int[] { BrowserIconView.PLUS, BrowserIconView.RELOAD,
                BrowserIconView.SHARE, BrowserIconView.CLOSE }, null, null,
                new Runnable() { @Override public void run() { showOfflinePages(); } }, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) openOfflineEntry(entry);
                else if (which == 1) loadInput(entry.url);
                else if (which == 2) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("application/x-mimearchive");
                    share.putExtra(Intent.EXTRA_STREAM, services.offlinePages().uriFor(entry));
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivity(Intent.createChooser(share,
                            getString(R.string.menu_offline_chooser_share))); }
                    catch (Exception e) { toast(getString(R.string.menu_toast_no_share_app)); }
                } else {
                    confirmDeleteOfflinePage(entry);
                }
            }
        });
    }

    private void confirmDeleteOfflinePage(final OfflinePageStore.Entry entry) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_offline_delete_title)).setMessage(entry.title)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        services.offlinePages().remove(entry.file);
                        toast(getString(R.string.menu_offline_deleted));
                        if (services.offlinePages().getAll().isEmpty()) showBrowserLibrary();
                        else showOfflinePages();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { showOfflineActions(entry); }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) { showOfflineActions(entry); }
                }).show();
    }

    private void copyCleanPageUrl() {
        String url = currentPageUrl;
        if (url == null || !isNetworkPage(url)) return;
        String cleaned = UrlCleaner.cleanTracking(url);
        android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) manager.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.chrome_clip_label_clean_url), cleaned));
        toast(url.equals(cleaned) ? getString(R.string.chrome_toast_no_tracking_params)
                : getString(R.string.chrome_toast_clean_url_copied));
    }

    @Override public void run() { showBrowserSettings(); }

    private void showBrowserSettings() {
        startupSessionPending = false;
        String[] items = new String[] {
                getString(R.string.menu_item_ad_block) + "\n" + (adBlockEnabled ? getString(R.string.settings_value_on) : getString(R.string.settings_value_off)),
                getString(R.string.menu_item_theme, ThemeMode.label(themeMode)),
                getString(R.string.settings_row_edge_navigation) + "\n" + EdgeNavigationController.settingsSubtitle(edgeNavigationEnabled),
                getString(R.string.menu_item_mark_ad) + "\n" + (isNetworkPage(currentPageUrl) ? getString(R.string.settings_value_mark_ad_hint) : unavailableNeedPage()),
                getString(R.string.settings_row_browsing),
                getString(R.string.settings_row_home_appearance),
                getString(R.string.settings_row_scripts),
                getString(R.string.settings_row_privacy),
                getString(R.string.settings_row_downloads),
                getString(R.string.settings_row_performance, getString(R.string.settings_performance_schedule), modeLabel()),
                getString(R.string.settings_row_about)
        };
        int[] icons = new int[] {
                BrowserIconView.SHIELD, BrowserIconView.APPEARANCE, BrowserIconView.BACK,
                BrowserIconView.CLEAN, BrowserIconView.SEARCH, BrowserIconView.HOME,
                BrowserIconView.SCRIPT, BrowserIconView.KEY, BrowserIconView.DOWNLOAD,
                BrowserIconView.SPEED, BrowserIconView.INFO
        };
        int[] kinds = new int[] {
                adBlockEnabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                // 三态主题：循环切换，副标题显示当前模式（E-10）。
                SHEET_ROW_ACTION,
                edgeNavigationEnabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                SHEET_ROW_ACTION,
                SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                SHEET_ROW_NAVIGATE
        };
        showDashboardSheet(getString(R.string.menu_title_settings), getString(R.string.settings_subtitle_dashboard), items, icons, kinds, 2,
                new int[] { 0, 4, 10 }, new String[] { getString(R.string.settings_section_common), getString(R.string.settings_section_categories), getString(R.string.settings_section_other) }, new Runnable() {
            @Override public void run() { showMainMenu(); }
        }, null, null, 0, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) {
                    adBlockEnabled = !adBlockEnabled;
                    prefs.edit().putBoolean("adblock", adBlockEnabled).apply();
                    adBlockActiveByView.clear();
                    if (webView != null && isNetworkPage(currentPageUrl)) reloadWebView(webView);
                    toast(adBlockEnabled ? getString(R.string.chrome_toast_ad_block_on) : getString(R.string.chrome_toast_ad_block_off));
                    showBrowserSettings();
                } else if (which == 3) {
                    if (!isNetworkPage(currentPageUrl)) {
                        toast(getString(R.string.chrome_toast_mark_ad_needs_page));
                        showBrowserSettings();
                        return;
                    }
                    startAdPicker();
                } else if (which == 1) {
                    cycleThemeMode();
                    // Keep the settings dashboard in place after a live theme switch so the
                    // user can continue adjusting options without reopening the menu.
                    showBrowserSettings();
                }
                else if (which == 2) {
                    edgeNavigationEnabled = !edgeNavigationEnabled;
                    prefs.edit().putBoolean("edge_navigation", edgeNavigationEnabled).apply();
                    toast(edgeNavigationEnabled ? getString(R.string.chrome_toast_edge_gesture_on) : getString(R.string.chrome_toast_edge_gesture_off));
                    showBrowserSettings();
                } else if (which == 4) showBrowsingSettings();
                else if (which == 5) showHomeCustomization(MainActivity.this);
                else if (which == 6) showExtensionSettings();
                else if (which == 7) showPrivacyDataSettings();
                else if (which == 8) showDownloadSettings();
                else if (which == 9) showPerformancePanel(MainActivity.this);
                else showAbout(MainActivity.this);
            }
        }, getString(R.string.settings_search_hint));
    }

    // B-08（PLAN §三.8）：设置首页顶部搜索行。输入只刷新结果行，点击结果行才跳/才执行——
    // 打字过程不得改动任何设置（原地三态行「主题」尤其如此）。
    private void installSettingsSearch(LinearLayout block, String hint) {
        final int sheetText = nightMode ? DARK_TEXT : TEXT;
        final int sheetMuted = nightMode ? DARK_MUTED : MUTED;
        final EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setHintTextColor(sheetMuted);
        field.setTextColor(sheetText);
        field.setTextSize(14.5f);
        // IME_FLAG_NO_EXTRACT_UI：横屏下输入法会把屏幕抽成全屏编辑视图，把刚弹出的结果行盖掉；
        // 这里搜索是边输边看结果的，不能把界面让给抽离编辑器。
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // 底色/圆角由 SHEET_TAG_FIELD 规则统一重涂（themeSheetTree 的 DARK_CARD|SURFACE + 14dp）；
        // 就地 setBackground 只会被覆盖成另一套值，两处口径打架且从不可见。
        field.setPadding(dp(14), 0, dp(14), 0);
        field.setTag(SHEET_TAG_FIELD);
        // 宽度 MATCH_PARENT + 单行 END 省略：横屏/小屏（screenHeightDp < 600 走紧凑 chrome）下
        // 搜索行跟着面板宽度伸缩，不会在窄列里被截成不可读的碎片。
        block.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(Theme.ICON_TARGET_DP)));

        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setVisibility(View.GONE);
        block.addView(results, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView empty = new TextView(this);
        empty.setText(getString(R.string.settings_search_empty));
        empty.setTextColor(sheetMuted);
        empty.setTextSize(13f);
        empty.setPadding(dp(14), dp(8), dp(14), dp(2));
        empty.setVisibility(View.GONE);
        block.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                showSettingsSearchResults(s == null ? "" : s.toString(), results, empty);
            }
        });
    }

    private void showSettingsSearchResults(String raw, LinearLayout results, TextView empty) {
        results.removeAllViews();
        results.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        String query = raw.trim().toLowerCase(Locale.US);
        if (query.length() == 0) return;
        int shown = 0;
        // 上限即表长（SettingsSearchPolicy.limit）：旧常量 6 对 5 行表恒不可达，是死键。
        for (int i = 0; i < SETTINGS_SEARCH_MAP.length && shown < SettingsSearchPolicy.limit(SETTINGS_SEARCH_MAP.length); i++) {
            String target = SETTINGS_SEARCH_MAP[i][1];
            if (!settingsSearchMatches(SETTINGS_SEARCH_MAP[i][0], target, query)) continue;
            addSettingsSearchResult(results, target);
            shown++;
        }
        if (shown == 0) empty.setVisibility(View.VISIBLE);
        else results.setVisibility(View.VISIBLE);
    }

    // 匹配口径：query 按空白切词，每个词都要命中某个候选词（AND）——旧实现拿整串 query 去比单个词，
    // 两个词的查询（font size / 字体 字号）恒「无匹配」。规则本体在 SettingsSearchPolicy。
    private boolean settingsSearchMatches(String aliases, String target, String query) {
        return SettingsSearchPolicy.matches(aliases + " " + settingsSearchAliases(target),
                settingsSearchLabel(target), query);
    }

    // 结果行文案一律取既有资源原文，且只取首行（这些入口的文案都带「名称\n副标题」两段）。
    private String settingsSearchLabel(String target) {
        String label;
        if ("display".equals(target)) label = getString(R.string.settings_site_display_title);
        else if ("network".equals(target)) label = getString(R.string.settings_row_browsing);
        else if ("downloads".equals(target)) label = getString(R.string.settings_row_downloads);
        else if ("theme".equals(target)) label = getString(R.string.menu_item_theme, ThemeMode.label(themeMode));
        else label = getString(R.string.settings_row_privacy);
        int breakAt = label.indexOf('\n');
        return breakAt < 0 ? label.trim() : label.substring(0, breakAt).trim();
    }

    // 中文别名只参与匹配，绝不当 UI 文案显示；下载/主题/隐私没有别名 key，靠入口标签本身命中。
    private String settingsSearchAliases(String target) {
        if ("display".equals(target)) return getString(R.string.settings_search_alias_display);
        if ("network".equals(target)) return getString(R.string.settings_search_alias_network);
        return "";
    }

    private void addSettingsSearchResult(LinearLayout results, final String target) {
        // 搜索命中行不是 action-sheet 行（GUARD-11 禁的是 action-sheet 行上的卡片底），它要比 tiles
        // 更好点按，所以单独用卡片底色 + ripple；变量名也专门避开 sheet 行的命名。
        TextView hit = new TextView(this);
        hit.setText(settingsSearchLabel(target));
        hit.setTextColor(nightMode ? DARK_TEXT : TEXT);
        hit.setTextSize(15f);
        hit.setGravity(Gravity.CENTER_VERTICAL);
        hit.setSingleLine(true);
        hit.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hit.setPadding(dp(14), 0, dp(14), 0);
        hit.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 14));
        hit.setForeground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(nightMode ? 0x356b9bea : 0x2e1a73e8),
                null, roundRect(WHITE, 14)));
        hit.setClickable(true);
        hit.setFocusable(true);
        hit.setMinimumHeight(dp(Theme.ICON_TARGET_DP));
        hit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openSettingsSearchTarget(target); }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(Theme.ICON_TARGET_DP));
        params.setMargins(0, dp(5), 0, 0);
        results.addView(hit, params);
    }

    private void openSettingsSearchTarget(String target) {
        if ("display".equals(target)) { showSiteDisplaySettings(currentHost()); return; }
        if ("network".equals(target)) { showBrowsingSettings(); return; }
        if ("downloads".equals(target)) { showDownloadSettings(); return; }
        if ("theme".equals(target)) { cycleThemeMode(); showBrowserSettings(); return; }
        if ("privacy".equals(target)) { showPrivacyDataSettings(); return; }
        // 新 target 忘写分支时**不许**静默落到隐私页（那是别的入口）：什么都不做，由门禁 S10/S13 抓。
    }

    private void showBrowsingSettings() {
        String[] items = new String[] {
                getString(R.string.settings_row_https_first),
                getString(R.string.settings_row_clean_tracking),
                getString(R.string.settings_row_third_party_cookie),
                getString(R.string.settings_row_home_open_behavior, homeOpenBehaviorLabel()),
                getString(R.string.settings_row_default_search, searchEngineLabel()),
                getString(R.string.settings_row_immersive_scroll),
                getString(R.string.settings_row_external_browser),
                getString(R.string.settings_row_collapse_toolbar)
        };
        int[] icons = new int[] { BrowserIconView.SHIELD, BrowserIconView.CLEAN,
                BrowserIconView.COOKIE, BrowserIconView.STARTUP, BrowserIconView.SEARCH, BrowserIconView.APPEARANCE,
                BrowserIconView.PLUS, BrowserIconView.APPEARANCE };
        int[] kinds = new int[] {
                httpsOnly ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                cleanTrackingParameters ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                acceptThirdPartyCookies ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                immersiveScrollChrome ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                SHEET_ROW_ACTION, SHEET_ROW_ACTION
        };
        showActionSheet(getString(R.string.settings_title_browsing), getString(R.string.settings_subtitle_browsing), items, icons, kinds, null,
                this, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) {
                            httpsOnly = !httpsOnly;
                            prefs.edit().putBoolean("https_only", httpsOnly).apply();
                        } else if (which == 1) {
                            cleanTrackingParameters = !cleanTrackingParameters;
                            prefs.edit().putBoolean("clean_tracking_parameters", cleanTrackingParameters).apply();
                        } else if (which == 2) {
                            acceptThirdPartyCookies = !acceptThirdPartyCookies;
                            prefs.edit().putBoolean("accept_third_party_cookies", acceptThirdPartyCookies).apply();
                            applyCookiePolicyToAll();
                            toast(acceptThirdPartyCookies ? getString(R.string.chrome_toast_cookie_allowed) :
                                    getString(R.string.chrome_toast_cookie_blocked));
                        } else if (which == 3) {
                            // B-07: one editable home for this preference. This row only reports
                            // the current value and jumps to the 主页与外观 panel that owns it.
                            showHomeCustomization(new Runnable() {
                                @Override public void run() { showBrowsingSettings(); }
                            });
                        }
                        else if (which == 4) showSearchSettings();
                        else if (which == 5) {
                            immersiveScrollChrome = !immersiveScrollChrome;
                            prefs.edit().putBoolean("immersive_scroll_chrome", immersiveScrollChrome).apply();
                            updateImmersivePageLayout();
                            if (!immersiveScrollChrome) showBrowserChrome(false);
                            toast(immersiveScrollChrome ? getString(R.string.chrome_toast_immersive_on) : getString(R.string.chrome_toast_immersive_off));
                        } else if (which == 6) {
                            if (!isNetworkPage(currentPageUrl)) { toast(unavailableNeedPage()); return; }
                            openCurrentPageInSystemBrowser();
                        } else {
                            immersiveScrollChrome = true;
                            prefs.edit().putBoolean("immersive_scroll_chrome", true).apply();
                            updateImmersivePageLayout();
                            hideBrowserChrome();
                        }
                    }
                });
    }

    private void showExtensionSettings() {
        String[] items = new String[] {
                getString(R.string.menu_item_ad_block),
                getString(R.string.settings_row_manual_ad_picker),
                getString(R.string.settings_row_filter_subscriptions),
                getString(R.string.settings_row_user_scripts)
        };
        int[] icons = new int[] { BrowserIconView.SHIELD, BrowserIconView.CLEAN,
                BrowserIconView.STORAGE, BrowserIconView.SCRIPT };
        int[] kinds = new int[] { adBlockEnabled ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF,
                SHEET_ROW_ACTION, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE };
        showActionSheet(getString(R.string.settings_title_scripts), getString(R.string.settings_subtitle_scripts), items, icons,
                kinds, null, this, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) {
                            adBlockEnabled = !adBlockEnabled;
                            prefs.edit().putBoolean("adblock", adBlockEnabled).apply();
                            adBlockActiveByView.clear();
                            if (webView != null && isNetworkPage(currentPageUrl)) reloadWebView(webView);
                            toast(adBlockEnabled ? getString(R.string.chrome_toast_ad_block_on) : getString(R.string.chrome_toast_ad_block_off));
                        } else if (which == 1) {
                            if (!isNetworkPage(currentPageUrl)) {
                                toast(getString(R.string.chrome_toast_mark_ad_needs_page));
                                showExtensionSettings();
                            } else startAdPicker();
                        }
                        else if (which == 2) showFilterCenter(new Runnable() {
                            @Override public void run() { showExtensionSettings(); }
                        });
                        else showScriptCenter(new Runnable() {
                            @Override public void run() { showExtensionSettings(); }
                        });
                    }
                });
    }

    private void showPrivacyDataSettings() {
        String host = currentHost();
        String[] items = new String[] {
                getString(R.string.settings_row_site_permissions) + "\n" + (host.length() == 0 ? unavailableNeedPage() : host),
                getString(R.string.settings_title_vault),
                getString(R.string.menu_bookmarks_history) + "\n" + getString(R.string.settings_value_bookmarks_hint),
                getString(R.string.settings_title_storage),
                getString(R.string.menu_item_private_window),
                getString(R.string.settings_row_clear_on_exit)
        };
        int[] icons = new int[] { BrowserIconView.SHIELD, BrowserIconView.KEY,
                BrowserIconView.HISTORY, BrowserIconView.STORAGE, BrowserIconView.SHIELD, BrowserIconView.CLOSE };
        int[] kinds = new int[] { SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                SHEET_ROW_NAVIGATE, SHEET_ROW_NAVIGATE,
                clearDataOnExit ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF };
        showActionSheet(getString(R.string.settings_title_privacy), getString(R.string.settings_subtitle_privacy), items, icons,
                kinds, null, this, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showSiteSettings();
                        else if (which == 1) showPasswordMenu(new Runnable() {
                            @Override public void run() { showPrivacyDataSettings(); }
                        });
                        else if (which == 2) showBrowserLibrary(new Runnable() {
                            @Override public void run() { showPrivacyDataSettings(); }
                        });
                        else if (which == 3) showStoragePanel(MainActivity.this);
                        else if (which == 4) openPrivateWindow();
                        else {
                            clearDataOnExit = !clearDataOnExit;
                            prefs.edit().putBoolean("clear_data_on_exit", clearDataOnExit).apply();
                            toast(clearDataOnExit ? getString(R.string.chrome_toast_clear_on_exit_on) : getString(R.string.chrome_toast_clear_on_exit_off));
                        }
                    }
                });
    }

    private void showSearchSettings() {
        int customCount = searchEngines.customEngines().size();
        String[] items = new String[] {
                getString(R.string.settings_row_default_search_summary, searchEngineLabel()),
                getString(R.string.settings_search_custom_summary, customCount)
        };
        int[] icons = new int[] { BrowserIconView.SEARCH, BrowserIconView.SETTINGS };
        final Runnable returnHere = new Runnable() {
            @Override public void run() { showSearchSettings(); }
        };
        showActionSheet(getString(R.string.settings_title_search), getString(R.string.settings_search_subtitle_shared), items, icons,
                null, null, new Runnable() {
                    @Override public void run() { showBrowsingSettings(); }
                }, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) showSearchEngineDialog(returnHere);
                        else showCustomSearchList(returnHere);
                    }
                });
    }

    private void showHomeCustomization() {
        showHomeCustomization(new Runnable() {
            @Override public void run() { showMainMenu(); }
        });
    }

    private void showHomeCustomization(Runnable backAction) {
        homeCustomization().show(backAction);
    }

    /** Appearance editing is lazy and does not participate in first-page startup. */
    private HomeCustomizationController homeCustomization() {
        if (homeCustomizationController == null) {
            homeCustomizationController = new HomeCustomizationController(this, prefs, homeImages, uiHandler,
                    new HomeCustomizationController.TaskQueue() {
                        @Override public boolean isAvailable() {
                            return scriptExecutor != null && !scriptExecutor.isShutdown();
                        }
                        @Override public boolean execute(Runnable task) { return executeTask(scriptExecutor, task); }
                    }, new HomeCustomizationController.Host() {
                        @Override public HomePageConfig homePageConfig() { return MainActivity.this.homePageConfig(); }
                        @Override public boolean isNightMode() { return nightMode; }
                        @Override public void refreshHomeIfVisible() {
                            if (isHomeUrl(currentPageUrl)) showHome();
                        }
                        @Override public void toast(String message) { MainActivity.this.toast(message); }
                        @Override public void postAfterUiTransition(Runnable action) {
                            MainActivity.this.postAfterUiTransition(action);
                        }
                        @Override public void showActionSheet(String title, String subtitle, String[] items, int[] icons,
                                Runnable backAction, final HomeCustomizationController.SheetHandler handler) {
                            MainActivity.this.showActionSheet(title, subtitle, items, icons, null, null, backAction,
                                    new SheetHandler() {
                                        @Override public void onItem(int which) { handler.onItem(which); }
                                    });
                        }
                        @Override public String searchEngineLabel() { return MainActivity.this.searchEngineLabel(); }
                        @Override public void showSearchEngineDialog(Runnable action) {
                            MainActivity.this.showSearchEngineDialog(action);
                        }
                        @Override public void openBookmarkManager(Runnable action) {
                            MainActivity.this.openBookmarkManager(action);
                        }
                        @Override public String homeOpenBehaviorLabel() { return MainActivity.this.homeOpenBehaviorLabel(); }
                        @Override public void showHomeOpenBehaviorChoice() {
                            MainActivity.this.showHomeOpenBehaviorChoice(true);
                        }
                    });
        }
        return homeCustomizationController;
    }

    private void showHomeOpenBehaviorChoice() { showHomeOpenBehaviorChoice(false); }

    private void showHomeOpenBehaviorChoice(final boolean returnToCustomization) {
        HomeOpenDialogReturn back = new HomeOpenDialogReturn(returnToCustomization);
        final String[] modes = new String[] { HomeOpenPolicy.OPEN_HOME, HomeOpenPolicy.OPEN_CUSTOM_URL,
                HomeOpenPolicy.KEEP_LAST };
        String[] labels = new String[] {
                getString(R.string.settings_home_open_home),
                getString(R.string.settings_home_open_custom),
                getString(R.string.settings_home_open_restore)
        };
        int checked = 0;
        String current = homeOpenMode();
        for (int i = 0; i < modes.length; i++) if (modes[i].equals(current)) checked = i;
        showChoiceSheet(getString(R.string.settings_row_home_open_behavior, homeOpenBehaviorLabel()), getString(R.string.settings_home_open_subtitle), labels, checked,
                new Runnable() {
                    @Override public void run() { continueHomeOpenSettings(returnToCustomization); }
                }, new ChoiceHandler() {
            @Override public void onChoice(int which) {
                if (HomeOpenPolicy.OPEN_CUSTOM_URL.equals(modes[which])) {
                    showCustomHomeUrlEditor(returnToCustomization);
                    return;
                }
                restoreTabs = HomeOpenPolicy.KEEP_LAST.equals(modes[which]);
                prefs.edit().putString("home_open_mode", modes[which])
                        .putBoolean("restore_tabs", restoreTabs).apply();
                toast(restoreTabs ? getString(R.string.settings_home_open_toast_restore) : getString(R.string.settings_home_open_toast_home));
                continueHomeOpenSettings(returnToCustomization);
            }
        });
    }

    private void showCustomHomeUrlEditor(final boolean returnToCustomization) {
        final EditText input = new EditText(this);
        final HomeOpenDialogReturn back = new HomeOpenDialogReturn(returnToCustomization);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint(getString(R.string.settings_home_url_hint));
        input.setText(prefs.getString("home_custom_url", ""));
        input.setSelectAllOnFocus(true);
        input.setPadding(dp(16), dp(8), dp(16), dp(8));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.settings_home_custom_url_title))
                .setMessage(getString(R.string.settings_home_custom_url_message))
                .setView(input).setPositiveButton(getString(R.string.settings_home_action_save_and_use), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), back).create();
        dialog.setOnCancelListener(back);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        String normalized = normalizeConfiguredHomeUrl(input.getText().toString());
                        if (normalized.length() == 0) { toast(getString(R.string.settings_home_custom_url_invalid)); return; }
                        boolean saved = prefs.edit().putString("home_open_mode", HomeOpenPolicy.OPEN_CUSTOM_URL)
                                .putString("home_custom_url", normalized).putBoolean("restore_tabs", false).commit();
                        if (!saved) { toast(getString(R.string.settings_home_custom_url_save_failed)); return; }
                        restoreTabs = false;
                        dialog.dismiss();
                        toast(getString(R.string.settings_home_custom_url_done));
                        continueHomeOpenSettings(returnToCustomization);
                    }
                });
            }
        });
        dialog.show();
    }

    private void continueHomeOpenSettings(boolean returnToCustomization) {
        if (returnToCustomization) continueHomeCustomization();
        else continueSettingsPanel(this);
    }


    private void continueHomeCustomization() {
        homeCustomization().continueCustomization();
    }

    private void continueSettingsPanel(final Runnable action) {
        if (action == null) return;
        postAfterUiTransition(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed()) return;
                action.run();
            }
        });
    }

    private void postAfterUiTransition(Runnable action) {
        if (action == null) return;
        final View target = rootFrame;
        if (target == null) {
            uiHandler.post(action);
        } else if (target.isAttachedToWindow()) {
            target.postOnAnimation(action);
        } else {
            // onResume is invoked before WindowManager necessarily attaches the decor view. A
            // plain Handler.post here can still run before the first traversal and lets vendor
            // WebView providers drop the initial load. Cross the attach boundary and one frame.
            final Runnable pending = action;
            target.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {
                    view.removeOnAttachStateChangeListener(this);
                    view.postOnAnimation(pending);
                }
                @Override public void onViewDetachedFromWindow(View view) {}
            });
        }
    }

    private void showSearchEngineDialog() {
        showSearchEngineDialog(this);
    }

    private void showSearchEngineDialog(final Runnable returnAction) {
        SettingsDialogReturn back = new SettingsDialogReturn(returnAction);
        final List<SearchEngineStore.Engine> custom = searchEngines.customEngines();
        final String[] values = new String[custom.size() + 4];
        final String[] labels = new String[values.length];
        values[0] = "google"; labels[0] = "Google";
        values[1] = "baidu"; labels[1] = getString(R.string.settings_search_engine_baidu);
        values[2] = "bing"; labels[2] = "Bing";
        for (int i = 0; i < custom.size(); i++) {
            values[i + 3] = custom.get(i).id;
            labels[i + 3] = custom.get(i).name;
        }
        values[values.length - 1] = "";
        labels[labels.length - 1] = getString(R.string.settings_search_action_add_custom);
        int checked = -1;
        for (int i = 0; i < values.length - 1; i++) if (values[i].equals(searchEngine)) checked = i;
        showChoiceSheet(getString(R.string.settings_search_default_title), getString(R.string.settings_search_subtitle_shared), labels, checked,
                new Runnable() {
                    @Override public void run() { continueSettingsPanel(returnAction); }
                }, new ChoiceHandler() {
            @Override public void onChoice(int which) {
                if (which == values.length - 1) {
                    showCustomSearchEditor(null, returnAction);
                    return;
                }
                setSearchEngine(values[which]);
                if (isHomeUrl(currentPageUrl)) showHome();
                continueSettingsPanel(returnAction);
            }
        });
    }

    /**
     * C-05: the list and the per-engine actions are self-drawn sheets like every other settings
     * panel. The platform list dialog had its own typography and no pull-down dismissal, and a
     * platform list cannot mark the current default with the "✓ … 当前选择" convention.
     */
    private void showCustomSearchList(final Runnable returnAction) {
        final List<SearchEngineStore.Engine> engines = searchEngines.customEngines();
        String[] labels = new String[engines.size() + 1];
        int[] icons = new int[labels.length];
        int[] kinds = new int[labels.length];
        for (int i = 0; i < engines.size(); i++) {
            SearchEngineStore.Engine item = engines.get(i);
            boolean current = item.id.equals(searchEngine);
            labels[i] = (current ? getString(R.string.settings_search_row_current_prefix) : "")
                    + item.name + "\n" + item.template
                    + (current ? getString(R.string.settings_search_row_current_suffix) : "");
            icons[i] = BrowserIconView.SEARCH;
            kinds[i] = SHEET_ROW_ACTION;
        }
        labels[engines.size()] = getString(R.string.settings_search_action_add);
        icons[engines.size()] = BrowserIconView.PLUS;
        kinds[engines.size()] = SHEET_ROW_ACTION;
        showActionSheet(getString(R.string.settings_search_custom_title), getString(R.string.settings_search_custom_subtitle, engines.size()), labels, icons, kinds,
                null, returnAction, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == engines.size()) showCustomSearchEditor(null, returnAction);
                        else showCustomSearchActions(engines.get(which), returnAction);
                    }
                });
    }

    private void showCustomSearchActions(final SearchEngineStore.Engine engine, final Runnable returnAction) {
        String[] actions = new String[] { getString(R.string.settings_search_set_default), getString(R.string.settings_search_rename), getString(R.string.chrome_action_delete) };
        int[] icons = new int[] { BrowserIconView.SEARCH, BrowserIconView.SETTINGS, BrowserIconView.CLOSE };
        int[] kinds = actionKinds(actions.length);
        final Runnable returnHere = new Runnable() {
            @Override public void run() { showCustomSearchList(returnAction); }
        };
        showActionSheet(engine.name, getString(R.string.settings_search_engine_label), actions, icons, kinds, null, returnHere,
                new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) {
                            setSearchEngine(engine.id);
                            if (isHomeUrl(currentPageUrl)) showHome();
                            showCustomSearchList(returnAction);
                        } else if (which == 1) {
                            showCustomSearchEditor(engine, returnAction);
                        } else {
                            confirmDeleteSearchEngine(engine, returnAction);
                        }
                    }
                });
    }

    private void confirmDeleteSearchEngine(final SearchEngineStore.Engine engine, final Runnable returnAction) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.settings_search_delete_title)).setMessage(engine.name)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        searchEngines.delete(engine.id);
                        if (engine.id.equals(searchEngine)) setSearchEngine("google");
                        cachedHomeKey = "";
                        if (isHomeUrl(currentPageUrl)) showHome();
                        showCustomSearchList(returnAction);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        showCustomSearchActions(engine, returnAction);
                    }
                }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface dialog) {
                        showCustomSearchActions(engine, returnAction);
                    }
                }).show();
    }

    private void showCustomSearchEditor(final SearchEngineStore.Engine existing, final Runnable returnAction) {
        final EditText name = new EditText(this);
        name.setHint(getString(R.string.settings_search_name_hint));
        name.setSingleLine(true);
        name.setText(existing == null ? "" : existing.name);
        final EditText address = new EditText(this);
        address.setHint("https://example.com/search?q=%s");
        address.setText(existing == null ? "" : existing.template);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), 0, dp(18), 0);
        fields.addView(name);
        fields.addView(address);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? getString(R.string.settings_search_add_title) : getString(R.string.settings_search_edit_title))
                .setMessage(getString(R.string.settings_search_template_message, "%s"))
                .setView(fields).setPositiveButton(existing == null ? getString(R.string.settings_home_action_save_and_use) : getString(R.string.chrome_action_save), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface ignored, int which) { showCustomSearchList(returnAction); }
                }).create();
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface ignored) { showCustomSearchList(returnAction); }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        String label = name.getText().toString().trim();
                        String template = address.getText().toString().trim();
                        if (label.length() == 0) { toast(getString(R.string.settings_search_name_required)); return; }
                        if (!SearchEngineStore.validTemplate(template)) { toast(getString(R.string.settings_search_template_invalid, "%s")); return; }
                        SearchEngineStore.Engine saved = existing == null
                                ? searchEngines.add(label, template)
                                : searchEngines.update(existing.id, label, template);
                        if (saved == null) { toast(getString(R.string.settings_search_save_failed)); return; }
                        if (existing == null) setSearchEngine(saved.id);
                        cachedHomeKey = "";
                        if (isHomeUrl(currentPageUrl)) showHome();
                        dialog.dismiss();
                        showCustomSearchList(returnAction);
                    }
                });
            }
        });
        dialog.show();
    }

    private void copyText(String label, String text, String confirmation) {
        android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager == null) { toast(getString(R.string.chrome_toast_clipboard_unavailable)); return; }
        manager.setPrimaryClip(android.content.ClipData.newPlainText(label == null ? "Median" : label, text == null ? "" : text));
        toast(confirmation == null || confirmation.length() == 0
                ? getString(R.string.chrome_toast_copied) : confirmation);
    }

    private void copyPageUrl() {
        String url = webView == null ? null : webView.getUrl();
        if (!isNetworkPage(url)) return;
        android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) manager.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.chrome_clip_label_page_url), url));
        toast(getString(R.string.chrome_toast_page_url_copied));
    }

    private void translatePage() {
        String url = webView == null ? null : webView.getUrl();
        if (!isNetworkPage(url)) return;
        try { loadInput("https://translate.google.com/translate?sl=auto&tl=zh-CN&u=" + URLEncoder.encode(url, "UTF-8")); }
        catch (Exception e) { toast(getString(R.string.chrome_toast_translate_url_failed)); }
    }

    private void printPage() {
        if (webView == null || !isNetworkPage(webView.getUrl())) return;
        try {
            PrintManager manager = (PrintManager) getSystemService(PRINT_SERVICE);
            if (manager != null) manager.print(safeTitle(webView.getTitle(), webView.getUrl()),
                    webView.createPrintDocumentAdapter("Median page"), new android.print.PrintAttributes.Builder().build());
        } catch (Exception e) { toast(getString(R.string.chrome_toast_print_unavailable)); }
    }

    private void showDownloadCenter() {
        try { startActivity(new Intent(this, DownloadCenterActivity.class)); }
        catch (RuntimeException error) { toast(getString(R.string.downloads_toast_open_center_failed, safeMessage(error))); }
    }

    private String downloadPolicySummary() {
        ArrayList<String> parts = new ArrayList<String>();
        if (prefs.getBoolean("download_wifi_only", false)) parts.add(getString(R.string.downloads_policy_wifi_only));
        else parts.add(getString(R.string.downloads_policy_mobile_allowed));
        if (prefs.getBoolean("download_allow_roaming", false)) parts.add(getString(R.string.downloads_policy_roaming_allowed));
        if (prefs.getBoolean("download_charging_only", false)) parts.add(getString(R.string.downloads_policy_charging_only));
        parts.add(getString(R.string.downloads_policy_engine_median));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) { if (i > 0) out.append(" · "); out.append(parts.get(i)); }
        return out.toString();
    }

    private void showDownloadSettings() {
        String[] items = new String[] {
                getString(R.string.downloads_settings_row_directory, DownloadDirectory.label(this)),
                getString(R.string.downloads_settings_row_policy, downloadPolicySummary()),
                getString(R.string.downloads_settings_row_open_center) };
        final Runnable returnHere = new Runnable() { @Override public void run() { showDownloadSettings(); } };
        showActionSheet(getString(R.string.settings_title_downloads),
                getString(R.string.downloads_settings_subtitle), items,
                new int[] { BrowserIconView.STORAGE, BrowserIconView.SETTINGS, BrowserIconView.STORAGE },
                null, null, this, new SheetHandler() {
                    @Override public void onItem(int which) {
                        if (which == 0) DownloadDirectory.showPickerDialog(MainActivity.this, DOWNLOAD_DIRECTORY_REQUEST, nightMode, returnHere);
                        else if (which == 1) showDownloadPolicy(returnHere);
                        else showDownloadCenter();
                    }
                });
    }

    private void showDownloadPolicy(final Runnable returnAction) {
        final String[] labels = new String[] { getString(R.string.downloads_policy_switch_wifi_only),
                getString(R.string.downloads_policy_switch_roaming),
                getString(R.string.downloads_policy_switch_charging_only) };
        final boolean[] checked = new boolean[] {
                prefs.getBoolean("download_wifi_only", false),
                prefs.getBoolean("download_allow_roaming", false),
                prefs.getBoolean("download_charging_only", false)
        };
        // 多选设置也走 sheet（C-05）：一行一个开关，勾掉即保存，避免"保存/取消"与其它设置页
        // 两套语义。`checked` 已由 prefs 初始化，逐项写回即可。
        int[] kinds = new int[labels.length];
        for (int i = 0; i < labels.length; i++) kinds[i] = checked[i] ? SHEET_ROW_TOGGLE_ON : SHEET_ROW_TOGGLE_OFF;
        showActionSheet(getString(R.string.downloads_policy_title),
                getString(R.string.downloads_policy_subtitle), new String[] { labels[0], labels[1], labels[2] },
                new int[] { BrowserIconView.DOWNLOAD, BrowserIconView.DOWNLOAD, BrowserIconView.DOWNLOAD },
                kinds, null, returnAction, new SheetHandler() {
                    @Override public void onItem(int which) {
                        checked[which] = !checked[which];
                        prefs.edit().putBoolean("download_wifi_only", checked[0])
                                .putBoolean("download_allow_roaming", checked[1])
                                .putBoolean("download_charging_only", checked[2]).apply();
                        toast(getString(checked[which] ? R.string.downloads_toast_switch_on
                                : R.string.downloads_toast_switch_off, labels[which]));
                        // The switch already flips in place; rebuilding the sheet would only
                        // restart the open animation and lose the scroll position.
                    }
                });
    }

    private String downloadStatusSummary(long id) {
        DownloadStore.Item item = services.downloads().get(id);
        if (item != null && item.isAdaptive()) return adaptiveDownloadStatus(item);
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (manager == null) return getString(R.string.downloads_status_unknown);
        Cursor cursor = null;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterById(id));
            if (cursor == null || !cursor.moveToFirst())
                return getString(R.string.downloads_status_record_stale);
            return downloadStatusFromCursor(cursor);
        } catch (Exception e) {
            return getString(R.string.downloads_status_unknown);
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private String adaptiveDownloadStatus(DownloadStore.Item item) {
        if (DownloadStore.STATUS_COMPLETED.equals(item.status)) {
            return item.totalBytes > 0L
                    ? getString(R.string.downloads_status_completed_size, humanBytes(item.totalBytes))
                    : getString(R.string.downloads_status_completed_long);
        }
        if (DownloadStore.STATUS_FAILED.equals(item.status)) return getString(R.string.downloads_status_failed_reason,
                    item.reason.length() == 0 ? getString(R.string.downloads_reason_unknown) : item.reason);
        if (DownloadStore.STATUS_CANCELLED.equals(item.status)) return getString(R.string.downloads_status_cancelled);
        if (DownloadStore.STATUS_PAUSED.equals(item.status)) return item.reason.length() == 0 ? getString(R.string.downloads_status_paused_default)
                    : getString(R.string.downloads_status_paused_reason, item.reason);
        if (DownloadStore.STATUS_WAITING.equals(item.status)) return item.reason.length() == 0 ? getString(R.string.downloads_status_waiting_long)
                    : item.reason;
        if (DownloadStore.STATUS_PENDING.equals(item.status)) return getString(R.string.downloads_status_preparing_long);
        long percent = DownloadCenterPolicy.progressPermille(item.downloadedBytes, item.totalBytes) / 10L;
        StringBuilder out = new StringBuilder(getString(R.string.downloads_status_downloading));
        if (item.totalBytes > 0L) out.append(" · ").append(percent).append('%');
        if (item.bytesPerSecond > 0L) out.append(" · ").append(humanBytes(item.bytesPerSecond)).append("/s");
        return out.toString();
    }

    private Map<Long, String> downloadStatusSummaries(List<DownloadStore.Item> downloads, int limit) {
        HashMap<Long, String> result = new HashMap<Long, String>();
        int count = Math.min(limit, downloads == null ? 0 : downloads.size());
        if (count == 0) return result;
        ArrayList<Long> systemIds = new ArrayList<Long>();
        for (int i = 0; i < count; i++) {
            DownloadStore.Item item = downloads.get(i);
            if (item.isAdaptive()) result.put(Long.valueOf(item.id), adaptiveDownloadStatus(item));
            else systemIds.add(Long.valueOf(item.id));
        }
        if (systemIds.size() == 0) return result;
        long[] ids = new long[systemIds.size()];
        for (int i = 0; i < systemIds.size(); i++) ids[i] = systemIds.get(i).longValue();
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (manager == null) return result;
        Cursor cursor = null;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterById(ids));
            if (cursor == null) return result;
            int idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            while (cursor.moveToNext()) result.put(Long.valueOf(cursor.getLong(idColumn)), downloadStatusFromCursor(cursor));
        } catch (Exception e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "查询下载状态失败", e);
        } finally { if (cursor != null) cursor.close(); }
        return result;
    }

    private String downloadStatusFromCursor(Cursor cursor) {
        int status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
        long current = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
        long total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
        if (status == DownloadManager.STATUS_SUCCESSFUL)
            return total > 0
                    ? getString(R.string.downloads_status_completed_size, humanBytes(total))
                    : getString(R.string.downloads_status_completed_long);
        if (status == DownloadManager.STATUS_FAILED)
            return getString(R.string.downloads_status_failed_reason, downloadReason(
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))));
        if (status == DownloadManager.STATUS_PAUSED)
            return getString(R.string.downloads_status_paused_reason, downloadReason(
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))));
        if (status == DownloadManager.STATUS_PENDING) return getString(R.string.downloads_status_waiting_long);
        return total > 0
            ? getString(R.string.downloads_status_downloading_percent,
                    DownloadCenterPolicy.progressPermille(current, total) / 10)
            : getString(R.string.downloads_status_downloading);
    }

    private void showDownloadActions(final DownloadStore.Item original) {
        final DownloadStore.Item latest = services.downloads().get(original.id);
        final DownloadStore.Item item = latest == null ? original : latest;
        String cancelLabel = item.isAdaptive()
                ? getString(R.string.downloads_action_cancel_adaptive)
                : getString(R.string.downloads_action_remove_legacy);
        String[] actions = new String[] { getString(R.string.downloads_action_open_file),
                getString(R.string.downloads_action_share_file),
                getString(R.string.downloads_action_redownload),
                getString(R.string.downloads_action_copy_address),
                getString(R.string.downloads_action_sha256),
                getString(R.string.downloads_action_details), cancelLabel,
                getString(R.string.downloads_action_forget_record) };
        int[] icons = new int[] { BrowserIconView.PLUS, BrowserIconView.SHARE, BrowserIconView.RELOAD, BrowserIconView.PLUS,
                BrowserIconView.SHIELD, BrowserIconView.STORAGE, BrowserIconView.CLOSE, BrowserIconView.CLOSE };
        showActionSheet(item.filename, downloadStatusSummary(item.id), actions, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) openDownloadedFile(item, false);
                else if (which == 1) openDownloadedFile(item, true);
                else if (which == 2) enqueueDownloadAdvanced(item.url,
                        webView == null ? null : webView.getSettings().getUserAgentString(), null,
                        item.mime, item.filename, downloadContextHeaders(webView, item.url));
                else if (which == 3) copyText(getString(R.string.downloads_clipboard_url), item.url,
                        getString(R.string.downloads_toast_url_copied));
                else if (which == 4) calculateDownloadSha256(item);
                else if (which == 5) showDownloadDetails(item);
                else if (which == 6) {
                    if (item.isAdaptive()) {
                        Intent cancel = new Intent(MainActivity.this, AdaptiveDownloadService.class);
                        cancel.setAction(AdaptiveDownloadService.ACTION_CANCEL);
                        cancel.putExtra(AdaptiveDownloadService.EXTRA_ID, item.id);
                        try { startService(cancel); } catch (RuntimeException e) {
                            if (BuildConfig.DEBUG) Log.w(TAG, "请求取消下载失败", e);
                        }
                        toast(getString(R.string.downloads_toast_cancel_requested));
                    } else {
                        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                        if (manager != null) manager.remove(item.id);
                        services.downloads().remove(item.id);
                        toast(getString(R.string.downloads_toast_task_removed));
                    }
                } else {
                    services.downloads().remove(item.id);
                    toast(getString(R.string.downloads_toast_record_removed));
                }
            }
        });
    }

    private void showDownloadDetails(DownloadStore.Item source) {
        final DownloadStore.Item refreshed = services.downloads().get(source.id);
        final DownloadStore.Item item = refreshed == null ? source : refreshed;
        String time = item.createdAt <= 0 ? getString(R.string.chrome_value_unknown) : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new java.util.Date(item.createdAt));
        String engine = item.isAdaptive()
                ? getString(R.string.downloads_engine_adaptive)
                : getString(R.string.downloads_engine_legacy);
        String progress = item.isAdaptive() ? (item.totalBytes > 0L ?
                getString(R.string.downloads_details_progress,
                humanBytes(item.downloadedBytes), humanBytes(item.totalBytes)) :
                getString(R.string.downloads_details_progress_unknown_total,
                humanBytes(item.downloadedBytes))) : "";
        String message = getString(R.string.downloads_sheet_details_message,
                downloadStatusSummary(item.id), engine, progress, item.filename,
                item.mime.length() == 0 ? getString(R.string.chrome_value_unknown) : item.mime,
                time, item.id, item.url);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.downloads_sheet_details_title)).setMessage(message)
                .setPositiveButton(getString(R.string.downloads_action_copy_url),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { copyText(getString(R.string.downloads_clipboard_url), item.url,
                        getString(R.string.downloads_toast_url_copied)); }
                }).setNegativeButton(getString(R.string.chrome_action_close), null).create();
        secureDialog(dialog);
        dialog.show();
    }

    private void calculateDownloadSha256(final DownloadStore.Item source) {
        final DownloadStore.Item refreshed = services.downloads().get(source.id);
        final DownloadStore.Item item = refreshed == null ? source : refreshed;
        final Uri uri = downloadedUri(item);
        if (uri == null) { toast(getString(R.string.downloads_toast_file_not_ready)); return; }
        if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown()) return;
        toast(getString(R.string.downloads_toast_hashing));
        executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                InputStream input = null;
                try {
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    input = getContentResolver().openInputStream(uri);
                    if (input == null) throw new IllegalStateException(getString(R.string.downloads_error_read_file));
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
                    byte[] bytes = digest.digest();
                    final String hex = HexCodec.encode(bytes, bytes.length, false, false);
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            copyText("SHA-256", hex, getString(R.string.downloads_toast_sha256_copied));
                            AlertDialog dialog = new AlertDialog.Builder(MainActivity.this).setTitle("SHA-256")
                                    .setMessage(item.filename + "\n\n" + hex).setPositiveButton(getString(R.string.chrome_action_confirm), null).create();
                            secureDialog(dialog); dialog.show();
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed) toast(getString(R.string.downloads_toast_checksum_failed, safeMessage(e)));
                        }
                    });
                } finally { NetworkSecurity.closeQuietly(input); }
            }
        });
    }

    private Uri downloadedUri(DownloadStore.Item item) {
        if (item == null) return null;
        if (item.isAdaptive()) {
            if (!DownloadStore.STATUS_COMPLETED.equals(item.status) || item.localUri.length() == 0) return null;
            try { return Uri.parse(item.localUri); } catch (RuntimeException ignored) { return null; }
        }
        DownloadManager manager = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        return manager == null ? null : manager.getUriForDownloadedFile(item.id);
    }

    private String downloadReason(int reason) {
        if (reason == DownloadManager.PAUSED_WAITING_TO_RETRY)
            return getString(R.string.downloads_sheet_reason_retry);
        if (reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK)
            return getString(R.string.downloads_reason_waiting_network);
        if (reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI)
            return getString(R.string.downloads_reason_waiting_unmetered);
        if (reason == DownloadManager.PAUSED_UNKNOWN)
            return getString(R.string.downloads_reason_unknown);
        if (reason == DownloadManager.ERROR_CANNOT_RESUME)
            return getString(R.string.downloads_sheet_reason_cannot_resume);
        if (reason == DownloadManager.ERROR_DEVICE_NOT_FOUND)
            return getString(R.string.downloads_reason_storage_unavailable);
        if (reason == DownloadManager.ERROR_FILE_ALREADY_EXISTS)
            return getString(R.string.downloads_reason_file_exists);
        if (reason == DownloadManager.ERROR_FILE_ERROR)
            return getString(R.string.downloads_sheet_reason_file_error);
        if (reason == DownloadManager.ERROR_HTTP_DATA_ERROR)
            return getString(R.string.downloads_sheet_reason_http_data);
        if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE)
            return getString(R.string.downloads_sheet_reason_insufficient_space);
        if (reason == DownloadManager.ERROR_TOO_MANY_REDIRECTS)
            return getString(R.string.downloads_sheet_reason_too_many_redirects);
        if (reason >= 400 && reason <= 599)
            return getString(R.string.downloads_sheet_reason_http_code, reason);
        return getString(R.string.downloads_sheet_reason_code, reason);
    }

    private void openDownloadedFile(DownloadStore.Item source, boolean share) {
        DownloadStore.Item refreshed = services.downloads().get(source.id);
        DownloadStore.Item item = refreshed == null ? source : refreshed;
        try {
            Uri uri = downloadedUri(item);
            if (uri == null) { toast(getString(R.string.downloads_toast_file_missing_or_removed)); return; }
            String mime = DownloadFileTypes.mimeForOpen(getContentResolver(), uri, item.filename, item.mime);
            if (!share && DownloadFileTypes.isApk(item.filename, mime) && Build.VERSION.SDK_INT >= 26 &&
                    !getPackageManager().canRequestPackageInstalls()) {
                toast(getString(R.string.downloads_toast_allow_apk_install));
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            Intent intent;
            if (share) {
                intent = new Intent(Intent.ACTION_SEND);
                intent.setType(mime);
                intent.putExtra(Intent.EXTRA_STREAM, uri);
            } else {
                intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mime);
            }
            intent.setClipData(ClipData.newRawUri(item.filename, uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            toast(share ? getString(R.string.downloads_toast_opening_share)
                    : getString(R.string.downloads_toast_opening_file, item.filename));
            startActivity(share
                    ? Intent.createChooser(intent, getString(R.string.downloads_chooser_share))
                    : intent);
        } catch (Exception e) { toast(getString(R.string.downloads_toast_open_failed)); }
    }

    private void probeAndShowMediaCenter() {
        if (webView == null || !isNetworkPage(webView.getUrl())) { showMediaCenter(); return; }
        final WebView source = webView;
        final long sequence = navigationSequence;
        final String sourceHost = currentHost();
        String probe = MediaProbeScript.build();
        try {
            source.evaluateJavascript(probe, new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    if (!isCurrentPageCallback(source, sequence)) return;
                    try {
                        Object decoded = new JSONTokener(value == null ? "[]" : value).nextValue();
                        String json = decoded instanceof String ? (String) decoded : String.valueOf(decoded);
                        JSONArray array = new JSONArray(json);
                        for (int i = 0; i < array.length(); i++) {
                            JSONObject object = array.optJSONObject(i);
                            if (object == null) continue;
                            int opaque = object.optInt("opaque", 0);
                            if (opaque > 0) {
                                mediaSniffer.noteOpaqueCount(opaque);
                                continue;
                            }
                            mediaSniffer.observe(object.optString("url", ""), object.optString("mime", ""),
                                    sourceHost, object.optString("source", "probe"),
                                    object.optInt("width", 0), object.optInt("height", 0),
                                    object.optDouble("duration", 0d));
                        }
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) Log.w(TAG, "解析媒体清单失败", e);
                    }
                    showMediaCenter();
                }
            });
        } catch (RuntimeException e) { showMediaCenter(); }
    }

    private void showMediaCenter() {
        final List<MediaResourceSniffer.Resource> resources = mediaSniffer.getAll();
        final int opaqueMedia = mediaSniffer.opaqueCount();
        String[] items = new String[resources.size() + 2];
        int[] icons = new int[items.length];
        items[0] = getString(R.string.menu_media_action_pip);
        items[1] = getString(R.string.menu_media_auto_pip,
                getString(autoPictureInPicture ? R.string.settings_value_on : R.string.settings_value_off));
        icons[0] = BrowserIconView.SPEED;
        icons[1] = BrowserIconView.SPEED;
        for (int i = 0; i < resources.size(); i++) {
            MediaResourceSniffer.Resource item = resources.get(i);
            String host = hostOf(item.url);
            String detail = item.width > 0 && item.height > 0
                    ? getString(R.string.menu_media_detail_dimensions, item.width, item.height) : "";
            if (item.duration > 0) detail += getString(R.string.menu_media_detail_duration,
                    Math.max(1, Math.round(item.duration)));
            items[i + 2] = getString(R.string.menu_media_row, item.kind, detail,
                    host.length() == 0 ? item.url : host);
            icons[i + 2] = BrowserIconView.STORAGE;
        }
        String subtitle = resources.size() == 0 ?
                (opaqueMedia > 0 ? getString(R.string.menu_media_subtitle_opaque) :
                        getString(R.string.menu_media_subtitle_empty)) :
                opaqueMedia > 0
                        ? getString(R.string.menu_media_subtitle_found_opaque, resources.size(), opaqueMedia)
                        : getString(R.string.menu_media_subtitle_found, resources.size());
        showActionSheet(getString(R.string.menu_media_title), subtitle, items, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) enterPagePictureInPicture();
                else if (which == 1) {
                    autoPictureInPicture = !autoPictureInPicture;
                    prefs.edit().putBoolean("auto_picture_in_picture", autoPictureInPicture).apply();
                    toast(getString(autoPictureInPicture ? R.string.menu_media_toast_auto_pip_on
                            : R.string.menu_media_toast_auto_pip_off));
                } else {
                    int index = which - 2;
                    if (index >= 0 && index < resources.size()) showMediaResourceActions(resources.get(index));
                }
            }
        });
    }

    private void showMediaResourceActions(final MediaResourceSniffer.Resource resource) {
        showMediaResourceActions(resource, true);
    }

    private void showMediaResourceActions(final MediaResourceSniffer.Resource resource, boolean allowManifestInspection) {
        String lowerUrl = resource.url.toLowerCase(Locale.US);
        final boolean manifest = allowManifestInspection
                && (MediaResourceSniffer.KIND_HLS.equals(resource.kind)
                || MediaResourceSniffer.KIND_DASH.equals(resource.kind)
                || MediaResourceSniffer.KIND_SMOOTH.equals(resource.kind)
                || MediaResourceSniffer.KIND_MANIFEST.equals(resource.kind)
                || resource.mime.contains("mpegurl") ||
                resource.mime.contains("dash+xml") || resource.mime.contains("vnd.ms-sstr") ||
                lowerUrl.contains(".m3u") || lowerUrl.contains(".mpd") ||
                lowerUrl.contains(".ism/manifest") || lowerUrl.contains(".isml/manifest"));
        String[] actions = manifest ? new String[] { getString(R.string.menu_media_action_inspect_manifest),
                        getString(R.string.menu_media_action_external_player),
                        getString(R.string.menu_action_external_downloader),
                        getString(R.string.menu_media_action_download),
                        getString(R.string.menu_action_open_new_tab),
                        getString(R.string.menu_media_action_copy_url),
                        getString(R.string.menu_media_action_share_url) }
                : new String[] { getString(R.string.menu_media_action_external_player),
                        getString(R.string.menu_action_external_downloader),
                        getString(R.string.menu_media_action_download),
                        getString(R.string.menu_action_open_new_tab),
                        getString(R.string.menu_media_action_copy_url),
                        getString(R.string.menu_media_action_share_url) };
        int[] icons = manifest ? new int[] { BrowserIconView.SPEED, BrowserIconView.SPEED, BrowserIconView.STORAGE, BrowserIconView.STORAGE, BrowserIconView.PLUS, BrowserIconView.PLUS, BrowserIconView.SHARE }
                : new int[] { BrowserIconView.SPEED, BrowserIconView.STORAGE, BrowserIconView.STORAGE, BrowserIconView.PLUS, BrowserIconView.PLUS, BrowserIconView.SHARE };
        showActionSheet(resource.kind, hostOf(resource.url) + " · " + resource.mime, actions, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                if (manifest && which == 0) { inspectMediaManifest(resource); return; }
                if (manifest) which--;
                if (which == 0) openMediaExternally(resource);
                else if (which == 1) sendToExternalDownloader(resource.url);
                else if (which == 2) enqueueDownload(webView, resource.url,
                        webView == null ? null : webView.getSettings().getUserAgentString(), null, resource.mime);
                else if (which == 3) openUrlInNewTab(resource.url, true);
                else if (which == 4) {
                    android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) manager.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.menu_media_clip_label), resource.url));
                    toast(getString(R.string.menu_media_toast_url_copied));
                } else {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_TEXT, resource.url);
                    try { startActivity(Intent.createChooser(share,
                            getString(R.string.menu_media_action_share_url))); } catch (Exception e) { toast(getString(R.string.menu_toast_no_share_app)); }
                }
            }
        });
    }

    private void inspectMediaManifest(final MediaResourceSniffer.Resource resource) {
        final WebView sourceView = webView;
        final long sourceSequence = navigationSequence;
        if (sourceView == null || resource == null) return;
        final HashMap<String, String> headers = new HashMap<String, String>(downloadContextHeaders(sourceView, resource.url));
        headers.put("User-Agent", sourceView.getSettings().getUserAgentString());
        headers.put("Accept", "application/vnd.apple.mpegurl, application/x-mpegurl, application/dash+xml, application/vnd.ms-sstr+xml, application/xml, text/xml, text/plain, */*");
        String cookie = CookieManager.getInstance().getCookie(resource.url);
        if (cookie != null && cookie.length() > 0) headers.put("Cookie", cookie);
        toast(getString(R.string.menu_media_toast_inspecting));
        if (!executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = NetworkSecurity.openPublicGetFollowingRedirects(
                            NetworkSecurity.parseHttpUrl(resource.url), 5000, 7000, headers);
                    int status = connection.getResponseCode();
                    if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
                    if (connection.getContentLength() > 2097152) throw new IOException(getString(R.string.menu_media_error_manifest_too_large));
                    byte[] data = NetworkSecurity.readBounded(connection.getInputStream(), 2097152,
                            getString(R.string.menu_media_error_manifest_too_large));
                    final String base = connection.getURL().toString();
                    String responseMime = connection.getContentType();
                    if (responseMime == null || responseMime.length() == 0) responseMime = resource.mime;
                    final MediaManifestParser.Playlist parsed = MediaManifestParser.parse(base, responseMime,
                            new String(data, StandardCharsets.UTF_8));
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed && isCurrentPageCallback(sourceView, sourceSequence))
                                showManifestVariants(resource, parsed);
                        }
                    });
                } catch (final Exception error) {
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed && isCurrentPageCallback(sourceView, sourceSequence))
                                toast(getString(R.string.menu_media_toast_manifest_failed, safeMessage(error)));
                        }
                    });
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        })) toast(getString(R.string.menu_media_toast_service_busy));
    }

    private void showManifestVariants(MediaResourceSniffer.Resource source, final MediaManifestParser.Playlist playlist) {
        String state = getString(playlist.encrypted ? R.string.menu_media_manifest_state
                : R.string.menu_media_manifest_state_plain,
                getString(playlist.live ? R.string.menu_media_value_live : R.string.menu_media_value_vod),
                playlist.segments);
        if (playlist.variants.size() == 0) {
            new AlertDialog.Builder(this).setTitle(getString(R.string.menu_media_manifest_title, playlist.format))
                    .setMessage(state + (playlist.encrypted
                            ? getString(R.string.menu_media_manifest_encrypted_note) : ""))
                    .setPositiveButton(getString(R.string.chrome_action_confirm), null).show();
            return;
        }
        final ArrayList<MediaResourceSniffer.Resource> variants = new ArrayList<MediaResourceSniffer.Resource>();
        String[] labels = new String[playlist.variants.size()];
        int[] icons = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            MediaManifestParser.Variant parsed = playlist.variants.get(i);
            MediaResourceSniffer.Resource item = new MediaResourceSniffer.Resource();
            item.url = parsed.url;
            item.mime = "HLS".equals(playlist.format) ? "application/vnd.apple.mpegurl" :
                    ("DASH".equals(playlist.format) ? "application/dash+xml" : "application/vnd.ms-sstr+xml");
            item.kind = getString(R.string.menu_media_variant_kind, playlist.format);
            item.pageHost = source.pageHost;
            labels[i] = parsed.label;
            icons[i] = BrowserIconView.SPEED;
            variants.add(item);
            mediaSniffer.observe(item.url, item.mime, item.pageHost);
        }
        showActionSheet(getString(R.string.menu_media_manifest_variants_title, playlist.format),
                state, labels, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which >= 0 && which < variants.size()) showMediaResourceActions(variants.get(which), false);
            }
        });
    }

    private void openMediaExternally(MediaResourceSniffer.Resource resource) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse(resource.url), resource.mime.length() == 0 ? "video/*" : resource.mime);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) { toast(getString(R.string.menu_media_toast_no_player)); }
    }

    /**
     * Gives URL-only download clients (1DM, ADM, etc.) a safe hand-off. Cookies,
     * Authorization headers and the WebView profile are intentionally not shared.
     */
    private void sendToExternalDownloader(String url) {
        try {
            final ArrayList<Intent> candidates = ExternalDownloadIntents.candidates(this, url);
            if (candidates.isEmpty()) { toast(getString(R.string.downloads_toast_no_external_app)); return; }
            new AlertDialog.Builder(this).setTitle(getString(R.string.downloads_chooser_external_title))
                    .setItems(ExternalDownloadIntents.labels(this, candidates), new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try { startActivity(candidates.get(which)); }
                            catch (ActivityNotFoundException error) { toast(getString(R.string.downloads_toast_external_gone)); }
                            catch (RuntimeException error) { toast(getString(R.string.downloads_toast_external_failed, safeMessage(error))); }
                        }
                    }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.downloads_toast_no_external_downloader));
        } catch (Exception e) {
            toast(getString(R.string.downloads_toast_external_failed, safeMessage(e)));
        }
    }

    private void enterPagePictureInPicture() {
        if (webView == null || !isNetworkPage(currentPageUrl)) { toast(getString(R.string.menu_media_toast_pip_unavailable)); return; }
        try {
            PictureInPictureParams params = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build();
            if (!enterPictureInPictureMode(params)) toast(getString(R.string.menu_media_toast_pip_denied));
        } catch (Exception e) { toast(getString(R.string.menu_media_toast_pip_failed, safeMessage(e))); }
    }

    private void showPageScriptCommands() {
        if (webView == null || !isNetworkPage(currentPageUrl)) { toast(getString(R.string.menu_script_command_toast_no_page)); return; }
        final WebView source = webView;
        final long sequence = navigationSequence;
        final String sourceUrl = currentPageUrl;
        final String token = scriptBridgeTokens.get(source);
        if (token == null || token.length() < 32) { toast(getString(R.string.menu_script_command_toast_no_bridge)); return; }
        StringBuilder query = new StringBuilder("(function(){var a=[];");
        for (UserScriptStore.Script script : scriptStore.getAll()) {
            if (!script.enabled || !scriptStore.matchesUrl(script.id, sourceUrl)) continue;
            String objectName = UserScriptStore.dispatchObjectName(token, script.id);
            query.append("try{var d=window[").append(JSONObject.quote(objectName)).append("];if(d&&typeof d.menus==='function'){var m=d.menus(")
                    .append(JSONObject.quote(token)).append(");if(Array.isArray(m))m.forEach(function(x){x.scriptId=")
                    .append(JSONObject.quote(script.id)).append(";a.push(x);});}}catch(_){}");
        }
        query.append("return JSON.stringify(a);})();");
        try {
            source.evaluateJavascript(query.toString(), new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    if (!isCurrentPageCallback(source, sequence) || !token.equals(scriptBridgeTokens.get(source))) return;
                    try {
                        Object decoded = new JSONTokener(value == null ? "[]" : value).nextValue();
                        String raw = decoded instanceof String ? (String) decoded : String.valueOf(decoded);
                        final JSONArray commands = new JSONArray(raw);
                        if (commands.length() == 0) { toast(getString(R.string.menu_script_command_toast_none)); return; }
                        String[] items = new String[commands.length()];
                        int[] icons = new int[commands.length()];
                        for (int i = 0; i < commands.length(); i++) {
                            JSONObject command = commands.optJSONObject(i);
                            items[i] = (command == null
                                    ? getString(R.string.menu_script_command_title)
                                    : command.optString("caption", getString(R.string.menu_script_command_title))) +
                                    (command == null || command.optString("script", "").length() == 0 ? ""
                                            : " · " + command.optString("script", ""));
                            icons[i] = BrowserIconView.SCRIPT;
                        }
                        showActionSheet(getString(R.string.menu_script_command_title),
                                hostOf(sourceUrl), items, icons, new SheetHandler() {
                            @Override public void onItem(int which) {
                                JSONObject command = commands.optJSONObject(which);
                                if (command == null || !isCurrentPageCallback(source, sequence) ||
                                        !token.equals(scriptBridgeTokens.get(source))) return;
                                String scriptId = command.optString("scriptId", "");
                                String id = command.optString("id", "");
                                if (!scriptStore.matchesUrl(scriptId, source.getUrl())) return;
                                String objectName = UserScriptStore.dispatchObjectName(token, scriptId);
                                String run = "(function(){var d=window[" + JSONObject.quote(objectName) + "];if(d&&typeof d.runMenu==='function')d.runMenu(" +
                                        JSONObject.quote(token) + "," + JSONObject.quote(id) + ");})();";
                                try { source.evaluateJavascript(run, null); } catch (RuntimeException e) {
                                    if (BuildConfig.DEBUG) Log.w(TAG, "执行脚本菜单命令失败", e);
                                }
                            }
                        });
                    } catch (Exception e) { toast(getString(R.string.menu_script_command_toast_read_failed)); }
                }
            });
        } catch (RuntimeException e) { toast(getString(R.string.menu_script_command_toast_unsupported)); }
    }

    private String triStateLabel(int value, String inherit) {
        return value == SiteSettingsStore.ALLOW ? getString(R.string.settings_site_value_allow) : (value == SiteSettingsStore.BLOCK ? getString(R.string.chrome_action_block) : inherit);
    }

    private int nextTriState(int value) {
        if (value == SiteSettingsStore.INHERIT) return SiteSettingsStore.ALLOW;
        if (value == SiteSettingsStore.ALLOW) return SiteSettingsStore.BLOCK;
        return SiteSettingsStore.INHERIT;
    }

    private String searchEngineLabel() {
        return searchEngines == null ? "Google" : searchEngines.label(searchEngine);
    }

    private void showPerformancePanel() {
        showPerformancePanel(this);
    }

    private void showPerformancePanel(final Runnable backAction) {
        // B-09: the current mode is marked in the row ("✓ … 当前选择") instead of being implied by
        // the subtitle, and the old fake switch became plain reference text — ad blocking and
        // navigation protection are not configurable from here, so nothing invites a tap.
        String[] modes = new String[] {
                performanceModeRow(getString(R.string.settings_performance_mode_smooth), MODE_PERFORMANCE),
                performanceModeRow(getString(R.string.settings_performance_mode_standard), MODE_STANDARD),
                performanceModeRow(getString(R.string.settings_performance_mode_power_save), MODE_POWER_SAVE),
                getString(R.string.settings_performance_note),
                getString(R.string.settings_performance_release_memory)
        };
        int[] icons = new int[] { BrowserIconView.SPEED, BrowserIconView.HOME, BrowserIconView.SHIELD, BrowserIconView.SHIELD, BrowserIconView.STORAGE };
        int[] kinds = new int[] { SHEET_ROW_ACTION, SHEET_ROW_ACTION, SHEET_ROW_ACTION,
                SHEET_ROW_NOTE, SHEET_ROW_ACTION };
        showActionSheet(getString(R.string.settings_performance_schedule), getString(R.string.settings_performance_subtitle, modeLabel()), modes, icons,
                kinds, null, backAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 4) {
                    releaseInactiveTabStates();
                    if (services != null) services.trimMemory();
                    toast(getString(R.string.settings_performance_toast_released));
                    return;
                }
                setPerformanceMode(which == 0 ? MODE_PERFORMANCE : (which == 2 ? MODE_POWER_SAVE : MODE_STANDARD));
                postAfterUiTransition(new Runnable() {
                    @Override public void run() { showPerformancePanel(backAction); }
                });
            }
        });
    }

    /** One performance-mode row, marked when it is the mode already in effect. */
    private String performanceModeRow(String label, String mode) {
        return mode.equals(performanceMode) ? getString(R.string.settings_performance_mode_current, label) : label;
    }

    private void setPerformanceMode(String mode) {
        if (!MODE_PERFORMANCE.equals(mode) && !MODE_POWER_SAVE.equals(mode)) mode = MODE_STANDARD;
        if (mode.equals(performanceMode)) return;
        performanceMode = mode;
        prefs.edit().putString("performance_mode", performanceMode).apply();
        applyPerformanceMode();
        renderedProgress = -1;
        renderedAddress = null;
        renderedBackEnabled = null;
        renderedForwardEnabled = null;
        renderedTabCount = null;
        renderedShieldActive = null;
        requestChromeUpdate();
        toast(getString(R.string.settings_performance_toast_switched, modeLabel()));
    }

    private String modeLabel() {
        if (MODE_PERFORMANCE.equals(performanceMode)) return getString(R.string.settings_performance_mode_smooth);
        if (MODE_POWER_SAVE.equals(performanceMode)) return getString(R.string.settings_performance_mode_power_save);
        return getString(R.string.settings_performance_mode_standard);
    }

    /** The mode name without the "模式"/"mode" noun, for compound labels. */
    private String modeShortLabel() {
        if (MODE_PERFORMANCE.equals(performanceMode))
            return getString(R.string.settings_performance_mode_fluent_short);
        if (MODE_POWER_SAVE.equals(performanceMode))
            return getString(R.string.settings_performance_mode_power_save_short);
        return getString(R.string.settings_performance_mode_standard_short);
    }

    private boolean reduceMotion() {
        if (MODE_POWER_SAVE.equals(performanceMode)) return true;
        // The platform's "remove animations" switch (also what TalkBack users enable) must win over
        // the app's own motion layer; before this the setting only shortened durations.
        try {
            return Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private int scriptThreadPriority() {
        // Parsing subscriptions and preparing userscripts must never compete with WebView's
        // renderer or Android's UI thread, including in the performance preset.
        return Process.THREAD_PRIORITY_BACKGROUND;
    }

    private int progressStep() {
        return MODE_POWER_SAVE.equals(performanceMode) ? 12 : 8;
    }

    private void showScriptCenter() {
        showScriptCenter(scriptCenterBackAction);
    }

    private void showScriptCenter(final Runnable backAction) {
        scriptCenterBackAction = backAction;
        final List<UserScriptStore.Script> scripts = scriptStore.getAll();
        final int actions = 4;
        String[] items = new String[actions + scripts.size()];
        int[] icons = new int[items.length];
        int[] kinds = new int[items.length];
        String[] sections = new String[items.length];
        items[0] = getString(R.string.menu_script_row_browse);
        items[1] = getString(R.string.menu_script_row_site);
        items[2] = getString(R.string.menu_script_row_paste);
        items[3] = getString(R.string.menu_script_row_update_all);
        icons[0] = BrowserIconView.SEARCH;
        icons[1] = BrowserIconView.SEARCH;
        icons[2] = BrowserIconView.PLUS;
        icons[3] = BrowserIconView.RELOAD;
        for (int i = 0; i < actions; i++) kinds[i] = SHEET_ROW_ACTION;
        sections[0] = getString(R.string.menu_script_section_get);
        for (int i = 0; i < scripts.size(); i++) {
            UserScriptStore.Script script = scripts.get(i);
            String version = script.version.length() == 0 ? "" : " · v" + script.version;
            items[i + actions] = getString(R.string.menu_script_row_installed, script.name, version,
                    getString(script.enabled ? R.string.settings_home_value_enabled
                            : R.string.settings_home_value_disabled),
                    script.matches.size(), script.runAt);
            icons[i + actions] = BrowserIconView.SCRIPT;
            kinds[i + actions] = SHEET_ROW_NAVIGATE;
        }
        if (scripts.size() > 0) sections[actions] = getString(R.string.menu_script_section_installed, scripts.size());
        String subtitle = scripts.size() == 0 ? getString(R.string.menu_script_subtitle_empty) :
                getString(R.string.menu_script_subtitle, enabledScriptCount());
        showActionSheet(getString(R.string.settings_row_user_scripts), subtitle, items, icons, kinds, sections, backAction,
                new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) loadNetworkUrl(webView, "https://greasyfork.org/zh-CN/scripts");
                else if (which == 1) {
                    String host = currentHost();
                    loadNetworkUrl(webView, host.length() == 0 || isHomeUrl(webView.getUrl()) ?
                            "https://greasyfork.org/zh-CN/scripts" :
                            "https://greasyfork.org/zh-CN/scripts/by-site/" + host);
                } else if (which == 2) showScriptImportDialog();
                else if (which == 3) updateAllUserScripts();
                else showScriptDetails(scripts.get(which - actions));
            }
        });
    }

    private void showScriptImportDialog() {
        final EditText input = new EditText(this);
        input.setHint(getString(R.string.menu_script_import_hint));
        input.setSingleLine(false);
        input.setMinLines(3);
        input.setMaxLines(8);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(dp(16), dp(8), dp(16), dp(8));
        String clipboard = clipboardText();
        if (UserScriptInstallPolicy.looksLikeInstallUrl(clipboard) ||
                UserScriptInstallPolicy.isSourceText(clipboard)) input.setText(clipboard);
        final SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showScriptCenter(); }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_script_import_title))
                .setMessage(getString(R.string.menu_script_import_message))
                .setView(input)
                .setPositiveButton(getString(R.string.menu_script_import_action), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), back)
                .create();
        dialog.setOnCancelListener(back);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String value = input.getText().toString().trim();
                        if (UserScriptInstallPolicy.isSourceText(value)) {
                            dialog.dismiss();
                            installScriptFromSource(value);
                            return;
                        }
                        try {
                            NetworkSecurity.parseHttpsUrl(value);
                            dialog.dismiss();
                            installScriptFromUrl(value);
                        } catch (Exception invalid) {
                            input.setError(getString(R.string.menu_script_import_invalid));
                        }
                    }
                });
            }
        });
        dialog.show();
    }

    private String clipboardText() {
        ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager == null || !manager.hasPrimaryClip() || manager.getPrimaryClip() == null ||
                manager.getPrimaryClip().getItemCount() == 0) return "";
        CharSequence text = manager.getPrimaryClip().getItemAt(0).coerceToText(this);
        return text == null ? "" : text.toString().trim();
    }

    private void installScriptFromUrl(final String sourceUrl) {
        final String normalizedSourceUrl;
        try { normalizedSourceUrl = NetworkSecurity.parseHttpsUrl(sourceUrl).toString(); }
        catch (Exception invalidUrl) {
            toast(getString(R.string.menu_script_toast_https_only));
            return;
        }
        if (scriptDownloadInProgress) {
            toast(getString(R.string.menu_script_toast_busy));
            return;
        }
        scriptDownloadInProgress = true;
        toast(getString(R.string.menu_script_toast_reading));
        final String userAgent = webView.getSettings().getUserAgentString();
        if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown()) {
            scriptDownloadInProgress = false;
            toast(getString(R.string.menu_script_toast_service_unavailable));
            return;
        }
        if (!executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                try { Process.setThreadPriority(scriptThreadPriority()); } catch (RuntimeException ignored) {}
                try {
                    final UserScriptStore.Script script = downloadAndPrepareUserScript(normalizedSourceUrl, userAgent);
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            // A network task may finish after Android has torn down this
                            // Activity. Do not attach a dialog to the dead window.
                            if (activityDestroyed) return;
                            showScriptInstallConfirmation(script);
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed) toast(getString(R.string.menu_script_toast_install_failed, safeMessage(e)));
                        }
                    });
                } finally {
                    scriptDownloadInProgress = false;
                }
            }
        })) scriptDownloadInProgress = false;
    }

    private void installScriptFromSource(final String source) {
        if (!UserScriptInstallPolicy.isSourceText(source)) {
            toast(getString(R.string.menu_script_toast_invalid_source));
            return;
        }
        if (scriptDownloadInProgress) {
            toast(getString(R.string.menu_script_toast_busy));
            return;
        }
        scriptDownloadInProgress = true;
        toast(getString(R.string.menu_script_toast_checking));
        final String userAgent = webView == null ? "MedianBrowser" : webView.getSettings().getUserAgentString();
        if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown()) {
            scriptDownloadInProgress = false;
            toast(getString(R.string.menu_script_toast_service_unavailable));
            return;
        }
        if (!executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                try { Process.setThreadPriority(scriptThreadPriority()); } catch (RuntimeException ignored) {}
                try {
                    final UserScriptStore.Script script = prepareUserScriptSource(source, "", userAgent);
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (activityDestroyed) return;
                            showScriptInstallConfirmation(script);
                        }
                    });
                } catch (final Exception error) {
                    uiHandler.post(new Runnable() {
                        @Override public void run() {
                            if (!activityDestroyed) toast(getString(R.string.menu_script_toast_install_failed, safeMessage(error)));
                        }
                    });
                } finally {
                    scriptDownloadInProgress = false;
                }
            }
        })) scriptDownloadInProgress = false;
    }

    private UserScriptStore.Script downloadAndPrepareUserScript(String sourceUrl, String userAgent) throws Exception {
        FetchedScriptBytes fetched = fetchUserScriptBytes(sourceUrl, userAgent, 16 * 1024 * 1024, getString(R.string.menu_script_fetch_label));
        return prepareUserScriptSource(new String(fetched.data, StandardCharsets.UTF_8), fetched.finalUrl, userAgent);
    }

    private UserScriptStore.Script prepareUserScriptSource(String source, String baseUrl, String userAgent) throws Exception {
        final UserScriptStore.Script parsed = scriptStore.parseUserScript(source, baseUrl);
        if (parsed.requires.size() > UserScriptStore.MAX_DEPENDENCIES || parsed.resources.size() > UserScriptStore.MAX_RESOURCES)
            throw new IllegalArgumentException(getString(R.string.menu_script_error_dependency_limit));
        if (parsed.updateUrl.length() > 0 && !"none".equalsIgnoreCase(parsed.updateUrl))
            parsed.updateUrl = resolveHttpsUrl(baseUrl, parsed.updateUrl, "@updateURL");
        if (parsed.downloadUrl.length() > 0 && !"none".equalsIgnoreCase(parsed.downloadUrl))
            parsed.downloadUrl = resolveHttpsUrl(baseUrl, parsed.downloadUrl, "@downloadURL");

        final ArrayList<String> requireUrls = new ArrayList<String>();
        final ArrayList<Future<FetchedScriptBytes>> downloads = new ArrayList<Future<FetchedScriptBytes>>();
        try {
            for (String requireUrl : parsed.requires) {
                final String resolved = resolveHttpsUrl(baseUrl, requireUrl, "@require");
                requireUrls.add(resolved);
                downloads.add(submitScriptAsset(resolved, userAgent, "@require"));
            }
            final int resourceOffset = downloads.size();
            for (UserScriptStore.Script.Resource resource : parsed.resources) {
                final String resolved = resolveHttpsUrl(baseUrl, resource.url, "@resource");
                resource.url = resolved;
                downloads.add(submitScriptAsset(resolved, userAgent, "@resource"));
            }

            StringBuilder dependencies = new StringBuilder();
            long assetBytes = 0L;
            for (int i = 0; i < requireUrls.size(); i++) {
                FetchedScriptBytes dependency = awaitScriptAsset(downloads.get(i));
                downloads.set(i, null);
                assetBytes += dependency.data.length;
                if (assetBytes > SCRIPT_ASSET_TOTAL_MAX_BYTES) throw new IllegalArgumentException(getString(R.string.menu_script_error_dependency_size));
                String resolved = requireUrls.get(i);
                dependencies.append("\n/* @require ").append(resolved.replace("*/", "* /")).append(" */\n")
                        .append(new String(dependency.data, StandardCharsets.UTF_8)).append('\n');
            }
            parsed.requireCode = dependencies.toString();
            for (int i = 0; i < parsed.resources.size(); i++) {
                UserScriptStore.Script.Resource resource = parsed.resources.get(i);
                int index = resourceOffset + i;
                FetchedScriptBytes data = awaitScriptAsset(downloads.get(index));
                downloads.set(index, null);
                assetBytes += data.data.length;
                if (assetBytes > SCRIPT_ASSET_TOTAL_MAX_BYTES) throw new IllegalArgumentException(getString(R.string.menu_script_error_resource_size));
                resource.mime = guessResourceMime(resource.url);
                resource.base64 = android.util.Base64.encodeToString(data.data, android.util.Base64.NO_WRAP);
            }
        } catch (Exception failure) {
            for (Future<FetchedScriptBytes> download : downloads) if (download != null) download.cancel(true);
            throw failure;
        }
        return parsed;
    }

    private Future<FetchedScriptBytes> submitScriptAsset(final String url, final String userAgent,
                                                          final String label) {
        if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown())
            throw new RejectedExecutionException(
                    getString(R.string.menu_script_toast_service_unavailable));
        return scriptNetworkExecutor.submit(new Callable<FetchedScriptBytes>() {
            @Override public FetchedScriptBytes call() throws Exception {
                try { Process.setThreadPriority(scriptThreadPriority()); } catch (RuntimeException ignored) {}
                return fetchUserScriptBytes(url, userAgent, SCRIPT_ASSET_MAX_BYTES, label);
            }
        });
    }

    private FetchedScriptBytes awaitScriptAsset(Future<FetchedScriptBytes> future) throws Exception {
        try {
            return future.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(getString(R.string.menu_script_error_read_cancelled), interrupted);
        } catch (ExecutionException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException(getString(R.string.menu_script_error_dependency_read), cause);
        }
    }

    private FetchedScriptBytes fetchUserScriptBytes(String sourceUrl, String userAgent, int maxBytes,
                                                     String label) throws Exception {
        URL parsed = NetworkSecurity.parseHttpsUrl(sourceUrl);
        Exception lastFailure = null;
        for (int attempt = 0; attempt < UserScriptInstallPolicy.MAX_FETCH_ATTEMPTS; attempt++) {
            HttpURLConnection connection = null;
            try {
                HashMap<String, String> headers = new HashMap<String, String>();
                headers.put("User-Agent", userAgent == null ? "MedianBrowser/2.0" : userAgent);
                headers.put("Accept", "text/javascript, application/javascript, text/plain, */*");
                headers.put("Cache-Control", "no-cache");
                connection = NetworkSecurity.openPublicHttpsGetFollowingRedirects(parsed,
                        UserScriptInstallPolicy.connectTimeoutMs(attempt),
                        UserScriptInstallPolicy.readTimeoutMs(attempt), headers);
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) {
                    if (!UserScriptInstallPolicy.retryableHttpStatus(status) ||
                            attempt + 1 >= UserScriptInstallPolicy.MAX_FETCH_ATTEMPTS)
                        throw new IllegalArgumentException(getString(R.string.menu_script_error_fetch_http, label, status));
                    lastFailure = new IOException("HTTP " + status);
                } else {
                    int declared = connection.getContentLength();
                    if (declared > maxBytes) throw new IllegalArgumentException(getString(R.string.menu_script_error_content_too_large, label));
                    byte[] data = NetworkSecurity.readBounded(connection.getInputStream(), maxBytes,
                            getString(R.string.menu_script_error_content_too_large, label));
                    return new FetchedScriptBytes(data, connection.getURL().toString());
                }
            } catch (Exception failure) {
                lastFailure = failure;
                if (!UserScriptInstallPolicy.retryableFailure(failure) ||
                        attempt + 1 >= UserScriptInstallPolicy.MAX_FETCH_ATTEMPTS) {
                    if (UserScriptInstallPolicy.retryableFailure(failure))
                        throw new IOException(getString(R.string.menu_script_error_fetch_timeout, label), failure);
                    throw failure;
                }
            } finally {
                if (connection != null) connection.disconnect();
            }
            try { Thread.sleep(UserScriptInstallPolicy.retryDelayMs(attempt)); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(getString(R.string.menu_script_error_read_cancelled), interrupted);
            }
        }
        throw new IOException(getString(R.string.menu_script_error_fetch_failed, label), lastFailure);
    }

    private String resolveHttpsUrl(String baseUrl, String candidate, String label) throws Exception {
        String resolved = baseUrl == null || baseUrl.length() == 0
                ? NetworkSecurity.parseHttpsUrl(candidate).toString()
                : new URL(new URL(baseUrl), candidate).toString();
        if (!resolved.startsWith("https://")) throw new IllegalArgumentException(getString(R.string.menu_script_error_https_only, label, resolved));
        return resolved;
    }

    private static final class FetchedScriptBytes {
        final byte[] data;
        final String finalUrl;
        FetchedScriptBytes(byte[] data, String finalUrl) {
            this.data = data;
            this.finalUrl = finalUrl;
        }
    }

    private String guessResourceMime(String url) {
        String lower = url.toLowerCase(Locale.US);
        if (lower.matches(".*\\.(css)(?:[?#].*)?$")) return "text/css";
        if (lower.matches(".*\\.(js|mjs)(?:[?#].*)?$")) return "text/javascript";
        if (lower.matches(".*\\.(json)(?:[?#].*)?$")) return "application/json";
        if (lower.matches(".*\\.(png)(?:[?#].*)?$")) return "image/png";
        if (lower.matches(".*\\.(jpe?g)(?:[?#].*)?$")) return "image/jpeg";
        if (lower.matches(".*\\.(svg)(?:[?#].*)?$")) return "image/svg+xml";
        if (lower.matches(".*\\.(webp)(?:[?#].*)?$")) return "image/webp";
        if (lower.matches(".*\\.(txt|md|html?)(?:[?#].*)?$")) return "text/plain;charset=utf-8";
        return "application/octet-stream";
    }

    private void updateAllUserScripts() {
        updateUserScripts(scriptStore.getAll());
    }

    private void updateOneUserScript(UserScriptStore.Script script) {
        ArrayList<UserScriptStore.Script> scripts = new ArrayList<UserScriptStore.Script>();
        scripts.add(script);
        updateUserScripts(scripts);
    }

    private void updateUserScripts(final List<UserScriptStore.Script> scripts) {
        if (scriptDownloadInProgress) { toast(getString(R.string.menu_script_toast_task_running)); return; }
        if (scripts == null || scripts.size() == 0) { toast(getString(R.string.menu_script_toast_nothing_to_check)); return; }
        scriptDownloadInProgress = true;
        toast(getString(R.string.menu_script_toast_checking_updates));
        final String userAgent = webView == null ? "MedianBrowser" : webView.getSettings().getUserAgentString();
        if (scriptNetworkExecutor == null || scriptNetworkExecutor.isShutdown()) {
            scriptDownloadInProgress = false;
            toast(getString(R.string.menu_script_toast_service_unavailable));
            return;
        }
        if (!executeTask(scriptNetworkExecutor, new Runnable() {
            @Override public void run() {
                try { Process.setThreadPriority(scriptThreadPriority()); } catch (RuntimeException ignored) {}
                try {
                int checked = 0;
                int updated = 0;
                int failed = 0;
                int skipped = 0;
                ArrayList<UserScriptStore.Script> pendingSaves = new ArrayList<UserScriptStore.Script>();
                for (UserScriptStore.Script existing : scripts) {
                    String source = preferredUpdateUrl(existing);
                    if (!source.startsWith("https://")) { skipped++; continue; }
                    try {
                        UserScriptStore.Script candidate = downloadAndPrepareUserScript(source, userAgent);
                        checked++;
                        long now = System.currentTimeMillis();
                        int versionOrder = compareVersions(candidate.version, existing.version);
                        boolean changed = !candidate.code.equals(existing.code) || !candidate.requireCode.equals(existing.requireCode) ||
                                !resourceSignature(candidate).equals(resourceSignature(existing));
                        boolean shouldUpdate = versionOrder > 0 || (versionOrder == 0 && changed);
                        if (shouldUpdate) {
                            candidate.id = existing.id;
                            candidate.installedAt = existing.installedAt == 0L ? now : existing.installedAt;
                            candidate.updatedAt = now;
                            candidate.lastUpdateCheck = now;
                            candidate.enabled = existing.enabled;
                            pendingSaves.add(candidate);
                            updated++;
                        } else {
                            existing.lastUpdateCheck = now;
                            pendingSaves.add(existing);
                        }
                    } catch (Exception ignored) {
                        failed++;
                    }
                }
                // onDestroy() closes the store while an in-flight fetch is winding down.
                // Avoid writing through that closed instance and avoid posting a dialog to a
                // destroyed Activity.
                if (activityDestroyed || scriptStore == null) return;
                scriptStore.saveBatch(pendingSaves);
                final int finalChecked = checked;
                final int finalUpdated = updated;
                final int finalFailed = failed;
                final int finalSkipped = skipped;
                scriptDownloadInProgress = false;
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (activityDestroyed) return;
                        String result = getString(R.string.menu_script_toast_update_result,
                                finalChecked, finalUpdated);
                        if (finalSkipped > 0)
                            result += getString(R.string.menu_script_toast_update_skipped, finalSkipped);
                        if (finalFailed > 0)
                            result += getString(R.string.menu_script_toast_update_failed, finalFailed);
                        toast(result);
                        if (finalUpdated > 0) refreshUserScriptRegistrations(true);
                    }
                });
                } catch (RuntimeException ignored) {
                    // The store can be closed while an update is winding down during Activity
                    // destruction. The finally block below releases the in-progress gate.
                } finally {
                    scriptDownloadInProgress = false;
                }
            }
        })) scriptDownloadInProgress = false;
    }

    private String preferredUpdateUrl(UserScriptStore.Script script) {
        if (script == null) return "";
        if ("none".equalsIgnoreCase(script.updateUrl) || "none".equalsIgnoreCase(script.downloadUrl)) return "";
        if (script.downloadUrl.length() > 0) return script.downloadUrl;
        if (script.sourceUrl.length() > 0) return script.sourceUrl;
        if (script.updateUrl.length() > 0) return script.updateUrl;
        return script.sourceUrl;
    }

    private int compareVersions(String left, String right) {
        String l = left == null ? "" : left.trim();
        String r = right == null ? "" : right.trim();
        int plus = l.indexOf('+'); if (plus >= 0) l = l.substring(0, plus);
        plus = r.indexOf('+'); if (plus >= 0) r = r.substring(0, plus);
        String[] lp = l.split("-", 2);
        String[] rp = r.split("-", 2);
        String[] a = lp[0].split("[._]");
        String[] b = rp[0].split("[._]");
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            String av = i < a.length ? a[i] : "0";
            String bv = i < b.length ? b[i] : "0";
            int comparison = compareVersionPart(av, bv, false);
            if (comparison != 0) return comparison;
        }
        boolean aPre = lp.length > 1 && lp[1].length() > 0;
        boolean bPre = rp.length > 1 && rp[1].length() > 0;
        if (aPre != bPre) return aPre ? -1 : 1;
        if (!aPre) return 0;
        a = lp[1].split("[._-]");
        b = rp[1].split("[._-]");
        count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            if (i >= a.length) return -1;
            if (i >= b.length) return 1;
            int comparison = compareVersionPart(a[i], b[i], true);
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    private int compareVersionPart(String left, String right, boolean numericBeforeText) {
        boolean leftNumber = left.matches("[0-9]+");
        boolean rightNumber = right.matches("[0-9]+");
        if (leftNumber && rightNumber) {
            try { return Long.compare(Long.parseLong(left), Long.parseLong(right)); }
            catch (NumberFormatException ignored) {
                if (left.length() != right.length()) return left.length() < right.length() ? -1 : 1;
                return left.compareTo(right);
            }
        }
        if (numericBeforeText && leftNumber != rightNumber) return leftNumber ? -1 : 1;
        return left.compareToIgnoreCase(right);
    }

    private String resourceSignature(UserScriptStore.Script script) {
        StringBuilder value = new StringBuilder();
        for (UserScriptStore.Script.Resource resource : script.resources) {
            value.append(resource.name).append(':').append(resource.url).append(':').append(UrlCleaner.stableId(resource.base64)).append(';');
        }
        return value.toString();
    }

    private void showScriptInstallConfirmation(final UserScriptStore.Script script) {
        StringBuilder scope = new StringBuilder();
        int count = Math.min(6, script.matches.size());
        for (int i = 0; i < count; i++) scope.append("\n• ").append(script.matches.get(i));
        if (script.matches.size() > count)
            scope.append(getString(R.string.menu_script_scope_more, script.matches.size() - count));
        StringBuilder grants = new StringBuilder();
        int grantCount = Math.min(6, script.grants.size());
        for (int i = 0; i < grantCount; i++)
            grants.append(i == 0 ? "" : getString(R.string.menu_script_grant_separator))
                    .append(script.grants.get(i));
        if (script.grants.size() > grantCount)
            grants.append(getString(R.string.menu_script_grant_more, script.grants.size()));
        String message = getString(R.string.menu_script_install_message,
                script.version.length() == 0 ? getString(R.string.chrome_value_unknown) : script.version,
                script.sourceUrl.length() == 0
                        ? getString(R.string.menu_script_value_local_paste) : script.sourceUrl,
                script.runAt,
                script.noFrames ? getString(R.string.menu_script_run_at_top_frame) : "",
                grants.length() == 0 ? getString(R.string.menu_value_undeclared) : grants.toString(),
                script.requires.size(), script.resources.size(),
                script.connects.size() == 0
                        ? getString(R.string.menu_value_undeclared) : script.connects.toString(),
                scope.toString());
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_script_install_confirm_title, script.name))
                .setMessage(message)
                .setPositiveButton(getString(R.string.menu_script_install_enable),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        script.enabled = true;
                        scriptStore.save(script);
                        refreshUserScriptRegistrations(true);
                        toast(getString(R.string.menu_script_toast_installed_enabled));
                    }
                })
                .setNeutralButton(getString(R.string.menu_script_install_disable),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        script.enabled = false;
                        scriptStore.save(script);
                        refreshUserScriptRegistrations(false);
                        toast(getString(R.string.menu_script_toast_installed_disabled));
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), null)
                .show();
    }

    private void showScriptDetails(final UserScriptStore.Script script) {
        boolean canUpdate = preferredUpdateUrl(script).length() > 0;
        String[] items = canUpdate
                ? new String[] { script.enabled
                        ? getString(R.string.menu_script_action_disable)
                        : getString(R.string.menu_script_action_enable),
                        getString(R.string.menu_script_action_check_update),
                        getString(R.string.menu_script_action_metadata),
                        getString(R.string.menu_script_action_delete) }
                : new String[] { script.enabled
                        ? getString(R.string.menu_script_action_disable)
                        : getString(R.string.menu_script_action_enable),
                        getString(R.string.menu_script_action_metadata),
                        getString(R.string.menu_script_action_delete) };
        int[] icons = canUpdate
                ? new int[] { BrowserIconView.SCRIPT, BrowserIconView.RELOAD,
                        BrowserIconView.INFO, BrowserIconView.DELETE }
                : new int[] { BrowserIconView.SCRIPT, BrowserIconView.INFO, BrowserIconView.DELETE };
        int[] kinds = new int[items.length];
        for (int i = 0; i < kinds.length; i++) kinds[i] = SHEET_ROW_ACTION;
        String subtitle = script.version.length() == 0
                ? getString(R.string.menu_script_details_subtitle_plain,
                        getString(script.enabled ? R.string.settings_home_value_enabled
                                : R.string.settings_home_value_disabled), script.runAt)
                : getString(R.string.menu_script_details_subtitle,
                        getString(script.enabled ? R.string.settings_home_value_enabled
                                : R.string.settings_home_value_disabled),
                        script.version, script.runAt);
        showActionSheet(script.name, subtitle, items, icons, kinds, null,
                new Runnable() { @Override public void run() { showScriptCenter(); } },
                new SheetHandler() {
                    @Override public void onItem(int which) {
                        boolean hasUpdate = preferredUpdateUrl(script).length() > 0;
                        if (which == 0) {
                            scriptStore.setEnabled(script.id, !script.enabled);
                            refreshUserScriptRegistrations(true);
                            toast(getString(script.enabled ? R.string.menu_script_toast_enabled
                                    : R.string.menu_script_toast_disabled));
                            showScriptDetails(script);
                        } else if (hasUpdate && which == 1) updateOneUserScript(script);
                        else if (which == (hasUpdate ? 2 : 1)) showScriptMetadata(script);
                        else confirmDeleteScript(script);
                    }
                });
    }

    private void showScriptMetadata(final UserScriptStore.Script script) {
        StringBuilder matches = new StringBuilder();
        for (String item : script.matches) matches.append("\n• ").append(item);
        String message = getString(R.string.menu_script_metadata_message,
                getString(script.enabled ? R.string.settings_home_value_enabled
                        : R.string.menu_script_value_disabled),
                script.version.length() == 0 ? getString(R.string.chrome_value_unknown) : script.version,
                script.runAt,
                script.noFrames ? getString(R.string.menu_script_run_at_top_frame) : "",
                script.grants.size() == 0
                        ? getString(R.string.menu_value_undeclared) : script.grants.toString(),
                script.requires.size(), script.resources.size(),
                script.connects.size() == 0
                        ? getString(R.string.menu_value_undeclared) : script.connects.toString(),
                script.sourceUrl.length() == 0
                        ? getString(R.string.menu_script_value_local) : script.sourceUrl,
                matches.toString());
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showScriptDetails(script); }
        });
        new AlertDialog.Builder(this)
                .setTitle(script.name)
                .setMessage(message)
                .setPositiveButton(getString(R.string.chrome_action_confirm), back)
                .setNegativeButton(getString(R.string.chrome_action_back_page), back)
                .setOnCancelListener(back).show();
    }

    private void confirmDeleteScript(final UserScriptStore.Script script) {
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showScriptDetails(script); }
        });
        new AlertDialog.Builder(this).setTitle(getString(R.string.menu_script_delete_title)).setMessage(script.name)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        scriptStore.delete(script.id);
                        refreshUserScriptRegistrations(true);
                        toast(getString(R.string.menu_script_deleted));
                        showScriptCenter();
                    }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), back).setOnCancelListener(back).show();
    }

    private boolean looksLikeUserScript(String url) {
        return UserScriptInstallPolicy.looksLikeInstallUrl(url);
    }

    private int enabledScriptCount() {
        int count = 0;
        for (UserScriptStore.Script script : scriptStore.getAll()) if (script.enabled) count++;
        return count;
    }

    /** Small favicon cache for tab rows; the decoded bitmaps are tiny (<= 64px). */
    private final android.util.LruCache<String, Bitmap> tabFaviconCache =
            new android.util.LruCache<String, Bitmap>(48) {
                @Override protected int sizeOf(String key, Bitmap value) { return 1; }
            };

    private Bitmap tabFaviconBitmap(String host) {
        if (host == null || host.length() == 0 || favicons == null) return null;
        Bitmap cached = tabFaviconCache.get(host);
        if (cached != null) return cached;
        InputStream input = null;
        try {
            input = favicons.open(host);
            if (input == null) return null;
            Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(input);
            if (bitmap != null) tabFaviconCache.put(host, bitmap);
            return bitmap;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { }
        }
    }

    private void showTabs() {
        if (!requireStartupReady()) return;
        saveCurrentTab();
        dismissOverlayForNavigation();
        final int pageBackground = nightMode ? DARK_BACKGROUND : WHITE;
        final int cardBackground = nightMode ? DARK_CARD : WHITE;
        final int activeCard = nightMode ? 0xff203652 : 0xffe8f0fe;
        final int pageText = nightMode ? DARK_TEXT : TEXT;
        final int pageMuted = nightMode ? DARK_MUTED : MUTED;
        final FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(pageBackground);
        overlay.setFocusableInTouchMode(true);
        // The page background only swallows stray taps; as a clickable view it appeared as an
        // unlabeled focus stop ahead of the real content (E-13).
        overlay.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        // Same as the page background above: swallow taps, stay out of the focus order (E-13).
        page.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) { return true; }
        });
        page.setPadding(dp(14), dp(8) + overlayTopInset(), dp(14), dp(12));
        overlay.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4), 0, 0, dp(8));
        // F-15: the count is its own muted badge instead of being glued to the heading text, so
        // a screen reader announces getString(R.string.chrome_action_tabs) and the number as separate items.
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(getString(R.string.chrome_action_tabs));
        title.setTextSize(22f);
        title.setTextColor(pageText);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView count = new TextView(this);
        count.setText(String.valueOf(tabs.size()));
        count.setTextSize(13f);
        count.setTextColor(pageMuted);
        count.setGravity(Gravity.CENTER);
        count.setContentDescription(getString(R.string.chrome_a11y_tab_count, tabs.size()));
        count.setPadding(dp(8), dp(1), dp(8), dp(1));
        count.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 11));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countParams.setMargins(dp(9), 0, 0, 0);
        titleRow.addView(count, countParams);
        header.addView(titleRow, new LinearLayout.LayoutParams(0, dp(54), 1f));
        BrowserIconView add = iconButton(BrowserIconView.PLUS, getString(R.string.menu_item_new_tab));
        BrowserIconView closePage = iconButton(BrowserIconView.CLOSE, getString(R.string.menu_offline_a11y_close));
        add.setTintColor(pageText);
        closePage.setTintColor(pageText);
        header.addView(add, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(closePage, new LinearLayout.LayoutParams(dp(48), dp(48)));
        page.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));

        final BaseAdapter[] tabAdapterHolder = new BaseAdapter[1];
        final class TabRow {
            final LinearLayout root;
            final FrameLayout badge;
            final ImageView badgeIcon;
            final TextView badgeLetter;
            final TextView title;
            final TextView url;
            final TextView pinMark;
            final BrowserIconView more;
            final BrowserIconView close;

            TabRow() {
                root = new LinearLayout(MainActivity.this);
                root.setOrientation(LinearLayout.HORIZONTAL);
                root.setGravity(Gravity.CENTER_VERTICAL);
                root.setPadding(dp(16), dp(8), dp(7), dp(8));
                root.setElevation(dp(1));
                // Bind touch directly to the card instead of relying on ListView row dispatch.
                // Some OEM ListView implementations stop delivering item clicks when a row
                // contains an independently clickable child such as the close button.
                root.setClickable(true);
                root.setLongClickable(true);
                root.setFocusable(false);
                // A tab is recognised by its site, not by a truncated title. The favicon (or a
                // deterministic letter tile when the site has none) is what makes 8 open tabs
                // scannable; the store already keeps one PNG per host.
                badge = new FrameLayout(MainActivity.this);
                badgeIcon = new ImageView(MainActivity.this);
                badgeIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                badgeIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                badgeLetter = new TextView(MainActivity.this);
                badgeLetter.setGravity(Gravity.CENTER);
                badgeLetter.setTextSize(13f);
                badgeLetter.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                badgeLetter.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                badge.addView(badgeIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
                badge.addView(badgeLetter, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                root.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));
                LinearLayout text = new LinearLayout(MainActivity.this);
                text.setOrientation(LinearLayout.VERTICAL);
                text.setGravity(Gravity.CENTER_VERTICAL);
                text.setPadding(dp(10), 0, 0, 0);
                title = new TextView(MainActivity.this);
                title.setTextColor(pageText);
                title.setTextSize(15.5f);
                title.setSingleLine(true);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                url = new TextView(MainActivity.this);
                url.setTextColor(pageMuted);
                url.setTextSize(12.5f);
                url.setSingleLine(true);
                url.setEllipsize(android.text.TextUtils.TruncateAt.END);
                text.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));
                text.addView(url, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(23)));
                root.addView(text, new LinearLayout.LayoutParams(0, dp(58), 1f));
                // D-11: pinning used to be reachable from a long press only, with no visible
                // state; the pill below is that state and the ⋮ button is the visible entry.
                pinMark = new TextView(MainActivity.this);
                pinMark.setText(getString(R.string.menu_tab_pinned_badge));
                pinMark.setTextSize(11f);
                pinMark.setGravity(Gravity.CENTER);
                pinMark.setPadding(dp(6), dp(2), dp(6), dp(2));
                root.addView(pinMark, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                more = iconButton(BrowserIconView.MENU, getString(R.string.menu_item_tab_tools));
                more.setTintColor(pageText);
                more.setFocusable(false);
                root.addView(more, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
                close = iconButton(BrowserIconView.CLOSE, getString(R.string.menu_tabs_action_close));
                close.setTintColor(pageText);
                // Keep the close affordance touchable without allowing it to steal row focus.
                close.setFocusable(false);
                close.setFocusableInTouchMode(false);
                root.addView(close, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
            }

            /** Rows are recycled, so both layers are reset on every bind. */
            void bindBadge(String host) {
                Bitmap bitmap = tabFaviconBitmap(host);
                badgeIcon.setImageBitmap(bitmap);
                badgeIcon.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
                badgeLetter.setVisibility(bitmap == null ? View.VISIBLE : View.GONE);
                badge.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 12));
                if (bitmap != null) return;
                String label = host.length() == 0 ? "M" : host;
                badgeLetter.setText(label.substring(0, 1).toUpperCase(Locale.US));
                badgeLetter.setTextColor(nightMode ? DARK_TEXT : TEXT);
            }

            void bind(final int position) {
                final BrowserTab boundTab = tabs.get(position);
                title.setText(safeTitle(boundTab.title, boundTab.url));
                pinMark.setVisibility(boundTab.pinned ? View.VISIBLE : View.GONE);
                pinMark.setTextColor(pageMuted);
                pinMark.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 9));
                String host = hostOf(boundTab.url);
                url.setText(host.length() == 0 ? getString(R.string.chrome_action_home) : host);
                bindBadge(host);
                root.setBackground(roundRect(position == currentTabIndex ? activeCard : cardBackground, 18));
                root.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        int currentPosition = tabs.indexOf(boundTab);
                        if (currentPosition < 0) return;
                        dismissOverlay();
                        switchTab(currentPosition);
                    }
                });
                root.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View view) {
                        int currentPosition = tabs.indexOf(boundTab);
                        if (currentPosition < 0) return false;
                        BrowserTab tab = tabs.get(currentPosition);
                        setTabPinned(tab, !tab.pinned);
                        if (tabAdapterHolder[0] != null) tabAdapterHolder[0].notifyDataSetChanged();
                        return true;
                    }
                });
                more.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        int currentPosition = tabs.indexOf(boundTab);
                        if (currentPosition >= 0) showTabTools(currentPosition);
                    }
                });
                close.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        int currentPosition = tabs.indexOf(boundTab);
                        if (currentPosition >= 0) closeTabAt(currentPosition);
                    }
                });
            }
        }

        final BaseAdapter tabAdapter = new BaseAdapter() {
            @Override public int getCount() { return tabs.size(); }
            @Override public BrowserTab getItem(int position) { return tabs.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TabRow row;
                if (convertView == null) {
                    row = new TabRow();
                    row.root.setTag(row);
                    convertView = row.root;
                } else row = (TabRow) convertView.getTag();
                row.bind(position);
                return convertView;
            }
        };
        tabAdapterHolder[0] = tabAdapter;
        ListView list = new ListView(this);
        list.setAdapter(tabAdapter);
        list.setBackgroundColor(Color.TRANSPARENT);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(10));
        list.setPadding(0, dp(4), 0, dp(20));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setItemsCanFocus(false);
        page.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        rootFrame.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackgroundAccessibilityHidden(true);
        activeOverlay = overlay;
        activeOverlayPanel = page;
        activeOverlaySheet = false;
        activeOverlayBackAction = null;
        activeOverlayDismissAction = null;
        Motion.showPage(overlay, page, reduceMotion());
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); newTab(); }
        });
        closePage.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissOverlay(); }
        });
    }

    private void closeTabAt(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (tabs.size() <= 1) {
            dismissOverlay();
            resetOnlyTabToHome(true);
            return;
        }
        if (index == currentTabIndex) {
            dismissOverlay();
            closeCurrentTab();
            return;
        }
        BrowserTab removed = tabs.remove(index);
        rememberClosedTab(removed);
        destroyTabView(removed, false);
        if (index < currentTabIndex) currentTabIndex--;
        renderedTabCount = null;
        persistSession();
        showTabs();
    }

    /** A-15: the bottom-bar long press is a hidden shortcut (the main menu has the same row). */
    private static final String LONG_PRESS_NEW_TAB_HINT_SEEN = "long_press_new_tab_hinted";

    /**
     * A-15: explains the long-press shortcut exactly once. A toast on every long press would be
     * noise for someone who already knows it, so the pref records that the hint was delivered.
     */
    private boolean consumeLongPressHint() {
        if (prefs == null) return false;
        if (prefs.getBoolean(LONG_PRESS_NEW_TAB_HINT_SEEN, false)) return false;
        prefs.edit().putBoolean(LONG_PRESS_NEW_TAB_HINT_SEEN, true).apply();
        return true;
    }

    private void newTab() {
        if (!requireStartupReady()) return;
        if (tabs.size() >= MAX_TABS) { toast(getString(R.string.chrome_toast_tab_limit_max, MAX_TABS)); return; }
        BrowserTab tab = new BrowserTab();
        tab.url = configuredHomeUrl();
        tabs.add(tab);
        activateTab(tabs.size() - 1);
        if (webView != null) webView.clearHistory();
    }

    private void switchTab(int index) {
        if (index < 0 || index >= tabs.size() || index == currentTabIndex) return;
        activateTab(index);
    }

    private void activateTab(int index) {
        // The find bar belongs to the tab it was opened on; switching tabs must retire it,
        // otherwise its FindListener stays attached to the previous WebView.
        dismissFindBar();
        // The suggestion strip belongs to the omnibox text it was built from, not to a tab; a tab
        // switch is a navigation, so it also ends the edit mode (A-05).
        resetAddressEditing();
        if (index < 0 || index >= tabs.size()) return;
        BrowserTab previous = currentTabIndex >= 0 && currentTabIndex < tabs.size() ? tabs.get(currentTabIndex) : null;
        BrowserTab targetTab = tabs.get(index);
        WebView previousView = webView;
        boolean singleRendererSwap = targetTab.liveView == null && previous != null && previousView != null &&
                deviceProfile != null && deviceProfile.hotWebViewLimit(performanceMode) <= 1;
        if (previous != null && previousView != null) {
            updateTabForView(previousView, previousView.getUrl(), previousView.getTitle());
            previous.lastActiveAt = SystemClock.uptimeMillis();
            previousView.onPause();
            if (previousView.getParent() == webContainer) webContainer.removeView(previousView);
        }

        currentTabIndex = index;
        // In the one-renderer policy, capture and destroy the old surface before allocating the
        // target. The former create-first/trim-next-frame order briefly doubled Chromium memory
        // and produced exactly the tab-switch peaks users could feel as jank.
        if (singleRendererSwap) {
            previous.state = captureWebViewState(previousView);
            previous.liveView = null;
            webView = null;
            destroyWebView(previousView);
            trimColdTabStates();
        }
        boolean created = targetTab.liveView == null;
        if (created) {
            makeRoomForRenderer();
            bindWebViewToTab(targetTab, acquireWebView());
        }
        webView = targetTab.liveView;
        if (!singleRendererSwap && previousView != null && previousView != webView) applyPerformanceMode(previousView);
        applyPerformanceMode(webView);
        targetTab.lastActiveAt = SystemClock.uptimeMillis();
        if (webView.getParent() instanceof ViewGroup) ((ViewGroup) webView.getParent()).removeView(webView);
        webContainer.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        webView.onResume();
        resetWebViewTransform(webView);
        webView.requestFocus(View.FOCUS_DOWN);

        advanceNavigationSequence();
        preparedInjection = null;
        pageCommitted = true;
        pageFinished = webView.getProgress() >= 100;
        injectedStartSequence = -1;
        injectedEndSequence = -1;

        if (created) {
            boolean restored = restoreWebViewState(webView, targetTab.state);
            targetTab.state = null;
            if (!restored) {
                if (isHomeUrl(targetTab.url)) showHome();
                else if (isQrScannerUrl(targetTab.url)) showQrScannerPage();
                else loadNetworkUrl(webView, targetTab.url);
            } else {
                currentPageUrl = webView.getUrl() == null ? targetTab.url : webView.getUrl();
                currentPageHost = hostOf(currentPageUrl);
                if (isHomeUrl(currentPageUrl)) {
                    renderedHomeKeys.remove(webView);
                    showHome();
                } else if (isQrScannerUrl(currentPageUrl)) {
                    showQrScannerPage();
                } else if (isNetworkPage(currentPageUrl)) {
                    prepareNetworkDestination(webView, currentPageUrl, currentPageHost);
                    watchInitialNetworkNavigation(webView, currentPageUrl);
                } else if (isOfflineUrl(currentPageUrl)) {
                    prepareOfflineDestination(webView, currentPageUrl);
                } else {
                    applyPageAccessPolicy(webView, currentPageUrl);
                    appliedSiteSettings.remove(webView);
                }
            }
        } else {
            currentPageUrl = webView.getUrl() == null ? targetTab.url : webView.getUrl();
            currentPageHost = hostOf(currentPageUrl);
        }

        pageHosts.put(webView, currentPageHost == null ? "" : currentPageHost);
        resumeQrScannerIfNeeded();
        scheduleHotWebViewTrim();
        requestChromeUpdate();
        persistSession();
    }

    private void closeCurrentTab() {
        if (tabs.size() <= 1) {
            resetOnlyTabToHome(true);
            return;
        }
        int closingIndex = currentTabIndex;
        BrowserTab closing = tabs.get(closingIndex);
        rememberClosedTab(closing);
        if (webView != null && webView.getParent() == webContainer) webContainer.removeView(webView);
        destroyTabView(closing, false);
        tabs.remove(closingIndex);
        int target = Math.min(closingIndex, tabs.size() - 1);
        currentTabIndex = -1;
        webView = null;
        activateTab(target);
    }

    private void resetOnlyTabToHome(boolean remember) {
        if (tabs.size() == 0) tabs.add(new BrowserTab());
        BrowserTab tab = tabs.get(0);
        if (remember) rememberClosedTab(tab);
        tab.title = getString(R.string.menu_tabs_title_new);
        final String target = configuredHomeUrl();
        tab.url = target;
        tab.state = null;
        tab.pinned = false;
        if (webView != null) {
            try { webView.stopLoading(); webView.clearHistory(); } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "新建标签页时重置旧视图失败", e);
            }
        }
        currentTabIndex = 0;
        openConfiguredHome();
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (webView != null && (isHomeUrl(target) ? isHomeUrl(webView.getUrl()) : target.equals(webView.getUrl())))
                    webView.clearHistory();
            }
        }, 250L);
        persistSession();
    }

    private void rememberClosedTab(BrowserTab tab) {
        if (tab == null || tab.url == null || isInternalBrowserUrl(tab.url)) return;
        BrowserTab copy = new BrowserTab();
        copy.title = tab.title;
        copy.url = tab.url;
        copy.pinned = tab.pinned;
        closedTabs.add(0, copy);
        while (closedTabs.size() > 12) closedTabs.remove(closedTabs.size() - 1);
    }

    private void showTabTools() { showTabTools(-1); }

    /**
     * D-11: one tools panel serves both the page header (no target, per-tab rows hidden) and a
     * single row's ⋮ entry, where the first rows act on that row instead of the current tab. The
     * bulk rows (close others / freeze / close all) are unchanged and stay global.
     */
    private void showTabTools(final int targetIndex) {
        final boolean perTab = targetIndex >= 0 && targetIndex < tabs.size();
        final BrowserTab target = perTab ? tabs.get(targetIndex) : null;
        ArrayList<String> labels = new ArrayList<String>();
        ArrayList<Integer> iconList = new ArrayList<Integer>();
        if (perTab) {
            labels.add(target.pinned ? getString(R.string.menu_tab_tools_unpin) : getString(R.string.menu_tab_tools_pin));
            iconList.add(Integer.valueOf(BrowserIconView.LOCK));
            labels.add(getString(R.string.menu_tab_tools_duplicate));
            iconList.add(Integer.valueOf(BrowserIconView.PLUS));
            labels.add(getString(R.string.menu_tab_tools_close));
            iconList.add(Integer.valueOf(BrowserIconView.CLOSE));
        }
        final int perTabCount = labels.size();
        labels.add(getString(R.string.menu_tab_tools_search));
        iconList.add(Integer.valueOf(BrowserIconView.SEARCH));
        labels.add(getString(R.string.menu_tab_tools_reopen) + (closedTabs.size() == 0 ? getString(R.string.menu_value_no_record) : " · " + closedTabs.size()));
        iconList.add(Integer.valueOf(BrowserIconView.RELOAD));
        labels.add(getString(R.string.menu_tab_tools_copy_current));
        iconList.add(Integer.valueOf(BrowserIconView.PLUS));
        labels.add(getString(R.string.menu_tab_tools_close_others));
        iconList.add(Integer.valueOf(BrowserIconView.CLOSE));
        labels.add(getString(R.string.menu_tab_tools_freeze));
        iconList.add(Integer.valueOf(BrowserIconView.SPEED));
        labels.add(getString(R.string.menu_tab_tools_close_all));
        iconList.add(Integer.valueOf(BrowserIconView.HOME));
        String[] items = labels.toArray(new String[labels.size()]);
        int[] icons = new int[iconList.size()];
        for (int i = 0; i < icons.length; i++) icons[i] = iconList.get(i).intValue();
        String subtitle = perTab
                ? (hostOf(target.url).length() == 0 ? getString(R.string.chrome_action_home) : hostOf(target.url))
                : getString(R.string.menu_tab_tools_count, tabs.size());
        showActionSheet(perTab ? safeTitle(target.title, target.url) : getString(R.string.menu_item_tab_tools), subtitle,
                items, icons, new SheetHandler() {
            @Override public void onItem(int which) {
                int bulk = which - perTabCount;
                if (perTab) {
                    if (which == 0) {
                        toggleTabPinned(targetIndex);
                        return;
                    }
                    if (which == 1) {
                        duplicateTabAt(targetIndex);
                        return;
                    }
                    if (which == 2) {
                        closeTabAt(targetIndex);
                        return;
                    }
                }
                if (bulk == 0) showTabSearch();
                else if (bulk == 1) reopenClosedTab();
                else if (bulk == 2) duplicateCurrentTab();
                else if (bulk == 3) closeOtherTabs();
                else if (bulk == 4) {
                    int frozen = 0;
                    for (int i = 0; i < tabs.size(); i++) {
                        BrowserTab tab = tabs.get(i);
                        if (i != currentTabIndex && !tab.pinned && tab.liveView != null) {
                            freezeTab(tab);
                            frozen++;
                        }
                    }
                    if (frozen == 0) {
                        toast(getString(R.string.menu_tab_tools_nothing_to_freeze));
                        showTabTools();
                    } else toast(getString(R.string.menu_tab_tools_frozen, frozen));
                } else closeAllTabs();
            }
        });
    }

    /** Pinning is shared by the row's long press and the row's ⋮ entry so both persist. */
    private void setTabPinned(BrowserTab tab, boolean pinned) {
        if (tab == null || tab.pinned == pinned) return;
        tab.pinned = pinned;
        persistSession();
        toast(pinned ? getString(R.string.menu_tabs_toast_pinned)
                : getString(R.string.menu_tabs_toast_unpinned));
    }

    /** Pinning redraws the tab page so the row's pin pill matches the new state. */
    private void toggleTabPinned(int index) {
        if (index < 0 || index >= tabs.size()) return;
        setTabPinned(tabs.get(index), !tabs.get(index).pinned);
        showTabs();
    }

    private void reopenClosedTab() {
        if (closedTabs.size() == 0) { toast(getString(R.string.menu_tabs_toast_no_closed)); showTabTools(); return; }
        if (tabs.size() >= MAX_TABS) { toast(getString(R.string.menu_tabs_toast_limit)); showTabTools(); return; }
        BrowserTab closed = closedTabs.remove(0);
        BrowserTab tab = new BrowserTab();
        tab.title = closed.title;
        tab.url = closed.url;
        tab.pinned = closed.pinned;
        tabs.add(tab);
        activateTab(tabs.size() - 1);
    }

    private void duplicateCurrentTab() {
        if (currentTabIndex < 0 || currentTabIndex >= tabs.size()) return;
        duplicateTabAt(currentTabIndex);
    }

    private void duplicateTabAt(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (tabs.size() >= MAX_TABS) { toast(getString(R.string.menu_tabs_toast_limit)); showTabTools(); return; }
        saveCurrentTab();
        BrowserTab source = tabs.get(index);
        BrowserTab duplicate = new BrowserTab();
        duplicate.title = source.title;
        duplicate.url = source.url;
        tabs.add(duplicate);
        activateTab(tabs.size() - 1);
    }

    private void closeOtherTabs() {
        if (tabs.size() <= 1) { toast(getString(R.string.menu_tab_tools_no_other)); showTabTools(); return; }
        BrowserTab current = tabs.get(currentTabIndex);
        int closed = 0;
        for (int i = tabs.size() - 1; i >= 0; i--) {
            BrowserTab tab = tabs.get(i);
            if (tab == current || tab.pinned) continue;
            rememberClosedTab(tab);
            destroyTabView(tab, false);
            tabs.remove(i);
            closed++;
        }
        currentTabIndex = tabs.indexOf(current);
        renderedTabCount = null;
        persistSession();
        requestChromeUpdate();
        if (closed == 0) {
            toast(getString(R.string.menu_tab_tools_others_pinned));
            showTabTools();
        } else toast(getString(R.string.menu_tab_tools_closed_count, closed));
    }

    private void closeAllTabs() {
        BrowserTab active = currentTabIndex >= 0 && currentTabIndex < tabs.size() ? tabs.get(currentTabIndex) : null;
        for (BrowserTab tab : new ArrayList<BrowserTab>(tabs)) {
            rememberClosedTab(tab);
            if (tab != active) destroyTabView(tab, false);
        }
        tabs.clear();
        if (active == null) active = new BrowserTab();
        else scriptTabValues.removeTab(active.scriptTabId);
        tabs.add(active);
        currentTabIndex = 0;
        resetOnlyTabToHome(false);
    }

    private void showTabSearch() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(getString(R.string.menu_tab_search_hint));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.menu_tab_tools_search)).setView(input)
                .setPositiveButton(getString(R.string.chrome_action_search), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), null).create();
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface ignored) { showTabTools(); }
        });
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) { dialog.dismiss(); showTabTools(); }
                });
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        String query = input.getText().toString().trim().toLowerCase(Locale.US);
                        final ArrayList<Integer> matches = new ArrayList<Integer>();
                        for (int i = 0; i < tabs.size(); i++) {
                            BrowserTab tab = tabs.get(i);
                            if (query.length() == 0 || tab.title.toLowerCase(Locale.US).contains(query) || tab.url.toLowerCase(Locale.US).contains(query)) matches.add(Integer.valueOf(i));
                        }
                        if (matches.size() == 0) { input.setError(getString(R.string.menu_tabs_search_no_match)); return; }
                        String[] labels = new String[matches.size()];
                        for (int i = 0; i < labels.length; i++) {
                            BrowserTab tab = tabs.get(matches.get(i).intValue());
                            labels[i] = safeTitle(tab.title, tab.url) + "\n" + tab.url;
                        }
                        dialog.dismiss();
                        new AlertDialog.Builder(MainActivity.this).setTitle(getString(R.string.menu_tab_search_matches_title)).setItems(labels, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) { activateTab(matches.get(which).intValue()); }
                        }).setNegativeButton(getString(R.string.chrome_action_back_page), new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) { showTabSearch(); }
                        }).setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override public void onCancel(DialogInterface dialog) { showTabSearch(); }
                        }).show();
                    }
                });
            }
        });
        dialog.show();
    }

    private void saveCurrentTab() {
        if (tabs.size() == 0 || currentTabIndex < 0 || currentTabIndex >= tabs.size() || webView == null) return;
        BrowserTab tab = tabs.get(currentTabIndex);
        updateTabForView(webView, webView.getUrl(), webView.getTitle());
        tab.lastActiveAt = SystemClock.uptimeMillis();
    }

    private void updateCurrentTab(String url, String title) {
        if (tabs.size() == 0 || currentTabIndex < 0 || currentTabIndex >= tabs.size()) return;
        BrowserTab tab = tabs.get(currentTabIndex);
        if (url != null) tab.url = url;
        if (title != null && title.length() > 0) tab.title = title;
    }

    private void scheduleHotWebViewTrim() {
        if (hotTrimPending || webContainer == null) return;
        hotTrimPending = true;
        webContainer.postOnAnimation(new Runnable() {
            @Override public void run() {
                hotTrimPending = false;
                enforceHotWebViewLimit();
            }
        });
    }

    /** Releases an older background renderer before allocation, never after the memory peak. */
    private void makeRoomForRenderer() {
        if (deviceProfile == null) return;
        int limit = deviceProfile.hotWebViewLimit(performanceMode);
        while (liveWebViewCount() >= limit) {
            BrowserTab oldest = null;
            for (int i = 0; i < tabs.size(); i++) {
                BrowserTab candidate = tabs.get(i);
                if (i == currentTabIndex || candidate.liveView == null || candidate.liveView == webView) continue;
                if (oldest == null || candidate.lastActiveAt < oldest.lastActiveAt) oldest = candidate;
            }
            if (oldest == null) return;
            freezeTab(oldest);
        }
    }

    private void enforceHotWebViewLimit() {
        if (deviceProfile == null) return;
        int limit = deviceProfile.hotWebViewLimit(performanceMode);
        while (liveWebViewCount() > limit) {
            BrowserTab oldest = null;
            for (int i = 0; i < tabs.size(); i++) {
                BrowserTab candidate = tabs.get(i);
                if (i == currentTabIndex || candidate.liveView == null) continue;
                if (oldest == null || candidate.lastActiveAt < oldest.lastActiveAt) oldest = candidate;
            }
            if (oldest == null) break;
            freezeTab(oldest);
        }
    }

    private void freezeTab(BrowserTab tab) {
        if (tab == null || tab.liveView == null || tab.liveView == webView) return;
        WebView view = tab.liveView;
        updateTabForView(view, view.getUrl(), view.getTitle());
        tab.state = captureWebViewState(view);
        destroyTabView(tab, true);
        trimColdTabStates();
    }

    /** Prevents oversized WebView history bundles from exhausting RAM or Binder saved state. */
    private static Bundle captureWebViewState(WebView view) {
        if (view == null) return null;
        Bundle state = new Bundle();
        Parcel parcel = null;
        try {
            if (view.saveState(state) == null) return null;
            parcel = Parcel.obtain();
            state.writeToParcel(parcel, 0);
            return parcel.dataSize() <= MAX_WEBVIEW_STATE_BYTES ? state : null;
        } catch (RuntimeException ignored) {
            return null;
        } finally {
            if (parcel != null) parcel.recycle();
        }
    }

    private static boolean restoreWebViewState(WebView view, Bundle state) {
        if (view == null || state == null) return false;
        try { return view.restoreState(state) != null; }
        catch (RuntimeException ignored) { return false; }
    }

    private static boolean isBoundedTabState(Bundle state) {
        Parcel parcel = null;
        try {
            parcel = Parcel.obtain();
            state.writeToParcel(parcel, 0);
            return parcel.dataSize() <= MAX_WEBVIEW_STATE_BYTES;
        } catch (RuntimeException ignored) { return false; }
        finally { if (parcel != null) parcel.recycle(); }
    }

    private boolean isRestorableTabUrl(String url) {
        if (url == null || url.length() == 0 || url.length() > MAX_SAVED_TAB_URL_CHARS) return false;
        if (isHomeUrl(url) || isQrScannerUrl(url) || isOfflineUrl(url)) return true;
        if (!isNetworkPage(url)) return false;
        try { NetworkSecurity.parseHttpUrl(url); return true; }
        catch (Exception ignored) { return false; }
    }

    /** Only lightweight metadata belongs in the Activity parcel; background histories stay out. */
    private Bundle captureTabMetadata() {
        int count = Math.min(tabs.size(), MAX_TABS);
        if (count == 0) return null;
        int selected = Math.max(0, Math.min(currentTabIndex, count - 1));
        byte[][] urls = new byte[count][];
        byte[][] titles = new byte[count][];
        boolean[] replaced = new boolean[count];
        byte[] home = HOME_URL.getBytes(StandardCharsets.UTF_8);
        int bytes = 16 + count * 9;
        for (int i = 0; i < count; i++) {
            BrowserTab tab = tabs.get(i);
            replaced[i] = !isRestorableTabUrl(tab.url);
            urls[i] = replaced[i] ? home : tab.url.getBytes(StandardCharsets.UTF_8);
            String title = tab.title == null ? "" : tab.title;
            if (title.length() > MAX_SAVED_TAB_TITLE_CHARS) title = title.substring(0, MAX_SAVED_TAB_TITLE_CHARS);
            titles[i] = title.getBytes(StandardCharsets.UTF_8);
            bytes += urls[i].length + titles[i].length;
        }
        // Reserve ample room for Bundle/key/byte-array parcel headers. UTF-8 retains ordinary
        // ASCII URLs efficiently. If pathological URLs exceed the total budget, retain every
        // tab slot and prefer preserving the selected URL, rather than truncating valid URLs.
        while (bytes > MAX_TAB_METADATA_BYTES - 1024) {
            int largest = -1;
            for (int i = 0; i < count; i++) {
                if (i != selected && urls[i].length > home.length &&
                        (largest < 0 || urls[i].length > urls[largest].length)) largest = i;
            }
            if (largest < 0 && urls[selected].length > home.length) largest = selected;
            if (largest < 0) return null;
            bytes -= urls[largest].length - home.length;
            urls[largest] = home;
            replaced[largest] = true;
        }
        Parcel parcel = null;
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(bytes);
            DataOutputStream output = new DataOutputStream(buffer);
            output.writeInt(1);
            output.writeInt(count);
            output.writeInt(selected);
            int replacements = 0;
            for (boolean value : replaced) if (value) replacements++;
            output.writeInt(replacements);
            for (int i = 0; i < count; i++) {
                output.writeInt(urls[i].length);
                output.write(urls[i]);
                output.writeInt(titles[i].length);
                output.write(titles[i]);
                output.writeBoolean(tabs.get(i).pinned);
            }
            Bundle metadata = new Bundle();
            metadata.putByteArray("data", buffer.toByteArray());
            parcel = Parcel.obtain();
            metadata.writeToParcel(parcel, 0);
            return parcel.dataSize() <= MAX_TAB_METADATA_BYTES ? metadata : null;
        } catch (IOException | RuntimeException ignored) { return null; }
        finally { if (parcel != null) parcel.recycle(); }
    }

    private static String readTabMetadataString(DataInputStream input, int maxChars) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > maxChars * 4 || length > input.available()) throw new IOException("Invalid tab string");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        String value = new String(bytes, StandardCharsets.UTF_8);
        if (value.length() > maxChars) throw new IOException("Tab string too long");
        return value;
    }

    private boolean restoreTabMetadata(Bundle savedState) {
        if (savedState == null) return false;
        try {
            Bundle metadata = savedState.getBundle(STATE_TABS);
            byte[] bytes = metadata == null ? null : metadata.getByteArray("data");
            if (bytes == null || bytes.length > MAX_TAB_METADATA_BYTES - 1024) return false;
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
            if (input.readInt() != 1) return false;
            int count = input.readInt();
            int selected = input.readInt();
            int replacements = input.readInt();
            if (count < 1 || count > MAX_TABS || selected < 0 || selected >= count ||
                    replacements < 0 || replacements > count) return false;
            ArrayList<BrowserTab> restored = new ArrayList<BrowserTab>(count);
            for (int i = 0; i < count; i++) {
                BrowserTab tab = new BrowserTab();
                tab.url = readTabMetadataString(input, MAX_SAVED_TAB_URL_CHARS);
                tab.title = readTabMetadataString(input, MAX_SAVED_TAB_TITLE_CHARS);
                tab.pinned = input.readBoolean();
                if (!isRestorableTabUrl(tab.url)) return false;
                restored.add(tab);
            }
            if (input.available() != 0) return false;
            tabs.clear();
            tabs.addAll(restored);
            currentTabIndex = selected;
            BrowserTab active = tabs.get(selected);
            bindWebViewToTab(active, webView);
            active.lastActiveAt = SystemClock.uptimeMillis();
            if (replacements > 0) toast(getString(R.string.menu_tabs_toast_restored_long_url));
            return true;
        } catch (IOException | RuntimeException ignored) { return false; }
    }

    private void trimColdTabStates() {
        int limit = deviceProfile == null ? 2 : deviceProfile.coldTabStateLimit(performanceMode);
        int count = 0;
        for (int i = 0; i < tabs.size(); i++) if (i != currentTabIndex && tabs.get(i).state != null) count++;
        while (count > limit) {
            BrowserTab oldest = null;
            for (int i = 0; i < tabs.size(); i++) {
                BrowserTab candidate = tabs.get(i);
                if (i == currentTabIndex || candidate.state == null) continue;
                if (oldest == null || candidate.lastActiveAt < oldest.lastActiveAt) oldest = candidate;
            }
            if (oldest == null) return;
            oldest.state = null;
            count--;
        }
    }

    private void destroyTabView(BrowserTab tab, boolean keepState) {
        if (tab == null) return;
        if (!keepState) {
            tab.state = null;
            scriptTabValues.removeTab(tab.scriptTabId);
        }
        if (tab.liveView == null) return;
        WebView view = tab.liveView;
        tab.liveView = null;
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        destroyWebView(view);
    }

    private void recoverFromRendererLoss() {
        boolean scannerFailure = qrRendererFailurePending;
        boolean scannerCrashed = qrRendererFailureCrashed;
        qrRendererFailurePending = false;
        qrRendererFailureCrashed = false;
        if (activityDestroyed || isFinishing() || webContainer == null) {
            rendererRecoveryPending = false;
            return;
        }
        // Renderer loss invalidates every pending page enhancement. Advance the generation
        // before replacing views so work queued for the dead renderer cannot target its replacement.
        advanceNavigationSequence();
        preparedInjection = null;
        String reloadUrl = currentPageUrl;
        if (reloadUrl == null || reloadUrl.length() == 0) reloadUrl = HOME_URL;
        if (customView != null) exitFullscreen();
        ArrayList<WebView> affected = new ArrayList<WebView>();
        for (BrowserTab tab : tabs) {
            if (tab.liveView != null && !affected.contains(tab.liveView)) {
                updateTabForView(tab.liveView, tab.liveView.getUrl(), tab.liveView.getTitle());
                affected.add(tab.liveView);
            }
            tab.liveView = null;
            tab.state = null;
        }
        for (WebView view : affected) destroyWebView(view);

        BrowserTab active = currentTabIndex >= 0 && currentTabIndex < tabs.size() ? tabs.get(currentTabIndex) : null;
        webView = createConfiguredWebView();
        applyPerformanceMode(webView);
        if (active != null) {
            bindWebViewToTab(active, webView);
            active.lastActiveAt = SystemClock.uptimeMillis();
        }
        webContainer.removeAllViews();
        webContainer.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (activityResumed) webView.onResume();
        currentPageUrl = reloadUrl;
        currentPageHost = hostOf(reloadUrl);
        pageHosts.put(webView, currentPageHost);
        adBlockActiveByView.put(webView, Boolean.valueOf(isAdBlockActiveForHost(currentPageHost)));
        rendererRecoveryPending = false;
        if (scannerFailure && isQrScannerUrl(reloadUrl)) {
            showQrScannerView(scannerCrashed
                    ? getString(R.string.menu_qr_blocked_scanner_crashed)
                    : getString(R.string.menu_qr_blocked_scanner_recycled));
            qrScannerCrashFailureShown = true;
            return;
        }
        if (isHomeUrl(reloadUrl)) showHome();
        else if (isQrScannerUrl(reloadUrl)) showQrScannerPage();
        else loadNetworkUrl(webView, reloadUrl);
        requestChromeUpdate();
        toast(getString(R.string.chrome_toast_renderer_recovered));
    }

    private void destroyWebView(WebView view) {
        if (view == null) return;
        initialNavigationGuards.remove(view);
        navigationGestureGuards.remove(view);
        navigationSourceDocuments.remove(view);
        mainFrameNavigationContexts.remove(view);
        popupSourceDocuments.remove(view);
        startedPageUrls.remove(view);
        unresponsiveWebViews.remove(view);
        scriptTabIds.remove(view);
        scriptDocumentGenerations.remove(view);
        removeDocumentStartUserScripts(view);
        removeConnectionHintScript(view);
        pageHosts.remove(view);
        adBlockActiveByView.remove(view);
        errorUrls.remove(view);
        errorSlotUrls.remove(view);
        mobileUserAgents.remove(view);
        appliedSiteSettings.remove(view);
        cosmeticInjected.remove(view);
        trustedHomeViews.remove(view);
        customHomeViews.remove(view);
        homeDocGens.remove(view);
        adPickerViews.remove(view);
        adPickerSessions.remove(view);
        qrScannerViews.remove(view);
        renderedHomeKeys.remove(view);
        try { view.stopLoading(); } catch (RuntimeException ignored) {}
        try { view.onPause(); } catch (RuntimeException ignored) {}
        view.setOnTouchListener(null);
        view.setOnLongClickListener(null);
        view.setDownloadListener(null);
        if (Build.VERSION.SDK_INT >= 29) {
            RendererWatchdog.detach(view);
        }
        view.setWebChromeClient(null);
        view.setWebViewClient(null);
        view.destroy();
    }

    private String safeTitle(String title, String url) {
        String value = title == null || title.trim().length() == 0 ? url : title.trim();
        if (isHomeUrl(url)) value = getString(R.string.chrome_action_home);
        else if (isQrScannerUrl(url)) value = getString(R.string.menu_item_scan_qr);
        return UiText.ellipsize(value, 34);
    }

    private void enterFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (customView != null) {
            callback.onCustomViewHidden();
            return;
        }
        customView = view;
        customViewCallback = callback;
        previousOrientation = getRequestedOrientation();
        previousSystemUi = getWindow().getDecorView().getSystemUiVisibility();
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        browserChrome.setVisibility(View.GONE);
        rootFrame.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view.requestFocus(View.FOCUS_DOWN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setImmersiveSystemBars(true);
        rootFrame.requestApplyInsets();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void exitFullscreen() {
        if (customView == null) return;
        rootFrame.removeView(customView);
        customView = null;
        browserChrome.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(previousSystemUi);
        setImmersiveSystemBars(chromeHiddenByScroll);
        rootFrame.requestApplyInsets();
        setRequestedOrientation(previousOrientation);
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customViewCallback = null;
        resetWebViewTransform(webView);
        if (webView != null) webView.requestFocus(View.FOCUS_DOWN);
    }

    private boolean isSecureCredentialUrl(String url) {
        try {
            URL parsed = NetworkSecurity.parseHttpUrl(url);
            return "https".equalsIgnoreCase(parsed.getProtocol()) &&
                    parsed.getUserInfo() == null && !"median.invalid".equalsIgnoreCase(parsed.getHost());
        } catch (Exception ignored) { return false; }
    }

    private int secureCredentialPort(String url) {
        try {
            URL parsed = NetworkSecurity.parseHttpsUrl(url);
            return NetworkSecurity.effectivePort(parsed);
        } catch (Exception ignored) { return -1; }
    }

    private static boolean sameCredentialDocument(String expected, String actual) {
        return expected != null && actual != null && UrlCleaner.sameOrigin(expected, actual) &&
                navigationDocumentUrl(expected).equals(navigationDocumentUrl(actual));
    }

    private void showPasswordMenu() {
        showPasswordMenu(passwordMenuBackAction);
    }

    private void showPasswordMenu(final Runnable backAction) {
        passwordMenuBackAction = backAction;
        String[] items = new String[] {
                getString(R.string.menu_vault_row_autofill),
                getString(R.string.menu_vault_row_autosave),
                getString(R.string.menu_vault_row_save), getString(R.string.menu_vault_row_fill),
                getString(R.string.menu_vault_row_manage), getString(R.string.menu_vault_row_info)
        };
        SettingsDialogReturn back = new SettingsDialogReturn(backAction);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_vault_title))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            toast(getString(R.string.menu_vault_toast_autofill_off));
                            postAfterUiTransition(new Runnable() {
                                @Override public void run() { showPasswordMenu(); }
                            });
                            return;
                        }
                        if (which == 1) {
                            toast(getString(R.string.menu_vault_toast_autosave_off));
                            postAfterUiTransition(new Runnable() {
                                @Override public void run() { showPasswordMenu(); }
                            });
                            return;
                        }
                        if (which == 5) {
                            showVaultInfo(new Runnable() {
                                @Override public void run() { showPasswordMenu(); }
                            });
                            return;
                        }
                        final int action = which;
                        if ((action == 2 || action == 3) && !requireSecurePage()) {
                            showPasswordMenu();
                            return;
                        }
                        withVaultUnlock(new Runnable() {
                            @Override public void run() {
                                if (action == 2) saveCredentialDialog();
                                else if (action == 3) chooseCredentialToFill();
                                else manageCredentials();
                            }
                        }, new Runnable() {
                            @Override public void run() { showPasswordMenu(); }
                        });
                    }
                })
                .setNegativeButton(backAction == null ? getString(R.string.chrome_action_close) : getString(R.string.chrome_action_back_page), back)
                .setOnCancelListener(back)
                .create();
        secureDialog(dialog);
        dialog.show();
    }

    private void withVaultUnlock(Runnable action) {
        withVaultUnlock(action, null);
    }

    private void withVaultUnlock(Runnable action, final Runnable cancelAction) {
        if (action == null) return;
        if (SystemClock.elapsedRealtime() < vaultUnlockedUntil) { action.run(); return; }
        android.app.KeyguardManager manager = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (manager == null || !manager.isDeviceSecure()) {
            SettingsDialogReturn cancel = new SettingsDialogReturn(cancelAction);
            new AlertDialog.Builder(this).setTitle(getString(R.string.menu_vault_lock_title))
                    .setMessage(getString(R.string.menu_vault_lock_message))
                    .setPositiveButton(getString(R.string.menu_vault_lock_action),
                        new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            try { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
                            catch (Exception e) { toast(getString(R.string.menu_vault_toast_security_settings_failed)); }
                        }
                    }).setNegativeButton(getString(R.string.chrome_action_cancel), cancel).setOnCancelListener(cancel).show();
            return;
        }
        Intent unlock = manager.createConfirmDeviceCredentialIntent(getString(R.string.menu_vault_unlock_title),
                getString(R.string.menu_vault_unlock_subtitle));
        if (unlock == null) {
            toast(getString(R.string.menu_vault_toast_auth_unavailable));
            continueSettingsPanel(cancelAction);
            return;
        }
        pendingVaultAction = action;
        pendingVaultCancelAction = cancelAction;
        try { startActivityForResult(unlock, VAULT_UNLOCK_REQUEST); }
        catch (Exception e) {
            pendingVaultAction = null;
            pendingVaultCancelAction = null;
            toast(getString(R.string.menu_vault_toast_auth_failed));
            continueSettingsPanel(cancelAction);
        }
    }

    private boolean requireSecurePage() {
        Uri uri = currentUri();
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null ||
                isInternalBrowserUrl(uri.toString())) {
            toast(getString(R.string.menu_vault_toast_https_only));
            return false;
        }
        return currentHost().length() > 0 && secureCredentialPort(currentPageUrl) > 0;
    }

    private void saveCredentialDialog() {
        if (!requireSecurePage()) return;
        final WebView source = webView;
        final String expectedUrl = currentPageUrl;
        final String expectedHost = currentHost();
        final int expectedPort = secureCredentialPort(expectedUrl);
        final EditText username = new EditText(this);
        username.setHint(getString(R.string.menu_vault_field_username));
        username.setSingleLine(true);
        final EditText password = new EditText(this);
        password.setHint(getString(R.string.chrome_auth_password_hint));
        password.setSingleLine(true);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), 0, dp(18), 0);
        TextView host = new TextView(this);
        host.setText(getString(R.string.menu_vault_field_origin,
                expectedHost + (expectedPort == 443 ? "" : ":" + expectedPort)));
        host.setPadding(0, dp(8), 0, dp(8));
        content.addView(host);
        content.addView(username);
        content.addView(password);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_vault_save_title))
                .setView(content)
                .setPositiveButton(getString(R.string.chrome_action_save), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), new SettingsDialogReturn(new Runnable() {
                    @Override public void run() { showPasswordMenu(); }
                }))
                .create();
        dialog.setOnCancelListener(new SettingsDialogReturn(new Runnable() {
            @Override public void run() { showPasswordMenu(); }
        }));
        secureDialog(dialog);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        final String user = username.getText().toString().trim();
                        final String pass = password.getText().toString();
                        if (source != webView || !sameCredentialDocument(expectedUrl, currentPageUrl) ||
                                !expectedHost.equalsIgnoreCase(currentHost()) ||
                                expectedPort != secureCredentialPort(currentPageUrl) ||
                                !requireSecurePage()) {
                            toast(getString(R.string.menu_vault_toast_source_changed));
                            dialog.dismiss();
                            return;
                        }
                        if (user.length() == 0 || pass.length() == 0) {
                            if (user.length() == 0) username.setError(getString(R.string.menu_vault_error_username_empty));
                            if (pass.length() == 0) password.setError(getString(R.string.menu_vault_error_password_empty));
                            return;
                        }
                        if (user.length() > 512 || pass.length() > 8192) {
                            toast(getString(R.string.menu_vault_toast_too_long));
                            return;
                        }
                        final Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                        save.setEnabled(false);
                        services.passwords().saveCredential(expectedHost, expectedPort, user, pass, new PasswordVault.Callback<Void>() {
                            @Override public void onComplete(Void value, Exception error) {
                                if (activityDestroyed) return;
                                if (error == null) {
                                    dialog.dismiss();
                                    toast(getString(R.string.menu_vault_toast_saved));
                                } else {
                                    save.setEnabled(true);
                                    toast(getString(R.string.menu_vault_toast_save_failed, safeMessage(error)));
                                }
                            }
                        });
                    }
                });
            }
        });
        dialog.show();
        webView.evaluateJavascript(CredentialAutofill.captureFieldsScript(), new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                if (activityDestroyed || !dialog.isShowing() || source != webView ||
                        !sameCredentialDocument(expectedUrl, currentPageUrl)) return;
                try {
                    Object decoded = new JSONTokener(value).nextValue();
                    JSONArray fields = new JSONArray(decoded instanceof String ? (String) decoded : String.valueOf(decoded));
                    if (username.getText().length() == 0) username.setText(fields.optString(0, ""));
                    if (password.getText().length() == 0) password.setText(fields.optString(1, ""));
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "解析自动填充字段失败", e);
                }
            }
        });
    }

    private void chooseCredentialToFill() {
        if (!requireSecurePage()) return;
        final String requestedHost = currentHost();
        final int requestedPort = secureCredentialPort(currentPageUrl);
        final String expectedUrl = currentPageUrl;
        final long expectedSequence = navigationSequence;
        services.passwords().forOrigin(requestedHost, requestedPort, new PasswordVault.Callback<List<PasswordVault.Credential>>() {
            @Override public void onComplete(final List<PasswordVault.Credential> credentials, Exception error) {
                if (activityDestroyed) {
                    PasswordVault.clearCredentials(credentials);
                    return;
                }
                if (error != null) {
                    PasswordVault.clearCredentials(credentials);
                    toast(getString(R.string.menu_vault_toast_read_failed, safeMessage(error)));
                    showPasswordMenu();
                    return;
                }
                if (!requestedHost.equalsIgnoreCase(currentHost()) || expectedSequence != navigationSequence ||
                        requestedPort != secureCredentialPort(currentPageUrl) ||
                        !sameCredentialDocument(expectedUrl, currentPageUrl)) {
                    PasswordVault.clearCredentials(credentials);
                    toast(getString(R.string.menu_vault_toast_page_changed));
                    showPasswordMenu();
                    return;
                }
                if (credentials == null || credentials.size() == 0) {
                    PasswordVault.clearCredentials(credentials);
                    toast(getString(R.string.menu_vault_toast_no_credentials));
                    showPasswordMenu();
                    return;
                }
                String[] names = new String[credentials.size()];
                for (int i = 0; i < credentials.size(); i++) names[i] = credentials.get(i).username;
                SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
                    @Override public void run() { showPasswordMenu(); }
                });
                AlertDialog dialog = new AlertDialog.Builder(MainActivity.this)
                        .setTitle(getString(R.string.menu_vault_choose_title))
                        .setItems(names, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                // The dialog's dismiss listener clears the backing list. Pass an
                                // independent copy so the async WebView callback can still validate
                                // the credential after the list is wiped.
                                fillCredentialOnPage(webView, expectedUrl, credentials.get(which).copy(), false, expectedSequence);
                            }
                        }).setNegativeButton(getString(R.string.chrome_action_back_page), back).setOnCancelListener(back)
                        .create();
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface ignored) {
                        PasswordVault.clearCredentials(credentials);
                    }
                });
                secureDialog(dialog);
                dialog.show();
            }
        });
    }

    private void fillCredential(PasswordVault.Credential credential) {
        if (!requireSecurePage()) return;
        fillCredentialOnPage(webView, currentPageUrl, credential, false, navigationSequence);
    }

    private void fillCredentialOnPage(final WebView target, final String expectedUrl,
                                      PasswordVault.Credential credential, final boolean automatic) {
        fillCredentialOnPage(target, expectedUrl, credential, automatic, navigationSequence);
    }

    private void fillCredentialOnPage(final WebView target, final String expectedUrl,
                                      PasswordVault.Credential credential, final boolean automatic,
                                      final long expectedSequence) {
        if (target == null || target != webView || credential == null ||
                expectedSequence != navigationSequence ||
                !isSecureCredentialUrl(target.getUrl()) ||
                !credential.host.equalsIgnoreCase(currentHost()) ||
                credential.port != secureCredentialPort(currentPageUrl) ||
                credential.port != secureCredentialPort(target.getUrl()) ||
                !credential.host.equalsIgnoreCase(hostOf(target.getUrl())) ||
                !sameCredentialDocument(expectedUrl, target.getUrl())) {
            if (!automatic) toast(getString(R.string.menu_vault_toast_fill_source_changed));
            return;
        }
        try {
            target.evaluateJavascript(CredentialAutofill.fillScript(
                            credential.username, credential.password, !automatic),
                    new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    if (target != webView || expectedSequence != navigationSequence ||
                            !isSecureCredentialUrl(currentPageUrl) ||
                            !credential.host.equalsIgnoreCase(currentHost()) ||
                            credential.port != secureCredentialPort(currentPageUrl) ||
                            credential.port != secureCredentialPort(target.getUrl()) ||
                            !credential.host.equalsIgnoreCase(hostOf(target.getUrl())) ||
                            !isSecureCredentialUrl(target.getUrl()) ||
                            !sameCredentialDocument(expectedUrl, currentPageUrl) ||
                            !sameCredentialDocument(expectedUrl, target.getUrl())) return;
                    boolean filled = false;
                    try {
                        Object decoded = new JSONTokener(value == null ? "{}" : value).nextValue();
                        JSONObject state = new JSONObject(decoded instanceof String ? (String) decoded : String.valueOf(decoded));
                        filled = state.optBoolean("filled", false);
                    } catch (Exception e) {
                        if (BuildConfig.DEBUG) Log.w(TAG, "解析填充状态失败", e);
                    }
                    if (filled) toast(getString(automatic ? R.string.menu_vault_toast_filled_auto
                            : R.string.menu_vault_toast_filled));
                    else if (!automatic) toast(getString(R.string.menu_vault_toast_no_form));
                }
            });
        } catch (RuntimeException ignored) {
            if (!automatic) toast(getString(R.string.menu_vault_toast_fill_failed));
        }
    }

    private void manageCredentials() {
        services.passwords().getAll(new PasswordVault.Callback<List<PasswordVault.Credential>>() {
            @Override public void onComplete(final List<PasswordVault.Credential> all, Exception error) {
                if (activityDestroyed) {
                    PasswordVault.clearCredentials(all);
                    return;
                }
                if (error != null) {
                    PasswordVault.clearCredentials(all);
                    toast(getString(R.string.menu_vault_toast_read_failed, safeMessage(error)));
                    showPasswordMenu();
                    return;
                }
                if (all == null || all.size() == 0) {
                    PasswordVault.clearCredentials(all);
                    toast(getString(R.string.menu_vault_toast_empty));
                    showPasswordMenu();
                    return;
                }
                String[] names = new String[all.size()];
                for (int i = 0; i < all.size(); i++) names[i] = all.get(i).host + "\n" + all.get(i).username;
                SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
                    @Override public void run() { showPasswordMenu(); }
                });
                AlertDialog dialog = new AlertDialog.Builder(MainActivity.this)
                        .setTitle(getString(R.string.menu_vault_list_title))
                        .setItems(names, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                showCredentialActions(all.get(which).copy());
                            }
                        })
                        .setNegativeButton(getString(R.string.chrome_action_back_page), back)
                        .setOnCancelListener(back)
                        .create();
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface ignored) {
                        PasswordVault.clearCredentials(all);
                    }
                });
                secureDialog(dialog);
                dialog.show();
            }
        });
    }

    private void showCredentialActions(final PasswordVault.Credential credential) {
        if (credential == null) {
            manageCredentials();
            return;
        }
        final boolean canFill = isSecureCredentialUrl(currentPageUrl) &&
                credential.port == secureCredentialPort(currentPageUrl) &&
                credential.host.equalsIgnoreCase(currentHost());
        String[] actions = new String[] {
                canFill ? getString(R.string.menu_vault_row_fill)
                : getString(R.string.menu_vault_action_open_site),
                getString(R.string.menu_vault_action_copy_username),
                getString(R.string.menu_vault_action_delete)
        };
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { manageCredentials(); }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_vault_actions_title))
                .setMessage(credential.host + (credential.port == 443 ? "" : ":" + credential.port) + "\n" + credential.username)
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface ignored, int which) {
                        if (which == 0) {
                            if (canFill) fillCredential(credential);
                            else loadInput("https://" + credential.host +
                                    (credential.port == 443 ? "" : ":" + credential.port));
                        } else if (which == 1) {
                            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (clipboard != null) {
                                clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.menu_vault_clip_username),
                                        credential.username));
                                toast(getString(R.string.menu_vault_toast_username_copied));
                            }
                            postAfterUiTransition(new Runnable() {
                                @Override public void run() { manageCredentials(); }
                            });
                        } else {
                            confirmDeleteCredential(credential.copy());
                        }
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_back_page), back)
                .setOnCancelListener(back)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) { credential.clear(); }
        });
        secureDialog(dialog);
        dialog.show();
    }

    private void confirmDeleteCredential(final PasswordVault.Credential credential) {
        SettingsDialogReturn back = new SettingsDialogReturn(new Runnable() {
            @Override public void run() { manageCredentials(); }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_vault_delete_title))
                .setMessage(credential.host + (credential.port == 443 ? "" : ":" + credential.port) + "\n" + credential.username)
                .setPositiveButton(getString(R.string.chrome_action_delete), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        services.passwords().delete(credential.id, new PasswordVault.Callback<Void>() {
                            @Override public void onComplete(Void value, Exception error) {
                                if (activityDestroyed) return;
                                if (error == null) toast(getString(R.string.menu_vault_deleted));
                                else toast(getString(R.string.menu_vault_delete_failed, safeMessage(error)));
                                manageCredentials();
                            }
                        });
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), back)
                .setOnCancelListener(back)
                .create();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                if (credential != null) credential.clear();
            }
        });
        secureDialog(dialog);
        dialog.show();
    }

    private void showVaultInfo(final Runnable returnAction) {
        SettingsDialogReturn back = new SettingsDialogReturn(returnAction);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_vault_row_info))
                .setMessage(getString(R.string.menu_vault_info_message))
                .setPositiveButton(getString(R.string.chrome_action_got_it), back)
                .setOnCancelListener(back)
                .show();
    }

    private void secureDialog(final AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null)
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    /**
     * Inline find bar in place of {@code WebView.showFindDialog}: the platform strip has no match
     * counter and no previous/next controls, and it looks nothing like the rest of the chrome.
     */
    private void showFindBar() {
        final WebView target = webView;
        if (target == null || !isNetworkPage(currentPageUrl)) {
            toast(getString(R.string.chrome_toast_find_needs_page));
            return;
        }
        if (findBar != null) {
            dismissFindBar();
            return;
        }
        final int surface = Theme.sheet(nightMode);
        final int textColor = Theme.text(nightMode);
        final int mutedColor = Theme.muted(nightMode);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(4), dp(4));
        bar.setBackground(roundRect(surface, 18));
        bar.setElevation(dp(6));

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(getString(R.string.menu_page_tools_find));
        input.setHintTextColor(Theme.hint(nightMode));
        input.setTextColor(textColor);
        input.setTextSize(Theme.TEXT_BODY_SP);
        input.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setPadding(dp(10), 0, dp(10), 0);
        bar.addView(input, new LinearLayout.LayoutParams(0, dp(Theme.ICON_TARGET_DP), 1f));

        findCounter = new TextView(this);
        findCounter.setTextColor(mutedColor);
        findCounter.setTextSize(12f);
        findCounter.setSingleLine(true);
        findCounter.setPadding(dp(6), 0, dp(6), 0);
        findCounter.setContentDescription(getString(R.string.chrome_a11y_match_count));
        bar.addView(findCounter, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        BrowserIconView previous = iconButton(BrowserIconView.BACK, getString(R.string.chrome_find_previous));
        previous.setTintColor(textColor);
        bar.addView(previous, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        BrowserIconView next = iconButton(BrowserIconView.FORWARD, getString(R.string.chrome_find_next));
        next.setTintColor(textColor);
        bar.addView(next, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));
        BrowserIconView close = iconButton(BrowserIconView.CLOSE, getString(R.string.chrome_find_close));
        close.setTintColor(textColor);
        bar.addView(close, new LinearLayout.LayoutParams(dp(Theme.ICON_TARGET_DP), dp(Theme.ICON_TARGET_DP)));

        target.setFindListener(new WebView.FindListener() {
            @Override public void onFindResultReceived(int activeMatchOrdinal, int numberOfMatches,
                                                      boolean isDoneCounting) {
                if (findCounter == null) return;
                if (numberOfMatches <= 0) {
                    findCounter.setText(isDoneCounting ? getString(R.string.chrome_find_no_match) : "");
                } else {
                    // Chromium reports a zero-based ordinal; the bar counts from 1.
                    findCounter.setText((Math.max(0, activeMatchOrdinal) + 1) + "/" + numberOfMatches);
                }
            }
        });

        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }

            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { }

            @Override public void afterTextChanged(android.text.Editable value) {
                if (target != webView) return;
                String query = value == null ? "" : value.toString().trim();
                if (query.length() == 0) {
                    target.clearMatches();
                    if (findCounter != null) findCounter.setText("");
                    return;
                }
                target.findAllAsync(query);
            }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE ||
                        (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    target.findNext(true);
                    return true;
                }
                return false;
            }
        });
        previous.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (target == webView) target.findNext(false); }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (target == webView) target.findNext(true); }
        });
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissFindBar(); }
        });

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        params.setMargins(dp(8), dp(8), dp(8), 0);
        webContainer.addView(bar, params);
        findBar = bar;
        input.requestFocus();
        showKeyboardFor(input);
        toast(getString(R.string.chrome_toast_find_hint));
    }

    private void dismissFindBar() {
        if (findBar == null) return;
        if (webView != null) {
            webView.clearMatches();
            try { webView.setFindListener(null); } catch (RuntimeException ignored) { }
        }
        webContainer.removeView(findBar);
        findBar = null;
        findCounter = null;
        hideKeyboard();
    }

    private void sharePage() {
        String url = webView.getUrl();
        if (!isNetworkPage(url)) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, (webView.getTitle() == null ? "" : webView.getTitle() + "\n") + url);
        startActivity(Intent.createChooser(share, getString(R.string.menu_page_action_share)));
    }

    private void showStoragePanel(final Runnable backAction) {
        toast(getString(R.string.settings_storage_toast_counting));
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                final StoragePolicy.Snapshot snapshot = StoragePolicy.snapshot(MainActivity.this);
                uiHandler.post(new Runnable() {
                    @Override public void run() { showStorageSnapshot(snapshot, backAction); }
                });
            }
        });
    }

    private void showStorageSnapshot(final StoragePolicy.Snapshot snapshot, final Runnable backAction) {
        String subtitle = getString(R.string.settings_storage_subtitle,
                StoragePolicy.format(snapshot.totalBytes),
                StoragePolicy.format(snapshot.transientBytes),
                StoragePolicy.format(snapshot.siteBytes));
        String[] items = new String[] {
                getString(R.string.settings_storage_action_clear_cache),
                getString(R.string.settings_storage_action_clear_site_data),
                getString(R.string.settings_storage_action_clear_all),
                getString(R.string.settings_storage_action_recount)
        };
        int[] icons = new int[] { BrowserIconView.RELOAD, BrowserIconView.SHIELD, BrowserIconView.CLOSE, BrowserIconView.SEARCH };
        showActionSheet(getString(R.string.settings_title_storage), subtitle, items, icons, null, null, backAction, new SheetHandler() {
            @Override public void onItem(int which) {
                if (which == 0) {
                    webView.clearCache(true);
                    clearConnectionHints();
                    toast(getString(R.string.settings_storage_toast_cache_cleared));
                    showStoragePanel(backAction);
                } else if (which == 1) {
                    CookieManager.getInstance().removeAllCookies(null);
                    CookieManager.getInstance().flush();
                    android.webkit.WebStorage.getInstance().deleteAllData();
                    toast(getString(R.string.settings_storage_toast_site_data_cleared));
                    showStoragePanel(backAction);
                } else if (which == 2) {
                    confirmClearData(new Runnable() {
                        @Override public void run() { showStoragePanel(backAction); }
                    });
                } else {
                    showStoragePanel(backAction);
                }
            }
        });
    }

    private void maybeTrimTransientCache() {
        if (scriptExecutor == null || scriptExecutor.isShutdown()) return;
        if (isMediaCompatibilityHost(currentPageHost)) return;
        long now = System.currentTimeMillis();
        long last = prefs.getLong("last_cache_check", 0L);
        if (now - last < 24L * 60L * 60L * 1000L) return;
        prefs.edit().putLong("last_cache_check", now).apply();
        final String mode = performanceMode;
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                StoragePolicy.Snapshot snapshot = StoragePolicy.snapshot(MainActivity.this);
                long budget = StoragePolicy.budgetBytes(MainActivity.this, mode);
                final boolean substantiallyOverBudget = snapshot.transientBytes > budget + budget / 4L;
                if (!substantiallyOverBudget) return;
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (webView != null) webView.clearCache(false);
                    }
                });
            }
        });
    }

    private void confirmClearData(final Runnable returnAction) {
        SettingsDialogReturn back = new SettingsDialogReturn(returnAction);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_clear_data_title))
                .setMessage(getString(R.string.menu_clear_data_message))
                .setPositiveButton(getString(R.string.chrome_action_clear), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        CookieManager.getInstance().removeAllCookies(new ValueCallback<Boolean>() {
                            @Override public void onReceiveValue(Boolean value) { CookieManager.getInstance().flush(); }
                        });
                        for (BrowserTab tab : tabs) if (tab.liveView != null) {
                            tab.liveView.clearCache(true);
                            tab.liveView.clearFormData();
                            tab.liveView.clearHistory();
                        }
                        if (dataStore != null) dataStore.clearHistory();
                        clearConnectionHints();
                        services.downloads().clear();
                        if (favicons != null) favicons.clear();
                        if (siteSettingsStore != null) siteSettingsStore.clearAll();
                        appliedSiteSettings.clear();
                        for (BrowserTab tab : tabs) if (tab.liveView != null) applySiteSettings(tab.liveView, pageHostFor(tab.liveView));
                        android.webkit.WebStorage.getInstance().deleteAllData();
                        android.webkit.GeolocationPermissions.getInstance().clearAll();
                        android.webkit.WebViewDatabase database = android.webkit.WebViewDatabase.getInstance(MainActivity.this);
                        database.clearHttpAuthUsernamePassword();
                        database.clearFormData();
                        toast(getString(R.string.menu_clear_data_done));
                        continueSettingsPanel(returnAction);
                    }
                })
                .setNegativeButton(getString(R.string.chrome_action_cancel), back)
                .setOnCancelListener(back)
                .show();
    }

    private void clearDataForExit() {
        if (exitDataCleared) return;
        exitDataCleared = true;
        clearConnectionHints();
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
        } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理 Cookie 失败", e);
        }
        try { WebStorage.getInstance().deleteAllData(); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理 WebStorage 失败", e);
        }
        for (BrowserTab tab : tabs) if (tab.liveView != null) {
            try { tab.liveView.clearCache(true); } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理标签页缓存失败", e);
            }
            try { tab.liveView.clearFormData(); } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理表单数据失败", e);
            }
            try { tab.liveView.clearHistory(); } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理标签页历史失败", e);
            }
        }
        if (dataStore != null) dataStore.clearHistory();
        if (dataStore != null) dataStore.clearSession();
        if (siteSettingsStore != null) siteSettingsStore.clearAll();
        if (favicons != null) favicons.clear();
        try { GeolocationPermissions.getInstance().clearAll(); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理地理位置授权失败", e);
        }
        try { WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword(); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "退出时清理 HTTP 认证凭据失败", e);
        }
    }

    private void showCommunityNoticeOnFirstLaunch(Bundle state) {
        if (state != null || prefs.getBoolean(PREF_COMMUNITY_NOTICE_SHOWN, false)) return;
        prefs.edit().putBoolean(PREF_COMMUNITY_NOTICE_SHOWN, true).apply();
        // Never put a large dialog allocation into the launch/first-interaction window.
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) return;
                showCommunityNotice();
            }
        }, 2400L);
    }

    private void showCommunityNotice() {
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_welcome_title))
                .setMessage(getString(R.string.menu_welcome_message, communityInfo()))
                .setPositiveButton(getString(R.string.menu_welcome_action), null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) { enableDialogLinks(dialog); }
        });
        dialog.show();
    }

    private void enableDialogLinks(AlertDialog dialog) {
        TextView message = dialog.findViewById(android.R.id.message);
        if (message == null) return;
        android.text.util.Linkify.addLinks(message, android.text.util.Linkify.WEB_URLS);
        message.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        message.setLinksClickable(true);
    }

    private void showAbout() {
        showAbout(null);
    }

    private void showAbout(final Runnable returnAction) {
        String profile = deviceProfile == null
                ? getString(R.string.settings_about_device_profile_unset) : deviceProfile.summary();
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Median Browser " + appVersionName())
                .setMessage(getString(R.string.menu_about_message, profile, communityInfo()))
                .setPositiveButton(getString(R.string.chrome_action_confirm), null)
                .setNeutralButton(getString(R.string.settings_about_privacy_title), null)
                .setNegativeButton(getString(R.string.menu_about_compat_diagnostics), null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                enableDialogLinks(dialog);
                Button privacy = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (privacy != null) privacy.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showPrivacyNotice(); }
                });
                Button diagnostics = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
                if (diagnostics != null) diagnostics.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showCompatibilityDiagnostics(); }
                });
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface ignored) {
                continueSettingsPanel(returnAction);
            }
        });
        dialog.show();
    }

    private void showCompatibilityDiagnostics() {
        final String report = WebViewCompat.getDocumentStartDiagnosticReport()
                + getString(R.string.menu_compat_report_footer)
                + prefs.getString(PREF_STARTUP_DIAGNOSTIC,
                        getString(R.string.menu_compat_report_no_navigation));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_compat_diagnostics_title))
                .setMessage(report)
                .setPositiveButton(getString(R.string.menu_compat_run_selftest), null)
                .setNeutralButton(getString(R.string.chrome_action_copy), null)
                .setNegativeButton(getString(R.string.chrome_action_close), null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                Button copy = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (copy != null) copy.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Median WebView diagnostics", report));
                            toast(getString(R.string.menu_compat_diagnostics_copied));
                        }
                    }
                });
                Button test = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (test != null) test.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { runDocumentStartSelfTest(); }
                });
            }
        });
        dialog.show();
    }

    private void runDocumentStartSelfTest() {
        if (activityDestroyed || rootFrame == null) return;
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            toast(getString(R.string.menu_compat_toast_unsupported));
            return;
        }
        final WebView probe = new WebView(this);
        final String token = UrlCleaner.randomToken();
        final ScriptHandler[] registration = new ScriptHandler[1];
        final boolean[] finished = new boolean[] { false };
        WebSettings settings = probe.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        probe.setAlpha(0f);
        rootFrame.addView(probe, new FrameLayout.LayoutParams(1, 1));

        final Runnable cleanup = new Runnable() {
            @Override public void run() {
                if (finished[0]) return;
                finished[0] = true;
                if (registration[0] != null) try { registration[0].remove(); } catch (RuntimeException ignored) {}
                if (probe.getParent() instanceof ViewGroup) ((ViewGroup) probe.getParent()).removeView(probe);
                try { probe.stopLoading(); } catch (RuntimeException ignored) {}
                probe.destroy();
            }
        };

        probe.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("String(window.__medianCompatOrder||'missing')", new ValueCallback<String>() {
                    @Override public void onReceiveValue(String value) {
                        boolean passed = value != null && value.contains("before");
                        cleanup.run();
                        if (!activityDestroyed)
                            toast(passed ? getString(R.string.menu_compat_toast_selftest_passed)
                                        : getString(R.string.menu_compat_toast_selftest_failed));
                    }
                });
            }
        });
        try {
            registration[0] = WebViewCompat.addDocumentStartJavaScript(
                    probe, "window.__medianCompatToken=" + JSONObject.quote(token) + ";",
                    "https://median-compat.invalid");
            String html = "<!doctype html><meta charset=utf-8><script>"
                    + "window.__medianCompatOrder=(window.__medianCompatToken===" + JSONObject.quote(token)
                    + ")?'before':'after';</script>compat";
            probe.loadDataWithBaseURL("https://median-compat.invalid/", html, "text/html", "UTF-8", null);
            uiHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (finished[0]) return;
                    cleanup.run();
                    if (!activityDestroyed) toast(getString(R.string.menu_compat_toast_selftest_timeout));
                }
            }, 6000L);
        } catch (RuntimeException error) {
            cleanup.run();
            toast(getString(R.string.menu_compat_toast_selftest_start_failed, safeMessage(error)));
        }
    }

    private String appVersionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception ignored) { return ""; }
    }

    private void showPrivacyNotice() {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_privacy_notice_title))
                .setMessage(getString(R.string.menu_privacy_notice_message))
                .setPositiveButton(getString(R.string.chrome_action_got_it), null)
                .show();
    }

    private void setSearchEngine(String engine) {
        if (searchEngines == null || !searchEngines.contains(engine)) engine = "google";
        searchEngine = engine;
        prefs.edit().putString("search_engine", searchEngine).apply();
        cachedHomeKey = "";
    }

    private void applyPerformanceMode() {
        for (BrowserTab tab : tabs) if (tab.liveView != null) applyPerformanceMode(tab.liveView);
        enforceHotWebViewLimit();
    }

    private void applyPerformanceMode(WebView target) {
        if (target == null) return;
        applyPerformanceMode(target, target.getSettings());
    }

    private void applyPerformanceMode(WebView target, WebSettings settings) {
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        // Chromium rasterizes visible content on demand. Hidden hot tabs do not need
        // pre-rasterized tiles competing with the active page for memory and GPU work.
        settings.setOffscreenPreRaster(false);
        settings.setLoadsImagesAutomatically(true);

        try {
            // Only the visible renderer stays IMPORTANT. Hot background tabs remain
            // restorable but cannot compete at the same OOM/CPU scheduling class.
            boolean active = target == webView;
            target.setRendererPriorityPolicy(active ? WebView.RENDERER_PRIORITY_IMPORTANT : WebView.RENDERER_PRIORITY_BOUND, !active);
        } catch (RuntimeException ignored) {
        }
    }

    private void applyDesktopMode() {
        for (BrowserTab tab : tabs) if (tab.liveView != null) applyDesktopMode(tab.liveView);
    }

    private void applyDesktopMode(WebView target) {
        if (target == null) return;
        WebSettings settings = target.getSettings();
        applyDesktopMode(target, settings, settings.getUserAgentString());
    }

    private void applyDesktopMode(WebView target, WebSettings settings) {
        applyDesktopMode(target, settings, settings.getUserAgentString());
    }

    private void applyDesktopMode(WebView target, WebSettings settings, String currentUserAgent) {
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(pageHostFor(target));
        int desktop = site.get(SiteSettingsStore.DESKTOP);
        boolean enabled = desktop == SiteSettingsStore.ALLOW || (desktop == SiteSettingsStore.INHERIT && desktopMode);
        String mobile = mobileUserAgents.get(target);
        if (mobile == null || mobile.length() == 0) {
            mobile = WebViewPolicy.mobileUserAgent(currentUserAgent);
            mobileUserAgents.put(target, mobile);
        }
        String desiredUserAgent = mobile;
        if (enabled) {
            desiredUserAgent = desktopUserAgent(mobile);
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
        } else {
            settings.setUseWideViewPort(false);
            settings.setLoadWithOverviewMode(false);
        }
        if (!desiredUserAgent.equals(currentUserAgent)) settings.setUserAgentString(desiredUserAgent);
    }

    private String desktopUserAgent(String mobile) {
        String chrome = "Chrome/120.0.0.0";
        int start = mobile == null ? -1 : mobile.indexOf("Chrome/");
        if (start >= 0) {
            int end = mobile.indexOf(' ', start);
            chrome = mobile.substring(start, end < 0 ? mobile.length() : end);
        }
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " + chrome + " Safari/537.36";
    }

    private void applySiteSettings(WebView target, String host) {
        if (target == null) return;
        String normalized = host == null ? "" : host;
        pageHosts.put(target, normalized);
        if (target == webView) currentPageHost = normalized;
        adBlockActiveByView.put(target, Boolean.valueOf(isAdBlockActiveForHost(normalized)));
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(normalized);
        String configKey = normalized + '|' + site.packedStates() +
                '|' + desktopMode + '|' + nightMode + '|' + acceptThirdPartyCookies;
        if (configKey.equals(appliedSiteSettings.get(target))) return;
        WebSettings settings = target.getSettings();
        boolean compatibility = site.compatibilityMode();
        settings.setMixedContentMode(compatibility ? WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE : WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        int javascript = site.get(SiteSettingsStore.JAVASCRIPT);
        int images = site.get(SiteSettingsStore.IMAGES);
        int popups = site.get(SiteSettingsStore.POPUPS);
        int autoplay = site.get(SiteSettingsStore.AUTOPLAY);
        int thirdPartyCookies = site.get(SiteSettingsStore.THIRD_PARTY_COOKIES);
        settings.setJavaScriptEnabled(javascript != SiteSettingsStore.BLOCK);
        settings.setLoadsImagesAutomatically(images != SiteSettingsStore.BLOCK);
        settings.setBlockNetworkImage(images == SiteSettingsStore.BLOCK);
        settings.setTextZoom(site.textZoom());
        settings.setSupportMultipleWindows(compatibility || popups != SiteSettingsStore.BLOCK);
        settings.setJavaScriptCanOpenWindowsAutomatically(popups == SiteSettingsStore.ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(autoplay != SiteSettingsStore.ALLOW);
        boolean allowThirdParty = compatibility || thirdPartyCookies == SiteSettingsStore.ALLOW ||
                (thirdPartyCookies == SiteSettingsStore.INHERIT && acceptThirdPartyCookies);
        CookieManager.getInstance().setAcceptThirdPartyCookies(target, allowThirdParty);
        applyDesktopMode(target, settings);
        applyDarkMode(target, settings);
        appliedSiteSettings.put(target, configKey);
    }

    private boolean shouldCleanTracking(String host) {
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null ? null : siteSettingsStore.forHost(host);
        if (site != null && site.compatibilityMode()) return false;
        int tracking = site == null ? SiteSettingsStore.INHERIT : site.get(SiteSettingsStore.TRACKING_PROTECTION);
        return tracking == SiteSettingsStore.ALLOW ||
                (tracking == SiteSettingsStore.INHERIT && cleanTrackingParameters);
    }

    private void applyCookiePolicyToAll() {
        for (BrowserTab tab : tabs) {
            if (tab.liveView == null) continue;
            appliedSiteSettings.remove(tab.liveView);
            applySiteSettings(tab.liveView, pageHostFor(tab.liveView));
        }
        scheduleCookieFlush();
    }

    /** Current system appearance, independent of the user's preference. */
    private boolean systemInDarkMode() {
        return (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** Quick toggle: follow system → light → dark → follow system. */
    private void cycleThemeMode() {
        applyThemeMode(ThemeMode.next(themeMode), true);
        toast(getString(R.string.chrome_toast_theme, ThemeMode.label(themeMode)));
    }

    private void applyThemeMode(String mode, boolean persist) {
        themeMode = ThemeMode.normalize(mode);
        boolean dark = ThemeMode.isDark(themeMode, systemInDarkMode());
        if (persist) {
            // Keep the legacy boolean in sync: external readers (download centre on older builds)
            // and rollbacks still look at it.
            prefs.edit().putString(ThemeMode.PREF_KEY, themeMode)
                    .putBoolean(ThemeMode.LEGACY_PREF_KEY, dark).apply();
        }
        if (dark == nightMode) return;
        nightMode = dark;
        // The Activity theme drives platform widgets (dialogs, the WebView light/dark hint).
        // Re-applying it in place does not recreate existing views; every surface is repainted
        // explicitly below and in applyDarkMode().
        setTheme(nightMode ? R.style.AppThemeDark : R.style.AppTheme);

        // Immediately update all backgrounds before re-rendering content
        applyDarkMode();

        // Update WebView background color immediately to prevent flash
        if (webView != null) {
            webView.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
        }

        // Update all tab backgrounds
        for (BrowserTab tab : tabs) {
            if (tab.liveView != null) {
                tab.liveView.setBackgroundColor(nightMode ? DARK_WEB : WHITE);
            }
        }

        // Clear cached home render key to force regeneration with new theme
        cachedHomeKey = "";
        renderedHomeKeys.clear();

        // Re-render content after backgrounds are updated
        String activeUrl = webView == null ? currentPageUrl : webView.getUrl();
        if (activeUrl == null || activeUrl.length() == 0) activeUrl = currentPageUrl;
        homeThemeRepairPending = true;
        if (isHomeUrl(activeUrl)) {
            // Rewrite the current home document so the previous theme cannot remain in the
            // WebView back stack as a stale page.
            showHome(true);
        } else if (isQrScannerUrl(activeUrl)) {
            showQrScannerPage();
        } else if (webView != null && isErrorUrl(activeUrl)) {
            // The error screen is a locally generated document. reloadWebView() would replay the
            // HTML built for the previous nightMode, so rebuild it from the stored failure and
            // keep the same token/actions (retry / back / home / copy).
            renderErrorPage();
        } else if (webView != null && isInternalBrowserUrl(activeUrl)) {
            // Reload internal pages (settings, etc.) to apply new theme
            reloadWebView(webView);
        } else if (webView != null && isNetworkPage(activeUrl)) {
            // Re-apply the complete site policy so WebView providers that cache the darkening
            // flag do not leave a light surface behind after a live theme switch.
            appliedSiteSettings.remove(webView);
            applySiteSettings(webView, hostOf(activeUrl));
            webView.postInvalidateOnAnimation();
        }
    }

    private void applyDarkMode() {
        applyThemeSignal();
        for (BrowserTab tab : tabs) if (tab.liveView != null) applyDarkMode(tab.liveView);
        applyChromeTheme();
        refreshActiveSheetTheme();
    }

    private void applyThemeSignal() {
        try { getTheme().applyStyle(nightMode ? R.style.AppThemeSignalDark : R.style.AppThemeSignalLight, true); }
        catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "应用主题信号失败", e);
        }
    }

    /**
     * The only visible focus cue on the omnibox was a 1.2% scale, which is invisible in practice
     * (E-06). A 2dp accent ring also survives a live theme switch because both paths go through
     * this one painter.
     */
    private void applyAddressPillFocus(boolean focused) {
        if (addressPill == null) return;
        GradientDrawable pill = roundRect(Theme.field(nightMode), 999);
        if (focused) pill.setStroke(dp(2), nightMode ? DARK_ACCENT : BLUE);
        addressPill.setBackground(pill);
    }

    private void applyChromeTheme() {
        if (browserChrome == null || topBar == null || bottomBar == null || addressPill == null || addressBar == null) return;
        int background = nightMode ? DARK_BACKGROUND : WHITE;
        int surface = nightMode ? DARK_SURFACE : SURFACE;
        int foreground = nightMode ? DARK_TEXT : TEXT;
        int hint = nightMode ? Theme.HINT_DARK : Theme.HINT_LIGHT;
        if (rootFrame != null) rootFrame.setBackgroundColor(background);
        browserChrome.setBackgroundColor(background);
        topBar.setBackgroundColor(background);
        bottomBar.setBackgroundColor(background);
        if (statusBarBackground != null) statusBarBackground.setBackgroundColor(background);
        if (navigationBarBackground != null) navigationBarBackground.setBackgroundColor(background);
        if (webContainer != null) {
            int webBackground = nightMode ? DARK_WEB : WHITE;
            webContainer.setBackgroundColor(webBackground);
            // During the short WebView construction window the container still owns the
            // startup surface. Repaint that child as well so a live toggle cannot leave a
            // bright rectangle behind the dark chrome.
            for (int i = 0; i < webContainer.getChildCount(); i++) {
                View child = webContainer.getChildAt(i);
                if (child != null && child != webView) child.setBackgroundColor(webBackground);
            }
        }
        applyAddressPillFocus(addressBar.hasFocus());
        addressBar.setTextColor(foreground);
        addressBar.setHintTextColor(hint);
        tintIconTree(topBar, foreground);
        tintIconTree(bottomBar, foreground);
        // Selected/active icons and the progress bar used to keep their light-theme literals
        // (#1A73E8 / BLUE) after a live switch (A-11).
        int accent = nightMode ? DARK_ACCENT : BLUE;
        setActiveIconTint(topBar, accent);
        setActiveIconTint(bottomBar, accent);
        if (progressBar != null) progressBar.setProgressTintList(ColorStateList.valueOf(accent));
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int appearance = nightMode ? 0 : (android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                controller.setSystemBarsAppearance(appearance,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS |
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            window.setStatusBarColor(background);
            window.setNavigationBarColor(background);
        }
        if (Build.VERSION.SDK_INT < 30) {
            int flags = 0;
            if (!nightMode) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
        setImmersiveSystemBars(chromeHiddenByScroll);
    }

    /** True in landscape; the sheet layout differs because height is the scarce axis (C-08). */
    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    /** A sheet may use 90% of a portrait screen; landscape cannot spare that much height (C-08). */
    private float sheetHeightFraction() {
        return isLandscape() ? .80f : .90f;
    }

    /** Outcome callback for {@link #showChoiceSheet}. */
    private interface ChoiceHandler { void onChoice(int index); }

    /**
     * 单选类设置统一走 sheet（C-05）。平台 AlertDialog 没有下拉关闭手势，视觉也与其它设置页
     * 分裂；这里用「✓ 当前选择」标出现值，点一行即生效并回到调用方。
     */
    private void showChoiceSheet(String title, String subtitle, String[] labels, int checked,
                                 final Runnable backAction, final ChoiceHandler handler) {
        showChoiceSheet(title, subtitle, labels, checked, backAction, null, handler);
    }

    /** Same sheet, plus a close action that runs after the scrim/dismiss animation finishes. */
    private void showChoiceSheet(String title, String subtitle, String[] labels, int checked,
                                 final Runnable backAction, final Runnable dismissAction,
                                 final ChoiceHandler handler) {
        String[] rows = new String[labels.length];
        for (int i = 0; i < labels.length; i++) {
            boolean current = i == checked;
            rows[i] = (current ? "✓ " : "") + labels[i]
                    + (current ? getString(R.string.settings_home_value_current_suffix) : "");
        }
        int[] kinds = new int[labels.length];
        java.util.Arrays.fill(kinds, SHEET_ROW_ACTION);
        int[] icons = new int[labels.length];
        java.util.Arrays.fill(icons, BrowserIconView.SETTINGS);
        showActionSheet(title, subtitle, rows, icons, kinds, null, backAction, dismissAction,
                new SheetHandler() {
            @Override public void onItem(int which) { handler.onChoice(which); }
        });
    }

    private void refreshActiveSheetTheme() {
        if (activeOverlayPanel != null && activeOverlaySheet) themeSheetTree(activeOverlayPanel);
    }

    private void themeSheetTree(View view) {
        if (view == null) return;
        int surface = nightMode ? DARK_SHEET : WHITE;
        int primary = nightMode ? DARK_TEXT : TEXT;
        int muted = nightMode ? DARK_MUTED : MUTED;
        int accent = nightMode ? DARK_ACCENT : BLUE;
        Object marker = view.getTag();
        int tag = marker instanceof Integer ? (Integer) marker : 0;
        if (tag == SHEET_TAG_SURFACE) view.setBackground(roundRect(surface, 20));
        else if (tag == SHEET_TAG_PLAIN_SURFACE) {
            // Scroll/list surfaces are separate views; repainting only the rounded panel leaves
            // the old theme visible in the gaps after an in-place mode switch.
            view.setBackgroundColor(surface);
            view.setForeground(null);
            view.setStateListAnimator(null);
            view.setBackgroundTintList(null);
        }
        else if (tag == SHEET_TAG_HANDLE)
            view.setBackground(sheetHandleDrawable());
        else if (tag == SHEET_TAG_ROW) {
            // Rows must be repainted as well as their labels. A platform foreground or animator
            // can otherwise keep the light-theme drawable alive after a live dark-mode switch.
            view.setBackgroundColor(surface);
            view.setForeground(null);
            view.setStateListAnimator(null);
            view.setBackgroundTintList(null);
        }
        else if (tag == SHEET_TAG_FIELD && view instanceof TextView) {
            // C-03: an input row keeps the field ramp (one step off the sheet surface) plus its
            // normal/hint text colours; repainting only the panel leaves a light input on a dark
            // sheet. Radius matches formField()'s 14dp.
            TextView field = (TextView) view;
            field.setTextColor(primary);
            field.setHintTextColor(muted);
            field.setBackground(roundRect(nightMode ? DARK_CARD : SURFACE, 14));
            field.setBackgroundTintList(null);
        }
        else if (tag == SHEET_TAG_BUTTON && view instanceof TextView) {
            // C-03: formButton() fills a submit button with the accent and keeps its label WHITE in
            // both palettes, while the outlined cancel button uses the text ramp — so white == filled.
            TextView button = (TextView) view;
            boolean filled = button.getCurrentTextColor() == WHITE;
            button.setTextColor(filled ? WHITE : primary);
            button.setBackground(roundRect(filled ? accent : (nightMode ? DARK_CARD : SURFACE), 14));
        }
        if (view instanceof BrowserIconView) ((BrowserIconView) view).setTintColor(
                tag == SHEET_TAG_ACCENT ? accent : tag == SHEET_TAG_MUTED ? muted : primary);
        if (view instanceof TextView) {
            if (tag == SHEET_TAG_PRIMARY) ((TextView) view).setTextColor(primary);
            else if (tag == SHEET_TAG_MUTED) ((TextView) view).setTextColor(muted);
            // A checkbox's accent belongs to its tick (handled below), not to its label.
            else if (tag == SHEET_TAG_ACCENT && !(view instanceof android.widget.CheckBox))
                ((TextView) view).setTextColor(accent);
        }
        if (view instanceof Switch) {
            Switch toggle = (Switch) view;
            int[][] states = new int[][] { new int[] { android.R.attr.state_checked }, new int[] {} };
            toggle.setThumbTintList(new ColorStateList(states, new int[] {
                    accent, nightMode ? 0xffbdc1c6 : 0xff757575
            }));
            toggle.setTrackTintList(new ColorStateList(states, new int[] {
                    nightMode ? 0xff2c4a77 : 0xffa9c6f2, nightMode ? 0xff505459 : 0xffbdc1c6
            }));
        }
        // C-03: a form sheet's checkbox is an accent control: tick in the accent, label in the
        // normal text colour (Switch has its own thumb/track rules above).
        if (tag == SHEET_TAG_ACCENT && view instanceof android.widget.CheckBox) {
            android.widget.CheckBox box = (android.widget.CheckBox) view;
            box.setTextColor(primary);
            box.setButtonTintList(ColorStateList.valueOf(accent));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) themeSheetTree(group.getChildAt(i));
        }
    }

    private void tintIconTree(View view, int color) {
        if (view instanceof BrowserIconView) ((BrowserIconView) view).setTintColor(color);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tintIconTree(group.getChildAt(i), color);
        }
    }

    /** Same walk as {@link #tintIconTree}, for the selected/active accent (A-11). */
    private void setActiveIconTint(View view, int color) {
        if (view instanceof BrowserIconView) ((BrowserIconView) view).setActiveColor(color);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) setActiveIconTint(group.getChildAt(i), color);
        }
    }

    private void applyDarkMode(WebView target) {
        if (target == null) return;
        applyDarkMode(target, target.getSettings());
    }

    private void applyDarkMode(WebView target, WebSettings settings) {
        boolean enabled = darkModeEnabled(target);
        target.setBackgroundColor(enabled ? DARK_WEB : WHITE);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            try {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, enabled);
            } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "设置页面算法反色失败", e);
            }
        }
        // Android 10-12 WebView builds commonly expose the support-library feature flag but
        // still implement darkening through the platform Force Dark API. Explicitly clear the
        // flag on every transition too; otherwise a site-level light override can remain dark.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                settings.setForceDark(enabled ? WebSettings.FORCE_DARK_ON : WebSettings.FORCE_DARK_OFF);
            } catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "设置页面强制深色失败", e);
            }
        }
        target.postInvalidateOnAnimation();
    }

    private boolean darkModeEnabled(WebView target) {
        String host = pageHostFor(target);
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null
                ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(host);
        int dark = site.get(SiteSettingsStore.DARK);
        boolean enabled = dark == SiteSettingsStore.ALLOW || (dark == SiteSettingsStore.INHERIT && nightMode);
        return enabled && !isInternalBrowserUrl(target == null ? null : target.getUrl());
    }

    private boolean isMediaCompatibilityHost(String host) {
        if (host == null) return false;
        String value = host.toLowerCase(Locale.US);
        return value.equals("youtube.com") || value.endsWith(".youtube.com") || value.equals("youtu.be") ||
                value.equals("youtube-nocookie.com") || value.endsWith(".youtube-nocookie.com");
    }

    /**
     * B-11: the single sentence for "this action needs a real page". An internal page (home,
     * scanner, error) cannot support the action at all; with no page loaded the user only has to
     * open one, so the two cases keep one wording each instead of four drifting variants.
     */
    private String unavailableText(String url) {
        // The home page has no page yet; other internal pages (scanner, error) exist but cannot
        // carry the action.
        if (url == null || url.length() == 0 || isHomeUrl(url)) return unavailableNeedPage();
        return isInternalBrowserUrl(url) ? unavailableUnsupported() : unavailableNeedPage();
    }

    private boolean isNetworkPage(String url) {
        return url != null && !isReservedInternalHost(url) &&
                (url.regionMatches(true, 0, "https://", 0, 8) ||
                        url.regionMatches(true, 0, "http://", 0, 7));
    }

    private boolean validSearchTemplate(String value) {
        return SearchEngineStore.validTemplate(value);
    }

    private static boolean sameSecureOrigin(String origin, String pageUrl) {
        try {
            URL expected = NetworkSecurity.parseHttpsUrl(origin);
            URL current = NetworkSecurity.parseHttpsUrl(pageUrl);
            return NetworkSecurity.sameOrigin(expected, current);
        } catch (Exception ignored) { return false; }
    }

    private boolean shouldUpgradeHttp(String url) {
        if (!httpsOnly || url == null || !url.regionMatches(true, 0, "http://", 0, 7)) return false;
        String host = hostOf(url);
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null ? null : siteSettingsStore.forHost(host);
        if (site != null && site.compatibilityMode()) return false;
        return host.length() > 0 && !host.endsWith(".onion") && !NetworkSecurity.isObviouslyLocalHost(host);
    }

    private void confirmExternalNavigation(final String url) {
        String scheme;
        try { scheme = Uri.parse(url).getScheme(); } catch (Exception e) { scheme = getString(R.string.chrome_value_external_app); }
        new AlertDialog.Builder(this).setTitle(getString(R.string.chrome_external_open_title))
                .setMessage(getString(R.string.chrome_external_open_message, scheme == null ? getString(R.string.chrome_value_unknown) : scheme))
                .setPositiveButton(getString(R.string.chrome_action_continue), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { startExternalNavigation(url); }
                }).setNegativeButton(getString(R.string.chrome_action_cancel), null).show();
    }

    private void startExternalNavigation(String url) {
        try {
            Intent external;
            if (url.regionMatches(true, 0, "intent:", 0, 7)) {
                Intent parsed = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                if (parsed.getData() == null) throw new IllegalArgumentException(getString(R.string.chrome_toast_external_invalid));
                external = new Intent(Intent.ACTION_VIEW, parsed.getData());
            } else external = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            external.addCategory(Intent.CATEGORY_BROWSABLE);
            external.setComponent(null);
            external.setPackage(null);
            external.setSelector(null);
            int unsafeGrants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
            external.setFlags(external.getFlags() & ~unsafeGrants);
            external.setClipData(null);
            startActivity(external);
        } catch (Exception e) { toast(getString(R.string.chrome_toast_open_link_failed)); }
    }

    private void handleWebPermissionRequest(final WebView source, final PermissionRequest request) {
        if (pendingPermissionRequest != null && pendingPermissionRequest != request) clearPendingWebPermission(true);
        if (request == null || source == null || source != webView || request.getOrigin() == null ||
                !sameSecureOrigin(request.getOrigin().toString(), source.getUrl())) {
            if (request != null) request.deny();
            return;
        }
        if (isQrScannerUrl(source.getUrl()) && qrScannerViews.contains(source)) {
            boolean wantsCamera = false;
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) wantsCamera = true;
            }
            if (!wantsCamera) { request.deny(); return; }
            ArrayList<String> webResources = new ArrayList<String>();
            webResources.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
            ArrayList<String> androidPermissions = new ArrayList<String>();
            androidPermissions.add(Manifest.permission.CAMERA);
            grantWebPermission(source, request.getOrigin().toString(), request,
                    webResources, androidPermissions);
            return;
        }
        final ArrayList<String> webResources = new ArrayList<String>();
        final ArrayList<String> androidPermissions = new ArrayList<String>();
        StringBuilder names = new StringBuilder();
        boolean autoGrant = true;
        String originHost = request.getOrigin().getHost();
        if (originHost == null || originHost.length() == 0) { request.deny(); return; }
        final SiteSettingsStore.SiteSettings site = siteSettingsStore == null
                ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(originHost);
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                int camera = site.get(SiteSettingsStore.CAMERA);
                if (camera == SiteSettingsStore.BLOCK) continue;
                if (camera != SiteSettingsStore.ALLOW) autoGrant = false;
                webResources.add(resource);
                if (!androidPermissions.contains(Manifest.permission.CAMERA)) androidPermissions.add(Manifest.permission.CAMERA);
                if (names.length() > 0) names.append("、");
                names.append(getString(R.string.settings_permission_camera));
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                int microphone = site.get(SiteSettingsStore.MICROPHONE);
                if (microphone == SiteSettingsStore.BLOCK) continue;
                if (microphone != SiteSettingsStore.ALLOW) autoGrant = false;
                webResources.add(resource);
                if (!androidPermissions.contains(Manifest.permission.RECORD_AUDIO)) androidPermissions.add(Manifest.permission.RECORD_AUDIO);
                if (names.length() > 0) names.append("、");
                names.append(getString(R.string.settings_permission_microphone));
            }
        }
        if (webResources.size() == 0) { request.deny(); return; }
        final String expectedOrigin = request.getOrigin().toString();
        if (autoGrant) {
            grantWebPermission(source, expectedOrigin, request, webResources, androidPermissions);
            return;
        }
        DenyDialog deny = new DenyDialog(request, null);
        new AlertDialog.Builder(this).setTitle(getString(R.string.chrome_permission_title, names))
                .setMessage(getString(R.string.chrome_permission_message, originHost == null ? getString(R.string.chrome_value_current_site) : originHost))
                .setPositiveButton(getString(R.string.chrome_action_allow_once), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        grantWebPermission(source, expectedOrigin, request, webResources, androidPermissions);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_block), deny).setOnCancelListener(deny).show();
    }

    private void grantWebPermission(WebView source, String origin, PermissionRequest request,
                                    List<String> webResources, List<String> androidPermissions) {
        if (origin == null || source != webView || !sameSecureOrigin(origin, source.getUrl())) { request.deny(); return; }
        ArrayList<String> missing = new ArrayList<String>();
        for (String permission : androidPermissions) if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        if (missing.size() == 0) request.grant(webResources.toArray(new String[webResources.size()]));
        else {
            if (pendingPermissionRequest != null && pendingPermissionRequest != request) clearPendingWebPermission(true);
            pendingPermissionRequest = request;
            pendingPermissionView = source;
            pendingPermissionOrigin = origin;
            pendingWebPermissionResources = webResources.toArray(new String[webResources.size()]);
            requestPermissions(missing.toArray(new String[missing.size()]), WEB_PERMISSION_REQUEST);
        }
    }

    private void clearPendingWebPermission(boolean deny) {
        PermissionRequest pending = pendingPermissionRequest;
        pendingPermissionRequest = null;
        pendingWebPermissionResources = null;
        pendingPermissionView = null;
        pendingPermissionOrigin = null;
        if (deny && pending != null) pending.deny();
    }

    private void handleGeolocationRequest(final WebView source, final String origin, final GeolocationPermissions.Callback callback) {
        if (callback == null) return;
        if (pendingGeolocationCallback != null && pendingGeolocationCallback != callback) {
            pendingGeolocationCallback.invoke(pendingGeolocationOrigin, false, false);
            pendingGeolocationCallback = null;
            pendingGeolocationOrigin = null;
            pendingGeolocationView = null;
        }
        final String host = hostOf(origin);
        if (source == null || source != webView || !sameSecureOrigin(origin, source.getUrl())) {
            callback.invoke(origin, false, false);
            return;
        }
        SiteSettingsStore.SiteSettings site = siteSettingsStore == null
                ? new SiteSettingsStore.SiteSettings() : siteSettingsStore.forHost(host);
        int location = site.get(SiteSettingsStore.LOCATION);
        if (location == SiteSettingsStore.BLOCK) { callback.invoke(origin, false, false); return; }
        if (location == SiteSettingsStore.ALLOW) {
            grantGeolocation(source, host, origin, callback);
            return;
        }
        DenyDialog deny = new DenyDialog(callback, origin);
        new AlertDialog.Builder(this).setTitle(getString(R.string.chrome_geo_permission_title))
                .setMessage(getString(R.string.chrome_geo_permission_message, host.length() == 0 ? getString(R.string.chrome_value_current_site) : host))
                .setPositiveButton(getString(R.string.chrome_action_allow_once), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        grantGeolocation(source, host, origin, callback);
                    }
                }).setNegativeButton(getString(R.string.chrome_action_block), deny).setOnCancelListener(deny).show();
    }

    private void grantGeolocation(WebView source, String host, String origin, GeolocationPermissions.Callback callback) {
        if (source != webView || !sameSecureOrigin(origin, source.getUrl())) { callback.invoke(origin, false, false); return; }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            callback.invoke(origin, true, false);
        } else {
            pendingGeolocationCallback = callback;
            pendingGeolocationOrigin = origin;
            pendingGeolocationView = source;
            requestPermissions(new String[] { Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION },
                    GEOLOCATION_PERMISSION_REQUEST);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0;
        for (int result : grantResults) if (result != PackageManager.PERMISSION_GRANTED) granted = false;
        if (requestCode == WEB_PERMISSION_REQUEST && pendingPermissionRequest != null) {
            if (granted && pendingWebPermissionResources != null && pendingPermissionView == webView &&
                    pendingPermissionOrigin != null && sameSecureOrigin(pendingPermissionOrigin, webView.getUrl()))
                pendingPermissionRequest.grant(pendingWebPermissionResources);
            else pendingPermissionRequest.deny();
            clearPendingWebPermission(false);
        } else if (requestCode == GEOLOCATION_PERMISSION_REQUEST && pendingGeolocationCallback != null) {
            boolean locationGranted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            pendingGeolocationCallback.invoke(pendingGeolocationOrigin,
                    locationGranted && pendingGeolocationView == webView &&
                            sameSecureOrigin(pendingGeolocationOrigin, webView.getUrl()), false);
            pendingGeolocationCallback = null;
            pendingGeolocationOrigin = null;
            pendingGeolocationView = null;
        }
    }

    private void updateChrome() {
        requestChromeUpdate();
    }

    private void requestChromeUpdate() {
        if (chromeUpdatePending || webView == null) return;
        chromeUpdatePending = true;
        Runnable update = new Runnable() {
            @Override public void run() {
                chromeUpdatePending = false;
                performChromeUpdate();
            }
        };
        rootFrame.postOnAnimation(update);
    }

    private void performChromeUpdate() {
        if (webView == null) return;
        updateImmersivePageLayout();
        updateAddressBar();
        boolean canBack = webView.canGoBack();
        boolean canForward = webView.canGoForward();
        EdgeNavigationController.updateSystemGestureExclusion(webView, edgeNavigationEnabled,
                canBack, canForward);
        if (renderedBackEnabled == null || renderedBackEnabled.booleanValue() != canBack) {
            renderedBackEnabled = Boolean.valueOf(canBack);
            backButton.setEnabled(canBack);
            backButton.setAlpha(canBack ? 1f : .32f);
        }
        if (renderedForwardEnabled == null || renderedForwardEnabled.booleanValue() != canForward) {
            renderedForwardEnabled = Boolean.valueOf(canForward);
            forwardButton.setEnabled(canForward);
            forwardButton.setAlpha(canForward ? 1f : .32f);
        }
        int tabCount = tabs.size();
        if (renderedTabCount == null || renderedTabCount.intValue() != tabCount) {
            renderedTabCount = Integer.valueOf(tabCount);
            tabButton.setCount(tabCount);
        }
        // The pill's left slot is the page's connection state. Advertising it through the same
        // shield glyph as "ad blocking is on" made users read it as a padlock.
        boolean adBlockActive = isAdBlockActiveForHost(currentPageHost);
        boolean securePage = isNetworkPage(currentPageUrl) && isHttpsUrl(currentPageUrl);
        int desiredShieldIcon = !isNetworkPage(currentPageUrl) ? BrowserIconView.SHIELD
                : (securePage ? BrowserIconView.LOCK : BrowserIconView.WARN);
        String desiredShieldDescription = !isNetworkPage(currentPageUrl) ? getString(R.string.chrome_title_protection)
                : (securePage ? getString(R.string.chrome_a11y_shield_secure)
                        : getString(R.string.chrome_a11y_shield_insecure));
        if (renderedShieldActive == null || renderedShieldActive.booleanValue() != adBlockActive ||
                shieldButton.getContentDescription() == null ||
                !desiredShieldDescription.contentEquals(shieldButton.getContentDescription())) {
            renderedShieldActive = Boolean.valueOf(adBlockActive);
            shieldButton.setIcon(desiredShieldIcon);
            shieldButton.setActive(adBlockActive);
            shieldButton.setContentDescription(desiredShieldDescription);
        }
    }

    /**
     * Compact form for the address bar: host plus path and query, scheme dropped.
     * The edit state still gets the full URL from {@code currentPageUrl} when focused.
     */
    private String addressDisplay(String url) {
        if (url == null || url.length() == 0) return "";
        String host = hostOf(url);
        if (host == null || host.length() == 0) return url;
        String path = "";
        try {
            Uri uri = Uri.parse(url);
            String encoded = uri.getEncodedPath();
            String query = uri.getEncodedQuery();
            if (encoded != null) path = encoded;
            if (query != null && query.length() > 0) path = path + "?" + query;
            if ("/".equals(path)) path = "";
        } catch (RuntimeException ignored) {
            return url;
        }
        String display = host + path;
        return display.length() > 120 ? display.substring(0, 119) + "…" : display;
    }

    /** Programmatic write that must not be mistaken for the user typing. */
    private void setAddressBarText(String text) {
        addressBarSyncing = true;
        try {
            addressBar.setText(text);
        } finally {
            addressBarSyncing = false;
        }
    }

    /**
     * A-05 second branch: every navigation the chrome itself starts (back, forward, tab switch,
     * session restore, bookmark open, loadInput) runs through here first. Typed input is either
     * delivered to that navigation or dropped, so the edit mode ends: dirty goes back to false and
     * the suggestion strip closes. Without this the omnibox keeps showing the abandoned text until
     * something clears its focus, and {@link #updateAddressBar()} keeps refusing to write the URL
     * the user is actually looking at.
     */
    private void resetAddressEditing() {
        addressBarEdited = AddressBarSync.dirtyAfterNavigation(addressBarEdited, true);
        if (addressBar == null) return;
        if (!AddressBarSync.showsSuggestions(addressBar.hasFocus(), addressBarEdited))
            hideAddressSuggestions();
    }

    /**
     * Builds the empty strip once with the rest of the chrome (A-12). It sits in the chrome frame
     * directly under the top bar: from there it can own the taps over the page area instead of
     * letting them fall through to the WebView, and it rides along with the chrome's z-order.
     */
    private void buildAddressSuggestions() {
        if (browserChrome == null) return;
        addressSuggestionHost = new FrameLayout(this);
        addressSuggestionHost.setVisibility(View.GONE);
        // Layout-only wrapper: without this it shows up as a nameless group in the a11y tree.
        addressSuggestionHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        // Transparent catcher for taps beside/below the rows. It carries no text of its own, so
        // it and its (empty) subtree stay out of the accessibility tree entirely (E-13).
        View scrim = new View(this);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideAddressSuggestions(); }
        });
        addressSuggestionHost.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        addressSuggestionList = new LinearLayout(this);
        addressSuggestionList.setTag(SHEET_TAG_PLAIN_SURFACE);
        addressSuggestionList.setOrientation(LinearLayout.VERTICAL);
        addressSuggestionList.setBackgroundColor(nightMode ? DARK_SHEET : WHITE);
        addressSuggestionList.setElevation(dp(8));
        // The rows are the focus targets; the scrolling list itself is not (E-13).
        addressSuggestionList.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addressSuggestionList.setFocusable(false);
        addressSuggestionHost.addView(addressSuggestionList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.topMargin = chromeBarHeight();
        params.bottomMargin = chromeBarHeight();
        browserChrome.addView(addressSuggestionHost, params);

        // The focus trigger is installed here rather than inside the omnibox's own
        // OnFocusChangeListener: tools/tests/home_history_behavior_test.js compiles that listener
        // verbatim against a stub host, so it may only touch the omnibox seams the harness
        // provides (tools/ is outside this lane). The tree observer also catches focus moving to a
        // sheet or the page, which is exactly when the strip must go away.
        rootFrame.getViewTreeObserver().addOnGlobalFocusChangeListener(
                new ViewTreeObserver.OnGlobalFocusChangeListener() {
                    @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                        if (newFocus == addressBar) refreshAddressSuggestions();
                        else if (oldFocus == addressBar) hideAddressSuggestions();
                    }
                });
    }

    /**
     * Refills the strip for the current omnibox text. Callers own the dirty decision; this only
     * checks the two states the list cannot live without (focus and a non-empty query).
     */
    private void refreshAddressSuggestions() {
        if (addressSuggestionHost == null || addressSuggestionList == null || addressBar == null) return;
        if (!addressBar.hasFocus() || dataStore == null) {
            hideAddressSuggestions();
            return;
        }
        String query = addressBar.getText().toString().trim();
        if (query.length() == 0) {
            hideAddressSuggestions();
            return;
        }
        List<AddressSuggestion> suggestions = addressSuggestions(query);
        if (suggestions.isEmpty()) {
            hideAddressSuggestions();
            return;
        }
        addressSuggestionList.removeAllViews();
        int primary = nightMode ? DARK_TEXT : TEXT;
        int muted = nightMode ? DARK_MUTED : MUTED;
        int rowHeight = dp(Theme.SHEET_ROW_DETAIL_DP + fontScaleExtra(18));
        for (int i = 0; i < suggestions.size(); i++) {
            final AddressSuggestion suggestion = suggestions.get(i);
            String host = hostOf(suggestion.url);
            String title = suggestion.title == null || suggestion.title.length() == 0
                    ? (host.length() == 0 ? suggestion.url : host) : suggestion.title;
            LinearLayout row = new LinearLayout(this);
            row.setTag(SHEET_TAG_ROW);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(14), 0);
            row.setBackgroundColor(nightMode ? DARK_SHEET : WHITE);
            row.setForeground(null);
            row.setStateListAnimator(null);
            row.setClickable(true);
            row.setFocusable(true);
            // One readable label per row: the title alone hides which site the row goes to.
            row.setContentDescription(host.length() == 0 ? title : title + "，" + host);
            TextView label = new TextView(this);
            label.setTag(SHEET_TAG_PRIMARY);
            label.setText(title);
            label.setTextColor(primary);
            label.setTextSize(14.5f);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView detail = new TextView(this);
            detail.setTag(SHEET_TAG_MUTED);
            detail.setText(addressDisplay(suggestion.url));
            detail.setTextColor(muted);
            detail.setTextSize(12f);
            detail.setSingleLine(true);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.setPadding(0, dp(2), 0, 0);
            detail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(detail, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    hideAddressSuggestions();
                    loadInput(suggestion.url);
                    hideKeyboard();
                    // Leaving edit mode lets the loaded page own the omnibox text again (A-05).
                    addressBar.clearFocus();
                }
            });
            addressSuggestionList.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));
        }
        if (addressSuggestionHost.getVisibility() != View.VISIBLE) {
            addressSuggestionHost.setVisibility(View.VISIBLE);
            Motion.showPage(addressSuggestionHost, addressSuggestionList, reduceMotion());
        }
    }

    private void hideAddressSuggestions() {
        if (addressSuggestionHost == null || addressSuggestionList == null) return;
        if (addressSuggestionHost.getVisibility() != View.VISIBLE) return;
        // Dropped immediately rather than faded out: a closing list must not leave tappable rows
        // over a page that has already navigated.
        addressSuggestionHost.setVisibility(View.GONE);
        addressSuggestionList.removeAllViews();
    }

    /**
     * Merges the two local sources for A-12: history (prefix/contains) and bookmarks (title/URL),
     * at most three each, de-duplicated by URL after ranking and cut to the visible row count.
     * No online suggest endpoint is involved.
     */
    private List<AddressSuggestion> addressSuggestions(String query) {
        String needle = query.toLowerCase(Locale.US);
        ArrayList<AddressSuggestion> pool = new ArrayList<AddressSuggestion>();
        List<BrowserDataStore.HistoryItem> history = dataStore.recentHistory(50, needle);
        int taken = 0;
        for (int i = 0; i < history.size() && taken < ADDRESS_SUGGESTION_SOURCE_LIMIT; i++) {
            BrowserDataStore.HistoryItem item = history.get(i);
            pool.add(new AddressSuggestion(item.title, item.url,
                    suggestionStartsWith(item.title, item.url, needle), item.visits, item.visitedAt));
            taken++;
        }
        List<BrowserDataStore.Bookmark> bookmarks = dataStore.bookmarks();
        taken = 0;
        for (int i = 0; i < bookmarks.size() && taken < ADDRESS_SUGGESTION_SOURCE_LIMIT; i++) {
            BrowserDataStore.Bookmark bookmark = bookmarks.get(i);
            if (!suggestionContains(bookmark.title, bookmark.url, needle)) continue;
            // A bookmark has no visit statistics, so it only ever wins on the prefix rule.
            pool.add(new AddressSuggestion(bookmark.title, bookmark.url,
                    suggestionStartsWith(bookmark.title, bookmark.url, needle), 0, bookmark.createdAt));
            taken++;
        }
        Collections.sort(pool, ADDRESS_SUGGESTION_ORDER);
        ArrayList<AddressSuggestion> merged = new ArrayList<AddressSuggestion>();
        HashSet<String> seen = new HashSet<String>();
        for (int i = 0; i < pool.size() && merged.size() < ADDRESS_SUGGESTION_LIMIT; i++) {
            AddressSuggestion candidate = pool.get(i);
            if (!seen.add(candidate.url)) continue;
            merged.add(candidate);
        }
        return merged;
    }

    private static boolean suggestionContains(String title, String url, String needle) {
        if (needle.length() == 0) return true;
        return (title != null && title.toLowerCase(Locale.US).contains(needle)) ||
                (url != null && url.toLowerCase(Locale.US).contains(needle));
    }

    /** The ranking's first key: the query is a prefix of the title or of the address itself. */
    private static boolean suggestionStartsWith(String title, String url, String needle) {
        if (needle.length() == 0) return false;
        if (title != null && title.toLowerCase(Locale.US).startsWith(needle)) return true;
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith(needle)) return true;
        int scheme = lower.indexOf("://");
        return scheme > 0 && lower.startsWith(needle, scheme + 3);
    }

    private void updateAddressBar() {
        if (addressBar == null) return;
        if (!AddressBarSync.shouldSync(addressBar.hasFocus(), addressBarEdited)) return;
        String url = currentPageUrl;
        // A-05b: history restoration hands back the error document as a data: URL, which the error
        // branch below would otherwise miss and print verbatim in the address bar.
        if (restoredErrorPageUrl(webView, url) != null) url = ERROR_URL;
        String display = "";
        if (isQrScannerUrl(url)) {
            display = getString(R.string.menu_item_scan_qr);
        } else if (isErrorUrl(url)) {
            // Keep the address the user actually tried; the error page itself is an internal URL.
            String failed = webView == null ? null : errorUrls.get(webView);
            if (failed == null || failed.length() == 0) failed = lastFailedUrl;
            String shown = ErrorPageUrlSync.addressBarUrl(true,
                    webView == null ? null : errorSlotUrls.get(webView),
                    webView == null ? -1 : historyIndex(webView),
                    failed);
            display = shown.length() == 0 ? "" : addressDisplay(shown);
        } else if (url != null && !isHomeUrl(url) && !"about:blank".equals(url)) {
            display = addressDisplay(url);
        }
        if (!display.equals(renderedAddress) || !display.contentEquals(addressBar.getText())) {
            renderedAddress = display;
            setAddressBarText(display);
        }
    }

    private void scheduleProgressUpdate(int progress) {
        pendingProgress = progress;
        if (progressUpdatePending || webView == null) return;
        progressUpdatePending = true;
        Runnable update = new Runnable() {
            @Override public void run() {
                progressUpdatePending = false;
                int value = pendingProgress;
                if (value >= 100) {
                    // A navigation can begin while the previous 100% fade is still running.
                    // Cancel that end action before starting the new terminal fade.
                    cancelViewAnimationIfRunning(progressBar);
                    if (renderedProgress != 100) Motion.animateProgress(progressBar, renderedProgress, 100, reduceMotion());
                    renderedProgress = 100;
                    syncRefreshButton();
                    if (progressBar.getVisibility() != View.GONE) {
                        cancelViewAnimationIfRunning(progressBar);
                        progressBar.animate().alpha(0f).setDuration(reduceMotion() ? 70L : 130L).withEndAction(new Runnable() {
                            @Override public void run() { progressBar.setVisibility(View.GONE); progressBar.setAlpha(1f); }
                        }).start();
                    }
                    return;
                }
                if (renderedProgress >= 0 && renderedProgress < 100 && Math.abs(value - renderedProgress) < progressStep()) return;
                int previous = renderedProgress;
                renderedProgress = value;
                syncRefreshButton();
                if (immersiveGestureActive) {
                    cancelViewAnimationIfRunning(progressBar);
                    syncChromeProgress(immersiveGestureOffset);
                    Motion.animateProgress(progressBar, previous, value, reduceMotion());
                    return;
                }
                if (chromeHiddenByScroll || isInPictureInPictureMode()) {
                    cancelViewAnimationIfRunning(progressBar);
                    progressBar.setVisibility(View.GONE);
                    return;
                }
                // Retire the old completion callback before exposing progress for a new load.
                if (previous == 100) cancelViewAnimationIfRunning(progressBar);
                progressBar.setAlpha(1f);
                if (progressBar.getVisibility() != View.VISIBLE) {
                    progressBar.setAlpha(0f);
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.animate().alpha(1f).setDuration(100L).start();
                }
                Motion.animateProgress(progressBar, previous, value, reduceMotion());
            }
        };
        rootFrame.postOnAnimation(update);
    }

    private Uri currentUri() {
        try {
            String url = currentPageUrl;
            return url == null ? null : Uri.parse(url);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** True while the active tab is fetching a page (progress strictly between 0 and 100). */
    private boolean pageLoading() {
        return renderedProgress >= 0 && renderedProgress < 100;
    }

    /**
     * Keeps the address-bar trailing slot honest: a stop button while loading, reload otherwise.
     * Both actions already existed, but "stop" was only reachable through a long press, so the
     * only visible affordance during a slow load was a reload button that restarted the request.
     */
    private void syncRefreshButton() {
        if (refreshButton == null) return;
        boolean loading = pageLoading();
        refreshButton.setIcon(loading ? BrowserIconView.CLOSE : BrowserIconView.RELOAD);
        refreshButton.setContentDescription(loading ? getString(R.string.chrome_action_stop) : getString(R.string.chrome_action_reload));
    }

    private static boolean isHttpsUrl(String url) {
        return url != null && url.regionMatches(true, 0, "https://", 0, 8);
    }

    private String currentHost() {
        return currentPageHost == null ? "" : currentPageHost;
    }

    private boolean isCurrentPageCallback(WebView source, long sequence) {
        return !activityDestroyed && source != null && source == webView && sequence == navigationSequence;
    }

    private String hostOf(String url) {
        try {
            if (url == null) return "";
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if ("content".equalsIgnoreCase(uri.getScheme()) && OfflineContentProvider.AUTHORITY.equals(uri.getAuthority())) return "";
            return host == null || "median.invalid".equalsIgnoreCase(host) ? "" : host.toLowerCase(Locale.US);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private boolean isHomeUrl(String url) {
        return UrlCleaner.isInternalPage(url, "median.invalid");
    }

    private boolean isInternalBrowserUrl(String url) {
        if (!isReservedInternalHost(url)) return false;
        try { return "https".equalsIgnoreCase(Uri.parse(url).getScheme()); }
        catch (RuntimeException ignored) { return false; }
    }

    private boolean isReservedInternalHost(String url) {
        if (url == null) return false;
        try { return "median.invalid".equalsIgnoreCase(Uri.parse(url).getHost()); }
        catch (RuntimeException ignored) { return false; }
    }

    private static String navigationDocumentUrl(String url) {
        if (url == null) return "";
        int fragment = url.indexOf('#');
        return fragment < 0 ? url : url.substring(0, fragment);
    }

    private boolean isQrScannerUrl(String url) {
        if (!UrlCleaner.isHttpsOrigin(url, "median.invalid")) return false;
        try {
            Uri uri = Uri.parse(url);
            return "/scan".equals(uri.getPath()) && uri.getQuery() == null;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private GradientDrawable roundRect(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private android.graphics.drawable.Drawable sheetHandleDrawable() {
        return new android.graphics.drawable.InsetDrawable(
                roundRect(nightMode ? 0x505f6368 : 0x365f6368, 2), 0, dp(14), 0, dp(14));
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View token = addressBar != null ? addressBar : rootFrame;
        if (manager != null && token != null) manager.hideSoftInputFromWindow(token.getWindowToken(), 0);
    }

    private void showKeyboardFor(View view) {
        if (view == null) return;
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
    }

    private void finishFileChooser(Uri[] result) {
        ValueCallback<Uri[]> callback = fileChooserCallback;
        fileChooserCallback = null;
        fileChooserView = null;
        fileChooserDocumentUrl = "";
        if (callback != null) try { callback.onReceiveValue(result); } catch (RuntimeException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "回传文件选择结果失败", e);
        }
    }

    /** System font scale as a WebView text-zoom percentage (100 = default). */
    private int systemTextZoom() {
        try {
            float scale = getResources().getConfiguration().fontScale;
            if (scale <= 0f) return 100;
            return Math.max(80, Math.min(200, Math.round(scale * 100f)));
        } catch (RuntimeException ignored) {
            return 100;
        }
    }

    /** Extra dp a text row needs when the user has enlarged the system font. */
    private int fontScaleExtra(int baseDp) {
        float scale = getResources().getConfiguration().fontScale;
        return Math.max(0, Math.round(baseDp * (Math.max(1f, scale) - 1f)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private String safeMessage(Exception e) {
        return ErrorText.message(e, 180);
    }

    private void writeBackup(final Uri uri) {
        if (uri == null || scriptExecutor == null || scriptExecutor.isShutdown()) return;
        String prepared;
        try {
            JSONObject root = new JSONObject(dataStore.exportJson());
            root.put("bookmarkFolders", new JSONObject(bookmarkFolders.exportJson()));
            prepared = root.toString();
        } catch (Exception error) { toast(getString(R.string.menu_backup_toast_prepare_failed)); return; }
        final String json = prepared;
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                OutputStream output = null;
                Exception failure = null;
                try {
                    output = getContentResolver().openOutputStream(uri, "w");
                    if (output == null) throw new IllegalStateException(getString(R.string.menu_backup_error_open_target));
                    output.write(json.getBytes("UTF-8"));
                    output.flush();
                } catch (Exception e) { failure = e; }
                finally { NetworkSecurity.closeQuietly(output); }
                final Exception error = failure;
                uiHandler.post(new Runnable() { @Override public void run() { toast(error == null ? getString(R.string.menu_backup_toast_bookmarks_exported)
                        : getString(R.string.menu_backup_toast_export_failed, safeMessage(error))); } });
            }
        });
    }

    private void readBackup(final Uri uri) {
        if (uri == null || scriptExecutor == null || scriptExecutor.isShutdown()) return;
        toast(getString(R.string.menu_backup_toast_checking));
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                InputStream input = null;
                int imported = 0;
                Exception failure = null;
                try {
                    input = getContentResolver().openInputStream(uri);
                    if (input == null) throw new IllegalStateException(getString(R.string.menu_backup_error_open_input));
                    ByteArrayOutputStream output = new ByteArrayOutputStream(32 * 1024);
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        if (output.size() + read > 4 * 1024 * 1024) throw new IllegalArgumentException(getString(R.string.menu_backup_error_too_large_bookmarks));
                        output.write(buffer, 0, read);
                    }
                    String raw = output.toString("UTF-8");
                    String trimmed = raw.trim();
                    if (trimmed.startsWith("<")) {
                        imported = importBookmarkHtml(raw);
                    } else {
                        imported = dataStore.importJson(raw);
                        JSONObject root = new JSONObject(raw);
                        JSONObject folders = root.optJSONObject("bookmarkFolders");
                        if (folders != null) bookmarkFolders.mergeJson(folders.toString());
                    }
                } catch (Exception e) { failure = e; }
                finally { NetworkSecurity.closeQuietly(input); }
                final int count = imported;
                final Exception error = failure;
                uiHandler.post(new Runnable() { @Override public void run() {
                    if (error == null) refreshHomeAfterLibraryChange();
                    toast(error == null ? getString(R.string.menu_backup_toast_imported, count)
                            : getString(R.string.menu_backup_toast_import_failed, safeMessage(error)));
                } });
            }
        });
    }

    private int importBookmarkHtml(String raw) {
        List<BookmarkHtmlParser.Item> items = BookmarkHtmlParser.parse(raw);
        if (items.isEmpty()) throw new IllegalArgumentException(getString(R.string.menu_backup_error_html_empty));
        HashMap<String, String> folderIds = new HashMap<String, String>();
        int imported = 0;
        for (BookmarkHtmlParser.Item item : items) {
            BrowserDataStore.Bookmark added = dataStore.addBookmark(item.title, item.url);
            if (added == null) continue;
            imported++;
            String parent = BookmarkFolderStore.ROOT;
            StringBuilder path = new StringBuilder();
            for (String name : item.folders) {
                if (path.length() > 0) path.append('/');
                path.append(name);
                String key = path.toString();
                String folderId = folderIds.get(key);
                if (folderId == null) {
                    BookmarkFolderStore.Folder found = null;
                    for (BookmarkFolderStore.Folder candidate : bookmarkFolders.foldersIn(parent))
                        if (candidate.name.equals(name)) { found = candidate; break; }
                    if (found == null) found = bookmarkFolders.create(name, parent, false);
                    if (found == null) break;
                    folderId = found.id;
                    folderIds.put(key, folderId);
                }
                parent = folderId;
            }
            bookmarkFolders.setParentForUrl(added.url, parent);
        }
        if (imported == 0) throw new IllegalArgumentException(getString(R.string.menu_backup_error_no_new_bookmarks));
        return imported;
    }

    private void showFullBackupPassword(final Uri uri, final boolean exporting) {
        if (uri == null) return;
        final EditText password = new EditText(this);
        password.setHint(exporting ? getString(R.string.menu_backup_password_hint_export)
                : getString(R.string.menu_backup_password_hint_import));
        password.setSingleLine(true);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText confirmation = new EditText(this);
        confirmation.setHint(getString(R.string.menu_backup_password_hint_confirm));
        confirmation.setSingleLine(true);
        confirmation.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), 0, dp(18), 0);
        fields.addView(password);
        if (exporting) fields.addView(confirmation);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(exporting ? getString(R.string.menu_backup_title_export)
                        : getString(R.string.menu_backup_title_restore))
                .setMessage(exporting ? getString(R.string.menu_backup_message_export)
                        : getString(R.string.menu_backup_message_restore))
                .setView(fields)
                .setPositiveButton(exporting ? getString(R.string.menu_backup_action_export)
                        : getString(R.string.menu_backup_action_restore), null)
                .setNegativeButton(getString(R.string.chrome_action_cancel), null).create();
        secureDialog(dialog);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface ignored) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View ignored) {
                        String first = password.getText().toString();
                        if (first.length() < 10 || first.length() > 256) {
                            password.setError(getString(R.string.menu_backup_error_password_length));
                            return;
                        }
                        if (exporting && !first.equals(confirmation.getText().toString())) {
                            confirmation.setError(getString(R.string.menu_backup_error_password_mismatch));
                            return;
                        }
                        dialog.dismiss();
                        if (exporting) createFullBackup(uri, first.toCharArray());
                        else restoreFullBackup(uri, first.toCharArray());
                    }
                });
            }
        });
        dialog.show();
    }

    private void createFullBackup(final Uri uri, final char[] password) {
        toast(getString(R.string.menu_backup_toast_encrypting));
        services.passwords().exportJson(new PasswordVault.Callback<String>() {
            @Override public void onComplete(final String vaultJson, Exception error) {
                if (error != null) {
                    java.util.Arrays.fill(password, '\0');
                    toast(getString(R.string.menu_vault_toast_read_failed, safeMessage(error)));
                    return;
                }
                executeTask(scriptExecutor, new Runnable() {
                    @Override public void run() {
                        OutputStream output = null;
                        Exception failure = null;
                        try {
                            JSONObject root = new JSONObject();
                            root.put("format", "median-portable-state");
                            root.put("version", 1);
                            root.put("createdAt", System.currentTimeMillis());
                            root.put("browser", dataStore.exportPortable());
                            root.put("bookmarkFolders", new JSONObject(bookmarkFolders.exportJson()));
                            root.put("sites", new JSONObject(siteSettingsStore.exportJson()));
                            root.put("scripts", new JSONArray(scriptStore.exportJson()));
                            root.put("filters", new JSONArray(services.filters().exportJson()));
                            root.put("customFilters", prefs.getString("custom_filter_rules", ""));
                            root.put("settings", settingsSnapshot());
                            root.put("passwords", new JSONArray(vaultJson == null ? "[]" : vaultJson));
                            byte[] encoded = PortableBackupCodec.encrypt(root, password);
                            output = getContentResolver().openOutputStream(uri, "w");
                            if (output == null) throw new IllegalStateException(getString(R.string.menu_backup_error_open_target));
                            output.write(encoded);
                            output.flush();
                        } catch (Exception e) { failure = e; }
                        finally {
                            java.util.Arrays.fill(password, '\0');
                            if (output != null) try { output.close(); } catch (Exception e) {
                                if (BuildConfig.DEBUG) Log.w(TAG, "关闭备份输出流失败", e);
                            }
                        }
                        final Exception result = failure;
                        uiHandler.post(new Runnable() {
                            @Override public void run() { toast(result == null ? getString(R.string.menu_backup_toast_full_exported)
                                    : getString(R.string.menu_backup_toast_full_failed, safeMessage(result))); }
                        });
                    }
                });
            }
        });
    }

    private JSONObject settingsSnapshot() throws Exception {
        JSONObject value = new JSONObject();
        value.put("adBlock", adBlockEnabled);
        value.put("desktop", desktopMode);
        value.put("night", nightMode);
        value.put("httpsOnly", httpsOnly);
        value.put("restoreTabs", restoreTabs);
        value.put("homeOpenMode", homeOpenMode());
        value.put("homeCustomUrl", normalizeConfiguredHomeUrl(prefs.getString("home_custom_url", "")));
        value.put("thirdPartyCookies", acceptThirdPartyCookies);
        value.put("searchEngine", searchEngine);
        List<SearchEngineStore.Engine> customEngines = searchEngines.customEngines();
        value.put("customSearch", customEngines.size() == 0 ? "" : customEngines.get(0).template);
        value.put("customSearchEngines", searchEngines.exportJson());
        value.put("performanceMode", performanceMode);
        // Retain the legacy field for older backup readers; the unsafe direct-network mode was
        // removed and is never restored.
        value.put("networkDirect", false);
        value.put("autoPip", autoPictureInPicture);
        value.put("cleanTracking", cleanTrackingParameters);
        value.put("passwordAutofill", passwordAutofillEnabled);
        value.put("passwordSavePrompts", passwordSavePromptsEnabled);
        value.put("siteExceptions", new JSONArray(siteExceptions));
        HomePageConfig home = homePageConfig();
        value.put("homeTitle", home.title);
        value.put("homeSubtitle", home.subtitle);
        value.put("homeLogoStyle", home.logoStyle);
        value.put("homeLogoCode", home.logoCode);
        value.put("homeLogoMode", home.logoMode);
        value.put("homeLogoLetterSpacing", home.logoLetterSpacing);
        value.put("homeLogoGradientAngle", home.logoGradientAngle);
        value.put("homeLogoFontSize", home.logoFontSize);
        value.put("homeLogoFontWeight", home.logoFontWeight);
        value.put("homeLogoImageWidth", home.logoImageWidth);
        value.put("homeLogoImageHeight", home.logoImageHeight);
        value.put("homeLogoImageRadius", home.logoImageRadius);
        value.put("homeAccent", home.accent);
        value.put("homeWallpaperDim", home.wallpaperDim);
        value.put("homeWallpaperBlur", home.wallpaperBlur);
        value.put("homeWallpaperFit", home.wallpaperFit);
        value.put("homeSearchStyle", home.searchStyle);
        value.put("homeLayout", home.layout);
        value.put("homeTileShape", home.tileShape);
        value.put("homeShortcutColumns", home.shortcutColumns);
        value.put("homeShowSearch", home.showSearch);
        value.put("homeShowEngines", home.showEngines);
        value.put("homeShowShortcuts", home.showShortcuts);
        value.put("homeShowCorner", home.showCornerBrand);
        value.put("homeShowClock", home.showClock);
        value.put("homeCustomCss", home.customCss);
        value.put("homeCustomHtmlEnabled", home.customHtmlEnabled);
        value.put("homeCustomHtml", CustomHomeHtml.clean(prefs.getString("home_custom_html", "")));
        value.put("homeCustomHtmlVersion", home.customHtmlVersion);
        return value;
    }

    private void restoreFullBackup(final Uri uri, final char[] password) {
        if (scriptExecutor == null || scriptExecutor.isShutdown()) return;
        toast(getString(R.string.menu_backup_toast_restoring));
        executeTask(scriptExecutor, new Runnable() {
            @Override public void run() {
                InputStream input = null;
                Exception failure = null;
                String passwords = null;
                int bookmarks = 0;
                try {
                    input = getContentResolver().openInputStream(uri);
                    if (input == null) throw new IllegalStateException(getString(R.string.menu_backup_error_open_input));
                    byte[] encoded = NetworkSecurity.readBounded(input, 20 * 1024 * 1024,
                            getString(R.string.menu_backup_error_too_large_full));
                    input = null;
                    JSONObject root = PortableBackupCodec.decrypt(encoded, password);
                    if (!"median-portable-state".equals(root.optString("format")) || root.optInt("version", 0) != 1)
                        throw new IllegalArgumentException(getString(R.string.menu_backup_error_unsupported_version));
                    JSONObject browser = root.getJSONObject("browser");
                    JSONObject sites = root.getJSONObject("sites");
                    JSONArray scripts = root.getJSONArray("scripts");
                    JSONArray filters = root.getJSONArray("filters");
                    JSONArray vault = root.getJSONArray("passwords");
                    JSONObject settings = root.getJSONObject("settings");
                    if (scripts.length() > 128 || filters.length() > 32 || vault.length() > 500)
                        throw new IllegalArgumentException(getString(R.string.menu_backup_error_too_many_entries));
                    bookmarks = dataStore.importPortable(browser);
                    JSONObject folderState = root.optJSONObject("bookmarkFolders");
                    if (folderState != null) bookmarkFolders.importJson(folderState.toString());
                    siteSettingsStore.importJson(sites.toString());
                    scriptStore.importJson(scripts.toString());
                    services.filters().importJson(filters.toString());
                    String custom = root.optString("customFilters", "");
                    if (custom.length() > 256 * 1024) throw new IllegalArgumentException(getString(R.string.menu_backup_error_custom_rules_too_large));
                    prefs.edit().putString("custom_filter_rules", custom).commit();
                    applySettingsSnapshot(settings);
                    passwords = vault.toString();
                } catch (Exception e) { failure = e; }
                finally {
                    java.util.Arrays.fill(password, '\0');
                    if (input != null) try { input.close(); } catch (Exception e) {
                        if (BuildConfig.DEBUG) Log.w(TAG, "关闭备份输入流失败", e);
                    }
                }
                final Exception error = failure;
                final String vaultJson = passwords;
                final int bookmarkCount = bookmarks;
                uiHandler.post(new Runnable() {
                    @Override public void run() {
                        if (error != null) { toast(getString(R.string.menu_backup_toast_restore_failed, safeMessage(error))); return; }
                        services.passwords().importJson(vaultJson, new PasswordVault.Callback<Integer>() {
                            @Override public void onComplete(Integer count, Exception vaultError) {
                                if (vaultError != null) { toast(getString(R.string.menu_backup_toast_vault_restore_failed, safeMessage(vaultError))); return; }
                                finishFullRestore(bookmarkCount, count == null ? 0 : count.intValue());
                            }
                        });
                    }
                });
            }
        });
    }

    private void applySettingsSnapshot(JSONObject value) throws Exception {
        String restoredMode = value.optString("performanceMode", MODE_STANDARD);
        if (!MODE_PERFORMANCE.equals(restoredMode) && !MODE_POWER_SAVE.equals(restoredMode)) restoredMode = MODE_STANDARD;
        String restoredSearch = value.optString("searchEngine", "google");
        String restoredCustomSearch = value.optString("customSearch", "").trim();
        if (!validSearchTemplate(restoredCustomSearch)) restoredCustomSearch = "";
        JSONArray restoredCustomEngines = value.optJSONArray("customSearchEngines");
        boolean legacyRestoreTabs = value.optBoolean("restoreTabs", false);
        String restoredOpenMode = HomeOpenPolicy.normalize(value.optString("homeOpenMode", ""), legacyRestoreTabs);
        String restoredHomeUrl = normalizeConfiguredHomeUrl(value.optString("homeCustomUrl", ""));
        if (HomeOpenPolicy.OPEN_CUSTOM_URL.equals(restoredOpenMode) && restoredHomeUrl.length() == 0)
            restoredOpenMode = HomeOpenPolicy.OPEN_HOME;
        String restoredCustomHtml = CustomHomeHtml.clean(value.optString("homeCustomHtml", ""));
        boolean restoredCustomHtmlEnabled = value.optBoolean("homeCustomHtmlEnabled", false) &&
                CustomHomeHtml.valid(restoredCustomHtml);
        long restoredCustomHtmlVersion = Math.max(0L, value.optLong("homeCustomHtmlVersion", 0L));
        String restoredCustomCss = CustomHomeCss.clean(value.optString("homeCustomCss", ""));
        if (!CustomHomeCss.valid(restoredCustomCss)) restoredCustomCss = "";
        String restoredLogoMode = value.optString("homeLogoMode", "text");
        if (!"text".equals(restoredLogoMode) && !"image".equals(restoredLogoMode) && !"none".equals(restoredLogoMode))
            restoredLogoMode = "text";
        boolean restoredKeepLast = HomeOpenPolicy.KEEP_LAST.equals(restoredOpenMode);
        HashSet<String> exceptions = new HashSet<String>();
        JSONArray array = value.optJSONArray("siteExceptions");
        if (array != null) for (int i = 0; i < array.length() && exceptions.size() < 500; i++) {
            String host = array.optString(i, "").trim().toLowerCase(Locale.US);
            if (host.matches("[a-z0-9._-]{1,253}")) exceptions.add(host);
        }
        HomePageConfig restoredHome = HomePageConfig.createPersonalized(
                value.optString("homeTitle", HomePageConfig.DEFAULT_TITLE),
                value.optString("homeSubtitle", ""), value.optString("homeLogoStyle", "median"),
                value.optString("homeLogoCode", ""), value.optInt("homeLogoLetterSpacing", 0),
                value.optInt("homeLogoGradientAngle", 90), value.optString("homeAccent", "blue"),
                value.optInt("homeWallpaperDim", 28), value.optInt("homeWallpaperBlur", 0),
                value.optString("homeWallpaperFit", "cover"), value.optString("homeSearchStyle", "solid"),
                value.optString("homeLayout", "center"), value.optString("homeTileShape", "rounded"),
                value.optInt("homeShortcutColumns", 4), value.optBoolean("homeShowSearch", true),
                value.optBoolean("homeShowEngines", true), value.optBoolean("homeShowShortcuts", true),
                value.optBoolean("homeShowCorner", true), value.optBoolean("homeShowClock", false),
                restoredCustomHtmlEnabled, false, false, restoredCustomHtmlVersion, 0L, 0L,
                restoredLogoMode, value.optInt("homeLogoFontSize", 47),
                value.optInt("homeLogoFontWeight", 720), value.optInt("homeLogoImageWidth", 132),
                value.optInt("homeLogoImageHeight", 96), value.optInt("homeLogoImageRadius", 0),
                restoredCustomCss);
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean("adblock", value.optBoolean("adBlock", true))
                .putBoolean("desktop", value.optBoolean("desktop", false))
                .putBoolean("night_mode", value.optBoolean("night", false))
                .putBoolean("https_only", value.optBoolean("httpsOnly", true))
                .putBoolean("restore_tabs", restoredKeepLast)
                .putString("home_open_mode", restoredOpenMode)
                .putString("home_custom_url", restoredHomeUrl)
                .putBoolean("accept_third_party_cookies", value.optBoolean("thirdPartyCookies", false))
                .putString("search_engine", restoredSearch)
                .putString("custom_search_template", restoredCustomSearch)
                .putString("performance_mode", restoredMode)
                .putBoolean("auto_picture_in_picture", value.optBoolean("autoPip", false))
                .putBoolean("clean_tracking_parameters", value.optBoolean("cleanTracking", true))
                .putBoolean("password_autofill", value.optBoolean("passwordAutofill", true))
                .putBoolean("password_save_prompts", value.optBoolean("passwordSavePrompts", true))
                .putStringSet("site_exceptions", exceptions)
                .putString("home_title", restoredHome.title)
                .putString("home_subtitle", restoredHome.subtitle)
                .putString("home_logo_style", restoredHome.logoStyle)
                .putString("home_logo_code", restoredHome.logoCode)
                .putString("home_logo_mode", restoredHome.logoMode)
                .putInt("home_logo_letter_spacing", restoredHome.logoLetterSpacing)
                .putInt("home_logo_gradient_angle", restoredHome.logoGradientAngle)
                .putInt("home_logo_font_size", restoredHome.logoFontSize)
                .putInt("home_logo_font_weight", restoredHome.logoFontWeight)
                .putInt("home_logo_image_width", restoredHome.logoImageWidth)
                .putInt("home_logo_image_height", restoredHome.logoImageHeight)
                .putInt("home_logo_image_radius", restoredHome.logoImageRadius)
                .putString("home_accent", restoredHome.accent)
                .putInt("home_wallpaper_dim", restoredHome.wallpaperDim)
                .putInt("home_wallpaper_blur", restoredHome.wallpaperBlur)
                .putString("home_wallpaper_fit", restoredHome.wallpaperFit)
                .putString("home_search_style", restoredHome.searchStyle)
                .putString("home_layout", restoredHome.layout)
                .putString("home_tile_shape", restoredHome.tileShape)
                .putInt("home_shortcut_columns", restoredHome.shortcutColumns)
                .putBoolean("home_show_search", restoredHome.showSearch)
                .putBoolean("home_show_engines", restoredHome.showEngines)
                .putBoolean("home_show_shortcuts", restoredHome.showShortcuts)
                .putBoolean("home_show_corner", restoredHome.showCornerBrand)
                .putBoolean("home_show_clock", restoredHome.showClock)
                .putString("home_custom_css", restoredHome.customCss)
                .putString("home_custom_html", restoredCustomHtml)
                .putBoolean("home_custom_html_enabled", restoredCustomHtmlEnabled)
                .putLong("home_custom_html_version", restoredCustomHtmlVersion);
        if (!editor.commit()) throw new IllegalStateException(getString(R.string.menu_backup_error_settings_save_failed));
        searchEngines.replaceFromJson(restoredCustomEngines, restoredCustomSearch);
        if ("custom".equals(restoredSearch)) {
            List<SearchEngineStore.Engine> migrated = searchEngines.customEngines();
            restoredSearch = migrated.size() == 0 ? "google" : migrated.get(0).id;
        }
        if (!searchEngines.contains(restoredSearch)) restoredSearch = "google";
        prefs.edit().putString("search_engine", restoredSearch).apply();
        adBlockEnabled = value.optBoolean("adBlock", true);
        desktopMode = value.optBoolean("desktop", false);
        nightMode = value.optBoolean("night", false);
        httpsOnly = value.optBoolean("httpsOnly", true);
        restoreTabs = restoredKeepLast;
        acceptThirdPartyCookies = value.optBoolean("thirdPartyCookies", false);
        searchEngine = restoredSearch;
        performanceMode = restoredMode;
        autoPictureInPicture = value.optBoolean("autoPip", false);
        cleanTrackingParameters = value.optBoolean("cleanTracking", true);
        passwordAutofillEnabled = value.optBoolean("passwordAutofill", true);
        passwordSavePromptsEnabled = value.optBoolean("passwordSavePrompts", true);
        siteExceptions = exceptions;
    }

    private void finishFullRestore(int bookmarks, int passwords) {
        appliedSiteSettings.clear();
        refreshUserScriptRegistrations(false);
        rebuildAdBlockRulesAsync(false);
        applyDarkMode();
        applyPerformanceMode();
        applyRestoredTabs();
        updateFilterSubscriptions(false);
        toast(getString(R.string.menu_backup_toast_restored, bookmarks, passwords));
    }

    private void applyRestoredTabs() {
        webContainer.removeAllViews();
        ArrayList<WebView> oldViews = new ArrayList<WebView>();
        for (BrowserTab tab : tabs) if (tab.liveView != null && !oldViews.contains(tab.liveView)) oldViews.add(tab.liveView);
        for (WebView old : oldViews) destroyWebView(old);
        scriptTabValues.clear();
        tabs.clear();
        closedTabs.clear();
        if (restoreTabs) {
            List<BrowserDataStore.SessionTab> restored = dataStore.restoreSession();
            for (BrowserDataStore.SessionTab item : restored) {
                BrowserTab tab = new BrowserTab();
                tab.title = item.title;
                tab.url = item.url;
                tab.pinned = item.pinned;
                tabs.add(tab);
            }
        }
        if (tabs.size() == 0) {
            BrowserTab home = new BrowserTab();
            home.url = configuredHomeUrl();
            tabs.add(home);
        }
        currentTabIndex = restoreTabs ? Math.min(dataStore.restoredSessionIndex(), tabs.size() - 1) : 0;
        BrowserTab active = tabs.get(currentTabIndex);
        webView = createConfiguredWebView();
        bindWebViewToTab(active, webView);
        applyPerformanceMode(webView);
        active.lastActiveAt = SystemClock.uptimeMillis();
        webContainer.addView(webView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        currentPageUrl = active.url;
        currentPageHost = hostOf(active.url);
        pageHosts.put(webView, currentPageHost);
        if (isHomeUrl(active.url)) showHome();
        else if (isQrScannerUrl(active.url)) showQrScannerPage();
        else loadNetworkUrl(webView, active.url);
        renderedTabCount = null;
        requestChromeUpdate();
    }

    private void persistSession() {
        if (dataStore == null) return;
        saveCurrentTab();
        ArrayList<BrowserDataStore.SessionTab> snapshot = new ArrayList<BrowserDataStore.SessionTab>();
        for (BrowserTab tab : tabs) snapshot.add(new BrowserDataStore.SessionTab(tab.title, tab.url, tab.pinned));
        dataStore.saveSession(snapshot, currentTabIndex);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isExternalHttpIntent(intent)) loadInput(intent.getData().toString());
        else if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())) toast(getString(R.string.chrome_toast_external_url_rejected));
        // A launcher tap delivered here means this task was still alive, so the page the user left is
        // what they expect to see. Resetting to the configured startup destination here used to make
        // every return from the background look like a cold start even though the process survived;
        // the startup destination now applies only to a real cold start (onCreate).
    }

    private static boolean isExternalHttpIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return false;
        try {
            NetworkSecurity.parseHttpUrl(intent.getData().toString());
            return true;
        } catch (Exception ignored) { return false; }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        saveCurrentTab();
        Bundle webViewState = captureWebViewState(webView);
        Bundle tabMetadata = captureTabMetadata();
        Bundle browserState = new Bundle();
        if (webViewState != null) browserState.putBundle(STATE_WEBVIEW, webViewState);
        if (tabMetadata != null) browserState.putBundle(STATE_TABS, tabMetadata);
        // Keep the combined browser contribution within the original history-only budget.
        // Tab identity/selection and a reloadable URL take precedence over optional history.
        if (!isBoundedTabState(browserState)) webViewState = null;
        if (webViewState != null) outState.putBundle(STATE_WEBVIEW, webViewState);
        if (tabMetadata != null) outState.putBundle(STATE_TABS, tabMetadata);
        persistSession();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == DOWNLOAD_DIRECTORY_REQUEST) {
            DownloadDirectory.handlePickerResult(this, resultCode, data, new Runnable() {
                @Override public void run() { showDownloadSettings(); }
            });
        } else if (requestCode == QR_SCAN_REQUEST) {
            String scanned = "";
            if (resultCode == RESULT_OK && data != null) {
                scanned = data.getStringExtra("SCAN_RESULT");
                if (scanned == null || scanned.trim().length() == 0) scanned = data.getDataString();
                if (scanned == null || scanned.trim().length() == 0) scanned = data.getStringExtra("result");
            }
            String value = scanned == null ? "" : scanned.trim();
            if (value.length() > 16 * 1024) {
                toast(getString(R.string.menu_qr_toast_payload_too_long));
                if (webView != null && isQrScannerUrl(webView.getUrl())) showQrScannerPage();
            } else if (value.length() > 0) showQrResult(value);
            else if (webView != null && isQrScannerUrl(webView.getUrl())) showQrScannerPage();
        } else if (requestCode == FILE_CHOOSER_REQUEST && fileChooserCallback != null) {
            Uri[] result = null;
            try { result = WebChromeClient.FileChooserParams.parseResult(resultCode, data); }
            catch (RuntimeException e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "解析文件选择结果失败", e);
            }
            WebView chooserView = fileChooserView;
            String current = chooserView == null ? null : chooserView.getUrl();
            if (chooserView == null || chooserView != webView || activityDestroyed ||
                    !fileChooserDocumentUrl.equals(navigationDocumentUrl(current))) result = null;
            finishFileChooser(result);
        } else if (requestCode == BACKUP_EXPORT_REQUEST && resultCode == RESULT_OK && data != null) {
            writeBackup(data.getData());
        } else if (requestCode == BACKUP_IMPORT_REQUEST && resultCode == RESULT_OK && data != null) {
            readBackup(data.getData());
        } else if (requestCode == FULL_BACKUP_EXPORT_REQUEST && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            withVaultUnlock(new Runnable() { @Override public void run() { showFullBackupPassword(uri, true); } });
        } else if (requestCode == FULL_BACKUP_IMPORT_REQUEST && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            withVaultUnlock(new Runnable() { @Override public void run() { showFullBackupPassword(uri, false); } });
        } else if (requestCode == HOME_WALLPAPER_REQUEST) {
            homeCustomization().onImagePickerResult(HomeImageStore.Kind.WALLPAPER, resultCode, data);
        } else if (requestCode == HOME_LOGO_REQUEST) {
            homeCustomization().onImagePickerResult(HomeImageStore.Kind.LOGO, resultCode, data);
        } else if (requestCode == VAULT_UNLOCK_REQUEST) {
            Runnable action = pendingVaultAction;
            Runnable cancelAction = pendingVaultCancelAction;
            pendingVaultAction = null;
            pendingVaultCancelAction = null;
            if (resultCode == RESULT_OK) {
                uiHandler.removeCallbacks(vaultLock);
                vaultUnlockedUntil = SystemClock.elapsedRealtime() + VAULT_UNLOCK_WINDOW_MS;
                uiHandler.postDelayed(vaultLock, VAULT_UNLOCK_WINDOW_MS);
                if (action != null) action.run();
            } else {
                toast(getString(R.string.menu_vault_toast_still_locked));
                continueSettingsPanel(cancelAction);
            }
        }
    }

    @Override
    public void onBackPressed() {
        handleBrowserBack();
    }

    private void handleBrowserBack() {
        if (overlayDismissInProgress) {
            finishOverlayDismissNow();
            return;
        } else if (activeOverlay != null) {
            navigateOverlayBack();
        } else if (findBar != null) {
            dismissFindBar();
        } else if (addressBar != null && addressBar.hasFocus()) {
            // Editing the address bar is a mode: back leaves it instead of navigating the page.
            // Without this branch a half-typed URL plus back closes the tab or the browser.
            // A visible suggestion strip is the inner step of that mode (A-12): the first back
            // only closes the list, so the user stays in edit mode (A-03).
            if (addressSuggestionHost != null && addressSuggestionHost.getVisibility() == View.VISIBLE) {
                hideAddressSuggestions();
            } else {
                addressBar.clearFocus();
                hideKeyboard();
                updateAddressBar();
            }
        } else if (customView != null) {
            exitFullscreen();
        } else if (webView != null && adPickerSessions.containsKey(webView)) {
            finishAdPickerSession(webView, adPickerSessions.get(webView));
        } else if (webView != null && webView.canGoBack()) {
            goBackWebView(webView);
            scheduleRestoredHomeRepair(webView);
        } else if (tabs.size() > 1) {
            closeCurrentTab();
        } else {
            if (clearDataOnExit) clearDataForExit();
            finishAfterTransition();
        }
    }

    private void trimRuntimeCaches(boolean severe) {
        preparedInjection = null;
        adBlock.trimMemory();
        if (scriptStore != null) scriptStore.trimMemory();
        if (services != null) services.trimMemory();
        // The active WebView owns the rendered document; these Java strings are rebuildable.
        cachedHomeKey = "";
        cachedHomeHtml = "";
        if (severe) scriptTabValues.trimMemory();
    }

    @Override
    protected void onStop() {
        persistSession();
        if (dataStore != null) dataStore.flush();
        if (siteSettingsStore != null) siteSettingsStore.flush();
        if (scriptStore != null) scriptStore.flush();
        if (deferredStartupPending) {
            uiHandler.removeCallbacks(deferredStartup);
            deferredStartupPending = false;
        }
        uiHandler.removeCallbacks(vaultLock);
        vaultLock.run();
        // Preserve hot-tab resume behavior. Android's memory-pressure callbacks below own
        // renderer freezing; merely opening another Activity must not turn a hot tab cold.
        if (services != null) services.trimMemory();
        maybeTrimTransientCache();
        super.onStop();
    }

    @Override
    protected void onPause() {
        immersiveGestureActive = false;
        updatePageMargins();
        boolean pictureInPicture = isInPictureInPictureMode();
        activityResumed = pictureInPicture;
        startupReadiness.set(StartupReadiness.RESUMED, pictureInPicture);
        if (webView != null && !pictureInPicture) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (webView != null) {
            webView.onResume();
            resumeQrScannerIfNeeded();
        }
        startupReadiness.set(StartupReadiness.RESUMED, true);
        maybeStartFastStartup();
        maybeCompleteStartup();
        if (pageFinished && isNetworkPage(currentPageUrl)) scheduleDeferredStartupWork();
    }

    @Override
    protected void onUserLeaveHint() {
        if (autoPictureInPicture && webView != null && isNetworkPage(currentPageUrl) &&
                !isInPictureInPictureMode()) enterPagePictureInPicture();
        super.onUserLeaveHint();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPictureInPictureMode, android.content.res.Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPictureInPictureMode, newConfig);
        updatePageMargins();
        if (rootFrame != null) rootFrame.requestApplyInsets();
        if (inPictureInPictureMode) {
            if (topBar != null) topBar.setVisibility(View.INVISIBLE);
            if (bottomBar != null) bottomBar.setVisibility(View.INVISIBLE);
            if (progressBar != null) progressBar.setVisibility(View.GONE);
        } else if (chromeHiddenByScroll) {
            if (topBar != null) topBar.setVisibility(View.INVISIBLE);
            if (bottomBar != null) bottomBar.setVisibility(View.INVISIBLE);
            setImmersiveSystemBars(true);
        } else {
            showBrowserChrome(false);
        }
        activityResumed = inPictureInPictureMode || hasWindowFocus();
        if (webView != null) {
            if (inPictureInPictureMode) webView.onResume();
            else requestChromeUpdate();
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // A-10: rotation and split-screen come through here (they are in the manifest's
        // configChanges), so a window whose height crossed 600dp has to be re-measured here; the
        // Activity is not recreated and buildUi() will not run again.
        if (newConfig.screenHeightDp > 0 && newConfig.screenHeightDp != screenHeightDp) {
            screenHeightDp = newConfig.screenHeightDp;
            applyChromeMetrics();
        }
        // uiMode stays in AndroidManifest's configChanges so a system appearance change does not
        // recreate the Activity. That makes this callback the only place where "follow system"
        // can take effect, otherwise the preference needs a cold start (r2 / finding E-10).
        if (!ThemeMode.SYSTEM.equals(ThemeMode.normalize(themeMode))) return;
        if (systemInDarkMode() == nightMode) return;
        applyThemeMode(ThemeMode.SYSTEM, false);
        // An open sheet was painted for the old palette; close it instead of leaving a
        // half-themed panel on screen. The user reopens it on the new palette.
        if (activeOverlay != null) dismissOverlay();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        boolean runningPressure = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
                level <= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL;
        if (runningPressure || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            boolean severe = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE;
            trimRuntimeCaches(severe);
        }

        boolean releaseTabs;
        if (MODE_POWER_SAVE.equals(performanceMode)) {
            releaseTabs = runningPressure || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN;
        } else if (MODE_PERFORMANCE.equals(performanceMode)) {
            releaseTabs = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE;
        } else {
            releaseTabs = level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE;
        }
        if (releaseTabs) {
            releaseInactiveTabStates();
            if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                    level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE) clearColdTabBundles();
        }
    }

    @Override
    public void onLowMemory() {
        trimRuntimeCaches(true);
        releaseInactiveTabStates();
        clearColdTabBundles();
        super.onLowMemory();
    }

    private void releaseInactiveTabStates() {
        ArrayList<BrowserTab> inactive = new ArrayList<BrowserTab>();
        for (int i = 0; i < tabs.size(); i++) if (i != currentTabIndex && tabs.get(i).liveView != null) inactive.add(tabs.get(i));
        for (BrowserTab tab : inactive) freezeTab(tab);
    }

    private void clearColdTabBundles() {
        for (int i = 0; i < tabs.size(); i++) if (i != currentTabIndex) tabs.get(i).state = null;
    }

    @Override
    protected void onDestroy() {
        activityResumed = false;
        activityDestroyed = true;
        if (adBlockRuleLoader != null) adBlockRuleLoader.close();
        if (startupDataLoader != null) startupDataLoader.close();
        if (connectionHints != null) connectionHints.close();
        if (userScriptNetwork != null) userScriptNetwork.close();
        if (homeCustomizationController != null) homeCustomizationController.close();
        pendingVaultAction = null;
        pendingVaultCancelAction = null;
        uiHandler.removeCallbacks(vaultLock);
        vaultLock.run();
        unregisterPredictiveBack();
        if (!(clearDataOnExit && exitDataCleared)) persistSession();
        clearPendingWebPermission(true);
        if (pendingGeolocationCallback != null) pendingGeolocationCallback.invoke(pendingGeolocationOrigin, false, false);
        pendingGeolocationCallback = null;
        pendingGeolocationOrigin = null;
        pendingGeolocationView = null;
        finishFileChooser(null);
        dismissOverlay();
        uiHandler.removeCallbacksAndMessages(null);
        if (startupExecutor != null) startupExecutor.shutdownNow();
        // Provider startup is process-wide. Do not interrupt its queued work on Activity teardown;
        // its terminal callback retires this executor even if this Activity has been destroyed.
        if (navigationExecutor != null) navigationExecutor.shutdownNow();
        if (scriptExecutor != null) scriptExecutor.shutdownNow();
        if (scriptNetworkExecutor != null) scriptNetworkExecutor.shutdownNow();
        faviconFetchQueued.clear();
        scriptTabValues.clear();
        if (services != null) services.close();
        if (dataStore != null) dataStore.close();
        if (siteSettingsStore != null) siteSettingsStore.close();
        if (scriptStore != null) scriptStore.close();
        if (customView != null) exitFullscreen();
        ArrayList<WebView> views = new ArrayList<WebView>();
        for (BrowserTab tab : tabs) if (tab.liveView != null && !views.contains(tab.liveView)) views.add(tab.liveView);
        for (WebView view : views) destroyWebView(view);
        for (BrowserTab tab : tabs) tab.liveView = null;
        webView = null;
        super.onDestroy();
    }
}
