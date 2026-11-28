package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class CodecTest {

    @Test
    public void percentEncodingRoundTrips() {
        for (String s : new String[] {"Arctic drama", "a:b,c d", "Boğaziçi Şen", "100% & more", "plain", ""}) {
            String enc = Codec.encode(s);
            assertFalse(enc.contains(" "));
            assertFalse(enc.contains(","));
            assertFalse(enc.contains(":"));
            assertEquals(s, Codec.decode(enc));
        }
        assertEquals("Arctic%20drama", Codec.encode("Arctic drama"));
        assertEquals("The Long Interval", Codec.decode("The%20Long%20Interval"));
        assertEquals("a b", Codec.decode("a+b"));  // tolerate URLEncoder's '+'
    }

    @Test
    public void formatsRequests() {
        assertEquals("HOLD r17 st1 E6,E7", Codec.request("HOLD", "r17", "st1", Codec.joinSeats(Arrays.asList("E7", "E6"))));
        assertEquals("MOVIES r1", Codec.request("MOVIES", "r1"));
        assertEquals(Arrays.asList("A2", "A10", "B1"), Codec.sortSeats(Arrays.asList("B1", "A10", "A2")));
        assertEquals("E6 and E7", Codec.humanSeats(Arrays.asList("E7", "E6")));
        assertEquals("E5, E6 and E7", Codec.humanSeats(Arrays.asList("E7", "E5", "E6")));
        assertEquals("ab12…", Codec.maskToken("ab12cdef"));
    }

    @Test
    public void parsesOkErrEventBusy() throws Exception {
        Codec.Line ok = Codec.parseLine("OK r17 h42 30000");
        assertEquals(Codec.Line.Kind.OK, ok.kind);
        assertEquals("r17", ok.reqId);
        assertEquals("h42", ok.field(0));
        assertEquals("30000", ok.field(1));
        assertEquals("", ok.field(5));

        Codec.Line err = Codec.parseLine("ERR r18 SEAT_UNAVAILABLE E6,E7");
        assertEquals(Codec.Line.Kind.ERR, err.kind);
        assertEquals("SEAT_UNAVAILABLE", err.code);
        assertEquals("E6,E7", err.detail);
        assertEquals("", Codec.parseLine("ERR r19 HOLD_EXISTS").detail);
        assertEquals("bad thing here", Codec.parseLine("ERR r19 BAD_REQUEST bad thing here").detail);

        Codec.Line ev = Codec.parseLine("EVENT st1 44 H E6,E7\r");
        SeatEvent e = Codec.parseEvent(ev);
        assertEquals("st1", e.stId);
        assertEquals(44, e.seq);
        assertEquals('H', e.state);
        assertEquals(Arrays.asList("E6", "E7"), e.seats);

        assertEquals(Codec.Line.Kind.BUSY, Codec.parseLine("BUSY").kind);
        for (String bad : new String[] {"", "HELLO x", "OK", "ERR r1", "EVENT st1 4"}) {
            try {
                Codec.parseLine(bad);
                fail("accepted " + bad);
            } catch (ProtocolException expected) {
                // ok
            }
        }
        try {
            Codec.parseEvent(Codec.parseLine("EVENT st1 4 M E1"));
            fail("M is never sent in EVENT");
        } catch (ProtocolException expected) {
            // ok
        }
    }

    @Test
    public void parsesReplies() throws Exception {
        List<Movie> movies = Codec.parseMovies(Codec.parseLine(
                "OK r2 m1:Northbound:Arctic%20drama:118:northbound,m3:The%20Long%20Interval:Noir%20thriller:126:long-interval"));
        assertEquals(2, movies.size());
        assertEquals("The Long Interval", movies.get(1).title);
        assertEquals("Noir thriller", movies.get(1).genre);
        assertEquals(126, movies.get(1).minutes);
        assertEquals("long-interval", movies.get(1).theme);
        assertEquals("1 h 58 min", movies.get(0).durationText());

        List<Showtime> sts = Codec.parseShowtimes("m1", Codec.parseLine("OK r3 st1:1765049400000:Hall%202:62:88,st2:1765062900000:2:5:88"));
        assertEquals(2, sts.size());
        assertEquals("Hall 2", sts.get(0).hallText());
        assertEquals("Hall 2", sts.get(1).hallText());
        assertEquals(1765049400000L, sts.get(0).startEpochMs);
        assertEquals(5, sts.get(1).freeSeats);
        assertEquals("m1", sts.get(1).movieId);

        assertTrue(Codec.parseMovies(Codec.parseLine("OK r4")).isEmpty());
        assertTrue(Codec.parseBookings(Codec.parseLine("OK r4 ")).isEmpty());

        List<Booking> b = Codec.parseBookings(Codec.parseLine("OK r5 b18:st1:E7;E6,b9:st4:H4"));
        assertEquals(2, b.size());
        assertEquals(Arrays.asList("E6", "E7"), b.get(0).seats);
        assertEquals("st4", b.get(1).stId);

        StringBuilder states = new StringBuilder();
        for (int i = 0; i < 88; i++) states.append(i == 0 ? 'M' : i == 1 ? 'Y' : 'F');
        Snapshot s = Codec.parseSnapshot("st1", Codec.parseLine("OK r6 43 " + Protocol.DEFAULT_PLAN + " " + states));
        assertEquals(43, s.seq);
        assertEquals(88, s.plan.size);
        assertEquals('M', s.states.charAt(0));

        Hold h = Codec.parseHold("st1", Arrays.asList("E7", "E6"), Codec.parseLine("OK r7 h42 30000"));
        assertEquals("h42", h.holdId);
        assertEquals(30000, h.ttlMs);
        assertEquals(Arrays.asList("E6", "E7"), h.seats);
    }

    @Test(expected = ProtocolException.class)
    public void snapshotLengthMustMatchPlan() throws Exception {
        Codec.parseSnapshot("st1", Codec.parseLine("OK r6 1 " + Protocol.DEFAULT_PLAN + " FFF"));
    }

    @Test
    public void validatesUsernames() {
        assertTrue(Protocol.isValidUsername("mustafa"));
        assertTrue(Protocol.isValidUsername("a_1"));
        assertFalse(Protocol.isValidUsername("ab"));
        assertFalse(Protocol.isValidUsername("has space"));
        assertFalse(Protocol.isValidUsername("abcdefghijklmnopqrstu"));
        assertTrue(Protocol.isMutating("CONFIRM"));
        assertFalse(Protocol.isMutating("SUBSCRIBE"));
    }
}
