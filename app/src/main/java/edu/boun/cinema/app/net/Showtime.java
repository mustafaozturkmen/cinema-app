package edu.boun.cinema.app.net;

/** One SHOWTIMES item. Immutable. */
public final class Showtime {
    public final String id, movieId, hall;
    public final long startEpochMs;
    public final int freeSeats, capacity;

    public Showtime(String id, String movieId, long startEpochMs, String hall, int freeSeats, int capacity) {
        this.id = id;
        this.movieId = movieId;
        this.startEpochMs = startEpochMs;
        this.hall = hall;
        this.freeSeats = freeSeats;
        this.capacity = capacity;
    }

    /** "Hall 2" whether the server sends "2" or "Hall 2". */
    public String hallText() {
        return hall.matches("\\d+") ? "Hall " + hall : hall;
    }
}
