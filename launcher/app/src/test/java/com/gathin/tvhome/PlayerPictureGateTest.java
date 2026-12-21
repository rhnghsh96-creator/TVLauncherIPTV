package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlayerPictureGateTest {
    @Test
    public void dolbyVisionAndUnlabelledTenBitAreLeftAlone() {
        assertFalse(PictureMode.allowed(1920, 1080, -1, "video/dolby-vision", 8));
        assertFalse(PictureMode.allowed(1920, 1080, -1, "video/hevc", 10));     // 10-bit, transfer not stated
        assertTrue(PictureMode.allowed(1920, 1080, -1, "video/avc", 8));
        assertTrue(PictureMode.allowed(1920, 1080, 3, "video/hevc", 10));       // 10-bit but stated SDR
        assertFalse(PictureMode.allowed(1920, 1080, 6, "video/hevc", 10));
    }
}
