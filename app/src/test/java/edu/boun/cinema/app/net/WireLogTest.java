package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class WireLogTest {

    @Test
    public void keepsOnlyTheLast300NewestFirst() {
        WireLog log = new WireLog();
        for (int i = 0; i < 1000; i++) log.add(WireLog.Kind.SENT, "line " + i);
        List<WireLog.Entry> e = log.snapshot();
        assertEquals(300, e.size());
        assertEquals("line 999", e.get(0).text);
        assertEquals("line 700", e.get(299).text);
    }

    @Test
    public void countsUnseenErrors() {
        WireLog log = new WireLog();
        log.add(WireLog.Kind.OK, "fine");
        log.add(WireLog.Kind.ERR, "bad");
        log.add(WireLog.Kind.LOCAL, "7th seat");
        log.add(WireLog.Kind.CONN, "timeout", true);
        assertEquals(3, log.unseenErrors());
        log.markErrorsSeen();
        assertEquals(0, log.unseenErrors());
        log.clear();
        assertEquals(0, log.size());
    }

    @Test
    public void manyProducersNeverCorruptTheBuffer() throws Exception {
        WireLog log = new WireLog();
        AtomicInteger notified = new AtomicInteger();
        log.addListener(notified::incrementAndGet);
        boolean full = Boolean.getBoolean("cinema.full");  // -Dcinema.full=true for the big run
        int threads = full ? 8 : 4, each = full ? 5000 : 1000;
        CountDownLatch start = new CountDownLatch(1), done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            int id = t;
            new Thread(() -> {
                try {
                    start.await();
                    for (int i = 0; i < each; i++) {
                        log.add(i % 10 == 0 ? WireLog.Kind.ERR : WireLog.Kind.SENT, id + ":" + i);
                        if (i % 100 == 0) log.snapshot();  // a consumer reading concurrently
                    }
                } catch (InterruptedException ignored) {
                    // test ends
                } finally {
                    done.countDown();
                }
            }).start();
        }
        start.countDown();
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        List<WireLog.Entry> e = log.snapshot();
        assertEquals(300, e.size());
        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < e.size(); i++) {
            ids.add(e.get(i).id);
            if (i > 0) assertTrue(e.get(i - 1).id > e.get(i).id);  // strictly newest first
        }
        assertEquals(300, ids.size());
        assertEquals(threads * each, e.get(0).id);  // no id lost or reused
        assertEquals(threads * each / 10, log.unseenErrors());
        assertTrue(notified.get() > 0);
    }
}
