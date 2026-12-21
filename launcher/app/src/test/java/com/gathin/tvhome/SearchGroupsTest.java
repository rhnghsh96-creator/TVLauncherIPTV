package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** The one search box's rules: matching, ordering, the top result, and newest words winning. */
public class SearchGroupsTest {

    @Test
    public void namesAreComparedAsPlainWords() {
        assertEquals("spider man no way home", SearchGroups.plain("Spider-Man: No Way Home"));
        assertEquals(4, SearchGroups.score("Spider-Man", "spider man"));
        assertEquals(3, SearchGroups.score("Netflix Kids", "netflix"));
        assertEquals(2, SearchGroups.score("BBC One HD", "one"));
        assertEquals(1, SearchGroups.score("Gone Girl", "one"));
        assertEquals(0, SearchGroups.score("Dune", "arsenal"));
        assertEquals(0, SearchGroups.score("Dune", "  "));
    }

    @Test
    public void bestMatchesComeFirstAndRowsAreCapped() {
        List<String> names = Arrays.asList("The Dune Sea", "Dunkirk", "Dune", "Dune: Part Two", "Sand");
        assertEquals(Arrays.asList(2, 3, 0), SearchGroups.best(names, "dune", 8));
        assertEquals(Arrays.asList(2), SearchGroups.best(names, "dune", 1));
    }

    @Test
    public void topResultIsTheBestNameAndTiesGoToFilmsThenApps() {
        // An app named exactly as typed beats a film whose name only starts with the words.
        assertEquals(1, SearchGroups.pickTop(Arrays.asList("Netflix: The Movie", "Netflix"),
                Arrays.asList(SearchGroups.FILMS, SearchGroups.APPS), "netflix"));
        // Same score: the film leads (its page offers every way to watch it).
        assertEquals(1, SearchGroups.pickTop(Arrays.asList("Dune", "Dune"),
                Arrays.asList(SearchGroups.IPTV, SearchGroups.FILMS), "dune"));
        // Only letters inside a name: no top result at all.
        assertEquals(-1, SearchGroups.pickTop(Arrays.asList("Gone Girl"), Arrays.asList(SearchGroups.FILMS), "one"));
        assertEquals(-1, SearchGroups.pickTop(Arrays.<String>asList(), Arrays.<Integer>asList(), "x"));
    }

    @Test
    public void groupsKeepOneFixedOrder() {
        assertEquals(SearchGroups.COUNT, SearchGroups.HEADINGS.length);
        assertEquals("TOP RESULT", SearchGroups.HEADINGS[SearchGroups.TOP]);
        assertEquals("CHANNELS", SearchGroups.HEADINGS[SearchGroups.CHANNELS]);
        assertTrue(SearchGroups.FILMS < SearchGroups.IPTV && SearchGroups.APPS < SearchGroups.SPORTS);
        assertEquals(250, SearchGroups.PAUSE_MS);
    }

    @Test
    public void newerWordsWin() {
        assertTrue(SearchGroups.current(3, 3));
        assertFalse(SearchGroups.current(2, 3));
    }
}
