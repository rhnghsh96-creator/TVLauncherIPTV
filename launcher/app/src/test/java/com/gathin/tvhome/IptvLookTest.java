package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** IPTV's look (1 Dec): sharper pictures, and the selected poster's light. Pure logic only. */
public class IptvLookTest {

    @Test
    public void tmdbSizeIsNeverSmallerThanWanted() {
        assertEquals("w185", IptvStore.tmdbSize(120));
        assertEquals("w342", IptvStore.tmdbSize(236));      // a 118 dp poster at xhdpi: was w185, stretched
        assertEquals("w500", IptvStore.tmdbSize(400));
        assertEquals("w780", IptvStore.tmdbSize(780));
        assertEquals("w1280", IptvStore.tmdbSize(1920));     // a backdrop across the screen: was w780
    }

    @Test
    public void decodeWidthFollowsTheViewItIsFor() {
        // Never under what was asked for.
        assertTrue(IptvStore.decodeWidth(300, 0, 0, true) >= 300);
        // A view wider than asked for gets its own width (with room for growing when selected).
        assertTrue(IptvStore.decodeWidth(168, 236, 0, true) >= 236 * 1.08f);
        assertTrue(IptvStore.decodeWidth(168, 0, 236, true) >= 236 * 1.08f);
        // Steps of 32 px, so near widths share one picture in memory.
        assertEquals(0, IptvStore.decodeWidth(301, 0, 0, true) % 32);
        // Full width with memory to spare; held to 1280 px without.
        assertTrue(IptvStore.decodeWidth(1920, 0, 0, true) >= 1920);
        assertEquals(1280, IptvStore.decodeWidth(1920, 0, 0, false));
    }

    @Test
    public void haloLightIsWashedTowardWhite() {
        int dark = 0xFF102030;
        int lit = IptvActivity.towardWhite(dark, 0.55f);
        assertEquals(0xFF, lit >>> 24);
        assertTrue(((lit >> 16) & 0xFF) > 0x80 && ((lit >> 8) & 0xFF) > 0x80 && (lit & 0xFF) > 0x80);
        assertEquals(0xFFFFFFFF, IptvActivity.towardWhite(dark, 1f));
        assertEquals(dark, IptvActivity.towardWhite(dark, 0f));
    }

    @Test
    public void selectedPosterGrowsALittle() {
        assertTrue(IptvActivity.FOCUS_SCALE >= 1.06f && IptvActivity.FOCUS_SCALE <= 1.1f);
    }
}
