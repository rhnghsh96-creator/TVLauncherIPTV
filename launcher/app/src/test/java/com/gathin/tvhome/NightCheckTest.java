package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** The overnight channel check's rules. */
public class NightCheckTest {

    @Test
    public void aDifferentSliceEachNightWrapping() {
        List<Integer> all = Arrays.asList(0, 1, 2, 3, 4);
        assertEquals(Arrays.asList(3, 4, 0), NightCheck.slice(all, 3, 3));
        assertEquals(all.size(), NightCheck.slice(all, 0, 15).size());
        assertTrue(NightCheck.slice(Arrays.<Integer>asList(), 2, 15).isEmpty());
    }

    @Test
    public void aBadNightIsThrownAwayAndTwoFailuresMark() {
        assertTrue(NightCheck.believable(10, 5));
        assertFalse(NightCheck.believable(10, 6));
        assertFalse(NightCheck.believable(0, 0));
        assertEquals(1, NightCheck.streak(0, false));
        assertEquals(2, NightCheck.streak(1, false));
        assertEquals(0, NightCheck.streak(5, true));
    }

    @Test
    public void tsAndPlaylistsLookLikeStreamsAndErrorsDont() {
        byte[] ts = new byte[188 * 4];
        for (int i = 5; i < ts.length; i += 188) ts[i] = 0x47;
        assertTrue(NightCheck.looksLikeStream(ts, ts.length));
        byte[] m3u = "#EXTM3U\n#EXT-X-VERSION:3".getBytes();
        assertTrue(NightCheck.looksLikeStream(m3u, m3u.length));
        byte[] html = "<html>Account expired</html>".getBytes();
        assertFalse(NightCheck.looksLikeStream(html, html.length));
        assertFalse(NightCheck.looksLikeStream(new byte[10], 0));
    }
}
