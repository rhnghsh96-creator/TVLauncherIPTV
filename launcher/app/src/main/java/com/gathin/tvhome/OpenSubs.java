package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Subtitles for films and episodes that have none, from OpenSubtitles (opensubtitles.com, REST API v1). Each profile
 * types its own API key into IPTV Settings on the TV (a free key gets 5 downloads a day; a paid one more). The key is
 * kept only with that profile on the stick and sent only to OpenSubtitles. Nothing is downloaded by itself: the
 * viewer picks a subtitle and confirms, seeing how many downloads are left today. A subtitle downloaded once is kept
 * on the stick for that film or episode, so it never costs a second download.
 */
final class OpenSubs {
    private OpenSubs() {
    }

    private static final String TAG = "OpenSubs";
    private static final String BASE = "https://api.opensubtitles.com/api/v1";
    /** OpenSubtitles asks every app to name itself. */
    private static final String AGENT = "TVHome v1.0";
    /** What a free key allows in a day. */
    static final int FREE_A_DAY = 5;

    /** The current profile's settings: each person has their own key. */
    private static SharedPreferences prefs(Context c) {
        return Profiles.prefs(c);
    }

    static boolean ready(Context c) {
        return !prefs(c).getString("os_key", "").trim().isEmpty();
    }

    /** Saves the key typed on the settings page (an empty box keeps the one saved). */
    static void saveTyped(Context c, String key) {
        if (!key.trim().isEmpty()) prefs(c).edit().putString("os_key", key.trim()).remove("os_left").remove("os_reset").apply();
    }

    static void forget(Context c) {
        prefs(c).edit().remove("os_key").remove("os_left").remove("os_reset").apply();
    }

    /**
     * How many downloads are left today, as OpenSubtitles said after the last one; -1 when not known yet (none
     * downloaded since the day's count started again).
     */
    static int left(Context c) {
        SharedPreferences p = prefs(c);
        long reset = p.getLong("os_reset", 0);
        if (reset == 0 || System.currentTimeMillis() >= reset) return -1;
        return p.getInt("os_left", -1);
    }

    /** "You have 3 of 5 left today" / "A free key gets 5 a day": for the question before a download. */
    static String leftWords(Context c) {
        int n = left(c);
        return n >= 0 ? "You have " + n + (n == 1 ? " download" : " downloads") + " left today"
                : "A free key gets " + FREE_A_DAY + " downloads a day (a paid key more)";
    }

    /** One subtitle that matched: {file id, its name, how many downloaded it, "hi" when it is for the hard of hearing}. */
    static List<String[]> search(Context c, String title, String year, int season, int episode, String lang) throws Exception {
        StringBuilder q = new StringBuilder(BASE + "/subtitles?order_by=download_count&languages=")
                .append(URLEncoder.encode(lang.isEmpty() ? "en" : lang, "UTF-8"))
                .append("&query=").append(URLEncoder.encode(title, "UTF-8"));
        if (season > 0 && episode > 0) q.append("&type=episode&season_number=").append(season).append("&episode_number=").append(episode);
        else {
            q.append("&type=movie");
            if (year != null && year.matches("\\d{4}")) q.append("&year=").append(year);
        }
        JSONArray data = new JSONObject(call(c, "GET", q.toString(), null)).optJSONArray("data");
        List<String[]> out = new ArrayList<>();
        for (int i = 0; data != null && i < data.length() && out.size() < 12; i++) {
            JSONObject at = data.getJSONObject(i).optJSONObject("attributes");
            if (at == null) continue;
            JSONArray files = at.optJSONArray("files");
            JSONObject f = files == null || files.length() == 0 ? null : files.optJSONObject(0);
            if (f == null) continue;
            String name = at.optString("release", "");
            if (name.isEmpty()) name = f.optString("file_name", "Subtitle");
            out.add(new String[]{String.valueOf(f.optLong("file_id")), name, String.valueOf(at.optInt("download_count")),
                    at.optBoolean("hearing_impaired") ? "hi" : ""});
        }
        return out;
    }

    /** The subtitle kept on the stick for a film or episode (by its key), or null. */
    static File saved(Context c, String itemKey) {
        File f = file(c, itemKey);
        return f.exists() && f.length() > 0 ? f : null;
    }

