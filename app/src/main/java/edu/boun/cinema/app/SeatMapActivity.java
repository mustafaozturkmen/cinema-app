package edu.boun.cinema.app;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import edu.boun.cinema.app.net.Codec;
import edu.boun.cinema.app.net.Movie;
import edu.boun.cinema.app.net.Protocol;
import edu.boun.cinema.app.net.SeatSession;
import edu.boun.cinema.app.net.ShowtimeState;
import edu.boun.cinema.app.net.Showtime;
import edu.boun.cinema.app.ui.BeamView;
import edu.boun.cinema.app.ui.BlinkDot;
import edu.boun.cinema.app.ui.Chrome;
import edu.boun.cinema.app.ui.CountdownRingView;
import edu.boun.cinema.app.ui.FlowLayout;
import edu.boun.cinema.app.ui.Fonts;
import edu.boun.cinema.app.ui.Message;
import edu.boun.cinema.app.ui.MovieTheme;
import edu.boun.cinema.app.ui.ScreenArcView;
import edu.boun.cinema.app.ui.SeatMapView;
import edu.boun.cinema.app.ui.SeatPainter;
import edu.boun.cinema.app.ui.SwatchView;
import edu.boun.cinema.app.ui.Ui;
import java.util.List;

/**
 * The live seat map for one showtime. All booking state lives in the app-owned SeatSession,
 * so rotation keeps the selection, the hold countdown and any in-flight Confirm.
 */
public class SeatMapActivity extends AppCompatActivity implements SeatSession.Listener, Chrome.Host {

    private static final String X_ST = "stId", X_MOVIE = "movieId", X_TITLE = "title", X_THEME = "theme",
            X_START = "start", X_HALL = "hall";

    public static Intent intent(Context c, Movie m, Showtime s) {
        return new Intent(c, SeatMapActivity.class).putExtra(X_ST, s.id).putExtra(X_MOVIE, m.id)
                .putExtra(X_TITLE, m.title).putExtra(X_THEME, m.theme).putExtra(X_START, s.startEpochMs)
                .putExtra(X_HALL, s.hallText());
    }

