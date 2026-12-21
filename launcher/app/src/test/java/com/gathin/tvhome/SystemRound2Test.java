package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Round 2 system fixes that can be checked without a TV. */
public class SystemRound2Test {

    @Test
    public void senderByProcessNameIsExact() {
        assertTrue(ShellMain.isLauncherName("com.gathin.tvhome"));
        assertTrue(ShellMain.isLauncherName("com.gathin.tvhome\0"));
        assertFalse(ShellMain.isLauncherName("com.gathin.tvhome.evil"));
        assertFalse(ShellMain.isLauncherName("com.gathin.tvhomeX\0"));
        assertFalse(ShellMain.isLauncherName("com.gathin.tvhome:remote"));
        assertFalse(ShellMain.isLauncherName(""));
        assertFalse(ShellMain.isLauncherName(null));
    }

    @Test
    public void sleepStillFailsClosed() {
        String line = "I/TvHomeCmd( 1234): sleep-now";
        assertFalse(ShellMain.sleepLine(line, false, -1));       // other processes cannot be seen
        assertFalse(ShellMain.sleepLine(line, true, -1));        // no uid and no readable process name
        assertFalse(ShellMain.sleepLine("I/Other( 1234): sleep-now", true, -1));
        assertFalse(ShellMain.sleepLine("I/TvHomeCmd( x): sleep-now", true, -1));
    }
}
