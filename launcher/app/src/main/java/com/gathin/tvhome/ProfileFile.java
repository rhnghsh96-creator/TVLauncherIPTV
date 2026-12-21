package com.gathin.tvhome;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * One profile as a file, to take to a TV in another home: its own settings and its lists, and nothing of this
 * TV's IPTV account, PINs or keys. The pure part (what is kept, the file's text, reading it back) lives here so
 * it can be tested; ProfileMove does the writing and reading on the stick.
 *
 * The file is plain JSON:
 * {"format": "tvhome-profile", "version": 1, "made": "...", "profile": {"id", "name"},
 *  "settings": {key: [type, value]}, "library": {title id: [...]}}
 * Types are those of the settings file: "s" text, "b" yes/no, "i" whole number, "l" long number, "f" decimal,
 * "S" a set of texts.
 */
final class ProfileFile {

    static final String FORMAT = "tvhome-profile";
    static final int VERSION = 1;

    /**
     * The settings that travel, by exact name. Read from what each feature writes (grep of .putString(" etc.):
     * they describe the person, not this TV. The library goes separately (see library in the file).
     */
    static final String[] KEYS = {
            // Lists and what they draw on (Library, Charts, Franchise, Taste, Today)
            "people",            // followed people
            "sets_followed",     // followed collections
            "started",           // series opened in an app, for the pick-up reminder
            "marks_since",
            // Encore (Charts): what the lists show
            "hide_watched", "movies_on", "chart_minutes", "chart_released", "chart_seasons", "chart_wide",
            // Prelude (Today): news and markets
            "today_on", "news_keywords", "topic_markets", "topic_papers", "market_symbols",
            // Sports
            "sport_teams", "sport_on", "sport_auto", "sport_leagues",
            // IPTV, this person's side of it (never the account: that is another settings file)
            "iptv_fav",          // favourites
            "iptv_seen",         // where each title was left: Continue Watching
            "iptv_quick_lang", "iptv_audio_lang", "iptv_sub_lang", "iptv_previews", "iptv_scores_fill",
            "iptv_picture",      // the picture type chosen for films and live TV
            "iptv_ask", "iptv_asked", // "did you like it?" still to ask, and already answered
            "home_channels",     // channels pinned on the home screen
            // The home screen's look and layout
            "dock", "grid_order", "hidden_extra", "to_home", "to_utilities", "wallpaper_folder", "wallpaper_mode",
            "night_hour", "quiet_mode", "quiet_seconds", "clocks",
    };

    /** The settings that travel, by the start of their name: one setting per country, service, title and so on. */
    static final String[] PREFIXES = {
            "chart_country_", "chart_svc_", "cat_",      // Encore's countries, services and categories
            "country_", "topic_", "src_",                // Prelude's countries, topics and chosen papers
            "iptv_order",                                // each IPTV list's sort order
            "iptv_track_", "iptv_skips_", "iptv_intro_", // per title: chosen audio and subtitles, skip marks
            "iptv_look_",                                // per series/film: subtitle size and timing, picture type
            "x_", "tick_style",                          // Extras switches, the theme, the navigation sound
    };

    /**
     * Never carried, even if a name above would match: the account, PINs, keys and anything that names them. A
     * second fence behind the allow-list, in case a feature one day writes such a key under an allowed prefix.
     * (Not carried either, simply by not being listed: weather, location, news and chart caches, recent apps,
     * the OpenSubtitles key "os_key", device switches such as "home_watch" and "redirect_boot".)
     */
    private static final String[] NEVER = {"pass", "user", "server", "token", "secret", "os_key", "pin_", "kid_pin", "_pin"};

    /** The key that marks a profile made from a file, holding the id it had on the TV it came from. */
    static final String IMPORTED_FROM = "imported_from";

    private ProfileFile() {
    }

    // ---- what is kept ------------------------------------------------------------------------------------

