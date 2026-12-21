package com.gathin.tvhome;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** The YOURS pages' numbers (YoursData): worked out from marks and IPTV plays, with no Android. */
public class YoursTest {

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final int W = Library.WATCHED, L = Library.LIKED, D = Library.DISLIKED, S = Library.WATCHLIST;

    private static long at(int year, int month, int day, int hour) {
        Calendar c = Calendar.getInstance(UTC);
        c.clear();
        c.set(year, month - 1, day, hour, 0);
        return c.getTimeInMillis();
    }

    private static int n;

    private static YoursData.Entry e(String title, int year, int rt, int flags, String genres, long when) {
        YoursData.Entry x = new YoursData.Entry();
        x.title = title;
        x.id = "tm" + (++n);
        x.year = year;
        x.rt = rt;
        x.flags = flags;
        x.genres = genres.split(",");
        x.watchedAt = (flags & W) != 0 ? when : 0;
        x.addedAt = when;
        return x;
    }

    private static YoursData.Play play(String key, String item, String name, long pos, long dur, long at) {
        YoursData.Play p = new YoursData.Play();
        p.key = key;
        p.itemKey = item;
        p.name = name;
        p.pos = pos;
        p.dur = dur;
        p.at = at;
        return p;
    }

    private static YoursData.Input input() {
        YoursData.Input in = new YoursData.Input();
        in.zone = UTC;
        in.now = at(2026, 11, 29, 12);
        return in;
    }

    @Test
    public void emptyMarksSayHowToStart() {
        YoursData.Data d = YoursData.compute(input());
        assertEquals(0, d.marked);
        assertTrue(d.sentence.startsWith("Mark a few titles"));
        assertEquals("", d.basis);
        assertTrue(d.picks.isEmpty());
        assertEquals(Arrays.asList(2026), d.years);
        List<YoursData.Card> story = YoursData.story(d, 2026);
        assertEquals(1, story.size());
        assertEquals("Nothing yet", story.get(0).big);
    }

    @Test
    public void countsListsAndGenreShares() {
        YoursData.Input in = input();
        long t = at(2026, 3, 1, 20);
        in.entries.add(e("A", 2010, 90, W | L, "crm,drm", t));
        in.entries.add(e("B", 2012, 80, W | L, "crm", t));
        in.entries.add(e("C", 2015, -1, S, "trl", t));
        in.entries.add(e("D", 2001, 20, W | D, "hrr", t));
        YoursData.Data d = YoursData.compute(in);
        assertEquals(4, d.marked);
        assertEquals(3, d.watched);
        assertEquals(2, d.liked);
        assertEquals(1, d.disliked);
        assertEquals(1, d.watchlist);
        // Crime 6, Drama 3, Thriller 2; Horror is disliked (-3) and left out.
        assertEquals("Crime", d.genres.get(0).name);
        assertEquals(6 / 11f, d.genres.get(0).share, 0.001);
        assertEquals(3, d.genres.size());
        for (YoursData.Slice s : d.genres) assertNotEquals("Horror", s.name);
        assertEquals(Arrays.asList("Crime", "Drama", "Thriller"), d.usual);
    }

    @Test
    public void sentenceSaysOnlyWhatIsClear() {
        YoursData.Input in = input();
        // Five liked crime/drama films from the 2010s, critics around 90%, played late at night.
        for (int i = 0; i < 5; i++) in.entries.add(e("F" + i, 2011 + i, 90, W | L, "crm,drm", at(2026, 2, 1 + i, 23)));
        for (int i = 0; i < 9; i++) in.plays.add(play("1:" + i, "1:" + i, "F" + i, 1000, 5000, at(2026, 2, 1 + i, 23)));
        YoursData.Data d = YoursData.compute(in);
        assertEquals("Acclaimed crime and drama films, mostly from the 2010s, usually late at night.", d.sentence);
        assertEquals("From 5 titles you marked and your last 9 plays in Stage", d.basis);
    }

    @Test
    public void sentenceWithoutClearDecadeOrTime() {
        YoursData.Input in = input();
        in.entries.add(e("A", 1970, -1, W | L, "cmy", at(2026, 1, 1, 10)));
        in.entries.add(e("B", 1990, -1, W, "cmy,rma", at(2026, 1, 1, 10)));
        YoursData.Data d = YoursData.compute(in);
        assertEquals("Comedy and romance films and series.", d.sentence);
    }

