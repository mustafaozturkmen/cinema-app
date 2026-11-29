package edu.boun.cinema.app.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Wraps children onto new lines (flex-wrap), optionally centring each line. */
public final class FlowLayout extends ViewGroup {
    private int hGap, vGap;
    private boolean centre;

    public FlowLayout(Context c) {
        this(c, null);
    }

    public FlowLayout(Context c, AttributeSet a) {
        super(c, a);
        hGap = vGap = Ui.dp(c, 8);
    }

    public void setGaps(int h, int v) {
        hGap = h;
        vGap = v;
        requestLayout();
    }

    public void setCentre(boolean c) {
        centre = c;
        requestLayout();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) maxW = Integer.MAX_VALUE;
        int x = 0, y = 0, lineH = 0, widest = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            measureChild(ch, MeasureSpec.makeMeasureSpec(Math.max(0, maxW), MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int w = ch.getMeasuredWidth(), h = ch.getMeasuredHeight();
            if (x > 0 && x + w > maxW) {
                y += lineH + vGap;
                x = 0;
                lineH = 0;
            }
            x += w + hGap;
            widest = Math.max(widest, x - hGap);
            lineH = Math.max(lineH, h);
        }
        int h = y + lineH + getPaddingTop() + getPaddingBottom();
        int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec)
                : Math.min(widest + getPaddingLeft() + getPaddingRight(), MeasureSpec.getSize(wSpec));
        setMeasuredDimension(w, resolveSize(h, hSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int y = getPaddingTop(), i = 0, n = getChildCount();
        while (i < n) {
            int lineW = 0, lineH = 0, j = i;
            while (j < n) {
                View ch = getChildAt(j);
                if (ch.getVisibility() == GONE) {
                    j++;
                    continue;
                }
                int w = ch.getMeasuredWidth();
                if (lineW > 0 && lineW + hGap + w > maxW) break;
                lineW += (lineW > 0 ? hGap : 0) + w;
                lineH = Math.max(lineH, ch.getMeasuredHeight());
                j++;
            }
            if (j == i) j = i + 1;
            int x = getPaddingLeft() + (centre ? (maxW - lineW) / 2 : 0);
            for (int k = i; k < j; k++) {
                View ch = getChildAt(k);
                if (ch.getVisibility() == GONE) continue;
                int top = y + (lineH - ch.getMeasuredHeight()) / 2;
                ch.layout(x, top, x + ch.getMeasuredWidth(), top + ch.getMeasuredHeight());
                x += ch.getMeasuredWidth() + hGap;
            }
            y += lineH + vGap;
            i = j;
        }
    }
}
