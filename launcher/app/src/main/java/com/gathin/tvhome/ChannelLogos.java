package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Proper logos for the channels on the home screen. The provider's own logo (as its channel list gives it now,
 * since providers change them) comes first; where it is missing or broken, a public logo set matched by the
 * channel's plain name: iptv-org's database, then the tv-logo/tv-logos pictures. The last good logo of each
 * channel is kept on the stick at tile size and checked again at most once a day, on Wi-Fi; a failed check
 * never replaces it. Initials are only for a channel no source has a logo for.
 */
final class ChannelLogos {
    private ChannelLogos() {
    }

    private static final String TAG = "ChannelLogos";
    static final String IPTV_ORG_CHANNELS = "https://iptv-org.github.io/api/channels.json";
    static final String IPTV_ORG_LOGOS = "https://iptv-org.github.io/api/logos.json";
    static final String TV_LOGOS = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/";

    /** The largest a kept logo is: it is drawn inside a 256 x 144 tile with room around it. */
    static final int MAX_W = 208, MAX_H = 84;
    private static final long DAY = 86_400_000L;

    // ---- names (no Android: tested on the computer) ---------------------------------------------------------

    /** Country codes providers put in front of a name, as iptv-org writes them (lower case). */
    private static final Map<String, String> COUNTRIES = new HashMap<>();
    /** tv-logos' folder for each country. */
    private static final Map<String, String> FOLDERS = new HashMap<>();

    static {
        String[][] c = {{"uk", "uk", "united-kingdom"}, {"gb", "uk", "united-kingdom"}, {"us", "us", "united-states"},
                {"usa", "us", "united-states"}, {"ca", "ca", "canada"}, {"ie", "ie", "ireland"}, {"au", "au", "australia"},
                {"nz", "nz", "new-zealand"}, {"in", "in", "india"}, {"de", "de", "germany"}, {"fr", "fr", "france"},
                {"es", "es", "spain"}, {"it", "it", "italy"}, {"nl", "nl", "netherlands"}, {"pt", "pt", "portugal"},
                {"br", "br", "brazil"}, {"mx", "mx", "mexico"}, {"tr", "tr", "turkey"}, {"pk", "pk", "pakistan"},
                {"za", "za", "south-africa"}, {"ae", "ae", "united-arab-emirates"}};
        for (String[] r : c) {
            COUNTRIES.put(r[0], r[1]);
            FOLDERS.put(r[1], r[2]);
        }
    }

