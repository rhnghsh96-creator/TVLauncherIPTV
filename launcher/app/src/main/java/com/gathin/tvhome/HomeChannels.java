package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * TV channels put on the home screen as tiles of their own, beside the apps (each profile has its own). A tile
 * is an ordinary home screen entry whose id is "ch:" and the channel's key, so it can be moved, docked and
 * removed like an app; opening it tunes the IPTV player straight to that channel.
 */
final class HomeChannels {
    private HomeChannels() {
    }

    static final String PREFIX = "ch:";
    private static final String PREF = "home_channels";

    static boolean is(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    /** {key, name, logo address} for each channel on the home screen, in the order they were added. */
    static List<String[]> list(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Profiles.prefs(c).getString(PREF, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.optString("k"), o.optString("n"), o.optString("i")});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static boolean has(Context c, String key) {
        for (String[] ch : list(c)) if (ch[0].equals(key)) return true;
        return false;
    }

    /** Adds the channel, or takes it off if it is there; true if it is on the home screen now. */
    static boolean toggle(Context c, String key, String name, String logo) {
        List<String[]> all = list(c);
        boolean had = false;
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i)[0].equals(key)) {
            all.remove(i);
            had = true;
        }
        if (!had) all.add(new String[]{key, name == null ? "" : name, logo == null ? "" : logo});
        save(c, all);
        if (!had) {                                   // its proper logo is looked for now, not tomorrow
            final Context app = c.getApplicationContext();
            final List<String[]> chans = all;
            Ui.work(() -> ChannelLogos.refresh(app, chans, key));
        }
        return !had;
    }

    static void remove(Context c, String id) {
        String key = is(id) ? id.substring(PREFIX.length()) : id;
        List<String[]> all = list(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i)[0].equals(key)) all.remove(i);
        save(c, all);
    }

    /** Takes every channel tile off a profile's home screen (another IPTV account numbers its channels differently). */
    static void dropAll(SharedPreferences.Editor e) {
        e.remove(PREF);
    }

    private static void save(Context c, List<String[]> all) {
        try {
            JSONArray a = new JSONArray();
            for (String[] ch : all) a.put(new JSONObject().put("k", ch[0]).put("n", ch[1]).put("i", ch[2]));
            Profiles.prefs(c).edit().putString(PREF, a.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** The name without the provider's country and quality marks: "IN: COLORS (4K)." gives "COLORS". */
    static String shortName(String name) {
        if (name == null) return "";
        String s = name.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        int cut = Math.max(s.lastIndexOf(':'), s.lastIndexOf('|'));
        if (cut >= 0 && cut < s.length() - 1 && s.substring(cut + 1).trim().length() > 0) s = s.substring(cut + 1);
        s = s.replaceAll("(?i)\\b(FHD|UHD|HD|SD|4K|HEVC)\\b", " ").replaceAll("[.\\s]+$", "").replaceAll("\\s+", " ").trim();
        // A country code in front: "CA CNBC" is CNBC. Any other two capitals are the name: "BT Sport 1", "DD News", "TV Land".
        java.util.regex.Matcher cc = java.util.regex.Pattern.compile("^([A-Z]{2}) (?=\\S)").matcher(s);
        if (cc.find() && ChannelLogos.isCountryCode(cc.group(1))) s = s.substring(cc.end());
        return s.isEmpty() ? name.trim() : s;
    }

    /**
     * A shorter way to say a channel's name when it has to share a line ("Sky Sports Premier League" gives
     * "Sky Sports PL", "Sky Sports Main Event" gives "Sky Main Event"). Names already short come back as they are.
     */
    static String compactName(String shortName) {
        String s = shortName == null ? "" : shortName.trim();
        if (s.length() <= 12) return s;
        String[][] words = {{"Premier League", "PL"}, {"Main Event", "Main Event"}, {"Formula 1", "F1"},
                {"Entertainment", "Ent"}, {"International", "Intl"}, {"Television", "TV"},
                {"Network", ""}, {"Cinema", "Cinema"}, {"Movies", "Movies"}, {"Football", "Football"}};
        for (String[] w : words) s = s.replaceAll("(?i)\\b" + w[0] + "\\b", w[1]);
        s = s.replaceAll("(?i)\\s*\\bChannel$", "");             // "Discovery Channel" is Discovery; "Channel 4 Film" stays
        s = s.replaceAll("\\s+", " ").trim();
        // "Sky Sports X" reads as "Sky X" once X says what it is; "Sky Sports PL" keeps the word (PL alone is unclear).
        if (s.length() > 14 && s.matches("(?i)^sky sports .+") && !s.matches("(?i)^sky sports (pl|f1|news)$")) s = "Sky " + s.substring(11);
        return s.isEmpty() ? shortName.trim() : s;
    }

    /** Kept so callers still compile: the tiles stay in the order they were added, so a watch is no longer counted. */
    static void played(Context c, String key) {
    }

    /** The stream id inside a channel key ("0:787056" gives "787056"). */
    private static String sid(String key) {
        return key.substring(key.indexOf(':') + 1);
    }

    /** What is on the channel now, from the schedule kept on the stick; "" if not known. */
    static String nowOn(Context c, String key) {
        try {
            long t = System.currentTimeMillis();
            for (IptvDb.Show s : IptvDb.get(c).guide(sid(key), 3)) if (s.start <= t && s.stop > t) return s.title;
        } catch (Exception ignored) {
        }
        return "";
    }

    /**
     * The home screen entries for the channels: each its proper logo (see ChannelLogos), else its initials; a
     * channel showing a game the app knows of, now or within two hours, adds the league's badge and one line.
     */
    static List<AppAdapter.Entry> entries(Context c, Runnable logosArrived) {
        List<AppAdapter.Entry> out = new ArrayList<>();
        // In the order they were added; the viewer moves them on Home like apps (no reordering by watches).
        final List<String[]> chans = list(c);
        final SharedPreferences pp = Profiles.prefs(c);
        // Another profile has other channels: the lines of the last one are not theirs.
        String who = Profiles.current(c)[0];
        if (!who.equals(gamesFor)) {
            games.clear();
            gamesFor = who;
            gamesAt = 0;
        }
        final List<String[]> stale = new ArrayList<>();
        // Lite keeps Home light: no game line, and logos are looked for only for tiles that have none.
        final boolean lite = MainActivity.lite(pp);
        final List<String[]> bare = new ArrayList<>();
        for (String[] ch : chans) {
            Bitmap logo = ChannelLogos.kept(c, ch[0], ch[1]);
            if (logo == null) logo = IptvStore.stored(c, ch[2], 240);   // the one kept before, until the check
            if (logo == null) bare.add(ch);
            String[] game = lite ? null : games.get(ch[0]);
            Bitmap badge = game == null ? null : ChannelLogos.badge(c, game[1]);
            AppAdapter.Entry e = new AppAdapter.Entry(PREFIX + ch[0], shortName(ch[1]),
                    new ComponentName(c, IptvActivity.class), card(c, logo, ch[1], game == null ? null : game[0], badge), null);
            e.wide = true;                            // the tile is drawn whole, at the card's own shape
            // The tile is drawn again when its logo, its game line or its badge changes.
            e.stamp = ChannelLogos.keptAt(c, ch[0], ch[1]) * 31 + (game == null ? 0 : game[0].hashCode() * 2 + (badge != null ? 1 : 0));
            e.sub = nowOn(c, ch[0]);                  // shown with the name when the tile is selected
            if (e.sub.isEmpty()) stale.add(ch);
            out.add(e);
        }
        if (logosArrived == null || chans.isEmpty()) return out;
        final Context app = c.getApplicationContext();
        // Schedules not on the stick (or run out) are asked for once; the tiles are drawn again if anything came.
        if (!stale.isEmpty()) {
            Ui.work(() -> {
                boolean any = false;
                for (String[] ch : stale) {
                    Xtream.schedule(app, sid(ch[0]), false);
                    any |= !nowOn(app, ch[0]).isEmpty();
                }
                if (any) MAIN.post(logosArrived);
            });
        }
        if (lite) {
            if (ticking != null) MAIN.removeCallbacks(ticking);
            games.clear();
            if (!bare.isEmpty()) Ui.work(() -> {
                if (ChannelLogos.refresh(app, bare, null)) MAIN.post(logosArrived);
            });
            return out;
        }
        // Logos due a check (once a day), and the games (every few minutes), off the main thread.
        // Claimed here, not in the worker: two builds in quick succession must not both read the games.
        final boolean gamesDue = System.currentTimeMillis() - gamesAt > GAMES_EVERY;
        if (gamesDue) gamesAt = System.currentTimeMillis();
        Ui.work(() -> {
            boolean any = ChannelLogos.refresh(app, chans, null);
            any |= gamesDue && readGames(app, chans);
            if (any) MAIN.post(logosArrived);
        });
        tick(c, chans, logosArrived);
        return out;
    }

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long GAMES_EVERY = 4 * 60_000L;

    /** What each channel on the home screen is showing: key to {line, league badge address}; none when nothing. */
    private static final java.util.Map<String, String[]> games = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long gamesAt;
    private static volatile String gamesFor = "";
    private static Runnable ticking;

    /** While Home is in front, the games are looked at again every few minutes (no reload unless a line changed). */
    private static void tick(Context c, final List<String[]> chans, final Runnable changed) {
        if (ticking != null) MAIN.removeCallbacks(ticking);
        if (!(c instanceof android.app.Activity)) return;
        final java.lang.ref.WeakReference<android.app.Activity> home = new java.lang.ref.WeakReference<>((android.app.Activity) c);
        ticking = new Runnable() {
            @Override
            public void run() {
                android.app.Activity a = home.get();
                // Home not in front: nothing more until it is (it builds the tiles again then, which starts this).
                if (a == null || a.isFinishing() || a.getWindow().getDecorView().getWindowVisibility() != android.view.View.VISIBLE) return;
                final Context app = a.getApplicationContext();
                Ui.work(() -> {
                    if (readGames(app, chans)) MAIN.post(changed);
                });
                MAIN.postDelayed(this, GAMES_EVERY);
            }
        };
        MAIN.postDelayed(ticking, GAMES_EVERY);
    }

    /** Reads which game each channel shows; true if any tile's line changed. Network: off the main thread. */
    private static boolean readGames(Context c, List<String[]> chans) {
        gamesAt = System.currentTimeMillis();
        List<Sports.Game> all = null;
        try {
            if (Profiles.prefs(c).getBoolean("sport_on", true)) all = Sports.loadBig(c);
        } catch (Exception e) {
            android.util.Log.w("HomeChannels", "games: " + e.getClass().getSimpleName());
            return false;                             // keep the lines as they are rather than blank them
        }
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (String[] ch : chans) {
            Sports.Game g = all == null ? null : pick(all, ch[0], ch[1], now);
            String line = g == null ? null : gameLine(g, now);
            String[] was = games.get(ch[0]);
            if (line == null) {
                changed |= games.remove(ch[0]) != null;
                continue;
            }
            String badge = g.race() && !g.away.logo.isEmpty() ? g.away.logo : Sports.leagueLogo(g.path);
            String[] next = {line, ChannelLogos.badgeFetch(c, badge) ? badge : ""};
            games.put(ch[0], next);
            changed |= was == null || !java.util.Arrays.equals(was, next);
        }
        return changed;
    }

    /**
     * The game a channel is showing, from the games the app knows: on now first, else the next to start within
     * two hours. The channel is the one the game was matched to, or another copy of it ("UK: Sky Sports F1 FHD"
     * for "Sky Sports F1 HD"). Null if none.
     */
    static Sports.Game pick(List<Sports.Game> all, String key, String name, long now) {
        Sports.Game best = null;
        for (Sports.Game g : all) {
            if (g.channel == null || gameLine(g, now) == null) continue;
            if (!g.channel.key().equals(key) && !ChannelLogos.same(g.channel.name, name)) continue;
            if (best == null || (g.live() && !best.live()) || (g.live() == best.live() && g.start < best.start)) best = g;
        }
        return best;
    }

    /**
     * The tile's one line for a game: "LIVE · ARS v CHE" while on, "8:00 PM · LIV v MCI" within two hours of its
     * start, "LIVE · F1 Race" for a Formula 1 session; null otherwise (just the logo then).
     */
    static String gameLine(Sports.Game g, long now) {
        String what = g.race() ? "F1 " + g.home.name : side(g.home) + " v " + side(g.away);
        if (g.live()) return "LIVE \u00B7 " + what;
        if (!"pre".equals(g.state) || g.timeTbd || g.start - now > 2 * 3600_000L || now - g.start > 3 * 3600_000L) return null;
        return new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(new java.util.Date(g.start)) + " \u00B7 " + what;
    }

    private static String side(Sports.Team t) {
        return !t.abbr.isEmpty() ? t.abbr : !t.nick.isEmpty() ? t.nick : t.name;
    }

    /** The channel's initials on a graphite square, for a list row with no logo. */
    static Drawable letters(Context c, String name) {
        int s = 180;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.drawColor(0xFF24242A);
        initials(k, name, s / 2f, s / 2f, s, 0xF2FFFFFF);
        return new BitmapDrawable(c.getResources(), b);
    }

    private static void initials(Canvas k, String name, float x, float y, int size, int colour) {
        String letters = IptvStore.monogram(name);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(letters.length() > 2 ? size * 0.26f : size * 0.34f);
        Paint.FontMetrics fm = p.getFontMetrics();
        k.drawText(letters, x, y - (fm.ascent + fm.descent) / 2f, p);
    }

    /** The tile's size: the card's own 16:9, a little over its size on the screen. */
    private static final int W = 256, H = 144;

    /**
     * A channel's tile: its logo whole, with room around it, on glass light or dark against the logo (white logos
     * on dark, dark ones on light); else its initials. With a game: the league's badge and the line under it.
     */
    private static Drawable card(Context c, Bitmap logo, String name, String line, Bitmap badge) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        int[] glass = ChannelLogos.glass(logo != null ? ChannelLogos.measure(logo)[0] : 1f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, H, glass[0], glass[1], android.graphics.Shader.TileMode.CLAMP));
        k.drawRect(0, 0, W, H, p);
        p.setShader(null);
        boolean light = ChannelLogos.lightGlass(glass);
        float top = line == null ? H : H - 40;        // the logo's room: all of it, or above the line
        if (logo != null) {
            float scale = Math.min(Math.min(W * 0.76f / logo.getWidth(), top * 0.62f / logo.getHeight()), 1.6f);
            float w = logo.getWidth() * scale, h = logo.getHeight() * scale, y = line == null ? top / 2f : top / 2f + 6;
            k.drawBitmap(logo, null, new RectF((W - w) / 2f, y - h / 2f, (W + w) / 2f, y + h / 2f), p);
        } else {
            initials(k, name, W / 2f, line == null ? top / 2f : top / 2f + 6, line == null ? 150 : 120, light ? 0xE6000000 : 0xF2FFFFFF);
        }
        if (line != null) gameLine(k, line, badge, light);
        return new BitmapDrawable(c.getResources(), b);
    }

    /** The badge and the game's line along the foot of the tile, centred, shrunk to fit; "LIVE" in red. */
    private static void gameLine(Canvas k, String line, Bitmap badge, boolean light) {
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextSize(24);
        int bs = badge != null ? 26 : 0, gap = badge != null ? 7 : 0;
        float room = W - 20 - bs - gap;
        if (t.measureText(line) > room) t.setTextSize(24 * room / t.measureText(line));
        float x = (W - (bs + gap + t.measureText(line))) / 2f, mid = H - 22;
        if (badge != null) {
            float s = Math.min((float) bs / badge.getWidth(), (float) bs / badge.getHeight());
            float w = badge.getWidth() * s, h = badge.getHeight() * s;
            k.drawBitmap(badge, null, new RectF(x + (bs - w) / 2f, mid - h / 2f, x + (bs + w) / 2f, mid + h / 2f),
                    new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
            x += bs + gap;
        }
        Paint.FontMetrics fm = t.getFontMetrics();
        float base = mid - (fm.ascent + fm.descent) / 2f;
        int colour = light ? 0xE6000000 : 0xF2FFFFFF;
        if (line.startsWith("LIVE")) {
            t.setColor(0xFFFF453A);
            k.drawText("LIVE", x, base, t);
            x += t.measureText("LIVE");
            line = line.substring(4);
        }
        t.setColor(colour);
        k.drawText(line, x, base, t);
    }

    /** Opens the IPTV player on this channel. */
    static void open(Context c, String id) {
        String key = is(id) ? id.substring(PREFIX.length()) : id;
        c.startActivity(MainActivity.iptvIntent(c, key).putExtra("tune", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }
}
