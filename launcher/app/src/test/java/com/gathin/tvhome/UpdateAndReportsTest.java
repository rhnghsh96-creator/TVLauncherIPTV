package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The safety rules of updates and problem reports that don't need a TV. */
public class UpdateAndReportsTest {

    @Test
    public void reportsNeverKeepTheAccount() {
        String line = "Opening http://line.example-tv.xyz:8080/live/viewer1/s3cretPass/12345.ts then "
                + "player_api.php?username=viewer1&password=s3cretPass from 10.1.2.3:5555";
        String s = Reports.scrub(line);
        assertFalse(s, s.contains("viewer1"));
        assertFalse(s, s.contains("s3cretPass"));
        assertFalse(s, s.contains("example-tv"));
        assertFalse(s, s.contains("10.1.2"));
        String path = Reports.scrub("stuck at /movie/abc/def/99.mkv");
        assertEquals("stuck at /movie/<account>/99.mkv", path);
        assertTrue(Reports.scrub("password: hunter2").contains("<hidden>"));
        assertEquals("open IptvActivity", Reports.scrub("open IptvActivity"));
    }

    @Test
    public void theAccountsOwnWordsAreHiddenEvenWithoutALink() {
        java.util.List<String> words = ProfileFile.secrets("http://line.example-tv.xyz:8080", "viewer1", "s3cretPass", "");
        String r = Reports.hide("java.net.UnknownHostException: Unable to resolve host \"LINE.EXAMPLE-TV.XYZ\" for viewer1", words);
        assertFalse(r, r.toLowerCase(java.util.Locale.ROOT).contains("example-tv"));
        assertFalse(r, r.contains("viewer1"));
        assertTrue(Reports.scrub("from fe80::1c2b:3a4d:5e6f:7788 now").contains("<address>"));
        assertEquals("open IptvActivity at 10:15:22", Reports.scrub("open IptvActivity at 10:15:22"));
    }

    @Test
    public void sameSignersMeansTheSameSetOfKeys() {
        android.content.pm.Signature[] none = new android.content.pm.Signature[0];
        assertFalse(Updater.sameSigners(null, null));
        assertFalse(Updater.sameSigners(none, none));
    }
}
