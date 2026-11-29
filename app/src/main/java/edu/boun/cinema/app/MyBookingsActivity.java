package edu.boun.cinema.app;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import edu.boun.cinema.app.net.Booking;
import edu.boun.cinema.app.net.Codec;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.Movie;
import edu.boun.cinema.app.net.Showtime;
import edu.boun.cinema.app.ui.FlowLayout;
import edu.boun.cinema.app.ui.Fonts;
import edu.boun.cinema.app.ui.Message;
import edu.boun.cinema.app.ui.Messages;
import edu.boun.cinema.app.ui.MovieTheme;
import edu.boun.cinema.app.ui.TicketDrawable;
import edu.boun.cinema.app.ui.Ui;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** "My tickets": ticket cards per booking with Cancel, and a "You're in" banner after a confirm. */
public class MyBookingsActivity extends AppCompatActivity {
    private static final String X_BOOKING = "booking", X_SEATS = "seats", X_TITLE = "title", X_WHEN = "when",
            X_THEME = "theme";

    public static Intent intent(Context c, String bookingId, List<String> seats, String title, String when,
                                String theme) {
        return new Intent(c, MyBookingsActivity.class).putExtra(X_BOOKING, bookingId)
                .putStringArrayListExtra(X_SEATS, new ArrayList<>(seats)).putExtra(X_TITLE, title)
                .putExtra(X_WHEN, when).putExtra(X_THEME, theme);
    }

