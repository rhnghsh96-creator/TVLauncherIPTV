package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The IPTV account, over the "Xtream Codes" player API that most IPTV providers speak: one address, a username
 * and a password give three libraries: live channels, films, and series.
 *
 * The owner types the account in on the TV. It is kept only in this app's private settings on the stick and is
 * sent only to the provider's own address. The libraries themselves are kept in IptvDb; they are fetched when
 * the account is added, when the owner asks, or when they are older than the owner's chosen number of days:
 * never just because the app was opened.
 */
final class Xtream {

    static final int LIVE = 0, MOVIES = 1, SERIES = 2;
    static final String[] NAMES = {"Live TV", "Movies", "Series"};
    private static final String TAG = "Xtream", PREFS = "iptv";
    private static final String[] LIST = {"get_live_streams", "get_vod_streams", "get_series"},
            CATS = {"get_live_categories", "get_vod_categories", "get_series_categories"};

    /** One channel, film or series. */
    static final class Item {
        long row, added;
        int kind, num;
        float rating;
        boolean archive;
        /** How many days back a channel keeps its programmes for catch-up (0: none; 1 also where the provider did not say). */
        int archiveDays;
        String id = "", name = "", icon = "", cat = "", ext = "", year = "", clean = "", epg = "", lang = "";
        /** Picture quality as the name tells it: 3 4K, 2 Full HD, 1 HD, 0 not said, -1 filmed in a cinema. */
        int q;
        /** How many versions of this title the account has (languages, qualities); this is the best of them. */
        int versions = 1;

        String key() {
            return kind + ":" + id;
        }

        /** The name to show: a channel's as the provider wrote it, a title's without year and quality tags. */
        String title() {
            return kind == LIVE ? name : clean;
        }
    }

    static final class Cat {
        String id = "", name = "", lang = "";
        int count;
    }

    static final class Episode {
        String id = "", title = "", ext = "mp4", plot = "", image = "";
        int season, num, secs;
    }

    private Xtream() {
    }

    // ---- the account -----------------------------------------------------------------------------------

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean signedIn(Context c) {
        return !prefs(c).getString("server", "").isEmpty();
    }

    static String user(Context c) {
        return prefs(c).getString("user", "");
    }

    static String accountLine(Context c) {
        SharedPreferences p = prefs(c);
        String until = p.getString("expires", "");
        return p.getString("user", "") + (until.isEmpty() ? "" : "   ·   until " + until);
    }

