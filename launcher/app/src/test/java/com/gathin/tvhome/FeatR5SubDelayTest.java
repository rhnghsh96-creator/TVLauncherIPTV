package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FeatR5SubDelayTest {
    @Test
    public void stepsAQuarterSecondEachWay() {
        assertEquals(250, SubDelay.step(0, 1));
        assertEquals(-250, SubDelay.step(0, -1));
        assertEquals(0, SubDelay.step(250, -1));
    }

    @Test
    public void staysWithinTenSeconds() {
        assertEquals(10_000, SubDelay.step(10_000, 1));
        assertEquals(-10_000, SubDelay.step(-10_000, -1));
        int ms = 0;
        for (int i = 0; i < 100; i++) ms = SubDelay.step(ms, 1);
        assertEquals(10_000, ms);
    }

    @Test
    public void laterMeansTheRendererIsBehindThePicture() {
        assertEquals(1_000_000L, SubDelay.shifted(1_000_000L, 0));          // no effect at 0
        assertEquals(500_000L, SubDelay.shifted(1_000_000L, 500));          // later: words for half a second ago
        assertEquals(3_000_000L, SubDelay.shifted(1_000_000L, -2000));      // earlier: words two seconds ahead
    }

    @Test
    public void labelsSayWhichWay() {
        assertEquals("0.0 s", SubDelay.label(0));
        assertEquals("+0.5 s later", SubDelay.label(500));
        assertEquals("+1.25 s later", SubDelay.label(1250));
        assertEquals("\u221210.0 s earlier", SubDelay.label(-10_000));
        assertEquals("\u22120.25 s earlier", SubDelay.label(-250));
    }
}
