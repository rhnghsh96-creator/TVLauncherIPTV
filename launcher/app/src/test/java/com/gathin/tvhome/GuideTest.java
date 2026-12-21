package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** The Live TV Guide: its time slots, cells and scrolling, reminders, the ON TV search, and catch-up addresses. */
public class GuideTest {

    private static final long M = GuideMath.MINUTE;
    /** 2026-11-28 12:00 UTC, a Saturday. */
    private static final long NOON = 1795867200000L;

    private static IptvDb.Show show(long start, long stop, String title) {
        IptvDb.Show s = new IptvDb.Show();
        s.start = start;
        s.stop = stop;
        s.title = title;
        return s;
    }

    // ---- time slots -----------------------------------------------------------------------------------------

    @Test
    public void axisStartsOnTheHalfHourOfTheTvClock() {
        assertEquals(NOON, GuideMath.origin(NOON + 17 * M, 0));
        assertEquals(NOON + 30 * M, GuideMath.origin(NOON + 30 * M, 0));
        assertEquals(NOON + 30 * M, GuideMath.origin(NOON + 59 * M, 0));
        // India is UTC+5:30: its half hours fall on UTC's too; Nepal (+5:45) does not.
        assertEquals(NOON, GuideMath.origin(NOON + 10 * M, 330 * M));
        assertEquals(NOON - 15 * M, GuideMath.origin(NOON + 10 * M, 345 * M));
    }

    @Test
    public void programmesBecomeCellsAndGapsBecomeHalfHourPlaceholders() {
        long from = NOON, to = NOON + GuideMath.SPAN;
        List<IptvDb.Show> s = Arrays.asList(
                show(NOON - 40 * M, NOON + 20 * M, "Before"),            // started before the axis: clipped to it
                show(NOON + 20 * M, NOON + 90 * M, "Film"),
                show(NOON + 150 * M, NOON + 160 * M, "Short"));
        List<GuideMath.Cell> c = GuideMath.cells(s, from, to);
        assertEquals("Before", c.get(0).title);
        assertEquals(NOON, c.get(0).start);
        assertEquals(NOON - 40 * M, c.get(0).showStart);
        assertEquals("Film", c.get(1).title);
        // 13:30 to 14:30 is empty: one placeholder to 14:00, one to 14:30.
        assertTrue(c.get(2).empty);
        assertEquals(NOON + 90 * M, c.get(2).start);
        assertEquals(NOON + 120 * M, c.get(2).stop);
        assertTrue(c.get(3).empty);
        assertEquals(NOON + 150 * M, c.get(3).stop);
        assertEquals("Short", c.get(4).title);
        // The rest is placeholders, ending on slot boundaries, to the end of the axis.
        GuideMath.Cell last = c.get(c.size() - 1);
        assertTrue(last.empty);
        assertEquals(to, last.stop);
        for (int i = 1; i < c.size(); i++) assertEquals(c.get(i - 1).stop, c.get(i).start);
    }

    @Test
    public void crumbsAndOverlapsDoNotMakeCellsOfTheirOwn() {
        List<IptvDb.Show> s = Arrays.asList(
                show(NOON, NOON + 59 * M + 30_000L, "A"),
                show(NOON + 60 * M, NOON + 120 * M, "B"),
                show(NOON + 110 * M, NOON + 180 * M, "C"));           // overlaps B: starts where B ends
        List<GuideMath.Cell> c = GuideMath.cells(s, NOON, NOON + 180 * M);
        assertEquals(3, c.size());
        assertEquals(c.get(0).stop, c.get(1).start);
        assertEquals("C", c.get(2).title);
        assertEquals(NOON + 120 * M, c.get(2).start);
    }

    @Test
    public void noGuideIsTwelveHalfHours() {
        List<GuideMath.Cell> c = GuideMath.cells(null, NOON, NOON + GuideMath.SPAN);
        assertEquals(12, c.size());
        assertTrue(c.get(0).empty);
    }

