package edu.boun.cinema.app.net;

/** Client copy of the wire protocol constants. Must match cinema-server/PROTOCOL.md. */
public final class Protocol {
    private Protocol() {}

    public static final int DEFAULT_PORT = 5050;
    public static final int MAX_SEATS_PER_HOLD = 6;

    /** Seat-state characters in SUBSCRIBE snapshots and EVENT lines. */
    public static final char FREE = 'F', HELD = 'H', BOOKED = 'B', HELD_BY_ME = 'M', BOOKED_BY_ME = 'Y';

    /** Theme keys sent in MOVIES replies; the app maps each to colours and a title font. */
    public static final String THEME_NORTHBOUND = "northbound", THEME_PAPER_MOONS = "paper-moons",
            THEME_LONG_INTERVAL = "long-interval";

    public static final String LOGIN = "LOGIN", RESUME = "RESUME", MOVIES = "MOVIES", SHOWTIMES = "SHOWTIMES",
            SUBSCRIBE = "SUBSCRIBE", UNSUBSCRIBE = "UNSUBSCRIBE", HOLD = "HOLD", CONFIRM = "CONFIRM",
            RELEASE = "RELEASE", CANCEL = "CANCEL", MYBOOKINGS = "MYBOOKINGS";

    public static final String OK = "OK", ERR = "ERR", EVENT = "EVENT", BUSY = "BUSY";
}
