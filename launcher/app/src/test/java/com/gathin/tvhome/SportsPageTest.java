package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/** Checks of the Sports page: games grouped by league in the right order, and the pieces of a game's page. */
public class SportsPageTest {

    private static final long HOUR = 3600_000L, NOW = 1_800_000_000_000L;

    private static Sports.Game game(String path, String league, String id, String state, long start) {
        Sports.Game g = new Sports.Game();
        g.id = path + ":" + id;
        g.path = path;
        g.leagueName = league;
        g.state = state;
        g.start = start;
        return g;
    }

    @SuppressWarnings("unchecked")
    private static List<String> ids(Object[] league) {
        List<String> out = new ArrayList<>();
        for (Sports.Game g : (List<Sports.Game>) league[3]) out.add(Sports.eventId(g));
        return out;
    }

    @Test
    public void leaguesWithALiveGameComeFirstThenTheSoonest() {
        List<Sports.Game> all = Arrays.asList(
                game("basketball/nba", "NBA", "n1", "pre", NOW + 5 * HOUR),
                game("soccer/eng.1", "Premier League", "e1", "post", NOW - 3 * HOUR),
                game("football/nfl", "NFL", "f1", "pre", NOW + 1 * HOUR),
                game("soccer/esp.1", "La Liga", "s1", "in", NOW - HOUR),
                game("basketball/nba", "NBA", "n2", "in", NOW - HOUR / 2));
        List<Object[]> by = Sports.byLeague(all);
        assertEquals(4, by.size());
        // Two leagues with a live game, by that game's start; then NFL (sooner than nothing); finished-only last.
        assertEquals("La Liga", by.get(0)[0]);
        assertEquals("NBA", by.get(1)[0]);
        assertEquals("NFL", by.get(2)[0]);
        assertEquals("Premier League", by.get(3)[0]);
        assertEquals("basketball/nba", by.get(1)[1]);
        assertEquals(Arrays.asList("n2", "n1"), ids(by.get(1)));
    }

    @Test
    public void withinALeagueLiveThenUpcomingThenFinishedLatestFirst() {
        List<Sports.Game> all = Arrays.asList(
                game("soccer/eng.1", "Premier League", "done-early", "post", NOW - 6 * HOUR),
                game("soccer/eng.1", "Premier League", "later", "pre", NOW + 4 * HOUR),
                game("soccer/eng.1", "Premier League", "done-late", "post", NOW - 2 * HOUR),
                game("soccer/eng.1", "Premier League", "soon", "pre", NOW + HOUR),
                game("soccer/eng.1", "Premier League", "on", "in", NOW - HOUR));
        List<Object[]> by = Sports.byLeague(all);
        assertEquals(1, by.size());
        assertEquals(Arrays.asList("on", "soon", "later", "done-late", "done-early"), ids(by.get(0)));
    }

    @Test
    public void leagueLogosFallBackToESPNsFixedAddress() {
        assertEquals("https://a.espncdn.com/i/teamlogos/leagues/500-dark/nba.png", Sports.pageLogo("basketball/nba"));
        assertEquals("", Sports.pageLogo("basketball/nothing"));
        Object[] l = Sports.byLeague(Arrays.asList(game("hockey/nhl", "NHL", "1", "pre", NOW))).get(0);
        assertTrue(((String) l[2]).endsWith("/nhl.png"));
    }

    @Test
    public void everyFollowableLeagueHasALogoForADarkPage() {
        // The Premier League's and La Liga's were missing: their ordinary logos are dark on dark.
        assertTrue(Sports.leagueLogoUrl("soccer/eng.1").contains("500-dark/23.png"));
        assertTrue(Sports.leagueLogoUrl("soccer/esp.1").contains("500-dark/15.png"));
        for (String[] l : Sports.FOLLOWABLE) assertTrue(l[1], !Sports.leagueLogoUrl(l[0]).isEmpty());
    }

