package edu.boun.cinema.app.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * The Settings port field: one port ({@code 5050}), a list ({@code 5050,5051,5052}) or a range
 * ({@code 5050-5052}), or a mix ({@code 5050,6000-6001}). With several ports the app talks to a
 * cluster of servers and fails over between them.
 */
public final class PortList {
    public static final String DEFAULT = "5050-5052";
    /** A range wider than this is almost certainly a typo. */
    public static final int MAX_PORTS = 32;

    private PortList() {}

    /** Parses the field; throws IllegalArgumentException with a short reason on bad input. */
    public static List<Integer> parse(String spec) {
        if (spec == null || spec.trim().isEmpty()) throw new IllegalArgumentException("empty");
        Set<Integer> out = new LinkedHashSet<>();
        for (String part : spec.split(",", -1)) {
            String p = part.trim();
            if (p.isEmpty()) throw new IllegalArgumentException("empty entry");
            int dash = p.indexOf('-');
            if (dash < 0) {
                out.add(port(p));
            } else {
                int a = port(p.substring(0, dash).trim()), b = port(p.substring(dash + 1).trim());
                if (b < a) throw new IllegalArgumentException("range goes down: " + p);
                if (b - a + 1 > MAX_PORTS) throw new IllegalArgumentException("range too wide: " + p);
                for (int i = a; i <= b; i++) out.add(i);
            }
            if (out.size() > MAX_PORTS) throw new IllegalArgumentException("too many ports");
        }
        return Collections.unmodifiableList(new ArrayList<>(out));
    }

    /** "5050" for one port, "[5050,5051,5052]" for several (the wire log). */
    public static String describe(List<Integer> ports) {
        if (ports.size() == 1) return String.valueOf(ports.get(0));
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < ports.size(); i++) b.append(i == 0 ? "" : ",").append(ports.get(i));
        return b.append(']').toString();
    }

    /** Null when the spec is valid, else the reason. */
    public static String error(String spec) {
        try {
            parse(spec);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private static int port(String s) {
        if (s.isEmpty() || s.length() > 5) throw new IllegalArgumentException("not a port: " + s);
        for (int i = 0; i < s.length(); i++)
            if (!Character.isDigit(s.charAt(i))) throw new IllegalArgumentException("not a port: " + s);
        int v = Integer.parseInt(s);
        if (v < 1 || v > 65535) throw new IllegalArgumentException("port out of 1..65535: " + s);
        return v;
    }

    /**
     * The order to try ports in: {@code preferred} first (the port last connected to) when it is in the
     * list, else a random one; then the rest in list order, wrapping around.
     */
    public static List<Integer> order(List<Integer> ports, int preferred, Random random) {
        int start = ports.indexOf(preferred);
        if (start < 0) start = random.nextInt(ports.size());
        List<Integer> out = new ArrayList<>(ports.size());
        for (int i = 0; i < ports.size(); i++) out.add(ports.get((start + i) % ports.size()));
        return out;
    }
}
