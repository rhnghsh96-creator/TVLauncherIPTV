package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** When repeated crashes put Home into safe mode, and when they don't. */
public class SafeModeTest {
    private static final long NOW = 1_800_000_000_000L, MIN = 60_000L;

    @Test
    public void threeCrashesInTenMinutesTripIt() {
        String l = SafeMode.add(SafeMode.add(SafeMode.add("", NOW - 9 * MIN), NOW - 4 * MIN), NOW);
        assertTrue(SafeMode.tripped(l, NOW));
        assertFalse(SafeMode.tripped(SafeMode.add(SafeMode.add("", NOW - 4 * MIN), NOW), NOW));      // two
        assertFalse(SafeMode.tripped(SafeMode.add(SafeMode.add(SafeMode.add("", NOW - 11 * MIN), NOW - 4 * MIN), NOW), NOW));
    }

    @Test
    public void keepsOnlyTheNewestAndIgnoresJunkAndTheFuture() {
        String l = "";
        for (int i = 0; i < 10; i++) l = SafeMode.add(l, NOW + i);
        assertEquals(3, l.split(",").length);
        assertFalse(SafeMode.tripped("x,,y", NOW));
        assertFalse(SafeMode.tripped((NOW + 5 * MIN) + "," + (NOW + 6 * MIN) + "," + NOW, NOW));   // clock set back
    }
}
