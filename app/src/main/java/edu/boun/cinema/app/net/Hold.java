package edu.boun.cinema.app.net;

import java.util.Collections;
import java.util.List;

/** HOLD reply. ttlMs counts from when the server sent the reply (server time only). */
public final class Hold {
    public final String holdId, stId;
    public final List<String> seats;
    public final long ttlMs;

    public Hold(String holdId, String stId, List<String> seats, long ttlMs) {
        this.holdId = holdId;
        this.stId = stId;
        this.seats = Collections.unmodifiableList(seats);
        this.ttlMs = ttlMs;
    }
}
