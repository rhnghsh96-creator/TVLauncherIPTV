package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * What the Live TV Guide knows beyond the schedules themselves: the games Sports has matched to channels (kept
 * here as IPTV and the guide read them, for the guide's details and the search's ON TV row), and each programme's
 * details from Encore's catalogue (a film's or series' poster, backdrop, year, scores and plot) or from Sports (a
 * game's crests and league). Every lookup runs off the main thread and is kept for the run.
 */
final class GuideData {

    private GuideData() {
    }

    private static final String TAG = "GuideData";

    /** Schedules are asked for here: two at a time, newest first, so moving fast through the guide never queues up. */
    static final ThreadPoolExecutor EPG = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, IptvStore.newestFirst(48));
    /** Details: one at a time, newest first (only the programme at rest matters). */
    static final ThreadPoolExecutor DETAILS = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, IptvStore.newestFirst(4));

    static {
        EPG.allowCoreThreadTimeOut(true);
        DETAILS.allowCoreThreadTimeOut(true);
    }

    // ---- games ------------------------------------------------------------------------------------------

    private static final Map<String, Sports.Game> games = new LinkedHashMap<>();
    private static long gamesAt;
    static final long GAMES_KEPT_MS = 15 * 60_000L;

    /** Games read elsewhere (IPTV's Home, the Sports page): kept, newest copy of each. */
    static synchronized void noteGames(List<Sports.Game> got) {
        if (got == null) return;
        for (Sports.Game g : got) if (g != null) games.put(g.id, g);
        gamesAt = System.currentTimeMillis();
        long old = gamesAt - 24 * 3600_000L;
        java.util.Iterator<Sports.Game> it = games.values().iterator();
        while (it.hasNext()) if (it.next().start < old) it.remove();
    }

    /** The games known now (no network). */
    static synchronized List<Sports.Game> games() {
        return new ArrayList<>(games.values());
    }

    /** As games(), first reading them again when they are older than a quarter hour. Network: off the main thread. */
    static List<Sports.Game> games(Context c) {
        boolean stale;
        synchronized (GuideData.class) {
            stale = System.currentTimeMillis() - gamesAt > GAMES_KEPT_MS;
        }
        if (stale) {
            try {
                noteGames(Sports.loadPage(c.getApplicationContext()));
            } catch (Exception e) {
                Log.w(TAG, "games not read: " + e.getClass().getSimpleName());
                synchronized (GuideData.class) {
                    gamesAt = System.currentTimeMillis();         // not asked again at once
                }
            }
        }
        return games();
    }

    /**
     * The game a programme is: on that channel and starting inside the programme (or within half an hour before
     * it), or with both teams named in its title and starting within three hours of it. Null for none.
     */
    static Sports.Game gameFor(List<Sports.Game> all, Xtream.Item ch, String title, long start, long stop) {
        String plain = SearchGroups.plain(title);
        Sports.Game named = null;
        for (Sports.Game g : all) {
            if (g.start <= 0) continue;
            boolean sameChannel = ch != null && g.channel != null && g.channel.id.equals(ch.id);
            if (sameChannel && g.start >= start - 30 * 60_000L && g.start < stop) return g;
            if (named == null && Math.abs(g.start - start) < 3 * 3600_000L && names(plain, g.away) && names(plain, g.home)) named = g;
        }
        return named;
    }

    private static boolean names(String plain, Sports.Team t) {
        for (String n : new String[]{t.name, t.nick, t.full, t.abbr}) {
            String p = SearchGroups.plain(n);
            if (p.length() >= 3 && (" " + plain + " ").contains(" " + p + " ")) return true;
        }
        return false;
    }

    // ---- details ----------------------------------------------------------------------------------------

    /** What the details panel shows beyond the guide's own words. */
    static final class Details {
        /** "film", "series", "game" or "" (only the guide's description). */
        String kind = "";
        String year = "", score = "", age = "", genres = "", plot = "", poster = "", backdrop = "", league = "";
        Sports.Game game;
    }

    private static final Map<String, Details> kept = new LinkedHashMap<String, Details>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Details> eldest) {
            return size() > 80;
        }
    };

    /** Details already found for a programme (no network), or null. */
    static synchronized Details known(String title) {
        return kept.get(SearchGroups.plain(title));
    }

    /**
     * A programme's details: a game from Sports, else Encore's film or series of that name. Network: off the main
     * thread. Kept by title (a game's for the run of its programme).
     */
    static Details details(Context c, Xtream.Item ch, String title, long start, long stop) {
        String key = SearchGroups.plain(title);
        synchronized (GuideData.class) {
            Details have = kept.get(key);
            if (have != null) return have;
        }
        Details out = new Details();
        try {
            Sports.Game g = GuideMatch.isGame(title) || sportsChannel(ch) ? gameFor(games(c), ch, title, start, stop) : null;
            if (g != null) {
                out.kind = "game";
                out.game = g;
                out.league = g.leagueName;
            } else {
                String[] clean = GuideMatch.clean(title);
                if (GuideMatch.lookable(clean[0])) {
                    android.content.SharedPreferences p = Profiles.prefs(c);
                    List<String[]> hits = Charts.lookup(p, clean[0]);        // {title, year, tomato, id, country, imdb, poster}
                    int at = GuideMatch.pick(clean[0], clean[1], hits);
                    if (at >= 0) {
                        String[] h = hits.get(at);
                        out.kind = h[3].startsWith("ts") ? "series" : "film";
                        out.year = h[1];
                        out.poster = h.length > 6 ? h[6] : "";
                        out.score = h.length > 5 && !h[5].isEmpty() ? "IMDb " + h[5] : "";
                        try {
                            Charts.Info info = Charts.infoKept(h);
                            out.plot = info.about;
                            out.age = info.age;
                            out.genres = info.genres;
                            if (out.score.isEmpty() && !info.imdb.isEmpty()) out.score = "IMDb " + info.imdb;
                        } catch (Exception e) {
                            Log.w(TAG, "info failed: " + e.getClass().getSimpleName());
                        }
                        if ((out.genres == null || out.genres.isEmpty()) && h.length > 7) out.genres = h[7];
                        out.backdrop = Charts.backdrop(h);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "details failed: " + e.getClass().getSimpleName());
            return out;                             // not kept: asked again next time
        }
        synchronized (GuideData.class) {
            kept.put(key, out);
        }
        return out;
    }

    private static boolean sportsChannel(Xtream.Item ch) {
        return ch != null && ch.name != null && ch.name.toLowerCase(java.util.Locale.US).matches(".*(sport|espn|tnt|dazn|bein|premier|football|nfl|nba|f1).*");
    }
}
