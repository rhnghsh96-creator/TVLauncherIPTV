package com.gathin.tvhome;

import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What people are watching now, by country: the most popular films in cinemas, and the most popular films and
 * series on each streaming service. Shown at the top of the Today page, above the news.
 *
 * Titles only, from JustWatch's public popularity lists: one small request per country, at most once an hour,
 * kept on disk so the page opens from what it has. Countries and services are chosen in Customize.
 */
final class Charts {

    private static final String TAG = "Charts";
    private static final long MAX_AGE_MS = 60 * 60_000;
    static final int PER_LIST = 10;
    /** The code used for the cinema list in place of a service code. */
    static final String CINEMA = "cinema";

    static final String[] COUNTRIES = {"United States", "India", "United Kingdom", "Canada", "Australia"};
    static final String[] COUNTRY_IDS = {"US", "IN", "GB", "CA", "AU"};

    /** SERVICES[country] = {name, code, site (for the logo and the on/off choice), "1" if on by default}. */
    static final String[][][] SERVICES = {
            {{"In theaters", CINEMA, "", "1"}, {"Netflix", "nfx", "netflix.com", "1"}, {"Prime Video", "amp", "primevideo.com", "1"},
                    {"Disney+", "dnp", "disneyplus.com", "1"}, {"Hulu", "hlu", "hulu.com", "1"}, {"HBO Max", "mxx", "hbomax.com", "1"},
                    {"Apple TV", "atp", "tv.apple.com", "0"}, {"Peacock", "pct", "peacocktv.com", "0"},
                    {"Paramount+", "ppp", "paramountplus.com", "0"}},
            {{"In theaters", CINEMA, "", "1"}, {"Netflix", "nfx", "netflix.com", "1"}, {"Prime Video", "prv", "primevideo.com", "1"},
                    {"JioHotstar", "jhs", "hotstar.com", "1"}, {"Zee5", "zee", "zee5.com", "0"}, {"Apple TV", "atp", "tv.apple.com", "0"}},
            {{"In theaters", CINEMA, "", "1"}, {"Netflix", "nfx", "netflix.com", "1"}, {"Prime Video", "amp", "primevideo.com", "1"},
                    {"Disney+", "dnp", "disneyplus.com", "1"}, {"HBO Max", "mxx", "hbomax.com", "1"},
                    {"BBC iPlayer", "bbc", "bbc.co.uk", "0"}, {"Now", "ntv", "nowtv.com", "0"}, {"Apple TV", "atp", "tv.apple.com", "0"},
                    {"Paramount+", "pmp", "paramountplus.com", "0"}},
            {{"In theaters", CINEMA, "", "1"}, {"Netflix", "nfx", "netflix.com", "1"}, {"Prime Video", "prv", "primevideo.com", "1"},
                    {"Disney+", "dnp", "disneyplus.com", "1"}, {"Crave", "crv", "crave.ca", "0"}, {"Apple TV", "atp", "tv.apple.com", "0"},
                    {"Paramount+", "pmp", "paramountplus.com", "0"}},
            {{"In theaters", CINEMA, "", "1"}, {"Netflix", "nfx", "netflix.com", "1"}, {"Prime Video", "prv", "primevideo.com", "1"},
                    {"Disney+", "dnp", "disneyplus.com", "1"}, {"HBO Max", "mxx", "hbomax.com", "1"}, {"Stan", "stn", "stan.com.au", "0"},
                    {"Binge", "bng", "binge.com.au", "0"}, {"Apple TV", "atp", "tv.apple.com", "0"},
                    {"Paramount+", "pmp", "paramountplus.com", "0"}},
    };

