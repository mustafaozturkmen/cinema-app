package edu.boun.cinema.app.ui;

import android.graphics.Typeface;
import android.util.TypedValue;
import android.widget.TextView;
import edu.boun.cinema.app.net.Protocol;

/** Per-movie theme, keyed by the theme field of the MOVIES reply (table in .claude/CLAUDE.md). */
public final class MovieTheme {
    public final String key;
    public final int ground, ground2, glow, screen, accent, ink, title;
    public final boolean upper;
    public final float tracking;          // em
    public final int weight;              // 'wght' for variable fonts, 0 = static font
    public final float mapSp, cardSp, ticketSp;
    public final char glyph;
    private final int face;               // 0 Anton, 1 Fraunces, 2 Bodoni

    private MovieTheme(String key, int ground, int ground2, int glow, int screen, int accent, int ink,
                       int title, int face, int weight, boolean upper, float tracking, float mapSp,
                       float cardSp, float ticketSp, char glyph) {
        this.key = key;
        this.ground = ground;
        this.ground2 = ground2;
        this.glow = glow;
        this.screen = screen;
        this.accent = accent;
        this.ink = ink;
        this.title = title;
        this.face = face;
        this.weight = weight;
        this.upper = upper;
        this.tracking = tracking;
        this.mapSp = mapSp;
        this.cardSp = cardSp;
        this.ticketSp = ticketSp;
        this.glyph = glyph;
    }

    public static final MovieTheme NORTHBOUND = new MovieTheme(Protocol.THEME_NORTHBOUND,
            0xFF06121D, 0xFF0D2436, 0xFF3EA8FF, 0xFFBFE4FF, 0xFF5CE1C6, 0xFF03231C, 0xFFE4F5FF,
            0, 0, true, 0.02f, 34, 34, 28, 'N');
    public static final MovieTheme PAPER_MOONS = new MovieTheme(Protocol.THEME_PAPER_MOONS,
            0xFF160D04, 0xFF2C1B0A, 0xFFFFA62B, 0xFFFFE2B0, 0xFFFFD166, 0xFF2A1A00, 0xFFFFF0D2,
            1, 700, false, -0.01f, 32, 32, 26, 'P');
    public static final MovieTheme LONG_INTERVAL = new MovieTheme(Protocol.THEME_LONG_INTERVAL,
            0xFF10060A, 0xFF27100F, 0xFFE5484D, 0xFFFFC9CB, 0xFFFF6B72, 0xFF2B0407, 0xFFFBE8E9,
            2, 700, false, 0f, 27, 29, 22, 'L');
    /** Unknown keys fall back to the app's gold marquee look. */
    public static final MovieTheme MARQUEE = new MovieTheme("marquee",
            0xFF0C0B10, 0xFF17130C, 0xFFFFBE50, 0xFFFFE4A8, 0xFFFFD27A, 0xFF241800, 0xFFF3F1EC,
            0, 0, true, 0.02f, 32, 32, 26, '★');

    public static MovieTheme of(String key) {
        if (key == null) return MARQUEE;
        switch (key) {
            case Protocol.THEME_NORTHBOUND: return NORTHBOUND;
            case Protocol.THEME_PAPER_MOONS: return PAPER_MOONS;
            case Protocol.THEME_LONG_INTERVAL: return LONG_INTERVAL;
            default: return MARQUEE;
        }
    }

    public Typeface titleFace() {
        return face == 1 ? Fonts.fraunces() : face == 2 ? Fonts.bodoni() : Fonts.anton();
    }

    public String titleText(String t) {
        return upper ? t.toUpperCase(java.util.Locale.ENGLISH) : t;
    }

    public void styleTitle(TextView tv, String text, float sp) {
        tv.setTypeface(titleFace());
        if (weight > 0) Ui.weight(tv, weight);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setLetterSpacing(tracking);
        tv.setTextColor(title);
        tv.setIncludeFontPadding(false);
        tv.setText(titleText(text));
    }
}
