package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Smoother moving in IPTV: where a glide puts the selected row, the pace of a held key, the pages kept. */
public class FeatR7SmoothTest {

    @Test
    public void aFixedBandPutsEveryRowAtTheSameHeight() {
        // Rows 500 tall, band at 120: going down or up, the row lands with its top at 120.
        assertEquals(500, IptvActivity.shiftInto(620, 1120, 120, 620));
        assertEquals(-500, IptvActivity.shiftInto(-380, 120, 120, 620));
        assertEquals(0, IptvActivity.shiftInto(120, 620, 120, 620));
    }

    @Test
    public void aZoneLeavesWhatIsInsideItAlone() {
        assertEquals(0, IptvActivity.shiftInto(300, 500, 288, 1632));
        assertEquals(120, IptvActivity.shiftInto(1500, 1752, 288, 1632));   // past the right inset: its end at the inset
        assertEquals(-88, IptvActivity.shiftInto(200, 452, 288, 1632));     // before the left inset: its start there
    }

    @Test
    public void somethingLargerThanTheRoomKeepsItsStart() {
        assertEquals(380, IptvActivity.shiftInto(500, 2000, 120, 620));
        assertEquals(-20, IptvActivity.shiftInto(100, 2000, 120, 620));
    }

    @Test
    public void aHeldKeyMovesAtASteadyPace() {
        assertFalse(IptvActivity.repeatDue(1050, 1000, IptvActivity.REPEAT_MS));
        assertTrue(IptvActivity.repeatDue(1110, 1000, IptvActivity.REPEAT_MS));
        // Grids and short-row lists may travel faster while held, pages less fast.
        assertTrue(IptvActivity.REPEAT_LIST_MS < IptvActivity.REPEAT_GRID_MS);
        assertTrue(IptvActivity.REPEAT_GRID_MS < IptvActivity.REPEAT_MS);
        assertTrue(IptvActivity.HELD_MS < IptvActivity.GLIDE_MS);
        assertTrue(IptvActivity.GLIDE_MS >= 200 && IptvActivity.GLIDE_MS <= 250);
    }

    @Test
    public void onlyFarPagesAreForgotten() {
        assertTrue(IptvActivity.keepPage(10, 10));
        assertTrue(IptvActivity.keepPage(7, 10));
        assertTrue(IptvActivity.keepPage(13, 10));
        assertFalse(IptvActivity.keepPage(14, 10));
        assertFalse(IptvActivity.keepPage(0, 10));
    }
}
