package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The search's smart lists: words read as a list, its heading, and the request made for it. */
public class SmartSearchTest {

    private static SmartSearch.Filter p(String words) {
        SmartSearch.Filter f = SmartSearch.parse(words, 2026);
        assertNotNull("read as a list: " + words, f);
        return f;
    }

    private static String heading(String words) {
        return SmartSearch.heading(p(words));
    }

    private static String args(String words) {
        return SmartSearch.args(p(words), 0, false);              // the United States
    }

    @Test
    public void theOwnersExampleIsTheBestAnimatedInTomatometerOrder() {
        SmartSearch.Filter f = p("best animated rotten tomatoes");
        assertEquals(SmartSearch.TOMATO, f.sort);
        assertEquals(75, f.tomatoMin);
        assertEquals(SmartSearch.BOTH, f.types);
        assertEquals("Best animated films and series · Rotten Tomatoes 75%+", SmartSearch.heading(f));
        // The source cannot sort by Tomatometer: best IMDb score first, above the floor, with enough votes.
        assertEquals("sortBy: IMDB_SCORE, filter: {genres: [\"ani\"], tomatoMeter: {min: 75}, imdbVotes: {min: 10000}}",
                SmartSearch.args(f, 0, false));
    }

    @Test
    public void decadesGenresAndAnImdbFloor() {
        SmartSearch.Filter f = p("90s sci-fi imdb 8");
        assertEquals(1990, f.yearMin);
        assertEquals(1999, f.yearMax);
        assertEquals(8.0, f.imdbMin, 0);
        assertTrue(f.genres.contains("scf"));
        assertEquals("Popular sci-fi films and series · 1990s · IMDb 8+", SmartSearch.heading(f));
    }

    @Test
    public void shortComediesOnNetflixAreFeatureFilmsUpTo100Minutes() {
        assertEquals("Popular comedy films · up to 100 min · on Netflix", heading("short comedies on netflix"));
        assertEquals("sortBy: POPULAR, filter: {packages: [\"nfx\"], objectTypes: [MOVIE], genres: [\"cmy\"], runtime: {min: 60, max: 100}}",
                args("short comedies on netflix"));
    }

    @Test
    public void familyFilmsAreRatedForAllAges() {
        SmartSearch.Filter f = p("family films under 100 minutes");
        assertTrue(f.family);
        assertEquals(100, f.runMax);
        assertEquals(SmartSearch.FILMS, f.types);
        assertTrue(args("family films under 100 minutes").contains("ageCertifications: [\"G\", \"PG\", \"TV-G\", \"TV-Y\", \"TV-Y7\", \"TV-PG\"]"));
    }

    @Test
    public void newThisYearIsThisYearOnly() {
        SmartSearch.Filter f = p("new thrillers this year");
        assertEquals(2026, f.yearMin);
        assertEquals(2026, f.yearMax);
        assertEquals(SmartSearch.POPULAR, f.sort);              // not RELEASE_YEAR: that brings unknown titles first
        assertEquals("New thriller films and series · 2026", SmartSearch.heading(f));
        SmartSearch.Filter n = p("latest comedies");
        assertEquals(2025, n.yearMin);
        assertEquals(2026, n.yearMax);
    }

    @Test
    public void countriesAreProductionCountries() {
        assertEquals("Best Korean series", heading("best korean series"));
        assertTrue(args("best korean series").contains("productionCountries: [\"KR\"]"));
        assertEquals("Popular Korean series", heading("kdramas"));
        assertTrue(args("scandinavian crime series").contains("productionCountries: [\"SE\", \"NO\", \"DK\"]"));
        assertTrue(args("bollywood comedies on prime").contains("productionCountries: [\"IN\"]"));
    }

    @Test
    public void topRatedIsByImdbScoreWithAVoteFloor() {
        SmartSearch.Filter f = p("top rated documentaries");
        assertEquals(SmartSearch.IMDB, f.sort);
        assertTrue(f.genres.contains("doc"));
        assertTrue(args("top rated documentaries").contains("imdbVotes: {min: 10000}"));
        assertEquals("Best crime series · IMDb 8.5+", heading("best crime series imdb 8.5+"));
    }

    @Test
    public void oscarWinnersSayThereIsNoAwardsData() {
        SmartSearch.Filter f = p("oscar winners");
        assertEquals(SmartSearch.FILMS, f.types);
        assertEquals(90, f.tomatoMin);
        assertTrue(SmartSearch.heading(f).startsWith("Acclaimed films"));
        assertTrue(SmartSearch.note(f).contains("no awards data"));
    }

    @Test
    public void genrePairsTheSourceKnowsAsOneKind() {
        assertTrue(p("romcoms").subgenres.contains("coro"));
        assertTrue(p("romantic comedy films").subgenres.contains("coro"));
        assertTrue(p("romantic comedy films").genres.isEmpty());
        assertEquals("sortBy: POPULAR, filter: {%P subgenres: [\"cohc\"]}", args("horror comedies on my services"));
        assertEquals("Popular sci-fi or fantasy series", heading("sci fi and fantasy shows"));
    }