    @Test
    public void kidSentenceIsCheerful() {
        YoursData.Input in = input();
        in.kid = true;
        in.entries.add(e("Bluey", 2018, -1, W | L, "ani,fml", at(2026, 1, 1, 10)));
        assertEquals("You love Animation and Family!", YoursData.compute(in).sentence);
    }

    @Test
    public void whenNeedsEightPlaysAndAClearMajority() {
        int[] h = new int[24];
        h[23] = 7;
        assertEquals("", YoursData.whenWords(h, 7));
        h[23] = 5;
        h[19] = 3;
        assertEquals("late at night", YoursData.whenWords(h, 8));
        h = new int[24];
        h[9] = 3;
        h[14] = 3;
        h[19] = 3;
        assertEquals("", YoursData.whenWords(h, 9));
        h[19] = 6;
        assertEquals("in the evening", YoursData.whenWords(h, 12));
    }

    @Test
    public void criticsAgreementAndBiggestDisagreements() {
        YoursData.Input in = input();
        long t = at(2026, 5, 1, 20);
        in.entries.add(e("Good", 2000, 95, W | L, "drm", t));
        in.entries.add(e("Guilty", 2000, 25, W | L, "act", t));
        in.entries.add(e("Meh", 2000, 40, W | L, "act", t));
        in.entries.add(e("Overrated", 2000, 97, W | D, "drm", t));
        in.entries.add(e("Bad", 2000, 10, W | D, "drm", t));
        in.entries.add(e("Unscored", 2000, -1, W | L, "drm", t));
        YoursData.Data d = YoursData.compute(in);
        assertEquals(5, d.rated);
        assertEquals(2, d.agree);
        assertEquals("Guilty", d.lovedPanned.title);
        assertEquals("Overrated", d.pannedLoved.title);
    }

    @Test
    public void blindSpotsSkipWatchedAndDisliked() {
        Map<String, Integer> tastes = new HashMap<>(), watched = new HashMap<>();
        watched.put("wsn", 1);
        tastes.put("war", -3);
        List<String> b = YoursData.blindSpots(tastes, watched, false);
        assertFalse(b.contains("Western"));
        assertFalse(b.contains("War"));
        assertEquals(4, b.size());
        assertEquals("Music", b.get(0));
        for (String g : YoursData.blindSpots(new HashMap<>(), new HashMap<>(), true)) assertNotEquals("Horror", g);
    }

    @Test
    public void peopleSeenTwiceComeBeforeFollowedAndOnce() {
        YoursData.Input in = input();
        long t = at(2026, 5, 1, 20);
        YoursData.Entry a = e("A", 2000, -1, W, "drm", t), b = e("B", 2000, -1, W, "drm", t), c = e("C", 2000, -1, S, "drm", t);
        a.people = new String[]{"Tom Hanks", "Meg Ryan"};
        b.people = new String[]{"Tom Hanks"};
        c.people = new String[]{"Nobody Counted"};
        in.entries.addAll(Arrays.asList(a, b, c));
        in.followed.add(new String[]{"Greta Gerwig", "tp1"});
        List<YoursData.Person> p = YoursData.people(in);
        assertEquals("Tom Hanks", p.get(0).name);
        assertEquals(2, p.get(0).count);
        assertEquals(Arrays.asList("A", "B"), p.get(0).titles);
        assertEquals("Greta Gerwig", p.get(1).name);
        assertEquals("tp1", p.get(1).id);
        assertEquals("Meg Ryan", p.get(2).name);
        assertEquals(3, p.size());                            // a watchlisted title's people do not count
    }

    @Test
    public void hoursCountAFilmOnceAndLeaveLiveTvOut() {
        YoursData.Entry film = e("Dune: Part Two", 2024, 92, W, "scf", at(2026, 3, 1, 20));
        film.minutes = 166;
        List<YoursData.Play> plays = new ArrayList<>();
        plays.add(play("1:5", "1:5", "Dune Part Two", 9_000_000, 9_960_000, at(2026, 3, 1, 20)));   // the same film
        plays.add(play("e:1", "2:7", "Severance", 3_000_000, 3_000_000, at(2026, 3, 2, 20)));       // 50 minutes
        plays.add(play("e:2", "2:7", "Severance", 9_999_999, 3_000_000, at(2026, 3, 2, 21)));       // capped at its length
        plays.add(play("0:44", "0:44", "BBC One", 0, 0, at(2026, 3, 3, 20)));
        long[] m = YoursData.hoursOf(Arrays.asList(film), plays);
        assertEquals(166, m[0]);
        assertEquals(100, m[1]);
    }