    /** Channels whose real name starts with a country code: "UK Gold" is not "Gold" from the UK. */
    private static final java.util.Set<String> UK_BRANDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "uk gold", "uk drama", "uk play", "uk style", "uk food", "uk yesterday", "uk dave", "uk horizons", "uk living"));

    /** Whether `word` (lower case) is a country code providers put in front of names. */
    static boolean isCountryCode(String word) {
        return word != null && COUNTRIES.containsKey(word.toLowerCase(Locale.US));
    }

    /** Other ways providers write a channel, as the compact name of the channel itself. */
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        ALIASES.put("skysportspl", "skysportspremierleague");
        ALIASES.put("skysportsme", "skysportsmainevent");
        ALIASES.put("skyf1", "skysportsf1");
        ALIASES.put("skysportsformula1", "skysportsf1");
        ALIASES.put("tntsport1", "tntsports1");
        ALIASES.put("btsport1", "tntsports1");
    }

    /** The country the provider files the channel under ("UK: Sky Sports F1" gives "uk"), or "" if it says none. */
    static String country(String name) {
        if (name == null) return "";
        String s = name.toLowerCase(Locale.US);
        // "UK:", "US |", "UK - " in front, or "[UK]" / "(UK)" anywhere.
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\W*([a-z]{2,3})\\s*[:|\\-]").matcher(s);
        if (m.find() && COUNTRIES.containsKey(m.group(1))) return COUNTRIES.get(m.group(1));
        m = java.util.regex.Pattern.compile("[\\[(]\\s*([a-z]{2,3})\\s*[\\])]").matcher(s);
        while (m.find()) if (COUNTRIES.containsKey(m.group(1))) return COUNTRIES.get(m.group(1));
        m = java.util.regex.Pattern.compile("^([a-z]{2,3}) \\S").matcher(s);
        if (m.find() && COUNTRIES.containsKey(m.group(1))) return COUNTRIES.get(m.group(1));
        return "";
    }

    /**
     * The channel's plain name, lower case: "UK: SKY SPORTS F1 ᴴᴰ" and "US | CNBC FHD (backup)" give "sky sports f1"
     * and "cnbc". The provider's country and group in front, quality marks, feed words and bracketed notes go.
     */
    static String normalise(String name) {
        if (name == null) return "";
        String s = name.replaceAll("[\\p{Lm}¹²³⁰-₟ᴬ-ᵪ]+", " ");   // ᴴᴰ, ᴿᴬᵂ, ⁴ᵏ
        s = s.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        int cut = Math.max(s.lastIndexOf(':'), s.lastIndexOf('|'));
        if (cut >= 0 && s.substring(cut + 1).trim().length() > 0) s = s.substring(cut + 1);
        s = s.toLowerCase(Locale.US).replace("&", " and ");
        s = s.replaceAll("[^a-z0-9+ ]", " ");
        s = s.replaceAll("\\b(fhd|uhd|hd|sd|4k|8k|hevc|h264|h265|raw|backup|vip|hq|lq|1080p?|720p?|2160p?|50fps|60fps|fps|multi|audio|eng|english)\\b", " ");
        s = s.replaceAll("\\s+", " ").trim();
        String[] w = s.split(" ");
        if (w.length > 1 && COUNTRIES.containsKey(w[0]) && !UK_BRANDS.contains(s)) s = s.substring(w[0].length()).trim();   // "uk sky news"
        if (s.matches(".* (uk|us|usa)$")) s = s.substring(0, s.lastIndexOf(' '));               // "sky sports f1 uk"
        s = s.replaceAll("\\b([a-z]) (\\d)\\b", "$1$2");                                         // "f 1" is f1
        return s.trim();
    }

    /** The name without spaces, with the usual other spellings put right: what the logo sets are matched by. */
    static String compact(String name) {
        String s = normalise(name).replace(" ", "");
        String a = ALIASES.get(s);
        return a != null ? a : s;
    }

    /** Whether a provider's channel and a logo set's channel are the same one, by their names. */
    static boolean same(String provider, String listed) {
        String a = compact(provider);
        return !a.isEmpty() && a.equals(compact(listed));
    }

    /** tv-logos' address for a channel ("sky sports f1", "uk" gives …/united-kingdom/sky-sports-f1-uk.png); null if none. */
    static String tvLogosUrl(String plain, String country) {
        String folder = FOLDERS.get(country);
        if (folder == null || plain == null || plain.isEmpty()) return null;
        String slug = plain.replace("+", " plus").replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return TV_LOGOS + folder + "/" + slug + "-" + country + ".png";
    }

    /** How good one iptv-org logo is for a tile, or -1 if Android cannot show it (SVG, AVIF). */
    static int logoScore(String format, String feed, boolean inUse, int width, int height) {
        String f = format == null ? "" : format.toUpperCase(Locale.US);
        if (!(f.equals("PNG") || f.equals("JPEG") || f.equals("WEBP"))) return -1;
        int s = 0;
        if (feed == null || feed.isEmpty()) s += 4;          // the channel's own logo, not one feed's (UHD, ROI)
        if (inUse) s += 2;
        if (width >= 128 || height >= 128) s += 1;
        if (f.equals("PNG") || f.equals("WEBP")) s += 1;      // usually see-through, so it sits on the glass
        return s;
    }

    /**
     * The glass behind a logo, {top colour, bottom colour}, by how bright the logo's own pixels are (0 to 1): a light
     * logo (white on clear) on dark glass, a dark one (black or navy on clear) on light glass, the rest on mid grey.
     */
    static int[] glass(float brightness) {
        if (brightness < 0.32f) return new int[]{0xFFF2F2F5, 0xFFD9DAE0};
        if (brightness > 0.62f) return new int[]{0xFF34343C, 0xFF1E1E24};
        return new int[]{0xFF4A4B55, 0xFF2E2F36};
    }

    /** Whether the glass behind is light (the words over it are then dark). */
    static boolean lightGlass(int[] glass) {
        return glass[0] == 0xFFF2F2F5;
    }

    /**
     * Whether a decoded picture is no logo at all: too small, nothing to see (all clear), or one flat colour (a
     * provider's grey placeholder). `seen` is the share of pixels not see-through, `spread` how much they differ.
     */
    static boolean broken(int width, int height, float seen, float spread) {
        return width < 16 || height < 12 || seen < 0.02f || spread < 0.015f;
    }

    // ---- the logos kept on the stick ------------------------------------------------------------------------

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "ch_logos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** The kept logo's file: by the channel's key and its name, so another account's channel 123 is not this one. */
    private static File file(Context c, String key, String name) {
        return new File(dir(c), key.replaceAll("[^0-9A-Za-z]", "_") + "_" + Integer.toHexString(compact(name).hashCode()) + ".png");
    }

    /** The channel's kept logo (a small file, quick enough for the main thread), or null if none is kept yet. */
    static Bitmap kept(Context c, String key, String name) {
        File f = file(c, key, name);
        if (!f.exists() || f.length() == 0) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    /** When the kept logo last changed (0 if none): part of a tile's stamp, so a new logo draws the tile again. */
    static long keptAt(Context c, String key, String name) {
        File f = file(c, key, name);
        return f.exists() ? f.lastModified() : 0;
    }

    private static final AtomicBoolean busy = new AtomicBoolean();

    /**
     * Checks the channels' logos: each one not checked for a day (or `now`, just put on the home screen), on an
     * unmetered network unless `now`. True if any tile's logo changed. Network: never on the main thread.
     */
    static boolean refresh(Context c, List<String[]> chans, String now) {
        synchronized (busy) {
            if (busy.get()) {
                // A look is under way: this request (a channel just put on the home screen) is run once it is done.
                waiting = new Object[]{c, new java.util.ArrayList<>(chans), now};
                return false;
            }
            busy.set(true);
        }
        boolean any = false;
        try {
            any = refreshOnce(c, chans, now);
            for (int again = 0; again < 2; again++) {
                Object[] next;
                synchronized (busy) {
                    next = waiting;
                    waiting = null;
                    if (next == null) break;
                }
                any |= refreshOnce((Context) next[0], castList(next[1]), (String) next[2]);
            }
        } finally {
            synchronized (busy) {
                busy.set(false);
            }
        }
        return any;
    }

    private static Object[] waiting;

    @SuppressWarnings("unchecked")
    private static List<String[]> castList(Object o) {
        return (List<String[]>) o;
    }

    private static boolean refreshOnce(Context c, List<String[]> chans, String now) {
        try {
            boolean any = false;
            boolean free = unmetered(c);
            JSONObject checked = readChecked(c);
            long t = System.currentTimeMillis();
            Set<String> need = new HashSet<>();
            // A logo picked before IPTV was signed in on this TV (a profile brought from another TV) came from the
            // public sets. Once the provider's own logo is known, that channel is looked at again, at most hourly.
            // At most once a day, and only when the provider's icon address is one that has not already failed.
            if (free) for (String[] ch : chans) {
                if (checked.optBoolean(ch[0] + "#p", false) || t - checked.optLong(ch[0] + "#pt", 0) < DAY) continue;
                String icon = providerIcon(c, ch[0]);
                if (icon == null || icon.equals(checked.optString(ch[0] + "#f", ""))) continue;
                checked.put(ch[0] + "#pt", t);
                checked.remove(ch[0]);
            }
            for (String[] ch : chans) if (due(checked, ch, now, t, free)) need.add(compact(ch[1]));
            if (need.isEmpty()) return false;
            Map<String, String> index = free ? index(c, need) : readIndex(c);
            for (String[] ch : chans) {
                if (!due(checked, ch, now, t, free)) continue;
                Bitmap got = best(c, ch, index);
                if (got != null) any |= keep(c, ch, got);
                // Nothing found (offline, a host down): try again in an hour rather than showing initials all day.
                checked.put(ch[0], got != null ? t : t - DAY + 3_600_000L);
                boolean fromProvider = got != null && FROM_PROVIDER.get() == Boolean.TRUE;
                // Settled: the provider's own logo, or nothing anywhere (the hourly retry above is enough).
                checked.put(ch[0] + "#p", got == null || fromProvider);
                // A public-set logo stands in for a provider icon that would not load: that address is not tried again.
                String failed = got != null && !fromProvider ? providerIcon(c, ch[0]) : null;
                if (failed != null) checked.put(ch[0] + "#f", failed);
                else checked.remove(ch[0] + "#f");
            }
            writeChecked(c, checked);
            return any;
        } catch (Exception e) {
            Log.w(TAG, "refresh: " + e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean due(JSONObject checked, String[] ch, String now, long t, boolean free) {
        if (ch[0].equals(now)) return true;
        return free && t - checked.optLong(ch[0], 0) > DAY;
    }

    /** Whether the logo `best` last gave on this thread was the provider's own. */
    private static final ThreadLocal<Boolean> FROM_PROVIDER = new ThreadLocal<>();

    /** The logo address the provider's channel list gives for a channel now, or null (not signed in, none given). */
    private static String providerIcon(Context c, String key) {
        try {
            Xtream.Item x = IptvDb.get(c).byKey(key);
            return x != null && x.icon != null && x.icon.startsWith("http") ? x.icon : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The first good logo, in order: the provider's current one, then iptv-org's, then tv-logos'. */
    private static Bitmap best(Context c, String[] ch, Map<String, String> index) {
        String provider = ch[2];
        String current = providerIcon(c, ch[0]);
        if (current != null) provider = current;   // icons change
        Bitmap b = fetch(provider, Xtream.providerHost(c));
        FROM_PROVIDER.set(b != null);
        if (b != null) return b;
        String listed = index.get(compact(ch[1]) + "|" + country(ch[1]));
        if (listed == null) listed = index.get(compact(ch[1]) + "|");
        if (listed != null && !listed.isEmpty() && (b = fetch(listed, null)) != null) return b;
        String plain = normalise(ch[1]), cc = country(ch[1]);
        for (String k : cc.isEmpty() ? new String[]{"uk", "us"} : new String[]{cc}) {
            String u = tvLogosUrl(plain, k);
            if (u != null && (b = fetch(u, null)) != null) return b;
        }
        return null;
    }

    /** Keeps a good logo as the channel's PNG; true if it differs from the one kept before. */
    private static boolean keep(Context c, String[] ch, Bitmap b) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        byte[] png = out.toByteArray();
        File f = file(c, ch[0], ch[1]);
        if (f.exists() && f.length() == png.length && java.util.Arrays.equals(png, readFile(f))) return false;
        File tmp = new File(f.getPath() + ".new");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
            o.write(png);
        }
        return tmp.renameTo(f);
    }

    /** A picture fetched and decoded at tile size with its see-through parts kept, or null if it is no logo. */
    static Bitmap fetch(String url, String trusted) {
        if (url == null || !url.startsWith("http")) return null;
        try {
            HttpURLConnection h = Kit.openPicture(url, 6000, 10000, null, trusted);
            byte[] all;
            if (h.getResponseCode() != 200) {
                h.disconnect();
                return null;
            }
            try (InputStream in = h.getInputStream()) {
                all = Kit.readAll(in, 2_000_000);
            } finally {
                h.disconnect();
            }
            return fit(all);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decodes a logo no larger than needed (memory is short) and scales it to fit MAX_W x MAX_H; null if broken. */
    static Bitmap fit(byte[] data) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (o.outWidth / (sample * 2) >= MAX_W && o.outHeight / (sample * 2) >= MAX_H) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;      // RGB_565 turns a clear background black
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) return null;
        float scale = Math.min(Math.min((float) MAX_W / b.getWidth(), (float) MAX_H / b.getHeight()), 1f);
        if (scale < 1f) {
            Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * scale)), Math.max(1, Math.round(b.getHeight() * scale)), true);
            if (s != b) b.recycle();
            b = s;
        }
        float[] m = measure(b);
        if (broken(b.getWidth(), b.getHeight(), m[1], m[2])) return null;
        return b;
    }

    /** {brightness of the pixels one sees (0 to 1), share of them not see-through, how much their brightness varies}. */
    static float[] measure(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), step = Math.max(1, Math.max(w, h) / 48);
        double sum = 0, sq = 0;
        int n = 0, all = 0;
        for (int y = 0; y < h; y += step)
            for (int x = 0; x < w; x += step) {
                int p = b.getPixel(x, y);
                all++;
                if ((p >>> 24) < 128) continue;
                double l = (0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255)) / 255.0;
                sum += l;
                sq += l * l;
                n++;
            }
        if (n == 0) return new float[]{0.5f, 0f, 0f};
        double mean = sum / n;
        return new float[]{(float) mean, n / (float) all, (float) Math.sqrt(Math.max(0, sq / n - mean * mean))};
    }

    private static boolean unmetered(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo n = cm.getActiveNetworkInfo();
            return n != null && n.isConnected() && !cm.isActiveNetworkMetered();
        } catch (Exception e) {
            return false;
        }
    }

    private static JSONObject readChecked(Context c) {
        try {
            return new JSONObject(new String(readFile(new File(dir(c), "checked.json")), "UTF-8"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void writeChecked(Context c, JSONObject o) {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(dir(c), "checked.json"))) {
            out.write(o.toString().getBytes("UTF-8"));
        } catch (Exception ignored) {
        }
    }

    private static byte[] readFile(File f) throws java.io.IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            return Kit.readAll(in, 4_000_000);
        }
    }

    // ---- the iptv-org index: only the channels on the home screen ------------------------------------------

    /**
     * {"compact name|country" or "compact name|": logo address} for the names wanted, from the index kept on the
     * stick. iptv-org's lists are large (about 14 MB), so they are read as they arrive, only the wanted names are
     * kept, and they are read again only for a name not asked before, or once a month. "" for a name it has no logo for.
     */
    private static Map<String, String> index(Context c, Set<String> want) {
        Map<String, String> have = readIndex(c);
        File f = new File(dir(c), "index.tsv");
        Set<String> asked = new HashSet<>();
        for (String k : have.keySet()) asked.add(k.substring(0, k.indexOf('|')));
        boolean old = System.currentTimeMillis() - f.lastModified() > 30 * DAY;
        if (asked.containsAll(want) && !old) return have;
        if (System.currentTimeMillis() - lastBuild < 3600_000L) return have;    // tried within the hour
        lastBuild = System.currentTimeMillis();
        Set<String> names = new HashSet<>(want);
        names.addAll(asked);
        try {
            Map<String, String[]> ids = channels(names);            // id to {compact name, country}
            Map<String, String> logo = logos(ids.keySet());         // id to best logo address
            Map<String, String> out = new HashMap<>();
            for (String n : names) out.put(n + "|", "");
            for (Map.Entry<String, String[]> e : ids.entrySet()) {
                String url = logo.get(e.getKey());
                if (url == null) continue;
                out.put(e.getValue()[0] + "|" + e.getValue()[1], url);
                if (out.get(e.getValue()[0] + "|").isEmpty()) out.put(e.getValue()[0] + "|", url);
            }
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : out.entrySet()) sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write(sb.toString().getBytes("UTF-8"));
            }
            return out;
        } catch (Exception e) {
            Log.w(TAG, "index: " + e.getClass().getSimpleName());
            return have;
        }
    }

    private static volatile long lastBuild;

    private static Map<String, String> readIndex(Context c) {
        Map<String, String> m = new HashMap<>();
        try {
            for (String line : new String(readFile(new File(dir(c), "index.tsv")), "UTF-8").split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0 && line.indexOf('|') > 0) m.put(line.substring(0, tab), line.substring(tab + 1));
            }
        } catch (Exception ignored) {
        }
        return m;
    }

    private static JsonReader open(String url) throws Exception {
        HttpURLConnection h = Kit.openPicture(url, 10_000, 30_000, null, null);
        return new JsonReader(new InputStreamReader(new java.io.BufferedInputStream(h.getInputStream(), 32768), "UTF-8"));
    }

    /** iptv-org's channels whose name (or another name of theirs) is one wanted: id to {compact name, country}. */
    private static Map<String, String[]> channels(Set<String> want) throws Exception {
        Map<String, String[]> out = new HashMap<>();
        try (JsonReader r = open(IPTV_ORG_CHANNELS)) {
            r.beginArray();
            while (r.hasNext()) {
                String id = "", cc = "";
                List<String> names = new java.util.ArrayList<>();
                r.beginObject();
                while (r.hasNext()) {
                    String k = r.nextName();
                    if (r.peek() == JsonToken.NULL) {
                        r.nextNull();
                    } else if (k.equals("id")) {
                        id = r.nextString();
                    } else if (k.equals("country")) {
                        cc = r.nextString().toLowerCase(Locale.US);
                    } else if (k.equals("name")) {
                        names.add(r.nextString());
                    } else if (k.equals("alt_names") && r.peek() == JsonToken.BEGIN_ARRAY) {
                        r.beginArray();
                        while (r.hasNext()) names.add(r.nextString());
                        r.endArray();
                    } else {
                        r.skipValue();
                    }
                }
                r.endObject();
                for (String n : names) {
                    String k = compact(n);
                    if (want.contains(k)) {
                        out.put(id, new String[]{k, COUNTRIES.containsKey(cc) ? COUNTRIES.get(cc) : cc});
                        break;
                    }
                }
            }
        }
        return out;
    }

    /** The best logo iptv-org has for each of the channels: id to address. */
    private static Map<String, String> logos(Set<String> ids) throws Exception {
        Map<String, String> out = new HashMap<>();
        Map<String, Integer> score = new HashMap<>();
        if (ids.isEmpty()) return out;
        try (JsonReader r = open(IPTV_ORG_LOGOS)) {
            r.beginArray();
            while (r.hasNext()) {
                String ch = "", feed = null, format = null, url = "";
                boolean inUse = false;
                int w = 0, h = 0;
                r.beginObject();
                while (r.hasNext()) {
                    String k = r.nextName();
                    if (r.peek() == JsonToken.NULL) {
                        r.nextNull();
                    } else if (k.equals("channel")) {
                        ch = r.nextString();
                    } else if (k.equals("feed")) {
                        feed = r.nextString();
                    } else if (k.equals("format")) {
                        format = r.nextString();
                    } else if (k.equals("url")) {
                        url = r.nextString();
                    } else if (k.equals("in_use")) {
                        inUse = r.nextBoolean();
                    } else if (k.equals("width")) {
                        w = r.nextInt();
                    } else if (k.equals("height")) {
                        h = r.nextInt();
                    } else {
                        r.skipValue();
                    }
                }
                r.endObject();
                if (!ids.contains(ch) || !url.startsWith("http")) continue;
                int s = logoScore(format, feed, inUse, w, h);
                Integer was = score.get(ch);
                if (s >= 0 && (was == null || s > was)) {
                    score.put(ch, s);
                    out.put(ch, url);
                }
            }
        }
        return out;
    }

    // ---- league badges --------------------------------------------------------------------------------------

    private static File badgeFile(Context c, String url) {
        return new File(dir(c), "badge_" + Integer.toHexString(url.hashCode()) + ".png");
    }

    /** A league's badge kept on the stick, or null (then badgeFetch gets it, off the main thread). */
    static Bitmap badge(Context c, String url) {
        if (url == null || url.isEmpty()) return null;
        File f = badgeFile(c, url);
        return f.exists() && f.length() > 0 ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    /** Fetches and keeps a league's badge at badge size; true if it is kept now. Network: off the main thread. */
    static boolean badgeFetch(Context c, String url) {
        if (url == null || url.isEmpty() || badge(c, url) != null) return url != null && !url.isEmpty();
        Bitmap b = fetch(url, null);
        if (b == null) return false;
        try {
            float s = Math.min(48f / b.getWidth(), 48f / b.getHeight());
            Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)), Math.max(1, Math.round(b.getHeight() * s)), true);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(badgeFile(c, url))) {
                small.compress(Bitmap.CompressFormat.PNG, 100, o);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
