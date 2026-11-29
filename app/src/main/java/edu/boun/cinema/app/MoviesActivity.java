package edu.boun.cinema.app;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.Movie;
import edu.boun.cinema.app.net.Showtime;
import edu.boun.cinema.app.ui.Chrome;
import edu.boun.cinema.app.ui.FlowLayout;
import edu.boun.cinema.app.ui.Fonts;
import edu.boun.cinema.app.ui.Messages;
import edu.boun.cinema.app.ui.MovieTheme;
import edu.boun.cinema.app.ui.TicketDrawable;
import edu.boun.cinema.app.ui.Ui;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** "Now showing": ticket-stub cards themed per movie, showtimes inline as chips with seats left. */
public class MoviesActivity extends AppCompatActivity implements Chrome.Host {
    private CinemaApp app;
    private LinearLayout cards, days;
    private View status, list, retry;
    private TextView statusText, badge;
    private final Map<Movie, List<Showtime>> programme = new LinkedHashMap<>();
    private String day;  // selected yyyyMMdd
    private boolean animateNext = true;
    private int loadGen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_movies);
        app = CinemaApp.get(this);
        cards = findViewById(R.id.cards);
        days = findViewById(R.id.days);
        status = findViewById(R.id.status);
        list = findViewById(R.id.list);
        retry = findViewById(R.id.statusRetry);
        statusText = findViewById(R.id.statusText);
        badge = findViewById(R.id.badge);
        badge.setBackground(Ui.round(Ui.GOLD, Ui.dpf(this, 9), 0, 0));
        if (savedInstanceState != null) {
            day = savedInstanceState.getString("day");
            animateNext = false;
        }
        int h = Ui.hourNow();
        int greet = h < 12 ? R.string.greet_morning : h < 18 ? R.string.greet_afternoon : R.string.greet_evening;
        String name = app.connection().username() != null ? app.connection().username() : app.username();
        ((TextView) findViewById(R.id.greeting)).setText(getString(greet, name));
        findViewById(R.id.tickets).setOnClickListener(v -> startActivity(new Intent(this, MyBookingsActivity.class)));
        retry.setOnClickListener(v -> load());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("day", day);
    }

    @Override
    protected void onStart() {
        super.onStart();
        load();  // seats left change while we are away; refresh on every return
    }

    private void load() {
        int gen = ++loadGen;
        Connection conn = app.connection();
        if (programme.isEmpty()) showStatus(getString(R.string.loading_programme), false);
        conn.movies().whenComplete((movies, ex) -> {
            if (gen != loadGen) return;
            if (ex != null) {
                failed(ex);
                return;
            }
            Map<Movie, CompletableFuture<List<Showtime>>> fs = new LinkedHashMap<>();
            for (Movie m : movies) fs.put(m, conn.showtimes(m.id));
            CompletableFuture.allOf(fs.values().toArray(new CompletableFuture[0])).whenComplete((v, ex2) -> {
                if (gen != loadGen) return;
                if (ex2 != null) {
                    failed(ex2);
                    return;
                }
                programme.clear();
                app.movies.clear();
                for (Map.Entry<Movie, CompletableFuture<List<Showtime>>> e : fs.entrySet()) {
                    List<Showtime> sts = e.getValue().join();
                    programme.put(e.getKey(), sts);
                    app.movies.put(e.getKey().id, e.getKey());
                    for (Showtime s : sts) app.showtimes.put(s.id, s);
                }
                render();
            });
        });
        conn.myBookings().whenComplete((b, ex) -> {
            if (ex != null || b == null) return;
            badge.setVisibility(b.isEmpty() ? View.GONE : View.VISIBLE);
            badge.setText(String.valueOf(b.size()));
        });
    }

    private void failed(Throwable ex) {
        app.toast(Messages.forFailure(this, ex));
        if (programme.isEmpty()) showStatus(getString(R.string.programme_failed), true);
    }

    private void showStatus(String text, boolean canRetry) {
        status.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        statusText.setText(text);
        retry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private void render() {
        // Day chips from the showtimes' dates.
        Map<String, Long> dayList = new LinkedHashMap<>();
        List<Showtime> all = new ArrayList<>();
        for (List<Showtime> l : programme.values()) all.addAll(l);
        all.sort((a, b) -> Long.compare(a.startEpochMs, b.startEpochMs));
        for (Showtime s : all) dayList.putIfAbsent(Ui.dayKey(s.startEpochMs), s.startEpochMs);
        if (day == null || !dayList.containsKey(day)) day = dayList.isEmpty() ? null : dayList.keySet().iterator().next();
        days.removeAllViews();
        for (Map.Entry<String, Long> e : dayList.entrySet()) {
            boolean on = e.getKey().equals(day);
            TextView chip = Ui.pill(this, Ui.day(e.getValue()), 13, on ? Ui.GOLD_INK : Ui.text(0.8f),
                    Ui.ripple(Ui.round(on ? Ui.GOLD : Ui.alpha(0xFFFFFFFF, 0.07f), Ui.dpf(this, 999), 0, 0), 0x33FFFFFF));
            Ui.weight(chip, on ? 700 : 500);
            chip.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
            chip.setOnClickListener(v -> {
                day = e.getKey();
                animateNext = true;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 44));
            lp.rightMargin = Ui.dp(this, 8);
            days.addView(chip, lp);
        }

        cards.removeAllViews();
        int i = 0;
        for (Map.Entry<Movie, List<Showtime>> e : programme.entrySet()) {
            List<Showtime> today = new ArrayList<>();
            for (Showtime s : e.getValue()) if (day == null || Ui.dayKey(s.startEpochMs).equals(day)) today.add(s);
            if (today.isEmpty()) continue;
            today.sort((a, b) -> Long.compare(a.startEpochMs, b.startEpochMs));
            View card = card(e.getKey(), today);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(this, 14);
            cards.addView(card, lp);
            if (animateNext) Ui.riseIn(card, i, 16, 550, 90);  // cb-rise
            i++;
        }
        animateNext = false;
        if (i == 0) {
            showStatus(getString(R.string.no_movies), true);
        } else {
            status.setVisibility(View.GONE);
            list.setVisibility(View.VISIBLE);
        }
    }

    private View card(Movie m, List<Showtime> sts) {
        MovieTheme t = MovieTheme.of(m.theme);
        FrameLayout card = new FrameLayout(this);
        TicketDrawable bg = new TicketDrawable(getResources().getDisplayMetrics().density, t, false, true);
        card.setBackground(bg);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        card.addView(col);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 14));
        TextView tag = Ui.label(this, 10, t.accent, Fonts.sans(), 700);
        tag.setText(m.genre.toUpperCase(java.util.Locale.ENGLISH));
        tag.setLetterSpacing(0.22f);
        top.addView(tag);
        TextView title = new TextView(this);
        t.styleTitle(title, m.title, t.cardSp);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(this, 6);
        top.addView(title, tp);
        TextView meta = Ui.label(this, 13, Ui.text(0.7f), Fonts.sans(), 400);
        meta.setText(getString(R.string.meta, m.durationText(), sts.get(0).hallText()));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.topMargin = Ui.dp(this, 6);
        top.addView(meta, mp);
        col.addView(top);
        col.addView(new View(this), new LinearLayout.LayoutParams(-1, Ui.dp(this, 2)));
        top.addOnLayoutChangeListener((v, l, tt, r, b, ol, ot, or, ob) -> bg.setPerforation(b));

        FlowLayout chips = new FlowLayout(this);
        chips.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 16));
        for (Showtime s : sts) chips.addView(chip(m, t, s));
        col.addView(chips, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private View chip(Movie m, MovieTheme t, Showtime s) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.VERTICAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setMinimumHeight(Ui.dp(this, 46));
        chip.setMinimumWidth(Ui.dp(this, 76));
        chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        boolean full = s.freeSeats <= 0, few = !full && s.freeSeats <= 10;
        int fg = full ? Ui.text(0.45f) : few ? 0xFFFFD3A1 : Ui.TEXT;
        GradientDrawable d = Ui.round(0x47000000, Ui.dpf(this, 13),
                full ? 0x38FFFFFF : few ? Ui.WARN : Ui.alpha(t.accent, 0x88 / 255f), Ui.dpf(this, 1.5f));
        if (full) d.setStroke(Math.round(Ui.dpf(this, 1.5f)), 0x38FFFFFF, Ui.dpf(this, 4), Ui.dpf(this, 3));
        chip.setBackground(full ? d : Ui.ripple(d, Ui.alpha(t.accent, 0.3f)));
        TextView time = Ui.label(this, 15, fg, Fonts.monoMedium(), 0);
        time.setText(Ui.time(s.startEpochMs));
        TextView left = Ui.label(this, 11, fg, Fonts.sans(), 400);
        left.setAlpha(0.8f);
        left.setText(full ? getString(R.string.sold_out) : getString(R.string.seats_left, s.freeSeats));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(this, 3);
        chip.addView(time);
        chip.addView(left, lp);
        chip.setContentDescription(Ui.time(s.startEpochMs) + ", " + left.getText());
        if (!full) {
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> startActivity(SeatMapActivity.intent(this, m, s)));
        }
        return chip;
    }
}
