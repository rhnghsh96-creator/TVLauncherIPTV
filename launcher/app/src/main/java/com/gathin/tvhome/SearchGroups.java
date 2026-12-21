package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The plain rules of the one search box (SearchOverlay): which groups it shows, in which order, how well a name
 * matches the words, and which single result leads as the top result. Nothing here touches Android, so it is tested
 * on the computer.
 */
final class SearchGroups {

    private SearchGroups() {
    }

    /** The groups, top to bottom. The order never changes, so a row that fills in later does not reorder the rest. */
    static final int TOP = 0, FILMS = 1, IPTV = 2, CHANNELS = 3, ON_TV = 4, PEOPLE = 5, APPS = 6, SPORTS = 7, ELSEWHERE = 8, COUNT = 9;
    /** ON TV: programmes in the Live TV Guide (and games Sports found on a channel) whose titles match; never the top result. */
    static final String[] HEADINGS = {"TOP RESULT", "FILMS & SERIES", "ON STAGE", "CHANNELS", "ON TV", "PEOPLE", "APPS", "SPORTS", "SEARCH ELSEWHERE"};
    /** The most results a row holds. */
    static final int MOST = 8;
    /** How long typing must pause before the words are searched. */
    static final long PAUSE_MS = 250;

    /**
     * Which group wins a tie for the top result: a film or series first (its page offers every way to watch it),
     * then an app, a channel, an IPTV title, a person, a team.
     */
    private static final int[] TIE_ORDER = {FILMS, APPS, CHANNELS, IPTV, PEOPLE, SPORTS};

    /** Lower case, letters and digits only, single spaces: "Spider-Man: No Way Home" is "spider man no way home". */
    static String plain(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        boolean space = false;
        for (char ch : s.toLowerCase(Locale.US).toCharArray()) {
            if (Character.isLetterOrDigit(ch)) {
                if (space && b.length() > 0) b.append(' ');
                b.append(ch);
                space = false;
            } else {
                space = true;
            }
        }
        return b.toString();
    }

    /** How well `name` matches `words`: 4 the same, 3 it starts with them, 2 a word starts with them, 1 inside, 0 not. */
    static int score(String name, String words) {
        String n = plain(name), w = plain(words);
        if (w.isEmpty() || n.isEmpty()) return 0;
        if (n.equals(w)) return 4;
        if (n.startsWith(w)) return 3;
        if (n.contains(" " + w)) return 2;
        if (n.contains(w)) return 1;
        return 0;
    }

    /** The names that match, best first (ties keep their order), at most `most`: indexes into `names`. */
    static List<Integer> best(List<String> names, String words, int most) {
        List<int[]> got = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            int s = score(names.get(i), words);
            if (s > 0) got.add(new int[]{i, s});
        }
        Collections.sort(got, (x, y) -> y[1] != x[1] ? y[1] - x[1] : x[0] - y[0]);
        List<Integer> out = new ArrayList<>();
        for (int[] g : got) {
            if (out.size() >= most) break;
            out.add(g[0]);
        }
        return out;
    }

    /**
     * The top result among the first result of each group, by index into the lists given (`groups[i]` is the group
     * of `names[i]`), or -1. It must at least start a word of its name with the words: a name that only holds the
     * letters somewhere inside is no top result.
     */
    static int pickTop(List<String> names, List<Integer> groups, String words) {
        int best = -1, bestScore = 1, bestTie = Integer.MAX_VALUE;
        for (int i = 0; i < names.size(); i++) {
            int s = score(names.get(i), words), tie = tieRank(groups.get(i));
            if (s > bestScore || (s == bestScore && best >= 0 && tie < bestTie)) {
                best = i;
                bestScore = s;
                bestTie = tie;
            }
        }
        return best;
    }

    private static int tieRank(int group) {
        for (int i = 0; i < TIE_ORDER.length; i++) if (TIE_ORDER[i] == group) return i;
        return TIE_ORDER.length;
    }

    /** True when an answer asked for as search number `mine` is still wanted: newer words win. */
    static boolean current(int mine, int latest) {
        return mine == latest;
    }
}
