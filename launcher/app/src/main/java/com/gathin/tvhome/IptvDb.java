package com.gathin.tvhome;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.JsonReader;
import android.util.JsonToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The IPTV catalogue on disk. An account can carry a hundred thousand titles, far too many to hold in memory
 * or to search by walking a list, so they live in a small database: opening the app reads nothing but counts,
 * a category is one indexed query, and search is one query off the main thread.
 *
 * Lists are written here once when they are fetched (the provider's reply is read as a stream, never as one
 * large text) and stay until the next refresh.
 */
final class IptvDb extends SQLiteOpenHelper {

    private static IptvDb one;

    static synchronized IptvDb get(Context c) {
        if (one == null) one = new IptvDb(c.getApplicationContext());
        return one;
    }

    private IptvDb(Context c) {
        super(c, "iptv.db", null, 4);
        setWriteAheadLoggingEnabled(true);          // screens keep reading while a refresh is being written
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE item(_id INTEGER PRIMARY KEY, kind INTEGER, sid TEXT, name TEXT, clean TEXT, plain TEXT, icon TEXT,"
                + " cat TEXT, ext TEXT, year INTEGER, rating REAL, added INTEGER, num INTEGER, epg TEXT, archive INTEGER, q INTEGER, genre TEXT, lang TEXT)");
        db.execSQL("CREATE UNIQUE INDEX item_key ON item(kind, sid)");
        db.execSQL("CREATE INDEX item_cat ON item(kind, cat)");
        db.execSQL("CREATE INDEX item_plain ON item(kind, plain)");
        db.execSQL("CREATE INDEX item_added ON item(kind, added)");
        db.execSQL("CREATE TABLE cat(kind INTEGER, cid TEXT, name TEXT, pos INTEGER, n INTEGER DEFAULT 0, lang TEXT)");
        db.execSQL("CREATE TABLE epg(sid TEXT, start INTEGER, stop INTEGER, title TEXT, about TEXT, fetched INTEGER)");
        db.execSQL("CREATE INDEX epg_sid ON epg(sid, start)");
    }

    /** An older build put back over a newer one: its tables are made afresh (the lists come again at the next refresh). */
    @Override
    public void onDowngrade(SQLiteDatabase db, int from, int to) {
        android.database.Cursor t = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata'", null);
        List<String> names = new ArrayList<>();
        while (t.moveToNext()) names.add(t.getString(0));
        t.close();
        for (String n : names) db.execSQL("DROP TABLE IF EXISTS " + n);
        onCreate(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int from, int to) {
        db.execSQL("DROP TABLE IF EXISTS item");
        db.execSQL("DROP TABLE IF EXISTS cat");
        db.execSQL("DROP TABLE IF EXISTS epg");
        onCreate(db);
    }

    /** Told how far an import has got, every couple of thousand titles. */
    interface Progress {
        void at(int count);
    }

    /** Empties everything (another account, or signed out). */
    void clear() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("item", null, null);
        db.delete("cat", null, null);
        db.delete("epg", null, null);
        changes++;
    }

