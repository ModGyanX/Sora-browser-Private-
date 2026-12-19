package com.sora.browser;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sora Studio Lite (v13): do tab — AI Wallpaper + Offline PDF Toolkit.
 *  AI Wallpaper: Pollinations (key optional) -> Stability AI -> Hugging Face,
 *  keys SoraApiVault se (POLLINATIONS_API_KEY / STABILITY_AI_KEY /
 *  HUGGINGFACE_API_KEY). Koi provider na chale to saaf Hinglish status,
 *  fake image kabhi nahi.
 *  PDF Toolkit: Images to PDF + Split/Extract PDF, dono offline
 *  (PdfDocument / PdfRenderer), save Downloads/Sora, phir
 *  SoraPdfReaderActivity khulta hai extras "uri" (String) + "title" (String).
 *  Set wallpaper: filesDir/theme_photo.jpg + prefs "sora"
 *  bg_mode=photo, theme_photo_path=path, use_video=false.
 *  Optional launch extra: "tab" = "wallpaper" | "pdf".
 *  Plain Java, no AndroidX, programmatic dark Liquid Glass UI, zero emoji. */
public class SoraStudioActivity extends Activity {

    private static final int REQ_IMAGES = 4101;
    private static final int REQ_PDF = 4102;
    private static final int MAX_IMAGES = 100;
    private static final int MAX_EXTRACT_PAGES = 200;
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;

    private static final String[] ASPECT_LABELS = {"9:19", "1:1", "16:9"};
    private static final int[][] ASPECT_SIZES = {{864, 1824}, {1024, 1024}, {1600, 900}};
    private static final String[] ASPECT_STABILITY = {"9:16", "1:1", "16:9"};
    private static final String[] STYLE_LABELS = {
            "Liquid Glass", "Anime Dark", "Minimal OLED", "Cyberpunk"};
    private static final String[] STYLE_SUFFIX = {
            ", premium liquid glass aesthetic, translucent frosted glass shapes, "
                    + "soft specular highlights, deep dark background, ultra detailed "
                    + "digital wallpaper, no text, no watermark",
            ", dark anime illustration, moody cinematic lighting, detailed anime "
                    + "wallpaper, no text, no watermark",
            ", minimal OLED wallpaper, pure black background, single elegant glowing "
                    + "subject, lots of negative space, no text, no watermark",
            ", cyberpunk neon aesthetic, magenta and cyan neon glow, cinematic rain "
                    + "reflections, ultra detailed, no text, no watermark"};

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Object bmpLock = new Object();
    private volatile boolean destroyed = false;
    private volatile boolean genBusy = false;
    private volatile boolean pdfBusy = false;
    private Bitmap currentBitmap; // bmpLock ke andar hi badlo/recycle karo

    private int tab = 0; // 0 = AI Wallpaper, 1 = PDF Toolkit
    private int aspect = 0;
    private int style = 0;

    private TextView tabWallBtn, tabPdfBtn;
    private LinearLayout wallSection, pdfSection;

    private EditText promptEdit;
    private final TextView[] aspectChips = new TextView[ASPECT_LABELS.length];
    private final TextView[] styleChips = new TextView[STYLE_LABELS.length];
    private TextView providerHint, wallStatus, generateBtn;
    private TextView setWallBtn, saveGalleryBtn, shareBtn;
    private ProgressBar wallProgress;
    private FrameLayout previewFrame;
    private ImageView preview;
    private TextView previewPlaceholder;

    private final ArrayList<Uri> selectedImages = new ArrayList<>();
    private Uri splitUri;
    private String splitName;
    private int splitPageCount = 0;
    private String lastPdfUri, lastPdfTitle;
    private TextView imagesInfo, splitInfo, pdfStatus;
    private TextView createPdfBtn, extractBtn, openLastBtn;
    private EditText rangeEdit;
    private ProgressBar pdfProgress;

