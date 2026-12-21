package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Checks of the 28 Nov fixes to Encore and Prelude (Today, Kit, Ui): moving the selector, finding it again. */
public class TodayFixTest {

    private static int[] box(int left, int top, int right, int bottom) {
        return new int[]{left, top, right, bottom};
    }

    /** Encore's top row, the YOURS row under it, and a picture 13,046 px further down (the owner's photo). */
    @Test
    public void downFromTheTopRowGoesToTheRowBelowNotTheLastSection() {
        int[] watched = box(1000, 190, 1180, 230);
        List<int[]> rest = Arrays.asList(
                box(888, 268, 1096, 308),          // "Share watchlist", just below and in line
                box(656, 268, 864, 308),           // "Badges"
                box(804, 13236, 1116, 13420));     // "Alone", in the Documentary row at the bottom
        assertEquals(0, Kit.nextInDirection(watched, rest, View.FOCUS_DOWN));
    }

    /** Android's own sum overflowed for anything between about 12,850 and 18,170 px away: none of them may win. */
    @Test
    public void farAwayThingsNeverBeatNearOnes() {
        for (int far = 12_000; far < 40_000; far += 250) {
            int[] src = box(100, 100, 300, 150);
            List<int[]> rest = Arrays.asList(box(400, 300, 600, 350), box(150, 100 + far, 350, 150 + far));
            assertEquals("at " + far + " px", 0, Kit.nextInDirection(src, rest, View.FOCUS_DOWN));
            int[] low = box(100, 100 + far, 300, 150 + far);
            List<int[]> above = Arrays.asList(box(400, far - 200, 600, far - 150), box(150, 100, 350, 150));
            assertEquals("up at " + far + " px", 0, Kit.nextInDirection(low, above, View.FOCUS_UP));
        }
    }

    @Test
    public void upAndDownStepOneRowInAGrid() {
        // Three rows of five pictures, 200 px apart.
        List<int[]> grid = new ArrayList<>();
        for (int r = 0; r < 3; r++) for (int c = 0; c < 5; c++) grid.add(box(c * 300, r * 200, c * 300 + 280, r * 200 + 180));
        int[] middle = grid.get(7);                         // row 1, column 2
        List<int[]> others = new ArrayList<>(grid);
        others.remove(7);
        assertEquals(grid.indexOf(grid.get(12)), indexIn(grid, others, Kit.nextInDirection(middle, others, View.FOCUS_DOWN)));
        assertEquals(2, indexIn(grid, others, Kit.nextInDirection(middle, others, View.FOCUS_UP)));
        assertEquals(6, indexIn(grid, others, Kit.nextInDirection(middle, others, View.FOCUS_LEFT)));
        assertEquals(8, indexIn(grid, others, Kit.nextInDirection(middle, others, View.FOCUS_RIGHT)));
        // Nothing above the top row.
        List<int[]> rest = new ArrayList<>(grid);
        rest.remove(0);
        assertEquals(-1, Kit.nextInDirection(grid.get(0), rest, View.FOCUS_UP));
    }

    private static int indexIn(List<int[]> grid, List<int[]> others, int i) {
        return i < 0 ? -1 : grid.indexOf(others.get(i));
    }

    @Test
    public void theSameThingIsFoundAgainAfterARedraw() {
        List<String> before = Arrays.asList("w:Search", "t:1", "t:2", "t:3");
        List<String> after = Arrays.asList("w:Search", "w:People", "t:1", "t:2", "t:3");   // a section came in above
        assertEquals(3, Kit.restoreAt(before, 2, "t:2", after));
    }

    @Test
    public void ofTwoWithTheSameWordsTheSameOneCountingFromTheTop() {
        // Two rows each ending in an "All 20" card; the second one is selected, and the page above grows a lot.
        List<String> before = Arrays.asList("t:1", "w:All 20", "t:2", "w:All 20");
        List<String> after = new ArrayList<>();
        for (int i = 0; i < 30; i++) after.add("t:new" + i);
        after.addAll(before);
        assertEquals(33, Kit.restoreAt(before, 3, "w:All 20", after));
        assertEquals(31, Kit.restoreAt(before, 1, "w:All 20", after));
    }

    @Test
    public void aThingThatIsGoneGivesWayToItsNeighbour() {
        // A watched title left the row: the selector goes to the one that took its place, not far away.
        List<String> before = Arrays.asList("w:Search", "t:a", "t:x", "t:b", "t:c");
        List<String> after = Arrays.asList("w:Search", "t:a", "t:b", "t:c");
        assertEquals(2, Kit.restoreAt(before, 2, "t:x", after));
        // A button whose words changed ("Films  10" is now "✓  Films  10"), with the one before it changed too.
        List<String> pills = Arrays.asList("w:✓  All  20", "w:Films  10", "w:Series  10", "t:1");
        List<String> now = Arrays.asList("w:All  20", "w:✓  Films  10", "w:Series  10", "t:1");
        assertEquals(1, Kit.restoreAt(pills, 1, "w:Films  10", now));
    }

    @Test
    public void aPlaceFromAnotherPageIsFoundByKeyThenByIndex() {
        List<String> now = Arrays.asList("w:Search", "i:[0, 5]", "t:1", "i:[0, 9]", "t:2");
        assertEquals(3, Kit.restoreAt(null, 1, "i:[0, 9]", now));
        assertEquals(2, Kit.restoreAt(null, 2, "i:[gone]", now));
        assertEquals(4, Kit.restoreAt(null, 40, null, now));
        assertEquals(-1, Kit.restoreAt(null, -1, null, now));
        assertEquals(-1, Kit.restoreAt(null, 3, "t:1", new ArrayList<String>()));
    }

    /** The background pool runs at most Ui.WORKERS jobs at once; the rest wait their turn and still run. */
    @Test
    public void theBackgroundPoolHasALimit() throws Exception {
        final int jobs = Ui.WORKERS * 3;
        final AtomicInteger running = new AtomicInteger(), most = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(jobs);
        for (int i = 0; i < jobs; i++) {
            Ui.work(() -> {
                int now = running.incrementAndGet();
                most.accumulateAndGet(now, Math::max);
                try {
                    Thread.sleep(40);
                } catch (InterruptedException ignored) {
                }
                running.decrementAndGet();
                done.countDown();
            });
        }
        assertTrue("every job ran", done.await(10, TimeUnit.SECONDS));
        assertTrue("at most " + Ui.WORKERS + " at once, saw " + most.get(), most.get() <= Ui.WORKERS);
        assertTrue("several at once", most.get() > 1);
    }
}
