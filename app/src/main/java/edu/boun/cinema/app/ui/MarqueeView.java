package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** The Login marquee sign: a panel with two rows of 14 chasing bulbs (cb-chase, 1.2 s). */
public final class MarqueeView extends LinearLayout {
    private static final int BULBS = 14;
    private static final long PERIOD = 1200, OFFSET = 600;
    private final Paint panel = new Paint(Paint.ANTI_ALIAS_FLAG), border = new Paint(Paint.ANTI_ALIAS_FLAG),
            bulb = new Paint(Paint.ANTI_ALIAS_FLAG), halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float d;

    public MarqueeView(Context c) {
        this(c, null);
    }

    public MarqueeView(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
        d = getResources().getDisplayMetrics().density;
        panel.setColor(0xFF17130C);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2 * d);
        border.setColor(0xFF3B3020);
        bulb.setColor(Ui.GOLD);
        halo.setShader(new RadialGradient(0, 0, 9 * d, new int[] {0xAAFFC85A, 0x00FFC85A},
                new float[] {0.3f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        box.set(d, d, getWidth() - d, getHeight() - d);
        c.drawRoundRect(box, 22 * d, 22 * d, panel);
        c.drawRoundRect(box, 22 * d, 22 * d, border);
        boolean anim = Ui.animationsOn();
        long now = SystemClock.uptimeMillis();
        float r = 3.5f * d, left = 14 * d + r, right = getWidth() - 14 * d - r;
        float[] ys = {9 * d + r, getHeight() - 9 * d - r};
        for (int row = 0; row < 2; row++) {
            for (int i = 0; i < BULBS; i++) {
                float x = left + (right - left) * i / (BULBS - 1);
                boolean late = ((i + row) % 2) == 1;  // cb-b2 starts .6 s later
                float lit = 1;
                if (anim) {
                    long t = (now + (late ? PERIOD - OFFSET : 0)) % PERIOD;
                    double ph = Math.cos(2 * Math.PI * t / PERIOD);  // 1 at 0 %, -1 at 50 %
                    lit = (float) (0.5 + 0.5 * ph);
                }
                float opacity = 0.28f + 0.72f * lit;
                if (lit > 0.05f) {
                    halo.setAlpha(Math.round(255 * lit));
                    c.save();
                    c.translate(x, ys[row]);
                    c.drawCircle(0, 0, 9 * d, halo);
                    c.restore();
                }
                bulb.setAlpha(Math.round(255 * opacity));
                c.drawCircle(x, ys[row], r, bulb);
            }
        }
        if (anim) postInvalidateOnAnimation();
    }
}
