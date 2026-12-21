package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The log watch's restart wait: longer after each quick exit, short again once it ran a while. */
public class HomeWatchBackoffTest {

    @Test
    public void quickExitsWaitLongerUpToFiveMinutes() {
        long w = HomeWatchService.RESTART_MIN_MS / 2;
        w = HomeWatchService.nextWait(w, 10);
        assertEquals(2000, w);
        w = HomeWatchService.nextWait(w, 10);
        assertEquals(4000, w);
        for (int i = 0; i < 20; i++) w = HomeWatchService.nextWait(w, 10);
        assertEquals(30_000L, w);                    // capped
    }

    @Test
    public void aLongRunStartsOverAtTheShortestWait() {
        assertEquals(2000, HomeWatchService.nextWait(30_000L, 60_000L));
        assertEquals(2000, HomeWatchService.nextWait(30_000L, 3_600_000L));
    }
}
