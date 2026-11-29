package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** The booking flow on a fake server, with a fake monotonic clock. */
public class SeatSessionTest {

    private FakeServer server;
    private Connection conn;
    private ExecutorService ui;
    private final AtomicLong clock = new AtomicLong(1_000_000);
    private final List<SeatSession.Notice> notices = new ArrayList<>();
    private SeatSession session;

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        ui = Executors.newSingleThreadExecutor();
        WireLog log = new WireLog();
        Connection.Options o = new Connection.Options();
        o.timeoutMs = 200;
        o.backoffBaseMs = 50;
        o.backoffMaxMs = 200;
        conn = new Connection(log, ui, o);
        conn.start("127.0.0.1", server.port());
        conn.login("tester").get(3, TimeUnit.SECONDS);
        session = new SeatSession("st1", conn, log, clock::get);
        onUi(() -> session.attach(new SeatSession.Listener() {
            @Override
            public void onSessionChanged() {}

            @Override
            public void onNotice(SeatSession.Notice n, List<String> seats) {
                notices.add(n);
            }

            @Override
            public void onLiveChanges(ShowtimeState.Changes c) {}
        }));
        waitFor(() -> call(() -> session.state().hasSnapshot()));
    }

    @After
    public void tearDown() {
        conn.shutdown();
        server.close();
        ui.shutdownNow();
    }

    /** T-40: HOLD_EXISTS names my other phone's hold; this phone takes it over and can confirm it. */
    @Test
    public void holdExistsTakesOverMyOtherPhonesHold() throws Exception {
        server.handler = (c, line) -> {
            if (!line.startsWith("HOLD ")) return false;
            c.send("ERR " + line.split(" ")[1] + " HOLD_EXISTS h7:12000:E5;E6");
            return true;
        };
        onUi(() -> {
            session.tap("F1");
            session.hold();
        });
        waitFor(() -> call(() -> session.phase() == SeatSession.Phase.HELD));
        assertEquals("h7", call(() -> session.currentHold().holdId));
        assertEquals(12000, (long) call(() -> session.remainingMs()));
        assertEquals('M', (char) call(() -> session.state().state("E5")));
        assertEquals('F', (char) call(() -> session.state().state("F1")));
        onUi(() -> session.confirm());
        waitFor(() -> call(() -> session.phase() == SeatSession.Phase.BOOKED));
        assertTrue(server.received.stream().anyMatch(s -> s.contains("|CONFIRM ") && s.endsWith(" h7")));
    }

    @Test
    public void parseExistingRejectsMalformedDetail() {
        assertNull(SeatSession.parseExisting("", "st1"));
        assertNull(SeatSession.parseExisting("h7", "st1"));
        assertNull(SeatSession.parseExisting("h7:abc:E5", "st1"));
        assertNull(SeatSession.parseExisting("h7:0:E5", "st1"));
        assertEquals(2, SeatSession.parseExisting("h7:900:E5;E6", "st1").seats.size());
    }

    @Test
    public void doubleTapConfirmSendsOneConfirm() throws Exception {
        onUi(() -> {
            session.tap("E6");
            session.tap("E7");
            session.hold();
        });
        waitFor(() -> call(() -> session.phase() == SeatSession.Phase.HELD));
        assertEquals(30000, (long) call(() -> session.remainingMs()));
        onUi(() -> {
            session.confirm();
            session.confirm();  // second tap while in flight is ignored
        });
        waitFor(() -> call(() -> session.phase() == SeatSession.Phase.BOOKED));
        Thread.sleep(150);
        long confirms = server.received.stream().filter(s -> s.contains("|CONFIRM ")).count();
        assertEquals(1, confirms);
        assertEquals("b18", call(() -> session.bookingId()));
        assertEquals('Y', (char) call(() -> session.state().state("E6")));
    }

    @Test
    public void countdownUsesTheMonotonicClockAndServerTtl() throws Exception {
        onUi(() -> {
            session.tap("A1");
            session.hold();
        });
        waitFor(() -> call(() -> session.phase() == SeatSession.Phase.HELD));
        clock.addAndGet(29_000);
        assertEquals(1000, (long) call(() -> session.remainingMs()));
        clock.addAndGet(1_000);
        onUi(session::tick);
        assertEquals(SeatSession.Phase.SELECT, call(() -> session.phase()));
        assertNull(call(() -> session.currentHold()));
        assertTrue(call(() -> notices.contains(SeatSession.Notice.HOLD_RAN_OUT)));
        onUi(session::selectAgain);
        assertTrue(call(() -> session.state().isSelected("A1")));
    }

    @Test
    public void seventhSeatIsRefusedLocally() throws Exception {
        onUi(() -> {
            for (String id : new String[] {"D1", "D2", "D3", "D4", "D5", "D6", "D7"}) session.tap(id);
        });
        assertEquals(6, (int) call(() -> session.state().selection().size()));
        assertTrue(call(() -> notices.contains(SeatSession.Notice.SIX_MAX)));
    }

    private void onUi(Runnable r) throws Exception {
        ui.submit(r).get(3, TimeUnit.SECONDS);
    }

    private <T> T call(java.util.concurrent.Callable<T> c) {
        try {
            return ui.submit(c).get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!cond.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("condition not met in 5 s");
            Thread.sleep(10);
        }
    }
}
