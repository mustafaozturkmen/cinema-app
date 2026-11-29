package edu.boun.cinema.app.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;

/**
 * Booking flow for one showtime: select → HOLD (countdown) → CONFIRM / RELEASE.
 * Owned by the Application, so it outlives Activity recreation (rotation keeps selection,
 * hold, countdown and in-flight requests). Used on the UI thread only (thread confinement);
 * Connection delivers every callback there.
 */
public final class SeatSession implements Connection.SeatListener {

    public enum Phase { SELECT, HELD, BOOKED }

    public enum Notice {
        JUST_TAKEN,    // a selected seat was taken by someone else
        HOLD_RAN_OUT,  // countdown reached 0 / the server freed my hold
        SIX_MAX,       // local refusal of a 7th seat
        HOLD_GONE      // after a reconnect the server no longer has my hold
    }

    public interface Listener {
        void onSessionChanged();
        void onNotice(Notice notice, List<String> seats);
        /** Seats to animate: booked live (flash) and newly held by others. */
        void onLiveChanges(ShowtimeState.Changes changes);
    }

    public final String stId;
    private final Connection conn;
    private final WireLog log;
    private final LongSupplier elapsed;  // SystemClock.elapsedRealtime() on Android: monotonic
    private final ShowtimeState state;
    private Listener listener;
    private boolean subscribed;

    private Phase phase = Phase.SELECT;
    private Hold hold;
    private long holdDeadline;   // elapsed-clock ms
    private long holdTtl;
    private String bookingId;
    private List<String> bookedSeats = Collections.emptyList();
    private List<String> lastLost = Collections.emptyList();
    private boolean holdBusy, confirmBusy, releaseBusy;

    public SeatSession(String stId, Connection conn, WireLog log, LongSupplier elapsedMs) {
        this.stId = stId;
        this.conn = conn;
        this.log = log;
        this.elapsed = elapsedMs;
        this.state = new ShowtimeState(stId);
    }

    // ---------------------------------------------------------------- attach / detach

    /** Activity started (create, rotation or resume): re-subscribe for a fresh snapshot. */
    public void attach(Listener l) {
        listener = l;
        subscribed = true;
        conn.subscribe(stId, this);
        tick();
    }

    /** Activity stopped. Unless it is only rotating, stop the pushes while in the background. */
    public void detach(Listener l, boolean changingConfigurations) {
        if (listener == l) listener = null;
        if (!changingConfigurations && subscribed) {
            subscribed = false;
            conn.unsubscribe(stId);
        }
    }

    // ---------------------------------------------------------------- getters

    public ShowtimeState state() { return state; }
    public Phase phase() { return phase; }
    public Hold currentHold() { return hold; }
    public String bookingId() { return bookingId; }
    public List<String> bookedSeats() { return bookedSeats; }
    public List<String> lastLostSeats() { return lastLost; }
    public boolean isHoldBusy() { return holdBusy; }
    public boolean isConfirmBusy() { return confirmBusy; }
    public boolean isReleaseBusy() { return releaseBusy; }
    public long holdTtlMs() { return holdTtl; }

    /** Milliseconds left on my hold, from the server's ttlMs and the monotonic clock. */
    public long remainingMs() {
        return phase == Phase.HELD ? Math.max(0, holdDeadline - elapsed.getAsLong()) : 0;
    }

    // ---------------------------------------------------------------- user actions

    public void tap(String id) {
        if (phase == Phase.HELD || !state.hasSnapshot()) return;
        if (phase == Phase.BOOKED) {
            phase = Phase.SELECT;
            state.clearSelection();
        }
        ShowtimeState.Toggle t = state.toggle(id);
        if (t == ShowtimeState.Toggle.LIMIT) {
            log.add(WireLog.Kind.LOCAL, "local: refused 7th seat " + id + " (max "
                    + Protocol.MAX_SEATS_PER_HOLD + " per hold)");
            notice(Notice.SIX_MAX, Collections.singletonList(id));
        }
        changed();
    }

    /** HOLD_EXISTS detail "holdId:msLeft:seat;seat" (null when absent or malformed). */
    static Hold parseExisting(String detail, String stId) {
        if (detail == null) return null;
        String[] p = detail.trim().split(":");
        if (p.length != 3 || p[0].isEmpty() || p[2].isEmpty()) return null;
        try {
            long ms = Long.parseLong(p[1]);
            if (ms <= 0) return null;
            List<String> seats = new ArrayList<>();
            for (String s : p[2].split(";")) if (!s.isEmpty()) seats.add(s);
            return new Hold(p[0], stId, seats, ms);
        } catch (NumberFormatException nfe) {
            return null;
        }
    }

    private Hold parseExisting(String detail) { return parseExisting(detail, stId); }

