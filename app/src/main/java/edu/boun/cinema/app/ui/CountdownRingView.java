package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import java.util.Locale;

/** Hold countdown: a ring that runs out, with m:ss in DM Mono. Fed from the monotonic clock. */
public final class CountdownRingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
            label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private long remaining, total = 30000;

    public CountdownRingView(Context c) {
        this(c, null);
    }

    public CountdownRingView(Context c, AttributeSet a) {
        super(c, a);
        float d = getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(5 * d);
        track.setColor(0x1FFFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5 * d);
        ring.setStrokeCap(Paint.Cap.ROUND);
        label.setTypeface(Fonts.monoMedium());
        label.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
        label.setColor(Ui.TEXT);
        label.setTextAlign(Paint.Align.CENTER);
    }

    public void setAccent(int c) {
        ring.setColor(c);
        invalidate();
    }

    public void set(long remainingMs, long totalMs) {
        remaining = Math.max(0, remainingMs);
        total = Math.max(1, totalMs);
        int secs = (int) Math.ceil(remaining / 1000.0);
        setContentDescription(secs + " s");
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float size = Math.min(getWidth(), getHeight()), r = size / 2 - 5 * d / 2 - d;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        box.set(cx - r, cy - r, cx + r, cy + r);
        c.drawOval(box, track);
        float sweep = 360f * remaining / total;
        if (sweep > 0) c.drawArc(box, -90, sweep, false, ring);
        int secs = (int) Math.ceil(remaining / 1000.0);
        String t = String.format(Locale.ENGLISH, "%d:%02d", secs / 60, secs % 60);
        Paint.FontMetrics fm = label.getFontMetrics();
        c.drawText(t, cx, cy - (fm.ascent + fm.descent) / 2, label);
    }
}
