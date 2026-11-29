package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** A legend swatch (14×12) drawn with the same painter as the seats. */
public final class SwatchView extends View {
    private final SeatPainter painter = new SeatPainter(14, 12, 4, 2, 2, 1.5f, 2f);
    private final SeatPainter.Look look;
    private MovieTheme theme = MovieTheme.MARQUEE;

    public SwatchView(Context c, SeatPainter.Look look) {
        super(c);
        this.look = look;
    }

    public void setTheme(MovieTheme t) {
        theme = t;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float k = getWidth() / 14f;
        c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(k, k);
        painter.draw(c, look, theme.accent, theme.ink, theme.ground, 1, 0, 0);
        c.restore();
    }
}
