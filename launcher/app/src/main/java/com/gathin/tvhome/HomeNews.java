package com.gathin.tvhome;

import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One quiet line under Home's clock: the final scores of followed teams from the last 18 hours, and the series with
 * new episodes. When both have something, they take turns every 8 seconds with a crossfade; never both at once.
 * Not selectable (nothing to press): it only tells.
 *
 * <p>Shows nothing on a child's profile, in Lite mode, with no followed teams and no new episodes, or with its
 * switches off ("x_finals" for the scores, the existing "x_episodes" for episodes). Scores come from the same ESPN
 * answers the Sports page uses, fetched in the background at most every 5 minutes while Home is shown.
 */
final class HomeNews {
    private HomeNews() {
    }

    static final long WINDOW = 18 * 3600_000L, REFRESH = 5 * 60_000L, TURN = 8_000L;

    /** "Kings 104 – 112 Heat · Final", newest first, at most two, joined by "  ·  "; "" when there are none. */
    static String finals(List<Sports.Game> games, long now) {
        List<Sports.Game> done = new ArrayList<>();
        for (Sports.Game g : games) {
            if (g == null || !g.done() || g.race() || g.start < now - WINDOW || g.start > now) continue;
            if (!g.away.fav && !g.home.fav) continue;
            if (g.away.score.isEmpty() || g.home.score.isEmpty()) continue;
            done.add(g);
        }
        Collections.sort(done, (a, b) -> Long.compare(b.start, a.start));
        List<String> out = new ArrayList<>();
        for (Sports.Game g : done) {
            if (out.size() == 2) break;
            out.add(name(g.away) + " " + g.away.score + " \u2013 " + g.home.score + " " + name(g.home));
        }
        return out.isEmpty() ? "" : String.join("  \u00B7  ", out) + " \u00B7 Final";
    }

    private static String name(Sports.Team t) {
        return !t.nick.isEmpty() ? t.nick : !t.name.isEmpty() ? t.name : t.abbr;
    }

    /** "New episodes · Severance, The Bear" from the existing alerts; "" when none. */
    static String episodes(List<String[]> fresh) {
        if (fresh == null || fresh.isEmpty()) return "";
        List<String> names = new ArrayList<>();
        for (String[] t : fresh) if (names.size() < 3 && t != null && t.length > 0 && !t[0].isEmpty()) names.add(t[0]);
        return names.isEmpty() ? "" : "New episodes \u00B7 " + String.join(", ", names);
    }

    // ---- the line on Home ---------------------------------------------------------------------------

    private final static List<String> lines = new ArrayList<>();
    private static volatile String scores = "";
    private static volatile long scoresAt;
    private static int turn;

    /** Called when Home shows: refreshes what it can and shows the line (or hides it). */
    static void update(MainActivity a, TextView v) {
        SharedPreferences p = a.prefs();
        boolean allowed = !Profiles.kid(a) && !MainActivity.lite(p);
        String eps = allowed && Extras.on(p, "x_episodes") ? episodes(Charts.newEpisodes(p)) : "";
        boolean wantScores = allowed && Extras.on(p, "x_finals") && !Sports.teams(p).isEmpty();
        if (!wantScores) scores = "";
        show(v, eps, wantScores ? scores : "");
        long now = System.currentTimeMillis();
        if (wantScores && (now - scoresAt > REFRESH || scoresAt > now)) {
            scoresAt = now;
            final android.content.Context app = a.getApplicationContext();
            new Thread(() -> {
                String s;
                try {
                    s = finals(Sports.load(app), System.currentTimeMillis());
                } catch (RuntimeException e) {
                    s = "";                       // ESPN unreachable: the line hides, nothing else changes
                }
                final String got = s;
                v.post(() -> {
                    // The profile may have changed while ESPN answered (a child's, Lite mode): ask again.
                    SharedPreferences now2 = a.prefs();
                    if (Profiles.kid(a) || MainActivity.lite(now2) || !Extras.on(now2, "x_finals")) return;
                    scores = got;
                    if (v.isAttachedToWindow()) show(v, Extras.on(now2, "x_episodes") ? episodes(Charts.newEpisodes(now2)) : "", got);
                });
            }, "home-news").start();
        }
    }

    private static final Runnable[] ticking = new Runnable[1];

    /** For screenshots from a computer: these words stand on the line for a minute, whatever the news. */
    static String pinned;
    static long pinnedUntil;

    static void pin(TextView v, String words) {
        pinned = words;
        pinnedUntil = android.os.SystemClock.uptimeMillis() + 60_000;
        show(v, "", "");
    }

    private static void show(final TextView v, String eps, String sc) {
        if (pinned != null && android.os.SystemClock.uptimeMillis() < pinnedUntil) {
            eps = "";
            sc = pinned;
        }
        v.animate().cancel();             // a fade under way would put its old text back over the new
        lines.clear();
        if (!sc.isEmpty()) lines.add(sc);
        if (!eps.isEmpty()) lines.add(eps);
        if (ticking[0] != null) v.removeCallbacks(ticking[0]);
        if (lines.isEmpty()) {
            v.setVisibility(View.GONE);
            return;
        }
        if (turn >= lines.size()) turn = 0;
        if (!lines.get(turn).contentEquals(v.getText())) v.setText(lines.get(turn));
        if (v.getParent() instanceof View) ((View) v.getParent()).post(((View) v.getParent())::requestLayout);
        v.setAlpha(1f);
        v.setVisibility(View.VISIBLE);
        if (lines.size() < 2) return;
        ticking[0] = new Runnable() {
            @Override
            public void run() {
                if (!v.isAttachedToWindow() || lines.size() < 2) return;
                v.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                    if (lines.isEmpty()) return;
                    turn = (turn + 1) % lines.size();
                    v.setText(lines.get(turn));
                    v.animate().alpha(1f).setDuration(260).start();
                }).start();
                v.postDelayed(this, TURN);
            }
        };
        v.postDelayed(ticking[0], TURN);
    }
}
