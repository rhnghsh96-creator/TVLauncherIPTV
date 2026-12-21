package com.gathin.tvhome;

import android.os.SystemClock;
import android.view.View;

/**
 * The "Day and night" wallpaper: one lake-and-mountains scene in four lights (dawn, day, dusk, night), shown by
 * the local time. The four pictures are original art drawn in code by tools/art/Scene.java (no photographs, no
 * licence needed); the picker cards come from tools/art/Thumbs.java.
 *
 * With sunrise and sunset known from the weather place (Weather keeps them as "wx_rise" / "wx_set", e.g.
 * "6:42 AM"), dawn runs from an hour before sunrise to 90 minutes after it, dusk from 90 minutes before sunset to
 * an hour after it. Without them: dawn 6-9, day 9-17, dusk 17-20, night 20-6.
 */
final class DayNight {
    static final int DAWN = 0, DAY = 1, DUSK = 2, NIGHT = 3;
    static final int[] LIGHTS = {R.drawable.dn_dawn, R.drawable.dn_day, R.drawable.dn_dusk, R.drawable.dn_night};

    private DayNight() {
    }

    /** The light for this minute of the day (0..1439), given sunrise and sunset in minutes, or -1 if unknown. */
    static int light(int minute, int rise, int set) {
        int dawnFrom, dayFrom, duskFrom, nightFrom;
        if (rise < 3 * 60 || rise > 10 * 60 + 30 || set < 15 * 60 || set > 22 * 60 + 30) {
            dawnFrom = 6 * 60; dayFrom = 9 * 60; duskFrom = 17 * 60; nightFrom = 20 * 60;
        } else {
            dawnFrom = rise - 60; dayFrom = rise + 90; duskFrom = set - 90; nightFrom = set + 60;
        }
        if (minute >= nightFrom || minute < dawnFrom) return NIGHT;
        if (minute < dayFrom) return DAWN;
        if (minute < duskFrom) return DAY;
        return DUSK;
    }

    /** "6:42 AM", "7 PM" or "18:05" as minutes after midnight; -1 if it is not a time. */
    static int minutes(String s) {
        if (s == null) return -1;
        s = s.trim().toUpperCase(java.util.Locale.US);
        boolean pm = s.endsWith("PM"), am = s.endsWith("AM");
        if (pm || am) s = s.substring(0, s.length() - 2).trim();
        try {
            int colon = s.indexOf(':');
            int h = Integer.parseInt(colon < 0 ? s : s.substring(0, colon));
            int m = colon < 0 ? 0 : Integer.parseInt(s.substring(colon + 1));
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            if (pm && h < 12) h += 12;
            if (am && h == 12) h = 0;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The picture for now, for the profile whose preferences these are. */
    static int pictureNow(android.content.SharedPreferences p) {
        java.util.Calendar now = java.util.Calendar.getInstance();
        int m = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE);
        return LIGHTS[light(m, minutes(p.getString("wx_rise", "")), minutes(p.getString("wx_set", "")))];
    }

    static boolean isLight(int res) {
        for (int r : LIGHTS) if (r == res) return true;
        return false;
    }

    /** The moving version needs the stronger stick (Fire OS 8 and later) and is never offered in Lite mode. */
    static boolean liveCapable() {
        return android.os.Build.VERSION.SDK_INT >= 30;
    }

    /**
     * The live wallpaper: a very slow drift and breathing zoom of the picture (a Ken Burns move), done with the
     * view's own scale and translation, so each frame only recomposes the screen and redraws nothing. 20 frames
     * a second is plenty for a movement of a pixel or two a second. While anything covers the home screen (an
     * app, the Control Center, a side page, search) it holds still and checks again twice a second.
     */
    static final class Drift implements Runnable {
        private static final long FRAME_MS = 50;
        private final View v;
        private final java.util.function.BooleanSupplier covered;
        private boolean on, posted;
        /** Seconds of movement so far, and how far into the gentle start (0..1). */
        private double t, ease;
        private long last;

        Drift(View v, java.util.function.BooleanSupplier covered) {
            this.v = v;
            this.covered = covered;
        }

        void set(boolean want) {
            if (want == on) return;
            on = want;
            v.removeCallbacks(this);
            posted = false;
            last = 0;
            if (on) {
                ease = 0;
                post(FRAME_MS);
            } else {
                v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(900);
            }
        }

        /** The home screen went out of view: no frames until it is back. */
        void pause() {
            v.removeCallbacks(this);
            posted = false;
            last = 0;
        }

        void resume() {
            if (on && !posted) post(FRAME_MS);
        }

        private void post(long ms) {
            posted = true;
            v.postDelayed(this, ms);
        }

        @Override
        public void run() {
            posted = false;
            if (!on) return;
            if (covered.getAsBoolean() || v.getWidth() == 0) {
                last = 0;
                post(500);
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (last != 0) {
                double dt = Math.min(0.2, (now - last) / 1000.0);
                t += dt;
                ease = Math.min(1, ease + dt / 4);           // starts over four seconds, never with a jump
            }
            last = now;
            double e = ease * ease * (3 - 2 * ease);
            double s = 1.05 + 0.015 * Math.sin(2 * Math.PI * t / 170);     // 3.5% .. 6.5% larger
            double room = (s - 1) / 2;                                      // what may move without an edge showing
            double tx = v.getWidth() * room * 0.8 * Math.sin(2 * Math.PI * t / 130);
            double ty = v.getHeight() * room * 0.6 * Math.sin(2 * Math.PI * t / 205 + 1.3);
            float sc = (float) (1 + (s - 1) * e);
            v.setScaleX(sc);
            v.setScaleY(sc);
            v.setTranslationX((float) (tx * e));
            v.setTranslationY((float) (ty * e));
            post(FRAME_MS);
        }
    }
}
