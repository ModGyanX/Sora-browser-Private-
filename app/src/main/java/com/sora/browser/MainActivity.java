package com.sora.browser;

import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceResponse;
import android.webkit.ValueCallback;
import android.webkit.URLUtil;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.database.Cursor;
import android.os.Environment;
import android.webkit.CookieManager;
import java.io.ByteArrayInputStream;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import android.app.Activity;

import eightbitlab.com.blurview.BlurView;
import eightbitlab.com.blurview.RenderEffectBlur;
import eightbitlab.com.blurview.RenderScriptBlur;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static class Tab { String title = "New Tab"; String url = ""; boolean incognito;
        SoraWebView wv; Bundle state; long lastActive = SystemClock.uptimeMillis(); int blockedPage;
        String pageHost; String groupId; boolean pinned; long lastActiveWall = System.currentTimeMillis(); String pwaManifest, pwaName, pwaIcon, pwaTheme; java.util.LinkedHashSet<String> sniffed = new java.util.LinkedHashSet<>(); // cached — shouldInterceptRequest me per-request Uri.parse nahi
        Tab(boolean i){incognito=i;} }
    static class Shortcut { String title, url, domain; Shortcut(String t,String u){title=t;url=u;domain=domainOf(u);} }
    /** v15 video candidate: source/rank metadata ke saath — galat video auto nahi. */
    static class StreamCand { String url, source="network", poster="", title="";
        int w, h; double dur=-1, area; boolean playing; long size=-1; int score;
        StreamCand(String u, String src){ url=u; source=src; } }

    private SharedPreferences prefs;
    private WebView webView; private ProgressBar progress;
    private View homeContent, webContainer, pillsRow, tabOverlay, dimOverlay, bottomZone, vignetteOverlay;
    private BlurView searchBlur, navBlur;
    private LinearLayout bottomNav;
    private TextView privacyText;
    private boolean perfBrowsing; // true = browsing perf mode (no live blur/video/snapshot)
    private int lastProgressShown = -1; private long lastProgressUiMs;
    private boolean pillUpdateQueued;
    private ImageView wallpaper; private TextureView videoBg;
    private MediaPlayer player; private boolean videoReady;
    private EditText addressInput; private TextView tabCount;
    private LinearLayout shortcutDock, customDock, searchBar;
    private View searchBarWrap, bottomNavWrap;
    private String currentUrl = "";
    private int lastImeBottom = -1; private long lastImeTime = 0;
    private GlassBackdropView glassBackdrop;
    private final Handler glassHandler = new Handler(Looper.getMainLooper());
    private boolean glassLoopRunning;
    private int glassIntervalMs = 120;
    private GridLayout tabGrid;
    private final List<Tab> tabs = new ArrayList<>();
    private int currentTab = 0; private boolean incognitoMode, desktopMode, darkMode = true, onHome = true;
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final ConcurrentHashMap<String, Bitmap> favCache = new ConcurrentHashMap<>();
    private static final int REQ_GALLERY=41, REQ_VOICE=42, REQ_FILE=43;
    private ValueCallback<Uri[]> fileCallback;
    private View fullscreenView; private WebChromeClient.CustomViewCallback fullscreenCb;
    private final Handler hibernateHandler = new Handler(Looper.getMainLooper());
    private boolean forceDark, readerOn;
    private Runnable pendingBioAction;
    private float gestureDownX, gestureDownY; private boolean gestureTracking;
    private TextView tabPill;
    private SoraLogoTextView soraLogo;
    private FrameLayout searchOverlay;
    private LinearLayout searchResultsList;
    private TextView searchAiText, searchStatusText, searchAiTitle;
    private SoraVoice soraVoice;
    private View searchAiCard;
    private String currentSearchQuery = "";
    private String searchTabSel = "All";
    private List<SoraSearch.Result> lastWebResults, lastImageResults;
    private final Handler searchTypeHandler = new Handler(Looper.getMainLooper()); private final Handler tabPillHandler = new Handler(Looper.getMainLooper());
    private static final int REQ_BIO = 44;
    private static final int REQ_AVATAR = 45;
    private FrameLayout sidebarScrim, downloadsOverlay, sniffPill;
    private BlurView sidebarBlur;
    private LinearLayout sidebarPanel, downloadsList;
    private TextView sniffText, dlBadge;
    private String dlFilter = "All";
    private String editProfileId;
    private float edgeDownX, edgeDownY; private boolean edgeTracking;
    // v6 Lens/PiP/Boosters/ProTools
    private static final int REQ_LENS_CAM=46, REQ_LENS_GAL=47, REQ_CAM_PERM=48;
    private FrameLayout lensOverlay, findBar, gestureOverlay, hudPill;
    private ImageView lensPreview; private TextView lensResult, lensTitle, lensBadge, hudText, findCount;
    private LinearLayout lensChips, lensModes;
    private String lensMode="AI Lens"; private Bitmap lensBitmap; private String lensLastText="";
    private EditText findInput; private int findActive=-1, findTotal=0;
    private boolean inPip; private float fsDownX, fsDownY, fsStartVal; private long fsLastTap;
    private final Handler hudHandler=new Handler(Looper.getMainLooper());
    // v7 Ultra-Pro: split / vault / privacy / notes / groups / backup
    private static final int REQ_EXPORT=50, REQ_IMPORT=51, REQ_SITE_PERM=52;
    private boolean splitOn, splitSwapped; private int activePane; // 0 top, 1 bottom
    private Tab splitTab; private float splitRatio=0.5f;
    private FrameLayout splitTopPane, splitBottomPane; private View splitDivider;
    private FrameLayout vaultBanner, fillPill, autofillPill, studyPill; private TextView vaultBannerText, fillPillText;
    private String pendingAiText; private String tabGroupFilter; // null = All
    private android.webkit.PermissionRequest pendingPermReq;
    private android.webkit.GeolocationPermissions.Callback pendingGeoCb;
    private String pendingGeoOrigin; private String lastUpgradedUrl;
    private final java.util.HashSet<String> httpsFallbackDone = new java.util.HashSet<>();
    // v10 V6: pinned/archive, compare, devtools, data saver
    private static volatile boolean devToolsOn; // shouldInterceptRequest zero-overhead check
    private FrameLayout devToolsOverlay; private LinearLayout devConsoleList, devNetworkList, devSourceList;
    private String devTabSel = "Console"; private String devSourceHtml = "";
    private final java.util.ArrayDeque<String[]> devConsole = new java.util.ArrayDeque<>(); // level,msg,line
    private final java.util.ArrayDeque<String[]> devNetwork = new java.util.ArrayDeque<>(); // url,host,type,status
    private LinearLayout pinnedDock; private TextView archivedPill;
    private View devInputRow; private List<Tab> pendingCompareTabs;
    // v12 V8: zapper / pulse / dock
    private FrameLayout zapBar; private TextView zapBarText;
    private final java.util.ArrayDeque<String> zapUndoStack = new java.util.ArrayDeque<>();
    private String detectedFeedUrl = "";
    // v14 V10: workspaces/session/audio mini-bar/reader
    private FrameLayout audioMiniBar; private TextView audioMiniTitle, audioMiniPlay;
    private final Handler v14Handler = new Handler(Looper.getMainLooper());
    private long lastCheckpointMs; private boolean audioMiniDismissed; private int audioSourceTab = -1;
    private TextView workspacePill;

    static String domainOf(String url) {
        try { String h = Uri.parse(url.startsWith("http") ? url : "https://" + url).getHost();
            return h == null ? url : h.replace("www.", ""); } catch (Exception e) { return url; }
    }
    private int dp(int v){ return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Clean omnibox text: search page pe sirf query ("ff"), site pe sirf domain. */
    static String formatDisplayUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return "";
        try {
            Uri uri = Uri.parse(rawUrl);
            if ("sora".equals(uri.getScheme())) {
                String q = uri.getQueryParameter("q");
                return q != null ? q : "Sora Search";
            }
            String host = uri.getHost();
            if (host == null) return rawUrl;
            host = host.toLowerCase(Locale.US);
            String path = uri.getPath() == null ? "" : uri.getPath();
            boolean searchPage =
                    (host.contains("google.") && path.startsWith("/search")) ||
                    (host.contains("bing.com") && path.startsWith("/search")) ||
                    host.contains("duckduckgo.com") ||
                    (host.contains("search.brave.com") && path.startsWith("/search"));
            if (searchPage) {
                String q = uri.getQueryParameter("q");
                if (q != null && !q.trim().isEmpty()) return q;
            }
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (Exception e) { return rawUrl; }
    }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("sora", MODE_PRIVATE);
        try { SoraCrashShield.install(this); } catch(Exception ignored){}
        try {
            Intent launch=getIntent();
            if((launch!=null&&launch.getBooleanExtra(SoraCrashShield.EXTRA_FRESH_START,false))
                    || SoraCrashShield.consumeClearSessionFlag(this))
                prefs.edit().putBoolean("crash_fresh_start",true).apply();
            else if(launch!=null&&launch.getBooleanExtra(SoraCrashShield.EXTRA_SAFE_RESTART,false))
                SoraCrashShield.consumeSafeRestartFlag(this);
        } catch(Exception ignored){}
        try {
            SoraMemoryGovernor gov=SoraMemoryGovernor.register(this);
            gov.registerCache("favicons",severity->{try{
                if(severity>=SoraMemoryGovernor.CRITICAL){for(Bitmap b:favCache.values())try{if(b!=null&&!b.isRecycled())b.recycle();}catch(Exception ignored){}favCache.clear();}
                else if(favCache.size()>40){int n=0;for(String k:new ArrayList<>(favCache.keySet())){Bitmap b=favCache.remove(k);try{if(b!=null&&!b.isRecycled())b.recycle();}catch(Exception ignored){}if(++n>=favCache.size()/2)break;}}
            }catch(Exception ignored){}});
            gov.addListener((level,severity)->runOnUiThread(()->{
                try{
                    if(severity>=SoraMemoryGovernor.MODERATE){
                        for(int i=0;i<tabs.size();i++)if(i!=currentTab&&tabs.get(i).wv!=null&&!tabs.get(i).pinned)hibernateTab(tabs.get(i));
                    }
                    if(severity>=SoraMemoryGovernor.CRITICAL&&hyperLoad!=null)hyperLoad.cancelPrefetch();
                    checkpointSession(true);
                }catch(Exception ignored){}
            }));
        } catch(Exception ignored){}
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(0); getWindow().setNavigationBarColor(0);
        setContentView(R.layout.activity_main);
        bindViews(); setupInsets(); setupLaunchers(); setupVideo(); setupGlass(); setupBackdropBlur();
        SoraAdBlocker.get(this);
        SoraWebView.backgroundPlay = prefs.getBoolean("bg_play", true);
        forceDark = prefs.getBoolean("force_dark", false);
        registerMediaReceiver();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        restoreSessionTabs();
        webView = createTabWebView(tabs.get(currentTab));
        attachActiveWebView(tabs.get(currentTab));
        updatePrivacyPill();
        hibernateHandler.postDelayed(hibernateTick, 60000);
        buildShortcuts(); applyWallpaperState(); wireActions(); updateTabUi(); buildSearchOverlay();
        buildSidebarDownloads(); refreshProfileBtn(); buildV6Overlays(); buildV7Overlays(); buildV8Overlays(); buildV9Overlays(); buildV10Overlays(); buildV11Overlays(); buildV12Overlays(); buildV13Overlays(); buildV14Overlays(); applyDockCustom(); applyUaToAll();
        restorePinnedTabs();
        try { View pp=findViewById(R.id.privacyPill); if(pp!=null){pressAnim(pp);pp.setOnClickListener(v->SoraV14.showPrivacyReport(this));} } catch(Exception ignored){}
        // Lazy optimizer: heavy/secondary kaam first frame ke baad background me
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            try { SoraV12.schedule(this); } catch (Exception ignored) {}
            try { checkAutoArchive(); } catch (Exception ignored) {}
            try { quicHints(); } catch (Exception ignored) {}
        }, 1200);
        SoraDownloadEngine.get(this).setListener(() -> { refreshDlBadge(); if (downloadsOverlay != null && downloadsOverlay.getVisibility()==View.VISIBLE) renderDownloads(); });
        SoraV13.coldStartMs = (System.nanoTime() - SoraV13.bootStartNs) / 1000000L;
        Intent in = getIntent();
        if (in != null && in.getBooleanExtra("open_downloads", false)) showDownloads();
        else if (!handleSoraAction(in) && in != null && Intent.ACTION_VIEW.equals(in.getAction()) && in.getData() != null) openUrl(in.getDataString());
    }

    private void bindViews() {
        wallpaper = findViewById(R.id.wallpaper); videoBg = findViewById(R.id.videoBg);
        dimOverlay = findViewById(R.id.dimOverlay); homeContent = findViewById(R.id.homeContent);
        webContainer = findViewById(R.id.webContainer);
        progress = findViewById(R.id.progress); pillsRow = findViewById(R.id.pillsRow);
        tabOverlay = findViewById(R.id.tabOverlay); addressInput = findViewById(R.id.addressInput);
        tabCount = findViewById(R.id.tabCount); shortcutDock = findViewById(R.id.shortcutDock);
        customDock = findViewById(R.id.customDock); searchBar = findViewById(R.id.searchBar);
        glassBackdrop = findViewById(R.id.glassBackdrop);
        searchBarWrap = findViewById(R.id.searchBarWrap);
        bottomNavWrap = findViewById(R.id.bottomNavWrap);
        bottomNav = findViewById(R.id.bottomNav);
        searchBlur = findViewById(R.id.searchBlur);
        navBlur = findViewById(R.id.navBlur);
        vignetteOverlay = findViewById(R.id.vignetteOverlay);
        privacyText = findViewById(R.id.privacyText);
        bottomZone = findViewById(R.id.bottomZone);
        tabGrid = findViewById(R.id.tabGrid);
        soraLogo = findViewById(R.id.soraLogo);
    }

    private void setupInsets() {
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, ime = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(android.view.WindowInsets.Type.systemBars()).top;
                bottom = insets.getInsets(android.view.WindowInsets.Type.systemBars()).bottom;
                ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            homeContent.setPadding(0, top, 0, 0);
            webContainer.setPadding(0, top, 0, 0);
            // adjustNothing: bottom zone kabhi resize/push nahi hota — title, dock,
            // pill aur video bilkul nahi hilte. Sirf search bar float karta hai.
            bottomZone.setPadding(dp(16), 0, dp(16), bottom + dp(12));
            tabOverlay.setPadding(dp(20), top + dp(16), dp(20), bottom + dp(16));
            handleIme(ime, bottom);
            return insets;
        });
    }

    /** Keyboard open: sirf search bar keyboard ke upar (12dp margin), nav + pills fade out. */
    private void handleIme(int imeBottom, int navBottom) {
        if (searchBarWrap == null) return;
        // Resting state me search bar ka bottom edge screen-bottom se itna upar hai:
        // zone padding (nav+12) + bottom nav (56) + margin (12)
        int restingBottom = navBottom + dp(12) + dp(56) + dp(12);
        int desiredBottom = imeBottom + dp(12);
        float targetTy = desiredBottom > restingBottom ? -(desiredBottom - restingBottom) : 0f;
        float fade = Math.min(1f, imeBottom / (float) dp(140));
        float navAlpha = 1f - fade;
        long now = SystemClock.uptimeMillis();
        boolean progressive = lastImeBottom >= 0 && now - lastImeTime < 90
                && Math.abs(imeBottom - lastImeBottom) < dp(120);
        lastImeBottom = imeBottom; lastImeTime = now;
        if (progressive) {
            // IME insets khud animate ho rahe hain — seedha follow karo, bilkul sync rahega
            searchBarWrap.animate().cancel();
            bottomNavWrap.animate().cancel();
            pillsRow.animate().cancel();
            searchBarWrap.setTranslationY(targetTy);
            applyNavPillsAlpha(navAlpha);
        } else {
            // Ek jump me inset aaya (kuch OEMs) — smooth animate karo
            searchBarWrap.animate().translationY(targetTy).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            if (navAlpha > 0f) bottomNavWrap.setVisibility(View.VISIBLE);
            bottomNavWrap.animate().alpha(navAlpha).setDuration(200)
                    .withEndAction(() -> { if (bottomNavWrap.getAlpha() < 0.02f) bottomNavWrap.setVisibility(View.INVISIBLE); })
                    .start();
            // Alpha hamesha update karo (web pe bhi) — warna keyboard fade ke baad
            // alpha 0 pe atak jata tha aur Home pe blank ghost pills dikhte the.
            if (onHome && navAlpha > 0f) pillsRow.setVisibility(View.VISIBLE);
            pillsRow.animate().alpha(navAlpha).setDuration(200)
                    .withEndAction(() -> { if (onHome && pillsRow.getAlpha() < 0.02f) pillsRow.setVisibility(View.INVISIBLE); })
                    .start();
        }
        if (onHome && glassBackdrop != null) glassBackdrop.invalidate();
        lastImeForSuggest = imeBottom;
        if (suggestPanel != null && suggestPanel.getVisibility() == View.VISIBLE) positionSuggestPanel();
    }
    private void applyNavPillsAlpha(float alpha) {
        bottomNavWrap.setAlpha(alpha);
        bottomNavWrap.setVisibility(alpha < 0.02f ? View.INVISIBLE : View.VISIBLE);
        pillsRow.setAlpha(alpha);
        if (onHome) pillsRow.setVisibility(alpha < 0.02f ? View.INVISIBLE : View.VISIBLE);
    }

    /** Asli backdrop blur search bar + bottom nav ke peeche — SIRF Home pe.
     *  Browsing me live blur band + static smoked glass (scrolling WebView ke upar
     *  har frame capture FPS destroy karta tha). Text/icons hamesha sharp. */
    private void setupBackdropBlur() {
        android.view.ViewGroup root = findViewById(R.id.root);
        int[] blurIds = {R.id.searchBlur, R.id.navBlur};
        for (int id : blurIds) {
            BlurView blur = findViewById(id);
            if (blur == null) continue;
            final float r = dp(32);
            blur.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline o) {
                    o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                }
            });
            blur.setClipToOutline(true);
            if (Build.VERSION.SDK_INT >= 31) {
                blur.setupWith(root, new RenderEffectBlur())
                        .setBlurRadius(22f)
                        .setOverlayColor(0x8A10131C)
                        .setBlurAutoUpdate(true);
            } else {
                blur.setupWith(root, new RenderScriptBlur(this))
                        .setBlurRadius(22f)
                        .setOverlayColor(0x8A10131C)
                        .setBlurAutoUpdate(true);
            }
        }
    }

    private void setupLaunchers() { /* plain startActivityForResult */ }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_BIO) {
            Runnable a = pendingBioAction; pendingBioAction = null;
            if (resultCode == RESULT_OK && a != null) a.run(); else toast("Unlock nahi hua");
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) writeBackup(data.getData());
            return;
        }
        if (requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) readBackup(data.getData());
            return;
        }
        if (requestCode == REQ_LENS_CAM || requestCode == REQ_LENS_GAL) {
            if (resultCode == RESULT_OK && data != null) handleLensImage(requestCode, data);
            return;
        }
        if (requestCode == REQ_FILE) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    result = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < result.length; i++) result[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) result = new Uri[]{data.getData()};
            }
            if (fileCallback != null) fileCallback.onReceiveValue(result);
            fileCallback = null; return;
        }
        if ((requestCode == REQ_THEME_VIDEO || requestCode == REQ_THEME_PHOTO)
                && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try { getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            copyThemeMedia(data.getData(), requestCode == REQ_THEME_VIDEO);
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_AVATAR && data.getData() != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            if (editProfileId != null) {
                SoraProfileManager.Profile cur = null;
                for (SoraProfileManager.Profile pr : SoraProfileManager.get(this).list()) if (pr.id.equals(editProfileId)) cur = pr;
                SoraProfileManager.get(this).updateProfile(editProfileId, cur != null ? cur.name : null,
                        cur != null ? cur.style : 0, uri.toString());
                refreshProfileBtn(); toast("Profile photo lag gaya");
            }
        } else if (requestCode == REQ_GALLERY && data.getData() != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            prefs.edit().putString("wallpaper_uri", uri.toString()).putBoolean("use_video", false).apply();
            applyWallpaperState(); toast("Wallpaper lag gaya");
        } else if (requestCode == REQ_VOICE) {
            ArrayList<String> res = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (res != null && !res.isEmpty()) { addressInput.setText(res.get(0)); performSearch(); }
        }
    }


    // ---------- iOS 26 Liquid Glass ----------
    private void applyGlass(View v, int radiusDp, int elevationDp) { applyGlass(v, radiusDp, elevationDp, true); }
    private void applyGlass(View v, int radiusDp, int elevationDp, boolean registerBackdrop) {
        if (v == null) return;
        final float r = dp(radiusDp);
        v.setElevation(dp(elevationDp));
        v.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        if (Build.VERSION.SDK_INT >= 28) {
            v.setOutlineAmbientShadowColor(0xFF000000);
            v.setOutlineSpotShadowColor(0xFF1A050A);
        }
        if (registerBackdrop) glassBackdrop.register(v, r);
    }
    private void setupGlass() {
        applyGlass(findViewById(R.id.btnWallpaper), 21, 8);
        applyGlass(findViewById(R.id.btnSidebar), 27, 10);
        applyGlass(findViewById(R.id.btnProfile), 27, 10);
        applyGlass(shortcutDock, 28, 10);
        applyGlass(customDock, 28, 10);
        applyGlass(findViewById(R.id.privacyPill), 32, 8);
        applyGlass(findViewById(R.id.btnAi), 32, 10);
        applyGlass(findViewById(R.id.btnIncognito), 32, 10);
        // Search/nav: asli BlurView backdrop hai — snapshot patch double/pixelated hota tha
        applyGlass(searchBarWrap, 32, 12, false);
        applyGlass(bottomNavWrap, 32, 12, false);
        ((android.widget.ScrollView) homeContent).setOnScrollChangeListener(
            (v, x, y, ox, oy) -> glassBackdrop.invalidate());
    }
    private final Runnable glassTick = new Runnable() {
        public void run() {
            if (!glassLoopRunning) return;
            if (!onHome) { glassLoopRunning = false; return; } // browsing: snapshot capture pura band
            long t0 = SystemClock.uptimeMillis();
            captureGlassBackdrop();
            long took = SystemClock.uptimeMillis() - t0;
            glassIntervalMs = took > 30 ? 240 : 120; // jank guard: slow capture -> slower refresh
            glassHandler.postDelayed(this, glassIntervalMs);
        }
    };
    private void startGlassLoop() {
        if (glassLoopRunning || !onHome) return; // snapshot loop sirf Home pe
        glassLoopRunning = true;
        glassHandler.post(glassTick);
    }
    private void stopGlassLoop() {
        glassLoopRunning = false;
        glassHandler.removeCallbacks(glassTick);
    }
    private void captureGlassBackdrop() {
        if (glassBackdrop == null || glassBackdrop.getWidth() == 0) return;
        if (!onHome || tabOverlay.getVisibility() == View.VISIBLE) return;
        int sw = Math.max(1, glassBackdrop.getWidth() / 8);
        int sh = Math.max(1, glassBackdrop.getHeight() / 8);
        try {
            Bitmap bmp = null;
            if (prefs.getBoolean("use_video", true) && videoBg.isAvailable()) {
                bmp = videoBg.getBitmap(sw, sh);
            } else if (wallpaper.getVisibility() == View.VISIBLE && wallpaper.getWidth() > 0) {
                bmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                c.scale((float) sw / wallpaper.getWidth(), (float) sh / wallpaper.getHeight());
                wallpaper.draw(c);
            }
            if (bmp != null) glassBackdrop.setSnapshot(boxBlur(bmp, 7));
        } catch (Exception ignored) { /* smoked fill still carries the glass look */ }
    }

    /** Separable box blur on the small snapshot — coarse pixels smooth frost ban jate hain. */
    private Bitmap boxBlur(Bitmap src, int radius) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w < 3 || h < 3) return src;
            int[] px = new int[w * h];
            src.getPixels(px, 0, w, 0, 0, w, h);
            int[] tmp = new int[w * h];
            for (int pass = 0; pass < 2; pass++) {
                // horizontal
                for (int y = 0; y < h; y++) {
                    int row = y * w; long r = 0, g = 0, b = 0; int n = 0;
                    for (int x = -radius; x <= radius; x++) {
                        int c = px[row + Math.max(0, Math.min(w - 1, x))];
                        r += (c >> 16) & 0xFF; g += (c >> 8) & 0xFF; b += c & 0xFF; n++;
                    }
                    for (int x = 0; x < w; x++) {
                        tmp[row + x] = 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
                        int co = px[row + Math.max(0, x - radius)], ci = px[row + Math.min(w - 1, x + radius + 1)];
                        r += ((ci >> 16) & 0xFF) - ((co >> 16) & 0xFF);
                        g += ((ci >> 8) & 0xFF) - ((co >> 8) & 0xFF);
                        b += (ci & 0xFF) - (co & 0xFF);
                    }
                }
                // vertical
                for (int x = 0; x < w; x++) {
                    long r = 0, g = 0, b = 0; int n = 0;
                    for (int y = -radius; y <= radius; y++) {
                        int c = tmp[Math.max(0, Math.min(h - 1, y)) * w + x];
                        r += (c >> 16) & 0xFF; g += (c >> 8) & 0xFF; b += c & 0xFF; n++;
                    }
                    for (int y = 0; y < h; y++) {
                        px[y * w + x] = 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
                        int co = tmp[Math.max(0, y - radius) * w + x], ci = tmp[Math.min(h - 1, y + radius + 1) * w + x];
                        r += ((ci >> 16) & 0xFF) - ((co >> 16) & 0xFF);
                        g += ((ci >> 8) & 0xFF) - ((co >> 8) & 0xFF);
                        b += (ci & 0xFF) - (co & 0xFF);
                    }
                }
            }
            Bitmap out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            if (out != src) src.recycle();
            return out;
        } catch (Exception e) { return src; }
    }

    // ---------- Live video background ----------
    private void setupVideo() {
        videoBg.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { startVideo(st); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { applyVideoTransform(); }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { releasePlayer(); return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
    }
    private void startVideo(SurfaceTexture st) {
        if (!onHome) return; // browsing me GPU pura WebView ko — video Home pe hi chalega
        String bgm = bgMode();
        if (!bgm.equals("video") && !bgm.equals("custom_video")) return;
        try {
            releasePlayer();
            player = new MediaPlayer();
            String customPath = prefs.getString("theme_video_path", null);
            if (bgm.equals("custom_video") && customPath != null && new java.io.File(customPath).exists())
                player.setDataSource(customPath);
            else {
                Uri uri = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.sora_bg);
                player.setDataSource(this, uri);
            }
            player.setSurface(new Surface(st));
            player.setVolume(0f, 0f); player.setLooping(true);
            player.setOnPreparedListener(mp -> { videoReady = true; applyVideoTransform(); mp.start(); });
            player.setOnErrorListener((mp, a, b) -> true);
            player.prepareAsync();
        } catch (Exception e) { /* static wallpaper fallback stays */ }
    }
    private void applyVideoTransform() {
        if (player == null || videoBg.getWidth() == 0) return;
        int vw = player.getVideoWidth(), vh = player.getVideoHeight();
        if (vw == 0 || vh == 0) return;
        float viewW = videoBg.getWidth(), viewH = videoBg.getHeight();
        float scale = Math.max(viewW / vw, viewH / vh);
        float sx = (vw * scale) / viewW, sy = (vh * scale) / viewH;
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(sx, sy, viewW / 2f, viewH / 2f);
        videoBg.setTransform(m);
    }
    private void releasePlayer() {
        if (player != null) { try { player.stop(); } catch (Exception ignored) {} player.release(); player = null; videoReady = false; }
    }
    @Override protected void onResume() {
        super.onResume();
        if (soraLogo != null) soraLogo.setAnimationEnabled(onHome);
        if (onHome && player != null && videoReady && !player.isPlaying()) player.start();
        // ROOT-CAUSE FIX: onPause me WebView pause hota tha lekin yahan resume kabhi
        // nahi hota tha — pehli baar notification-permission dialog (ya app background)
        // ke baad paused WebView search/shortcut pe kuch load/render nahi karta tha.
        Tab tab = tabs.isEmpty() ? null : activeTab();
        if (splitTab != null && splitTab.wv != null) splitTab.wv.onResume();
        if (tab != null && tab.wv != null) { webView = tab.wv; webView.onResume(); }
        if (onHome) startGlassLoop();
    }
    @Override protected void onPause() {
        super.onPause(); stopGlassLoop();
        if (soraLogo != null) soraLogo.setAnimationEnabled(false);
        if (player != null && videoReady && player.isPlaying()) { try { player.pause(); } catch (Exception ignored) {} }
        SoraAdBlocker.get(this).flushStats();
        try { savePinnedTabs(); } catch (Exception ignored) {}
        // Background play: media chal raha ho to foreground service; WebView sirf
        // tab pause karo jab background play band ho (onResume use hamesha resume karta hai).
        if (SoraWebView.backgroundPlay && webView != null && !onHome) {
            webView.evaluateJavascript(
                "(function(){var m=document.querySelector('video,audio');return m&&!m.paused?'1':'0';})()",
                v -> { if (v != null && v.contains("1")) startMediaService(); });
        } else if (!SoraWebView.backgroundPlay && webView != null) webView.onPause();
    }
    @Override protected void onDestroy() {
        try { checkpointSession(true); SoraV14.flushStats(this); v14Handler.removeCallbacksAndMessages(null); } catch(Exception ignored){}
        try { if (hyperLoad != null) hyperLoad.shutdown(); } catch (Exception ignored) {}
        try { closePeek(); } catch (Exception ignored) {}
        stopGlassLoop(); releasePlayer(); io.shutdownNow();
        hibernateHandler.removeCallbacks(hibernateTick); v11Handler.removeCallbacksAndMessages(null);
        for (Tab t : tabs) destroyTabWebView(t);
        if (splitTab != null) destroyTabWebView(splitTab);
        try { unregisterReceiver(mediaReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
    private void startMediaService() {
        Intent i = new Intent(this, SoraMediaService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }
    private final BroadcastReceiver mediaReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (webView == null) return;
            boolean play = SoraMediaService.ACTION_PLAY.equals(i.getAction());
            webView.evaluateJavascript(
                "(function(){document.querySelectorAll('video,audio').forEach(function(m){" +
                (play ? "m.play();" : "m.pause();") + "});})()", null);
        }
    };
    private void registerMediaReceiver() {
        IntentFilter f = new IntentFilter();
        f.addAction(SoraMediaService.ACTION_PLAY); f.addAction(SoraMediaService.ACTION_PAUSE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(mediaReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(mediaReceiver, f);
    }

    // ---------- Wallpaper ----------
    private void applyWallpaperState() {
        if (!onHome) {
            // Browsing: saari home background layers hidden — opaque WebView ke neeche
            // video/wallpaper/vignette draw karna pure overdraw tha.
            videoBg.setVisibility(View.GONE); wallpaper.setVisibility(View.GONE);
            dimOverlay.setVisibility(View.GONE); vignetteOverlay.setVisibility(View.GONE);
            if (player != null && videoReady && player.isPlaying()) { try { player.pause(); } catch (Exception ignored) {} }
            return;
        }
        dimOverlay.setVisibility(View.VISIBLE); vignetteOverlay.setVisibility(View.VISIBLE);
        String mode = bgMode();
        String uri = prefs.getString("wallpaper_uri", null);
        if (mode.equals("oled")) {
            videoBg.setVisibility(View.GONE); wallpaper.setVisibility(View.GONE); releasePlayer();
            dimOverlay.setVisibility(View.GONE); vignetteOverlay.setVisibility(View.GONE);
        } else if (mode.equals("video") || mode.equals("custom_video")) {
            videoBg.setVisibility(View.VISIBLE); wallpaper.setVisibility(View.GONE);
            if (videoBg.isAvailable() && player == null) startVideo(videoBg.getSurfaceTexture());
        } else {
            videoBg.setVisibility(View.GONE); wallpaper.setVisibility(View.VISIBLE); releasePlayer();
            String photoPath = prefs.getString("theme_photo_path", null);
            if (photoPath != null && new java.io.File(photoPath).exists()) {
                try { wallpaper.setImageURI(Uri.fromFile(new java.io.File(photoPath))); }
                catch (Exception e) { wallpaper.setImageResource(R.drawable.wallpaper_default); }
            } else if (uri != null) { try { wallpaper.setImageURI(Uri.parse(uri)); } catch (Exception e) { wallpaper.setImageResource(R.drawable.wallpaper_default); } }
            else wallpaper.setImageResource(R.drawable.wallpaper_default);
        }
        if (glassBackdrop != null) glassBackdrop.clearSnapshot();
        int blur = prefs.getInt("blur", 0), dim = prefs.getInt("dim", 0);
        dimOverlay.setAlpha(dim / 100f);
        if (Build.VERSION.SDK_INT >= 31) {
            RenderEffect fx = blur > 0 ? RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP) : null;
            wallpaper.setRenderEffect(fx); videoBg.setRenderEffect(fx);
        }
    }

    // ---------- Shortcuts ----------
    private List<Shortcut> defaultShortcuts() {
        List<Shortcut> l = new ArrayList<>();
        l.add(new Shortcut("YouTube", "https://youtube.com"));
        l.add(new Shortcut("Facebook", "https://facebook.com"));
        l.add(new Shortcut("Cricbuzz", "https://cricbuzz.com"));
        l.add(new Shortcut("Wikipedia", "https://wikipedia.org"));
        return l;
    }
    private List<Shortcut> customShortcuts() {
        List<Shortcut> l = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs.getString("shortcuts", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); l.add(new Shortcut(o.getString("t"), o.getString("u"))); }
        } catch (Exception ignored) {}
        return l;
    }
    private void saveCustom(List<Shortcut> l) {
        JSONArray a = new JSONArray();
        for (Shortcut s : l) { JSONObject o = new JSONObject(); try { o.put("t", s.title); o.put("u", s.url); } catch (Exception ignored) {} a.put(o); }
        prefs.edit().putString("shortcuts", a.toString()).apply();
    }
    private View shortcutCell(Shortcut s, boolean isAdd) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout tile = new FrameLayout(this);
        tile.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        tile.setBackgroundResource(R.drawable.bg_glass_tile);
        tile.setElevation(dp(4));
        tile.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(16)); }
        });
        ImageView icon = new ImageView(this);
        int pad = isAdd ? dp(13) : dp(8);
        icon.setPadding(pad, pad, pad, pad);
        icon.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        if (isAdd) icon.setImageResource(R.drawable.ic_add); else loadFavicon(icon, s.domain);
        tile.addView(icon); cell.addView(tile);
        TextView label = new TextView(this);
        label.setText(isAdd ? "Add" : s.title); label.setTextColor(0xF2FFFFFF); label.setTextSize(11);
        label.setShadowLayer(dp(2), 0, dp(1), 0x99000000);
        label.setGravity(Gravity.CENTER); label.setMaxLines(1); label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(6);
        label.setLayoutParams(lp); cell.addView(label);
        pressAnim(cell);
        if (isAdd) cell.setOnClickListener(v -> showAddShortcut());
        else {
            cell.setOnClickListener(v -> openUrl(s.url));
            cell.setOnLongClickListener(v -> { showShortcutOptions(s); return true; });
        }
        return cell;
    }
    private void buildShortcuts() {
        shortcutDock.removeAllViews();
        for (Shortcut s : defaultShortcuts()) shortcutDock.addView(shortcutCell(s, false));
        shortcutDock.addView(shortcutCell(null, true));
        List<Shortcut> custom = customShortcuts();
        customDock.removeAllViews();
        customDock.setVisibility(custom.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < Math.min(5, custom.size()); i++) customDock.addView(shortcutCell(custom.get(i), false));
        for (int i = custom.size(); i < 5; i++) {
            View spacer = new View(this);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1f));
            customDock.addView(spacer);
        }
    }
    private void showShortcutOptions(Shortcut s) {
        List<Shortcut> custom = customShortcuts();
        boolean isCustom = false; for (Shortcut c : custom) if (c.url.equals(s.url)) isCustom = true;
        if (!isCustom) { toast(s.title + " default shortcut hai"); return; }
        showSimple(s.title, s.url, new String[]{"Remove shortcut"}, which -> {
            custom.removeIf(c -> c.url.equals(s.url)); saveCustom(custom); buildShortcuts(); toast("Shortcut hata diya");
        });
    }
    private void showAddShortcut() {
        Dialog d = glassDialog(R.layout.dialog_add_shortcut);
        EditText t = d.findViewById(R.id.inputTitle), u = d.findViewById(R.id.inputUrl);
        d.findViewById(R.id.btnCancel).setOnClickListener(v -> d.dismiss());
        d.findViewById(R.id.btnAdd).setOnClickListener(v -> {
            String title = t.getText().toString().trim(), url = u.getText().toString().trim();
            if (title.isEmpty() || url.isEmpty()) { toast("Title aur URL dono dalo"); return; }
            if (!url.startsWith("http")) url = "https://" + url;
            List<Shortcut> custom = customShortcuts();
            if (custom.size() >= 5) { toast("Custom dock full hai (5) — ek hatao pehle"); return; }
            custom.add(new Shortcut(title, url)); saveCustom(custom); buildShortcuts(); d.dismiss();
            toast("Shortcut add ho gaya");
        });
        d.show();
    }

    // ---------- Favicon loader ----------
    private void loadFavicon(ImageView iv, String domain) {
        Bitmap cached = favCache.get(domain);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageResource(R.drawable.ic_search); iv.setAlpha(0.35f);
        io.execute(() -> {
            try {
                URL url = new URL("https://www.google.com/s2/favicons?sz=128&domain=" + URLEncoder.encode(domain, "UTF-8"));
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setConnectTimeout(6000); c.setReadTimeout(6000);
                try (InputStream in = c.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp != null) {
                        favCache.put(domain, bmp);
                        runOnUiThread(() -> { iv.setAlpha(1f); iv.setImageBitmap(bmp);
                            iv.setClipToOutline(true);
                            iv.setOutlineProvider(new ViewOutlineProvider() {
                                public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10)); }
                            }); });
                    }
                }
            } catch (Exception ignored) { runOnUiThread(() -> iv.setAlpha(0.6f)); }
        });
    }

    // ---------- WebView / tabs ----------
    // ---------- Step 2 engine: per-tab WebView, adblock, downloads, fullscreen ----------
    private SoraWebView createTabWebView(Tab tab) {
        SoraWebView wv = new SoraWebView(this);
        // Direct FrameLayout child, match_parent — kabhi ScrollView/NestedScrollView wrap nahi,
        // koi SwipeRefreshLayout nahi, isliye scroll-up kabhi fight/glitch nahi karta.
        wv.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        wv.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        wv.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        wv.setNestedScrollingEnabled(false);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT); ws.setLoadsImagesAutomatically(true);
        ws.setLoadWithOverviewMode(true); ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(true); ws.setDisplayZoomControls(false);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setSupportMultipleWindows(true); ws.setJavaScriptCanOpenWindowsAutomatically(false);
        if (Build.VERSION.SDK_INT >= 26) ws.setSafeBrowsingEnabled(prefs.getBoolean("safe_browsing", true));
        applyForceDark(ws);
        applyFaviconSetting(ws);
        wv.selectionListener = (action, text) -> onTextSelection(action, text, tab);
        wv.scrollListener = (scrollY, dy) -> onWebScroll(tab, scrollY, dy);
        // Password vault bridge — sirf save-prompt trigger karta hai, password
        // kabhi page ko wapas nahi deta. Incognito/HTTP pe inject hi nahi hota.
        wv.addJavascriptInterface(new VaultBridge(tab), "SoraVaultBridge");
        wv.addJavascriptInterface(new TranslateBridge(tab), "SoraTranslateBridge");
        wv.addJavascriptInterface(new ZapBridge(tab), "SoraZap");
        wv.setOnLongClickListener(v -> onWebLongPress(tab));
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false);
        wv.setWebViewClient(new WebViewClient() {
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    String host = req.getUrl().getHost();
                    if (req.isForMainFrame()) {
                        // Trusted/Banking: HTTPS-only, downgrade kabhi nahi
                        if (url.startsWith("http://") && host != null && SoraV12.isTrusted(MainActivity.this, host)) {
                            v.loadUrl("https://" + url.substring(7)); return true;
                        }
                        // HTTPS-First: http ko https pe upgrade (fail ho to fallback)
                        if (url.startsWith("http://") && prefs.getBoolean("https_first", true)
                                && host != null && !host.equals("localhost")
                                && !httpsFallbackDone.contains(host)) {
                            String upgraded = "https://" + url.substring(7);
                            lastUpgradedUrl = upgraded; try{SoraV14.recordHttpsUpgrade(MainActivity.this);}catch(Exception ignored){}
                            v.loadUrl(upgraded);
                            return true;
                        }
                        applySiteSettings(v, host);
                        // Ad host pe auto-redirect block (user tap nahi hai to),
                        // per-site popup/redirect block OFF ho to allow
                        if (!req.hasGesture() && siteBool(host, "popup_block", true)
                                && SoraAdBlocker.get(MainActivity.this).shouldBlock(host, domainOf(currentUrl))) {
                            recordBlock(tab, host); return true;
                        }
                    }
                    return false;
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) {}
                return true;
            }
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                String reqUrl = req.getUrl() != null ? req.getUrl().toString() : null;
                sniffVideo(tab, reqUrl);
                // Main-frame page kabhi block nahi — sirf subresource ad/tracker requests.
                if (!req.isForMainFrame()) {
                    // O(1) HashSet lookup, cached pageHost — per-request parse/IO/regex kuch nahi
                    String host = req.getUrl().getHost();
                    boolean blocked = SoraAdBlocker.get(MainActivity.this).shouldBlock(host, tab.pageHost);
                    if (devToolsOn) devLogNetwork(tab, reqUrl, host, blocked);
                    if (blocked) {
                        recordBlock(tab, host);
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream("".getBytes()));
                    }
                    // Data Saver: web fonts band (system font chalega, data bachega)
                    if (prefs.getBoolean("data_saver", false) && reqUrl != null && isFontUrl(reqUrl, host))
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream("".getBytes()));
                } else if (devToolsOn) devLogNetwork(tab, reqUrl, req.getUrl().getHost(), false);
                return null; // non-blocked: page normal load ho
            }
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap favicon) {
                if (tab == tabs.get(currentTab)) {
                    currentUrl = url;
                    if (!onHome && !addressInput.hasFocus()) addressInput.setText(formatDisplayUrl(url));
                }
                tab.url = url; tab.blockedPage = 0; tab.sniffed.clear(); updateSniffPill();
                if (tab == activeTab()) { hideFillPill(); hideAutofillPill(); }
                try { tab.pageHost = Uri.parse(url).getHost(); } catch (Exception ignored) { tab.pageHost = null; }
                if (tab == tabs.get(currentTab) && !onHome) {
                    lastProgressShown = 0; progress.setProgress(0); progress.setVisibility(View.VISIBLE);
                }
            }
            public void onPageFinished(WebView v, String url) {
                tab.url = url;
                tab.title = v.getTitle() != null ? v.getTitle() : domainOf(url);
                if (!tab.incognito) addHistory(tab.title, url);
                if (tab == tabs.get(currentTab)) {
                    currentUrl = url;
                    if (!onHome && !addressInput.hasFocus()) addressInput.setText(formatDisplayUrl(url));
                    progress.setVisibility(View.GONE);
                }
                if (forceDark && Build.VERSION.SDK_INT < 29) injectDarkCss(v);
                readerOn = false;
                applyBoosters(v, url);
                applyZapped(v, url);
                detectFeed(v, tab);
                if (prefs.getBoolean("anti_fp", false)) injectAntiFingerprint(v);
                injectVaultListener(v, tab, url);
                if (tab == activeTab() && !onHome) { maybeShowFillPill(tab, url); maybeShowAutofillPill(tab, url); }
                detectPwa(tab, v, url);
                tab.lastActiveWall = System.currentTimeMillis();
                if (tab.pinned) savePinnedTabs();
                if (prefs.getBoolean("data_saver", false)) applyDataSaverJs(v);
                if (bilingualOn && tab == activeTab()) startBilingual(tab, false);
                // Cosmetic: khaali ad slots chhupa do
                v.evaluateJavascript("(function(){var s=document.createElement('style');" +
                    "s.textContent='[class*=\"ad-banner\"],[id*=\"google_ads\"],.adsbygoogle,.taboola,.outbrain," +
                    "[class*=\"advert\"],[id*=\"taboola\"],[id*=\"outbrain\"]{display:none!important}';" +
                    "document.head.appendChild(s);})()", null);
            }
            public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail detail) {
                // Renderer crash = app crash nahi. Dead WebView destroy, fresh bana ke reload.
                try {
                    String url = tab.url;
                    destroyTabWebView(tab);
                    createTabWebView(tab);
                    if (tab == tabs.get(currentTab)) {
                        attachActiveWebView(tab); webView.onResume();
                        if (!onHome && url != null && url.startsWith("http")) webView.loadUrl(url);
                    }
                    toast("Tab recovered automatically");
                } catch (Exception ignored) {}
                return true;
            }
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (!req.isForMainFrame()) return;
                String url = req.getUrl() != null ? req.getUrl().toString() : "";
                // HTTPS-First fallback: upgraded https fail ho to http try karo (ek baar)
                if (url.startsWith("https://") && url.equals(lastUpgradedUrl)) {
                    String host = req.getUrl().getHost();
                    if (host != null && httpsFallbackDone.add(host)) {
                        lastUpgradedUrl = null;
                        v.loadUrl("http://" + url.substring(8));
                        return;
                    }
                }
                if (tab == tabs.get(currentTab)) {
                    progress.setVisibility(View.GONE);
                    toast("Page load nahi hua — net check karo");
                }
            }
        });
        wv.setWebChromeClient(new WebChromeClient() {
            public void onProgressChanged(WebView v, int p) {
                if (tab != tabs.get(currentTab)) return;
                // Throttle: har callback pe invalidate nahi — 5% step ya 120ms, 100% hamesha
                long now = SystemClock.uptimeMillis();
                if (p < 100 && Math.abs(p - lastProgressShown) < 5 && now - lastProgressUiMs < 120) return;
                lastProgressShown = p; lastProgressUiMs = now;
                int vis = p < 100 ? View.VISIBLE : View.GONE;
                if (progress.getVisibility() != vis) progress.setVisibility(vis);
                progress.setProgress(p);
            }
            public void onReceivedTitle(WebView v, String title) { if (title != null) tab.title = title; }
            public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                if (devToolsOn && cm != null) devLogConsole(cm);
                return true;
            }
            public boolean onCreateWindow(WebView v, boolean isDialog, boolean isUserGesture,
                                          android.os.Message resultMsg) {
                String host = null;
                try { host = Uri.parse(tab.url).getHost(); } catch (Exception ignored) {}
                if (siteBool(host, "popup_block", true) && !isUserGesture) {
                    recordBlock(tab); return false; // ad popup block
                }
                Tab nt = new Tab(incognitoMode); tabs.add(nt);
                SoraWebView nwv = createTabWebView(nt); nt.wv = nwv;
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(nwv); resultMsg.sendToTarget();
                switchToTab(tabs.size() - 1);
                return true;
            }
            public void onShowCustomView(View view, CustomViewCallback cb) {
                fullscreenView = view; fullscreenCb = cb;
                FrameLayout decor = (FrameLayout) getWindow().getDecorView();
                decor.addView(view, new FrameLayout.LayoutParams(-1, -1));
                attachVideoGestures(decor);
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
            public void onHideCustomView() {
                detachVideoGestures();
                if (fullscreenView != null) {
                    ((FrameLayout) getWindow().getDecorView()).removeView(fullscreenView);
                    fullscreenView = null;
                }
                if (fullscreenCb != null) { fullscreenCb.onCustomViewHidden(); fullscreenCb = null; }
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
            public void onPermissionRequest(android.webkit.PermissionRequest req) {
                handleSitePermission(req);
            }
            public void onPermissionRequestCanceled(android.webkit.PermissionRequest req) {
                if (pendingPermReq == req) pendingPermReq = null;
            }
            public void onGeolocationPermissionsShowPrompt(String origin,
                    android.webkit.GeolocationPermissions.Callback cb) {
                handleGeoPermission(origin, cb);
            }
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try { startActivityForResult(params.createIntent(), REQ_FILE); return true; }
                catch (Exception e) { fileCallback = null; return false; }
            }
        });
        wv.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                startDownload(url, userAgent, contentDisposition, mimeType));
        tab.wv = wv; tab.lastActive = SystemClock.uptimeMillis();
        // Attach yahan nahi — attachActiveWebView() container ko deterministic rakhta hai
        // (sirf active tab ka WebView + progress bar), warna purane tabs ke WebViews
        // container me pade reh ke naye page ko dhak sakte the.
        return wv;
    }
    /** Active tab ka WebView container me pakka attach karo; progress bar uske upar,
     *  aur floating search bar / bottom nav container ke upar (z-order fix). */
    private void attachActiveWebView(Tab tab) {
        if (tab.wv == null) createTabWebView(tab);
        FrameLayout container = (FrameLayout) webContainer;
        if (progress.getParent() instanceof ViewGroup)
            ((ViewGroup) progress.getParent()).removeView(progress);
        if (splitOn && splitTab != null) {
            buildSplitLayout(container);
            container.addView(progress, new FrameLayout.LayoutParams(-1, dp(3)));
            progress.bringToFront();
            Tab act = activeTab();
            if (act.wv != null) webView = act.wv;
        } else {
            if (tab.wv.getParent() instanceof ViewGroup)
                ((ViewGroup) tab.wv.getParent()).removeView(tab.wv);
            container.removeAllViews();
            tab.wv.setVisibility(View.VISIBLE);
            tab.wv.setOnTouchListener(null);
            container.addView(tab.wv, new FrameLayout.LayoutParams(-1, -1));
            container.addView(progress, new FrameLayout.LayoutParams(-1, dp(3)));
            progress.bringToFront();
            webView = tab.wv;
        }
        // Web container home/video ke upar, lekin search/nav aur tab overlay uske upar.
        webContainer.bringToFront();
        bottomZone.bringToFront();
        tabOverlay.bringToFront();
    }
    private void recordBlock(Tab tab) { recordBlock(tab, tab != null ? tab.pageHost : null); }
    private void recordBlock(Tab tab, String blockedHost) {
        try { SoraV14.recordBlocked(this, blockedHost); } catch(Exception ignored){}
        // Resource thread se aata hai: sirf in-memory counter. Pill Home pe hi dikhta
        // hai, isliye browsing me UI post bilkul nahi; Home pe bhi 500ms coalesce.
        SoraAdBlocker.get(this).recordBlocked();
        tab.blockedPage++;
        if (!onHome || pillUpdateQueued) return;
        pillUpdateQueued = true;
        glassHandler.postDelayed(() -> { pillUpdateQueued = false; if (onHome) updatePrivacyPill(); }, 500);
    }
    private void updatePrivacyPill() {
        TextView tv = privacyText;
        if (tv == null) return;
        SoraAdBlocker ab = SoraAdBlocker.get(this);
        if (!ab.isEnabled()) { tv.setText("Ad Blocker Paused"); return; }
        double mb = ab.savedBytes() / (1024.0 * 1024.0);
        tv.setText("Ad Blocker Active • " + ab.blockedCount() + " Blocked • "
                + String.format(Locale.US, "%.1f", mb) + " MB Saved");
    }
    private void destroyTabWebView(Tab tab) {
        if (tab.wv != null) {
            SoraWebView wv = tab.wv; tab.wv = null;
            try {
                wv.onPause(); wv.stopLoading();
                if (wv.getParent() instanceof ViewGroup) ((ViewGroup) wv.getParent()).removeView(wv);
                wv.removeAllViews(); wv.destroy();
            } catch (Exception ignored) {}
        }
    }
    private void switchToTab(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        activePane = 0;
        Tab old = tabs.get(currentTab);
        old.lastActive = SystemClock.uptimeMillis(); old.lastActiveWall = System.currentTimeMillis();
        currentTab = idx;
        Tab tab = tabs.get(idx);
        tab.lastActive = SystemClock.uptimeMillis(); tab.lastActiveWall = System.currentTimeMillis();
        incognitoMode = tab.incognito; applyIncognitoUi();
        boolean restored = tab.wv == null;
        if (restored) createTabWebView(tab);
        attachActiveWebView(tab);
        webView.onResume();
        if (restored) {
            if (tab.state != null) webView.restoreState(tab.state);
            else if (!tab.url.isEmpty() && !tab.url.startsWith("sora://")) webView.loadUrl(tab.url);
        }
        hibernateExcess();
    }
    private final Runnable hibernateTick = new Runnable() {
        public void run() { hibernateExcess(); hibernateHandler.postDelayed(this, 60000); }
    };
    /** Background tabs hibernate: 10 min inactive ya 6 se zyada live WebViews. */
    private void hibernateExcess() {
        long now = SystemClock.uptimeMillis();
        // Pehle 10-min stale background tabs (active tab kabhi nahi).
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (i == currentTab || t.wv == null) continue;
            if (now - t.lastActive > 10 * 60 * 1000L) hibernateTab(t);
        }
        // Phir 6 se zyada live ho to sabse purana inactive tab pehle.
        while (true) {
            int live = 0; Tab oldest = null;
            for (int i = 0; i < tabs.size(); i++) {
                Tab t = tabs.get(i);
                if (t.wv == null) continue;
                live++;
                if (i != currentTab && (oldest == null || t.lastActive < oldest.lastActive)) oldest = t;
            }
            if (live <= 6 || oldest == null) break;
            hibernateTab(oldest);
        }
    }
    private void hibernateTab(Tab t) {
        try { Bundle b = SoraV11.safeSaveState(t.wv); if (b != null) t.state = b; } catch (Exception ignored) {}
        destroyTabWebView(t);
    }
    // ---------- Downloads (v5 pro engine) ----------
    private void startDownload(String url, String ua, String disposition, String mime) {
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            String cookies = null;
            try { cookies = CookieManager.getInstance().getCookie(url); } catch (Exception ignored) {}
            SoraDownloadEngine.get(this).start(url, name, mime, currentUrl, cookies, ua);
            toast("Download shuru: " + name);
        } catch (Exception e) { toast("Download nahi ho paya"); }
    }
    private void showDownloads() { openDownloads(); }
    private void showShieldPopupOld() {
        SoraAdBlocker ab = SoraAdBlocker.get(this);
        Tab tab = tabs.get(currentTab);
        String host = null;
        try { host = Uri.parse(currentUrl).getHost(); } catch (Exception ignored) {}
        final String pageHost = host;
        boolean white = pageHost != null && ab.isWhitelisted(pageHost);
        double mb = ab.savedBytes() / (1024.0 * 1024.0);
        String body = (ab.isEnabled() ? "Ad Blocker Active" : "Ad Blocker Paused")
                + "\nIs page pe blocked: " + tab.blockedPage
                + "\nTotal blocked: " + ab.blockedCount()
                + "\nData saved: " + String.format(Locale.US, "%.1f", mb) + " MB"
                + "\nBlocklist: " + ab.listSize() + " ad/tracker domains"
                + (pageHost != null ? "\nSite: " + pageHost + (white ? " (whitelisted)" : "") : "");
        String[] choices = pageHost != null && !onHome
                ? new String[]{white ? "Is site pe blocker Resume karo" : "Is site pe blocker Pause karo",
                               ab.isEnabled() ? "Blocker sab jagah Band karo" : "Blocker sab jagah On karo"}
                : new String[]{ab.isEnabled() ? "Blocker Band karo" : "Blocker On karo"};
        showSimple("Ad Blocker", body, choices, which -> {
            if (choices.length == 2 && which == 0) {
                ab.setWhitelisted(pageHost, !white);
                toast(!white ? "Is site pe blocker pause" : "Is site pe blocker resume");
                if (!onHome) webView.reload();
            } else {
                ab.setEnabled(!ab.isEnabled());
                toast(ab.isEnabled() ? "Ad blocker On" : "Ad blocker Band");
                if (!onHome) webView.reload();
            }
            updatePrivacyPill();
        });
    }
    private void addHistory(String title, String url) {
        try { JSONArray a = new JSONArray(prefs.getString("history", "[]"));
            JSONArray out = new JSONArray(); JSONObject o = new JSONObject();
            o.put("t", title); o.put("u", url); out.put(o);
            for (int i = 0; i < Math.min(a.length(), 49); i++) out.put(a.getJSONObject(i));
            prefs.edit().putString("history", out.toString()).apply();
        } catch (Exception ignored) {}
    }
    private void openUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String normalized = raw.trim().startsWith("file://") ? raw.trim() : normalize(raw);
        // HTTPS-First (file:// aur localhost chhod ke)
        if (normalized.startsWith("http://") && prefs.getBoolean("https_first", true)) {
            String host = null;
            try { host = Uri.parse(normalized).getHost(); } catch (Exception ignored) {}
            if (host != null && !host.equals("localhost") && !httpsFallbackDone.contains(host)) {
                normalized = "https://" + normalized.substring(7);
                lastUpgradedUrl = normalized; try{SoraV14.recordHttpsUpgrade(MainActivity.this);}catch(Exception ignored){}
            }
        }
        final String url = normalized;
        final Tab t = activeTab();
        t.url = url; t.incognito = incognitoMode; t.lastActive = SystemClock.uptimeMillis();
        try { t.pageHost = Uri.parse(url).getHost(); } catch (Exception ignored) { t.pageHost = null; }
        currentUrl = url;
        // Hamesha UI thread pe, active WebView pakka attach + visible, phir load.
        runOnUiThread(() -> {
            if (t.wv == null) createTabWebView(t);
            attachActiveWebView(tabs.get(currentTab));
            if (t.wv != null) t.wv.onResume();
            webView = t.wv;
            showWeb();
            progress.setProgress(0); progress.setVisibility(View.VISIBLE);
            if (t.wv != null) t.wv.loadUrl(url);
            addressInput.setText(formatDisplayUrl(url));
        });
    }
    private String normalize(String raw) {
        String q = raw.trim();
        if (q.startsWith("http://") || q.startsWith("https://")) return stripTrackers(q);
        if (q.contains(".") && !q.contains(" ")) return stripTrackers("https://" + q);
        try { return "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8"); }
        catch (Exception e) { return "https://www.google.com/search?q=" + q; }
    }
    /** Search icon, IME Search/Go/Done aur Enter — teeno isi ek method pe. */
    private void performSearch() {
        hideSuggestions(); showBars(true);
        String q = addressInput.getText().toString().trim();
        hideKeyboard();
        addressInput.clearFocus();
        if (q.isEmpty()) return;
        if (q.startsWith("/")) { showCommandPalette(q.substring(1).trim()); return; }
        try {
            String[] bang = SoraV12.resolveBang(this, q);
            if (bang != null) {
                if ("AI".equals(bang[0])) { pendingAiText = bang[1]; showAiSheet(); }
                else openUrl(bang[0]);
                return;
            }
        } catch (Exception ignored) {}
        // Sora Engine default: text query native results page pe, URL/domain seedha site pe.
        if (!isLikelyUrl(q) && prefs.getBoolean("sora_engine", true)) openSoraSearch(q);
        else openUrl(q);
    }
    static boolean isLikelyUrl(String q) {
        if (q.startsWith("http://") || q.startsWith("https://")) return true;
        if (q.contains(" ") || q.contains("\n")) return false;
        if (q.startsWith("localhost")) return true;
        int dot = q.lastIndexOf('.');
        if (dot <= 0 || dot == q.length() - 1) return false;
        String tld = q.substring(dot + 1).split("/")[0];
        return tld.length() >= 2 && tld.matches("[A-Za-z]{2,}");
    }
    private void showWeb() {
        onHome = false; updateSniffPill(); showBars(true);
        if (soraLogo != null) soraLogo.setAnimationEnabled(false);
        if (searchOverlay != null) searchOverlay.setVisibility(View.GONE);
        applyBrowsingPerformanceMode(true);
        if (glassBackdrop != null) glassBackdrop.clearSnapshot();
        // Purane fade animators cancel karo — unke end-action baad me chal ke
        // web container ko GONE kar sakte the (page load hoke bhi dikhta nahi tha).
        homeContent.animate().cancel(); homeContent.animate().withEndAction(null);
        webContainer.animate().cancel(); webContainer.animate().withEndAction(null);
        homeContent.setVisibility(View.GONE); homeContent.setAlpha(1f);
        webContainer.setVisibility(View.VISIBLE); webContainer.setAlpha(1f);
        webContainer.bringToFront();
        bottomZone.bringToFront();   // floating search bar + nav web ke upar rahen
        tabOverlay.bringToFront();
        pillsRow.setVisibility(View.GONE);
    }
    private void showHome() {
        onHome = true; updateSniffPill(); showBars(true);
        if (scrollTopPill != null) scrollTopPill.setVisibility(View.GONE);
        if (searchOverlay != null) searchOverlay.setVisibility(View.GONE);
        if (soraLogo != null) soraLogo.setAnimationEnabled(true);
        webContainer.animate().cancel(); webContainer.animate().withEndAction(null);
        homeContent.animate().cancel(); homeContent.animate().withEndAction(null);
        webContainer.setVisibility(View.GONE); webContainer.setAlpha(1f);
        homeContent.setVisibility(View.VISIBLE); homeContent.setAlpha(1f);
        // Pills hamesha full visible Home pe — alpha/visibility kabhi ghost na rahe
        pillsRow.animate().cancel();
        pillsRow.setAlpha(1f);
        pillsRow.setVisibility(View.VISIBLE);
        for (int id : new int[]{R.id.btnAi, R.id.btnIncognito}) {
            View pill = findViewById(id);
            pill.setAlpha(1f); pill.setVisibility(View.VISIBLE);
            if (pill instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) pill;
                for (int i = 0; i < g.getChildCount(); i++) {
                    g.getChildAt(i).setAlpha(1f);
                    g.getChildAt(i).setVisibility(View.VISIBLE);
                }
            }
        }
        addressInput.setText("");
        applyBrowsingPerformanceMode(false);
        updatePrivacyPill();
        glassHandler.post(this::captureGlassBackdrop);
    }
    /** Browsing perf mode: live BlurView + eye video + snapshot loop sab band,
     *  search/nav static smoked glass pe. Home pe sab smooth glass wapas.
     *  Yahi scrolling lag ka sabse bada fix hai. */
    private void applyBrowsingPerformanceMode(boolean browsing) {
        perfBrowsing = browsing;
        if (browsing) {
            stopGlassLoop();
            if (glassBackdrop != null) { glassBackdrop.clearSnapshot(); glassBackdrop.setVisibility(View.GONE); }
            searchBar.setBackgroundResource(incognitoMode
                    ? R.drawable.bg_glass_static_web_incognito : R.drawable.bg_glass_static_web);
            bottomNav.setBackgroundResource(R.drawable.bg_glass_static_web);
            // Video pause + TextureView GONE: GPU 100% WebView scrolling ko
            if (player != null && videoReady && player.isPlaying()) { try { player.pause(); } catch (Exception ignored) {} }
            videoBg.setVisibility(View.GONE);
            wallpaper.setVisibility(View.GONE);
            dimOverlay.setVisibility(View.GONE);
            vignetteOverlay.setVisibility(View.GONE);
        } else {
            if (glassBackdrop != null) glassBackdrop.setVisibility(View.VISIBLE);
            searchBar.setBackgroundResource(incognitoMode
                    ? R.drawable.bg_search_incognito : R.drawable.bg_search_bar);
            bottomNav.setBackgroundResource(R.drawable.bg_bottom_nav);
            applyWallpaperState(); // video/wallpaper + dim/vignette wapas
            if (prefs.getBoolean("use_video", true) && player != null && videoReady && !player.isPlaying()) {
                try { player.start(); } catch (Exception ignored) {}
            }
            startGlassLoop();
        }
        updateBlurEnabled();
    }
    /** Live blur sirf Home pe aur tab overlay band ho tab. Browsing/overlay me
     *  BlurView pura disabled + GONE — ek bhi frame capture nahi hota. */
    private void updateBlurEnabled() {
        boolean enable = onHome && tabOverlay.getVisibility() != View.VISIBLE;
        for (BlurView blur : new BlurView[]{searchBlur, navBlur}) {
            if (blur == null) continue;
            blur.setBlurEnabled(enable);
            blur.setBlurAutoUpdate(enable);
            blur.setVisibility(enable ? View.VISIBLE : View.GONE);
        }
    }
    private void updateTabUi() {
        tabCount.setText(String.valueOf(tabs.size()));
        checkpointSession(false);
        TextView inc = findViewById(R.id.btnTabIncognito);
        inc.setText(incognitoMode ? "Incognito: On" : "Incognito: Off");
    }
    private void newTab(boolean incognito) {
        tabs.add(new Tab(incognito)); currentTab = tabs.size() - 1;
        switchToTab(currentTab); updateTabUi(); showHome();
        toast(incognito ? "Incognito tab khula" : "New tab khula");
    }
    private void buildTabGrid() {
        checkAutoArchive();
        tabGrid.removeAllViews();
        buildTabGroupBar();
        buildPinnedDock();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int cardW = (screenW - dp(40) - dp(14)) / 2;
        int shownIdx = 0;
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i; Tab t = tabs.get(i);
            if (tabGroupFilter != null && !tabGroupFilter.equals(t.groupId)) continue;
            final int pos = shownIdx++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_tab_card); card.setPadding(dp(16), dp(16), dp(16), dp(16));
            card.setElevation(dp(8));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cardW; lp.height = dp(156);
            lp.setMargins(pos % 2 == 0 ? 0 : dp(14), 0, 0, dp(14));
            card.setLayoutParams(lp);
            LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView fav = new ImageView(this);
            fav.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(24)));
            if (t.url.isEmpty()) fav.setImageResource(t.incognito ? R.drawable.ic_incognito : R.drawable.ic_home);
            else loadFavicon(fav, domainOf(t.url));
            top.addView(fav);
            ImageView pin = new ImageView(this);
            pin.setImageResource(R.drawable.ic_pin);
            pin.setColorFilter(t.pinned ? 0xFFF43F5E : 0x66FFFFFF);
            pin.setPadding(dp(5), dp(5), dp(5), dp(5));
            pin.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
            pin.setContentDescription(t.pinned ? "Unpin tab" : "Pin tab");
            pressAnim(pin);
            pin.setOnClickListener(v -> togglePinTab(idx));
            top.addView(pin);
            TextView close = new TextView(this); close.setText("X"); close.setTextColor(0xB3FFFFFF); close.setTextSize(15);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2, 0); clp.leftMargin = dp(8);
            // spacer
            View sp = new View(this); sp.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f)); top.addView(sp);
            close.setLayoutParams(clp); top.addView(close);
            card.addView(top);
            TextView title = new TextView(this);
            title.setText(t.incognito ? "Incognito" : t.title); title.setTextColor(0xFFFFFFFF);
            title.setTextSize(15); title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2); tlp.topMargin = dp(12);
            title.setLayoutParams(tlp); card.addView(title);
            TextView url = new TextView(this);
            url.setText(t.url.isEmpty() ? "Sora Home" : domainOf(t.url));
            url.setTextColor(0x99FFFFFF); url.setTextSize(11.5f); url.setMaxLines(1);
            card.addView(url);
            JSONObject grp = groupById(t.groupId);
            if (grp != null) {
                TextView tag = new TextView(this);
                tag.setText(grp.optString("name", "Group"));
                tag.setTextColor(0xFFFFFFFF); tag.setTextSize(10.5f);
                tag.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                tag.setBackground(roundBg(grp.optInt("color", 0xFF22D3EE), 20));
                tag.setPadding(dp(9), dp(3), dp(9), dp(3));
                LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-2, -2);
                tagLp.topMargin = dp(8); tag.setLayoutParams(tagLp);
                card.addView(tag);
            }
            if (idx == currentTab) card.setAlpha(1f); else card.setAlpha(0.82f);
            card.setOnClickListener(v -> {
                switchToTab(idx);
                tabOverlay.setVisibility(View.GONE);
                if (tabs.get(idx).url.isEmpty()) showHome();
                else if (tabs.get(idx).url.startsWith("sora://search")) {
                    String q = Uri.parse(tabs.get(idx).url).getQueryParameter("q");
                    openSoraSearch(q != null ? q : "");
                }
                else { currentUrl = tabs.get(idx).url; attachActiveWebView(tabs.get(idx)); webView.onResume(); showWeb(); addressInput.setText(formatDisplayUrl(tabs.get(idx).url)); }
            });
            close.setOnClickListener(v -> {
                if (tabs.get(idx).pinned) { tabs.get(idx).pinned = false; savePinnedTabs(); }
                boolean wasCurrent = idx == currentTab;
                destroyTabWebView(tabs.get(idx));
                tabs.remove(idx);
                if (wasCurrent) { addressInput.setText(""); currentUrl = ""; }
                if (tabs.isEmpty()) tabs.add(new Tab(false));
                if (currentTab >= tabs.size()) currentTab = tabs.size() - 1;
                switchToTab(currentTab);
                updateTabUi(); buildTabGrid();
            });
            pressAnim(card);
            card.setOnLongClickListener(v -> { assignTabGroup(idx); return true; });
            tabGrid.addView(card);
        }
    }

    // ---------- Actions ----------
    private void applyIncognitoUi() {
        // Incognito active = screenshot / recents preview band
        if (incognitoMode) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (perfBrowsing) {
            searchBar.setBackgroundResource(incognitoMode
                    ? R.drawable.bg_glass_static_web_incognito : R.drawable.bg_glass_static_web);
        } else {
            searchBar.setBackgroundResource(incognitoMode ? R.drawable.bg_search_incognito : R.drawable.bg_search_bar);
        }
        updateTabUi();
    }
    private void wireActions() {
        findViewById(R.id.btnWallpaper).setOnClickListener(v -> showThemeStudio());
        findViewById(R.id.btnProfile).setOnClickListener(v -> showProfileSwitcher());
        View sbBtn = findViewById(R.id.btnSidebar);
        if (sbBtn != null) sbBtn.setOnClickListener(v -> openSidebar());
        findViewById(R.id.btnShield).setOnClickListener(v -> showShieldPopup());
        findViewById(R.id.btnSearch).setOnClickListener(v -> performSearch());
        addressInput.setOnEditorActionListener((v, action, e) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_GO
                    || action == EditorInfo.IME_ACTION_DONE) { performSearch(); return true; }
            return false;
        });
        addressInput.setOnKeyListener((v, keyCode, e) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_ENTER
                    && e.getAction() == android.view.KeyEvent.ACTION_DOWN) { performSearch(); return true; }
            return false;
        });
        addressInput.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) addressInput.post(() -> addressInput.selectAll());
        });
        findViewById(R.id.btnMic).setOnClickListener(v -> startVoiceSearch());
        findViewById(R.id.btnLens).setOnClickListener(v -> showLens());
findViewById(R.id.btnAi).setOnClickListener(v -> showAiSheet());
        findViewById(R.id.btnIncognito).setOnClickListener(v -> {
            if (!incognitoMode) requireBio(() -> {
                incognitoMode = true; applyIncognitoUi();
                toast("Incognito On — history save nahi hogi");
            }); else { incognitoMode = false; applyIncognitoUi(); toast("Incognito Off"); }
        });
        findViewById(R.id.btnBack).setOnClickListener(v -> {
            Tab t = activeTab();
            if (!onHome && t.wv != null && t.wv.canGoBack()) t.wv.goBack();
            else if (!onHome && !splitOn) showHome();
        });
        findViewById(R.id.btnForward).setOnClickListener(v -> {
            Tab t = activeTab();
            if (t.wv != null && t.wv.canGoForward()) { t.wv.onResume(); showWeb(); t.wv.goForward(); }
        });
        findViewById(R.id.btnHome).setOnClickListener(v -> showHome());
        findViewById(R.id.btnTabs).setOnClickListener(v -> {
            buildTabGrid(); tabOverlay.setVisibility(View.VISIBLE);
            tabOverlay.setAlpha(0f); tabOverlay.animate().alpha(1f).setDuration(200).start();
            stopGlassLoop(); updateBlurEnabled(); // overlay ke neeche blur/snapshot kaam band
        });
        findViewById(R.id.btnCloseTabs).setOnClickListener(v -> {
            tabOverlay.setVisibility(View.GONE); updateBlurEnabled();
            if (onHome) startGlassLoop();
        });
        View archBtn = findViewById(R.id.btnArchived);
        if (archBtn != null) { pressAnim(archBtn); archBtn.setOnClickListener(v -> showArchivedTabs()); }
        findViewById(R.id.btnNewTab).setOnClickListener(v -> { tabOverlay.setVisibility(View.GONE); newTab(false); });
        findViewById(R.id.btnTabIncognito).setOnClickListener(v -> {
            if (!incognitoMode) requireBio(() -> { incognitoMode = true; applyIncognitoUi(); });
            else { incognitoMode = false; applyIncognitoUi(); }
        });
        findViewById(R.id.btnCloseAll).setOnClickListener(v -> {
            // Pinned tabs Close All se immune hain — sirf unpinned band hote hain
            java.util.List<Tab> keep = new ArrayList<>();
            for (Tab t : tabs) { if (t.pinned) keep.add(t); else destroyTabWebView(t); }
            if (splitTab != null) { destroyTabWebView(splitTab); splitTab = null; }
            splitOn = false; activePane = 0; splitSwapped = false;
            tabs.clear(); tabs.addAll(keep);
            if (tabs.isEmpty()) tabs.add(new Tab(false));
            currentTab = 0; incognitoMode = tabs.get(0).incognito;
            if (tabs.get(0).wv == null) createTabWebView(tabs.get(0));
            webView = tabs.get(0).wv; attachActiveWebView(tabs.get(0));
            applyIncognitoUi(); updateTabUi(); buildTabGrid();
            if (tabs.get(0).url.isEmpty()) showHome(); else showWeb();
            if (!keep.isEmpty()) toast(keep.size() + " pinned tab bache rahe");
        });
        findViewById(R.id.btnMenu).setOnClickListener(v -> showMenu());
        View fireBtn = findViewById(R.id.btnFireWipe);
        if (fireBtn != null) { pressAnim(fireBtn); fireBtn.setOnClickListener(v -> confirmFireWipe()); }
        int[] pressIds = {R.id.btnProfile, R.id.btnSidebar, R.id.btnWallpaper, R.id.btnAi, R.id.btnIncognito, R.id.btnBack, R.id.btnForward, R.id.btnHome, R.id.btnTabs, R.id.btnMenu, R.id.btnShield, R.id.btnMic, R.id.btnLens, R.id.btnSearch};
        for (int id : pressIds) pressAnim(findViewById(id));
    }

    private void showWallpaperSheet() {
        Dialog d = glassDialog(R.layout.sheet_wallpaper);
        SeekBar blur = d.findViewById(R.id.seekBlur), dim = d.findViewById(R.id.seekDim);
        blur.setProgress(prefs.getInt("blur", 0)); dim.setProgress(prefs.getInt("dim", 0));
        blur.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { prefs.edit().putInt("blur", p).apply(); applyWallpaperState(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
        });
        dim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { prefs.edit().putInt("dim", p).apply(); applyWallpaperState(); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
        });
        d.findViewById(R.id.btnPickWallpaper).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_GALLERY); d.dismiss();
        });
        d.findViewById(R.id.btnResetWallpaper).setOnClickListener(v -> {
            prefs.edit().putBoolean("use_video", true).remove("wallpaper_uri").apply();
            applyWallpaperState(); d.dismiss(); toast("Live background wapas aa gaya");
        });
        d.show();
    }

    private void showMenu() {
        Dialog d = glassDialog(R.layout.sheet_menu);
        View turbo = d.findViewById(R.id.btnTurbo);
        pressAnim(turbo);
        turbo.setOnClickListener(v -> { d.dismiss(); turboBoost(); });
        GridLayout grid = d.findViewById(R.id.menuGrid);
        java.util.List<String> labelList = new ArrayList<>(java.util.Arrays.asList("New Tab", "Incognito", "Bookmarks", "History", "Downloads", "Desktop Site", "Force Dark", "Wallpaper", "Settings", "Ask Sora AI", "Reader Mode", "Turbo Boost", "Translate Page", "Listen", "Find in Page", "Save as PDF", "Save Offline", "Offline Pages", "Sora Lens", "Boosters", "Reload Page", "Split Screen", "Password Vault", "Sora Notes", "Backup & Data", "Audio Booster", "User-Agent", "Install App", "Bilingual", "Screenshot", "Reading List", "Hyper-Load", "Data Saver", "Compare Tabs", "Wi-Fi Drop", "Theme Studio", "Sleep Timer", "Focus Guard", "Zap Element", "Commands", "Sora Pulse", "Page Watcher", "Follow Feed", "Watch Page", "Customize Dock", "Sora Studio", "Voice Mode", "Study Flashcards", "Addresses & Forms", "Workspaces", "Privacy Report", "Share QR Code", "Reader Studio", "Diagnostics"));
        if (prefs.getBoolean("devtools", false)) labelList.add("DevTools");
        String[] labels = labelList.toArray(new String[0]);
        int[] icons = {R.drawable.ic_add, R.drawable.ic_incognito, R.drawable.ic_bookmark, R.drawable.ic_history,
            R.drawable.ic_download, R.drawable.ic_desktop, R.drawable.ic_moon, R.drawable.ic_wallpaper, R.drawable.ic_settings,
            R.drawable.ic_sparkle, R.drawable.ic_text, R.drawable.ic_gauge, R.drawable.ic_globe, R.drawable.ic_mic,
            R.drawable.ic_find, R.drawable.ic_pdf, R.drawable.ic_offline, R.drawable.ic_offline, R.drawable.ic_lens,
            R.drawable.ic_booster, R.drawable.ic_refresh, R.drawable.ic_split, R.drawable.ic_key,
            R.drawable.ic_note, R.drawable.ic_backup, R.drawable.ic_audio, R.drawable.ic_desktop,
            R.drawable.ic_add, R.drawable.ic_translate, R.drawable.ic_shot, R.drawable.ic_book, R.drawable.ic_bolt,
            R.drawable.ic_datasaver, R.drawable.ic_compare, R.drawable.ic_wifi, R.drawable.ic_theme, R.drawable.ic_sleep, R.drawable.ic_focus, R.drawable.ic_zap, R.drawable.ic_command, R.drawable.ic_pulse, R.drawable.ic_watch, R.drawable.ic_rss, R.drawable.ic_watch, R.drawable.ic_dock, R.drawable.ic_studio, R.drawable.ic_voice, R.drawable.ic_study, R.drawable.ic_form, R.drawable.ic_workspace, R.drawable.ic_chart, R.drawable.ic_qr, R.drawable.ic_reader, R.drawable.ic_health, R.drawable.ic_devtools};
        int cardW = (getResources().getDisplayMetrics().widthPixels - dp(40) - dp(24)) / 3;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER);
            cell.setBackgroundResource(R.drawable.bg_menu_tile); cell.setPadding(dp(8), dp(14), dp(8), dp(12));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cardW; lp.height = dp(86); lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            cell.setLayoutParams(lp);
            ImageView iv = new ImageView(this);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(24)));
            iv.setImageResource(icons[i]); cell.addView(iv);
            TextView tv = new TextView(this); tv.setText(labels[i]); tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(11.5f); tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2); tlp.topMargin = dp(8);
            tv.setLayoutParams(tlp); cell.addView(tv);
            pressAnim(cell);
            cell.setOnClickListener(v -> { d.dismiss(); try { menuActionLabel(labels[idx]); } catch (Exception e) { toast("Ye feature abhi khul nahi paya"); } });
            grid.addView(cell);
        }
        d.show();
    }
    private void menuAction(int idx) {
        switch (idx) {
            case 0: newTab(false); break;
            case 1: requireBio(() -> newTab(true)); break;
            case 2: showBookmarks(); break;
            case 3: showHistory(); break;
            case 4: requireBio(this::showDownloads); break;
            case 5:
                desktopMode = !desktopMode;
                prefs.edit().putString("ua_mode", desktopMode ? "windows" : "mobile").apply();
                applyUaToAll();
                if (!onHome) webView.reload();
                toast(desktopMode ? "Desktop site On" : "Desktop site Off"); break;
            case 6: toggleForceDark(); break;
            case 7: showThemeStudio(); break;
            case 8: showSettings(); break;
            case 9: showAiSheet(); break;
            case 10: toggleReader(); break;
            case 11: turboBoost(); break;
            case 12: showTranslatePage(); break;
            case 13: listenCurrentPage(); break;
            case 14: showFindBar(); break;
            case 15: savePagePdf(); break;
            case 16: savePageOffline(); break;
            case 17: showOfflinePages(); break;
            case 18: showLens(); break;
            case 19: showBoosters(); break;
            case 20: if (!onHome && webView != null) { webView.reload(); toast("Page reload ho raha hai"); } break;
            case 21: toggleSplit(); break;
            case 22: openPasswordVault(); break;
            case 23: showNotes(); break;
            case 24: showBackup(); break;
            case 25: showAudioEq(); break;
            case 26: showUaSwitcher(); break;
            case 27: installCurrentPwa(); break;
            case 28: showBilingualSheet(); break;
            case 29: showScreenshotSheet(); break;
            case 30: showReadingList(); break;
            case 31: showHyperLoadSheet(); break;
            case 32: toggleDataSaver(); break;
            case 33: showCompareTabs(null); break;
            case 34: showWifiDrop(); break;
            case 35: showThemeStudio(); break;
            case 36: showSleepTimerSheet(); break;
            case 37: showFocusGuard(); break;
            case 38: showDevTools(); break;
        }
    }
    private void menuActionLabel(String label) {
        switch (label) {
            case "Zap Element": startZap(); break;
            case "Commands": showCommandPalette(""); break;
            case "Sora Pulse": showPulse(); break;
            case "Page Watcher": showPageWatcher(); break;
            case "Follow Feed": followDetectedFeed(); break;
            case "Watch Page": watchCurrentPage(); break;
            case "Customize Dock": showDockCustomizer(); break;
            case "Sora Studio": startActivity(new Intent(this, SoraStudioActivity.class)); break;
            case "Voice Mode": showVoiceModeFromPage(); break;
            case "Study Flashcards": showStudyFromPage(); break;
            case "Addresses & Forms": SoraV13.showFormSheet(this); break;
            case "Workspaces": showWorkspaces(); break;
            case "Privacy Report": SoraV14.showPrivacyReport(this); break;
            case "Share QR Code": { Tab t=activeTab(); SoraV14.showQrShare(this,t!=null?t.title:"Sora",t!=null?t.url:currentUrl); break; }
            case "Reader Studio": showReaderStudio(); break;
            case "Diagnostics": showDiagnostics(); break;
            case "DevTools": showDevTools(); break;
            case "Wi-Fi Drop": showWifiDrop(); break;
            case "Theme Studio": showThemeStudio(); break;
            case "Sleep Timer": showSleepTimerSheet(); break;
            case "Focus Guard": showFocusGuard(); break;
            default: {
                String[] order = {"New Tab","Incognito","Bookmarks","History","Downloads","Desktop Site","Force Dark","Wallpaper","Settings","Ask Sora AI","Reader Mode","Turbo Boost","Translate Page","Listen","Find in Page","Save as PDF","Save Offline","Offline Pages","Sora Lens","Boosters","Reload Page","Split Screen","Password Vault","Sora Notes","Backup & Data","Audio Booster","User-Agent","Install App","Bilingual","Screenshot","Reading List","Hyper-Load","Data Saver","Compare Tabs"};
                for (int i = 0; i < order.length; i++) if (order[i].equals(label)) { menuAction(i); return; }
            }
        }
    }
    private List<String[]> readList(String key) {
        List<String[]> out = new ArrayList<>();
        try { JSONArray a = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); out.add(new String[]{o.getString("t"), o.getString("u")}); }
        } catch (Exception ignored) {}
        return out;
    }
// ---------- v15: History / Bookmarks premium delete sheets ----------
    private void writeList(String key, List<String[]> list) {
        try {
            JSONArray a = new JSONArray();
            for (String[] e : list) { JSONObject o = new JSONObject(); o.put("t", e[0]); o.put("u", e[1]); a.put(o); }
            prefs.edit().putString(key, a.toString()).apply();
        } catch (Exception ignored) {}
    }
    private void confirmSheet(String title, String body, String action, Runnable run) {
        showSimple(title, body, new String[]{action, "Cancel karo"}, which -> { if (which == 0 && run != null) run.run(); });
    }
    private void showHistory() { showListSheet("history"); }
    private void showBookmarks() { showListSheet("bookmarks"); }
    /** Premium glass sheet: favicon + title + domain rows, delete icon,
     *  long-press delete, swipe-left delete, Clear All (confirm), profile-local. */
    private void showListSheet(String key) {
        try {
            final boolean isHist = key.equals("history");
            final List<String[]> items = readList(key);
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_ai_sheet);
            root.setPadding(dp(18), dp(10), dp(18), dp(16));
            View handle = new View(this);
            handle.setBackground(roundBg(0x66FFFFFF, 999));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(5));
            hlp.gravity = Gravity.CENTER_HORIZONTAL; hlp.bottomMargin = dp(12);
            handle.setLayoutParams(hlp); root.addView(handle);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView hi = new ImageView(this);
            hi.setImageResource(isHist ? R.drawable.ic_history : R.drawable.ic_bookmark);
            hi.setBackgroundResource(R.drawable.bg_glass_circle);
            hi.setPadding(dp(9), dp(9), dp(9), dp(9));
            head.addView(hi, new LinearLayout.LayoutParams(dp(40), dp(40)));
            LinearLayout hm = new LinearLayout(this); hm.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams hmlp = new LinearLayout.LayoutParams(0, -2, 1);
            hmlp.leftMargin = dp(12); hm.setLayoutParams(hmlp);
            hm.addView(tv(isHist ? "History" : "Bookmarks", 19, 0xFFFFFFFF, true));
            String profTmp = "Profile";
            try { profTmp = SoraProfileManager.get(this).active().name; } catch (Exception ignored) {}
            final String prof = profTmp;
            hm.addView(tv(items.size() + (isHist ? " pages" : " saved") + "  •  " + prof, 11.5f, 0x99FFFFFF, false));
            head.addView(hm);
            if (!items.isEmpty()) {
                TextView clear = tv("Clear All", 12, 0xFFFCA5A5, true);
                clear.setGravity(Gravity.CENTER);
                clear.setBackgroundResource(R.drawable.bg_button_ghost);
                clear.setPadding(dp(12), dp(9), dp(12), dp(9));
                pressAnim(clear);
                clear.setOnClickListener(v -> confirmSheet(
                        isHist ? "Saari history delete karun?" : "Saare bookmarks delete karun?",
                        prof + " profile ke " + items.size() + " item hamesha ke liye hat jayenge.",
                        "Haan, sab delete karo", () -> {
                            prefs.edit().remove(key).apply();
                            try { d.dismiss(); } catch (Exception ignored) {}
                            toast(isHist ? "History clear ho gayi" : "Bookmarks clear ho gaye");
                        }));
                head.addView(clear);
            }
            root.addView(head);
            // Action chips row
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-1, -2);
            chlp.topMargin = dp(12); chips.setLayoutParams(chlp);
            if (!isHist && !onHome) {
                TextView add = tv("Current page bookmark karo", 12.5f, 0xFFFFFFFF, true);
                add.setGravity(Gravity.CENTER); add.setBackgroundResource(R.drawable.bg_glass_pill_button);
                add.setPadding(dp(14), dp(10), dp(14), dp(10)); pressAnim(add);
                add.setOnClickListener(v -> {
                    try {
                        String u = webView != null ? webView.getUrl() : currentUrl;
                        String t = webView != null && webView.getTitle() != null ? webView.getTitle() : u;
                        if (u == null || u.isEmpty()) { toast("Page abhi ready nahi"); return; }
                        List<String[]> b = readList("bookmarks");
                        for (String[] e : b) if (e[1].equals(u)) { toast("Ye page pehle se bookmark hai"); return; }
                        b.add(0, new String[]{t, u}); writeList("bookmarks", b);
                        toast("Bookmark save ho gaya"); d.dismiss(); showListSheet("bookmarks");
                    } catch (Exception ignored) { toast("Bookmark save nahi hua"); }
                });
                chips.addView(add);
            }
            if (isHist && prefs.getBoolean("smart_history", false) && !items.isEmpty()) {
                TextView sm = tv("Smart Search", 12.5f, 0xFFFFFFFF, true);
                sm.setGravity(Gravity.CENTER); sm.setBackgroundResource(R.drawable.bg_glass_pill_button);
                sm.setPadding(dp(14), dp(10), dp(14), dp(10)); pressAnim(sm);
                sm.setOnClickListener(v -> { d.dismiss(); smartHistorySearch(items); });
                chips.addView(sm);
            }
            if (chips.getChildCount() > 0) root.addView(chips);
            if (items.isEmpty()) {
                TextView empty = tv(isHist
                        ? "Abhi history khaali hai.\nKoi site kholo, yahan dikhegi."
                        : "Abhi koi bookmark nahi.\nPage kholo, phir yahan se bookmark karo.",
                        13.5f, 0xB3FFFFFF, false);
                empty.setGravity(Gravity.CENTER); empty.setLineSpacing(dp(4), 1f);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
                elp.topMargin = dp(28); elp.bottomMargin = dp(20); empty.setLayoutParams(elp);
                root.addView(empty);
            } else {
                TextView hint = tv("Tap = kholo  •  Swipe left / dustbin = delete  •  Long-press = delete",
                        11, 0x80FFFFFF, false);
                LinearLayout.LayoutParams hnlp = new LinearLayout.LayoutParams(-1, -2);
                hnlp.topMargin = dp(12); hnlp.leftMargin = dp(4); hint.setLayoutParams(hnlp);
                root.addView(hint);
                android.widget.ScrollView sc = new android.widget.ScrollView(this);
                sc.setVerticalScrollBarEnabled(false);
                LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
                sc.addView(list);
                LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, items.size() > 6 ? dp(430) : -2);
                sclp.topMargin = dp(8); sc.setLayoutParams(sclp);
                root.addView(sc);
                for (int i = 0; i < items.size(); i++) {
                    final int idx = i; final String[] e = items.get(i);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackgroundResource(R.drawable.bg_menu_tile);
                    row.setPadding(dp(12), dp(11), dp(8), dp(11));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                    rlp.topMargin = dp(8); row.setLayoutParams(rlp);
                    ImageView fav = new ImageView(this);
                    fav.setBackgroundResource(R.drawable.bg_glass_circle);
                    fav.setPadding(dp(8), dp(8), dp(8), dp(8));
                    fav.setImageResource(isHist ? R.drawable.ic_history : R.drawable.ic_bookmark);
                    row.addView(fav, new LinearLayout.LayoutParams(dp(40), dp(40)));
                    try { loadFavicon(fav, domainOf(e[1])); } catch (Exception ignored) {}
                    LinearLayout mid = new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
                    mlp.leftMargin = dp(12); mid.setLayoutParams(mlp);
                    TextView tt = tv(e[0] == null || e[0].trim().isEmpty() ? domainOf(e[1]) : e[0], 14, 0xFFFFFFFF, true);
                    tt.setMaxLines(1); tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    mid.addView(tt);
                    TextView du = tv(domainOf(e[1]), 11.5f, 0x99FFFFFF, false);
                    du.setMaxLines(1); du.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    mid.addView(du);
                    row.addView(mid);
                    ImageView del = new ImageView(this);
                    del.setImageResource(R.drawable.ic_delete);
                    del.setContentDescription("Delete");
                    del.setBackgroundResource(R.drawable.bg_glass_circle);
                    del.setPadding(dp(9), dp(9), dp(9), dp(9));
                    pressAnim(del);
                    Runnable doDelete = () -> {
                        List<String[]> cur = readList(key);
                        // URL+title match se delete — index shift safe
                        for (int j = 0; j < cur.size(); j++)
                            if (cur.get(j)[1].equals(e[1]) && cur.get(j)[0].equals(e[0])) { cur.remove(j); break; }
                        writeList(key, cur);
                        try { row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); } catch (Exception ignored) {}
                        row.animate().translationX(-dp(320)).alpha(0f).setDuration(220)
                                .withEndAction(() -> { try { list.removeView(row); } catch (Exception ignored) {}
                                    if (cur.isEmpty()) { try { d.dismiss(); } catch (Exception ignored) {} showListSheet(key); } })
                                .start();
                        toast(isHist ? "History se hata diya" : "Bookmark delete ho gaya");
                    };
                    del.setOnClickListener(v -> doDelete.run());
                    row.addView(del, new LinearLayout.LayoutParams(dp(40), dp(40)));
                    row.setOnClickListener(v -> { d.dismiss(); openUrl(e[1]); });
                    row.setOnLongClickListener(v -> {
                        confirmSheet("Delete karun?", tt.getText().toString(), "Haan, delete karo", doDelete);
                        return true;
                    });
                    // Swipe-left delete (vertical scroll safe: sirf horizontal dominant)
                    final float[] sx = {0}, sy = {0}; final boolean[] swiping = {false};
                    row.setOnTouchListener((v, ev) -> {
                        try {
                            if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                                sx[0] = ev.getRawX(); sy[0] = ev.getRawY(); swiping[0] = false;
                            } else if (ev.getAction() == android.view.MotionEvent.ACTION_MOVE) {
                                float dx = ev.getRawX() - sx[0], dy = ev.getRawY() - sy[0];
                                if (!swiping[0] && dx < -dp(18) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                                    swiping[0] = true;
                                    v.getParent().requestDisallowInterceptTouchEvent(true);
                                }
                                if (swiping[0]) { v.setTranslationX(Math.max(dx, -dp(180))); v.setAlpha(1f - Math.min(0.55f, -dx / dp(320))); return true; }
                            } else if (ev.getAction() == android.view.MotionEvent.ACTION_UP
                                    || ev.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                                if (swiping[0]) {
                                    float dx = ev.getRawX() - sx[0];
                                    if (dx < -dp(90)) doDelete.run();
                                    else v.animate().translationX(0).alpha(1f).setDuration(200).start();
                                    return true;
                                }
                            }
                        } catch (Exception ignored) {}
                        return false;
                    });
                    list.addView(row);
                }
            }
            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.55f);
            }
            if (!isFinishing() && !isDestroyed()) d.show();
        } catch (Exception e) { toast("List khul nahi payi"); }
    }
        // ---------- Step 3: AI, gestures, biometric, reader/dark, tracker, turbo ----------
    private TextView pillBtn(String text) {
        TextView tv = new TextView(this);
        tv.setText(text); tv.setTextColor(0xFFFFFFFF); tv.setTextSize(12.5f);
        tv.setGravity(Gravity.CENTER); tv.setBackgroundResource(R.drawable.bg_glass_pill_button);
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8); lp.topMargin = dp(8); tv.setLayoutParams(lp);
        pressAnim(tv); return tv;
    }

    /** AI sheet state — emblem/chat/thinking views ek jagah. */
    private static class AiState {
        Dialog dialog; View emblemWrap; View miniBadge; TextView result; TextView badge; String lastAnswer = "";
        LinearLayout sourceRow;
        android.widget.ScrollView scroll; SoraThinkingView thinking;
        boolean started; Handler typeHandler = new Handler(Looper.getMainLooper());
    }

    private void showAiSheet() {
        final AiState st = new AiState();
        Dialog d = new Dialog(this);
        st.dialog = d;
        Tab tab = tabs.get(currentTab);
        boolean hasPage = !onHome && tab.url != null && tab.url.startsWith("http");

        FrameLayout sheet = new FrameLayout(this);
        sheet.setBackgroundResource(R.drawable.bg_ai_sheet);
        // Ambient soft aurora aura header ke peeche — classy, garish nahi.
        AmbientAuroraView aura = new AmbientAuroraView(this);
        FrameLayout.LayoutParams auraLp = new FrameLayout.LayoutParams(-1, dp(300));
        auraLp.gravity = Gravity.TOP;
        sheet.addView(aura, auraLp);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(16));
        sheet.addView(root, new FrameLayout.LayoutParams(-1, -2));
        // Keyboard aaye to sheet bottom padding IME ke hisaab se — input hamesha upar.
        sheet.setOnApplyWindowInsetsListener((v, insets) -> {
            int ime = 0;
            if (android.os.Build.VERSION.SDK_INT >= 30)
                ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
            root.setPadding(dp(18), dp(14), dp(18), dp(16) + ime);
            return insets;
        });

        // Header: mini S badge (pehle chhupa) + gradient title + close
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        SoraAiEmblemView mini = new SoraAiEmblemView(this);
        mini.setVisibility(View.GONE);
        header.addView(mini, new LinearLayout.LayoutParams(dp(38), dp(38)));
        st.miniBadge = mini;
        TextView title = new TextView(this);
        title.setText("Sora AI"); title.setTextSize(19);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView voiceBtn = new ImageView(this);
        voiceBtn.setImageResource(R.drawable.ic_voice);
        voiceBtn.setBackgroundResource(R.drawable.bg_glass_circle);
        voiceBtn.setPadding(dp(9), dp(9), dp(9), dp(9));
        voiceBtn.setContentDescription("Voice Mode");
        voiceBtn.setOnClickListener(v -> { d.dismiss(); showVoiceModeFromPage(); });
        pressAnim(voiceBtn);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(dp(38), dp(38));
        vlp.rightMargin = dp(8); header.addView(voiceBtn, vlp);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setBackgroundResource(R.drawable.bg_glass_circle);
        close.setPadding(dp(9), dp(9), dp(9), dp(9));
        close.setOnClickListener(v -> d.dismiss());
        pressAnim(close);
        header.addView(close, new LinearLayout.LayoutParams(dp(38), dp(38)));
        root.addView(header);
        st.badge = new TextView(this);
        st.badge.setTextColor(0xFF9FE8FF); st.badge.setTextSize(11.5f);
        st.badge.setTypeface(null, android.graphics.Typeface.BOLD);
        st.badge.setPadding(dp(46), dp(2), 0, 0);
        st.badge.setVisibility(View.GONE);
        root.addView(st.badge);
        // Compare Tabs source pills (jawab ke baad source tab pe tap = wahi tab)
        android.widget.HorizontalScrollView srcScroll = new android.widget.HorizontalScrollView(this);
        srcScroll.setHorizontalScrollBarEnabled(false);
        st.sourceRow = new LinearLayout(this);
        st.sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        st.sourceRow.setPadding(dp(2), dp(6), dp(24), dp(2));
        srcScroll.addView(st.sourceRow);
        srcScroll.setVisibility(View.GONE);
        st.sourceRow.setTag(srcScroll);
        root.addView(srcScroll);
        // Gradient title shader (layout ke baad width milegi)
        title.post(() -> {
            if (title.getWidth() > 0) title.getPaint().setShader(new android.graphics.LinearGradient(
                0, 0, title.getWidth(), 0,
                new int[]{0xFFFFFFFF, 0xFFC9B8FF, 0xFF9FE8FF, 0xFFFFD1DA}, null,
                android.graphics.Shader.TileMode.CLAMP));
            title.invalidate();
        });

        // Hero emblem centerpiece
        LinearLayout emblemWrap = new LinearLayout(this);
        emblemWrap.setOrientation(LinearLayout.VERTICAL);
        emblemWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        SoraAiEmblemView emblem = new SoraAiEmblemView(this);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(168), dp(168));
        elp.topMargin = dp(6);
        emblemWrap.addView(emblem, elp);
        TextView sub = new TextView(this);
        sub.setText(hasPage ? "Ask anything or analyze this page  •  " + domainOf(tab.url)
                            : "Ask anything or analyze this page");
        sub.setTextColor(0xB3FFFFFF); sub.setTextSize(12);
        sub.setGravity(Gravity.CENTER); sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        emblemWrap.addView(sub);
        root.addView(emblemWrap);
        st.emblemWrap = emblemWrap;
        // Spring entrance 0.6 -> 1.05 -> 1.0
        emblem.setScaleX(0.6f); emblem.setScaleY(0.6f); emblem.setAlpha(0f);
        emblem.animate().scaleX(1.05f).scaleY(1.05f).alpha(1f).setDuration(520)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
            .withEndAction(() -> emblem.animate().scaleX(1f).scaleY(1f).setDuration(180).start())
            .start();

        // Chat result (pehle message ke baad dikhega)
        st.scroll = new android.widget.ScrollView(this);
        st.result = new TextView(this);
        st.result.setTextColor(0xF2FFFFFF); st.result.setTextSize(14.5f);
        st.result.setLineSpacing(dp(3), 1f); st.result.setTextIsSelectable(true);
        st.result.setPadding(dp(2), dp(10), dp(2), dp(6));
        st.scroll.addView(st.result);
        st.scroll.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(230)));
        st.scroll.setVisibility(View.GONE);
        root.addView(st.scroll);

        // Thinking shimmer bars
        st.thinking = new SoraThinkingView(this);
        st.thinking.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(52)));
        st.thinking.setVisibility(View.GONE);
        root.addView(st.thinking);

        // Quick chips — horizontal scroll, singleLine, vector icons (emoji nahi)
        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);
        chipScroll.setPadding(dp(2), dp(12), dp(24), dp(4));
        chipScroll.setHorizontalFadingEdgeEnabled(true);
        chipScroll.setFadingEdgeLength(dp(28));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"Summarize", "Explain Simply", "Translate (Hinglish)", "Key Points"};
        int[] icons = {R.drawable.ic_sparkle, R.drawable.ic_bulb, R.drawable.ic_globe, R.drawable.ic_keypoints};
        String[] prompts = {
            "Is page ko 5 bullet points me summarize karo, simple Hinglish me:\n\n",
            "Is page ko bilkul simple shabdon me samjhao, jaise dost ko samjha rahe ho:\n\n",
            "Is page ka matlab Hinglish/Hindi me batao, main points ke saath:\n\n",
            "Is page ke sabse important key points bullet list me do, Hinglish me:\n\n"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundResource(R.drawable.bg_ai_chip);
            chip.setPadding(dp(16), dp(10), dp(16), dp(10));
            ImageView ic = new ImageView(this);
            ic.setImageResource(icons[i]);
            chip.addView(ic, new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView tv = new TextView(this);
            tv.setText(labels[i]); tv.setTextColor(0xFFFFFFFF); tv.setTextSize(13.5f);
            tv.setTypeface(null, android.graphics.Typeface.BOLD);
            tv.setSingleLine(true); tv.setMaxLines(1);
            tv.setPadding(dp(8), 0, 0, 0);
            chip.addView(tv);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.rightMargin = dp(10);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(v -> askAiWithPage(prompts[idx], st));
            pressAnim(chip);
            // Stagger slide-up entrance
            chip.setAlpha(0f); chip.setTranslationY(dp(30));
            chip.animate().alpha(1f).translationY(0f).setStartDelay(120 + i * 60)
                .setDuration(380)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
            chips.addView(chip);
        }
        chipScroll.addView(chips);
        root.addView(chipScroll);
        if (normalWebTabs().size() >= 2) {
            TextView comparePill = pillBtn("Compare Tabs");
            comparePill.setOnClickListener(v -> showCompareTabs(st));
            root.addView(comparePill);
        }
        TextView listenPill = pillBtn("Listen (Read Aloud)");
        listenPill.setOnClickListener(v -> {
            String t = st.lastAnswer != null && !st.lastAnswer.isEmpty() ? st.lastAnswer
                    : st.result.getText() != null ? st.result.getText().toString() : "";
            if (t.trim().isEmpty()) { toast("Pehle AI se kuch puchho"); return; }
            voice().speak(t, (info, error) -> toast(error != null ? error : info));
        });
        root.addView(listenPill);
        TextView voicePill = pillBtn("Voice Mode (bol ke baat karo)");
        voicePill.setOnClickListener(v -> { d.dismiss(); showVoiceModeFromPage(); });
        root.addView(voicePill);
        TextView studyPillBtn = pillBtn("Study Flashcards + Quiz");
        studyPillBtn.setOnClickListener(v -> { d.dismiss(); showStudyFromPage(); });
        root.addView(studyPillBtn);

        // Flagship input bar
        FrameLayout inputFrame = new FrameLayout(this);
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundResource(R.drawable.bg_ai_input);
        inputRow.setPadding(dp(14), dp(6), dp(7), dp(6));
        ImageView spark = new ImageView(this);
        spark.setImageResource(R.drawable.ic_sparkle);
        inputRow.addView(spark, new LinearLayout.LayoutParams(dp(22), dp(22)));
        EditText input = new EditText(this);
        input.setHint("Ask Sora AI..."); input.setTextColor(0xFFFFFFFF);
        input.setHintTextColor(0x8CFFFFFF); input.setBackground(null);
        input.setTextSize(15f);
        input.setPadding(dp(10), dp(8), dp(8), dp(8));
        input.setSingleLine(false); input.setMaxLines(3);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        FrameLayout send = new FrameLayout(this);
        send.setBackgroundResource(R.drawable.bg_send_gradient);
        ImageView sendIc = new ImageView(this);
        sendIc.setImageResource(R.drawable.ic_send);
        sendIc.setPadding(dp(10), dp(10), dp(10), dp(10));
        send.addView(sendIc, new FrameLayout.LayoutParams(-1, -1));
        inputRow.addView(send, new LinearLayout.LayoutParams(dp(42), dp(42)));
        inputRow.setMinimumHeight(dp(52));
        inputFrame.addView(inputRow, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams iflp = new LinearLayout.LayoutParams(-1, -2);
        iflp.topMargin = dp(10);
        inputFrame.setLayoutParams(iflp);
        root.addView(inputFrame);
        input.setOnFocusChangeListener((v, f) ->
            inputRow.setBackgroundResource(f ? R.drawable.bg_ai_input_focus : R.drawable.bg_ai_input));

        Runnable doSend = () -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty()) return;
            input.setText("");
            send.animate().scaleX(0.82f).scaleY(0.82f).setDuration(90)
                .withEndAction(() -> send.animate().scaleX(1f).scaleY(1f).setDuration(200)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start()).start();
            if (hasPage) askAiWithPage(q + "\n\nPage content:\n", st);
            else runAi(q, st);
        };
        send.setOnClickListener(v -> doSend.run());
        input.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) { doSend.run(); return true; }
            return false;
        });

        d.setContentView(sheet);
        d.setOnDismissListener(x -> st.typeHandler.removeCallbacksAndMessages(null));
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            d.getWindow().setDimAmount(0.68f); // #A605070D jaisa gehra scrim — peeche bleed nahi
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
        if (pendingAiText != null) {
            String q = pendingAiText; pendingAiText = null;
            if (pendingCompareTabs != null) { showSourcePills(st, pendingCompareTabs); pendingCompareTabs = null; }
            else input.setText(q);
            runAi(q, st);
        }
    }

    /** Pehla message: bada emblem shrink hoke mini badge, chat reveal. */
    private void aiChatReveal(AiState st) {
        if (st.started) return;
        st.started = true;
        st.scroll.setVisibility(View.VISIBLE);
        st.scroll.setAlpha(0f);
        st.scroll.animate().alpha(1f).setDuration(300).start();
        st.emblemWrap.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(320)
            .withEndAction(() -> st.emblemWrap.setVisibility(View.GONE)).start();
        st.miniBadge.setVisibility(View.VISIBLE);
        st.miniBadge.setScaleX(0.4f); st.miniBadge.setScaleY(0.4f); st.miniBadge.setAlpha(0f);
        st.miniBadge.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
            .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
    }

    private void aiThinking(AiState st, boolean on) {
        st.thinking.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** Typewriter streaming reveal. */
    private void aiTypewriter(AiState st, String text) {
        st.typeHandler.removeCallbacksAndMessages(null);
        st.result.setText("");
        final int[] pos = {0};
        Runnable step = new Runnable() {
            @Override public void run() {
                if (st.dialog == null || !st.dialog.isShowing()) return;
                pos[0] = Math.min(text.length(), pos[0] + 4);
                st.result.setAlpha(0.55f + 0.45f * Math.min(1f, pos[0] / 120f));
                st.result.setText(text.substring(0, pos[0]));
                st.scroll.post(() -> st.scroll.fullScroll(View.FOCUS_DOWN));
                if (pos[0] < text.length()) st.typeHandler.postDelayed(this, 14);
            }
        };
        st.typeHandler.post(step);
    }

    private void askAiWithPage(String promptPrefix, AiState st) {
        Tab tab = tabs.get(currentTab);
        if (onHome || tab.wv == null || tab.url == null || tab.url.isEmpty()) {
            aiChatReveal(st);
            st.result.setText("Pehle koi page kholo, phir ye chalega. Ya neeche apna sawal likho.");
            return;
        }
        if (tab.incognito) {
            showSimple("Incognito page hai",
                "Ye incognito page ka text tumhari AI key wale server ko bheja jayega. Bhejun?",
                new String[]{"Haan, bhejo", "Nahi, rehne do"},
                which -> { if (which == 0) extractAndAsk(promptPrefix, st); });
            return;
        }
        extractAndAsk(promptPrefix, st);
    }

    private void extractAndAsk(String promptPrefix, AiState st) {
        aiChatReveal(st);
        aiThinking(st, true);
        st.result.setText("Page padh raha hun...");
        tabs.get(currentTab).wv.evaluateJavascript(
            "(function(){return (document.body?document.body.innerText:'').slice(0,6000);})()",
            value -> {
                String text = "";
                try { Object o = new org.json.JSONTokener(value).nextValue();
                      if (o instanceof String) text = (String) o; } catch (Exception ignored) {}
                if (text.trim().isEmpty()) { aiThinking(st, false); st.result.setText("Page se text nahi mila."); return; }
                runAi(promptPrefix + text, st);
            });
    }

    private void runAi(String prompt, AiState st) {
        aiChatReveal(st);
        SoraAi ai = new SoraAi(this);
        if (!ai.hasKey()) {
            aiThinking(st, false);
            st.result.setText("AI key nahi dali hai. Settings > API Hub me apni key dalo — phir AI chalega. Koi fake jawab nahi milega.");
            showSimple("AI key chahiye",
                "Settings > API Hub me Gemini/Groq/OpenRouter koi bhi key dalo. Key phone me encrypted rahegi.",
                new String[]{"API Hub kholo", "AI web search karo"},
                which -> {
                    if (which == 0) new SoraApiHub(this).show();
                    else { st.dialog.dismiss();
                           openUrl("AI search: " + prompt.substring(0, Math.min(120, prompt.length()))); }
                });
            return;
        }
        aiThinking(st, true);
        st.result.setText("");
        ai.askWithProvider(prompt, (text, provider, error) -> {
            aiThinking(st, false);
            if (error != null) st.result.setText(error);
            else {
                st.lastAnswer = text;
                if (provider != null) { st.badge.setText(provider); st.badge.setVisibility(View.VISIBLE); }
                aiTypewriter(st, text);
            }
        });
    }

    private void showAiKeyDialog() { new SoraApiHub(this).show(); }

    /** Search bar pe swipe: left/right tab badlo, upar tab switcher. Typing ke time nahi. */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        // Left edge (16dp) swipe = sidebar; WebView scroll/bottom swipe se conflict nahi
        try {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                edgeTracking = e.getX() <= dp(16)
                        && (sidebarScrim == null || sidebarScrim.getVisibility() != View.VISIBLE);
                edgeDownX = e.getX(); edgeDownY = e.getY();
            } else if (edgeTracking && e.getAction() == android.view.MotionEvent.ACTION_MOVE) {
                float edx = e.getX() - edgeDownX, edy = Math.abs(e.getY() - edgeDownY);
                if (edx > dp(56) && edx > edy * 1.6f) {
                    edgeTracking = false; openSidebar();
                    android.view.MotionEvent cancel = android.view.MotionEvent.obtain(e);
                    cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel); cancel.recycle();
                    return true;
                }
            } else if (e.getAction() == android.view.MotionEvent.ACTION_UP
                    || e.getAction() == android.view.MotionEvent.ACTION_CANCEL) edgeTracking = false;
        } catch (Exception ignored) {}
        if (searchBarWrap != null && !addressInput.hasFocus() && tabOverlay.getVisibility() != View.VISIBLE) {
            int[] loc = new int[2]; searchBarWrap.getLocationOnScreen(loc);
            float x = e.getRawX(), y = e.getRawY();
            boolean inside = x >= loc[0] && x <= loc[0] + searchBarWrap.getWidth()
                    && y >= loc[1] && y <= loc[1] + searchBarWrap.getHeight();
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN && inside) {
                gestureDownX = x; gestureDownY = y; gestureTracking = true;
            } else if (e.getAction() == android.view.MotionEvent.ACTION_UP && gestureTracking) {
                gestureTracking = false;
                float dx = x - gestureDownX, dy = y - gestureDownY;
                if (Math.abs(dx) > dp(72) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                    searchBarWrap.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    int dir = dx < 0 ? 1 : -1;
                    if (tabs.size() >= 2) {
                        int next = (currentTab + dir + tabs.size()) % tabs.size(); // circular wrap-around
                        switchToTab(next);
                        Tab t = tabs.get(currentTab);
                        if (!t.url.isEmpty()) { showWeb(); addressInput.setText(formatDisplayUrl(t.url)); }
                        else showHome();
                        showTabPill();
                    } else {
                        // Sirf 1 tab: spring bounce + glass pill, koi toast nahi
                        searchBarWrap.animate().cancel();
                        searchBarWrap.setTranslationX(0f);
                        searchBarWrap.animate().translationX(dir * dp(18)).setDuration(140)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(2.4f))
                            .withEndAction(() -> searchBarWrap.animate().translationX(0f).setDuration(220)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(2.4f)).start())
                            .start();
                        showTabPill();
                    }
                    return true;
                }
                if (dy < -dp(64) && Math.abs(dy) > Math.abs(dx) * 1.6f) {
                    searchBarWrap.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    buildTabGrid(); tabOverlay.setVisibility(View.VISIBLE);
                    tabOverlay.setAlpha(0f); tabOverlay.animate().alpha(1f).setDuration(200).start();
                    stopGlassLoop(); updateBlurEnabled();
                    return true;
                }
            } else if (e.getAction() == android.view.MotionEvent.ACTION_CANCEL) gestureTracking = false;
        }
        return super.dispatchTouchEvent(e);
    }


    /** Mini glass pill "Tab X / Y" 0.8s ke liye, toast ki jagah. */
    private void showTabPill() {
        try {
            FrameLayout root = findViewById(R.id.root);
            if (tabPill == null) {
                tabPill = new TextView(this);
                tabPill.setTextColor(0xFFFFFFFF); tabPill.setTextSize(13);
                tabPill.setTypeface(null, android.graphics.Typeface.BOLD);
                tabPill.setGravity(Gravity.CENTER);
                tabPill.setBackgroundResource(R.drawable.bg_glass_pill_button);
                tabPill.setPadding(dp(18), dp(9), dp(18), dp(9));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.topMargin = dp(64);
                tabPill.setLayoutParams(lp);
                tabPill.setElevation(dp(12));
                root.addView(tabPill);
            }
            tabPill.setText("Tab " + (currentTab + 1) + " / " + tabs.size());
            tabPill.bringToFront();
            tabPill.animate().cancel();
            tabPill.setAlpha(0f); tabPill.setScaleX(0.8f); tabPill.setScaleY(0.8f);
            tabPill.setVisibility(View.VISIBLE);
            tabPill.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
            tabPillHandler.removeCallbacksAndMessages(null);
            tabPillHandler.postDelayed(() ->
                tabPill.animate().alpha(0f).setDuration(220)
                    .withEndAction(() -> tabPill.setVisibility(View.GONE)).start(), 800);
        } catch (Exception ignored) {}
    }

    /** Biometric lock on ho to pehle fingerprint/face/PIN, phir action. */
    private void requireBio(Runnable action) {
        if (!prefs.getBoolean("bio_lock", false)) { action.run(); return; }
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                android.hardware.biometrics.BiometricPrompt prompt =
                    new android.hardware.biometrics.BiometricPrompt.Builder(this)
                        .setTitle("Sora Lock")
                        .setSubtitle("Fingerprint / Face se unlock karo")
                        .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        .build();
                prompt.authenticate(new android.os.CancellationSignal(), getMainExecutor(),
                    new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) { action.run(); }
                        @Override public void onAuthenticationError(int code, CharSequence msg) {
                            toast("Unlock nahi hua");
                        }
                    });
                return;
            } catch (Exception ignored) { /* neeche PIN fallback */ }
        }
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isDeviceSecure()) {
            pendingBioAction = action;
            Intent i = km.createConfirmDeviceCredentialIntent("Sora Lock", "PIN / pattern se unlock karo");
            if (i != null) { startActivityForResult(i, REQ_BIO); return; }
        }
        toast("Phone pe fingerprint/PIN set nahi hai — lock kaam nahi karega");
        action.run();
    }

    private void applyForceDark(WebSettings ws) {
        if (Build.VERSION.SDK_INT >= 33) {
            try { WebSettings.class.getMethod("setAlgorithmicDarkeningAllowed", boolean.class)
                    .invoke(ws, forceDark); } catch (Exception ignored) {}
        } else if (Build.VERSION.SDK_INT >= 29) {
            ws.setForceDark(forceDark ? WebSettings.FORCE_DARK_ON : WebSettings.FORCE_DARK_OFF);
        }
    }

    private void injectDarkCss(WebView v) {
        v.evaluateJavascript("(function(){if(document.getElementById('sora-dark'))return;" +
            "var s=document.createElement('style');s.id='sora-dark';" +
            "s.textContent='html{filter:invert(1) hue-rotate(180deg);background:#000}" +
            "img,video,canvas{filter:invert(1) hue-rotate(180deg)}';" +
            "document.head.appendChild(s);})()", null);
    }

    private void toggleForceDark() {
        forceDark = !forceDark;
        prefs.edit().putBoolean("force_dark", forceDark).apply();
        for (Tab t : tabs) if (t.wv != null) applyForceDark(t.wv.getSettings());
        if (!onHome && webView != null) {
            if (forceDark && Build.VERSION.SDK_INT < 29) injectDarkCss(webView);
            else webView.reload();
        }
        toast(forceDark ? "Force OLED Dark On" : "Force Dark Off");
    }

    private void toggleReader() {
        if (onHome || webView == null) { toast("Pehle koi page kholo"); return; }
        if (readerOn) { readerOn = false; if (studyPill != null) studyPill.setVisibility(View.GONE); webView.reload(); toast("Reader Mode Off"); return; }
        readerOn = true;
        int font = prefs.getInt("reader_font", 19);
        String js = "(function(){var a=document.querySelector('article')||document.querySelector('main')||document.body;" +
            "var t=a?a.innerText:'';var title=document.title||'';" +
            "document.body.innerHTML='<div id=\"sora-reader\" style=\"background:#000;color:#F2F2F7;" +
            "font-family:Georgia,serif;font-size:" + font + "px;line-height:1.75;padding:88px 22px 140px;max-width:720px;margin:auto\">'" +
            "+'<h1 style=\"font-size:1.5em;line-height:1.3\">'+title+'</h1><div style=\"white-space:pre-wrap\">'" +
            "+t.replace(/</g,'&lt;')+'</div></div>'" +
            "+'<div style=\"position:fixed;bottom:96px;right:16px;z-index:99999;display:flex;gap:8px\">'" +
            "+'<button onclick=\"var r=document.getElementById(\\'sora-reader\\');r.style.fontSize=(parseInt(r.style.fontSize)-2)+\\'px\\'\" " +
            "style=\"background:#1C1C22;color:#fff;border:1px solid #444;border-radius:999px;padding:10px 16px;font-size:16px\">A-</button>'" +
            "+'<button onclick=\"var r=document.getElementById(\\'sora-reader\\');r.style.fontSize=(parseInt(r.style.fontSize)+2)+\\'px\\'\" " +
            "style=\"background:#1C1C22;color:#fff;border:1px solid #444;border-radius:999px;padding:10px 16px;font-size:16px\">A+</button></div>';" +
            "document.documentElement.style.background='#000';window.scrollTo(0,0);})()";
        webView.evaluateJavascript(js, null);
        webView.postDelayed(() -> { try{webView.evaluateJavascript(SoraV14.readerStyleJs(this),null);}catch(Exception ignored){} }, 350);
        if (studyPill != null) studyPill.setVisibility(View.VISIBLE);
        toast("Reader Mode On — A- / A+ se size badlo");
    }

    /** Tracking parameters saaf karo: utm_*, fbclid, gclid, igshid aadi. */
    static String stripTrackers(String url) {
        try {
            Uri uri = Uri.parse(url);
            if (uri.getQuery() == null) return url;
            Uri.Builder b = uri.buildUpon().clearQuery();
            boolean changed = false;
            for (String name : uri.getQueryParameterNames()) {
                String n = name.toLowerCase(Locale.US);
                if (n.startsWith("utm_") || n.equals("fbclid") || n.equals("gclid")
                        || n.equals("igshid") || n.equals("mc_cid") || n.equals("mc_eid")
                        || n.equals("msclkid") || n.equals("ttclid") || n.equals("yclid")) {
                    changed = true; continue;
                }
                for (String v : uri.getQueryParameters(name)) b.appendQueryParameter(name, v);
            }
            return changed ? b.build().toString() : url;
        } catch (Exception e) { return url; }
    }

    private void turboBoost() {
        int count = 0;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (i != currentTab && t.wv != null) { hibernateTab(t); count++; }
        }
        // Temporary cache saaf, login cookies barkarar
        try { if (webView != null) webView.clearCache(true); } catch (Exception ignored) {}
        io.execute(() -> deleteRecursive(getCacheDir()));
        toast("Sora Boosted • " + count + " Tabs Hibernated");
    }

    private void deleteRecursive(java.io.File f) {
        if (f == null || !f.exists()) return;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) deleteRecursive(k);
        try { f.delete(); } catch (Exception ignored) {}
    }


    // ---------- Sora Search Engine (native results page) ----------
    private void buildSearchOverlay() {
        FrameLayout root = findViewById(R.id.root);
        searchOverlay = new FrameLayout(this);
        searchOverlay.setBackgroundColor(0xFF07090F);
        searchOverlay.setVisibility(View.GONE);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(64), dp(16), dp(190));
        scroll.addView(col, new FrameLayout.LayoutParams(-1, -2));
        searchOverlay.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        TextView heading = new TextView(this);
        heading.setText("Sora Search"); heading.setTextColor(0xFFFFFFFF);
        heading.setTextSize(24); heading.setTypeface(null, android.graphics.Typeface.BOLD);
        col.addView(heading);
        searchStatusText = new TextView(this);
        searchStatusText.setTextColor(0xB3FFFFFF); searchStatusText.setTextSize(13);
        searchStatusText.setPadding(0, dp(4), 0, dp(12));
        col.addView(searchStatusText);

        // Tabs: All | AI Answer | Web | Images
        android.widget.HorizontalScrollView chipScroll = new android.widget.HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);
        chipScroll.setPadding(0, 0, dp(24), 0);
        chipScroll.setHorizontalFadingEdgeEnabled(true);
        chipScroll.setFadingEdgeLength(dp(28));
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (String name : new String[]{"All", "AI Answer", "Web", "Images"}) {
            TextView chip = new TextView(this);
            chip.setText(name); chip.setSingleLine(true); chip.setMaxLines(1);
            chip.setTextSize(13.5f); chip.setTypeface(null, android.graphics.Typeface.BOLD);
            chip.setPadding(dp(18), dp(10), dp(18), dp(10));
            chip.setTag(name);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.rightMargin = dp(10); chip.setLayoutParams(clp);
            chip.setOnClickListener(v -> selectSearchTab(name, chips));
            pressAnim(chip);
            chips.addView(chip);
        }
        chipScroll.addView(chips);
        col.addView(chipScroll);
        styleSearchChips(chips);

        // AI Instant Answer card
        LinearLayout aiCard = new LinearLayout(this);
        aiCard.setOrientation(LinearLayout.VERTICAL);
        aiCard.setBackgroundResource(R.drawable.bg_search_card);
        aiCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = dp(16); aiCard.setLayoutParams(alp);
        LinearLayout aiHead = new LinearLayout(this);
        aiHead.setOrientation(LinearLayout.HORIZONTAL);
        aiHead.setGravity(Gravity.CENTER_VERTICAL);
        ImageView spark = new ImageView(this);
        spark.setImageResource(R.drawable.ic_sparkle);
        aiHead.addView(spark, new LinearLayout.LayoutParams(dp(20), dp(20)));
        searchAiTitle = new TextView(this);
        TextView aiTitle = searchAiTitle;
        aiTitle.setText("Sora AI Answer"); aiTitle.setTextColor(0xFFFFFFFF);
        aiTitle.setTextSize(15); aiTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        aiTitle.setPadding(dp(8), 0, 0, 0);
        aiHead.addView(aiTitle);
        aiCard.addView(aiHead);
        searchAiText = new TextView(this);
        searchAiText.setTextColor(0xF2FFFFFF); searchAiText.setTextSize(14.5f);
        searchAiText.setLineSpacing(dp(3), 1f);
        searchAiText.setTextIsSelectable(true);
        searchAiText.setPadding(0, dp(10), 0, dp(4));
        aiCard.addView(searchAiText);
        TextView follow = pillBtn("Follow up in Sora AI");
        follow.setOnClickListener(v -> showAiSheet());
        aiCard.addView(follow);
        col.addView(aiCard);
        searchAiCard = aiCard;

        searchResultsList = new LinearLayout(this);
        searchResultsList.setOrientation(LinearLayout.VERTICAL);
        col.addView(searchResultsList);

        TextView google = pillBtn("Open in Google");
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.gravity = Gravity.CENTER_HORIZONTAL; glp.topMargin = dp(18);
        google.setLayoutParams(glp);
        google.setOnClickListener(v -> {
            try { openUrl("https://www.google.com/search?q=" + URLEncoder.encode(currentSearchQuery, "UTF-8")); }
            catch (Exception e) { openUrl("https://www.google.com/search?q=" + currentSearchQuery); }
        });
        col.addView(google);

        root.addView(searchOverlay, new FrameLayout.LayoutParams(-1, -1));
        searchOverlay.bringToFront();
        bottomZone.bringToFront();
        tabOverlay.bringToFront();
    }

    private void styleSearchChips(LinearLayout chips) {
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView chip = (TextView) chips.getChildAt(i);
            boolean sel = searchTabSel.equals(chip.getTag());
            chip.setBackgroundResource(sel ? R.drawable.bg_search_chip_sel : R.drawable.bg_search_chip);
            chip.setTextColor(sel ? 0xFF0B0D14 : 0xFFFFFFFF);
        }
    }

    private void selectSearchTab(String name, LinearLayout chips) {
        searchTabSel = name;
        styleSearchChips(chips);
        renderSearchResults();
        if ("Images".equals(name) && lastImageResults == null && !currentSearchQuery.isEmpty())
            fetchSearchResults(true);
    }

    private void openSoraSearch(String query) {
        if (query == null || query.trim().isEmpty()) return;
        currentSearchQuery = query.trim();
        searchTabSel = "All";
        lastWebResults = null; lastImageResults = null;
        Tab t = tabs.get(currentTab);
        try {
            t.url = "sora://search?q=" + URLEncoder.encode(currentSearchQuery, "UTF-8");
        } catch (Exception e) { t.url = "sora://search?q=" + currentSearchQuery; }
        t.title = currentSearchQuery;
        t.incognito = incognitoMode;
        t.lastActive = SystemClock.uptimeMillis();
        currentUrl = t.url;
        onHome = false;
        if (soraLogo != null) soraLogo.setAnimationEnabled(false);
        applyBrowsingPerformanceMode(true);
        homeContent.setVisibility(View.GONE);
        webContainer.setVisibility(View.GONE);
        pillsRow.setVisibility(View.GONE);
        searchOverlay.setVisibility(View.VISIBLE);
        searchOverlay.bringToFront();
        bottomZone.bringToFront();
        tabOverlay.bringToFront();
        addressInput.setText(currentSearchQuery);
        searchStatusText.setText("“" + currentSearchQuery + "” ke results");
        // Chips reset to All
        View chipScroll = ((android.widget.ScrollView) searchOverlay.getChildAt(0))
                .getChildAt(0) instanceof LinearLayout
                ? ((LinearLayout) ((android.widget.ScrollView) searchOverlay.getChildAt(0)).getChildAt(0)).getChildAt(2)
                : null;
        if (chipScroll instanceof android.widget.HorizontalScrollView) {
            View inner = ((android.widget.HorizontalScrollView) chipScroll).getChildAt(0);
            if (inner instanceof LinearLayout) styleSearchChips((LinearLayout) inner);
        }
        runSearchAiAnswer();
        fetchSearchResults(false);
        renderSearchResults();
    }

    private void runSearchAiAnswer() {
        searchTypeHandler.removeCallbacksAndMessages(null);
        SoraAi ai = new SoraAi(this);
        if (!ai.hasKey()) {
            searchAiText.setText("AI answer ke liye Settings > API Hub me apni key dalo — "
                    + "web results neeche bina key ke bhi aa rahe hain. Koi fake jawab nahi milega.");
            return;
        }
        searchAiText.setText("Soch raha hun...");
        String prompt = "User ka search sawal: \"" + currentSearchQuery + "\"\n"
                + "Crisp structured jawab do: pehle 2-3 line me seedha answer, phir 3-5 bullet points. "
                + "Simple Hinglish me, faltu baat nahi.";
        ai.askWithProvider(prompt, (text, provider, error) -> {
            if (searchOverlay.getVisibility() != View.VISIBLE) return;
            if (error != null) { searchAiText.setText(error); return; }
            if (provider != null && searchAiTitle != null)
                searchAiTitle.setText("Sora AI Answer  •  " + provider);
            // Streaming typewriter reveal
            searchAiText.setText("");
            final int[] pos = {0};
            Runnable step = new Runnable() {
                @Override public void run() {
                    if (searchOverlay.getVisibility() != View.VISIBLE) return;
                    pos[0] = Math.min(text.length(), pos[0] + 5);
                    searchAiText.setAlpha(0.55f + 0.45f * Math.min(1f, pos[0] / 120f));
                    searchAiText.setText(text.substring(0, pos[0]));
                    if (pos[0] < text.length()) searchTypeHandler.postDelayed(this, 14);
                }
            };
            searchTypeHandler.post(step);
        });
    }

    private void fetchSearchResults(boolean images) {
        searchStatusText.setText("“" + currentSearchQuery + "” ke results load ho rahe hain...");
        new SoraSearchRouter(this).fetch(currentSearchQuery, images, (results, engine, error) -> {
            if (searchOverlay.getVisibility() != View.VISIBLE) return;
            if (error != null) {
                if (!images) {
                    searchStatusText.setText(error);
                    renderSearchResults();
                } else if ("Images".equals(searchTabSel)) {
                    searchStatusText.setText(error);
                    renderSearchResults();
                }
                return;
            }
            if (images) lastImageResults = results; else lastWebResults = results;
            searchStatusText.setText("“" + currentSearchQuery + "” • "
                    + (images ? results.size() + " images" : results.size() + " web results")
                    + (engine != null ? " • " + engine : ""));
            renderSearchResults();
            if (!images && hyperLoad != null && !tabs.get(currentTab).incognito) {
                List<String> top = new ArrayList<>();
                for (SoraSearch.Result r : results) { if (r.url != null) top.add(r.url); if (top.size() >= 2) break; }
                hyperLoad.prefetch(top, false);
            }
        });
    }

    private void renderSearchResults() {
        if (searchResultsList == null) return;
        searchAiCard.setVisibility("Web".equals(searchTabSel) || "Images".equals(searchTabSel)
                ? View.GONE : View.VISIBLE);
        searchResultsList.removeAllViews();
        if ("AI Answer".equals(searchTabSel)) return;
        List<SoraSearch.Result> list = "Images".equals(searchTabSel) ? lastImageResults : lastWebResults;
        if (list == null) {
            TextView loading = new TextView(this);
            loading.setText("Results load ho rahe hain...");
            loading.setTextColor(0xB3FFFFFF); loading.setTextSize(13.5f);
            loading.setPadding(dp(4), dp(18), dp(4), dp(4));
            searchResultsList.addView(loading);
            return;
        }
        for (SoraSearch.Result r : list) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_search_card);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(12); card.setLayoutParams(lp);

            if ("Images".equals(searchTabSel) && r.imageUrl != null && r.imageUrl.startsWith("http")) {
                ImageView img = new ImageView(this);
                img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                img.setBackgroundResource(R.drawable.bg_glass_tile);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, dp(180));
                ilp.bottomMargin = dp(12); img.setLayoutParams(ilp);
                loadRemoteImage(img, r.imageUrl);
                card.addView(img);
            }
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView fav = new ImageView(this);
            head.addView(fav, new LinearLayout.LayoutParams(dp(20), dp(20)));
            if (r.url != null && r.url.startsWith("http")) loadFavicon(fav, domainOf(r.url));
            else fav.setImageResource(R.drawable.ic_globe);
            TextView domain = new TextView(this);
            domain.setText(r.url != null ? domainOf(r.url) : "");
            domain.setTextColor(0x99FFFFFF); domain.setTextSize(12);
            domain.setSingleLine(true); domain.setEllipsize(android.text.TextUtils.TruncateAt.END);
            domain.setPadding(dp(8), 0, 0, 0);
            head.addView(domain);
            card.addView(head);

            TextView title = new TextView(this);
            title.setText(r.title.isEmpty() ? r.url : r.title);
            title.setTextColor(0xFF9FD8FF); title.setTextSize(16);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setPadding(0, dp(8), 0, 0);
            card.addView(title);

            if (r.snippet != null && !r.snippet.isEmpty()) {
                TextView snip = new TextView(this);
                snip.setText(r.snippet);
                snip.setTextColor(0xCCFFFFFF); snip.setTextSize(13);
                snip.setMaxLines(2); snip.setEllipsize(android.text.TextUtils.TruncateAt.END);
                snip.setPadding(0, dp(5), 0, 0);
                card.addView(snip);
            }
            final String target = r.url;
            card.setOnClickListener(v -> { if (target != null && target.startsWith("http")) openUrl(target); });
            pressAnim(card);
            searchResultsList.addView(card);
        }
    }

    private void loadRemoteImage(ImageView iv, String url) {
        io.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126 Mobile Safari/537.36");
                try (InputStream in = c.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(in);
                    if (bmp != null) runOnUiThread(() -> iv.setImageBitmap(bmp));
                }
            } catch (Exception ignored) { /* tile background stays */ }
        });
    }


    private SoraVoice voice() { if (soraVoice == null) soraVoice = new SoraVoice(this); return soraVoice; }

    private void startVoiceSearch() {
        try {
            if (voice().cloudSttReady()) { startCloudVoice(); return; }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo, search karta hun");
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) { toast("Voice search is phone pe available nahi"); }
    }
    private void startCloudVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 45);
            toast("Mic permission do, phir dobara mic dabao");
            return;
        }
        try {
            voice().startRecording();
            showSimple("Cloud Voice Search", "Bol rahe ho... ho jaye to Stop dabao.",
                new String[]{"Stop — search karo"}, which -> {
                    toast("Samajh raha hun...");
                    voice().stopAndTranscribe((text, error) -> {
                        if (error != null) { toast(error + " — phone voice try karta hun"); startVoiceSearchNative(); }
                        else { addressInput.setText(text); performSearch(); }
                    });
                });
        } catch (Exception e) { toast("Mic start nahi hua — phone voice try karta hun"); startVoiceSearchNative(); }
    }
    private void startVoiceSearchNative() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault());
            startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) { toast("Voice search available nahi"); }
    }

    private void extractPageText(java.util.function.Consumer<String> cb) {
        Tab tab = tabs.get(currentTab);
        if (onHome || tab.wv == null) { cb.accept(""); return; }
        try {
            tab.wv.evaluateJavascript(
                "(function(){return (document.body?document.body.innerText:'').slice(0,6000);})()",
                value -> {
                    String text = "";
                    try { Object o = new org.json.JSONTokener(value).nextValue();
                          if (o instanceof String) text = (String) o; } catch (Exception ignored) {}
                    cb.accept(text);
                });
        } catch (Exception e) { cb.accept(""); }
    }
    private void listenCurrentPage() {
        if (onHome) { toast("Pehle koi page kholo"); return; }
        extractPageText(text -> {
            if (text.trim().isEmpty()) { toast("Page se text nahi mila"); return; }
            toast("Padh raha hun...");
            voice().speak(text, (info, error) -> toast(error != null ? error : info));
        });
    }
    private void showTranslatePage() {
        if (onHome) { toast("Pehle koi page kholo"); return; }
        String[] langs = {"Hinglish", "Hindi", "Odia", "English"};
        showSimple("Translate Page", "Kis language me karun?", langs, which -> {
            extractPageText(text -> {
                if (text.trim().isEmpty()) { toast("Page se text nahi mila"); return; }
                toast("Translate ho raha hai...");
                voice().translate(text, langs[which], (out, error) -> {
                    if (error != null) toast(error);
                    else showSimple("Translation • " + langs[which], out, null, null);
                });
            });
        });
    }
    private void smartHistorySearch(List<String[]> history) {
        Dialog d = new Dialog(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_ai_sheet);
        root.setPadding(dp(20), dp(18), dp(20), dp(18));
        TextView t = new TextView(this);
        t.setText("Smart History Search"); t.setTextColor(0xFFFFFFFF); t.setTextSize(17);
        t.setTypeface(null, android.graphics.Typeface.BOLD); root.addView(t);
        EditText input = new EditText(this);
        input.setHint("Kya dhoondh rahe ho? (matlab se milega)");
        input.setTextColor(0xFFFFFFFF); input.setHintTextColor(0x99FFFFFF);
        input.setBackgroundResource(R.drawable.bg_input);
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = dp(12); input.setLayoutParams(ilp);
        root.addView(input);
        TextView go = pillBtn("Dhoondho");
        go.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty()) return;
            d.dismiss(); toast("Smart search ho raha hai...");
            List<String> texts = new ArrayList<>();
            texts.add(q);
            int lim = Math.min(history.size(), 40);
            for (int i = 0; i < lim; i++) texts.add(history.get(i)[0] + " " + history.get(i)[1]);
            voice().embed(texts, (vectors, error) -> {
                if (error != null || vectors == null || vectors.size() < 2) {
                    toast(error != null ? error : "Smart search fail"); return;
                }
                List<double[]> scored = new ArrayList<>();
                for (int i = 1; i < vectors.size(); i++)
                    scored.add(new double[]{SoraVoice.cosine(vectors.get(0), vectors.get(i)), i - 1});
                scored.sort((a, b) -> Double.compare(b[0], a[0]));
                int n = Math.min(10, scored.size());
                String[] labels = new String[n];
                int[] idx = new int[n];
                for (int i = 0; i < n; i++) { idx[i] = (int) scored.get(i)[1]; labels[i] = history.get(idx[i])[0]; }
                showSimple("Smart Results", null, labels, which -> openUrl(history.get(idx[which])[1]));
            });
        });
        root.addView(go);
        d.setContentView(root);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            d.getWindow().setDimAmount(0.55f);
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    private void showSettings() {
        showSimple("Settings",
            "Sora Browser 15.0 — V10 Master Audit, Workspaces, Privacy Report\n\nSearch experience: " +
            (prefs.getBoolean("sora_engine", true) ? "Sora Engine" : "Classic Google") +
            "\nAI model: " + new SoraAi(this).modelName() +
            "\nAPI Hub: AI " + new SoraApiVault(this).readyCount(SoraApiVault.CAT_AI)
                    + " ready • Search " + new SoraApiVault(this).readyCount(SoraApiVault.CAT_SEARCH)
                    + " ready • Fallback ON" +
            "\nForce dark: " + (forceDark ? "On" : "Off") +
            "\nAI key: " + (new SoraAi(this).hasKey() ? "Saved (encrypted)" : "Nahi dali") +
            "\nBiometric lock: " + (prefs.getBoolean("bio_lock", false) ? "On" : "Off") +
            "\nDesktop site: " + (desktopMode ? "On" : "Off") +
            "\nAd blocker: " + (SoraAdBlocker.get(this).isEnabled() ? "On" : "Off") +
            "\nBackground play: " + (SoraWebView.backgroundPlay ? "On" : "Off"),
            new String[]{"API Hub (36 keys, fallback, test)",
                         "Default Search: " + (prefs.getBoolean("sora_engine", true)
                                 ? "Sora Engine (Classic Google karo)" : "Classic Google (Sora Engine karo)"),
                         "Incognito & Downloads Lock " + (prefs.getBoolean("bio_lock", false) ? "Band karo" : "On karo"),
                         "Background play " + (SoraWebView.backgroundPlay ? "Band karo" : "On karo"),
                         "Sora Boosters (mini-extensions)",
                         "Set as Default Browser",
                         "Password Vault",
                         "Sora Notes",
                         "Backup & Data (.sorabak)",
                         "HTTPS-First " + (prefs.getBoolean("https_first", true) ? "Band karo" : "On karo"),
                         "Anti-Fingerprinting " + (prefs.getBoolean("anti_fp", false) ? "Band karo" : "On karo"),
                         "Audio Booster & EQ",
                         "User-Agent: " + uaLabel(prefs.getString("ua_mode", "mobile")),
                         "Auto-Hide Bars " + (prefs.getBoolean("auto_hide_bars", true) ? "Band karo" : "On karo"),
                         "Performance HUD " + (prefs.getBoolean("perf_hud", false) ? "Band karo" : "On karo"),
                         "Hyper-Load Preloading " + (prefs.getBoolean("hyperload", true) ? "Band karo" : "On karo"),
                         "Hyper-Load Wi-Fi Only " + (prefs.getBoolean("hyperload_wifi", false) ? "Band karo" : "On karo"),
                         "Bilingual Translator",
                         "Reading List",
                         "Data Saver Mode " + (prefs.getBoolean("data_saver", false) ? "Band karo" : "On karo"),
                         "Developer Tools " + (prefs.getBoolean("devtools", false) ? "Band karo" : "On karo"),
                         "Auto-Archive Tabs: " + autoArchiveLabel() + " (badlo)",
                         "History clear karo",
                         "Wi-Fi Drop (Phone - PC)",
                         "Theme Studio",
                         "Smart Clipboard Link Pill " + (prefs.getBoolean("clip_pill", true) ? "Band karo" : "On karo"),
                         "Quick Gestures",
                         "Sleep Timer",
                         "Focus Guard (Digital Wellbeing)",
                         "Storage & Cache Quota",
                         "Ad Blocker 2.0 (Filter Lists)",
                         "Search Bangs (!yt !amz !fk !ai)",
                         "Sora Pulse (RSS)",
                         "Page Watcher",
                         "Customize Bottom Bar",
                         "Safe Browsing " + (prefs.getBoolean("safe_browsing", true) ? "Band karo" : "On karo"),
                         "Trusted / Banking Sites",
                         "Instant Link Sheet " + (prefs.getBoolean("instant_sheet", true) ? "Band karo" : "On karo"),
                         "Sora Studio (AI Wallpaper + PDF Tools)",
                         "Addresses & Forms (Autofill)",
                         "Health & Storage",
                         "Diagnostics (Run Health Check)",
                         "Workspaces",
                         "Privacy Report",
                         "Reader Studio",
                         "Download Accelerator (4-Chunk + Wi-Fi Queue)"}, which -> {
                if (which == 0) { showAiKeyDialog(); return; }
                if (which == 1) {
                    boolean sora = !prefs.getBoolean("sora_engine", true);
                    prefs.edit().putBoolean("sora_engine", sora).apply();
                    toast(sora ? "Sora Engine default ho gaya" : "Classic Google default ho gaya");
                    return;
                }
                if (which == 2) {
                    boolean on = !prefs.getBoolean("bio_lock", false);
                    prefs.edit().putBoolean("bio_lock", on).apply();
                    toast(on ? "Biometric lock On — incognito/downloads pe fingerprint lagega" : "Biometric lock Band");
                    return;
                }
                if (which == 3) {
                    SoraWebView.backgroundPlay = !SoraWebView.backgroundPlay;
                    prefs.edit().putBoolean("bg_play", SoraWebView.backgroundPlay).apply();
                    toast(SoraWebView.backgroundPlay ? "Background play On" : "Background play Band");
                } else if (which == 4) { showBoosters(); return; }
                else if (which == 5) { setDefaultBrowser(); return; }
                else if (which == 6) { openPasswordVault(); return; }
                else if (which == 7) { showNotes(); return; }
                else if (which == 8) { showBackup(); return; }
                else if (which == 9) {
                    boolean on = !prefs.getBoolean("https_first", true);
                    prefs.edit().putBoolean("https_first", on).apply();
                    toast(on ? "HTTPS-First On — http site https pe khulegi" : "HTTPS-First Band");
                    return;
                }
                else if (which == 10) {
                    boolean on = !prefs.getBoolean("anti_fp", false);
                    prefs.edit().putBoolean("anti_fp", on).apply();
                    toast(on ? "Anti-Fingerprinting On" : "Anti-Fingerprinting Band");
                    if (!onHome && webView != null) webView.reload();
                    return;
                }
                else if (which == 11) { showAudioEq(); return; }
                else if (which == 12) { showUaSwitcher(); return; }
                else if (which == 13) {
                    boolean on = !prefs.getBoolean("auto_hide_bars", true);
                    prefs.edit().putBoolean("auto_hide_bars", on).apply();
                    if (!on) showBars(true);
                    toast(on ? "Auto-hide bars On" : "Auto-hide bars Band");
                    return;
                }
                else if (which == 14) {
                    boolean on = !prefs.getBoolean("perf_hud", false);
                    prefs.edit().putBoolean("perf_hud", on).apply();
                    updatePerfHud();
                    toast(on ? "Performance HUD On — upar RAM/Ads/Tabs dikhega" : "Performance HUD Band");
                    return;
                }
                else if (which == 15) {
                    boolean on = !prefs.getBoolean("hyperload", true);
                    prefs.edit().putBoolean("hyperload", on).apply();
                    if (!on && hyperLoad != null) hyperLoad.cancelPrefetch();
                    toast(on ? "Hyper-Load On — page pehle se garam hoga" : "Hyper-Load Band");
                    return;
                }
                else if (which == 16) {
                    boolean on = !prefs.getBoolean("hyperload_wifi", false);
                    prefs.edit().putBoolean("hyperload_wifi", on).apply();
                    toast(on ? "Hyper-Load sirf Wi-Fi pe chalega" : "Hyper-Load mobile data pe bhi chalega");
                    return;
                }
                else if (which == 17) { showBilingualSheet(); return; }
                else if (which == 18) { showReadingList(); return; }
                else if (which == 19) { toggleDataSaver(); return; }
                else if (which == 20) { toggleDevTools(); return; }
                else if (which == 21) { cycleAutoArchive(); return; }
                else if (which == 22) { prefs.edit().remove("history").apply(); toast("History clear ho gayi"); }
                else if (which == 23) { showWifiDrop(); return; }
                else if (which == 24) { showThemeStudio(); return; }
                else if (which == 25) {
                    boolean on = !prefs.getBoolean("clip_pill", true);
                    prefs.edit().putBoolean("clip_pill", on).apply();
                    if (!on) hideClipPill();
                    toast(on ? "Clipboard pill On — copy kiya link Sora me aate hi dikhega" : "Clipboard pill Band");
                    return;
                }
                else if (which == 26) { showGesturesSheet(); return; }
                else if (which == 27) { showSleepTimerSheet(); return; }
                else if (which == 28) { showFocusGuard(); return; }
                else if (which == 29) { showCacheSheet(); return; }
                else if (which == 30) { showAdBlocker2(); return; }
                else if (which == 31) { showBangsSheet(); return; }
                else if (which == 32) { showPulse(); return; }
                else if (which == 33) { showPageWatcher(); return; }
                else if (which == 34) { showDockCustomizer(); return; }
                else if (which == 35) {
                    boolean on = !prefs.getBoolean("safe_browsing", true);
                    prefs.edit().putBoolean("safe_browsing", on).apply();
                    toast(on ? "Safe Browsing On — khatarnak site pe warning milegi" : "Safe Browsing Band");
                    return;
                }
                else if (which == 36) { showTrustedSites(); return; }
                else if (which == 37) {
                    boolean on = !prefs.getBoolean("instant_sheet", true);
                    prefs.edit().putBoolean("instant_sheet", on).apply();
                    toast(on ? "Instant Sheet On — bahar ke link Sora sheet me khulenge"
                             : "Instant Sheet Band — link seedha full Sora me khulega");
                    return;
                }
                else if (which == 38) { startActivity(new Intent(this, SoraStudioActivity.class)); return; }
                else if (which == 39) { SoraV13.showFormSheet(this); return; }
                else if (which == 40) { showHealthSheet(); return; }
                else if (which == 41) { showDiagnostics(); return; }
                else if (which == 42) { showWorkspaces(); return; }
                else if (which == 43) { SoraV14.showPrivacyReport(this); return; }
                else if (which == 44) { showReaderStudio(); return; }
                else if (which == 45) { showDownloadAcceleratorSheet(); return; }
            });
    }

    // ---------- Helpers ----------
    interface Choice { void onPick(int which); }
    private Dialog glassDialog(int layout) {
        Dialog d = new Dialog(this);
        d.setContentView(layout);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            d.getWindow().setGravity(Gravity.BOTTOM);
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            d.getWindow().setDimAmount(0.45f);
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return d;
    }
    private void showSimple(String title, String body, String[] choices, Choice choice) {
        if (isFinishing() || isDestroyed()) return;
        Dialog d = glassDialog(R.layout.dialog_simple);
        ((TextView) d.findViewById(R.id.dialogTitle)).setText(title);
        TextView bodyTv = d.findViewById(R.id.dialogBody);
        if (body == null) bodyTv.setVisibility(View.GONE); else bodyTv.setText(body);
        LinearLayout list = d.findViewById(R.id.dialogList);
        if (choices != null) for (int i = 0; i < choices.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(choices[i]); row.setTextColor(0xFFFFFFFF); row.setTextSize(14);
            row.setBackgroundResource(R.drawable.bg_menu_tile);
            row.setPadding(dp(15), dp(14), dp(15), dp(14)); row.setMaxLines(2); row.setMinHeight(dp(52)); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8);
            row.setLayoutParams(lp); pressAnim(row);
            row.setOnClickListener(v -> { d.dismiss(); if (choice != null) choice.onPick(idx); });
            list.addView(row);
        }
        d.findViewById(R.id.btnDialogOk).setOnClickListener(v -> d.dismiss());
        try { if (!isFinishing() && !isDestroyed()) d.show(); } catch (Exception ignored) {}
    }
    private void pressAnim(View v) {
        if (v == null) return;
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                try { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
            }
            else if (e.getAction() == android.view.MotionEvent.ACTION_UP || e.getAction() == android.view.MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            return false;
        });
    }
    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager imm =
            (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        android.os.IBinder token = addressInput != null ? addressInput.getWindowToken() : null;
        if (token == null && getCurrentFocus() != null) token = getCurrentFocus().getWindowToken();
        if (imm != null && token != null) imm.hideSoftInputFromWindow(token, 0);
    }
    private void toast(String msg) { try { if (!isDestroyed()) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {} }

    // ================= v5: Profiles + Sidebar + Pro Downloads =================
    private android.graphics.drawable.GradientDrawable roundBg(int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp((int) radiusDp)); return g;
    }
    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(text); t.setTextColor(color);
        t.setTextSize(sp); if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
    /** Premium profile avatar: accent gradient ring + smoked glass inner +
     *  elegant initial (ya gallery photo ring ke andar) + specular gloss. */
    private FrameLayout avatarView(SoraProfileManager.Profile p, int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        int accent = SoraProfileManager.ACCENTS[((p.style % 6) + 6) % 6];
        // Outer luminous ring
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFFFFFFF, accent, 0xFF141824, accent});
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        f.setBackground(ring);
        f.setElevation(dp(6));
        // Inner smoked glass disc / photo
        FrameLayout inner = new FrameLayout(this);
        int inset = Math.max(dp(2), dp(sizeDp) / 18);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(-1, -1);
        ilp.setMargins(inset, inset, inset, inset);
        inner.setLayoutParams(ilp);
        android.graphics.drawable.GradientDrawable glass = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{accent, 0xFF1A0E16, 0xFF0B0D14});
        glass.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        glass.setStroke(dp(1), 0x59FFFFFF);
        inner.setBackground(glass);
        inner.setClipToOutline(true);
        inner.setOutlineProvider(new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
        });
        if (p.avatarUri != null && !p.avatarUri.isEmpty()) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            try { iv.setImageURI(Uri.parse(p.avatarUri)); } catch (Exception ignored) {}
            inner.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            String ini = p.name != null && !p.name.trim().isEmpty()
                    ? p.name.trim().substring(0, 1).toUpperCase(Locale.US) : "S";
            TextView t = tv(ini, sizeDp * 0.42f, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setShadowLayer(dp(2), 0, dp(1), 0x99000000);
            inner.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
        // Top specular gloss
        View gloss = new View(this);
        android.graphics.drawable.GradientDrawable gg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x4DFFFFFF, 0x00FFFFFF});
        gg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        gloss.setBackground(gg);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(-1, dp(sizeDp) / 2);
        glp.gravity = Gravity.TOP;
        gloss.setLayoutParams(glp);
        inner.addView(gloss);
        f.addView(inner);
        return f;
    }
    private void refreshProfileBtn() {
        try {
            FrameLayout btn = findViewById(R.id.btnProfile);
            if (btn == null) return;
            btn.removeAllViews();
            FrameLayout av = avatarView(SoraProfileManager.get(this).active(), 54);
            btn.addView(av, new FrameLayout.LayoutParams(-1, -1));
        } catch (Exception ignored) {}
    }
    private void applyProfileSwitch() {
        buildShortcuts(); refreshProfileBtn(); refreshDlBadge();
        swapPinnedForProfile();
        if (sidebarPanel != null) buildSidebarContent();
    }
    private void showProfileSwitcher() {
        try {
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_ai_sheet);
            root.setPadding(dp(18), dp(16), dp(18), dp(18));
            root.addView(tv("Profiles", 19, 0xFFFFFFFF, true));
            root.addView(tv("Har profile ke shortcuts, bookmarks aur history alag", 12, 0xB3FFFFFF, false));
            SoraProfileManager pm = SoraProfileManager.get(this);
            for (SoraProfileManager.Profile p : pm.list()) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(10); row.setLayoutParams(rlp);
                row.addView(avatarView(p, 44));
                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
                mlp.leftMargin = dp(12); mid.setLayoutParams(mlp);
                mid.addView(tv(p.name, 15, 0xFFFFFFFF, true));
                mid.addView(tv(p.id.equals(pm.activeId()) ? "Active profile" : "Tap karke switch karo",
                        11.5f, p.id.equals(pm.activeId()) ? 0xFF4ADE80 : 0x99FFFFFF, false));
                row.addView(mid);
                ImageView edit = new ImageView(this);
                edit.setImageResource(R.drawable.ic_edit);
                edit.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
                edit.setPadding(dp(8), dp(8), dp(8), dp(8));
                pressAnim(edit);
                edit.setOnClickListener(v -> { d.dismiss(); showEditProfile(p); });
                row.addView(edit);
                pressAnim(row);
                row.setOnClickListener(v -> {
                    if (pm.switchTo(p.id)) { applyProfileSwitch(); toast(p.name + " active ho gaya"); }
                    d.dismiss(); closeSidebar();
                });
                root.addView(row);
            }
            TextView add = tv("+ Add Profile", 14.5f, 0xFFFFFFFF, true);
            add.setGravity(Gravity.CENTER);
            add.setBackgroundResource(R.drawable.bg_glass_pill_button);
            add.setPadding(dp(14), dp(13), dp(14), dp(13));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = dp(14); add.setLayoutParams(alp);
            pressAnim(add);
            add.setOnClickListener(v -> {
                SoraProfileManager.Profile np = pm.addProfile();
                pm.switchTo(np.id); applyProfileSwitch();
                d.dismiss(); closeSidebar(); showEditProfile(np);
            });
            root.addView(add);
            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.5f);
            }
            d.show();
        } catch (Exception e) { toast("Profiles khul nahi paye"); }
    }
    private void showEditProfile(SoraProfileManager.Profile p) {
        try {
            editProfileId = p.id;
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_ai_sheet);
            root.setPadding(dp(18), dp(16), dp(18), dp(18));
            root.addView(tv("Edit Profile", 18, 0xFFFFFFFF, true));
            EditText name = new EditText(this);
            name.setText(p.name); name.setTextColor(0xFFFFFFFF); name.setHint("Profile naam");
            name.setHintTextColor(0x99FFFFFF); name.setSingleLine(true);
            name.setBackgroundResource(R.drawable.bg_input);
            name.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = dp(12); name.setLayoutParams(nlp);
            root.addView(name);
            root.addView(tv("Avatar style", 12.5f, 0xB3FFFFFF, true));
            LinearLayout styles = new LinearLayout(this);
            styles.setOrientation(LinearLayout.HORIZONTAL);
            final int[] selStyle = {p.style};
            List<FrameLayout> styleViews = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                final int idx = i;
                SoraProfileManager.Profile tmp = new SoraProfileManager.Profile();
                tmp.name = p.name; tmp.style = i; tmp.avatarUri = "";
                FrameLayout av = avatarView(tmp, 46);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(46), dp(46));
                slp.rightMargin = dp(8); slp.topMargin = dp(8); av.setLayoutParams(slp);
                av.setAlpha(i == selStyle[0] ? 1f : 0.45f);
                pressAnim(av);
                av.setOnClickListener(v -> {
                    selStyle[0] = idx;
                    for (int j = 0; j < styleViews.size(); j++) styleViews.get(j).setAlpha(j == idx ? 1f : 0.45f);
                });
                styleViews.add(av); styles.addView(av);
            }
            root.addView(styles);
            TextView photo = tv("Gallery se photo lagao", 13.5f, 0xFFFFFFFF, true);
            photo.setGravity(Gravity.CENTER); photo.setBackgroundResource(R.drawable.bg_button_ghost);
            photo.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
            plp.topMargin = dp(14); photo.setLayoutParams(plp); pressAnim(photo);
            photo.setOnClickListener(v -> {
                SoraProfileManager.get(this).updateProfile(p.id, name.getText().toString(), selStyle[0], null);
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
                try { startActivityForResult(i, REQ_AVATAR); } catch (Exception ignored) {}
                d.dismiss();
            });
            root.addView(photo);
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = dp(12); btns.setLayoutParams(blp);
            TextView del = tv("Delete", 13.5f, 0xFFFCA5A5, true);
            del.setGravity(Gravity.CENTER); del.setBackgroundResource(R.drawable.bg_button_ghost);
            del.setPadding(dp(14), dp(12), dp(14), dp(12));
            del.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); pressAnim(del);
            del.setOnClickListener(v -> {
                if (SoraProfileManager.get(this).deleteProfile(p.id)) {
                    applyProfileSwitch(); toast("Profile delete ho gaya");
                } else toast("Last profile delete nahi hota");
                d.dismiss();
            });
            TextView save = tv("Save", 14, 0xFFFFFFFF, true);
            save.setGravity(Gravity.CENTER); save.setBackgroundResource(R.drawable.bg_glass_pill_button);
            save.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(0, -2, 1);
            svlp.leftMargin = dp(10); save.setLayoutParams(svlp); pressAnim(save);
            save.setOnClickListener(v -> {
                SoraProfileManager.get(this).updateProfile(p.id, name.getText().toString(), selStyle[0], null);
                applyProfileSwitch(); toast("Profile save ho gaya"); d.dismiss();
            });
            btns.addView(del); btns.addView(save);
            root.addView(btns);
            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.5f);
                d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            d.show();
        } catch (Exception e) { toast("Edit khul nahi paya"); }
    }

    // ---------- Sidebar ----------
    private void buildSidebarDownloads() {
        try {
            FrameLayout root = findViewById(R.id.root);
            // Sniffer pill (bottom-right, search bar ke upar)
            sniffPill = new FrameLayout(this);
            sniffPill.setBackgroundResource(R.drawable.bg_glass_pill_button);
            sniffPill.setPadding(dp(12), dp(9), dp(14), dp(9));
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.HORIZONTAL); inner.setGravity(Gravity.CENTER_VERTICAL);
            ImageView di = new ImageView(this);
            di.setImageResource(R.drawable.ic_download);
            di.setLayoutParams(new LinearLayout.LayoutParams(dp(17), dp(17)));
            inner.addView(di);
            sniffText = tv("1 Video", 12.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-2, -2);
            stlp.leftMargin = dp(6); sniffText.setLayoutParams(stlp);
            inner.addView(sniffText);
            sniffPill.addView(inner);
            FrameLayout.LayoutParams splp = new FrameLayout.LayoutParams(-2, -2);
            splp.gravity = Gravity.BOTTOM | Gravity.END;
            splp.rightMargin = dp(16); splp.bottomMargin = dp(196);
            sniffPill.setLayoutParams(splp);
            sniffPill.setVisibility(View.GONE);
            pressAnim(sniffPill);
            sniffPill.setOnClickListener(v -> showSniffedList());
            root.addView(sniffPill);

            // Sidebar scrim + panel
            sidebarScrim = new FrameLayout(this);
            sidebarScrim.setBackgroundColor(0x8005070D);
            sidebarScrim.setVisibility(View.GONE);
            sidebarScrim.setOnClickListener(v -> closeSidebar());
            sidebarPanel = new LinearLayout(this);
            sidebarPanel.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{0xD9141824, 0xCC0B0D14, 0xD9160A12});
            float sr = dp(28);
            bg.setCornerRadii(new float[]{0,0, sr,sr, sr,sr, 0,0});
            bg.setStroke(dp(1), 0x59FFFFFF);
            sidebarPanel.setBackground(bg);
            sidebarPanel.setPadding(dp(16), dp(20), dp(16), dp(16));
            sidebarPanel.setOnClickListener(v -> {});
            FrameLayout.LayoutParams panLp = new FrameLayout.LayoutParams(dp(322), -1);
            panLp.gravity = Gravity.START;
            sidebarPanel.setLayoutParams(panLp);
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(sidebarPanel, new FrameLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams scLp = new FrameLayout.LayoutParams(dp(322), -1);
            scLp.gravity = Gravity.START;
            scroll.setLayoutParams(scLp);
            scroll.setOnClickListener(v -> {});
            // iOS frosted blur: asli BlurView panel ke peeche — see-through clear nahi,
            // smoked frosted glass. Sirf sidebar khula ho tab blur chalta hai (perf safe).
            sidebarBlur = new BlurView(this);
            final float sbr = dp(28);
            sidebarBlur.setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View view, Outline o) {
                    o.setRoundRect(0, 0, view.getWidth() + dp(28), view.getHeight(), sbr);
                }
            });
            sidebarBlur.setClipToOutline(true);
            if (Build.VERSION.SDK_INT >= 31) {
                sidebarBlur.setupWith(root, new RenderEffectBlur())
                        .setBlurRadius(25f).setOverlayColor(0xB30B0D14).setBlurAutoUpdate(false);
            } else {
                sidebarBlur.setupWith(root, new RenderScriptBlur(this))
                        .setBlurRadius(25f).setOverlayColor(0xB30B0D14).setBlurAutoUpdate(false);
            }
            sidebarBlur.setBlurEnabled(false);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(322), -1);
            blp.gravity = Gravity.START;
            sidebarBlur.setLayoutParams(blp);
            sidebarScrim.addView(sidebarBlur);
            sidebarScrim.addView(scroll);
            root.addView(sidebarScrim, new FrameLayout.LayoutParams(-1, -1));

            buildDownloadsOverlay(root);
        } catch (Exception ignored) {}
    }
    private LinearLayout sidebarRow(int icon, String label, String badge, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setBackgroundResource(R.drawable.bg_sidebar_row);
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(-1, -2);
        rlp2.topMargin = dp(7); row.setLayoutParams(rlp2);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
        row.addView(iv);
        TextView t = tv(label, 14.5f, 0xF2FFFFFF, false);
        t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
        tlp.leftMargin = dp(13); t.setLayoutParams(tlp);
        row.addView(t);
        if (badge != null) {
            TextView b = tv(badge, 11, 0xFFFFFFFF, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(roundBg(0xFF22C55E, 20));
            b.setPadding(dp(8), dp(2), dp(8), dp(2));
            if (label.equals("Downloads")) dlBadge = b;
            row.addView(b);
        }
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_forward);
        chev.setAlpha(0.35f);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(dp(16), dp(16));
        chlp.leftMargin = dp(6); chev.setLayoutParams(chlp);
        row.addView(chev);
        row.setMinimumHeight(dp(52));
        pressAnim(row);
        row.setOnClickListener(v -> { try { action.run(); } catch (Exception ignored) {} });
        return row;
    }
    private LinearLayout toggleRow(String label, String sub, boolean on, java.util.function.Consumer<Boolean> cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(6), dp(9));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView lt = tv(label, 14, 0xF2FFFFFF, false);
        lt.setMaxLines(1); lt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(lt);
        if (sub != null) { TextView st2 = tv(sub, 11, 0x99FFFFFF, false);
            st2.setMaxLines(1); st2.setEllipsize(android.text.TextUtils.TruncateAt.END); mid.addView(st2); }
        row.addView(mid);
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(on); sw.setShowText(false);
        sw.setOnCheckedChangeListener((b, checked) -> {
            try { b.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
            try { cb.accept(checked); } catch (Exception ignored) {}
        });
        row.addView(sw);
        return row;
    }
private TextView sidebarSection(String label) {
        TextView h = tv(label, 10.5f, 0x8CFFFFFF, true);
        try { h.setLetterSpacing(0.18f); } catch (Exception ignored) {}
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(20); lp.leftMargin = dp(10); lp.bottomMargin = dp(2);
        h.setLayoutParams(lp);
        return h;
    }
    private View profileQuickChip(int icon, String label, Runnable action) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER);
        c.setBackgroundResource(R.drawable.bg_menu_tile);
        c.setPadding(dp(6), dp(11), dp(6), dp(10));
        ImageView iv = new ImageView(this); iv.setImageResource(icon);
        c.addView(iv, new LinearLayout.LayoutParams(dp(21), dp(21)));
        TextView t = tv(label, 10.5f, 0xE6FFFFFF, true);
        t.setGravity(Gravity.CENTER); t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(6); t.setLayoutParams(tlp); c.addView(t);
        pressAnim(c);
        c.setOnClickListener(v -> { try { action.run(); } catch (Exception ignored) {} });
        return c;
    }
    private void buildSidebarContent() {
        if (sidebarPanel == null) return;
        sidebarPanel.removeAllViews();
        SoraProfileManager.Profile p = SoraProfileManager.get(this).active();
        // ---- Profile card (profile ke hisaab se sab) ----
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundResource(R.drawable.bg_menu_tile);
        head.setPadding(dp(14), dp(13), dp(12), dp(13));
        head.addView(avatarView(p, 52));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
        mlp.leftMargin = dp(12); mid.setLayoutParams(mlp);
        TextView pn = tv(p.name, 16, 0xFFFFFFFF, true);
        pn.setMaxLines(1); pn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(pn);
        int bmN = readList("bookmarks").size(), hiN = readList("history").size();
        mid.addView(tv(bmN + " bookmarks  •  " + hiN + " history", 11.5f, 0x99FFFFFF, false));
        head.addView(mid);
        ImageView editP = new ImageView(this);
        editP.setImageResource(R.drawable.ic_edit);
        editP.setContentDescription("Edit Profile");
        editP.setBackgroundResource(R.drawable.bg_glass_circle);
        editP.setPadding(dp(9), dp(9), dp(9), dp(9));
        pressAnim(editP);
        editP.setOnClickListener(v -> { closeSidebar(); showEditProfile(p); });
        head.addView(editP, new LinearLayout.LayoutParams(dp(40), dp(40)));
        sidebarPanel.addView(head);
        // Profile quick grid: 4 + 4
        Object[][] quick = {
            {R.drawable.ic_person, "Switch", (Runnable) () -> { closeSidebar(); showProfileSwitcher(); }},
            {R.drawable.ic_bookmark, "Bookmarks", (Runnable) () -> { closeSidebar(); showBookmarks(); }},
            {R.drawable.ic_history, "History", (Runnable) () -> { closeSidebar(); showHistory(); }},
            {R.drawable.ic_download, "Downloads", (Runnable) () -> { closeSidebar(); requireBio(this::showDownloads); }},
            {R.drawable.ic_note, "Notes", (Runnable) () -> { closeSidebar(); showNotes(); }},
            {R.drawable.ic_key, "Vault", (Runnable) () -> { closeSidebar(); openPasswordVault(); }},
            {R.drawable.ic_settings, "API Hub", (Runnable) () -> { closeSidebar(); new SoraApiHub(this).show(); }},
            {R.drawable.ic_workspace, "Workspaces", (Runnable) () -> { closeSidebar(); showWorkspaces(); }},
        };
        for (int r = 0; r < 2; r++) {
            LinearLayout qrow = new LinearLayout(this);
            qrow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
            qlp.topMargin = dp(8); qrow.setLayoutParams(qlp);
            for (int c = 0; c < 4; c++) {
                Object[] q = quick[r * 4 + c];
                View chip = profileQuickChip((Integer) q[0], (String) q[1], (Runnable) q[2]);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
                if (c > 0) clp.leftMargin = dp(8);
                chip.setLayoutParams(clp);
                qrow.addView(chip);
            }
            sidebarPanel.addView(qrow);
        }

        int active = SoraDownloadEngine.get(this).activeCount();
        // ---- BROWSE ----
        sidebarPanel.addView(sidebarSection("BROWSE"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_add, "New Tab", null,
                () -> { closeSidebar(); newTab(false); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_incognito, "New Incognito Tab", null,
                () -> { closeSidebar(); requireBio(() -> newTab(true)); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_download, "Downloads",
                active > 0 ? String.valueOf(active) : null,
                () -> { closeSidebar(); requireBio(this::showDownloads); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_bookmark, "Bookmarks",
                bmN > 0 ? String.valueOf(bmN) : null,
                () -> { closeSidebar(); showBookmarks(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_history, "History",
                hiN > 0 ? String.valueOf(hiN) : null,
                () -> { closeSidebar(); showHistory(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_book, "Reading List",
                unreadReadingCount() > 0 ? String.valueOf(unreadReadingCount()) : null,
                () -> { closeSidebar(); showReadingList(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_archive, "Archived Tabs",
                archivedCount() > 0 ? String.valueOf(archivedCount()) : null,
                () -> { closeSidebar(); showArchivedTabs(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_workspace, "Workspaces", currentWorkspace(),
                () -> { closeSidebar(); showWorkspaces(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_split, "Split Screen", splitOn ? "ON" : null,
                () -> { closeSidebar(); toggleSplit(); }));

        // ---- SORA AI ----
        sidebarPanel.addView(sidebarSection("SORA AI"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_sparkle, "Ask Sora AI", null,
                () -> { closeSidebar(); showAiSheet(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_voice, "Voice Mode", null,
                () -> { closeSidebar(); showVoiceModeFromPage(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_compare, "Compare Tabs AI", null,
                () -> { closeSidebar(); showCompareTabs(null); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_study, "Study Flashcards", null,
                () -> { closeSidebar(); showStudyFromPage(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_lens, "Sora Lens / QR", null,
                () -> { closeSidebar(); showLens(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_command, "Commands", null,
                () -> { closeSidebar(); showCommandPalette(""); }));

        // ---- PAGE TOOLS ----
        sidebarPanel.addView(sidebarSection("PAGE TOOLS"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_reader, "Reader Mode", null,
                () -> { closeSidebar(); toggleReader(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_reader, "Reader Studio", null,
                () -> { closeSidebar(); showReaderStudio(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_translate, "Translate Page", null,
                () -> { closeSidebar(); menuActionLabel("Translate Page"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_translate, "Bilingual Translator",
                bilingualOn ? bilingualLang : null,
                () -> { closeSidebar(); showBilingualSheet(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_audio, "Listen", null,
                () -> { closeSidebar(); menuActionLabel("Listen"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_find, "Find in Page", null,
                () -> { closeSidebar(); menuActionLabel("Find in Page"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_pdf, "Save as PDF", null,
                () -> { closeSidebar(); menuActionLabel("Save as PDF"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_offline, "Save Offline", null,
                () -> { closeSidebar(); menuActionLabel("Save Offline"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_offline, "Offline Pages", null,
                () -> { closeSidebar(); menuActionLabel("Offline Pages"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_shot, "Screenshot", null,
                () -> { closeSidebar(); showScreenshotSheet(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_zap, "Zap Element", null,
                () -> { closeSidebar(); startZap(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_add, "Install App (PWA)", null,
                () -> { closeSidebar(); installCurrentPwa(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_qr, "Share QR Code", null,
                () -> { closeSidebar(); menuActionLabel("Share QR Code"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_gauge, "Turbo Boost", null,
                () -> { closeSidebar(); menuActionLabel("Turbo Boost"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_refresh, "Reload Page", null,
                () -> { closeSidebar(); menuActionLabel("Reload Page"); }));

        // ---- MEDIA & STUDIO ----
        sidebarPanel.addView(sidebarSection("MEDIA & STUDIO"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_studio, "Sora Studio", null,
                () -> { closeSidebar(); try { startActivity(new Intent(this, SoraStudioActivity.class)); } catch (Exception e) { toast("Studio nahi khula"); } }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_eq, "Audio Booster & EQ", null,
                () -> { closeSidebar(); showAudioEq(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_sleep, "Sleep Timer",
                SoraV11.sleepRemainingMs() > 0 ? SoraV11.formatCountdown(SoraV11.sleepRemainingMs()) : null,
                () -> { closeSidebar(); showSleepTimerSheet(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_wifi, "Wi-Fi Drop (Phone - PC)",
                SoraWifiDropService.isRunning() ? "ON" : null,
                () -> { closeSidebar(); showWifiDrop(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_pulse, "Sora Pulse (RSS)", null,
                () -> { closeSidebar(); showPulse(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_rss, "Follow Feed", null,
                () -> { closeSidebar(); menuActionLabel("Follow Feed"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_watch, "Page Watcher", null,
                () -> { closeSidebar(); showPageWatcher(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_watch, "Watch This Page", null,
                () -> { closeSidebar(); menuActionLabel("Watch Page"); }));

        // ---- PRIVACY & DATA ----
        sidebarPanel.addView(sidebarSection("PRIVACY & DATA"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_chart, "Privacy Report", null,
                () -> { closeSidebar(); SoraV14.showPrivacyReport(this); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_key, "Password Vault", null,
                () -> { closeSidebar(); openPasswordVault(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_form, "Addresses & Forms", null,
                () -> { closeSidebar(); SoraV13.showFormSheet(this); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_settings, "API Hub (36 Keys)", null,
                () -> { closeSidebar(); new SoraApiHub(this).show(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_note, "Sora Notes", null,
                () -> { closeSidebar(); showNotes(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_backup, "Backup & Data", null,
                () -> { closeSidebar(); showBackup(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_focus, "Focus Guard", null,
                () -> { closeSidebar(); showFocusGuard(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_fire, "Fire Wipe", null,
                () -> { closeSidebar(); confirmFireWipe(); }));

        // ---- APPEARANCE & PERFORMANCE ----
        sidebarPanel.addView(sidebarSection("APPEARANCE & PERFORMANCE"));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_theme, "Theme Studio", null,
                () -> { closeSidebar(); showThemeStudio(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_wallpaper, "Wallpaper", null,
                () -> { closeSidebar(); menuActionLabel("Wallpaper"); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_dock, "Customize Bottom Bar", null,
                () -> { closeSidebar(); showDockCustomizer(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_booster, "Sora Boosters", null,
                () -> { closeSidebar(); showBoosters(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_desktop, "User-Agent",
                uaLabel(prefs.getString("ua_mode", "mobile")),
                () -> { closeSidebar(); showUaSwitcher(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_bolt, "Hyper-Load",
                prefs.getBoolean("hyperload", true) ? "ON" : null,
                () -> { closeSidebar(); showHyperLoadSheet(); }));
        sidebarPanel.addView(sidebarRow(R.drawable.ic_health, "Diagnostics", null,
                () -> { closeSidebar(); showDiagnostics(); }));
        if (prefs.getBoolean("devtools", false))
            sidebarPanel.addView(sidebarRow(R.drawable.ic_devtools, "DevTools Lite", null,
                    () -> { closeSidebar(); showDevTools(); }));

        // ---- QUICK TOGGLES ----
        sidebarPanel.addView(sidebarSection("QUICK TOGGLES"));
        SoraAdBlocker ab = SoraAdBlocker.get(this);
        sidebarPanel.addView(toggleRow("Ad Blocker", ab.blockedCount() + " blocked", ab.isEnabled(), on -> {
            ab.setEnabled(on); updatePrivacyPill();
            toast(on ? "Ad blocker On" : "Ad blocker Band");
            if (!onHome && webView != null) webView.reload();
        }));
        sidebarPanel.addView(toggleRow("Force Dark Mode", null, forceDark, on -> {
            if (on != forceDark) toggleForceDark();
        }));
        sidebarPanel.addView(toggleRow("Desktop Site", null, desktopMode, on -> {
            desktopMode = on;
            prefs.edit().putString("ua_mode", on ? "windows" : "mobile").apply();
            applyUaToAll();
            if (webView != null && !onHome) webView.reload();
            toast(on ? "Desktop site On" : "Desktop site Off");
        }));
        sidebarPanel.addView(toggleRow("Auto-Hide Bars on Scroll", null,
                prefs.getBoolean("auto_hide_bars", true), on -> {
                    prefs.edit().putBoolean("auto_hide_bars", on).apply();
                    if (!on) showBars(true);
                    toast(on ? "Auto-hide bars On" : "Auto-hide bars Band");
                }));
        sidebarPanel.addView(toggleRow("Data Saver Mode", "Fonts/autoplay band, data bachega",
                prefs.getBoolean("data_saver", false), on -> setDataSaver(on)));
        sidebarPanel.addView(toggleRow("Background Audio Play", null, SoraWebView.backgroundPlay, on -> {
            SoraWebView.backgroundPlay = on;
            prefs.edit().putBoolean("bg_play", on).apply();
            toast(on ? "Background play On" : "Background play Off");
        }));

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(20)));
        sidebarPanel.addView(spacer);
        sidebarPanel.addView(sidebarRow(R.drawable.ic_settings, "Settings", null,
                () -> { closeSidebar(); showSettings(); }));
        TextView foot = tv(p.name + "  •  Sora v15.0", 11, 0x80FFFFFF, false);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.leftMargin = dp(10); flp.topMargin = dp(10); flp.bottomMargin = dp(8);
        foot.setLayoutParams(flp);
        sidebarPanel.addView(foot);
    }
    private void refreshDlBadge() {
        try {
            if (dlBadge != null) {
                int n = SoraDownloadEngine.get(this).activeCount();
                dlBadge.setText(String.valueOf(n));
                dlBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
            }
        } catch (Exception ignored) {}
    }
    private void openSidebar() {
        try {
            buildSidebarContent();
            sidebarScrim.setVisibility(View.VISIBLE);
            sidebarScrim.setAlpha(0f);
            sidebarScrim.animate().alpha(1f).setDuration(220).start();
            if (sidebarBlur != null) { sidebarBlur.setBlurEnabled(true); sidebarBlur.setBlurAutoUpdate(true); }
            View panel = ((FrameLayout) sidebarScrim).getChildAt(1);
            panel.setTranslationX(-dp(322));
            if (sidebarBlur != null) {
                sidebarBlur.setTranslationX(-dp(322));
                sidebarBlur.animate().translationX(0).setDuration(300)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            }
            panel.animate().translationX(0).setDuration(300)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            try { sidebarScrim.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }
    private void closeSidebar() {
        try {
            if (sidebarScrim == null || sidebarScrim.getVisibility() != View.VISIBLE) return;
            View panel = ((FrameLayout) sidebarScrim).getChildAt(1);
            if (sidebarBlur != null) sidebarBlur.animate().translationX(-dp(322)).setDuration(240)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).start();
            panel.animate().translationX(-dp(322)).setDuration(240)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).start();
            sidebarScrim.animate().alpha(0f).setDuration(240)
                    .withEndAction(() -> { sidebarScrim.setVisibility(View.GONE);
                    if (sidebarBlur != null) { sidebarBlur.setBlurAutoUpdate(false); sidebarBlur.setBlurEnabled(false); } }).start();
        } catch (Exception ignored) { if (sidebarScrim != null) sidebarScrim.setVisibility(View.GONE); }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        try {
            if (intent != null && intent.getBooleanExtra("open_downloads", false)) showDownloads();
            else if (handleSoraAction(intent)) { /* widget/shortcut action */ }
            else if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null)
                openUrl(intent.getDataString());
        } catch (Exception ignored) {}
    }

    // ---------- Pro Downloads screen ----------
    private EditText dlUrlInput;
    private TextView dlAnalyzeBtn;
    private ProgressBar dlSpinner;
    private LinearLayout dlFilters;
    private void buildDownloadsOverlay(FrameLayout root) {
        downloadsOverlay = new FrameLayout(this);
        downloadsOverlay.setBackgroundColor(0xF20B0D14);
        downloadsOverlay.setVisibility(View.GONE);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(18), dp(16), dp(14));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("Downloads", 22, 0xFFFFFFFF, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(title);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        close.setPadding(dp(9), dp(9), dp(9), dp(9));
        close.setBackgroundResource(R.drawable.bg_glass_circle);
        pressAnim(close);
        close.setOnClickListener(v -> downloadsOverlay.setVisibility(View.GONE));
        head.addView(close);
        col.addView(head);

        // Paste link card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_menu_tile);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(14); card.setLayoutParams(clp);
        card.addView(tv("Paste Link & Download", 14.5f, 0xFFFFFFFF, true));
        card.addView(tv("Video ya file ka link kisi bhi website se paste karo", 11.5f, 0x99FFFFFF, false));
        LinearLayout urlRow = new LinearLayout(this);
        urlRow.setOrientation(LinearLayout.HORIZONTAL); urlRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams urlp = new LinearLayout.LayoutParams(-1, -2);
        urlp.topMargin = dp(10); urlRow.setLayoutParams(urlp);
        dlUrlInput = new EditText(this);
        dlUrlInput.setHint("Paste video or file link from any website...");
        dlUrlInput.setHintTextColor(0x80FFFFFF); dlUrlInput.setTextColor(0xFFFFFFFF);
        dlUrlInput.setTextSize(13.5f); dlUrlInput.setSingleLine(true);
        dlUrlInput.setBackgroundResource(R.drawable.bg_input);
        dlUrlInput.setPadding(dp(13), dp(12), dp(13), dp(12));
        dlUrlInput.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        urlRow.addView(dlUrlInput);
        ImageView paste = new ImageView(this);
        paste.setImageResource(R.drawable.ic_paste);
        LinearLayout.LayoutParams palp = new LinearLayout.LayoutParams(dp(46), dp(46));
        palp.leftMargin = dp(8); paste.setLayoutParams(palp);
        paste.setPadding(dp(11), dp(11), dp(11), dp(11));
        paste.setBackgroundResource(R.drawable.bg_glass_circle);
        pressAnim(paste);
        paste.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                    if (t != null && t.length() > 0) { dlUrlInput.setText(t.toString().trim()); toast("Link paste ho gaya"); return; }
                }
                toast("Clipboard khaali hai");
            } catch (Exception ignored) { toast("Paste nahi ho paya"); }
        });
        urlRow.addView(paste);
        card.addView(urlRow);
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL); btnRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(-1, -2);
        brlp.topMargin = dp(12); btnRow.setLayoutParams(brlp);
        dlSpinner = new ProgressBar(this);
        dlSpinner.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
        dlSpinner.setVisibility(View.GONE);
        btnRow.addView(dlSpinner);
        dlAnalyzeBtn = tv("Analyze & Download", 14.5f, 0xFFFFFFFF, true);
        dlAnalyzeBtn.setGravity(Gravity.CENTER);
        dlAnalyzeBtn.setBackgroundResource(R.drawable.bg_glass_pill_button);
        dlAnalyzeBtn.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(0, -2, 1);
        ablp.leftMargin = dp(8); dlAnalyzeBtn.setLayoutParams(ablp);
        pressAnim(dlAnalyzeBtn);
        dlAnalyzeBtn.setOnClickListener(v -> analyzePasteLink());
        btnRow.addView(dlAnalyzeBtn);
        card.addView(btnRow);
        col.addView(card);

        // Filters
        dlFilters = new LinearLayout(this);
        dlFilters.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(14); dlFilters.setLayoutParams(flp);
        for (String f : new String[]{"All", "Videos", "Files", "Active"}) {
            TextView chip = tv(f, 12.5f, 0xFFFFFFFF, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(6), dp(9), dp(6), dp(9));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(0, -2, 1);
            chipLp.rightMargin = dp(8); chip.setLayoutParams(chipLp);
            chip.setTag(f);
            pressAnim(chip);
            chip.setOnClickListener(v -> { dlFilter = f; renderDownloads(); });
            dlFilters.addView(chip);
        }
        col.addView(dlFilters);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, 0, 1);
        sclp.topMargin = dp(10); scroll.setLayoutParams(sclp);
        downloadsList = new LinearLayout(this);
        downloadsList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(downloadsList, new FrameLayout.LayoutParams(-1, -2));
        col.addView(scroll);
        downloadsOverlay.addView(col, new FrameLayout.LayoutParams(-1, -1));
        root.addView(downloadsOverlay, new FrameLayout.LayoutParams(-1, -1));
    }
    private void openDownloads() {
        try {
            if (downloadsOverlay == null) return;
            downloadsOverlay.setVisibility(View.VISIBLE);
            downloadsOverlay.bringToFront();
            downloadsOverlay.setAlpha(0f);
            downloadsOverlay.animate().alpha(1f).setDuration(220).start();
            renderDownloads();
        } catch (Exception ignored) {}
    }
    private boolean isAudioItem(SoraDownloadEngine.Item it) {
        return (it.mime != null && it.mime.startsWith("audio/"))
                || it.name.toLowerCase(Locale.US).matches(".*\\.(mp3|m4a|aac|ogg|wav|flac)$");
    }
    private boolean isMediaItem(SoraDownloadEngine.Item it) { return isVideoItem(it) || isAudioItem(it); }
    private boolean isVideoItem(SoraDownloadEngine.Item it) {
        return it.hls || (it.mime != null && it.mime.startsWith("video/"))
                || it.name.toLowerCase(Locale.US).matches(".*\\.(mp4|mkv|webm|mov|ts)$");
    }
    private void renderDownloads() {
        try {
            if (downloadsList == null) return;
            for (int i = 0; i < dlFilters.getChildCount(); i++) {
                View chip = dlFilters.getChildAt(i);
                boolean sel = dlFilter.equals(chip.getTag());
                chip.setBackgroundResource(sel ? R.drawable.bg_glass_pill_button : R.drawable.bg_button_ghost);
                chip.setAlpha(sel ? 1f : 0.65f);
            }
            downloadsList.removeAllViews();
            List<SoraDownloadEngine.Item> all = SoraDownloadEngine.get(this).items();
            int shown = 0;
            for (SoraDownloadEngine.Item it : all) {
                if (dlFilter.equals("Videos") && !isVideoItem(it)) continue;
                if (dlFilter.equals("Files") && isVideoItem(it)) continue;
                if (dlFilter.equals("Active") && it.status != SoraDownloadEngine.ST_ACTIVE
                        && it.status != SoraDownloadEngine.ST_PAUSED) continue;
                downloadsList.addView(downloadCard(it));
                shown++;
            }
            if (shown == 0) {
                TextView empty = tv("Abhi yahan kuch nahi hai.\nUpar link paste karke pehla download shuru karo.",
                        13.5f, 0x99FFFFFF, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(20), dp(36), dp(20), dp(20));
                downloadsList.addView(empty);
            }
        } catch (Exception ignored) {}
    }
    private TextView smallBtn(String label, int icon, Runnable action) {
        TextView b = tv(label, 11.5f, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(R.drawable.bg_button_ghost);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(7); lp.topMargin = dp(10); b.setLayoutParams(lp);
        pressAnim(b);
        b.setOnClickListener(v -> { try { action.run(); } catch (Exception ignored) {} });
        return b;
    }
    private View downloadCard(SoraDownloadEngine.Item it) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_menu_tile);
        card.setPadding(dp(13), dp(12), dp(13), dp(12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10); card.setLayoutParams(clp);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL); top.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout thumb = new FrameLayout(this);
        thumb.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52)));
        thumb.setBackground(roundBg(0xFF161A26, 12));
        ImageView iv = new ImageView(this);
        iv.setImageResource(isVideoItem(it) ? R.drawable.ic_video : R.drawable.ic_file);
        iv.setPadding(dp(13), dp(13), dp(13), dp(13));
        thumb.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        top.addView(thumb);
        if (it.status == SoraDownloadEngine.ST_DONE && isVideoItem(it) && it.uri != null && !it.uri.isEmpty()) {
            io.execute(() -> {
                try {
                    android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
                    mmr.setDataSource(this, Uri.parse(it.uri));
                    Bitmap bmp = mmr.getFrameAtTime(1000000);
                    mmr.release();
                    if (bmp != null) runOnUiThread(() -> {
                        iv.setPadding(0, 0, 0, 0);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        iv.setImageBitmap(bmp);
                    });
                } catch (Exception ignored) {}
            });
        }
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
        mlp.leftMargin = dp(12); mid.setLayoutParams(mlp);
        TextView name = tv(it.name, 13.5f, 0xFFFFFFFF, true);
        name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(name);
        String date = new java.text.SimpleDateFormat("d MMM, h:mm a", Locale.US)
                .format(new java.util.Date(it.date));
        String status;
        switch (it.status) {
            case SoraDownloadEngine.ST_ACTIVE:
                status = it.hls && it.segTotal > 0
                        ? "Segment " + it.segDone + " / " + it.segTotal + " • " + SoraDownloadEngine.fmtSize(it.done)
                          + SoraDownloadEngine.fmtSpeed(it.speed)
                        : SoraDownloadEngine.fmtSize(it.done) + " / " + SoraDownloadEngine.fmtSize(it.total)
                          + SoraDownloadEngine.fmtSpeed(it.speed);
                break;
            case SoraDownloadEngine.ST_PAUSED: status = "Paused • " + SoraDownloadEngine.fmtSize(it.done); break;
            case SoraDownloadEngine.ST_DONE: status = "Done • " + SoraDownloadEngine.fmtSize(Math.max(it.done, it.total)) + " • " + date; break;
            case SoraDownloadEngine.ST_CANCELLED: status = "Cancelled"; break;
            default: status = it.error != null && !it.error.isEmpty() ? it.error : "Fail ho gaya";
        }
        mid.addView(tv(status, 11.5f,
                it.status == SoraDownloadEngine.ST_FAILED ? 0xFFFCA5A5 : 0xB3FFFFFF, false));
        top.addView(mid);
        card.addView(top);
        if (it.status == SoraDownloadEngine.ST_ACTIVE || it.status == SoraDownloadEngine.ST_PAUSED) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            int pct = it.hls && it.segTotal > 0 ? it.segDone * 100 / it.segTotal
                    : it.total > 0 ? (int) Math.min(100, it.done * 100 / it.total) : 0;
            pb.setProgress(pct);
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF22D3EE));
            LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(-1, dp(5));
            pblp.topMargin = dp(10); pb.setLayoutParams(pblp);
            card.addView(pb);
            TextView pctTv = tv(pct + "%", 11, 0xFF67E8F9, true);
            LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(-1, -2);
            ptlp.topMargin = dp(4); pctTv.setLayoutParams(ptlp);
            card.addView(pctTv);
        }
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        SoraDownloadEngine eng = SoraDownloadEngine.get(this);
        if (it.status == SoraDownloadEngine.ST_ACTIVE)
            actions.addView(smallBtn("Pause", R.drawable.ic_pause, () -> { eng.pause(it); renderDownloads(); }));
        if (it.status == SoraDownloadEngine.ST_PAUSED)
            actions.addView(smallBtn("Resume", R.drawable.ic_play, () -> { eng.resume(it); renderDownloads(); }));
        if (it.status == SoraDownloadEngine.ST_FAILED || it.status == SoraDownloadEngine.ST_CANCELLED)
            actions.addView(smallBtn("Retry", R.drawable.ic_refresh, () -> { eng.retry(it); renderDownloads(); }));
        if (it.status == SoraDownloadEngine.ST_ACTIVE || it.status == SoraDownloadEngine.ST_PAUSED)
            actions.addView(smallBtn("Cancel", R.drawable.ic_close, () -> { eng.cancel(it); renderDownloads(); }));
        if (it.status == SoraDownloadEngine.ST_DONE) {
            actions.addView(smallBtn(isMediaItem(it) ? "Play" : "Open", R.drawable.ic_play, () -> openDownloaded(it, false)));
            actions.addView(smallBtn("Share", R.drawable.ic_share, () -> openDownloaded(it, true)));
        }
        actions.addView(smallBtn("Copy Link", R.drawable.ic_copy, () -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Sora link", it.url));
                toast("Link copy ho gaya");
            } catch (Exception ignored) {}
        }));
        actions.addView(smallBtn("Delete", R.drawable.ic_delete, () -> {
            eng.delete(it); renderDownloads(); toast("Download delete ho gaya");
        }));
        card.addView(actions);
        return card;
    }
    private void openDownloaded(SoraDownloadEngine.Item it, boolean share) {
        try {
            Uri uri = Uri.parse(it.uri);
            if (!share && isPdfItem(it)) {
                if ("file".equals(uri.getScheme()))
                    uri = SoraFileProvider.uriFor(new java.io.File(uri.getPath()));
                Intent pi = new Intent(this, SoraPdfReaderActivity.class);
                pi.putExtra("uri", uri.toString());
                pi.putExtra("title", it.name);
                pi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(pi);
                return;
            }
            if (!share && isMediaItem(it)) {
                if ("file".equals(uri.getScheme()))
                    uri = SoraFileProvider.uriFor(new java.io.File(uri.getPath()));
                Intent pi = new Intent(this, SoraMediaPlayerActivity.class);
                pi.setData(uri);
                pi.putExtra("name", it.name);
                pi.putExtra("mime", it.mime != null ? it.mime : "");
                pi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(pi);
                return;
            }
            if ("file".equals(uri.getScheme()))
                uri = SoraFileProvider.uriFor(new java.io.File(uri.getPath()));
            String mime = it.mime != null && !it.mime.isEmpty() ? it.mime : "*/*";
            Intent i = share
                    ? new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    : new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(share ? Intent.createChooser(i, "Share file") : i);
        } catch (Exception e) { toast("Koi app nahi mili file kholne ke liye"); }
    }

    // ---------- Analyze + webpage resolver ----------
    private void analyzePasteLink() {
        String url = dlUrlInput.getText().toString().trim();
        if (url.isEmpty()) { toast("Pehle link paste karo"); return; }
        // v15: pasted link khud video file hai to wahi exact video — page resolver nahi.
        if (isStreamUrl(url) || url.toLowerCase(Locale.US).split("\\?")[0].matches(".*\\.(mkv|mp3|m4a|ts)$")) {
            openDownloads(); startResolved(url, currentUrl); return;
        }
        dlSpinner.setVisibility(View.VISIBLE);
        dlAnalyzeBtn.setText("Analyze ho raha hai...");
        dlAnalyzeBtn.setEnabled(false);
        SoraDownloadEngine.get(this).analyze(url, currentUrl, (kind, finalUrl, mime, size, name, error) -> {
            dlSpinner.setVisibility(View.GONE);
            dlAnalyzeBtn.setText("Analyze & Download");
            dlAnalyzeBtn.setEnabled(true);
            try {
                if ("error".equals(kind)) { toast(error); return; }
                if ("hls".equals(kind)) { pickHlsQuality(finalUrl, name, currentUrl); return; }
                if ("direct".equals(kind)) {
                    SoraDownloadEngine.get(this).start(finalUrl, name, mime, currentUrl, null, null);
                    toast("Download shuru: " + name);
                    dlFilter = "Active"; renderDownloads();
                    return;
                }
                resolveWebpageVideo(finalUrl, url);
            } catch (Exception e) { toast("Analyze nahi ho paya"); }
        });
    }
    private void pickHlsQuality(String url, String name, String referer) {
        SoraDownloadEngine.get(this).hlsVariants(url, referer, variants -> {
            if (variants == null || variants.size() <= 1) {
                SoraDownloadEngine.get(this).start(url, name, "application/vnd.apple.mpegurl", referer, null, null);
                toast("Video download shuru");
                dlFilter = "Active"; renderDownloads();
                return;
            }
            String[] labels = new String[variants.size()];
            for (int i = 0; i < variants.size(); i++) labels[i] = variants.get(i)[0];
            showSimple("Quality chuno", "Video kis quality me download karun?", labels, which -> {
                SoraDownloadEngine.get(this).start(variants.get(which)[1], name,
                        "application/vnd.apple.mpegurl", referer, null, null);
                toast("Video download shuru — " + labels[which]);
                dlFilter = "Active"; renderDownloads();
            });
        });
    }
/** v15: webpage resolver — og:video / JSON-LD / main (sabse bada, playing)
     *  video ko top rank, ad/promo/network wale neeche. Multiple mile to
     *  thumbnail+size wali choice sheet — galat video kabhi auto nahi. */
    private void resolveWebpageVideo(String pageUrl, String pastedUrl) {
        toast("Page ka main video dhund raha hoon...");
        dlSpinner.setVisibility(View.VISIBLE);
        final java.util.LinkedHashMap<String, StreamCand> found = new java.util.LinkedHashMap<>();
        final String[] pageTitle = {""};
        final WebView hidden = new WebView(this);
        hidden.setLayoutParams(new FrameLayout.LayoutParams(dp(1), dp(1)));
        hidden.setVisibility(View.INVISIBLE);
        WebSettings ws = hidden.getSettings();
        ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ((FrameLayout) findViewById(R.id.root)).addView(hidden);
        final boolean[] done = {false};
        Runnable finish = () -> {
            if (done[0]) return; done[0] = true;
            try { hidden.stopLoading(); ((ViewGroup) hidden.getParent()).removeView(hidden); hidden.destroy(); }
            catch (Exception ignored) {}
            List<StreamCand> cands = rankStreams(new ArrayList<>(found.values()), pageUrl, pastedUrl, pageTitle[0]);
            if (cands.isEmpty()) {
                dlSpinner.setVisibility(View.GONE);
                showSimple("Video nahi mila",
                        "Protected/DRM stream or no direct video found on this link.\n\nPage Sora me khol ke video chalao — download pill khud aa jayega.",
                        new String[]{"Open Page in Sora"}, which -> {
                            downloadsOverlay.setVisibility(View.GONE); openUrl(pageUrl);
                        });
                return;
            }
            probeStreamSizes(cands, () -> {
                dlSpinner.setVisibility(View.GONE);
                if (cands.size() == 1) { startResolved(cands.get(0).url, pageUrl); return; }
                showStreamChoice(cands, pageUrl, pageTitle[0]);
            });
        };
        hidden.setWebViewClient(new WebViewClient() {
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                try {
                    String u = req.getUrl().toString();
                    if (isStreamUrl(u)) addCand(found, new StreamCand(u, "network"));
                } catch (Exception ignored) {}
                return null;
            }
            public void onPageFinished(WebView v, String url) {
                String js = "(function(){var out=[];var vids=[].slice.call(document.querySelectorAll('video'));"
                    + "var main=null,ma=0;vids.forEach(function(e){var r=e.getBoundingClientRect();var a=r.width*r.height;"
                    + "if(a>ma){ma=a;main=e}});"
                    + "function push(u,src,e){if(!u)return;var o={u:u,src:src};"
                    + "if(e){o.w=e.videoWidth||e.clientWidth||0;o.h=e.videoHeight||e.clientHeight||0;"
                    + "o.dur=isFinite(e.duration)?e.duration:-1;o.poster=e.poster||'';"
                    + "o.playing=!e.paused&&!e.ended;var r=e.getBoundingClientRect();o.area=r.width*r.height}out.push(o)}"
                    + "document.querySelectorAll('meta[property=\"og:video\"],meta[property=\"og:video:url\"],meta[property=\"og:video:secure_url\"]').forEach(function(m){push(m.content,'og',main)});"
                    + "document.querySelectorAll('script[type=\"application/ld+json\"]').forEach(function(sc){"
                    + "try{var j=JSON.parse(sc.textContent);var arr=Array.isArray(j)?j:[j];"
                    + "arr.forEach(function(x){var c=x&&(x.contentUrl||(x.video&&x.video.contentUrl));if(c)push(c,'ld',main)})}catch(e){}});"
                    + "if(main)push(main.currentSrc||main.src,'main',main);"
                    + "vids.forEach(function(e){push(e.currentSrc||e.src,'video',e);"
                    + "e.querySelectorAll('source').forEach(function(so){push(so.src,'source',e)})});"
                    + "var og=document.querySelector('meta[property=\"og:title\"]');"
                    + "return JSON.stringify({title:(og&&og.content)||document.title||'',items:out})})()";
                v.evaluateJavascript(js, val -> {
                    try {
                        Object parsed = new org.json.JSONTokener(val == null ? "null" : val).nextValue();
                        if (parsed instanceof String) {
                            JSONObject root = new JSONObject((String) parsed);
                            pageTitle[0] = root.optString("title", "");
                            JSONArray items = root.optJSONArray("items");
                            if (items != null) for (int i = 0; i < items.length(); i++) {
                                JSONObject o = items.getJSONObject(i);
                                String u = o.optString("u", "");
                                if (!isStreamUrl(u)) continue;
                                StreamCand c = new StreamCand(u, o.optString("src", "video"));
                                c.w = o.optInt("w"); c.h = o.optInt("h");
                                c.dur = o.optDouble("dur", -1); c.area = o.optDouble("area", 0);
                                c.poster = o.optString("poster", ""); c.playing = o.optBoolean("playing");
                                addCand(found, c);
                            }
                        }
                    } catch (Exception ignored) {}
                    glassHandler.postDelayed(finish, 2500);
                });
            }
        });
        try { hidden.loadUrl(pageUrl); } catch (Exception e) { finish.run(); return; }
        glassHandler.postDelayed(finish, 12000);
    }
    /** Same URL dobara aaye to behtar source/metadata rakho (og > network). */
    private void addCand(java.util.Map<String, StreamCand> map, StreamCand c) {
        try {
            String key = c.url.split("#")[0];
            StreamCand old = map.get(key);
            if (old == null) { map.put(key, c); return; }
            if (sourceRank(c.source) > sourceRank(old.source)) {
                if (c.poster.isEmpty()) c.poster = old.poster;
                map.put(key, c);
            } else {
                if (old.poster.isEmpty()) old.poster = c.poster;
                if (old.dur < 0) old.dur = c.dur;
                if (old.w == 0) { old.w = c.w; old.h = c.h; }
                old.playing = old.playing || c.playing;
                old.area = Math.max(old.area, c.area);
            }
        } catch (Exception ignored) {}
    }
    private int sourceRank(String src) {
        if ("og".equals(src)) return 100;
        if ("ld".equals(src)) return 95;
        if ("main".equals(src)) return 90;
        if ("video".equals(src)) return 60;
        if ("source".equals(src)) return 55;
        return 10; // network intercept — sabse kam bharosa
    }
    private java.util.Set<String> urlTokens(String text) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (text == null) return out;
        for (String t : text.toLowerCase(Locale.US).split("[^a-z0-9]+"))
            if (t.length() >= 4 && !t.equals("http") && !t.equals("https") && !t.equals("www")
                    && !t.equals("video") && !t.equals("watch") && !t.equals("page")) out.add(t);
        return out;
    }
    /** Rank: source + playing + bada area/duration + pasted-link/title token match.
     *  Ad/promo/banner/tiny-duration penalize. Sorted desc. */
    private List<StreamCand> rankStreams(List<StreamCand> in, String pageUrl, String pastedUrl, String pageTitle) {
        java.util.Set<String> want = urlTokens((pastedUrl == null ? "" : pastedUrl) + " " + (pageTitle == null ? "" : pageTitle));
        double maxArea = 1;
        for (StreamCand c : in) maxArea = Math.max(maxArea, c.area);
        for (StreamCand c : in) {
            int sc = sourceRank(c.source);
            if (c.playing) sc += 45;
            sc += (int) (30 * (c.area / maxArea));
            if (c.dur >= 120) sc += 25; else if (c.dur >= 60) sc += 18;
            else if (c.dur >= 30) sc += 8;
            else if (c.dur > 0 && c.dur < 20) sc -= 45; // chhota = aksar ad
            if (c.w >= 1280) sc += 14; else if (c.w >= 640) sc += 9;
            else if (c.w > 0 && c.w < 320) sc -= 18;
            String low = c.url.toLowerCase(Locale.US);
            for (String t : want) if (low.contains(t)) sc += 12;
            if (low.matches(".*(ad[sx]?[-_/]|banner|promo|preroll|pre-roll|vast|sponsor|300x250|728x90).*")) sc -= 60;
            if (low.contains(".m3u8")) sc += 4;
            c.score = sc;
        }
        in.sort((a, b) -> Integer.compare(b.score, a.score));
        return in.size() > 10 ? new ArrayList<>(in.subList(0, 10)) : in;
    }
    /** Top candidates ka size HEAD/ranged-GET se (background), phir UI callback. */
    private void probeStreamSizes(List<StreamCand> cands, Runnable doneUi) {
        io.execute(() -> {
            for (StreamCand c : cands) {
                HttpURLConnection con = null;
                try {
                    con = (HttpURLConnection) new URL(c.url).openConnection();
                    con.setConnectTimeout(6000); con.setReadTimeout(6000);
                    con.setInstanceFollowRedirects(true);
                    con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
                    con.setRequestProperty("Range", "bytes=0-1");
                    int code = con.getResponseCode();
                    String cr = con.getHeaderField("Content-Range");
                    if (cr != null && cr.contains("/"))
                        try { c.size = Long.parseLong(cr.substring(cr.lastIndexOf('/') + 1).trim()); } catch (Exception ignored) {}
                    if (c.size < 0 && code == 200) c.size = con.getContentLengthLong();
                } catch (Exception ignored) {
                } finally { if (con != null) try { con.disconnect(); } catch (Exception ignored) {} }
            }
            runOnUiThread(() -> { try { doneUi.run(); } catch (Exception ignored) {} });
        });
    }
    private String fmtSize(long bytes) {
        if (bytes <= 0) return "size unknown";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
    private String fmtDur(double sec) {
        if (sec <= 0) return "";
        int t = (int) sec;
        return t >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
                : String.format(Locale.US, "%d:%02d", t / 60, t % 60);
    }
    /** Choice sheet: thumbnail + title/source + format/duration/size. Top = Best match. */
    private void showStreamChoice(List<StreamCand> cands, String pageUrl, String pageTitle) {
        try {
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_ai_sheet);
            root.setPadding(dp(18), dp(10), dp(18), dp(16));
            View handle = new View(this);
            handle.setBackground(roundBg(0x66FFFFFF, 999));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(5));
            hlp.gravity = Gravity.CENTER_HORIZONTAL; hlp.bottomMargin = dp(12);
            handle.setLayoutParams(hlp); root.addView(handle);
            root.addView(tv("Kaunsa video download karun?", 18, 0xFFFFFFFF, true));
            TextView sub = tv((pageTitle != null && !pageTitle.trim().isEmpty() ? pageTitle.trim() + "\n" : "")
                    + cands.size() + " video mile — page ka main video sabse upar hai. Sahi wala chuno.",
                    12, 0x99FFFFFF, false);
            sub.setMaxLines(3); sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(5); sub.setLayoutParams(slp); root.addView(sub);
            android.widget.ScrollView sc = new android.widget.ScrollView(this);
            sc.setVerticalScrollBarEnabled(false);
            LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
            sc.addView(list);
            LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, cands.size() > 5 ? dp(460) : -2);
            sclp.topMargin = dp(10); sc.setLayoutParams(sclp); root.addView(sc);
            for (int i = 0; i < cands.size(); i++) {
                final StreamCand c = cands.get(i); final boolean best = i == 0;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(10), dp(10), dp(12), dp(10));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp);
                FrameLayout thumb = new FrameLayout(this);
                thumb.setBackground(roundBg(0xFF141824, 14));
                ImageView tiv = new ImageView(this);
                tiv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                tiv.setImageResource(R.drawable.ic_video);
                tiv.setPadding(dp(18), dp(12), dp(18), dp(12));
                thumb.addView(tiv, new FrameLayout.LayoutParams(-1, -1));
                thumb.setClipToOutline(true);
                thumb.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14)); }
                });
                row.addView(thumb, new LinearLayout.LayoutParams(dp(76), dp(48)));
                if (c.poster != null && c.poster.startsWith("http")) {
                    final ImageView fiv = tiv;
                    io.execute(() -> {
                        try {
                            HttpURLConnection con = (HttpURLConnection) new URL(c.poster).openConnection();
                            con.setConnectTimeout(6000); con.setReadTimeout(6000);
                            try (InputStream in = con.getInputStream()) {
                                Bitmap bmp = BitmapFactory.decodeStream(in);
                                if (bmp != null) runOnUiThread(() -> { fiv.setPadding(0, 0, 0, 0); fiv.setImageBitmap(bmp); });
                            } finally { con.disconnect(); }
                        } catch (Exception ignored) {}
                    });
                }
                LinearLayout mid = new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
                mlp.leftMargin = dp(12); mid.setLayoutParams(mlp);
                String srcLabel = "og".equals(c.source) ? "Page ka main video"
                        : "ld".equals(c.source) ? "Page ka main video"
                        : "main".equals(c.source) ? "Sabse bada player video"
                        : "network".equals(c.source) ? "Page se mila stream" : "Page ka video";
                TextView tt = tv((best ? "Best match • " : "") + srcLabel, 13.5f,
                        best ? 0xFF4ADE80 : 0xFFFFFFFF, true);
                tt.setMaxLines(1); tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                mid.addView(tt);
                String low = c.url.toLowerCase(Locale.US);
                String fmt = low.contains(".m3u8") ? "HLS" : low.contains(".webm") ? "WebM" : "MP4";
                String meta = fmt + "  •  " + domainOf(c.url)
                        + (c.w > 0 ? "  •  " + c.w + "x" + c.h : "")
                        + (c.dur > 0 ? "  •  " + fmtDur(c.dur) : "")
                        + "  •  " + fmtSize(c.size)
                        + (c.playing ? "  •  Playing" : "");
                TextView mt = tv(meta, 11.5f, 0x99FFFFFF, false);
                mt.setMaxLines(2); mt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                mid.addView(mt);
                row.addView(mid);
                ImageView dl = new ImageView(this);
                dl.setImageResource(R.drawable.ic_download);
                dl.setBackgroundResource(R.drawable.bg_glass_circle);
                dl.setPadding(dp(9), dp(9), dp(9), dp(9));
                row.addView(dl, new LinearLayout.LayoutParams(dp(40), dp(40)));
                pressAnim(row);
                row.setOnClickListener(v -> { d.dismiss(); openDownloads(); startResolved(c.url, pageUrl); });
                list.addView(row);
            }
            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.55f);
            }
            if (!isFinishing() && !isDestroyed()) d.show();
        } catch (Exception e) { toast("Video list khul nahi payi"); }
    }
    private void startResolved(String url, String referer) {
        String cookies = null;
        try { cookies = CookieManager.getInstance().getCookie(url); } catch (Exception ignored) {}
        if (url.toLowerCase(Locale.US).split("\\?")[0].endsWith(".m3u8")) {
            pickHlsQuality(url, "Sora-Video-" + System.currentTimeMillis() % 100000 + ".ts", referer);
            return;
        }
        String lp = url.toLowerCase(Locale.US).split("\\?")[0];
        String mime = lp.endsWith(".webm") ? "video/webm" : lp.endsWith(".mkv") ? "video/x-matroska"
                : lp.endsWith(".mov") ? "video/quicktime" : lp.endsWith(".mp3") ? "audio/mpeg"
                : lp.endsWith(".m4a") ? "audio/mp4" : lp.endsWith(".ts") ? "video/mp2t" : "video/mp4";
        String name = URLUtil.guessFileName(url, null, mime);
        SoraDownloadEngine.get(this).start(url, name, mime, referer, cookies, null);
        toast("Video download shuru: " + name);
        dlFilter = "Active"; renderDownloads();
    }
    private boolean isStreamUrl(String u) {
        if (u == null) return false;
        String p = u.toLowerCase(Locale.US).split("\\?")[0];
        return p.endsWith(".mp4") || p.endsWith(".webm") || p.endsWith(".m3u8") || p.endsWith(".mov");
    }
    // ---------- In-browser video sniffer ----------
    private void sniffVideo(Tab tab, String url) {
        try {
            if (!isStreamUrl(url) || tab.incognito) return;
            if (tab.sniffed.size() >= 12) return;
            boolean added = tab.sniffed.add(url);
            if (added && tab == tabs.get(currentTab) && !onHome)
                runOnUiThread(this::updateSniffPill);
        } catch (Exception ignored) {}
    }
    private void updateSniffPill() {
        try {
            if (sniffPill == null) return;
            Tab tab = tabs.get(currentTab);
            int n = tab.sniffed.size();
            if (n > 0 && !onHome) {
                sniffText.setText(n + (n == 1 ? " Video" : " Videos"));
                if (sniffPill.getVisibility() != View.VISIBLE) {
                    sniffPill.setVisibility(View.VISIBLE);
                    sniffPill.setAlpha(0f); sniffPill.setTranslationY(dp(14));
                    sniffPill.animate().alpha(1f).translationY(0).setDuration(260)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
                }
                sniffPill.bringToFront(); bottomZone.bringToFront();
            } else sniffPill.setVisibility(View.GONE);
        } catch (Exception ignored) {}
    }
private void showSniffedList() {
        Tab tab = tabs.get(currentTab);
        List<String> urls = new ArrayList<>(tab.sniffed);
        if (urls.isEmpty()) { toast("Is page pe video nahi mila"); return; }
        List<StreamCand> cands = new ArrayList<>();
        for (String u : urls) cands.add(new StreamCand(u, "network"));
        cands = rankStreams(cands, tab.url, tab.url, tab.title);
        if (cands.size() == 1) {
            requireBio(() -> { openDownloads(); startResolved(urls.get(0), currentUrl); });
            return;
        }
        final List<StreamCand> fc = cands;
        probeStreamSizes(fc, () -> requireBio(() -> showStreamChoice(fc, tab.url, tab.title)));
    }

    @Override public void onBackPressed() { handleBack(); }
    private void handleBack() {
        if (lensOverlay != null && lensOverlay.getVisibility() == View.VISIBLE) { lensOverlay.setVisibility(View.GONE); return; }
        if (findBar != null && findBar.getVisibility() == View.VISIBLE) { closeFindBar(); return; }
        if (sidebarScrim != null && sidebarScrim.getVisibility() == View.VISIBLE) { closeSidebar(); return; }
        if (downloadsOverlay != null && downloadsOverlay.getVisibility() == View.VISIBLE) { downloadsOverlay.setVisibility(View.GONE); return; }
        if (fullscreenView != null && webView != null) {
            // WebChromeClient hide via JS escape + manual cleanup
            if (webView.getWebChromeClient() != null) webView.getWebChromeClient().onHideCustomView();
            return;
        }
        if (tabOverlay.getVisibility() == View.VISIBLE) {
            tabOverlay.setVisibility(View.GONE); updateBlurEnabled();
            if (onHome) startGlassLoop();
            return;
        }
        if (searchOverlay != null && searchOverlay.getVisibility() == View.VISIBLE) { showHome(); return; }
        if (!onHome && webView.canGoBack()) { webView.goBack(); return; }
        if (!onHome) { showHome(); return; }
        super.onBackPressed();
    }

    // ================= v6: Lens + PiP + Boosters + Pro Tools =================
    private void buildV6Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            // ---- Sora Lens overlay ----
            lensOverlay = new FrameLayout(this);
            lensOverlay.setBackgroundColor(0xF205070D);
            lensOverlay.setVisibility(View.GONE);
            lensOverlay.setOnClickListener(v -> {});
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(18), dp(48), dp(18), dp(20));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView li = new ImageView(this); li.setImageResource(R.drawable.ic_lens);
            li.setLayoutParams(new LinearLayout.LayoutParams(dp(26), dp(26))); head.addView(li);
            lensTitle = tv("  Sora Lens", 20, 0xFFFFFFFF, true);
            lensTitle.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1)); head.addView(lensTitle);
            TextView close = tv("Close", 13, 0xFFFFFFFF, true);
            close.setBackgroundResource(R.drawable.bg_glass_pill_button);
            close.setPadding(dp(14), dp(8), dp(14), dp(8)); pressAnim(close);
            close.setOnClickListener(v -> lensOverlay.setVisibility(View.GONE));
            head.addView(close); col.addView(head);
            lensPreview = new ImageView(this);
            lensPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            lensPreview.setBackgroundResource(R.drawable.bg_menu_tile);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(240));
            plp.topMargin = dp(16); lensPreview.setLayoutParams(plp);
            col.addView(lensPreview);
            lensChips = new LinearLayout(this); lensChips.setOrientation(LinearLayout.HORIZONTAL);
            col.addView(lensChips);
            android.widget.ScrollView scroll = new android.widget.ScrollView(this);
            scroll.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout resCol = new LinearLayout(this); resCol.setOrientation(LinearLayout.VERTICAL);
            lensBadge = tv("", 11, 0xFF67E8F9, true); resCol.addView(lensBadge);
            lensResult = tv("Photo lo ya gallery se chuno — AI Lens jawab dega, QR scan hoga, ya text niklega.", 14.5f, 0xF2FFFFFF, false);
            lensResult.setLineSpacing(dp(3), 1f); lensResult.setPadding(0, dp(6), 0, dp(10));
            resCol.addView(lensResult);
            scroll.addView(resCol); col.addView(scroll);
            LinearLayout btns = new LinearLayout(this); btns.setOrientation(LinearLayout.HORIZONTAL);
            TextView cam = pillBtn("Camera"); cam.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            cam.setOnClickListener(v -> lensCamera()); btns.addView(cam);
            TextView gal = pillBtn("Gallery"); gal.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            gal.setOnClickListener(v -> lensGallery()); btns.addView(gal);
            col.addView(btns);
            lensModes = new LinearLayout(this); lensModes.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(-1, -2); mlp2.topMargin = dp(10);
            lensModes.setLayoutParams(mlp2); col.addView(lensModes);
            lensOverlay.addView(col, new FrameLayout.LayoutParams(-1, -1));
            root.addView(lensOverlay, new FrameLayout.LayoutParams(-1, -1));
            setLensMode("AI Lens");
            // ---- Find in Page bar ----
            findBar = new FrameLayout(this);
            findBar.setVisibility(View.GONE);
            LinearLayout frow = new LinearLayout(this);
            frow.setOrientation(LinearLayout.HORIZONTAL); frow.setGravity(Gravity.CENTER_VERTICAL);
            frow.setBackgroundResource(R.drawable.bg_glass_static_web);
            frow.setPadding(dp(12), dp(8), dp(8), dp(8));
            findInput = new EditText(this);
            findInput.setHint("Find in page"); findInput.setTextColor(0xFFFFFFFF);
            findInput.setHintTextColor(0x88FFFFFF); findInput.setTextSize(14);
            findInput.setBackgroundColor(0); findInput.setSingleLine(true);
            findInput.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            findInput.setOnEditorActionListener((v, a, e) -> { runFind(); return true; });
            frow.addView(findInput);
            findCount = tv("0 / 0", 12, 0xB3FFFFFF, true); frow.addView(findCount);
            TextView prev = tv("  ^  ", 16, 0xFFFFFFFF, true); pressAnim(prev);
            prev.setOnClickListener(v -> { if (webView != null) webView.findNext(false); }); frow.addView(prev);
            TextView next = tv("  v  ", 16, 0xFFFFFFFF, true); pressAnim(next);
            next.setOnClickListener(v -> { if (webView != null) webView.findNext(true); }); frow.addView(next);
            TextView fclose = tv("  X  ", 14, 0xFFFFFFFF, true); pressAnim(fclose);
            fclose.setOnClickListener(v -> closeFindBar()); frow.addView(fclose);
            findBar.addView(frow, new FrameLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-1, -2);
            flp.gravity = Gravity.TOP; flp.leftMargin = dp(14); flp.rightMargin = dp(14); flp.topMargin = dp(52);
            findBar.setLayoutParams(flp);
            root.addView(findBar);
            // ---- Video gesture HUD ----
            hudPill = new FrameLayout(this);
            hudPill.setBackgroundResource(R.drawable.bg_glass_pill_button);
            hudPill.setPadding(dp(16), dp(10), dp(16), dp(10));
            hudPill.setVisibility(View.GONE);
            hudText = tv("", 14, 0xFFFFFFFF, true); hudPill.addView(hudText);
            FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-2, -2);
            hlp.gravity = Gravity.CENTER; hudPill.setLayoutParams(hlp);
            root.addView(hudPill);
        } catch (Exception ignored) {}
    }
    private void showHud(String text) {
        try {
            if (hudPill == null) return;
            hudText.setText(text);
            hudPill.setVisibility(View.VISIBLE); hudPill.bringToFront();
            hudPill.setAlpha(1f);
            hudHandler.removeCallbacksAndMessages(null);
            hudHandler.postDelayed(() -> hudPill.animate().alpha(0f).setDuration(250)
                    .withEndAction(() -> hudPill.setVisibility(View.GONE)).start(), 700);
        } catch (Exception ignored) {}
    }
    private void showLens() {
        try {
            if (lensOverlay == null) buildV6Overlays();
            lensOverlay.setVisibility(View.VISIBLE);
            lensOverlay.setAlpha(0f); lensOverlay.animate().alpha(1f).setDuration(220).start();
            lensOverlay.bringToFront();
            try { lensOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception e) { toast("Lens khul nahi paya"); }
    }
    private void setLensMode(String mode) {
        lensMode = mode;
        if (lensModes != null) {
            lensModes.removeAllViews();
            for (String m : new String[]{"AI Lens", "QR Scanner", "Extract Text"}) {
                TextView pill = pillBtn(m);
                pill.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                if (m.equals(mode)) pill.setBackgroundResource(R.drawable.bg_search_chip_sel);
                pill.setOnClickListener(v -> setLensMode(m));
                lensModes.addView(pill);
            }
        }
        if (lensChips != null) {
            lensChips.removeAllViews();
            if (mode.equals("AI Lens")) {
                for (String q : new String[]{"What is this?", "Solve this", "Translate text"}) {
                    TextView chip = pillBtn(q);
                    chip.setOnClickListener(v -> {
                        if (lensBitmap == null) { toast("Pehle photo lo ya gallery se chuno"); return; }
                        askLens(q.equals("What is this?")
                                ? "What is in this image? Describe it clearly in Hinglish, main cheez pehle batao."
                                : q.equals("Solve this")
                                ? "Solve the question/problem in this image step by step in Hinglish. Final answer alag se batao."
                                : "Translate all text in this image to Hinglish/Hindi. Sirf translation do.");
                    });
                    lensChips.addView(chip);
                }
            } else if (mode.equals("Extract Text")) {
                TextView copy = pillBtn("Copy All");
                copy.setOnClickListener(v -> copyText(lensLastText)); lensChips.addView(copy);
                TextView search = pillBtn("Search in Sora");
                search.setOnClickListener(v -> {
                    if (lensLastText == null || lensLastText.trim().isEmpty()) { toast("Pehle text nikalo"); return; }
                    lensOverlay.setVisibility(View.GONE);
                    addressInput.setText(lensLastText.trim().split("\n")[0]);
                    performSearch();
                });
                lensChips.addView(search);
            } else {
                TextView open = pillBtn("Open in Sora");
                open.setOnClickListener(v -> {
                    if (lensLastText != null && (lensLastText.startsWith("http://") || lensLastText.startsWith("https://"))) {
                        lensOverlay.setVisibility(View.GONE); openUrl(lensLastText.trim());
                    } else toast("QR me link nahi hai");
                });
                lensChips.addView(open);
                TextView copy = pillBtn("Copy");
                copy.setOnClickListener(v -> copyText(lensLastText)); lensChips.addView(copy);
            }
        }
        if (lensResult != null && lensBitmap == null)
            lensResult.setText(mode.equals("QR Scanner")
                    ? "QR/barcode ki photo lo ya gallery se chuno — scan karke link/text yahan aayega."
                    : mode.equals("Extract Text")
                    ? "Photo lo ya gallery se chuno — uska text yahan niklega, Copy/Search kar sakoge."
                    : "Photo lo ya gallery se chuno — phir What is this / Solve / Translate dabao.");
    }
    private void copyText(String text) {
        if (text == null || text.trim().isEmpty()) { toast("Copy karne ko kuch nahi hai"); return; }
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Sora", text));
            toast("Copy ho gaya");
        } catch (Exception ignored) { toast("Copy nahi hua"); }
    }
    private void lensCamera() {
        try {
            if (checkSelfPermission(android.Manifest.permission.CAMERA)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAM_PERM);
                return;
            }
            startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_LENS_CAM);
        } catch (Exception e) { toast("Camera nahi khula — Gallery se chuno"); lensGallery(); }
    }
    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_SITE_PERM) { onSitePermResult(grants); return; }
        if (req == REQ_CAM_PERM) {
            if (grants.length > 0 && grants[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) lensCamera();
            else { toast("Camera permission nahi mili — Gallery se photo chuno"); lensGallery(); }
        }
    }
    private void lensGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, REQ_LENS_GAL);
        } catch (Exception e) { toast("Gallery nahi khuli"); }
    }
    private void handleLensImage(int req, Intent data) {
        io.execute(() -> {
            try {
                Bitmap bmp = null;
                if (req == REQ_LENS_CAM && data.getExtras() != null)
                    bmp = (Bitmap) data.getExtras().get("data");
                if (bmp == null && data.getData() != null) {
                    try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                        bmp = BitmapFactory.decodeStream(in);
                    }
                }
                if (bmp == null) { runOnUiThread(() -> toast("Photo nahi mili")); return; }
                Bitmap scaled = scaleBitmap(bmp, 1024);
                runOnUiThread(() -> {
                    lensBitmap = scaled;
                    if (lensPreview != null) lensPreview.setImageBitmap(scaled);
                    if (lensMode.equals("QR Scanner")) decodeQr(scaled);
                    else if (lensMode.equals("Extract Text"))
                        askLens("Extract ALL readable text from this image exactly as written. Sirf text do, koi extra baat nahi. Text na ho to likho: No text found");
                    else askLens("What is in this image? Describe it clearly in Hinglish, main cheez pehle batao.");
                });
            } catch (Exception e) { runOnUiThread(() -> toast("Photo padh nahi paya")); }
        });
    }
    private Bitmap scaleBitmap(Bitmap bmp, int max) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w <= max && h <= max) return bmp;
        float r = Math.min(max / (float) w, max / (float) h);
        return Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(w * r)), Math.max(1, Math.round(h * r)), true);
    }
    private void askLens(String prompt) {
        if (lensBitmap == null) { toast("Pehle photo lo"); return; }
        lensBadge.setText("Soch raha hai...");
        lensResult.setText("AI photo dekh raha hai...");
        Bitmap bmp = lensBitmap;
        io.execute(() -> {
            try {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, bos);
                String b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
                new SoraAiRouter(this).askVision(prompt, b64, (text, provider, error) -> {
                    if (error != null) { lensBadge.setText(""); lensResult.setText(error); }
                    else {
                        lensBadge.setText(provider != null ? provider : "");
                        lensResult.setText(text);
                        lensLastText = text;
                    }
                });
            } catch (Exception e) { runOnUiThread(() -> lensResult.setText("Photo bhejna fail hua — dobara try karo")); }
        });
    }
    private void decodeQr(Bitmap bmp) {
        lensBadge.setText("Scan ho raha hai...");
        io.execute(() -> {
            String found = null;
            try {
                int w = bmp.getWidth(), h = bmp.getHeight();
                int[] pixels = new int[w * h];
                bmp.getPixels(pixels, 0, w, 0, 0, w, h);
                com.google.zxing.RGBLuminanceSource src = new com.google.zxing.RGBLuminanceSource(w, h, pixels);
                com.google.zxing.BinaryBitmap bb = new com.google.zxing.BinaryBitmap(
                        new com.google.zxing.common.HybridBinarizer(src));
                java.util.Map<com.google.zxing.DecodeHintType, Object> hints = new java.util.EnumMap<>(com.google.zxing.DecodeHintType.class);
                hints.put(com.google.zxing.DecodeHintType.TRY_HARDER, Boolean.TRUE);
                found = new com.google.zxing.MultiFormatReader().decode(bb, hints).getText();
            } catch (Exception ignored) {}
            final String result = found;
            runOnUiThread(() -> {
                if (result != null && !result.trim().isEmpty()) {
                    lensLastText = result.trim();
                    lensBadge.setText("Scan ho gaya");
                    lensResult.setText(result.trim());
                    try { lensOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                } else {
                    lensBadge.setText("");
                    lensResult.setText("QR/barcode nahi mila. Photo paas se, seedha aur saaf roshni me lo — phir dobara try karo.");
                }
            });
        });
    }

    // ---- PiP + fullscreen video gestures ----
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        try {
            if (fullscreenView != null && Build.VERSION.SDK_INT >= 26 && !inPip) {
                android.app.PictureInPictureParams params = new android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(new android.util.Rational(16, 9)).build();
                enterPictureInPictureMode(params);
            }
        } catch (Exception ignored) {}
    }
    @Override public void onPictureInPictureModeChanged(boolean isInPip, android.content.res.Configuration cfg) {
        super.onPictureInPictureModeChanged(isInPip, cfg);
        inPip = isInPip;
        try {
            int vis = isInPip ? View.GONE : View.VISIBLE;
            bottomZone.setVisibility(vis);
            if (!isInPip && fullscreenView != null) fullscreenView.bringToFront();
        } catch (Exception ignored) {}
    }
    private void attachVideoGestures(FrameLayout decor) {
        try {
            detachVideoGestures();
            gestureOverlay = new FrameLayout(this);
            gestureOverlay.setBackgroundColor(0);
            gestureOverlay.setOnTouchListener((v, e) -> {
                try {
                    float x = e.getX(), y = e.getY();
                    int w = Math.max(1, v.getWidth()), h = Math.max(1, v.getHeight());
                    switch (e.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN: {
                            long now = SystemClock.uptimeMillis();
                            if (now - fsLastTap < 300) {
                                boolean right = x > w / 2f;
                                seekVideo(right ? 10 : -10);
                                showHud(right ? "+10s" : "-10s");
                                fsLastTap = 0;
                            } else fsLastTap = now;
                            fsDownX = x; fsDownY = y;
                            if (x <= w / 2f) {
                                float b = getWindow().getAttributes().screenBrightness;
                                fsStartVal = b < 0 ? 0.5f : b;
                            } else {
                                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                                fsStartVal = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                                        / (float) Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
                            }
                            break;
                        }
                        case android.view.MotionEvent.ACTION_MOVE: {
                            float dy = fsDownY - y;
                            if (Math.abs(dy) < dp(24)) break;
                            float delta = dy / (float) h;
                            float val = Math.max(0f, Math.min(1f, fsStartVal + delta));
                            if (fsDownX <= w / 2f) {
                                WindowManager.LayoutParams lp = getWindow().getAttributes();
                                lp.screenBrightness = Math.max(0.01f, val);
                                getWindow().setAttributes(lp);
                                showHud("Brightness " + Math.round(val * 100) + "%");
                            } else {
                                android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                                int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                                        Math.round(val * max), 0);
                                showHud("Volume " + Math.round(val * 100) + "%");
                            }
                            break;
                        }
                    }
                } catch (Exception ignored) {}
                return false; // single-tap native controls ko jaane do
            });
            decor.addView(gestureOverlay, new FrameLayout.LayoutParams(-1, -1));
            if (hudPill != null) hudPill.bringToFront();
        } catch (Exception ignored) {}
    }
    private void detachVideoGestures() {
        try {
            if (gestureOverlay != null && gestureOverlay.getParent() instanceof ViewGroup)
                ((ViewGroup) gestureOverlay.getParent()).removeView(gestureOverlay);
            gestureOverlay = null;
        } catch (Exception ignored) {}
    }
    private void seekVideo(int seconds) {
        try {
            if (webView != null) webView.evaluateJavascript(
                "(function(){var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime+("
                + seconds + "));}})()", null);
        } catch (Exception ignored) {}
    }

    // ---- Sora Boosters (mini-extensions) ----
    private void showBoosters() {
        try {
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_smoked_sheet);
            root.setPadding(dp(18), dp(16), dp(18), dp(16));
            root.addView(tv("Sora Boosters", 18, 0xFFFFFFFF, true));
            root.addView(tv("Mini-extensions — page load hote hi lagte hain, scrolling slow nahi hoti.", 12, 0x99FFFFFF, false));
            root.addView(toggleRow("Auto-Hide Cookie Popups", "GDPR/cookie banner chhupa do",
                    prefs.getBoolean("boost_cookie", true),
                    on -> { prefs.edit().putBoolean("boost_cookie", on).apply(); if (!onHome && webView != null) webView.reload(); }));
            root.addView(toggleRow("Unlock Copy & Right-Click", "Locked site se text copy karo",
                    prefs.getBoolean("boost_copy", false),
                    on -> { prefs.edit().putBoolean("boost_copy", on).apply(); if (!onHome && webView != null) webView.reload(); }));
            root.addView(toggleRow("Clean YouTube Mode", "Shorts shelf + app banner hide",
                    prefs.getBoolean("boost_yt", false),
                    on -> { prefs.edit().putBoolean("boost_yt", on).apply(); if (!onHome && webView != null) webView.reload(); }));
            TextView add = pillBtn("Custom Userscript Add Karo");
            add.setOnClickListener(v -> { d.dismiss(); showAddUserscript(); });
            root.addView(add);
            try {
                JSONArray scripts = new JSONArray(prefs.getString("userscripts", "[]"));
                for (int i = 0; i < scripts.length(); i++) {
                    final int idx = i;
                    JSONObject o = scripts.getJSONObject(i);
                    root.addView(toggleRow("Script: " + o.optString("d", "*"), "Tap switch = on/off, long list me delete Settings se nahi — yahan band karo",
                            o.optBoolean("on", true), on -> {
                                try {
                                    JSONArray a = new JSONArray(prefs.getString("userscripts", "[]"));
                                    a.getJSONObject(idx).put("on", on);
                                    prefs.edit().putString("userscripts", a.toString()).apply();
                                } catch (Exception ignored) {}
                            }));
                }
            } catch (Exception ignored) {}
            TextView done = pillBtn("Done"); done.setOnClickListener(v -> d.dismiss()); root.addView(done);
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(root);
            d.setContentView(sv);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.5f);
            }
            d.show();
        } catch (Exception e) { toast("Boosters khul nahi paye"); }
    }
    private void showAddUserscript() {
        try {
            Dialog d = new Dialog(this);
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundResource(R.drawable.bg_smoked_sheet);
            root.setPadding(dp(18), dp(16), dp(18), dp(16));
            root.addView(tv("Custom Userscript", 17, 0xFFFFFFFF, true));
            EditText domain = new EditText(this);
            domain.setHint("Domain — *.example.com ya * (sab site)");
            domain.setTextColor(0xFFFFFFFF); domain.setHintTextColor(0x88FFFFFF);
            domain.setBackgroundResource(R.drawable.bg_input); domain.setPadding(dp(12), dp(12), dp(12), dp(12));
            root.addView(domain);
            EditText script = new EditText(this);
            script.setHint("JavaScript code yahan likho");
            script.setTextColor(0xFFFFFFFF); script.setHintTextColor(0x88FFFFFF);
            script.setBackgroundResource(R.drawable.bg_input); script.setPadding(dp(12), dp(12), dp(12), dp(12));
            script.setMinLines(4); script.setGravity(Gravity.TOP);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2); slp.topMargin = dp(10);
            script.setLayoutParams(slp); root.addView(script);
            root.addView(tv("Dhyaan: sirf apna bharosemand code chalao — script page ke andar chalti hai.", 11.5f, 0x99FFFFFF, false));
            TextView save = pillBtn("Save Script");
            save.setOnClickListener(v -> {
                String dom = domain.getText().toString().trim();
                String js = script.getText().toString().trim();
                if (js.isEmpty()) { toast("Script khaali hai"); return; }
                try {
                    JSONArray a = new JSONArray(prefs.getString("userscripts", "[]"));
                    JSONObject o = new JSONObject();
                    o.put("d", dom.isEmpty() ? "*" : dom); o.put("s", js); o.put("on", true);
                    a.put(o);
                    prefs.edit().putString("userscripts", a.toString()).apply();
                    toast("Userscript save ho gaya");
                    d.dismiss();
                } catch (Exception e) { toast("Save nahi hua"); }
            });
            root.addView(save);
            d.setContentView(root);
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
                d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                d.getWindow().setGravity(Gravity.BOTTOM);
                d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                d.getWindow().setDimAmount(0.5f);
                d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            d.show();
        } catch (Exception e) { toast("Userscript khul nahi paya"); }
    }
    private void applyBoosters(WebView v, String url) {
        try {
            String thost = null;
            try { thost = Uri.parse(url).getHost(); } catch (Exception ignored) {}
            if (thost != null && SoraV12.isTrusted(this, thost)) return; // Banking: scripts band
            StringBuilder js = new StringBuilder("(function(){try{");
            if (prefs.getBoolean("boost_cookie", true))
                js.append("var s=document.createElement('style');s.textContent='"
                    + "[id*=cookie i],[class*=cookie i],[id*=consent i],[class*=consent i],"
                    + "[class*=gdpr i],[id*=gdpr i]{display:none!important}"
                    + "html,body{overflow:auto!important}';document.head.appendChild(s);");
            if (prefs.getBoolean("boost_copy", false))
                js.append("var s2=document.createElement('style');s2.textContent='"
                    + "*{user-select:text!important;-webkit-user-select:text!important}';"
                    + "document.head.appendChild(s2);"
                    + "document.oncopy=null;document.oncontextmenu=null;document.onselectstart=null;"
                    + "['copy','contextmenu','selectstart'].forEach(function(e){"
                    + "document.addEventListener(e,function(ev){ev.stopPropagation();},true);});");
            String host = "";
            try { host = Uri.parse(url).getHost(); } catch (Exception ignored) {}
            if (prefs.getBoolean("boost_yt", false) && host != null && host.contains("youtube.com"))
                js.append("var s3=document.createElement('style');s3.textContent='"
                    + "ytm-rich-shelf-renderer,ytd-rich-shelf-renderer,[is-shorts],"
                    + "ytm-pivot-bar-renderer .pivot-shorts,.app-banner,.smart-banner"
                    + "{display:none!important}';document.head.appendChild(s3);");
            js.append("}catch(e){}})()");
            v.evaluateJavascript(js.toString(), null);
            // Custom userscripts (domain match)
            try {
                JSONArray scripts = new JSONArray(prefs.getString("userscripts", "[]"));
                for (int i = 0; i < scripts.length(); i++) {
                    JSONObject o = scripts.getJSONObject(i);
                    if (!o.optBoolean("on", true)) continue;
                    String dom = o.optString("d", "*").trim().toLowerCase(Locale.US);
                    boolean match = dom.equals("*") || dom.isEmpty()
                            || (host != null && (host.equals(dom.replace("*.", ""))
                            || host.endsWith("." + dom.replace("*.", ""))));
                    if (match) v.evaluateJavascript(
                            "(function(){try{" + o.optString("s", "") + "}catch(e){}})()", null);
                }
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }

    // ---- Pro tools: Find / PDF / Offline / Fire Wipe / Default ----
    private void showFindBar() {
        if (onHome || webView == null) { toast("Pehle koi page kholo"); return; }
        try {
            if (findBar == null) buildV6Overlays();
            findBar.setVisibility(View.VISIBLE); findBar.bringToFront(); bottomZone.bringToFront();
            findInput.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(findInput, 0);
        } catch (Exception ignored) {}
    }
    private void runFind() {
        try {
            String q = findInput.getText().toString().trim();
            if (q.isEmpty() || webView == null) return;
            webView.setFindListener((active, total, done) -> {
                findActive = active; findTotal = total;
                findCount.setText(total == 0 ? "0 / 0" : (active + 1) + " / " + total);
            });
            webView.findAllAsync(q);
        } catch (Exception ignored) {}
    }
    private void closeFindBar() {
        try {
            if (webView != null) webView.clearMatches();
            if (findBar != null) findBar.setVisibility(View.GONE);
            hideKeyboard();
        } catch (Exception ignored) {}
    }
    private void savePagePdf() {
        if (onHome || webView == null) { toast("Pehle koi page kholo"); return; }
        try {
            android.print.PrintManager pm = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
            String title = webView.getTitle() != null ? webView.getTitle() : "Sora Page";
            pm.print(title, webView.createPrintDocumentAdapter(title),
                    new android.print.PrintAttributes.Builder().build());
        } catch (Exception e) { toast("PDF nahi ban paya"); }
    }
    private java.io.File offlineDir() {
        java.io.File dir = new java.io.File(getFilesDir(), "offline");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }
    private void savePageOffline() {
        if (onHome || webView == null) { toast("Pehle koi page kholo"); return; }
        try {
            String title = webView.getTitle() != null ? webView.getTitle() : domainOf(currentUrl);
            String safe = title.replaceAll("[^A-Za-z0-9 _-]", "").trim();
            if (safe.isEmpty()) safe = "page";
            if (safe.length() > 40) safe = safe.substring(0, 40);
            java.io.File f = new java.io.File(offlineDir(), safe + "-" + System.currentTimeMillis() + ".mht");
            webView.saveWebArchive(f.getAbsolutePath(), false, ok ->
                    toast(ok != null ? "Offline save ho gaya — Offline Pages me milega" : "Offline save nahi hua"));
        } catch (Exception e) { toast("Offline save nahi hua"); }
    }
    private void showOfflinePages() {
        try {
            java.io.File[] files = offlineDir().listFiles((dir, name) -> name.endsWith(".mht"));
            if (files == null || files.length == 0) {
                showSimple("Offline Pages", "Abhi koi offline page nahi. Page kholo, menu se Save Offline karo.", null, null);
                return;
            }
            java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            String[] labels = new String[files.length];
            for (int i = 0; i < files.length; i++)
                labels[i] = files[i].getName().replaceAll("-\\d+\\.mht$", "") + "  •  "
                        + String.format(Locale.US, "%.1f MB", files[i].length() / 1048576.0);
            showSimple("Offline Pages", "Tap = kholo (bina net ke)", labels, which -> {
                try { openUrl("file://" + files[which].getAbsolutePath()); }
                catch (Exception e) { toast("Offline page nahi khula"); }
            });
        } catch (Exception e) { toast("Offline Pages nahi khule"); }
    }
    private void confirmFireWipe() {
        showSimple("Fire Wipe",
                "Sab tabs band, cache + cookies + history saaf ho jayegi. Login bhi hat sakta hai. Pakka?",
                new String[]{"Haan, sab jala do"}, which -> fireWipe());
    }
    private void fireWipe() {
        try {
            View ember = new View(this);
            ember.setBackgroundColor(0xFF7A0E14);
            FrameLayout root = findViewById(R.id.root);
            root.addView(ember, new FrameLayout.LayoutParams(-1, -1));
            ember.setAlpha(0f);
            ember.animate().alpha(0.85f).setDuration(280).withEndAction(() -> {
                try {
                    for (Tab t : tabs) destroyTabWebView(t);
                    if (splitTab != null) { destroyTabWebView(splitTab); splitTab = null; }
                    splitOn = false; activePane = 0; splitSwapped = false;
                    tabs.clear(); tabs.add(new Tab(false)); currentTab = 0;
                    incognitoMode = false; currentUrl = "";
                    webView = createTabWebView(tabs.get(0));
                    attachActiveWebView(tabs.get(0));
                    try { webView.clearCache(true); webView.clearHistory(); webView.clearFormData(); } catch (Exception ignored) {}
                    try {
                        CookieManager cm = CookieManager.getInstance();
                        cm.removeAllCookies(null); cm.flush();
                        android.webkit.WebStorage.getInstance().deleteAllData();
                    } catch (Exception ignored) {}
                    prefs.edit().remove("history").apply();
                    applyIncognitoUi(); updateTabUi();
                    if (tabOverlay != null) tabOverlay.setVisibility(View.GONE);
                    showHome();
                    toast("Fire Wipe ho gaya — sab saaf");
                } catch (Exception ignored) {}
                ember.animate().alpha(0f).setDuration(420)
                        .withEndAction(() -> { if (ember.getParent() instanceof ViewGroup)
                                ((ViewGroup) ember.getParent()).removeView(ember); }).start();
            }).start();
            try { root.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception e) { toast("Fire Wipe nahi hua"); }
    }
    private void setDefaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)) {
                    if (rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)) {
                        toast("Sora pehle se default browser hai"); return;
                    }
                    startActivityForResult(rm.createRequestRoleIntent(
                            android.app.role.RoleManager.ROLE_BROWSER), 49);
                    return;
                }
            }
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Exception e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
            catch (Exception ignored) { toast("Settings khul nahi paya"); }
        }
    }

    // ================= v7 Ultra-Pro =================
    private Tab activeTab() {
        if (splitOn && activePane == 1 && splitTab != null) return splitTab;
        return tabs.get(Math.max(0, Math.min(currentTab, tabs.size() - 1)));
    }
    private Tab topTab() { return splitSwapped && splitTab != null ? splitTab : tabs.get(currentTab); }
    private Tab bottomTab() { return splitSwapped ? tabs.get(currentTab) : splitTab; }

    private static class UltraSheet { Dialog d; LinearLayout root; LinearLayout list; }
    private UltraSheet ultraSheet(String title, String subtitle) {
        UltraSheet u = new UltraSheet();
        u.d = new Dialog(this);
        u.root = new LinearLayout(this);
        u.root.setOrientation(LinearLayout.VERTICAL);
        u.root.setBackgroundResource(R.drawable.bg_smoked_sheet);
        u.root.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = tv(title, 18, 0xFFFFFFFF, true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(t);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
        close.setPadding(dp(9), dp(9), dp(9), dp(9));
        close.setBackgroundResource(R.drawable.bg_glass_circle);
        pressAnim(close); close.setOnClickListener(v -> u.d.dismiss());
        head.addView(close);
        u.root.addView(head);
        if (subtitle != null) {
            TextView sub = tv(subtitle, 12, 0x99FFFFFF, false);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(3); sub.setLayoutParams(slp);
            u.root.addView(sub);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, maxH);
        sclp.topMargin = dp(10); scroll.setLayoutParams(sclp);
        u.list = new LinearLayout(this);
        u.list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(u.list, new FrameLayout.LayoutParams(-1, -2));
        u.root.addView(scroll);
        u.d.setContentView(u.root);
        if (u.d.getWindow() != null) {
            u.d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            u.d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            u.d.getWindow().setGravity(Gravity.BOTTOM);
            u.d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            u.d.getWindow().setDimAmount(0.55f);
            u.d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return u;
    }
    private EditText ultraInput(String hint, String value, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setHintTextColor(0x80FFFFFF); e.setTextColor(0xFFFFFFFF);
        e.setTextSize(14); e.setSingleLine(!hint.startsWith("Note"));
        e.setBackgroundResource(R.drawable.bg_input);
        e.setPadding(dp(13), dp(12), dp(13), dp(12));
        if (value != null) e.setText(value);
        if (password) e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10); e.setLayoutParams(lp);
        return e;
    }
    private TextView ultraBtn(String label, Runnable action) {
        TextView b = tv(label, 14, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(R.drawable.bg_glass_pill_button);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12); b.setLayoutParams(lp);
        pressAnim(b);
        b.setOnClickListener(v -> { try { action.run(); } catch (Exception ignored) {} });
        return b;
    }

    private void buildV7Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            // Save-password banner (top)
            vaultBanner = new FrameLayout(this);
            vaultBanner.setVisibility(View.GONE);
            vaultBanner.setElevation(dp(18));
            LinearLayout brow = new LinearLayout(this);
            brow.setOrientation(LinearLayout.HORIZONTAL); brow.setGravity(Gravity.CENTER_VERTICAL);
            brow.setBackgroundResource(R.drawable.bg_glass_static_web);
            brow.setPadding(dp(14), dp(10), dp(10), dp(10));
            ImageView key = new ImageView(this);
            key.setImageResource(R.drawable.ic_key);
            key.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
            brow.addView(key);
            vaultBannerText = tv("", 13, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(0, -2, 1);
            btlp.leftMargin = dp(10); vaultBannerText.setLayoutParams(btlp);
            brow.addView(vaultBannerText);
            vaultBanner.addView(brow, new FrameLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2);
            blp.gravity = Gravity.TOP; blp.setMargins(dp(14), dp(54), dp(14), 0);
            vaultBanner.setLayoutParams(blp);
            root.addView(vaultBanner);
            // Fill-login pill (bottom, search bar ke upar)
            fillPill = new FrameLayout(this);
            fillPill.setVisibility(View.GONE);
            fillPill.setElevation(dp(18));
            LinearLayout frow = new LinearLayout(this);
            frow.setOrientation(LinearLayout.HORIZONTAL); frow.setGravity(Gravity.CENTER_VERTICAL);
            frow.setBackgroundResource(R.drawable.bg_glass_pill_button);
            frow.setPadding(dp(16), dp(11), dp(16), dp(11));
            ImageView fk = new ImageView(this);
            fk.setImageResource(R.drawable.ic_key);
            fk.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
            frow.addView(fk);
            fillPillText = tv("", 13.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams ftlp = new LinearLayout.LayoutParams(-2, -2);
            ftlp.leftMargin = dp(9); fillPillText.setLayoutParams(ftlp);
            frow.addView(fillPillText);
            fillPill.addView(frow, new FrameLayout.LayoutParams(-2, -2));
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2);
            flp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            flp.bottomMargin = dp(196);
            fillPill.setLayoutParams(flp);
            pressAnim(fillPill);
            root.addView(fillPill);
        } catch (Exception ignored) {}
    }

    // ---- 1. Split Screen ----
    private void toggleSplit() {
        try {
            if (splitOn) { closeSplit(); return; }
            splitOn = true; splitSwapped = false; activePane = 0; splitRatio = 0.5f;
            if (splitTab == null) splitTab = new Tab(incognitoMode);
            if (splitTab.wv == null) createTabWebView(splitTab);
            attachActiveWebView(tabs.get(currentTab));
            showWeb();
            toast("Split Screen On — neeche wale pane me site chuno, divider drag karo");
            try { webContainer.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception e) { splitOn = false; toast("Split Screen nahi khula"); }
    }
    private void closeSplit() {
        try {
            splitOn = false; activePane = 0; splitSwapped = false;
            hideFillPill();
            if (splitTab != null) { destroyTabWebView(splitTab); splitTab = null; }
            attachActiveWebView(tabs.get(currentTab));
            if (tabs.get(currentTab).url.isEmpty()) showHome(); else showWeb();
            toast("Split Screen Band");
        } catch (Exception ignored) {}
    }
    private void buildSplitLayout(FrameLayout container) {
        container.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        splitTopPane = paneFrame(topTab(), 0);
        splitBottomPane = paneFrame(bottomTab(), 1);
        splitDivider = buildDivider();
        col.addView(splitTopPane, new LinearLayout.LayoutParams(-1, 0, splitRatio));
        col.addView(splitDivider, new LinearLayout.LayoutParams(-1, dp(18)));
        col.addView(splitBottomPane, new LinearLayout.LayoutParams(-1, 0, 1f - splitRatio));
        container.addView(col, new FrameLayout.LayoutParams(-1, -1));
        updatePaneBorders();
    }
    private FrameLayout paneFrame(Tab tab, int pane) {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF0B0F1A);
        if (tab == splitTab && (tab.url == null || tab.url.isEmpty())) {
            f.addView(splitLauncher(), new FrameLayout.LayoutParams(-1, -1));
        } else {
            if (tab.wv == null) createTabWebView(tab);
            if (tab.wv.getParent() instanceof ViewGroup)
                ((ViewGroup) tab.wv.getParent()).removeView(tab.wv);
            tab.wv.setVisibility(View.VISIBLE);
            tab.wv.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) setActivePane(pane);
                return false;
            });
            f.addView(tab.wv, new FrameLayout.LayoutParams(-1, -1));
        }
        f.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) setActivePane(pane);
            return false;
        });
        return f;
    }
    private void updatePaneBorders() {
        try {
            android.graphics.drawable.GradientDrawable on = new android.graphics.drawable.GradientDrawable();
            on.setColor(0x00000000); on.setStroke(Math.max(2, dp(1)), 0xCCFFD1DA);
            android.graphics.drawable.GradientDrawable off = new android.graphics.drawable.GradientDrawable();
            off.setColor(0x00000000); off.setStroke(1, 0x33FFFFFF);
            if (splitTopPane != null) splitTopPane.setForeground(activePane == 0 ? on : off);
            if (splitBottomPane != null) splitBottomPane.setForeground(activePane == 1 ? on : off);
        } catch (Exception ignored) {}
    }
    private void setActivePane(int pane) {
        if (!splitOn || activePane == pane) { updatePaneBorders(); return; }
        activePane = pane;
        Tab act = activeTab();
        if (act.wv != null) webView = act.wv;
        currentUrl = act.url != null ? act.url : "";
        if (!addressInput.hasFocus()) addressInput.setText(formatDisplayUrl(currentUrl));
        updatePaneBorders();
        try { webContainer.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
    }
    private View buildDivider() {
        FrameLayout d = new FrameLayout(this);
        d.setBackgroundResource(R.drawable.bg_glass_static_web);
        View grab = new View(this);
        grab.setBackground(roundBg(0x99FFFFFF, 20));
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(dp(46), dp(5));
        glp.gravity = Gravity.CENTER; grab.setLayoutParams(glp);
        d.addView(grab);
        ImageView swap = new ImageView(this);
        swap.setImageResource(R.drawable.ic_swap);
        swap.setPadding(dp(3), dp(3), dp(3), dp(3));
        FrameLayout.LayoutParams swlp = new FrameLayout.LayoutParams(dp(30), dp(18));
        swlp.gravity = Gravity.CENTER_VERTICAL | Gravity.END; swlp.rightMargin = dp(52);
        swap.setLayoutParams(swlp);
        swap.setOnClickListener(v -> {
            splitSwapped = !splitSwapped;
            activePane = 1 - activePane;
            attachActiveWebView(tabs.get(currentTab));
            Tab act = activeTab();
            if (act.wv != null) webView = act.wv;
            currentUrl = act.url != null ? act.url : "";
            addressInput.setText(formatDisplayUrl(currentUrl));
            toast("Panes swap ho gaye");
        });
        d.addView(swap);
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close);
        close.setPadding(dp(3), dp(3), dp(3), dp(3));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(30), dp(18));
        clp.gravity = Gravity.CENTER_VERTICAL | Gravity.END; clp.rightMargin = dp(14);
        close.setLayoutParams(clp);
        close.setOnClickListener(v -> closeSplit());
        d.addView(close);
        final float[] downY = new float[1];
        final float[] startRatio = new float[1];
        d.setOnTouchListener((v, e) -> {
            try {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    downY[0] = e.getRawY(); startRatio[0] = splitRatio;
                    return true;
                }
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                    int h = Math.max(1, webContainer.getHeight());
                    float r = startRatio[0] + (e.getRawY() - downY[0]) / h;
                    splitRatio = Math.max(0.25f, Math.min(0.75f, r));
                    if (splitTopPane != null && splitBottomPane != null) {
                        splitTopPane.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, splitRatio));
                        splitBottomPane.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f - splitRatio));
                    }
                    return true;
                }
            } catch (Exception ignored) {}
            return true;
        });
        return d;
    }
    private View splitLauncher() {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackgroundColor(0xFF0B0D14);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(18), dp(18), dp(90));
        col.addView(tv("Neeche kya kholun?", 17, 0xFFFFFFFF, true));
        col.addView(tv("Shortcut, khula tab, ya search — upar wali site chalti rahegi.", 12, 0x99FFFFFF, false));
        EditText search = ultraInput("Search ya URL likho...", null, false);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        col.addView(search);
        col.addView(ultraBtn("Neeche wale pane me kholo", () -> {
            String q = search.getText().toString().trim();
            if (q.isEmpty()) { toast("Pehle kuch likho"); return; }
            activePane = 1;
            if (!isLikelyUrl(q) && prefs.getBoolean("sora_engine", true)) {
                // Search query seedha Google results pane me (native overlay single-pane hai)
                try { openUrl("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")); } catch (Exception e) { openUrl(q); }
            } else openUrl(q);
        }));
        TextView ai = pillBtn("Open Sora AI");
        ai.setOnClickListener(v -> showAiSheet());
        col.addView(ai);
        TextView sh = tv("SHORTCUTS", 10.5f, 0x80FFFFFF, true);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(-1, -2);
        shlp.topMargin = dp(16); sh.setLayoutParams(shlp);
        col.addView(sh);
        List<Shortcut> all = new ArrayList<>(defaultShortcuts());
        all.addAll(customShortcuts());
        for (Shortcut sc : all) {
            LinearLayout row = sidebarRow(R.drawable.ic_globe, sc.title, null, () -> {
                activePane = 1; openUrl(sc.url);
            });
            col.addView(row);
        }
        TextView th = tv("OPEN TABS", 10.5f, 0x80FFFFFF, true);
        LinearLayout.LayoutParams thlp = new LinearLayout.LayoutParams(-1, -2);
        thlp.topMargin = dp(16); th.setLayoutParams(thlp);
        col.addView(th);
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (t.url == null || t.url.isEmpty()) continue;
            final String url = t.url;
            col.addView(sidebarRow(R.drawable.ic_tab,
                    (t.title != null && !t.title.isEmpty() ? t.title : domainOf(url)), null,
                    () -> { activePane = 1; openUrl(url); }));
        }
        scroll.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return scroll;
    }

    // ---- 2. Password Vault ----
    /** Vault ke liye hamesha fingerprint/PIN (bio_lock toggle se alag). */
    private void requireVaultAuth(Runnable action) {
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                android.hardware.biometrics.BiometricPrompt prompt =
                    new android.hardware.biometrics.BiometricPrompt.Builder(this)
                        .setTitle("Password Vault")
                        .setSubtitle("Fingerprint / Face / PIN se unlock karo")
                        .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                        .build();
                prompt.authenticate(new android.os.CancellationSignal(), getMainExecutor(),
                    new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        @Override public void onAuthenticationSucceeded(
                                android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) { action.run(); }
                        @Override public void onAuthenticationError(int code, CharSequence msg) {
                            // 11/12 = biometric/PIN set hi nahi — Keyguard fallback try karo
                            if (code == 11 || code == 12 || code == 7) vaultPinFallback(action);
                            else toast("Unlock nahi hua");
                        }
                    });
                return;
            } catch (Exception ignored) {}
        }
        vaultPinFallback(action);
    }
    private void vaultPinFallback(Runnable action) {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && km.isDeviceSecure()) {
                pendingBioAction = action;
                Intent i = km.createConfirmDeviceCredentialIntent("Password Vault", "PIN / pattern se unlock karo");
                if (i != null) { startActivityForResult(i, REQ_BIO); return; }
            }
        } catch (Exception ignored) {}
        toast("Phone pe fingerprint/PIN set nahi hai — Vault bina lock khul raha hai, PIN set kar lo");
        action.run();
    }
    private void openPasswordVault() { requireVaultAuth(this::showPasswordVault); }
    private void showPasswordVault() {
        try {
            UltraSheet u = ultraSheet("Password Vault",
                    "Fingerprint lock • AES-256 encrypted • sirf is phone pe");
            EditText search = ultraInput("Site ya username search karo...", null, false);
            u.list.addView(search);
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            Runnable[] render = new Runnable[1];
            render[0] = () -> renderVaultItems(items, search.getText().toString().trim(), render[0]);
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) { render[0].run(); }
                public void afterTextChanged(android.text.Editable s) {}
            });
            render[0].run();
            u.list.addView(ultraBtn("Naya Login Add Karo", () -> vaultEditDialog(null, render[0])));
            TextView gen = pillBtn("Strong Password Generator");
            gen.setOnClickListener(v -> generatorDialog(null));
            u.list.addView(gen);
            u.d.show();
        } catch (Exception e) { toast("Vault nahi khula"); }
    }
    private void renderVaultItems(LinearLayout items, String query, Runnable rerender) {
        items.removeAllViews();
        List<SoraPassVault.Entry> all = new SoraPassVault(this).list();
        String q = query == null ? "" : query.toLowerCase(Locale.US);
        int shown = 0;
        for (SoraPassVault.Entry e : all) {
            if (!q.isEmpty() && !e.domain.toLowerCase(Locale.US).contains(q)
                    && !e.username.toLowerCase(Locale.US).contains(q)) continue;
            shown++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_menu_tile);
            card.setPadding(dp(13), dp(12), dp(13), dp(12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = dp(10); card.setLayoutParams(clp);
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL); top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView fav = new ImageView(this);
            fav.setLayoutParams(new LinearLayout.LayoutParams(dp(26), dp(26)));
            loadFavicon(fav, e.domain);
            top.addView(fav);
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
            mlp.leftMargin = dp(11); mid.setLayoutParams(mlp);
            mid.addView(tv(e.domain, 14.5f, 0xFFFFFFFF, true));
            mid.addView(tv(e.username.isEmpty() ? "(username nahi)" : e.username, 12, 0xB3FFFFFF, false));
            top.addView(mid);
            card.addView(top);
            TextView pass = tv("••••••••••", 14, 0xFF67E8F9, false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
            plp.topMargin = dp(8); pass.setLayoutParams(plp);
            card.addView(pass);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            final boolean[] visible = {false};
            actions.addView(smallBtn("Show", R.drawable.ic_lens, () -> {
                visible[0] = !visible[0];
                pass.setText(visible[0] ? e.password : "••••••••••");
            }));
            actions.addView(smallBtn("Copy User", R.drawable.ic_copy, () -> copyText(e.username)));
            actions.addView(smallBtn("Copy Pass", R.drawable.ic_copy, () -> copyText(e.password)));
            actions.addView(smallBtn("Edit", R.drawable.ic_edit, () -> vaultEditDialog(e, rerender)));
            actions.addView(smallBtn("Delete", R.drawable.ic_delete, () ->
                showSimple("Delete login?", e.domain + " ka saved login hat jayega.",
                    new String[]{"Haan, delete karo"}, which -> {
                        new SoraPassVault(this).delete(e.id);
                        toast("Login delete ho gaya"); rerender.run();
                    })));
            card.addView(actions);
            items.addView(card);
        }
        if (shown == 0) {
            TextView empty = tv(all.isEmpty()
                    ? "Abhi koi login save nahi hai.\nKisi site pe login karo — Sora save karne ko puchega, ya neeche se manually add karo."
                    : "Is search se kuch nahi mila.", 13, 0x99FFFFFF, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(26), dp(16), dp(10));
            items.addView(empty);
        }
    }
    private void vaultEditDialog(SoraPassVault.Entry entry, Runnable rerender) {
        try {
            UltraSheet u = ultraSheet(entry == null ? "Naya Login" : "Login Edit Karo", null);
            EditText domain = ultraInput("Site (example.com)", entry != null ? entry.domain : "", false);
            EditText user = ultraInput("Username / Email", entry != null ? entry.username : "", false);
            EditText pass = ultraInput(entry == null ? "Password" : "Naya password (khaali = purana rahega)",
                    "", true);
            u.list.addView(domain); u.list.addView(user); u.list.addView(pass);
            TextView gen = pillBtn("Strong Password Banao");
            gen.setOnClickListener(v -> generatorDialog(pw -> {
                pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
                pass.setText(pw);
            }));
            u.list.addView(gen);
            u.list.addView(ultraBtn("Save Karo", () -> {
                String d = domain.getText().toString().trim();
                String un = user.getText().toString().trim();
                String pw = pass.getText().toString();
                if (d.isEmpty()) { toast("Site dalo"); return; }
                if (entry == null && pw.isEmpty()) { toast("Password dalo"); return; }
                SoraPassVault vault = new SoraPassVault(this);
                if (entry == null) vault.save(d, un, pw);
                else vault.update(entry.id, d, un, pw);
                toast("Login save ho gaya");
                u.d.dismiss();
                if (rerender != null) rerender.run();
            }));
            u.d.show();
        } catch (Exception ignored) { toast("Form nahi khula"); }
    }
    private void generatorDialog(java.util.function.Consumer<String> useCallback) {
        try {
            UltraSheet u = ultraSheet("Password Generator", "Length aur type chuno — password yahin banta hai, kahin bheja nahi jata.");
            TextView lenLabel = tv("Length: 16", 13.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
            llp.topMargin = dp(12); lenLabel.setLayoutParams(llp);
            u.list.addView(lenLabel);
            SeekBar seek = new SeekBar(this);
            seek.setMax(12); seek.setProgress(4); // 12 + progress = 12..24
            u.list.addView(seek);
            final boolean[] opts = {true, true, true};
            final Runnable[] genRef = new Runnable[1];
            u.list.addView(toggleRow("Uppercase (A-Z)", null, true, on -> { opts[0] = on; if (genRef[0] != null) genRef[0].run(); }));
            u.list.addView(toggleRow("Numbers (0-9)", null, true, on -> { opts[1] = on; if (genRef[0] != null) genRef[0].run(); }));
            u.list.addView(toggleRow("Symbols (!@#$)", null, true, on -> { opts[2] = on; if (genRef[0] != null) genRef[0].run(); }));
            TextView out = tv("", 15, 0xFF67E8F9, true);
            out.setTextIsSelectable(true);
            out.setBackgroundResource(R.drawable.bg_input);
            out.setPadding(dp(13), dp(12), dp(13), dp(12));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
            olp.topMargin = dp(10); out.setLayoutParams(olp);
            u.list.addView(out);
            TextView strength = tv("", 12.5f, 0xB3FFFFFF, false);
            u.list.addView(strength);
            Runnable gen = () -> {
                int len = 12 + seek.getProgress();
                lenLabel.setText("Length: " + len);
                String pw = SoraPassVault.generate(len, opts[0], opts[1], opts[2]);
                out.setText(pw);
                int st = SoraPassVault.strength(pw);
                StringBuilder bar = new StringBuilder();
                for (int i = 0; i < 4; i++) bar.append(i < st ? "█" : "░");
                strength.setText(bar + "  " + SoraPassVault.strengthLabel(st));
            };
            genRef[0] = gen;
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean fromUser) { gen.run(); }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) {}
            });
            gen.run();
            u.list.addView(ultraBtn("Dobara Banao", gen));
            TextView copy = pillBtn("Copy Karo");
            copy.setOnClickListener(v -> copyText(out.getText().toString()));
            u.list.addView(copy);
            if (useCallback != null) {
                u.list.addView(ultraBtn("Ye Password Use Karo", () -> {
                    useCallback.accept(out.getText().toString());
                    u.d.dismiss();
                }));
            }
            u.d.show();
        } catch (Exception ignored) { toast("Generator nahi khula"); }
    }

    /** JS bridge: page sirf login-submit ki khabar deta hai. Save hamesha
     *  user ke banner tap pe hota hai; bridge password wapas kabhi nahi deta. */
    public class VaultBridge {
        private final Tab tab;
        VaultBridge(Tab t) { tab = t; }
        @android.webkit.JavascriptInterface
        public void onLogin(String username, String password) {
            try {
                if (tab.incognito || password == null || password.isEmpty()) return;
                String url = tab.url != null ? tab.url : "";
                if (!url.startsWith("https://")) return;
                String host = Uri.parse(url).getHost();
                if (host == null) return;
                String domain = SoraPassVault.norm(host);
                String user = username == null ? "" : username.trim();
                if (user.length() > 200 || password.length() > 500) return;
                runOnUiThread(() -> maybeShowSaveBanner(domain, user, password));
            } catch (Exception ignored) {}
        }
    }
    private void injectVaultListener(WebView v, Tab tab, String url) {
        try {
            if (tab.incognito || url == null || !url.startsWith("https://")) return;
            v.evaluateJavascript(
                "(function(){try{if(window.__soraVault)return;window.__soraVault=1;"
                + "function grab(){var p=document.querySelector('input[type=password]');"
                + "if(!p||!p.value)return;var u='';var ins=document.querySelectorAll('input');"
                + "for(var i=0;i<ins.length;i++){var t=(ins[i].type||'').toLowerCase();"
                + "if(t==='email'||t==='text'||t==='tel'){u=ins[i].value||'';if(u)break;}}"
                + "if(window.SoraVaultBridge)SoraVaultBridge.onLogin(u,p.value);}"
                + "document.addEventListener('submit',function(){grab();},true);"
                + "document.addEventListener('click',function(e){var el=e.target;"
                + "if(el&&(el.type==='submit'||(el.tagName==='BUTTON')))setTimeout(grab,300);},true);"
                + "}catch(e){}})()", null);
        } catch (Exception ignored) {}
    }
    private void maybeShowSaveBanner(String domain, String username, String password) {
        try {
            SoraPassVault vault = new SoraPassVault(this);
            if (vault.isNever(domain)) return;
            for (SoraPassVault.Entry e : vault.forDomain(domain))
                if (e.username.equals(username) && e.password.equals(password)) return; // pehle se saved
            if (vaultBanner == null) buildV7Overlays();
            vaultBannerText.setText("Save password for " + domain + "?");
            LinearLayout brow = (LinearLayout) vaultBanner.getChildAt(0);
            while (brow.getChildCount() > 2) brow.removeViewAt(2);
            brow.addView(smallBtn("Save", R.drawable.ic_check, () -> {
                new SoraPassVault(this).save(domain, username, password);
                vaultBanner.setVisibility(View.GONE);
                toast(domain + " ka login Vault me save ho gaya");
            }));
            brow.addView(smallBtn("Never", R.drawable.ic_close, () -> {
                new SoraPassVault(this).setNever(domain);
                vaultBanner.setVisibility(View.GONE);
                toast("Is site pe dobara nahi puchunga");
            }));
            brow.addView(smallBtn("Dismiss", R.drawable.ic_close, () ->
                vaultBanner.setVisibility(View.GONE)));
            vaultBanner.setVisibility(View.VISIBLE);
            vaultBanner.bringToFront(); bottomZone.bringToFront();
            vaultBanner.setAlpha(0f); vaultBanner.setTranslationY(-dp(16));
            vaultBanner.animate().alpha(1f).translationY(0).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        } catch (Exception ignored) {}
    }
    private void hideFillPill() { if (fillPill != null) fillPill.setVisibility(View.GONE); }
    private void maybeShowFillPill(Tab tab, String url) {
        try {
            hideFillPill();
            if (tab.incognito || url == null || !url.startsWith("https://")) return;
            String host = Uri.parse(url).getHost();
            if (host == null) return;
            List<SoraPassVault.Entry> entries = new SoraPassVault(this).forDomain(host);
            if (entries.isEmpty()) return;
            SoraPassVault.Entry e = entries.get(0);
            if (fillPill == null) buildV7Overlays();
            fillPillText.setText("Fill Login • " + (e.username.isEmpty() ? e.domain : e.username));
            fillPill.setOnClickListener(v -> requireVaultAuth(() -> fillLogin(tab, e)));
            fillPill.setVisibility(View.VISIBLE);
            fillPill.bringToFront(); bottomZone.bringToFront();
            fillPill.setAlpha(0f); fillPill.setTranslationY(dp(14));
            fillPill.animate().alpha(1f).translationY(0).setDuration(240)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.8f)).start();
        } catch (Exception ignored) {}
    }
    private void fillLogin(Tab tab, SoraPassVault.Entry e) {
        try {
            if (tab.wv == null || tab.incognito) return;
            String url = tab.wv.getUrl() != null ? tab.wv.getUrl() : "";
            if (!url.startsWith("https://")) { toast("Fill sirf HTTPS site pe hota hai"); return; }
            String host = Uri.parse(url).getHost();
            if (host == null || !(SoraPassVault.norm(host).equals(e.domain)
                    || SoraPassVault.norm(host).endsWith("." + e.domain))) {
                toast("Site match nahi hui — fill roka gaya"); return;
            }
            String js = "(function(){try{"
                + "function setVal(el,val){if(!el)return;var d=Object.getOwnPropertyDescriptor("
                + "window.HTMLInputElement.prototype,'value');"
                + "if(d&&d.set)d.set.call(el,val);else el.value=val;"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "el.dispatchEvent(new Event('change',{bubbles:true}));}"
                + "var p=document.querySelector('input[type=password]');"
                + "var u=null,ins=document.querySelectorAll('input');"
                + "for(var i=0;i<ins.length;i++){var t=(ins[i].type||'').toLowerCase();"
                + "if(t==='email'||t==='text'||t==='tel'){u=ins[i];break;}}"
                + "setVal(u," + JSONObject.quote(e.username) + ");"
                + "setVal(p," + JSONObject.quote(e.password) + ");"
                + "return p?'ok':'nopass';}catch(err){return 'err';}})()";
            tab.wv.evaluateJavascript(js, value -> {
                if (value != null && value.contains("ok")) {
                    hideFillPill();
                    toast("Login fill ho gaya — ab Sign In dabao");
                } else toast("Is page pe password field nahi mila");
            });
        } catch (Exception ignored) { toast("Fill nahi ho paya"); }
    }

    // ---- 3. Site Privacy Shield ----
    private boolean siteBool(String host, String key, boolean def) {
        if (host == null) return def;
        return prefs.getBoolean("site_" + SoraPassVault.norm(host) + "_" + key, def);
    }
    private void siteSetBool(String host, String key, boolean val) {
        if (host == null) return;
        prefs.edit().putBoolean("site_" + SoraPassVault.norm(host) + "_" + key, val).apply();
    }
    private String sitePerm(String host, String kind) { // ask | allow | block
        if (host == null) return "ask";
        return prefs.getString("site_" + SoraPassVault.norm(host) + "_perm_" + kind, "ask");
    }
    private void siteSetPerm(String host, String kind, String val) {
        if (host == null) return;
        prefs.edit().putString("site_" + SoraPassVault.norm(host) + "_perm_" + kind, val).apply();
    }
    private void applySiteSettings(WebView v, String host) {
        try {
            if (host == null) return;
            v.getSettings().setJavaScriptEnabled(siteBool(host, "js", true));
            boolean desk = siteBool(host, "desktop", false);
            v.getSettings().setUserAgentString(desk ? uaString("windows")
                : uaString(prefs.getString("ua_mode", "mobile")));
        } catch (Exception ignored) {}
    }
    private void showShieldPopup() {
        try {
            Tab tab = activeTab();
            String url = tab.url != null && !tab.url.isEmpty() ? tab.url : currentUrl;
            String host = null;
            try { host = Uri.parse(url).getHost(); } catch (Exception ignored) {}
            if (host == null || onHome) { showShieldPopupOld(); return; }
            final String domain = SoraPassVault.norm(host);
            final String rawHost = host;
            final boolean https = url.startsWith("https://");
            SoraAdBlocker ab = SoraAdBlocker.get(this);
            UltraSheet u = ultraSheet("Site Privacy", null);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView fav = new ImageView(this);
            fav.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
            loadFavicon(fav, domain);
            head.addView(fav);
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
            mlp.leftMargin = dp(11); mid.setLayoutParams(mlp);
            mid.addView(tv(domain, 16, 0xFFFFFFFF, true));
            mid.addView(tv((https ? "HTTPS secure" : "HTTP — secure nahi hai")
                    + "  •  Blocked on this page: " + tab.blockedPage, 12,
                    https ? 0xFF6EE7B7 : 0xFFFCA5A5, false));
            head.addView(mid);
            u.list.addView(head);

            TextView h1 = tv("IS SITE KE LIYE", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams h1lp = new LinearLayout.LayoutParams(-1, -2);
            h1lp.topMargin = dp(16); h1.setLayoutParams(h1lp);
            u.list.addView(h1);
            u.list.addView(toggleRow("Ad & Tracker Blocker", "Is site pe ads/trackers roko",
                    !ab.isWhitelisted(host), on -> {
                        ab.setWhitelisted(rawHost, !on);
                        updatePrivacyPill();
                        toast(on ? "Is site pe blocker On" : "Is site pe blocker Pause");
                        if (tab.wv != null) tab.wv.reload();
                    }));
            u.list.addView(toggleRow("JavaScript", "Band karne se kuch site toot sakti hai",
                    siteBool(host, "js", true), on -> {
                        siteSetBool(domain, "js", on);
                        if (tab.wv != null) {
                            tab.wv.getSettings().setJavaScriptEnabled(on);
                            tab.wv.reload();
                        }
                        toast("JavaScript " + (on ? "On" : "Band") + " — page reload ho raha hai");
                    }));
            u.list.addView(toggleRow("Desktop Mode", "Is site ko desktop jaisa dikhao",
                    siteBool(host, "desktop", desktopMode), on -> {
                        siteSetBool(domain, "desktop", on);
                        if (tab.wv != null) { applySiteSettings(tab.wv, domain); tab.wv.reload(); }
                        toast("Desktop mode " + (on ? "On" : "Off") + " is site ke liye");
                    }));
            u.list.addView(toggleRow("Popups & Auto-Redirects Block", "Ad popup aur zabardasti redirect roko",
                    siteBool(host, "popup_block", true), on -> {
                        siteSetBool(domain, "popup_block", on);
                        toast(on ? "Popup block On" : "Popup allow is site pe");
                    }));

            TextView h2 = tv("SITE PERMISSIONS", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams h2lp = new LinearLayout.LayoutParams(-1, -2);
            h2lp.topMargin = dp(16); h2.setLayoutParams(h2lp);
            u.list.addView(h2);
            for (String[] pk : new String[][]{{"camera", "Camera"}, {"mic", "Microphone"}, {"location", "Location"}}) {
                final String kind = pk[0];
                TextView row = tv(pk[1] + ":  " + permLabel(sitePerm(host, kind)) + "   (tap = badlo)",
                        13.5f, 0xFFFFFFFF, false);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(12), dp(13), dp(12));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp);
                pressAnim(row);
                row.setOnClickListener(v -> {
                    String cur = sitePerm(domain, kind);
                    String next = cur.equals("ask") ? "allow" : cur.equals("allow") ? "block" : "ask";
                    siteSetPerm(domain, kind, next);
                    row.setText(pk[1] + ":  " + permLabel(next) + "   (tap = badlo)");
                    toast(pk[1] + " permission: " + permLabel(next));
                });
                u.list.addView(row);
            }

            TextView h3 = tv("GLOBAL PRIVACY", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams h3lp = new LinearLayout.LayoutParams(-1, -2);
            h3lp.topMargin = dp(16); h3.setLayoutParams(h3lp);
            u.list.addView(h3);
            u.list.addView(toggleRow("HTTPS-First Mode", "http site ko https pe kholo, fail ho to wapas http",
                    prefs.getBoolean("https_first", true), on -> {
                        prefs.edit().putBoolean("https_first", on).apply();
                        toast(on ? "HTTPS-First On" : "HTTPS-First Band");
                    }));
            u.list.addView(toggleRow("Anti-Fingerprinting Shield", "Canvas/WebGL/battery tracking kam karo",
                    prefs.getBoolean("anti_fp", false), on -> {
                        prefs.edit().putBoolean("anti_fp", on).apply();
                        toast(on ? "Anti-Fingerprinting On" : "Anti-Fingerprinting Band");
                        if (tab.wv != null) tab.wv.reload();
                    }));
            TextView uaRow = tv("User-Agent:  " + uaLabel(prefs.getString("ua_mode", "mobile")) + "   (tap = badlo)",
                    13.5f, 0xFFFFFFFF, false);
            uaRow.setBackgroundResource(R.drawable.bg_menu_tile);
            uaRow.setPadding(dp(13), dp(12), dp(13), dp(12));
            LinearLayout.LayoutParams ualp = new LinearLayout.LayoutParams(-1, -2);
            ualp.topMargin = dp(10); uaRow.setLayoutParams(ualp);
            pressAnim(uaRow);
            uaRow.setOnClickListener(v -> { u.d.dismiss(); showUaSwitcher(); });
            u.list.addView(uaRow);
            if (SoraV12.isTrusted(this, domain)) {
                TextView badge = tv("Protected Banking Mode — scripts/zapper band, HTTPS-only", 12.5f, 0xFF6EE7B7, true);
                badge.setBackgroundResource(R.drawable.bg_menu_tile);
                badge.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, -2);
                blp2.topMargin = dp(12); badge.setLayoutParams(blp2);
                u.list.addView(badge);
            }
            TextView zapRow = tv("Zap Element  •  Zapped Elements: " + SoraV12.zappedCount(this, domain)
                    + "   (tap = zap shuru)", 13.5f, 0xFFFFFFFF, false);
            zapRow.setBackgroundResource(R.drawable.bg_menu_tile);
            zapRow.setPadding(dp(13), dp(12), dp(13), dp(12));
            LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(-1, -2);
            zlp.topMargin = dp(10); zapRow.setLayoutParams(zlp);
            pressAnim(zapRow);
            zapRow.setOnClickListener(v -> { u.d.dismiss(); startZap(); });
            u.list.addView(zapRow);
            if (SoraV12.zappedCount(this, domain) > 0) {
                TextView resetZap = pillBtn("Reset Zapped (sab wapas dikhao)");
                resetZap.setOnClickListener(v -> {
                    SoraV12.resetZapped(this, domain);
                    toast("Zapped elements wapas aa gaye");
                    u.d.dismiss(); if (tab.wv != null) tab.wv.reload();
                });
                u.list.addView(resetZap);
            }
            TextView clear = pillBtn("Clear This Site's Data");
            clear.setTextColor(0xFFFCA5A5);
            clear.setOnClickListener(v -> showSimple("Site data clear karun?",
                    domain + " ke cookies aur site storage hat jayenge. Dusri sites ke login safe rahenge.",
                    new String[]{"Haan, clear karo"}, which -> {
                        clearSiteData(domain);
                        u.d.dismiss();
                        if (tab.wv != null) tab.wv.reload();
                    }));
            u.list.addView(clear);
            u.d.show();
        } catch (Exception e) { showShieldPopupOld(); }
    }
    private String permLabel(String v) {
        return v.equals("allow") ? "Allow" : v.equals("block") ? "Block" : "Ask";
    }
    private void clearSiteData(String domain) {
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String scheme : new String[]{"https://", "http://"}) {
                for (String host : new String[]{domain, "www." + domain}) {
                    String cookies = cm.getCookie(scheme + host);
                    if (cookies == null) continue;
                    for (String part : cookies.split(";")) {
                        String name = part.trim().split("=")[0];
                        if (name.isEmpty()) continue;
                        cm.setCookie(scheme + host, name + "=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/");
                        cm.setCookie(scheme + host, name + "=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=." + domain);
                    }
                }
            }
            cm.flush();
            android.webkit.WebStorage ws = android.webkit.WebStorage.getInstance();
            ws.deleteOrigin("https://" + domain);
            ws.deleteOrigin("http://" + domain);
            ws.deleteOrigin("https://www." + domain);
            toast(domain + " ka data clear ho gaya");
        } catch (Exception ignored) { toast("Site data clear nahi ho paya"); }
    }
    private void injectAntiFingerprint(WebView v) {
        try {
            v.evaluateJavascript(
                "(function(){try{if(window.__soraFp)return;window.__soraFp=1;"
                + "try{Object.defineProperty(navigator,'getBattery',{value:undefined});}catch(e){}"
                + "try{Object.defineProperty(navigator,'hardwareConcurrency',{get:function(){return 4;}});}catch(e){}"
                + "try{Object.defineProperty(navigator,'deviceMemory',{get:function(){return 4;}});}catch(e){}"
                + "var gp=WebGLRenderingContext.prototype.getParameter;"
                + "WebGLRenderingContext.prototype.getParameter=function(p){"
                + "if(p===37445)return 'Sora';if(p===37446)return 'Sora GPU';return gp.call(this,p);};"
                + "var td=HTMLCanvasElement.prototype.toDataURL;"
                + "HTMLCanvasElement.prototype.toDataURL=function(){try{var c=this.getContext('2d');"
                + "if(c){var d=c.getImageData(0,0,1,1);d.data[0]=d.data[0]^1;c.putImageData(d,0,0);}}catch(e){}"
                + "return td.apply(this,arguments);};"
                + "}catch(e){}})()", null);
        } catch (Exception ignored) {}
    }
    private void handleSitePermission(android.webkit.PermissionRequest req) {
        try {
            String host = null;
            try { host = req.getOrigin() != null ? req.getOrigin().getHost() : null; } catch (Exception ignored) {}
            final String domain = host != null ? SoraPassVault.norm(host) : "";
            boolean wantCam = false, wantMic = false;
            for (String r : req.getResources()) {
                if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) wantCam = true;
                if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantMic = true;
            }
            String camP = wantCam ? sitePerm(domain, "camera") : "allow";
            String micP = wantMic ? sitePerm(domain, "mic") : "allow";
            if (camP.equals("block") || micP.equals("block")) { req.deny(); return; }
            if (camP.equals("allow") && micP.equals("allow")) { grantWithRuntime(req, wantCam, wantMic); return; }
            String what = wantCam && wantMic ? "Camera + Microphone" : wantCam ? "Camera" : "Microphone";
            final boolean fc = wantCam, fm = wantMic;
            showSimple(domain + " ko " + what + " chahiye",
                    "Ye site tumhara " + what.toLowerCase(Locale.US) + " use karna chahti hai.",
                    new String[]{"Allow (ek baar)", "Hamesha Allow", "Block", "Hamesha Block"}, which -> {
                        if (which == 1) {
                            if (fc) siteSetPerm(domain, "camera", "allow");
                            if (fm) siteSetPerm(domain, "mic", "allow");
                        }
                        if (which == 3) {
                            if (fc) siteSetPerm(domain, "camera", "block");
                            if (fm) siteSetPerm(domain, "mic", "block");
                        }
                        if (which == 0 || which == 1) grantWithRuntime(req, fc, fm);
                        else try { req.deny(); } catch (Exception ignored) {}
                    });
        } catch (Exception e) { try { req.deny(); } catch (Exception ignored) {} }
    }
    private void grantWithRuntime(android.webkit.PermissionRequest req, boolean cam, boolean mic) {
        try {
            List<String> need = new ArrayList<>();
            if (cam && checkSelfPermission(android.Manifest.permission.CAMERA)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.CAMERA);
            if (mic && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                need.add(android.Manifest.permission.RECORD_AUDIO);
            if (need.isEmpty()) { req.grant(req.getResources()); return; }
            pendingPermReq = req;
            requestPermissions(need.toArray(new String[0]), REQ_SITE_PERM);
        } catch (Exception e) { try { req.deny(); } catch (Exception ignored) {} }
    }
    private void handleGeoPermission(String origin, android.webkit.GeolocationPermissions.Callback cb) {
        try {
            String host = null;
            try { host = Uri.parse(origin).getHost(); } catch (Exception ignored) {}
            final String domain = host != null ? SoraPassVault.norm(host) : "";
            String p = sitePerm(domain, "location");
            if (p.equals("block")) { cb.invoke(origin, false, false); return; }
            if (p.equals("allow")) { grantGeo(origin, cb); return; }
            showSimple(domain + " ko Location chahiye",
                    "Ye site tumhari location dekhna chahti hai.",
                    new String[]{"Allow (ek baar)", "Hamesha Allow", "Block", "Hamesha Block"}, which -> {
                        if (which == 1) siteSetPerm(domain, "location", "allow");
                        if (which == 3) siteSetPerm(domain, "location", "block");
                        if (which == 0 || which == 1) grantGeo(origin, cb);
                        else cb.invoke(origin, false, false);
                    });
        } catch (Exception e) { try { cb.invoke(origin, false, false); } catch (Exception ignored) {} }
    }
    private void grantGeo(String origin, android.webkit.GeolocationPermissions.Callback cb) {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                cb.invoke(origin, true, false); return;
            }
            pendingGeoCb = cb; pendingGeoOrigin = origin;
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_SITE_PERM);
        } catch (Exception e) { try { cb.invoke(origin, false, false); } catch (Exception ignored) {} }
    }
    private void onSitePermResult(int[] grants) {
        boolean ok = grants.length > 0;
        for (int g : grants) if (g != android.content.pm.PackageManager.PERMISSION_GRANTED) ok = false;
        try {
            if (pendingPermReq != null) {
                if (ok) pendingPermReq.grant(pendingPermReq.getResources());
                else { pendingPermReq.deny(); toast("Phone permission nahi mili"); }
                pendingPermReq = null;
            }
            if (pendingGeoCb != null) {
                pendingGeoCb.invoke(pendingGeoOrigin, ok, false);
                if (!ok) toast("Location permission nahi mili");
                pendingGeoCb = null; pendingGeoOrigin = null;
            }
        } catch (Exception ignored) {}
    }

    // ---- 4. Text selection + Sora Notes ----
    private void onTextSelection(String action, String text, Tab tab) {
        try {
            if (text == null || text.trim().isEmpty()) return;
            String sel = text.trim();
            if (sel.length() > 4000) sel = sel.substring(0, 4000);
            if (action.equals("ask")) {
                pendingAiText = "Explain this in Hinglish, simple shabdon me:\n\n" + sel;
                showAiSheet();
            } else if (action.equals("translate")) {
                translateSelection(sel);
            } else if (action.equals("clip")) {
                clipToNotes(sel, tab);
            }
        } catch (Exception ignored) {}
    }
    private void translateSelection(String sel) {
        UltraSheet u = ultraSheet("Translate", sel.length() > 220 ? sel.substring(0, 220) + "..." : sel);
        TextView result = tv("Translate ho raha hai...", 14.5f, 0xFFFFFFFF, false);
        result.setTextIsSelectable(true);
        result.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(12); result.setLayoutParams(rlp);
        u.list.addView(result);
        TextView copy = pillBtn("Copy Translation");
        copy.setOnClickListener(v -> copyText(result.getText().toString()));
        u.list.addView(copy);
        u.d.show();
        SoraAi ai = new SoraAi(this);
        if (!ai.hasKey()) {
            result.setText("AI key nahi dali hai — Settings > API Hub me key dalo, phir Translate chalega. Koi fake translation nahi milega.");
            return;
        }
        ai.ask("Translate this text to Hinglish/Hindi. Sirf translation do, koi extra baat nahi:\n\n" + sel,
            (text, error) -> result.setText(error != null ? error : text));
    }
    private JSONArray loadNotes() {
        try { return new JSONArray(prefs.getString("sora_notes", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    private void saveNotes(JSONArray a) { prefs.edit().putString("sora_notes", a.toString()).apply(); }
    private void clipToNotes(String text, Tab tab) {
        try {
            JSONArray a = loadNotes();
            JSONObject o = new JSONObject();
            o.put("id", "n" + System.currentTimeMillis());
            o.put("text", text);
            o.put("title", tab != null && tab.title != null ? tab.title : "");
            o.put("url", tab != null && tab.url != null ? tab.url : "");
            o.put("time", System.currentTimeMillis());
            JSONArray out = new JSONArray(); out.put(o);
            for (int i = 0; i < a.length(); i++) out.put(a.getJSONObject(i));
            saveNotes(out);
            toast("Notes me clip ho gaya");
            try { webContainer.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
        } catch (Exception ignored) { toast("Clip nahi ho paya"); }
    }
    private void showNotes() {
        try {
            UltraSheet u = ultraSheet("Sora Notes", "Clip kiye hue quotes aur apne notes");
            EditText search = ultraInput("Notes search karo...", null, false);
            u.list.addView(search);
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            Runnable[] render = new Runnable[1];
            render[0] = () -> renderNotes(items, search.getText().toString().trim(), render[0], u);
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) { render[0].run(); }
                public void afterTextChanged(android.text.Editable s) {}
            });
            render[0].run();
            u.list.addView(ultraBtn("Naya Note Likho", () -> noteEditDialog(null, render[0])));
            u.d.show();
        } catch (Exception e) { toast("Notes nahi khule"); }
    }
    private void renderNotes(LinearLayout items, String query, Runnable rerender, UltraSheet sheet) {
        items.removeAllViews();
        JSONArray a = loadNotes();
        String q = query == null ? "" : query.toLowerCase(Locale.US);
        int shown = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o;
            try { o = a.getJSONObject(i); } catch (Exception e) { continue; }
            String text = o.optString("text", "");
            String title = o.optString("title", "");
            String url = o.optString("url", "");
            if (!q.isEmpty() && !text.toLowerCase(Locale.US).contains(q)
                    && !title.toLowerCase(Locale.US).contains(q)) continue;
            shown++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_menu_tile);
            card.setPadding(dp(13), dp(12), dp(13), dp(12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = dp(10); card.setLayoutParams(clp);
            TextView body = tv(text, 14, 0xFFFFFFFF, false);
            body.setMaxLines(6); body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.setLineSpacing(dp(3), 1f);
            card.addView(body);
            String meta = (title.isEmpty() ? "" : title + "  •  ")
                    + new java.text.SimpleDateFormat("d MMM, h:mm a", Locale.US)
                        .format(new java.util.Date(o.optLong("time", 0)));
            TextView metaTv = tv(meta, 11, 0x99FFFFFF, false);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = dp(7); metaTv.setLayoutParams(mlp);
            card.addView(metaTv);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            final JSONObject note = o;
            if (!url.isEmpty()) actions.addView(smallBtn("Open Source", R.drawable.ic_link, () -> {
                sheet.d.dismiss(); openUrl(url);
            }));
            actions.addView(smallBtn("Copy", R.drawable.ic_copy, () -> copyText(text)));
            actions.addView(smallBtn("Share", R.drawable.ic_share, () -> {
                try {
                    Intent i2 = new Intent(Intent.ACTION_SEND).setType("text/plain");
                    i2.putExtra(Intent.EXTRA_TEXT, text + (url.isEmpty() ? "" : "\n" + url));
                    startActivity(Intent.createChooser(i2, "Share note"));
                } catch (Exception ignored) {}
            }));
            actions.addView(smallBtn("Edit", R.drawable.ic_edit, () -> noteEditDialog(note, rerender)));
            actions.addView(smallBtn("Delete", R.drawable.ic_delete, () -> {
                JSONArray cur = loadNotes(); JSONArray out = new JSONArray();
                for (int j = 0; j < cur.length(); j++) try {
                    JSONObject x = cur.getJSONObject(j);
                    if (!x.optString("id").equals(note.optString("id"))) out.put(x);
                } catch (Exception ignored) {}
                saveNotes(out); toast("Note delete ho gaya"); rerender.run();
            }));
            card.addView(actions);
            items.addView(card);
        }
        if (shown == 0) {
            TextView empty = tv(a.length() == 0
                    ? "Abhi koi note nahi hai.\nPage pe text select karke \"Clip to Notes\" dabao, ya neeche se naya note likho."
                    : "Is search se kuch nahi mila.", 13, 0x99FFFFFF, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(26), dp(16), dp(10));
            items.addView(empty);
        }
    }
    private void noteEditDialog(JSONObject note, Runnable rerender) {
        try {
            UltraSheet u = ultraSheet(note == null ? "Naya Note" : "Note Edit Karo", null);
            EditText body = ultraInput("Note likho...", note != null ? note.optString("text", "") : "", false);
            body.setSingleLine(false); body.setMinLines(4); body.setGravity(Gravity.TOP);
            u.list.addView(body);
            u.list.addView(ultraBtn("Save Karo", () -> {
                String text = body.getText().toString().trim();
                if (text.isEmpty()) { toast("Note khaali hai"); return; }
                try {
                    JSONArray a = loadNotes();
                    if (note == null) {
                        JSONObject o = new JSONObject();
                        o.put("id", "n" + System.currentTimeMillis());
                        o.put("text", text); o.put("title", ""); o.put("url", "");
                        o.put("time", System.currentTimeMillis());
                        JSONArray out = new JSONArray(); out.put(o);
                        for (int i = 0; i < a.length(); i++) out.put(a.getJSONObject(i));
                        saveNotes(out);
                    } else {
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject o = a.getJSONObject(i);
                            if (o.optString("id").equals(note.optString("id"))) o.put("text", text);
                        }
                        saveNotes(a);
                    }
                } catch (Exception ignored) {}
                toast("Note save ho gaya");
                u.d.dismiss();
                if (rerender != null) rerender.run();
            }));
            u.d.show();
        } catch (Exception ignored) { toast("Note form nahi khula"); }
    }

    // ---- 5. Tab Groups + Backup ----
    private static final int[] GROUP_COLORS = {0xFFF43F5E, 0xFF22D3EE, 0xFFA855F7, 0xFF22C55E, 0xFFF59E0B};
    private static final String[] GROUP_COLOR_NAMES = {"Crimson", "Cyan", "Violet", "Emerald", "Amber"};
    private JSONArray loadGroups() {
        try { return new JSONArray(prefs.getString("tab_groups", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    private void saveGroups(JSONArray a) { prefs.edit().putString("tab_groups", a.toString()).apply(); }
    private JSONObject groupById(String id) {
        if (id == null) return null;
        JSONArray a = loadGroups();
        for (int i = 0; i < a.length(); i++) try {
            JSONObject o = a.getJSONObject(i);
            if (o.optString("id").equals(id)) return o;
        } catch (Exception ignored) {}
        return null;
    }
    private void buildTabGroupBar() {
        try {
            LinearLayout bar = findViewById(R.id.tabGroupBar);
            if (bar == null) return;
            bar.removeAllViews();
            bar.addView(groupPill("All", 0xFF334155, tabGroupFilter == null, () -> {
                tabGroupFilter = null; buildTabGrid();
            }, null));
            JSONArray a = loadGroups();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                final String id = o.optString("id");
                int count = 0;
                for (Tab t : tabs) if (id.equals(t.groupId)) count++;
                bar.addView(groupPill(o.optString("name", "Group") + " (" + count + ")",
                        o.optInt("color", 0xFF22D3EE), id.equals(tabGroupFilter),
                        () -> { tabGroupFilter = id; buildTabGrid(); },
                        () -> groupOptions(id)));
            }
            bar.addView(groupPill("+ New Group", 0xFF1E293B, false, this::createGroup, null));
        } catch (Exception ignored) {}
    }
    private TextView groupPill(String label, int color, boolean selected, Runnable tap, Runnable longTap) {
        TextView pill = tv(label, 12.5f, 0xFFFFFFFF, true);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(roundBg(selected ? color : 0x66334155, 20));
        pill.setPadding(dp(15), dp(8), dp(15), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8); pill.setLayoutParams(lp);
        pressAnim(pill);
        pill.setOnClickListener(v -> { try { tap.run(); } catch (Exception ignored) {} });
        if (longTap != null) pill.setOnLongClickListener(v -> { longTap.run(); return true; });
        return pill;
    }
    private void createGroup() {
        try {
            UltraSheet u = ultraSheet("Naya Tab Group", "Naam aur rang chuno");
            EditText name = ultraInput("Group ka naam (jaise Study, Videos)", "", false);
            u.list.addView(name);
            final int[] colorIdx = {loadGroups().length() % GROUP_COLORS.length};
            LinearLayout colors = new LinearLayout(this);
            colors.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams colp = new LinearLayout.LayoutParams(-1, -2);
            colp.topMargin = dp(14); colors.setLayoutParams(colp);
            TextView[] dots = new TextView[GROUP_COLORS.length];
            for (int i = 0; i < GROUP_COLORS.length; i++) {
                final int idx = i;
                TextView dot = tv("", 12, 0xFFFFFFFF, true);
                dot.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(44), dp(44));
                dlp.rightMargin = dp(9); dot.setLayoutParams(dlp);
                dots[i] = dot;
                dot.setOnClickListener(v -> {
                    colorIdx[0] = idx;
                    for (int j = 0; j < dots.length; j++) {
                        dots[j].setBackground(roundBg(GROUP_COLORS[j], 22));
                        dots[j].setText(j == idx ? "•" : "");
                    }
                });
                colors.addView(dot);
            }
            for (int j = 0; j < dots.length; j++) {
                dots[j].setBackground(roundBg(GROUP_COLORS[j], 22));
                dots[j].setText(j == colorIdx[0] ? "•" : "");
            }
            u.list.addView(colors);
            u.list.addView(tv(GROUP_COLOR_NAMES[0] + " / " + GROUP_COLOR_NAMES[1] + " / "
                    + GROUP_COLOR_NAMES[2] + " / " + GROUP_COLOR_NAMES[3] + " / "
                    + GROUP_COLOR_NAMES[4], 11, 0x99FFFFFF, false));
            u.list.addView(ultraBtn("Group Banao", () -> {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) { toast("Group ka naam dalo"); return; }
                try {
                    JSONArray a = loadGroups();
                    JSONObject o = new JSONObject();
                    o.put("id", "g" + System.currentTimeMillis());
                    o.put("name", n);
                    o.put("color", GROUP_COLORS[colorIdx[0]]);
                    a.put(o); saveGroups(a);
                } catch (Exception ignored) {}
                toast("Group ban gaya — tab pe long-press karke group me dalo");
                u.d.dismiss(); buildTabGrid();
            }));
            u.d.show();
        } catch (Exception ignored) { toast("Group nahi bana"); }
    }
    private void assignTabGroup(int tabIdx) {
        try {
            JSONArray a = loadGroups();
            if (a.length() == 0) {
                showSimple("Tab Group", "Abhi koi group nahi hai. Pehle group banao.",
                        new String[]{"Naya Group Banao"}, which -> createGroup());
                return;
            }
            String[] labels = new String[a.length() + 1];
            for (int i = 0; i < a.length(); i++) labels[i] = a.getJSONObject(i).optString("name", "Group");
            labels[a.length()] = "Group se hatao";
            showSimple("Tab kis group me dalun?", tabs.get(tabIdx).title, labels, which -> {
                try {
                    if (which < a.length()) {
                        tabs.get(tabIdx).groupId = a.getJSONObject(which).optString("id");
                        toast("Tab " + labels[which] + " group me gaya");
                    } else {
                        tabs.get(tabIdx).groupId = null;
                        toast("Tab group se hat gaya");
                    }
                } catch (Exception ignored) {}
                buildTabGrid();
            });
        } catch (Exception ignored) {}
    }
    private void groupOptions(String groupId) {
        JSONObject g = groupById(groupId);
        if (g == null) return;
        String name = g.optString("name", "Group");
        showSimple(name + " Group", "Long-press options",
                new String[]{"Naam badlo", "Poora group band karo (tabs close)", "Group delete karo (tabs rahenge)"},
                which -> {
                    if (which == 0) {
                        UltraSheet u = ultraSheet("Group Naam Badlo", null);
                        EditText nameInput = ultraInput("Naya naam", name, false);
                        u.list.addView(nameInput);
                        u.list.addView(ultraBtn("Save Karo", () -> {
                            String n = nameInput.getText().toString().trim();
                            if (n.isEmpty()) { toast("Naam khaali hai"); return; }
                            JSONArray a = loadGroups();
                            for (int i = 0; i < a.length(); i++) try {
                                JSONObject o = a.getJSONObject(i);
                                if (o.optString("id").equals(groupId)) o.put("name", n);
                            } catch (Exception ignored) {}
                            saveGroups(a); u.d.dismiss(); buildTabGrid();
                            toast("Group ka naam badal gaya");
                        }));
                        u.d.show();
                    } else if (which == 1) {
                        closeGroupTabs(groupId);
                    } else {
                        JSONArray a = loadGroups(); JSONArray out = new JSONArray();
                        for (int i = 0; i < a.length(); i++) try {
                            JSONObject o = a.getJSONObject(i);
                            if (!o.optString("id").equals(groupId)) out.put(o);
                        } catch (Exception ignored) {}
                        saveGroups(out);
                        for (Tab t : tabs) if (groupId.equals(t.groupId)) t.groupId = null;
                        if (groupId.equals(tabGroupFilter)) tabGroupFilter = null;
                        buildTabGrid();
                        toast("Group delete ho gaya, tabs safe hain");
                    }
                });
    }
    private void closeGroupTabs(String groupId) {
        try {
            List<Tab> keep = new ArrayList<>();
            int closed = 0;
            for (Tab t : tabs) {
                if (groupId.equals(t.groupId)) { destroyTabWebView(t); closed++; }
                else keep.add(t);
            }
            if (keep.isEmpty()) keep.add(new Tab(false));
            tabs.clear(); tabs.addAll(keep);
            currentTab = Math.max(0, Math.min(currentTab, tabs.size() - 1));
            tabGroupFilter = null;
            switchToTab(currentTab);
            updateTabUi(); buildTabGrid();
            toast(closed + " tab band ho gaye");
        } catch (Exception ignored) {}
    }

    // ---- Backup & Restore (.sorabak) ----
    private void showBackup() {
        showSimple("Backup & Data",
                "Export me Profiles, Bookmarks, Shortcuts, Notes, Tab Groups, Boosters aur settings jayenge.\n\n"
                + "SECURITY: API keys aur Password Vault backup me NAHI jate — wo sirf is phone pe rehte hain, "
                + "isliye backup file Drive/storage me rakhna safe hai.",
                new String[]{"Export Backup (.sorabak)", "Restore Backup"}, which -> {
                    if (which == 0) exportBackup(); else importBackup();
                });
    }
    private void exportBackup() {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "sora-backup.sorabak");
            startActivityForResult(i, REQ_EXPORT);
        } catch (Exception e) { toast("Export nahi khula"); }
    }
    private void importBackup() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) { toast("Restore nahi khula"); }
    }
    private JSONObject buildBackupJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "Sora Browser");
        root.put("backupVersion", 1);
        root.put("exportedAt", System.currentTimeMillis());
        // Profiles (shortcuts/bookmarks/history andar hain)
        root.put("profiles", new JSONArray(prefs.getString("profiles_json", "[]")));
        root.put("activeProfile", prefs.getString("active_profile", "p1"));
        root.put("bookmarks", new JSONArray(prefs.getString("bookmarks", "[]")));
        root.put("shortcuts", new JSONArray(prefs.getString("shortcuts", "[]")));
        root.put("notes", loadNotes());
        root.put("tabGroups", loadGroups());
        root.put("userscripts", new JSONArray(prefs.getString("userscripts", "[]")));
        JSONObject boosters = new JSONObject();
        boosters.put("cookie", prefs.getBoolean("boost_cookie", true));
        boosters.put("copy", prefs.getBoolean("boost_copy", false));
        boosters.put("yt", prefs.getBoolean("boost_yt", false));
        root.put("boosters", boosters);
        JSONObject settings = new JSONObject();
        settings.put("sora_engine", prefs.getBoolean("sora_engine", true));
        settings.put("force_dark", prefs.getBoolean("force_dark", false));
        settings.put("bg_play", prefs.getBoolean("bg_play", true));
        settings.put("https_first", prefs.getBoolean("https_first", true));
        settings.put("anti_fp", prefs.getBoolean("anti_fp", false));
        root.put("settings", settings);
        // NOTE: vault_* API keys aur passvault_* jaan-bujh ke EXCLUDED hain.
        return root;
    }
    private void writeBackup(Uri uri) {
        io.execute(() -> {
            try {
                String json = buildBackupJson().toString(2);
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("no stream");
                    out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                runOnUiThread(() -> toast("Backup save ho gaya (.sorabak)"));
            } catch (Exception e) {
                runOnUiThread(() -> toast("Backup save nahi hua"));
            }
        });
    }
    private void readBackup(Uri uri) {
        io.execute(() -> {
            try {
                StringBuilder sb = new StringBuilder();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("no stream");
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) {
                        sb.append(new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8));
                        if (sb.length() > 5_000_000) throw new Exception("too big");
                    }
                }
                JSONObject root = new JSONObject(sb.toString());
                if (!"Sora Browser".equals(root.optString("app", ""))
                        || root.optInt("backupVersion", 0) < 1) {
                    runOnUiThread(() -> toast("Ye Sora backup file nahi hai"));
                    return;
                }
                runOnUiThread(() -> showSimple("Backup Restore Karun?",
                        "Profiles, bookmarks, shortcuts, notes, groups aur settings is backup se badal jayenge. "
                        + "API keys aur Password Vault ko kuch nahi hoga.",
                        new String[]{"Haan, restore karo"}, which -> applyBackup(root)));
            } catch (Exception e) {
                runOnUiThread(() -> toast("Backup file padh nahi paya — sahi .sorabak chuno"));
            }
        });
    }
    private void applyBackup(JSONObject root) {
        try {
            SharedPreferences.Editor ed = prefs.edit();
            if (root.has("profiles")) ed.putString("profiles_json", root.getJSONArray("profiles").toString());
            if (root.has("activeProfile")) ed.putString("active_profile", root.optString("activeProfile", "p1"));
            if (root.has("bookmarks")) ed.putString("bookmarks", root.getJSONArray("bookmarks").toString());
            if (root.has("shortcuts")) ed.putString("shortcuts", root.getJSONArray("shortcuts").toString());
            if (root.has("notes")) ed.putString("sora_notes", root.getJSONArray("notes").toString());
            if (root.has("tabGroups")) ed.putString("tab_groups", root.getJSONArray("tabGroups").toString());
            if (root.has("userscripts")) ed.putString("userscripts", root.getJSONArray("userscripts").toString());
            JSONObject b = root.optJSONObject("boosters");
            if (b != null) {
                ed.putBoolean("boost_cookie", b.optBoolean("cookie", true));
                ed.putBoolean("boost_copy", b.optBoolean("copy", false));
                ed.putBoolean("boost_yt", b.optBoolean("yt", false));
            }
            JSONObject st = root.optJSONObject("settings");
            if (st != null) {
                ed.putBoolean("sora_engine", st.optBoolean("sora_engine", true));
                ed.putBoolean("force_dark", st.optBoolean("force_dark", false));
                ed.putBoolean("bg_play", st.optBoolean("bg_play", true));
                ed.putBoolean("https_first", st.optBoolean("https_first", true));
                ed.putBoolean("anti_fp", st.optBoolean("anti_fp", false));
                forceDark = st.optBoolean("force_dark", false);
                SoraWebView.backgroundPlay = st.optBoolean("bg_play", true);
            }
            ed.apply();
            buildShortcuts(); refreshProfileBtn(); buildTabGrid();
            toast("Backup restore ho gaya");
        } catch (Exception e) { toast("Restore nahi ho paya — data safe hai"); }
    }


    // ================= v8 Master: omnibox / auto-hide / EQ / UA / HUD =================
    private FrameLayout suggestPanel, scrollTopPill, perfHud;
    private LinearLayout suggestList;
    private TextView perfHudText;
    private final Handler suggestHandler = new Handler(Looper.getMainLooper());
    private final Handler perfHandler = new Handler(Looper.getMainLooper());
    private Runnable suggestRunnable;
    private int suggestSeq;
    private boolean barsHidden;
    private int scrollAccum;
    private int lastImeForSuggest;

    private void buildV8Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            // Smart omnibox suggestions panel (search bar ke upar, keyboard ke upar)
            suggestPanel = new FrameLayout(this);
            suggestPanel.setBackgroundResource(R.drawable.bg_smoked_sheet);
            suggestPanel.setElevation(dp(20));
            suggestPanel.setVisibility(View.GONE);
            android.widget.ScrollView ss = new android.widget.ScrollView(this);
            ss.setVerticalScrollBarEnabled(false);
            suggestList = new LinearLayout(this);
            suggestList.setOrientation(LinearLayout.VERTICAL);
            suggestList.setPadding(dp(10), dp(8), dp(10), dp(8));
            ss.addView(suggestList, new FrameLayout.LayoutParams(-1, -2));
            suggestPanel.addView(ss, new FrameLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams spl = new FrameLayout.LayoutParams(-1, -2);
            spl.gravity = Gravity.BOTTOM;
            spl.leftMargin = dp(16); spl.rightMargin = dp(16); spl.bottomMargin = dp(206);
            suggestPanel.setLayoutParams(spl);
            root.addView(suggestPanel);

            // Scroll-to-top pill
            scrollTopPill = new FrameLayout(this);
            scrollTopPill.setBackgroundResource(R.drawable.bg_glass_pill_button);
            scrollTopPill.setPadding(dp(12), dp(9), dp(14), dp(9));
            scrollTopPill.setElevation(dp(16));
            LinearLayout sinner = new LinearLayout(this);
            sinner.setOrientation(LinearLayout.HORIZONTAL); sinner.setGravity(Gravity.CENTER_VERTICAL);
            ImageView up = new ImageView(this);
            up.setImageResource(R.drawable.ic_arrow_up);
            up.setLayoutParams(new LinearLayout.LayoutParams(dp(16), dp(16)));
            sinner.addView(up);
            TextView st = tv("Top", 12.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-2, -2);
            stlp.leftMargin = dp(5); st.setLayoutParams(stlp);
            sinner.addView(st);
            scrollTopPill.addView(sinner);
            FrameLayout.LayoutParams stpl = new FrameLayout.LayoutParams(-2, -2);
            stpl.gravity = Gravity.BOTTOM | Gravity.END;
            stpl.rightMargin = dp(16); stpl.bottomMargin = dp(150);
            scrollTopPill.setLayoutParams(stpl);
            scrollTopPill.setVisibility(View.GONE);
            pressAnim(scrollTopPill);
            scrollTopPill.setOnClickListener(v -> {
                Tab t = activeTab();
                if (t.wv != null) t.wv.evaluateJavascript(
                        "window.scrollTo({top:0,behavior:'smooth'})", null);
                showBars(true);
                scrollTopPill.setVisibility(View.GONE);
            });
            root.addView(scrollTopPill);

            // Performance HUD (default OFF)
            perfHud = new FrameLayout(this);
            perfHud.setBackgroundResource(R.drawable.bg_glass_pill_button);
            perfHud.setPadding(dp(11), dp(6), dp(11), dp(6));
            perfHud.setElevation(dp(14));
            perfHudText = tv("", 10.5f, 0xE6FFFFFF, true);
            perfHud.addView(perfHudText);
            FrameLayout.LayoutParams phl = new FrameLayout.LayoutParams(-2, -2);
            phl.gravity = Gravity.TOP | Gravity.START;
            phl.leftMargin = dp(12); phl.topMargin = dp(46);
            perfHud.setLayoutParams(phl);
            perfHud.setVisibility(View.GONE);
            root.addView(perfHud);
            updatePerfHud();

            // Omnibox typing -> suggestions (focus selectAll preserve)
            addressInput.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    showBars(true);
                    addressInput.post(() -> addressInput.selectAll());
                    scheduleSuggestions(60);
                    hyperLoadOnFocus();
                } else hideSuggestions();
            });
            addressInput.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                    if (addressInput.hasFocus()) { scheduleSuggestions(0); hyperLoadOnType(s.toString()); }
                }
                public void afterTextChanged(android.text.Editable s) {}
            });
        } catch (Exception ignored) {}
    }

    private void positionSuggestPanel() {
        if (suggestPanel == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) suggestPanel.getLayoutParams();
        int ime = Math.max(0, lastImeForSuggest);
        // Keyboard khula: panel search bar (ime+12, height 54) ke seedha upar.
        // Band: bottom zone ke upar.
        lp.bottomMargin = ime > dp(80) ? ime + dp(74) : dp(206);
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.42f);
        lp.height = -2;
        suggestPanel.setLayoutParams(lp);
        View child = suggestPanel.getChildAt(0);
        if (child != null) child.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
        suggestPanel.setMinimumHeight(0);
        // ScrollView ko max height se bandho taaki panel screen na ghire
        if (child != null) {
            child.measure(View.MeasureSpec.makeMeasureSpec(
                    getResources().getDisplayMetrics().widthPixels - dp(32), View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
            int h = Math.min(maxH, child.getMeasuredHeight());
            if (h > 0) child.setLayoutParams(new FrameLayout.LayoutParams(-1, h));
        }
    }
    private void hideSuggestions() {
        suggestSeq++;
        if (suggestRunnable != null) suggestHandler.removeCallbacks(suggestRunnable);
        if (suggestPanel != null) suggestPanel.setVisibility(View.GONE);
    }
    private void scheduleSuggestions(long delay) {
        if (suggestRunnable != null) suggestHandler.removeCallbacks(suggestRunnable);
        suggestRunnable = this::renderSuggestions;
        suggestHandler.postDelayed(suggestRunnable, delay);
    }
    private View suggestRow(int icon, String title, String sub, Runnable tap, Runnable append) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(6), dp(10));
        row.setMinimumHeight(dp(48));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(21), dp(21)));
        row.addView(iv);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
        mlp.leftMargin = dp(11); mid.setLayoutParams(mlp);
        TextView t = tv(title, 14, 0xFFFFFFFF, false);
        t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(t);
        if (sub != null) {
            TextView s = tv(sub, 11, 0x99FFFFFF, false);
            s.setMaxLines(1); s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(s);
        }
        row.addView(mid);
        if (append != null) {
            ImageView ar = new ImageView(this);
            ar.setImageResource(R.drawable.ic_arrow_up);
            ar.setRotation(45f);
            ar.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
            ar.setPadding(dp(10), dp(10), dp(10), dp(10));
            pressAnim(ar);
            ar.setOnClickListener(v -> append.run());
            row.addView(ar);
        }
        pressAnim(row);
        row.setOnClickListener(v -> { try { tap.run(); } catch (Exception ignored) {} });
        return row;
    }
    private void renderSuggestions() {
        try {
            if (suggestPanel == null || !addressInput.hasFocus()) return;
            String q = addressInput.getText().toString().trim();
            if (q.isEmpty()) { hideSuggestions(); return; }
            suggestList.removeAllViews();
            int rows = 0;
            // 1. Instant offline answer (calculator / conversion)
            SoraOmnibox.Answer ans = SoraOmnibox.instant(q);
            if (ans != null) {
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_menu_tile);
                card.setPadding(dp(14), dp(11), dp(14), dp(11));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.bottomMargin = dp(6); card.setLayoutParams(clp);
                card.addView(tv(ans.title, 12, 0x99FFFFFF, false));
                TextView val = tv(ans.value, 22, 0xFFFFFFFF, true);
                card.addView(val);
                card.addView(tv("Tap = copy", 11, 0xFF67E8F9, false));
                pressAnim(card);
                card.setOnClickListener(v -> { copyText(ans.value); toast("Jawab copy ho gaya: " + ans.value); });
                suggestList.addView(card); rows++;
            }
            if (q.startsWith("!")) {
                for (String[] b : SoraV12.bangList(this)) {
                    if (rows >= 8) break;
                    if (!b[0].startsWith(q.split(" ")[0].toLowerCase(Locale.US))) continue;
                    final String bang = b[0] + " ";
                    suggestList.addView(suggestRow(R.drawable.ic_bolt, b[0] + "  •  " + b[1],
                            "Bang shortcut — aage query likho", () -> {
                                addressInput.setText(bang);
                                addressInput.setSelection(bang.length());
                            }, null));
                    rows++;
                }
            }
            if (q.startsWith("/")) {
                suggestList.addView(suggestRow(R.drawable.ic_command, "Command Palette kholo",
                        "Tabs, bookmarks, notes, actions search karo", () -> {
                            hideSuggestions(); hideKeyboard(); addressInput.clearFocus();
                            showCommandPalette(q.substring(1).trim());
                        }, null));
                rows++;
            }
            String ql = q.toLowerCase(Locale.US);
            // 2. Switch to open tab
            for (int i = 0; i < tabs.size() && rows < 8; i++) {
                Tab t = tabs.get(i);
                if (i == currentTab && !onHome) continue;
                String hay = ((t.title == null ? "" : t.title) + " " + (t.url == null ? "" : t.url))
                        .toLowerCase(Locale.US);
                if (t.url != null && !t.url.isEmpty() && hay.contains(ql)) {
                    final int idx = i;
                    suggestList.addView(suggestRow(R.drawable.ic_tab,
                            "Switch to Tab: " + (t.title == null ? domainOf(t.url) : t.title),
                            domainOf(t.url), () -> {
                                hideSuggestions(); hideKeyboard(); addressInput.clearFocus();
                                switchToTab(idx); showWeb();
                            }, null));
                    rows++;
                }
            }
            // 3. Bookmarks + history (active profile lists)
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            for (String[] src : new String[][]{{"bookmarks", "Bookmark"}, {"history", "History"}}) {
                for (String[] e : readList(src[0])) {
                    if (rows >= 9) break;
                    if (e.length < 2 || !seen.add(e[1])) continue;
                    String hay = (e[0] + " " + e[1]).toLowerCase(Locale.US);
                    if (!hay.contains(ql)) continue;
                    final String url = e[1];
                    suggestList.addView(suggestRow(
                            src[0].equals("bookmarks") ? R.drawable.ic_bookmark : R.drawable.ic_history,
                            e[0], src[1] + " • " + domainOf(url),
                            () -> { hideSuggestions(); hideKeyboard(); addressInput.clearFocus(); openUrl(url); },
                            () -> { addressInput.setText(e[0]); addressInput.setSelection(e[0].length()); }));
                    rows++;
                }
            }
            if (rows > 0) {
                positionSuggestPanel();
                suggestPanel.setVisibility(View.VISIBLE);
                suggestPanel.bringToFront(); bottomZone.bringToFront();
            } else suggestPanel.setVisibility(View.GONE);
            // 4. Live suggestions (debounced 220ms, offline pe chup)
            final int seq = ++suggestSeq;
            suggestHandler.postDelayed(() -> fetchLiveSuggestions(q, seq), 220);
        } catch (Exception ignored) {}
    }
    private void fetchLiveSuggestions(String q, int seq) {
        if (q.length() < 2 || isLikelyUrl(q) || SoraOmnibox.instant(q) != null) return;
        io.execute(() -> {
            try {
                String url = "https://duckduckgo.com/ac/?q=" + URLEncoder.encode(q, "UTF-8") + "&type=list";
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(4000); c.setReadTimeout(4000);
                c.setRequestProperty("User-Agent", "SoraBrowser/8.0");
                InputStream in = null;
                try {
                    in = c.getInputStream();
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) > 0 && bos.size() < 65536) bos.write(buf, 0, n);
                    JSONArray a = new JSONArray(bos.toString("UTF-8"));
                    if (a.length() < 2) return;
                    JSONArray list = a.getJSONArray(1);
                    List<String> out = new ArrayList<>();
                    for (int i = 0; i < Math.min(5, list.length()); i++) {
                        String s = list.optString(i, "");
                        if (!s.isEmpty() && !s.equalsIgnoreCase(q)) out.add(s);
                    }
                    if (out.isEmpty()) return;
                    runOnUiThread(() -> {
                        try {
                            if (seq != suggestSeq || !addressInput.hasFocus()) return;
                            if (!addressInput.getText().toString().trim().equals(q)) return;
                            for (String s : out) {
                                suggestList.addView(suggestRow(R.drawable.ic_search, s, null,
                                        () -> {
                                            hideSuggestions(); hideKeyboard(); addressInput.clearFocus();
                                            addressInput.setText(s); performSearch();
                                        },
                                        () -> { addressInput.setText(s); addressInput.setSelection(s.length()); }));
                            }
                            positionSuggestPanel();
                            suggestPanel.setVisibility(View.VISIBLE);
                            suggestPanel.bringToFront(); bottomZone.bringToFront();
                        } catch (Exception ignored) {}
                    });
                } finally {
                    if (in != null) try { in.close(); } catch (Exception ignored) {}
                    c.disconnect();
                }
            } catch (Exception ignored) { /* offline: silent */ }
        });
    }

    // ---- Auto-hide bars on scroll ----
    private void onWebScroll(Tab tab, int scrollY, int dy) {
        try {
            if (tab != activeTab() || onHome || splitOn) return;
            if (!prefs.getBoolean("auto_hide_bars", true)) return;
            if (addressInput.hasFocus()) { showBars(true); return; }
            if (tabOverlay.getVisibility() == View.VISIBLE
                    || (sidebarScrim != null && sidebarScrim.getVisibility() == View.VISIBLE)
                    || (downloadsOverlay != null && downloadsOverlay.getVisibility() == View.VISIBLE)
                    || (lensOverlay != null && lensOverlay.getVisibility() == View.VISIBLE)) return;
            scrollAccum += dy;
            int threshold = dp(24);
            if (scrollY <= dp(8)) { showBars(true); scrollAccum = 0; }
            else if (scrollAccum > threshold) { hideBars(); scrollAccum = 0; }
            else if (scrollAccum < -threshold) { showBars(true); scrollAccum = 0; }
            if (scrollTopPill != null) {
                boolean deep = scrollY > dp(1200);
                if (deep && dy < 0 && scrollTopPill.getVisibility() != View.VISIBLE) {
                    scrollTopPill.setVisibility(View.VISIBLE);
                    scrollTopPill.setAlpha(0f);
                    scrollTopPill.animate().alpha(1f).setDuration(180).start();
                    scrollTopPill.bringToFront(); bottomZone.bringToFront();
                } else if (!deep) scrollTopPill.setVisibility(View.GONE);
            }
        } catch (Exception ignored) {}
    }
    private void hideBars() {
        if (barsHidden || bottomZone == null) return;
        barsHidden = true;
        float dist = bottomZone.getHeight() + dp(24);
        bottomZone.animate().translationY(dist).setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void showBars(boolean animate) {
        if (bottomZone == null) return;
        boolean was = barsHidden;
        barsHidden = false; scrollAccum = 0;
        if (animate && was)
            bottomZone.animate().translationY(0).setDuration(180)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        else { bottomZone.animate().cancel(); bottomZone.setTranslationY(0); }
    }

    // ---- Audio Booster & EQ (Web Audio injection, CORS-safe) ----
    private int[] eqBands() {
        int[] def = {0, 0, 0, 0, 0};
        try {
            String[] p = prefs.getString("eq_bands", "0,0,0,0,0").split(",");
            for (int i = 0; i < 5 && i < p.length; i++) def[i] = Integer.parseInt(p[i].trim());
        } catch (Exception ignored) {}
        return def;
    }
    private void applyEqToPage(boolean announce) {
        Tab t = activeTab();
        if (onHome || t.wv == null) { if (announce) toast("Pehle koi page kholo jisme video/audio ho"); return; }
        int gain = prefs.getInt("eq_gain", 100);
        int[] b = eqBands();
        String js = "(function(){try{"
            + "var ms=[].slice.call(document.querySelectorAll('video,audio'));"
            + "if(!ms.length)return 'nomedia';"
            + "var gain=" + (gain / 100.0) + ",bands=[" + b[0] + "," + b[1] + "," + b[2] + "," + b[3] + "," + b[4] + "],"
            + "freqs=[60,230,910,3600,14000],applied=0,skipped=0;"
            + "ms.forEach(function(m){try{"
            + "if(m.__soraEq){m.__soraEq.g.gain.value=gain;"
            + "m.__soraEq.f.forEach(function(fl,i){fl.gain.value=bands[i];});applied++;return;}"
            + "var src=m.currentSrc||m.src||'';var same=false;"
            + "try{same=!src||new URL(src,location.href).origin===location.origin;}catch(e){}"
            + "if(!same&&!m.crossOrigin){m.volume=Math.min(1,gain);skipped++;return;}"
            + "var ctx=m.__soraCtx||new (window.AudioContext||window.webkitAudioContext)();m.__soraCtx=ctx;"
            + "var node=ctx.createMediaElementSource(m);var prev=node;var filters=[];"
            + "freqs.forEach(function(fr,i){var fl=ctx.createBiquadFilter();fl.type='peaking';"
            + "fl.frequency.value=fr;fl.Q.value=1;fl.gain.value=bands[i];prev.connect(fl);prev=fl;filters.push(fl);});"
            + "var g=ctx.createGain();g.gain.value=gain;prev.connect(g);g.connect(ctx.destination);"
            + "m.__soraEq={g:g,f:filters};if(ctx.state==='suspended')ctx.resume();applied++;"
            + "}catch(e){try{m.volume=Math.min(1,gain);}catch(e2){}skipped++;}});"
            + "return 'ok:'+applied+':'+skipped;}catch(e){return 'err';}})()";
        t.wv.evaluateJavascript(js, v -> {
            if (!announce) return;
            String r = v == null ? "" : v.replace("\"", "");
            if (r.equals("nomedia")) toast("Is page pe video/audio nahi mila");
            else if (r.startsWith("ok:")) {
                String[] p = r.split(":");
                int skipped = p.length > 2 ? Integer.parseInt(p[2]) : 0;
                toast(skipped > 0
                        ? "Audio booster lag gaya (kuch cross-origin stream pe sirf volume safe mode)"
                        : "Audio booster lag gaya — " + gain + "%");
            } else toast("Audio booster is page pe nahi laga");
        });
    }
    private void showAudioEq() {
        try {
            UltraSheet u = ultraSheet("Audio Booster & EQ", "Volume 100%–200% • 5-band EQ • page ke video/audio pe lagta hai");
            TextView gainLabel = tv("Volume Boost: " + prefs.getInt("eq_gain", 100) + "%", 14, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams gllp = new LinearLayout.LayoutParams(-1, -2);
            gllp.topMargin = dp(10); gainLabel.setLayoutParams(gllp);
            u.list.addView(gainLabel);
            SeekBar gainSeek = new SeekBar(this);
            gainSeek.setMax(100); gainSeek.setProgress(prefs.getInt("eq_gain", 100) - 100);
            gainSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean user) {
                    gainLabel.setText("Volume Boost: " + (100 + p) + "%");
                    if (user) prefs.edit().putInt("eq_gain", 100 + p).apply();
                }
                public void onStartTrackingTouch(SeekBar s) {}
                public void onStopTrackingTouch(SeekBar s) { applyEqToPage(false); }
            });
            u.list.addView(gainSeek);
            TextView ph = tv("PRESETS", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(-1, -2);
            phlp.topMargin = dp(14); ph.setLayoutParams(phlp);
            u.list.addView(ph);
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false); hsv.setFadingEdgeLength(dp(24));
            LinearLayout presetRow = new LinearLayout(this);
            presetRow.setOrientation(LinearLayout.HORIZONTAL);
            presetRow.setPadding(0, 0, dp(24), 0);
            String[][] presets = {
                    {"Normal", "0,0,0,0,0", "100"},
                    {"Bass Boost", "8,5,0,-1,0", "130"},
                    {"Vocal Clarity", "-3,0,5,6,2", "120"},
                    {"Cinema", "6,2,-1,3,6", "150"},
                    {"Night Mode", "-6,-2,2,1,-4", "110"}};
            for (String[] pr : presets) {
                TextView chip = pillBtn(pr[0]);
                chip.setSingleLine(true);
                chip.setOnClickListener(v -> {
                    prefs.edit().putString("eq_bands", pr[1])
                            .putInt("eq_gain", Integer.parseInt(pr[2])).apply();
                    u.d.dismiss(); applyEqToPage(true); showAudioEq();
                });
                presetRow.addView(chip);
            }
            hsv.addView(presetRow);
            u.list.addView(hsv);
            String[] freqs = {"60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz"};
            int[] bands = eqBands();
            for (int i = 0; i < 5; i++) {
                final int idx = i;
                TextView bl = tv(freqs[i] + ": " + (bands[i] > 0 ? "+" : "") + bands[i] + " dB",
                        13, 0xE6FFFFFF, false);
                LinearLayout.LayoutParams bllp = new LinearLayout.LayoutParams(-1, -2);
                bllp.topMargin = dp(10); bl.setLayoutParams(bllp);
                u.list.addView(bl);
                SeekBar bs = new SeekBar(this);
                bs.setMax(24); bs.setProgress(bands[i] + 12);
                bs.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar s, int p, boolean user) {
                        int db = p - 12;
                        bl.setText(freqs[idx] + ": " + (db > 0 ? "+" : "") + db + " dB");
                        if (user) {
                            int[] cur = eqBands(); cur[idx] = db;
                            prefs.edit().putString("eq_bands",
                                    cur[0] + "," + cur[1] + "," + cur[2] + "," + cur[3] + "," + cur[4]).apply();
                        }
                    }
                    public void onStartTrackingTouch(SeekBar s) {}
                    public void onStopTrackingTouch(SeekBar s) { applyEqToPage(false); }
                });
                u.list.addView(bs);
            }
            u.list.addView(ultraBtn("Sleep Timer" + (SoraV11.sleepRemainingMs() > 0
                    ? " (" + SoraV11.formatCountdown(SoraV11.sleepRemainingMs()) + " bacha)" : ""),
                    () -> { u.d.dismiss(); showSleepTimerSheet(); }));
            TextView apply = ultraBtn("Is Page Pe Lagao", () -> applyEqToPage(true));
            u.list.addView(apply);
            TextView reset = ultraBtn("Reset (100%, flat EQ)", () -> {
                prefs.edit().putInt("eq_gain", 100).putString("eq_bands", "0,0,0,0,0").apply();
                applyEqToPage(true); u.d.dismiss();
            });
            u.list.addView(reset);
            u.d.show();
        } catch (Exception e) { toast("Audio sheet nahi khula"); }
    }

    // ---- User-Agent switcher ----
    private String uaString(String mode) {
        switch (mode) {
            case "ios": return "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1";
            case "windows": return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
            case "mac": return "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_4) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15";
            default: return null; // Sora Mobile = phone ka asli mobile UA
        }
    }
    private String uaLabel(String mode) {
        switch (mode) {
            case "ios": return "iOS Safari";
            case "windows": return "Windows Chrome (Desktop)";
            case "mac": return "macOS Safari";
            default: return "Sora Mobile (Default)";
        }
    }
    private void applyUaToAll() {
        String ua = uaString(prefs.getString("ua_mode", "mobile"));
        for (Tab t : tabs) if (t.wv != null) {
            boolean desk = siteBool(t.pageHost, "desktop", false);
            t.wv.getSettings().setUserAgentString(desk ? uaString("windows") : ua);
        }
        if (splitTab != null && splitTab.wv != null)
            splitTab.wv.getSettings().setUserAgentString(ua);
        desktopMode = "windows".equals(prefs.getString("ua_mode", "mobile"));
    }
    private void showUaSwitcher() {
        String cur = prefs.getString("ua_mode", "mobile");
        String[] modes = {"mobile", "ios", "windows", "mac"};
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++)
            labels[i] = (modes[i].equals(cur) ? "● " : "○ ") + uaLabel(modes[i]);
        showSimple("User-Agent Switcher",
                "Site ko lagega tum kis browser/device se aaye ho. Badalte hi page reload hoga.",
                labels, which -> {
                    prefs.edit().putString("ua_mode", modes[which]).apply();
                    applyUaToAll();
                    toast("User-Agent: " + uaLabel(modes[which]));
                    Tab t = activeTab();
                    if (!onHome && t.wv != null) t.wv.reload();
                });
    }

    // ---- Performance HUD ----
    private final Runnable perfTick = new Runnable() {
        public void run() {
            try {
                if (!prefs.getBoolean("perf_hud", false)) {
                    if (perfHud != null) perfHud.setVisibility(View.GONE);
                    return;
                }
                Runtime rt = Runtime.getRuntime();
                long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
                Tab t = tabs.isEmpty() ? null : activeTab();
                perfHudText.setText("RAM " + usedMb + " MB • Ads " + (t == null ? 0 : t.blockedPage)
                        + " • Tabs " + tabs.size());
                perfHud.setVisibility(View.VISIBLE);
                perfHud.bringToFront(); bottomZone.bringToFront();
            } catch (Exception ignored) {}
            perfHandler.postDelayed(this, 2000);
        }
    };
    private void updatePerfHud() {
        perfHandler.removeCallbacks(perfTick);
        if (prefs.getBoolean("perf_hud", false)) perfHandler.post(perfTick);
        else if (perfHud != null) perfHud.setVisibility(View.GONE);
    }



    // ================= v9 V5: HyperLoad / Predictive Back / Peek+PWA / Bilingual+Reading / Screenshot =================
    private SoraHyperLoad hyperLoad;
    private FrameLayout peekOverlay, pwaPill, backEdgePill;
    private WebView peekWv;
    private TextView pwaPillText, backEdgeText;
    private boolean bilingualOn;
    private String bilingualLang = "Hinglish";
    private String bilingualMode = "inline"; // inline | full
    private final java.util.HashSet<String> bilingualDone = new java.util.HashSet<>();
    private final java.util.ArrayDeque<String[]> bilingualQueue = new java.util.ArrayDeque<>();
    private boolean bilingualBusy;
    private FrameLayout listenBar;
    private TextView listenBarText;

    private void buildV9Overlays() {
        try {
            hyperLoad = new SoraHyperLoad(this);
            FrameLayout root = findViewById(R.id.root);
            // PWA install pill (bottom, bars ke upar)
            pwaPill = new FrameLayout(this);
            pwaPill.setBackgroundResource(R.drawable.bg_glass_static_web);
            pwaPill.setPadding(dp(14), dp(10), dp(10), dp(10));
            pwaPill.setElevation(dp(18));
            LinearLayout prow = new LinearLayout(this);
            prow.setOrientation(LinearLayout.HORIZONTAL); prow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView picon = new ImageView(this);
            picon.setImageResource(R.drawable.ic_add);
            picon.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
            prow.addView(picon);
            pwaPillText = tv("Install App", 13.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(0, -2, 1);
            ptlp.leftMargin = dp(10); pwaPillText.setLayoutParams(ptlp);
            prow.addView(pwaPillText);
            TextView pclose = tv("Band", 12, 0xB3FFFFFF, true);
            pclose.setPadding(dp(10), dp(6), dp(6), dp(6));
            pressAnim(pclose);
            pclose.setOnClickListener(v -> {
                Tab t = activeTab();
                if (t.pageHost != null)
                    prefs.edit().putBoolean("pwa_no_" + t.pageHost, true).apply();
                pwaPill.setVisibility(View.GONE);
            });
            prow.addView(pclose);
            pwaPill.addView(prow);
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, -2);
            plp.gravity = Gravity.BOTTOM;
            plp.leftMargin = dp(16); plp.rightMargin = dp(16); plp.bottomMargin = dp(206);
            pwaPill.setLayoutParams(plp);
            pwaPill.setVisibility(View.GONE);
            pressAnim(pwaPill);
            pwaPill.setOnClickListener(v -> { pwaPill.setVisibility(View.GONE); installCurrentPwa(); });
            root.addView(pwaPill);
            // Predictive back edge pill
            backEdgePill = new FrameLayout(this);
            backEdgePill.setBackgroundResource(R.drawable.bg_glass_pill_button);
            backEdgePill.setPadding(dp(12), dp(9), dp(14), dp(9));
            backEdgePill.setElevation(dp(20));
            LinearLayout brow2 = new LinearLayout(this);
            brow2.setOrientation(LinearLayout.HORIZONTAL); brow2.setGravity(Gravity.CENTER_VERTICAL);
            ImageView bicon = new ImageView(this);
            bicon.setImageResource(R.drawable.ic_back);
            bicon.setLayoutParams(new LinearLayout.LayoutParams(dp(17), dp(17)));
            brow2.addView(bicon);
            backEdgeText = tv("Back", 12.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams btlp2 = new LinearLayout.LayoutParams(-2, -2);
            btlp2.leftMargin = dp(6); backEdgeText.setLayoutParams(btlp2);
            brow2.addView(backEdgeText);
            backEdgePill.addView(brow2);
            FrameLayout.LayoutParams belp = new FrameLayout.LayoutParams(-2, -2);
            belp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
            belp.leftMargin = dp(10);
            backEdgePill.setLayoutParams(belp);
            backEdgePill.setVisibility(View.GONE);
            root.addView(backEdgePill);
            // Reading list listen mini player bar
            listenBar = new FrameLayout(this);
            listenBar.setBackgroundResource(R.drawable.bg_glass_static_web);
            listenBar.setPadding(dp(14), dp(10), dp(10), dp(10));
            listenBar.setElevation(dp(18));
            LinearLayout lrow = new LinearLayout(this);
            lrow.setOrientation(LinearLayout.HORIZONTAL); lrow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView licon = new ImageView(this);
            licon.setImageResource(R.drawable.ic_audio);
            licon.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
            lrow.addView(licon);
            listenBarText = tv("Sun rahe ho...", 13, 0xFFFFFFFF, true);
            listenBarText.setSingleLine(true);
            listenBarText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(0, -2, 1);
            ltlp.leftMargin = dp(10); listenBarText.setLayoutParams(ltlp);
            lrow.addView(listenBarText);
            TextView lstop = tv("Stop", 12.5f, 0xFFFF8FA3, true);
            lstop.setPadding(dp(12), dp(7), dp(8), dp(7));
            pressAnim(lstop);
            lstop.setOnClickListener(v -> {
                try { voice().stopSpeaking(); } catch (Exception ignored) {}
                listenBar.setVisibility(View.GONE);
            });
            lrow.addView(lstop);
            listenBar.addView(lrow);
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-1, -2);
            llp.gravity = Gravity.BOTTOM;
            llp.leftMargin = dp(16); llp.rightMargin = dp(16); llp.bottomMargin = dp(206);
            listenBar.setLayoutParams(llp);
            listenBar.setVisibility(View.GONE);
            root.addView(listenBar);
            registerPredictiveBack();
        } catch (Exception ignored) {}
    }

    // ---- 1. HyperLoad hooks ----
    private void hyperLoadOnFocus() {
        try {
            if (hyperLoad == null || incognitoMode) return;
            // Top history/bookmark origin pehle se garam
            for (String key : new String[]{"history", "bookmarks"}) {
                List<String[]> l = readList(key);
                if (!l.isEmpty() && l.get(0).length > 1) {
                    hyperLoad.preconnect(l.get(0)[1], false);
                    break;
                }
            }
            String q = addressInput.getText().toString().trim();
            if (isLikelyUrl(q)) hyperLoad.preconnect(normalize(q), false);
        } catch (Exception ignored) {}
    }
    private void hyperLoadOnType(String q) {
        try {
            if (hyperLoad == null) return;
            String t = q == null ? "" : q.trim();
            if (incognitoMode || t.isEmpty()) { hyperLoad.cancelPrefetch(); return; }
            if (isLikelyUrl(t)) {
                String url = normalize(t);
                hyperLoad.preconnect(url, false);
                hyperLoad.prefetch(java.util.Collections.singletonList(url), false);
            } else {
                // High-confidence bookmark/history match prefetch, baaki cancel
                String ql = t.toLowerCase(Locale.US);
                List<String> top = new ArrayList<>();
                for (String key : new String[]{"bookmarks", "history"}) {
                    for (String[] e : readList(key)) {
                        if (e.length < 2) continue;
                        String hay = (e[0] + " " + e[1]).toLowerCase(Locale.US);
                        if (hay.contains(ql) && e[1].startsWith("https://")) top.add(e[1]);
                        if (top.size() >= 2) break;
                    }
                    if (top.size() >= 2) break;
                }
                if (top.isEmpty()) hyperLoad.cancelPrefetch();
                else hyperLoad.prefetch(top, false);
            }
        } catch (Exception ignored) {}
    }
    private void showHyperLoadSheet() {
        try {
            UltraSheet u = ultraSheet("Hyper-Load Preloading",
                    "Page khulne se pehle connection garam + top result prefetch. HTTPS only, incognito me kabhi nahi.");
            u.list.addView(toggleRow("Hyper-Load Preloading", "Origin preconnect + smart prefetch",
                    prefs.getBoolean("hyperload", true), on -> {
                        prefs.edit().putBoolean("hyperload", on).apply();
                        if (!on && hyperLoad != null) hyperLoad.cancelPrefetch();
                        toast(on ? "Hyper-Load On" : "Hyper-Load Band");
                    }));
            u.list.addView(toggleRow("Wi-Fi Only", "Mobile data pe prefetch nahi hoga",
                    prefs.getBoolean("hyperload_wifi", false), on -> {
                        prefs.edit().putBoolean("hyperload_wifi", on).apply();
                        toast(on ? "Hyper-Load sirf Wi-Fi pe" : "Hyper-Load har net pe");
                    }));
            TextView note = tv("Data Saver on ho aur net metered ho to prefetch khud ruk jata hai. "
                    + "Query badalte hi purana prefetch cancel ho jata hai.", 12, 0x99FFFFFF, false);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = dp(12); note.setLayoutParams(nlp);
            u.list.addView(note);
            u.d.show();
        } catch (Exception ignored) { toast("Hyper-Load sheet nahi khula"); }
    }

    // ---- 2. Predictive Back ----
    private String backPreviewLabel() {
        try {
            if (peekOverlay != null && peekOverlay.getVisibility() == View.VISIBLE) return "Peek band";
            if (lensOverlay != null && lensOverlay.getVisibility() == View.VISIBLE) return "Lens band";
            if (findBar != null && findBar.getVisibility() == View.VISIBLE) return "Find band";
            if (sidebarScrim != null && sidebarScrim.getVisibility() == View.VISIBLE) return "Sidebar band";
            if (downloadsOverlay != null && downloadsOverlay.getVisibility() == View.VISIBLE) return "Downloads band";
            if (fullscreenView != null) return "Video band";
            if (tabOverlay.getVisibility() == View.VISIBLE) return "Tabs band";
            if (searchOverlay != null && searchOverlay.getVisibility() == View.VISIBLE) return "Sora Home";
            if (!onHome && webView != null && webView.canGoBack()) {
                String t = webView.getTitle();
                return t != null && !t.isEmpty() ? t : "Pichla page";
            }
            if (!onHome) return "Sora Home";
        } catch (Exception ignored) {}
        return "Band karo";
    }
    private void registerPredictiveBack() {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        new android.window.OnBackInvokedCallback() {
                            public void onBackStarted(android.window.BackEvent e) {
                                showBackPreview(e.getSwipeEdge(), 0f);
                            }
                            public void onBackProgressed(android.window.BackEvent e) {
                                showBackPreview(e.getSwipeEdge(), e.getProgress());
                            }
                            public void onBackCancelled() { hideBackPreview(); }
                            public void onBackInvoked() { hideBackPreview(); handleBack(); }
                        });
            } else if (Build.VERSION.SDK_INT >= 33) {
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        () -> handleBack());
            }
            // Android 12- : onBackPressed fallback (handleBack) pehle jaisa
        } catch (Exception ignored) {}
    }
    private void showBackPreview(int edge, float progress) {
        try {
            if (backEdgePill == null) return;
            backEdgeText.setText(backPreviewLabel());
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) backEdgePill.getLayoutParams();
            boolean right = edge == android.window.BackEvent.EDGE_RIGHT;
            lp.gravity = Gravity.CENTER_VERTICAL | (right ? Gravity.END : Gravity.START);
            lp.leftMargin = right ? 0 : dp(10);
            lp.rightMargin = right ? dp(10) : 0;
            backEdgePill.setLayoutParams(lp);
            backEdgePill.setVisibility(View.VISIBLE);
            backEdgePill.setAlpha(0.35f + 0.65f * Math.min(1f, progress * 1.6f));
            backEdgePill.setTranslationX((right ? -1 : 1) * progress * dp(26));
            backEdgePill.bringToFront();
            // Root halka scale — native predictive feel, content distort nahi
            View root = findViewById(R.id.root);
            float sc = 1f - 0.045f * Math.min(1f, progress);
            root.setScaleX(sc); root.setScaleY(sc);
            root.setTranslationX((right ? -1 : 1) * progress * dp(14));
        } catch (Exception ignored) {}
    }
    private void hideBackPreview() {
        try {
            if (backEdgePill != null) {
                backEdgePill.setVisibility(View.GONE);
                backEdgePill.setTranslationX(0);
            }
            View root = findViewById(R.id.root);
            root.animate().scaleX(1f).scaleY(1f).translationX(0).setDuration(160).start();
        } catch (Exception ignored) {}
    }

    // ---- 3. Peek Link + context menu ----
    private boolean onWebLongPress(Tab tab) {
        try {
            if (tab.wv == null) return false;
            WebView.HitTestResult hit = tab.wv.getHitTestResult();
            if (hit == null) return false;
            int type = hit.getType();
            String extra = hit.getExtra();
            if (extra == null || extra.isEmpty()) return false;
            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                    || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    || type == WebView.HitTestResult.IMAGE_TYPE
                    || type == WebView.HitTestResult.EMAIL_TYPE) {
                String url = type == WebView.HitTestResult.EMAIL_TYPE ? "mailto:" + extra : extra;
                try { tab.wv.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); } catch (Exception ignored) {}
                if (url.startsWith("http")) showPeek(url);
                else showLinkContext(url);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }
    private void showPeek(String url) {
        try {
            closePeek();
            FrameLayout root = findViewById(R.id.root);
            peekOverlay = new FrameLayout(this);
            peekOverlay.setBackgroundColor(0x9905070D);
            peekOverlay.setElevation(dp(30));
            peekOverlay.setOnClickListener(v -> closePeek());
            int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.82f);
            int h = (int) (getResources().getDisplayMetrics().heightPixels * 0.82f);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundResource(R.drawable.bg_smoked_sheet);
            panel.setElevation(dp(24));
            panel.setOnClickListener(v -> {});
            // Header: favicon + title/domain + close
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(dp(14), dp(12), dp(10), dp(10));
            ImageView fav = new ImageView(this);
            fav.setLayoutParams(new LinearLayout.LayoutParams(dp(22), dp(22)));
            loadFavicon(fav, domainOf(url));
            head.addView(fav);
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
            mlp.leftMargin = dp(10); mid.setLayoutParams(mlp);
            TextView title = tv(domainOf(url), 14.5f, 0xFFFFFFFF, true);
            title.setSingleLine(true); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(title);
            TextView urlTv = tv(url, 11, 0x99FFFFFF, false);
            urlTv.setSingleLine(true); urlTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(urlTv);
            head.addView(mid);
            ImageView close = new ImageView(this);
            close.setImageResource(R.drawable.ic_close);
            close.setBackgroundResource(R.drawable.bg_glass_circle);
            close.setPadding(dp(9), dp(9), dp(9), dp(9));
            close.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
            pressAnim(close);
            close.setOnClickListener(v -> closePeek());
            head.addView(close);
            panel.addView(head);
            // Preview WebView (ad-blocker ke saath)
            peekWv = new WebView(this);
            peekWv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            WebSettings ws = peekWv.getSettings();
            ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true);
            ws.setLoadWithOverviewMode(true); ws.setUseWideViewPort(true);
            ws.setMediaPlaybackRequiresUserGesture(true);
            final String pageHost = domainOf(url);
            peekWv.setWebViewClient(new WebViewClient() {
                public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                    if (!req.isForMainFrame()) {
                        String host = req.getUrl().getHost();
                        if (SoraAdBlocker.get(MainActivity.this).shouldBlock(host, pageHost)) {
                            recordBlock(activeTab());
                            return new WebResourceResponse("text/plain", "utf-8",
                                    new ByteArrayInputStream("".getBytes()));
                        }
                    }
                    return null;
                }
                public void onPageFinished(WebView v, String u) {
                    if (v.getTitle() != null && !v.getTitle().isEmpty()) title.setText(v.getTitle());
                }
            });
            panel.addView(peekWv, new LinearLayout.LayoutParams(-1, 0, 1));
            // Bottom actions
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(dp(10), dp(10), dp(10), dp(12));
            TextView open = pillBtn("Open");
            open.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            open.setOnClickListener(v -> { closePeek(); openUrl(url); });
            actions.addView(open);
            TextView copy = pillBtn("Copy");
            copy.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            copy.setOnClickListener(v -> copyText(url));
            actions.addView(copy);
            TextView more = pillBtn("More");
            more.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            more.setOnClickListener(v -> showLinkContext(url));
            actions.addView(more);
            panel.addView(actions);
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(w, h);
            plp.gravity = Gravity.CENTER;
            peekOverlay.addView(panel, plp);
            root.addView(peekOverlay, new FrameLayout.LayoutParams(-1, -1));
            panel.setScaleX(0.92f); panel.setScaleY(0.92f); panel.setAlpha(0f);
            panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            peekWv.loadUrl(url);
        } catch (Exception e) { toast("Peek nahi khula"); }
    }
    private void closePeek() {
        try {
            if (peekWv != null) {
                peekWv.stopLoading();
                if (peekWv.getParent() instanceof ViewGroup)
                    ((ViewGroup) peekWv.getParent()).removeView(peekWv);
                peekWv.destroy();
                peekWv = null;
            }
            if (peekOverlay != null) {
                if (peekOverlay.getParent() instanceof ViewGroup)
                    ((ViewGroup) peekOverlay.getParent()).removeView(peekOverlay);
                peekOverlay = null;
            }
        } catch (Exception ignored) {}
    }
    private void showLinkContext(String url) {
        String[] labels = {"Peek Preview", "Open", "New Tab me kholo", "Background Tab",
                "Split Screen me kholo", "Copy Link", "Download"};
        showSimple(domainOf(url), url, labels, which -> {
            switch (which) {
                case 0: showPeek(url); break;
                case 1: closePeek(); openUrl(url); break;
                case 2: closePeek(); newTab(incognitoMode); openUrl(url); break;
                case 3: {
                    closePeek();
                    Tab nt = new Tab(incognitoMode);
                    nt.url = url; nt.title = domainOf(url);
                    tabs.add(nt);
                    createTabWebView(nt);
                    if (nt.wv != null) nt.wv.loadUrl(url);
                    updateTabUi();
                    toast("Background tab me khul raha hai");
                    break;
                }
                case 4: {
                    closePeek();
                    if (!splitOn) toggleSplit();
                    activePane = 1;
                    openUrl(url);
                    break;
                }
                case 5: copyText(url); break;
                case 6: closePeek(); startDownload(url, null, null, null); break;
            }
        });
    }

    // ---- 3b. PWA detect + install shortcut ----
    private void detectPwa(Tab tab, WebView v, String url) {
        try {
            if (tab != activeTab() || onHome || url == null || !url.startsWith("http")) return;
            v.evaluateJavascript(
                "(function(){try{var m=document.querySelector('link[rel=\"manifest\"]');"
                + "var t=document.querySelector('meta[name=\"theme-color\"]');"
                + "var i=document.querySelector('link[rel=\"apple-touch-icon\"],link[rel=\"icon\"]');"
                + "return JSON.stringify({manifest:m?m.href:'',theme:t?t.content:'',"
                + "icon:i?i.href:'',name:document.title||''});}catch(e){return '{}';}})()",
                value -> {
                    try {
                        Object o = new org.json.JSONTokener(value).nextValue();
                        if (!(o instanceof String)) return;
                        JSONObject j = new JSONObject((String) o);
                        tab.pwaManifest = j.optString("manifest", "");
                        tab.pwaTheme = j.optString("theme", "");
                        tab.pwaIcon = j.optString("icon", "");
                        tab.pwaName = j.optString("name", "");
                        if (tab.pwaManifest == null || tab.pwaManifest.isEmpty()) {
                            if (pwaPill != null) pwaPill.setVisibility(View.GONE);
                            return;
                        }
                        if (tab.incognito) return;
                        String host = tab.pageHost;
                        if (host != null && (prefs.getBoolean("pwa_no_" + host, false)
                                || prefs.getBoolean("pwa_done_" + host, false))) return;
                        if (pwaPill != null) {
                            String nm = tab.pwaName != null && !tab.pwaName.isEmpty()
                                    ? tab.pwaName : domainOf(url);
                            if (nm.length() > 28) nm = nm.substring(0, 28);
                            pwaPillText.setText("Install App • " + nm);
                            pwaPill.setVisibility(View.VISIBLE);
                            pwaPill.bringToFront(); bottomZone.bringToFront();
                        }
                    } catch (Exception ignored) {}
                });
        } catch (Exception ignored) {}
    }
    private void installCurrentPwa() {
        Tab tab = activeTab();
        if (onHome || tab.url == null || !tab.url.startsWith("http")) {
            toast("Pehle koi website kholo, phir Install App dabao");
            return;
        }
        final String pageUrl = tab.url;
        final String manifestUrl = tab.pwaManifest;
        final String fallbackName = tab.pwaName != null && !tab.pwaName.isEmpty()
                ? tab.pwaName : domainOf(pageUrl);
        final String fallbackIcon = tab.pwaIcon;
        final String theme = tab.pwaTheme;
        toast("App taiyaar ho raha hai...");
        io.execute(() -> {
            String name = fallbackName, iconUrl = fallbackIcon, startUrl = pageUrl;
            try {
                if (manifestUrl != null && manifestUrl.startsWith("http")) {
                    HttpURLConnection c = (HttpURLConnection) new URL(manifestUrl).openConnection();
                    c.setConnectTimeout(8000); c.setReadTimeout(8000);
                    c.setRequestProperty("User-Agent", "SoraBrowser/9.0");
                    StringBuilder sb = new StringBuilder();
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[4096]; int n;
                        while ((n = in.read(buf)) > 0 && sb.length() < 262144)
                            sb.append(new String(buf, 0, n, "UTF-8"));
                    } finally { c.disconnect(); }
                    JSONObject m = new JSONObject(sb.toString());
                    name = m.optString("short_name", m.optString("name", fallbackName));
                    String start = m.optString("start_url", "");
                    if (!start.isEmpty()) {
                        try { startUrl = new URL(new URL(manifestUrl), start).toString(); }
                        catch (Exception ignored) {}
                    }
                    JSONArray icons = m.optJSONArray("icons");
                    int best = -1;
                    if (icons != null) for (int i = 0; i < icons.length(); i++) {
                        JSONObject ic = icons.optJSONObject(i);
                        if (ic == null) continue;
                        String src = ic.optString("src", "");
                        if (src.isEmpty() || src.endsWith(".svg")) continue;
                        int size = 0;
                        try { size = Integer.parseInt(ic.optString("sizes", "0").split("x")[0].trim()); }
                        catch (Exception ignored) {}
                        if (size >= best) {
                            best = size;
                            try { iconUrl = new URL(new URL(manifestUrl), src).toString(); }
                            catch (Exception ignored) { iconUrl = src; }
                        }
                    }
                }
            } catch (Exception ignored) {}
            Bitmap iconBmp = null;
            try {
                if (iconUrl != null && iconUrl.startsWith("http")) {
                    HttpURLConnection c = (HttpURLConnection) new URL(iconUrl).openConnection();
                    c.setConnectTimeout(8000); c.setReadTimeout(8000);
                    try (InputStream in = c.getInputStream()) {
                        iconBmp = BitmapFactory.decodeStream(in);
                    } finally { c.disconnect(); }
                }
            } catch (Exception ignored) {}
            final String fName = name, fStart = startUrl;
            final Bitmap fIcon = iconBmp;
            runOnUiThread(() -> pinWebAppShortcut(fName, fStart, theme, fIcon, tab.pageHost));
        });
    }
    private void pinWebAppShortcut(String name, String url, String theme, Bitmap iconBmp, String host) {
        try {
            if (Build.VERSION.SDK_INT < 26) { toast("Shortcut is Android pe support nahi"); return; }
            android.content.pm.ShortcutManager sm =
                    (android.content.pm.ShortcutManager) getSystemService(SHORTCUT_SERVICE);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                toast("Launcher shortcut support nahi karta — site bookmark kar diya");
                addShortcutFallback(name, url);
                return;
            }
            Intent open = new Intent(this, SoraWebAppActivity.class);
            open.setAction(Intent.ACTION_VIEW);
            open.putExtra("url", url);
            open.putExtra("name", name);
            if (theme != null) open.putExtra("theme", theme);
            android.graphics.drawable.Icon icon;
            if (iconBmp != null) {
                Bitmap scaled = Bitmap.createScaledBitmap(iconBmp, 192, 192, true);
                icon = android.graphics.drawable.Icon.createWithAdaptiveBitmap(scaled);
            } else {
                icon = android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_globe);
            }
            String id = "pwa_" + Math.abs(url.hashCode());
            android.content.pm.ShortcutInfo info =
                    new android.content.pm.ShortcutInfo.Builder(this, id)
                            .setShortLabel(name.length() > 24 ? name.substring(0, 24) : name)
                            .setLongLabel(name)
                            .setIcon(icon)
                            .setIntent(open)
                            .build();
            boolean sent = sm.requestPinShortcut(info, null);
            if (host != null) prefs.edit().putBoolean("pwa_done_" + host, true).apply();
            addShortcutFallback(name, url);
            toast(sent ? "Home screen pe app shortcut bhej diya — launcher pe confirm karo"
                    : "Shortcut request nahi gaya — Sora home dock me add kar diya");
        } catch (Exception e) {
            addShortcutFallback(name, url);
            toast("Sora home dock me shortcut add kar diya");
        }
    }
    private void addShortcutFallback(String name, String url) {
        try {
            List<Shortcut> custom = customShortcuts();
            for (Shortcut c : custom) if (c.url.equals(url)) return;
            if (custom.size() >= 5) custom.remove(0);
            custom.add(new Shortcut(name, url));
            saveCustom(custom); buildShortcuts();
        } catch (Exception ignored) {}
    }

    // ---- 4. Bilingual translator (inline batches + full replace) ----
    public class TranslateBridge {
        private final Tab tab;
        TranslateBridge(Tab t) { tab = t; }
        @android.webkit.JavascriptInterface
        public void onVisible(String json) {
            runOnUiThread(() -> {
                try {
                    if (!bilingualOn || tab != activeTab()) return;
                    JSONArray a = new JSONArray(json);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        String id = o.optString("id", ""), text = o.optString("text", "").trim();
                        if (id.isEmpty() || text.length() < 2 || bilingualDone.contains(id)) continue;
                        bilingualDone.add(id);
                        bilingualQueue.add(new String[]{id, text});
                    }
                    pumpBilingual();
                } catch (Exception ignored) {}
            });
        }
    }
    private void showBilingualSheet() {
        if (onHome) { toast("Pehle koi page kholo"); return; }
        String[] langs = {"Hinglish", "Hindi", "Odia", "English"};
        String[] labels = new String[langs.length + 3];
        for (int i = 0; i < langs.length; i++)
            labels[i] = "Bilingual • " + langs[i] + (bilingualOn && langs[i].equals(bilingualLang) ? " (ON)" : "");
        labels[langs.length] = "Full Replace • " + bilingualLang + " (poora page badal do)";
        labels[langs.length + 1] = "Original wapas lao (translation hatao)";
        labels[langs.length + 2] = "Translate Page (purana ek-jawab style)";
        showSimple("Bilingual Translator",
                "Inline: original ke neeche translation accent bar ke saath, scroll pe batches me aata rahega. "
                + "DeepL key ho to DeepL, warna AI router. Key na ho to fake translation nahi milega.",
                labels, which -> {
                    if (which < langs.length) {
                        bilingualLang = langs[which];
                        bilingualMode = "inline";
                        bilingualOn = true;
                        startBilingual(activeTab(), true);
                    } else if (which == langs.length) {
                        bilingualMode = "full";
                        bilingualOn = true;
                        startBilingual(activeTab(), true);
                    } else if (which == langs.length + 1) {
                        removeBilingual();
                    } else {
                        showTranslatePage();
                    }
                });
    }
    private void startBilingual(Tab tab, boolean announce) {
        try {
            if (tab == null || tab.wv == null || onHome) return;
            bilingualDone.clear();
            bilingualQueue.clear();
            bilingualBusy = false;
            String js = "(function(){try{"
                + "if(!document.getElementById('sora-tr-style')){var st=document.createElement('style');"
                + "st.id='sora-tr-style';st.textContent='.sora-tr{border-left:3px solid #22D3EE;"
                + "padding:2px 0 2px 10px;margin:4px 0 10px;opacity:.92;font-size:.96em;line-height:1.55}';"
                + "document.head.appendChild(st);}"
                + "var els=document.querySelectorAll('p,h1,h2,h3,h4,li,blockquote,figcaption,td,th');"
                + "var out=[],n=0;"
                + "window.__soraTrEls=window.__soraTrEls||{};"
                + "els.forEach(function(el){var t=(el.innerText||'').trim();"
                + "if(t.length<2||t.length>600)return;"
                + "if(el.querySelector('p,h1,h2,h3,li'))return;"
                + "var id=el.getAttribute('data-sora-tid');"
                + "if(!id){id='t'+(++n)+'_'+Math.random().toString(36).slice(2,7);el.setAttribute('data-sora-tid',id);}"
                + "window.__soraTrEls[id]=el;"
                + "var r=el.getBoundingClientRect();"
                + "if(r.bottom>-200&&r.top<innerHeight+600)out.push({id:id,text:t});"
                + "});"
                + "if(window.__soraTrObs)window.__soraTrObs.disconnect();"
                + "if(window.IntersectionObserver&&window.SoraTranslateBridge){"
                + "var pending={},timer=null;"
                + "window.__soraTrObs=new IntersectionObserver(function(entries){"
                + "entries.forEach(function(en){if(!en.isIntersecting)return;"
                + "var el=en.target,id=el.getAttribute('data-sora-tid');"
                + "if(!id||el.getAttribute('data-sora-done'))return;"
                + "pending[id]=(el.innerText||'').trim();});"
                + "clearTimeout(timer);timer=setTimeout(function(){"
                + "var arr=Object.keys(pending).map(function(k){return{id:k,text:pending[k]};});"
                + "pending={};if(arr.length)try{SoraTranslateBridge.onVisible(JSON.stringify(arr));}catch(e){}"
                + "},350);},{rootMargin:'600px'});"
                + "els.forEach(function(el){if(el.getAttribute('data-sora-tid'))window.__soraTrObs.observe(el);});"
                + "}"
                + "return JSON.stringify(out.slice(0,40));}catch(e){return '[]';}})()";
            tab.wv.evaluateJavascript(js, value -> {
                try {
                    Object o = new org.json.JSONTokener(value).nextValue();
                    if (!(o instanceof String)) return;
                    JSONArray a = new JSONArray((String) o);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject item = a.optJSONObject(i);
                        if (item == null) continue;
                        String id = item.optString("id", ""), text = item.optString("text", "").trim();
                        if (id.isEmpty() || text.length() < 2 || bilingualDone.contains(id)) continue;
                        bilingualDone.add(id);
                        bilingualQueue.add(new String[]{id, text});
                    }
                    if (announce)
                        toast(bilingualQueue.isEmpty()
                                ? "Is page pe translate karne layak text nahi mila"
                                : "Bilingual " + bilingualLang + " shuru — scroll karte jao, batches aate rahenge");
                    pumpBilingual();
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }
    private void pumpBilingual() {
        if (bilingualBusy || !bilingualOn || bilingualQueue.isEmpty()) return;
        bilingualBusy = true;
        List<String[]> batch = new ArrayList<>();
        int chars = 0;
        while (!bilingualQueue.isEmpty() && batch.size() < 12 && chars < 3500) {
            String[] item = bilingualQueue.poll();
            batch.add(item);
            chars += item[1].length();
        }
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < batch.size(); i++) {
            if (i > 0) joined.append("\n@@@SORA@@@\n");
            joined.append(batch.get(i)[1]);
        }
        voice().translate(joined.toString(), bilingualLang, (out, error) -> {
            bilingualBusy = false;
            if (!bilingualOn) return;
            if (error != null || out == null) {
                toast(error != null ? error : "Translation nahi hua — API Hub me key check karo");
                bilingualOn = false;
                return;
            }
            String clean = out.replaceAll("\\n\\n— .*", "").trim();
            String[] parts = clean.split("@@@SORA@@@");
            if (parts.length == batch.size()) {
                for (int i = 0; i < batch.size(); i++)
                    applyBilingual(batch.get(i)[0], parts[i].trim());
                pumpBilingual();
            } else {
                // Marker bigda — ek-ek karke sahi lagao (batch chhota rakha hai)
                translateSingles(batch, 0);
            }
        });
    }
    private void translateSingles(List<String[]> batch, int idx) {
        if (!bilingualOn || idx >= batch.size()) { pumpBilingual(); return; }
        bilingualBusy = true;
        voice().translate(batch.get(idx)[1], bilingualLang, (out, error) -> {
            bilingualBusy = false;
            if (error == null && out != null)
                applyBilingual(batch.get(idx)[0], out.replaceAll("\\n\\n— .*", "").trim());
            translateSingles(batch, idx + 1);
        });
    }
    private void applyBilingual(String id, String translated) {
        try {
            Tab tab = activeTab();
            if (tab.wv == null || translated == null || translated.isEmpty()) return;
            String safeId = id.replace("'", "");
            String safeText = JSONObject.quote(translated);
            String js;
            if ("full".equals(bilingualMode)) {
                js = "(function(){var el=(window.__soraTrEls||{})['" + safeId + "'];"
                    + "if(!el)return;if(!el.getAttribute('data-sora-orig'))"
                    + "el.setAttribute('data-sora-orig',el.innerText);"
                    + "el.innerText=" + safeText + ";el.setAttribute('data-sora-done','1');})()";
            } else {
                js = "(function(){var el=(window.__soraTrEls||{})['" + safeId + "'];"
                    + "if(!el||el.getAttribute('data-sora-done'))return;"
                    + "el.setAttribute('data-sora-done','1');"
                    + "var d=document.createElement('div');d.className='sora-tr';"
                    + "d.innerText=" + safeText + ";"
                    + "el.parentNode.insertBefore(d,el.nextSibling);})()";
            }
            tab.wv.evaluateJavascript(js, null);
        } catch (Exception ignored) {}
    }
    private void removeBilingual() {
        bilingualOn = false;
        bilingualQueue.clear();
        bilingualDone.clear();
        try {
            Tab tab = activeTab();
            if (tab.wv != null) tab.wv.evaluateJavascript(
                "(function(){document.querySelectorAll('.sora-tr').forEach(function(d){d.remove();});"
                + "document.querySelectorAll('[data-sora-orig]').forEach(function(el){"
                + "el.innerText=el.getAttribute('data-sora-orig');el.removeAttribute('data-sora-orig');});"
                + "document.querySelectorAll('[data-sora-done]').forEach(function(el){"
                + "el.removeAttribute('data-sora-done');});"
                + "if(window.__soraTrObs)window.__soraTrObs.disconnect();})()", null);
        } catch (Exception ignored) {}
        toast("Original page wapas aa gaya");
    }

    // ---- 4b. Reading List (unread/read, reader, listen mini player) ----
    private JSONArray readingListJson() {
        try { return new JSONArray(prefs.getString("reading_list", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
    private void saveReadingList(JSONArray a) {
        prefs.edit().putString("reading_list", a.toString()).apply();
    }
    private int unreadReadingCount() {
        JSONArray a = readingListJson();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optBoolean("read", false)) n++;
        }
        return n;
    }
    private void addCurrentToReading() {
        Tab tab = activeTab();
        if (onHome || tab.url == null || !tab.url.startsWith("http")) {
            toast("Pehle koi page kholo");
            return;
        }
        try {
            JSONArray a = readingListJson();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && tab.url.equals(o.optString("u"))) {
                    toast("Ye page Reading List me pehle se hai");
                    return;
                }
            }
            JSONArray out = new JSONArray();
            JSONObject o = new JSONObject();
            o.put("t", tab.title != null && !tab.title.isEmpty() ? tab.title : domainOf(tab.url));
            o.put("u", tab.url);
            o.put("read", false);
            o.put("ts", System.currentTimeMillis());
            out.put(o);
            for (int i = 0; i < a.length(); i++) out.put(a.get(i));
            saveReadingList(out);
            toast("Reading List me save ho gaya");
        } catch (Exception ignored) { toast("Save nahi hua"); }
    }
    private void showReadingList() {
        try {
            UltraSheet u = ultraSheet("Reading List",
                    unreadReadingCount() + " unread • tap = kholo, Listen = suno");
            u.list.addView(ultraBtn("Current page Reading List me dalo", () -> {
                addCurrentToReading();
                u.d.dismiss();
                showReadingList();
            }));
            JSONArray a = readingListJson();
            if (a.length() == 0) {
                TextView empty = tv("Abhi khaali hai. Koi article kholo aur upar wale button se save karo.",
                        13, 0xB3FFFFFF, false);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
                elp.topMargin = dp(14); empty.setLayoutParams(elp);
                u.list.addView(empty);
            }
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                final int idx = i;
                final String title = o.optString("t", domainOf(o.optString("u")));
                final String url = o.optString("u");
                final boolean read = o.optBoolean("read", false);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_menu_tile);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.topMargin = dp(10); card.setLayoutParams(clp);
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
                ImageView fav = new ImageView(this);
                fav.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
                loadFavicon(fav, domainOf(url));
                head.addView(fav);
                TextView badge = tv(read ? "  READ" : "  UNREAD", 10.5f,
                        read ? 0x99FFFFFF : 0xFF67E8F9, true);
                head.addView(badge);
                card.addView(head);
                TextView t = tv(title, 14.5f, 0xFFFFFFFF, true);
                t.setMaxLines(2); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
                tlp.topMargin = dp(7); t.setLayoutParams(tlp);
                card.addView(t);
                card.addView(tv(domainOf(url), 11.5f, 0x99FFFFFF, false));
                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
                alp.topMargin = dp(8); actions.setLayoutParams(alp);
                actions.addView(smallBtn("Kholo", R.drawable.ic_globe, () -> {
                    markReading(idx, true);
                    u.d.dismiss();
                    openUrl(url);
                }));
                actions.addView(smallBtn("Reader", R.drawable.ic_text, () -> {
                    markReading(idx, true);
                    u.d.dismiss();
                    openUrl(url);
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (!readerOn) toggleReader();
                    }, 1600);
                }));
                actions.addView(smallBtn("Listen", R.drawable.ic_audio, () -> {
                    markReading(idx, true);
                    u.d.dismiss();
                    listenReading(url, title);
                }));
                actions.addView(smallBtn(read ? "Unread" : "Read", R.drawable.ic_check, () -> {
                    markReading(idx, !read);
                    u.d.dismiss();
                    showReadingList();
                }));
                actions.addView(smallBtn("Delete", R.drawable.ic_delete, () -> {
                    try {
                        JSONArray cur = readingListJson();
                        JSONArray out = new JSONArray();
                        for (int j = 0; j < cur.length(); j++) if (j != idx) out.put(cur.get(j));
                        saveReadingList(out);
                    } catch (Exception ignored) {}
                    u.d.dismiss();
                    showReadingList();
                }));
                card.addView(actions);
                pressAnim(card);
                card.setOnClickListener(v -> {
                    markReading(idx, true);
                    u.d.dismiss();
                    openUrl(url);
                });
                u.list.addView(card);
            }
            u.d.show();
        } catch (Exception e) { toast("Reading List nahi khula"); }
    }
    private void markReading(int idx, boolean read) {
        try {
            JSONArray a = readingListJson();
            JSONObject o = a.optJSONObject(idx);
            if (o != null) { o.put("read", read); saveReadingList(a); }
        } catch (Exception ignored) {}
    }
    private void listenReading(String url, String title) {
        Tab tab = activeTab();
        boolean samePage = !onHome && url.equals(tab.url);
        if (samePage) {
            extractPageText(text -> startListenBar(title, text));
            return;
        }
        toast("Page khul raha hai, phir sunata hun...");
        openUrl(url);
        new Handler(Looper.getMainLooper()).postDelayed(
                () -> extractPageText(text -> startListenBar(title, text)), 2200);
    }
    private void startListenBar(String title, String text) {
        if (text == null || text.trim().isEmpty()) {
            toast("Page se text nahi mila — load hone do, phir Listen dabao");
            return;
        }
        if (listenBar != null) {
            listenBarText.setText(title);
            listenBar.setVisibility(View.VISIBLE);
            listenBar.bringToFront(); bottomZone.bringToFront();
        }
        voice().speak(text, (info, error) -> {
            if (error != null) {
                toast(error);
                if (listenBar != null) listenBar.setVisibility(View.GONE);
            } else if (info != null) toast(info);
        });
    }

    // ---- 5. Screenshot: visible / full-page (cap 12000, RGB565) + editor ----
    private void showScreenshotSheet() {
        if (onHome || webView == null) { toast("Pehle koi page kholo"); return; }
        if (incognitoMode) { toast("Incognito me screenshot band hai"); return; }
        showSimple("Screenshot", "Kaunsa screenshot lun? Editor me crop, pen, highlight, blur, text milega.",
                new String[]{"Visible page", "Full page (poora scroll)"},
                which -> captureScreenshot(which == 1));
    }
    private void captureScreenshot(boolean fullPage) {
        try {
            Tab tab = activeTab();
            if (tab.wv == null) { toast("Page nahi mila"); return; }
            toast(fullPage ? "Full page capture ho raha hai..." : "Screenshot le raha hun...");
            if (!fullPage) {
                Bitmap shot = drawWebViewBitmap(tab.wv, tab.wv.getWidth(), tab.wv.getHeight());
                openShotEditor(shot);
                return;
            }
            tab.wv.evaluateJavascript(
                "(function(){return JSON.stringify({h:Math.max(document.body?document.body.scrollHeight:0,"
                + "document.documentElement.scrollHeight),w:innerWidth,ih:innerHeight,"
                + "y:window.scrollY,dpr:window.devicePixelRatio||1});})()",
                value -> {
                    try {
                        Object o = new org.json.JSONTokener(value).nextValue();
                        JSONObject j = new JSONObject((String) o);
                        int cssH = j.optInt("h", 0);
                        int viewH = tab.wv.getHeight();
                        int viewW = tab.wv.getWidth();
                        double dpr = j.optDouble("dpr", 1);
                        int pagePx = (int) Math.round(cssH * dpr);
                        if (pagePx <= viewH) {
                            openShotEditor(drawWebViewBitmap(tab.wv, viewW, viewH));
                            return;
                        }
                        int totalH = Math.min(pagePx, 12000);
                        Bitmap full = Bitmap.createBitmap(viewW, totalH, Bitmap.Config.RGB_565);
                        Canvas canvas = new Canvas(full);
                        canvas.drawColor(0xFFFFFFFF);
                        stitchScreenshot(tab, canvas, full, 0, totalH, viewH, dpr, j.optInt("y", 0));
                    } catch (Exception e) {
                        toast("Full page nahi hua — visible screenshot deta hun");
                        openShotEditor(drawWebViewBitmap(tab.wv, tab.wv.getWidth(), tab.wv.getHeight()));
                    }
                });
        } catch (Exception e) { toast("Screenshot nahi hua"); }
    }
    private Bitmap drawWebViewBitmap(WebView wv, int w, int h) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.RGB_565);
        Canvas c = new Canvas(b);
        c.drawColor(0xFFFFFFFF);
        wv.draw(c);
        return b;
    }
    private void stitchScreenshot(Tab tab, Canvas canvas, Bitmap full, int yPx, int totalH,
                                  int viewH, double dpr, int origScrollCss) {
        try {
            int cssY = (int) Math.round(yPx / dpr);
            tab.wv.evaluateJavascript("window.scrollTo(0," + cssY + ")", v ->
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        Bitmap part = drawWebViewBitmap(tab.wv, tab.wv.getWidth(), viewH);
                        int drawH = Math.min(viewH, totalH - yPx);
                        canvas.drawBitmap(part, new android.graphics.Rect(0, 0, part.getWidth(), drawH),
                                new android.graphics.Rect(0, yPx, part.getWidth(), yPx + drawH), null);
                        part.recycle();
                        int next = yPx + viewH;
                        if (next < totalH) {
                            stitchScreenshot(tab, canvas, full, next, totalH, viewH, dpr, origScrollCss);
                        } else {
                            tab.wv.evaluateJavascript("window.scrollTo(0," + origScrollCss + ")", null);
                            if (totalH >= 12000) toast("Page bahut lamba tha — pehle 12000px capture hue");
                            openShotEditor(full);
                        }
                    } catch (Exception e) {
                        tab.wv.evaluateJavascript("window.scrollTo(0," + origScrollCss + ")", null);
                        openShotEditor(full);
                    }
                }, 260));
        } catch (Exception e) { openShotEditor(full); }
    }
    private void openShotEditor(Bitmap shot) {
        if (shot == null) { toast("Screenshot nahi hua"); return; }
        io.execute(() -> {
            try {
                java.io.File dir = new java.io.File(getCacheDir(), "Sora");
                if (!dir.exists()) dir.mkdirs();
                java.io.File f = new java.io.File(dir, "shot-" + System.currentTimeMillis() + ".png");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    shot.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                runOnUiThread(() -> {
                    try {
                        Intent i = new Intent(this, SoraShotEditorActivity.class);
                        i.putExtra("path", f.getAbsolutePath());
                        startActivity(i);
                    } catch (Exception e) { toast("Editor nahi khula"); }
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Screenshot save nahi hua"));
            }
        });
    }

    // ================= v10 V6: Widget/Shortcuts, Pinned/Archive, Compare AI, DevTools, Data Saver =================

    private void buildV10Overlays() {
        try {
            devToolsOn = prefs.getBoolean("devtools", false);
            pinnedDock = findViewById(R.id.pinnedDock);
            archivedPill = findViewById(R.id.btnArchived);
            buildDevToolsOverlay();
        } catch (Exception ignored) {}
    }

    /** Widget + launcher shortcut actions (cold start aur warm resume dono). */
    private boolean handleSoraAction(Intent in) {
        try {
            if (in == null) return false;
            String act = in.getStringExtra("sora_action");
            if (act == null) return false;
            in.removeExtra("sora_action");
            switch (act) {
                case "home": showHome(); return true;
                case "focus_search":
                    showHome();
                    addressInput.postDelayed(() -> {
                        try {
                            addressInput.requestFocus();
                            android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(addressInput,
                                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                        } catch (Exception ignored) {}
                    }, 250);
                    return true;
                case "voice": showHome(); startVoiceSearch(); return true;
                case "lens": showLens(); return true;
                case "incognito": requireBio(() -> newTab(true)); return true;
                case "ai": showAiSheet(); return true;
                case "downloads": requireBio(this::showDownloads); return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void quicHints() {
        try {
            if (hyperLoad == null) return;
            List<String> origins = new ArrayList<>();
            for (Shortcut sc : defaultShortcuts()) origins.add("https://" + sc.domain);
            for (String[] e : readList("history")) {
                if (e.length > 1 && e[1].startsWith("https://")) {
                    String o = "https://" + domainOf(e[1]);
                    if (!origins.contains(o)) origins.add(o);
                }
                if (origins.size() >= 8) break;
            }
            hyperLoad.preferQuic(origins);
        } catch (Exception ignored) {}
    }

    // ---- Data Saver ----
    private boolean isFontUrl(String url, String host) {
        try {
            String low = url.toLowerCase(Locale.US).split("\\?")[0];
            return low.endsWith(".woff") || low.endsWith(".woff2") || low.endsWith(".ttf")
                    || low.endsWith(".otf") || low.endsWith(".eot")
                    || (host != null && host.contains("fonts.gstatic.com"));
        } catch (Exception e) { return false; }
    }
    private void applyFaviconSetting(WebSettings ws) {
        // WebSettingsCompat.setDownloadFaviconsEnabled reflection-guarded (androidx.webkit ho to)
        try {
            Class<?> compat = Class.forName("androidx.webkit.WebSettingsCompat");
            Class<?> feature = Class.forName("androidx.webkit.WebViewFeature");
            Object ok = feature.getMethod("isFeatureSupported", String.class)
                    .invoke(null, "DOWNLOAD_FAVICONS");
            if (Boolean.TRUE.equals(ok))
                compat.getMethod("setDownloadFaviconsEnabled", WebSettings.class, boolean.class)
                        .invoke(null, ws, !prefs.getBoolean("data_saver", false));
        } catch (Throwable ignored) {}
    }
    private void applyDataSaverJs(WebView v) {
        try {
            v.evaluateJavascript("(function(){try{"
                + "document.querySelectorAll('video').forEach(function(m){"
                + "m.removeAttribute('autoplay');m.preload='none';if(!m.paused&&m.muted)m.pause();});"
                + "var s=document.createElement('style');s.id='sora-datasaver';"
                + "s.textContent='*{font-family:system-ui,-apple-system,Roboto,sans-serif!important}';"
                + "if(!document.getElementById('sora-datasaver'))document.head.appendChild(s);"
                + "}catch(e){}})()", null);
        } catch (Exception ignored) {}
    }
    private void toggleDataSaver() { setDataSaver(!prefs.getBoolean("data_saver", false)); }
    private void setDataSaver(boolean on) {
        try {
            prefs.edit().putBoolean("data_saver", on).apply();
            for (Tab t : tabs) if (t.wv != null) applyFaviconSetting(t.wv.getSettings());
            if (splitTab != null && splitTab.wv != null) applyFaviconSetting(splitTab.wv.getSettings());
            if (on && hyperLoad != null) hyperLoad.cancelPrefetch();
            if (!onHome && webView != null) webView.reload();
            toast(on ? "Data Saver On — fonts/autoplay band, mobile data pe prefetch band"
                     : "Data Saver Band");
            try { bottomZone.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); }
            catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }

    // ---- Pinned Tabs (per profile, restart pe persist) ----
    private String pinnedKey() { return "pinned_tabs_" + SoraProfileManager.get(this).activeId(); }
    private String archivedKey() { return "archived_tabs_" + SoraProfileManager.get(this).activeId(); }
    private void savePinnedTabs() {
        try {
            JSONArray a = new JSONArray();
            for (Tab t : tabs) {
                if (!t.pinned || t.incognito || t.url == null || !t.url.startsWith("http")) continue;
                JSONObject o = new JSONObject();
                o.put("t", t.title); o.put("u", t.url);
                if (t.groupId != null) o.put("g", t.groupId);
                a.put(o);
            }
            prefs.edit().putString(pinnedKey(), a.toString()).apply();
        } catch (Exception ignored) {}
    }
    private void restorePinnedTabs() {
        try {
            JSONArray a = new JSONArray(prefs.getString(pinnedKey(), "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String url = o.optString("u");
                if (!url.startsWith("http")) continue;
                boolean exists = false;
                for (Tab t : tabs) if (t.pinned && url.equals(t.url)) { exists = true; break; }
                if (exists) continue;
                Tab t = new Tab(false);
                t.pinned = true; t.url = url; t.title = o.optString("t", domainOf(url));
                t.groupId = o.has("g") ? o.optString("g") : null;
                t.lastActiveWall = System.currentTimeMillis();
                tabs.add(t); // hibernated — tap pe WebView banta hai, RAM bachta hai
            }
            updateTabUi();
        } catch (Exception ignored) {}
    }
    private void swapPinnedForProfile() {
        try {
            // Purane profile ke pinned tabs hatao (persist pehle se hai), naye profile ke lao
            Tab cur = tabs.get(currentTab);
            java.util.Iterator<Tab> it = tabs.iterator();
            while (it.hasNext()) {
                Tab t = it.next();
                if (t.pinned && t != cur) { destroyTabWebView(t); it.remove(); }
                else if (t.pinned) t.pinned = false;
            }
            if (tabs.isEmpty()) tabs.add(new Tab(false));
            currentTab = Math.max(0, tabs.indexOf(cur));
            if (currentTab < 0) currentTab = 0;
            restorePinnedTabs();
            updateTabUi();
        } catch (Exception ignored) {}
    }
    private void togglePinTab(int idx) {
        try {
            if (idx < 0 || idx >= tabs.size()) return;
            Tab t = tabs.get(idx);
            if (!t.pinned && (t.incognito || t.url == null || !t.url.startsWith("http"))) {
                toast("Pehle koi page kholo — phir pin hoga"); return;
            }
            t.pinned = !t.pinned;
            savePinnedTabs(); buildTabGrid();
            toast(t.pinned ? "Tab pin ho gaya — Close All se bachega" : "Tab unpin ho gaya");
            try { tabOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); }
            catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }
    private void buildPinnedDock() {
        try {
            View scroll = findViewById(R.id.pinnedScroll);
            if (pinnedDock == null) pinnedDock = findViewById(R.id.pinnedDock);
            if (pinnedDock == null || scroll == null) return;
            pinnedDock.removeAllViews();
            int count = 0;
            for (int i = 0; i < tabs.size(); i++) {
                Tab t = tabs.get(i);
                if (!t.pinned) continue;
                count++;
                final int idx = i;
                LinearLayout chip = new LinearLayout(this);
                chip.setOrientation(LinearLayout.HORIZONTAL);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setBackgroundResource(R.drawable.bg_glass_pill_button);
                chip.setPadding(dp(12), dp(8), dp(14), dp(8));
                ImageView fav = new ImageView(this);
                fav.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
                if (t.url.isEmpty()) fav.setImageResource(R.drawable.ic_home);
                else loadFavicon(fav, domainOf(t.url));
                chip.addView(fav);
                TextView label = tv(t.title != null && !t.title.isEmpty() ? t.title : domainOf(t.url),
                        12.5f, 0xFFFFFFFF, true);
                label.setSingleLine(true); label.setMaxLines(1);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.setMaxWidth(dp(130));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
                llp.leftMargin = dp(8); label.setLayoutParams(llp);
                chip.addView(label);
                ImageView pinIc = new ImageView(this);
                pinIc.setImageResource(R.drawable.ic_pin);
                pinIc.setColorFilter(0xFFF43F5E);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(15), dp(15));
                plp.leftMargin = dp(7); pinIc.setLayoutParams(plp);
                chip.addView(pinIc);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                clp.rightMargin = dp(10); chip.setLayoutParams(clp);
                pressAnim(chip);
                chip.setOnClickListener(v -> {
                    switchToTab(idx);
                    tabOverlay.setVisibility(View.GONE);
                    Tab tt = tabs.get(idx);
                    if (tt.url.isEmpty()) showHome();
                    else { currentUrl = tt.url; attachActiveWebView(tt); webView.onResume();
                           if (tt.wv != null && tt.wv.getUrl() == null) tt.wv.loadUrl(tt.url);
                           showWeb(); addressInput.setText(formatDisplayUrl(tt.url)); }
                });
                chip.setOnLongClickListener(v -> { togglePinTab(idx); return true; });
                pinnedDock.addView(chip);
            }
            scroll.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            if (archivedPill == null) archivedPill = findViewById(R.id.btnArchived);
            if (archivedPill != null) {
                int ac = archivedCount();
                archivedPill.setText("Archived (" + ac + ")");
                archivedPill.setVisibility(ac > 0 ? View.VISIBLE : View.GONE);
            }
        } catch (Exception ignored) {}
    }

    // ---- Auto-Archive ----
    private String autoArchiveLabel() {
        String v = prefs.getString("auto_archive", "7d");
        return "off".equals(v) ? "Off" : "24h".equals(v) ? "24 Hours" : "7 Days";
    }
    private void cycleAutoArchive() {
        String v = prefs.getString("auto_archive", "7d");
        String next = "7d".equals(v) ? "24h" : "24h".equals(v) ? "off" : "7d";
        prefs.edit().putString("auto_archive", next).apply();
        toast("Auto-Archive: " + autoArchiveLabel());
        checkAutoArchive();
    }
    private int archivedCount() {
        try { return new JSONArray(prefs.getString(archivedKey(), "[]")).length(); }
        catch (Exception e) { return 0; }
    }
    private void checkAutoArchive() {
        try {
            String mode = prefs.getString("auto_archive", "7d");
            if ("off".equals(mode)) return;
            long limit = "24h".equals(mode) ? 24L * 3600 * 1000 : 7L * 24 * 3600 * 1000;
            long now = System.currentTimeMillis();
            JSONArray arch = new JSONArray(prefs.getString(archivedKey(), "[]"));
            boolean changed = false;
            Tab cur = tabs.isEmpty() ? null : tabs.get(Math.min(currentTab, tabs.size() - 1));
            java.util.Iterator<Tab> it = tabs.iterator();
            while (it.hasNext()) {
                Tab t = it.next();
                if (t == cur || t == splitTab || t.pinned || t.incognito) continue;
                if (t.url == null || !t.url.startsWith("http")) continue;
                if (now - t.lastActiveWall <= limit) continue;
                JSONObject o = new JSONObject();
                o.put("t", t.title); o.put("u", t.url); o.put("ts", now);
                if (t.groupId != null) o.put("g", t.groupId);
                arch.put(o);
                destroyTabWebView(t); // RAM turant free
                it.remove(); changed = true;
            }
            if (changed) {
                prefs.edit().putString(archivedKey(), arch.toString()).apply();
                if (tabs.isEmpty()) tabs.add(new Tab(false));
                currentTab = Math.max(0, tabs.indexOf(cur));
                updateTabUi();
            }
        } catch (Exception ignored) {}
    }
    private void showArchivedTabs() {
        try {
            JSONArray arch = new JSONArray(prefs.getString(archivedKey(), "[]"));
            if (arch.length() == 0) {
                showSimple("Archived Tabs", "Koi archived tab nahi hai. Purane inactive tabs yahan aayenge ("
                        + autoArchiveLabel() + ").", null, null);
                return;
            }
            UltraSheet u = ultraSheet("Archived Tabs (" + arch.length() + ")",
                    "Tap = restore. Auto-Archive: " + autoArchiveLabel());
            for (int i = arch.length() - 1; i >= 0; i--) {
                final int idx = i;
                JSONObject o = arch.getJSONObject(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(11), dp(10), dp(11));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp);
                ImageView fav = new ImageView(this);
                fav.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(24)));
                loadFavicon(fav, domainOf(o.optString("u")));
                row.addView(fav);
                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
                mlp.leftMargin = dp(11); mid.setLayoutParams(mlp);
                TextView title = tv(o.optString("t", "Tab"), 13.5f, 0xFFFFFFFF, true);
                title.setSingleLine(true); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                mid.addView(title);
                mid.addView(tv(domainOf(o.optString("u")), 11.5f, 0x99FFFFFF, false));
                row.addView(mid);
                TextView restore = tv("Restore", 12.5f, 0xFF9FE8FF, true);
                restore.setPadding(dp(10), dp(8), dp(6), dp(8));
                pressAnim(restore);
                restore.setOnClickListener(v -> {
                    try {
                        JSONArray a2 = new JSONArray(prefs.getString(archivedKey(), "[]"));
                        JSONObject item = a2.getJSONObject(idx);
                        JSONArray out = new JSONArray();
                        for (int j = 0; j < a2.length(); j++) if (j != idx) out.put(a2.get(j));
                        prefs.edit().putString(archivedKey(), out.toString()).apply();
                        u.d.dismiss();
                        tabOverlay.setVisibility(View.GONE);
                        Tab t = new Tab(false);
                        t.url = item.optString("u"); t.title = item.optString("t", "Tab");
                        t.groupId = item.has("g") ? item.optString("g") : null;
                        tabs.add(t); switchToTab(tabs.size() - 1);
                        if (webView != null) webView.loadUrl(t.url);
                        currentUrl = t.url; showWeb();
                        addressInput.setText(formatDisplayUrl(t.url));
                        updateTabUi();
                    } catch (Exception ignored) {}
                });
                row.addView(restore);
                TextView del = tv("X", 14, 0xB3FFFFFF, true);
                del.setPadding(dp(10), dp(8), dp(8), dp(8));
                pressAnim(del);
                del.setOnClickListener(v -> {
                    try {
                        JSONArray a2 = new JSONArray(prefs.getString(archivedKey(), "[]"));
                        JSONArray out = new JSONArray();
                        for (int j = 0; j < a2.length(); j++) if (j != idx) out.put(a2.get(j));
                        prefs.edit().putString(archivedKey(), out.toString()).apply();
                        u.d.dismiss(); showArchivedTabs();
                    } catch (Exception ignored) {}
                });
                row.addView(del);
                u.list.addView(row);
            }
            u.list.addView(ultraBtn("Archive Clear Karo", () -> {
                prefs.edit().remove(archivedKey()).apply();
                u.d.dismiss(); buildTabGrid(); toast("Archive clear ho gaya");
            }));
            u.d.show();
        } catch (Exception e) { toast("Archived tabs nahi khule"); }
    }

    // ---- Compare Tabs AI ----
    private List<Tab> normalWebTabs() {
        List<Tab> out = new ArrayList<>();
        for (Tab t : tabs)
            if (!t.incognito && t.url != null && t.url.startsWith("http")) out.add(t);
        return out;
    }
    private void showCompareTabs(AiState existing) {
        try {
            List<Tab> web = normalWebTabs();
            if (web.size() < 2) { toast("Compare ke liye kam se kam 2 web tabs kholo"); return; }
            UltraSheet u = ultraSheet("Compare Tabs",
                    "2 se 5 tabs chuno — AI sab padh ke jawab dega");
            java.util.LinkedHashSet<Tab> picked = new java.util.LinkedHashSet<>();
            picked.add(web.get(0));
            if (web.size() > 1) picked.add(web.get(1));
            for (Tab t : web) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp);
                ImageView fav = new ImageView(this);
                fav.setLayoutParams(new LinearLayout.LayoutParams(dp(24), dp(24)));
                loadFavicon(fav, domainOf(t.url));
                row.addView(fav);
                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1);
                mlp.leftMargin = dp(11); mid.setLayoutParams(mlp);
                TextView title = tv(t.title != null && !t.title.isEmpty() ? t.title : domainOf(t.url),
                        13.5f, 0xFFFFFFFF, true);
                title.setSingleLine(true); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                mid.addView(title);
                mid.addView(tv(domainOf(t.url) + (t.wv == null ? " • hibernated" : ""), 11.5f, 0x99FFFFFF, false));
                row.addView(mid);
                TextView check = tv(picked.contains(t) ? "Selected" : "Chuno", 12,
                        picked.contains(t) ? 0xFF9FE8FF : 0x99FFFFFF, true);
                check.setBackgroundResource(R.drawable.bg_glass_pill_button);
                check.setPadding(dp(12), dp(7), dp(12), dp(7));
                row.addView(check);
                pressAnim(row);
                row.setOnClickListener(v -> {
                    if (picked.contains(t)) picked.remove(t);
                    else {
                        if (picked.size() >= 5) { toast("Max 5 tabs compare honge"); return; }
                        picked.add(t);
                    }
                    check.setText(picked.contains(t) ? "Selected" : "Chuno");
                    check.setTextColor(picked.contains(t) ? 0xFF9FE8FF : 0x99FFFFFF);
                });
                u.list.addView(row);
            }
            EditText custom = ultraInput("Apna sawal (optional) — khaali chhoda to preset chalega", null, false);
            u.list.addView(custom);
            String[] presets = {"Compare Side-by-Side", "Combine & Summarize", "Find Differences"};
            for (String preset : presets)
                u.list.addView(ultraBtn(preset, () -> {
                    if (picked.size() < 2) { toast("Kam se kam 2 tabs chuno"); return; }
                    u.d.dismiss();
                    runCompare(new ArrayList<>(picked), preset,
                            custom.getText().toString().trim(), existing);
                }));
            u.d.show();
        } catch (Exception e) { toast("Compare nahi khula"); }
    }
    private void runCompare(List<Tab> picked, String preset, String custom, AiState existing) {
        try {
            final AiState st;
            if (existing != null && existing.dialog != null && existing.dialog.isShowing()) st = existing;
            else { toast("Tabs padh raha hun...");
                   extractCompare(picked, preset, custom, null); return; }
            extractCompare(picked, preset, custom, st);
        } catch (Exception ignored) {}
    }
    private void extractCompare(List<Tab> picked, String preset, String custom, AiState st) {
        String[] texts = new String[picked.size()];
        int[] remaining = {picked.size()};
        Runnable finish = () -> {
            StringBuilder prompt = new StringBuilder();
            if (!custom.isEmpty()) prompt.append(custom).append("\n\n");
            else if (preset.equals("Compare Side-by-Side"))
                prompt.append("Neeche diye gaye pages ko side-by-side compare karo — specs, price, "
                        + "features jo mile, saaf bullet/table style me, Hinglish me. Aakhir me batao kaunsa behtar hai aur kyun.\n\n");
            else if (preset.equals("Find Differences"))
                prompt.append("Neeche diye gaye pages ke beech ke main differences batao, bullet points me, Hinglish me.\n\n");
            else
                prompt.append("Neeche diye gaye saare pages ko mila ke ek saaf summary do — main points, "
                        + "bullet list, Hinglish me.\n\n");
            for (int i = 0; i < picked.size(); i++) {
                Tab t = picked.get(i);
                prompt.append("[Source ").append(i + 1).append("] ")
                        .append(t.title != null ? t.title : "").append(" (").append(t.url).append(")\n")
                        .append(texts[i] != null ? texts[i] : "").append("\n\n");
            }
            if (st != null) {
                showSourcePills(st, picked);
                runAi(prompt.toString(), st);
            } else {
                pendingAiText = prompt.toString();
                pendingCompareTabs = picked;
                showAiSheet();
            }
        };
        for (int i = 0; i < picked.size(); i++) {
            final int idx = i;
            Tab t = picked.get(i);
            if (t.wv == null) {
                texts[idx] = "(Tab hibernated hai — sirf title/URL mila) " + t.title + " " + t.url;
                if (--remaining[0] == 0) finish.run();
            } else {
                try {
                    t.wv.evaluateJavascript(
                        "(function(){return (document.body?document.body.innerText:'').slice(0,2500);})()",
                        value -> {
                            String text = "";
                            try { Object o = new org.json.JSONTokener(value).nextValue();
                                  if (o instanceof String) text = (String) o; } catch (Exception ignored) {}
                            texts[idx] = text.trim().isEmpty()
                                    ? "(Page se text nahi mila) " + t.title + " " + t.url : text;
                            if (--remaining[0] == 0) finish.run();
                        });
                } catch (Exception e) {
                    texts[idx] = t.title + " " + t.url;
                    if (--remaining[0] == 0) finish.run();
                }
            }
        }
    }
    private void showSourcePills(AiState st, List<Tab> picked) {
        try {
            if (st.sourceRow == null) return;
            st.sourceRow.removeAllViews();
            for (int i = 0; i < picked.size(); i++) {
                Tab t = picked.get(i);
                TextView pill = tv("Source " + (i + 1) + " • " + domainOf(t.url), 11.5f, 0xFF9FE8FF, true);
                pill.setBackgroundResource(R.drawable.bg_glass_pill_button);
                pill.setPadding(dp(12), dp(7), dp(12), dp(7));
                pill.setSingleLine(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(8); pill.setLayoutParams(lp);
                pressAnim(pill);
                pill.setOnClickListener(v -> {
                    int idx = tabs.indexOf(t);
                    if (idx >= 0) {
                        if (st.dialog != null) st.dialog.dismiss();
                        switchToTab(idx); currentUrl = t.url;
                        attachActiveWebView(t); webView.onResume(); showWeb();
                        addressInput.setText(formatDisplayUrl(t.url));
                    }
                });
                st.sourceRow.addView(pill);
            }
            Object scroll = st.sourceRow.getTag();
            if (scroll instanceof View) ((View) scroll).setVisibility(View.VISIBLE);
        } catch (Exception ignored) {}
    }

    // ---- DevTools Lite ----
    private void toggleDevTools() {
        boolean on = !prefs.getBoolean("devtools", false);
        prefs.edit().putBoolean("devtools", on).apply();
        devToolsOn = on;
        if (!on) { devConsole.clear(); devNetwork.clear(); closeDevTools(); }
        toast(on ? "Developer Tools On — menu/sidebar me DevTools milega" : "Developer Tools Band");
    }
    private void devLogConsole(android.webkit.ConsoleMessage cm) {
        try {
            String level = cm.messageLevel() != null ? cm.messageLevel().name() : "LOG";
            synchronized (devConsole) {
                devConsole.addLast(new String[]{level,
                        cm.message() != null ? cm.message() : "",
                        cm.sourceId() + ":" + cm.lineNumber()});
                while (devConsole.size() > 200) devConsole.removeFirst();
            }
            if (devToolsOverlay != null && devToolsOverlay.getVisibility() == View.VISIBLE
                    && "Console".equals(devTabSel))
                runOnUiThread(this::renderDevConsole);
        } catch (Exception ignored) {}
    }
    private void devLogNetwork(Tab tab, String url, String host, boolean blocked) {
        // Resource thread se aata hai — sirf ring buffer, koi UI/IO nahi.
        try {
            if (tab != activeTab() || url == null) return;
            String low = url.toLowerCase(Locale.US).split("\\?")[0];
            String type = low.matches(".*\\.(mp4|webm|m3u8|mp3|m4a)$") ? "Media"
                    : low.matches(".*\\.(png|jpg|jpeg|gif|webp|svg|ico)$") ? "Image"
                    : low.endsWith(".js") ? "Script"
                    : low.endsWith(".css") ? "Style"
                    : low.matches(".*\\.(woff2?|ttf|otf)$") ? "Font" : "Fetch";
            String status = blocked ? "Blocked" : type.equals("Media") ? "Media Detected" : "Allowed";
            synchronized (devNetwork) {
                devNetwork.addLast(new String[]{url, host != null ? host : "", type, status});
                while (devNetwork.size() > 150) devNetwork.removeFirst();
            }
        } catch (Exception ignored) {}
    }
    private void buildDevToolsOverlay() {
        try {
            FrameLayout root = findViewById(R.id.root);
            devToolsOverlay = new FrameLayout(this);
            devToolsOverlay.setVisibility(View.GONE);
            devToolsOverlay.setElevation(dp(22));
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundResource(R.drawable.bg_smoked_sheet);
            panel.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL); head.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = tv("Sora DevTools Lite", 16, 0xFFFFFFFF, true);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(title);
            TextView refresh = tv("Refresh", 12, 0xFF9FE8FF, true);
            refresh.setPadding(dp(10), dp(7), dp(10), dp(7));
            pressAnim(refresh);
            refresh.setOnClickListener(v -> renderDevTools());
            head.addView(refresh);
            ImageView close = new ImageView(this);
            close.setImageResource(R.drawable.ic_close);
            close.setBackgroundResource(R.drawable.bg_glass_circle);
            close.setPadding(dp(8), dp(8), dp(8), dp(8));
            close.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
            pressAnim(close);
            close.setOnClickListener(v -> closeDevTools());
            head.addView(close);
            panel.addView(head);
            // Tab pills
            LinearLayout pills = new LinearLayout(this);
            pills.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams pillsLp = new LinearLayout.LayoutParams(-1, -2);
            pillsLp.topMargin = dp(10); pills.setLayoutParams(pillsLp);
            for (String name : new String[]{"Console", "Network", "Source"}) {
                TextView pill = tv(name, 12.5f, 0xFFFFFFFF, true);
                pill.setGravity(Gravity.CENTER);
                pill.setBackgroundResource(R.drawable.bg_glass_pill_button);
                pill.setPadding(dp(14), dp(8), dp(14), dp(8));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(8); pill.setLayoutParams(lp);
                pressAnim(pill);
                pill.setOnClickListener(v -> { devTabSel = name; renderDevTools(); });
                pills.addView(pill);
            }
            panel.addView(pills);
            // Lists (ek time pe ek)
            devConsoleList = devList(panel);
            devNetworkList = devList(panel);
            devSourceList = devList(panel);
            // Console JS input
            LinearLayout inputRow = new LinearLayout(this);
            inputRow.setOrientation(LinearLayout.HORIZONTAL); inputRow.setGravity(Gravity.CENTER_VERTICAL);
            inputRow.setBackgroundResource(R.drawable.bg_input);
            inputRow.setPadding(dp(12), dp(4), dp(6), dp(4));
            LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(-1, -2);
            irLp.topMargin = dp(10); inputRow.setLayoutParams(irLp);
            EditText jsInput = new EditText(this);
            jsInput.setHint("JavaScript likho — jaise document.title");
            jsInput.setHintTextColor(0x80FFFFFF); jsInput.setTextColor(0xFFFFFFFF);
            jsInput.setTextSize(13); jsInput.setBackground(null); jsInput.setSingleLine(true);
            inputRow.addView(jsInput, new LinearLayout.LayoutParams(0, -2, 1));
            TextView run = tv("Run", 13, 0xFF9FE8FF, true);
            run.setPadding(dp(14), dp(10), dp(14), dp(10));
            pressAnim(run);
            run.setOnClickListener(v -> {
                String expr = jsInput.getText().toString().trim();
                if (expr.isEmpty()) return;
                jsInput.setText("");
                synchronized (devConsole) {
                    devConsole.addLast(new String[]{"LOG", "> " + expr, "console"});
                }
                Tab t = activeTab();
                if (t.wv == null) { toast("Pehle page kholo"); renderDevConsole(); return; }
                try {
                    t.wv.evaluateJavascript("(function(){try{return String(eval("
                            + org.json.JSONObject.quote(expr) + "));}catch(e){return 'Error: '+e.message;}})()",
                        value -> {
                            String out = value;
                            try { Object o = new org.json.JSONTokener(value).nextValue();
                                  if (o instanceof String) out = (String) o; } catch (Exception ignored) {}
                            synchronized (devConsole) {
                                devConsole.addLast(new String[]{"LOG", "= " + out, "console"});
                                while (devConsole.size() > 200) devConsole.removeFirst();
                            }
                            renderDevConsole();
                        });
                } catch (Exception e) { toast("JS nahi chala"); }
                renderDevConsole();
            });
            inputRow.addView(run);
            inputRow.setTag("consoleInput"); devInputRow = inputRow;
            panel.addView(inputRow);
            devToolsOverlay.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.54f));
            lp.gravity = Gravity.BOTTOM;
            devToolsOverlay.setLayoutParams(lp);
            root.addView(devToolsOverlay);
        } catch (Exception ignored) {}
    }
    private LinearLayout devList(LinearLayout panel) {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = dp(10); scroll.setLayoutParams(lp);
        scroll.setVisibility(View.GONE);
        list.setTag(scroll);
        panel.addView(scroll);
        return list;
    }
    private void showDevTools() {
        try {
            if (!prefs.getBoolean("devtools", false)) {
                showSimple("Developer Tools", "Pehle Settings me Developer Tools On karo.", null, null);
                return;
            }
            if (devToolsOverlay == null) buildDevToolsOverlay();
            devToolsOverlay.setVisibility(View.VISIBLE);
            devToolsOverlay.bringToFront(); bottomZone.bringToFront();
            devToolsOverlay.setTranslationY(dp(60)); devToolsOverlay.setAlpha(0f);
            devToolsOverlay.animate().translationY(0).alpha(1f).setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            try { devToolsOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); }
            catch (Exception ignored) {}
            renderDevTools();
        } catch (Exception ignored) {}
    }
    private void closeDevTools() {
        try {
            if (devToolsOverlay == null) return;
            devToolsOverlay.animate().translationY(dp(60)).alpha(0f).setDuration(220)
                    .withEndAction(() -> devToolsOverlay.setVisibility(View.GONE)).start();
        } catch (Exception ignored) { if (devToolsOverlay != null) devToolsOverlay.setVisibility(View.GONE); }
    }
    private void renderDevTools() {
        try {
            View cScroll = (View) devConsoleList.getTag();
            View nScroll = (View) devNetworkList.getTag();
            View sScroll = (View) devSourceList.getTag();
            cScroll.setVisibility("Console".equals(devTabSel) ? View.VISIBLE : View.GONE);
            if (devInputRow != null) devInputRow.setVisibility("Console".equals(devTabSel) ? View.VISIBLE : View.GONE);
            nScroll.setVisibility("Network".equals(devTabSel) ? View.VISIBLE : View.GONE);
            sScroll.setVisibility("Source".equals(devTabSel) ? View.VISIBLE : View.GONE);
            if ("Console".equals(devTabSel)) renderDevConsole();
            else if ("Network".equals(devTabSel)) renderDevNetwork();
            else renderDevSource();
        } catch (Exception ignored) {}
    }
    private TextView devRow(String text, int color, float sp) {
        TextView t = tv(text, sp, color, false);
        t.setPadding(dp(10), dp(7), dp(10), dp(7));
        t.setBackgroundResource(R.drawable.bg_menu_tile);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6); t.setLayoutParams(lp);
        return t;
    }
    private void renderDevConsole() {
        try {
            if (devConsoleList == null) return;
            devConsoleList.removeAllViews();
            List<String[]> rows;
            synchronized (devConsole) { rows = new ArrayList<>(devConsole); }
            if (rows.isEmpty()) {
                devConsoleList.addView(devRow("Console khaali hai — page ke log/error yahan aayenge. "
                        + "Neeche JS likh ke Run bhi kar sakte ho.", 0x99FFFFFF, 12.5f));
                return;
            }
            for (String[] r : rows) {
                int color = "ERROR".equals(r[0]) ? 0xFFFF8FA3
                        : "WARNING".equals(r[0]) || "WARN".equals(r[0]) ? 0xFFFCD34D : 0xE6FFFFFF;
                TextView row = devRow(r[0] + "  " + r[1] + "\n" + r[2], color, 12);
                row.setTextIsSelectable(true);
                devConsoleList.addView(row);
            }
        } catch (Exception ignored) {}
    }
    private void renderDevNetwork() {
        try {
            if (devNetworkList == null) return;
            devNetworkList.removeAllViews();
            List<String[]> rows;
            synchronized (devNetwork) { rows = new ArrayList<>(devNetwork); }
            if (rows.isEmpty()) {
                devNetworkList.addView(devRow("Abhi koi request nahi — page reload karo, "
                        + "allowed/blocked/media requests yahan dikhenge.", 0x99FFFFFF, 12.5f));
                return;
            }
            devNetworkList.addView(devRow(rows.size() + " requests (last 150) — row tap = options",
                    0x99FFFFFF, 11.5f));
            for (int i = rows.size() - 1; i >= 0; i--) {
                String[] r = rows.get(i);
                int color = "Blocked".equals(r[3]) ? 0xFFFF8FA3
                        : "Media Detected".equals(r[3]) ? 0xFF9FE8FF : 0xE6FFFFFF;
                String shortUrl = r[0].length() > 110 ? r[0].substring(0, 110) + "..." : r[0];
                TextView row = devRow(r[3] + " • " + r[2] + " • " + r[1] + "\n" + shortUrl, color, 11.5f);
                pressAnim(row);
                row.setOnClickListener(v -> showSimple(r[1],
                        r[3] + " • " + r[2] + "\n" + r[0],
                        new String[]{"Copy URL", "Whitelist Domain", "Block Domain", "Send to Downloads"},
                        which -> {
                            if (which == 0) copyText(r[0]);
                            else if (which == 1) {
                                SoraAdBlocker.get(this).setWhitelisted(r[1], true);
                                SoraAdBlocker.get(this).setCustomBlocked(r[1], false);
                                toast(r[1] + " whitelist ho gaya — page reload karo");
                            } else if (which == 2) {
                                SoraAdBlocker.get(this).setCustomBlocked(r[1], true);
                                SoraAdBlocker.get(this).setWhitelisted(r[1], false);
                                toast(r[1] + " block ho gaya — page reload karo");
                            } else startDownload(r[0], null, null, null);
                        }));
                devNetworkList.addView(row);
            }
        } catch (Exception ignored) {}
    }
    private void renderDevSource() {
        try {
            if (devSourceList == null) return;
            devSourceList.removeAllViews();
            Tab t = activeTab();
            if (t.wv == null || t.url == null || !t.url.startsWith("http")) {
                devSourceList.addView(devRow("Pehle koi page kholo — source yahan dikhega.", 0x99FFFFFF, 12.5f));
                return;
            }
            devSourceList.addView(devRow("Source load ho raha hai...", 0x99FFFFFF, 12.5f));
            t.wv.evaluateJavascript(
                "(function(){return document.documentElement.outerHTML.slice(0,60000);})()",
                value -> {
                    String html = "";
                    try { Object o = new org.json.JSONTokener(value).nextValue();
                          if (o instanceof String) html = (String) o; } catch (Exception ignored) {}
                    devSourceHtml = html;
                    renderDevSourceBody(t);
                });
        } catch (Exception ignored) {}
    }
    private void renderDevSourceBody(Tab t) {
        try {
            devSourceList.removeAllViews();
            // Cookies (naam + value length — poori value screen pe nahi)
            String cookieInfo = "Cookies: koi nahi";
            try {
                String ck = CookieManager.getInstance().getCookie(t.url);
                if (ck != null && !ck.isEmpty()) {
                    StringBuilder sb = new StringBuilder("Cookies:\n");
                    for (String part : ck.split(";")) {
                        String[] kv = part.trim().split("=", 2);
                        sb.append("• ").append(kv[0]);
                        if (kv.length > 1) sb.append(" (").append(kv[1].length()).append(" chars)");
                        sb.append("\n");
                    }
                    cookieInfo = sb.toString().trim();
                }
            } catch (Exception ignored) {}
            TextView ckRow = devRow(cookieInfo, 0xE6FFFFFF, 12);
            ckRow.setTextIsSelectable(true);
            devSourceList.addView(ckRow);
            final TextView lsRow = devRow("localStorage keys load ho rahe hain...", 0xE6FFFFFF, 12);
            devSourceList.addView(lsRow);
            try {
                t.wv.evaluateJavascript(
                    "(function(){try{return Object.keys(localStorage).join(', ');}catch(e){return '';}})()",
                    value -> {
                        String keys = "";
                        try { Object o = new org.json.JSONTokener(value).nextValue();
                              if (o instanceof String) keys = (String) o; } catch (Exception ignored) {}
                        lsRow.setText("localStorage keys: " + (keys.isEmpty() ? "koi nahi" : keys));
                    });
            } catch (Exception ignored) {}
            // Search + copy
            LinearLayout searchRow = new LinearLayout(this);
            searchRow.setOrientation(LinearLayout.HORIZONTAL); searchRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
            srLp.topMargin = dp(10); searchRow.setLayoutParams(srLp);
            EditText search = new EditText(this);
            search.setHint("Source me dhundho...");
            search.setHintTextColor(0x80FFFFFF); search.setTextColor(0xFFFFFFFF);
            search.setTextSize(13); search.setBackgroundResource(R.drawable.bg_input);
            search.setPadding(dp(12), dp(10), dp(12), dp(10)); search.setSingleLine(true);
            searchRow.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
            TextView copyBtn = tv("Copy Source", 12.5f, 0xFF9FE8FF, true);
            copyBtn.setPadding(dp(12), dp(10), dp(8), dp(10));
            pressAnim(copyBtn);
            copyBtn.setOnClickListener(v -> copyText(devSourceHtml));
            searchRow.addView(copyBtn);
            devSourceList.addView(searchRow);
            final TextView htmlTv = devRow(devSourceHtml.isEmpty() ? "Source nahi mila." : devSourceHtml,
                    0xCCFFFFFF, 10.5f);
            htmlTv.setTextIsSelectable(true);
            devSourceList.addView(htmlTv);
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                    String q = s.toString().trim().toLowerCase(Locale.US);
                    if (q.isEmpty()) { htmlTv.setText(devSourceHtml); return; }
                    StringBuilder sb = new StringBuilder();
                    int count = 0;
                    for (String line : devSourceHtml.split("\n")) {
                        if (line.toLowerCase(Locale.US).contains(q)) { sb.append(line.trim()).append("\n"); count++; }
                        if (count >= 60) break;
                    }
                    htmlTv.setText(count == 0 ? "Kuch nahi mila: " + q
                            : count + " lines mili:\n" + sb);
                }
                public void afterTextChanged(android.text.Editable s) {}
            });
        } catch (Exception ignored) {}
    }


    // ================= v11 V7: WiFi Drop / Theme Studio / Clipboard+Gestures / Sleep+Focus / Cache =================
    private static final int REQ_THEME_VIDEO = 53, REQ_THEME_PHOTO = 54;
    private FrameLayout clipPill, focusOverlay, wifiBanner;
    private TextView clipPillText, focusText, wifiBannerText;
    private String clipUrl = "", wifiReceived = "", focusDomainShown = "";
    private final Handler v11Handler = new Handler(Looper.getMainLooper());
    private TextView sleepCountdownTv;

    private void buildV11Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            clipPill = makeBottomPill(root, 118);
            LinearLayout crow = (LinearLayout) clipPill.getChildAt(0);
            ImageView ci = new ImageView(this); ci.setImageResource(R.drawable.ic_clipboard);
            ci.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20))); crow.addView(ci);
            clipPillText = tv("", 12.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams ctl = new LinearLayout.LayoutParams(0, -2, 1);
            ctl.leftMargin = dp(9); clipPillText.setLayoutParams(ctl); crow.addView(clipPillText);
            crow.addView(pillAction("Open", () -> { hideClipPill(); openUrl(clipUrl); }));
            crow.addView(pillAction("Download", () -> { hideClipPill(); startDownload(clipUrl, null, null, null); }));
            crow.addView(pillAction("X", this::hideClipPill));

            wifiBanner = makeBottomPill(root, 176);
            LinearLayout wrow = (LinearLayout) wifiBanner.getChildAt(0);
            ImageView wi = new ImageView(this); wi.setImageResource(R.drawable.ic_wifi);
            wi.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20))); wrow.addView(wi);
            wifiBannerText = tv("", 12.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams wtl = new LinearLayout.LayoutParams(0, -2, 1);
            wtl.leftMargin = dp(9); wifiBannerText.setLayoutParams(wtl); wrow.addView(wifiBannerText);
            wrow.addView(pillAction("Open", () -> {
                wifiBanner.setVisibility(View.GONE);
                if (wifiReceived.startsWith("http")) openUrl(wifiReceived); else copyText(wifiReceived);
            }));
            wrow.addView(pillAction("Copy", () -> { wifiBanner.setVisibility(View.GONE); copyText(wifiReceived); }));
            wrow.addView(pillAction("X", () -> wifiBanner.setVisibility(View.GONE)));

            focusOverlay = new FrameLayout(this);
            focusOverlay.setVisibility(View.GONE); focusOverlay.setElevation(dp(30));
            focusOverlay.setBackgroundColor(0xE60B0D14);
            LinearLayout fcol = new LinearLayout(this);
            fcol.setOrientation(LinearLayout.VERTICAL); fcol.setGravity(Gravity.CENTER);
            fcol.setPadding(dp(30), dp(30), dp(30), dp(30));
            ImageView fi = new ImageView(this); fi.setImageResource(R.drawable.ic_focus);
            fi.setLayoutParams(new LinearLayout.LayoutParams(dp(54), dp(54))); fcol.addView(fi);
            focusText = tv("", 17, 0xFFFFFFFF, true); focusText.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams ftl = new LinearLayout.LayoutParams(-1, -2);
            ftl.topMargin = dp(16); focusText.setLayoutParams(ftl); fcol.addView(focusText);
            TextView fsub = tv("Aaj ka focus limit pura ho gaya. Thoda break lo.", 13, 0xB3FFFFFF, false);
            fsub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams fsl = new LinearLayout.LayoutParams(-1, -2);
            fsl.topMargin = dp(8); fsub.setLayoutParams(fsl); fcol.addView(fsub);
            fcol.addView(ultraBtn("Go Home", () -> { focusOverlay.setVisibility(View.GONE); showHome(); }));
            fcol.addView(ultraBtn("+5 Min Snooze", () -> {
                SoraV11.setFocusSnoozeUntil(this, focusDomainShown, System.currentTimeMillis() + 5 * 60 * 1000L);
                focusOverlay.setVisibility(View.GONE); toast("5 minute aur mil gaye");
            }));
            focusOverlay.addView(fcol, new FrameLayout.LayoutParams(-1, -1));
            root.addView(focusOverlay, new FrameLayout.LayoutParams(-1, -1));

            SoraWifiDropService.setListener(new SoraWifiDropService.Listener() {
                public void onReceivedText(String text) {
                    runOnUiThread(() -> {
                        wifiReceived = text == null ? "" : text.trim();
                        wifiBannerText.setText("Received from PC: " + wifiReceived);
                        wifiBanner.setVisibility(View.VISIBLE); wifiBanner.bringToFront(); bottomZone.bringToFront();
                        try { wifiBanner.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                        v11Handler.postDelayed(() -> wifiBanner.setVisibility(View.GONE), 12000);
                    });
                }
                public String tabsJson() {
                    JSONArray a = new JSONArray();
                    for (Tab t : tabs) {
                        if (t.incognito || t.url == null || t.url.isEmpty()) continue;
                        try { JSONObject o = new JSONObject();
                            o.put("title", t.title == null ? t.url : t.title); o.put("url", t.url); a.put(o);
                        } catch (Exception ignored) {}
                    }
                    return a.toString();
                }
                public String notesJson() { return loadNotes().toString(); }
            });
            wireQuickGestures();
            applyThemeAccent();
            io.execute(() -> { try { SoraV11.applyCacheQuota(this); } catch (Exception ignored) {} });
            v11Handler.postDelayed(focusTick, 10000);
            // Sleep timer pehle se chal raha ho to countdown listener dobara bandho
            if (SoraV11.sleepRemainingMs() > 0) armSleepListener();
        } catch (Exception ignored) {}
    }
    private FrameLayout makeBottomPill(FrameLayout root, int bottomDp) {
        FrameLayout pill = new FrameLayout(this);
        pill.setVisibility(View.GONE); pill.setElevation(dp(20));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_glass_static_web);
        row.setPadding(dp(14), dp(9), dp(9), dp(9));
        pill.addView(row, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.BOTTOM; lp.setMargins(dp(14), 0, dp(14), dp(bottomDp));
        pill.setLayoutParams(lp); root.addView(pill);
        return pill;
    }
    private TextView pillAction(String label, Runnable action) {
        TextView b = tv(label, 12, 0xFF9FE8FF, true);
        b.setPadding(dp(9), dp(7), dp(9), dp(7)); pressAnim(b);
        b.setOnClickListener(v -> { try { action.run(); } catch (Exception ignored) {} });
        return b;
    }
    private void hideClipPill() { if (clipPill != null) clipPill.setVisibility(View.GONE); }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) checkClipboardPill();
    }
    private void checkClipboardPill() {
        try {
            if (!prefs.getBoolean("clip_pill", true)) return;
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null
                    || cm.getPrimaryClip().getItemCount() == 0) return;
            CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (cs == null) return;
            String text = cs.toString().trim();
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("https?://[^\\s]+").matcher(text);
            if (!m.find()) return;
            String url = m.group();
            if (url.equals(prefs.getString("clip_last", ""))) return;
            if (url.equals(currentUrl)) return;
            prefs.edit().putString("clip_last", url).apply();
            clipUrl = url;
            clipPillText.setText("Link mila: " + domainOf(url));
            clipPill.setVisibility(View.VISIBLE); clipPill.bringToFront(); bottomZone.bringToFront();
            clipPill.setAlpha(0f); clipPill.setTranslationY(dp(16));
            clipPill.animate().alpha(1f).translationY(0).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            v11Handler.postDelayed(this::hideClipPill, 5000);
        } catch (Exception ignored) {}
    }

    // ---- Quick gestures ----
    private void wireQuickGestures() {
        View home = findViewById(R.id.btnHome), tabsBtn = findViewById(R.id.btnTabs);
        if (home != null) home.setOnLongClickListener(v -> {
            runGestureAction(prefs.getString("gesture_home", "ai")); return true;
        });
        if (tabsBtn != null) tabsBtn.setOnLongClickListener(v -> {
            runGestureAction(prefs.getString("gesture_tabs", "newtab")); return true;
        });
        final long[] lastTap = {0};
        if (searchBar != null) searchBar.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP
                    && addressInput != null && !addressInput.hasFocus()) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTap[0] < 320) {
                    lastTap[0] = 0;
                    runGestureAction(prefs.getString("gesture_search", "top"));
                    return true;
                }
                lastTap[0] = now;
            }
            return false;
        });
    }
    private void runGestureAction(String action) {
        try {
            switch (action == null ? "none" : action) {
                case "top": if (webView != null && !onHome) webView.scrollTo(0, 0); break;
                case "ai": showAiSheet(); break;
                case "newtab": newTab(false); break;
                case "reload": if (webView != null && !onHome) webView.reload(); break;
                case "split": toggleSplit(); break;
                case "reader": toggleReader(); break;
                default: break;
            }
        } catch (Exception ignored) {}
    }
    private String gestureLabel(String a) {
        switch (a == null ? "none" : a) {
            case "top": return "Scroll to Top";
            case "ai": return "Open Sora AI";
            case "newtab": return "New Tab";
            case "reload": return "Reload";
            case "split": return "Split Screen";
            case "reader": return "Toggle Reader Mode";
            default: return "None";
        }
    }
    private void showGesturesSheet() {
        String[][] rows = {{"gesture_home", "Long-Press Home Icon", "ai"},
                {"gesture_tabs", "Long-Press Tabs Counter", "newtab"},
                {"gesture_search", "Double-Tap Search Bar", "top"}};
        String[] labels = new String[rows.length];
        for (int i = 0; i < rows.length; i++)
            labels[i] = rows[i][1] + ": " + gestureLabel(prefs.getString(rows[i][0], rows[i][2]));
        showSimple("Quick Gestures", "Gesture pe tap karke action badlo.", labels, which -> {
            String[] acts = {"top", "ai", "newtab", "reload", "split", "reader", "none"};
            String[] al = new String[acts.length];
            for (int i = 0; i < acts.length; i++) al[i] = gestureLabel(acts[i]);
            showSimple(rows[which][1], null, al, pick -> {
                prefs.edit().putString(rows[which][0], acts[pick]).apply();
                toast(rows[which][1] + " = " + gestureLabel(acts[pick]));
            });
        });
    }

    // ---- Wi-Fi Drop ----
    private void showWifiDrop() {
        try {
            UltraSheet u = ultraSheet("Wi-Fi Drop (Phone - PC)",
                    "Same Wi-Fi pe PC/phone se link aur file bhejo. Incognito, password aur API key kabhi share nahi hote.");
            TextView status = tv("", 14, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(-1, -2);
            stl.topMargin = dp(10); status.setLayoutParams(stl); u.list.addView(status);
            ImageView qr = new ImageView(this);
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(dp(210), dp(210));
            qlp.gravity = Gravity.CENTER_HORIZONTAL; qlp.topMargin = dp(14);
            qr.setLayoutParams(qlp); qr.setBackgroundColor(0xFFFFFFFF); qr.setPadding(dp(10), dp(10), dp(10), dp(10));
            u.list.addView(qr);
            Runnable[] refresh = new Runnable[1];
            refresh[0] = () -> {
                boolean run = SoraWifiDropService.isRunning();
                String url = SoraWifiDropService.url();
                status.setText(run
                        ? "Chal raha hai\n" + url + "\nPIN: " + SoraWifiDropService.pin()
                                + "\nPC browser me ye address kholo ya QR scan karo."
                        : "Band hai. Start dabao, phir PC pe address kholo.");
                qr.setVisibility(run && url != null ? View.VISIBLE : View.GONE);
                if (run && url != null) {
                    Bitmap b = SoraQr.encode(url, 512);
                    if (b != null) qr.setImageBitmap(b);
                }
            };
            refresh[0].run();
            u.list.addView(ultraBtn(SoraWifiDropService.isRunning() ? "Wi-Fi Drop Band Karo" : "Wi-Fi Drop Start Karo", () -> {
                if (SoraWifiDropService.isRunning()) {
                    SoraWifiDropService.stop(this); toast("Wi-Fi Drop band ho gaya");
                } else {
                    SoraWifiDropService.start(this); toast("Wi-Fi Drop start ho raha hai");
                }
                v11Handler.postDelayed(refresh[0], 700);
                v11Handler.postDelayed(refresh[0], 1800);
            }));
            u.list.addView(toggleRow("PIN Lock", "PC pe 4-digit PIN lagega",
                    prefs.getBoolean("wifi_pin_lock", true), on -> {
                        prefs.edit().putBoolean("wifi_pin_lock", on).apply();
                        toast(on ? "PIN lock On" : "PIN lock Band — sirf bharose wale Wi-Fi pe rakho");
                    }));
            TextView note = tv("15 minute use na ho to apne aap band ho jata hai. File Downloads/Sora me save hoti hai.",
                    12, 0x99FFFFFF, false);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = dp(12); note.setLayoutParams(nlp); u.list.addView(note);
            u.d.show();
        } catch (Exception e) { toast("Wi-Fi Drop nahi khula"); }
    }

    // ---- Theme Studio ----
    private String bgMode() {
        String m = prefs.getString("bg_mode", null);
        if (m != null) return m;
        return prefs.getBoolean("use_video", true) ? "video" : "photo";
    }
    private void showThemeStudio() {
        try {
            if (!onHome) showHome();
            UltraSheet u = ultraSheet("Theme Studio", "Live preview peeche Home pe dikhega");
            if (u.d.getWindow() != null) u.d.getWindow().setDimAmount(0.15f);
            String[][] modes = {{"video", "Default Anime Video"}, {"custom_video", "Apna Live Video (MP4)"},
                    {"photo", "Apni Photo"}, {"oled", "Pure OLED Black (Battery Save)"}};
            for (String[] md : modes) {
                TextView b = ultraBtn((bgMode().equals(md[0]) ? "● " : "○ ") + md[1], () -> {
                    if (md[0].equals("custom_video")) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.setType("video/mp4"); i.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(i, REQ_THEME_VIDEO); u.d.dismiss();
                    } else if (md[0].equals("photo")) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.setType("image/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(i, REQ_THEME_PHOTO); u.d.dismiss();
                    } else {
                        prefs.edit().putString("bg_mode", md[0])
                                .putBoolean("use_video", md[0].equals("video")).apply();
                        releasePlayer(); applyWallpaperState(); u.d.dismiss(); showThemeStudio();
                    }
                });
                u.list.addView(b);
            }
            u.list.addView(themeSlider("Glass Tint Opacity", prefs.getInt("glass_opacity", 55), 25, 85, "%",
                    v -> { prefs.edit().putInt("glass_opacity", v).apply(); applyThemeAccent(); }));
            u.list.addView(themeSlider("Background Dim", prefs.getInt("dim", 0), 0, 70, "%",
                    v -> { prefs.edit().putInt("dim", v).apply(); applyWallpaperState(); }));
            u.list.addView(themeSlider("Blur", prefs.getInt("blur", 0), 0, 25, "",
                    v -> { prefs.edit().putInt("blur", v).apply(); applyWallpaperState(); }));
            TextView rimH = tv("SPECULAR RIM", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams rhl = new LinearLayout.LayoutParams(-1, -2);
            rhl.topMargin = dp(14); rimH.setLayoutParams(rhl); u.list.addView(rimH);
            LinearLayout rimRow = new LinearLayout(this); rimRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] rims = {"Subtle", "Crisp", "Luminous"};
            for (int i = 0; i < rims.length; i++) {
                final int idx = i;
                TextView chip = pillBtn((prefs.getInt("rim_mode", 1) == i ? "● " : "") + rims[i]);
                chip.setOnClickListener(v -> {
                    prefs.edit().putInt("rim_mode", idx).apply(); applyThemeAccent();
                    u.d.dismiss(); showThemeStudio();
                });
                rimRow.addView(chip);
            }
            u.list.addView(rimRow);
            TextView accH = tv("ACCENT THEME", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams ahl = new LinearLayout.LayoutParams(-1, -2);
            ahl.topMargin = dp(14); accH.setLayoutParams(ahl); u.list.addView(accH);
            String[] accKeys = {"crimson", "cyan", "violet", "gold", "mono"};
            String[] accLabels = {"Crimson Eye", "Cyber Cyan", "Amethyst Violet", "Champagne Gold", "Pure Monochrome"};
            for (int i = 0; i < accKeys.length; i++) {
                final String key = accKeys[i];
                TextView b = ultraBtn((key.equals(prefs.getString("accent", "crimson")) ? "● " : "○ ") + accLabels[i], () -> {
                    prefs.edit().putString("accent", key).apply(); applyThemeAccent();
                    toast("Accent: " + key); u.d.dismiss(); showThemeStudio();
                });
                u.list.addView(b);
            }
            u.list.addView(ultraBtn("Reset to Default", () -> {
                prefs.edit().putString("bg_mode", "video").putBoolean("use_video", true)
                        .putInt("glass_opacity", 55).putInt("dim", 0).putInt("blur", 0)
                        .putInt("rim_mode", 1).putString("accent", "crimson").apply();
                releasePlayer(); applyWallpaperState(); applyThemeAccent();
                u.d.dismiss(); toast("Theme default ho gaya");
            }));
            u.d.show();
        } catch (Exception e) { toast("Theme Studio nahi khula"); }
    }
    private interface IntPick { void onPick(int v); }
    private LinearLayout themeSlider(String label, int cur, int min, int max, String suffix, IntPick pick) {
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(label + ": " + cur + suffix, 13.5f, 0xFFFFFFFF, true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(14); t.setLayoutParams(tl); col.addView(t);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min); sb.setProgress(Math.max(0, Math.min(max - min, cur - min)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                int v = min + p; t.setText(label + ": " + v + suffix);
                if (user) pick.onPick(v);
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        col.addView(sb);
        return col;
    }
    private void applyThemeAccent() {
        try {
            int accent = SoraV11.accentColor(this);
            if (progress != null)
                progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            if (soraLogo != null) {
                int sheen = 0xFF000000 | ((accent & 0xFEFEFE) >>> 1) | 0x7F7F7F;
                soraLogo.setAccent(accent, sheen);
            }
            View ai = findViewById(R.id.btnAi);
            if (ai != null && ai.getBackground() != null) {
                ai.getBackground().mutate();
                ai.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                        (accent & 0x00FFFFFF) | 0x66000000));
            }
            if (tabCount != null) tabCount.setTextColor(accent);
            int alpha = Math.round(255f * prefs.getInt("glass_opacity", 55) / 100f);
            alpha = Math.max(64, Math.min(217, alpha));
            if (searchBar != null && searchBar.getBackground() != null) {
                searchBar.getBackground().mutate(); searchBar.getBackground().setAlpha(alpha);
            }
            if (bottomNav != null && bottomNav.getBackground() != null) {
                bottomNav.getBackground().mutate(); bottomNav.getBackground().setAlpha(alpha);
            }
            int rim = prefs.getInt("rim_mode", 1);
            if (searchBar != null) searchBar.setElevation(dp(6 + rim * 5));
            if (bottomNav != null) bottomNav.setElevation(dp(6 + rim * 5));
        } catch (Exception ignored) {}
    }
    private void copyThemeMedia(Uri uri, boolean video) {
        io.execute(() -> {
            try {
                java.io.File out = new java.io.File(getFilesDir(), video ? "theme_video.mp4" : "theme_photo.jpg");
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.OutputStream os = new java.io.FileOutputStream(out)) {
                    if (in == null) throw new Exception("no stream");
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                prefs.edit().putString("bg_mode", video ? "custom_video" : "photo")
                        .putBoolean("use_video", video)
                        .putString(video ? "theme_video_path" : "theme_photo_path", out.getAbsolutePath())
                        .apply();
                runOnUiThread(() -> {
                    releasePlayer(); showHome(); applyWallpaperState();
                    toast(video ? "Live video wallpaper lag gaya" : "Photo wallpaper lag gaya");
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("File copy nahi hui — dusri file try karo"));
            }
        });
    }

    // ---- Sleep timer ----
    private void showSleepTimerSheet() {
        try {
            UltraSheet u = ultraSheet("Sleep Timer", "Time khatam hote hi audio/video band, aakhri 5 second volume dheere dheere kam");
            sleepCountdownTv = tv(SoraV11.sleepRemainingMs() > 0
                    ? "Bacha hai: " + SoraV11.formatCountdown(SoraV11.sleepRemainingMs())
                    : "Timer band hai", 15, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams scl = new LinearLayout.LayoutParams(-1, -2);
            scl.topMargin = dp(10); sleepCountdownTv.setLayoutParams(scl); u.list.addView(sleepCountdownTv);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            int[] mins = {15, 30, 45, 60};
            for (int m : mins) {
                TextView chip = pillBtn(m + "m");
                chip.setOnClickListener(v -> { startSleep(m); u.d.dismiss(); });
                row.addView(chip);
            }
            TextView off = pillBtn("Off");
            off.setOnClickListener(v -> {
                SoraV11.cancelSleep(); toast("Sleep timer band"); u.d.dismiss();
            });
            row.addView(off); u.list.addView(row);
            EditText custom = ultraInput("Custom minutes (jaise 90)", null, false);
            custom.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            u.list.addView(custom);
            u.list.addView(ultraBtn("Custom Timer Lagao", () -> {
                try {
                    int m = Integer.parseInt(custom.getText().toString().trim());
                    if (m <= 0 || m > 720) { toast("1 se 720 minute ke beech dalo"); return; }
                    startSleep(m); u.d.dismiss();
                } catch (Exception e) { toast("Sahi number dalo"); }
            }));
            u.d.show();
        } catch (Exception e) { toast("Sleep timer nahi khula"); }
    }
    private void startSleep(int minutes) {
        SoraV11.startSleep(this, minutes, sleepListener());
        toast("Sleep timer: " + minutes + " minute baad band hoga");
    }
    private void armSleepListener() { SoraV11.resumeSleep(this, sleepListener()); }
    private SoraV11.SleepListener sleepListener() {
        return new SoraV11.SleepListener() {
            public void onTick(long remainMs) {
                runOnUiThread(() -> {
                    if (sleepCountdownTv != null && sleepCountdownTv.isAttachedToWindow())
                        sleepCountdownTv.setText("Bacha hai: " + SoraV11.formatCountdown(remainMs));
                    if (remainMs <= 5000 && webView != null && !onHome) {
                        float vol = Math.max(0f, remainMs / 5000f);
                        webView.evaluateJavascript(
                                "document.querySelectorAll('video,audio').forEach(function(m){m.volume=" + vol + ";});", null);
                    }
                });
            }
            public void onExpire() {
                runOnUiThread(() -> {
                    try {
                        if (webView != null) webView.evaluateJavascript(
                                "document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.volume=1;});", null);
                        stopService(new Intent(MainActivity.this, SoraMediaService.class));
                        toast("Sleep timer: playback band ho gaya");
                    } catch (Exception ignored) {}
                });
            }
        };
    }

    // ---- Focus Guard ----
    private final Runnable focusTick = new Runnable() {
        public void run() {
            try {
                if (!onHome && currentUrl != null && currentUrl.startsWith("http")) {
                    String domain = domainOf(currentUrl);
                    int budget = SoraV11.focusBudgetMin(MainActivity.this, domain);
                    if (budget > 0) {
                        SoraV11.addFocusSec(MainActivity.this, domain, 10);
                        long used = SoraV11.focusUsedSecToday(MainActivity.this, domain);
                        if (used >= budget * 60L
                                && System.currentTimeMillis() > SoraV11.focusSnoozeUntil(MainActivity.this, domain)
                                && focusOverlay.getVisibility() != View.VISIBLE) {
                            focusDomainShown = domain;
                            focusText.setText("Daily Focus Limit Reached\n" + domain
                                    + "\nAaj " + (used / 60) + " minute ho gaye (limit " + budget + "m)");
                            focusOverlay.setVisibility(View.VISIBLE);
                            focusOverlay.bringToFront(); bottomZone.bringToFront();
                            try { focusOverlay.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
                        }
                    }
                }
            } catch (Exception ignored) {}
            v11Handler.postDelayed(this, 10000);
        }
    };
    private void showFocusGuard() {
        try {
            UltraSheet u = ultraSheet("Focus Guard", "Site ka daily time limit lagao — limit pura hote hi shield aayega");
            EditText domainIn = ultraInput("Domain (jaise instagram.com)", null, false);
            u.list.addView(domainIn);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            int[] budgets = {15, 30, 60};
            for (int b : budgets) {
                TextView chip = pillBtn(b + "m");
                chip.setOnClickListener(v -> {
                    String d = domainOf(domainIn.getText().toString().trim());
                    if (d.isEmpty() || !d.contains(".")) { toast("Sahi domain dalo"); return; }
                    SoraV11.setFocusBudget(this, d, b);
                    addFocusDomainIndex(d);
                    toast(d + " limit: " + b + " minute/day");
                    u.d.dismiss(); showFocusGuard();
                });
                row.addView(chip);
            }
            u.list.addView(row);
            String idx = prefs.getString("focus_domains", "");
            if (!idx.isEmpty()) for (String d : idx.split(",")) {
                if (d.trim().isEmpty()) continue;
                int budget = SoraV11.focusBudgetMin(this, d);
                long usedMin = SoraV11.focusUsedSecToday(this, d) / 60;
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_menu_tile);
                card.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
                cl.topMargin = dp(10); card.setLayoutParams(cl);
                card.addView(tv(d, 14.5f, 0xFFFFFFFF, true));
                card.addView(tv("Aaj use: " + usedMin + "m / Limit: " + (budget > 0 ? budget + "m" : "Off"),
                        12, 0x99FFFFFF, false));
                LinearLayout acts = new LinearLayout(this); acts.setOrientation(LinearLayout.HORIZONTAL);
                acts.addView(smallBtn("Limit Band Karo", R.drawable.ic_close, () -> {
                    SoraV11.setFocusBudget(this, d, 0); u.d.dismiss(); showFocusGuard();
                }));
                card.addView(acts); u.list.addView(card);
            } else {
                TextView empty = tv("Abhi koi limit nahi hai. Upar domain likh ke time chuno.",
                        13, 0x99FFFFFF, false);
                empty.setGravity(Gravity.CENTER); empty.setPadding(dp(10), dp(22), dp(10), dp(8));
                u.list.addView(empty);
            }
            u.d.show();
        } catch (Exception e) { toast("Focus Guard nahi khula"); }
    }
    private void addFocusDomainIndex(String d) {
        String idx = prefs.getString("focus_domains", "");
        for (String x : idx.split(",")) if (x.equals(d)) return;
        prefs.edit().putString("focus_domains", idx.isEmpty() ? d : idx + "," + d).apply();
    }

    // ---- Cache quota ----
    private void showCacheSheet() {
        try {
            UltraSheet u = ultraSheet("Storage & Cache", "Web cache quota aur cache saaf karo — login bache rahenge");
            TextView size = tv("Cache size gin raha hai...", 14, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams szl = new LinearLayout.LayoutParams(-1, -2);
            szl.topMargin = dp(10); size.setLayoutParams(szl); u.list.addView(size);
            io.execute(() -> {
                long bytes = SoraV11.cacheSizeBytes(this);
                runOnUiThread(() -> size.setText("Abhi cache: "
                        + String.format(Locale.US, "%.1f MB", bytes / 1048576.0)));
            });
            TextView qh = tv("WEB CACHE QUOTA", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams qhl = new LinearLayout.LayoutParams(-1, -2);
            qhl.topMargin = dp(16); qh.setLayoutParams(qhl); u.list.addView(qh);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            int[] quotas = {25, 50, 150, 300};
            String[] qlabels = {"25 MB", "50 MB", "150 MB", "300 MB"};
            for (int i = 0; i < quotas.length; i++) {
                final int q = quotas[i];
                TextView chip = pillBtn((prefs.getInt("cache_quota_mb", 50) == q ? "● " : "") + qlabels[i]);
                chip.setOnClickListener(v -> {
                    prefs.edit().putInt("cache_quota_mb", q).apply();
                    io.execute(() -> {
                        boolean applied = SoraV11.applyCacheQuota(this);
                        runOnUiThread(() -> toast(applied
                                ? "Cache quota " + q + " MB lag gaya"
                                : "Quota save ho gaya — is WebView version pe limit app nahi laga sakta, cache size yahi se saaf kar sakte ho"));
                    });
                    u.d.dismiss(); showCacheSheet();
                });
                row.addView(chip);
            }
            u.list.addView(row);
            u.list.addView(ultraBtn("Clear Cache Only (Keep Logins)", () -> {
                io.execute(() -> {
                    SoraV11.clearCacheOnly(this);
                    runOnUiThread(() -> {
                        try { android.webkit.WebView.clearClientCertPreferences(null); } catch (Exception ignored) {}
                        toast("Cache saaf ho gaya — login bache hain");
                        u.d.dismiss(); showCacheSheet();
                    });
                });
            }));
            u.d.show();
        } catch (Exception e) { toast("Cache sheet nahi khula"); }
    }


    // ================= v12 V8: Zapper / Bangs / Palette / PDF / Pulse / Watcher / Dock =================
    private boolean isPdfItem(SoraDownloadEngine.Item it) {
        return (it.mime != null && it.mime.contains("pdf"))
                || (it.name != null && it.name.toLowerCase(Locale.US).endsWith(".pdf"));
    }
    private void buildV12Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            zapBar = new FrameLayout(this);
            zapBar.setVisibility(View.GONE); zapBar.setElevation(dp(20));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_glass_static_web);
            row.setPadding(dp(14), dp(8), dp(8), dp(8));
            ImageView zi = new ImageView(this);
            zi.setImageResource(R.drawable.ic_zap);
            zi.setLayoutParams(new LinearLayout.LayoutParams(dp(20), dp(20)));
            row.addView(zi);
            zapBarText = tv("Tap any annoying banner to hide", 13, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams ztlp = new LinearLayout.LayoutParams(0, -2, 1);
            ztlp.leftMargin = dp(9); zapBarText.setLayoutParams(ztlp);
            row.addView(zapBarText);
            TextView undo = pillBtn("Undo");
            undo.setOnClickListener(v -> undoZap());
            row.addView(undo);
            TextView done = pillBtn("Done");
            done.setOnClickListener(v -> stopZap());
            row.addView(done);
            zapBar.addView(row, new FrameLayout.LayoutParams(-1, -2));
            FrameLayout.LayoutParams zlp = new FrameLayout.LayoutParams(-1, -2);
            zlp.gravity = Gravity.TOP; zlp.setMargins(dp(12), dp(52), dp(12), 0);
            zapBar.setLayoutParams(zlp);
            root.addView(zapBar);
        } catch (Exception ignored) {}
    }
    public class ZapBridge {
        private final Tab tab;
        ZapBridge(Tab t) { tab = t; }
        @android.webkit.JavascriptInterface
        public void onZap(String selector) {
            runOnUiThread(() -> {
                try {
                    if (selector == null || selector.trim().isEmpty()) return;
                    String host = null;
                    try { host = Uri.parse(tab.url).getHost(); } catch (Exception ignored) {}
                    if (host == null) return;
                    String domain = SoraPassVault.norm(host);
                    SoraV12.addZapped(MainActivity.this, domain, selector.trim());
                    zapUndoStack.push(selector.trim());
                    if (zapBarText != null) zapBarText.setText("Hidden! Zapped: "
                            + SoraV12.zappedCount(MainActivity.this, domain) + " — aur tap karo ya Done");
                    toast("Element hide ho gaya — is site pe hamesha hidden rahega");
                } catch (Exception ignored) {}
            });
        }
    }
    private void startZap() {
        try {
            Tab tab = activeTab();
            if (onHome || tab.wv == null || tab.url == null || !tab.url.startsWith("http")) {
                toast("Pehle koi website kholo, phir Zap Element chalega"); return;
            }
            String host = Uri.parse(tab.url).getHost();
            if (host != null && SoraV12.isTrusted(MainActivity.this, host)) {
                toast("Protected Banking Mode — is site pe Zapper band hai"); return;
            }
            zapUndoStack.clear();
            tab.wv.evaluateJavascript(SoraV12.zapJs(), null);
            if (zapBar != null) {
                zapBarText.setText("Tap any annoying banner to hide");
                zapBar.setVisibility(View.VISIBLE); zapBar.bringToFront(); bottomZone.bringToFront();
            }
            toast("Zapper On — jo banner hatana hai uspe tap karo");
        } catch (Exception e) { toast("Zapper shuru nahi hua"); }
    }
    private void stopZap() {
        try {
            Tab tab = activeTab();
            if (tab.wv != null) tab.wv.evaluateJavascript(SoraV12.zapOffJs(), null);
            if (zapBar != null) zapBar.setVisibility(View.GONE);
            toast("Zapper band — hidden elements save hain");
        } catch (Exception ignored) {}
    }
    private void undoZap() {
        try {
            if (zapUndoStack.isEmpty()) { toast("Undo karne ko kuch nahi hai"); return; }
            String sel = zapUndoStack.pop();
            Tab tab = activeTab();
            String host = Uri.parse(tab.url).getHost();
            if (host != null) SoraV12.removeZapped(this, SoraPassVault.norm(host), sel);
            if (tab.wv != null) tab.wv.evaluateJavascript(SoraV12.undoZapJs(sel), null);
            toast("Element wapas aa gaya");
        } catch (Exception ignored) {}
    }
    private void applyZapped(WebView v, String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null || SoraV12.isTrusted(MainActivity.this, host)) return;
            java.util.List<String> sels = SoraV12.getZapped(this, SoraPassVault.norm(host));
            if (!sels.isEmpty()) v.evaluateJavascript(SoraV12.applyZappedJs(sels), null);
        } catch (Exception ignored) {}
    }

    private void showAdBlocker2() {
        try {
            UltraSheet u = ultraSheet("Ad Blocker 2.0",
                    "Built-in " + SoraAdBlocker.get(this).listSize() + " rules • Custom lists + apne domains");
            u.list.addView(toggleRow("Ad Blocker", SoraAdBlocker.get(this).blockedCount() + " blocked ab tak",
                    SoraAdBlocker.get(this).isEnabled(), on -> {
                        SoraAdBlocker.get(this).setEnabled(on); updatePrivacyPill();
                        toast(on ? "Ad blocker On" : "Ad blocker Band");
                    }));
            TextView h = tv("CUSTOM FILTER LISTS", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
            hlp.topMargin = dp(16); h.setLayoutParams(hlp); u.list.addView(h);
            TextView count = tv("Custom rules: " + prefs.getInt("filter_hosts_count", 0), 12.5f, 0xB3FFFFFF, false);
            u.list.addView(count);
            for (String listUrl : SoraV12.getFilterListUrls(this)) {
                TextView row = tv(listUrl + "   (tap = hatao)", 12.5f, 0xFFFFFFFF, false);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp); pressAnim(row);
                row.setOnClickListener(v -> { SoraV12.removeFilterListUrl(this, listUrl); u.d.dismiss(); showAdBlocker2(); });
                u.list.addView(row);
            }
            EditText urlIn = ultraInput("Filter list URL (hosts/Adblock format)...", null, false);
            u.list.addView(urlIn);
            u.list.addView(ultraBtn("List Add Karo", () -> {
                String v = urlIn.getText().toString().trim();
                if (!v.startsWith("http")) { toast("Sahi URL dalo (https://...)"); return; }
                SoraV12.addFilterListUrl(this, v);
                toast("List add ho gayi — Update dabao");
                u.d.dismiss(); showAdBlocker2();
            }));
            u.list.addView(ultraBtn("Update Lists Now", () -> {
                toast("Lists download ho rahi hain...");
                SoraV12.updateFilterLists(this, n -> runOnUiThread(() -> {
                    SoraAdBlocker.get(this).reloadCustomHosts();
                    toast(n > 0 ? "Custom filter ready: " + n + " rules" : "List download nahi hui — URL/net check karo");
                    u.d.dismiss(); showAdBlocker2();
                }));
            }));
            TextView h2 = tv("APNE DOMAINS (SEARCH)", 10.5f, 0x80FFFFFF, true);
            LinearLayout.LayoutParams h2lp = new LinearLayout.LayoutParams(-1, -2);
            h2lp.topMargin = dp(18); h2.setLayoutParams(h2lp); u.list.addView(h2);
            EditText search = ultraInput("Domain search / add karo (example.com)...", null, false);
            u.list.addView(search);
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            Runnable[] render = new Runnable[1];
            render[0] = () -> {
                items.removeAllViews();
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                for (String d : SoraV12.listManualWhitelist(this)) {
                    if (!q.isEmpty() && !d.contains(q)) continue;
                    items.addView(domainRow(d, "Whitelisted (ads allow)", () -> {
                        SoraV12.removeManualWhitelist(this, d);
                        SoraAdBlocker.get(this).refreshManualLists(); render[0].run();
                    }));
                }
                for (String d : SoraV12.listManualBlock(this)) {
                    if (!q.isEmpty() && !d.contains(q)) continue;
                    items.addView(domainRow(d, "Blocked by you", () -> {
                        SoraV12.removeManualBlock(this, d);
                        SoraAdBlocker.get(this).refreshManualLists(); render[0].run();
                    }));
                }
            };
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) { render[0].run(); }
                public void afterTextChanged(android.text.Editable s) {}
            });
            render[0].run();
            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            TextView allow = pillBtn("Whitelist Add");
            allow.setOnClickListener(v -> {
                String d = domainOf(search.getText().toString().trim());
                if (d.isEmpty() || !d.contains(".")) { toast("Sahi domain likho"); return; }
                SoraV12.addManualWhitelist(this, d);
                SoraAdBlocker.get(this).refreshManualLists();
                toast(d + " whitelist ho gaya"); render[0].run();
            });
            btnRow.addView(allow);
            TextView block = pillBtn("Block Add");
            block.setOnClickListener(v -> {
                String d = domainOf(search.getText().toString().trim());
                if (d.isEmpty() || !d.contains(".")) { toast("Sahi domain likho"); return; }
                SoraV12.addManualBlock(this, d);
                SoraAdBlocker.get(this).refreshManualLists();
                toast(d + " block ho gaya"); render[0].run();
            });
            btnRow.addView(block);
            u.list.addView(btnRow);
            u.d.show();
        } catch (Exception e) { toast("Ad Blocker sheet nahi khula"); }
    }
    private View domainRow(String domain, String sub, Runnable remove) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_menu_tile);
        row.setPadding(dp(13), dp(10), dp(8), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8); row.setLayoutParams(lp);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        mid.addView(tv(domain, 13.5f, 0xFFFFFFFF, true));
        mid.addView(tv(sub, 11, 0x99FFFFFF, false));
        row.addView(mid);
        TextView del = pillBtn("Hatao");
        del.setOnClickListener(v -> remove.run());
        row.addView(del);
        return row;
    }

    private void showBangsSheet() {
        try {
            UltraSheet u = ultraSheet("Search Bangs", "Search bar me !yt gaana, !amz phone, !ai sawal — seedha wahi khulega");
            u.list.addView(toggleRow("Bangs On", "Band karne pe ! wala text normal search hoga",
                    prefs.getBoolean("bangs_on", true),
                    on -> prefs.edit().putBoolean("bangs_on", on).apply()));
            for (String[] b : SoraV12.bangList(this)) {
                TextView row = tv(b[0] + "   •   " + b[1], 13.5f, 0xFFFFFFFF, false);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp); pressAnim(row);
                final String bang = b[0] + " ";
                row.setOnClickListener(v -> {
                    u.d.dismiss(); showHome();
                    addressInput.setText(bang); addressInput.requestFocus();
                    addressInput.setSelection(bang.length());
                });
                u.list.addView(row);
            }
            EditText sc = ultraInput("Apna shortcut (bina ! ke, jaise map)", null, false);
            u.list.addView(sc);
            EditText tpl = ultraInput("URL template, %s = query (https://maps.google.com/?q=%s)", null, false);
            u.list.addView(tpl);
            u.list.addView(ultraBtn("Custom Bang Add Karo", () -> {
                String k = sc.getText().toString().trim().replace("!", "").toLowerCase(Locale.US);
                String t = tpl.getText().toString().trim();
                if (k.isEmpty() || !t.contains("%s")) { toast("Shortcut aur %s wala URL dono chahiye"); return; }
                SoraV12.setCustomBang(this, k, t);
                toast("!" + k + " bang ready hai");
                u.d.dismiss(); showBangsSheet();
            }));
            u.d.show();
        } catch (Exception e) { toast("Bangs sheet nahi khula"); }
    }

    private void showCommandPalette(String initial) {
        try {
            UltraSheet u = ultraSheet("Commands", "Tab, bookmark, note ya action — type karke turant kholo");
            EditText search = ultraInput("Search commands...", initial, false);
            u.list.addView(search);
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            Runnable[] render = new Runnable[1];
            render[0] = () -> {
                items.removeAllViews();
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                java.util.List<Object[]> entries = new ArrayList<>();
                for (int i = 0; i < tabs.size(); i++) {
                    Tab t = tabs.get(i);
                    if (t.url == null || t.url.isEmpty()) continue;
                    final int idx = i;
                    entries.add(new Object[]{"Tab: " + (t.title == null ? domainOf(t.url) : t.title),
                            domainOf(t.url), (Runnable) () -> { u.d.dismiss(); switchToTab(idx); showWeb(); }});
                }
                for (String[] e : readList("bookmarks"))
                    entries.add(new Object[]{"Bookmark: " + e[0], domainOf(e[1]),
                            (Runnable) () -> { u.d.dismiss(); openUrl(e[1]); }});
                try {
                    JSONArray notes = loadNotes();
                    for (int i = 0; i < notes.length(); i++) {
                        JSONObject o = notes.getJSONObject(i);
                        String text = o.optString("text", "");
                        if (text.isEmpty()) continue;
                        entries.add(new Object[]{"Note: " + (text.length() > 60 ? text.substring(0, 60) : text),
                                o.optString("title", "Sora Notes"),
                                (Runnable) () -> { u.d.dismiss(); showNotes(); }});
                    }
                } catch (Exception ignored) {}
                Object[][] actions = {
                    {"Split Screen", (Runnable) () -> { u.d.dismiss(); toggleSplit(); }},
                    {"Zap Element", (Runnable) () -> { u.d.dismiss(); startZap(); }},
                    {"Sora AI", (Runnable) () -> { u.d.dismiss(); showAiSheet(); }},
                    {"Compare Tabs", (Runnable) () -> { u.d.dismiss(); showCompareTabs(null); }},
                    {"Wi-Fi Drop", (Runnable) () -> { u.d.dismiss(); showWifiDrop(); }},
                    {"Theme Studio", (Runnable) () -> { u.d.dismiss(); showThemeStudio(); }},
                    {"Reader Mode", (Runnable) () -> { u.d.dismiss(); toggleReader(); }},
                    {"Translate Bilingual", (Runnable) () -> { u.d.dismiss(); showBilingualSheet(); }},
                    {"Full Screenshot", (Runnable) () -> { u.d.dismiss(); showScreenshotSheet(); }},
                    {"Fire Wipe", (Runnable) () -> { u.d.dismiss(); confirmFireWipe(); }},
                    {"Downloads", (Runnable) () -> { u.d.dismiss(); requireBio(this::showDownloads); }},
                    {"Password Vault", (Runnable) () -> { u.d.dismiss(); openPasswordVault(); }},
                    {"API Hub", (Runnable) () -> { u.d.dismiss(); new SoraApiHub(this).show(); }},
                    {"Sora Pulse", (Runnable) () -> { u.d.dismiss(); showPulse(); }},
                    {"Page Watcher", (Runnable) () -> { u.d.dismiss(); showPageWatcher(); }},
                    {"Settings", (Runnable) () -> { u.d.dismiss(); showSettings(); }},
                };
                for (Object[] a : actions)
                    entries.add(new Object[]{(String) a[0], "Action", a[1]});
                int shown = 0;
                for (Object[] e : entries) {
                    if (shown >= 30) break;
                    String hay = ((String) e[0] + " " + (String) e[1]).toLowerCase(Locale.US);
                    if (!q.isEmpty() && !fuzzyMatch(hay, q)) continue;
                    shown++;
                    TextView row = tv((String) e[0], 13.5f, 0xFFFFFFFF, false);
                    row.setMaxLines(1); row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.setBackgroundResource(R.drawable.bg_menu_tile);
                    row.setPadding(dp(13), dp(12), dp(13), dp(12));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                    rlp.topMargin = dp(8); row.setLayoutParams(rlp); pressAnim(row);
                    Runnable act = (Runnable) e[2];
                    row.setOnClickListener(v -> { try { act.run(); } catch (Exception ignored) {} });
                    items.addView(row);
                }
                if (shown == 0) items.addView(tv("Kuch nahi mila — dusra shabd try karo", 13, 0x99FFFFFF, false));
            };
            search.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) { render[0].run(); }
                public void afterTextChanged(android.text.Editable s) {}
            });
            render[0].run();
            u.d.show();
            search.requestFocus();
        } catch (Exception e) { toast("Command Palette nahi khula"); }
    }
    private boolean fuzzyMatch(String hay, String q) {
        int i = 0;
        for (int j = 0; j < hay.length() && i < q.length(); j++)
            if (hay.charAt(j) == q.charAt(i)) i++;
        return i == q.length();
    }

    private void detectFeed(WebView v, Tab tab) {
        try {
            if (tab != activeTab()) return;
            v.evaluateJavascript("(function(){var l=document.querySelector('link[rel=\"alternate\"][type=\"application/rss+xml\"],link[rel=\"alternate\"][type=\"application/atom+xml\"]');return l?l.href:'';})()",
                    val -> {
                        try {
                            String f = val == null ? "" : val.replace("\"", "").trim();
                            detectedFeedUrl = f.startsWith("http") ? f : "";
                        } catch (Exception ignored) {}
                    });
        } catch (Exception ignored) {}
    }
    private void followDetectedFeed() {
        if (detectedFeedUrl == null || detectedFeedUrl.isEmpty()) {
            toast("Is page pe RSS feed nahi mila — Pulse me khud URL add kar sakte ho");
            showPulse(); return;
        }
        SoraV12.addFeed(this, detectedFeedUrl);
        toast("Feed follow ho gaya — Sora Pulse me dikhega");
        showPulse();
    }
    private void showPulse() {
        try {
            UltraSheet u = ultraSheet("Sora Pulse", "Apne follow kiye hue RSS/Atom feeds ki taaza khabar");
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            items.addView(tv("Feeds load ho rahe hain...", 13, 0x99FFFFFF, false));
            final java.util.List<String[]> all = new ArrayList<>();
            io.execute(() -> {
                for (String feed : SoraV12.getFeeds(this)) {
                    try { all.addAll(SoraV12.parseFeed(feed)); } catch (Exception ignored) {}
                }
                runOnUiThread(() -> {
                    try {
                        items.removeAllViews();
                        if (all.isEmpty()) {
                            items.addView(tv("Abhi koi khabar nahi — neeche feed URL add karo, ya kisi blog pe menu se Follow Feed dabao.",
                                    13, 0xB3FFFFFF, false));
                            return;
                        }
                        for (int i = 0; i < Math.min(all.size(), 40); i++) {
                            String[] it = all.get(i);
                            LinearLayout card = new LinearLayout(this);
                            card.setOrientation(LinearLayout.VERTICAL);
                            card.setBackgroundResource(R.drawable.bg_menu_tile);
                            card.setPadding(dp(13), dp(11), dp(13), dp(11));
                            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                            clp.topMargin = dp(9); card.setLayoutParams(clp);
                            card.addView(tv(it[4] + (it[3].isEmpty() ? "" : "  •  " + it[3]), 11, 0xFF67E8F9, true));
                            TextView title = tv(it[0], 14.5f, 0xFFFFFFFF, true);
                            title.setMaxLines(3); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
                            tlp.topMargin = dp(4); title.setLayoutParams(tlp);
                            card.addView(title);
                            if (!it[2].isEmpty()) {
                                TextView ex = tv(it[2], 12, 0xB3FFFFFF, false);
                                ex.setMaxLines(2); ex.setEllipsize(android.text.TextUtils.TruncateAt.END);
                                card.addView(ex);
                            }
                            pressAnim(card);
                            final String link = it[1];
                            card.setOnClickListener(v -> { u.d.dismiss(); openUrl(link); });
                            items.addView(card);
                        }
                    } catch (Exception ignored) {}
                });
            });
            u.list.addView(ultraBtn("AI Daily Digest (5 bullet briefing)", () -> {
                if (all.isEmpty()) { toast("Pehle feeds load hone do"); return; }
                StringBuilder sb = new StringBuilder("In taaza headlines ka crisp 5-bullet morning briefing Hinglish me banao:\n");
                for (int i = 0; i < Math.min(all.size(), 10); i++)
                    sb.append("- ").append(all.get(i)[0]).append(" | ").append(all.get(i)[2]).append("\n");
                pendingAiText = sb.toString();
                u.d.dismiss(); showAiSheet();
            }));
            EditText feedIn = ultraInput("Feed URL add karo (https://.../rss)", null, false);
            u.list.addView(feedIn);
            u.list.addView(ultraBtn("Feed Add Karo", () -> {
                String v = feedIn.getText().toString().trim();
                if (!v.startsWith("http")) { toast("Sahi feed URL dalo"); return; }
                SoraV12.addFeed(this, v);
                toast("Feed add ho gaya");
                u.d.dismiss(); showPulse();
            }));
            for (String feed : SoraV12.getFeeds(this)) {
                TextView row = tv(feed + "   (tap = unfollow)", 11.5f, 0x99FFFFFF, false);
                row.setMaxLines(1); row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                pressAnim(row);
                row.setOnClickListener(v -> { SoraV12.removeFeed(this, feed); u.d.dismiss(); showPulse(); });
                u.list.addView(row);
            }
            u.d.show();
        } catch (Exception e) { toast("Sora Pulse nahi khula"); }
    }

    private void watchCurrentPage() {
        Tab tab = activeTab();
        if (onHome || tab.url == null || !tab.url.startsWith("http")) {
            toast("Pehle woh page kholo jise watch karna hai"); return;
        }
        try {
            UltraSheet u = ultraSheet("Watch Page for Changes",
                    "Result/price/update badle to notification milega. Background check battery-friendly hai.");
            u.list.addView(tv(tab.title != null ? tab.title : domainOf(tab.url), 14, 0xFFFFFFFF, true));
            u.list.addView(tv(domainOf(tab.url), 12, 0x99FFFFFF, false));
            EditText kw = ultraInput("Keyword (optional, jaise Result ya price)", null, false);
            u.list.addView(kw);
            final int[] interval = {6};
            final boolean[] wifi = {true};
            LinearLayout chips = new LinearLayout(this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            for (int h : new int[]{1, 6, 12, 24}) {
                TextView chip = pillBtn(h + " Hour" + (h > 1 ? "s" : ""));
                chip.setOnClickListener(v -> { interval[0] = h; toast("Har " + h + " ghante check hoga"); });
                chips.addView(chip);
            }
            u.list.addView(chips);
            u.list.addView(toggleRow("Wi-Fi Only", "Mobile data bachega, sirf Wi-Fi pe check", true,
                    on -> wifi[0] = on));
            u.list.addView(ultraBtn("Watch Shuru Karo", () -> {
                SoraV12.addWatcher(this, tab.url, tab.title != null ? tab.title : domainOf(tab.url),
                        kw.getText().toString().trim(), interval[0], wifi[0]);
                SoraV12.schedule(this);
                toast("Page watch ho raha hai — badlav pe notification milega");
                u.d.dismiss();
            }));
            u.d.show();
        } catch (Exception e) { toast("Watcher sheet nahi khula"); }
    }
    private void showPageWatcher() {
        try {
            UltraSheet u = ultraSheet("Page Watcher", "Watch kiye hue pages — pause, abhi check, ya delete karo");
            java.util.List<JSONObject> watchers = SoraV12.getWatchers(this);
            if (watchers.isEmpty())
                u.list.addView(tv("Abhi koi page watch nahi ho raha. Kisi result/price page pe menu se Watch Page dabao.",
                        13, 0xB3FFFFFF, false));
            for (int i = 0; i < watchers.size(); i++) {
                JSONObject o = watchers.get(i);
                if (o == null) continue;
                final String url = o.optString("url");
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundResource(R.drawable.bg_menu_tile);
                card.setPadding(dp(13), dp(11), dp(13), dp(11));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.topMargin = dp(9); card.setLayoutParams(clp);
                card.addView(tv(o.optString("label", domainOf(url)), 14, 0xFFFFFFFF, true));
                long last = o.optLong("lastChecked", 0);
                String meta = domainOf(url) + "  •  Har " + o.optInt("intervalH", 6) + "h"
                        + (o.optBoolean("wifi", true) ? "  •  Wi-Fi only" : "")
                        + (o.optBoolean("paused", false) ? "  •  Paused" : "")
                        + (last > 0 ? "  •  Last: " + new java.text.SimpleDateFormat("d MMM h:mm a", Locale.US)
                                .format(new java.util.Date(last)) : "  •  Abhi check nahi hua");
                card.addView(tv(meta, 11.5f, 0x99FFFFFF, false));
                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                actions.addView(smallBtn("Kholo", R.drawable.ic_link, () -> { u.d.dismiss(); openUrl(url); }));
                actions.addView(smallBtn(o.optBoolean("paused", false) ? "Resume" : "Pause",
                        R.drawable.ic_pause, () -> {
                            SoraV12.setWatcherPaused(this, url, !o.optBoolean("paused", false));
                            SoraV12.schedule(this);
                            u.d.dismiss(); showPageWatcher();
                        }));
                actions.addView(smallBtn("Check Now", R.drawable.ic_refresh, () -> {
                    toast("Check ho raha hai...");
                    io.execute(() -> {
                        boolean changed = false;
                        try { JSONObject w = SoraV12.getWatcher(this, url); changed = w != null && SoraV12.checkOne(this, w); } catch (Exception ignored) {}
                        final boolean ch = changed;
                        runOnUiThread(() -> {
                            toast(ch ? "Page badal gaya hai! Kholo aur dekho" : "Abhi koi badlav nahi hai");
                            u.d.dismiss(); showPageWatcher();
                        });
                    });
                }));
                actions.addView(smallBtn("Delete", R.drawable.ic_delete, () -> {
                    SoraV12.removeWatcher(this, url);
                    SoraV12.schedule(this);
                    toast("Watcher delete ho gaya");
                    u.d.dismiss(); showPageWatcher();
                }));
                card.addView(actions);
                u.list.addView(card);
            }
            u.list.addView(ultraBtn("Current Page Watch Karo", () -> { u.d.dismiss(); watchCurrentPage(); }));
            u.d.show();
        } catch (Exception e) { toast("Page Watcher nahi khula"); }
    }

    private int dockIcon(String action) {
        switch (action) {
            case "Back": return R.drawable.ic_back;
            case "Forward": return R.drawable.ic_forward;
            case "Home": return R.drawable.ic_home;
            case "Tabs": return R.drawable.ic_tab;
            case "Menu": return R.drawable.ic_more;
            case "Sora AI": return R.drawable.ic_sparkle;
            case "Downloads": return R.drawable.ic_download;
            case "Reload": return R.drawable.ic_refresh;
            case "Bookmarks": case "Bookmark": return R.drawable.ic_bookmark;
            case "Search": return R.drawable.ic_search;
            case "Share": return R.drawable.ic_share;
            case "History": return R.drawable.ic_history;
            case "Find": return R.drawable.ic_find;
            case "Reader": return R.drawable.ic_text;
            case "Translate": return R.drawable.ic_translate;
            case "Desktop": return R.drawable.ic_desktop;
            case "Incognito": return R.drawable.ic_incognito;
            case "Voice": return R.drawable.ic_mic;
            case "Settings": return R.drawable.ic_settings;
            case "Split Screen": return R.drawable.ic_split;
            case "Commands": return R.drawable.ic_command;
            case "New Tab": case "NewTab": return R.drawable.ic_add;
            default: return R.drawable.ic_home;
        }
    }
    private void dockAction(String action) {
        try {
            switch (action) {
                case "Back": {
                    Tab t = activeTab();
                    if (!onHome && t.wv != null && t.wv.canGoBack()) t.wv.goBack();
                    else if (!onHome && !splitOn) showHome();
                    break;
                }
                case "Forward": {
                    Tab t = activeTab();
                    if (t.wv != null && t.wv.canGoForward()) { t.wv.onResume(); showWeb(); t.wv.goForward(); }
                    break;
                }
                case "Home": showHome(); break;
                case "Tabs":
                    buildTabGrid(); tabOverlay.setVisibility(View.VISIBLE);
                    tabOverlay.setAlpha(0f); tabOverlay.animate().alpha(1f).setDuration(200).start();
                    stopGlassLoop(); updateBlurEnabled();
                    break;
                case "Menu": showMenu(); break;
                case "Sora AI": showAiSheet(); break;
                case "Downloads": requireBio(this::showDownloads); break;
                case "Reload": if (!onHome && webView != null) webView.reload(); break;
                case "Bookmarks": case "Bookmark": showBookmarks(); break;
                case "Search": showHome(); addressInput.requestFocus(); break;
                case "Share": try { Intent si = new Intent(Intent.ACTION_SEND).setType("text/plain");
                    si.putExtra(Intent.EXTRA_TEXT, currentUrl);
                    startActivity(Intent.createChooser(si, "Share link")); } catch (Exception ignored) {} break;
                case "History": showHistory(); break;
                case "Find": showFindBar(); break;
                case "Reader": toggleReader(); break;
                case "Translate": showTranslatePage(); break;
                case "Desktop": desktopMode = !desktopMode;
                    prefs.edit().putString("ua_mode", desktopMode ? "windows" : "mobile").apply();
                    applyUaToAll(); if (!onHome && webView != null) webView.reload(); break;
                case "Incognito": requireBio(() -> newTab(true)); break;
                case "Voice": startVoiceSearch(); break;
                case "Settings": showSettings(); break;
                case "Split Screen": toggleSplit(); break;
                case "Commands": showCommandPalette(""); break;
                case "New Tab": case "NewTab": newTab(false); break;
            }
        } catch (Exception ignored) {}
    }
    /** Bottom dock ke 5 slots user ke chune hue actions se dobara banao.
     *  Swipe gestures bottomZone pe hain, dock ke andar nahi — isliye safe hai. */
    private void applyDockCustom() {
        try {
            if (bottomNav == null) return;
            java.util.List<String> slots = SoraV12.getDockSlots(this);
            if (slots.size() != 5) return;
            bottomNav.removeAllViews();
            for (String action : slots) {
                if (action.equals("Tabs")) {
                    FrameLayout f = new FrameLayout(this);
                    f.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
                    TextView count = new TextView(this);
                    count.setLayoutParams(new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
                    count.setBackgroundResource(R.drawable.bg_tab_counter);
                    count.setGravity(Gravity.CENTER);
                    count.setText(String.valueOf(tabs.size()));
                    count.setTextColor(0xFFFFFFFF); count.setTextSize(12);
                    count.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    f.addView(count);
                    tabCount = count;
                    pressAnim(f);
                    f.setOnClickListener(v -> dockAction("Tabs"));
                    bottomNav.addView(f);
                } else {
                    ImageView iv = new ImageView(this);
                    iv.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
                    iv.setPadding(dp(16), dp(16), dp(16), dp(16));
                    iv.setImageResource(dockIcon(action));
                    iv.setContentDescription(action);
                    pressAnim(iv);
                    final String a = action;
                    iv.setOnClickListener(v -> dockAction(a));
                    bottomNav.addView(iv);
                }
            }
            updateTabUi();
        } catch (Exception ignored) {}
    }
    private void showDockCustomizer() {
        try {
            UltraSheet u = ultraSheet("Customize Bottom Bar",
                    "Neeche wale 5 button apne hisaab se rakho — ek haath se aasan pade");
            final java.util.List<String> slots = new ArrayList<>(SoraV12.getDockSlots(this));
            LinearLayout preview = new LinearLayout(this);
            preview.setOrientation(LinearLayout.HORIZONTAL);
            preview.setBackgroundResource(R.drawable.bg_bottom_nav);
            preview.setPadding(dp(6), dp(8), dp(6), dp(8));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(56));
            plp.topMargin = dp(10); preview.setLayoutParams(plp);
            u.list.addView(preview);
            Runnable[] renderPreview = new Runnable[1];
            renderPreview[0] = () -> {
                preview.removeAllViews();
                for (String a : slots) {
                    ImageView iv = new ImageView(this);
                    iv.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
                    iv.setPadding(dp(14), dp(10), dp(14), dp(10));
                    iv.setImageResource(dockIcon(a));
                    preview.addView(iv);
                }
            };
            renderPreview[0].run();
            for (int i = 0; i < 5; i++) {
                final int slot = i;
                TextView row = tv("Slot " + (i + 1) + ":  " + slots.get(i) + "   (tap = badlo)",
                        13.5f, 0xFFFFFFFF, false);
                row.setBackgroundResource(R.drawable.bg_menu_tile);
                row.setPadding(dp(13), dp(12), dp(13), dp(12));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(8); row.setLayoutParams(rlp); pressAnim(row);
                row.setOnClickListener(v -> {
                    String[] opts = SoraV12.AVAILABLE_DOCK_ACTIONS;
                    showSimple("Slot " + (slot + 1) + " me kya rakhoon?", null, opts, which -> {
                        slots.set(slot, opts[which]);
                        row.setText("Slot " + (slot + 1) + ":  " + opts[which] + "   (tap = badlo)");
                        renderPreview[0].run();
                    });
                });
                u.list.addView(row);
            }
            u.list.addView(ultraBtn("Save Karo", () -> {
                SoraV12.setDockSlots(this, slots);
                applyDockCustom();
                toast("Bottom bar badal gaya");
                u.d.dismiss();
            }));
            u.list.addView(ultraBtn("Reset Default (Back Forward Home Tabs Menu)", () -> {
                SoraV12.setDockSlots(this, java.util.Arrays.asList("Back", "Forward", "Home", "Tabs", "Menu"));
                applyDockCustom();
                toast("Default bottom bar wapas aa gaya");
                u.d.dismiss();
            }));
            u.d.show();
        } catch (Exception e) { toast("Dock customizer nahi khula"); }
    }

    private void showTrustedSites() {
        try {
            UltraSheet u = ultraSheet("Trusted / Banking Sites",
                    "In sites pe userscript/booster/zapper band, HTTPS-only, Protected Banking Mode badge");
            u.list.addView(toggleRow("Safe Browsing", "Khatarnak/phishing site pe browser warning",
                    prefs.getBoolean("safe_browsing", true), on -> {
                        prefs.edit().putBoolean("safe_browsing", on).apply();
                        toast(on ? "Safe Browsing On" : "Safe Browsing Band");
                    }));
            LinearLayout items = new LinearLayout(this);
            items.setOrientation(LinearLayout.VERTICAL);
            u.list.addView(items);
            Runnable[] render = new Runnable[1];
            render[0] = () -> {
                items.removeAllViews();
                if (SoraV12.getTrustedSites(this).isEmpty())
                    items.addView(tv("Abhi koi trusted site nahi — apne bank ka domain neeche add karo.",
                            13, 0xB3FFFFFF, false));
                for (String d : SoraV12.getTrustedSites(this))
                    items.addView(domainRow(d, "Protected Banking Mode", () -> {
                        SoraV12.removeTrusted(this, d); render[0].run();
                    }));
            };
            render[0].run();
            EditText in = ultraInput("Bank domain (jaise onlinesbi.sbi)", null, false);
            u.list.addView(in);
            u.list.addView(ultraBtn("Trusted Site Add Karo", () -> {
                String d = domainOf(in.getText().toString().trim());
                if (d.isEmpty() || !d.contains(".")) { toast("Sahi domain likho"); return; }
                SoraV12.addTrusted(this, d);
                toast(d + " Protected Banking Mode me hai");
                render[0].run();
            }));
            if (!onHome && currentUrl != null && currentUrl.startsWith("http"))
                u.list.addView(ultraBtn("Current Site (" + domainOf(currentUrl) + ") Trusted Karo", () -> {
                    SoraV12.addTrusted(this, domainOf(currentUrl));
                    toast(domainOf(currentUrl) + " trusted ho gaya");
                    render[0].run();
                }));
            u.d.show();
        } catch (Exception e) { toast("Trusted sites sheet nahi khula"); }
    }


    // ---------- v13 V9: Instant/Voice/Studio/Form/Study/Health ----------
    private void buildV13Overlays() {
        try {
            FrameLayout root = findViewById(R.id.root);
            autofillPill = new FrameLayout(this);
            autofillPill.setVisibility(View.GONE);
            autofillPill.setElevation(dp(18));
            LinearLayout arow = new LinearLayout(this);
            arow.setOrientation(LinearLayout.HORIZONTAL); arow.setGravity(Gravity.CENTER_VERTICAL);
            arow.setBackgroundResource(R.drawable.bg_glass_pill_button);
            arow.setPadding(dp(16), dp(11), dp(16), dp(11));
            ImageView ai = new ImageView(this);
            ai.setImageResource(R.drawable.ic_form);
            ai.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
            arow.addView(ai);
            TextView at = tv("Autofill Profile", 13.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams atlp = new LinearLayout.LayoutParams(-2, -2);
            atlp.leftMargin = dp(9); at.setLayoutParams(atlp);
            arow.addView(at);
            autofillPill.addView(arow, new FrameLayout.LayoutParams(-2, -2));
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(-2, -2);
            alp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            alp.bottomMargin = dp(252);
            autofillPill.setLayoutParams(alp);
            pressAnim(autofillPill);
            autofillPill.setOnClickListener(v -> fillFormNow());
            root.addView(autofillPill);

            studyPill = new FrameLayout(this);
            studyPill.setVisibility(View.GONE);
            studyPill.setElevation(dp(18));
            LinearLayout srow = new LinearLayout(this);
            srow.setOrientation(LinearLayout.HORIZONTAL); srow.setGravity(Gravity.CENTER_VERTICAL);
            srow.setBackgroundResource(R.drawable.bg_glass_pill_button);
            srow.setPadding(dp(16), dp(11), dp(16), dp(11));
            ImageView si = new ImageView(this);
            si.setImageResource(R.drawable.ic_study);
            si.setLayoutParams(new LinearLayout.LayoutParams(dp(18), dp(18)));
            srow.addView(si);
            TextView st2 = tv("Study Flashcards", 13.5f, 0xFFFFFFFF, true);
            LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-2, -2);
            stlp.leftMargin = dp(9); st2.setLayoutParams(stlp);
            srow.addView(st2);
            studyPill.addView(srow, new FrameLayout.LayoutParams(-2, -2));
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-2, -2);
            slp.gravity = Gravity.BOTTOM | Gravity.END;
            slp.bottomMargin = dp(196); slp.rightMargin = dp(16);
            studyPill.setLayoutParams(slp);
            pressAnim(studyPill);
            studyPill.setOnClickListener(v -> showStudyFromPage());
            root.addView(studyPill);
        } catch (Exception ignored) {}
    }
    private void hideAutofillPill() {
        if (autofillPill != null) autofillPill.setVisibility(View.GONE);
    }
    private void maybeShowAutofillPill(Tab tab, String url) {
        try {
            hideAutofillPill();
            if (tab == null || tab.incognito || tab.wv == null || url == null
                    || !url.startsWith("https://")) return;
            if (!SoraV13.hasFormProfile(this)) return;
            tab.wv.evaluateJavascript(SoraV13.autofillDetectJs(), value -> {
                try {
                    int n = 0;
                    try { n = Integer.parseInt(String.valueOf(value).trim()); } catch (Exception ignored) {}
                    if (n > 0 && tab == activeTab() && !onHome && autofillPill != null)
                        autofillPill.setVisibility(View.VISIBLE);
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }
    private void fillFormNow() {
        try {
            Tab tab = activeTab();
            if (tab == null || tab.incognito || tab.wv == null) return;
            Runnable fill = () -> tab.wv.evaluateJavascript(
                    SoraV13.autofillFillJs(SoraV13.loadFormProfile(this)), value -> {
                        hideAutofillPill();
                        int n = 0;
                        try { n = Integer.parseInt(String.valueOf(value).trim()); } catch (Exception ignored) {}
                        toast(n > 0 ? n + " field bhar gaye" : "Is page pe matching field nahi mile");
                    });
            if (prefs.getBoolean("form_bio", false)) SoraV13.requireBio(this, fill);
            else fill.run();
        } catch (Exception ignored) { toast("Autofill nahi ho paya"); }
    }
    private void extractPageText(int maxChars, java.util.function.Consumer<String> cb) {
        try {
            Tab tab = tabs.get(currentTab);
            if (onHome || tab.wv == null || tab.url == null || !tab.url.startsWith("http")) {
                cb.accept(null); return;
            }
            tab.wv.evaluateJavascript(
                "(function(){return (document.body?document.body.innerText:'').slice(0," + maxChars + ");})()",
                value -> {
                    String text = null;
                    try { Object o = new org.json.JSONTokener(value).nextValue();
                          if (o instanceof String) text = (String) o; } catch (Exception ignored) {}
                    cb.accept(text);
                });
        } catch (Exception e) { cb.accept(null); }
    }
    private void showVoiceModeFromPage() {
        extractPageText(3500, text ->
                SoraV13.showVoiceMode(this, text, this::showAiSheet));
    }
    private void showStudyFromPage() {
        Tab tab = tabs.isEmpty() ? null : tabs.get(currentTab);
        if (onHome || tab == null || tab.url == null || !tab.url.startsWith("http")) {
            toast("Pehle koi article/page kholo, phir Study chalega");
            return;
        }
        extractPageText(6000, text -> {
            if (text == null || text.trim().length() < 80) {
                toast("Is page se study text nahi mila");
                return;
            }
            SoraV13.showStudyDeck(this, tab.title, tab.url, text);
        });
    }
    private void showHealthSheet() {
        try {
            int live = 0;
            for (Tab t : tabs) if (t.wv != null) live++;
            final int liveCount = live;
            showSimple("Health & Storage",
                SoraV13.healthSummary(this, liveCount),
                new String[]{"Optimize Memory Now", "Storage & Cache Quota"},
                which -> {
                    if (which == 0) optimizeMemoryNow();
                    else showCacheSheet();
                });
        } catch (Exception ignored) { toast("Health nahi khula"); }
    }

    // ---------- v14 V10 Master ----------
    private String workspaceKey(){return "workspaces_"+SoraProfileManager.get(this).activeId();}
    private String currentWorkspace(){return prefs.getString("workspace_current_"+SoraProfileManager.get(this).activeId(),"Default");}
    private org.json.JSONObject workspacesJson(){
        try{return new org.json.JSONObject(prefs.getString(workspaceKey(),"{}"));}catch(Exception e){return new org.json.JSONObject();}
    }
    private org.json.JSONArray tabsMeta(){
        org.json.JSONArray a=new org.json.JSONArray();
        try{for(Tab t:tabs){if(t.incognito||t.url==null||!t.url.startsWith("http"))continue;
            org.json.JSONObject o=new org.json.JSONObject();o.put("t",t.title);o.put("u",t.url);
            o.put("p",t.pinned);if(t.groupId!=null)o.put("g",t.groupId);a.put(o);}}catch(Exception ignored){}
        return a;
    }
    private void saveWorkspace(String name){
        try{org.json.JSONObject all=workspacesJson();all.put(name,tabsMeta());
            prefs.edit().putString(workspaceKey(),all.toString()).apply();}catch(Exception ignored){}
    }
    private void checkpointSession(boolean force){
        try{
            if(prefs==null||tabs.isEmpty())return;
            long now=SystemClock.uptimeMillis();
            if(!force&&now-lastCheckpointMs<2500)return;lastCheckpointMs=now;
            org.json.JSONObject o=new org.json.JSONObject();
            o.put("tabs",tabsMeta());o.put("current",currentTab);o.put("workspace",currentWorkspace());
            o.put("ts",System.currentTimeMillis());
            final String json=o.toString();
            io.execute(()->prefs.edit().putString("session_checkpoint_"+SoraProfileManager.get(this).activeId(),json).apply());
            saveWorkspace(currentWorkspace());
        }catch(Exception ignored){}
    }
    private void restoreSessionTabs(){
        tabs.clear();currentTab=0;
        try{
            if(prefs.getBoolean("crash_fresh_start",false)){
                prefs.edit().remove("crash_fresh_start").remove("session_checkpoint_"+SoraProfileManager.get(this).activeId()).apply();
                tabs.add(new Tab(false));return;
            }
            String bad=prefs.getString("crash_bad_url","");
            org.json.JSONObject o=new org.json.JSONObject(prefs.getString("session_checkpoint_"+SoraProfileManager.get(this).activeId(),"{}"));
            org.json.JSONArray a=o.optJSONArray("tabs");
            if(a!=null)for(int i=0;i<a.length()&&tabs.size()<30;i++){
                org.json.JSONObject x=a.optJSONObject(i);if(x==null)continue;
                String url=x.optString("u");if(!url.startsWith("http")||url.equals(bad))continue;
                boolean dup=false;for(Tab t:tabs)if(url.equals(t.url))dup=true;if(dup)continue;
                Tab t=new Tab(false);t.url=url;t.title=x.optString("t",domainOf(url));
                t.pinned=x.optBoolean("p");t.groupId=x.has("g")?x.optString("g"):null;tabs.add(t);
            }
            if(!bad.isEmpty())prefs.edit().remove("crash_bad_url").apply();
            if(tabs.isEmpty())tabs.add(new Tab(false));
            else currentTab=Math.max(0,Math.min(o.optInt("current",0),tabs.size()-1));
        }catch(Exception e){if(tabs.isEmpty())tabs.add(new Tab(false));}
    }
    private void switchWorkspace(String name){
        try{
            saveWorkspace(currentWorkspace());
            org.json.JSONArray a=workspacesJson().optJSONArray(name);
            for(Tab t:new ArrayList<>(tabs))destroyTabWebView(t);
            if(splitTab!=null){destroyTabWebView(splitTab);splitTab=null;splitOn=false;}
            tabs.clear();
            if(a!=null)for(int i=0;i<a.length();i++){org.json.JSONObject x=a.optJSONObject(i);if(x==null)continue;
                String url=x.optString("u");if(!url.startsWith("http"))continue;
                Tab t=new Tab(false);t.url=url;t.title=x.optString("t",domainOf(url));t.pinned=x.optBoolean("p");
                t.groupId=x.has("g")?x.optString("g"):null;tabs.add(t);}
            if(tabs.isEmpty())tabs.add(new Tab(false));
            currentTab=0;incognitoMode=false;readerOn=false;
            prefs.edit().putString("workspace_current_"+SoraProfileManager.get(this).activeId(),name).apply();
            createTabWebView(tabs.get(0));attachActiveWebView(tabs.get(0));applyIncognitoUi();updateTabUi();buildTabGrid();
            if(tabs.get(0).url.isEmpty())showHome();else{currentUrl=tabs.get(0).url;webView.loadUrl(currentUrl);showWeb();addressInput.setText(formatDisplayUrl(currentUrl));}
            checkpointSession(true);toast("Workspace: "+name);
        }catch(Exception e){toast("Workspace switch nahi hua");}
    }
    private void showWorkspaces(){
        try{
            saveWorkspace(currentWorkspace());
            org.json.JSONObject all=workspacesJson();
            java.util.List<String> names=new ArrayList<>();
            names.add("Default");names.add("Study");names.add("Movies");names.add("Dev");
            java.util.Iterator<String> it=all.keys();while(it.hasNext()){String n=it.next();if(!names.contains(n))names.add(n);}
            java.util.List<String> labels=new ArrayList<>();
            for(String n:names){org.json.JSONArray a=all.optJSONArray(n);
                labels.add((n.equals(currentWorkspace())?"● ":"")+n+"  •  "+(a==null?0:a.length())+" tabs");}
            labels.add("+ New Workspace");
            showSimple("Workspaces","Current: "+currentWorkspace()+"\nSwitch karne pe purane tabs metadata me save ho jate hain, RAM free rehta hai.",
                labels.toArray(new String[0]),which->{
                    if(which<names.size())switchWorkspace(names.get(which));
                    else{
                        UltraSheet u=ultraSheet("New Workspace","Apne tabs ke liye alag workspace banao");
                        EditText input=new EditText(this);input.setHint("Workspace naam");
                        input.setTextColor(0xFFFFFFFF);input.setHintTextColor(0x80FFFFFF);
                        input.setBackgroundResource(R.drawable.bg_menu_tile);input.setPadding(dp(14),dp(12),dp(14),dp(12));
                        u.list.addView(input);
                        TextView save=pillBtn("Save & Switch");
                        save.setOnClickListener(v->{String n=input.getText().toString().trim();
                            if(n.isEmpty()){toast("Naam khaali hai");return;}
                            u.d.dismiss();saveWorkspace(n);switchWorkspace(n);});
                        u.list.addView(save);u.d.show();
                    }
                });
        }catch(Exception e){toast("Workspaces nahi khule");}
    }
    private void buildV14Overlays(){
        try{
            FrameLayout root=findViewById(R.id.root);
            audioMiniBar=new FrameLayout(this);audioMiniBar.setVisibility(View.GONE);audioMiniBar.setElevation(dp(20));
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_glass_pill_button);row.setPadding(dp(14),dp(10),dp(10),dp(10));
            ImageView ic=new ImageView(this);ic.setImageResource(R.drawable.ic_audio);ic.setLayoutParams(new LinearLayout.LayoutParams(dp(20),dp(20)));row.addView(ic);
            audioMiniTitle=tv("Background audio",13,0xFFFFFFFF,true);audioMiniTitle.setSingleLine(true);
            audioMiniTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(0,-2,1);tlp.leftMargin=dp(9);audioMiniTitle.setLayoutParams(tlp);row.addView(audioMiniTitle);
            audioMiniPlay=tv("Pause",12.5f,0xFFFFFFFF,true);audioMiniPlay.setPadding(dp(10),dp(7),dp(10),dp(7));
            audioMiniPlay.setBackgroundResource(R.drawable.bg_menu_tile);pressAnim(audioMiniPlay);
            audioMiniPlay.setOnClickListener(v->toggleAudioMini());row.addView(audioMiniPlay);
            TextView stop=tv("Stop",12.5f,0xFFFFC7D1,true);stop.setPadding(dp(10),dp(7),dp(10),dp(7));pressAnim(stop);
            stop.setOnClickListener(v->stopAudioMini());row.addView(stop);
            TextView close=tv("X",13,0xB3FFFFFF,true);close.setPadding(dp(9),dp(7),dp(9),dp(7));pressAnim(close);
            close.setOnClickListener(v->{audioMiniDismissed=true;audioMiniBar.setVisibility(View.GONE);});row.addView(close);
            audioMiniBar.addView(row,new FrameLayout.LayoutParams(-1,-2));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2);
            lp.gravity=Gravity.BOTTOM;lp.leftMargin=dp(16);lp.rightMargin=dp(16);lp.bottomMargin=dp(178);
            audioMiniBar.setLayoutParams(lp);root.addView(audioMiniBar);
            row.setOnClickListener(v->{if(audioSourceTab>=0&&audioSourceTab<tabs.size()){
                switchToTab(audioSourceTab);Tab t=tabs.get(audioSourceTab);
                if(!t.url.isEmpty()){currentUrl=t.url;attachActiveWebView(t);showWeb();addressInput.setText(formatDisplayUrl(t.url));}}});
            // Tab switcher workspace pill
            workspacePill=tv("Workspace: "+currentWorkspace(),12.5f,0xFFFFFFFF,true);
            workspacePill.setBackgroundResource(R.drawable.bg_glass_pill_button);
            workspacePill.setPadding(dp(14),dp(9),dp(14),dp(9));pressAnim(workspacePill);
            workspacePill.setOnClickListener(v->showWorkspaces());
            FrameLayout.LayoutParams wlp=new FrameLayout.LayoutParams(-2,-2);
            wlp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;wlp.topMargin=dp(76);
            workspacePill.setLayoutParams(wlp);workspacePill.setVisibility(View.GONE);root.addView(workspacePill);
            v14Handler.postDelayed(audioMiniTick,1500);
        }catch(Exception ignored){}
    }
    private final Runnable audioMiniTick=new Runnable(){public void run(){
        try{refreshAudioMini();if(workspacePill!=null){
            boolean show=tabOverlay!=null&&tabOverlay.getVisibility()==View.VISIBLE;
            workspacePill.setVisibility(show?View.VISIBLE:View.GONE);
            if(show){workspacePill.setText("Workspace: "+currentWorkspace());workspacePill.bringToFront();}
        }}catch(Exception ignored){}
        v14Handler.postDelayed(this,1500);
    }};
    private void refreshAudioMini(){
        if(audioMiniBar==null)return;
        boolean media=SoraMediaService.isRunning();
        boolean tts=false;try{tts=soraVoice!=null&&soraVoice.isSpeaking();}catch(Exception ignored){}
        if((!media&&!tts)||audioMiniDismissed){audioMiniBar.setVisibility(View.GONE);return;}
        Tab t=tabs.isEmpty()?null:tabs.get(Math.min(currentTab,tabs.size()-1));
        if(media&&audioSourceTab<0)audioSourceTab=currentTab;
        String title=tts?"Reading aloud":(audioSourceTab>=0&&audioSourceTab<tabs.size()?tabs.get(audioSourceTab).title:"Background audio");
        long sleep=SoraV11.sleepRemainingMs();
        audioMiniTitle.setText(title+(sleep>0?"  •  Sleep "+SoraV11.formatCountdown(sleep):""));
        audioMiniPlay.setText("Pause");
        if(audioMiniBar.getVisibility()!=View.VISIBLE){audioMiniBar.setVisibility(View.VISIBLE);audioMiniBar.setAlpha(0f);audioMiniBar.animate().alpha(1f).setDuration(180).start();}
        audioMiniBar.bringToFront();bottomZone.bringToFront();
    }
    private void toggleAudioMini(){
        try{
            if(soraVoice!=null&&soraVoice.isSpeaking()){soraVoice.stop();audioMiniPlay.setText("Play");return;}
            boolean pause="Pause".equals(audioMiniPlay.getText().toString());
            Intent i=new Intent(pause?SoraMediaService.ACTION_PAUSE:SoraMediaService.ACTION_PLAY).setPackage(getPackageName());
            sendBroadcast(i);audioMiniPlay.setText(pause?"Play":"Pause");
            if(!pause)audioMiniDismissed=false;
        }catch(Exception ignored){}
    }
    private void stopAudioMini(){
        try{if(soraVoice!=null)soraVoice.stop();}catch(Exception ignored){}
        try{Intent i=new Intent(this,SoraMediaService.class).setAction(SoraMediaService.ACTION_STOP);startService(i);}catch(Exception ignored){}
        audioSourceTab=-1;if(audioMiniBar!=null)audioMiniBar.setVisibility(View.GONE);
    }
    private void showReaderStudio(){
        try{
            UltraSheet u=ultraSheet("Reader Studio","Theme, font, spacing aur hands-free auto-scroll");
            String[] themes={"oled|Pure OLED Black","smoked|Smoked Glass","sepia|Warm Night Sepia"};
            u.list.addView(tv("THEME",10.5f,0x80FFFFFF,true));
            for(String th:themes){String[] p=th.split("\\|");TextView b=pillBtn((p[0].equals(prefs.getString("reader_theme","oled"))?"● ":"")+p[1]);
                b.setOnClickListener(v->{prefs.edit().putString("reader_theme",p[0]).apply();applyReaderStyle();u.d.dismiss();showReaderStudio();});u.list.addView(b);}
            u.list.addView(tv("FONT",10.5f,0x80FFFFFF,true));
            for(String f:new String[]{"sans","serif","mono"}){TextView b=pillBtn((f.equals(prefs.getString("reader_font_family","serif"))?"● ":"")+f);
                b.setOnClickListener(v->{prefs.edit().putString("reader_font_family",f).apply();applyReaderStyle();u.d.dismiss();showReaderStudio();});u.list.addView(b);}
            int size=prefs.getInt("reader_font",19);
            u.list.addView(tv("SIZE  "+size+"px",10.5f,0x80FFFFFF,true));
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
            TextView minus=pillBtn("A-");minus.setOnClickListener(v->{prefs.edit().putInt("reader_font",Math.max(14,size-1)).apply();applyReaderStyle();u.d.dismiss();showReaderStudio();});
            TextView plus=pillBtn("A+");plus.setOnClickListener(v->{prefs.edit().putInt("reader_font",Math.min(30,size+1)).apply();applyReaderStyle();u.d.dismiss();showReaderStudio();});
            row.addView(minus);row.addView(plus);u.list.addView(row);
            float spacing=prefs.getFloat("reader_spacing",1.75f);
            u.list.addView(tv("LINE SPACING  "+spacing,10.5f,0x80FFFFFF,true));
            for(float sp:new float[]{1.4f,1.75f,2.1f}){TextView b=pillBtn(String.valueOf(sp));
                b.setOnClickListener(v->{prefs.edit().putFloat("reader_spacing",sp).apply();applyReaderStyle();u.d.dismiss();showReaderStudio();});u.list.addView(b);}
            u.list.addView(tv("AUTO-SCROLL",10.5f,0x80FFFFFF,true));
            for(float sp:new float[]{0.5f,1f,1.5f,2f}){TextView b=pillBtn(sp+"x  Play/Pause");
                b.setOnClickListener(v->{u.d.dismiss();toggleReaderAutoScroll(sp);});u.list.addView(b);}
            if(!readerOn){TextView b=pillBtn("Reader Mode On karo");b.setOnClickListener(v->{u.d.dismiss();toggleReader();});u.list.addView(b);}
            u.d.show();
        }catch(Exception e){toast("Reader Studio nahi khula");}
    }
    private void applyReaderStyle(){
        try{if(readerOn&&webView!=null)webView.evaluateJavascript(SoraV14.readerStyleJs(this),null);}catch(Exception ignored){}
    }
    private void toggleReaderAutoScroll(float speed){
        if(onHome||webView==null){toast("Pehle Reader Mode me article kholo");return;}
        boolean wasReader=readerOn;
        if(!readerOn)toggleReader();
        webView.postDelayed(()->webView.evaluateJavascript(SoraV14.readerAutoScrollJs(speed),
            v->toast(v!=null&&v.contains("on")?"Auto-scroll chal raha hai — screen chhute hi rukega":"Auto-scroll band")),wasReader?80:600);
    }
    private void showDiagnostics(){
        try{
            int live=0;for(Tab t:tabs)if(t.wv!=null)live++;
            String webVer="unknown";
            try{android.content.pm.PackageInfo pi=android.webkit.WebView.getCurrentWebViewPackage();
                if(pi!=null)webVer=pi.versionName;}catch(Exception ignored){}
            SoraApiVault vault=new SoraApiVault(this);
            String body="WebView Engine: "+webVer
                +"\nCold Start: "+SoraV13.coldStartMs+" ms"
                +"\nActive RAM: "+SoraV13.ramUsedMb()+" MB"
                +"\nLive WebViews: "+live+" / Tabs: "+tabs.size()
                +"\nAd-Blocker Rules: "+SoraAdBlocker.get(this).listSize()
                +"\nAPI Hub Ready: AI "+vault.readyCount(SoraApiVault.CAT_AI)+" • Search "+vault.readyCount(SoraApiVault.CAT_SEARCH)
                +"\nCache quota: "+SoraV11.cacheQuotaMb(this)+" MB (live size Storage sheet me)"
                +"\nNotifications: "+(Build.VERSION.SDK_INT<33||checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED?"Allowed":"Not allowed")
                +"\nCamera: "+(checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED?"Allowed":"Not allowed")
                +"\nMicrophone: "+(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED?"Allowed":"Not allowed")
                +"\nWorkspace: "+currentWorkspace();
            showSimple("Diagnostics — Health Check",body,
                new String[]{"Clean Cache & Optimize","Privacy Report","Health & Storage"},
                which->{if(which==0){optimizeMemoryNow();try{if(webView!=null)webView.clearCache(true);}catch(Exception ignored){}
                    io.execute(()->deleteRecursive(getCacheDir()));toast("Cache clean + memory optimize ho gaya");}
                    else if(which==1)SoraV14.showPrivacyReport(this);else showHealthSheet();});
        }catch(Exception e){toast("Diagnostics nahi khula");}
    }
    private void showDownloadAcceleratorSheet(){
        boolean wifi=SoraDownloadEngine.get(this).isWifiOnly();
        boolean accel=prefs.getBoolean("dl_accelerator",true);
        showSimple("Download Accelerator",
            "Badi direct file (4 MB+) 4 hisso me parallel download hogi jab server range support kare. Na kare to normal single download.\n\nAccelerator: "+(accel?"On":"Off")+"\nWi-Fi Only Queue: "+(wifi?"On":"Off"),
            new String[]{"Accelerator "+(accel?"Band karo":"On karo"),"Wi-Fi Only Queue "+(wifi?"Band karo":"On karo"),"Downloads kholo"},
            which->{if(which==0){prefs.edit().putBoolean("dl_accelerator",!accel).apply();toast("Download Accelerator "+(!accel?"On":"Band"));}
                else if(which==1){SoraDownloadEngine.get(this).setWifiOnly(!wifi);toast("Wi-Fi Only Queue "+(!wifi?"On — mobile data pe download rukega":"Band"));}
                else showDownloads();});
    }

    private void optimizeMemoryNow() {
        int count = 0;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (i != currentTab && t.wv != null && !t.pinned) { hibernateTab(t); count++; }
        }
        try { System.gc(); } catch (Exception ignored) {}
        toast("Memory optimize ho gaya • " + count + " tabs hibernate • RAM "
                + SoraV13.ramUsedMb() + " MB");
    }
}
