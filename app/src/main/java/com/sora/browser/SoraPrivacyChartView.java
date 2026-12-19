package com.sora.browser;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Privacy stats ka glass-dark animated bar chart (programmatic, koi lib nahi).
 *
 * Usage:
 *     SoraPrivacyChartView chart = new SoraPrivacyChartView(this);
 *     chart.setData(SoraPrivacyChartView.DEFAULT_LABELS,
 *                   SoraPrivacyStats.get(this).snapshot().chartValues(false),
 *                   SoraPrivacyChartView.DEFAULT_COLORS);
 *     parent.addView(chart, new LinearLayout.LayoutParams(-1, dp(190)));
 */
public class SoraPrivacyChartView extends View {

    public static final String[] DEFAULT_LABELS =
            {"Ads", "Trackers", "Cookies", "HTTPS", "Fingerprint"};
    public static final int[] DEFAULT_COLORS =
            {0xFFF43F5E, 0xFFA855F7, 0xFFF59E0B, 0xFF22D3EE, 0xFF34D399};

    private static final int TRACK = 0x1AFFFFFF;
    private static final int TEXT = 0xFFF2F5FA;
    private static final int MUTED = 0xFF9AA7BD;

    private String[] labels = DEFAULT_LABELS;
    private long[] values = new long[DEFAULT_LABELS.length];
    private int[] colors = DEFAULT_COLORS;
    private float progress = 0f;
    private ValueAnimator animator;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public SoraPrivacyChartView(Context ctx) {
        super(ctx);
        setBackgroundColor(0x00000000);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    /** Data set karo — bars 700ms me animate hoke badhengi. */
    public void setData(String[] labels, long[] values, int[] colors) {
        if (labels != null && labels.length > 0) this.labels = labels;
        if (values != null && values.length > 0) this.values = values;
        if (colors != null && colors.length > 0) this.colors = colors;
        animateIn();
    }

    public void animateIn() {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(700);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int h = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(hSpec) : (int) dp(190);
        setMeasuredDimension(MeasureSpec.getSize(wSpec), h);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = Math.min(labels.length, values.length);
        if (n == 0) return;

        long max = 0;
        for (int i = 0; i < n; i++) max = Math.max(max, values[i]);

        float padX = dp(10);
        float topPad = dp(26);          // value label ki jagah
        float bottomPad = dp(30);       // category label ki jagah
        float chartH = getHeight() - topPad - bottomPad;
        float slotW = (getWidth() - padX * 2) / n;
        float barW = Math.min(dp(38), slotW * 0.52f);
        float radius = barW / 2f;

        for (int i = 0; i < n; i++) {
            float cx = padX + slotW * i + slotW / 2f;
            float frac = max <= 0 ? 0f : (float) values[i] / (float) max;
            float barH = Math.max(dp(6), chartH * frac * progress);
            float bottom = topPad + chartH;
            float top = bottom - barH;
            int color = colors[i % colors.length];

            // Track (glass)
            barPaint.setColor(TRACK);
            rect.set(cx - barW / 2f, topPad, cx + barW / 2f, bottom);
            canvas.drawRoundRect(rect, radius, radius, barPaint);

            // Filled bar
            if (values[i] > 0) {
                barPaint.setColor(color);
                rect.set(cx - barW / 2f, top, cx + barW / 2f, bottom);
                canvas.drawRoundRect(rect, radius, radius, barPaint);
            }

            // Value on top
            textPaint.setColor(TEXT);
            textPaint.setTextSize(dp(12));
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(SoraPrivacyStats.compact(values[i]), cx, top - dp(8), textPaint);

            // Label below
            textPaint.setColor(MUTED);
            textPaint.setTextSize(dp(11));
            textPaint.setTypeface(Typeface.DEFAULT);
            canvas.drawText(labels[i], cx, bottom + dp(20), textPaint);
        }
    }
}
