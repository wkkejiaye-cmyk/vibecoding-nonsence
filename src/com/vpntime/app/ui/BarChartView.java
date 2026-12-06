package com.vpntime.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import com.vpntime.app.R;
import com.vpntime.app.util.Formats;

/** Minimal seven-day bar chart, drawn without any chart library. */
public final class BarChartView extends View {

    private static final long MIN_SCALE_MS = 30L * 60 * 1000;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint todayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelTodayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private long[] values = new long[7];
    private String[] labels = new String[]{"", "", "", "", "", "", ""};

    public BarChartView(Context context) {
        this(context, null);
    }

    public BarChartView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public BarChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        int accent = context.getColor(R.color.accent);
        int teal = context.getColor(R.color.accent_teal);
        int muted = context.getColor(R.color.text_muted);
        int dim = context.getColor(R.color.text_dim);

        barPaint.setColor(0x6634D399);
        todayPaint.setShader(new LinearGradient(0, 0, 0, 1, accent, teal, Shader.TileMode.CLAMP));
        linePaint.setColor(context.getColor(R.color.stroke));
        linePaint.setStrokeWidth(UiKit.dp(context, 1));
        valuePaint.setColor(muted);
        valuePaint.setTextSize(UiKit.dp(context, 8.5f));
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labelPaint.setColor(dim);
        labelPaint.setTextSize(UiKit.dp(context, 9f));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelTodayPaint.setColor(accent);
        labelTodayPaint.setTextSize(UiKit.dp(context, 9f));
        labelTodayPaint.setTextAlign(Paint.Align.CENTER);
        labelTodayPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    public void setData(long[] values, String[] labels) {
        this.values = values == null || values.length < 7 ? new long[7] : values;
        this.labels = labels == null || labels.length < 7
                ? new String[]{"", "", "", "", "", "", ""} : labels;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float left = UiKit.dp(getContext(), 4);
        float right = w - UiKit.dp(getContext(), 4);
        float top = UiKit.dp(getContext(), 28);
        float bottom = h - UiKit.dp(getContext(), 28);
        float chartH = bottom - top;
        if (chartH <= 0) return;

        long max = 0;
        for (long v : values) max = Math.max(max, v);
        max = Math.max(max, MIN_SCALE_MS);
        long step = 30L * 60 * 1000;
        max = ((max + step - 1) / step) * step;

        canvas.drawLine(left, bottom, right, bottom, linePaint);

        float slot = (right - left) / 7f;
        float barW = Math.min(UiKit.dp(getContext(), 24), slot * 0.52f);
        float radius = Math.min(UiKit.dp(getContext(), 5), barW / 2f);

        for (int i = 0; i < 7; i++) {
            float cx = left + slot * (i + 0.5f);
            long value = values[i];
            boolean today = i == 6;
            float valueH = (float) ((double) value / (double) max * chartH);
            if (value > 0 && valueH < UiKit.dp(getContext(), 3)) valueH = UiKit.dp(getContext(), 3);

            if (value > 0) {
                float barTop = bottom - valueH;
                rect.set(cx - barW / 2f, barTop, cx + barW / 2f, bottom);
                Paint p = today ? todayPaint : barPaint;
                if (today) {
                    todayPaint.setShader(new LinearGradient(0, barTop, 0, bottom,
                            0xFF4ADE80, 0xFF0D9488, Shader.TileMode.CLAMP));
                }
                canvas.drawRoundRect(rect, radius, radius, p);

                String v = Formats.compactShort(value);
                canvas.drawText(v, cx, Math.max(UiKit.dp(getContext(), 10), barTop - UiKit.dp(getContext(), 5)),
                        valuePaint);
            }

            String label = labels[i] == null ? "" : labels[i];
            canvas.drawText(label, cx, h - UiKit.dp(getContext(), 7),
                    today ? labelTodayPaint : labelPaint);
        }
    }
}