    static boolean allowed(String key) {
        if (key == null || key.isEmpty()) return false;
        String low = key.toLowerCase(java.util.Locale.ROOT);
        for (String n : NEVER) if (low.contains(n)) return false;
        for (String k : KEYS) if (k.equals(key)) return true;
        for (String p : PREFIXES) if (key.startsWith(p) && key.length() > p.length()) return true;
        return "iptv_order".equals(key);
    }

    /** The allowed settings of a settings file, sorted by name, with their types (see the class comment). */
    static Map<String, Object[]> filter(Map<String, ?> all) {
        Map<String, Object[]> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!allowed(e.getKey())) continue;
            String type = typeOf(e.getValue());
            if (type != null) out.put(e.getKey(), new Object[]{type, e.getValue()});
        }
        return out;
    }

    private static String typeOf(Object v) {
        return v instanceof String ? "s" : v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l"
                : v instanceof Float ? "f" : v instanceof Set ? "S" : null;
    }

    // ---- keeping the account out -------------------------------------------------------------------------

    /**
     * The texts that must never be in the file: the IPTV server (whole and its host), user name and password,
     * and any other key. Short ones (under 4 characters) are left out: they would match ordinary words.
     */
    static List<String> secrets(String... raw) {
        List<String> out = new ArrayList<>();
        for (String s : raw) {
            if (s == null) continue;
            s = s.trim();
            if (s.length() >= 4) out.add(s);
            String host = hostOf(s);
            if (host != null && host.length() >= 4 && !out.contains(host)) out.add(host);
        }
        return out;
    }

    /** "http://host:8080/x" gives "host"; null when it does not look like an address. */
    static String hostOf(String s) {
        int at = s.indexOf("://");
        if (at < 0) return null;
        String rest = s.substring(at + 3);
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        String host = rest.substring(rest.lastIndexOf('@', end) + 1, end);     // without "user:password@"
        int port = host.indexOf(':');
        return port < 0 ? host : host.substring(0, port);
    }

    static boolean names(String text, List<String> secrets) {
        if (text == null) return false;
        for (String s : secrets) if (text.contains(s)) return true;
        return false;
    }

    /**
     * A setting's value with every trace of a secret taken out, or null to leave the setting behind. Lists kept
     * as JSON text (Continue Watching, home channels) keep their entries: only the texts naming a secret (a logo
     * on the IPTV server, say) are blanked.
     */
    static Object scrub(Object value, List<String> secrets) {
        if (value instanceof String) {
            String s = (String) value;
            if (!names(s, secrets)) return s;
            Object parsed;
            try {
                parsed = Json.parse(s);
            } catch (IllegalArgumentException notJson) {
                return null;
            }
            if (!(parsed instanceof Map) && !(parsed instanceof List)) return null;
            return Json.write(clean(parsed, secrets));
        }
        if (value instanceof Set) {
            Set<String> out = new TreeSet<>();
            for (Object o : (Set<?>) value) if (o instanceof String && !names((String) o, secrets)) out.add((String) o);
            return out;
        }
        return value;
    }

    /** A parsed JSON value with texts naming a secret blanked, and object keys naming one dropped. */
    static Object clean(Object v, List<String> secrets) {
        if (v instanceof String) return names((String) v, secrets) ? "" : v;
        if (v instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object o : (List<?>) v) out.add(clean(o, secrets));
            return out;
        }
        if (v instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!names((String) e.getKey(), secrets)) out.put((String) e.getKey(), clean(e.getValue(), secrets));
            }
            return out;
        }
        return v;
    }

    /**
     * The library with texts naming a secret as a whole word blanked. Its ids are kept, and a secret inside a
     * longer word does not count: a short user name or password ("1234") would otherwise drop titles (tm123456)
     * and blank years and scores.
     */
    static Object cleanLibrary(Object v, List<String> secrets) {
        if (v instanceof String) return namesWord((String) v, secrets) ? "" : v;
        if (v instanceof List) {
            List<Object> out = new ArrayList<>();
            for (Object o : (List<?>) v) out.add(cleanLibrary(o, secrets));
            return out;
        }
        if (v instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) out.put((String) e.getKey(), cleanLibrary(e.getValue(), secrets));
            return out;
        }
        return v;
    }

    /** Whether `text` holds a secret with no letter or digit right before or after it. */
    static boolean namesWord(String text, List<String> secrets) {
        if (text == null) return false;
        for (String s : secrets) {
            for (int at = text.indexOf(s); at >= 0; at = text.indexOf(s, at + 1)) {
                int end = at + s.length();
                boolean before = at > 0 && Character.isLetterOrDigit(text.charAt(at - 1));
                boolean after = end < text.length() && Character.isLetterOrDigit(text.charAt(end));
                if (!before && !after) return true;
            }
        }
        return false;
    }

    // ---- the file ----------------------------------------------------------------------------------------

    /** What a file holds once read. */
    static final class Contents {
        String id = "", name = "", made = "";
        /** Allowed settings only, as values ready for the settings file (String, Boolean, Integer, Long, Float, Set). */
        final Map<String, Object> settings = new TreeMap<>();
        /** The library as JSON text, as the settings file keeps it. */
        String library = "{}";
    }

    /**
     * The file's text. `settings` come from filter(); `library` is the profile's library as stored (JSON text).
     * Everything is scrubbed of `secrets` on the way.
     */
    static String encode(String id, String name, String made, Map<String, Object[]> settings, String library, List<String> secrets) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("format", FORMAT);
        file.put("version", (long) VERSION);
        file.put("made", made);
        Map<String, Object> who = new LinkedHashMap<>();
        who.put("id", id);
        who.put("name", name);
        file.put("profile", who);
        file.put("settings", typed(settings, secrets));
        file.put("library", libraryOf(library, secrets));
        return Json.write(file);
    }

    /** What changes when the profile changes: the file without its date, for telling whether to write again. */
    static String fingerprint(String text) {
        int made = text.indexOf("\"made\":");
        int end = made < 0 ? -1 : text.indexOf(",\"profile\"", made);
        String body = made < 0 || end < 0 ? text : text.substring(0, made) + text.substring(end + 1);
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(body.hashCode());
        }
    }

    private static Map<String, Object> typed(Map<String, Object[]> settings, List<String> secrets) {
        Map<String, Object> out = new TreeMap<>();
        for (Map.Entry<String, Object[]> e : settings.entrySet()) {
            if (!allowed(e.getKey()) || names(e.getKey(), secrets)) continue;
            Object v = scrub(e.getValue()[1], secrets);
            if (v == null) continue;
            List<Object> pair = new ArrayList<>();
            pair.add(e.getValue()[0]);
            if (v instanceof Set) pair.add(new ArrayList<>(new TreeSet<>((Set<?>) v)));
            else if (v instanceof Integer) pair.add((long) (Integer) v);
            else if (v instanceof Float) pair.add((double) (Float) v);
            else pair.add(v);
            out.put(e.getKey(), pair);
        }
        return out;
    }

    private static Object libraryOf(String library, List<String> secrets) {
        try {
            Object lib = Json.parse(library == null || library.isEmpty() ? "{}" : library);
            if (lib instanceof Map) return cleanLibrary(lib, secrets);
        } catch (IllegalArgumentException ignored) {
        }
        return new LinkedHashMap<String, Object>();
    }

    /** Reads a file's text. Throws IllegalArgumentException with a line for the owner when it cannot be used. */
    static Contents decode(String text) {
        Object root;
        try {
            root = Json.parse(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The file is damaged or incomplete (" + e.getMessage() + "). Copy it again.");
        }
        if (!(root instanceof Map) || !FORMAT.equals(((Map<?, ?>) root).get("format"))) {
            throw new IllegalArgumentException("This is not a profile file from this home screen.");
        }
        Map<?, ?> file = (Map<?, ?>) root;
        Object v = file.get("version");
        if (!(v instanceof Long) || (Long) v != VERSION) {
            throw new IllegalArgumentException("This file is format version " + v + "; this TV reads version " + VERSION
                    + ". Update the home screen app on both TVs to the same version.");
        }
        Contents c = new Contents();
        Object who = file.get("profile");
        if (who instanceof Map) {
            c.id = text(((Map<?, ?>) who).get("id"));
            c.name = text(((Map<?, ?>) who).get("name"));
        }
        c.made = text(file.get("made"));
        Object settings = file.get("settings");
        if (settings instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) settings).entrySet()) {
                String key = (String) e.getKey();
                Object value = allowed(key) ? value(e.getValue()) : null;    // a hand-edited file gets no further
                if (value != null) c.settings.put(key, value);
            }
        }
        Object lib = file.get("library");
        if (lib != null && !(lib instanceof Map)) throw new IllegalArgumentException("The file's library is damaged. Copy it again.");
        c.library = lib == null ? "{}" : Json.write(lib);
        return c;
    }

    private static String text(Object o) {
        return o instanceof String ? (String) o : "";
    }

    /** A [type, value] pair as a value for the settings file, or null when it does not fit its type. */
    static Object value(Object pair) {
        if (!(pair instanceof List) || ((List<?>) pair).size() != 2) return null;
        Object t = ((List<?>) pair).get(0), v = ((List<?>) pair).get(1);
        if ("s".equals(t) && v instanceof String) return v;
        if ("b".equals(t) && v instanceof Boolean) return v;
        if ("i".equals(t) && v instanceof Long && (Long) v == (int) (long) (Long) v) return (int) (long) (Long) v;
        if ("l".equals(t) && v instanceof Long) return v;
        if ("f".equals(t) && v instanceof Number) return ((Number) v).floatValue();
        if ("S".equals(t) && v instanceof List) {
            Set<String> set = new java.util.HashSet<>();
            for (Object o : (List<?>) v) if (o instanceof String) set.add((String) o);
            return set;
        }
        return null;
    }

    /** The file's name: profile-<id>-<yyyyMMdd>.json, or with "latest" for the copy kept fresh. */
    static String fileName(String id, String day) {
        return "profile-" + id.replaceAll("[^A-Za-z0-9_]", "") + "-" + day + ".json";
    }

    /**
     * Of the files `names`, profile `id`'s dated copies beyond the newest `keep`: the fresh copy is written again
     * every day the profile changes, and each one would otherwise stay for good. The latest copy is never named.
     */
    static List<String> staleCopies(String id, String[] names, int keep) {
        String head = fileName(id, "");
        head = head.substring(0, head.length() - ".json".length());
        List<String> dated = new ArrayList<>();
        if (names != null) {
            for (String n : names) {
                if (n != null && n.startsWith(head) && n.matches(java.util.regex.Pattern.quote(head) + "\\d{8}\\.json")) dated.add(n);
            }
        }
        java.util.Collections.sort(dated);
        return new ArrayList<>(dated.subList(0, Math.max(0, dated.size() - keep)));
    }

    // ---- a small JSON reader and writer --------------------------------------------------------------------

    /**
     * JSON without Android: objects are Maps (in file order), arrays Lists, numbers Long or Double, plus String,
     * Boolean and null. Kept here so the file can be checked by the unit tests, which have no org.json.
     */
    static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s;
        }

        static Object parse(String text) {
            if (text == null) throw new IllegalArgumentException("empty");
            Json j = new Json(text);
            j.space();
            Object v = j.value();
            j.space();
            if (j.i != text.length()) throw j.bad("text after the end");
            return v;
        }

        private IllegalArgumentException bad(String what) {
            return new IllegalArgumentException(what + " at character " + i);
        }

        private void space() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private Object value() {
            if (i >= s.length()) throw bad("unexpected end");
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (s.startsWith("true", i)) {
                i += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", i)) {
                i += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", i)) {
                i += 4;
                return null;
            }
            return number();
        }

        private Map<String, Object> object() {
            Map<String, Object> out = new LinkedHashMap<>();
            i++;
            space();
            if (i < s.length() && s.charAt(i) == '}') {
                i++;
                return out;
            }
            while (true) {
                space();
                if (i >= s.length() || s.charAt(i) != '"') throw bad("expected a name");
                String k = string();
                space();
                if (i >= s.length() || s.charAt(i) != ':') throw bad("expected ':'");
                i++;
                space();
                out.put(k, value());
                space();
                if (i >= s.length()) throw bad("unexpected end");
                char c = s.charAt(i++);
                if (c == '}') return out;
                if (c != ',') throw bad("expected ',' or '}'");
            }
        }

        private List<Object> array() {
            List<Object> out = new ArrayList<>();
            i++;
            space();
            if (i < s.length() && s.charAt(i) == ']') {
                i++;
                return out;
            }
            while (true) {
                space();
                out.add(value());
                space();
                if (i >= s.length()) throw bad("unexpected end");
                char c = s.charAt(i++);
                if (c == ']') return out;
                if (c != ',') throw bad("expected ',' or ']'");
            }
        }

        private String string() {
            StringBuilder sb = new StringBuilder();
            i++;
            while (true) {
                if (i >= s.length()) throw bad("unfinished text");
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (i >= s.length()) throw bad("unfinished text");
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 > s.length()) throw bad("unfinished \\u");
                        try {
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        } catch (NumberFormatException x) {
                            throw bad("bad \\u");
                        }
                        i += 4;
                        break;
                    default: sb.append(e);          // \" \\ \/
                }
            }
        }

        private Object number() {
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(start, i);
            if (n.isEmpty()) throw bad("unexpected '" + s.charAt(i) + "'");
            try {
                if (n.indexOf('.') < 0 && n.indexOf('e') < 0 && n.indexOf('E') < 0) return Long.parseLong(n);
                return Double.parseDouble(n);
            } catch (NumberFormatException x) {
                throw bad("bad number");
            }
        }

        static String write(Object v) {
            StringBuilder sb = new StringBuilder();
            write(sb, v);
            return sb.toString();
        }

        private static void write(StringBuilder sb, Object v) {
            if (v == null) sb.append("null");
            else if (v instanceof String) quote(sb, (String) v);
            else if (v instanceof Boolean || v instanceof Long || v instanceof Integer) sb.append(v);
            else if (v instanceof Number) {
                double d = ((Number) v).doubleValue();
                sb.append(Double.isNaN(d) || Double.isInfinite(d) ? "0" : String.valueOf(d));
            } else if (v instanceof Map) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    quote(sb, String.valueOf(e.getKey()));
                    sb.append(':');
                    write(sb, e.getValue());
                }
                sb.append('}');
            } else if (v instanceof Collection) {
                sb.append('[');
                boolean first = true;
                for (Object o : (Collection<?>) v) {
                    if (!first) sb.append(',');
                    first = false;
                    write(sb, o);
                }
                sb.append(']');
            } else quote(sb, String.valueOf(v));
        }

        private static void quote(StringBuilder sb, String s) {
            sb.append('"');
            for (int k = 0; k < s.length(); k++) {
                char c = s.charAt(k);
                if (c == '"' || c == '\\') sb.append('\\').append(c);
                else if (c == '\n') sb.append("\\n");
                else if (c == '\t') sb.append("\\t");
                else if (c == '\r') sb.append("\\r");
                else if (c < 0x20 || c == 0x2028 || c == 0x2029) sb.append(String.format("\\u%04x", (int) c));
                else sb.append(c);
            }
            sb.append('"');
        }
    }
}
