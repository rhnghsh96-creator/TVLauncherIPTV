package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HuntFix3SystemTest {
    private static final String HOME = "I/ActivityManager(  512): START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME]"
            + " flg=0x10200000 cmp=com.amazon.tv.launcher/.ui.HomeActivity_vNext} from uid ";

    @Test
    public void fireOs6HomeLineIsExactlyUid1000() {
        assertTrue(ShellMain.homeLine(HOME + "1000 on display 0", 25));
        assertTrue(ShellMain.homeLine(HOME + "1000", 25));
        assertFalse(ShellMain.homeLine(HOME + "10000", 25));
        assertFalse(ShellMain.homeLine(HOME + "10005 on display 0", 25));
        assertFalse(ShellMain.homeLine(HOME + "100000", 25));
        assertFalse(ShellMain.homeLine(HOME + "0", 25));                        // uid 0 only from SDK 30
        assertFalse(ShellMain.homeLine(HOME.replace("ActivityManager", "ActivityTaskManager") + "1000", 25));
    }

    @Test
    public void fireOs8AcceptsUid0AndTheTaskManagerTag() {
        String atm = HOME.replace("ActivityManager", "ActivityTaskManager");
        assertTrue(ShellMain.homeLine(atm + "0", 30));
        assertTrue(ShellMain.homeLine(atm + "0 on display 0", 30));
        assertTrue(ShellMain.homeLine(HOME + "1000", 30));
        assertFalse(ShellMain.homeLine(atm + "01", 30));
        assertFalse(ShellMain.homeLine(atm + "10000", 30));
        assertFalse(ShellMain.homeLine(atm + "10031", 30));
    }

    @Test
    public void sleepRequestsFailClosedWhenTheSenderCannotBeChecked() {
        String line = "I/TvHomeCmd( 1234): sleep-now";
        assertFalse(ShellMain.sleepLine(line, false, 10042));
        assertFalse(ShellMain.sleepLine(line, true, -1));
        assertFalse(ShellMain.sleepLine("I/Other( 1234): sleep-now", true, 10042));
    }

    @Test
    public void homeWatchLineKeepsItsOwnRules() {
        assertTrue(HomeWatchService.homeLine(HOME + "1000 on display 0", 25));
        assertFalse(HomeWatchService.homeLine((HOME + "1000").replace("act=android.intent.action.MAIN ", ""), 25));
    }

    @Test
    public void tickNeedsAKeyJustBefore() {
        assertTrue(NavSound.recentKey(1000, 1100));
        assertTrue(NavSound.recentKey(1000, 1150));
        assertFalse(NavSound.recentKey(1000, 1300));
        assertFalse(NavSound.recentKey(-1_000_000L, 5));
        assertTrue(NavSound.movesFocus(android.view.KeyEvent.KEYCODE_DPAD_LEFT));
        assertFalse(NavSound.movesFocus(android.view.KeyEvent.KEYCODE_BACK));
    }

    @Test
    public void channelNamesKeepWhatIsPartOfThem() {
        assertEquals("BT Sport 1", HomeChannels.shortName("BT Sport 1"));
        assertEquals("DD News", HomeChannels.shortName("DD News"));
        assertEquals("TV Land", HomeChannels.shortName("TV Land"));
        assertEquals("CNBC", HomeChannels.shortName("CA CNBC"));
        assertEquals("COLORS", HomeChannels.shortName("IN: COLORS (4K)."));
        assertEquals("Channel 4 Film", HomeChannels.compactName("Channel 4 Film"));
        assertEquals("Discovery", HomeChannels.compactName("Discovery Channel"));
        assertEquals("Sky Sports PL", HomeChannels.compactName("Sky Sports Premier League"));
    }

    @Test
    public void ukGoldIsNotGold() {
        assertEquals("uk gold", ChannelLogos.normalise("UK Gold"));
        assertEquals("sky news", ChannelLogos.normalise("UK Sky News"));
        assertEquals("sky sports f1", ChannelLogos.normalise("UK: SKY SPORTS F1"));
    }

    @Test
    public void eventIdIsThePartAfterThePath() {
        assertEquals("401234", Sports.eventNumber("eng.1:401234"));
        assertEquals("401234", Sports.eventNumber("uefa.champions:401234"));
        assertEquals("", Sports.eventNumber(null));
    }

    @Test
    public void pastStartsAreNotPolledForever() {
        long now = 10_000_000_000L;
        assertTrue(Sports.aboutToStart("pre", now + 5 * 60_000L, now));
        assertTrue(Sports.aboutToStart("pre", now - 30 * 60_000L, now));
        assertFalse(Sports.aboutToStart("pre", now - 5 * 3600_000L, now));
    }
}
