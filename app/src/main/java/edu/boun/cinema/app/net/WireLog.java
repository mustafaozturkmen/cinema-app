package edu.boun.cinema.app.net;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Demo console: the last {@link #CAPACITY} protocol entries.
 * Bounded buffer, producer-consumer: the reader, writer and timer threads add entries
 * (producers), the UI reads snapshots (consumer). Old entries are dropped, so add() never blocks.
 */
public final class WireLog {
    public static final int CAPACITY = 300;

    public enum Kind {
        SENT,   // → request
        OK,     // ← OK reply
        ERR,    // ← ERR reply, BUSY
        EVENT,  // ⇠ pushed EVENT
        CONN,   // connect / disconnect / backoff / timeout / retry
        LOCAL   // local validation refusal (e.g. a 7th seat)
    }

    public static final class Entry {
        public final long id;
        public final long timeMs;  // wall clock, display only
        public final Kind kind;
        public final String text;
        public final boolean error;

        Entry(long id, long timeMs, Kind kind, String text, boolean error) {
            this.id = id;
            this.timeMs = timeMs;
            this.kind = kind;
            this.text = text;
            this.error = error;
        }
    }

    public interface Listener {
        void onWireLogChanged();
    }

    private final int capacity;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();  // guarded by this
    private long nextId = 1;                                      // guarded by this
    private final AtomicInteger unseenErrors = new AtomicInteger();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile Executor notifier = Runnable::run;
    private final AtomicBoolean notifyPending = new AtomicBoolean();

    public WireLog() { this(CAPACITY); }

    public WireLog(int capacity) { this.capacity = capacity; }

    /** Listeners are called through this executor (the main Looper on Android). */
    public void setNotifier(Executor executor) { this.notifier = executor; }

    public void add(Kind kind, String text) {
        add(kind, text, kind == Kind.ERR || kind == Kind.LOCAL);
    }

    public void add(Kind kind, String text, boolean error) {
        synchronized (this) {  // monitor: one producer at a time mutates the deque
            entries.addLast(new Entry(nextId++, System.currentTimeMillis(), kind, text, error));
            while (entries.size() > capacity) entries.removeFirst();
        }
        if (error) unseenErrors.incrementAndGet();
        notifyListeners();
    }

    /** A copy, newest first. */
    public synchronized List<Entry> snapshot() {
        List<Entry> out = new ArrayList<>(entries.size());
        Iterator<Entry> it = entries.descendingIterator();
        while (it.hasNext()) out.add(it.next());
        return out;
    }

    public synchronized int size() { return entries.size(); }

    public void clear() {
        synchronized (this) {
            entries.clear();
        }
        unseenErrors.set(0);
        notifyListeners();
    }

    public int unseenErrors() { return unseenErrors.get(); }

    public void markErrorsSeen() {
        if (unseenErrors.getAndSet(0) != 0) notifyListeners();
    }

    public void addListener(Listener l) { listeners.addIfAbsent(l); }

    public void removeListener(Listener l) { listeners.remove(l); }

    private void notifyListeners() {
        if (listeners.isEmpty()) return;
        // Coalesce a burst of adds into one callback on the UI thread.
        if (!notifyPending.compareAndSet(false, true)) return;
        notifier.execute(() -> {
            notifyPending.set(false);
            for (Listener l : listeners) l.onWireLogChanged();
        });
    }
}
