package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Checks of the 28 Nov night hunt fixes to Encore (Today, Franchise), the home search, and the title's actions. */
public class HuntEncoreTest {

    private static final String E = "http://www.wikidata.org/entity/";

    @Test
    public void deadPictureIsNotAskedAgainUntilItsTimeIsUp() {
        Map<String, Long> bad = new HashMap<>();
        assertFalse(Today.stillBad(bad, "http://x/a.jpg", 1000));
        bad.put("http://x/a.jpg", 5000L);
        assertTrue(Today.stillBad(bad, "http://x/a.jpg", 4999));
        assertFalse(Today.stillBad(bad, "http://x/a.jpg", 5000));
        assertFalse("forgotten once its time is up", bad.containsKey("http://x/a.jpg"));
    }

    @Test
    public void seriesRowNeedsAnotherTitle() {
        List<String[]> one = new ArrayList<>();
        one.add(new String[]{"Dune", "2021", "", "tm1"});
        assertFalse(Today.hasOther(one, "tm1"));
        one.add(new String[]{"Dune: Part Two", "2024", "", "tm2"});
        assertTrue(Today.hasOther(one, "tm1"));
    }

    // ---- memory ------------------------------------------------------------------------------------------

    @Test
    public void picturesAreReadAtTheirDrawnSize() {
        // A 640 px still for a 328 px card: halving would go below it, so it is scaled to 328.
        assertArrayEquals(new int[]{1, 640, 328}, IptvStore.decodeSize(640, 328));
        // For a 320 px place it is simply halved.
        assertArrayEquals(new int[]{2, 0, 0}, IptvStore.decodeSize(640, 320));
        // A 1280 px picture for 300 px: halved twice to 320, near enough.
        assertArrayEquals(new int[]{4, 0, 0}, IptvStore.decodeSize(1280, 300));
        // A 640 px still for a 400 px place (the old size): not halved, scaled 640 to 400.
        assertArrayEquals(new int[]{1, 640, 400}, IptvStore.decodeSize(640, 400));
        // Smaller than wanted: read as it is.
        assertArrayEquals(new int[]{1, 0, 0}, IptvStore.decodeSize(185, 240));
        assertArrayEquals(new int[]{1, 0, 0}, IptvStore.decodeSize(0, 240));
    }

    @Test
    public void pictureJobsWaitingAreCappedNewestFirst() {
        java.util.concurrent.LinkedBlockingDeque<Runnable> q = IptvStore.newestFirst(3);
        Runnable[] jobs = new Runnable[5];
        for (int i = 0; i < 5; i++) {
            jobs[i] = () -> { };
            assertTrue(q.offer(jobs[i]));
        }
        assertEquals(3, q.size());
        assertTrue("the newest is served first", q.poll() == jobs[4]);
        assertTrue(q.poll() == jobs[3]);
        assertTrue("the oldest went", q.poll() == jobs[2]);
    }

    // ---- series: names -------------------------------------------------------------------------------------

    @Test
    public void reReleasesAndEditionsAreTheFilmItself() {
        assertEquals("Avengers Endgame", Franchise.stripEdition("Avengers Endgame: Encore"));
        assertEquals("The Lord of the Rings: The Two Towers", Franchise.stripEdition("The Lord of the Rings: The Two Towers (Extended Edition)"));
        assertEquals("Dune", Franchise.stripEdition("Dune (IMAX)"));
        assertEquals("Blade Runner", Franchise.stripEdition("Blade Runner - Director's Cut"));
        assertEquals("Encore", Franchise.stripEdition("Encore"));                 // a film called that keeps its name
        assertEquals("Inception", Franchise.stripEdition("Inception"));
    }

    @Test
    public void baseTitleDropsTheSequelMarkOnly() {
        assertEquals("Iron Man", Franchise.baseTitle("Iron Man 2"));
        assertEquals("John Wick", Franchise.baseTitle("John Wick: Chapter 4"));
        assertEquals("Dune", Franchise.baseTitle("Dune: Part Two"));
        assertEquals("Rocky", Franchise.baseTitle("Rocky III"));
        assertEquals("Kiev", Franchise.baseTitle("Kiev"));                        // a word ending in "v" is not a sequel
        assertEquals("Inception: The Cobol Job", Franchise.baseTitle("Inception: The Cobol Job"));
    }

