package edu.boun.cinema.app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.Test;

public class PortListTest {
    @Test
    public void singlePort() {
        assertEquals(List.of(5050), PortList.parse("5050"));
        assertEquals(List.of(5050), PortList.parse("  5050 "));
    }

    @Test
    public void list() {
        assertEquals(Arrays.asList(5050, 5051, 5052), PortList.parse("5050,5051,5052"));
        assertEquals(Arrays.asList(5052, 5050), PortList.parse("5052, 5050"));
    }

    @Test
    public void range() {
        assertEquals(Arrays.asList(5050, 5051, 5052), PortList.parse("5050-5052"));
        assertEquals(List.of(5050), PortList.parse("5050-5050"));
        assertEquals(Arrays.asList(5050, 5051, 5052), PortList.parse(PortList.DEFAULT));
    }

    @Test
    public void mixedAndDuplicates() {
        assertEquals(Arrays.asList(5050, 6000, 6001), PortList.parse("5050,6000-6001,5050"));
    }

    @Test
    public void invalid() {
        for (String bad : new String[] {"", " ", "abc", "0", "65536", "5050,", ",5050", "5052-5050", "5050-",
                "-5050", "5050-5051-5052", "50 50", "1-100", "+5050"}) {
            try {
                PortList.parse(bad);
                fail("accepted '" + bad + "'");
            } catch (IllegalArgumentException expected) {
                assertNotNull(PortList.error(bad));
            }
        }
        assertNull(PortList.error("5050-5052"));
    }

    @Test
    public void orderPrefersLastPortThenTheOthers() {
        List<Integer> ports = Arrays.asList(5050, 5051, 5052);
        assertEquals(Arrays.asList(5051, 5052, 5050), PortList.order(ports, 5051, new Random(1)));
        assertEquals(Arrays.asList(5052, 5050, 5051), PortList.order(ports, 5052, new Random(1)));
    }

    @Test
    public void firstConnectPicksARandomPortAndCoversAll() {
        List<Integer> ports = Arrays.asList(5050, 5051, 5052);
        Set<Integer> firsts = new HashSet<>();
        Random r = new Random(42);
        for (int i = 0; i < 100; i++) {
            List<Integer> o = PortList.order(ports, 0, r);
            assertEquals(new HashSet<>(ports), new HashSet<>(o));
            firsts.add(o.get(0));
        }
        assertTrue("random start should vary", firsts.size() > 1);
    }
}
