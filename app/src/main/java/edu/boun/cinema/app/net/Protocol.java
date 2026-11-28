package edu.boun.cinema.app.net;

/** Client copy of the wire protocol constants. Must match cinema-server/PROTOCOL.md. */
public final class Protocol {
    private Protocol() {}

    public static final int DEFAULT_PORT = 5050;
    public static final int MAX_SEATS_PER_HOLD = 6;

    public static final String LOGIN = "LOGIN", MOVIES = "MOVIES", SHOWTIMES = "SHOWTIMES",
            SUBSCRIBE = "SUBSCRIBE", UNSUBSCRIBE = "UNSUBSCRIBE", HOLD = "HOLD", CONFIRM = "CONFIRM",
            RELEASE = "RELEASE", CANCEL = "CANCEL", MYBOOKINGS = "MYBOOKINGS";

    public static final String OK = "OK", ERR = "ERR", EVENT = "EVENT", BUSY = "BUSY";
}
