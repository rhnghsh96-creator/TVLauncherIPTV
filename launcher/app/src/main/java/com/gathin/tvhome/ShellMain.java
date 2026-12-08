package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Intent;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Fast Home redirect helper for Fire OS 6. Runs as the adb shell user, started with:
 *   CLASSPATH=<this apk> app_process /system/bin --nice-name=tvhome_home com.gathin.tvhome.ShellMain <this apk>
 *
 * Android holds back activity starts from ordinary apps for 5 seconds after a Home press; the shell user is
 * exempt. This process watches the system log for the Home key opening Amazon's home screen and opens the
 * launcher at once. It also puts the TV to sleep when the launcher's sleep timer asks (log tag TvHomeCmd).
 * Start it from a computer over adb (firetv-clean/start-fast-home.sh). The launcher also tries to start it through
 * the TV's own ADB service (LocalAdb), but Fire OS 6.7.1.1 refuses ADB connections from the TV itself, so on that
 * build it has to be started from a computer again after each reboot. It exits when the launcher's APK is gone (uninstall or update), and `pkill -f tvhome_home` stops it.
 * No root; it has only what `adb shell` has.
 */
public final class ShellMain {

    public static void main(String[] args) throws Exception {
        File apk = args.length > 0 ? new File(args[0]) : null;
        Object am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
        Method start = null;
        for (Method m : am.getClass().getMethods()) {
            if (m.getName().equals("startActivityAsUser")) start = m;
        }
        if (start == null) throw new IllegalStateException("startActivityAsUser not found");
        Intent open = new Intent()
                .setComponent(new ComponentName("com.gathin.tvhome", "com.gathin.tvhome.MainActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        Class<?>[] types = start.getParameterTypes();
        Object[] call = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            if (types[i] == Intent.class) call[i] = open;
            else if (types[i] == int.class) call[i] = 0;
            else call[i] = null;
        }
        // Who may speak to this helper through the log: the launcher itself (its sleep timer) and the system
        // (ActivityManager's START lines). Any app can write a line with those tags; only these uids are believed.
        // If this TV hides other processes from the shell, nothing can be checked: the helper then works as before
        // rather than not at all (the Home redirect is the reason it runs).
        final int appUid = uidOf("/data/data/com.gathin.tvhome");
        final boolean canCheck = uidOf("/proc/1") == 0 && appUid > 0;
        System.out.println("tvhome_home: watching for Home" + (canCheck ? "" : " (log senders cannot be checked here)"));
        while (true) {
            // Two buffers only: ActivityManager's START lines are in the system buffer, the launcher's TvHomeCmd line
            // (an app's own log) in the main one. The crash buffer is not read.
            Process logcat = new ProcessBuilder("logcat", "-b", "main", "-b", "system", "-v", "brief", "-T", "1",
                    "ActivityManager:I", "TvHomeCmd:I", "*:S")
                    .redirectErrorStream(true).start();
            BufferedReader in = new BufferedReader(new InputStreamReader(logcat.getInputStream()));
            String line;
            while ((line = in.readLine()) != null) {
                if (line.contains("TvHomeCmd")) {
                    if (canCheck && uidOf("/proc/" + pidOf(line)) != appUid) continue;   // not the launcher's own line
                    if (line.contains("sleep-now")) {
                        // Sleep timer in the launcher: it cannot sleep the TV itself, the shell user can.
                        try {
                            Runtime.getRuntime().exec(new String[]{"input", "keyevent", "223"});
                        } catch (Exception e) {
                            System.out.println("tvhome_home: sleep failed: " + e.getClass().getSimpleName());
                        }
                    } else if (line.contains("block-netflix")) {
                        // Netflix started without VPN: stop its foreground process at once before it connects out.
                        try {
                            Runtime.getRuntime().exec(new String[]{"am", "force-stop", "com.netflix.ninja"}).waitFor();
                        } catch (Exception e) {
                            System.out.println("tvhome_home: block-netflix failed: " + e.getClass().getSimpleName());
                        }
                    } else if (line.contains("start-cmp:")) {
                        String flat = line.substring(line.indexOf("start-cmp:") + 10).trim();
                        if (allowedStart(flat)) {
                            ComponentName cmp = ComponentName.unflattenFromString(flat);
                            if (cmp != null) {
                                try {
                                    Intent go = new Intent(Intent.ACTION_MAIN).setComponent(cmp)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                                    Object[] argsCopy = call.clone();
                                    for (int i = 0; i < types.length; i++) if (types[i] == Intent.class) argsCopy[i] = go;
                                    start.invoke(am, argsCopy);
                                } catch (Exception e) {
                                    System.out.println("tvhome_home: start-cmp failed: " + e.getClass().getSimpleName());
                                }
                            }
                        }
                    }
                    continue;
                }
                if (line.contains("START u0")
                        && line.contains("cat=[android.intent.category.HOME]")
                        && line.contains("cmp=com.amazon.tv.launcher/")
                        && line.contains("from uid 1000")
                        && (!canCheck || uidOf("/proc/" + pidOf(line)) == 1000)) {      // written by the system itself
                    if (apk != null && !apk.exists()) return;   // launcher removed or updated: stop
                    try {
                        start.invoke(am, call);
                    } catch (Exception e) {
                        System.out.println("tvhome_home: start failed: " + e.getClass().getSimpleName());
                    }
                }
            }
            logcat.destroy();
            if (apk != null && !apk.exists()) return;
            Thread.sleep(2000);
        }
    }

    /**
     * The process id in a line of `logcat -v brief` ("I/TvHomeCmd( 1234): sleep-now"), or -1. The brief format is
     * kept rather than `-v uid`, which Fire OS 6's logcat may not know: a refused option would stop the helper.
     */
    static int pidOf(String line) {
        int open = line.indexOf('('), close = open < 0 ? -1 : line.indexOf("):", open);
        if (close < 0) return -1;
        try {
            return Integer.parseInt(line.substring(open + 1, close).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Only VPN clients and Netflix may be started through TvHomeCmd's fast shell path. */
    static boolean allowedStart(String flat) {
        return flat != null && flat.matches("(com\\.surfshark\\.vpnclient\\.android|com\\.nordvpn\\.android|com\\.netflix\\.ninja)/[A-Za-z0-9_.$]+");
    }

    /** The uid owning a path (a process's /proc folder, an app's data folder), or -1 when it cannot be read. */
    private static int uidOf(String path) {
        try {
            return android.system.Os.stat(path).st_uid;
        } catch (Throwable e) {
            return -1;
        }
    }
}
