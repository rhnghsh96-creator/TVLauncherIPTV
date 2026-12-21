package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.TimeZone;

/** Checks of the second bug hunt's fixes in the data files (29 Nov): marks, connections, threads and sports. */
public class HuntFix2DataTest {

    // ---- Library: an undo puts a title back at its place --------------------------------------------------

    @Test
    public void entryGoesBackToItsPlace() {
        List<String> keys = Arrays.asList("a", "b", "c", "d");
        assertEquals(Arrays.asList("a", "x", "b", "c", "d"), Library.withAt(keys, "x", 1));
        assertEquals(Arrays.asList("x", "a", "b", "c", "d"), Library.withAt(keys, "x", 0));
        assertEquals(Arrays.asList("a", "b", "c", "d", "x"), Library.withAt(keys, "x", 9));     // the list got shorter
        assertEquals(Arrays.asList("a", "c", "b", "d"), Library.withAt(keys, "c", 1));          // already there: moved, not doubled
    }

    // ---- Connections: questions sent as GET, games are no remakes, wording ----------------------------------

    @Test
    public void shortQuestionsGoInTheAddress() throws Exception {
        String facts = "query=" + java.net.URLEncoder.encode(Connections.factsQuery("tt0114709"), "UTF-8");
        assertTrue("the facts question fits an address: " + facts.length(), Connections.fitsAddress(facts));
        List<String> hundred = new ArrayList<>();
        for (int i = 0; i < 100; i++) hundred.add("tt" + (1000000 + i));
        assertTrue(Connections.fitsAddress("query=" + java.net.URLEncoder.encode(Connections.threadsQuery(hundred), "UTF-8")));
        char[] big = new char[8000];
        Arrays.fill(big, 'a');
        assertFalse(Connections.fitsAddress(new String(big)));
    }

    @Test
    public void gamesAndShortsAreNoRemakes() {
        String q = Connections.factsQuery("tt0114709");
        assertTrue(q.contains("FILTER NOT EXISTS { ?v wdt:P31/wdt:P279? wd:Q7889 }"));
        assertTrue(q.contains("FILTER NOT EXISTS { ?v wdt:P31 wd:Q24862 }"));
        // Inside the up/down/side part, before its grouping.
        int filter = q.indexOf("wd:Q7889"), group = q.indexOf("GROUP BY ?k ?v }");
        assertTrue(filter > 0 && filter < group);
    }

    @Test
    public void sourceWithoutAKindHasNoWordInBrackets() {
        assertEquals("Same source: Dune (novel)", Connections.sourceLabel("Dune", Arrays.asList("literary work", "novel")));
        assertEquals("Same source: Avengers", Connections.sourceLabel("Avengers", Collections.singletonList("superhero team")));
        assertEquals("Same source: Avengers", Connections.sourceLabel("Avengers", null));
        assertEquals("book", Connections.form(null));                     // form itself is unchanged
    }

    @Test
    public void centuriesAreNoSubject() {
        assertTrue(Connections.tooWide("20th century"));
        assertTrue(Connections.tooWide("2nd millennium"));
        assertFalse(Connections.tooWide("Apollo program"));
        assertFalse(Connections.tooWide("Cold War"));
    }

    // ---- Connections: threads only for the profile they came from -----------------------------------------

    @Test
    public void threadsBelongToTheirViewer() {
        String which = Arrays.asList("tt1", "tt2", "tt3", "tt4").toString();
        assertTrue(Connections.sameViewer(which, new HashSet<>(Arrays.asList("tt1", "tt2", "tt3"))));
        assertTrue(Connections.sameViewer(which, new HashSet<>(Arrays.asList("tt1", "tt2", "tt4", "tt9"))));   // a like since
        assertFalse(Connections.sameViewer(which, new HashSet<>(Arrays.asList("tt1", "tt8", "tt9"))));        // another viewer
        assertFalse(Connections.sameViewer(which, new HashSet<String>()));                                    // no likes
        assertFalse(Connections.sameViewer(null, new HashSet<>(Arrays.asList("tt1", "tt2", "tt3"))));
    }

    // ---- Sports: time not set, abandoned and canceled -------------------------------------------------------

    /** 05:00Z on 2026-12-27, a Sunday: how ESPN dates a game whose time is not set. */
    private static long sundayTbd() {
        Calendar k = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        k.clear();
        k.set(2026, Calendar.DECEMBER, 27, 5, 0);
        return k.getTimeInMillis();
    }

    private static Sports.Game nfl(long start, boolean tbd) {
        Sports.Game g = new Sports.Game();
        g.id = "football/nfl:" + start + tbd;
        g.path = "football/nfl";
        g.start = start;
        g.timeTbd = tbd;
        return g;
    }

    @Test
    public void gameWithNoTimeSaysSo() {
        Calendar day = Calendar.getInstance();
        day.clear();
        day.set(2026, Calendar.DECEMBER, 20);
        Sports.Game g = nfl(sundayTbd(), true);
        assertEquals("Sun · time TBD", Sports.badge(g, day.getTimeInMillis()));
        Calendar today = Calendar.getInstance();
        today.clear();
        today.set(2026, Calendar.DECEMBER, 27);
        assertEquals("Today · time TBD", Sports.tbdWords(sundayTbd(), today.getTimeInMillis()));
    }

    @Test
    public void gameWithNoTimeIsNeverAboutToStart() {
        long now = sundayTbd() + 3600_000L;                 // past the made-up 05:00Z
        assertTrue(Sports.aboutToStart(nfl(sundayTbd(), false), now));
        assertFalse(Sports.aboutToStart(nfl(sundayTbd(), true), now));
    }

    @Test
    public void gameWithNoTimeSortsAfterThatDaysGames() {
        Sports.Game tbd = nfl(sundayTbd(), true), noon = nfl(sundayTbd() + 12 * 3600_000L, false);
        List<Sports.Game> games = new ArrayList<>(Arrays.asList(tbd, noon));
        Sports.order(games);
        assertEquals(noon, games.get(0));
    }

    @Test
    public void abandonedAndCanceledHaveTheirOwnWords() {
        assertEquals("Postponed", Sports.offWords("STATUS_POSTPONED"));
        assertEquals("Canceled", Sports.offWords("STATUS_CANCELED"));
        assertEquals("Abandoned", Sports.offWords("STATUS_ABANDONED"));
        assertEquals(null, Sports.offWords("STATUS_FINAL"));
        assertEquals(null, Sports.offWords(null));
        Sports.Game g = nfl(sundayTbd(), false);
        g.state = "off";
        g.offWords = "Abandoned";
        assertEquals("Abandoned", Sports.badge(g, sundayTbd()));
        assertEquals("Abandoned", Sports.when(g));
    }
}
