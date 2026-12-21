package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Takes one profile to a TV in another home through a file (see ProfileFile for what it holds and what it never
 * holds). Nothing is sent anywhere.
 *
 * The main profile's file is kept fresh by itself (profile-main-latest.json, and the day's dated copy): when the
 * TV goes to sleep, and at most once an hour while the home screen is in front, each time only when something
 * changed. Those copies stay in this app's private folder, which no other app can read. Only when the owner asks
 * (Save to a file for another TV, or `--es export_profile` from a computer) is a copy put in this app's folder
 * on the shared storage (Android/data/<this app>/files), where adb pulls it without root; on Android 7 other
 * apps with storage access could read it there, so `--ez export_cleanup true` deletes those copies once pulled.
 * Importing a newer file under the same name brings the imported profile up to date.
 */
final class ProfileMove {

    /** The log tag the computer-side commands read. Only file names and short results go there. */
    private static final String CMD = "TvHomeCmd";
    private static final long HOUR = 3600_000L;

    /** One background worker: files are written in turn, never on the main thread. */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** What the last fresh copy of the main profile held (ProfileFile.fingerprint), and when it was checked. */
    private static String lastPrint;
    private static long lastCheck;

    private ProfileMove() {
    }

    /** Where the files are kept: this app's private folder (profiles/ under its files). */
    static File dir(Context c) {
        return new File(c.getFilesDir(), "profiles");
    }

    /** Where a copy asked for is put for adb to pull: Android/data/<this app>/files on the shared storage. */
    static File outbox(Context c) {
        return c.getExternalFilesDir(null);
    }

    /** True for a file this class writes: profile-<id>-<day or latest>.json (and its .part while written). */
    static boolean profileFile(String name) {
        return name.startsWith("profile-") && (name.endsWith(".json") || name.endsWith(".json.part"));
    }

    private static String day() {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
    }

    // ---- writing a profile's file ------------------------------------------------------------------------

    /** The texts that must never reach the file: this TV's IPTV account and the profile's subtitles key. */
    private static List<String> secrets(Context c, SharedPreferences own) {
        SharedPreferences account = Xtream.prefs(c);
        return ProfileFile.secrets(account.getString("server", ""), account.getString("user", ""),
                account.getString("pass", ""), own.getString("os_key", ""));
    }

    /** The file's text for profile `id`, or null when there is no such profile. */
    static String text(Context c, String id) {
        String[] p = Profiles.find(c, id);
        if (p == null) return null;
        SharedPreferences own = c.getSharedPreferences(Profiles.file(id), Context.MODE_PRIVATE);
        // A profile sharing the main profile's lists takes those lists with it.
        SharedPreferences lists = Profiles.shares(p) ? c.getSharedPreferences(Profiles.file("main"), Context.MODE_PRIVATE) : own;
        Map<String, ?> all = own.getAll();
        String made = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        return ProfileFile.encode(id, p[1], made, ProfileFile.filter(all), lists.getString("library", "{}"), secrets(c, own));
    }

    /** Writes `text` to `name` in dir(), whole or not at all. */
    private static void write(File dir, String name, String text) throws Exception {
        File tmp = new File(dir, name + ".part"), out = new File(dir, name);
        try (FileOutputStream f = new FileOutputStream(tmp)) {
            f.write(text.getBytes(StandardCharsets.UTF_8));
            f.getFD().sync();
        }
        if (!tmp.renameTo(out)) {
            out.delete();
            if (!tmp.renameTo(out)) throw new java.io.IOException("rename");
        }
    }

