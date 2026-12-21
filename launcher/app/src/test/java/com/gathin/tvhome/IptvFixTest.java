package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Checks of the IPTV fixes of 28 Nov that are pure logic. `./gradlew testDebugUnitTest` */
public class IptvFixTest {

    // Bug 34: the next episode is marked "Up next" again while the finished one is saved during the credits.
    @Test
    public void upNextIsMarkedAgainButNeverOverProgress() {
        assertTrue(IptvStore.upNextDue(null));                       // nothing known of it yet
        IptvStore.Seen upNext = new IptvStore.Seen();
        upNext.pos = IptvStore.UP_NEXT;
        upNext.dur = 1;
        assertTrue(IptvStore.upNextDue(upNext));                     // still "Up next": put in front again
        IptvStore.Seen begun = new IptvStore.Seen();
        begun.pos = 600_000;
        begun.dur = 2_400_000;
        assertFalse(IptvStore.upNextDue(begun));                     // a rewatch never wipes its progress
        IptvStore.Seen watched = new IptvStore.Seen();
        watched.pos = 2_400_000;
        watched.dur = 2_400_000;
        assertFalse(IptvStore.upNextDue(watched));                   // nor its Watched mark
    }

    // Bug 35: the TV may sleep on a paused or failed picture, not during a moment's buffering.
    @Test
    public void screenStaysOnOnlyWhilePlaying() {
        assertTrue(IptvStore.keepAwake(true, 0));
        assertTrue(IptvStore.keepAwake(true, 10 * 60_000L));
        assertTrue(IptvStore.keepAwake(false, 0));                   // just stopped: loading or buffering
        assertTrue(IptvStore.keepAwake(false, IptvStore.AWAKE_GRACE_MS - 1));
        assertFalse(IptvStore.keepAwake(false, IptvStore.AWAKE_GRACE_MS));
        assertFalse(IptvStore.keepAwake(false, 60 * 60_000L));       // paused for an hour
    }

    // Bug 15: the channel pressed is found in the list as it is now, not by the row's stale place.
    @Test
    public void channelPlaceIsLookedUpInTheCurrentList() {
        long[] ids = {11, 12, 13, 14};
        assertEquals(2, IptvStore.placeOf(ids, 13, 2));             // its place still holds it
        assertEquals(2, IptvStore.placeOf(ids, 13, -1));            // place unknown while the list reloads
        assertEquals(2, IptvStore.placeOf(ids, 13, 0));             // the place now holds another channel
        assertEquals(2, IptvStore.placeOf(ids, 13, 99));
        assertEquals(-1, IptvStore.placeOf(ids, 99, 0));            // gone from the list: plays alone
        assertEquals(-1, IptvStore.placeOf(new long[0], 13, 0));
    }
}