    private CinemaApp app;
    private LinearLayout cards;
    private TextView empty;
    private boolean animate = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bookings);
        app = CinemaApp.get(this);
        cards = findViewById(R.id.cards);
        empty = findViewById(R.id.empty);
        animate = savedInstanceState == null;
        findViewById(R.id.back).setOnClickListener(v -> finish());
        showBanner();
    }

    private void showBanner() {
        Intent in = getIntent();
        List<String> seats = in.getStringArrayListExtra(X_SEATS);
        if (in.getStringExtra(X_BOOKING) == null || seats == null || seats.isEmpty()) return;
        MovieTheme t = MovieTheme.of(in.getStringExtra(X_THEME));
        View b = findViewById(R.id.banner);
        b.setVisibility(View.VISIBLE);
        b.setBackground(Ui.round(Ui.alpha(t.accent, 0.12f), Ui.dpf(this, 18), Ui.alpha(t.accent, 0.3f), Ui.dpf(this, 1)));
        ImageView tick = findViewById(R.id.bannerTick);
        GradientDrawable c = new GradientDrawable();
        c.setShape(GradientDrawable.OVAL);
        c.setColor(t.accent);
        tick.setBackground(c);
        tick.setImageTintList(ColorStateList.valueOf(t.ink));
        ((TextView) findViewById(R.id.bannerTitle)).setText(getString(
                seats.size() > 1 ? R.string.youre_in_many : R.string.youre_in_one, Codec.humanSeats(seats)));
        ((TextView) findViewById(R.id.bannerSub)).setText(in.getStringExtra(X_TITLE) + " · " + in.getStringExtra(X_WHEN));
    }

    @Override
    protected void onStart() {
        super.onStart();
        load();
    }

    private void load() {
        Connection conn = app.connection();
        CompletableFuture<Void> catalog = app.movies.isEmpty() ? loadCatalog(conn) : CompletableFuture.completedFuture(null);
        catalog.whenComplete((v, ex0) -> conn.myBookings().whenComplete((list, ex) -> {
            if (ex != null) {
                app.toast(Messages.forFailure(this, ex));
                empty.setText(R.string.programme_failed);
                return;
            }
            render(list);
        }));
    }

    /** Opened without the Movies screen (e.g. after process death): fetch titles and times. */
    private CompletableFuture<Void> loadCatalog(Connection conn) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        conn.movies().whenComplete((movies, ex) -> {
            if (ex != null) {
                done.complete(null);
                return;
            }
            List<CompletableFuture<List<Showtime>>> fs = new ArrayList<>();
            for (Movie m : movies) {
                app.movies.put(m.id, m);
                fs.add(conn.showtimes(m.id));
            }
            CompletableFuture.allOf(fs.toArray(new CompletableFuture[0])).whenComplete((x, e2) -> {
                for (CompletableFuture<List<Showtime>> f : fs) {
                    if (!f.isCompletedExceptionally()) for (Showtime s : f.join()) app.showtimes.put(s.id, s);
                }
                done.complete(null);
            });
        });
        return done;
    }

    private void render(List<Booking> list) {
        cards.removeAllViews();
        empty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        if (list.isEmpty()) empty.setText(getString(R.string.no_tickets) + "\n" + getString(R.string.no_tickets_sub));
        int i = 0;
        for (Booking b : list) {
            View card = card(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = Ui.dp(this, 16);
            cards.addView(card, lp);
            if (animate) printIn(card, i++);
        }
        animate = false;
    }

    /** cb-print: the ticket slides down out of the printer, slightly rotated. */
    private void printIn(View v, int i) {
        if (!Ui.animationsOn()) return;
        v.setAlpha(0.4f);
        v.setTranslationY(-Ui.dpf(this, 18));
        v.setRotation(-1.5f);
        v.animate().alpha(1).translationY(0).rotation(0).setStartDelay(i * 120L).setDuration(600)
                .setInterpolator(Ui.EASE_OUT).start();
    }

    private View card(Booking b) {
        Showtime s = app.showtimes.get(b.stId);
        Movie m = s == null ? null : app.movies.get(s.movieId);
        MovieTheme t = MovieTheme.of(m == null ? null : m.theme);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        TicketDrawable bg = new TicketDrawable(d, t, true, false);
        card.setBackground(bg);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 14));
        TextView hall = Ui.label(this, 10, t.accent, Fonts.sans(), 700);
        hall.setLetterSpacing(0.22f);
        hall.setText((s == null ? "" : s.hallText()).toUpperCase(java.util.Locale.ENGLISH));
        left.addView(hall);
        TextView title = new TextView(this);
        t.styleTitle(title, m == null ? getString(R.string.unknown_show, b.stId) : m.title, t.ticketSp);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(this, 4);
        left.addView(title, tp);
        TextView when = Ui.label(this, 13, Ui.text(0.72f), Fonts.sans(), 400);
        when.setText(s == null ? b.stId : Ui.day(s.startEpochMs) + " · " + Ui.time(s.startEpochMs));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.topMargin = Ui.dp(this, 4);
        left.addView(when, wp);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView id = Ui.label(this, 12, Ui.text(0.5f), Fonts.mono(), 0);
        id.setText("#" + b.id);
        row.addView(id, new LinearLayout.LayoutParams(0, -2, 1));
        TextView cancel = Ui.pill(this, getString(R.string.cancel), 13, Ui.TEXT,
                Ui.ripple(Ui.round(0, Ui.dpf(this, 12), 0x38FFFFFF, Ui.dpf(this, 1.5f)), 0x33FFFFFF));
        cancel.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        cancel.setOnClickListener(v -> cancel(b, card, cancel));
        row.addView(cancel, new LinearLayout.LayoutParams(-2, Ui.dp(this, 44)));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = Ui.dp(this, 10);
        left.addView(row, rp);
        card.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        card.addView(new View(this), new LinearLayout.LayoutParams(Ui.dp(this, 2), -1));

        LinearLayout stub = new LinearLayout(this);
        stub.setOrientation(LinearLayout.VERTICAL);
        stub.setGravity(Gravity.CENTER);
        stub.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14));
        TextView admit = Ui.label(this, 10, Ui.text(0.6f), Fonts.sans(), 700);
        admit.setLetterSpacing(0.24f);
        admit.setText(R.string.admit);
        stub.addView(admit);
        TextView count = Ui.label(this, 44, t.accent, Fonts.anton(), 0);
        count.setText(String.valueOf(b.seats.size()));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.topMargin = Ui.dp(this, 6);
        stub.addView(count, cp);
        FlowLayout seats = new FlowLayout(this);
        seats.setCentre(true);
        seats.setGaps(Ui.dp(this, 4), Ui.dp(this, 4));
        for (String seat : b.seats) {
            TextView chip = Ui.label(this, 12, t.ink, Fonts.monoMedium(), 0);
            chip.setText(seat);
            chip.setPadding(Ui.dp(this, 6), Ui.dp(this, 3), Ui.dp(this, 6), Ui.dp(this, 3));
            chip.setBackground(Ui.round(t.accent, Ui.dpf(this, 6), 0, 0));
            seats.addView(chip);
        }
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(this, 6);
        stub.addView(seats, sp);
        card.addView(stub, new LinearLayout.LayoutParams(Ui.dp(this, 104), -1));
        card.addOnLayoutChangeListener((v, l, tt, r, bb, ol, ot, or, ob) ->
                bg.setPerforation(v.getWidth() - Ui.dpf(this, 104) - Ui.dpf(this, 1)));
        card.setContentDescription((m == null ? b.stId : m.title) + ", " + Codec.humanSeats(b.seats));
        return card;
    }

    private void cancel(Booking b, View card, TextView button) {
        if (!button.isEnabled()) return;
        button.setEnabled(false);
        button.setText(R.string.cancelling);
        app.connection().cancel(b.id).whenComplete((v, ex) -> {
            if (ex != null) {
                button.setEnabled(true);
                button.setText(R.string.cancel);
                app.toast(Messages.forFailure(this, ex));
                if (Messages.unwrap(ex) instanceof edu.boun.cinema.app.net.ServerError) load();
                return;
            }
            app.toast(new Message(getString(R.string.cancelled_title, Codec.humanSeats(b.seats)),
                    getString(R.string.cancelled_body), "CANCEL " + b.id + " · OK", Ui.OK));
            if (Ui.animationsOn()) {
                card.animate().alpha(0).translationX(Ui.dpf(this, 40)).setDuration(250)
                        .withEndAction(this::load).start();
            } else {
                load();
            }
        });
    }

}