    @Test
    public void storyTellsTheYearCardByCard() {
        YoursData.Input in = input();
        for (int i = 0; i < 6; i++) {
            YoursData.Entry x = e("Film " + i, 1950 + i, i < 3 ? 90 : 30, W | (i < 5 ? L : D), "crm,drm", at(2026, 3, 10 + i, 21));
            x.minutes = 120;
            x.imdb = 7 + i * 0.1;
            x.people = new String[]{"Tom Hanks"};
            in.entries.add(x);
        }
        in.entries.add(e("Last year", 2000, -1, W, "cmy", at(2025, 6, 1, 20)));
        for (int i = 0; i < 4; i++) in.plays.add(play("e:" + i, "2:7", "Severance", 3_000_000, 3_000_000, at(2026, 4, 2, 20 + i)));
        YoursData.Data d = YoursData.compute(in);
        assertEquals(Arrays.asList(2026, 2025), d.years);
        List<YoursData.Card> s = YoursData.story(d, 2026);
        List<String> chapters = new ArrayList<>();
        for (YoursData.Card c : s) chapters.add(c.chapter);
        assertEquals(Arrays.asList("Start", "Hours", "Genre", "Title", "Months", "Binge", "Critics", "People", "Surprise", "The end"), chapters);
        assertEquals("6 titles", s.get(0).big);
        assertEquals("≈ 15 hours", s.get(1).big);                 // 720 film minutes + 200 IPTV minutes
        assertEquals("Crime", s.get(2).big);
        assertEquals("Film 4", s.get(3).big);                     // the best-scored one liked (Film 5 was disliked)
        assertEquals("March", s.get(4).big);
        assertEquals("Severance", s.get(5).big);
        assertTrue(s.get(5).line.contains("4 of them on 2 April"));
        assertEquals("Tom Hanks", s.get(7).big);
        assertEquals("1950", s.get(8).big);                       // made 76 years before
        assertEquals("2026 so far", s.get(9).big);
        List<YoursData.Card> last = YoursData.story(d, 2025);
        assertEquals("1 title", last.get(0).big);
        assertEquals("That was 2025", last.get(last.size() - 1).big);
    }

    @Test
    public void kidStoryLeavesOutGrownUpCards() {
        YoursData.Input in = input();
        in.kid = true;
        for (int i = 0; i < 4; i++) in.entries.add(e("Show " + i, 2020, 50, W | L, "ani", at(2026, 2, 1 + i, 17)));
        List<YoursData.Card> s = YoursData.story(YoursData.compute(in), 2026);
        for (YoursData.Card c : s) {
            assertNotEquals("Critics", c.chapter);
            assertNotEquals("Hours", c.chapter);
        }
        assertEquals("4 shows", s.get(0).big);
    }

    @Test
    public void picksAlternateAndGiveTheTruestReason() {
        YoursData.Input in = input();
        for (int i = 0; i < 5; i++) in.entries.add(e("Old" + i, 1994 + i % 3, -1, W | L, "crm", at(2026, 1, 1, 10)));
        in.picks.add(new String[]{"Heat", "1995", "88", "tm900", "GB", "8.3"});
        in.picks.add(new String[]{"New", "2024", "70", "tm901", "GB", "7.1"});
        in.picks.add(new String[]{"Show", "2022", "", "ts902", "GB", ""});
        in.picks.add(new String[]{"Threaded", "2021", "", "tm903", "GB", ""});
        Connections.Connection c = new Connections.Connection(Connections.THREAD, Connections.THREAD_WORDS + "revenge stories", "thread|Q1");
        in.threads.add(c);
        in.threadIds.put("thread|Q1", new HashSet<>(Arrays.asList("tm903")));
        YoursData.Data d = YoursData.compute(in);
        assertEquals("Heat", d.picks.get(0).item[0]);
        assertEquals("Show", d.picks.get(1).item[0]);            // films and series in turn
        assertEquals("From the 1990s, your favourite decade", d.picks.get(0).reason);
        assertEquals("Your kind of crime", d.picks.get(1).reason);
        assertEquals("Another for your thread: revenge stories", d.picks.get(3).reason);
    }

    @Test
    public void signatureChangesWithAMark() {
        YoursData.Input in = input();
        in.entries.add(e("A", 2000, -1, S, "drm", at(2026, 1, 1, 10)));
        String before = Yours.signature(in);
        assertEquals(before, Yours.signature(in));
        in.entries.get(0).flags = S | W;
        assertNotEquals(before, Yours.signature(in));
    }
}
