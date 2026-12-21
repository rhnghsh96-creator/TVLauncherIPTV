package com.gathin.tvhome;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The viewer's own lists: titles on the watchlist, liked, and watched. Kept on the stick only. Each title is
 * stored with its genres, which is what recommendations are drawn from.
 */
final class Library {

    static final int WATCHLIST = 1, LIKED = 2, WATCHED = 4, DISLIKED = 8;

    /**
     * The lists read so far, by the settings file they were read from (the one that holds them: see store):
     * id -> {title, year, Tomatometer, id, country, genre codes (comma separated), flags, when watched (ms, 0 if
     * not), when first marked (ms), leading people (names joined by "|"), minutes, IMDb score, when each list
     * mark was put on (by flag: see markTimes)}. Newest last.
     * Each profile has its own file, so a caller with another profile's settings (a refresh begun before a
     * profile switch) gets, and saves to, that profile's lists. Two are kept, the most recently used: an old
     * background worker reading the profile that was left no longer makes the active one be read again.
     */
    private static final Map<SharedPreferences, JSONObject> cache = new java.util.LinkedHashMap<SharedPreferences, JSONObject>(4, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<SharedPreferences, JSONObject> eldest) {
            return size() > 2;
        }
    };
    /**
     * Profiles that share the main profile's lists: their own settings -> the main profile's settings. Set by
     * Profiles.prefs, so every caller (whatever settings it was handed) reads and writes the shared lists, while
     * settings such as "Hide what I've watched" stay the profile's own.
     */
    private static final Map<SharedPreferences, SharedPreferences> sharedWith = new java.util.IdentityHashMap<>();

    private Library() {
    }

    /** Another profile is now active: its lists are read afresh. */
    static synchronized void reset() {
        cache.clear();
        dropped.clear();
        watchedByMark.clear();
    }

    /** `own` uses the lists kept in `lists` from now on; null (or the same settings) gives it its own again. */
    static synchronized void share(SharedPreferences own, SharedPreferences lists) {
        if (lists == null || lists == own) sharedWith.remove(own);
        else sharedWith.put(own, lists);
    }

    /** The settings file that holds the lists for a profile with these settings. */
    static synchronized SharedPreferences store(SharedPreferences p) {
        SharedPreferences s = sharedWith.get(p);
        return s == null ? p : s;
    }

    private static synchronized JSONObject load(SharedPreferences own) {
        SharedPreferences p = store(own);
        JSONObject all = cache.get(p);
        if (all == null) {
            try {
                all = new JSONObject(p.getString("library", "{}"));
            } catch (Exception e) {
                all = new JSONObject();
            }
            // Entries from before marks were dated are dated now, once.
            boolean changed = false;
            long now = System.currentTimeMillis();
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                JSONArray t = all.optJSONArray(it.next());
                if (t == null || t.length() > 7) continue;
                try {
                    t.put(7, (t.optInt(6) & WATCHED) != 0 ? now : 0L).put(8, now).put(9, "").put(10, 0).put(11, "");
                    changed = true;
                } catch (Exception ignored) {
                }
            }
            if (changed) p.edit().putString("library", all.toString()).apply();
            cache.put(p, all);
        }
        return all;
    }

    /** Every entry as stored: see `cache` for the fields. */
    static synchronized List<JSONArray> raw(SharedPreferences p) {
        List<JSONArray> out = new ArrayList<>();
        JSONObject lib = load(p);
        for (java.util.Iterator<String> it = lib.keys(); it.hasNext(); ) {
            JSONArray t = lib.optJSONArray(it.next());
            if (t != null) out.add(t);
        }
        return out;
    }

    static synchronized int flags(SharedPreferences p, String id) {
        JSONArray t = load(p).optJSONArray(id);
        return t == null ? 0 : t.optInt(6);
    }

    static synchronized boolean isEmpty(SharedPreferences p) {
        return load(p).length() == 0;
    }

    /** Switches one flag for a title on or off. `genres` are its genre codes, comma separated. */
    static void toggle(SharedPreferences p, String[] item, String genres, int flag) {
        toggle(p, item, genres, flag, "", 0);
    }

    /**
     * As above, also keeping what the year in review draws on: the title's leading people (names joined by
     * "|") and its length in minutes, when known. What an earlier mark recorded is kept if this one knows less.
     * Each list is in the order of its own marks (see list): a title liked months after it was watched is first
     * in Liked and stays where it was in Watched. A mark that knows no genres (Menu on a picture, IPTV)
     * takes them from the title's details when they are known, else looks them up in the background (fill).
     */
    static synchronized void toggle(SharedPreferences p, String[] item, String genres, int flag, String people, int minutes) {
        try {
            JSONObject lib = load(p);
            String key = System.identityHashCode(store(p)) + ":" + item[3];
            JSONArray was = lib.optJSONArray(item[3]);
            int before = was == null ? 0 : was.optInt(6), place = -1;
            boolean restored = false;
            if (was == null) {
                // Taken off every list a moment ago and marked again (an undo): it comes back as it was.
                Object[] d = dropped.remove(key);
                if (d != null && at(d) > System.currentTimeMillis() - UNDO_MS) {
                    was = (JSONArray) d[0];
                    restored = true;
                    place = (Integer) d[1];
                }
            }
            int now = marked(before, flag);
            long at = System.currentTimeMillis();
            now = undoWatched(key, before, now, flag, at);
            long watchedAt = (now & WATCHED) == 0 ? 0 : (restored || (before & WATCHED) != 0) && was != null && was.optLong(7) > 0 ? was.optLong(7) : at;
            long addedAt = was != null && was.optLong(8) > 0 ? was.optLong(8) : at;
            if (genres == null || genres.isEmpty()) genres = was == null ? "" : was.optString(5);
            if (people == null || people.isEmpty()) people = was == null ? "" : was.optString(9);
            if (minutes <= 0) minutes = was == null ? 0 : was.optInt(10);
            if (genres.isEmpty()) {
                Charts.Info known = Charts.knownInfo(item[3]);
                if (known != null) {
                    genres = known.genreCodes;
                    if (people.isEmpty()) people = peopleOf(known);
                    if (minutes <= 0) minutes = known.minutes;
                }
            }
            String imdb = item.length > 5 && item[5] != null && !item[5].isEmpty() ? item[5] : was == null ? "" : was.optString(11);
            if (now == 0) {
                if (lib.has(item[3])) dropped.put(key, new Object[]{was, keys(lib).indexOf(item[3]), System.currentTimeMillis()});
                lib.remove(item[3]);
            } else {
                JSONArray entry = new JSONArray().put(item[0]).put(item[1]).put(item[2]).put(item[3]).put(item[4])
                        .put(genres).put(now).put(watchedAt).put(addedAt).put(people).put(minutes).put(imdb)
                        .put(markTimes(was, now, at));
                if (place >= 0) putAt(lib, item[3], entry, place);
                else lib.put(item[3], entry);    // stored where it was (a new one last); each list sorts by its mark
            }
            store(p).edit().putString("library", lib.toString()).apply();
            if (now != 0 && genres.isEmpty()) lookUp(p, item);
        } catch (Exception ignored) {
        }
    }

    /**
     * Titles marked watched only because they were just liked or disliked (by settings file and id): when.
     * Taking that like or dislike away within UNDO_MS (a press by mistake, an undo) takes the watched mark with
     * it, or the title stayed watched and left the charts under "Hide what I've watched" though never seen.
     */
    private static final Map<String, Long> watchedByMark = new java.util.LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 24;
        }
    };

    /** The flags `now` after switching `flag`, with watched taken off again when only a moment-old like or dislike put it on. */
    static int undoWatched(String key, int before, int now, int flag, long at) {
        if (flag == WATCHED) {                   // the viewer's own say on watched: it is theirs from now on
            watchedByMark.remove(key);
            return now;
        }
        boolean opinion = flag == LIKED || flag == DISLIKED;
        if (opinion && (before & WATCHED) == 0 && (now & WATCHED) != 0) {
            watchedByMark.put(key, at);
            return now;
        }
        // Liked swapped for disliked keeps the entry; both gone again is the undo.
        if (opinion && (now & (LIKED | DISLIKED)) == 0 && (now & WATCHED) != 0) {
            Long when = watchedByMark.remove(key);
            if (when != null && at - when < UNDO_MS) return now & ~WATCHED;
        }
        return now;
    }

    /** The four list marks, each with its own time in an entry (see markTimes). */
    private static final int[] MARKS = {WATCHLIST, LIKED, WATCHED, DISLIKED};

    /**
     * When each mark in `now` was put on: kept from `was` for a mark it already had (0 there means "before marks
     * were timed": such a title keeps the old order, see list), the time `at` for a mark new now.
     */
    private static JSONObject markTimes(JSONArray was, int now, long at) throws Exception {
        int had = was == null ? 0 : was.optInt(6);
        JSONObject old = was == null ? null : was.optJSONObject(12), out = new JSONObject();
        for (int f : MARKS) {
            if ((now & f) == 0) continue;
            out.put(String.valueOf(f), (had & f) == 0 ? at : old == null ? 0L : old.optLong(String.valueOf(f)));
        }
        return out;
    }

    /** The latest time any of `flag`'s marks was put on in entry `t`, or 0 when none was timed. */
    private static long markedAt(JSONArray t, int flag) {
        JSONObject times = t.optJSONObject(12);
        long out = 0;
        if (times != null) for (int f : MARKS) if ((flag & f) != 0 && (t.optInt(6) & f) != 0) out = Math.max(out, times.optLong(String.valueOf(f)));
        return out;
    }

    /**
     * How long a title taken off every list can come back as it was (an undo on its dimmed card): a title
     * removed on purpose and marked again later is a fresh mark, first in its list with today's date.
     */
    static final long UNDO_MS = 60_000L;

    private static long at(Object[] d) {
        return d.length > 2 ? (Long) d[2] : 0L;
    }

    /**
     * Entries taken off every list lately (all their marks off), by settings file and id: {entry, its place, when}.
     * A few only, for UNDO_MS: an undo on the dimmed card puts the title back with its genres, people and dates.
     */
    private static final Map<String, Object[]> dropped = new java.util.LinkedHashMap<String, Object[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 24;
        }
    };

    private static List<String> keys(JSONObject lib) {
        List<String> out = new ArrayList<>();
        for (java.util.Iterator<String> it = lib.keys(); it.hasNext(); ) out.add(it.next());
        return out;
    }

    /** The order of `keys` with `id` put at `place` (or last when the list is shorter). */
    static List<String> withAt(List<String> keys, String id, int place) {
        List<String> out = new ArrayList<>(keys);
        out.remove(id);
        out.add(Math.max(0, Math.min(place, out.size())), id);
        return out;
    }

    /** Puts `entry` under `id` at `place` in the lists' order, by laying the (cached) lists out again. */
    private static void putAt(JSONObject lib, String id, JSONArray entry, int place) throws Exception {
        List<String> order = withAt(keys(lib), id, place);
        Map<String, Object> values = new HashMap<>();
        for (String k : order) values.put(k, k.equals(id) ? entry : lib.get(k));
        for (String k : order) lib.remove(k);
        for (String k : order) lib.put(k, values.get(k));
    }

    /** A title's leading people as a mark keeps them: names joined by "|". */
    static String peopleOf(Charts.Info info) {
        StringBuilder out = new StringBuilder();
        for (String[] who : info.people) out.append(out.length() == 0 ? "" : "|").append(who[0]);
        return out.toString();
    }

    /** Titles whose details are being looked up for fill; a few at a time (an import marks many at once). */
    private static final java.util.Set<String> looking = new java.util.HashSet<>();
    /** Those waiting for one of the four to finish, by id: {settings, item}. They were dropped, and kept no genres. */
    private static final Map<String, Object[]> waitingLook = new java.util.LinkedHashMap<>();

    /** Fetches the details of a title marked without them, then fills its entry in (main thread). */
    private static synchronized void lookUp(final SharedPreferences p, String[] item) {
        if (item.length < 5 || looking.contains(item[3])) return;
        if (looking.size() >= 4) {
            waitingLook.put(item[3], new Object[]{p, item.clone()});
            return;
        }
        looking.add(item[3]);
        waitingLook.remove(item[3]);
        final String[] t = item.clone();
        Ui.work(() -> {
            Charts.Info got = null;
            try {
                got = Charts.infoKept(t);
            } catch (Exception e) {
                android.util.Log.w("Library", "details for a mark failed: " + e.getClass().getSimpleName());
            }
            final Charts.Info info = got;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                synchronized (Library.class) {
                    looking.remove(t[3]);
                }
                if (info != null) fill(p, t[3], info.genreCodes, peopleOf(info), info.minutes);
                nextLook();
            });
        });
    }

    /** The next waiting title is looked up, unless it has since left the lists or found its genres another way. */
    private static synchronized void nextLook() {
        java.util.Iterator<Object[]> it = waitingLook.values().iterator();
        while (it.hasNext() && looking.size() < 4) {
            Object[] w = it.next();
            it.remove();
            SharedPreferences p = (SharedPreferences) w[0];
            String[] item = (String[]) w[1];
            JSONArray t = load(p).optJSONArray(item[3]);
            if (t != null && t.optString(5).isEmpty()) lookUp(p, item);
            it = waitingLook.values().iterator();      // lookUp changed the map: start over
        }
    }

    /** Fills in the genres, people and minutes of an entry that has none (what recommendations and badges count). */
    static synchronized void fill(SharedPreferences p, String id, String genres, String people, int minutes) {
        try {
            JSONArray t = load(p).optJSONArray(id);
            if (t == null) return;
            boolean changed = false;
            if (t.optString(5).isEmpty() && genres != null && !genres.isEmpty()) changed = t.put(5, genres) != null;
            if (t.optString(9).isEmpty() && people != null && !people.isEmpty()) changed = t.put(9, people) != null;
            if (t.optInt(10) <= 0 && minutes > 0) changed = t.put(10, minutes) != null;
            if (changed) store(p).edit().putString("library", load(p).toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /**
     * The flags after switching `flag` on or off. Liked and disliked cannot both be set: the newer one wins. A
     * title liked or disliked has been seen, so it is marked watched too; taking the like away keeps it watched.
     */
    static int marked(int before, int flag) {
        int now = before ^ flag;
        if (flag == LIKED && (now & LIKED) != 0) now = (now & ~DISLIKED) | WATCHED;
        if (flag == DISLIKED && (now & DISLIKED) != 0) now = (now & ~LIKED) | WATCHED;
        return now;
    }

    /** Whether "Hide what I've watched" is on: watched titles leave the recommendation and chart grids. */
    static boolean hidesWatched(SharedPreferences p) {
        return p.getBoolean("hide_watched", true);
    }

    /**
     * True for a title that is left out of the lists because it has been watched. One that is also liked stays:
     * it is worth watching again. Nothing is left out when "Hide what I've watched" is off.
     */
    static boolean hidden(SharedPreferences p, int flags) {
        return (flags & WATCHED) != 0 && (flags & LIKED) == 0 && hidesWatched(p);
    }

    /** The list without the watched titles that are left out (see hidden). */
    static List<String[]> unwatched(SharedPreferences p, List<String[]> titles) {
        if (titles == null || !hidesWatched(p)) return titles;
        List<String[]> out = new ArrayList<>();
        for (String[] t : titles) if (t == null || t.length < 4 || !hidden(p, flags(p, t[3]))) out.add(t);
        return out;
    }

    /**
     * Titles carrying a flag, the one most lately put on this list first (see newestFirst), as list items
     * {title, year, Tomatometer, id, country}.
     */
    static synchronized List<String[]> list(SharedPreferences p, int flag) {
        List<String[]> stored = new ArrayList<>();
        List<Long> times = new ArrayList<>();
        JSONObject lib = load(p);
        for (java.util.Iterator<String> it = lib.keys(); it.hasNext(); ) {
            JSONArray t = lib.optJSONArray(it.next());
            if (t == null || (t.optInt(6) & flag) == 0) continue;
            stored.add(new String[]{t.optString(0), t.optString(1), t.optString(2), t.optString(3), t.optString(4)});
            times.add(markedAt(t, flag));
        }
        List<String[]> out = new ArrayList<>();
        for (int i : newestFirst(times)) out.add(stored.get(i));
        return out;
    }

    /**
     * The order a list is shown in, as indexes into its entries as stored (oldest first): by when each was put on
     * this list, newest first; entries marked before marks were timed (time 0) after them, newest stored first.
     */
    static List<Integer> newestFirst(List<Long> markedAt) {
        List<Integer> out = new ArrayList<>();
        for (int i = markedAt.size() - 1; i >= 0; i--) out.add(i);
        java.util.Collections.sort(out, (x, y) -> Long.compare(markedAt.get(y), markedAt.get(x)));   // stable
        return out;
    }

    /**
     * How much the viewer favours each genre: a liked title counts 3 for each of its genres, a watchlisted one
     * 2, a watched one 1, and a disliked one minus 3.
     */
    static synchronized Map<String, Integer> tastes(SharedPreferences p) {
        Map<String, Integer> out = new HashMap<>();
        JSONObject lib = load(p);
        for (java.util.Iterator<String> it = lib.keys(); it.hasNext(); ) {
            JSONArray t = lib.optJSONArray(it.next());
            if (t == null) continue;
            // A dislike counts against each of the title's genres.
            int f = t.optInt(6), w = (f & DISLIKED) != 0 ? -3 : (f & LIKED) != 0 ? 3 : (f & WATCHLIST) != 0 ? 2 : 1;
            for (String g : t.optString(5).split(",")) {
                if (g.isEmpty()) continue;
                Integer had = out.get(g);
                out.put(g, (had == null ? 0 : had) + w);
            }
        }
        return out;
    }
}
