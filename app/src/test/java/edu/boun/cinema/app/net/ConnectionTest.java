package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Connection against FakeServer over real sockets. */
public class ConnectionTest {

    private FakeServer server;
    private Connection conn;
    private WireLog log;
    private ExecutorService ui;  // stands in for the main Looper: one serial thread
    private final BlockingQueue<Connection.State> states = new LinkedBlockingQueue<>();

    @Before
    public void setUp() throws Exception {
        server = new FakeServer();
        log = new WireLog();
        ui = Executors.newSingleThreadExecutor();
        Connection.Options o = new Connection.Options();
        o.timeoutMs = 200;
        o.maxRetries = 4;
        o.backoffBaseMs = 50;
        o.backoffMaxMs = 200;
        o.connectTimeoutMs = 500;
        conn = new Connection(log, ui, o);
        conn.addListener(new Connection.Listener() {
            @Override
            public void onState(Connection.State s) {
                states.add(s);
            }
        });
    }

    @After
    public void tearDown() {
        conn.shutdown();
        server.close();
        ui.shutdownNow();
    }

    private void loginAs(String name) throws Exception {
        conn.start("127.0.0.1", server.port());
        assertEquals("tok" + name, conn.login(name).get(3, TimeUnit.SECONDS));
        assertTrue(conn.isLoggedIn());
    }