    @Test
    public void theCatalogueMakesASeriesOnlyFromSequelsOfTheSameKind() {
        List<String[]> found = Arrays.asList(new String[]{"Iron Man 3", "2013", "", "tm3"}, new String[]{"Iron Man", "2008", "", "tm1"},
                new String[]{"Iron Man 2", "2010", "", "tm2"}, new String[]{"The Invincible Iron Man", "2007", "", "tm9"},
                new String[]{"Iron Man", "1994", "", "ts1"});
        List<String[]> same = Franchise.sameBase("Iron Man", false, found);
        assertEquals(3, same.size());
        assertEquals("tm1", same.get(0)[3]);                  // oldest first
        assertEquals("tm3", same.get(2)[3]);
        // Two films of one name (a remake) are not a series.
        List<String[]> remakes = Arrays.asList(new String[]{"The Lion King", "1994", "", "tm1"}, new String[]{"The Lion King", "2019", "", "tm2"});
        assertTrue(Franchise.sameBase("The Lion King", false, remakes).isEmpty());
    }

    @Test
    public void namedLikeAndWholeWords() {
        assertTrue(Franchise.namedLike("Spider-Man", Franchise.plain("Spider-Man: No Way Home")));
        assertTrue(Franchise.namedLike("The Dark Knight trilogy", Franchise.plain("The Dark Knight")));
        assertFalse(Franchise.namedLike("The Amazing Spider-Man", Franchise.plain("Spider-Man: No Way Home")));
        assertTrue(Franchise.hasWords("James Bond", "Bond"));
        assertFalse(Franchise.hasWords("James Bond", "M"));
    }

    // ---- series: what Wikidata said (answers as fetched on 28 Nov) -----------------------------------------

