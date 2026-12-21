package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** Recommendations let go when Encore is left, lists ordered by their own marks, undo memory that expires. */
public class FixR3PicksTest {

    @Test
    public void untimedEntriesKeepTheOldNewestStoredFirstOrder() {
        assertEquals(Arrays.asList(3, 2, 1, 0), Library.newestFirst(Arrays.asList(0L, 0L, 0L, 0L)));
    }

    @Test
    public void aTitleMarkedNowComesFirstEvenWhenStoredLongAgo() {
        // Entry 0 was stored months ago (watched); liked just now it is first in Liked, ahead of newer entries.
        assertEquals(Arrays.asList(0, 2, 1), Library.newestFirst(Arrays.asList(500L, 0L, 0L)));
    }

    @Test
    public void timedEntriesGoNewestMarkFirstThenTheUntimedOnes() {
        assertEquals(Arrays.asList(1, 3, 2, 0), Library.newestFirst(Arrays.asList(0L, 900L, 0L, 300L)));
    }

    @Test
    public void sameTimeMarksKeepNewestStoredFirst() {
        // A bulk add to the watchlist marks many in the same moment.
        assertEquals(Arrays.asList(2, 1, 0), Library.newestFirst(Arrays.asList(7L, 7L, 7L)));
    }

    @Test
    public void emptyListOrdersToNothing() {
        assertTrue(Library.newestFirst(new ArrayList<Long>()).isEmpty());
    }

    @Test
    public void freshRecommendationsWaitOnlyAWhile() {
        long since = 1_000_000L;
        assertTrue(Charts.keepsBack(since, since));
        assertTrue(Charts.keepsBack(since, since + Charts.MOST_WAIT_MS - 1));
        assertFalse(Charts.keepsBack(since, since + Charts.MOST_WAIT_MS));
        assertFalse(Charts.keepsBack(since, since + 3 * 3600_000L));
    }

    @Test
    public void undoMemoryLastsAboutAMinute() {
        assertEquals(60_000L, Library.UNDO_MS);
    }

    @Test
    public void aTitleMarkedOnThePageStaysPutWhenAnotherComesFirst() {
        // Watchlist shown {b, c, d}; c is unsaved here and a is newly saved: a goes first, c keeps its slot.
        List<String[]> before = Arrays.asList(t("b"), t("c"), t("d"));
        List<String[]> now = Arrays.asList(t("a"), t("b"), t("d"));
        List<String[]> shown = Kit.keepPlaces(before, now, new HashSet<>(Arrays.asList("c")));
        assertEquals(Arrays.asList("a", "c", "b", "d"), ids(shown));
    }

    private static String[] t(String id) {
        return new String[]{id, "2020", "", id, "us"};
    }

    private static List<String> ids(List<String[]> l) {
        List<String> out = new ArrayList<>();
        for (String[] x : l) out.add(x[3]);
        return out;
    }
}
