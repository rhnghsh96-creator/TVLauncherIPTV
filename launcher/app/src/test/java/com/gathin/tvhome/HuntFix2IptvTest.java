package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Bug hunt 2 (29 Nov), IPTV: the pure logic behind the fixes. */
public class HuntFix2IptvTest {

    private static Xtream.Item show(String name, String year) {
        Xtream.Item x = new Xtream.Item();
        x.kind = Xtream.SERIES;
        x.clean = name;
        x.year = year;
        return x;
    }

    // A provider title with no year must not take the mark of the one same-name show the viewer has marked.
    @Test
    public void ownMarkNeedsTheSameYear() {
        String[] us = {"The Office", "2005", "", "ts1", "US", ""};
        List<String[]> mine = Collections.singletonList(us);
        assertNull(IptvActivity.ownEntry(show("The Office", ""), mine));
        assertNull(IptvActivity.ownEntry(show("The Office", "2001"), mine));
        assertNull(IptvActivity.ownEntry(show("The Office", "2004"), mine));       // a year either side: a guess
        assertSame(us, IptvActivity.ownEntry(show("The Office", "2005"), mine));
    }

    // An entry saved with no year is never matched on the stick either: the catalogue decides.
    @Test
    public void ownMarkWithNoYearSavedIsNotGuessed() {
        String[] blank = {"Dark", "", "", "ts9", "US", ""};
        assertNull(IptvActivity.ownEntry(show("Dark", "2017"), Arrays.<String[]>asList(blank)));
    }

    @Test
    public void ownMarkSurvivesABadYear() {
        String[] odd = {"Dark", "20x7", "", "ts9", "US", ""};
        assertNull(IptvActivity.ownEntry(show("Dark", "2017"), Arrays.<String[]>asList(odd)));
    }

    @Test
    public void peopleAreJoinedAsTheLibraryKeepsThem() {
        assertEquals("", IptvActivity.peopleOf(null));
        Charts.Info i = new Charts.Info();
        assertEquals("", IptvActivity.peopleOf(i));
        i.people.add(new String[]{"Steve Carell", "Actor"});
        i.people.add(new String[]{"Greg Daniels", "Director"});
        assertEquals("Steve Carell|Greg Daniels", IptvActivity.peopleOf(i));
    }

    // The quick menu said "Add to watchlist": a title found already on it is left on.
    @Test
    public void alreadyOnIsNotSwitchedOff() {
        assertTrue(IptvStore.alreadyOn(Library.WATCHLIST | Library.WATCHED, Library.WATCHLIST));
        assertFalse(IptvStore.alreadyOn(Library.WATCHED, Library.LIKED));
        assertFalse(IptvStore.alreadyOn(0, Library.WATCHLIST));
    }
}
