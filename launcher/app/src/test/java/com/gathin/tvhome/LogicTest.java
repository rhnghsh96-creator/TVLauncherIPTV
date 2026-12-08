package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks of the launcher's pure logic: they run on the computer, with no TV. `./gradlew testDebugUnitTest` */
public class LogicTest {

    private static String[] title(String name, String id) {
        return new String[]{name, "2020", "90", id, "US", "7.5"};
    }

    @Test
    public void watchlistCodeRoundTrips() {
        List<String[]> list = Arrays.asList(title("A", "tm92641"), title("B", "ts20233"), title("C", "tm1"));
        String code = Taste.code(list, 40);
        assertTrue(code.startsWith("WN1-"));
        assertEquals(Arrays.asList("tm92641", "ts20233", "tm1"), Taste.decode(code));
    }

    @Test
    public void watchlistCodeForgivesTypingAndRejectsRubbish() {
        String code = Taste.code(Arrays.asList(title("A", "tm92641"), title("B", "ts20233")), 40);
        assertEquals(Taste.decode(code), Taste.decode("  " + code.toLowerCase().replace("-", " - ") + " . "));
        assertTrue(Taste.decode("hello").isEmpty());
        assertTrue(Taste.decode("").isEmpty());
        assertTrue(Taste.decode("WN1-").isEmpty());
    }

    @Test
    public void watchlistCodeCarriesAtMostForty() {
        List<String[]> many = new ArrayList<>();
        for (int i = 1; i <= 70; i++) many.add(title("T" + i, "tm" + (1000 + i)));
        assertEquals(40, Taste.decode(Taste.code(many, 40)).size());
    }

    @Test
    public void shareTextFitsACodeAPhoneCanRead() {
        List<String[]> many = new ArrayList<>();
        for (int i = 1; i <= 60; i++) many.add(title("A fairly long film title number " + i, "tm" + (5000 + i)));
        String text = Taste.shareText("Someone", many);
        assertTrue(text.getBytes(StandardCharsets.UTF_8).length <= 900);
        assertTrue(text.contains("WN1-"));
        Qr qr = Qr.encode(text.getBytes(StandardCharsets.UTF_8), -1);
        assertNotNull(qr);
        assertTrue("small enough to scan from a TV", qr.version <= 21);
    }

    @Test
    public void joinReadsLikeASentence() {
        assertEquals("Drama", Taste.join(Arrays.asList("Drama")));
        assertEquals("Drama and Crime", Taste.join(Arrays.asList("Drama", "Crime")));
        assertEquals("Drama, Crime and War", Taste.join(Arrays.asList("Drama", "Crime", "War")));
    }

    @Test
    public void qrSizesAndStructure() {
        assertEquals(17, Qr.capacity(1));
        assertEquals(858, Qr.capacity(20));
        assertEquals(2953, Qr.capacity(40));
        assertNull(Qr.encode(new byte[2954], 0));
        Qr q = Qr.encode("hello".getBytes(StandardCharsets.UTF_8), 0);
        assertEquals(1, q.version);
        assertEquals(21, q.size);
        // The three finder patterns: a dark 3x3 core inside a light ring inside a dark ring.
        int[][] corners = {{3, 3}, {q.size - 4, 3}, {3, q.size - 4}};
        for (int[] c : corners) {
            assertTrue(q.dark[c[1]][c[0]]);
            assertTrue(!q.dark[c[1]][c[0] + 2] && !q.dark[c[1] + 2][c[0]]);
            assertTrue(q.dark[c[1]][c[0] + 3] && q.dark[c[1] + 3][c[0]]);
        }
        // A known code: "hello", lowest correction, mask 0. The middle row, as the reference library draws it.
        StringBuilder row = new StringBuilder();
        for (boolean m : q.dark[10]) row.append(m ? '1' : '0');
        assertEquals(REFERENCE_ROW_10, row.toString());
    }

    @Test
    public void providerNamesAreCleaned() {
        assertEquals("Alien: Romulus", Xtream.clean("Alien: Romulus (2024) (Tamil) (CAM)"));
        assertEquals("2024", Xtream.yearIn("Alien: Romulus (2024) (Tamil) (CAM)"));
        assertEquals("Mad Max: Fury Road", Xtream.clean("EN - Mad Max: Fury Road (2015) 4K"));
        assertEquals("Inception", Xtream.clean("Inception (2010)"));
        assertEquals("alienromulus", Xtream.plain("Alien: Romulus"));
        assertEquals("Tamil  \u00B7  CAM", Xtream.notes("Alien: Romulus (2024) (Tamil) (CAM)"));
        assertEquals("http://example.com:8080", Xtream.tidy(" example.com:8080/player_api.php?x=1 "));
        assertEquals("https://example.com", Xtream.tidy("https://example.com/"));
    }

    @Test
    public void qualityIsReadFromNames() {
        assertEquals(3, Xtream.quality("ENGLISH | 4K"));
        assertEquals(2, Xtream.quality("ENGLISH | FHD 2025"));
        assertEquals(-1, Xtream.quality("Alien: Romulus (2024) (Tamil) (CAM)"));
        assertEquals(-1, Xtream.quality("ENGLISH | 2026 CAM"));
        assertEquals(0, Xtream.quality("Inception (2010)"));
    }

    @Test
    public void languageIsReadFromTitlesAndCategories() {
        assertEquals("tamil", Xtream.language("Alien: Romulus (2024) (Tamil) (CAM)", false));
        assertEquals("kannada", Xtream.language("The Accountant (2025) (Kannada)", false));
        assertEquals("", Xtream.language("English Vinglish (2012)", false));            // a word in the title is not a language note
        assertEquals("", Xtream.language("Inception (2010)", false));
        assertEquals("english", Xtream.language("ENGLISH | FHD 2025", true));
        assertEquals("hindi", Xtream.language("ENGLISH | HINDI DUBBED", true));
        assertEquals("hindi", Xtream.language("NETFLIX | HINDI MOVIES", true));
        assertEquals("hindi", Xtream.language("INDIAN | FHD 2024", true));
        assertEquals("bengali", Xtream.language("ZEE BANGLA", true));
        assertEquals("bengali", Xtream.language("STAR JALSHA", true));
        assertEquals("tamil", Xtream.language("SUN TAMIL", true));
        assertEquals("malayalam", Xtream.language("ASIANET", true));
        assertEquals("urdu", Xtream.language("PAKISTANI DRAMA", true));
        assertEquals("english", Xtream.language("ENGLISH | NETFLIX", true));
        assertEquals("", Xtream.language("BLOCKBUSTER", true));
    }

    static final String REFERENCE_ROW_10 = "011111101000100011111";

    // ---- one name, six films: the Drishyam family as the catalogue lists it ---------------------------------

    private static java.util.List<String[]> drishyam() {
        java.util.List<String[]> hits = new java.util.ArrayList<>();
        hits.add(new String[]{"Drishyam", "2015", "64", "tm218052", "US", "8.2", ""});
        hits.add(new String[]{"Drishyam", "2013", "", "tm179003", "US", "8.4", ""});
        hits.add(new String[]{"Drishyam: The Conclusion", "2026", "94", "tm3010283", "US", "7.6", ""});
        hits.add(new String[]{"Drishyam 3", "2026", "60", "tm1940303", "US", "6.5", ""});
        hits.add(new String[]{"Drishyam 2", "2022", "70", "tm1261499", "US", "8.2", ""});
        hits.add(new String[]{"Drishyam 2", "2021", "88", "tm990374", "US", "8.4", ""});
        return hits;
    }

    private static Xtream.Item film(String name, String year) {
        Xtream.Item x = new Xtream.Item();
        x.kind = Xtream.MOVIES;
        x.clean = name;
        x.year = year;
        return x;
    }

    private static String picked(String name, String year) {
        String[] h = IptvActivity.pick(film(name, year), name, drishyam());
        return h == null ? null : h[3];
    }