    @Test
    public void yearsRangesAndBefore() {
        SmartSearch.Filter a = p("films from 2010 to 2015"), b = p("2010-2015 action movies"), c = p("war films before 1970");
        assertEquals(2010, a.yearMin);
        assertEquals(2015, a.yearMax);
        assertEquals(2010, b.yearMin);
        assertEquals(2015, b.yearMax);
        assertEquals(1969, c.yearMax);
        assertEquals("Popular classic western films and series · before 1980", heading("classic westerns"));
        assertEquals("Best films · 2025", heading("best films of last year"));
        assertEquals(1980, p("eighties movies").yearMin);
        assertEquals(2019, p("2019 thrillers").yearMax);
    }

    @Test
    public void scoreFloorsInTheirManyWords() {
        assertEquals(75, p("certified fresh horror").tomatoMin);
        assertEquals(8.0, p("rated 8+ dramas").imdbMin, 0);
        assertEquals(7.0, p("1980s horror films imdb 7 and up").imdbMin, 0);
        assertEquals(90, p("best superhero movies rotten tomatoes 90").tomatoMin);
        assertEquals(90, p("critically acclaimed dramas").tomatoMin);
        assertEquals(7.5, p("dramas 7.5+").imdbMin, 0);
    }

    @Test
    public void runtimesInMinutesAndHours() {
        assertEquals(150, p("long epic films").runMin);
        assertEquals(120, p("movies under 2 hours").runMax);
        assertEquals(90, p("comedies under 90").runMax);
        assertEquals(SmartSearch.FILMS, p("comedies under 90").types);
    }

    @Test
    public void sortsAndServices() {
        assertEquals(SmartSearch.TRENDING, p("trending series").sort);
        assertEquals(SmartSearch.SERIES, p("trending series").types);
        assertEquals("Popular fantasy series · on Disney+", heading("fantasy series on disney plus"));
        assertTrue(args("on hbo max best series").contains("packages: [\"mxx\"]"));
        assertTrue(p("funny movies on my apps").services.contains(SmartSearch.MINE));
        assertEquals("Popular spy series · on Apple TV", heading("spy series on apple tv"));
    }

    @Test
    public void wordsNotUnderstoodAreLookedForBesideWhatWas() {
        SmartSearch.Filter f = p("best batman films");
        assertEquals("batman", f.words);
        assertEquals("Best films with “batman”", SmartSearch.title(f));
        assertTrue(SmartSearch.args(f, 0, false).contains("searchQuery: \"batman\""));
        assertEquals("space", p("documentaries about space").words);
    }

    @Test
    public void titlesStayTitleSearches() {
        for (String t : new String[]{"scary movie", "top gun", "family guy", "new girl", "inception", "the best of me",
                "1917", "breaking bad", "the dark knight returns again", "ab"}) {
            assertNull(t, SmartSearch.parse(t, 2026));
        }
        assertNull(SmartSearch.parse(null, 2026));
    }

    @Test
    public void aServiceCodeDependsOnTheCountry() {
        assertEquals("amp", SmartSearch.serviceCode(0, "Prime Video"));     // the United States
        assertEquals("prv", SmartSearch.serviceCode(1, "Prime Video"));     // India
        assertEquals("hlu", SmartSearch.serviceCode(1, "Hulu"));            // not in India: the code any country uses
        assertNull(SmartSearch.serviceCode(0, "Nothing+"));
    }

    @Test
    public void aChildsProfileOnlyAsksForTitlesRatedForThem() {
        String a = SmartSearch.args(p("best animated rotten tomatoes"), 0, true);
        assertTrue(a.contains("ageCertifications: [\"TV-Y\", \"TV-G\", \"G\", \"TV-Y7\"]"));
    }

    @Test
    public void theRequestHasNoTrailingCommaAndOnlyOneFilter() {
        for (String w : new String[]{"horror", "best korean series", "short comedies on netflix", "oscar winners", "anime"}) {
            String a = args(w);
            assertFalse(w, a.contains(", }"));
            assertEquals(w, a.indexOf("filter: {"), a.lastIndexOf("filter: {"));      // Charts.full splits films and series there
        }
    }

    private static String[] t(String title, String tomato, boolean series) {
        return new String[]{title, "2000", tomato, (series ? "ts" : "tm") + title.hashCode(), "US", "8.0"};
    }

    @Test
    public void aTomatometerListIsPutInItsOrderAndBothKindsShareIt() {
        List<String[]> got = new ArrayList<>(Arrays.asList(t("A", "80", false), t("B", "99", true), t("C", "90", false), t("D", "", true)));
        List<String[]> out = SmartSearch.order(p("best animated rotten tomatoes"), got);
        assertEquals(4, out.size());
        assertEquals("B", out.get(0)[0]);                     // a series first: the best score of all
        assertEquals("C", out.get(1)[0]);
        List<String[]> plain = SmartSearch.order(p("short comedies on netflix"), got);
        assertEquals("A", plain.get(0)[0]);                   // in the source's order when not by Tomatometer
        List<String[]> many = new ArrayList<>();
        for (int i = 0; i < 150; i++) many.add(t("T" + i, "90", false));
        assertEquals(SmartSearch.MOST, SmartSearch.order(p("comedy films"), many).size());
    }

    @Test
    public void decadeWords() {
        assertEquals(1990, SmartSearch.decade("'90s")[0]);
        assertEquals(1990, SmartSearch.decade("1990s")[0]);
        assertEquals(2000, SmartSearch.decade("2000s")[0]);
        assertEquals(2010, SmartSearch.decade("2010s")[0]);
        assertEquals(1960, SmartSearch.decade("sixties")[0]);
        assertNull(SmartSearch.decade("90"));
    }
}