    @Test
    public void theCellAtAMoment() {
        List<GuideMath.Cell> c = GuideMath.cells(Arrays.asList(show(NOON, NOON + 60 * M, "A"), show(NOON + 60 * M, NOON + 90 * M, "B")),
                NOON, NOON + 120 * M);
        assertEquals(0, GuideMath.at(c, NOON - 5 * M));
        assertEquals(0, GuideMath.at(c, NOON + 59 * M));
        assertEquals(1, GuideMath.at(c, NOON + 60 * M));
        assertEquals(c.size() - 1, GuideMath.at(c, NOON + 500 * M));
        assertEquals(-1, GuideMath.at(new ArrayList<>(), NOON));
    }

    @Test
    public void theWindowMovesOnlyToShowACell() {
        long span = 2 * 3600_000L, min = NOON, max = NOON + 4 * 3600_000L;
        // Whole in view: stays.
        assertEquals(NOON, GuideMath.scrollFor(NOON + 30 * M, NOON + 90 * M, NOON, span, min, max));
        // Past the right edge: its start comes in on a slot, as little as needed.
        assertEquals(NOON + 30 * M, GuideMath.scrollFor(NOON + 100 * M, NOON + 140 * M, NOON, span, min, max));
        // Longer than the window: its start shows.
        assertEquals(NOON + 60 * M, GuideMath.scrollFor(NOON + 70 * M, NOON + 300 * M, NOON, span, min, max));
        // Left of the window: back to its slot; never before the axis or past its end.
        assertEquals(NOON + 30 * M, GuideMath.scrollFor(NOON + 45 * M, NOON + 60 * M, NOON + 90 * M, span, min, max));
        assertEquals(min, GuideMath.scrollFor(NOON - 40 * M, NOON + 20 * M, NOON + 60 * M, span, min, max));
        assertEquals(max, GuideMath.scrollFor(NOON + 350 * M, NOON + 420 * M, NOON, span, min, max));
    }

    @Test
    public void progressAndWords() {
        assertEquals(0.5f, GuideMath.progress(NOON, NOON + 60 * M, NOON + 30 * M), 0.001f);
        assertEquals(1f, GuideMath.progress(NOON, NOON + 60 * M, NOON + 90 * M), 0.001f);
        assertEquals(0f, GuideMath.progress(NOON, NOON, NOON), 0.001f);
        TimeZone utc = TimeZone.getTimeZone("UTC");
        assertEquals("12:30", GuideMath.clock(NOON + 30 * M, utc, true));
        assertEquals("12:00 – 13:30", GuideMath.span(NOON, NOON + 90 * M, utc, true));
        assertEquals("Sat 12:30", GuideMath.when(NOON + 30 * M, NOON + 60 * M, NOON, utc, true));
        assertEquals("Now", GuideMath.when(NOON, NOON + 60 * M, NOON + M, utc, true));
        assertEquals("Starts in 40 min", GuideMath.startsIn(NOON + 40 * M, NOON));
        assertEquals("Starts in 2 h 5 min", GuideMath.startsIn(NOON + 125 * M, NOON));
        assertEquals("Starts in 1 h", GuideMath.startsIn(NOON + 60 * M, NOON));
        assertEquals("", GuideMath.startsIn(NOON, NOON));
    }

    // ---- reminders ------------------------------------------------------------------------------------------

    private static Reminders.Reminder rem(String key, long start, String title) {
        Reminders.Reminder r = new Reminders.Reminder();
        r.key = key;
        r.channel = "Sky Sports Premier League HD";
        r.title = title;
        r.start = start;
        r.stop = start + 120 * M;
        return r;
    }

    @Test
    public void remindersToggleAndKeepTheSoonestFirst() {
        List<Reminders.Reminder> all = new ArrayList<>();
        assertTrue(Reminders.toggle(all, rem("0:2", NOON + 90 * M, "Later")));
        assertTrue(Reminders.toggle(all, rem("0:1", NOON + 30 * M, "Sooner")));
        assertEquals("Sooner", all.get(0).title);
        assertTrue(Reminders.has(all, "0:2", NOON + 90 * M));
        assertFalse(Reminders.toggle(all, rem("0:2", NOON + 90 * M, "Later")));
        assertEquals(1, all.size());
    }

