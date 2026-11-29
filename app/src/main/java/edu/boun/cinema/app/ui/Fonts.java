package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;
import androidx.core.content.res.ResourcesCompat;
import edu.boun.cinema.app.R;

/** The bundled OFL fonts, loaded once. Variable fonts get their weight from 'wght' variations. */
public final class Fonts {
    private Fonts() {}

    private static Typeface anton, sans, mono, monoMedium, fraunces, bodoni;

    public static synchronized void init(Context c) {
        if (anton != null) return;
        anton = load(c, R.font.anton, Typeface.create("sans-serif-condensed", Typeface.BOLD));
        sans = load(c, R.font.dm_sans, Typeface.SANS_SERIF);
        mono = load(c, R.font.dm_mono, Typeface.MONOSPACE);
        monoMedium = load(c, R.font.dm_mono_medium, Typeface.MONOSPACE);
        fraunces = load(c, R.font.fraunces, Typeface.SERIF);
        bodoni = load(c, R.font.bodoni_moda, Typeface.SERIF);
    }

    private static Typeface load(Context c, int res, Typeface fallback) {
        try {
            Typeface t = ResourcesCompat.getFont(c, res);
            return t != null ? t : fallback;
        } catch (RuntimeException e) {
            Log.w("CinemaApp", "font fallback", e);
            return fallback;
        }
    }

    public static Typeface anton() { return anton; }
    public static Typeface sans() { return sans; }
    public static Typeface mono() { return mono; }
    public static Typeface monoMedium() { return monoMedium; }
    public static Typeface fraunces() { return fraunces; }
    public static Typeface bodoni() { return bodoni; }
}
