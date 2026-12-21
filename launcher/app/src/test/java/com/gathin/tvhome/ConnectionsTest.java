package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Connections between titles (28 Nov): reading Wikidata's answers, choosing at most one capsule of each kind and
 * wording it, filtering out what is too broad (countries, centuries, themes on a title's page, a crime series
 * sharing guest actors), the order of lists, and the viewer's threads. The answers in test resources
 * `connections/` are real ones, asked with curl on 28 Nov 2026 with the very questions Connections builds.
 */
public class ConnectionsTest {

    private static List<String[]> recorded(String name) throws Exception {
        try (InputStream in = ConnectionsTest.class.getResourceAsStream("/connections/" + name + ".csv")) {
            assertNotNull("missing sample " + name, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return Franchise.csv(new String(out.toByteArray(), "UTF-8"));
        }
    }

    private static Connections.Facts facts(String imdb) throws Exception {
        return Connections.facts(recorded("facts_" + imdb), imdb);
    }

    private static String label(Connections.Facts f, String kind) {
        Connections.Connection c = f.of(kind);
        return c == null ? null : c.label;
    }

    private static List<String> ids(List<String[]> titles) {
        List<String> out = new ArrayList<>();
        for (String[] t : titles) out.add(t[0]);
        return out;
    }

    private static List<String> kinds(Connections.Facts f) {
        List<String> out = new ArrayList<>();
        for (Connections.Connection c : f.all) out.add(c.kind);
        return out;
    }

    // ---- the twelve titles -----------------------------------------------------------------------------------

    @Test
    public void oldboyIsTheOriginalOfItsRemakes() throws Exception {
        Connections.Facts f = facts("tt0364569");
        assertEquals("Remade as: Oldboy (2013)", label(f, Connections.REMAKE));
        assertEquals("remakes:tt0364569", f.of(Connections.REMAKE).key);
        assertEquals(Arrays.asList("tt0364569", "tt0488906", "tt1321511"), ids(f.remakes));   // 2003, Zinda 2006, 2013
        assertEquals("tt0364569", f.original);
        // The manga's only other adaptation is the 2013 remake, already in the remakes: no "Same source".
        assertNull(f.of(Connections.SOURCE));
        // Set in South Korea: a country, too broad. Its subjects (revenge, solitude) are themes, not events.
        assertNull(f.of(Connections.SETTING));
        assertNull(f.of(Connections.SUBJECT));
        assertEquals(Arrays.asList("tt0310775", "tt0451094"), ids(f.faces));                  // the Vengeance films
        assertEquals("From the writer of Snowpiercer", label(f, Connections.CREATOR));
    }

    @Test
    public void theDepartedIsBasedOnInfernalAffairsAndWonBestPicture() throws Exception {
        Connections.Facts f = facts("tt0407887");
        assertEquals("Based on: Infernal Affairs (2002)", label(f, Connections.REMAKE));
        assertEquals("tt0338564", f.original);
        assertEquals("tt0338564", f.remakes.get(0)[0]);
        assertTrue(ids(f.remakes).contains("tt1880412"));       // City of Damnation, another remake of Infernal Affairs
        assertEquals("Also won: Best Picture", label(f, Connections.AWARD));
        assertEquals("won:Q102427", f.of(Connections.AWARD).key);
        assertEquals("Set in: Boston", label(f, Connections.SETTING));
    }

    @Test
    public void theOfficeIsARemakeOfTheBritishOneAndHasItsSiblings() throws Exception {
        Connections.Facts f = facts("tt0386676");
        assertEquals("Remake of: The Office (2001)", label(f, Connections.REMAKE));
        assertEquals("tt0290978", f.original);
        List<String> r = ids(f.remakes);
        assertEquals("tt0290978", r.get(0));
        assertTrue(r.contains("tt0428167") && r.contains("tt0463261"));    // Stromberg, Le Bureau
        assertEquals("tt6549206", r.get(r.size() - 1));                     // Konttori has no date: last
        assertNull(f.of(Connections.SETTING));                              // Scranton: no other title is set there
        assertTrue(ids(f.faces).contains("tt0405422"));                     // The 40-Year-Old Virgin
        assertFalse(ids(f.faces).contains("tt2359466"));                    // one of its own episodes is never a title
    }

    @Test
    public void duneSharesItsNovelAndItsPlanetsAreNotASetting() throws Exception {
        Connections.Facts f = facts("tt1160419");
        assertEquals("Same source: Dune (novel)", label(f, Connections.SOURCE));
        assertEquals("s:Q190192", f.of(Connections.SOURCE).key);
        assertNull(f.of(Connections.REMAKE));
        assertNull(f.of(Connections.SETTING));                                    // Arrakis is a fictional planet
        assertEquals("w:Q548823", f.of(Connections.CREATOR).key);                 // Villeneuve wrote and directed it
        assertEquals("From the writer of Dune: Part Two", label(f, Connections.CREATOR));
        assertEquals("Written by Eric Roth", label(f, Connections.WRITER));
    }

    @Test
    public void littleWomenSharesItsNovelAndIsSetInThe1860s() throws Exception {
        Connections.Facts f = facts("tt3281548");
        assertEquals("Same source: Little Women (novel)", label(f, Connections.SOURCE));
        // Paris (two thousand titles) and the 1860s (nineteen): the more specific wins; Concord has no others.
        assertEquals("Set in: the 1860s", label(f, Connections.SETTING));
        assertEquals("at:Q39844", f.of(Connections.SETTING).key);
    }

    @Test
    public void breakingBadIsFromTheCreatorOfBetterCallSaul() throws Exception {
        Connections.Facts f = facts("tt0903747");
        assertEquals("From the creator of Better Call Saul", label(f, Connections.CREATOR));
        assertEquals("c:Q4500", f.of(Connections.CREATOR).key);
        // Better Call Saul and El Camino are its spin-offs, not remakes: the Colombian remake is.
        assertEquals("Remade as: Metástasis (2014)", label(f, Connections.REMAKE));
        assertEquals("tt0903747", f.original);
        assertEquals(Arrays.asList("tt0903747", "tt3190448"), ids(f.remakes));
        assertEquals(Arrays.asList("tt3032476", "tt9243946"), ids(f.spinoffs));
        assertEquals(Arrays.asList("tt3190448"), ids(f.versions));                 // in Spanish
        assertEquals("Set in: Albuquerque", label(f, Connections.SETTING));     // a city before New Mexico
        assertEquals("Also won: Emmy, Best Drama Series", label(f, Connections.AWARD));
        List<String> faces = ids(f.faces);
        assertTrue(faces.contains("tt9243946"));                                  // El Camino
        assertFalse(faces.contains("tt0247082"));                                 // CSI only shares guest actors
        assertFalse(faces.contains("tt0452046"));                                 // Criminal Minds too
        assertFalse(faces.contains("tt2301467"));                                 // an episode
    }

    @Test
    public void drishyamsRemakesInOtherLanguagesAreItsOtherVersions() throws Exception {
        Connections.Facts f = facts("tt3417422");                                // Drishyam (2013), in Malayalam
        assertEquals("Remade as: Drishyam (2015)", label(f, Connections.REMAKE));  // the Hindi one, of the same name
        assertEquals("tt3417422", f.original);
        assertTrue(ids(f.versions).containsAll(Arrays.asList("tt4429128", "tt4430212")));   // Papanasam (Tamil), Hindi
        assertFalse(ids(f.versions).contains("tt3417422"));
    }

    @Test
    public void betterCallSaulIsNotARemakeOfBreakingBad() throws Exception {
        Connections.Facts f = facts("tt3032476");
        assertNull(f.of(Connections.REMAKE));                                     // what it was spun off from is not its original
        assertTrue(f.remakes.isEmpty());
        assertEquals(Arrays.asList("tt20516438"), ids(f.spinoffs));               // Slippin' Jimmy
    }

    @Test
    public void languagesAreCompared() {
        assertTrue(Connections.otherLanguage("Q36236", "Q1568"));
        assertFalse(Connections.otherLanguage("Q7976", "Q1860"));                 // American English is English
        assertFalse(Connections.otherLanguage("Q1860 Q1568", "Q1568"));
        assertFalse(Connections.otherLanguage("", "Q1568"));                      // not known: not called another
    }

    @Test
    public void hillHouseSharesItsNovelAndItsCreator() throws Exception {
        Connections.Facts f = facts("tt6763664");
        assertEquals("Same source: The Haunting of Hill House (novel)", label(f, Connections.SOURCE));
        assertEquals("c:Q19668417", f.of(Connections.CREATOR).key);
        assertTrue(ids(f.faces).contains("tt10970552"));                          // The Haunting of Bly Manor
    }

    @Test
    public void peakyBlindersIsSetInTheInterwarYears() throws Exception {
        Connections.Facts f = facts("tt2442560");
        assertEquals("Set in: the interwar period", label(f, Connections.SETTING));
        assertEquals("c:Q1337354", f.of(Connections.CREATOR).key);
        assertNull(f.of(Connections.SUBJECT));                                    // the gang itself: no other title
        assertNull(f.of(Connections.COMPOSER));                                   // PJ Harvey scored one other
    }

    @Test
    public void apollo13IsAboutTheApolloProgramAndSetInHouston() throws Exception {
        Connections.Facts f = facts("tt0112384");
        assertEquals("About: Apollo program", label(f, Connections.SUBJECT));    // what the mission is part of
        assertEquals("about:Q46611", f.of(Connections.SUBJECT).key);
        assertEquals("Set in: Houston", label(f, Connections.SETTING));          // a city before Texas or Florida
        List<String> faces = ids(f.faces);
        assertTrue(faces.contains("tt0870111"));                                  // Frost/Nixon
        assertFalse(faces.contains("tt0112022"));                                 // JAG
        assertEquals(10, faces.size());
    }

    @Test
    public void oppenheimerIsSetIn1940sWashington() throws Exception {
        Connections.Facts f = facts("tt15398776");
        assertEquals("Set in: 1940s Washington, D.C.", label(f, Connections.SETTING));
        assertEquals("inat:Q61:Q36561", f.of(Connections.SETTING).key);
        assertEquals("About: Manhattan Project", label(f, Connections.SUBJECT));
        assertEquals("Also won: Best Picture", label(f, Connections.AWARD));     // before the BAFTA and Golden Globe
        assertEquals("w:Q25191", f.of(Connections.CREATOR).key);
        // Four capsules at most, the most telling first.
        assertEquals(Arrays.asList(Connections.CREATOR, Connections.SUBJECT, Connections.SETTING, Connections.AWARD), kinds(topOf(f)));
    }

    private static Connections.Facts topOf(Connections.Facts f) {
        Connections.Facts t = new Connections.Facts();
        t.all.addAll(f.top());
        return t;
    }

    @Test
    public void parasiteWonBestPictureAndIsSetInNoSpecificPlace() throws Exception {
        Connections.Facts f = facts("tt6751668");
        assertEquals("Also won: Best Picture", label(f, Connections.AWARD));     // the Palme d'Or comes after
        assertNull(f.of(Connections.SETTING));
        assertNull(f.of(Connections.FACES));
        assertEquals("w:Q495980", f.of(Connections.CREATOR).key);                 // Bong Joon-ho
    }

    @Test
    public void theGrandBudapestHotelSharesItsFacesWithWesAndersonsFilms() throws Exception {
        Connections.Facts f = facts("tt2278388");
        assertEquals("From the writer of Fantastic Mr. Fox", label(f, Connections.CREATOR));
        assertEquals("Written by Stefan Zweig", label(f, Connections.WRITER));
        List<String> faces = ids(f.faces);
        assertTrue(faces.containsAll(Arrays.asList("tt1748122", "tt8847712", "tt0838221")));   // Moonrise, French Dispatch, Darjeeling
        assertFalse(faces.contains("tt1442462"));                                                // The Good Wife
        assertNull(f.of(Connections.SETTING));                                                   // only three in the Carpathians
    }

    @Test
    public void listsComeInReleaseOrder() throws Exception {
        for (String imdb : new String[]{"tt0386676", "tt0903747", "tt2278388", "tt0112384"}) {
            Connections.Facts f = facts(imdb);
            for (List<String[]> list : Arrays.asList(f.remakes, f.faces))
                for (int i = 1; i < list.size(); i++) {
                    String a = list.get(i - 1)[2], b = list.get(i)[2];
                    assertTrue(imdb, b.isEmpty() || (!a.isEmpty() && a.compareTo(b) <= 0));
                }
        }
    }

    // ---- threads -------------------------------------------------------------------------------------------

    @Test
    public void threadsAreWhatThreeLikedTitlesShare() throws Exception {
        List<Connections.Connection> t = Connections.threads(recorded("threads"));
        List<String> labels = new ArrayList<>();
        for (Connections.Connection c : t) labels.add(c.label);
        assertEquals(Arrays.asList("You keep watching: Christopher Nolan", "You keep watching: stories set in Los Angeles",
                "You keep watching: Park Chan-wook", "You keep watching: revenge stories"), labels);
        assertEquals("w:Q25191", t.get(0).key);
        assertEquals(Connections.THREAD, t.get(0).kind);
    }

    @Test
    public void threadsLeaveOutCountriesAndCenturies() {
        String e = "http://www.wikidata.org/entity/";
        List<String[]> rows = Franchise.csv("k,v,name,n\r\nplace," + e + "Q30,United States,9\r\nperiod," + e + "Q6927,20th century,5\r\n"
                + "period," + e + "Q36561,1940s,4\r\nperiod," + e + "Q362,World War II,3\r\nsubject," + e + "Q46611,Apollo program,3\r\n"
                + "source," + e + "Q190192,Dune,3\r\ncreator," + e + "Q1,Someone,2\r\n"
                + "class," + e + "Q30,country\r\nclass," + e + "Q30,sovereign state\r\nclass," + e + "Q6927,century\r\n"
                + "class," + e + "Q36561,decade\r\nclass," + e + "Q362,world war\r\nclass," + e + "Q362,historical period\r\n");
        List<String> labels = new ArrayList<>();
        for (Connections.Connection c : Connections.threads(rows)) labels.add(c.label);
        assertEquals(Arrays.asList("You keep watching: stories set in the 1940s", "You keep watching: stories about Apollo program",
                "You keep watching: Dune adaptations", "You keep watching: stories set during World War II"), labels);
    }

    // ---- small pieces ----------------------------------------------------------------------------------------

    @Test
    public void placesMustBeACityOrRegion() {
        assertTrue(Connections.placeOk(Arrays.asList("city in the United States", "big city")));
        assertTrue(Connections.placeOk(Collections.singletonList("U.S. state")));
        assertTrue(Connections.placeOk(Arrays.asList("ceremonial county of England", "metropolitan county")));
        assertFalse(Connections.placeOk(Arrays.asList("country", "sovereign state")));
        assertFalse(Connections.placeOk(Collections.singletonList("inner planet of the Solar System")));
        assertFalse(Connections.placeOk(Collections.singletonList("fictional desert planet")));
        assertFalse(Connections.placeOk(Arrays.asList("continent", "part of the world")));
        assertFalse(Connections.placeOk(Collections.singletonList("public research university")));
        assertFalse(Connections.placeOk(null));
        assertTrue(Connections.isCity(Arrays.asList("megacity", "national capital")));
        assertFalse(Connections.isCity(Collections.singletonList("U.S. state")));
    }

    @Test
    public void periodsMustBeADecadeOrAnEra() {
        assertTrue(Connections.periodOk(Collections.singletonList("decade")));
        assertTrue(Connections.periodOk(Collections.singletonList("historical period")));
        assertTrue(Connections.periodOk(Arrays.asList("world war", "historical period")));
        assertFalse(Connections.periodOk(Collections.singletonList("century")));
        assertFalse(Connections.periodOk(null));
    }

    @Test
    public void aSourceIsCalledWhatItIs() {
        assertEquals("novel", Connections.form(Arrays.asList("literary work", "novel")));
        assertEquals("graphic novel", Connections.form(Collections.singletonList("graphic novel")));
        assertEquals("manga", Connections.form(Collections.singletonList("manga series")));
        assertEquals("play", Connections.form(Collections.singletonList("play")));
        assertEquals("book", Connections.form(Collections.singletonList("literary work")));
        assertEquals("book", Connections.form(Collections.singletonList("display")));      // whole words only
        assertEquals("book", Connections.form(null));
    }

    @Test
    public void settingsAreWorded() {
        assertEquals("1920s Chicago", Connections.setting("Chicago", "1920s", Collections.singletonList("decade")));
        assertEquals("London in the interwar period", Connections.setting("London", "interwar period", Collections.singletonList("historical period")));
        assertEquals("Berlin during World War II", Connections.setting("Berlin", "World War II", Collections.singletonList("world war")));
        assertEquals("the 1860s", Connections.setting(null, "1860s", Collections.singletonList("decade")));
        assertEquals("World War II", Connections.setting(null, "World War II", Collections.singletonList("world war")));
        assertEquals("Paris", Connections.setting("Paris", "", null));
    }

    @Test
    public void namesCarryTheirYear() {
        assertEquals("Oldboy (2003)", Connections.named("Oldboy", "2003-11-21T00:00:00Z"));
        assertEquals("Konttori", Connections.named("Konttori", ""));
        assertEquals("", Connections.year(null));
    }

    @Test
    public void facesAreAlikeForTheSizeOfBothCasts() {
        double close = Connections.facesScore(10, 48, 15), crimeSeries = Connections.facesScore(8, 60, 421);
        assertTrue(close > 0.3);
        assertTrue(crimeSeries < 0.08);
        assertEquals(0, Connections.facesScore(3, 0, 0), 0);
        assertEquals(Connections.facesScore(3, 0, 9), Connections.facesScore(3, 9, 9), 1e-9);  // no cast here: the other's
    }

    @Test
    public void aListsTitlesKeepTheirTmdbIdInReleaseOrder() throws Exception {
        List<String[]> w = Connections.wanted(recorded("m_s_Q523076"));
        assertEquals(14, w.size());
        assertEquals("tt0219883", w.get(0)[0]);                  // 1917, the first Little Women
        assertEquals("tt3281548", w.get(w.size() - 1)[0]);       // 2019
        assertEquals("331482", w.get(w.size() - 1)[3]);
        assertEquals("", w.get(4)[3]);                           // 1950, no TMDB id
        List<String[]> apollo = Connections.wanted(recorded("m_about_Q46611"));
        assertTrue(ids(apollo).contains("tt1213641"));           // First Man is about Apollo 11, part of the programme
    }

    @Test
    public void theOriginalIsMarkedWhenItCameFirst() {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"The Office", "2001", "", "ts1", "GB", "8.5", "TV-MA"});
        rows.add(new String[]{"The Office", "2005", "", "ts2", "US", "9.0", "TV-14"});
        List<String[]> marked = Connections.markOriginal(rows, "2001");
        assertTrue(Connections.isOriginal(marked.get(0)));
        assertFalse(Connections.isOriginal(marked.get(1)));
        assertEquals(8, marked.get(1).length);
        assertEquals("TV-14", marked.get(1)[6]);
        // The British one is not in the catalogue: the American one is not called the original.
        assertFalse(Connections.isOriginal(Connections.markOriginal(rows.subList(1, 2), "2001").get(0)));
        assertFalse(Connections.isOriginal(Connections.markOriginal(rows, "").get(0)));
    }

    @Test
    public void questionsHoldOnlyWikidataIds() {
        String q = Connections.factsQuery("tt0364569");
        assertTrue(q.contains("\"tt0364569\""));
        for (String[] a : Connections.AWARDS) assertTrue(q.contains("wd:" + a[0]));
        assertTrue(Connections.membersQuery("c:Q4500").contains("?m wdt:P170 wd:Q4500."));
        assertTrue(Connections.membersQuery("inat:Q61:Q36561").contains("wdt:P840 wd:Q61; wdt:P2408 wd:Q36561."));
        assertTrue(Connections.membersQuery("about:Q46611").contains("wd:Q46611 ^wdt:P921"));
        assertNull(Connections.membersQuery("remakes:tt0364569"));          // matched from the title's facts instead
        assertNull(Connections.membersQuery("faces:tt0364569"));
        assertNull(Connections.membersQuery("c:Q1. } DELETE {"));
        assertNull(Connections.membersQuery("won:Q12345"));                  // not one of the major awards
        assertNull(Connections.membersQuery("inat:Q61"));
        assertNull(Connections.membersQuery(null));
        String t = Connections.threadsQuery(Arrays.asList("tt0364569", "x\" } DROP", "tt0407887"));
        assertTrue(t.contains("\"tt0364569\" \"tt0407887\""));
        assertFalse(t.contains("DROP"));
    }
}
