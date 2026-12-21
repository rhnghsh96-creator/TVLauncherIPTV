package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** Which live games Up/Down moves between in the player, and in what order. */
public class GameRingTest {

    private static Sports.Game g(String id, String path, String state, long start, boolean fav, boolean channel) {
        Sports.Game g = new Sports.Game();
        g.id = id;
        g.path = path;
        g.state = state;
        g.start = start;
        g.home.fav = fav;
        if (channel) {
            g.channel = new Xtream.Item();
            g.channel.id = "ch" + id;
            g.channel.name = "Channel " + id;
        }
        return g;
    }

    @Test
    public void followedTeamsThenLeaguesThenStartTime() {
        Sports.Game cur = g("cur", "basketball/nba", "in", 50, false, true);
        List<Sports.Game> seen = Arrays.asList(
                g("late", "hockey/nhl", "in", 30, false, true),
                g("league", "football/nfl", "in", 40, false, true),
                g("fav", "hockey/nhl", "in", 90, true, true),
                g("early", "hockey/nhl", "in", 10, false, true),
                g("over", "hockey/nhl", "post", 5, true, true),          // finished
                g("nochan", "hockey/nhl", "in", 5, true, false),         // no channel matched
                g("cur", "basketball/nba", "in", 50, false, true));      // the same game read twice
        List<Sports.Game> r = Sports.ring(seen, cur, new HashSet<>(Collections.singletonList("football/nfl")));
        StringBuilder ids = new StringBuilder();
        for (Sports.Game x : r) ids.append(x.id).append(' ');
        assertEquals("fav league early late cur ", ids.toString());
    }

    @Test
    public void aGameWithoutAChannelGivesNoRing() {
        Sports.Game cur = g("cur", "basketball/nba", "in", 50, false, false);
        assertEquals(0, Sports.ring(Collections.emptyList(), cur, new HashSet<>()).size());
    }
}