    private static File file(Context c, String itemKey) {
        File dir = new File(c.getFilesDir(), "subs");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, itemKey.replaceAll("[^A-Za-z0-9._-]", "_") + ".srt");
    }

    /**
     * Downloads one subtitle and keeps it for `itemKey`. Returns the file, or throws with words for the viewer (the
     * day's downloads used up, the key refused). Network: off the main thread.
     */
    static File download(Context c, String fileId, String itemKey) throws Exception {
        JSONObject r = new JSONObject(call(c, "POST", BASE + "/download", new JSONObject().put("file_id", Long.parseLong(fileId)).toString()));
        String link = r.optString("link", "");
        if (link.isEmpty()) {
            rememberLeft(c, r);
            String why = r.optString("message", "");
            throw new Exception(why.isEmpty() ? "OpenSubtitles gave no file" : why);
        }
        byte[] body = get(link);
        if (body.length == 0) throw new Exception("The subtitle file was empty");
        // Written beside the old one first and put in its place only when whole: a failed write never leaves half a
        // file, and a subtitle kept before stays until the new one is complete.
        File out = file(c, itemKey);
        File part = new File(out.getPath() + ".part");
        try (OutputStream o = new FileOutputStream(part)) {
            o.write(body);
        } catch (Exception e) {
            part.delete();
            throw e;
        }
        out.delete();
        if (!part.renameTo(out)) {
            part.delete();
            throw new Exception("The subtitle could not be kept on this TV");
        }
        rememberLeft(c, r);
        return out;
    }

    /** Keeps what OpenSubtitles said is left today, and when the count starts again (an hour from now if not said). */
    private static void rememberLeft(Context c, JSONObject r) {
        if (!r.has("remaining")) return;
        long reset = System.currentTimeMillis() + 3600_000L;
        String at = r.optString("reset_time_utc", "");
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            if (at.length() >= 19) reset = f.parse(at.substring(0, 19)).getTime();
        } catch (Exception ignored) {
        }
        prefs(c).edit().putInt("os_left", Math.max(0, r.optInt("remaining", 0))).putLong("os_reset", reset).apply();
    }

    /** Checks the key: "Key works" or what is wrong. Network: off the main thread. */
    static String check(Context c) {
        try {
            call(c, "GET", BASE + "/infos/formats", null);
            return "Key works   \u00B7   " + leftWords(c);
        } catch (Exception e) {
            return e.getMessage() == null ? "Could not reach OpenSubtitles" : e.getMessage();
        }
    }

    private static String call(Context c, String method, String address, String json) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(address).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(15_000);
        h.setRequestMethod(method);
        h.setRequestProperty("Api-Key", prefs(c).getString("os_key", "").trim());
        h.setRequestProperty("User-Agent", AGENT);
        h.setRequestProperty("Accept", "application/json");
        if (json != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = h.getOutputStream()) {
                o.write(json.getBytes("UTF-8"));
            }
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        String body = in == null ? "" : new String(Kit.readAll(in, 5_000_000), "UTF-8");
        h.disconnect();
        if (code == 401 || code == 403) throw new Exception("OpenSubtitles did not accept this key");
        if (code == 406 || code == 429) {
            String why = "";
            try {
                why = new JSONObject(body).optString("message", "");
            } catch (Exception ignored) {
            }
            throw new Exception(why.isEmpty() ? "Today's subtitle downloads are used up" : why);
        }
        if (code >= 400) throw new Exception("OpenSubtitles answered " + code);
        return body;
    }

    private static byte[] get(String address) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(address).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        h.setRequestProperty("User-Agent", AGENT);
        try (InputStream in = h.getInputStream()) {
            return Kit.readAll(in, 5_000_000);
        } finally {
            h.disconnect();
        }
    }

    /** The two-letter code OpenSubtitles uses for a language name or code ("english" → "en"). */
    static String code(String lang) {
        if (lang == null || lang.isEmpty()) return "en";
        String l = lang.toLowerCase(Locale.US);
        if (l.length() == 2) return l;
        for (Locale loc : Locale.getAvailableLocales())
            if (loc.getDisplayLanguage(Locale.US).equalsIgnoreCase(l) || l.equals(loc.getISO3Language())) return loc.getLanguage();
        return "en";
    }
}
