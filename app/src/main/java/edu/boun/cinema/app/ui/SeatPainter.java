package edu.boun.cinema.app.ui;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Draws one seat centred on (0,0) in its own units (the mockup's CSS px), so the caller can
 * translate/rotate/scale the canvas. Only Selected and Yours use the movie accent; the other
 * states differ by pattern and brightness (outline, stripes, dim fill).
 */
public final class SeatPainter {

    public enum Look { FREE, SELECTED, HELD, BOOKED, MINE, MINE_BOOKED }

    private final float w, h;
    private final Path shape = new Path(), freeStroke = new Path(), selStroke = new Path(),
            gap = new Path(), ring = new Path(), check = new Path();
    private final Path[] glow = new Path[3];
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            stripes = new Paint(Paint.ANTI_ALIAS_FLAG), cushion = new Paint(Paint.ANTI_ALIAS_FLAG),
            tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float freeW, selW;

    /** w×h with top/bottom corner radii; stripe = stripe width (period 2×). */
    public SeatPainter(float w, float h, float rTop, float rBottom, float stripe, float freeStrokeW, float selStrokeW) {
        this.w = w;
        this.h = h;
        this.freeW = freeStrokeW;
        this.selW = selStrokeW;
        rounded(shape, 0, rTop, rBottom);
        rounded(freeStroke, freeStrokeW / 2, rTop, rBottom);
        rounded(selStroke, selStrokeW / 2, rTop, rBottom);
        // box-shadow 0 0 0 2px ground, 0 0 0 3.5px accent → a gap ring then an accent ring
        rounded(gap, -1f, rTop, rBottom);
        rounded(ring, -2.75f, rTop, rBottom);
        for (int i = 0; i < glow.length; i++) {
            glow[i] = new Path();
            rounded(glow[i], -4.5f - i * 2.5f, rTop, rBottom);
        }
        // ✓ from the mockup's 24-unit icon, scaled into the seat
        float s = Math.min(w, h) / 24f * 1.05f;
        check.moveTo(-7 * s, 0.5f * s);
        check.lineTo(-2.5f * s, 5f * s);
        check.lineTo(7 * s, -4.5f * s);

        float d = stripe * 2 / (float) Math.sqrt(2);  // repeating-linear-gradient(135deg, …) period
        stripes.setShader(new LinearGradient(0, 0, d, d,
                new int[] {0xB3FFFFFF, 0xB3FFFFFF, 0x24FFFFFF, 0x24FFFFFF},
                new float[] {0, 0.5f, 0.5f, 1}, Shader.TileMode.REPEAT));
        stroke.setStyle(Paint.Style.STROKE);
        cushion.setColor(0x4D000000);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeJoin(Paint.Join.ROUND);
        tick.setStrokeWidth(2.4f * s);
    }

    private void rounded(Path p, float inset, float rTop, float rBottom) {
        RectF r = new RectF(-w / 2 + inset, -h / 2 + inset, w / 2 - inset, h / 2 - inset);
        float t = Math.max(0, rTop - inset), b = Math.max(0, rBottom - inset);
        p.addRoundRect(r, new float[] {t, t, t, t, b, b, b, b}, Path.Direction.CW);
    }

    /**
     * @param alpha whole-seat opacity (pulse), @param glowAmount 0..1 ring glow,
     * @param flash 0..1 extra brightness right after a live booking
     */
    public void draw(Canvas c, Look look, int accent, int ink, int ground, float alpha, float glowAmount, float flash) {
        int a = Math.round(255 * alpha);
        switch (look) {
            case FREE:
                fill.setColor(0x0DFFFFFF);
                c.drawPath(shape, fill);
                drawCushion(c);
                stroke.setStrokeWidth(freeW);
                stroke.setColor(0x66FFFFFF);
                c.drawPath(freeStroke, stroke);
                break;
            case SELECTED:
                fill.setColor(Ui.alpha(accent, 0x45 / 255f));
                c.drawPath(shape, fill);
                drawCushion(c);
                stroke.setStrokeWidth(selW);
                stroke.setColor(accent);
                c.drawPath(selStroke, stroke);
                break;
            case HELD:
                stripes.setAlpha(a);
                c.drawPath(shape, stripes);
                break;
            case BOOKED: {
                float f = 0.10f + 0.40f * flash;  // brightness(2.2) → none
                fill.setColor(Ui.alpha(0xFFFFFFFF, f));
                c.drawPath(shape, fill);
                break;
            }
            case MINE:
                for (int i = glow.length - 1; i >= 0 && glowAmount > 0; i--) {
                    fill.setColor(Ui.alpha(accent, glowAmount * (0.22f - i * 0.06f)));
                    c.drawPath(glow[i], fill);
                }
                stroke.setStrokeWidth(1.5f);
                stroke.setColor(accent);
                c.drawPath(ring, stroke);
                stroke.setStrokeWidth(2f);
                stroke.setColor(ground);
                c.drawPath(gap, stroke);
                fill.setColor(accent);
                c.drawPath(shape, fill);
                break;
            case MINE_BOOKED:
                fill.setColor(accent);
                c.drawPath(shape, fill);
                drawCushion(c);
                tick.setColor(ink);
                c.drawPath(check, tick);
                break;
        }
    }

    /** inset 0 -3px 0 rgba(0,0,0,.3): the seat cushion. */
    private void drawCushion(Canvas c) {
        c.save();
        c.clipPath(shape);
        c.drawRect(-w / 2, h / 2 - h * 0.15f, w / 2, h / 2, cushion);
        c.restore();
    }
}
