package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The settings page's sections and the teams page's marks (1 Dec). Pure logic only. */
public class IptvSettingsTest {

    @Test
    public void sectionsComeInTheirOrder() {
        assertArrayEquals(new String[]{"ACCOUNT", "WATCHING", "LIBRARY", "SPORTS", "STORAGE"}, IptvActivity.SETTING_SECTIONS);
    }

    @Test
    public void rowsLeaveRoomAtTheRight() {
        // The page starts 104 dp in and a row is 640 dp wide: at least 48 dp is left before the 960 dp edge.
        assertTrue(960 - (104 + 640) >= 48);
        // A value fits inside its row with room for the name.
        assertTrue(IptvActivity.SETTING_VALUE_DP < 640 / 2);
        assertTrue(IptvActivity.SETTING_ROW_DP >= 48);
    }

    @Test
    public void initialsOfLeaguesAndTeams() {
        assertEquals("NBA", IptvActivity.initials("NBA"));
        assertEquals("WNBA", IptvActivity.initials("WNBA"));
        assertEquals("MCB", IptvActivity.initials("Men's College Basketball"));
        assertEquals("CF", IptvActivity.initials("College Football"));
        assertEquals("LAL", IptvActivity.initials("Los Angeles Lakers"));
        assertEquals("PL", IptvActivity.initials("Premier League"));
        assertEquals("?", IptvActivity.initials(""));
        assertEquals("?", IptvActivity.initials(null));
    }

    @Test
    public void everyFollowableLeagueHasInitials() {
        for (String[] l : Sports.FOLLOWABLE) {
            String i = IptvActivity.initials(l[1]);
            assertTrue(l[1], i.length() >= 1 && i.length() <= 4);
        }
    }

    @Test
    public void aClubKeepsOneLogoInEveryCompetition() {
        assertEquals(IptvActivity.teamLogoKey("soccer/eng.1", "359"), IptvActivity.teamLogoKey("soccer/uefa.champions", "359"));
        assertNotEquals(IptvActivity.teamLogoKey("basketball/nba", "13"), IptvActivity.teamLogoKey("basketball/mens-college-basketball", "13"));
    }
}