    /** The provider's host name ("" when signed out): its own pictures may come from a server at home. */
    static String providerHost(Context c) {
        try {
            return new URL(prefs(c).getString("server", "")).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    /** How many streams the account may play at once (1 if the provider does not say). */
    static int connections(Context c) {
        return Math.max(1, prefs(c).getInt("connections", 1));
    }

    /** "example.com:8080/" or "http://example.com/player_api.php" become "http://example.com:8080". */
    static String tidy(String server) {
        String s = server.trim();
        if (s.isEmpty()) return s;
        if (!s.matches("(?i)^https?://.*")) s = "http://" + s;
        s = s.replaceAll("(?i)/(player_api|get)\\.php.*$", "");
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /**
     * The address to use for a server: exactly as the owner gave it (http:// when no scheme was typed, as before).
     * Switching to https by itself was tried and taken out: some providers' https answers the API but not the
     * streams, and nothing that works today may stop working. Typing https:// in the server field uses https.
     */
    static List<String> tries(String server) {
        String s = tidy(server);
        List<String> out = new ArrayList<>();
        if (!s.isEmpty()) out.add(s);
        return out;
    }

    /** The same server with http and https taken as one: "https://a.tv:8080" and "http://a.tv:8080" match. */
    static boolean sameServer(String a, String b) {
        return a.replaceFirst("(?i)^https?://", "").equalsIgnoreCase(b.replaceFirst("(?i)^https?://", ""));
    }

    /** The other scheme's form of a server address. */
    private static String otherScheme(String server) {
        return server.regionMatches(true, 0, "https://", 0, 8) ? "http://" + server.substring(8)
                : server.regionMatches(true, 0, "http://", 0, 7) ? "https://" + server.substring(7) : server;
    }

    /**
     * The provider's answer about an account, from the first of tries() that answers like a provider, with the
     * address that did; the last failure is thrown when none does.
     */
    private static Object[] firstAnswer(String server, String user, String pass) throws Exception {
        Exception last = new java.io.IOException("no address");
        List<String> all = tries(server);
        for (int i = 0; i < all.size(); i++) {
            boolean probe = i < all.size() - 1;         // an https try that fails must not hold the sign-in long
            try {
                JSONObject o = new JSONObject(text(api(all.get(i), user, pass, null), probe ? 6000 : 15000));
                if (o.optJSONObject("user_info") != null || !probe) return new Object[]{o, all.get(i)};
            } catch (Exception e) {
                last = e;
            }
        }
        throw last;
    }

    /**
     * Checks an account with the provider and, if it is accepted, keeps it. Returns null on success, or a
     * sentence saying what went wrong. Network call: off the main thread.
     */
    static String signIn(Context c, String server, String user, String pass) {
        if (tidy(server).isEmpty() || user.trim().isEmpty() || pass.isEmpty()) return "Fill in all three: the address, the username and the password.";
        try {
            Object[] answer = firstAnswer(server, user.trim(), pass.trim());
            JSONObject o = (JSONObject) answer[0];
            server = (String) answer[1];                 // remembered as it worked: https when the provider has it
            JSONObject info = o.optJSONObject("user_info");
            if (info == null || info.optInt("auth", 0) != 1) return "The provider did not accept that username and password.";
            String status = info.optString("status", "Active");
            if (!"Active".equalsIgnoreCase(status)) return "The provider says this account is " + status.toLowerCase(Locale.US) + ".";
            String until = "";
            long exp = info.optLong("exp_date", 0);
            if (exp > 0) until = new java.text.SimpleDateFormat("d MMM yyyy", Locale.US).format(new java.util.Date(exp * 1000));
            // The same provider reached over https now counts as the same account: its lists and marks stay.
            boolean same = sameServer(server, prefs(c).getString("server", "")) && user.trim().equals(prefs(c).getString("user", ""));
            prefs(c).edit().putString("server", server).putString("user", user.trim()).putString("pass", pass.trim())
                    .putString(TLS_TRIED, server).putString("expires", until).putInt("connections", info.optInt("max_connections", 1)).apply();
            if (!same) {
                forgetTitlesIfNew(c, server, user.trim());
                forget(c);
            }
            return null;
        } catch (java.net.UnknownHostException e) {
            return "That address could not be found. Check the spelling.";
        } catch (org.json.JSONException e) {
            return "That address answered, but not like an IPTV provider. Check it.";
        } catch (Exception e) {
            Log.w(TAG, "sign-in failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
            return "Could not reach the provider. Check the address and the connection.";
        }
    }

    static void signOut(Context c) {
        SharedPreferences p = prefs(c);
        int days = p.getInt("auto_days", 3);
        p.edit().clear().putInt("auto_days", days).apply();
        forget(c);
    }

    /**
     * Another account than the last one signed in on this TV: every profile's favourites, Continue Watching and
     * channel tiles are dropped. They are kept by the provider's numbers, which a new provider gives to other
     * titles: a "BBC One" tile tuned whatever the new one numbers the same. Signing out and back in to the same
     * account keeps them (signing out keeps them by design). Only a fingerprint of the account is kept, never
     * its address or name, in a file signing out leaves alone.
     */
    static void forgetTitlesIfNew(Context c, String server, String user) {
        SharedPreferences owner = c.getApplicationContext().getSharedPreferences("iptv_owner", Context.MODE_PRIVATE);
        String mark = accountMark(server, user), was = owner.getString("mark", "");
        // The mark kept from the same provider over the other scheme (before https was tried) is the same account.
        if (!was.isEmpty() && !was.equals(mark) && !was.equals(accountMark(otherScheme(server), user))) {
            for (String[] p : Profiles.all(c)) {
                SharedPreferences sp = c.getSharedPreferences(Profiles.file(p[0]), Context.MODE_PRIVATE);
                SharedPreferences.Editor e = sp.edit().remove("iptv_fav").remove("iptv_seen");
                // Everything else kept by the old provider's numbers: learnt intros and credits, chosen audio and
                // subtitles, looks, the titles still to be asked about, list orders. Under another provider the
                // same numbers are other titles.
                for (String k : sp.getAll().keySet()) {
                    if (k.startsWith("iptv_skips_") || k.startsWith("iptv_intro_") || k.startsWith("iptv_av_")
                            || k.startsWith("iptv_track_") || k.startsWith("iptv_look_") || k.equals("iptv_ask") || k.equals("iptv_asked"))
                        e.remove(k);
                }
                HomeChannels.dropAll(e);
                e.apply();
            }
        }
        owner.edit().putString("mark", mark).apply();
    }

    /**
     * Notes the account now signed in as the one the profiles' lists belong to. Also catches an account that
     * arrived another way (Receive from another TV) or was signed in before this was kept.
     */
    private static void noteOwner(Context c) {
        SharedPreferences p = prefs(c);
        if (!signedIn(c)) return;
        c.getSharedPreferences("iptv_owner", Context.MODE_PRIVATE).edit()
                .putString("mark", accountMark(p.getString("server", ""), p.getString("user", ""))).apply();
    }

    /** A one-way fingerprint of an account (provider address and username): tells accounts apart, reveals neither. */
    static String accountMark(String server, String user) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest((server + "\n" + user).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 12; i++) b.append(String.format(Locale.US, "%02x", h[i] & 0xFF));
            return b.toString();
        } catch (Exception e) {
            return String.valueOf((server + "\n" + user).hashCode());
        }
    }

    /** Drops the saved libraries (another account, or signed out). */
    private static void forget(Context c) {
        boolean running;
        synchronized (LOCK) {
            account++;                   // a refresh under way sees this and keeps nothing more of the old account
            running = busy;
        }
        prefs(c).edit().remove("at0").remove("at1").remove("at2").remove("n0").remove("n1").remove("n2")
                .remove("z0").remove("z1").remove("z2").apply();
        // A refresh saving a library holds the database for many seconds, and sign out is pressed on the screen:
        // emptying it here froze the screen until then. That refresh empties it instead, as it stops.
        // (signOut runs on the main thread: it empties the database on a worker.)
        if (!running) {
            final Context app = c.getApplicationContext();
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) Ui.work(() -> IptvDb.get(app).clear());
            else IptvDb.get(c).clear();
        }
        // The wide pictures are kept by title number, and another provider gives the same numbers to other titles.
        WIDE.clear();
        for (int k = 0; k < 3; k++) {
            new File(c.getCacheDir(), "iptv_list" + k + ".json").delete();
            new File(c.getCacheDir(), "iptv_cats" + k + ".json").delete();
        }
    }

    private static String api(String server, String user, String pass, String action) throws Exception {
        return server + "/player_api.php?username=" + URLEncoder.encode(user, "UTF-8") + "&password=" + URLEncoder.encode(pass, "UTF-8")
                + (action == null ? "" : "&action=" + action);
    }

    private static String api(Context c, String action) throws Exception {
        SharedPreferences p = prefs(c);
        return api(p.getString("server", ""), p.getString("user", ""), p.getString("pass", ""), action);
    }

    // ---- fetching the libraries ------------------------------------------------------------------------

    /** True while the libraries are being fetched; `status` says how far it has got, for any screen to show. */
    static volatile boolean busy;
    /** Guards `busy` and `account` together, so a sign-out and the end of a refresh cannot miss each other. */
    private static final Object LOCK = new Object();
    /** Counts sign-outs and account changes in this run: a refresh keeps its lists only if this did not move. */
    private static volatile int account;
    static volatile String status = "";
    static volatile String problem = "";
    /** How far a refresh has got, 0 to 1 over all three libraries, for a progress bar. */
    static volatile float progress;

    /** When a library was last fetched (0 if never). */
    static long fetchedAt(Context c, int kind) {
        return prefs(c).getLong("at" + kind, 0);
    }

    /**
     * True when the last fetch of a library found it empty at the provider (an account with no series, say), within
     * the last EMPTY_TRUST_MS: after that the empty library counts as never fetched, in case the provider was only
     * briefly answering with nothing.
     */
    static boolean emptyAtProvider(Context c, int kind) {
        return emptyStillTrusted(prefs(c).getInt("n" + kind, -1), fetchedAt(c, kind), System.currentTimeMillis());
    }

    static final long EMPTY_TRUST_MS = 12 * 3600_000L;

    static boolean emptyStillTrusted(int n, long fetchedAt, long now) {
        return n == 0 && now - fetchedAt < EMPTY_TRUST_MS && now >= fetchedAt;    // a stamp from the future (a clock fixed later) is not trusted
    }

    /**
     * An empty answer for a library that has titles is believed only when the refresh before also got one: a
     * provider answering "[]" for a moment used to wipe Movies or Series and hide them for days.
     */
    static boolean trustEmpty(int before, int emptyAnswersBefore) {
        return before == 0 || emptyAnswersBefore >= 1;
    }

    /** True when a saved reply is an empty list ("[]", maybe with spaces). */
    private static boolean emptyReply(File f) {
        if (f.length() > 64) return false;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int got = in.read(b);
            return new String(b, 0, Math.max(0, got), "UTF-8").replaceAll("[\\s\uFEFF]+", "").equals("[]");      // a byte-order mark first is still empty
        } catch (Exception e) {
            return false;
        }
    }

