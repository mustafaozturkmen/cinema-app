package edu.boun.cinema.app.net;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Parsing and formatting of PROTOCOL.md lines. Stateless and pure Java. */
public final class Codec {
    private Codec() {}

    // ---- free text: percent-encoding (UTF-8, %20 for spaces) ----

    private static final String UNRESERVED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.*";

    public static String encode(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c < 128 && UNRESERVED.indexOf(c) >= 0) sb.append((char) c);
            else sb.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                    .append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
        }
        return sb.toString();
    }

    /** Decodes %XX (UTF-8). A '+' is read as a space, like URLDecoder, in case a server sends one. */
    public static String decode(String s) {
        if (s.indexOf('%') < 0 && s.indexOf('+') < 0) return s;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = Character.digit(s.charAt(i + 1), 16), lo = Character.digit(s.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 2;
                    continue;
                }
            }
            byte[] bytes = String.valueOf(c == '+' ? ' ' : c).getBytes(StandardCharsets.UTF_8);
            out.write(bytes, 0, bytes.length);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    // ---- requests ----

    /** {@code COMMAND reqId arg1 arg2 ...} */
    public static String request(String command, String reqId, String... args) {
        StringBuilder sb = new StringBuilder(command).append(' ').append(reqId);
        for (String a : args) sb.append(' ').append(a);
        return sb.toString();
    }

    public static String joinSeats(List<String> seats) {
        return String.join(",", sortSeats(seats));
    }

    /** Seat ids in plan order: by row letter, then by number (E2 before E10). */
    public static List<String> sortSeats(java.util.Collection<String> seats) {
        List<String> l = new ArrayList<>(seats);
        Collections.sort(l, SEAT_ORDER);
        return l;
    }

    public static final Comparator<String> SEAT_ORDER = (a, b) -> {
        if (a.charAt(0) != b.charAt(0)) return Character.compare(a.charAt(0), b.charAt(0));
        return Integer.compare(seatNumber(a), seatNumber(b));
    };

    private static int seatNumber(String id) {
        try {
            return Integer.parseInt(id.substring(1));
        } catch (RuntimeException e) {
            return Integer.MAX_VALUE;
        }
    }

    /** "E6", "E6 and E7", "E5, E6 and E7" (states-board wording). */
    public static String humanSeats(java.util.Collection<String> seats) {
        List<String> l = sortSeats(seats);
        if (l.size() <= 1) return String.join("", l);
        return String.join(", ", l.subList(0, l.size() - 1)) + " and " + l.get(l.size() - 1);
    }

    // ---- server lines ----

    /** One parsed server line. */
    public static final class Line {
        public enum Kind { OK, ERR, EVENT, BUSY }

        public final Kind kind;
        public final String reqId;     // OK / ERR
        public final String[] fields;  // OK: fields after reqId; EVENT: stId seq state seats
        public final String code;      // ERR
        public final String detail;    // ERR (rest of the line, may be "")
        public final String raw;

        Line(Kind kind, String reqId, String[] fields, String code, String detail, String raw) {
            this.kind = kind;
            this.reqId = reqId;
            this.fields = fields;
            this.code = code;
            this.detail = detail;
            this.raw = raw;
        }

        public String field(int i) {
            return i < fields.length ? fields[i] : "";
        }
    }

    public static Line parseLine(String raw) throws ProtocolException {
        String line = raw;
        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
        if (line.isEmpty()) throw new ProtocolException("empty line");
        String[] parts = line.split(" ", -1);
        switch (parts[0]) {
            case Protocol.BUSY:
                return new Line(Line.Kind.BUSY, null, new String[0], null, null, line);
            case Protocol.OK: {
                if (parts.length < 2) throw new ProtocolException("OK without reqId");
                String[] f = Arrays.copyOfRange(parts, 2, parts.length);
                // Tolerate a trailing space on empty lists ("OK r1 ").
                if (f.length == 1 && f[0].isEmpty()) f = new String[0];
                return new Line(Line.Kind.OK, parts[1], f, null, null, line);
            }
            case Protocol.ERR: {
                if (parts.length < 3) throw new ProtocolException("ERR without code");
                int at = line.indexOf(' ', line.indexOf(' ', 4) + 1);
                String detail = at < 0 ? "" : line.substring(at + 1);
                return new Line(Line.Kind.ERR, parts[1], new String[0], parts[2], detail, line);
            }
            case Protocol.EVENT: {
                if (parts.length < 5) throw new ProtocolException("short EVENT");
                return new Line(Line.Kind.EVENT, null, Arrays.copyOfRange(parts, 1, parts.length),
                        null, null, line);
            }
            default:
                throw new ProtocolException("unknown line type " + parts[0]);
        }
    }

    // ---- reply bodies ----

    private static List<String[]> items(String field, int minParts) throws ProtocolException {
        List<String[]> out = new ArrayList<>();
        if (field == null || field.isEmpty()) return out;
        for (String item : field.split(",", -1)) {
            if (item.isEmpty()) continue;
            String[] p = item.split(":", -1);
            if (p.length < minParts) throw new ProtocolException("short list item: " + item);
            out.add(p);
        }
        return out;
    }

    public static List<Movie> parseMovies(Line ok) throws ProtocolException {
        List<Movie> out = new ArrayList<>();
        for (String[] p : items(ok.field(0), 5)) {
            out.add(new Movie(p[0], decode(p[1]), decode(p[2]), parseInt(p[3]), p[4]));
        }
        return out;
    }

    public static List<Showtime> parseShowtimes(String movieId, Line ok) throws ProtocolException {
        List<Showtime> out = new ArrayList<>();
        for (String[] p : items(ok.field(0), 5)) {
            out.add(new Showtime(p[0], movieId, parseLong(p[1]), decode(p[2]), parseInt(p[3]),
                    parseInt(p[4])));
        }
        return out;
    }

    public static Snapshot parseSnapshot(String stId, Line ok) throws ProtocolException {
        long seq = parseLong(ok.field(0));
        SeatPlan plan;
        try {
            plan = SeatPlan.parse(ok.field(1));
        } catch (IllegalArgumentException e) {
            throw new ProtocolException("bad plan: " + e.getMessage());
        }
        String states = ok.field(2);
        if (states.length() != plan.size)
            throw new ProtocolException("states length " + states.length() + " != seats " + plan.size);
        for (int i = 0; i < states.length(); i++) {
            if ("FHBMY".indexOf(states.charAt(i)) < 0)
                throw new ProtocolException("bad seat state '" + states.charAt(i) + "'");
        }
        return new Snapshot(stId, seq, plan, states);
    }

    public static Hold parseHold(String stId, List<String> seats, Line ok) throws ProtocolException {
        if (ok.field(0).isEmpty()) throw new ProtocolException("HOLD reply without holdId");
        return new Hold(ok.field(0), stId, sortSeats(seats), parseLong(ok.field(1)));
    }

    public static List<Booking> parseBookings(Line ok) throws ProtocolException {
        List<Booking> out = new ArrayList<>();
        for (String[] p : items(ok.field(0), 3)) {
            List<String> seats = new ArrayList<>();
            for (String s : p[2].split(";")) if (!s.isEmpty()) seats.add(s);
            out.add(new Booking(p[0], p[1], sortSeats(seats)));
        }
        return out;
    }

    public static SeatEvent parseEvent(Line ev) throws ProtocolException {
        String st = ev.field(2);
        if (st.length() != 1 || "FHB".indexOf(st.charAt(0)) < 0)
            throw new ProtocolException("bad EVENT state " + st);
        List<String> seats = new ArrayList<>();
        for (String s : ev.field(3).split(",")) if (!s.isEmpty()) seats.add(s);
        return new SeatEvent(ev.field(0), parseLong(ev.field(1)), st.charAt(0), seats);
    }

    static long parseLong(String s) throws ProtocolException {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new ProtocolException("not a number: '" + s + "'");
        }
    }

    static int parseInt(String s) throws ProtocolException {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new ProtocolException("not a number: '" + s + "'");
        }
    }

    /** Session tokens are shown with only their first 4 chars. */
    public static String maskToken(String token) {
        if (token == null) return "";
        return token.length() <= 4 ? token : token.substring(0, 4) + "…";
    }
}
