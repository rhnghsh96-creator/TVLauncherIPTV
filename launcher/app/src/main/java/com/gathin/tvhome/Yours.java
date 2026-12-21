package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.gathin.tvhome.YoursData.COOL;
import static com.gathin.tvhome.YoursData.WARM;

/**
 * The viewer's own page in Encore, drawn from YoursData: one vertical page that holds their year, their taste and
 * their lists. From the top: the year in big numbers, the four lists, "Your taste" (the genre ring, eras, the
 * critics, what they never try), their people, "Your year" (twelve months, when they watch, highlights, the best
 * they saw), then Surprise me, Share and other years, their threads and what's next. A child's profile gets a
 * shorter, cheerful version: no hours, critics, picks or share.
 *
 * Today owns the page: it hands the builder its body and a Host (its own capsules, faces, heading and the pages
 * these open). The numbers are worked out off the main thread and kept until the marks change (see get), so the
 * page shows the last ones at once. Every section is one selectable thing (or a row of them) under the last, so
 * Down walks the page in order. The builder returns what is selected first: the top card.
 */
final class Yours {

    private static final String TAG = "Yours";

    /**
     * The page codes Today's openDetail takes ({code, part}). YOU is the page; YEAR is the same page for another
     * year (part = years back); TASTE is kept only so an old code still opens the page. SHARE is the QR page.
     */
    static final int YOU = -12, TASTE = -7, YEAR = -8, SHARE = -9;

    private Yours() {
    }

    /** What Today lends the builders: its own pieces (so they look and move like the rest of Encore) and its pages. */
    interface Host {
        MainActivity activity();

        /** Makes `v` one of the page's selectable things (Today's items). Its tag says what OK does. */
        void item(View v);

        /** The line at the top of a page: its name, a quieter note, and where Back goes. */
        void head(String kind, String note);

        /** Today's small capsule (selectable already); the tag is an int[] page code or a Runnable. */
        View pill(String label, Object tag);

        /**
         * Gives a row of Today's pills the section bar's flowing glass: one capsule behind them that slides to
         * the selected one, instead of each lighting up on its own.
         */
        void glassPills(ViewGroup row);

        /** Today's larger tile: a name and a quiet second line (selectable already). */
        View tile(String name, String sub, Object tag);

        /** Today's larger capsule button (selectable already). */
        View button(String label, boolean on, Runnable press);

        /** Today's round face (selectable already). */
        View face(String who, String line, Runnable press);

        /** Today's grid of titles, without rank numbers. */
        void titles(List<String[]> titles, int columns);

        /** Loads a picture into a view, the way Encore's pictures load. */
        void picture(String url, ImageView into, int widthPx);

        void openPerson(String[] who);

        /** Goes back `steps` pages (as Back does that many times), to the page they were all opened from. */
        void back(int steps);

        void openConnection(Connections.Connection c);

        /** "Surprise me": Today's five-from-outside-your-usual page. */
        void surprise();

        /** Asks for a watchlist code and adds its titles. */
        void importWatchlist();

        /** True while the page these views were built for is still the one showing (a late answer is dropped otherwise). */
        boolean still(int gen);

        /** The page's current drawing, for still(). */
        int gen();

        /** Draws the page again (the numbers changed). */
        void redraw();
    }

    // ---- the numbers, kept ------------------------------------------------------------------------------

    private static YoursData.Data data;
    private static String dataSig = "", dataWho = "";
    private static boolean working;
    /**
     * Everyone who asked while a working out was under way, told when it ends: the You page opened while the You
     * button's count was being worked out used to wait on "Adding up your marks…" until Back and You again.
     */
    private static final List<Runnable> waiting = new ArrayList<>();

    /**
     * The numbers for the active profile as last worked out (null the first time), and a fresh working out in the
     * background when anything they come from has changed since; `changed` runs on the main thread if it did
     * (also when the working out was begun by another caller).
     */
    static synchronized YoursData.Data get(final MainActivity a, final Runnable changed) {
        final String who = Profiles.current(a)[0];
        if (!who.equals(dataWho)) {
            // Another profile: nothing of the last one's is shown, even for a moment.
            data = null;
            dataSig = "";
            dataWho = who;
        }
        if (changed != null) waiting.add(changed);
        if (!working) {
            working = true;
            final SharedPreferences p = a.prefs();
            Ui.work(() -> {
                YoursData.Data got = null;
                String sig = "";
                try {
                    // Badges are gone: the list of those told goes too (it was this profile's only badge key).
                    if (p.contains("badges_got")) p.edit().remove("badges_got").apply();
                    YoursData.Input in = read(a, p);
                    sig = signature(in);
                    if (!sig.equals(dataSig)) got = YoursData.compute(in);
                } catch (Exception e) {
                    Log.w(TAG, "working out failed: " + e.getClass().getSimpleName());
                }
                final boolean failed = got == null && sig.isEmpty();
                final YoursData.Data fresh = got;
                final String s = sig;
                final List<Runnable> tell;
                final boolean[] filled = {false};
                synchronized (Yours.class) {
                    working = false;
                    // The working out failed and there is nothing yet to show: an empty page, not "Adding up your
                    // year…" for good (only the first time, so a failing page cannot redraw itself in a loop).
                    if (failed && data == null && who.equals(dataWho)) {
                        try {
                            data = YoursData.compute(new YoursData.Input());
                            filled[0] = true;
                        } catch (Exception e) {
                            Log.w(TAG, "empty page failed: " + e.getClass().getSimpleName());
                        }
                    }

                    if (fresh != null && who.equals(dataWho)) {
                        data = fresh;
                        dataSig = s;
                    }
                    tell = new ArrayList<>(waiting);
                    waiting.clear();
                }
                if (fresh != null || filled[0]) for (Runnable r : tell) a.runOnUiThread(r);
            });
        }
        return data;
    }