    @org.junit.Test
    public void aFilmAndItsRemakeAYearApartAreNotConfused() {
        org.junit.Assert.assertEquals("tm990374", picked("Drishyam 2", "2021"));
        org.junit.Assert.assertEquals("tm1261499", picked("Drishyam 2", "2022"));
        org.junit.Assert.assertEquals("tm179003", picked("Drishyam", "2013"));
        org.junit.Assert.assertEquals("tm218052", picked("Drishyam", "2015"));
    }

    @org.junit.Test
    public void aYearOutIsAcceptedOnlyWhenNothingHasTheSameYear() {
        org.junit.Assert.assertNull(picked("Drishyam", "2014"));                    // 2013 and 2015 are both a year away: no guessing
        org.junit.Assert.assertEquals("tm1940303", picked("Drishyam 3", "2025"));
        org.junit.Assert.assertNull(picked("Drishyam", "1999"));
    }

    @org.junit.Test
    public void aSequelIsNeverTakenForTheFirstFilm() {
        org.junit.Assert.assertEquals("tm1940303", picked("Drishyam 3", "2026"));
        org.junit.Assert.assertEquals("tm3010283", picked("Drishyam: The Conclusion", "2026"));
        // "Drishyam" alone in 2026 could be either 2026 film by subtitle; the numbered one is ruled out, one remains.
        org.junit.Assert.assertEquals("tm3010283", picked("Drishyam", "2026"));
        org.junit.Assert.assertNull(picked("Drishyam 2", "2026"));
    }

    @org.junit.Test
    public void aLanguageAtTheEndOfANameIsSetAside() {
        org.junit.Assert.assertEquals("Drishyam", IptvActivity.withoutLanguage("Drishyam Hindi"));
        org.junit.Assert.assertNull(IptvActivity.withoutLanguage("Drishyam"));
        org.junit.Assert.assertEquals("tm218052", picked("Drishyam Hindi", "2015"));   // the one 2015 film whose name it extends
        String[] h = IptvActivity.pick(film("Drishyam Hindi", "2015"), "Drishyam", drishyam());
        org.junit.Assert.assertEquals("tm218052", h[3]);
    }

    // ---- moving a setup between TVs: what is locked with a code opens only with that code --------------------

    @org.junit.Test
    public void aSetupOpensWithItsCodeAndNoOther() throws Exception {
        byte[] plain = "{\"v\":1,\"test\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] sealed = Transfer.seal("12345678", plain);
        org.junit.Assert.assertArrayEquals(plain, Transfer.open("12345678", sealed));
        org.junit.Assert.assertNull(Transfer.open("12345679", sealed));
        org.junit.Assert.assertNull(Transfer.open("12345678", new byte[10]));
    }

