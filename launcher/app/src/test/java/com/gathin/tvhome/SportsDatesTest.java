package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertEquals;

public class SportsDatesTest {
    @Test
    public void namesWithAnotherDateAreSeen() {
        assertTrue(Sports.OTHER_DATE.matcher("TSN+ 73 :Tangerine Raptors Basketball Bucks vs Raptors @ Oct 24 6:30 PM").find());
        assertTrue(Sports.OTHER_DATE.matcher("PPV EVENT 09: UAE Warriors 65 (11.15 9:00 AM ET)").find());
        assertFalse(Sports.OTHER_DATE.matcher("NBA 04: Raptors vs Rockets").find());
        assertFalse(Sports.OTHER_DATE.matcher("US (Peacock 072) | Celtics vs. 76ers").find());
    }

    @Test
    public void liveAlternatesShareABareName() {
        assertTrue(Sports.bare("US: ESPN HD").equals(Sports.bare("ESPN FHD")));
        assertTrue(Sports.bare("USA: ESPN 2 HD").equals(Sports.bare("ESPN 2")));
    }

    @Test
    public void copiesOfANetworkShareOneNameButItsSistersDoNot() {
        String espn = Sports.bare("ESPN");
        for (String n : new String[]{"US: ESPN HD", "ESPN FHD", "(US) ESPN", "ESPN backup", "USA | ESPN 1080p"})
            assertEquals(n, espn, Sports.bare(n));
        for (String n : new String[]{"ESPN2", "ESPNU", "ESPN News"})
            assertNotEquals(n, espn, Sports.bare(n));
    }

    @Test
    public void liveGameChannelsComeBeforeOldSlotsAndPlaceholdersAreLeftOut() {
        assertEquals(-1, Sports.leagueRank("(NBA 27) |  (2098-12-31 08:00:01)", "NBA"));
        assertEquals(-1, Sports.leagueRank("================  NBA League PASS  ================", "NBA"));
        assertEquals(0, Sports.leagueRank("NBA Game 4 (Local only during live events)", "NBA"));
        assertEquals(0, Sports.leagueRank("Carib NBA League Pass 3 (D)", "NBA"));
        assertEquals(1, Sports.leagueRank("US: NBA TV", "NBA"));
        assertEquals(2, Sports.leagueRank("TR: NBA TV HD", "NBA"));
        assertEquals(3, Sports.leagueRank("Bein Sport NBA HD", "NBA"));
        assertEquals(4, Sports.leagueRank("(NBA 23) | Bulls vs Suns (Suns In_Arena) (2026-10-07 20:00:15)", "NBA"));
    }

    @Test
    public void accentedNamesMatchPlainOnes() {
        assertEquals("atletico madrid", Sports.fold("Atlético Madrid"));
        assertEquals(Sports.bare("Atletico TV"), Sports.bare("Atlético TV"));
        Sports.Team away = new Sports.Team(), home = new Sports.Team();
        away.name = "Atlético Madrid";
        away.nick = "Atlético";
        home.name = "Barcelona";
        assertEquals(2, Sports.fits("LaLiga 02 | Atletico Madrid vs Barcelona", away, home));
        assertEquals(2, Sports.fits("LaLiga 02 | Atlético Madrid vs Barcelona", away, home));
        assertEquals(0, Sports.fits("LaLiga 02 | Sevilla vs Barcelona", away, home));
    }

    @Test
    public void periodColumnsNameOvertimeAndPenalties() {
        assertEquals(java.util.Arrays.asList("1", "2", "3", "OT"), SportsActivity.periodNames("hockey/nhl", 4, false));
        assertEquals(java.util.Arrays.asList("1", "2", "3", "OT", "SO"), SportsActivity.periodNames("hockey/nhl", 5, true));
        assertEquals(java.util.Arrays.asList("1", "2", "OT", "2OT"), SportsActivity.periodNames("basketball/mens-college-basketball", 4, false));
        assertEquals(java.util.Arrays.asList("1", "2", "3", "4", "OT"), SportsActivity.periodNames("basketball/nba", 5, false));
        assertEquals(java.util.Arrays.asList("1", "2", "3", "4", "5", "6", "7"), SportsActivity.periodNames("baseball/mlb", 7, false));
        assertEquals(java.util.Arrays.asList("1H", "2H", "ET1", "ET2", "PEN"), SportsActivity.periodNames("soccer/eng.fa", 5, true));
        assertEquals(java.util.Arrays.asList("1H", "2H", "PEN"), SportsActivity.periodNames("soccer/eng.league_cup", 3, true));
        assertEquals(java.util.Arrays.asList("1H", "2H", "ET"), SportsActivity.periodNames("soccer/esp.1", 3, false));
    }
}
