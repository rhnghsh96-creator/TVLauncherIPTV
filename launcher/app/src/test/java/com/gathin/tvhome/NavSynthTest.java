package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NavSynthTest {
    @Test
    public void everySoundIsShortQuietAndEndsSilently() {
        assertEquals(8, NavSynth.NAMES.length);
        for (int s = 0; s < NavSynth.NAMES.length; s++) {
            short[] x = NavSynth.samples(s);
            assertTrue(NavSynth.NAMES[s], x.length > 0 && x.length <= NavSynth.RATE / 4);
            int peak = 0;
            for (short v : x) peak = Math.max(peak, Math.abs(v));
            assertTrue(NavSynth.NAMES[s] + " is heard", peak > Short.MAX_VALUE * 0.05);
            assertTrue(NavSynth.NAMES[s] + " stays soft", peak < Short.MAX_VALUE * 0.25);
            assertEquals(NavSynth.NAMES[s] + " ends at silence", 0, x[x.length - 1]);
        }
    }
}
