package com.gathin.tvhome;

import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Connections between titles in Encore: remakes and originals, other adaptations of the same book, the same
 * creator, the same faces, the same setting, subject or award, and the viewer's own threads (what several liked
 * titles share). Encore's catalogue (JustWatch) knows none of this, so it comes from Wikidata's public query
 * service, like Franchise's series and studios, and is matched to the catalogue by IMDb id (Charts.byImdb).
 *
 * A title costs one Wikidata question (factsQuery: everything it is connected by, with how many titles share each
 * thing); a connection's own list is one more question, asked when it is opened. Remakes and shared faces come
 * with the first answer. Answers are kept for the run and on the stick, a few hundred at most. Every network
 * call here is slow: off the main thread.
 */
final class Connections {

    private static final String TAG = "Connections";

    // What a connection is, most worth showing first (the order the capsules are offered in).
    static final String REMAKE = "remake", SOURCE = "source", CREATOR = "creator", SUBJECT = "subject", SETTING = "setting",
            AWARD = "award", FACES = "faces", COMPOSER = "composer", WRITER = "writer", THREAD = "thread";

    /** What every thread's words start with ("You keep watching: revenge stories"). */
    static final String THREAD_WORDS = "You keep watching: ";
    /** How long what Wikidata said is trusted before it is asked again. */
    private static final long MAX_AGE_MS = 14L * 24 * 3600_000;
    /** Threads are worked out again at most once a day (or when the liked titles change). */
    private static final long THREADS_AGE_MS = 24L * 3600_000;
    /** The most titles a connection's list holds. */
    static final int MOST = 60;
    /** The most capsules on a title's page. */
    static final int CAPSULES = 4;
    /** Settings, subjects and the source are only worth a capsule when this many other titles share them. */
    private static final int OTHERS_FOR_SETTING = 4, OTHERS_FOR_SUBJECT = 2;
    /** How alike two casts must be for "Same faces": shared / sqrt(cast here * cast there). */
    private static final double FACES_SCORE = 0.08;
    /** The most liked titles a thread is looked for in, and how many must share it. */
    private static final int MOST_LIKED = 100, THREAD_MIN = 3, MOST_THREADS = 6;

    /** The only awards worth a capsule: {Wikidata id, how the capsule names it}. The first a title won is shown. */
    static final String[][] AWARDS = {
            {"Q102427", "Best Picture"}, {"Q179808", "the Palme d'Or"}, {"Q139184", "BAFTA Best Film"},
            {"Q989438", "Emmy, Best Drama Series"}, {"Q2110156", "Emmy, Best Comedy Series"},
            {"Q1011509", "Golden Globe, Best Drama"}, {"Q670282", "Golden Globe, Best Musical or Comedy"},
            {"Q1255198", "Golden Globe, Best TV Drama"}, {"Q596294", "Golden Globe, Best TV Comedy"}};

    /** What a source is called after its name, from its kinds in Wikidata: {words in a kind, what it is called}. */
    private static final String[][] FORMS = {
            {"graphic novel", "graphic novel"}, {"novella", "novella"}, {"novel", "novel"}, {"short story", "short story"},
            {"manga", "manga"}, {"comic", "comic"}, {"musical", "musical"}, {"opera", "opera"}, {"play", "play"},
            {"video game", "video game"}, {"fairy tale", "fairy tale"}, {"poem", "poem"}, {"memoir", "memoir"},
            {"character", "character"}, {"book", "book"}, {"literary work", "book"}, {"written work", "book"}};

    // A place's kinds say whether it is specific enough: a city or a region, never a country, continent or planet.
    private static final Pattern CITY = Pattern.compile("\\b(city|town|village|capital|metropolis|megacity|municipality|borough|commune|comune|human settlement|neighbou?rhood|county seat)\\b");
    private static final Pattern REGION = Pattern.compile("\\b(state|province|prefecture|region|county|territory|island|mountain range|valley|desert|peninsula|lieutenancy area)\\b");
    private static final Pattern WIDE = Pattern.compile("\\b(country|sovereign state|continent|planet|part of the world|empire|colonial power|ocean|fictional)\\b");
    // A period must be a decade or an era (a war, the interwar years), not a century.
    private static final Pattern PERIOD = Pattern.compile("\\b(decade|historical period|era|war|age|epoch|dynasty|period)\\b");
    private static final Pattern TOO_LONG = Pattern.compile("\\b(century|millennium)\\b");
    private static final Pattern QID = Pattern.compile("Q\\d+"), IMDB = Pattern.compile("tt\\d+");

    private Connections() {
    }

    // ---- what is handed to the pages ------------------------------------------------------------------------

    /** One capsule: what kind of connection, the words on it ("Remake of: Oldboy (2003)"), and its list's key. */
    static final class Connection {
        final String kind, label, key;

        Connection(String kind, String label, String key) {
            this.kind = kind;
            this.label = label;
            this.key = key;
        }
    }

    /** Everything a title is connected by. */
    static final class Facts {
        /** Its connections, the most worth showing first. */
        final List<Connection> all = new ArrayList<>();
        /** The titles of "Remakes & originals" as {IMDb id, name, date}, in release order, this one among them. */
        final List<String[]> remakes = new ArrayList<>();
        /** Those of the remakes made in another language than this one (Drishyam in Hindi, of the Malayalam one). */
        final List<String[]> versions = new ArrayList<>();
        /** Its spin-offs (Better Call Saul, of Breaking Bad) as {IMDb id, name, date}, in release order. */
        final List<String[]> spinoffs = new ArrayList<>();
        /** The titles with the same faces as {IMDb id, name, date}, in release order. */
        final List<String[]> faces = new ArrayList<>();
        /** The IMDb id of the original among the remakes (the earliest), or "". */
        String original = "";

        /** The capsules for the title's page: at most four. */
        List<Connection> top() {
            return all.size() > CAPSULES ? new ArrayList<>(all.subList(0, CAPSULES)) : all;
        }

        /** The connection of a kind, or null. */
        Connection of(String kind) {
            for (Connection c : all) if (c.kind.equals(kind)) return c;
            return null;
        }
    }

    // ---- pure pieces (unit-tested) ---------------------------------------------------------------------------

    /** "1995-06-30T00:00:00Z" as "1995"; "" when there is none. */
    static String year(String date) {
        return date != null && date.length() >= 4 && Character.isDigit(date.charAt(0)) ? date.substring(0, 4) : "";
    }

