package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Checks of the fixes from the review of the merged fixes (28 Nov, late) that are pure logic. */
public class ReviewFixTest {

    // Bug 47: a stream meant to play stays awake through freeze detection and reconnects, not forever.
    @Test
    public void stalledStreamKeepsTheScreenOnWhileItReconnects() {
        assertTrue(IptvStore.keepAwake(false, true, 60_000));                       // past the 30 s grace, still reconnecting
        assertTrue(IptvStore.keepAwake(false, true, IptvStore.STALL_AWAKE_MS - 1));
        assertFalse(IptvStore.keepAwake(false, true, IptvStore.STALL_AWAKE_MS));    // given up: "OK: try again"
        assertFalse(IptvStore.keepAwake(false, false, 60_000));                     // paused, ended or failed
        assertTrue(IptvStore.keepAwake(false, false, 1_000));                       // the old grace still holds
        assertTrue(IptvStore.keepAwake(true, false, 60 * 60_000L));
    }

    // Bug 48: a zone name is kept only when the stick's rules for it give the forecast's offset now.
    @Test
    public void staleZoneRulesFallBackToTheForecastOffset() {
        long jan = 1768478400000L;                                                  // 15 Jan 2026 12:00 UTC
        assertEquals("America/New_York", Weather.trustedZone("America/New_York", -5 * 3600_000L, jan));
        assertEquals("", Weather.trustedZone("America/New_York", -4 * 3600_000L, jan));
        assertEquals("", Weather.trustedZone("America/Sao_Paulo", -2 * 3600_000L, jan)); // old Brazil summer time
        assertEquals("", Weather.trustedZone("Not/AZone", 0, jan));
        assertEquals("", Weather.trustedZone("", 0, jan));
    }

    // Bug 49: a channel that names a team only by city or nickname must be dated close to the game.
    @Test
    public void looseGameChannelOnlyNearTheStart() {
        long h = 3600_000L;
        assertTrue(Sports.eventNear(2, 30 * h));
        assertFalse(Sports.eventNear(2, 36 * h));
        assertTrue(Sports.eventNear(1, 2 * h));
        assertTrue(Sports.eventNear(1, -2 * h));
        assertFalse(Sports.eventNear(1, 3 * h));                                   // another New York game that week
        assertFalse(Sports.eventNear(1, -24 * h));
    }

    // Bug 51: one empty answer does not wipe a library; an empty one is trusted for twelve hours only.
    @Test
    public void emptyLibraryAnswersNeedToAgree() {
        assertTrue(Xtream.trustEmpty(0, 0));                                        // had nothing: nothing lost
        assertFalse(Xtream.trustEmpty(4000, 0));                                    // had films: once is not enough
        assertTrue(Xtream.trustEmpty(4000, 1));                                     // the refresh before agreed
        long now = 1_800_000_000_000L;
        assertTrue(Xtream.emptyStillTrusted(0, now - 3600_000L, now));
        assertFalse(Xtream.emptyStillTrusted(0, now - Xtream.EMPTY_TRUST_MS, now));
        assertFalse(Xtream.emptyStillTrusted(5, now, now));
        assertFalse(Xtream.emptyStillTrusted(-1, now, now));
    }

    // Bug 55: only the system's plain Home start of Amazon's home screen counts as a Home press.
    @Test
    public void onlyTheHomeKeyLineCounts() {
        String home = "I/ActivityManager(  512): START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME]"
                + " flg=0x10200000 cmp=com.amazon.tv.launcher/.ui.HomeActivity_vNext} from uid 1000 on display 0";
        assertTrue(HomeWatchService.homeLine(home));
        assertFalse(HomeWatchService.homeLine(home.replace("from uid 1000", "from uid 10031")));   // the launcher itself
        assertFalse(HomeWatchService.homeLine(home.replace("act=android.intent.action.MAIN ", "")));
        assertFalse(HomeWatchService.homeLine(home.replace("category.HOME]", "category.HOME, android.intent.category.LAUNCHER]")));
        assertFalse(HomeWatchService.homeLine(home.replace("com.amazon.tv.launcher/", "com.amazon.tv.settings/")));
    }
}