    @org.junit.Test
    public void aSetupAlteredOnTheWayIsRefused() throws Exception {
        byte[] sealed = Transfer.seal("00000042", "the owner's settings".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        sealed[sealed.length - 3] ^= 1;
        org.junit.Assert.assertNull(Transfer.open("00000042", sealed));
    }

    @org.junit.Test
    public void theSameSetupNeverLooksTheSameTwice() throws Exception {
        byte[] plain = "same".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.junit.Assert.assertFalse(java.util.Arrays.equals(Transfer.seal("11112222", plain), Transfer.seal("11112222", plain)));
        org.junit.Assert.assertEquals("1234 5678", Transfer.spaced("12345678"));
        org.junit.Assert.assertEquals(8, Transfer.newCode().length());
    }

    // ---- names and years that are not what they seem ---------------------------------------------------------

    @org.junit.Test
    public void aTitleInAnotherScriptKeepsItsOwnIdentity() {
        org.junit.Assert.assertEquals("", Xtream.plain("أبناء الشيطان"));
        org.junit.Assert.assertFalse(Xtream.identity("أبناء الشيطان").isEmpty());
        org.junit.Assert.assertNotEquals(Xtream.identity("أبناء الشيطان"), Xtream.identity("احترس من الخط"));
        org.junit.Assert.assertEquals("drishyam2", Xtream.identity("Drishyam 2"));
    }

    @org.junit.Test
    public void aNumberInANameIsNotAlwaysAYear() {
        org.junit.Assert.assertTrue(Xtream.plausibleYear(1969, 2026));
        org.junit.Assert.assertTrue(Xtream.plausibleYear(2027, 2026));
        org.junit.Assert.assertFalse(Xtream.plausibleYear(2048, 2026));
        org.junit.Assert.assertFalse(Xtream.plausibleYear(13, 2026));
    }

    // ---- moving apps on the home screen (edit mode) ----------------------------------------------------------

    private static List<String> l(String... a) {
        return new ArrayList<>(Arrays.asList(a));
    }

    private static void goes(int[] to, int dock, int index) {
        assertNotNull(to);
        assertEquals(dock, to[0]);
        assertEquals(index, to[1]);
    }

    @Test
    public void aTileAtAnEdgeStaysOrCrossesToTheNextRow() {
        // dock of 4, grid of 14, six to a row
        assertNull(Order.step(Order.LEFT, true, 0, 4, 14, 6));
        assertNull(Order.step(Order.RIGHT, true, 3, 4, 14, 6));
        assertNull(Order.step(Order.UP, true, 2, 4, 14, 6));
        goes(Order.step(Order.RIGHT, true, 2, 4, 14, 6), 1, 3);
        assertNull(Order.step(Order.LEFT, false, 0, 4, 14, 6));
        assertNull(Order.step(Order.RIGHT, false, 13, 4, 14, 6));
        goes(Order.step(Order.RIGHT, false, 5, 4, 14, 6), 0, 6);     // end of a row: on to the next
        goes(Order.step(Order.LEFT, false, 6, 4, 14, 6), 0, 5);
        goes(Order.step(Order.DOWN, false, 5, 4, 14, 6), 0, 11);
        goes(Order.step(Order.DOWN, false, 11, 4, 14, 6), 0, 13);    // short last row: its end
        assertNull(Order.step(Order.DOWN, false, 12, 4, 14, 6));
        goes(Order.step(Order.UP, false, 8, 4, 14, 6), 0, 2);
    }

    @Test
    public void aTileCrossesBetweenDockAndGrid() {
        goes(Order.step(Order.UP, false, 5, 4, 14, 6), 1, 4);        // past the dock's end: its last place
        goes(Order.step(Order.UP, false, 1, 4, 14, 6), 1, 1);
        goes(Order.step(Order.DOWN, true, 3, 4, 14, 6), 0, 3);
        goes(Order.step(Order.DOWN, true, 3, 4, 0, 6), 0, 0);        // an empty grid
        List<String> pinned = l("a", "b", "c"), order = l();
        assertTrue(Order.place(pinned, order, l("a", "b", "c"), l("x", "y"), "y", true, 1, 6));
        assertEquals(l("a", "y", "b", "c"), pinned);
        assertEquals(l("x"), order);
        assertTrue(Order.place(pinned, order, l("a", "y", "b", "c"), l("x"), "a", false, 5, 6));
        assertEquals(l("y", "b", "c"), pinned);
        assertEquals(l("x", "a"), order);
    }

    @Test
    public void aFullDockRefusesAndNothingChanges() {
        List<String> pinned = l("a", "b"), order = l("x", "y");
        org.junit.Assert.assertFalse(Order.place(pinned, order, l("a", "b"), l("x", "y"), "x", true, 0, 2));
        org.junit.Assert.assertFalse(Order.place(pinned, order, l("a"), l("tvhome.folder1"), "tvhome.folder1", true, 0, 6));
        org.junit.Assert.assertFalse(Order.place(pinned, order, l("a", "b"), l("x", "y"), "gone", false, 0, 6));
        assertEquals(l("a", "b"), pinned);
        assertEquals(l("x", "y"), order);
        assertTrue(Order.place(pinned, order, l("a", "b"), l("x", "y"), "b", true, 0, 2));   // moving inside a full dock is fine
        assertEquals(l("b", "a"), pinned);
    }

    @Test
    public void appsThatAreNotOnScreenKeepTheirPlace() {
        // "n" is pinned but hidden or not installed just now; "q" likewise in the grid
        List<String> pinned = l("a", "n", "b", "c"), order = l("x", "q", "y");
        assertTrue(Order.place(pinned, order, l("a", "b", "c"), l("x", "y", "z"), "c", true, 0, 6));
        assertEquals(l("c", "a", "n", "b"), pinned);
        assertEquals(l("x", "q", "y", "z"), order);
        assertTrue(Order.place(pinned, order, l("c", "a", "b"), l("x", "y", "z"), "x", false, 2, 6));
        assertEquals(l("y", "z", "x", "q"), order);          // "q" still follows "x"
        assertEquals(l("c", "a", "n", "b"), pinned);
    }

    @Test
    public void everyMoveKeepsEveryAppExactlyOnce() {
        List<String> dock = l("a", "b", "c"), grid = l("d", "e", "f", "g", "h", "i", "j", "k");
        List<String> pinned = l("a", "b", "c"), order = l();
        java.util.Random r = new java.util.Random(7);
        for (int n = 0; n < 2000; n++) {
            boolean docked = !dock.isEmpty() && (grid.isEmpty() || r.nextBoolean());
            int at = r.nextInt(docked ? dock.size() : grid.size());
            String pkg = (docked ? dock : grid).get(at);
            int[] to = Order.step(r.nextInt(4), docked, at, dock.size(), grid.size(), 3);
            if (to == null) continue;
            if (!Order.place(pinned, order, dock, grid, pkg, to[0] == 1, to[1], 4)) {
                assertEquals(4, dock.size());
                continue;
            }
            dock = new ArrayList<>(pinned);
            grid = new ArrayList<>(order);
            assertEquals(pkg, (to[0] == 1 ? dock : grid).get(to[1]));
            assertTrue(dock.size() <= 4);
            List<String> all = new ArrayList<>(dock);
            all.addAll(grid);
            java.util.Collections.sort(all);
            assertEquals(l("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k"), all);
        }
    }

    // ---- the selected look: dark words on white -----------------------------------------------------------------

    @Test
    public void everyColourUsedForWordsReadsOnWhiteOnceInked() {
        int[] used = {0xFFFFFFFF, 0xE6FFFFFF, 0xC7FFFFFF, 0xB8FFFFFF, 0x99FFFFFF, 0x80FFFFFF, 0x40FFFFFF,
                0xFFF5C518, 0xFFFF6B5E, 0xFF8FD16A, 0xFF4DA3FF, 0xFF30B158, 0xFFFF6961, 0xFFFFD60A, 0xFF64D2FF, 0xFFFF375F, 0xFF8E8E93};
        for (int c : used) {
            assertTrue(Integer.toHexString(c), Ui.readsOnWhite(Ui.inkOf(c)));
            assertEquals(Ui.inkOf(c), Ui.inkOf(Ui.inkOf(c)));          // inking twice changes nothing
        }
        assertEquals(Ui.INK, Ui.inkOf(0xFFFFFFFF));
        assertEquals(Ui.INK_SOFT, Ui.inkOf(0xB8FFFFFF));
        org.junit.Assert.assertFalse(Ui.readsOnWhite(0xFFFFFFFF));
        org.junit.Assert.assertFalse(Ui.readsOnWhite(0xFFF5C518));
        assertTrue(Ui.readsOnWhite(Ui.INK));
        // a coloured word keeps a shade of its own colour rather than going black
        int amber = Ui.inkOf(0xFFF5C518);
        assertTrue((amber >> 16 & 0xff) > (amber & 0xff) + 40);
    }

    // ---- the player ---------------------------------------------------------------------------------------------

    @Test
    public void aRememberedTrackIsFoundAgainByLanguageThenPlace() {
        assertEquals(1, IptvStore.pickTrack(new String[]{"en", "hi", "ta"}, "hi", 1));
        assertEquals(2, IptvStore.pickTrack(new String[]{"en", "ta", "hi"}, "hi", 1));     // moved: by language
        assertEquals(2, IptvStore.pickTrack(new String[]{"hi", "en", "hi"}, "hi", 2));     // two in Hindi: the same place
        assertEquals(-1, IptvStore.pickTrack(new String[]{"en", "ta"}, "hi", 1));          // gone: the stream's default
        assertEquals(1, IptvStore.pickTrack(new String[]{"", ""}, "", 1));                 // unnamed tracks: by place
        assertEquals(-1, IptvStore.pickTrack(new String[]{"en", "hi"}, "", 1));            // unnamed then, named now
        assertEquals(-1, IptvStore.pickTrack(new String[]{}, "hi", 0));
    }

    @Test
    public void aStreamThatFailsSaysWhyInPlainWords() {
        assertTrue(IptvStore.failWords(2004, 403, false).contains("another screen"));
        assertTrue(IptvStore.failWords(2004, 404, true).contains("no longer has this channel"));
        assertTrue(IptvStore.failWords(2001, 0, false).contains("internet"));
        assertTrue(IptvStore.failWords(4001, 0, false).contains("Version"));
        org.junit.Assert.assertFalse(IptvStore.failWords(4001, 0, true).contains("Version"));
        assertTrue(IptvStore.failWords(1000, 0, false).contains("not playing right now"));
        for (int code : new int[]{1000, 2001, 2004, 3001, 4003}) assertTrue(IptvStore.failWords(code, 0, true).contains("Back: leave"));
    }

    @Test
    public void copiesThatReadTheSameAreOfferedOnce() {
        List<String> labels = Arrays.asList("Hindi · 4K", "Hindi · HD", "Hindi · 4K", "English · HD", "Hindi · HD");
        assertEquals(Arrays.asList(0, 1, 3), IptvStore.once(labels, 0));
        assertEquals(Arrays.asList(2, 1, 3), IptvStore.once(labels, 2));      // the copy that is open is the one shown
        assertEquals(Arrays.asList(0, 4, 3), IptvStore.once(labels, 4));
        assertEquals(Arrays.asList(0, 1, 3), IptvStore.once(labels, -1));
        assertEquals(Arrays.asList(0), IptvStore.once(Arrays.asList("Standard", "Standard"), 0));
    }

    @Test
    public void aTypedChannelNumberFindsItsChannel() {
        assertEquals(2, IptvStore.channelAt(new int[]{2, 3, 104, 7}, 104));
        assertEquals(-1, IptvStore.channelAt(new int[]{2, 3, 104, 7}, 10));
        assertEquals(-1, IptvStore.channelAt(new int[]{0, 0}, 0));
        assertEquals(-1, IptvStore.channelAt(new int[]{}, 5));
    }

    @Test
    public void anEpisodeKeepsOnlyItsOwnName() {
        assertEquals("Episode 1", IptvStore.episodeName("Black Doves (Hindi, English, Telugu) S01E01", "Black Doves", 1));
        assertEquals("The Hunt", IptvStore.episodeName("Brothers - S01 E02 - The Hunt", "Brothers", 2));
        assertEquals("Little Woody", IptvStore.episodeName("Little Woody", "Brothers", 3));
        assertEquals("Episode 4", IptvStore.episodeName("", "Brothers", 4));
        assertEquals("Pilot", IptvStore.episodeName("Lupin [4K] S1E1: Pilot", "Lupin", 1));
    }

    @Test
    public void monogramStandsInForAMissingLogo() {
        assertEquals("RB", IptvStore.monogram("IN: REPUBLIC BHARAT"));
        assertEquals("ST", IptvStore.monogram("UHD | SPORT TV 1 [PT]"));
        assertEquals("MUTV", IptvStore.monogram("MUTV HD"));
        assertEquals("SS", IptvStore.monogram("Sky Sports Premier League HD"));
        assertEquals("CNBC", IptvStore.monogram("US : CNBC HD"));
        assertEquals("ZE", IptvStore.monogram("ZEECINEMA"));
        assertEquals("CNBC", IptvStore.monogram("CA CNBC"));
        assertEquals("SN", IptvStore.monogram("UK Sky News"));
        assertEquals("", IptvStore.monogram(""));
    }

    @Test
    public void frameRateMatching() {
        float[] r = {60.000004f, 59.94f, 50f, 29.97f, 23.976f, 24f, 25f, 30f, 50f};
        int[] w = {1920, 1920, 1920, 1920, 1920, 1920, 1920, 1920, 3840};
        int[] h = {1080, 1080, 1080, 1080, 1080, 1080, 1080, 1080, 2160};
        assertEquals(2, IptvStore.modeFor(25f, r, w, h, 1920, 1080));     // European TV -> 50 Hz at the same size
        assertEquals(2, IptvStore.modeFor(50f, r, w, h, 1920, 1080));
        assertEquals(1, IptvStore.modeFor(29.97f, r, w, h, 1920, 1080));     // US TV -> 59.94
        assertEquals(1, IptvStore.modeFor(59.94f, r, w, h, 1920, 1080));
        assertEquals(4, IptvStore.modeFor(23.976f, r, w, h, 1920, 1080));    // film -> 23.976, not 24
        assertEquals(0, IptvStore.modeFor(30f, r, w, h, 1920, 1080));
        assertEquals(-1, IptvStore.modeFor(17f, r, w, h, 1920, 1080));
        assertEquals(-1, IptvStore.modeFor(0f, r, w, h, 1920, 1080));
    }

    // ---- Markets -------------------------------------------------------------------------------------

    private static Markets.Quote quote(String sym, String type, double price, double prev) {
        Markets.Quote q = new Markets.Quote();
        q.symbol = sym;
        q.type = type;
        q.price = price;
        q.previous = prev;
        // A US trading day: pre 4:00, regular 9:30 to 16:00, after hours to 20:00 (in seconds from an arbitrary start).
        q.preStart = 4 * 3600;
        q.regStart = 9 * 3600 + 1800;
        q.regEnd = 16 * 3600;
        q.postEnd = 20 * 3600;
        return q;
    }

    @Test
    public void marketStateFollowsTheTradingDay() {
        Markets.Quote q = quote("NVDA", "EQUITY", 100, 100);
        assertEquals(Markets.CLOSED, q.state(3 * 3600));
        assertEquals(Markets.PRE, q.state(5 * 3600));
        assertEquals(Markets.OPEN, q.state(10 * 3600));
        assertEquals(Markets.AFTER, q.state(17 * 3600));
        assertEquals(Markets.CLOSED, q.state(21 * 3600));
        assertEquals(Markets.ALWAYS, quote("BTC-USD", "CRYPTOCURRENCY", 1, 1).state(3 * 3600));
        assertEquals(Markets.CLOSED, Markets.state(100, 0, 0, 0, 0, false));        // nothing known
        assertEquals("", Markets.stateWords(Markets.ALWAYS));
        assertEquals("After hours", Markets.stateWords(Markets.AFTER));
    }

    @Test
    public void afterHoursPriceShowsOnlyOutsideTheSession() {
        Markets.Quote q = quote("NVDA", "EQUITY", 100, 100);
        q.ext = 101;
        q.extAt = 17 * 3600;                         // an after-hours trade
        assertEquals(0, Markets.extNow(q, 10 * 3600), 0);        // market open: none
        assertEquals(101, Markets.extNow(q, 18 * 3600), 0);      // after hours
        assertEquals(101, Markets.extNow(q, 22 * 3600), 0);      // closed, after an after-hours session
        assertEquals(0, Markets.extNow(q, 5 * 3600), 0);         // pre-market, but the trade was yesterday's after hours
        assertEquals(1.0, q.extChange(), 1e-9);
        Markets.Quote idx = quote("^GSPC", "INDEX", 100, 100);
        idx.ext = 101;
        idx.extAt = 17 * 3600;
        assertEquals(0, Markets.extNow(idx, 18 * 3600), 0);      // indices have no after-hours price
    }

    @Test
    public void indicesFirstThenTheBiggestMoves() {
        java.util.Map<String, Markets.Quote> k = new java.util.HashMap<>();
        k.put("^GSPC", quote("^GSPC", "INDEX", 101, 100));
        k.put("AAPL", quote("AAPL", "EQUITY", 101, 100));        // +1%
        k.put("NVDA", quote("NVDA", "EQUITY", 95, 100));         // -5%
        k.put("GC=F", quote("GC=F", "FUTURE", 102, 100));        // +2%
        List<String> got = Markets.order(Arrays.asList("AAPL", "NEW", "^GSPC", "NVDA", "GC=F", "^NSEI"), k);
        assertEquals(Arrays.asList("^GSPC", "^NSEI", "NVDA", "GC=F", "AAPL", "NEW"), got);
    }

    @Test
    public void marketPricesReadWell() {
        assertEquals("25,607", Markets.price(25607.2));
        assertEquals("7,297.49", Markets.price(7297.49));
        assertEquals("0.0412", Markets.price(0.0412));
        Markets.Quote eur = quote("EURUSD=X", "CURRENCY", 1.05123, 1);
        assertEquals("1.0512", Markets.price(eur, eur.price));
        Markets.Quote inr = quote("INR=X", "CURRENCY", 92.98, 1);
        assertEquals("92.98", Markets.price(inr, inr.price));
        assertEquals("Bitcoin", Markets.readyName("BTC-USD"));
    }

    // ---- Weather -------------------------------------------------------------------------------------

    @Test
    public void rainStartsAtTheFirstLikelyHour() {
        int R = WeatherIcon.RAIN, C = WeatherIcon.CLOUDY, S = WeatherIcon.STORM;
        int[] kinds = {C, C, R, R, C}, probs = {10, 40, 55, 80, 20};
        assertEquals(2, Weather.rainStart(kinds, probs, 0, 24));
        assertEquals(-1, Weather.rainStart(kinds, probs, 0, 2));          // not within two hours
        assertEquals(1, Weather.rainStart(new int[]{C, S, C}, new int[]{0, 10, 0}, 0, 24));   // storms count whatever the chance
        assertEquals(-1, Weather.rainStart(new int[]{C}, new int[]{0}, 0, 24));
    }

    @Test
    public void weatherWordsReadWell() {
        assertEquals("rain after 3 PM", Weather.tomorrowWords(WeatherIcon.RAIN, "3 PM"));
        assertEquals("snow after 9 AM", Weather.tomorrowWords(WeatherIcon.SNOW, "9 AM"));
        assertEquals("storms after 6 PM", Weather.tomorrowWords(WeatherIcon.STORM, "6 PM"));
        assertEquals("Rain now", Weather.rainWords(WeatherIcon.RAIN, 1000, 2000, true));
        assertTrue(Weather.rainWords(WeatherIcon.SNOW, 5000, 1000, true).startsWith("Snow around "));
        assertTrue(Weather.rainWords(WeatherIcon.RAIN, 5000, 1000, false).startsWith("Rain from "));
        assertEquals("Good", Weather.airWords(30));
        assertEquals("Moderate", Weather.airWords(51));
        assertEquals("Poor", Weather.airWords(150));
        assertEquals("Unhealthy", Weather.airWords(151));
        assertEquals("Very unhealthy", Weather.airWords(300));
    }

    @Test
    public void runtimesReadWell() {
        assertEquals("1h 52m", Charts.runtimeWords(112, false));
        assertEquals("2h", Charts.runtimeWords(120, false));
        assertEquals("45m", Charts.runtimeWords(45, false));
        assertEquals("45m episodes", Charts.runtimeWords(45, true));
        assertEquals("", Charts.runtimeWords(0, false));
    }

    // ---- Sport alerts --------------------------------------------------------------------------------

    @Test
    public void footballAlertsOnEveryScore() {
        String pre = Sports.alertKey("pre", 0, "", "", false), kick = Sports.alertKey("in", 1, "0", "0", false),
                goal = Sports.alertKey("in", 1, "7", "0", false), sameQuarterLater = Sports.alertKey("in", 2, "7", "0", false),
                end = Sports.alertKey("post", 4, "21", "14", false);
        assertEquals("Started", Sports.alertHead(pre, kick));
        assertEquals("Score", Sports.alertHead(kick, goal));
        assertEquals(goal, sameQuarterLater);                   // a new quarter alone tells nothing
        assertEquals("Final", Sports.alertHead(goal, end));
    }

    @Test
    public void basketballAlertsAtBreaksNotEveryBasket() {
        String q1 = Sports.alertKey("in", 1, "10", "8", true), q1later = Sports.alertKey("in", 1, "22", "19", true),
                q2 = Sports.alertKey("in", 2, "24", "21", true), end = Sports.alertKey("post", 4, "101", "99", true);
        assertEquals(q1, q1later);                               // baskets: no alert
        assertEquals("Update", Sports.alertHead(q1, q2));        // a new quarter: the score as it stands
        assertEquals("Final", Sports.alertHead(q2, end));
    }

    @Test
    public void grandPrixNamesLoseTheirSponsors() {
        assertEquals("Qatar Grand Prix", Sports.raceName("Qatar Airways Qatar Grand Prix", "Qatar"));
        assertEquals("Monaco Grand Prix", Sports.raceName("Formula 1 Grand Prix de Monaco", "Monaco"));
        assertEquals("Abu Dhabi Grand Prix", Sports.raceName("Etihad Airways Abu Dhabi Grand Prix", "United Arab Emirates"));
        assertEquals("British Grand Prix", Sports.raceName("Formula 1 Aramco British Grand Prix", "United Kingdom"));
        assertEquals("Las Vegas Grand Prix", Sports.raceName("Heineken Silver Las Vegas Grand Prix", "United States"));
        assertEquals("Japanese Grand Prix", Sports.raceName("Lenovo Japanese Grand Prix", "Japan"));
    }

    @Test
    public void raceSessionsWorthACard() {
        assertEquals("Race", Sports.sessionName("Race"));
        assertEquals("Qualifying", Sports.sessionName("Qual"));
        assertEquals("Sprint", Sports.sessionName("Sprint"));
        assertEquals("Sprint Qualifying", Sports.sessionName("SS"));
        assertEquals("", Sports.sessionName("FP1"));
        assertEquals("", Sports.sessionName("FP3"));
    }

    @Test
    public void raceCardNeverTakesAnotherSessionsChannel() {
        assertTrue(Sports.namesOtherSession(" f1 qatar gp qualifying 2026 11 28 13 00 ", "race"));
        assertFalse(Sports.namesOtherSession(" f1 qatar gp race 2026 11 29 11 00 ", "race"));
        assertFalse(Sports.namesOtherSession(" f1 qatar grand prix 2026 11 29 11 00 ", "race"));
        assertTrue(Sports.namesOtherSession(" f1 qatar gp fp1 2026 11 27 08 30 ", "qualifying"));
        assertFalse(Sports.namesOtherSession(" f1 qatar gp qualifying 2026 11 28 13 00 ", "qualifying"));
        assertTrue(Sports.namesOtherSession(" f1 qatar gp sprint 2026 11 28 13 00 ", "qualifying"));
    }

    // ---- Player: skips and freezes ---------------------------------------------------------------------

    private static final long MIN = 60_000L;

    @Test
    public void skipsLearnRecapIntroAndCredits() {
        Skips.Plan p = Skips.read("", 0);
        long dur = 44 * MIN;
        assertTrue(Skips.learnJump(p, 5_000, 60_000, dur));               // a recap at the start
        assertTrue(Skips.learnJump(p, 90_000, 150_000, dur));             // then the intro
        assertEquals("OK: skip recap", Skips.prompt(p, 10_000, dur, true));
        assertEquals(60_000, Skips.skipTo(p, 10_000));
        assertEquals("OK: skip intro", Skips.prompt(p, 100_000, dur, true));
        assertEquals(150_000, Skips.skipTo(p, 100_000));
        assertEquals("", Skips.prompt(p, 20 * MIN, dur, true));
        assertTrue(Skips.learnJump(p, dur - 2 * MIN, dur - 500, dur));    // a jump to the end: credits
        assertEquals(2 * MIN, p.credits);
        assertEquals("OK: next episode", Skips.prompt(p, dur - 2 * MIN + 3_000, dur, true));
        assertEquals("", Skips.prompt(p, dur - 2 * MIN + 3_000, dur, false));    // no next episode
        assertEquals("", Skips.prompt(p, dur - 2 * MIN + 20_000, dur, true));    // only for twelve seconds
        Skips.Plan again = Skips.read(Skips.write(p), 0);
        assertEquals(2, again.parts.size());
        assertEquals(2 * MIN, again.credits);
    }

    @Test
    public void skipsIgnoreOrdinaryJumpsAndReplaceOverlaps() {
        Skips.Plan p = Skips.read("", 0);
        long dur = 44 * MIN;
        assertTrue(!Skips.learnJump(p, 20 * MIN, 21 * MIN, dur));         // the middle of an episode
        assertTrue(!Skips.learnJump(p, 30_000, 35_000, dur));             // too short a jump
        assertTrue(!Skips.learnJump(p, 30_000, 30_000 + 5 * MIN, dur));   // too long a jump
        assertTrue(Skips.learnJump(p, 60_000, 120_000, dur));
        assertTrue(Skips.learnJump(p, 70_000, 125_000, dur));             // the same intro, a little later: replaced
        assertEquals(1, p.parts.size());
        assertEquals(70_000, p.parts.get(0)[0]);
        assertEquals("OK: skip intro", Skips.prompt(p, 75_000, dur, true));
    }

    @Test
    public void skipsLearnCreditsFromLeavingAndReadTheOldIntro() {
        Skips.Plan p = Skips.read("", 0);
        long dur = 44 * MIN;
        assertTrue(!Skips.learnLeave(p, 20 * MIN, dur));                  // left in the middle
        assertTrue(Skips.learnLeave(p, dur - 3 * MIN, dur));
        assertEquals(3 * MIN, p.credits);
        Skips.Plan old = Skips.read("", 95_000);                           // the older skip-intro point
        assertEquals("OK: skip intro", Skips.prompt(old, 10_000, dur, true));
        assertEquals(95_000, Skips.skipTo(old, 10_000));
        assertEquals("", Skips.prompt(old, 2_000, dur, true));            // not in the first three seconds
    }

    @Test
    public void freezeLimits() {
        assertEquals(10_000, Skips.freezeLimit(true, true));
        assertEquals(15_000, Skips.freezeLimit(false, true));
        assertEquals(25_000, Skips.freezeLimit(true, false));
    }

    @Test
    public void aSwitchedOnIndexGoesBackAmongTheIndices() {
        assertEquals(Arrays.asList("^GSPC", "^IXIC", "^DJI", "^NSEI", "NVDA"),
                Markets.added(Arrays.asList("^IXIC", "^DJI", "^NSEI", "NVDA"), "^GSPC"));
        assertEquals(Arrays.asList("^GSPC", "^IXIC", "NVDA", "GC=F"), Markets.added(Arrays.asList("^GSPC", "^IXIC", "NVDA"), "GC=F"));
        assertEquals(Arrays.asList("^GSPC", "^NSEI", "^FTSE", "NVDA"), Markets.added(Arrays.asList("^GSPC", "^NSEI", "NVDA"), "^FTSE"));
    }

    @Test
    public void creditsAreNotRelearntFromAnOddStop() {
        Skips.Plan p = Skips.read("", 0);
        long dur = 44 * MIN;
        assertTrue(Skips.learnLeave(p, dur - 2 * MIN, dur));
        assertTrue(!Skips.learnLeave(p, dur - 4 * MIN - 30_000, dur));    // 2.5 minutes away from what is known: ignored
        assertEquals(2 * MIN, p.credits);
        assertTrue(Skips.learnLeave(p, dur - 2 * MIN - 20_000, dur));     // close to it: the two are averaged
        assertEquals(2 * MIN + 10_000, p.credits);
    }

    @Test
    public void theCardOrderIsKeptAcrossRedraws() {
        assertEquals(Arrays.asList("^GSPC", "NVDA", "AAPL", "GC=F"),
                Markets.keep(Arrays.asList("^GSPC", "NVDA", "TSLA", "AAPL"), Arrays.asList("AAPL", "^GSPC", "GC=F", "NVDA")));
    }

    @Test
    public void rainWordsUseThePlacesClock() {
        long nine = 21 * 3600_000L;                                        // 9 PM UTC on day zero
        assertEquals("Rain from 9 PM", Weather.rainWords(WeatherIcon.RAIN, nine, 0, false, java.util.TimeZone.getTimeZone("UTC")));
        assertEquals("Rain from 3 PM", Weather.rainWords(WeatherIcon.RAIN, nine, 0, false, new java.util.SimpleTimeZone(-6 * 3600_000, "CST")));
    }

    @Test
    public void basketballBreakNoteComesOnceAtTheBreak() {
        String q1 = Sports.alertKey("in", 1, "20", "18", true, false), endQ1 = Sports.alertKey("in", 1, "25", "22", true, true),
                q2 = Sports.alertKey("in", 2, "27", "22", true, false);
        assertEquals("Update", Sports.alertHead(q1, endQ1));      // at the break
        assertEquals(endQ1, q2);                                   // not again when the second quarter starts
    }

    @Test
    public void aLateKickOffIsStillWatchedForItsStart() {
        long now = 1_000_000_000L;
        assertTrue(Sports.aboutToStart("pre", now + 10 * 60_000L, now));     // starts in ten minutes
        assertTrue(Sports.aboutToStart("pre", now - 5 * 60_000L, now));      // listed start passed, not begun yet
        assertFalse(Sports.aboutToStart("pre", now + 20 * 60_000L, now));    // too far ahead
        assertFalse(Sports.aboutToStart("in", now - 5 * 60_000L, now));      // on now: live, not "about to"
    }

    @Test
    public void subtitleLanguageCodes() {
        assertEquals("en", OpenSubs.code(""));
        assertEquals("en", OpenSubs.code("en"));
        assertEquals("hi", OpenSubs.code("hi"));
    }

    private static java.util.List<String[]> titles(int films, int series) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        // Series first and in a run, as a popularity list gives them.
        for (int i = 0; i < series; i++) out.add(new String[]{"S" + i, "2020", "", "ts" + i, "US", ""});
        for (int i = 0; i < films; i++) out.add(new String[]{"F" + i, "2020", "", "tm" + i, "US", ""});
        return out;
    }

