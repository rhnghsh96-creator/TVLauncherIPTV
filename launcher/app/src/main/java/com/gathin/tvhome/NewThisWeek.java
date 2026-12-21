package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stage's "New This Week" row: films and series the provider added in the last 7 days, without what this profile
 * has watched or opened, one copy per title, newest first. A day on which the provider added a whole back
 * catalogue (more than DUMP titles) is left out: those aren't new, only newly listed. Shown only with MIN or more.
 */
final class NewThisWeek {
    private NewThisWeek() {
    }

    static final long WEEK = 7 * 86_400L;            // the provider's dates are in seconds
    static final int DUMP = 300, MIN = 4, MOST = 24;

    /**
     * @param newest each library's newest titles (films and series together), any order
     * @param now    seconds
     * @param seen   history keys of titles this profile watched or opened
     * @param dayCounts how many titles the provider added on each day (seconds / 86400), across the whole library
     */
    static List<Xtream.Item> pick(List<Xtream.Item> newest, long now, Set<String> seen, Map<Long, Integer> dayCounts) {
        List<Xtream.Item> in = new ArrayList<>();
        for (Xtream.Item x : newest) {
            if (x == null || x.added <= 0 || x.added > now + 86_400L || now - x.added > WEEK) continue;
            Integer onDay = dayCounts.get(x.added / 86_400L);
            if (onDay != null && onDay > DUMP) continue;
            if (seen.contains(x.key())) continue;
            in.add(x);
        }
        java.util.Collections.sort(in, (a, b) -> Long.compare(b.added, a.added));
        List<Xtream.Item> out = new ArrayList<>();
        Set<String> titles = new HashSet<>();
        for (Xtream.Item x : in) {
            String id = Xtream.identity(x.clean == null || x.clean.isEmpty() ? Xtream.clean(x.name) : x.clean) + "|" + x.kind;
            if (!titles.add(id)) continue;
            out.add(x);
            if (out.size() == MOST) break;
        }
        return out.size() < MIN ? new ArrayList<Xtream.Item>() : out;
    }

    /** Titles per day in `items` (the newest few hundred of each library: enough to see a dump day). */
    static Map<Long, Integer> perDay(List<Xtream.Item> items) {
        Map<Long, Integer> out = new HashMap<>();
        for (Xtream.Item x : items) {
            if (x.added <= 0) continue;
            Long d = x.added / 86_400L;
            Integer had = out.get(d);
            out.put(d, had == null ? 1 : had + 1);
        }
        return out;
    }
}
