package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** More Like This on the IPTV title pages: which of the account's titles are like the one open, and in what order. */
public class FeatR4SimilarTest {

    private static Xtream.Item item(String name, String year, String cat, String lang) {
        Xtream.Item x = new Xtream.Item();
        x.kind = Xtream.MOVIES;
        x.clean = name;
        x.year = year;
        x.cat = cat;
        x.lang = lang;
        x.id = name + year;
        return x;
    }

    private static IptvStore.Like like(String name, String year, String cat, String genres, float rating) {
        return new IptvStore.Like(item(name, year, cat, "english"), genres, rating);
    }

    private static List<String> names(List<IptvStore.Like> got) {
        List<String> out = new ArrayList<>();
        for (IptvStore.Like l : got) out.add(l.item.clean);
        return out;
    }

    @Test
    public void genreWordsReadEverySourceAlike() {
        Set<String> a = IptvStore.genreWords("Action & Adventure, Sci-Fi & Fantasy");
        Set<String> b = IptvStore.genreWords("Action, Adventure, Science-Fiction, Fantasy");
        assertEquals(a, b);
        assertEquals(Arrays.asList("action", "adventure", "sci-fi", "fantasy"), new ArrayList<>(a));
        assertEquals(Arrays.asList("reality", "kids", "family"), new ArrayList<>(IptvStore.genreWords("Reality TV / Kids and Family")));
        assertTrue(IptvStore.genreWords(null).isEmpty());
        assertTrue(IptvStore.genreWords("").isEmpty());
    }

    @Test
    public void theTitleItselfAndItsOtherVersionsAreNeverLikeIt() {
        IptvStore.Like t = like("Heat", "1995", "1", "Crime, Drama", 8f);
        assertEquals(0, IptvStore.likeness(t, like("Heat", "1995", "2", "Crime, Drama", 8f)), 0);
        // A remake of the same name is another film: it counts.
        assertTrue(IptvStore.likeness(t, like("Heat", "1986", "1", "Crime, Drama", 6f)) > 0);
    }

    @Test
    public void nothingInCommonIsNotLikeIt() {
        IptvStore.Like t = like("Heat", "1995", "1", "Crime, Drama", 8f);
        assertEquals(0, IptvStore.likeness(t, like("Frozen", "2013", "9", "Animation, Kids & Family", 7.4f)), 0);
        // The same category without a genre in common counts only while one side's genres are unknown.
        assertEquals(0, IptvStore.likeness(t, like("Frozen", "2013", "1", "Animation", 7.4f)), 0);
        assertTrue(IptvStore.likeness(t, like("Ronin", "1998", "1", "", 7.2f)) > 0);
    }

    @Test
    public void itsSeriesOfFilmsComesFirstThenTheMostGenresInCommon() {
        IptvStore.Like t = like("John Wick", "2014", "1", "Action, Crime, Thriller", 7.4f);
        List<IptvStore.Like> c = Arrays.asList(
                like("Nobody", "2021", "2", "Action, Crime, Thriller", 7.4f),
                like("The Notebook", "2004", "2", "Romance, Drama", 7.8f),
                like("Taken", "2008", "2", "Action, Thriller", 7.8f),
                like("John Wick: Chapter 4", "2023", "5", "Action, Thriller", 7.7f),
                like("Paddington", "2014", "1", "Comedy, Kids & Family", 7.3f));
        // Paddington shares only the category, and both genres are known: left out.
        assertEquals(Arrays.asList("John Wick: Chapter 4", "Nobody", "Taken"), names(IptvStore.mostLike(t, c, 10)));
    }

    @Test
    public void eachTitleOnceAndNoMoreThanAsked() {
        IptvStore.Like t = like("Alien", "1979", "1", "Horror, Sci-Fi", 8.5f);
        List<IptvStore.Like> c = Arrays.asList(
                like("Aliens", "1986", "1", "Action, Sci-Fi, Horror", 8.4f),
                like("Aliens", "1986", "3", "Action, Sci-Fi, Horror", 8.4f),
                like("The Thing", "1982", "1", "Horror, Sci-Fi", 8.2f),
                like("Event Horizon", "1997", "1", "Horror, Sci-Fi", 6.8f));
        List<String> got = names(IptvStore.mostLike(t, c, 2));
        assertEquals(2, got.size());
        assertEquals(1, java.util.Collections.frequency(names(IptvStore.mostLike(t, c, 10)), "Aliens"));
    }

    @Test
    public void aNearerYearAndABetterScoreBreakTies() {
        IptvStore.Like t = like("Heat", "1995", "1", "Crime, Drama", 8f);
        double near = IptvStore.likeness(t, like("Casino", "1995", "2", "Crime, Drama", 8f));
        double far = IptvStore.likeness(t, like("Scarface", "1932", "2", "Crime, Drama", 8f));
        double poor = IptvStore.likeness(t, like("Gotti", "1995", "2", "Crime, Drama", 4f));
        assertTrue(near > far);
        assertTrue(near > poor);
    }
}
