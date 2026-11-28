package edu.boun.cinema.app.net;

import java.io.IOException;

/** The socket dropped while a read-only request was in flight. */
public class ConnectionLostException extends IOException {
    public ConnectionLostException(String message) {
        super(message);
    }
}
