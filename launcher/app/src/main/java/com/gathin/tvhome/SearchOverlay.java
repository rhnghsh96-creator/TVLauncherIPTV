package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One search for everything, as a pane of glass in the middle of the home screen: a box, and under it, as the words
 * are typed or dictated, what matches in rows by kind (see SearchGroups): the top result; films and series (Encore:
 * first what is already in the viewer's own lists, then the catalogue); titles and live channels in the IPTV
 * library; followed people; installed apps; sports teams. Each row runs sideways, Up and Down move between rows,
 * Back closes.
 *
 * What is on the stick (Encore's lists, the IPTV library, the apps) shows as soon as the typing pauses; what is asked
 * of the network (the catalogue, the teams) fills its own row when it comes, in place, and the selector stays on
 * what it was on. Newer words always win: an answer to older ones is dropped.
 *
 * A film or series opens its page in Encore, where the viewer chooses how to watch it; an IPTV title opens its page in
 * the IPTV player, a channel plays, an app opens, a team opens Sports.
 *
 * Opened from Watch Next's own search box, the pane looks only inside Watch Next, with one item to widen the same
 * words to everything.
 */
final class SearchOverlay {

    private static final String TAG = "SearchOverlay";
    private final MainActivity a;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** One worker for what is on the stick, shared by every search pane: quick, and in order. */
    private static final ExecutorService work = Executors.newSingleThreadExecutor();
    /** The network questions (the catalogue, the teams) run beside it, so a slow answer never holds up the stick's. */
    private static final ExecutorService net = Executors.newFixedThreadPool(2);
    private float d = 2f;
    private FrameLayout layer;
    private EditText box;
    private LinearLayout results;
    private TextView hint;
    /** Counts searches; read by the workers too, so a search overtaken by newer words is skipped. */
    private volatile int asked;
    /** True while the pane was opened from Watch Next's own search box. */
    private boolean onlyNext;

    /** One result in a row. `id` names it among all rows ("title:tm123"), so the selector finds it again after a redraw. */
    static final class Hit {
        final String id, glyph, name, note;
        final Runnable press;
        /** A film or series from Encore: the title itself, for Menu (Encore's quick menu). */
        String[] title;

        Hit(String id, String glyph, String name, String note, Runnable press) {
            this.id = id;
            this.glyph = glyph;
            this.name = name;
            this.note = note == null ? "" : note;
            this.press = press;
        }
    }

    // What has been found for the words on show, by source.
    /** Inside Watch Next: {the title, where it sits there}. Then the rest of the catalogue. */
    private List<Object[]> inNext = new ArrayList<>();
    private List<String[]> elsewhere = new ArrayList<>();
    /** Series and studios whose name matches: {kind, Wikidata id, name, other words} (see Franchise.find). */
    private List<String[]> sets = new ArrayList<>();
    private List<Hit> iptvTitles = new ArrayList<>(), channels = new ArrayList<>(), people = new ArrayList<>(),
            apps = new ArrayList<>(), teams = new ArrayList<>(), onTv = new ArrayList<>();
    /** The words the stick's sources have answered; the catalogue and the teams still being asked. */
    private String localFor = "";
    private boolean askingCatalogue, askingTeams;
    /** The installed apps, {label, package, activity}, read once each time the pane opens. */
    private volatile List<String[]> installed;

    /** Each row's box (heading + its results), its results, and what it shows now (so an unchanged row is left alone). */
    private final LinearLayout[] groupBox = new LinearLayout[SearchGroups.COUNT];
    private final LinearLayout[] groupItems = new LinearLayout[SearchGroups.COUNT];
    private final String[] groupShows = new String[SearchGroups.COUNT];
    /** The top result and the words it was chosen for: kept while the selector is in the rows. */
    private Hit top;
    private String topFor = "";

    SearchOverlay(MainActivity a) {
        this.a = a;                     // made with the activity, before it has a screen: sizes are read when it opens
    }

    private int px(float dp) {
        return (int) (dp * d);
    }

    boolean isOpen() {
        return layer != null;
    }

    void show(String words) {
        show(words, false);
    }

    /** Opens the pane; with `words` it searches at once. With `nextOnly` it looks only inside Watch Next. */
    void show(String words, boolean nextOnly) {
        if (layer != null) return;
        onlyNext = nextOnly;
        clearFound();
        top = null;
        topFor = "";
        d = a.getResources().getDisplayMetrics().density;
        layer = new FrameLayout(a);
        layer.setBackgroundColor(0x59050608);                 // the home screen stays in view around the pane
        layer.setClickable(true);
        final LinearLayout pane = new LinearLayout(a);
        pane.setOrientation(LinearLayout.VERTICAL);
        // The home screen's own glass (it shows the wallpaper behind it), under a light veil so words stay clear on any picture.
        GradientDrawable veil = new GradientDrawable();
        veil.setCornerRadius(px(28));
        veil.setColor(0x4D0B0C12);
        pane.setBackground(new LayerDrawable(new Drawable[]{Frost.panel(pane, px(28)), veil}));
        pane.setPadding(px(12), px(8), px(12), px(12));
        LinearLayout topBar = new LinearLayout(a);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(px(16), 0, px(12), 0);
        topBar.addView(text("⌕", 24, 0xD9FFFFFF));
        box = new EditText(a);
        box.setHint(boxHint());
        box.setHintTextColor(0x99FFFFFF);
        box.setTextColor(0xFFFFFFFF);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        box.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        box.setSingleLine(true);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        box.setPadding(px(14), 0, px(8), 0);
        box.setBackground(null);
        topBar.addView(box, new LinearLayout.LayoutParams(0, px(56), 1f));
        // The box being typed in is the selected thing: a brighter field with a white rim (its words stay white).
        final java.util.function.Function<Boolean, Drawable> field = on -> {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(px(18));
            g.setColor(on ? 0x2EFFFFFF : 0x14FFFFFF);
            g.setStroke(on ? px(2) : Math.max(1, px(0.75f)), on ? 0xF2FFFFFF : 0x33FFFFFF);
            return g;
        };
        topBar.setBackground(field.apply(true));
        box.setOnFocusChangeListener((v, f) -> topBar.setBackground(field.apply(f)));
        topBar.addView(phoneChip(), new LinearLayout.LayoutParams(-2, px(34)));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.setMargins(px(4), px(4), px(4), px(6));
        pane.addView(topBar, tl);
        ScrollView scroll = Kit.glidingList(a);      // moves to the selected row in one glide (Kit.Glide)
        scroll.setVerticalScrollBarEnabled(false);
        results = new LinearLayout(a);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setClipChildren(false);
        scroll.addView(results);
        buildGroups();
        // The results take only the room left after the box and the help line: with plain wrap-content they took
        // it all once there were a few, and the help line ("Searching…", what OK does) was squeezed to nothing.
        pane.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        hint = text("", 12, 0xB3FFFFFF);
        hint.setPadding(px(16), px(6), px(16), px(4));
        pane.addView(hint);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(px(760), -2, Gravity.CENTER_HORIZONTAL);
        cl.topMargin = px(56);
        cl.bottomMargin = px(36);
        layer.addView(pane, cl);
        layer.setTag(R.id.label, UiAudit.PANE);          // drawn over the home screen: its pictures are not under buttons
        a.addContentView(layer, new ViewGroup.LayoutParams(-1, -1));
        layer.setAlpha(0f);
        pane.setScaleX(0.97f);
        pane.setScaleY(0.97f);
        layer.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
        pane.animate().scaleX(1f).scaleY(1f).setDuration(Ui.MOVE_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                .withEndAction(() -> Frost.refresh(pane)).start();

        if (!onlyNext) readApps();
        box.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Searched once the typing pauses; newer words drop whatever was being asked for the old ones.
                main.removeCallbacksAndMessages(SearchOverlay.this);
                asked++;
                main.postAtTime(SearchOverlay.this::look, SearchOverlay.this, android.os.SystemClock.uptimeMillis() + SearchGroups.PAUSE_MS);
            }
        });
        box.setOnEditorActionListener((v, action, e) -> {
            main.removeCallbacksAndMessages(SearchOverlay.this);
            if (!box.getText().toString().trim().equals(localFor)) look();
            InputMethodManager imm = (InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(box.getWindowToken(), 0);
            main.postDelayed(() -> {
                if (results != null) focusFirst();
            }, 250);
            return true;
        });
        box.requestFocus();
        draw("");
        if (words != null && !words.trim().isEmpty()) {
            box.setText(words.trim());
            box.setSelection(box.getText().length());
        } else {
            // The keyboard comes up by itself, so the microphone button can dictate straight away.
            main.postDelayed(() -> {
                if (box == null || !box.isAttachedToWindow()) return;
                InputMethodManager imm = (InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(box, 0);
            }, 260);
        }
    }

    private String boxHint() {
        return onlyNext ? "Search Encore" : "Search films, TV, channels, apps, sports";
    }

    private void clearFound() {
        inNext = new ArrayList<>();
        elsewhere = new ArrayList<>();
        sets = new ArrayList<>();
        iptvTitles = new ArrayList<>();
        channels = new ArrayList<>();
        people = new ArrayList<>();
        apps = new ArrayList<>();
        teams = new ArrayList<>();
        localFor = "";
        askingCatalogue = false;
        askingTeams = false;
    }

    /**
     * "Type on phone" at the right end of the box (Right from the end of the words reaches it): a phone on the same
     * Wi-Fi types the words, they land in the box and search as if typed here.
     */
    private TextView phoneChip() {
        final TextView chip = text("Type on phone", 12, 0xD9FFFFFF);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(px(12), 0, px(12), 0);
        chip.setFocusable(true);
        chip.setClickable(true);
        final java.util.function.Function<Boolean, Drawable> look = on -> {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(px(17));
            g.setColor(on ? 0xF2FFFFFF : 0x1FFFFFFF);
            return g;
        };
        chip.setBackground(look.apply(false));
        chip.setOnFocusChangeListener((v, f) -> {
            chip.setBackground(look.apply(f));
            chip.setTextColor(f ? 0xFF16161C : 0xD9FFFFFF);
        });
        final EditText into = box;
        chip.setOnClickListener(v -> PhoneType.open(a, boxHint(),
                new PhoneType.Box[]{new PhoneType.Box(into, "Search for", PhoneType.TEXT)}, null));
        return chip;
    }

    void close() {
        // Encore's quick menu, opened on a result, goes with the pane: left behind it took every key over the home
        // screen (or the page) and no other quick menu could open.
        if (a.today != null) a.today.closeQuick();
        if (layer == null) return;
        main.removeCallbacksAndMessages(this);
        asked++;
        final View gone = layer;
        InputMethodManager imm = (InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null && box != null) imm.hideSoftInputFromWindow(box.getWindowToken(), 0);
        layer = null;
        box = null;
        results = null;
        for (int g = 0; g < SearchGroups.COUNT; g++) {
            groupBox[g] = null;
            groupItems[g] = null;
            groupShows[g] = null;
        }
        gone.animate().alpha(0f).setDuration(Ui.FOCUS_MS).withEndAction(() -> {
            if (gone.getParent() instanceof ViewGroup) ((ViewGroup) gone.getParent()).removeView(gone);
        }).start();
        a.armQuiet();                    // the home screen's quiet wait starts again from now, not from the last key before
    }

    /**
     * Back closes the pane; every other key goes on to the box and the results as usual, except that the arrows
     * and Menu never reach what is under the pane: Down past the last result used to land on a dock tile (and OK
     * then opened that app), Up and Right on the top bar, and Menu opened the Control Center under the pane.
     */
    boolean onKey(KeyEvent e) {
        if (a.today != null && a.today.quickOpen()) return a.today.quickKey(e);
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            // Menu on a title: what can be done to it without opening it (Encore's quick menu, over the pane).
            View f = layer == null ? null : layer.findFocus();
            Object t = f == null ? null : f.getTag(R.id.still_id);
            if (e.getAction() == KeyEvent.ACTION_UP && t instanceof String[] && a.today != null) a.today.quickMenu((String[]) t, null);
            return true;
        }
        int dir = k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                : k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : k == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
        // Up and Down from a result go to the row above or below, to its first result in view nearest the selector's
        // place across: the rows are a list of rows, not a grid of pieces that happen to line up.
        if ((dir == View.FOCUS_UP || dir == View.FOCUS_DOWN) && layer != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            View from = layer.findFocus();
            int g = groupOf(from);
            if (g >= 0) {
                View to = rowNeighbour(g, from, dir == View.FOCUS_DOWN ? 1 : -1);
                if (to != null) to.requestFocus();
                else if (dir == View.FOCUS_UP && box != null) box.requestFocus();
                return true;
            }
        }
        if (a.plainKey(e)) return true;              // the box moved its cursor, or a row slid along
        if (dir == 0) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN || layer == null) return true;
        // Left or Right past a row's end stays put: it never jumps into another row.
        if ((dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT) && groupOf(layer.findFocus()) >= 0) return true;
        // Nothing in the pane took the arrow, so Android would move focus by itself, out of the pane if nothing in
        // it lies that way. The pane moves it instead, and only to its own box and rows.
        View from = layer.findFocus();
        if (from == null) {
            if (box != null) box.requestFocus();
            return true;
        }
        if (dir == View.FOCUS_DOWN && groupOf(from) < 0) {           // from the box (or the phone chip): the first row
            focusFirst();
            return true;
        }
        // Searched among the pane's own things only: a search over the whole window found the page under the pane
        // nearest (the pane floats over it), threw that away, and Down from the box reached nothing.
        View next = Kit.nextWithin(layer, from, dir);
        if (next == null) {
            View any = from.focusSearch(dir);
            if (any != null && any != from && inside(any, layer)) next = any;
        }
        if (next != null && next != from) next.requestFocus(dir);
        return true;
    }

    private static boolean inside(View v, View layer) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == layer) return true;
        return false;
    }

    /** The row a view is a result of, or -1 (the box, the phone chip, nothing). */
    private int groupOf(View v) {
        if (v == null) return -1;
        for (int g = 0; g < SearchGroups.COUNT; g++) if (groupItems[g] != null && v.getParent() == groupItems[g]) return g;
        return -1;
    }

    /** In the next row with results that way (`step` 1 down, -1 up), the result nearest across to `from`; or null. */
    private View rowNeighbour(int g, View from, int step) {
        int[] at = new int[2];
        from.getLocationOnScreen(at);
        int middle = at[0] + from.getWidth() / 2;
        for (int n = g + step; n >= 0 && n < SearchGroups.COUNT; n += step) {
            LinearLayout items = groupItems[n];
            if (items == null || groupBox[n].getVisibility() != View.VISIBLE || items.getChildCount() == 0) continue;
            View best = null;
            int bestGap = Integer.MAX_VALUE;
            for (int i = 0; i < items.getChildCount(); i++) {
                View c = items.getChildAt(i);
                c.getLocationOnScreen(at);
                int gap = Math.abs(at[0] + c.getWidth() / 2 - middle);
                if (gap < bestGap) {
                    best = c;
                    bestGap = gap;
                }
            }
            return best;
        }
        return null;
    }

    private void focusFirst() {
        for (int g = 0; g < SearchGroups.COUNT; g++) {
            LinearLayout items = groupItems[g];
            if (items != null && groupBox[g].getVisibility() == View.VISIBLE && items.getChildCount() > 0) {
                items.getChildAt(0).requestFocus();
                return;
            }
        }
    }

    // ---- looking ---------------------------------------------------------------------------------------

    /** Reads the installed apps once, on the stick's worker, for the Apps row. */
    private void readApps() {
        installed = null;
        work.execute(() -> {
            List<String[]> out = new ArrayList<>();
            try {
                PackageManager pm = a.getPackageManager();
                // TV entries first, then apps that only have a phone launcher entry; one entry per app.
                List<ResolveInfo> found = new ArrayList<>(pm.queryIntentActivities(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0));
                found.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0));
                Set<String> seen = new HashSet<>();
                for (ResolveInfo ri : found) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName, cls = ri.activityInfo.name;
                    if (MainActivity.class.getName().equals(cls)) continue;       // the home screen itself
                    if (!seen.add(pkg)) continue;
                    out.add(new String[]{String.valueOf(ri.loadLabel(pm)), pkg, cls});
                }
            } catch (Exception e) {
                Log.w(TAG, "apps not read: " + e.getClass().getSimpleName());
            }
            installed = out;
        });
    }

    private void look() {
        if (box == null) return;
        final String words = box.getText().toString().trim();
        final int mineAsk = ++asked;
        if (words.length() < 2) {
            clearFound();
            draw(words);
            return;
        }
        hint.setText("Searching…");
        final boolean wide = !onlyNext;
        final boolean kid = Profiles.kid(a);
        // IPTV only for a signed-in account, and not in a child's profile (its categories kept from children are
        // the IPTV screen's own to decide); otherwise those rows are simply not there.
        final boolean iptv = wide && !kid && Xtream.signedIn(a);
        work.execute(() -> {
            // Overtaken by newer words while waiting: skipped, so the queue never fills with old searches.
            if (!SearchGroups.current(mineAsk, asked)) return;
            // Watch Next first: the viewer's own lists, then what its page is showing. All of it is on the stick.
            final List<Object[]> found = new ArrayList<>();
            // Series and studios by name (Dune, Star Wars, Pixar), from the stick: famous ones, followed, opened before.
            List<String[]> named = new ArrayList<>();
            try {
                named = Franchise.find(words, Franchise.known(a.prefs(), kid));
            } catch (Exception e) {
                Log.w(TAG, "collection search failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> setsFound = named;
            try {
                String want = words.toLowerCase(Locale.US);
                int most = onlyNext ? 12 : 4;
                Set<String> seen = new HashSet<>();
                Object[][] own = {{Library.WATCHLIST, "Watchlist"}, {Library.LIKED, "Liked"}, {Library.WATCHED, "Watched"}};
                for (Object[] list : own) {
                    for (String[] t : Library.list(a.prefs(), (Integer) list[0])) {
                        if (t[0].toLowerCase(Locale.US).contains(want) && seen.add(t[3]) && found.size() < most) found.add(new Object[]{t, list[1]});
                    }
                }
                Charts.load(a.prefs());
                for (int pass = 0; pass < 3; pass++) {              // recommendations, then followed people, then the charts
                    for (Object[] e : Charts.shown()) {
                        String key = (String) e[1];
                        int kind = Charts.PICKS.equals(key) ? 0 : Charts.PEOPLE.equals(key) ? 1 : 2;
                        String[] t = (String[]) e[0];
                        if (kind != pass || !t[0].toLowerCase(Locale.US).contains(want) || !seen.add(t[3]) || found.size() >= most) continue;
                        found.add(new Object[]{t, pass == 0 ? "Recommended" : pass == 1 ? "People you follow" : "In the charts"});
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Encore search failed: " + e.getClass().getSimpleName());
            }
            final List<Hit> titlesFound = new ArrayList<>(), liveFound = new ArrayList<>(), peopleFound = new ArrayList<>(),
                    appsFound = new ArrayList<>(), onTvFound = new ArrayList<>();
            if (wide) {
                if (iptv) iptvSearch(words, titlesFound, liveFound);
                if (iptv) onTvSearch(words, onTvFound);
                peopleSearch(words, peopleFound);
                appSearch(words, appsFound);
            }
            main.post(() -> {
                if (!SearchGroups.current(mineAsk, asked) || results == null) return;
                inNext = found;
                sets = setsFound;
                iptvTitles = titlesFound;
                channels = liveFound;
                onTv = onTvFound;
                people = peopleFound;
                apps = kid ? onHomeOnly(appsFound) : appsFound;
                localFor = words;
                draw(words);
            });
        });
        if (!wide) return;
        // From the network, each in its own time; until it answers its row keeps the last answer to these words.
        elsewhere = new ArrayList<>();
        teams = new ArrayList<>();
        askingCatalogue = true;
        askingTeams = words.length() >= 3;
        net.execute(() -> {
            if (!SearchGroups.current(mineAsk, asked)) return;
            List<String[]> got = new ArrayList<>();
            try {
                got = Charts.search(a.prefs(), words);
            } catch (Exception e) {
                Log.w(TAG, "catalogue search failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> list = got;
            main.post(() -> {
                if (!SearchGroups.current(mineAsk, asked) || results == null) return;
                elsewhere = list;
                askingCatalogue = false;
                draw(words);
            });
        });
        if (!askingTeams) return;
        net.execute(() -> {
            if (!SearchGroups.current(mineAsk, asked)) return;
            List<String[]> got = Sports.search(words);
            final List<Hit> found = new ArrayList<>();
            if (got != null) {
                List<String> names = new ArrayList<>();
                for (String[] t : got) names.add(t[2]);
                for (int i : SearchGroups.best(names, words, SearchGroups.MOST)) {
                    String[] t = got.get(i);
                    found.add(new Hit("team:" + t[0] + ":" + t[1], "◉", t[2], t[3], () -> {
                        close();
                        SportsActivity.open(a);
                    }));
                }
            }
            main.post(() -> {
                if (!SearchGroups.current(mineAsk, asked) || results == null) return;
                teams = found;
                askingTeams = false;
                draw(words);
            });
        });
    }

    /** Titles and live channels in the IPTV library (on the stick). Never logs the account or its addresses. */
    private void iptvSearch(String words, List<Hit> titles, List<Hit> live) {
        try {
            IptvDb db = IptvDb.get(a);
            String rank = Xtream.rank(a);
            List<Xtream.Item> all = new ArrayList<>(db.search(words, Xtream.MOVIES, SearchGroups.MOST, "", rank));
            all.addAll(db.search(words, Xtream.SERIES, SearchGroups.MOST, "", rank));
            List<String> names = new ArrayList<>();
            for (Xtream.Item x : all) names.add(x.title());
            for (int i : SearchGroups.best(names, words, SearchGroups.MOST - 1)) {    // room for "All Stage results"
                final Xtream.Item x = all.get(i);
                List<String> note = new ArrayList<>();
                note.add(x.kind == Xtream.SERIES ? "Series" : "Film");
                if (!x.year.isEmpty()) note.add(x.year);
                if (x.versions > 1) note.add(x.versions + " versions");
                titles.add(new Hit("iptv:" + x.key(), x.kind == Xtream.SERIES ? "≡" : "▶", x.title(), TextUtils.join("  ·  ", note), () -> {
                    close();
                    a.startActivity(MainActivity.iptvIntent(a, x.key()));
                }));
            }
            List<Xtream.Item> chans = db.search(words, Xtream.LIVE, SearchGroups.MOST * 2);
            names = new ArrayList<>();
            for (Xtream.Item x : chans) names.add(x.title());
            for (int i : SearchGroups.best(names, words, SearchGroups.MOST)) {
                final Xtream.Item x = chans.get(i);
                live.add(new Hit("ch:" + x.key(), "●", x.title(), "Live", () -> {
                    close();
                    HomeChannels.open(a, x.key());
                }));
            }
        } catch (Exception e) {
            Log.w(TAG, "IPTV search failed: " + e.getClass().getSimpleName());
        }
    }

    /**
     * Programmes whose titles match, from the guide kept on the stick and the games Sports found on a channel:
     * "Arsenal v Chelsea · Sky Sports PL · Sat 12:30". OK tunes in to one on now, else sets (or takes away) a
     * reminder. No network: only what the Live TV Guide and IPTV have already read.
     */
    private void onTvSearch(String words, List<Hit> out) {
        try {
            long now = System.currentTimeMillis();
            List<GuideMatch.OnAir> all = new ArrayList<>(IptvDb.get(a).guideSearch(words, now, 80));
            for (Sports.Game g : GuideData.games()) {
                if (g.channel == null || g.start <= 0 || g.done()) continue;
                all.add(new GuideMatch.OnAir(g.away.name + " v " + g.home.name, g.channel.name, g.channel.key(), g.start,
                        g.start + (g.playing() ? 3 : 2) * 3600_000L));
            }
            java.util.TimeZone tz = java.util.TimeZone.getDefault();
            boolean h24 = android.text.format.DateFormat.is24HourFormat(a);
            for (final GuideMatch.OnAir p : GuideMatch.search(all, words, now, SearchGroups.MOST)) {
                final boolean on = p.start <= now;
                String chan = HomeChannels.compactName(HomeChannels.shortName(p.channel));
                String when = GuideMath.when(p.start, p.stop, now, tz, h24);
                out.add(new Hit("tv:" + p.key + "@" + p.start, on ? "●" : "○", p.title, chan + "  ·  " + when, () -> {
                    if (System.currentTimeMillis() >= p.start) {
                        close();
                        HomeChannels.open(a, p.key);
                        return;
                    }
                    Reminders.Reminder r = new Reminders.Reminder();
                    r.key = p.key;
                    r.channel = p.channel;
                    r.title = p.title;
                    r.start = p.start;
                    r.stop = p.stop;
                    a.notice(Reminders.toggle(a, r) ? "Reminder set: " + p.title + ", " + when : "Reminder taken away");
                }));
            }
        } catch (Exception e) {
            Log.w(TAG, "ON TV search failed: " + e.getClass().getSimpleName());
        }
    }

    /** The people the viewer follows, by name. OK opens their titles as an Encore list. */
    private void peopleSearch(String words, List<Hit> out) {
        try {
            final List<String[]> all = Charts.followed(a.prefs());        // {name, person id, role}
            List<String> names = new ArrayList<>();
            for (String[] f : all) names.add(f[0]);
            for (int i : SearchGroups.best(names, words, SearchGroups.MOST)) {
                final String[] f = all.get(i);
                out.add(new Hit("person:" + f[1], "☺", f[0], f[2].isEmpty() ? "Following" : f[2], () -> {
                    close();
                    if (a.today != null)
                        a.today.openSmartNow(f[0], f[2].isEmpty() ? "Following" : f[2], () -> Charts.byPerson(a.prefs(), f[1], 40));
                }));
            }
        } catch (Exception e) {
            Log.w(TAG, "people search failed: " + e.getClass().getSimpleName());
        }
    }

    /** Installed apps by name. OK opens the app as its home screen tile does (the VPN ask, Recent). */
    private void appSearch(String words, List<Hit> out) {
        final List<String[]> all = installed;
        if (all == null) return;
        List<String> names = new ArrayList<>();
        for (String[] p : all) names.add(p[0]);
        for (int i : SearchGroups.best(names, words, SearchGroups.MOST)) {
            final String[] p = all.get(i);
            out.add(new Hit("app:" + p[1], "▣", p[0], "App", () -> {
                close();
                openApp(p[0], p[1], p[2]);
            }));
        }
    }

    private void openApp(String label, String pkg, String cls) {
        if (a.adapter != null && a.adapter.positionOf(pkg) >= 0) {
            a.adapter.launchPackage(pkg);
            return;
        }
        // A child's profile never opens an app its home screen doesn't show, even if a stale result offers one.
        if (Profiles.kid(a)) return;
        a.vpnGate(pkg, label, () -> {
            try {
                a.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(pkg, cls))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            } catch (Exception e) {
                a.notice("Can't open " + label);
            }
        });
    }

    /** In a child's profile, only the apps its home screen shows. */
    private List<Hit> onHomeOnly(List<Hit> found) {
        List<Hit> out = new ArrayList<>();
        if (a.adapter == null) return out;
        for (Hit h : found) if (a.adapter.positionOf(h.id.substring(4)) >= 0) out.add(h);
        return out;
    }

    // ---- showing ---------------------------------------------------------------------------------------

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    /** The rows, made once per pane in their fixed order, each hidden until it has something. */
    private void buildGroups() {
        for (int g = 0; g < SearchGroups.COUNT; g++) {
            LinearLayout b = new LinearLayout(a);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setClipChildren(false);
            b.setVisibility(View.GONE);
            TextView c = text(onlyNext && g == SearchGroups.FILMS ? "IN ENCORE" : SearchGroups.HEADINGS[g], 11, 0xA6FFFFFF);
            c.setLetterSpacing(0.14f);
            c.setPadding(px(16), px(10), 0, px(4));
            b.addView(c);
            LinearLayout items = new LinearLayout(a);
            items.setClipChildren(false);
            if (g == SearchGroups.TOP) {
                items.setOrientation(LinearLayout.VERTICAL);
                b.addView(items, new LinearLayout.LayoutParams(-1, -2));
            } else {
                items.setOrientation(LinearLayout.HORIZONTAL);
                items.setPadding(px(6), px(2), px(6), px(4));
                HorizontalScrollView strip = Kit.glidingStrip(a);
                strip.addView(items);
                b.addView(strip, new LinearLayout.LayoutParams(-1, -2));
            }
            results.addView(b, new LinearLayout.LayoutParams(-1, -2));
            groupBox[g] = b;
            groupItems[g] = items;
            groupShows[g] = "";
        }
    }

    /** The top result: one wide line, as the results were before rows. */
    private View wide(final Hit h) {
        final LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(14), px(9), px(18), px(9));
        TextView mark = mark(h.glyph, 30);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(30), px(30));
        il.setMarginEnd(px(16));
        r.addView(mark, il);
        TextView n = text(h.name, 17, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView s = text(h.note, 12, 0xB8FFFFFF);
        s.setSingleLine(true);
        s.setPadding(px(16), 0, 0, 0);
        r.addView(s);
        return pressable(r, h);
    }

    /** A result in a sideways row: its mark, its name, a short note under it. */
    private View card(final Hit h) {
        final LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(10), px(8), px(12), px(8));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(26), px(26));
        il.setMarginEnd(px(10));
        r.addView(mark(h.glyph, 26), il);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(h.name, 15, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(n);
        if (!h.note.isEmpty()) {
            TextView s = text(h.note, 11, 0xB8FFFFFF);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(s);
        }
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        return pressable(r, h);
    }

    private TextView mark(String glyph, int sizeDp) {
        TextView mark = text(glyph, sizeDp > 28 ? 13 : 12, 0xE6FFFFFF);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable chip = new GradientDrawable();
        chip.setShape(GradientDrawable.OVAL);
        chip.setColor(0x24FFFFFF);
        mark.setBackground(chip);
        return mark;
    }

    private View pressable(final LinearLayout r, final Hit h) {
        r.setTag(h.id);
        if (h.title != null) r.setTag(R.id.still_id, h.title);          // for Menu: the title itself
        r.setFocusable(true);
        r.setClickable(true);
        // Selected: the home screen's own lit glass, white, as everywhere else on it.
        r.setOnFocusChangeListener((v, f) -> r.setBackground(f ? Frost.glass(r, px(16), true, 0xFFFFFFFF) : null));
        r.setOnClickListener(v -> h.press.run());
        return r;
    }

    /** A film or series from Encore. Choosing it opens the title's page there; where to watch is chosen on it. */
    private Hit titleHit(final String[] t, String glyph, String where) {
        List<String> notes = new ArrayList<>();
        if (where != null) notes.add(where);
        if (!t[1].isEmpty()) notes.add(t[1]);
        String seasons = Charts.seasons(t[3]);                // where the year shows, a series' seasons show too
        if (!seasons.isEmpty()) notes.add(seasons);
        if (where == null && t.length > 5 && !t[5].isEmpty()) notes.add("IMDb " + t[5]);
        Hit h = new Hit("title:" + t[3], glyph, t[0], TextUtils.join("  ·  ", notes), () -> {
            close();
            a.today.openTitleNow(t);
        });
        h.title = t;
        return h;
    }

    /**
     * The smart list the words ask for (see SmartSearch), or null: when they are a title's name, including a
     * title the catalogue or Encore has just found by exactly those words ("Inside Out", "Old").
     */
    private SmartSearch.Filter smartFor(String words) {
        SmartSearch.Filter f = SmartSearch.parse(words);
        if (f == null) return null;
        String want = Franchise.plain(words);
        for (String[] t : elsewhere) if (Franchise.plain(t[0]).equals(want)) return null;
        for (Object[] hit : inNext) if (Franchise.plain(((String[]) hit[0])[0]).equals(want)) return null;
        return f;
    }

    /**
     * Opens a smart list as an Encore list page (All / Films / Series, its heading pinned, Menu on a title), as
     * any other list there; the pane closes.
     */
    private void openSmart(final SmartSearch.Filter f) {
        close();
        a.today.openSmartNow(SmartSearch.title(f), SmartSearch.note(f), () -> SmartSearch.load(a.prefs(), f));
    }

    /** Films and series: what is in Watch Next, then series and studios, then the rest of the catalogue. */
    private List<Hit> films(String words) {
        List<Hit> out = new ArrayList<>();
        Set<String> shown = new HashSet<>();
        for (Object[] hit : inNext) {
            String[] t = (String[]) hit[0];
            String where = (String) hit[1];
            shown.add(t[3]);
            out.add(titleHit(t, "Watchlist".equals(where) ? "✓" : "Liked".equals(where) ? "♥" : "▶", where));
        }
        for (final String[] c : sets) {
            boolean studio = Franchise.STUDIO.equals(c[0]);
            out.add(new Hit("set:" + c[1], studio ? "◎" : "≡", c[2], studio ? "Studio" : "Series", () -> {
                close();
                a.today.openCollectionNow(new String[]{c[0], c[1], c[2]});
            }));
        }
        if (onlyNext) {
            // Not in Watch Next? One more item takes the same words to everything.
            out.add(new Hit("more:everywhere", "⌕", "Search everything", "for “" + words + "”", () -> {
                close();
                show(words, false);
            }));
            return out;
        }
        for (String[] t : elsewhere) {
            if (out.size() >= SearchGroups.MOST) break;
            if (!shown.add(t[3])) continue;
            out.add(titleHit(t, t[3].startsWith("ts") ? "≡" : "▶", null));
        }
        return out;
    }

    private void draw(String words) {
        if (results == null) return;
        if (words.length() < 2) {
            for (int g = 0; g < SearchGroups.COUNT; g++) show(g, new ArrayList<>());
            top = null;
            hint.setText((onlyNext ? "Looks in your watchlist, likes, watched titles, what Encore is showing, and series and studios."
                    : "Films, Stage, channels, people, apps and teams. Type, or hold the microphone button on the remote and say it.")
                    + "   Back closes.");
            return;
        }
        List<List<Hit>> rows = new ArrayList<>();
        for (int g = 0; g < SearchGroups.COUNT; g++) rows.add(new ArrayList<>());
        rows.set(SearchGroups.FILMS, films(words));
        if (!onlyNext) {
            List<Hit> iptv = new ArrayList<>(iptvTitles);
            // The same words in the IPTV screen's own search: every film, series and channel it has.
            if (words.equals(localFor) && !Profiles.kid(a) && Xtream.signedIn(a))
                iptv.add(new Hit("more:iptv", "⌕", iptvTitles.isEmpty() ? "Search Stage" : "All Stage results", "for “" + words + "”", () -> {
                    close();
                    a.startActivity(new Intent(a, IptvActivity.class).putExtra("find", words));
                }));
            rows.set(SearchGroups.IPTV, iptv);
            rows.set(SearchGroups.CHANNELS, channels);
            rows.set(SearchGroups.ON_TV, onTv);
            rows.set(SearchGroups.PEOPLE, people);
            rows.set(SearchGroups.APPS, apps);
            rows.set(SearchGroups.SPORTS, teams);
            // The words taken to YouTube's own search: the one item here that leaves for another app's results.
            if (!askingCatalogue && !Profiles.kid(a)) {      // not in a child's profile: it leaves the kid filter
                List<Hit> out = new ArrayList<>();
                out.add(new Hit("more:youtube", "▶", "YouTube", "Search for “" + words + "”", () -> {
                    close();
                    Charts.openYouTube(a, "https://www.youtube.com/results?search_query=" + android.net.Uri.encode(words));
                }));
                rows.set(SearchGroups.ELSEWHERE, out);
            }
        }
        // The top result. Kept while the selector is in the rows (a late answer never swaps it under the viewer);
        // chosen again while it is in the box.
        View f = layer == null ? null : layer.findFocus();
        boolean inRows = groupOf(f) >= 0;
        if (!(inRows && top != null && words.equals(topFor))) {
            top = null;
            final SmartSearch.Filter smart = onlyNext ? null : smartFor(words);
            if (smart != null) {
                // Words that read as a list ("short comedies on netflix"): that list leads.
                top = new Hit("smart:" + words, "≡", "Smart list: " + SmartSearch.heading(smart), "›", () -> openSmart(smart));
            } else if (!onlyNext) {
                List<String> names = new ArrayList<>();
                List<Integer> groups = new ArrayList<>();
                List<Hit> hits = new ArrayList<>();
                for (int g : new int[]{SearchGroups.FILMS, SearchGroups.IPTV, SearchGroups.CHANNELS, SearchGroups.PEOPLE,
                        SearchGroups.APPS, SearchGroups.SPORTS}) {
                    for (Hit h : rows.get(g)) {
                        if (h.id.startsWith("more:")) continue;
                        names.add(h.name);
                        groups.add(g);
                        hits.add(h);
                    }
                }
                int i = SearchGroups.pickTop(names, groups, words);
                if (i >= 0) top = hits.get(i);
            }
            topFor = words;
        }
        List<Hit> head = new ArrayList<>();
        if (top != null) {
            head.add(top);
            for (List<Hit> row : rows) row.removeIf(h -> h.id.equals(top.id));
        }
        rows.set(SearchGroups.TOP, head);
        boolean any = false;
        for (int g = 0; g < SearchGroups.COUNT; g++) {
            List<Hit> row = rows.get(g);
            if (row.size() > SearchGroups.MOST && !onlyNext) row = row.subList(0, SearchGroups.MOST);
            show(g, row);
            if (g != SearchGroups.ELSEWHERE) for (Hit h : row) any |= !h.id.startsWith("more:");
        }
        boolean looking = !words.equals(localFor) || askingCatalogue || askingTeams;
        hint.setText(looking ? "Searching…" : !any ? (onlyNext ? "Nothing by that name in Encore." : "Nothing by that name.")
                : "OK opens it.   Menu on a film or series: more.   Back closes.");
    }

    /**
     * Puts `row` in row `g`, leaving the row alone when it already shows the same: a late answer for another row
     * never disturbs this one, nor where it has slid to. The selector stays on its result when the row is drawn
     * again; if that result is gone it goes to the row's first, else to the box.
     */
    private void show(int g, List<Hit> row) {
        LinearLayout items = groupItems[g];
        if (items == null) return;
        StringBuilder sig = new StringBuilder();
        for (Hit h : row) sig.append(h.id).append('\u0001').append(h.name).append('\u0001').append(h.note).append('\u0002');
        if (sig.toString().equals(groupShows[g])) return;
        groupShows[g] = sig.toString();
        View had = items.findFocus();
        Object hadId = had == null ? null : had.getTag();
        items.removeAllViews();
        for (Hit h : row) {
            if (g == SearchGroups.TOP) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = px(2);
                items.addView(wide(h), lp);
            } else {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(212), px(58));
                lp.setMarginEnd(px(6));
                items.addView(card(h), lp);
            }
        }
        groupBox[g].setVisibility(row.isEmpty() ? View.GONE : View.VISIBLE);
        if (hadId == null) return;
        View again = items.findViewWithTag(hadId);
        if (again != null) again.requestFocus();
        else if (items.getChildCount() > 0) items.getChildAt(0).requestFocus();
        else if (box != null) box.requestFocus();
    }
}
