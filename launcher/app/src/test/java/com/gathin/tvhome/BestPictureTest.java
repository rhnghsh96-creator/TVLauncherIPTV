package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;

import org.junit.Test;

public class BestPictureTest {
    @Test
    public void constantsMatchMedia3() {
        assertEquals(C.COLOR_TRANSFER_ST2084, PictureMode.TRANSFER_PQ);
        assertEquals(C.COLOR_TRANSFER_HLG, PictureMode.TRANSFER_HLG);
    }

    @Test
    public void hdrOnlyWhereTheTvSaysSo() {
        int[] hdr10 = {PictureMode.HDR_HDR10, PictureMode.HDR_HLG};
        int[] all = {PictureMode.HDR_DOLBY_VISION, PictureMode.HDR_HDR10, PictureMode.HDR_HLG, PictureMode.HDR_HDR10_PLUS};
        int[] none = {};
        assertTrue(PictureMode.tvShows("video/dolby-vision", -1, all));
        assertFalse(PictureMode.tvShows("video/dolby-vision", -1, hdr10));
        assertTrue(PictureMode.tvShows("video/hevc", PictureMode.TRANSFER_PQ, hdr10));
        assertFalse(PictureMode.tvShows("video/hevc", PictureMode.TRANSFER_PQ, none));
        assertFalse(PictureMode.tvShows("video/hevc", PictureMode.TRANSFER_HLG, none));
        assertTrue(PictureMode.tvShows("video/avc", 3, none));                      // SDR: always
        assertTrue(PictureMode.tvShows("video/dolby-vision", -1, null));             // TV did not say: allowed
    }

    @Test
    public void onlyRealFrameRatesSwitchTheTv() {
        assertTrue(PictureMode.statedRate(23.976f));
        assertTrue(PictureMode.statedRate(25f));
        assertTrue(PictureMode.statedRate(59.94f));
        assertFalse(PictureMode.statedRate(-1f));                                    // Format.NO_VALUE
        assertFalse(PictureMode.statedRate(0f));
        assertFalse(PictureMode.statedRate(90000f));
    }
}
