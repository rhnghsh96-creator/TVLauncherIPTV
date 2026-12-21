package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a series lets the viewer skip, learnt from what they skipped themselves: up to two parts near the start (a
 * recap, an intro) and the length of the end credits. One per series, saved as one short string. Pure logic: the
 * player asks it what the prompt line should say and where OK goes.
 *
 * Learning: a jump forward of 15 seconds to 4 minutes that starts in the first 10 minutes is an opening part. A jump to
 * the very end from the last 5 minutes, or leaving an episode with 5 minutes or less to go after watching most of it,
 * marks where the credits begin.
 */
final class Skips {
    private Skips() {
    }

    static final long OPENING_WITHIN = 10 * 60_000L, JUMP_MIN = 15_000L, JUMP_MAX = 4 * 60_000L;
    static final long CREDITS_WITHIN = 5 * 60_000L, NEXT_SHOWN = 30_000L;

    static final class Plan {
        final List<long[]> parts = new ArrayList<>();      // {start, end} in ms, earliest first, at most two
        long credits;                                      // how long the end credits run (ms); 0 if not known
    }

    /** "0-62000;95000-180000|90000"; `legacyIntroEnd` is the older "skip intro" point (an intro from the start). */
    static Plan read(String saved, long legacyIntroEnd) {
        Plan p = new Plan();
        if (saved != null && !saved.isEmpty()) {
            String[] halves = saved.split("\\|", -1);
            for (String part : halves[0].split(";")) {
                String[] se = part.split("-");
                if (se.length != 2) continue;
                try {
                    long a = Long.parseLong(se[0]), b = Long.parseLong(se[1]);
                    if (b > a) p.parts.add(new long[]{a, b});
                } catch (NumberFormatException ignored) {
                }
            }
            if (halves.length > 1) {
                try {
                    p.credits = Long.parseLong(halves[1]);
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (legacyIntroEnd > 0) {
            p.parts.add(new long[]{0, legacyIntroEnd});
        }
        sort(p);
        return p;
    }

    static String write(Plan p) {
        StringBuilder b = new StringBuilder();
        for (long[] s : p.parts) b.append(b.length() > 0 ? ";" : "").append(s[0]).append('-').append(s[1]);
        return b.append('|').append(p.credits).toString();
    }

    private static void sort(Plan p) {
        Collections.sort(p.parts, (x, y) -> Long.compare(x[0], y[0]));
        while (p.parts.size() > 2) p.parts.remove(p.parts.size() - 1);
    }

    /** A jump made with the scrub bar, from `from` to `to`, in an episode `dur` long. True if something was learnt. */
    static boolean learnJump(Plan p, long from, long to, long dur) {
        long jump = to - from;
        // A jump to the very end first (in a short episode its start can also be in the first ten minutes).
        if (dur > 0 && from >= dur - CREDITS_WITHIN && to >= dur - 2_000 && from < dur) {
            p.credits = dur - from;
            return true;
        }
        if (from < OPENING_WITHIN && jump >= JUMP_MIN && jump <= JUMP_MAX) {
            // A part overlapping (or within 20 s of) one already known replaces it; otherwise it is added.
            for (int i = 0; i < p.parts.size(); i++) {
                long[] s = p.parts.get(i);
                if (from <= s[1] + 20_000 && to >= s[0] - 20_000) {
                    p.parts.set(i, new long[]{from, to});
                    sort(p);
                    return true;
                }
            }
            // Two are kept. A third takes the place of the one that starts nearest to it (the same part, found
            // elsewhere in this episode): added and then cut as the latest, the newest lesson was lost at once.
            if (p.parts.size() >= 2) {
                int near = Math.abs(p.parts.get(0)[0] - from) <= Math.abs(p.parts.get(1)[0] - from) ? 0 : 1;
                // Only when it starts about where that one does: a jump somewhere else in the opening minutes
                // (past a dull scene) is not the intro, and must not take the real one's place.
                if (Math.abs(p.parts.get(near)[0] - from) > 90_000) return false;
                p.parts.set(near, new long[]{from, to});
            } else {
                p.parts.add(new long[]{from, to});
            }
            sort(p);
            return true;
        }
        return false;
    }

    /** Leaving an episode at `pos` of `dur`: with 5 minutes or less to go after 85% of it, the credits begin about here. */
    static boolean learnLeave(Plan p, long pos, long dur) {
        if (dur <= 0 || pos <= 0 || pos >= dur) return false;
        if (dur - pos <= CREDITS_WITHIN && pos >= dur * 0.85 && dur - pos >= 20_000) {
            // A first value is taken; later ones only when they agree within a minute (one early stop teaches nothing).
            long c = dur - pos;
            if (p.credits > 0 && Math.abs(c - p.credits) > 60_000) return false;
            p.credits = p.credits > 0 ? (p.credits + c) / 2 : c;
            return true;
        }
        return false;
    }

    /** The part the viewer is in now, or -1. A part is offered from just before it starts until 5 s before it ends. */
    static int partAt(Plan p, long pos) {
        for (int i = 0; i < p.parts.size(); i++) {
            long[] s = p.parts.get(i);
            long from = Math.max(3_000, s[0] - 1_000);
            if (pos >= from && pos < s[1] - 5_000) return i;
        }
        return -1;
    }

    /**
     * How long the credits are taken to run in a series that has not taught theirs yet: 3% of the episode, between
     * half a minute and a minute and a half; nothing for something under ten minutes long.
     */
    static long usualCredits(long dur) {
        if (dur < 10 * 60_000L) return 0;
        return Math.max(30_000L, Math.min(90_000L, dur * 3 / 100));
    }

    /**
     * True for half a minute from where the credits begin (never into the last three seconds), when there is a next
     * episode: where the series taught they begin, else where they usually do (usualCredits). It was twelve seconds,
     * and only once learnt: a viewer who looked away, or had never left an episode early, was never offered the next
     * one before the very end. Not for the whole of the credits: OK is also pause, and must mean that again soon.
     * Learnt credits count for a tenth of the episode at most (one early Back must not claim the last scenes).
     */
    static boolean atCredits(Plan p, long pos, long dur, boolean hasNext) {
        if (!hasNext || dur <= 0) return false;
        long credits = p.credits > 0 ? Math.min(p.credits, Math.max(usualCredits(dur), dur / 10)) : usualCredits(dur);
        if (credits <= 0) return false;
        long from = dur - credits;
        return pos >= from && pos < Math.min(from + NEXT_SHOWN, dur - 3_000);
    }

    /** "OK: skip recap", "OK: skip intro", "OK: next episode", or "" for no prompt. */
    static String prompt(Plan p, long pos, long dur, boolean hasNext) {
        int at = partAt(p, pos);
        if (at >= 0) {
            boolean recap = at == 0 && p.parts.size() == 2 && p.parts.get(0)[0] < 20_000;
            return recap ? "OK: skip recap" : "OK: skip intro";
        }
        return atCredits(p, pos, dur, hasNext) ? "OK: next episode" : "";
    }

    /** Where OK goes from the part the viewer is in; -1 if none. */
    static long skipTo(Plan p, long pos) {
        int at = partAt(p, pos);
        return at < 0 ? -1 : p.parts.get(at)[1];
    }

    /**
     * How long a stream may stand still while it is meant to be playing before it counts as frozen: 10 s for a
     * channel, 15 s for a film or an episode, and 25 s while it is still starting.
     */
    static long freezeLimit(boolean live, boolean started) {
        if (!started) return 25_000;
        return live ? 10_000 : 15_000;
    }
}
