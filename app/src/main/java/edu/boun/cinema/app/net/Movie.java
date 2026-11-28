package edu.boun.cinema.app.net;

/** One MOVIES item. Immutable. */
public final class Movie {
    public final String id, title, genre, theme;
    public final int minutes;

    public Movie(String id, String title, String genre, int minutes, String theme) {
        this.id = id;
        this.title = title;
        this.genre = genre;
        this.minutes = minutes;
        this.theme = theme;
    }

    /** "1 h 58 min" */
    public String durationText() {
        int h = minutes / 60, m = minutes % 60;
        return h == 0 ? m + " min" : h + " h " + (m < 10 ? "0" : "") + m + " min";
    }
}
