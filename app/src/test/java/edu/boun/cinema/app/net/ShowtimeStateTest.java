package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class ShowtimeStateTest {

    private static Snapshot snap(long seq, String overrides) {
        SeatPlan plan = SeatPlan.parse(Protocol.DEFAULT_PLAN);
        char[] st = new char[plan.size];
        Arrays.fill(st, 'F');
        // overrides: "E6=B,E7=M"
        if (!overrides.isEmpty()) {
            for (String kv : overrides.split(",")) {
                String[] p = kv.split("=");
                st[plan.indexOf(p[0])] = p[1].charAt(0);
            }
        }
        return new Snapshot("st1", seq, plan, new String(st));
    }

    private static SeatEvent ev(long seq, char state, String... seats) {
        return new SeatEvent("st1", seq, state, Arrays.asList(seats));
    }

    @Test
    public void seqTrackerIgnoresDuplicatesAndFindsGaps() {
        SeqTracker t = new SeqTracker();
        assertEquals(SeqTracker.Verdict.NO_SNAPSHOT, t.offer(1));
        t.reset(43);
        assertEquals(SeqTracker.Verdict.DUPLICATE, t.offer(41));
        assertEquals(SeqTracker.Verdict.DUPLICATE, t.offer(43));
        assertEquals(SeqTracker.Verdict.APPLY, t.offer(44));
        assertEquals(44, t.last());
        assertEquals(SeqTracker.Verdict.DUPLICATE, t.offer(44));
        assertEquals(SeqTracker.Verdict.GAP, t.offer(46));
        assertEquals(44, t.last());  // a gap does not advance
    }

    @Test
    public void eventsUpdateTheMapAndClearTakenSelection() {
        ShowtimeState s = new ShowtimeState("st1");
        s.applySnapshot(snap(43, "C4=B"));
        assertEquals(ShowtimeState.Toggle.ADDED, s.toggle("E5"));
        assertEquals(ShowtimeState.Toggle.ADDED, s.toggle("E6"));
        assertEquals(ShowtimeState.Toggle.NOT_FREE, s.toggle("C4"));

        ShowtimeState.Changes c = s.applyEvent(ev(44, 'H', "E5"));
        assertEquals(Collections.singletonList("E5"), c.takenFromSelection);
        assertEquals('H', s.state("E5"));
        assertEquals(Collections.singletonList("E6"), s.selection());

        // A stale event is ignored.
        c = s.applyEvent(ev(44, 'F', "E5"));
        assertTrue(c.isEmpty());
        assertEquals('H', s.state("E5"));

        c = s.applyEvent(ev(45, 'B', "E5"));
        assertEquals(Collections.singletonList("E5"), c.bookedLive);
        assertEquals('B', s.state("E5"));
        assertEquals(45, s.seq());
    }

    @Test
    public void ownHoldAndBookingShowAsMineWhicheverComesFirst() {
        ShowtimeState s = new ShowtimeState("st1");
        s.applySnapshot(snap(10, ""));
        s.toggle("E6");
        s.toggle("E7");
        s.setHoldInFlight(Arrays.asList("E6", "E7"));
        // The EVENT for my own HOLD beats the OK reply: no false "just taken".
        ShowtimeState.Changes c = s.applyEvent(ev(11, 'H', "E6", "E7"));
        assertTrue(c.takenFromSelection.isEmpty());
        s.markHeld(Arrays.asList("E6", "E7"));
        assertEquals('M', s.state("E6"));
        assertTrue(s.selection().isEmpty());

        // CONFIRM: the B event for my held seats means booked by me.
        s.applyEvent(ev(12, 'B', "E6", "E7"));
        assertEquals('Y', s.state("E7"));

        // CANCEL frees them.
        s.applyEvent(ev(13, 'F', "E6", "E7"));
        assertEquals('F', s.state("E6"));
    }

    @Test
    public void heldSeatGoingFreeIsALostHold() {
        ShowtimeState s = new ShowtimeState("st1");
        s.applySnapshot(snap(5, "A1=M,A2=M"));
        assertTrue(s.mineHeld().contains("A1"));
        ShowtimeState.Changes c = s.applyEvent(ev(6, 'F', "A1", "A2"));
        assertEquals(Arrays.asList("A1", "A2"), c.lostHold);
        // A snapshot without my M seats also reports the lost hold.
        s.applySnapshot(snap(7, "B1=M"));
        c = s.applySnapshot(snap(8, ""));
        assertEquals(Collections.singletonList("B1"), c.lostHold);
    }

    @Test
    public void selectionIsCappedAtSix() {
        ShowtimeState s = new ShowtimeState("st1");
        s.applySnapshot(snap(1, ""));
        for (String id : new String[] {"D1", "D2", "D3", "D4", "D5", "D6"}) {
            assertEquals(ShowtimeState.Toggle.ADDED, s.toggle(id));
        }
        assertEquals(ShowtimeState.Toggle.LIMIT, s.toggle("D7"));
        assertEquals(ShowtimeState.Toggle.REMOVED, s.toggle("D1"));
        assertFalse(s.isSelected("D1"));
        assertEquals(ShowtimeState.Toggle.UNKNOWN, s.toggle("Z9"));
    }
}
