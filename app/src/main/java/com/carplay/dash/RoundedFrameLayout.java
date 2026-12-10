package com.carplay.dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** يرسم أقنعة سوداء على الزوايا فوق المحتوى ليظهر بزوايا دائرية (18dp) بدون API 21. */
public class RoundedFrameLayout extends FrameLayout {

    private final Path mask = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private int maskColor = Color.BLACK;

    public RoundedFrameLayout(Context c) {
        this(c, null);
    }

    public RoundedFrameLayout(Context c, AttributeSet a) {
        super(c, a);
        radius = 18f * c.getResources().getDisplayMetrics().density;
        paint.setColor(maskColor);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setMaskColor(int color) {
        maskColor = color;
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        mask.reset();
        mask.setFillType(Path.FillType.EVEN_ODD);
        mask.addRect(0, 0, w, h, Path.Direction.CW);
        mask.addRoundRect(new RectF(0, 0, w, h), radius, radius, Path.Direction.CW);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        canvas.drawPath(mask, paint);
    }
}
