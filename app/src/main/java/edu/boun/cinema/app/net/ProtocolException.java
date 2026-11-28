package edu.boun.cinema.app.net;

/** A server line that does not follow PROTOCOL.md. */
public class ProtocolException extends Exception {
    public ProtocolException(String message) {
        super(message);
    }
}
