package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks of the fixes from the second review of the night's merges (29 Nov) that are pure logic. */
public class Review2Test {

    // ---- 1: a universe keeps its newest and best-known titles -----------------------------------------------

    @Test
    public void membersQueryLeavesOutGamesAndShortsAndKeepsTheBestKnown() {
        String q = Franchise.membersQuery(new String[]{Franchise.SERIES, "Q462", "Star Wars"});
        assertTrue(q.contains("FILTER NOT EXISTS { ?m wdt:P31/wdt:P279? wd:Q7889 }"));           // video games
        assertTrue(q.contains("wd:Q24862"));                                                     // short films
        assertTrue(q.contains("wd:Q21191270"));                                                  // episodes still
        assertTrue(q.contains("ORDER BY DESC(MAX(?n)) LIMIT " + (Franchise.MOST * 2)));
        String studio = Franchise.membersQuery(new String[]{Franchise.STUDIO, "Q242446", "Lucasfilm"});
        assertTrue(studio.contains("ORDER BY DESC(?date) LIMIT " + Franchise.MOST));            // newest released, as before
        assertTrue(studio.contains("wd:Q7889"));
    }

    /** A members answer: header, then {item, imdb, name, date, groups}, in the order Wikidata gave them. */
    private static List<String[]> rows(String[]... r) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"m", "imdb", "name", "date", "groups"});
        out.addAll(Arrays.asList(r));
        return out;
    }

    @Test
    public void theTitleAskedFromAndItsOwnSeriesComeFirstForTheCut() {
        List<String[]> rows = rows(
                new String[]{"q1", "tt1", "A New Hope", "1977-05-25", "Original trilogy"},
                new String[]{"q2", "tt2", "Empire", "1980-05-21", "Original trilogy"},
                new String[]{"q3", "tt3", "Rogue One", "2016-12-13", "Anthology"},
                new String[]{"q4", "tt4", "Solo", "2018-05-23", "Anthology"},
                new String[]{"q5", "tt5", "The Mandalorian", "2019-11-12", ""});
        List<String[]> members = Franchise.members(rows, false);
        List<String[]> order = Franchise.famousFirst(members, rows, "tt4");
        assertEquals("tt4", order.get(0)[0]);
        assertEquals("tt3", order.get(1)[0]);                     // Solo's own series next
        assertEquals("tt1", order.get(2)[0]);                     // then in Wikidata's order (best known first)
        assertEquals(5, order.size());
        // Asked from nowhere: Wikidata's order as it came.
        assertEquals("tt1", Franchise.famousFirst(members, rows, "").get(0)[0]);
        assertEquals("tt5", Franchise.famousFirst(members, rows, "tt5").get(0)[0]);
    }

    @Test
    public void theCutComesAfterTheCatalogueAndKeepsReleaseOrder() {
        List<String[]> inOrder = new ArrayList<>(), wanted = new ArrayList<>(), got = new ArrayList<>();
        List<Integer> from = new ArrayList<>();
        int n = Franchise.MOST * 2 + 40;
        for (int i = 0; i < n; i++) inOrder.add(new String[]{"tt" + i, "T" + i, String.format("%04d", 1900 + i), ""});
        // Wanted newest first (as the best known might be); the catalogue has only every other one.
        for (int i = n - 1; i >= 0; i--) wanted.add(inOrder.get(i));
        for (int w = 0; w < wanted.size(); w++) {
            if (w % 2 == 1) continue;
            got.add(new String[]{wanted.get(w)[1]});
            from.add(w);
        }
        List<String[]> out = Franchise.mostOf(got, from, wanted, inOrder);
        assertEquals(Franchise.MOST, out.size());                 // the first MOST found, in the order wanted
        // Back in release order, the newest (first wanted) included.
        assertEquals("T" + (n - 1 - 2 * (Franchise.MOST - 1)), out.get(0)[0]);
        assertEquals("T" + (n - 1), out.get(out.size() - 1)[0]);
        // Fewer found than a page shows: all kept.
        assertEquals(1, Franchise.mostOf(got.subList(0, 1), from.subList(0, 1), wanted, inOrder).size());
    }

    // ---- 2: a full picture queue lets the unwanted jobs go first --------------------------------------------

    @Test
    public void aFullQueueDropsStaleJobsBeforeTheOldestOnes() {
        java.util.concurrent.LinkedBlockingDeque<Runnable> q = IptvStore.newestFirst(3);
        final boolean[] stale = new boolean[6];
        Runnable[] jobs = new Runnable[6];
        for (int i = 0; i < 6; i++) {
            final int at = i;
            jobs[i] = new IptvStore.Job(() -> stale[at], () -> { });
        }
        stale[1] = stale[2] = true;                               // scrolled away
        for (int i = 0; i < 4; i++) q.offer(jobs[i]);
        assertEquals("over the cap: the two stale ones went", 2, q.size());
        assertTrue("the first asked (top of the page) still waits", q.contains(jobs[0]));
        assertFalse(q.contains(jobs[1]) || q.contains(jobs[2]));
        q.offer(jobs[4]);
        assertTrue(q.contains(jobs[0]));
        q.offer(jobs[5]);
        assertEquals(3, q.size());
        assertFalse("nothing stale left: the oldest goes", q.contains(jobs[0]));
        assertTrue(q.poll() == jobs[5]);
        assertTrue(IptvStore.MOST_WAITING >= 250);
    }

    // ---- 4: full-screen pictures from TMDB come in a screen's size ------------------------------------------

    @Test
    public void aScreenWidePictureAsksForTheBiggerSize() {
        String a = "https://image.tmdb.org/t/p/original/x.jpg";
        assertTrue(IptvStore.sized(a, 1920).contains("/t/p/w1280/"));
        assertTrue(IptvStore.sized(a, 480).contains("/t/p/w500/"));
        assertTrue(IptvStore.sized(a, 200).contains("/t/p/w342/"));
        // A 1440 px still for a 1920 px screen is read whole, not halved.
        assertEquals(1, IptvStore.decodeSize(1440, 1920)[0]);
    }

    // ---- 5: the quick menu's list row comes from the page's list only on that page --------------------------

    @Test
    public void quickMenuWithoutAListPageOffersMarksInTheirUsualOrder() {
        assertEquals(Arrays.asList(Library.WATCHLIST, Library.LIKED, Library.DISLIKED, Library.WATCHED), Today.markOrder(0));
        assertFalse(Today.quickWords(Library.LIKED, Library.LIKED, 0).startsWith("Remove from"));
    }
}
