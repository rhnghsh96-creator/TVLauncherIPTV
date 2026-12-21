package com.gathin.tvhome;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "Smart lists": words typed in the search ("best animated rotten tomatoes", "90s sci-fi imdb 8", "short comedies
 * on netflix") read as a list to make, not a title to find. All of it is worked out here on the stick, from a
 * fixed list of words: no AI service is asked. The list itself is one JustWatch request, like the Movies page's.
 *
 * What the source can and cannot do (checked by hand against it, Nov 2026): it filters by genre (any of those
 * given, not all), subgenre, production country, release year, runtime, certificate, IMDb score and votes,
 * Tomatometer and service; it has no filter by language or by awards, and cannot sort by Tomatometer (so those
 * lists are fetched best IMDb score first above a Tomatometer floor and put in Tomatometer order here). Sorting by
 * release year brings unknown and unreleased titles first, so "new" is the newest years, most popular first.
 */
final class SmartSearch {

    static final int BOTH = 0, FILMS = 1, SERIES = 2;
    static final String POPULAR = "POPULAR", TRENDING = "TRENDING", IMDB = "IMDB_SCORE", TOMATO = "TOMATO";
    /** "Family", "kids": rated for all ages. A child's profile gets its own, narrower set (as Charts.search does). */
    static final String[] ALL_AGES = {"G", "PG", "TV-G", "TV-Y", "TV-Y7", "TV-PG"};
    static final String[] KID_AGES = {"TV-Y", "TV-G", "G", "TV-Y7"};
    /** How many titles a smart list holds. */
    static final int MOST = 100;

    /** What the words asked for. Zero (or empty) means "not asked". */
    static final class Filter {
        int types = BOTH;
        final Set<String> genres = new LinkedHashSet<>(), subgenres = new LinkedHashSet<>(), countries = new LinkedHashSet<>();
        /** Service names as in Charts.SERVICES ("Netflix"), or MINE for the services switched on. */
        final Set<String> services = new LinkedHashSet<>();
        double imdbMin;
        int tomatoMin, yearMin, yearMax, runMin, runMax;
        boolean family, awards, newest;
        /** The year the words were read in ("this year", "new"). */
        int year;
        String sort = POPULAR;
        /** Words not understood, looked for in the titles (searchQuery); "" when none. */
        String words = "";
        /** Which country's name reads in the heading ("Korean"), or "". */
        String countryWord = "";
        /** The subgenre's name for the heading ("romcom"), or "". */
        String subgenreWord = "";
    }

    static final String MINE = "*mine*";

    private SmartSearch() {
    }

    // ---- the words ------------------------------------------------------------------------------------

    /** Phrases read as one word before the words are split. Longest first where one holds another. */
    private static final String[][] PHRASES = {
            {"rotten tomatoes", "rt"}, {"rotten tomato", "rt"}, {"tomato meter", "rt"}, {"tomatometer", "rt"},
            {"certified fresh", "certfresh"}, {"science fiction", "scifi"}, {"sci fi", "scifi"}, {"sci-fi", "scifi"},
            {"romantic comedies", "romcom"}, {"romantic comedy", "romcom"}, {"rom coms", "romcom"}, {"rom com", "romcom"},
            {"rom-coms", "romcom"}, {"rom-com", "romcom"}, {"romcoms", "romcom"},
            {"horror comedies", "horrorcomedy"}, {"horror comedy", "horrorcomedy"},
            {"action comedies", "actioncomedy"}, {"action comedy", "actioncomedy"},
            {"psychological thrillers", "psychthriller"}, {"psychological thriller", "psychthriller"},
            {"based on a true story", "truestory"}, {"based on true stories", "truestory"}, {"true stories", "truestory"},
            {"true story", "truestory"}, {"space opera", "spaceopera"}, {"post apocalyptic", "postapoc"},
            {"post-apocalyptic", "postapoc"}, {"found footage", "foundfootage"}, {"dark fantasy", "darkfantasy"},
            {"top rated", "toprated"}, {"top-rated", "toprated"}, {"highest rated", "toprated"}, {"best rated", "toprated"},
            {"highly rated", "highlyrated"}, {"well rated", "highlyrated"}, {"critically acclaimed", "acclaimed"},
            {"most popular", "popular"}, {"most watched", "popular"}, {"all time", ""}, {"of all time", ""},
            {"on my services", "myservices"}, {"on my apps", "myservices"}, {"my services", "myservices"},
            {"my apps", "myservices"}, {"i have", "myservices"}, {"i can watch", "myservices"},
            {"this year", "thisyear"}, {"last year", "lastyear"}, {"past year", "lastyear"},
            {"tv shows", "series"}, {"tv series", "series"}, {"tv show", "series"}, {"k-dramas", "kdrama"},
            {"k-drama", "kdrama"}, {"k dramas", "kdrama"}, {"k drama", "kdrama"}, {"kdramas", "kdrama"},
            {"hong kong", "hongkong"}, {"family friendly", "family"}, {"family-friendly", "family"},
            {"all ages", "family"}, {"for kids", "family"}, {"for children", "family"}, {"for the family", "family"},
            {"prime video", "prime"}, {"amazon prime", "prime"}, {"disney plus", "disney"}, {"disney+", "disney"},
            {"hbo max", "hbo"}, {"apple tv+", "appletv"}, {"apple tv", "appletv"}, {"paramount plus", "paramount"},
            {"paramount+", "paramount"}, {"jio hotstar", "hotstar"}, {"jiohotstar", "hotstar"}, {"bbc iplayer", "iplayer"},
            {"now tv", "nowtv"}, {"less than", "under"}, {"shorter than", "under"}, {"no longer than", "under"},
            {"at most", "under"}, {"more than", "over"}, {"longer than", "over"}, {"at least", "over"},
            {"and up", "+"}, {"and above", "+"}, {"or higher", "+"}, {"or more", "+"}, {"or better", "+"},
            {"and over", "+"}, {"academy award", "oscar"}, {"academy awards", "oscar"}, {"award winning", "oscar"},
            {"award-winning", "oscar"}, {"must see", "best"}, {"must-see", "best"}, {"must watch", "best"},
            {"must-watch", "best"}, {"what's hot", "trending"}, {"right now", ""}, {"show me", ""},
    };

    /** {word, genre code}: JustWatch's own genre codes, as Charts uses them. */
    private static final String[][] GENRE_WORDS = {
            {"action", "act"}, {"adventure", "act"}, {"adventures", "act"},
            {"animated", "ani"}, {"animation", "ani"}, {"cartoon", "ani"}, {"cartoons", "ani"}, {"anime", "ani"},
            {"comedy", "cmy"}, {"comedies", "cmy"}, {"funny", "cmy"}, {"comic", "cmy"},
            {"crime", "crm"}, {"gangster", "crm"}, {"gangsters", "crm"}, {"mafia", "crm"},
            {"documentary", "doc"}, {"documentaries", "doc"}, {"docs", "doc"}, {"docuseries", "doc"},
            {"drama", "drm"}, {"dramas", "drm"}, {"european", "eur"},
            {"fantasy", "fnt"}, {"horror", "hrr"}, {"scary", "hrr"}, {"spooky", "hrr"}, {"frightening", "hrr"},
            {"history", "hst"}, {"historical", "hst"}, {"music", "msc"}, {"musical", "msc"}, {"musicals", "msc"},
            {"concert", "msc"}, {"concerts", "msc"}, {"reality", "rly"}, {"romance", "rma"}, {"romantic", "rma"},
            {"love", "rma"}, {"scifi", "scf"}, {"sport", "spt"}, {"sports", "spt"},
            {"thriller", "trl"}, {"thrillers", "trl"}, {"suspense", "trl"}, {"mystery", "trl"}, {"mysteries", "trl"},
            {"war", "war"}, {"western", "wsn"}, {"westerns", "wsn"},
    };

    /** {word, subgenre code, its name in the heading}: narrower kinds the source files titles under. */
    private static final String[][] SUBGENRE_WORDS = {
            {"romcom", "coro", "romcom"}, {"horrorcomedy", "cohc", "horror comedy"}, {"actioncomedy", "coac", "action comedy"},
            {"psychthriller", "psch", "psychological thriller"}, {"truestory", "dbts", "true story"},
            {"spaceopera", "scsw", "space opera"}, {"postapoc", "spaw", "post-apocalyptic"},
            {"foundfootage", "hoff", "found footage"}, {"darkfantasy", "fadf", "dark fantasy"},
            {"superhero", "acsm", "superhero"}, {"superheroes", "acsm", "superhero"}, {"zombie", "sciz", "zombie"},
            {"zombies", "sciz", "zombie"}, {"heist", "thhm", "heist"}, {"heists", "thhm", "heist"},
            {"spy", "cssa", "spy"}, {"spies", "cssa", "spy"}, {"espionage", "cssa", "spy"},
            {"slasher", "hosl", "slasher"}, {"slashers", "hosl", "slasher"}, {"biopic", "drbi", "biopic"},
            {"biopics", "drbi", "biopic"}, {"sitcom", "sitc", "sitcom"}, {"sitcoms", "sitc", "sitcom"},
            {"cyberpunk", "sccy", "cyberpunk"}, {"christmas", "holi", "Christmas"}, {"holiday", "holi", "holiday"},
            {"courtroom", "ccld", "courtroom"},
    };

    /** {word, production countries, the adjective in the heading}. The source has no language filter. */
    private static final String[][] COUNTRY_WORDS = {
            {"korean", "KR", "Korean"}, {"korea", "KR", "Korean"}, {"kdrama", "KR", "Korean"},
            {"japanese", "JP", "Japanese"}, {"japan", "JP", "Japanese"}, {"anime", "JP", "Japanese"},
            {"indian", "IN", "Indian"}, {"bollywood", "IN", "Indian"}, {"hindi", "IN", "Indian"}, {"tamil", "IN", "Indian"},
            {"telugu", "IN", "Indian"}, {"malayalam", "IN", "Indian"}, {"british", "GB", "British"}, {"uk", "GB", "British"},
            {"french", "FR", "French"}, {"spanish", "ES", "Spanish"}, {"german", "DE", "German"},
            {"italian", "IT", "Italian"}, {"chinese", "CN", "Chinese"}, {"hongkong", "HK", "Hong Kong"},
            {"turkish", "TR", "Turkish"}, {"mexican", "MX", "Mexican"}, {"danish", "DK", "Danish"},
            {"swedish", "SE", "Swedish"}, {"norwegian", "NO", "Norwegian"}, {"scandinavian", "SE,NO,DK", "Scandinavian"},
            {"nordic", "SE,NO,DK,FI,IS", "Nordic"}, {"australian", "AU", "Australian"}, {"canadian", "CA", "Canadian"},
            {"american", "US", "American"}, {"hollywood", "US", "American"}, {"thai", "TH", "Thai"},
            {"brazilian", "BR", "Brazilian"}, {"irish", "IE", "Irish"},
    };

    /** {word, service name as in Charts.SERVICES}. Words that are also everyday words count only after "on". */
    private static final String[][] SERVICE_WORDS = {
            {"netflix", "Netflix"}, {"prime", "Prime Video"}, {"amazon", "Prime Video"}, {"disney", "Disney+"},
            {"hulu", "Hulu"}, {"hbo", "HBO Max"}, {"appletv", "Apple TV"}, {"peacock", "Peacock"},
            {"paramount", "Paramount+"}, {"hotstar", "JioHotstar"}, {"zee5", "Zee5"}, {"iplayer", "BBC iPlayer"},
            {"bbc", "BBC iPlayer"}, {"nowtv", "Now"}, {"crave", "Crave"},
    };
    private static final String[][] SERVICE_AFTER_ON = {{"max", "HBO Max"}, {"apple", "Apple TV"}, {"stan", "Stan"},
            {"binge", "Binge"}, {"zee", "Zee5"}};

    private static final Set<String> FILM_WORDS = set("film", "films", "movie", "movies", "flick", "flicks", "cinema");
    private static final Set<String> SERIES_WORDS = set("series", "show", "shows", "tv", "miniseries", "kdrama",
            "docuseries", "sitcom", "sitcoms", "seasons", "episodes");
    private static final Set<String> BEST_WORDS = set("best", "top", "greatest", "finest", "toprated", "essential", "essentials");
    private static final Set<String> FAMILY_WORDS = set("family", "kids", "kid", "children", "childrens", "child");
    private static final Set<String> NEW_WORDS = set("new", "newest", "latest", "recent", "fresh-out");
    private static final Set<String> OLD_WORDS = set("classic", "classics", "old", "vintage", "oldies");
    private static final Set<String> AWARD_WORDS = set("oscar", "oscars", "award", "awards", "winning", "winner",
            "winners", "nominated", "nominees", "academy");
    /** Words that carry nothing by themselves. */
    private static final Set<String> FILLER = set("the", "a", "an", "of", "in", "on", "for", "with", "and", "or", "to",
            "me", "some", "any", "all", "ever", "from", "about", "that", "are", "is", "watch", "watching", "something",
            "find", "list", "lists", "give", "get", "want", "good", "great", "score", "scores", "rating", "ratings",
            "rated", "stars", "star", "than", "+", "plus", "up", "higher", "made", "i", "my", "please", "streaming",
            "streamable", "available", "only", "time", "picks", "titles", "stuff", "things", "what", "which", "to",
            "between", "during", "decade", "era", "minimum", "min.", "over", "under", "above", "below", "at", "least",
            "before", "after", "since", "pre", "post", "until", "minutes", "minute", "mins", "min", "hours", "hour");

    /**
     * Names that read like a list but are titles ("Scary Movie", "Top Gun", "Family Guy"): typed alone they are
     * a title search. The pane also checks the catalogue's own first answer (see SearchOverlay).
     */
    private static final Set<String> TITLES = set("top gun", "top gun maverick", "scary movie", "scary movies",
            "short circuit", "family guy", "modern family", "the family", "old", "fresh", "new girl", "the new pope",
            "best in show", "the best of me", "inside out", "true detective", "war of the worlds", "the war",
            "the crime", "true romance", "love actually", "the holiday", "a christmas story", "christmas vacation",
            "the classic", "the mummy", "the sports", "cinema paradiso", "the documentary", "the comedy",
            "the thriller", "the musical", "the western", "family plot", "the family man", "the boys",
            "the best years of our lives", "top secret", "top five", "short term 12", "long shot", "the long walk",
            "the new mutants", "love", "spy", "spy kids", "heist", "space jam", "superhero movie", "the oscars", "oscar",
            "drama", "the drama", "the action", "the reality", "the kids are alright", "family man");

    private static Set<String> set(String... w) {
        return new java.util.HashSet<>(Arrays.asList(w));
    }

    /** As below, for this year. */
    static Filter parse(String words) {
        return parse(words, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR));
    }

    /**
     * The list the words ask for, or null when they are a title search: nothing in them was understood, they
     * name a known title, or the only words understood were vague ones ("best", "new") beside a name.
     */
    static Filter parse(String words, int year) {
        if (words == null) return null;
        String s = " " + words.toLowerCase(Locale.US).replace('’', '\'').replaceAll("[\"!?,;:()]", " ")
                .replaceAll("\\s+", " ").trim() + " ";
        String bare = s.trim();
        if (bare.length() < 3 || TITLES.contains(bare) || bare.matches("(19|20)\\d\\d")) return null;
        for (String[] ph : PHRASES) s = s.replace(" " + ph[0] + " ", " " + ph[1] + " ");
        // "8+" and "90%" stay one token; "8 +" becomes "8+".
        s = s.replaceAll("(\\d) \\+", "$1+").replaceAll("\\s+", " ").trim();
        String[] t = s.isEmpty() ? new String[0] : s.split(" ");
        Filter f = new Filter();
        f.year = year;
        boolean strong = false, weak = false, typed = false, best = false;
        String sortWord = null;                       // an explicit sort: TOMATO, POPULAR or TRENDING
        List<String> left = new ArrayList<>();
        for (int i = 0; i < t.length; i++) {
            String w = t[i], prev = i > 0 ? t[i - 1] : "", next = i + 1 < t.length ? t[i + 1] : "";
            if (w.isEmpty()) continue;
            if (w.equals("imdb")) {
                int at = numberAfter(t, i);
                Double n = at < 0 ? null : number(t[at]);
                if (n != null && n > 0 && n <= 10) {
                    f.imdbMin = n;
                    t[at] = "";
                } else if (sortWord == null) sortWord = IMDB;
                strong = true;
                continue;
            }
            if (w.equals("rt") || w.equals("tomatoes") || w.equals("critics") || w.equals("critic")) {
                int at = numberAfter(t, i);
                Double n = at < 0 ? null : number(t[at]);
                if (n != null && n >= 10 && n <= 100) {
                    f.tomatoMin = n.intValue();
                    t[at] = "";
                }
                sortWord = TOMATO;
                strong = true;
                continue;
            }
            if (w.equals("certfresh") || w.equals("fresh")) {
                f.tomatoMin = Math.max(f.tomatoMin, 75);
                strong = true;
                continue;
            }
            if (w.equals("acclaimed")) {
                f.tomatoMin = Math.max(f.tomatoMin, 90);
                strong = true;
                continue;
            }
            if (w.equals("highlyrated")) {
                f.imdbMin = Math.max(f.imdbMin, 7);
                best = true;
                strong = true;
                continue;
            }
            if ((w.equals("rated") || w.equals("score") || w.equals("rating")) && numberAfter(t, i) == i + 1) {
                Double n = number(next);
                if (n != null && n > 0 && n <= 10) {
                    f.imdbMin = n;
                    t[i + 1] = "";
                    strong = true;
                    continue;
                }
            }
            if (AWARD_WORDS.contains(w)) {
                f.awards = true;
                strong = true;
                continue;
            }
            if (BEST_WORDS.contains(w)) {
                best = true;
                weak = true;
                continue;
            }
            if (w.equals("popular") || w.equals("hits")) {
                sortWord = sortWord == null ? POPULAR : sortWord;
                weak = true;
                continue;
            }
            if (w.equals("trending") || w.equals("hot") || w.equals("buzzing") || w.equals("hype")) {
                sortWord = TRENDING;
                weak = true;
                continue;
            }
            if (w.equals("thisyear")) {
                f.yearMin = year;
                f.yearMax = year;
                strong = true;
                continue;
            }
            if (w.equals("lastyear")) {
                f.yearMin = year - 1;
                f.yearMax = year - 1;
                strong = true;
                continue;
            }
            if (NEW_WORDS.contains(w)) {
                if (f.yearMin == 0) {
                    f.yearMin = year - 1;
                    f.yearMax = year;
                }
                f.newest = true;
                weak = true;
                continue;
            }
            if (OLD_WORDS.contains(w)) {
                f.yearMax = 1979;
                weak = true;
                continue;
            }
            int[] decade = decade(w);
            if (decade != null) {
                f.yearMin = decade[0];
                f.yearMax = decade[1];
                strong = true;
                continue;
            }
            java.util.regex.Matcher range = java.util.regex.Pattern.compile("((?:19|20)\\d\\d)-((?:19|20)\\d\\d)").matcher(w);
            if (range.matches()) {
                f.yearMin = Math.min(Integer.parseInt(range.group(1)), Integer.parseInt(range.group(2)));
                f.yearMax = Math.max(Integer.parseInt(range.group(1)), Integer.parseInt(range.group(2)));
                strong = true;
                continue;
            }
            if (w.matches("(19|20)\\d\\d")) {
                int y = Integer.parseInt(w);
                if (prev.equals("before") || prev.equals("pre")) f.yearMax = y - 1;
                else if (prev.equals("after") || prev.equals("post")) f.yearMin = y + 1;
                else if (prev.equals("since")) f.yearMin = y;
                else if ((next.equals("to") || next.equals("and") || next.equals("until")) && i + 2 < t.length && t[i + 2].matches("(19|20)\\d\\d")) {
                    int y2 = Integer.parseInt(t[i + 2]);
                    f.yearMin = Math.min(y, y2);
                    f.yearMax = Math.max(y, y2);
                    t[i + 2] = "";
                } else {
                    f.yearMin = y;
                    f.yearMax = y;
                }
                strong = true;
                continue;
            }
            Double n = number(w);
            if (n != null) {
                int minutes = minutes(n, next);
                if (minutes > 0) {
                    if (prev.equals("over")) f.runMin = minutes;
                    else f.runMax = minutes;                       // "under 90 minutes", and "90 minutes" alone
                    t[i + 1] = "";
                    strong = true;
                    continue;
                }
                if (w.endsWith("%") && n >= 10 && n <= 100) {
                    f.tomatoMin = n.intValue();
                    strong = true;
                    continue;
                }
                if (n > 0 && n <= 10 && (w.endsWith("+") || next.equals("+") || prev.equals("over") || prev.equals("above"))) {
                    f.imdbMin = n;
                    strong = true;
                    continue;
                }
                if (n >= 30 && (prev.equals("under") || prev.equals("over"))) {     // "comedies under 90": minutes
                    if (prev.equals("over")) f.runMin = n.intValue();
                    else f.runMax = n.intValue();
                    strong = true;
                }
                continue;                                         // any other number ("top 10") says nothing
            }
            if (w.equals("short") || w.equals("quick")) {
                f.runMax = 100;
                weak = true;
                continue;
            }
            if (w.equals("long") || w.equals("epic") || w.equals("epics") || w.equals("lengthy")) {
                f.runMin = 150;
                weak = true;
                continue;
            }
            if (FAMILY_WORDS.contains(w)) {
                f.family = true;
                weak = true;
                continue;
            }
            if (w.equals("myservices")) {
                f.services.add(MINE);
                strong = true;
                continue;
            }
            String service = lookup(SERVICE_WORDS, w);
            if (service == null && prev.equals("on")) service = lookup(SERVICE_AFTER_ON, w);
            if (service != null) {
                f.services.add(service);
                strong = true;
                continue;
            }
            // A country word may also be a genre or a kind ("anime": Japanese animation; "kdrama": Korean drama series).
            boolean took = false;
            for (String[] c : COUNTRY_WORDS) {
                if (!c[0].equals(w)) continue;
                f.countries.addAll(Arrays.asList(c[1].split(",")));
                if (f.countryWord.isEmpty()) f.countryWord = c[2];
                took = true;
            }
            for (String[] g : GENRE_WORDS) {
                if (!g[0].equals(w)) continue;
                f.genres.add(g[1]);
                took = true;
            }
            for (String[] g : SUBGENRE_WORDS) {
                if (!g[0].equals(w)) continue;
                f.subgenres.add(g[1]);
                if (f.subgenreWord.isEmpty()) f.subgenreWord = g[2];
                took = true;
            }
            if (w.equals("kdrama")) f.genres.add("drm");
            if (took) strong = true;
            if (FILM_WORDS.contains(w)) {
                f.types = f.types == SERIES ? BOTH : FILMS;
                typed = true;
                took = true;
            } else if (SERIES_WORDS.contains(w)) {
                f.types = f.types == FILMS && !w.equals("sitcom") && !w.equals("sitcoms") ? BOTH : SERIES;
                typed = true;
                took = true;
            }
            if (took) continue;
            if (FILLER.contains(w) || w.matches("[+%.]+")) continue;
            left.add(w);
        }
        // Vague words ("best", "new", "family") beside a name are part of it ("New Girl", "Family Guy"), unless the
        // words also say films or series ("best batman films"): then the name is looked for in the titles.
        if (!strong && !weak) return null;
        if (!left.isEmpty() && !strong && !(typed && left.size() <= 2)) return null;
        if (left.size() > 3) return null;                  // mostly words not understood: a title, most likely
        f.words = join(left);
        // A short or long list is of films unless series were asked for.
        if ((f.runMax > 0 || f.runMin > 0) && !typed) f.types = FILMS;
        if (f.runMax >= 75 && f.types == FILMS && f.runMin == 0) f.runMin = 60;   // feature films, not 25-minute specials
        // "Oscar winners": the source has no awards, so the most acclaimed films (heading says so).
        if (f.awards) {
            if (!typed) f.types = FILMS;
            f.tomatoMin = Math.max(f.tomatoMin, 90);
            f.imdbMin = Math.max(f.imdbMin, 7.5);
            best = true;
        }
        if (sortWord != null) f.sort = sortWord;
        else if (best) f.sort = IMDB;
        if (best && POPULAR.equals(sortWord)) f.sort = IMDB;
        if (f.sort.equals(TOMATO) && f.tomatoMin == 0) f.tomatoMin = 75;        // "fresh": the floor of a good score
        // Two genres together that the source files as one kind: that kind (genres given together match any).
        combine(f, "rma", "cmy", "coro", "romcom");
        combine(f, "hrr", "cmy", "cohc", "horror comedy");
        combine(f, "act", "cmy", "coac", "action comedy");
        combine(f, "scf", "cmy", "cosf", "sci-fi comedy");
        if (f.subgenres.contains("sitc")) f.types = SERIES;
        return f;
    }

    private static void combine(Filter f, String a, String b, String sub, String name) {
        if (!f.genres.contains(a) || !f.genres.contains(b) || f.genres.size() != 2) return;
        f.genres.clear();
        f.subgenres.add(sub);
        if (f.subgenreWord.isEmpty()) f.subgenreWord = name;
    }

    private static String join(List<String> w) {
        StringBuilder b = new StringBuilder();
        for (String x : w) b.append(b.length() > 0 ? " " : "").append(x);
        return b.toString();
    }

    private static String lookup(String[][] table, String w) {
        for (String[] r : table) if (r[0].equals(w)) return r[1];
        return null;
    }

    /** The place of the first number within two words after `i` (past "score", "over", "of"...), or -1. */
    private static int numberAfter(String[] t, int i) {
        for (int k = i + 1; k < t.length && k <= i + 3; k++) {
            if (number(t[k]) != null) return k;
            if (!set("score", "rating", "rated", "over", "above", "of", "at", "least", "min", "minimum", "meter", "is").contains(t[k])) return -1;
        }
        return -1;
    }

    /** "8", "8+", "7.5", "90%", "8/10" as a number; null when the word is not one. */
    static Double number(String w) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,3}(?:\\.\\d)?)(?:/10)?(%?)\\+?").matcher(w);
        if (!m.matches()) return null;
        return Double.parseDouble(m.group(1));
    }

    /** `n` followed by "minutes" or "hours", in minutes; 0 when `unit` is neither. */
    private static int minutes(double n, String unit) {
        if (unit.matches("min|mins|minute|minutes|m")) return (int) n;
        if (unit.matches("hour|hours|hr|hrs|h")) return (int) Math.round(n * 60);
        return 0;
    }

    /** "90s", "1990s", "'90s", "nineties" as {first year, last year}; null for any other word. */
    static int[] decade(String w) {
        String[][] named = {{"sixties", "1960"}, {"seventies", "1970"}, {"eighties", "1980"}, {"nineties", "1990"}};
        for (String[] d : named) if (d[0].equals(w)) return new int[]{Integer.parseInt(d[1]), Integer.parseInt(d[1]) + 9};
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("'?((?:19|20)?)(\\d)0'?s").matcher(w);
        if (!m.matches()) return null;
        int tens = Integer.parseInt(m.group(2)) * 10;
        int century = !m.group(1).isEmpty() ? Integer.parseInt(m.group(1)) * 100 : tens <= 20 ? 2000 : 1900;
        return new int[]{century + tens, century + tens + 9};
    }

    // ---- the heading ----------------------------------------------------------------------------------

    /** The list's name: "Best animated films and series". */
    static String title(Filter f) {
        StringBuilder b = new StringBuilder();
        b.append(f.sort.equals(TRENDING) ? "Trending" : f.awards ? "Acclaimed" : !f.sort.equals(POPULAR) ? "Best"
                : f.newest ? "New" : f.tomatoMin >= 90 ? "Acclaimed" : "Popular");
        if (f.yearMax == 1979 && f.yearMin == 0) b.append(" classic");
        if (f.family) b.append(" family");
        if (!f.countryWord.isEmpty()) b.append(' ').append(f.countryWord);
        List<String> kinds = new ArrayList<>();
        for (String g : f.genres) {
            if (f.countryWord.equals("Korean") && g.equals("drm") && f.types == SERIES) continue;   // "Korean dramas" reads as "Korean series"
            kinds.add(genreWord(g));
        }
        if (!f.subgenreWord.isEmpty()) kinds.add(f.subgenreWord);
        if (!kinds.isEmpty()) b.append(' ').append(orList(kinds));
        b.append(f.types == FILMS ? " films" : f.types == SERIES ? " series" : " films and series");
        if (!f.words.isEmpty()) b.append(" with “").append(f.words).append("”");
        return b.toString();
    }

    /** What else the list holds to: "1990s · IMDb 8+ · Rotten Tomatoes 75%+ · on Netflix". */
    static String note(Filter f) {
        List<String> n = new ArrayList<>();
        if (f.yearMin > 0 && f.yearMin == f.yearMax) n.add(String.valueOf(f.yearMin));
        else if (f.yearMin > 0 && f.yearMax > 0 && f.yearMax - f.yearMin == 9 && f.yearMin % 10 == 0) n.add(f.yearMin + "s");
        else if (f.yearMin > 0 && f.yearMax > 0) n.add(f.yearMin + "–" + f.yearMax);
        else if (f.yearMin > 0) n.add("since " + f.yearMin);
        else if (f.yearMax == 1979) n.add("before 1980");
        else if (f.yearMax > 0) n.add("before " + (f.yearMax + 1));
        if (f.runMax > 0) n.add("up to " + f.runMax + " min");
        if (f.runMin > 0 && !(f.runMin == 60 && f.runMax > 0)) n.add(f.runMin + " min or more");
        if (f.family) n.add("rated for all ages");
        if (f.imdbMin > 0) n.add("IMDb " + score(f.imdbMin) + "+");
        if (f.tomatoMin > 0) n.add("Rotten Tomatoes " + f.tomatoMin + "%+");
        // A service named as well as "my services" is the one asked for (see args).
        List<String> named = new ArrayList<>(f.services);
        named.remove(MINE);
        if (!f.services.isEmpty()) n.add(named.isEmpty() ? "on your services" : "on " + orList(named));
        if (f.awards) n.add("no awards data, so the most acclaimed");
        return joinDots(n);
    }

    /** The search pane's line: the name, then what else it holds to. */
    static String heading(Filter f) {
        String note = note(f);
        return note.isEmpty() ? title(f) : title(f) + " · " + note;
    }

    private static String joinDots(List<String> n) {
        StringBuilder b = new StringBuilder();
        for (String x : n) b.append(b.length() > 0 ? " · " : "").append(x);
        return b.toString();
    }

    private static String score(double d) {
        return d == Math.floor(d) ? String.valueOf((int) d) : String.valueOf(d);
    }

    private static String orList(List<String> w) {
        if (w.size() == 1) return w.get(0);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.size(); i++) b.append(i == 0 ? "" : i == w.size() - 1 ? " or " : ", ").append(w.get(i));
        return b.toString();
    }

    /** A genre as a word before "films": "animated", "comedy", "sci-fi". */
    private static String genreWord(String code) {
        switch (code) {
            case "ani": return "animated";
            case "scf": return "sci-fi";
            case "eur": return "European";
            case "hst": return "historical";
            case "fml": return "family";
            case "spt": return "sports";
            case "doc": return "documentary";
            case "rly": return "reality";
            default:
                String name = Charts.genreName(code);
                return name == null ? code : name.toLowerCase(Locale.US);
        }
    }

    // ---- the request ----------------------------------------------------------------------------------

    /**
     * The list's arguments for popularTitles, in the form Charts' lists use ("sortBy: ..., filter: {...}", %P for
     * the viewer's services), for the country `c`. `kid`: a child's profile, which only sees titles rated for them.
     */
    static String args(Filter f, int c, boolean kid) {
        StringBuilder q = new StringBuilder();
        q.append("sortBy: ").append(f.sort.equals(TOMATO) ? IMDB : f.sort).append(", filter: {");
        List<String> codes = new ArrayList<>();
        for (String name : f.services) {
            String code = serviceCode(c, name);
            if (code != null && !codes.contains(code)) codes.add(code);
        }
        // "On my services" stands for the viewer's own packages (%P); a service named as well is the narrower ask,
        // and the two together made the list's request say "packages" twice, which the server refused.
        if (codes.isEmpty() && f.services.contains(MINE)) q.append("%P ");
        if (!codes.isEmpty()) q.append("packages: ").append(quoted(codes)).append(", ");
        if (f.types != BOTH) q.append("objectTypes: [").append(f.types == FILMS ? "MOVIE" : "SHOW").append("], ");
        if (!f.genres.isEmpty()) q.append("genres: ").append(quoted(new ArrayList<>(f.genres))).append(", ");
        if (!f.subgenres.isEmpty()) q.append("subgenres: ").append(quoted(new ArrayList<>(f.subgenres))).append(", ");
        if (!f.countries.isEmpty()) q.append("productionCountries: ").append(quoted(new ArrayList<>(f.countries))).append(", ");
        if (f.yearMin > 0 || f.yearMax > 0) q.append("releaseYear: {").append(range(f.yearMin, f.yearMax)).append("}, ");
        if (f.runMin > 0 || f.runMax > 0) q.append("runtime: {").append(range(f.runMin, f.runMax)).append("}, ");
        if (kid) q.append("ageCertifications: ").append(quoted(Arrays.asList(KID_AGES))).append(", ");
        else if (f.family) q.append("ageCertifications: ").append(quoted(Arrays.asList(ALL_AGES))).append(", ");
        if (f.imdbMin > 0) q.append("imdbScore: {min: ").append(score(f.imdbMin)).append("}, ");
        if (f.tomatoMin > 0) q.append("tomatoMeter: {min: ").append(f.tomatoMin).append("}, ");
        int votes = votes(f);
        if (votes > 0) q.append("imdbVotes: {min: ").append(votes).append("}, ");
        if (!f.words.isEmpty()) q.append("searchQuery: \"").append(f.words.replaceAll("[^a-z0-9 '\\-]", "")).append("\", ");
        String s = q.toString();
        if (s.endsWith(", ")) s = s.substring(0, s.length() - 2);
        return s + "}";
    }

    /**
     * Sorted by score, a list needs a floor of votes, or titles a few dozen people scored 10 come first. Lower
     * where there are fewer titles to go on: one country's, one service's, the old ones, the acclaimed.
     */
    static int votes(Filter f) {
        if (f.sort.equals(POPULAR) || f.sort.equals(TRENDING)) return 0;
        int v = f.awards ? 100000 : f.types == FILMS ? 25000 : 10000;
        if (!f.countries.isEmpty() || !f.services.isEmpty() || !f.words.isEmpty()) v /= 5;
        if (f.yearMax > 0 && f.yearMax < 1980) v /= 2;
        if (f.yearMin >= f.year - 1) v /= 2;   // little time to be voted on
        return v;
    }

    private static String range(int min, int max) {
        if (min > 0 && max > 0) return "min: " + min + ", max: " + max;
        return min > 0 ? "min: " + min : "max: " + max;
    }

    private static String quoted(List<String> w) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < w.size(); i++) b.append(i > 0 ? ", " : "").append('"').append(w.get(i)).append('"');
        return b.append(']').toString();
    }

    /** A service's code at the source in country `c` ("Prime Video" is "amp" in the US, "prv" in India); else any country's. */
    static String serviceCode(int c, String name) {
        for (String[] s : Charts.SERVICES[c]) if (s[0].equals(name)) return s[1];
        for (String[][] country : Charts.SERVICES) for (String[] s : country) if (s[0].equals(name)) return s[1];
        return null;
    }

    /**
     * The list itself: up to a hundred titles (half films, half series when both were asked for), in the order
     * asked. Network calls: off the main thread.
     */
    static List<String[]> load(SharedPreferences p, Filter f) throws Exception {
        int c = Charts.mainCountry(p);
        String[] cat = {"smart", title(f), "smart", note(f), args(f, c, Charts.kid), "1", ""};
        List<String[]> all = Charts.full(p, c, cat);
        return order(f, all);
    }

    /** A fetched list put in the order asked: Tomatometer first when asked, then a hundred, both kinds shared. */
    static List<String[]> order(Filter f, List<String[]> all) {
        List<String[]> out = f.sort.equals(TOMATO) ? Charts.byTomato("rt_smart", all) : all;
        if (f.types == BOTH) return Charts.balanced(out, MOST);
        return out.size() > MOST ? new ArrayList<>(out.subList(0, MOST)) : out;
    }
}