    /**
     * Replaces one library (0 live, 1 films, 2 series) with what the provider sent: `cats` and `list` are its
     * two replies saved to disk. All or nothing: if anything fails the old library stays. Returns how many
     * titles went in.
     */
    int replace(int kind, File cats, File list, Progress progress) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        int count = 0;
        replacing = true;
        db.beginTransaction();
        try {
            String[] k = {String.valueOf(kind)};
            db.delete("item", "kind=?", k);
            db.delete("cat", "kind=?", k);
            SQLiteStatement addCat = db.compileStatement("INSERT INTO cat(kind, cid, name, pos, lang) VALUES(?,?,?,?,?)");
            try (JsonReader r = new JsonReader(new InputStreamReader(new FileInputStream(cats), StandardCharsets.UTF_8))) {
                r.setLenient(true);
                r.beginArray();
                int pos = 0;
                while (r.hasNext()) {
                    String id = "", name = "";
                    r.beginObject();
                    while (r.hasNext()) {
                        String n = r.nextName();
                        if (n.equals("category_id")) id = str(r);
                        else if (n.equals("category_name")) name = str(r);
                        else r.skipValue();
                    }
                    r.endObject();
                    addCat.bindLong(1, kind);
                    addCat.bindString(2, id);
                    addCat.bindString(3, name.trim());
                    addCat.bindLong(4, pos++);
                    addCat.bindString(5, kind == Xtream.LIVE ? "" : Xtream.language(name, true));
                    addCat.executeInsert();
                }
                r.endArray();
            }
            // A category's name often says the quality of everything in it ("ENGLISH | 4K").
            Map<String, Integer> catQuality = new HashMap<>();
            Map<String, String> catLang = new HashMap<>();
            try (Cursor c = db.rawQuery("SELECT cid, name, lang FROM cat WHERE kind=" + kind, null)) {
                while (c.moveToNext()) {
                    catQuality.put(c.getString(0), Xtream.quality(c.getString(1)));
                    catLang.put(c.getString(0), c.getString(2));
                }
            }
            SQLiteStatement add = db.compileStatement("INSERT OR REPLACE INTO item(kind, sid, name, clean, plain, icon, cat, ext, year,"
                    + " rating, added, num, epg, archive, q, genre, lang) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)");
            try (JsonReader r = new JsonReader(new java.io.BufferedReader(new InputStreamReader(new FileInputStream(list), StandardCharsets.UTF_8), 1 << 16))) {
                r.setLenient(true);
                r.beginArray();
                while (r.hasNext()) {
                    String id = "", name = "", icon = "", cat = "", ext = "", year = "", rating = "", added = "", num = "", epg = "", archive = "", archiveDays = "", genre = "";
                    r.beginObject();
                    while (r.hasNext()) {
                        switch (r.nextName()) {
                            case "stream_id":
                            case "series_id": id = str(r); break;
                            case "name": name = str(r); break;
                            case "stream_icon":
                            case "cover": icon = str(r); break;
                            case "category_id": cat = str(r); break;
                            case "container_extension": ext = str(r); break;
                            case "rating": rating = str(r); break;
                            case "added":
                            case "last_modified": added = str(r); break;
                            case "num": num = str(r); break;
                            case "epg_channel_id": epg = str(r); break;
                            case "tv_archive": archive = str(r); break;
                            case "tv_archive_duration": archiveDays = str(r); break;
                            case "genre": genre = str(r); break;
                            case "year":
                            case "releaseDate": { String y = str(r); if (y.length() >= 4 && year.isEmpty()) year = y.substring(0, 4); break; }
                            default: r.skipValue();
                        }
                    }
                    r.endObject();
                    if (id.isEmpty() || name.isEmpty()) continue;
                    String clean = kind == Xtream.LIVE ? name.trim() : Xtream.clean(name);
                    if (year.isEmpty() && kind != Xtream.LIVE) year = Xtream.yearIn(name);
                    add.bindLong(1, kind);
                    add.bindString(2, id);
                    add.bindString(3, name.trim());
                    add.bindString(4, clean);
                    add.bindString(5, Xtream.identity(clean));
                    add.bindString(6, icon);
                    add.bindString(7, cat);
                    add.bindString(8, ext);
                    add.bindLong(9, number(year));
                    add.bindDouble(10, real(rating));
                    add.bindLong(11, number(added));
                    add.bindLong(12, num.isEmpty() ? count + 1 : number(num));
                    add.bindString(13, epg);
                    // Catch-up: the column holds the days a channel keeps (at least 1 where it keeps any), 0 for none.
                    add.bindLong(14, number(archive) != 0 ? Math.max(1, number(archiveDays)) : 0);
                    int q = Xtream.quality(name);
                    Integer fromCat = catQuality.get(cat);
                    add.bindLong(15, q != 0 ? q : fromCat == null ? 0 : fromCat);
                    add.bindString(16, genre);
                    // The language a title's own name states wins; otherwise its category's.
                    String lang = kind == Xtream.LIVE ? "" : Xtream.language(name, false);
                    if (lang.isEmpty() && catLang.get(cat) != null) lang = catLang.get(cat);
                    add.bindString(17, lang);
                    add.executeInsert();
                    if (++count % 2000 == 0 && progress != null) progress.at(count);
                }
                r.endArray();
            }
            db.execSQL("UPDATE cat SET n=(SELECT COUNT(*) FROM item WHERE item.kind=cat.kind AND item.cat=cat.cid) WHERE kind=" + kind);
            if (kind != Xtream.LIVE) foldLanguageNames(db, kind);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            replacing = false;
            changes++;
        }
        replaced.incrementAndGet(kind);
        return count;
    }

    /**
     * How many times each library (0 live, 1 films, 2 series) has been replaced in this run. A replaced library's
     * rows all have new numbers, so a list on screen that still holds the old ones must be drawn again.
     */
    static final java.util.concurrent.atomic.AtomicIntegerArray replaced = new java.util.concurrent.atomic.AtomicIntegerArray(3);

    /**
     * Some providers write a version's language into its name without brackets: "Drishyam Hindi (2015)" beside
     * "Drishyam (2015)". Where the shorter name exists with the same year, the longer one is that film in that
     * language: it takes the shorter name (so the two fold into one title) and the language. A title that merely
     * ends in a language's name ("Broken English") has no such twin and is left alone.
     */
    private static void foldLanguageNames(SQLiteDatabase db, int kind) {
        // A stray full stop left standing after the name ("Drishyam 2 ."): gone.
        db.execSQL("UPDATE item SET clean = rtrim(substr(clean, 1, length(clean) - 2)) WHERE kind=" + kind + " AND clean LIKE '% .' AND length(clean) > 3");
        for (String w : Xtream.languageWords()) {
            int n = w.length();
            db.execSQL("UPDATE item SET clean = rtrim(substr(clean, 1, length(clean) - " + n + ")), plain = substr(plain, 1, length(plain) - " + n + "),"
                    + " lang = CASE WHEN lang='' THEN '" + w + "' ELSE lang END"
                    + " WHERE kind=" + kind + " AND year>0 AND plain LIKE '%" + w + "' AND length(plain) > " + (n + 2)
                    + " AND lower(substr(clean, length(clean) - " + (n - 1) + ")) = '" + w + "'"
                    + " AND EXISTS (SELECT 1 FROM item b WHERE b.kind=item.kind AND b.year=item.year AND b.plain = substr(item.plain, 1, length(item.plain) - " + n + "))");
        }
    }

    /** The same folding for lists that were saved before it existed. Run once, off the main thread. */
    void foldLanguageNames() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            foldLanguageNames(db, Xtream.MOVIES);
            foldLanguageNames(db, Xtream.SERIES);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            changes++;
        }
    }

    private static String str(JsonReader r) throws Exception {
        JsonToken t = r.peek();
        if (t == JsonToken.NULL) {
            r.nextNull();
            return "";
        }
        if (t == JsonToken.BOOLEAN) return String.valueOf(r.nextBoolean());
        if (t == JsonToken.STRING || t == JsonToken.NUMBER) return r.nextString();
        r.skipValue();
        return "";
    }

    private static long number(String s) {
        try {
            return s.isEmpty() ? 0 : (long) Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static double real(String s) {
        try {
            return s.isEmpty() ? 0 : Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- reading ---------------------------------------------------------------------------------------

    private static final String COLS = "_id, kind, sid, name, clean, icon, cat, ext, year, rating, added, num, epg, archive, q, lang";

    private static Xtream.Item item(Cursor c) {
        Xtream.Item x = new Xtream.Item();
        x.row = c.getLong(0);
        x.kind = c.getInt(1);
        x.id = c.getString(2);
        x.name = c.getString(3);
        x.clean = c.getString(4);
        x.icon = c.getString(5);
        x.cat = c.getString(6);
        x.ext = c.getString(7);
        int year = c.getInt(8);
        x.year = year > 0 ? String.valueOf(year) : "";
        x.rating = (float) c.getDouble(9);
        x.added = c.getLong(10);
        x.num = c.getInt(11);
        x.epg = c.getString(12);
        x.archiveDays = c.getInt(13);
        x.archive = x.archiveDays != 0;
        x.q = c.getInt(14);
        x.lang = c.getString(15) == null ? "" : c.getString(15);
        return x;
    }

    int count(int kind) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM item WHERE kind=" + kind, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** A library's categories in the provider's order, without the empty ones. */
    List<Xtream.Cat> cats(int kind) {
        List<Xtream.Cat> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT cid, name, n, lang FROM cat WHERE kind=" + kind + " AND n>0 ORDER BY pos", null)) {
            while (c.moveToNext()) {
                Xtream.Cat x = new Xtream.Cat();
                x.id = c.getString(0);
                x.name = c.getString(1);
                x.count = c.getInt(2);
                x.lang = c.getString(3) == null ? "" : c.getString(3);
                out.add(x);
            }
        }
        return out;
    }

    /** How a list can be ordered. Channels offer only the last three. */
    static final String[] SORTS = {"Recently added", "Year: newest first", "Year: oldest first", "Best rated", "A to Z", "Z to A", "Provider's order"};
    private static final String[] ORDER = {"added DESC, _id DESC", "year DESC, added DESC",
            "CASE WHEN year=0 THEN 9999 ELSE year END, clean COLLATE NOCASE", "rating DESC, added DESC",
            "clean COLLATE NOCASE, _id", "clean COLLATE NOCASE DESC, _id", "num, _id"};

    /**
     * The row numbers of one selection, in order: a category (`cat`), everything ("*", minus hidden categories),
     * or a set of titles by their own ids (`only`, for favourites). Holding only numbers keeps even a list of
     * every film small; the rows themselves are read a screenful at a time.
     */
    long[] ids(int kind, String cat, List<String> only, List<String> hidden, int sort) {
        return ids(kind, cat, only, hidden, sort, "", null);
    }

    /** As above, narrowed further by `filter` (SQL after AND, with its `filterArgs`), for quality, rating, year, genre. */
    long[] ids(int kind, String cat, List<String> only, List<String> hidden, int sort, String filter, List<String> filterArgs) {
        return select(kind, cat, only, hidden, sort, filter, filterArgs, null).ids;
    }

    /** A selection: the rows in order and, where versions of one title were folded into one row, how many each stands for. */
    static final class Sel {
        long[] ids = new long[0];
        byte[] versions;
    }

    /**
     * As ids(), and with `rank` (see Xtream.rank) the versions of one title (the same name and year in several
     * languages or qualities) become a single row: the best of them by that rank. `cat` may also be "#a,b,c": several categories.
     */
    Sel select(int kind, String cat, List<String> only, List<String> hidden, int sort, String filter, List<String> filterArgs, String rank) {
        return select(kind, cat, only, hidden, sort, filter, filterArgs, rank, false);
    }

    /** How a title's row is tied to the scores looked up for it (the `meta` table), and its best-known score out of ten. */
    static final String SCORES = " LEFT JOIN meta m ON m.key = (item.kind || '|' || item.plain || '|' || CASE WHEN item.year>0 THEN item.year ELSE '' END)";
    static final String BEST_SCORE = "CAST(COALESCE(NULLIF(m.imdb,''), rating) AS REAL)";

    /** With `scores`, the filter may name m.imdb and m.tomato, and "Best rated" orders by IMDb where it is known. */
    Sel select(int kind, String cat, List<String> only, List<String> hidden, int sort, String filter, List<String> filterArgs, String rank, boolean scores) {
        return select(kind, cat, only, hidden, sort, filter, filterArgs, rank, scores, null);
    }

    /** As above; the stream ids in `sink` (channels not working today) go to the end, in their order otherwise. */
    Sel select(int kind, String cat, List<String> only, List<String> hidden, int sort, String filter, List<String> filterArgs, String rank, boolean scores,
               List<String> sink) {
        return select(kind, cat, only, hidden, sort, filter, filterArgs, rank, scores, sink, 0);
    }

    /**
     * Appends the values of an IN (...) list: as ? arguments, but as escaped literals when there are many, since a
     * statement takes at most 999 arguments (older SQLite) and a long list would throw.
     */
    private static void inList(StringBuilder sb, List<String> vals, List<String> args) {
        boolean inline = vals.size() > 200;
        for (int i = 0; i < vals.size(); i++) {
            if (i > 0) sb.append(',');
            if (inline) sb.append(android.database.DatabaseUtils.sqlEscapeString(vals.get(i)));
            else {
                sb.append('?');
                args.add(vals.get(i));
            }
        }
    }

    /** As above, at most `limit` rows (0: all). */
    Sel select(int kind, String cat, List<String> only, List<String> hidden, int sort, String filter, List<String> filterArgs, String rank, boolean scores,
               List<String> sink, int limit) {
        Sel out = new Sel();
        StringBuilder where = new StringBuilder("kind=" + kind);
        // Providers put rows of ##### between groups of channels as headings; they play nothing.
        if (kind == Xtream.LIVE) where.append(" AND name NOT LIKE '%###%'");
        List<String> args = new ArrayList<>();
        if (only != null) {
            if (only.isEmpty()) return out;
            where.append(" AND sid IN (");
            inList(where, only, args);
            where.append(")");
        } else if (cat.startsWith("#")) {
            String[] several = cat.substring(1).split(",");
            where.append(" AND cat IN (");
            inList(where, java.util.Arrays.asList(several), args);
            where.append(")");
        } else if (!"*".equals(cat)) {
            where.append(" AND cat=?");
            args.add(cat);
        } else if (hidden != null && !hidden.isEmpty()) {
            where.append(" AND cat NOT IN (");
            inList(where, hidden, args);
            where.append(")");
        }
        if (filter != null && !filter.isEmpty()) {
            where.append(" AND ").append(filter);
            if (filterArgs != null) args.addAll(filterArgs);
        }
        String order = ORDER[Math.max(0, Math.min(ORDER.length - 1, sort))];
        if (scores && sort == 3) order = BEST_SCORE + " DESC, added DESC";
        if (sink != null && !sink.isEmpty()) {
            StringBuilder in = new StringBuilder("(sid IN (");
            inList(in, sink, args);          // after every WHERE argument: ORDER BY comes last in the statement
            order = in.append(")), ").append(order).toString();
        }
        String from = scores ? "item" + SCORES : "item";
        boolean fold = rank != null && kind != Xtream.LIVE && only == null;
        // With MIN() over the rank, the other columns of each group come from the row that has that least rank.
        String sql = (fold ? "SELECT _id, MIN(" + rank + "), COUNT(*) FROM " + from + " WHERE " + where + " GROUP BY plain, year ORDER BY " + order
                : "SELECT _id FROM " + from + " WHERE " + where + " ORDER BY " + order) + (limit > 0 ? " LIMIT " + limit : "");
        try (Cursor c = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            out.ids = new long[c.getCount()];
            if (fold) out.versions = new byte[out.ids.length];
            int i = 0;
            while (c.moveToNext()) {
                out.ids[i] = c.getLong(0);
                if (fold) out.versions[i] = (byte) Math.min(99, c.getInt(2));
                i++;
            }
        }
        return out;
    }

    /** The titles at `from` .. `from + n` of a selection, in the selection's order. */
    List<Xtream.Item> rows(long[] ids, int from, int n) {
        int to = Math.min(ids.length, from + n);
        List<Xtream.Item> out = new ArrayList<>();
        if (from >= to) return out;
        StringBuilder in = new StringBuilder();
        for (int i = from; i < to; i++) in.append(i > from ? "," : "").append(ids[i]);
        Map<Long, Xtream.Item> got = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM item WHERE _id IN (" + in + ")", null)) {
            while (c.moveToNext()) {
                Xtream.Item x = item(c);
                got.put(x.row, x);
            }
        }
        for (int i = from; i < to; i++) {
            Xtream.Item x = got.get(ids[i]);
            if (x != null) out.add(x);
        }
        return out;
    }

    /** One title by its key ("kind:id"), or null. */
    Xtream.Item byKey(String key) {
        if (key == null || key.length() < 3 || key.charAt(1) != ':') return null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM item WHERE kind=? AND sid=?",
                new String[]{key.substring(0, 1), key.substring(2)})) {
            return c.moveToFirst() ? item(c) : null;
        }
    }

    /** The newest additions to a library, newest first. */
    List<Xtream.Item> recent(int kind, int most, List<String> hidden, String languages, String rank) {
        // Only the newest `most`: the whole library's list was built (and sorted) to show eighteen.
        Sel all = select(kind, "*", null, hidden, 0, "q<>-1" + (languages.isEmpty() ? "" : " AND " + languages), null, rank, false, null, most);
        List<Xtream.Item> out = rows(all.ids, 0, most);
        for (int i = 0; i < out.size() && all.versions != null; i++) out.get(i).versions = all.versions[i];
        return out;
    }

    /** The genres the looked-up titles of a library have, most common first ({name, count}), and how many have any. */
    List<String[]> lookedUpGenres(int kind, int most) {
        final Map<String, Integer> counts = new HashMap<>();
        int titles = 0;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT genres FROM meta WHERE key >= ? AND key < ? AND genres<>''", new String[]{kind + "|", kind + "}"})) {
            // A range on the key ('}' follows '|'), which the key's index serves; LIKE read every looked-up title.
            while (c.moveToNext()) {
                titles++;
                for (String g : c.getString(0).split(",")) {
                    String name = g.trim();
                    if (name.isEmpty()) continue;
                    Integer had = counts.get(name);
                    counts.put(name, had == null ? 1 : had + 1);
                }
            }
        } catch (Exception ignored) {
        }
        List<String> names = new ArrayList<>(counts.keySet());
        java.util.Collections.sort(names, (a, b) -> counts.get(b) - counts.get(a));
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"", String.valueOf(titles)});            // first: how many titles have genres so far
        for (String n : names.size() > most ? names.subList(0, most) : names) out.add(new String[]{n, String.valueOf(counts.get(n))});
        return out;
    }

    /** The genres a library's titles carry, most common first (series only: films are not listed with one). */
    List<String> genres(int kind, int most) {
        final Map<String, Integer> counts = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT genre FROM item WHERE kind=" + kind + " AND genre<>''", null)) {
            while (c.moveToNext()) {
                for (String g : c.getString(0).split("[,/&]")) {
                    String name = g.trim();
                    if (name.length() < 3 || name.length() > 22) continue;
                    Integer had = counts.get(name);
                    counts.put(name, had == null ? 1 : had + 1);
                }
            }
        }
        List<String> names = new ArrayList<>(counts.keySet());
        java.util.Collections.sort(names, (a, b) -> counts.get(b) - counts.get(a));
        return names.size() > most ? new ArrayList<>(names.subList(0, most)) : names;
    }

    /**
     * Titles whose name contains the words: those that start with them first, then the shorter names. `kind`
     * below zero searches all three libraries. Run off the main thread.
     */
    /** The languages found in films and series, most titles first: {language, how many}. Unknown is left out. */
    List<String[]> languages() {
        // Counted over every film and series, which takes a moment on the screen's thread: kept until the lists change.
        int stamp = changes;
        List<String[]> kept = langKept;
        if (kept != null && langStamp == stamp) return new ArrayList<>(kept);
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT lang, COUNT(*) FROM item WHERE kind>0 AND lang<>'' GROUP BY lang ORDER BY 2 DESC", null)) {
            while (c.moveToNext()) out.add(new String[]{c.getString(0), String.valueOf(c.getInt(1))});
        }
        langKept = out;
        langStamp = stamp;
        return new ArrayList<>(out);
    }

    /** Bumped whenever the titles change (replaced, emptied, names folded): what was counted from them is stale. */
    private volatile int changes;
    private volatile List<String[]> langKept;
    private volatile int langStamp;

    List<Xtream.Item> search(String words, int kind, int most) {
        return search(words, kind, most, "", null);
    }

    /** With `rank`, the versions of one film or series come back as one result: the best version, knowing how many there are. */
    List<Xtream.Item> search(String words, int kind, int most, String languages, String rank) {
        // As titles are stored: their plain letters and digits, or, in another script, the name itself in lower case.
        String want = Xtream.identity(words).replace("\\", "").replace("%", "").replace("_", "");
        // A library saved before accents were folded holds names the old way until its next refresh: both are asked.
        String before = Xtream.identityBefore(words).replace("\\", "").replace("%", "").replace("_", "");
        List<Xtream.Item> out = new ArrayList<>();
        if (want.isEmpty()) return out;
        if (before.isEmpty()) before = want;
        boolean fold = rank != null && kind > 0;
        String sql = "SELECT " + COLS + (fold ? ", MIN(" + rank + "), COUNT(*)" : "") + " FROM item WHERE (plain LIKE ? OR plain LIKE ?)" + (kind >= 0 ? " AND kind=" + kind : "")
                // The provider's "##### SPORTS #####" heading rows play nothing: left out, as in the lists.
                + (kind == Xtream.LIVE || kind < 0 ? " AND NOT (kind=" + Xtream.LIVE + " AND name LIKE '%###%')" : "")
                + (languages.isEmpty() || kind == Xtream.LIVE ? "" : " AND " + languages)
                + (fold ? " GROUP BY plain, year" : "")
                + " ORDER BY (plain LIKE ?) DESC, length(plain), added DESC LIMIT " + most;
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{"%" + want + "%", "%" + before + "%", want + "%"})) {
            while (c.moveToNext()) {
                Xtream.Item x = item(c);
                if (fold) x.versions = c.getInt(17);
                out.add(x);
            }
        }
        return out;
    }

    /** Every version the account has of the title `x` is one of: the same name and year, best first by `rank`. */
    List<Xtream.Item> versions(Xtream.Item x, String rank) {
        List<Xtream.Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM item WHERE kind=? AND plain=(SELECT plain FROM item WHERE _id=?) AND year=?"
                + " ORDER BY " + rank + ", added DESC LIMIT 40", new String[]{String.valueOf(x.kind), String.valueOf(x.row), x.year.isEmpty() ? "0" : x.year})) {
            while (c.moveToNext()) out.add(item(c));
        }
        return out;
    }

    /** The genres the provider gives one title ("" for most films, which come without). */
    String genreOf(Xtream.Item x) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT genre FROM item WHERE _id=" + x.row, null)) {
            return c.moveToFirst() && !c.isNull(0) ? c.getString(0) : "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Titles that may be like `x`, for More Like This to rank (IptvStore.mostLike): those in its category, those
     * whose name starts as its series' name `base` does, and those whose provider or looked-up genres share one
     * of `words`. A few hundred at most, each with the genres known for it; never cinema copies, hidden
     * categories or languages left out (`languages`, as Xtream.languageFilter). Run off the main thread.
     */
    List<IptvStore.Like> likeCandidates(Xtream.Item x, java.util.Set<String> words, String base, String languages, List<String> hidden) {
        List<IptvStore.Like> out = new ArrayList<>();
        List<String> args = new ArrayList<>();
        StringBuilder where = new StringBuilder("item.kind=" + x.kind + " AND q<>-1");
        if (!languages.isEmpty()) where.append(" AND ").append(languages);
        if (hidden != null && !hidden.isEmpty()) {
            where.append(" AND cat NOT IN (");
            inList(where, hidden, args);
            where.append(")");
        }
        String pick = "SELECT " + COLS + ", item.genre, m.genres, m.imdb FROM item" + SCORES + " WHERE " + where;
        // Its own category, best rated first (the category's index serves it).
        List<String> a = new ArrayList<>(args);
        a.add(x.cat == null ? "" : x.cat);
        likeRows(pick + " AND cat=? ORDER BY rating DESC LIMIT 120", a, out);
        // Its series of films by name: "Iron Man" finds "Iron Man 2" (a range on the name, which its index serves).
        if (base.length() >= 2) {
            a = new ArrayList<>(args);
            a.add(base);
            a.add(base + "￿");
            likeRows(pick + " AND plain>=? AND plain<? LIMIT 30", a, out);
        }
        if (words.isEmpty()) return out;
        StringBuilder any = new StringBuilder();
        List<String> like = new ArrayList<>();
        for (String w : words) {
            any.append(any.length() > 0 ? " + " : "").append("(%1$s LIKE ?)");
            like.add(w.equals("sci-fi") ? "%sci%" : "%" + w + "%");
        }
        // Series carry the provider's own genres: few enough to read through.
        if (x.kind == Xtream.SERIES) {
            a = new ArrayList<>(args);
            a.addAll(like);
            likeRows(pick + " AND item.genre<>'' AND (" + String.format(any.toString(), "item.genre") + ")>0 LIMIT 200", a, out);
        }
        // The genres looked up for the library's titles: those sharing the most of them, best scored first.
        List<String[]> keys = new ArrayList<>();
        List<String> ka = new ArrayList<>(like);
        ka.add(0, x.kind + "|");
        ka.add(1, x.kind + "}");
        ka.addAll(like);
        try (Cursor c = getReadableDatabase().rawQuery("SELECT key, genres, imdb FROM meta WHERE key>=? AND key<? AND genres<>'' AND ("
                + String.format(any.toString(), "genres") + ")>0 ORDER BY (" + String.format(any.toString(), "genres") + ") DESC,"
                + " CAST(NULLIF(imdb,'') AS REAL) DESC LIMIT 120", ka.toArray(new String[0]))) {
            while (c.moveToNext()) keys.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
        } catch (Exception ignored) {
        }
        for (String[] k : keys) {
            String[] part = k[0].split("\\|", -1);               // kind | plain | year
            if (part.length != 3) continue;
            a = new ArrayList<>(args);
            a.add(part[1]);
            a.add(part[2].isEmpty() ? "0" : part[2]);
            likeRows("SELECT " + COLS + ", item.genre, ?, ? FROM item WHERE " + where + " AND plain=? AND year=? LIMIT 1",
                    withFront(k[1], k[2], a), out);
        }
        return out;
    }

    /** `one` and `two` ahead of `rest`: arguments for a statement whose first two placeholders come before the rest. */
    private static List<String> withFront(String one, String two, List<String> rest) {
        List<String> out = new ArrayList<>();
        out.add(one);
        out.add(two);
        out.addAll(rest);
        return out;
    }

    /** Reads candidates of likeCandidates: the item's columns, then its provider genres, looked-up genres and IMDb score. */
    private void likeRows(String sql, List<String> args, List<IptvStore.Like> out) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                Xtream.Item x = item(c);
                String own = c.isNull(16) ? "" : c.getString(16), looked = c.isNull(17) ? "" : c.getString(17);
                double imdb = real(c.isNull(18) ? "" : c.getString(18));
                out.add(new IptvStore.Like(x, own + (own.isEmpty() || looked.isEmpty() ? "" : ",") + looked, imdb > 0 ? (float) imdb : x.rating));
            }
        } catch (Exception ignored) {
        }
    }

    // ---- what Watch Next's source says about a title: scores and artwork, looked up once and kept ------------

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        if (!db.isReadOnly()) {
            db.execSQL("CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, imdb TEXT, tomato TEXT, poster TEXT, at INTEGER)");
            // Genres (JustWatch's names, "Action, Drama"), added later: NULL for titles looked up before, so films
            // are asked about once more and the Genre filter can include them.
            try (Cursor c = db.rawQuery("PRAGMA table_info(meta)", null)) {
                boolean has = false;
                while (c.moveToNext()) has |= "genres".equals(c.getString(1));
                if (!has) db.execSQL("ALTER TABLE meta ADD COLUMN genres TEXT");
            }
        }
    }

    /**
     * {IMDb score, Tomatometer, poster address, genres} for a title's key, each possibly empty (genres null when it
     * was looked up before genres were kept); null if never looked up.
     */
    String[] meta(String key) {
        try (Cursor c = getWritableDatabase().rawQuery("SELECT imdb, tomato, poster, genres FROM meta WHERE key=?", new String[]{key})) {
            return c.moveToFirst() ? new String[]{c.getString(0), c.getString(1), c.getString(2), c.isNull(3) ? null : c.getString(3)} : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Indexes added after the store was first made. Run once per start, off the main thread: it is quick after the first time. */
    void ensureIndexes() {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.execSQL("CREATE INDEX IF NOT EXISTS item_title ON item(kind, plain, year)");
            // Lists saved before these rules existed are brought into line (each statement touches only the rows that need it).
            db.execSQL("UPDATE item SET plain = lower(trim(clean)) WHERE plain = '' AND kind > 0");
            int next = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1;
            db.execSQL("UPDATE item SET year = 0 WHERE kind > 0 AND year <> 0 AND (year < 1900 OR year > " + next + ")");
        } catch (Exception ignored) {
        }
    }

    /** Forgets every score looked up so far (the rule for matching a title to the catalogue changed). */
    void clearMeta() {
        try {
            getWritableDatabase().delete("meta", null, null);
        } catch (Exception ignored) {
        }
    }

    /** How many titles have had their scores looked up. */
    int metaCount() {
        try (Cursor c = getWritableDatabase().rawQuery("SELECT COUNT(*) FROM meta", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Films and series whose scores have not been looked up yet, newest additions first, one row per title. */
    List<Xtream.Item> lacking(int most, String languages) {
        List<Xtream.Item> out = new ArrayList<>();
        String sql = "SELECT " + COLS + " FROM item WHERE kind>0" + (languages.isEmpty() ? "" : " AND " + languages)
                // Not looked up yet; or a film looked up before genres were kept (asked once more for its genres).
                + " AND NOT EXISTS (SELECT 1 FROM meta m WHERE m.key = (item.kind || '|' || item.plain || '|' || CASE WHEN item.year>0 THEN item.year ELSE '' END)"
                + " AND (item.kind <> " + Xtream.MOVIES + " OR m.genres IS NOT NULL))"
                + " GROUP BY kind, plain, year ORDER BY added DESC LIMIT " + most;
        try (Cursor c = getWritableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) out.add(item(c));
        } catch (Exception ignored) {
        }
        return out;
    }

    void saveMeta(String key, String imdb, String tomato, String poster, String genres) {
        if (replacing) return;          // a library is being written: a score can wait, a worker should not
        try {
            SQLiteStatement put = getWritableDatabase().compileStatement("INSERT OR REPLACE INTO meta(key, imdb, tomato, poster, at, genres) VALUES(?,?,?,?,?,?)");
            put.bindString(1, key);
            put.bindString(2, imdb);
            put.bindString(3, tomato);
            put.bindString(4, poster);
            put.bindLong(5, System.currentTimeMillis());
            put.bindString(6, genres == null ? "" : genres);
            put.executeInsert();
        } catch (Exception ignored) {
        }
    }

    /** The film or series whose cleaned name is exactly this; with a year, one within a year of it is preferred. */
    Xtream.Item find(String title, String year, boolean series) {
        String want = Xtream.plain(title);
        if (want.isEmpty()) return null;
        Xtream.Item first = null;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM item WHERE kind=? AND plain=? LIMIT 12",
                new String[]{String.valueOf(series ? Xtream.SERIES : Xtream.MOVIES), want})) {
            while (c.moveToNext()) {
                Xtream.Item x = item(c);
                boolean yearOk = year.isEmpty() || x.year.isEmpty() || Math.abs(number(year) - number(x.year)) <= 1;
                if (!yearOk) continue;
                if (!year.isEmpty() && !x.year.isEmpty()) return x;          // both sides agree on the year
                if (first == null) first = x;
            }
        }
        return first;
    }

    /**
     * Every film or series whose cleaned name is exactly this and whose year, where both sides give one, is
     * within a year of it. More than one means the account has several versions (languages, qualities).
     */
    List<Xtream.Item> matches(String title, String year, boolean series) {
        return matches(title, year, series, null);
    }

    /**
     * With `rank`, the best version for this owner (their language, then quality) comes first. Titles of the
     * same year are the match. Only when there is none do titles a year either side count (a provider and a
     * catalogue can disagree by a year): two different films often share a name a year apart, as a film and
     * its remake do.
     */
    List<Xtream.Item> matches(String title, String year, boolean series, String rank) {
        List<Xtream.Item> same = new ArrayList<>(), near = new ArrayList<>();
        String want = Xtream.plain(title);
        if (want.isEmpty()) return same;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT " + COLS + " FROM item WHERE kind=? AND plain=? ORDER BY " + (rank == null ? "" : rank + ", ") + "added DESC LIMIT 60",
                new String[]{String.valueOf(series ? Xtream.SERIES : Xtream.MOVIES), want})) {
            while (c.moveToNext()) {
                Xtream.Item x = item(c);
                if (year.isEmpty() || x.year.isEmpty()) near.add(x);
                else if (number(year) == number(x.year)) same.add(x);
                else if (Math.abs(number(year) - number(x.year)) == 1) near.add(x);
            }
        }
        return same.isEmpty() ? near : same;
    }

    // ---- the programme guide ---------------------------------------------------------------------------

    /** One programme on a channel. Times are in milliseconds. */
    static final class Show {
        long start, stop;
        String title = "", about = "";
    }

    /**
     * A library is being written (one long transaction, a minute for a big film list). Only one write runs at a
     * time, so anything else that writes waits for it: a schedule's save held one of the shared workers that long.
     */
    private volatile boolean replacing;

    /** Replaces what is known about one channel's schedule. Skipped while a library is written (it is asked again later). */
    boolean saveGuide(String sid, List<Show> shows) {
        if (replacing) return false;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("epg", "sid=?", new String[]{sid});
            SQLiteStatement add = db.compileStatement("INSERT INTO epg(sid, start, stop, title, about, fetched) VALUES(?,?,?,?,?,?)");
            long now = System.currentTimeMillis();
            if (shows.isEmpty()) {                       // remembered as "asked, nothing there", so it is not asked again at once
                add.bindString(1, sid);
                add.bindLong(2, 0);
                add.bindLong(3, 0);
                add.bindString(4, "");
                add.bindString(5, "");
                add.bindLong(6, now);
                add.executeInsert();
            }
            for (Show s : shows) {
                add.bindString(1, sid);
                add.bindLong(2, s.start);
                add.bindLong(3, s.stop);
                add.bindString(4, s.title);
                add.bindString(5, s.about);
                add.bindLong(6, now);
                add.executeInsert();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return true;
    }

    /** When a channel's schedule was last fetched (0 if never). */
    long guideAge(String sid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MAX(fetched) FROM epg WHERE sid=?", new String[]{sid})) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    /** Whether the schedule kept for `sid` was a real one (not the "asked, nothing there" mark). */
    boolean guideHadShows(String sid) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM epg WHERE sid=? AND stop>0", new String[]{sid})) {
            return c.moveToFirst() && c.getLong(0) > 0;
        }
    }

    /** Of `shows`, the ones that have not ended yet, soonest first, at most `most`: as guide() would give them. */
    static List<Show> upcoming(List<Show> shows, int most, long now) {
        List<Show> out = new ArrayList<>();
        for (Show s : shows) if (s.stop > now) out.add(s);
        java.util.Collections.sort(out, (a, b) -> Long.compare(a.start, b.start));
        return out.size() > most ? new ArrayList<>(out.subList(0, most)) : out;
    }

    /**
     * The programmes known on the stick (no network) whose titles hold `words`, not ended at `now`, with their
     * channels: for the search's ON TV row. Soonest first, at most `most`.
     */
    List<GuideMatch.OnAir> guideSearch(String words, long now, int most) {
        List<GuideMatch.OnAir> out = new ArrayList<>();
        String want = words == null ? "" : words.trim();
        if (want.length() < 2) return out;
        String sql = "SELECT e.title, i.name, i.sid, e.start, e.stop FROM epg e JOIN item i ON i.kind=0 AND i.sid=e.sid"
                + " WHERE e.stop>? AND e.title LIKE ? ORDER BY e.start LIMIT " + most;
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(now), "%" + want + "%"})) {
            while (c.moveToNext()) {
                out.add(new GuideMatch.OnAir(c.getString(0), c.getString(1), Xtream.LIVE + ":" + c.getString(2), c.getLong(3), c.getLong(4)));
            }
        }
        return out;
    }

    /** A channel's programmes that have not ended yet, soonest first. */
    List<Show> guide(String sid, int most) {
        List<Show> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT start, stop, title, about FROM epg WHERE sid=? AND stop>? ORDER BY start LIMIT " + most,
                new String[]{sid, String.valueOf(System.currentTimeMillis())})) {
            while (c.moveToNext()) {
                Show s = new Show();
                s.start = c.getLong(0);
                s.stop = c.getLong(1);
                s.title = c.getString(2);
                s.about = c.getString(3);
                out.add(s);
            }
        }
        return out;
    }
}
