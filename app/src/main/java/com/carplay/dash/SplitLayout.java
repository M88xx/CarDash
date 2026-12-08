package com.carplay.dash;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * نافذتان يفصلهما مقبض يُسحب لتغيير المقاس.
 * الأبناء بالترتيب: النافذة الأولى، المقبض، النافذة الثانية.
 * التبديل وتغيير المقاس لا ينقلان الـ WebView من مكانها، فلا يُعاد تحميل الصفحات.
 */
public class SplitLayout extends ViewGroup {

    public static final int BOTH = 0, ONLY_FIRST = 1, ONLY_SECOND = 2;

    public interface Listener {
        void onRatioChanged(float ratio);
    }

    private final float d;
    private boolean vertical;
    private boolean swapped;
    private int shown = BOTH;
    private float ratio = 0.62f;
    private Listener listener;

    public SplitLayout(Context c) {
        this(c, null);
    }

    public SplitLayout(Context c, AttributeSet a) {
        super(c, a);
        d = c.getResources().getDisplayMetrics().density;
    }

    /** vertical = الأولى فوق الثانية (والثانية يمكن إخفاؤها بالسحب للأسفل). */
    public void setVertical(boolean v) {
        vertical = v;
        requestLayout();
    }

    public void setRatio(float r) {
        ratio = r;
        requestLayout();
    }

    public void setSwapped(boolean s) {
        swapped = s;
        requestLayout();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setShown(int s) {
        shown = s;
        getChildAt(0).setVisibility(s == ONLY_SECOND ? INVISIBLE : VISIBLE);
        getChildAt(1).setVisibility(s == BOTH ? VISIBLE : GONE);
        getChildAt(2).setVisibility(s == ONLY_FIRST ? INVISIBLE : VISIBLE);
        requestLayout();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        getChildAt(1).setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        drag(e);
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        if (listener != null) listener.onRatioChanged(ratio);
                        break;
                }
                return true;
            }
        });
    }

    private int handleSize() {
        return (int) (18 * d + 0.5f);
    }

    private void drag(MotionEvent e) {
        int[] loc = new int[2];
        getLocationOnScreen(loc);
        float pos = vertical ? e.getRawY() - loc[1] - getPaddingTop()
                : e.getRawX() - loc[0] - getPaddingLeft();
        int total = vertical ? getHeight() - getPaddingTop() - getPaddingBottom()
                : getWidth() - getPaddingLeft() - getPaddingRight();
        int free = total - handleSize();
        if (free <= 0) return;
        float lead = (pos - handleSize() / 2f) / free;
        float r = swapped ? 1 - lead : lead;
        ratio = Math.max(0.25f, Math.min(vertical ? 1f : 0.75f, r));
        requestLayout();
    }

    /** مقاس النافذة الأولى على محور التقسيم. */
    private int firstSize(int free) {
        int first = Math.round(free * ratio);
        if (vertical) {
            // أزرار الاختصارات: إما بمقاس مريح أو مخفية تماماً
            int min = (int) (130 * d);
            int second = free - first;
            if (second < min / 2) return free;
            if (second < min) return Math.max(0, free - min);
        }
        return first;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, h);

        int cw = Math.max(0, w - getPaddingLeft() - getPaddingRight());
        int ch = Math.max(0, h - getPaddingTop() - getPaddingBottom());
        int total = vertical ? ch : cw;
        int first, second, handle = 0;
        if (shown == ONLY_FIRST) {
            first = total;
            second = 1; // تبقى موجودة بحجم 1px حتى لا يتوقف الصوت
        } else if (shown == ONLY_SECOND) {
            first = 1;
            second = total;
        } else {
            handle = handleSize();
            int free = Math.max(0, total - handle);
            first = firstSize(free);
            second = free - first;
        }
        measure(getChildAt(0), first, cw, ch);
        measure(getChildAt(1), handle, cw, ch);
        measure(getChildAt(2), second, cw, ch);
    }

    private void measure(View v, int along, int cw, int ch) {
        v.measure(MeasureSpec.makeMeasureSpec(vertical ? cw : along, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(vertical ? along : ch, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int[] order = swapped ? new int[]{2, 1, 0} : new int[]{0, 1, 2};
        int pos = vertical ? getPaddingTop() : getPaddingLeft();
        for (int i : order) {
            View v = getChildAt(i);
            int cw = v.getMeasuredWidth(), ch = v.getMeasuredHeight();
            int x = vertical ? getPaddingLeft() : pos;
            int y = vertical ? pos : getPaddingTop();
            v.layout(x, y, x + cw, y + ch);
            boolean hidden = (i == 0 && shown == ONLY_SECOND) || (i == 2 && shown == ONLY_FIRST);
            if (!hidden) pos += vertical ? ch : cw;
        }
    }
}
