package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/**
 * Series, studios and follows (28 Nov): reading Wikidata's answers, choosing a title's series and studios, the
 * order of a collection, matching to Encore's catalogue, the search, and how follows weigh in the recommendations.
 * The Wikidata answers below are cut from real ones (asked with curl on 28 Nov 2026).
 */
public class SeriesTest {

    private static final String E = "http://www.wikidata.org/entity/";

    @Test
    public void csvReadsQuotedCommasDoubledQuotesAndCrlf() {
        List<String[]> rows = Franchise.csv("p,s,name,n\r\nseries," + E + "Q6902872,\"Monsters, Inc.\",5\r\n"
                + "studio," + E + "Q1,\"The \"\"Big\"\" One\",0\r\nstudio," + E + "Q2,,0\r\n");
        assertEquals(4, rows.size());
        assertEquals("Monsters, Inc.", rows.get(1)[2]);
        assertEquals("The \"Big\" One", rows.get(2)[2]);
        assertEquals("", rows.get(3)[2]);
        assertEquals(4, rows.get(3).length);
        assertEquals("Q6902872", Franchise.qid(rows.get(1)[1]));
    }

    @Test
    public void duneIsInTheDuneSeriesWithLegendary() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\nstudio," + E + "Q621364,Legendary Pictures,0\r\n"
                + "series," + E + "Q109300883,Dune,3\r\n"));
        assertEquals("Q109300883", l.row()[1]);
        assertEquals("Dune", l.row()[2]);
        assertEquals(1, l.series.size());
        assertEquals("Legendary Pictures", l.studios.get(0)[2]);
    }

    /** Spider-Man: Homecoming, as Wikidata has it: five series, two studios. */
    @Test
    public void theSmallestSeriesIsTheRowAndTheFamousOneComesSecond() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "studio," + E + "Q186941,Columbia Pictures,0\r\nstudio," + E + "Q367466,Marvel Studios,0\r\n"
                + "series," + E + "Q642878,Marvel Cinematic Universe,48\r\nseries," + E + "Q2307877,Spider-Man in film,13\r\n"
                + "series," + E + "Q51963836,Marvel Cinematic Universe Phase Three,12\r\nseries," + E + "Q63405798,The Infinity Saga,22\r\n"
                + "series," + E + "Q99600913,Spider-Man,4\r\n"));
        assertEquals("Q99600913", l.row()[1]);
        assertEquals(2, l.series.size());
        assertEquals("Marvel Cinematic Universe", l.series.get(1)[2]);
        // Marvel Studios says more about it than Columbia: it comes first.
        assertEquals("Marvel Studios", l.studios.get(0)[2]);
        assertEquals("Columbia Pictures", l.studios.get(1)[2]);
    }

    @Test
    public void listsOfAStudiosFilmsAreNotSeriesAndUnknownStudiosAreLeftOut() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "series," + E + "Q56070713,Walt Disney Animation Studios feature film,66\r\n"
                + "series," + E + "Q9,Some Film,1\r\n"                       // a series of one: nothing to show
                + "studio," + E + "Q2081339,Disneytoon Studios,0\r\nstudio," + E + "Q127552,Pixar,0\r\n"
                + "studio," + E + "Q191224,Walt Disney Pictures,0\r\nstudio," + E + "Q126399,Warner Bros. Entertainment,0\r\n"));
        assertNull(l.row());
        assertEquals(2, l.studios.size());
        assertEquals("Pixar", l.studios.get(0)[2]);
        assertEquals("Walt Disney Pictures", l.studios.get(1)[2]);
    }

    @Test
    public void nothingKnownMeansNothingShown() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"));
        assertNull(l.row());
        assertTrue(l.all().isEmpty());
    }

    @Test
    public void membersComeInReleaseOrderEachOnceUntitledLeftOutUndatedLast() {
        String answer = "m,imdb,name,date\r\n"
                + E + "Q124714245,tt31378509,Dune: Part Three,2026-12-17T00:00:00Z\r\n"
                + E + "Q60834962,tt1160419,Dune,2021-10-22T00:00:00Z\r\n"
                + E + "Q60834962,tt1160419,Dune,2021-09-03T00:00:00Z\r\n"     // shown first at a festival
                + E + "Q109228991,tt15239678,Dune: Part Two,2024-02-27T00:00:00Z\r\n"
                + E + "Q5,tt0000005,Dune: Messiah Extras,\r\n"
                + E + "Q6,tt0000006,untitled Dune sequel,2030-01-01T00:00:00Z\r\n";
        List<String[]> m = Franchise.members(Franchise.csv(answer), false);
        assertEquals(4, m.size());
        assertEquals("tt1160419", m.get(0)[0]);
        assertEquals("2021-09-03", m.get(0)[2]);
        assertEquals("tt15239678", m.get(1)[0]);
        assertEquals("tt31378509", m.get(2)[0]);
        assertEquals("tt0000005", m.get(3)[0]);
        List<String[]> newest = Franchise.members(Franchise.csv(answer), true);
        assertEquals("tt31378509", newest.get(0)[0]);
        assertEquals("tt0000005", newest.get(3)[0]);
    }

    @Test
    public void catalogueTitlesAreMatchedByImdbIdThenByNameAndYear() {
        List<String[]> found = Arrays.asList(new String[]{"tt0087182", "Dune", "1984"}, new String[]{"tt1160419", "Dune", "2021"});
        assertEquals(1, Franchise.match("tt1160419", "Dune", "2021-09-03", found));
        // The two sources hold different ids for The Marvels: the same name a year apart at most still matches.
        List<String[]> marvels = Arrays.asList(new String[]{"tt9999999", "The Marvels", "2023"}, new String[]{"tt1", "The Marvel Super Heroes", "1966"});
        assertEquals(0, Franchise.match("tt10676048", "The Marvels", "2023-11-08", marvels));
        assertEquals(-1, Franchise.match("tt10676048", "The Marvels", "2019-01-01", marvels));
        assertEquals(-1, Franchise.match("tt37884905", "Black Panther III", "2028-12-15",
                Collections.singletonList(new String[]{"tt1825683", "Black Panther", "2018"})));
        assertEquals("spidermanfarfromhome", Franchise.plain("Spider-Man: Far from Home"));
        assertEquals(Franchise.plain("Fast and Furious"), Franchise.plain("Fast & Furious"));
    }

    @Test
    public void aChildSeesOnlyTitlesForChildren() {
        List<String[]> all = Arrays.asList(
                new String[]{"Toy Story", "1995", "", "tm1", "US", "8.3", "G"},
                new String[]{"Toy Story 4", "2019", "", "tm2", "US", "7.7", "G"},
                new String[]{"Lightyear", "2022", "", "tm3", "US", "6.1", "PG"},
                new String[]{"Old item", "2000", "", "tm4", "US", ""});
        assertEquals(4, Franchise.forViewer(all, false).size());
        List<String[]> kid = Franchise.forViewer(all, true);
        assertEquals(2, kid.size());
        assertEquals("tm2", kid.get(1)[3]);
        assertTrue(Franchise.kidOk("TV-Y7"));
        assertFalse(Franchise.kidOk("PG-13"));
    }

    @Test
    public void theSearchFindsSeriesAndStudiosByTheStartOfAWord() {
        List<String[]> known = new ArrayList<>();
        for (String[] f : Franchise.FRANCHISES) known.add(new String[]{Franchise.SERIES, f[0], f[1], f[2]});
        for (String[] s : Franchise.STUDIOS) known.add(new String[]{Franchise.STUDIO, s[0], s[1], ""});
        assertEquals("Dune", Franchise.find("dune", known).get(0)[2]);
        assertEquals("Star Wars", Franchise.find("Star W", known).get(0)[2]);
        assertEquals("James Bond", Franchise.find("007", known).get(0)[2]);
        assertEquals("Pixar", Franchise.find("pix", known).get(0)[2]);
        assertEquals("A24", Franchise.find("a24", known).get(0)[2]);
        assertEquals("Studio Ghibli", Franchise.find("ghibli", known).get(0)[2]);
        // "Matrix" finds "The Matrix", exact names first; one letter finds nothing; at most four.
        assertEquals("The Matrix", Franchise.find("matrix", known).get(0)[2]);
        assertTrue(Franchise.find("m", known).isEmpty());
        assertTrue(Franchise.find("the", known).size() <= 4);
        // Marvel: the universe (by its other words) and the studio, each once.
        List<String[]> marvel = Franchise.find("marvel", known);
        assertEquals(2, marvel.size());
    }

    @Test
    public void everyCuratedIdIsAWikidataItemAndListedOnce() {
        HashSet<String> ids = new HashSet<>();
        for (String[] s : Franchise.STUDIOS) assertTrue(s[0].matches("Q\\d+") && ids.add(s[0]));
        for (String[] f : Franchise.FRANCHISES) assertTrue(f[0].matches("Q\\d+") && ids.add(f[0]));
        assertTrue(Franchise.STUDIOS.length >= 40);
    }

    // ---- follows in the recommendations ------------------------------------------------------------------

    @Test
    public void followedDirectorsWeighMoreThanActorsAndTheBoostIsCapped() {
        HashSet<String> followed = new HashSet<>(Arrays.asList("tp1", "tp2", "tp3", "tp4"));
        assertEquals(0, Charts.followScore(Collections.singletonList("tp9"), Collections.singletonList("tp8"), followed, false), 1e-9);
        assertEquals(3, Charts.followScore(Collections.singletonList("tp1"), new ArrayList<String>(), followed, false), 1e-9);
        assertEquals(2, Charts.followScore(new ArrayList<String>(), Collections.singletonList("tp2"), followed, false), 1e-9);
        assertEquals(2.5, Charts.followScore(new ArrayList<String>(), new ArrayList<String>(), followed, true), 1e-9);
        // A director who also acts counts once, as director.
        assertEquals(3, Charts.followScore(Collections.singletonList("tp1"), Collections.singletonList("tp1"), followed, false), 1e-9);
        assertEquals(7, Charts.followScore(Collections.singletonList("tp1"), Arrays.asList("tp2", "tp3", "tp4"), followed, true), 1e-9);
        // A liked genre is worth 3: one followed director is as strong as one more like.
        assertTrue(Charts.followScore(Collections.singletonList("tp1"), new ArrayList<String>(), followed, false) >= 3);
    }

    private static List<String[]> titles(String... ids) {
        List<String[]> out = new ArrayList<>();
        for (String id : ids) out.add(new String[]{id, "", "", id, "US", ""});
        return out;
    }

    @Test
    public void followedTitlesAreMixedInEveryFourthPlaceWithinTheFifty() {
        List<String[]> mixed = Charts.mixIn(titles("a", "b", "c", "d", "e", "f", "g"), titles("x", "y"), 4, 50);
        StringBuilder order = new StringBuilder();
        for (String[] t : mixed) order.append(t[3]);
        assertEquals("abcxdefyg", order.toString());
        List<String[]> fifty = new ArrayList<>();
        for (int i = 0; i < 50; i++) fifty.add(new String[]{"t", "", "", "tm" + i, "US", ""});
        List<String[]> full = Charts.mixIn(fifty, titles("x"), 4, 50);
        assertEquals(50, full.size());                              // still fifty: the last ranked one gives way
        assertEquals("x", full.get(3)[3]);
        StringBuilder few = new StringBuilder();
        for (String[] t : Charts.mixIn(titles("a"), titles("x", "y"), 4, 50)) few.append(t[3]);
        assertEquals("axy", few.toString());
    }

    @Test
    public void theLineOverThePicksSaysOnlyWhatIsTrue() {
        assertEquals("Because you like Drama, Thriller", Charts.because("Drama, Thriller", ""));
        assertEquals("Because you like Drama, Thriller  ·  and follow Denis Villeneuve",
                Charts.because("Drama, Thriller", Charts.followWords(Collections.singletonList("Denis Villeneuve"))));
        assertEquals("Because you follow Denis Villeneuve and Pixar", Charts.because("", Charts.followWords(Arrays.asList("Denis Villeneuve", "Pixar"))));
        assertEquals("Denis Villeneuve, Pixar and 2 more", Charts.followWords(Arrays.asList("Denis Villeneuve", "Pixar", "Dune", "A24", "Pixar")));
        assertEquals("Because you like Drama  ·  and the people you follow", Charts.because("Drama", Charts.followWords(Collections.singletonList(""))));
        assertEquals("Because you like these", Charts.because("", ""));
    }
}
