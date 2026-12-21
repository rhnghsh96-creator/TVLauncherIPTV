package com.gathin.tvhome;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The one You page's numbers (YoursData.Year) and its colours, with no Android. */
public class YouPageTest {

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final int W = Library.WATCHED, L = Library.LIKED;
    private static int n;

    private static long at(int year, int month, int day, int hour) {
        Calendar c = Calendar.getInstance(UTC);
        c.clear();
        c.set(year, month - 1, day, hour, 0);
        return c.getTimeInMillis();
    }

    private static YoursData.Entry e(String title, int flags, String genres, double imdb, long when) {
        YoursData.Entry x = new YoursData.Entry();
        x.title = title;
        x.id = "tm" + (++n);
        x.year = 2001;
        x.flags = flags;
        x.genres = genres.split(",");
        x.imdb = imdb;
        x.watchedAt = (flags & W) != 0 ? when : 0;
        x.addedAt = when;
        return x;
    }

    private static YoursData.Input input() {
        YoursData.Input in = new YoursData.Input();
        in.zone = UTC;
        in.now = at(2026, 11, 29, 12);
        return in;
    }

    @Test
    public void thisYearIsWorkedOutWithTheRest() {
        YoursData.Input in = input();
        in.entries.add(e("A", W | L, "drm", 7.0, at(2026, 3, 10, 20)));
        in.entries.add(e("B", W, "drm", 8.5, at(2026, 3, 11, 20)));
        in.entries.add(e("C", W, "crm", 6.0, at(2026, 3, 12, 20)));
        in.entries.add(e("D", W | L, "crm", 9.0, at(2026, 7, 1, 20)));
        in.entries.add(e("Old", W, "crm", 9.9, at(2025, 7, 1, 20)));
        YoursData.Data d = YoursData.compute(in);
        YoursData.Year y = d.kept.get(2026);
        assertSame(y, YoursData.year(d, 2026));                    // kept, not worked out again on the main thread
        assertTrue(y.soFar);
        assertEquals(4, y.titles);
        assertEquals(2, y.liked);
        assertEquals(3, y.months[2]);
        assertEquals(2, y.busiest);                                 // March
        assertEquals(6, y.quietest);                                // July
        assertEquals(3, y.streak);                                  // 10, 11, 12 March
        assertEquals(4, y.days);
        assertEquals(Arrays.asList("D", "B", "A", "C"), names(y.best));   // by IMDb score; last year's not in it
        YoursData.Year last = YoursData.year(d, 2025);
        assertEquals(1, last.titles);
        assertTrue(!last.soFar);
    }

    @Test
    public void iptvPlaysCountTowardsTheDaysAndHours() {
        YoursData.Input in = input();
        YoursData.Entry film = e("Film", W, "drm", 7, at(2026, 5, 1, 20));
        film.minutes = 120;
        in.entries.add(film);
        YoursData.Play p = new YoursData.Play();
        p.key = "e:1";
        p.itemKey = "2:7";
        p.name = "Severance";
        p.pos = 3_000_000;
        p.dur = 3_000_000;
        p.at = at(2026, 5, 2, 21);
        in.plays.add(p);
        YoursData.Year y = YoursData.compute(in).kept.get(2026);
        assertEquals(120, y.filmMin);
        assertEquals(50, y.iptvMin);
        assertEquals(170, y.minutes());
        assertEquals(2, y.streak);                                  // a mark one day, a play the next
    }

    @Test
    public void highlightsAreTheStorysOwnCardsOnly() {
        YoursData.Input in = input();
        for (int i = 0; i < 4; i++) {
            YoursData.Entry x = e("Film " + i, W | L, "crm", 7 + i * 0.1, at(2026, 3, 10 + i, 21));
            x.people = new String[]{"Tom Hanks"};
            in.entries.add(x);
        }
        YoursData.Year y = YoursData.compute(in).kept.get(2026);
        Set<String> allowed = new HashSet<>(Arrays.asList("Title", "Binge", "Critics", "People", "Surprise"));
        assertTrue(!y.highlights.isEmpty());
        for (YoursData.Card c : y.highlights) assertTrue(c.chapter, allowed.contains(c.chapter));
        assertEquals("Title", y.highlights.get(0).chapter);
    }

    @Test
    public void theStoryEndsWithoutBadges() {
        YoursData.Input in = input();
        in.entries.add(e("A", W, "drm", 7, at(2026, 3, 10, 20)));
        List<YoursData.Card> s = YoursData.story(YoursData.compute(in), 2026);
        YoursData.Card end = s.get(s.size() - 1);
        assertEquals("The end", end.chapter);
        assertTrue(!end.line.toLowerCase(java.util.Locale.US).contains("badge"));
    }

    @Test
    public void longestRunFindsTheLongestStretch() {
        assertEquals(0, YoursData.longestRun(new HashSet<>()));
        assertEquals(1, YoursData.longestRun(new HashSet<>(Arrays.asList(5, 9))));
        assertEquals(4, YoursData.longestRun(new HashSet<>(Arrays.asList(1, 2, 3, 7, 8, 9, 10, 20))));
    }

    @Test
    public void genresTakeTheRampByRank() {
        YoursData.Input in = input();
        in.entries.add(e("A", W | L, "crm,drm,trl", 7, at(2026, 3, 10, 20)));
        in.entries.add(e("B", W | L, "crm,drm", 7, at(2026, 3, 10, 20)));
        in.entries.add(e("C", W | L, "crm", 7, at(2026, 3, 10, 20)));
        List<YoursData.Slice> g = YoursData.compute(in).genres;
        for (int i = 0; i < g.size(); i++) assertEquals(YoursData.RAMP[i], g.get(i).color);
        assertEquals(YoursData.WARM, g.get(0).color);              // the largest is always the warm accent
    }

    @Test
    public void rampColoursAreAllDifferentAndOpaque() {
        Set<Integer> seen = new HashSet<>();
        for (int c : YoursData.RAMP) {
            assertEquals(0xFF, c >>> 24);
            assertTrue(seen.add(c));
        }
        assertNotEquals(YoursData.WARM, YoursData.COOL);
        assertEquals(YoursData.RAMP[0], YoursData.ramp(YoursData.RAMP.length));
    }

    private static List<String> names(List<String[]> items) {
        List<String> out = new ArrayList<>();
        for (String[] t : items) out.add(t[0]);
        return out;
    }
}
