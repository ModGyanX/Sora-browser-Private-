package com.sora.browser;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Real frosted-glass backdrop approximation for plain Views.
 *
 * Android has no public backdrop-blur API for individual Views
 * (RenderEffect blurs a view's own content, not what is behind it).
 * So MainActivity periodically captures a heavily downscaled snapshot
 * of the live background (TextureView.getBitmap / wallpaper draw),
 * and this view draws that soft snapshot clipped to the exact bounds
 * of each registered glass container, underneath the container's
 * smoked translucent fill. The downscale+upscale is the blur.
 */
public class GlassBackdropView extends View {
    static class Target {
        final View view; final float radiusPx;
        Target(View v, float r) { view = v; radiusPx = r; }
    }

    private final List<Target> targets = new ArrayList<>();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Path clipPath = new Path();
    private final RectF rect = new RectF();
    private final Rect dest = new Rect();
    private final int[] ownLoc = new int[2];
    private final int[] loc = new int[2];
    private Bitmap snapshot;

    public GlassBackdropView(Context c) { super(c); init(); }
    public GlassBackdropView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void register(View view, float radiusPx) {
        if (view == null) return;
        targets.add(new Target(view, radiusPx));
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> invalidate());
    }

    public void setSnapshot(Bitmap bmp) {
        if (snapshot != null && snapshot != bmp && !snapshot.isRecycled()) snapshot.recycle();
        snapshot = bmp;
        invalidate();
    }

    public void clearSnapshot() { setSnapshot(null); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (snapshot == null || snapshot.isRecycled() || getWidth() == 0) return;
        getLocationOnScreen(ownLoc);
        dest.set(0, 0, getWidth(), getHeight());
        for (Target t : targets) {
            View v = t.view;
            if (!v.isShown() || v.getWidth() == 0 || v.getHeight() == 0) continue;
            // Effective alpha: parent fade ho to patch bhi gayab (ghost pill fix)
            float eff = 1f;
            for (View a = v; a != null; a = a.getParent() instanceof View ? (View) a.getParent() : null) {
                eff *= a.getAlpha();
                if (a == this) break;
            }
            if (eff < 0.05f) continue;
            paint.setAlpha((int) (eff * 255));
            v.getLocationOnScreen(loc);
            float left = loc[0] - ownLoc[0] + v.getTranslationX(), top = loc[1] - ownLoc[1] + v.getTranslationY();
            rect.set(left, top, left + v.getWidth(), top + v.getHeight());
            if (!RectF.intersects(rect, new RectF(dest))) continue;
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(rect, t.radiusPx, t.radiusPx, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.drawBitmap(snapshot, null, dest, paint);
            canvas.restore();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (snapshot != null && !snapshot.isRecycled()) snapshot.recycle();
        snapshot = null;
        super.onDetachedFromWindow();
    }
}
