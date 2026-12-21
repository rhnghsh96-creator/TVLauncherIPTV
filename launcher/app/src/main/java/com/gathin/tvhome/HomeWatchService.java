package com.gathin.tvhome;

import android.app.Notification;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Home redirect for Fire OS builds that erase third-party accessibility services (seen on Fire OS 6.7.1.1,
 * Fire TV Stick 4K 1st gen), where HomeRedirectService can never start.
 *
 * Reads the system log for the line ActivityManager writes when the Home key starts Amazon's home screen:
 *   START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME] ... cmp=com.amazon.tv.launcher/...} from uid 1000
 * and opens this launcher over it. Amazon's launcher starting its own home screen (uid of the launcher, e.g. on
 * the way into Settings) is left alone, so Settings keeps working.
 *
 * Needs READ_LOGS, granted over adb:  pm grant com.gathin.tvhome android.permission.READ_LOGS
 * No root, nothing disabled. Turn off from the launcher (Menu on the Settings button) or by uninstalling.
 */
public class HomeWatchService extends Service {

    private static final String TAG = "HomeWatch";
    private static final String PREFS = "tvhome";
    private static final String PREF_ON = "home_watch";

    private volatile boolean running;
    private Process logcat;
    /**
     * Which start of the service the running threads belong to. A quick off/on makes a second service object while the
     * first one's threads are still winding down; only the newest generation may keep a watcher going.
     */
    private static final java.util.concurrent.atomic.AtomicInteger GENERATION = new java.util.concurrent.atomic.AtomicInteger();
    private int myGeneration;

    /** True while this start of the service is the newest one and has not been stopped. */
    private boolean alive() {
        return running && myGeneration == GENERATION.get();
    }

