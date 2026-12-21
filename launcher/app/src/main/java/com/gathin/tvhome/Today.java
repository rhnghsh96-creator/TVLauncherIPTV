package com.gathin.tvhome;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.text.Html;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Today page: a full-screen page that lives off the left edge of the home screen. Left from the first app
 * slides it in; Right or Back slides it out. It can be switched off in the Control Center.
 *
 * It is for a glance, not for reading: an hourly weather strip, then the news grouped by country, each country
 * a set of topic blocks with three headlines. Text only (plus each outlet's small logo), nothing to click.
 * Up and Down scroll, Play/Pause refreshes, OK or Menu opens Customize.
 *
 * Headlines come from each outlet's public RSS feed (titles only). They are fetched in the background, at most
 * once an hour while the home screen is in use, and kept, so the page opens instantly from what it has.
 */
final class Today {

    private static final String TAG = "Today";
    private static final long MAX_AGE_MS = 60 * 60_000;
    private static final int PER_BLOCK = 3;
    /** Headlines kept from each feed: three show in its block, the rest on its own page. */
    private static final int PER_FEED = 24;

    static final String[] COUNTRIES = {"United States", "India", "United Kingdom", "Canada", "Australia"};
    static final String[] COUNTRY_IDS = {"us", "in", "uk", "ca", "au"};
    static final String[] TOPICS = {"Top stories", "World", "Business and markets", "Technology", "Sports",
            "Entertainment", "Science"};
    /** One colour per topic, from the system palette. */
    private static final int[] TOPIC_COLORS = {Ui.RED, Ui.BLUE, Ui.GREEN, Ui.INDIGO, Ui.ORANGE, Ui.PINK, Ui.TEAL};
    static final String[] TOPIC_IDS = {"top", "world", "business", "tech", "sports", "entertainment", "science"};

    /** The three papers, side by side in their own section of the Daily Brief (a topic switch: "The papers"). */
    static final String[][] PAPERS = {
            {"The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml", "nytimes.com"},
            {"The Wall Street Journal", "https://feeds.content.dowjones.io/public/rss/RSSUSnews", "wsj.com"},
            {"Financial Times", "https://www.ft.com/news-feed?format=rss", "ft.com"}};

    /** SOURCES[country][topic] = choices, each {outlet name, feed address, site (for its logo)}. First is default. */
    static final String[][][][] SOURCES = {
            {   // United States
                    {{"NPR", "https://feeds.npr.org/1001/rss.xml", "npr.org"}, {"BBC News", "https://feeds.bbci.co.uk/news/rss.xml", "bbc.com"},
                            {"The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml", "nytimes.com"},
                            {"Financial Times", "https://www.ft.com/news-feed?format=rss", "ft.com"}},
                    {{"BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml", "bbc.com"},
                            {"NYT World", "https://rss.nytimes.com/services/xml/rss/nyt/World.xml", "nytimes.com"},
                            {"WSJ World", "https://feeds.content.dowjones.io/public/rss/RSSWorldNews", "wsj.com"},
                            {"FT World", "https://www.ft.com/world?format=rss", "ft.com"}},
                    {{"CNBC", "https://www.cnbc.com/id/10001147/device/rss/rss.html", "cnbc.com"},
                            {"CNBC Markets", "https://www.cnbc.com/id/20409666/device/rss/rss.html", "cnbc.com"},
                            {"WSJ Markets", "https://feeds.content.dowjones.io/public/rss/RSSMarketsMain", "wsj.com"},
                            {"FT Markets", "https://www.ft.com/markets?format=rss", "ft.com"},
                            {"NYT Business", "https://rss.nytimes.com/services/xml/rss/nyt/Business.xml", "nytimes.com"}},
                    {{"The Verge", "https://www.theverge.com/rss/index.xml", "theverge.com"},
                            {"Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "arstechnica.com"},
                            {"NYT Technology", "https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml", "nytimes.com"},
                            {"WSJ Tech", "https://feeds.content.dowjones.io/public/rss/RSSWSJD", "wsj.com"},
                            {"FT Technology", "https://www.ft.com/technology?format=rss", "ft.com"}},
                    {{"ESPN", "https://www.espn.com/espn/rss/news", "espn.com"}},
                    {{"Variety", "https://variety.com/feed/", "variety.com"}},
                    {{"NPR Science", "https://feeds.npr.org/1007/rss.xml", "npr.org"},
                            {"ScienceDaily", "https://www.sciencedaily.com/rss/top/science.xml", "sciencedaily.com"}}},
            {   // India
                    {{"The Hindu", "https://www.thehindu.com/news/national/feeder/default.rss", "thehindu.com"},
                            {"Times of India", "https://timesofindia.indiatimes.com/rssfeedstopstories.cms", "timesofindia.indiatimes.com"},
                            {"NDTV", "https://feeds.feedburner.com/ndtvnews-top-stories", "ndtv.com"}},
                    {{"The Hindu", "https://www.thehindu.com/news/international/feeder/default.rss", "thehindu.com"}},
                    {{"Economic Times Markets", "https://economictimes.indiatimes.com/markets/rssfeeds/1977021501.cms", "economictimes.indiatimes.com"},
                            {"Economic Times", "https://economictimes.indiatimes.com/rssfeedstopstories.cms", "economictimes.indiatimes.com"}},
                    {{"Gadgets 360", "https://feeds.feedburner.com/gadgets360-latest", "gadgets360.com"}},
                    {{"ESPNcricinfo", "https://www.espncricinfo.com/rss/content/story/feeds/0.xml", "espncricinfo.com"},
                            {"The Hindu", "https://www.thehindu.com/sport/feeder/default.rss", "thehindu.com"}},
                    {{"Times of India", "https://timesofindia.indiatimes.com/rssfeeds/1081479906.cms", "timesofindia.indiatimes.com"}},
                    {{"The Hindu", "https://www.thehindu.com/sci-tech/science/feeder/default.rss", "thehindu.com"}}},
            {   // United Kingdom
                    {{"BBC News", "https://feeds.bbci.co.uk/news/uk/rss.xml", "bbc.co.uk"}},
                    {{"BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml", "bbc.co.uk"}},
                    {{"BBC Business", "https://feeds.bbci.co.uk/news/business/rss.xml", "bbc.co.uk"}},
                    {{"BBC Technology", "https://feeds.bbci.co.uk/news/technology/rss.xml", "bbc.co.uk"}},
                    {{"BBC Sport", "https://feeds.bbci.co.uk/sport/rss.xml", "bbc.co.uk"}},
                    {{"BBC Entertainment", "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml", "bbc.co.uk"}},
                    {{"BBC Science", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", "bbc.co.uk"}}},
            {   // Canada
                    {{"CBC News", "https://www.cbc.ca/webfeed/rss/rss-topstories", "cbc.ca"}},
                    {{"CBC World", "https://www.cbc.ca/webfeed/rss/rss-world", "cbc.ca"}},
                    {{"CBC Business", "https://www.cbc.ca/webfeed/rss/rss-business", "cbc.ca"}},
                    {{"CBC Technology", "https://www.cbc.ca/webfeed/rss/rss-technology", "cbc.ca"}},
                    {{"CBC Sports", "https://www.cbc.ca/webfeed/rss/rss-sports", "cbc.ca"}},
                    {{"CBC Arts", "https://www.cbc.ca/webfeed/rss/rss-arts", "cbc.ca"}},
                    {}},
            {   // Australia
                    {{"ABC News", "https://www.abc.net.au/news/feed/51120/rss.xml", "abc.net.au"}},
                    {},
                    {{"ABC Business", "https://www.abc.net.au/news/feed/51892/rss.xml", "abc.net.au"}},
                    {{"ABC Technology", "https://www.abc.net.au/news/feed/2408/rss.xml", "abc.net.au"}},
                    {{"ABC Sport", "https://www.abc.net.au/news/feed/45924/rss.xml", "abc.net.au"}},
                    {{"ABC Arts", "https://www.abc.net.au/news/feed/472/rss.xml", "abc.net.au"}},
                    {}},
    };

    private static final class Headline {
        final String title, image;   // image: the story's picture address, or ""
        final long when;      // 0 when the feed gave no readable date

        Headline(String title, long when, String image) {
            this.title = title;
            this.when = when;
            this.image = image == null ? "" : image;
        }
    }

    /**
     * One part of the main page while it is put together: its section-bar names ({words, heading}) and the
     * sections that draw it. The parts are joined in the order the page shows them (see renderMain).
     */
    static final class Part {
        final List<String[]> jumps = new ArrayList<>();
        final List<Runnable> sections = new ArrayList<>();

        /** A section with a heading the section bar goes to. */
        void add(String words, String head, Runnable draw) {
            jumps.add(new String[]{words, head});
            sections.add(draw);
        }

        /** More of the section above (no name in the bar of its own). */
        void add(Runnable draw) {
            sections.add(draw);
        }
    }

    /** Headlines by feed address. Loaded from disk at start, refreshed in the background, shown from here. */
    private static final Map<String, List<Headline>> cache = new HashMap<>();
    private static final Map<String, Bitmap> logos = new java.util.concurrent.ConcurrentHashMap<>();
    private static long fetchedAt;
    private static boolean fetching, restored;

    private final MainActivity a;
    private final float d;
    private View page;
    /** A title's page: its wide picture behind the page, and the page's own header (hidden there). */
    private FrameLayout stage;
    private Art stagePoster, stageWide;
    private View stageDim, topBar;
    private String stageFor = "";
    /** The IPTV copies of the title on its page, looked up once per title. */
    private String mineFor = "";
    private List<Xtream.Item> mineList = new ArrayList<>();
    private ScrollView scroll;
    private LinearLayout body;
    /** Between the top bar and the scrolling pictures: a See all page's heading, kind buttons and details line. */
    private LinearLayout pinned;
    /** Where the next grid's details line goes; null = in the page, just above its pictures. */
    private LinearLayout aboutHome;
    /** Set when a trailer is opened, so the page is still here on the way back. Cleared when it is seen again. */
    boolean stayOpen;
    private TextView status;
    /** The list whose "See all" page is showing ({country, index in Charts.CATS}), or null. */
    private int[] detail;
    /** Its long list once fetched (FAILED when some fetches failed: see listWait). */
    private List<String[]> detailList;
    /**
     * A list that could not be fetched (no network, the catalogue down). Its own object, never equal to an empty
     * list: "nothing here" and "could not ask" read differently, and only the second is worth asking again.
     */
    private static final List<String[]> FAILED = java.util.Collections.unmodifiableList(new ArrayList<String[]>());
    /** How each fetched list page (by its `detail`) is fetched again, for OK on its "Couldn't reach" line. */
    private final Map<int[], Runnable> refetch = new java.util.WeakHashMap<>();
    /** Counts the steps of the walk (a page opened, Back): a late answer asked for on an older page is dropped. */
    private int walkGen;
    /** A longer list of headlines being shown: {heading, colour, rows of {Headline, outlet name}}; or null. */
    private Object[] newsOpen;
    /** Counts renders, so sections still queued from an older render know to stop. */
    private int renderGen;
    /** The title whose page is showing (a list item), or null; and its details once fetched. */
    private String[] open;
    private Charts.Info info;
    private boolean infoFailed;
    /** {focus index, scroll} of each page underneath the one showing, to return to on Back. */
    /** The pages under the one showing, oldest first: each is everything needed to show it again (see push). */
    private final List<Object[]> backs = new ArrayList<>();
    /** What Menu does on a selected thing, where it does something of its own (else Menu opens Customize). */
    private final java.util.Map<View, Runnable> menuOn = new java.util.WeakHashMap<>();
    /**
     * Titles the viewer marked (watchlist, like, dislike, watched) since Encore was opened: they keep their places
     * in every list, dimmed when the mark would take them out of it, until Encore is opened afresh. A mark used to
     * redraw the page: a title just liked then also sat in the Liked row higher up and the selector went there, and
     * one marked watched vanished from under the selector.
     */
    private final java.util.Set<String> markedHere = new java.util.HashSet<>();
    /** What each of the viewer's own lists showed when last drawn (by its key), for markedHere. */
    private final java.util.Map<String, List<String[]>> ownShown = new java.util.HashMap<>();
    /** How each title's picture or line on the page shows its marks again in place (see remark). */
    private final java.util.Map<View, Runnable> remarks = new java.util.WeakHashMap<>();
    /** Set for the next render: where to put focus and scroll ({-1, 0} for a page just opened). */
    private int[] place;
    /** While set, list rows are built without rank numbers (the viewer's own lists). */
    private boolean plain;
    /** True while rendering a page that has just opened (nothing to restore), so it may be built in steps. */
    private boolean fresh;
    /** The film and series rows, in page order: the things that can take focus. */
    private final List<View> items = new ArrayList<>();
    /** What a page just drawn wants selected when nothing is to be found again (set by the YOURS pages), or null. */
    private View firstFocus;

    Today(MainActivity activity) {
        a = activity;
        d = activity.density;
        // Where Encore's series and connections are kept (files of their own, not the settings): known before the
        // home screen first asks for its lists.
        Connections.Kept.at(activity.getCacheDir());
    }

    /** Said where a list is missing and nothing is on its way. Play/Pause asks again (reload). */
    private static final String COULD_NOT = "Could not load. Press Play/Pause to try again";

    boolean isOpen() {
        return page != null;
    }

    /**
     * While the sheet is up over this page, none of its cards can take the selector. When it goes, the selector
     * comes back to what was selected under it (it used to land on the first title, or on nothing). Called by the
     * sheet before it is removed, so the selector has somewhere to go.
     */
    void setFocusBlocked(boolean blocked) {
        if (blocked) remember();
        if (page instanceof ViewGroup) ((ViewGroup) page).setDescendantFocusability(
                blocked ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (!blocked) giveBack(true);
    }

    /** What was selected when a sheet or the search went over this page: the view, and how to find it again. */
    private View before;
    private List<String> beforeKeys;
    private int beforeAt;
    private String beforeKey;
    /** Which page it was on ({open, detail, newsOpen}): on another page it is not looked for. */
    private Object[] beforeWhere;

    private void remember() {
        View f = page == null ? null : page.findFocus();
        if (f == null) return;
        before = f;
        beforeKeys = keysOf(items);
        beforeAt = items.indexOf(f);
        beforeKey = keyOf(f);
        beforeWhere = new Object[]{open, detail, newsOpen};
    }

    /**
     * The sheet or the search has gone: the selector goes back to what was selected under it. When the page was
     * drawn again meanwhile, the same thing is found on the new page (`redrawn`); for the search it is not, since a
     * page drawn then is one the search opened (a title), which placed the selector itself.
     */
    private void giveBack(boolean redrawn) {
        View b = before;
        before = null;
        if (page == null || b == null) return;
        if (inPage(b) && b.isShown()) {
            b.requestFocus();
            return;
        }
        if (!redrawn || items.isEmpty() || beforeWhere[0] != open || beforeWhere[1] != detail || beforeWhere[2] != newsOpen) return;
        int at = Kit.restoreAt(beforeKeys, beforeAt, beforeKey, keysOf(items));
        if (at >= 0) items.get(at).requestFocus();
    }

    private boolean inPage(View v) {
        if (page == null || v == null || !v.isAttachedToWindow()) return false;
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == page) return true;
        return false;
    }

    /** The search is over this page (its own selector is in it). */
    private boolean overlayUp() {
        return a.search != null && a.search.isOpen();
    }

    /**
     * Opens the search over the page. When it closes, its pane fades and is then taken away, and Android put the
     * selector on whatever came first on the page: it is put back on what was selected (the Search button).
     */
    private void openSearch() {
        remember();
        final View root = page;
        a.search.show(null, true);
        if (root == null || before == null) return;
        dropSearchWatch();
        searchWatchRoot = root;
        searchWatch = new android.view.ViewTreeObserver.OnGlobalFocusChangeListener() {
            @Override
            public void onGlobalFocusChanged(View was, View now) {
                if (overlayUp() || !inPage(now)) return;              // still searching, or the selector is in the pane
                dropSearchWatch();
                if (page == root) giveBack(false);
            }
        };
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(searchWatch);
    }

    private android.view.ViewTreeObserver.OnGlobalFocusChangeListener searchWatch;
    private View searchWatchRoot;

    /** Stops waiting for the search to close (it did, or the page went). */
    private void dropSearchWatch() {
        if (searchWatch != null && searchWatchRoot != null) {
            android.view.ViewTreeObserver o = searchWatchRoot.getViewTreeObserver();
            if (o.isAlive()) o.removeOnGlobalFocusChangeListener(searchWatch);
        }
        searchWatch = null;
        searchWatchRoot = null;
    }

    /** The two pages this class shows, side by side to the left of the apps: home, then Movies, then News. */
    static final int MOVIES = 0, NEWS = 1;
    /** What the two pages are called, on the pages themselves and in the Control Center. */
    static final String NAME_MOVIES = "Encore", NAME_NEWS = "Prelude";
    private int mode = MOVIES;

    /** Lite mode: forgets every saved headline, logo and poster, in memory and on disk. */
    static void purge(MainActivity a) {
        cache.clear();
        logos.clear();
        posters.evictAll();
        fetchedAt = 0;
        a.prefs().edit().remove("news_cache3").remove("news_at3").apply();
        File[] files = a.getFilesDir().listFiles();
        if (files == null) return;
        for (File f : files) if (f.getName().startsWith("logo_")) f.delete();
    }

    /** Another profile is now active: its saved headlines are read afresh. */
    static void reset() {
        cache.clear();
        fetchedAt = 0;
        restored = false;
        fetching = false;             // the old profile's fetch is dropped; the new profile's may start at once
    }

    /** The News page is switched on (and Lite mode is off). */
    static boolean enabled(SharedPreferences p) {
        return p.getBoolean("today_on", true) && !MainActivity.lite(p);
    }

    /** The Movies and Series page is switched on (and Lite mode is off). */
    static boolean moviesOn(SharedPreferences p) {
        return p.getBoolean("movies_on", true) && !MainActivity.lite(p);
    }

    /** Opens the page nearest the apps that is switched on; does nothing when both are off. */
    void show() {
        SharedPreferences p = a.prefs();
        if (moviesOn(p)) show(MOVIES, false);
        else if (enabled(p)) show(NEWS, false);
    }

    /** Slides from one page to the other. */
    private void switchTo(int next) {
        if (page == null) return;
        keepPlace();                             // the page left keeps its place, as when it is closed
        // The page being left slides off one side while the other slides in from the opposite side, together.
        final View old = page;
        page = null;
        old.animate().cancel();
        // Like close(): the old page takes no keys while it slides, and lets go of its pictures when it is off.
        // It is taken from the fields now, before the next page fills them.
        if (old instanceof ViewGroup) ((ViewGroup) old).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        final View[] gone = letGo();
        old.animate().translationX(next == MOVIES ? -a.root.getWidth() : a.root.getWidth())
                .setStartDelay(0).setDuration(Ui.PAGE_IN_MS).setInterpolator(Ui.ease())
                .withEndAction(() -> {
                    ((ViewGroup) a.findViewById(android.R.id.content)).removeView(old);
                    if (closing == old) {
                        closing = null;
                        closingGone = null;
                    }
                    empty(gone);
                }).start();
        show(next, next == MOVIES);
        closing = old;                           // so a page opened or dismissed meanwhile takes it off (show() clears it first)
        closingGone = gone;
    }

    static boolean countryOn(SharedPreferences p, int c) {
        return p.getBoolean("country_" + COUNTRY_IDS[c], Person.countries[c]);
    }

    static String[] source(SharedPreferences p, int country, int topic) {
        String[][] choices = SOURCES[country][topic];
        if (choices.length == 0) return null;
        return choices[Math.min(p.getInt("src_" + COUNTRY_IDS[country] + "_" + TOPIC_IDS[topic], 0), choices.length - 1)];
    }

    /** The outlets switched on, country by country then topic by topic; an outlet on twice is listed twice. */
    static List<String[]> sourcesOn(SharedPreferences p) {
        List<String[]> out = new ArrayList<>();
        for (int c = 0; c < COUNTRIES.length; c++) {
            if (!countryOn(p, c)) continue;
            for (int t = 0; t < TOPICS.length; t++) {
                String[] src = source(p, c, t);
                if (src != null && p.getBoolean("topic_" + TOPIC_IDS[t], true)) out.add(src);
            }
        }
        return out;
    }

    /** The small logo of an outlet's site, if it has been fetched. */
    static Bitmap logo(String site) {
        return logos.get(site);
    }

    void refresh() {
        if (page != null) page.invalidate();
    }

    /** While set, show() opens the page without drawing it: a title's page is drawn over it at once. */
    private boolean bare;

    /** Opens the page empty, for a page opened straight on top of it (the main page is drawn on Back). */
    private void showBare(int which) {
        bare = true;
        try {
            show(which, false);
        } finally {
            bare = false;
        }
    }

    void show(int which, boolean fromRight) {
        if (page != null) {                      // one page is open already: the other one is asked for
            if (which != mode) switchTo(which);
            return;
        }
        // Opened again soon after it was closed (by Back, Home or an app), by the same person, on the same page: it
        // comes back exactly where it was left: the page underneath, the walk that led there, the scroll and the
        // selected thing. Otherwise it starts at the top.
        dropClosing();                           // opened again while the last one was still sliding away
        mineFor = "";                            // the IPTV copies are looked up afresh: the lists may have changed
        Object[] k = kept.remove(which);
        boolean resume = k != null && System.currentTimeMillis() - (Long) k[0] < KEEP_MS && Profiles.current(a)[0].equals(k[1]);
        mode = which;
        walkGen++;                               // a page shown afresh: answers asked on the last showing are old
        before = null;
        stageFor = "";                           // a new stage: a kept title's picture is fetched again
        if (resume) {
            restoreState((Object[]) k[5]);
            place = new int[]{(Integer) k[2], (Integer) k[4]};
            placeKey = (String) k[3];
        } else {
            expanded.clear();
            forgetMarkedHere();
            detail = null;
            open = null;
            newsOpen = null;
            backs.clear();
            place = null;
            placeKey = null;
        }
        FrameLayout root = new FrameLayout(a);
        page = root;
        root.setBackground(Frost.page(root));

        // Behind everything: a title's own wide picture, shown only on a title's page (as on the Apple TV app).
        stage = new FrameLayout(a);
        stage.setVisibility(View.GONE);
        stagePoster = new Art(a);
        stageWide = new Art(a);
        for (Art v : new Art[]{stagePoster, stageWide}) {
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            stage.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        stageWide.cropFromTop(0.2f);              // heads stay in: the cut comes mostly from the bottom
        View fromLeft = new View(a);
        fromLeft.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF2060609, 0xB3060609, 0x00060609}));
        stage.addView(fromLeft, new FrameLayout.LayoutParams(px(680), -1));
        View fromBottom = new View(a);
        fromBottom.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xFF060609, 0x99060609, 0x00060609}));
        stage.addView(fromBottom, new FrameLayout.LayoutParams(-1, px(320), Gravity.BOTTOM));
        stageDim = new View(a);
        stageDim.setBackgroundColor(0xEB08080B);
        stageDim.setAlpha(0f);
        stage.addView(stageDim, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(60), px(30), px(60), 0);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(mode == MOVIES ? NAME_MOVIES : NAME_NEWS, 30, 0xFFFFFFFF);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        // The page's name in its own colours, with a soft glow, so it is plain at a glance which page this is:
        // Encore warm, like a theatre's lights (gold into rose); Prelude cool, like first light (blue into gold).
        final int[] glam = mode == MOVIES ? new int[]{0xFFFFE9A8, 0xFFFFC06E, 0xFFFF86A6} : new int[]{0xFFA6D4FF, 0xFFC2B8FF, 0xFFFFDDA3};
        title.setLetterSpacing(0.03f);
        title.getPaint().setShader(new android.graphics.LinearGradient(0f, 0f, title.getPaint().measureText(title.getText().toString()) * 1.03f, 0f,
                glam, null, android.graphics.Shader.TileMode.CLAMP));
        title.setShadowLayer(px(9), 0f, 0f, 0x66000000 | (glam[1] & 0xFFFFFF));
        header.addView(title);
        TextView date = text(new SimpleDateFormat("EEEE d MMMM", Locale.US).format(new Date()).toUpperCase(Locale.US), 11, 0xB3FFFFFF);
        date.setLetterSpacing(0.16f);
        date.setPadding(px(16), px(8), 0, 0);
        date.setSingleLine(true);
        date.setText("");            // the key hints need the room; the date is on the home screen
        header.addView(date, new LinearLayout.LayoutParams(0, -2, 1f));
        status = text("", 11, 0x99FFFFFF);
        status.setPadding(0, 0, px(10), 0);
        header.addView(status);
        header.addView(keyHint(Glyph.KEY_PLAY_PAUSE, "Refresh"));
        header.addView(keyHint(Glyph.KEY_OK, "Open"));
        View menuKey = keyHint(Glyph.KEY_MENU, "Customize");
        menuHint = (TextView) ((LinearLayout) menuKey).getChildAt(1);
        // One width for all it can say ("More actions", "Customize", "Their page", "Remove"): the header no longer
        // jumps as the selector runs along rows of different kinds.
        float widest = 0;
        for (String w : new String[]{"More actions", "Customize", "Their page", "Remove"})
            widest = Math.max(widest, menuHint.getPaint().measureText(w));
        menuHint.setMinWidth((int) Math.ceil(widest));
        menuHint.setGravity(Gravity.CENTER);
        header.addView(menuKey);
        // Once for the window (a listener per page opened would pile up there): the hint follows the selector.
        if (!hintWatching) {
            hintWatching = true;
            a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
                hintMenu(now);
                leftRow(now);
            });
        }
        // Where the keys lead from here: filled in by every render (see wayHint()).
        way = keyHint(Glyph.KEY_DPAD, "");
        header.addView(way);
        // A little air under the header: the scrolling pictures are cut off there, not against the page's name.
        header.setPadding(0, 0, 0, px(6));
        column.addView(header);
        topBar = header;

        pinned = new LinearLayout(a);
        pinned.setOrientation(LinearLayout.VERTICAL);
        column.addView(pinned, new LinearLayout.LayoutParams(-1, -2));

        scroll = Kit.glidingPage(a);           // follows the selector in one smooth glide, a held key steadily
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        // The pictures are cut off at the top of the scrolling area, just under the header (and a See all page's
        // pinned heading), whatever grows or is drawn past its own box: nothing is ever drawn under the name
        // "Encore" or over the buttons beside it. The column is told to clip as well, so this holds even if a
        // page sets its own children free to grow. (As in Sheet.scrollBody: a 1 px padding switches it on.)
        scroll.setPadding(0, 1, 0, 0);
        scroll.setClipToPadding(true);
        column.setClipChildren(true);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (stage != null && stage.getVisibility() == View.VISIBLE) stageDim.setAlpha(Math.min(1f, y / (float) px(300)));
            View f = page == null ? null : page.findFocus();
            if (f != null) f.invalidate();           // lit glass shows what is behind it: redraw it as it moves
            markSection(y);
        });
        // No fading edge: it makes the whole list be drawn into a second surface on every frame, which halved
        // the scrolling speed on this stick (measured: 32 ms a frame with it).
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, px(16), 0, px(48));
        body.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sectionTops = null);
        scroll.addView(body);
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // For the screen checker: a page over the home screen, whose rows and buttons light up without growing.
        root.setTag(R.id.label, UiAudit.PANE_NO_GROW);
        ((ViewGroup) a.findViewById(android.R.id.content)).addView(root, new FrameLayout.LayoutParams(-1, -1));
        if (a.nightVeil != null) a.nightVeil.bringToFront();
        a.setHomeHidden(true, 56);
        if (!bare) render();
        update(a, false);          // shows what it has at once; fetches only if that is over an hour old
        // Drawn once into a layer and slid as one piece, like the Control Center: no redraw per frame.
        Ui.slideIn(root, fromRight ? a.root.getWidth() : -a.root.getWidth(), Ui.PAGE_IN_MS, null);
    }

    /** A page sliding away after close(), until its slide ends; it takes no keys meanwhile. */
    private View closing;
    private View[] closingGone;

    void close() {
        closeQuick();
        dropSearchWatch();
        iptvUnder = null;                        // Encore was left some other way: Back no longer leads to IPTV
        likeForIptv = null;
        if (page == null) return;
        stopWarming();
        keepPlace();
        final View p = page;
        // The page lets go at once, not when its slide ends: keys pressed while it slides away used to go to the
        // invisible page (OK could open a title on it, a quick Left reversed it). The home screen takes them now.
        page = null;
        closing = p;
        items.clear();
        before = null;
        final View[] gone = letGo();
        closingGone = gone;
        if (p instanceof ViewGroup) ((ViewGroup) p).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        a.setHomeHidden(false, 0);
        p.animate().translationX(-a.root.getWidth()).setDuration(Ui.PAGE_OUT_MS)
                .setInterpolator(Ui.easeOut()).withLayer().withEndAction(() -> {
                    ((ViewGroup) a.findViewById(android.R.id.content)).removeView(p);
                    if (closing == p) {
                        closing = null;
                        closingGone = null;
                    }
                    empty(gone);
                }).start();
    }

    /**
     * The views of the page being closed, taken from the fields (a page opened meanwhile has its own), so they and
     * their pictures can be let go once it is off the screen: a closed page used to keep its whole tree.
     */
    private View[] letGo() {
        renderGen++;                             // pieces still queued for the old page stop
        return new View[]{body, pinned, stagePoster, stageWide};
    }

    private void empty(View[] gone) {
        for (View v : gone) {
            if (v == null) continue;
            forgetPictures(v);
            if (v instanceof ViewGroup) ((ViewGroup) v).removeAllViews();
            if (v instanceof ImageView) ((ImageView) v).setImageDrawable(null);
        }
    }

    /**
     * Every picture in `v` is let go, and its pending load told it is not wanted (a queued job checks the view's
     * address tag before it reads anything): a redraw used to leave a hundred decodes queued for views gone.
     */
    private static void forgetPictures(View v) {
        if (v instanceof ImageView) {
            v.setTag(R.id.icon, null);
            if (v.getTag() instanceof String) v.setTag(null);
            ((ImageView) v).setImageDrawable(null);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) forgetPictures(g.getChildAt(i));
        }
    }

    /** A page still sliding away is taken off at once (a page is opening, or the launcher is leaving). */
    private void dropClosing() {
        View p = closing;
        View[] gone = closingGone;
        closing = null;
        closingGone = null;
        if (p == null) return;
        if (gone != null) empty(gone);                 // its slide's end, which would have done it, is cancelled
        p.animate().cancel();
        ((ViewGroup) a.findViewById(android.R.id.content)).removeView(p);
    }

    /** Removes the page at once (the launcher is leaving the screen). */
    void dismissNow() {
        closeQuick();
        dropSearchWatch();
        iptvUnder = null;
        likeForIptv = null;
        dropClosing();
        if (page == null) return;
        stopWarming();                       // as close(): nothing more is looked up for a page that went
        keepPlace();
        items.clear();
        before = null;
        empty(letGo());
        page.animate().cancel();
        ((ViewGroup) a.findViewById(android.R.id.content)).removeView(page);
        page = null;
        a.setHomeHidden(false, 0);
    }

    /**
     * Where each page (Watch Next, the Daily Brief) was when it last closed or was switched away from, so opening
     * it again soon returns there (see show()): {when, whose profile, selected index, selected key, scroll, state}.
     */
    private static final long KEEP_MS = 3 * 3600_000L;
    private final Map<Integer, Object[]> kept = new HashMap<>();
    /** With `place`: the selected thing itself, found first; its position in the page is only the fallback. */
    private String placeKey;

    private void keepPlace() {
        // Encore is being left: recommendations kept back while it was open go in now (see Charts.release). Its
        // own dimmed cards still hold their places if it is opened again soon (markedHere).
        if (mode == MOVIES) Charts.release(a.prefs());
        View f = page.findFocus();
        kept.put(mode, new Object[]{System.currentTimeMillis(), Profiles.current(a)[0], items.indexOf(f), keyOf(f), scroll.getScrollY(), saveState()});
    }

    /** A page opened from outside (Tonight, the IPTV player) starts its own walk, not on top of an old one. */
    private void forgetKept(int which) {
        kept.remove(which);
    }

    /** Everything that says which page is showing and the walk that led to it. */
    private Object[] saveState() {
        return new Object[]{open, info, infoFailed, detail, detailList, newsOpen, listTitle, listNote, personName, personId,
                personRole, personInfo, searched, detailKind, new ArrayList<>(backs), new java.util.HashSet<>(expanded)};
    }

    @SuppressWarnings("unchecked")
    private void restoreState(Object[] s) {
        // A title's details or a list that arrived after the page closed are kept (they came for this same page).
        boolean sameTitle = s[0] != null && open == s[0], sameList = s[3] != null && detail == s[3];
        Charts.Info came = sameTitle ? info : null;
        boolean cameFailed = sameTitle && infoFailed;
        List<String[]> cameList = sameList ? detailList : null;
        String[] cameWho = sameList ? personInfo : null;
        open = (String[]) s[0];
        info = s[1] != null ? (Charts.Info) s[1] : came;
        infoFailed = (Boolean) s[2] || cameFailed;
        detail = (int[]) s[3];
        detailList = s[4] != null ? (List<String[]>) s[4] : cameList;
        newsOpen = (Object[]) s[5];
        listTitle = (String) s[6];
        listNote = (String) s[7];
        personName = (String) s[8];
        personId = (String) s[9];
        personRole = (String) s[10];
        personInfo = s[11] != null ? (String[]) s[11] : cameWho;
        searched = (String) s[12];
        detailKind = (Integer) s[13];
        backs.clear();
        backs.addAll((List<Object[]>) s[14]);
        expanded.clear();
        expanded.addAll((java.util.Set<String>) s[15]);
    }

    /**
     * What a selectable thing is, independent of its position: a title by its id, a list button by its target,
     * anything else by its words. Null for nothing selected.
     */
    private static String keyOf(View v) {
        if (v == null) return null;
        Object t = v.getTag();
        // A title by its id and the grid it is in: one just liked is also in the Liked row higher up, and the
        // selector must stay in the row it was in, not go to the first of the two.
        if (t instanceof String[] && ((String[]) t).length > 3) {
            Object grid = v.getTag(R.id.still_id);
            return "t:" + ((String[]) t)[3] + (grid instanceof String ? "@" + grid : "");
        }
        if (t instanceof int[]) return "i:" + java.util.Arrays.toString((int[]) t);
        Object sym = v.getTag(R.id.stock_sym);
        if (sym != null) return "s:" + sym;
        // An "All 20" card by the grid it ends: several cards have the same words.
        Object grid = v.getTag(R.id.still_id);
        if (grid instanceof String) return "a:" + grid;
        // Anything else by all its words (a news heading is its topic and its outlet, not the topic alone).
        StringBuilder words = new StringBuilder();
        allWords(v, words);
        return words.length() == 0 ? null : "w:" + words;
    }

    private static void allWords(View v, StringBuilder out) {
        if (v instanceof TextView) {
            CharSequence w = ((TextView) v).getText();
            if (w != null && w.length() > 0) out.append(out.length() > 0 ? " | " : "").append(w);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) allWords(g.getChildAt(i), out);
        }
    }

    private static List<String> keysOf(List<View> views) {
        List<String> out = new ArrayList<>(views.size());
        for (View v : views) out.add(keyOf(v));
        return out;
    }

    /** Called after Customize closes: the choices may have changed, so redraw and fetch anything new. */
    void reload() {
        if (page == null) return;
        render();
        update(a, true);
    }

    /** False from a direction key until the next frame (see onKey). */
    private boolean moveDrawn = true;
    private final android.view.Choreographer.FrameCallback moveFrame = t -> moveDrawn = true;

    /** Every key while the page is open. */
    boolean onKey(KeyEvent e) {
        keyAt = android.os.SystemClock.uptimeMillis();      // down, repeat or up: fresh recommendations wait (picksSoon)
        if (quick != null) return quickKey(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        // A held direction key: a repeat that comes before the last move has been drawn is let go, so the selector
        // moves steadily, one step a frame at most, instead of running ahead of the page and catching up in bursts.
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (e.getRepeatCount() > 0 && !moveDrawn) return true;
            moveDrawn = false;
            android.view.Choreographer.getInstance().postFrameCallback(moveFrame);
        }
        keyForWarm();
        // A key pressed: from now on only the viewer moves the selector. A place kept for the next drawing (from
        // Back, or from opening the page again) is dropped, so no later drawing can send the selector there.
        place = null;
        placeKey = null;
        // The search has just closed and its pane is still fading out with the selector in it: back to the page.
        if (page != null && page.findFocus() == null) giveBack(false);
        switch (e.getKeyCode()) {
            // Directions walk the titles while one is on screen; past the last one they scroll the page.
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (!step(View.FOCUS_DOWN)) scroll.smoothScrollBy(0, px(250));
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (!step(View.FOCUS_UP)) scroll.smoothScrollBy(0, -px(250));
                break;
            // The one rule for these pages (the same as in IPTV):
            //  - On a page's own level (Watch Next, Daily Brief), Left and Right past the last thing move to the
            //    page beside it: Daily Brief | Watch Next | the apps.
            //  - On a page opened from it (a title, a person, a list, the news), Left and Right only move inside
            //    the page; they never leave it. The header says where Back goes instead.
            //  - Back, deep in a long page, first returns to its top; then it goes one page back, to exactly where
            //    it was left; on the page's own level it closes to the apps.
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (!step(View.FOCUS_LEFT) && e.getRepeatCount() == 0 && !deep() && mode == MOVIES && enabled(a.prefs())) switchTo(NEWS);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!step(View.FOCUS_RIGHT) && e.getRepeatCount() == 0 && !deep()) {
                    if (mode == NEWS && moviesOn(a.prefs())) switchTo(MOVIES);
                    else close();
                }
                break;
            case KeyEvent.KEYCODE_BACK:
                if (e.getRepeatCount() > 0) break;
                // One step of the walk at a time: the page this one was opened from, exactly where it was left;
                // on the page's own level, to the apps (the page keeps its place for when it is opened again).
                if (deep() && scroll.getScrollY() > px(20) && !items.isEmpty()) {    // deep in a long page: its top first
                    View top = firstFocus != null && items.contains(firstFocus) ? firstFocus : items.get(0);
                    top.requestFocus();
                    scroll.smoothScrollTo(0, 0);
                    break;
                }
                if (deep()) {                                                // one page back, to where it was
                    backToIptv();
                    open = null;
                    newsOpen = null;
                    detail = null;
                    place = null;
                    if (!backs.isEmpty()) pop();
                    render();
                } else {
                    close();
                }
                break;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (e.getRepeatCount() != 0) break;
                // Play means the title in front: on a poster it opens, as OK does; on a title's page it does what
                // its Play button does. Fetching everything afresh is for the page's own level only.
                View on = page == null ? null : page.findFocus();
                if (on != null && on.getTag() instanceof String[]) {
                    openTitle((String[]) on.getTag());
                    break;
                }
                if (open != null) {
                    if (firstFocus != null && "r:play".equals(firstFocus.getTag(R.id.still_id)) && firstFocus.getTag() instanceof Runnable)
                        ((Runnable) firstFocus.getTag()).run();
                    break;
                }
                if (deep()) break;
                a.weather.refresh(true);
                update(a, true);
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (e.getRepeatCount() == 0 && focusedTitle() != null) {
                    Object tag = focusedTitle().getTag();
                    if (tag instanceof int[]) openDetail((int[]) tag);
                    else if (tag instanceof Runnable) ((Runnable) tag).run();
                    else openTitle((String[]) tag);
                    break;
                }
                if (e.getRepeatCount() > 0) break;
                // no title in view: OK opens Customize, as Menu does
            case KeyEvent.KEYCODE_MENU:
                if (e.getRepeatCount() == 0 && page != null && menuOn.get(page.findFocus()) != null) {
                    menuOn.get(page.findFocus()).run();
                    break;
                }
                // On a picture (or a title's line in a list): what can be done to it, without opening it.
                if (e.getRepeatCount() == 0 && page != null && page.findFocus() != null && page.findFocus().getTag() instanceof String[]) {
                    // A mark changes the picture's marks in place; the page is not drawn again (see remark).
                    quickMenu((String[]) page.findFocus().getTag(), null);
                    break;
                }
                if (e.getRepeatCount() == 0) {
                    final Runnable open = () -> a.sheet.show(() -> a.sheet.settingsPage(a.sheet::close, mode == NEWS ? "News" : "Encore"), this::reload);
                    if (Profiles.kid(a)) a.picker.askPin(open);          // a child's profile: the grown-up's PIN first
                    else open.run();
                }
                break;
            default:
                break;
        }
        return true;
    }

    // ---- content ---------------------------------------------------------------------------------

    /** Builds the page from what is known now. */
    void render() {
        if (page == null) return;
        int y = scroll.getScrollY(), focusAt = items.indexOf(page.findFocus());
        String wantKey = keyOf(page.findFocus());
        underGrid = place == null ? gridOf(page.findFocus()) : null;     // its row keeps its titles (see picksRow)
        // How far down the screen the selected thing is: drawn again, it stays at that height even when something
        // above it grew or shrank (a title joined the Liked row), so the page does not shift under the selector.
        int topWas = topInScroll(page.findFocus());
        int anchor = topWas == Integer.MIN_VALUE ? Integer.MIN_VALUE : topWas - y;
        // The page as it is now, so the selected thing (or, if it is gone, its nearest neighbour) is found again.
        List<String> oldKeys = keysOf(items);
        // An "All" card just pressed is gone from the new page: the selector stays where it was, on the title that
        // took the card's place. Looked for by its words, it was found on another row's "All 20" card, and the
        // page jumped there.
        if (stayInPlace) {
            wantKey = null;
            oldKeys = null;                      // the same place in the page, not a neighbour of the card
            anchor = Integer.MIN_VALUE;
        }
        stayInPlace = false;
        if (place != null) {
            focusAt = place[0];
            y = place[1];
            wantKey = placeKey;
            oldKeys = null;                      // a place on another page: only its key and index are known
            anchor = Integer.MIN_VALUE;
            place = null;
            placeKey = null;
        }
        boolean sheetUp = a.sheet != null && a.sheet.isOpen();     // a redraw under the sheet must not take its focus
        firstFocus = null;
        items.clear();
        remarks.clear();
        // Each face's Menu action holds the face itself, so the weak map never let go of the old page's faces.
        menuOn.clear();
        barPills.clear();
        sectionTops = null;
        barGlass = null;                         // the bar is made again with the page (topLine)
        forgetPictures(body);
        body.removeAllViews();
        pinned.removeAllViews();
        picksBoxes.clear();
        renderGen++;
        // Built in steps only when nothing is to be found again further down: not under a sheet or search, whose
        // selector comes back here when it closes (see giveBack).
        fresh = focusAt < 0 && y == 0 && !sheetUp && !overlayUp() && before == null;
        if (stage != null) {
            stage.setVisibility(open != null ? View.VISIBLE : View.GONE);
            topBar.setVisibility(open != null ? View.GONE : View.VISIBLE);
            if (open == null) {
                stageFor = "";
                stagePoster.setImageDrawable(null);
                stageWide.setImageDrawable(null);
                stagePoster.setAlpha(0f);
                stageWide.setAlpha(0f);
            }
            stageDim.setAlpha(0f);
        }
        if (open != null) renderTitle();
        else if (newsOpen != null) renderNews();
        else if (detail != null) renderDetail();
        else renderMain();
        wayHint();
        // Focus stays where it was; on a page just opened it starts on the first title (or the first button).
        boolean moved = false;                   // the selected thing is now somewhere else on the page
        boolean same = false;                    // ...and it is the very same thing (found by its key)
        if (!items.isEmpty() && !sheetUp && !overlayUp()) {
            // The same thing again, wherever it is now (of several with the same key, the same one counting from
            // the top); if it is gone, its nearest neighbour that is still here.
            List<String> nowKeys = keysOf(items);
            int at = Kit.restoreAt(oldKeys, focusAt, wantKey, nowKeys);
            moved = at >= 0 && at != focusAt && focusAt >= 0;
            same = at >= 0 && wantKey != null && wantKey.equals(nowKeys.get(at));
            // A page that names where it starts (the You page and its pages: at their top, not on a title far down).
            if (at < 0 && firstFocus != null) at = items.indexOf(firstFocus);
            for (int i = 0; at < 0 && i < items.size(); i++) if (items.get(i).getTag() instanceof String[]) at = i;
            items.get(Math.max(0, at)).requestFocus();
        }
        if (!sheetUp) {
            if (focusMarketsAdd && marketsAdd != null && marketsAdd.isAttachedToWindow()) marketsAdd.requestFocus();
            focusMarketsAdd = false;
        }
        // The scroll is set once the new page has been laid out (before that it has no height, and a page just
        // opened came up at its top with the selector far down it), and only while the selector is still on what
        // was placed here: once the viewer has moved it, nothing pulls the page back.
        final View f = page.findFocus();
        if (same && anchor != Integer.MIN_VALUE && f != null) {
            final int keep = anchor, gen = renderGen;
            scroll.scrollTo(0, y);
            afterLayout(() -> {
                if (page == null || gen != renderGen || page.findFocus() != f) return;
                int top = topInScroll(f);
                if (top != Integer.MIN_VALUE) scroll.scrollTo(0, Math.max(0, top - keep));
            });
        } else if (moved) {
            // Not back to the old height: the selected thing has moved, so the page goes to where it is now.
            if (f != null) afterLayout(() -> {
                if (page == null || page.findFocus() != f) return;
                android.graphics.Rect r = new android.graphics.Rect();
                f.getDrawingRect(r);
                f.requestRectangleOnScreen(r, true);
            });
        } else {
            final int toY = y, gen = renderGen;
            scroll.scrollTo(0, toY);
            afterLayout(() -> {
                if (page != null && gen == renderGen && page.findFocus() == f) scroll.scrollTo(0, toY);
            });
        }
        showStatus();
        // The main page drawn: once nothing has been pressed for a while, its titles are looked up ahead.
        if (!deep() && mode == MOVIES) {
            later.removeCallbacks(warmIdle);
            later.postDelayed(warmIdle, WARM_IDLE_MS);
        }
    }

    /** How far down the scrolling page `v` is, or MIN_VALUE when it is not in it (the pinned heading, nothing). */
    private int topInScroll(View v) {
        int top = 0;
        while (v != null && v != body) {
            top += v.getTop();
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return v == body ? top : Integer.MIN_VALUE;
    }

    /** Runs `r` once, just before the next frame is drawn (the page is laid out by then). */
    private void afterLayout(final Runnable r) {
        final android.view.ViewTreeObserver o = scroll.getViewTreeObserver();
        o.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (o.isAlive()) o.removeOnPreDrawListener(this);
                else scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                r.run();
                return true;
            }
        });
    }

    /** The Today page itself: the viewer's lists, the charts, the weather, the news. */
    private void renderMain() {
        SharedPreferences p = a.prefs();
        boolean any = false;
        if (mode == MOVIES) {
            // The page is a list of sections. On a page just opened, the first few are built at once and the
            // rest a frame later, so the slide-in starts without waiting for two hundred rows.
            final List<Runnable> sections = new ArrayList<>();
            final java.util.Set<String> seen = new java.util.HashSet<>();     // titles already shown higher up
            // The section bar: {its words, the heading it goes to}, filled in below as the sections are made.
            final List<String[]> jumps = new ArrayList<>();
            final int[] built = {0};                                          // how many sections are on the page so far

            // The page is put together in parts, in the order a visit wants them: discovery first (For you, the
            // smart picks, what the people followed have new), then what is still to watch (the watchlist,
            // pick up again), the long lists, moods, genres and languages, and last what was already seen
            // (Liked and Watched, as a few small tiles). The lists are still picked in their old order (the top
            // lists first), so a title keeps its place in the first list it fits; only where they sit changed.
            final Part forYou = new Part(), smart = new Part(), people = new Part(), toWatch = new Part(), top = new Part(),
                    moods = new Part(), genres = new Part(), tongues = new Part(), history = new Part(), end = new Part();

            // The viewer's own lists and the recommendations drawn from them.
            final List<String[]> saved = ownList("saved", Library.list(p, Library.WATCHLIST)),
                    liked = ownList("liked", Library.list(p, Library.LIKED)), picks = Charts.picks();
            final boolean hasPicks = picks != null && !picks.isEmpty();
            any = true;
            final List<String[]> newOnes = Extras.on(p, "x_episodes") ? Charts.newEpisodes(p) : new ArrayList<String[]>();
            final List<String[]> theirs = Extras.on(p, "x_people") ? Charts.cached(Charts.PEOPLE) : null;
            if (hasPicks) {
                forYou.add("For you", "FOR YOU", () -> {
                    heading("FOR YOU", "Picked from what you like", null);
                    // Films and series apart, each with its own row of pictures.
                    String why = Charts.because(p.getString("picks_why", ""), p.getString("picks_follow", ""));
                    List<String[]> pf = picksRow("picks_f", false), ps = picksRow("picks_s", true);
                    picksBox("Recommended Films", why, pf, "picks_f");
                    picksBox("Recommended Series", why, ps, "picks_s");
                    threadsRow(liked.size());
                });
            }
            // Who is followed: not every face at once, but one card that opens the page of them all (where they
            // are followed and let go), and the titles they have new, which is what is worth seeing here.
            final List<Object[]> follows = Kit.keepEntries(followShown, followEntries(), unfollowedHere);
            followShown = follows;
            if (!follows.isEmpty()) {
                people.add("People", "FROM PEOPLE YOU FOLLOW", () -> {
                    heading("FROM PEOPLE YOU FOLLOW", followedWords(follows), null);
                    followCard(follows);
                    if (theirs != null && !theirs.isEmpty()) {
                        body.addView(blockName("New from people you follow"));
                        stills(theirs, "people", 10);
                    }
                });
            }
            if (!saved.isEmpty()) {
                toWatch.add("Watchlist", "WATCHLIST", () -> {
                    heading("WATCHLIST", saved.size() + (saved.size() == 1 ? " title" : " titles") + " to watch", null);
                    stills(saved, "saved", 10);
                });
            }
            final List<String[]> left = Extras.on(p, "x_unfinished") ? Charts.unfinished(p) : new ArrayList<String[]>();
            if (!left.isEmpty()) {
                toWatch.add("Pick up again", "PICK UP AGAIN", () -> {
                    heading("PICK UP AGAIN", "Started a while ago", null);
                    stills(left, "again", 10);
                });
            }
            if (!newOnes.isEmpty()) {
                toWatch.add("New episodes", "NEW EPISODES", () -> {
                    heading("NEW EPISODES", "Series you follow", null);
                    stills(newOnes, "episodes", 10);
                });
            }
            if (Extras.on(p, "x_moods") && !Charts.kid) {
                // Mood buttons (an extra): five picks for how the evening feels, new ones on every press.
                moods.add("Moods", "IN THE MOOD FOR", () -> {
                    heading("IN THE MOOD FOR", "Five picks, new ones every time", null);
                    LinearLayout row = sideways();
                    for (int i = 0; i < Charts.MOODS.length; i++) row.addView(tile(Charts.MOODS[i][0], "", new int[]{-3, i}));
                });
            }
            for (int c0 = 0; c0 < Charts.COUNTRIES.length; c0++) {
                if (!Charts.countryOn(p, c0)) continue;
                final int c = c0;
                seen.clear();
                // The two long lists first, then the smart picks, then the genres. A title appears once: in the
                // first list it belongs to.
                for (int i = 0; i < Charts.CATS.length; i++) {
                    final String[] cat = Charts.CATS[i];
                    final int at = i;
                    if (!"top".equals(cat[2]) || !Charts.shows(p, c, cat)) continue;
                    final List<String[]> shown = pick(Charts.list(c, cat), seen, Charts.TOP_SHOWN);
                    // A list with nothing left to show (all shown higher up, disliked or watched) is not drawn at
                    // all: its heading over an empty space read as "did not load". Null is still loading.
                    if (shown != null && shown.isEmpty()) continue;
                    any = true;
                    top.add(cat[1], cat[1].toUpperCase(Locale.US), () -> {
                        heading(cat[1].toUpperCase(Locale.US), Charts.COUNTRIES[c], new int[]{c, at});
                        stills(shown, "top" + c + "_" + at, 10);
                    });
                }
                // A section for each language chosen in IPTV (Hindi, say), after the genres.
                List<String> groups = new ArrayList<>(java.util.Arrays.asList("kid", "smart"));
                for (String[] l : Charts.languages) groups.add("lang:" + l[1]);
                groups.add("genre");
                for (final String group : groups) {
                    final String[] tongue = languageNamed(group);
                    final List<Object[]> blocks = new ArrayList<>();
                    for (int i = 0; i < Charts.CATS.length; i++) {
                        String[] cat = Charts.CATS[i];
                        boolean mine = tongue != null ? tongue[1].equals(Charts.languageOf(cat)) : group.equals(cat[2]);
                        if (!mine || !Charts.shows(p, c, cat)) continue;
                        List<String[]> rest = pick(Charts.list(c, cat), seen, Charts.PER_LIST);
                        if (rest != null && rest.isEmpty()) continue;          // nothing left to show: not drawn (see above)
                        blocks.add(new Object[]{cat, i, rest});
                    }
                    // Genres also open with a shelf of every genre, so the ones without a list here are a press away.
                    final List<Integer> shelf = "genre".equals(group) && c == Charts.mainCountry(p)
                            ? Charts.genreShelf(Charts.CATS, Charts.kid) : new ArrayList<Integer>();
                    if (blocks.isEmpty() && shelf.isEmpty()) continue;
                    any = true;
                    final String groupHead = "kid".equals(group) ? "FOR " + Profiles.current(a)[1].toUpperCase(Locale.US)
                            : "smart".equals(group) ? "SMART PICKS" : tongue != null ? "IN " + tongue[2].toUpperCase(Locale.US) : "GENRES";
                    // The smart picks (and a child's own lists) near the top, the genres and languages lower down.
                    final Part part = tongue != null ? tongues : "genre".equals(group) ? genres : smart;
                    part.add("kid".equals(group) ? "For " + Profiles.current(a)[1] : "smart".equals(group) ? "Smart picks"
                            : tongue != null ? tongue[2] : "Genres", groupHead, () -> heading(groupHead, Charts.COUNTRIES[c], null));
                    if (!shelf.isEmpty()) part.add(() -> genreShelf(c, shelf));
                    // Two blocks to a section, so each step of the build stays small.
                    for (int i = 0; i < blocks.size(); i += 2) {
                        final List<Object[]> pair = blocks.subList(i, Math.min(i + 2, blocks.size()));
                        part.add(() -> {
                            // Each smart or genre list: its name (selectable: See all), then one row of pictures.
                            for (Object[] b : pair) {
                                String[] cat = (String[]) b[0];
                                pictureBlock(cat[1], cat[3], (List<String[]>) b[2], "cat" + c + "_" + b[1], new int[]{c, (Integer) b[1]}, 5);
                            }
                        });
                    }
                }
            }
            // What was already seen and liked: a few small tiles at the bottom, each opening its whole list.
            history.add("Liked & watched", "LIKED AND WATCHED", () -> {
                heading("LIKED AND WATCHED", "What you have seen", null);
                historyTiles(saved.isEmpty());
                if (!hasPicks) threadsRow(liked.size());
            });
            if (any) {
                end.add(() -> {
                    TextView credit = text("Lists, scores and where-to-watch links from JustWatch, limited to your services. Yellow: IMDb. "
                            + "Red or green: Rotten Tomatoes. A title appears once, in the first list it fits.", 11, 0x99FFFFFF);
                    credit.setPadding(px(2), px(14), 0, px(22));
                    body.addView(credit);
                });
            }
            for (Part part : new Part[]{forYou, smart, people, toWatch, top, moods, genres, tongues, history, end}) {
                for (String[] j : part.jumps) addJump(jumps, j[0], j[1]);
                sections.addAll(part.sections);
            }
            topLine(jumps, sections, built);
            askCard();
            int now = fresh ? Math.min(3, sections.size()) : sections.size();
            while (built[0] < now) sections.get(built[0]++).run();
            if (now < sections.size()) {
                final int gen = renderGen;
                body.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != renderGen || page == null) return;        // the page was redrawn or closed meanwhile
                        // One section a frame, and none while the viewer is moving, unless he is within two screens of
                        // the end of what is built (a section is wanted there, or Down would find nothing).
                        boolean wanted = scroll.getScrollY() + 2 * scroll.getHeight() > body.getHeight();
                        if (moving() && !wanted) {
                            body.postDelayed(this, PICKS_QUIET_MS / 3);
                            return;
                        }
                        if (built[0] < sections.size()) sections.get(built[0]++).run();
                        if (built[0] < sections.size()) body.post(this);
                        else markSection(scroll.getScrollY());            // the last sections are in: the bar's name may change
                    }
                }, Ui.SLIDE_IN_MS + 100);
            }
        } else {
            body.addView(weatherStrip());
            if (p.getBoolean("topic_markets", true)) marketsRow(p);
            trendingRow(p);
            keywordRow(p);
            for (int c = 0; c < COUNTRIES.length; c++) {
                if (!countryOn(p, c)) continue;
                List<View> blocks = new ArrayList<>();
                for (int t = 0; t < TOPICS.length; t++) {
                    String[] src = source(p, c, t);
                    if (src == null || !p.getBoolean("topic_" + TOPIC_IDS[t], true)) continue;
                    blocks.add(block(TOPICS[t], TOPIC_COLORS[t], src));
                }
                if (blocks.isEmpty()) continue;
                any = true;
                heading("NEWS", COUNTRIES[c]);
                grid(blocks);
            }
            if (p.getBoolean("topic_papers", true)) {
                // The papers: one block each, three across, their own colour bar.
                heading("THE PAPERS", "New York Times  \u00B7  Wall Street Journal  \u00B7  Financial Times");
                LinearLayout three = new LinearLayout(a);
                int[] colors = {0xFFE0E0E0, 0xFF8FB4D9, 0xFFF2C6A0};
                for (int i = 0; i < PAPERS.length; i++) {
                narrowBlock = true;
                    View b = block(PAPERS[i][0].replace("The ", ""), colors[i], PAPERS[i]);
                narrowBlock = false;
                    LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f);
                    bl.setMarginEnd(i < PAPERS.length - 1 ? px(28) : 0);
                    three.addView(b, bl);
                }
                body.addView(three);
                any = true;
            }
            any = true;                          // the weather strip alone is still a page
        }
        if (!any) {
            TextView none = text("Nothing is switched on. Press Menu to choose countries and services.", 14, 0xD9FFFFFF);
            none.setPadding(px(2), px(28), 0, 0);
            body.addView(none);
        }
    }

    /** The section bar's names and the headings they stand for, while the main page shows (see markSection). */
    private final List<Object[]> barPills = new ArrayList<>();
    private int barLit = -1;

    /**
     * The top of the main page, pinned above it while it scrolls: one line with Search and You (the viewer's
     * lists and own pages), then the section bar, every section on the page by name, in order. OK on a name goes
     * there; the one being looked at stands out as the page scrolls. It replaced four rows of capsules (lists,
     * YOURS, JUMP TO, moods) a new viewer had to read past, and that still did not say what was further down.
     */
    private void topLine(final List<String[]> jumps, final List<Runnable> sections, final int[] built) {
        barPills.clear();
        barLit = -1;
        barGlass = null;
        barStrip = null;
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(2), px(2), 0, 0);
        TextView find = (TextView) pill("⌕   Search Encore", (Runnable) this::openSearch);
        find.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        find.setMinWidth(px(250));
        find.setPadding(px(16), px(7), px(16), px(7));
        top.addView(find);
        // "You": its numbers are worked out in the background (Yours.get), once per visit or mark rather than on
        // every drawing, so the You page opens on them at once.
        // When they arrive the You page is drawn again too, if it was opened meanwhile: its own ask found this one
        // under way and started none, so only this one tells (it stayed on "Adding up your marks…").
        if (youAskedMarks != Yours.marksElsewhere()) {
            youAskedMarks = Yours.marksElsewhere();
            youAsked = false;
        }
        if (!youAsked) Yours.get(a, () -> {
            youWords();
            yoursHost.redraw();
        });
        youAsked = true;
        TextView you = (TextView) pill(Yours.buttonWords(), (Runnable) this::openYou);
        youPill = you;
        you.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        you.setPadding(px(16), px(7), px(16), px(7));
        top.addView(you);
        pinned.addView(top);
        if (jumps.size() < 2) return;                    // one section: nothing to choose between
        HorizontalScrollView hs = Kit.strip(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(2), px(8), px(20), px(6));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        // One glass capsule behind the names: it sits under the section on screen and slides as the page
        // scrolls; while the bar has the selector it follows the selector, a little bigger and brighter.
        final Kit.GlassCapsule glass = new Kit.GlassCapsule(a);
        barGlass = glass;
        barStrip = hs;
        row.setBackground(glass);
        row.setLayerType(View.LAYER_TYPE_HARDWARE, null);     // the row is redrawn as one picture as it moves
        for (final String[] j : jumps) {
            View pl = pill(j[0], (Runnable) () -> jumpTo(j[1], sections, built));
            if (pl instanceof TextView) ((TextView) pl).setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            barPill(pl);
            barPills.add(new Object[]{pl, j[1]});
            row.addView(pl);
        }
        // Once the names have their places, the capsule is put under the section on screen.
        row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (barGlass == glass && !glass.placed() && barLit >= 0) glass.moveTo((View) barPills.get(barLit)[0], false);
        });
        hs.addView(row);
        pinned.addView(hs);
        body.post(() -> markSection(scroll.getScrollY()));
    }

    // ---- "Did you like it?" for what was watched on IPTV ---------------------------------------------------

    /**
     * Up to three things watched on IPTV whose end-of-title question was missed (the TV switched off after),
     * each {key, name, kind "film"/"series", year, poster address or ""}. The same queue as IPTV's, so an
     * answer in one clears it in the other.
     */
    private List<String[]> askQueue() {
        return IptvStore.toAsk(a);
    }

    /** The question about `key` was answered (or skipped): it is not asked again, here or on IPTV. */
    private void askDone(String key) {
        IptvStore.asked(a, key);
    }

    /** The card asking about one title, while it is on the page (null otherwise). */
    private LinearLayout askCard;
    /** An answer is being looked up: another press waits for it. */
    private boolean asking;
    /** Its three buttons, so they leave the page's selectable things when it changes. */
    private final List<View> askButtons = new ArrayList<>();

    /**
     * A quiet one-line card at the top of Encore's body, above the first section: "You watched Dune — did you
     * like it?" with Liked, Not for me and Skip. Never on a child's profile; it never takes the selector when the
     * page opens (Up from the first section reaches it).
     */
    private void askCard() {
        askCard = null;
        askButtons.clear();
        if (Charts.kid || Profiles.kid(a)) return;
        List<String[]> q = askQueue();
        if (q.isEmpty()) return;
        LinearLayout card = new LinearLayout(a);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(rest(px(16)));
        card.setPadding(px(10), px(8), px(10), px(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(2), 0, 0, px(14));
        body.addView(card, lp);
        askCard = card;
        fillAsk(card, q.get(0));
    }

    /** Puts the question about `w` in the card (in place of the last one, if any). */
    private void fillAsk(final LinearLayout card, final String[] w) {
        items.removeAll(askButtons);
        askButtons.clear();
        card.removeAllViews();
        ImageView thumb = new ImageView(a);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(0x22FFFFFF);
        thumb.setClipToOutline(true);
        thumb.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(4));
            }
        });
        card.addView(thumb, new LinearLayout.LayoutParams(px(28), px(42)));
        if (w.length > 4 && w[4] != null && !w[4].isEmpty()) IptvStore.picture(w[4], thumb, px(28));
        TextView words = text("You watched " + w[1] + " \u2014 did you like it?", 13, 0xE6FFFFFF);
        words.setSingleLine(true);
        words.setEllipsize(TextUtils.TruncateAt.END);
        words.setMaxWidth(px(420));
        words.setPadding(px(12), 0, px(16), 0);
        card.addView(words);
        Object[][] choices = {{"Liked", Library.LIKED}, {"Not for me", Library.DISLIKED}, {"Skip", 0}};
        for (Object[] c : choices) {
            final int flag = (Integer) c[1];
            View b = pill((String) c[0], (Runnable) () -> answerAsk(w, flag));
            askButtons.add(b);
            card.addView(b);
        }
    }

    /**
     * An answer: Liked or Not for me finds the title in the catalogue (by name and year, off the main thread) and
     * marks it as its page would (a like or a dislike marks it watched too); Skip only stops the question.
     */
    private void answerAsk(final String[] w, final int flag) {
        if (asking) return;                      // a second press while the first is being looked up
        if (flag == 0) {
            askDone(w[0]);
            nextAsk();
            return;
        }
        asking = true;
        final SharedPreferences p = a.prefs();
        final boolean series = "series".equals(w[2]);
        Ui.work(() -> {
            String[] found = null;
            boolean failed = false;
            try {
                // Matched as Stage's own question matches it (IptvActivity.pick): the same name and year, a year
                // either side only when one title fits, never a guess between a film and its remake.
                Xtream.Item x = new Xtream.Item();
                x.kind = series ? Xtream.SERIES : Xtream.MOVIES;
                x.clean = w[1];
                x.year = w[3] == null ? "" : w[3];
                found = IptvStore.catalogueEntry(a, x);
            } catch (Exception e) {
                failed = true;
            }
            final String[] t = found;
            final boolean down = failed;
            a.runOnUiThread(() -> {
                asking = false;
                if (down) {                      // asked again next time, when the catalogue answers
                    a.notice("Could not reach the catalogue just now");
                    return;
                }
                if (t != null) {
                    int before = Library.flags(p, t[3]);
                    if ((before & flag) == 0) {
                        holdPlace(t[3]);
                        Library.toggle(p, t, "", flag);
                        Charts.refreshPicks(a);
                        youAsked = false;
                    }
                    a.notice(markNotice(flag, before, Library.flags(p, t[3])));
                } else {                         // the question stays: Skip ends it, or it is asked again later
                    a.notice("Could not find " + w[1] + " in Encore");
                    return;
                }
                askDone(w[0]);
                nextAsk();
            });
        });
    }

    /** The next question in the same card, or the card goes, folding away without the page jumping. */
    private void nextAsk() {
        final LinearLayout card = askCard;
        if (page == null || card == null || !card.isAttachedToWindow()) return;
        View f = page.findFocus();
        boolean had = f != null && askButtons.contains(f);
        List<String[]> q = askQueue();
        if (!q.isEmpty()) {
            fillAsk(card, q.get(0));
            if (had) askButtons.get(0).requestFocus();
            return;
        }
        items.removeAll(askButtons);
        askButtons.clear();
        askCard = null;
        if (had) {                               // the selector goes down to the first title, not off the page
            for (View v : items) if (v.getTag() instanceof String[]) {
                v.requestFocus();
                break;
            }
        }
        final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
        final int h = card.getHeight() + lp.bottomMargin;
        if (scroll.getScrollY() >= card.getBottom()) {     // out of sight above: gone, with the page held still
            body.removeView(card);
            scroll.scrollBy(0, -h);
            return;
        }
        card.animate().alpha(0f).setDuration(150).start();
        android.animation.ValueAnimator fold = android.animation.ValueAnimator.ofInt(card.getHeight(), 0);
        fold.setDuration(240);
        fold.setStartDelay(120);
        fold.addUpdateListener(an -> {
            lp.height = (Integer) an.getAnimatedValue();
            lp.bottomMargin = Math.round(px(14) * (1f - an.getAnimatedFraction()));
            card.setLayoutParams(lp);
        });
        fold.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator an) {
                if (card.getParent() == body) body.removeView(card);
            }
        });
        fold.start();
    }

    /** The section bar's capsule and the strip it scrolls in, for the bar drawn now. */
    private Kit.GlassCapsule barGlass;
    private HorizontalScrollView barStrip;

    /**
     * A name in the section bar: no capsule of its own (the bar's glass capsule is its highlight and, while the
     * bar has the selector, the selector), just a faint body so the names read as buttons. Its size is the
     * ordinary pill's, so nothing moves.
     */
    private void barPill(final View pl) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(12));
        g.setColor(0x12FFFFFF);
        pl.setBackground(g);
        pl.setAlpha(0.6f);
        pl.setOnFocusChangeListener((v, f) -> {
            if (f && barGlass != null) barGlass.moveTo(v, true);
            barShades();
            // The selector left the bar (not just for the next name): the capsule goes back under the section.
            if (!f) later.post(() -> {
                if (barGlass == null || barFocused() || barLit < 0 || barLit >= barPills.size()) return;
                barGlass.moveTo((View) barPills.get(barLit)[0], false);
                barShades();
            });
        });
    }

    /**
     * The section bar's flowing glass for another row of pills (All / Films / Series, You keep watching): one
     * Kit.GlassCapsule behind the row that slides to the selected pill, a little bigger and brighter, instead of
     * each pill lighting up on its own. `chosen` (the kind shown, say) has the capsule resting under it while the
     * selector is elsewhere; with none, the capsule is there only while the row has the selector. The pills are
     * the row's selectable children; anything else in it (a label) is left as it is.
     */
    void glassPills(final ViewGroup row, final View chosenIn) {
        final List<View> pills = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) if (row.getChildAt(i).isFocusable()) pills.add(row.getChildAt(i));
        if (pills.isEmpty()) return;
        final View chosen = chosenIn != null && pills.contains(chosenIn) ? chosenIn : null;     // a label is not a pill
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setLayerType(View.LAYER_TYPE_HARDWARE, null);     // the row is redrawn as one picture as it moves
        final Kit.GlassCapsule[] glass = {null};
        if (chosen != null) {
            glass[0] = new Kit.GlassCapsule(a);
            row.setBackground(glass[0]);
            // Once the pills have their places, the capsule is put under the chosen one.
            row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (glass[0] != null && !glass[0].placed()) glass[0].moveTo(chosen, false);
            });
        }
        // The selected pill (and the chosen one) bright, the others quiet; the change fades.
        final Runnable shades = () -> {
            for (View v : pills) {
                float want = v.isFocused() || v == chosen ? 1f : 0.6f;
                if (v.getAlpha() != want) v.animate().alpha(want).setDuration(180).start();
            }
        };
        for (final View pl : pills) {
            barPill(pl);                                  // the bar's faint body (its focus look is replaced below)
            pl.setAlpha(pl == chosen ? 1f : 0.6f);
            pl.setOnFocusChangeListener((v, f) -> {
                if (f) {
                    // Coming into the row: a new capsule, simply there under the pill the selector landed on.
                    if (glass[0] == null) {
                        glass[0] = new Kit.GlassCapsule(a);
                        row.setBackground(glass[0]);
                    }
                    glass[0].moveTo(v, true);
                }
                shades.run();
                // The selector left the row (not just for the next pill): back under the chosen one, or gone.
                if (!f) later.post(() -> {
                    for (View x : pills) if (x.isFocused()) return;
                    if (chosen != null && glass[0] != null) glass[0].moveTo(chosen, false);
                    else if (chosen == null) {
                        glass[0] = null;
                        row.setBackground(null);
                    }
                });
            });
        }
    }

    /** True while one of the bar's names has the selector. */
    private boolean barFocused() {
        for (Object[] b : barPills) if (((View) b[0]).isFocused()) return true;
        return false;
    }

    /** The name under the capsule (and the selected one) is bright, the others quiet; the change fades. */
    private void barShades() {
        for (int i = 0; i < barPills.size(); i++) {
            View v = (View) barPills.get(i)[0];
            float want = i == barLit || v.isFocused() ? 1f : 0.6f;
            if (v.getAlpha() != want) v.animate().alpha(want).setDuration(180).start();
        }
    }

    /**
     * Of the sections whose headings are at `tops` (in page order, px from the page's top; MIN_VALUE for one not
     * drawn yet), the one being looked at with the page scrolled to `y`: the last whose heading is at or above a
     * little way (`margin`) down the screen. The first while the page is at its top; -1 when none is drawn.
     */
    static int currentSection(int[] tops, int y, int margin) {
        int at = -1;
        for (int i = 0; i < tops.length; i++) {
            if (tops[i] == Integer.MIN_VALUE) continue;
            if (at < 0 || tops[i] <= y + margin) at = i;
            else break;
        }
        return at;
    }

    /** Each section's heading top in `body` (see markSection), dropped whenever the page is laid out again or redrawn. */
    private int[] sectionTops;

    /** The bar's name for the section on screen stands out; the others stay quiet. */
    private void markSection(int y) {
        if (barPills.isEmpty() || page == null) return;
        // The headings' places are worked out once per layout, not on every frame of a scroll (~400 children).
        int[] tops = sectionTops;
        if (tops == null || tops.length != barPills.size()) {
            tops = new int[barPills.size()];
            for (int i = 0; i < tops.length; i++) tops[i] = Integer.MIN_VALUE;
            for (int c = 0; c < body.getChildCount(); c++) {
                Object head = body.getChildAt(c).getTag(R.id.section_head);
                if (head == null) continue;
                for (int i = 0; i < tops.length; i++)
                    if (tops[i] == Integer.MIN_VALUE && head.equals(barPills.get(i)[1])) tops[i] = body.getChildAt(c).getTop();
            }
            sectionTops = tops;
        }
        int at = currentSection(tops, y, px(120));
        if (at == barLit) return;
        barLit = at;
        barShades();
        if (at < 0 || barGlass == null || barFocused()) return;     // the selector is in the bar: the capsule is with it
        View pl = (View) barPills.get(at)[0];
        barGlass.moveTo(pl, false);
        // The name is brought into view when the bar is wider than the screen.
        if (barStrip != null && pl.getWidth() > 0) {
            int x = barStrip.getScrollX(), w = barStrip.getWidth(), pad = px(24);
            if (pl.getLeft() - pad < x) barStrip.smoothScrollTo(Math.max(0, pl.getLeft() - pad), 0);
            else if (pl.getRight() + pad > x + w) barStrip.smoothScrollTo(pl.getRight() + pad - w, 0);
        }
    }

    /** The language a section stands for ("lang:hi" gives Hindi's row of Charts.LANGUAGES), or null. */
    static String[] languageNamed(String group) {
        if (!group.startsWith("lang:")) return null;
        for (String[] l : Charts.LANGUAGES) if (l[1].equals(group.substring(5))) return l;
        return null;
    }

    /** A list's heading row (its See all): {country, list}. A mood tile and a genre pill are content, not headings. */
    static boolean seeAllRow(Object tag) {
        return tag instanceof int[] && ((int[]) tag).length == 2 && ((int[]) tag)[0] != -3;
    }

    /** What a genre pill's tag ends with, so it is told apart from the same list's See all (Back finds the pill). */
    static final int SHELF = 1;

    /**
     * One row of capsules, every genre by name: OK opens that genre's full list, as its See all would, whether
     * or not the viewer has its list on the page. Nothing is fetched until one is pressed.
     */
    private void genreShelf(int c, List<Integer> shelf) {
        LinearLayout row = sideways();
        for (int i : shelf) row.addView(capsule(Charts.CATS[i][1], 13, 0xFFFFFFFF, 0f, 16, 8, 20, new int[]{c, i, SHELF}, false));
    }

    /** A larger selectable tile: a name and, when given, a quiet second line. `tag` says what OK does. */
    private View tile(String name, String sub, Object tag) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(18), px(14), px(18), px(14));
        c.setMinimumWidth(px(150));
        c.setFocusable(true);
        c.setTag(tag);
        c.setBackground(rest(px(16)));
        TextView n = text(name, 15, 0xFFFFFFFF);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        n.setSingleLine(true);
        c.addView(n);
        if (!sub.isEmpty()) {
            TextView t = text(sub, 12, 0xA6FFFFFF);
            t.setSingleLine(true);
            t.setPadding(0, px(4), 0, 0);
            c.addView(t);
        }
        c.setOnFocusChangeListener((v, f) -> c.setBackground(f ? lit(c, px(16), Ui.FOCUS) : rest(px(16))));
        items.add(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(12));
        c.setLayoutParams(lp);
        return c;
    }

    /** "You" from the top line: the viewer's own lists and pages, one press each (Yours draws it). */
    private static final int YOU = Yours.YOU;

    private void openYou() {
        push();
        detail = new int[]{YOU, 0};
        detailList = null;
        listTitle = "You";
        render();
    }

    /**
     * The viewer's own pages, drawn by Yours: You (lists, taste, the doors; an old Taste code, -7, opens it
     * too), the year in review (-8, part = years back) and Share watchlist (-9). Their numbers are kept and worked
     * out again in the background when the marks change; the page is drawn again once, if they did.
     */
    private void renderYours() {
        YoursData.Data d = Yours.get(a, yoursHost::redraw);
        if (detail[0] == Yours.YOU) firstFocus = Yours.you(body, yoursHost, d);
        else if (detail[0] == Yours.YEAR) firstFocus = Yours.year(body, yoursHost, d, detail[1]);
        else if (detail[0] == Yours.SHARE) firstFocus = Yours.share(body, yoursHost);
        else firstFocus = Yours.you(body, yoursHost, d);         // TASTE: an old code; taste is a section of You now
    }

    /** What the YOURS pages borrow from this page: its own pieces, so they look and move like the rest of Encore. */
    private final Yours.Host yoursHost = new Yours.Host() {
        @Override
        public MainActivity activity() {
            return a;
        }

        @Override
        public void item(View v) {
            items.add(v);
        }

        @Override
        public void head(String kind, String note) {
            pageHead(kind, note, "Back returns");
        }

        @Override
        public View pill(String label, Object tag) {
            return Today.this.pill(label, tag);
        }

        @Override
        public void glassPills(ViewGroup row) {
            Today.this.glassPills(row, null);
        }

        @Override
        public View tile(String name, String sub, Object tag) {
            return Today.this.tile(name, sub, tag);
        }

        @Override
        public View button(String label, boolean on, Runnable press) {
            return Today.this.button(label, on, press);
        }

        @Override
        public View face(String who, String line, Runnable press) {
            return Today.this.face(who, line, press);
        }

        @Override
        public void titles(List<String[]> titles, int columns) {
            plain = true;
            wide(titles, columns);
            plain = false;
        }

        @Override
        public void picture(String url, ImageView into, int widthPx) {
            loadImage(url, into, widthPx);
        }

        @Override
        public void openPerson(String[] who) {
            Today.this.openPerson(who);
        }

        @Override
        public void back(int steps) {
            open = null;
            newsOpen = null;
            detail = null;
            place = null;
            for (int i = 0; i < steps && !backs.isEmpty(); i++) pop();
            render();
        }

        @Override
        public void openConnection(Connections.Connection c) {
            Today.this.openConnection(c);
        }

        @Override
        public void surprise() {
            openFetched(-6, "Outside your usual", "five well-rated titles from genres you rarely pick", null, null);
        }

        @Override
        public void importWatchlist() {
            a.sheet.show(() -> a.sheet.askText("Import a watchlist", "The code, starting WN1", a.sheet::close, code -> {
                a.sheet.dismissNow();
                importCode(code);
            }), null);
        }

        @Override
        public int gen() {
            return renderGen;
        }

        @Override
        public boolean still(int gen) {
            return page != null && gen == renderGen;
        }

        @Override
        public void redraw() {
            if (page != null && open == null && newsOpen == null && Yours.pageName(detail) != null) render();
        }
    };

    /** One section-bar name per heading (a second country's "Genres" is not offered twice). */
    private static void addJump(List<String[]> jumps, String words, String head) {
        for (String[] j : jumps) if (j[1].equals(head)) return;
        jumps.add(new String[]{words, head});
    }

    /**
     * A name in the section bar: the sections not built yet are built now, then the page scrolls to the heading and the selector
     * goes to the first thing under it.
     */
    private void jumpTo(String head, List<Runnable> sections, int[] built) {
        while (built[0] < sections.size()) sections.get(built[0]++).run();
        View h = null;
        for (int i = 0; i < body.getChildCount() && h == null; i++) if (head.equals(body.getChildAt(i).getTag(R.id.section_head))) h = body.getChildAt(i);
        if (h == null) return;
        final View target = h;
        final int at = body.indexOfChild(h);
        body.post(() -> {
            if (page == null || !target.isAttachedToWindow()) return;
            View first = null;
            for (View v : items) {
                View top = v;
                while (top != null && top.getParent() != body) top = top.getParent() instanceof View ? (View) top.getParent() : null;
                // The first title under the heading (not the heading's own See all, which sits inside it).
                boolean list = seeAllRow(v.getTag());
                if (top != null && body.indexOfChild(top) > at && !list) {
                    first = v;
                    break;
                }
            }
            // The bar's name for this section is lit before the selector moves: OK on a name used to leave the
            // capsule jumping back to the section that was on screen before.
            for (int i = 0; i < barPills.size(); i++) {
                if (head.equals(barPills.get(i)[1])) {
                    barLit = i;
                    barShades();
                    break;
                }
            }
            if (first != null) first.requestFocus();
            scroll.smoothScrollTo(0, Math.max(0, target.getTop() - px(10)));
        });
    }

    /** A section heading ("NEWS  ·  INDIA": the kind in white, the country quieter) with a rule under it. */
    private void heading(String kind, String country) {
        heading(kind, country, null);
    }

    /**
     * As above, with a "See all" button at the right when `seeAll` ({country, list}) is given. Returns the quieter
     * words beside the name (null when there are none), for a section that changes them in place.
     */
    private TextView heading(String kind, String country, int[] seeAll) {
        // Sections stand apart: a clear line between one section and the next, then the name large in title
        // case ("From People You Follow"), what it holds quieter beside it.
        if (body.getChildCount() > (askCard != null && askCard.getParent() == body ? 1 : 0)) body.addView(rule(0x4DFFFFFF, 30));    // none right under the ask card
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.BOTTOM);
        h.setPadding(px(2), px(18), 0, px(4));
        LinearLayout words = new LinearLayout(a);
        words.setGravity(Gravity.BOTTOM);
        TextView k = text(titleCase(kind), 22, 0xFFFFFFFF);
        k.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.addView(k);
        TextView c = null;
        if (country != null && !country.isEmpty()) {
            c = text("   " + country, 13, 0x99FFFFFF);
            c.setPadding(0, 0, 0, px(3));
            words.addView(c);
        }
        if (seeAll != null) header(words, seeAll);
        h.addView(words, new LinearLayout.LayoutParams(-2, -2));
        h.setTag(R.id.section_head, kind);       // found again by the section bar
        body.addView(h);
        return c;
    }

    /** "FROM PEOPLE YOU FOLLOW" as "From People You Follow"; short words stay small, TV and US stay capitals. */
    static String titleCase(String s) {
        if (s == null) return "";
        java.util.Set<String> small = new java.util.HashSet<>(java.util.Arrays.asList("a", "an", "and", "of", "the", "for", "in", "on", "to", "by", "or"));
        java.util.Set<String> keep = new java.util.HashSet<>(java.util.Arrays.asList("TV", "US", "UK", "IMDB", "IPTV"));
        StringBuilder out = new StringBuilder();
        String[] w = s.trim().split(" ");
        for (int i = 0; i < w.length; i++) {
            String x = w[i];
            if (i > 0) out.append(' ');
            // "IMDb" is written mixed-case in the list names: match the kept words whatever their case
            if (x.equalsIgnoreCase("IMDb")) out.append("IMDb");
            else if (keep.contains(x.toUpperCase(Locale.US)) && x.equals(x.toUpperCase(Locale.US))) out.append(x);
            else if (x.isEmpty()) continue;
            else if (i > 0 && small.contains(x.toLowerCase(Locale.US))) out.append(x.toLowerCase(Locale.US));
            else out.append(Character.toUpperCase(x.charAt(0))).append(x.substring(1).toLowerCase(Locale.US));
        }
        return out.toString();
    }

    /**
     * Up to `n` titles of a list that have not been shown higher up the page and are not disliked; the ones
     * taken are added to `seen`.
     */
    private List<String[]> pick(List<String[]> all, java.util.Set<String> seen, int n) {
        if (all == null) return null;
        List<String[]> can = new ArrayList<>();
        SharedPreferences p = a.prefs();
        for (String[] t : all) {
            int fl = Library.flags(p, t[3]);
            if (seen.contains(t[3])) continue;
            // A title marked on this visit keeps its place (dimmed, see leaves) instead of leaving the list.
            if (((fl & Library.DISLIKED) != 0 || Library.hidden(p, fl)) && !markedHere.contains(t[3])) continue;
            can.add(t);
        }
        // Half films, half series where the list has both; a list of one kind is its first `n` as before.
        List<String[]> out = Charts.balanced(can, n);
        for (String[] t : out) seen.add(t[3]);
        return out;
    }

    /** The top line's "You" button, and whether its numbers were asked for on this visit (see topLine). */
    private TextView youPill;
    private boolean youAsked;
    /** Yours.marksElsewhere() when the You count was last asked for: a mark in the IPTV player asks again. */
    private int youAskedMarks;

    /** The numbers behind "You" arrived: its words change in place (nothing else is redrawn). */
    private void youWords() {
        if (page == null || youPill == null || !youPill.isAttachedToWindow()) return;
        youPill.setText(Yours.buttonWords());
    }

    /** Encore opened afresh: marks made on the last visit no longer hold titles in place. */
    private void forgetMarkedHere() {
        youAsked = false;
        followShown = null;
        unfollowedHere.clear();
        markedHere.clear();
        ownShown.clear();
        picksShown.clear();
        picksStale = null;
        picksTall.clear();
    }

    /** Before a mark on `id`: it keeps its place in every list on this visit (see markedHere). */
    private void holdPlace(String id) {
        if (id == null) return;
        markedHere.add(id);
    }

    /** As Library.unwatched, but a title marked on this visit stays (dimmed). */
    private List<String[]> unwatched(List<String[]> titles) {
        SharedPreferences p = a.prefs();
        if (titles == null || !Library.hidesWatched(p)) return titles;
        List<String[]> out = new ArrayList<>();
        for (String[] t : titles)
            if (t == null || t.length < 4 || markedHere.contains(t[3]) || !Library.hidden(p, Library.flags(p, t[3]))) out.add(t);
        return out;
    }

    /** Recommendations as shown: nothing the viewer has marked, except what was marked on this visit (dimmed). */
    private List<String[]> unmarkedPicks(List<String[]> titles) {
        List<String[]> out = new ArrayList<>();
        for (String[] t : titles) if (markedHere.contains(t[3]) || Library.flags(a.prefs(), t[3]) == 0) out.add(t);
        return out;
    }

    /**
     * A row of recommendations as drawn now: `key` is its grid ("picks_f", "picks_s"). Fresh recommendations
     * (after a mark here or in the IPTV player) show at once, except in the row under the selector: that one
     * keeps the titles at their places until the selector leaves it (see leftRow), MOST_WAIT_MS at most.
     */
    private List<String[]> picksRow(String key, boolean series) {
        List<String[]> fresh = unwatched(unmarkedPicks(Charts.picksOf(series))), was = picksShown.get(key);
        long now = System.currentTimeMillis();
        boolean keep = was != null && key.equals(underGrid) && Charts.keepsBack(keptSince, now);
        if (keep && !sameTitles(was, fresh)) picksStale = key;
        if (!keep) keptSince = now;
        // A title marked on this visit (say from its page, then Back) keeps its place, dimmed, though the fresh
        // recommendations no longer hold it: the cards do not shift under the selector.
        List<String[]> shown = keep ? was : Kit.keepPlaces(was, fresh, markedHere);
        picksShown.put(key, shown);
        return shown;
    }

    /** Each recommendations row as last drawn on this visit, by its grid (see picksRow). */
    private final Map<String, List<String[]>> picksShown = new HashMap<>();
    /** The grid the selector was in when the page was last drawn, else null. */
    private String underGrid;
    /** When the row under the selector began keeping its titles. */
    private long keptSince;
    /** The row keeping titles that are no longer the fresh ones: drawn again once the selector leaves it. */
    private String picksStale;

    /** True when two lists hold the same titles in the same order. */
    static boolean sameTitles(List<String[]> x, List<String[]> y) {
        if (x == null || y == null) return x == y;
        if (x.size() != y.size()) return false;
        for (int i = 0; i < x.size(); i++) if (!x.get(i)[3].equals(y.get(i)[3])) return false;
        return true;
    }

    /** The grid a selected card or "All" card is in ("picks_f", "top0_1"...), or null. */
    private static String gridOf(View v) {
        Object g = v == null ? null : v.getTag(R.id.still_id);
        return g instanceof String ? (String) g : null;
    }

    /** The selector moved to `now`: a recommendations row it left that kept old titles shows the fresh ones. */
    private void leftRow(View now) {
        if (picksStale == null || page == null || now == null || picksStale.equals(gridOf(now))) return;
        if (!inPage(now)) return;
        picksStale = null;
        picksSoon();
    }

    /**
     * Fresh recommendations came (MainActivity.picksChanged): the You count is asked again, and Encore's main
     * page shows them in its recommendation rows (see picksSoon). A title's page or a list page is left as it
     * is (the main page is drawn afresh when Back returns to it).
     */
    void picksCame() {
        youAsked = false;
        if (page == null || mode != MOVIES || open != null || detail != null || newsOpen != null) return;
        picksSoon();
    }

    /** How long after the last key (and the page's glide) fresh recommendations wait before they are drawn. */
    static final int PICKS_QUIET_MS = 300;
    /** When a key last came (down, repeat or up). */
    private long keyAt;
    private final Runnable renderSoon = this::renderSoon;

    /**
     * A late arrival (a list, a thread, headlines) draws the page, but only once the viewer is still: drawn in
     * the middle of a glide, the page was rebuilt under the selector.
     */
    void renderSoon() {
        later.removeCallbacks(renderSoon);
        if (page == null) return;
        if (moving()) later.postDelayed(renderSoon, PICKS_QUIET_MS);
        else render();
    }

    /** Fresh weather: Prelude's main page shows it; no other page does, so none is drawn again for it. */
    void weatherCame() {
        if (page != null && mode == NEWS && !deep()) render();
    }
    private final Runnable picksRedraw = this::picksRedraw;

    /**
     * Fresh recommendations are drawn once the page is still: no key for PICKS_QUIET_MS and no glide running.
     * Drawn at once, the page was rebuilt under a selector still gliding into the next row, and jumped.
     */
    private void picksSoon() {
        later.removeCallbacks(picksRedraw);
        later.postDelayed(picksRedraw, PICKS_QUIET_MS);
    }

    /** True while the viewer is moving: a key within PICKS_QUIET_MS, or the page still gliding. */
    private boolean moving() {
        boolean gliding = scroll instanceof Kit.Scroller && ((Kit.Scroller) scroll).glide != null && ((Kit.Scroller) scroll).glide.running();
        return gliding || android.os.SystemClock.uptimeMillis() - keyAt < PICKS_QUIET_MS;
    }

    /**
     * The recommendation rows whose titles changed are drawn again in their own place: nothing else on the page
     * is rebuilt. The row under the selector keeps its titles until the selector leaves it (see picksRow). Only
     * when a row has no place on the page yet (it was not drawn) is the whole page drawn again.
     */
    private void picksRedraw() {
        if (page == null || mode != MOVIES || open != null || detail != null || newsOpen != null) return;
        if (moving()) {
            picksSoon();
            return;
        }
        String[] keys = {"picks_f", "picks_s"};
        String under = gridOf(page.findFocus());
        boolean whole = false;
        List<Integer> inPlace = new ArrayList<>();
        for (int i = 0; i < keys.length; i++) {
            List<String[]> was = picksShown.get(keys[i]), fresh = unwatched(unmarkedPicks(Charts.picksOf(i == 1)));
            if (was == null ? fresh.isEmpty() : sameTitles(was, fresh)) continue;
            // The row under the selector would keep its titles anyway: it is drawn again when the selector leaves.
            if (was != null && keys[i].equals(under)) picksStale = keys[i];
            else if (picksBoxes.containsKey(keys[i]) && picksBoxes.get(keys[i]).isAttachedToWindow()) inPlace.add(i);
            else whole = true;
        }
        if (whole) {
            render();
            return;
        }
        for (int i : inPlace) redrawPicks(keys[i], i == 1);
    }

    /** Each recommendations row's own box on the main page as drawn now, by its grid: redrawn alone (redrawPicks). */
    private final Map<String, LinearLayout> picksBoxes = new HashMap<>();
    /** The tallest each recommendations row has been on this visit: it never gets shorter, so nothing below moves up. */
    private final Map<String, Integer> picksTall = new HashMap<>();

    /** A recommendations row (`key` its grid) in a box of its own, there even while it is empty (see redrawPicks). */
    private void picksBox(String name, String why, List<String[]> titles, String key) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setTag(new String[]{name, why});
        Integer tall = picksTall.get(key);
        if (tall != null) box.setMinimumHeight(tall);
        body.addView(box, new LinearLayout.LayoutParams(-1, -2));
        picksBoxes.put(key, box);
        fillPicks(box, titles, key);
    }

    /** Draws a recommendations row's titles into its box (nothing when there are none). */
    private void fillPicks(LinearLayout box, List<String[]> titles, String key) {
        if (titles.isEmpty()) return;
        String[] words = (String[]) box.getTag();
        LinearLayout whole = body;
        body = box;                                  // pictureBlock draws into `body`
        try {
            pictureBlock(words[0], words[1], titles, key, null, 10);
        } finally {
            body = whole;
        }
    }

    /**
     * One recommendations row drawn again in its box with its fresh titles. Its cards take the old ones' place
     * in the page's list of selectable things; the box keeps the height it had (an emptied row leaves its space),
     * and when it grows above the selector the page follows, so the selector stays where it is on the screen.
     */
    private void redrawPicks(String key, boolean series) {
        LinearLayout box = picksBoxes.get(key);
        View f = page.findFocus();
        underGrid = gridOf(f);
        List<String[]> shown = picksRow(key, series);
        int boxTop = topInScroll(box), fTop = topInScroll(f);
        final int onScreen = fTop == Integer.MIN_VALUE ? Integer.MIN_VALUE : fTop - scroll.getScrollY();
        int at = -1;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (!inside(items.get(i), box)) continue;
            remarks.remove(items.get(i));
            menuOn.remove(items.get(i));
            items.remove(i);
            at = i;
        }
        if (at < 0) at = itemsBelow(boxTop);
        int tall = Math.max(box.getHeight(), picksTall.containsKey(key) ? picksTall.get(key) : 0);
        picksTall.put(key, tall);
        box.setMinimumHeight(tall);
        forgetPictures(box);
        box.removeAllViews();
        int from = items.size();
        fillPicks(box, shown, key);
        List<View> added = new ArrayList<>(items.subList(from, items.size()));
        items.subList(from, items.size()).clear();
        items.addAll(Math.min(at, items.size()), added);
        if (f == null || onScreen == Integer.MIN_VALUE || boxTop == Integer.MIN_VALUE || boxTop > fTop) return;
        final int gen = renderGen;
        afterLayout(() -> {
            if (page == null || gen != renderGen || page.findFocus() != f) return;
            int top = topInScroll(f);
            if (top != Integer.MIN_VALUE && top - scroll.getScrollY() != onScreen) scroll.scrollTo(0, Math.max(0, top - onScreen));
        });
    }

    /** True when `v` is `box` or inside it. */
    private static boolean inside(View v, View box) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) if (p == box) return true;
        return false;
    }

    /** Where in the list of selectable things a row at `top` (down the page) goes: before the first one below it. */
    private int itemsBelow(int top) {
        for (int i = 0; i < items.size(); i++) {
            int t = topInScroll(items.get(i));
            if (t != Integer.MIN_VALUE && t > top) return i;
        }
        return items.size();
    }

    /**
     * One of the viewer's own lists as drawn now (`key` names it): what it held when last drawn on this visit
     * stays, at its place, when it was marked here (taken off the watchlist, unliked); see Kit.keepPlaces.
     */
    private List<String[]> ownList(String key, List<String[]> now) {
        List<String[]> shown = Kit.keepPlaces(ownShown.get(key), now, markedHere);
        ownShown.put(key, shown);
        return shown;
    }

    /**
     * True when a title marked on this visit (`flags` its marks now) would have left the list it is drawn in, so it
     * is shown dimmed: `grid` is the list's key ("saved", "liked", "picks_f", "top0_1"...; "own" with `listFlag`
     * for one of the viewer's own list pages, "cat" for a See all page), `hides` whether watched titles are hidden.
     */
    static boolean leaves(String grid, int listFlag, int flags, boolean hides) {
        if (grid == null) return false;
        boolean watchedOut = (flags & Library.WATCHED) != 0 && (flags & Library.LIKED) == 0 && hides;
        if ("own".equals(grid)) return (flags & listFlag) == 0;
        if ("saved".equals(grid)) return (flags & Library.WATCHLIST) == 0;
        if ("liked".equals(grid)) return (flags & Library.LIKED) == 0;
        if (grid.startsWith("picks")) return flags != 0;
        if (grid.startsWith("top") || grid.startsWith("cat")) return watchedOut || (flags & Library.DISLIKED) != 0;
        if ("episodes".equals(grid) || "again".equals(grid) || grid.startsWith("person") || grid.startsWith("set")) return false;
        return watchedOut;
    }

    /** The marks after a title's name: watched, liked, on the watchlist. */
    static String marksOf(int flags) {
        return ((flags & Library.WATCHED) != 0 ? "  ✓" : "") + ((flags & Library.LIKED) != 0 ? "  ♥︎" : "")
                + ((flags & Library.WATCHLIST) != 0 ? "  +" : "");
    }

    /**
     * After a mark on title `id`: every picture and line of it on the page shows its marks again in place.
     * Nothing else moves: the page is not drawn again.
     */
    private void remark(String id) {
        for (java.util.Map.Entry<View, Runnable> e : new ArrayList<>(remarks.entrySet())) {
            Object t = e.getKey().getTag();
            if (t instanceof String[] && ((String[]) t).length > 3 && id.equals(((String[]) t)[3])) e.getValue().run();
        }
    }

    /** While a page is drawn: what its pictures count as for leaves (a See all page, an own list page), or null. */
    private String leaveAs;

    /** The picture grids opened in full with their "All" card (by section), until the page is closed. */
    private final java.util.Set<String> expanded = new java.util.HashSet<>();
    /** Stills are looked up a few at a time, so a long page does not start a hundred lookups at once. */
    private static final java.util.concurrent.ExecutorService stillWork = new java.util.concurrent.ThreadPoolExecutor(3, 3, 30,
            java.util.concurrent.TimeUnit.SECONDS, IptvStore.newestFirst(IptvStore.MOST_WAITING));

    /** A named block inside a section: its name (with "See all" when `seeAll` is given), a quiet note, pictures. */
    private void pictureBlock(String name, String note, List<String[]> titles, String key, int[] seeAll, int first) {
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        head.setPadding(px(4), px(18), 0, 0);
        TextView tn = text(titleCase(name), 15, 0xFFFFFFFF);
        tn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tn.setSingleLine(true);
        head.addView(tn);
        if (note != null && !note.isEmpty()) {
            TextView nt = text("   " + note, 12, 0x99FFFFFF);
            nt.setSingleLine(true);
            nt.setEllipsize(TextUtils.TruncateAt.END);
            nt.setMaxWidth(px(420));
            head.addView(nt);
        }
        if (seeAll != null) header(head, seeAll);
        body.addView(head, new LinearLayout.LayoutParams(-2, -2));
        stills(titles, key, first);
    }

    /** As below, `first` pictures (ten: two rows) until its "All" card is pressed, then every one. */
    private void stills(List<String[]> titles, final String key, int first) {
        // Watched titles leave the grids when the viewer asks; never their own lists (Watchlist, Liked).
        if (!"saved".equals(key) && !"liked".equals(key) && !"episodes".equals(key) && !"again".equals(key) && !key.startsWith("person") && !key.startsWith("set"))
            titles = unwatched(titles);
        if (titles == null) {
            TextView wait = text(Charts.loading() ? "Loading\u2026" : COULD_NOT, 13, 0x80FFFFFF);
            wait.setPadding(px(8), px(8), 0, 0);
            body.addView(wait);
            return;
        }
        gridKey = key;
        stills(titles, expanded.contains(key) ? titles.size() : first, () -> {
            expanded.add(key);
            stayInPlace = true;
            render();
        });
        gridKey = null;
    }

    /** While a grid with a key is drawn: its key, which its "All" card carries (see keyOf). */
    private String gridKey;

    /**
     * Titles as medium pictures, five to a row: the title's wide still with its name under it, nothing else.
     * The selected one's year and scores show in one line under the grid. `shown` titles are drawn; if there
     * are more, the last place is an "All" card that runs `more`.
     */
    private void stills(final List<String[]> titles, int shown, Runnable more) {
        final int cols = 5;
        // The selected title's year and scores, in one line just above the pictures (always on screen with them).
        final TextView about = text(ABOUT_HINT, 12, 0x99FFFFFF);
        about.setSingleLine(true);
        about.setEllipsize(TextUtils.TruncateAt.END);
        about.setPadding(px(8), px(10), 0, 0);
        (aboutHome != null ? aboutHome : body).addView(about);
        int n = Math.min(shown, titles.size());
        boolean cut = n < titles.size();
        if (cut) n = Math.max(0, n - 1);                       // the last place says "All"
        LinearLayout row = null;
        int places = n + (cut ? 1 : 0);
        for (int i = 0; i < places; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(a);
                row.setPadding(0, px(i == 0 ? 10 : 4), 0, 0);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                body.addView(row);
            }
            View card = i < n ? still(titles.get(i), about) : allCard(titles.size(), more, about);
            if (i < n && rankPictures && card instanceof ViewGroup && ((ViewGroup) card).getChildAt(0) instanceof FrameLayout) {
                TextView place = text(String.valueOf(i + 1), 20, 0xF2FFFFFF);
                place.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
                place.setShadowLayer(8f, 0f, 2f, 0xB3000000);
                FrameLayout.LayoutParams ql = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
                ql.setMargins(px(8), px(2), 0, 0);
                ((FrameLayout) ((ViewGroup) card).getChildAt(0)).addView(place, ql);
            }
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
            cl.setMargins(px(6), 0, px(6), px(6));
            row.addView(card, cl);
        }
        if (row != null) for (int k = places % cols == 0 ? cols : places % cols; k < cols; k++)
            row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));   // a short last row keeps the same sizes
    }

    /**
     * How wide a still is decoded: about its place on the page (~340 px), so a 640 px still is read at half size.
     * At full size each held 460 KB, the page's ~160 of them did not fit the picture memory, and every redraw
     * (Back, an "All" card, a lists update) blanked the visible ones while they were read from disk again.
     */
    private static final int STILL_DP = 164;           // a card is 92 dp high at 16:9: about 164 dp wide

    /** One medium picture: the title's wide still (its name on graphite until the still arrives), the name under it. */
    private View still(final String[] item, final TextView about) {
        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setTag(item);
        card.setClipChildren(false);
        FrameLayout frame = new FrameLayout(a);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(10));
        g.setColor(0xFF24242A);
        frame.setBackground(g);
        Kit.clip(frame, px(10));
        TextView name = text(item[0], 12, 0x99FFFFFF);
        name.setGravity(Gravity.CENTER);
        name.setPadding(px(8), 0, px(8), 0);
        name.setMaxLines(2);
        // A long name ("The Hunger Games: The Ballad of Songbirds & Snakes") ends in "..." on its second line;
        // without it the third line was simply cut off while the picture was on its way (or when there is none).
        name.setEllipsize(TextUtils.TruncateAt.END);
        frame.addView(name, new FrameLayout.LayoutParams(-1, -1));
        final Art pic = new Art(a);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.cropFromTop(0.2f);
        frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
        // The picture keeps 16:9 whatever the column's width.
        card.addView(frame, new LinearLayout.LayoutParams(-1, px(92)));
        final View rim = new View(a);
        android.graphics.drawable.GradientDrawable r = new android.graphics.drawable.GradientDrawable();
        r.setCornerRadius(px(10));
        r.setStroke(px(2.5f), 0xFFFFFFFF);
        rim.setBackground(r);
        rim.setVisibility(View.INVISIBLE);
        frame.addView(rim, new FrameLayout.LayoutParams(-1, -1));
        // On one of the viewer's own lists its own mark is left out (every title on Watched has it).
        final int omit = omitMark;
        final String grid = gridKey != null ? gridKey : leaveAs;
        if (gridKey != null) card.setTag(R.id.still_id, gridKey);      // its key names its grid (see keyOf)
        int flags = Library.flags(a.prefs(), item[3]) & ~omit;
        String marks = marksOf(flags);
        final int[] quiet = {(flags & Library.WATCHED) != 0 ? 0x99FFFFFF : 0xE6FFFFFF};
        final TextView t = text(item[0], 12, quiet[0]);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMarqueeRepeatLimit(-1);
        // The name and its marks (watched, liked, on the watchlist) side by side: a long name is cut short, never
        // the marks, which used to be the first thing lost ("Drishyam: The Conclusion..." hid that it was liked).
        final LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(px(2), px(6), px(2), 0);
        line.addView(t, new LinearLayout.LayoutParams(-2, -2));
        final TextView mk = text(marks, 12, quiet[0]);
        mk.setSingleLine(true);
        line.addView(mk, new LinearLayout.LayoutParams(-2, -2));
        line.addOnLayoutChangeListener((v, x0, y0, x1, y1, ox0, oy0, ox1, oy1) -> {
            CharSequence m = mk.getText();
            // No marks and no room ever kept: nothing to do (no layout asked for on a page of a hundred pictures).
            if (m.length() == 0 && t.getMaxWidth() == Integer.MAX_VALUE) return;
            final int room = (x1 - x0) - v.getPaddingLeft() - v.getPaddingRight() - (int) Math.ceil(mk.getPaint().measureText(m.toString()));
            if (room > 0 && t.getMaxWidth() != room) t.post(() -> t.setMaxWidth(room));
        });
        card.addView(line);
        // A mark made here: the marks and the quiet change in place; a title the mark takes out of this list stays,
        // dimmed, until Encore is opened afresh (see markedHere).
        final Runnable again = () -> {
            int fl = Library.flags(a.prefs(), item[3]);
            mk.setText(marksOf(fl & ~omit));
            quiet[0] = (fl & Library.WATCHED) != 0 ? 0x99FFFFFF : 0xE6FFFFFF;
            t.setTextColor(card.isFocused() ? 0xFFFFFFFF : quiet[0]);
            mk.setTextColor(card.isFocused() ? 0xFFFFFFFF : quiet[0]);
            frame.setAlpha(markedHere.contains(item[3]) && leaves(grid, omit, fl, Library.hidesWatched(a.prefs())) ? 0.4f : 1f);
        };
        remarks.put(card, again);
        if (markedHere.contains(item[3])) again.run();
        final boolean[] rolling = {false};
        // A name too long for its place rolls slowly past while its picture is selected, so it can be read in
        // full. Only then: a name that fits is left alone, and so is the page's layout. Asked again when the name
        // is laid out: a card selected as the page is drawn has no layout yet.
        final Runnable roll = () -> {
            if (rolling[0] || !card.isFocused()) return;
            android.text.Layout words = t.getLayout();
            if (words == null || words.getLineCount() == 0 || words.getEllipsisCount(0) == 0) return;
            rolling[0] = true;
            t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
            t.setSelected(true);
        };
        t.addOnLayoutChangeListener((v, x0, y0, x1, y1, ox0, oy0, ox1, oy1) -> roll.run());
        card.setOnFocusChangeListener((v, f) -> {
            rim.setVisibility(f ? View.VISIBLE : View.INVISIBLE);
            // On a layer while it grows: the picture and its name are drawn once, not again on every frame.
            card.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.FOCUS_MS).withLayer().start();
            t.setTextColor(f ? 0xFFFFFFFF : quiet[0]);
            mk.setTextColor(f ? 0xFFFFFFFF : quiet[0]);
            if (f) warmSoon(card, item);
            if (f) roll.run();
            else if (rolling[0]) {
                rolling[0] = false;
                t.setSelected(false);
                t.setEllipsize(TextUtils.TruncateAt.END);
            }
            if (f) keepInView(card, about);
            aboutFollows(card, about, f);
            if (f) {
                about.setTextColor(0xE6FFFFFF);
                StringBuilder sb = new StringBuilder(item[0]);
                String when = Charts.released(item[3], item[1]);
                if (!when.isEmpty()) sb.append("   \u00B7   ").append(when);
                String seasons = Charts.seasons(item[3]), runtime = Charts.runtime(item[3]);
                if (!seasons.isEmpty()) sb.append("   \u00B7   ").append(seasons);
                if (!runtime.isEmpty()) sb.append("   \u00B7   ").append(runtime);
                if (item.length > 5 && !item[5].isEmpty()) sb.append("   \u00B7   IMDb ").append(item[5]);
                if (!item[2].isEmpty()) sb.append("   \u00B7   Rotten Tomatoes ").append(item[2]).append('%');
                about.setText(sb.toString());
            }
        });
        items.add(card);
        // The still: its address comes with the lists (kept on the stick); the picture from memory, the stick's own
        // store, or the network, in that order (IptvStore keeps them). Only a title no list described is looked up.
        final String id = item[3];
        String known = Charts.knownBackdrop(id);
        if (known != null) {
            if (!known.isEmpty()) IptvStore.picture(known.replace("s1440", "s640"), pic, px(STILL_DP));
        } else {
            pic.setTag(R.id.still_id, id);
            final int gen = renderGen;
            // No longer wanted once the page is drawn again or closed, or the card shows another title.
            IptvStore.Stale stale = () -> gen != renderGen || page == null || !id.equals(pic.getTag(R.id.still_id));
            stillWork.execute(new IptvStore.Job(stale, () -> {
                if (gen != renderGen || page == null) return;          // the page was drawn again or closed meanwhile
                final String wide = Charts.backdrop(item);
                if (wide.isEmpty()) return;
                final String small = wide.replace("s1440", "s640");
                a.runOnUiThread(() -> {
                    if (id.equals(pic.getTag(R.id.still_id))) IptvStore.picture(small, pic, px(STILL_DP));
                });
            }));
        }
        return card;
    }

    /**
     * Scrolls so the selected picture shows whole, its title and the room it grows into included, and, when
     * it fits, the grid's details line above it too (the plain scroll-to-focus left titles cut at the bottom).
     */
    private void keepInView(final View card, final View about) {
        card.post(() -> {
            if (!card.isAttachedToWindow()) return;
            int[] lc = new int[2], la = new int[2];
            card.getLocationOnScreen(lc);
            about.getLocationOnScreen(la);
            int above = lc[1] - la[1];
            // A details line fixed above the list needs no room kept for it.
            int top = about.getParent() != pinned && above > 0 && above < px(300) ? above + px(6) : px(14);
            card.requestRectangleOnScreen(new android.graphics.Rect(0, -top, card.getWidth(), card.getHeight() + px(30)), false);
        });
    }

    private static final String ABOUT_HINT = " ";           // keeps the line's height; the hint it carried was noise on every grid

    /**
     * A grid's details line belongs to the picture selected in that grid. Once the selector leaves the grid (to a
     * heading, See all, another grid), the line goes back to its hint instead of keeping the last title's details.
     * Moving between pictures of the same grid hands the line over at once, with no flash of the hint.
     */
    private static void aboutFollows(final View card, final TextView about, boolean f) {
        if (f) {
            about.setTag(card);
            return;
        }
        about.post(() -> {
            if (about.getTag() != card || card.hasFocus()) return;      // another picture of this grid has it now
            about.setTag(null);
            about.setTextColor(0x99FFFFFF);
            about.setText(ABOUT_HINT);
        });
    }

    /** The last place of a cut grid: how many there are in all; OK shows them all. */
    private View allCard(int all, Runnable more, final TextView about) {
        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setTag(more);
        if (gridKey != null) card.setTag(R.id.still_id, gridKey);
        final TextView box = text("All " + all + "  \u203A", 14, 0xE6FFFFFF);
        box.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(10));
        g.setColor(0x1FFFFFFF);
        g.setStroke(px(1), 0x33FFFFFF);
        box.setBackground(g);
        card.addView(box, new LinearLayout.LayoutParams(-1, px(92)));
        card.setOnFocusChangeListener((v, f) -> {
            g.setColor(f ? 0xFFFFFFFF : 0x1FFFFFFF);
            box.setTextColor(f ? 0xFF16161C : 0xE6FFFFFF);
            // On a layer while it grows: the picture and its name are drawn once, not again on every frame.
            card.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.FOCUS_MS).withLayer().start();
            if (f) keepInView(card, about);
            aboutFollows(card, about, f);
            if (f) {
                about.setTextColor(0xE6FFFFFF);
                about.setText("Show all " + all);
            }
        });
        items.add(card);
        return card;
    }

    /** A list across the full width, in `columns` equal columns, ranked down each column in turn. */
    private void wide(List<String[]> titles, int columns) {
        if (titles == null) {
            TextView wait = text(Charts.loading() ? "Loading\u2026" : COULD_NOT, 13, 0x80FFFFFF);
            wait.setPadding(px(6), px(12), 0, 0);
            body.addView(wait);
            return;
        }
        LinearLayout cols = new LinearLayout(a);
        cols.setPadding(0, px(4), 0, 0);
        int n = titles.size(), per = (n + columns - 1) / columns;
        for (int k = 0; k < columns; k++) {
            cols.addView(ranked("", titles, Math.min(n, k * per), Math.min(n, (k + 1) * per)), new LinearLayout.LayoutParams(0, -2, 1f));
        }
        body.addView(cols);
    }

    static String listName(int flag) {
        return flag == Library.WATCHLIST ? "Watchlist" : flag == Library.LIKED ? "Liked" : flag == Library.WATCHED ? "Watched"
                : flag == Library.DISLIKED ? "Disliked" : "";
    }

    /** An empty-state block: a name and a line saying how to fill it. */
    private View note(String name, String what) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(2), px(14), 0, px(6));
        TextView tn = text(name, 11, 0xF2FFFFFF);
        tn.setLetterSpacing(0.14f);
        tn.setPadding(px(6), 0, 0, px(10));
        c.addView(tn);
        TextView t = text(what, 13, 0xB3FFFFFF);
        t.setLineSpacing(0f, 1.3f);
        t.setPadding(px(6), 0, px(20), 0);
        c.addView(t);
        return c;
    }

    /** Blocks two to a row, a faint rule between rows and between the two columns. */
    private void grid(List<View> blocks) {
        for (int i = 0; i < blocks.size(); i += 2) {
            LinearLayout row = new LinearLayout(a);
            row.addView(blocks.get(i), new LinearLayout.LayoutParams(0, -2, 1f));
            View divider = new View(a);
            divider.setBackgroundColor(0x26FFFFFF);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(1), -1);
            dl.setMargins(px(24), px(14), px(24), px(6));
            row.addView(divider, dl);
            if (i + 1 < blocks.size()) row.addView(blocks.get(i + 1), new LinearLayout.LayoutParams(0, -2, 1f));
            else if (blocks.size() > 1) row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            else row.removeView(divider);              // a single block takes the full width
            body.addView(row);
            if (i + 2 < blocks.size()) body.addView(rule(0x26FFFFFF, 8));
        }
    }

    /**
     * A small label, then titles `from`..`to` of a list: rank, title, Tomatometer. Each row takes focus; OK on
     * it plays the title's trailer.
     */
    private View ranked(String label, List<String[]> titles, int from, int to) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, px(8), px(10), 0);
        TextView l = text(label, 11, 0x99FFFFFF);
        l.setLetterSpacing(0.16f);
        l.setPadding(px(6), 0, 0, px(2));
        col.addView(l);
        int n = titles == null ? 0 : Math.min(to, titles.size());
        for (int i = from; i < n; i++) {
            final String[] item = titles.get(i);
            final LinearLayout line = new LinearLayout(a);
            line.setPadding(px(6), px(3), px(8), px(3));
            line.setFocusable(true);
            line.setTag(item);
            if (!plain) line.addView(text(String.valueOf(i + 1), 13, 0x80FFFFFF), new LinearLayout.LayoutParams(px(22), -2));
            // Marks from the viewer's lists: watched titles go quiet with a tick; liked and saved ones are flagged.
            int flags = Library.flags(a.prefs(), item[3]);
            // (Not in the viewer's own lists, where every row would carry the same mark.) The heart is forced to
            // its plain text form, so it is drawn in the text colour and not as a red emoji.
            String marks = plain ? "" : marksOf(flags);
            final TextView t = text(item[0] + marks, 13, (flags & Library.WATCHED) != 0 && !plain ? 0x99FFFFFF : 0xFFFFFFFF);
            if (!plain) remarks.put(line, () -> {
                int fl = Library.flags(a.prefs(), item[3]);
                t.setText(item[0] + marksOf(fl));
                t.setTextColor((fl & Library.WATCHED) != 0 ? 0x99FFFFFF : 0xFFFFFFFF);
            });
            t.setMaxLines(2);                     // long titles wrap onto a second line
            t.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            if (item.length > 5 && !item[5].isEmpty()) {
                TextView imdb = text(item[5], 12, 0xFFF5C518);        // IMDb, in its yellow
                imdb.setPadding(px(8), 0, 0, 0);
                line.addView(imdb);
            }
            if (!item[2].isEmpty()) {
                // Rotten Tomatoes: red for fresh (60% and up), green for rotten.
                TextView score = text(item[2] + "%", 12, Integer.parseInt(item[2]) >= 60 ? 0xFFFF7A6B : 0xFFA5D86E);
                score.setGravity(Gravity.END);
                score.setMinWidth(px(40));
                score.setPadding(px(6), 0, 0, 0);
                line.addView(score);
            }
            // Never "no background": going between none and a drawable asks for a layout of the whole page.
            line.setBackground(clear());
            line.setOnFocusChangeListener((v, f) -> line.setBackground(f ? lit(line, px(10), Ui.FOCUS) : clear()));
            items.add(line);
            col.addView(line);
        }
        if (n <= from && from == 0 && !label.isEmpty()) {
            TextView none = text("Nothing listed", 12, 0x80FFFFFF);
            none.setPadding(px(6), px(5), 0, 0);
            col.addView(none);
        }
        return col;
    }

    /**
     * Makes a list's heading row selectable: OK on it opens the full list. A quiet "See all" at its right end
     * says so, and the row lights up when focused like a title does.
     */
    /**
     * Makes a headline selectable: OK finds the story's news clip on YouTube. Selected, the line is white glass,
     * so its words turn dark while it is selected.
     */
    private void storyLine(final LinearLayout line, Runnable open) {
        line.setFocusable(true);
        line.setTag(open);
        line.setPadding(line.getPaddingLeft() + px(8), line.getPaddingTop(), px(8), px(6));
        final List<TextView> words = new ArrayList<>();
        final List<Integer> was = new ArrayList<>();
        collectText(line, words);
        for (TextView t : words) was.add(t.getCurrentTextColor());
        line.setOnFocusChangeListener((v, f) -> {
            line.setBackground(f ? lit(line, px(10), Ui.FOCUS) : clear());
            for (int i = 0; i < words.size(); i++) words.get(i).setTextColor(f ? (i == 0 || words.get(i).getTextSize() > px(12.5f) ? 0xFF16161C : 0xB316161C) : was.get(i));
        });
        line.setBackground(clear());
        items.add(line);
    }

    private static void collectText(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        else if (v instanceof android.view.ViewGroup)
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) collectText(((android.view.ViewGroup) v).getChildAt(i), out);
    }

    private void header(final LinearLayout row, Object seeAll) {
        final TextView more = text("See all  \u203A", 11, 0x99FFFFFF);
        more.setLetterSpacing(0.06f);
        more.setPadding(px(12), 0, 0, 0);
        more.setSingleLine(true);
        row.addView(more, new LinearLayout.LayoutParams(-2, -2));
        row.setPadding(px(10), px(6), px(12), px(6));
        row.setFocusable(true);
        row.setTag(seeAll);
        row.setOnFocusChangeListener((v, f) -> {
            more.setTextColor(f ? 0xFFFFFFFF : 0x99FFFFFF);
            row.setBackground(f ? lit(row, -1, Ui.FOCUS) : clear());
        });
        row.setBackground(clear());
        items.add(row);
    }

    /**
     * The focused look on these pages: lit glass, as in the Control Center. The piece shows the picture behind
     * it through a lens, with light in `glow` pooled inside and a soft rim. `radiusPx` below zero is a capsule.
     */
    private android.graphics.drawable.Drawable lit(View v, float radiusPx, int glow) {
        return Frost.glass(v, radiusPx, true, glow);
    }

    /** A small focusable capsule in a block's heading. Its tag says what OK does. */
    private View pill(String label, Object tag) {
        return capsule(label, 11, 0xD9FFFFFF, 0.04f, 12, 5, 12, tag, false);
    }

    /** The D-pad hint in the header: where Left, Right and Back lead from the page in front. */
    private View way;

    /** A page opened from Watch Next or Daily Brief (a title, a person, a list, the news) is in front. */
    private boolean deep() {
        return open != null || detail != null || newsOpen != null;
    }

    /** What the page underneath is called: where Back goes from here. */
    private String backName() {
        if (backs.isEmpty()) return mode == MOVIES ? NAME_MOVIES : NAME_NEWS;
        Object[] s = backs.get(backs.size() - 1);
        if (s[1] != null) return ((String[]) s[1])[0];                         // a title's page
        if (s[6] != null) return String.valueOf(((Object[]) s[6])[0]);       // a page of news
        if (s[4] != null) {                                                    // a person, or a list
            int[] d = (int[]) s[4];
            String person = (String) s[9], list = (String) s[7];
            if (Yours.pageName(d) != null) return Yours.pageName(d);
            if ((d[0] == -5 || d[0] == COLLECTION) && person != null && !person.isEmpty()) return person;
            if (list != null && !list.isEmpty()) return list;
            return "the list";
        }
        return mode == MOVIES ? NAME_MOVIES : NAME_NEWS;
    }

    /** Sets the header's D-pad hint for the page in front. */
    private void wayHint() {
        if (!(way instanceof LinearLayout) || ((LinearLayout) way).getChildCount() < 2) return;
        SharedPreferences sp = a.prefs();
        String say;
        if (deep()) {
            // On the page the IPTV app asked for, Back goes back there (see backToIptv), not to Encore's page under it.
            String to = iptvUnder != null && !backs.isEmpty() && backs.get(backs.size() - 1) == iptvUnder ? "Stage" : backName();
            say = "Back: " + to;                 // cut to the room left by fitHeader()
        } else if (mode == MOVIES) {
            say = enabled(sp) ? "Left: " + NAME_NEWS + "  \u00B7  Right: Apps" : "Right: Apps";
        } else {
            say = moviesOn(sp) ? "Right: " + NAME_MOVIES : "Right: Apps";
        }
        ((TextView) ((LinearLayout) way).getChildAt(1)).setText(say);
        fitHeader();
    }

    /**
     * Keeps the header on one line. The way hint is one line that ends in "..." if it must; when the room is short
     * the "Updated ..." note goes first, and only then is the way hint cut to the width that is left.
     */
    private void fitHeader() {
        if (!(topBar instanceof LinearLayout) || status == null || !(way instanceof LinearLayout) || ((LinearLayout) way).getChildCount() < 2) return;
        TextView wt = (TextView) ((LinearLayout) way).getChildAt(1);
        wt.setSingleLine(true);
        wt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        wt.setMaxWidth(Integer.MAX_VALUE);
        status.setVisibility(View.VISIBLE);
        int avail = a.getResources().getDisplayMetrics().widthPixels - px(120);
        int free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        int fixed = 0;
        final LinearLayout bar = (LinearLayout) topBar;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (c == status || c == way || c.getVisibility() == View.GONE || c.getLayoutParams().width == 0) continue;
            c.measure(free, free);
            fixed += c.getMeasuredWidth() + (c.getLayoutParams() instanceof LinearLayout.LayoutParams ? ((LinearLayout.LayoutParams) c.getLayoutParams()).getMarginStart() : 0);
        }
        status.measure(free, free);
        way.measure(free, free);
        int statusW = status.getText().length() == 0 ? 0 : status.getMeasuredWidth();
        int wayW = way.getMeasuredWidth() + px(8);
        if (fixed + statusW + wayW <= avail) return;
        status.setVisibility(View.GONE);
        if (fixed + wayW <= avail) return;
        wt.measure(free, free);
        int chrome = way.getMeasuredWidth() - wt.getMeasuredWidth();
        wt.setMaxWidth(Math.max(px(60), avail - fixed - px(8) - chrome));
    }

    /** Remembers where this page is, and starts the next one at its top. */
    /** How many pages Back can step through. */
    static final int MOST_BACKS = 20;

    private void push() {
        // Opened from the search (or the sheet) over this page: the selector is in that layer, not on the page, so
        // the place to come back to is what was selected under it (the Search button), not nothing.
        View f = page.findFocus();
        if (f == null && inPage(before)) f = before;
        backs.add(new Object[]{new int[]{items.indexOf(f), scroll.getScrollY()}, open, info, infoFailed,
                detail, detailList, newsOpen, listTitle, listNote, personName, personId, personRole, personInfo, searched,
                keyOf(f), detailKind});
        while (backs.size() > MOST_BACKS) backs.remove(0);   // each search then title added one; they held their lists
        walkGen++;
        place = new int[]{-1, 0};
        placeKey = null;
        // The next page starts clean: a list opened from a title's page is shown instead of that title.
        open = null;
        info = null;
    }

    /** Back: the page underneath returns exactly as it was left. */
    @SuppressWarnings("unchecked")
    private void pop() {
        Object[] s = backs.remove(backs.size() - 1);
        walkGen++;
        place = (int[]) s[0];
        open = (String[]) s[1];
        info = (Charts.Info) s[2];
        infoFailed = (Boolean) s[3];
        detail = (int[]) s[4];
        detailList = (List<String[]>) s[5];
        newsOpen = (Object[]) s[6];
        listTitle = (String) s[7];
        listNote = (String) s[8];
        personName = (String) s[9];
        personId = (String) s[10];
        personRole = (String) s[11];
        personInfo = (String[]) s[12];
        searched = (String) s[13];
        placeKey = (String) s[14];
        detailKind = (Integer) s[15];
        // Details still missing (not failed): the look-ahead may have brought them meanwhile.
        if (open != null && info == null && !infoFailed) info = Charts.knownInfo(open[3]);
    }

    /** Opens a title's own page: what it is, the trailer, the viewer's marks, and where to watch it. */
    /** Opens a title's page straight from the home screen (the Tonight button). */
    void openTitleNow(String[] item) {
        if (page == null) {
            forgetKept(MOVIES);
            showBare(MOVIES);
        }
        if (page != null) openTitle(item);
    }

    private void openTitle(final String[] item) {
        Charts.seenEpisodes(a.prefs(), item[3]);
        setsAsked.remove(item[3]);
        connsAsked.remove(item[3]);
        push();
        open = item;
        infoFailed = false;
        // Looked at ahead of time (see warm): the page is drawn complete at once, its series rows included.
        info = Charts.knownInfo(item[3]);
        if (info != null) {
            boolean toPerson = personNext && !info.people.isEmpty();
            personNext = false;
            render();
            if (toPerson) openPerson(info.people.get(0));
            return;
        }
        render();
        Ui.work(() -> {
            Charts.Info got = null;
            try {
                got = Charts.infoKept(item);
            } catch (Exception e) {
                Log.w(TAG, "title info failed: " + e.getClass().getSimpleName());
            }
            final Charts.Info result = got;
            a.runOnUiThread(() -> {
                // A page opened over this one before the details came: they go in its Back entry too, or Back
                // brought the page back as it was pushed, "Looking up the story…" for good.
                for (Object[] s : backs) {
                    if (s[1] != item || s[2] != null) continue;
                    s[2] = result;
                    s[3] = result == null;
                }
                if (open != item) return;               // kept even while the page is closed: it may be opened again
                info = result;
                infoFailed = result == null;
                boolean toPerson = personNext && info != null && !info.people.isEmpty();
                personNext = false;                     // once only, whether or not the details came
                if (toPerson) {
                    openPerson(info.people.get(0));
                    return;
                }
                render();
            });
        });
    }

    /** Switches one of the viewer's marks on a title, redraws, and refreshes the recommendations. */
    private void mark(int flag) {
        int before = Library.flags(a.prefs(), open[3]);
        holdPlace(open[3]);                      // the list it was opened from keeps it in place (see markedHere)
        Library.toggle(a.prefs(), open, info == null ? "" : info.genreCodes, flag, peopleOf(info), info == null ? 0 : info.minutes);
        a.notice(markNotice(flag, before, Library.flags(a.prefs(), open[3])));
        // Watched here means watched in IPTV too: the title leaves IPTV's Continue Watching.
        if (flag == Library.WATCHED && open != null && open.length > 3 && (Library.flags(a.prefs(), open[3]) & Library.WATCHED) != 0)
            for (Xtream.Item x : new ArrayList<>(mineList)) IptvStore.forgetTitle(a, x.key());
        Charts.refreshPicks(a);          // drops the title from the recommendations now, then fetches a fresh list
        youAsked = false;                    // the You numbers may have changed: asked again on the next drawing
        markButtons();
    }

    /** A title's leading people as a mark keeps them (names joined by "|"); "" when its details are not known. */
    private static String peopleOf(Charts.Info info) {
        String people = "";
        if (info != null) for (String[] who : info.people) people += (people.isEmpty() ? "" : "|") + who[0];
        return people;
    }

    /** The title page's four mark buttons by mark: {its column, the mark}, so a press changes them in place. */
    private final List<Object[]> markCols = new ArrayList<>();

    /** The mark buttons say what OK does now, their icons filled or ticked while on; nothing else is redrawn. */
    private void markButtons() {
        if (open == null) return;
        int flags = Library.flags(a.prefs(), open[3]);
        for (Object[] m : markCols) {
            LinearLayout col = (LinearLayout) m[0];
            int flag = (Integer) m[1];
            if (!col.isAttachedToWindow() || col.getChildCount() < 2) continue;
            boolean on = (flags & flag) != 0;
            FrameLayout b = (FrameLayout) col.getChildAt(0);
            ((ImageView) b.getChildAt(0)).setImageDrawable(new Glyph(markGlyph(flag, on), 0xFFFFFFFF));
            ((TextView) col.getChildAt(1)).setText(markLabel(flag, on));
            b.setContentDescription(markLabel(flag, on));
        }
    }

    /** A mark button's icon: plus or tick, heart or filled heart, cross or done, eye or done. */
    static int markGlyph(int flag, boolean on) {
        switch (flag) {
            case Library.WATCHLIST:
                return on ? Glyph.CHECK : Glyph.PLUS;
            case Library.LIKED:
                return on ? Glyph.HEART_FULL : Glyph.HEART;
            case Library.DISLIKED:
                return on ? Glyph.DONE : Glyph.CROSS;
            default:
                return on ? Glyph.DONE : Glyph.EYE;
        }
    }

    /** Posters already fetched this session, by address (a handful at most). */
    /** Pictures already fetched this session, by address: at most 24 MB, the least recently shown going first. */
    private static final android.util.LruCache<String, Bitmap> posters = new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };

    /**
     * MainActivity.onTrimMemory: low on memory (`all`), the pictures go; they come back from the network or the
     * stick. Only out of view, the most recently shown 8 MB stay.
     */
    static void trimPictures(boolean all) {
        if (all) posters.evictAll();
        else posters.trimToSize(8 * 1024 * 1024);
    }

    /**
     * Shows a picture in `into` once it has been fetched, decoded no larger than about twice `targetPx` wide so
     * a large news photo costs no more memory than a thumbnail. Kept for the session (a couple of dozen at most).
     */
    private void loadImage(final String address, final ImageView into, final int targetPx) {
        Bitmap have = posters.get(address);
        into.setTag(address);                     // also on a hit: an older load for this view must not replace it
        if (have != null) {
            into.setImageBitmap(have);
            return;
        }
        if (stillBad(badPictures, address, System.currentTimeMillis())) return;
        // Already on its way (the page was drawn again meanwhile): the picture goes to every view that asked for it
        // when it comes, instead of being fetched a second time.
        List<java.lang.ref.WeakReference<ImageView>> waiting = loading.get(address);
        if (waiting != null) {
            waiting.add(new java.lang.ref.WeakReference<>(into));
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(new java.lang.ref.WeakReference<>(into));
        loading.put(address, waiting);
        Ui.work(() -> {
            Bitmap b = null;
            try {
                b = fetchPicture(address, targetPx);
            } catch (Throwable e) {                       // whatever happens, the address is let go below
                Log.w(TAG, "picture failed: " + e.getClass().getSimpleName());
            }
            final Bitmap got = b;
            a.runOnUiThread(() -> {
                List<java.lang.ref.WeakReference<ImageView>> to = loading.remove(address);
                if (got == null) {
                    badPictures.put(address, System.currentTimeMillis() + BAD_PICTURE_MS);
                    return;
                }
                posters.put(address, got);
                if (to != null) for (java.lang.ref.WeakReference<ImageView> r : to) {
                    ImageView v = r.get();
                    if (v != null && address.equals(v.getTag())) v.setImageBitmap(got);
                }
            });
        });
    }

    /**
     * Addresses that gave no picture lately, and until when they are not asked again (main thread only). Each
     * redraw of the Daily Brief asked every dead one again, each holding a shared worker up to 18 s.
     */
    private static final Map<String, Long> badPictures = new HashMap<>();
    private static final long BAD_PICTURE_MS = 2 * 60_000L;

    /** True while `address` is among `bad` and its time is not up; a time that is up is forgotten. */
    static boolean stillBad(Map<String, Long> bad, String address, long now) {
        Long until = bad.get(address);
        if (until == null) return false;
        if (now < until) return true;
        bad.remove(address);
        return false;
    }

    /** Pictures being fetched now, by address, with the views waiting for each (main thread only). */
    private static final Map<String, List<java.lang.ref.WeakReference<ImageView>>> loading = new HashMap<>();

    /** Fetches and decodes one picture (off the main thread); null when it could not be read. */
    private static Bitmap fetchPicture(String address, int targetPx) throws Exception {
        // Never from an address at home; kept in the web cache (Kit.netCache), so the next visit reads it from the stick.
        HttpURLConnection c = Kit.openPicture(address, 8000, 10000, "Mozilla/5.0 (Linux; Android TV) tvhome", null, true);
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) > 0 && buf.size() < 3_000_000; ) buf.write(chunk, 0, n);
        } finally {
            c.disconnect();
        }
        return IptvStore.decode(buf.toByteArray(), targetPx);
    }

    /** One score on a title's page: a quiet label and a coloured value. */
    private void score(LinearLayout row, String label, String value, int color) {
        if (value == null || value.isEmpty()) return;
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(0, 0, px(26), 0);
        TextView l = text(label, 11, 0x99FFFFFF);
        l.setLetterSpacing(0.14f);
        cell.addView(l);
        cell.addView(text(value, 17, color));
        row.addView(cell);
    }

    /**
     * A title's page: its poster, what it is, how it scores, the viewer's buttons, then where to watch it.
     * The buttons keep their places while the rest loads.
     */
    private void renderTitle() {
        final String[] item = open;
        final SharedPreferences p = a.prefs();
        final int flags = Library.flags(p, item[3]);
        final boolean series = item[3].startsWith("ts");

        // The picture: the catalogue's wide one, the poster (dim) until it comes. Asked for once per title.
        if (!stageFor.equals(item[3])) {
            stageFor = item[3];
            stagePoster.setAlpha(0f);
            stageWide.setAlpha(0f);
            stagePoster.setImageDrawable(null);
            stageWide.setImageDrawable(null);
            stagePoster.shown = () -> stagePoster.post(() -> stagePoster.animate().alpha(stageWide.getDrawable() == null ? 0.45f : 0f).setDuration(Ui.REVEAL_MS).start());
            stageWide.shown = () -> stageWide.post(() -> {
                stageWide.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
                stagePoster.animate().alpha(0f).setDuration(Ui.REVEAL_MS).start();
            });
            final String forItem = item[3];
            Ui.work(() -> {
                final String wide = Charts.backdrop(item);
                a.runOnUiThread(() -> {
                    // Decoded as wide as the screen it fills (the picture is scaled to the width asked for).
                    if (page != null && forItem.equals(stageFor) && !wide.isEmpty())
                        loadImage(wide, stageWide, a.getResources().getDisplayMetrics().widthPixels);
                });
            });
        }
        if (info != null && !info.poster.isEmpty() && stagePoster.getDrawable() == null) loadImage(info.poster, stagePoster, px(200));

        // Everything about it at the lower left of the picture, the rest of the page below.
        LinearLayout hero = new LinearLayout(a);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.BOTTOM);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        body.addView(hero, new LinearLayout.LayoutParams(-1, px(430)));
        TextView name = text(item[0], 34, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setShadowLayer(12f, 0f, 2f, 0x80000000);
        hero.addView(name, new LinearLayout.LayoutParams(px(620), -2));
        LinearLayout line1 = new LinearLayout(a);
        line1.setGravity(Gravity.CENTER_VERTICAL);
        line1.setPadding(0, px(8), 0, 0);
        TextView kind = text((series ? "Series" : "Film") + (info != null && !info.genres.isEmpty() ? "   ·   " + info.genres : ""), 13, 0xD9FFFFFF);
        kind.setSingleLine(true);
        kind.setEllipsize(TextUtils.TruncateAt.END);
        line1.addView(kind);
        if (info != null && !info.age.isEmpty()) line1.addView(Kit.badge(a, info.age));
        hero.addView(line1, new LinearLayout.LayoutParams(px(640), -2));
        TextView about = text(info != null && !info.about.isEmpty() ? info.about : info == null && !infoFailed ? "Looking up the story…" : " ", 14, 0xC7FFFFFF);
        about.setLineSpacing(0f, 1.25f);
        about.setLines(3);
        about.setEllipsize(TextUtils.TruncateAt.END);
        about.setPadding(0, px(10), 0, 0);
        hero.addView(about, new LinearLayout.LayoutParams(px(580), -2));
        // Year and length, then the scores in their colours, then how it is doing in the charts.
        LinearLayout line2 = new LinearLayout(a);
        line2.setGravity(Gravity.CENTER_VERTICAL);
        line2.setPadding(0, px(10), 0, 0);
        // A series: its seasons and episodes where a film has its length (the length of an episode says little).
        String length = info == null ? "" : Charts.isSeries(item) ? Charts.seasonWords(info.seasons, info.episodes) : "";
        if (length.isEmpty() && Charts.isSeries(item)) length = Charts.seasons(item[3]);
        if (length.isEmpty() && info != null && info.minutes > 0) length = info.minutes + " min";
        TextView facts = text(Charts.released(item[3], item[1]) + (length.isEmpty() ? "" : "   ·   " + length), 13, 0xD9FFFFFF);
        facts.setSingleLine(true);
        line2.addView(facts);
        String imdb = info != null && !info.imdb.isEmpty() ? info.imdb : item.length > 5 ? item[5] : "";
        if (!imdb.isEmpty()) {
            TextView i = text("IMDb " + imdb, 13, 0xFFF5C518);
            i.setPadding(px(14), 0, 0, 0);
            line2.addView(i);
        }
        if (!item[2].isEmpty()) {
            TextView rt = text("RT " + item[2] + "%", 13, Integer.parseInt(item[2]) >= 60 ? 0xFFFF6B5E : 0xFF8FD16A);
            rt.setPadding(px(12), 0, 0, 0);
            line2.addView(rt);
        }
        if (info != null && info.chartRank > 0) line2.addView(Kit.badge(a, "#" + info.chartRank + " in the charts"));
        hero.addView(line2, new LinearLayout.LayoutParams(px(660), -2));

        // One wide Play, then round buttons whose names show under the row.
        LinearLayout acts = new LinearLayout(a);
        acts.setGravity(Gravity.TOP);
        acts.setClipChildren(false);
        acts.setClipToPadding(false);
        acts.setPadding(px(8), px(20), 0, 0);
        hero.addView(acts);
        final TextView hint = null;
        // Play: on IPTV when the account has it, else the first streaming service installed here, else the trailer.
        // Asked of the catalogue once per title, not on every redraw (a mark pressed redraws the page).
        if (!item[3].equals(mineFor)) {
            mineFor = item[3];
            mineList = Xtream.matches(a, item[0], item[1], series);
        }
        final List<Xtream.Item> mine = mineList;
        android.content.Intent service = null;
        String serviceName = "";
        if (mine.isEmpty() && info != null) {
            for (String[] offer : info.offers) {
                if (!"STREAM".equals(offer[1]) || offer[2].isEmpty()) continue;
                android.content.Intent i = offerIntent(offer[2]);
                if (opens(i)) {
                    service = i;
                    serviceName = offer[0];
                    break;
                }
            }
        }
        final android.content.Intent watch = service;
        final String watchName = serviceName;
        // Begun on IPTV: how much is left (or the next episode), and Play opens the version that was begun.
        final IptvStore.Seen left = iptvLeft(mine);
        String playWords = left != null ? resumeWords(left.sub, left.pos, left.dur)
                : !mine.isEmpty() ? (mine.size() == 1 ? "Play on Stage" : "On Stage   ·   " + mine.size() + " versions")
                : watch != null ? "Watch on " + watchName : "Play trailer";
        acts.addView(playWide(playWords, () -> {
            if (!mine.isEmpty()) {
                stayOpen = true;
                // "Play" and "Resume" play at once, as the home screen's Resume does; "N versions" opens Stage's page to choose.
                a.startActivity(MainActivity.iptvIntent(a, left != null ? left.itemKey : mine.get(0).key())
                        .putExtra("play", left != null || mine.size() == 1));
            } else if (watch != null) {
                // Only once it really opens: Cancel on the VPN question neither starts the series nor keeps Encore up.
                a.vpnGate(a.packageOf(watch), watchName, () -> {
                    stayOpen = true;
                    Charts.started(a.prefs(), item);
                    try {
                        a.startActivity(watch);
                    } catch (Exception e) {
                        stayOpen = false;
                        a.notice("Could not open " + watchName);
                    }
                });
            } else playTrailer(item);
        }));
        // A page just opened starts on Play: its other buttons are not titles, so without this the selector went to
        // the first poster of its series far down the page, out of sight.
        firstFocus = acts.getChildAt(0);
        // Play's words change when the details come ("Play trailer" to "Watch on ..."): it is found again by a
        // fixed name instead, and so are the round buttons (see round), whose places shift when Trailer comes.
        firstFocus.setTag(R.id.still_id, "r:play");
        if (!mine.isEmpty() || watch != null) acts.addView(round(Glyph.TRAILER, "Trailer", hint, () -> playTrailer(item)));
        // Each button says what OK will do now; its icon is filled or ticked while the mark is on. A press changes
        // the buttons in place (markButtons): the page is not drawn again, the selector stays on the button.
        markCols.clear();
        for (final int flag : new int[]{Library.WATCHLIST, Library.LIKED, Library.DISLIKED, Library.WATCHED}) {
            boolean on = (flags & flag) != 0;
            View col = round(markGlyph(flag, on), markLabel(flag, on), hint, () -> mark(flag));
            ((ViewGroup) col).getChildAt(0).setTag(R.id.still_id, "r:mark" + flag);   // its name changes with the mark
            markCols.add(new Object[]{col, flag});
            acts.addView(col);
        }
        if (Extras.on(p, "x_similar") && !Charts.kid) acts.addView(round(Glyph.STACK, "More like this", hint, () -> moreLike(item)));
        // (moreLike, not the list at once: pressed before the details came, it had no genres and found nothing)

        if (info == null) {
            TextView wait = text(infoFailed ? "Could not load the details. Press Back and try again." : " ", 13, 0x99FFFFFF);
            wait.setPadding(0, px(24), 0, 0);
            body.addView(wait);
            return;
        }

        // Where to watch: each service as a card; the ones whose app is not on this stick are listed, quiet.
        List<String[]> ordered = new ArrayList<>();
        for (String kindOf : new String[]{"STREAM", "RENT", "BUY"}) {
            for (int pass = 0; pass < 2; pass++) {
                for (String[] offer : info.offers) {
                    if (!offer[1].equals(kindOf)) continue;
                    boolean here = opens(offer[2].isEmpty() ? null : offerIntent(offer[2]));
                    if (here == (pass == 0)) ordered.add(offer);
                }
            }
        }
        rowHeading("Where to Watch");
        LinearLayout offers = sideways();
        // The selected card grows 5% (about 3 dp a side): room on the left so its rim is not shaved off.
        offers.setPadding(px(6), offers.getPaddingTop(), offers.getPaddingRight(), offers.getPaddingBottom());
        if (ordered.isEmpty()) {
            TextView none = text("Not on any service here yet.", 13, 0x99FFFFFF);
            none.setPadding(0, px(4), 0, px(8));
            offers.addView(none);
        }
        for (final String[] offer : ordered) {
            final android.content.Intent i = offer[2].isEmpty() ? null : offerIntent(offer[2]);
            offers.addView(offerCard(offer[0], offer.length > 3 ? offer[3] : "", "STREAM".equals(offer[1]) ? "Included" : "RENT".equals(offer[1]) ? "Rent" : "Buy",
                    opens(i) ? () -> {
                        a.vpnGate(a.packageOf(i), offer[0], () -> {
                            stayOpen = true;                 // only once it opens (see Play)
                            Charts.started(a.prefs(), item);
                            try {
                                a.startActivity(i);
                            } catch (Exception e) {
                                stayOpen = false;
                                a.notice("Could not open " + offer[0]);
                            }
                        });
                    } : null));
        }

        // What it belongs to (its series, its universe, a studio), asked of Wikidata once; shown when it comes,
        // nothing if not. The page reads: Cast & Crew, Part of, In this series, the universe's row, About.
        final Franchise.Links sets = setsOf(item);
        final List<String[]> inSeries = seriesRow(sets, item), inWide = universeRow(sets, item);
        final List<String[]> partOf = partOf(sets, item);
        setsDrawn = setsKey(sets, item);

        // The people in it, as round faces; their portraits come in one request.
        // Not when Extras "Follow people" is off: that switch is what puts the cast on a title page.
        boolean people = !Charts.kid && !info.people.isEmpty() && Extras.on(a.prefs(), "x_people");
        if (people) {
            rowHeading("Cast & Crew");
            final LinearLayout faces = sideways();
            final List<String> ids = new ArrayList<>();
            int n = 0;
            List<String> once = new ArrayList<>();                  // one face per person, even with two roles
            for (final String[] who : info.people) {
                if (once.contains(who[2])) continue;
                once.add(who[2]);
                if (n++ >= 10) break;
                boolean follows = Charts.follows(p, who[2]);
                faces.addView(face(who[0], ("Director".equals(who[1]) ? "Director" : "") + (follows ? ("Director".equals(who[1]) ? "  ·  " : "") + "Following" : ""),
                        () -> openPerson(who)));
                ids.add(who.length > 2 ? who[2] : "");
            }
            final int mineGen = renderGen;
            if (!ids.isEmpty()) Ui.work(() -> {
                final Map<String, String> got = Charts.portraits(a.prefs(), ids);
                a.runOnUiThread(() -> {
                    if (page == null || mineGen != renderGen) return;
                    for (int k = 0; k < faces.getChildCount() && k < ids.size(); k++) {
                        String u = got.get(ids.get(k));
                        Object ph = faces.getChildAt(k).getTag(R.id.icon);
                        if (u != null && !u.isEmpty() && ph instanceof Art) loadImage(u, (Art) ph, px(80));
                    }
                });
            });
        }

        // Part of: one line of small capsules for what has no row of its own below (a universe, a character, a studio).
        if (!partOf.isEmpty()) {
            rowHeading("Part of");
            LinearLayout caps = sideways();
            for (final String[] c : partOf) caps.addView(pill(Franchise.word(c) + ": " + c[2] + followingMark(c) + "  ›", (Runnable) () -> openCollection(c)));
        }

        // The other films (and series) of its series, in release order, this one marked; the heading's capsule opens
        // the series' own page. Then, when that series is short, the bigger one it is also in.
        if (inSeries != null) setRow(rowWords(sets.row(), inSeries), sets.row(), inSeries, item);
        if (inWide != null) setRow("Also in", sets.also(), inWide, item);

        // Connections: one line of capsules (four at most), each opening its list; the remakes as pictures when
        // there are any (their capsule is then left out). Asked of Wikidata once; nothing shown if nothing came.
        final Connections.Facts conns = connsOf(item);
        final List<String[]> remakes = remakesRow(conns, item);
        final List<Connections.Connection> caps = Connections.shown(conns, Charts.kid, remakes != null);
        connsDrawn = connsKey(conns, item);
        if (!caps.isEmpty()) {
            rowHeading("Connections");
            LinearLayout line = sideways();
            for (final Connections.Connection c : caps) line.addView(pill(c.label + "  \u203A", (Runnable) () -> openConnection(c)));
        }
        if (remakes != null) {
            rowHeading("Remakes & originals");
            int from = items.size();
            stills(remakes, "set_remakes_" + item[3], 10);
            markRow(from, item);
        }

        // About: the whole story, and the numbers that did not fit above.
        rowHeading("About");
        LinearLayout cards = sideways();
        List<String> plain = new ArrayList<>();
        if (!info.age.isEmpty()) plain.add("Rated " + info.age);
        if (info.seasons > 0 || info.episodes > 0) plain.add(Charts.seasonWords(info.seasons, info.episodes).replace("   \u00B7   ", ", "));
        if (info.minutes > 0) plain.add(info.minutes + (Charts.isSeries(item) ? " minutes an episode" : " minutes"));
        if (!item[1].isEmpty()) plain.add("Released " + Charts.released(item[3], item[1]));
        if (!info.imdbVotes.isEmpty()) plain.add("IMDb " + imdb + " from " + info.imdbVotes + " votes");
        if (!info.tmdb.isEmpty()) plain.add("TMDB " + info.tmdb);
        if (!info.justWatch.isEmpty()) plain.add("JustWatch " + info.justWatch);
        if (info.daysInTop10 > 0) plain.add(info.daysInTop10 + " days in the top 10");
        cards.addView(card(item[0], info.about.isEmpty() ? "No story was found for this title." : info.about, px(520)));
        if (!plain.isEmpty()) cards.addView(card("Details", TextUtils.join("\n", plain), px(260)));
    }

    // ---- pieces of a title's page --------------------------------------------------------------------

    /** A row heading on a title's page. */
    private void rowHeading(String words) {
        TextView h = text(words, 17, 0xD9FFFFFF);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setPadding(px(2), px(24), 0, px(8));
        body.addView(h);
    }

    /** The page that shows a collection (a series or a studio): its titles as pictures, and Follow. */
    private static final int COLLECTION = -10;
    /** The titles whose series and studios are being asked for (once a visit to the title's page). */
    private final java.util.Set<String> setsAsked = new java.util.HashSet<>();

    /**
     * What the title on the page belongs to, if known; when it is not, it is asked for in the background and the
     * page is drawn again when it comes (the selector stays on what it was on). Null until then, and for good when
     * Wikidata has nothing or cannot be reached: then the page shows nothing of it.
     */
    private Franchise.Links setsOf(final String[] item) {
        if (info == null) return null;
        final String key = Franchise.linksKey(info.imdbId, item[3]);
        Franchise.Links have = Franchise.knownLinks(key);
        if (have != null && complete(have, item)) return have;
        if (setsWaiting.contains(item[3])) return null;            // on its way: drawn once, when it comes
        if (item[3].equals(warmingNow)) return have;              // being looked up ahead: drawn when that step ends
        if (!setsAsked.add(item[3])) return have;                // already asked (and failed) this visit
        setsWaiting.add(item[3]);
        final SharedPreferences p = a.prefs();
        final String imdb = info.imdbId, tmdb = info.tmdbId, name = item[0];
        final boolean show = Charts.isSeries(item);
        Ui.work(() -> {
            final Franchise.Links got = Franchise.linksFor(p, key, imdb, tmdb, name, show);
            String[] r = got == null ? null : got.row();
            // Asked from this title's page: when a collection is cut to what a page shows, this title stays in it.
            String keep = imdb == null ? "" : imdb;
            if (r != null) Franchise.titlesOf(p, r, keep);
            // The bigger one's titles too, when they will be shown (beside a short series): one more question at most.
            if (got != null && got.also() != null && wideWanted(seriesRow(got, item))) Franchise.titlesOf(p, got.also(), keep);
            a.runOnUiThread(() -> {
                setsWaiting.remove(item[3]);
                if (page == null || open == null || !open[3].equals(item[3])) return;
                // Nothing new to show (nothing found, or only what a child's profile leaves out): no redraw, which
                // would rebuild the whole page and fetch its pictures again for nothing.
                if (got == null || got.all().isEmpty() || setsKey(got, item).equals(setsDrawn)) return;
                redrawTitle();
            });
        });
        return null;
    }

    /** The titles being asked about now (main thread only). */
    private final java.util.Set<String> setsWaiting = new java.util.HashSet<>();

    /** True when everything the page shows of `have` is known: its series' titles, and the bigger one's if wanted. */
    private static boolean complete(Franchise.Links have, String[] item) {
        String[] row = have.row(), wide = have.also();
        if (row != null && Franchise.knownTitles(row[1]) == null) return false;
        return wide == null || !wideWanted(seriesRow(have, item)) || Franchise.knownTitles(wide[1]) != null;
    }

    /** What of its series and studios the title's page showed when last drawn (see setsKey). */
    private String setsDrawn = "";

    /** The titles of collection `c` that a row on the title's page shows, or null when that row is not shown. */
    private static List<String[]> rowOf(String[] c, String[] item) {
        List<String[]> in = c == null ? null : Franchise.forViewer(Franchise.knownTitles(c[1]), Charts.kid);
        return in != null && hasOther(in, item[3]) ? in : null;
    }

    /** The titles of the title's own series that its page shows, or null when that row is not shown. */
    private static List<String[]> seriesRow(Franchise.Links sets, String[] item) {
        return sets == null ? null : rowOf(sets.row(), item);
    }

    /** The bigger collection's titles, shown as a second row only when the series row is short (or missing). */
    private static List<String[]> universeRow(Franchise.Links sets, String[] item) {
        if (sets == null || sets.also() == null) return null;
        return wideWanted(seriesRow(sets, item)) ? rowOf(sets.also(), item) : null;
    }

    /** "In this universe" for a franchise or a row that mixes films and series (spin-offs), else "In this series". */
    static String rowWords(String[] c, List<String[]> titles) {
        boolean films = false, shows = false;
        for (String[] t : titles) if (t[3].startsWith("ts")) shows = true; else films = true;
        return "Universe".equals(Franchise.word(c)) || films && shows ? "In this universe" : "In this series";
    }

    /** A second row is shown only beside a series of fewer than four titles: the page stays short. */
    static boolean wideWanted(List<String[]> inSeries) {
        return inSeries == null || inSeries.size() < 4;
    }

    /**
     * The "Part of" capsules, three at most: the series and the universe when they have no row of their own, a
     * character or work several titles share, one studio. A child's profile: only the studios for children.
     */
    private static List<String[]> partOf(Franchise.Links sets, String[] item) {
        List<String[]> out = new ArrayList<>();
        if (sets == null) return out;
        if (!Charts.kid) {
            if (sets.row() != null && seriesRow(sets, item) == null) out.add(sets.row());
            // The universe, unless it has the series' own name (John Wick in John Wick): it would read twice.
            String[] row = sets.row(), wide = sets.also();
            if (wide != null && universeRow(sets, item) == null && (row == null || !Franchise.plain(row[2]).equals(Franchise.plain(wide[2])))) out.add(wide);
            if (sets.extra != null) out.add(sets.extra);
        }
        boolean studio = false;
        for (String[] st : sets.studios) {
            if (Charts.kid && !familyStudio(st[1])) continue;
            out.add(st);
            studio = true;
            break;
        }
        while (out.size() > 3) out.remove(studio ? out.size() - 2 : out.size() - 1);   // the studio stays
        return out;
    }

    /** Everything of the series and studios the page would show, in a few words: equal means no redraw is needed. */
    private static String setsKey(Franchise.Links sets, String[] item) {
        StringBuilder k = new StringBuilder();
        for (String[] c : partOf(sets, item)) k.append(c[1]).append(',');
        for (List<String[]> in : java.util.Arrays.asList(seriesRow(sets, item), universeRow(sets, item))) {
            k.append(';');
            if (in != null) for (String[] t : in) k.append('|').append(t[3]);
        }
        return k.toString();
    }

    /** "  ·  Following" when the viewer follows collection `c`. */
    private String followingMark(String[] c) {
        return Franchise.follows(a.prefs(), c[1]) ? "  ·  Following" : "";
    }

    /** A row of a collection's titles on a title's page, under a heading whose capsule opens the collection. */
    private void setRow(String words, final String[] c, List<String[]> titles, String[] item) {
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, px(18), 0, px(6));
        TextView h = text(words, 17, 0xD9FFFFFF);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setPadding(px(2), 0, px(12), 0);
        line.addView(h);
        line.addView(pill(c[2] + followingMark(c) + "  ›", (Runnable) () -> openCollection(c, item)));
        body.addView(line);
        int from = items.size();
        stills(titles, "set_row_" + c[1], 10);
        for (int k = from; k < items.size(); k++) {
            View v = items.get(k);
            if (v.getTag() instanceof String[] && item[3].equals(((String[]) v.getTag())[3])) markThisOne(v);
        }
    }

    /** When the threads were last asked for (they are worked out again when the liked titles change). */
    private long threadsAskedAt;
    /** The threads the page showed when last drawn. */
    private String threadsDrawn = "";

    /**
     * Your threads, under For You: what three or more liked titles share, as one line of capsules ("You keep
     * watching: revenge stories"), each opening its list. Asked in the background now and then; the page is
     * drawn again once, only when they changed.
     */
    private void threadsRow(int liked) {
        List<Connections.Connection> t = Connections.knownThreads(a.prefs());   // this profile's own, or none
        threadsDrawn = threadWords(t);
        if (liked >= 3 && System.currentTimeMillis() - threadsAskedAt > 10 * 60_000) {
            threadsAskedAt = System.currentTimeMillis();
            final SharedPreferences p = a.prefs();
            Ui.work(() -> {
                final List<Connections.Connection> got = Connections.threadsOf(p);
                a.runOnUiThread(() -> {
                    if (got == null || threadWords(got).equals(threadsDrawn)) return;
                    if (page != null && open == null && detail == null && newsOpen == null && mode == MOVIES) renderSoon();
                });
            });
        }
        if (t == null || t.isEmpty() || liked < 3) return;
        HorizontalScrollView hs = Kit.glidingStrip(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(2), px(14), px(20), px(4));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        TextView l = text("YOU KEEP WATCHING", 11, 0xB3FFFFFF);
        l.setLetterSpacing(0.14f);
        l.setPadding(0, 0, px(12), 0);
        row.addView(l);
        for (final Connections.Connection c : t)
            row.addView(pill(c.label.substring(Connections.THREAD_WORDS.length()) + "  \u203A", (Runnable) () -> openConnection(c)));
        glassPills(row, null);
        hs.addView(row);
        body.addView(hs);
    }

    private static String threadWords(List<Connections.Connection> t) {
        StringBuilder k = new StringBuilder();
        if (t != null) for (Connections.Connection c : t) k.append(c.key).append(',');
        return k.toString();
    }

    private final Runnable redrawTitleSoon = this::redrawTitle;

    /** Draws the title's page again for what came later; the picture behind it is dimmed again for where it is. */
    private void redrawTitle() {
        // A late arrival: drawn once the viewer is still (as renderSoon), not rebuilt under a gliding selector.
        later.removeCallbacks(redrawTitleSoon);
        if (page == null || open == null) return;
        if (moving()) {
            later.postDelayed(redrawTitleSoon, PICKS_QUIET_MS);
            return;
        }
        render();
        scroll.post(() -> {
            if (stage != null && open != null) stageDim.setAlpha(Math.min(1f, scroll.getScrollY() / (float) px(300)));
        });
    }

    /** The titles whose connections are being asked for, and those asked this visit (main thread only). */
    private final java.util.Set<String> connsWaiting = new java.util.HashSet<>(), connsAsked = new java.util.HashSet<>();
    /** What of the connections the title's page showed when last drawn (see connsKey). */
    private String connsDrawn = "";

    /**
     * The title's connections, if known; when they are not (or the remakes' pictures are not matched yet), they
     * are asked for in the background and the page is drawn again once, only if it would show something new.
     */
    private Connections.Facts connsOf(final String[] item) {
        if (info == null || info.imdbId.isEmpty()) return null;
        final String imdb = info.imdbId;
        Connections.Facts have = Connections.known(imdb);
        Connections.Connection r = have == null ? null : have.of(Connections.REMAKE);
        boolean complete = have != null && (r == null || Connections.knownTitles(r.key, false) != null);
        if (complete && !Charts.kid) return have;
        if (item[3].equals(warmingNow)) return have;              // being looked up ahead: drawn when that step ends
        if (connsWaiting.contains(item[3]) || !connsAsked.add(item[3])) return have;
        connsWaiting.add(item[3]);
        final SharedPreferences p = a.prefs();
        final boolean kid = Charts.kid;
        Ui.work(() -> {
            final Connections.Facts got = Connections.of(p, imdb);
            Connections.Connection rm = got == null ? null : got.of(Connections.REMAKE);
            if (rm != null) Connections.titlesOf(p, rm.key, false);
            // A child's profile: which capsules' lists hold a title for children (one more question at most).
            if (got != null && kid) Connections.capsules(p, got, true);
            a.runOnUiThread(() -> {
                connsWaiting.remove(item[3]);
                if (page == null || open == null || !open[3].equals(item[3]) || got == null) return;
                if (connsKey(got, item).equals(connsDrawn)) return;     // nothing new: no redraw
                redrawTitle();
            });
        });
        return have;
    }

    // ---- looking titles up ahead of time ------------------------------------------------------------------

    /**
     * "Part of" and "In this series" took about a second to come on a title's page: its details, then Wikidata.
     * The picture the viewer rests on (400 ms, as long as its details line takes to matter) is looked up ahead,
     * and while nothing is pressed for 5 s on the main page, the titles in view and the viewer's own lists are, one
     * step a second. One step at a time; the newest selected title first; quiet while Wikidata asks for it.
     */
    private final Kit.Warmer<String[]> warmer = new Kit.Warmer<>(1000);
    /** How far each title's lookups ahead have got (see warmStep), so none is asked twice: the newest 300. */
    private static final Map<String, Integer> warmStage = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Integer>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > 300;
        }
    });
    static final int WARM_REST_MS = 400, WARM_IDLE_MS = 5000, WARM_MOST = 40;
    private long lastKeyAt;
    private final Runnable warmPump = this::pumpWarm;
    private final Runnable warmIdle = this::warmIdle;

    /** A picture just selected: looked up ahead if it is still selected 400 ms later. */
    private void warmSoon(final View card, final String[] item) {
        if (Charts.kid || item == null || item.length < 5 || doneWarming(item[3])) return;
        card.postDelayed(() -> {
            if (page == null || !card.isFocused()) return;              // moved on: scrolling past, nothing asked
            warmer.want(item[3], item);
            pumpWarm();
        }, WARM_REST_MS);
    }

    private static boolean doneWarming(String id) {
        Integer at = warmStage.get(id);
        return at != null && at >= WARM_STEPS;
    }

    /** Starts the next step when one may start, or comes back when it may. */
    private void pumpWarm() {
        later.removeCallbacks(warmPump);
        // Not for a child's profile (as warmSoon and warmIdle): a title wanted before a switch to one stays unasked.
        // Not while an app opened from here is in front either (the page stays open for Back): the queue of up to
        // 40 titles went on asking the network once a second under that app. It picks up on the next keys here.
        if (page == null || Charts.kid || !MainActivity.resumed) return;
        long now = System.currentTimeMillis();
        long quiet = Franchise.quietMs();
        if (quiet > 0) warmer.backOff(now, quiet);
        final Object[] job = warmer.take(now);
        if (job == null) {
            long w = warmer.busy() ? -1 : warmer.waitMs(now);
            if (w >= 0) later.postDelayed(warmPump, Math.max(50, w));
            return;
        }
        final String[] item = (String[]) job[1];
        final SharedPreferences p = a.prefs();
        warmingNow = item[3];
        Ui.work(() -> {
            boolean more = false;
            try {
                more = warmStep(p, item);
            } catch (Exception e) {
                Log.w(TAG, "warm failed: " + e.getClass().getSimpleName());
            }
            final boolean again = more;
            a.runOnUiThread(() -> {
                warmingNow = null;
                warmer.done(System.currentTimeMillis(), again);
                pumpWarm();
                afterWarmStep(item);
            });
        });
    }

    static final int WARM_STEPS = 5;
    /** The title a look-ahead step is asking about now: its page waits for that step instead of asking twice. */
    private String warmingNow;

    /** The look-ahead is done with the title whose page is open: the page shows what it brought (once, if new). */
    private void afterWarmStep(String[] item) {
        if (page == null || open == null || info == null || !open[3].equals(item[3])) return;
        if (item[3].equals(warmingNow)) return;           // more steps for it: the page is drawn once, at the end
        Franchise.Links sets = Franchise.knownLinks(Franchise.linksKey(info.imdbId, item[3]));
        Connections.Facts conns = info.imdbId.isEmpty() ? null : Connections.known(info.imdbId);
        if (!setsKey(sets, open).equals(setsDrawn) || conns != null && !connsKey(conns, open).equals(connsDrawn)) redrawTitle();
        else {
            // Anything the look-ahead could not bring, the page asks for itself, as before.
            setsOf(open);
            connsOf(open);
        }
    }

    /**
     * One lookup of a title ahead of time (off the main thread), the same ones its page would make, each once:
     * its details, what it belongs to, its series' titles (and the bigger one's when shown), its connections,
     * the remakes' titles. What is known already is skipped without a question. True when more steps remain.
     */
    private static boolean warmStep(SharedPreferences p, String[] item) throws Exception {
        String id = item[3];
        Integer was = warmStage.get(id);
        int stage = was == null ? 0 : was;
        if (stage >= WARM_STEPS) return false;
        warmStage.put(id, stage + 1);
        if (stage > 0 && Franchise.quietMs() > 0) {
            warmStage.put(id, stage);                     // Wikidata wants quiet: this step again later
            return false;
        }
        Charts.Info info = stage == 0 ? Charts.infoKept(item) : Charts.knownInfo(id);
        if (info == null) {
            // The details went: the page asks for itself. Its next look-ahead starts again with the details, so the
            // steps after them are still made rather than counted as done without asking anything.
            if (stage > 0) warmStage.put(id, 0);
            return false;
        }
        String key = Franchise.linksKey(info.imdbId, id);
        Franchise.Links links = Franchise.knownLinks(key);
        switch (stage) {
            case 0:
                return true;
            case 1:
                if (links == null) Franchise.linksFor(p, key, info.imdbId, info.tmdbId, item[0], Charts.isSeries(item));
                return true;
            case 2:
                if (links != null) {
                    String keep = info.imdbId == null ? "" : info.imdbId;
                    String[] r = links.row();
                    if (r != null && Franchise.knownTitles(r[1]) == null) Franchise.titlesOf(p, r, keep);
                    else if (links.also() != null && wideWanted(seriesRow(links, item)) && Franchise.knownTitles(links.also()[1]) == null)
                        Franchise.titlesOf(p, links.also(), keep);
                }
                return true;
            case 3:
                if (!info.imdbId.isEmpty() && Connections.known(info.imdbId) == null) Connections.of(p, info.imdbId);
                return true;
            default:
                Connections.Facts f = info.imdbId.isEmpty() ? null : Connections.known(info.imdbId);
                Connections.Connection r = f == null ? null : f.of(Connections.REMAKE);
                if (r != null && Connections.knownTitles(r.key, false) == null) Connections.titlesOf(p, r.key, false);
                return false;
        }
    }

    /** A key: the warm-up of the titles in view stops, and starts again after 5 s of nothing pressed. */
    private void keyForWarm() {
        lastKeyAt = System.currentTimeMillis();
        warmer.stopIdle();
        later.removeCallbacks(warmIdle);
        later.postDelayed(warmIdle, WARM_IDLE_MS);
    }

    /**
     * Nothing pressed for 5 s on the main page, all of it drawn: the first titles of each row in view, then the
     * watchlist and the liked titles, are queued to be looked up ahead (WARM_MOST at most, one step a second).
     */
    private void warmIdle() {
        if (page == null || deep() || mode != MOVIES || Charts.kid) return;
        if (System.currentTimeMillis() - lastKeyAt < WARM_IDLE_MS - 50) return;
        if (fresh && body.getChildCount() == 0) return;
        android.graphics.Rect seen = new android.graphics.Rect();
        Map<Object, Integer> perRow = new HashMap<>();
        for (View v : items) {
            if (!(v.getTag() instanceof String[]) || !v.getLocalVisibleRect(seen)) continue;
            Object grid = v.getTag(R.id.still_id);
            Integer n = perRow.get(grid);
            if (n != null && n >= 10) continue;
            perRow.put(grid, n == null ? 1 : n + 1);
            String[] t = (String[]) v.getTag();
            if (t.length > 4 && !doneWarming(t[3])) warmer.addIdle(t[3], t, WARM_MOST);
        }
        for (int flag : new int[]{Library.WATCHLIST, Library.LIKED}) {
            List<String[]> own = Library.list(a.prefs(), flag);
            for (int i = 0; i < own.size() && i < 10; i++)
                if (!doneWarming(own.get(i)[3])) warmer.addIdle(own.get(i)[3], own.get(i), WARM_MOST);
        }
        pumpWarm();
    }

    /** The page closed: nothing more is looked up ahead. */
    private void stopWarming() {
        warmer.clear();
        later.removeCallbacks(warmPump);
        later.removeCallbacks(warmIdle);
    }

    /** The remakes' titles that the title's page shows as pictures, or null when that row is not shown. */
    private static List<String[]> remakesRow(Connections.Facts f, String[] item) {
        Connections.Connection r = f == null ? null : f.of(Connections.REMAKE);
        List<String[]> list = r == null ? null : Connections.knownTitles(r.key, Charts.kid);
        return list != null && hasOther(list, item[3]) ? list : null;
    }

    /** Everything of the connections the page would show, in a few words: equal means no redraw is needed. */
    private static String connsKey(Connections.Facts f, String[] item) {
        List<String[]> remakes = remakesRow(f, item);
        StringBuilder k = new StringBuilder();
        for (Connections.Connection c : Connections.shown(f, Charts.kid, remakes != null)) k.append(c.key).append(',');
        if (remakes != null) for (String[] t : remakes) k.append('|').append(t[3]);
        return k.toString();
    }

    /** The cards drawn since `from`: this title's marked "This one", an original "Original". */
    private void markRow(int from, String[] item) {
        for (int k = from; k < items.size(); k++) {
            View v = items.get(k);
            if (!(v.getTag() instanceof String[])) continue;
            String[] t = (String[]) v.getTag();
            if (item != null && item[3].equals(t[3])) markThisOne(v);
            else if (Connections.isOriginal(t)) badge(v, "Original");
        }
    }

    /** The page of a connection's list ("Same source: Dune (novel)"): its titles in release order. */
    private static final String CONNECTION = "connection";

    /** Opens a connection's list on a page like a collection's (Back and the kept place work the same way). */
    private void openConnection(final Connections.Connection c) {
        push();
        personName = c.label.startsWith(Connections.THREAD_WORDS) ? c.label.substring(Connections.THREAD_WORDS.length()) : c.label;
        personId = c.key;
        personRole = CONNECTION;
        personInfo = null;
        final int[] asked = {COLLECTION, 0};
        detail = asked;
        detailKind = 0;
        detailList = Connections.knownTitles(c.key, Charts.kid);
        listTitle = personName;
        listNote = "Connection";
        render();
        if (detailList != null) return;
        final SharedPreferences p = a.prefs();
        final boolean kid = Charts.kid;
        fetchConnection(asked, c.key, p, kid);
    }

    /** Fetches a connection's titles for page `asked` off the main thread (null from Connections: not reached). */
    private void fetchConnection(final int[] asked, final String key, final SharedPreferences p, final boolean kid) {
        refetch.put(asked, () -> fetchConnection(asked, key, p, kid));
        Ui.work(() -> {
            List<String[]> got = Connections.titlesOf(p, key, kid);
            final List<String[]> list = got == null ? FAILED : got;
            a.runOnUiThread(() -> listCame(asked, list, null, false));
        });
    }

    /** A connection's page: its words, how many titles, then every title as pictures in release order. */
    private void renderConnection() {
        TextView name = text(personName, 28, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        name.setPadding(px(2), px(6), 0, 0);
        body.addView(name);
        int films = 0, shows = 0;
        if (detailList != null) for (String[] t : detailList) if (Charts.isSeries(t)) shows++; else films++;
        TextView meta = text("In release order" + (detailList == null || detailList.isEmpty() ? ""
                : "   \u00B7   " + films + (films == 1 ? " film" : " films") + (shows > 0 ? ", " + shows + " series" : "")), 13, 0xCCFFFFFF);
        meta.setPadding(px(2), px(4), 0, 0);
        body.addView(meta);
        if (detailList == null || detailList.isEmpty()) {
            listWait("Loading\u2026", "Nothing from here is on your services.", 24);
            return;
        }
        heading("IN RELEASE ORDER", detailList.size() + (detailList.size() == 1 ? " title" : " titles"), null);
        int from = items.size();
        stills(detailList, "set_conn_" + personId, Connections.MOST);
        markRow(from, null);
    }

    /** The connection lists asked for by a series' page (main thread only): asked once a run. */
    private final java.util.Set<String> connListsAsked = new java.util.HashSet<>();

    /**
     * A series' page opened from a title in it: after its own sections, the title's versions in other languages
     * (Drishyam in Hindi, Papanasam), its remakes and its spin-offs, those not shown above, each only when there
     * are some. Lists not matched yet are asked for and the page is drawn again once when they come.
     */
    private void connectedSections(String imdb, List<String[]> above) {
        final Connections.Facts f = imdb == null || imdb.isEmpty() ? null : Connections.known(imdb);
        if (f == null) return;
        java.util.Set<String> used = new java.util.HashSet<>();
        for (String[] t : above) used.add(t[3]);
        String[][] parts = {{"versions:", "OTHER LANGUAGE VERSIONS"}, {"remakes:", "REMAKES"}, {"spinoffs:", "SPIN-OFFS"}};
        final List<String> missing = new ArrayList<>();
        for (String[] part : parts) {
            List<String[]> wanted = part[0].equals("versions:") ? f.versions : part[0].equals("spinoffs:") ? f.spinoffs : f.remakes;
            if (wanted.isEmpty() || part[0].equals("remakes:") && wanted.size() < 2) continue;
            String key = part[0] + imdb;
            List<String[]> list = Connections.knownTitles(key, Charts.kid);
            if (list == null) {
                if (connListsAsked.add(key)) missing.add(key);
                continue;
            }
            List<String[]> some = new ArrayList<>();
            for (String[] t : list) if (used.add(t[3])) some.add(t);
            if (some.isEmpty()) continue;
            heading(part[1], some.size() + (some.size() == 1 ? " title" : " titles"), null);
            int from = items.size();
            stills(some, "set_" + key, 10);
            markRow(from, null);
        }
        if (missing.isEmpty()) return;
        final int[] asked = detail;
        final SharedPreferences p = a.prefs();
        Ui.work(() -> {
            boolean any = false;
            for (String key : missing) {
                List<String[]> got = Connections.titlesOf(p, key, Charts.kid);
                any |= got != null && !got.isEmpty();
            }
            final boolean redraw = any;
            a.runOnUiThread(() -> {
                if (redraw && detail == asked && open == null) render();
            });
        });
    }

    /** True when `titles` has one other than `id`. */
    static boolean hasOther(List<String[]> titles, String id) {
        for (String[] t : titles) if (!t[3].equals(id)) return true;
        return false;
    }

    private static boolean familyStudio(String id) {
        for (String[] s : Franchise.STUDIOS) if (s[0].equals(id)) return "1".equals(s[2]);
        return false;
    }

    /** "Series" or "Studio": what a collection is, in words. */
    private static String kindWord(String[] c) {
        return Franchise.word(c);
    }

    /** The title whose page this is, in its own series row: marked "This one", and OK on it does nothing. */
    private void markThisOne(View card) {
        card.setTag((Runnable) () -> { });
        badge(card, "This one");
    }

    /** A small white label on a card's picture, at its top left ("This one", "Original"). */
    private void badge(View card, String words) {
        if (!(card instanceof ViewGroup) || !(((ViewGroup) card).getChildAt(0) instanceof FrameLayout)) return;
        TextView badge = text(words, 11, 0xFF16161C);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setPadding(px(7), px(2), px(7), px(2));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(8));
        g.setColor(0xF2FFFFFF);
        badge.setBackground(g);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        bl.setMargins(px(6), px(6), 0, 0);
        ((FrameLayout) ((ViewGroup) card).getChildAt(0)).addView(badge, bl);
    }

    /** Opens a collection's page straight from the search. */
    /** From the search: a smart list ("Best animated films") as an Encore list page, opened on Encore if need be. */
    void openSmartNow(String heading, String note, java.util.concurrent.Callable<List<String[]>> load) {
        if (page == null) {
            forgetKept(MOVIES);
            showBare(MOVIES);
        }
        if (page != null) openFetched(-6, heading, note, null, null, true, load);
    }

    void openCollectionNow(String[] c) {
        if (page == null) {
            forgetKept(MOVIES);
            showBare(MOVIES);
        }
        if (page != null) openCollection(c);
    }

    /**
     * Opens a collection's page, `c` = {kind, Wikidata id, name}. It uses the person fields (its name, id and kind
     * in personName, personId, personRole), so Back and the kept place work as for a person's page.
     */
    private void openCollection(final String[] c) {
        openCollection(c, null, null, "");
    }

    /**
     * From a title's series row: when the series is part of a bigger one (The Dark Knight Trilogy, of Batman), the
     * bigger one's page opens with this series first and the rest in its own groups.
     */
    private void openCollection(final String[] c, String[] item) {
        Franchise.Links sets = item == null || info == null ? null : Franchise.knownLinks(Franchise.linksKey(info.imdbId, item[3]));
        String[] wide = sets == null ? null : sets.also();
        String from = info == null ? "" : info.imdbId;
        if (wide != null && sets.row() != null && sets.row()[1].equals(c[1])) openCollection(wide, c, Franchise.knownTitles(c[1]), from);
        else openCollection(c, null, null, from);
    }

    /**
     * Opens collection `c`'s page; `lead` (a series in it, with its titles) is shown first when not null. `from`
     * is the IMDb id of the title it was opened from ("" if none): its remakes and spin-offs end the page.
     */
    private void openCollection(final String[] c, String[] lead, List<String[]> leadTitles, String from) {
        push();
        personName = c[2];
        personId = c[1];
        personRole = c[0];
        // The series shown first rides in the person's fields, which Back and the kept place carry: {kind, id, name}.
        // The fourth field is the IMDb id of the title it was opened from.
        personInfo = lead == null || leadTitles == null ? (from.isEmpty() ? null : new String[]{"", "", "", from})
                : new String[]{lead[0], lead[1], lead[2], from};
        final int[] asked = {COLLECTION, 0};
        detail = asked;
        detailKind = 0;
        detailList = null;
        listTitle = c[2];
        listNote = kindWord(c);
        render();
        final SharedPreferences p = a.prefs();
        Ui.work(() -> {
            List<String[]> got = Franchise.titlesOf(p, c, from);
            final List<String[]> list = Franchise.forViewer(got == null ? new ArrayList<String[]>() : got, Charts.kid);
            a.runOnUiThread(() -> listCame(asked, list, null, false));
        });
    }

    /** A collection's page: its name, what it is and how many titles, Follow, then every title as pictures. */
    private void renderCollection() {
        if (CONNECTION.equals(personRole)) {
            renderConnection();
            return;
        }
        final SharedPreferences p = a.prefs();
        final String[] c = {personRole, personId, personName};
        final boolean studio = Franchise.STUDIO.equals(c[0]);
        TextView name = text(personName, 28, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        name.setPadding(px(2), px(6), 0, 0);
        body.addView(name);
        int films = 0, shows = 0;
        if (detailList != null) for (String[] t : detailList) if (Charts.isSeries(t)) shows++; else films++;
        String facts = (studio ? "Studio   \u00B7   newest first" : kindWord(c) + "   \u00B7   in release order")
                + (detailList == null ? "" : "   \u00B7   " + films + (films == 1 ? " film" : " films") + (shows > 0 ? ", " + shows + " series" : ""));
        TextView meta = text(facts, 13, 0xCCFFFFFF);
        meta.setPadding(px(2), px(4), 0, 0);
        body.addView(meta);
        // Following a collection puts a few of its newest titles with those from the people followed.
        final boolean on = Franchise.follows(p, c[1]);
        LinearLayout acts = new LinearLayout(a);
        acts.setPadding(px(2), px(14), 0, px(4));
        acts.addView(button(on ? "\u2713  Following" : "+  Follow", on, () -> {
            if (!Franchise.toggleFollow(p, c)) {
                a.notice("You follow " + Franchise.MAX_FOLLOWED + " series and studios, the most. Unfollow one first.");
                return;
            }
            Charts.refreshPeople(a);
            render();
        }));
        body.addView(acts);
        if (detailList == null || detailList.isEmpty()) {
            TextView wait = text(detailList == null ? "Loading\u2026" : "No titles found here.", 14, 0xB3FFFFFF);
            wait.setPadding(px(2), px(24), 0, 0);
            body.addView(wait);
            return;
        }
        if (studio) {
            heading("NEWEST FIRST", detailList.size() + (detailList.size() == 1 ? " title" : " titles"), null);
            stills(detailList, "set_" + c[1], Franchise.MOST);
            return;
        }
        // In sections: the series it was opened from, then each series inside it, then the rest; release order in each.
        String[] lead = personInfo;
        List<String[]> leadTitles = lead == null ? null : Franchise.forViewer(Franchise.knownTitles(lead[1]), Charts.kid);
        List<Object[]> parts = Franchise.sections(detailList, lead, leadTitles, "Other films and series");
        for (int k = 0; k < parts.size(); k++) {
            @SuppressWarnings("unchecked") List<String[]> some = (List<String[]>) parts.get(k)[1];
            String words = (String) parts.get(k)[0];
            heading(words.isEmpty() ? "IN RELEASE ORDER" : words.toUpperCase(Locale.US), some.size() + (some.size() == 1 ? " title" : " titles"), null);
            stills(some, "set_" + c[1] + "_" + k, parts.size() == 1 ? Franchise.MOST : 10);
        }
        connectedSections(lead == null ? "" : lead[3], detailList);
    }

    /** A row that scrolls sideways inside the page; returns the row to put things in. */
    private LinearLayout sideways() {
        android.widget.HorizontalScrollView hs = Kit.glidingStrip(a);
        LinearLayout row = new LinearLayout(a);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(2), px(4), px(30), px(8));
        hs.addView(row);
        body.addView(hs);
        return row;
    }

    /** Quiet glass at rest: a capsule (`radiusPx` < 0) or a card. */
    private android.graphics.drawable.GradientDrawable rest(float radiusPx) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x30FFFFFF, 0x1CFFFFFF});
        g.setCornerRadius(radiusPx < 0 ? px(200) : radiusPx);
        g.setStroke(Math.max(1, px(0.75f)), 0x3DFFFFFF);
        return g;
    }

    /** The wide Play of a title's page: a play mark and a few words. */
    private View playWide(String words, final Runnable press) {
        final LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(px(22), 0, px(26), 0);
        b.setFocusable(true);
        b.setTag(press);
        b.setBackground(rest(-1));
        ImageView mark = new ImageView(a);
        mark.setImageDrawable(new Glyph(Glyph.PLAY, 0xFFFFFFFF));
        b.addView(mark, new LinearLayout.LayoutParams(px(18), px(18)));
        TextView t = text(words, 15, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setPadding(px(10), 0, 0, 0);
        b.addView(t);
        b.setOnFocusChangeListener((v, f) -> {
            b.setBackground(f ? lit(b, -1, Ui.FOCUS) : rest(-1));
            b.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        items.add(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(46));
        lp.setMarginEnd(px(14));
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * A round button with a drawn mark and its name always written under it (so Like, Dislike and Watched are
     * seen and used). The circle is what is selected; it turns white and grows.
     */
    private View round(int glyph, final String name, final TextView hint, final Runnable press) {
        final LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        final FrameLayout b = new FrameLayout(a);
        b.setFocusable(true);
        b.setTag(press);
        // Found again by its name after a redraw (its words are under it, outside the button, so keyOf saw none).
        b.setTag(R.id.still_id, "r:" + name);
        b.setContentDescription(name);
        b.setBackground(rest(-1));
        ImageView im = new ImageView(a);
        im.setImageDrawable(new Glyph(glyph, 0xFFFFFFFF));
        b.addView(im, new FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER));
        col.addView(b, new LinearLayout.LayoutParams(px(46), px(46)));
        final TextView caption = text(name, 11, 0x99FFFFFF);
        caption.setGravity(Gravity.CENTER_HORIZONTAL);
        caption.setMaxLines(2);
        caption.setPadding(0, px(7), 0, 0);
        col.addView(caption, new LinearLayout.LayoutParams(px(70), -2));
        b.setOnFocusChangeListener((v, f) -> {
            b.setBackground(f ? lit(b, -1, Ui.FOCUS) : rest(-1));
            b.animate().scaleX(f ? 1.1f : 1f).scaleY(f ? 1.1f : 1f).setDuration(Ui.FOCUS_MS).start();
            caption.setTextColor(f ? 0xFFFFFFFF : 0x99FFFFFF);
        });
        items.add(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(4));
        col.setLayoutParams(lp);
        return col;
    }

    /**
     * A service under Where to Watch: its logo as a small rounded square, then its name and how (included, rent,
     * buy). Quiet and not selectable when its app is missing. A service with no logo is the two lines alone.
     */
    private View offerCard(String name, String icon, String how, final Runnable press) {
        final LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(icon.isEmpty() ? 18 : 12), px(10), px(18), px(10));
        c.setBackground(rest(px(14)));
        if (!icon.isEmpty()) {
            ImageView logo = new ImageView(a);
            logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            // A faint plate until the logo arrives (and if it never does), so the card keeps its shape.
            android.graphics.drawable.GradientDrawable plate = new android.graphics.drawable.GradientDrawable();
            plate.setColor(0x1FFFFFFF);
            logo.setBackground(plate);
            Kit.clip(logo, px(8));
            if (press == null) logo.setImageAlpha(115);       // as quiet as the words beside it (the view's own alpha is the loader's)
            IptvStore.picture(icon, logo, px(36));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(36), px(36));
            il.setMarginEnd(px(12));
            c.addView(logo, il);
        }
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 14, press != null ? 0xFFFFFFFF : 0x80FFFFFF);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        n.setSingleLine(true);
        words.addView(n);
        TextView h = text(press != null ? how : how + "   ·   app not on this TV", 12, press != null ? 0xA6FFFFFF : 0x73FFFFFF);
        h.setSingleLine(true);
        h.setPadding(0, px(2), 0, 0);
        words.addView(h);
        c.addView(words);
        if (press != null) {
            c.setFocusable(true);
            c.setTag(press);
            c.setOnFocusChangeListener((v, f) -> {
                c.setBackground(f ? lit(c, px(14), Ui.FOCUS) : rest(px(14)));
                c.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
            });
            items.add(c);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(12));
        c.setLayoutParams(lp);
        return c;
    }

    /** A person as a round face (initials until the portrait comes), with their name and a second line under it. */
    private View face(String who, String line, final Runnable press) {
        final LinearLayout v = Kit.face(a, who, line);
        final View ring = v.getChildAt(0);
        v.setFocusable(true);
        v.setTag(press);
        v.setOnFocusChangeListener((x, f) -> {
            ring.setBackground(f ? lit(ring, -1, Ui.FOCUS) : null);       // a white ring round the face
            ring.animate().scaleX(f ? 1.1f : 1f).scaleY(f ? 1.1f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        items.add(v);
        return v;
    }

    /** A card of words under About: a heading and the text. Selectable, so the page can be read to its end. */
    private View card(String heading, String words, int widthPx) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(18), px(14), px(18), px(16));
        c.setFocusable(true);
        c.setTag((Runnable) () -> { });
        c.setBackground(rest(px(16)));
        TextView h = text(heading, 15, 0xFFFFFFFF);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(h);
        TextView t = text(words, 13, 0xC7FFFFFF);
        t.setLineSpacing(0f, 1.25f);
        t.setMaxLines(7);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, px(6), 0, 0);
        c.addView(t);
        c.setOnFocusChangeListener((v, f) -> c.setBackground(f ? lit(c, px(16), Ui.FOCUS) : rest(px(16))));
        items.add(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPx, -2);
        lp.setMarginEnd(px(14));
        c.setLayoutParams(lp);
        return c;
    }

    /**
     * True when a where-to-watch link would open in that service's own app on this stick. A plain web link that
     * only the browser or Amazon's link helper would take does not count: the app is not installed.
     */
    private boolean opens(android.content.Intent i) {
        if (i == null) return false;
        android.content.pm.ResolveInfo r = a.getPackageManager().resolveActivity(i, 0);
        if (r == null || r.activityInfo == null) return false;
        String pkg = r.activityInfo.packageName;
        return !"android".equals(pkg) && !"com.amazon.cloud9".equals(pkg) && !"com.amazon.tv.intentsupport".equals(pkg);
    }

    /** The intent a where-to-watch link stands for, limited to an ordinary activity start; null if unreadable. */
    private android.content.Intent offerIntent(String link) {
        try {
            android.content.Intent i = android.content.Intent.parseUri(link, android.content.Intent.URI_INTENT_SCHEME);
            i.setComponent(null);
            i.setSelector(null);
            // Set, not added: a link can carry flags of its own, and one granting access to this app's files
            // (or its clip of files) must never reach the app it opens.
            i.setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setClipData(null);
            return i;
        } catch (Exception e) {
            return null;
        }
    }

    /** A capsule button on a title's page. `on` tints it green: the mark it stands for is set. */
    private View button(String label, final boolean on, Runnable press) {
        return capsule(label, 13, 0xFFFFFFFF, 0f, 16, 8, 20, press, on);
    }

    /** What pill and button share: a focusable capsule of words, tinted green while `on`; `tag` says what OK does. */
    private View capsule(String label, int sp, int color, float spacing, int padX, int padY, float radiusDp, Object tag,
                         final boolean on) {
        final TextView t = text(label, sp, color);
        if (spacing != 0f) t.setLetterSpacing(spacing);
        t.setSingleLine(true);
        t.setPadding(px(padX), px(padY), px(padX), px(padY));
        t.setFocusable(true);
        t.setTag(tag);
        final Runnable paint = () -> {
            if (t.isFocused()) {
                t.setBackground(lit(t, -1, on ? Ui.GREEN : Ui.FOCUS));
                return;
            }
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(px(radiusDp));
            int tint = Ui.GREEN & 0x00FFFFFF;
            g.setColor(on ? 0x33000000 | tint : 0x1FFFFFFF);
            g.setStroke(px(1), on ? 0x80000000 | tint : 0x33FFFFFF);
            t.setBackground(g);
        };
        t.setOnFocusChangeListener((v, f) -> paint.run());
        paint.run();
        items.add(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(10));
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * From the IPTV player: a director's or actor's page, opened on Watch Next. `who` is {name, role, id}. Back
     * from it goes back to the IPTV title page (see backToIptv).
     */
    void openPersonFromOutside(String[] who) {
        if (page == null) forgetKept(MOVIES);
        if (who == null || who.length < 3) return;
        if (page == null) show(MOVIES, false);
        if (page == null) return;
        likeForIptv = null;
        openPerson(who);
        iptvUnder = backs.isEmpty() ? null : backs.get(backs.size() - 1);   // what openPerson stepped from
        wayHint();                               // the header now says where Back leads
    }

    /**
     * From the IPTV player's "More in Encore" card: the More like page for its title `t` (Watch Next's entry),
     * opened on Encore. Back from that page goes back to the IPTV title page (see backToIptv).
     */
    void openLikeFromOutside(String[] t) {
        if (t == null || t.length < 5 || t[3] == null || t[4] == null) return;
        if (!Extras.on(a.prefs(), "x_similar") || Charts.kid || Profiles.kid(a)) return;
        if (page == null) forgetKept(MOVIES);
        if (page == null) show(MOVIES, false);
        if (page == null) return;
        likeForIptv = t;
        iptvUnder = null;
        moreLike(t);
    }

    /**
     * From the IPTV player: a title's own Encore page. `item` is Watch Next's entry for it ({title, year, tomato,
     * id, country, ...}). Back from it goes back to the IPTV title page (see backToIptv).
     */
    void openTitleFromOutside(String[] item) {
        if (item == null || item.length < 5 || item[0] == null || item[3] == null || item[4] == null) return;
        if (page == null) forgetKept(MOVIES);
        if (page == null) show(MOVIES, false);
        if (page == null) return;
        likeForIptv = null;
        personNext = false;
        openTitle(item);
        iptvUnder = backs.isEmpty() ? null : backs.get(backs.size() - 1);   // what openTitle stepped from
        wayHint();                               // the header now says where Back leads
    }

    /**
     * From the IPTV player: a collection's page (`c` = {kind, Wikidata id, name}, as Franchise gives) or a
     * connection's list (`c` = {CONNECTION_MARK + kind, key, label}, from Connections). Back from it goes back to
     * the IPTV title page (see backToIptv).
     */
    void openCollectionFromOutside(String[] c) {
        if (c == null || c.length < 3 || c[0] == null || c[1] == null || c[2] == null || c[1].isEmpty()) return;
        if (Charts.kid || Profiles.kid(a)) return;                  // a child's title page shows neither row
        if (page == null) forgetKept(MOVIES);
        if (page == null) show(MOVIES, false);
        if (page == null) return;
        likeForIptv = null;
        if (c[0].startsWith(CONNECTION_MARK))
            openConnection(new Connections.Connection(c[0].substring(CONNECTION_MARK.length()), c[2], c[1]));
        else openCollection(c);
        iptvUnder = backs.isEmpty() ? null : backs.get(backs.size() - 1);
        wayHint();                               // the header now says where Back leads
    }

    /** In front of a connection's kind in MainActivity.collectionIntent's array: a connection, not a collection. */
    static final String CONNECTION_MARK = "connection:";

    /** Where the IPTV player left one of `mine`: a film or episode begun, or a series' next episode; else null. */
    private IptvStore.Seen iptvLeft(List<Xtream.Item> mine) {
        if (mine == null || mine.isEmpty()) return null;
        List<String> keys = new ArrayList<>();
        for (Xtream.Item x : mine) keys.add(x.key());
        for (IptvStore.Seen s : IptvStore.unfinished(a, 300)) if (keys.contains(s.itemKey)) return s;
        return null;
    }

    /**
     * What Play says for a title begun on Stage: "Resume on Stage · 1h 12m left" for a film, "Resume on Stage ·
     * S1 E3 · 12m left" for an episode, "Next on Stage · S1 E4" for the episode after one watched to its end.
     */
    static String resumeWords(String sub, long pos, long dur) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^S(\\d+)\\s*E(\\d+)").matcher(sub == null ? "" : sub);
        String ep = m.find() ? "S" + m.group(1) + " E" + m.group(2) : "";
        if (pos == IptvStore.UP_NEXT) return ep.isEmpty() ? "Next episode on Stage" : "Next on Stage   ·   " + ep;
        return "Resume on Stage   ·   " + (ep.isEmpty() ? "" : ep + "   ·   ") + IptvActivity.shortLeft(Math.max(0, dur - pos)) + " left";
    }

    /** The title whose More like page the IPTV player asked for, until that page opens (openFetched). */
    private String[] likeForIptv;
    /** The page under that More like page (or person page): Back onto it goes back to the IPTV player instead. */
    private Object[] iptvUnder;

    /** Back from the More like or person page the IPTV player opened: Encore steps back as usual, and IPTV comes back in front. */
    private void backToIptv() {
        if (iptvUnder == null || backs.isEmpty() || backs.get(backs.size() - 1) != iptvUnder) return;
        iptvUnder = null;
        // An ordinary start of the IPTV screens, with nothing attached: they come back as they were left.
        a.startActivity(new android.content.Intent(a, IptvActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Opens one of the viewer's own lists (the watchlist, liked, watched) as a page, from anywhere. */
    void openList(int which) {
        if (page == null) {
            forgetKept(MOVIES);
            show(MOVIES, false);
        }
        if (page != null) openDetail(new int[]{-1, which});
    }

    /** For checking from a computer: opens one of the viewer's own pages (-7 taste, -8 year, -9 share). */
    void showOwn(int which, int part) {
        if (page == null) {
            forgetKept(MOVIES);
            show(MOVIES, false);
        }
        if (page != null) openDetail(new int[]{which, part});
    }

    /** The line at the top of a page: its name in white, a quieter note, and what Back does at the right. */
    private void pageHead(String kind, String note, String hint) {
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(2), px(8), 0, px(10));
        TextView k = text(kind, 15, 0xFFFFFFFF);
        k.setLetterSpacing(0.18f);
        head.addView(k);
        head.addView(text("  ·  " + note, 13, 0xA6FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text(hint, 11, 0x99FFFFFF));
        body.addView(head);
        body.addView(rule(0x59FFFFFF, 0));
    }

    /** A small heading inside a page: quiet capitals. */
    private TextView caption(String s) {
        TextView l = text(s, 11, 0xB3FFFFFF);
        l.setLetterSpacing(0.14f);
        return l;
    }

    /** A plain sheet of glass behind a group of numbers. */
    private android.graphics.drawable.Drawable card() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(14));
        g.setColor(0x1AFFFFFF);
        g.setStroke(px(1), 0x2EFFFFFF);
        return g;
    }

    /** Adds the titles in a watchlist code to this watchlist, leaving out any already watched or saved. */
    private void importCode(String code) {
        final List<String> ids = Taste.decode(code);
        if (ids.isEmpty()) {
            a.notice("That is not a watchlist code. It starts with WN1.");
            return;
        }
        a.notice("Looking up " + ids.size() + (ids.size() == 1 ? " title…" : " titles…"));
        Ui.work(() -> {
            List<String[]> got = null;
            try {
                got = Charts.byIds(a.prefs(), ids);
            } catch (Exception e) {
                Log.w(TAG, "import failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> found = got;
            a.runOnUiThread(() -> {
                if (found == null) {
                    a.notice("Could not look the titles up. Check the connection and try again.");
                    return;
                }
                SharedPreferences p = a.prefs();
                int added = 0;
                for (String[] t : found) {
                    if ((Library.flags(p, t[3]) & (Library.WATCHLIST | Library.WATCHED)) != 0) continue;
                    Library.toggle(p, t, t[6], Library.WATCHLIST);
                    added++;
                }
                a.notice(added == 0 ? "Nothing new: those titles are already saved or watched"
                        : "Added " + added + (added == 1 ? " title" : " titles") + " to your watchlist");
                if (added > 0) Charts.refreshPicks(a);
                if (page != null && open == null) render();
            });
        });
    }

    /** For checking from a computer: opens the page of the open title's first listed person. */
    void showFirstPerson() {
        if (page == null) return;
        if (open == null) {                      // no title open: the first title's page, then its first person
            personNext = true;
            showFirstTitle();
            return;
        }
        if (info == null) {                      // its details are still coming
            personNext = true;
            return;
        }
        if (!info.people.isEmpty()) openPerson(info.people.get(0));
    }

    /** For checking: once the open title's details arrive, its first person's page opens. */
    private boolean personNext;

    /** For checking from a computer: opens a mood's five picks. */
    void showMood(int which) {
        if (page != null) openDetail(new int[]{-3, which});
    }

    /** For checking from a computer: opens the first title's page. */
    void showFirstTitle() {
        if (page == null) return;
        for (View v : items) {
            if (v.getTag() instanceof String[]) {
                openTitle((String[]) v.getTag());
                return;
            }
        }
    }

    /** For checking from a computer: opens the first service's "See all" page. */
    void showFirstDetail() {
        if (page != null) openDetail(new int[]{Charts.mainCountry(a.prefs()), 0});
    }

    private String searched = "";
    /** A fetched list page (more like this, or a person's titles): its heading, note, and the person if any. */
    private String listTitle = "", listNote = "", personName = "", personId = "", personRole = "";
    /** The person whose page is showing: {name, portrait, year of birth, biography}; null until fetched. */
    private String[] personInfo;

    /** Opens a list that is fetched now: titles like one (`mode` -6) or a person's titles (-5). */
    /** Opens a person's own page; `who` is {name, role, id at the source}. */
    private void openPerson(String[] who) {
        push();
        personName = who[0];
        personId = who[2];
        personRole = who[1];
        openFetched(-5, who[0], who[1], null, null, false, null);
    }

    private void openFetched(int mode, String heading, String note, String[] like, String likeGenres) {
        openFetched(mode, heading, note, like, likeGenres, true, null);
    }

    /** A list page of titles fetched now: a person's, More like this, Surprise me, or `load` (a smart list) when given. */
    private void openFetched(final int mode, String heading, String note, final String[] like, final String likeGenres, boolean push,
                             final java.util.concurrent.Callable<List<String[]>> load) {
        if (push) push();
        // The More like page the IPTV player asked for: what it was opened on is where Back leaves Encore.
        if (push && like != null && like == likeForIptv) {
            iptvUnder = backs.isEmpty() ? null : backs.get(backs.size() - 1);
            wayHint();                               // the header now says where Back leads
            likeForIptv = null;
        }
        final int[] asked = {mode, 0};
        detail = asked;
        detailKind = 0;
        detailList = null;
        listTitle = heading;
        listNote = note;
        personInfo = null;
        render();
        fetchList(asked, mode, personId, like, likeGenres, load);
    }

    /** Fetches the titles of list page `asked` (see openFetched) off the main thread; asked again by OK on a failure. */
    private void fetchList(final int[] asked, final int mode, final String person, final String[] like, final String likeGenres,
                           final java.util.concurrent.Callable<List<String[]>> load) {
        refetch.put(asked, () -> fetchList(asked, mode, person, like, likeGenres, load));
        Ui.work(() -> {
            List<String[]> got = null;
            String[] who = null;
            try {
                got = load != null ? load.call() : mode != -6 ? Charts.byPerson(a.prefs(), person, 60)
                        : like == null ? Charts.surprise(a.prefs()) : Charts.like(a.prefs(), like, likeGenres);
            } catch (Exception e) {
                Log.w(TAG, "list failed: " + e.getClass().getSimpleName());
            }
            try {
                if (mode == -5) who = Charts.person(a.prefs(), person);
            } catch (Exception e) {
                Log.w(TAG, "person failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> list = got == null ? FAILED : got;
            final String[] whoIs = who;
            a.runOnUiThread(() -> listCame(asked, list, whoIs, true));
        });
    }

    /**
     * The titles for list page `asked` came (`who` too, the person's own facts, when `withWho`). Shown if that page
     * is the one open; and kept in its Back entry when a page was opened over it meanwhile, or Back brought it back
     * as it was pushed, saying "Loading" for good.
     */
    private void listCame(int[] asked, List<String[]> list, String[] who, boolean withWho) {
        for (Object[] s : backs) {
            if (s[4] != asked || s[5] != null) continue;
            s[5] = list;
            if (withWho && s[12] == null) s[12] = who;
        }
        if (detail != asked) return;
        if (withWho) personInfo = who;
        detailList = list;
        if (open == null) render();
    }

    /**
     * What a list page says while it has no titles: `waiting` before they come, `none` when there are none, and
     * when they could not be fetched a button that says so, where OK asks again (an empty list read as "nothing
     * here", which was not true, and Back then the same button again was the only way to retry).
     */
    private void listWait(String waiting, String none, int topDp) {
        final int[] asked = detail;
        final Runnable again = detailList == FAILED && asked != null ? refetch.get(asked) : null;
        if (again == null) {
            TextView wait = text(detailList == null ? waiting : detailList == FAILED ? "Couldn't reach the catalogue. Press Back and try again." : none, 14, 0xB3FFFFFF);
            wait.setPadding(px(2), px(topDp), 0, 0);
            body.addView(wait);
            return;
        }
        LinearLayout row = new LinearLayout(a);
        row.setPadding(px(2), px(topDp), 0, 0);
        View retry = button("Couldn't reach the catalogue. Press OK to try again", false, () -> {
            if (detail != asked || detailList != FAILED) return;
            detailList = null;
            render();
            again.run();
        });
        row.addView(retry);
        body.addView(row);
        if (firstFocus == null) firstFocus = retry;
    }

    /**
     * A person's own page: portrait, name, what they do and when they were born, a short biography, a Follow
     * button, then their films and their series as separate lists, most popular first.
     */
    private void renderPerson() {
        final SharedPreferences p = a.prefs();
        LinearLayout top = new LinearLayout(a);
        top.setPadding(px(2), px(6), 0, 0);
        ImageView face = new Art(a);
        face.setScaleType(ImageView.ScaleType.CENTER_CROP);
        face.setBackgroundColor(0x1FFFFFFF);
        Kit.clip(face, px(10));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(px(132), px(176));
        fl.setMarginEnd(px(28));
        top.addView(face, fl);
        if (personInfo != null && !personInfo[1].isEmpty()) loadImage(personInfo[1], face, px(132));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        top.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(top);

        TextView name = text(personInfo != null && !personInfo[0].isEmpty() ? personInfo[0] : personName, 28, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        col.addView(name);
        int films = 0, shows = 0;
        if (detailList != null) for (String[] t : detailList) if (t[3].startsWith("ts")) shows++; else films++;
        // Only the parts there are, so a missing role leaves no stray dot in front of "born".
        List<String> parts = new ArrayList<>();
        if (!"Following".equals(personRole) && !personRole.isEmpty()) parts.add(personRole);
        if (personInfo != null && !personInfo[2].isEmpty()) parts.add("born " + personInfo[2]);
        if (detailList != null && detailList != FAILED) parts.add(films + (films == 1 ? " film" : " films") + ", " + shows + " series");
        String facts = TextUtils.join("   \u00B7   ", parts);
        TextView meta = text(facts, 13, 0xCCFFFFFF);
        meta.setPadding(0, px(4), 0, 0);
        col.addView(meta);
        // Following a person puts a few of their titles in For You.
        final boolean on = Charts.follows(p, personId);
        LinearLayout acts = new LinearLayout(a);
        acts.setPadding(0, px(14), 0, 0);
        acts.addView(button(on ? "\u2713  Following" : "+  Follow", on, () -> {
            if (!Charts.follows(p, personId) && Charts.followed(p).size() >= Charts.MAX_FOLLOWED) {
                a.notice("You follow " + Charts.MAX_FOLLOWED + " people, the most. Unfollow someone first.");
                return;
            }
            Charts.toggleFollow(p, personName, personId, followRole(p));
            Charts.refreshPeople(a);
            render();
        }));
        col.addView(acts);
        if (personInfo != null && !personInfo[3].isEmpty()) {
            TextView about = text(personInfo[3], 13, 0xE6FFFFFF);
            about.setLineSpacing(0f, 1.3f);
            about.setMaxLines(4);
            about.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(px(640), -2);
            al.topMargin = px(14);
            col.addView(about, al);
        }
        if (detailList == null || detailList.isEmpty()) {
            listWait("Loading\u2026", "No titles found here.", 24);
            return;
        }
        for (boolean series : new boolean[]{false, true}) {
            List<String[]> part = new ArrayList<>();
            for (String[] t : detailList) if (t[3].startsWith("ts") == series) part.add(t);
            if (part.isEmpty()) continue;
            heading(series ? "SERIES" : "FILMS", part.size() + (part.size() == 1 ? " title" : " titles"), null);
            stills(part, (series ? "person_s_" : "person_f_") + personId, 10);      // pictures, as in the rest of Watch Next
        }
    }

    // ---- the people and collections followed -------------------------------------------------------------------

    /** The page listing everyone followed, with a Following switch each (see renderManage). */
    private static final int MANAGE = -11;
    /** Who the people row showed on this visit ({name, id, collection or null}), and who was let go from it here. */
    private List<Object[]> followShown;
    private final java.util.Set<String> unfollowedHere = new java.util.HashSet<>();
    /** Everyone on the Manage page, as it was when opened: one let go stays, so it can be followed again in place. */
    private List<Object[]> manageList;
    private final android.os.Handler later = new android.os.Handler(android.os.Looper.getMainLooper());
    /** Several switches in a row ask for the followed people's titles once, a moment after the last. */
    private final Runnable peopleRefresh = this::refreshPeople;

    private void refreshPeople() {
        Charts.refreshPeople(a);
    }

    /** The people followed, then the series and studios: {name, id, collection or null}. */
    private List<Object[]> followEntries() {
        List<Object[]> now = new ArrayList<>();
        SharedPreferences p = a.prefs();
        if (!Extras.on(p, "x_people")) return now;
        // A person's role ("Actor", "Director") when the follow kept one; older follows have none.
        for (String[] f : Charts.followed(p)) now.add(new Object[]{f[0], f[1], null, f.length > 2 ? f[2] : ""});
        if (!Charts.kid) for (String[] c : Franchise.followed(p)) now.add(new Object[]{c[2], c[1], c});
        return now;
    }

    /** How many faces the people card shows, overlapping, before its words. */
    static final int CARD_FACES = 4;

    /**
     * The people card: one line instead of every face at once. A few small overlapping faces, "People you
     * follow · 19" and what OK does; OK opens the page of them all, where each is followed or let go.
     */
    private void followCard(List<Object[]> entries) {
        final LinearLayout card = new LinearLayout(a);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(16), px(10), px(20), px(10));
        card.setFocusable(true);
        card.setClipChildren(false);
        card.setTag((Runnable) this::openManage);
        LinearLayout stack = new LinearLayout(a);
        stack.setClipChildren(false);
        final List<View> faces = new ArrayList<>();
        final List<String> ids = new ArrayList<>();
        int people = 0, sets = 0;
        for (Object[] e : entries) {
            if (!following((String) e[1], (String[]) e[2])) continue;
            if (e[2] == null) people++;
            else sets++;
            if (stack.getChildCount() >= CARD_FACES) continue;
            FrameLayout f = Kit.circle(a, (String) e[0], 11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(40), px(40));
            if (stack.getChildCount() > 0) lp.setMarginStart(-px(12));       // each a little over the one before
            stack.addView(f, lp);
            if (e[2] == null) {
                faces.add(f);
                ids.add((String) e[1]);
            }
        }
        if (stack.getChildCount() > 0) card.addView(stack);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(stack.getChildCount() > 0 ? 14 : 0), 0, 0, 0);
        TextView n = text("Manage who you follow  ›", 15, 0xFFFFFFFF);          // the heading above already counts them
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        n.setSingleLine(true);
        words.addView(n);
        TextView t = text("See them all, follow or unfollow", 12, 0xA6FFFFFF);
        t.setSingleLine(true);
        t.setPadding(0, px(3), 0, 0);
        words.addView(t);
        card.addView(words);
        card.setBackground(rest(px(16)));
        card.setOnFocusChangeListener((v, f) -> card.setBackground(f ? lit(card, px(16), Ui.FOCUS) : rest(px(16))));
        items.add(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(2), px(12), 0, px(2));
        body.addView(card, lp);
        portraitsInto(faces, ids);
    }

    /** A small name over a row inside a section ("New from people you follow"), as pictureBlock's, not selectable. */
    private View blockName(String name) {
        TextView tn = text(name, 15, 0xFFFFFFFF);
        tn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tn.setSingleLine(true);
        tn.setPadding(px(4), px(18), 0, 0);
        return tn;
    }

    /**
     * Liked and Watched (and Not for me, and You) at the bottom of the page as small tiles of words: a count and
     * the latest title, OK opens the whole list. They were seen already, so they are a press away, not pictures
     * in the way of what is new. `noWatchlist`: a line says how the watchlist fills, as the empty one used to.
     */
    private void historyTiles(boolean noWatchlist) {
        SharedPreferences p = a.prefs();
        LinearLayout row = sideways();
        row.setPadding(px(2), px(12), px(30), px(8));
        int[] flags = Charts.kid ? new int[]{Library.LIKED, Library.WATCHED} : new int[]{Library.LIKED, Library.WATCHED, Library.DISLIKED};
        for (final int flag : flags) {
            List<String[]> l = Library.list(p, flag);
            String sub = l.size() + (l.size() == 1 ? " title" : " titles")
                    + (l.isEmpty() || l.get(0)[0].isEmpty() ? "" : "  ·  " + l.get(0)[0]);
            View t = tile(listName(flag), sub, (Runnable) () -> openDetail(new int[]{-1, flag}));
            ((TextView) ((LinearLayout) t).getChildAt(1)).setMaxWidth(px(300));
            ((TextView) ((LinearLayout) t).getChildAt(1)).setEllipsize(TextUtils.TruncateAt.END);
            row.addView(t);
        }
        row.addView(tile("You", "Your taste, your year", (Runnable) this::openYou));
        if (noWatchlist) {
            TextView none = text("Nothing on your watchlist yet. Open a title and choose Watchlist to keep it near the top.", 12, 0x99FFFFFF);
            none.setPadding(px(4), px(6), 0, 0);
            body.addView(none);
        }
    }

    /** The People heading's count: "2 people, 1 series" (people and series and studios are not one count). */
    private String followedWords(List<Object[]> entries) {
        int people = 0, sets = 0;
        for (Object[] f : entries) {
            if (!following((String) f[1], (String[]) f[2])) continue;
            if (f[2] == null) people++;
            else sets++;
        }
        return people + (people == 1 ? " person" : " people") + (sets == 0 ? "" : ", " + sets + " series or studios");
    }

    private boolean following(String id, String[] set) {
        return set == null ? Charts.follows(a.prefs(), id) : Franchise.follows(a.prefs(), id);
    }

    /**
     * Follows or lets go of a person (`set` null) or a collection. True: followed now; false: let go; null: not
     * followed, as the most already are (said in a notice). The followed people's titles are asked for again a
     * moment after the last switch.
     */
    private Boolean switchFollow(String name, String id, String[] set, String role) {
        SharedPreferences p = a.prefs();
        boolean was = following(id, set);
        if (set == null) {
            if (!was && Charts.followed(p).size() >= Charts.MAX_FOLLOWED) {
                a.notice("You follow " + Charts.MAX_FOLLOWED + " people, the most. Unfollow someone first.");
                return null;
            }
            Charts.toggleFollow(p, name, id, role);
        } else if (!Franchise.toggleFollow(p, set)) {
            a.notice("You follow " + Franchise.MAX_FOLLOWED + " series and studios, the most. Unfollow one first.");
            return null;
        }
        later.removeCallbacks(peopleRefresh);
        later.postDelayed(peopleRefresh, 1500);
        return !was;
    }

    /** The portraits of the people among `faces` (one request for all, kept for the run), put in as they come. */
    private void portraitsInto(final List<View> faces, final List<String> ids) {
        if (ids.isEmpty()) return;
        final int mineGen = renderGen;
        Ui.work(() -> {
            final Map<String, String> got = Charts.portraits(a.prefs(), ids);
            a.runOnUiThread(() -> {
                if (page == null || mineGen != renderGen) return;
                for (int k = 0; k < faces.size() && k < ids.size(); k++) {
                    String u = got.get(ids.get(k));
                    Object ph = faces.get(k).getTag(R.id.icon);
                    if (u != null && !u.isEmpty() && ph instanceof Art) loadImage(u, (Art) ph, px(80));
                }
            });
        });
    }

    /** Manage: everyone followed, each with a Following switch, as a page of its own (Back or Done returns). */
    private void openManage() {
        push();
        detail = new int[]{MANAGE, 0};
        detailList = null;
        listTitle = "People you follow";
        manageList = followEntries();
        render();
    }

    private void renderManage() {
        int people = 0;
        for (Object[] e : manageList) if (e[2] == null) people++;
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(2), px(8), 0, px(10));
        TextView k = text("PEOPLE YOU FOLLOW", 15, 0xFFFFFFFF);
        k.setLetterSpacing(0.18f);
        head.addView(k);
        int sets = manageList.size() - people;
        head.addView(text("  ·  " + people + (people == 1 ? " person" : " people") + (sets == 0 ? "" : ", " + sets
                + (sets == 1 ? " series or studio" : " series and studios")) + "   ·   OK switches   ·   Menu opens their page", 13, 0xA6FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(button("Done", false, this::leaveManage));
        body.addView(head);
        body.addView(rule(0x59FFFFFF, 0));
        if (manageList.isEmpty()) {
            TextView none = text("Nobody followed yet. Open a person's or a series' page and choose Follow.", 14, 0xB3FFFFFF);
            none.setPadding(px(2), px(20), 0, 0);
            body.addView(none);
            return;
        }
        final List<View> faces = new ArrayList<>();
        final List<String> ids = new ArrayList<>();
        // Two to a line, so a long list stays short; Up and Down go line by line.
        LinearLayout line = null;
        for (int i = 0; i < manageList.size(); i++) {
            if (i % 2 == 0) {
                line = new LinearLayout(a);
                line.setPadding(0, px(i == 0 ? 14 : 6), 0, 0);
                body.addView(line);
            }
            Object[] e = manageList.get(i);
            View r = manageRow(e);
            if (i == 0) firstFocus = r;              // the selector starts on the first person, not on Done (a double OK left)
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginEnd(px(12));
            line.addView(r, lp);
            if (e[2] == null) {
                faces.add(r);
                ids.add((String) e[1]);
            }
        }
        if (manageList.size() % 2 == 1) line.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        portraitsInto(faces, ids);
    }

    /** Done on the Manage page: back to where it was opened from, as Back does. */
    private void leaveManage() {
        detail = null;
        place = null;
        if (!backs.isEmpty()) pop();
        render();
    }

    /** A people-row or Manage entry's kept role ("Actor", "Director"), or "" (a collection, or an older follow). */
    static String roleIn(Object[] e) {
        Object role = e.length > 3 ? e[3] : null;
        return role instanceof String ? (String) role : "";
    }

    /**
     * The role to keep when the open person is followed: "Actor" or "Director" from the title they were opened
     * from, else the one a follow already kept (opened from the people row, the page only knows "Following").
     */
    private String followRole(SharedPreferences p) {
        if ("Actor".equals(personRole) || "Director".equals(personRole)) return personRole;
        return Charts.roleOf(p, personId);
    }

    /**
     * What a followed person is on the Manage page: their role when known ("Director", "Actor"), else "Person".
     * Entries are {name, id, collection or null, role or ""}.
     */
    static String personWord(Object[] e) {
        Object role = e.length > 3 ? e[3] : null;
        return role instanceof String && !((String) role).isEmpty() ? (String) role : "Person";
    }

    /** A line of the Manage page: the face, the name and what it is, and the switch; OK turns it off and on. */
    private View manageRow(final Object[] e) {
        final String name = (String) e[0], id = (String) e[1];
        final String[] set = (String[]) e[2];
        final LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(10), px(8), px(14), px(8));
        r.setFocusable(true);
        r.setTag(R.id.still_id, "m:" + id);
        FrameLayout c = Kit.circle(a, name, 15);
        r.setTag(R.id.icon, c.getTag(R.id.icon));
        r.addView(c, new LinearLayout.LayoutParams(px(46), px(46)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(12), 0, px(8), 0);
        TextView n = text(name, 14, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(n);
        words.addView(text(set == null ? personWord(e) : kindWord(set), 11, 0x99FFFFFF));
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView sw = text("", 12, 0xFFFFFFFF);
        sw.setPadding(px(12), px(4), px(12), px(4));
        sw.setSingleLine(true);
        r.addView(sw);
        final Runnable show = () -> {
            boolean on = following(id, set);
            sw.setText(on ? "✓  Following" : "Follow");
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(px(200));
            int tint = Ui.GREEN & 0x00FFFFFF;
            g.setColor(on ? 0x59000000 | tint : 0x1FFFFFFF);
            g.setStroke(px(1), on ? 0xB3000000 | tint : 0x33FFFFFF);
            sw.setBackground(g);
            n.setAlpha(on ? 1f : 0.6f);
        };
        show.run();
        // OK switches in place: the list never moves, and a person let go stays on it to be followed again.
        r.setTag((Runnable) () -> {
            Boolean on = switchFollow(name, id, set, roleIn(e));
            if (on == null) return;
            if (!on) unfollowedHere.add(id);
            show.run();
            a.notice(on ? "Following " + name : "Unfollowed " + name);
        });
        // Menu opens their own page (their films, their biography); Back comes back to this list.
        menuOn.put(r, set == null ? () -> openPerson(new String[]{name, roleIn(e), id}) : () -> openCollection(set));
        r.setBackground(rest(px(14)));
        r.setOnFocusChangeListener((v, f) -> r.setBackground(f ? lit(r, px(14), Ui.FOCUS) : rest(px(14))));
        items.add(r);
        return r;
    }

    /** Opens the "See all" page for a list: its sixty most popular titles, fetched now. */
    private void openDetail(int[] which) {
        push();
        detail = which;
        detailKind = 0;
        detailList = null;
        if (which[0] == -3) {                    // a mood: five picks, fetched now
            render();
            fetchDetail(which, () -> Charts.mood(a.prefs(), which[1]), "mood");
            return;
        }
        if (which[0] < 0) {                      // one of the viewer's own lists: already on the stick
            detailList = Library.list(a.prefs(), which[1]);
            render();
            return;
        }
        render();
        fetchDetail(which, () -> Charts.full(a.prefs(), which[0], Charts.CATS[which[1]]), "full list");
    }

    /** Fetches the titles for See all page `asked` off the main thread, unwatched only; `what` names it in the log. */
    private void fetchDetail(final int[] asked, final java.util.concurrent.Callable<List<String[]>> source, final String what) {
        refetch.put(asked, () -> fetchDetail(asked, source, what));
        Ui.work(() -> {
            List<String[]> got = null;
            try {
                got = Library.unwatched(a.prefs(), source.call());
            } catch (Exception e) {
                Log.w(TAG, what + " failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> list = got == null ? FAILED : got;
            a.runOnUiThread(() -> listCame(asked, list, null, false));
        });
    }

    /** The "See all" page: one list in one country, in four columns. Disliked titles are left out. */
    private void renderDetail() {
        if (detail[0] == -5) {
            renderPerson();
            return;
        }
        if (detail[0] == MANAGE) {
            renderManage();
            return;
        }
        if (Yours.pageName(detail) != null) {
            renderYours();
            return;
        }
        if (detail[0] == COLLECTION) {
            renderCollection();
            return;
        }
        if (detail[0] == -6) {
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(px(2), px(8), 0, px(10));
            TextView k = text(listTitle.toUpperCase(Locale.US), 15, 0xFFFFFFFF);
            k.setLetterSpacing(0.18f);
            head.addView(k);
            head.addView(text("  \u00B7  " + listNote, 13, 0xA6FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(text("Back returns", 11, 0x99FFFFFF));
            body.addView(head);
            body.addView(rule(0x59FFFFFF, 0));
            if (detailList == null || detailList.isEmpty()) {
                listWait("Loading\u2026", "Nothing found.", 20);
                return;
            }
            allPictures(kindChoice(detailList));
            return;
        }
        if (detail[0] == -3) {
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(px(2), px(8), 0, px(10));
            TextView k = text(Charts.MOODS[detail[1]][0].toUpperCase(Locale.US), 15, 0xFFFFFFFF);
            k.setLetterSpacing(0.18f);
            head.addView(k);
            head.addView(text("  \u00B7  five picks", 13, 0xA6FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(text("Back, then the button again, for five more", 11, 0x99FFFFFF));
            body.addView(head);
            body.addView(rule(0x59FFFFFF, 0));
            if (detailList == null || detailList.isEmpty()) {
                listWait("Choosing\u2026", "Nothing to suggest right now. Press Back and try another mood.", 20);
                return;
            }
            // The five as pictures, like every other list (they were a bare column of names and scores).
            allPictures(detailList);
            return;
        }
        if (detail[0] == -2) {
            // Search results.
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(px(2), px(8), 0, px(10));
            TextView k = text("RESULTS", 15, 0xFFFFFFFF);
            k.setLetterSpacing(0.18f);
            head.addView(k);
            head.addView(text("  \u00B7  " + searched, 13, 0xA6FFFFFF), new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(text("Back returns", 11, 0x99FFFFFF));
            body.addView(head);
            body.addView(rule(0x59FFFFFF, 0));
            if (detailList == null || detailList.isEmpty()) {
                TextView wait = text(detailList == null ? "Searching\u2026" : "Nothing found for that. Press Back and try other words.", 14, 0xB3FFFFFF);
                wait.setPadding(px(2), px(20), 0, 0);
                body.addView(wait);
                return;
            }
            allPictures(kindChoice(detailList));
            return;
        }
        if (detail[0] < 0) {
            // The viewer's own list, newest first, without rank numbers.
            List<String[]> still = Library.list(a.prefs(), detail[1]);
            List<String[]> mine = ownList("own" + detail[1], still);
            LinearLayout head = new LinearLayout(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(px(2), px(8), 0, px(10));
            TextView k = text(listName(detail[1]).toUpperCase(Locale.US), 15, 0xFFFFFFFF);
            k.setLetterSpacing(0.18f);
            head.addView(k);
            // The count is of what is on the list now: a title taken off here stays dimmed in its place, uncounted.
            TextView c = text("  \u00B7  " + still.size() + (still.size() == 1 ? " title" : " titles"), 13, 0xA6FFFFFF);
            head.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
            head.addView(text("Back returns", 11, 0x99FFFFFF));
            body.addView(head);
            body.addView(rule(0x59FFFFFF, 0));
            if (mine.isEmpty()) {
                TextView none = text("Nothing here yet. Open a title and use its buttons to add it.", 14, 0xB3FFFFFF);
                none.setPadding(px(2), px(20), 0, 0);
                body.addView(none);
                return;
            }
            omitMark = detail[1];
            leaveAs = "own";
            allPictures(kindChoice(mine));
            leaveAs = null;
            omitMark = 0;
            return;
        }
        String[] cat = Charts.CATS[detail[1]];
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(2), px(8), 0, px(10));
        TextView k = text(cat[1].toUpperCase(Locale.US), 15, 0xFFFFFFFF);
        k.setLetterSpacing(0.18f);
        head.addView(k);
        TextView c = text("  \u00B7  " + Charts.COUNTRIES[detail[0]].toUpperCase(Locale.US) + (cat[3].isEmpty() ? "" : "  \u00B7  " + cat[3]),
                13, 0xA6FFFFFF);
        c.setLetterSpacing(0.08f);
        head.addView(c, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text("Back returns", 11, 0x99FFFFFF));
        body.addView(head);
        body.addView(rule(0x59FFFFFF, 0));
        if (detailList == null || detailList.isEmpty()) {
            listWait("Loading\u2026", "Could not load the list. Press Back and try again.", 20);
            return;
        }
        rankPictures = "top".equals(cat[2]);       // a chart's See all is numbered, 1 to 100
        // Everything not watched or disliked, then a hundred of it: half films, half series where there are both.
        leaveAs = "cat";
        allPictures(kindChoice(pick(detailList, new java.util.HashSet<String>(), Integer.MAX_VALUE), Charts.SEE_ALL));
        leaveAs = null;
        rankPictures = false;
    }

    /** While a page is drawn: the mark its pictures leave out (the list's own), and whether they show their place. */
    private int omitMark;
    private boolean rankPictures;

    /** Which kind a See all page shows: 0 both, 1 films, 2 series. Chosen on the page; a new page starts with both. */
    private int detailKind;
    /** Set by an "All" card for the redraw it asks for: keep the selector at its place (see render). */
    private boolean stayInPlace;

    /**
     * Over a list with both films and series: "All · Films · Series", one press each, the choice ticked. Returns
     * the titles of the chosen kind.
     */
    private List<String[]> kindChoice(List<String[]> all) {
        return kindChoice(all, Integer.MAX_VALUE);
    }

    /**
     * As above, showing `most` titles at the most: "All" is then half films and half series as far as both go, and
     * "Films" or "Series" the first `most` of that kind.
     */
    private List<String[]> kindChoice(List<String[]> all, int most) {
        List<String[]> filmList = new ArrayList<>(), seriesList = new ArrayList<>();
        for (String[] t : all) (Charts.isSeries(t) ? seriesList : filmList).add(t);
        boolean capped = most < Integer.MAX_VALUE;
        List<String[]> both = capped ? Charts.balanced(all, most) : all;
        if (filmList.isEmpty() || seriesList.isEmpty()) return both;
        if (filmList.size() > most) filmList = filmList.subList(0, most);
        if (seriesList.size() > most) seriesList = seriesList.subList(0, most);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(4), px(12), px(4), px(6));        // room for the glass to grow past the pills
        String[] names = {"All  " + both.size(), "Films  " + filmList.size(), "Series  " + seriesList.size()};
        for (int k = 0; k < 3; k++) {
            final int kind = k;
            row.addView(pill((detailKind == k ? "\u2713  " : "") + names[k], (Runnable) () -> {
                detailKind = kind;
                render();
            }));
        }
        // The section bar's glass: it rests under the kind shown and follows the selector along the row.
        glassPills(row, row.getChildAt(Math.max(0, Math.min(2, detailKind))));
        body.addView(row);
        return detailKind == 0 ? both : detailKind == 2 ? seriesList : filmList;
    }

    /** Every title of a list as pictures, as on the main page (no "All" card: this is the whole list). */
    private void allPictures(List<String[]> titles) {
        // A long list scrolls under its own heading: what was drawn so far (the heading, the All / Films / Series
        // buttons) and the details line stay put above the pictures.
        while (body.getChildCount() > 0) {
            View v = body.getChildAt(0);
            body.removeViewAt(0);
            pinned.addView(v);
        }
        aboutHome = pinned;
        stills(titles, titles.size(), null);
        aboutHome = null;
    }

    /** Finds the focused title's trailer and plays it in the YouTube app. */
    private void playTrailer(final String[] item) {
        playVideo(item[0] + " " + item[1] + " official trailer", "the trailer for " + item[0]);
    }

    /** Finds the first video for `words` and plays it in the YouTube app; `what` names it while it is looked up. */
    /** Counts trailer and story presses: only the latest one's video opens. */
    private int videoAsk;

    private void playVideo(final String words, String what) {
        if (status != null) status.setText("Finding " + what + "\u2026");
        final int asked = ++videoAsk;
        final String[] onTitle = open;
        final int[] onList = detail;
        Ui.work(() -> {
            final String address = Charts.youtube(words);
            a.runOnUiThread(() -> {
                showStatus();
                if (page == null || asked != videoAsk) return;
                // Not over something started meanwhile ("Play on Stage", an app) or another page: YouTube used to
                // open on top of the IPTV film just started, which then stopped.
                if (!MainActivity.resumed || open != onTitle || detail != onList) return;
                stayOpen = true;                     // come back to this list after the trailer
                if (!Charts.openYouTube(a, address)) {
                    stayOpen = false;
                    if (status != null) status.setText("YouTube is not installed");
                }
            });
        });
    }

    /** The title that has focus, if it is on screen (not scrolled away). */
    private View focusedTitle() {
        View f = page == null ? null : page.findFocus();
        if (f == null || f.getTag() == null) return null;
        return f.getLocalVisibleRect(new android.graphics.Rect()) ? f : null;
    }

    /** Moves focus to the next title in a direction; false when there is none that way. */
    private boolean step(int direction) {
        View f = focusedTitle();
        if (f == null) return false;
        View next = nextFrom(f, direction);
        if (next == null) return false;
        // Left and Right keep to the row: a thing further across but lower down (or higher up) is not "to the
        // right". At the end of a row the key means the page beside (on Watch Next and Daily Brief), or nothing
        // on a page opened from them.
        if ((direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT) && !IptvActivity.sameRow(f, next)) return false;
        next.requestFocus();
        return true;
    }

    /**
     * The thing a direction key leads to from `f`: only this page's own selectable things, measured in the page's
     * coordinates (see Kit.nextInDirection: Android's own search overflowed on a page this long and sent Down from
     * the top row to the last section). Null when there is nothing that way.
     */
    private View nextFrom(View f, int direction) {
        if (!(page instanceof ViewGroup)) return null;
        ViewGroup root = (ViewGroup) page;
        int[] from = rectIn(root, f);
        if (from == null) return null;
        List<View> can = new ArrayList<>();
        List<int[]> rects = new ArrayList<>();
        List<Boolean> inBody = new ArrayList<>();
        for (View v : items) {
            if (v == f || v.getTag() == null || !v.isFocusable() || !v.isShown()) continue;
            int[] r = rectIn(root, v);
            if (r == null) continue;
            can.add(v);
            rects.add(r);
            inBody.add(topInScroll(v) != Integer.MIN_VALUE);
        }
        int i = Kit.nextKeepingToBody(from, topInScroll(f) != Integer.MIN_VALUE, rects, inBody, direction);
        return i < 0 ? null : can.get(i);
    }

    /** {left, top, right, bottom} of `v` in `root`'s coordinates, or null when it is not on that page. */
    private static int[] rectIn(ViewGroup root, View v) {
        if (!v.isAttachedToWindow() || !v.isLaidOut()) return null;      // a section added this frame has no place yet
        for (android.view.ViewParent p = v.getParent(); p != root; p = p.getParent()) if (!(p instanceof View)) return null;
        android.graphics.Rect r = new android.graphics.Rect();
        v.getDrawingRect(r);
        root.offsetDescendantRectToMyCoords(v, r);
        return new int[]{r.left, r.top, r.right, r.bottom};
    }


    private View rule(int color, int topDp) {
        View v = new View(a);
        v.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(1));
        lp.topMargin = px(topDp);
        v.setLayoutParams(lp);
        return v;
    }

    /** One topic from one outlet: logo, topic and outlet name, then three headlines with how long ago. */
    /** Set while a paper's block is built: a third of the width, so its picture goes above and its heading is short. */
    private boolean narrowBlock;

    private View block(final String topic, final int color, final String[] src) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(2), px(14), 0, px(6));
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        // Each topic has its own colour: a bar in front of its name, so the eye finds a topic by colour.
        View bar = new View(a);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(px(2));
        bar.setBackground(bg);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(4), px(18));
        bl.setMarginEnd(px(8));
        head.addView(bar, bl);
        head.addView(logoView(src[2], src[0], 18));
        // A long topic name is shortened here so the YouTube button beside it always has room.
        String shown = topic.startsWith("Business") ? "Business" : topic;
        TextView tn = text(shown.toUpperCase(Locale.US), 11, color | 0x00404040);      // the colour, lightened
        tn.setLetterSpacing(narrowBlock ? 0.05f : 0.14f);                 // a paper's long name fits its column
        tn.setPadding(px(8), 0, px(10), 0);
        head.addView(tn);
        if (!narrowBlock) head.addView(text(src[0], 11, 0x99FFFFFF));     // a paper's block is named by the paper alone
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(head, new LinearLayout.LayoutParams(-2, -2));
        c.addView(top);
        final List<Headline> items = cache.get(src[1]);
        if (items != null && items.size() > PER_BLOCK) {
            // The heading is selectable: OK opens everything this outlet has on the topic.
            final List<Object[]> rows = new ArrayList<>();
            for (Headline h : items) rows.add(new Object[]{h, src[0]});
            header(head, (Runnable) () -> openNews(topic + "  \u00B7  " + src[0], color, rows));
        }
        // The outlet on YouTube: its live or latest broadcast on this topic.
        // Made only when it is shown: a pill registers itself as selectable, and one never attached lost the
        // selector after a redraw. A third of the width has no room for it.
        if (!narrowBlock) {
            View tube = pill("\u25B6  YouTube", (Runnable) () -> playVideo(src[0] + " " + topic + " news live", src[0] + " on YouTube"));
            ((LinearLayout.LayoutParams) tube.getLayoutParams()).setMarginStart(px(10));
            top.addView(tube);
        }
        if (items == null) {
            TextView wait = text(newsLoading() ? "Loading\u2026" : COULD_NOT, 13, 0x80FFFFFF);
            wait.setPadding(0, px(8), 0, 0);
            c.addView(wait);
            return c;
        }
        for (int i = 0; i < Math.min(PER_BLOCK, items.size()); i++) {
            Headline h = items.get(i);
            LinearLayout line = new LinearLayout(a);
            line.setPadding(0, px(i == 0 ? 10 : 8), 0, 0);
            // Each story carries its picture when the feed has one, as in Apple News: the lead's is larger, the
            // others a small one at the left of the headline.
            if (i > 0 && !h.image.isEmpty()) {
                ImageView pic = new Art(a);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackgroundColor(0x1FFFFFFF);
                Kit.clip(pic, px(6));
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(64), px(40));
                pl.setMarginEnd(px(12));
                line.addView(pic, pl);
                line.setGravity(Gravity.CENTER_VERTICAL);
                loadImage(h.image, pic, px(64));
            }
            if (i == 0 && !h.image.isEmpty()) {
                ImageView pic = new Art(a);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackgroundColor(0x1FFFFFFF);
                Kit.clip(pic, px(8));
                if (narrowBlock) {
                    // In a narrow column the picture goes above the headline, the column's full width.
                    LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, px(118));
                    pl.topMargin = px(10);
                    c.addView(pic, pl);
                    loadImage(h.image, pic, px(280));
                } else {
                    LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(118), px(74));
                    pl.setMarginEnd(px(14));
                    line.addView(pic, pl);
                    loadImage(h.image, pic, px(118));
                }
            }
            TextView t = text(h.title, i == 0 ? 16 : 13, i == 0 ? 0xFFFFFFFF : 0xE6FFFFFF);
            t.setMaxLines(i == 0 ? 3 : 2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setLineSpacing(0f, 1.15f);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView ago = text(ago(h.when), 11, 0x99FFFFFF);
            ago.setPadding(px(10), px(3), 0, 0);
            line.addView(ago);
            c.addView(line);
            final String story = h.title;
            storyLine(line, () -> playVideo(src[0] + " " + story, "the story"));
        }
        if (items.isEmpty()) {
            TextView none = text("Could not load", 12, 0x80FFFFFF);
            none.setPadding(0, px(8), 0, 0);
            c.addView(none);
        }
        return c;
    }

    private static final java.util.Set<String> COMMON = new java.util.HashSet<>(java.util.Arrays.asList((
            "this that with from what when where which will says said news live watch here more your they their have "
            + "into about could would should first year years week today after before over under than then them these those "
            + "back down some most best just like make made still also amid dies dead killed plan plans deal talks house "
            + "white north south east west world state states united city national president government court police "
            + "monday tuesday wednesday thursday friday saturday sunday january february march april june july august "
            + "september october november december review reviews video photos opinion analysis update updates report").split(" ")));

    /**
     * What the outlets are all covering right now: names that appear in headlines from at least two different
     * feeds and three different stories. Nothing is configured; it follows the news. Each is a button that
     * opens every headline mentioning it.
     */
    private void trendingRow(SharedPreferences p) {
        Map<String, List<Object[]>> hits = new HashMap<>();
        Map<String, java.util.Set<String>> feeds = new HashMap<>();
        java.util.Set<String> lower = new java.util.HashSet<>(), seenTitles = new java.util.HashSet<>();
        Pattern word = Pattern.compile("[A-Za-z][A-Za-z\\u2019']{3,}");
        for (String[] src : sourcesOn(p)) {
            List<Headline> items = cache.get(src[1]);
            if (items == null) continue;
            for (Headline h : items) {
                if (!seenTitles.add(h.title)) continue;
                java.util.Set<String> inThis = new java.util.HashSet<>();
                Matcher m = word.matcher(h.title);
                while (m.find()) {
                    String w = m.group().replace("\u2019s", "").replace("'s", "");
                    if (Character.isLowerCase(w.charAt(0))) {
                        lower.add(w.toLowerCase(Locale.US));         // seen in lower case somewhere: an ordinary word
                        continue;
                    }
                    if (w.length() < 4 || COMMON.contains(w.toLowerCase(Locale.US)) || !inThis.add(w)) continue;
                    if (!hits.containsKey(w)) {
                        hits.put(w, new ArrayList<Object[]>());
                        feeds.put(w, new java.util.HashSet<String>());
                    }
                    hits.get(w).add(new Object[]{h, src[0]});
                    feeds.get(w).add(src[1]);
                }
            }
        }
        List<String> names = new ArrayList<>();
        for (String w : hits.keySet()) {
            if (hits.get(w).size() >= 3 && feeds.get(w).size() >= 2 && !lower.contains(w.toLowerCase(Locale.US))) names.add(w);
        }
        if (names.isEmpty()) return;
        final Map<String, List<Object[]>> found = hits;
        java.util.Collections.sort(names, (x, y) -> found.get(y).size() - found.get(x).size());
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(2), px(22), 0, 0);
        TextView l = text("IN THE NEWS NOW", 11, 0xF2FFFFFF);
        l.setLetterSpacing(0.14f);
        l.setPadding(0, 0, px(14), 0);
        row.addView(l);
        for (int i = 0; i < Math.min(7, names.size()); i++) {
            final String name = names.get(i);
            final List<Object[]> rows = found.get(name);
            row.addView(pill(name + "  " + rows.size(), (Runnable) () -> openNews("In the news: " + name, Ui.CYAN, rows)));
        }
        body.addView(row);
    }

    /** The subjects the viewer follows (Customize, "My keywords"). */
    static List<String> keywords(SharedPreferences p) {
        List<String> out = new ArrayList<>();
        for (String w : p.getString("news_keywords", "").split(",")) if (!w.trim().isEmpty()) out.add(w.trim());
        return out;
    }

    /** One button per keyword the viewer follows, with how many headlines mention it now. */
    private void keywordRow(SharedPreferences p) {
        List<String> words = keywords(p);
        if (words.isEmpty()) return;
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(2), px(12), 0, 0);
        TextView l = text("MY TOPICS", 11, 0xF2FFFFFF);
        l.setLetterSpacing(0.14f);
        l.setPadding(0, 0, px(14), 0);
        row.addView(l);
        java.util.Set<String> seenTitles = new java.util.HashSet<>();
        final List<Object[]> all = new ArrayList<>();
        for (String[] src : sourcesOn(p)) {
            List<Headline> items = cache.get(src[1]);
            if (items == null) continue;
            for (Headline h : items) if (seenTitles.add(h.title)) all.add(new Object[]{h, src[0]});
        }
        for (final String w : words) {
            final List<Object[]> rows = new ArrayList<>();
            // Whole words only, any case: "AI" must not match "said".
            Pattern find = Pattern.compile("(?i)(?<![A-Za-z])" + Pattern.quote(w) + "(?![A-Za-z])");
            for (Object[] r : all) if (find.matcher(((Headline) r[0]).title).find()) rows.add(r);
            if (rows.isEmpty()) {
                TextView none = text(w + "  0", 11, 0x80FFFFFF);
                none.setPadding(px(12), px(5), px(12), px(5));
                row.addView(none);
            } else {
                row.addView(pill(w + "  " + rows.size(), (Runnable) () -> openNews("My topic: " + w, Ui.GREEN, rows)));
            }
        }
        body.addView(row);
    }

    /** Opens a longer list of headlines: an outlet's whole feed on a topic, or every story on a subject. */
    private void openNews(String heading, int color, List<Object[]> rows) {
        push();
        newsOpen = new Object[]{heading, color, rows};
        render();
    }

    /** A longer list of headlines in two columns: picture when there is one, headline, outlet and age. */
    private void renderNews() {
        int color = (Integer) newsOpen[1];
        List<Object[]> rows = (List<Object[]>) newsOpen[2];
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(2), px(8), 0, px(10));
        View bar = new View(a);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(px(2));
        bar.setBackground(bg);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(4), px(20));
        bl.setMarginEnd(px(10));
        head.addView(bar, bl);
        TextView k = text(((String) newsOpen[0]).toUpperCase(Locale.US), 15, 0xFFFFFFFF);
        k.setLetterSpacing(0.16f);
        head.addView(k, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(text(rows.size() + (rows.size() == 1 ? " headline" : " headlines") + "  \u00B7  Back returns", 11, 0x99FFFFFF));
        body.addView(head);
        body.addView(rule(0x59FFFFFF, 0));
        LinearLayout cols = new LinearLayout(a);
        LinearLayout[] col = {new LinearLayout(a), new LinearLayout(a)};
        for (int i = 0; i < 2; i++) {
            col[i].setOrientation(LinearLayout.VERTICAL);
            col[i].setPadding(i == 0 ? 0 : px(24), 0, i == 0 ? px(24) : 0, 0);
            cols.addView(col[i], new LinearLayout.LayoutParams(0, -2, 1f));
        }
        int half = (rows.size() + 1) / 2;
        for (int i = 0; i < rows.size(); i++) {
            Headline h = (Headline) rows.get(i)[0];
            LinearLayout line = new LinearLayout(a);
            line.setPadding(px(2), px(14), 0, 0);
            if (!h.image.isEmpty() && i % half < 12) {           // pictures for the first dozen of each column
                ImageView pic = new Art(a);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackgroundColor(0x1FFFFFFF);
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(84), px(54));
                pl.setMarginEnd(px(12));
                line.addView(pic, pl);
                loadImage(h.image, pic, px(84));
            }
            LinearLayout words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView t = text(h.title, 14, 0xFFFFFFFF);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setLineSpacing(0f, 1.15f);
            words.addView(t);
            String when = ago(h.when);
            TextView by = text(rows.get(i)[1] + (when.isEmpty() ? "" : "  \u00B7  " + when), 11, 0x99FFFFFF);
            by.setPadding(0, px(3), 0, 0);
            words.addView(by);
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            col[i < half ? 0 : 1].addView(line);
            final String story = h.title, outlet = String.valueOf(rows.get(i)[1]);
            storyLine(line, () -> playVideo(outlet + " " + story, "the story"));
        }
        body.addView(cols);
    }

    /** An outlet's logo in a small rounded square; its initial on glass until the logo has been fetched. */
    View logoView(String site, String name, int sizeDp) {
        return logoView(a, d, site, name, sizeDp);
    }

    static View logoView(android.content.Context ctx, float d, String site, String name, int sizeDp) {
        Bitmap b = logos.get(site);
        int size = (int) (sizeDp * d);
        final float radius = size * 0.24f;
        if (b != null) {
            ImageView v = new ImageView(ctx);
            v.setImageBitmap(b);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setBackgroundColor(0xFFFFFFFF);
            Kit.clip(v, radius);
            v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
            return v;
        }
        TextView v = new TextView(ctx);
        v.setText(name.substring(0, 1));
        v.setGravity(Gravity.CENTER);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.56f);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0x40FFFFFF);
        bg.setCornerRadius(radius);
        v.setBackground(bg);
        v.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** Hourly weather in evenly spaced columns, with the day's high and low and the place at the left. */
    // ---- markets: a row of cards, as in the Stocks app ----------------------------------------------------

    /** The cards' order last drawn; kept while the selector is on a card, so a refresh never moves a card under it. */
    private List<String> marketOrder;
    private boolean focusMarketsAdd;
    private View marketsAdd;

    private void marketsRow(final SharedPreferences p) {
        // The heading line: MARKETS, then what the selected card means in words (its market's state, the price after
        // hours, the day's range), and what OK and Menu do. Empty until a card is selected.
        LinearLayout headRow = new LinearLayout(a);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.setPadding(px(2), px(18), px(4), px(8));
        TextView l = text("MARKETS", 11, 0xF2FFFFFF);
        l.setLetterSpacing(0.14f);
        headRow.addView(l);
        final TextView detail = text("", 12, 0xCCFFFFFF);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(px(14), 0, px(12), 0);
        headRow.addView(detail, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView keys = text("", 11, 0x99FFFFFF);
        headRow.addView(keys);
        body.addView(headRow);
        HorizontalScrollView hs = Kit.glidingStrip(a);
        LinearLayout row = new LinearLayout(a);
        row.setClipChildren(false);
        row.setPadding(px(2), px(2), px(20), px(6));
        // Biggest movers first, sorted when the page is opened; any later redraw (prices arriving, Back from a stock's
        // news, a card removed) keeps the cards where they were, so nothing moves under the selector.
        List<String> syms = Markets.symbols(p);
        List<String> order = fresh || marketOrder == null ? Markets.order(syms) : Markets.keep(marketOrder, syms);
        marketOrder = order;
        for (final String sym : order) row.addView(stockCard(p, sym, detail, keys));
        // The last card adds to the row: a search, and ready lists of indices, crypto, currencies and commodities.
        final TextView add = text("+  Add to Markets", 13, 0xE6FFFFFF);
        add.setGravity(Gravity.CENTER);
        add.setFocusable(true);
        // When the sheet closes the selector comes back to this card (not to the first card of the page).
        add.setTag((Runnable) () -> {
            focusMarketsAdd = true;
            a.sheet.show(a.sheet::marketsPage, this::render);
        });
        marketsAdd = add;
        add.setBackground(Frost.glass(add, px(14), false, Ui.GREEN));
        add.setOnFocusChangeListener((v, f) -> {
            add.setBackground(Frost.glass(add, px(14), f, Ui.GREEN));
            add.setTextColor(f ? 0xFF16161C : 0xE6FFFFFF);
            if (f) {
                detail.setText("Stocks, funds, indices, crypto, currencies, gold and oil");
                keys.setText("");
            }
        });
        items.add(add);
        row.addView(add, new LinearLayout.LayoutParams(px(160), px(78)));
        hs.addView(row);
        body.addView(hs);
        Markets.refresh(p, () -> {
            if (page != null && mode == NEWS && !deep()) render();
        });
    }

    /** What the heading line says for a card: "NVIDIA · Market closed · After hours 151.20 ▲ 0.47% · Day 145.39 – 151.98". */
    private static String marketWords(Markets.Quote q) {
        long now = System.currentTimeMillis() / 1000;
        int st = q.state(now);
        StringBuilder sb = new StringBuilder(Markets.label(q));
        String sw = Markets.stateWords(st);
        double ext = Markets.extNow(q, now);
        if (!sw.isEmpty() && !(ext > 0 && st != Markets.CLOSED)) sb.append("   \u00B7   ").append(sw);
        if (ext > 0) {
            double c = q.extChange();
            sb.append("   \u00B7   ").append(st == Markets.PRE ? "Pre-market " : "After hours ").append(Markets.price(q, ext))
                    .append(String.format(Locale.US, "  %s %.2f%%", c >= 0 ? "\u25B2" : "\u25BC", Math.abs(c)));
        }
        if (q.low > 0 && q.high > 0) sb.append("   \u00B7   Day ").append(Markets.price(q, q.low)).append(" \u2013 ").append(Markets.price(q, q.high));
        return sb.toString();
    }

    private View stockCard(final SharedPreferences p, final String sym, final TextView detail, final TextView keys) {
        final Markets.Quote q = Markets.get(sym);
        final LinearLayout card = new LinearLayout(a);
        card.setFocusable(true);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(14), px(10), px(12), px(10));
        card.setTag(R.id.stock_sym, sym);
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        final boolean up = q == null || q.change() >= 0;
        final int tone = up ? 0xFF4CD27A : 0xFFFF6B5E;
        // The name, with a dot for its market in front: green open, amber before or after hours, grey closed.
        // A market that never closes (crypto) has no dot. The heading line says the same in words.
        LinearLayout nameLine = new LinearLayout(a);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        int st = q == null ? Markets.ALWAYS : q.state(System.currentTimeMillis() / 1000);
        final int dotColor = st == Markets.OPEN ? 0xFF4CD27A : st == Markets.PRE || st == Markets.AFTER ? 0xFFFFC857 : 0xFF8E8E96;
        final View dot = new View(a);
        if (st != Markets.ALWAYS) {
            android.graphics.drawable.GradientDrawable dd = new android.graphics.drawable.GradientDrawable();
            dd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dd.setColor(dotColor);
            dot.setBackground(dd);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(6), px(6));
            dl.setMarginEnd(px(6));
            nameLine.addView(dot, dl);
        }
        final String shownName = q != null ? Markets.label(q) : Markets.readyName(sym) != null ? Markets.readyName(sym) : sym.replace("^", "");
        final TextView name = text(shownName, 12, 0xCCFFFFFF);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameLine.addView(name);
        final TextView price = text(q == null ? "\u2014" : Markets.price(q, q.price), 16, 0xFFFFFFFF);
        price.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        final TextView change = text(q == null ? (Markets.failed(sym) ? "Unavailable" : "Loading\u2026")
                        : String.format(Locale.US, "%s %.2f%%", up ? "\u25B2" : "\u25BC", Math.abs(q.change())), 12,
                q == null ? 0x80FFFFFF : tone);
        words.addView(nameLine);
        words.addView(price);
        words.addView(change);
        card.addView(words, new LinearLayout.LayoutParams(px(96), -2));
        // At the right: the day's line, and under it the day's range with a dot at the price.
        LinearLayout pics = new LinearLayout(a);
        pics.setOrientation(LinearLayout.VERTICAL);
        final Spark line = new Spark(a, q == null ? new double[0] : q.day, q == null ? 0 : q.previous, tone);
        pics.addView(line, new LinearLayout.LayoutParams(px(58), px(28)));
        final RangeBar range = new RangeBar(a, q == null ? 0 : q.low, q == null ? 0 : q.high, q == null ? 0 : q.price);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(px(58), px(8));
        rl.topMargin = px(6);
        pics.addView(range, rl);
        card.addView(pics);
        card.setBackground(Frost.glass(card, px(14), false, Ui.CYAN));
        final TextView[] all = {name, price, change};
        final int[] was = {0xCCFFFFFF, 0xFFFFFFFF, q == null ? 0x80FFFFFF : tone};
        card.setOnFocusChangeListener((v, f) -> {
            card.setBackground(Frost.glass(card, px(14), f, Ui.CYAN));
            // Selected, the card is white: the words turn dark (the change keeps a darker shade of its colour).
            all[0].setTextColor(f ? 0xB316161C : was[0]);
            all[1].setTextColor(f ? 0xFF16161C : was[1]);
            all[2].setTextColor(f ? (up ? 0xFF1E8C4A : 0xFFC9372C) : was[2]);
            line.dark = f;
            line.invalidate();
            range.dark = f;
            range.invalidate();
            if (f) {
                detail.setText(q == null ? shownName + "   \u00B7   loading" : marketWords(q));
                keys.setText("OK: news   \u00B7   Menu: remove");
            } else if (!(page != null && page.findFocus() != null && page.findFocus().getTag(R.id.stock_sym) != null)) {
                detail.setText("");
                keys.setText("");
            }
        });
        // Menu on a card takes that stock (or index) off the row.
        menuOn.put(card, () -> {
            Markets.remove(p, sym);
            a.notice((q == null ? sym : Markets.label(q)) + " taken off the markets row");
            render();
        });
        // OK: the news about it.
        card.setTag((Runnable) () -> {
            if (q == null) {
                a.notice("Still loading");
                return;
            }
            stockNews(q);
        });
        items.add(card);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, px(78));
        cl.setMarginEnd(px(10));
        card.setLayoutParams(cl);
        return card;
    }

    /** Headlines about a stock, on the same page as an outlet's See all: picture, headline, publisher, age. */
    private void stockNews(final Markets.Quote q) {
        a.notice("Looking for news about " + Markets.label(q) + "\u2026");
        Ui.work(() -> {
            final List<String[]> got = Markets.news(q);
            a.runOnUiThread(() -> {
                // Only if the viewer is still on that stock's card: not after moving on, or opening something else.
                View on = page == null ? null : page.findFocus();
                if (page == null || mode != NEWS || deep() || on == null || !q.symbol.equals(on.getTag(R.id.stock_sym))) return;
                if (got == null || got.isEmpty()) {
                    a.notice("No recent news about " + Markets.label(q));
                    return;
                }
                List<Object[]> rows = new ArrayList<>();
                for (String[] n : got) {
                    long when = 0;
                    try {
                        when = Long.parseLong(n[2]);
                    } catch (Exception ignored) {
                    }
                    rows.add(new Object[]{new Headline(n[0], when, n[3]), n[1]});
                }
                openNews(Markets.label(q) + "  \u00B7  News", 0xFF4CD27A, rows);
            });
        });
    }

    /** The day's range on a market card: a thin line from the low to the high, with a dot where the price is. */
    private static final class RangeBar extends View {
        final double low, high, at;
        boolean dark;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        RangeBar(android.content.Context c, double low, double high, double at) {
            super(c);
            this.low = low;
            this.high = high;
            this.at = at;
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            if (high <= 0 || high < low) return;
            float w = getWidth(), h = getHeight(), r = h / 2f, thick = Math.max(2f, h / 4f);
            paint.setColor(dark ? 0x4D16161C : 0x59FFFFFF);
            c.drawRoundRect(new android.graphics.RectF(r, h / 2f - thick / 2f, w - r, h / 2f + thick / 2f), thick, thick, paint);
            float f = high - low < 1e-9 ? 0.5f : (float) ((at - low) / (high - low));
            f = Math.max(0f, Math.min(1f, f));
            paint.setColor(dark ? 0xFF16161C : 0xFFFFFFFF);
            c.drawCircle(r + (w - 2 * r) * f, h / 2f, r * 0.85f, paint);
        }
    }

    /** The day's line on a market card: the prices, with the previous close as a faint dotted level. */
    private static final class Spark extends View {
        final double[] pts;
        final double base;
        final int tone;
        boolean dark;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Spark(android.content.Context c, double[] pts, double base, int tone) {
            super(c);
            this.pts = pts;
            this.base = base;
            this.tone = tone;
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            if (pts.length < 2) return;
            double lo = base > 0 ? base : pts[0], hi = lo;
            for (double v : pts) {
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            if (hi - lo < 1e-9) hi = lo + 1;
            float w = getWidth(), h = getHeight(), pad = h * 0.08f;
            if (base > 0) {
                float y = (float) (pad + (h - 2 * pad) * (hi - base) / (hi - lo));
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, h / 40f));
                paint.setColor(dark ? 0x5916161C : 0x59FFFFFF);
                paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{h / 12f, h / 12f}, 0));
                c.drawLine(0, y, w, y, paint);
                paint.setPathEffect(null);
            }
            android.graphics.Path path = new android.graphics.Path();
            for (int i = 0; i < pts.length; i++) {
                float x = w * i / (pts.length - 1);
                float y = (float) (pad + (h - 2 * pad) * (hi - pts[i]) / (hi - lo));
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, h / 18f));
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            paint.setColor(dark ? (tone == 0xFF4CD27A ? 0xFF1E8C4A : 0xFFC9372C) : tone);
            c.drawPath(path, paint);
        }
    }

    private static final int RAIN_BLUE = 0xFF7FB8FF;

    /**
     * The weather card, in three zones: at the left the place, the day's high and low and when rain begins; across
     * the middle the coming hours (each rainy hour with its chance, the hour rain begins on a soft blue backing); and
     * under a thin rule one footer line: tomorrow, sunrise and sunset, and the air.
     */
    private View weatherStrip() {
        Weather w = a.weather;
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(26), px(16), px(26), px(14));
        card.setBackground(Frost.glass(card, Ui.MODULE * d, false, Ui.CYAN));
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView where = text(w.hasData() ? w.place() + "\nHigh " + w.high() + "°    Low " + w.low() + "°"
                : "Weather loads when online", 13, 0xF2FFFFFF);
        where.setLineSpacing(0f, 1.35f);
        left.addView(where);
        String rain = w.hasData() ? w.rainToday() : "";
        TextView rainLine = text(rain, 12, RAIN_BLUE);            // an empty slot when no rain is due: nothing moves
        rainLine.setPadding(0, px(3), 0, 0);
        left.addView(rainLine);
        top.addView(left, new LinearLayout.LayoutParams(px(190), -2));
        List<Weather.Slot> hs = w.hours();
        String startLabel = "";
        long at = w.rainAt();
        if (at > System.currentTimeMillis() && at - System.currentTimeMillis() < 9 * 3600_000L)
            startLabel = w.placeHour(at);
        for (int i = 0; i < Math.min(8, hs.size()); i++) {
            Weather.Slot s = hs.get(i);
            top.addView(slot(s.label.replace(" ", ""), s.kind, s.hi + "°", s.rain(), s.label.equals(startLabel)), new LinearLayout.LayoutParams(0, -2, 1f));
        }
        card.addView(top);
        String[] tm = w.tomorrow();
        int aqi = w.air();
        if (!w.hasData() || (tm == null && w.sunrise().isEmpty() && aqi < 0)) return card;     // nothing for the footer yet
        // The footer: one line, three labelled parts, under a thin rule.
        View ruleLine = new View(a);
        ruleLine.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, Math.max(1, px(1)));
        rl.setMargins(0, px(12), 0, px(10));
        card.addView(ruleLine, rl);
        LinearLayout foot = new LinearLayout(a);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        if (tm != null) foot.addView(footPart("TOMORROW", tm[0] + "° / " + tm[1] + "°   \u00B7   " + tm[2], 0), new LinearLayout.LayoutParams(0, -2, 1.5f));
        if (!w.sunrise().isEmpty())
            foot.addView(footPart("SUN", "\u2191 " + w.sunrise() + "    \u2193 " + w.sunset(), 0), new LinearLayout.LayoutParams(0, -2, 1.1f));
        if (aqi >= 0) foot.addView(footPart("AIR", aqi + "   \u00B7   " + Weather.airWords(aqi), Weather.airColor(aqi)), new LinearLayout.LayoutParams(0, -2, 0.9f));
        card.addView(foot);
        return card;
    }

    /** One part of the weather card's footer: a small label, then its words; `dot` puts a coloured dot in front (0: none). */
    private View footPart(String label, String words, int dot) {
        LinearLayout part = new LinearLayout(a);
        part.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(label, 11, 0x99FFFFFF);
        l.setLetterSpacing(0.12f);
        part.addView(l);
        if (dot != 0) {
            View d0 = new View(a);
            android.graphics.drawable.GradientDrawable dd = new android.graphics.drawable.GradientDrawable();
            dd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dd.setColor(dot);
            d0.setBackground(dd);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(8), px(8));
            dl.setMarginStart(px(10));
            part.addView(d0, dl);
        }
        TextView t = text(words, 13, 0xF2FFFFFF);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(px(dot != 0 ? 8 : 10), 0, px(10), 0);
        part.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return part;
    }

    /** One hour (or day) of the weather card; `rain` (percent) shows under it from 30%; `starts` marks the hour rain begins. */
    private View slot(String label, int kind, String value, int rain, boolean starts) {
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, px(4), 0, px(4));
        if (starts) {
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0x2E7FB8FF);
            bg.setCornerRadius(px(10));
            cell.setBackground(bg);
        }
        TextView l = text(label, 11, 0xB3FFFFFF);
        l.setLetterSpacing(0.06f);
        l.setSingleLine(true);
        cell.addView(l);
        ImageView i = new ImageView(a);
        i.setImageDrawable(new WeatherIcon(kind));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(22), px(22));
        il.topMargin = px(5);
        il.bottomMargin = px(3);
        cell.addView(i, il);
        TextView val = text(value, 13, 0xFFFFFFFF);
        val.setSingleLine(true);
        cell.addView(val);
        TextView chance = text(rain >= 30 ? rain + "%" : "", 11, RAIN_BLUE);       // the slot stays when empty
        chance.setSingleLine(true);
        cell.addView(chance);
        return cell;
    }

    // ---- what OK and Menu do to a title, in words ----------------------------------------------------------

    /** What pressing a mark's button does now, said plainly: "Add to watchlist" or "Remove from watchlist". */
    static String markLabel(int flag, boolean on) {
        switch (flag) {
            case Library.WATCHLIST:
                return on ? "Remove from watchlist" : "Add to watchlist";
            case Library.LIKED:
                return on ? "Unlike" : "Like";
            case Library.DISLIKED:
                return on ? "Undo dislike" : "Dislike";
            default:
                return on ? "Mark unwatched" : "Mark watched";
        }
    }

    /**
     * What a mark did, for the notice: "Added to your watchlist", "Liked  ·  marked watched" (a like or dislike
     * marks a title watched too, see Library.marked), "Unliked" (it stays watched).
     */
    static String markNotice(int flag, int before, int after) {
        boolean on = (after & flag) != 0;
        String said;
        switch (flag) {
            case Library.WATCHLIST:
                said = on ? "Added to your watchlist" : "Removed from your watchlist";
                break;
            case Library.LIKED:
                said = on ? "Liked" : "Unliked";
                break;
            case Library.DISLIKED:
                said = on ? "Disliked" : "Dislike undone";
                break;
            default:
                return on ? "Marked watched" : "Marked unwatched";
        }
        if (flag != Library.WATCHED && (before & Library.WATCHED) == 0 && (after & Library.WATCHED) != 0) said += "  ·  marked watched";
        if (flag == Library.LIKED && on && (before & Library.DISLIKED) != 0) said += "  ·  dislike undone";
        if (flag == Library.DISLIKED && on && (before & Library.LIKED) != 0) said += "  ·  like taken away";
        return said;
    }

    /**
     * The marks the quick menu offers, in order: on one of the viewer's own lists (`listFlag`), its own "Remove
     * from ..." first; then the watchlist, like, dislike and watched, each once.
     */
    static List<Integer> markOrder(int listFlag) {
        List<Integer> out = new ArrayList<>();
        if (listFlag != 0) out.add(listFlag);
        for (int f : new int[]{Library.WATCHLIST, Library.LIKED, Library.DISLIKED, Library.WATCHED}) if (f != listFlag) out.add(f);
        return out;
    }

    /** A quick menu's row words for mark `flag`, given the title's marks: on its own list page it says "Remove from Liked". */
    static String quickWords(int flag, int flags, int listFlag) {
        boolean on = (flags & flag) != 0;
        if (flag == listFlag && on) return "Remove from " + listName(flag);
        return markLabel(flag, on);
    }

    // ---- the quick menu: Menu on a picture ------------------------------------------------------------------

    /** The menu over the page or the search, or null; its rows, what each does, and the row lit. */
    private FrameLayout quick;
    private final List<View> quickRows = new ArrayList<>();
    private final List<Runnable> quickRuns = new ArrayList<>();
    private int quickAt;
    /** Opened on a Menu press whose release is still to come: that release must not close it. */
    private boolean quickFresh;

    boolean quickOpen() {
        return quick != null;
    }

    /**
     * Menu on a title's picture (on any page here, or a result in the search): a small menu of what can be done
     * to it without opening it, each worded for its state now. Up and Down move, OK chooses, Back or Menu closes;
     * the selector stays on the picture under it all along (the menu draws its own light, and takes no focus).
     */
    void quickMenu(final String[] t, final Runnable changed) {
        if (quick != null || t == null || t.length < 5) return;
        final SharedPreferences p = a.prefs();
        final int flags = Library.flags(p, t[3]);
        // On one of the viewer's own list pages its own "Remove from ..." comes first; not for a search result over
        // that page, which may not be on the list at all.
        final int listFlag = page != null && !overlayUp() && detail != null && detail[0] == -1 && open == null ? detail[1] : 0;
        quick = new FrameLayout(a);
        quick.setBackgroundColor(0x66050608);
        quick.setClickable(true);
        quickRows.clear();
        quickRuns.clear();
        LinearLayout pane = new LinearLayout(a);
        pane.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable veil = new android.graphics.drawable.GradientDrawable();
        veil.setCornerRadius(px(24));
        veil.setColor(0x660B0C12);
        pane.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{Frost.panel(pane, px(24)), veil}));
        pane.setPadding(px(12), px(14), px(12), px(12));
        TextView name = text(t[0] + (t[1].isEmpty() ? "" : "   ·   " + t[1]), 15, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(px(14), 0, px(14), px(8));
        pane.addView(name);
        // Play first, when it can play here: on IPTV, or the service its page found (that title's page is open).
        final List<Xtream.Item> mine = Xtream.matches(a, t[0], t[1], t[3].startsWith("ts"));
        final IptvStore.Seen left = iptvLeft(mine);
        if (!mine.isEmpty()) quickRow(pane, left != null ? resumeWords(left.sub, left.pos, left.dur) : "Play on Stage", () -> {
            stayOpen = page != null;
            // The row says Play (or Resume): it plays at once, as the home screen's Resume does.
            a.startActivity(MainActivity.iptvIntent(a, left != null ? left.itemKey : mine.get(0).key()).putExtra("play", true));
        });
        for (final int f : markOrder(listFlag)) {
            quickRow(pane, quickWords(f, flags, listFlag), () -> {
                int before = Library.flags(p, t[3]);
                holdPlace(t[3]);                     // first: the recommendations refreshed below keep it in place
                // Its genres, people and length when its details are known (looked at ahead, or its page opened):
                // a mark without them counted for nothing in the recommendations, the badges or the year.
                Charts.Info known = Charts.knownInfo(t[3]);
                Library.toggle(p, t, known == null ? "" : known.genreCodes, f, peopleOf(known), known == null ? 0 : known.minutes);
                int after = Library.flags(p, t[3]);
                if (f == Library.WATCHED && (after & Library.WATCHED) != 0)
                    for (Xtream.Item x : mine) IptvStore.forgetTitle(a, x.key());
                Charts.refreshPicks(a);
                // As a mark on the title's page: the You numbers are asked again.
                youAsked = false;
                a.notice(markNotice(f, before, after));
                if (page != null) remark(t[3]);
                if (changed != null) changed.run();
            });
        }
        if (Extras.on(p, "x_similar") && !Charts.kid && page != null) quickRow(pane, "More like this", () -> {
            if (overlayUp()) a.search.close();       // its list opens on the page, which the search pane would cover
            moreLike(t);
        });
        quickRow(pane, "Open its page", () -> {
            if (overlayUp()) a.search.close();
            openTitleNow(t);
        });
        TextView hint = text("OK chooses   ·   Back closes", 11, 0x99FFFFFF);
        hint.setPadding(px(14), px(8), px(14), 0);
        pane.addView(hint);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(px(380), -2, Gravity.CENTER);
        quick.addView(pane, pl);
        quick.setTag(R.id.label, UiAudit.PANE);
        ((ViewGroup) a.findViewById(android.R.id.content)).addView(quick, new FrameLayout.LayoutParams(-1, -1));
        quickAt = 0;
        quickFresh = page != null && !overlayUp();        // the search opens it on the release, the page on the press
        lightQuick();
    }

    private void quickRow(LinearLayout pane, String words, Runnable run) {
        TextView r = text(words, 16, 0xE6FFFFFF);
        r.setSingleLine(true);
        r.setPadding(px(14), px(9), px(14), px(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(2);
        pane.addView(r, lp);
        quickRows.add(r);
        quickRuns.add(run);
    }

    private void lightQuick() {
        for (int i = 0; i < quickRows.size(); i++) {
            View r = quickRows.get(i);
            r.setBackground(i == quickAt ? Frost.glass(r, px(14), true, 0xFFFFFFFF) : null);
            ((TextView) r).setTextColor(i == quickAt ? 0xFFFFFFFF : 0xCCFFFFFF);
        }
    }

    void closeQuick() {
        if (quick == null) return;
        ViewGroup parent = (ViewGroup) quick.getParent();
        if (parent != null) parent.removeView(quick);
        quick = null;
        quickRows.clear();
        quickRuns.clear();
    }

    /** Keys while the quick menu is up: all of them stop here. */
    boolean quickKey(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down) quickFresh = false;
        else if (quickFresh && k == KeyEvent.KEYCODE_MENU) {
            quickFresh = false;                      // the release of the press that opened it
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_MENU) {
            if (!down) closeQuick();               // on the release: the press must not reach what is under it
            return true;
        }
        if (!down) return true;
        if (k == KeyEvent.KEYCODE_DPAD_UP && quickAt > 0) quickAt--;
        else if (k == KeyEvent.KEYCODE_DPAD_DOWN && quickAt < quickRows.size() - 1) quickAt++;
        else if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && e.getRepeatCount() == 0) {
            Runnable r = quickAt < quickRuns.size() ? quickRuns.get(quickAt) : null;
            closeQuick();
            if (r != null) r.run();
            return true;
        }
        lightQuick();
        return true;
    }

    /** "More like this" for a title whose genres may not be known yet: they are asked first, then the list opens. */
    private void moreLike(final String[] t) {
        if (open != null && open[3].equals(t[3]) && info != null) {
            openFetched(-6, "More like " + t[0], "same kind, sharing its genres, on your services", t, info.genreCodes);
            return;
        }
        a.notice("Finding titles like " + t[0] + "…");
        final int asked = walkGen;
        Ui.work(() -> {
            String genres = "";
            try {
                genres = Charts.info(t).genreCodes;
            } catch (Exception e) {
                Log.w(TAG, "genres failed: " + e.getClass().getSimpleName());
            }
            final String g = genres;
            a.runOnUiThread(() -> {
                // The viewer has moved on (another page, Back, Encore closed): the list would land on top of that.
                if (page == null || walkGen != asked) return;
                openFetched(-6, "More like " + t[0], "same kind, sharing its genres, on your services", t, g);
            });
        });
    }

    /** The header's Menu hint says what Menu does on what is selected: more actions on a picture. */
    private TextView menuHint;
    private boolean hintWatching;

    private void hintMenu(View now) {
        if (menuHint == null || page == null) return;
        boolean picture = now != null && now.getTag() instanceof String[] && menuOn.get(now) == null;
        Object face = now == null ? null : now.getTag(R.id.still_id);
        boolean managed = face instanceof String && ((String) face).startsWith("m:") && menuOn.get(now) != null;
        // On a stock card Menu takes the stock off the row.
        boolean stock = now != null && now.getTag(R.id.stock_sym) != null && menuOn.get(now) != null;
        String want = picture ? "More actions" : stock ? "Remove" : managed ? "Their page" : "Customize";
        if (!want.contentEquals(menuHint.getText())) menuHint.setText(want);
    }

    private View keyHint(int glyph, String what) {
        LinearLayout h = new LinearLayout(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(px(12), px(6), px(14), px(6));
        h.setBackground(Frost.glass(h, -1, false, Ui.FOCUS));
        ImageView k = new ImageView(a);
        k.setImageDrawable(new Glyph(glyph, 0xFFFFFFFF));
        h.addView(k, new LinearLayout.LayoutParams(px(18), px(18)));
        TextView t = text(what, 11, 0xF2FFFFFF);
        t.setPadding(px(6), 0, 0, 0);
        h.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(px(8));
        h.setLayoutParams(lp);
        return h;
    }

    private void showStatus() {
        if (status == null) return;
        status.setText(fetching ? "Updating…" : fetchedAt == 0 ? ""
                : "Updated " + new SimpleDateFormat("h:mm a", Locale.US).format(new Date(fetchedAt)));
        fitHeader();
    }

    // ---- loading ---------------------------------------------------------------------------------

    /**
     * Keeps the headlines fresh in the background. Called when the home screen comes to the front, every minute
     * while it is showing, and when the page opens. Fetches only when the last fetch is over an hour old, or
     * when `force` is set (Play/Pause, or after Customize).
     */
    static void update(MainActivity a, boolean force) {
        SharedPreferences p = a.prefs();
        if (!restored) {
            restored = true;
            restore(a);
        }
        Charts.update(a, force);                 // checks for itself that the Movies page is on
        if (fetching || !enabled(p)) return;
        if (!force && System.currentTimeMillis() - fetchedAt < MAX_AGE_MS) return;
        // Every feed failed last time: tried again after a few minutes, not at once and not an hour later.
        if (!force && System.currentTimeMillis() < p.getLong("news_retry_at", 0)) return;
        final List<String[]> feeds = new ArrayList<>();
        for (String[] src : sourcesOn(p)) {
            boolean dup = false;
            for (String[] f : feeds) if (f[1].equals(src[1])) dup = true;
            if (!dup) feeds.add(src);
        }
        if (p.getBoolean("topic_papers", true)) for (String[] src : PAPERS) {
            boolean dup = false;
            for (String[] f : feeds) if (f[1].equals(src[1])) dup = true;
            if (!dup) feeds.add(src);
        }
        if (feeds.isEmpty()) return;
        fetching = true;
        if (a.today != null) a.today.showStatus();
        // The profile these headlines are for: after a switch they are dropped, not shown or saved as the new one's.
        final String who = Profiles.current(a)[0];
        final int[] left = {feeds.size()}, came = {0};
        final boolean[] changed = {false};
        ExecutorService pool = Executors.newFixedThreadPool(4);
        for (String[] src : feeds) {
            pool.execute(() -> {
                List<Headline> items = null;
                try {
                    items = parse(Weather.get(src[1]));
                } catch (Throwable ex) {             // even running out of memory on a huge feed: the count must go down
                    Log.w(TAG, "feed failed: " + ex.getClass().getSimpleName());
                }
                try {
                    fetchLogo(a, src[2]);
                } catch (Throwable ignored) {
                }
                final List<Headline> got = items;
                a.runOnUiThread(() -> {
                    boolean mine = Profiles.still(a, who);
                    if (mine && got != null) {
                        if (!sameHeadlines(cache.get(src[1]), got)) changed[0] = true;
                        cache.put(src[1], got);
                        came[0]++;
                    } else if (mine && !cache.containsKey(src[1])) {
                        cache.put(src[1], new ArrayList<>());
                        changed[0] = true;
                    }
                    if (--left[0] > 0) return;
                    fetching = false;
                    if (!mine) return;
                    if (came[0] == 0) {
                        // Nothing came (no network): the last real update's time stays, and a retry is due soon.
                        a.prefs().edit().putLong("news_retry_at", System.currentTimeMillis() + 5 * 60_000L).apply();
                        if (a.today != null) {
                            a.today.showStatus();
                            a.today.renderSoon();            // the blocks that said "Loading" say it did not come
                        }
                        return;
                    }
                    fetchedAt = System.currentTimeMillis();
                    save(a);
                    if (changed[0] && a.today != null) a.today.renderSoon();
                });
            });
        }
        pool.shutdown();
    }

    private static boolean sameHeadlines(List<Headline> x, List<Headline> y) {
        if (x == null || y == null) return x == y;
        if (x.size() != y.size()) return false;
        for (int i = 0; i < x.size(); i++) if (!x.get(i).title.equals(y.get(i).title)) return false;
        return true;
    }

    /** True until the headlines have been asked for and have come (or failed): "Loading" is only said then. */
    static boolean newsLoading() {
        return fetching || !restored;
    }

    /** Fetches an outlet's logo once (its site icon, through Google's icon service) and keeps it on disk. */
    static void fetchLogo(MainActivity a, String site) {
        if (logos.containsKey(site)) return;
        File f = new File(a.getFilesDir(), "logo_" + site + ".png");
        try {
            if (!f.exists()) {
                HttpURLConnection c = (HttpURLConnection) new URL("https://www.google.com/s2/favicons?sz=128&domain=" + site).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[4096];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                } finally {
                    c.disconnect();
                }
            }
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) {
                synchronized (logos) {
                    logos.put(site, b);
                }
            } else {
                f.delete();
            }
        } catch (Exception e) {
            Log.w(TAG, "logo failed: " + site + " " + e.getClass().getSimpleName());
        }
    }

    /** Keeps the last headlines (and when they were fetched) on disk, so a restart does not start empty. */
    private static void save(MainActivity a) {
        // The lists are copied here (the cache is changed on the main thread only); the writing is done off it.
        final Map<String, List<Headline>> snap = new HashMap<>();
        for (Map.Entry<String, List<Headline>> e : cache.entrySet()) snap.put(e.getKey(), new ArrayList<>(e.getValue()));
        final long at = fetchedAt;
        Ui.work(() -> {
            try {
                JSONObject all = new JSONObject();
                for (Map.Entry<String, List<Headline>> e : snap.entrySet()) {
                    JSONArray arr = new JSONArray();
                    for (Headline h : e.getValue()) arr.put(new JSONArray().put(h.title).put(h.when).put(h.image));
                    all.put(e.getKey(), arr);
                }
                a.prefs().edit().putString("news_cache3", all.toString()).putLong("news_at3", at).apply();
            } catch (Exception e) {
                Log.w(TAG, "save failed: " + e.getClass().getSimpleName());
            }
        });
    }

    private static void restore(MainActivity a) {
        try {
            SharedPreferences p = a.prefs();
            fetchedAt = p.getLong("news_at3", 0);
            JSONObject all = new JSONObject(p.getString("news_cache3", "{}"));
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                String url = it.next();
                JSONArray arr = all.getJSONArray(url);
                List<Headline> items = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) items.add(new Headline(arr.getJSONArray(i).getString(0), arr.getJSONArray(i).getLong(1), arr.getJSONArray(i).optString(2)));
                cache.put(url, items);
            }
            // Logos already on disk: read in the background, not on the main thread as the home screen first shows
            // (a few dozen pictures, each read and decoded). The Daily Brief draws them when it opens.
            final File dir = a.getFilesDir();
            Ui.work(() -> {
                File[] files = dir.listFiles();
                if (files == null) return;
                for (File f : files) {
                    String n = f.getName();
                    if (!n.startsWith("logo_") || !n.endsWith(".png")) continue;
                    String site = n.substring(5, n.length() - 4);
                    if (logos.containsKey(site)) continue;
                    Bitmap b = BitmapFactory.decodeFile(f.getPath());
                    if (b != null) logos.putIfAbsent(site, b);
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "restore failed: " + e.getClass().getSimpleName());
        }
    }

    private static final Pattern ITEM = Pattern.compile("<(item|entry)[ >].*?</\\1>", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.DOTALL);
    /** A story's picture: a media thumbnail or content element, an image enclosure, or the first image in its text. */
    private static final Pattern IMAGE = Pattern.compile(
            "<(?:media:thumbnail|media:content|enclosure)[^>]*?url=\"([^\"]+?\\.(?:jpe?g|png|webp)[^\"]*)\"|<(?:media:thumbnail|media:content)[^>]*?url=\"([^\"]+)\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WHEN = Pattern.compile("<(pubDate|updated|published|dc:date)[^>]*>(.*?)</\\1>", Pattern.DOTALL);

    /** Titles and times of the first few items of an RSS or Atom feed. */
    private static List<Headline> parse(String xml) {
        List<Headline> out = new ArrayList<>();
        Matcher m = ITEM.matcher(xml);
        while (m.find() && out.size() < PER_FEED) {
            String item = m.group();
            Matcher t = TITLE.matcher(item);
            if (!t.find()) continue;
            String title = t.group(1).replace("<![CDATA[", "").replace("]]>", "").trim();
            title = Html.fromHtml(title).toString().replace('\n', ' ').trim();
            if (title.isEmpty()) continue;
            Matcher w = WHEN.matcher(item);
            Matcher im = IMAGE.matcher(item);
            String image = im.find() ? Html.fromHtml(im.group(1) != null ? im.group(1) : im.group(2)).toString() : "";
            out.add(new Headline(title, w.find() ? millis(w.group(2).trim()) : 0, image.startsWith("http") ? image : ""));
        }
        return out;
    }

    private static final String[] DATE_FORMATS = {"EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSSZ", "EEE, dd MMM yyyy HH:mm Z"};

    private static long millis(String when) {
        String s = when.replaceAll("([+-]\\d\\d):(\\d\\d)$", "$1$2");
        for (String f : DATE_FORMATS) {
            try {
                SimpleDateFormat df = new SimpleDateFormat(f, Locale.US);
                if (f.endsWith("'Z'")) df.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                return df.parse(s).getTime();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    /** "12m", "3h", "2d" since the given time; empty when unknown. */
    private static String ago(long when) {
        if (when == 0) return "";
        long mins = (System.currentTimeMillis() - when) / 60000;
        if (mins < 0) return "";
        if (mins < 60) return Math.max(1, mins) + "m";
        if (mins < 60 * 36) return mins / 60 + "h";
        return mins / 1440 + "d";
    }

    // ---- plumbing --------------------------------------------------------------------------------

    private int px(float dpv) {
        return (int) (dpv * d);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        // A soft shadow only under large type. Under every line of a long list it cost a third of the frame
        // rate on this stick (the shadows no longer fit its cache and were remade each frame); the page behind
        // is dark and blurred, so small text reads without one.
        if (sp >= 20) t.setShadowLayer(7f, 0f, 1f, 0x73000000);
        return t;
    }

    /** Nothing, as a background. Swapping a background for none asks for a layout; swapping it for this does not. */
    private static android.graphics.drawable.Drawable clear() {
        return new android.graphics.drawable.ColorDrawable(0);
    }
}
