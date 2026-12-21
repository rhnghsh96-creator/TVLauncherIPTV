package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Fixes from the second bug hunt (29 Nov) in the home screen, profiles and moving a setup. */
public class HuntFix2HomeTest {

    @Test
    public void aShortSecretNoLongerDropsTitlesOrYears() {
        List<String> secrets = ProfileFile.secrets("http://iptv.example-provider.net:8080", "1234", "2023pw");
        String lib = "{\"tm123456\":[\"Dune\",\"2021\",\"83\",\"tm123456\",\"US\",\"878\",1,0,5,\"\",155,\"8.0\"],"
                + "\"tt1\":[\"Film 1234\",\"1234\",\"90\",\"tt1\",\"US\",\"18\",1,0,5,\"\",100,\"7.1\"],"
                + "\"tt2\":[\"http://iptv.example-provider.net:8080/x.jpg\",\"2023\",\"90\",\"tt2\",\"US\",\"18\",1,0,5,\"\",100,\"7.1\"]}";
        String text = ProfileFile.encode("main", "Alex", "2026-11-29 10:00", ProfileFile.filter(new java.util.HashMap<>()), lib, secrets);
        Map<?, ?> back = (Map<?, ?>) ProfileFile.Json.parse(ProfileFile.decode(text).library);
        assertEquals(3, back.size());                                        // no title left out
        assertEquals("Dune", ((List<?>) back.get("tm123456")).get(0));
        assertEquals("tm123456", ((List<?>) back.get("tm123456")).get(3));
        assertEquals("", ((List<?>) back.get("tt1")).get(0));               // the secret as a word: still blanked
        assertEquals("", ((List<?>) back.get("tt1")).get(1));
        assertEquals("", ((List<?>) back.get("tt2")).get(0));               // the server's address: blanked
        assertEquals("2023", ((List<?>) back.get("tt2")).get(1));           // "2023pw" is not "2023"
        assertFalse(text.contains("example-provider"));
    }

    @Test
    public void wholeWordsOnly() {
        List<String> s = Collections.singletonList("1234");
        assertTrue(ProfileFile.namesWord("1234", s));
        assertTrue(ProfileFile.namesWord("Room 1234!", s));
        assertFalse(ProfileFile.namesWord("tm123456", s));
        assertFalse(ProfileFile.namesWord("x1234", s));
        assertTrue(ProfileFile.namesWord("x1234 and 1234", s));
    }

    @Test
    public void onlyTheNewestWeekOfFreshCopiesStays() {
        String[] names = {"profile-main-latest.json", "profile-main-20261120.json", "profile-main-20261121.json",
                "profile-main-20261122.json", "profile-main-20261123.json", "profile-main-20261124.json",
                "profile-main-20261125.json", "profile-main-20261126.json", "profile-main-20261127.json",
                "profile-main-20261128.json.part", "profile-mia-20261101.json", "profile-mainx-20261101.json"};
        assertEquals(Arrays.asList("profile-main-20261120.json", "profile-main-20261121.json"),
                ProfileFile.staleCopies("main", names, 6));
        assertTrue(ProfileFile.staleCopies("main", names, 8).isEmpty());
        assertTrue(ProfileFile.staleCopies("main", null, 7).isEmpty());
    }

    @Test
    public void aReceivedSetupWritesOnlyWhatASenderCarries() {
        assertTrue(Transfer.carried(true, "server"));
        assertTrue(Transfer.carried(true, "pass"));
        assertFalse(Transfer.carried(true, "kid_pin"));
        assertFalse(Transfer.carried(true, "anything_else"));
        assertTrue(Transfer.carried(false, "library"));
        assertFalse(Transfer.carried(false, "weather_at"));
        assertFalse(Transfer.carried(false, null));
    }

    @Test
    public void aNameTypedInCapitalsIsWrittenAsANameIs() {
        assertEquals("Alex", Profiles.softCaps("ALEX"));
        assertEquals("Alex", Profiles.cleanName("  ALEX "));
        assertEquals("Ravi Kumar", Profiles.softCaps("RAVI KUMAR"));
        assertEquals("AJ", Profiles.softCaps("AJ"));
        assertEquals("MOM", Profiles.softCaps("MOM"));
        assertEquals("McDONALD", Profiles.softCaps("McDONALD"));
        assertEquals("R2D2", Profiles.softCaps("R2D2"));
        assertEquals("Alex", Profiles.softCaps("Alex"));
        assertEquals("Alex", Profiles.decode("main\tALEX\t0\tprofile_alex\t0").get(0)[1]);
    }
}
