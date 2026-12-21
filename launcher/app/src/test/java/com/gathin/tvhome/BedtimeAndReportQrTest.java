package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A child's bedtime, and the problem report's short form for the QR code. */
public class BedtimeAndReportQrTest {

    @Test
    public void bedtimeRunsFromTheTimeToSixInTheMorning() {
        int bed = 20 * 60 + 30;
        assertFalse(Bedtime.due(bed, 20 * 60 + 29));
        assertTrue(Bedtime.due(bed, 20 * 60 + 30));
        assertTrue(Bedtime.due(bed, 2 * 60));
        assertFalse(Bedtime.due(bed, 6 * 60));
        assertFalse(Bedtime.due(-1, 23 * 60));
        assertEquals("8:30 PM", Bedtime.words(bed));
        assertEquals("Off", Bedtime.words(-1));
        assertEquals(19 * 60, Bedtime.next(-1));
        assertEquals(-1, Bedtime.next(22 * 60));
    }

    @Test
    public void theShortFormKeepsTheHeadTheStackTopAndTheLastScreens() throws Exception {
        StringBuilder r = new StringBuilder("Problem report (crash)\n2026-12-21 03:10:00 -0600\nVersion 3.2026.12.21.0900 (263550900), build public\nFire OS 11, AFTKRT\n\nCrashed on thread main\n\njava.lang.IllegalStateException: boom\n");
        for (int i = 0; i < 30; i++) r.append("\tat com.gathin.tvhome.Foo.bar").append(i).append("(Foo.java:").append(i).append(")\n");
        r.append("\nWhat happened just before:\n");
        for (int i = 0; i < 20; i++) r.append("  10:00:").append(i).append("  open Screen").append(i).append('\n');
        String s = ReportQr.shortForm(r.toString());
        assertTrue(s, s.startsWith("Problem report (crash)"));
        assertTrue(s, s.contains("IllegalStateException: boom"));
        assertTrue(s, s.contains("at Foo.bar0("));
        assertFalse(s, s.contains("bar5("));
        assertTrue(s, s.contains("open Screen19"));
        assertFalse(s, s.contains("open Screen16"));
        assertTrue(s.length() <= ReportQr.MOST);
        assertTrue(ReportQr.link(s).length() < 900);
    }
}
