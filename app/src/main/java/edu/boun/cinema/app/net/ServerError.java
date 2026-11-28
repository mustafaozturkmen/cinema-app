package edu.boun.cinema.app.net;

/** An {@code ERR <reqId> <CODE> [detail]} reply. */
public class ServerError extends Exception {
    public final String code;
    public final String detail;
    public final String command;

    public ServerError(String command, String code, String detail) {
        super(code + (detail == null || detail.isEmpty() ? "" : " " + detail));
        this.command = command;
        this.code = code;
        this.detail = detail == null ? "" : detail;
    }
}