    /** The numbers for the active profile as last worked out, or null; starts no working out (see get). */
    static synchronized YoursData.Data known(MainActivity a) {
        return Profiles.current(a)[0].equals(dataWho) ? data : null;
    }

    /** Forgets everything kept (lists replaced by an import or a move). */
    static synchronized void reset() {
        data = null;
        dataSig = "";
        shareText = "";
        shareQr = null;
    }

    /** Counts the marks made away from Encore (the IPTV player), so the You button's count is worked out again. */
    private static volatile int marksElsewhere;

    static void markedElsewhere() {
        marksElsewhere++;
        // The recommendations leave the title at once, and a fresh list follows (for IPTV's Recommended too).
        final MainActivity a = MainActivity.instance == null ? null : MainActivity.instance.get();
        if (a != null) a.runOnUiThread(() -> Charts.refreshPicks(a));
        else Charts.markedWithoutHome();      // no Home right now: pruned without it, fresh picks when it returns
    }

    static int marksElsewhere() {
        return marksElsewhere;
    }

    /** What Back's hint calls one of these pages ({code, part}), or null for any other page. */
    static String pageName(int[] detail) {
        if (detail == null) return null;
        switch (detail[0]) {
            case YOU:
                return Charts.kid ? "My page" : "You";
            case TASTE:
                return Charts.kid ? "My page" : "You";
            case YEAR:
                return (Charts.kid ? "My page" : "You") + (detail[1] > 0 ? "  ·  " + (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - detail[1]) : "");
            case SHARE:
                return "Share watchlist";
            default:
                return null;
        }
    }

    /** Everything the numbers depend on, in a few characters: the marks, the plays, the follows, the picks, the day. */
    static String signature(YoursData.Input in) {
        long h = 17;
        for (YoursData.Entry e : in.entries) h = h * 31 + (e.id.hashCode() * 7L + e.flags) * 13 + e.watchedAt + e.minutes;
        for (YoursData.Play p : in.plays) h = h * 31 + p.key.hashCode() + p.at + p.pos;
        for (String[] f : in.followed) h = h * 31 + f[1].hashCode();
        for (String[] t : in.picks) h = h * 31 + t[3].hashCode();
        for (Connections.Connection c : in.threads) h = h * 31 + c.key.hashCode() + (in.threadIds.containsKey(c.key) ? 1 : 0);
        return Long.toString(h, 36) + "|" + in.kid + "|" + in.now / 86_400_000L;
    }

    /** Reads the stick into YoursData's input. Off the main thread: it reads the lists and IPTV's history. */
    static YoursData.Input read(Context a, SharedPreferences p) {
        YoursData.Input in = new YoursData.Input();
        in.kid = Charts.kid;
        for (JSONArray t : Library.raw(p)) in.entries.add(entry(t));
        for (IptvStore.Seen s : IptvStore.seenAll(a).values()) {
            if (s.pos == IptvStore.UP_NEXT) continue;           // an episode waiting, not one played
            YoursData.Play x = new YoursData.Play();
            x.key = s.key;
            x.itemKey = s.itemKey;
            x.name = s.name;
            x.pos = s.pos;
            x.dur = s.dur;
            x.at = s.at;
            in.plays.add(x);
        }
        in.followed = Charts.followed(p);
        List<String[]> picks = Charts.picks();
        if (picks != null && !in.kid) in.picks = new ArrayList<>(picks);
        for (String[] t : in.picks) {
            String r = Charts.runtime(t[3]);
            if (!r.isEmpty()) in.runtimes.put(t[3], r);
        }
        List<Connections.Connection> threads = Connections.knownThreads(p);     // this profile's own, or none
        if (threads != null && !in.kid) {
            in.threads = new ArrayList<>(threads);
            for (Connections.Connection c : threads) {
                List<String[]> titles = Connections.knownTitles(c.key, false);
                if (titles == null) continue;
                Set<String> ids = new HashSet<>();
                for (String[] t : titles) if (t.length > 3) ids.add(t[3]);
                in.threadIds.put(c.key, ids);
            }
        }
        return in;
    }

    /** A Library entry (see Library.cache for its fields) as YoursData reads it. */
    private static YoursData.Entry entry(JSONArray t) {
        YoursData.Entry e = new YoursData.Entry();
        e.title = t.optString(0);
        e.year = YoursData.parse(t.optString(1));
        e.rt = YoursData.parse(t.optString(2));
        e.id = t.optString(3);
        e.country = t.optString(4);
        e.genres = t.optString(5).split(",");
        e.flags = t.optInt(6);
        e.watchedAt = t.optLong(7);
        e.addedAt = t.optLong(8);
        e.people = t.optString(9).split("\\|");
        e.minutes = t.optInt(10);
        e.imdb = YoursData.parseD(t.optString(11));
        return e;
    }

    /** The words on Encore's one "You" button ("Me" for a child). The numbers no longer change it. */
    static String buttonWords() {
        return (Charts.kid ? "Me" : "You") + "  ›";
    }

    // ---- small pieces -----------------------------------------------------------------------------------

    /** Words on the page: never under 16sp, so they read from the sofa. */
    private static final int BODY_SP = 18, SMALL_SP = 16, CAPS_SP = 15;
    /** Main words, quieter words and the quietest, all a little cool so they sit on the ink. */
    private static final int TEXT = 0xFFF4F6FF, SOFT = 0xC7C8D0EE, DIM = 0x8CB4BEDE;
    private static final float RADIUS = 20;

    static int px(Context c, float dp) {
        return (int) (dp * c.getResources().getDisplayMetrics().density);
    }

