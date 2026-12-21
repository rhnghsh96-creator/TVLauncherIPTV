package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Fixes from the third review: the pinned bar and Up, the smart list's services, the scores' fresh badges. */
public class Review3Test {

    private static String args(String words) {
        SmartSearch.Filter f = SmartSearch.parse(words, 2026);
        return SmartSearch.args(f, 0, false);
    }

    @Test
    public void myServicesAndANamedServiceAskForTheNamedOneOnly() {
        String a = args("comedies on my services on netflix");
        assertFalse(a, a.contains("%P"));
        assertTrue(a, a.contains("packages: [\"nfx\"]"));
        assertEquals(1, a.split("packages", -1).length - 1);
        assertFalse(SmartSearch.note(SmartSearch.parse("comedies on my services on netflix", 2026)).contains("your services"));
    }

    @Test
    public void myServicesAloneStillMeansTheViewersOwn() {
        String a = args("comedies on my services");
        assertTrue(a, a.contains("%P"));
        assertFalse(a, a.contains("packages: ["));
    }

    // Page coordinates {left, top, right, bottom}: the bar is pinned at the top of the screen (y 100-140), the
    // scrolling page has been scrolled so the row above the selected one is measured above the bar (y -200).
    private static final int[] BAR = {0, 100, 200, 140};
    private static final int[] ROW_ABOVE = {0, -200, 200, -50};
    private static final int[] SELECTED = {0, 300, 200, 450};
    private static final int[] ROW_BELOW = {0, 500, 200, 650};

    @Test
    public void upFromTheBodyGoesToTheRowAboveNotTheBar() {
        List<int[]> rects = Arrays.asList(BAR, ROW_ABOVE, ROW_BELOW);
        List<Boolean> inBody = Arrays.asList(false, true, true);
        // Plain nearest-thing search picks the bar, which is the bug.
        assertEquals(0, Kit.nextInDirection(SELECTED, rects, View.FOCUS_UP));
        assertEquals(1, Kit.nextKeepingToBody(SELECTED, true, rects, inBody, View.FOCUS_UP));
        assertEquals(2, Kit.nextKeepingToBody(SELECTED, true, rects, inBody, View.FOCUS_DOWN));
    }

    @Test
    public void upFromTheFirstRowStillReachesTheBar() {
        List<int[]> rects = Arrays.asList(BAR, ROW_BELOW);
        List<Boolean> inBody = Arrays.asList(false, true);
        assertEquals(0, Kit.nextKeepingToBody(SELECTED, true, rects, inBody, View.FOCUS_UP));
        // From the bar, Down goes into the page as before.
        assertEquals(1, Kit.nextKeepingToBody(BAR, false, rects, inBody, View.FOCUS_DOWN));
    }

    @Test
    public void aWarmUpStepStoppedByAKeyIsNotQueuedAgain() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        w.addIdle("a", "A", 10);
        assertEquals("a", w.take(0)[0]);
        w.stopIdle();                        // a key while "a" was being looked up
        w.done(10, true);                    // "a" has more steps, but the warm-up was stopped
        assertEquals(-1, w.waitMs(5000));
        assertEquals(null, w.take(5000));
    }

    @Test
    public void aWarmUpStepNotStoppedGoesOnWithTheSameTitle() {
        Kit.Warmer<String> w = new Kit.Warmer<>(1000);
        w.addIdle("a", "A", 10);
        w.addIdle("b", "B", 10);
        assertEquals("a", w.take(0)[0]);
        w.done(10, true);
        assertEquals("a", w.take(2000)[0]);
    }

    @Test
    public void theGenreCardCountsShareOfTitles() {
        assertEquals(57, YoursData.percentOf(49, 86));
        assertEquals(0, YoursData.percentOf(3, 0));
    }
}