    /**
     * The lists on the Movies page. Each is {id, name, group, what it holds, list arguments, on by default}.
     * Groups: "top" (the two long lists), "smart" (picked by what a title is good for), "genre".
     * In the arguments, %P stands for the viewer's services, %Y for this year and %L for last year. The last
     * field is a season ("MM-dd:MM-dd", may run over New Year): a seasonal list shows itself only then, so
     * the page changes through the year without anyone touching the settings. Every list is "most popular
     * first" unless it says otherwise, and every list is limited to the services switched on (except cinemas).
     */
    static String[][] CATS;
    private static final String[][] BASE = {
            {"top_movies", "Top movies", "top", "Most watched films on your services", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE]}", "1", ""},
            {"top_series", "Top series", "top", "Most watched series on your services", "sortBy: POPULAR, filter: {%P objectTypes: [SHOW]}", "1", ""},
            // The all-time lists: the best rated anywhere, not only on the viewer's services. A vote floor keeps out
            // titles a few hundred people scored. The source cannot sort by Tomatometer, so those two lists take
            // the best-known titles at 95% and up and are put in Tomatometer order here (see byTomato).
            {"imdb_m", "IMDb Top 1000 films", "smart", "The highest rated films on IMDb, on any service", "sortBy: IMDB_SCORE, filter: {objectTypes: [MOVIE], imdbVotes: {min: 100000}}", "1", ""},
            {"imdb_s", "IMDb Top 1000 series", "smart", "The highest rated series on IMDb, on any service", "sortBy: IMDB_SCORE, filter: {objectTypes: [SHOW], imdbVotes: {min: 40000}}", "1", ""},
            {"rt_m", "Rotten Tomatoes best films", "smart", "95% and up on the Tomatometer, on any service", "sortBy: IMDB_SCORE, filter: {objectTypes: [MOVIE], tomatoMeter: {min: 95}, imdbVotes: {min: 50000}}", "1", ""},
            {"rt_s", "Rotten Tomatoes best series", "smart", "95% and up on the Tomatometer, on any service", "sortBy: IMDB_SCORE, filter: {objectTypes: [SHOW], tomatoMeter: {min: 95}, imdbVotes: {min: 20000}}", "1", ""},
            {"cinema", "In theaters", "smart", "Popular in cinemas now", "sortBy: POPULAR, filter: {monetizationTypes: [CINEMA], objectTypes: [MOVIE]}", "1", ""},
            {"hype", "Hype right now", "smart", "Climbing fastest this week", "sortBy: TRENDING, filter: {%P}", "1", ""},
            {"fresh", "New this year", "smart", "Released this year", "sortBy: POPULAR, filter: {%P releaseYear: {min: %Y}}", "1", ""},
            {"acclaimed", "Critics' favourites", "smart", "90% and up on Rotten Tomatoes", "sortBy: POPULAR, filter: {%P tomatoMeter: {min: 90}}", "1", ""},
            {"audience", "Audience favourites", "smart", "Films rated 8 and up on IMDb", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], imdbScore: {min: 8}}", "1", ""},
            {"binge", "Binge-worthy series", "smart", "Series rated 8 and up on IMDb", "sortBy: POPULAR, filter: {%P objectTypes: [SHOW], imdbScore: {min: 8}}", "1", ""},
            {"holidays", "For the holidays", "smart", "Christmas films and specials", "sortBy: POPULAR, filter: {%P searchQuery: \"christmas\"}", "1", "11-15:01-02"},
            {"halloween", "Spooky season", "smart", "Horror for October", "sortBy: POPULAR, filter: {%P genres: [\"hrr\"], tomatoMeter: {min: 60}}", "1", "10-01:11-01"},
            {"valentine", "Valentine's", "smart", "Romance for February", "sortBy: POPULAR, filter: {%P genres: [\"rma\"]}", "1", "02-01:02-15"},
            {"awards", "Awards season", "smart", "Acclaimed films from the past year", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], tomatoMeter: {min: 90}, releaseYear: {min: %L}}", "1", "01-05:03-20"},
            {"summer", "Summer blockbusters", "smart", "This year's big action films", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], genres: [\"act\"], releaseYear: {min: %Y}}", "1", "06-01:08-31"},
            {"kids", "Good for kids", "smart", "Family and animation, rated G or PG", "sortBy: POPULAR, filter: {%P ageCertifications: [\"G\", \"PG\", \"TV-Y\", \"TV-G\", \"TV-Y7\"], genres: [\"fml\", \"ani\"]}", "1", ""},
            {"easy", "Easy watch", "smart", "Light films under 100 minutes", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], runtime: {max: 100}, genres: [\"cmy\", \"rma\", \"fml\"]}", "1", ""},
            {"friends", "Watch with friends", "smart", "Well-reviewed comedy, horror and action", "sortBy: POPULAR, filter: {%P genres: [\"cmy\", \"hrr\", \"act\"], tomatoMeter: {min: 70}}", "1", ""},
            {"date", "Date night", "smart", "Romance films", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], genres: [\"rma\"]}", "0", ""},
            {"mind", "Mind-benders", "smart", "Sci-fi and thrillers rated 7 and up", "sortBy: POPULAR, filter: {%P genres: [\"scf\", \"trl\"], imdbScore: {min: 7}}", "1", ""},
            {"long", "Long and epic", "smart", "Films of two and a half hours or more", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], runtime: {min: 150}}", "0", ""},
            {"true", "True stories", "smart", "Documentary and history", "sortBy: POPULAR, filter: {%P genres: [\"doc\", \"hst\"]}", "0", ""},
            {"quick", "Quick episodes", "smart", "Comedy series, 30 minutes or less", "sortBy: POPULAR, filter: {%P objectTypes: [SHOW], runtime: {max: 30}, genres: [\"cmy\"]}", "0", ""},
            // A child's profile: rated for the very young, on the services switched on.
            {"k_shows", "Shows for little ones", "kid", "Rated TV-Y and TV-G", "sortBy: POPULAR, filter: {%P objectTypes: [SHOW], ageCertifications: [\"TV-Y\", \"TV-G\"]}", "1", ""},
            {"k_bluey", "Bluey and friends", "kid", "", "sortBy: POPULAR, filter: {%P searchQuery: \"bluey\", ageCertifications: [\"TV-Y\", \"TV-G\", \"G\", \"TV-Y7\"]}", "1", ""},
            {"k_dora", "Dora", "kid", "", "sortBy: POPULAR, filter: {%P searchQuery: \"dora\", ageCertifications: [\"TV-Y\", \"TV-G\", \"G\", \"TV-Y7\"]}", "1", ""},
            {"k_movies", "Family movie night", "kid", "Films rated G", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], ageCertifications: [\"G\"]}", "1", ""},
            {"k_anim", "Cartoons", "kid", "Animation rated TV-Y, TV-G or G", "sortBy: POPULAR, filter: {%P genres: [\"ani\"], ageCertifications: [\"TV-Y\", \"TV-G\", \"G\"]}", "1", ""},
            {"k_new", "New for kids", "kid", "Released this year", "sortBy: POPULAR, filter: {%P releaseYear: {min: %Y}, ageCertifications: [\"TV-Y\", \"TV-G\", \"G\"]}", "1", ""},
            {"k_holiday", "Holiday cartoons", "kid", "Christmas for little ones", "sortBy: POPULAR, filter: {%P searchQuery: \"christmas\", ageCertifications: [\"TV-Y\", \"TV-G\", \"G\"]}", "1", "11-15:01-02"},
            {"g_act", "Action", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"act\"]}", "1", ""},
            {"g_cmy", "Comedy", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"cmy\"]}", "1", ""},
            {"g_drm", "Drama", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"drm\"]}", "1", ""},
            {"g_trl", "Thriller", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"trl\"]}", "1", ""},
            {"g_scf", "Sci-Fi", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"scf\"]}", "1", ""},
            {"g_doc", "Documentary", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"doc\"]}", "1", ""},
            {"g_hrr", "Horror", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"hrr\"]}", "0", ""},
            {"g_rma", "Romance", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"rma\"]}", "0", ""},
            {"g_crm", "Crime", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"crm\"]}", "0", ""},
            {"g_fnt", "Fantasy", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"fnt\"]}", "0", ""},
            {"g_ani", "Animation", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"ani\"]}", "0", ""},
            {"g_fml", "Family", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"fml\"]}", "0", ""},
            // The rest of the source's genres, so every one has a list (off until switched on; the Genres shelf
            // opens any of them). Its "Made in Europe" is called European here, as in the recommendations line.
            {"g_hst", "History", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"hst\"]}", "0", ""},
            {"g_msc", "Music", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"msc\"]}", "0", ""},
            {"g_rly", "Reality", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"rly\"]}", "0", ""},
            {"g_spt", "Sport", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"spt\"]}", "0", ""},
            {"g_war", "War", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"war\"]}", "0", ""},
            {"g_wsn", "Western", "genre", "", "sortBy: POPULAR, filter: {%P genres: [\"wsn\"]}", "0", ""},
            {"g_eur", "European", "genre", "Made in Europe", "sortBy: POPULAR, filter: {%P genres: [\"eur\"]}", "0", ""},
    };
    static {
        CATS = BASE;
    }

    /**
     * Rebuilds the list table for the active profile. With the Family night extra on, a grown-up's profile
     * gains a list rated for all ages in the three genres they like most (family, animation and comedy until
     * there are likes to go on).
     */
    static void rebuild(SharedPreferences p) {
        MainActivity m = MainActivity.instance == null ? null : MainActivity.instance.get();
        if (m != null) languages = languagesFor(Xtream.chosen(m), countryOn(p, INDIA));
        List<String[]> rows = new ArrayList<>(java.util.Arrays.asList(BASE));
        // The languages' lists go after the smart picks, before the genres (Today draws a section for each).
        int at = rows.size();
        for (int i = 0; i < rows.size(); i++) if ("genre".equals(rows.get(i)[2]) && at == rows.size()) at = i;
        rows.addAll(at, languageLists(languages));
        if (!kid && Extras.on(p, "x_family")) {
            final Map<String, Integer> tastes = Library.tastes(p);
            List<String> g = new ArrayList<>();
            for (Map.Entry<String, Integer> e : tastes.entrySet()) if (e.getValue() > 0) g.add(e.getKey());
            java.util.Collections.sort(g, (x, y) -> tastes.get(y) - tastes.get(x));
            if (g.size() > 3) g = g.subList(0, 3);
            if (g.isEmpty()) g = java.util.Arrays.asList("fml", "ani", "cmy");
            StringBuilder gs = new StringBuilder();
            for (String x : g) gs.append(gs.length() > 0 ? ", " : "").append('"').append(x).append('"');
            int after = 0;                         // right after "In theaters", wherever that now is
            for (int i = 0; i < rows.size(); i++) if ("cinema".equals(rows.get(i)[0])) after = i + 1;
            rows.add(after, new String[]{"family", "Family night", "smart", "Rated for all ages, in genres you like",
                    "sortBy: POPULAR, filter: {%P genres: [" + gs + "], ageCertifications: [\"G\", \"PG\", \"TV-G\", \"TV-PG\", \"TV-Y7\"]}", "1", ""});
        }
        CATS = rows.toArray(new String[0][]);
    }

    /**
     * The Genres shelf: every genre list in `cats` (switched on or not), by name, as indexes into `cats`. A
     * child's profile gets none: genre lists are not rated for children.
     */
    static List<Integer> genreShelf(String[][] cats, boolean kid) {
        List<Integer> out = new ArrayList<>();
        if (kid) return out;
        for (int i = 0; i < cats.length; i++) if ("genre".equals(cats[i][2])) out.add(i);
        java.util.Collections.sort(out, (x, y) -> cats[x][1].compareTo(cats[y][1]));
        return out;
    }

    /**
     * The languages Encore can make lists for: {IPTV's word for it, ISO 639-1 code, name, the countries that
     * make most of its films and series}. The source cannot ask by language, so a list asks for titles made in
     * those countries and keeps the ones in the language (see speaks).
     */
    static final String[][] LANGUAGES = {
            {"hindi", "hi", "Hindi", "IN"}, {"bengali", "bn", "Bengali", "IN\", \"BD"}, {"tamil", "ta", "Tamil", "IN\", \"LK"},
            {"telugu", "te", "Telugu", "IN"}, {"malayalam", "ml", "Malayalam", "IN"}, {"kannada", "kn", "Kannada", "IN"},
            {"marathi", "mr", "Marathi", "IN"}, {"punjabi", "pa", "Punjabi", "IN\", \"PK"}, {"gujarati", "gu", "Gujarati", "IN"},
            {"urdu", "ur", "Urdu", "PK\", \"IN"}, {"odia", "or", "Odia", "IN"}, {"assamese", "as", "Assamese", "IN"},
            {"nepali", "ne", "Nepali", "NP\", \"IN"}, {"turkish", "tr", "Turkish", "TR"},
            {"arabic", "ar", "Arabic", "EG\", \"SA\", \"AE\", \"LB\", \"JO\", \"MA"}, {"spanish", "es", "Spanish", "ES\", \"MX\", \"AR\", \"CO"},
            {"french", "fr", "French", "FR\", \"BE\", \"CA"}, {"german", "de", "German", "DE\", \"AT\", \"CH"}, {"italian", "it", "Italian", "IT"},
            {"korean", "ko", "Korean", "KR"}, {"japanese", "ja", "Japanese", "JP"}, {"chinese", "zh", "Chinese", "CN\", \"TW\", \"HK"},
            {"russian", "ru", "Russian", "RU"}, {"portuguese", "pt", "Portuguese", "BR\", \"PT"}, {"albanian", "sq", "Albanian", "AL"},
            {"polish", "pl", "Polish", "PL"}, {"dutch", "nl", "Dutch", "NL\", \"BE"}, {"greek", "el", "Greek", "GR\", \"CY"},
            {"persian", "fa", "Persian", "IR"}, {"thai", "th", "Thai", "TH"}, {"indonesian", "id", "Indonesian", "ID"},
    };
    /** India's place in COUNTRIES. */
    private static final int INDIA = 1;
    /** At most this many languages get lists: each adds a section and three lists to the hourly request. */
    static final int MOST_LANGUAGES = 3;
    /** The languages that have lists now (rows of LANGUAGES), from IPTV's Language setting. */
    static List<String[]> languages = new ArrayList<>();

    /**
     * The languages to make lists for, from IPTV's Language setting (its words, "hindi"): each chosen one but
     * English, in the order chosen. With none (every language, or English only), Hindi when India is one of
     * the countries, else none.
     */
    static List<String[]> languagesFor(List<String> chosen, boolean india) {
        List<String[]> out = new ArrayList<>();
        for (String w : chosen)
            for (String[] l : LANGUAGES) if (l[0].equals(w) && out.size() < MOST_LANGUAGES) out.add(l);
        if (out.isEmpty() && india) out.add(LANGUAGES[0]);
        return out;
    }

    /** Each language's three lists: its top films, its top series, and what is new in it (this year or last). */
    static List<String[]> languageLists(List<String[]> langs) {
        List<String[]> out = new ArrayList<>();
        for (String[] l : langs) {
            String made = "productionCountries: [\"" + l[3] + "\"]";
            out.add(new String[]{"l_" + l[1] + "_m", "Top " + l[2] + " films", "lang", "", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], " + made + "}", "1", ""});
            out.add(new String[]{"l_" + l[1] + "_s", "Top " + l[2] + " series", "lang", "", "sortBy: POPULAR, filter: {%P objectTypes: [SHOW], " + made + "}", "1", ""});
            out.add(new String[]{"l_" + l[1] + "_n", "New in " + l[2], "lang", "Released this year or last", "sortBy: POPULAR, filter: {%P releaseYear: {min: %L}, " + made + "}", "1", ""});
        }
        return out;
    }

    /** The language code of a language list ("hi" for "l_hi_m"), or null for any other list. */
    static String languageOf(String[] cat) {
        return cat[0].startsWith("l_") ? cat[0].substring(2, cat[0].lastIndexOf('_')) : null;
    }

    /**
     * Whether a title is in language `iso`: as Wikidata gives its original languages (`known`), or, for a title
     * Wikidata does not know yet (new ones mostly), when a service offers it in that language and at most one
     * other. A dubbed release offered in five Indian languages tells nothing about which it was made in.
     */
    static boolean speaks(String iso, List<String> known, java.util.Collection<String> audio) {
        if (known != null && !known.isEmpty()) return known.contains(iso);
        return audio.contains(iso) && audio.size() <= 2;
    }

    /** Mood buttons: {name, list arguments}. Each press gives five picks drawn from the forty most popular. */
    static final String[][] MOODS = {
            {"Something funny", "sortBy: POPULAR, filter: {%P genres: [\"cmy\"], imdbScore: {min: 6.8}}"},
            {"Something short", "sortBy: POPULAR, filter: {%P objectTypes: [MOVIE], runtime: {max: 95}, imdbScore: {min: 6.5}}"},
            {"For all of us", "sortBy: POPULAR, filter: {%P ageCertifications: [\"G\", \"PG\", \"TV-G\", \"TV-PG\"], imdbScore: {min: 6.8}}"},
            {"Edge of the seat", "sortBy: POPULAR, filter: {%P genres: [\"trl\", \"act\"], imdbScore: {min: 7}}"},
            {"Feel-good", "sortBy: POPULAR, filter: {%P genres: [\"rma\", \"cmy\", \"fml\"], tomatoMeter: {min: 80}}"},
    };

    /** Five titles for a mood, different each time, never one already watched or disliked. Off the main thread. */
    static List<String[]> mood(SharedPreferences p, int which) throws Exception {
        return five(p, MOODS[which][1]);
    }

    /** Five titles, new on every asking, from a list described by `filter`; none the viewer has seen or disliked. */
    private static List<String[]> five(SharedPreferences p, String filter) throws Exception {
        int c = mainCountry(p);
        String cc = COUNTRY_IDS[c];
        String[] asCat = {"mood", "", "", "", filter, "1", ""};
        String q = "query { l: popularTitles(country: " + cc + ", first: 40, " + args(p, c, asCat) + ")" + String.format(NODE, cc) + "}";
        List<String[]> all = parse(new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("l").getJSONArray("edges"), cc);
        java.util.Collections.shuffle(all);
        List<String[]> out = new ArrayList<>();
        for (String[] t : all) {
            if ((Library.flags(p, t[3]) & (Library.WATCHED | Library.DISLIKED)) == 0 && out.size() < 5) out.add(t);
        }
        return out;
    }

    /**
     * "Surprise me": five well-rated titles from genres outside the viewer's usual three, leaving out any genre
     * their dislikes count against. Network call: off the main thread.
     */
    static List<String[]> surprise(SharedPreferences p) throws Exception {
        final Map<String, Integer> tastes = Library.tastes(p);
        List<String> usual = Taste.top(tastes, 3), pool = new ArrayList<>();
        for (String[] cat : BASE) {
            if (!"genre".equals(cat[2])) continue;
            String g = cat[0].substring(2);
            Integer score = tastes.get(g);
            if (!usual.contains(g) && (score == null || score >= 0)) pool.add(g);
        }
        java.util.Collections.shuffle(pool);
        StringBuilder genres = new StringBuilder();
        for (int i = 0; i < Math.min(3, pool.size()); i++) genres.append(i > 0 ? ", " : "").append('"').append(pool.get(i)).append('"');
        return five(p, "sortBy: POPULAR, filter: {%P " + (genres.length() > 0 ? "genres: [" + genres + "], " : "") + "imdbScore: {min: 7.2}}");
    }

    /**
     * Titles by their ids at the source (a watchlist code from another TV), as list items with a seventh field:
     * the genre codes. Ids the source does not know are left out. Network call: off the main thread.
     */
    static List<String[]> byIds(SharedPreferences p, List<String> ids) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        StringBuilder q = new StringBuilder("query {");
        for (int i = 0; i < ids.size(); i++) {
            if (!ids.get(i).matches("t[ms][0-9]{1,12}")) continue;
            q.append(" n").append(i).append(": node(id: \"").append(ids.get(i)).append("\") { ... on MovieOrShow { id content(country: ")
                    .append(cc).append(", language: \"en\") { title originalReleaseYear originalReleaseDate runtime backdrops(profile: S1440, format: WEBP) { backdropUrl } scoring { tomatoMeter imdbScore } genres { shortName } } } }");
        }
        q.append(" }");
        JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            JSONObject node = data.optJSONObject("n" + i), content = node == null ? null : node.optJSONObject("content");
            if (content == null || content.optString("title").isEmpty()) continue;
            String genres = "";
            JSONArray gs = content.optJSONArray("genres");
            for (int g = 0; gs != null && g < gs.length(); g++) genres += (g > 0 ? "," : "") + gs.getJSONObject(g).optString("shortName");
            noteMinutes(node.optString("id"), content.optInt("runtime"));
            noteBackdrop(node.optString("id"), content);
            out.add(row(node, content, cc, genres));
        }
        return out;
    }

    /**
     * The IMDb ids of titles by their ids at the source (fifty to a request): id -> IMDb id, for those that have
     * one. Network call: off the main thread.
     */
    static Map<String, String> imdbIds(SharedPreferences p, List<String> ids) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        Map<String, String> out = new java.util.HashMap<>();
        for (int from = 0; from < ids.size(); from += 50) {
            List<String> part = ids.subList(from, Math.min(ids.size(), from + 50));
            StringBuilder q = new StringBuilder("query {");
            int asked = 0;
            for (int i = 0; i < part.size(); i++) {
                if (!part.get(i).matches("t[ms][0-9]{1,12}")) continue;
                asked++;
                q.append(" n").append(i).append(": node(id: \"").append(part.get(i)).append("\") { ... on MovieOrShow { content(country: ")
                        .append(cc).append(", language: \"en\") { externalIds { imdbId } } } }");
            }
            // Nothing worth asking in this fifty (a list's own ids, say): an empty "query { }" is refused (HTTP 422),
            // which failed the whole lookup.
            if (asked == 0) continue;
            q.append(" }");
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                    new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
            for (int i = 0; i < part.size(); i++) {
                JSONObject node = data.optJSONObject("n" + i), content = node == null ? null : node.optJSONObject("content");
                JSONObject ext = content == null ? null : content.optJSONObject("externalIds");
                String imdb = ext == null || ext.isNull("imdbId") ? "" : ext.optString("imdbId");
                if (imdb.matches("tt\\d+")) out.put(part.get(i), imdb);
            }
        }
        return out;
    }

    static List<String[]> newEpisodes(SharedPreferences p) {
        List<String[]> out = new ArrayList<>();
        String flagged = "," + p.getString("ep_new", "") + ",";
        for (String[] t : Library.list(p, Library.LIKED | Library.WATCHLIST)) if (flagged.contains("," + t[3] + ",")) out.add(t);
        return out;
    }

    /** The viewer has opened this title: it is no longer news. */
    static void seenEpisodes(SharedPreferences p, String id) {
        List<String> left = new ArrayList<>();
        for (String x : p.getString("ep_new", "").split(",")) if (!x.isEmpty() && !x.equals(id)) left.add(x);
        p.edit().putString("ep_new", android.text.TextUtils.join(",", left)).apply();
    }

    /**
     * Counts the episodes of each liked or watchlisted series (twenty at most, one request) and flags the
     * ones that have more than at the last check. The first check of a series only records its count.
     */
    private static void checkEpisodes(SharedPreferences p) throws Exception {
        List<String[]> shows = new ArrayList<>();
        for (String[] t : Library.list(p, Library.LIKED | Library.WATCHLIST)) if (t[3].startsWith("ts") && shows.size() < 20) shows.add(t);
        if (shows.isEmpty()) return;
        StringBuilder q = new StringBuilder("query {");
        for (int i = 0; i < shows.size(); i++) {
            q.append(" e").append(i).append(": node(id: \"").append(shows.get(i)[3]).append("\") { ... on Show { seasons { totalEpisodeCount } } }");
        }
        q.append('}');
        JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
        JSONObject counts = new JSONObject(p.getString("ep_counts", "{}"));
        List<String> flagged = new ArrayList<>();
        for (String x : p.getString("ep_new", "").split(",")) if (!x.isEmpty()) flagged.add(x);
        for (int i = 0; i < shows.size(); i++) {
            JSONObject node = data.optJSONObject("e" + i);
            JSONArray seasons = node == null ? null : node.optJSONArray("seasons");
            if (seasons == null) continue;
            int total = 0;
            for (int k = 0; k < seasons.length(); k++) total += seasons.getJSONObject(k).optInt("totalEpisodeCount");
            String id = shows.get(i)[3];
            if (counts.has(id) && total > counts.optInt(id) && !flagged.contains(id)) flagged.add(id);
            counts.put(id, total);
        }
        p.edit().putString("ep_counts", counts.toString()).putString("ep_new", android.text.TextUtils.join(",", flagged)).apply();
    }

    /** How many titles the two top lists show, and how many each smart or genre list shows. */
    static final int TOP_SHOWN = 20;

    /** True for a list with no season, or one whose season includes today. */
    static boolean inSeason(String[] cat) {
        if (cat[6].isEmpty()) return true;
        String today = new java.text.SimpleDateFormat("MM-dd", java.util.Locale.US).format(new java.util.Date());
        String from = cat[6].substring(0, 5), to = cat[6].substring(6);
        return from.compareTo(to) <= 0 ? today.compareTo(from) >= 0 && today.compareTo(to) <= 0
                : today.compareTo(from) >= 0 || today.compareTo(to) <= 0;          // a season that runs over New Year
    }

    static boolean catOn(SharedPreferences p, String[] cat) {
        return p.getBoolean("cat_" + cat[0], "1".equals(cat[5]));
    }

    /** The titles of one list in one country; null while nothing has been fetched. */
    static List<String[]> list(int country, String[] cat) {
        return cache.get(COUNTRY_IDS[country] + "|" + cat[0]);
    }

    /** The first country switched on: the one that gets every list (the others get the top lists and cinemas). */
    static int mainCountry(SharedPreferences p) {
        for (int c = 0; c < COUNTRIES.length; c++) if (countryOn(p, c)) return c;
        return 0;
    }

    /** Whether a list is shown for a country. */
    static boolean shows(SharedPreferences p, int c, String[] cat) {
        if (kid != "kid".equals(cat[2])) return false;       // children's lists for a child's profile, and only there
        if (!catOn(p, cat) || !inSeason(cat)) return false;
        return c == mainCountry(p) || "top".equals(cat[2]) || "cinema".equals(cat[0]);
    }

    /** A list's arguments with the viewer's services for that country and the year filled in. */
    private static String args(SharedPreferences p, int c, String[] cat) {
        StringBuilder packs = new StringBuilder();
        for (String[] s : SERVICES[c]) {
            if (CINEMA.equals(s[1]) || !serviceOn(p, s)) continue;
            packs.append(packs.length() > 0 ? "," : "").append('"').append(s[1]).append('"');
        }
        return cat[4].replace("%P", packs.length() > 0 ? "packages: [" + packs + "]," : "")
                .replace("%Y", String.valueOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)))
                .replace("%L", String.valueOf(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 1));
    }

    /** Titles by "country|code|m" (films) or "country|code|s" (series); each is {title, year, Tomatometer or ""}. */
    /** Read by the search's own thread too (Charts.shown), while the main thread fills it: a map safe for both. */
    private static final Map<String, List<String[]>> cache = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long fetchedAt;
    private static volatile boolean fetching, restored;
    /**
     * Counts resets (a profile switch, an imported backup). A background refresh notes it when it begins and drops
     * what it got if it has changed: those lists belong to the profile that was left, or to the settings replaced.
     */
    private static int generation;
    /** Counts recommendation refreshes, so the hourly update does not put back an older list over a newer one. */
    private static int picksGen;

    private Charts() {
    }

    private static final java.util.regex.Pattern VIDEO = java.util.regex.Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"");

    /**
     * The address of a title's trailer on YouTube: the first result of a YouTube search for it. Reads the search
     * page only as far as the first video. Network call: run it off the main thread. Falls back to the search
     * address itself when no video is found.
     */
    static String trailer(String[] title) {
        return youtube(title[0] + " " + title[1] + " official trailer");
    }

    /**
     * Hands a YouTube address (a video, or a search) to the YouTube app. The app is opened the ordinary way
     * first and given the address a moment later: started cold straight on a video, it can begin playing before
     * it has brought back who is signed in, and then the video plays as a guest (with adverts, without the
     * account's subscription). False when YouTube is not on the stick.
     */
    static boolean openYouTube(final android.app.Activity a, final String address) {
        final String app = "com.amazon.firetv.youtube";
        final android.content.Intent video = new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(address))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        android.content.Intent plain = a.getPackageManager().getLeanbackLaunchIntentForPackage(app);
        if (plain == null) plain = a.getPackageManager().getLaunchIntentForPackage(app);
        try {
            if (plain == null) {                                // another app that plays YouTube addresses, if any
                a.startActivity(video);
                return true;
            }
            a.startActivity(plain.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                try {
                    a.getApplicationContext().startActivity(video.setPackage(app));
                } catch (Exception e) {
                    Log.w(TAG, "YouTube did not take the address: " + e.getClass().getSimpleName());
                }
            }, 2500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** The first video YouTube finds for `words` (a trailer, an outlet's live news), as a watch address. */
    static String youtube(String words) {
        String search = "https://www.youtube.com/results?search_query=";
        try {
            search += java.net.URLEncoder.encode(words, "UTF-8");
            HttpURLConnection c = (HttpURLConnection) new URL(search).openConnection();
            try {
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36");
                c.setRequestProperty("Accept-Language", "en-US");
                try (InputStream in = c.getInputStream()) {
                    StringBuilder tail = new StringBuilder();
                    byte[] b = new byte[16384];
                    for (int n; (n = in.read(b)) > 0; ) {
                        tail.append(new String(b, 0, n, StandardCharsets.ISO_8859_1));
                        java.util.regex.Matcher m = VIDEO.matcher(tail);
                        if (m.find()) return "https://www.youtube.com/watch?v=" + m.group(1);
                        if (tail.length() > 64) tail.delete(0, tail.length() - 64);   // keep a little for a split match
                    }
                }
            } finally {
                c.disconnect();
            }
        } catch (Exception e) {
            Log.w(TAG, "video lookup failed: " + e.getClass().getSimpleName());
        }
        return search;
    }

    /** Lite mode: forgets the saved lists and recommendations (the viewer's own watchlist and marks are kept). */
    static void purge(SharedPreferences p) {
        cache.clear();
        fetchedAt = 0;
        String path = p.getString("charts_file", null);
        p.edit().remove("charts_cache5").remove("charts_at5").remove("charts_file").apply();
        if (path != null) Connections.Kept.delete(new java.io.File(path).getName());
        Franchise.purge(p);
        Connections.purge(p);
    }

    /** True in a child's profile: only the children's lists are shown, and nothing is recommended. */
    static boolean kid;

    /** Another profile is now active: its lists are read afresh from its own settings. */
    static void reset() {
        cache.clear();
        fetchedAt = 0;
        restored = false;
        generation++;
        fetching = false;             // the refresh under way is dropped; the new profile's may start at once
        // A fresh list waiting for the last profile's marks to stop is not this profile's.
        android.os.Looper main = android.os.Looper.getMainLooper();
        if (main == null || android.os.Looper.myLooper() == main) dropSoon();
        else new android.os.Handler(main).post(Charts::dropSoon);
    }

    /**
     * Encore was left (closed, or switched to the Daily Brief; main thread): the titles marked there leave the
     * list showing now, even when no fresh one has come (no network). Encore's own rows held nothing back from
     * You, Home's row or the IPTV app meanwhile (see refreshPicks); this only tidies up.
     */
    static void release(SharedPreferences p) {
        List<String[]> now = cache.get(PICKS);
        if (now != null) cache.put(PICKS, unmarked(p, now));
    }

    /** True when a refresh begun under profile `who` at `gen` may store what it got (see generation). */
    private static boolean stillFor(MainActivity a, String who, int gen) {
        return gen == generation && Profiles.still(a, who);
    }

    /**
     * The recommendations without anything marked since they were worked out (a list computed just before a title
     * was marked watched would bring it back).
     */
    private static List<String[]> unmarked(SharedPreferences p, List<String[]> titles) {
        if (titles == null) return null;
        List<String[]> kept = new ArrayList<>();
        for (String[] t : titles) if (Library.flags(p, t[3]) == 0) kept.add(t);
        return kept;
    }

    /**
     * The longest a row under the selector on Encore keeps the titles it showed while fresh recommendations came
     * (see Today.picksRow): an Encore page left open (say, the TV switched off) shows the fresh ones after this.
     */
    static final long MOST_WAIT_MS = 10 * 60_000L;

    /** True while a row kept since `since` may still keep its titles at `now`. */
    static boolean keepsBack(long since, long now) {
        return now - since < MOST_WAIT_MS;
    }

    /** The recommendations as they are now. */
    private static List<String[]> settled() {
        return cache.get(PICKS);
    }

    static boolean countryOn(SharedPreferences p, int c) {
        return p.getBoolean("chart_country_" + COUNTRY_IDS[c], Person.countries[c]);
    }

    /** A service is switched on or off once, for every country that has it. */
    static boolean serviceOn(SharedPreferences p, String[] service) {
        return p.getBoolean(serviceKey(service), "1".equals(service[3]));
    }

    static String serviceKey(String[] service) {
        return "chart_svc_" + (service[2].isEmpty() ? CINEMA : service[2]);
    }

    static boolean anyOn(SharedPreferences p) {
        for (int c = 0; c < COUNTRIES.length; c++) if (countryOn(p, c)) return true;
        return false;
    }

    /** True while the lists are being asked for (or have not been yet): "Loading" is said only then. */
    static boolean loading() {
        return fetching || !restored || restoring;
    }

    private static volatile boolean restoring;

    /** Refreshes the lists in the background when they are over an hour old (or when forced). */
    static void update(final MainActivity a, boolean force) {
        app = a.getApplicationContext();
        final SharedPreferences p = a.prefs();
        if (!restored) {
            restored = true;
            restore(a, p);
        }
        // IPTV's Language setting changed since the lists were made: the language lists follow it, fetched now.
        List<String[]> langs = languagesFor(Xtream.chosen(a), countryOn(p, INDIA));
        if (!sameLanguages(langs, languages)) {
            rebuild(p);
            force = true;
        }
        if (fetching || !anyOn(p) || !Today.moviesOn(p)) return;
        if (!force && System.currentTimeMillis() - fetchedAt < MAX_AGE_MS) return;
        fetching = true;
        final String who = Profiles.current(a)[0];
        final int gen = generation, picksWere = picksGen;
        Ui.work(() -> {
          try {
            final Map<String, List<String[]>> got = new HashMap<>();
            int ok = 0;
            for (int c = 0; c < COUNTRIES.length; c++) {
                if (!countryOn(p, c)) continue;
                try {
                    fetch(a, p, c, got);
                    ok++;
                } catch (Exception e) {
                    Log.w(TAG, "charts failed for " + COUNTRY_IDS[c] + ": " + e.getClass().getSimpleName());
                }
            }
            final int fetchOk = ok;
            try {
                if (!kid && Extras.on(p, "x_people")) fromPeople(p, got);
            } catch (Exception e) {
                Log.w(TAG, "people failed: " + e.getClass().getSimpleName());
            }
            try {
                recommend(p, got);                         // after the people's titles: it mixes a few of them in
            } catch (Exception e) {
                Log.w(TAG, "recommendations failed: " + e.getClass().getSimpleName());
            }
            try {
                if (!kid && Extras.on(p, "x_episodes")) checkEpisodes(p);
            } catch (Exception e) {
                Log.w(TAG, "episode check failed: " + e.getClass().getSimpleName());
            }
            a.runOnUiThread(() -> {
                if (gen != generation) return;            // a reset came meanwhile: these lists are not this profile's
                fetching = false;
                if (!Profiles.still(a.getApplicationContext(), who)) return;
                // Recommendations refreshed after a mark while this ran are newer: they stay. Else these, less
                // anything marked meanwhile.
                if (picksGen != picksWere) got.remove(PICKS);
                else if (got.containsKey(PICKS)) got.put(PICKS, unmarked(p, got.get(PICKS)));
                boolean changed = fetchOk == 0;      // a failed refresh changes the words under rows with no list
                for (Map.Entry<String, List<String[]>> e : got.entrySet()) {
                    List<String[]> old = cache.get(e.getKey());
                    if (!Today.sameTitles(old, e.getValue()) && !(old == null && e.getValue().isEmpty())) changed = true;
                }
                if (!got.isEmpty()) cache.putAll(got);
                // Only a refresh that brought a country's lists counts as one. The picks and people lists are made
                // without the catalogue, so they used to stamp a failed refresh as done, and the charts said
                // "Loading…" for an hour after the network came back. A failed one is tried again in 5 minutes.
                if (fetchOk > 0) {
                    fetchedAt = System.currentTimeMillis();
                    save(p, who);
                } else fetchedAt = System.currentTimeMillis() - MAX_AGE_MS + 5 * 60_000L;
                // The Home showing now, not the one that asked: a theme or profile change recreates it meanwhile, and
                // drawing on the old one left the new one's rows on "Loading…".
                MainActivity now = MainActivity.instance == null ? null : MainActivity.instance.get();
                if (changed && now != null && now.today != null) now.today.renderSoon();
            });
          } catch (Throwable t) {
            // Whatever went wrong (an Error too): the refresh is over, or "fetching" would stay set until the app restarts.
            Log.w(TAG, "charts refresh failed: " + t.getClass().getSimpleName());
            a.runOnUiThread(() -> {
                if (gen == generation) fetching = false;
            });
          }
        });
    }

    private static final String NODE = " { edges { node { id ... on Show { totalSeasonCount } content(country: %s, language: \"en\") { title originalReleaseYear originalReleaseDate runtime backdrops(profile: S1440, format: WEBP) { backdropUrl } scoring { tomatoMeter imdbScore } } } } } ";

    /** As NODE, with what tells a title's language: its IMDb id (for Wikidata) and the audio its offers have. */
    private static final String LANG_NODE = NODE.replace("content(country: %s, language: \"en\") {",
            "offers(country: %s, platform: WEB) { audioLanguages } content(country: %s, language: \"en\") { externalIds { imdbId }");

    /** The titles of `edges` in language `iso` (see speaks), in order, at most `most`. Network call: Wikidata. */
    private static List<String[]> inLanguage(JSONArray edges, String cc, String iso, int most) throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < edges.length(); i++) {
            JSONObject e = edges.optJSONObject(i), n = e == null ? null : e.optJSONObject("node");
            ids.add(n == null ? "" : imdbOf(n));
        }
        Map<String, List<String>> known = originalLanguages(ids);
        List<Integer> source = new ArrayList<>();           // the edge each parsed title came from (a bad one is left out)
        List<String[]> all = parse(edges, cc, source), out = new ArrayList<>();
        for (int i = 0; i < all.size() && out.size() < most; i++) {
            JSONObject node = edges.getJSONObject(source.get(i)).getJSONObject("node");
            java.util.Set<String> audio = new java.util.HashSet<>();
            JSONArray offers = node.optJSONArray("offers");
            for (int o = 0; offers != null && o < offers.length(); o++) {
                JSONArray al = offers.getJSONObject(o).optJSONArray("audioLanguages");
                for (int k = 0; al != null && k < al.length(); k++) audio.add(al.optString(k));
            }
            if (speaks(iso, known.get(ids.get(source.get(i))), audio)) out.add(all.get(i));
        }
        return out;
    }

    private static String imdbOf(JSONObject node) {
        JSONObject content = node.optJSONObject("content"), ext = content == null ? null : content.optJSONObject("externalIds");
        return ext == null || ext.isNull("imdbId") ? "" : ext.optString("imdbId");
    }

    /** Original languages by IMDb id, as Wikidata gave them; an empty list for a title it did not know. */
    private static final Map<String, List<String>> spoken = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, List<String>>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<String>> eldest) {
                    return size() > 3000;
                }
            });

    /**
     * The original languages of titles by IMDb id ("tt…"), asked of Wikidata for the ones not asked before, a
     * part at a time so each question fits an address (Wikidata limits POSTs, not GETs). When Wikidata cannot be
     * asked, the titles count as unknown, and their offers decide (see speaks).
     */
    private static Map<String, List<String>> originalLanguages(List<String> ids) {
        List<String> ask = new ArrayList<>();
        for (String id : ids) if (id.matches("tt\\d+") && !spoken.containsKey(id) && !ask.contains(id)) ask.add(id);
        for (int from = 0; from < ask.size() && Franchise.quietMs() == 0; from += 200) {
            List<String> part = ask.subList(from, Math.min(from + 200, ask.size()));
            try {
                Map<String, List<String>> got = askWikidata(part);
                for (String id : part) spoken.put(id, got.containsKey(id) ? got.get(id) : new ArrayList<String>());
            } catch (Exception e) {
                Log.w(TAG, "languages failed: " + e.getClass().getSimpleName());
                break;
            }
        }
        Map<String, List<String>> out = new HashMap<>();
        for (String id : ids) if (spoken.containsKey(id)) out.put(id, spoken.get(id));
        return out;
    }

    private static Map<String, List<String>> askWikidata(List<String> ids) throws Exception {
        StringBuilder values = new StringBuilder();
        for (String id : ids) values.append(" \"").append(id).append('"');
        String sparql = "SELECT ?imdb ?code WHERE { VALUES ?imdb {" + values + " } ?f wdt:P345 ?imdb; wdt:P364 ?l. ?l wdt:P218 ?code. }";
        HttpURLConnection c = (HttpURLConnection) new URL("https://query.wikidata.org/sparql?query="
                + java.net.URLEncoder.encode(sparql, "UTF-8")).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Accept", "application/sparql-results+json");
            // Wikidata asks every program to say what it is; nothing about the viewer is sent.
            c.setRequestProperty("User-Agent", "tvhome-launcher/2.0 (Android TV home screen; looks up the language of films)");
            c.setUseCaches(true);           // a public question: may be answered from the web cache (Kit.netCache)
            Franchise.busy(c);                      // 429: quiet for a while, shared with the other Wikidata lookups
            JSONArray rows;
            try (InputStream in = c.getInputStream()) {
                rows = new JSONObject(new String(Kit.readAll(in, 2_000_000), "UTF-8")).getJSONObject("results").getJSONArray("bindings");
            }
            Map<String, List<String>> out = new HashMap<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject r = rows.getJSONObject(i);
                String id = r.getJSONObject("imdb").optString("value");
                if (!out.containsKey(id)) out.put(id, new ArrayList<String>());
                out.get(id).add(r.getJSONObject("code").optString("value"));
            }
            return out;
        } finally {
            c.disconnect();
        }
    }

    /** True when two lists of languages are the same ones in the same order. */
    static boolean sameLanguages(List<String[]> x, List<String[]> y) {
        if (x.size() != y.size()) return false;
        for (int i = 0; i < x.size(); i++) if (!x.get(i)[1].equals(y.get(i)[1])) return false;
        return true;
    }

    /** One request for a country: every list shown for it, thirty titles each. */
    private static void fetch(MainActivity a, SharedPreferences p, int c, Map<String, List<String[]>> out) throws Exception {
        String cc = COUNTRY_IDS[c], node = String.format(NODE, cc);
        StringBuilder q = new StringBuilder("query {");
        for (String[] cat : CATS) {
            if (!shows(p, c, cat)) continue;
            boolean lang = languageOf(cat) != null;            // a language list keeps a part of a longer one
            q.append(' ').append(cat[0]).append(": popularTitles(country: ").append(cc).append(", first: ").append(lang ? PAGE : FULL)
                    .append(", ").append(args(p, c, cat)).append(')').append(lang ? String.format(LANG_NODE, cc, cc) : node);
        }
        q.append('}');
        for (String[] s : SERVICES[c]) if (!s[2].isEmpty() && serviceOn(p, s)) Today.fetchLogo(a, s[2]);   // for Customize
        JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
        for (java.util.Iterator<String> it = data.keys(); it.hasNext(); ) {
            String alias = it.next();
            JSONObject list = data.optJSONObject(alias);
            if (list == null) continue;
            String iso = alias.startsWith("l_") ? alias.substring(2, alias.lastIndexOf('_')) : null;
            out.put(cc + "|" + alias, iso != null ? inLanguage(list.getJSONArray("edges"), cc, iso, FULL)
                    : byTomato(alias, parse(list.getJSONArray("edges"), cc)));
        }
    }

    /** List items: {title, year, Tomatometer or "", JustWatch id, country, IMDb score or ""}. */
    private static List<String[]> parse(JSONArray edges, String cc) throws Exception {
        return parse(edges, cc, null);
    }

    /** As above; one item that does not parse is left out, not the whole list. `source` gets each kept item's index in `edges`. */
    private static List<String[]> parse(JSONArray edges, String cc, List<Integer> source) throws Exception {
        List<String[]> titles = new ArrayList<>();
        for (int i = 0; i < edges.length(); i++) {
            try {
                JSONObject node = edges.getJSONObject(i).getJSONObject("node"), content = node.getJSONObject("content");
                String[] r = row(node, content, cc);
                noteMinutes(node.optString("id"), content.optInt("runtime"));
                noteSeasons(node.optString("id"), node.optInt("totalSeasonCount"));
                noteBackdrop(node.optString("id"), content);
                titles.add(r);
                if (source != null) source.add(i);
            } catch (org.json.JSONException bad) {
                // a title without what a card needs: skipped
            }
        }
        return titles;
    }

    /** A list item's six fields (as parse gives them), then `more`. */
    private static String[] row(JSONObject node, JSONObject content, String cc, String... more) throws Exception {
        JSONObject scoring = content.optJSONObject("scoring");
        noteReleased(node.optString("id"), content.isNull("originalReleaseDate") ? "" : content.optString("originalReleaseDate"));
        String[] six = {content.getString("title"),
                content.isNull("originalReleaseYear") ? "" : String.valueOf(content.optInt("originalReleaseYear")),
                scoring == null || scoring.isNull("tomatoMeter") ? "" : String.valueOf(scoring.optInt("tomatoMeter")),
                node.optString("id"), cc,
                scoring == null || scoring.isNull("imdbScore") ? "" : String.format(java.util.Locale.US, "%.1f", scoring.optDouble("imdbScore"))};
        String[] r = java.util.Arrays.copyOf(six, 6 + more.length);
        System.arraycopy(more, 0, r, 6, more.length);
        return r;
    }

    /** The key under which recommendations sit in the cache, and the genre names behind them. */
    static final String PICKS = "picks";
    private static final String[][] GENRES = {{"act", "Action"}, {"ani", "Animation"}, {"cmy", "Comedy"}, {"crm", "Crime"},
            {"doc", "Documentary"}, {"drm", "Drama"}, {"eur", "European"}, {"fml", "Family"}, {"fnt", "Fantasy"},
            {"hrr", "Horror"}, {"hst", "History"}, {"msc", "Music"}, {"rly", "Reality"}, {"rma", "Romance"},
            {"scf", "Sci-Fi"}, {"spt", "Sport"}, {"trl", "Thriller"}, {"war", "War"}, {"wsn", "Western"}};

    /** How many recommended films, and how many series, are kept (they were ten in all). */
    static final int PICKS_EACH = 50;
    private static final String PICK_NODE = " { edges { node { id ... on Show { totalSeasonCount } content(country: %C, language: \"en\") { title originalReleaseYear originalReleaseDate runtime backdrops(profile: S1440, format: WEBP) { backdropUrl }"
            + " genres { shortName } scoring { tomatoMeter imdbScore } lead: credits(first: 10) { personId } dir: credits(role: DIRECTOR) { personId } } } } }";

    /** A title from Watch Next's source is a series (its id starts "ts"), not a film ("tm"). */
    static boolean isSeries(String[] t) {
        return t != null && t.length > 3 && t[3] != null && t[3].startsWith("ts");
    }

    /** The recommendations of one kind: films, or series. */
    static List<String[]> picksOf(boolean series) {
        List<String[]> all = settled(), out = new ArrayList<>();
        if (all != null) for (String[] t : all) if (isSeries(t) == series) out.add(t);
        return out;
    }

    static List<String[]> picks() {
        return settled();
    }

    /**
     * After a title is liked, saved or marked watched (on Encore, its quick menu, or the IPTV player): anything
     * the viewer has just marked leaves the recommendations at once, for every screen that shows them, without
     * waiting for the network. The fresh list (with new titles in its place) is worked out in the background
     * once the marks have stopped for MARK_QUIET_MS, so a run of marks asks the catalogue once. Main thread.
     */
    static void refreshPicks(final MainActivity a) {
        picksOwed = false;
        List<String[]> now = cache.get(PICKS);
        if (now != null) cache.put(PICKS, unmarked(a.prefs(), now));
        ++picksGen;                   // a refresh under way finds its list out of date: the coming one replaces it
        soonFor = a;
        if (soon == null) soon = new android.os.Handler(android.os.Looper.getMainLooper());
        soon.removeCallbacks(SOON);
        soon.postDelayed(SOON, MARK_QUIET_MS);
    }

    /** The application, kept by update(): marks made while no home screen exists still prune the picks with it. */
    private static android.content.Context app;
    /** A mark came while no home screen existed: fresh recommendations are worked out when one comes back. */
    private static boolean picksOwed;

    /**
     * A mark made in the IPTV screens while no home screen exists (it was recreated, or IPTV was opened straight):
     * the title leaves the kept recommendations now, as refreshPicks does, and the fresh list waits for Home.
     */
    static void markedWithoutHome() {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            MainActivity a = MainActivity.instance == null ? null : MainActivity.instance.get();
            if (a != null && !a.isDestroyed()) {
                refreshPicks(a);
                return;
            }
            picksOwed = true;
            ++picksGen;                   // a refresh under way finds its list out of date
            List<String[]> now = cache.get(PICKS);
            if (now != null && app != null) cache.put(PICKS, unmarked(Profiles.prefs(app), now));
        });
    }

    /** Home is back: fresh recommendations if a mark came while it was gone (main thread). */
    static void payPicks(MainActivity a) {
        if (picksOwed) refreshPicks(a);
    }

    /** How long after the last mark the fresh recommendations are worked out. */
    static final long MARK_QUIET_MS = 2000;
    private static android.os.Handler soon;
    /** The home screen the waiting refresh is for (main thread only). */
    private static MainActivity soonFor;
    private static final Runnable SOON = () -> {
        MainActivity a = soonFor;
        soonFor = null;
        if (a != null && !a.isDestroyed()) recomputePicks(a);
    };

    /** A refresh waiting for the marks to stop is dropped (another profile is now active). */
    private static void dropSoon() {
        if (soon != null) soon.removeCallbacks(SOON);
        soonFor = null;
    }

    /** Works the recommendations out again in the background; every screen showing them is told (picksChanged). */
    private static void recomputePicks(final MainActivity a) {
        final SharedPreferences p = a.prefs();
        final String who = Profiles.current(a)[0];
        final int gen = generation, mine = ++picksGen;
        Ui.work(() -> {
            final Map<String, List<String[]>> got = new HashMap<>();
            try {
                recommend(p, got);
            } catch (Exception e) {
                Log.w(TAG, "recommendations failed: " + e.getClass().getSimpleName());
            }
            a.runOnUiThread(() -> {
                if (!stillFor(a, who, gen) || mine != picksGen) return;   // another profile's, or a newer one is coming
                if (got.containsKey(PICKS)) got.put(PICKS, unmarked(p, got.get(PICKS)));
                cache.putAll(got);
                save(p, who);
                a.picksChanged();
            });
        });
    }

    /**
     * Recommendations: the most popular films and series, on the services switched on, in the viewer's three
     * favourite genres (see Library.tastes), leaving out anything already saved, liked or watched. The people and
     * the collections the viewer follows count too: a candidate they made gets a clear boost (followScore), and a
     * few of their titles the genres missed are mixed in (mixIn). Fifty films and fifty series.
     */
    private static void recommend(SharedPreferences p, Map<String, List<String[]>> out) throws Exception {
        Map<String, Integer> tastes = Library.tastes(p);
        if (kid) {
            out.put(PICKS, new ArrayList<String[]>());
            return;
        }
        List<String> genres = new ArrayList<>();
        for (Map.Entry<String, Integer> e : tastes.entrySet()) if (e.getValue() > 0) genres.add(e.getKey());   // only what is liked on balance
        // Who and what is followed: person id ("tp123") -> name; title id -> the followed collection it is in.
        Map<String, String> people = new HashMap<>(), inSet = new HashMap<>();
        if (Extras.on(p, "x_people")) {
            for (String[] f : followed(p)) people.put(f[1], f[0]);
            for (String[] c : Franchise.followed(p)) {
                List<String[]> theirs = Franchise.titlesOf(p, c);
                if (theirs != null) for (String[] t : theirs) if (!inSet.containsKey(t[3])) inSet.put(t[3], c[2]);
            }
        }
        if (genres.isEmpty() && people.isEmpty() && inSet.isEmpty()) {
            out.put(PICKS, new ArrayList<String[]>());
            return;
        }
        java.util.Collections.sort(genres, (x, y) -> tastes.get(y) - tastes.get(x));
        if (genres.size() > 3) genres = genres.subList(0, 3);
        int c = 0;
        while (c < COUNTRIES.length - 1 && !countryOn(p, c)) c++;
        String cc = COUNTRY_IDS[c];
        List<String[]> found = new ArrayList<>();
        final Map<String, Double> score = new HashMap<>();
        // Why each candidate was boosted: the names of the followed people and collections behind it.
        Map<String, List<String>> why = new HashMap<>();
        if (!genres.isEmpty()) {
            StringBuilder packs = new StringBuilder(), gs = new StringBuilder();
            for (String[] s : SERVICES[c]) {
                if (CINEMA.equals(s[1]) || !serviceOn(p, s)) continue;
                packs.append(packs.length() > 0 ? "," : "").append('"').append(s[1]).append('"');
            }
            for (String g : genres) gs.append(gs.length() > 0 ? "," : "").append('"').append(g).append('"');
            // Candidates: popular, decently rated titles in those genres. Each is then scored by how well all of its
            // genres fit the viewer (likes add, dislikes subtract), by its ratings, a little by how popular it is, and
            // by who made it. Films and series are asked for apart, two hundred of each (two pages: a page holds a
            // hundred at most), so neither crowds the other out and fifty of each are left once everything already
            // marked is taken out.
            String filter = (packs.length() > 0 ? "packages: [" + packs + "], " : "") + "genres: [" + gs + "], imdbScore: {min: 6.5}})" + PICK_NODE.replace("%C", cc);
            StringBuilder q = new StringBuilder("query {");
            for (String[] kind : new String[][]{{"m", "MOVIE"}, {"s", "SHOW"}})
                for (int page = 0; page < 2; page++)
                    q.append(' ').append(kind[0]).append(page).append(": popularTitles(country: ").append(cc).append(", first: ").append(PAGE)
                            .append(", offset: ").append(page * PAGE).append(", sortBy: POPULAR, filter: {objectTypes: [").append(kind[1]).append("], ").append(filter);
            q.append(" }");
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                    new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
            JSONArray edges = new JSONArray();
            List<Integer> place = new ArrayList<>();             // each candidate's place among its own kind, most popular first
            for (String k : new String[]{"m", "s"}) {
                int at = 0;
                for (int page = 0; page < 2; page++) {
                    JSONObject list = data.optJSONObject(k + page);
                    JSONArray e = list == null ? null : list.optJSONArray("edges");
                    for (int i = 0; e != null && i < e.length(); i++) {
                        edges.put(e.get(i));
                        place.add(at++);
                    }
                }
            }
            // A title that does not parse is left out of found: src keeps each kept title's own edge, so its place and
            // genres are its own and not the next title's.
            List<Integer> src = new ArrayList<>();
            found = parse(edges, cc, src);
            for (int i = 0; i < found.size(); i++) {
                String[] t = found.get(i);
                int e = src.get(i);
                double sc = -place.get(e) * 0.04;
                JSONObject content = edges.getJSONObject(e).getJSONObject("node").getJSONObject("content");
                JSONArray g = content.optJSONArray("genres");
                for (int k = 0; g != null && k < g.length(); k++) {
                    Integer w = tastes.get(g.getJSONObject(k).optString("shortName"));
                    if (w != null) sc += w;
                }
                sc += ratingScore(t);
                List<String> dirs = personIds(content.optJSONArray("dir")), leads = personIds(content.optJSONArray("lead"));
                sc += followScore(dirs, leads, people.keySet(), inSet.containsKey(t[3]));
                List<String> because = new ArrayList<>();
                for (String id : dirs) if (people.containsKey(id) && !because.contains(people.get(id))) because.add(people.get(id));
                for (String id : leads) if (people.containsKey(id) && !because.contains(people.get(id))) because.add(people.get(id));
                if (inSet.containsKey(t[3])) because.add(inSet.get(t[3]));
                if (!because.isEmpty()) why.put(t[3], because);
                score.put(t[3], sc);
            }
            java.util.Collections.sort(found, (x, y) -> Double.compare(score.get(y[3]), score.get(x[3])));
        }
        // The two kinds apart, fifty of each, nothing already marked.
        List<String[]> films = new ArrayList<>(), shows = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (String[] t : found) {
            if (Library.flags(p, t[3]) != 0 || ids.contains(t[3])) continue;
            List<String[]> mine = isSeries(t) ? shows : films;
            if (mine.size() >= PICKS_EACH) continue;
            mine.add(t);
            ids.add(t[3]);
        }
        // Titles from the people and collections followed that the genres missed (the list From People You Follow
        // already has them): the best rated three of each kind, mixed in every fourth place.
        List<String[]> extraFilms = new ArrayList<>(), extraShows = new ArrayList<>();
        List<String[]> theirs = out.containsKey(PEOPLE) ? out.get(PEOPLE) : cached(PEOPLE);
        if (theirs != null && (!people.isEmpty() || !inSet.isEmpty())) {
            List<String[]> pool = new ArrayList<>();
            for (String[] t : theirs) if (!ids.contains(t[3]) && Library.flags(p, t[3]) == 0) pool.add(t);
            java.util.Collections.sort(pool, (x, y) -> Double.compare(ratingScore(y), ratingScore(x)));
            for (String[] t : pool) {
                List<String[]> mine = isSeries(t) ? extraShows : extraFilms;
                if (mine.size() >= 3 || ids.contains(t[3])) continue;
                mine.add(t);
                ids.add(t[3]);
                String who = whoMade.get(t[3]);
                if (who == null) who = inSet.get(t[3]);
                why.put(t[3], who == null ? java.util.Collections.singletonList("") : java.util.Collections.singletonList(who));
            }
        }
        films = mixIn(films, extraFilms, 4, PICKS_EACH);
        shows = mixIn(shows, extraShows, 4, PICKS_EACH);
        List<String[]> picks = new ArrayList<>(films);
        picks.addAll(shows);
        out.put(PICKS, picks);
        // The line over the picks says only what is true of them: the genres asked for, and who followed is in them.
        List<String> names = new ArrayList<>(), follow = new ArrayList<>();
        for (String g : genres) names.add(genreName(g) == null ? g : genreName(g));
        for (String[] t : picks) {
            List<String> w = why.get(t[3]);
            if (w != null) for (String n : w) if (!follow.contains(n)) follow.add(n);
        }
        p.edit().putString("picks_why", android.text.TextUtils.join(", ", names)).putString("picks_follow", followWords(follow)).apply();
    }

    /** A title's ratings as points: its Tomatometer (up to 4) and its IMDb score (up to 5). */
    static double ratingScore(String[] t) {
        double sc = 0;
        try {
            if (!t[2].isEmpty()) sc += Integer.parseInt(t[2]) / 25.0;
            if (t.length > 5 && !t[5].isEmpty()) sc += Double.parseDouble(t[5]) / 2.0;
        } catch (NumberFormatException ignored) {
        }
        return sc;
    }

    /**
     * The boost a candidate gets from what the viewer follows: 3 for each followed director, 2 for each followed
     * actor among its leads, 2.5 for being in a followed series or studio; 7 at the most, so one title with three
     * followed actors does not bury everything else. (A liked genre is worth 3 a like: see Library.tastes.)
     */
    static double followScore(List<String> directors, List<String> leads, java.util.Set<String> followed, boolean inFollowedSet) {
        double sc = inFollowedSet ? 2.5 : 0;
        List<String> counted = new ArrayList<>();
        for (String id : directors) if (followed.contains(id) && !counted.contains(id)) {
            counted.add(id);
            sc += 3;
        }
        for (String id : leads) if (followed.contains(id) && !counted.contains(id)) {
            counted.add(id);
            sc += 2;
        }
        return Math.min(7, sc);
    }

    /**
     * `ranked` with the titles of `extra` put in every `every`-th place (the 4th, 8th...), those left over at the
     * end, then cut to `most`; `extra` keeps its order.
     */
    static List<String[]> mixIn(List<String[]> ranked, List<String[]> extra, int every, int most) {
        List<String[]> out = new ArrayList<>();
        int e = 0;
        for (String[] t : ranked) {
            if (e < extra.size() && (out.size() + 1) % every == 0) out.add(extra.get(e++));
            out.add(t);
        }
        while (e < extra.size()) out.add(extra.get(e++));
        return out.size() > most ? new ArrayList<>(out.subList(0, most)) : out;
    }

    /** "Denis Villeneuve", "Denis Villeneuve and Pixar", "Denis Villeneuve, Pixar and 2 more"; an unknown name ("") is "people you follow". */
    static String followWords(List<String> names) {
        List<String> known = new ArrayList<>();
        boolean someone = false;
        for (String n : names) if (n.isEmpty()) someone = true; else if (!known.contains(n)) known.add(n);
        if (known.isEmpty()) return someone ? "people you follow" : "";
        if (known.size() == 1) return known.get(0);
        if (known.size() == 2) return known.get(0) + " and " + known.get(1);
        return known.get(0) + ", " + known.get(1) + " and " + (known.size() - 2) + " more";
    }

    /** The line over the recommendations: "Because you like Drama, Thriller · and follow Denis Villeneuve". */
    static String because(String genres, String follows) {
        boolean g = genres != null && !genres.isEmpty(), f = follows != null && !follows.isEmpty();
        boolean someone = f && follows.equals("people you follow");          // followed, but not known which one
        if (g && f) return "Because you like " + genres + "  \u00B7  " + (someone ? "and the people you follow" : "and follow " + follows);
        if (f) return someone ? "Because of the people you follow" : "Because you follow " + follows;
        return "Because you like " + (g ? genres : "these");
    }

    /** The person ids ("tp123") in a credits answer [{personId}]. */
    private static List<String> personIds(JSONArray credits) {
        List<String> out = new ArrayList<>();
        for (int i = 0; credits != null && i < credits.length(); i++) {
            long id = credits.optJSONObject(i) == null ? 0 : credits.optJSONObject(i).optLong("personId");
            if (id > 0) out.add("tp" + id);
        }
        return out;
    }

    /** For titles in From People You Follow: which followed person or collection brought each in (for the line above). */
    private static final Map<String, String> whoMade = java.util.Collections.synchronizedMap(new HashMap<String, String>());

    /** What the title page shows beyond the list item: a description, genres, and where it can be watched. */
    static final class Info {
        String about = "", genres = "", genreCodes = "", poster = "", age = "";
        /** Its IMDb id ("tt1160419"), by which its series and studios are found (see Franchise); "" when unknown. */
        String imdbId = "";
        /** Its TMDB id ("299534"), the second way its series are found; "" when unknown. */
        String tmdbId = "";
        int minutes;
        /** A series' seasons and episodes; 0 when unknown (and for a film). */
        int seasons, episodes;
        /** Scores and standing beyond the Tomatometer; empty or zero when unknown. */
        String imdb = "", imdbVotes = "", tmdb = "", justWatch = "";
        int chartRank, daysInTop10;
        /** Directors first, then the leading actors: {name, "Director" or "Actor", person id for the source}. */
        final List<String[]> people = new ArrayList<>();
        /** Each offer: {service name, "STREAM" | "RENT" | "BUY", intent address for the Fire TV app or ""}. */
        final List<String[]> offers = new ArrayList<>();
    }

    /** Each title's wide picture, by id ("" when it has none): from the lists themselves, kept on the stick (newest 1500). */
    private static final java.util.Map<String, String> wide = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, String> eldest) {
            return size() > 1500;
        }
    });

    /** The first wide picture a list gave for a title (lists ask for it, so no title needs a lookup of its own). */
    static void noteBackdrop(String id, JSONObject content) {
        if (id == null || id.isEmpty() || content == null) return;
        JSONArray b = content.optJSONArray("backdrops");
        if (b == null) return;
        JSONObject first = b.length() == 0 ? null : b.optJSONObject(0);
        String u = first == null ? "" : first.optString("backdropUrl", "");
        wide.put(id, u.isEmpty() ? "" : "https://images.justwatch.com" + u.replace("{profile}", "s1440").replace("{format}", "webp"));
    }

    /** The wide picture when it is already known (no network), else null. */
    static String knownBackdrop(String id) {
        return id == null ? null : wide.get(id);
    }

    /**
     * A wide picture (backdrop) of a title from the same catalogue the posters come from, or "" when it has none.
     * Kept for the run. Network call: off the main thread.
     */
    static String backdrop(String[] item) {
        if (item == null || item.length < 5) return "";
        String have = wide.get(item[3]);
        if (have != null) return have;
        String out = "";
        try {
            String q = "query { node(id: \"" + item[3] + "\") { ... on MovieOrShow { content(country: " + item[4]
                    + ", language: \"en\") { backdrops { backdropUrl } } } } }";
            JSONObject content = new JSONObject(post("https://apis.justwatch.com/graphql", new JSONObject().put("query", q).toString()))
                    .getJSONObject("data").getJSONObject("node").getJSONObject("content");
            JSONArray b = content.optJSONArray("backdrops");
            String u = b == null || b.length() == 0 ? "" : b.getJSONObject(0).optString("backdropUrl", "");
            if (!u.isEmpty()) out = "https://images.justwatch.com" + u.replace("{profile}", "s1440").replace("{format}", "webp");
        } catch (Exception e) {
            Log.w(TAG, "backdrop failed: " + e.getClass().getSimpleName());
            return out;                          // not kept: a failed lookup is tried again next time
        }
        wide.put(item[3], out);
        return out;
    }

    /** The titles of a top list (`top_movies`, `top_series`) for the first country switched on; null when not fetched. */
    static List<String[]> top(SharedPreferences p, String id) {
        if (CATS == null) return null;
        for (String[] cat : CATS) if (cat[0].equals(id)) return list(mainCountry(p), cat);
        return null;
    }

    /**
     * Details fetched lately, by title id: {Info, when}. A handful only (each is a few kilobytes), for a quarter of
     * an hour: a title looked at ahead of time (Encore's warm-up) then opens complete at once.
     */
    private static final Map<String, Object[]> infos = new java.util.LinkedHashMap<String, Object[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object[]> eldest) {
            return size() > 16;
        }
    };
    static final long INFO_KEPT_MS = 15 * 60_000L;

    /** A title's details if fetched lately (no network), else null. Main thread is fine. */
    static synchronized Info knownInfo(String id) {
        Object[] i = infos.get(id);
        return i == null || System.currentTimeMillis() - (Long) i[1] > INFO_KEPT_MS ? null : (Info) i[0];
    }

    /** As info, and kept for a while (see knownInfo). Network call: off the main thread. */
    static Info infoKept(String[] item) throws Exception {
        Info have = knownInfo(item[3]);
        if (have != null) return have;
        Info got = info(item);
        synchronized (Charts.class) {
            infos.put(item[3], new Object[]{got, System.currentTimeMillis()});
        }
        return got;
    }

    /** Details and Fire TV offers for one title. Network call: run it off the main thread. */
    static Info info(String[] item) throws Exception {
        String cc = item[4];
        String q = "query { node(id: \"" + item[3] + "\") { ... on Show { totalSeasonCount seasons { totalEpisodeCount } } ... on MovieOrShow { content(country: " + cc
                + ", language: \"en\") { shortDescription originalReleaseDate runtime posterUrl ageCertification externalIds { imdbId tmdbId }"
                + " genres { shortName translation(language: \"en\") }"
                + " scoring { imdbScore imdbVotes tmdbScore jwRating } credits { role name personId } }"
                + " streamingCharts(country: " + cc + ") { edges { streamingChartInfo { rank daysInTop10 } } }"
                + " offers(country: " + cc + ", platform: FIRE_TV) { monetizationType deeplinkURL(platform: FIRE_TV)"
                + " package { clearName icon(profile: S100, format: PNG) } } } } }";
        JSONObject node = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("node");
        Info out = new Info();
        JSONObject content = node.getJSONObject("content");
        out.about = content.isNull("shortDescription") ? "" : content.optString("shortDescription");
        out.minutes = content.optInt("runtime");
        // A series' seasons and episodes, for its page (a series opened from the search may never have been in a list).
        out.seasons = node.optInt("totalSeasonCount");
        JSONArray ss = node.optJSONArray("seasons");                 // the catalogue counts episodes per season
        for (int i = 0; ss != null && i < ss.length(); i++) {
            JSONObject one = ss.optJSONObject(i);
            if (one != null) out.episodes += one.optInt("totalEpisodeCount");
        }
        noteSeasons(item[3], out.seasons);
        noteMinutes(item[3], out.minutes);
        noteReleased(item[3], content.isNull("originalReleaseDate") ? "" : content.optString("originalReleaseDate"));
        out.age = content.isNull("ageCertification") ? "" : content.optString("ageCertification");
        JSONObject ext = content.optJSONObject("externalIds");
        if (ext != null && !ext.isNull("imdbId")) out.imdbId = ext.optString("imdbId");
        if (ext != null && !ext.isNull("tmdbId")) out.tmdbId = ext.optString("tmdbId");
        if (!content.isNull("posterUrl")) {
            out.poster = "https://images.justwatch.com" + content.optString("posterUrl").replace("{profile}", "s332").replace("{format}", "webp");
        }
        JSONObject sc = content.optJSONObject("scoring");
        if (sc != null) {
            if (!sc.isNull("imdbScore")) out.imdb = String.format(java.util.Locale.US, "%.1f", sc.optDouble("imdbScore"));
            long votes = sc.optLong("imdbVotes");
            if (votes > 0) out.imdbVotes = votes >= 1_000_000 ? String.format(java.util.Locale.US, "%.1fM", votes / 1e6)
                    : votes >= 1000 ? votes / 1000 + "K" : String.valueOf(votes);
            if (!sc.isNull("tmdbScore")) out.tmdb = String.format(java.util.Locale.US, "%.1f", sc.optDouble("tmdbScore"));
            if (!sc.isNull("jwRating")) out.justWatch = Math.round(sc.optDouble("jwRating") * 100) + "%";
        }
        JSONObject charts = node.optJSONObject("streamingCharts");
        JSONArray ce = charts == null ? null : charts.optJSONArray("edges");
        if (ce != null && ce.length() > 0) {
            JSONObject ci = ce.getJSONObject(0).optJSONObject("streamingChartInfo");
            if (ci != null) {
                out.chartRank = ci.optInt("rank");
                out.daysInTop10 = ci.optInt("daysInTop10");
            }
        }
        JSONArray gs = content.optJSONArray("genres");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            out.genres += (i > 0 ? ", " : "") + gs.getJSONObject(i).optString("translation");
            out.genreCodes += (i > 0 ? "," : "") + gs.getJSONObject(i).optString("shortName");
        }
        JSONArray credits = content.optJSONArray("credits");
        for (String role : new String[]{"DIRECTOR", "ACTOR"}) {
            for (int i = 0; credits != null && i < credits.length(); i++) {
                JSONObject cr = credits.getJSONObject(i);
                if (!role.equals(cr.optString("role")) || out.people.size() >= ("DIRECTOR".equals(role) ? 2 : 6)) continue;
                out.people.add(new String[]{cr.optString("name"), "DIRECTOR".equals(role) ? "Director" : "Actor", "tp" + cr.optLong("personId")});
            }
        }
        JSONArray offers = node.optJSONArray("offers");
        List<String> seen = new ArrayList<>();
        for (int i = 0; offers != null && i < offers.length(); i++) {
            JSONObject o = offers.getJSONObject(i);
            String type = o.optString("monetizationType"), link = o.isNull("deeplinkURL") ? "" : o.optString("deeplinkURL");
            String kind = "RENT".equals(type) ? "RENT" : "BUY".equals(type) ? "BUY"
                    : "FLATRATE".equals(type) || "FREE".equals(type) || "ADS".equals(type) ? "STREAM" : "";
            String name = o.getJSONObject("package").optString("clearName");
            // The service's own square logo, for its card under Where to Watch ("" when the source has none).
            String icon = o.getJSONObject("package").isNull("icon") ? "" : o.getJSONObject("package").optString("icon");
            if (icon.startsWith("/")) icon = "https://images.justwatch.com" + icon;
            // An offer without an app link is still listed (it tells where the title is), just not selectable.
            if (kind.isEmpty() || seen.contains(kind + name)) continue;
            seen.add(kind + name);
            out.offers.add(new String[]{name, kind, link, icon});
        }
        return out;
    }

    /**
     * Titles like one: the same kind (film or series), on the viewer's services, sharing its genres. Ranked by
     * how many genres they share, then by popularity. Off the main thread.
     */
    static List<String[]> like(SharedPreferences p, String[] item, String genreCodes) throws Exception {
        int c = mainCountry(p);
        String cc = COUNTRY_IDS[c];
        StringBuilder gs = new StringBuilder();
        final List<String> mine = new ArrayList<>();
        for (String g : genreCodes.split(",")) {
            if (g.isEmpty()) continue;
            mine.add(g);
            gs.append(gs.length() > 0 ? ", " : "").append('"').append(g).append('"');
        }
        if (mine.isEmpty()) return new ArrayList<>();
        String[] asCat = {"like", "", "", "", "sortBy: POPULAR, filter: {%P genres: [" + gs + "], objectTypes: ["
                + (item[3].startsWith("ts") ? "SHOW" : "MOVIE") + "], imdbScore: {min: 6}}", "1", ""};
        String q = "query { l: popularTitles(country: " + cc + ", first: 60, " + args(p, c, asCat) + ")"
                + " { edges { node { id content(country: " + cc + ", language: \"en\") { title originalReleaseYear originalReleaseDate runtime backdrops(profile: S1440, format: WEBP) { backdropUrl }"
                + " genres { shortName } scoring { tomatoMeter imdbScore } } } } } }";
        JSONArray edges = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("l").getJSONArray("edges");
        List<Integer> src = new ArrayList<>();          // each kept title's own edge (one that does not parse is left out)
        List<String[]> found = parse(edges, cc, src);
        final Map<String, Double> score = new HashMap<>();
        for (int i = 0; i < found.size(); i++) {
            double sc = -i * 0.05;
            JSONArray g = edges.getJSONObject(src.get(i)).getJSONObject("node").getJSONObject("content").optJSONArray("genres");
            for (int k = 0; g != null && k < g.length(); k++) if (mine.contains(g.getJSONObject(k).optString("shortName"))) sc += 1;
            score.put(found.get(i)[3], sc);
        }
        java.util.Collections.sort(found, (x, y) -> Double.compare(score.get(y[3]), score.get(x[3])));
        List<String[]> out = new ArrayList<>();
        for (String[] t : found) {
            if (!t[3].equals(item[3]) && (Library.flags(p, t[3]) & (Library.WATCHED | Library.DISLIKED)) == 0 && out.size() < 16) out.add(t);
        }
        return out;
    }

    /**
     * Who a person is: {full name, portrait address or "", year of birth or "", a short biography or ""}.
     * Off the main thread.
     */
    static String[] person(SharedPreferences p, String personId) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        String q = "query { node(id: \"" + personId + "\") { ... on Person { content(country: " + cc
                + ", language: \"en\") { fullName portraitUrl dateOfBirth shortDescription } } } }";
        JSONObject c = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("node").getJSONObject("content");
        String portrait = c.isNull("portraitUrl") ? "" : c.optString("portraitUrl");
        // The source offers the picture as AVIF, which this Android cannot read; the same picture exists as WebP.
        if (!portrait.isEmpty()) portrait = portrait.replaceAll("/s\\d+/", "/s332/").replaceAll("\\.[a-z]+$", ".webp");
        String born = c.isNull("dateOfBirth") ? "" : c.optString("dateOfBirth");
        return new String[]{c.optString("fullName"), portrait, born.length() >= 4 ? born.substring(0, 4) : "",
                c.isNull("shortDescription") ? "" : c.optString("shortDescription").replace('\u00A0', ' ').trim()};
    }

    private static final java.util.Map<String, String> portraits = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Portrait addresses for several people at once (one request), by person id; "" for someone with none.
     * Kept for the run. Off the main thread.
     */
    static java.util.Map<String, String> portraits(SharedPreferences p, List<String> ids) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        StringBuilder q = new StringBuilder("query {");
        List<String> ask = new ArrayList<>();
        for (String id : ids) {
            if (id == null || !id.startsWith("tp")) continue;
            if (portraits.containsKey(id)) out.put(id, portraits.get(id));
            else ask.add(id);
        }
        if (ask.isEmpty()) return out;
        String cc = COUNTRY_IDS[mainCountry(p)];
        for (int i = 0; i < ask.size(); i++)
            q.append(" p").append(i).append(": node(id: \"").append(ask.get(i)).append("\") { ... on Person { content(country: ")
                    .append(cc).append(", language: \"en\") { portraitUrl } } }");
        q.append(" }");
        try {
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql", new JSONObject().put("query", q.toString()).toString()))
                    .getJSONObject("data");
            for (int i = 0; i < ask.size(); i++) {
                JSONObject node = data.optJSONObject("p" + i);
                JSONObject c = node == null ? null : node.optJSONObject("content");
                String u = c == null || c.isNull("portraitUrl") ? "" : c.optString("portraitUrl");
                // Offered as AVIF, which this Android cannot read; the same picture exists as WebP.
                if (!u.isEmpty()) u = u.replaceAll("/s\\d+/", "/s166/").replaceAll("\\.[a-z]+$", ".webp");
                if (!u.isEmpty() && !u.startsWith("http")) u = "https://images.justwatch.com" + u;
                portraits.put(ask.get(i), u);
                out.put(ask.get(i), u);
            }
        } catch (Exception e) {
            Log.w(TAG, "portraits failed: " + e.getClass().getSimpleName());
        }
        return out;
    }

    /** A person's titles, most popular first. Off the main thread. */
    static List<String[]> byPerson(SharedPreferences p, String personId, int howMany) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        String q = "query { l: popularTitles(country: " + cc + ", first: " + howMany + ", sortBy: POPULAR, filter: {personId: \""
                + personId + "\"})" + String.format(NODE, cc) + "}";
        return parse(new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("l").getJSONArray("edges"), cc);
    }

    /**
     * The people the viewer follows: {name, person id, "Actor" or "Director" or "" when not known}. The role is kept
     * from the follow on (older follows have none), so the Manage page can say what each one is.
     */
    static List<String[]> followed(SharedPreferences p) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(p.getString("people", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONArray f = arr.getJSONArray(i);
                out.add(new String[]{f.getString(0), f.getString(1), f.optString(2, "")});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** What a followed person is ("Actor", "Director"), or "" when not known (followed before roles were kept). */
    static String roleOf(SharedPreferences p, String personId) {
        for (String[] f : followed(p)) if (f[1].equals(personId)) return f[2];
        return "";
    }

    static boolean follows(SharedPreferences p, String personId) {
        for (String[] f : followed(p)) if (f[1].equals(personId)) return true;
        return false;
    }

    /** How many people can be followed (it was 12, and a 13th was silently not added). */
    static final int MAX_FOLLOWED = 50;

    static void toggleFollow(SharedPreferences p, String name, String personId) {
        toggleFollow(p, name, personId, "");
    }

    /** As above, keeping what the person is (`role`: "Actor", "Director", or "" when not known). */
    static void toggleFollow(SharedPreferences p, String name, String personId, String role) {
        List<String[]> all = followed(p);
        boolean had = false;
        for (java.util.Iterator<String[]> it = all.iterator(); it.hasNext(); ) {
            if (it.next()[1].equals(personId)) {
                it.remove();
                had = true;
            }
        }
        if (!had && all.size() < MAX_FOLLOWED) all.add(new String[]{name, personId, role == null ? "" : role});
        JSONArray arr = new JSONArray();
        for (String[] f : all) {
            JSONArray one = new JSONArray().put(f[0]).put(f[1]);
            if (!f[2].isEmpty()) one.put(f[2]);
            arr.put(one);
        }
        p.edit().putString("people", arr.toString()).apply();
    }

    /** The key under which titles from followed people sit in the cache. */
    static final String PEOPLE = "people";

    /**
     * Titles from the people and the collections (series, studios) the viewer follows: up to six from each, nothing
     * already watched or disliked. A collection gives its newest titles.
     */
    private static void fromPeople(SharedPreferences p, Map<String, List<String[]>> out) throws Exception {
        List<List<String[]>> each = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        List<List<String[]>> sources = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String[] f : followed(p)) {
            sources.add(byPerson(p, f[1], 12));
            names.add(f[0]);
        }
        for (String[] c : Franchise.followed(p)) {
            List<String[]> theirs = Franchise.titlesOf(p, c);
            if (theirs == null) continue;
            theirs = new ArrayList<>(theirs);
            if (Franchise.SERIES.equals(c[0])) java.util.Collections.reverse(theirs);      // a series is in release order
            sources.add(theirs);
            names.add(c[2]);
        }
        for (int s = 0; s < sources.size(); s++) {
            List<String[]> theirs = sources.get(s);
            if (whoMade.size() > 2000) whoMade.clear();
            for (String[] t : theirs) if (!whoMade.containsKey(t[3])) whoMade.put(t[3], names.get(s));
            List<String[]> mine = new ArrayList<>();
            for (String[] t : theirs) {
                if (mine.size() >= 6 || seen.contains(t[3]) || (Library.flags(p, t[3]) & (Library.WATCHED | Library.DISLIKED)) != 0) continue;
                seen.add(t[3]);
                mine.add(t.length > 6 ? java.util.Arrays.copyOf(t, 6) : t);
            }
            each.add(mine);
        }
        // Up to six from each person, taken in turns (one from each, then a second from each...) so that with
        // many people followed, the last ones followed are not crowded out; 60 in all.
        List<String[]> all = new ArrayList<>();
        for (int round = 0; round < 6 && all.size() < 60; round++)
            for (List<String[]> mine : each) if (round < mine.size() && all.size() < 60) all.add(mine.get(round));
        out.put(PEOPLE, all);
    }

    /**
     * Refetches the titles from followed people and collections in the background (after following or unfollowing
     * one), then the recommendations, which now weigh them differently.
     */
    static void refreshPeople(final MainActivity a) {
        final SharedPreferences p = a.prefs();
        final String who = Profiles.current(a)[0];
        final int gen = generation, mine = ++picksGen;
        Ui.work(() -> {
            final Map<String, List<String[]>> got = new HashMap<>();
            try {
                fromPeople(p, got);
                recommend(p, got);                        // mixes in from the list just fetched
            } catch (Exception e) {
                Log.w(TAG, "people failed: " + e.getClass().getSimpleName());
            }
            a.runOnUiThread(() -> {
                if (!stillFor(a, who, gen)) return;        // begun under another profile: its titles are dropped
                if (mine != picksGen) got.remove(PICKS);   // a newer list of recommendations is coming
                else if (got.containsKey(PICKS)) got.put(PICKS, unmarked(p, got.get(PICKS)));
                cache.putAll(got);
                save(p, who);
                a.picksChanged();
            });
        });
    }

    /**
     * Every title in the lists Watch Next is showing right now, each with the list it sits in: PICKS, PEOPLE,
     * or a chart's own key. A copy, safe to read from another thread.
     */
    static List<Object[]> shown() {
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                List<Object[]> out = new ArrayList<>();
                for (Map.Entry<String, List<String[]>> e : new HashMap<>(cache).entrySet()) {
                    if (e.getValue() == null) continue;
                    for (String[] t : new ArrayList<>(e.getValue())) out.add(new Object[]{t, e.getKey()});
                }
                return out;
            } catch (java.util.ConcurrentModificationException changing) {
                // the lists were being refreshed at that instant: read them again
            }
        }
        return new ArrayList<>();
    }

    // ---- runtimes: asked for with every list, kept apart from the lists (the newest 800 titles) ------------------

    private static final Map<String, Integer> minutes = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Integer>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > 3000;
        }
    });

    /** Whether the saved runtimes and pictures were read back in this run (once, before anything saves them). */
    private static boolean storesRestored;

    /** How many seasons each series has, as the lists said; kept like the runtimes. */
    private static final Map<String, Integer> seasonCount = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Integer>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > 3000;
        }
    });

    /** The month each title came out, "2022-04", as the lists said; kept like the runtimes. */
    private static final Map<String, String> releasedIn = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 3000;
        }
    });
    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};

    static void noteReleased(String id, String date) {
        if (id != null && !id.isEmpty() && date != null && date.length() >= 7 && date.charAt(4) == '-') releasedIn.put(id, date.substring(0, 7));
    }

    /**
     * When a title came out, for showing: "Apr 2022" when its month is known and agrees with `year`, else the year
     * as it is. Only for the eye: matching and searches keep using the plain year.
     */
    static String released(String id, String year) {
        return releasedWords(id == null ? null : releasedIn.get(id), year);
    }

    static String releasedWords(String month, String year) {
        if (year == null) year = "";
        if (month == null || month.length() < 7 || (!year.isEmpty() && !month.startsWith(year))) return year;
        try {
            int m = Integer.parseInt(month.substring(5, 7));
            return m < 1 || m > 12 ? year : MONTHS[m - 1] + " " + month.substring(0, 4);
        } catch (NumberFormatException e) {
            return year;
        }
    }

    static void noteSeasons(String id, int n) {
        if (id != null && id.startsWith("ts") && n > 0) seasonCount.put(id, n);
    }

    /** "5 seasons  ·  62 episodes", either part left out when unknown; "" when both are. */
    static String seasonWords(int seasons, int episodes) {
        String s = seasons <= 0 ? "" : seasons == 1 ? "1 season" : seasons + " seasons";
        String e = episodes <= 0 ? "" : episodes == 1 ? "1 episode" : episodes + " episodes";
        return s.isEmpty() ? e : e.isEmpty() ? s : s + "   \u00B7   " + e;
    }

    /** "5 seasons" or "1 season" for a series; "" for a film or when not known. */
    static String seasons(String id) {
        Integer n = id == null ? null : seasonCount.get(id);
        return n == null ? "" : n == 1 ? "1 season" : n + " seasons";
    }

    static void noteMinutes(String id, int m) {
        if (id != null && !id.isEmpty() && m > 0) minutes.put(id, m);
    }

    /** "1h 52m" for a film, "45m episodes" for a series; "" when not known. */
    static String runtime(String id) {
        Integer m = id == null ? null : minutes.get(id);
        return m == null ? "" : runtimeWords(m, id.startsWith("ts"));
    }

    static String runtimeWords(int m, boolean series) {
        if (m <= 0) return "";
        String t = m >= 60 ? m / 60 + "h" + (m % 60 > 0 ? " " + m % 60 + "m" : "") : m + "m";
        return series ? t + " episodes" : t;
    }

    private static void saveMinutes(SharedPreferences p) {
        StringBuilder w = new StringBuilder();
        synchronized (wide) {
            for (java.util.Map.Entry<String, String> e : wide.entrySet())
                w.append(w.length() > 0 ? "\n" : "").append(e.getKey()).append(' ').append(e.getValue().replace("https://images.justwatch.com", ""));
        }
        p.edit().putString("chart_wide", w.toString()).apply();
        StringBuilder b = new StringBuilder();
        synchronized (minutes) {
            for (Map.Entry<String, Integer> e : minutes.entrySet()) b.append(b.length() > 0 ? "," : "").append(e.getKey()).append(':').append(e.getValue());
        }
        StringBuilder sn = new StringBuilder();
        synchronized (seasonCount) {
            for (Map.Entry<String, Integer> e : seasonCount.entrySet()) sn.append(sn.length() > 0 ? "," : "").append(e.getKey()).append(':').append(e.getValue());
        }
        StringBuilder rl = new StringBuilder();
        synchronized (releasedIn) {
            for (Map.Entry<String, String> e : releasedIn.entrySet()) rl.append(rl.length() > 0 ? "," : "").append(e.getKey()).append(':').append(e.getValue());
        }
        p.edit().putString("chart_minutes", b.toString()).putString("chart_seasons", sn.toString()).putString("chart_released", rl.toString()).apply();
    }

    private static void restoreMinutes(SharedPreferences p) {
        for (String one : p.getString("chart_wide", "").split("\n")) {
            int sp = one.indexOf(' ');
            if (sp <= 0) continue;
            String u = one.substring(sp + 1);
            String key = one.substring(0, sp);
            if (!wide.containsKey(key)) wide.put(key, u.isEmpty() ? "" : "https://images.justwatch.com" + u);
        }
        for (String one : p.getString("chart_minutes", "").split(",")) {
            int c = one.indexOf(':');
            if (c <= 0) continue;
            try {
                String key = one.substring(0, c);
                if (!minutes.containsKey(key)) minutes.put(key, Integer.parseInt(one.substring(c + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private static void restoreSeasons(SharedPreferences p) {
        for (String one : p.getString("chart_released", "").split(",")) {
            int c = one.indexOf(':');
            if (c > 0 && !releasedIn.containsKey(one.substring(0, c))) noteReleased(one.substring(0, c), one.substring(c + 1));
        }
        for (String one : p.getString("chart_seasons", "").split(",")) {
            int c = one.indexOf(':');
            if (c <= 0) continue;
            try {
                String key = one.substring(0, c);
                if (!seasonCount.containsKey(key)) seasonCount.put(key, Integer.parseInt(one.substring(c + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /** Makes sure the saved lists (recommendations, titles from followed people) are in memory. */
    static synchronized void load(SharedPreferences p) {
        if (!cache.isEmpty()) return;
        restoreDates(p);
        for (Map.Entry<String, List<String[]>> e : parseLists(savedLists(p)).entrySet()) cache.putIfAbsent(e.getKey(), e.getValue());
    }

    static List<String[]> cached(String key) {
        return cache.get(key);
    }

    /** A series was opened in a streaming app from its page: remember when, for the pick-up reminder. */
    static void started(SharedPreferences p, String[] item) {
        if (!item[3].startsWith("ts")) return;
        try {
            JSONObject all = new JSONObject(p.getString("started", "{}"));
            all.put(item[3], new JSONArray().put(item[0]).put(item[1]).put(item[2]).put(item[3]).put(item[4])
                    .put(item.length > 5 ? item[5] : "").put(System.currentTimeMillis()).put(0));
            p.edit().putString("started", all.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /**
     * Series started from here two weeks ago or more and not marked watched. Each is offered for three days
     * from the first time it is shown, then never again.
     */
    static List<String[]> unfinished(SharedPreferences p) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONObject all = new JSONObject(p.getString("started", "{}"));
            long now = System.currentTimeMillis(), day = 24L * 3600_000;
            boolean changed = false;
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                JSONArray t = all.getJSONArray(it.next());
                long opened = t.getLong(6), nudged = t.getLong(7);
                if (now - opened < 14 * day || (nudged > 0 && now - nudged > 3 * day)) continue;
                if ((Library.flags(p, t.getString(3)) & Library.WATCHED) != 0) continue;
                if (nudged == 0) {
                    t.put(7, now);
                    changed = true;
                }
                out.add(new String[]{t.getString(0), t.getString(1), t.getString(2), t.getString(3), t.getString(4), t.getString(5)});
            }
            if (changed) p.edit().putString("started", all.toString()).apply();
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * Encore's list items for titles named by Wikidata, {IMDb id, name, date}, in the same order: each looked up by
     * its name and known by its IMDb id (see Franchise.match). Each has a seventh field, its certificate. Titles the
     * catalogue does not have are left out. Thirty to a request. Network call: off the main thread.
     */
    static List<String[]> byImdb(SharedPreferences p, List<String[]> wanted) throws Exception {
        return byImdb(p, wanted, new ArrayList<Integer>());
    }

    /** As above; `from` is filled with, for each title found, the place in `wanted` of what it was found for. */
    static List<String[]> byImdb(SharedPreferences p, List<String[]> wanted, List<Integer> from) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        List<String[]> out = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int start = 0; start < wanted.size(); start += 30) {
            List<String[]> part = wanted.subList(start, Math.min(wanted.size(), start + 30));
            StringBuilder q = new StringBuilder("query {");
            for (int i = 0; i < part.size(); i++)
                q.append(" m").append(i).append(": popularTitles(country: ").append(cc).append(", first: 4, filter: {searchQuery: ")
                        .append(JSONObject.quote(part.get(i)[1])).append("}) { edges { node { id ... on Show { totalSeasonCount } content(country: ")
                        .append(cc).append(", language: \"en\") { title originalReleaseYear originalReleaseDate runtime backdrops(profile: S1440, format: WEBP) { backdropUrl }")
                        .append(" scoring { tomatoMeter imdbScore } externalIds { imdbId } ageCertification } } } }");
            q.append(" }");
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                    new JSONObject().put("query", q.toString()).toString())).getJSONObject("data");
            for (int i = 0; i < part.size(); i++) {
                JSONObject list = data.optJSONObject("m" + i);
                JSONArray edges = list == null ? null : list.optJSONArray("edges");
                if (edges == null) continue;
                List<String[]> found = new ArrayList<>();
                for (int k = 0; k < edges.length(); k++) {
                    JSONObject c = edges.getJSONObject(k).getJSONObject("node").getJSONObject("content");
                    JSONObject ext = c.optJSONObject("externalIds");
                    found.add(new String[]{ext == null || ext.isNull("imdbId") ? "" : ext.optString("imdbId"), c.optString("title"),
                            c.isNull("originalReleaseYear") ? "" : String.valueOf(c.optInt("originalReleaseYear"))});
                }
                int at = Franchise.match(part.get(i)[0], part.get(i)[1], part.get(i)[2], found);
                if (at < 0) continue;
                JSONObject node = edges.getJSONObject(at).getJSONObject("node"), content = node.getJSONObject("content");
                String id = node.optString("id");
                if (ids.contains(id)) continue;
                ids.add(id);
                noteMinutes(id, content.optInt("runtime"));
                noteSeasons(id, node.optInt("totalSeasonCount"));
                noteBackdrop(id, content);
                // Seventh field its certificate, eighth the sub-series it is in (see Franchise.pickGroups).
                out.add(row(node, content, cc, content.isNull("ageCertification") ? "" : content.optString("ageCertification"),
                        part.get(i).length > 3 ? part.get(i)[3] : ""));
                from.add(start + i);
            }
        }
        return out;
    }

    /**
     * The IMDb id of the title named exactly `name` (letters and digits compared), a film or a series as `show`
     * says, or "" when the catalogue has none. For a re-release, which the catalogue lists without one. Network call.
     */
    static String imdbByName(SharedPreferences p, String name, boolean show) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        String q = "query { l: popularTitles(country: " + cc + ", first: 6, filter: {searchQuery: " + JSONObject.quote(name) + "})"
                + " { edges { node { id content(country: " + cc + ", language: \"en\") { title externalIds { imdbId } } } } } }";
        JSONArray edges = new JSONObject(post("https://apis.justwatch.com/graphql", new JSONObject().put("query", q).toString()))
                .getJSONObject("data").getJSONObject("l").getJSONArray("edges");
        String want = Franchise.plain(name);
        for (int i = 0; i < edges.length(); i++) {
            JSONObject node = edges.getJSONObject(i).getJSONObject("node"), content = node.getJSONObject("content");
            JSONObject ext = content.optJSONObject("externalIds");
            String imdb = ext == null || ext.isNull("imdbId") ? "" : ext.optString("imdbId");
            if (node.optString("id").startsWith("ts") == show && imdb.matches("tt\\d+") && Franchise.plain(content.optString("title")).equals(want)) return imdb;
        }
        return "";
    }

    /** Titles matching a name, most popular first, from every service. Network call: off the main thread. */
    static List<String[]> search(SharedPreferences p, String words) throws Exception {
        return search(p, words, false);
    }

    /**
     * As above; with `rated`, each title has a seventh field, its certificate, as a collection's titles do (a
     * child's profile shows a collection's titles by it: without it the catalogue's own series showed nothing there).
     */
    static List<String[]> search(SharedPreferences p, String words, boolean rated) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        String node = String.format(NODE, cc);
        if (rated) node = node.replace(" scoring {", " ageCertification scoring {");
        String q = "query { l: popularTitles(country: " + cc + ", first: 40, sortBy: POPULAR, filter: {searchQuery: "
                + JSONObject.quote(words) + (kid ? ", ageCertifications: [\"TV-Y\", \"TV-G\", \"G\", \"TV-Y7\"]" : "") + "})"
                + node + "}";
        JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                new JSONObject().put("query", q).toString())).getJSONObject("data");
        JSONArray edges = data.getJSONObject("l").getJSONArray("edges");
        List<Integer> src = new ArrayList<>();          // each kept title's own edge, so its rating is its own
        List<String[]> out = parse(edges, cc, src);
        if (!rated) return out;
        for (int i = 0; i < out.size(); i++) {
            JSONObject content = edges.getJSONObject(src.get(i)).getJSONObject("node").getJSONObject("content");
            String[] r = java.util.Arrays.copyOf(out.get(i), 7);
            r[6] = content.isNull("ageCertification") ? "" : content.optString("ageCertification");
            out.set(i, r);
        }
        return out;
    }

    /**
     * A handful of titles by name, each with its scores and its poster in one answer:
     * {title, year, tomato, id, country, imdb, poster address}. Network call: off the main thread.
     */
    static List<String[]> lookup(SharedPreferences p, String words) throws Exception {
        String cc = COUNTRY_IDS[mainCountry(p)];
        String q = "query { l: popularTitles(country: " + cc + ", first: 8, sortBy: POPULAR, filter: {searchQuery: " + JSONObject.quote(words) + "})"
                + " { edges { node { id content(country: " + cc + ", language: \"en\") { title originalReleaseYear originalReleaseDate posterUrl genres { shortName } scoring { tomatoMeter imdbScore } } } } } }";
        JSONArray edges = new JSONObject(post("https://apis.justwatch.com/graphql", new JSONObject().put("query", q).toString()))
                .getJSONObject("data").getJSONObject("l").getJSONArray("edges");
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < edges.length(); i++) {
            JSONObject node = edges.getJSONObject(i).getJSONObject("node"), content = node.getJSONObject("content");
            // Its genres by name ("Action, Drama"), for the IPTV Genre filter.
            StringBuilder gs = new StringBuilder();
            JSONArray gl = content.optJSONArray("genres");
            for (int g = 0; gl != null && g < gl.length(); g++) {
                JSONObject one = gl.optJSONObject(g);
                String name = one == null ? null : genreName(one.optString("shortName"));
                if (name != null) gs.append(gs.length() > 0 ? ", " : "").append(name);
            }
            out.add(row(node, content, cc,
                    content.isNull("posterUrl") ? "" : "https://images.justwatch.com" + content.optString("posterUrl").replace("{profile}", "s332").replace("{format}", "webp"),
                    gs.toString()));
        }
        return out;
    }

    /** A JustWatch genre code ("act") as its name ("Action"); null if not known. */
    static String genreName(String code) {
        for (String[] g : GENRES) if (g[0].equals(code)) return g[1];
        return null;
    }

    /** How many titles are fetched for each list on the page, and for a list's own "See all" page. */
    static final int FULL = 30, SEE_ALL = 100;
    /** The most titles one request may ask for (the source refuses more). */
    private static final int PAGE = 100;

    /** True for the all-time lists (IMDb Top 1000 and the like): their See all reads further down the list. */
    static boolean allTime(String[] cat) {
        return cat[0].startsWith("imdb_") || cat[0].startsWith("rt_");
    }

    /** The Rotten Tomatoes lists in Tomatometer order (the best IMDb score first among equals); others as they are. */
    static List<String[]> byTomato(String listId, List<String[]> titles) {
        if (!listId.startsWith("rt_")) return titles;
        List<String[]> out = new ArrayList<>(titles);
        java.util.Collections.sort(out, (x, y) -> tomato(y) - tomato(x));       // a stable sort: equals keep their order
        return out;
    }

    private static int tomato(String[] t) {
        try {
            return t[2].isEmpty() ? 0 : Integer.parseInt(t[2]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * `n` titles from a list, half films and half series as far as both kinds go, taken in turn from the top of
     * each so the best of both come first. A list of one kind comes back as its first `n`.
     */
    static List<String[]> balanced(List<String[]> all, int n) {
        List<String[]> films = new ArrayList<>(), shows = new ArrayList<>(), out = new ArrayList<>();
        for (String[] t : all) (isSeries(t) ? shows : films).add(t);
        int f = Math.min(films.size(), Math.max(n - n / 2, n - shows.size()));
        int sh = Math.min(shows.size(), n - f);
        boolean showFirst = !all.isEmpty() && isSeries(all.get(0));
        for (int i = 0; i < Math.max(f, sh); i++) {
            if (showFirst && i < sh) out.add(shows.get(i));
            if (i < f) out.add(films.get(i));
            if (!showFirst && i < sh) out.add(shows.get(i));
        }
        return out;
    }

    /**
     * The long version of one list in one country, for its "See all" page. A list of both kinds is asked for as
     * films and as series apart (a hundred of each), so the page can be half and half: asked for together, the
     * most popular hundred were mostly series. An all-time list is read further down, up to its thousandth title,
     * until there are enough the viewer has not watched. Network calls: off the main thread.
     */
    static List<String[]> full(SharedPreferences p, int c, String[] cat) throws Exception {
        String cc = COUNTRY_IDS[c], args = args(p, c, cat), node = String.format(NODE, cc);
        List<String[]> out = new ArrayList<>();
        String iso = languageOf(cat);
        if (iso != null) {
            // A language list: the three hundred most popular titles made where it is spoken, those in it kept.
            String ln = String.format(LANG_NODE, cc, cc);
            StringBuilder q = new StringBuilder("query {");
            for (int page = 0; page < 3; page++)
                q.append(" p").append(page).append(": popularTitles(country: ").append(cc).append(", first: ").append(PAGE)
                        .append(", offset: ").append(page * PAGE).append(", ").append(args).append(')').append(ln);
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                    new JSONObject().put("query", q.append('}').toString()).toString())).getJSONObject("data");
            for (int page = 0; page < 3; page++) {
                JSONObject l = data.optJSONObject("p" + page);
                if (l != null) out.addAll(inLanguage(l.getJSONArray("edges"), cc, iso, SEE_ALL));
            }
            return out;
        }
        if (!args.contains("objectTypes")) {
            String films = args.replace("filter: {", "filter: {objectTypes: [MOVIE], "), shows = args.replace("filter: {", "filter: {objectTypes: [SHOW], ");
            String q = "query { m: popularTitles(country: " + cc + ", first: " + PAGE + ", " + films + ")" + node
                    + " s: popularTitles(country: " + cc + ", first: " + PAGE + ", " + shows + ")" + node + "}";
            JSONObject data = new JSONObject(post("https://apis.justwatch.com/graphql",
                    new JSONObject().put("query", q).toString())).getJSONObject("data");
            List<String[]> m = parse(data.getJSONObject("m").getJSONArray("edges"), cc), sh = parse(data.getJSONObject("s").getJSONArray("edges"), cc);
            for (int i = 0; i < Math.max(m.size(), sh.size()); i++) {       // in turn, so either kind's best come first
                if (i < m.size()) out.add(m.get(i));
                if (i < sh.size()) out.add(sh.get(i));
            }
            return out;
        }
        int pages = allTime(cat) ? 10 : 1;
        for (int page = 0; page < pages; page++) {
            String q = "query { l: popularTitles(country: " + cc + ", first: " + PAGE + ", offset: " + page * PAGE + ", " + args + ")" + node + "}";
            List<String[]> got;
            try {
                got = parse(new JSONObject(post("https://apis.justwatch.com/graphql",
                        new JSONObject().put("query", q).toString())).getJSONObject("data").getJSONObject("l").getJSONArray("edges"), cc);
            } catch (Exception e) {
                if (page == 0) throw e;
                break;                               // a later page failing leaves what there is
            }
            out.addAll(got);
            if (got.size() < PAGE || Library.unwatched(p, out).size() >= SEE_ALL) break;
        }
        return byTomato(cat[0], out);
    }

    private static String post(String address, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", "Mozilla/5.0");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
            try (InputStream in = c.getInputStream()) {
                return new String(Kit.readCapped(in, 8_000_000), "UTF-8");   // a list page is well under 1 MB
            }
        } finally {
            c.disconnect();
        }
    }

    private static void save(SharedPreferences p, String who) {
        try {
            JSONObject all = new JSONObject();
            for (Map.Entry<String, List<String[]>> e : cache.entrySet()) {
                JSONArray arr = new JSONArray();
                for (String[] t : e.getValue()) arr.put(new JSONArray().put(t[0]).put(t[1]).put(t[2]).put(t[3]).put(t[4]).put(t.length > 5 ? t[5] : ""));
                all.put(e.getKey(), arr);
            }
            // The lists go to a file of their own (written off the main thread): only its name stays in the
            // settings, which Android holds whole in memory and writes whole again on every change.
            final String text = all.toString();
            java.io.File f = Connections.Kept.file(listsFile(who));
            if (f == null) {
                p.edit().putString("charts_cache5", text).putLong("charts_at5", fetchedAt).apply();
            } else {
                Connections.Kept.later(f.getName(), () -> text);
                p.edit().putString("charts_file", f.getPath()).putLong("charts_at5", fetchedAt).remove("charts_cache5").apply();
            }
            saveMinutes(p);
        } catch (Exception e) {
            Log.w(TAG, "save failed: " + e.getClass().getSimpleName());
        }
    }

    /** The file profile `who`'s lists are kept in. */
    static String listsFile(String who) {
        return "charts-" + who + ".json";
    }

    /** The saved lists' text: from their file, or from the settings where an older version kept them; null for none. */
    private static String savedLists(SharedPreferences p) {
        String path = p.getString("charts_file", null);
        if (path != null) {
            try (java.io.InputStream in = new java.io.FileInputStream(path)) {
                String t = new String(Kit.readCapped(in, 16_000_000), "UTF-8");
                if (!t.isEmpty()) return t;
            } catch (Exception ignored) {                // gone with the cache: the next refresh writes it again
            }
        }
        return p.getString("charts_cache5", null);
    }

    /**
     * The lists kept on the stick, read and parsed in the background: they were parsed on the main thread as the
     * home screen first showed. When they come, any list a refresh has not brought meanwhile is put in place, and
     * what shows them (Tonight, an open Encore page still waiting) is drawn once more. Lists an older version kept
     * in the settings move to their file.
     */
    private static void restore(final MainActivity a, final SharedPreferences p) {
        restoreDates(p);
        final int gen = generation;
        final String who = Profiles.current(a)[0];
        restoring = true;
        Ui.work(() -> {
            final String text = savedLists(p);
            final Map<String, List<String[]>> got = parseLists(text);
            a.runOnUiThread(() -> {
                restoring = false;
                if (gen != generation) return;
                if (got.isEmpty()) {
                    // The saved lists are gone (the app stopped before their file was written, or the cache was
                    // cleared) though their date looks fresh: fetch them now rather than show empty rows for an hour.
                    if (cache.isEmpty() && fetchedAt != 0) {
                        fetchedAt = 0;
                        update(a, false);
                    }
                    return;
                }
                boolean was = cache.isEmpty();
                for (Map.Entry<String, List<String[]>> e : got.entrySet()) cache.putIfAbsent(e.getKey(), e.getValue());
                java.io.File f = Connections.Kept.file(listsFile(who));
                if (p.contains("charts_cache5") && f != null) {
                    Connections.Kept.later(f.getName(), () -> text);
                    p.edit().putString("charts_file", f.getPath()).remove("charts_cache5").apply();
                }
                a.picksChanged();                      // Tonight, which may name a recommendation
                if (was && a.today != null) a.today.render();
            });
        });
    }

    /** The lists of a saved text ({key: [[title, …], …]}); empty when there is none or it cannot be read. */
    static Map<String, List<String[]>> parseLists(String text) {
        Map<String, List<String[]>> out = new HashMap<>();
        if (text == null || text.isEmpty()) return out;
        try {
            JSONObject all = new JSONObject(text);
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONArray arr = all.getJSONArray(k);
                List<String[]> titles = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONArray t = arr.getJSONArray(i);
                    titles.add(new String[]{t.getString(0), t.getString(1), t.getString(2), t.getString(3), t.getString(4), t.optString(5)});
                }
                out.put(k, titles);
            }
        } catch (Exception e) {
            Log.w(TAG, "restore failed: " + e.getClass().getSimpleName());
            out.clear();
        }
        return out;
    }

    private static void restoreDates(SharedPreferences p) {
        try {
            p.edit().remove("charts_cache").remove("charts_at").remove("charts_cache2").remove("charts_at2")
                    .remove("charts_cache3").remove("charts_at3")
                    .remove("charts_cache4").remove("charts_at4").apply();   // older formats
            fetchedAt = p.getLong("charts_at5", 0);
            if (!storesRestored) {
                storesRestored = true;
                restoreMinutes(p);
                restoreSeasons(p);
            }
        } catch (Exception e) {
            Log.w(TAG, "restore failed: " + e.getClass().getSimpleName());
        }
    }
}
