package edu.boun.cinema.app.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * A themed ticket-stub card: gradient + glow, a perforation with two punched notches,
 * and (on the Movies screen) a big watermark letter.
 */
public final class TicketDrawable extends Drawable {
    private final MovieTheme t;
    private final boolean vertical;  // My tickets: perforation is a vertical line near the right
    private final float d;
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
            border = new Paint(Paint.ANTI_ALIAS_FLAG), notch = new Paint(Paint.ANTI_ALIAS_FLAG),
            dash = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path clip = new Path();
    private float perf = -1;
    private final float radius;

    public TicketDrawable(float density, MovieTheme theme, boolean vertical, boolean watermark) {
        this.t = theme;
        this.vertical = vertical;
        this.d = density;
        this.radius = (vertical ? 20 : 22) * density;
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(density);
        border.setColor(Ui.alpha(theme.glow, 0x33 / 255f));
        notch.setColor(Ui.GROUND);
        dash.setStyle(Paint.Style.STROKE);
        dash.setStrokeWidth(2 * density);
        dash.setColor(vertical ? 0x38FFFFFF : 0x33FFFFFF);
        dash.setPathEffect(new DashPathEffect(new float[] {6 * density, 4 * density}, 0));
        if (watermark) {
            mark.setTypeface(theme.titleFace());
            if (theme.weight > 0) Ui.weight(mark, theme.weight);
            mark.setTextSize(190 * density);
            mark.setColor(Ui.alpha(theme.glow, 0.12f));
            mark.setTextAlign(Paint.Align.RIGHT);
        } else {
            mark.setAlpha(0);
        }
    }

    /** y of the perforation (Movies) or x of it (My tickets), in px from the card's top/left. */
    public void setPerforation(float px) {
        perf = px;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect b) {
        float w = b.width(), h = b.height();
        box.set(b);
        clip.reset();
        clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        float angle = vertical ? 150 : 155;
        double a = Math.toRadians(angle);
        float dx = (float) Math.sin(a), dy = (float) -Math.cos(a);
        float len = Math.abs(w * dx) + Math.abs(h * dy);
        float cx = b.left + w / 2, cy = b.top + h / 2;
        base.setShader(new LinearGradient(cx - dx * len / 2, cy - dy * len / 2, cx + dx * len / 2, cy + dy * len / 2,
                t.ground2, t.ground, Shader.TileMode.CLAMP));
        float rx = (vertical ? 1.0f : 0.9f) * w, ry = (vertical ? 1.4f : 1.3f) * h;
        float gx = vertical ? b.left : b.right;
        RadialGradient rg = new RadialGradient(gx, b.top, rx,
                new int[] {Ui.alpha(t.glow, (vertical ? 0x44 : 0x55) / 255f), 0}, new float[] {0, 0.6f},
                Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(1, ry / rx, gx, b.top);
        rg.setLocalMatrix(m);
        glow.setShader(rg);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        c.save();
        c.clipPath(clip);
        c.drawRect(box, base);
        c.drawRect(box, glow);
        if (mark.getAlpha() > 0) {
            Paint.FontMetrics fm = mark.getFontMetrics();
            float lineBox = 190 * d, top = b.top - 34 * d;
            float baseline = top + (lineBox - (fm.descent - fm.ascent)) / 2 - fm.ascent;
            c.drawText(String.valueOf(t.glyph), b.right + 10 * d, baseline, mark);
        }
        c.restore();
        box.inset(d / 2, d / 2);
        c.drawRoundRect(box, radius, radius, border);
        box.inset(-d / 2, -d / 2);
        if (perf < 0) return;
        float r = 11 * d;
        if (vertical) {
            float x = b.left + perf;
            c.drawCircle(x, b.top, r, notch);
            c.drawCircle(x, b.bottom, r, notch);
            c.drawLine(x, b.top + 16 * d, x, b.bottom - 16 * d, dash);
        } else {
            float y = b.top + perf + d;
            c.drawCircle(b.left, y, r, notch);
            c.drawCircle(b.right, y, r, notch);
            c.drawLine(b.left + 18 * d, y, b.right - 18 * d, y, dash);
        }
    }

    @Override
    public void setAlpha(int alpha) {}

    @Override
    public void setColorFilter(ColorFilter cf) {}

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
