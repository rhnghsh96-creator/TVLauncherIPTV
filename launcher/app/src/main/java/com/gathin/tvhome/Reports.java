package com.gathin.tvhome;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Problem reports: saved by themselves when the app crashes or freezes for more than 5 seconds, and from Settings →
 * Something's wrong. A report is the time, the version, which screens were open just before (the app's own short
 * trail, not the TV's log), and where the app was stuck or what broke.
 *
 * <p>Never the TV's log: the player writes stream addresses there, and an Xtream address holds the account. Every
 * line of a report is scrubbed anyway: any web address loses everything after its host's first part, and anything
 * that looks like a username or password is replaced. Reports stay on the TV (the newest 10, in the app's own
 * folder that adb can read), nothing is uploaded.
 */
final class Reports {
    private Reports() {
    }

    private static final String TAG = "Reports";
    private static final int KEEP = 10, TRAIL = 60;
    private static final ArrayDeque<String> trail = new ArrayDeque<>();
    private static volatile Context app;

    static void start(Application a) {
        app = a;
        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                SafeMode.crashed(a);                // first: three in ten minutes and Home opens safe mode
            } catch (Throwable ignored) {
            }
            try {
                save("crash", "Crashed on thread " + t.getName(), stack(e));
            } catch (Throwable ignored) {
                // a report must never stop the crash being handled as before
            }
            if (before != null) before.uncaughtException(t, e);
        });
        a.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity x) { note("open " + x.getClass().getSimpleName()); }
            @Override public void onActivityPaused(Activity x) { note("leave " + x.getClass().getSimpleName()); }
            @Override public void onActivityCreated(Activity x, Bundle b) {}
            @Override public void onActivityStarted(Activity x) {}
            @Override public void onActivityStopped(Activity x) {}
            @Override public void onActivitySaveInstanceState(Activity x, Bundle b) {}
            @Override public void onActivityDestroyed(Activity x) {}
        });
        watchForFreezes();
    }

    /** One line in the trail (a screen opened, a choice made). Scrubbed when written. */
    static void note(String what) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + scrub(what);
        synchronized (trail) {
            trail.addLast(line);
            while (trail.size() > TRAIL) trail.removeFirst();
        }
    }

    /** A freeze: the main thread hasn't answered for 5 s. Reported once per freeze, with where it was stuck. */
    private static void watchForFreezes() {
        final Handler main = new Handler(Looper.getMainLooper());
        Thread w = new Thread(() -> {
            // uptimeMillis: stops while the TV sleeps and never jumps when the clock is set, so waking from sleep
            // isn't taken for a freeze of hours.
            final java.util.concurrent.atomic.AtomicLong answered = new java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.uptimeMillis());
            boolean told = false;
            while (true) {
                main.post(() -> answered.set(android.os.SystemClock.uptimeMillis()));
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
                long late = android.os.SystemClock.uptimeMillis() - answered.get();
                if (late > 5000 && !told) {
                    told = true;
                    StringBuilder sb = new StringBuilder();
                    for (StackTraceElement s : Looper.getMainLooper().getThread().getStackTrace()) sb.append("  at ").append(s).append('\n');
                    save("freeze", "The app stopped answering for " + late / 1000 + " s", sb.toString());
                } else if (late < 2000) {
                    told = false;
                }
            }
        }, "freeze-watch");
        w.setDaemon(true);
        w.setPriority(Thread.MIN_PRIORITY);
        w.start();
    }

    /** Settings → Something's wrong: saves what's open now. Returns how many reports are kept. */
    static int saveNow(String where) {
        StringBuilder sb = new StringBuilder();
        for (StackTraceElement s : Looper.getMainLooper().getThread().getStackTrace()) sb.append("  at ").append(s).append('\n');
        save("asked", "Saved from Settings on " + where, sb.toString());
        return count();
    }

    /** The newest report on this TV, or null. */
    static File newest() {
        File d = dir();
        File[] all = d == null ? null : d.listFiles();
        if (all == null || all.length == 0) return null;
        File best = all[0];
        for (File f : all) if (f.lastModified() > best.lastModified()) best = f;
        return best;
    }

    static int count() {
        File[] f = dir() == null ? null : dir().listFiles();
        return f == null ? 0 : f.length;
    }

    private static File dir() {
        Context c = app;
        if (c == null) return null;
        File base = c.getExternalFilesDir(null);          // readable over adb, private to the app otherwise
        if (base == null) base = c.getFilesDir();
        return new File(base, "reports");
    }

    static synchronized void save(String kind, String what, String details) {
        File d = dir();
        if (d == null) return;
        d.mkdirs();
        StringBuilder sb = new StringBuilder();
        sb.append("Problem report (").append(kind).append(")\n");
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(new Date())).append('\n');
        sb.append("Version ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append("), build ").append(BuildConfig.WHO).append('\n');
        sb.append("Fire OS ").append(android.os.Build.VERSION.RELEASE).append(", ").append(android.os.Build.MODEL).append("\n\n");
        sb.append(scrub(what)).append("\n\n").append(scrub(details)).append("\nWhat happened just before:\n");
        synchronized (trail) {
            for (String t : trail) sb.append("  ").append(t).append('\n');
        }
        // Then the account's own words, wherever they are (a host in "Unable to resolve host ..." has no link).
        String text = hide(sb.toString(), accountWords());
        String name = kind + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".txt";
        try (FileOutputStream o = new FileOutputStream(new File(d, name))) {
            o.write(text.getBytes("UTF-8"));
        } catch (Exception e) {
            Log.w(TAG, "save: " + e.getClass().getSimpleName());
        }
        File[] all = d.listFiles();
        if (all != null && all.length > KEEP) {
            Arrays.sort(all, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
            for (int i = 0; i < all.length - KEEP; i++) all[i].delete();
        }
    }

    /** The IPTV server (and its host), user name and password, and the subtitles key; read, never written out. */
    private static java.util.List<String> accountWords() {
        Context c = app;
        if (c == null) return new java.util.ArrayList<>();
        try {
            android.content.SharedPreferences account = Xtream.prefs(c);
            return ProfileFile.secrets(account.getString("server", ""), account.getString("user", ""),
                    account.getString("pass", ""), Profiles.prefs(c).getString("os_key", ""));
        } catch (RuntimeException e) {
            return new java.util.ArrayList<>();
        }
    }

    /** Every listed word replaced, ignoring case; the longest first, so a host inside a server address goes too. */
    static String hide(String text, java.util.List<String> words) {
        java.util.List<String> w = new java.util.ArrayList<>(words);
        java.util.Collections.sort(w, (a, b) -> b.length() - a.length());
        for (String x : w) {
            if (x == null || x.length() < 4) continue;
            text = Pattern.compile(Pattern.quote(x), Pattern.CASE_INSENSITIVE).matcher(text).replaceAll("<hidden>");
        }
        return text;
    }

    private static String stack(Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        return w.toString();
    }

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?|rtmp|rtsp)://[^\\s\"'<>]+");
    private static final Pattern XTREAM = Pattern.compile("(?i)/(live|movie|series|timeshift)/[^/\\s]+/[^/\\s]+/");
    private static final Pattern SECRET = Pattern.compile("(?i)\\b(user(name)?|pass(word)?|pwd|token|key|auth)\\s*[=:]\\s*[^\\s&;,\"']+");
    private static final Pattern IP = Pattern.compile("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?\\b");
    /** IPv6: four colons or more, or a "::" (a clock time, 10:15:22, has two and none). */
    private static final Pattern IP6 = Pattern.compile("(?i)(?<![\\w:])(?:(?:[0-9a-f]{1,4}:){4,7}[0-9a-f]{1,4}|[0-9a-f]{0,4}::(?:[0-9a-f]{1,4}:?){1,7})(?![\\w:])");

    /**
     * Takes out anything that could be the IPTV account or where it lives: whole web addresses (kept only as
     * "&lt;link&gt;"), Xtream path parts, name=value secrets and network addresses.
     */
    static String scrub(String s) {
        if (s == null) return "";
        String out = XTREAM.matcher(s).replaceAll("/$1/<account>/");
        out = URL.matcher(out).replaceAll("<link>");
        out = SECRET.matcher(out).replaceAll("$1=<hidden>");
        out = IP.matcher(out).replaceAll("<address>");
        out = IP6.matcher(out).replaceAll("<address>");
        return out;
    }
}
