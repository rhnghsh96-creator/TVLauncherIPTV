package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * What the IPTV player remembers for the active profile (favourites, where each film and episode was left, what
 * was watched last) and the pictures it has fetched. All of it stays on the stick.
 */
final class IptvStore {

    private IptvStore() {
    }

    // ---- favourites ------------------------------------------------------------------------------------

    static boolean favourite(Context c, String key) {
        return ("," + Profiles.prefs(c).getString("iptv_fav", "") + ",").contains("," + key + ",");
    }

    static boolean toggleFavourite(Context c, String key) {
        SharedPreferences p = Profiles.prefs(c);
        List<String> all = new ArrayList<>();
        for (String k : p.getString("iptv_fav", "").split(",")) if (!k.isEmpty()) all.add(k);
        boolean now = !all.remove(key);
        if (now) all.add(0, key);
        p.edit().putString("iptv_fav", android.text.TextUtils.join(",", all)).apply();
        return now;
    }

    // ---- what OK and Menu do to a title or a channel, in words (no Android: tested on the computer) ----------

    /** What pressing Favourite does now, as Encore's marks say it (Today.markLabel). */
    static String favouriteLabel(boolean on) {
        return on ? "Remove from favourites" : "Add to favourites";
    }

    /** What a press on Favourite did, for the notice. */
    static String favouriteNotice(boolean on) {
        return on ? "Added to your favourites" : "Removed from your favourites";
    }

    /** The quick menu's rows that are not a mark of Encore's (those are the Library flags, all above zero). */
    static final int Q_PLAY = -1, Q_FAV = -2, Q_PAGE = -3, Q_EXTRA = -100;

    /**
     * The rows of the quick menu (Menu on a poster or a channel), in order: Play, the list's own extra rows (a
     * Continue Watching card's "Remove from Continue Watching"), the favourite, then for a film or series
     * Encore's marks and its page. A row is a Library flag, Q_PLAY, Q_FAV, Q_PAGE, or Q_EXTRA - i for extra i.
     */
    static List<Integer> quickOrder(boolean live, boolean play, int extras) {
        List<Integer> out = new ArrayList<>();
        if (play) out.add(Q_PLAY);
        for (int i = 0; i < extras; i++) out.add(Q_EXTRA - i);
        out.add(Q_FAV);
        if (live) return out;
        out.addAll(Today.markOrder(0));
        out.add(Q_PAGE);
        return out;
    }

    /** One quick-menu row's words for its state now: `flags` are Encore's marks on the title. */
    static String quickWord(int row, String playWords, boolean favourite, int flags, List<String> extras) {
        if (row == Q_PLAY) return playWords;
        if (row == Q_FAV) return favouriteLabel(favourite);
        if (row == Q_PAGE) return "Open its page";
        if (row <= Q_EXTRA) return extras.get(Q_EXTRA - row);
        return Today.markLabel(row, (flags & row) != 0);
    }

    /** What Play says in the quick menu: how much is left when a film was begun, "Up next" for a series' next one. */
    static String playWords(Seen s, boolean live) {
        if (live || s == null) return "Play";
        if (s.pos == UP_NEXT) return "Play the next episode";
        if (!s.finished() && s.pos > 30_000 && s.dur > 0) return "Resume  ·  " + IptvActivity.shortLeft(s.dur - s.pos) + " left";
        return "Play";
    }

    /**
     * Whether mark `flag` is already on in `flags`. The quick menu offered to add it (the title was not known as
     * marked there), so finding it on means saying so rather than switching it off.
     */
    static boolean alreadyOn(int flags, int flag) {
        return (flags & flag) != 0;
    }

    /** A mark's notice (Today.markNotice), plus when marking it watched also took it out of Continue Watching. */
    static String markNotice(int flag, int before, int after, boolean leftContinue) {
        return Today.markNotice(flag, before, after) + (leftContinue ? "  ·  removed from Continue Watching" : "");
    }

    // ---- where things were left ------------------------------------------------------------------------

    /** One thing that was played: enough to show it in Continue watching and to start it again. */
    static final class Seen {
        String key = "", name = "", sub = "", icon = "", itemKey = "";
        long pos, dur, at;

        boolean finished() {
            return dur > 0 && pos > dur * 0.93;
        }
    }

