package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Checks of a profile's file for another TV: what is kept out, and that it reads back as written. */
public class ProfileExportTest {

    private static final String SERVER = "http://iptv.example-provider.net:8080", USER = "u7x9q2kk", PASS = "s3cr3tPw";

    /** A settings file as the stick keeps it, with the person's things and everything that must stay behind. */
    private static Map<String, Object> stick() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hide_watched", false);
        m.put("chart_svc_netflix", true);
        m.put("chart_country_in", true);
        m.put("topic_markets", true);
        m.put("market_symbols", "AAPL,^NSEI");
        m.put("sport_teams", "soccer\teng.1\t359\tArsenal");
        m.put("people", "[[\"Tom Hanks\",\"31\"]]");
        m.put("sets_followed", "[[\"series\",\"10\",\"Star Wars\"]]");
        m.put("iptv_fav", "live:12,movie:99");
        m.put("iptv_order1", 2);
        m.put("iptv_track_a_movie:99", "en\t1");
        m.put("marks_since", 1764000000000L);
        m.put("x_theme", 3);
        m.put("x_season", true);
        m.put("iptv_seen", "[{\"k\":\"movie:99\",\"n\":\"Film\",\"i\":\"" + SERVER + "/images/a.png\",\"t\":\"movie:99\",\"p\":61000,\"d\":7200000,\"a\":5}]");
        // must never travel
        m.put("server", SERVER);
        m.put("user", USER);
        m.put("pass", PASS);
        m.put("kid_pin", "1234");
        m.put("pin_main", "4321");
        m.put("os_key", "abcdefOpenSubsKey");
        m.put("os_left", 4);
        m.put("wx_temp", "21");
        m.put("charts_cache5", "[...]");
        m.put("news_cache3", "[...]");
        m.put("recents", "com.netflix.ninja");
        m.put("habit2_com.netflix.ninja", 5);
        m.put("loc_lat", "12.9");
        m.put("home_watch", true);
        m.put("redirect_boot", 3);
        m.put("library", "{}");                // goes separately, not as a setting
        m.put("x_server_pass", "sneaky");        // an allowed prefix naming the account: still kept out
        return m;
    }

    private static List<String> secrets() {
        return ProfileFile.secrets(SERVER, USER, PASS, "abcdefOpenSubsKey");
    }

    @Test
    public void accountPinsKeysAndCachesNeverPass() {
        Map<String, Object[]> kept = ProfileFile.filter(stick());
        for (String k : new String[]{"server", "user", "pass", "kid_pin", "pin_main", "os_key", "os_left", "wx_temp", "charts_cache5",
                "news_cache3", "recents", "habit2_com.netflix.ninja", "loc_lat", "home_watch", "redirect_boot", "library", "x_server_pass"}) {
            assertFalse(k + " must stay behind", kept.containsKey(k));
        }
        for (String k : new String[]{"hide_watched", "chart_svc_netflix", "chart_country_in", "topic_markets", "market_symbols",
                "sport_teams", "people", "sets_followed", "iptv_fav", "iptv_order1", "iptv_track_a_movie:99", "marks_since", "x_theme", "iptv_seen"}) {
            assertTrue(k + " must travel", kept.containsKey(k));
        }
        assertFalse(ProfileFile.allowed("x_"));
        assertFalse(ProfileFile.allowed("iptv_user"));
        assertFalse(ProfileFile.allowed("iptv_previews_try"));
    }

    @Test
    public void theFileNeverNamesTheAccount() {
        String text = ProfileFile.encode("main", "Alex", "2026-11-29 10:00", ProfileFile.filter(stick()),
                "{\"tt1\":[\"Film " + USER + "\",\"2020\",\"90\",\"tt1\",\"US\",\"18\",1,0,5,\"\",100,\"7.1\"]}", secrets());
        assertFalse(text.contains(USER));
        assertFalse(text.contains(PASS));
        assertFalse(text.contains("iptv.example-provider.net"));
        assertFalse(text.contains("abcdefOpenSubsKey"));
        assertFalse(text.contains("1234"));
        // Continue Watching is kept, with only its logo on the IPTV server blanked.
        ProfileFile.Contents c = ProfileFile.decode(text);
        String seen = (String) c.settings.get("iptv_seen");
        assertTrue(seen.contains("\"p\":61000"));
        assertTrue(seen.contains("\"i\":\"\""));
    }

    @Test
    public void hostOfAnAddress() {
        assertEquals("iptv.example-provider.net", ProfileFile.hostOf(SERVER));
        assertEquals("1.2.3.4", ProfileFile.hostOf("http://me:pw@1.2.3.4/x"));
        assertEquals(null, ProfileFile.hostOf("not an address"));
        assertFalse(ProfileFile.secrets("abc").contains("abc"));       // too short to look for
    }

    @Test
    public void roundTripKeepsEveryTypeAndTheLibrary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hide_watched", true);
        m.put("x_theme", 2);
        m.put("marks_since", 1764000000000L);
        m.put("quiet_seconds", 30);
        m.put("cat_drama", false);
        m.put("news_keywords", "Line \"one\"\nline\ttwo \\ é 😀");
        m.put("x_scale", 1.5f);
        m.put("x_set", new HashSet<>(Arrays.asList("a", "b")));
        String lib = "{\"tt1\":[\"Amélie\",\"2001\",\"89\",\"tt1\",\"FR\",\"35,10749\",7,1700000000000,1690000000000,\"Audrey Tautou\",122,\"8.3\"]}";
        String text = ProfileFile.encode("main", "Alex", "2026-11-29 10:00", ProfileFile.filter(m), lib, secrets());
        ProfileFile.Contents c = ProfileFile.decode(text);
        assertEquals("main", c.id);
        assertEquals("Alex", c.name);
        assertEquals(Boolean.TRUE, c.settings.get("hide_watched"));
        assertEquals(2, c.settings.get("x_theme"));
        assertEquals(1764000000000L, c.settings.get("marks_since"));
        assertEquals(30, c.settings.get("quiet_seconds"));
        assertEquals(Boolean.FALSE, c.settings.get("cat_drama"));
        assertEquals("Line \"one\"\nline\ttwo \\ é 😀", c.settings.get("news_keywords"));
        assertEquals(1.5f, (Float) c.settings.get("x_scale"), 0f);
        assertEquals(new HashSet<>(Arrays.asList("a", "b")), c.settings.get("x_set"));
        assertEquals(lib, c.library);
        assertEquals(8, c.settings.size());
        // Written again, the same file.
        assertEquals(text, ProfileFile.encode(c.id, c.name, c.made, ProfileFile.filter(c.settings), c.library, secrets()));
    }

    @Test
    public void unknownVersionBrokenJsonAndOtherFilesAreRefused() {
        refused("{\"format\":\"tvhome-profile\",\"version\":2,\"settings\":{}}", "version 2");
        refused("{\"format\":\"tvhome-profile\",\"version\":1,\"settings\":{\"x_th", "damaged");
        refused("", "damaged");
        refused("{\"version\":1}", "not a profile file");
        refused("[1,2]", "not a profile file");
        refused("{\"format\":\"tvhome-profile\",\"version\":1,\"library\":[1]}", "library");
    }

    private static void refused(String text, String says) {
        try {
            ProfileFile.decode(text);
            fail("should be refused: " + text);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(says));
        }
    }

    @Test
    public void aHandEditedFileCannotSlipInTheAccountOrAPin() {
        ProfileFile.Contents c = ProfileFile.decode("{\"format\":\"tvhome-profile\",\"version\":1,\"settings\":{"
                + "\"pass\":[\"s\",\"x\"],\"pin_main\":[\"s\",\"1\"],\"os_key\":[\"s\",\"k\"],\"imported_from\":[\"s\",\"z\"],"
                + "\"hide_watched\":[\"b\",\"yes\"],\"x_theme\":[\"i\",2]}}");
        assertEquals(1, c.settings.size());
        assertEquals(2, c.settings.get("x_theme"));
    }

    @Test
    public void fingerprintIgnoresTheDateOnly() {
        Map<String, Object[]> s = ProfileFile.filter(stick());
        String a = ProfileFile.encode("main", "Alex", "2026-11-29 10:00", s, "{}", secrets());
        String b = ProfileFile.encode("main", "Alex", "2026-11-29 11:00", s, "{}", secrets());
        Map<String, Object> more = stick();
        more.put("hide_watched", true);
        String c = ProfileFile.encode("main", "Alex", "2026-11-29 11:00", ProfileFile.filter(more), "{}", secrets());
        assertEquals(ProfileFile.fingerprint(a), ProfileFile.fingerprint(b));
        assertNotEquals(ProfileFile.fingerprint(a), ProfileFile.fingerprint(c));
        assertEquals("profile-main-20261129.json", ProfileFile.fileName("main", "20261129"));
        assertEquals("profile-main-latest.json", ProfileFile.fileName("main", "latest"));
    }
}
