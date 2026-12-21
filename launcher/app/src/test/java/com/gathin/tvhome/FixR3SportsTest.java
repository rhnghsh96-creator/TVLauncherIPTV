package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks of the third review's fixes: abandoned games keep their card, Wikidata questions fit an address. */
public class FixR3SportsTest {

    /** A day's start (any will do: the words do not depend on today for a finished or called-off game). */
    private static final long DAY = 1_795_000_000_000L;

    private static Sports.Game game(String state, long start) {
        Sports.Game g = new Sports.Game();
        g.id = "soccer/eng.1:1";
        g.path = "soccer/eng.1";
        g.state = state;
        g.start = start;
        g.detail = "FT";
        return g;
    }

    @Test
    public void anAbandonedGameStaysForItsDayReadingAbandoned() {
        long day = DAY;
        Sports.Game g = game("in", day + 3600_000L);
        Sports.markOff(g, "STATUS_ABANDONED");
        // Still a game that was played: kept like a finished one (not "off", which the row and tracking drop).
        assertEquals("post", g.state);
        assertTrue(g.done());
        assertTrue(Sports.showsToday(g.state, g.start, day));
        assertTrue(Sports.sessionOnRow(false, g.state, g.start, g.start + 3600_000L, false));
        assertEquals("Abandoned", Sports.badge(g, day));
        assertEquals("Abandoned", Sports.when(g));
    }

    @Test
    public void postponedAndCanceledStillLeaveTheRow() {
        Sports.Game g = game("pre", DAY);
        Sports.markOff(g, "STATUS_POSTPONED");
        assertEquals("off", g.state);
        assertEquals("Postponed", g.offWords);
        Sports.Game c = game("pre", DAY);
        Sports.markOff(c, "STATUS_CANCELED");
        assertEquals("off", c.state);
        assertEquals("Canceled", Sports.badge(c, DAY));
        assertFalse(c.abandoned);
    }

    @Test
    public void aFinishedGameIsUntouchedAndReadsFinal() {
        Sports.Game g = game("post", DAY);
        Sports.markOff(g, "STATUS_FULL_TIME");
        assertEquals("post", g.state);
        assertEquals("Final", Sports.badge(g, DAY));
        assertEquals("Full time", Sports.when(g));
    }

    @Test
    public void addressesStayUnderWhatWikidataTakes() throws Exception {
        // Measured: 7340 to 7499 characters came back 431.
        char[] near = new char[7340];
        Arrays.fill(near, 'a');
        assertFalse(Connections.fitsAddress(new String(near)));
        List<String> hundred = new ArrayList<>();
        for (int i = 0; i < 100; i++) hundred.add("tt" + (1000000 + i));
        String threads = "query=" + java.net.URLEncoder.encode(Connections.threadsQuery(hundred), "UTF-8");
        assertTrue("a hundred titles' threads: " + threads.length(), threads.length() < 7300);
    }
}