    private static List<Seen> read(Context c) {
        List<Seen> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(Profiles.prefs(c).getString("iptv_seen", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Seen s = new Seen();
                s.key = o.optString("k");
                s.name = o.optString("n");
                s.sub = o.optString("s");
                s.icon = o.optString("i");
                s.itemKey = o.optString("t");
                s.pos = o.optLong("p");
                s.dur = o.optLong("d");
                s.at = o.optLong("a");
                out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Records where something was left. The newest is first; the list keeps the last 300. */
    /** Takes one title out of the watch history (and so out of Continue Watching). The rest is kept as it was. */
    static void forget(Context c, String key) {
        List<Seen> all = read(c);
        boolean had = false;
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).key.equals(key)) {
            all.remove(i);
            had = true;
        }
        if (had) write(c, all);
    }

    /** Takes a whole title (a film, or every episode of a series) out of Continue Watching; true if it was there. */
    static boolean forgetTitle(Context c, String itemKey) {
        List<Seen> all = read(c);
        boolean had = false;
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).itemKey.equals(itemKey) && all.get(i).dur > 0) {
            all.remove(i);
            had = true;
        }
        if (had) write(c, all);
        return had;
    }

    private static void write(Context c, List<Seen> all) {
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < Math.min(300, all.size()); i++) {
                Seen x = all.get(i);
                arr.put(new JSONObject().put("k", x.key).put("n", x.name).put("s", x.sub).put("i", x.icon).put("t", x.itemKey)
                        .put("p", x.pos).put("d", x.dur).put("a", x.at));
            }
            Profiles.prefs(c).edit().putString("iptv_seen", arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void mark(Context c, String key, String itemKey, String name, String sub, String icon, long pos, long dur) {
        List<Seen> all = read(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).key.equals(key)) all.remove(i);
        Seen s = new Seen();
        s.key = key;
        s.itemKey = itemKey;
        s.name = name;
        s.sub = sub;
        s.icon = icon;
        s.pos = pos;
        s.dur = dur;
        s.at = System.currentTimeMillis();
        all.add(0, s);
        write(c, all);
    }

    /**
     * An episode marked watched by hand: kept with what was watched, but behind the series' latest real viewing, so
     * "what comes next" and Continue watching still follow where the viewer really is (E2 marked while half-way
     * through E5 made Play offer E3 and took the series off Continue watching).
     */
    static void markByHand(Context c, String key, String itemKey, String name, String sub, String icon, long pos, long dur) {
        List<Seen> all = read(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).key.equals(key)) all.remove(i);
        Seen s = new Seen();
        s.key = key;
        s.itemKey = itemKey;
        s.name = name;
        s.sub = sub;
        s.icon = icon;
        s.pos = pos;
        s.dur = dur;
        int at = 0;
        long when = System.currentTimeMillis();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).itemKey.equals(itemKey)) {         // just behind the newest of the same series
                at = i + 1;
                when = all.get(i).at - 1;
                break;
            }
        }
        s.at = when;
        all.add(at, s);
        write(c, all);
    }

    static Seen seen(Context c, String key) {
        for (Seen s : read(c)) if (s.key.equals(key)) return s;
        return null;
    }

    /** The channels watched most recently, newest first: their own ids. */
    static List<String> recentChannels(Context c, int most) {
        List<String> out = new ArrayList<>();
        for (Seen s : read(c)) {
            if (s.dur > 0 || !s.key.startsWith("0:") || out.contains(s.key.substring(2))) continue;
            out.add(s.key.substring(2));
            if (out.size() >= most) break;
        }
        return out;
    }

    /** Everything that was played, by its key: for a screen that asks about many things at once. */
    static Map<String, Seen> seenAll(Context c) {
        Map<String, Seen> out = new java.util.HashMap<>();
        for (Seen s : read(c)) if (!out.containsKey(s.key)) out.put(s.key, s);
        return out;
    }

    /** Films and episodes begun but not finished, newest first; one entry per film or series. */
    /** The place recorded for an episode not yet started that comes next in a series: "Up next". */
    static final long UP_NEXT = -1;

    /** How long the player keeps the TV awake after the picture stops moving: loading and buffering, not a pause. */
    static final long AWAKE_GRACE_MS = 30_000;

    /** True while the player should keep the screen on: playing, or stopped for less than AWAKE_GRACE_MS. */
    static boolean keepAwake(boolean playing, long stillForMs) {
        return keepAwake(playing, false, stillForMs);
    }

    /**
     * How long a stream meant to play may sit still and keep the TV awake: freeze detection (up to 25 s) and two
     * reconnects take about a minute and a half; past this it has given up and shows "OK: try again".
     */
    static final long STALL_AWAKE_MS = 180_000;

    /**
     * As above, and `meant` (asked to play: buffering, ready or reopening) keeps it awake through a stalled live
     * stream's freeze detection and reconnects, which outlast the 30 s grace. Paused, ended or failed, it is not meant.
     */
    static boolean keepAwake(boolean playing, boolean meant, long stillForMs) {
        return playing || stillForMs < AWAKE_GRACE_MS || meant && stillForMs < STALL_AWAKE_MS;
    }

    /** The most the player holds ahead of the picture: fits the stick's 192 MB heap beside IPTV's pictures. */
    static final int BUFFER_BYTES = 40 << 20;

    /** The player saves where a title is every this many half-second ticks: 30 seconds (and always on leaving). */
    static final int REMEMBER_TICKS = 60;

    /**
     * Whether scrub previews may be read for a picture this size: Android 7 hands back every frame at full size,
     * and a frame above 1080p (16-33 MB) could run the player out of memory. Unknown sizes (0) are allowed.
     */
    static boolean previewFits(int width, int height) {
        return (long) width * height <= 1920L * 1088;
    }

    /** A list's row `by` places from `at` (one up or down), staying on the first or last row at either end. */
    static int stepRow(int at, int by, int count) {
        if (count <= 0) return -1;
        return Math.max(0, Math.min(count - 1, at + by));
    }

    /** The next episode may be (re)marked "Up next": nothing is known of it yet, or it is "Up next" already. */
    static boolean upNextDue(Seen next) {
        return next == null || next.pos == UP_NEXT;
    }

    static List<Seen> unfinished(Context c, int most) {
        List<Seen> out = new ArrayList<>();
        List<String> had = new ArrayList<>();
        for (Seen s : read(c)) {
            if (s.dur <= 0 || had.contains(s.itemKey)) continue;      // live channels have no length
            had.add(s.itemKey);
            if ((s.pos == UP_NEXT || !s.finished() && s.pos > 30_000) && out.size() < most) out.add(s);
        }
        return out;
    }

    /** The channel watched before the current one, for the "last channel" button; null if none. */
    // ---- what the player remembers and says (no Android: tested on the computer) ---------------------------

    /**
     * Up to two letters standing in for a channel that has no logo: "IN: REPUBLIC BHARAT" gives "RB",
     * "UHD | SPORT TV 1 [PT]" gives "ST". The provider's country and quality prefix (before ':' or '|') is dropped.
     */
    static String monogram(String name) {
        if (name == null) return "";
        String s = name.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        int cut = Math.max(s.lastIndexOf(':'), s.lastIndexOf('|'));
        if (cut >= 0 && cut < s.length() - 1 && s.substring(cut + 1).trim().length() > 0) s = s.substring(cut + 1);
        List<String> words = new ArrayList<>();
        for (String w : s.trim().split("[^\\p{L}\\p{N}]+"))
            if (!w.isEmpty() && !(w.matches("(?i)HD|FHD|UHD|SD|4K|8K|HEVC") && !words.isEmpty())) words.add(w);
        // A country code in front ("CA CNBC", "UK Sky News") is the provider's grouping, not the channel's name.
        if (words.size() > 1 && words.get(0).matches("[A-Z]{2}") && !words.get(0).equals("TV")) words.remove(0);
        if (words.isEmpty()) return "";
        String one = words.get(0);
        // A short single name is shown whole (CNBC, ESPN, MUTV): two letters of it would be a different name.
        if (words.size() == 1 && one.length() <= 4) return one.toUpperCase(java.util.Locale.ROOT);
        if (words.size() == 1) return one.substring(0, Math.min(2, one.length())).toUpperCase(java.util.Locale.ROOT);
        return (one.substring(0, 1) + words.get(1).substring(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Which of a stream's tracks matches a remembered choice: the one in the remembered language (the same
     * place first, if it still holds that language), or, for tracks that name no language, the same place.
     * -1 when nothing matches, and the stream's own default stays.
     */
    static int pickTrack(String[] langs, String lang, int place) {
        if (lang == null || lang.isEmpty()) return place >= 0 && place < langs.length && langs[place].isEmpty() ? place : -1;
        if (place >= 0 && place < langs.length && lang.equals(langs[place])) return place;
        for (int i = 0; i < langs.length; i++) if (lang.equals(langs[i])) return i;
        return -1;
    }

    /**
     * Plain words for a stream that will not play. `code` is the player's error number (2xxx fetching, 3xxx
     * and 4xxx the stream's own format), `http` the provider's answer when there was one (else 0).
     */
    static String failWords(int code, int http, boolean live) {
        String thing = live ? "channel" : "title", end = "   OK: try again   \u00B7   Back: leave";
        if (http == 401 || http == 403 || http == 456 || http == 458 || http == 509)
            return "The provider refused this " + thing + ". The account may be playing on another screen." + end;
        if (http == 404 || http == 410 || code == 2005) return "The provider no longer has this " + thing + "." + end;
        if (http >= 500) return "The provider's server is having trouble." + end;
        if (code == 2001 || code == 2002) return "No connection to the provider. Check the internet." + end;
        if (code >= 3000 && code < 5000)
            return "This TV can't play this copy." + (live ? "" : " Other copies are under Version on its page.") + end;
        return "This " + thing + " is not playing right now." + end;
    }

    /**
     * Copies that read the same (same language and quality) are offered once: the places to keep, in order.
     * The first of each is kept (the list arrives best first), except that the copy now open is kept in place of
     * its twin, so the menu always shows the one being looked at.
     */
    static List<Integer> once(List<String> labels, int current) {
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            int twin = -1;
            for (int k = 0; k < keep.size(); k++) if (labels.get(keep.get(k)).equals(labels.get(i))) twin = k;
            if (twin < 0) keep.add(i);
            else if (i == current) keep.set(twin, i);
        }
        return keep;
    }

    /**
     * An episode's own name without what providers pile onto it: the series' name, languages in brackets, and
     * "S01E02" or "S01 E02". "Episode 2" when nothing is left.
     */
    static String episodeName(String raw, String series, int num) {
        String t = raw == null ? "" : raw;
        t = t.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ");
        t = t.replaceAll("(?i)\\bS\\d{1,2}\\s*[-.]?\\s*E\\d{1,3}\\b", " ");
        if (series != null && !series.isEmpty() && t.trim().toLowerCase(java.util.Locale.US).startsWith(series.toLowerCase(java.util.Locale.US)))
            t = t.trim().substring(series.length());
        t = t.replaceAll("\\s+", " ").replaceAll("^[\\s\\-:|.\u00B7]+|[\\s\\-:|.\u00B7]+$", "");
        return t.isEmpty() ? "Episode " + num : t;
    }

    /**
     * Where the row `row` is in a list of row ids: `hint` (the place it was drawn at) when that still holds it,
     * else wherever it is now; -1 if the list no longer has it.
     */
    static int placeOf(long[] ids, long row, int hint) {
        if (hint >= 0 && hint < ids.length && ids[hint] == row) return hint;
        for (int i = 0; i < ids.length; i++) if (ids[i] == row) return i;
        return -1;
    }

    // ---- More Like This: the account's own titles most like the one open -------------------------------

    /** A title as More Like This compares it: its name, the name its series of films shares, year, genres. */
    static final class Like {
        final Xtream.Item item;
        final String plain, base;
        final int year;
        final float rating;
        final java.util.Set<String> genres;

        /** `genres` as any source writes them ("Action & Adventure, Drama"); `rating` out of ten, 0 when unknown. */
        Like(Xtream.Item x, String genres, float rating) {
            item = x;
            plain = Xtream.identity(x.clean);
            base = Xtream.plain(Franchise.baseTitle(x.clean));
            int y = 0;
            try {
                y = x.year.isEmpty() ? 0 : Integer.parseInt(x.year);
            } catch (NumberFormatException ignored) {
            }
            year = y;
            this.rating = rating;
            this.genres = genreWords(genres);
        }
    }

    /**
     * A title's genres as plain words, however its source wrote them: "Action & Adventure, Sci-Fi" and the
     * catalogue's "Action, Science-Fiction" both give action, adventure, sci-fi. Words such as "Movies" go.
     */
    static java.util.Set<String> genreWords(String genres) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (genres == null) return out;
        for (String g : genres.toLowerCase(java.util.Locale.US).split("[,/&|;]|\\band\\b")) {
            String w = g.replaceAll("\\b(movies?|films?|series|shows?|tv)\\b", "").replaceAll("[^a-z -]", "").trim();
            if (w.startsWith("sci")) w = "sci-fi";
            if (w.length() >= 3 && w.length() <= 22) out.add(w);
        }
        return out;
    }

    /**
     * How much `c` is like `t`, 0 when not at all: another of the same series of films counts most, then the
     * share of genres they have in common, then the same category, the same language, a near year and a good
     * score. Without a genre in common only the same series counts, or the same category when either's genres
     * are unknown. The title itself (any version of it) is 0.
     */
    static double likeness(Like t, Like c) {
        if (c.plain.equals(t.plain) && c.year == t.year) return 0;
        int shared = 0;
        for (String g : c.genres) if (t.genres.contains(g)) shared++;
        boolean family = t.base.length() >= 2 && t.base.equals(c.base);
        boolean sameCat = t.item.cat != null && !t.item.cat.isEmpty() && t.item.cat.equals(c.item.cat);
        if (!family && shared == 0 && !(sameCat && (t.genres.isEmpty() || c.genres.isEmpty()))) return 0;
        double s = family ? 6 : 0;
        if (shared > 0) s += 5.0 * shared / (t.genres.size() + c.genres.size() - shared) + 0.5 * shared;
        if (sameCat) s += 1.5;
        if (!t.item.lang.isEmpty() && t.item.lang.equals(c.item.lang)) s += 0.5;
        if (t.year > 0 && c.year > 0) s += 1.5 * Math.max(0, 1 - Math.abs(t.year - c.year) / 20.0);
        if (c.rating > 0) s += Math.max(-0.5, Math.min(1, (c.rating - 6) / 3));
        return s;
    }

    /** The candidates most like `t`, best first, each title once (its versions are one), at most `most`. */
    static List<Like> mostLike(Like t, List<Like> candidates, int most) {
        final double[] score = new double[candidates.size()];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < score.length; i++) {
            score[i] = likeness(t, candidates.get(i));
            if (score[i] > 0) order.add(i);
        }
        // Equal scores keep the candidates' own order (the sort is stable).
        java.util.Collections.sort(order, (a, b) -> Double.compare(score[b], score[a]));
        List<Like> out = new ArrayList<>();
        java.util.Set<String> had = new java.util.HashSet<>();
        for (int i : order) {
            if (out.size() >= most) break;
            Like c = candidates.get(i);
            if (had.add(c.plain + "|" + c.year)) out.add(c);
        }
        return out;
    }

    /** The place in a list of channel numbers of the one that was typed, or -1. */
    static int channelAt(int[] nums, int typed) {
        if (typed <= 0) return -1;
        for (int i = 0; i < nums.length; i++) if (nums[i] == typed) return i;
        return -1;
    }

    static String lastChannel(Context c, String notThis) {
        for (Seen s : read(c)) if (s.dur <= 0 && !s.key.equals(notThis)) return s.key;
        return null;
    }

    // ---- pictures --------------------------------------------------------------------------------------

    /** Pictures in memory, newest used last; trimmed by how many bytes they hold. */
    private static final Map<String, Bitmap> pictures = new LinkedHashMap<String, Bitmap>(64, 0.75f, true);
    private static int held;
    /**
     * Since Android 8 a picture's pixels live outside the app's own memory allowance (the 192 MB heap), so the
     * 4K Max (Fire OS 8) keeps them in full colour and holds more of them; the older stick (Fire OS 6), where they
     * count against the heap, keeps the lighter 16-bit pictures and the smaller allowance.
     */
    static final boolean BIG_HEAP = Runtime.getRuntime().maxMemory() >= 180L * 1024 * 1024;
    static final boolean RICH = android.os.Build.VERSION.SDK_INT >= 26 && BIG_HEAP;
    private static int HOLD = (RICH ? 40 : 20) * 1024 * 1024;
    private static boolean sized;

    /** Sizes the picture memory by the device's own memory class, once: min(class/12, 16 MB); 20 MB only on a class of 256 or more. */
    private static void configure(Context c) {
        synchronized (pictures) {
            if (sized) return;
            sized = true;
            try {
                int mem = ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryClass();
                long hold = Math.min(mem * 1024L * 1024L / 12, 16L * 1024 * 1024);
                if (mem >= 256) hold = (RICH ? 40L : 20L) * 1024 * 1024;     // the roomy allowance only where the device says it has room
                HOLD = (int) Math.max(hold, 4L * 1024 * 1024);
            } catch (Throwable ignored) {
            }
        }
    }

    /** The screen went behind the player: keep about a quarter of the pictures in memory. */
    static void trimForPlayer() {
        trimPictures(0.25f);
    }

    /** Memory is short: let pictures go by how short (a ComponentCallbacks2 trim level). */
    static void onTrim(int level) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) trimPictures(0f);
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trimPictures(0.25f);
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) trimPictures(0.5f);
    }
    /**
     * How many picture jobs may wait: a page drawn again and again (or a long search) queued hundreds. More than a
     * page of pictures, so on a cold start the first ones asked for (the top of the page, on screen) are not let go;
     * a waiting job holds only its ImageView.
     */
    static final int MOST_WAITING = 250;

    /** The newest request is served first: what is on screen now matters more than what scrolled past. */
    private static final java.util.concurrent.LinkedBlockingDeque<Runnable> waiting = newestFirst(MOST_WAITING);
    private static final ExecutorService fetch = new java.util.concurrent.ThreadPoolExecutor(5, 5, 30, java.util.concurrent.TimeUnit.SECONDS, waiting);

    /** Says whether a waiting job is no longer wanted (its picture scrolled away, its page drawn again or closed). */
    interface Stale {
        boolean stale();
    }

    /** A job that knows when it is no longer wanted: the queue lets those go first when it is full. */
    static final class Job implements Runnable {
        final Runnable run;
        final Stale stale;

        Job(Stale stale, Runnable run) {
            this.stale = stale;
            this.run = run;
        }

        @Override
        public void run() {
            run.run();
        }
    }

    /**
     * A queue for a pool of workers that serves the newest job first. Past `most` waiting, the jobs no longer wanted
     * go first; only when it is still too long does the oldest go. (Letting the oldest go at once dropped the top of
     * a page drawn on a cold start: asked for first, served last, and never loaded.)
     */
    static java.util.concurrent.LinkedBlockingDeque<Runnable> newestFirst(final int most) {
        return new java.util.concurrent.LinkedBlockingDeque<Runnable>() {
            @Override
            public boolean offer(Runnable r) {
                boolean in = offerFirst(r);
                if (size() > most) {
                    for (java.util.Iterator<Runnable> it = iterator(); it.hasNext(); ) {
                        Runnable w = it.next();
                        if (w instanceof Job && ((Job) w).stale.stale()) it.remove();
                    }
                }
                while (size() > most) pollLast();
                return in;
            }
        };
    }

    /**
     * Film databases serve posters in several sizes; the provider's lists name the largest. A grid needs a
     * small one: a fifth of the bytes, so it arrives several times sooner. A picture that fills the screen gets
     * w780 (a size both posters and backdrops have): w500 was soft on a 1920 px screen.
     */
    static String sized(String address, int widthPx) {
        if (address == null || !address.contains("image.tmdb.org/t/p/")) return address;
        return address.replaceFirst("/t/p/[^/]+/", "/t/p/" + tmdbSize(widthPx) + "/");
    }

    /**
     * The smallest of TMDB's sizes at least `widthPx` wide, so a picture is only ever scaled down: a 236 px poster
     * was given w185 and stretched, and a 1920 px backdrop w780, stretched two and a half times. Past 780 it is
     * w1280 (the largest short of the original, which can be a 4K file of several MB).
     */
    static String tmdbSize(int widthPx) {
        return widthPx <= 185 ? "w185" : widthPx <= 342 ? "w342" : widthPx <= 500 ? "w500" : widthPx <= 780 ? "w780" : "w1280";
    }

    /**
     * The width a picture is decoded at for `into`: what the caller asked for, but never less than the view itself
     * is (or is set to be) in pixels, with a little over for a selected poster growing; a full-screen picture is
     * held to 1280 px where memory is short. Rounded up to a step of 32 px, so pictures asked for at nearly the
     * same width share one copy in memory.
     */
    static int decodeWidth(int asked, int viewPx, int setPx, boolean bigHeap) {
        int w = Math.max(asked, Math.max(Math.round(viewPx * 1.1f), Math.round(setPx * 1.1f)));
        if (!bigHeap) w = Math.min(w, 1280);
        if (w <= 0) return asked;
        return (w + 31) / 32 * 32;
    }

    /** The hex SHA-1 of `s` (a picture's file name in the store). */
    static String sha1(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder b = new StringBuilder(40);
            for (byte x : d) b.append(hex[x >> 4 & 0xf]).append(hex[x & 0xf]);
            return b.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode()) + "_" + s.length();
        }
    }

    private static File dir(Context c, String name) {
        File dir = new File(c.getCacheDir(), name);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** The original as fetched, by the SHA-1 of its address. */
    private static File original(Context c, String sha) {
        return new File(dir(c, "iptv_img"), sha);
    }

    // ---- the pre-scaled copies ("thumbs"): each picture kept on the stick at the width it is drawn at ---------

    /** At or past this decode width a picture fills the screen: its original is kept beside its thumb. */
    static final int BACKDROP_PX = 1200;

    /** A width rounded up to the 32 px step decodeWidth uses. */
    static int step(int w) {
        return w <= 0 ? w : (w + 31) / 32 * 32;
    }

    /**
     * A thumb's file name: the original's SHA-1, its width, how it is read back ('r' 16-bit, 'a' full colour) and
     * its format. On Android 11+ (sdk 30) WebP (lossy, or lossless when it has see-through parts); before, JPEG,
     * or PNG when it has see-through parts.
     */
    static String thumbName(String sha, int w, boolean rgb565, boolean alpha, int sdk) {
        String ext = sdk >= 30 ? "webp" : alpha ? "png" : "jpg";
        return sha + "_" + w + (rgb565 && !alpha ? "r." : "a.") + ext;
    }

    /** Every name a thumb of this picture at this width can have on this Android, the likeliest first. */
    static String[] thumbNames(String sha, int w, int sdk) {
        return sdk >= 30 ? new String[]{thumbName(sha, w, false, false, sdk), thumbName(sha, w, true, false, sdk)}
                : new String[]{thumbName(sha, w, true, false, sdk), thumbName(sha, w, false, false, sdk), thumbName(sha, w, false, true, sdk)};
    }

    /** Whether a picture decoded at `widthPx` keeps its original once its thumb is written: only a full-screen one. */
    static boolean keepOriginal(int widthPx) {
        return widthPx >= BACKDROP_PX;
    }

    /** The thumb of `sha` at `w`, read straight from its file (no scaling); null when there is none. */
    private static Bitmap readThumb(Context c, String sha, int w) {
        File d = dir(c, "iptv_thumb");
        for (String name : thumbNames(sha, w, android.os.Build.VERSION.SDK_INT)) {
            File t = new File(d, name);
            if (!t.isFile()) continue;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = name.contains("r.") ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
            Bitmap b = BitmapFactory.decodeFile(t.getPath(), o);
            if (b == null) {
                t.delete();                                           // half written or spoiled: made again
                continue;
            }
            long now = System.currentTimeMillis();
            if (now - t.lastModified() > 6 * 3600_000L) t.setLastModified(now);   // used lately: among the last tidied
            return b;
        }
        return null;
    }

    /**
     * With no original to decode and no network: the thumb nearest `w` at another width (larger first, up to three
     * times; then down to half), read as it is. A logo drawn small elsewhere is better than none.
     */
    private static Bitmap nearThumb(Context c, String sha, int w) {
        for (int x = w + 32; x <= Math.min(w * 3, 2560); x += 32) {
            Bitmap b = readThumb(c, sha, x);
            if (b != null) return b;
        }
        for (int x = w - 32; x >= Math.max(32, w / 2); x -= 32) {
            Bitmap b = readThumb(c, sha, x);
            if (b != null) return b;
        }
        return null;
    }

    private static boolean hasThumb(Context c, String sha, int w) {
        File d = dir(c, "iptv_thumb");
        for (String name : thumbNames(sha, w, android.os.Build.VERSION.SDK_INT)) if (new File(d, name).isFile()) return true;
        return false;
    }

    /**
     * Writes `b` as the thumb of `sha` at `w` (whole or not at all), notes its colour for `address`, and lets the
     * original go when it is not a full-screen picture. Off the main thread.
     */
    @SuppressWarnings("deprecation")
    private static void keepThumb(Context c, String sha, int w, Bitmap b, String address) {
        try {
            if (b == null || b.isRecycled()) return;
            int sdk = android.os.Build.VERSION.SDK_INT;
            boolean alpha = b.hasAlpha();
            File t = new File(dir(c, "iptv_thumb"), thumbName(sha, w, b.getConfig() == Bitmap.Config.RGB_565, alpha, sdk));
            if (!t.isFile()) {
                Bitmap.CompressFormat fmt;
                int q;
                if (sdk >= 30) {
                    fmt = alpha ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.WEBP_LOSSY;
                    q = alpha ? 100 : 85;
                } else {
                    fmt = alpha ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG;
                    q = alpha ? 100 : 88;
                }
                File part = new File(t.getPath() + ".tmp" + Thread.currentThread().getId());
                boolean ok;
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
                    java.io.BufferedOutputStream buf = new java.io.BufferedOutputStream(out, 16384);
                    ok = b.compress(fmt, q, buf);
                    buf.flush();
                }
                if (!ok || part.length() == 0 || !part.renameTo(t)) {
                    part.delete();
                    return;
                }
            }
            if (address != null) rememberColour(c, address, dominant(b));
            if (!keepOriginal(w)) original(c, sha).delete();
        } catch (Throwable ignored) {
        }
    }

    /** Writes thumbs one at a time at low priority; a long queue lets the newest go (they are made again next time). */
    private static final java.util.concurrent.ThreadPoolExecutor writer = new java.util.concurrent.ThreadPoolExecutor(1, 1,
            20, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(24), r -> {
        Thread th = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST);
            r.run();
        }, "iptv-thumbs");
        th.setDaemon(true);
        return th;
    }, new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());

    static {
        writer.allowCoreThreadTimeOut(true);
    }

    // ---- each picture's colour, kept so callers need not read its pixels ----------------------------------

    /** Picture colours by colourKey, newest used last; kept in one small file beside the thumbs. */
    private static final LinkedHashMap<String, Integer> colours = new LinkedHashMap<String, Integer>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> e) {
            return size() > COLOURS_KEPT;
        }
    };
    static final int COLOURS_KEPT = 6000;
    private static boolean coloursRead;
    private static volatile File cacheRoot;

    /** The same picture in any of TMDB's sizes shares one colour: the key leaves the size out. */
    static String colourKey(String address) {
        if (address == null) return "";
        return sha1(address.replaceFirst("/t/p/[^/]+/", "/t/p/_/")).substring(0, 16);
    }

    private static void root(Context c) {
        if (cacheRoot == null && c != null) cacheRoot = c.getApplicationContext() != null ? c.getApplicationContext().getCacheDir() : c.getCacheDir();
    }

    private static File colourFile() {
        File r = cacheRoot;
        return r == null ? null : new File(new File(r, "iptv_thumb"), "colours.txt");
    }

    /** Reads the colours file once (a few hundred KB at most). Under the colours lock. */
    private static void readColours() {
        if (coloursRead) return;
        File f = colourFile();
        if (f == null) return;
        coloursRead = true;
        if (!f.isFile()) return;
        try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(f))) {
            for (String l; (l = in.readLine()) != null; ) {
                int sp = l.indexOf(' ');
                if (sp != 16 || l.length() != 23) continue;
                try {
                    colours.put(l.substring(0, 16), 0xFF000000 | Integer.parseInt(l.substring(17), 16));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void rememberColour(Context c, String address, int colour) {
        root(c);
        String key = colourKey(address);
        synchronized (colours) {
            readColours();
            Integer was = colours.put(key, colour);
            if (was != null && was == colour) return;
            File f = colourFile();
            if (f == null) return;
            try (java.io.FileWriter out = new java.io.FileWriter(f, true)) {
                out.write(colourLine(key, colour));
            } catch (Throwable ignored) {
            }
        }
    }

    /** One line of the colours file: the key, a space, the colour as six hex digits. */
    static String colourLine(String key, int colour) {
        return key + " " + String.format(java.util.Locale.ROOT, "%06x", colour & 0xFFFFFF) + "\n";
    }

    /**
     * The dominant colour of the picture at `address` (opaque ARGB), noted when its thumb was written; 0 when it is
     * not known yet. Reads no pixels; the first call reads the small colours file.
     */
    static int colourOf(String address) {
        if (address == null || cacheRoot == null) return 0;
        String key = colourKey(address);
        synchronized (colours) {
            readColours();
            Integer c = colours.get(key);
            return c == null ? 0 : c;
        }
    }

    /** The same, knowing where the store is even before any picture was loaded in this run. */
    static int colourOf(Context c, String address) {
        root(c);
        return colourOf(address);
    }

    /**
     * The colour most of a picture is, from its pixels (ARGB): pixels are grouped by colour (3 bits a channel),
     * see-through ones skipped, a colourful group counting up to three times a grey one; the average of the
     * heaviest group, opaque. Dark grey when every pixel is see-through.
     */
    static int dominant(int[] px) {
        double[] weight = new double[512];
        long[] r = new long[512], g = new long[512], b = new long[512];
        int[] n = new int[512];
        for (int p : px) {
            if ((p >>> 24) < 128) continue;
            int pr = p >> 16 & 0xff, pg = p >> 8 & 0xff, pb = p & 0xff;
            int i = (pr >> 5) << 6 | (pg >> 5) << 3 | pb >> 5;
            int max = Math.max(pr, Math.max(pg, pb)), min = Math.min(pr, Math.min(pg, pb));
            weight[i] += 1 + 2.0 * (max - min) / 255.0;
            r[i] += pr;
            g[i] += pg;
            b[i] += pb;
            n[i]++;
        }
        int best = -1;
        for (int i = 0; i < 512; i++) if (n[i] > 0 && (best < 0 || weight[i] > weight[best])) best = i;
        if (best < 0) return 0xFF202020;
        return 0xFF000000 | (int) (r[best] / n[best]) << 16 | (int) (g[best] / n[best]) << 8 | (int) (b[best] / n[best]);
    }

    private static int dominant(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 24, Math.max(1, Math.round(24f * b.getHeight() / Math.max(1, b.getWidth()))), true);
        int[] px = new int[s.getWidth() * s.getHeight()];
        s.getPixels(px, 0, s.getWidth(), 0, 0, s.getWidth(), s.getHeight());
        if (s != b) s.recycle();
        return dominant(px);
    }

    /** Keeps the colours file from growing: rewritten from what is in memory once it is long. Off the main thread. */
    private static void compactColours(Context c) {
        root(c);
        synchronized (colours) {
            readColours();
            File f = colourFile();
            if (f == null || f.length() < COLOURS_KEPT * 2L * 24) return;
            File part = new File(f.getPath() + ".tmp");
            try (java.io.FileWriter out = new java.io.FileWriter(part)) {
                for (Map.Entry<String, Integer> e : colours.entrySet()) out.write(colourLine(e.getKey(), e.getValue()));
            } catch (Throwable t) {
                part.delete();
                return;
            }
            if (!part.renameTo(f)) part.delete();
        }
    }

    // ---- idle prefetch: pictures fetched to the stick ahead of being shown -----------------------------------

    /**
     * Whether `address` may be fetched ahead of time: only public picture hosts (TMDB, ESPN, iptv-org, tv-logos),
     * never the IPTV provider's own host (`provider`), whatever its name.
     */
    static boolean prefetchable(String address, String provider) {
        if (address == null || !(address.startsWith("https://") || address.startsWith("http://"))) return false;
        String host, path;
        try {
            java.net.URI u = new java.net.URI(address);
            host = u.getHost();
            path = u.getRawPath() == null ? "" : u.getRawPath();
        } catch (Exception e) {
            return false;
        }
        if (host == null) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        if (provider != null && !provider.isEmpty() && host.equals(provider.toLowerCase(java.util.Locale.ROOT))) return false;
        if (host.equals("raw.githubusercontent.com")) return path.startsWith("/tv-logo/") || path.startsWith("/iptv-org/");
        for (String ok : new String[]{"image.tmdb.org", "tmdb.org", "themoviedb.org", "espncdn.com", "espn.com", "iptv-org.github.io"})
            if (host.equals(ok) || host.endsWith("." + ok)) return true;
        return false;
    }

    /** How long after the last key press the prefetch waits before fetching. */
    static final long IDLE_MS = 4000;
    static final int PREFETCH_MOST = 300;
    private static volatile long lastActive;
    private static volatile int prefetchGen;
    private static final java.util.concurrent.LinkedBlockingDeque<Object[]> ahead = new java.util.concurrent.LinkedBlockingDeque<>();
    private static Thread prefetcher;

    /** The viewer pressed a key: what was waiting to be fetched ahead is let go, and nothing is fetched for a while. */
    static void userActive() {
        lastActive = System.currentTimeMillis();
        prefetchGen++;
        ahead.clear();
    }

    /**
     * Fetches `urls` to the stick ahead of being shown, as thumbs at `widthPx` (the width picture() decodes them
     * at), one at a time on a low-priority thread, only on an unmetered network and only once the viewer has been
     * idle a few seconds; a key press (userActive) lets the rest go. Only public picture hosts (prefetchable).
     */
    static void prefetch(Context c, List<String> urls, int widthPx) {
        if (c == null || urls == null || urls.isEmpty() || widthPx <= 0) return;
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        root(app);
        final int w = step(widthPx), gen = prefetchGen;
        for (String u : urls) {
            if (ahead.size() >= PREFETCH_MOST) break;
            if (u != null && u.startsWith("http")) ahead.offer(new Object[]{u, w, gen});
        }
        synchronized (ahead) {
            if (prefetcher != null && prefetcher.isAlive()) return;
            prefetcher = new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_LOWEST);
                String provider = Xtream.providerHost(app);
                while (true) {
                    try {
                        prefetchSome(app, provider);
                    } catch (Throwable ignored) {
                    }
                    synchronized (ahead) {
                        if (ahead.isEmpty()) {
                            prefetcher = null;
                            return;
                        }
                    }
                }
            }, "iptv-prefetch");
            prefetcher.setDaemon(true);
            prefetcher.start();
        }
    }

    /** Works through what waits to be fetched ahead, until it has waited half a minute with nothing to do. */
    private static void prefetchSome(Context app, String provider) throws InterruptedException {
                    for (Object[] job; (job = ahead.poll(30, java.util.concurrent.TimeUnit.SECONDS)) != null; ) {
                        while ((int) job[2] == prefetchGen && System.currentTimeMillis() - lastActive < IDLE_MS) Thread.sleep(500);
                        if ((int) job[2] != prefetchGen) continue;            // a key was pressed since it was asked for
                        if (!unmetered(app)) {
                            ahead.clear();
                            break;
                        }
                        String url = (String) job[0];
                        int jw = (int) job[1];
                        if (!prefetchable(url, provider)) continue;
                        String sized = sized(url, jw);
                        if (!prefetchable(sized, provider) || badNow(sized)) continue;
                        String sha = sha1(sized);
                        if (hasThumb(app, sha, jw)) continue;
                        if (load(app, sized, jw, true, WRITE_NOW) == null) bad.put(sized, System.currentTimeMillis() + BAD_FOR);
                    }
    }

    @SuppressWarnings("deprecation")
    private static boolean unmetered(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo n = cm.getActiveNetworkInfo();
            return n != null && n.isConnected() && !cm.isActiveNetworkMetered();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Addresses that gave no picture lately, and until when they are not asked again (the second source is used at
     * once meanwhile). Only for a while: a slow moment of the network (scrolling fast asks for many at once) must not
     * leave a poster blank until the app starts again. Where the second source gave the picture, the first is left
     * alone longer: a dead address holds one of the few loaders for up to 16 seconds each time it is tried.
     */
    private static final Map<String, Long> bad = java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private static final long BAD_FOR = 2 * 60_000L, BAD_REPLACED_FOR = 30 * 60_000L;

    private static boolean badNow(String url) {
        Long until = bad.get(url);
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        bad.remove(url);
        return false;
    }

    static void picture(String address, ImageView into, int widthPx) {
        picture(address, into, widthPx, null, null);
    }

    /** The picture at `url` scaled down to about `widthPx`, from the stick's own store or fetched and kept; null if none. */
    /** A picture from the stick's own store only (no network), or null: for drawing at once on the main thread. */
    static Bitmap stored(Context c, String url, int widthPx) {
        if (url == null || !url.startsWith("http")) return null;
        return load(c, sized(url, widthPx), widthPx, false, WRITE_LATER);
    }

    /** The same, fetched and kept if it is not stored yet. Network: never on the main thread. */
    static Bitmap fetch(Context c, String url, int widthPx) {
        if (url == null || !url.startsWith("http")) return null;
        return load(c, sized(url, widthPx), widthPx, true, WRITE_NOW);
    }

    /**
     * How a freshly decoded picture's thumb is written: by the thumb writer with the very bitmap (it is only ever
     * kept in IptvStore's own memory, never recycled), at once on this thread (the caller may recycle what it is
     * handed), or by the thumb writer decoding the original again (the caller is the main thread).
     */
    private static final int WRITE_SHARED = 0, WRITE_NOW = 1, WRITE_LATER = 2;

    private static Bitmap load(final Context c, final String url, int asked, boolean network, int how) {
        try {
            root(c);
            final int widthPx = step(asked);
            final String sha = sha1(url);
            Bitmap thumb = readThumb(c, sha, widthPx);
            if (thumb != null) return thumb;
            final File f = original(c, sha);
            byte[] all;
            if (f.exists() && f.length() > 0) {
                f.setLastModified(System.currentTimeMillis());          // used just now: among the last to be tidied away
                all = new byte[(int) f.length()];
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int at = 0;
                    for (int n; at < all.length && (n = in.read(all, at, all.length - at)) > 0; ) at += n;
                }
            } else {
                if (!network) return nearThumb(c, sha, widthPx);
                // Never from an address at home (but the provider's own server, which may be one).
                HttpURLConnection h = Kit.openPicture(url, 6000, 10000, null, Xtream.providerHost(c));
                try (InputStream in = h.getInputStream()) {
                    all = Kit.readCapped(in, 3_000_000);     // over the cap: a failure, not half a picture
                } finally {
                    h.disconnect();
                }
                if (all.length > 0 && all.length < 1_500_000 && (how != WRITE_NOW || keepOriginal(widthPx))) {
                    File part = new File(f.getPath() + ".tmp" + Thread.currentThread().getId());
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
                        out.write(all);
                    }
                    if (!part.renameTo(f)) part.delete();               // whole or not there: a reader never sees half
                }
            }
            final Bitmap got = decode(all, widthPx);
            if (got == null) {
                f.delete();                                            // not a picture: do not keep it
                return null;
            }
            if (how == WRITE_NOW) keepThumb(c, sha, widthPx, got, url);
            else if (how == WRITE_SHARED) writer.execute(() -> keepThumb(c, sha, widthPx, got, url));
            else writer.execute(() -> {
                try {
                    if (hasThumb(c, sha, widthPx) || !f.isFile()) return;
                    byte[] again = new byte[(int) f.length()];
                    try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                        int at = 0;
                        for (int n; at < again.length && (n = in.read(again, at, again.length - at)) > 0; ) at += n;
                    }
                    Bitmap mine = decode(again, widthPx);
                    if (mine != null) keepThumb(c, sha, widthPx, mine, url);
                } catch (Throwable ignored) {
                }
            });
            return got;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Decodes a picture at about `widthPx` wide, in full colour where pictures cost no heap (RICH) or may be
     * see-through (PNG, WebP: logos), else RGB_565; null if it is not one. It is halved while it stays at
     * least that wide, then scaled the rest of the way: a 640 px still for a 330 px card used to be kept whole
     * (460 KB each, a page of them filled the memory).
     */
    static Bitmap decode(byte[] data, int widthPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int[] how = decodeSize(o.outWidth, widthPx);
        o.inJustDecodeBounds = false;
        o.inSampleSize = how[0];
        if (how[2] > 0) {
            o.inScaled = true;
            o.inDensity = how[1];
            o.inTargetDensity = how[2];
        }
        // A picture that can have see-through parts (logos) keeps its alpha even on the old stick; photos stay 16-bit.
        boolean jpeg = "image/jpeg".equals(o.outMimeType);
        o.inPreferredConfig = RICH || !jpeg ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    /**
     * How a picture `width` px wide is read for `want` px: {sample size, density, target density}. The sample size
     * halves it while it stays at least `want`; what is left is scaled by target/density when it is still more
     * than a tenth too wide (the third is 0 when no scaling is needed).
     */
    static int[] decodeSize(int width, int want) {
        int sample = 1;
        if (width <= 0 || want <= 0) return new int[]{1, 0, 0};
        while (width / (sample * 2) >= want) sample *= 2;
        int left = width / sample;
        return left * 10 > want * 11 ? new int[]{sample, left, want} : new int[]{sample, 0, 0};
    }

    /**
     * Shows the picture at `address` in `into`, scaled down to about `widthPx`: from memory at once, else from
     * the stick's own store, else fetched (and kept for next time). Where the address is missing or gives no
     * picture, `other` is asked for a second address (it may use the network; it is called off the main thread).
     */
    static void picture(String address, final ImageView into, final int asked, String id, final java.util.concurrent.Callable<String> other) {
        android.view.ViewGroup.LayoutParams lp = into.getLayoutParams();
        final int widthPx = decodeWidth(asked, into.getWidth(), lp != null && lp.width > 0 ? lp.width : 0, RICH);
        final String sized = sized(address, widthPx);
        final boolean real = sized != null && sized.startsWith("http");
        final String url = real ? sized : other != null && id != null ? "alt:" + id : null;
        into.setTag(R.id.icon, url);
        // In memory by address and width: a picture first decoded small (a thumbnail) was handed as it was to a
        // view many times bigger (a title's poster), and stretched there.
        final String memKey = url == null ? null : url + "#" + widthPx;
        if (url == null) {
            into.animate().cancel();
            into.setImageDrawable(null);
            into.setAlpha(1f);
            return;
        }
        Bitmap had;
        synchronized (pictures) {
            had = pictures.get(memKey);
        }
        if (had != null) {
            into.animate().cancel();
            into.setImageBitmap(had);
            into.setAlpha(1f);
            return;
        }
        into.setImageDrawable(null);
        final Context c = into.getContext().getApplicationContext();
        configure(c);
        fetch.execute(new Job(() -> !url.equals(into.getTag(R.id.icon)), () -> {
            // Scrolled away or redrawn meanwhile. Not "is it on screen": a card built before it is added, or a row the
            // list prepares ahead, is not attached yet and still wants its picture (post() waits for it to attach).
            if (!url.equals(into.getTag(R.id.icon))) return;
            Bitmap ready;
            synchronized (pictures) {
                ready = pictures.get(memKey);         // the same picture asked for twice: the first load serves both
            }
            if (ready != null) {
                final Bitmap r = ready;
                into.post(() -> {
                    if (!url.equals(into.getTag(R.id.icon))) return;
                    into.animate().cancel();
                    into.setImageBitmap(r);
                    into.setAlpha(1f);
                });
                return;
            }
            boolean wasBad = real && badNow(url);
            Bitmap got = real && !wasBad ? load(c, url, widthPx, true, WRITE_SHARED) : null;
            boolean failed = real && !wasBad && got == null;
            if (failed) bad.put(url, System.currentTimeMillis() + BAD_FOR);
            if (got == null && other != null) {
                try {
                    String second = other.call();
                    if (second != null && second.startsWith("http")) got = load(c, second, widthPx, true, WRITE_SHARED);
                } catch (Throwable ignored) {
                }
                if (failed && got != null) bad.put(url, System.currentTimeMillis() + BAD_REPLACED_FOR);
            }
            if (got == null) return;
            final Bitmap bmp = got;
            synchronized (pictures) {
                Bitmap old = pictures.put(memKey, bmp);
                if (old != null) held -= old.getByteCount();
                held += bmp.getByteCount();
                java.util.Iterator<Map.Entry<String, Bitmap>> it = pictures.entrySet().iterator();
                while (held > HOLD && it.hasNext()) {
                    held -= it.next().getValue().getByteCount();
                    it.remove();
                }
            }
            into.post(() -> {
                if (!url.equals(into.getTag(R.id.icon))) return;
                into.animate().cancel();
                into.setImageBitmap(bmp);
                into.setAlpha(0f);
                into.animate().alpha(1f).setDuration(160).start();
            });
        }));
    }

    /**
     * Lets the least recently used pictures in memory go until they hold at most `keep` of the allowance (0: all).
     * Unlike forgetPictures, the addresses that failed lately stay known.
     */
    static void trimPictures(float keep) {
        synchronized (pictures) {
            if (keep <= 0f) {
                pictures.clear();
                held = 0;
                return;
            }
            java.util.Iterator<Map.Entry<String, Bitmap>> it = pictures.entrySet().iterator();
            while (held > HOLD * keep && it.hasNext()) {
                held -= it.next().getValue().getByteCount();
                it.remove();
            }
        }
    }

    /** Forgets the pictures in memory and on the stick. */
    static void forgetPictures() {
        synchronized (pictures) {
            pictures.clear();
            held = 0;
        }
        bad.clear();
    }

    /** Free storage past which the stores may grow large (it is there to be used: storage, not memory). */
    static final long ROOMY_FREE = 2L * 1024 * 1024 * 1024;

    /** {cap, trim-to} in bytes for each picture store (originals, thumbs): 400/300 MB with room to spare, else 60/40. */
    static long[] storeLimits(long freeBytes) {
        return freeBytes > ROOMY_FREE ? new long[]{400L << 20, 300L << 20} : new long[]{60L << 20, 40L << 20};
    }

    /**
     * Keeps the pictures saved on the stick within an allowance (storeLimits, for the originals and the thumbs
     * each): past the cap the least recently used go, down to the trim. Run now and then, off the main thread.
     */
    static void tidy(Context c) {
        long free = 0;
        try {
            free = new android.os.StatFs(c.getCacheDir().getPath()).getAvailableBytes();
        } catch (Throwable ignored) {
        }
        long[] lim = storeLimits(free);
        tidyDir(new File(c.getCacheDir(), "iptv_img"), lim[0], lim[1]);
        tidyDir(new File(c.getCacheDir(), "iptv_thumb"), lim[0], lim[1]);
        compactColours(c);
    }

    private static void tidyDir(File dir, long cap, long target) {
        try {
            File[] all = dir.listFiles();
            if (all == null) return;
            long total = 0;
            final long[] when = new long[all.length];
            Integer[] order = new Integer[all.length];
            for (int i = 0; i < all.length; i++) {
                total += all[i].length();
                when[i] = all[i].lastModified();
                order[i] = i;
            }
            if (total <= cap) return;
            java.util.Arrays.sort(order, (a, b) -> Long.compare(when[a], when[b]));
            for (int i : order) {
                if (total <= target) break;
                File f = all[i];
                if (f.getName().equals("colours.txt")) continue;
                total -= f.length();
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    static void clearPictureStore(Context c) {
        forgetPictures();
        for (String d : new String[]{"iptv_img", "iptv_thumb"}) {
            File[] all = new File(c.getCacheDir(), d).listFiles();
            if (all != null) for (File f : all) f.delete();
        }
        synchronized (colours) {
            colours.clear();
        }
    }

    /**
     * Frame-rate matching: of the TV's modes at the present size, the one whose refresh rate is a whole multiple
     * of the picture's rate (25 fps fits 50 Hz, 23.976 fits 23.976 Hz), the highest such; -1 if none fits.
     */
    static int modeFor(float fps, float[] rates, int[] w, int[] h, int curW, int curH) {
        if (!(fps > 10 && fps < 130)) return -1;
        int best = -1;
        for (int i = 0; i < rates.length; i++) {
            if (w[i] != curW || h[i] != curH) continue;
            float k = rates[i] / fps;
            int n = Math.round(k);
            if (n < 1 || Math.abs(k - n) > 0.0006f * n) continue;
            if (best < 0 || rates[i] > rates[best]) best = i;
        }
        return best;
    }

    /** Channels whose preview failed, by stream id, with the day it happened ("2026-11-27"). */
    private static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
    }

    static boolean dead(Context c, String id) {
        return today().equals(c.getSharedPreferences("iptv_dead", Context.MODE_PRIVATE).getString(id, ""));
    }

    /** The stream ids marked not working today; marks from earlier days are dropped as they are read. */
    static java.util.List<String> deadToday(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("iptv_dead", Context.MODE_PRIVATE);
        java.util.List<String> out = new java.util.ArrayList<>();
        android.content.SharedPreferences.Editor old = null;
        String day = today();
        for (java.util.Map.Entry<String, ?> e : p.getAll().entrySet()) {
            if (day.equals(e.getValue())) out.add(e.getKey());
            else (old == null ? old = p.edit() : old).remove(e.getKey());
        }
        if (old != null) old.apply();
        return out;
    }

    static void markDead(Context c, String id, boolean on) {
        android.content.SharedPreferences p = c.getSharedPreferences("iptv_dead", Context.MODE_PRIVATE);
        if (on) p.edit().putString(id, today()).apply();
        else p.edit().remove(id).apply();
    }

    // ---- the player's memory per series (and per film): subtitle size, timing and picture type ----------------

    /** Subtitle size (0 small, 1 medium, 2 large), timing in ms and picture type (-1: none kept), as one string. */
    static String writeLook(int subSize, int delay, int picture) {
        return subSize + "," + delay + "," + picture;
    }

    /** What writeLook kept: {size, timing, picture}; {1, 0, -1} (medium, on time, none kept) if nothing or garbled. */
    static int[] readLook(String kept) {
        int[] out = {1, 0, -1};
        if (kept == null || kept.isEmpty()) return out;
        String[] f = kept.split(",");
        try {
            if (f.length > 0) out[0] = Math.max(0, Math.min(2, Integer.parseInt(f[0])));
            if (f.length > 1) out[1] = SubDelay.clamp(Integer.parseInt(f[1]));
            if (f.length > 2) out[2] = Math.max(-1, Math.min(PictureMode.NAMES.length - 1, Integer.parseInt(f[2])));
        } catch (NumberFormatException e) {
            return new int[]{1, 0, -1};
        }
        return out;
    }

    /** The picture type a title starts with: its series' (or film's) own when kept, else the last one chosen anywhere. */
    static int pictureFor(int kept, int lastChosen) {
        int m = kept >= 0 ? kept : lastChosen;
        return m >= 0 && m < PictureMode.NAMES.length ? m : PictureMode.NORMAL;
    }

    /** The pref names that hold what the player keeps for one film or series (audio, subtitles, the rest). */
    static String[] keptFor(String itemKey) {
        return new String[]{"iptv_track_a_" + itemKey, "iptv_track_s_" + itemKey, "iptv_look_" + itemKey};
    }

    // ---- Encore's catalogue entry for an IPTV title, and marks made from the player ---------------------------

    /**
     * Encore's entry for `x`: the viewer's own (already in their lists, no network) first, else the catalogue's,
     * with IPTV's own matching (IptvActivity.pick). Null when none fits. Network call: off the main thread.
     */
    static String[] catalogueEntry(Context c, Xtream.Item x) throws Exception {
        SharedPreferences p = Profiles.prefs(c);
        String[] h = IptvActivity.pick(x, x.clean, ownEntries(p));
        if (h != null) return h;
        h = IptvActivity.pick(x, x.clean, Charts.search(p, x.clean));
        String shorter = IptvActivity.withoutLanguage(x.clean);
        if (h == null && shorter != null) h = IptvActivity.pick(x, shorter, Charts.search(p, shorter));
        return h;
    }

    /** The viewer's Library entries in the shape a catalogue search gives (name, year, -, id, poster, imdb). */
    static List<String[]> ownEntries(SharedPreferences p) {
        List<String[]> mine = new ArrayList<>();
        for (JSONArray t : Library.raw(p))
            mine.add(new String[]{t.optString(0), t.optString(1), t.optString(2), t.optString(3), t.optString(4), t.optString(11)});
        return mine;
    }

    /** A film (not an episode, not a channel) played past its credits: Encore marks it watched. */
    static boolean filmDone(boolean live, boolean episode, long pos, long dur) {
        return !live && !episode && dur > 0 && pos > dur * 0.93;
    }

    /** The end-of-title question may be asked: not live TV, not a child's profile, not answered, not marked either way. */
    static boolean mayAsk(boolean live, boolean kid, boolean answered, int flags) {
        return !live && !kid && !answered && (flags & (Library.LIKED | Library.DISLIKED)) == 0;
    }

    /** The question's three answers, in Encore's own mark words. */
    static String[] answers() {
        return new String[]{"\uD83D\uDC4D " + Today.markLabel(Library.LIKED, false),
                "\uD83D\uDC4E " + Today.markLabel(Library.DISLIKED, false), "Skip"};
    }

    /** The flag an answer sets (0 for Skip). */
    static int answerFlag(int answer) {
        return answer == 0 ? Library.LIKED : answer == 1 ? Library.DISLIKED : 0;
    }

    // ---- "Did you like it?" asked later: films and series watched in the player wait here --------------------

    static final long ASK_FOR_MS = 14L * 24 * 3600_000L;
    static final int ASK_MOST = 3, ASK_KEEP = 20, ASKED_KEEP = 400;

    /** A film enters the queue at 40% watched; a series when any of its episodes has. */
    static boolean watchedEnough(long pos, long dur) {
        return dur > 0 && pos >= dur * 0.4;
    }

    /**
     * Up to three titles waiting for "Did you like it?", newest first: {key, name, kind ("film"/"series"), year,
     * poster or ""}. Not on a child's profile; never one already liked or disliked in Encore, nor one asked before.
     */
    static List<String[]> toAsk(Context c) {
        if (Profiles.kid(c)) return new ArrayList<>();
        SharedPreferences p = Profiles.prefs(c);
        final List<String[]> mine = ownEntries(p);
        return pending(p.getString("iptv_ask", ""), p.getString("iptv_asked", ""), System.currentTimeMillis(), ASK_MOST,
                e -> markedEither(p, mine, e));
    }

    /** Answered or skipped (here, on the title page or on Today): it is never asked again. */
    static void asked(Context c, String key) {
        SharedPreferences p = Profiles.prefs(c);
        p.edit().putString("iptv_asked", withKey(p.getString("iptv_asked", ""), key, ASKED_KEEP))
                .putString("iptv_ask", without(p.getString("iptv_ask", ""), key)).apply();
    }

    static boolean wasAsked(Context c, String key) {
        return hasKey(Profiles.prefs(c).getString("iptv_asked", ""), key);
    }

    /** Puts a title in the queue (see watchedEnough); nothing for a child's profile or one asked before. */
    static void addToAsk(Context c, String key, String name, boolean series, String year, String poster) {
        if (Profiles.kid(c)) return;
        SharedPreferences p = Profiles.prefs(c);
        String was = p.getString("iptv_ask", "");
        String now = queued(was, p.getString("iptv_asked", ""), new String[]{key, name, series ? "series" : "film", year, poster},
                System.currentTimeMillis());
        if (!now.equals(was)) p.edit().putString("iptv_ask", now).apply();
    }

    /** Whether the Library already has a like or dislike for queue entry `e` (matched by name and year). */
    private static boolean markedEither(SharedPreferences p, List<String[]> mine, String[] e) {
        Xtream.Item x = new Xtream.Item();
        x.kind = "series".equals(e[2]) ? Xtream.SERIES : Xtream.MOVIES;
        x.clean = e[1];
        x.year = e[3];
        String[] h = IptvActivity.pick(x, x.clean, mine);
        return h != null && (Library.flags(p, h[3]) & (Library.LIKED | Library.DISLIKED)) != 0;
    }

    /**
     * The queue is one line per title, newest first: key, name, kind, year, poster and the time it entered, split by
     * tabs (plain text, not JSON, so the rules can be tested on the computer).
     */
    private static List<String[]> lines(String queue) {
        List<String[]> out = new ArrayList<>();
        if (queue == null) return out;
        for (String l : queue.split("\n")) {
            String[] f = l.split("\t", -1);
            if (f.length == 6 && !f[0].isEmpty()) out.add(f);
        }
        return out;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }

    /** The queue with `e` added in front; unchanged if asked before or already waiting (it keeps its day). */
    static String queued(String queue, String asked, String[] e, long now) {
        if (e[0] == null || e[0].isEmpty() || hasKey(asked, e[0])) return queue == null ? "" : queue;
        List<String[]> was = lines(queue);
        for (String[] f : was) if (f[0].equals(e[0])) return queue;
        List<String> out = new ArrayList<>();
        out.add(clean(e[0]) + "\t" + clean(e[1]) + "\t" + clean(e[2]) + "\t" + clean(e[3]) + "\t" + clean(e[4]) + "\t" + now);
        for (String[] f : was) {
            if (out.size() >= ASK_KEEP) break;
            if (now - at(f) < ASK_FOR_MS) out.add(joined(Arrays.asList(f), "\t"));     // the expired ones go as it is written
        }
        return joined(out, "\n");
    }

    private static long at(String[] f) {
        try {
            return Long.parseLong(f[5]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** What `toAsk` gives from the stored queue: unexpired, not asked, not marked (`marked`), newest first, at most `most`. */
    static List<String[]> pending(String queue, String asked, long now, int most, java.util.function.Predicate<String[]> marked) {
        List<String[]> out = new ArrayList<>();
        for (String[] f : lines(queue)) {
            if (out.size() >= most) break;
            String[] e = Arrays.copyOf(f, 5);
            if (now - at(f) >= ASK_FOR_MS || hasKey(asked, e[0]) || marked.test(e)) continue;
            out.add(e);
        }
        return out;
    }

    static String without(String queue, String key) {
        List<String> out = new ArrayList<>();
        for (String[] f : lines(queue)) if (!f[0].equals(key)) out.add(joined(Arrays.asList(f), "\t"));
        return joined(out, "\n");
    }

    /** A list of keys split by newlines (keys hold ":"), newest first, at most `most`. */
    static String withKey(String list, String key, int most) {
        List<String> all = new ArrayList<>();
        all.add(key);
        for (String k : list.split("\n")) if (!k.isEmpty() && !k.equals(key) && all.size() < most) all.add(k);
        return joined(all, "\n");
    }

    static boolean hasKey(String list, String key) {
        return ("\n" + list + "\n").contains("\n" + key + "\n");
    }

    // ---- live TV: what is on now and next ------------------------------------------------------------------

    /** "Now: News until 9:00   ·   Next: Film" from a channel's schedule (soonest first); "" when nothing is known. */
    static String nowNext(List<IptvDb.Show> shows, long now, java.text.DateFormat at) {
        IptvDb.Show on = null, next = null;
        for (IptvDb.Show s : shows) {
            if (s.stop <= now) continue;
            if (on == null && s.start <= now) on = s;
            else if (next == null && s.start > now) next = s;
        }
        StringBuilder b = new StringBuilder();
        if (on != null) b.append("Now: ").append(on.title).append(on.stop > on.start ? " until " + at.format(new java.util.Date(on.stop)) : "");
        if (next != null) b.append(b.length() > 0 ? "   \u00B7   " : "").append("Next: ").append(next.title);
        return b.toString();
    }

    /** One version of a film in a few words, as its title page's Version menu says it (language, quality). */
    static String versionWords(String lang, int q, String notes) {
        List<String> parts = new ArrayList<>();
        if (lang != null && !lang.isEmpty()) parts.add(lang.substring(0, 1).toUpperCase(java.util.Locale.US) + lang.substring(1));
        if (q < 0) parts.add("Filmed in a cinema");
        else if (q > 0 && q < VERSION_Q.length) parts.add(VERSION_Q[q]);
        if (parts.isEmpty()) parts.add(notes == null || notes.isEmpty() ? "Standard" : notes);
        return joined(parts, "   \u00B7   ");
    }

    /** Words joined by `between` (TextUtils.join is not there in the unit tests). */
    private static String joined(List<String> words, String between) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < words.size(); i++) b.append(i > 0 ? between : "").append(words.get(i));
        return b.toString();
    }

    private static final String[] VERSION_Q = {"", "HD", "Full HD", "4K"};
}
