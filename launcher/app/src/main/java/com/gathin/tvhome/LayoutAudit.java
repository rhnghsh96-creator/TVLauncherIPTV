package com.gathin.tvhome;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.util.HashSet;
import java.util.Set;

/**
 * A layout check for testing on the TV, off unless switched on over adb: `adb shell setprop debug.tvhome.audit 1`
 * (and the app restarted). While on, every 1.5 s it walks the screen in front and logs, under the tag LayoutAudit:
 * <ul>
 *   <li>CUT: a button whose words end in "…" or don't fit, or a button partly outside its card or the screen;</li>
 *   <li>PALE: a selected (white) thing with words too light to read on it;</li>
 *   <li>SPILL: a list that can draw outside its own box (over a heading), because nothing clips it;</li>
 *   <li>OVERLAP: two pieces of text drawn on top of each other.</li>
 * </ul>
 * Each finding is logged once per screen. Off, it costs nothing: it is never started.
 */
final class LayoutAudit implements Application.ActivityLifecycleCallbacks {

    private static final String TAG = "LayoutAudit";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> told = new HashSet<>();
    private Activity front;

    static void startIfAsked(Application app) {
        if (!"1".equals(prop("debug.tvhome.audit"))) return;
        Log.i(TAG, "on");
        app.registerActivityLifecycleCallbacks(new LayoutAudit());
    }

    private static String prop(String name) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            return (String) c.getMethod("get", String.class).invoke(null, name);
        } catch (Throwable t) {
            return "";
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Activity a = front;
            if (a == null) return;
            try {
                check(a.getClass().getSimpleName(), a.getWindow().getDecorView());
            } catch (Throwable t) {
                Log.w(TAG, "check failed", t);
            }
            main.postDelayed(this, 1500);
        }
    };

    @Override public void onActivityResumed(Activity a) {
        front = a;
        main.removeCallbacks(tick);
        main.postDelayed(tick, 1200);
    }

    @Override public void onActivityPaused(Activity a) {
        if (front == a) front = null;
        main.removeCallbacks(tick);
    }

    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    @Override public void onActivityDestroyed(Activity a) {}

    private void check(String screen, View root) {
        for (String f : LayoutChecker.check(root)) say(screen, f);
    }

    private void say(String screen, String finding) {
        if (told.add(screen + finding)) Log.w(TAG, screen + " · " + finding);
    }
}
