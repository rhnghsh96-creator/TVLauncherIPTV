package com.gathin.tvhome;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.view.View;

/**
 * A quiet sound as the selector moves, made to sit with Fire TV's own click (which stays on); eight to choose from. Made in memory (no sound file), played at most every 70 ms so a held button gives
 * a gentle patter rather than a buzz. Switched off in More settings (Navigation sound).
 */
final class NavSound {
    private NavSound() {
    }

    private static final int RATE = NavSynth.RATE;
    /** The sounds to choose from (Settings, Look, Navigation sound): original sounds made here, none copied. */
    static final String[] STYLES = NavSynth.NAMES;
    private static final AudioTrack[] tracks = new AudioTrack[STYLES.length];
    private static long lastAt;
    /** When a D-pad or OK key last went down: focus that moves without one (the screen building itself) stays silent. */
    private static volatile long keyAt = -1_000_000L;

    /** Call when a key goes down (an activity's dispatchKeyEvent; UiAudit.attach does it for every checked screen). */
    static void keyPressed() {
        keyAt = android.os.SystemClock.uptimeMillis();
        IptvStore.userActive();               // the person is using the TV: background picture fetching steps aside
    }

    /** True for the keys that move the selector. */
    static boolean movesFocus(int keyCode) {
        switch (keyCode) {
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
            case android.view.KeyEvent.KEYCODE_DPAD_CENTER:
            case android.view.KeyEvent.KEYCODE_ENTER:
                return true;
            default:
                return false;
        }
    }

    /** Whether a key at `keyAt` is recent enough, at `now`, to have caused a focus move. */
    static boolean recentKey(long keyAt, long now) {
        return now - keyAt >= 0 && now - keyAt <= 150;
    }

    static int style(android.content.SharedPreferences p) {
        return Math.max(0, Math.min(STYLES.length - 1, p.getInt("tick_style", 0)));
    }

    /** One sound's samples (made in NavSynth, which can also write them as WAV files). */
    static short[] samples(int style) {
        return NavSynth.samples(style);
    }

    /** The old name, kept for the tests: the current default sound. */
    static short[] tick() {
        return samples(0);
    }

    private static synchronized AudioTrack track(int style) {
        if (tracks[style] != null) return tracks[style];
        try {
            short[] s = samples(style);
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(s.length * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
            t.write(s, 0, s.length);
            tracks[style] = t;
        } catch (Throwable e) {
            tracks[style] = null;
        }
        return tracks[style];
    }

    static void play(android.content.Context c) {
        android.content.SharedPreferences p = Profiles.prefs(c);
        if (!Extras.on(p, "x_tick")) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (!recentKey(keyAt, now)) return;
        long gap = now - lastAt;
        if (gap < 70) return;
        lastAt = now;
        // Held down (moves in quick succession) the sound gets softer, as on a TV whose focus is swept fast.
        play(style(p), gap < 180 ? 0.55f : 1f);
    }

    /** Plays one sound now (a preview in settings, or a move). */
    /** All the sounds a good deal softer than they were made (the owner asked for less): about -7 dB. */
    static final float LEVEL = 0.45f;

    static void play(int style, float volume) {
        AudioTrack t = track(style);
        if (t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.setVolume(volume * LEVEL);
            t.play();
        } catch (Throwable e) {
            drop(style, t);          // a dead track would stay silent for good: the next tick makes a new one
        }
    }

    private static synchronized void drop(int style, AudioTrack t) {
        if (tracks[style] == t) tracks[style] = null;
        try {
            t.release();
        } catch (Throwable ignored) {
        }
    }

    /** Ticks whenever the selector moves to another view on this screen. */
    static void attach(final Activity a) {
        // The first tick would build its AudioTrack in the middle of a key press: made now, off the main thread.
        final android.content.SharedPreferences p = Profiles.prefs(a);
        if (Extras.on(p, "x_tick")) {
            final int style = style(p);
            Ui.work(() -> track(style));
        }
        View root = a.getWindow().getDecorView();
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (was != null && now != null && was != now && a.hasWindowFocus()) play(a);
        });
    }
}
