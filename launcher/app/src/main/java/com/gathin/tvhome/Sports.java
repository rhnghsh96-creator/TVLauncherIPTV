package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The IPTV home's score line: today's and tomorrow's games of the teams followed, with the live score; and its last
 * row, every game of the big football leagues today and tomorrow and Formula 1's sessions this week (`loadBig`).
 * Fixtures, scores and who shows each game come from ESPN's public team pages (no account). Each game is matched to a channel in the IPTV list by its broadcaster's name; a game only on a
 * streaming service opens that service's app instead (or its Appstore page, if the app is not on the stick).
 */
final class Sports {
    private Sports() {
    }

    private static final String TAG = "Sports";
    private static final String BASE = "https://site.api.espn.com/apis/site/v2/sports/";

    /** The family build's teams (each build's own are in its person.xml, read by Person). Followed until the viewer changes it: Vanderbilt and Tennessee in each college sport, the Titans, Chelsea, the Knicks. path|id|name|league. */
    static final String DEFAULT_TEAMS = "football/college-football|2633|Tennessee|College Football\n"
            + "basketball/mens-college-basketball|2633|Tennessee|Men's College Basketball\n"
            + "basketball/womens-college-basketball|2633|Tennessee|Women's College Basketball\n"
            + "football/college-football|238|Vanderbilt|College Football\n"
            + "basketball/mens-college-basketball|238|Vanderbilt|Men's College Basketball\n"
            + "basketball/womens-college-basketball|238|Vanderbilt|Women's College Basketball\n"
            + "football/nfl|10|Titans|NFL\n"
            + "soccer/eng.1|363|Chelsea|Premier League\n"
            + "basketball/nba|18|Knicks|NBA";

    static final class Team {
        String id = "", name = "", nick = "", abbr = "", logo = "", score = "";
        /** Other names for matching a channel: the full name ("Crystal Palace"), and the looser ones, the city
         *  ("New York") and the nickname ("Eagles"), which other teams can share. */
        String full = "", place = "", also = "";
        /** ESPN's colours for the team, "RRGGBB" without '#' ("" when not given): the Sports page's cards. */
        String color = "", alt = "";
        /** Penalties scored in a shoot-out ("" when there was none). */
        String shootout = "";
        int rank = 99;
        boolean fav;
    }

    static final class Game {
        String id = "", path = "", leagueName = "", state = "pre", detail = "";
        long start;
        int period;                                // the quarter, half or period ESPN gives (0 before the start)
        boolean atBreak;                           // between quarters or halves (ESPN: end of period, halftime)
        Team away = new Team(), home = new Team();
        List<String> on = new ArrayList<>();      // broadcasters, as ESPN writes them
        Xtream.Item channel;                       // the IPTV channel showing it, if one was found
        String app = "", appPkg = "";              // else the streaming service showing it
        /** The competition's own words for the game ("Semifinal", "2026 Cup Playoffs"); "" for an ordinary one. */
        String note = "";
        /** ESPN's one line about the game (a recap's headline once it is over); "" if none. */
        String story = "";

        /**
         * Set when the game was on at the last answer, ESPN has not answered for a few minutes since, and the
         * score shown would be frozen: the game stays, without its score, as "Score unavailable", not as live.
         */
        boolean stale;

        /**
         * Put on Home's last row. A game kept off it (a finished practice, a weekend whose race is over) is still
         * loaded, so a card already on the row while the selector is there gets its Final.
         */
        boolean onRow = true;

        /**
         * ESPN has not set the kick-off time yet (timeValid false: it gives the day at 05:00Z, which read as "Sat
         * 11:00 PM" for a Sunday game). Shown as "Sun · time TBD", and never "about to start".
         */
        boolean timeTbd;

        /** What a game that will not be played as listed says: "Postponed", "Canceled" (state "off"). */
        String offWords = "Postponed";

        /** Stopped and not finished (state "post"): kept for its day like a finished game, reading "Abandoned". */
        boolean abandoned;

        boolean live() {
            return playing() && !stale;
        }

        /** On at the last answer from ESPN, even if that answer is old (see stale). */
        boolean playing() {
            return "in".equals(state);
        }

        boolean done() {
            return "post".equals(state);
        }

        /** A Formula 1 session: `away` holds the Grand Prix, `home` the session ("Race", "Qualifying"). */
        boolean race() {
            return path.startsWith("racing/");
        }
    }

    // ---- what the viewer chose ----------------------------------------------------------------------

    /** The teams followed, each {ESPN path, id, name, league}. */
    static List<String[]> teams(SharedPreferences p) {
        List<String[]> out = new ArrayList<>();
        for (String s : p.getString("sport_teams", Person.teams).split("\n")) {
            String[] f = s.split("\\|", 4);
            if (f.length == 4) out.add(f);
        }
        return out;
    }

    private static void save(SharedPreferences p, List<String[]> all) {
        StringBuilder b = new StringBuilder();
        for (String[] f : all) {
            if (b.length() > 0) b.append('\n');
            b.append(f[0]).append('|').append(f[1]).append('|').append(f[2].replace("|", " ").replace("\n", " ")).append('|').append(f[3].replace("|", " "));
        }
        p.edit().putString("sport_teams", b.toString()).apply();
    }

    static void add(SharedPreferences p, String[] team) {
        List<String[]> all = teams(p);
        for (String[] f : all) if (f[0].equals(team[0]) && f[1].equals(team[1])) return;
        all.add(team);
        save(p, all);
    }

    static void remove(SharedPreferences p, String[] team) {
        List<String[]> all = teams(p);
        for (java.util.Iterator<String[]> it = all.iterator(); it.hasNext(); ) {
            String[] f = it.next();
            if (f[0].equals(team[0]) && f[1].equals(team[1])) it.remove();
        }
        save(p, all);
    }

    /** A followed team: the same team in the same league (a football club in any competition). */
    private static boolean isFav(SharedPreferences p, String path, String id) {
        for (String[] f : teams(p))
            if (f[1].equals(id) && (f[0].equals(path) || (f[0].startsWith("soccer/") && path.startsWith("soccer/")))) return true;
        return false;
    }

    /** The one game pulled to the top of Home, by its id; "" for none. */
    static String tracked(SharedPreferences p) {
        return p.getString("sport_track", "");
    }

    static void track(SharedPreferences p, Game g) {
        p.edit().putString("sport_track", g == null ? "" : g.id).apply();
    }

    /** Whether live games of the followed teams are tracked by themselves (as if Track had been chosen on each). */
    static boolean autoTrack(SharedPreferences p) {
        return p.getBoolean("sport_auto", false);
    }