    @Test
    public void bigLeaguesAndFormulaOneAreFollowedUntilChanged() {
        java.util.Set<String> never = Sports.leaguesFrom(null);
        assertTrue(never.contains("soccer/eng.1"));
        assertTrue(never.contains("soccer/uefa.champions"));
        assertTrue(never.contains("racing/f1"));
        assertTrue(!never.contains("basketball/nba"));
        // The old value held only the leagues on top of the always-on ones: they are kept, and the defaults stay.
        java.util.Set<String> old = Sports.leaguesFrom("basketball/nba");
        assertTrue(old.contains("basketball/nba"));
        assertTrue(old.contains("soccer/esp.1"));
        // Once changed, the list is whole: a default turned off stays off.
        java.util.Set<String> mine = Sports.leaguesFrom(Sports.leaguesValue(Arrays.asList("basketball/nba", "soccer/ind.1")));
        assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("basketball/nba", "soccer/ind.1")), mine);
        assertTrue(Sports.leaguesFrom(Sports.leaguesValue(new ArrayList<String>())).isEmpty());
        for (String p : Sports.DEFAULT_LEAGUES) assertTrue(p, !Sports.followableName(p).isEmpty());
    }

    @Test
    public void rowTitleNamesWhatIsFollowed() {
        assertEquals("Soccer, Formula 1 & NBA", Sports.bigTitle(new java.util.LinkedHashSet<>(Arrays.asList("soccer/eng.1", "racing/f1", "basketball/nba"))));
        assertEquals("NFL", Sports.bigTitle(new java.util.LinkedHashSet<>(Arrays.asList("football/nfl"))));
        assertEquals("Leagues you follow", Sports.bigTitle(new java.util.LinkedHashSet<String>()));
    }

    @Test
    public void theBigPictureTakesLiveThenSoonThenRecentFollowedFirst() {
        Sports.Game later = game("soccer/eng.1", "Premier League", "later", "pre", NOW + 20 * HOUR);
        Sports.Game soon = game("soccer/eng.1", "Premier League", "soon", "pre", NOW + 2 * HOUR);
        Sports.Game mine = game("soccer/eng.1", "Premier League", "mine", "pre", NOW + 30 * HOUR);
        mine.home.fav = true;
        Sports.Game live = game("soccer/eng.1", "Premier League", "live", "in", NOW - HOUR);
        Sports.Game done = game("soccer/eng.1", "Premier League", "done", "post", NOW - 5 * HOUR);
        Sports.Game far = game("soccer/eng.1", "Premier League", "far", "pre", NOW + 6 * 24 * HOUR);
        Sports.Game off = game("soccer/eng.1", "Premier League", "off", "off", NOW + HOUR);
        List<Sports.Game> got = Sports.heroGames(Arrays.asList(later, soon, mine, live, done, far, off), 5, NOW);
        List<String> ids = new ArrayList<>();
        for (Sports.Game g : got) ids.add(Sports.eventId(g));
        assertEquals(Arrays.asList("live", "mine", "soon", "later", "done"), ids);
        assertEquals(2, Sports.heroGames(Arrays.asList(later, soon, mine), 2, NOW).size());
    }

    @Test
    public void aGameStillPreLongAfterItsStartIsNotPutUpAsComing() {
        Sports.Game stale = game("soccer/eng.1", "Premier League", "stale", "pre", NOW - 4 * HOUR);
        Sports.Game ok = game("soccer/eng.1", "Premier League", "ok", "pre", NOW + HOUR);
        List<Sports.Game> got = Sports.heroGames(Arrays.asList(stale, ok), 5, NOW);
        assertEquals(1, got.size());
        assertEquals("soccer/eng.1:ok", got.get(0).id);
    }

    @Test
    public void thePicturePutsAtMostTwoOfALeagueFirstThenFillsUp() {
        List<Sports.Game> all = new ArrayList<>();
        for (int i = 0; i < 4; i++) all.add(game("soccer/eng.1", "PL", "a" + i, "pre", NOW + (i + 1) * HOUR));
        all.add(game("basketball/nba", "NBA", "b0", "pre", NOW + 5 * HOUR));
        all.add(game("hockey/nhl", "NHL", "c0", "pre", NOW + 6 * HOUR));
        List<Sports.Game> got = Sports.heroGames(all, 4, NOW, 2);
        List<String> ids = new ArrayList<>();
        for (Sports.Game g : got) ids.add(g.id);
        assertEquals(Arrays.asList("soccer/eng.1:a0", "soccer/eng.1:a1", "basketball/nba:b0", "hockey/nhl:c0"), ids);
        assertEquals(5, Sports.heroGames(all, 5, NOW, 2).size());
    }

    @Test
    public void aSummaryWithoutAStateSaysSoInsteadOfClaimingPre() throws Exception {
        assertTrue(!Sports.parseSummary("soccer/eng.1", new org.json.JSONObject("{}")).hasState);
    }

    @Test
    public void theBigPicturesPhotoIsAboutItsTeamsAndNeverTwice() {
        Sports.Game g = game("soccer/eng.1", "Premier League", "1", "pre", NOW);
        g.away.id = "359";
        g.home.id = "382";
        Sports.Story other = new Sports.Story();
        other.image = "http://x/other.jpg";
        Sports.Story about = new Sports.Story();
        about.image = "http://x/about.jpg";
        about.teamIds.add("382");
        java.util.Set<String> used = new java.util.HashSet<>();
        assertEquals("http://x/about.jpg", Sports.heroPicture(g, Arrays.asList(other, about), used));
        // A story about no team of this game is never used (it showed another club's crest behind the game).
        assertEquals("", Sports.heroPicture(g, Arrays.asList(other, about), used));
        // One about one of them and another club is not used either; one about both comes first.
        Sports.Story mixed = new Sports.Story();
        mixed.image = "http://x/mixed.jpg";
        mixed.teamIds.add("359");
        mixed.teamIds.add("999");
        Sports.Story both = new Sports.Story();
        both.image = "http://x/both.jpg";
        both.teamIds.add("359");
        both.teamIds.add("382");
        java.util.Set<String> fresh = new java.util.HashSet<>();
        assertEquals("http://x/both.jpg", Sports.heroPicture(g, Arrays.asList(mixed, about, both), fresh));
        assertEquals("http://x/about.jpg", Sports.heroPicture(g, Arrays.asList(mixed, about, both), fresh));
        assertEquals("", Sports.heroPicture(g, Arrays.asList(mixed, about, both), fresh));
        assertEquals("", Sports.heroPicture(g, null, used));
    }

    @Test
    public void teamColoursReadUnderWhiteWords() {
        assertEquals(0, Sports.teamColor("", "nope"));
        assertEquals(0xFF000000 | 0x1a2b3c, Sports.hexColor("#1A2B3C"));
        int red = Sports.teamColor("c8102e", "ffffff");
        assertTrue(Ui.light(red) <= 0.42f);
        // White first colour: the other one is used.
        assertEquals(Sports.teamColor("034694", ""), Sports.teamColor("ffffff", "034694"));
        // Black with a real second colour: the second.
        assertEquals(Sports.teamColor("fdb913", ""), Sports.teamColor("000000", "fdb913"));
        assertTrue(Ui.light(Sports.teamColor("fdb913", "")) <= 0.42f);
    }

    @Test
    public void shootoutsAndStoryTimesInWords() {
        Sports.Game g = game("soccer/usa.1", "MLS", "1", "post", NOW);
        assertEquals("", Sports.pensWords(g));
        g.away.shootout = "3";
        g.home.shootout = "5";
        assertEquals("3-5 Pens", Sports.pensWords(g));
        assertEquals("Just now", Sports.ago(NOW - 30_000L, NOW));
        assertEquals("25m ago", Sports.ago(NOW - 25 * 60_000L, NOW));
        assertEquals("3h ago", Sports.ago(NOW - 3 * HOUR, NOW));
        assertEquals("Yesterday", Sports.ago(NOW - 30 * HOUR, NOW));
        assertEquals("", Sports.ago(0, NOW));
    }

    @Test
    public void standingsColumnsAndOrder() {
        assertEquals("Pts", Sports.standingKeys("soccer/eng.1")[5][1]);
        assertEquals("GB", Sports.standingKeys("basketball/nba")[3][1]);
        assertEquals("OTL", Sports.standingKeys("hockey/nhl")[3][1]);
        assertEquals(Arrays.asList("GP", "GD", "Pts"), Sports.cardColumns(Arrays.asList("GP", "W", "D", "L", "GD", "Pts")));
        assertEquals(Arrays.asList("W", "L", "PCT", "GB"), Sports.cardColumns(Arrays.asList("W", "L", "PCT", "GB")));
        List<Sports.Standing> rows = new ArrayList<>();
        for (int r : new int[]{15, 1, 999, 2}) {
            Sports.Standing s = new Sports.Standing();
            s.rank = r;
            s.name = "r" + r;
            rows.add(s);
        }
        Sports.sortStandings(rows);
        assertEquals("r1", rows.get(0).name);
        assertEquals("r2", rows.get(1).name);
        assertEquals("r15", rows.get(2).name);
        assertEquals("r999", rows.get(3).name);
    }

    @Test
    public void leadersShowTheFigureAndAShortName() {
        assertEquals("5", Sports.leaderValue("Goals", "Matches: 12, Goals: 5"));
        assertEquals("3", Sports.leaderValue("Assists", "Matches: 12, Assists: 3"));
        assertEquals("7", Sports.leaderValue("Shots", "Matches: 2, Total Shots: 7"));
        assertEquals("27 PTS", Sports.leaderValue("Points", "27 PTS"));
        assertEquals("O. McBurnie", Sports.shortName("", "Oli McBurnie"));
        assertEquals("C. White", Sports.shortName("C. White", "Coby White"));
        assertEquals("Pelé", Sports.shortName(null, "Pelé"));
    }

    @Test
    public void eventIdDropsTheLeaguePath() {
        assertEquals("401910061", Sports.eventId(game("basketball/nba", "NBA", "401910061", "pre", NOW)));
    }

    @Test
    public void newestFirstKeepsTheLastFew() {
        assertEquals(Arrays.asList(5, 4, 3), Sports.newestFirst(Arrays.asList(1, 2, 3, 4, 5), 3));
        assertEquals(Arrays.asList(2, 1), Sports.newestFirst(Arrays.asList(1, 2), 30));
    }

    @Test
    public void clockLinesSpeakEachSport() {
        assertEquals("67'", Sports.clockLine("soccer/eng.1", 2, "67'"));
        assertEquals("Q3 4:12", Sports.clockLine("basketball/nba", 3, "4:12"));
        assertEquals("OT 1:00", Sports.clockLine("basketball/nba", 5, "1:00"));
        assertEquals("H2 10:00", Sports.clockLine("basketball/mens-college-basketball", 2, "10:00"));
        assertEquals("Q2 10:00", Sports.clockLine("basketball/womens-college-basketball", 2, "10:00"));
        assertEquals("P2 11:05", Sports.clockLine("hockey/nhl", 2, "11:05"));
        assertEquals("Inn 7", Sports.clockLine("baseball/mlb", 7, ""));
        assertEquals("Q4 0:00", Sports.clockLine("football/nfl", 4, "0:00"));
    }

    @Test
    public void statBarsReadNumbersTimesAndPercents() {
        assertEquals(36.1, Sports.statNumber("36.1"), 1e-9);
        assertEquals(29 * 60 + 44, Sports.statNumber("29:44"), 1e-9);
        assertEquals(49, Sports.statNumber("49%"), 1e-9);
        assertTrue(Double.isNaN(Sports.statNumber("37-76")));
        assertEquals(0.25f, Sports.statShare("1", "3"), 1e-6);
        assertEquals(0.5f, Sports.statShare("0", "0"), 1e-6);
        assertEquals(0.5f, Sports.statShare("", "4"), 1e-6);
    }

    @Test
    public void pickStatsTakesTheKnownOnesInOrderAndSkipsWords() {
        LinkedHashMap<String, String[]> all = new LinkedHashMap<>();
        all.put("foulsCommitted", new String[]{"Fouls", "13", "8"});
        all.put("possessionPct", new String[]{"Possession", "36.1", "63.9"});
        all.put("fieldGoalsMade-fieldGoalsAttempted", new String[]{"FG", "37-76", "40-84"});
        all.put("totalShots", new String[]{"SHOTS", "14", "21"});
        List<String[]> got = Sports.pickStats(all);
        assertEquals(3, got.size());
        assertEquals("Possession", got.get(0)[0]);
        assertEquals("36.1%", got.get(0)[1]);
        assertEquals("Shots", got.get(1)[0]);
        assertEquals("Fouls", got.get(2)[0]);
    }

    @Test
    public void pickStatsOfAnUnknownSportTakesItsFirstNumbers() {
        LinkedHashMap<String, String[]> all = new LinkedHashMap<>();
        for (int i = 0; i < 9; i++) all.put("thing" + i, new String[]{"Thing " + i, String.valueOf(i), "1"});
        all.put("words", new String[]{"Words", "a-b", "c"});
        assertEquals(Sports.STATS, Sports.pickStats(all).size());
    }

    @Test
    public void logosAreDecodedSmall() {
        assertEquals(4, SportsActivity.sampleFor(500, 500, 96));
        assertEquals(1, SportsActivity.sampleFor(120, 80, 96));
        assertEquals(2, SportsActivity.sampleFor(200, 100, 96));
    }

    @Test
    public void whereWordsForACard() {
        Sports.Game g = game("basketball/nba", "NBA", "1", "pre", NOW);
        assertEquals("", Sports.whereWords(g));
        g.app = "ESPN";
        assertEquals("in the ESPN app", Sports.whereWords(g));
        g.app = "";
        g.on.add("TNT");
        assertEquals("TNT · not in your channels", Sports.whereWords(g));
        g.state = "post";
        assertEquals("Was on TNT", Sports.whereWords(g));
    }
}
