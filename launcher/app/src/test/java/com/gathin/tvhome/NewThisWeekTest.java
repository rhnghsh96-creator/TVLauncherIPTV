package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** Which titles Stage's New This Week row shows. */
public class NewThisWeekTest {
    private static final long NOW = 1_800_000_000L, DAY = 86_400L;

    private static Xtream.Item item(String id, String name, int kind, long added) {
        Xtream.Item x = new Xtream.Item();
        x.id = id;
        x.name = name;
        x.clean = name;
        x.kind = kind;
        x.added = added;
        return x;
    }

    private static List<Xtream.Item> four() {
        List<Xtream.Item> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) l.add(item("f" + i, "Film " + (char) ('A' + i), Xtream.MOVIES, NOW - i * DAY));
        return l;
    }

    @Test
    public void lastSevenDaysNewestFirstNoneSeenOneCopyEach() {
        List<Xtream.Item> l = four();
        l.add(item("old", "Old Film", Xtream.MOVIES, NOW - 8 * DAY));
        l.add(item("dup", "Film A", Xtream.MOVIES, NOW - DAY / 2));            // a second copy of Film A
        l.add(item("seen", "Seen Film", Xtream.MOVIES, NOW - 2 * DAY));
        l.add(item("s1", "Film A", Xtream.SERIES, NOW - 5 * DAY / 2));              // a series of the same name is its own title
        List<Xtream.Item> out = NewThisWeek.pick(l, NOW, new HashSet<>(Collections.singletonList(Xtream.MOVIES + ":seen")), NewThisWeek.perDay(l));
        StringBuilder ids = new StringBuilder();
        for (Xtream.Item x : out) ids.append(x.id).append(' ');
        assertEquals("f0 f1 f2 s1 f3 ", ids.toString());
    }

    @Test
    public void aBackCatalogueDayIsNotNewAndFewTitlesShowNoRow() {
        List<Xtream.Item> l = four();
        for (int i = 0; i < 400; i++) l.add(item("d" + i, "Dump " + i, Xtream.MOVIES, NOW - 5 * DAY - 100));
        List<Xtream.Item> out = NewThisWeek.pick(l, NOW, new HashSet<String>(), NewThisWeek.perDay(l));
        assertEquals(4, out.size());
        assertEquals(0, NewThisWeek.pick(four().subList(0, 3), NOW, new HashSet<String>(), NewThisWeek.perDay(four())).size());
    }
}