    private static String day(String date) {
        return date != null && date.length() >= 10 ? date.substring(0, 10) : "";
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean any(Pattern p, List<String> kinds) {
        if (kinds != null) for (String k : kinds) if (p.matcher(k.toLowerCase(Locale.US)).find()) return true;
        return false;
    }

    /** A place a title is set in that is specific enough to share: a city or region, not a country or a planet. */
    static boolean placeOk(List<String> kinds) {
        return !any(WIDE, kinds) && (any(CITY, kinds) || any(REGION, kinds));
    }

    static boolean isCity(List<String> kinds) {
        return !any(WIDE, kinds) && any(CITY, kinds);
    }

    /** A period specific enough to share: a decade or an era, not a century. */
    static boolean periodOk(List<String> kinds) {
        return any(PERIOD, kinds) && !any(TOO_LONG, kinds);
    }

    static boolean isDecade(List<String> kinds) {
        return kinds != null && kinds.contains("decade");
    }

    /** What a source is, in a word ("novel", "play", "manga"), from its kinds; "book" when nothing fits better. */
    static String form(List<String> kinds) {
        String f = formOrNone(kinds);
        return f.isEmpty() ? "book" : f;
    }

    /** As form, but "" when no kind says what it is (Avengers, a superhero team, is no book). */
    static String formOrNone(List<String> kinds) {
        for (String[] f : FORMS) {
            Pattern p = Pattern.compile("\\b" + f[0] + "\\b");
            if (any(p, kinds)) return f[1];
        }
        return "";
    }

    /** "Same source: Dune (novel)", or "Same source: Avengers" when what it is is not known. */
    static String sourceLabel(String name, List<String> kinds) {
        String f = formOrNone(kinds);
        return "Same source: " + name + (f.isEmpty() ? "" : " (" + f + ")");
    }

    /** A subject too wide to share: "20th century" (Stranger Things), "2nd millennium". */
    static boolean tooWide(String subject) {
        return subject != null && TOO_LONG.matcher(subject.toLowerCase(Locale.US)).find();
    }

    /** "Set in: …" for a place, a period, or both ("1940s Washington, D.C.", "London in the interwar period"). */
    static String setting(String place, String period, List<String> periodKinds) {
        if (period == null || period.isEmpty()) return place;
        boolean decade = isDecade(periodKinds), named = Character.isUpperCase(period.charAt(0));
        if (place == null || place.isEmpty()) return decade || !named ? "the " + period : period;
        if (decade) return period + " " + place;
        return place + (named ? " during " : " in the ") + period;
    }

    /** How alike two casts are: how many they share for the size of each. */
    static double facesScore(int shared, int castHere, int castThere) {
        int a = castHere > 0 ? castHere : castThere, b = castThere > 0 ? castThere : castHere;
        return a <= 0 || b <= 0 ? 0 : shared / Math.sqrt((double) a * b);
    }

    private static String award(String id) {
        for (String[] a : AWARDS) if (a[0].equals(id)) return a[1];
        return null;
    }

    private static int awardRank(String id) {
        for (int i = 0; i < AWARDS.length; i++) if (AWARDS[i][0].equals(id)) return i;
        return AWARDS.length;
    }

    /** One thing a title is connected by: {kind as asked, Wikidata id, name, how many titles share it (this one too)}. */
    private static final class Shared {
        final String kind, id, name;
        final int n;
        String extra = "";

        Shared(String kind, String id, String name, int n) {
            this.kind = kind;
            this.id = id;
            this.name = name;
            this.n = n;
        }
    }

    /** A title it is linked to: {IMDb id, name, date, how it is linked ("up", "down", "side"), shared, cast}. */
    private static final class Linked {
        final String imdb, name, date, how;
        int shared, cast;
        /** Its languages as Wikidata ids, space separated ("" when not known). */
        String langs = "";

        Linked(String imdb, String name, String date, String how) {
            this.imdb = imdb;
            this.name = name;
            this.date = date;
            this.how = how;
        }
    }

    /**
     * Everything a title (IMDb id `imdb`) is connected by, from the rows {k, v, name, n, oi, od, x} of the facts
     * question (see factsQuery; the first row is the header). Each kind gives at most one capsule, in the order
     * of the kinds above, so the page stays light.
     */
    static Facts facts(List<String[]> rows, String imdb) {
        Map<String, List<String>> kinds = new HashMap<>();
        Set<String> dated = new HashSet<>(), auteurs = new HashSet<>();
        Map<String, String[]> best = new HashMap<>();
        List<Shared> shared = new ArrayList<>();
        Map<String, Linked> linked = new LinkedHashMap<>();
        List<Linked> faces = new ArrayList<>();
        String[] self = {imdb, "", ""};
        String selfLangs = "";
        int cast = 0;
        for (int i = 1; i < rows.size(); i++) {
            String[] r = padded(rows.get(i));
            String k = r[0], v = Franchise.qid(r[1]), name = r[2].trim();
            switch (k) {
                case "self":
                    self = new String[]{imdb, name, day(r[5])};
                    cast = parseInt(r[6]);
                    break;
                case "lang":
                    selfLangs = r[6].trim();
                    break;
                case "up":
                case "down":
                case "side":
                case "spin":
                case "spunfrom":
                    // A title linked two ways counts as the closest: a spin-off before a remake before a sibling.
                    if (IMDB.matcher(r[4]).matches() && !imdb.equals(r[4]) && !name.isEmpty()
                            && (!linked.containsKey(r[4]) || closeness(k) > closeness(linked.get(r[4]).how))) {
                        Linked l = new Linked(r[4], name, day(r[5]), k);
                        l.langs = r[6].trim();
                        linked.put(r[4], l);
                    }
                    break;
                case "faces":
                    if (!IMDB.matcher(r[4]).matches() || name.isEmpty()) break;
                    Linked f = new Linked(r[4], name, day(r[5]), k);
                    f.shared = parseInt(r[3]);
                    f.cast = parseInt(r[6]);
                    faces.add(f);
                    break;
                case "class":
                    if (!kinds.containsKey(v)) kinds.put(v, new ArrayList<String>());
                    if (!name.isEmpty() && !kinds.get(v).contains(name)) kinds.get(v).add(name);
                    break;
                case "dated":
                    dated.add(v);
                    break;
                case "auteur":
                    auteurs.add(v);
                    break;
                case "best":
                    // The best-known other title of each creator; this one does not count.
                    if (IMDB.matcher(r[4]).matches() && !imdb.equals(r[4]) && !r[6].trim().isEmpty() && !best.containsKey(v))
                        best.put(v, new String[]{r[4], r[6].trim()});
                    break;
                default:
                    if (!QID.matcher(v).matches() || (name.isEmpty() && !"both".equals(k))) break;
                    Shared s = new Shared(k, v, name, parseInt(r[3]));
                    s.extra = r[6].trim();
                    shared.add(s);
            }
        }
        Facts out = new Facts();
        remakes(out, self, linked, selfLangs);
        source(out, shared, kinds);
        String creator = creator(out, shared, best, auteurs);
        subject(out, shared, dated);
        setting(out, shared, kinds);
        award(out, shared);
        faces(out, faces, cast, imdb);
        smallLinks(out, shared, creator);
        return out;
    }

    /** How close a link is: a spin-off (either way) before a remake (either way) before a sibling remake. */
    private static int closeness(String how) {
        return "spin".equals(how) || "spunfrom".equals(how) ? 2 : "side".equals(how) ? 0 : 1;
    }

    /**
     * "Remake of: Oldboy (2003)", "Based on: Infernal Affairs (2002)", "Remade as: Oldboy (2013)". Spin-offs are
     * kept apart (they are not the same story told again), and so are the remakes in another language.
     */
    private static void remakes(Facts out, String[] self, Map<String, Linked> linked, String selfLangs) {
        Linked up = null, down = null, sameDown = null;
        // A title with no language in Wikidata speaks that of its spin-offs (Breaking Bad: that of Better Call Saul).
        if (selfLangs.isEmpty()) for (Linked l : linked.values()) if (closeness(l.how) == 2 && !l.langs.isEmpty()) selfLangs = l.langs;
        List<String[]> spins = new ArrayList<>(), all = new ArrayList<>(), versions = new ArrayList<>();
        all.add(self);
        for (Linked l : linked.values()) {
            String[] t = {l.imdb, l.name, l.date};
            if ("spin".equals(l.how)) spins.add(t);
            if (closeness(l.how) == 2) continue;
            all.add(t);
            if (otherLanguage(selfLangs, l.langs)) versions.add(t);
            if ("up".equals(l.how) && (up == null || earlier(l.date, up.date))) up = l;
            if ("down".equals(l.how) && (down == null || earlier(l.date, down.date))) down = l;
            if ("down".equals(l.how) && Franchise.plain(l.name).equals(Franchise.plain(self[1])) && (sameDown == null || earlier(l.date, sameDown.date))) sameDown = l;
        }
        sortByRelease(spins);
        out.spinoffs.addAll(spins);
        if (up == null && down == null) return;
        sortByRelease(all);
        sortByRelease(versions);
        out.remakes.addAll(all);
        out.versions.addAll(versions);
        out.original = all.get(0)[2].isEmpty() ? "" : all.get(0)[0];
        String label;
        if (up != null) label = (Franchise.plain(up.name).equals(Franchise.plain(self[1])) ? "Remake of: " : "Based on: ") + named(up.name, up.date);
        else label = "Remade as: " + named(sameDown != null ? sameDown.name : down.name, sameDown != null ? sameDown.date : down.date);
        out.all.add(new Connection(REMAKE, label, "remakes:" + self[0]));
    }

    /** True when two titles' languages (Wikidata ids, space separated) are both known and share none. */
    static boolean otherLanguage(String here, String there) {
        if (here == null || there == null || here.trim().isEmpty() || there.trim().isEmpty()) return false;
        List<String> mine = new ArrayList<>();
        for (String l : here.trim().split("\\s+")) mine.add(language(l));
        for (String l : there.trim().split("\\s+")) if (mine.contains(language(l))) return false;
        return true;
    }

    /** American and British English (as Wikidata sometimes has them) are English. */
    private static String language(String id) {
        return "Q7976".equals(id) || "Q7979".equals(id) ? "Q1860" : id;
    }

    /** "Oldboy (2003)", or the name alone when the year is not known. */
    static String named(String name, String date) {
        String y = year(date);
        return y.isEmpty() ? name : name + " (" + y + ")";
    }

    /** True when date `a` is known and before `b` (or `b` is not known). */
    private static boolean earlier(String a, String b) {
        if (a.isEmpty()) return false;
        return b.isEmpty() || a.compareTo(b) < 0;
    }

    /** Titles {IMDb id, name, date} in release order; those with no date last. */
    static void sortByRelease(List<String[]> titles) {
        Collections.sort(titles, (x, y) -> {
            if (x[2].isEmpty() != y[2].isEmpty()) return x[2].isEmpty() ? 1 : -1;
            return x[2].compareTo(y[2]);
        });
    }

    /**
     * "Same source: Dune (novel)": a book, play or character (anything without an IMDb id) that other titles were
     * also made from. One other is enough unless that one is already among the remakes.
     */
    private static void source(Facts out, List<Shared> shared, Map<String, List<String>> kinds) {
        Shared pick = null;
        for (Shared s : shared) if (SOURCE.equals(s.kind) && (pick == null || s.n > pick.n)) pick = s;
        if (pick == null) return;
        int others = pick.n - 1;
        if (others < 1 || (others < 2 && !out.remakes.isEmpty())) return;
        out.all.add(new Connection(SOURCE, sourceLabel(pick.name, kinds.get(pick.id)), "s:" + pick.id));
    }

    /**
     * "From the creator of Breaking Bad": the series' creator; else a series' producer or a film's writer with at
     * least three titles (one who also directed it before one who wrote more). Named by their best-known other
     * title. Returns the person's id, or null.
     */
    private static String creator(Facts out, List<Shared> shared, Map<String, String[]> best, Set<String> auteurs) {
        Shared pick = most(shared, "creator", 2);
        String word = "creator", key = "c:";
        if (pick == null) {
            pick = most(shared, "producer", 3);
            word = "producer";
            key = "p:";
        }
        if (pick == null) {
            for (Shared s : shared) if ("writer".equals(s.kind) && auteurs.contains(s.id) && s.n >= 3 && (pick == null || s.n > pick.n)) pick = s;
            if (pick == null) pick = most(shared, "writer", 3);
            word = "writer";
            key = "w:";
        }
        if (pick == null) return null;
        String[] b = best.get(pick.id);
        out.all.add(new Connection(CREATOR, b != null ? "From the " + word + " of " + b[1] : "More from " + pick.name, key + pick.id));
        return pick.id;
    }

    /** Of the things of a kind, the one most titles share, when at least `least` do (this one too); or null. */
    private static Shared most(List<Shared> shared, String kind, int least) {
        Shared pick = null;
        for (Shared s : shared) if (kind.equals(s.kind) && s.n >= least && (pick == null || s.n > pick.n)) pick = s;
        return pick;
    }

    /** "About: Apollo program": an event, war, programme or person (something with a date), shared by others. */
    private static void subject(Facts out, List<Shared> shared, Set<String> dated) {
        Shared pick = null;
        for (Shared s : shared)
            if (SUBJECT.equals(s.kind) && dated.contains(s.id) && !tooWide(s.name) && s.n - 1 >= OTHERS_FOR_SUBJECT && (pick == null || s.n > pick.n)) pick = s;
        if (pick != null) out.all.add(new Connection(SUBJECT, "About: " + pick.name, "about:" + pick.id));
    }

    /**
     * "Set in: Albuquerque", "Set in: the 1860s", "Set in: 1940s Washington, D.C.": a place and a period together
     * when enough titles share both; else the more specific of a city (a region when there is none) and a period.
     */
    private static void setting(Facts out, List<Shared> shared, Map<String, List<String>> kinds) {
        Map<String, String> names = new HashMap<>();
        for (Shared s : shared) names.put(s.id, s.name);
        Shared both = null;
        for (Shared s : shared) {
            if (!"both".equals(s.kind) || s.n - 1 < OTHERS_FOR_SETTING || !names.containsKey(s.extra)) continue;
            if (!placeOk(kinds.get(s.id)) || !periodOk(kinds.get(s.extra))) continue;
            // A decade reads best ("1940s Washington, D.C."); else the most specific.
            boolean decade = isDecade(kinds.get(s.extra)), had = both != null && isDecade(kinds.get(both.extra));
            if (both == null || (decade && !had) || (decade == had && s.n < both.n)) both = s;
        }
        if (both != null) {
            out.all.add(new Connection(SETTING, "Set in: " + setting(names.get(both.id), names.get(both.extra), kinds.get(both.extra)),
                    "inat:" + both.id + ":" + both.extra));
            return;
        }
        Shared city = null, region = null, period = null;
        for (Shared s : shared) {
            if (s.n - 1 < OTHERS_FOR_SETTING) continue;
            List<String> k = kinds.get(s.id);
            if ("place".equals(s.kind) && isCity(k)) city = smaller(city, s);
            else if ("place".equals(s.kind) && placeOk(k)) region = smaller(region, s);
            else if ("period".equals(s.kind) && periodOk(k)) period = smaller(period, s);
        }
        Shared place = city != null ? city : region;
        if (place != null && (period == null || place.n <= period.n))
            out.all.add(new Connection(SETTING, "Set in: " + place.name, "in:" + place.id));
        else if (period != null)
            out.all.add(new Connection(SETTING, "Set in: " + setting(null, period.name, kinds.get(period.id)), "at:" + period.id));
    }

    /** The one fewer titles share (the more specific). */
    private static Shared smaller(Shared had, Shared s) {
        return had == null || s.n < had.n ? s : had;
    }

    /** "Also won: Best Picture": the first of the major awards it won, when another title won it too. */
    private static void award(Facts out, List<Shared> shared) {
        Shared pick = null;
        for (Shared s : shared)
            if (AWARD.equals(s.kind) && award(s.id) != null && s.n > 1 && (pick == null || awardRank(s.id) < awardRank(pick.id))) pick = s;
        if (pick != null) out.all.add(new Connection(AWARD, "Also won: " + award(pick.id), "won:" + pick.id));
    }

    /**
     * "Same faces": titles sharing three or more of its cast, and enough of it for the size of both casts (a long
     * crime series shares guest actors with everything). The twenty most alike, in release order; two at least.
     */
    private static void faces(Facts out, List<Linked> faces, int cast, String imdb) {
        List<Linked> alike = new ArrayList<>();
        for (Linked f : faces) if (f.shared >= 3 && facesScore(f.shared, cast, f.cast) >= FACES_SCORE) alike.add(f);
        Collections.sort(alike, (x, y) -> Double.compare(facesScore(y.shared, cast, y.cast), facesScore(x.shared, cast, x.cast)));
        if (alike.size() < 2) return;
        List<String[]> list = new ArrayList<>();
        for (int i = 0; i < alike.size() && i < 20; i++) list.add(new String[]{alike.get(i).imdb, alike.get(i).name, alike.get(i).date});
        sortByRelease(list);
        out.faces.addAll(list);
        out.all.add(new Connection(FACES, "Same faces", "faces:" + imdb));
    }

    /** "Music by Hans Zimmer" and "Written by Stefan Zweig": small links, last. */
    private static void smallLinks(Facts out, List<Shared> shared, String creator) {
        Shared music = most(shared, "composer", 3);
        if (music != null) out.all.add(new Connection(COMPOSER, "Music by " + music.name, "m:" + music.id));
        Shared writer = null;
        for (Shared s : shared)
            if ("writer".equals(s.kind) && s.n >= 2 && !s.id.equals(creator) && (writer == null || s.n > writer.n)) writer = s;
        if (writer != null) out.all.add(new Connection(WRITER, "Written by " + writer.name, "w:" + writer.id));
    }

    /**
     * The viewer's threads, from the rows {k, v, name, n} of the threads question (see threadsQuery): a creator,
     * writer, setting, subject or source that at least three liked titles share, the most shared first, six at
     * most. Worded "You keep watching: revenge stories".
     */
    static List<Connection> threads(List<String[]> rows) {
        Map<String, List<String>> kinds = new HashMap<>();
        List<Shared> shared = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            String[] r = padded(rows.get(i));
            String v = Franchise.qid(r[1]), name = r[2].trim();
            if ("class".equals(r[0])) {
                if (!kinds.containsKey(v)) kinds.put(v, new ArrayList<String>());
                if (!name.isEmpty()) kinds.get(v).add(name);
            } else if (QID.matcher(v).matches() && !name.isEmpty() && parseInt(r[3]) >= THREAD_MIN) {
                shared.add(new Shared(r[0], v, name, parseInt(r[3])));
            }
        }
        Collections.sort(shared, (x, y) -> y.n != x.n ? y.n - x.n : x.name.compareTo(y.name));
        List<Connection> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Shared s : shared) {
            if (out.size() >= MOST_THREADS || ids.contains(s.id)) continue;
            String[] t = thread(s, kinds.get(s.id));
            if (t == null) continue;
            ids.add(s.id);
            out.add(new Connection(THREAD, THREAD_WORDS + t[0], t[1] + s.id));
        }
        return out;
    }

    /** A thread's words and its list's key prefix, or null when the thing is too broad to be one. */
    private static String[] thread(Shared s, List<String> kinds) {
        switch (s.kind) {
            case "creator":
                return new String[]{s.name, "c:"};
            case "writer":
                return new String[]{s.name, "w:"};
            case "place":
                return placeOk(kinds) ? new String[]{"stories set in " + s.name, "in:"} : null;
            case "period":
                return periodOk(kinds) ? new String[]{"stories set " + (isDecade(kinds) || Character.isLowerCase(s.name.charAt(0)) ? "in the " : "during ") + s.name, "at:"} : null;
            case "subject":
                // A theme ("revenge") reads as "revenge stories"; a named thing as "stories about the Apollo program".
                return new String[]{Character.isLowerCase(s.name.charAt(0)) ? s.name + " stories" : "stories about " + s.name, "about:"};
            case "source":
                return new String[]{s.name + " adaptations", "s:"};
            default:
                return null;
        }
    }

    /**
     * The titles of a connection's list from the rows {item, IMDb id, name, date, TMDB id} of the members question:
     * {IMDb id, name, date, TMDB id}, each once, in release order (see Franchise.members).
     */
    static List<String[]> wanted(List<String[]> rows) {
        Map<String, String> tmdb = new HashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (r.length > 4 && !r[4].trim().isEmpty()) tmdb.put(r[1].trim(), r[4].trim());
        }
        List<String[]> out = new ArrayList<>();
        for (String[] m : Franchise.members(rows, false)) {
            String t = tmdb.get(m[0]);
            out.add(new String[]{m[0], m[1], m[2], t == null ? "" : t});
        }
        return out.size() > MOST ? new ArrayList<>(out.subList(0, MOST)) : out;
    }

    /**
     * The remakes' list with the original marked: Encore's items with an eighth field, "original" on the first
     * one when it is the earliest title Wikidata knows (it came first in release order and from the same year).
     */
    static List<String[]> markOriginal(List<String[]> titles, String originalYear) {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < titles.size(); i++) {
            String[] t = titles.get(i);
            String[] r = java.util.Arrays.copyOf(t, Math.max(8, t.length));
            for (int f = t.length; f < r.length; f++) r[f] = "";
            int gap = parseInt(t[1]) - parseInt(originalYear);
            r[7] = i == 0 && !originalYear.isEmpty() && gap >= -1 && gap <= 1 ? "original" : r[7] == null ? "" : r[7];
            out.add(r);
        }
        return out;
    }

    /** True for the original in a remakes' list (see markOriginal). */
    static boolean isOriginal(String[] item) {
        return item != null && item.length > 7 && "original".equals(item[7]);
    }

    // ---- the questions asked of Wikidata ---------------------------------------------------------------------

    private static final String TITLE = "wdt:P345 ?i. FILTER(STRSTARTS(?i, \"tt\"))";
    private static final String NOT_EPISODE = " FILTER NOT EXISTS { ?m wdt:P31 wd:Q21191270 }";
    private static final String DATED = "wdt:P580|wdt:P585|wdt:P619";
    /**
     * Video games and short films made from a title are not its remakes: Toy Story's own game (1995) made its page
     * say "Remade as: Toy Story (1995)". Left out as Franchise's series lists leave them out.
     */
    private static final String NOT_GAME_OR_SHORT = " FILTER NOT EXISTS { ?v wdt:P31/wdt:P279? wd:Q7889 } FILTER NOT EXISTS { ?v wdt:P31 wd:Q24862 }";

    /**
     * Everything a title (by IMDb id) is connected by, in one question: its date and cast size ("self") and
     * languages ("lang"); titles it is based on ("up"), based on it ("down"), made from the same title ("side"),
     * its spin-offs ("spin") and what it is one of ("spunfrom"), each with its languages; its sources, creators,
     * producers (a series'), writers, composers, places, periods, subjects (and what a dated one is part of),
     * major awards, and places with periods ("both"), each with how many titles share it; the kinds of its
     * sources, places and periods ("class"); which subjects are dated ("dated"); which writers directed it too
     * ("auteur"); each creator's best-known other title ("best"); and the titles sharing three or more of its
     * cast ("faces"). Wikidata's planner is turned off: the question is written in the order that is fast (half a
     * second to three seconds for the twelve titles tried, 28 Nov; with the planner on, some took over a minute).
     */
    static String factsQuery(String imdb) {
        String f = "?f wdt:P345 \"" + imdb + "\".";
        StringBuilder q = new StringBuilder("SELECT ?k ?v ?name ?n ?oi ?od ?x WHERE { hint:Query hint:optimizer \"None\".");
        q.append(" { SELECT ?v (\"self\" AS ?k) (MIN(?d) AS ?od) (COUNT(DISTINCT ?b) AS ?x) WHERE { ?v wdt:P345 \"").append(imdb)
                .append("\". OPTIONAL { ?v wdt:P577|wdt:P580 ?d } OPTIONAL { ?v wdt:P161 ?b } } GROUP BY ?v }");
        q.append(" UNION { SELECT (\"lang\" AS ?k) ?v (GROUP_CONCAT(DISTINCT STRAFTER(STR(?l), \"entity/\"); separator=\" \") AS ?x) WHERE { ?v wdt:P345 \"")
                .append(imdb).append("\"; wdt:P364 ?l. } GROUP BY ?v }");
        q.append(" UNION { SELECT ?k ?v (SAMPLE(?i) AS ?oi) (MIN(?d) AS ?od) (GROUP_CONCAT(DISTINCT STRAFTER(STR(?l), \"entity/\"); separator=\" \") AS ?x) WHERE { ").append(f)
                .append(" { ?f wdt:P144|wdt:P5059 ?v. BIND(\"up\" AS ?k) } UNION { ?v wdt:P4969 ?f. BIND(\"up\" AS ?k) }")
                .append(" UNION { ?v wdt:P144|wdt:P5059 ?f. BIND(\"down\" AS ?k) } UNION { ?f wdt:P4969 ?v. BIND(\"down\" AS ?k) }")
                .append(" UNION { ?f wdt:P144|wdt:P5059 ?s. ?s wdt:P345 ?si. FILTER(STRSTARTS(?si, \"tt\")) ?v wdt:P144|wdt:P5059 ?s. BIND(\"side\" AS ?k) }")
                .append(" UNION { ?f wdt:P2512 ?v. BIND(\"spin\" AS ?k) } UNION { ?v wdt:P2512 ?f. BIND(\"spunfrom\" AS ?k) }")
                .append(" ?v wdt:P345 ?i. FILTER(STRSTARTS(?i, \"tt\") && ?v != ?f)").append(NOT_GAME_OR_SHORT)
                .append(" OPTIONAL { ?v wdt:P577|wdt:P580 ?d } OPTIONAL { ?v wdt:P364 ?l } } GROUP BY ?k ?v }");
        q.append(" UNION { SELECT (\"source\" AS ?k) ?v (COUNT(DISTINCT ?m) AS ?n) WHERE { ").append(f)
                .append(" ?f wdt:P144|^wdt:P4969 ?v. FILTER NOT EXISTS { ?v wdt:P345 [] } ?m wdt:P144|^wdt:P4969 ?v; ").append(TITLE).append(NOT_EPISODE)
                .append(" } GROUP BY ?v }");
        q.append(" UNION { SELECT ?k ?v (COUNT(DISTINCT ?m) AS ?n) WHERE { ").append(f)
                .append(" { ?f wdt:P170 ?v. ?m wdt:P170 ?v. BIND(\"creator\" AS ?k) }")
                .append(" UNION { ?f wdt:P162 ?v. FILTER NOT EXISTS { ?f wdt:P31 wd:Q11424 } ?m wdt:P162 ?v. BIND(\"producer\" AS ?k) }")
                .append(" UNION { ?f wdt:P58 ?v. ?m wdt:P58 ?v. BIND(\"writer\" AS ?k) }")
                .append(" UNION { ?f wdt:P86 ?v. ?m wdt:P86 ?v. BIND(\"composer\" AS ?k) }")
                .append(" UNION { ?f wdt:P840 ?v. ?m wdt:P840 ?v. BIND(\"place\" AS ?k) }")
                .append(" UNION { ?f wdt:P2408 ?v. ?m wdt:P2408 ?v. BIND(\"period\" AS ?k) }")
                .append(" UNION { ?f wdt:P921 ?v. ?m wdt:P921 ?v. BIND(\"subject\" AS ?k) }")
                .append(" UNION { ?f wdt:P921 ?s. ?s ").append(DATED).append(" []. ?s wdt:P361 ?v. ?v ^wdt:P921|(^wdt:P361/^wdt:P921) ?m. BIND(\"subject\" AS ?k) }")
                .append(" UNION { VALUES ?v {");
        for (String[] a : AWARDS) q.append(" wd:").append(a[0]);
        q.append(" } ?f wdt:P166 ?v. ?m wdt:P166 ?v. BIND(\"award\" AS ?k) }")
                .append(" ?m ").append(TITLE).append(NOT_EPISODE).append(" } GROUP BY ?k ?v }");
        q.append(" UNION { SELECT (\"both\" AS ?k) ?v (STRAFTER(STR(?t), \"entity/\") AS ?x) (COUNT(DISTINCT ?m) AS ?n) WHERE { ").append(f)
                .append(" ?f wdt:P840 ?v; wdt:P2408 ?t. ?m wdt:P840 ?v; wdt:P2408 ?t; ").append(TITLE).append(NOT_EPISODE).append(" } GROUP BY ?v ?t }");
        q.append(" UNION { SELECT ?k ?v ?cn WHERE { ").append(f)
                .append(" ?f wdt:P144|^wdt:P4969|wdt:P840|wdt:P2408 ?v. ?v wdt:P31|wdt:P7937 ?c. BIND(\"class\" AS ?k)")
                .append(" OPTIONAL { ?c rdfs:label ?cn FILTER(lang(?cn) = \"en\") } } }");
        q.append(" UNION { SELECT ?k ?v WHERE { ").append(f).append(" { ?f wdt:P921 ?v } UNION { ?f wdt:P921 ?s. ?s ").append(DATED)
                .append(" []. ?s wdt:P361 ?v } FILTER EXISTS { ?v ").append(DATED).append("|wdt:P571|wdt:P569 [] } BIND(\"dated\" AS ?k) } }");
        q.append(" UNION { SELECT (\"auteur\" AS ?k) ?v WHERE { ").append(f).append(" ?f wdt:P58 ?v; wdt:P57 ?v. } }");
        q.append(" UNION { SELECT (\"best\" AS ?k) ?v ?oi ?x WHERE {")
                .append(" { SELECT ?v (MAX(?s) AS ?sl) WHERE { ").append(f).append(" ?f wdt:P170|wdt:P162|wdt:P58 ?v.")
                .append(" ?m wdt:P170|wdt:P162|wdt:P58 ?v; wikibase:sitelinks ?s; wdt:P345 ?i. FILTER(?m != ?f && STRSTARTS(?i, \"tt\")) } GROUP BY ?v }")
                .append(" ?m wdt:P170|wdt:P162|wdt:P58 ?v; wikibase:sitelinks ?sl; wdt:P345 ?oi. FILTER(STRSTARTS(?oi, \"tt\"))")
                .append(" OPTIONAL { ?m rdfs:label ?xe FILTER(lang(?xe) = \"en\") } OPTIONAL { ?m rdfs:label ?xm FILTER(lang(?xm) = \"mul\") }")
                .append(" BIND(COALESCE(?xe, ?xm) AS ?x) } }");
        q.append(" UNION { SELECT (\"faces\" AS ?k) ?v ?n (COUNT(DISTINCT ?b) AS ?x) (SAMPLE(?i) AS ?oi) (MIN(?d) AS ?od) WHERE {")
                .append(" { SELECT ?v (COUNT(DISTINCT ?a) AS ?n) WHERE { ").append(f).append(" ?f wdt:P161 ?a. ?v wdt:P161 ?a. FILTER(?v != ?f) }")
                .append(" GROUP BY ?v HAVING (COUNT(DISTINCT ?a) >= 3) }")
                .append(" ?v ").append(TITLE).append(" FILTER NOT EXISTS { ?v wdt:P31 wd:Q21191270 } ?v wdt:P161 ?b.")
                .append(" OPTIONAL { ?v wdt:P577|wdt:P580 ?d } } GROUP BY ?v ?n }");
        q.append(" OPTIONAL { ?v rdfs:label ?le FILTER(lang(?le) = \"en\") } OPTIONAL { ?v rdfs:label ?lm FILTER(lang(?lm) = \"mul\") }")
                .append(" BIND(COALESCE(?cn, ?le, ?lm, \"\") AS ?name) }");
        return q.toString();
    }

    /**
     * The titles of a connection's list (by its key): its eighty best-known titles (by how many Wikipedias have
     * them), with names, dates and TMDB ids. Null for a key that is not asked of Wikidata (remakes, faces) or is
     * not well formed.
     */
    static String membersQuery(String key) {
        String which = which(key);
        if (which == null) return null;
        return "SELECT ?m ?imdb (SAMPLE(COALESCE(?le, ?lm, ?t)) AS ?name) (MIN(?d) AS ?date) (SAMPLE(?tm) AS ?tmdb) WHERE { hint:Query hint:optimizer \"None\"."
                + " { SELECT ?m (SAMPLE(?i) AS ?imdb) (SAMPLE(?s) AS ?sl) WHERE { " + which + " ?m " + TITLE + " ?m wikibase:sitelinks ?s. }"
                + " GROUP BY ?m ORDER BY DESC(?sl) LIMIT 80 }"
                + NOT_EPISODE
                + " OPTIONAL { ?m wdt:P577|wdt:P580 ?d } OPTIONAL { ?m wdt:P4947|wdt:P4983 ?tm }"
                + " OPTIONAL { ?m rdfs:label ?le FILTER(lang(?le) = \"en\") } OPTIONAL { ?m rdfs:label ?lm FILTER(lang(?lm) = \"mul\") } OPTIONAL { ?m wdt:P1476 ?t }"
                + " } GROUP BY ?m ?imdb";
    }

    /** The pattern that finds a key's titles (?m), or null. Keys hold only Wikidata ids, checked here. */
    private static String which(String key) {
        if (key == null) return null;
        String[] k = key.split(":");
        if (k.length < 2 || !QID.matcher(k[1]).matches()) return null;
        String id = "wd:" + k[1];
        switch (k[0]) {
            case "c":
                return "?m wdt:P170 " + id + ".";
            case "p":
                return "?m wdt:P162 " + id + ".";
            case "w":
                return "?m wdt:P58 " + id + ".";
            case "m":
                return "?m wdt:P86 " + id + ".";
            case "s":
                return "?m wdt:P144|^wdt:P4969 " + id + ".";
            case "in":
                return "?m wdt:P840 " + id + ".";
            case "at":
                return "?m wdt:P2408 " + id + ".";
            case "inat":
                return k.length == 3 && QID.matcher(k[2]).matches() ? "?m wdt:P840 " + id + "; wdt:P2408 wd:" + k[2] + "." : null;
            case "about":
                return id + " ^wdt:P921|(^wdt:P361/^wdt:P921) ?m.";
            case "won":
                return award(k[1]) == null ? null : "?m wdt:P166 " + id + ".";
            default:
                return null;
        }
    }

    /**
     * What the liked titles (by IMDb id) share: each creator, writer, place, period, subject (and what a dated one
     * is part of) and source that three or more of them have, with how many, and the kinds of places, periods and
     * sources. Only the titles' IMDb ids are sent, nothing about the viewer.
     */
    static String threadsQuery(List<String> imdbs) {
        StringBuilder ids = new StringBuilder();
        for (String i : imdbs) if (IMDB.matcher(i).matches()) ids.append(" \"").append(i).append('"');
        String f = " VALUES ?i {" + ids + " } ?f wdt:P345 ?i.";
        return "SELECT ?k ?v ?name ?n WHERE { hint:Query hint:optimizer \"None\"."
                + " { SELECT ?k ?v (COUNT(DISTINCT ?f) AS ?n) WHERE {" + f
                + " { ?f wdt:P170 ?v. BIND(\"creator\" AS ?k) } UNION { ?f wdt:P58 ?v. BIND(\"writer\" AS ?k) }"
                + " UNION { ?f wdt:P840 ?v. BIND(\"place\" AS ?k) } UNION { ?f wdt:P2408 ?v. BIND(\"period\" AS ?k) }"
                + " UNION { ?f wdt:P921 ?v. BIND(\"subject\" AS ?k) } UNION { ?f wdt:P921 ?s. ?s " + DATED + " []. ?s wdt:P361 ?v. BIND(\"subject\" AS ?k) }"
                + " UNION { ?f wdt:P144|^wdt:P4969 ?v. FILTER NOT EXISTS { ?v wdt:P345 [] } BIND(\"source\" AS ?k) }"
                + " } GROUP BY ?k ?v HAVING (COUNT(DISTINCT ?f) >= " + THREAD_MIN + ") }"
                + " UNION { SELECT ?k ?v ?cn WHERE { { SELECT DISTINCT ?v WHERE {" + f + " ?f wdt:P840|wdt:P2408|wdt:P144|^wdt:P4969 ?v. } }"
                + " ?v wdt:P31|wdt:P7937 ?c. ?c rdfs:label ?cn FILTER(lang(?cn) = \"en\") BIND(\"class\" AS ?k) } }"
                + " OPTIONAL { ?v rdfs:label ?le FILTER(lang(?le) = \"en\") } OPTIONAL { ?v rdfs:label ?lm FILTER(lang(?lm) = \"mul\") }"
                + " BIND(COALESCE(?cn, ?le, ?lm, \"\") AS ?name) }";
    }

    /**
     * Asks Wikidata a question, answered in CSV. Sent in the address (GET) when it fits: Wikidata allows about one
     * POST a minute from a home, and the second title's facts came back "too many" (429), but it does not limit
     * GETs. Only a question too long for an address is sent as a form. Network call: off the main thread.
     */
    private static String ask(String sparql) throws Exception {
        if (Franchise.quietMs() > 0) throw new Franchise.Busy();   // asked for quiet: nothing sent
        String form = "query=" + URLEncoder.encode(sparql, "UTF-8");
        boolean get = fitsAddress(form);
        HttpURLConnection c = (HttpURLConnection) new URL("https://query.wikidata.org/sparql" + (get ? "?" + form : "")).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Accept", "text/csv");
            // Wikidata asks every program to say what it is; nothing about the viewer is sent.
            c.setRequestProperty("User-Agent", "tvhome-launcher/2.0 (Android TV home screen; looks up connections between films)");
            c.setUseCaches(true);           // a public question: may be answered from the web cache (Kit.netCache)
            if (!get) {
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                c.getOutputStream().write(form.getBytes("UTF-8"));
            }
            // 429: quiet for a while, shared with the series lookups (Franchise), as both ask the same server.
            Franchise.busy(c);
            try (InputStream in = c.getInputStream()) {
                return new String(Kit.readAll(in, 2_000_000), "UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    /**
     * True when an encoded question (`query=…`) is short enough to be sent in the address. Measured: Wikidata
     * answers 431 (address too long) from about 7340 characters; 7320 passed. Kept well under that.
     */
    static boolean fitsAddress(String form) {
        return form.length() < 6500;
    }

    // ---- kept answers -----------------------------------------------------------------------------------------

    /** Each title's facts (by IMDb id), with when they were asked: {Facts, Long}. The newest 150. */
    private static final Map<String, Object[]> facts = new LinkedHashMap<String, Object[]>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 150;
        }
    };
    /** Each list's titles as Encore's items (by key), with when they were asked: {List, Long}. The newest 24. */
    private static final Map<String, Object[]> lists = new LinkedHashMap<String, Object[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 24;
        }
    };
    /** The viewer's threads: {which liked titles they came from, when, List of Connection}, or null. */
    private static Object[] threads;
    /** Questions that failed, by what was asked, and when: not asked again for ten minutes. */
    private static final Map<String, Long> failed = new HashMap<>();
    private static boolean restored;

    /** A title's facts if known now (no network; null when they must be asked). Main thread is fine. */
    static synchronized Facts known(String imdb) {
        Object[] f = facts.get(imdb);
        return f == null || System.currentTimeMillis() - (Long) f[1] > MAX_AGE_MS ? null : (Facts) f[0];
    }

    /** A list's titles if known now, only those for children in a child's profile; null when they must be asked. */
    static synchronized List<String[]> knownTitles(String key, boolean kid) {
        Object[] t = lists.get(key);
        return t == null || System.currentTimeMillis() - (Long) t[1] > MAX_AGE_MS ? null : Franchise.forViewer((List<String[]>) t[0], kid);
    }

    /**
     * The viewer's threads if known now, else null: only when they were worked out from this profile's likes. One
     * set is kept for the stick, so a second grown-up (or a new profile with no likes) used to be shown the first
     * one's threads, on the You page and under For You. No network (main thread is fine).
     */
    static List<Connection> knownThreads(SharedPreferences p) {
        Object[] t;
        synchronized (Connections.class) {
            t = threads;
        }
        if (t == null) return null;
        List<String> ids = new ArrayList<>();
        for (String[] l : Library.list(p, Library.LIKED)) if (ids.size() < MOST_LIKED) ids.add(l[3]);
        Set<String> liked = new HashSet<>();
        synchronized (Connections.class) {
            for (String id : ids) {
                String imdb = imdbIds.get(id);
                if (imdb != null && !imdb.isEmpty()) liked.add(imdb);
            }
        }
        return sameViewer((String) t[0], liked) ? (List<Connection>) t[2] : null;
    }

    /**
     * True when threads worked out from the liked titles `which` (as kept: "[tt1, tt2, …]") are this viewer's:
     * at least three of those titles are among the viewer's likes now (a like or two since does not hide them).
     */
    static boolean sameViewer(String which, Set<String> liked) {
        if (which == null || liked == null || liked.size() < THREAD_MIN) return false;
        int shared = 0;
        for (String id : which.replace("[", "").replace("]", "").split(",\\s*")) if (liked.contains(id.trim())) shared++;
        return shared >= THREAD_MIN;
    }

    private static synchronized boolean recentlyFailed(String key) {
        Long at = failed.get(key);
        return at != null && System.currentTimeMillis() - at < 10 * 60_000;
    }

    private static synchronized void fail(String key) {
        failed.put(key, System.currentTimeMillis());
    }

    /**
     * A title's connections (by IMDb id), asked of Wikidata when not known; null when that failed. The remakes'
     * list is matched to the catalogue too, for its picture row. Off the main thread.
     */
    static Facts of(SharedPreferences p, String imdb) {
        if (imdb == null || !IMDB.matcher(imdb).matches()) return null;
        restore(p);
        Facts have = known(imdb);
        if (have != null || recentlyFailed("f" + imdb)) return have;
        try {
            Facts got = facts(Franchise.csv(ask(factsQuery(imdb))), imdb);
            synchronized (Connections.class) {
                facts.put(imdb, new Object[]{got, System.currentTimeMillis()});
            }
            if (got.of(REMAKE) != null) titlesOf(p, got.of(REMAKE).key, false);
            save(p);
            return got;
        } catch (Exception e) {
            Log.w(TAG, "facts failed: " + e.getClass().getSimpleName());
            if (!(e instanceof Franchise.Busy)) fail("f" + imdb);
            return null;
        }
    }

    /**
     * The capsules for a title's page, four at most. In a child's profile only those whose list is known to hold
     * a title for children: the remakes and the same faces (matched here, no more Wikidata questions) and the
     * first other one (one more question). Off the main thread.
     */
    static List<Connection> capsules(SharedPreferences p, Facts f, boolean kid) {
        if (f == null) return new ArrayList<>();
        if (!kid) return f.top();
        List<Connection> out = new ArrayList<>();
        boolean asked = false;
        for (Connection c : f.all) {
            if (out.size() >= CAPSULES) break;
            boolean inline = inline(c.key);
            List<String[]> list = knownTitles(c.key, true);
            if (list == null && (inline || !asked)) {
                asked |= !inline;
                list = titlesOf(p, c.key, true);
            }
            if (list != null && !list.isEmpty()) out.add(c);
        }
        return out;
    }

    /**
     * The capsules to draw now (no network, main thread is fine): four at most, without the remakes' when they
     * have a row of pictures of their own (`remakesRow`). In a child's profile only those whose list is known to
     * hold a title for children (see capsules, which asks for them).
     */
    static List<Connection> shown(Facts f, boolean kid, boolean remakesRow) {
        List<Connection> out = new ArrayList<>();
        if (f == null) return out;
        for (Connection c : f.all) {
            if (out.size() >= CAPSULES) break;
            if (remakesRow && REMAKE.equals(c.kind)) continue;
            List<String[]> list = kid ? knownTitles(c.key, true) : null;
            if (!kid || list != null && !list.isEmpty()) out.add(c);
        }
        return out;
    }

    /**
     * A connection's titles (by key) as Encore's list items (with a seventh field, the certificate, and for the
     * remakes an eighth, "original"), in release order; only those for children in a child's profile; null when
     * they could not be fetched. Off the main thread.
     */
    static List<String[]> titlesOf(SharedPreferences p, String key, boolean kid) {
        restore(p);
        List<String[]> have = knownTitles(key, kid);
        if (have != null || recentlyFailed("t" + key)) return have;
        try {
            List<String[]> got = fetch(p, key);
            if (got == null) return null;
            synchronized (Connections.class) {
                lists.put(key, new Object[]{got, System.currentTimeMillis()});
            }
            save(p);
            return Franchise.forViewer(got, kid);
        } catch (Exception e) {
            Log.w(TAG, "titles failed: " + e.getClass().getSimpleName());
            if (!(e instanceof Franchise.Busy)) fail("t" + key);
            return null;
        }
    }

    /** True for a list that comes with a title's facts (no Wikidata question of its own): "remakes:tt…" and so on. */
    static boolean inline(String key) {
        return key.startsWith("remakes:") || key.startsWith("faces:") || key.startsWith("versions:") || key.startsWith("spinoffs:");
    }

    /** A list's titles from the catalogue: the remakes and faces from the title's facts, others asked of Wikidata. */
    private static List<String[]> fetch(SharedPreferences p, String key) throws Exception {
        if (inline(key)) {
            Facts f = known(key.substring(key.indexOf(':') + 1));
            if (f == null) return null;
            if (key.startsWith("faces:")) return Charts.byImdb(p, f.faces);
            if (key.startsWith("spinoffs:")) return Charts.byImdb(p, f.spinoffs);
            String originalYear = "";
            for (String[] r : f.remakes) if (r[0].equals(f.original)) originalYear = year(r[2]);
            List<String[]> wanted = key.startsWith("versions:") ? f.versions : f.remakes;
            // The original is marked only in the full list (the other-language one may not hold it).
            return markOriginal(Charts.byImdb(p, wanted), wanted == f.remakes ? originalYear : "");
        }
        String q = membersQuery(key);
        return q == null ? null : Charts.byImdb(p, wanted(Franchise.csv(ask(q))));
    }

    /**
     * The viewer's threads, from the titles they liked (the newest hundred), worked out again when those change
     * or a day has passed; an empty list when fewer than three are liked; null when they could not be worked out.
     * The lists keep no IMDb ids, so they are asked of the catalogue once for each title (and kept). Off the
     * main thread.
     */
    static List<Connection> threadsOf(SharedPreferences p) {
        restore(p);
        List<String> ids = new ArrayList<>();
        for (String[] t : Library.list(p, Library.LIKED)) if (ids.size() < MOST_LIKED) ids.add(t[3]);
        if (ids.size() < THREAD_MIN) return new ArrayList<>();
        List<String> liked;
        try {
            liked = imdbOf(p, ids);
        } catch (Exception e) {
            Log.w(TAG, "liked ids failed: " + e.getClass().getSimpleName());
            return knownThreads(p);
        }
        if (liked.size() < THREAD_MIN) return new ArrayList<>();
        List<String> sorted = new ArrayList<>(liked);
        Collections.sort(sorted);
        String which = sorted.toString();
        synchronized (Connections.class) {
            if (threads != null && which.equals(threads[0]) && System.currentTimeMillis() - (Long) threads[1] < THREADS_AGE_MS)
                return (List<Connection>) threads[2];
        }
        if (recentlyFailed("threads")) return knownThreads(p);
        try {
            List<Connection> got = threads(Franchise.csv(ask(threadsQuery(sorted))));
            synchronized (Connections.class) {
                threads = new Object[]{which, System.currentTimeMillis(), got};
            }
            save(p);
            return got;
        } catch (Exception e) {
            Log.w(TAG, "threads failed: " + e.getClass().getSimpleName());
            if (!(e instanceof Franchise.Busy)) fail("threads");
            return knownThreads(p);
        }
    }

    /** The catalogue's ids -> IMDb ids, as asked (the newest 400): "" for a title that has none. */
    private static final Map<String, String> imdbIds = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 400;
        }
    };

    /** The IMDb ids of titles (by their ids in the catalogue), asking the catalogue for those not known yet. */
    private static List<String> imdbOf(SharedPreferences p, List<String> ids) throws Exception {
        List<String> missing = new ArrayList<>();
        synchronized (Connections.class) {
            for (String id : ids) if (!imdbIds.containsKey(id)) missing.add(id);
        }
        if (!missing.isEmpty()) {
            Map<String, String> got = Charts.imdbIds(p, missing);
            synchronized (Connections.class) {
                for (String id : missing) imdbIds.put(id, got.containsKey(id) ? got.get(id) : "");
            }
            save(p);
        }
        List<String> out = new ArrayList<>();
        synchronized (Connections.class) {
            for (String id : ids) {
                String imdb = imdbIds.get(id);
                if (imdb != null && IMDB.matcher(imdb).matches()) out.add(imdb);
            }
        }
        return out;
    }

    /** Lite mode: everything kept is forgotten. */
    static synchronized void purge(SharedPreferences p) {
        facts.clear();
        lists.clear();
        threads = null;
        imdbIds.clear();
        p.edit().remove("conn_facts1").remove("conn_lists1").remove("conn_threads1").remove("conn_imdb1").apply();
        Kept.delete(FILE);
    }

    // ---- on the stick -----------------------------------------------------------------------------------------

    /** The most kept on the stick for each of the three: past this, the oldest half is dropped. */
    private static final int MOST_CHARS = 300_000;

    private static JSONArray strings(List<String[]> rows) {
        JSONArray arr = new JSONArray();
        for (String[] r : rows) {
            JSONArray one = new JSONArray();
            for (String f : r) one.put(f == null ? "" : f);
            arr.put(one);
        }
        return arr;
    }

    private static List<String[]> rows(JSONArray arr) throws Exception {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONArray x = arr.getJSONArray(i);
            String[] one = new String[x.length()];
            for (int f = 0; f < one.length; f++) one[f] = x.getString(f);
            out.add(one);
        }
        return out;
    }

    private static JSONArray connections(List<Connection> all) {
        JSONArray arr = new JSONArray();
        for (Connection c : all) arr.put(new JSONArray().put(c.kind).put(c.label).put(c.key));
        return arr;
    }

    private static List<Connection> connections(JSONArray arr) throws Exception {
        List<Connection> out = new ArrayList<>();
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONArray c = arr.getJSONArray(i);
            out.add(new Connection(c.getString(0), c.getString(1), c.getString(2)));
        }
        return out;
    }

    /** Facts as kept: [when, connections, remakes, faces, original, versions, spin-offs]. */
    static JSONArray toJson(Facts f, long at) {
        return new JSONArray().put(at).put(connections(f.all)).put(strings(f.remakes)).put(strings(f.faces)).put(f.original)
                .put(strings(f.versions)).put(strings(f.spinoffs));
    }

    static Facts fromJson(JSONArray arr) throws Exception {
        Facts f = new Facts();
        f.all.addAll(connections(arr.optJSONArray(1)));
        f.remakes.addAll(rows(arr.optJSONArray(2)));
        f.faces.addAll(rows(arr.optJSONArray(3)));
        f.original = arr.optString(4);
        f.versions.addAll(rows(arr.optJSONArray(5)));
        f.spinoffs.addAll(rows(arr.optJSONArray(6)));
        return f;
    }

    /** A map of kept answers as JSON, the oldest dropped until it fits on the stick. */
    private static String capped(JSONObject all) {
        String s = all.toString();
        while (s.length() > MOST_CHARS && all.length() > 1) {
            List<String> keys = new ArrayList<>();
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) keys.add(it.next());
            for (int i = 0; i < keys.size() / 2; i++) all.remove(keys.get(i));
            s = all.toString();
        }
        return s;
    }

    /** The file they are kept in (see Kept): once in the settings, where every title's page rewrote all of them. */
    private static final String FILE = "connections.json";
    /** Where they were kept before (in the settings): read once, then taken out of them. */
    private static final String[] OLD_KEYS = {"conn_facts1", "conn_lists1", "conn_threads1", "conn_imdb1"};

    /** Keeps everything on the stick, a few seconds later and off the main thread (several answers make one write). */
    private static void save(SharedPreferences p) {
        Kept.later(FILE, Connections::keptJson);
    }

    /** Everything kept, as one JSON text: {facts, lists, threads, imdb}; null when it could not be made. */
    private static String keptJson() {
        try {
            JSONObject f = new JSONObject(), l = new JSONObject();
            JSONArray t = null;
            JSONObject ids = new JSONObject();
            synchronized (Connections.class) {
                // Oldest first (the maps are in order of use), so capping drops the least used.
                for (Map.Entry<String, Object[]> e : facts.entrySet()) f.put(e.getKey(), toJson((Facts) e.getValue()[0], (Long) e.getValue()[1]));
                for (Map.Entry<String, Object[]> e : lists.entrySet())
                    l.put(e.getKey(), new JSONArray().put((Long) e.getValue()[1]).put(strings((List<String[]>) e.getValue()[0])));
                if (threads != null) t = new JSONArray().put(threads[0]).put(threads[1]).put(connections((List<Connection>) threads[2]));
                for (Map.Entry<String, String> e : imdbIds.entrySet()) ids.put(e.getKey(), e.getValue());
            }
            return "{\"facts\":" + capped(f) + ",\"lists\":" + capped(l) + ",\"threads\":" + (t == null ? "[]" : t.toString())
                    + ",\"imdb\":" + ids + "}";
        } catch (Exception e) {
            Log.w(TAG, "save failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Reads what was kept on the stick, once a run (off the main thread). Not before the launcher has said where
     * its files are (Kept.at): then it is read on the next ask.
     */
    private static void restore(SharedPreferences p) {
        synchronized (Connections.class) {
            if (restored) return;
        }
        String kept = Kept.read(FILE);
        if (kept == null) return;
        synchronized (Connections.class) {
            if (restored) return;
            restored = true;
        }
        try {
            JSONObject all = kept.isEmpty() ? null : new JSONObject(kept);
            JSONObject f, l, ids;
            JSONArray t;
            if (all != null) {
                f = all.optJSONObject("facts");
                l = all.optJSONObject("lists");
                t = all.optJSONArray("threads");
                ids = all.optJSONObject("imdb");
            } else {
                // Not in a file yet: what the settings held, once.
                f = new JSONObject(p.getString("conn_facts1", "{}"));
                l = new JSONObject(p.getString("conn_lists1", "{}"));
                t = new JSONArray(p.getString("conn_threads1", "[]"));
                ids = new JSONObject(p.getString("conn_imdb1", "{}"));
            }
            if (f == null) f = new JSONObject();
            if (l == null) l = new JSONObject();
            if (t == null) t = new JSONArray();
            if (ids == null) ids = new JSONObject();
            synchronized (Connections.class) {
                for (java.util.Iterator<String> it = f.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray arr = f.getJSONArray(k);
                    if (!facts.containsKey(k)) facts.put(k, new Object[]{fromJson(arr), arr.getLong(0)});
                }
                for (java.util.Iterator<String> it = l.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray arr = l.getJSONArray(k);
                    if (!lists.containsKey(k)) lists.put(k, new Object[]{rows(arr.optJSONArray(1)), arr.getLong(0)});
                }
                for (java.util.Iterator<String> it = ids.keys(); it.hasNext(); ) {
                    String k = it.next();
                    if (!imdbIds.containsKey(k)) imdbIds.put(k, ids.getString(k));
                }
                if (threads == null && t.length() == 3) threads = new Object[]{t.getString(0), t.getLong(1), connections(t.getJSONArray(2))};
            }
            if (all == null) save(p);
        } catch (Exception e) {
            Log.w(TAG, "restore failed: " + e.getClass().getSimpleName());
        }
        Kept.forget(p, OLD_KEYS);
    }

    /** A CSV row padded to seven fields, so a short row (empty fields at the end) reads as "". */
    private static String[] padded(String[] r) {
        if (r.length >= 7) return r;
        String[] out = java.util.Arrays.copyOf(r, 7);
        for (int i = r.length; i < 7; i++) out[i] = "";
        return out;
    }

    /**
     * Answers kept on the stick in files of their own in the app's cache folder, not in the settings: Android holds
     * a settings file whole in memory and writes all of it again on every change, and these were over a megabyte,
     * written twice for each title's page. A write waits a few seconds, so several answers make one, and is done
     * off the main thread; the file is written whole under another name first, so a half-written one is never read.
     */
    static final class Kept {
        private static volatile java.io.File dir;
        private static final java.util.concurrent.ScheduledExecutorService writer =
                java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        /** Each name's newest text-maker waiting to be written: a later ask replaces an earlier one's text. */
        private static final Map<String, java.util.concurrent.Callable<String>> pending = new HashMap<>();
        private static final long WAIT_MS = 3000;

        /** Where the files go (the launcher says so as it starts). */
        static void at(java.io.File cacheDir) {
            java.io.File d = new java.io.File(cacheDir, "kept");
            if (!d.exists()) d.mkdirs();
            dir = d;
        }

        /** The file `name` would be kept in; null when it is not known yet where the files are. */
        static java.io.File file(String name) {
            java.io.File d = dir;
            return d == null ? null : new java.io.File(d, name);
        }

        /** A file's text; "" when there is none yet; null when it is not known yet where the files are. */
        static String read(String name) {
            java.io.File d = dir;
            if (d == null) return null;
            java.io.File f = new java.io.File(d, name);
            if (!f.exists()) return "";
            try (InputStream in = new java.io.FileInputStream(f)) {
                return new String(Kit.readAll(in, 4_000_000), "UTF-8");
            } catch (Exception e) {
                Log.w(TAG, "kept read failed: " + e.getClass().getSimpleName());
                return "";
            }
        }

        /**
         * Writes what `text` makes (null: nothing) to the file a few seconds from now, once for all asks till then.
         * The newest ask's text is the one written: a caller handing a text made now (not one read at write time)
         * would otherwise lose a second, newer text asked for within the wait.
         */
        static void later(final String name, final java.util.concurrent.Callable<String> text) {
            synchronized (pending) {
                if (pending.put(name, text) != null) return;   // a write is already waiting: it takes this text
            }
            writer.schedule(() -> write(name), WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        }

        /** Writes the text waiting for `name`, if any is still waiting (a delete takes it away). */
        static void write(String name) {
            java.util.concurrent.Callable<String> text;
            synchronized (pending) {
                text = pending.remove(name);
            }
            java.io.File d = dir;
            if (text == null || d == null) return;
            try {
                String t = text.call();
                if (t == null) return;
                java.io.File tmp = new java.io.File(d, name + ".new");
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                    out.write(t.getBytes("UTF-8"));
                }
                if (!tmp.renameTo(new java.io.File(d, name))) tmp.delete();
            } catch (Exception e) {
                Log.w(TAG, "kept write failed: " + e.getClass().getSimpleName());
            }
        }

        /**
         * Lite mode: the file goes, and any write still waiting for it is dropped (it made the file again a few
         * seconds after it went).
         */
        static void delete(final String name) {
            synchronized (pending) {
                pending.remove(name);
            }
            writer.execute(() -> {
                java.io.File d = dir;
                if (d != null) new java.io.File(d, name).delete();
            });
        }

        /** Takes keys that once held these answers out of the settings (only those there: no write otherwise). */
        static void forget(SharedPreferences p, String... keys) {
            SharedPreferences.Editor ed = null;
            for (String k : keys) {
                if (!p.contains(k)) continue;
                if (ed == null) ed = p.edit();
                ed.remove(k);
            }
            if (ed != null) ed.apply();
        }
    }
}