    /** How many days old the lists may get before they are fetched again by themselves; 0 means never. */
    static int autoDays(Context c) {
        return prefs(c).getInt("auto_days", 3);
    }

    /**
     * True when a library has never been fetched, or (with automatic refresh on) the oldest one is older than
     * the chosen number of days. Opening the app only fetches when this says so.
     */
    static boolean due(Context c) {
        long oldest = Long.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            long at = fetchedAt(c, k);
            if (at == 0) return true;
            oldest = Math.min(oldest, at);
        }
        int days = autoDays(c);
        long age = System.currentTimeMillis() - oldest;
        return days > 0 && (age > days * 86_400_000L || age < 0);     // stamped while the clock was ahead: due now
    }

    /**
     * Fetches all three libraries, one after another, on a thread of its own. `only` true skips the ones already
     * fetched once (finishing an interrupted first load). Calls `done` on that thread when finished.
     */
    /** Refreshes asked for while one ran: the libraries, whether only missing ones, and who wants to know. */
    private static int pendingKinds;
    private static boolean pendingMissingOnly = true;
    private static final List<Runnable> pendingDone = new ArrayList<>();

    /** The libraries the refresh now running fetches (bit 1 << kind): 0b111 for a whole refresh. */
    static volatile int kindsNow = 0b111;

    static void refresh(final Context ctx, final boolean onlyMissing, final Runnable done) {
        refresh(ctx, onlyMissing, done, 0b111);
    }

    /**
     * Whether the live channels were fetched more than `hours` ago. Providers add each game's own channel only hours
     * before it ("NBA 04 | Raptors vs Rockets (date)"), so the Sports page wants them fresher than films do.
     */
    static boolean liveOlderThan(Context c, int hours) {
        long at = fetchedAt(c, Xtream.LIVE);
        return at > 0 && System.currentTimeMillis() - at > hours * 3_600_000L;
    }

    /** As refresh, for the libraries in `kinds` only (bit 1 << kind): the live channels alone, for the Sports page. */
    static void refresh(final Context ctx, final boolean onlyMissing, final Runnable done, final int kinds) {
        final int mine;
        synchronized (LOCK) {
            if (busy) {
                // One runs at a time; this one is kept and runs as soon as that ends (the Sports page's quick fetch
                // of live channels must not swallow a whole refresh asked for meanwhile, nor its own "done").
                pendingKinds |= kinds;
                pendingMissingOnly &= onlyMissing;
                if (done != null) pendingDone.add(done);
                return;
            }
            busy = true;
            kindsNow = kinds;
            mine = account;
        }
        problem = "";
        final Context c = ctx.getApplicationContext();
        new Thread(() -> {
            // Below the screen: parsing a hundred thousand names must not make the selector stutter.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try {
                noteOwner(c);
                for (int k = 0; k < 3; k++) {
                    if (onlyMissing && fetchedAt(c, k) > 0) continue;
                    if ((kinds & (1 << k)) == 0) continue;
                    if (account != mine) break;          // signed out (or another account): nothing more is fetched
                    final int kind = k;
                    File cat = new File(c.getCacheDir(), "iptv_cats" + k + ".json"), list = new File(c.getCacheDir(), "iptv_list" + k + ".json");
                    try {
                        // Each library is a third of the bar: fetching is its first 40%, saving the rest, measured
                        // against how many it held last time (or a guess from the reply's size on a first load).
                        final float base = k / 3f;
                        status = "Updating " + NAMES[k];
                        progress = base + 0.03f;
                        save(api(c, CATS[k]), cat);
                        progress = base + 0.06f;
                        save(api(c, LIST[k]), list);
                        progress = base + 0.4f / 3f;
                        if (account != mine) break;
                        int before = IptvDb.get(c).count(k);
                        boolean empty = emptyReply(list);
                        if (empty && !trustEmpty(before, prefs(c).getInt("z" + k, 0))) {
                            prefs(c).edit().putInt("z" + k, 1).apply();
                            throw new java.io.IOException("empty list, not believed yet");
                        }
                        prefs(c).edit().putInt("z" + k, empty ? 1 : 0).apply();
                        final int expect = Math.max(1, before > 0 ? before : (int) (list.length() / 600));
                        int n = IptvDb.get(c).replace(k, cat, list, count -> progress = base + (0.4f + 0.6f * Math.min(1f, count / (float) expect)) / 3f);
                        synchronized (LOCK) {
                            // Signed out while this library was saved: it is the old account's, and is emptied below.
                            if (account != mine) break;
                            // How many came is kept too: a library the provider has nothing in is not fetched again on every open.
                            prefs(c).edit().putLong("at" + k, System.currentTimeMillis()).putInt("n" + k, n).apply();
                        }
                        Log.i(TAG, NAMES[k] + ": " + n);
                    } catch (Exception e) {
                        Log.w(TAG, "refresh of " + NAMES[k] + " failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
                        problem = prefs(c).getBoolean("refused", false)
                                ? "Your provider did not accept the account: it may have expired. Settings, Account to sign in again."
                                : "Could not update " + NAMES[k] + ". What was saved before is still here.";
                    } finally {
                        cat.delete();          // the replies are large; only the database is kept
                        list.delete();
                    }
                }
            } finally {
                status = "";
                progress = 0f;
                // Signed out meanwhile: the database is emptied here, off the screen's thread (see forget), as many
                // times as that happened, and only then is the refresh over.
                int cleared = mine;
                while (true) {
                    int now;
                    synchronized (LOCK) {
                        now = account;
                        if (now == cleared) {
                            busy = false;
                            break;
                        }
                    }
                    cleared = now;
                    try {
                        IptvDb.get(c).clear();
                    } catch (Exception e) {
                        Log.w(TAG, "emptying the lists failed: " + e.getClass().getSimpleName());
                    }
                }
                if (done != null) done.run();
                // What was asked while this ran: now, as one refresh.
                final int more;
                final boolean moreMissingOnly;
                final List<Runnable> moreDone;
                synchronized (LOCK) {
                    more = pendingKinds;
                    moreMissingOnly = pendingMissingOnly;
                    moreDone = new ArrayList<>(pendingDone);
                    pendingKinds = 0;
                    pendingMissingOnly = true;
                    pendingDone.clear();
                }
                if (more != 0 && signedIn(c)) {
                    refresh(c, moreMissingOnly, moreDone.isEmpty() ? null : () -> {
                        for (Runnable r : moreDone) r.run();
                    }, more);
                    return;
                }
                for (Runnable r : moreDone) r.run();
                // An account signed in while this was stopping was refused a refresh (one runs at a time): it gets one now.
                if (cleared != mine && signedIn(c)) refresh(c, true, null);
            }
        }, "iptv-refresh").start();
    }

    /** The server address an https try was last made for, so a provider without https is asked only once. */
    private static final String TLS_TRIED = "tls_tried";


    /** A series' episodes, in season and episode order. Network call: off the main thread. */
    static List<Episode> episodes(Context c, String seriesId) throws Exception {
        JSONObject o = new JSONObject(text(api(c, "get_series_info") + "&series_id=" + URLEncoder.encode(seriesId, "UTF-8")));
        List<Episode> out = new ArrayList<>();
        JSONObject si = o.optJSONObject("info");
        if (si != null) {
            String wide = firstPicture(si.opt("backdrop_path"));
            if (!wide.isEmpty()) WIDE.put("2:" + seriesId, wide);
        }
        Object eps = o.opt("episodes");
        List<JSONArray> seasons = new ArrayList<>();
        List<Integer> seasonNums = new ArrayList<>();          // the provider's own grouping: "1", "2", ... (-1 if not a number, 0 for Specials)
        if (eps instanceof JSONObject) {
            JSONObject by = (JSONObject) eps;
            List<String> keys = new ArrayList<>();
            for (java.util.Iterator<String> it = by.keys(); it.hasNext(); ) keys.add(it.next());
            java.util.Collections.sort(keys, (a, b) -> num(a) - num(b));
            for (String k : keys) if (by.optJSONArray(k) != null) {
                seasons.add(by.optJSONArray(k));
                seasonNums.add(isNumber(k) ? num(k) : -1);
            }
        } else if (eps instanceof JSONArray) {
            JSONArray arr = (JSONArray) eps;
            for (int i = 0; i < arr.length(); i++) if (arr.optJSONArray(i) != null) seasons.add(arr.optJSONArray(i));
        }
        for (int si2 = 0; si2 < seasons.size(); si2++) {
            JSONArray season = seasons.get(si2);
            // Some providers leave "season" out or say 1 on every episode; the group the episode sits in is then the truth.
            // Group "0" is the Specials: season 0 of its own, never counted as Season 1.
            int given = si2 < seasonNums.size() ? seasonNums.get(si2) : -1;
            boolean specials = given == 0;
            int group = given > 0 ? given : given < 0 && seasons.size() > 1 ? si2 + 1 : 0;
            for (int i = 0; i < season.length(); i++) {
                JSONObject e = season.optJSONObject(i);
                if (e == null) continue;
                Episode x = new Episode();
                x.id = field(e, "id");
                x.title = field(e, "title");
                x.ext = field(e, "container_extension");
                if (x.ext.isEmpty()) x.ext = "mp4";
                x.season = specials ? 0 : group > 0 ? group : e.optInt("season", 1);
                x.num = e.optInt("episode_num", i + 1);
                JSONObject info = e.optJSONObject("info");
                if (info != null) {
                    x.plot = info.isNull("plot") ? "" : info.optString("plot");
                    x.secs = info.optInt("duration_secs");
                    x.image = info.isNull("movie_image") ? "" : info.optString("movie_image").trim();
                }
                if (!x.id.isEmpty()) out.add(x);
            }
        }
        sortEpisodes(out);
        return out;
    }

    /**
     * Season by season with the Specials (season 0) last, each season by episode number: Play on a series not yet
     * watched starts S1 E1, and "next" is the following episode even when the provider lists them out of order.
     */
    static void sortEpisodes(List<Episode> eps) {
        java.util.Collections.sort(eps, (a, b) -> {
            int sa = a.season == 0 ? Integer.MAX_VALUE : a.season, sb = b.season == 0 ? Integer.MAX_VALUE : b.season;
            return sa != sb ? Integer.compare(sa, sb) : Integer.compare(a.num, b.num);
        });
    }

    private static boolean isNumber(String s) {
        return s.trim().matches("\\d+");
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** What the provider knows about one film: {plot, cast, director, genre, year, minutes, picture}. Network call. */
    /** Wide pictures (backdrops) the provider sent for a title, by its key; filled as titles are opened. */
    static final java.util.Map<String, String> WIDE = new java.util.concurrent.ConcurrentHashMap<>();

    /** The first picture address in the provider's backdrop field, which comes as a list or as one address. */
    private static String firstPicture(Object v) {
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int k = 0; k < a.length(); k++) {
                String u = a.optString(k, "").trim();
                if (u.startsWith("http")) return u;
            }
        } else if (v instanceof String && ((String) v).trim().startsWith("http")) return ((String) v).trim();
        return "";
    }

    /** What the provider says a film's file holds, by its key: {picture tag ("4K HDR"), sound tag ("Dolby 5.1")}. */
    static final java.util.Map<String, String[]> AV = new java.util.concurrent.ConcurrentHashMap<>();

    /** The picture in a tag or two: "4K", "Full HD", with "HDR10", "HLG" or "Dolby Vision" when it has one. */
    static String pictureTag(int height, String codec, String transfer) {
        String q = height >= 1800 ? "4K" : height >= 1000 ? "Full HD" : height >= 700 ? "HD" : height > 0 ? "SD" : "";
        String c = codec == null ? "" : codec.toLowerCase(java.util.Locale.ROOT), t = transfer == null ? "" : transfer.toLowerCase(java.util.Locale.ROOT);
        String hdr = c.startsWith("dv") || c.contains("dvh") || c.contains("dolby") ? "Dolby Vision" : t.contains("2084") || t.equals("pq") ? "HDR10" : t.contains("hlg") || t.contains("b67") ? "HLG" : "";
        return (q + " " + hdr).trim();
    }

    /** The sound in a tag: "Dolby Atmos", "Dolby 5.1", "DTS 7.1", "5.1", "Stereo". */
    static String soundTag(String codec, int channels, String profile) {
        String c = codec == null ? "" : codec.toLowerCase(java.util.Locale.ROOT), pr = profile == null ? "" : profile.toLowerCase(java.util.Locale.ROOT);
        if (pr.contains("atmos") || pr.contains("joc") || c.contains("joc") || c.contains("atmos")) return "Dolby Atmos";
        String layout = channels >= 8 ? "7.1" : channels >= 6 ? "5.1" : channels == 2 ? "Stereo" : channels == 1 ? "Mono" : "";
        String brand = c.contains("truehd") ? "Dolby TrueHD" : c.contains("ac3") || c.contains("ac-3") || c.contains("eac3") ? "Dolby"
                : c.contains("dts") ? "DTS" : c.contains("flac") ? "FLAC" : "";
        if (brand.isEmpty()) return layout;
        if (layout.equals("Stereo") || layout.equals("Mono") || layout.isEmpty()) return brand.equals("Dolby") ? "Dolby Digital" : brand;
        return brand + " " + layout;
    }

    static String[] movieInfo(Context c, String id) throws Exception {
        JSONObject o = new JSONObject(text(api(c, "get_vod_info") + "&vod_id=" + URLEncoder.encode(id, "UTF-8")));
        JSONObject i = o.optJSONObject("info");
        if (i == null) return new String[]{"", "", "", "", "", "", ""};
        try {
            JSONObject v = i.optJSONObject("video"), au = i.optJSONObject("audio");
            String pic = v == null ? "" : pictureTag(v.optInt("height"), field(v, "codec_name") + " " + field(v, "codec_tag_string"), field(v, "color_transfer"));
            String snd = au == null ? "" : soundTag(au.optString("codec_name"), au.optInt("channels"), au.optString("profile"));
            if (!pic.isEmpty() || !snd.isEmpty()) AV.put("1:" + id, new String[]{pic, snd});
        } catch (Exception ignored) {
        }
        String wide = firstPicture(i.opt("backdrop_path"));
        if (!wide.isEmpty()) WIDE.put("1:" + id, wide);
        String date = field(i, "releasedate");
        if (date.isEmpty()) date = field(i, "release_date");
        return new String[]{field(i, "plot"), field(i, "cast"), field(i, "director"), field(i, "genre"),
                date.length() >= 4 ? date.substring(0, 4) : "", String.valueOf(i.optInt("duration_secs") / 60), field(i, "movie_image")};
    }

    private static String field(JSONObject o, String name) {
        return o.isNull(name) ? "" : o.optString(name).trim();
    }

    /**
     * A channel's schedule from now on. Kept on the stick for six hours, so moving up and down a list does not
     * ask the provider again; `fresh` asks regardless. Network call when it has to ask: off the main thread.
     */
    static List<IptvDb.Show> schedule(Context c, String streamId, boolean fresh) {
        IptvDb db = IptvDb.get(c);
        long age = System.currentTimeMillis() - db.guideAge(streamId);
        List<IptvDb.Show> kept = db.guide(streamId, 24);
        // Kept for six hours; but a kept schedule that has run out (all its programmes over) while the channel did
        // have one is asked for again, after ten minutes (a channel with none stays "none" for the six hours).
        if (!fresh && age >= 0 && age < 6 * 3600_000L && (!kept.isEmpty() || age < 10 * 60_000L || !db.guideHadShows(streamId))) return kept;
        List<IptvDb.Show> got = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(text(api(c, "get_short_epg") + "&stream_id=" + URLEncoder.encode(streamId, "UTF-8") + "&limit=14"));
            JSONArray l = o.optJSONArray("epg_listings");
            for (int i = 0; l != null && i < l.length(); i++) {
                JSONObject e = l.getJSONObject(i);
                IptvDb.Show s = new IptvDb.Show();
                s.title = decode(field(e, "title"));
                s.about = decode(field(e, "description"));
                s.start = e.optLong("start_timestamp", 0) * 1000;
                s.stop = e.optLong("stop_timestamp", 0) * 1000;
                if (s.start > 0 && !s.title.isEmpty()) got.add(s);
                // The provider's clock: its own written times beside the true ones, for catch-up addresses (timeshiftUrl).
                if (i == 0) {
                    long off = offsetFrom(field(e, "start"), e.optLong("start_timestamp", 0));
                    if (off != Long.MIN_VALUE) c.getSharedPreferences("iptv_net", Context.MODE_PRIVATE).edit().putLong("epg_offset", off).apply();
                }
            }
            // While a library is being written the schedule is not kept (that would wait for the whole write): it
            // is shown as fetched, and asked for again next time.
            // An empty answer (the provider busy, or throttling while a stream plays) never wipes a schedule kept
            // that still has programmes to come: the kept one stands.
            if (IptvDb.upcoming(got, 1, System.currentTimeMillis()).isEmpty() && !kept.isEmpty()) return kept;
            if (!db.saveGuide(streamId, got)) return IptvDb.upcoming(got, 24, System.currentTimeMillis());
        } catch (Exception e) {
            Log.w(TAG, "schedule failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
            return kept;
        }
        return db.guide(streamId, 24);
    }

    private static String decode(String s) {
        try {
            return new String(Base64.decode(s, Base64.DEFAULT), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return s.trim();
        }
    }

    // ---- addresses to play -----------------------------------------------------------------------------

    /** True for a channel's plain-stream address (the form `url(c, x, true)` gives). */
    static boolean isAltLive(String address) {
        return address != null && address.endsWith(".ts");
    }

    /** Where a channel or film plays from. `liveAsTs` picks the plain stream over the segmented one for a channel. */
    static String url(Context c, Item x, boolean liveAsTs) {
        SharedPreferences p = prefs(c);
        String base = p.getString("server", "") + "/" + (x.kind == LIVE ? "live" : "movie") + "/" + enc(p.getString("user", "")) + "/"
                + enc(p.getString("pass", "")) + "/" + x.id;
        return base + "." + (x.kind == LIVE ? (liveAsTs ? "ts" : "m3u8") : (x.ext.isEmpty() ? "mp4" : x.ext));
    }

    static String url(Context c, Episode e) {
        SharedPreferences p = prefs(c);
        return p.getString("server", "") + "/series/" + enc(p.getString("user", "")) + "/" + enc(p.getString("pass", "")) + "/" + e.id
                + "." + (e.ext.isEmpty() ? "mp4" : e.ext);
    }

    /**
     * The provider's clock against the true time: its written start ("2026-11-28 12:30:00", in its own zone) less
     * the same moment as a timestamp (seconds), to the quarter hour. Long.MIN_VALUE when either is missing or unreadable.
     */
    static long offsetFrom(String written, long timestampSec) {
        if (written == null || written.length() < 16 || timestampSec <= 0) return Long.MIN_VALUE;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long asUtc = f.parse(written.substring(0, 16)).getTime();
            return Math.round((asUtc - timestampSec * 1000) / 900_000.0) * 900_000L;
        } catch (Exception e) {
            return Long.MIN_VALUE;
        }
    }

    /** The part of a catch-up address after the account: "{minutes}/{yyyy-MM-dd:HH-mm}/{id}.ts", in the provider's clock. */
    static String timeshiftPath(String id, long startMs, int minutes, long providerOffsetMs) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return Math.max(1, minutes) + "/" + f.format(new java.util.Date(startMs + providerOffsetMs)) + "/" + id + ".ts";
    }

    /**
     * Where a programme of a catch-up channel plays from its start (`minutes` long), built as `url` builds a
     * channel's. Never logged: it holds the account.
     */
    static String timeshiftUrl(Context c, Item x, long startMs, int minutes) {
        SharedPreferences p = prefs(c);
        long off = c.getSharedPreferences("iptv_net", Context.MODE_PRIVATE).getLong("epg_offset", 0);
        return p.getString("server", "") + "/timeshift/" + enc(p.getString("user", "")) + "/" + enc(p.getString("pass", "")) + "/"
                + timeshiftPath(x.id, startMs, minutes, off);
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    // ---- names -----------------------------------------------------------------------------------------

    private static final Pattern YEAR = Pattern.compile("[\\(\\[ ]((?:19|20)\\d{2})[\\)\\] ]?");
    private static final Pattern NOISE = Pattern.compile("(?i)\\b(4k|uhd|fhd|hd|sd|hevc|h265|h264|x264|x265|1080p|720p|2160p|multi|dual audio|dubbed|subbed|cam)\\b");
    private static final Pattern PREFIX = Pattern.compile("^[A-Za-z]{2,3}\\s*[-:|]\\s+");
    private static final Pattern YEAR_IN_BRACKETS = Pattern.compile("[\\(\\[](?:19|20)\\d{2}[\\)\\]]");
    private static final Pattern BRACKETS = Pattern.compile("[\\[\\(][^\\]\\)]*[\\]\\)]");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern TAIL = Pattern.compile("\\s*[-|:]\\s*$|\\s+(?:19|20)\\d{2}$");
    private static final Pattern NOT_PLAIN = Pattern.compile("[^a-z0-9]");

    /** A provider's name for a title, without the year, quality tags, language notes or a "EN - " style prefix. */
    static String clean(String name) {
        String s = PREFIX.matcher(name).replaceFirst("");
        s = YEAR_IN_BRACKETS.matcher(s).replaceAll(" ");
        s = NOISE.matcher(s).replaceAll(" ");
        s = BRACKETS.matcher(s).replaceAll(" ");
        s = SPACES.matcher(s).replaceAll(" ").trim();
        s = TAIL.matcher(s).replaceAll("");
        return s.isEmpty() ? name.trim() : s;
    }

    /** What a provider put in brackets after a title, other than the year: "Tamil", "CAM". Empty if nothing. */
    static String notes(String name) {
        StringBuilder b = new StringBuilder();
        Matcher m = BRACKETS.matcher(name);
        while (m.find()) {
            String inner = m.group().substring(1, m.group().length() - 1).trim();
            if (inner.isEmpty() || inner.matches("(?:19|20)\\d{2}")) continue;
            b.append(b.length() > 0 ? "  ·  " : "").append(inner);
        }
        return b.toString();
    }

    /** Languages a provider may name, each with the words that mean it. The first word is the language's key. */
    private static final String[][] LANGUAGES = {
            {"english"}, {"hindi", "bollywood"}, {"bengali", "bangla"}, {"tamil"}, {"telugu"}, {"malayalam"}, {"kannada"}, {"marathi"},
            {"punjabi"}, {"gujarati"}, {"urdu", "pakistani", "pakistan"}, {"bhojpuri"}, {"odia"}, {"assamese"}, {"nepali"}, {"turkish"}, {"arabic"},
            {"spanish"}, {"french"}, {"german"}, {"italian"}, {"korean"}, {"japanese"}, {"chinese"}, {"russian"}, {"portuguese"},
            {"albanian"}, {"polish"}, {"dutch"}, {"greek"}, {"persian"}, {"thai"}, {"indonesian"},
    };
    /**
     * Words in a category's name that tell its language without naming it: Indian television networks and
     * streaming services, mostly. Only used for categories, never for a title's own name.
     */
    private static final String[][] NETWORKS = {
            {"bengali", "jalsha", "aath", "hoichoi"},
            {"malayalam", "asianet", "surya"},
            {"tamil", "vijay"},
            {"telugu", "star maa", "gemini", "etv"},
            {"marathi", "pravah"},
            {"kannada", "suvarna", "udaya"},
            {"urdu", "hum tv", "geo ", "ary ", "ptv", "express tv", "aplus", "aan tv", "mun tv", "tv one", "green tv", "aur life", "play entertainment", "islamic"},
            {"english", "australian", "hbo", "starz", "apple tv", "oscar", "marvel", "james bond", "harry potter", "star wars", "jurassic", "indiana jones",
                    "fast & furious", "godfather", "alien", "predator", "die hard", "terminator", "rambo", "rocky", "denzel", "morgan freeman", "van damme", "documentar"},
            {"hindi", "indian", "sony", "star plus", "star bharat", "zee tv", "zee5", "sab", "and tv", "colors", "jio", "mx player", "hotstar", "voot", "hungama",
                    "tvf", "ullu", "eros", "balaji", "epic", "khan", "kapoor", "bachchan", "kumar", "khanna", "saregama", "flipkart"},
    };

    /**
     * The language a name states, as its key ("hindi"), or empty. For a title only what stands in brackets
     * counts ("(Tamil)"); for a category (`category` true) any word does, and network names are understood too.
     */
    static String language(String name, boolean category) {
        String low = name.toLowerCase(Locale.US);
        if (!category) {
            Matcher m = BRACKETS.matcher(low);
            StringBuilder inner = new StringBuilder();
            while (m.find()) inner.append(' ').append(m.group());
            low = inner.toString();
            if (low.isEmpty()) return "";
        }
        // "English | Hindi dubbed" is Hindi to listen to: the dubbed language wins when one is named.
        int dub = low.indexOf("dubbed");
        for (String[] lang : LANGUAGES) {
            for (String word : lang) {
                int at = low.indexOf(word);
                if (at >= 0 && dub > at && low.substring(at, dub).trim().equals(word)) return lang[0];
            }
        }
        for (String[] lang : LANGUAGES) for (String word : lang) if (low.contains(word)) return lang[0];
        if (category) for (String[] net : NETWORKS) for (int i = 1; i < net.length; i++) if (low.contains(net[i])) return net[0];
        return "";
    }

    /** The languages the owner wants to see, as keys; empty means every language. */
    /** The name of each language this app knows, as providers write it ("hindi", "tamil"). */
    static String[] languageWords() {
        String[] out = new String[LANGUAGES.length];
        for (int i = 0; i < out.length; i++) out[i] = LANGUAGES[i][0];
        return out;
    }

    /** The languages chosen in Settings, in the order they were chosen. Empty: every language. */
    static List<String> chosen(Context c) {
        List<String> out = new ArrayList<>();
        for (String l : prefs(c).getString("langs", "").split(",")) if (!l.isEmpty()) out.add(l);
        return out;
    }

    /** One language picked for now from a list's Language button; it stands in for the Settings choice. Empty: none. */
    static String quick(Context c) {
        return Profiles.prefs(c).getString("iptv_quick_lang", "");
    }

    static void setQuick(Context c, String language) {
        Profiles.prefs(c).edit().putString("iptv_quick_lang", language == null ? "" : language).apply();
    }

    /** The languages to show right now: the quick pick if there is one, else the Settings choice. */
    static List<String> wanted(Context c) {
        String now = quick(c);
        if (now.isEmpty()) return chosen(c);
        List<String> out = new ArrayList<>();
        out.add(now);
        return out;
    }

    /**
     * How good a version of a title is for this owner, as a number to sort by (smaller is better): first by
     * language, in the order the owner chose them (with no choice: English, then unstated, then the rest),
     * then by picture quality, with copies filmed in a cinema last.
     */
    static String rank(Context c) {
        List<String> want = wanted(c);
        StringBuilder b = new StringBuilder("((CASE lang");
        if (want.isEmpty()) {
            b.append(" WHEN 'english' THEN 0 WHEN '' THEN 1 ELSE 2");
        } else {
            for (int i = 0; i < want.size(); i++) b.append(" WHEN '").append(want.get(i).replaceAll("[^a-z]", "")).append("' THEN ").append(i);
            b.append(" WHEN '' THEN ").append(want.size()).append(" ELSE 50");
        }
        return b.append(" END)*10 + (CASE WHEN q<0 THEN 9 ELSE 3-q END))").toString();
    }

    /** The owner's language choice as a condition for a list, or empty when every language is shown. */
    static String languageFilter(Context c) {
        List<String> want = wanted(c);
        if (want.isEmpty()) return "";
        // Titles that do not say their language are shown only if the owner asked for them too (never with a quick pick).
        StringBuilder b = new StringBuilder(quick(c).isEmpty() && prefs(c).getBoolean("lang_unknown", false) ? "(lang='' OR lang IN (" : "(lang IN (");
        for (int i = 0; i < want.size(); i++) b.append(i > 0 ? "," : "").append('\'').append(want.get(i).replaceAll("[^a-z]", "")).append('\'');
        return b.append("))").toString();
    }

    /** Asks the provider about the account again: when it runs out, and how many streams it may play at once. */
    static void checkAccount(Context c) {
        try {
            JSONObject info = new JSONObject(text(api(c, null))).optJSONObject("user_info");
            // The provider answered and refused the account (expired, changed, or blocked): said in place of a vague
            // "Could not update" on every refresh from now on, until it is accepted again.
            boolean refused = info != null && info.optInt("auth", 0) != 1;
            if (prefs(c).getBoolean("refused", false) != refused && info != null) prefs(c).edit().putBoolean("refused", refused).apply();
            if (info == null || refused) return;
            String until = "";
            long exp = info.optLong("exp_date", 0);
            if (exp > 0) until = new java.text.SimpleDateFormat("d MMM yyyy", Locale.US).format(new java.util.Date(exp * 1000));
            prefs(c).edit().putString("expires", until).putInt("connections", info.optInt("max_connections", 1)).apply();
            Log.i(TAG, "account allows " + info.optInt("max_connections", 1) + " stream(s) at once");
        } catch (Exception e) {
            Log.w(TAG, "account check failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
        }
    }

    private static final Pattern Q4K = Pattern.compile("(?i)\\b(4k|uhd|2160p?)\\b"), QFHD = Pattern.compile("(?i)\\b(fhd|1080p?)\\b"),
            QHD = Pattern.compile("(?i)\\b(hd|720p?)\\b"), QCAM = Pattern.compile("(?i)[\\(\\[ ](cam|hdcam|ts|telesync)[\\)\\] ]");

    /** The picture quality a name claims: 3 for 4K, 2 for Full HD, 1 for HD, -1 for a cinema-camera copy, 0 if it does not say. */
    static int quality(String name) {
        String s = name + " ";
        if (QCAM.matcher(s).find()) return -1;
        if (Q4K.matcher(s).find()) return 3;
        if (QFHD.matcher(s).find()) return 2;
        if (QHD.matcher(s).find()) return 1;
        return 0;
    }

    static String yearIn(String name) {
        Matcher m = YEAR.matcher(name + " ");
        String y = "";
        while (m.find()) y = m.group(1);
        return y;
    }

    /** Letters and digits only, lower case: how two spellings of a title are compared. */
    static String plain(String s) {
        return NOT_PLAIN.matcher(folded(s)).replaceAll("");
    }

    /** Lower case with accents taken off ("Amélie" is "amelie", not "amlie"), "&" as "and". */
    static String folded(String s) {
        String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.US).replace("&", "and"), java.text.Normalizer.Form.NFD);
        return MARKS.matcher(n).replaceAll("");
    }

    /** As plain was before accents were folded: what a library saved by an older version holds, until refreshed. */
    static String plainBefore(String s) {
        return NOT_PLAIN.matcher(s.toLowerCase(Locale.US).replace("&", "and")).replaceAll("");
    }

    private static final Pattern MARKS = Pattern.compile("\\p{M}+"), NOT_LETTER = Pattern.compile("[^\\p{L}\\p{N}]");

    /**
     * What a title is known by when titles are compared and folded: its plain name, or, for a name that has no
     * plain letters or digits at all (a title in another script), the name itself in lower case. Without this
     * every such title would share one empty identity and fold into a single "title" with many "versions".
     */
    static String identity(String clean) {
        String p = plain(clean);
        // A name with letters of another script keeps them all ("पुष्पा 2" is not just "2", which other titles share).
        String all = NOT_LETTER.matcher(folded(clean)).replaceAll("");
        if (all.length() > p.length()) return all;
        return p.isEmpty() ? clean.toLowerCase(Locale.US).trim() : p;
    }

    /** identity as an older version saved it. */
    static String identityBefore(String clean) {
        String p = plainBefore(clean);
        return p.isEmpty() ? clean.toLowerCase(Locale.US).trim() : p;
    }

    /** A year a film can have: 1900 to next year. Anything else in a name is a number, not a year. */
    static boolean plausibleYear(int year, int thisYear) {
        return year >= 1900 && year <= thisYear + 1;
    }

    /**
     * The films or series in the account that match a title from elsewhere (the launcher's Watch Next): same
     * name and, where both give one, the same year. Empty if none; several if the account has versions of it.
     */
    static List<Item> matches(Context c, String title, String year, boolean series) {
        try {
            return signedIn(c) ? IptvDb.get(c).matches(title, year, series, rank(c)) : new ArrayList<Item>();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // ---- plumbing --------------------------------------------------------------------------------------

    private static HttpURLConnection open(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 7.1) tvhome-iptv");
        return c;
    }

    /**
     * Replies read into memory (the account, a series' episodes, a film's details, a guide) are capped: the big
     * lists never come this way, save() streams them to disk.
     */
    static final int TEXT_CAP = 32 * 1024 * 1024;

    private static String text(String address) throws Exception {
        return text(address, 15000);
    }

    private static String text(String address, int connectMs) throws Exception {
        HttpURLConnection c = open(address);
        c.setConnectTimeout(connectMs);
        try (InputStream in = c.getInputStream()) {
            return new String(Kit.readCapped(in, TEXT_CAP), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Saves a reply straight to disk (lists can be many megabytes). */
    private static void save(String address, File to) throws Exception {
        HttpURLConnection c = open(address);
        // A reply that trickles in for ever (or never ends) must not hold every later refresh back: ten minutes
        // and a gigabyte at most. A real list of a hundred thousand titles is tens of megabytes, in a minute or two.
        long until = android.os.SystemClock.elapsedRealtime() + 10 * 60_000L, most = 1L << 30, got = 0;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                got += n;
                if (got > most || android.os.SystemClock.elapsedRealtime() > until) throw new java.io.IOException("reply too long");
            }
        } finally {
            c.disconnect();
        }
        if (to.length() < 2) throw new java.io.IOException("empty reply");
    }
}