    static boolean isEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_ON, true);
    }

    static void setEnabled(Context ctx, boolean on) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_ON, on).apply();
        Intent svc = new Intent(ctx, HomeWatchService.class);
        if (on) {
            start(ctx);
        } else {
            ctx.stopService(svc);
            final Context app = ctx.getApplicationContext();
            new Thread(() -> {
                try { LocalAdb.shell(app, "pkill -f '[t]vhome_hom[e]'; echo stopped", 60_000); } catch (Throwable ignored) { }
            }, "helper-stop").start();
        }
    }

    /** Start the watcher if the user has it switched on. Safe to call repeatedly. */
    /** True if the last Home press opened the launcher at once (the helper is running). */
    static boolean homeFast(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("home_fast", false);
    }

    /** False until Home has been pressed once since the launcher was installed or the stick restarted. */
    static boolean homeKnown(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).contains("home_fast");
    }

    static void ensureRunning(Context ctx) {
        if (isEnabled(ctx)) start(ctx);
    }

    /** Newer Fire OS (Android 8 and up) only lets a service that shows a notice start from the background. */
    private static void start(Context ctx) {
        Intent svc = new Intent(ctx, HomeWatchService.class);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
            else ctx.startService(svc);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not start: " + e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Notification.Builder nb;
        if (android.os.Build.VERSION.SDK_INT >= 26) {       // a notice needs a channel there
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new android.app.NotificationChannel("home", "Home button",
                    android.app.NotificationManager.IMPORTANCE_MIN));
            nb = new Notification.Builder(this, "home");
        } else {
            nb = new Notification.Builder(this);
        }
        nb
                .setSmallIcon(R.drawable.ic_settings)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("Home button opens this launcher");
        startForeground(1, nb.build());
        running = true;
        myGeneration = GENERATION.incrementAndGet();
        keepScreensaver(this);
        LocalAdb.allowOneAsk();          // this start of the service may put up "Allow USB debugging?" once

        new Thread(this::watch, "home-watch").start();
        new Thread(this::startHelper, "helper-start").start();
    }

    /**
     * Fire OS 8 sometimes puts Amazon's own ambient screen back. This runs when the service starts (it runs at boot):
     * if the screensaver is not ours, it is set to ours again, unless "keep_screensaver" was switched off.
     * Needs WRITE_SECURE_SETTINGS; quietly does nothing without it.
     */
    static void keepScreensaver(Context ctx) {
        try {
            if (!ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("keep_screensaver", true)) return;
            android.content.ContentResolver cr = ctx.getContentResolver();
            String ours = new android.content.ComponentName(ctx, PhotoDream.class).flattenToString();
            if (!ours.equals(android.provider.Settings.Secure.getString(cr, "screensaver_components"))) {
                android.provider.Settings.Secure.putString(cr, "screensaver_components", ours);
            }
            if (android.provider.Settings.Secure.getInt(cr, "screensaver_enabled", 0) != 1) {
                android.provider.Settings.Secure.putInt(cr, "screensaver_enabled", 1);
            }
            if (android.provider.Settings.Secure.getInt(cr, "screensaver_activate_on_sleep", 0) != 1) {
                android.provider.Settings.Secure.putInt(cr, "screensaver_activate_on_sleep", 1);
            }
        } catch (Throwable e) {
            Log.w(TAG, "screensaver not kept: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        Process p = logcat;
        if (p != null) p.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** The wait before logcat is started again: 2 s at first, doubling while it keeps dying at once, at most 5 min. */
    static final long RESTART_MIN_MS = 2000, RESTART_MAX_MS = 30_000L;      // at most half a minute: this is what makes the Home button work
    /** Ran at least this long: it was working, so the next restart waits only the shortest time again. */
    static final long RAN_WELL_MS = 60_000L;

    /** The wait after a logcat that ran `ranMs`, when the last wait was `last`. */
    static long nextWait(long last, long ranMs) {
        if (ranMs >= RAN_WELL_MS) return RESTART_MIN_MS;
        return Math.min(RESTART_MAX_MS, Math.max(RESTART_MIN_MS, last * 2));
    }

    private void watch() {
        // A logcat that exits at once (not allowed to read the log on this build) used to be started again every
        // 2 s for ever, a process each time: it now waits longer after each quick exit.
        long wait = RESTART_MIN_MS / 2;          // the first quick exit waits RESTART_MIN_MS
        while (alive()) {
            long began = android.os.SystemClock.elapsedRealtime();
            try {
                // Only new ActivityManager lines; blocks until one arrives, so no polling. Its START lines are in the
                // system buffer only: the main and crash buffers (every app's log) need not be read at all.
                Process mine = new ProcessBuilder(android.os.Build.VERSION.SDK_INT >= 30
                        ? new String[]{"logcat", "-b", "system", "-v", "brief", "-T", "1", "ActivityManager:I", "ActivityTaskManager:I", "*:S"}
                        : new String[]{"logcat", "-b", "system", "-v", "brief", "-T", "1", "ActivityManager:I", "*:S"})
                        .redirectErrorStream(true).start();
                logcat = mine;
                if (!alive()) {              // stopped, or a newer start took over, while this one was starting
                    mine.destroy();
                    return;
                }
                BufferedReader in = new BufferedReader(new InputStreamReader(mine.getInputStream()));
                String line;
                while (alive() && (line = in.readLine()) != null) {
                    if (homeLine(line)) {
                        // Ask for the launcher at once. Android holds activity starts from background apps for
                        // 5 seconds after Home, but only once Amazon's home screen has finished coming forward;
                        // a request that lands before that goes straight through. The shell helper (ShellMain),
                        // when it is running, does the same with no such limit.
                        // The launcher (or the screensaver over it) in front: it is paused only a moment after this
                        // line is written, so it is watched for that, and then asked back like from any app. It
                        // used to be left alone, and without the helper Amazon's home screen stayed.
                        // With the fast helper running it brings the launcher back itself, so the launcher in front is
                        // left alone here: a hold-Home menu or a voice "open ..." logged like Home must not be covered.
                        if (!MainActivity.resumed || !homeFast(this) && leftSoon(() -> MainActivity.resumed, 40, 25)) {
                            openLauncher();
                            // Until Android lets the launcher through, a cover that mirrors it (no helper running).
                            if (!homeFast(this)) HomeCover.show(this);
                        }
                        try { Thread.sleep(900); } catch (InterruptedException ignored) { }
                        // Remembered for the Control Center: whether Home was instant this time.
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("home_fast", MainActivity.resumed).apply();
                        Log.i(TAG, "Home key: launcher " + (MainActivity.resumed ? "opened at once" : "held back by Android"));
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "log watch stopped: " + e.getClass().getSimpleName());
            }
            if (alive()) {
                wait = nextWait(wait, android.os.SystemClock.elapsedRealtime() - began);
                try { Thread.sleep(wait); } catch (InterruptedException ignored) { }
            }
        }
    }

    /**
     * The line ActivityManager writes when the Home key (uid 1000, the system) starts Amazon's home screen: the plain
     * MAIN + HOME start, with HOME its only category. Amazon's launcher starting itself has its own uid.
     */
    static boolean homeLine(String line) {
        return homeLine(line, android.os.Build.VERSION.SDK_INT);
    }

    static boolean homeLine(String line, int sdk) {
        return line.contains("act=android.intent.action.MAIN") && ShellMain.homeLine(line, sdk);
    }

    /**
     * True if `inFront` turns false within `steps` checks `stepMs` apart (up to a second as used): the launcher was
     * in front at the Home press and has now gone behind Amazon's home screen. Checked often, so the request to
     * come back lands while Amazon's screen is still coming forward, when Android lets it straight through.
     */
    static boolean leftSoon(java.util.function.BooleanSupplier inFront, int steps, long stepMs) {
        for (int i = 0; i < steps; i++) {
            try {
                Thread.sleep(stepMs);
            } catch (InterruptedException e) {
                return false;
            }
            if (!inFront.getAsBoolean()) return true;
        }
        return false;
    }

    /**
     * Android holds back activity starts from background apps for 5 seconds after a Home press, so the launcher
     * appears about 5 seconds after Amazon's home screen. Alarms (5 s minimum) and full-screen notification
     * intents were tried on Fire OS 6.7.1.1 and are no faster.
     */
    private void openLauncher() {
        if (SafeMode.on(this)) return;        // safe mode: Fire TV's own home stays, so the TV can't loop back here
        if (SafeMode.onFireHome(this)) return; // Amazon's home opened on purpose from Settings: let it stay
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    /**
     * Starts the fast helper through the TV's own ADB service. Retries for a while because ADB may not be up yet
     * right after boot, or a computer may be holding the TV's single ADB connection.
     */
    private void startHelper() {
        String apk = getPackageCodePath();
        // Two calls: the stop pattern must not appear in the same command line as the helper's name, or pkill -f
        // would match (and kill) the shell that is running it.
        String stop = "pkill -f '[t]vhome_hom[e]'; echo stopped";
        String cmd = "CLASSPATH=" + apk + " nohup app_process /system/bin --nice-name=tvhome_home"
                + " com.gathin.tvhome.ShellMain " + apk + " >/dev/null 2>&1 & sleep 1; echo started";
        // Up to 8 tries, 30 s apart (about four minutes): ADB may come up late after boot. Not on a stick whose ADB
        // service hangs up on this app and never let it in: more tries would only hold things up.
        for (int attempt = 0; attempt < 8 && alive(); attempt++) {
            try {
                // A sticky restart of this service must not kill a helper that is already working.
                String alive = LocalAdb.shell(this, "pgrep -f '[t]vhome_hom[e]' >/dev/null && echo alive", 180_000);
                if (alive.contains("alive")) {
                    Log.i(TAG, "helper: already running");
                    return;
                }
                LocalAdb.shell(this, stop, 180_000);
                String out = LocalAdb.shell(this, cmd, 180_000);
                Log.i(TAG, "helper: " + out.trim());
                return;
            } catch (Throwable e) {
                Log.w(TAG, "helper start attempt " + attempt + " failed: " + e.getClass().getSimpleName());
                if (LocalAdb.refused() && !LocalAdb.everWorked) {
                    Log.i(TAG, "helper: this TV's ADB refuses the app; not trying again");
                    return;
                }
                try { Thread.sleep(30_000); } catch (InterruptedException ignored) { }
            }
        }
    }

    /** Starts the watcher after a reboot. */
    public static class BootReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            // The helper never survives a restart of the stick (but an app update leaves "home_fast" alone).
            if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("home_fast").apply();
            }
            ensureRunning(ctx);
            Reminders.schedule(ctx);          // the Guide's reminders: alarms do not survive a restart or an update
            // Updated (from the app's own Install screen, so the viewer was in it): installing stopped the app and left
            // Amazon's home in front. TV Home comes back by itself, unless safe mode or Amazon's home was chosen.
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()) && !SafeMode.on(ctx) && !SafeMode.onFireHome(ctx)) {
                try {
                    ctx.startActivity(new Intent(ctx, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                } catch (RuntimeException e) {
                    android.util.Log.w("HomeWatch", "after update: " + e.getClass().getSimpleName());
                }
            }
        }
    }
}
