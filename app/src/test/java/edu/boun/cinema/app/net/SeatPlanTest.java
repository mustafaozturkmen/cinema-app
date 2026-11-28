package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class SeatPlanTest {

    @Test
    public void seedPlanHas88SeatsWithExpectedIds() {
        SeatPlan p = SeatPlan.parse(Protocol.DEFAULT_PLAN);
        assertEquals(88, p.size);
        assertEquals(8, p.rows);
        assertEquals(13, p.cols);
        assertEquals("A1", p.id(0));
        assertEquals("A8", p.id(7));
        assertEquals("B1", p.id(8));
        assertEquals("H12", p.id(87));
        // Row A "..XXXX.XXXX..": A1 is at column 2, A5 jumps the aisle to column 7.
        assertEquals(2, p.col(p.indexOf("A1")));
        assertEquals(5, p.col(p.indexOf("A4")));
        assertEquals(7, p.col(p.indexOf("A5")));
        // Row D "XXXXXX.XXXXXX": the aisle (col 6) is skipped, so D6 is col 5 and D7 col 7.
        assertEquals(5, p.col(p.indexOf("D6")));
        assertEquals(7, p.col(p.indexOf("D7")));
    }

    @Test
    public void rowsCountOnlySeats() {
        SeatPlan p = SeatPlan.parse(Protocol.DEFAULT_PLAN);
        int[] perRow = new int[p.rows];
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < p.size; i++) {
            perRow[p.row(i)]++;
            ids.add(p.id(i));
            assertEquals(i, p.indexOf(p.id(i)));
        }
        assertEquals(88, ids.size());
        assertEquals(8, perRow[0]);
        assertEquals(10, perRow[1]);
        assertEquals(10, perRow[2]);
        for (int r = 3; r < 8; r++) assertEquals(12, perRow[r]);
        assertEquals(-1, p.indexOf("A9"));
        assertEquals(-1, p.indexOf("Z1"));
        assertFalse(p.contains("D13"));
        assertEquals(2, p.firstColOfRow(0));
        assertEquals(10, p.lastColOfRow(0));
        assertEquals(6.0, p.centreCol(), 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsRaggedRows() {
        SeatPlan.parse("XX/XXX");
    }
}