    @Test
    public void theAlarmComesAMinuteBeforeAndNeverInThePast() {
        List<Reminders.Reminder> all = new ArrayList<>(Arrays.asList(rem("0:1", NOON + 30 * M, "A"), rem("0:2", NOON + 10 * M, "B")));
        assertEquals(NOON + 9 * M, Reminders.nextAlarm(all, NOON));
        // Already inside its minute: at once.
        assertEquals(NOON + 9 * M + 30_000L, Reminders.nextAlarm(all, NOON + 9 * M + 30_000L));
        // Long begun: no alarm for it; the other one is next.
        assertEquals(NOON + 29 * M, Reminders.nextAlarm(all, NOON + 20 * M));
        assertEquals(-1, Reminders.nextAlarm(all, NOON + 60 * M));
        assertEquals(-1, Reminders.nextAlarm(new ArrayList<>(), NOON));
    }

    @Test
    public void dueRemindersAndPruning() {
        List<Reminders.Reminder> all = new ArrayList<>(Arrays.asList(rem("0:1", NOON + 30 * M, "A"), rem("0:2", NOON + 10 * M, "B")));
        assertEquals(0, Reminders.due(all, NOON).size());
        List<Reminders.Reminder> d = Reminders.due(all, NOON + 9 * M);
        assertEquals(1, d.size());
        assertEquals("B", d.get(0).title);
        // An alarm a few seconds early still counts.
        assertEquals(1, Reminders.due(all, NOON + 9 * M - 10_000L).size());
        assertEquals(0, Reminders.due(all, NOON + 16 * M).size());
        assertEquals(1, Reminders.prune(all, NOON + 20 * M).size());
        assertEquals(0, Reminders.prune(all, NOON + 40 * M).size());
    }

    @Test
    public void remindersAreKeptAsLinesAndReadBack() {
        Reminders.Reminder r = rem("0:12", NOON, "Arsenal\tv\nChelsea");
        List<Reminders.Reminder> back = Reminders.parse(Reminders.write(Arrays.asList(r, rem("0:13", NOON + M, "B"))));
        assertEquals(2, back.size());
        assertEquals("Arsenal v Chelsea", back.get(0).title);
        assertEquals(NOON, back.get(0).start);
        assertEquals(NOON + 120 * M, back.get(0).stop);
        assertEquals("0:12@" + NOON, back.get(0).id());
        assertEquals(0, Reminders.parse("rubbish\nmore\tbad\tline\tx\ty").size());
        assertEquals(0, Reminders.parse(null).size());
    }

    @Test
    public void theNoticeWords() {
        Reminders.Reminder r = rem("0:1", NOON + M, "Arsenal v Chelsea");
        assertEquals("Arsenal v Chelsea starts on Sky Sports PL", Reminders.words(r, "Sky Sports PL", NOON));
        assertEquals("Arsenal v Chelsea is on Sky Sports PL", Reminders.words(r, "Sky Sports PL", NOON + 2 * M));
    }

    // ---- what a programme is, and the ON TV row ---------------------------------------------------------------

    @Test
    public void guideTitlesLoseTheirMarks() {
        assertArrayEquals(new String[]{"The Dark Knight", "2008"}, GuideMatch.clean("LIVE: The Dark Knight (2008)"));
        assertArrayEquals(new String[]{"Friends", ""}, GuideMatch.clean("New: Friends S03E04"));
        assertArrayEquals(new String[]{"Doctor Who", ""}, GuideMatch.clean("Doctor Who (HD) - Episode 4"));
        assertTrue(GuideMatch.isGame("Arsenal v Chelsea"));
        assertTrue(GuideMatch.isGame("Lakers vs. Celtics"));
        assertFalse(GuideMatch.isGame("Kramer vs Kramer".replace("vs", "and")));
        assertFalse(GuideMatch.lookable("News"));
        assertFalse(GuideMatch.lookable("Arsenal v Chelsea"));
        assertTrue(GuideMatch.lookable("The Dark Knight"));
    }