    /** The games tracked now: the one chosen with Track; with auto-track on, every followed team's game on now or within 15 minutes. */
    static java.util.Set<String> trackedIds(SharedPreferences p, List<Game> games) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        String chosen = tracked(p);
        long now = System.currentTimeMillis();
        for (Game g : games)
            // playing(), not live(): a game whose score is stale for a few minutes is still on, and stays tracked.
            if (g.id.equals(chosen) || (autoTrack(p) && (g.playing() || aboutToStart(g, now)))) out.add(g.id);
        return out;
    }

    /**
     * A game not begun yet that starts within 15 minutes, or whose listed start has passed (a late kick-off): watched
     * every minute, so its start is told.
     */
    static boolean aboutToStart(String state, long start, long now) {
        // Not for one whose start is long past (postponed, or never updated): it would be polled every minute for good.
        return "pre".equals(state) && start - now < 15 * 60_000L && now - start < 3 * 3600_000L;
    }

    /** As above, never for a game whose kick-off time is not set yet (see Game.timeTbd). */
    static boolean aboutToStart(Game g, long now) {
        return !g.timeTbd && aboutToStart(g.state, g.start, now);
    }

    /**
     * The words for a game that will not be played as listed, from ESPN's status name; null for any other. An
     * abandoned match comes with state "post" and its part score, and used to read "Final".
     */
    static String offWords(String status) {
        switch (status == null ? "" : status) {
            case "STATUS_POSTPONED":
                return "Postponed";
            case "STATUS_CANCELED":
                return "Canceled";
            case "STATUS_ABANDONED":
                return "Abandoned";
            case "STATUS_SUSPENDED":
                return "Suspended";
            default:
                return null;
        }
    }

    /**
     * Over by ESPN's state but not completed: stopped part way (rain, a stoppage) to be finished another day; it read
     * "Final" with its part score. Only when ESPN says so outright ("completed": false).
     */
    static boolean stoppedShort(String state, JSONObject type) {
        return "post".equals(state) && type != null && type.has("completed") && !type.optBoolean("completed", true);
    }

    /**
     * Puts ESPN's status name on a game. Postponed and canceled games go to state "off" (left off the row). An
     * abandoned one was played in part: it stays "post", so it keeps its card and its tracking for the day like a
     * finished game, and reads "Abandoned" instead of "Final".
     */
    static void markOff(Game g, String status) {
        String off = offWords(status);
        if (off == null) return;
        if ("STATUS_ABANDONED".equals(status)) {
            g.state = "post";
            g.abandoned = true;
        } else {
            g.state = "off";
            g.offWords = off;
        }
    }

    /**
     * What an alert watches in a game. Football, soccer, hockey and baseball: the state and the score, so each score
     * is told. Basketball scores every minute, so there it is the state and the quarter (or half): the alert comes at
     * each break and at the end, with the score as it stands.
     */
    static String alertKey(Game g) {
        return alertKey(g.state, g.period, g.away.score, g.home.score, g.path.startsWith("basketball/"), g.atBreak);
    }

    static String alertKey(String state, int period, String away, String home, boolean basketball) {
        return alertKey(state, period, away, home, basketball, false);
    }

    /**
     * Basketball counts the periods finished: at the break after the first quarter that is 1, and it stays 1 when the
     * second quarter starts, so there is one note per break (at the break, when ESPN says so; else as the next starts).
     */
    static String alertKey(String state, int period, String away, String home, boolean basketball, boolean atBreak) {
        int finished = atBreak ? period : Math.max(0, period - 1);
        return state + "|" + (basketball ? "p" + finished : away + "-" + home);
    }

    /** The alert's heading for a change between two keys: "Started", "Final", "Update" (a new quarter) or "Score". */
    static String alertHead(String was, String now) {
        String a = was.substring(0, was.indexOf('|')), b = now.substring(0, now.indexOf('|'));
        if (!a.equals(b)) return "in".equals(b) ? "Started" : "post".equals(b) ? "Final" : "Update";
        return now.contains("|p") ? "Update" : "Score";
    }

    /** Teams matching words ("arsenal", "lakers"): {path, id, name, league}. Network: off the main thread. */
    /** Teams for a search; null when ESPN could not be reached (not the same as "no teams found"). */
    static List<String[]> search(String words) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray items = new JSONObject(Weather.get("https://site.api.espn.com/apis/common/v3/search?type=team&limit=25&query="
                    + java.net.URLEncoder.encode(words, "UTF-8"))).optJSONArray("items");
            List<String> sports = java.util.Arrays.asList("football", "basketball", "soccer", "baseball", "hockey");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject t = items.getJSONObject(i);
                String sport = t.optString("sport"), league = t.optString("defaultLeagueSlug", t.optString("league"));
                if (!sports.contains(sport) || league.isEmpty() || league.matches(".*(friendly|u1\\d|u2\\d|promotion|intercontinental).*")) continue;
                out.add(new String[]{sport + "/" + league, t.optString("id"), t.optString("displayName"), leagueName(sport + "/" + league, t.optString("label"))});
            }
        } catch (Exception e) {
            Log.w(TAG, "team search failed: " + e.getClass().getSimpleName());
            return null;
        }
        return out;
    }

    private static String leagueName(String path, String label) {
        switch (path) {
            case "football/college-football": return "College Football";
            case "basketball/mens-college-basketball": return "Men's College Basketball";
            case "basketball/womens-college-basketball": return "Women's College Basketball";
            case "football/nfl": return "NFL";
            case "basketball/nba": return "NBA";
            case "basketball/wnba": return "WNBA";
            case "baseball/mlb": return "MLB";
            case "hockey/nhl": return "NHL";
            case "soccer/eng.1": return "Premier League";
            case "soccer/esp.1": return "La Liga";
            case "soccer/ita.1": return "Serie A";
            case "soccer/ger.1": return "Bundesliga";
            case "soccer/fra.1": return "Ligue 1";
            case "soccer/usa.1": return "MLS";
            default: return label.replace(" Team", "").replace("Soccer", "Football");
        }
    }

    // ---- fetching -----------------------------------------------------------------------------------

    private static Game game(SharedPreferences p, String path, String leagueName, JSONObject e) throws Exception {
        JSONObject c = e.getJSONArray("competitions").getJSONObject(0);
        Game g = new Game();
        g.id = path + ":" + e.optString("id");
        g.path = path;
        g.leagueName = leagueName;
        g.start = parseTime(e.optString("date"));
        JSONObject st = e.optJSONObject("status");
        if (st == null) st = c.optJSONObject("status");
        JSONObject type = st == null ? null : st.optJSONObject("type");
        if (type != null) {
            g.state = type.optString("state", "pre");
            g.detail = type.optString("shortDetail", "");
            g.period = st.optInt("period", 0);
            String nm = type.optString("name", "");
            g.atBreak = nm.contains("END_PERIOD") || nm.contains("HALFTIME");
            if (type.optBoolean("completed") && "pre".equals(g.state)) g.state = "post";
            markOff(g, type.optString("name"));
            if (stoppedShort(g.state, type) && !g.abandoned) {
                g.state = "off";
                g.offWords = "Suspended";
            }
        }
        g.timeTbd = !c.optBoolean("timeValid", true);
        JSONArray teams = c.optJSONArray("competitors");
        for (int i = 0; teams != null && i < teams.length(); i++) {
            JSONObject x = teams.getJSONObject(i);
            JSONObject t = x.optJSONObject("team");
            if (t == null) continue;
            Team team = "home".equals(x.optString("homeAway")) ? g.home : g.away;
            team.id = t.optString("id");
            team.name = t.optString("shortDisplayName", t.optString("displayName"));
            team.abbr = t.optString("abbreviation");
            team.nick = t.optString("name", "");
            // A team's own page (nextEvent) has no "name": its full name, city and nickname still match channels.
            team.full = t.optString("displayName", "");
            team.place = t.optString("location", "");
            team.also = t.optString("nickname", "");
            team.color = t.optString("color", "");
            team.alt = t.optString("alternateColor", "");
            team.logo = t.optString("logo");
            if (team.logo.isEmpty()) {
                JSONArray logos = t.optJSONArray("logos");
                if (logos != null && logos.length() > 0) team.logo = logos.getJSONObject(0).optString("href");
            }
            Object sc = x.opt("score");
            team.score = sc instanceof JSONObject ? ((JSONObject) sc).optString("displayValue", "") : x.optString("score", "");
            Object so = x.opt("shootoutScore");
            if (so instanceof Number) team.shootout = String.valueOf(((Number) so).intValue());
            JSONObject r = x.optJSONObject("curatedRank");
            if (r != null) team.rank = r.optInt("current", 99);
            team.fav = isFav(p, path, team.id);
        }
        JSONArray notes = c.optJSONArray("notes");
        if (notes != null && notes.length() > 0 && notes.optJSONObject(0) != null) g.note = notes.optJSONObject(0).optString("headline", "");
        JSONArray heads = c.optJSONArray("headlines");
        if (heads != null && heads.length() > 0 && heads.optJSONObject(0) != null) {
            JSONObject h0 = heads.optJSONObject(0);
            g.story = h0.optString("shortLinkText", h0.optString("description", ""));
        }
        JSONArray bc = c.optJSONArray("broadcasts");
        for (int i = 0; bc != null && i < bc.length(); i++) {
            JSONObject media = bc.getJSONObject(i).optJSONObject("media");
            if (media != null && !media.optString("shortName").isEmpty() && !g.on.contains(media.optString("shortName"))) g.on.add(media.optString("shortName"));
            JSONArray names = bc.getJSONObject(i).optJSONArray("names");
            for (int j = 0; names != null && j < names.length(); j++) {
                String n = names.optString(j).trim();
                if (!n.isEmpty() && !g.on.contains(n)) g.on.add(n);
            }
        }
        return g;
    }

    /** How long a live game's last score is shown while ESPN does not answer. */
    static final long STALE_MS = 5 * 60_000L;

    /**
     * A game kept from an answer read at `readAt` because the newer request failed: once that answer is over a few
     * minutes old, a game that was on loses its live state on screen (its score, and an F1 leader, would be frozen).
     * A fresh answer brings new games, so nothing here needs undoing.
     */
    static void markStale(Game g, long readAt, long now) {
        if (!g.playing() || now - readAt <= STALE_MS) return;
        g.stale = true;
        int leader = g.home.name.indexOf("   ·   Leader");
        if (g.race() && leader > 0) g.home.name = g.home.name.substring(0, leader);
    }

    /**
     * A date format for this thread (SimpleDateFormat is slow to make and not thread safe, and cards ask for one on
     * every bind): one per pattern and zone for each thread. `tz` null: the stick's own zone as it is now.
     */
    private static final ThreadLocal<Map<String, SimpleDateFormat>> FORMATS = new ThreadLocal<Map<String, SimpleDateFormat>>() {
        @Override
        protected Map<String, SimpleDateFormat> initialValue() {
            return new java.util.HashMap<>();
        }
    };

    static SimpleDateFormat fmt(String pattern, TimeZone tz) {
        TimeZone zone = tz == null ? TimeZone.getDefault() : tz;
        String key = pattern + "|" + zone.getID();
        Map<String, SimpleDateFormat> m = FORMATS.get();
        SimpleDateFormat f = m.get(key);
        if (f == null) {
            f = new SimpleDateFormat(pattern, Locale.US);
            f.setTimeZone(zone);
            m.put(key, f);
        }
        return f;
    }

    private static long parseTime(String iso) {
        for (String pat : new String[]{"yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'"}) {
            try {
                SimpleDateFormat f = fmt(pat, TimeZone.getTimeZone("UTC"));
                return f.parse(iso).getTime();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private static final java.util.concurrent.ExecutorService NET = java.util.concurrent.Executors.newFixedThreadPool(6);

    /** The next (or current) game of one team, from ESPN's page for the team; kept a minute near a game. */
    private static final Map<String, Game> nextOf = new ConcurrentHashMap<>();
    private static final Map<String, Long> nextAt = new ConcurrentHashMap<>();

    private static Game teamNext(SharedPreferences p, String[] team) {
        String key = team[0] + "/" + team[1];
        Game have = nextOf.get(key);
        Long at = nextAt.get(key);
        long fresh = have != null && (have.playing() || have.start - System.currentTimeMillis() < 3600_000L) ? 60_000L : 15 * 60_000L;
        if (at != null && System.currentTimeMillis() - at < fresh) return have;
        try {
            JSONArray ev = new JSONObject(Weather.get(BASE + team[0] + "/teams/" + team[1])).getJSONObject("team").optJSONArray("nextEvent");
            Game g = ev == null || ev.length() == 0 ? null : game(p, team[0], team[3], ev.getJSONObject(0));
            // A canceled or postponed next game hides nothing: the one after it is taken from the team's schedule.
            if (g != null && "off".equals(g.state)) g = fromSchedule(p, team, false);
            noteNext(p, team, g);
            if (g != null) nextOf.put(key, g);
            else nextOf.remove(key);
            nextAt.put(key, System.currentTimeMillis());
            return g;
        } catch (Exception e) {
            Log.w(TAG, "team failed: " + key + " " + e.getClass().getSimpleName());
            if (have != null && at != null) markStale(have, at, System.currentTimeMillis());
            return have;
        }
    }

    // ESPN's page for a team moves its next game on to the following one at kick-off, so the game being played (and
    // its Final) is never on it. The game last seen there as next is remembered in the profile; when the page moves
    // on and that game has begun today, it is the team's game of the day, read by itself (a small answer) every
    // minute while it is on and not again once it is over. Teams that do not play today cost nothing more.
    private static final String NEXT = "sport_next", BEGAN = "sport_began";
    private static final Object MEMO = new Object();

    /** A remembered "event id|start" for a team, from the profile's lines "team=id|start"; null if none. */
    private static String[] memo(SharedPreferences p, String which, String team) {
        synchronized (MEMO) {
            for (String line : p.getString(which, "").split("\n")) {
                int eq = line.lastIndexOf('=');
                if (eq > 0 && line.substring(0, eq).equals(team)) {
                    String[] f = line.substring(eq + 1).split("\\|");
                    if (f.length == 2) return f;
                }
            }
            return null;
        }
    }

    /** Sets (or with null clears) a team's remembered "event id|start"; written only when it changes. */
    private static void memo(SharedPreferences p, String which, String team, String value) {
        synchronized (MEMO) {
            StringBuilder b = new StringBuilder();
            String was = null;
            for (String line : p.getString(which, "").split("\n")) {
                int eq = line.lastIndexOf('=');
                if (eq <= 0) continue;
                if (line.substring(0, eq).equals(team)) was = line.substring(eq + 1);
                else b.append(b.length() > 0 ? "\n" : "").append(line);
            }
            if (value == null ? was == null : value.equals(was)) return;
            if (value != null) b.append(b.length() > 0 ? "\n" : "").append(team).append('=').append(value);
            p.edit().putString(which, b.toString()).apply();
        }
    }

    /**
     * Whether a game the team's page showed as next, and no longer shows, has begun and belongs to today's games:
     * its start has come (ESPN moves on at kick-off), and it began today or late last night (still on after midnight).
     */
    static boolean begunToday(long start, long now, long dayStart) {
        return start > 0 && start <= now + 15 * 60_000L && start >= dayStart - 12 * 3600_000L;
    }

    private static String eventId(String[] team, Game g) {
        return g.id.substring(team[0].length() + 1);
    }

    /** Called with each new answer from the team's page: notes a next game that the page has moved on from. */
    private static void noteNext(SharedPreferences p, String[] team, Game g) {
        String key = team[0] + "/" + team[1];
        String[] was = memo(p, NEXT, key);
        if (was == null) {
            // Never seen before (a team just added, the first start after this update): its game may be on now.
            Game today = fromSchedule(p, team, true);
            if (today != null) memo(p, BEGAN, key, eventId(team, today) + "|" + today.start);
        } else if (g == null || !eventId(team, g).equals(was[0])) {
            long start = 0;
            try {
                start = Long.parseLong(was[1]);
            } catch (NumberFormatException ignored) {
            }
            if (begunToday(start, System.currentTimeMillis(), startOfToday())) memo(p, BEGAN, key, was[0] + "|" + start);
        }
        // "none" when the page has no next game (season over), so a team is not taken for new again.
        memo(p, NEXT, key, g == null || "off".equals(g.state) ? "none|0" : eventId(team, g) + "|" + g.start);
    }

    /** One team's schedule as last read: {when read (Long), its games (List<Game>)}; read at most every three hours. */
    private static final Map<String, Object[]> schedules = new ConcurrentHashMap<>();

    /**
     * From the team's schedule: with `today`, its game on now or finished today; else its next game still to come
     * that is not canceled or postponed. Null if none, or if the schedule cannot be read. Soccer schedules list only
     * the league and not the cups, so for a club this is a best try.
     */
    private static Game fromSchedule(SharedPreferences p, String[] team, boolean today) {
        // A soccer schedule lists results unless asked for fixtures.
        String address = BASE + team[0] + "/teams/" + team[1] + "/schedule" + (today || !team[0].startsWith("soccer/") ? "" : "?fixture=true");
        Object[] have = schedules.get(address);
        long now = System.currentTimeMillis();
        List<Game> all;
        if (have != null && now - (Long) have[0] < 3 * 3600_000L) {
            @SuppressWarnings("unchecked") List<Game> was = (List<Game>) have[1];
            all = was;
        } else {
            all = new ArrayList<>();
            try {
                JSONArray ev = new JSONObject(Weather.get(address)).optJSONArray("events");
                for (int i = 0; ev != null && i < ev.length(); i++) {
                    try {
                        all.add(game(p, team[0], team[3], ev.getJSONObject(i)));
                    } catch (Exception ignored) {
                    }
                }
                schedules.put(address, new Object[]{now, all});
            } catch (Exception e) {
                Log.w(TAG, "schedule failed: " + team[0] + "/" + team[1] + " " + e.getClass().getSimpleName());
                return null;
            }
        }
        Game best = null;
        long dayStart = startOfToday();
        for (Game g : all) {
            boolean fits = today ? g.playing() || (g.done() && g.start >= dayStart) : "pre".equals(g.state) && g.start > now;
            if (fits && (best == null || (today ? g.start > best.start : g.start < best.start))) best = g;
        }
        return best;
    }

    /** Today's game of one team as last read by itself: kept a minute while on, for good once it is over. */
    private static final Map<String, Game> todayOf = new ConcurrentHashMap<>();
    private static final Map<String, Long> todayAt = new ConcurrentHashMap<>();

    /** The team's game that began today (on now or over), with its score; null if it has none. */
    private static Game teamToday(SharedPreferences p, String[] team) {
        String key = team[0] + "/" + team[1];
        String[] b = memo(p, BEGAN, key);
        if (b == null) return null;
        long now = System.currentTimeMillis(), start = 0;
        try {
            start = Long.parseLong(b[1]);
        } catch (NumberFormatException ignored) {
        }
        String id = team[0] + ":" + b[0];
        Game have = todayOf.get(key);
        if (have != null && !have.id.equals(id)) have = null;
        // Over for a day: let go, so a game from days ago is not read again.
        if (start < startOfToday() - 12 * 3600_000L && (have == null || !have.playing())) {
            memo(p, BEGAN, key, null);
            todayOf.remove(key);
            return null;
        }
        Long at = todayAt.get(key);
        if (have != null && (have.done() || "off".equals(have.state))) return have;
        if (have != null && at != null && now - at < 60_000L) return have;
        try {
            // The event by itself, in the scoreboard's form (about 2 KB): its state, score and broadcasters.
            Game g = game(p, team[0], team[3], new JSONObject(Weather.get(BASE + team[0] + "/scoreboard/" + b[0])));
            todayOf.put(key, g);
            todayAt.put(key, now);
            return g;
        } catch (java.io.FileNotFoundException e) {
            // ESPN no longer knows the game (taken off the calendar): nothing to show or to ask again.
            memo(p, BEGAN, key, null);
            todayOf.remove(key);
            return null;
        } catch (Exception e) {
            Log.w(TAG, "today's game failed: " + key + " " + e.getClass().getSimpleName());
            if (have != null && at != null) markStale(have, at, now);
            return have;
        }
    }

    /** The team's game to show: today's while it is on and, once over, for the rest of its day; else its next one. */
    private static Game teamGame(SharedPreferences p, String[] team) {
        Game next = teamNext(p, team);            // first: it notes a game that has just begun
        Game today = teamToday(p, team);
        return today != null && showsToday(today.state, today.start, startOfToday()) ? today : next;
    }

    /** Whether the game that began today still has the card: on (or a late start), or finished today. */
    static boolean showsToday(String state, long start, long dayStart) {
        return "in".equals(state) || "pre".equals(state) || ("post".equals(state) && start >= dayStart);
    }

    /** Each followed team's game on now or next (within a week; a finished one stays for its day), soonest first. */
    static List<Game> load(Context c) {
        final SharedPreferences p = Profiles.prefs(c);
        List<java.util.concurrent.Future<Game>> jobs = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        java.util.Set<String> clubs = new java.util.HashSet<>();
        for (final String[] t : teams(p)) {
            if (t[0].startsWith("soccer/") && !clubs.add(t[1])) continue;     // a club's page lists every competition
            jobs.add(NET.submit(() -> teamGame(p, t)));
            keys.add(t[0] + "/" + t[1]);
        }
        long now = System.currentTimeMillis();
        LinkedHashMap<String, Game> mine = new LinkedHashMap<>();
        for (java.util.concurrent.Future<Game> j : jobs) {
            try {
                Game g = j.get(25, java.util.concurrent.TimeUnit.SECONDS);
                if (g == null || "off".equals(g.state) || mine.containsKey(g.id)) continue;
                if (g.playing() || (g.done() && g.start >= startOfToday()) || ("pre".equals(g.state) && g.start > now - 3600_000L && g.start < now + 7 * 86_400_000L))
                    mine.put(g.id, g);
            } catch (Exception e) {
                Log.w(TAG, "team: " + e.getClass().getSimpleName());
            }
        }
        List<Game> a = new ArrayList<>(mine.values());
        Collections.sort(a, (x, y) -> x.live() != y.live() ? (x.live() ? -1 : 1) : x.done() != y.done() ? (x.done() ? 1 : -1) : Long.compare(sortTime(x), sortTime(y)));
        // A game chosen with Track that no followed team plays in (a big-league game picked on the Sports page) is
        // read by itself, so it is at the top of Home as Track said, and is let go only once it is over: before,
        // not being among the teams' games, it was dropped here within a minute of being chosen.
        String t = tracked(p);
        if (!t.isEmpty() && !mine.containsKey(t)) {
            Game g = trackedGame(p, t);
            if (g != null && (g.playing() || (g.done() && g.start >= startOfToday()) || ("pre".equals(g.state) && g.start > now - 3 * 3600_000L)))
                a.add(0, g);
            // Over (finished before today, called off, or gone from ESPN): let go. Unknown (no answer, as on a cold
            // start without the network): kept, as the game would only be missing.
            else if (g != null) track(p, null);
        }
        IptvDb db = IptvDb.get(c);
        for (Game g : a) {
            if (g.race()) whereRace(c, db, g);
            else where(c, db, g);
        }
        return a;
    }

    /**
     * A Formula 1 session as the weekend's board has it now (read again after a minute while one is on), for its open
     * page; null when the board did not come or no longer holds it. Network: off the main thread.
     */
    static Game session(Context c, String id) {
        for (Game g : board(Profiles.prefs(c), F1, "Formula 1", BASE + F1 + "/scoreboard")) if (g.id.equals(id)) return g;
        return null;
    }

    /** The game chosen with Track as last read by itself (see trackedGame): {when read (Long), the game}. */
    private static final Map<String, Object[]> trackedOf = new ConcurrentHashMap<>();

    /**
     * The game chosen with Track, read by its id: kept a minute while not over, for good once it is. A game ESPN no
     * longer knows (or a race weekend gone from the board) comes back in state "off", so it is let go; null while
     * ESPN cannot be asked, so a tracking is never dropped for a failed fetch. Network: off the main thread.
     */
    private static Game trackedGame(SharedPreferences p, String id) {
        int colon = id.indexOf(':');
        if (colon <= 0) return null;
        String path = id.substring(0, colon), event = id.substring(colon + 1);
        long now = System.currentTimeMillis();
        Object[] have = trackedOf.get(id);
        Game was = have == null ? null : (Game) have[1];
        if (was != null && (was.done() || "off".equals(was.state) || now - (Long) have[0] < 60_000L)) return was;
        for (java.util.Iterator<String> it = trackedOf.keySet().iterator(); it.hasNext(); ) if (!it.next().equals(id)) it.remove();
        Game g = null;
        if (path.equals(F1)) {
            // A session has no page of its own: the current weekend's board (kept a minute while on) holds it.
            List<Game> weekend = board(p, F1, "Formula 1", BASE + F1 + "/scoreboard");
            for (Game x : weekend) if (x.id.equals(id)) g = x;
            if (g == null && weekend.isEmpty()) return was;          // the board did not come: unknown
            if (g == null) {
                g = new Game();                                    // the weekend has moved on: over
                g.id = id;
                g.path = path;
                g.state = "off";
            }
        } else {
            try {
                // The event by itself, in the scoreboard's form (as teamToday reads a team's game).
                g = game(p, path, leagueName(path, followableName(path)), new JSONObject(Weather.get(BASE + path + "/scoreboard/" + java.net.URLEncoder.encode(event, "UTF-8"))));
            } catch (java.io.FileNotFoundException e) {
                g = new Game();                                    // ESPN no longer knows it: over
                g.id = id;
                g.path = path;
                g.state = "off";
            } catch (Exception e) {
                Log.w(TAG, "tracked game failed: " + e.getClass().getSimpleName());
                if (was != null) markStale(was, (Long) have[0], now);
                return was;
            }
        }
        trackedOf.put(id, new Object[]{now, g});
        return g;
    }

    // ---- every game of the big leagues, and Formula 1 -----------------------------------------------

    private static final String F1 = "racing/f1";

    /**
     * Every league one can follow whole (each of its games on Home's last row and the Sports page): {ESPN path,
     * name}, in the order the settings list them. The big football leagues and Formula 1 are followed until the
     * viewer says otherwise (DEFAULT_LEAGUES); the rest start off.
     */
    static final String[][] FOLLOWABLE = {
            {"soccer/eng.1", "Premier League"}, {"soccer/uefa.champions", "Champions League"}, {"soccer/esp.1", "La Liga"},
            {"soccer/ita.1", "Serie A"}, {"soccer/ger.1", "Bundesliga"}, {"soccer/fra.1", "Ligue 1"},
            {"soccer/uefa.europa", "Europa League"}, {"soccer/usa.1", "MLS"}, {F1, "Formula 1"},
            {"soccer/uefa.europa.conf", "Conference League"}, {"soccer/eng.fa", "FA Cup"}, {"soccer/eng.league_cup", "Carabao Cup"},
            {"soccer/ned.1", "Eredivisie"}, {"soccer/por.1", "Primeira Liga"}, {"soccer/sco.1", "Scottish Premiership"},
            {"soccer/ind.1", "Indian Super League"}, {"soccer/fifa.world", "FIFA World Cup"},
            {"basketball/nba", "NBA"}, {"football/nfl", "NFL"}, {"hockey/nhl", "NHL"}, {"baseball/mlb", "MLB"},
            {"basketball/wnba", "WNBA"}, {"football/college-football", "College Football"},
            {"basketball/mens-college-basketball", "Men's College Basketball"}};

    /** Followed by a profile that never changed its leagues: the ones Home's last row always held before. */
    static final String[] DEFAULT_LEAGUES = {"soccer/eng.1", "soccer/esp.1", "soccer/ita.1", "soccer/ger.1", "soccer/fra.1",
            "soccer/uefa.champions", "soccer/uefa.europa", "soccer/usa.1", F1};

    /** The name of a league one can follow ("" if it is not one). */
    static String followableName(String path) {
        for (String[] l : FOLLOWABLE) if (l[0].equals(path)) return l[1];
        return "";
    }

    /** The first line of "sport_leagues" once it holds the whole list (see leaguesFrom). */
    static final String LEAGUES_V2 = "v2";

    /** The leagues followed whole, as ESPN paths (see leaguesFrom). */
    static java.util.Set<String> leagues(SharedPreferences p) {
        return leaguesFrom(p.getString("sport_leagues", null));
    }

    /**
     * The leagues "sport_leagues" names. Once the viewer changes anything it holds the whole list after a first
     * line "v2". Before that (never set, or the old value, which only held the leagues followed on top of the
     * always-on football and Formula 1): the defaults with those added, so nothing changes for anyone.
     */
    static java.util.Set<String> leaguesFrom(String kept) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        String[] lines = kept == null ? new String[0] : kept.split("\n");
        boolean whole = lines.length > 0 && LEAGUES_V2.equals(lines[0].trim());
        if (!whole) out.addAll(java.util.Arrays.asList(DEFAULT_LEAGUES));
        for (int i = whole ? 1 : 0; i < lines.length; i++) if (!lines[i].trim().isEmpty()) out.add(lines[i].trim());
        return out;
    }

    /** The value "sport_leagues" keeps for these leagues: the whole list, marked (see leaguesFrom). */
    static String leaguesValue(java.util.Collection<String> on) {
        StringBuilder b = new StringBuilder(LEAGUES_V2);
        for (String l : on) b.append('\n').append(l);
        return b.toString();
    }

    static void followLeague(SharedPreferences p, String path, boolean on) {
        java.util.Set<String> all = leagues(p);
        if (on) all.add(path);
        else all.remove(path);
        p.edit().putString("sport_leagues", leaguesValue(all)).apply();
        boards.clear();
    }

    /** The leagues followed, {path, name}, in FOLLOWABLE's order. */
    static List<String[]> followedLeagues(SharedPreferences p) {
        java.util.Set<String> on = leagues(p);
        List<String[]> out = new ArrayList<>();
        for (String[] l : FOLLOWABLE) if (on.contains(l[0])) out.add(l);
        return out;
    }

    /** The row's title: what it holds ("Soccer, Formula 1 & NBA"). */
    static String bigTitle(SharedPreferences p) {
        return bigTitle(leagues(p));
    }

    static String bigTitle(java.util.Set<String> on) {
        List<String> names = new ArrayList<>();
        boolean soccer = false;
        for (String l : on) soccer |= l.startsWith("soccer/");
        if (soccer) names.add("Soccer");
        for (String[] l : FOLLOWABLE) if (!l[0].startsWith("soccer/") && on.contains(l[0])) names.add(l[1]);
        if (names.isEmpty() || names.size() > 4) return "Leagues you follow";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) sb.append(i == 0 ? "" : i == names.size() - 1 ? " & " : ", ").append(names.get(i));
        return sb.toString();
    }

    /** One scoreboard as last read: {when read (Long), its games (List<Game>)}. */
    private static final Map<String, Object[]> boards = new ConcurrentHashMap<>();
    /** Where each game is on, found once and kept about half an hour: {kept until, channel, app name, app package}. */
    private static final Map<String, Object[]> placeOf = new ConcurrentHashMap<>();

    /**
     * The games on now, still to come today and tomorrow, or finished today in the big leagues, and the current
     * Formula 1 weekend's sessions (see sessionOnRow), each with where to watch it, in the row's order (see order).
     * Network: off the main thread.
     */
    static List<Game> loadBig(Context c) {
        final SharedPreferences p = Profiles.prefs(c);
        // ESPN's days are US Eastern days; the window itself is the stick's today and tomorrow.
        SimpleDateFormat day = fmt("yyyyMMdd", TimeZone.getTimeZone("America/New_York"));
        long now = System.currentTimeMillis(), today = startOfToday(), endTomorrow = daysLater(today, 2);
        List<String[]> asks = new ArrayList<>();
        List<String[]> leagues = new ArrayList<>();
        boolean f1 = false;
        for (String[] l : followedLeagues(p)) {
            if (l[0].equals(F1)) f1 = true;
            else leagues.add(l);
        }
        for (String[] l : leagues)
            // Yesterday's board too: a late kick-off (10:30 PM Eastern) is filed under the day it began, and is
            // still being played, or just over, after midnight Eastern.
            for (int d = -1; d < 2; d++) {
                Calendar et = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
                et.setTimeInMillis(now);
                et.add(Calendar.DAY_OF_MONTH, d);          // a calendar day, also on a 23- or 25-hour day
                asks.add(new String[]{l[0], l[1], BASE + l[0] + "/scoreboard?dates=" + day.format(et.getTime())});
            }
        if (f1) asks.add(new String[]{F1, "Formula 1", BASE + F1 + "/scoreboard"});
        List<java.util.concurrent.Future<List<Game>>> jobs = new ArrayList<>();
        for (final String[] a : asks) jobs.add(NET.submit(() -> board(p, a[0], a[1], a[2])));
        LinkedHashMap<String, Game> all = new LinkedHashMap<>();
        for (java.util.concurrent.Future<List<Game>> j : jobs) {
            try {
                List<Game> got = j.get(25, java.util.concurrent.TimeUnit.SECONDS);
                java.util.Set<String> over = racesOver(got);
                for (Game g : got) {
                    boolean recent = g.done() && g.start >= today - 6 * 3600_000L;
                    if (g.race()) {
                        g.onRow = sessionOnRow(practice(g), g.state, g.start, now, over.contains(g.away.name));
                        // One just finished stays loaded off the row, so its card (if there) gets its Final.
                        if (g.onRow || recent) all.put(g.id, g);
                    } else if (g.playing() || recent || ("pre".equals(g.state) && g.start > now - 3 * 3600_000L && g.start < endTomorrow)) {
                        // On now, still to come (a kick-off up to three hours late still waits), or finished today.
                        all.put(g.id, g);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "board: " + e.getClass().getSimpleName());
            }
        }
        List<Game> a = new ArrayList<>(all.values());
        order(a);
        // Old days' boards and places past their time are let go, so neither grows over weeks.
        for (java.util.Iterator<Object[]> it = boards.values().iterator(); it.hasNext(); ) if (now - (Long) it.next()[0] > 86_400_000L) it.remove();
        for (java.util.Iterator<Object[]> it = placeOf.values().iterator(); it.hasNext(); ) if (now >= (Long) it.next()[0]) it.remove();
        place(c, a, now);
        return a;
    }

    /** The word a provider files a league's channels under ("NBA 04 | ..."), or "" for leagues without such channels. */
    static String leagueWord(String path) {
        if (path == null) return "";
        switch (path) {
            case "basketball/nba": return "NBA";
            case "hockey/nhl": return "NHL";
            case "football/nfl": return "NFL";
            case "baseball/mlb": return "MLB";
            case "basketball/wnba": return "WNBA";
            default: return "";
        }
    }

    /**
     * The provider's channels for a league: names carrying the word on its own ("(NBA 04) | ...", "NBA TV",
     * "US: NBA League Pass 3"), numbered ones in number order, working ones only. Off the main thread.
     */
    static List<Xtream.Item> leagueChannels(Context c, String word) {
        List<Xtream.Item> out = new ArrayList<>();
        java.util.regex.Pattern own = java.util.regex.Pattern.compile("(?i)(^|[^a-z])" + word + "([^a-z]|$)");
        try {
            for (Xtream.Item x : IptvDb.get(c).search(word, Xtream.LIVE, 400))
                if (own.matcher(x.name).find() && leagueRank(x.name, word) >= 0 && !IptvStore.dead(c, x.id)) out.add(x);
        } catch (Exception ignored) {
        }
        // Ranked and numbered once each (a few hundred names), not again at every comparison of the sort.
        final java.util.Map<Xtream.Item, int[]> key = new java.util.IdentityHashMap<>();
        for (Xtream.Item x : out) key.put(x, new int[]{leagueRank(x.name, word), leagueNumber(x.name)});
        Collections.sort(out, (a, b) -> {
            int[] ka = key.get(a), kb = key.get(b);
            if (ka[0] != kb[0]) return Integer.compare(ka[0], kb[0]);
            return ka[1] != kb[1] ? Integer.compare(ka[1], kb[1]) : a.name.compareToIgnoreCase(b.name);
        });
        return out;
    }

    /**
     * Where a league channel goes in the list, or -1 to leave it out. First the provider's live game channels
     * ("NBA Game 4 (Local only during live events)", "NBA League Pass 3"), then the league's own network (NBA TV),
     * then other channels with the word, last the numbered event slots, whose names may be weeks old. A slot
     * dated 2098 is an empty placeholder and a line of ==== is a heading: neither is a channel.
     */
    static int leagueRank(String name, String word) {
        String n = name.toLowerCase(Locale.US);
        if (n.contains("====") || n.contains("2098-")) return -1;
        if (n.matches(".*\\b(game|league pass|pass)\\s*\\d+.*")) return 0;
        if (n.matches(".*\\b" + word.toLowerCase(Locale.US) + "\\s*(tv|network)\\b.*")) return n.matches("^\\s*(us|usa)\\b.*") ? 1 : 2;
        if (WHEN.matcher(name).find() || OTHER_DATE.matcher(name).find()) return 4;
        return 3;
    }

    /** The first number in a channel's name after its league word ("NBA Game 12" is 12), 999 when it has none. */
    private static int leagueNumber(String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:game|pass|\\(?[a-z]{3,4})\\s*(\\d{1,3})").matcher(name);
        return m.find() ? Integer.parseInt(m.group(1)) : 999;
    }

    /**
     * Every copy of a channel in the list: the same network under another name ("ESPN", "US: ESPN HD", "ESPN FHD",
     * "ESPN backup"), not ESPN2 or ESPNU. The chosen one first, then US feeds, then HD before 4K, then other
     * countries' copies; ones known not to work are left out. Off the main thread.
     */
    static List<Xtream.Item> copies(Context c, Xtream.Item of) {
        List<Xtream.Item> out = new ArrayList<>();
        out.add(of);
        String group = bare(of.name);
        if (group.isEmpty()) return out;
        try {
            for (Xtream.Item x : IptvDb.get(c).search(group, Xtream.LIVE, 300))
                if (!x.id.equals(of.id) && group.equals(bare(x.name)) && !IptvStore.dead(c, x.id)) out.add(x);
        } catch (Exception ignored) {
        }
        List<Xtream.Item> rest = new ArrayList<>(out.subList(1, out.size()));
        Collections.sort(rest, (a, b) -> {
            int d = Integer.compare(copyRank(b, group), copyRank(a, group));
            return d != 0 ? d : a.name.compareToIgnoreCase(b.name);
        });
        out.subList(1, out.size()).clear();
        out.addAll(rest);
        return out;
    }

    private static int copyRank(Xtream.Item x, String group) {
        int s = score(x, group);
        return s < 0 ? 0 : s;
    }

    /**
     * Where a game can be watched on the provider's channels, in the order to try them: {heading, channel} pairs.
     * First the channel found for the game and every copy of it ("This game"), then the provider's own channels for
     * the league, where a game with no listing usually is. No channel twice. Off the main thread.
     */
    static List<Object[]> sources(Context c, Game g) {
        List<Object[]> out = new ArrayList<>();
        java.util.Set<String> have = new java.util.HashSet<>();
        try {
            if (g.channel != null) for (Xtream.Item x : copies(c, g.channel)) if (have.add(x.id)) out.add(new Object[]{"This game", x});
            String word = leagueWord(g.path);
            if (!word.isEmpty()) for (Xtream.Item x : leagueChannels(c, word)) if (have.add(x.id)) out.add(new Object[]{word + " channels", x});
        } catch (Throwable t) {
            Log.w(TAG, "sources: " + t.getClass().getSimpleName());
        }
        return out;
    }

    /** The live channels were fetched again: every game's channel is looked for afresh. */
    static void forgetPlaces() {
        placeOf.clear();
    }

    /** Finds where each game not over yet is on (a channel, else an app), kept a while per game (placeOf). */
    private static void place(Context c, List<Game> a, long now) {
        IptvDb db = IptvDb.get(c);
        for (Game g : a) {
            if (g.done()) continue;                         // nothing to watch: no channel looked for
            String key = g.id + "|" + g.on;
            Object[] was = placeOf.get(key);
            if (was != null && now < (Long) was[0]) {
                g.channel = (Xtream.Item) was[1];
                g.app = (String) was[2];
                g.appPkg = (String) was[3];
                continue;
            }
            if (g.race()) whereRace(c, db, g);
            else where(c, db, g);
            // Kept 30 to 40 minutes (spread, so the lookups do not all come again in the same minute); a game with
            // nowhere found is looked at again in three, as the channel list may only have been refreshing.
            boolean found = g.channel != null || !g.app.isEmpty();
            long keep = found ? 30 * 60_000L + (Math.abs(g.id.hashCode()) % 10) * 60_000L : 3 * 60_000L;
            placeOf.put(key, new Object[]{now + keep, g.channel, g.app, g.appPkg});
        }
    }

    /** Each league's own logo as its scoreboard last gave it (ESPN path to address): the badge on a channel's tile. */
    private static final Map<String, String> leagueLogos = new ConcurrentHashMap<>();

    /** The league's logo address ("" until its scoreboard has been read). */
    static String leagueLogo(String path) {
        String l = path == null ? null : leagueLogos.get(path);
        return l == null ? "" : l;
    }

    /** When each board address last failed to load (see board). */
    private static final Map<String, Long> boardFailedAt = new ConcurrentHashMap<>();

    /** One league's scoreboard (one day) or Formula 1's; read again after a minute while a game in it is near or on, else 15. */
    private static List<Game> board(SharedPreferences p, String path, String leagueName, String address) {
        Object[] have = boards.get(address);
        long now = System.currentTimeMillis();
        // A board that just failed (offline, ESPN down) is not asked again for two minutes: with dozens of boards
        // each waiting out its own timeout, every load would otherwise take minutes.
        Long failed = boardFailedAt.get(address);
        if (failed != null && now - failed < 120_000L) {
            if (have == null) return new ArrayList<>();
            @SuppressWarnings("unchecked") List<Game> was = (List<Game>) have[1];
            return was;
        }
        if (have != null) {
            @SuppressWarnings("unchecked") List<Game> was = (List<Game>) have[1];
            boolean busy = false;
            for (Game g : was) busy |= g.playing() || aboutToStart(g, now);
            if (now - (Long) have[0] < (busy ? 60_000L : 15 * 60_000L)) return was;
        }
        try {
            JSONObject root = new JSONObject(Weather.get(address));
            JSONArray ev = root.optJSONArray("events");
            List<Game> out = new ArrayList<>();
            String logo = "";
            JSONArray leagues = root.optJSONArray("leagues");
            JSONArray logos = leagues == null || leagues.length() == 0 ? null : leagues.getJSONObject(0).optJSONArray("logos");
            if (logos != null && logos.length() > 0) logo = logos.getJSONObject(0).optString("href");
            if (!logo.isEmpty()) leagueLogos.put(path, logo);
            for (int i = 0; logos != null && i < logos.length(); i++) {
                JSONObject l = logos.optJSONObject(i);
                if (l != null && String.valueOf(l.optJSONArray("rel")).contains("\"dark\"") && !l.optString("href").isEmpty())
                    darkLogos.put(path, l.optString("href"));
            }
            for (int i = 0; ev != null && i < ev.length(); i++) {
                try {
                    if (path.equals(F1)) out.addAll(sessions(path, leagueName, logo, ev.getJSONObject(i)));
                    else out.add(game(p, path, leagueName, ev.getJSONObject(i)));
                } catch (Exception e) {
                    Log.w(TAG, "event: " + e.getClass().getSimpleName());
                }
            }
            boards.put(address, new Object[]{now, out});
            boardFailedAt.remove(address);
            return out;
        } catch (Exception e) {
            Log.w(TAG, "board failed: " + path + " " + e.getClass().getSimpleName());
            boardFailedAt.put(address, now);
            if (have != null) {
                @SuppressWarnings("unchecked") List<Game> was = (List<Game>) have[1];
                for (Game g : was) markStale(g, (Long) have[0], now);
                return was;
            }
            return new ArrayList<>();
        }
    }

    /** A race weekend's sessions, practice too (which ones reach the row is sessionOnRow's call), each a Game. */
    private static List<Game> sessions(String path, String leagueName, String logo, JSONObject e) throws Exception {
        List<Game> out = new ArrayList<>();
        JSONObject circuit = e.optJSONObject("circuit");
        JSONObject address = circuit == null ? null : circuit.optJSONObject("address");
        String country = address == null ? "" : address.optString("country", ""), city = address == null ? "" : address.optString("city", "");
        String gp = raceName(e.optString("name", ""), country);
        JSONArray cs = e.optJSONArray("competitions");
        for (int i = 0; cs != null && i < cs.length(); i++) {
            JSONObject c = cs.getJSONObject(i);
            JSONObject type = c.optJSONObject("type");
            String abbr = type == null ? "" : type.optString("abbreviation", "");
            String what = sessionName(abbr);
            if (what.isEmpty()) what = practiceName(abbr);
            if (what.isEmpty()) continue;
            Game g = new Game();
            g.id = path + ":" + c.optString("id");
            g.path = path;
            g.leagueName = leagueName;
            g.start = parseTime(c.optString("date", c.optString("startDate")));
            JSONObject st = c.optJSONObject("status");
            JSONObject t = st == null ? null : st.optJSONObject("type");
            if (t != null) {
                g.state = t.optString("state", "pre");
                g.detail = t.optString("shortDetail", "");
                if (t.optBoolean("completed") && "pre".equals(g.state)) g.state = "post";
                markOff(g, t.optString("name"));
            }
            g.away.name = gp;
            g.away.nick = country;
            g.away.abbr = "F1";
            g.away.logo = logo;
            g.home.name = what;
            g.home.nick = city;
            // While it runs, the leader: "Race · Leader K. Antonelli".
            JSONArray drivers = c.optJSONArray("competitors");
            for (int j = 0; g.live() && drivers != null && j < drivers.length(); j++) {
                JSONObject d = drivers.getJSONObject(j);
                JSONObject who = d.optJSONObject("athlete");
                if (d.optInt("order") == 1 && who != null) g.home.name = what + "   ·   Leader " + who.optString("shortName", who.optString("displayName"));
            }
            JSONArray bc = c.optJSONArray("broadcasts");
            for (int j = 0; bc != null && j < bc.length(); j++) {
                JSONArray names = bc.getJSONObject(j).optJSONArray("names");
                for (int k = 0; names != null && k < names.length(); k++) {
                    String n = names.optString(k).trim();
                    if (!n.isEmpty() && !g.on.contains(n)) g.on.add(n);
                }
            }
            out.add(g);
        }
        return out;
    }

    /** ESPN's session codes as words; "" for practice and anything not worth a card. */
    static String sessionName(String abbr) {
        String a = abbr.toLowerCase(Locale.US).trim();
        if (a.isEmpty() || a.startsWith("fp") || a.contains("prac")) return "";
        if (a.equals("race")) return "Race";
        if (a.startsWith("qual")) return "Qualifying";
        if (a.equals("ss") || a.equals("sq") || a.contains("shootout") || (a.contains("sprint") && a.contains("q"))) return "Sprint Qualifying";
        if (a.startsWith("sprint") || a.equals("sr")) return "Sprint";
        return "";
    }

    /** ESPN's practice codes as words: "FP2" is "Practice 2"; "" for anything else. */
    static String practiceName(String abbr) {
        String a = abbr.toLowerCase(Locale.US).trim();
        if (a.matches("fp\\d")) return "Practice " + a.substring(2);
        return a.contains("prac") ? "Practice" : "";
    }

    static boolean practice(Game g) {
        return g.race() && g.home.name.startsWith("Practice");
    }

    /** The Grand Prix (by name) whose race is over: their weekends leave the row. */
    static java.util.Set<String> racesOver(List<Game> sessions) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Game g : sessions) if (g.race() && g.done() && g.home.name.startsWith("Race")) out.add(g.away.name);
        return out;
    }

    /**
     * Whether an F1 session goes on the last row. None once its weekend's race is over. Practice only while on or
     * starting within 24 hours, so a Friday does not flood the row, and gone once over. Qualifying, sprint and race
     * from the week before until the race, a finished one keeping its Final. One past its start but not begun waits
     * three hours, as a late kick-off does.
     */
    static boolean sessionOnRow(boolean practice, String state, long start, long now, boolean raceOver) {
        if (raceOver || "off".equals(state)) return false;
        if ("in".equals(state)) return true;
        if ("post".equals(state)) return !practice;
        return start > now - 3 * 3600_000L && start - now <= (practice ? 24 * 3600_000L : 7 * 86_400_000L);
    }

    /**
     * The last row's order: on now first, then still to come by start, then today's finished games. A Formula 1
     * weekend stays together in session order, placed by its best session (the live one, else the next to start).
     */
    static void order(List<Game> games) {
        final Map<String, long[]> weekend = new java.util.HashMap<>();      // Grand Prix -> {rank, time}
        for (Game g : games) {
            if (!g.race() || !g.onRow) continue;
            long[] was = weekend.get(g.away.name), mine = {rank(g), sortTime(g)};
            if (was == null || mine[0] < was[0] || (mine[0] == was[0] && mine[1] < was[1])) weekend.put(g.away.name, mine);
        }
        Collections.sort(games, (x, y) -> {
            long[] a = key(x, weekend), b = key(y, weekend);
            if (a[0] != b[0]) return Long.compare(a[0], b[0]);
            if (a[1] != b[1]) return Long.compare(a[1], b[1]);
            int group = group(x).compareTo(group(y));
            return group != 0 ? group : Long.compare(sortTime(x), sortTime(y));
        });
    }

    private static long rank(Game g) {
        return g.playing() ? 0 : g.done() ? 2 : 1;
    }

    private static long[] key(Game g, Map<String, long[]> weekend) {
        long[] w = g.race() ? weekend.get(g.away.name) : null;
        return w != null ? w : new long[]{rank(g), sortTime(g)};
    }

    /** When a game sorts: its start; one whose time is not set yet after that day's other games. */
    static long sortTime(Game g) {
        return g.timeTbd ? g.start + 86_400_000L - 1 : g.start;
    }

    private static String group(Game g) {
        return g.race() ? "F1|" + g.away.name : g.id;
    }

    private static final String[] SPONSORS = {"formula 1", "qatar airways", "etihad airways", "gulf air", "aramco", "heineken silver", "heineken",
            "crypto.com", "lenovo", "msc cruises", "pirelli", "aws", "stc", "louis vuitton", "rolex", "singapore airlines", "moët & chandon",
            "moet & chandon", "tag heuer"};

    /**
     * A Grand Prix without its sponsors: "Qatar Airways Qatar Grand Prix" is "Qatar Grand Prix", "Formula 1 Grand Prix
     * de Monaco" is "Monaco Grand Prix".
     */
    static String raceName(String name, String country) {
        String n = name.trim();
        if (!country.isEmpty()) {
            int at = n.toLowerCase(Locale.US).lastIndexOf(country.toLowerCase(Locale.US));
            if (at >= 0) {
                String from = n.substring(at).trim();
                if (from.toLowerCase(Locale.US).contains("grand prix")) return from;
                if (n.toLowerCase(Locale.US).contains("grand prix")) return from + " Grand Prix";
            }
        }
        boolean cut = true;
        while (cut) {
            cut = false;
            for (String s : SPONSORS) {
                if (n.toLowerCase(Locale.US).startsWith(s + " ") && !n.toLowerCase(Locale.US).startsWith(s + " grand prix")) {
                    n = n.substring(s.length()).trim();
                    cut = true;
                }
            }
        }
        return n.isEmpty() ? name : n;
    }

    /** The IPTV channels that carry Formula 1, best first, as their plain names start. */
    private static final String[] F1_CHANNELS = {"sky sports f1", "sky f1", "f1 tv", "dazn f1", "f1"};

    /** A Formula 1 session: a channel made for it, else an F1 channel, else the streaming app (Apple TV in the US). */
    private static void whereRace(Context c, IptvDb db, Game g) {
        forget(g);
        for (String on : g.on) {
            String low = on.toLowerCase(Locale.US);
            for (String[] a : APPS)
                if (low.startsWith(a[0]) && g.app.isEmpty()) {
                    g.app = a[1];
                    g.appPkg = a[2];
                }
        }
        Xtream.Item ev = raceEventChannel(c, db, g);
        if (ev != null) {
            g.channel = ev;
            Log.i(TAG, g.away.name + " " + g.home.name + " -> " + ev.name);
            return;
        }
        int best = -1;
        for (int i = 0; i < F1_CHANNELS.length && best < 0; i++) {
            List<Xtream.Item> found;
            try {
                found = db.search(F1_CHANNELS[i], Xtream.LIVE, 60);
            } catch (Exception e) {
                continue;
            }
            for (Xtream.Item x : found) {
                int s = raceScore(x, F1_CHANNELS[i]);
                if (s > best && !IptvStore.dead(c, x.id)) {
                    best = s;
                    g.channel = x;
                }
            }
        }
        Log.i(TAG, g.away.name + " " + g.home.name + " " + g.on + " -> " + (g.channel != null ? g.channel.name : !g.app.isEmpty() ? "app " + g.app : "nothing"));
    }

    /** How well a channel's name fits an F1 channel's: the name itself best; "Sky Sports F1 UK" next; -1 if not it. */
    static int raceScore(Xtream.Item x, String alias) {
        if (WHEN.matcher(x.name).find()) return -1;            // a channel for one session ("F1 | Qatar FP1 (2026-11-27 08:30)")
        String b = bare(x.name);
        int s;
        if (b.equals(alias)) s = 100;
        else if (b.startsWith(alias + " ") && !b.substring(alias.length()).matches(".*\\b(replay|highlights|onboard|kids|vod)\\b.*")) s = 70;
        else return -1;
        if (x.q == 2 || x.q == 1) s += 2;
        if (x.q == 3) s -= 3;
        return s;
    }

    /**
     * A channel made for this session ("F1 | Qatar Grand Prix - Race (2026-11-29 11:00)"): naming the Grand Prix's
     * country or city and dated within a day and a half; one naming the session before one that does not.
     */
    private static Xtream.Item raceEventChannel(Context c, IptvDb db, Game g) {
        List<String> place = new ArrayList<>();
        for (String s : new String[]{g.away.nick, g.home.nick, g.away.name.replaceAll("(?i)\\s*grand prix\\s*", " ")}) {
            String w = s.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
            if (w.length() >= 3 && !place.contains(w)) place.add(w);
        }
        if (place.isEmpty()) return null;
        String session = g.home.name.toLowerCase(Locale.US);
        session = session.startsWith("practice") ? "practice" : session.contains("sprint") ? (session.contains("qualifying") ? "sprint q" : "sprint")
                : session.startsWith("qual") ? "qualifying" : "race";
        SimpleDateFormat f = fmt("yyyy-MM-dd HH:mm", TimeZone.getTimeZone("America/New_York"));
        Xtream.Item best = null;
        int bestScore = -1;
        for (String word : new String[]{"grand prix", "formula 1", "f1"}) {
            List<Xtream.Item> found;
            try {
                found = db.search(word, Xtream.LIVE, 120);
            } catch (Exception e) {
                continue;
            }
            for (Xtream.Item x : found) {
                String n = " " + x.name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ") + " ";
                if (!hasAny(n, place) || namesOtherSession(n, session)) continue;
                java.util.regex.Matcher m = WHEN.matcher(x.name);
                if (!m.find()) continue;
                try {
                    long t = f.parse(m.group(1) + " " + m.group(2)).getTime();
                    if (Math.abs(t - g.start) >= 36 * 3600_000L || IptvStore.dead(c, x.id)) continue;
                    int s = (n.contains(" " + session) ? 10 : 0) - (int) (Math.abs(t - g.start) / 3600_000L);
                    if (s > bestScore) {
                        bestScore = s;
                        best = x;
                    }
                } catch (Exception ignored) {
                }
            }
            if (best != null) break;
        }
        return best;
    }

    /**
     * Whether a channel's name (padded, plain words) is for another session of the weekend: the Race card never takes
     * the qualifying channel, and a practice card takes only a practice channel. `session` is "race", "qualifying",
     * "sprint", "sprint q" or "practice".
     */
    static boolean namesOtherSession(String padded, String session) {
        boolean practice = padded.matches(".* (fp1|fp2|fp3|practice|p1|p2|p3) .*");
        boolean sprint = padded.contains(" sprint ");
        boolean qual = padded.contains(" qualifying ") || padded.contains(" quali ") || padded.contains(" shootout ");
        if (session.equals("practice")) return !practice;
        if (practice) return true;
        switch (session) {
            case "race": return sprint || qual;
            case "qualifying": return sprint || !qual;
            case "sprint": return !sprint || qual;
            default: return !sprint || !qual;     // sprint qualifying
        }
    }

    /** Midnight `days` days after the midnight `dayStart`, on the stick's calendar: a clock-change day is 23 or 25 hours. */
    static long daysLater(long dayStart, int days) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(dayStart);
        k.add(Calendar.DAY_OF_MONTH, days);
        return k.getTimeInMillis();
    }

    private static long startOfToday() {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0);
        k.set(Calendar.MINUTE, 0);
        k.set(Calendar.SECOND, 0);
        k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    // ---- where to watch -----------------------------------------------------------------------------

    /** Streaming services: {what ESPN calls it (lower case, start of the name), the name to show, the Fire TV app}. */
    private static final String[][] APPS = {
            {"prime video", "Prime Video", "com.amazon.avod"},
            {"amazon prime", "Prime Video", "com.amazon.avod"},
            {"netflix", "Netflix", "com.netflix.ninja"},
            {"peacock", "Peacock", "com.peacocktv.peacockandroid"},
            {"paramount+", "Paramount+", "com.cbs.ott"},
            {"espn+", "ESPN", "com.espn.gtv"},
            {"secn+", "ESPN", "com.espn.gtv"},
            {"accnx", "ESPN", "com.espn.gtv"},
            {"espn unlimited", "ESPN", "com.espn.gtv"},
            {"espn app", "ESPN", "com.espn.gtv"},
            {"apple tv", "Apple TV", "com.apple.atve.amazon.appletv"},
            {"mls season pass", "Apple TV", "com.apple.atve.amazon.appletv"},
            {"disney+", "Disney+", "com.disney.disneyplus"},
            {"hulu", "Hulu", "com.hulu.plus"},
            {"youtube tv", "YouTube TV", "com.google.android.youtube.tvunplugged"},
            {"youtube", "YouTube", "com.amazon.firetv.youtube"},
            {"dazn", "DAZN", "com.dazn"},
            {"hbo max", "HBO Max", "com.wbd.stream"},
            {"max", "HBO Max", "com.wbd.stream"},
            {"fox one", "Fox One", "com.foxone.android"},
            {"fubo", "Fubo", "com.fubo.firetv.screen"},
            {"nba league pass", "NBA", "com.nba.game"},
            {"nfl+", "NFL", "com.gotv.nflgamecenter.us.lite"},
            {"victory+", "Victory+", ""},
    };

    /** The names a broadcaster goes by in IPTV lists, for the ones ESPN writes differently. */
    private static String[] aliases(String on) {
        String n = on.toLowerCase(Locale.US).trim();
        switch (n) {
            case "usa net": case "usa network": return new String[]{"usa network", "usa"};
            case "fox": return new String[]{"fox"};
            case "fs1": return new String[]{"fs1", "fox sports 1"};
            case "fs2": return new String[]{"fs2", "fox sports 2"};
            case "cbssn": return new String[]{"cbs sports network", "cbssn", "cbs sports"};
            case "secn": case "sec network": return new String[]{"sec network", "secn"};
            case "accn": case "acc network": return new String[]{"acc network", "accn"};
            case "btn": case "big ten network": return new String[]{"big ten network", "btn"};
            case "nfl net": case "nfl network": return new String[]{"nfl network"};
            case "nba tv": return new String[]{"nba tv"};
            case "espn2": return new String[]{"espn 2", "espn2"};
            case "espnu": return new String[]{"espnu", "espn u"};
            case "espnews": return new String[]{"espnews", "espn news"};
            case "trutv": return new String[]{"trutv", "tru tv"};
            case "universo": return new String[]{"universo"};
            case "telemundo": case "tele": return new String[]{"telemundo"};
            case "bein sports": case "bein sports usa": return new String[]{"bein sports", "bein sports usa"};
            case "tudn": return new String[]{"tudn"};
            case "unimas": case "unimás": return new String[]{"unimas"};
            case "tnt": return new String[]{"tnt", "tnt usa"};
            case "sn": case "sportsnet": case "sn1": case "sn now": return new String[]{"sportsnet one", "sportsnet ontario", "sportsnet", "sportsnet 360", "sportsnet east", "sportsnet west", "sportsnet pacific"};
            case "sn360": return new String[]{"sportsnet 360"};
            case "tsn": return new String[]{"tsn1", "tsn 1", "tsn4", "tsn 4", "tsn5", "tsn 5", "tsn2", "tsn 2", "tsn3", "tsn 3", "tsn"};
            case "tva sports": return new String[]{"tva sports"};
            case "rds": return new String[]{"rds"};
            case "schn": case "space city home network": return new String[]{"space city home network", "space city"};
            case "nhl network": return new String[]{"nhl network"};
            case "mlb network": return new String[]{"mlb network"};
            default: return new String[]{n};
        }
    }

    /**
     * Lower case without accents: "Atlético" is "atletico". The names are then cut to a-z and digits, which used to
     * split an accented letter off ("atl tico"), so ESPN's "Atlético Madrid" never matched a channel's "Atletico".
     */
    static String fold(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.US);
    }

    /** A channel's name without country tags and quality marks: "US: ESPN HD" is "espn". */
    static String bare(String name) {
        String s = fold(name);
        s = s.replaceAll("[\\[(|]?\\s*\\b(us|usa|en|eng)\\b\\s*[\\])|:]+", " ");      // "US:", "(US)", "USA |"
        s = s.replaceAll("^\\s*(us|usa)\\s*[-:|]\\s*", " ");
        s = s.replaceAll("[- ]e$", "");                                              // "ABC-E": the east coast feed
        s = s.replaceAll("\\b(fhd|uhd|hd|sd|4k|hevc|h265|raw|east|eastern|feed|backup|vip|\\+?1080p?|720p?|50fps|60fps)\\b", " ");
        s = s.replaceAll("[ᴴᴰᵁᴴᴰᶠ⁶⁰ᶠᵖˢ★◉•]", " ");
        s = s.replaceAll("[^a-z0-9+& ]", " ").replaceAll("\\s+", " ").trim();
        return s;
    }

    /**
     * Clears where a game was found before it is looked for again: a game object read once (a board kept a while)
     * would otherwise keep a channel since forgotten (forgetPlaces) or gone dead, and "Watch on" would point at it.
     */
    private static void forget(Game g) {
        g.channel = null;
        g.app = "";
        g.appPkg = "";
    }

    /** Finds where to watch a game: the best matching IPTV channel, else the streaming app. */
    private static void where(Context c, IptvDb db, Game g) {
        forget(g);
        int best = -1;
        for (String on : g.on) {
            String low = on.toLowerCase(Locale.US);
            boolean streaming = false;
            for (String[] a : APPS) {
                if (low.startsWith(a[0]) && !(a[0].equals("max") && !low.equals("max"))) {
                    if (g.app.isEmpty()) {
                        g.app = a[1];
                        g.appPkg = a[2];
                    }
                    streaming = true;
                    break;
                }
            }
            if (streaming) continue;
            for (String alias : aliases(on)) {
                List<Xtream.Item> found;
                try {
                    found = db.search(alias, Xtream.LIVE, 60);
                } catch (Exception e) {
                    continue;
                }
                for (Xtream.Item x : found) {
                    int s = score(x, alias);
                    if (s > best && !IptvStore.dead(c, x.id)) {
                        best = s;
                        g.channel = x;
                    }
                }
                if (best >= 100) break;
            }
        }
        // A channel made for this very game, naming both teams, beats the network's: a local affiliate or a national
        // feed of a network whose games are regional (NFL on FOX and CBS) often shows another game. One that names a
        // team only by its city or nickname is taken only when nothing better was found.
        Xtream.Item ev = eventChannel(c, db, g);
        if (ev != null && (g.channel == null || !g.app.isEmpty() || fits(ev.name, g.away, g.home) == 2)) g.channel = ev;
        if (g.channel != null) Log.i(TAG, g.away.abbr + "@" + g.home.abbr + " " + g.on + " -> " + g.channel.name);
        else if (!g.app.isEmpty()) Log.i(TAG, g.away.abbr + "@" + g.home.abbr + " " + g.on + " -> app " + g.app);
        else {
            Log.i(TAG, g.away.abbr + "@" + g.home.abbr + " " + g.on + " -> nothing");
            // What the channel list does have for these teams, so a miss can be put right (channel names only).
            try {
                StringBuilder seen = new StringBuilder();
                for (String w : new String[]{g.home.nick, g.away.nick}) {
                    if (w == null || w.isEmpty()) continue;
                    for (Xtream.Item x : db.search(w, Xtream.LIVE, 6)) seen.append(x.name).append(" | ");
                }
                if (seen.length() > 0) Log.i(TAG, "  nearby: " + seen);
            } catch (Exception ignored) {
            }
        }
    }

    /** A date in a channel's name written some other way than WHEN: "Oct 24", "Nov. 3", "11.15", "12/01". */
    static final java.util.regex.Pattern OTHER_DATE = java.util.regex.Pattern.compile(
            "(?i)\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?\\s+\\d{1,2}\\b|\\b\\d{1,2}[./]\\d{1,2}\\b");

    private static final java.util.regex.Pattern WHEN = java.util.regex.Pattern.compile("(20\\d\\d-\\d\\d-\\d\\d)[ T](\\d\\d:\\d\\d)");

    /**
     * Many IPTV lists carry a channel for each game ("NBA 02 | Nuggets vs Jazz (2026-10-04 19:00)"): one naming both
     * teams, dated within a day and a half of the game, if there is one.
     */
    private static Xtream.Item eventChannel(Context c, IptvDb db, Game g) {
        List<String> a = names(g.away), h = names(g.home);
        if (a.isEmpty() || h.isEmpty()) return null;
        Xtream.Item exact = null, loose = null;      // loose: one that matched a team only by its city or nickname
        Xtream.Item undated = null;
        long exactOff = Long.MAX_VALUE, looseOff = Long.MAX_VALUE;
        SimpleDateFormat f = fmt("yyyy-MM-dd HH:mm", TimeZone.getTimeZone("America/New_York"));
        for (String word : new String[]{h.get(0), a.get(0)}) {
            List<Xtream.Item> found;
            try {
                found = db.search(word, Xtream.LIVE, 80);
            } catch (Exception e) {
                continue;
            }
            for (Xtream.Item x : found) {
                int fit = fits(x.name, g.away, g.home);
                if (fit == 0) continue;
                java.util.regex.Matcher m = WHEN.matcher(x.name);
                if (!m.find()) {
                    // Some lists name the game but give no date ("NBA 04: Raptors vs Rockets"): taken only when it
                    // names both teams, and only if no dated channel for the game turns up.
                    // A date written another way ("@ Oct 24 7:00 PM", "(11.15 9:00 AM ET)") may be an old game's: not taken.
                    if (fit == 2 && undated == null && !OTHER_DATE.matcher(x.name).find() && !IptvStore.dead(c, x.id)) undated = x;
                    continue;
                }
                try {
                    long t = f.parse(m.group(1) + " " + m.group(2)).getTime();
                    if (!eventNear(fit, t - g.start) || IptvStore.dead(c, x.id)) continue;
                    // The one dated nearest the start: in a series against the same team (NHL, MLB) a provider
                    // can still list yesterday's game.
                    long off = Math.abs(t - g.start);
                    if (fit == 2 && off < exactOff) {
                        exact = x;
                        exactOff = off;
                    } else if (fit == 1 && off < looseOff) {
                        loose = x;
                        looseOff = off;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return exact != null ? exact : loose != null ? loose : undated;
    }

    /**
     * Whether a game channel dated `fromStartMs` off the game's start can be this game's: within a day and a half
     * when it names both teams, within three hours when one only by city or nickname, since New York or Los Angeles
     * often has another team playing that week (Islanders and Rangers, Clippers and Lakers).
     */
    static boolean eventNear(int fit, long fromStartMs) {
        return Math.abs(fromStartMs) < (fit == 2 ? 36 : 3) * 3600_000L;
    }

    /**
     * How well a channel's name names both teams: 2 when each by its own name, 1 when one only by its city or
     * nickname (which another team can share: "New York", "Eagles"), 0 when not both.
     */
    static int fits(String channel, Team away, Team home) {
        String n = " " + fold(channel).replaceAll("[^a-z0-9&]+", " ") + " ";
        int a = hasAny(n, words(away.nick, away.name, away.full)) ? 2 : hasAny(n, names(away)) ? 1 : 0;
        int h = hasAny(n, words(home.nick, home.name, home.full)) ? 2 : hasAny(n, names(home)) ? 1 : 0;
        return Math.min(a, h);
    }

    /** The words a team goes by in a channel's name: "jazz", "utah"; "vanderbilt", "commodores"; own names first. */
    static List<String> names(Team t) {
        return words(t.nick, t.name, t.full, t.place, t.also);
    }

    private static List<String> words(String... names) {
        List<String> out = new ArrayList<>();
        for (String s : names) {
            String w = fold(s).replaceAll("[^a-z0-9& ]+", " ").replaceAll("\\s+", " ").trim();
            if (w.length() >= 3 && !out.contains(w)) out.add(w);
        }
        return out;
    }

    private static boolean hasAny(String padded, List<String> words) {
        for (String w : words) if (padded.contains(" " + w + " ")) return true;
        return false;
    }

    /** How well a channel's name matches a broadcaster: the name itself best, an affiliate ("ABC 7 New York") next; -1 if not it. */
    /**
     * A local station's call sign after its network's name ("FOX WNYW New York", "NBC KNBC"): four letters starting
     * with W or K. Any four letters used to pass, so "FOX News Channel" and "NBC News NOW" counted as local FOX and
     * NBC stations and a game could open the news.
     */
    static final String CALL_SIGN = "(?!kids\\b)[wk][a-z]{3}\\b.*";

    private static int score(Xtream.Item x, String alias) {
        String b = bare(x.name);
        String raw = x.name.toLowerCase(Locale.US);
        boolean us = raw.matches("(?s).*\\b(us|usa)\\b.*");
        boolean elsewhere = raw.matches("(?s).*\\b(uk|ca|mx|au|nz|ar|br|es|latino|latam|deportes|español|espanol|africa|india|in|caribbean|asia)\\b.*");
        int s;
        if (b.equals(alias)) s = 100;
        else if (b.startsWith(alias + " ") && b.substring(alias.length() + 1).matches("\\d+.*|\\(.*|" + CALL_SIGN + "|(new york|los angeles|chicago|nashville|boston|philadelphia|washington|atlanta|dallas|miami).*"))
            s = 70;                                            // a network's local station
        else return -1;
        if (us) s += 10;
        if (elsewhere) s -= 40;
        if (x.q == 2 || x.q == 1) s += 2;
        if (x.q == 3) s -= 3;                                  // an HD channel before its 4K copy, which is often a part-time feed
        return s;
    }

    /**
     * OK on a game, the same from every screen: its channel with every copy of it behind (Up and Down in the
     * player), else the provider's own channels for the league, else the streaming app when it is on the stick;
     * otherwise `say` is told where the game is. Never leaves for the Appstore.
     * A game with no channel of its own whose app is on the stick opens the app first: the league's channels are
     * only a guess, the app is where the game is.
     */
    static void watch(final android.app.Activity a, final Game g, final java.util.function.Consumer<String> say) {
        watch(a, g, say, null);
    }

    /** True from OK on a game until its lookup has answered: a second OK meanwhile must not start a second player. */
    private static volatile boolean watching;

    /** As above; `started` runs (on the main thread) only when the player or the app really starts, not for a notice. */
    static void watch(final android.app.Activity a, final Game g, final java.util.function.Consumer<String> say,
                      final Runnable started) {
        watch(a, g, say, started, false);
    }

    /** As above; `channelsFirst` when the viewer chose "Try <league> channels": no app is opened before them. */
    static void watch(final android.app.Activity a, final Game g, final java.util.function.Consumer<String> say,
                      final Runnable started, final boolean channelsFirst) {
        if (g == null || watching) return;
        watching = true;
        final String word = leagueWord(g.path);
        final Context app = a.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        Ui.quick(() -> {
            final List<Xtream.Item> all = new ArrayList<>();
            boolean leagueOnly = false;
            try {
                if (g.channel != null) all.addAll(copies(app, g.channel));
                if (all.size() < 2 && !word.isEmpty()) {
                    leagueOnly = true;
                    for (Xtream.Item x : leagueChannels(app, word)) if (g.channel == null || !x.id.equals(g.channel.id)) all.add(x);
                }
            } catch (Throwable t) {
                Log.w(TAG, "watch: " + t.getClass().getSimpleName());
            }
            final boolean league = leagueOnly;
            main.post(() -> {
                watching = false;
                // A lookup that answers after the viewer left this screen (Home, another app) starts nothing.
                if (a.isFinishing() || a.isDestroyed() || !a.hasWindowFocus()) return;
                if (!channelsFirst && g.channel == null && appInstalled(a, g) && openApp(a, g)) {
                    if (started != null) started.run();
                    return;
                }
                if (!all.isEmpty()) {
                    List<IptvPlayer.Entry> queue = new ArrayList<>();
                    for (Xtream.Item x : all) queue.add(IptvPlayer.Entry.live(a, x));
                    String hint = all.size() < 2 ? null : g.channel == null
                            ? all.size() + " " + word + " channels: Up/Down to look, OK for the list"
                            : league ? (all.size() - 1) + " more " + word + " channels: Up/Down to look, OK for the list"
                            : all.size() + " copies of " + g.channel.name + ": Up/Down to switch, OK for the list";
                    if (started != null) started.run();
                    IptvPlayer.start(a, queue, 0, hint);
                    // Up/Down then moves between live games (Settings: "Flip between live games").
                    if (g.channel != null && g.playing() && !Profiles.kid(a) && Extras.on(Profiles.prefs(a), "x_flip"))
                        IptvPlayer.games(liveRing(app, g), g.id);
                    return;
                }
                if (!g.app.isEmpty() && openApp(a, g)) {
                    if (started != null) started.run();
                    return;
                }
                say.accept(!g.app.isEmpty() ? "This game is on " + g.app + ", and that app is not on this TV"
                        : g.on.isEmpty() ? "No TV listing for this game yet"
                        : "None of your channels shows this game (on " + android.text.TextUtils.join(", ", g.on) + ")");
            });
        });
    }

    /**
     * The live games the player's Up/Down moves between, once started from `current`: games on now with a channel
     * already matched (by name, from the scoreboards read lately: no network), followed teams first, then followed
     * leagues, then by start time. `current` is always in it. One game per id.
     */
    static List<Game> ring(List<Game> seen, Game current, java.util.Set<String> leagues) {
        LinkedHashMap<String, Game> by = new LinkedHashMap<>();
        if (current != null && current.channel != null) by.put(current.id, current);
        for (Game g : seen) {
            if (g == null || g.race() || !g.playing() || g.channel == null || by.containsKey(g.id)) continue;
            by.put(g.id, g);
        }
        List<Game> out = new ArrayList<>(by.values());
        java.util.Collections.sort(out, (a, b) -> {
            int fa = a.away.fav || a.home.fav ? 0 : 1, fb = b.away.fav || b.home.fav ? 0 : 1;
            if (fa != fb) return fa - fb;
            int la = leagues.contains(a.path) ? 0 : 1, lb = leagues.contains(b.path) ? 0 : 1;
            if (la != lb) return la - lb;
            if (a.start != b.start) return Long.compare(a.start, b.start);
            return a.id.compareTo(b.id);
        });
        return out;
    }

    /** ring() over every game read lately (scoreboards and followed teams' own games). */
    @SuppressWarnings("unchecked")
    static List<Game> liveRing(Context c, Game current) {
        List<Game> seen = new ArrayList<>(todayOf.values());
        for (Object[] b : boards.values()) if (b != null && b.length > 1 && b[1] instanceof List) seen.addAll((List<Game>) b[1]);
        java.util.Set<String> leagues = new java.util.HashSet<>();
        for (String[] l : followedLeagues(Profiles.prefs(c))) leagues.add(l[0]);
        return ring(seen, current, leagues);
    }

    /** "Kings at Heat": a game in the player's flash. */
    static String gameName(Game g) {
        String a = !g.away.nick.isEmpty() ? g.away.nick : g.away.name, h = !g.home.nick.isEmpty() ? g.home.nick : g.home.name;
        return a + " at " + h;
    }

    /** How a game's streaming app is opened, or null when the game has no app or the app is not on the stick. */
    private static Intent appIntent(Context c, Game g) {
        if (g == null || g.app.isEmpty()) return null;
        android.content.pm.PackageManager pm = c.getPackageManager();
        Intent go = g.appPkg.isEmpty() ? null : pm.getLeanbackLaunchIntentForPackage(g.appPkg);
        if (go == null && !g.appPkg.isEmpty()) go = pm.getLaunchIntentForPackage(g.appPkg);
        // Prime Video on a Fire TV is part of the system and has no launch intent of its own: its link opens it.
        if (go == null && "com.amazon.avod".equals(g.appPkg))
            go = new Intent(Intent.ACTION_VIEW, Uri.parse("https://app.primevideo.com/"));
        return go;
    }

    /** Whether the streaming app that shows a game is on the stick (so OK opens it, and the button can say so). */
    static boolean appInstalled(Context c, Game g) {
        return appIntent(c, g) != null;
    }

    /** Opens the streaming app that shows a game, when it is on the stick. */
    static boolean openApp(android.app.Activity a, Game g) {
        Intent go = appIntent(a, g);
        // An app that is not on the stick is not opened at all. Its Appstore search used to be: Amazon answers that
        // link by showing its own Home, which looked like this app had crashed. The caller says where the game is.
        if (go == null) return false;
        try {
            a.startActivity(go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            Log.w(TAG, "could not open " + g.app + ": " + e.getClass().getSimpleName());
            return false;
        }
    }

    // ---- the Sports page: every game by its league, and one game's play-by-play -------------------------

    /**
     * League logos at the fixed addresses ESPN keeps them, in their version for a dark background: the Premier
     * League's and La Liga's own are dark purple and red-on-black, and did not show on the Sports page.
     */
    private static final String[][] LEAGUE_LOGOS = {
            {"basketball/nba", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/nba.png"},
            {"basketball/wnba", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/wnba.png"},
            {"football/nfl", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/nfl.png"},
            {"baseball/mlb", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/mlb.png"},
            {"hockey/nhl", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/nhl.png"},
            {"racing/f1", "https://a.espncdn.com/i/teamlogos/leagues/500-dark/f1.png"},
            {"football/college-football", "https://a.espncdn.com/redesign/assets/img/icons/NCAASports_Football.png"},
            {"basketball/mens-college-basketball", "https://a.espncdn.com/redesign/assets/img/icons/NCAASports_MensBasketball.png"},
            {"basketball/womens-college-basketball", "https://a.espncdn.com/redesign/assets/img/icons/NCAASports_WomensBasketball.png"},
            {"soccer/eng.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/23.png"},
            {"soccer/esp.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/15.png"},
            {"soccer/ita.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/12.png"},
            {"soccer/ger.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/10.png"},
            {"soccer/fra.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/9.png"},
            {"soccer/uefa.champions", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2.png"},
            {"soccer/uefa.europa", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2310.png"},
            {"soccer/uefa.europa.conf", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/20296.png"},
            {"soccer/usa.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/19.png"},
            {"soccer/eng.fa", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/40.png"},
            {"soccer/eng.league_cup", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/41.png"},
            {"soccer/ned.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/11.png"},
            {"soccer/por.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/14.png"},
            {"soccer/sco.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/45.png"},
            {"soccer/ind.1", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2334.png"},
            {"soccer/fifa.world", "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/4.png"},
    };

    /** Each league's logo for a dark background, as its scoreboard last gave it. */
    private static final Map<String, String> darkLogos = new ConcurrentHashMap<>();

    /**
     * The league's logo for a dark background: the one its scoreboard gave, else the fixed address ESPN keeps it
     * at, else its ordinary logo; "" if none is known.
     */
    static String pageLogo(String path) {
        String l = path == null ? null : darkLogos.get(path);
        if (l != null && !l.isEmpty()) return l;
        for (String[] x : LEAGUE_LOGOS) if (x[0].equals(path)) return x[1];
        return leagueLogo(path);
    }

    /** A league's logo address for showing beside its name on a dark page (the teams page): see pageLogo. */
    static String leagueLogoUrl(String path) {
        return pageLogo(path);
    }

    /**
     * Everything the Sports page shows: the big leagues' games, Formula 1 and the leagues followed whole (loadBig),
     * with the followed teams' games added (load), each once. Network: off the main thread.
     */
    static List<Game> loadPage(Context c) {
        LinkedHashMap<String, Game> all = new LinkedHashMap<>();
        // The same match can come from a team's own league path and from a big league's board (a club cup game, filed
        // under another league name): it is one game, and the big board's copy (with its league and place) wins.
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Game g : loadBig(c)) {
            if (g.onRow || g.playing()) {
                all.put(g.id, g);
                seen.add(eventNumber(g.id));
            }
        }
        for (Game g : load(c)) if (!all.containsKey(g.id) && !seen.contains(eventNumber(g.id))) all.put(g.id, g);
        return new ArrayList<>(all.values());
    }

    /** The match's own number: the part of a game's id after the league path ("eng.1:401234" gives "401234"). */
    static String eventNumber(String id) {
        return id == null ? "" : id.substring(id.lastIndexOf(':') + 1);
    }

    /** Where a game sits in its league's row: on now, then still to come, then finished. */
    private static int pageRank(Game g) {
        return g.playing() ? 0 : g.done() || "off".equals(g.state) ? 2 : 1;
    }

    /**
     * The games grouped by league, for the Sports page: each {league name, ESPN path, logo address, List<Game>}.
     * A league with a game on now comes first, then the one whose next game is soonest, and leagues with only
     * finished games last. Inside a league: on now, then still to come by start, then finished (latest first).
     */
    static List<Object[]> byLeague(List<Game> games) {
        LinkedHashMap<String, List<Game>> groups = new LinkedHashMap<>();
        for (Game g : games) {
            List<Game> l = groups.get(g.path);
            if (l == null) groups.put(g.path, l = new ArrayList<>());
            l.add(g);
        }
        List<Object[]> out = new ArrayList<>();
        for (Map.Entry<String, List<Game>> e : groups.entrySet()) {
            List<Game> l = e.getValue();
            Collections.sort(l, (x, y) -> {
                int a = pageRank(x), b = pageRank(y);
                if (a != b) return a - b;
                return a == 2 ? Long.compare(y.start, x.start) : Long.compare(sortTime(x), sortTime(y));
            });
            out.add(new Object[]{l.get(0).leagueName, e.getKey(), pageLogo(e.getKey()), l});
        }
        Collections.sort(out, (x, y) -> {
            long[] a = leagueKey(x), b = leagueKey(y);
            return a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]);
        });
        return out;
    }

    /** {rank of its best game, that game's time} for a league's group, as byLeague orders them. */
    private static long[] leagueKey(Object[] league) {
        @SuppressWarnings("unchecked") List<Game> l = (List<Game>) league[3];
        Game best = l.get(0);                      // sorted already: its best game is first
        int r = pageRank(best);
        return new long[]{r, r == 2 ? -best.start : sortTime(best)};
    }

    /** ESPN's own id of a game ("401910061"), without the league path the app puts before it. */
    static String eventId(Game g) {
        int at = g.id.lastIndexOf(':');
        return at < 0 ? g.id : g.id.substring(at + 1);
    }

    // ---- a league's own page: its week of games, stories, clubs and table; a team's page -----------------

    /** One of a league's stories from ESPN: a headline, a line about it, a picture. */
    static final class Story {
        String headline = "", summary = "", image = "", type = "", byline = "";
        long published;
        /** The ESPN ids of the teams it is about. */
        final List<String> teamIds = new ArrayList<>();

        /** A clip rather than an article. */
        boolean video() {
            return "Media".equals(type);
        }
    }

    /** A club or team of a league, with its colours and crest. */
    static final class Club {
        String path = "", league = "", id = "", name = "", shortName = "", abbr = "", logo = "", color = "", alt = "";

        /** As the teams followed keep it: {path, id, name, league}. */
        String[] followed() {
            return new String[]{path, id, shortName.isEmpty() ? name : shortName, league};
        }
    }

    /** One standings table (a league's, or a conference's): its rows best first, and the columns shown. */
    static final class Table {
        String name = "";
        final List<String> heads = new ArrayList<>();
        final List<Standing> rows = new ArrayList<>();
    }

    static final class Standing {
        String teamId = "", name = "", abbr = "", logo = "";
        int rank = 999;
        final List<String> cells = new ArrayList<>();
    }

    /** A team's page: the club, its record and place, its next games and its latest results. */
    static final class TeamInfo {
        final Club club = new Club();
        String record = "", standing = "";
        final List<Game> next = new ArrayList<>(), results = new ArrayList<>();
    }

    /** Answers kept a while, by address: {when read (Long), the answer}. */
    private static final Map<String, Object[]> pageKept = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    private static <T> T keptFor(String key, long ms) {
        Object[] k = pageKept.get(key);
        return k != null && System.currentTimeMillis() - (Long) k[0] < ms ? (T) k[1] : null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T keptAny(String key) {
        Object[] k = pageKept.get(key);
        return k == null ? null : (T) k[1];
    }

    private static void keep(String key, Object answer) {
        if (pageKept.size() > 60) pageKept.clear();           // a few leagues' pages at most: never grows for long
        pageKept.put(key, new Object[]{System.currentTimeMillis(), answer});
    }

    /**
     * The league's games this week as its scoreboard gives them (a football league's matchweek, results too), with
     * where each is on. Null if it cannot be read. Network: off the main thread.
     */
    static List<Game> leagueWeek(Context c, String path, String leagueName) {
        String address = BASE + path + "/scoreboard";
        List<Game> got = board(Profiles.prefs(c), path, leagueName, address);
        if (got.isEmpty() && boardFailedAt.containsKey(address)) return null;
        List<Game> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Game g : got) if (!"off".equals(g.state) && !(g.race() && practice(g) && !g.playing())) out.add(g);
        place(c, out, now);
        return out;
    }

    /** The league's latest stories, newest first; null if they cannot be read (and none were before). Network. */
    static List<Story> news(String path) {
        String address = BASE + path + "/news?limit=20";
        List<Story> had = keptFor(address, 10 * 60_000L);
        if (had != null) return had;
        try {
            JSONArray arts = new JSONObject(Weather.get(address)).optJSONArray("articles");
            List<Story> out = new ArrayList<>();
            for (int i = 0; arts != null && i < arts.length(); i++) {
                JSONObject a = arts.optJSONObject(i);
                if (a == null || a.optString("headline").isEmpty()) continue;
                Story s = new Story();
                s.headline = a.optString("headline");
                s.summary = a.optString("description", "");
                s.type = a.optString("type", "");
                s.byline = a.optString("byline", "");
                s.published = parseTime(a.optString("published", "").replaceAll("\\.\\d+Z$", "Z"));
                JSONArray im = a.optJSONArray("images");
                for (int j = 0; im != null && j < im.length(); j++) {
                    JSONObject o = im.optJSONObject(j);
                    if (o == null || o.optString("url").isEmpty()) continue;
                    // The widest picture: a story's own first, a clip's still after it.
                    if (s.image.isEmpty() || o.optInt("width") > 600) {
                        s.image = o.optString("url");
                        if (o.optInt("width") > 600) break;
                    }
                }
                JSONArray cats = a.optJSONArray("categories");
                for (int j = 0; cats != null && j < cats.length(); j++) {
                    JSONObject o = cats.optJSONObject(j);
                    if (o == null || !"team".equals(o.optString("type"))) continue;
                    String id = o.optString("teamId", "");
                    if (id.isEmpty() && o.optJSONObject("team") != null) id = o.optJSONObject("team").optString("id", "");
                    if (!id.isEmpty() && !s.teamIds.contains(id)) s.teamIds.add(id);
                }
                out.add(s);
            }
            keep(address, out);
            return out;
        } catch (Throwable e) {
            Log.w(TAG, "news failed: " + path + " " + e.getClass().getSimpleName());
            return keptAny(address);
        }
    }

    /** The league's clubs by name, with their colours and crests; null if they cannot be read. Network. */
    static List<Club> clubs(String path, String leagueName) {
        String address = BASE + path + "/teams";
        List<Club> had = keptFor(address, 12 * 3600_000L);
        if (had != null) return had;
        if (path.startsWith("racing/")) return new ArrayList<>();
        try {
            JSONObject root = new JSONObject(Weather.get(address));
            JSONArray sp = root.optJSONArray("sports");
            JSONArray lg = sp == null || sp.length() == 0 ? null : sp.getJSONObject(0).optJSONArray("leagues");
            JSONArray ts = lg == null || lg.length() == 0 ? null : lg.getJSONObject(0).optJSONArray("teams");
            List<Club> out = new ArrayList<>();
            for (int i = 0; ts != null && i < ts.length(); i++) {
                JSONObject t = ts.getJSONObject(i).optJSONObject("team");
                if (t == null || !t.optBoolean("isActive", true)) continue;
                Club k = new Club();
                k.path = path;
                k.league = leagueName;
                k.id = t.optString("id");
                k.name = t.optString("displayName");
                k.shortName = t.optString("shortDisplayName", k.name);
                k.abbr = t.optString("abbreviation");
                k.color = t.optString("color", "");
                k.alt = t.optString("alternateColor", "");
                JSONArray logos = t.optJSONArray("logos");
                if (logos != null && logos.length() > 0) k.logo = logos.getJSONObject(0).optString("href");
                out.add(k);
            }
            Collections.sort(out, (a, b) -> a.shortName.compareToIgnoreCase(b.shortName));
            keep(address, out);
            return out;
        } catch (Throwable e) {
            Log.w(TAG, "clubs failed: " + path + " " + e.getClass().getSimpleName());
            return keptAny(address);
        }
    }

    /** The columns a league's table shows, {ESPN's stat name, label}: a football table's, a hockey one's, W-L. */
    static String[][] standingKeys(String path) {
        if (path.startsWith("soccer/"))
            return new String[][]{{"gamesPlayed", "GP"}, {"wins", "W"}, {"ties", "D"}, {"losses", "L"}, {"pointDifferential", "GD"}, {"points", "Pts"}};
        if (path.startsWith("hockey/"))
            return new String[][]{{"gamesPlayed", "GP"}, {"wins", "W"}, {"losses", "L"}, {"otLosses", "OTL"}, {"points", "Pts"}};
        if (path.startsWith("football/"))
            return new String[][]{{"wins", "W"}, {"losses", "L"}, {"ties", "T"}, {"winPercent", "PCT"}};
        return new String[][]{{"wins", "W"}, {"losses", "L"}, {"winPercent", "PCT"}, {"gamesBehind", "GB"}};
    }

    /** The columns a standings card has room for: all of four or fewer; else the first and the last two (GP, GD, Pts). */
    static List<String> cardColumns(List<String> all) {
        if (all.size() <= 4) return all;
        List<String> out = new ArrayList<>();
        out.add(all.get(0));
        out.add(all.get(all.size() - 2));
        out.add(all.get(all.size() - 1));
        return out;
    }

    /** Best first: by rank where ESPN gives one, else as it listed them. */
    static void sortStandings(List<Standing> rows) {
        List<Standing> was = new ArrayList<>(rows);
        Collections.sort(rows, (a, b) -> a.rank != b.rank ? Integer.compare(a.rank, b.rank) : Integer.compare(was.indexOf(a), was.indexOf(b)));
    }

    /** The league's standings, a table per conference or group (at most eight); null if they cannot be read. Network. */
    static List<Table> standings(String path) {
        String address = "https://site.api.espn.com/apis/v2/sports/" + path + "/standings";
        List<Table> had = keptFor(address, 30 * 60_000L);
        if (had != null) return had;
        if (path.startsWith("racing/")) return new ArrayList<>();
        try {
            JSONObject root = new JSONObject(Weather.get(address));
            List<Table> out = new ArrayList<>();
            JSONArray ch = root.optJSONArray("children");
            if (ch == null || ch.length() == 0) {
                Table t = table(path, root.optString("name"), root.optJSONObject("standings"));
                if (t != null) out.add(t);
            }
            for (int i = 0; ch != null && i < ch.length() && out.size() < 8; i++) {
                JSONObject o = ch.getJSONObject(i);
                Table t = table(path, o.optString("name"), o.optJSONObject("standings"));
                if (t != null) out.add(t);
            }
            keep(address, out);
            return out;
        } catch (Throwable e) {
            Log.w(TAG, "standings failed: " + path + " " + e.getClass().getSimpleName());
            return keptAny(address);
        }
    }

    private static Table table(String path, String name, JSONObject st) throws Exception {
        JSONArray en = st == null ? null : st.optJSONArray("entries");
        if (en == null || en.length() == 0) return null;
        Table t = new Table();
        t.name = name.replaceAll("^\\d{4}(-\\d{2})? ", "");
        String[][] keys = standingKeys(path);
        for (String[] k : keys) t.heads.add(k[1]);
        for (int i = 0; i < en.length(); i++) {
            JSONObject e = en.getJSONObject(i);
            JSONObject tm = e.optJSONObject("team");
            if (tm == null) continue;
            Standing s = new Standing();
            s.teamId = tm.optString("id");
            s.name = tm.optString("shortDisplayName", tm.optString("displayName"));
            s.abbr = tm.optString("abbreviation");
            JSONArray logos = tm.optJSONArray("logos");
            if (logos != null && logos.length() > 0) s.logo = logos.getJSONObject(0).optString("href");
            Map<String, String> v = new java.util.HashMap<>();
            JSONArray stats = e.optJSONArray("stats");
            for (int j = 0; stats != null && j < stats.length(); j++) {
                JSONObject o = stats.getJSONObject(j);
                v.put(o.optString("name"), o.optString("displayValue", ""));
            }
            String r = v.containsKey("rank") && !"0".equals(v.get("rank")) ? v.get("rank") : v.get("playoffSeed");
            try {
                if (r != null) s.rank = (int) Double.parseDouble(r);
            } catch (NumberFormatException ignored) {
            }
            for (String[] k : keys) s.cells.add(v.containsKey(k[0]) ? v.get(k[0]) : "");
            t.rows.add(s);
        }
        sortStandings(t.rows);
        return t;
    }

    /** A team's page: its next games (on now first) and latest results, eight of each. Null if unreadable. Network. */
    static TeamInfo team(Context c, String path, String id, String leagueName) {
        String key = "team|" + path + "|" + id;
        TeamInfo had = keptFor(key, 5 * 60_000L);
        if (had != null) return had;
        SharedPreferences p = Profiles.prefs(c);
        String base = BASE + path + "/teams/" + id + "/schedule";
        List<String> asks = new ArrayList<>();
        asks.add(base);
        if (path.startsWith("soccer/")) asks.add(base + "?fixture=true");
        TeamInfo info = new TeamInfo();
        info.club.path = path;
        info.club.id = id;
        info.club.league = leagueName;
        LinkedHashMap<String, Game> all = new LinkedHashMap<>();
        boolean any = false;
        for (String a : asks) {
            try {
                JSONObject root = new JSONObject(Weather.get(a));
                any = true;
                JSONObject t = root.optJSONObject("team");
                if (t != null && info.club.name.isEmpty()) {
                    info.club.name = t.optString("displayName");
                    info.club.shortName = t.optString("shortDisplayName", t.optString("name", info.club.name));
                    info.club.abbr = t.optString("abbreviation");
                    info.club.color = t.optString("color", "");
                    info.club.alt = t.optString("alternateColor", "");
                    info.club.logo = t.optString("logo", "");
                    info.record = t.optString("recordSummary", "");
                    info.standing = t.optString("standingSummary", "");
                }
                JSONArray ev = root.optJSONArray("events");
                for (int i = 0; ev != null && i < ev.length(); i++) {
                    try {
                        Game g = game(p, path, leagueName, ev.getJSONObject(i));
                        if (!"off".equals(g.state)) all.put(g.id, g);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Throwable e) {
                Log.w(TAG, "team page failed: " + path + "/" + id + " " + e.getClass().getSimpleName());
            }
        }
        if (!any) return keptAny(key);
        long now = System.currentTimeMillis();
        for (Game g : all.values()) {
            if (g.done()) info.results.add(g);
            else if (g.playing() || g.start > now - 3 * 3600_000L) info.next.add(g);
        }
        Collections.sort(info.next, (x, y) -> x.playing() != y.playing() ? (x.playing() ? -1 : 1) : Long.compare(x.start, y.start));
        Collections.sort(info.results, (x, y) -> Long.compare(y.start, x.start));
        while (info.next.size() > 8) info.next.remove(info.next.size() - 1);
        while (info.results.size() > 8) info.results.remove(info.results.size() - 1);
        place(c, info.next.size() > 3 ? info.next.subList(0, 3) : info.next, now);
        keep(key, info);
        return info;
    }

    /** Whether the team is followed (the same club in any football competition). */
    static boolean following(SharedPreferences p, String path, String id) {
        return isFav(p, path, id);
    }

    /** Stops following the team, the club in any football competition too. */
    static void unfollow(SharedPreferences p, String path, String id) {
        for (String[] f : teams(p))
            if (f[1].equals(id) && (f[0].equals(path) || (f[0].startsWith("soccer/") && path.startsWith("soccer/")))) remove(p, f);
    }

    /**
     * The games for a page's big picture at the top, at most `max`: on now, then coming within three days, then
     * finished in the last two; a followed team's game first in each, then soonest (latest, for results). No
     * postponed game and no Formula 1 practice.
     */
    static List<Game> heroGames(List<Game> games, int max, long now) {
        return heroGames(games, max, now, 0);
    }

    /**
     * As above; `perLeague` above 0 takes at most that many from each league first (the best of each by the order
     * above), then fills what is left of `max` from the rest, so one busy league does not fill the whole picture.
     */
    static List<Game> heroGames(List<Game> games, int max, long now, int perLeague) {
        final List<Game> out = new ArrayList<>();
        for (Game g : games) if (heroTier(g, now) < 3) out.add(g);
        Collections.sort(out, (x, y) -> {
            int a = heroTier(x, now), b = heroTier(y, now);
            if (a != b) return a - b;
            boolean fx = x.away.fav || x.home.fav, fy = y.away.fav || y.home.fav;
            if (fx != fy) return fx ? -1 : 1;
            return a == 2 ? Long.compare(y.start, x.start) : Long.compare(x.start, y.start);
        });
        if (perLeague > 0 && out.size() > max) {
            Map<String, Integer> taken = new java.util.HashMap<>();
            List<Game> pick = new ArrayList<>(), rest = new ArrayList<>();
            for (Game g : out) {
                Integer n = taken.get(g.path);
                if (n == null) n = 0;
                if (n < perLeague && pick.size() < max) {
                    pick.add(g);
                    taken.put(g.path, n + 1);
                } else rest.add(g);
            }
            for (Game g : rest) if (pick.size() < max) pick.add(g);
            Collections.sort(pick, (x, y) -> Integer.compare(out.indexOf(x), out.indexOf(y)));
            return pick;
        }
        while (out.size() > max) out.remove(out.size() - 1);
        return out;
    }

    private static int heroTier(Game g, long now) {
        if ("off".equals(g.state) || (g.race() && practice(g) && !g.playing())) return 3;
        if (g.playing()) return 0;
        if (g.done()) return now - g.start < 2 * 86_400_000L ? 2 : 3;
        // Still "pre" long after its start (never updated, or not played): not a game to put up as coming.
        if (now - g.start >= LATE_PRE_MS) return 3;
        return g.start - now < 3 * 86_400_000L ? 1 : 3;
    }

    /** A game still "pre" this long after its listed start is not "today", and not worth the big picture. */
    static final long LATE_PRE_MS = 3 * 3600_000L;

    /**
     * The picture behind a game at the top of the page: the newest story about either team, else the league's
     * newest story not shown already (`used`, which gets it); "" if none has a picture.
     */
    static String heroPicture(Game g, List<Story> stories, java.util.Set<String> used) {
        if (stories == null) return "";
        // Only a story about these two teams: one about both, else one about just one of them and no other team.
        // A story about another club showed that club's crest behind the game (the Spurs behind Knicks v Bucks).
        // With none, the game keeps its own colours and crests.
        for (int pass = 0; pass < 2; pass++)
            for (Story s : stories) {
                if (s.image.isEmpty() || used.contains(s.image)) continue;
                if (aboutOnly(s, g, pass == 0)) {
                    used.add(s.image);
                    return s.image;
                }
            }
        return "";
    }

    /** True if the story is about this game's teams: both (`both`), or one of them and no other team. */
    static boolean aboutOnly(Story s, Game g, boolean both) {
        boolean a = s.teamIds.contains(g.away.id), h = s.teamIds.contains(g.home.id);
        if (both) return a && h;
        if (!a && !h) return false;
        for (String id : s.teamIds) if (!id.equals(g.away.id) && !id.equals(g.home.id)) return false;
        return true;
    }

    /** A team colour from ESPN's ("c8102e"), dark enough under white words; its other colour when the first is
     *  near white or black. 0 when neither is a colour. */
    static int teamColor(String hex, String alt) {
        int a = hexColor(hex), b = hexColor(alt);
        int c = a;
        if (a == 0 || Ui.light(a) > 0.85f || Ui.light(a) < 0.06f) {
            if (b != 0 && Ui.light(b) <= 0.85f && Ui.light(b) >= 0.06f) c = b;
            else if (a == 0) c = b;
        }
        if (c == 0) return 0;
        for (int i = 0; i < 12 && Ui.light(c) > 0.42f; i++) c = scale(c, 0.85f);
        return c;
    }

    /** "c8102e" or "#C8102E" as an opaque colour; 0 if it is not one. */
    static int hexColor(String hex) {
        if (hex == null) return 0;
        String h = hex.trim();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() != 6) return 0;
        try {
            return 0xFF000000 | Integer.parseInt(h, 16);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The colour with each part times k. */
    static int scale(int c, float k) {
        return 0xFF000000 | Math.min(255, (int) ((c >> 16 & 0xff) * k)) << 16 | Math.min(255, (int) ((c >> 8 & 0xff) * k)) << 8 | Math.min(255, (int) ((c & 0xff) * k));
    }

    /** A shoot-out's result as Apple's cards put it: "3-5 Pens"; "" when there was none. */
    static String pensWords(Game g) {
        if (g.away.shootout.isEmpty() || g.home.shootout.isEmpty()) return "";
        return g.away.shootout + "-" + g.home.shootout + " Pens";
    }

    /** How long ago a story came: "Just now", "25m ago", "3h ago", "Yesterday", else its day ("Nov 28"). */
    static String ago(long t, long now) {
        if (t <= 0) return "";
        long m = (now - t) / 60_000L;
        if (m < 2) return "Just now";
        if (m < 60) return m + "m ago";
        if (m < 24 * 60) return (m / 60) + "h ago";
        if (m < 48 * 60) return "Yesterday";
        return fmt("MMM d", null).format(new Date(t));
    }

    /** A result's day: "Sat, Nov 22". */
    static String dayWords(long start) {
        return fmt("EEE, MMM d", null).format(new Date(start));
    }

    /** One moment of a game: a play, a goal, a card. */
    static final class Play {
        String id = "", time = "", team = "", text = "", score = "";
        boolean scoring;
    }

    /** One game in full, from ESPN's summary: the scoreboard, the play-by-play, team stats and leaders. */
    static final class Detail {
        String state = "pre", status = "", situation = "";
        /** ESPN's answer carried a state: without it `state` is only the default "pre", not a fact about the game. */
        boolean hasState;
        int period;
        final Team away = new Team(), home = new Team();
        /** The score in each period (quarter, half), as ESPN writes them. */
        final List<String> awayLines = new ArrayList<>(), homeLines = new ArrayList<>();
        /** Newest first, at most PLAYS. */
        final List<Play> plays = new ArrayList<>();
        /** Each {label, away value, home value}. */
        final List<String[]> stats = new ArrayList<>();
        /** Each {what (Points), who (C. White), how many, team abbreviation}. */
        final List<String[]> leaders = new ArrayList<>();

        boolean live() {
            return "in".equals(state);
        }
    }

    /** How many plays the game page keeps: enough to read back over, little enough to draw at once. */
    static final int PLAYS = 30;

    /** A game's summary from ESPN; null if it could not be read. Network: off the main thread. */
    static Detail summary(String path, String eventId) {
        try {
            return parseSummary(path, new JSONObject(Weather.get(BASE + path + "/summary?event=" + java.net.URLEncoder.encode(eventId, "UTF-8"))));
        } catch (Throwable e) {
            Log.w(TAG, "summary failed: " + path + " " + eventId + " " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** Reads ESPN's summary answer; anything missing is left empty, nothing in it is required. */
    static Detail parseSummary(String path, JSONObject root) {
        Detail d = new Detail();
        JSONObject header = root.optJSONObject("header");
        JSONArray comps = header == null ? null : header.optJSONArray("competitions");
        JSONObject comp = comps == null ? null : comps.optJSONObject(0);
        if (comp != null) {
            JSONObject st = comp.optJSONObject("status");
            JSONObject type = st == null ? null : st.optJSONObject("type");
            if (type != null) {
                d.state = type.optString("state", "pre");
                d.hasState = type.has("state");
                d.status = type.optString("shortDetail", type.optString("detail", ""));
                // As the list has it (game, markOff): a postponed or suspended game is "off", so its page shows no
                // 0-0 as if it were a final, and its words say why.
                String name = type.optString("name"), off = offWords(name);
                boolean suspended = stoppedShort(d.state, type) && !"STATUS_ABANDONED".equals(name);
                if ((off != null && !"STATUS_ABANDONED".equals(name)) || suspended) {
                    d.state = "off";
                    d.hasState = true;
                    if (d.status.isEmpty() || d.status.matches("(?i)final.*")) d.status = off != null ? off : "Suspended";
                }
            }
            if (st != null) d.period = st.optInt("period", 0);
            JSONArray cs = comp.optJSONArray("competitors");
            for (int i = 0; cs != null && i < cs.length(); i++) {
                JSONObject x = cs.optJSONObject(i);
                if (x == null) continue;
                boolean home = "home".equals(x.optString("homeAway"));
                Team t = home ? d.home : d.away;
                JSONObject tm = x.optJSONObject("team");
                if (tm != null) {
                    t.id = tm.optString("id");
                    t.name = tm.optString("shortDisplayName", tm.optString("name", tm.optString("displayName")));
                    t.full = tm.optString("displayName");
                    t.abbr = tm.optString("abbreviation");
                    t.logo = tm.optString("logo");
                    JSONArray logos = tm.optJSONArray("logos");
                    if (t.logo.isEmpty() && logos != null && logos.optJSONObject(0) != null) t.logo = logos.optJSONObject(0).optString("href");
                }
                t.score = x.optString("score", "");
                JSONArray ls = x.optJSONArray("linescores");
                List<String> lines = home ? d.homeLines : d.awayLines;
                for (int j = 0; ls != null && j < ls.length(); j++) {
                    JSONObject l = ls.optJSONObject(j);
                    if (l != null) lines.add(l.optString("displayValue", l.optString("value", "")));
                }
            }
            JSONObject sit = comp.optJSONObject("situation");
            if (sit == null) sit = root.optJSONObject("situation");
            if (sit != null) d.situation = sit.optString("downDistanceText", sit.optString("shortDownDistanceText", ""));
        }
        Map<String, String> abbr = new java.util.HashMap<>();
        abbr.put(d.away.id, d.away.abbr);
        abbr.put(d.home.id, d.home.abbr);
        readPlays(path, root, d, abbr);
        readStats(path, root, d);
        readLeaders(root, d);
        return d;
    }

    /** The play-by-play, newest first: soccer's commentary (else its key events), football's drives, else plays. */
    private static void readPlays(String path, JSONObject root, Detail d, Map<String, String> abbr) {
        List<Play> all = new ArrayList<>();
        JSONArray com = root.optJSONArray("commentary");
        JSONArray key = root.optJSONArray("keyEvents");
        JSONObject drives = root.optJSONObject("drives");
        if (com != null && com.length() > 0) {
            for (int i = 0; i < com.length(); i++) {
                JSONObject c = com.optJSONObject(i);
                if (c == null || c.optString("text").isEmpty()) continue;
                Play p = new Play();
                p.id = "c" + c.optInt("sequence", i);
                JSONObject t = c.optJSONObject("time");
                p.time = t == null ? "" : t.optString("displayValue", "");
                p.text = c.optString("text");
                JSONObject play = c.optJSONObject("play");
                if (play != null) {
                    p.scoring = play.optBoolean("scoringPlay");
                    JSONObject tm = play.optJSONObject("team");
                    if (tm != null) p.team = teamWord(abbr, tm);
                }
                all.add(p);
            }
        } else if (key != null && key.length() > 0) {
            for (int i = 0; i < key.length(); i++) {
                JSONObject k = key.optJSONObject(i);
                Play p = play(path, k, abbr);
                if (p != null) all.add(p);
            }
        } else if (drives != null) {
            JSONArray prev = drives.optJSONArray("previous");
            for (int i = 0; prev != null && i < prev.length(); i++) drivePlays(path, prev.optJSONObject(i), all, abbr);
            drivePlays(path, drives.optJSONObject("current"), all, abbr);
        } else {
            JSONArray plays = root.optJSONArray("plays");
            // Only the end of a long list is read: a basketball game has some 450 plays.
            for (int i = plays == null ? 0 : Math.max(0, plays.length() - PLAYS * 2); plays != null && i < plays.length(); i++) {
                Play p = play(path, plays.optJSONObject(i), abbr);
                if (p != null) all.add(p);
            }
        }
        d.plays.addAll(newestFirst(all, PLAYS));
    }

    private static void drivePlays(String path, JSONObject drive, List<Play> into, Map<String, String> abbr) {
        if (drive == null) return;
        JSONObject tm = drive.optJSONObject("team");
        String team = tm == null ? "" : tm.optString("abbreviation", "");
        JSONArray ps = drive.optJSONArray("plays");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            Play p = play(path, ps.optJSONObject(i), abbr);
            if (p == null) continue;
            if (p.team.isEmpty()) p.team = team;
            // The same play can sit at the end of one drive and the start of the next.
            if (!into.isEmpty() && into.get(into.size() - 1).id.equals(p.id)) continue;
            into.add(p);
        }
    }

    /** One play or key event in ESPN's common shape; null for one with nothing to say. */
    private static Play play(String path, JSONObject o, Map<String, String> abbr) {
        if (o == null) return null;
        Play p = new Play();
        p.id = o.optString("id", "");
        p.text = o.optString("text", "");
        if (p.text.isEmpty()) {
            JSONObject type = o.optJSONObject("type");
            p.text = type == null ? "" : type.optString("text", "");
        }
        if (p.text.isEmpty()) return null;
        p.scoring = o.optBoolean("scoringPlay");
        JSONObject per = o.optJSONObject("period"), clock = o.optJSONObject("clock");
        p.time = clockLine(path, per == null ? 0 : per.optInt("number", 0), clock == null ? "" : clock.optString("displayValue", ""));
        JSONObject tm = o.optJSONObject("team");
        if (tm != null) p.team = teamWord(abbr, tm);
        if (o.has("awayScore") && o.has("homeScore")) p.score = o.optInt("awayScore") + "-" + o.optInt("homeScore");
        return p;
    }

    private static String teamWord(Map<String, String> abbr, JSONObject tm) {
        String a = tm.optString("abbreviation", "");
        if (a.isEmpty()) a = abbr.containsKey(tm.optString("id")) ? abbr.get(tm.optString("id")) : "";
        if (a == null || a.isEmpty()) a = tm.optString("displayName", "");
        return a;
    }

    /** The last `cap` of a list in time order, turned newest first. */
    static <T> List<T> newestFirst(List<T> inOrder, int cap) {
        List<T> out = new ArrayList<>();
        for (int i = inOrder.size() - 1; i >= 0 && out.size() < cap; i--) out.add(inOrder.get(i));
        return out;
    }

    /**
     * When something happened, the way each sport says it: soccer by the minute ("67'"), basketball and football
     * by quarter ("Q3 4:12"), hockey by period ("P2 11:05"), baseball by inning ("Inn 7").
     */
    static String clockLine(String path, int period, String clock) {
        String c = clock == null ? "" : clock.trim();
        if (path.startsWith("soccer/")) return c;
        if (period <= 0) return c;
        String p;
        if (path.startsWith("hockey/")) p = period > 3 ? "OT" : "P" + period;
        else if (path.startsWith("baseball/")) return "Inn " + period;
        else if (path.contains("college-basketball") && !path.contains("womens")) p = period > 2 ? "OT" : "H" + period;
        else p = period > 4 ? "OT" : "Q" + period;
        return c.isEmpty() ? p : p + " " + c;
    }

    /** The team stats worth a bar, by ESPN's names, best first; a sport not listed takes its first few. */
    private static final String[] STAT_KEYS = {
            // soccer
            "possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "foulsCommitted", "saves",
            // basketball
            "fieldGoalPct", "threePointFieldGoalPct", "totalRebounds", "assists", "turnovers", "steals",
            // football
            "totalYards", "netPassingYards", "rushingYards", "firstDowns", "possessionTime",
            // hockey
            "shotsTotal", "powerPlayGoals", "hits", "faceoffPercent", "blockedShots",
            // baseball
            "hits", "runs", "errors", "homeRuns", "strikeouts"};

    /** At most this many bars: they fit the column beside the play-by-play. */
    static final int STATS = 6;

    private static void readStats(String path, JSONObject root, Detail d) {
        JSONObject box = root.optJSONObject("boxscore");
        JSONArray teams = box == null ? null : box.optJSONArray("teams");
        if (teams == null || teams.length() < 2) return;
        // {name: {label, away, home}}, kept in ESPN's order.
        LinkedHashMap<String, String[]> all = new LinkedHashMap<>();
        for (int i = 0; i < teams.length(); i++) {
            JSONObject t = teams.optJSONObject(i);
            if (t == null) continue;
            JSONObject tm = t.optJSONObject("team");
            String id = tm == null ? "" : tm.optString("id");
            boolean home = id.equals(d.home.id) || (!id.equals(d.away.id) && "home".equals(t.optString("homeAway", i == 1 ? "home" : "away")));
            JSONArray st = t.optJSONArray("statistics");
            for (int j = 0; st != null && j < st.length(); j++) {
                JSONObject s = st.optJSONObject(j);
                if (s == null) continue;
                String name = s.optString("name", "");
                if (name.isEmpty()) continue;
                String[] row = all.get(name);
                if (row == null) all.put(name, row = new String[]{s.optString("label", name), "", ""});
                row[home ? 2 : 1] = s.optString("displayValue", "");
            }
        }
        d.stats.addAll(pickStats(all));
    }

    /** The bars to show from every stat ESPN gave ({name: {label, away, home}}): the known ones in STAT_KEYS' order. */
    static List<String[]> pickStats(LinkedHashMap<String, String[]> all) {
        List<String[]> out = new ArrayList<>();
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (String k : STAT_KEYS) {
            String[] r = all.get(k);
            if (r == null || !taken.add(k) || out.size() >= STATS) continue;
            if (Double.isNaN(statNumber(r[1])) || Double.isNaN(statNumber(r[2]))) continue;
            out.add(new String[]{statLabel(k, r[0]), statValue(k, r[1]), statValue(k, r[2])});
        }
        if (out.isEmpty()) {
            for (Map.Entry<String, String[]> e : all.entrySet()) {
                String[] r = e.getValue();
                if (out.size() >= STATS) break;
                if (!Double.isNaN(statNumber(r[1])) && !Double.isNaN(statNumber(r[2]))) out.add(new String[]{r[0], r[1], r[2]});
            }
        }
        return out;
    }

    private static String statLabel(String key, String label) {
        switch (key) {
            case "possessionPct": return "Possession";
            case "totalShots": return "Shots";
            case "shotsOnTarget": return "On target";
            case "wonCorners": return "Corners";
            case "fieldGoalPct": return "Field goal %";
            case "threePointFieldGoalPct": return "Three point %";
            case "netPassingYards": return "Passing yards";
            case "rushingYards": return "Rushing yards";
            case "possessionTime": return "Possession";
            default: return label.isEmpty() ? key : label.substring(0, 1).toUpperCase(Locale.US) + label.substring(1).toLowerCase(Locale.US);
        }
    }

    private static String statValue(String key, String v) {
        return key.equals("possessionPct") && !v.endsWith("%") ? v + "%" : v;
    }

    /** A stat as a number for its bar: "36.1", "49", "29:44" (minutes and seconds); NaN when it is not one. */
    static double statNumber(String v) {
        if (v == null) return Double.NaN;
        String s = v.trim().replace("%", "");
        try {
            int colon = s.indexOf(':');
            if (colon > 0) return Integer.parseInt(s.substring(0, colon)) * 60 + Integer.parseInt(s.substring(colon + 1));
            return Double.parseDouble(s);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    /** The away team's share of a stat's bar, 0 to 1; even (0.5) when neither has any. */
    static float statShare(String away, String home) {
        double a = statNumber(away), h = statNumber(home);
        if (Double.isNaN(a) || Double.isNaN(h) || a < 0 || h < 0 || a + h <= 0) return 0.5f;
        return (float) (a / (a + h));
    }

    /** The first leader in each of the first few categories ESPN lists for each team. */
    private static void readLeaders(JSONObject root, Detail d) {
        JSONArray teams = root.optJSONArray("leaders");
        for (int i = 0; teams != null && i < teams.length(); i++) {
            JSONObject t = teams.optJSONObject(i);
            if (t == null) continue;
            JSONObject tm = t.optJSONObject("team");
            String team = tm == null ? "" : tm.optString("abbreviation", "");
            JSONArray cats = t.optJSONArray("leaders");
            for (int j = 0; cats != null && j < Math.min(3, cats.length()); j++) {
                JSONObject cat = cats.optJSONObject(j);
                JSONArray ls = cat == null ? null : cat.optJSONArray("leaders");
                JSONObject top = ls == null ? null : ls.optJSONObject(0);
                JSONObject who = top == null ? null : top.optJSONObject("athlete");
                if (who == null) continue;
                String what = cat.optString("displayName", cat.optString("name", ""));
                d.leaders.add(new String[]{what, shortName(who.optString("shortName", ""), who.optString("displayName", "")),
                        leaderValue(what, top.optString("displayValue", "")), team});
            }
        }
    }

    /** A player's short name ("O. McBurnie"): ESPN's own, else made from the full name. */
    static String shortName(String shortName, String full) {
        if (shortName != null && !shortName.trim().isEmpty()) return shortName.trim();
        String f = full == null ? "" : full.trim();
        int sp = f.indexOf(' ');
        return sp > 0 ? f.charAt(0) + ". " + f.substring(sp + 1).trim() : f;
    }

    /**
     * A leader's figure alone. Soccer's come as "Matches: 12, Goals: 5": the part named like the category ("Goals")
     * gives "5", else the last part's figure. Others ("27 PTS", "8-15, 2 TD") are kept as they are when short.
     */
    static String leaderValue(String category, String value) {
        String v = value == null ? "" : value.trim();
        if (!v.contains(":")) return v;
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.US);
        String last = v;
        for (String part : v.split(",")) {
            int c = part.indexOf(':');
            if (c < 0) continue;
            String label = part.substring(0, c).trim().toLowerCase(Locale.US), figure = part.substring(c + 1).trim();
            last = figure;
            if (!cat.isEmpty() && (label.equals(cat) || cat.startsWith(label) || label.startsWith(cat))) return figure;
        }
        return last;
    }

    /** Where a game is on, in a few words for its card: "on CNBC", "in the ESPN app"; "" when nowhere is known. */
    static String whereWords(Game g) {
        if (g.channel != null) return "on " + g.channel.name;
        if (!g.app.isEmpty()) return "in the " + g.app + " app";
        if (g.done()) return g.on.isEmpty() ? "" : "Was on " + g.on.get(0);
        return g.on.isEmpty() ? "" : g.on.get(0) + " · not in your channels";
    }

    // ---- words --------------------------------------------------------------------------------------

    /** A finished game's words from ESPN's: "Final", "Full time"; a soccer game after extra time or on penalties
     *  ("AET", "FT-Pens") in words too. */
    static String finalWords(String detail) {
        if (detail.isEmpty()) return "Final";
        return detail.replaceAll("\\bFT\\b", "Full time").replaceAll("\\bAET\\b", "After extra time").replace("-Pens", ", on penalties");
    }

    /** The small badge at the top left of a last-row card, as on the Apple TV app (see the other badge). */
    static String badge(Game g) {
        return badge(g, startOfToday());
    }

    /**
     * "LIVE 67'", "HT", "LIVE" (an F1 session: the leader is on the card), "Final", "Today 8:50 AM", "Sun 8:50 AM"
     * (any later day, as the row holds this week at most). `dayStart`: the start of today on the stick.
     */
    static String badge(Game g, long dayStart) {
        if (g.stale) return g.race() ? "Timing unavailable" : "Score unavailable";
        if (g.playing()) {
            String d = g.detail.trim();
            if (g.race() || d.isEmpty()) return "LIVE";
            if (d.equalsIgnoreCase("HT") || d.toLowerCase(Locale.US).startsWith("half")) return "HT";
            return "LIVE " + d;
        }
        if (g.done()) return g.abandoned ? "Abandoned" : "Final";
        if ("off".equals(g.state)) return g.offWords;
        if (g.timeTbd) return tbdWords(g.start, dayStart);
        String time = fmt("h:mm a", null).format(new Date(g.start));
        if (g.start >= dayStart && g.start < daysLater(dayStart, 1)) return "Today " + time;
        return fmt("EEE", null).format(new Date(g.start)) + " " + time;
    }

    /**
     * A game whose kick-off time is not set: "Sun · time TBD", "Today · time TBD". ESPN dates it 05:00Z, the start of
     * its day in New York, so the day is read there (on the stick's own clock it may be the evening before).
     */
    static String tbdWords(long start, long dayStart) {
        SimpleDateFormat et = fmt("yyyyMMdd", TimeZone.getTimeZone("America/New_York")), here = fmt("yyyyMMdd", null);
        if (et.format(new Date(start)).equals(here.format(new Date(dayStart)))) return "Today \u00B7 time TBD";
        SimpleDateFormat day = fmt("EEE", TimeZone.getTimeZone("America/New_York"));
        return day.format(new Date(start)) + " \u00B7 time TBD";
    }

    /** "LIVE · Q3 4:12", "Final", "7:00 PM", "Tomorrow 7:00 PM", "Sat 3:30 PM". */
    static String when(Game g) {
        if (g.stale) return g.race() ? "Timing unavailable" : "Score unavailable";
        if (g.live()) return g.detail.isEmpty() ? "Live" : g.detail;
        if (g.done()) return g.abandoned ? "Abandoned" : finalWords(g.detail);
        if ("off".equals(g.state)) return g.offWords;
        if (g.timeTbd) return tbdWords(g.start, startOfToday());
        SimpleDateFormat t = fmt("h:mm a", null);
        String time = t.format(new Date(g.start));
        long today = startOfToday();
        // Not begun, long after its time: its own day, never "Today" (that reads as still to come).
        if (System.currentTimeMillis() - g.start >= LATE_PRE_MS) return fmt("EEE", null).format(new Date(g.start)) + " " + time;
        // Last night's game not begun yet after midnight is "Sat 11:30 PM", not "Today" (as badge says).
        if (g.start >= today && g.start < daysLater(today, 1)) return "Today " + time;
        if (g.start >= today && g.start < daysLater(today, 2)) return "Tomorrow " + time;
        return fmt("EEE", null).format(new Date(g.start)) + " " + time;
    }
}