    private static int seriesIn(java.util.List<String[]> l) {
        int n = 0;
        for (String[] t : l) if (Charts.isSeries(t)) n++;
        return n;
    }

    @Test
    public void seeAllIsHalfFilmsHalfSeries() {
        java.util.List<String[]> half = Charts.balanced(titles(40, 80), 20);
        assertEquals(20, half.size());
        assertEquals(10, seriesIn(half));
        assertEquals("S0", half.get(0)[0]);              // the best of each kind first, in turn
        assertEquals("F0", half.get(1)[0]);
        // Too few films: series fill the rest.
        java.util.List<String[]> few = Charts.balanced(titles(3, 80), 20);
        assertEquals(20, few.size());
        assertEquals(17, seriesIn(few));
        // One kind only: its first twenty, in order.
        java.util.List<String[]> films = Charts.balanced(titles(30, 0), 20);
        assertEquals(20, films.size());
        assertEquals("F19", films.get(19)[0]);
        // Fewer than asked for: all of them, none twice.
        assertEquals(7, Charts.balanced(titles(3, 4), 20).size());
    }

    @Test
    public void tomatoListsAreInTomatometerOrder() {
        java.util.List<String[]> l = new java.util.ArrayList<>();
        l.add(new String[]{"A", "", "95", "tm1", "US", "9.0"});
        l.add(new String[]{"B", "", "100", "tm2", "US", "8.5"});
        l.add(new String[]{"C", "", "100", "tm3", "US", "8.1"});
        java.util.List<String[]> sorted = Charts.byTomato("rt_m", l);
        assertEquals("B", sorted.get(0)[0]);             // equals keep their IMDb order
        assertEquals("C", sorted.get(1)[0]);
        assertEquals("A", sorted.get(2)[0]);
        assertEquals("A", Charts.byTomato("imdb_m", l).get(0)[0]);
    }

