package com.gathin.tvhome;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

/**
 * Sleep timer for the top bar: Off -> 30 -> 60 -> 90 minutes -> Off.
 * When it fires it pauses whatever is playing (a media Pause key, no permission needed) and asks the shell
 * helper (ShellMain) to put the TV to sleep. If the helper is not running the TV stays on, paused.
 */
final class SleepTimer {

    private static final int[] STEPS = {0, 30, 60, 90};
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static long fireAt;          // SystemClock.elapsedRealtime(), 0 = off
    private static Runnable pending;

    private SleepTimer() {
    }

    static void cycle(Context ctx) {
        int left = minutesLeft(), next = 0;
        for (int s : STEPS) {
            if (s > left) { next = s; break; }
        }
        set(ctx, next);
    }

    /** Sets the timer to exactly `minutes` from now; 0 turns it off. */
    static void set(Context ctx, int minutes) {
        if (pending != null) handler.removeCallbacks(pending);
        pending = null;
        fireAt = 0;
        if (minutes <= 0) return;
        final Context app = ctx.getApplicationContext();
        watchScreen(app);
        fireAt = SystemClock.elapsedRealtime() + minutes * 60_000L;
        // Checked against the clock every half minute at most: the handler's own clock stops while the stick
        // is suspended, so one long delay could run late.
        pending = new Runnable() {
            @Override
            public void run() {
                if (pending != this || fireAt == 0) return;
                long left = fireAt - SystemClock.elapsedRealtime();
                if (left <= 0) fire(app);
                else handler.postDelayed(this, Math.min(left, 30_000L));
            }
        };
        handler.postDelayed(pending, Math.min(minutes * 60_000L, 30_000L));
    }

    private static boolean watching;

    /** The TV going to sleep by any other means ends the timer: it must not fire into the next evening. */
    private static void watchScreen(Context app) {
        if (watching) return;
        watching = true;
        app.registerReceiver(new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, android.content.Intent i) {
                if (pending != null) handler.removeCallbacks(pending);
                pending = null;
                fireAt = 0;
            }
        }, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF));
    }

    static int minutesLeft() {
        if (fireAt == 0) return 0;
        return (int) Math.max(1, Math.round((fireAt - SystemClock.elapsedRealtime()) / 60000.0));
    }

    static String label() {
        int m = minutesLeft();
        return m == 0 ? "Sleep timer: off" : "Sleep timer: " + m + " min";
    }

    /** Sleep right away (the Control Center's "Sleep now"). */
    static void now(Context ctx) {
        if (pending != null) handler.removeCallbacks(pending);
        fire(ctx.getApplicationContext());
    }

    private static void fire(Context app) {
        fireAt = 0;
        pending = null;
        IptvPlayer.pauseForSleep();          // this app's own player has no media session to take the key
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
        // The shell helper (ShellMain) watches for this line and sends the Sleep key. Without the helper the TV
        // stays on with playback paused.
        Log.i("TvHomeCmd", "sleep-now");
    }
}
