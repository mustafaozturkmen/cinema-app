package edu.boun.cinema.app.net;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The app's single connection to cinema-server (one TCP socket, line protocol).
 *
 * Threads:
 * - reader ("cinema-reader"): connects, reads lines, completes pending futures by reqId,
 *   checks EVENT seq order, and reconnects with backoff. All seq bookkeeping is confined to it.
 * - writer ("cinema-writer"): a single-thread executor, the only thread that writes the socket.
 * - timer ("cinema-timer"): request timeouts and retries.
 * Results and events reach the UI through the injected callbacks executor (the main Looper).
 */
public final class Connection {

    public enum Status { IDLE, CONNECTING, ONLINE, OFFLINE, BUSY }

    /** Immutable connection state for the UI. */
    public static final class State {
        public final Status status;
        public final String host;
        public final int port;
        public final long retryInMs;   // OFFLINE/BUSY: delay before the next attempt
        public final String reason;    // why we are offline, "" otherwise
        public final long connectMs;   // ONLINE: how long the TCP connect took

        State(Status status, String host, int port, long retryInMs, String reason, long connectMs) {
            this.status = status;
            this.host = host;
            this.port = port;
            this.retryInMs = retryInMs;
            this.reason = reason == null ? "" : reason;
            this.connectMs = connectMs;
        }
    }

    /** App-wide callbacks, all called on the callbacks executor. */
    public interface Listener {
        default void onState(State state) {}
        /** Every ERR reply (the app turns each into a toast). */
        default void onServerError(ServerError error) {}
        /** RESUME was refused (server restarted) and we logged in again with the saved name. */
        default void onSessionRenewed(String username) {}
        default void onBusy() {}
    }

    /** Per-showtime callbacks, called on the callbacks executor, strictly in seq order. */
    public interface SeatListener {
        void onSnapshot(Snapshot snapshot);
        void onEvent(SeatEvent event);
    }

    public static final class Options {
        public long timeoutMs = Protocol.REQUEST_TIMEOUT_MS;
        /** A mutating request is retried until this many timeouts have passed. */
        public int maxRetries = 4;
        public long backoffBaseMs = 1000, backoffMaxMs = 10000;
        public int connectTimeoutMs = 3000;
        /** An empty line is sent when nothing was written for this long (server closes after 5 min). */
        public long keepAliveMs = 60_000;
    }

    /** State reason when the server closed a connection that never logged in (its 15 s rule). */
    public static final String IDLE_BEFORE_LOGIN = "idle";

    private static final class Pending {
        final long order;  // issue order, so queued requests flush FIFO
        final String reqId, command, line, display;
        final boolean mutating, handshake;
        final CompletableFuture<Codec.Line> raw = new CompletableFuture<>();
        final AtomicInteger sentGen = new AtomicInteger(0);  // socket generation it was last sent on
        final long deadlineNanos;
        volatile long lastSentNanos;
        volatile int retries;
        volatile ScheduledFuture<?> timeout;
        /** Runs on the reader thread before the future completes (e.g. keep the token). */
        volatile Consumer<Codec.Line> onOk;

        Pending(long order, String reqId, String command, String line, String display, boolean mutating,
                boolean handshake, long deadlineNanos) {
            this.order = order;
            this.reqId = reqId;
            this.command = command;
            this.line = line;
            this.display = display;
            this.mutating = mutating;
            this.handshake = handshake;
            this.deadlineNanos = deadlineNanos;
        }
    }

    /** One subscribed showtime. Guarded by its own monitor. */
    private static final class Sub {
        final String stId;
        final SeatListener listener;
        final SeqTracker seq = new SeqTracker();
        final List<SeatEvent> early = new ArrayList<>();  // events that came before the snapshot
        boolean awaitingSnapshot = true;
        String inflightReqId;
        CompletableFuture<Snapshot> first;

        Sub(String stId, SeatListener listener) {
            this.stId = stId;
            this.listener = listener;
        }
    }