    @Test
    public void aNewsChannelIsNotALocalStation() {
        assertTrue("wnyw new york".matches(Sports.CALL_SIGN));
        assertTrue("kabc".matches(Sports.CALL_SIGN));
        assertFalse("news channel".matches(Sports.CALL_SIGN));
        assertFalse("news now".matches(Sports.CALL_SIGN));
        assertFalse("kids".matches(Sports.CALL_SIGN));
        assertFalse("soul tv".matches(Sports.CALL_SIGN));
    }

    @Test
    public void releaseShowsItsMonthWhenKnown() {
        assertEquals("Apr 2022", Charts.releasedWords("2022-04", "2022"));
        assertEquals("Dec 1999", Charts.releasedWords("1999-12", ""));
        assertEquals("2022", Charts.releasedWords(null, "2022"));
        assertEquals("2021", Charts.releasedWords("2022-04", "2021"));     // the two disagree: the plain year stands
        assertEquals("2022", Charts.releasedWords("2022-13", "2022"));
        assertEquals("", Charts.releasedWords(null, null));
    }

    private static String holiday(int year, int month, int day) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(year, month - 1, day, 12, 0);
        Holidays.Day d = Holidays.on(c);
        return d == null ? null : d.greeting;
    }

    @Test
    public void daysOffAreKnown() {
        assertEquals("Happy Labor Day", holiday(2026, 9, 7));
        assertNull(holiday(2026, 9, 14));
        assertEquals("Happy Thanksgiving", holiday(2026, 11, 26));
        assertEquals("Enjoy the long weekend", holiday(2026, 11, 27));
        assertNull(holiday(2026, 11, 28));
        assertEquals("Happy Thanksgiving", holiday(2029, 11, 22));         // a November that starts on a Thursday
        assertEquals("Enjoy the long weekend", holiday(2029, 11, 23));
        assertEquals("Memorial Day", holiday(2026, 5, 25));
        assertNull(holiday(2026, 5, 18));
        assertEquals("Martin Luther King Jr. Day", holiday(2027, 1, 18));
        assertEquals("Merry Christmas", holiday(2026, 12, 25));
        assertEquals("Happy New Year", holiday(2027, 1, 1));
        assertNull(holiday(2026, 3, 10));
    }

    // ---- Net: the one way out to the web ---------------------------------------------------------------------

    /** A reply a loopback server gives: a status, an optional redirect, and a short body. */
    private static final class Answer {
        int code = 200;
        String body = "ok";
        String location;
        String retryAfter;

        static Answer code(int code) {
            Answer a = new Answer();
            a.code = code;
            return a;
        }

        static Answer redirect(int code, String to) {
            Answer a = code(code);
            a.location = to;
            return a;
        }

        static Answer text(String body) {
            Answer a = new Answer();
            a.body = body;
            return a;
        }
    }

    private interface Route {
        Answer handle(String method, String path, String body) throws Exception;
    }

    /** A one-connection-at-a-time HTTP/1.1 server on the loopback, for watching what Net really sends. */
    private static final class Web implements AutoCloseable {
        private final java.net.ServerSocket server;
        private final Thread thread;
        private volatile Route route;
        private volatile String method, path, body;
        private volatile int hits;

        Web() throws java.io.IOException {
            server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
            thread = new Thread(this::serve, "test-web");
            thread.setDaemon(true);
            thread.start();
        }

        String base() {
            return "http://127.0.0.1:" + server.getLocalPort();
        }

        void route(Route route) {
            this.route = route;
        }

        String method() {
            return method;
        }

        String path() {
            return path;
        }

        String body() {
            return body;
        }

        int hits() {
            return hits;
        }

        private void serve() {
            while (!server.isClosed()) {
                try (java.net.Socket s = server.accept()) {
                    s.setSoTimeout(5000);
                    java.io.InputStream in = s.getInputStream();
                    java.io.OutputStream out = s.getOutputStream();
                    String request = line(in);
                    if (request == null) continue;
                    String[] first = request.split(" ");
                    String m = first.length > 0 ? first[0] : "";
                    String p = first.length > 1 ? first[1] : "/";
                    java.util.Map<String, String> headers = new java.util.HashMap<>();
                    for (String header; (header = line(in)) != null && !header.isEmpty(); ) {
                        int at = header.indexOf(':');
                        if (at > 0) headers.put(header.substring(0, at).trim().toLowerCase(java.util.Locale.US),
                                header.substring(at + 1).trim());
                    }
                    if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
                        out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                        out.flush();
                    }
                    int length;
                    try {
                        length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
                    } catch (NumberFormatException e) {
                        length = 0;
                    }
                    byte[] sent = new byte[length];
                    int got = 0;
                    while (got < length) {
                        int n = in.read(sent, got, length - got);
                        if (n < 0) break;
                        got += n;
                    }
                    method = m;
                    path = p;
                    body = new String(sent, 0, got, StandardCharsets.UTF_8);
                    hits++;
                    Answer answer = route == null ? new Answer() : route.handle(m, p, body);
                    byte[] payload = answer.body == null ? new byte[0] : answer.body.getBytes(StandardCharsets.UTF_8);
                    String head = "HTTP/1.1 " + answer.code + " " + reason(answer.code) + "\r\n"
                            + "Connection: close\r\n"
                            + (answer.location == null ? "" : "Location: " + answer.location + "\r\n")
                            + (answer.retryAfter == null ? "" : "Retry-After: " + answer.retryAfter + "\r\n")
                            + "Content-Length: " + payload.length + "\r\n\r\n";
                    out.write(head.getBytes(StandardCharsets.ISO_8859_1));
                    out.write(payload);
                    out.flush();
                } catch (Exception ignored) {
                    // a client that stopped reading at its cap is not the server's problem
                }
            }
        }

        private static String line(java.io.InputStream in) throws java.io.IOException {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            int c = in.read();
            if (c < 0) return null;
            while (c >= 0 && c != '\n') {
                if (c != '\r') b.write(c);
                c = in.read();
            }
            return b.toString("ISO-8859-1");
        }

        private static String reason(int code) {
            switch (code) {
                case 200:
                    return "OK";
                case 301:
                    return "Moved Permanently";
                case 302:
                    return "Found";
                case 303:
                    return "See Other";
                case 307:
                    return "Temporary Redirect";
                case 308:
                    return "Permanent Redirect";
                case 429:
                    return "Too Many Requests";
                default:
                    return "Status";
            }
        }

        @Override
        public void close() throws Exception {
            server.close();
            thread.join(2000);
        }
    }

    private interface Call {
        Object run() throws Exception;
    }

    private static void assertRejected(String message, Call call) {
        try {
            call.run();
            org.junit.Assert.fail("should have been refused");
        } catch (java.io.IOException e) {
            if (message != null) {
                assertNotNull(e.getMessage());
                assertTrue(e.getMessage(), e.getMessage().contains(message));
            }
        } catch (Exception e) {
            org.junit.Assert.fail("wrong failure: " + e);
        }
    }

    @Test
    public void netFollowsRedirectsAcrossHostsAndPaths() throws Exception {
        try (Web a = new Web(); Web b = new Web()) {
            a.route((m, p, b1) -> p.equals("/one") ? Answer.redirect(302, "/two")
                    : p.equals("/two") ? Answer.redirect(301, b.base() + "/three") : Answer.code(404));
            b.route((m, p, b1) -> p.equals("/three") ? Answer.text("landed") : Answer.code(404));
            assertEquals("landed", Net.getString(a.base() + "/one", 2000, 2000, 4096, null, false));
        }
    }

    @Test
    public void netRefusesAddressesThatAreNotWebPages() throws Exception {
        assertRejected("not a web address", () -> Net.getString("file:///etc/passwd", 1000, 1000, 1024, null, false));
        try (Web a = new Web()) {
            a.route((m, p, b) -> Answer.redirect(302, "file:///etc/passwd"));
            assertRejected("not a web address", () -> Net.getString(a.base() + "/x", 2000, 2000, 1024, null, false));
        }
        try (Web a = new Web()) {
            a.route((m, p, b) -> Answer.redirect(302, "intent://scan/#Intent;scheme=zxing;end"));
            assertRejected("unknown protocol", () -> Net.getString(a.base() + "/x", 2000, 2000, 1024, null, false));
        }
    }

    @Test
    public void netTakesAnHttpsRedirectAndOnlyFailsToConnect() throws Exception {
        int closed;
        try (java.net.ServerSocket spare = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            closed = spare.getLocalPort();
        }
        try (Web a = new Web()) {
            a.route((m, p, b) -> Answer.redirect(302, "https://127.0.0.1:" + closed + "/x"));
            try {
                Net.getString(a.base() + "/x", 1000, 1000, 1024, null, false);
                org.junit.Assert.fail("nothing is listening on that https port");
            } catch (java.io.IOException e) {
                assertFalse("https must not be refused as a non-web address: " + e.getMessage(),
                        e.getMessage() != null && e.getMessage().contains("not a web address"));
            }
        }
    }

    @Test
    public void netStopsReadingAtTheCap() throws Exception {
        final int size = 64 * 1024;
        char[] many = new char[size];
        Arrays.fill(many, 'x');
        try (Web a = new Web()) {
            a.route((m, p, b) -> Answer.text(new String(many)));
            byte[] got = Net.getBytes(a.base() + "/big", 2000, 2000, 4096, null, false);
            assertTrue("bounded by the reader: " + got.length, got.length <= 4096 + 16384);
            assertTrue(got.length < size);
        }
    }

    @Test
    public void sparqlGoesInTheAddressUnlessItIsLong() throws Exception {
        Franchise.quietUntil = 0;
        try (Web a = new Web()) {
            a.route((m, p, b) -> Answer.text("ok"));
            assertEquals("ok", Net.sparql(a.base(), "SELECT * WHERE { ?s ?p ?o }", "text/csv", "test"));
            assertEquals("GET", a.method());
            assertTrue(a.path().startsWith("/?query="));

            StringBuilder longQuery = new StringBuilder("SELECT * WHERE { VALUES ?x { ");
            for (int i = 0; i < 2000; i++) longQuery.append("wd:Q").append(i).append(' ');
            longQuery.append("} }");
            assertEquals("ok", Net.sparql(a.base(), longQuery.toString(), "text/csv", "test"));
            assertEquals("POST", a.method());
            assertTrue(a.body().startsWith("query="));
            assertFalse(Connections.fitsAddress(a.body()));
        } finally {
            Franchise.quietUntil = 0;
        }
    }

    @Test
    public void sparqlBacksOffForAsLongAsWikidataAsks() throws Exception {
        Franchise.quietUntil = 0;
        try (Web a = new Web()) {
            a.route((m, p, b) -> {
                Answer answer = Answer.code(429);
                answer.retryAfter = "30";
                return answer;
            });
            try {
                Net.sparql(a.base(), "SELECT * WHERE { ?s ?p ?o }", "text/csv", "test");
                org.junit.Assert.fail("429 must back off");
            } catch (Franchise.Busy expected) {
                long quiet = Franchise.quietMs();
                assertTrue("quiet for about 30 s: " + quiet, quiet > 25_000 && quiet <= 30_000);
            }
            int hits = a.hits();
            try {
                Net.sparql(a.base(), "SELECT * WHERE { ?s ?p ?o }", "text/csv", "test");
                org.junit.Assert.fail("still quiet");
            } catch (Franchise.Busy expected) {
                assertEquals("nothing sent while quiet", hits, a.hits());
            }
        } finally {
            Franchise.quietUntil = 0;
        }
    }

    // ---- ChannelLogos compact/matching edge cases ----

    @Test
    public void channelLogosCompactNormalizesCorrectly() {
        assertEquals("sky sports f1", ChannelLogos.normalise("UK: SKY SPORTS F1 ᴴᴰ"));
        assertEquals("cnbc", ChannelLogos.normalise("US | CNBC FHD (backup)"));
        assertEquals("skysportspl", ChannelLogos.normalise("skysportspl"));
        assertEquals("skysportsme", ChannelLogos.normalise("skysportsme"));
        assertEquals("skyf1", ChannelLogos.normalise("skyf1"));
        assertEquals("skysportsformula1", ChannelLogos.normalise("skysportsformula1"));
        assertEquals("tntsport1", ChannelLogos.normalise("tntsport1"));
        assertEquals("btsport1", ChannelLogos.normalise("btsport1"));
        assertEquals("skysportsf1", ChannelLogos.compact("UK: SKY SPORTS F1"));
        assertEquals("cnbc", ChannelLogos.compact("US | CNBC FHD"));
        assertEquals("skysportspremierleague", ChannelLogos.compact("skysportspl"));
        assertEquals("skysportsmainevent", ChannelLogos.compact("skysportsme"));
    }

    @Test
    public void channelLogosLogoScoreValidFormats() {
        assertEquals(8, ChannelLogos.logoScore("PNG", "", true, 200, 200));   // own logo + inUse + >=128 + PNG
        assertEquals(6, ChannelLogos.logoScore("PNG", "", false, 200, 200));  // not inUse + >=128 + PNG
        assertEquals(7, ChannelLogos.logoScore("PNG", "", true, 64, 64));    // inUse + >=128 is false (64<128) + PNG
        assertEquals(5, ChannelLogos.logoScore("PNG", "", false, 64, 64));   // not inUse + >=128 is false + PNG
        assertEquals(5, ChannelLogos.logoScore("JPEG", "", false, 128, 64)); // format + width>=128
        assertEquals(-1, ChannelLogos.logoScore("GIF", "", false, 64, 64));   // invalid format
        assertEquals(-1, ChannelLogos.logoScore("AVIF", "", false, 64, 64)); // invalid format
    }

    @Test
    public void channelLogosSameProviderListed() {
        assertTrue(ChannelLogos.same("UK: SKY SPORTS F1", "skyf1"));
        assertTrue(ChannelLogos.same("skysportspl", "Sky Sports Premier League"));
        assertFalse(ChannelLogos.same("random", "other"));
        assertFalse(ChannelLogos.same(null, "anything"));
        assertFalse(ChannelLogos.same("anything", null));
    }

    // ---- PictureMode LUT/matrix invariants ----

    @Test
    public void pictureModeClampInvariants() {
        assertEquals(0f, PictureMode.clamp(-0.5f), 0f);
        assertEquals(1f, PictureMode.clamp(1.5f), 0f);
        assertEquals(0.5f, PictureMode.clamp(0.5f), 0f);
        assertEquals(0f, PictureMode.clamp(0f), 0f);
    }

    @Test
    public void pictureModeCurveInvariants() {
        // Black stays black, white stays white
        assertEquals(0f, PictureMode.curve(PictureMode.PLAIN, 0f), 0f);
        assertEquals(1f, PictureMode.curve(PictureMode.PLAIN, 1f), 0f);
        // Dynamic lift raises dark tones
        assertTrue(PictureMode.curve(new PictureMode.Look(0.5f, 1f, 0f, 0f, 1f, 1f, 0f), 0.1f) > 0.1f);
    }

    @Test
    public void pictureModeMatrixInvariants() {
        float[] m = PictureMode.matrix(PictureMode.PLAIN);
        // Identity-like matrix for PLAIN look
        assertEquals(0.2126f + 0.7152f + 0.0722f, m[0] + m[3] + m[6], 0.001f); // sum of each row should be ~1
        assertEquals(0.2126f + 0.7152f + 0.0722f, m[1] + m[4] + m[7], 0.001f);
        assertEquals(0.2126f + 0.7152f + 0.0722f, m[2] + m[5] + m[8], 0.001f);
    }

    @Test
    public void pictureModeTableRanges() {
        byte[] table = PictureMode.table(PictureMode.PLAIN);
        assertEquals(256, table.length);
        // For PLAIN (gamma=1, no lift/rolloff/contrast/gain), curve(x) = x, so table[i] = i
        for (int i = 0; i < 256; i++) {
            assertEquals(i, table[i] & 0xFF);
        }
    }

    @Test
    public void pictureModeAllowedInvariants() {
        // HDR disallowed regardless of dimensions
        assertFalse(PictureMode.allowed(1920, 1080, 6));  // HDR10
        assertFalse(PictureMode.allowed(1920, 1080, 7));  // HLG
        // SD allowed
        assertTrue(PictureMode.allowed(720, 576, 1));     // SD, not HDR
        // HD allowed
        assertTrue(PictureMode.allowed(1920, 1080, 1));   // HD, not HDR
        // Very large disallowed
        assertFalse(PictureMode.allowed(3840, 2160, 1));  // 4K
    }

    @Test
    public void vpnGateAndWatcherInvariants() {
        assertTrue(Vpn.required("com.netflix.ninja"));
        assertFalse(Vpn.required("com.amazon.firetv.youtube"));
        assertFalse(Vpn.required(null));

        assertTrue(Vpn.tunnelName("tun0"));
        assertTrue(Vpn.tunnelName("wg0"));
        assertTrue(Vpn.tunnelName("ppp0"));
        assertFalse(Vpn.tunnelName("tunl0"));
        assertFalse(Vpn.tunnelName("wlan0"));
        assertFalse(Vpn.tunnelName(null));

        // Surfshark Kill Switch disconnected sinkhole (10.0.0.2/32) must NOT count as VPN connected
        assertFalse(Vpn.realTunnelIpv4("10.0.0.2", 32));
        assertFalse(Vpn.realTunnelIpv4("127.0.0.1", 8));
        assertTrue(Vpn.realTunnelIpv4("10.14.0.2", 16));
        assertTrue(Vpn.realTunnelIpv4("10.8.0.6", 24));

        assertTrue(HomeWatchService.netflixLine("I/ActivityManager(  541): START u0 {act=android.intent.action.MAIN cmp=com.netflix.ninja/.MainActivity} from uid 1000"));
        assertFalse(HomeWatchService.netflixLine("I/ActivityManager(  541): START u0 {act=android.intent.action.MAIN cmp=com.amazon.firetv.youtube/.MainActivity} from uid 1000"));

        assertTrue(ShellMain.allowedStart("com.surfshark.vpnclient.android/.StartActivity"));
        assertTrue(ShellMain.allowedStart("com.netflix.ninja/.MainActivity"));
        assertFalse(ShellMain.allowedStart("com.android.settings/.Settings"));
        assertFalse(ShellMain.allowedStart("com.netflix.ninja/.MainActivity; reboot"));
        assertFalse(ShellMain.allowedStart(null));
    }
}