    private Connection.State awaitStatus(Connection.Status st) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            Connection.State s = states.poll(100, TimeUnit.MILLISECONDS);
            if (s != null && s.status == st) return s;
        }
        throw new AssertionError("never reached " + st);
    }

    private static String reqId(String line) {
        return line.split(" ")[1];
    }

    /** C2: with several ports the phone fails over to another server when its server dies. */
    @Test
    public void failsOverToTheOtherClusterPort() throws Exception {
        FakeServer other = new FakeServer();
        try {
            conn.start("127.0.0.1", Arrays.asList(server.port(), other.port()));
            assertEquals("tokbob", conn.login("bob").get(3, TimeUnit.SECONDS));
            int first = awaitStatus(Connection.Status.ONLINE).port;
            assertTrue(first == server.port() || first == other.port());
            int second = first == server.port() ? other.port() : server.port();
            (first == server.port() ? server : other).close();
            long end = System.currentTimeMillis() + 5000;
            Connection.State s;
            do {
                s = awaitStatus(Connection.Status.ONLINE);
            } while (s.port != second && System.currentTimeMillis() < end);
            assertEquals(second, s.port);
            boolean logged = false;
            for (WireLog.Entry e : log.snapshot()) if (e.text.contains("connected to 127.0.0.1:" + second)) logged = true;
            assertTrue("wire log names the new port", logged);
        } finally {
            other.close();
        }
    }

    /**
     * C2 over adb reverse: the dead server's port still accepts TCP (the relay does) and closes at once.
     * That must count as unreachable, so the phone moves on to the other port.
     */
    @Test
    public void failsOverWhenADeadPortAcceptsThenCloses() throws Exception {
        FakeServer other = new FakeServer();
        java.net.ServerSocket relay = null;
        Thread relayThread = null;
        try {
            conn.start("127.0.0.1", Arrays.asList(server.port(), other.port()));
            assertEquals("tokbob", conn.login("bob").get(3, TimeUnit.SECONDS));
            int first = awaitStatus(Connection.Status.ONLINE).port;
            int second = first == server.port() ? other.port() : server.port();
            (first == server.port() ? server : other).close();
            relay = new java.net.ServerSocket();
            relay.setReuseAddress(true);
            relay.bind(new java.net.InetSocketAddress("127.0.0.1", first));
            final java.net.ServerSocket rs = relay;
            relayThread = new Thread(() -> {
                while (!rs.isClosed()) {
                    try {
                        rs.accept().close();
                    } catch (java.io.IOException e) {
                        return;
                    }
                }
            });
            relayThread.start();
            long end = System.currentTimeMillis() + 5000;
            Connection.State s;
            do {
                s = awaitStatus(Connection.Status.ONLINE);
            } while (s.port != second && System.currentTimeMillis() < end);
            assertEquals(second, s.port);
        } finally {
            if (relay != null) relay.close();
            if (relayThread != null) relayThread.join(1000);
            other.close();
        }
    }

    @Test
    public void loginAndReadRequests() throws Exception {
        loginAs("alice");
        List<Movie> m = conn.movies().get(3, TimeUnit.SECONDS);
        assertEquals("Paper Moons", m.get(1).title);
        assertEquals(1, conn.showtimes("m1").get(3, TimeUnit.SECONDS).size());
        assertEquals(Arrays.asList("E6", "E7"), conn.myBookings().get(3, TimeUnit.SECONDS).get(0).seats);
        // The wire log shows the request and the reply with its round trip, token masked.
        boolean sawLogin = false;
        for (WireLog.Entry e : log.snapshot()) {
            if (e.text.contains("tokalice")) fail("token not masked: " + e.text);
            if (e.kind == WireLog.Kind.OK && e.text.matches("← OK \\S+ toka… · \\d+ ms")) sawLogin = true;
        }
        assertTrue(sawLogin);
    }

    @Test
    public void readRequestTimesOutAfterTheTimeout() throws Exception {
        loginAs("bob");
        server.handler = (c, line) -> line.startsWith("MOVIES");  // swallow MOVIES, never reply
        long t0 = System.nanoTime();
        try {
            conn.movies().get(3, TimeUnit.SECONDS);
            fail("expected a timeout");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof TimeoutException);
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertTrue("timed out after " + ms + " ms", ms >= 180 && ms < 2000);
        assertEquals(1, countReceived("MOVIES"));  // reads are not retried
    }

    private int countReceived(String prefix) {
        int n = 0;
        for (String s : server.received) if (s.substring(s.indexOf('|') + 1).startsWith(prefix)) n++;
        return n;
    }

    @Test
    public void mutatingRequestIsRetriedWithTheSameReqId() throws Exception {
        loginAs("carol");
        AtomicInteger confirms = new AtomicInteger();
        // Lose the first CONFIRM reply, but keep the link alive with an EVENT so it is a plain retry.
        server.handler = (c, line) -> {
            if (line.startsWith("CONFIRM") && confirms.getAndIncrement() == 0) {
                c.send("EVENT st9 1 F A1");
                return true;
            }
            return false;
        };
        assertEquals("b18", conn.confirm("h42").get(5, TimeUnit.SECONDS));
        List<String> sent = new ArrayList<>();
        for (String s : server.received) {
            String line = s.substring(s.indexOf('|') + 1);
            if (line.startsWith("CONFIRM")) sent.add(line);
        }
        assertEquals(2, sent.size());
        assertEquals(reqId(sent.get(0)), reqId(sent.get(1)));
        assertEquals(sent.get(0), sent.get(1));
        boolean logged = false;
        for (WireLog.Entry e : log.snapshot()) if (e.text.contains("retry #1, same reqId")) logged = true;
        assertTrue(logged);
    }

    @Test
    public void reconnectResumesResubscribesAndResendsTheSameReqId() throws Exception {
        loginAs("dave");
        List<Snapshot> snaps = Collections.synchronizedList(new ArrayList<>());
        conn.subscribe("st1", listener(snaps, new ArrayList<>())).get(3, TimeUnit.SECONDS);
        AtomicInteger holds = new AtomicInteger();
        // The network drops right after the HOLD arrives (airplane mode, T-24).
        server.handler = (c, line) -> {
            if (line.startsWith("HOLD") && holds.getAndIncrement() == 0) {
                c.close();
                return true;
            }
            return false;
        };
        Hold h = conn.hold("st1", Arrays.asList("E7", "E6")).get(8, TimeUnit.SECONDS);
        assertEquals("h42", h.holdId);
        assertEquals(30000, h.ttlMs);
        // After the reconnect: RESUME with the token, the queued HOLD again, and SUBSCRIBE again.
        List<String> lines = new ArrayList<>();
        for (String s : server.received) lines.add(s.substring(s.indexOf('|') + 1));
        List<String> holdLines = new ArrayList<>();
        for (String l : lines) if (l.startsWith("HOLD")) holdLines.add(l);
        assertEquals(2, holdLines.size());
        assertEquals(holdLines.get(0), holdLines.get(1));
        assertTrue(holdLines.get(0).endsWith(" st1 E6,E7"));
        assertTrue(lines.contains("RESUME " + reqIdOf(lines, "RESUME") + " tokdave"));
        long subs = lines.stream().filter(l -> l.startsWith("SUBSCRIBE")).count();
        assertTrue(subs >= 2);
        waitFor(() -> snaps.size() >= 2);
    }

    private static String reqIdOf(List<String> lines, String cmd) {
        for (String l : lines) if (l.startsWith(cmd + " ")) return reqId(l);
        throw new AssertionError("no " + cmd);
    }

    @Test
    public void eventsAreAppliedInSeqOrderDuplicatesIgnoredGapsResubscribe() throws Exception {
        loginAs("erin");
        List<Snapshot> snaps = Collections.synchronizedList(new ArrayList<>());
        List<SeatEvent> events = Collections.synchronizedList(new ArrayList<>());
        Snapshot s0 = conn.subscribe("st1", listener(snaps, events)).get(3, TimeUnit.SECONDS);
        assertEquals(43, s0.seq);
        server.seq = 50;  // the re-SUBSCRIBE after the gap returns seq 50
        server.push("EVENT st1 44 H E6,E7");
        server.push("EVENT st1 44 H E6,E7");   // duplicate
        server.push("EVENT st1 41 F A1");      // old
        server.push("EVENT st1 46 B E6,E7");   // gap 44 → 46
        waitFor(() -> snaps.size() >= 2);
        server.push("EVENT st1 51 F E6,E7");
        waitFor(() -> events.size() >= 2);
        Thread.sleep(100);
        assertEquals(2, events.size());
        assertEquals(44, events.get(0).seq);
        assertEquals(51, events.get(1).seq);
        assertEquals(51, conn.lastSeq("st1"));
        String all = String.valueOf(textOf(log.snapshot()));
        assertTrue(all.contains("ignored (seq 44 ≤ 44)"));
        assertTrue(all.contains("ignored (seq 41 ≤ 44)"));
        assertTrue(all.contains("gap 44→46 → re-SUBSCRIBE"));
        assertEquals(2, countReceived("SUBSCRIBE"));
    }

    @Test
    public void eventsBeforeTheSnapshotAreReplayed() throws Exception {
        loginAs("fay");
        server.handler = (c, line) -> {
            if (line.startsWith("SUBSCRIBE")) {
                c.send("EVENT st1 43 H A1");  // already in the snapshot: dropped
                c.send("EVENT st1 44 H A2");  // after the snapshot: replayed
                c.send("OK " + reqId(line) + " 43 " + Protocol.DEFAULT_PLAN + " " + FakeServer.states("A1=H"));
                return true;
            }
            return false;
        };
        List<SeatEvent> events = Collections.synchronizedList(new ArrayList<>());
        conn.subscribe("st1", listener(new ArrayList<>(), events)).get(3, TimeUnit.SECONDS);
        waitFor(() -> events.size() == 1);
        assertEquals(44, events.get(0).seq);
    }

    @Test
    public void busyClosesThenTheClientBacksOffAndRetries() throws Exception {
        server.busy = true;
        AtomicInteger busyCalls = new AtomicInteger();
        conn.addListener(new Connection.Listener() {
            @Override
            public void onBusy() {
                busyCalls.incrementAndGet();
            }
        });
        conn.start("127.0.0.1", server.port());
        Connection.State st = awaitStatus(Connection.Status.BUSY);
        assertTrue(st.retryInMs > 0);
        waitFor(() -> busyCalls.get() >= 1);
        server.busy = false;
        awaitStatus(Connection.Status.ONLINE);
        assertEquals("tokgus", conn.login("gus").get(3, TimeUnit.SECONDS));
        assertTrue(textOf(log.snapshot()).contains("← BUSY"));
    }

    @Test
    public void serverRestartLogsInAgainAndBacksOff() throws Exception {
        loginAs("hana");
        AtomicInteger renewed = new AtomicInteger();
        conn.addListener(new Connection.Listener() {
            @Override
            public void onSessionRenewed(String u) {
                renewed.incrementAndGet();
            }
        });
        int port = server.port();
        server.close();
        Connection.State off = awaitStatus(Connection.Status.OFFLINE);
        assertTrue(off.retryInMs >= 50 && off.retryInMs <= 200);
        // Backoff grows 50 → 100 → 200 (capped) while the server is down.
        Thread.sleep(500);
        server = new FakeServer(port);  // a restarted server forgot every token
        awaitStatus(Connection.Status.ONLINE);
        waitFor(() -> renewed.get() == 1);
        assertTrue(conn.isLoggedIn());
        String all = textOf(log.snapshot());
        assertTrue(all.contains("UNAUTHORIZED"));
        assertTrue(all.contains("reconnect in 100 ms"));
        assertTrue(all.contains("reconnect in 200 ms"));
        assertEquals(Arrays.asList("E6", "E7"), conn.myBookings().get(3, TimeUnit.SECONDS).get(0).seats);
    }

    @Test
    public void localRefusalsNeverReachTheServer() throws Exception {
        loginAs("ivan");
        try {
            conn.hold("st1", Arrays.asList("A1", "A2", "A3", "A4", "A5", "A6", "A7")).get(2, TimeUnit.SECONDS);
            fail();
        } catch (ExecutionException e) {
            assertEquals(Protocol.TOO_MANY_SEATS, ((ServerError) e.getCause()).code);
        }
        assertEquals(0, countReceived("HOLD"));
        assertTrue(textOf(log.snapshot()).contains("local: refused HOLD of 7 seats"));
    }

    private static Connection.SeatListener listener(List<Snapshot> snaps, List<SeatEvent> events) {
        return new Connection.SeatListener() {
            @Override
            public void onSnapshot(Snapshot s) {
                snaps.add(s);
            }

            @Override
            public void onEvent(SeatEvent e) {
                events.add(e);
            }
        };
    }

    private static String textOf(List<WireLog.Entry> entries) {
        StringBuilder sb = new StringBuilder();
        for (WireLog.Entry e : entries) sb.append(e.text).append('\n');
        return sb.toString();
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!cond.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("condition not met in 5 s");
            Thread.sleep(10);
        }
    }
}
