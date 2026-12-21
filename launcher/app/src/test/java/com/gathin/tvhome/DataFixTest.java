package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.TimeZone;

/** Checks of the 28 Nov data fixes: stale live scores, team names for channels, the rain hour's time zone. */
public class DataFixTest {

    private static Sports.Game live(String away, String home) {
        Sports.Game g = new Sports.Game();
        g.id = "soccer/eng.1:1";
        g.path = "soccer/eng.1";
        g.state = "in";
        g.detail = "67'";
        g.away.name = away;
        g.home.name = home;
        g.away.score = "1";
        g.home.score = "0";
        return g;
    }

    @Test
    public void aLiveScoreFreezesForAFewMinutesAtMost() {
        long now = 10_000_000_000L;
        Sports.Game fresh = live("Chelsea", "C Palace");
        Sports.markStale(fresh, now - 60_000L, now);
        assertTrue(fresh.live());
        assertEquals("67'", Sports.when(fresh));

        Sports.Game old = live("Chelsea", "C Palace");
        String key = Sports.alertKey(old);
        Sports.markStale(old, now - Sports.STALE_MS - 1, now);
        assertFalse(old.live());
        assertTrue(old.playing());                         // still kept on the row
        assertEquals("Score unavailable", Sports.when(old));
        assertEquals(key, Sports.alertKey(old));           // no alert for a score that did not change
    }

    @Test
    public void aFinishedGameIsNeverMarkedStale() {
        Sports.Game g = live("Chelsea", "Arsenal");
        g.state = "post";
        Sports.markStale(g, 0, 10_000_000_000L);
        assertFalse(g.stale);
    }

    @Test
    public void aStaleRaceLosesItsLeader() {
        Sports.Game g = new Sports.Game();
        g.path = "racing/f1";
        g.state = "in";
        g.home.name = "Race   ·   Leader K. Antonelli";
        Sports.markStale(g, 0, 10_000_000_000L);
        assertEquals("Race", g.home.name);
        assertEquals("Timing unavailable", Sports.when(g));
    }

    @Test
    public void aTeamPageGameMatchesItsChannelByFullName() {
        // ESPN's team page (nextEvent): no "name"; short "C Palace", full "Crystal Palace", nickname "Eagles".
        Sports.Team home = new Sports.Team(), away = new Sports.Team();
        home.name = "Chelsea";
        home.full = "Chelsea";
        home.place = "Chelsea";
        home.also = "Blues";
        away.name = "C Palace";
        away.full = "Crystal Palace";
        away.place = "Crystal Palace";
        away.also = "Eagles";
        assertEquals(2, Sports.fits("EPL 03 | Chelsea vs Crystal Palace (2026-12-02 14:30)", away, home));
        assertEquals(1, Sports.fits("EPL 03 | Blues vs Eagles (2026-12-02 14:30)", away, home));
        assertEquals(0, Sports.fits("EPL 03 | Chelsea vs Arsenal (2026-12-02 14:30)", away, home));
    }

    @Test
    public void aCityAloneIsOnlyALooseMatch() {
        Sports.Team knicks = new Sports.Team(), hawks = new Sports.Team();
        knicks.name = "Knicks";
        knicks.full = "New York Knicks";
        knicks.place = "New York";
        hawks.name = "Hawks";
        hawks.full = "Atlanta Hawks";
        hawks.place = "Atlanta";
        assertEquals(2, Sports.fits("NBA 05 | Atlanta Hawks @ New York Knicks (2026-11-29 18:00)", hawks, knicks));
        assertEquals(1, Sports.fits("NBA 05 | Atlanta @ New York (2026-11-29 18:00)", hawks, knicks));
        assertEquals("knicks", Sports.names(knicks).get(0));
    }

    @Test
    public void theRainHourFollowsTheClockChange() throws Exception {
        // Fetched on 31 Oct (New York on summer time, UTC-4); rain at 9 AM on 1 Nov, after the clocks go back.
        TimeZone ny = Weather.zoneOf("America/New_York", -4 * 3600_000L);
        long at = Weather.placeMs("2026-11-01T09:00", ny);
        java.text.SimpleDateFormat utc = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        assertEquals("2026-11-01 14:00", utc.format(new java.util.Date(at)));
        assertEquals("Rain from 9 AM", Weather.rainWords(0, at, at - 3600_000L, false, ny));
    }

    @Test
    public void anUnknownZoneFallsBackToTheOffset() throws Exception {
        TimeZone z = Weather.zoneOf("Nowhere/Place", 5 * 3600_000L);
        assertEquals(5 * 3600_000, z.getRawOffset());
        assertEquals(-5 * 3600_000L + Weather.placeMs("2026-11-01T09:00", TimeZone.getTimeZone("UTC")),
                Weather.placeMs("2026-11-01T09:00", z));
        assertEquals(-4 * 3600_000, Weather.zoneOf("", -4 * 3600_000L).getRawOffset());
    }
}