    private final WireLog log;
    private final Executor callbacks;
    private final Options opt;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> named(r, "cinema-writer"));
    private final ScheduledExecutorService timer =
            Executors.newSingleThreadScheduledExecutor(r -> named(r, "cinema-timer"));
    private final ConcurrentHashMap<String, Pending> pending = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Sub> subs = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final String reqPrefix;
    private final AtomicLong reqCounter = new AtomicLong();

    private final Object lock = new Object();  // monitor for host/port/running/wake and the backoff wait
    private String host;                       // guarded by lock
    private List<Integer> ports = new ArrayList<>();   // guarded by lock: the servers of a cluster (C2)
    private int preferred;                     // guarded by lock: port last connected to (0 = none yet)
    private int failStreak;                    // guarded by lock: failed connects since the last success
    private final java.util.Random random = new java.util.Random();
    private boolean running, wake;             // guarded by lock
    private Socket socket;                     // guarded by lock (current or connecting socket)
    private Thread readerThread;               // guarded by lock

    private volatile Writer out;
    private volatile int liveGen;       // generation of the connected socket, 0 = none
    private volatile int readyGen;      // generation that finished the handshake, 0 = not ready
    private int genCounter;             // guarded by lock
    private volatile long lastReadNanos;
    private volatile long connectMsOfGen;
    private volatile long lastWriteNanos;
    private volatile int backoffAttempt;
    private volatile boolean busySeen;
    private volatile String username, token;
    private volatile State state;

    public Connection(WireLog log, Executor callbacks) {
        this(log, callbacks, new Options());
    }

    public Connection(WireLog log, Executor callbacks, Options options) {
        this.log = log;
        this.callbacks = callbacks;
        this.opt = options;
        this.reqPrefix = randomPrefix();
        this.state = new State(Status.IDLE, "", 0, 0, "", 0);
        try {
            timer.scheduleWithFixedDelay(this::keepAlive, opt.keepAliveMs, opt.keepAliveMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // shutting down
        }
    }

    /** Timer thread: PROTOCOL.md Notes allow an empty line as a keep-alive. */
    private void keepAlive() {
        int g = readyGen;
        if (g == 0 || token == null) return;
        if (System.nanoTime() - lastWriteNanos < TimeUnit.MILLISECONDS.toNanos(opt.keepAliveMs) - 1_000_000) return;
        try {
            writer.execute(() -> {
                Writer w = out;
                if (w == null || liveGen != g) return;
                try {
                    w.write('\n');
                    w.flush();
                    lastWriteNanos = System.nanoTime();
                } catch (IOException e) {
                    dropSocket(g);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // shutting down
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /** Starts the reader loop, or points it at a new server (drops the current socket). */
    public void start(String host, int port) {
        start(host, java.util.Collections.singletonList(port));
    }

    /**
     * Like {@link #start(String, int)} for a cluster: the first connect uses a random port of the list; a
     * reconnect tries the port it was last connected to first, then the others (see {@link PortList#order}).
     */
    public void start(String host, List<Integer> portList) {
        if (portList.isEmpty()) throw new IllegalArgumentException("no port");
        synchronized (lock) {
            boolean changed = !host.equals(this.host) || !portList.equals(this.ports);
            this.host = host;
            this.ports = new ArrayList<>(portList);
            failStreak = 0;
            if (!running) {
                running = true;
                readerThread = new Thread(this::readerLoop, "cinema-reader");
                readerThread.setDaemon(true);
                readerThread.start();
            } else if (changed) {
                log.add(WireLog.Kind.CONN, "server changed → " + host + ":" + PortList.describe(portList));
                backoffAttempt = 0;
                wake = true;
                closeQuietly(socket);
                lock.notifyAll();
            }
        }
    }

    /** Skip the backoff wait and try now ("Retry now"). */
    public void retryNow() {
        synchronized (lock) {
            backoffAttempt = 0;
            wake = true;
            lock.notifyAll();
        }
    }

    /** Forget the user and start a fresh session (the server releases this socket's holds). */
    public void logout() {
        username = null;
        token = null;
        subs.clear();
        failAll(new ConnectionLostException("logged out"));
        synchronized (lock) {
            wake = true;
            closeQuietly(socket);
            lock.notifyAll();
        }
    }

    public void shutdown() {
        synchronized (lock) {
            running = false;
            wake = true;
            closeQuietly(socket);
            lock.notifyAll();
        }
        failAll(new ConnectionLostException("shut down"));
        writer.shutdownNow();
        timer.shutdownNow();
    }

    public void addListener(Listener l) { listeners.addIfAbsent(l); }

    public void removeListener(Listener l) { listeners.remove(l); }

    public State state() { return state; }

    public String username() { return username; }

    public boolean isLoggedIn() { return token != null; }

    public boolean isOnline() { return readyGen != 0; }

    // ------------------------------------------------------------------ requests

    /**
     * Remember a user from a previous run: the next (re)connect logs in as them before any
     * queued request is sent. Call before start().
     */
    public void restoreUser(String name) {
        if (Protocol.isValidUsername(name) && token == null) username = name;
    }

    /** LOGIN; on OK the name and token are kept for RESUME after a reconnect. */
    public CompletableFuture<String> login(String name) {
        String t = token;
        if (t != null && name.equals(username)) {
            CompletableFuture<String> done = new CompletableFuture<>();
            post(() -> done.complete(t));  // already signed in as this user
            return done;
        }
        if (!Protocol.isValidUsername(name)) {
            log.add(WireLog.Kind.LOCAL, "local: refused username \"" + name + "\" (3–20 of [A-Za-z0-9_])");
            return failed(new ServerError(Protocol.LOGIN, Protocol.BAD_REQUEST, "username"));
        }
        Pending p = newPending(Protocol.LOGIN, false, name, line -> {
            token = line.field(0);
            username = name;
        });
        return deliver(p, line -> line.field(0));
    }

    public CompletableFuture<List<Movie>> movies() {
        return deliver(newPending(Protocol.MOVIES, false), Codec::parseMovies);
    }

    public CompletableFuture<List<Showtime>> showtimes(String movieId) {
        return deliver(newPending(Protocol.SHOWTIMES, false, movieId), l -> Codec.parseShowtimes(movieId, l));
    }

    public CompletableFuture<List<Booking>> myBookings() {
        return deliver(newPending(Protocol.MYBOOKINGS, false), Codec::parseBookings);
    }

    /**
     * Subscribes (or re-subscribes) to a showtime. The listener gets the snapshot, every later
     * snapshot (after a gap or a reconnect) and every in-order EVENT.
     */
    public CompletableFuture<Snapshot> subscribe(String stId, SeatListener listener) {
        Sub sub = new Sub(stId, listener);
        CompletableFuture<Snapshot> first = new CompletableFuture<>();
        sub.first = first;
        subs.put(stId, sub);
        resubscribe(sub, "open");
        return first;
    }

    public CompletableFuture<Void> unsubscribe(String stId) {
        subs.remove(stId);
        return deliver(newPending(Protocol.UNSUBSCRIBE, false, stId), l -> null);
    }

    public CompletableFuture<Hold> hold(String stId, Collection<String> seats) {
        LinkedHashSet<String> distinct = new LinkedHashSet<>(seats);
        if (distinct.isEmpty() || distinct.size() > Protocol.MAX_SEATS_PER_HOLD) {
            log.add(WireLog.Kind.LOCAL, "local: refused HOLD of " + distinct.size() + " seats (1–"
                    + Protocol.MAX_SEATS_PER_HOLD + ")");
            return failed(new ServerError(Protocol.HOLD, Protocol.TOO_MANY_SEATS, ""));
        }
        List<String> sorted = Codec.sortSeats(distinct);
        return deliver(newPending(Protocol.HOLD, false, stId, String.join(",", sorted)),
                l -> Codec.parseHold(stId, sorted, l));
    }

    public CompletableFuture<String> confirm(String holdId) {
        return deliver(newPending(Protocol.CONFIRM, false, holdId), l -> l.field(0));
    }

    public CompletableFuture<Void> release(String holdId) {
        return deliver(newPending(Protocol.RELEASE, false, holdId), l -> null);
    }

    public CompletableFuture<Void> cancel(String bookingId) {
        return deliver(newPending(Protocol.CANCEL, false, bookingId), l -> null);
    }

    /** One-off reachability probe for Settings → "Test connection". Blocking; call off the UI thread. */
    public static long probe(String host, int port, int timeoutMs) throws IOException {
        long t0 = System.nanoTime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
        }
        return (System.nanoTime() - t0) / 1_000_000;
    }

    // ------------------------------------------------------------------ request plumbing

    private interface Parser<T> {
        T parse(Codec.Line line) throws ProtocolException;
    }

    private Pending newPending(String command, boolean handshake, String... args) {
        return newPending(command, handshake, args, null);
    }

    private Pending newPending(String command, boolean handshake, String arg, Consumer<Codec.Line> onOk) {
        return newPending(command, handshake, new String[] {arg}, onOk);
    }

    private Pending newPending(String command, boolean handshake, String[] args, Consumer<Codec.Line> onOk) {
        long n = reqCounter.incrementAndGet();
        String reqId = reqPrefix + "-" + n;
        String line = Codec.request(command, reqId, args);
        String display = Protocol.RESUME.equals(command)
                ? Codec.request(command, reqId, Codec.maskToken(args[0])) : line;
        boolean mutating = Protocol.isMutating(command);
        long budget = opt.timeoutMs * (mutating ? opt.maxRetries + 1 : 1);
        Pending p = new Pending(n, reqId, command, line, display, mutating, handshake,
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budget));
        p.onOk = onOk;
        pending.put(reqId, p);  // register before sending, so the reply always finds it
        scheduleTimeout(p);
        trySend(p);
        return p;
    }

    /** Hops the result to the callbacks executor (the UI thread). */
    private <T> CompletableFuture<T> deliver(Pending p, Parser<T> parser) {
        CompletableFuture<T> outF = new CompletableFuture<>();
        p.raw.whenComplete((line, ex) -> post(() -> {
            if (ex != null) {
                outF.completeExceptionally(ex);
                return;
            }
            try {
                outF.complete(parser.parse(line));
            } catch (ProtocolException e) {
                log.add(WireLog.Kind.ERR, "bad reply to " + p.reqId + ": " + e.getMessage());
                outF.completeExceptionally(e);
            }
        }));
        return outF;
    }

    private <T> CompletableFuture<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>();
        post(() -> f.completeExceptionally(t));
        return f;
    }

    private void trySend(Pending p) {
        int g = p.handshake ? liveGen : readyGen;
        if (g == 0) {  // stays queued until (re)connected
            if (state.status == Status.IDLE && IDLE_BEFORE_LOGIN.equals(state.reason)) retryNow();
            return;
        }
        if (p.sentGen.getAndSet(g) == g) return;
        try {
            writer.execute(() -> write(p, g));
        } catch (RejectedExecutionException ignored) {
            // shutting down
        }
    }

    /** Runs on the writer thread only: the socket has exactly one writer. */
    private void write(Pending p, int g) {
        Writer w = out;
        if (w == null || liveGen != g) {
            p.sentGen.compareAndSet(g, 0);  // resend on the next socket
            return;
        }
        try {
            w.write(p.line);
            w.write('\n');
            w.flush();
            p.lastSentNanos = System.nanoTime();
            lastWriteNanos = p.lastSentNanos;
            log.add(WireLog.Kind.SENT, "→ " + p.display + (p.retries > 0 ? "  (retry #" + p.retries + ")" : ""));
        } catch (IOException e) {
            log.add(WireLog.Kind.CONN, "write failed: " + msg(e), true);
            dropSocket(g);
        }
    }

    private void scheduleTimeout(Pending p) {
        try {
            p.timeout = timer.schedule(() -> onTimeout(p), opt.timeoutMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // shutting down
        }
    }

    /** Timer thread. Mutating requests are retried with the same reqId until their budget runs out. */
    private void onTimeout(Pending p) {
        if (pending.get(p.reqId) != p) return;
        int g = liveGen;
        boolean sentOnLive = g != 0 && p.sentGen.get() == g;
        // Nothing at all came from the server since we sent: treat the link as dead.
        boolean dead = sentOnLive && lastReadNanos - p.lastSentNanos < 0;
        String secs = (opt.timeoutMs / 1000.0 == Math.floor(opt.timeoutMs / 1000.0))
                ? (opt.timeoutMs / 1000) + " s" : opt.timeoutMs + " ms";
        if (!p.mutating || p.handshake || System.nanoTime() - p.deadlineNanos >= 0) {
            if (pending.remove(p.reqId, p)) {
                log.add(WireLog.Kind.CONN, "timeout " + p.reqId + " after " + secs + " → giving up", true);
                p.raw.completeExceptionally(new TimeoutException(p.command + " timed out"));
            }
        } else {
            if (dead) {
                log.add(WireLog.Kind.CONN, "timeout " + p.reqId + " after " + secs
                        + " → no reply, reconnecting; will retry with same reqId", true);
            } else if (sentOnLive && readyGen == g) {
                p.retries++;
                log.add(WireLog.Kind.CONN, "timeout " + p.reqId + " after " + secs + " → retry #"
                        + p.retries + ", same reqId", true);
                p.sentGen.set(-1);
                trySend(p);
            } else {
                log.add(WireLog.Kind.CONN, "timeout " + p.reqId + " after " + secs
                        + " → offline, resend on reconnect (same reqId)", true);
            }
            scheduleTimeout(p);
        }
        if (dead) dropSocket(g);
    }

    private void failAll(Throwable t) {
        for (Pending p : pending.values()) {
            if (pending.remove(p.reqId, p)) {
                cancelTimeout(p);
                p.raw.completeExceptionally(t);
            }
        }
    }

    private static void cancelTimeout(Pending p) {
        ScheduledFuture<?> f = p.timeout;
        if (f != null) f.cancel(false);
    }

    // ------------------------------------------------------------------ reader thread

    private void readerLoop() {
        while (true) {
            String h;
            int pt;
            Socket s = new Socket();
            synchronized (lock) {
                if (!running) return;
                h = host;
                List<Integer> order = PortList.order(ports, preferred, random);
                pt = order.get(failStreak % order.size());
                socket = s;
                wake = false;
            }
            setState(new State(Status.CONNECTING, h, pt, 0, "", 0));
            log.add(WireLog.Kind.CONN, "connecting " + h + ":" + pt + "…");
            String reason = "server closed the connection";
            int g = 0;
            boolean reached = false;  // the server answered at least one line
            busySeen = false;
            long t0 = System.nanoTime();
            long connectedAt = 0;
            try {
                s.connect(new InetSocketAddress(h, pt), opt.connectTimeoutMs);
                s.setTcpNoDelay(true);
                s.setKeepAlive(true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                Writer w = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
                long ms = (System.nanoTime() - t0) / 1_000_000;
                synchronized (lock) {
                    if (!running || socket != s) throw new IOException("cancelled");
                    g = ++genCounter;
                    out = w;
                    liveGen = g;
                }
                lastReadNanos = System.nanoTime();
                connectedAt = lastReadNanos;
                log.add(WireLog.Kind.CONN, "connected to " + h + ":" + pt + " in " + ms + " ms");
                connectMsOfGen = ms;
                startHandshake(g);
                String line;
                while ((line = in.readLine()) != null) {
                    lastReadNanos = System.nanoTime();
                    if (!reached) {
                        // Count the server as reached only once it answers: a TCP accept alone can come
                        // from a relay (adb reverse, a proxy) whose server is down, then the socket closes.
                        reached = true;
                        synchronized (lock) {
                            if (socket == s) {
                                preferred = pt;     // reconnects try this port first
                                failStreak = 0;
                            }
                        }
                    }
                    handleLine(line);
                }
            } catch (IOException e) {
                reason = msg(e);
            }
            boolean idleClose = g != 0 && !busySeen && token == null && username == null && pending.isEmpty()
                    && subs.isEmpty() && System.nanoTime() - connectedAt >= TimeUnit.SECONDS.toNanos(10);
            onDisconnected(s, g, h, pt, reason, !idleClose);
            if (idleClose) {
                // The server drops connections that do not log in within 15 s: not an error.
                // Stay idle until someone needs the server (a request, Retry, or a server change).
                log.add(WireLog.Kind.CONN, "idle before LOGIN, server closed it → reconnect when needed");
                setState(new State(Status.IDLE, h, pt, 0, IDLE_BEFORE_LOGIN, 0));
                synchronized (lock) {
                    while (running && !wake) {
                        try {
                            lock.wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    wake = false;
                }
                continue;
            }
            long delay;
            synchronized (lock) {
                if (!running) return;
                if (!reached) failStreak++;            // could not connect: next time the next port
                if (wake) {
                    delay = 0;  // server changed, logout or "Retry now"
                } else if (!reached && ports.size() > 1 && failStreak % ports.size() != 0) {
                    delay = 0;  // C2 failover: try the cluster's other ports before backing off
                    log.add(WireLog.Kind.CONN, pt + " unreachable → trying the next server port");
                } else {
                    int a = ++backoffAttempt;
                    delay = Math.min(opt.backoffBaseMs << Math.min(a - 1, 20), opt.backoffMaxMs);
                }
            }
            if (delay > 0) {
                Status st = busySeen ? Status.BUSY : Status.OFFLINE;
                setState(new State(st, h, pt, delay, busySeen ? "BUSY" : reason, 0));
                log.add(WireLog.Kind.CONN, "reconnect in " + fmtDelay(delay) + " (attempt " + backoffAttempt + ")");
                waitBackoff(delay);
            }
        }
    }

    /** Guarded wait on the monitor: wakes early on retryNow(), a server change or shutdown. */
    private void waitBackoff(long delayMs) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMs);
        synchronized (lock) {
            long left;
            while (running && !wake && (left = end - System.nanoTime()) > 0) {
                try {
                    lock.wait(Math.max(1, TimeUnit.NANOSECONDS.toMillis(left)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            wake = false;
        }
    }

    private void onDisconnected(Socket s, int g, String h, int pt, String reason, boolean isError) {
        synchronized (lock) {
            if (g != 0 && liveGen == g) {
                liveGen = 0;
                readyGen = 0;
                out = null;
            }
            if (socket == s) socket = null;
        }
        closeQuietly(s);
        if (g != 0) {
            log.add(WireLog.Kind.CONN, "disconnected: " + reason, isError);
        } else if (running) {
            log.add(WireLog.Kind.CONN, "connect failed: " + reason, true);
        }
        // Read-only requests on the dead socket fail now; mutating ones wait and are resent.
        for (Pending p : pending.values()) {
            int sg = p.sentGen.get();
            boolean onThisSocket = g != 0 && (sg == g || sg == -1);
            if ((p.handshake || !p.mutating) && onThisSocket && pending.remove(p.reqId, p)) {
                cancelTimeout(p);
                p.raw.completeExceptionally(new ConnectionLostException("connection lost: " + reason));
            }
        }
        for (Sub sub : subs.values()) {
            synchronized (sub) {
                sub.awaitingSnapshot = true;
                sub.inflightReqId = null;
                sub.early.clear();
            }
        }
    }

    private void dropSocket(int g) {
        synchronized (lock) {
            if (liveGen == g && socket != null) closeQuietly(socket);  // the reader sees the close
        }
    }

    private void startHandshake(int g) {
        String t = token, u = username;
        if (t != null) {
            Pending p = newPending(Protocol.RESUME, true, t);
            p.raw.whenComplete((line, ex) -> {
                if (ex == null) {
                    onReady(g);
                } else if (ex instanceof ServerError && Protocol.UNAUTHORIZED.equals(((ServerError) ex).code)) {
                    token = null;
                    if (u != null) relogin(g, u, true);
                    else onReady(g);
                } else {
                    dropSocket(g);
                }
            });
        } else if (u != null) {
            relogin(g, u, false);
        } else {
            onReady(g);
        }
    }

    private void relogin(int g, String u, boolean renewed) {
        Pending p = newPending(Protocol.LOGIN, true, u);
        p.raw.whenComplete((line, ex) -> {
            if (ex == null) {
                token = line.field(0);
                username = u;
                if (renewed) {
                    post(() -> {
                        for (Listener l : listeners) l.onSessionRenewed(u);
                    });
                }
                onReady(g);
            } else if (ex instanceof ServerError) {
                username = null;  // name refused: give up the session, the UI goes back to login
                onReady(g);
            } else {
                dropSocket(g);
            }
        });
    }

    /** The session is (re)established: flush queued requests, then re-SUBSCRIBE open showtimes. */
    private void onReady(int g) {
        synchronized (lock) {
            if (liveGen != g) return;
            readyGen = g;
            backoffAttempt = 0;
        }
        State s0 = state;
        setState(new State(Status.ONLINE, s0.host, s0.port, 0, "", connectMsOfGen));
        List<Pending> queued = new ArrayList<>(pending.values());
        queued.sort((x, y) -> Long.compare(x.order, y.order));
        for (Pending p : queued) {
            if (p.handshake) continue;
            int prev = p.sentGen.get();
            if (prev == g) continue;
            if (p.mutating && prev != 0) {
                p.retries++;
                log.add(WireLog.Kind.CONN, "reconnected → retry #" + p.retries + " " + p.reqId + ", same reqId");
                p.sentGen.set(-1);
            }
            trySend(p);
        }
        for (Sub sub : subs.values()) resubscribe(sub, "reconnect");
    }

    private void resubscribe(Sub sub, String why) {
        Pending p;
        synchronized (sub) {
            if (subs.get(sub.stId) != sub) return;
            if (sub.inflightReqId != null && pending.containsKey(sub.inflightReqId)) return;  // one at a time
            sub.awaitingSnapshot = true;
            sub.early.clear();
            p = newPending(Protocol.SUBSCRIBE, false, sub.stId);
            sub.inflightReqId = p.reqId;
        }
        p.raw.whenComplete((line, ex) -> onSnapshotReply(sub, p.reqId, line, ex));
    }

    private void onSnapshotReply(Sub sub, String reqId, Codec.Line line, Throwable ex) {
        Snapshot snap = null;
        Throwable err = ex;
        if (err == null) {
            try {
                snap = Codec.parseSnapshot(sub.stId, line);
            } catch (ProtocolException e) {
                log.add(WireLog.Kind.ERR, "bad snapshot for " + sub.stId + ": " + e.getMessage());
                err = e;
            }
        }
        List<SeatEvent> replay = new ArrayList<>();
        CompletableFuture<Snapshot> first;
        synchronized (sub) {
            if (reqId.equals(sub.inflightReqId)) sub.inflightReqId = null;
            first = sub.first;
            if (err != null) {
                // A lost connection is not final: the reconnect re-subscribes and the listener
                // gets that snapshot. Only a server refusal (e.g. NOT_FOUND) ends the subscription.
                if (!(err instanceof ServerError) && !(err instanceof ProtocolException)) return;
                subs.remove(sub.stId, sub);
                if (first != null) {
                    sub.first = null;
                    Throwable e2 = err;
                    post(() -> first.completeExceptionally(e2));
                }
                return;
            }
            if (subs.get(sub.stId) != sub) return;
            sub.seq.reset(snap.seq);
            sub.awaitingSnapshot = false;
            for (SeatEvent e : sub.early) {
                SeqTracker.Verdict v = sub.seq.offer(e.seq);
                if (v == SeqTracker.Verdict.APPLY) {
                    replay.add(e);
                    log.add(WireLog.Kind.EVENT, "replayed early EVENT " + e.stId + " #" + e.seq);
                }
            }
            sub.early.clear();
            sub.first = null;
        }
        Snapshot s = snap;
        post(() -> {
            sub.listener.onSnapshot(s);
            for (SeatEvent e : replay) sub.listener.onEvent(e);
            if (first != null) first.complete(s);
        });
    }

    private void handleLine(String raw) {
        Codec.Line line;
        try {
            line = Codec.parseLine(raw);
        } catch (ProtocolException e) {
            log.add(WireLog.Kind.ERR, "← " + raw + "  · unreadable (" + e.getMessage() + ")");
            return;
        }
        switch (line.kind) {
            case BUSY:
                busySeen = true;
                log.add(WireLog.Kind.ERR, "← BUSY · session limit reached, server closes the socket");
                post(() -> {
                    for (Listener l : listeners) l.onBusy();
                });
                return;
            case EVENT:
                handleEvent(line);
                return;
            default:
                handleReply(line);
        }
    }

    private void handleReply(Codec.Line line) {
        Pending p = pending.remove(line.reqId);
        boolean ok = line.kind == Codec.Line.Kind.OK;
        String shown = line.raw;
        if (p != null && ok && Protocol.LOGIN.equals(p.command)) {
            shown = Protocol.OK + " " + line.reqId + " " + Codec.maskToken(line.field(0));
        }
        if (p == null) {
            log.add(ok ? WireLog.Kind.OK : WireLog.Kind.ERR, "← " + shown + "  · no pending request, ignored");
            if (!ok) notifyError(new ServerError("?", line.code, line.detail));
            return;
        }
        cancelTimeout(p);
        long rtt = (System.nanoTime() - p.lastSentNanos) / 1_000_000;
        log.add(ok ? WireLog.Kind.OK : WireLog.Kind.ERR, "← " + shown + " · " + rtt + " ms");
        if (ok) {
            Consumer<Codec.Line> hook = p.onOk;
            if (hook != null) hook.accept(line);
            p.raw.complete(line);
        } else {
            ServerError e = new ServerError(p.command, line.code, line.detail);
            notifyError(e);
            p.raw.completeExceptionally(e);
        }
    }

    private void handleEvent(Codec.Line line) {
        SeatEvent e;
        try {
            e = Codec.parseEvent(line);
        } catch (ProtocolException ex) {
            log.add(WireLog.Kind.ERR, "⇠ " + line.raw + "  · unreadable (" + ex.getMessage() + ")");
            return;
        }
        String head = "⇠ " + line.raw;
        Sub sub = subs.get(e.stId);
        if (sub == null) {
            log.add(WireLog.Kind.EVENT, head + "  · not subscribed, ignored");
            return;
        }
        boolean gap = false;
        synchronized (sub) {
            if (sub.awaitingSnapshot) {
                sub.early.add(e);
                log.add(WireLog.Kind.EVENT, head + "  · waiting for snapshot, buffered");
                return;
            }
            long last = sub.seq.last();
            switch (sub.seq.offer(e.seq)) {
                case APPLY:
                    log.add(WireLog.Kind.EVENT, head + "  · applied");
                    post(() -> sub.listener.onEvent(e));
                    break;
                case DUPLICATE:
                    log.add(WireLog.Kind.EVENT, head + "  · ignored (seq " + e.seq + " ≤ " + last + ")");
                    break;
                case GAP:
                    log.add(WireLog.Kind.EVENT, head + "  · gap " + last + "→" + e.seq + " → re-SUBSCRIBE", true);
                    gap = true;
                    break;
                default:
                    break;
            }
        }
        if (gap) resubscribe(sub, "gap");
    }

    // ------------------------------------------------------------------ helpers

    private void notifyError(ServerError e) {
        post(() -> {
            for (Listener l : listeners) l.onServerError(e);
        });
    }

    private void setState(State s) {
        state = s;
        post(() -> {
            for (Listener l : listeners) l.onState(s);
        });
    }

    private void post(Runnable r) {
        try {
            callbacks.execute(r);
        } catch (RuntimeException e) {
            // The UI executor is gone (app shutting down); nothing to deliver to.
        }
    }

    private static Thread named(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    private static void closeQuietly(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }

    private static String msg(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private static String fmtDelay(long ms) {
        return ms % 1000 == 0 ? (ms / 1000) + " s" : ms + " ms";
    }

    private static String randomPrefix() {
        String alphabet = "abcdefghijkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return sb.toString();
    }

    /** For tests: number of requests waiting for a reply. */
    int pendingCount() { return pending.size(); }

    /** For tests and the debug overlay: last applied seq of a showtime, or -1. */
    public long lastSeq(String stId) {
        Sub s = subs.get(stId);
        if (s == null) return -1;
        synchronized (s) {
            return s.seq.last();
        }
    }
}
