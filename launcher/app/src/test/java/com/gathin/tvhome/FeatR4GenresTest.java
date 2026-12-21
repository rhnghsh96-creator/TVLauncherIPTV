package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Every genre the source has is in Encore: a list for each, a shelf of all of them, names for each code. */
public class FeatR4GenresTest {

    /** The source's genre codes, as its genres query gave them on 30 Nov 2026. */
    private static final List<String> SOURCE = Arrays.asList("act", "ani", "cmy", "crm", "doc", "drm", "eur", "fml", "fnt",
            "hrr", "hst", "msc", "rly", "rma", "scf", "spt", "trl", "war", "wsn");

    private static List<String[]> genreLists() {
        List<String[]> out = new ArrayList<>();
        for (String[] cat : Charts.CATS) if ("genre".equals(cat[2])) out.add(cat);
        return out;
    }

    @Test
    public void everySourceGenreHasOneListAndAName() {
        Set<String> codes = new HashSet<>();
        for (String[] cat : genreLists()) {
            String code = cat[0].substring(2);
            assertTrue(cat[0] + " twice", codes.add(code));
            assertTrue(cat[4].contains("genres: [\"" + code + "\"]"));
            assertNotNull(code, Charts.genreName(code));
        }
        assertEquals(new HashSet<>(SOURCE), codes);
    }

    @Test
    public void theOldDefaultsAreKeptAndTheNewListsStartOff() {
        Set<String> on = new HashSet<>();
        for (String[] cat : genreLists()) if ("1".equals(cat[5])) on.add(cat[0]);
        assertEquals(new HashSet<>(Arrays.asList("g_act", "g_cmy", "g_drm", "g_trl", "g_scf", "g_doc")), on);
    }

    @Test
    public void madeInEuropeIsCalledEuropeanAndSaysWhatItIs() {
        for (String[] cat : genreLists()) {
            if (!cat[0].equals("g_eur")) continue;
            assertEquals("European", cat[1]);
            assertEquals("Made in Europe", cat[3]);
            return;
        }
        throw new AssertionError("no European list");
    }

    @Test
    public void theShelfHoldsEveryGenreByName() {
        List<Integer> shelf = Charts.genreShelf(Charts.CATS, false);
        assertEquals(SOURCE.size(), shelf.size());
        for (int i = 1; i < shelf.size(); i++)
            assertTrue(Charts.CATS[shelf.get(i - 1)][1].compareTo(Charts.CATS[shelf.get(i)][1]) < 0);
        for (int i : shelf) assertEquals("genre", Charts.CATS[i][2]);
        assertEquals("Action", Charts.CATS[shelf.get(0)][1]);
    }

    @Test
    public void aChildsProfileGetsNoShelf() {
        assertTrue(Charts.genreShelf(Charts.CATS, true).isEmpty());
    }

    @Test
    public void aGenrePillIsContentNotASeeAll() {
        assertTrue(Today.seeAllRow(new int[]{0, 40}));                    // a list's heading row
        assertFalse(Today.seeAllRow(new int[]{0, 40, Today.SHELF}));      // the same list's pill
        assertFalse(Today.seeAllRow(new int[]{-3, 1}));                   // a mood tile
        assertFalse(Today.seeAllRow("words"));
    }

    // ---- language sections ----------------------------------------------------------------------------------

    @Test
    public void eachChosenLanguageButEnglishGetsLists() {
        List<String[]> l = Charts.languagesFor(Arrays.asList("english", "hindi", "tamil"), false);
        assertEquals(2, l.size());
        assertEquals("hi", l.get(0)[1]);
        assertEquals("ta", l.get(1)[1]);
    }

    @Test
    public void withNoOtherLanguageHindiWhenIndiaIsOn() {
        assertEquals("hi", Charts.languagesFor(new ArrayList<String>(), true).get(0)[1]);
        assertEquals("hi", Charts.languagesFor(Arrays.asList("english"), true).get(0)[1]);
        assertTrue(Charts.languagesFor(Arrays.asList("english"), false).isEmpty());
        assertTrue(Charts.languagesFor(Arrays.asList("bhojpuri"), false).isEmpty());     // no lists for it: none
    }

    @Test
    public void atMostThreeLanguages() {
        assertEquals(Charts.MOST_LANGUAGES, Charts.languagesFor(Arrays.asList("hindi", "tamil", "telugu", "malayalam", "korean"), true).size());
    }

    @Test
    public void everyIptvLanguageWordWithACodeIsKnown() {
        for (String w : Xtream.languageWords()) {
            if (w.equals("english") || w.equals("bhojpuri")) continue;   // English has the main lists; Bhojpuri has no ISO 639-1 code
            assertEquals(w, 1, Charts.languagesFor(Arrays.asList(w), false).size());
        }
    }

    @Test
    public void aLanguageHasTopFilmsTopSeriesAndNew() {
        List<String[]> cats = Charts.languageLists(Charts.languagesFor(Arrays.asList("hindi"), false));
        assertEquals(3, cats.size());
        assertEquals("Top Hindi films", cats.get(0)[1]);
        assertEquals("Top Hindi series", cats.get(1)[1]);
        assertEquals("New in Hindi", cats.get(2)[1]);
        for (String[] c : cats) {
            assertEquals("hi", Charts.languageOf(c));
            assertTrue(c[4].contains("productionCountries: [\"IN\"]"));
        }
        assertTrue(Charts.languageLists(Charts.languagesFor(Arrays.asList("spanish"), false)).get(0)[4]
                .contains("productionCountries: [\"ES\", \"MX\", \"AR\", \"CO\"]"));
        assertEquals(null, Charts.languageOf(new String[]{"long", "", "smart"}));
    }

    @Test
    public void aTitleIsInALanguageByWikidataElseByItsOffers() {
        assertTrue(Charts.speaks("hi", Arrays.asList("hi"), new HashSet<String>()));                       // Drishyam 2
        assertFalse(Charts.speaks("hi", Arrays.asList("ta"), new HashSet<>(Arrays.asList("hi", "ta"))));   // Jailer: Tamil, dubbed
        assertTrue(Charts.speaks("hi", new ArrayList<String>(), new HashSet<>(Arrays.asList("hi"))));       // new, offered in Hindi only
        assertTrue(Charts.speaks("hi", null, new HashSet<>(Arrays.asList("hi", "te"))));
        assertFalse(Charts.speaks("hi", null, new HashSet<>(Arrays.asList("hi", "kn", "ml", "ta", "te")))); // a pan-India dub
        assertFalse(Charts.speaks("hi", null, new HashSet<String>()));
    }

    @Test
    public void aLanguageSectionKnowsItsLanguage() {
        assertEquals("Hindi", Today.languageNamed("lang:hi")[2]);
        assertEquals(null, Today.languageNamed("genre"));
    }

    @Test
    public void sameLanguagesComparesCodesInOrder() {
        List<String[]> a = Charts.languagesFor(Arrays.asList("hindi", "tamil"), false), b = Charts.languagesFor(Arrays.asList("tamil", "hindi"), false);
        assertTrue(Charts.sameLanguages(a, Charts.languagesFor(Arrays.asList("hindi", "tamil"), false)));
        assertFalse(Charts.sameLanguages(a, b));
    }

    @Test
    public void tasteKnowsEuropean() {
        assertEquals("European", Taste.genreName("eur"));
    }
}