    // -------------------------------------------------------------- helpers

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String m) {
        try { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
    }
    private void haptic(View v) {
        try { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); }
        catch (Exception ignored) {}
    }
    private String friendly(Exception e) {
        String m = e != null ? e.getMessage() : null;
        return (m == null || m.trim().isEmpty()) ? "unknown error" : m.trim();
    }

    private GradientDrawable glass(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private GradientDrawable gradientBg(int radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF3B5BFF, 0xFF8A3FFC});
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1, dp(1)), 0x55FFFFFF);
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

    private LinearLayout.LayoutParams lp(int w, int h, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(topDp);
        return p;
    }

    private void addLabel(LinearLayout parent, String text, int topDp) {
        TextView t = tv(text, 11, true, 0xFF93A0B8);
        t.setLetterSpacing(0.12f);
        parent.addView(t, lp(-1, -2, topDp));
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(glass(0xCC111626, 0x33FFFFFF, 24));
        c.setElevation(dp(4));
        return c;
    }

    private TextView chipBtn(String label, View.OnClickListener click) {
        TextView c = tv(label, 13, true, 0xFFE8ECF5);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(12), dp(9), dp(12), dp(9));
        c.setBackground(glass(0xCC161C2C, 0x33FFFFFF, 18));
        c.setClickable(true);
        c.setFocusable(true);
        c.setContentDescription(label);
        c.setOnClickListener(v -> { haptic(v); if (click != null) click.onClick(v); });
        return c;
    }

    private TextView primaryBtn(String label, View.OnClickListener click) {
        TextView b = tv(label, 15, true, 0xFFFFFFFF);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        b.setBackground(gradientBg(20));
        b.setElevation(dp(6));
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        b.setOnClickListener(v -> { haptic(v); if (click != null) click.onClick(v); });
        return b;
    }

    private TextView secondaryBtn(String label, View.OnClickListener click) {
        TextView b = tv(label, 14, true, 0xFFE8ECF5);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setBackground(glass(0xCC161C2C, 0x40FFFFFF, 18));
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        b.setOnClickListener(v -> { haptic(v); if (click != null) click.onClick(v); });
        return b;
    }

    private EditText edit(String hint, int minLines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF6E7A92);
        e.setTextColor(0xFFF2F5FB);
        e.setTextSize(14);
        e.setMinLines(minLines);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(glass(0xCC0B101E, 0x33FFFFFF, 16));
        return e;
    }

    private TextView statusBox(String initial) {
        TextView s = tv(initial, 13, false, 0xFFB9C2D6);
        s.setLineSpacing(0, 1.3f);
        s.setTextIsSelectable(true);
        s.setPadding(dp(14), dp(12), dp(14), dp(12));
        s.setBackground(glass(0x990B101E, 0x26FFFFFF, 16));
        return s;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private LinearLayout.LayoutParams weightLp(int leftDp, int rightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(leftDp), 0, dp(rightDp), 0);
        return p;
    }

    // ----------------------------------------------------------------- life

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 30) {
            try { getWindow().setDecorFitsSystemWindows(false); } catch (Exception ignored) {}
        }

        String savedPrompt = null, savedRange = null;
        if (getIntent() != null) {
            String t = getIntent().getStringExtra("tab");
            if (t != null && (t.equalsIgnoreCase("pdf") || t.equalsIgnoreCase("toolkit")
                    || t.equals("1"))) tab = 1;
        }
        if (saved != null) {
            tab = saved.getInt("tab", tab);
            aspect = clampIndex(saved.getInt("aspect", 0), ASPECT_LABELS.length);
            style = clampIndex(saved.getInt("style", 0), STYLE_LABELS.length);
            savedPrompt = saved.getString("prompt");
            savedRange = saved.getString("range");
            ArrayList<String> imgs = saved.getStringArrayList("images");
            if (imgs != null) {
                for (String s : imgs) {
                    try { selectedImages.add(Uri.parse(s)); } catch (Exception ignored) {}
                }
            }
            String su = saved.getString("split_uri");
            if (su != null) {
                try { splitUri = Uri.parse(su); } catch (Exception ignored) {}
            }
            splitName = saved.getString("split_name");
            splitPageCount = saved.getInt("split_pages", 0);
            lastPdfUri = saved.getString("last_pdf_uri");
            lastPdfTitle = saved.getString("last_pdf_title");
        }

        buildUi();
        if (savedPrompt != null) promptEdit.setText(savedPrompt);
        if (savedRange != null) rangeEdit.setText(savedRange);
        showTab(tab);
        refreshAspectChips();
        refreshStyleChips();
        refreshWallButtons();
        refreshPdfButtons();
        refreshProviderHint();
        if (!selectedImages.isEmpty()) {
            imagesInfo.setText(selectedImages.size() + " images select hain. "
                    + "Create PDF dabao, har image ek page banegi.");
        }
        if (splitUri != null) {
            splitInfo.setText(splitInfoText());
            if (splitPageCount <= 0) probeSplitPdf(splitUri);
        }
        if (lastPdfUri != null) openLastBtn.setVisibility(View.VISIBLE);
    }

    private int clampIndex(int v, int count) {
        return Math.max(0, Math.min(v, count - 1));
    }

    @Override protected void onResume() {
        super.onResume();
        if (providerHint != null) refreshProviderHint();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putInt("aspect", aspect);
        out.putInt("style", style);
        if (promptEdit != null && promptEdit.getText() != null)
            out.putString("prompt", promptEdit.getText().toString());
        if (rangeEdit != null && rangeEdit.getText() != null)
            out.putString("range", rangeEdit.getText().toString());
        ArrayList<String> imgs = new ArrayList<>();
        for (Uri u : selectedImages) imgs.add(u.toString());
        out.putStringArrayList("images", imgs);
        if (splitUri != null) out.putString("split_uri", splitUri.toString());
        out.putString("split_name", splitName);
        out.putInt("split_pages", splitPageCount);
        out.putString("last_pdf_uri", lastPdfUri);
        out.putString("last_pdf_title", lastPdfTitle);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        try { io.shutdownNow(); } catch (Exception ignored) {}
        try { if (preview != null) preview.setImageBitmap(null); } catch (Exception ignored) {}
        synchronized (bmpLock) {
            if (currentBitmap != null && !currentBitmap.isRecycled()) {
                try { currentBitmap.recycle(); } catch (Exception ignored) {}
            }
            currentBitmap = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------- UI

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        GradientDrawable rootBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A0F1E, 0xFF05070D, 0xFF000000});
        scroll.setBackground(rootBg);
        scroll.setFillViewport(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(38), dp(16), dp(32));
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));

        // Header: Back + title
        LinearLayout head = row();
        TextView back = chipBtn("Back", v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout headMid = new LinearLayout(this);
        headMid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, -2, 1);
        hlp.leftMargin = dp(12);
        headMid.setLayoutParams(hlp);
        headMid.addView(tv("Sora Studio", 22, true, 0xFFF2F5FB));
        headMid.addView(tv("AI Wallpaper aur Offline PDF Toolkit", 12, false, 0xFF93A0B8));
        head.addView(headMid);
        col.addView(head);

        // Pill tab toggle
        LinearLayout toggle = row();
        toggle.setPadding(dp(4), dp(4), dp(4), dp(4));
        toggle.setBackground(glass(0xCC111626, 0x33FFFFFF, 26));
        tabWallBtn = tv("AI Wallpaper", 14, true, 0xFFFFFFFF);
        tabPdfBtn = tv("PDF Toolkit", 14, true, 0xFF93A0B8);
        for (TextView t : new TextView[]{tabWallBtn, tabPdfBtn}) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(10), dp(11), dp(10), dp(11));
            t.setClickable(true);
            t.setFocusable(true);
        }
        tabWallBtn.setOnClickListener(v -> { haptic(v); showTab(0); });
        tabPdfBtn.setOnClickListener(v -> { haptic(v); showTab(1); });
        toggle.addView(tabWallBtn, weightLp(0, 2));
        toggle.addView(tabPdfBtn, weightLp(2, 0));
        col.addView(toggle, lp(-1, -2, 16));

        wallSection = buildWallSection();
        col.addView(wallSection, lp(-1, -2, 14));
        pdfSection = buildPdfSection();
        col.addView(pdfSection, lp(-1, -2, 14));

        setContentView(scroll);
    }

    private void showTab(int which) {
        tab = which == 1 ? 1 : 0;
        if (wallSection != null) wallSection.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        if (pdfSection != null) pdfSection.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        if (tabWallBtn != null) {
            tabWallBtn.setBackground(tab == 0 ? gradientBg(22) : null);
            tabWallBtn.setTextColor(tab == 0 ? 0xFFFFFFFF : 0xFF93A0B8);
        }
        if (tabPdfBtn != null) {
            tabPdfBtn.setBackground(tab == 1 ? gradientBg(22) : null);
            tabPdfBtn.setTextColor(tab == 1 ? 0xFFFFFFFF : 0xFF93A0B8);
        }
        if (tab == 0) refreshProviderHint();
    }

    private LinearLayout buildWallSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);

        LinearLayout c = card();
        c.addView(tv("AI Wallpaper", 17, true, 0xFFF2F5FB));
        TextView sub = tv("Prompt likho, size aur style chuno — wallpaper ban ke "
                + "seedha Sora Home pe lag sakta hai.", 12, false, 0xFF93A0B8);
        sub.setPadding(0, dp(4), 0, 0);
        sub.setLineSpacing(0, 1.3f);
        c.addView(sub);

        addLabel(c, "PROMPT", 14);
        promptEdit = edit("Jaise: pahado ke peeche neon sheher, baarish wali raat...", 3);
        promptEdit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        c.addView(promptEdit, lp(-1, -2, 8));

        addLabel(c, "SIZE", 14);
        LinearLayout aspectRow = row();
        for (int i = 0; i < ASPECT_LABELS.length; i++) {
            final int idx = i;
            String label = ASPECT_LABELS[i] + "  " + ASPECT_SIZES[i][0] + "x" + ASPECT_SIZES[i][1];
            aspectChips[i] = chipBtn(label, v -> {
                aspect = idx;
                refreshAspectChips();
            });
            aspectChips[i].setTextSize(12);
            aspectRow.addView(aspectChips[i],
                    weightLp(i == 0 ? 0 : 3, i == ASPECT_LABELS.length - 1 ? 0 : 3));
        }
        c.addView(aspectRow, lp(-1, -2, 8));

        addLabel(c, "STYLE", 14);
        for (int r = 0; r < 2; r++) {
            LinearLayout styleRow = row();
            for (int colI = 0; colI < 2; colI++) {
                final int idx = r * 2 + colI;
                styleChips[idx] = chipBtn(STYLE_LABELS[idx], v -> {
                    style = idx;
                    refreshStyleChips();
                });
                styleRow.addView(styleChips[idx], weightLp(colI == 0 ? 0 : 3, colI == 0 ? 3 : 0));
            }
            c.addView(styleRow, lp(-1, -2, r == 0 ? 8 : 6));
        }

        providerHint = tv("", 12, false, 0xFF8FB2FF);
        providerHint.setLineSpacing(0, 1.3f);
        c.addView(providerHint, lp(-1, -2, 14));

        generateBtn = primaryBtn("Generate Wallpaper", v -> generateWallpaper());
        c.addView(generateBtn, lp(-1, -2, 12));

        wallProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        wallProgress.setIndeterminate(true);
        wallProgress.setVisibility(View.GONE);
        c.addView(wallProgress, lp(-1, dp(4), 12));

        addLabel(c, "PREVIEW", 16);
        previewFrame = new FrameLayout(this);
        previewFrame.setPadding(dp(8), dp(8), dp(8), dp(8));
        previewFrame.setBackground(glass(0xCC0B101E, 0x40FFFFFF, 24));
        previewFrame.setElevation(dp(4));
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setAdjustViewBounds(false);
        preview.setContentDescription("Generated wallpaper preview");
        preview.setClipToOutline(true);
        preview.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(18));
            }
        });
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        previewPlaceholder = tv("Preview yahan dikhega.\nPehle prompt likh ke Generate dabao.",
                13, false, 0xFF6E7A92);
        previewPlaceholder.setGravity(Gravity.CENTER);
        previewPlaceholder.setLineSpacing(0, 1.35f);
        FrameLayout.LayoutParams pplp = new FrameLayout.LayoutParams(-1, -2);
        pplp.gravity = Gravity.CENTER;
        previewFrame.addView(previewPlaceholder, pplp);
        c.addView(previewFrame, lp(-1, dp(420), 8));

        wallStatus = statusBox("Taiyaar hai. Pollinations bina key ke bhi try hoga; "
                + "Stability AI aur Hugging Face ke liye Settings > API Hub me key chahiye.");
        c.addView(wallStatus, lp(-1, -2, 12));

        setWallBtn = secondaryBtn("Set as Sora Home Wallpaper", v -> setHomeWallpaper());
        c.addView(setWallBtn, lp(-1, -2, 12));
        LinearLayout actRow = row();
        saveGalleryBtn = secondaryBtn("Save to Gallery", v -> saveToGallery());
        shareBtn = secondaryBtn("Share", v -> shareWallpaper());
        actRow.addView(saveGalleryBtn, weightLp(0, 3));
        actRow.addView(shareBtn, weightLp(3, 0));
        c.addView(actRow, lp(-1, -2, 8));

        section.addView(c);
        return section;
    }

    private LinearLayout buildPdfSection() {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);

        // Images to PDF
        LinearLayout c1 = card();
        c1.addView(tv("Images to PDF", 17, true, 0xFFF2F5FB));
        TextView sub1 = tv("Photos chuno, har image ek saaf A4 page banegi. "
                + "Sab offline hai, internet nahi chahiye.", 12, false, 0xFF93A0B8);
        sub1.setPadding(0, dp(4), 0, 0);
        sub1.setLineSpacing(0, 1.3f);
        c1.addView(sub1);
        imagesInfo = tv("Abhi koi image select nahi hai.", 13, false, 0xFFB9C2D6);
        imagesInfo.setLineSpacing(0, 1.3f);
        c1.addView(imagesInfo, lp(-1, -2, 12));
        LinearLayout imgRow = row();
        imgRow.addView(secondaryBtn("Choose Images", v -> pickImages()), weightLp(0, 3));
        createPdfBtn = primaryBtn("Create PDF", v -> imagesToPdf());
        createPdfBtn.setTextSize(14);
        createPdfBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        imgRow.addView(createPdfBtn, weightLp(3, 0));
        c1.addView(imgRow, lp(-1, -2, 12));
        section.addView(c1);

        // Split / Extract
        LinearLayout c2 = card();
        c2.addView(tv("Split / Extract PDF", 17, true, 0xFFF2F5FB));
        TextView sub2 = tv("Ek PDF se chune hue pages nikaal ke nayi PDF banao. "
                + "Pages image ke roop me jayenge, isliye nayi PDF me text select nahi hoga.",
                12, false, 0xFF93A0B8);
        sub2.setPadding(0, dp(4), 0, 0);
        sub2.setLineSpacing(0, 1.3f);
        c2.addView(sub2);
        splitInfo = tv("Abhi koi PDF select nahi hai.", 13, false, 0xFFB9C2D6);
        splitInfo.setLineSpacing(0, 1.3f);
        c2.addView(splitInfo, lp(-1, -2, 12));
        addLabel(c2, "PAGE RANGE", 12);
        rangeEdit = edit("Jaise: 1-5  ya  1,3,5-7", 1);
        rangeEdit.setSingleLine(true);
        rangeEdit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        c2.addView(rangeEdit, lp(-1, -2, 8));
        LinearLayout splitRow = row();
        splitRow.addView(secondaryBtn("Choose PDF", v -> pickPdf()), weightLp(0, 3));
        extractBtn = primaryBtn("Extract Pages", v -> extractPdf());
        extractBtn.setTextSize(14);
        extractBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        splitRow.addView(extractBtn, weightLp(3, 0));
        c2.addView(splitRow, lp(-1, -2, 12));
        section.addView(c2, lp(-1, -2, 14));

        // Shared progress + status
        LinearLayout c3 = card();
        pdfProgress = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        pdfProgress.setMax(100);
        pdfProgress.setProgress(0);
        pdfProgress.setVisibility(View.GONE);
        c3.addView(pdfProgress, lp(-1, dp(6), 0));
        pdfStatus = statusBox("PDF banne par Downloads/Sora me save hogi aur "
                + "Sora PDF Reader me khul jayegi.");
        c3.addView(pdfStatus, lp(-1, -2, 0));
        openLastBtn = secondaryBtn("Open Last PDF", v -> {
            if (lastPdfUri != null) openInReader(lastPdfUri, lastPdfTitle);
            else toast("Abhi koi PDF nahi bani hai");
        });
        openLastBtn.setVisibility(View.GONE);
        c3.addView(openLastBtn, lp(-1, -2, 12));
        section.addView(c3, lp(-1, -2, 14));

        return section;
    }

    // ------------------------------------------------------------ UI refresh

    private void styleSelectable(TextView chip, boolean selected) {
        if (chip == null) return;
        chip.setBackground(selected ? gradientBg(18) : glass(0xCC161C2C, 0x33FFFFFF, 18));
        chip.setTextColor(selected ? 0xFFFFFFFF : 0xFFE8ECF5);
    }

    private void refreshAspectChips() {
        for (int i = 0; i < aspectChips.length; i++) styleSelectable(aspectChips[i], i == aspect);
        if (previewFrame != null) {
            int h = aspect == 0 ? dp(420) : aspect == 1 ? dp(340) : dp(240);
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) previewFrame.getLayoutParams();
            if (p != null && p.height != h) {
                p.height = h;
                previewFrame.setLayoutParams(p);
            }
        }
    }

    private void refreshStyleChips() {
        for (int i = 0; i < styleChips.length; i++) styleSelectable(styleChips[i], i == style);
    }

    private boolean hasBitmap() {
        synchronized (bmpLock) {
            return currentBitmap != null && !currentBitmap.isRecycled();
        }
    }

    private void refreshWallButtons() {
        boolean has = hasBitmap();
        if (generateBtn != null) {
            generateBtn.setAlpha(genBusy ? 0.5f : 1f);
            generateBtn.setText(genBusy ? "Wallpaper Ban Raha Hai..." : "Generate Wallpaper");
        }
        float a = has && !genBusy ? 1f : 0.45f;
        if (setWallBtn != null) setWallBtn.setAlpha(a);
        if (saveGalleryBtn != null) saveGalleryBtn.setAlpha(a);
        if (shareBtn != null) shareBtn.setAlpha(a);
        if (wallProgress != null)
            wallProgress.setVisibility(genBusy ? View.VISIBLE : View.GONE);
    }

    private void refreshPdfButtons() {
        if (createPdfBtn != null)
            createPdfBtn.setAlpha(!pdfBusy && !selectedImages.isEmpty() ? 1f : 0.45f);
        if (extractBtn != null)
            extractBtn.setAlpha(!pdfBusy && splitUri != null ? 1f : 0.45f);
    }

    private void refreshProviderHint() {
        if (providerHint == null) return;
        try {
            SoraApiVault vault = new SoraApiVault(this);
            String poll = !vault.isEnabled("POLLINATIONS_API_KEY")
                    ? "Pollinations: API Hub me band hai"
                    : vault.hasKey("POLLINATIONS_API_KEY")
                            ? "Pollinations: key saved hai"
                            : "Pollinations: bina key bhi try hoga";
            String stab = providerKeyState(vault, "STABILITY_AI_KEY", "Stability AI");
            String hf = providerKeyState(vault, "HUGGINGFACE_API_KEY", "Hugging Face");
            providerHint.setText(poll + "\n" + stab + "\n" + hf);
        } catch (Exception e) {
            providerHint.setText("Pollinations bina key bhi try hoga. Stability AI aur "
                    + "Hugging Face ke liye Settings > API Hub me key dalo.");
        }
    }

    private String providerKeyState(SoraApiVault vault, String id, String name) {
        if (!vault.hasKey(id)) return name + ": key nahi hai (API Hub me dalo)";
        if (!vault.isEnabled(id)) return name + ": key hai par band hai";
        if (SoraApiVault.inCooldown(id))
            return name + ": cooldown me hai (" + SoraApiVault.cooldownLeftMin(id) + " min)";
        return name + ": key ready hai";
    }

    private void setWallStatus(String msg) {
        if (wallStatus != null) wallStatus.setText(msg);
    }

    private void postWallStatus(String msg) {
        runOnUiThread(() -> { if (!destroyed) setWallStatus(msg); });
    }

    private void setPdfStatus(String msg) {
        if (pdfStatus != null) pdfStatus.setText(msg);
    }

    private void postPdfProgress(String msg, int percent) {
        runOnUiThread(() -> {
            if (destroyed) return;
            setPdfStatus(msg);
            if (pdfProgress != null) {
                pdfProgress.setVisibility(View.VISIBLE);
                pdfProgress.setProgress(Math.max(0, Math.min(100, percent)));
            }
        });
    }

    private String splitInfoText() {
        String name = splitName != null && !splitName.isEmpty() ? splitName : "Select ki gayi PDF";
        if (splitPageCount > 0)
            return name + "\nTotal " + splitPageCount + " pages. Range likho, jaise 1-"
                    + Math.min(5, splitPageCount) + ".";
        return name + "\nPages gin rahe hain...";
    }

    // ------------------------------------------------------- AI Wallpaper

    private static class ProviderException extends Exception {
        final int httpCode;
        ProviderException(int httpCode, String msg) { super(msg); this.httpCode = httpCode; }
    }

    private void generateWallpaper() {
        if (genBusy) { toast("Wallpaper abhi ban raha hai, ruko"); return; }
        String prompt = promptEdit.getText() != null
                ? promptEdit.getText().toString().trim() : "";
        if (prompt.isEmpty()) {
            setWallStatus("Pehle prompt likho — kaisa wallpaper chahiye, wo batao. "
                    + "Jaise: neon sheher, pahad, anime ladki, space...");
            toast("Pehle prompt likho");
            promptEdit.requestFocus();
            return;
        }
        final int w = ASPECT_SIZES[aspect][0];
        final int h = ASPECT_SIZES[aspect][1];
        final String fullPrompt = prompt + STYLE_SUFFIX[style];
        final String stabilityRatio = ASPECT_STABILITY[aspect];
        genBusy = true;
        refreshWallButtons();
        setWallStatus("Wallpaper ban raha hai (" + w + "x" + h + ", "
                + STYLE_LABELS[style] + ")...");

        io.execute(() -> {
            StringBuilder notes = new StringBuilder();
            Bitmap result = null;
            String usedProvider = null;
            try {
                SoraApiVault vault = new SoraApiVault(this);
                String[][] order = {
                        {"POLLINATIONS_API_KEY", "Pollinations"},
                        {"STABILITY_AI_KEY", "Stability AI"},
                        {"HUGGINGFACE_API_KEY", "Hugging Face"}};
                for (String[] entry : order) {
                    String id = entry[0], name = entry[1];
                    boolean keyOptional = "POLLINATIONS_API_KEY".equals(id);
                    if (!vault.isEnabled(id)) {
                        notes.append(name).append(": API Hub me band hai, skip.\n");
                        continue;
                    }
                    String key = null;
                    if (vault.hasKey(id)) {
                        key = vault.readKey(id);
                        if (key != null && key.trim().isEmpty()) key = null;
                    }
                    if (!keyOptional && key == null) {
                        notes.append(name).append(": key nahi hai, skip. ")
                                .append("Settings > API Hub me key dalo.\n");
                        continue;
                    }
                    if (key != null && SoraApiVault.inCooldown(id)) {
                        notes.append(name).append(": cooldown me hai (")
                                .append(SoraApiVault.cooldownLeftMin(id))
                                .append(" min), skip.\n");
                        continue;
                    }
                    postWallStatus((notes.length() > 0 ? notes.toString() : "")
                            + name + " se wallpaper ban raha hai... thoda time lag sakta hai.");
                    try {
                        if ("POLLINATIONS_API_KEY".equals(id)) {
                            result = fetchPollinations(fullPrompt, w, h, key);
                        } else if ("STABILITY_AI_KEY".equals(id)) {
                            result = fetchStability(fullPrompt, stabilityRatio, key);
                        } else {
                            result = fetchHuggingFace(fullPrompt, key);
                        }
                        if (result == null) throw new Exception("khaali image mili");
                        usedProvider = name;
                        SoraApiVault.markOk(id);
                        break;
                    } catch (ProviderException pe) {
                        if (key != null && pe.httpCode > 0)
                            SoraApiVault.markError(id, pe.httpCode);
                        notes.append(name).append(" fail: ").append(friendly(pe)).append("\n");
                    } catch (Exception e) {
                        notes.append(name).append(" fail: ").append(friendly(e)).append("\n");
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                notes.append("Error: ").append(friendly(e instanceof Exception
                        ? (Exception) e : new Exception("memory kam pad gayi"))).append("\n");
            }

            final Bitmap bmp = result;
            final String provider = usedProvider;
            final String noteText = notes.toString().trim();
            runOnUiThread(() -> {
                genBusy = false;
                if (destroyed) {
                    if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                    return;
                }
                if (bmp != null) {
                    synchronized (bmpLock) {
                        Bitmap old = currentBitmap;
                        currentBitmap = bmp;
                        preview.setImageBitmap(bmp);
                        if (old != null && old != bmp && !old.isRecycled()) old.recycle();
                    }
                    previewPlaceholder.setVisibility(View.GONE);
                    setWallStatus((noteText.isEmpty() ? "" : noteText + "\n")
                            + "Wallpaper taiyaar hai — " + provider + " se bana ("
                            + bmp.getWidth() + "x" + bmp.getHeight() + "). "
                            + "Ab Set as Sora Home Wallpaper, Save ya Share kar sakte ho.");
                    haptic(previewFrame);
                } else {
                    setWallStatus("Wallpaper nahi ban paya.\n" + noteText
                            + "\nInternet check karo, ya Settings > API Hub me "
                            + "Stability AI / Hugging Face ki key dalo. "
                            + "Fake image nahi dikhayi gayi hai.");
                }
                refreshWallButtons();
                refreshProviderHint();
            });
        });
    }

    private Bitmap fetchPollinations(String prompt, int w, int h, String key) throws Exception {
        String encoded = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20");
        String url = "https://image.pollinations.ai/prompt/" + encoded
                + "?width=" + w + "&height=" + h + "&nologo=true"
                + "&seed=" + (System.currentTimeMillis() % 1000000000L);
        HttpURLConnection conn = openConn(url, "GET", 20000, 120000);
        conn.setRequestProperty("Accept", "image/*");
        if (key != null) conn.setRequestProperty("Authorization", "Bearer " + key);
        try {
            return decodeImageResponse(conn, "Pollinations");
        } finally {
            conn.disconnect();
        }
    }

    private Bitmap fetchStability(String prompt, String aspectRatio, String key) throws Exception {
        String boundary = "----SoraStudio" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection conn = openConn(
                "https://api.stability.ai/v2beta/stable-image/generate/core",
                "POST", 20000, 120000);
        conn.setRequestProperty("Authorization", "Bearer " + key);
        conn.setRequestProperty("Accept", "image/*");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        try {
            StringBuilder body = new StringBuilder();
            appendField(body, boundary, "prompt", prompt);
            appendField(body, boundary, "output_format", "png");
            appendField(body, boundary, "aspect_ratio", aspectRatio);
            body.append("--").append(boundary).append("--\r\n");
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            return decodeImageResponse(conn, "Stability AI");
        } finally {
            conn.disconnect();
        }
    }

    private void appendField(StringBuilder body, String boundary, String name, String value) {
        body.append("--").append(boundary).append("\r\n")
                .append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
                .append(value).append("\r\n");
    }

    private Bitmap fetchHuggingFace(String prompt, String key) throws Exception {
        HttpURLConnection conn = openConn(
                "https://api-inference.huggingface.co/models/black-forest-labs/FLUX.1-schnell",
                "POST", 20000, 120000);
        conn.setRequestProperty("Authorization", "Bearer " + key);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "image/*");
        conn.setDoOutput(true);
        try {
            JSONObject json = new JSONObject();
            json.put("inputs", prompt);
            byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            return decodeImageResponse(conn, "Hugging Face");
        } finally {
            conn.disconnect();
        }
    }

    private HttpURLConnection openConn(String url, String method,
                                       int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "SoraBrowser/13.0 (Android)");
        return conn;
    }

    private Bitmap decodeImageResponse(HttpURLConnection conn, String provider) throws Exception {
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            String snippet = "";
            try (InputStream err = conn.getErrorStream()) {
                if (err != null) {
                    byte[] b = readAll(err, 1024);
                    snippet = new String(b, StandardCharsets.UTF_8)
                            .replaceAll("\\s+", " ").trim();
                    if (snippet.length() > 180) snippet = snippet.substring(0, 180) + "...";
                }
            } catch (Exception ignored) {}
            throw new ProviderException(code, "HTTP " + code
                    + (snippet.isEmpty() ? "" : " — " + snippet));
        }
        byte[] data;
        try (InputStream in = conn.getInputStream()) {
            data = readAll(in, MAX_IMAGE_BYTES);
        }
        if (data.length == 0)
            throw new ProviderException(code, provider + " ne khaali jawab diya");
        Bitmap bmp = decodeSampledBytes(data, 4096);
        if (bmp == null)
            throw new ProviderException(code,
                    provider + " ka jawab image nahi tha (shayad model abhi load ho raha hai, "
                            + "thodi der baad dobara try karo)");
        return bmp;
    }

    private byte[] readAll(InputStream in, int limit) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (bos.size() + n > limit) throw new Exception("jawab bahut bada hai");
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private Bitmap decodeSampledBytes(byte[] data, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
            return bmp != null ? scaleDownIfNeeded(bmp, maxDim) : null;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /** Power-of-2 sample itna ki decoded size maxDim ke 1.5x ke andar rahe;
     *  uske baad scaleDownIfNeeded exact maxDim par le aata hai. */
    private int sampleSize(int w, int h, int maxDim) {
        int sample = 1;
        int limit = (maxDim * 3) / 2;
        while (Math.max(w, h) / sample > limit) sample *= 2;
        return sample;
    }

    // -------------------------------------------------- Wallpaper actions

    /** Current bitmap ko stream me compress karo; bitmap badalne se race na ho
     *  isliye bmpLock ke andar. False = bitmap hi nahi hai. */
    private boolean compressCurrent(OutputStream out, Bitmap.CompressFormat format,
                                    int quality) throws Exception {
        synchronized (bmpLock) {
            if (currentBitmap == null || currentBitmap.isRecycled()) return false;
            return currentBitmap.compress(format, quality, out);
        }
    }

    private boolean guardBitmap() {
        if (genBusy) { toast("Wallpaper abhi ban raha hai, ruko"); return false; }
        if (!hasBitmap()) {
            toast("Pehle wallpaper generate karo");
            setWallStatus("Abhi koi wallpaper nahi bana hai. Prompt likh ke "
                    + "Generate Wallpaper dabao, phir ye button chalega.");
            return false;
        }
        return true;
    }

    private void setHomeWallpaper() {
        if (!guardBitmap()) return;
        io.execute(() -> {
            try {
                File out = new File(getFilesDir(), "theme_photo.jpg");
                try (OutputStream os = new FileOutputStream(out)) {
                    if (!compressCurrent(os, Bitmap.CompressFormat.JPEG, 92))
                        throw new Exception("wallpaper image nahi mili");
                    os.flush();
                }
                SharedPreferences prefs = getSharedPreferences("sora", MODE_PRIVATE);
                prefs.edit()
                        .putString("bg_mode", "photo")
                        .putString("theme_photo_path", out.getAbsolutePath())
                        .putBoolean("use_video", false)
                        .apply();
                runOnUiThread(() -> {
                    if (destroyed) return;
                    setWallStatus("Home wallpaper set ho gaya. Sora Home par "
                            + "ye photo background me dikhegi.");
                    toast("Sora Home wallpaper set ho gaya");
                });
            } catch (Exception e) {
                postWallStatus("Wallpaper set nahi hua: " + friendly(e));
            }
        });
    }

    private void saveToGallery() {
        if (!guardBitmap()) return;
        io.execute(() -> {
            File temp = null;
            try {
                String name = "Sora-Wallpaper-" + System.currentTimeMillis() + ".jpg";
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Sora");
                    v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Images.Media.getContentUri(
                                    MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                    if (uri == null) throw new Exception("Gallery me jagah nahi mili");
                    boolean ok = false;
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new Exception("Gallery file khul nahi payi");
                        ok = compressCurrent(out, Bitmap.CompressFormat.JPEG, 95);
                        out.flush();
                    }
                    if (!ok) {
                        try { getContentResolver().delete(uri, null, null); }
                        catch (Exception ignored) {}
                        throw new Exception("wallpaper image nahi mili");
                    }
                    v.clear();
                    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                } else {
                    temp = writeCacheWallpaper();
                    String inserted = MediaStore.Images.Media.insertImage(
                            getContentResolver(), temp.getAbsolutePath(), name,
                            "Sora Browser AI wallpaper");
                    if (inserted == null) throw new Exception("Gallery save fail ho gaya");
                }
                runOnUiThread(() -> {
                    if (destroyed) return;
                    setWallStatus("Gallery me save ho gaya (Pictures/Sora).");
                    toast("Gallery me save ho gaya (Pictures/Sora)");
                });
            } catch (Exception e) {
                postWallStatus("Gallery me save nahi hua: " + friendly(e));
            } finally {
                if (temp != null) { try { temp.delete(); } catch (Exception ignored) {} }
            }
        });
    }

    private File writeCacheWallpaper() throws Exception {
        File dir = new File(getCacheDir(), "Sora");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, "sora-wallpaper-" + System.currentTimeMillis() + ".jpg");
        try (OutputStream out = new FileOutputStream(f)) {
            if (!compressCurrent(out, Bitmap.CompressFormat.JPEG, 92))
                throw new Exception("wallpaper image nahi mili");
            out.flush();
        }
        return f;
    }

    private void shareWallpaper() {
        if (!guardBitmap()) return;
        io.execute(() -> {
            try {
                File f = writeCacheWallpaper();
                // SoraFileProvider authority: com.sora.browser.files
                Uri uri = SoraFileProvider.uriFor(f);
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    try {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("image/jpeg");
                        send.putExtra(Intent.EXTRA_STREAM, uri);
                        send.putExtra(Intent.EXTRA_SUBJECT, "Sora AI Wallpaper");
                        send.setClipData(ClipData.newUri(getContentResolver(),
                                "Sora Wallpaper", uri));
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(send, "Wallpaper share karo"));
                    } catch (Exception e) {
                        setWallStatus("Share nahi ho paya: " + friendly(e));
                    }
                });
            } catch (Exception e) {
                postWallStatus("Share nahi ho paya: " + friendly(e));
            }
        });
    }

    // ---------------------------------------------------------- PDF pickers

    private void pickImages() {
        if (pdfBusy) { toast("PDF abhi ban rahi hai, ruko"); return; }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_IMAGES);
        } catch (Exception e) {
            setPdfStatus("Image picker nahi khula: " + friendly(e));
        }
    }

    private void pickPdf() {
        if (pdfBusy) { toast("PDF abhi ban rahi hai, ruko"); return; }
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("application/pdf");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_PDF);
        } catch (Exception e) {
            setPdfStatus("PDF picker nahi khula: " + friendly(e));
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_IMAGES) {
            LinkedHashSet<Uri> picked = new LinkedHashSet<>();
            try {
                ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        Uri u = clip.getItemAt(i).getUri();
                        if (u != null) picked.add(u);
                    }
                }
                if (data.getData() != null) picked.add(data.getData());
            } catch (Exception ignored) {}
            if (picked.isEmpty()) {
                setPdfStatus("Koi image select nahi hui. Dobara Choose Images dabao.");
                return;
            }
            selectedImages.clear();
            boolean truncated = false;
            for (Uri u : picked) {
                if (selectedImages.size() >= MAX_IMAGES) { truncated = true; break; }
                selectedImages.add(u);
                takePersistable(u, data);
            }
            imagesInfo.setText(selectedImages.size() + " images select hui hain. "
                    + "Create PDF dabao, har image ek page banegi."
                    + (truncated ? " (Pehli " + MAX_IMAGES + " hi li gayi hain.)" : ""));
            setPdfStatus(selectedImages.size() + " images taiyaar hain. Create PDF dabao.");
            refreshPdfButtons();
        } else if (requestCode == REQ_PDF) {
            Uri u = data.getData();
            if (u == null) {
                setPdfStatus("Koi PDF select nahi hui. Dobara Choose PDF dabao.");
                return;
            }
            splitUri = u;
            splitName = null;
            splitPageCount = 0;
            takePersistable(u, data);
            splitInfo.setText("PDF select ho gayi, pages gin rahe hain...");
            setPdfStatus("PDF khul rahi hai, pages gin rahe hain...");
            refreshPdfButtons();
            probeSplitPdf(u);
        }
    }

    private void takePersistable(Uri uri, Intent data) {
        try {
            int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (flags != 0) getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (Exception ignored) {}
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = c.getString(idx);
                    if (name != null && !name.trim().isEmpty()) return name.trim();
                }
            }
        } catch (Exception ignored) {}
        try {
            String seg = uri.getLastPathSegment();
            if (seg != null && !seg.isEmpty()) return Uri.decode(seg);
        } catch (Exception ignored) {}
        return null;
    }

    private void probeSplitPdf(Uri uri) {
        io.execute(() -> {
            String name = queryDisplayName(uri);
            int pages = 0;
            String error = null;
            ParcelFileDescriptor pfd = null;
            PdfRenderer renderer = null;
            try {
                pfd = openPdfDescriptor(uri);
                renderer = new PdfRenderer(pfd);
                pages = renderer.getPageCount();
                if (pages <= 0) error = "Is PDF me koi page nahi hai.";
            } catch (Exception e) {
                error = "PDF khul nahi payi: " + friendly(e)
                        + " (password-protected ya kharab file ho sakti hai)";
            } finally {
                if (renderer != null) { try { renderer.close(); } catch (Exception ignored) {} }
                if (pfd != null) { try { pfd.close(); } catch (Exception ignored) {} }
            }
            final int pageCount = pages;
            final String err = error;
            final String docName = name;
            runOnUiThread(() -> {
                if (destroyed || splitUri == null || !splitUri.equals(uri)) return;
                if (docName != null) splitName = docName;
                splitPageCount = pageCount;
                splitInfo.setText(err != null
                        ? (splitName != null ? splitName + "\n" : "") + err
                        : splitInfoText());
                if (!pdfBusy) {
                    setPdfStatus(err != null ? err
                            : "PDF taiyaar hai — " + pageCount + " pages. "
                                    + "Page range likh ke Extract Pages dabao.");
                }
                refreshPdfButtons();
            });
        });
    }

    private ParcelFileDescriptor openPdfDescriptor(Uri uri) throws Exception {
        ParcelFileDescriptor pfd;
        if ("content".equals(uri.getScheme())) {
            pfd = getContentResolver().openFileDescriptor(uri, "r");
        } else {
            String path = uri.getPath();
            if (path == null) throw new Exception("PDF ka path nahi mila");
            pfd = ParcelFileDescriptor.open(new File(path),
                    ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (pfd == null) throw new Exception("PDF file khul nahi payi");
        return pfd;
    }

    // ------------------------------------------------------- Images to PDF

    private void imagesToPdf() {
        if (pdfBusy) { toast("PDF abhi ban rahi hai, ruko"); return; }
        if (selectedImages.isEmpty()) {
            toast("Pehle images choose karo");
            setPdfStatus("Pehle Choose Images se photos select karo, phir Create PDF dabao.");
            return;
        }
        final ArrayList<Uri> images = new ArrayList<>(selectedImages);
        pdfBusy = true;
        refreshPdfButtons();
        postPdfProgress("PDF ban rahi hai...", 0);

        io.execute(() -> {
            PdfDocument doc = new PdfDocument();
            File temp = null;
            int done = 0, skipped = 0;
            try {
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                for (int i = 0; i < images.size(); i++) {
                    if (destroyed) throw new Exception("kaam beech me band ho gaya");
                    postPdfProgress("Image " + (i + 1) + "/" + images.size()
                            + " PDF me add ho rahi hai...",
                            (int) (i * 100f / images.size()));
                    Bitmap bmp = decodeSampledUri(images.get(i), 2048);
                    if (bmp == null) { skipped++; continue; }
                    try {
                        boolean landscape = bmp.getWidth() > bmp.getHeight();
                        int pageW = landscape ? 842 : 595;  // A4 points
                        int pageH = landscape ? 595 : 842;
                        PdfDocument.Page page = doc.startPage(
                                new PdfDocument.PageInfo.Builder(pageW, pageH, done).create());
                        Canvas canvas = page.getCanvas();
                        canvas.drawColor(Color.WHITE);
                        float margin = 36f;
                        float availW = pageW - margin * 2;
                        float availH = pageH - margin * 2;
                        float scale = Math.min(availW / bmp.getWidth(),
                                availH / bmp.getHeight());
                        float dw = bmp.getWidth() * scale;
                        float dh = bmp.getHeight() * scale;
                        float left = (pageW - dw) / 2f;
                        float top = (pageH - dh) / 2f;
                        canvas.drawBitmap(bmp, null,
                                new RectF(left, top, left + dw, top + dh), paint);
                        doc.finishPage(page);
                        done++;
                    } finally {
                        if (!bmp.isRecycled()) bmp.recycle();
                    }
                }
                if (done == 0)
                    throw new Exception("koi bhi image padhi nahi ja saki — "
                            + "dusri images try karo");
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                        .format(new Date());
                String displayName = "Sora-Images-" + stamp + ".pdf";
                temp = tempPdfFile(displayName);
                try (OutputStream out = new FileOutputStream(temp)) {
                    doc.writeTo(out);
                    out.flush();
                }
                postPdfProgress("PDF save ho rahi hai (Downloads/Sora)...", 96);
                SavedPdf saved = savePdfToDownloads(temp, displayName);
                final int doneCount = done, skippedCount = skipped;
                finishPdfSuccess(saved, doneCount + " pages ki PDF ban gayi"
                        + (skippedCount > 0
                                ? " (" + skippedCount + " images padhi nahi gayi, chhod di)"
                                : "")
                        + ".");
            } catch (Exception | OutOfMemoryError e) {
                String msg = e instanceof Exception ? friendly((Exception) e)
                        : "memory kam pad gayi, kam images ek saath try karo";
                finishPdfFailure("Images to PDF fail ho gaya: " + msg);
            } finally {
                try { doc.close(); } catch (Exception ignored) {}
                if (temp != null) { try { temp.delete(); } catch (Exception ignored) {} }
            }
        });
    }

    /** Bounds pehle, phir sampled decode + EXIF rotation. Fail = null (skip). */
    private Bitmap decodeSampledUri(Uri uri, int maxDim) {
        Bitmap bmp = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim);
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return null;
            bmp = scaleDownIfNeeded(bmp, maxDim);
            return applyExifRotation(uri, bmp);
        } catch (Exception | OutOfMemoryError e) {
            if (bmp != null && !bmp.isRecycled()) {
                try { bmp.recycle(); } catch (Exception ignored) {}
            }
            return null;
        }
    }

    private Bitmap scaleDownIfNeeded(Bitmap bmp, int maxDim) {
        int max = Math.max(bmp.getWidth(), bmp.getHeight());
        if (max <= maxDim) return bmp;
        float scale = maxDim / (float) max;
        int w = Math.max(1, Math.round(bmp.getWidth() * scale));
        int h = Math.max(1, Math.round(bmp.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(bmp, w, h, true);
        if (scaled != bmp) bmp.recycle();
        return scaled;
    }

    private Bitmap applyExifRotation(Uri uri, Bitmap bmp) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return bmp;
            ExifInterface exif = new ExifInterface(in);
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90: matrix.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_180: matrix.postRotate(180); break;
                case ExifInterface.ORIENTATION_ROTATE_270: matrix.postRotate(270); break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.postScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE:
                    matrix.postRotate(90); matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_TRANSVERSE:
                    matrix.postRotate(270); matrix.postScale(-1, 1); break;
                default: return bmp;
            }
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0,
                    bmp.getWidth(), bmp.getHeight(), matrix, true);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        } catch (Exception | OutOfMemoryError e) {
            return bmp; // EXIF na mile to image jaisi hai waisi chalegi
        }
    }

    // ------------------------------------------------------ Split / Extract

    /** "1-5", "3", "1,3,5-7" -> zero-based page list, order waisa hi, duplicate ek baar.
     *  Galat input par Hinglish IllegalArgumentException. Bounds yahan check nahi
     *  hote (total pages background me pata chalte hain), sirf syntax. */
    private List<Integer> parsePageRange(String raw) {
        if (raw == null || raw.trim().isEmpty())
            throw new IllegalArgumentException(
                    "Page range likho, jaise 1-5 ya 1,3,5-7.");
        String cleaned = raw.replace('\u2013', '-').replace('\u2014', '-')
                .replaceAll("\\s+", "");
        LinkedHashSet<Integer> pages = new LinkedHashSet<>();
        for (String token : cleaned.split(",")) {
            if (token.isEmpty())
                throw new IllegalArgumentException(
                        "Range me khaali hissa hai. Jaise likho: 1-5 ya 1,3,5-7.");
            int dash = token.indexOf('-');
            try {
                if (dash < 0) {
                    int page = Integer.parseInt(token);
                    if (page < 1) throw new NumberFormatException("page 1 se shuru hota hai");
                    pages.add(page - 1);
                } else {
                    String a = token.substring(0, dash);
                    String b = token.substring(dash + 1);
                    if (a.isEmpty() || b.isEmpty() || b.contains("-"))
                        throw new NumberFormatException("range aadha hai");
                    int start = Integer.parseInt(a);
                    int end = Integer.parseInt(b);
                    if (start < 1 || end < 1)
                        throw new NumberFormatException("page 1 se shuru hota hai");
                    if (end < start)
                        throw new IllegalArgumentException("Range ulta hai (" + token
                                + "). Chhota page pehle likho, jaise "
                                + end + "-" + start + ".");
                    if (end - start + 1 > MAX_EXTRACT_PAGES)
                        throw new IllegalArgumentException("Ek baar me zyada se zyada "
                                + MAX_EXTRACT_PAGES + " pages nikaal sakte ho.");
                    for (int p = start; p <= end; p++) pages.add(p - 1);
                }
            } catch (NumberFormatException nfe) {
                throw new IllegalArgumentException("Range samajh nahi aaya: \"" + token
                        + "\". Sirf number, dash aur comma use karo, jaise 1-5 ya 1,3,5-7.");
            }
            if (pages.size() > MAX_EXTRACT_PAGES)
                throw new IllegalArgumentException("Ek baar me zyada se zyada "
                        + MAX_EXTRACT_PAGES + " pages nikaal sakte ho.");
        }
        if (pages.isEmpty())
            throw new IllegalArgumentException("Page range likho, jaise 1-5.");
        return new ArrayList<>(pages);
    }

    private void extractPdf() {
        if (pdfBusy) { toast("PDF abhi ban rahi hai, ruko"); return; }
        if (splitUri == null) {
            toast("Pehle PDF choose karo");
            setPdfStatus("Pehle Choose PDF se file select karo, phir page range likho.");
            return;
        }
        String rangeText = rangeEdit.getText() != null
                ? rangeEdit.getText().toString().trim() : "";
        final List<Integer> pages;
        try {
            pages = parsePageRange(rangeText);
        } catch (IllegalArgumentException e) {
            setPdfStatus(friendly(e));
            toast("Page range sahi likho");
            rangeEdit.requestFocus();
            return;
        }
        if (splitPageCount > 0) {
            for (int p : pages) {
                if (p >= splitPageCount) {
                    setPdfStatus("Is PDF me sirf " + splitPageCount + " pages hain, "
                            + "page " + (p + 1) + " nahi hai. Range "
                            + splitPageCount + " ke andar rakho.");
                    toast("Range PDF ke pages se bada hai");
                    return;
                }
            }
        }
        final Uri source = splitUri;
        final String sourceName = splitName;
        final String rangeLabel = rangeText.replaceAll("\\s+", "")
                .replace(',', '_').replaceAll("[^0-9A-Za-z_\\-]", "");
        pdfBusy = true;
        refreshPdfButtons();
        postPdfProgress("Pages nikaale ja rahe hain...", 0);

        io.execute(() -> {
            PdfDocument doc = new PdfDocument();
            File temp = null;
            ParcelFileDescriptor pfd = null;
            PdfRenderer renderer = null;
            try {
                pfd = openPdfDescriptor(source);
                renderer = new PdfRenderer(pfd);
                int total = renderer.getPageCount();
                if (total <= 0) throw new Exception("is PDF me koi page nahi hai");
                for (int p : pages) {
                    if (p >= total)
                        throw new Exception("is PDF me sirf " + total
                                + " pages hain, page " + (p + 1) + " nahi hai");
                }
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                int done = 0;
                for (int i = 0; i < pages.size(); i++) {
                    if (destroyed) throw new Exception("kaam beech me band ho gaya");
                    int pageIndex = pages.get(i);
                    postPdfProgress("Page " + (pageIndex + 1) + " nikaala ja raha hai ("
                            + (i + 1) + "/" + pages.size() + ")...",
                            (int) (i * 100f / pages.size()));
                    PdfRenderer.Page page = null;
                    Bitmap bmp = null;
                    try {
                        page = renderer.openPage(pageIndex);
                        int pageW = clamp(page.getWidth(), 72, 2000);
                        int pageH = clamp(page.getHeight(), 72, 2000);
                        int renderW = clamp(pageW * 2, 612, 1654);
                        int renderH = Math.max(1,
                                Math.round(renderW * (pageH / (float) pageW)));
                        if (renderH > 2339) {
                            renderH = 2339;
                            renderW = Math.max(1,
                                    Math.round(renderH * (pageW / (float) pageH)));
                        }
                        bmp = Bitmap.createBitmap(renderW, renderH,
                                Bitmap.Config.ARGB_8888);
                        bmp.eraseColor(Color.WHITE);
                        page.render(bmp, null, null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        PdfDocument.Page outPage = doc.startPage(
                                new PdfDocument.PageInfo.Builder(pageW, pageH, done).create());
                        Canvas canvas = outPage.getCanvas();
                        canvas.drawColor(Color.WHITE);
                        canvas.drawBitmap(bmp, null,
                                new RectF(0, 0, pageW, pageH), paint);
                        doc.finishPage(outPage);
                        done++;
                    } finally {
                        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                        if (page != null) { try { page.close(); } catch (Exception ignored) {} }
                    }
                }
                if (done == 0) throw new Exception("koi page nikaala nahi ja saka");
                String base = sourceName != null ? sourceName : queryDisplayName(source);
                if (base == null || base.trim().isEmpty()) base = "Sora-PDF";
                base = base.replaceAll("(?i)\\.pdf$", "");
                String displayName = sanitizeFileName(base)
                        + "-pages-" + (rangeLabel.isEmpty() ? "extract" : rangeLabel) + ".pdf";
                temp = tempPdfFile(displayName);
                try (OutputStream out = new FileOutputStream(temp)) {
                    doc.writeTo(out);
                    out.flush();
                }
                postPdfProgress("PDF save ho rahi hai (Downloads/Sora)...", 96);
                SavedPdf saved = savePdfToDownloads(temp, displayName);
                finishPdfSuccess(saved, done + " pages nikaal ke nayi PDF ban gayi.");
            } catch (Exception | OutOfMemoryError e) {
                String msg = e instanceof Exception ? friendly((Exception) e)
                        : "memory kam pad gayi, kam pages ek saath try karo";
                finishPdfFailure("Split / Extract fail ho gaya: " + msg);
            } finally {
                try { doc.close(); } catch (Exception ignored) {}
                if (renderer != null) { try { renderer.close(); } catch (Exception ignored) {} }
                if (pfd != null) { try { pfd.close(); } catch (Exception ignored) {} }
                if (temp != null) { try { temp.delete(); } catch (Exception ignored) {} }
            }
        });
    }

    private int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private String sanitizeFileName(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "-").trim();
        while (clean.startsWith(".") || clean.startsWith("-")) clean = clean.substring(1);
        if (clean.length() > 60) clean = clean.substring(0, 60).trim();
        return clean.isEmpty() ? "Sora-PDF" : clean;
    }

    // ------------------------------------------------------------ PDF save

    private static class SavedPdf {
        final String uri;       // content:// uri ya plain file path (reader dono leta hai)
        final String title;
        final String location;  // user ko dikhane ke liye
        SavedPdf(String uri, String title, String location) {
            this.uri = uri; this.title = title; this.location = location;
        }
    }

    private File tempPdfFile(String displayName) throws Exception {
        File dir = new File(getCacheDir(), "Sora");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, System.currentTimeMillis() + "-" + displayName);
    }

    /** API 29+: MediaStore Downloads/Sora. Usse purana, ya MediaStore fail:
     *  app external files Downloads/Sora (bina permission ke safe jagah). */
    private SavedPdf savePdfToDownloads(File temp, String displayName) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            Uri uri = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Sora");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                uri = getContentResolver().insert(
                        MediaStore.Downloads.getContentUri(
                                MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                if (uri == null) throw new Exception("MediaStore insert fail");
                try (InputStream in = new FileInputStream(temp);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("Downloads file khul nahi payi");
                    copyStream(in, out);
                    out.flush();
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
                return new SavedPdf(uri.toString(), displayName, "Downloads/Sora");
            } catch (Exception e) {
                if (uri != null) {
                    try { getContentResolver().delete(uri, null, null); }
                    catch (Exception ignored) {}
                }
                // Neeche app-folder fallback chalega.
            }
        }
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(getFilesDir(), "Downloads");
        File soraDir = new File(dir, "Sora");
        if (!soraDir.exists()) soraDir.mkdirs();
        File dest = uniqueFile(soraDir, displayName);
        try (InputStream in = new FileInputStream(temp);
             OutputStream out = new FileOutputStream(dest)) {
            copyStream(in, out);
            out.flush();
        }
        return new SavedPdf(dest.getAbsolutePath(), dest.getName(),
                "app folder Downloads/Sora");
    }

    private File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name.replaceAll("(?i)\\.pdf$", "");
        for (int i = 2; i < 1000; i++) {
            f = new File(dir, base + "-" + i + ".pdf");
            if (!f.exists()) return f;
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ".pdf");
    }

    private void copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private void finishPdfSuccess(SavedPdf saved, String headline) {
        runOnUiThread(() -> {
            pdfBusy = false;
            if (destroyed) return;
            lastPdfUri = saved.uri;
            lastPdfTitle = saved.title;
            if (pdfProgress != null) {
                pdfProgress.setProgress(100);
                pdfProgress.setVisibility(View.GONE);
            }
            setPdfStatus(headline + "\nSave ho gayi: " + saved.location
                    + " / " + saved.title + "\nSora PDF Reader me khul rahi hai...");
            if (openLastBtn != null) openLastBtn.setVisibility(View.VISIBLE);
            refreshPdfButtons();
            haptic(pdfStatus);
            openInReader(saved.uri, saved.title);
        });
    }

    private void finishPdfFailure(String msg) {
        runOnUiThread(() -> {
            pdfBusy = false;
            if (destroyed) return;
            if (pdfProgress != null) pdfProgress.setVisibility(View.GONE);
            setPdfStatus(msg);
            refreshPdfButtons();
        });
    }

    /** SoraPdfReaderActivity extras: "uri" (String) + "title" (String). */
    private void openInReader(String uri, String title) {
        try {
            Intent i = new Intent(this, SoraPdfReaderActivity.class);
            i.putExtra("uri", uri);
            i.putExtra("title", title != null ? title : "PDF");
            startActivity(i);
        } catch (Exception e) {
            setPdfStatus("PDF save ho gayi hai, par reader nahi khula: " + friendly(e)
                    + "\nOpen Last PDF button se dobara try karo.");
            if (openLastBtn != null) openLastBtn.setVisibility(View.VISIBLE);
        }
    }
}
