package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The 29 Nov Encore changes: a mark keeps the title in place, the people row keeps who was let go, the
 * look-ahead's scheduling (newest first, one step at a time, a step a second, quiet after a 429), and which
 * section the section bar lights for a scroll position.
 */
public class EncoreUxTest {

    private static String[] t(String id) {
        return new String[]{"Title " + id, "2024", "", id, "IN"};
    }

    private static List<String> ids(List<String[]> l) {
        List<String> out = new ArrayList<>();
        for (String[] x : l) out.add(x[3]);
        return out;
    }

    private static Set<String> set(String... s) {
        return new HashSet<>(Arrays.asList(s));
    }

    // ---- a marked title keeps its place --------------------------------------------------------------------

    @Test
    public void markedTitleLeavingAListIsPutBackAtItsPlace() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"), t("d"));
        List<String[]> now = Arrays.asList(t("a"), t("c"), t("d"));          // b was marked watched: hidden
        assertEquals(Arrays.asList("a", "b", "c", "d"), ids(Kit.keepPlaces(before, now, set("b"))));
    }

    @Test
    public void onlyTitlesMarkedHereAreKept() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"));
        List<String[]> now = Arrays.asList(t("a"), t("c"));
        assertEquals(Arrays.asList("a", "c"), ids(Kit.keepPlaces(before, now, set("x"))));
        assertSame(now, Kit.keepPlaces(before, now, new HashSet<String>()));
        assertSame(now, Kit.keepPlaces(null, now, set("b")));
    }

    @Test
    public void newTitlesStayAndSeveralKeptOnesKeepTheirOrder() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"), t("d"));
        List<String[]> now = Arrays.asList(t("n"), t("a"), t("d"));           // n is new; b, c taken off
        assertEquals(Arrays.asList("n", "b", "c", "a", "d"), ids(Kit.keepPlaces(before, now, set("b", "c"))));
        // The last one gone from the end comes back at the end.
        assertEquals(Arrays.asList("a", "b"), ids(Kit.keepPlaces(Arrays.asList(t("a"), t("b")), java.util.Collections.singletonList(t("a")), set("b"))));
    }

    @Test
    public void dimmedOnlyWhereTheMarkWouldTakeTheTitleOut() {
        int watched = Library.WATCHED, liked = Library.LIKED | Library.WATCHED;
        assertTrue(Today.leaves("top0_1", 0, watched, true));
        assertFalse(Today.leaves("top0_1", 0, liked, true));              // liked stays in the charts
        assertFalse(Today.leaves("top0_1", 0, watched, false));           // "Hide what I've watched" off
        assertTrue(Today.leaves("cat", 0, Library.DISLIKED | Library.WATCHED, false));
        assertTrue(Today.leaves("picks_f", 0, Library.WATCHLIST, true));  // recommendations leave out anything marked
        assertTrue(Today.leaves("saved", 0, 0, true));
        assertFalse(Today.leaves("saved", 0, Library.WATCHLIST | Library.WATCHED, true));
        assertTrue(Today.leaves("liked", 0, Library.WATCHED, true));
        assertTrue(Today.leaves("own", Library.LIKED, Library.WATCHED, true));
        assertFalse(Today.leaves("own", Library.WATCHED, Library.WATCHED, true));
        assertFalse(Today.leaves("person_f_tp1", 0, watched, true));
        assertFalse(Today.leaves(null, 0, watched, true));
    }

    @Test
    public void marksAndButtonIconsFollowTheFlags() {
        assertEquals("", Today.marksOf(0));
        assertEquals("  ✓  ♥︎  +", Today.marksOf(Library.WATCHED | Library.LIKED | Library.WATCHLIST));
        assertEquals(Glyph.HEART_FULL, Today.markGlyph(Library.LIKED, true));
        assertEquals(Glyph.PLUS, Today.markGlyph(Library.WATCHLIST, false));
        assertEquals(Glyph.EYE, Today.markGlyph(Library.WATCHED, false));
    }

    // ---- the people row ------------------------------------------------------------------------------------

    @Test
    public void personLetGoKeepsTheirPlaceInTheRow() {
        List<Object[]> before = Arrays.asList(new Object[]{"A", "tp1", null}, new Object[]{"B", "tp2", null}, new Object[]{"S", "Q9", null});
        List<Object[]> now = Arrays.asList(new Object[]{"A", "tp1", null}, new Object[]{"S", "Q9", null});
        List<Object[]> out = Kit.keepEntries(before, now, set("tp2"));
        assertEquals(3, out.size());
        assertEquals("tp2", out.get(1)[1]);
        assertSame(now, Kit.keepEntries(before, now, new HashSet<String>()));
    }

    // ---- looking titles up ahead ---------------------------------------------------------------------------

    @Test
    public void newestSelectedTitleWinsAndGoesFirst() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        w.addIdle("i1", "i1", 40);
        w.want("a", "a");
        w.want("b", "b");                                         // a was passed over: b replaces it
        Object[] job = w.take(0);
        assertEquals("b", job[0]);
        assertNull(w.take(0));                                    // one step at a time
        w.done(10, true);                                         // b has more to do: it keeps its slot
        assertEquals("b", w.take(10)[0]);
        w.want("c", "c");                                         // the viewer moved on meanwhile
        w.done(20, true);                                         // b's remaining steps are dropped
        assertEquals("c", w.take(20)[0]);
        w.done(30, false);
        assertEquals("i1", w.take(30)[0]);                        // then the warm-up
    }

    @Test
    public void warmUpTakesAStepASecondAtMost() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        w.addIdle("x", "x", 40);
        w.addIdle("y", "y", 40);
        w.addIdle("x", "x", 40);                                  // once only
        assertEquals("x", w.take(0)[0]);
        w.done(100, true);                                        // x has more steps: back to the head
        assertNull(w.take(500));                                  // too soon
        assertEquals(1000, w.waitMs(100));
        assertEquals("x", w.take(1100)[0]);
        w.done(1200, false);
        assertNull(w.take(2100));
        assertEquals("y", w.take(2200)[0]);
        w.done(2300, false);
        assertEquals(-1, w.waitMs(2300));
    }

    @Test
    public void warmUpStopsOnAKeyAndHasAMost() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        for (int i = 0; i < 10; i++) w.addIdle("t" + i, "t" + i, 3);
        w.stopIdle();
        assertNull(w.take(0));
        w.want("s", "s");
        w.clear();                                                // the page closed
        assertNull(w.take(0));
        assertEquals(-1, w.waitMs(0));
    }

    @Test
    public void nothingStartsWhileBackedOff() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        w.want("a", "a");
        w.backOff(0, 60_000);
        assertNull(w.take(30_000));
        assertEquals(30_000, w.waitMs(30_000));
        assertEquals("a", w.take(60_000)[0]);
    }

    @Test
    public void quietForWhatWikidataSays() {
        assertEquals(60_000L, Franchise.quietFor(null));
        assertEquals(60_000L, Franchise.quietFor("Wed, 21 Oct 2026 07:28:00 GMT"));
        assertEquals(30_000L, Franchise.quietFor(" 30 "));
        assertEquals(10_000L, Franchise.quietFor("1"));
        assertEquals(600_000L, Franchise.quietFor("86400"));
    }

    // ---- the section bar -----------------------------------------------------------------------------------

    @Test
    public void sectionBarLightsTheSectionOnScreen() {
        int[] tops = {0, 800, 2000, Integer.MIN_VALUE, 3500};
        assertEquals(0, Today.currentSection(tops, 0, 120));
        assertEquals(0, Today.currentSection(tops, 600, 120));
        assertEquals(1, Today.currentSection(tops, 700, 120));    // its heading is near the top of the screen
        assertEquals(2, Today.currentSection(tops, 2500, 120));
        assertEquals(4, Today.currentSection(tops, 9000, 120));   // one not drawn yet is passed over
        assertEquals(-1, Today.currentSection(new int[]{Integer.MIN_VALUE}, 0, 120));
        assertEquals(1, Today.currentSection(new int[]{Integer.MIN_VALUE, 400}, 0, 120));
    }
}