    private static void assertArrayEquals(String[] want, String[] got) {
        assertEquals(Arrays.asList(want), Arrays.asList(got));
    }

    @Test
    public void theCatalogueAnswerIsTheSameNameAndYear() {
        List<String[]> hits = Arrays.asList(new String[]{"The Office", "2005", "", "ts1"}, new String[]{"The Office", "2001", "", "ts2"},
                new String[]{"The Office Christmas", "2003", "", "tm3"});
        assertEquals(0, GuideMatch.pick("The Office", "", hits));           // no year: the most popular
        assertEquals(1, GuideMatch.pick("The Office", "2001", hits));
        assertEquals(1, GuideMatch.pick("The Office", "2002", hits));          // a year off, and the only one that close
        assertEquals(-1, GuideMatch.pick("The Office", "1990", hits));
        assertEquals(-1, GuideMatch.pick("Office Space", "", hits));
    }

    @Test
    public void onTvFindsProgrammesByTitleOnceAndSoonestFirst() {
        List<GuideMatch.OnAir> all = Arrays.asList(
                new GuideMatch.OnAir("Arsenal v Chelsea", "Sky Sports PL", "0:1", NOON + 30 * M, NOON + 150 * M),
                new GuideMatch.OnAir("Arsenal v Chelsea", "Sky Sports PL FHD", "0:2", NOON + 30 * M, NOON + 150 * M),  // a copy
                new GuideMatch.OnAir("Arsenal Fan TV", "Sky Sports News", "0:3", NOON - 10 * M, NOON + 20 * M),
                new GuideMatch.OnAir("Arsenal Legends", "Sky Sports PL", "0:1", NOON - 120 * M, NOON - 60 * M),          // over
                new GuideMatch.OnAir("Arsenal v Chelsea", "Sky Sports PL", "0:1", NOON - 30 * M, NOON + 10 * M),         // earlier showing
                new GuideMatch.OnAir("Chelsea Fans", "Sky Sports PL", "0:1", NOON, NOON + 60 * M));
        List<GuideMatch.OnAir> got = GuideMatch.search(all, "arsenal", NOON, 8);
        assertEquals(3, got.size());
        assertEquals(NOON - 30 * M, got.get(0).start);               // same score: soonest first
        assertEquals("Arsenal Fan TV", got.get(1).title);
        assertEquals(NOON + 30 * M, got.get(2).start);
        assertEquals(2, GuideMatch.search(all, "arsenal", NOON, 2).size());
        assertEquals("Chelsea Fans", GuideMatch.search(all, "chelsea", NOON, 8).get(0).title);   // starts with the words: first
        assertEquals(0, GuideMatch.search(all, "dune", NOON, 8).size());
    }

    @Test
    public void searchRowsKeepTheirOrderWithOnTv() {
        assertEquals("ON TV", SearchGroups.HEADINGS[SearchGroups.ON_TV]);
        assertTrue(SearchGroups.CHANNELS < SearchGroups.ON_TV && SearchGroups.ON_TV < SearchGroups.PEOPLE);
        assertEquals(SearchGroups.COUNT, SearchGroups.HEADINGS.length);
    }

    // ---- catch-up ---------------------------------------------------------------------------------------------

    @Test
    public void catchUpAddressesUseTheProvidersClock() {
        // The provider writes 13:30 for a start at 12:30 UTC: its clock is an hour ahead.
        long off = Xtream.offsetFrom("2026-11-28 13:30:00", (NOON + 30 * M) / 1000);
        assertEquals(60 * M, off);
        assertEquals("91/2026-11-28:13-30/555.ts", Xtream.timeshiftPath("555", NOON + 30 * M, 91, off));
        assertEquals("1/2026-11-28:12-00/7.ts", Xtream.timeshiftPath("7", NOON, 0, 0));
        assertEquals(Long.MIN_VALUE, Xtream.offsetFrom("", 1));
        assertEquals(Long.MIN_VALUE, Xtream.offsetFrom("2026-11-28 13:30:00", 0));
    }
}