    public void hold() {
        List<String> seats = state.selection();
        if (holdBusy || phase != Phase.SELECT || seats.isEmpty()) return;
        holdBusy = true;
        state.setHoldInFlight(seats);
        changed();
        conn.hold(stId, seats).whenComplete((h, ex) -> {
            holdBusy = false;
            if (ex == null) {
                hold = h;
                holdTtl = h.ttlMs;
                holdDeadline = elapsed.getAsLong() + h.ttlMs;
                state.markHeld(h.seats);
                phase = Phase.HELD;
            } else {
                ShowtimeState.Changes c = state.holdFailed();
                ServerError e = serverError(ex);
                Hold mine = e != null && Protocol.HOLD_EXISTS.equals(e.code) ? parseExisting(e.detail) : null;
                if (mine != null) {
                    // T-40: my other phone holds seats here; take over that hold so this phone can confirm it.
                    hold = mine;
                    holdTtl = mine.ttlMs;
                    holdDeadline = elapsed.getAsLong() + mine.ttlMs;
                    state.clearSelection();
                    state.markHeld(mine.seats);
                    phase = Phase.HELD;
                    log.add(WireLog.Kind.LOCAL, "local: took over hold " + mine.holdId + " ("
                            + String.join(",", mine.seats) + ") from my other session");
                    changed();
                    return;
                }
                if (e != null && Protocol.SEAT_UNAVAILABLE.equals(e.code)) {
                    // Drop the blocking seats; keep the rest selected (states-board wording).
                    List<String> blocked = new ArrayList<>();
                    for (String s : e.detail.split(",")) if (!s.isEmpty()) blocked.add(s);
                    for (String s : blocked) if (state.isSelected(s)) state.toggle(s);
                }
                if (!c.takenFromSelection.isEmpty()) notice(Notice.JUST_TAKEN, c.takenFromSelection);
            }
            changed();
        });
    }

    /** Disabled while in flight: a double tap makes one booking. */
    public void confirm() {
        if (confirmBusy || releaseBusy || hold == null || phase != Phase.HELD) return;
        confirmBusy = true;
        Hold h = hold;
        changed();
        conn.confirm(h.holdId).whenComplete((id, ex) -> {
            confirmBusy = false;
            if (ex == null) {
                bookingId = id;
                bookedSeats = h.seats;
                state.markBooked(h.seats);
                hold = null;
                phase = Phase.BOOKED;
            } else {
                ServerError e = serverError(ex);
                if (e != null && (Protocol.HOLD_EXPIRED.equals(e.code) || Protocol.NOT_FOUND.equals(e.code)
                        || Protocol.NOT_OWNER.equals(e.code))) {
                    lastLost = h.seats;
                    state.markReleased(h.seats);
                    hold = null;
                    phase = Phase.SELECT;
                } else {
                    tick();  // timeout: keep the hold while the countdown still runs
                }
            }
            changed();
        });
    }

    public void release() {
        if (releaseBusy || confirmBusy || hold == null) return;
        releaseBusy = true;
        Hold h = hold;
        changed();
        conn.release(h.holdId).whenComplete((v, ex) -> {
            releaseBusy = false;
            ServerError e = serverError(ex);
            if (ex == null || (e != null && Protocol.NOT_FOUND.equals(e.code))) {
                state.markReleased(h.seats);
                hold = null;
                phase = Phase.SELECT;
            }
            changed();
        });
    }

    public void bookMore() {
        phase = Phase.SELECT;
        state.clearSelection();
        changed();
    }

    /** "Select them again" after a hold ran out. */
    public void selectAgain() {
        if (phase != Phase.SELECT) return;
        state.select(lastLost);
        changed();
    }

    /** Called every frame/second by the UI and on attach: client-side end of the countdown. */
    public void tick() {
        if (phase == Phase.HELD && !confirmBusy && hold != null && remainingMs() <= 0) {
            loseHold(Notice.HOLD_RAN_OUT, hold.seats);
        }
    }

    // ---------------------------------------------------------------- pushes

    @Override
    public void onSnapshot(Snapshot s) {
        ShowtimeState.Changes c = state.applySnapshot(s);
        if (phase == Phase.HELD && hold != null && !confirmBusy) {
            boolean stillMine = true;
            for (String id : hold.seats) if (state.state(id) != Protocol.HELD_BY_ME) stillMine = false;
            if (!stillMine) {
                loseHold(remainingMs() <= 0 ? Notice.HOLD_RAN_OUT : Notice.HOLD_GONE, hold.seats);
                return;
            }
        }
        if (!c.takenFromSelection.isEmpty()) notice(Notice.JUST_TAKEN, c.takenFromSelection);
        changed();
    }

    @Override
    public void onEvent(SeatEvent e) {
        ShowtimeState.Changes c = state.applyEvent(e);
        if (!c.takenFromSelection.isEmpty()) notice(Notice.JUST_TAKEN, c.takenFromSelection);
        if (!c.lostHold.isEmpty() && phase == Phase.HELD && hold != null && !confirmBusy) {
            loseHold(Notice.HOLD_RAN_OUT, hold.seats);
            return;
        }
        Listener l = listener;
        if (l != null && !c.isEmpty()) l.onLiveChanges(c);
        changed();
    }

    // ---------------------------------------------------------------- helpers

    private void loseHold(Notice n, List<String> seats) {
        lastLost = seats;
        state.markReleased(seats);
        hold = null;
        phase = Phase.SELECT;
        notice(n, seats);
        changed();
    }

    private void notice(Notice n, List<String> seats) {
        Listener l = listener;
        if (l != null) l.onNotice(n, new ArrayList<>(seats));
    }

    private void changed() {
        Listener l = listener;
        if (l != null) l.onSessionChanged();
    }

    static ServerError serverError(Throwable ex) {
        Throwable t = ex;
        while (t instanceof CompletionException && t.getCause() != null) t = t.getCause();
        return t instanceof ServerError ? (ServerError) t : null;
    }
}
