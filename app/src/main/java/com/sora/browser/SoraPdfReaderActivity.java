package com.sora.browser;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.print.pdf.PrintedPdfDocument;
import android.util.Base64;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sora PDF Reader: native PdfRenderer, pinch zoom, page slider, OLED invert,
 *  share/print/external open, Ask Sora AI (page image -> SoraAiRouter.askVision).
 *  Intent extras: "uri" (String content:// or file:// uri / plain path),
 *  "title" (String, optional). Plain Java, no AndroidX, programmatic dark glass UI. */
public class SoraPdfReaderActivity extends Activity {

    private static final int MAX_RENDER_W = 2048;
    private static final int MAX_RENDER_H = 3072;
    private static final int AI_MAX_W = 1024;

    private String uriStr;
    private String docTitle = "PDF";
    private Uri docUri;

    private ParcelFileDescriptor pfd;
    private PdfRenderer renderer;
    private final Object rendererLock = new Object();
    private int pageCount = 0;
    private int currentPage = 0;
    private boolean invertOn = false;
    private boolean destroyed = false;
    private boolean aiBusy = false; private boolean studyPending;

    private final ExecutorService renderExec = Executors.newSingleThreadExecutor();
    private LruCache<Integer, Bitmap> cache;
    private volatile Bitmap displayedBitmap;

    private ZoomImageView pageView;
    private TextView pagePill;
    private TextView titleView;
    private TextView invertChip;
    private SeekBar pageSlider;
    private ProgressBar loading;
    private TextView statusView;
    private FrameLayout aiOverlay;
    private TextView aiAnswer;
    private TextView aiProvider;
    private EditText aiQuestion;
    private LinearLayout aiChipsRow;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String m) { try { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {} }
    private void haptic(View v) {
        try { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
    }

    private GradientDrawable glass(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private TextView tv(String text, float sizeSp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView chip(String label, View.OnClickListener click) {
        TextView c = tv(label, 13, true, 0xFFE8ECF5);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(14), dp(8), dp(14), dp(8));
        c.setBackground(glass(0xCC161C2C, 0x33FFFFFF, 18));
        c.setClickable(true);
        c.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(4), 0, dp(4), 0);
        c.setLayoutParams(lp);
        c.setOnClickListener(v -> { haptic(v); if (click != null) click.onClick(v); });
        return c;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try { getWindow().setDecorFitsSystemWindows(false); } catch (Exception ignored) {}
        if (getIntent() != null) {
            uriStr = getIntent().getStringExtra("uri");
            String t = getIntent().getStringExtra("title");
            if (t != null && !t.trim().isEmpty()) docTitle = t.trim();
        }
        if (saved != null) {
            currentPage = Math.max(0, saved.getInt("page", 0));
            invertOn = saved.getBoolean("invert", false);
        }
        if (uriStr == null || uriStr.trim().isEmpty()) {
            toast("PDF uri nahi mila");
            finish();
            return;
        }
        uriStr = uriStr.trim();
        try {
            docUri = uriStr.contains("://") ? Uri.parse(uriStr) : Uri.fromFile(new File(uriStr));
        } catch (Exception e) {
            toast("PDF uri galat hai");
            finish();
            return;
        }
        if ("PDF".equals(docTitle)) {
            try {
                String seg = docUri.getLastPathSegment();
                if (seg != null && !seg.isEmpty()) docTitle = Uri.decode(seg);
            } catch (Exception ignored) {}
        }

        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        cache = new LruCache<Integer, Bitmap>(Math.max(8 * 1024, maxKb / 8)) {
            @Override protected int sizeOf(Integer key, Bitmap b) {
                return Math.max(1, b.getByteCount() / 1024);
            }
            @Override protected void entryRemoved(boolean evicted, Integer key,
                                                  Bitmap oldValue, Bitmap newValue) {
                // Displayed bitmap kabhi recycle nahi (draw crash hoga); baaki free karo.
                if (oldValue != null && oldValue != displayedBitmap && !oldValue.isRecycled()) {
                    try { oldValue.recycle(); } catch (Exception ignored) {}
                }
            }
        };

        buildUi();
        applyInvert();
        openDocument();
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000); // OLED black

        pageView = new ZoomImageView();
        pageView.setBackgroundColor(0xFF000000);
        pageView.setOnSwipePage(dir -> showPage(currentPage + dir, true));
        root.addView(pageView, new FrameLayout.LayoutParams(-1, -1));

        loading = new ProgressBar(this);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(dp(44), dp(44));
        llp.gravity = Gravity.CENTER;
        root.addView(loading, llp);

        statusView = tv("", 14, false, 0xFFB9C2D6);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(24), dp(12), dp(24), dp(12));
        statusView.setVisibility(View.GONE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2);
        slp.gravity = Gravity.CENTER;
        root.addView(statusView, slp);

        // Top glass bar: back + title, actions row below.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(10), dp(38), dp(10), dp(8));
        top.setBackground(glass(0xB30A0E18, 0x1FFFFFFF, 0));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(chip("Back", v -> finish()));
        titleView = tv(docTitle, 16, true, 0xFFF2F5FB);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPadding(dp(8), 0, dp(8), 0);
        titleRow.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(titleRow);

        HorizontalScrollView actionsScroll = new HorizontalScrollView(this);
        actionsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);
        invertChip = chip("Invert: Off", v -> {
            invertOn = !invertOn;
            applyInvert();
        });
        actions.addView(invertChip);
        actions.addView(chip("Share", v -> sharePdf()));
        actions.addView(chip("Print", v -> printPdf()));
        actions.addView(chip("Open in other app", v -> openExternal()));
        actionsScroll.addView(actions);
        top.addView(actionsScroll);

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2);
        tlp.gravity = Gravity.TOP;
        root.addView(top, tlp);

        // Bottom glass bar: page pill + prev/next, slider.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(14), dp(10), dp(14), dp(26));
        bottom.setBackground(glass(0xB30A0E18, 0x1FFFFFFF, 0));

        LinearLayout pillRow = new LinearLayout(this);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        pillRow.addView(chip("Prev", v -> showPage(currentPage - 1, true)));
        pagePill = tv("- / -", 14, true, 0xFFF2F5FB);
        pagePill.setGravity(Gravity.CENTER);
        pagePill.setPadding(dp(18), dp(7), dp(18), dp(7));
        pagePill.setBackground(glass(0xCC1B2338, 0x40FFFFFF, 16));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, -2, 1);
        plp.setMargins(dp(8), 0, dp(8), 0);
        pillRow.addView(pagePill, plp);
        pillRow.addView(chip("Next", v -> showPage(currentPage + 1, true)));
        bottom.addView(pillRow);

        pageSlider = new SeekBar(this);
        pageSlider.setMax(0);
        pageSlider.setPadding(dp(6), dp(12), dp(6), 0);
        pageSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && pageCount > 0) {
                    pagePill.setText(String.format(Locale.US, "%d / %d", progress + 1, pageCount));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { haptic(sb); }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                showPage(sb.getProgress(), true);
            }
        });
        bottom.addView(pageSlider);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);

        // Ask Sora AI floating pill.
        TextView fab = tv("Ask Sora AI", 14, true, 0xFFFFFFFF);
        fab.setGravity(Gravity.CENTER);
        fab.setPadding(dp(18), dp(12), dp(18), dp(12));
        GradientDrawable fabBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF3B5BFF, 0xFF8A3FFC});
        fabBg.setCornerRadius(dp(24));
        fabBg.setStroke(Math.max(1, dp(1)), 0x55FFFFFF);
        fab.setBackground(fabBg);
        fab.setElevation(dp(8));
        fab.setClickable(true);
        fab.setOnClickListener(v -> { haptic(v); showAiSheet(); });
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2);
        flp.gravity = Gravity.BOTTOM | Gravity.END;
        flp.setMargins(0, 0, dp(16), dp(132));
        root.addView(fab, flp);

        buildAiSheet(root);
        setContentView(root);
    }

    private void buildAiSheet(FrameLayout root) {
        aiOverlay = new FrameLayout(this);
        aiOverlay.setBackgroundColor(0x99000000);
        aiOverlay.setVisibility(View.GONE);
        aiOverlay.setClickable(true);
        aiOverlay.setOnClickListener(v -> hideAiSheet());

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(16), dp(18), dp(28));
        sheet.setBackground(glass(0xF2111626, 0x33FFFFFF, 24));
        sheet.setClickable(true);
        sheet.setOnClickListener(v -> { /* sheet ke andar tap se band nahi */ });

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView headTitle = tv("Ask Sora AI", 17, true, 0xFFF2F5FB);
        head.addView(headTitle, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(chip("Close", v -> hideAiSheet()));
        sheet.addView(head);

        TextView sub = tv("Current page ki image AI ko jayegi. Jawab sirf isi page par based hoga.",
                12, false, 0xFF93A0B8);
        sub.setPadding(0, dp(4), 0, dp(10));
        sheet.addView(sub);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        aiChipsRow = new LinearLayout(this);
        aiChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        aiChipsRow.addView(chip("Summarize Page", v -> askAi(
                "Summarize this PDF page in short, clear bullet points. Cover every important point on the page.")));
        aiChipsRow.addView(chip("Explain in Hinglish", v -> askAi(
                "Is PDF page ko Hinglish me (Roman Hindi + English mix) simple words me samjhao, jaise dost ko samjhate hain.")));
        aiChipsRow.addView(chip("Study Flashcards", v -> {
            studyPending = true;
            askAi("Is PDF page se study material banao. SIRF valid JSON do, koi extra text nahi. "
                + "Format: {\"flashcards\":[{\"q\":\"...\",\"a\":\"...\"}],"
                + "\"quiz\":[{\"q\":\"...\",\"options\":[\"...\",\"...\",\"...\",\"...\"],\"correct\":0}]}. "
                + "6-8 flashcards aur 5 MCQ, simple Hinglish/English mix me.");
        }));
        aiChipsRow.addView(chip("Extract Key Points", v -> askAi(
                "Extract the key points, important names, numbers, dates and definitions from this PDF page as a clean list.")));
        chipScroll.addView(aiChipsRow);
        sheet.addView(chipScroll);

        LinearLayout askRow = new LinearLayout(this);
        askRow.setOrientation(LinearLayout.HORIZONTAL);
        askRow.setGravity(Gravity.CENTER_VERTICAL);
        askRow.setPadding(0, dp(12), 0, 0);
        aiQuestion = new EditText(this);
        aiQuestion.setHint("Apna sawal likho is page ke baare me...");
        aiQuestion.setHintTextColor(0xFF6E7A92);
        aiQuestion.setTextColor(0xFFF2F5FB);
        aiQuestion.setTextSize(14);
        aiQuestion.setSingleLine(false);
        aiQuestion.setMaxLines(3);
        aiQuestion.setPadding(dp(14), dp(10), dp(14), dp(10));
        aiQuestion.setBackground(glass(0xCC0B101E, 0x33FFFFFF, 16));
        askRow.addView(aiQuestion, new LinearLayout.LayoutParams(0, -2, 1));
        askRow.addView(chip("Ask", v -> {
            String q = aiQuestion.getText() != null ? aiQuestion.getText().toString().trim() : "";
            if (q.isEmpty()) { toast("Pehle sawal likho"); return; }
            askAi(q);
        }));
        sheet.addView(askRow);

        aiProvider = tv("", 12, true, 0xFF8FB2FF);
        aiProvider.setPadding(0, dp(12), 0, dp(4));
        sheet.addView(aiProvider);

        ScrollView answerScroll = new ScrollView(this);
        aiAnswer = tv("Upar se ek option chuno ya apna sawal pucho.", 14, false, 0xFFE8ECF5);
        aiAnswer.setLineSpacing(0, 1.25f);
        aiAnswer.setTextIsSelectable(true);
        answerScroll.addView(aiAnswer);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(220));
        sheet.addView(answerScroll, alp);

        FrameLayout.LayoutParams shlp = new FrameLayout.LayoutParams(-1, -2);
        shlp.gravity = Gravity.BOTTOM;
        shlp.setMargins(dp(10), 0, dp(10), dp(10));
        aiOverlay.addView(sheet, shlp);
        root.addView(aiOverlay, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showAiSheet() {
        if (pageCount <= 0) { toast("PDF abhi khula nahi hai"); return; }
        aiOverlay.setVisibility(View.VISIBLE);
        aiOverlay.setAlpha(0f);
        aiOverlay.animate().alpha(1f).setDuration(180).start();
    }

    private void hideAiSheet() {
        aiOverlay.animate().alpha(0f).setDuration(140)
                .withEndAction(() -> aiOverlay.setVisibility(View.GONE)).start();
    }

    @Override public void onBackPressed() {
        if (aiOverlay != null && aiOverlay.getVisibility() == View.VISIBLE) {
            hideAiSheet();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------ Document

    private void openDocument() {
        loading.setVisibility(View.VISIBLE);
        renderExec.execute(() -> {
            String error = null;
            try {
                ParcelFileDescriptor fd;
                if ("content".equals(docUri.getScheme())) {
                    fd = getContentResolver().openFileDescriptor(docUri, "r");
                } else {
                    String path = docUri.getPath();
                    if (path == null) throw new IllegalStateException("File path nahi mila");
                    fd = ParcelFileDescriptor.open(new File(path),
                            ParcelFileDescriptor.MODE_READ_ONLY);
                }
                if (fd == null) throw new IllegalStateException("File khul nahi payi");
                synchronized (rendererLock) {
                    if (destroyed) { try { fd.close(); } catch (Exception ignored) {} return; }
                    pfd = fd;
                    renderer = new PdfRenderer(fd);
                    pageCount = renderer.getPageCount();
                }
                if (pageCount <= 0) error = "Is PDF me koi page nahi hai.";
            } catch (Exception e) {
                error = "PDF khul nahi paya: " + friendly(e)
                        + "\n\nPassword-protected ya kharab file ho sakti hai. "
                        + "\"Open in other app\" try karo.";
            }
            final String err = error;
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                loading.setVisibility(View.GONE);
                if (err != null) {
                    statusView.setText(err);
                    statusView.setVisibility(View.VISIBLE);
                    pagePill.setText("- / -");
                    return;
                }
                pageSlider.setMax(Math.max(0, pageCount - 1));
                showPage(Math.min(currentPage, pageCount - 1), false);
            });
        });
    }

    private String friendly(Exception e) {
        String m = e != null ? e.getMessage() : null;
        return (m == null || m.isEmpty()) ? "unknown error" : m;
    }

    private void showPage(int index, boolean haptics) {
        if (pageCount <= 0) return;
        int target = Math.max(0, Math.min(index, pageCount - 1));
        if (haptics && target != currentPage) haptic(pageView);
        currentPage = target;
        pagePill.setText(String.format(Locale.US, "%d / %d", target + 1, pageCount));
        if (pageSlider.getProgress() != target) pageSlider.setProgress(target);

        Bitmap hit = cache.get(target);
        if (hit != null && !hit.isRecycled()) {
            displayedBitmap = hit;
            pageView.setPageBitmap(hit);
            loading.setVisibility(View.GONE);
            prefetch(target);
            return;
        }
        loading.setVisibility(View.VISIBLE);
        renderExec.execute(() -> {
            Bitmap bmp = renderPage(target, renderWidth());
            if (bmp != null) cache.put(target, bmp);
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (target != currentPage) return; // user aage badh gaya
                loading.setVisibility(View.GONE);
                if (bmp != null && !bmp.isRecycled()) {
                    displayedBitmap = bmp;
                    pageView.setPageBitmap(bmp);
                    prefetch(target);
                } else {
                    statusView.setText("Page " + (target + 1) + " render nahi hua. Dobara try karo.");
                    statusView.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void prefetch(int around) {
        for (int d : new int[]{1, -1}) {
            final int idx = around + d;
            if (idx < 0 || idx >= pageCount || cache.get(idx) != null) continue;
            renderExec.execute(() -> {
                if (destroyed || Math.abs(idx - currentPage) > 2) return; // purana kaam skip
                if (cache.get(idx) != null) return;
                Bitmap bmp = renderPage(idx, renderWidth());
                if (bmp != null && !destroyed) cache.put(idx, bmp);
                else if (bmp != null) { try { bmp.recycle(); } catch (Exception ignored) {} }
            });
        }
    }

    private int renderWidth() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        return Math.max(720, Math.min(MAX_RENDER_W, Math.round(screenW * 1.5f)));
    }

    /** Renderer access hamesha lock me - PdfRenderer thread-safe nahi hai. */
    private Bitmap renderPage(int index, int targetW) {
        synchronized (rendererLock) {
            if (destroyed || renderer == null || index < 0 || index >= pageCount) return null;
            PdfRenderer.Page page = null;
            try {
                page = renderer.openPage(index);
                int pw = Math.max(1, page.getWidth());
                int ph = Math.max(1, page.getHeight());
                int w = Math.max(1, Math.min(targetW, MAX_RENDER_W));
                int h = Math.max(1, Math.round(w * (ph / (float) pw)));
                if (h > MAX_RENDER_H) {
                    h = MAX_RENDER_H;
                    w = Math.max(1, Math.round(h * (pw / (float) ph)));
                }
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE); // PDF background transparent hota hai
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bmp;
            } catch (Exception | OutOfMemoryError e) {
                return null;
            } finally {
                if (page != null) { try { page.close(); } catch (Exception ignored) {} }
            }
        }
    }

    // --------------------------------------------------------------- Invert

    private void applyInvert() {
        if (pageView == null) return;
        if (invertOn) {
            ColorMatrix inv = new ColorMatrix(new float[]{
                    -1, 0, 0, 0, 255,
                    0, -1, 0, 0, 255,
                    0, 0, -1, 0, 255,
                    0, 0, 0, 1, 0});
            pageView.setColorFilter(new ColorMatrixColorFilter(inv));
        } else {
            pageView.setColorFilter(null);
        }
        if (invertChip != null) {
            invertChip.setText(invertOn ? "Invert: On" : "Invert: Off");
            invertChip.setTextColor(invertOn ? 0xFF8FB2FF : 0xFFE8ECF5);
        }
    }

    // ----------------------------------------------------- Share / external

    /** file:// ko SoraFileProvider content uri me badlo taaki FileUriExposed na ho. */
    private Uri shareableUri() {
        try {
            if ("file".equals(docUri.getScheme()) && docUri.getPath() != null) {
                return SoraFileProvider.uriFor(new File(docUri.getPath()));
            }
        } catch (Exception ignored) {}
        return docUri;
    }

    private void sharePdf() {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, shareableUri());
            send.putExtra(Intent.EXTRA_SUBJECT, docTitle);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "PDF share karo"));
        } catch (Exception e) {
            toast("Share nahi ho paya: " + friendly(e));
        }
    }

    private void openExternal() {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(shareableUri(), "application/pdf");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, "PDF kis app me kholein?"));
        } catch (Exception e) {
            toast("Koi dusra PDF app nahi mila");
        }
    }

    // ---------------------------------------------------------------- Print

    private void printPdf() {
        if (pageCount <= 0 || renderer == null) { toast("PDF abhi khula nahi hai"); return; }
        try {
            PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
            if (pm == null) { toast("Print service nahi mili"); return; }
            pm.print(docTitle, new PdfPrintAdapter(), null);
        } catch (Exception e) {
            toast("Print shuru nahi hua: " + friendly(e));
        }
    }

    private class PdfPrintAdapter extends PrintDocumentAdapter {
        private PrintAttributes attrs;

        @Override public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs,
                                       CancellationSignal signal,
                                       LayoutResultCallback callback, Bundle extras) {
            attrs = newAttrs;
            if (signal != null && signal.isCanceled()) {
                callback.onLayoutCancelled();
                return;
            }
            PrintDocumentInfo info = new PrintDocumentInfo.Builder(docTitle)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount)
                    .build();
            callback.onLayoutFinished(info, true);
        }

        @Override public void onWrite(PageRange[] ranges, ParcelFileDescriptor destination,
                                      CancellationSignal signal,
                                      WriteResultCallback callback) {
            PrintedPdfDocument doc = null;
            try {
                doc = new PrintedPdfDocument(SoraPdfReaderActivity.this,
                        attrs != null ? attrs : new PrintAttributes.Builder().build());
                for (int i = 0; i < pageCount; i++) {
                    if (!inRanges(ranges, i)) continue;
                    if (signal != null && signal.isCanceled()) {
                        callback.onWriteCancelled();
                        return;
                    }
                    PrintedPdfDocument.Page page = doc.startPage(i);
                    Canvas canvas = page.getCanvas();
                    canvas.drawColor(Color.WHITE);
                    Bitmap bmp = renderPage(i, Math.min(1654, canvas.getWidth() * 2));
                    if (bmp != null) {
                        float scale = Math.min(
                                canvas.getWidth() / (float) bmp.getWidth(),
                                canvas.getHeight() / (float) bmp.getHeight());
                        float dw = bmp.getWidth() * scale;
                        float dh = bmp.getHeight() * scale;
                        float left = (canvas.getWidth() - dw) / 2f;
                        float top = (canvas.getHeight() - dh) / 2f;
                        canvas.drawBitmap(bmp, null,
                                new RectF(left, top, left + dw, top + dh), null);
                        if (bmp != displayedBitmap) {
                            try { bmp.recycle(); } catch (Exception ignored) {}
                        }
                    }
                    doc.finishPage(page);
                }
                FileOutputStream out = new FileOutputStream(destination.getFileDescriptor());
                doc.writeTo(out);
                out.flush();
                callback.onWriteFinished(ranges);
            } catch (Exception e) {
                callback.onWriteFailed("Print fail: " + friendly(e));
            } finally {
                if (doc != null) { try { doc.close(); } catch (Exception ignored) {} }
            }
        }

        private boolean inRanges(PageRange[] ranges, int page) {
            if (ranges == null) return true;
            for (PageRange r : ranges) {
                if (page >= r.getStart() && page <= r.getEnd()) return true;
            }
            return false;
        }
    }

    // --------------------------------------------------------------- Ask AI

    private void askAi(String userPrompt) {
        if (aiBusy) { toast("AI abhi jawab de raha hai, ruko"); return; }
        if (pageCount <= 0) { toast("PDF abhi khula nahi hai"); return; }
        final SoraAiRouter router = new SoraAiRouter(this);
        try {
            if (!router.hasAnyKey()) {
                aiProvider.setText("");
                aiAnswer.setText("Koi AI key ready nahi hai. Settings > API Hub me apni key dalo "
                        + "- bina key ke fake jawab nahi milega.");
                return;
            }
        } catch (Exception ignored) { /* router khud error de dega */ }

        final int pageAtAsk = currentPage;
        final String prompt = userPrompt
                + "\n\nDocument: \"" + docTitle + "\", page " + (pageAtAsk + 1)
                + " of " + pageCount + ". Answer based only on this page image. "
                + "If the text is unreadable, say so plainly instead of guessing.";

        aiBusy = true;
        setAiChipsEnabled(false);
        aiProvider.setText("");
        aiAnswer.setText("Page " + (pageAtAsk + 1) + " AI ko bheja ja raha hai...");

        // Page image background me: cache hit ho to wahi, warna fresh render (<=1024 wide).
        renderExec.execute(() -> {
            String base64 = null;
            String error = null;
            Bitmap scaled = null;
            try {
                Bitmap src = cache.get(pageAtAsk);
                if (src == null || src.isRecycled()) src = renderPage(pageAtAsk, AI_MAX_W);
                if (src == null) throw new IllegalStateException("Page image ban nahi payi");
                Bitmap toCompress = src;
                if (src.getWidth() > AI_MAX_W) {
                    int h = Math.max(1, Math.round(
                            AI_MAX_W * (src.getHeight() / (float) src.getWidth())));
                    scaled = Bitmap.createScaledBitmap(src, AI_MAX_W, h, true);
                    toCompress = scaled;
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                if (!toCompress.compress(Bitmap.CompressFormat.JPEG, 82, bos)) {
                    throw new IllegalStateException("Page image compress nahi hui");
                }
                base64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
            } catch (Exception e) {
                error = friendly(e);
            } finally {
                if (scaled != null && scaled != displayedBitmap) {
                    try { scaled.recycle(); } catch (Exception ignored) {}
                }
            }
            if (destroyed) return;
            if (base64 == null) {
                final String err = error;
                runOnUiThread(() -> {
                    aiBusy = false;
                    setAiChipsEnabled(true);
                    aiAnswer.setText("Page image taiyaar nahi hui: " + err);
                });
                return;
            }
            try {
                router.askVision(prompt, base64, (text, providerLabel, err) ->
                        runOnUiThread(() -> {
                            aiBusy = false;
                            setAiChipsEnabled(true);
                            if (destroyed || isFinishing()) return;
                            if (err != null || text == null || text.trim().isEmpty()) { studyPending = false;
                                aiProvider.setText("");
                                aiAnswer.setText(err != null ? err
                                        : "AI ne khaali jawab diya. Dobara try karo.");
                            } else if (studyPending) {
                                studyPending = false;
                                SoraV13.StudyDeck deck = SoraV13.parseStudy(text);
                                if (deck.cards.isEmpty() && deck.quiz.isEmpty()) {
                                    aiAnswer.setText("Study deck samajh nahi aaya — dobara try karo.");
                                } else {
                                    hideAiSheet();
                                    SoraV13.showDeck(SoraPdfReaderActivity.this,
                                            docTitle + " — Page " + (pageAtAsk + 1), "",
                                            deck, providerLabel);
                                }
                            } else {
                                aiProvider.setText(providerLabel != null ? providerLabel : "");
                                aiAnswer.setText(text.trim());
                            }
                        }));
            } catch (Exception e) {
                final String err = friendly(e);
                runOnUiThread(() -> {
                    aiBusy = false;
                    setAiChipsEnabled(true);
                    aiAnswer.setText("AI call fail: " + err);
                });
            }
        });
    }

    private void setAiChipsEnabled(boolean enabled) {
        if (aiChipsRow != null) {
            aiChipsRow.setAlpha(enabled ? 1f : 0.45f);
            for (int i = 0; i < aiChipsRow.getChildCount(); i++) {
                aiChipsRow.getChildAt(i).setEnabled(enabled);
            }
        }
    }

    // -------------------------------------------------------------- Lifecycle

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", currentPage);
        out.putBoolean("invert", invertOn);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        try { renderExec.shutdownNow(); } catch (Exception ignored) {}
        try { if (pageView != null) pageView.setImageBitmap(null); } catch (Exception ignored) {}
        displayedBitmap = null;
        if (cache != null) {
            try {
                for (Map.Entry<Integer, Bitmap> e : cache.snapshot().entrySet()) {
                    Bitmap b = e.getValue();
                    if (b != null && !b.isRecycled()) {
                        try { b.recycle(); } catch (Exception ignored) {}
                    }
                }
                cache.evictAll();
            } catch (Exception ignored) {}
        }
        synchronized (rendererLock) {
            try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}
            renderer = null;
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
            pfd = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ Zoom view

    /** Pinch zoom + pan + double-tap zoom. Fit scale par left/right swipe = page change. */
    private class ZoomImageView extends ImageView {
        interface SwipeListener { void onSwipe(int direction); }

        private final Matrix matrix = new Matrix();
        private final float[] values = new float[9];
        private float fitScale = 1f;
        private float scale = 1f;
        private float transX = 0f;
        private float transY = 0f;
        private int bmpW = 0;
        private int bmpH = 0;
        private SwipeListener swipeListener;

        private float downX, downY, lastX, lastY;
        private boolean scaling = false;

        private final ScaleGestureDetector scaleDetector = new ScaleGestureDetector(
                getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                scaling = true;
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d) {
                float target = clamp(scale * d.getScaleFactor(), fitScale, fitScale * 6f);
                float ratio = target / scale;
                transX = d.getFocusX() - (d.getFocusX() - transX) * ratio;
                transY = d.getFocusY() - (d.getFocusY() - transY) * ratio;
                scale = target;
                applyMatrix();
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) { scaling = false; }
        });

        private final GestureDetector gestureDetector = new GestureDetector(
                getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (bmpW <= 0) return true;
                haptic(ZoomImageView.this);
                float target = (scale > fitScale * 1.15f) ? fitScale : fitScale * 2.5f;
                float ratio = target / scale;
                transX = e.getX() - (e.getX() - transX) * ratio;
                transY = e.getY() - (e.getY() - transY) * ratio;
                scale = target;
                applyMatrix();
                return true;
            }
        });

        ZoomImageView() {
            super(SoraPdfReaderActivity.this);
            setScaleType(ScaleType.MATRIX);
            setAdjustViewBounds(false);
        }

        void setOnSwipePage(SwipeListener l) { swipeListener = l; }

        void setPageBitmap(Bitmap bmp) {
            bmpW = bmp != null ? bmp.getWidth() : 0;
            bmpH = bmp != null ? bmp.getHeight() : 0;
            setImageBitmap(bmp);
            fit();
        }

        private float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        private void fit() {
            if (bmpW <= 0 || bmpH <= 0 || getWidth() <= 0 || getHeight() <= 0) return;
            fitScale = Math.min(getWidth() / (float) bmpW, getHeight() / (float) bmpH);
            scale = fitScale;
            transX = (getWidth() - bmpW * scale) / 2f;
            transY = (getHeight() - bmpH * scale) / 2f;
            applyMatrix();
        }

        private void applyMatrix() {
            if (bmpW <= 0 || getWidth() <= 0) return;
            float contentW = bmpW * scale;
            float contentH = bmpH * scale;
            transX = contentW <= getWidth()
                    ? (getWidth() - contentW) / 2f
                    : clamp(transX, getWidth() - contentW, 0f);
            transY = contentH <= getHeight()
                    ? (getHeight() - contentH) / 2f
                    : clamp(transY, getHeight() - contentH, 0f);
            matrix.reset();
            matrix.postScale(scale, scale);
            matrix.postTranslate(transX, transY);
            matrix.getValues(values);
            setImageMatrix(matrix);
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (bmpW <= 0 || w <= 0 || h <= 0) return;
            float ratio = fitScale > 0 ? scale / fitScale : 1f;
            fitScale = Math.min(w / (float) bmpW, h / (float) bmpH);
            scale = clamp(fitScale * ratio, fitScale, fitScale * 6f);
            applyMatrix();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (bmpW <= 0) return super.onTouchEvent(e);
            scaleDetector.onTouchEvent(e);
            gestureDetector.onTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = e.getX();
                    downY = lastY = e.getY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!scaling && e.getPointerCount() == 1 && scale > fitScale * 1.05f) {
                        transX += e.getX() - lastX;
                        transY += e.getY() - lastY;
                        applyMatrix();
                    }
                    lastX = e.getX();
                    lastY = e.getY();
                    break;
                case MotionEvent.ACTION_UP:
                    if (!scaling && scale <= fitScale * 1.05f && swipeListener != null) {
                        float dx = e.getX() - downX;
                        float dy = e.getY() - downY;
                        if (Math.abs(dx) > dp(72) && Math.abs(dy) < dp(64)) {
                            swipeListener.onSwipe(dx < 0 ? 1 : -1);
                        }
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    // Pinch khatam: bachi hui ungli se jump na ho.
                    int idx = e.getActionIndex() == 0 ? 1 : 0;
                    if (idx < e.getPointerCount()) {
                        lastX = e.getX(idx);
                        lastY = e.getY(idx);
                    }
                    break;
                default:
                    break;
            }
            return true;
        }
    }
}
