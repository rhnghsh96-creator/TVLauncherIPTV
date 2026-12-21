package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * A child's bedtime (Settings → Profiles → the child's profile → Bedtime). From that time until 6 in the morning the
 * child's profile plays nothing: the player stops, Stage closes, and Home asks who is watching (leaving a child's
 * profile already needs the grown-ups' Kids lock PIN). Off unless a grown-up sets it.
 */
final class Bedtime {
    private Bedtime() {
    }

    /** The choices, minutes after midnight; -1 is off. */
    static final int[] TIMES = {-1, 19 * 60, 19 * 60 + 30, 20 * 60, 20 * 60 + 30, 21 * 60, 21 * 60 + 30, 22 * 60};
    static final int WAKE = 6 * 60;

    static String words(int minutes) {
        if (minutes < 0) return "Off";
        int h = minutes / 60, m = minutes % 60;
        return (h > 12 ? h - 12 : h) + ":" + (m < 10 ? "0" : "") + m + (h >= 12 ? " PM" : " AM");
    }

    /** Past bedtime and before 6 am. */
    static boolean due(int bed, int now) {
        if (bed < 0) return false;
        return now >= bed || now < WAKE;
    }

    static int of(SharedPreferences profile) {
        return profile.getInt("bedtime", -1);
    }

    /** The next choice after the current one (OK on the row steps through them). */
    static int next(int current) {
        for (int i = 0; i < TIMES.length; i++) if (TIMES[i] == current) return TIMES[(i + 1) % TIMES.length];
        return TIMES[0];
    }

    /** True when the profile watching now is a child's and it is past its bedtime. */
    static boolean now(Context c) {
        if (!Profiles.kid(c)) return false;
        java.util.Calendar t = java.util.Calendar.getInstance();
        return due(of(Profiles.prefs(c)), t.get(java.util.Calendar.HOUR_OF_DAY) * 60 + t.get(java.util.Calendar.MINUTE));
    }
}
