package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The Guide lists only the favourites, and reads each row's programmes as Home's tile does. Seen on the TV: Home's
 * CNBC tile (key "0:787056") said "CNBC · Europe Squawk Box" while the Guide's CNBC row said "No schedule".
 */
public class GuideFavouritesTest {

    private static final long M = GuideMath.MINUTE;
    private static final long NOON = 1795867200000L;

    private static IptvDb.Show show(long start, long stop, String title) {
        IptvDb.Show s = new IptvDb.Show();
        s.start = start;
        s.stop = stop;
        s.title = title;
        return s;
    }

    @Test
    public void homeTilesComeFirstThenLiveFavouritesWithoutRepeats() {
        // CNBC and COLORS are Home tiles only (not Live TV favourites): before, the Guide's rows came from iptv_fav
        // alone, so its CNBC was another stream (from a section) that has no programmes.
        List<String> home = Arrays.asList("0:787056", "0:5501");
        List<String> sids = GuideMath.favouriteSids(home, "0:900,1:42,0:5501,2:7");
        assertEquals(Arrays.asList("787056", "5501", "900"), sids);
        // The row's id is the very one Home reads its "now on" line with.
        assertEquals("787056", GuideMath.sidOf("0:787056"));
    }

    @Test
    public void noFavouritesGivesNoRows() {
        assertTrue(GuideMath.favouriteSids(new ArrayList<>(), "").isEmpty());
        assertTrue(GuideMath.favouriteSids(null, "1:3,2:4").isEmpty());
    }

    @Test
    public void anEmptyAnswerNeverHidesProgrammesTheStickHas() {
        List<IptvDb.Show> db = Collections.singletonList(show(NOON - 20 * M, NOON + 40 * M, "Europe Squawk Box"));
        List<IptvDb.Show> empty = new ArrayList<>();
        // The empty provider answer came first (cached), then the stick's schedule: the programmes win.
        assertEquals(db, GuideMath.keep(empty, db));
        // And the other way round.
        assertEquals(db, GuideMath.keep(db, empty));
        assertTrue(GuideMath.keep(null, empty).isEmpty());
    }

    @Test
    public void whatHomeCallsOnNowIsACellOfTheRow() {
        long now = NOON + 10 * M;
        List<IptvDb.Show> kept = IptvDb.upcoming(Arrays.asList(
                show(NOON - 20 * M, NOON + 40 * M, "Europe Squawk Box"),
                show(NOON + 40 * M, NOON + 100 * M, "Worldwide Exchange")), 24, now);
        long origin = GuideMath.origin(now, 0);
        List<GuideMath.Cell> cells = GuideMath.cells(kept, origin, origin + GuideMath.SPAN);
        GuideMath.Cell first = cells.get(GuideMath.at(cells, now));
        assertFalse(first.empty);
        assertEquals("Europe Squawk Box", first.title);
    }
}
