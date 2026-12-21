package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** Checks of the last row's Apple TV style: the badge words, which F1 sessions show, and the row's order. */
public class SportsUiTest {

    private static final long HOUR = 3600_000L;

    /** 2026-11-28 (a Saturday) at `hour`:`minute` on the stick's clock. */
    private static long sat(int hour, int minute) {
        Calendar k = Calendar.getInstance();
        k.clear();
        k.set(2026, Calendar.NOVEMBER, 28, hour, minute);
        return k.getTimeInMillis();
    }

    private static Sports.Game soccer(String id, String state, String detail, long start) {
        Sports.Game g = new Sports.Game();
        g.id = "soccer/eng.1:" + id;
        g.path = "soccer/eng.1";
        g.state = state;
        g.detail = detail;
        g.start = start;
        return g;
    }

    private static Sports.Game session(String gp, String name, String state, long start) {
        Sports.Game g = new Sports.Game();
        g.id = "racing/f1:" + gp + name;
        g.path = "racing/f1";
        g.state = state;
        g.start = start;
        g.away.name = gp;
        g.home.name = name;
        return g;
    }

    @Test
    public void soccerBadges() {
        long day = sat(0, 0);
        assertEquals("LIVE 67'", Sports.badge(soccer("1", "in", "67'", sat(14, 0)), day));
        assertEquals("HT", Sports.badge(soccer("1", "in", "HT", sat(14, 0)), day));
        assertEquals("HT", Sports.badge(soccer("1", "in", "Halftime", sat(14, 0)), day));
        assertEquals("LIVE", Sports.badge(soccer("1", "in", "", sat(14, 0)), day));
        assertEquals("Final", Sports.badge(soccer("1", "post", "FT", sat(12, 30)), day));
        assertEquals("Today 2:30 PM", Sports.badge(soccer("1", "pre", "", sat(14, 30)), day));
        assertEquals("Sun 8:50 AM", Sports.badge(soccer("1", "pre", "", sat(14, 30) + 18 * HOUR + 20 * 60_000L), day));
        Sports.Game stale = soccer("1", "in", "67'", sat(14, 0));
        stale.stale = true;
        assertEquals("Score unavailable", Sports.badge(stale, day));
    }

    @Test
    public void raceBadges() {
        long day = sat(0, 0);
        assertEquals("LIVE", Sports.badge(session("Qatar Grand Prix", "Race   ·   Leader K. Antonelli", "in", sat(16, 0)), day));
        assertEquals("Final", Sports.badge(session("Qatar Grand Prix", "Qualifying", "post", sat(18, 0) - 24 * HOUR), day));
        assertEquals("Today 1:30 PM", Sports.badge(session("Qatar Grand Prix", "Sprint", "pre", sat(13, 30)), day));
        assertEquals("Sun 8:50 AM", Sports.badge(session("Qatar Grand Prix", "Race", "pre", sat(8, 50) + 24 * HOUR), day));
    }

    @Test
    public void practiceNames() {
        assertEquals("Practice 1", Sports.practiceName("FP1"));
        assertEquals("Practice 3", Sports.practiceName("fp3"));
        assertEquals("", Sports.practiceName("Race"));
        assertEquals("", Sports.sessionName("FP2"));       // the race sessions' names are unchanged
    }

    @Test
    public void aPracticeCardTakesOnlyAPracticeChannel() {
        assertFalse(Sports.namesOtherSession(" f1 qatar gp fp1 2026 11 27 08 30 ", "practice"));
        assertTrue(Sports.namesOtherSession(" f1 qatar gp race 2026 11 29 11 00 ", "practice"));
        assertTrue(Sports.namesOtherSession(" f1 qatar gp fp1 2026 11 27 08 30 ", "race"));
    }

    @Test
    public void practiceShowsOnlyWhileOnOrWithinADay() {
        long now = sat(12, 0);
        assertTrue(Sports.sessionOnRow(true, "in", now - HOUR, now, false));
        assertTrue(Sports.sessionOnRow(true, "pre", now + 23 * HOUR, now, false));
        assertFalse(Sports.sessionOnRow(true, "pre", now + 25 * HOUR, now, false));
        assertFalse(Sports.sessionOnRow(true, "post", now - 2 * HOUR, now, false));
    }

    @Test
    public void finishedSessionsStayUntilTheRaceIsOver() {
        long now = sat(12, 0);
        assertTrue(Sports.sessionOnRow(false, "post", now - 30 * HOUR, now, false));
        assertTrue(Sports.sessionOnRow(false, "pre", now + 3 * 24 * HOUR, now, false));
        assertFalse(Sports.sessionOnRow(false, "pre", now + 8 * 24 * HOUR, now, false));
        assertFalse(Sports.sessionOnRow(false, "post", now - 30 * HOUR, now, true));
        assertFalse(Sports.sessionOnRow(false, "post", now - HOUR, now, true));
        assertFalse(Sports.sessionOnRow(false, "off", now + HOUR, now, false));
    }

    @Test
    public void aWeekendIsOverOnlyWhenItsRaceIs() {
        List<Sports.Game> s = Arrays.asList(session("Qatar Grand Prix", "Qualifying", "post", sat(18, 0)),
                session("Qatar Grand Prix", "Race", "pre", sat(18, 0) + 24 * HOUR));
        assertTrue(Sports.racesOver(s).isEmpty());
        List<Sports.Game> t = Arrays.asList(session("Qatar Grand Prix", "Race", "post", sat(18, 0)));
        assertTrue(Sports.racesOver(t).contains("Qatar Grand Prix"));
    }

    @Test
    public void liveFirstThenUpcomingThenFinalsWithTheWeekendTogether() {
        Sports.Game finalGame = soccer("f", "post", "FT", sat(10, 0));
        Sports.Game later = soccer("l", "pre", "", sat(20, 0));
        Sports.Game soon = soccer("s", "pre", "", sat(15, 0));
        Sports.Game live = soccer("v", "in", "30'", sat(13, 0));
        Sports.Game quali = session("Qatar Grand Prix", "Qualifying", "post", sat(9, 0));
        Sports.Game sprint = session("Qatar Grand Prix", "Sprint", "pre", sat(17, 0));
        Sports.Game race = session("Qatar Grand Prix", "Race", "pre", sat(17, 0) + 24 * HOUR);
        List<Sports.Game> a = new ArrayList<>(Arrays.asList(finalGame, race, later, quali, soon, sprint, live));
        Sports.order(a);
        // The weekend sits where its next session (the sprint, 5 PM) falls, its Final qualifying kept with it.
        assertEquals(Arrays.asList(live, soon, quali, sprint, race, later, finalGame), a);

        sprint.state = "in";                                // the sprint on: the whole weekend among the live ones
        Sports.order(a);
        assertEquals(Arrays.asList(live, quali, sprint, race, soon, later, finalGame), a);
    }
}
