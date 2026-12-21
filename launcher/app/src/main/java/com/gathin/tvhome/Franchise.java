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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Collections in Encore: film series and franchises (Dune, Star Wars, the Marvel Cinematic Universe) and studios
 * (Pixar, A24, Studio Ghibli). Encore's catalogue (JustWatch) knows nothing of either, so they come from Wikidata's
 * public query service, matched to the catalogue by each title's IMDb id.
 *
 * A collection is {kind (SERIES or STUDIO), Wikidata id, name}. What a title belongs to and the titles of each
 * collection are kept for the run and on the stick (a few hundred titles' links, a couple of dozen collections), so
 * a title's page shows its series at once the second time. Every network call here is slow: off the main thread.
 */
final class Franchise {

    private static final String TAG = "Franchise";
    static final String SERIES = "series", STUDIO = "studio";
    /** How long what Wikidata said is trusted before it is asked again. */
    private static final long MAX_AGE_MS = 14L * 24 * 3600_000;
    /** How many collections can be followed. */
    static final int MAX_FOLLOWED = 30;
    /** The most titles a collection's page shows (a big studio has made over a thousand). */
    static final int MOST = 60;

    /**
     * The studios worth naming, most specific first: a Pixar film is also a Walt Disney Pictures film, and Pixar is
     * what says something about it. {Wikidata id, name, "1" when its films are for children}. A title names the
     * first two of these it has; other production companies are left out.
     */
    static final String[][] STUDIOS = {
            {"Q127552", "Pixar", "1"}, {"Q182950", "Studio Ghibli", "1"}, {"Q367466", "Marvel Studios", ""},
            {"Q242446", "Lucasfilm", ""}, {"Q500088", "DreamWorks Animation", "1"}, {"Q1047410", "Walt Disney Animation Studios", "1"},
            {"Q1189512", "Illumination", "1"}, {"Q1416835", "Sony Pictures Animation", "1"}, {"Q301092", "Aardman Animations", "1"},
            {"Q2940649", "Cartoon Saloon", "1"}, {"Q885885", "Blue Sky Studios", "1"}, {"Q730179", "Toei Animation", "1"},
            {"Q877325", "Kyoto Animation", ""}, {"Q11231001", "MAPPA", ""}, {"Q182361", "Studio 4°C", ""},
            {"Q16248298", "A24", ""}, {"Q30603559", "Neon", ""}, {"Q16984664", "Blumhouse", ""}, {"Q219135", "Eon Productions", ""},
            {"Q2415769", "Heyday Films", ""}, {"Q621364", "Legendary Pictures", ""}, {"Q984047", "Syncopy", ""},
            {"Q28252", "Plan B Entertainment", ""}, {"Q457893", "Amblin Entertainment", ""}, {"Q798768", "Bad Robot", ""},
            {"Q16242963", "Annapurna Pictures", ""}, {"Q2060840", "Working Title Films", ""}, {"Q3486445", "Skydance", ""},
            {"Q3569323", "WingNut Films", ""}, {"Q511731", "Imagine Entertainment", ""}, {"Q31197934", "DC Studios", ""},
            {"Q1696916", "Yash Raj Films", ""}, {"Q1207592", "Dharma Productions", ""}, {"Q3349794", "Red Chillies Entertainment", ""},
            {"Q875920", "Toho", ""}, {"Q649649", "Focus Features", ""}, {"Q953040", "Searchlight Pictures", ""},
            {"Q79202", "New Line Cinema", ""}, {"Q192557", "DreamWorks Pictures", ""}, {"Q465449", "Miramax", ""},
            {"Q497155", "Touchstone Pictures", ""}, {"Q191224", "Walt Disney Pictures", "1"}, {"Q515869", "Lionsgate", ""},
            {"Q8016302", "Warner Bros. Pictures", ""}, {"Q126399", "Warner Bros.", ""}, {"Q168383", "Universal Pictures", ""},
            {"Q159846", "Paramount Pictures", ""}, {"Q186941", "Columbia Pictures", ""}, {"Q434841", "20th Century Studios", ""},
            {"Q179200", "Metro-Goldwyn-Mayer", ""}, {"Q4740868", "Amazon MGM Studios", ""}, {"Q108570460", "Apple Studios", ""},
            {"Q907311", "Netflix", ""}, {"Q23633", "HBO", ""}};

    /**
     * Well-known film series, so the search finds them before any of their titles has been opened, and so a title
     * in several names the famous one: {Wikidata id, name, other words it is searched by, "1" when for children}.
     */
    static final String[][] FRANCHISES = {
            {"Q642878", "Marvel Cinematic Universe", "mcu marvel avengers", ""}, {"Q22092344", "Star Wars", "", ""},
            {"Q109300883", "Dune", "", ""}, {"Q216930", "Harry Potter", "wizarding world", ""}, {"Q2484680", "James Bond", "007 bond", ""},
            {"Q190214", "The Lord of the Rings", "lotr", ""}, {"Q26214973", "Middle-earth", "tolkien", ""}, {"Q74331", "The Hobbit", "", ""},
            {"Q1576873", "Fast & Furious", "fast and furious", ""}, {"Q1356213", "Mission: Impossible", "", ""},
            {"Q17862144", "Jurassic Park", "jurassic world", ""}, {"Q2316015", "Toy Story", "", "1"}, {"Q61946928", "Shrek", "", "1"},
            {"Q194318", "Pirates of the Caribbean", "", ""}, {"Q98018448", "Indiana Jones", "", ""}, {"Q1210827", "The Matrix", "", ""},
            {"Q2111133", "Batman", "", ""}, {"Q12859908", "The Dark Knight Trilogy", "batman", ""}, {"Q2006869", "X-Men", "", ""},
            {"Q2307877", "Spider-Man", "spiderman", ""}, {"Q2073466", "Transformers", "", ""}, {"Q98114628", "Despicable Me", "minions", "1"},
            {"Q943532", "Ice Age", "", "1"}, {"Q11885031", "The Hunger Games", "", ""}, {"Q652599", "The Twilight Saga", "twilight", ""},
            {"Q1990792", "Alien", "", ""}, {"Q98063049", "Terminator", "", ""}, {"Q1078084", "Rocky", "", ""},
            {"Q106544377", "John Wick", "", ""}, {"Q91558", "Back to the Future", "", ""}, {"Q3225260", "The Godfather", "", ""},
            {"Q29387886", "Avatar", "", ""}, {"Q2081372", "Kung Fu Panda", "", "1"}, {"Q98120630", "How to Train Your Dragon", "", "1"},
            {"Q18148065", "Frozen", "", "1"}, {"Q21527684", "MonsterVerse", "godzilla kong", ""}, {"Q868683", "Bourne", "", ""},
            {"Q20021634", "Avengers", "", ""}, {"Q63405798", "The Infinity Saga", "", ""}, {"Q6902872", "Monsters, Inc.", "", "1"}};

    /** The certificates a child's profile is shown (the same as its search and its own lists, see Charts.search). */
    private static final java.util.Set<String> KID_AGES = new java.util.HashSet<>(java.util.Arrays.asList("TV-Y", "TV-G", "G", "TV-Y7"));

    private Franchise() {
    }

    // ---- pure pieces (unit-tested) ---------------------------------------------------------------------------

    /** What a title belongs to: its series (the one for its row first) and its well-known studios. */
    static final class Links {
        /**
         * {SERIES, id, name, how many titles it has, what it is in words}: the first is the one shown as "In this
         * series" (the tightest real one); the second, if any, the bigger universe or franchise it is also in.
         */
        final List<String[]> series = new ArrayList<>();
        /** A character or a work it is based on that several titles share (James Bond, Batman), or null. */
        String[] extra;
        /** {STUDIO, id, name}, at most two. */
        final List<String[]> studios = new ArrayList<>();

        /** The series whose titles are shown on the title's page, or null. */
        String[] row() {
            return series.isEmpty() ? null : series.get(0);
        }

        /** The bigger collection it is also in (the Marvel Cinematic Universe for Avengers: Endgame), or null. */
        String[] also() {
            return series.size() > 1 ? series.get(1) : null;
        }

        /** Everything it belongs to: its series, the character or work, then the studios. */
        List<String[]> all() {
            List<String[]> out = new ArrayList<>(series);
            if (extra != null) out.add(extra);
            out.addAll(studios);
            return out;
        }
    }

    /** What a collection is, in a word: "Series", "Universe", "Character", "Based on" or "Studio". */
    static String word(String[] c) {
        if (STUDIO.equals(c[0])) return "Studio";
        if (c.length > 4 && !c[4].isEmpty()) return c[4];
        return c[1].startsWith("char:") ? "Character" : c[1].startsWith("based:") ? "Based on" : "Series";
    }

    /** Re-releases and special editions, which are the same film: "Avengers Endgame: Encore", "Dune (IMAX)". */
    private static final String EDITION = "(?i)(\\s*[:\\-\\u2013(\\[]\\s*|\\s+)(encore|re-?release|extended( edition| cut)?|director'?s cut|"
            + "(in )?imax( edition)?|remastered|\\d+(th|st|nd|rd) anniversary( edition)?|anniversary edition|theatrical cut|unrated)\\s*[)\\]]?\\s*$";

    /** A name without a re-release or edition mark at its end ("Avengers Endgame: Encore" is "Avengers Endgame"). */
    static String stripEdition(String name) {
        if (name == null) return "";
        String was, now = name.trim();
        do {
            was = now;
            now = now.replaceAll(EDITION, "").replaceAll("\\s*\\((19|20)\\d\\d\\)\\s*$", "").trim();
        } while (!now.equals(was) && !now.isEmpty());
        return now.isEmpty() ? name.trim() : now;
    }

    /** The marks that make a title a sequel of its base title: ": Part Two", " 2", " III", ": Chapter 4", " Returns". */
    private static final String SEQUEL = "(?i)(\\s*:\\s*|\\s+-\\s+|\\s+)(part (\\d+|one|two|three|four|i{1,3}|iv)|chapter (\\d+|one|two|three|four)|"
            + "\\d{1,2}|ii|iii|iv|v|vi|returns|reloaded|revolutions|resurrections)$";

    /** A title without its sequel mark and edition: "John Wick: Chapter 4" and "Iron Man 2" give "John Wick", "Iron Man". */
    static String baseTitle(String name) {
        String now = stripEdition(name), was;
        do {
            was = now;
            now = now.replaceAll(SEQUEL, "").trim();
        } while (!now.equals(was) && !now.isEmpty());
        return now.isEmpty() ? stripEdition(name) : now;
    }

    /**
     * The catalogue's own series for a title that Wikidata knows nothing of: among `found` (list items, the
     * catalogue's answer to its base title), those of the same kind (film or series) with the same base title,
     * oldest first. Empty unless there are two and one of them is a sequel by name: a remake of the same name is not.
     */
    static List<String[]> sameBase(String title, boolean show, List<String[]> found) {
        String base = plain(baseTitle(title));
        List<String[]> out = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        boolean sequel = false;
        if (base.isEmpty()) return out;
        for (String[] t : found) {
            if (t.length < 4 || t[3].startsWith("ts") != show || ids.contains(t[3]) || !plain(baseTitle(t[0])).equals(base)) continue;
            ids.add(t[3]);
            out.add(t);
            if (!plain(stripEdition(t[0])).equals(base)) sequel = true;
        }
        if (out.size() < 2 || !sequel) return new ArrayList<>();
        java.util.Collections.sort(out, (x, y) -> parseInt(x[1]) - parseInt(y[1]));
        return out;
    }

    /**
     * Rows of a Wikidata answer in CSV (the first row is the header). Fields in quotes may hold commas, line
     * breaks and doubled quotes. Lines end in CRLF.
     */
    static List<String[]> csv(String text) {
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') quoted = false;
                else field.append(c);
            } else if (c == '"') {
                quoted = true;
                any = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
                any = true;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (any || field.length() > 0) {
                    row.add(field.toString());
                    rows.add(row.toArray(new String[0]));
                }
                row = new ArrayList<>();
                field.setLength(0);
                any = false;
            } else {
                field.append(c);
                any = true;
            }
        }
        if (any || field.length() > 0) {
            row.add(field.toString());
            rows.add(row.toArray(new String[0]));
        }
        return rows;
    }

    /** "http://www.wikidata.org/entity/Q123" as "Q123". */
    static String qid(String uri) {
        if (uri == null) return "";
        int slash = uri.lastIndexOf('/');
        return slash < 0 ? uri : uri.substring(slash + 1);
    }

    private static String[] curated(String[][] list, String id) {
        for (String[] s : list) if (s[0].equals(id)) return s;
        return null;
    }

    private static int rank(String[][] list, String id) {
        for (int i = 0; i < list.length; i++) if (list[i][0].equals(id)) return i;
        return -1;
    }

    /**
     * A series that is really a list of everything a studio or a phase made ("Walt Disney Animation Studios
     * feature film", "Marvel Cinematic Universe Phase Three", "list of Pixar films"): not a series to show.
     */
    static boolean listLike(String name) {
        String n = name.toLowerCase(Locale.US);
        return n.startsWith("list of") || n.contains("feature film") || n.contains("greatest") || n.contains("best films")
                || n.matches(".*\\bphase (one|two|three|four|five|six)\\b.*");
    }

    /**
     * What a title belongs to, from the rows {kind, item address, name, titles in it} of the links question (see
     * linksQuery). The row's series is the smallest real one with another title in it (Spider-Man: Homecoming is in
     * "Spider-Man" before it is in the Marvel Cinematic Universe); a famous one it is also in comes second. Studios
     * are only the well-known ones, most specific first, two at most.
     */
    static Links links(List<String[]> rows) {
        return links(rows, "");
    }

    /**
     * The same, for the title named `title`. Its row is the tightest real series, one named like the title first
     * ("Spider-Man" for Spider-Man: No Way Home, not "The Amazing Spider-Man"); a famous series of about the same
     * size takes its place ("James Bond", not "Eon James Bond series"). The second is a clearly bigger one it is
     * also in: a famous one, a universe (Wikidata's media franchise), or one at least half as big again. With no
     * series at all, the films it follows or is followed by make one. A character several titles share, or the work
     * they are based on, is kept apart (see Links.extra), and is the row when there is nothing else.
     */
    static Links links(List<String[]> rows, String title) {
        Links out = new Links();
        Map<String, String[]> series = new LinkedHashMap<>();
        List<String[]> chars = new ArrayList<>(), based = new ArrayList<>();
        String next = null;
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (r.length < 3) continue;
            String id = qid(r[1]), kind = r[0];
            int n = r.length > 3 ? parseInt(r[3]) : 0;
            if (id.isEmpty()) continue;
            if (SERIES.equals(kind) || "universe".equals(kind)) {
                String[] known = curated(FRANCHISES, id);
                String name = known != null ? known[1] : r[2].trim();
                if (name.isEmpty() || n < 2 || (known == null && listLike(name))) continue;
                String[] had = series.get(id);
                boolean universe = "universe".equals(kind) || (had != null && "Universe".equals(had[4]));
                if (had == null || n > parseInt(had[3])) series.put(id, new String[]{SERIES, id, name, String.valueOf(Math.max(n, had == null ? 0 : parseInt(had[3]))), universe ? "Universe" : "Series"});
                else if (universe) had[4] = "Universe";
            } else if ("next".equals(kind)) {
                if (next == null) next = id;
            } else if ("character".equals(kind) || "based".equals(kind)) {
                String name = r[2].trim();
                if (name.isEmpty() || n < 3 || listLike(name) || name.toLowerCase(Locale.US).startsWith("canon of")
                        && "character".equals(kind)) continue;
                ("character".equals(kind) ? chars : based).add(new String[]{SERIES, ("character".equals(kind) ? "char:" : "based:") + id,
                        name.replaceFirst("(?i)^canon of ", ""), String.valueOf(n), "character".equals(kind) ? "Character" : "Based on"});
            } else if (STUDIO.equals(kind)) {
                String[] known = curated(STUDIOS, id);
                if (known != null) out.studios.add(new String[]{STUDIO, id, known[1]});
            }
        }
        final String want = plain(title);
        List<String[]> all = new ArrayList<>(series.values());
        // Named like the title first, then the smallest.
        java.util.Collections.sort(all, (x, y) -> {
            boolean nx = namedLike(x[2], want), ny = namedLike(y[2], want);
            if (nx != ny) return nx ? -1 : 1;
            int d = parseInt(x[3]) - parseInt(y[3]);
            return d != 0 ? d : x[2].compareTo(y[2]);
        });
        String[] row = all.isEmpty() ? null : all.get(0);
        if (row != null && curated(FRANCHISES, row[1]) == null) {
            for (String[] s : all) {
                if (curated(FRANCHISES, s[1]) != null && parseInt(s[3]) >= parseInt(row[3]) && parseInt(s[3]) * 2 <= parseInt(row[3]) * 3) {
                    row = s;
                    break;
                }
            }
        }
        if (row != null) {
            out.series.add(new String[]{SERIES, row[1], row[2], row[3], row[4]});
            String[] second = null;
            for (String[] s : all) {
                int n = parseInt(s[3]), rn = parseInt(row[3]);
                if (s == row || n <= rn || plain(s[2]).equals(plain(row[2])) && !"Universe".equals(s[4])) continue;
                boolean big = rank(FRANCHISES, s[1]) >= 0 || "Universe".equals(s[4]) || n * 2 >= rn * 3;
                if (!big) continue;
                if (second == null || better(s, second)) second = s;
            }
            if (second != null) out.series.add(new String[]{SERIES, second[1], second[2], second[3], "Universe"});
        } else if (next != null) {
            out.series.add(new String[]{SERIES, "chain:" + next, baseTitle(title).isEmpty() ? "Sequels" : baseTitle(title), "2", "Series"});
        }
        // A character or the work behind it: one that is the title's own (few leading characters, or named like it or
        // like its series), and that says something the series does not already.
        List<String[]> lead = new ArrayList<>();
        for (String[] c : chars) if (chars.size() <= 2 || namedLike(c[2], want) || row != null && hasWords(row[2], c[2])) lead.add(c);
        lead.addAll(based);
        String[] extra = null;
        for (String[] c : lead) {
            // Only when it reaches further than the series do (Peter Parker's four films say nothing beside the MCU).
            boolean repeats = false;
            for (String[] s : out.series) if (plain(s[2]).equals(plain(c[2])) || parseInt(c[3]) <= parseInt(s[3])) repeats = true;
            if (!repeats && (extra == null || parseInt(c[3]) > parseInt(extra[3]))) extra = c;
        }
        if (out.series.isEmpty() && extra != null) {
            out.series.add(new String[]{SERIES, extra[1], extra[2], extra[3], "Series"});
            extra = null;
        }
        out.extra = extra;
        java.util.Collections.sort(out.studios, (x, y) -> rank(STUDIOS, x[1]) - rank(STUDIOS, y[1]));
        while (out.studios.size() > 2) out.studios.remove(out.studios.size() - 1);
        return out;
    }

    /** True when `name` has the words of `part`, whole ("James Bond" has "Bond", not "M"). */
    static boolean hasWords(String name, String part) {
        String n = " " + name.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]+", " ") + " ";
        String w = part.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return !w.isEmpty() && n.contains(" " + w + " ");
    }

    /**
     * A chain of sequels as Wikidata links it, kept to the titles with the line's base name: "followed by" is
     * sometimes set between unrelated films (Drishyam in Hindi led to Ishqiya), which must not join the row.
     */
    static List<String[]> sameLine(String name, List<String[]> titles) {
        String base = plain(baseTitle(name));
        List<String[]> out = new ArrayList<>();
        for (String[] t : titles) if (base.isEmpty() || plain(baseTitle(t[0])).equals(base)) out.add(t);
        return out;
    }

    /** A famous collection before an unknown one, then the famous list's order, then the bigger. */
    private static boolean better(String[] s, String[] than) {
        int a = rank(FRANCHISES, s[1]), b = rank(FRANCHISES, than[1]);
        if ((a >= 0) != (b >= 0)) return a >= 0;
        if (a >= 0) return a < b;
        return parseInt(s[3]) > parseInt(than[3]);
    }

    /** True when a collection's name starts the title's (plain) name, "the" and words like "trilogy" left out. */
    static boolean namedLike(String name, String plainTitle) {
        if (plainTitle.isEmpty()) return false;
        String n = plain(name.replaceFirst("(?i)\\s+(trilogy|film series|series|in film|films|saga|franchise)$", ""));
        String t = plainTitle;
        if (n.startsWith("the")) n = n.substring(3);
        if (t.startsWith("the")) t = t.substring(3);
        return !n.isEmpty() && t.startsWith(n);
    }

    /**
     * The titles of a collection from the rows {item address, IMDb id, name, date} of the members question:
     * {IMDb id, name, date "yyyy-mm-dd" or ""}, each IMDb id once (with its earliest date), in release order (the
     * newest first when `newestFirst`). Titles with no date go last either way; "untitled" plans are left out.
     */
    static List<String[]> members(List<String[]> rows, boolean newestFirst) {
        Map<String, String[]> byImdb = new LinkedHashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (r.length < 3) continue;
            String imdb = r[1].trim(), name = r[2].trim(), date = r.length > 3 && r[3].length() >= 10 ? r[3].substring(0, 10) : "";
            if (!imdb.matches("tt\\d+") || name.isEmpty() || name.toLowerCase(Locale.US).startsWith("untitled")) continue;
            String[] had = byImdb.get(imdb);
            String groups = r.length > 4 ? r[4].trim() : "";
            if (had == null) byImdb.put(imdb, new String[]{imdb, name, date, groups});
            else if (!date.isEmpty() && (had[2].isEmpty() || date.compareTo(had[2]) < 0)) had[2] = date;
        }
        List<String[]> out = new ArrayList<>(byImdb.values());
        java.util.Collections.sort(out, (x, y) -> {
            if (x[2].isEmpty() != y[2].isEmpty()) return x[2].isEmpty() ? 1 : -1;
            return newestFirst ? y[2].compareTo(x[2]) : x[2].compareTo(y[2]);
        });
        pickGroups(out);
        return out;
    }

    /**
     * The members (in release order, see members) reordered for the cut to MOST: the title `keep` and the others of
     * its own sub-series first, then the rest in the order of the question's rows (the best known first).
     */
    static List<String[]> famousFirst(List<String[]> members, List<String[]> rows, String keep) {
        Map<String, String[]> byImdb = new LinkedHashMap<>();
        for (String[] m : members) byImdb.put(m[0], m);
        String[] mine = keep == null ? null : byImdb.get(keep);
        String group = mine != null && mine.length > 3 ? mine[3] : "";
        List<String[]> first = new ArrayList<>(), rest = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            String[] m = rows.get(i).length > 1 ? byImdb.remove(rows.get(i)[1].trim()) : null;
            if (m == null) continue;
            boolean near = m == mine || !group.isEmpty() && m.length > 3 && group.equals(m[3]);
            (near ? first : rest).add(m);
        }
        if (first.remove(mine)) first.add(0, mine);        // the title itself before the rest of its series
        first.addAll(rest);
        first.addAll(byImdb.values());                     // none expected: every member came from a row
        return first;
    }

    /**
     * The catalogue's titles `got` (each found for wanted.get(from.get(i))) cut to MOST in the order they were
     * wanted, then put back in the collection's own order `inOrder`.
     */
    static List<String[]> mostOf(List<String[]> got, List<Integer> from, List<String[]> wanted, List<String[]> inOrder) {
        final Map<String[], Integer> at = new HashMap<>();
        for (int i = 0; i < inOrder.size(); i++) at.put(inOrder.get(i), i);
        List<Integer> picked = new ArrayList<>();
        for (int i = 0; i < got.size() && picked.size() < MOST; i++) picked.add(i);
        final List<Integer> fromF = from;
        java.util.Collections.sort(picked, (x, y) -> {
            Integer a = at.get(wanted.get(fromF.get(x))), b = at.get(wanted.get(fromF.get(y)));
            return Integer.compare(a == null ? Integer.MAX_VALUE : a, b == null ? Integer.MAX_VALUE : b);
        });
        List<String[]> out = new ArrayList<>();
        for (int i : picked) out.add(got.get(i));
        return out;
    }

    /**
     * Each member's own sub-series, from the names of all the series it is in (its fourth field, "a|b"): the one
     * most members share, short of all of them (the collection itself), lists left out ("Spider-Man" for
     * Homecoming, not "The Infinity Saga" that only two share here). The fourth field is then that name, or "".
     */
    static void pickGroups(List<String[]> members) {
        Map<String, Integer> size = new HashMap<>();
        for (String[] m : members) for (String g : groupsOf(m)) size.put(g, size.containsKey(g) ? size.get(g) + 1 : 1);
        for (String[] m : members) {
            String best = "";
            for (String g : groupsOf(m)) {
                int n = size.get(g);
                if (n < 2 || n >= members.size() || listLike(g)) continue;
                if (best.isEmpty() || n > size.get(best)) best = g;
            }
            if (m.length > 3) m[3] = best;
        }
    }

    private static List<String> groupsOf(String[] m) {
        List<String> out = new ArrayList<>();
        if (m.length > 3) for (String g : m[3].split("\\|")) if (!g.trim().isEmpty() && !out.contains(g.trim())) out.add(g.trim());
        return out;
    }

    /**
     * A collection's page in sections, each {heading, titles} in the collection's order: first `lead` (the series
     * the page was opened from, "This series"), then each sub-series in the order its first title came out, then
     * the rest under `restWords`. A title is in one section only. With nothing to group by, one section.
     */
    static List<Object[]> sections(List<String[]> titles, String[] leadName, List<String[]> lead, String restWords) {
        List<Object[]> out = new ArrayList<>();
        List<String> used = new ArrayList<>();
        if (lead != null && !lead.isEmpty()) {
            out.add(new Object[]{"This series   ·   " + leadName[2], new ArrayList<>(lead)});
            for (String[] t : lead) used.add(t[3]);
        }
        Map<String, List<String[]>> groups = new LinkedHashMap<>();
        List<String[]> rest = new ArrayList<>();
        for (String[] t : titles) {
            if (used.contains(t[3])) continue;
            used.add(t[3]);
            String g = t.length > 7 ? t[7] : "";
            if (g.isEmpty() || leadName != null && plain(g).equals(plain(leadName[2]))) rest.add(t);
            else {
                if (!groups.containsKey(g)) groups.put(g, new ArrayList<String[]>());
                groups.get(g).add(t);
            }
        }
        for (Map.Entry<String, List<String[]>> e : groups.entrySet()) {
            if (e.getValue().size() < 2) rest.addAll(e.getValue());          // a group of one says nothing
            else out.add(new Object[]{e.getKey(), e.getValue()});
        }
        if (!rest.isEmpty()) out.add(new Object[]{out.isEmpty() ? "" : restWords, rest});
        return out;
    }

    /** A name as compared: lower case, letters and digits only ("Spider-Man: Far from Home" = "spidermanfarfromhome"). */
    static String plain(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US).replace("&", "and").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /**
     * Which of the catalogue's answers {IMDb id, title, year} is the Wikidata title `imdb` named `name` from `date`:
     * the one with the same IMDb id; else one with the same name from the same year or the next (the two sometimes
     * hold different ids for one film). -1 when none is.
     */
    static int match(String imdb, String name, String date, List<String[]> found) {
        for (int i = 0; i < found.size(); i++) if (imdb.equals(found.get(i)[0])) return i;
        String want = plain(name), year = date.length() >= 4 ? date.substring(0, 4) : "";
        if (want.isEmpty() || year.isEmpty()) return -1;
        for (int i = 0; i < found.size(); i++) {
            String[] f = found.get(i);
            if (!plain(f[1]).equals(want) || f[2].isEmpty()) continue;
            int gap = parseInt(f[2]) - parseInt(year);
            if (gap == 0 || gap == 1 || gap == -1) return i;
        }
        return -1;
    }

    /** A certificate a child's profile may see. */
    static boolean kidOk(String age) {
        return age != null && KID_AGES.contains(age.trim());
    }

    /** The titles of a collection the viewer may see: all, or in a child's profile only those for children. */
    static List<String[]> forViewer(List<String[]> titles, boolean kid) {
        if (titles == null || !kid) return titles;
        List<String[]> out = new ArrayList<>();
        for (String[] t : titles) if (t.length > 6 && kidOk(t[6])) out.add(t);
        return out;
    }

    /**
     * The collections whose name (or one of its other words) starts with what was typed, or has a word that does:
     * "dune", "star w", "pixar", "007". Exact names first. `known` rows are {kind, id, name, other words}; four at most.
     */
    static List<String[]> find(String words, List<String[]> known) {
        String want = words.trim().toLowerCase(Locale.US);
        List<String[]> exact = new ArrayList<>(), rest = new ArrayList<>();
        if (want.length() < 2) return exact;
        List<String> ids = new ArrayList<>();
        for (String[] k : known) {
            if (ids.contains(k[1])) continue;
            String name = k[2].toLowerCase(Locale.US), more = k.length > 3 ? k[3].toLowerCase(Locale.US) : "";
            boolean hit = name.startsWith(want) || name.contains(" " + want) || (" " + more).contains(" " + want);
            if (!hit) continue;
            ids.add(k[1]);
            (name.equals(want) || name.equals("the " + want) ? exact : rest).add(k);
        }
        exact.addAll(rest);
        return exact.size() > 4 ? new ArrayList<>(exact.subList(0, 4)) : exact;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- the questions asked of Wikidata ---------------------------------------------------------------------

    /** The series a title (by IMDb id) is part of, with how many titles each has, and its production companies. */
    static String linksQuery(String imdb) {
        return linksQuery("P345", imdb);
    }

    /**
     * Everything a title (found by `property` = `value`: its IMDb or TMDB id) belongs to, in one question: its
     * series (P179) and universes (P8345) with how many titles each has, the titles it follows or is followed by,
     * its characters and what it is based on with how many titles share them, and its production companies.
     */
    static String linksQuery(String property, String value) {
        String has = " ?m wdt:P345 ?mi.";
        return "SELECT ?p ?s (SAMPLE(COALESCE(?le, ?lm)) AS ?name) (COUNT(DISTINCT ?m) AS ?n) WHERE {"
                + " ?f wdt:" + property + " \"" + value + "\"."
                + " { ?f wdt:P179 ?s. BIND(\"" + SERIES + "\" AS ?p) FILTER NOT EXISTS { ?s wdt:P31 wd:Q13406463 } ?m wdt:P179 ?s." + has + " }"
                + " UNION { ?f wdt:P8345 ?s. BIND(\"universe\" AS ?p) ?m wdt:P8345 ?s." + has + " }"
                + " UNION { ?f " + NEXT + " ?s. ?s wdt:P345 ?si. BIND(\"next\" AS ?p) BIND(?s AS ?m) }"
                + " UNION { ?f wdt:P674 ?s. BIND(\"character\" AS ?p) ?m wdt:P674 ?s." + has + " }"
                + " UNION { ?f wdt:P144 ?s. BIND(\"based\" AS ?p) ?m wdt:P144 ?s." + has + " }"
                + " UNION { ?f wdt:P272 ?s. BIND(\"" + STUDIO + "\" AS ?p) }"
                + " OPTIONAL { ?s rdfs:label ?le FILTER(lang(?le) = \"en\") } OPTIONAL { ?s rdfs:label ?lm FILTER(lang(?lm) = \"mul\") }"
                + " } GROUP BY ?p ?s";
    }

    /**
     * One step from a title to the titles it is linked to as a line: follows / followed by, replaces / replaced
     * by. (Remakes and other derivative works are not its series.)
     */
    private static final String NEXT = "(wdt:P155|wdt:P156|wdt:P1365|wdt:P1366)";

    /** The titles of a series (every one), or of a studio (its newest released ones), with names and dates. */
    static String membersQuery(String[] c) {
        boolean studio = STUDIO.equals(c[0]);
        String id = c[1], how;
        // How its titles are found: a studio's films, a chain of sequels, a character's or a work's, a series'.
        if (studio) how = " ?m wdt:P272 wd:" + id + ".";
        else if (id.startsWith("chain:")) {
            // Its own sequel line both ways (follows / followed by, replaces / replaced by), in its own language:
            // a remake (Drishyam in Hindi of Drishyam in Malayalam) has a line of its own and is not part of this one.
            // Walked one way at a time (earlier, then later), so the line does not branch off into other films.
            String q = "wd:" + id.substring(6);
            how = " { " + q + " (wdt:P155|wdt:P1365|^wdt:P156|^wdt:P1366)* ?m. } UNION { " + q + " (wdt:P156|wdt:P1366|^wdt:P155|^wdt:P1365)* ?m. }";
        }
        else if (id.startsWith("char:")) how = " ?m wdt:P674 wd:" + id.substring(5) + ".";
        else if (id.startsWith("based:")) how = " ?m wdt:P144 wd:" + id.substring(6) + ".";
        // A series' or universe's titles, and those of the series inside it one level down (Peter Jackson's
        // Middle-earth films are two trilogies, which are its members themselves and have no IMDb id).
        // As one path (a UNION of the two took Wikidata over a minute); the episodes this brings through a TV
        // series are left out below.
        else how = " ?m (wdt:P179|wdt:P8345)|(wdt:P179/(wdt:P179|wdt:P8345)) wd:" + id + ".";
        // For a series or universe, the names of the series each title is in, so its page can be shown in groups.
        boolean grouped = !studio && id.matches("Q\\d+");
        // One name each, from the label service: English first, then other languages (an Indian film may have no
        // English label); when it has none of those, its own title. The catalogue gives the name shown.
        return "SELECT ?m ?imdb (SAMPLE(IF(REGEX(STR(?ml), \"^Q[0-9]+$\") && BOUND(?t), STR(?t), STR(?ml))) AS ?name) (MIN(?d) AS ?date)"
                + (grouped ? " (GROUP_CONCAT(DISTINCT ?gl; separator=\"|\") AS ?groups)" : "") + " WHERE {"
                + how + " ?m wdt:P345 ?imdb."
                // Films and series only: never an episode or a season of one, a short film or a theme-park ride,
                // nor a video game (Star Wars has over a hundred with IMDb ids, which crowded out its newest films).
                + " FILTER NOT EXISTS { ?m wdt:P31 ?no. VALUES ?no { wd:Q21191270 wd:Q3464665 wd:Q24862 wd:Q17517379 wd:Q1144661 } }"
                + " FILTER NOT EXISTS { ?m wdt:P31/wdt:P279? wd:Q7889 }"
                + (studio ? " ?m wdt:P577 ?d." : " OPTIONAL { ?m wdt:P577|wdt:P580 ?d. } OPTIONAL { ?m wikibase:sitelinks ?n }")
                + " OPTIONAL { ?m wdt:P1476 ?t }"
                // For a series or universe, the names of the series each title is in, so its page can be grouped.
                + (grouped ? " OPTIONAL { ?m wdt:P179 ?g. FILTER(?g != wd:" + id + ") ?g rdfs:label ?gl FILTER(lang(?gl) = \"en\") }" : "")
                + " SERVICE wikibase:label { bd:serviceParam wikibase:language \"en,mul,hi,ml,ta,te,kn,bn,mr,fr,es,de,it,pt,ja,ko,zh\". ?m rdfs:label ?ml. }"
                // A big series keeps its best-known titles (by how many Wikipedias have a page on each), never a
                // random hundred and twenty.
                + " } GROUP BY ?m ?imdb" + (studio ? " HAVING (MIN(?d) <= NOW()) ORDER BY DESC(?date) LIMIT " + MOST
                : " ORDER BY DESC(MAX(?n)) LIMIT " + (MOST * 2));
    }

    private static String ask(String sparql) throws Exception {
        if (quietMs() > 0) throw new Busy();     // Wikidata asked for quiet (here or in Connections): nothing sent
        HttpURLConnection c = (HttpURLConnection) new URL("https://query.wikidata.org/sparql?query="
                + URLEncoder.encode(sparql, "UTF-8")).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Accept", "text/csv");
            // Wikidata asks every program to say what it is; nothing about the viewer is sent.
            c.setRequestProperty("User-Agent", "tvhome-launcher/2.0 (Android TV home screen; looks up film series and studios)");
            c.setUseCaches(true);           // a public question: may be answered from the web cache (Kit.netCache)
            busy(c);
            try (InputStream in = c.getInputStream()) {
                return new String(Kit.readAll(in, 2_000_000), "UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    // ---- kept answers -----------------------------------------------------------------------------------------

    /** What each title (by IMDb id) belongs to, with when it was asked: {Links, Long}. The newest 300. */
    private static final Map<String, Object[]> links = new LinkedHashMap<String, Object[]>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 300;
        }
    };
    /** Each collection's titles (by Wikidata id), with when they were asked: {List, Long}. The newest 24. */
    private static final Map<String, Object[]> titles = new LinkedHashMap<String, Object[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 24;
        }
    };
    /** Questions that failed, by what was asked, and when: not asked again for ten minutes. */
    private static final Map<String, Long> failed = new HashMap<>();
    private static boolean restored;
    /**
     * Where they are kept on the stick: a file of their own (see Connections.Kept), no longer the settings. Version
     * 3: video games and short films are left out of a collection, and a big one keeps its best-known titles, so
     * what version 2 said (Star Wars without its newest films) is asked again; its links are still good.
     */
    private static final String FILE = "franchise3.json";
    /** Where they were kept in the settings before: the links are read once from there, then all are taken out. */
    private static final String OLD_LINKS = "sets_links2";
    private static final String[] OLD_KEYS = {"sets_links1", "sets_titles1", OLD_LINKS, "sets_titles2"};

    /** What a title belongs to if it is known now (no network; null when it must be asked). Main thread is fine. */
    static synchronized Links knownLinks(String imdb) {
        Object[] l = links.get(imdb);
        return l == null || System.currentTimeMillis() - (Long) l[1] > MAX_AGE_MS ? null : (Links) l[0];
    }

    /** A collection's titles if known now (no network), else null. */
    static synchronized List<String[]> knownTitles(String id) {
        Object[] t = titles.get(id);
        if (t == null) return null;
        List<String[]> got = (List<String[]>) t[0];
        return System.currentTimeMillis() - (Long) t[1] > maxAge(id, got.size()) ? null : got;
    }

    /** How long a list one title long is trusted: a catalogue lookup that half failed must not hide a row for weeks. */
    static final long THIN_AGE_MS = 3600_000;

    /**
     * How long a collection's titles are kept. A Wikidata collection found with fewer than two titles in the
     * catalogue is asked again after an hour: when the catalogue's answer came back short (busy, or cut), the
     * title page's "In this universe" row (Breaking Bad's) stayed hidden for the two weeks such a list was kept.
     * The catalogue's own series (jw:) are made only from titles it gave, so they keep the full time.
     */
    static long maxAge(String id, int size) {
        return size < 2 && !id.startsWith("jw:") ? THIN_AGE_MS : MAX_AGE_MS;
    }

    private static synchronized boolean recentlyFailed(String key) {
        Long at = failed.get(key);
        return at != null && System.currentTimeMillis() - at < 10 * 60_000;
    }

    private static synchronized void fail(String key) {
        failed.put(key, System.currentTimeMillis());
    }

    /** What a title belongs to, asked of Wikidata when not known; null when that failed. Off the main thread. */
    static Links linksFor(SharedPreferences p, String imdb) {
        return linksFor(p, imdb, imdb, "", "", false);
    }

    /** Under what a title's links are kept: its IMDb id, else its catalogue id. */
    static String linksKey(String imdb, String id) {
        return imdb != null && imdb.matches("tt\\d+") ? imdb : "id:" + id;
    }

    /**
     * What the title `key` (see linksKey) belongs to, asked when not known; null when that failed. It is found by its
     * IMDb id; a re-release or special edition with none ("Avengers Endgame: Encore") by the IMDb id of the film it
     * is, found in the catalogue by name; else by its TMDB id. When Wikidata gives no series, or only a big one
     * (Iron Man is only in the Marvel Cinematic Universe there), the catalogue's own titles with the same base name
     * (Iron Man, Iron Man 2, Iron Man 3) make the row. One question to Wikidata, at most one to the catalogue.
     * Off the main thread.
     */
    static Links linksFor(SharedPreferences p, String key, String imdb, String tmdb, String title, boolean show) {
        restore(p);
        Links have = knownLinks(key);
        String[] had = have == null ? null : have.row();
        // The catalogue's own series is kept with its titles; when those have been let go, it is all asked again.
        boolean lost = had != null && had[1].startsWith("jw:") && knownTitles(had[1]) == null;
        if ((have != null && !lost) || recentlyFailed("l" + key)) return have;
        try {
            String name = title == null ? "" : title, plainName = stripEdition(name);
            // A special edition is the film itself: its own IMDb id (when it has one) is unknown to Wikidata.
            if (!plainName.equals(name.trim())) {
                String film = Charts.imdbByName(p, plainName, show);
                if (film.matches("tt\\d+")) imdb = film;
            }
            Links got;
            if (imdb != null && imdb.matches("tt\\d+")) got = links(csv(ask(linksQuery("P345", imdb))), plainName);
            else if (tmdb != null && tmdb.matches("\\d+")) got = links(csv(ask(linksQuery(show ? "P4983" : "P4947", tmdb))), plainName);
            else got = new Links();
            String[] row = got.row();
            if (!plainName.isEmpty() && (row == null || parseInt(row[3]) > 20)) {
                // The catalogue's own series by name; the big Wikidata one, if any, becomes the bigger one it is also in.
                List<String[]> same;
                try {
                    same = sameBase(plainName, show, Charts.search(p, baseTitle(plainName), true));
                } catch (Exception e) {
                    same = new ArrayList<>();              // what Wikidata said is still worth keeping
                }
                if (!same.isEmpty()) {
                    String id = "jw:" + plain(baseTitle(plainName)) + (show ? ":s" : ":m");
                    synchronized (Franchise.class) {
                        titles.put(id, new Object[]{same, System.currentTimeMillis()});
                    }
                    String[] mine = {SERIES, id, baseTitle(plainName), String.valueOf(same.size()), "Series"};
                    if (row == null) got.series.add(mine);
                    else {
                        got.series.clear();
                        got.series.add(mine);
                        got.series.add(new String[]{SERIES, row[1], row[2], row[3], "Universe"});
                    }
                }
            }
            synchronized (Franchise.class) {
                links.put(key, new Object[]{got, System.currentTimeMillis()});
            }
            save(p);
            return got;
        } catch (Exception e) {
            Log.w(TAG, "links failed: " + e.getClass().getSimpleName());
            if (!(e instanceof Busy)) fail("l" + key);      // "too many" is not "nothing there": asked again later
            return null;
        }
    }

    /**
     * A collection's titles as Encore's list items (with a seventh field, the certificate), in release order for
     * a series and newest first for a studio; null when they could not be fetched. Off the main thread.
     */
    static List<String[]> titlesOf(SharedPreferences p, String[] c) {
        return titlesOf(p, c, "");
    }

    /**
     * As above, asked from the page of the title `keep` (its IMDb id, or ""): when the collection has more titles in
     * the catalogue than a page shows, that title and the others of its own series are kept, then the best known.
     * The cut is made after the catalogue has been asked: titles it does not have must not take up places.
     */
    static List<String[]> titlesOf(SharedPreferences p, String[] c, String keep) {
        restore(p);
        List<String[]> have = knownTitles(c[1]);
        if (have != null || recentlyFailed("t" + c[1])) return have;
        if (c[1].startsWith("jw:")) return null;          // the catalogue's own series: kept when it was found, or gone
        try {
            List<String[]> rows = csv(ask(membersQuery(c)));
            List<String[]> inOrder = members(rows, STUDIO.equals(c[0]));
            List<String[]> wanted = famousFirst(inOrder, rows, keep);
            List<Integer> from = new ArrayList<>();
            List<String[]> got = Charts.byImdb(p, wanted, from);
            got = mostOf(got, from, wanted, inOrder);
            if (c[1].startsWith("chain:")) got = sameLine(c[2], got);
            synchronized (Franchise.class) {
                titles.put(c[1], new Object[]{got, System.currentTimeMillis()});
            }
            remember(p, c);
            save(p);
            return got;
        } catch (Exception e) {
            Log.w(TAG, "titles failed: " + e.getClass().getSimpleName());
            if (!(e instanceof Busy)) fail("t" + c[1]);
            return null;
        }
    }

    /** Lite mode: everything kept is forgotten. */
    static synchronized void purge(SharedPreferences p) {
        links.clear();
        titles.clear();
        p.edit().remove("sets_links1").remove("sets_titles1").remove(OLD_LINKS).remove("sets_titles2").remove("sets_seen1").apply();
        Connections.Kept.delete(FILE);
    }

    /** Keeps what is known on the stick, a few seconds later and off the main thread (see Connections.Kept). */
    private static void save(SharedPreferences p) {
        Connections.Kept.later(FILE, Franchise::keptJson);
    }

    /** What is known as one JSON text, {links, titles}; null when it could not be made. */
    private static String keptJson() {
        try {
            JSONObject l = new JSONObject(), t = new JSONObject();
            synchronized (Franchise.class) {
                for (Map.Entry<String, Object[]> e : links.entrySet()) {
                    JSONArray arr = new JSONArray().put((Long) e.getValue()[1]);
                    Links one = (Links) e.getValue()[0];
                    for (String[] c : one.all()) arr.put(new JSONArray().put(c[0]).put(c[1]).put(c[2]).put(c.length > 3 ? c[3] : "")
                            .put(c.length > 4 ? c[4] : "").put(c == one.extra ? "extra" : ""));
                    l.put(e.getKey(), arr);
                }
                for (Map.Entry<String, Object[]> e : titles.entrySet()) {
                    JSONArray arr = new JSONArray().put((Long) e.getValue()[1]);
                    for (String[] x : (List<String[]>) e.getValue()[0]) {
                        JSONArray one = new JSONArray();
                        for (String f : x) one.put(f);
                        arr.put(one);
                    }
                    t.put(e.getKey(), arr);
                }
            }
            return new JSONObject().put("links", l).put("titles", t).toString();
        } catch (Exception e) {
            Log.w(TAG, "save failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Reads what was kept on the stick, once a run (off the main thread: it can be a few hundred kilobytes). Not
     * before the launcher has said where its files are: then it is read on the next ask.
     */
    private static void restore(SharedPreferences p) {
        synchronized (Franchise.class) {
            if (restored) return;
        }
        String kept = Connections.Kept.read(FILE);
        if (kept == null) return;
        synchronized (Franchise.class) {
            if (restored) return;
            restored = true;
        }
        try {
            JSONObject all = kept.isEmpty() ? null : new JSONObject(kept);
            // Not in a file yet: the links the settings held, once (the titles are asked again, see FILE).
            JSONObject l = all != null ? all.optJSONObject("links") : new JSONObject(p.getString(OLD_LINKS, "{}"));
            JSONObject t = all != null ? all.optJSONObject("titles") : null;
            if (l == null) l = new JSONObject();
            if (t == null) t = new JSONObject();
            synchronized (Franchise.class) {
                for (java.util.Iterator<String> it = l.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray arr = l.getJSONArray(k);
                    Links one = new Links();
                    for (int i = 1; i < arr.length(); i++) {
                        JSONArray c = arr.getJSONArray(i);
                        String[] row = {c.getString(0), c.getString(1), c.getString(2), c.optString(3), c.optString(4)};
                        if ("extra".equals(c.optString(5))) one.extra = row;
                        else if (SERIES.equals(row[0])) one.series.add(row);
                        else one.studios.add(new String[]{row[0], row[1], row[2]});
                    }
                    if (!links.containsKey(k)) links.put(k, new Object[]{one, arr.getLong(0)});
                }
                for (java.util.Iterator<String> it = t.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONArray arr = t.getJSONArray(k);
                    List<String[]> list = new ArrayList<>();
                    for (int i = 1; i < arr.length(); i++) {
                        JSONArray x = arr.getJSONArray(i);
                        String[] one = new String[x.length()];
                        for (int f = 0; f < one.length; f++) one[f] = x.getString(f);
                        list.add(one);
                    }
                    if (!titles.containsKey(k)) titles.put(k, new Object[]{list, arr.getLong(0)});
                }
            }
            if (all == null && l.length() > 0) save(p);
        } catch (Exception e) {
            Log.w(TAG, "restore failed: " + e.getClass().getSimpleName());
        }
        Connections.Kept.forget(p, OLD_KEYS);
    }

    // ---- following, and the names the search knows ------------------------------------------------------------

    /** The collections the viewer follows: {kind, id, name}, in the order followed. */
    static List<String[]> followed(SharedPreferences p) {
        return read(p, "sets_followed");
    }

    static boolean follows(SharedPreferences p, String id) {
        for (String[] c : followed(p)) if (c[1].equals(id)) return true;
        return false;
    }

    /** Follows a collection, or stops following it. False when it is not followed and the most already are. */
    static boolean toggleFollow(SharedPreferences p, String[] c) {
        List<String[]> all = followed(p);
        boolean had = false;
        for (java.util.Iterator<String[]> it = all.iterator(); it.hasNext(); ) {
            if (it.next()[1].equals(c[1])) {
                it.remove();
                had = true;
            }
        }
        if (!had && all.size() >= MAX_FOLLOWED) return false;
        if (!had) all.add(new String[]{c[0], c[1], c[2]});
        write(p, "sets_followed", all);
        return true;
    }

    /** A collection whose page was opened: the search knows it from then on (the newest 60). */
    private static void remember(SharedPreferences p, String[] c) {
        List<String[]> seen = read(p, "sets_seen1");
        for (java.util.Iterator<String[]> it = seen.iterator(); it.hasNext(); ) if (it.next()[1].equals(c[1])) it.remove();
        seen.add(0, new String[]{c[0], c[1], c[2]});
        while (seen.size() > 60) seen.remove(seen.size() - 1);
        write(p, "sets_seen1", seen);
    }

    /**
     * Every collection the search can find, as {kind, id, name, other words}: the ones followed, the famous series
     * and studios, then any opened before. In a child's profile only those for children (and followed ones).
     */
    static List<String[]> known(SharedPreferences p, boolean kid) {
        List<String[]> out = new ArrayList<>();
        for (String[] c : followed(p)) out.add(new String[]{c[0], c[1], c[2], ""});
        for (String[] f : FRANCHISES) if (!kid || "1".equals(f[3])) out.add(new String[]{SERIES, f[0], f[1], f[2]});
        for (String[] s : STUDIOS) if (!kid || "1".equals(s[2])) out.add(new String[]{STUDIO, s[0], s[1], ""});
        if (!kid) for (String[] c : read(p, "sets_seen1")) out.add(new String[]{c[0], c[1], c[2], ""});
        return out;
    }

    private static List<String[]> read(SharedPreferences p, String key) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(p.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONArray c = arr.getJSONArray(i);
                out.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void write(SharedPreferences p, String key, List<String[]> all) {
        JSONArray arr = new JSONArray();
        for (String[] c : all) arr.put(new JSONArray().put(c[0]).put(c[1]).put(c[2]));
        p.edit().putString(key, arr.toString()).apply();
    }
    // ---- Wikidata's "too many questions" -------------------------------------------------------------------

    /**
     * Until when Wikidata asked for quiet (it answers 429 to bursts). Shared by these lookups and Connections', as
     * both ask query.wikidata.org: neither asks, nor the warm-up, before then.
     */
    static volatile long quietUntil;

    /** How long Wikidata still wants quiet, in ms (0: none). */
    static long quietMs() {
        return Math.max(0, quietUntil - System.currentTimeMillis());
    }

    /** Wikidata said "too many": nothing is wrong with the question, it is asked again later. */
    static final class Busy extends java.io.IOException {
        Busy() {
            super("busy");
        }
    }

    /** After a question is sent: on 429, quiet for as long as Wikidata says (a minute if it does not), and Busy. */
    static void busy(HttpURLConnection c) throws java.io.IOException {
        long quiet = busyFor(c);
        if (quiet == 0) return;
        quietUntil = System.currentTimeMillis() + quiet;
        throw new Busy();
    }

    /** After a question is sent: how long to keep quiet in ms, 0 unless Wikidata answered 429 (see quietFor). */
    static long busyFor(HttpURLConnection c) throws java.io.IOException {
        return c.getResponseCode() != 429 ? 0 : quietFor(c.getHeaderField("Retry-After"));
    }

    /** How long to keep quiet for a Retry-After of `said` seconds: 10 s to 10 min, a minute when unreadable. */
    static long quietFor(String said) {
        try {
            long s = Long.parseLong(said == null ? "" : said.trim());
            return Math.max(10, Math.min(600, s)) * 1000L;
        } catch (NumberFormatException e) {
            return 60_000L;
        }
    }
}
