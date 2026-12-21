package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Checks of the home screen fixes of 28 Nov that are pure logic. `./gradlew testDebugUnitTest` */
public class HomeFixTest {

    @Test
    public void sheetKeepsPlaceOnAShorterList() {
        assertEquals(2, Sheet.keptPlace(2, 5));      // same place
        assertEquals(3, Sheet.keptPlace(4, 4));      // the last one went: the new last one, not the first
        assertEquals(0, Sheet.keptPlace(1, 1));
        assertEquals(-1, Sheet.keptPlace(0, 0));     // nothing left to select
        assertEquals(-1, Sheet.keptPlace(-1, 3));
    }

    @Test
    public void bootOpenOnlyOncePerBootAndNeverOverPlayback() {
        assertTrue(HomeRedirectService.bootOpen(30_000, 12, 11, false));
        assertFalse(HomeRedirectService.bootOpen(60_000, 12, 12, false));    // the process restarted in the same boot
        assertFalse(HomeRedirectService.bootOpen(30_000, 12, 11, true));     // something is playing
        assertFalse(HomeRedirectService.bootOpen(4 * 60_000, 12, 11, false)); // not boot any more
        assertTrue(HomeRedirectService.bootOpen(30_000, -1, -1, false));     // boot count unknown: as before
    }

    @Test
    public void usbDebuggingIsAskedForOncePerStart() {
        LocalAdb.allowOneAsk();
        assertTrue(LocalAdb.takeAsk());
        assertFalse(LocalAdb.takeAsk());          // the next address, command or retry does not ask again
        assertFalse(LocalAdb.takeAsk());
        LocalAdb.allowOneAsk();                   // the service started again
        assertTrue(LocalAdb.takeAsk());
    }

    @Test
    public void homeWatchSeesTheLauncherGoBehind() {
        final int[] calls = {0};
        // In front for three checks, then behind Amazon's home screen.
        assertTrue(HomeWatchService.leftSoon(() -> ++calls[0] < 4, 40, 1));
        assertEquals(4, calls[0]);
        // Stays in front (the Home press did not take it away): nothing to do.
        assertFalse(HomeWatchService.leftSoon(() -> true, 5, 1));
    }
}
