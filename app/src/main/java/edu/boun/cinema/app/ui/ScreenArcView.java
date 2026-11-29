package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** The glowing curved screen: M6 26 Q165 -4 324 26 in a 330×30 box. */
public final class ScreenArcView extends View {
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private MovieTheme theme = MovieTheme.MARQUEE;

    public ScreenArcView(Context c) {
        this(c, null);
    }

    public ScreenArcView(Context c, AttributeSet a) {
        super(c, a);
        setLayerType(LAYER_TYPE_SOFTWARE, null);  // shadow-layer glow on a path needs software on API < 28
        for (Paint p : new Paint[] {arc, halo}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }
        setTheme(MovieTheme.MARQUEE);
    }

    public void setTheme(MovieTheme t) {
        theme = t;
        float d = getResources().getDisplayMetrics().density;
        arc.setColor(t.screen);
        arc.setStrokeWidth(4 * d);
        arc.setShadowLayer(10 * d, 0, 0, t.glow);
        halo.setColor(Ui.alpha(t.screen, 0.35f));
        halo.setStrokeWidth(4 * d);
        halo.setShadowLayer(22 * d, 0, 0, t.glow);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float boxW = Math.min(w, 330 * getResources().getDisplayMetrics().density);
        float k = boxW / 330f, x0 = (w - boxW) / 2f, y0 = h - 32 * k - 4;
        path.reset();
        path.moveTo(x0 + 6 * k, y0 + 26 * k);
        path.quadTo(x0 + 165 * k, y0 - 4 * k, x0 + 324 * k, y0 + 26 * k);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawPath(path, halo);
        c.drawPath(path, arc);
    }
}
