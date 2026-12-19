package com.sora.browser;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;

/**
 * Sora Instant Sheet: translucent quick-browse card that slides up over the
 * calling app (88% height, rounded top, dim scrim). Handles ACTION_VIEW data
 * URLs and a "url" extra. If the "instant_sheet" pref (default true) is off,
 * the URL is forwarded straight to MainActivity instead.
 *
 * Parent must declare this activity translucent in the manifest, e.g.
 * android:theme="@android:style/Theme.Translucent.NoTitleBar",
 * android:excludeFromRecents="true", with a VIEW/BROWSABLE http+https filter.
 */
public class SoraQuickBrowseActivity extends Activity {
    private static final int SCRIM_COLOR = 0x8005070D;
    private static final int CARD_COLOR = 0xF70B0E16;
    private static final float CARD_HEIGHT_FRACTION = 0.88f;
    private static final float CARD_TOP_RADIUS_DP = 28f;

    private FrameLayout root;
    private ColorDrawable scrim;
    private LinearLayout card;
    private SoraWebView webView;
    private TextView domainView;
    private ImageView lockView;
    private View progressFill;
    private FrameLayout progressTrack;

    private String initialUrl;
    private volatile String pageHost;
    private boolean dismissing;
    private boolean entered;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            initialUrl = extractUrl(getIntent());
            if (initialUrl == null) { finish(); return; }

            boolean instantSheet = true;
            try {
                instantSheet = getSharedPreferences("sora", MODE_PRIVATE)
                        .getBoolean("instant_sheet", true);
            } catch (Exception ignored) {}
            if (!instantSheet) {
                openInMain(initialUrl);
                finish();
                return;
            }

            Window window = getWindow();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
            window.setDimAmount(0f); // scrim is drawn by root, not the window

