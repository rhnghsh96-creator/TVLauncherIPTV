package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.StatFs;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Weather, place and clocks: the data behind the line under the home clock, the Control Center's weather card
 * and footer, and the Today page.
 *
 * Place: either automatic (the approximate city of this internet connection, looked up at ipwho.is) or one the
 * owner picked (searched by name through Open-Meteo's geocoder). Weather: Open-Meteo, free and keyless; only the
 * latitude and longitude are sent. Everything is fetched when the home screen comes to the front and the last
 * copy is older than 30 minutes, kept in preferences, and shown from there meanwhile.
 */
final class Weather {

    private static final String TAG = "Weather";
    private static final String PREFS = "tvhome";
    private static final long MAX_AGE_MS = 30 * 60_000;
    private static final String SEP = "   ·   ";

    /**
     * One slot of forecast: a label ("3 PM", "Thu"), a WeatherIcon kind, and a temperature. A day's slot carries its
     * low as the fourth number; an hour's carries its chance of rain (or snow) in percent.
     */
    static final class Slot {
        final String label;
        final int kind, hi, lo;

        int rain() {
            return lo;
        }

        Slot(String label, int kind, int hi, int lo) {
            this.label = label;
            this.kind = kind;
            this.hi = hi;
            this.lo = lo;
        }
    }

    /** A place offered by the location search: the short name that is saved, and a fuller one for the list. */
    static final class Place {
        final String name, full;
        final double lat, lon;

        Place(String name, String full, double lat, double lon) {
            this.name = name;
            this.full = full;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private final Activity activity;
    private final float dp;
    private final ImageView nowIcon;
    private final TextView now, alert;
    private final LinearLayout homeLine;
    private final List<TextView> inks = new ArrayList<>();
    private volatile boolean fetching;
    private boolean warned, storm, nowBright;
    private Runnable onUpdate;

    Weather(Activity activity, FrameLayout root) {
        this.activity = activity;
        dp = activity.getResources().getDisplayMetrics().density;
        SharedPreferences p = prefs();
        if (!p.getBoolean("loc_pinned", false)) {
            // First run (or first run of this version): the place in person.xml, pinned. Automatic stays a choice
            // in the place picker; on this network it resolved to a neighbouring town.
            // A build with no place (a friend's TV, where we don't know the town) finds it from the network instead.
            String lat = activity.getString(R.string.weather_latitude).trim();
            if (lat.isEmpty()) p.edit().putBoolean("loc_pinned", true).remove("wx_at2").putString("loc_mode", "auto").apply();
            else p.edit().putBoolean("loc_pinned", true).remove("wx_at2").putString("loc_mode", "manual")
                    .putString("loc_lat", lat)
                    .putString("loc_lon", activity.getString(R.string.weather_longitude).trim())
                    .putString("loc_name", activity.getString(R.string.weather_place).trim()).apply();
        }
        if (!p.contains("clocks")) {
            p.edit().putString("clocks", activity.getString(R.string.second_clock_zone).trim()).apply();
        }

        // Under the clock: current conditions in one line. When rain, snow or storms are due within six hours the
        // line says so instead of the place, and turns amber (storms: orange-red).
        homeLine = new LinearLayout(activity);
        homeLine.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.setMargins(px(60), px(108), 0, 0);
        root.addView(homeLine, lp);
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        nowIcon = new ImageView(activity);
        row.addView(nowIcon, new LinearLayout.LayoutParams(px(24), px(24)));
        now = text(15, 0xF2FFFFFF);
        now.setSingleLine(true);                   // one line always: a wrapped second line would sit under Home's news line
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
        nlp.setMarginStart(px(8));
        row.addView(now, nlp);
        homeLine.addView(row, new LinearLayout.LayoutParams(-2, -2));   // its own width, not the column's (the news line under it may be narrower)
        alert = now;                               // the same line: kept as a name for the contrast picker
        showSaved();
    }

    /** The column under the clock (the weather line first): Home's news line goes under it, and fades with it. */
    LinearLayout homeColumn() {
        return homeLine;
    }

    /** Called (on the main thread) after new data arrives, so open cards can redraw. */
    void setOnUpdate(Runnable r) {
        onUpdate = r;
    }

    /** The line under the clock fades with the rest of the home screen (quiet mode, side pages). */
    void setHidden(boolean hidden, long ms) {
        homeLine.animate().alpha(hidden ? 0f : 1f).setDuration(ms).start();
    }

    /** Call from onResume. `force` ignores the 30-minute age (after the place changes). */
    /** Lite mode: the weather line is removed from the home screen and nothing is fetched. */
    void setLite(boolean lite) {
        homeLine.setVisibility(lite ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    /** A forced refresh asked for while another was running (the place just changed): run when that one ends. */
    private volatile boolean again;

    /** After a weather try, the soonest an unforced one may start again (offline, Home would otherwise retry each time). */
    private static final long RETRY_MS = 2 * 60_000;

    void refresh(boolean force) {
        if (MainActivity.lite(prefs())) return;
        if (fetching) {
            if (force) again = true;
            return;
        }
        // Weather saved by an older version lacks tomorrow, the sun and the air: it is fetched again at once.
        if (!force && System.currentTimeMillis() - prefs().getLong("wx_at2", 0) < MAX_AGE_MS && prefs().contains("wx_rise")) return;
        // Offline, every Home press would try again: after a try (good or not) wait two minutes unless forced.
        long now = System.currentTimeMillis();
        long lastTry = prefs().getLong("wx_try", 0);
        if (!force && now >= lastTry && now - lastTry < RETRY_MS) return;
        prefs().edit().putLong("wx_try", now).apply();
        fetching = true;
        // One profile's settings from start to end: a profile switch meanwhile cannot mix its place into them.
        final SharedPreferences p = prefs();
        Ui.work(() -> {
            try {
                if ("auto".equals(p.getString("loc_mode", "auto"))) locate(p);
                // No place known (the automatic lookup failed and nothing was saved): nothing to fetch, rather than
                // the weather of latitude 0, longitude 0 in the middle of the sea.
                if (p.getString("loc_lat", "").trim().isEmpty() || p.getString("loc_lon", "").trim().isEmpty()) return;
                SharedPreferences.Editor e = p.edit();
                fetchWeather(p, e);
                e.putLong("wx_at2", System.currentTimeMillis()).apply();
                fetchAir(p);
            } catch (Exception ex) {
                Log.w(TAG, "weather fetch failed: " + ex.getClass().getSimpleName());
            } finally {
                fetching = false;
                activity.runOnUiThread(() -> {
                    showSaved();
                    if (onUpdate != null) onUpdate.run();
                    if (again) {                 // the place changed while the old one was being fetched
                        again = false;
                        refresh(true);
                    }
                });
            }
        });
    }

    // ---- place -----------------------------------------------------------------------------------

    /** Automatic place: the approximate city of this internet connection. Keeps the saved place on failure. */
    private void locate(SharedPreferences p) {
        try {
            JSONObject j = new JSONObject(get("https://ipwho.is/"));
            if (!j.optBoolean("success", false)) return;
            p.edit().putString("loc_lat", String.valueOf(j.getDouble("latitude")))
                    .putString("loc_lon", String.valueOf(j.getDouble("longitude")))
                    .putString("loc_name", j.optString("city", "Here")).commit();
        } catch (Exception ex) {
            Log.w(TAG, "automatic place failed: " + ex.getClass().getSimpleName());
        }
    }

    static boolean isAutomatic(Context c) {
        return "auto".equals(Profiles.prefs(c).getString("loc_mode", "auto"));
    }

    static void useAutomatic(Context c) {
        Profiles.prefs(c).edit().putString("loc_mode", "auto").remove("wx_aqi").apply();     // the old place's air goes
    }

    static void usePlace(Context c, Place p) {
        Profiles.prefs(c).edit().putString("loc_mode", "manual")
                .putString("loc_lat", String.valueOf(p.lat)).putString("loc_lon", String.valueOf(p.lon))
                .putString("loc_name", p.name).remove("wx_aqi").apply();
    }

    /** Up to five places matching a name. Network call: run it off the main thread. */
    static List<Place> search(String name) throws Exception {
        List<Place> out = new ArrayList<>();
        JSONObject j = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=5&name="
                + URLEncoder.encode(name.trim(), "UTF-8")));
        JSONArray r = j.optJSONArray("results");
        for (int i = 0; r != null && i < r.length(); i++) {
            JSONObject o = r.getJSONObject(i);
            String label = o.getString("name"), region = o.optString("admin1", ""), country = o.optString("country_code", "");
            out.add(new Place(label, label + (region.isEmpty() ? "" : ", " + region) + (country.isEmpty() ? "" : ", " + country),
                    o.getDouble("latitude"), o.getDouble("longitude")));
        }
        return out;
    }

    // ---- weather ---------------------------------------------------------------------------------

    private boolean fahrenheit() {
        return !"celsius".equalsIgnoreCase(Person.weatherUnit);
    }

    private void fetchWeather(SharedPreferences p, SharedPreferences.Editor e) throws Exception {
        JSONObject j = new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + p.getString("loc_lat", "0")
                + "&longitude=" + p.getString("loc_lon", "0")
                + "&current=temperature_2m,weather_code,is_day"
                + "&daily=temperature_2m_max,temperature_2m_min,weather_code,sunrise,sunset"
                + "&hourly=temperature_2m,precipitation_probability,weather_code,is_day"
                + "&forecast_days=5&timezone=auto&temperature_unit=" + (fahrenheit() ? "fahrenheit" : "celsius")));
        long offsetMs = j.optLong("utc_offset_seconds", 0) * 1000L;
        e.putLong("wx_off", offsetMs);                 // the place's own clock, for the rain words
        // And its time zone by name ("America/New_York"), whose rules know the clock changes: the offset is only
        // right until the next one, and the rain hour can be a day ahead.
        String tz = trustedZone(j.optString("timezone", ""), offsetMs, System.currentTimeMillis());
        e.putString("wx_tz", tz);
        TimeZone zone = zoneOf(tz, offsetMs);
        JSONObject cur = j.getJSONObject("current"), daily = j.getJSONObject("daily"), hourly = j.getJSONObject("hourly");
        JSONArray times = hourly.getJSONArray("time"), codes = hourly.getJSONArray("weather_code"),
                prob = hourly.getJSONArray("precipitation_probability"), temps = hourly.getJSONArray("temperature_2m"),
                light = hourly.getJSONArray("is_day");
        JSONArray days = daily.getJSONArray("time"), hi = daily.getJSONArray("temperature_2m_max"),
                lo = daily.getJSONArray("temperature_2m_min"), dcodes = daily.getJSONArray("weather_code");

        e.putInt("wx_temp", (int) Math.round(cur.getDouble("temperature_2m")))
                .putInt("wx_kind", WeatherIcon.kindOf(cur.getInt("weather_code")) + (cur.optInt("is_day", 1) == 0 ? WeatherIcon.NIGHT : 0))
                .putInt("wx_hi", (int) Math.round(hi.getDouble(0))).putInt("wx_lo", (int) Math.round(lo.getDouble(0)));

        String hourNow = cur.getString("time").substring(0, 13);
        int[] kinds = new int[times.length()], probs = new int[times.length()];
        for (int i = 0; i < times.length(); i++) {
            kinds[i] = WeatherIcon.kindOf(codes.getInt(i));
            probs[i] = prob.isNull(i) ? 0 : prob.getInt(i);
        }
        StringBuilder hs = new StringBuilder();
        String rain = "";
        for (int i = 0; i < times.length(); i++) {
            if (!times.getString(i).startsWith(hourNow)) continue;
            // The coming hours, starting with the next full hour; each with its chance of rain.
            for (int k = i + 1; k < Math.min(i + 9, times.length()); k++) {
                if (hs.length() > 0) hs.append(';');
                hs.append(clock(times.getString(k))).append(',')
                        .append(kinds[k] + (light.optInt(k, 1) == 0 ? WeatherIcon.NIGHT : 0))
                        .append(',').append(Math.round(temps.getDouble(k))).append(',').append(probs[k]);
            }
            // The first hour in the next day with rain, snow or storms likely: one finding, used by the home line,
            // the hourly strip and the Daily Brief. Saved as kind, the hour's time (ms), its chance.
            int k = rainStart(kinds, probs, i, 24);
            if (k >= 0) rain = kinds[k] + "," + placeMs(times.getString(k), zone) + "," + probs[k];
            break;
        }
        e.putString("wx_hours", hs.toString()).putString("wx_rain", rain).remove("wx_alert");

        // The coming days. Each day's icon is its most common weather between 7 AM and 7 PM.
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US), out = new SimpleDateFormat("EEE", Locale.US);
        StringBuilder ds = new StringBuilder();
        for (int d = 1; d < days.length(); d++) {
            String day = days.getString(d);
            int[] count = new int[7];
            for (int i = 0; i < times.length(); i++) {
                String t = times.getString(i);
                if (!t.startsWith(day)) continue;
                int hour = Integer.parseInt(t.substring(11, 13));
                if (hour >= 7 && hour <= 19) count[WeatherIcon.kindOf(codes.getInt(i))]++;
            }
            int best = WeatherIcon.kindOf(dcodes.getInt(d));
            for (int k = 0; k < count.length; k++) if (count[k] > count[best]) best = k;
            if (ds.length() > 0) ds.append(';');
            ds.append(d == 1 ? "Tomorrow" : out.format(in.parse(day))).append(',').append(best).append(',')
                    .append(Math.round(hi.getDouble(d))).append(',').append(Math.round(lo.getDouble(d)));
        }
        e.putString("wx_days", ds.toString());
        String rise = clock(daily.getJSONArray("sunrise").getString(0)), set = clock(daily.getJSONArray("sunset").getString(0));
        e.putString("wx_sun", "Sun  " + rise + "  –  " + set).putString("wx_rise", rise).putString("wx_set", set);
        // Tomorrow in a few words: its high and low, and when rain (or snow, or storms) is likely, else its sky.
        if (days.length() > 1) {
            String day = days.getString(1), when = "";
            int first = -1;
            for (int i = 0; i < times.length() && first < 0; i++) {
                String t = times.getString(i);
                int hour = t.startsWith(day) ? Integer.parseInt(t.substring(11, 13)) : -1;
                if (hour >= 6 && hour <= 22 && (kinds[i] == WeatherIcon.STORM || probs[i] >= 50)) first = i;
            }
            int sky = WeatherIcon.kindOf(dcodes.getInt(1));
            if (first >= 0) when = tomorrowWords(kinds[first], clock(times.getString(first)));
            else when = WeatherIcon.name(sky).toLowerCase(Locale.US);
            e.putString("wx_tomorrow", Math.round(hi.getDouble(1)) + "," + Math.round(lo.getDouble(1)) + "," + when);
        }
    }

    /** "2026-11-25T17:32" -> "5:32 PM" (":00" dropped). */
    /** Air quality now (US AQI), from Open-Meteo's free air-quality service. Kept as it was on failure. */
    private void fetchAir(SharedPreferences p) {
        try {
            JSONObject j = new JSONObject(get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + p.getString("loc_lat", "0")
                    + "&longitude=" + p.getString("loc_lon", "0") + "&current=us_aqi"));
            JSONObject cur = j.optJSONObject("current");
            if (cur != null && !cur.isNull("us_aqi")) p.edit().putInt("wx_aqi", cur.getInt("us_aqi")).apply();
        } catch (Exception ex) {
            Log.w(TAG, "air quality fetch failed: " + ex.getClass().getSimpleName());
        }
    }

    /** The first hour from `from`, within `hours`, with storms, or rain or snow at 50% or more; -1 if none. */
    static int rainStart(int[] kinds, int[] probs, int from, int hours) {
        for (int k = Math.max(0, from); k < Math.min(from + hours, kinds.length); k++)
            if (kinds[k] == WeatherIcon.STORM || probs[k] >= 50) return k;
        return -1;
    }

    /** "rain after 3 PM", "snow after 9 AM", "storms after 6 PM". */
    static String tomorrowWords(int kind, String clock) {
        return (kind == WeatherIcon.STORM ? "storms" : kind == WeatherIcon.SNOW ? "snow" : "rain") + " after " + clock;
    }

    /** "Good", "Moderate", "Poor", "Unhealthy", "Very unhealthy" for a US AQI value. */
    static String airWords(int aqi) {
        return aqi <= 50 ? "Good" : aqi <= 100 ? "Moderate" : aqi <= 150 ? "Poor" : aqi <= 200 ? "Unhealthy" : "Very unhealthy";
    }

    /** A colour for the air: green, yellow, orange, red, purple. */
    static int airColor(int aqi) {
        return aqi <= 50 ? 0xFF4CD27A : aqi <= 100 ? 0xFFFFD60A : aqi <= 150 ? 0xFFFF9F0A : aqi <= 200 ? 0xFFFF453A : 0xFFBF5AF2;
    }

    /** "2026-11-27T21:00", a time on the place's clock, as ms. */
    static long placeMs(String iso, TimeZone zone) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
        f.setTimeZone(zone);
        return f.parse(iso).getTime();
    }

    /**
     * The place's time zone: by its name when the forecast gave one Android knows, else the fixed offset it gave
     * (right until the place's next clock change).
     */
    /**
     * The zone name, or "" when the stick's own rules for it disagree with the forecast's offset right now: an old
     * Fire OS can have stale rules (Brazil, Mexico, Egypt dropped or moved their clock changes), and the forecast's
     * offset is the true one at fetch time.
     */
    static String trustedZone(String name, long offsetMs, long nowMs) {
        if (name == null || name.isEmpty()) return "";
        TimeZone z = TimeZone.getTimeZone(name);
        return z.getID().equals(name) && z.getOffset(nowMs) == offsetMs ? name : "";
    }

    static TimeZone zoneOf(String name, long offsetMs) {
        if (name != null && !name.isEmpty()) {
            TimeZone z = TimeZone.getTimeZone(name);
            if (z.getID().equals(name)) return z;           // an unknown name comes back as "GMT"
        }
        return new java.util.SimpleTimeZone((int) offsetMs, "place");
    }

    private static String clock(String iso) {
        int h = Integer.parseInt(iso.substring(11, 13)), m = Integer.parseInt(iso.substring(14, 16));
        String ap = h < 12 ? "AM" : "PM";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return m == 0 ? h12 + " " + ap : String.format(Locale.US, "%d:%02d %s", h12, m, ap);
    }

    // ---- what the cards read ---------------------------------------------------------------------

    boolean hasData() {
        return prefs().contains("wx_temp");
    }

    int temp() {
        return prefs().getInt("wx_temp", 0);
    }

    int kind() {
        return prefs().getInt("wx_kind", 0);
    }

    int high() {
        return prefs().getInt("wx_hi", 0);
    }

    int low() {
        return prefs().getInt("wx_lo", 0);
    }

    /** For README screenshots only (set over adb): the place the line under the clock names, until the app restarts. */
    static String demoPlace;

    String place() {
        if (demoPlace != null) return demoPlace;
        return prefs().getString("loc_name", "");
    }

    /** Rain due: {kind, time in ms, chance}, or null when none is due in the next day (or it is over). */
    int[] rainKindChance() {
        long[] r = rainRaw();
        return r == null ? null : new int[]{(int) r[0], (int) r[2]};
    }

    long rainAt() {
        long[] r = rainRaw();
        return r == null ? 0 : r[1];
    }

    private long[] rainRaw() {
        String[] f = prefs().getString("wx_rain", "").split(",");
        if (f.length != 3) return null;
        try {
            long at = Long.parseLong(f[1]);
            if (at + 2 * 3600_000L < System.currentTimeMillis()) return null;     // long past: the next fetch will say more
            return new long[]{Integer.parseInt(f[0]), at, Integer.parseInt(f[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The weather place's own time zone (the forecast's hours are the place's, wherever the stick is). */
    TimeZone placeZone() {
        if (!prefs().contains("wx_off")) return TimeZone.getDefault();
        return zoneOf(prefs().getString("wx_tz", ""), prefs().getLong("wx_off", 0));
    }

    /** "9 PM" at the weather place. */
    String placeHour(long at) {
        SimpleDateFormat f = new SimpleDateFormat("h a", Locale.US);
        f.setTimeZone(placeZone());
        return f.format(new Date(at));
    }

    /** "Rain around 9 PM", "Snow now", "Storms around 6 PM": rain due within the next six hours; "" if none. */
    String warning() {
        long at = rainAt();
        int[] kc = rainKindChance();
        if (kc == null || at - System.currentTimeMillis() > 6 * 3600_000L) return "";
        return rainWords(kc[0], at, System.currentTimeMillis(), true, placeZone());
    }

    /** "Rain from 9 PM" (or "Rain now") when rain is due before midnight; "" if not. For the Daily Brief. */
    String rainToday() {
        long at = rainAt();
        int[] kc = rainKindChance();
        if (kc == null) return "";
        java.util.Calendar end = java.util.Calendar.getInstance(placeZone());     // midnight at the place
        end.set(java.util.Calendar.HOUR_OF_DAY, 23);
        end.set(java.util.Calendar.MINUTE, 59);
        if (at > end.getTimeInMillis()) return "";
        return rainWords(kc[0], at, System.currentTimeMillis(), false, placeZone());
    }

    boolean stormDue() {
        int[] kc = rainKindChance();
        return kc != null && kc[0] == WeatherIcon.STORM && !warning().isEmpty();
    }

    /** "Rain around 9 PM" / "Rain from 9 PM", or "Rain now" once the hour has come. */
    static String rainWords(int kind, long at, long now, boolean around) {
        return rainWords(kind, at, now, around, TimeZone.getDefault());
    }

    static String rainWords(int kind, long at, long now, boolean around, TimeZone zone) {
        String what = kind == WeatherIcon.STORM ? "Storms" : kind == WeatherIcon.SNOW ? "Snow" : "Rain";
        if (at <= now) return what + " now";
        SimpleDateFormat f = new SimpleDateFormat("h a", Locale.US);
        f.setTimeZone(zone);
        String t = f.format(new java.util.Date(at));
        return what + (around ? " around " : " from ") + t;
    }

    /** {high, low, words} for tomorrow, or null. */
    String[] tomorrow() {
        String[] f = prefs().getString("wx_tomorrow", "").split(",", 3);
        return f.length == 3 ? f : null;
    }

    String sunrise() {
        return prefs().getString("wx_rise", "");
    }

    String sunset() {
        return prefs().getString("wx_set", "");
    }

    /** US AQI now, or -1 if not known. */
    int air() {
        return prefs().getInt("wx_aqi", -1);
    }

    List<Slot> hours() {
        return slots(prefs().getString("wx_hours", ""));
    }

    List<Slot> days() {
        return slots(prefs().getString("wx_days", ""));
    }

    private static List<Slot> slots(String saved) {
        List<Slot> out = new ArrayList<>();
        for (String s : saved.split(";")) {
            String[] f = s.split(",");
            if (f.length != 4) continue;
            try {
                out.add(new Slot(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    // ---- clocks ----------------------------------------------------------------------------------

    /** World clocks the owner can switch on: a short label and a tz database name. */
    static final String[][] CLOCKS = {
            {"India", "Asia/Kolkata"}, {"London", "Europe/London"}, {"New York", "America/New_York"},
            {"Chicago", "America/Chicago"}, {"Los Angeles", "America/Los_Angeles"}, {"Toronto", "America/Toronto"},
            {"Paris", "Europe/Paris"}, {"Dubai", "Asia/Dubai"}, {"Singapore", "Asia/Singapore"},
            {"Hong Kong", "Asia/Hong_Kong"}, {"Tokyo", "Asia/Tokyo"}, {"Sydney", "Australia/Sydney"}};

    static List<String> clockZones(Context c) {
        String saved = Profiles.prefs(c).getString("clocks", "");
        List<String> out = new ArrayList<>();
        for (String z : saved.split(",")) if (!z.trim().isEmpty()) out.add(z.trim());
        return out;
    }

    /** Plain comma join (String.join needs Android 8; the older stick runs Android 7.1). */
    private static String joinComma(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String s : parts) sb.append(sb.length() == 0 ? "" : ",").append(s);
        return sb.toString();
    }

    /** As many clocks as fit on one line at the foot of the Control Center. */
    static final int MAX_CLOCKS = 3;

    static void toggleClock(Context c, String zone) {
        List<String> z = clockZones(c);
        if (!z.remove(zone) && z.size() < MAX_CLOCKS) z.add(zone);
        Profiles.prefs(c).edit().putString("clocks", joinComma(z)).apply();
    }

    /** "India 3:18 AM Thu   ·   London 9:48 PM Wed" for the clocks that are switched on. */
    String clocksLine() {
        StringBuilder sb = new StringBuilder();
        List<String> zones = clockZones(activity);
        String today = new SimpleDateFormat("EEE", Locale.US).format(new Date());
        for (String zone : zones.subList(0, Math.min(MAX_CLOCKS, zones.size()))) {
            String label = zone;
            for (String[] c : CLOCKS) if (c[1].equals(zone)) label = c[0];
            SimpleDateFormat f = new SimpleDateFormat("h:mm a EEE", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone(zone));
            if (sb.length() > 0) sb.append(SEP);
            // The weekday only when it differs from the day here, which keeps three clocks on one line.
            String t = f.format(new Date());
            sb.append(label).append("  ").append(t.endsWith(today) ? t.substring(0, t.length() - 4) : t);
        }
        return sb.toString();
    }

    /** Clocks, sun times and device status as lines of text, for the Control Center's footer. */
    String deviceStatus() {
        StringBuilder sb = new StringBuilder();
        try {
            ConnectivityManager cm = (ConnectivityManager) activity.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            boolean online = ni != null && ni.isConnected();
            if (ni != null && ni.getType() == ConnectivityManager.TYPE_WIFI) {
                WifiInfo wi = ((WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE))
                        .getConnectionInfo();
                String ssid = wi == null ? "" : String.valueOf(wi.getSSID()).replace("\"", "");
                sb.append("Wi-Fi").append(ssid.isEmpty() || ssid.contains("unknown") ? "" : " " + ssid);
            } else {
                sb.append(ni != null ? "Ethernet" : "No network");
            }
            if (!online) sb.append("  ·  Offline");          // being online is the normal case and goes unsaid
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            sb.append("  ·  ").append(String.format(Locale.US, "%.1f GB free", fs.getAvailableBytes() / 1e9));
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            ((ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
            sb.append("  ·  ").append("RAM ").append(mi.availMem / (1024 * 1024)).append(" MB free");
        } catch (Exception e) {
            Log.w(TAG, "status failed: " + e.getClass().getSimpleName());
        }
        return sb.toString();
    }

    // ---- the line under the home clock -----------------------------------------------------------

    /** Saved weather older than this is not shown under the clock: a temperature from last night reads as now. */
    private static final long SHOW_AGE_MS = 3 * 60 * 60_000L;

    void refreshLine() {
        showSaved();
    }

    private void showSaved() {
        // Offline for hours, each failed try comes back here: the old line goes rather than stand as today's.
        long age = System.currentTimeMillis() - prefs().getLong("wx_at2", 0);
        boolean has = hasData() && age >= 0 && age < SHOW_AGE_MS;
        String warn = has ? warning() : "";
        String line = has ? temp() + "°   " + WeatherIcon.name(kind()) + (!warn.isEmpty() ? SEP + warn : place().isEmpty() ? "" : SEP + place()) : "";
        now.setText(line);
        homeLine.post(homeLine::requestLayout);    // a change made during a layout pass is otherwise measured late
        nowIcon.setImageDrawable(has ? new WeatherIcon(kind()) : null);
        ((View) now.getParent()).setVisibility(has ? View.VISIBLE : View.GONE);
        warned = !warn.isEmpty();
        storm = warned && stormDue();
        // The colour: the warning's (deepened on a bright photo), else the ink the contrast picker chose last.
        if (warned) now.setTextColor(storm ? (nowBright ? 0xFFB3261E : 0xFFFF7A59) : (nowBright ? 0xFF9A5B00 : 0xFFFFC857));
        else now.setTextColor(nowBright ? 0xF2101216 : 0xF2FFFFFF);
    }

    /**
     * Picks each text's colour from the wallpaper behind it (white on dark areas, near-black on bright ones).
     * `small` is the wallpaper scaled down; `extra` are other home-screen texts to treat the same way.
     */
    void applyContrast(android.graphics.Bitmap small, View root, TextView... extra) {
        List<TextView> all = new ArrayList<>(inks);
        all.addAll(Arrays.asList(extra));
        int[] rootAt = new int[2], at = new int[2];
        root.getLocationOnScreen(rootAt);
        float rw = Math.max(1, root.getWidth()), rh = Math.max(1, root.getHeight());
        for (TextView v : all) {
            if (v.getWidth() == 0) continue;
            v.getLocationOnScreen(at);
            int x0 = clamp((int) ((at[0] - rootAt[0]) / rw * small.getWidth()), small.getWidth());
            int x1 = clamp((int) ((at[0] - rootAt[0] + v.getWidth()) / rw * small.getWidth()), small.getWidth());
            int y0 = clamp((int) ((at[1] - rootAt[1]) / rh * small.getHeight()), small.getHeight());
            int y1 = clamp((int) ((at[1] - rootAt[1] + v.getHeight()) / rh * small.getHeight()), small.getHeight());
            double sum = 0;
            int n = 0;
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    int c = small.getPixel(x, y);
                    sum += (0.2126 * (c >> 16 & 0xff) + 0.7152 * (c >> 8 & 0xff) + 0.0722 * (c & 0xff)) / 255.0;
                    n++;
                }
            }
            // The home screen darkens the photo: about 70% at the top, 20% in the middle, 40% at the bottom.
            float fy = (y0 + y1) / 2f / small.getHeight();
            float scrim = fy < 0.5f ? 0.70f - fy * 1.0f : 0.20f + (fy - 0.5f) * 0.40f;
            boolean bright = sum / Math.max(1, n) * (1 - scrim) > 0.52;
            int alpha = v.getCurrentTextColor() & 0xFF000000;
            // A warning keeps its colour, deepened on a bright photo (amber, or orange-red for storms).
            if (v == alert) nowBright = bright;
            if (v == alert && warned) v.setTextColor(storm ? (bright ? 0xFFB3261E : 0xFFFF7A59) : (bright ? 0xFF9A5B00 : 0xFFFFC857));
            else v.setTextColor(alpha | (bright ? 0x101216 : 0xFFFFFF));
            v.setShadowLayer(bright ? 6f : 8f, 0f, 1f, bright ? 0x59FFFFFF : 0x99000000);
        }
    }

    private static int clamp(int v, int size) {
        return Math.max(0, Math.min(size - 1, v));
    }

    // ---- plumbing --------------------------------------------------------------------------------

    private TextView text(int sp, int color) {
        TextView v = new TextView(activity);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setLetterSpacing(0.04f);
        v.setShadowLayer(8f, 0f, 1f, 0x99000000);
        inks.add(v);
        return v;
    }

    private int px(int d) {
        return (int) (d * dp);
    }

    static String get(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) tvhome");
        // Public answers only come this way (see Kit.netCache). Always asked again (scores, prices and news must be
        // fresh), but with the kept copy's date and tag, so an unchanged answer comes back as a short "not modified".
        c.setUseCaches(true);
        c.setRequestProperty("Cache-Control", "no-cache");
        try (InputStream in = c.getInputStream()) {
            return new String(Kit.readCapped(in, 16_000_000), "UTF-8");   // news feeds come this way too: none is near this
        } finally {
            c.disconnect();
        }
    }

    private SharedPreferences prefs() {
        return Profiles.prefs(activity);
    }
}
