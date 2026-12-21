package com.gathin.tvhome;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Updates the app from the public GitHub repo's latest release, on every TV (no Mac needed on its network).
 *
 * <p>A release carries two files: tvhome.apk and tvhome.json ({"versionCode": n, "sha256": "...", "size": n}).
 * The app takes the APK only if all of these hold, else it changes nothing:
 * <ol>
 *   <li>its versionCode is higher than this one's (never a downgrade);</li>
 *   <li>the download's size and SHA-256 match tvhome.json;</li>
 *   <li>it is this same app (package name) signed with this same key as the copy installed now (so profiles, lists
 *   and the IPTV sign-in carry over, and a file from anyone else is refused before Android even sees it).</li>
 * </ol>
 * Then Fire TV's own "Install?" screen asks the viewer: nothing is ever installed without a press of OK, and never
 * while something is playing. Checked at most once a day on Home, and any time from Settings → Check for update.
 */
final class Updater {
    private Updater() {
    }

    static final String REPO = "rhnghsh96-creator/TVLauncherIPTV";
    private static final String TAG = "Updater";
    private static final String PREFS = "tvhome_update";
    private static final long DAY = 24 * 3600_000L;

    /** What a check found. */
    static final class Found {
        final long versionCode, size;
        final String name, apkUrl, sha256;

        Found(long versionCode, String name, String apkUrl, long size, String sha256) {
            this.versionCode = versionCode;
            this.name = name;
            this.apkUrl = apkUrl;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /** One check at a time: two (Settings and Home's daily one) would overwrite each other's download. */
    private static final java.util.concurrent.atomic.AtomicBoolean checking = new java.util.concurrent.atomic.AtomicBoolean();

    interface Done {
        /** On the main thread: the words to show ("Up to date", "Couldn't reach GitHub"), and whether it's installing. */
        void said(String words, boolean installing);
    }

    static long installedCode(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return BuildConfig.VERSION_CODE;
        }
    }

    /** True once a day: Home checks quietly then. */
    static boolean due(Context c) {
        long at = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("checked_at", 0);
        long now = System.currentTimeMillis();
        return at > now || now - at > DAY;           // a clock set back counts as due, not as checked forever
    }

    /** Something is playing (here or in another app): an update waits, never cuts in. */
    static boolean busy(Context c) {
        android.media.AudioManager am = (android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.isMusicActive();
    }

    /**
     * Checks for a newer release and, if there is one, downloads and verifies it, then asks Fire TV to install it.
     * `quiet` (the daily check from Home): says nothing unless an update is ready.
     */
    static void check(final Context c, final boolean quiet, final Done done) {
        final Context app = c.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        if (!checking.compareAndSet(false, true)) {
            if (!quiet) main.post(() -> done.said("Already checking for an update", false));
            return;
        }
        new Thread(() -> {
            try {
                run(app, quiet, done, main);
            } finally {
                checking.set(false);
            }
        }, "updater").start();
    }

    private static void run(Context app, boolean quiet, Done done, android.os.Handler main) {
        {
            String words;
            boolean installing = false;
            try {
                Found f = latest(early(app));
                long mine = installedCode(app);
                // Checked for today, unless an update waits only for the playing to stop: then the next Home asks.
                if (f == null || f.versionCode <= mine || !busy(app))
                    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("checked_at", System.currentTimeMillis()).apply();
                if (f == null) words = "No release found on GitHub yet";
                else if (f.versionCode <= mine) words = "Up to date";
                else if (busy(app)) words = "An update is ready. It will be offered when nothing is playing";
                else {
                    File apk = fetchAndVerify(app, f);
                    install(app, apk);
                    words = "Installing the update…";
                    installing = true;
                }
            } catch (Refused e) {
                Log.w(TAG, "refused: " + e.getMessage());
                words = "The update was refused: " + e.getMessage();
            } catch (Exception e) {
                Log.w(TAG, "check: " + e.getClass().getSimpleName());
                words = "Couldn't reach GitHub. Try again later";
            }
            final String w = words;
            final boolean i = installing;
            if (!quiet || i) main.post(() -> done.said(w, i));
        }
    }

    /** A check that found something it won't install (wrong key, bad checksum, older): says why, changes nothing. */
    static final class Refused extends Exception {
        Refused(String why) {
            super(why);
        }
    }

    /** "Early updates": this TV also takes pre-releases, which go to one TV for a few days before everyone. */
    static boolean early(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("early", false);
    }

    static void setEarly(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("early", on).remove("checked_at").apply();
    }

    /**
     * The newest release with both files, or null. Without early updates: GitHub's "latest", which is never a
     * pre-release. With them: the newest of the last few releases, pre-releases included.
     */
    static Found latest(boolean early) throws Exception {
        if (!early) return found(new JSONObject(get("https://api.github.com/repos/" + REPO + "/releases/latest")));
        JSONArray all = new JSONArray(get("https://api.github.com/repos/" + REPO + "/releases?per_page=5"));
        Found best = null;
        for (int i = 0; i < all.length(); i++) {
            JSONObject r = all.getJSONObject(i);
            if (r.optBoolean("draft")) continue;
            Found f = found(r);
            if (f != null && (best == null || f.versionCode > best.versionCode)) best = f;
        }
        return best;
    }

    private static Found found(JSONObject r) throws Exception {
        JSONArray assets = r.optJSONArray("assets");
        String apk = null, json = null;
        for (int i = 0; assets != null && i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if ("tvhome.apk".equals(a.optString("name"))) apk = a.optString("browser_download_url");
            if ("tvhome.json".equals(a.optString("name"))) json = a.optString("browser_download_url");
        }
        if (apk == null || json == null) return null;
        JSONObject meta = new JSONObject(get(json));
        return new Found(meta.getLong("versionCode"), r.optString("name", r.optString("tag_name")), apk,
                meta.getLong("size"), meta.getString("sha256").toLowerCase(java.util.Locale.ROOT));
    }

    static File fetchAndVerify(Context c, Found f) throws Exception {
        String want = f.sha256;
        long size = f.size;
        if (size <= 0 || size > 200L * 1024 * 1024) throw new Refused("an odd file size");
        File dir = new File(c.getCacheDir(), "updates");
        dir.mkdirs();
        for (File old : dir.listFiles() == null ? new File[0] : dir.listFiles()) old.delete();
        File apk = new File(dir, "tvhome.apk");
        download(f.apkUrl, apk, size);
        if (apk.length() != size) throw new Refused("the download is the wrong size");
        if (!want.equals(sha256(apk))) throw new Refused("the download doesn't match its checksum");
        verifyPackage(c, apk, f.versionCode);
        return apk;
    }

    /** Same app, same signing key, really newer. */
    static void verifyPackage(Context c, File apk, long versionCode) throws Refused {
        PackageManager pm = c.getPackageManager();
        // The release APK carries only a v2 signature: on Android 9+ its keys are read as signing certificates
        // (GET_SIGNATURES can come back empty for such a file); before that, the old way.
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : signaturesFlag();
        PackageInfo got = pm.getPackageArchiveInfo(apk.getPath(), flags);
        if (got == null) throw new Refused("it isn't an app");
        if (!c.getPackageName().equals(got.packageName)) throw new Refused("it is a different app");
        long code = Build.VERSION.SDK_INT >= 28 ? got.getLongVersionCode() : got.versionCode;
        if (code != versionCode || code <= installedCode(c)) throw new Refused("it isn't newer");
        try {
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), flags);
            if (!sameSigners(signers(mine), signers(got))) throw new Refused("it isn't signed with this app's key");
        } catch (PackageManager.NameNotFoundException e) {
            throw new Refused("can't read this app's own key");
        }
    }

