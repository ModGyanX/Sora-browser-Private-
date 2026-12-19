package com.sora.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Deque;

/** v9 Screenshot Editor: crop / highlight / pen / blur(pixelate) / text / undo,
 *  Save Gallery (Pictures/Sora) + Share. Bitmap RGB565 source se aata hai. */
public class SoraShotEditorActivity extends Activity {
    private Bitmap bmp;
    private EditorView editor;
    private String tool = "pen";
    private final Deque<Bitmap> undoStack = new ArrayDeque<>();
    private TextView toolLabel;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        getWindow().setDecorFitsSystemWindows(false);
        String path = getIntent() != null ? getIntent().getStringExtra("path") : null;
        if (path != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            bmp = BitmapFactory.decodeFile(path, o);
        }
        if (bmp == null) { toast("Screenshot nahi mila"); finish(); return; }
        if (bmp.getConfig() != Bitmap.Config.ARGB_8888)
            bmp = bmp.copy(Bitmap.Config.ARGB_8888, true);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF05070D);
        editor = new EditorView();
        root.addView(editor, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(40), dp(14), dp(8));
        TextView title = tv("Screenshot Editor", 17, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(title);
        top.addView(chip("Undo", v -> undo()));
        top.addView(chip("Save", v -> saveGallery()));
        top.addView(chip("Share", v -> shareShot()));
        top.addView(chip("Close", v -> finish()));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2);
        tlp.gravity = Gravity.TOP;
        root.addView(top, tlp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(26));
        toolLabel = tv("Pen — screen pe draw karo", 12, false);
        toolLabel.setTextColor(0xFF67E8F9);
        bottom.addView(toolLabel);
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), dp(24), 0);
        String[][] tools = {{"pen", "Pen"}, {"highlight", "Highlight"}, {"blur", "Blur"},
                {"crop", "Crop"}, {"text", "Text"}};
        for (String[] t : tools) {
            TextView c = chip(t[1], v -> setTool(t[0], t[1]));
            row.addView(c);
        }
        hsv.addView(row);
        bottom.addView(hsv);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);
        setContentView(root);
    }

    private TextView tv(String s, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(0xFFFFFFFF); t.setTextSize(sp);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
    private TextView chip(String label, View.OnClickListener click) {
        TextView c = tv(label, 13, true);
        c.setGravity(Gravity.CENTER);
        c.setBackgroundResource(R.drawable.bg_glass_pill_button);
        c.setPadding(dp(14), dp(9), dp(14), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        c.setLayoutParams(lp);
        c.setOnClickListener(v -> {
            try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); } catch (Exception ignored) {}
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
            click.onClick(v);
        });
        return c;
    }
    private void setTool(String t, String label) {
        tool = t;
        String hint = t.equals("crop") ? "Crop — hisse pe drag karke box banao, chhodo to crop"
                : t.equals("blur") ? "Blur — chhupane wale hisse pe drag karo"
                : t.equals("highlight") ? "Highlight — text ke upar drag karo"
                : t.equals("text") ? "Text — jahan likhna hai wahan tap karo"
                : "Pen — screen pe draw karo";
        toolLabel.setText(hint);
    }
    private void pushUndo() {
        try {
            if (undoStack.size() >= 8) {
                Bitmap old = undoStack.removeLast();
                if (old != null && !old.isRecycled()) old.recycle();
            }
            undoStack.push(bmp.copy(Bitmap.Config.ARGB_8888, false));
        } catch (Exception ignored) {}
    }
    private void undo() {
        if (undoStack.isEmpty()) { toast("Undo karne ko kuch nahi"); return; }
        Bitmap prev = undoStack.pop();
        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
        bmp = prev;
        editor.invalidate();
        toast("Undo ho gaya");
    }

    private File writeTemp() throws Exception {
        File dir = new File(getCacheDir(), "Sora");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, "sora-shot-" + System.currentTimeMillis() + ".png");
        try (FileOutputStream out = new FileOutputStream(f)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return f;
    }
    private void saveGallery() {
        new Thread(() -> {
            try {
                String name = "Sora-Shot-" + System.currentTimeMillis() + ".png";
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Sora");
                    v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                    if (uri == null) throw new Exception("insert fail");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                } else {
                    File f = writeTemp();
                    MediaStore.Images.Media.insertImage(getContentResolver(),
                            f.getAbsolutePath(), name, "Sora Browser screenshot");
                }
                runOnUiThread(() -> toast("Gallery me save ho gaya (Pictures/Sora)"));
            } catch (Exception e) {
                runOnUiThread(() -> toast("Save nahi hua"));
            }
        }).start();
    }
    private void shareShot() {
        try {
            File f = writeTemp();
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(Intent.EXTRA_STREAM, SoraFileProvider.uriFor(f));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Screenshot share karo"));
        } catch (Exception e) { toast("Share nahi hua"); }
    }

    private class EditorView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();
        private float scale = 1f, offX, offY;
        private float downX, downY, curX, curY;
        private boolean dragging;
        private Path livePath;

        EditorView() { super(SoraShotEditorActivity.this); }

        private void computeFit() {
            if (bmp == null || getWidth() == 0) return;
            float availH = getHeight() - dp(190);
            scale = Math.min(getWidth() / (float) bmp.getWidth(), availH / (float) bmp.getHeight());
            float w = bmp.getWidth() * scale, h = bmp.getHeight() * scale;
            offX = (getWidth() - w) / 2f;
            offY = dp(96) + (availH - h) / 2f;
            dst.set(offX, offY, offX + w, offY + h);
        }
        private float toBmpX(float x) { return (x - offX) / scale; }
        private float toBmpY(float y) { return (y - offY) / scale; }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (bmp == null || bmp.isRecycled()) return;
            computeFit();
            paint.setAlpha(255);
            c.drawBitmap(bmp, null, dst, paint);
            if (dragging && (tool.equals("crop") || tool.equals("blur"))) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setColor(tool.equals("crop") ? 0xFF67E8F9 : 0xFFFFD54F);
                c.drawRect(Math.min(downX, curX), Math.min(downY, curY),
                        Math.max(downX, curX), Math.max(downY, curY), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (dragging && livePath != null && (tool.equals("pen") || tool.equals("highlight"))) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                if (tool.equals("highlight")) {
                    paint.setStrokeWidth(dp(22)); paint.setColor(0x66FFEB3B);
                } else {
                    paint.setStrokeWidth(dp(4)); paint.setColor(0xFFFF3366);
                }
                c.drawPath(livePath, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            try {
                float x = e.getX(), y = e.getY();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = curX = x; downY = curY = y; dragging = true;
                        livePath = new Path(); livePath.moveTo(x, y);
                        if (tool.equals("text")) { dragging = false; askText(x, y); }
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        curX = x; curY = y;
                        if (livePath != null) livePath.lineTo(x, y);
                        invalidate();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (!dragging) return true;
                        dragging = false;
                        applyGesture(x, y);
                        livePath = null;
                        invalidate();
                        return true;
                }
            } catch (Exception ignored) {}
            return true;
        }

        private void applyGesture(float upX, float upY) {
            if (bmp == null) return;
            computeFit();
            if (tool.equals("pen") || tool.equals("highlight")) {
                if (livePath == null) return;
                pushUndo();
                Canvas c = new Canvas(bmp);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
                if (tool.equals("highlight")) {
                    p.setStrokeWidth(dp(22) / scale); p.setColor(0x66FFEB3B);
                } else {
                    p.setStrokeWidth(Math.max(2f, dp(4) / scale)); p.setColor(0xFFFF3366);
                }
                Path bp = new Path(livePath);
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setTranslate(-offX, -offY); m.postScale(1f / scale, 1f / scale);
                bp.transform(m);
                c.drawPath(bp, p);
                return;
            }
            int x1 = clamp((int) toBmpX(Math.min(downX, upX)), 0, bmp.getWidth());
            int y1 = clamp((int) toBmpY(Math.min(downY, upY)), 0, bmp.getHeight());
            int x2 = clamp((int) toBmpX(Math.max(downX, upX)), 0, bmp.getWidth());
            int y2 = clamp((int) toBmpY(Math.max(downY, upY)), 0, bmp.getHeight());
            if (x2 - x1 < 12 || y2 - y1 < 12) return;
            if (tool.equals("crop")) {
                pushUndo();
                Bitmap cropped = Bitmap.createBitmap(bmp, x1, y1, x2 - x1, y2 - y1)
                        .copy(Bitmap.Config.ARGB_8888, true);
                if (!bmp.isRecycled()) bmp.recycle();
                bmp = cropped;
                toast("Crop ho gaya");
            } else if (tool.equals("blur")) {
                pushUndo();
                pixelate(x1, y1, x2, y2);
                toast("Blur lag gaya");
            }
        }
        private int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

        private void pixelate(int x1, int y1, int x2, int y2) {
            int block = Math.max(10, (x2 - x1) / 14);
            Canvas c = new Canvas(bmp);
            Paint p = new Paint();
            for (int yy = y1; yy < y2; yy += block) {
                for (int xx = x1; xx < x2; xx += block) {
                    int cx = Math.min(bmp.getWidth() - 1, xx + block / 2);
                    int cy = Math.min(bmp.getHeight() - 1, yy + block / 2);
                    p.setColor(bmp.getPixel(cx, cy));
                    c.drawRect(new Rect(xx, yy, Math.min(x2, xx + block), Math.min(y2, yy + block)), p);
                }
            }
        }

        private void askText(float x, float y) {
            computeFit();
            final float bx = toBmpX(x), by = toBmpY(y);
            EditText input = new EditText(SoraShotEditorActivity.this);
            input.setHint("Text likho");
            new AlertDialog.Builder(SoraShotEditorActivity.this)
                    .setTitle("Text add karo")
                    .setView(input)
                    .setPositiveButton("Lagao", (d, w) -> {
                        String s = input.getText().toString().trim();
                        if (s.isEmpty() || bmp == null) return;
                        pushUndo();
                        Canvas c = new Canvas(bmp);
                        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                        float size = Math.max(28f, bmp.getWidth() / 18f);
                        p.setTextSize(size);
                        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                        p.setColor(0xFFFFFFFF);
                        p.setShadowLayer(6f, 2f, 2f, 0xCC000000);
                        c.drawText(s, Math.max(4, bx), Math.max(size, by), p);
                        invalidate();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try {
            while (!undoStack.isEmpty()) {
                Bitmap b = undoStack.pop();
                if (b != null && !b.isRecycled()) b.recycle();
            }
        } catch (Exception ignored) {}
    }
}
