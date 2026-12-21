package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The IPTV parity round (30 Nov): poster marks, Part of capsules, quick menu rows, episode helpers. */
public class FeatR6IptvTest {

    private static Xtream.Item item(int kind, String clean, String year) {
        Xtream.Item x = new Xtream.Item();
        x.kind = kind;
        x.clean = clean;
        x.year = year;
        return x;
    }

    @Test
    public void marksAreFoundByNameAndYearOnly() {
        List<String[]> mine = new ArrayList<>();
        mine.add(new String[]{"Dune: Part Two", "2024", "92", "tm1", String.valueOf(Library.WATCHED | Library.LIKED)});
        mine.add(new String[]{"The Office", "2005", "", "ts2", String.valueOf(Library.WATCHLIST)});
        mine.add(new String[]{"Unmarked", "2020", "", "tm3", "0"});
        Map<String, Integer> index = IptvActivity.markIndex(mine);
        assertEquals(Library.WATCHED | Library.LIKED, IptvActivity.marksFrom(index, item(Xtream.MOVIES, "Dune: Part Two", "2024")));
        assertEquals(0, IptvActivity.marksFrom(index, item(Xtream.MOVIES, "Dune: Part Two", "2023")));   // another year: another title
        assertEquals(0, IptvActivity.marksFrom(index, item(Xtream.SERIES, "Dune: Part Two", "2024")));   // a series is not the film
        assertEquals(Library.WATCHLIST, IptvActivity.marksFrom(index, item(Xtream.SERIES, "The Office", "2005")));
        assertEquals(0, IptvActivity.marksFrom(index, item(Xtream.MOVIES, "Unmarked", "2020")));
        assertEquals(0, IptvActivity.marksFrom(index, item(Xtream.MOVIES, "No Year", "")));
        assertEquals(0, IptvActivity.marksFrom(index, item(Xtream.LIVE, "The Office", "2005")));
    }

    @Test
    public void favouriteIsAStarBeforeEncoresMarks() {
        assertEquals("", IptvActivity.posterMarks(false, 0));
        assertEquals("  ★", IptvActivity.posterMarks(true, 0));
        assertEquals("  ★" + Today.marksOf(Library.LIKED), IptvActivity.posterMarks(true, Library.LIKED));
        assertFalse(IptvActivity.posterMarks(true, 0).contains("♥"));     // the heart is Encore's Liked
    }

    private static Franchise.Links links() {
        Franchise.Links l = new Franchise.Links();
        l.series.add(new String[]{Franchise.SERIES, "Q1", "The Dark Knight Trilogy", "3", ""});
        l.series.add(new String[]{Franchise.SERIES, "Q2", "Batman", "12", "Universe"});
        l.extra = new String[]{Franchise.SERIES, "char:Q3", "Batman", "20", "Character"};
        l.studios.add(new String[]{Franchise.STUDIO, "Q9", "Some Studio"});
        return l;
    }

    @Test
    public void partOfHoldsThreeAndKeepsTheStudio() {
        List<String[]> got = IptvActivity.partOfCapsules(links(), false);
        assertEquals(3, got.size());
        assertEquals("Q1", got.get(0)[1]);
        assertEquals("Q9", got.get(2)[1]);                        // the studio stays, the character goes
        assertTrue(IptvActivity.partOfCapsules(null, false).isEmpty());
    }

    @Test
    public void partOfOnAChildsProfileIsOnlyAFamilyStudio() {
        assertTrue(IptvActivity.partOfCapsules(links(), true).isEmpty());   // Q9 is not a studio for children
        Franchise.Links l = links();
        for (String[] st : Franchise.STUDIOS) {
            if (!"1".equals(st[2])) continue;
            l.studios.add(0, new String[]{Franchise.STUDIO, st[0], st[1]});
            List<String[]> got = IptvActivity.partOfCapsules(l, true);
            assertEquals(1, got.size());
            assertEquals(st[0], got.get(0)[1]);
            return;
        }
    }

    @Test
    public void quickMenuRowsGoWhereEncoreHasThem() {
        List<Integer> film = IptvActivity.quickRows(IptvStore.quickOrder(false, true, 0), true, false);
        assertEquals(IptvActivity.Q_LIKE, (int) film.get(film.indexOf(IptvStore.Q_PAGE) - 1));
        assertFalse(film.contains(IptvActivity.Q_HOME));
        assertFalse(IptvActivity.quickRows(IptvStore.quickOrder(false, true, 0), false, false).contains(IptvActivity.Q_LIKE));
        List<Integer> channel = IptvActivity.quickRows(IptvStore.quickOrder(true, true, 0), true, true);
        assertEquals(IptvActivity.Q_HOME, (int) channel.get(channel.indexOf(IptvStore.Q_FAV) + 1));
        assertFalse(channel.contains(IptvActivity.Q_LIKE));        // a channel has no More like this
        assertFalse(IptvActivity.quickRows(IptvStore.quickOrder(true, true, 0), false, false).contains(IptvActivity.Q_HOME));
    }

    private static IptvStore.Seen seen(String key, String itemKey, long pos, long dur) {
        IptvStore.Seen s = new IptvStore.Seen();
        s.key = key;
        s.itemKey = itemKey;
        s.pos = pos;
        s.dur = dur;
        return s;
    }

    @Test
    public void aSeriesIsPartWatchedOnlyByAnEpisodeInProgress() {
        assertTrue(IptvActivity.partWatched(Arrays.asList(seen("e:1", "2:9", 600_000, 2_400_000)), "2:9"));
        assertFalse(IptvActivity.partWatched(Arrays.asList(seen("e:1", "2:9", 2_400_000, 2_400_000)), "2:9"));   // finished
        assertFalse(IptvActivity.partWatched(Arrays.asList(seen("e:1", "2:9", 10_000, 2_400_000)), "2:9"));      // barely begun
        assertFalse(IptvActivity.partWatched(Arrays.asList(seen("e:1", "2:8", 600_000, 2_400_000)), "2:9"));     // another series
    }

    @Test
    public void anEpisodeMarkedWatchedCountsAsFinished() {
        for (int secs : new int[]{0, 2700}) {
            long dur = IptvActivity.markedLength(secs);
            assertTrue(seen("e:1", "2:9", dur, dur).finished());
        }
    }

    @Test
    public void theQuestionNamesTheTitle() {
        assertEquals("You watched Dune: Part Two — did you like it?", IptvActivity.askWords("Dune: Part Two"));
    }
}
