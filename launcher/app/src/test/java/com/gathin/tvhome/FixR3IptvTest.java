package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Review round 3 (29 Nov), IPTV: the pure logic behind the fixes. */
public class FixR3IptvTest {

    private static Xtream.Item show(String name, String year) {
        Xtream.Item x = new Xtream.Item();
        x.kind = Xtream.SERIES;
        x.clean = name;
        x.year = year;
        return x;
    }

    // A wait that ran out of time does not blame a wrong code nobody typed.
    @Test
    public void timeoutIsNotCalledAWrongCode() {
        assertFalse(IptvActivity.gaveUpNotice(true).contains("wrong code"));
        assertTrue(IptvActivity.gaveUpNotice(true).contains("Stopped waiting"));
        assertTrue(IptvActivity.gaveUpNotice(false).contains("wrong code"));
    }

    // A yearless or year-off provider title still words its menu row from the one near entry.
    @Test
    public void nearEntryWordsTheMenu() {
        String[] us = {"The Office", "2005", "", "ts1", "US", ""};
        List<String[]> mine = Collections.singletonList(us);
        assertSame(us, IptvActivity.nearOwnEntry(show("The Office", ""), mine));
        assertSame(us, IptvActivity.nearOwnEntry(show("The Office", "2004"), mine));
        assertNull(IptvActivity.nearOwnEntry(show("The Office", "2001"), mine));      // four years off: another show
        assertNull(IptvActivity.ownEntry(show("The Office", ""), mine));               // never acted on at once
    }

    // Two near entries: a guess, so no wording from either.
    @Test
    public void twoNearEntriesAreNotGuessed() {
        String[] a = {"Dark", "2016", "", "ts1", "US", ""}, b = {"Dark", "2018", "", "ts2", "US", ""};
        assertNull(IptvActivity.nearOwnEntry(show("Dark", "2017"), Arrays.asList(a, b)));
        String[] odd = {"Dark", "20x7", "", "ts9", "US", ""};
        assertNull(IptvActivity.nearOwnEntry(show("Dark", "2017"), Arrays.<String[]>asList(odd)));
    }

    // The catalogue's entry is switched only when it is still as the menu row showed it.
    @Test
    public void quickRowSwitchesOnlyAsOffered() {
        assertTrue(IptvActivity.quickSwitches(true, Library.WATCHLIST, Library.WATCHLIST));    // "Remove", it is on
        assertTrue(IptvActivity.quickSwitches(false, 0, Library.WATCHLIST));                   // "Add", it is off
        assertFalse(IptvActivity.quickSwitches(false, Library.WATCHLIST, Library.WATCHLIST));  // "Add", already on
        assertFalse(IptvActivity.quickSwitches(true, Library.LIKED, Library.WATCHLIST));       // "Remove", already off
    }
}
