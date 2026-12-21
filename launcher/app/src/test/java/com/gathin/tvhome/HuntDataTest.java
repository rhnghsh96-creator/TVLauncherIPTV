package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

/** Checks of the 28 Nov night data fixes: a followed team's game of the day, closed futures, indices, words. */
public class HuntDataTest {

    private static final long H = 3600_000L;

    // ---- 94: the game a team's page moved on from -----------------------------------------------------

    @Test
    public void aGameJustBegunIsTodaysGame() {
        long day = 1_000 * H, now = day + 22 * H;
        assertTrue(Sports.begunToday(now - 5 * 60_000L, now, day));         // kicked off five minutes ago
        assertTrue(Sports.begunToday(day + 10 * H, now, day));              // the afternoon game, long over
        assertTrue(Sports.begunToday(day - 2 * H, day + H, day));           // last night's late game, still on
    }

    @Test
    public void aGameNotBegunOrLongPastIsNot() {
        long day = 1_000 * H, now = day + 12 * H;
        assertFalse(Sports.begunToday(now + 3 * H, now, day));              // moved off the page (postponed), still to come
        assertFalse(Sports.begunToday(day - 30 * H, now, day));             // two days ago
        assertFalse(Sports.begunToday(0, now, day));                        // nothing remembered ("none")
    }

    @Test
    public void todaysGameKeepsTheCardWhileOnAndForItsDay() {
        long day = 1_000 * H;
        assertTrue(Sports.showsToday("in", day - H, day));                  // on past midnight
        assertTrue(Sports.showsToday("post", day + 15 * H, day));           // the Final, for the rest of the day
        assertTrue(Sports.showsToday("pre", day + 15 * H, day));            // a late start
        assertFalse(Sports.showsToday("post", day - 2 * H, day));           // yesterday's Final: the next game instead
        assertFalse(Sports.showsToday("off", day + 15 * H, day));           // called off: the next game instead
    }

    // ---- 96, 100: market states ---------------------------------------------------------------------

    private static Markets.Quote future(long lastTrade) {
        Markets.Quote q = new Markets.Quote();
        q.symbol = "GC=F";
        q.type = "FUTURE";
        // Yahoo on a Sunday: a whole-day regular window, no pre or post, the last trade on Friday.
        q.preStart = 1_795_928_400L;
        q.regStart = 1_795_928_400L;
        q.regEnd = 1_795_928_400L + 86_340;
        q.postEnd = q.regEnd;
        q.lastTrade = lastTrade;
        return q;
    }

    @Test
    public void futuresWithNoRecentTradeAreClosed() {
        long now = 1_795_928_400L + 3600;
        assertEquals(Markets.CLOSED, future(now - 33 * 3600).state(now));    // Sunday: CME shut
        assertEquals(Markets.OPEN, future(now - 10 * 60).state(now));        // trading
        assertEquals(Markets.OPEN, future(0).state(now));                    // no time given: Yahoo's window
        assertTrue(Markets.quiet("CURRENCY", now - 2 * 3600, now));
        assertFalse(Markets.quiet("EQUITY", now - 2 * 3600, now));          // a stock's window is its real session
    }

    @Test
    public void indicesHaveNoExtendedHours() {
        Markets.Quote q = new Markets.Quote();
        q.symbol = "^GSPC";
        q.type = "INDEX";
        q.preStart = 4 * 3600;
        q.regStart = 9 * 3600 + 1800;
        q.regEnd = 16 * 3600;
        q.postEnd = 20 * 3600;
        assertEquals(Markets.CLOSED, q.state(17 * 3600));
        assertEquals(Markets.CLOSED, q.state(5 * 3600));
        assertEquals(Markets.OPEN, q.state(10 * 3600));
    }

    // ---- 99: clock-change days ----------------------------------------------------------------------

    @Test
    public void tomorrowStartsAtMidnightOnAClockChangeDay() {
        TimeZone was = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Chicago"));
            Calendar k = Calendar.getInstance();
            k.clear();
            k.set(2026, Calendar.NOVEMBER, 1, 0, 0, 0);                      // the 25-hour fall-back day
            long day = k.getTimeInMillis();
            assertEquals(25 * H, Sports.daysLater(day, 1) - day);
            k.set(2027, Calendar.MARCH, 14, 0, 0, 0);                        // the 23-hour spring day
            day = k.getTimeInMillis();
            assertEquals(23 * H, Sports.daysLater(day, 1) - day);
        } finally {
            TimeZone.setDefault(was);
        }
    }

    // ---- 101: soccer finals in words ----------------------------------------------------------------

    @Test
    public void soccerFinalsReadInWords() {
        assertEquals("Full time", Sports.finalWords("FT"));
        assertEquals("Full time, on penalties", Sports.finalWords("FT-Pens"));
        assertEquals("After extra time", Sports.finalWords("AET"));
        assertEquals("Final", Sports.finalWords("Final"));
        assertEquals("Final", Sports.finalWords(""));
        assertEquals("Final/OT", Sports.finalWords("Final/OT"));
    }
}
