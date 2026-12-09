package com.carplay.dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

/** عداد سرعة دائري خفيف مخصص لشاشة التوقف. */
public class SpeedometerView extends View {
    private static final float MAX_SPEED = 180f;
    private final float density;
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private float speed;

    public SpeedometerView(Context context) {
        this(context, null);
    }

    public SpeedometerView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Fonts.bold(context));
        unitPaint.setTextAlign(Paint.Align.CENTER);
        unitPaint.setTypeface(Fonts.medium(context));
    }

    public void setSpeed(float kmh) {
        speed = Math.max(0f, Math.min(MAX_SPEED, kmh));
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) * 0.38f;
        arc.set(cx - radius, cy - radius, cx + radius, cy + radius);

        arcPaint.setStrokeWidth(13 * density);
        arcPaint.setColor(0x33FFFFFF);
        canvas.drawArc(arc, 135, 270, false, arcPaint);

        float sweep = 270f * speed / MAX_SPEED;
        if (sweep > 0.5f) {
            int accent = ThemeManager.accentColor(getContext());
            arcPaint.setStrokeWidth(13 * density);
            arcPaint.setShader(new SweepGradient(cx, cy,
                    new int[]{accent, 0xFF30D158, 0xFFF59E0B, accent}, null));
            canvas.drawArc(arc, 135, sweep, false, arcPaint);
            arcPaint.setShader(null);
        }

        tickPaint.setStrokeWidth(2 * density);
        for (int value = 0; value <= MAX_SPEED; value += 10) {
            double angle = Math.toRadians(135d + 270d * value / MAX_SPEED);
            boolean major = value % 30 == 0;
            float outer = radius + 17 * density;
            float inner = outer - (major ? 12 : 6) * density;
            tickPaint.setColor(major ? 0xDDFFFFFF : 0x66FFFFFF);
            canvas.drawLine(cx + (float) Math.cos(angle) * inner,
                    cy + (float) Math.sin(angle) * inner,
                    cx + (float) Math.cos(angle) * outer,
                    cy + (float) Math.sin(angle) * outer, tickPaint);
        }

        textPaint.setTextSize(Math.min(getWidth(), getHeight()) * 0.23f);
        textPaint.setColor(0xFFF8FAFC);
        textPaint.setShadowLayer(5 * density, 0, 2 * density, 0x88000000);
        canvas.drawText(String.valueOf(Math.round(speed)), cx, cy + 8 * density, textPaint);
        unitPaint.setTextSize(14 * density);
        unitPaint.setColor(0xFFC7D2E5);
        canvas.drawText("كم/س", cx, cy + 32 * density, unitPaint);
    }
}
