package edu.boun.cinema.app.ui;

import android.content.Context;
import edu.boun.cinema.app.R;
import edu.boun.cinema.app.net.Codec;
import edu.boun.cinema.app.net.ConnectionLostException;
import edu.boun.cinema.app.net.Protocol;
import edu.boun.cinema.app.net.ServerError;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

/** Every error code and notice → a human sentence (wording from the states board). */
public final class Messages {
    private Messages() {}

    /** An ERR reply. heldSeats/ttlSec describe the hold it was about (for HOLD_EXPIRED). */
    public static Message forError(Context c, ServerError e, List<String> heldSeats, long ttlSec) {
        String code = e.code + (e.detail.isEmpty() ? "" : " · " + e.detail);
        List<String> detailSeats = seats(e.detail);
        switch (e.code) {
            case Protocol.SEAT_UNAVAILABLE:
                return new Message(c.getString(R.string.msg_seat_unavailable),
                        c.getString(detailSeats.size() > 1 ? R.string.msg_seat_unavailable_many
                                : R.string.msg_seat_unavailable_one, Codec.humanSeats(detailSeats)),
                        code, Ui.WARN);
            case Protocol.HOLD_EXPIRED: {
                String body = heldSeats == null || heldSeats.isEmpty()
                        ? c.getString(R.string.msg_hold_expired_none)
                        : c.getString(heldSeats.size() > 1 ? R.string.msg_hold_expired_many
                        : R.string.msg_hold_expired_one, (int) ttlSec, Codec.humanSeats(heldSeats));
                return new Message(c.getString(R.string.msg_hold_expired), body, code, Ui.WARN);
            }
            case Protocol.HOLD_EXISTS:
                return simple(c, R.string.msg_hold_exists, R.string.msg_hold_exists_body, code, Ui.NEUTRAL);
            case Protocol.TOO_MANY_SEATS:
                return simple(c, R.string.msg_too_many, R.string.msg_too_many_body, code, Ui.NEUTRAL);
            case Protocol.NOT_OWNER:
                return simple(c, R.string.msg_not_owner, R.string.msg_not_owner_body, code, Ui.NEUTRAL);
            case Protocol.NOT_FOUND:
                return simple(c, R.string.msg_not_found, R.string.msg_not_found_body, code, Ui.NEUTRAL);
            case Protocol.BAD_REQUEST:
                return simple(c, R.string.msg_bad_request, R.string.msg_bad_request_body, code, Ui.NEUTRAL);
            case Protocol.UNAUTHORIZED:
                return simple(c, R.string.msg_unauthorized, R.string.msg_unauthorized_body, code, Ui.ERR);
            case Protocol.SERVER_BUSY:
                return simple(c, R.string.msg_server_busy, R.string.msg_server_busy_body, code, Ui.ERR);
            case Protocol.RETRY:
                return simple(c, R.string.msg_retry, R.string.msg_retry_body, code, Ui.WARN);
            case Protocol.INTERNAL_ERROR:
                return simple(c, R.string.msg_internal, R.string.msg_internal_body, code, Ui.ERR);
            default:
                return new Message(c.getString(R.string.msg_unknown), e.detail, code, Ui.NEUTRAL);
        }
    }

    /** A request that failed without an ERR (timeout, dropped socket); null if nothing to say. */
    public static Message forFailure(Context c, Throwable t) {
        Throwable x = unwrap(t);
        if (x instanceof ServerError) return null;  // already shown by the global ERR listener
        if (x instanceof TimeoutException) {
            return simple(c, R.string.msg_timeout, R.string.msg_timeout_body, "timeout · " + x.getMessage(), Ui.ERR);
        }
        if (x instanceof ConnectionLostException) {
            return simple(c, R.string.msg_dropped, R.string.msg_dropped_body, "connection lost", Ui.ERR);
        }
        return new Message(c.getString(R.string.msg_unknown), String.valueOf(x.getMessage()),
                x.getClass().getSimpleName(), Ui.ERR);
    }

    public static Throwable unwrap(Throwable t) {
        while (t instanceof CompletionException && t.getCause() != null) t = t.getCause();
        return t;
    }

    static Message simple(Context c, int title, int body, String code, int stripe) {
        return new Message(c.getString(title), c.getString(body), code, stripe);
    }

    static List<String> seats(String detail) {
        if (detail == null || detail.isEmpty()) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (String s : detail.split(",")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }
}
