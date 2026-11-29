package edu.boun.cinema.app.ui;

/** One message card: the human sentence, then the raw code in DM Mono. Immutable. */
public final class Message {
    public final String title, body, code, action;
    public final Runnable onAction;
    public final int stripe;
    public final long durationMs;

    public Message(String title, String body, String code, int stripe, String action, Runnable onAction,
                   long durationMs) {
        this.title = title;
        this.body = body == null ? "" : body;
        this.code = code == null ? "" : code;
        this.stripe = stripe;
        this.action = action;
        this.onAction = onAction;
        this.durationMs = durationMs;
    }

    public Message(String title, String body, String code, int stripe) {
        this(title, body, code, stripe, null, null, 4000);
    }
}
