package edu.boun.cinema.app.net;

import java.util.Collections;
import java.util.List;

/** One MYBOOKINGS item. Immutable. */
public final class Booking {
    public final String id, stId;
    public final List<String> seats;

    public Booking(String id, String stId, List<String> seats) {
        this.id = id;
        this.stId = stId;
        this.seats = Collections.unmodifiableList(seats);
    }
}
