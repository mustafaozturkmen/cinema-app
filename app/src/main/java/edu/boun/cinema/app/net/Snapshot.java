package edu.boun.cinema.app.net;

/** SUBSCRIBE reply: seq, plan and one state char per seat (viewer's side, so M/Y appear). */
public final class Snapshot {
    public final String stId;
    public final long seq;
    public final SeatPlan plan;
    public final String states;

    public Snapshot(String stId, long seq, SeatPlan plan, String states) {
        this.stId = stId;
        this.seq = seq;
        this.plan = plan;
        this.states = states;
    }
}