    /**
     * Writes profile `id`'s file (the dated one and the latest copy) and returns the dated file's name. Throws
     * IllegalArgumentException with a line for the owner when it cannot.
     */
    static String export(Context c, String id) throws Exception {
        String text = text(c, id);
        if (text == null) throw new IllegalArgumentException("No profile " + id + " to save");
        File dir = dir(c);
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) throw new IllegalArgumentException("The stick's storage is not ready");
        String name = ProfileFile.fileName(id, day());
        write(dir, name, text);
        write(dir, ProfileFile.fileName(id, "latest"), text);
        if ("main".equals(id)) {
            synchronized (ProfileMove.class) {
                lastPrint = ProfileFile.fingerprint(text);
            }
        }
        return name;
    }

    /**
     * Profile `id`'s file written (as export()) and copied, the dated one and the latest, to outbox() for adb to
     * pull. Returns the dated file's name.
     */
    static String publish(Context c, String id) throws Exception {
        String name = export(c, id);
        File out = outbox(c);
        if (out == null || (!out.isDirectory() && !out.mkdirs())) throw new IllegalArgumentException("The stick's storage is not ready");
        String text = read(new File(dir(c), name));
        write(out, name, text);
        write(out, ProfileFile.fileName(id, "latest"), text);
        return name;
    }

    /** Deletes every profile file from outbox() (the copies adb pulled); returns how many went. */
    static int cleanup(Context c) {
        File out = outbox(c);
        File[] all = out == null ? null : out.listFiles();
        int n = 0;
        if (all != null) for (File f : all) if (profileFile(f.getName()) && f.delete()) n++;
        return n;
    }

    /** cleanup() off the main thread, its count in the log (tag TvHomeCmd). */
    static void cleanupLater(Context c) {
        final Context app = c.getApplicationContext();
        WORKER.execute(() -> Log.i(CMD, "export cleanup: " + cleanup(app) + " removed"));
    }

    private static String read(File f) throws Exception {
        byte[] bytes = new byte[(int) f.length()];
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            int got = 0;
            while (got < bytes.length) {
                int n = in.read(bytes, got, bytes.length - got);
                if (n < 0) break;
                got += n;
            }
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** publish() off the main thread; `done` gets the file name or a line saying what went wrong, on the main thread. */
    static void exportLater(final Context c, final String id, final java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        WORKER.execute(() -> {
            String said;
            try {
                said = publish(app, id);
                Log.i(CMD, "exported " + said);
            } catch (IllegalArgumentException e) {
                said = e.getMessage();
                Log.i(CMD, "export failed: " + said);
            } catch (Exception e) {
                said = "Could not write the file";
                Log.i(CMD, "export failed: " + e.getClass().getSimpleName());
            }
            final String line = said;
            if (done != null) MAIN.post(() -> done.accept(line));
        });
    }

    // ---- keeping the main profile's file fresh -----------------------------------------------------------

    /** How many dated fresh copies of the main profile stay on the stick. */
    private static final int KEEP_DAYS = 7;

    /** Writes the main profile's file again when it changed; with `hourly`, at most once an hour. */
    static void keepFresh(Context c, final boolean hourly) {
        final Context app = c.getApplicationContext();
        long now = System.currentTimeMillis();
        synchronized (ProfileMove.class) {
            if (hourly && lastCheck > 0 && now - lastCheck < HOUR) return;
            lastCheck = now;
        }
        WORKER.execute(() -> {
            try {
                // The hourly look builds and hashes the whole profile; when nothing in the main profile's settings
                // has changed since the last look (counted below), it is skipped, with a full look every six hours
                // anyway in case a change went unnoticed.
                int counted;
                synchronized (ProfileMove.class) {
                    watchMain(app);
                    counted = changes.get();
                    if (hourly && counted == seenChanges && System.currentTimeMillis() - fullAt < 6 * HOUR) return;
                }
                String text = text(app, "main");
                if (text == null) return;
                synchronized (ProfileMove.class) {
                    seenChanges = counted;
                    fullAt = System.currentTimeMillis();
                }
                String print = ProfileFile.fingerprint(text);
                File dir = dir(app), latest = new File(dir, ProfileFile.fileName("main", "latest"));
                // The first fresh copy kept privately: the ones an older version kept on the shared storage go.
                if (!latest.exists()) Log.i(CMD, "old shared copies removed: " + cleanupMain(app));
                synchronized (ProfileMove.class) {
                    // After a restart nothing is remembered: the copy on the stick says what was written last.
                    if (lastPrint == null && latest.exists()) lastPrint = ProfileFile.fingerprint(read(latest));
                    if (print.equals(lastPrint) && latest.exists()) return;
                }
                Log.i(CMD, "kept fresh " + export(app, "main"));
                int gone = 0;
                for (String old : ProfileFile.staleCopies("main", dir.list(), KEEP_DAYS)) if (new File(dir, old).delete()) gone++;
                if (gone > 0) Log.i(CMD, "old fresh copies removed: " + gone);
            } catch (Exception e) {
                Log.w(CMD, "keep fresh: " + e.getClass().getSimpleName());
            }
        });
    }

    /** How many times the main profile's settings were written, and the count at the last full look (-1: none yet). */
    private static final java.util.concurrent.atomic.AtomicInteger changes = new java.util.concurrent.atomic.AtomicInteger();
    private static int seenChanges = -1;
    private static long fullAt;
    /** Held here: the settings keep only a weak hold on a listener. */
    private static final SharedPreferences.OnSharedPreferenceChangeListener COUNTER = (sp, key) -> changes.incrementAndGet();
    private static SharedPreferences watchedMain;

    /** Starts counting writes to the main profile's settings (once; called with the class lock held). */
    private static void watchMain(Context c) {
        SharedPreferences main = c.getSharedPreferences(Profiles.file("main"), Context.MODE_PRIVATE);
        if (main == watchedMain) return;
        if (watchedMain != null) watchedMain.unregisterOnSharedPreferenceChangeListener(COUNTER);
        main.registerOnSharedPreferenceChangeListener(COUNTER);
        watchedMain = main;
        seenChanges = -1;
    }

    /** Deletes the main profile's files from outbox(): what older versions wrote there by themselves. */
    private static int cleanupMain(Context c) {
        File out = outbox(c);
        File[] all = out == null ? null : out.listFiles();
        int n = 0;
        if (all != null) for (File f : all) if (f.getName().startsWith("profile-main-") && profileFile(f.getName()) && f.delete()) n++;
        return n;
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            Context c = ticking;
            if (c == null) return;
            keepFresh(c, true);
            MAIN.postDelayed(this, HOUR);
        }
    };
    private static Context ticking;

    /** The home screen is in front: check now (at most hourly), then every hour while it stays. */
    static void homeShown(Context c) {
        ticking = c.getApplicationContext();
        MAIN.removeCallbacks(TICK);
        TICK.run();
    }

    static void homeHidden() {
        MAIN.removeCallbacks(TICK);
        ticking = null;
    }

    // ---- reading a file as a profile ---------------------------------------------------------------------

    /**
     * Makes the profile in `file` a profile on this TV, named `as` (or the name in the file when empty). A
     * grown-up's profile with its own lists. When a profile of that name was itself made from a file, it is
     * brought up to date from this one instead; any other profile of that name is never touched. Returns a line
     * saying what happened; throws IllegalArgumentException with a line for the owner when it cannot.
     */
    static String importFile(Context c, File file, String as) throws Exception {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("No file at that place. Copy it to the TV first.");
        if (file.length() > 8_000_000L) throw new IllegalArgumentException("The file is too big to be a profile.");
        byte[] bytes = new byte[(int) file.length()];
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            int got = 0;
            while (got < bytes.length) {
                int n = in.read(bytes, got, bytes.length - got);
                if (n < 0) break;
                got += n;
            }
        }
        ProfileFile.Contents in = ProfileFile.decode(new String(bytes, StandardCharsets.UTF_8));
        String name = Profiles.cleanName(as == null || as.trim().isEmpty() ? in.name : as);
        if (name.isEmpty()) throw new IllegalArgumentException("Give the profile a name (--es import_as Name).");
        String[] p = null;
        for (String[] each : Profiles.all(c)) if (each[1].equalsIgnoreCase(name)) p = each;
        boolean update = p != null;
        // A TV just set up: its main profile has no titles and no profile has this name. The file then
        // becomes the main profile itself, under the new name, with that person's photo when the app has one.
        String[] main = Profiles.find(c, "main");
        if (!update && main != null && freshMain(c.getSharedPreferences(Profiles.file("main"), Context.MODE_PRIVATE))) {
            Profiles.rename(c, "main", name);
            String photo = "profile_" + name.toLowerCase(java.util.Locale.ROOT);
            // No photo of this person in the app: coloured initials, not the last person's face.
            Profiles.setPicture(c, "main", java.util.Arrays.asList(Profiles.choices()).contains(photo)
                    ? photo : Profiles.freeColour(Profiles.all(c)));
            p = Profiles.find(c, "main");
        } else if (update) {
            SharedPreferences had = c.getSharedPreferences(Profiles.file(p[0]), Context.MODE_PRIVATE);
            if (!had.contains(ProfileFile.IMPORTED_FROM)) {      // the main profile too, once it was made from a file
                throw new IllegalArgumentException("There is already a profile called " + p[1]
                        + " that was not made from a file. It is left as it is: choose another name.");
            }
        } else {
            if (!Profiles.canAdd(Profiles.all(c))) throw new IllegalArgumentException("This TV has " + Profiles.MAX
                    + " profiles already. Remove one first.");
            p = Profiles.add(c, name, Profiles.freeColour(Profiles.all(c)), false);
            if (p == null) throw new IllegalArgumentException("Could not add a profile called " + name + ".");
        }
        SharedPreferences sp = c.getSharedPreferences(Profiles.file(p[0]), Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();
        // An update replaces what the older file brought: the allowed settings and the library. What this TV
        // keeps for itself (weather, caches, the PIN in the shared file) stays.
        for (String k : sp.getAll().keySet()) if (ProfileFile.allowed(k)) e.remove(k);
        int n = 0;
        for (Map.Entry<String, Object> s : in.settings.entrySet()) if (put(e, s.getKey(), s.getValue())) n++;
        e.putString("library", in.library);
        e.putString(ProfileFile.IMPORTED_FROM, in.id.isEmpty() ? "?" : in.id);
        if (!e.commit()) throw new IllegalArgumentException("Could not save the profile's settings.");
        final boolean active = Profiles.still(c, p[0]);
        MAIN.post(() -> {
            Library.reset();          // lists read before this are read afresh
            Charts.reset();
            Today.reset();
            Yours.reset();
            if (active) Profiles.stale = true;
        });
        return (update ? "updated " : "imported as ") + p[1] + ": " + n + " settings and "
                + count(in.library) + " titles";
    }

    /**
     * A main profile that was never used or imported into: no titles, no settings a file would carry, and not made
     * from a file. Anything else is somebody's, and a file never takes it over.
     */
    static boolean freshMain(SharedPreferences sp) {
        if (sp.contains(ProfileFile.IMPORTED_FROM)) return false;
        if (count(sp.getString("library", "")) != 0) return false;
        for (String k : sp.getAll().keySet()) if (ProfileFile.allowed(k)) return false;
        return true;
    }

    /** How many titles a library holds. */
    private static int count(String library) {
        if (library == null || library.trim().isEmpty()) return 0;
        Object lib = ProfileFile.Json.parse(library);
        return lib instanceof Map ? ((Map<?, ?>) lib).size() : 0;
    }

    @SuppressWarnings("unchecked")
    private static boolean put(SharedPreferences.Editor e, String k, Object v) {
        if (v instanceof String) e.putString(k, (String) v);
        else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
        else if (v instanceof Integer) e.putInt(k, (Integer) v);
        else if (v instanceof Long) e.putLong(k, (Long) v);
        else if (v instanceof Float) e.putFloat(k, (Float) v);
        else if (v instanceof Set) e.putStringSet(k, (Set<String>) v);
        else return false;
        return true;
    }

    /** importFile() off the main thread; `done` gets the result line on the main thread. */
    static void importLater(final Context c, final String path, final String as, final java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        WORKER.execute(() -> {
            String said;
            try {
                said = importFile(app, new File(path), as);
            } catch (IllegalArgumentException e) {
                said = "import refused: " + e.getMessage();
            } catch (Exception e) {
                said = "import failed: " + e.getClass().getSimpleName();
            }
            Log.i(CMD, said);
            final String line = said;
            if (done != null) MAIN.post(() -> done.accept(line));
        });
    }
}
