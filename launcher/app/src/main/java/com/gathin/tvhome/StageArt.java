package com.gathin.tvhome;

import android.content.Context;

/**
 * Stage's art, chosen in Settings (Look, Stage icon): three liquid-glass designs after the owner's admit-one ticket
 * print, drawn by tools/art/StageOptions.java. The choice is used for Stage's tile in the dock and the mark inside
 * Stage; the manifest keeps the default (Glass mark) for Fire TV's own screens.
 */
final class StageArt {
    private StageArt() {
    }

    static final String[] NAMES = {"Glass ticket", "Tilted glass ticket", "Glass mark"};
    private static final int[] BANNERS = {R.drawable.stage_banner_a, R.drawable.stage_banner_b, R.drawable.stage_banner_c};
    private static final int[] ICONS = {R.drawable.stage_icon_a, R.drawable.stage_icon_b, R.drawable.stage_icon_c};
    static final int DEFAULT = 2;

    static int pick(Context c) {
        int i = Profiles.prefs(c).getInt("stage_art", DEFAULT);
        return i >= 0 && i < NAMES.length ? i : DEFAULT;
    }

    /** Moves to the next design and returns it. */
    static int next(Context c) {
        int i = (pick(c) + 1) % NAMES.length;
        Profiles.prefs(c).edit().putInt("stage_art", i).apply();
        return i;
    }

    static int banner(Context c) {
        return BANNERS[pick(c)];
    }

    static int icon(Context c) {
        return ICONS[pick(c)];
    }
}
