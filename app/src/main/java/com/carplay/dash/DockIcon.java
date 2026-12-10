package com.carplay.dash;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

public class DockIcon extends View {

    public static final int DASHBOARD = 0, MAPS = 1, YOUTUBE = 2, SETTINGS = 3, BROWSER = 4,
            STANDBY = 5;

    private int type = DASHBOARD;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final float d;

    public DockIcon(Context c) {
        this(c, null);
    }

    public DockIcon(Context c, AttributeSet a) {
        super(c, a);
        d = c.getResources().getDisplayMetrics().density;
        setBackgroundResource(R.drawable.dock_btn_bg);
        setClickable(true);
    }

    public void setIconType(int t) {
        type = t;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        p.setStyle(Paint.Style.FILL);
        boolean day = ThemeManager.getMode(getContext()) == ThemeManager.DAY;
        p.setShader(new LinearGradient(0f, cy - 13 * d, 0f, cy + 13 * d,
                day ? new int[]{0xFF334155, 0xFF0F172A}
                        : new int[]{0xFFFFFFFF, 0xFFD5DCE8},
                null, Shader.TileMode.CLAMP));
        p.setShadowLayer(3 * d, 0f, 1.5f * d, 0x66000000);

        switch (type) {
            case DASHBOARD: {
                float x0 = cx - 12 * d, x1 = cx + 12 * d, y0 = cy - 9 * d, y1 = cy + 9 * d;
                r.set(x0, y0, x0 + 14 * d, y1);
                cv.drawRoundRect(r, 3 * d, 3 * d, p);
                r.set(x0 + 16 * d, y0, x1, cy - 1 * d);
                cv.drawRoundRect(r, 3 * d, 3 * d, p);
                r.set(x0 + 16 * d, cy + 1 * d, x1, y1);
                cv.drawRoundRect(r, 3 * d, 3 * d, p);
                break;
            }
            case MAPS: {
                path.reset();
                path.moveTo(cx, cy - 12 * d);
                path.lineTo(cx + 9 * d, cy + 11 * d);
                path.lineTo(cx, cy + 6 * d);
                path.lineTo(cx - 9 * d, cy + 10 * d);
                path.close();
                cv.drawPath(path, p);
                break;
            }
            case YOUTUBE: {
                r.set(cx - 14 * d, cy - 10 * d, cx + 14 * d, cy + 10 * d);
                cv.drawRoundRect(r, 6 * d, 6 * d, p);
                p.setShader(null);
                p.clearShadowLayer();
                p.setColor(day ? Color.WHITE : 0xFF2C2C2E);
                path.reset();
                path.moveTo(cx - 4 * d, cy - 5 * d);
                path.lineTo(cx - 4 * d, cy + 5 * d);
                path.lineTo(cx + 6 * d, cy);
                path.close();
                cv.drawPath(path, p);
                break;
            }
            case BROWSER: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * d);
                cv.drawCircle(cx, cy, 11 * d, p);
                r.set(cx - 5 * d, cy - 11 * d, cx + 5 * d, cy + 11 * d);
                cv.drawOval(r, p);
                cv.drawLine(cx - 11 * d, cy, cx + 11 * d, cy, p);
                break;
            }
            case SETTINGS: {
                float[] knobs = {-4, 5, -1};
                for (int i = 0; i < 3; i++) {
                    float y = cy + (i - 1) * 8 * d;
                    r.set(cx - 12 * d, y - 1 * d, cx + 12 * d, y + 1 * d);
                    cv.drawRoundRect(r, d, d, p);
                    cv.drawCircle(cx + knobs[i] * d, y, 3.5f * d, p);
                }
                break;
            }
            case STANDBY: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.4f * d);
                r.set(cx - 11 * d, cy - 11 * d, cx + 11 * d, cy + 11 * d);
                cv.drawArc(r, -45, 270, false, p);
                cv.drawLine(cx, cy - 14 * d, cx, cy - 2 * d, p);
                break;
            }
        }
    }
}
