package edu.boun.cinema.app.net;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * A hall plan ("..XXXX.XXXX../..." rows joined by '/'). Seat ids are the row letter plus the
 * seat's position among the X's of that row. Immutable, so it is safe to share between threads.
 */
public final class SeatPlan {
    public final String raw;
    public final int rows, cols, size;
    private final String[] ids;        // plan order (row by row, X's only)
    private final int[] rowOf, colOf;  // grid position of each seat
    private final Map<String, Integer> index;

    private SeatPlan(String raw, String[] rowStrings) {
        this.raw = raw;
        this.rows = rowStrings.length;
        this.cols = rowStrings[0].length();
        int n = 0;
        for (String r : rowStrings) {
            if (r.length() != cols) throw new IllegalArgumentException("rows differ in length: " + raw);
            for (int j = 0; j < r.length(); j++) {
                char c = r.charAt(j);
                if (c == 'X') n++;
                else if (c != '.') throw new IllegalArgumentException("bad plan char '" + c + "'");
            }
        }
        size = n;
        ids = new String[n];
        rowOf = new int[n];
        colOf = new int[n];
        Map<String, Integer> idx = new HashMap<>();
        int k = 0;
        for (int r = 0; r < rows; r++) {
            int seatNo = 0;
            String row = rowStrings[r];
            for (int j = 0; j < cols; j++) {
                if (row.charAt(j) != 'X') continue;
                String id = rowLetter(r) + (++seatNo);
                ids[k] = id;
                rowOf[k] = r;
                colOf[k] = j;
                idx.put(id, k);
                k++;
            }
        }
        index = Collections.unmodifiableMap(idx);
    }

    public static SeatPlan parse(String plan) {
        if (plan == null || plan.isEmpty()) throw new IllegalArgumentException("empty plan");
        String[] rows = plan.split("/", -1);
        if (rows.length > 26) throw new IllegalArgumentException("too many rows");
        if (rows[0].isEmpty()) throw new IllegalArgumentException("empty row");
        return new SeatPlan(plan, rows);
    }

    public static String rowLetter(int r) {
        return String.valueOf((char) ('A' + r));
    }

    public String id(int i) { return ids[i]; }
    public int row(int i) { return rowOf[i]; }
    public int col(int i) { return colOf[i]; }

    /** Index in plan order, or -1 for an unknown id. */
    public int indexOf(String id) {
        Integer i = index.get(id);
        return i == null ? -1 : i;
    }

    public boolean contains(String id) { return index.containsKey(id); }

    /** Index of the first and last seat in grid row r (for the row letters). */
    public int firstColOfRow(int r) {
        for (int i = 0; i < size; i++) if (rowOf[i] == r) return colOf[i];
        return -1;
    }

    public int lastColOfRow(int r) {
        for (int i = size - 1; i >= 0; i--) if (rowOf[i] == r) return colOf[i];
        return -1;
    }

    /** The middle column, used for the curve (dx = col - centre). */
    public double centreCol() { return (cols - 1) / 2.0; }
}
