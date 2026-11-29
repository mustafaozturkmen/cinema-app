package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Seat-map backdrop: themed ground, top glow, and the flickering projector beam. */
public final class BeamView extends View {
    private static final long FLICKER_MS = 6000;
    // cb-flicker keyframes (fraction of 6 s → opacity)
    private static final float[] KT = {0f, 0.07f, 0.09f, 0.52f, 0.54f, 1f};
    private static final float[] KO = {0.36f, 0.29f, 0.38f, 0.32f, 0.40f, 0.36f};

    private final Paint bg = new Paint(), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
            beam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path beamPath = new Path();
    private MovieTheme theme = MovieTheme.MARQUEE;
    private float beamTop;

    public BeamView(Context c) {
        this(c, null);
    }

    public BeamView(Context c, AttributeSet a) {
        super(c, a);
        beamTop = Ui.dpf(c, 96);
    }

    public void setTheme(MovieTheme t) {
        theme = t;
        rebuild(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        rebuild(w, h);
    }

    private void rebuild(int w, int h) {
        if (w == 0 || h == 0) return;
        bg.setShader(new LinearGradient(0, 0, 0, h, new int[] {theme.ground2, theme.ground},
                new float[] {0, 0.72f}, Shader.TileMode.CLAMP));
        // radial-gradient(130% 55% at 50% 0%, glow·0x3D, transparent 62%)
        float rx = 1.3f * w, ry = 0.55f * h;
        RadialGradient rg = new RadialGradient(w / 2f, 0, rx, new int[] {Ui.alpha(theme.glow, 0x3D / 255f), 0},
                new float[] {0, 0.62f}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale(1, ry / rx, w / 2f, 0);
        rg.setLocalMatrix(m);
        glow.setShader(rg);
        float bh = Math.min(Ui.dpf(getContext(), 440), h - beamTop);
        beamPath.reset();
        beamPath.moveTo(0.12f * w, beamTop);
        beamPath.lineTo(0.88f * w, beamTop);
        beamPath.lineTo(w, beamTop + bh);
        beamPath.lineTo(0, beamTop + bh);
        beamPath.close();
        beam.setShader(new LinearGradient(0, beamTop, 0, beamTop + bh,
                new int[] {Ui.alpha(theme.glow, 0x70 / 255f), 0}, new float[] {0, 0.85f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), bg);
        c.drawRect(0, 0, getWidth(), getHeight(), glow);
        boolean anim = Ui.animationsOn();
        float o = 0.36f;
        if (anim) {
            float t = (SystemClock.uptimeMillis() % FLICKER_MS) / (float) FLICKER_MS;
            for (int i = 1; i < KT.length; i++) {
                if (t <= KT[i]) {
                    float f = (t - KT[i - 1]) / (KT[i] - KT[i - 1]);
                    o = KO[i - 1] + (KO[i] - KO[i - 1]) * f;
                    break;
                }
            }
        }
        beam.setAlpha(Math.round(255 * o));
        c.drawPath(beamPath, beam);
        if (anim) postInvalidateDelayed(50);
    }
}
