package com.gathin.tvhome;

/**
 * Picture types for the IPTV player, the picture's twin of its sound types. Pure colour math, no Android: each
 * type is a tone curve (one value out for each brightness in, baked into a 256-step table the GPU looks up) and a
 * colour matrix (saturation and warmth). PictureView draws every frame through them in one GPU pass.
 *
 * Dynamic follows the scene: dark scenes get their shadows lifted, very bright ones their highlights rolled off,
 * eased over a second or two so the picture never pumps.
 */
final class PictureMode {

    static final String[] NAMES = {"Normal", "Dynamic: adjusts to each scene", "Bright room",
            "Cinema: dark room", "Vivid colours", "Dark scenes: lift shadows", "Warm"};
    static final int NORMAL = 0, DYNAMIC = 1, BRIGHT = 2, CINEMA = 3, VIVID = 4, SHADOWS = 5, WARM = 6;

    /** Shape of one type: what the curve and the matrix are made from. All zero / one is the picture as sent. */
    static final class Look {
        final float lift;        // 0..0.5   raises dark tones, black stays black
        final float gamma;       // <1 brighter mid tones, >1 deeper
        final float contrast;    // 0..1     S-curve around the middle
        final float rolloff;     // 0..1     softens the brightest tones (bright scenes)
        final float gain;        // overall level, 1 = as sent
        final float saturation;  // 1 = as sent, 0 = grey
        final float warmth;      // -1 cool .. 1 warm

        Look(float lift, float gamma, float contrast, float rolloff, float gain, float saturation, float warmth) {
            this.lift = lift;
            this.gamma = gamma;
            this.contrast = contrast;
            this.rolloff = rolloff;
            this.gain = gain;
            this.saturation = saturation;
            this.warmth = warmth;
        }
    }

    static final Look PLAIN = new Look(0f, 1f, 0f, 0f, 1f, 1f, 0f);

    /** The fixed look of each type. Dynamic starts plain and is moved by `Dynamic` as scenes change. */
    static Look of(int mode) {
        switch (mode) {
            case BRIGHT:  return new Look(0.12f, 0.88f, 0.08f, 0f, 1f, 1.08f, 0f);
            case CINEMA:  return new Look(0f, 1.08f, 0.15f, 0.1f, 0.95f, 0.97f, 0.3f);
            case VIVID:   return new Look(0.04f, 0.97f, 0.25f, 0f, 1f, 1.3f, 0f);
            case SHADOWS: return new Look(0.35f, 0.92f, 0f, 0f, 1f, 1.05f, 0f);
            case WARM:    return new Look(0f, 1f, 0.05f, 0f, 1f, 1.02f, 1f);
            default:      return PLAIN;
        }
    }

    /**
     * The tone curve at one brightness (0..1). Every step keeps 0 at 0 and never runs backwards, so black stays
     * black (no grey bars on films) and no tones swap places (no banding or posterised skin).
     */
    static float curve(Look l, float x) {
        float y = clamp(x);
        y = y + l.lift * 4f * y * (1f - y) * (1f - y);            // a bump in the darks, zero at both ends
        y = (float) Math.pow(clamp(y), l.gamma);
        y = y + l.contrast * (y * y * (3f - 2f * y) - y);          // towards smoothstep: deeper darks, brighter lights
        final float knee = 0.7f;
        if (y > knee && l.rolloff > 0f) {                           // past the knee the slope eases off, to 1 - rolloff
            float t = (y - knee) / (1f - knee);
            y = knee + (y - knee) * (1f - l.rolloff * 0.5f * t);
        }
        return clamp(y * l.gain);
    }

    /** The curve as a table of 256 steps (0..255), what the GPU looks up for each of red, green and blue. */
    static byte[] table(Look l) {
        byte[] out = new byte[256];
        for (int i = 0; i < 256; i++) out[i] = (byte) Math.round(curve(l, i / 255f) * 255f);
        return out;
    }

    /**
     * Saturation and warmth as one 3x3 matrix, column-major the way GLSL reads a mat3. Saturation turns around the
     * Rec.709 brightness of each pixel, so greys stay grey and brightness is kept; warmth tips red up and blue down.
     */
    static float[] matrix(Look l) {
        final float r = 0.2126f, g = 0.7152f, b = 0.0722f, s = l.saturation;
        float[] m = {                                              // rows: out red, out green, out blue
                r + (1 - r) * s, g - g * s, b - b * s,
                r - r * s, g + (1 - g) * s, b - b * s,
                r - r * s, g - g * s, b + (1 - b) * s};
        float wr = 1f + 0.06f * l.warmth, wb = 1f - 0.08f * l.warmth;
        for (int c = 0; c < 3; c++) {
            m[c] *= wr;
            m[6 + c] *= wb;
        }
        return new float[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};
    }

    /**
     * Picture types touch only ordinary (SDR) pictures up to 1080p. HDR goes to the TV untouched, so the TV
     * keeps its own HDR tone mapping; 4K would cost the stick's GPU four times the work and squeeze it to 1080p.
     */
    static boolean allowed(int width, int height, int colorTransfer) {
        boolean hdr = colorTransfer == 6 || colorTransfer == 7;     // C.COLOR_TRANSFER_ST2084 (HDR10), C.COLOR_TRANSFER_HLG
        return !hdr && Math.max(width, height) <= 1920 && Math.min(width, height) <= 1088;
    }