    @Test
    public void avengersEndgameIsInAvengersAndAlsoTheMcu() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "studio," + E + "Q367466,Marvel Studios,0\r\n"
                + "series," + E + "Q642878,Marvel Cinematic Universe,48\r\nseries," + E + "Q20021634,Avengers,6\r\n"
                + "series," + E + "Q51963836,Marvel Cinematic Universe Phase Three,12\r\nseries," + E + "Q63405798,The Infinity Saga,22\r\n"), "Avengers: Endgame");
        assertEquals("Avengers", l.row()[2]);
        assertEquals("Marvel Cinematic Universe", l.also()[2]);
        assertEquals("Universe", Franchise.word(l.also()));
    }

    @Test
    public void aFamousSeriesOfAboutTheSameSizeIsTheRow() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "series," + E + "Q2484680,James Bond,28\r\nseries," + E + "Q26451486,Eon James Bond series,25\r\n"
                + "based," + E + "Q844,James Bond,12\r\ncharacter," + E + "Q120109031,James Bond,4\r\n"), "Skyfall");
        assertEquals("James Bond", l.row()[2]);
        assertNull("Eon's series is not clearly bigger", l.also());
        assertNull("the character says nothing the series does not", l.extra);
    }

    @Test
    public void theDarkKnightTrilogyThenBatman() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "next," + E + "Q166262,Batman Begins,1\r\nnext," + E + "Q189330,The Dark Knight Rises,1\r\n"
                + "series," + E + "Q2111133,Batman in film,40\r\nseries," + E + "Q12859908,The Dark Knight trilogy,3\r\n"), "The Dark Knight");
        assertEquals("Q12859908", l.row()[1]);
        assertEquals("Q2111133", l.also()[1]);
    }

    @Test
    public void aTvFranchiseIsTheRowAndSequelsMakeOneWhenThereIsNoSeries() {
        Franchise.Links bb = Franchise.links(Franchise.csv("p,s,name,n\r\nuniverse," + E + "Q113461786,Breaking Bad,4\r\n"), "Breaking Bad");
        assertEquals("Breaking Bad", bb.row()[2]);
        assertEquals("Universe", Franchise.word(bb.row()));
        Franchise.Links chain = Franchise.links(Franchise.csv("p,s,name,n\r\nnext," + E + "Q20228663,The Office,1\r\n"), "The Office");
        assertEquals("chain:Q20228663", chain.row()[1]);
        Franchise.Links none = Franchise.links(Franchise.csv("p,s,name,n\r\nstudio," + E + "Q984047,Syncopy,0\r\n"), "Inception");
        assertNull(none.row());
    }

    @Test
    public void ensembleCharactersAreLeftOut() {
        Franchise.Links l = Franchise.links(Franchise.csv("p,s,name,n\r\n"
                + "series," + E + "Q2484680,James Bond,28\r\ncharacter," + E + "Q246154,M,11\r\ncharacter," + E + "Q1779543,Felix Leiter,5\r\n"
                + "character," + E + "Q120109031,James Bond,4\r\nbased," + E + "Q1047711,Casino Royale,3\r\n"), "Casino Royale");
        assertEquals("James Bond", l.row()[2]);
        assertNull(l.extra);
        // With nothing else, a lead character makes the row.
        Franchise.Links b = Franchise.links(Franchise.csv("p,s,name,n\r\ncharacter," + E + "Q2695156,Batman,51\r\n"), "The Batman");
        assertEquals("char:Q2695156", b.row()[1]);
    }

    @Test
    public void membersAreGroupedByTheirOwnSubSeries() {
        String answer = "m,imdb,name,date,groups\r\n"
                + E + "Q1,tt1,Batman,1989-06-23,Burton/Schumacher Batman films|Batman in film\r\n"
                + E + "Q2,tt2,Batman Returns,1992-06-19,Burton/Schumacher Batman films\r\n"
                + E + "Q3,tt3,Batman Begins,2005-06-15,The Dark Knight trilogy\r\n"
                + E + "Q4,tt4,The Dark Knight,2008-07-18,The Dark Knight trilogy\r\n"
                + E + "Q5,tt5,The Batman,2022-03-04,\r\n"
                + E + "Q6,tt6,Batman: Year One,2011-10-18,DC Universe Animated Original Movies\r\n";
        List<String[]> m = Franchise.members(Franchise.csv(answer), false);
        assertEquals("Burton/Schumacher Batman films", m.get(0)[3]);
        assertEquals("The Dark Knight trilogy", m.get(2)[3]);
        assertEquals("", m.get(4)[3]);
        assertEquals("a group of one is no group", "", m.get(5)[3]);
        // As list items (eighth field the group), with the trilogy shown first as "This series".
        List<String[]> titles = new ArrayList<>();
        for (String[] x : m) titles.add(new String[]{x[1], x[2].substring(0, 4), "", "tm" + x[0], "US", "", "", x[3]});
        List<String[]> lead = Arrays.asList(titles.get(2), titles.get(3));
        List<Object[]> parts = Franchise.sections(titles, new String[]{"series", "Q12859908", "The Dark Knight Trilogy"}, lead, "Other films and series");
        assertEquals(3, parts.size());
        assertTrue(((String) parts.get(0)[0]).startsWith("This series"));
        assertEquals("Burton/Schumacher Batman films", parts.get(1)[0]);
        assertEquals("Other films and series", parts.get(2)[0]);
        assertEquals(2, ((List<?>) parts.get(2)[1]).size());
    }

    @Test
    public void aSecondRowOnlyBesideAShortSeries() {
        assertTrue(Today.wideWanted(null));
        List<String[]> three = Arrays.asList(new String[]{"a", "", "", "tm1"}, new String[]{"b", "", "", "tm2"}, new String[]{"c", "", "", "tm3"});
        assertTrue(Today.wideWanted(three));
        List<String[]> four = new ArrayList<>(three);
        four.add(new String[]{"d", "", "", "tm4"});
        assertFalse(Today.wideWanted(four));
        assertEquals("In this series", Today.rowWords(new String[]{"series", "Q1", "Dune", "3", "Series"}, three));
        List<String[]> mixed = Arrays.asList(new String[]{"Breaking Bad", "", "", "ts4"}, new String[]{"El Camino", "", "", "tm9"});
        assertEquals("In this universe", Today.rowWords(new String[]{"series", "Q1", "Breaking Bad", "4", "Series"}, mixed));
    }

    @Test
    public void seasonsAndEpisodesInWords() {
        assertEquals("5 seasons   ·   62 episodes", Charts.seasonWords(5, 62));
        assertEquals("1 season", Charts.seasonWords(1, 0));
        assertEquals("8 episodes", Charts.seasonWords(0, 8));
        assertEquals("", Charts.seasonWords(0, 0));
    }

    @Test
    public void aSequelLineKeepsOnlyItsOwnTitles() {
        List<String[]> got = Arrays.asList(new String[]{"Ishqiya", "2010", "", "tm1"}, new String[]{"Drishyam", "2015", "", "tm2"},
                new String[]{"Drishyam 2", "2022", "", "tm3"});
        List<String[]> line = Franchise.sameLine("Drishyam", got);
        assertEquals(2, line.size());
        assertEquals("tm2", line.get(0)[3]);
    }

    // ---- the title's actions -------------------------------------------------------------------------------

    @Test
    public void buttonsSayWhatOkWillDo() {
        assertEquals("Add to watchlist", Today.markLabel(Library.WATCHLIST, false));
        assertEquals("Remove from watchlist", Today.markLabel(Library.WATCHLIST, true));
        assertEquals("Like", Today.markLabel(Library.LIKED, false));
        assertEquals("Unlike", Today.markLabel(Library.LIKED, true));
        assertEquals("Dislike", Today.markLabel(Library.DISLIKED, false));
        assertEquals("Undo dislike", Today.markLabel(Library.DISLIKED, true));
        assertEquals("Mark watched", Today.markLabel(Library.WATCHED, false));
        assertEquals("Mark unwatched", Today.markLabel(Library.WATCHED, true));
    }

    @Test
    public void noticesSayWhatHappenedIncludingTheWatchedMark() {
        int liked = Library.marked(0, Library.LIKED);
        assertEquals("Liked  ·  marked watched", Today.markNotice(Library.LIKED, 0, liked));
        assertEquals("Unliked", Today.markNotice(Library.LIKED, liked, Library.marked(liked, Library.LIKED)));
        assertTrue("unliking keeps it watched", (Library.marked(liked, Library.LIKED) & Library.WATCHED) != 0);
        assertEquals("Liked", Today.markNotice(Library.LIKED, Library.WATCHED, Library.marked(Library.WATCHED, Library.LIKED)));
        int disliked = Library.marked(liked, Library.DISLIKED);
        assertEquals("Disliked  ·  like taken away", Today.markNotice(Library.DISLIKED, liked, disliked));
        assertEquals("Added to your watchlist", Today.markNotice(Library.WATCHLIST, 0, Library.WATCHLIST));
        assertEquals("Removed from your watchlist", Today.markNotice(Library.WATCHLIST, Library.WATCHLIST, 0));
        assertEquals("Marked unwatched", Today.markNotice(Library.WATCHED, Library.WATCHED, 0));
    }

    @Test
    public void onAListPageItsOwnRemoveComesFirst() {
        assertEquals(Arrays.asList(Library.WATCHLIST, Library.LIKED, Library.DISLIKED, Library.WATCHED), Today.markOrder(0));
        assertEquals(Arrays.asList(Library.LIKED, Library.WATCHLIST, Library.DISLIKED, Library.WATCHED), Today.markOrder(Library.LIKED));
        int flags = Library.LIKED | Library.WATCHED;
        assertEquals("Remove from Liked", Today.quickWords(Library.LIKED, flags, Library.LIKED));
        assertEquals("Mark unwatched", Today.quickWords(Library.WATCHED, flags, Library.LIKED));
        assertEquals("Add to watchlist", Today.quickWords(Library.WATCHLIST, flags, Library.LIKED));
        assertEquals("Remove from Disliked", Today.quickWords(Library.DISLIKED, Library.DISLIKED, Library.DISLIKED));
    }
}
