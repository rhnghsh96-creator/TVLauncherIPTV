package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Picture types: the curves, the colour matrix, which streams get them, and how Dynamic follows the scene. */
public class FeatPictureTest {

    private static float[] apply(float[] colMajor, float r, float g, float b) {
        return new float[]{colMajor[0] * r + colMajor[3] * g + colMajor[6] * b,
                colMajor[1] * r + colMajor[4] * g + colMajor[7] * b,
                colMajor[2] * r + colMajor[5] * g + colMajor[8] * b};
    }

    @Test
    public void normalLeavesThePictureAsSent() {
        PictureMode.Look l = PictureMode.of(PictureMode.NORMAL);
        for (int i = 0; i <= 255; i++) assertEquals(i, PictureMode.table(l)[i] & 255);
        assertArrayEquals(new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1}, PictureMode.matrix(l), 1e-6f);
    }

    @Test
    public void everyCurveKeepsBlackAndNeverRunsBackwards() {
        for (int m = 0; m < PictureMode.NAMES.length; m++) {
            PictureMode.Look l = PictureMode.of(m);
            assertEquals("black, mode " + m, 0f, PictureMode.curve(l, 0f), 1e-6f);
            float last = -1f;
            for (int i = 0; i <= 1000; i++) {
                float y = PictureMode.curve(l, i / 1000f);
                assertTrue("mode " + m + " at " + i, y >= last - 1e-6f);
                assertTrue(y >= 0f && y <= 1f);
                last = y;
            }
        }
    }

    @Test
    public void eachTypeDoesWhatItsNameSays() {
        float mid = PictureMode.curve(PictureMode.PLAIN, 0.4f);
        assertTrue("bright room lifts mid tones", PictureMode.curve(PictureMode.of(PictureMode.BRIGHT), 0.4f) > mid + 0.03f);
        assertTrue("cinema deepens mid tones", PictureMode.curve(PictureMode.of(PictureMode.CINEMA), 0.4f) < mid);
        PictureMode.Look shadows = PictureMode.of(PictureMode.SHADOWS);
        assertTrue("shadows: a dark tone comes up clearly", PictureMode.curve(shadows, 0.1f) > 0.17f);
        assertTrue("shadows: highlights barely move", Math.abs(PictureMode.curve(shadows, 0.95f) - 0.95f) < 0.02f);
        PictureMode.Look vivid = PictureMode.of(PictureMode.VIVID);
        float[] red = apply(PictureMode.matrix(vivid), 0.8f, 0.3f, 0.3f);
        assertTrue("vivid: colours fuller", red[0] - red[1] > 0.5f * 1.2f);
        float[] grey = apply(PictureMode.matrix(PictureMode.of(PictureMode.WARM)), 0.5f, 0.5f, 0.5f);
        assertTrue("warm: grey leans red, away from blue", grey[0] > grey[1] && grey[1] > grey[2]);
    }

    @Test
    public void saturationKeepsGreysGrey() {
        float[] grey = apply(PictureMode.matrix(PictureMode.of(PictureMode.VIVID)), 0.5f, 0.5f, 0.5f);
        assertEquals(0.5f, grey[0], 1e-5f);
        assertEquals(0.5f, grey[1], 1e-5f);
        assertEquals(0.5f, grey[2], 1e-5f);
    }

    @Test
    public void onlySdrUpTo1080pGetsPictureTypes() {
        assertTrue(PictureMode.allowed(1920, 1080, 3));            // SDR HD
        assertTrue(PictureMode.allowed(1280, 720, -1));            // transfer unknown: IPTV often does not say
        assertTrue(PictureMode.allowed(1920, 1088, 3));            // H.264 padded height
        assertFalse(PictureMode.allowed(3840, 2160, 3));           // 4K
        assertFalse(PictureMode.allowed(1920, 1080, 6));           // HDR10
        assertFalse(PictureMode.allowed(1920, 1080, 7));           // HLG
    }

    @Test
    public void dynamicAsksNothingOfAnOrdinaryScene() {
        assertEquals(0f, PictureMode.Dynamic.liftFor(0.35f), 0f);
        assertEquals(0f, PictureMode.Dynamic.rolloffFor(0.35f), 0f);
        assertEquals(PictureMode.Dynamic.MAX_LIFT, PictureMode.Dynamic.liftFor(0.03f), 1e-6f);
        assertEquals(PictureMode.Dynamic.MAX_ROLLOFF, PictureMode.Dynamic.rolloffFor(0.95f), 1e-6f);
    }

    @Test
    public void dynamicLiftsADarkSceneSlowlyThenFully() {
        PictureMode.Dynamic d = new PictureMode.Dynamic();
        d.update(0.06f, 0.5f);
        assertTrue("half a second in: only begun", d.lift > 0f && d.lift < 0.15f);
        for (int i = 0; i < 20; i++) d.update(0.06f, 0.5f);
        assertEquals(PictureMode.Dynamic.MAX_LIFT, d.lift, 0.01f);
        assertTrue("the dark scene is brighter", PictureMode.curve(d.look(), 0.1f) > 0.15f);
        assertEquals("black stays black", 0f, PictureMode.curve(d.look(), 0f), 1e-6f);
    }

    @Test
    public void dynamicCalmsAVeryBrightScene() {
        PictureMode.Dynamic d = new PictureMode.Dynamic();
        for (int i = 0; i < 20; i++) d.update(0.85f, 0.5f);
        assertTrue(d.rolloff > 0.3f);
        assertEquals(0f, d.lift, 1e-6f);
        assertTrue("highlights come down", PictureMode.curve(d.look(), 1f) < 0.96f);
        assertTrue("but stay bright", PictureMode.curve(d.look(), 1f) > 0.85f);
    }

    @Test
    public void dynamicNeverJumpsOnACut() {
        PictureMode.Dynamic d = new PictureMode.Dynamic();
        for (int i = 0; i < 20; i++) d.update(0.05f, 0.5f);         // a night scene, fully lifted
        float before = d.lift;
        d.update(0.85f, 0.5f);                                      // cut to a sunny beach
        assertTrue("half a second: at most an eighth of the way", before - d.lift <= PictureMode.Dynamic.MAX_STEP_PER_S * 0.5f + 1e-6f);
        float t = 0.5f;
        while (d.lift > before * 0.1f && t < 10) {
            d.update(0.85f, 0.5f);
            t += 0.5f;
        }
        assertTrue("nine tenths of the way in 1 to 3.5 seconds, not at once: " + t, t >= 1f && t <= 3.5f);
    }

    @Test
    public void dynamicIgnoresOneFlashAndHoldsOnBlack() {
        PictureMode.Dynamic d = new PictureMode.Dynamic();
        for (int i = 0; i < 20; i++) d.update(0.08f, 0.5f);
        float lift = d.lift;
        d.update(0.9f, 0.5f);                                       // an explosion, one measure long
        assertTrue("one flash moves it little", lift - d.lift < 0.06f);
        float now = d.lift;
        for (int i = 0; i < 6; i++) d.update(0.0f, 0.5f);           // fade to black
        assertEquals("black frames change nothing", now, d.lift, 0f);
    }

    @Test
    public void medianOfTheMeasuresSoFar() {
        assertEquals(0.3f, PictureMode.Dynamic.median(new float[]{-1f, -1f, 0.3f}), 0f);
        assertEquals(0.5f, PictureMode.Dynamic.median(new float[]{-1f, 0.3f, 0.5f}), 0f);   // two: the later-sorted
        assertEquals(0.1f, PictureMode.Dynamic.median(new float[]{0.1f, 0.9f, 0.1f}), 0f);
    }

    @Test
    public void smallChangesDoNotRedrawTheTable() {
        PictureMode.Look a = new PictureMode.Look(0.1f, 1f, 0f, 0f, 1f, 1f, 0f);
        assertFalse(PictureMode.Dynamic.changed(a, new PictureMode.Look(0.101f, 1f, 0f, 0f, 1f, 1f, 0f)));
        assertTrue(PictureMode.Dynamic.changed(a, new PictureMode.Look(0.11f, 1f, 0f, 0f, 1f, 1f, 0f)));
    }
}