    /**
     * As above, also told the codec and the luma bit depth: Dolby Vision, and a 10-bit picture whose transfer the
     * stream does not state (IPTV often does not), are taken as HDR and left alone.
     */
    static boolean allowed(int width, int height, int colorTransfer, String mime, int lumaBitdepth) {
        if ("video/dolby-vision".equals(mime)) return false;
        if (colorTransfer <= 0 && lumaBitdepth > 8) return false;       // transfer unset (-1) or none: depth decides
        return allowed(width, height, colorTransfer);
    }

    /** Rec.709 brightness of one pixel, 0..1. */
    static float luma(int r, int g, int b) {
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f;
    }

    /**
     * Dynamic: a few times a second the GPU shrinks the frame to 32x18 and hands back its average brightness.
     * From that comes how much to lift the shadows or roll off the highlights, eased slowly towards it.
     */
    static final class Dynamic {
        static final float DARK = 0.20f, VERY_DARK = 0.06f;  // average brightness of a dark and a very dark scene
        static final float BRIGHT = 0.55f, VERY_BRIGHT = 0.80f;
        static final float MAX_LIFT = 0.32f, MAX_ROLLOFF = 0.35f;
        static final float BLACK = 0.02f;                    // fades to black and title cards: keep, do not chase
        static final float TAU_S = 1.0f;                     // seconds to go most of the way (63%)
        static final float MAX_STEP_PER_S = 0.25f;           // never faster than this, whatever the scene does

        float seen = -1f;                                    // eased average brightness, -1 before the first
        private final float[] last = {-1f, -1f, -1f};        // the last three measures, for their median
        float lift, rolloff;

        /** What the scene asks for: lift for dark ones, roll-off for bright ones, nothing in between. */
        static float liftFor(float mean) {
            return MAX_LIFT * clamp((DARK - mean) / (DARK - VERY_DARK));
        }

        static float rolloffFor(float mean) {
            return MAX_ROLLOFF * clamp((mean - BRIGHT) / (VERY_BRIGHT - BRIGHT));
        }

        /**
         * One new measure, `dt` seconds after the last. Three steps stop flicker: the middle of the last three
         * measures (one flash or explosion is thrown out), an easing of that, then an easing of the look, capped
         * per second (a cut from a night street to a sunny beach glides over about two seconds, never jumps).
         */
        void update(float mean, float dt) {
            if (dt <= 0f) return;
            if (mean < BLACK) return;                       // a black frame: hold what we have
            last[0] = last[1];
            last[1] = last[2];
            last[2] = mean;
            float m = median(last);
            float a = 1f - (float) Math.exp(-dt / TAU_S);
            seen = seen < 0f ? m : seen + (m - seen) * a;
            float cap = MAX_STEP_PER_S * dt;
            lift += clampStep((liftFor(seen) - lift) * a, cap);
            rolloff += clampStep((rolloffFor(seen) - rolloff) * a, cap);
        }

        /** The middle of the measures so far (ones not yet taken are -1 and left out). */
        static float median(float[] v) {
            float[] s = v.clone();
            java.util.Arrays.sort(s);
            int from = 0;
            while (from < s.length - 1 && s[from] < 0f) from++;
            return s[(from + s.length - 1) / 2 + ((s.length - from) % 2 == 0 ? 1 : 0)];
        }

        /** The look for now: a dark scene also opens the mid tones a little, a bright one calms them a little. */
        Look look() {
            return new Look(lift, 1f - lift * 0.25f + rolloff * 0.15f, 0.05f, rolloff, 1f, 1f, 0f);
        }

        /** True when the look moved enough since `before` to be worth a new table (half a step of 255). */
        static boolean changed(Look before, Look now) {
            return Math.abs(before.lift - now.lift) > 0.002f || Math.abs(before.rolloff - now.rolloff) > 0.002f;
        }
    }

    private static float clampStep(float v, float cap) {
        return Math.max(-cap, Math.min(cap, v));
    }

    static float clamp(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    // ---- which picture the TV can show ------------------------------------------------------------------

    /** Display.HdrCapabilities types, as numbers (so this stays free of Android). */
    static final int HDR_DOLBY_VISION = 1, HDR_HDR10 = 2, HDR_HLG = 3, HDR_HDR10_PLUS = 4;
    /** Media3's C.COLOR_TRANSFER_ST2084 (HDR10, HDR10+) and C.COLOR_TRANSFER_HLG. */
    static final int TRANSFER_PQ = 6, TRANSFER_HLG = 7;

    /**
     * True when the TV says it shows this kind of picture: SDR always; Dolby Vision only on a Dolby Vision TV; PQ
     * (HDR10, HDR10+) on an HDR10 or HDR10+ TV; HLG on an HLG TV. `hdr` null means the TV did not say: all allowed.
     * A picture the TV cannot show is only put behind the others; if it is all a stream has, it still plays.
     */
    static boolean tvShows(String mime, int transfer, int[] hdr) {
        if (hdr == null) return true;
        if ("video/dolby-vision".equals(mime)) return has(hdr, HDR_DOLBY_VISION);
        if (transfer == TRANSFER_PQ) return has(hdr, HDR_HDR10) || has(hdr, HDR_HDR10_PLUS);
        if (transfer == TRANSFER_HLG) return has(hdr, HDR_HLG);
        return true;
    }

    static boolean has(int[] all, int one) {
        if (all == null) return false;
        for (int x : all) if (x == one) return true;
        return false;
    }

    /** A frame rate a stream states that is worth switching the TV for (films 23.976 to 60; not 0 or nonsense). */
    static boolean statedRate(float fps) {
        return fps >= 20f && fps <= 61f;
    }

    private PictureMode() {
    }
}
