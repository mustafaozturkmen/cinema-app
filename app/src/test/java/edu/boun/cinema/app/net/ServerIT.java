package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Drives two Connections against the real cinema-server. Skipped unless -Dcinema.it=true.
 *   ./gradlew testDebugUnitTest --tests '*ServerIT' -Dcinema.it=true
 * By default it starts ../cinema-server/server/build/libs/server.jar on a free port
 * (override with -Dcinema.it.jar=...), or uses a running server via -Dcinema.it.host/-Dcinema.it.port.
 */
public class ServerIT {

    private Process proc;
    private String host = "127.0.0.1";
    private int port;
    private final List<Connection> conns = new ArrayList<>();
    private final ExecutorService ui = Executors.newSingleThreadExecutor();

    @Before
    public void startServer() throws Exception {
        assumeTrue("set -Dcinema.it=true to run", Boolean.getBoolean("cinema.it"));
        if (System.getProperty("cinema.it.port") != null) {
            host = System.getProperty("cinema.it.host", "127.0.0.1");
            port = Integer.getInteger("cinema.it.port");
            return;
        }
        File jar = new File(System.getProperty("cinema.it.jar",
                "../../cinema-server/server/build/libs/server.jar"));
        assumeTrue("no server jar at " + jar.getAbsolutePath(), jar.isFile());
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        proc = new ProcessBuilder("java", "-jar", jar.getAbsolutePath(), "--quiet", "--port", String.valueOf(port))
                .redirectErrorStream(true)
                .redirectOutput(new File("build/server-it.log"))
                .start();
        long end = System.currentTimeMillis() + 15000;
        while (true) {
            try {
                Connection.probe(host, port, 500);
                return;
            } catch (java.io.IOException e) {
                if (System.currentTimeMillis() > end || !proc.isAlive()) throw new AssertionError("server did not start");
                Thread.sleep(200);
            }
        }
    }

    @After
    public void stop() {
        for (Connection c : conns) c.shutdown();
        ui.shutdownNow();
        if (proc != null) proc.destroy();
    }

    private Connection connect(String user) throws Exception {
        Connection c = new Connection(new WireLog(), ui);
        conns.add(c);
        c.start(host, port);
        c.login(user).get(5, TimeUnit.SECONDS);
        return c;
    }

    @Test
    public void holdConfirmCancelIsSeenLiveByASecondClient() throws Exception {
        String suffix = Long.toString(System.nanoTime() % 100000);
        Connection a = connect("itA" + suffix), b = connect("itB" + suffix);
        List<Movie> movies = a.movies().get(5, TimeUnit.SECONDS);
        assertFalse(movies.isEmpty());
        List<Showtime> sts = a.showtimes(movies.get(0).id).get(5, TimeUnit.SECONDS);
        assertFalse(sts.isEmpty());
        String st = sts.get(0).id;

        List<SeatEvent> seenByB = Collections.synchronizedList(new ArrayList<>());
        Snapshot snapA = a.subscribe(st, noop()).get(5, TimeUnit.SECONDS);
        b.subscribe(st, new Connection.SeatListener() {
            @Override
            public void onSnapshot(Snapshot s) {}

            @Override
            public void onEvent(SeatEvent e) {
                seenByB.add(e);
            }
        }).get(5, TimeUnit.SECONDS);
        assertEquals(88, snapA.plan.size);

        List<String> two = new ArrayList<>();
        for (int i = snapA.plan.size - 1; i >= 0 && two.size() < 2; i--) {
            if (snapA.states.charAt(i) == 'F') two.add(snapA.plan.id(i));
        }
        Hold h = a.hold(st, two).get(5, TimeUnit.SECONDS);
        assertTrue(h.ttlMs > 0);
        awaitEvent(seenByB, 'H', two);

        String bookingId = a.confirm(h.holdId).get(5, TimeUnit.SECONDS);
        awaitEvent(seenByB, 'B', two);
        boolean listed = false;
        for (Booking bk : a.myBookings().get(5, TimeUnit.SECONDS)) if (bk.id.equals(bookingId)) listed = true;
        assertTrue(listed);

        // B cannot take A's seats.
        try {
            b.hold(st, two).get(5, TimeUnit.SECONDS);
            throw new AssertionError("B held booked seats");
        } catch (java.util.concurrent.ExecutionException e) {
            assertEquals(Protocol.SEAT_UNAVAILABLE, ((ServerError) e.getCause()).code);
        }
        a.cancel(bookingId).get(5, TimeUnit.SECONDS);
        awaitEvent(seenByB, 'F', two);
    }

    private static void awaitEvent(List<SeatEvent> events, char state, List<String> seats) throws InterruptedException {
        long end = System.currentTimeMillis() + 3000;  // T-19: within 3 s
        while (System.currentTimeMillis() < end) {
            synchronized (events) {
                for (SeatEvent e : events) if (e.state == state && e.seats.containsAll(seats)) return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no " + state + " event for " + seats + " in 3 s");
    }

    private static Connection.SeatListener noop() {
        return new Connection.SeatListener() {
            @Override
            public void onSnapshot(Snapshot s) {}

            @Override
            public void onEvent(SeatEvent e) {}
        };
    }
}
