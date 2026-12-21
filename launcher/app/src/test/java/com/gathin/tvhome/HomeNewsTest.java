package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Home's news line: which finals show, in what words, and the new-episodes words. */
public class HomeNewsTest {
    private static final long NOW = 1_800_000_000_000L, H = 3600_000L;

    private static Sports.Game game(String state, long start, String away, String as, String home, String hs, boolean fav) {
        Sports.Game g = new Sports.Game();
        g.state = state;
        g.start = start;
        g.path = "basketball/nba";
        g.away.nick = away;
        g.away.score = as;
        g.home.nick = home;
        g.home.score = hs;
        g.home.fav = fav;
        return g;
    }

    @Test
    public void finalsOfFollowedTeamsFromTheLast18Hours() {
        List<Sports.Game> gs = new ArrayList<>(Arrays.asList(
                game("post", NOW - 3 * H, "Kings", "104", "Heat", "112", true),
                game("post", NOW - 19 * H, "Bulls", "90", "Knicks", "99", true),       // too old
                game("post", NOW - 2 * H, "Suns", "100", "Jazz", "98", false),        // nobody followed
                game("in", NOW - H, "Lakers", "50", "Celtics", "48", true),           // not over
                game("post", NOW - H, "Nets", "", "Magic", "", true)));               // no score given
        assertEquals("Kings 104 \u2013 112 Heat \u00B7 Final", HomeNews.finals(gs, NOW));
    }

    @Test
    public void atMostTwoNewestFirst() {
        List<Sports.Game> gs = Arrays.asList(
                game("post", NOW - 5 * H, "A", "1", "B", "2", true),
                game("post", NOW - 2 * H, "C", "3", "D", "4", true),
                game("post", NOW - 9 * H, "E", "5", "F", "6", true));
        assertEquals("C 3 \u2013 4 D  \u00B7  A 1 \u2013 2 B \u00B7 Final", HomeNews.finals(gs, NOW));
        assertEquals("", HomeNews.finals(new ArrayList<>(), NOW));
    }

    @Test
    public void newEpisodesNameUpToThreeSeries() {
        assertEquals("", HomeNews.episodes(new ArrayList<>()));
        List<String[]> fresh = Arrays.asList(new String[]{"Severance"}, new String[]{"The Bear"}, new String[]{"Andor"}, new String[]{"Slow Horses"});
        assertEquals("New episodes \u00B7 Severance, The Bear, Andor", HomeNews.episodes(fresh));
    }
}