    private static TextView text(Context c, String s, int sp, int color) {
        return Kit.text(c, s, sp, color);
    }

    private static TextView light(Context c, String s, int sp, int color) {
        TextView t = Kit.text(c, s, sp, color);
        t.setTypeface(Typeface.create(sp >= 44 ? "sans-serif-thin" : "sans-serif-light", Typeface.NORMAL));
        return t;
    }

    /** Small capitals: a label over a number, or a card's name. */
    private static TextView caps(Context c, String s, int color) {
        TextView l = text(c, s.toUpperCase(java.util.Locale.US), CAPS_SP, color);
        l.setLetterSpacing(0.16f);
        l.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        return l;
    }

    /** A heading over a row outside the cards: small capitals after a short bar of the warm accent. */
    private static void section(LinearLayout body, String s) {
        Context c = body.getContext();
        TextView cap = caps(c, s, SOFT);
        GradientDrawable bar = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{WARM, YoursData.RAMP[2]});
        bar.setCornerRadius(px(c, 2));
        bar.setBounds(0, 0, px(c, 4), px(c, 16));
        cap.setCompoundDrawablesRelative(bar, null, null, null);
        cap.setCompoundDrawablePadding(px(c, 10));
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(px(c, 4), px(c, 30), 0, px(c, 12));
        body.addView(cap);
    }

    /** A vertical group. */
    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** A row of things. */
    private static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /** Full width, with room above and the page's right margin. */
    private static LinearLayout.LayoutParams wide(Context c, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(c, topDp);
        lp.setMarginEnd(px(c, 12));
        return lp;
    }

    /**
     * A big card of ink glass that is one stop for Down: selected, its rim turns white (its charts stay as they
     * are, so they can be read while it is selected). OK plays its charts again.
     */
    private static void chartCard(Host h, final View card, final int tint, final Runnable replay) {
        final Context c = card.getContext();
        card.setFocusable(true);
        card.setTag((Runnable) () -> {
            if (replay != null) replay.run();
        });
        // The two looks are made once, not at every focus change.
        final YouCharts.Glass rest = new YouCharts.Glass(c, RADIUS, tint, false), lit = new YouCharts.Glass(c, RADIUS, tint, true);
        card.setBackground(rest);
        // A chart below the fold finished growing before anyone saw it: it plays once when the selector first comes.
        final boolean[] seen = {false, false};            // seen at open; played again since
        card.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l <= 0 || b - t <= 0) return;
                v.removeOnLayoutChangeListener(this);
                android.graphics.Rect vis = new android.graphics.Rect();
                seen[0] = v.getGlobalVisibleRect(vis) && vis.height() * 2 > v.getHeight();
            }
        });
        card.setOnFocusChangeListener((v, f) -> {
            v.setBackground(f ? lit : rest);
            if (f && !seen[0] && !seen[1] && replay != null) {
                seen[1] = true;
                replay.run();
            }
            v.animate().translationZ(f ? px(c, 8) : 0f).setDuration(Ui.FOCUS_MS).start();
        });
        h.item(card);
    }

    /**
     * A small selectable tile with Encore's look: lit (white, its words dark) when selected, ink glass at rest.
     * Its words keep their own colours at rest.
     */
    private static void tileLook(Host h, final ViewGroup tile, Object tag, final int tint) {
        final Context c = tile.getContext();
        final List<TextView> words = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();
        collect(tile, words, colors);
        tile.setFocusable(true);
        tile.setTag(tag);
        tile.setBackground(new YouCharts.Glass(c, RADIUS - 4, tint, false));
        tile.setOnFocusChangeListener((v, f) -> {
            v.setBackground(f ? Frost.glass(v, px(c, RADIUS - 4), true, Ui.FOCUS) : new YouCharts.Glass(c, RADIUS - 4, tint, false));
            for (int i = 0; i < words.size(); i++) words.get(i).setTextColor(f ? (i == 0 ? 0xB3101426 : 0xFF101426) : colors.get(i));
            v.animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).translationZ(f ? px(c, 10) : 0f).setDuration(Ui.FOCUS_MS).start();
        });
        h.item(tile);
    }

    private static void collect(View v, List<TextView> words, List<Integer> colors) {
        if (v instanceof TextView) {
            words.add((TextView) v);
            colors.add(((TextView) v).getCurrentTextColor());
        } else if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), words, colors);
        }
    }

    /** A sideways row that scrolls when it is wider than the page, letting selected things grow past its edges. */
    private static LinearLayout strip(LinearLayout body) {
        Context c = body.getContext();
        HorizontalScrollView hs = Kit.strip(c);
        LinearLayout row = row(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(c, 4), px(c, 6), px(c, 24), px(c, 8));
        hs.addView(row);
        body.addView(hs);
        return row;
    }

    /**
     * A big number with its label in small capitals under it. The number counts up from nothing when the page
     * opens (and again on OK), and is lit with Encore's warm glam gradient.
     */
    private static Runnable stat(LinearLayout into, String before, int value, String label, boolean animate) {
        Context c = into.getContext();
        LinearLayout col = column(c);
        final TextView n = light(c, before + value, 60, TEXT);
        n.setIncludeFontPadding(false);
        // The glow is made again only when the number's height changed (every layout pass used to make a new one).
        n.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            TextView tv = (TextView) v;
            if (tv.getPaint().getShader() != null && b - t == ob - ot) return;
            tv.getPaint().setShader(new LinearGradient(0, 0, 0, v.getHeight(), 0xFFFFF1CC, 0xFFFF9C8C, Shader.TileMode.CLAMP));
        });
        col.addView(n);
        TextView cap = caps(c, label, SOFT);
        cap.setPadding(px(c, 3), px(c, 6), 0, 0);
        col.addView(cap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(c, 52));
        into.addView(col, lp);
        Runnable count = () -> countUp(n, before, value, 0);
        if (animate) countUp(n, before, value, Ui.SLIDE_IN_MS);
        return count;
    }

    private static void countUp(final TextView n, final String before, final int to, int delay) {
        if (to <= 1) return;
        ValueAnimator a = ValueAnimator.ofInt(0, to).setDuration(Math.min(1100, 500 + to * 4L));
        YouCharts.only(n, a);                    // a count already running on this number stops first
        a.setStartDelay(delay);
        a.setInterpolator(new DecelerateInterpolator(2.2f));
        a.addUpdateListener(v -> n.setText(before + v.getAnimatedValue()));
        n.setText(before + 0);
        a.start();
    }

    /** Shown for the moment before the numbers are first worked out; the page is drawn again once they are. */
    private static View waiting(LinearLayout body) {
        TextView t = text(body.getContext(), "Adding up your year…", BODY_SP, SOFT);
        t.setPadding(px(body.getContext(), 4), px(body.getContext(), 24), 0, 0);
        body.addView(t);
        return null;
    }

    // ---- the You page ----------------------------------------------------------------------------------------

    /** The You page, opened from Encore's one "You" button: this year. */
    static View you(LinearLayout body, Host h, YoursData.Data d) {
        return page(body, h, d, 0);
    }

    /** The same page for an earlier year (`back` years back): "See 2025" at its foot opens it. */
    static View year(LinearLayout body, Host h, YoursData.Data d, int back) {
        return page(body, h, d, Math.max(0, back));
    }

    /** Taste profile was a page of its own; it is a section of the You page now, so an old code opens that. */
    static View taste(LinearLayout body, Host h, YoursData.Data d) {
        return page(body, h, d, 0);
    }

    private static View page(LinearLayout body, Host h, YoursData.Data d, int back) {
        MainActivity a = h.activity();
        boolean kid = d != null ? d.kid : Charts.kid;
        h.head(kid ? "MY PAGE" : "YOU", Profiles.current(a)[1]);
        if (d == null) return waiting(body);
        int thisYear = java.util.Calendar.getInstance(d.input.zone).get(java.util.Calendar.YEAR);
        YoursData.Year y = YoursData.year(d, thisYear - back);
        SharedPreferences sp = a.prefs();
        View first = hero(body, h, d, y);
        lists(body, h, d);
        if (kid || Extras.on(sp, "x_taste")) tasteCard(body, h, d);
        people(body, h, d);
        if (Extras.on(sp, "x_year")) {
            yearCard(body, h, d, y);
            highlights(body, h, y);
            if (!kid && !y.best.isEmpty()) {
                section(body, "The best you watched  ·  by IMDb score");
                h.titles(y.best, 4);
            }
        }
        actions(body, h, d, y, back, thisYear);
        if (!kid && !d.input.threads.isEmpty()) {
            section(body, "You keep watching");
            LinearLayout row = strip(body);
            for (final Connections.Connection c : d.input.threads)
                row.addView(h.pill(YoursData.threadName(c.label) + "  ›", (Runnable) () -> h.openConnection(c)));
            h.glassPills(row);
        }
        if (!kid && !d.picks.isEmpty()) {
            section(body, "What's next for you");
            LinearLayout row = strip(body);
            for (YoursData.Pick pk : d.picks) row.addView(pickCard(h, pk));
        }
        if (!kid) {
            TextView note = text(a, "Counted by when you marked titles watched, and Stage's last 300 plays. Hours are an estimate: films by "
                    + "running time where known, Stage by where you stopped.", SMALL_SP, DIM);
            note.setPadding(px(a, 4), px(a, 26), px(a, 40), px(a, 10));
            body.addView(note);
        }
        return first;
    }

    /** The year in a few big numbers over the taste in one sentence. The page's first stop. */
    private static View hero(LinearLayout body, Host h, YoursData.Data d, YoursData.Year y) {
        Context c = body.getContext();
        LinearLayout card = column(c);
        card.setPadding(px(c, 34), px(c, 26), px(c, 34), px(c, 26));
        card.addView(caps(c, (d.kid ? "My " : "Your ") + y.year + (y.soFar ? "  ·  so far" : ""), WARM));
        LinearLayout nums = row(c);
        nums.setPadding(0, px(c, 12), 0, 0);
        final List<Runnable> again = new ArrayList<>();
        long hours = Math.round(y.minutes() / 60.0);
        if (!d.kid && hours >= 1) again.add(stat(nums, "≈", (int) hours, "hours", true));
        again.add(stat(nums, "", y.titles, d.kid ? (y.titles == 1 ? "show" : "shows") : (y.titles == 1 ? "title" : "titles"), true));
        if (y.liked > 0) again.add(stat(nums, "", y.liked, d.kid ? "loved" : "liked", true));
        if (y.streak >= 2) again.add(stat(nums, "", y.streak, "days in a row", true));
        else if (y.days > 0) again.add(stat(nums, "", y.days, y.days == 1 ? "day watching" : "days watching", true));
        card.addView(nums);
        TextView say = light(c, d.sentence, 26, TEXT);
        say.setLineSpacing(0f, 1.1f);
        say.setPadding(0, px(c, 18), px(c, 20), 0);
        card.addView(say);
        if (!d.basis.isEmpty()) {
            TextView basis = text(c, d.basis, SMALL_SP, DIM);
            basis.setPadding(0, px(c, 8), 0, 0);
            card.addView(basis);
        }
        chartCard(h, card, WARM, () -> {
            for (Runnable r : again) r.run();
        });
        body.addView(card, wide(c, 14));
        return card;
    }

    /** The lists, one press each: a big count over the list's name. */
    private static void lists(LinearLayout body, Host h, YoursData.Data d) {
        Context c = body.getContext();
        LinearLayout row = row(c);
        int[] flags = {Library.WATCHLIST, Library.LIKED, Library.WATCHED, Library.DISLIKED};
        int[] counts = {d.watchlist, d.liked, d.watched, d.disliked};
        String[] names = {"Watchlist", "Liked", "Watched", "Disliked"};
        for (int i = 0; i < 4; i++) {
            if (d.kid && flags[i] == Library.DISLIKED) continue;
            LinearLayout t = column(c);
            t.setPadding(px(c, 22), px(c, 16), px(c, 22), px(c, 16));
            t.addView(caps(c, names[i], DIM));
            TextView n = light(c, String.valueOf(counts[i]), 40, TEXT);
            n.setIncludeFontPadding(false);
            n.setPadding(0, px(c, 8), 0, 0);
            t.addView(n);
            tileLook(h, t, new int[]{-1, flags[i]}, i == 0 ? WARM : i == 1 ? YoursData.RAMP[2] : i == 2 ? COOL : 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginEnd(px(c, 14));
            row.addView(t, lp);
        }
        body.addView(row, wide(c, 16));
    }

    // ---- your taste --------------------------------------------------------------------------------------

    /**
     * Your taste: the genre ring with its legend; beside it the eras the titles were made in, and how often the
     * viewer and the critics agree; under it what they never try. A child sees the ring and legend only.
     */
    private static void tasteCard(LinearLayout body, Host h, YoursData.Data d) {
        Context c = body.getContext();
        LinearLayout card = column(c);
        card.setPadding(px(c, 30), px(c, 24), px(c, 30), px(c, 26));
        card.addView(caps(c, d.kid ? "What you love" : "Your taste", COOL));
        final List<Runnable> again = new ArrayList<>();
        if (d.genres.isEmpty()) {
            TextView t = light(c, d.sentence, 22, SOFT);
            t.setPadding(0, px(c, 12), 0, 0);
            card.addView(t);
        } else {
            LinearLayout top = row(c);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.setPadding(0, px(c, 14), 0, 0);
            int n = d.genres.size();
            float[] shares = new float[n];
            int[] colors = new int[n];
            for (int i = 0; i < n; i++) {
                shares[i] = d.genres.get(i).share;
                colors[i] = d.genres.get(i).color;
            }
            YoursData.Slice lead = d.genres.get(0);
            final YouCharts.Donut ring = new YouCharts.Donut(c, shares, colors, Math.round(lead.share * 100) + "%",
                    lead.name.toUpperCase(java.util.Locale.US), true);
            again.add(ring::replay);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(px(c, 210), px(c, 210));
            rl.setMarginEnd(px(c, 22));
            top.addView(ring, rl);
            top.addView(legend(c, d.genres), new LinearLayout.LayoutParams(0, -2, 1f));
            if (!d.kid) top.addView(tasteSide(c, d, again), new LinearLayout.LayoutParams(px(c, 340), -2));
            card.addView(top);
        }
        if (!d.kid && (!d.usual.isEmpty() || !d.blindSpots.isEmpty())) {
            String usual = d.usual.isEmpty() ? "" : "Your usual: " + Taste.join(d.usual) + ".";
            String never = d.blindSpots.isEmpty() ? "" : (usual.isEmpty() ? "" : "   ") + "Never watched yet: " + Taste.join(d.blindSpots) + ".";
            TextView t = text(c, usual + never, BODY_SP, SOFT);
            t.setPadding(0, px(c, 20), 0, 0);
            card.addView(t);
        }
        chartCard(h, card, COOL, () -> {
            for (Runnable r : again) r.run();
        });
        body.addView(card, wide(c, 22));
    }

    /** The ring's legend: a dot of each genre's colour, its name, and its share. */
    private static View legend(Context c, List<YoursData.Slice> slices) {
        LinearLayout col = column(c);
        for (YoursData.Slice s : slices) {
            LinearLayout line = row(c);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, px(c, 5), 0, px(c, 5));
            View dot = new View(c);
            dot.setBackground(Kit.shape(c, -1, s.color, 0));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(c, 12), px(c, 12));
            dl.setMarginEnd(px(c, 12));
            line.addView(dot, dl);
            TextView name = text(c, s.name, BODY_SP + 1, TEXT);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView pct = text(c, Math.round(s.share * 100) + "%", BODY_SP, SOFT);
            pct.setPadding(px(c, 10), 0, px(c, 20), 0);
            line.addView(pct);
            col.addView(line);
        }
        return col;
    }

    /** Beside the ring: the eras (rounded bars) and the critics (one big number). */
    private static View tasteSide(Context c, YoursData.Data d, List<Runnable> again) {
        LinearLayout col = column(c);
        if (!d.decades.isEmpty()) {
            col.addView(caps(c, "Eras", DIM));
            // The five decades with most titles, told in time order.
            List<Map.Entry<Integer, Integer>> all = new ArrayList<>(d.decades.entrySet());
            java.util.Collections.sort(all, (x, z) -> z.getValue() - x.getValue());
            List<Map.Entry<Integer, Integer>> five = new ArrayList<>(all.subList(0, Math.min(5, all.size())));
            java.util.Collections.sort(five, (x, z) -> x.getKey() - z.getKey());
            int max = 1;
            for (Map.Entry<Integer, Integer> e : five) max = Math.max(max, e.getValue());
            String[] names = new String[five.size()], values = new String[five.size()];
            float[] sizes = new float[five.size()];
            int[] colors = new int[five.size()];
            for (int i = 0; i < five.size(); i++) {
                names[i] = five.get(i).getKey() + "s";
                values[i] = String.valueOf(five.get(i).getValue());
                sizes[i] = five.get(i).getValue() / (float) max;
                colors[i] = five.get(i).getValue() == max ? WARM : COOL;
            }
            YouCharts.Bars bars = new YouCharts.Bars(c, names, sizes, values, colors, true);
            again.add(bars::replay);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = px(c, 6);
            col.addView(bars, bl);
        }
        if (d.rated >= 4) {
            TextView cap = caps(c, "You and the critics", DIM);
            cap.setPadding(0, px(c, 16), 0, 0);
            col.addView(cap);
            LinearLayout line = row(c);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setBaselineAligned(false);              // by baseline, two lines of words pushed the number off its top
            TextView big = light(c, Math.round(d.agree * 10f / d.rated) + " in 10", 36, TEXT);
            big.setIncludeFontPadding(false);
            line.addView(big);
            TextView words = text(c, "times you agree with Rotten Tomatoes", SMALL_SP, SOFT);
            words.setPadding(px(c, 10), 0, 0, 0);
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            line.setPadding(0, px(c, 6), 0, 0);
            col.addView(line);
        }
        return col;
    }

    /** The people seen most, then those followed: round faces; OK on someone followed opens their page. */
    private static void people(LinearLayout body, final Host h, YoursData.Data d) {
        if (d.people.isEmpty() || d.kid && d.people.get(0).count < 2) return;
        section(body, d.kid ? "Your stars" : "Your people");
        final LinearLayout row = strip(body);
        final List<String> ids = new ArrayList<>();
        final MainActivity a = h.activity();
        for (final YoursData.Person p : d.people) {
            String line = p.count >= 2 ? "In " + p.count + " you watched" : p.followed ? "Following" : "In " + p.titles.get(0);
            row.addView(h.face(p.name, line, () -> {
                if (!p.id.isEmpty()) h.openPerson(new String[]{p.name, "", p.id});
                else a.notice(p.name + ":  " + TextUtils.join(",  ", p.titles.subList(0, Math.min(4, p.titles.size()))));
            }));
            ids.add(p.id);
        }
        // Portraits for those with an id (the followed): one request, as on a title's page.
        boolean any = false;
        for (String id : ids) any |= !id.isEmpty();
        if (!any) return;
        final int gen = h.gen();
        Ui.work(() -> {
            final Map<String, String> got = Charts.portraits(a.prefs(), ids);
            a.runOnUiThread(() -> {
                if (!h.still(gen)) return;
                for (int k = 0; k < row.getChildCount() && k < ids.size(); k++) {
                    String u = got.get(ids.get(k));
                    Object ph = row.getChildAt(k).getTag(R.id.icon);
                    if (u != null && !u.isEmpty() && ph instanceof ImageView) h.picture(u, (ImageView) ph, px(a, 80));
                }
            });
        });
    }

    // ---- your year -------------------------------------------------------------------------------------------

    private static final String[] MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August",
            "September", "October", "November", "December"};

    /**
     * Your year: the twelve months (busiest lit warm) beside the busiest and quietest; then when the viewer
     * watches (IPTV's clock, with eight plays or more) and how the hours add up.
     */
    private static void yearCard(LinearLayout body, Host h, YoursData.Data d, YoursData.Year y) {
        Context c = body.getContext();
        LinearLayout card = column(c);
        card.setPadding(px(c, 30), px(c, 24), px(c, 30), px(c, 26));
        card.addView(caps(c, (d.kid ? "My year" : "Your year") + "  ·  " + y.year, WARM));
        final List<Runnable> again = new ArrayList<>();
        if (y.titles == 0) {
            TextView t = light(c, d.kid ? "Watch something and say you watched it: your year shows up here."
                    : "Mark titles as watched and your year fills in here, month by month.", 22, SOFT);
            t.setPadding(0, px(c, 12), 0, 0);
            card.addView(t);
        } else {
            LinearLayout top = row(c);
            top.setPadding(0, px(c, 14), 0, 0);
            int upTo = y.soFar ? java.util.Calendar.getInstance(d.input.zone).get(java.util.Calendar.MONTH) + 1 : 12;
            final YouCharts.Months chart = new YouCharts.Months(c, y.months, y.busiest, upTo, true);
            again.add(chart::replay);
            top.addView(chart, new LinearLayout.LayoutParams(0, px(c, 190), 1f));
            LinearLayout side = column(c);
            side.setPadding(px(c, 34), px(c, 6), 0, 0);
            side.addView(caps(c, "Busiest", DIM));
            side.addView(light(c, MONTHS[y.busiest], 34, TEXT));
            side.addView(text(c, y.months[y.busiest] + (y.months[y.busiest] == 1 ? " title" : " titles"), BODY_SP, SOFT));
            if (!d.kid && y.quietest >= 0 && y.quietest != y.busiest) {
                TextView q = caps(c, "Quietest", DIM);
                q.setPadding(0, px(c, 16), 0, 0);
                side.addView(q);
                side.addView(text(c, MONTHS[y.quietest] + "  ·  " + y.months[y.quietest], BODY_SP, SOFT));
            }
            top.addView(side, new LinearLayout.LayoutParams(px(c, 250), -2));
            card.addView(top);
        }
        if (!d.kid && (d.plays >= 8 || y.minutes() >= 60)) card.addView(rhythm(c, d, y));
        chartCard(h, card, YoursData.RAMP[4], () -> {
            for (Runnable r : again) r.run();
        });
        body.addView(card, wide(c, 22));
    }

    /** When the viewer watches (a clock of IPTV's plays) and how the year's hours were counted. */
    private static View rhythm(Context c, YoursData.Data d, YoursData.Year y) {
        LinearLayout line = row(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, px(c, 22), 0, 0);
        if (d.plays >= 8) {
            line.addView(new YouCharts.Clock(c, d.hours), new LinearLayout.LayoutParams(px(c, 150), px(c, 150)));
            LinearLayout words = column(c);
            words.setPadding(px(c, 22), 0, px(c, 20), 0);
            words.addView(caps(c, "When you watch", DIM));
            TextView w = light(c, d.when.isEmpty() ? "All through the day" : "Mostly " + d.when, 28, TEXT);
            w.setPadding(0, px(c, 4), 0, px(c, 4));
            words.addView(w);
            words.addView(text(c, "From when your last " + d.plays + " plays in Stage began", SMALL_SP, DIM));
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        if (y.minutes() >= 60) {
            LinearLayout hours = column(c);
            hours.addView(caps(c, "How the hours add up", DIM));
            String films = y.filmMin > 0 ? "Films  ≈ " + Math.round(y.filmMin / 60.0) + " h" : "";
            String iptv = y.iptvMin > 0 ? "Stage  ≈ " + Math.round(y.iptvMin / 60.0) + " h" : "";
            TextView t = text(c, films + (films.isEmpty() || iptv.isEmpty() ? "" : "\n") + iptv, BODY_SP + 2, TEXT);
            t.setLineSpacing(0f, 1.25f);
            t.setPadding(0, px(c, 6), 0, 0);
            hours.addView(t);
            line.addView(hours, new LinearLayout.LayoutParams(px(c, 250), -2));
        }
        return line;
    }

    /**
     * The year's highlights, a tile each: the title of the year, the binge, the critics, who was seen most, one
     * surprise. A tile about a title opens it with OK.
     */
    private static void highlights(LinearLayout body, Host h, YoursData.Year y) {
        if (y.highlights.isEmpty()) return;
        section(body, "Highlights");
        LinearLayout row = strip(body);
        Context c = body.getContext();
        for (YoursData.Card k : y.highlights) {
            LinearLayout t = column(c);
            t.setPadding(px(c, 22), px(c, 18), px(c, 22), px(c, 18));
            t.addView(caps(c, k.kicker, k.color));
            TextView big = light(c, k.big, 30, TEXT);
            big.setSingleLine(true);
            big.setEllipsize(TextUtils.TruncateAt.END);
            big.setPadding(0, px(c, 6), 0, px(c, 4));
            t.addView(big);
            TextView line = text(c, k.line, SMALL_SP, SOFT);
            line.setMaxLines(2);
            line.setEllipsize(TextUtils.TruncateAt.END);
            t.addView(line);
            final YoursData.Card card = k;
            // A tile with no title behind it says its whole line (cut to two lines on the tile) when OK is pressed.
            tileLook(h, t, k.item != null ? k.item : (Runnable) () -> h.activity().notice(card.big + "  " + card.line), k.color);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(c, 320), px(c, 160));
            lp.setMarginEnd(px(c, 16));
            row.addView(t, lp);
        }
    }

    /** Surprise me, Share, and the other years: one row of tiles. */
    private static void actions(LinearLayout body, final Host h, YoursData.Data d, YoursData.Year y, int back, int thisYear) {
        Context c = body.getContext();
        SharedPreferences sp = h.activity().prefs();
        LinearLayout row = row(c);
        if (!d.kid && Extras.on(sp, "x_taste"))
            action(row, h, "Surprise me", "Five titles", d.blindSpots.isEmpty() ? "From outside your usual genres"
                    : "Never tried: " + d.blindSpots.get(0), (Runnable) h::surprise, COOL);
        if (!d.kid && Extras.on(sp, "x_share"))
            action(row, h, "Share", "Your watchlist", d.watchlist + (d.watchlist == 1 ? " title" : " titles") + " for a phone",
                    new int[]{SHARE, 0}, WARM);
        if (d.years.contains(y.year - 1))
            action(row, h, "Earlier", "See " + (y.year - 1), "That year, the same way", new int[]{YEAR, back + 1}, YoursData.RAMP[3]);
        if (back > 0) action(row, h, "Now", "See " + thisYear, "Back to this year", (Runnable) () -> h.back(back), YoursData.RAMP[6]);   // steps back, not a push: Back would walk every year
        if (row.getChildCount() > 0) body.addView(row, wide(c, 30));
    }

    private static void action(LinearLayout row, Host h, String kicker, String big, String small, Object tag, int tint) {
        Context c = row.getContext();
        LinearLayout t = column(c);
        t.setPadding(px(c, 22), px(c, 16), px(c, 22), px(c, 16));
        t.addView(caps(c, kicker, tint));
        TextView b = light(c, big, 28, TEXT);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(0, px(c, 6), 0, px(c, 2));
        t.addView(b);
        TextView s = text(c, small, SMALL_SP, SOFT);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(s);
        tileLook(h, t, tag, tint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginEnd(px(c, 14));
        row.addView(t, lp);
    }

    /**
     * A recommendation as a wide card: its picture when already known (no new request; else its name on glass),
     * the name, and the one reason it is here. OK opens its page and Menu its quick menu, as on any title.
     */
    private static View pickCard(Host h, YoursData.Pick pk) {
        final Context c = h.activity();
        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setTag(pk.item);
        card.setClipChildren(false);
        final FrameLayout frame = new FrameLayout(c);
        frame.setBackground(Kit.shape(c, 12, 0x24FFFFFF, 0x2EFFFFFF));
        Kit.round(c, frame, 12);
        String wide = Charts.knownBackdrop(pk.item[3]);
        if (wide != null && !wide.isEmpty()) {
            Art pic = new Art(c);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
            h.picture(wide.replace("s1440", "s640"), pic, px(c, 260));
        } else {
            TextView name = light(c, pk.item[0], 22, 0xE6FFFFFF);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(c, 14), 0, px(c, 14), 0);
            frame.addView(name, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        }
        card.addView(frame, new LinearLayout.LayoutParams(px(c, 260), px(c, 146)));
        final TextView n = text(c, pk.item[0] + (pk.item[1].isEmpty() ? "" : "  (" + pk.item[1] + ")"), SMALL_SP + 1, 0xE6FFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(px(c, 2), px(c, 9), px(c, 2), 0);
        card.addView(n, new LinearLayout.LayoutParams(px(c, 260), -2));
        TextView why = text(c, pk.reason, SMALL_SP, SOFT);
        why.setMaxLines(2);
        why.setEllipsize(TextUtils.TruncateAt.END);
        why.setPadding(px(c, 2), px(c, 3), px(c, 2), 0);
        card.addView(why, new LinearLayout.LayoutParams(px(c, 260), -2));
        card.setOnFocusChangeListener((v, f) -> {
            frame.animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f).translationZ(f ? px(c, 10) : 0f).setDuration(Ui.FOCUS_MS).start();
            frame.setForeground(f ? Kit.shape(c, 12, 0, 0xFFFFFFFF) : null);
            n.setTextColor(f ? 0xFFFFFFFF : 0xE6FFFFFF);
        });
        h.item(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(c, 4), px(c, 4), px(c, 18), 0);
        card.setLayoutParams(lp);
        return card;
    }

    // ---- share watchlist ----------------------------------------------------------------------------------

    /** The share page's code, kept while the watchlist is unchanged. */
    private static String shareText = "";
    private static Qr shareQr;

    /**
     * Share watchlist: a big code for a phone's camera on the left (the titles as plain text, then a short code),
     * and on the right what the phone gets: the first titles, the code itself, and Import for someone else's.
     */
    static View share(LinearLayout body, final Host h) {
        MainActivity a = h.activity();
        final List<String[]> mine = Library.list(a.prefs(), Library.WATCHLIST);
        h.head("SHARE WATCHLIST", mine.size() + (mine.size() == 1 ? " title" : " titles"));
        LinearLayout row = new LinearLayout(a);
        row.setPadding(px(a, 2), px(a, 18), 0, 0);
        if (!mine.isEmpty()) {
            String now = Taste.shareText(Profiles.current(a)[1], mine);
            synchronized (Yours.class) {
                if (!now.equals(shareText)) {
                    shareText = now;
                    shareQr = Qr.encode(now.getBytes(java.nio.charset.StandardCharsets.UTF_8), -1);
                }
            }
            LinearLayout left = new LinearLayout(a);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setGravity(Gravity.CENTER_HORIZONTAL);
            left.addView(new Taste.Code(a, shareQr), new LinearLayout.LayoutParams(px(a, 290), px(a, 290)));
            TextView under = text(a, "Point a phone's camera here", SMALL_SP, SOFT);
            under.setPadding(0, px(a, 10), 0, 0);
            left.addView(under);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
            ll.setMarginEnd(px(a, 34));
            row.addView(left, ll);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(row);
        TextView say = light(a, mine.isEmpty() ? "Your watchlist is empty" : "Take your watchlist with you", 28, TEXT);
        col.addView(say);
        TextView how = text(a, mine.isEmpty() ? "Save a few titles and a code appears here for a phone to read. You can still bring in someone else's list: choose Import and enter their code."
                : "The phone shows the list as plain text, ready to send to anyone. Its last line is a short code: on another TV with this home screen, Import it to add the same titles.", BODY_SP, SOFT);
        how.setLineSpacing(0f, 1.3f);
        how.setPadding(0, px(a, 8), px(a, 40), 0);
        col.addView(how);
        if (!mine.isEmpty()) {
            TextView cap = caps(a, "On it", DIM);
            cap.setPadding(0, px(a, 16), 0, px(a, 4));
            col.addView(cap);
            StringBuilder list = new StringBuilder();
            int n = Math.min(6, mine.size());
            for (int i = 0; i < n; i++)
                list.append(i == 0 ? "" : "\n").append(mine.get(i)[0]).append(mine.get(i)[1].isEmpty() ? "" : "  (" + mine.get(i)[1] + ")");
            if (mine.size() > n) list.append("\n… and ").append(mine.size() - n).append(" more");
            TextView titles = text(a, list.toString(), BODY_SP, TEXT);
            titles.setLineSpacing(0f, 1.25f);
            col.addView(titles);
            TextView code = text(a, Taste.code(mine, 40), SMALL_SP, SOFT);
            code.setTypeface(Typeface.MONOSPACE);
            code.setMaxLines(2);
            code.setEllipsize(TextUtils.TruncateAt.END);
            code.setPadding(px(a, 12), px(a, 8), px(a, 12), px(a, 8));
            code.setBackground(new YouCharts.Glass(a, 12, 0, false));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
            cl.topMargin = px(a, 14);
            cl.setMarginEnd(px(a, 40));
            col.addView(code, cl);
        }
        LinearLayout acts = new LinearLayout(a);
        acts.setPadding(0, px(a, 16), 0, 0);
        View importer = h.button("Import a code", false, h::importWatchlist);
        acts.addView(importer);
        col.addView(acts);
        TextView note = text(a, "Nothing leaves this TV until a phone reads the screen. To enter a long code, the Fire TV phone app's keyboard lets you paste it.", SMALL_SP, DIM);
        note.setPadding(0, px(a, 12), px(a, 40), 0);
        col.addView(note);
        return importer;
    }
}
