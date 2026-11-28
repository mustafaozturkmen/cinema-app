package edu.boun.cinema.app.net;

/**
 * Per-showtime ordering check. seq is the server's total order of state changes for one
 * showtime (assigned under the seat locks), so the client applies events strictly in seq order.
 */
public final class SeqTracker {
    public enum Verdict { APPLY, DUPLICATE, GAP, NO_SNAPSHOT }

    private long lastSeq = -1;  // -1 = no snapshot yet

    public Verdict check(long seq) {
        if (lastSeq < 0) return Verdict.NO_SNAPSHOT;
        if (seq <= lastSeq) return Verdict.DUPLICATE;
        if (seq == lastSeq + 1) return Verdict.APPLY;
        return Verdict.GAP;
    }

    /** check() and, on APPLY, advance. */
    public Verdict offer(long seq) {
        Verdict v = check(seq);
        if (v == Verdict.APPLY) lastSeq = seq;
        return v;
    }

    public void reset(long snapshotSeq) { lastSeq = snapshotSeq; }

    public void clear() { lastSeq = -1; }

    public long last() { return lastSeq; }
}
