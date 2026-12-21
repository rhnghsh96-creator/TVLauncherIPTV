package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Checks of the player fixes from the 28 Nov night hunt that are pure logic. `./gradlew testDebugUnitTest` */
public class HuntPlayerTest {

    // Bug 57: Up and Down in the channel list move exactly one row, whatever the list's length, and stop at the ends.
    @Test
    public void channelListStepsOneRowAndStopsAtTheEnds() {
        assertEquals(1, IptvStore.stepRow(0, 1, 200));
        assertEquals(29, IptvStore.stepRow(28, 1, 200));           // the case that used to slide the list away
        assertEquals(0, IptvStore.stepRow(0, -1, 200));            // first row: stays
        assertEquals(199, IptvStore.stepRow(199, 1, 200));         // last row: stays
        assertEquals(170, IptvStore.stepRow(171, -1, 200));
        assertEquals(0, IptvStore.stepRow(0, 1, 1));               // a one-channel list
        assertEquals(-1, IptvStore.stepRow(0, 1, 0));
    }

    // Bug 59: the buffer fits the stick's heap, and scrub previews are not read for pictures above 1080p.
    @Test
    public void bufferAndPreviewsFitTheStick() {
        assertEquals(40 * 1024 * 1024, IptvStore.BUFFER_BYTES);
        assertTrue(IptvStore.previewFits(1920, 1080));
        assertTrue(IptvStore.previewFits(1280, 720));
        assertTrue(IptvStore.previewFits(0, 0));                   // size not known yet
        assertFalse(IptvStore.previewFits(3840, 2160));
        assertFalse(IptvStore.previewFits(2560, 1440));
    }

    // Bug 70: where a title is left is saved every 30 seconds of half-second ticks, not every 5.
    @Test
    public void placeIsSavedEveryThirtySeconds() {
        assertEquals(30_000, IptvStore.REMEMBER_TICKS * 500);
    }
}
