package edu.boun.cinema.app.net;

import java.util.Collections;
import java.util.List;

/** {@code EVENT <stId> <seq> <F|H|B> <seatId>,...}. Immutable. */
public final class SeatEvent {
    public final String stId;
    public final long seq;
    public final char state;
    public final List<String> seats;

    public SeatEvent(String stId, long seq, char state, List<String> seats) {
        this.stId = stId;
        this.seq = seq;
        this.state = state;
        this.seats = Collections.unmodifiableList(seats);
    }
}
