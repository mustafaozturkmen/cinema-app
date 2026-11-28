package edu.boun.cinema.app.net;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The seat map as a projection of the server's state, plus the only local state: the user's
 * selection before HOLD. Confined to one thread (the UI thread); not thread-safe by design.
 */
public final class ShowtimeState {

    /** What changed in one apply, so the UI can animate and explain it. */
    public static final class Changes {
        public final List<String> takenFromSelection = new ArrayList<>();  // "E6 was just taken"
        public final List<String> lostHold = new ArrayList<>();            // my held seats went F
        public final List<String> bookedLive = new ArrayList<>();          // flash once
        public final List<String> heldLive = new ArrayList<>();

        public boolean isEmpty() {
            return takenFromSelection.isEmpty() && lostHold.isEmpty() && bookedLive.isEmpty()
                    && heldLive.isEmpty();
        }
    }

    public enum Toggle { ADDED, REMOVED, LIMIT, NOT_FREE, UNKNOWN }

    public final String stId;
    private SeatPlan plan;
    private char[] states;  // effective, viewer's side: F H B M Y
    private long seq = -1;
    private final Set<String> mineHeld = new HashSet<>();
    private final Set<String> mineBooked = new HashSet<>();
    private final LinkedHashSet<String> selection = new LinkedHashSet<>();
    // Seats of my HOLD that is still in flight: their H event may beat the OK reply.
    private final Set<String> holdInFlight = new HashSet<>();

    public ShowtimeState(String stId) {
        this.stId = stId;
    }

    public boolean hasSnapshot() { return plan != null; }

    public SeatPlan plan() { return plan; }

    public long seq() { return seq; }

    /** Effective state of seat i in plan order. */
    public char state(int i) { return states[i]; }

    public char state(String id) {
        int i = plan == null ? -1 : plan.indexOf(id);
        return i < 0 ? Protocol.FREE : states[i];
    }

    public boolean isSelected(String id) { return selection.contains(id); }

    public List<String> selection() { return Codec.sortSeats(selection); }

    public Set<String> mineHeld() { return new HashSet<>(mineHeld); }

    public Changes applySnapshot(Snapshot s) {
        Changes c = new Changes();
        plan = s.plan;
        states = s.states.toCharArray();
        seq = s.seq;
        // The snapshot is the truth: my holds/bookings are whatever it marks M/Y.
        for (String id : new ArrayList<>(mineHeld)) {
            if (state(id) != Protocol.HELD_BY_ME) {
                mineHeld.remove(id);
                c.lostHold.add(id);
            }
        }
        for (int i = 0; i < plan.size; i++) {
            if (states[i] == Protocol.HELD_BY_ME) mineHeld.add(plan.id(i));
            if (states[i] == Protocol.BOOKED_BY_ME) mineBooked.add(plan.id(i));
        }
        dropUnavailableSelection(c);
        return c;
    }

    /** Applies an in-order EVENT (Connection already filtered duplicates and gaps). */
    public Changes applyEvent(SeatEvent e) {
        Changes c = new Changes();
        if (plan == null || e.seq <= seq) return c;
        seq = e.seq;
        for (String id : e.seats) {
            int i = plan.indexOf(id);
            if (i < 0) continue;
            char prev = states[i];
            char next;
            switch (e.state) {
                case Protocol.HELD:
                    next = mineHeld.contains(id) ? Protocol.HELD_BY_ME : Protocol.HELD;
                    if (next == Protocol.HELD && !holdInFlight.contains(id)) c.heldLive.add(id);
                    break;
                case Protocol.BOOKED:
                    // Only the owner can confirm a hold, so M → B means it is my booking.
                    if (prev == Protocol.HELD_BY_ME || mineBooked.contains(id)) {
                        next = Protocol.BOOKED_BY_ME;
                        mineHeld.remove(id);
                        mineBooked.add(id);
                    } else {
                        next = Protocol.BOOKED;
                        c.bookedLive.add(id);
                    }
                    break;
                default:
                    next = Protocol.FREE;
                    if (mineHeld.remove(id)) c.lostHold.add(id);
                    mineBooked.remove(id);
                    break;
            }
            states[i] = next;
        }
        dropUnavailableSelection(c);
        return c;
    }

    /** A HOLD for these seats was sent; until its reply they stay selected even if shown H. */
    public void setHoldInFlight(Collection<String> seats) {
        holdInFlight.clear();
        holdInFlight.addAll(seats);
    }

    /** The HOLD failed: seats someone else took now leave the selection. */
    public Changes holdFailed() {
        holdInFlight.clear();
        Changes c = new Changes();
        dropUnavailableSelection(c);
        return c;
    }

    /** HOLD OK: the seats are mine (the EVENT may come before or after this reply). */
    public void markHeld(Collection<String> seats) {
        holdInFlight.clear();
        mineHeld.clear();
        for (String id : seats) {
            mineHeld.add(id);
            selection.remove(id);
            int i = plan == null ? -1 : plan.indexOf(id);
            if (i >= 0 && states[i] != Protocol.BOOKED && states[i] != Protocol.BOOKED_BY_ME) {
                states[i] = Protocol.HELD_BY_ME;
            }
        }
    }

    /** CONFIRM OK. */
    public void markBooked(Collection<String> seats) {
        for (String id : seats) {
            mineHeld.remove(id);
            mineBooked.add(id);
            int i = plan == null ? -1 : plan.indexOf(id);
            if (i >= 0) states[i] = Protocol.BOOKED_BY_ME;
        }
    }

    /** RELEASE OK, or the client-side countdown ran out. */
    public void markReleased(Collection<String> seats) {
        for (String id : seats) {
            mineHeld.remove(id);
            int i = plan == null ? -1 : plan.indexOf(id);
            if (i >= 0 && states[i] == Protocol.HELD_BY_ME) states[i] = Protocol.FREE;
        }
    }

    public Toggle toggle(String id) {
        if (plan == null || !plan.contains(id)) return Toggle.UNKNOWN;
        if (selection.remove(id)) return Toggle.REMOVED;
        if (state(id) != Protocol.FREE) return Toggle.NOT_FREE;
        if (selection.size() >= Protocol.MAX_SEATS_PER_HOLD) return Toggle.LIMIT;
        selection.add(id);
        return Toggle.ADDED;
    }

    public void clearSelection() { selection.clear(); }

    /** Re-select seats (e.g. "Select them again" after a hold ran out), if still free. */
    public void select(Collection<String> ids) {
        for (String id : ids) {
            if (selection.size() >= Protocol.MAX_SEATS_PER_HOLD) break;
            if (plan != null && plan.contains(id) && state(id) == Protocol.FREE) selection.add(id);
        }
    }

    private void dropUnavailableSelection(Changes c) {
        for (String id : new ArrayList<>(selection)) {
            if (holdInFlight.contains(id) && state(id) == Protocol.HELD) continue;
            if (state(id) != Protocol.FREE) {
                selection.remove(id);
                c.takenFromSelection.add(id);
            }
        }
    }

    public int count(char st) {
        int n = 0;
        if (states != null) for (char ch : states) if (ch == st) n++;
        return n;
    }
}