    @SuppressWarnings("deprecation")
    private static int signaturesFlag() {
        return PackageManager.GET_SIGNATURES;
    }

    /** The keys an app is signed with (on 9+: its signer, with any key it rotated from). */
    @SuppressWarnings("deprecation")
    static Signature[] signers(PackageInfo p) {
        if (Build.VERSION.SDK_INT >= 28) {
            if (p.signingInfo == null) return null;
            return p.signingInfo.hasMultipleSigners() ? p.signingInfo.getApkContentsSigners() : p.signingInfo.getSigningCertificateHistory();
        }
        return p.signatures;
    }

    static boolean sameSigners(Signature[] a, Signature[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return false;
        java.util.Set<String> x = new java.util.HashSet<>(), y = new java.util.HashSet<>();
        for (Signature s : a) x.add(s.toCharsString());
        for (Signature s : b) y.add(s.toCharsString());
        return x.equals(y);
    }

    /** Hands the verified file to Android's installer; Fire TV then asks the viewer (UpdateReceiver). */
    static void install(Context c, File apk) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        params.setSize(apk.length());
        int id = pi.createSession(params);
        try {
            commit(c, pi, id, apk);
        } catch (Exception e) {
            pi.abandonSession(id);            // a half-written session would otherwise stay on the TV
            throw e;
        }
    }

    private static void commit(Context c, PackageInstaller pi, int id, File apk) throws Exception {
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("tvhome.apk", 0, apk.length())) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent done = new Intent(c, UpdateReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
        }
    }

    /** Android's installer reports here: it needs the viewer's OK (Fire TV's "Install?" screen), or it's done. */
    public static final class UpdateReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) {
                    ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(ask);
                }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                Log.w(TAG, "install: " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            }
        }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setRequestProperty("User-Agent", "TVHome-Updater");      // GitHub asks for one; nothing about this TV
        h.setRequestProperty("Accept", "application/vnd.github+json");
        h.setInstanceFollowRedirects(true);
        if (!url.startsWith("https://")) throw new Refused("not a secure address");
        return h;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = open(url);
        try {
            if (h.getResponseCode() == 404) throw new java.io.FileNotFoundException(url);
            try (InputStream in = h.getInputStream()) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    total += n;
                    if (total > 2 * 1024 * 1024) throw new Refused("an answer too large");
                    b.write(buf, 0, n);
                }
                return b.toString("UTF-8");
            }
        } finally {
            h.disconnect();
        }
    }

    private static void download(String url, File to, long size) throws Exception {
        HttpURLConnection h = open(url);
        h.setRequestProperty("Accept", "application/octet-stream");
        try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            for (int n; (n = in.read(buf)) > 0; ) {
                total += n;
                if (total > size) throw new Refused("the download is larger than it should be");
                out.write(buf, 0, n);
            }
        } finally {
            h.disconnect();
        }
    }
}
