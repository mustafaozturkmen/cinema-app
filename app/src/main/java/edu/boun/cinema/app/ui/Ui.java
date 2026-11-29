package edu.boun.cinema.app.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.MetricAffectingSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Small view helpers shared by the screens. */
public final class Ui {
    private Ui() {}

    public static final int GROUND = 0xFF0C0B10, GOLD = 0xFFFFD27A, GOLD_INK = 0xFF241800,
            TEXT = 0xFFF3F1EC, PANEL = 0xFF17130C, OK = 0xFF6EE7A8, WARN = 0xFFFFB86B,
            ERR = 0xFFFF6B72, NEUTRAL = 0xFF9A96A6;

    /** cubic-bezier(.2,.8,.2,1) from the mockups. */
    public static final PathInterpolator EASE_OUT = new PathInterpolator(0.2f, 0.8f, 0.2f, 1f);

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /** False when the system "Remove animations" / animator scale 0 is set. */
    public static boolean animationsOn() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    public static int alpha(int color, float a) {
        return (Math.round(a * 255) << 24) | (color & 0x00FFFFFF);
    }

    public static int text(float a) {
        return alpha(TEXT, a);
    }

    public static GradientDrawable round(int fill, float radiusPx, int stroke, float strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) d.setStroke(Math.round(strokePx), stroke);
        return d;
    }

    public static Drawable ripple(Drawable content, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    public static TextView label(Context c, float sp, int color, Typeface tf, int weight) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (tf != null) t.setTypeface(tf);
        if (weight > 0) weight(t, weight);
        return t;
    }

    /** Weight of a variable font (DM Sans, Fraunces, Bodoni Moda). */
    public static void weight(TextView t, int wght) {
        t.setFontVariationSettings("'wght' " + wght);
    }

    public static void weight(Paint p, int wght) {
        p.setFontVariationSettings("'wght' " + wght);
    }

    /** A button-like view: centred text, ripple, min 44dp touch target. */
    public static TextView pill(Context c, String text, float sp, int fg, Drawable bg) {
        TextView t = label(c, sp, fg, Fonts.sans(), 700);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setBackground(bg);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** Formats "%1$s … %2$s" with each argument in DM Mono and the given colour. */
    public static CharSequence monoArgs(String format, int color, String... args) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int i = 0;
        String f = format;
        while (true) {
            int at = f.indexOf('%');
            if (at < 0 || i >= args.length) {
                sb.append(f);
                break;
            }
            sb.append(f.substring(0, at));
            int start = sb.length();
            sb.append(args[i++]);
            sb.setSpan(new FaceSpan(Fonts.mono()), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int end = f.indexOf('s', at);
            f = f.substring(end + 1);
        }
        return sb;
    }

    /** TypefaceSpan(Typeface) is API 28+; this works on 26. */
    public static final class FaceSpan extends MetricAffectingSpan {
        private final Typeface tf;

        public FaceSpan(Typeface tf) {
            this.tf = tf;
        }

        @Override
        public void updateDrawState(TextPaint p) {
            p.setTypeface(tf);
        }

        @Override
        public void updateMeasureState(TextPaint p) {
            p.setTypeface(tf);
        }
    }

    // ---- dates (English, like the mockups) ----

    public static String day(long ms) {
        return new SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(new Date(ms));
    }

    public static String time(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.ENGLISH).format(new Date(ms));
    }

    public static String dayKey(long ms) {
        return new SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(new Date(ms));
    }

    public static String clock(long ms) {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.ENGLISH).format(new Date(ms));
    }

    public static int hourNow() {
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }

    /** Ticket cards rising in (cb-rise / cb-print). */
    public static void riseIn(View v, int index, float fromDp, long durationMs, long staggerMs) {
        if (!animationsOn()) return;
        v.setAlpha(0.35f);
        v.setTranslationY(dpf(v.getContext(), fromDp));
        v.animate().alpha(1f).translationY(0f).setStartDelay(index * staggerMs).setDuration(durationMs)
                .setInterpolator(EASE_OUT).start();
    }

    public static int parse(String hex) {
        return Color.parseColor(hex);
    }
}
