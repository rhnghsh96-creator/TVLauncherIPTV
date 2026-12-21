package com.gathin.tvhome;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * IPTV's Sports section, after the Apple TV app's league pages. At the top a big picture of the biggest game on now
 * or next (a story's photo, darkened from the left, or the two teams' colours), its teams in large condensed
 * capitals, and Watch, Details and Follow; a few such games turn like pages. A bar of leagues sits over it.
 *
 * "All": that picture across the leagues followed, then a row of games for each league. A league: its own picture,
 * its Matches (cards in the two teams' colours), all its teams as tiles in their colours, a banner to follow it, its
 * standings and its stories. A game opens its page (scoreboard, play-by-play, stats, Watch); a team its own page
 * (next games, results, Follow); a story a page to read it.
 *
 * Built in code like the rest of IPTV, for the remote only. Logos are decoded small and kept in memory and on the
 * stick, story pictures at their card's size, and at most three big pictures are held; nothing is made while a
 * frame is drawn. Every answer is read off the main thread; with no network the page says so and keeps what it had.
 */
public class SportsActivity extends Activity {

    /** Opens the Sports page over `from`; Back returns to it. */
    /** A game to open on arrival (see open(from, game)): handed over here, as a game is more than an intent holds. */
    private static Sports.Game pending;
    /** This screen was opened for one game from elsewhere: Back from its page returns there, not to the list. */
    private boolean direct;

    /** Opens Sports on one game's page: the score, Watch, and where to watch it. Back returns to `from`. */
    static void open(Activity from, Sports.Game g) {
        // A second OK while the first is opening would start a second copy (with no game left for it): ignored.
        long now = android.os.SystemClock.uptimeMillis();
        if (now - openedAt < 1000) return;
        openedAt = now;
        pending = g;
        open(from);
    }

    private static long openedAt;

    static void open(Activity from) {
        from.startActivity(new Intent(from, SportsActivity.class));
        from.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /** The door for testing from a computer: am start -n com.gathin.tvhome/.SportsHooks --es game soccer/eng.1:401879229 */
    static final String HOOKS = "SportsHooks";

    private static final int LIVE_RED = 0xFFFF5A5F, PILL_RED = 0xFFE5322D, BG = 0xFF0B0B10;
    /** How often a game on now is read again while its page is open, and the list of games while it shows. */
    private static final long GAME_EVERY = 20_000L, LIST_EVERY = 60_000L, HERO_EVERY = 8_000L, RETRY_FIRST = 8_000L, PRE_EVERY = 60_000L;
    /** The size logos are decoded to: a 64 dp crest on the TV's 2x screen. */
    private static final int LOGO_PX = 128;
    /** The big picture's height, and how many games (or stories) it turns through. */
    private static final int HERO_DP = 430, HERO_MAX = 5;
    /** On All, the big picture takes at most this many games of one league before the others get theirs. */
    private static final int HERO_PER_LEAGUE = 2;
    /** Condensed bold capitals for team names, as Apple's pages have them. */
    private static final Typeface COND = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final Typeface BOLD = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Handler main = new Handler(Looper.getMainLooper());
    private float d;
    private FrameLayout root;
    private FrameLayout listPage;
    private LinearLayout body, pills;
    private ScrollView bodyScroll;
    private Kit.GlassCapsule capsule;
    private TextView noticeView;
    /** The league shown alone (its ESPN path), or null for all. */
    private String filter;
    private View chosenPill;
    /** What the bar was built from (see buildPills). */
    private String pillSig = "";
    private List<Sports.Game> games;
    private List<Object[]> leagues = new ArrayList<>();
    /** Each game's card on the list, by game id, so a refresh rewrites it in place. */
    private final Map<String, MatchCard> cards = new HashMap<>();
    /** The games and their order as All's rows were built (see cardSignature), and each row's "N live" note by league. */
    private String cardSig = "";
    private final Map<String, TextView> liveNotes = new HashMap<>();
    /** The note the last heading made. */
    private TextView lastNote, matchesNote;
    private final Object filterToken = new Object();
    private boolean resumed, loading;
    private int gameGen;

    /** The pages over the list (a team's, a story's, a table, a game's), the top last; and where the selector was under each. */
    private final List<View> stack = new ArrayList<>();
    private final List<View> backFocus = new ArrayList<>();

    // The game page, while open.
    private FrameLayout gamePage;
    private Sports.Game game;
    private Sports.Detail detail;
    private Board board;
    private LinearLayout playsList, statsCol;
    private ScrollView statsScroll;
    private String topPlay = "";
    /** The game's state when the plays shown were read (see fillPlays). */
    private String playsState = "";
    private final Runnable gameTick = this::readGame, listTick = this::loadGames, heroTick = this::heroTurn;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        UiAudit.attach(this);
        d = getResources().getDisplayMetrics().density;
        Ui.FOCUS = Extras.themeColor(Profiles.prefs(this));
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setClipChildren(false);
        setContentView(root);
        RefreshPill.attach(this, Gravity.BOTTOM | Gravity.END, 48, 28);
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            Ui.keepInk();              // the selected look's dark words (see Ui.select)
            return true;
        });
        buildList();
        // All's rows held back while the selector was among them (see showGames) are rebuilt once it is back up.
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            if (bodyStale && now != null && filter == null && stack.isEmpty() && (now.getParent() == pills || hero.has(now)))
                main.post(() -> {
                    if (bodyStale && filter == null && stack.isEmpty() && !isFinishing()) fillBody();
                });
        });
        Ui.slideIn(listPage, px(48), Ui.PAGE_IN_MS, null);
        loadGames();
        Intent i = getIntent();
        String want = Kit.fromAdb(i, HOOKS) ? i.getStringExtra("game") : null;
        findFromAdb(i);
        if (pending != null) {
            Sports.Game g = pending;
            pending = null;
            direct = true;
            openGame(g);
        } else if (want != null && want.indexOf(':') > 0) {
            Sports.Game g = new Sports.Game();
            g.id = want;
            g.path = want.substring(0, want.lastIndexOf(':'));
            g.leagueName = Sports.leagueWord(g.path).isEmpty() ? g.path : Sports.leagueWord(g.path);
            openGame(g);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // Tonight's game channels appear in the provider's list only hours before: a live list older than three
        // hours is fetched again (the live channels only, in the background), and the games looked up afresh.
        if (Xtream.signedIn(this) && Xtream.liveOlderThan(this, 3)) {
            Xtream.refresh(this, false, () -> {
                Sports.forgetPlaces();
                main.post(() -> {
                    if (resumed && stack.isEmpty() && gamePage == null && !isFinishing()) loadGames();
                });
            }, 1 << Xtream.LIVE);
        }
        // A Guide reminder that comes due while this page is open is shown here (it was held until Home came back).
        Reminders.inFront(this);
        if (gamePage != null) readGame();
        else if (stack.isEmpty()) main.postDelayed(listTick, games != null ? 1500 : 500);
        main.postDelayed(heroTick, HERO_EVERY);
        // The page is filled in as the games arrive; whatever is first on it takes the selector once it is there,
        // so the page never sits with nothing selected (it did: the first key then picked a button at random).
        for (long ms : new long[]{400, 1200, 2500, 5000}) main.postDelayed(takeFirstFocus, ms);
    }

    private final Runnable takeFirstFocus = () -> {
        if (!resumed || !stack.isEmpty() || gamePage != null || !noFocus(getCurrentFocus())) return;
        View first = firstFocus();
        if (first == null && pills != null && pills.getChildCount() > 0) first = pills.getChildAt(0);
        if (first != null) first.requestFocus();
    };

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        Reminders.gone(this);
        main.removeCallbacks(gameTick);
        main.removeCallbacks(listTick);
        main.removeCallbacks(heroTick);
    }

    /** A reminder's notice on screen takes OK first (it tunes in); every other key goes on as before. */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (Reminders.key(this, e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        UiAudit.detach(this);
        main.removeCallbacksAndMessages(null);
        heroes.evictAll();
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override
    public void onBackPressed() {
        if (stack.isEmpty()) {
            // On a league's page Back goes up to All first; from All it leaves.
            View all = filter != null && pills != null && pills.getChildCount() > 0 ? pills.getChildAt(0) : null;
            if (all == null) {
                finish();
                return;
            }
            main.removeCallbacksAndMessages(filterToken);
            choose(all, null);
            all.requestFocus();
            capsule.moveTo(all, true);
            if (bodyScroll.getScrollY() > 0) bodyScroll.smoothScrollTo(0, 0);
        } else if (gamePage != null && top() == gamePage) {
            if (direct && stack.size() == 1) {         // opened for this game from Stage's Home: Back goes back there
                finish();
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                return;
            }
            closeGame();
        } else pop();
    }

    // ---- pages over the list -----------------------------------------------------------------------------

    private View top() {
        return stack.isEmpty() ? listPage : stack.get(stack.size() - 1);
    }

    /** Shows `page` over what is in front, sliding in; Back (pop) returns to it with the selector where it was. */
    private void push(View page) {
        View under = top();
        backFocus.add(getCurrentFocus());
        stack.add(page);
        main.removeCallbacks(listTick);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        under.setVisibility(View.INVISIBLE);
        page.setAlpha(0f);
        page.setTranslationX(px(40));
        page.animate().alpha(1f).translationX(0f).setDuration(Ui.PAGE_IN_MS).setInterpolator(Ui.ease()).start();
    }

    /** Takes the page in front away; the one under it shows again. */
    private void pop() {
        if (stack.isEmpty()) return;
        final View was = stack.remove(stack.size() - 1);
        View focus = backFocus.remove(backFocus.size() - 1);
        View under = top();
        under.setVisibility(View.VISIBLE);
        was.animate().alpha(0f).translationX(px(40)).setDuration(Ui.PAGE_OUT_MS).setInterpolator(Ui.easeOut())
                .withEndAction(() -> root.removeView(was)).start();
        if (focus != null && focus.isAttachedToWindow() && focus.isShown()) focus.requestFocus();
        else if (under == listPage && firstFocus() != null) firstFocus().requestFocus();
        if (stack.isEmpty()) {
            rebindCards();                  // a team may have been followed on the page just closed: stars and buttons
            hero.rebind();
        }
        if (stack.isEmpty() && resumed) loadGames();
    }

    /** Every card on the list rewritten where it is (a follow changed what they show). */
    private void rebindCards() {
        for (MatchCard c : cards.values()) c.bind(c.g);
    }

    /** A page's frame: the dark ground, a column at the page's margins in a scroller that glides. */
    private FrameLayout pageFrame(LinearLayout[] colOut, int topColor) {
        FrameLayout page = new FrameLayout(this);
        page.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{topColor, BG, BG}));
        page.setClipChildren(false);
        ScrollView s = Kit.glidingPage(this);
        s.setVerticalScrollBarEnabled(false);
        s.setFocusable(false);
        s.setClipChildren(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(0, px(30), 0, px(48));
        s.addView(col);
        page.addView(s, new FrameLayout.LayoutParams(-1, -1));
        colOut[0] = col;
        return page;
    }

    // ---- the list: a bar of leagues over the big picture, then the rows ------------------------------------

    private void buildList() {
        listPage = new FrameLayout(this);
        listPage.setClipChildren(false);
        bodyScroll = Kit.glidingPage(this);
        bodyScroll.setVerticalScrollBarEnabled(false);
        // The scrolling page itself never holds the selector (it took it on opening, and nothing looked selected).
        bodyScroll.setFocusable(false);
        bodyScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        bodyScroll.setClipChildren(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(0, 0, 0, px(56));
        bodyScroll.addView(body);
        listPage.addView(bodyScroll, new FrameLayout.LayoutParams(-1, -1));
        root.addView(listPage, new FrameLayout.LayoutParams(-1, -1));

        hero = new Hero();
        // The bar of leagues, over the big picture: "Sports", then All, each league with its logo, then the teams.
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setPadding(px(64), px(28), px(48), 0);
        TextView h = text("Sports", 24, 0xFFFFFFFF);
        h.setTypeface(BOLD);
        head.addView(h);
        HorizontalScrollView bar = Kit.strip(this);
        bar.setFocusable(false);             // its pills or cards take the selector, never the strip itself
        pills = new LinearLayout(this) {
            // Coming up from below (the big picture's buttons, a card), the selector lands on the chosen league, not
            // on the nearest pill: that one (often All) used to take it and switch the page's league 260 ms later.
            // Moving along the bar itself is as before.
            @Override
            public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
                if (chosenPill != null && chosenPill.getParent() == this && chosenPill.isShown() && findFocus() == null)
                    views.add(chosenPill);
                else super.addFocusables(views, direction, focusableMode);
            }
        };
        pills.setGravity(Gravity.CENTER_VERTICAL);
        pills.setClipChildren(false);
        pills.setClipToPadding(false);          // a selected pill grows a little: its rim is not cut by the bar
        pills.setPadding(px(4), px(5), px(4), px(5));
        bar.setClipToPadding(false);
        capsule = new Kit.GlassCapsule(this);
        pills.setBackground(capsule);
        bar.addView(pills);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
        bl.setMarginStart(px(20));
        head.addView(bar, bl);
        hero.frame.addView(head, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        body.addView(hero.frame, new LinearLayout.LayoutParams(-1, px(HERO_DP)));
        hero.say("Looking for games…");
    }

    /** The first thing to select on the list: the big picture's first button, else the first card. */
    /** True when nothing on the page holds the selector (the window itself, or a view that has gone). */
    private boolean noFocus(View f) {
        return f == null || !f.isAttachedToWindow() || !f.isShown() || f == getWindow().getDecorView()
                || f.getId() == android.R.id.content || !f.isFocusable() || f instanceof ScrollView || f instanceof HorizontalScrollView;
    }

    /** Down from the league bar goes to the big picture's first button, not whichever sits under the pill. */
    private void barDownToHero() {
        if (pills == null || hero == null || hero.primary == null) return;
        if (hero.primary.getId() == View.NO_ID) hero.primary.setId(View.generateViewId());
        for (int i = 0; i < pills.getChildCount(); i++) pills.getChildAt(i).setNextFocusDownId(hero.primary.getId());
    }

    private View firstFocus() {
        if (hero != null && hero.primary.getVisibility() == View.VISIBLE && hero.primary.isAttachedToWindow()) return hero.primary;
        return firstCard != null && firstCard.isAttachedToWindow() ? firstCard : null;
    }

    /** Reads the games (off the main thread) and shows them; again every minute while the list is in front. */
    /** The games the page last showed, kept for the next opening: it shows them at once and freshens them. */
    private static List<Sports.Game> lastShown;
    private static long lastShownAt;

    private void loadGames() {
        main.removeCallbacks(listTick);
        if (loading) return;
        // Opening again within the hour: last time's games straight away (scores freshen in a moment), instead of
        // "Looking for games…" for several seconds.
        if (games == null && lastShown != null && System.currentTimeMillis() - lastShownAt < 3_600_000L) showGames(lastShown);
        loading = true;
        final android.content.Context app = getApplicationContext();
        Ui.work(() -> {
            List<Sports.Game> got;
            try {
                got = Sports.loadPage(app);
            } catch (Throwable t) {
                got = null;
            }
            final List<Sports.Game> g = got;
            main.post(() -> {
                loading = false;
                if (isFinishing() || isDestroyed()) return;
                if (g != null) showGames(g);
                else if (games == null) {
                    hero.say("Scores can't be reached right now");
                    buildPills();
                }
                // Nothing read yet (the first answer failed): try again soon, not a minute on.
                if (resumed && stack.isEmpty()) main.postDelayed(listTick, games == null ? RETRY_FIRST : LIST_EVERY);
            });
        });
    }

    private void showGames(List<Sports.Game> got) {
        boolean first = games == null;
        games = got;
        if (got != lastShown) {
            lastShown = got;
            lastShownAt = System.currentTimeMillis();
        }
        leagues = Sports.byLeague(got);
        buildPills();
        if (filter != null && !first) {
            showWeek(filter);
            refreshLeague(filter, false);
        }
        // The same games in the same places: each card is rewritten where it is, so the selector stays put. Also when
        // a game starting or ending would re-sort All while the selector is down among the cards: the rows rebuilt
        // under the viewer used to jump. They are rewritten in place, and rebuilt once the selector is back up on
        // the bar or the big picture (see bodyStale).
        boolean hold = !first && filter == null && !cards.isEmpty() && !sameCards() && belowHero();
        if (hold) bodyStale = true;
        if (!first && filter == null && (sameCards() || hold)) {
            for (Sports.Game g : got) {
                MatchCard c = cards.get(g.id);
                if (c != null) c.bind(g);
            }
            for (Object[] l : leagues) {
                @SuppressWarnings("unchecked") List<Sports.Game> gs = (List<Sports.Game>) l[3];
                setLive(liveNotes.get((String) l[1]), gs);
            }
            // Games move on between rebuilds (one starts, one ends): the big picture follows, not only its words.
            List<Object> items = new ArrayList<>(Sports.heroGames(got, HERO_MAX, System.currentTimeMillis(), HERO_PER_LEAGUE));
            if (hero.sameAs(items)) hero.rebind();
            else showAllHero(items);
            return;
        }
        if (filter == null || first) fillBody();
    }

    /** All's rows wait to be rebuilt (games moved on) until the selector is back on the bar or the big picture. */
    private boolean bodyStale;

    /** The selector is on the list page below the big picture (on a card or a row under it), not on the bar or the hero. */
    private boolean belowHero() {
        View f = getCurrentFocus();
        if (f == null || !f.isShown() || !stack.isEmpty() || f.getParent() == pills || hero.has(f)) return false;
        for (android.view.ViewParent v = f.getParent(); v != null; v = v.getParent()) if (v == body) return true;
        return false;
    }

    /** Which games are on the page and in what order, as one string. */
    private String cardSignature() {
        StringBuilder b = new StringBuilder();
        for (Object[] l : leagues) {
            @SuppressWarnings("unchecked") List<Sports.Game> gs = (List<Sports.Game>) l[3];
            b.append('|').append((String) l[1]);
            for (Sports.Game g : gs) b.append(',').append(g.id);
        }
        return b.toString();
    }

    /** True when every game shown is still there, in the same places, and no game has joined. */
    private boolean sameCards() {
        return !cards.isEmpty() && cardSignature().equals(cardSig);
    }

    /** A row's "N live" beside its name, rewritten in place (none live: hidden). */
    private void setLive(TextView note, List<Sports.Game> gs) {
        if (note == null) return;
        int live = 0;
        for (Sports.Game g : gs) if (g.live()) live++;
        note.setText("●  " + live + " live");
        note.setVisibility(live > 0 ? View.VISIBLE : View.GONE);
    }

    /** The big picture's games on All: at most two of a league, then the rest filled in; the leagues' stories for their photos. */
    private void showAllHero(List<Object> items) {
        hero.show(items, games == null ? "Looking for games…" : "No games today or tomorrow in the leagues and teams you follow");
        Set<String> asked = new HashSet<>();
        for (Object o : items) if (asked.add(((Sports.Game) o).path) && asked.size() <= 3) readNews(((Sports.Game) o).path);
    }

    /** The leagues on the bar, each {name, path, logo}: those with games first (as byLeague orders them), then the
     *  other leagues followed. */
    private List<String[]> barLeagues() {
        List<String[]> out = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (Object[] l : leagues) {
            out.add(new String[]{(String) l[0], (String) l[1], Sports.pageLogo((String) l[1])});
            have.add((String) l[1]);
        }
        for (String[] l : Sports.followedLeagues(Profiles.prefs(this)))
            if (have.add(l[0])) out.add(new String[]{l[1], l[0], Sports.pageLogo(l[0])});
        return out;
    }

    /** The name of the league at `path`, as the bar has it. */
    private String leagueName(String path) {
        for (String[] l : barLeagues()) if (l[1].equals(path)) return l[0];
        String n = Sports.followableName(path);
        return n.isEmpty() ? path : n;
    }

    /** The bar of leagues: All, each league with its logo, then the teams followed. */
    private void buildPills() {
        List<String[]> bar = barLeagues();
        // The same leagues as the bar already has (a refresh each minute): nothing to rebuild, so nothing blinks and
        // the selector on a pill is never taken off it.
        StringBuilder sig = new StringBuilder();
        for (String[] l : bar) sig.append(l[0]).append('|').append(l[1]).append('|').append(l[2]).append('\n');
        String sigNow = sig.toString();
        boolean gone = filter != null;
        for (String[] l : bar) if (l[1].equals(filter)) gone = false;
        if (pills.getChildCount() > 0 && sigNow.equals(pillSig) && !gone) return;
        pillSig = sigNow;
        String focusedPath = null;
        View f = getCurrentFocus();
        if (f != null && f.getParent() == pills) focusedPath = (String) f.getTag();
        pills.removeAllViews();
        chosenPill = null;
        View refocus = null;
        boolean filterGone = filter != null;
        for (String[] l : bar) if (l[1].equals(filter)) filterGone = false;
        if (filterGone) {
            filter = null;
            fillBody();
        }
        View all = pill("All", null, "");
        pills.addView(all);
        if (filter == null) chosenPill = all;
        if ("".equals(focusedPath)) refocus = all;
        for (String[] l : bar) {
            View p = pill(l[0], l[1], l[2]);
            pills.addView(p);
            if (l[1].equals(filter)) chosenPill = p;
            if (l[1].equals(focusedPath)) refocus = p;
        }
        // The teams followed are chosen in IPTV's settings (its Your Teams page): this opens it there.
        TextView teams = text("Your teams…", 14, 0x99FFFFFF);
        teams.setPadding(px(16), px(8), px(16), px(8));
        teams.setFocusable(true);
        teams.setTag("teams");
        teams.setOnFocusChangeListener((v, has) -> {
            teams.setBackground(has ? Ui.select(teams, px(200)) : null);
            if (has) capsule.moveTo(chosenPill, false);
        });
        teams.setOnClickListener(v -> openTeams());
        pills.addView(teams);
        if ("teams".equals(focusedPath)) refocus = teams;          // it lost the selector on every refresh
        for (int i = 0; i < pills.getChildCount(); i++) shadePill(pills.getChildAt(i));
        final View r = refocus;
        pills.post(() -> {
            capsule.moveTo(chosenPill, r != null);
            if (r != null) r.requestFocus();
            else if (stack.isEmpty() && (getCurrentFocus() == null || !getCurrentFocus().isShown()))
                (firstFocus() != null ? firstFocus() : chosenPill != null ? chosenPill : all).requestFocus();
        });
    }

    private View pill(String name, final String path, String logoUrl) {
        final LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(px(14), px(7), px(16), px(7));
        p.setFocusable(true);
        p.setTag(path == null ? "" : path);
        if (!logoUrl.isEmpty()) {
            ImageView logo = new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo(logo, logoUrl);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(20), px(20));
            ll.setMarginEnd(px(8));
            p.addView(logo, ll);
        }
        TextView t = text(name, 14, 0xFFFFFFFF);
        t.setSingleLine(true);
        p.addView(t);
        p.setOnFocusChangeListener((v, has) -> {
            if (has) {
                capsule.moveTo(p, true);
                if (bodyScroll.getScrollY() > 0) bodyScroll.smoothScrollTo(0, 0);       // the whole big picture under the bar
                // The league shows a moment after the selector stops on it, so passing along the bar costs nothing.
                main.removeCallbacksAndMessages(filterToken);
                main.postAtTime(() -> choose(p, path), filterToken, android.os.SystemClock.uptimeMillis() + 260);
            } else {
                // Asked once the selector has landed: while this runs it may not have arrived anywhere yet.
                main.post(() -> {
                    View now = getCurrentFocus();
                    if (now == null || now.getParent() != pills) capsule.moveTo(chosenPill, false);
                });
            }
        });
        p.setOnClickListener(v -> {
            main.removeCallbacksAndMessages(filterToken);
            choose(p, path);
            View f = firstFocus();
            if (f != null) f.requestFocus();
        });
        return p;
    }

    private void choose(View p, String path) {
        boolean same = path == null ? filter == null : path.equals(filter);
        chosenPill = p;
        for (int i = 0; i < pills.getChildCount(); i++) shadePill(pills.getChildAt(i));
        if (same) return;
        filter = path;
        fillBody();
        if (path != null) refreshLeague(path, true);
        for (int i = 1; i < body.getChildCount(); i++) {
            View v = body.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(px(14));
            v.animate().alpha(1f).translationY(0f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
        }
    }

    /** The chosen league's name is bright, the others quiet. */
    private void shadePill(View p) {
        if (!(p instanceof LinearLayout)) return;
        LinearLayout l = (LinearLayout) p;
        View t = l.getChildAt(l.getChildCount() - 1);
        if (t instanceof TextView) ((TextView) t).setTextColor(p == chosenPill ? 0xFFFFFFFF : 0x99FFFFFF);
    }

    private void openTeams() {
        // IptvActivity reads "sports_open" = "teams" (in onCreate when it was not open, else in onNewIntent) and
        // opens its Your Teams page.
        startActivity(new Intent(this, IptvActivity.class).putExtra("sports_open", "teams")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    /** The first card: where the selector goes when there is no big picture. */
    private View firstCard;

    // ---- the page's rows ------------------------------------------------------------------------------------

    /** What has been read for one league's page; any part null until it comes. */
    private static final class LeagueData {
        List<Sports.Game> week;
        List<Sports.Story> news;
        List<Sports.Club> clubs;
        List<Sports.Table> tables;
        boolean failed;
        long readAt, restAt;
        boolean weekBusy, restBusy, newsBusy;
    }

    private final Map<String, LeagueData> data = new HashMap<>();

    /** The rows' boxes on a league's page, filled as their parts arrive. */
    private LinearLayout matchesBox, clubsBox, followBox, tableBox, storiesBox;

    /**
     * Reads a league's page (off the main thread): its week of games always (unless read within the minute), its
     * stories, clubs and table only the first time (`all`) or when missing. Each part is shown as it comes.
     */
    private void refreshLeague(final String path, boolean all) {
        LeagueData have = data.get(path);
        if (have == null) data.put(path, have = new LeagueData());
        final LeagueData ld = have;
        long now = System.currentTimeMillis();
        final boolean week = !ld.weekBusy && (ld.week == null || now - ld.readAt > 60_000L);
        // Standings and stories read again once they are half an hour old, while the page stays open.
        final boolean old = ld.restAt > 0 && now - ld.restAt > REST_EVERY;
        final boolean rest = (all || old) && !ld.restBusy && (ld.news == null || ld.clubs == null || ld.tables == null || old);
        if (!week && !rest) return;
        final String name = leagueName(path);
        final android.content.Context app = getApplicationContext();
        if (week) {
            ld.weekBusy = true;
            Ui.work(() -> {
                final List<Sports.Game> w = readOr(() -> Sports.leagueWeek(app, path, name));
                main.post(() -> {
                    ld.weekBusy = false;
                    if (w != null) {
                        ld.week = w;
                        ld.readAt = System.currentTimeMillis();
                    } else ld.failed = true;
                    if (path.equals(filter) && !isDestroyed()) showWeek(path);
                });
            });
        }
        if (rest) {
            ld.restBusy = true;
            Ui.work(() -> {
                // However a read ends (even by a throw), restBusy is cleared at the end: it once stayed set for good.
                List<Sports.Story> n = null;
                List<Sports.Club> c = null;
                List<Sports.Table> t = null;
                try {
                    n = readOr(() -> Sports.news(path));
                    final List<Sports.Story> fn = n;
                    main.post(() -> {
                        if (fn != null) {
                            ld.news = fn;
                            if (path.equals(filter) && !isDestroyed()) renew(storiesBox);
                        }
                        if (path.equals(filter) && !isDestroyed()) {
                            fillStories(path);
                            if (hero.items.isEmpty()) showWeek(path);      // a week without games: its stories at the top
                            else hero.pictures();
                        }
                    });
                    c = readOr(() -> Sports.clubs(path, name));
                    final List<Sports.Club> fc = c;
                    main.post(() -> {
                        if (fc != null) {
                            ld.clubs = fc;
                            if (path.equals(filter) && !isDestroyed()) renew(clubsBox);
                        }
                        if (path.equals(filter) && !isDestroyed()) {
                            fillClubs(path);
                            fillFollow(path);
                        }
                    });
                    t = readOr(() -> Sports.standings(path));
                } finally {
                    final List<Sports.Story> fn = n;
                    final List<Sports.Club> fc = c;
                    final List<Sports.Table> ft = t;
                    main.post(() -> {
                        ld.restBusy = false;
                        if (ft != null) {
                            ld.tables = ft;
                            if (path.equals(filter) && !isDestroyed()) renew(tableBox);
                        }
                        if (fn != null || fc != null || ft != null) ld.restAt = System.currentTimeMillis();
                        else ld.failed = true;
                        if (path.equals(filter) && !isDestroyed()) fillTables(path);
                    });
                }
            });
        }
    }

    /** How long a league's stories, clubs and table are kept before they are read again. */
    private static final long REST_EVERY = 30 * 60_000L;

    private interface Read<T> {
        T get() throws Throwable;
    }

    /** A read that answers null instead of throwing. */
    private static <T> T readOr(Read<T> r) {
        try {
            return r.get();
        } catch (Throwable e) {
            return null;
        }
    }

    /** Empties a row's box for new words, unless the selector is in it (then the old stay until it leaves). */
    private void renew(LinearLayout box) {
        if (box == null || box.getChildCount() == 0) return;
        View f = getCurrentFocus();
        if (f != null && isWithin(f, box)) return;
        box.removeAllViews();
    }

    /** A league's stories alone (for the big picture's photos on All). */
    private void readNews(final String path) {
        LeagueData have = data.get(path);
        if (have == null) data.put(path, have = new LeagueData());
        final LeagueData ld = have;
        if (ld.news != null || ld.newsBusy || ld.restBusy) return;
        ld.newsBusy = true;
        Ui.work(() -> {
            final List<Sports.Story> n = readOr(() -> Sports.news(path));
            main.post(() -> {
                ld.newsBusy = false;
                if (n != null) {
                    ld.news = n;
                    if (!isDestroyed()) hero.pictures();
                }
            });
        });
    }

    /** The league's games: its week as its scoreboard has it, with the list's own copies (and the teams' games) over them. */
    private List<Sports.Game> leagueGames(String path) {
        LinkedHashMap<String, Sports.Game> all = new LinkedHashMap<>();
        LeagueData ld = data.get(path);
        if (ld != null && ld.week != null) for (Sports.Game g : ld.week) all.put(g.id, g);
        for (Object[] l : leagues)
            if (path.equals(l[1])) {
                @SuppressWarnings("unchecked") List<Sports.Game> gs = (List<Sports.Game>) l[3];
                for (Sports.Game g : gs) all.put(g.id, g);
            }
        List<Object[]> by = Sports.byLeague(new ArrayList<>(all.values()));
        @SuppressWarnings("unchecked") List<Sports.Game> out = by.isEmpty() ? new ArrayList<>() : (List<Sports.Game>) by.get(0)[3];
        return out;
    }

    /** The page for the bar's choice: All's rows of leagues, or one league's own page. */
    private void fillBody() {
        bodyStale = false;
        String keep = null;
        View f = getCurrentFocus();
        if (f != null && f.getTag() instanceof Sports.Game) keep = ((Sports.Game) f.getTag()).id;
        boolean heroHad = f != null && hero.has(f);
        while (body.getChildCount() > 1) body.removeViewAt(1);
        cards.clear();
        liveNotes.clear();
        matchesNote = null;
        cardSig = filter == null ? cardSignature() : "";
        firstCard = null;
        matchesBox = clubsBox = followBox = tableBox = storiesBox = null;
        View refocus = null;
        if (filter == null) {
            List<Sports.Game> all = games == null ? new ArrayList<>() : games;
            showAllHero(new ArrayList<Object>(Sports.heroGames(all, HERO_MAX, System.currentTimeMillis(), HERO_PER_LEAGUE)));
            for (Object[] l : leagues) {
                @SuppressWarnings("unchecked") List<Sports.Game> gs = (List<Sports.Game>) l[3];
                int live = 0;
                for (Sports.Game g : gs) if (g.live()) live++;
                body.addView(heading((String) l[0], (String) l[2], live > 0 ? live + " live" : ""));
                liveNotes.put((String) l[1], lastNote);
                LinearLayout row = strip(body);
                for (Sports.Game g : gs) {
                    MatchCard c = new MatchCard(g);
                    if (firstCard == null) firstCard = c.outer;
                    cards.put(g.id, c);
                    row.addView(c.outer);
                    if (g.id.equals(keep)) refocus = c.outer;
                }
            }
            if (games != null) {
                followBox = box();
                fillFollow(null);
            }
        } else {
            matchesBox = box();
            clubsBox = box();
            followBox = box();
            tableBox = box();
            storiesBox = box();
            showWeek(filter);
            fillClubs(filter);
            fillFollow(filter);
            fillTables(filter);
            fillStories(filter);
            for (MatchCard c : cards.values()) if (c.g.id.equals(keep)) refocus = c.outer;
        }
        barDownToHero();
        if (refocus != null) refocus.requestFocus();
        else if (heroHad && hero.primary.getVisibility() == View.VISIBLE) hero.primary.requestFocus();
        else if (stack.isEmpty() && noFocus(f) && firstFocus() != null) firstFocus().requestFocus();
    }

    /** An empty row box on the page, in order. */
    private LinearLayout box() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setClipChildren(false);
        b.setClipToPadding(false);
        body.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    /** A row's heading at the page's margin: a logo (if any), the name, a quiet note beside it. */
    private View heading(String name, String logoUrl, String note) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(64), px(26), px(64), px(2));
        if (logoUrl != null && !logoUrl.isEmpty()) {
            ImageView im = new ImageView(this);
            im.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo(im, logoUrl);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(28), px(28));
            il.setMarginEnd(px(12));
            head.addView(im, il);
        }
        TextView t = text(name, 20, 0xFFFFFFFF);
        t.setTypeface(BOLD);
        head.addView(t);
        // Always made (hidden when empty): a count that changes while the page is open is rewritten, not rebuilt.
        TextView lv = text("●  " + note, 12, LIVE_RED);
        lv.setPadding(px(14), px(3), 0, 0);
        lv.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
        head.addView(lv);
        lastNote = lv;
        return head;
    }

    /** A sideways row of cards under a heading in `into`; its cards (12 dp of light around each) line up with the margin. */
    private LinearLayout strip(LinearLayout into) {
        HorizontalScrollView s = Kit.glidingStrip(this);
        s.setFocusable(false);             // its pills or cards take the selector, never the strip itself
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(52), 0, px(52), 0);
        s.addView(row);
        into.addView(s, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** The league's Matches row, and the big picture's games (or its stories, in a week without games). */
    private void showWeek(String path) {
        if (matchesBox == null) return;
        List<Sports.Game> gs = leagueGames(path);
        LeagueData ld = data.get(path);
        boolean known = ld != null && (ld.week != null || ld.failed);
        // The same games: rewritten in place, the selector stays.
        boolean same = !gs.isEmpty() && gs.size() == cards.size();
        for (Sports.Game g : gs) same &= cards.containsKey(g.id);
        if (same) {
            for (Sports.Game g : gs) cards.get(g.id).bind(g);
            setLive(matchesNote, gs);
            List<Object> now = new ArrayList<>(Sports.heroGames(gs, HERO_MAX, System.currentTimeMillis()));
            if (!now.isEmpty() && !hero.sameAs(now)) hero.show(now, "No games this week");      // one began or ended
            else hero.rebind();
            return;
        }
        View f = getCurrentFocus();
        String keep = f != null && f.getTag() instanceof Sports.Game ? ((Sports.Game) f.getTag()).id : null;
        boolean inRow = f != null && isWithin(f, matchesBox);
        matchesBox.removeAllViews();
        cards.clear();
        matchesNote = null;
        firstCard = null;
        List<Object> items = new ArrayList<>(Sports.heroGames(gs, HERO_MAX, System.currentTimeMillis()));
        if (items.isEmpty() && ld != null && ld.news != null)
            for (Sports.Story s : ld.news) if (!s.image.isEmpty() && items.size() < 3) items.add(s);
        hero.show(items, known ? "No games this week" : "Looking for games…");
        if (gs.isEmpty()) {
            if (known) {
                matchesBox.addView(heading("Matches", null, ""));
                TextView t = text(ld.failed && ld.week == null ? "Games can't be reached right now" : "No games this week", 15, 0x99FFFFFF);
                t.setPadding(px(64), px(8), px(64), 0);
                matchesBox.addView(t);
            }
            return;
        }
        int live = 0;
        for (Sports.Game g : gs) if (g.live()) live++;
        matchesBox.addView(heading(path.startsWith("racing/") ? "Sessions" : "Matches", null, live > 0 ? live + " live" : ""));
        matchesNote = lastNote;
        LinearLayout row = strip(matchesBox);
        View refocus = null;
        for (Sports.Game g : gs) {
            MatchCard c = new MatchCard(g);
            if (firstCard == null) firstCard = c.outer;
            cards.put(g.id, c);
            row.addView(c.outer);
            if (g.id.equals(keep)) refocus = c.outer;
        }
        if (refocus != null) refocus.requestFocus();
        else if (inRow && firstCard != null) firstCard.requestFocus();
        else if (stack.isEmpty() && noFocus(getCurrentFocus()) && firstFocus() != null) firstFocus().requestFocus();
    }

    private static boolean isWithin(View v, ViewGroup g) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (p == g) return true;
        return false;
    }

    /** "Browse All Teams": a square tile for each, in its colour, with its crest and name. */
    private void fillClubs(String path) {
        if (clubsBox == null) return;
        LeagueData ld = data.get(path);
        if (ld == null || ld.clubs == null || ld.clubs.isEmpty() || clubsBox.getChildCount() > 0) return;
        clubsBox.addView(heading(path.startsWith("soccer/") ? "Browse All Clubs" : "Browse All Teams", null, ""));
        LinearLayout row = strip(clubsBox);
        for (Sports.Club k : ld.clubs) row.addView(clubTile(k));
    }

    private View clubTile(final Sports.Club k) {
        Shell s = new Shell(132, 132, 20);
        int c = Sports.teamColor(k.color, k.alt);
        if (c == 0) c = 0xFF2A2D3A;
        s.inner.setBackground(round(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Sports.scale(c, 1.25f), c, Sports.scale(c, 0.7f)}), 20));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(px(10), px(18), px(10), px(10));
        ImageView crest = new ImageView(this);
        crest.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo(crest, k.logo, k.shortName.isEmpty() ? k.name : k.shortName);
        col.addView(crest, new LinearLayout.LayoutParams(px(60), px(60)));
        TextView n = text(k.shortName, 13, 0xFFFFFFFF);
        n.setTypeface(BOLD);
        n.setGravity(Gravity.CENTER);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(0, px(10), 0, 0);
        col.addView(n, new LinearLayout.LayoutParams(-1, -2));
        s.inner.addView(col, new FrameLayout.LayoutParams(-1, -1));
        s.outer.setOnClickListener(v -> openTeam(k));
        return s.outer;
    }

    /**
     * "Follow Your Teams and Leagues": a banner on a field of crests. On a league's page OK follows the league (or
     * stops); on All it opens the teams page in IPTV's settings.
     */
    private void fillFollow(final String path) {
        if (followBox == null) return;
        boolean focused = getCurrentFocus() != null && isWithin(getCurrentFocus(), followBox);
        followBox.removeAllViews();
        List<String> crests = new ArrayList<>();
        if (path != null) {
            LeagueData ld = data.get(path);
            if (ld != null && ld.clubs != null) for (Sports.Club k : ld.clubs) if (!k.logo.isEmpty()) crests.add(k.logo);
        } else if (games != null) {
            for (Sports.Game g : games) {
                if (!g.away.logo.isEmpty() && !crests.contains(g.away.logo)) crests.add(g.away.logo);
                if (!g.home.logo.isEmpty() && !crests.contains(g.home.logo)) crests.add(g.home.logo);
            }
        }
        final String name = path == null ? "" : leagueName(path);
        final boolean followable = path != null && !Sports.followableName(path).isEmpty();
        final SharedPreferences p = Profiles.prefs(this);
        boolean on = followable && Sports.leagues(p).contains(path);
        if (path != null && !followable) return;            // a league reached through a team: nothing to follow whole
        Shell s = new Shell(832, 132, 20);
        s.inner.setBackground(round(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF1E2030, 0xFF2B2F48, 0xFF1A2A3A}), 20));
        // The field: rows of crests, faint, across the banner's right part.
        LinearLayout field = new LinearLayout(this);
        field.setOrientation(LinearLayout.VERTICAL);
        field.setPadding(px(380), px(6), 0, 0);
        for (int r = 0, at = 0; r < 3; r++) {
            LinearLayout line = new LinearLayout(this);
            line.setPadding(r % 2 == 0 ? 0 : px(26), 0, 0, 0);
            for (int i = 0; i < 9 && !crests.isEmpty(); i++, at++) {
                ImageView im = new ImageView(this);
                im.setScaleType(ImageView.ScaleType.FIT_CENTER);
                im.setAlpha(0.32f);
                logo(im, crests.get(at % crests.size()));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(34), px(34));
                lp.setMargins(px(8), px(4), px(8), px(4));
                line.addView(im, lp);
            }
            field.addView(line);
        }
        s.inner.addView(field, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF1E2030, 0xE61E2030, 0x001E2030}));
        s.inner.addView(fade, new FrameLayout.LayoutParams(px(560), -1));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setGravity(Gravity.CENTER_VERTICAL);
        words.setPadding(px(28), 0, px(28), 0);
        TextView t = text("Follow Your Teams and Leagues", 22, 0xFFFFFFFF);
        t.setTypeface(BOLD);
        words.addView(t);
        TextView l = text(path == null ? "Their games come first, here and on Home" : on ? "You follow " + name + ": every game is here and on Home"
                : "Every " + name + " game, here and on Home", 14, 0xB3FFFFFF);
        l.setPadding(0, px(4), 0, px(10));
        words.addView(l);
        TextView act = text(path == null ? "Choose your teams  ›" : on ? "✓  Following  ·  OK to stop" : "+  Follow " + name, 14, 0xFFFFFFFF);
        act.setTypeface(BOLD);
        words.addView(act);
        s.inner.addView(words, new FrameLayout.LayoutParams(-1, -1));
        s.outer.setOnClickListener(v -> {
            if (path == null) {
                openTeams();
                return;
            }
            boolean now = !Sports.leagues(p).contains(path);
            Sports.followLeague(p, path, now);
            notice(now ? "Following " + name + ": its games are on Home's last row" : "No longer following " + name);
            fillFollow(path);
            buildPills();
        });
        LinearLayout pad = new LinearLayout(this);
        pad.setPadding(px(52), px(22), px(52), 0);
        pad.setClipChildren(false);
        pad.setClipToPadding(false);
        pad.addView(s.outer);
        followBox.addView(pad);
        if (focused) s.outer.requestFocus();
    }

    /** Standings: a card for each table (a conference, a group), its top ten; OK opens the whole table. */
    private void fillTables(final String path) {
        if (tableBox == null) return;
        LeagueData ld = data.get(path);
        if (ld == null || ld.tables == null || ld.tables.isEmpty() || tableBox.getChildCount() > 0) return;
        tableBox.addView(heading("Standings", null, ""));
        LinearLayout row = strip(tableBox);
        final SharedPreferences p = Profiles.prefs(this);
        List<Shell> cardsMade = new ArrayList<>();
        for (final Sports.Table t : ld.tables) {
            Shell s = new Shell(392, 0, 20);
            s.inner.setBackground(glass(20, false));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(px(18), px(14), px(18), px(12));
            TextView name = text(ld.tables.size() > 1 ? t.name : leagueName(path), 15, 0xFFFFFFFF);
            name.setTypeface(BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(name);
            col.addView(tableRow(null, Sports.cardColumns(t.heads), false, 0x80FFFFFF));
            for (int i = 0; i < Math.min(10, t.rows.size()); i++) {
                Sports.Standing r = t.rows.get(i);
                col.addView(tableRow(r, Sports.cardColumns(r.cells), Sports.following(p, path, r.teamId), 0xE6FFFFFF));
            }
            if (t.rows.size() > 10) {
                TextView more = text("All " + t.rows.size() + "  ›", 12, 0x99FFFFFF);
                more.setPadding(0, px(6), 0, 0);
                col.addView(more);
            }
            s.inner.addView(col, new FrameLayout.LayoutParams(-1, -2));
            s.outer.setOnClickListener(v -> openTable(path, t));
            row.addView(s.outer);
            cardsMade.add(s);
        }
        // Every card as tall as the tallest (a short table, a conference of fewer teams, no longer makes a short card).
        int tallest = 0;
        for (Shell s : cardsMade) {
            s.inner.measure(View.MeasureSpec.makeMeasureSpec(px(392), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            tallest = Math.max(tallest, s.inner.getMeasuredHeight());
        }
        for (Shell s : cardsMade) {
            ViewGroup.LayoutParams lp = s.inner.getLayoutParams();
            lp.height = tallest;
            s.inner.setLayoutParams(lp);
        }
    }

    /** One line of a table: place, crest, name, then the columns (the last, points or the win share, bold). */
    private LinearLayout tableRow(Sports.Standing r, List<String> cells, boolean mine, int color) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(px(6), px(3), px(6), px(3));
        if (mine) line.setBackground(soft(0x2EFFFFFF));
        TextView place = text(r == null ? "" : r.rank < 999 ? String.valueOf(r.rank) : "", 12, 0x99FFFFFF);
        line.addView(place, new LinearLayout.LayoutParams(px(24), -2));
        ImageView crest = new ImageView(this);
        crest.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (r != null) logo(crest, r.logo, r.name);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(18), px(18));
        cl.setMarginEnd(px(8));
        line.addView(crest, cl);
        TextView n = text(r == null ? "" : r.name, 12, color);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        if (mine) n.setTypeface(BOLD);
        line.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        for (int i = 0; i < cells.size(); i++) {
            TextView c = text(cells.get(i), 12, i == cells.size() - 1 ? 0xFFFFFFFF : color);
            c.setGravity(Gravity.END);
            if (i == cells.size() - 1 && r != null) c.setTypeface(BOLD);
            line.addView(c, new LinearLayout.LayoutParams(px(cells.get(i).length() > 3 || i == cells.size() - 1 ? 40 : 30), -2));
        }
        return line;
    }

    /** "Stories from Around the League": a photo card for each, its headline, a line of it, and what it is. */
    private void fillStories(String path) {
        if (storiesBox == null) return;
        LeagueData ld = data.get(path);
        if (ld == null || ld.news == null || ld.news.isEmpty() || storiesBox.getChildCount() > 0) return;
        storiesBox.addView(heading("Stories from Around the League", null, ""));
        LinearLayout row = strip(storiesBox);
        long now = System.currentTimeMillis();
        for (int i = 0; i < Math.min(14, ld.news.size()); i++) row.addView(storyCard(ld.news.get(i), path, now));
    }

    private View storyCard(final Sports.Story st, final String path, long now) {
        Shell s = new Shell(300, 262, 18);
        s.inner.setBackground(round(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF1C1D26, 0xFF15161E}), 18));
        Kit.clip(s.inner, px(18));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        ImageView pic = new ImageView(this);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.setBackgroundColor(0xFF22232D);
        col.addView(pic, new LinearLayout.LayoutParams(-1, px(168)));
        IptvStore.picture(st.image, pic, px(300));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(14), px(10), px(14), px(10));
        TextView h = text(st.headline, 14, 0xFFFFFFFF);
        h.setTypeface(BOLD);
        h.setMaxLines(2);
        h.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(h);
        TextView m = text((st.video() ? "▶  Video" : "Story") + (st.published > 0 ? "   ·   " + Sports.ago(st.published, now) : ""), 11, 0x99FFFFFF);
        m.setPadding(0, px(4), 0, 0);
        words.addView(m);
        col.addView(words);
        s.inner.addView(col, new FrameLayout.LayoutParams(-1, -1));
        s.outer.setOnClickListener(v -> openStory(st, path));
        return s.outer;
    }

    // ---- cards ----------------------------------------------------------------------------------------------

    /**
     * A card's two parts: `outer` holds the soft light (Halo) in its padding and grows when selected; `inner` is the
     * card, its rim a bright line while selected. Both looks are made once, so moving the selector allocates nothing.
     */
    private final class Shell {
        final FrameLayout outer = new FrameLayout(SportsActivity.this), inner = new FrameLayout(SportsActivity.this);
        final Halo halo;

        /** wDp by hDp (hDp 0: as tall as it needs), corners radiusDp. */
        Shell(int wDp, int hDp, float radiusDp) {
            int pad = px(12);
            halo = new Halo(px(radiusDp), pad);
            outer.setPadding(pad, pad, pad, pad);
            outer.setClipChildren(false);
            outer.setClipToPadding(false);
            outer.setFocusable(true);
            outer.setBackground(halo);
            halo.setAlpha(0);
            final GradientDrawable idle = rim(radiusDp, false), lit = rim(radiusDp, true);
            inner.setForeground(idle);
            outer.addView(inner, new FrameLayout.LayoutParams(px(wDp), hDp > 0 ? px(hDp) : -2));
            outer.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            outer.setOnFocusChangeListener((v, f) -> {
                inner.setForeground(f ? lit : idle);
                outer.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.MOVE_MS).setInterpolator(Ui.ease()).start();
                ObjectAnimator a = ObjectAnimator.ofInt(halo, "alpha", halo.getAlpha(), f ? 255 : 0);
                a.setDuration(f ? Ui.MOVE_MS : Ui.FOCUS_MS);
                a.setInterpolator(Ui.ease());
                a.start();
            });
        }
    }

    /** A card's rim: a hairline at rest, a bright line selected. */
    private GradientDrawable rim(float radiusDp, boolean lit) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0);
        g.setCornerRadius(px(radiusDp));
        g.setStroke(lit ? Math.max(2, px(2f)) : Math.max(1, px(0.75f)), lit ? 0xF2FFFFFF : 0x26FFFFFF);
        return g;
    }

    private GradientDrawable round(GradientDrawable g, float radiusDp) {
        g.setCornerRadius(px(radiusDp));
        return g;
    }

    /** A pill of words: a time, LIVE, Final. */
    private GradientDrawable pillShape(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(px(200));
        return g;
    }

    /**
     * A game in a Matches row, as Apple's: the card split on a slant in the two teams' colours, both crests, a pill
     * with the time (red while on, Final after) and the scores large, the teams along the foot.
     */
    private final class MatchCard {
        final Shell s = new Shell(300, 168, 18);
        final FrameLayout outer = s.outer;
        final Split split = new Split(px(18));
        final TextView pill, awayScore, homeScore, names, pens, watchMark, star;
        final ImageView awayCrest = new ImageView(SportsActivity.this), homeCrest = new ImageView(SportsActivity.this);
        Sports.Game g;

        MatchCard(Sports.Game game) {
            s.inner.setBackground(split);
            pill = text("", 11, 0xFFFFFFFF);
            pill.setTypeface(BOLD);
            pill.setSingleLine(true);
            pill.setPadding(px(10), px(3), px(10), px(3));
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            pl.setMargins(px(14), px(12), px(14), 0);
            s.inner.addView(pill, pl);
            // Top right: a star when a team on the card is followed, and the play mark when it can be watched.
            LinearLayout marks = new LinearLayout(SportsActivity.this);
            marks.setGravity(Gravity.CENTER_VERTICAL);
            star = text("★", 12, 0xFFFFFFFF);
            watchMark = text("▶", 11, 0xCCFFFFFF);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
            wl.setMarginStart(px(8));
            marks.addView(star);
            marks.addView(watchMark, wl);
            FrameLayout.LayoutParams ml0 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            ml0.setMargins(0, px(13), px(16), 0);
            s.inner.addView(marks, ml0);

            LinearLayout mid = new LinearLayout(SportsActivity.this);
            mid.setGravity(Gravity.CENTER_VERTICAL);
            mid.setPadding(px(22), 0, px(22), 0);
            awayCrest.setScaleType(ImageView.ScaleType.FIT_CENTER);
            homeCrest.setScaleType(ImageView.ScaleType.FIT_CENTER);
            mid.addView(awayCrest, new LinearLayout.LayoutParams(px(58), px(58)));
            awayScore = score();
            mid.addView(awayScore, new LinearLayout.LayoutParams(0, -2, 1f));
            pens = text("", 11, 0xE6FFFFFF);
            pens.setGravity(Gravity.CENTER);
            mid.addView(pens);
            homeScore = score();
            mid.addView(homeScore, new LinearLayout.LayoutParams(0, -2, 1f));
            mid.addView(homeCrest, new LinearLayout.LayoutParams(px(58), px(58)));
            FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
            ml.topMargin = -px(4);
            s.inner.addView(mid, ml);

            names = text("", 13, 0xFFFFFFFF);
            names.setTypeface(BOLD);
            names.setSingleLine(true);
            names.setEllipsize(TextUtils.TruncateAt.END);
            names.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            nl.setMargins(px(14), 0, px(14), px(12));
            s.inner.addView(names, nl);
            outer.setOnClickListener(v -> openGame(g));
            bind(game);
        }

        private TextView score() {
            TextView t = text("", 34, 0xFFFFFFFF);
            t.setTypeface(COND);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            return t;
        }

        void bind(Sports.Game game) {
            boolean again = g != null && g.id.equals(game.id);       // the same game, newer words
            String wasAway = awayScore.getText().toString(), wasHome = homeScore.getText().toString();
            g = game;
            outer.setTag(g);
            int a = Sports.teamColor(g.away.color, g.away.alt), h = Sports.teamColor(g.home.color, g.home.alt);
            if (g.race()) a = h = 0xFF8A1C1C;
            split.set(a == 0 ? 0xFF2E3142 : a, h == 0 ? 0xFF22242F : h);
            if (g.live()) {
                String clock = Sports.badge(g).replace("LIVE", "").trim();
                pill.setText(clock.isEmpty() ? "●  LIVE" : "●  LIVE  " + clock);
                pill.setBackground(pillShape(PILL_RED));
            } else {
                pill.setText(g.done() ? (g.abandoned ? "Abandoned" : "Final") : Sports.when(g));
                pill.setBackground(pillShape(0x66000000));
            }
            boolean scored = !g.race() && (g.live() || g.done());
            awayScore.setText(scored ? g.away.score : "");
            homeScore.setText(scored ? g.home.score : "");
            String pw = Sports.pensWords(g);
            pens.setText(pw.replace(" Pens", "\nPens"));
            pens.setVisibility(pw.isEmpty() ? View.GONE : View.VISIBLE);
            logo(awayCrest, g.away.logo, g.race() ? "" : g.away.name);
            if (g.race()) {
                homeCrest.setImageDrawable(null);
                int at = g.home.name.indexOf("   ·   Leader ");
                String session = at > 0 ? g.home.name.substring(0, at) + "  ·  " + g.home.name.substring(at + 7) : g.home.name;
                awayScore.setText("");
                homeScore.setText("");
                names.setText(g.away.name + "  ·  " + session);
            } else {
                logo(homeCrest, g.home.logo, g.home.name);
                names.setText(g.away.name + " vs. " + g.home.name);
                // A finished game: the beaten side's score greys a little.
                double x = number(g.away.score), y = number(g.home.score);
                awayScore.setAlpha(g.done() && x < y ? 0.6f : 1f);
                homeScore.setAlpha(g.done() && y < x ? 0.6f : 1f);
            }
            watchMark.setVisibility(!g.done() && (g.channel != null || !g.app.isEmpty()) ? View.VISIBLE : View.GONE);
            SharedPreferences prefs = Profiles.prefs(SportsActivity.this);
            star.setVisibility(!g.race() && (Sports.following(prefs, g.path, g.away.id) || Sports.following(prefs, g.path, g.home.id))
                    ? View.VISIBLE : View.GONE);
            // A score that moved while the card is on the page: it pops, in place.
            if (again && !g.race() && g.live()) {
                String na = awayScore.getText().toString(), nh = homeScore.getText().toString();
                if (!wasAway.isEmpty() && !wasAway.equals(na)) pop(awayScore);
                if (!wasHome.isEmpty() && !wasHome.equals(nh)) pop(homeScore);
            }
        }
    }

    /** A score that changed: a little larger and back, 250 ms, no overshoot. */
    private void pop(final TextView t) {
        t.animate().cancel();
        t.setScaleX(1f);
        t.setScaleY(1f);
        t.animate().scaleX(1.18f).scaleY(1.18f).setDuration(125).setInterpolator(Ui.ease())
                .withEndAction(() -> t.animate().scaleX(1f).scaleY(1f).setDuration(125).setInterpolator(Ui.ease()).start()).start();
    }

    /**
     * Two colours split on a slant, corners rounded, a soft shade over them (lighter at the top, darker at the foot
     * where the words are). Paths and shaders are made when the size changes, never while drawing.
     */
    static final class Split extends Drawable {
        private final Paint left = new Paint(Paint.ANTI_ALIAS_FLAG), right = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path(), leftPart = new Path();
        private final RectF r = new RectF();
        private final float radius;

        Split(float radiusPx) {
            radius = radiusPx;
        }

        void set(int a, int b) {
            left.setColor(a);
            right.setColor(b);
            invalidateSelf();
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            r.set(b);
            clip.reset();
            clip.addRoundRect(r, radius, radius, Path.Direction.CW);
            leftPart.reset();
            leftPart.moveTo(b.left, b.top);
            leftPart.lineTo(b.left + b.width() * 0.58f, b.top);
            leftPart.lineTo(b.left + b.width() * 0.42f, b.bottom);
            leftPart.lineTo(b.left, b.bottom);
            leftPart.close();
            leftPart.op(clip, Path.Op.INTERSECT);
            shade.setShader(new LinearGradient(0, b.top, 0, b.bottom, new int[]{0x1FFFFFFF, 0x00000000, 0x80000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            c.drawPath(clip, right);
            c.drawPath(leftPart, left);
            c.drawPath(clip, shade);
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ---- the big picture at the top ------------------------------------------------------------------------

    private Hero hero;
    /** The big pictures, decoded at the screen's width: three at most are held. */
    private final LruCache<String, Bitmap> heroes = new LruCache<>(3);
    /** Pictures being fetched, each with everything waiting for it (a fast turn asks again: none is dropped). */
    private final Map<String, List<Runnable>> heroWait = new HashMap<>();
    /** Pictures that could not be read, when: not asked for again for five minutes. */
    private final Map<String, Long> heroFailed = new HashMap<>();
    private static final long HERO_RETRY_MS = 5 * 60_000L, CROSSFADE_MS = 450;

    /**
     * The big picture: a photo (or the teams' colours) darkened from the left and into the page below; over it the
     * league, the competition's words, a pill with the time, the two teams in large condensed capitals with their
     * crests, where it is on and a line of its story; then Watch, Details, Follow for each side, and › for the next.
     */
    private final class Hero {
        final FrameLayout frame = new FrameLayout(SportsActivity.this);
        final ImageView photo = new ImageView(SportsActivity.this);
        final LinearLayout content = new LinearLayout(SportsActivity.this), dots = new LinearLayout(SportsActivity.this);
        final ImageView leagueLogo = new ImageView(SportsActivity.this), awayCrest = new ImageView(SportsActivity.this), homeCrest = new ImageView(SportsActivity.this);
        final TextView league, note, pill, awayName, homeName, awayScore, homeScore, where, story;
        final LinearLayout awayLine, homeLine;
        final TextView primary, details, followAway, followHome, next;
        final List<Object> items = new ArrayList<>();
        /** Each item's photo address, once chosen (by game id or headline). */
        final Map<String, String> photos = new HashMap<>();
        int at;
        String shownPhoto;
        /** The game whose scores the big picture shows now: a changed score pops only for the same game. */
        String scoreOf = "";

        Hero() {
            frame.setClipChildren(false);
            frame.setBackgroundColor(BG);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(photo, new FrameLayout.LayoutParams(-1, -1));
            View side = new View(SportsActivity.this);
            side.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF20B0B10, 0xC70B0B10, 0x400B0B10, 0x000B0B10}));
            frame.addView(side, new FrameLayout.LayoutParams(-1, -1));
            View topShade = new View(SportsActivity.this);
            topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xB30B0B10, 0x000B0B10}));
            frame.addView(topShade, new FrameLayout.LayoutParams(-1, px(120), Gravity.TOP));
            View foot = new View(SportsActivity.this);
            foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x000B0B10, 0x990B0B10, BG}));
            frame.addView(foot, new FrameLayout.LayoutParams(-1, px(150), Gravity.BOTTOM));

            content.setOrientation(LinearLayout.VERTICAL);
            content.setClipChildren(false);
            content.setClipToPadding(false);
            content.setPadding(px(64), 0, px(64), px(26));
            LinearLayout chip = new LinearLayout(SportsActivity.this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            leagueLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(22), px(22));
            ll.setMarginEnd(px(8));
            chip.addView(leagueLogo, ll);
            league = text("", 14, 0xE6FFFFFF);
            league.setTypeface(BOLD);
            chip.addView(league);
            note = text("", 11, 0xFFFFFFFF);
            note.setTypeface(BOLD);
            note.setLetterSpacing(0.08f);
            note.setPadding(px(9), px(2), px(9), px(2));
            GradientDrawable nb = pillShape(0);
            nb.setStroke(Math.max(1, px(1)), 0x99FFFFFF);
            note.setBackground(nb);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
            nl.setMarginStart(px(12));
            chip.addView(note, nl);
            content.addView(chip);
            pill = text("", 13, 0xFFFFFFFF);
            pill.setTypeface(BOLD);
            pill.setPadding(px(12), px(4), px(12), px(4));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
            pl.topMargin = px(12);
            content.addView(pill, pl);
            awayName = name();
            homeName = name();
            awayScore = bigScore();
            homeScore = bigScore();
            awayLine = teamLine(awayCrest, awayName, awayScore);
            homeLine = teamLine(homeCrest, homeName, homeScore);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2);
            al.topMargin = px(8);
            content.addView(awayLine, al);
            content.addView(homeLine);
            where = text("", 13, 0xB3FFFFFF);
            where.setSingleLine(true);
            where.setPadding(0, px(6), 0, 0);
            content.addView(where);
            story = text("", 15, 0xFFFFFFFF);
            story.setMaxLines(1);
            story.setEllipsize(TextUtils.TruncateAt.END);
            story.setMaxWidth(px(560));
            story.setPadding(0, px(4), 0, 0);
            content.addView(story);
            LinearLayout acts = new LinearLayout(SportsActivity.this);
            acts.setGravity(Gravity.CENTER_VERTICAL);
            acts.setClipChildren(false);
            primary = button("Details", this::pressPrimary);
            details = button("Details", () -> {
                Object o = current();
                if (o instanceof Sports.Game) openGame((Sports.Game) o);
            });
            followAway = button("", () -> follow(true));
            followHome = button("", () -> follow(false));
            next = button("›", () -> {
                turn(1);
                main.removeCallbacks(heroTick);              // a turn by hand: the next one by itself is a full wait away
                if (resumed) main.postDelayed(heroTick, HERO_EVERY);
            });
            for (TextView b : new TextView[]{primary, details, followAway, followHome, next}) {
                b.setTag("hero");
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
                bl.setMarginEnd(px(10));
                acts.addView(b, bl);
            }
            LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(-1, -2);
            xl.topMargin = px(14);
            content.addView(acts, xl);
            frame.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            dots.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            dl.setMargins(0, 0, px(64), px(40));
            frame.addView(dots, dl);
        }

        private TextView name() {
            TextView t = text("", 40, 0xFFFFFFFF);
            t.setTypeface(COND);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setIncludeFontPadding(false);
            return t;
        }

        private TextView bigScore() {
            TextView t = text("", 40, 0xFFFFFFFF);
            t.setTypeface(COND);
            t.setIncludeFontPadding(false);
            t.setPadding(px(18), 0, 0, 0);
            return t;
        }

        private LinearLayout teamLine(ImageView crest, TextView n, TextView score) {
            LinearLayout l = new LinearLayout(SportsActivity.this);
            l.setGravity(Gravity.CENTER_VERTICAL);
            crest.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(40), px(40));
            cl.setMarginEnd(px(14));
            l.addView(crest, cl);
            n.setMaxWidth(px(520));
            l.addView(n);
            l.addView(score);
            return l;
        }

        boolean has(View v) {
            return "hero".equals(v.getTag()) && isWithin(v, frame);
        }

        Object current() {
            return items.isEmpty() ? null : items.get(Math.min(at, items.size() - 1));
        }

        /** Nothing to show yet: a line where the teams go. */
        void say(String words) {
            items.clear();
            at = 0;
            bindEmpty(words);
        }

        /** New games (or stories) to turn through; the one shown stays if it is still there. */
        void show(List<Object> now, String empty) {
            Object was = current();
            items.clear();
            items.addAll(now);
            at = 0;
            boolean kept = false;
            for (int i = 0; was != null && i < items.size(); i++) if (key(items.get(i)).equals(key(was))) {
                at = i;
                kept = true;
            }
            if (items.isEmpty()) bindEmpty(empty);
            else bind(was != null && !kept);       // the one shown is gone: the next slides in rather than snapping
        }

        /** True when `now` is the same items in the same order as the carousel has. */
        boolean sameAs(List<Object> now) {
            if (now.size() != items.size()) return false;
            for (int i = 0; i < now.size(); i++) if (!key(now.get(i)).equals(key(items.get(i)))) return false;
            return true;
        }

        private String key(Object o) {
            return o instanceof Sports.Game ? ((Sports.Game) o).id : "story|" + ((Sports.Story) o).headline;
        }

        /** The same items, newer words (a score, the clock). */
        void rebind() {
            if (items.isEmpty()) return;
            List<Object> fresh = new ArrayList<>();
            for (Object o : items) {
                Object f = o;
                if (o instanceof Sports.Game) {
                    MatchCard c = cards.get(((Sports.Game) o).id);
                    if (c != null) f = c.g;
                }
                fresh.add(f);
            }
            items.clear();
            items.addAll(fresh);
            bind(false);
        }

        void turn(int by) {
            if (items.size() < 2) return;
            at = (at + by + items.size()) % items.size();
            bind(true);
        }

        private void pressPrimary() {
            Object o = current();
            if (o instanceof Sports.Story) openStory((Sports.Story) o, filter);
            else if (o instanceof Sports.Game) {
                Sports.Game g = (Sports.Game) o;
                if (watchable(g)) watchGame(g);
                else openGame(g);
            }
        }

        private boolean watchable(Sports.Game g) {
            return !g.done() && (g.live() || Sports.aboutToStart(g, System.currentTimeMillis())) && (g.channel != null || !g.app.isEmpty());
        }

        private void follow(boolean away) {
            Object o = current();
            if (!(o instanceof Sports.Game)) return;
            Sports.Game g = (Sports.Game) o;
            Sports.Team t = away ? g.away : g.home;
            SharedPreferences p = Profiles.prefs(SportsActivity.this);
            boolean on = Sports.following(p, g.path, t.id);
            if (on) Sports.unfollow(p, g.path, t.id);
            else Sports.add(p, new String[]{g.path, t.id, t.name, g.leagueName});
            t.fav = !on;
            notice(on ? "No longer following " + t.name : "Following " + t.name + ": their games come first, here and on Home");
            bind(false);
            rebindCards();
        }

        private void bindEmpty(String words) {
            View had = getCurrentFocus();
            if (had != null && !has(had)) had = null;
            frame.setBackgroundColor(BG);
            setPhoto(null);
            String logo = filter == null ? "" : Sports.pageLogo(filter);
            leagueLogo.setVisibility(logo.isEmpty() ? View.GONE : View.VISIBLE);
            if (!logo.isEmpty()) logo(leagueLogo, logo);
            league.setText(filter == null ? "" : leagueName(filter));
            note.setVisibility(View.GONE);
            pill.setVisibility(View.GONE);
            awayCrest.setVisibility(View.GONE);
            awayName.setText(words);
            awayName.setTextSize(24);
            awayName.setTypeface(BOLD);
            awayName.setTextColor(0xB3FFFFFF);
            awayName.setSingleLine(false);
            awayName.setMaxLines(2);
            awayScore.setText("");
            homeLine.setVisibility(View.GONE);
            where.setVisibility(View.GONE);
            story.setVisibility(View.GONE);
            for (TextView b : new TextView[]{primary, details, followAway, followHome, next}) b.setVisibility(View.GONE);
            dots.removeAllViews();
            moveFocusOff(had);
        }

        /** The item at `at` into the views; `moving`: it slides in (the carousel turned). */
        void bind(boolean moving) {
            Object o = current();
            if (o == null) return;
            // Where the selector is now, asked before any button is hidden: hiding a focused view clears its focus,
            // and afterwards there is nothing to tell that it was on one of ours.
            View had = getCurrentFocus();
            if (had != null && !has(had)) had = null;
            awayName.setTextColor(0xFFFFFFFF);
            awayName.setTypeface(COND);
            awayCrest.setVisibility(View.VISIBLE);
            if (o instanceof Sports.Game) bindGame((Sports.Game) o, moving);
            else bindStory((Sports.Story) o, moving);
            dots.removeAllViews();
            for (int i = 0; items.size() > 1 && i < items.size(); i++) {
                View dot = new View(SportsActivity.this);
                dot.setBackground(pillShape(i == at ? 0xFFFFFFFF : 0x59FFFFFF));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(i == at ? 18 : 6), px(6));
                lp.setMarginStart(px(6));
                dots.addView(dot, lp);
            }
            next.setVisibility(items.size() > 1 ? View.VISIBLE : View.GONE);
            moveFocusOff(had);
            pictures();
            if (moving) {
                content.setAlpha(0f);
                content.setTranslationX(px(24));
                content.animate().alpha(1f).translationX(0f).setDuration(Ui.REVEAL_MS + 80).setInterpolator(Ui.ease()).start();
            }
        }

        /** A button the selector was on has gone: it moves to the first one still there. */
        private void moveFocusOff(View had) {
            if (had == null || had.getVisibility() == View.VISIBLE) return;
            if (primary.getVisibility() == View.VISIBLE) primary.requestFocus();
            else if (firstCard != null) firstCard.requestFocus();
        }

        /** The ground behind the words: from the one before, a crossfade, when the carousel turned. */
        private void setBack(Drawable next, boolean moving) {
            Drawable cur = frame.getBackground();
            if (cur instanceof TransitionDrawable) cur = ((TransitionDrawable) cur).getDrawable(1);
            if (!moving || cur == null || cur instanceof ColorDrawable) {
                frame.setBackground(next);
                return;
            }
            TransitionDrawable td = new TransitionDrawable(new Drawable[]{cur, next});
            td.setCrossFadeEnabled(true);
            frame.setBackground(td);
            td.startTransition((int) CROSSFADE_MS);
        }

        private void bindGame(Sports.Game g, boolean moving) {
            int a = Sports.teamColor(g.away.color, g.away.alt), h = Sports.teamColor(g.home.color, g.home.alt);
            if (g.race()) a = h = 0xFF7A1414;
            setBack(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{a == 0 ? 0xFF262A3A : a, BG, h == 0 ? 0xFF1A1C28 : Sports.scale(h, 0.8f)}), moving);
            String logo = Sports.pageLogo(g.path);
            leagueLogo.setVisibility(logo.isEmpty() ? View.GONE : View.VISIBLE);
            logo(leagueLogo, logo);
            league.setText(g.leagueName);
            note.setText(g.note.toUpperCase(Locale.US));
            note.setVisibility(g.note.isEmpty() ? View.GONE : View.VISIBLE);
            pill.setVisibility(View.VISIBLE);
            if (g.live()) {
                String clock = Sports.badge(g).replace("LIVE", "").trim();
                pill.setText(clock.isEmpty() ? "●  LIVE" : "●  LIVE   " + clock);
                pill.setBackground(pillShape(PILL_RED));
            } else {
                String pw = Sports.pensWords(g);
                pill.setText(g.done() ? (g.abandoned ? "Abandoned" : "Final") + (pw.isEmpty() ? "" : "  ·  " + pw) : Sports.when(g));
                pill.setBackground(pillShape(0x4DFFFFFF));
            }
            awayName.setTextSize(40);
            awayName.setSingleLine(true);
            awayName.setText(g.away.name.toUpperCase(Locale.US));
            logo(awayCrest, g.away.logo, g.race() ? "" : g.away.name);
            homeLine.setVisibility(View.VISIBLE);
            boolean scored = !g.race() && (g.live() || g.done());
            String oa = awayScore.getText().toString(), oh = homeScore.getText().toString();
            boolean same = g.id.equals(scoreOf);
            scoreOf = g.id;
            awayScore.setText(scored ? g.away.score : "");
            homeScore.setText(scored ? g.home.score : "");
            if (same && !moving && scored) {
                if (!oa.isEmpty() && !oa.equals(g.away.score)) pop(awayScore);
                if (!oh.isEmpty() && !oh.equals(g.home.score)) pop(homeScore);
            }
            if (g.race()) {
                int at = g.home.name.indexOf("   ·   Leader ");
                homeName.setText((at > 0 ? g.home.name.substring(0, at) : g.home.name).toUpperCase(Locale.US));
                homeCrest.setImageDrawable(null);
                homeCrest.setVisibility(View.INVISIBLE);
            } else {
                homeName.setText(g.home.name.toUpperCase(Locale.US));
                homeCrest.setVisibility(View.VISIBLE);
                logo(homeCrest, g.home.logo, g.home.name);
            }
            String w = Sports.whereWords(g);
            where.setText(w.isEmpty() ? "" : (g.channel != null || !g.app.isEmpty() ? "▶  " : "") + Character.toUpperCase(w.charAt(0)) + w.substring(1));
            where.setVisibility(w.isEmpty() ? View.GONE : View.VISIBLE);
            String line = g.story;
            if (line.isEmpty()) {
                LeagueData ld = data.get(g.path);
                if (ld != null && ld.news != null)
                    for (int pass = 0; pass < 2 && line.isEmpty(); pass++)
                        for (Sports.Story s : ld.news)
                            if (Sports.aboutOnly(s, g, pass == 0)) {      // a line about these two teams only
                                line = s.headline;
                                break;
                            }
            }
            story.setText(line);
            story.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
            boolean watch = watchable(g);
            primary.setVisibility(View.VISIBLE);
            primary.setText(watch ? (g.channel != null ? "▶  Watch" : Sports.appInstalled(SportsActivity.this, g) || Sports.leagueWord(g.path).isEmpty() ? "▶  Open " + g.app : "▶  Try " + Sports.leagueWord(g.path) + " channels") : "Details");
            details.setVisibility(watch ? View.VISIBLE : View.GONE);
            SharedPreferences p = Profiles.prefs(SportsActivity.this);
            followAway.setVisibility(g.race() ? View.GONE : View.VISIBLE);
            followHome.setVisibility(g.race() ? View.GONE : View.VISIBLE);
            if (!g.race()) {
                followAway.setText((Sports.following(p, g.path, g.away.id) ? "✓  " : "+  ") + g.away.name);
                followHome.setText((Sports.following(p, g.path, g.home.id) ? "✓  " : "+  ") + g.home.name);
            }
        }

        private void bindStory(Sports.Story s, boolean moving) {
            scoreOf = "";
            setBack(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF262A3A, BG}), moving);
            String logo = filter == null ? "" : Sports.pageLogo(filter);
            leagueLogo.setVisibility(logo.isEmpty() ? View.GONE : View.VISIBLE);
            logo(leagueLogo, logo);
            league.setText(filter == null ? "" : leagueName(filter));
            note.setVisibility(View.GONE);
            pill.setVisibility(View.VISIBLE);
            pill.setText((s.video() ? "▶  Video" : "Story") + (s.published > 0 ? "   ·   " + Sports.ago(s.published, System.currentTimeMillis()) : ""));
            pill.setBackground(pillShape(0x4DFFFFFF));
            awayCrest.setVisibility(View.GONE);
            awayName.setTextSize(32);
            awayName.setSingleLine(false);
            awayName.setMaxLines(2);
            awayName.setText(s.headline);
            awayScore.setText("");
            homeLine.setVisibility(View.GONE);
            where.setVisibility(View.GONE);
            story.setText(s.summary);
            story.setVisibility(s.summary.isEmpty() ? View.GONE : View.VISIBLE);
            primary.setVisibility(View.VISIBLE);
            primary.setText("Read");
            details.setVisibility(View.GONE);
            followAway.setVisibility(View.GONE);
            followHome.setVisibility(View.GONE);
        }

        /** The photo of the item shown (from the stories, once read), and the next item's ready behind it. */
        void pictures() {
            Object o = current();
            if (o == null) return;
            String url = photoOf(o);
            setPhoto(url.isEmpty() ? null : url);
            if (items.size() > 1) {
                String nextUrl = photoOf(items.get((at + 1) % items.size()));
                if (!nextUrl.isEmpty()) heroPhoto(nextUrl, null);
            }
        }

        private String photoOf(Object o) {
            String k = key(o);
            String have = photos.get(k);
            if (have != null && !have.isEmpty()) return have;
            String url = "";
            if (o instanceof Sports.Story) url = ((Sports.Story) o).image;
            else {
                Sports.Game g = (Sports.Game) o;
                LeagueData ld = data.get(g.path);
                if (ld != null && ld.news != null) {
                    Set<String> used = new HashSet<>();
                    for (Map.Entry<String, String> e : photos.entrySet()) if (!e.getKey().equals(k)) used.add(e.getValue());
                    url = Sports.heroPicture(g, ld.news, used);
                }
            }
            if (!url.isEmpty()) photos.put(k, url);
            if (photos.size() > 40) photos.clear();
            return url;
        }

        /** Shows the photo at `url` (null: none, the colours behind show), fading in once it is ready. */
        void setPhoto(final String url) {
            if (url == null) {
                shownPhoto = null;
                swapPhoto(null);
                return;
            }
            if (url.equals(shownPhoto) && photo.getDrawable() != null) return;
            shownPhoto = url;
            Bitmap b = heroes.get(url);
            if (b != null) {
                swapPhoto(b);
                return;
            }
            // Until it arrives the last picture stays, and the new one crossfades over it (nothing blinks out).
            heroPhoto(url, () -> {
                if (!url.equals(shownPhoto)) return;
                Bitmap got = heroes.get(url);
                if (got != null) swapPhoto(got);
            });
        }

        /** `next` (null: none) over what the photo shows now, a real crossfade; a plain fade in over nothing. */
        private void swapPhoto(Bitmap next) {
            Drawable now = photo.getDrawable();
            if (now instanceof TransitionDrawable) now = ((TransitionDrawable) now).getDrawable(1);
            if (next == null && now instanceof ColorDrawable) return;       // already showing none
            photo.animate().cancel();
            photo.setAlpha(1f);
            if (now == null && next == null) return;
            if (now == null) {
                photo.setImageBitmap(next);
                photo.setAlpha(0f);
                photo.animate().alpha(1f).setDuration(Ui.PAGE_IN_MS).setInterpolator(Ui.ease()).start();
                return;
            }
            Drawable to = next == null ? new ColorDrawable(0) : new BitmapDrawable(getResources(), next);
            TransitionDrawable td = new TransitionDrawable(new Drawable[]{now, to});
            td.setCrossFadeEnabled(true);
            photo.setImageDrawable(td);
            td.startTransition((int) CROSSFADE_MS);
        }
    }

    /** Fetches a big picture at the screen's width (at most 1280 px) off the main thread, keeps it, then `ready`. */
    private void heroPhoto(final String url, final Runnable ready) {
        if (heroes.get(url) != null) {
            if (ready != null) ready.run();
            return;
        }
        Long failed = heroFailed.get(url);
        if (failed != null && System.currentTimeMillis() - failed < HERO_RETRY_MS) return;
        List<Runnable> waiting = heroWait.get(url);
        if (waiting != null) {                       // already on its way: this one waits for it too
            if (ready != null) waiting.add(ready);
            return;
        }
        waiting = new ArrayList<>();
        if (ready != null) waiting.add(ready);
        heroWait.put(url, waiting);
        final android.content.Context app = getApplicationContext();
        final int w = Math.min(getResources().getDisplayMetrics().widthPixels, 1280);
        Ui.work(() -> {
            final Bitmap b = IptvStore.fetch(app, url, w);
            main.post(() -> {
                List<Runnable> all = heroWait.remove(url);
                if (isDestroyed()) return;
                if (b == null) {
                    heroFailed.put(url, System.currentTimeMillis());
                    return;
                }
                heroFailed.remove(url);
                heroes.put(url, b);
                if (all != null) for (Runnable r : all) r.run();
            });
        });
    }

    /** Every few seconds the big picture turns to its next game, while the selector is not on it and it shows. */
    private void heroTurn() {
        main.removeCallbacks(heroTick);
        if (!resumed) return;
        View f = getCurrentFocus();
        boolean on = f != null && hero.has(f);
        if (!on && stack.isEmpty() && bodyScroll.getScrollY() < px(HERO_DP) / 2) hero.turn(1);
        main.postDelayed(heroTick, HERO_EVERY);
    }

    // ---- a team's page ---------------------------------------------------------------------------------------

    private void openTeam(Sports.Club k) {
        openTeam(k.path, k.id, k.shortName.isEmpty() ? k.name : k.shortName, k.league, k.logo, k.color, k.alt);
    }

    /**
     * A team's page: its colours behind, the crest, its name in large capitals, its record and place, Follow; then
     * its next games and its latest results, as cards that open each game.
     */
    private void openTeam(final String path, final String id, final String name, final String leagueName, String logoUrl, String color, String alt) {
        int c = Sports.teamColor(color, alt);
        LinearLayout[] colOut = new LinearLayout[1];
        final FrameLayout page = pageFrame(colOut, c == 0 ? 0xFF1C1E2A : Sports.scale(c, 0.75f));
        final LinearLayout col = colOut[0];
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(64), px(10), px(64), 0);
        final ImageView crest = new ImageView(this);
        crest.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo(crest, logoUrl, name);
        head.addView(crest, new LinearLayout.LayoutParams(px(96), px(96)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(24), 0, 0, 0);
        TextView lg = text(leagueName, 14, 0xCCFFFFFF);
        lg.setTypeface(BOLD);
        words.addView(lg);
        final TextView big = text(name.toUpperCase(Locale.US), 46, 0xFFFFFFFF);
        big.setTypeface(COND);
        big.setSingleLine(true);
        big.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(big);
        final TextView record = text("", 14, 0xB3FFFFFF);
        words.addView(record);
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(head);

        final SharedPreferences p = Profiles.prefs(this);
        final TextView[] follow = new TextView[1];
        follow[0] = button("", () -> {
            boolean on = Sports.following(p, path, id);
            if (on) Sports.unfollow(p, path, id);
            else Sports.add(p, new String[]{path, id, name, leagueName});
            follow[0].setText(on ? "+  Follow" : "✓  Following");
            notice(on ? "No longer following " + name : "Following " + name + ": their games come first, here and on Home");
        });
        follow[0].setText(Sports.following(p, path, id) ? "✓  Following" : "+  Follow");
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        acts.setPadding(px(64), px(18), px(64), 0);
        acts.addView(follow[0]);
        col.addView(acts);

        final LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        col.addView(rows);
        final TextView wait = text("Reading " + name + "'s games…", 15, 0x99FFFFFF);
        wait.setPadding(px(64), px(26), px(64), 0);
        rows.addView(wait);
        push(page);
        follow[0].requestFocus();

        final android.content.Context app = getApplicationContext();
        Ui.work(() -> {
            final Sports.TeamInfo info = Sports.team(app, path, id, leagueName);
            main.post(() -> {
                if (isDestroyed() || !stack.contains(page)) return;
                rows.removeAllViews();
                if (info == null) {
                    wait.setText("This team's games can't be reached right now");
                    rows.addView(wait);
                    return;
                }
                if ((crest.getDrawable() == null || crest.getDrawable() instanceof Initials) && !info.club.logo.isEmpty()) logo(crest, info.club.logo, name);
                String r = info.record + (info.record.isEmpty() || info.standing.isEmpty() ? "" : "   ·   ") + info.standing;
                record.setText(r);
                int tc = Sports.teamColor(info.club.color, info.club.alt);
                if (tc != 0) page.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Sports.scale(tc, 0.75f), BG, BG}));
                if (!info.next.isEmpty()) {
                    rows.addView(heading("Next Games", null, ""));
                    LinearLayout row = strip(rows);
                    for (Sports.Game g : info.next) row.addView(new MatchCard(g).outer);
                }
                if (!info.results.isEmpty()) {
                    rows.addView(heading("Results", null, ""));
                    LinearLayout row = strip(rows);
                    for (Sports.Game g : info.results) {
                        MatchCard mc = new MatchCard(g);
                        mc.pill.setText(Sports.dayWords(g.start) + "  ·  Final");
                        row.addView(mc.outer);
                    }
                }
                if (info.next.isEmpty() && info.results.isEmpty()) {
                    wait.setText("No games listed for " + name + " right now");
                    rows.addView(wait);
                }
            });
        });
    }

    // ---- a standings table in full ----------------------------------------------------------------------------

    private void openTable(final String path, Sports.Table t) {
        LinearLayout[] colOut = new LinearLayout[1];
        FrameLayout page = pageFrame(colOut, 0xFF15161E);
        LinearLayout col = colOut[0];
        col.setPadding(px(64), px(30), px(64), px(48));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String logo = Sports.pageLogo(path);
        if (!logo.isEmpty()) {
            ImageView im = new ImageView(this);
            im.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo(im, logo);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(32), px(32));
            il.setMarginEnd(px(14));
            head.addView(im, il);
        }
        TextView h = text(t.name.isEmpty() ? leagueName(path) : t.name, 26, 0xFFFFFFFF);
        h.setTypeface(BOLD);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text("OK opens a team", 12, 0x99FFFFFF));
        col.addView(head);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(20, false));
        card.setPadding(px(14), px(10), px(14), px(12));
        card.setClipChildren(false);
        card.addView(tableRow(null, t.heads, false, 0x80FFFFFF));
        SharedPreferences p = Profiles.prefs(this);
        View first = null;
        for (final Sports.Standing r : t.rows) {
            final LinearLayout line = tableRow(r, r.cells, Sports.following(p, path, r.teamId), 0xE6FFFFFF);
            line.setPadding(px(8), px(6), px(8), px(6));
            final Drawable rest = line.getBackground();
            line.setFocusable(true);
            line.setOnFocusChangeListener((v, f) -> line.setBackground(f ? Ui.select(line, px(10)) : rest));
            line.setOnClickListener(v -> {
                Sports.Club k = new Sports.Club();
                k.path = path;
                k.id = r.teamId;
                k.name = r.name;
                k.shortName = r.name;
                k.logo = r.logo;
                k.league = leagueName(path);
                LeagueData ld = data.get(path);
                if (ld != null && ld.clubs != null)
                    for (Sports.Club c : ld.clubs) if (c.id.equals(r.teamId)) k = c;
                openTeam(k);
            });
            card.addView(line);
            if (first == null) first = line;
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.topMargin = px(16);
        col.addView(card, cl);
        push(page);
        if (first != null) first.requestFocus();
    }

    // ---- a story -----------------------------------------------------------------------------------------------

    /** A story to read: its picture, the headline large, who wrote it and when, and its words. */
    private void openStory(Sports.Story s, String path) {
        LinearLayout[] colOut = new LinearLayout[1];
        FrameLayout page = pageFrame(colOut, 0xFF1A1B24);
        LinearLayout col = colOut[0];
        col.setPadding(px(64), px(36), px(64), px(48));
        LinearLayout two = new LinearLayout(this);
        two.setClipChildren(false);
        ImageView pic = new ImageView(this);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.setBackgroundColor(0xFF22232D);
        Kit.clip(pic, px(18));
        two.addView(pic, new LinearLayout.LayoutParams(px(420), px(236)));
        IptvStore.picture(s.image, pic, px(420));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(30), 0, 0, 0);
        words.setClipChildren(false);
        if (path != null) {
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            String logo = Sports.pageLogo(path);
            if (!logo.isEmpty()) {
                ImageView im = new ImageView(this);
                im.setScaleType(ImageView.ScaleType.FIT_CENTER);
                logo(im, logo);
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(20), px(20));
                il.setMarginEnd(px(8));
                chip.addView(im, il);
            }
            TextView ln = text(leagueName(path), 13, 0xCCFFFFFF);
            ln.setTypeface(BOLD);
            chip.addView(ln);
            words.addView(chip);
        }
        TextView h = text(s.headline, 28, 0xFFFFFFFF);
        h.setTypeface(COND);
        h.setPadding(0, px(8), 0, 0);
        words.addView(h);
        String meta = (s.video() ? "▶  Video" : "Story") + (s.byline.isEmpty() ? "" : "   ·   " + s.byline)
                + (s.published > 0 ? "   ·   " + Sports.ago(s.published, System.currentTimeMillis()) : "");
        TextView m = text(meta, 13, 0x99FFFFFF);
        m.setPadding(0, px(8), 0, 0);
        words.addView(m);
        two.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(two);
        TextView about = text(s.summary.isEmpty() ? "ESPN gives no more of this story here." : s.summary, 18, 0xE6FFFFFF);
        about.setLineSpacing(0, 1.25f);
        about.setPadding(0, px(26), px(40), 0);
        col.addView(about);
        if (s.video()) {
            TextView v = text("The clip itself plays in the ESPN app.", 13, 0x80FFFFFF);
            v.setPadding(0, px(12), 0, 0);
            col.addView(v);
        }
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        acts.setPadding(0, px(24), 0, 0);
        TextView back = button("Back", this::pop);
        acts.addView(back);
        col.addView(acts);
        push(page);
        back.requestFocus();
    }

    // ---- small looks ----------------------------------------------------------------------------------------

    private static LinearLayout.LayoutParams rowParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (topDp * android.content.res.Resources.getSystem().getDisplayMetrics().density);
        return lp;
    }

    /** Quiet smoked glass at rest; selected, a little light inside it and a bright rim. Never a white fill. */
    private GradientDrawable glass(float radiusDp, boolean lit) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                lit ? new int[]{0x47FFFFFF, 0x2BFFFFFF} : new int[]{0x26FFFFFF, 0x14FFFFFF});
        g.setCornerRadius(px(radiusDp));
        g.setStroke(lit ? Math.max(2, px(1.5f)) : Math.max(1, px(0.75f)), lit ? 0xF2FFFFFF : 0x33FFFFFF);
        return g;
    }

    /**
     * Soft light around a selected card: a few rounded rectangles, each a little larger and fainter, drawn with
     * one paint made once. Its alpha fades it in and out.
     */
    static final class Halo extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float radius, spread;
        private int alpha = 255;
        private static final int RINGS = 5;

        Halo(float radiusPx, float spreadPx) {
            radius = radiusPx;
            spread = spreadPx;
        }

        @Override
        public void draw(Canvas c) {
            if (alpha == 0) return;
            android.graphics.Rect b = getBounds();
            for (int i = RINGS; i >= 1; i--) {
                float out = spread * i / RINGS;
                r.set(b.left + spread - out, b.top + spread - out, b.right - spread + out, b.bottom - spread + out);
                // Each ring adds a little light, so it is brightest at the card's edge and fades outwards.
                paint.setColor(((int) (alpha * 0.07f) << 24) | 0xFFFFFF);
                c.drawRoundRect(r, radius + out, radius + out, paint);
            }
        }

        @Override
        public void setAlpha(int a) {
            if (a != alpha) {
                alpha = a;
                invalidateSelf();
            }
        }

        @Override
        public int getAlpha() {
            return alpha;
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ---- a game's page ---------------------------------------------------------------------------------------

    /** The views of the big scoreboard, kept so each refresh only rewrites words. */
    private final class Board {
        TextView sources;
        TextView status, awayScore, homeScore, awayName, homeName, situation;
        ImageView awayLogo, homeLogo;
        LinearLayout lines;
        TextView watch, track;
    }

    private void openGame(Sports.Game g) {
        if (g == null) return;
        main.removeCallbacks(listTick);
        game = g;
        detail = null;
        topPlay = "";
        playsState = "";
        gamePage = new FrameLayout(this);
        gamePage.setBackgroundColor(BG);
        gamePage.setClipChildren(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(64), px(30), px(64), px(24));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        gamePage.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String ll = Sports.pageLogo(g.path);
        if (!ll.isEmpty()) {
            ImageView im = new ImageView(this);
            im.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo(im, ll);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(22), px(22));
            il.setMarginEnd(px(10));
            head.addView(im, il);
        }
        head.addView(text(g.leagueName, 14, 0xB3FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text(direct && stack.isEmpty() ? "Back" : "Back: all games", 12, 0x99FFFFFF));
        col.addView(head);

        col.addView(scoreboard(g), withTop(new LinearLayout.LayoutParams(-1, -2), 12));

        LinearLayout cols = new LinearLayout(this);
        cols.setClipChildren(false);
        // The play-by-play: rows the selector can walk, newest at the top.
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setBackground(glass(22, false));
        left.setPadding(px(18), px(14), px(10), px(4));
        left.addView(text("Play-by-play", 14, 0xB3FFFFFF));
        ScrollView ps = Kit.glidingList(this);
        ps.setVerticalScrollBarEnabled(false);
        ps.setClipToPadding(false);
        playsList = new LinearLayout(this);
        playsList.setOrientation(LinearLayout.VERTICAL);
        playsList.setPadding(px(4), px(8), px(8), px(16));
        playsList.setClipChildren(false);
        ps.addView(playsList);
        left.addView(ps, new LinearLayout.LayoutParams(-1, 0, 1f));
        cols.addView(left, new LinearLayout.LayoutParams(0, -1, 1.45f));

        ScrollView rs = Kit.scroller(this);
        rs.setVerticalScrollBarEnabled(false);
        statsCol = new LinearLayout(this);
        statsCol.setOrientation(LinearLayout.VERTICAL);
        statsCol.setPadding(px(20), px(14), px(20), px(14));
        rs.addView(statsCol);
        final GradientDrawable statsRest = glass(22, false), statsLit = glass(22, true);
        rs.setBackground(statsRest);
        // Its words stay inside its rounded card while they scroll (they drew over the scoreboard above it).
        rs.setClipChildren(true);
        rs.setClipToPadding(true);
        rs.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        rs.setClipToOutline(true);
        // Focusable when its words are taller than it (see fillStats), so Up and Down reach the rest by remote.
        rs.setFocusable(false);
        rs.setOnFocusChangeListener((v, has) -> v.setBackground(has ? statsLit : statsRest));
        statsScroll = rs;
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 1f);
        rl.setMarginStart(px(16));
        // The row of cards lets a selected card's rim spill (clipChildren off), and the outline clip above is
        // skipped by some drawing paths: a frame that clips holds the stats inside their card whatever draws them.
        FrameLayout statsClip = new FrameLayout(this);
        statsClip.setClipChildren(true);
        statsClip.addView(rs, new FrameLayout.LayoutParams(-1, -1));
        cols.addView(statsClip, rl);
        col.addView(cols, withTop(new LinearLayout.LayoutParams(-1, 0, 1f), 14));

        TextView wait = text(g.race() ? "Timing and results show on ESPN for Formula 1"
                : "pre".equals(g.state) && g.start > 0 ? startsWords(g) : "Reading the game\u2026", 14, 0x99FFFFFF);
        wait.setPadding(px(4), px(10), 0, 0);
        playsList.addView(wait);

        push(gamePage);
        View first = board.watch.getVisibility() == View.VISIBLE ? board.watch
                : board.sources.getVisibility() == View.VISIBLE ? board.sources : board.track;
        first.requestFocus();
        readGame();
    }

    private void closeGame() {
        main.removeCallbacks(gameTick);
        gamePage = null;
        board = null;
        playsList = statsCol = null;
        statsScroll = null;
        pop();
        if (stack.isEmpty()) {
            MatchCard c = game == null ? null : cards.get(game.id);
            View f = getCurrentFocus();
            if (c != null && (f == null || !f.isShown())) c.outer.requestFocus();
        }
        game = null;
        detail = null;
    }

    private static LinearLayout.LayoutParams withTop(LinearLayout.LayoutParams lp, int topDp) {
        lp.topMargin = (int) (topDp * android.content.res.Resources.getSystem().getDisplayMetrics().density);
        return lp;
    }

    /** The big scoreboard: each side's logo, name and score; in the middle the clock and the score by period. */
    private View scoreboard(Sports.Game g) {
        board = new Board();
        // The card: the scores on top, the buttons on a row of their own across the whole card underneath, so a
        // long "Watch on <channel>" never squeezes "Where to watch" or pushes "Track" off the card.
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(26, false));
        card.setPadding(px(30), px(14), px(30), px(16));
        card.setClipChildren(false);
        card.setClipToPadding(false);
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setClipChildren(false);

        board.awayLogo = new ImageView(this);
        board.homeLogo = new ImageView(this);
        board.awayName = text(g.away.name, 16, 0xFFFFFFFF);
        board.homeName = text(g.home.name, 16, 0xFFFFFFFF);
        b.addView(side(board.awayLogo, board.awayName), new LinearLayout.LayoutParams(px(150), -2));
        board.awayScore = text("", 54, 0xFFFFFFFF);
        board.awayScore.setGravity(Gravity.CENTER);
        b.addView(board.awayScore, new LinearLayout.LayoutParams(px(96), -2));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        mid.setClipChildren(false);
        board.status = text("", 14, 0xE6FFFFFF);
        board.status.setGravity(Gravity.CENTER);
        mid.addView(board.status);
        board.situation = text("", 12, 0x99FFFFFF);
        board.situation.setGravity(Gravity.CENTER);
        mid.addView(board.situation);
        board.lines = new LinearLayout(this);
        board.lines.setOrientation(LinearLayout.VERTICAL);
        board.lines.setPadding(0, px(6), 0, px(6));
        mid.addView(board.lines);
        LinearLayout acts = new LinearLayout(this);
        acts.setGravity(Gravity.CENTER);
        acts.setClipChildren(false);
        board.watch = button("Watch", this::watch);
        board.watch.setMaxWidth(px(360));          // a very long channel name ends in "…" rather than crowding the row,
        board.watch.setEllipsize(TextUtils.TruncateAt.END);    // and scrolls to show all of it while selected (button)
        board.watch.setTag(LayoutChecker.MAY_TRUNCATE, Boolean.TRUE);
        board.track = button("Track", this::toggleTrack);
        board.sources = button("Where to watch", this::sourcesPage);
        acts.addView(board.watch);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.setMarginStart(px(10));
        acts.addView(board.sources, sl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.setMarginStart(px(10));
        acts.addView(board.track, tl);
        // Left and Right walk the three buttons in order; nothing else on the page is beside them.
        board.watch.setId(View.generateViewId());
        board.sources.setId(View.generateViewId());
        board.track.setId(View.generateViewId());
        board.watch.setNextFocusRightId(board.sources.getId());
        board.sources.setNextFocusLeftId(board.watch.getId());
        board.sources.setNextFocusRightId(board.track.getId());
        board.track.setNextFocusLeftId(board.sources.getId());
        b.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

        board.homeScore = text("", 54, 0xFFFFFFFF);
        board.homeScore.setGravity(Gravity.CENTER);
        b.addView(board.homeScore, new LinearLayout.LayoutParams(px(96), -2));
        b.addView(side(board.homeLogo, board.homeName), new LinearLayout.LayoutParams(px(150), -2));
        card.addView(b, new LinearLayout.LayoutParams(-1, -2));
        card.addView(acts, withTop(new LinearLayout.LayoutParams(-1, -2), 6));
        fillBoard();
        return card;
    }

    private LinearLayout side(ImageView logo, TextView name) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setGravity(Gravity.CENTER_HORIZONTAL);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        s.addView(logo, new LinearLayout.LayoutParams(px(72), px(72)));
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, px(8), 0, 0);
        s.addView(name, new LinearLayout.LayoutParams(-1, -2));
        return s;
    }

    /** A pill button in IPTV's look: quiet glass, white with dark words while selected. */
    private TextView button(String words, final Runnable press) {
        final TextView t = text(words, 14, 0xFFFFFFFF);
        t.setPadding(px(20), px(8), px(20), px(8));
        t.setSingleLine(true);                    // a button's word never breaks across two lines ("Tra-ck")
        t.setFocusable(true);
        t.setClickable(true);
        final GradientDrawable rest = glass(-1, false);
        rest.setCornerRadius(px(200));
        t.setBackground(rest);
        t.setMarqueeRepeatLimit(-1);
        t.setOnFocusChangeListener((v, f) -> {
            t.setBackground(f ? Ui.select(t, px(200)) : rest);
            // Words cut to fit ("Watch on <a long channel name>…") scroll to show all of themselves while selected.
            if (t.getEllipsize() != null) {
                t.setEllipsize(f ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END);
                t.setSelected(f);
            }
            t.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
        });
        t.setOnClickListener(v -> press.run());
        return t;
    }

    /** The game's state: the summary's when it gave one (its default "pre" is not an answer), else the list's. */
    private String stateOf(Sports.Detail dt) {
        return dt != null && dt.hasState ? dt.state : game == null ? "pre" : game.state;
    }

    /** Writes the scoreboard from the summary when there is one, else from the game as the list had it. */
    private void fillBoard() {
        if (board == null || game == null) return;
        Sports.Detail dt = detail;
        Sports.Team a = dt != null && !dt.away.name.isEmpty() ? dt.away : game.away, h = dt != null && !dt.home.name.isEmpty() ? dt.home : game.home;
        String state = stateOf(dt);
        // Stale is the list's copy (ESPN's board not answering): a summary read just now is answer enough.
        boolean live = "in".equals(state) && !(game.stale && dt == null), scored = live || "post".equals(state);
        board.awayName.setText(game.race() ? game.away.name : a.name);
        board.homeName.setText(game.race() ? game.home.name : h.name);
        board.awayScore.setText(scored && !game.race() ? a.score : "");
        board.homeScore.setText(scored && !game.race() ? h.score : "");
        logo(board.awayLogo, !a.logo.isEmpty() ? a.logo : game.away.logo, game.race() ? "" : a.name);
        logo(board.homeLogo, !h.logo.isEmpty() ? h.logo : game.home.logo, game.race() ? "" : h.name);
        String words = dt != null && !dt.status.isEmpty() ? dt.status : Sports.when(game);
        board.status.setText(live ? "\u25CF  LIVE   \u00B7   " + words : "post".equals(state) ? Sports.finalWords(words) : words);
        board.status.setTextColor(live ? LIVE_RED : 0xE6FFFFFF);
        board.situation.setText(dt == null ? "" : dt.situation);
        board.situation.setVisibility(dt == null || dt.situation.isEmpty() ? View.GONE : View.VISIBLE);
        fillLines(dt, a, h);
        // Watch: only while there is something to watch, and somewhere it is shown.
        String leagueWord = Sports.leagueWord(game.path);
        // Not for one called off (postponed, suspended): there is nothing on to watch.
        boolean watchable = !"post".equals(state) && !"off".equals(state) && (game.channel != null || !game.app.isEmpty() || !leagueWord.isEmpty());
        // The button says what OK will do (Sports.watch): the game's app when it is on this TV, else the
        // provider's league channels.
        board.watch.setText(game.channel != null ? "\u25B6  Watch on " + game.channel.name
                : Sports.appInstalled(this, game) ? "\u25B6  Open " + game.app
                : !leagueWord.isEmpty() ? "\u25B6  Try " + leagueWord + " channels"
                : !game.app.isEmpty() ? "\u25B6  Open " + game.app : "Watch");
        board.watch.setVisibility(watchable ? View.VISIBLE : View.GONE);
        boolean tracking = game.id.equals(Sports.tracked(Profiles.prefs(this)));
        board.track.setText(tracking ? "\u2713  Tracking" : "Track");
        board.track.setVisibility("post".equals(state) || "off".equals(state) ? View.GONE : View.VISIBLE);
        board.sources.setVisibility("post".equals(state) || "off".equals(state) ? View.GONE : View.VISIBLE);
        if (top() == gamePage && (getCurrentFocus() == null || !getCurrentFocus().isShown())) {
            View f = board.watch.getVisibility() == View.VISIBLE ? board.watch
                    : board.sources.getVisibility() == View.VISIBLE ? board.sources
                    : board.track.getVisibility() == View.VISIBLE ? board.track : null;
            if (f != null) f.requestFocus();
            else if (playsList != null && playsList.getChildCount() > 0 && playsList.getChildAt(0).isFocusable()) playsList.getChildAt(0).requestFocus();
        }
    }

    /** The score by period, a small table: a row for each side, a column for each quarter or half. */
    private void fillLines(Sports.Detail dt, Sports.Team a, Sports.Team h) {
        board.lines.removeAllViews();
        if (dt == null || dt.awayLines.isEmpty() || dt.awayLines.size() != dt.homeLines.size()) return;
        int n = Math.min(dt.awayLines.size(), 7);
        board.lines.addView(lineRow("", periodNames(n), 0x80FFFFFF));
        board.lines.addView(lineRow(a.abbr, dt.awayLines.subList(0, n), 0xD9FFFFFF));
        board.lines.addView(lineRow(h.abbr, dt.homeLines.subList(0, n), 0xD9FFFFFF));
    }

    private List<String> periodNames(int n) {
        return periodNames(game.path, n, !game.away.shootout.isEmpty() || !game.home.shootout.isEmpty());
    }

    /**
     * The columns' names: innings by number; hockey's three periods, men's college basketball's two halves, else four
     * quarters, then "OT", "2OT" (a hockey shoot-out "SO"); soccer's halves, extra time's halves ("ET1", "ET2") and a shoot-out last ("PEN").
     * Hockey's 4th column and college basketball's 3rd used to read as numbers, and every soccer column after the
     * 2nd "ET", penalties too.
     */
    static List<String> periodNames(String path, int n, boolean shootout) {
        List<String> out = new ArrayList<>();
        if (path.startsWith("soccer/")) {
            int extra = n - 2 - (shootout ? 1 : 0);              // the columns of extra time
            for (int i = 1; i <= n; i++) {
                if (i <= 2) out.add(i + "H");
                else if (shootout && i == n) out.add("PEN");
                else out.add(extra == 1 ? "ET" : "ET" + (i - 2));
            }
            return out;
        }
        int regular = path.startsWith("baseball/") ? Integer.MAX_VALUE : path.startsWith("hockey/") ? 3
                : path.equals("basketball/mens-college-basketball") ? 2 : 4;
        for (int i = 1; i <= n; i++)
            out.add(i <= regular ? String.valueOf(i) : shootout && i == n && i > regular + 1 ? "SO" : i == regular + 1 ? "OT" : (i - regular) + "OT");
        return out;
    }

    private LinearLayout lineRow(String who, List<String> cells, int color) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView w = text(who, 12, 0x99FFFFFF);
        r.addView(w, new LinearLayout.LayoutParams(px(44), -2));
        for (String c : cells) {
            TextView t = text(c, 12, color);
            t.setGravity(Gravity.CENTER);
            r.addView(t, new LinearLayout.LayoutParams(px(30), -2));
        }
        return r;
    }

    /** Reads the game's summary off the main thread; again every 20 seconds while it is on and its page is open. */
    private void readGame() {
        main.removeCallbacks(gameTick);
        final Sports.Game g = game;
        if (g == null) return;
        if (g.race()) {
            readSession(g);
            return;
        }
        final int mine = ++gameGen;
        Ui.work(() -> {
            final Sports.Detail got = Sports.summary(g.path, Sports.eventId(g));
            main.post(() -> {
                if (mine != gameGen || game != g || gamePage == null) return;
                if (got != null) {
                    detail = got;
                    fillPlays(got);
                    fillStats(got);
                    fillBoard();          // last: if Watch goes (the game is over), the selector moves to the plays
                } else if (detail == null) {
                    playsList.removeAllViews();
                    playsList.addView(text("The play-by-play can't be reached right now", 14, 0x99FFFFFF));
                }
                boolean on = got != null && got.hasState ? got.live() : g.playing() || Sports.aboutToStart(g, System.currentTimeMillis());
                // Before the start a game is read again every minute (it begins while the page is open); on, every 20 s.
                boolean pre = got != null && got.hasState ? "pre".equals(got.state) : "pre".equals(g.state);
                if (resumed) {
                    if (on) main.postDelayed(gameTick, GAME_EVERY);
                    else if (pre && !g.race()) main.postDelayed(gameTick, PRE_EVERY);
                }
            });
        });
    }

    /**
     * A Formula 1 session has no summary: its state and leader come from the weekend's board, read every minute while
     * its page is open, so a session that starts or ends there is shown (the page used to stay as it was opened).
     */
    private void readSession(final Sports.Game g) {
        final int mine = ++gameGen;
        final android.content.Context app = getApplicationContext();
        Ui.work(() -> {
            final Sports.Game now = Sports.session(app, g.id);
            main.post(() -> {
                if (mine != gameGen || game != g || gamePage == null) return;
                if (now != null && now != g) {
                    // Into the page's own copy: its channel and app, found when it opened, stay.
                    g.state = now.state;
                    g.detail = now.detail;
                    g.start = now.start;
                    g.stale = now.stale;
                    g.offWords = now.offWords;
                    g.abandoned = now.abandoned;
                    g.home.name = now.home.name;           // the session, and its leader while it runs
                    if (g.away.name.isEmpty()) {           // opened by its id alone (from Home): the Grand Prix too
                        g.away.name = now.away.name;
                        g.away.logo = now.away.logo;
                        g.leagueName = now.leagueName;
                    }
                }
                fillBoard();
                if (resumed && !g.done() && !"off".equals(g.state)) main.postDelayed(gameTick, PRE_EVERY);
            });
        });
    }

    private void fillPlays(Sports.Detail dt) {
        if (playsList == null) return;
        // "" (no plays yet) is a state of its own: the first answer always replaces "Reading the game…".
        String state = stateOf(dt);
        String top = dt.plays.isEmpty() ? "none|" + state : dt.plays.get(0).id + dt.plays.get(0).text;
        if (top.equals(topPlay) && playsList.getChildCount() > 0) return;      // nothing new since the last read
        // An answer without the commentary (ESPN leaves it out now and then) while nothing changed: the plays shown
        // stay, rather than the list going to "No plays yet" until the next read brings them back.
        boolean showing = !topPlay.isEmpty() && !topPlay.startsWith("none|");
        if (dt.plays.isEmpty() && showing && state.equals(playsState) && playsList.getChildCount() > 0) return;
        playsState = state;
        boolean fresh = !topPlay.isEmpty() && !topPlay.startsWith("none|");
        topPlay = top;
        // Which play the selector was on (by its own key, not its place: a new play pushes the rest down a row).
        int at = -1;
        Object keep = null;
        View f = getCurrentFocus();
        for (int i = 0; f != null && i < playsList.getChildCount(); i++) if (playsList.getChildAt(i) == f) {
            at = i;
            keep = f.getTag();
        }
        playsList.removeAllViews();
        if (dt.plays.isEmpty()) {
            TextView t = text("in".equals(state) ? "No plays yet: they appear here as they happen"
                    : "pre".equals(state) ? startsWords(game) : "No play-by-play for this game", 14, 0x99FFFFFF);
            t.setPadding(px(4), px(10), 0, 0);
            playsList.addView(t);
            return;
        }
        for (Sports.Play p : dt.plays) playsList.addView(playRow(p));
        if (fresh) {
            View first = playsList.getChildAt(0);
            first.setAlpha(0f);
            first.setTranslationY(-px(10));
            first.animate().alpha(1f).translationY(0f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
        }
        if (at >= 0) {
            View back = null;
            for (int i = 0; keep != null && i < playsList.getChildCount(); i++) if (keep.equals(playsList.getChildAt(i).getTag())) back = playsList.getChildAt(i);
            if (back == null) back = playsList.getChildAt(Math.min(at, playsList.getChildCount() - 1));
            back.requestFocus();
        }
    }

    /** Before the start: "Starts Tue 2:30 PM · plays appear here when it begins". */
    private static String startsWords(Sports.Game g) {
        String when = g == null || g.start <= 0 ? "" : Sports.when(g);
        return (when.isEmpty() ? "Not started yet" : "Starts " + when) + "  ·  plays appear here when it begins";
    }

    /** One play: when, who, what; a scoring play stands out with its score. */
    private View playRow(Sports.Play p) {
        final LinearLayout r = new LinearLayout(this);
        r.setPadding(px(10), px(7), px(10), px(7));
        r.setFocusable(true);
        r.setTag(p.id.isEmpty() ? p.time + "|" + p.text : p.id);        // what a refresh finds it again by
        final Drawable rest = p.scoring ? soft(0x24FFFFFF) : null;
        r.setBackground(rest);
        TextView time = text(p.time, 12, 0x99FFFFFF);
        time.setSingleLine(true);
        r.addView(time, new LinearLayout.LayoutParams(px(70), -2));
        TextView team = text(p.team, 12, p.scoring ? 0xFFFFFFFF : 0xB3FFFFFF);
        team.setSingleLine(true);
        team.setEllipsize(TextUtils.TruncateAt.END);
        if (p.scoring) team.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(team, new LinearLayout.LayoutParams(px(46), -2));
        TextView what = text(p.text, 14, p.scoring ? 0xFFFFFFFF : 0xD9FFFFFF);
        what.setMaxLines(3);
        what.setEllipsize(TextUtils.TruncateAt.END);
        if (p.scoring) what.setTypeface(Typeface.DEFAULT_BOLD);
        r.addView(what, new LinearLayout.LayoutParams(0, -2, 1f));
        if (p.scoring && !p.score.isEmpty()) {
            TextView s = text(p.score, 12, 0xFFFFFFFF);
            s.setPadding(px(12), 0, 0, 0);
            r.addView(s);
        }
        r.setOnFocusChangeListener((v, f) -> r.setBackground(f ? Ui.select(r, px(12)) : rest));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(3);
        r.setLayoutParams(lp);
        return r;
    }

    private GradientDrawable soft(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(px(12));
        return g;
    }

    /** The team stats as bars (the away side's share from the left), then each side's leaders. */
    private void fillStats(Sports.Detail dt) {
        if (statsCol == null) return;
        statsCol.removeAllViews();
        if (!dt.stats.isEmpty()) {
            LinearLayout who = new LinearLayout(this);
            TextView a = text(dt.away.abbr, 12, 0xFFFFFFFF), h = text(dt.home.abbr, 12, 0x99FFFFFF);
            who.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView mid = text("Team stats", 14, 0xB3FFFFFF);
            mid.setGravity(Gravity.CENTER);
            who.addView(mid);
            h.setGravity(Gravity.END);
            who.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));
            statsCol.addView(who);
        }
        for (String[] s : dt.stats) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, px(10), 0, 0);
            // The two figures and the label between them stand on one baseline (the row aligns by it), the
            // figures in even-width digits so the columns line up from row to row.
            LinearLayout words = new LinearLayout(this);
            words.setBaselineAligned(true);
            TextView av = text(s[1], 14, 0xFFFFFFFF);
            av.setFontFeatureSettings("tnum");
            av.setSingleLine(true);
            words.addView(av, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView label = text(s[0], 12, 0x99FFFFFF);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(label);
            TextView hv = text(s[2], 14, 0xFFFFFFFF);
            hv.setFontFeatureSettings("tnum");
            hv.setSingleLine(true);
            hv.setGravity(Gravity.END);
            words.addView(hv, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(words);
            StatBar bar = new StatBar(this, Sports.statShare(s[1], s[2]), px(3));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(6));
            bl.topMargin = px(5);
            row.addView(bar, bl);
            statsCol.addView(row);
        }
        if (!dt.leaders.isEmpty()) {
            TextView t = text("Leaders", 14, 0xB3FFFFFF);
            t.setPadding(0, px(dt.stats.isEmpty() ? 0 : 18), 0, px(4));
            statsCol.addView(t);
            // Each side's leaders under its name: "Goals   O. McBurnie   5", one line each.
            String side = null;
            for (String[] l : dt.leaders) {
                if (!l[3].equals(side)) {
                    side = l[3];
                    if (!side.isEmpty()) {
                        TextView who = text(side, 11, 0x80FFFFFF);
                        who.setTypeface(BOLD);
                        who.setPadding(0, px(8), 0, 0);
                        statsCol.addView(who);
                    }
                }
                LinearLayout row = new LinearLayout(this);
                row.setBaselineAligned(true);
                row.setPadding(0, px(4), 0, 0);
                TextView what = text(l[0], 12, 0x99FFFFFF);
                what.setSingleLine(true);
                what.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(what, new LinearLayout.LayoutParams(px(96), -2));
                TextView name = text(l[1], 12, 0xE6FFFFFF);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView v = text(l[2], 14, 0xFFFFFFFF);
                v.setSingleLine(true);
                v.setFontFeatureSettings("tnum");
                v.setPadding(px(8), 0, 0, 0);
                row.addView(v);
                statsCol.addView(row);
            }
        }
        if (dt.stats.isEmpty() && dt.leaders.isEmpty()) statsCol.addView(text("Team stats show once the game is under way", 12, 0x99FFFFFF));
        final ScrollView sc = statsScroll;
        if (sc != null) sc.post(() -> {
            if (statsCol == null) return;
            boolean tall = statsCol.getHeight() > sc.getHeight();
            if (sc.isFocusable() != tall) sc.setFocusable(tall);
        });
    }

    /** One stat's bar: the away side's share bright from the left, the home side's quieter from the right. */
    static final class StatBar extends View {
        private final Paint away = new Paint(Paint.ANTI_ALIAS_FLAG), home = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float share, radius;

        StatBar(android.content.Context c, float share, float radius) {
            super(c);
            this.share = share;
            this.radius = radius;
            away.setColor(0xF2FFFFFF);
            home.setColor(0x59FFFFFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), gap = h, split = Math.max(h, Math.min(w - h, w * share));
            r.set(0, 0, split - gap / 2f, h);
            c.drawRoundRect(r, radius, radius, away);
            r.set(split + gap / 2f, 0, w, h);
            c.drawRoundRect(r, radius, radius, home);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        findFromAdb(i);
    }

    /** From a computer: `--es find ESPN` logs the live channel names with that word (names only), to put matching right. */
    private void findFromAdb(Intent i) {
        final String find = Kit.fromAdb(i, HOOKS) ? i.getStringExtra("find") : null;
        if (find == null || find.isEmpty()) return;
        final android.content.Context app = getApplicationContext();
        Ui.work(() -> {
            try {
                List<Xtream.Item> got = IptvDb.get(app).search(find, Xtream.LIVE, 400);
                android.util.Log.i("Sports", "find '" + find + "': " + got.size() + " channels");
                for (Xtream.Item x : got) android.util.Log.i("Sports", "  " + Sports.bare(x.name) + "  <=  " + x.name);
            } catch (Exception e) {
                android.util.Log.i("Sports", "find failed: " + e.getClass().getSimpleName());
            }
        });
    }

    /**
     * Where to watch this game, as a page of its own, the way a film's page lists its versions: first the channel
     * found for the game and each copy of it, then the provider's other channels for the league, then the app it
     * is on. OK on a channel plays it, with every other one behind it in the player (Up and Down there, OK for
     * the list), so a poor or dead source is one press from the next. Back returns to the game.
     */
    private void sourcesPage() {
        final Sports.Game g = game;
        if (g == null) return;
        final FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(64), px(30), px(64), px(24));
        page.addView(col, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Where to watch   \u00B7   " + (g.race() ? g.away.name : g.away.name + " at " + g.home.name), 20, 0xFFFFFFFF);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text("OK: watch   \u00B7   Back: the game", 12, 0x99FFFFFF));
        col.addView(head);
        if (!g.on.isEmpty()) {
            TextView on = text("Listed on " + TextUtils.join(", ", g.on), 13, 0x99FFFFFF);
            on.setSingleLine(true);
            on.setEllipsize(TextUtils.TruncateAt.END);
            on.setPadding(0, px(6), 0, 0);
            col.addView(on);
        }
        final android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(6), px(14), px(6), px(40));
        body.setClipChildren(false);
        body.setClipToPadding(false);
        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        final TextView wait = text("Looking through your channels\u2026", 14, 0xB3FFFFFF);
        body.addView(wait);
        // Always something to select, while it looks and when it finds nothing: the way back to the game.
        final View back = sourceRow("\u2190  Back to the game", this::onBackPressed);
        push(page);
        body.addView(back);
        back.requestFocus();
        final android.content.Context app = getApplicationContext();
        Ui.work(() -> {
            final List<Object[]> found = Sports.sources(app, g);
            final boolean hasApp = !g.app.isEmpty(), appHere = hasApp && Sports.appInstalled(app, g);
            main.post(() -> {
                // Left meanwhile (Back while it looked): the page may still be sliding out, attached, and must not
                // take the selector from the page come back to.
                if (isFinishing() || isDestroyed() || !page.isAttachedToWindow() || !stack.contains(page)) return;
                body.removeAllViews();
                final View hadFocus = getCurrentFocus();
                final List<Xtream.Item> all = new ArrayList<>();
                for (Object[] o : found) all.add((Xtream.Item) o[1]);
                View first = null;
                String heading = "";
                for (int i = 0; i < found.size(); i++) {
                    final int at = i;
                    String h = (String) found.get(i)[0];
                    if (!h.equals(heading)) {
                        heading = h;
                        body.addView(sourceHeading(h.equals("This game") ? "THIS GAME, ON YOUR CHANNELS" : h.toUpperCase(java.util.Locale.US)
                                + (g.channel == null ? "   \u00B7   the game is usually on one of these" : "   \u00B7   other places to look")));
                    }
                    Xtream.Item x = (Xtream.Item) found.get(i)[1];
                    View row = sourceRow("\u25B6  " + x.name, () -> {
                        List<IptvPlayer.Entry> queue = new ArrayList<>();
                        for (Xtream.Item each : all) queue.add(IptvPlayer.Entry.live(this, each));
                        IptvPlayer.start(this, queue, at, all.size() > 1 ? "Up/Down: other sources   \u00B7   OK: the list" : null);
                    });
                    body.addView(row);
                    if (first == null) first = row;
                }
                if (hasApp) {
                    body.addView(sourceHeading("APPS"));
                    if (appHere) {
                        View row = sourceRow("Open " + g.app, () -> {
                            if (!Sports.openApp(this, g)) notice("Could not open " + g.app);
                        });
                        body.addView(row);
                        if (first == null) first = row;
                    } else {
                        TextView none = text("On " + g.app + ": that app is not on this TV", 14, 0x99FFFFFF);
                        none.setPadding(px(20), px(8), 0, 0);
                        body.addView(none);
                    }
                }
                if (found.isEmpty() && !appHere) {
                    TextView none = text(g.on.isEmpty() ? "No TV listing for this game yet, and none of your channels names it."
                            : "None of your channels shows this game.", 15, 0xD9FFFFFF);
                    none.setPadding(px(20), px(10), 0, 0);
                    body.addView(none, 0);
                }
                body.addView(back);
                if (first != null) first.requestFocus();
                else if (hadFocus == null || !hadFocus.isShown()) back.requestFocus();
                else back.requestFocus();
            });
        });
    }

    private TextView sourceHeading(String words) {
        TextView t = text(words, 11, 0x99FFFFFF);
        t.setLetterSpacing(0.12f);
        t.setPadding(px(20), px(18), 0, px(8));
        return t;
    }

    /** One place to watch: a pill the width of its words, on a line of its own. */
    private View sourceRow(String words, Runnable press) {
        TextView b = button(words, press);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        b.setMaxWidth(px(760));
        b.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setPadding(px(6), px(4), 0, px(4));
        line.addView(b);
        return line;
    }

    private void watch() {
        watchGame(game);
    }

    /** Plays the IPTV channel showing the game, else opens the app showing it, else says where it is on. */
    private void watchGame(Sports.Game g) {
        Sports.watch(this, g, this::notice);
    }

    private void toggleTrack() {
        Sports.Game g = game;
        if (g == null) return;
        SharedPreferences p = Profiles.prefs(this);
        boolean tracking = g.id.equals(Sports.tracked(p));
        Sports.track(p, tracking ? null : g);
        notice(tracking ? "No longer tracking" : "Tracking " + g.away.name + " at " + g.home.name + ": it is at the top of Home");
        fillBoard();
    }

    /** A short line in glass at the foot of the screen, gone after a few seconds. */
    private void notice(String words) {
        if (noticeView != null) root.removeView(noticeView);
        final TextView t = text(words, 14, 0xFFFFFFFF);
        t.setPadding(px(22), px(10), px(22), px(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xE62A2B33);
        g.setCornerRadius(px(200));
        t.setBackground(g);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = px(40);              // above the TV's safe edge (27 dp) with room to spare
        root.addView(t, lp);
        noticeView = t;
        t.setAlpha(0f);
        t.animate().alpha(1f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
        main.postDelayed(() -> t.animate().alpha(0f).setDuration(Ui.REVEAL_MS).withEndAction(() -> root.removeView(t)).start(), 3500);
    }


    // ---- logos -----------------------------------------------------------------------------------------------

    /** Crests and league logos at 128 px, the megabyte or two a page of them takes. */
    private static final LruCache<String, Bitmap> LOGOS = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };
    /** Views waiting for a logo being fetched, by its address (main thread only). */
    private final Map<String, List<ImageView>> waiting = new HashMap<>();

    /**
     * A crest or league logo into `v`: from memory, else from the stick, else fetched; a view reused meanwhile is
     * left alone. League logos come this way too: the channel badges' loader turns away a logo of one flat colour
     * (it takes it for a broken picture), and the Premier League's and La Liga's are such logos.
     */
    private void logo(final ImageView v, final String url) {
        logo(v, url, "");
    }

    /** Logos that could not be read, when (main thread only): not asked for again for ten minutes. */
    private static final Map<String, Long> LOGO_FAILED = new HashMap<>();
    private static final long LOGO_RETRY_MS = 10 * 60_000L;

    /**
     * As above for a team's crest: with its `name`, a crest that is missing or cannot be read shows the team's
     * initials in a circle (and an unreadable one is not fetched again for ten minutes).
     */
    private void logo(final ImageView v, final String url, final String name) {
        v.setTag(R.id.icon, url);
        v.setTag(R.id.still_id, name);
        if (url == null || url.isEmpty()) {
            v.setImageDrawable(name.isEmpty() ? null : new Initials(name));
            return;
        }
        Bitmap b = LOGOS.get(url);
        if (b != null) {
            v.setImageBitmap(b);
            return;
        }
        Long bad = LOGO_FAILED.get(url);
        if (bad != null && System.currentTimeMillis() - bad < LOGO_RETRY_MS) {
            v.setImageDrawable(name.isEmpty() ? null : new Initials(name));
            return;
        }
        v.setImageDrawable(null);
        List<ImageView> w = waiting.get(url);
        if (w != null) {
            w.add(v);
            return;
        }
        w = new ArrayList<>();
        w.add(v);
        waiting.put(url, w);
        final java.io.File dir = new java.io.File(getCacheDir(), "sport_logos");
        Ui.work(() -> {
            final Bitmap got = logoFile(dir, url);
            main.post(() -> {
                List<ImageView> all = waiting.remove(url);
                if (all == null) return;
                if (got == null) {
                    LOGO_FAILED.put(url, System.currentTimeMillis());
                    for (ImageView iv : all) {
                        Object nm = iv.getTag(R.id.still_id);
                        if (url.equals(iv.getTag(R.id.icon)) && nm instanceof String && !((String) nm).isEmpty())
                            iv.setImageDrawable(new Initials((String) nm));
                    }
                    return;
                }
                LOGO_FAILED.remove(url);
                LOGOS.put(url, got);
                for (ImageView iv : all) if (url.equals(iv.getTag(R.id.icon))) iv.setImageBitmap(got);
            });
        });
    }

    /** A crest that is not to be had: the team's initials in a quiet circle. Paints are made once, none while drawing. */
    static final class Initials extends Drawable {
        private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String letters;

        Initials(String name) {
            circle.setColor(0x40FFFFFF);
            ink.setColor(0xF2FFFFFF);
            ink.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ink.setTextAlign(Paint.Align.CENTER);
            String[] words = name.trim().split("\\s+");
            String s = words[0].isEmpty() ? "" : words[0].substring(0, 1);
            if (words.length > 1) s += words[1].substring(0, 1);
            else if (words[0].length() > 1) s += words[0].substring(1, 2);
            letters = s.toUpperCase(Locale.US);
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            ink.setTextSize(Math.min(b.width(), b.height()) * 0.36f);
        }

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float r = Math.min(b.width(), b.height()) / 2f * 0.92f;
            c.drawCircle(b.exactCenterX(), b.exactCenterY(), r, circle);
            c.drawText(letters, b.exactCenterX(), b.exactCenterY() - (ink.ascent() + ink.descent()) / 2f, ink);
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Off the main thread: the logo kept on the stick, or fetched, made LOGO_PX and kept. Null if none. */
    static Bitmap logoFile(java.io.File dir, String url) {
        java.io.File f = new java.io.File(dir, Integer.toHexString(url.hashCode()) + "_" + LOGO_PX + ".png");
        if (f.exists() && f.length() > 0) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
        }
        try {
            java.net.HttpURLConnection h = Kit.openPicture(url, 6000, 10000, null, null, true);
            byte[] all;
            try (java.io.InputStream in = h.getInputStream()) {
                all = Kit.readAll(in, 2_000_000);
            } finally {
                h.disconnect();
            }
            Bitmap b = decodeSmall(all, LOGO_PX);
            if (b == null) return null;
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                b.compress(Bitmap.CompressFormat.PNG, 100, o);
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decodes a picture no larger than needed (a 500 px logo is read at a quarter), then fits it in `size`. */
    static Bitmap decodeSmall(byte[] data, int size) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        o.inSampleSize = sampleFor(o.outWidth, o.outHeight, size);
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (b == null) return null;
        float s = Math.min(1f, Math.min((float) size / b.getWidth(), (float) size / b.getHeight()));
        if (s < 1f) {
            Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)), Math.max(1, Math.round(b.getHeight() * s)), true);
            if (small != b) b.recycle();
            b = small;
        }
        return b;
    }

    /** The largest power of two that still leaves the picture at least `size` on its longer side. */
    static int sampleFor(int w, int h, int size) {
        int sample = 1;
        while (Math.max(w, h) / (sample * 2) >= size) sample *= 2;
        return sample;
    }

    // ---- small pieces ----------------------------------------------------------------------------------------

    private int px(float dp) {
        return (int) (dp * d);
    }

    private TextView text(String s, int sp, int color) {
        return Kit.text(this, s, sp, color);
    }

    private static double number(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
