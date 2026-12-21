package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain rules for what a programme in the guide is: its title without the guide's own marks, whether it is a game,
 * which of Encore's catalogue answers is the same film or series, and which programmes the search's ON TV row
 * shows for some words. No Android: tested on the computer.
 */
final class GuideMatch {

    private GuideMatch() {
    }

    private static final Pattern MARKS = Pattern.compile("(?i)^(?:\\s*(?:live|new|premiere|repeat|rpt|movie|film|ppv|\\*)\\s*[:\\-|]\\s*)+");
    private static final Pattern YEAR = Pattern.compile("\\s*[\\(\\[]((?:19|20)\\d{2})[\\)\\]]\\s*$");
    private static final Pattern EPISODE = Pattern.compile("(?i)\\s*[-:|,]?\\s*(?:s\\d{1,2}\\s*e\\d{1,3}|season \\d+.*|ep(?:isode)?\\.? ?\\d+.*)$");
    private static final Pattern TAGS = Pattern.compile("(?i)\\s*[\\(\\[](?:hd|uhd|4k|live|new|repeat|r|s|cc)[\\)\\]]");
    private static final Pattern VERSUS = Pattern.compile("(?i)\\S\\s+(?:v|vs\\.?)\\s+\\S");
    /** Titles that name a kind of programme rather than a film or series: never looked up in the catalogue. */
    private static final Set<String> GENERIC = new HashSet<>(java.util.Arrays.asList(
            "news", "the news", "weather", "live", "sport", "sports", "football", "cricket", "movie", "film", "music",
            "paid programming", "teleshopping", "close", "closedown", "off air", "to be announced", "tba", "no information",
            "headlines", "breaking news", "morning show", "the morning show", "highlights", "replay", "documentary"));

    /** {title, year or ""}: "LIVE: The Dark Knight (2008)" gives {"The Dark Knight", "2008"}; "Friends S03E04" gives "Friends". */
    static String[] clean(String title) {
        String t = title == null ? "" : title.trim();
        t = MARKS.matcher(t).replaceFirst("");
        t = TAGS.matcher(t).replaceAll("");
        String year = "";
        Matcher y = YEAR.matcher(t);
        if (y.find()) {
            year = y.group(1);
            t = t.substring(0, y.start());
        }
        t = EPISODE.matcher(t).replaceFirst("");
        return new String[]{t.trim(), year};
    }

    /** True for a game's title: "Arsenal v Chelsea", "Lakers vs. Celtics". */
    static boolean isGame(String title) {
        return title != null && VERSUS.matcher(title).find();
    }

    /** Whether a cleaned title is worth asking the catalogue about. */
    static boolean lookable(String cleaned) {
        String p = SearchGroups.plain(cleaned);
        return p.length() >= 3 && !GENERIC.contains(p) && !isGame(cleaned);
    }

    /**
     * Which catalogue answer ({title, year, ...}) is this programme: the same name (as plain words), the same year
     * when the guide gives one (a year either side counts only when it is the only one), else the first (the
     * catalogue lists the most popular first). -1 for none.
     */
    static int pick(String title, String year, List<String[]> hits) {
        String want = SearchGroups.plain(title);
        if (want.isEmpty() || hits == null) return -1;
        int first = -1, near = -1, nearOnes = 0;
        for (int i = 0; i < hits.size(); i++) {
            String[] h = hits.get(i);
            if (h == null || h.length < 2 || !SearchGroups.plain(h[0]).equals(want)) continue;
            if (first < 0) first = i;
            if (year == null || year.isEmpty()) continue;
            if (year.equals(h[1])) return i;
            try {
                if (!h[1].isEmpty() && Math.abs(Integer.parseInt(h[1]) - Integer.parseInt(year)) == 1) {
                    near = i;
                    nearOnes++;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (year != null && !year.isEmpty()) return nearOnes == 1 ? near : -1;
        return first;
    }

    /** A programme the ON TV row may show: {title, channel name, channel item key}, with its times. */
    static final class OnAir {
        final String title, channel, key;
        final long start, stop;

        OnAir(String title, String channel, String key, long start, long stop) {
            this.title = title == null ? "" : title;
            this.channel = channel == null ? "" : channel;
            this.key = key == null ? "" : key;
            this.start = start;
            this.stop = stop;
        }
    }

    /**
     * The programmes whose titles match the words, best match first and then soonest, each programme once (the
     * same title at the same time on two channels, or two copies of one, is one), none that has ended, at most `most`.
     */
    static List<OnAir> search(List<OnAir> all, String words, long now, int most) {
        List<Object[]> got = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (OnAir a : all) {
            if (a.stop <= now) continue;
            int s = SearchGroups.score(a.title, words);
            if (s == 0) continue;
            String once = SearchGroups.plain(a.title) + "@" + a.start;
            if (!seen.add(once)) continue;
            got.add(new Object[]{a, s});
        }
        Collections.sort(got, (x, y) -> {
            int sx = (Integer) x[1], sy = (Integer) y[1];
            if (sx != sy) return sy - sx;
            return Long.compare(((OnAir) x[0]).start, ((OnAir) y[0]).start);
        });
        List<OnAir> out = new ArrayList<>();
        for (Object[] g : got) {
            if (out.size() >= most) break;
            out.add((OnAir) g[0]);
        }
        return out;
    }
}