            buildUi();
            setContentView(root);
            setupWebView();
            updateDomain(initialUrl);
            webView.loadUrl(initialUrl);
        } catch (Exception e) {
            // Never trap the user in a broken sheet: hand off to full browser.
            try {
                if (initialUrl != null) openInMain(initialUrl);
            } catch (Exception ignored) {}
            finish();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        try {
            setIntent(intent);
            String url = extractUrl(intent);
            if (url != null && webView != null) {
                initialUrl = url;
                updateDomain(url);
                webView.loadUrl(url);
            }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        root = new FrameLayout(this);
        scrim = new ColorDrawable(SCRIM_COLOR);
        scrim.setAlpha(0);
        root.setBackground(scrim);
        root.setOnClickListener(v -> dismissSheet());

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true); // taps on the card must not fall to the scrim
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(CARD_COLOR);
        float r = dp(CARD_TOP_RADIUS_DP);
        cardBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        cardBg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        card.setBackground(cardBg);
        // Clip header + web content to the rounded top corners.
        card.setClipToOutline(true);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight() + (int) r, r);
            }
        });
        card.setElevation(dp(24));

        int screenH = getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (screenH * CARD_HEIGHT_FRACTION));
        cardLp.gravity = Gravity.BOTTOM;
        root.addView(card, cardLp);

        card.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Thin progress: track + gradient fill scaled by load progress.
        progressTrack = new FrameLayout(this);
        progressTrack.setBackgroundColor(0x1AFFFFFF);
        progressFill = new View(this);
        GradientDrawable fillBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFE11D63, 0xFF7C4DFF, 0xFF22D3EE});
        progressFill.setBackground(fillBg);
        progressFill.setPivotX(0f);
        progressFill.setScaleX(0f);
        progressTrack.addView(progressFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(progressTrack, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, dp(2))));

        webView = new SoraWebView(this);
        webView.setBackgroundColor(0xFF0B0E16);
        card.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Slide-up entrance once the card has been measured.
        card.setVisibility(View.INVISIBLE);
        root.post(() -> {
            try {
                card.setTranslationY(card.getHeight());
                card.setVisibility(View.VISIBLE);
                entered = true;
                card.animate().translationY(0f).setDuration(340)
                        .setInterpolator(new DecelerateInterpolator(1.6f)).start();
                animateScrimAlpha(0x80, 300);
            } catch (Exception ignored) {
                card.setVisibility(View.VISIBLE);
                card.setTranslationY(0f);
                scrim.setAlpha(0x80);
            }
        });
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(14), dp(8), dp(10), dp(8));

        // Drag pill.
        View pill = new View(this);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(0x59FFFFFF);
        pillBg.setCornerRadius(dp(3));
        pill.setBackground(pillBg);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(dp(42), dp(5));
        pillLp.gravity = Gravity.CENTER_HORIZONTAL;
        pillLp.bottomMargin = dp(10);
        header.addView(pill, pillLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        lockView = new ImageView(this);
        lockView.setImageResource(R.drawable.ic_lock);
        lockView.setColorFilter(0xFFB9C4D6);
        LinearLayout.LayoutParams lockLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        lockLp.rightMargin = dp(7);
        row.addView(lockView, lockLp);

        domainView = new TextView(this);
        domainView.setTextColor(0xFFF2F5FA);
        domainView.setTextSize(14.5f);
        domainView.setSingleLine(true);
        domainView.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(domainView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(headerButton(R.drawable.ic_copy, "Copy link", v -> {
            haptic(v);
            copyLink();
        }));
        row.addView(headerButton(R.drawable.ic_external, "Open in Sora", v -> {
            haptic(v);
            openInMain(currentUrl());
            dismissing = true;
            finish();
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        }));
        row.addView(headerButton(R.drawable.ic_close, "Close", v -> {
            haptic(v);
            dismissSheet();
        }));
        header.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        attachDragToDismiss(header);
        return header;
    }

    private ImageButton headerButton(int iconRes, String description, View.OnClickListener click) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(iconRes);
        button.setContentDescription(description);
        button.setColorFilter(0xFFF2F5FA);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x14FFFFFF);
        bg.setStroke(Math.max(1, dp(1)), 0x24FFFFFF);
        button.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        lp.leftMargin = dp(8);
        button.setLayoutParams(lp);
        button.setOnClickListener(click);
        // Press-scale feedback; returning false keeps the click working.
        button.setOnTouchListener((v, event) -> {
            try {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start();
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                        || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                }
            } catch (Exception ignored) {}
            return false;
        });
        return button;
    }

    /** Swipe-down on the header drags the whole sheet; release past the
     *  threshold (or with a fast flick) dismisses, otherwise it springs back. */
    private void attachDragToDismiss(View header) {
        header.setOnTouchListener(new View.OnTouchListener() {
            private float downY;
            private float lastY;
            private long lastTime;
            private float velocity; // px per ms, downward positive
            private boolean dragging;

            @Override public boolean onTouch(View v, MotionEvent event) {
                try {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downY = lastY = event.getRawY();
                            lastTime = event.getEventTime();
                            velocity = 0f;
                            dragging = false;
                            card.animate().cancel();
                            return true;
                        case MotionEvent.ACTION_MOVE: {
                            float dy = event.getRawY() - downY;
                            long dt = Math.max(1, event.getEventTime() - lastTime);
                            velocity = (event.getRawY() - lastY) / dt;
                            lastY = event.getRawY();
                            lastTime = event.getEventTime();
                            if (dy > dp(6)) dragging = true;
                            if (dragging) {
                                float shift = Math.max(0f, dy);
                                card.setTranslationY(shift);
                                float frac = Math.min(1f, shift / Math.max(1, card.getHeight()));
                                scrim.setAlpha((int) (0x80 * (1f - frac * 0.85f)));
                            }
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL: {
                            float dy = event.getRawY() - downY;
                            if (dragging && (dy > dp(110) || (dy > dp(36) && velocity > 0.8f))) {
                                dismissSheet();
                            } else {
                                card.animate().translationY(0f).setDuration(240)
                                        .setInterpolator(new DecelerateInterpolator()).start();
                                animateScrimAlpha(0x80, 240);
                            }
                            dragging = false;
                            return true;
                        }
                        default:
                            return false;
                    }
                } catch (Exception ignored) {
                    return false;
                }
            }
        });
    }

    // -------------------------------------------------------------- WebView

    private void setupWebView() {
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setSupportZoom(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        try {
            CookieManager cookies = CookieManager.getInstance();
            cookies.setAcceptCookie(true);
            cookies.setAcceptThirdPartyCookies(webView, true);
        } catch (Exception ignored) {}

        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try {
                    Uri uri = request.getUrl();
                    String scheme = uri.getScheme();
                    if ("http".equals(scheme) || "https".equals(scheme)
                            || "about".equals(scheme) || "data".equals(scheme)) {
                        return false; // stay in the sheet
                    }
                    // tel:, mailto:, intent:, market: etc. go to their own app.
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Exception ignored) {}
                    return true;
                } catch (Exception ignored) {
                    return false;
                }
            }

            @Override public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                try {
                    String host = request.getUrl() != null ? request.getUrl().getHost() : null;
                    if (host != null && SoraAdBlocker.get(SoraQuickBrowseActivity.this)
                            .shouldBlock(host, pageHost)) {
                        try { SoraAdBlocker.get(SoraQuickBrowseActivity.this).recordBlocked(); }
                        catch (Exception ignored) {}
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream(new byte[0]));
                    }
                } catch (Exception ignored) {}
                return null;
            }

            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageHost = hostOf(url);
                updateDomain(url);
                setProgress(0.08f, true);
            }

            @Override public void onPageFinished(WebView view, String url) {
                pageHost = hostOf(url);
                updateDomain(url);
                setProgress(1f, false);
            }

            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                pageHost = hostOf(url);
                updateDomain(url);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int newProgress) {
                setProgress(newProgress / 100f, newProgress < 100);
            }
        });
    }

    private void setProgress(float fraction, boolean visible) {
        try {
            progressTrack.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            progressFill.animate().cancel();
            progressFill.animate().scaleX(Math.max(0f, Math.min(1f, fraction)))
                    .setDuration(visible ? 160 : 220).start();
        } catch (Exception ignored) {}
    }

    // --------------------------------------------------------------- Actions

    private void copyLink() {
        try {
            ClipboardManager clipboard =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Sora link", currentUrl()));
                Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {}
    }

    /** Explicit component so an ACTION_VIEW default-handler loop back into
     *  this sheet can never happen. */
    private void openInMain(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            Intent intent = new Intent(this, MainActivity.class);
            intent.setAction(Intent.ACTION_VIEW);
            intent.setData(Uri.parse(url));
            intent.putExtra("url", url);
            startActivity(intent);
        } catch (Exception ignored) {}
    }

    private void dismissSheet() {
        if (dismissing || isFinishing()) return;
        dismissing = true;
        try {
            if (!entered || card == null) {
                finish();
                overridePendingTransition(0, 0);
                return;
            }
            animateScrimAlpha(0, 260);
            card.animate().translationY(card.getHeight()).setDuration(280)
                    .setInterpolator(new DecelerateInterpolator(1.4f))
                    .withEndAction(() -> {
                        finish();
                        overridePendingTransition(0, 0);
                    }).start();
        } catch (Exception ignored) {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    private void animateScrimAlpha(int targetAlpha, long durationMs) {
        try {
            android.animation.ValueAnimator animator =
                    android.animation.ValueAnimator.ofInt(scrim.getAlpha(), targetAlpha);
            animator.setDuration(durationMs);
            animator.addUpdateListener(a -> {
                try { scrim.setAlpha((Integer) a.getAnimatedValue()); }
                catch (Exception ignored) {}
            });
            animator.start();
        } catch (Exception ignored) {
            try { scrim.setAlpha(targetAlpha); } catch (Exception ignored2) {}
        }
    }

    @Override public void onBackPressed() {
        try {
            if (webView != null && webView.canGoBack()) {
                webView.goBack();
                return;
            }
        } catch (Exception ignored) {}
        dismissSheet();
    }

    @Override protected void onPause() {
        try { if (webView != null) webView.onPause(); } catch (Exception ignored) {}
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        try { if (webView != null) webView.onResume(); } catch (Exception ignored) {}
    }

    @Override protected void onDestroy() {
        try {
            if (webView != null) {
                if (webView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) webView.getParent()).removeView(webView);
                }
                webView.stopLoading();
                webView.setWebViewClient(null);
                webView.setWebChromeClient(null);
                webView.destroy();
                webView = null;
            }
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    // ---------------------------------------------------------------- Utils

    private String extractUrl(Intent intent) {
        try {
            if (intent == null) return null;
            String url = null;
            if (intent.getData() != null) url = intent.getDataString();
            if ((url == null || url.trim().isEmpty())) url = intent.getStringExtra("url");
            if (url == null || url.trim().isEmpty()) return null;
            url = url.trim();
            if (!url.contains("://")) url = "https://" + url;
            return url;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String currentUrl() {
        try {
            if (webView != null && webView.getUrl() != null
                    && !webView.getUrl().startsWith("about:")) {
                return webView.getUrl();
            }
        } catch (Exception ignored) {}
        return initialUrl;
    }

    private void updateDomain(String url) {
        try {
            String host = hostOf(url);
            if (domainView != null) {
                domainView.setText(host != null ? host : (url != null ? url : ""));
            }
            if (lockView != null) {
                boolean secure = url != null && url.startsWith("https://");
                lockView.setAlpha(secure ? 1f : 0.35f);
            }
        } catch (Exception ignored) {}
    }

    private static String hostOf(String url) {
        try {
            if (url == null) return null;
            String host = Uri.parse(url).getHost();
            if (host != null && host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void haptic(View view) {
        try {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Exception ignored) {}
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