    private CinemaApp app;
    private SeatSession session;
    private MovieTheme theme;
    private String title, when;
    private SeatMapView map;
    private View sheet, phaseEmpty, phaseSelect, phaseHeld, phaseBooked, loading;
    private TextView seq, selTitle, hold, heldTitle, release, confirm, bookedTitle, bookedSub;
    private FlowLayout selIds;
    private CountdownRingView ring;
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::onTick;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_seatmap);
        app = CinemaApp.get(this);
        Intent in = getIntent();
        String stId = in.getStringExtra(X_ST);
        theme = MovieTheme.of(in.getStringExtra(X_THEME));
        title = in.getStringExtra(X_TITLE);
        when = Ui.day(in.getLongExtra(X_START, 0)) + " · " + Ui.time(in.getLongExtra(X_START, 0)) + " · "
                + in.getStringExtra(X_HALL);
        session = app.session(stId);

        findViewById(R.id.root).setBackgroundColor(theme.ground2);
        ((BeamView) findViewById(R.id.beam)).setTheme(theme);
        ((ScreenArcView) findViewById(R.id.screenArc)).setTheme(theme);
        TextView titleView = findViewById(R.id.title);
        theme.styleTitle(titleView, title, theme.mapSp);
        ((TextView) findViewById(R.id.when)).setText(when);
        View live = findViewById(R.id.live);
        live.setBackground(Ui.round(0x59000000, Ui.dpf(this, 999), 0x1FFFFFFF, Ui.dpf(this, 1)));
        ((BlinkDot) findViewById(R.id.liveDot)).setColor(theme.accent);
        seq = findViewById(R.id.seq);
        map = findViewById(R.id.map);
        map.setTheme(theme);
        map.setState(session.state());
        map.setOnSeatTap(session::tap);
        loading = findViewById(R.id.loading);
        buildLegend();

        sheet = findViewById(R.id.sheet);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(Ui.alpha(theme.ground2, 0xF2 / 255f));
        float r = Ui.dpf(this, 26);
        boolean land = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        sbg.setCornerRadii(land ? new float[] {r, r, r, r, r, r, r, r} : new float[] {r, r, r, r, 0, 0, 0, 0});
        sbg.setStroke(Ui.dp(this, 1), 0x1AFFFFFF);
        sheet.setBackground(sbg);
        phaseEmpty = findViewById(R.id.phaseEmpty);
        phaseSelect = findViewById(R.id.phaseSelect);
        phaseHeld = findViewById(R.id.phaseHeld);
        phaseBooked = findViewById(R.id.phaseBooked);
        selTitle = findViewById(R.id.selTitle);
        selIds = findViewById(R.id.selIds);
        selIds.setGaps(Ui.dp(this, 6), Ui.dp(this, 6));
        hold = findViewById(R.id.hold);
        heldTitle = findViewById(R.id.heldTitle);
        release = findViewById(R.id.release);
        confirm = findViewById(R.id.confirm);
        bookedTitle = findViewById(R.id.bookedTitle);
        bookedSub = findViewById(R.id.bookedSub);
        ring = findViewById(R.id.ring);
        ring.setAccent(theme.accent);

        GradientDrawable dashed = new GradientDrawable();
        dashed.setCornerRadius(Ui.dpf(this, 16));
        dashed.setStroke(Math.round(Ui.dpf(this, 1.5f)), 0x38FFFFFF, Ui.dpf(this, 6), Ui.dpf(this, 4));
        findViewById(R.id.holdDisabled).setBackground(dashed);
        for (TextView b : new TextView[] {hold, confirm, (TextView) findViewById(R.id.myTickets)}) {
            b.setBackground(accentButton());
            b.setTextColor(theme.ink);
        }
        ImageView tickView = findViewById(R.id.tick);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(theme.accent);
        tickView.setBackground(circle);
        tickView.setImageTintList(ColorStateList.valueOf(theme.ink));

        findViewById(R.id.back).setOnClickListener(v -> finish());
        hold.setOnClickListener(v -> session.hold());
        confirm.setOnClickListener(v -> session.confirm());
        release.setOnClickListener(v -> session.release());
        findViewById(R.id.bookMore).setOnClickListener(v -> session.bookMore());
        findViewById(R.id.myTickets).setOnClickListener(v -> startActivity(
                MyBookingsActivity.intent(this, session.bookingId(), session.bookedSeats(), title, when, theme.key)));
    }

    private android.graphics.drawable.Drawable accentButton() {
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[] {-android.R.attr.state_enabled},
                Ui.round(Ui.alpha(theme.accent, 0.45f), Ui.dpf(this, 16), 0, 0));
        s.addState(new int[] {}, Ui.round(theme.accent, Ui.dpf(this, 16), 0, 0));
        return Ui.ripple(s, Ui.alpha(theme.ink, 0.25f));
    }

    private void buildLegend() {
        FlowLayout legend = findViewById(R.id.legend);
        legend.setCentre(true);
        legend.setGaps(Ui.dp(this, 14), Ui.dp(this, 8));
        Object[][] items = {
                {SeatPainter.Look.FREE, R.string.legend_free},
                {SeatPainter.Look.SELECTED, R.string.legend_selected},
                {SeatPainter.Look.HELD, R.string.legend_held},
                {SeatPainter.Look.BOOKED, R.string.legend_booked},
                {SeatPainter.Look.MINE_BOOKED, R.string.legend_yours}};
        for (Object[] it : items) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            SwatchView sw = new SwatchView(this, (SeatPainter.Look) it[0]);
            sw.setTheme(theme);
            row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 14), Ui.dp(this, 12)));
            TextView t = Ui.label(this, 12, Ui.text(0.72f), Fonts.sans(), 400);
            t.setText((Integer) it[1]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(this, 6);
            row.addView(t, lp);
            legend.addView(row);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.setActiveSession(session);
        session.attach(this);  // re-SUBSCRIBE: a fresh snapshot after rotation or resume
        render();
        ticker.post(tick);
    }

    @Override
    protected void onStop() {
        ticker.removeCallbacks(tick);
        session.detach(this, isChangingConfigurations());
        super.onStop();
    }

    @Override
    public int wireAccent() {
        return theme.accent;
    }

    @Override
    public View wireAnchor() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? null : sheet;
    }

    /** The countdown runs off SystemClock.elapsedRealtime() and the server's ttlMs. */
    private void onTick() {
        session.tick();
        if (session.phase() == SeatSession.Phase.HELD) {
            ring.set(session.remainingMs(), session.holdTtlMs());
            int secs = (int) Math.ceil(session.remainingMs() / 1000.0);
            ring.setContentDescription(getString(R.string.rem_aria, secs));
            confirm.setEnabled(!session.isConfirmBusy() && !session.isReleaseBusy() && session.remainingMs() > 0);
        }
        ticker.postDelayed(tick, Ui.animationsOn() ? 50 : 250);
    }

    @Override
    public void onSessionChanged() {
        render();
    }

    private void render() {
        ShowtimeState st = session.state();
        loading.setVisibility(st.hasSnapshot() ? View.GONE : View.VISIBLE);
        seq.setText(st.seq() >= 0 ? "#" + st.seq() : "#–");
        map.refresh();
        List<String> sel = st.selection();
        SeatSession.Phase ph = session.phase();
        boolean empty = ph == SeatSession.Phase.SELECT && sel.isEmpty();
        phaseEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        phaseSelect.setVisibility(ph == SeatSession.Phase.SELECT && !empty ? View.VISIBLE : View.GONE);
        phaseHeld.setVisibility(ph == SeatSession.Phase.HELD ? View.VISIBLE : View.GONE);
        phaseBooked.setVisibility(ph == SeatSession.Phase.BOOKED ? View.VISIBLE : View.GONE);
        int ttl = session.holdTtlMs() > 0 ? (int) Math.round(session.holdTtlMs() / 1000.0) : 30;
        switch (ph) {
            case SELECT:
                if (empty) break;
                selTitle.setText(sel.size() == 1 ? getString(R.string.seats_selected_one)
                        : getString(R.string.seats_selected_many, sel.size()));
                selIds.removeAllViews();
                for (String id : sel) {
                    TextView chip = Ui.label(this, 13, theme.accent, Fonts.monoMedium(), 0);
                    chip.setText(id);
                    chip.setPadding(Ui.dp(this, 9), Ui.dp(this, 5), Ui.dp(this, 9), Ui.dp(this, 5));
                    chip.setBackground(Ui.round(0, Ui.dpf(this, 9), theme.accent, Ui.dpf(this, 1.5f)));
                    selIds.addView(chip);
                }
                hold.setEnabled(!session.isHoldBusy());
                hold.setText(session.isHoldBusy() ? getString(R.string.holding)
                        : sel.size() == 1 ? getString(R.string.hold_one, ttl)
                        : getString(R.string.hold_many, sel.size(), ttl));
                break;
            case HELD: {
                List<String> mine = session.currentHold() != null ? session.currentHold().seats : sel;
                heldTitle.setText(getString(mine.size() == 1 ? R.string.is_yours : R.string.are_yours,
                        Codec.humanSeats(mine)));
                ring.set(session.remainingMs(), session.holdTtlMs());
                boolean busy = session.isConfirmBusy() || session.isReleaseBusy();
                confirm.setEnabled(!busy && session.remainingMs() > 0);  // a double tap makes one booking
                release.setEnabled(!busy);
                confirm.setText(session.isConfirmBusy() ? R.string.confirming : R.string.confirm);
                release.setText(session.isReleaseBusy() ? R.string.releasing : R.string.release);
                release.setAlpha(busy ? 0.5f : 1f);
                break;
            }
            case BOOKED:
                bookedTitle.setText(getString(R.string.booked_title, Codec.humanSeats(session.bookedSeats())));
                bookedSub.setText(getString(R.string.booked_sub, String.valueOf(session.bookingId())));
                break;
        }
    }

    @Override
    public void onNotice(SeatSession.Notice n, List<String> seats) {
        String human = Codec.humanSeats(seats);
        int ttl = session.holdTtlMs() > 0 ? (int) Math.round(session.holdTtlMs() / 1000.0) : 30;
        Message m;
        switch (n) {
            case JUST_TAKEN:
                m = new Message(getString(seats.size() > 1 ? R.string.msg_just_taken_many : R.string.msg_just_taken_one, human),
                        getString(R.string.msg_just_taken_body), "EVENT · " + Protocol.HELD + "/" + Protocol.BOOKED
                        + " " + String.join(",", seats), Ui.WARN);
                break;
            case HOLD_RAN_OUT:
                m = new Message(getString(R.string.msg_hold_expired),
                        getString(seats.size() > 1 ? R.string.msg_hold_expired_many : R.string.msg_hold_expired_one, ttl, human),
                        "HOLD_EXPIRED · countdown", Ui.WARN, getString(R.string.act_select_again),
                        session::selectAgain, 6000);
                break;
            case HOLD_GONE:
                m = new Message(getString(R.string.msg_hold_gone), getString(R.string.msg_hold_gone_body, human),
                        "SUBSCRIBE snapshot · no M seats", Ui.WARN, getString(R.string.act_select_again),
                        session::selectAgain, 6000);
                break;
            default:
                m = new Message(getString(R.string.msg_too_many), getString(R.string.msg_too_many_body),
                        Protocol.TOO_MANY_SEATS + " · local", Ui.NEUTRAL);
        }
        app.toast(m);
    }

    @Override
    public void onLiveChanges(ShowtimeState.Changes c) {
        if (!c.bookedLive.isEmpty()) map.flash(c.bookedLive);
    }
}
