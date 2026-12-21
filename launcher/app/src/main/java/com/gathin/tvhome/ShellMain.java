package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Intent;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
        final File apk = args.length > 0 ? new File(args[0]) : null;
        final int sdk = android.os.Build.VERSION.SDK_INT;
        final Intent open = new Intent()
                .setComponent(new ComponentName("com.gathin.tvhome", "com.gathin.tvhome.MainActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        final Starter starter = findStarter(sdk, open);
        System.out.println("tvhome_home: " + (starter == null ? "no way to start activities found; only the sleep timer works"
                : "starting through " + starter.owner.getClass().getSimpleName()));
        // Who may speak to this helper through the log: the launcher itself (its sleep timer, main buffer, which any
        // app can write) and the system (START lines, system buffer, which apps cannot write).
        // If this TV hides other processes from the shell, a sleep request cannot be traced to the launcher and is
        // refused; the START lines are still believed, as only the system can write that buffer.
        // If the app's data folder cannot be read (SELinux), the sender is identified by its process name instead.
        final int appUid = uidOf("/data/data/com.gathin.tvhome");
        final boolean procSeen = uidOf("/proc/1") == 0;
        final boolean canCheck = procSeen && appUid > 0;      // the START lines: as before
        System.out.println("tvhome_home: watching for Home" + (procSeen ? "" : " (log senders cannot be checked here; sleep timer off)"));
        // The launcher's sleep request is read from the main buffer only, on its own logcat.
        Thread sleepWatch = new Thread(() -> {
            while (true) {
                try {
                    Process logcat = new ProcessBuilder("logcat", "-b", "main", "-v", "brief", "-T", "1", "TvHomeCmd:I", "*:S")
                            .redirectErrorStream(true).start();
                    try {
                        BufferedReader in = new BufferedReader(new InputStreamReader(logcat.getInputStream()));
                        String line;
                        while ((line = in.readLine()) != null) {
                            if (sleepLine(line, procSeen, appUid)) {
                                // Sleep timer in the launcher: it cannot sleep the TV itself, the shell user can.
                                try {
                                    Runtime.getRuntime().exec(new String[]{"input", "keyevent", "223"});
                                } catch (Exception e) {
                                    System.out.println("tvhome_home: sleep failed: " + e.getClass().getSimpleName());
                                }
                            }
                        }
                    } finally {
                        logcat.destroy();
                    }
                } catch (Throwable e) {
                    // logcat could not start or its pipe broke: wait and try again, never give up for good.
                    System.out.println("tvhome_home: sleep watch retrying: " + e.getClass().getSimpleName());
                }
                if (apk != null && !apk.exists()) restartOrEnd();
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
            }
        }, "sleep-watch");
        sleepWatch.setDaemon(true);
        sleepWatch.start();
        // The app updated (or removed): its file is gone. A helper left running from the old file stays alive but
        // stops noticing Home presses, so it starts again from the new file (or ends) within five seconds.
        if (apk != null) {
            Thread apkWatch = new Thread(() -> {
                while (true) {
                    try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                    if (!apk.exists()) restartOrEnd();
                }
            }, "apk-watch");
            apkWatch.setDaemon(true);
            apkWatch.start();
        }
        while (true) {
            // ActivityManager's (Fire OS 8: ActivityTaskManager's) START lines are in the system buffer only.
            String[] cmd = sdk >= 30
                    ? new String[]{"logcat", "-b", "system", "-v", "brief", "-T", "1", "ActivityManager:I", "ActivityTaskManager:I", "*:S"}
                    : new String[]{"logcat", "-b", "system", "-v", "brief", "-T", "1", "ActivityManager:I", "*:S"};
            Process logcat;
            try {
                logcat = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            } catch (java.io.IOException e) {
                // logcat could not start (out of processes for a moment): wait and try again instead of ending.
                System.out.println("tvhome_home: logcat did not start: " + e.getClass().getSimpleName());
                if (apk != null && !apk.exists()) return;
                Thread.sleep(2000);
                continue;
            }
            BufferedReader in = new BufferedReader(new InputStreamReader(logcat.getInputStream()));
            String line;
            while ((line = in.readLine()) != null) {
                if (homeLine(line, sdk) && (!canCheck || uidOf("/proc/" + pidOf(line)) == 1000)) {   // written by the system itself
                    if (apk != null && !apk.exists()) return;   // launcher removed or updated: stop
                    if (starter == null) continue;
                    try {
                        starter.method.invoke(starter.owner, starter.args);
                    } catch (Throwable e) {
                        System.out.println("tvhome_home: start failed: " + e.getClass().getSimpleName());
                    }
                }
            }
            logcat.destroy();
            if (apk != null && !apk.exists()) return;
            Thread.sleep(2000);
        }
    }

    /** An object, its startActivityAsUser method, and the arguments to call it with. */
    private static final class Starter {
        final Object owner;
        final Method method;
        final Object[] args;

        Starter(Object owner, Method method, Object[] args) {
            this.owner = owner;
            this.method = method;
            this.args = args;
        }
    }

    /**
     * startActivityAsUser lives on IActivityManager up to Android 9 and on IActivityTaskManager from Android 10 (on
     * Fire OS 8 the old one no longer has it). Tries the newer service first on SDK >= 29, then the old one. Never
     * throws: null means no way was found.
     */
    private static Starter findStarter(int sdk, Intent open) {
        if (sdk >= 29) {
            try {
                Object atm = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
                Starter s = starterOn(atm, sdk, open);
                if (s != null) return s;
            } catch (Throwable ignored) {
            }
        }
        try {
            Object am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
            Starter s = starterOn(am, sdk, open);
            if (s != null) return s;
        } catch (Throwable ignored) {
        }
        try {
            Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
            return starterOn(am, sdk, open);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Starter starterOn(Object svc, int sdk, Intent open) {
        if (svc == null) return null;
        Method start = null;
        for (Method m : svc.getClass().getMethods()) {
            if (m.getName().equals("startActivityAsUser")) start = m;
        }
        if (start == null) return null;
        Class<?>[] types = start.getParameterTypes();
        Object[] call = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            if (types[i] == Intent.class) call[i] = open;
            else if (types[i] == int.class) call[i] = 0;
            else call[i] = null;
        }
        // Newer Android checks the calling package against the caller: the shell's own, as `am start` gives.
        if (sdk >= 26) {
            for (int i = 0; i < types.length; i++) if (types[i] == String.class) { call[i] = "com.android.shell"; break; }
        }
        return new Starter(svc, start, call);
    }

    /**
     * The app's file is gone. Uninstalled: the helper ends with it. Updated (the app now lives at a new path):
     * a fresh helper starts from the new copy a few seconds after this one ends, as fast-home.sh starts it.
     */
    static void restartOrEnd() {
        String path = null;
        try {
            Process p = new ProcessBuilder("pm", "path", "com.gathin.tvhome").redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));
            for (String line; (line = r.readLine()) != null; ) {
                String at = newPath(line);
                if (at != null) path = at;
            }
            p.waitFor();
        } catch (Exception e) {
            System.out.println("tvhome_home: pm path failed: " + e.getClass().getSimpleName());
        }
        if (path != null && new File(path).exists()) {
            try {
                new ProcessBuilder("sh", "-c", "sleep 4; CLASSPATH=" + path + " nohup app_process /system/bin "
                        + "--nice-name=tvhome_home com.gathin.tvhome.ShellMain " + path + " >/dev/null 2>&1 &").start();
                System.out.println("tvhome_home: updated, starting again from the new copy");
            } catch (Exception e) {
                System.out.println("tvhome_home: restart failed: " + e.getClass().getSimpleName());
            }
        }
        System.exit(0);
    }

    /** "package:/data/app/…/base.apk" → that path; null for anything else (only plain path characters pass). */
    static String newPath(String line) {
        if (line == null || !line.startsWith("package:/data/app/")) return null;
        String at = line.substring("package:".length()).trim();
        return at.matches("[A-Za-z0-9/._=~+-]+") && at.endsWith(".apk") && !at.contains("..") ? at : null;
    }

    private static final Pattern FROM_UID = Pattern.compile("from uid (1000|0)\\b");

    /**
     * The line ActivityManager writes when the Home key starts Amazon's home screen. Fire OS 6 (before SDK 30): tag
     * ActivityManager, "from uid 1000". Fire OS 8 (SDK 30 and up): tag ActivityManager or ActivityTaskManager, and the
     * system may say "from uid 0". The uid ends at a word boundary, so 10000-10009 or 100000 are not 1000.
     */
    static boolean homeLine(String line, int sdk) {
        if (!(line.contains("START u0")
                && line.contains("cat=[android.intent.category.HOME]")
                && line.contains("cmp=com.amazon.tv.launcher/"))) return false;
        if (!(line.contains("/ActivityManager(") || (sdk >= 30 && line.contains("/ActivityTaskManager(")))) return false;
        Matcher m = FROM_UID.matcher(line);
        while (m.find()) {
            if (m.group(1).equals("1000") || sdk >= 30) return true;
        }
        return false;
    }

    /**
     * True for a sleep request that really came from the launcher: it fails closed when the sender cannot be checked.
     * `canCheck` is whether other processes can be seen at all. With the app's uid known the sender's uid must match;
     * without it (the data folder is hidden by SELinux) the sender's process name must be exactly the launcher's.
     */
    static boolean sleepLine(String line, boolean canCheck, int appUid) {
        if (!line.contains("/TvHomeCmd(") || !line.contains("sleep-now")) return false;
        if (!canCheck) return false;
        int pid = pidOf(line);
        if (pid <= 0) return false;
        if (appUid > 0) return uidOf("/proc/" + pid) == appUid;
        return isLauncherName(cmdlineOf(pid));
    }

    /** True only for the launcher's own process name (the text of /proc/pid/cmdline, up to its first NUL). */
    static boolean isLauncherName(String cmdline) {
        if (cmdline == null) return false;
        int nul = cmdline.indexOf('\0');
        return "com.gathin.tvhome".equals(nul < 0 ? cmdline : cmdline.substring(0, nul));
    }

    /** The command line of a process, or null when it cannot be read. */
    private static String cmdlineOf(int pid) {
        try (java.io.FileInputStream in = new java.io.FileInputStream("/proc/" + pid + "/cmdline")) {
            byte[] buf = new byte[256];
            int n = in.read(buf);
            return n <= 0 ? null : new String(buf, 0, n, "UTF-8");
        } catch (Exception e) {
            return null;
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

    /** The uid owning a path (a process's /proc folder, an app's data folder), or -1 when it cannot be read. */
    private static int uidOf(String path) {
        try {
            return android.system.Os.stat(path).st_uid;
        } catch (Throwable e) {
            return -1;
        }
    }
}
