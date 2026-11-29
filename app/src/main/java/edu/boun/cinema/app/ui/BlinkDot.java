package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** The LIVE dot (cb-live: opacity 1 ↔ .25 every 1.2 s). */
public final class BlinkDot extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long periodMs = 1200;

    public BlinkDot(Context c) {
        this(c, null);
    }

    public BlinkDot(Context c, AttributeSet a) {
        super(c, a);
        p.setColor(Ui.GOLD);
    }

    public void setColor(int color) {
        p.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean anim = Ui.animationsOn();
        float a = 1;
        if (anim) a = (float) (0.625 + 0.375 * Math.cos(2 * Math.PI * (SystemClock.uptimeMillis() % periodMs) / periodMs));
        int base = p.getColor();
        p.setAlpha(Math.round(255 * a));
        c.drawCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f, p);
        p.setColor(base);
        if (anim) postInvalidateDelayed(60);
    }
}
