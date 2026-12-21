package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * tvOS style home: black, a pinned dock row, an app grid, and one glass highlight that springs between tiles.
 */
public class MainActivity extends Activity implements AppAdapter.TileListener {

    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    /** True while the home screen is in front; read by HomeWatchService. */
    static volatile boolean resumed;
    /** The launcher's one screen, for the instant Home cover (HomeCover) to mirror while it is off screen. */
    static java.lang.ref.WeakReference<MainActivity> instance;
    /** Set when an app is opened from here, so coming back lands on the Resume button. */
    static boolean launchedApp;
    /** The last app was opened with the Resume button (not its tile). */
    static boolean fromResume;
    private static final long MINUTE_MS = 60_000L;
    private String liveTvPkg;

    AppAdapter adapter;
    RecyclerView grid;
    FrameLayout root;
    private GlassView glass;
    private View ambient;
    private TextView heroName;
    private View dockDot;
    // macOS dock magnification: focused icon and its neighbours grow from their bottom edge and lift.
    private static final float DOCK_MAGNIFY = 1.20f;
    private static final float DOCK_NEIGHBOUR = 1.05f;
    private static final float DOCK_LIFT_DP = 10f;
    private static final float DOCK_NEIGHBOUR_LIFT_DP = 4f;
    private GradientDrawable ambientGlow;
    private int ambientColor;
    private boolean heroShown;
    private TextView greeting;
    Weather weather;
    /** When the home screen went behind an app that Watch Next (or the Daily Brief) opened; 0 if it did not. */
    private long leftForApp;
    TextView btnResume, btnSleep, btnSearch;
    /** One search for apps, the IPTV library, films and series: a clear layer over the home screen. */
    final SearchOverlay search = new SearchOverlay(this);

    /** The home screen is out of view (an app is in front): pictures the IPTV screens were holding are let go. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // The picture memory follows how short memory is (keeps half, a quarter or nothing; all when hidden).
        IptvStore.onTrim(level);
        // Watch Next and the Brief keep a little when the home screen just goes behind an app (that happens every
        // time one opens), so their pictures need not all load again on the way back; all go when memory is short.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE
                || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) Today.trimPictures(true);
        else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) Today.trimPictures(false);
    }

    /** A key handled the ordinary way, for a layer that takes only some keys itself. */
    boolean plainKey(KeyEvent e) {
        return super.dispatchKeyEvent(e);
    }

    /** The glass tray the dock rests on; the focused app's colour shows as light inside it. */
    View dockTray;
    private int trayColor;
    private boolean freshStart = true;
    // Edit mode: hold OK on a tile; arrows move it, Play/Pause removes it, Menu shows app info, OK or Back ends it.
    private boolean editMode, editArmed;
    private View editHint;
    // Wallpaper choice: -1 rotate through all, 0..n-1 one pinned photo, WALLPAPER_DARK plain dark.
    static final int WALLPAPER_ROTATE = -1, WALLPAPER_DARK = 99;
    // Night dim: a warm, darker veil over the home screen from the chosen hour until 6 AM. 0 = off.
    View nightVeil;
    // Quiet mode: after a pause with no key press everything but the clock fades off the wallpaper.
    static final int[] QUIET_SECONDS = {15, 25, 60};
    private boolean quietNow;
    final Runnable goQuiet = () -> setQuiet(true);
    private ImageView bgPhoto;
    private volatile int bgRes;
    private TextView btnWifi;
    private SpringAnimation springX, springY;
    private float glassTargetX, glassTargetY;
    private boolean glassShown;
    int lastFocused = 0;
    float density;

    final Handler handler = new Handler(Looper.getMainLooper());
    private static final int COLOR_WARN = 0xFFFFB340;   // connected, no internet
    private static final int COLOR_ERROR = 0xFFFF5A52;  // no network
    private static final int[] WIFI_ICONS = {R.drawable.ic_wifi_1, R.drawable.ic_wifi_2, R.drawable.ic_wifi};
    // Refresh the Wi-Fi pill as soon as the connection changes, not on the next minute tick.
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(@NonNull Network n) {
            handler.post(() -> {
                updateWifiLabel();
                if (resumed) weather.refresh(false);    // a stick that booted before the Wi-Fi gets its weather now
            });
        }
        @Override public void onLost(@NonNull Network n) { handler.post(MainActivity.this::updateWifiLabel); }
        @Override public void onCapabilitiesChanged(@NonNull Network n, @NonNull NetworkCapabilities c) {
            handler.post(MainActivity.this::updateWifiLabel);
        }
        @Override public void onLinkPropertiesChanged(@NonNull Network n, @NonNull LinkProperties p) {
            handler.post(MainActivity.this::updateWifiLabel);
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            updateGreeting();
            updateBackground();
            updateWifiLabel();
            updateNightVeil();
            Today.update(MainActivity.this, false);     // refreshes the headlines when they are over an hour old
            weather.refresh(false);                      // likewise the weather after 30 minutes, on a home screen left up
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (SafeMode.on(this)) {
            // Crashed three times in ten minutes: the plain recovery screen, not this one (see SafeMode).
            super.onCreate(savedInstanceState);
            startActivity(new Intent(this, SafeMode.Recovery.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        if (!watchingScreen) {
            watchingScreen = true;
            getApplicationContext().registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    slept = true;                      // "Who's watching?" when the home screen shows next
                    NightCheck.screenOff(c);           // the overnight check waits for 45 minutes of this
                    ProfileMove.keepFresh(c, false);   // the main profile's file for another TV, if it changed
                }
            }, new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF));
        }
        super.onCreate(savedInstanceState);
        Kit.netCache(getCacheDir());          // public answers kept on the stick (once per run; see Kit.netCache)
        // The Home cover mirrors this screen from now on, not only after its first onResume: a rebuild while the
        // launcher is behind an app (IPTV's "Received setup") makes a new screen that is not resumed until it shows,
        // and the cover went on mirroring (and passing keys to) the destroyed one meanwhile.
        instance = new java.lang.ref.WeakReference<>(this);
        UiAudit.attach(this);
        HomeWatchService.setEnabled(this, true);   // Home always opens this launcher
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        sheet = new Sheet(this);      // both need the density, so they are made after it is known
        today = new Today(this);
        picker = new Profiles.Picker(this);
        Charts.kid = Profiles.kid(this);
        Profiles.forgetGuest(this);          // once: a visitor's history left by the old Guest profile goes
        Charts.rebuild(Profiles.prefs(this));
        Ui.FOCUS = Extras.themeColor(Profiles.prefs(this));        // the theme's colour of focus light
        COLUMNS = Math.max(1, getResources().getInteger(R.integer.columns));
        liveTvPkg = getString(R.string.live_tv_package).trim();

        root = findViewById(R.id.root);
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            Ui.keepInk();                  // selected things stay white with dark words (Ui.select)
            return true;
        });
        glass = findViewById(R.id.glass);
        ambient = findViewById(R.id.ambient);
        heroName = findViewById(R.id.heroName);
        dockDot = findViewById(R.id.dockDot);
        ambientGlow = new GradientDrawable();
        ambientGlow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        ambientGlow.setGradientCenter(0.5f, 1.05f);   // rises from the dock
        ambient.setBackground(ambientGlow);
        ambient.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                ambientGlow.setGradientRadius((r - l) * 0.46f));
        greeting = findViewById(R.id.greeting);
        // Weather, forecast, second clock and status are overlays, so they never push the top bar or grid around.
        weather = new Weather(this, (android.widget.FrameLayout) findViewById(android.R.id.content));
        news = new TextView(this);
        news.setTextColor(0xD9FFFFFF);
        news.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
        news.setShadowLayer(6f, 0f, 1f, 0x80000000);
        news.setSingleLine(true);
        news.setEllipsize(android.text.TextUtils.TruncateAt.END);
        news.setMaxWidth((int) (620 * density));
        news.setVisibility(View.GONE);
        android.widget.LinearLayout.LayoutParams nl = new android.widget.LinearLayout.LayoutParams(-2, -2);
        nl.topMargin = (int) (6 * density);
        nl.setMarginStart((int) (2 * density));
        weather.homeColumn().addView(news, nl);
        Frost.flat = lite(prefs());
        weather.setLite(Frost.flat);
        bgPhoto = findViewById(R.id.bgPhoto);
        if (Extras.on(Profiles.prefs(this), "x_season") && !lite(Profiles.prefs(this))) {
            // Seasonal dress (an extra): over the wallpaper, under everything else.
            SeasonView season = new SeasonView(this);
            ViewGroup under = (ViewGroup) bgPhoto.getParent();
            if (season.inSeason()) under.addView(season, under.indexOfChild(bgPhoto) + 1, new ViewGroup.LayoutParams(-1, -1));
        }
        if (!lite(Profiles.prefs(this))) {
            // While music plays the wallpaper becomes the song (an extra, Music on Home).
            music = new MusicBackdrop(this);
            ViewGroup under = (ViewGroup) bgPhoto.getParent();
            under.addView(music, under.indexOfChild(bgPhoto) + 1, new ViewGroup.LayoutParams(-1, -1));
        }
        weather.setOnUpdate(() -> {
            today.weatherCame();                  // only Prelude shows the weather: Encore is not rebuilt for it
        });
        btnWifi = findViewById(R.id.btnWifi);

        grid = findViewById(R.id.grid);
        dockTray = new View(this);
        dockTray.setBackground(Frost.panel(dockTray, 27 * density));
        dockTray.setAlpha(0f);
        root.addView(dockTray, 3, new FrameLayout.LayoutParams(10, 10));   // above the wallpaper, behind the apps
        // One span unit per cell of any dock size 1..COLUMNS: the dock row splits evenly, grid rows are COLUMNS wide.
        final int spans = lcmUpTo(COLUMNS);
        GridLayoutManager glm = new GridLayoutManager(this, spans);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return adapter.isDocked(position) ? spans / adapter.dockCount() : spans / COLUMNS;
            }
        });
        grid.setLayoutManager(glm);
        grid.setHasFixedSize(true);
        grid.setItemAnimator(null);

        grid.setLayoutAnimation(new LayoutAnimationController(
                AnimationUtils.loadAnimation(this, R.anim.tile_enter), 0.06f));
        adapter = new AppAdapter(this, this, COLUMNS);
        // An install, removal or update makes the next reload scan the apps again; nothing else does.
        android.content.IntentFilter pkgs = new android.content.IntentFilter();
        pkgs.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgs.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgs.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgs.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgs.addDataScheme("package");
        registerReceiver(pkgReceiver, pkgs);
        grid.addItemDecoration(new DockDecoration(adapter, COLUMNS, density));
        grid.setAdapter(adapter);

        // tvOS layout: push the dock row to the bottom of the screen; the grid hides below until you press Down.
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            int dockRow = (int) ((109 + 6 + 12) * density);   // item height plus DockDecoration offsets
            int want = Math.max(0, h - dockRow + (int) (8 * density));
            // The selected tile's name ends about 490 dp down the screen, not at its very bottom: the room under
            // the last scrolled row is whatever lies between that line and the grid's own 40 dp margin.
            int[] where = new int[2];
            grid.getLocationInWindow(where);
            // The name is drawn under its tile, past the item's own box (about 30 dp): the item itself may reach only
            // 460 dp, so its name ends near 490 dp (measured on the TV: it ended at 523 dp with 490 here).
            int keep = (int) (40 * density) + Math.max(0, (int) (where[1] + h - 40 * density - 460 * density));
            if (grid.getPaddingTop() != want || grid.getPaddingBottom() != keep) {
                grid.setPadding(grid.getPaddingLeft(), want, grid.getPaddingRight(), keep);
            }
        });

        // Keep the glass glued to its tile while the grid scrolls.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                updateTray();
                if (!glassShown) return;
                glassTargetY -= dy;
                if (springY.isRunning()) springY.animateToFinalPosition(glassTargetY);
                else glass.setTranslationY(glassTargetY);
            }
        });

        // Liquid feel: soft springs on the highlight's position.
        springX = new SpringAnimation(glass, DynamicAnimation.TRANSLATION_X);
        springY = new SpringAnimation(glass, DynamicAnimation.TRANSLATION_Y);
        for (SpringAnimation s : new SpringAnimation[]{springX, springY}) {
            s.setSpring(new SpringForce().setStiffness(320f).setDampingRatio(0.9f));   // glides and settles: no bounce past the tile
        }

        View btnInputs = findViewById(R.id.btnInputs);
        View btnSettings = findViewById(R.id.btnSettings);
        btnInputs.setOnClickListener(v -> showInputs());
        btnWifi.setOnClickListener(v -> open(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        // The gear is the only button left on the top bar: it opens the Control Center (so does Menu).
        btnSettings.setOnClickListener(v -> showControlCenter());

        // Keep focus on the top bar at its ends and at the top: Android's focus finder would otherwise
        // jump to a tile far below when there is nothing in that direction.
        View.OnKeyListener pillKeys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && isLeftmostPill(v)) {
                // Left past the first button on the top bar (Search) opens Encore, like Left past the first app.
                if (event.getRepeatCount() == 0 && (Today.enabled(prefs()) || Today.moviesOn(prefs()))) today.show();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnSettings) {
                showControlCenter();          // Right past the gear slides the Control Center in
                return true;
            }
            return false;
        };
        btnInputs.setOnKeyListener(pillKeys);
        btnWifi.setOnKeyListener(pillKeys);
        btnSettings.setOnKeyListener(pillKeys);

        // Extra pills left of Inputs: reopen the last app, and a sleep timer.
        ViewGroup bar = (ViewGroup) btnInputs.getParent();
        btnResume = (TextView) getLayoutInflater().inflate(R.layout.pill_button, bar, false);
        btnResume.setId(R.id.btnResume);
        btnSleep = (TextView) getLayoutInflater().inflate(R.layout.pill_button, bar, false);
        btnSleep.setId(R.id.btnSleep);
        bar.addView(btnResume, 0);
        bar.addView(btnSleep, 1);
        btnResume.setOnKeyListener(pillKeys);
        btnSleep.setOnKeyListener(pillKeys);
        btnResume.setOnClickListener(v -> {
            if (musicOnBar) {
                showMusic();
                return;
            }
            String pkg = Profiles.prefs(this).getString("last_app", "");
            // The IPTV player was last: straight back to what it played (a channel tunes at once; a film or an
            // episode plays from where it was left, or the next episode).
            final IptvStore.Seen was = resumeIptv;
            if (was != null && pkg.equals(getPackageName())) {
                vpnGate(pkg, Profiles.prefs(this).getString("last_app_label", ""), () -> {
                    launchedApp = true;
                    fromResume = true;
                    Intent go = iptvIntent(this, was.itemKey)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (was.dur <= 0) go.putExtra("tune", true);
                    else go.putExtra("play", true);
                    open(go);
                });
                return;
            }
            Intent last = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (last == null) last = getPackageManager().getLaunchIntentForPackage(pkg);
            if (last != null) {
                final Intent go = last;
                vpnGate(pkg, Profiles.prefs(this).getString("last_app_label", ""), () -> {
                    launchedApp = true;
                    fromResume = true;           // Home comes back to this button, where the app was opened
                    open(go);
                });
            }
        });
        btnSleep.setOnClickListener(v -> {
            SleepTimer.cycle(this);
            btnSleep.setText(SleepTimer.label());
        });
        // Search (an extra): one search for apps, the IPTV library, films and series.
        btnSearch = (TextView) getLayoutInflater().inflate(R.layout.pill_button, bar, false);
        btnSearch.setId(View.generateViewId());
        btnSearch.setText("\u2315   Search");
        btnSearch.setOnKeyListener(pillKeys);
        btnSearch.setNextFocusDownId(R.id.grid);
        btnSearch.setOnClickListener(v -> search.show(null));
        bar.addView(btnSearch, 0);
        // Tonight (an extra): from 6 PM, one thing to watch, a press away. Filled in on every return home.
        btnTonight = (TextView) getLayoutInflater().inflate(R.layout.pill_button, bar, false);
        btnTonight.setId(View.generateViewId());
        btnTonight.setVisibility(View.GONE);
        btnTonight.setOnKeyListener(pillKeys);
        btnTonight.setNextFocusDownId(R.id.grid);
        btnTonight.setTextColor(0xFFFFFFFF);
        btnTonight.setShadowLayer(7f, 0f, 1f, 0x80000000);
        btnTonight.setMaxWidth((int) (205 * density));     // until fitTonight gives it the room that is left
        btnTonight.setSingleLine(true);
        btnTonight.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(btnTonight, bar.indexOfChild(btnResume) + 1);
        // The pill takes only the room left between the date and the other buttons (the weekday, the Resume
        // button and Search all change how much that is); with too little room it steps aside rather than overlap.
        final View dateBlock = findViewById(R.id.leftBlock);
        final ViewGroup topRow = (ViewGroup) bar.getParent();
        topRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            fitTonight(dateBlock, bar);
            fitTopBar(topRow, dateBlock, bar);
        });

        // Who is watching: the active profile's picture, between Resume and the gear. OK changes profile.
        final FrameLayout who = new FrameLayout(this);
        btnProfile = who;
        who.setId(View.generateViewId());
        who.setFocusable(true);
        who.setClickable(true);
        who.setContentDescription("Change profile");
        int ring = (int) (3 * density);
        who.setPadding(ring, ring, ring, ring);
        showWho();
        for (ViewParent up = bar; up instanceof ViewGroup; up = up.getParent()) {
            ((ViewGroup) up).setClipChildren(false);  // the focused picture grows a little past the bar
            ((ViewGroup) up).setClipToPadding(false);
        }
        final Runnable paintWho = () -> {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(0x00000000);
            g.setStroke((int) (2 * density), who.isFocused() ? 0xFFFFFFFF : 0x59FFFFFF);
            who.setBackground(g);
            who.animate().scaleX(who.isFocused() ? 1.12f : 1f).scaleY(who.isFocused() ? 1.12f : 1f).setDuration(Ui.FOCUS_MS).start();
        };
        who.setOnFocusChangeListener((v, f) -> paintWho.run());
        paintWho.run();
        who.setOnClickListener(v -> picker.show(true));
        who.setOnKeyListener(pillKeys);
        who.setNextFocusDownId(R.id.grid);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams((int) (42 * density), (int) (42 * density));
        wl.setMarginStart((int) (10 * density));
        bar.addView(who, bar.indexOfChild(btnSettings), wl);

        // Calmer home: everything except the gear lives in the Control Center now.
        btnInputs.setVisibility(View.GONE);
        btnWifi.setVisibility(View.GONE);
        btnSleep.setVisibility(View.GONE);
        btnResume.setCompoundDrawablePadding((int) (8 * density));
// On clear glass the label and the gear stay white whether or not they have focus.
        btnResume.setTextColor(0xFFFFFFFF);
        btnResume.setShadowLayer(7f, 0f, 1f, 0x80000000);
        ((TextView) btnSettings).setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        for (View pill : new View[]{btnResume, btnSettings, btnTonight}) {
            android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
            st.addState(new int[]{android.R.attr.state_focused}, Frost.glass(pill, -1, true, Ui.FOCUS));
            st.addState(new int[]{}, Frost.glass(pill, -1, false, Ui.FOCUS));
            pill.setBackground(st);
            Ui.watch(pill);                // selected: white with dark words (the state list alone left the words white)
        }
        heroName.setBackground(Frost.panel(heroName, -1));

        // Hide the glass when focus leaves the tiles.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            if (newF == btnResume || oldF == btnResume) showResumeTip(newF == btnResume);
            boolean onTile = newF != null && newF.getId() == R.id.card;
            if (!onTile) {
                hideGlass();
                hideHero();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        SafeMode.fireHomeDone(this);          // back on TV Home: Amazon's home is no longer wanted
        instance = new java.lang.ref.WeakReference<>(this);
        Reminders.inFront(this);
        Reminders.schedule(this);           // the Guide's reminders, set again if the app was stopped
        // The edge pills are placed with the dock; on coming back the dock is laid out a moment after this, so they
        // are placed again then (they used to stay hidden until the selector moved).
        if (grid != null) {
            grid.postDelayed(this::updateTray, 250);
            grid.postDelayed(this::updateTray, 700);
        }
        HomeCover.hide();
        ProfileMove.homeShown(this);         // keeps the main profile's file fresh, at most hourly
        weather.refresh(false);
        HomeNews.update(this, news);
        if (Bedtime.now(this) && picker != null) {
            // A child's profile past its bedtime: who's watching? (leaving a child's profile asks the Kids lock PIN)
            notice("It's bedtime");
            picker.show();
        }
        if (grid != null) grid.postDelayed(() -> {
            if (hasWindowFocus() && !isFinishing()) SafeMode.stable(this);     // 15 s of Home without a crash
        }, SafeMode.STABLE);
        // Once a day, quietly: a newer version from GitHub is checked, then offered with Fire TV's own "Install?"
        // screen. Never while something plays (Updater.busy), never on a child's profile.
        if (Updater.due(this) && !Profiles.kid(this) && !Updater.busy(this)) {
            Updater.check(this, true, (words, installing) -> notice(words));
        }
        Today.update(this, false);
        today.stayOpen = false;
        leftForApp = 0;
        updateTonight();
        if (slept && Extras.on(prefs(), "x_morning")
                && java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 10) morning = true;
        // Started by the IPTV player for one person's page (the home screen itself had been closed meanwhile):
        // whoever is watching is already known, so the page opens without "Who's watching?" in between.
        final Intent started = getIntent();
        if (firstShow && ownStart(started) && started.getStringArrayExtra("open_person") != null) {
            firstShow = false;
            final String[] who = started.getStringArrayExtra("open_person");
            started.removeExtra("open_person");
            grid.postDelayed(() -> today.openPersonFromOutside(who), 500);
        }
        // The same for the IPTV player's "More in Encore" card: the More like page, with no "Who's watching?".
        if (firstShow && ownStart(started) && started.getStringArrayExtra("open_like") != null) {
            firstShow = false;
            final String[] t = started.getStringArrayExtra("open_like");
            started.removeExtra("open_like");
            grid.postDelayed(() -> today.openLikeFromOutside(t), 500);
        }
        // The same for an IPTV title page's Encore links: a title's own page, or a collection's or connection's.
        if (firstShow && ownStart(started) && started.getStringArrayExtra("open_title") != null) {
            firstShow = false;
            final String[] t = started.getStringArrayExtra("open_title");
            started.removeExtra("open_title");
            grid.postDelayed(() -> today.openTitleFromOutside(t), 500);
        }
        if (firstShow && ownStart(started) && started.getStringArrayExtra("open_collection") != null) {
            firstShow = false;
            final String[] c = started.getStringArrayExtra("open_collection");
            started.removeExtra("open_collection");
            grid.postDelayed(() -> today.openCollectionFromOutside(c), 500);
        }
        // Started by `--ez closepicker true` (testing from a computer): no "Who's watching?" this time.
        if (Kit.fromAdb(started, HOOKS) && started.getBooleanExtra("closepicker", false)) {
            started.removeExtra("closepicker");
            slept = false;
            firstShow = false;
        }
        if (slept || firstShow) {            // just started, or back from sleep: who is watching?
            slept = false;
            firstShow = false;
            // Always the cards, with Back doing nothing: a PIN pad left up when the TV slept (setting a PIN in
            // More settings, the Kids lock for the Control Center) is not what anyone waking it expects.
            picker.show(false);
        }
        resumed = true;
        if (Profiles.entering) {             // a profile was just chosen: arrive, do not just appear
            Profiles.entering = false;
            arrive(true);
        }
        applyContrast();
        btnSleep.setText(SleepTimer.label());
        String lastPkg = Profiles.prefs(this).getString("last_app", "");
        boolean canResume = !lastPkg.isEmpty() && (getPackageManager().getLeanbackLaunchIntentForPackage(lastPkg) != null
                || getPackageManager().getLaunchIntentForPackage(lastPkg) != null);
        resumeWords(lastPkg);
        btnResume.setVisibility(canResume ? View.VISIBLE : View.GONE);
        resumeShown = canResume;
        NowPlaying.get(this).listen(musicWatch);
        NowPlaying.get(this).refresh();
        if (music != null) music.resume();     // after listen(): the song is worked out again first
        Charts.payPicks(this);                 // a mark made in IPTV while no Home existed: fresh recommendations
        btnSearch.setVisibility(Extras.on(prefs(), "x_search") ? View.VISIBLE : View.GONE);
        glassShown = false;
        glass.setAlpha(0f);
        heroShown = false;
        heroName.setAlpha(0f);
        dockDot.setAlpha(0f);
        ambient.setAlpha(0f);
        adapter.rebound = false;
        adapter.reload();
        if (freshStart) grid.scheduleLayoutAnimation();   // the entrance animation plays once, not on every return
        updateNightVeil();
        armQuiet();
        updateGreeting();
        updateBackground();
        if (drift != null) drift.resume();
        updateWifiLabel();
        handler.postDelayed(minuteTick, MINUTE_MS);
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null && !netWatched) {
            cm.registerDefaultNetworkCallback(networkCallback);
            netWatched = true;
        }

        // Return to the tile we left from, or the first one.
        grid.post(() -> {
            if (freshStart) {            // first show: the app used last, else the first dock app
                freshStart = false;
                lastFocused = Math.max(0, adapter.positionOf(prefs().getString("last_app", "")));
                focusTile(lastFocused);
                return;
            }
            // Back from an app: the selector returns to where the app was opened from, its tile (Resume is one
            // Up away) or the Resume button itself.
            boolean viaResume = launchedApp && fromResume;
            launchedApp = false;
            fromResume = false;
            if (viaResume && btnResume.getVisibility() == View.VISIBLE) {
                btnResume.requestFocus();
                return;
            }
            View focused = getCurrentFocus();
            RecyclerView.ViewHolder fh = focused != null ? grid.findContainingViewHolder(focused) : null;
            if (fh != null) {
                // The tiles were redrawn under a tile that kept the selection: give it its selected look again.
                if (adapter.rebound && focused.getId() == R.id.card && fh.getBindingAdapterPosition() >= 0)
                    onTileFocused(fh.getBindingAdapterPosition(), focused);
                return;
            }
            focusTile(lastFocused);
        });
    }

    /** Off screen: side pages and their views are dropped, so the launcher idles as small as it can. */
    @Override
    protected void onStop() {
        super.onStop();
        sheet.dismissNow();
        closeVpnAsk();
        if (!today.stayOpen) today.dismissNow();
        else leftForApp = System.currentTimeMillis();   // an app opened from Watch Next is in front now
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) slept = true;
    }

    private final android.content.BroadcastReceiver pkgReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (adapter == null) return;
            adapter.markDirty();
            // Installed or removed while Home is in front (an app store finishing in the background): the tiles follow
            // now, not on the next return to Home. The scan runs on the worker.
            if (resumed && !editMode) adapter.reload();
        }
    };

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(pkgReceiver);
        } catch (RuntimeException ignored) {
        }
        if (instance != null && instance.get() == this) instance = null;
        UiAudit.detach(this);
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        NowPlaying.get(this).stopListening(musicWatch);
        if (music != null) music.pause();      // its time line would otherwise tick twice a second behind the app
        Reminders.gone(this);
        ProfileMove.homeHidden();
        handler.removeCallbacks(goQuiet);
        if (quietNow) {
            quietNow = false;
            grid.setAlpha(1f);
            ((View) findViewById(R.id.btnSettings).getParent()).setAlpha(1f);
            weather.setHidden(false, 0);
        }
        if (editMode) {
            editMode = false;
            adapter.setEditMode(false);
            if (editHint != null) editHint.setAlpha(0f);
        }
        handler.removeCallbacks(minuteTick);
        if (drift != null) drift.pause();         // the moving wallpaper holds still while anything else is in front
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        // Only if onResume got as far as registering it: unregistering a callback that was never registered throws.
        if (cm != null && netWatched) cm.unregisterNetworkCallback(networkCallback);
        netWatched = false;
    }

    /** True while networkCallback is registered (between onResume and onPause). */
    private boolean netWatched;

    /**
     * The door the test hooks below come through: `am start -n com.gathin.tvhome/.Hooks --ez edit true` (an alias
     * of this screen only the adb shell can open). The same extras on an ordinary start do nothing.
     */
    static final String HOOKS = "Hooks";

    /**
     * A word known only inside this process. The IPTV player's own "open this person" starts carry it; another app
     * can send the same extra but not the word, so it can never skip or close "Who's watching?".
     */
    private static final String OWN_WORD = Long.toHexString(new java.security.SecureRandom().nextLong());

    /** The start the IPTV player uses to open one person's page here. */
    static Intent personIntent(Context c, String[] who) {
        return new Intent(c, MainActivity.class).putExtra("open_person", who).putExtra("own_word", OWN_WORD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /**
     * The start the IPTV player uses to open Encore's "More like" page for one title. `t` is Watch Next's entry
     * for it ({title, year, tomato, id, country, ...}). Only this app's own start opens it (the word), never another app's.
     */
    static Intent likeIntent(Context c, String[] t) {
        return new Intent(c, MainActivity.class).putExtra("open_like", t).putExtra("own_word", OWN_WORD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /**
     * The start the IPTV player uses to open a title's own Encore page. `item` is Watch Next's entry for it
     * ({title, year, tomato, id, country, ...}), as for likeIntent. Back from that page returns to IPTV.
     */
    static Intent titleIntent(Context c, String[] item) {
        return new Intent(c, MainActivity.class).putExtra("open_title", item).putExtra("own_word", OWN_WORD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /**
     * The start the IPTV player uses to open a collection's Encore page: `set` is what Franchise.Links gives
     * (row(), also(), a partOf entry: {kind, Wikidata id, name, ...}). Back from that page returns to IPTV.
     */
    static Intent collectionIntent(Context c, String[] set) {
        return new Intent(c, MainActivity.class).putExtra("open_collection", set).putExtra("own_word", OWN_WORD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** The same for one of Connections.shown's capsules: that connection's list of titles. */
    static Intent collectionIntent(Context c, Connections.Connection conn) {
        return collectionIntent(c, new String[]{Today.CONNECTION_MARK + conn.kind, conn.key, conn.label});
    }

    static boolean ownStart(Intent i) {
        return i != null && OWN_WORD.equals(i.getStringExtra("own_word"));
    }

    /**
     * A start of the IPTV player on a title (`item`, with `tune` or `play`) from this app itself: the player opens
     * or plays a title only for a start carrying this word, never for another installed app's.
     */
    static Intent iptvIntent(Context c, String itemKey) {
        return new Intent(c, IptvActivity.class).putExtra("item", itemKey).putExtra("own_word", OWN_WORD);
    }

    /** `am start -n com.gathin.tvhome/.Hooks --ez edit true` opens the home screen straight into edit mode (handy from a computer). */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Started again with nothing attached: that is the Home button (or this app's own tile). Home means the
        // home screen itself, so whatever page or panel is open slides away.
        if (intent != null && (intent.getExtras() == null || intent.getExtras().isEmpty())) {
            // Except once: Home pressed in an app that Watch Next (or the Daily Brief) opened comes back to that
            // page, where the viewer left it. Home pressed again, with the page in front, goes to the home screen.
            boolean backToPage = !resumed && today != null && today.isOpen() && today.stayOpen
                    && leftForApp > 0 && System.currentTimeMillis() - leftForApp < 6 * 3600_000L;
            if (search.isOpen()) search.close();
            // The quick menu goes whatever is under it (a search result's menu outlives a page that is not open).
            if (today != null) today.closeQuick();
            closeVpnAsk();
            if (sheet != null && sheet.isOpen()) sheet.close();
            if (today != null && today.isOpen() && !backToPage) today.close();
            if (editMode) stopEdit();
            // Home pressed while the screen is quiet (only the clock): show the home screen again, not a blank one.
            if (quietNow) {
                setQuiet(false);
                armQuiet();
            }
        }
        // The IPTV player asking for one person's page: an ordinary start, from this app itself. Without the word
        // (another app) it still opens for whoever is already watching, but never past "Who's watching?".
        if (intent != null && intent.getStringArrayExtra("open_person") != null && (ownStart(intent) || !picker.isOpen())) {
            final String[] who = intent.getStringArrayExtra("open_person");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> today.openPersonFromOutside(who), 300);
        }
        // The IPTV player asking for Encore's More like page for one title: only its own start, never another app's.
        if (ownStart(intent) && intent.getStringArrayExtra("open_like") != null) {
            final String[] t = intent.getStringArrayExtra("open_like");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> today.openLikeFromOutside(t), 300);
        }
        // An IPTV title page's Encore links (a title, a collection, a connection): only its own start, as above.
        if (ownStart(intent) && intent.getStringArrayExtra("open_title") != null) {
            final String[] t = intent.getStringArrayExtra("open_title");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> today.openTitleFromOutside(t), 300);
        }
        if (ownStart(intent) && intent.getStringArrayExtra("open_collection") != null) {
            final String[] c = intent.getStringArrayExtra("open_collection");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> today.openCollectionFromOutside(c), 300);
        }
        // IPTV's "Search Encore for ..." under its own results: Encore's search on those words.
        if (ownStart(intent) && intent.getStringArrayExtra("open_search") != null) {
            final String[] w = intent.getStringArrayExtra("open_search");
            if (picker.isOpen()) picker.close();
            if (w.length > 0) grid.postDelayed(() -> search.show(w[0], true), 300);
        }
        // Everything below is for testing from a computer, and only through the Hooks door.
        if (!Kit.fromAdb(intent, HOOKS)) return;
        if (intent.getBooleanExtra("edit", false)) grid.postDelayed(this::startEdit, 400);
        // For README screenshots, with nothing of the household's in them:
        //   --es demoprofile Alex   adds a grown-up's profile of that name (if missing) and switches to it
        //   --es demoplace Name     the weather line names this place until the app restarts (the setting is kept)
        //   --es demoend Alex       back to the main profile, and that profile removed with all it saved
        final String demoName = intent.getStringExtra("demoprofile");
        if (demoName != null) grid.postDelayed(() -> {
            String id = null;
            for (String[] p : Profiles.all(this)) if (p[1].equals(demoName)) id = p[0];
            if (id == null) {
                String[] made = Profiles.add(this, demoName, "", false);
                if (made == null) return;
                id = made[0];
            }
            if (picker.isOpen()) picker.close();
            Profiles.switchTo(this, id);
        }, 300);
        final String demoPlace = intent.getStringExtra("demoplace");
        if (demoPlace != null) {
            Weather.demoPlace = demoPlace;
            grid.postDelayed(weather::refreshLine, 300);
        }
        final String demoEnd = intent.getStringExtra("demoend");
        if (demoEnd != null) grid.postDelayed(() -> {
            for (String[] p : Profiles.all(this)) {
                if (!p[1].equals(demoEnd) || Profiles.isMain(p)) continue;
                final String id = p[0];
                if (Profiles.still(this, id)) {
                    getSharedPreferences(Profiles.GLOBAL, MODE_PRIVATE).edit().putString("profile", "main").commit();
                }
                Profiles.remove(this, id);
                Weather.demoPlace = null;
                Profiles.switchTo(this, "main");
                return;
            }
        }, 300);
        // For quick screenshots of the newer screens:
        //   --ez extraspage true        Settings → More (the switches, and THIS APP at the end)
        //   --es profilepage ID         a profile's page (a child's has Bedtime); "kid": the first child's
        //   --ez reportqr true          the problem report's QR code (saving one first if there is none)
        //   --es newstext "words"       the line under the clock says these words for a minute
        //   --es focustext "words"      then stands on the row with these words, scrolled into view
        if (intent.getBooleanExtra("extraspage", false)) grid.postDelayed(() -> {
            if (picker.isOpen()) picker.close();
            if (sheet.isOpen()) sheet.dismissNow();
            sheet.show(sheet::extrasPage, null);
        }, 300);
        String askedPage = intent.getStringExtra("profilepage");
        if ("kid".equals(askedPage)) {                     // the first child's profile, whatever its id
            askedPage = null;
            for (String[] p : Profiles.all(this)) if ("1".equals(p[2])) {
                askedPage = p[0];
                break;
            }
        }
        final String pageOf = askedPage;
        if (pageOf != null) grid.postDelayed(() -> {
            if (picker.isOpen()) picker.close();
            if (sheet.isOpen()) sheet.dismissNow();
            sheet.show(() -> sheet.profilePage(pageOf, null), null);
        }, 300);
        if (intent.getBooleanExtra("reportqr", false)) grid.postDelayed(() -> {
            if (sheet.isOpen()) sheet.dismissNow();
            if (Reports.newest() == null) Reports.saveNow("screenshot");   // a report to show: this TV's, scrubbed
            ReportQr.show(this);
        }, 300);
        final String newsWords = intent.getStringExtra("newstext");
        if (newsWords != null && news != null) grid.postDelayed(() -> {
            if (sheet.isOpen()) sheet.dismissNow();
            HomeNews.pin(news, newsWords);
        }, 300);
        final String focusWords = intent.getStringExtra("focustext");
        if (focusWords != null) Kit.focusTextSoon(this, focusWords);
        // `--ei trywp N` shows wallpaper N until the launcher restarts (for checking glass against any picture).
        if (intent != null && intent.getIntExtra("trywp", -1) >= 0) previewWallpaper(intent.getIntExtra("trywp", -1));
        if (intent != null && intent.getBooleanExtra("panel", false)) grid.postDelayed(this::showControlCenter, 400);
        if (intent != null && intent.getBooleanExtra("today", false)) grid.postDelayed(today::show, 400);
        // `--ei setlite 1` (or 0) switches Lite mode, as the Control Center switch does.
        if (intent != null && intent.getIntExtra("setlite", -1) >= 0) {
            setLite(intent.getIntExtra("setlite", 0) == 1);
        }
        // `--ez closepicker true` dismisses the "Who's watching?" screen (for checking the home screen from a computer).
        if (intent != null && intent.getBooleanExtra("closepicker", false)) picker.close();
        if (intent != null && intent.getBooleanExtra("person", false)) grid.postDelayed(today::showFirstPerson, 400);
        if (intent != null && intent.getIntExtra("own", 0) < 0) {
            final int which = intent.getIntExtra("own", 0), part = intent.getIntExtra("part", 0);
            grid.postDelayed(() -> {
                freshToday();
                today.showOwn(which, part);
            }, 400);
        }
        if (intent != null && intent.getBooleanExtra("appmenu", false)) grid.postDelayed(() -> {
            final String pkg = adapter.pkgAt(Math.max(0, lastFocused));
            if (!sheet.isOpen() && !pkg.isEmpty()) sheet.show(() -> sheet.appMenu(pkg), null);
        }, 400);
        if (intent != null && intent.getBooleanExtra("homehelp", false)) grid.postDelayed(() -> {
            if (!sheet.isOpen()) sheet.show(sheet::homePage, null);
        }, 400);
        // `--es searchnext "words"`: the search as Watch Next's own box opens it (Watch Next only).
        if (intent != null && intent.getStringExtra("searchnext") != null) {
            final String words = intent.getStringExtra("searchnext");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> search.show(words, true), 400);
        }
        if (intent != null && intent.getStringExtra("search") != null) {
            final String words = intent.getStringExtra("search");
            if (picker.isOpen()) picker.close();
            grid.postDelayed(() -> search.show(words), 400);
        }
        // `--es export_profile main` writes that profile's file for another TV where adb can pull it (log tag
        // TvHomeCmd: its name only); `--ez export_cleanup true` deletes those copies again once pulled.
        if (intent != null && intent.getStringExtra("export_profile") != null) {
            ProfileMove.exportLater(this, intent.getStringExtra("export_profile"), null);
        }
        if (intent != null && intent.getBooleanExtra("export_cleanup", false)) ProfileMove.cleanupLater(this);
        // `--es import_profile /sdcard/.../file.json --es import_as Sam` makes (or updates) a profile from a file.
        if (intent != null && intent.getStringExtra("import_profile") != null) {
            ProfileMove.importLater(this, intent.getStringExtra("import_profile"), intent.getStringExtra("import_as"), this::notice);
        }
        // Fire OS 8 lets neither the shell write into the app's folder nor the app read the shell's, so the
        // file can also come in the command itself: `--es import_data <gzip, then base64>`.
        if (intent != null && intent.getStringExtra("import_data") != null) {
            final String data = intent.getStringExtra("import_data");
            final String as = intent.getStringExtra("import_as");
            final java.io.File f = new java.io.File(getCacheDir(), "import.json");
            // Unpacking can be megabytes: off the main thread.
            new Thread(() -> {
                try {
                    byte[] zip = android.util.Base64.decode(data, android.util.Base64.DEFAULT);
                    try (java.io.InputStream in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(zip));
                         java.io.OutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[8192];
                        long total = 0;
                        for (int n; (n = in.read(buf)) > 0 && (total += n) <= 8_000_000L; ) out.write(buf, 0, n);
                    }
                    runOnUiThread(() -> ProfileMove.importLater(this, f.getPath(), as, line -> {
                        f.delete();
                        notice(line);
                    }));
                } catch (Exception e) {
                    f.delete();                    // no half-written file left to be read later
                    android.util.Log.i("TvHomeCmd", "import refused: the data could not be unpacked");
                }
            }, "import-unpack").start();
        }
        // `--es place_name "Midtown, Nashville" --es place_lat 36.15 --es place_lon -86.80` pins the weather's place.
        if (intent != null && intent.getStringExtra("place_name") != null) {
            try {
                String nm = intent.getStringExtra("place_name");
                Weather.usePlace(this, new Weather.Place(nm, nm, Double.parseDouble(intent.getStringExtra("place_lat")),
                        Double.parseDouble(intent.getStringExtra("place_lon"))));
                prefs().edit().remove("wx_at2").apply();
                android.util.Log.i("TvHomeCmd", "place set: " + nm);
            } catch (Exception e) {
                android.util.Log.i("TvHomeCmd", "place refused: " + e.getClass().getSimpleName());
            }
        }
        // `--es follow_league basketball/nba` follows a whole league (`--es unfollow_league` stops).
        if (intent != null && intent.getStringExtra("follow_league") != null) Sports.followLeague(prefs(), intent.getStringExtra("follow_league"), true);
        if (intent != null && intent.getStringExtra("unfollow_league") != null) Sports.followLeague(prefs(), intent.getStringExtra("unfollow_league"), false);
        // `--es extra_off x_morning` switches one of More settings' extras off (`--es extra_on` on).
        if (intent != null && intent.getStringExtra("extra_off") != null && intent.getStringExtra("extra_off").startsWith("x_"))
            prefs().edit().putBoolean(intent.getStringExtra("extra_off"), false).apply();
        if (intent != null && intent.getStringExtra("extra_on") != null && intent.getStringExtra("extra_on").startsWith("x_"))
            prefs().edit().putBoolean(intent.getStringExtra("extra_on"), true).apply();
        // `--ez prelude_on false` switches Prelude (the daily brief page) off, `true` on.
        if (intent != null && intent.hasExtra("prelude_on")) {
            prefs().edit().putBoolean("today_on", intent.getBooleanExtra("prelude_on", true)).apply();
            android.util.Log.i("TvHomeCmd", "prelude " + (Today.enabled(prefs()) ? "on" : "off"));
        }
        if (intent != null && intent.getBooleanExtra("extras", false)) grid.postDelayed(() -> {
            if (!sheet.isOpen()) sheet.show(sheet::extrasPage, null);
        }, 400);
        if (intent != null && intent.getIntExtra("mood", -1) >= 0) {
            final int which = intent.getIntExtra("mood", 0);
            grid.postDelayed(() -> today.showMood(which), 400);
        }
        if (intent != null && intent.getBooleanExtra("news", false)) grid.postDelayed(() -> {
            freshToday();
            today.show(Today.NEWS, false);
        }, 400);
        if (intent != null && intent.getBooleanExtra("seeall", false)) grid.postDelayed(today::showFirstDetail, 400);
        if (intent != null && intent.getBooleanExtra("title", false)) grid.postDelayed(today::showFirstTitle, 400);
        if (intent != null && intent.getBooleanExtra("wallpapers", false)) grid.postDelayed(() -> {
            if (!sheet.isOpen()) sheet.show(() -> sheet.wallpaperPage(prefs().getInt("wallpaper_folder", 0)), null);
        }, 400);
        if (intent != null && intent.getBooleanExtra("customize", false)) grid.postDelayed(() -> {
            if (!sheet.isOpen()) sheet.show(() -> sheet.settingsPage(sheet::close), null);
        }, 400);
    }

    /**
     * Test hooks that name a page start from a closed Encore: Today.show() does nothing while a page is up (a mood
     * list), so `--ez news true` left that page in front.
     */
    private void freshToday() {
        if (today.isOpen()) today.dismissNow();
    }

    @Override
    public void onBackPressed() {
        if (sheet.isOpen()) sheet.back();        // Back steps out of a sheet page, then out of the sheet
        else if (today.isOpen()) today.close();
        // Home screen: Back goes nowhere.
    }

    // ---- glass highlight -------------------------------------------------------------------------

    @Override
    public void onTileFocused(int position, View card) {
        lastFocused = position;
        grid.post(this::updateTray);
        if (editMode) card.post(() -> placeEditHint(card));
        if (adapter.isDocked(position)) {
            onDockFocused(position, card);
            return;
        }
        magnifyDock(-1);
        // Tile rect in root coordinates, using layout positions (ignores the scale animation).
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        float pad = 6f * density;        // matches GlassView's glow inset
        float w = card.getWidth() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float h = card.getHeight() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float x = r.exactCenterX() - w / 2f;
        float y = r.exactCenterY() - h / 2f;

        ViewGroup.LayoutParams lp = glass.getLayoutParams();
        if (lp.width != (int) w || lp.height != (int) h) {
            lp.width = (int) w;
            lp.height = (int) h;
            glass.setLayoutParams(lp);
            // The ring is drawn on the tile's own edge (GlassView insets by `pad`): the tile's own corner, not one
            // rounder by the padding, which cut inside the icon at its corners.
            glass.setRadius(Math.min(card.getWidth(), card.getHeight()) * AppAdapter.CORNER_RATIO * AppAdapter.FOCUS_SCALE);
        }
        glassTargetX = x;
        glassTargetY = y;
        if (!glassShown) {
            springX.cancel();
            springY.cancel();
            glass.setTranslationX(x);
            glass.setTranslationY(y);
            glass.animate().alpha(1f).setDuration(180).start();
            glassShown = true;
        } else {
            springX.animateToFinalPosition(x);
            springY.animateToFinalPosition(y);
        }
        View item = (View) card.getParent();
        hideHero();
        // Scroll just enough so the whole glass (not only the tile) is visible.
        Rect want = new Rect(0, -(int) pad * 2, item.getWidth(), item.getHeight() + (int) pad);
        grid.requestChildRectangleOnScreen(item, want, false);
        // And the name under it inside the TV's safe area: it is drawn past the item's box, so the scroll above
        // does not see it. Measured once the scroll has settled, then nudged up by what is still too low.
        final View name = item.findViewById(R.id.name);
        if (name != null) nudgeName(card, name, 0);
    }

    /**
     * Once the grid has stopped moving, scrolls up by whatever of the selected tile's name is still below the TV's
     * safe area. Coming down from the dock the grid is still gliding at the first look, so it looks again (it used to
     * give up then, and Hulu's name sat at the screen's bottom edge).
     */
    private void nudgeName(final View card, final View name, final int tries) {
        grid.postDelayed(() -> {
            if (!card.isFocused() || !name.isShown()) return;
            if (grid.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
                if (tries < 6) nudgeName(card, name, tries + 1);
                return;
            }
            int[] at = new int[2];
            name.getLocationOnScreen(at);
            int limit = getResources().getDisplayMetrics().heightPixels - (int) (40 * density);
            int over = at[1] + name.getHeight() - limit;
            if (over > 0) grid.smoothScrollBy(0, over, Ui.ease());
        }, tries == 0 ? 260 : 120);
    }

    // ---- top shelf -------------------------------------------------------------------------------

    private void onDockFocused(int position, View card) {
        hideGlass();
        View item = (View) card.getParent();
        int decoratedTop = item.getTop() - (int) (6 * density);
        int dy = decoratedTop - grid.getPaddingTop();
        if (Math.abs(dy) > 1) grid.smoothScrollBy(0, dy, Ui.ease());
        magnifyDock(position);
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        r.offset(0, -dy);
        showHero(position, r);
        // The first place is worked out ahead (the icon still growing, the row still gliding); once both have
        // settled the name goes where the icon really is, so it can never sit on the icon's top edge.
        final int at = position;
        heroName.removeCallbacks(heroSettle);
        heroSettle = () -> {
            if (card.isAttachedToWindow() && heroName.getAlpha() > 0f) placeHeroOver(card);
        };
        heroName.postDelayed(heroSettle, 260);
    }

    private Runnable heroSettle;

    /** The name above `card` as it is drawn now (grown and lifted), 8 dp clear of its top edge. */
    private void placeHeroOver(View card) {
        float[] box = {0, 0, card.getWidth(), card.getHeight()};
        card.getMatrix().mapPoints(box);                   // the icon's own scale and lift
        int[] c = new int[2], o = new int[2];
        ((View) card.getParent()).getLocationInWindow(c);  // the parent's place, the dock's glide included
        root.getLocationInWindow(o);
        float left = c[0] - o[0] + card.getLeft() + box[0], right = c[0] - o[0] + card.getLeft() + box[2];
        float top = c[1] - o[1] + card.getTop() + box[1];
        float edge = 48 * density, w = heroName.getMeasuredWidth();
        heroName.setX(Math.max(edge, Math.min((left + right) / 2f - w / 2f, root.getWidth() - edge - w)));
        heroName.setY(top - 8 * density - heroName.getMeasuredHeight());
    }

    private boolean dockResting;

    /** Scale dock icons by distance from the focused one; focused < 0 resets them all. */
    private void magnifyDock(int focused) {
        RecyclerView.LayoutManager lm = grid.getLayoutManager();
        if (lm == null) return;
        // Already at rest (the usual case, on every move between grid tiles): leave the dock's animations alone.
        if (focused < 0 && dockResting) return;
        dockResting = focused < 0;
        for (int i = 0; i < adapter.dockCount(); i++) {
            View item = lm.findViewByPosition(i);
            View card = item != null ? item.findViewById(R.id.card) : null;
            if (card == null) continue;
            int d = focused < 0 ? Integer.MAX_VALUE : Math.abs(i - focused);
            float s = d == 0 ? DOCK_MAGNIFY : d == 1 ? DOCK_NEIGHBOUR : 1f;
            float lift = d == 0 ? DOCK_LIFT_DP : d == 1 ? DOCK_NEIGHBOUR_LIFT_DP : 0f;
            // Already there (a dock icon far from the focus, on every move): leave it alone.
            if (card.getScaleX() == s && card.getScaleY() == s && card.getTranslationY() == -lift * density) continue;
            card.setPivotX(card.getWidth() / 2f);
            card.setPivotY(card.getHeight());
            card.animate().scaleX(s).scaleY(s).translationY(-lift * density)
                    .setDuration(160).setInterpolator(Ui.ease()).withLayer().start();
            // The shadow grows from the same point (the icon's bottom centre) so it stays under the icon.
            View shadow = item.findViewById(R.id.shadow);
            shadow.setPivotX(shadow.getWidth() / 2f);
            shadow.setPivotY(card.getBottom() - shadow.getTop());
            shadow.animate().scaleX(s).scaleY(s).translationY(-lift * density)   // on a layer, as the icon
                    .setDuration(160).setInterpolator(Ui.ease()).withLayer().start();
        }
    }

    // Name tooltip above the magnified icon, dot below it, and a soft glow in the app's colour.
    private void showHero(int position, Rect card) {
        if (heroName instanceof QuietText) ((QuietText) heroName).setTextInPlace(adapter.labelAt(position));
        else heroName.setText(adapter.labelAt(position));
        heroName.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        float iconTop = card.bottom - card.height() * DOCK_MAGNIFY - DOCK_LIFT_DP * density;
        float edge = 48 * density;
        heroName.setX(Math.max(edge, Math.min(card.exactCenterX() - heroName.getMeasuredWidth() / 2f,
                root.getWidth() - edge - heroName.getMeasuredWidth())));
        heroName.setY(iconTop - 8 * density - heroName.getMeasuredHeight());
        dockDot.setX(card.exactCenterX() - dockDot.getWidth() / 2f);
        dockDot.setY(card.bottom + 3 * density);
        heroName.animate().alpha(editMode ? 0f : 1f).setDuration(160).start();   // the edit popover sits there
        dockDot.animate().alpha(1f).setDuration(160).start();
        if (lite(prefs())) return;                 // no coloured glow behind the dock in Lite mode
        int color = adapter.ambientColorAt(position);
        if (!heroShown) {
            setAmbient(color);
            ambient.animate().alpha(1f).setDuration(600).start();
            heroShown = true;
        } else if (color != ambientColor) {
            ambient.animate().alpha(0.35f).setDuration(200).withEndAction(() -> {
                setAmbient(color);
                ambient.animate().alpha(1f).setDuration(500).start();
            }).start();
        }
    }

    /**
     * Sizes and places the glass tray under the dock row, and puts the focused app's colour inside it as a pool
     * of light under that app. Called whenever the dock moves or focus changes.
     */
    private android.graphics.drawable.GradientDrawable trayGlow;
    private int trayGlowColor = -1;

    void updateTray() {
        RecyclerView.LayoutManager lm = grid.getLayoutManager();
        int n = adapter == null ? 0 : adapter.dockCount();
        View a = lm == null || n == 0 ? null : lm.findViewByPosition(0), z = n == 0 || lm == null ? null : lm.findViewByPosition(n - 1);
        View ca = a == null ? null : a.findViewById(R.id.card), cz = z == null ? null : z.findViewById(R.id.card);
        if (ca == null || cz == null || ca.getWidth() == 0) {
            dockTray.setAlpha(0f);
            // The dock has scrolled away: nothing else would take the Encore hint off the app tiles.
            hideWayHint(160);
            return;
        }
        Rect ra = new Rect(0, 0, ca.getWidth(), ca.getHeight()), rz = new Rect(0, 0, cz.getWidth(), cz.getHeight());
        root.offsetDescendantRectToMyCoords(ca, ra);
        root.offsetDescendantRectToMyCoords(cz, rz);
        int padX = (int) (18 * density), padY = (int) (13 * density);
        // A magnified end app grows past its own place: the tray always has that much room at both ends, so it stays
        // inside the glass (Disney+ at the right end stuck out) and the tray never jumps wider as focus arrives.
        int grow = (int) (ra.width() * (DOCK_MAGNIFY - 1f) / 2f + 2 * density);
        int extraL = grow, extraR = grow;
        int w = rz.right - ra.left + 2 * padX + extraL + extraR, h = ra.height() + 2 * padY;
        ViewGroup.LayoutParams lp = dockTray.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            dockTray.setLayoutParams(lp);
        }
        dockTray.setX(ra.left - padX - extraL + grid.getTranslationX());
        dockTray.setY(ra.top - padY);
        dockTray.setAlpha(grid.getAlpha());
        // Coloured light inside the glass, pooled under the focused dock app.
        View f = getCurrentFocus();
        boolean onDock = f != null && f.getId() == R.id.card && adapter.isDocked(lastFocused) && !quietNow;
        // One glow, attached once and changed in place: giving the tray a new foreground on every move asked for a
        // layout of the whole home screen each time (measured: 32 ms a frame with 150 ms hitches along the dock).
        if (trayGlow == null) {
            trayGlow = new android.graphics.drawable.GradientDrawable();
            trayGlow.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
            trayGlow.setCornerRadius(27 * density);
            trayGlow.setAlpha(0);
            dockTray.setForeground(trayGlow);
        }
        if (onDock && trayColor != 0) {
            Rect rf = new Rect(0, 0, f.getWidth(), f.getHeight());
            root.offsetDescendantRectToMyCoords(f, rf);
            int c = trayColor & 0x00FFFFFF;
            if (c != trayGlowColor) {
                trayGlowColor = c;
                trayGlow.setColors(new int[]{0x8C000000 | c, 0x33000000 | c, 0x00000000 | c});
            }
            trayGlow.setGradientCenter((rf.exactCenterX() - (ra.left - padX - extraL)) / (float) w, 0.62f);
            trayGlow.setGradientRadius(h * 1.9f);
            trayGlow.setAlpha(255);
        } else {
            trayGlow.setAlpha(0);
        }
        dockTray.invalidate();
        placeWayHint(onDock && lastFocused == 0, ra, padX);
    }

    /**
     * A small glass capsule halfway down the left edge, "‹ Encore" in the page's own colours, while the first app is
     * selected: Left goes there from that app. It fades in with one gentle nudge to the left, once per visit.
     */
    private TextView wayHint;
    private boolean wayNudged;

    private static final android.view.animation.Interpolator HINT_EASE = Ui.ease();

    /**
     * One edge hint: a small capsule of dark glass with light words, made once. `tint` is a breath of colour in
     * the glass (none for Encore, cool for the Control Center), so the two read as a pair but not as the same.
     */
    private TextView edgePill(int tint) {
        TextView t = new TextView(this);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        t.setLetterSpacing(0.08f);
        t.setIncludeFontPadding(false);
        t.setPadding((int) (12 * density), (int) (5 * density), (int) (14 * density), (int) (6 * density));
        android.graphics.drawable.GradientDrawable glass = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x8C000000 | tint, 0x73000000 | tint});
        glass.setCornerRadius(100 * density);
        glass.setStroke(Math.max(1, (int) (0.75f * density)), 0x40FFFFFF);
        t.setBackground(glass);
        t.setAlpha(0f);
        t.setFocusable(false);
        root.addView(t, new FrameLayout.LayoutParams(-2, -2));
        return t;
    }

    private void placeWayHint(boolean onFirst, Rect first, int padX) {
        placeCenterHint();
        android.content.SharedPreferences p = prefs();
        boolean movies = !lite(p) && Today.moviesOn(p), news = !lite(p) && !movies && Today.enabled(p);
        // Always there on the home screen, quietly, at the middle of the left edge; brighter while the first app is
        // selected, since Left from there opens the page. Gone once the app rows scroll up, or it sits on their tiles.
        boolean show = (movies || news) && !editMode && !quietNow && grid.computeVerticalScrollOffset() == 0
                && (today == null || !today.isOpen())
                && (sheet == null || !sheet.isOpen()) && (search == null || !search.isOpen());
        if (wayHint == null) {
            if (!show) return;
            wayHint = edgePill(0x14141A);
        }
        if (!show || !onFirst) wayNudged = false;
        if (show) {
            String name = movies ? Today.NAME_MOVIES : Today.NAME_NEWS;
            // White words that read on any wallpaper; the chevron alone in the page's colour (Encore warm, Prelude cool).
            android.text.SpannableString words = new android.text.SpannableString("\u2039   " + name);
            words.setSpan(new android.text.style.ForegroundColorSpan(movies ? 0xFFFFC06E : 0xFFA6D4FF), 0, 1, 0);
            if (!words.toString().contentEquals(wayHint.getText())) wayHint.setText(words);   // not on every focus move: it re-measures
            wayHint.setTextColor(0xF2FFFFFF);
            wayHint.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            // Halfway down the left edge, inside the TV's safe margin. Placed by margins: its own translation is kept
            // for the nudge, which would otherwise undo the placing.
            int x = (int) (48 * density);
            int y = (root.getHeight() - wayHint.getMeasuredHeight()) / 2;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) wayHint.getLayoutParams();
            if (lp.leftMargin != x || lp.topMargin != y || lp.gravity != (android.view.Gravity.TOP | android.view.Gravity.START)) {
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                lp.leftMargin = x;
                lp.topMargin = y;
                wayHint.setLayoutParams(lp);
            }
        }
        float to = !show ? 0f : onFirst ? 1f : 0.8f;
        if (wayHint.getAlpha() == to) return;
        wayHint.animate().cancel();
        if (show && onFirst && !wayNudged) {
            wayNudged = true;
            wayHint.setTranslationX(6 * density);
            wayHint.animate().alpha(to).translationX(0f).setDuration(420)
                    .setInterpolator(HINT_EASE).withEndAction(() -> {
                        if (wayHint == null) return;
                        // One soft nudge towards the page: the way to go, said without words.
                        wayHint.animate().translationX(-5 * density).setDuration(260).setInterpolator(HINT_EASE)
                                .withEndAction(() -> wayHint.animate().translationX(0f).setDuration(320).start()).start();
                    }).start();
        } else {
            wayHint.animate().alpha(to).translationX(0f).setDuration(show ? 260 : 160).setInterpolator(HINT_EASE).start();
        }
    }

    /**
     * The Encore hint's twin on the right edge: "Control Center ›", the chevron cool. Right (past the last app or
     * the gear) and Menu open it. Brighter while the last dock app or the gear is selected, where Right leads in;
     * gone while the sheet or another page is open, in edit mode and Quiet (it cannot open then), in Lite mode
     * (just the clock and the apps), and once the app rows scroll up.
     */
    private TextView centerHint;
    private boolean centerNudged;

    private void placeCenterHint() {
        boolean show = !lite(prefs()) && !editMode && !quietNow && grid.computeVerticalScrollOffset() == 0
                && (today == null || !today.isOpen())
                && (sheet == null || !sheet.isOpen()) && (search == null || !search.isOpen());
        if (centerHint == null) {
            if (!show) return;
            centerHint = edgePill(0x141A24);                 // a breath of blue in the glass
            android.text.SpannableString words = new android.text.SpannableString("Control Center   ›");
            words.setSpan(new android.text.style.ForegroundColorSpan(0xFFA6D4FF), words.length() - 1, words.length(), 0);
            centerHint.setText(words);
            centerHint.setTextColor(0xF2FFFFFF);
        }
        View f = getCurrentFocus();
        int dockN = adapter == null ? 0 : adapter.dockCount();
        boolean onLast = f != null && !quietNow && (f.getId() == R.id.btnSettings
                || (f.getId() == R.id.card && dockN > 0 && lastFocused == dockN - 1 && adapter.isDocked(lastFocused)));
        if (!show || !onLast) centerNudged = false;
        if (show) {
            centerHint.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            // Halfway down the right edge, inside the TV's safe margin, as far in as the Encore hint is on the left.
            int x = (int) (48 * density);
            int y = (root.getHeight() - centerHint.getMeasuredHeight()) / 2;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) centerHint.getLayoutParams();
            if (lp.rightMargin != x || lp.topMargin != y || lp.gravity != (android.view.Gravity.TOP | android.view.Gravity.END)) {
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
                lp.rightMargin = x;
                lp.topMargin = y;
                centerHint.setLayoutParams(lp);
            }
        }
        float to = !show ? 0f : onLast ? 1f : 0.8f;
        if (centerHint.getAlpha() == to) return;
        centerHint.animate().cancel();
        if (show && onLast && !centerNudged) {
            centerNudged = true;
            centerHint.setTranslationX(-6 * density);
            centerHint.animate().alpha(to).translationX(0f).setDuration(420).setInterpolator(HINT_EASE).withEndAction(() -> {
                if (centerHint == null) return;
                // One soft nudge to the right, where the Control Center comes from.
                centerHint.animate().translationX(5 * density).setDuration(260).setInterpolator(HINT_EASE)
                        .withEndAction(() -> centerHint.animate().translationX(0f).setDuration(320).start()).start();
            }).start();
        } else {
            centerHint.animate().alpha(to).translationX(0f).setDuration(show ? 260 : 160).setInterpolator(HINT_EASE).start();
        }
    }

    /**
     * Fades the edge hints (Encore's and the Control Center's) out with the rest of the home screen (a side page,
     * Quiet). Nothing else redraws them while the home screen is away; updateTray brings them back once the apps
     * have faded in again.
     */
    private void hideWayHint(long ms) {
        wayNudged = false;
        centerNudged = false;
        if (centerHint != null && centerHint.getAlpha() != 0f) {
            centerHint.animate().cancel();
            centerHint.animate().alpha(0f).translationX(0f).setDuration(ms).start();
        }
        if (wayHint == null || wayHint.getAlpha() == 0f) return;
        wayHint.animate().cancel();
        wayHint.animate().alpha(0f).translationX(0f).setDuration(ms).start();
    }

    private void setAmbient(int color) {
        ambientColor = color;
        trayColor = color;
        int c = color & 0x00FFFFFF;
        // A quiet hint of the focused app's colour: muted, low opacity, pooled under the dock only, so the
        // wallpaper stays the picture and the focused tile (scale, lift, shine) carries the emphasis.
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] *= 0.55f;
        hsv[2] = Math.min(hsv[2], 0.80f);
        c = Color.HSVToColor(hsv) & 0x00FFFFFF;
        ambientGlow.setColors(new int[]{0x00000000 | c, 0x00000000 | c, 0x00000000 | c});   // colour lives in the dock tray now
        grid.post(this::updateTray);
    }

    void hideHero() {
        if (!heroShown) return;
        heroShown = false;
        heroName.animate().alpha(0f).setDuration(160).start();
        dockDot.animate().alpha(0f).setDuration(160).start();
        ambient.animate().alpha(0f).setDuration(300).start();
        magnifyDock(-1);
    }

    void hideGlass() {
        if (!glassShown) return;
        glassShown = false;
        glass.animate().alpha(0f).setDuration(160).start();
    }

    // ---- navigation ------------------------------------------------------------------------------

    @Override
    public boolean onTileVerticalKey(int position, int keyCode) {
        int count = adapter.getItemCount();
        int dock = adapter.dockCount();
        int target;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (position < dock) return false;             // dock row: let focus move to the top bar
            int col = (position - dock) % COLUMNS;
            if (position - dock < COLUMNS) {
                if (dock == 0) return false;
                target = Math.min(col, dock - 1);          // first grid row: up to the dock
            } else {
                target = position - COLUMNS;
            }
        } else {
            if (position < dock) {
                if (count == dock) return true;            // nothing below the dock
                target = Math.min(dock + position, count - 1);
            } else {
                int lastRowStart = dock + ((count - 1 - dock) / COLUMNS) * COLUMNS;
                if (position >= lastRowStart) return true; // already on the last row: stay put
                target = Math.min(position + COLUMNS, count - 1);
            }
        }
        focusTile(target);
        return true;
    }

    private static int lcmUpTo(int n) {
        int l = 1;
        for (int i = 2; i <= n; i++) {
            int a = l, b = i;
            while (b != 0) { int t = a % b; a = b; b = t; }
            l = l / a * i;
        }
        return l;
    }

    // ---- dock editing ----------------------------------------------------------------------------

    @Override
    public void onTileMenu(int position, View card) {
        final String pkg = adapter.pkgAt(position);
        // Hold OK: the quick menu for that app (an extra). Folders, and a child's profile, go straight to moving.
        if (!editMode && pkg != null && !pkg.isEmpty() && Extras.on(prefs(), "x_menu") && !Profiles.kid(this)
                && adapter.isApp(position)) {
            sheet.show(() -> sheet.appMenu(pkg), null);
            return;
        }
        startEdit(true);
    }

    /** The system's own page for an app: storage, permissions, clear data. */
    void openAppInfo(String pkg) {
        try {
            launchedApp = true;
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            notice("Can't open the system's page for this app");
        }
    }

    /**
     * Runs one command through the stick's own debugging service (as HomeWatchService does), off the main
     * thread. Says `done` when it worked; runs `otherwise` on the main thread when the service is off or refuses.
     */
    void runShell(final String command, final String done, final Runnable otherwise) {
        if (LocalAdb.refused()) {               // this stick refused its own debugging connection just now: no point waiting
            otherwise.run();
            return;
        }
        // Its own thread: the approval box may wait for the owner, and that must not hold up the shared workers.
        new Thread(() -> {
            boolean ok = false;
            try {
                // Asked for on screen, so it may put up "Allow USB debugging?" again (never while something plays).
                String out = LocalAdb.shell(getApplicationContext(), command + "; echo rc=$?", 30_000, true);
                ok = out != null && out.contains("rc=0");
            } catch (Throwable t) {
                android.util.Log.i("tvhome", "shell not available: " + t.getClass().getSimpleName());
            }
            final boolean worked = ok;
            runOnUiThread(() -> {
                if (worked) notice(done);
                else otherwise.run();
            });
        }, "shell").start();
    }

    void startEdit() {
        startEdit(false);
    }

    /**
     * Edit mode for one tile by its id: the tile the menu was opened on, not whichever tile happens to hold the
     * selector when the menu has gone (closing the menu hands the selector back to the first tile for a moment,
     * so "Move" on Sky Sports used to move IPTV).
     */
    void startEditFor(String id) {
        int at = id == null ? -1 : adapter.positionOf(id);
        if (at < 0) return;       // gone (hidden, uninstalled): never move some other tile instead
        lastFocused = at;
        startEdit(false);
    }

    /** okHeld: entered by holding OK, so that OK must be let go before OK means Done. */
    void startEdit(boolean okHeld) {
        if (editMode) return;
        // Only on the home screen itself: never under "Who's watching?", a page or a pane (its hint showed over them).
        if (picker.isOpen() || sheet.isOpen() || today.isOpen() || search.isOpen()) return;
        editMode = true;
        editArmed = !okHeld;
        String pkg = adapter.pkgAt(lastFocused);
        adapter.setEditMode(true);
        focusAfterLayout(pkg);
        if (editHint == null) {
            // A compact glass popover that sits just above the app being moved, with the Fire TV remote's own
            // buttons drawn next to what each one does.
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding((int) (18 * density), (int) (10 * density), (int) (20 * density), (int) (10 * density));
            final boolean kid = Profiles.kid(this);       // a child's profile: moving only
            int[] keys = kid ? new int[]{Glyph.KEY_DPAD, Glyph.KEY_OK}
                    : new int[]{Glyph.KEY_DPAD, Glyph.KEY_PLAY_PAUSE, Glyph.KEY_FORWARD, Glyph.KEY_MENU, Glyph.KEY_OK};
            String[] what = kid ? new String[]{"Move", "Done"} : new String[]{"Move", "Remove", "To More apps", "Info", "Done"};
            for (int i = 0; i < keys.length; i++) {
                ImageView key = new ImageView(this);
                key.setImageDrawable(new Glyph(keys[i], 0xFFFFFFFF));
                LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams((int) (20 * density), (int) (20 * density));
                kl.setMarginStart(i == 0 ? 0 : (int) (16 * density));
                bar.addView(key, kl);
                TextView t = new TextView(this);
                t.setText(what[i]);
                t.setTextColor(0xF2FFFFFF);
                t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
                t.setPadding((int) (6 * density), 0, 0, 0);
                bar.addView(t);
            }
            bar.setBackground(Frost.panel(bar, -1));       // a capsule of clear glass
            bar.animate().setUpdateListener(a -> bar.invalidate());
            ((ViewGroup) findViewById(android.R.id.content)).addView(bar, new FrameLayout.LayoutParams(-2, -2));
            bar.setAlpha(0f);
            editHint = bar;
        }
        editHint.animate().alpha(1f).setDuration(220).start();
    }

    /** Keeps the edit popover centred just above the tile being moved. */
    private void placeEditHint(View card) {
        if (editHint == null) return;
        editHint.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        boolean docked = adapter.isDocked(lastFocused);
        float top = docked ? r.bottom - r.height() * DOCK_MAGNIFY - DOCK_LIFT_DP * density
                : r.exactCenterY() - r.height() * AppAdapter.FOCUS_SCALE / 2f;
        float w = editHint.getMeasuredWidth(), h = editHint.getMeasuredHeight();
        float x = Math.max(16 * density, Math.min(root.getWidth() - w - 16 * density, r.exactCenterX() - w / 2f));
        float y = Math.max(16 * density, top - h - 14 * density);
        if (editHint.getAlpha() == 0f || editHint.getX() == 0f) {
            editHint.setX(x);
            editHint.setY(y);
        } else {
            editHint.animate().x(x).y(y).setDuration(200).start();
        }
    }

    private void stopEdit() {
        if (!editMode) return;
        editMode = false;
        String pkg = adapter.pkgAt(lastFocused);
        adapter.setEditMode(false);
        focusAfterLayout(pkg);
        if (editHint != null) editHint.animate().alpha(0f).setDuration(180).start();
    }

    @Override
    public boolean onTileKey(int position, KeyEvent event) {
        if (!editMode) {
            int dockN0 = adapter.dockCount();
            // Left past the first app in a row slides the Today page in from that side.
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) {
                boolean firstInRow = position < dockN0 ? position == 0 : (position - dockN0) % COLUMNS == 0;
                if (!firstInRow) return false;
                if (!Today.enabled(prefs()) && !Today.moviesOn(prefs())) return true;   // both pages are switched off
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) today.show();
                return true;
            }
            // Right past the last app in a row slides the Control Center in from that side.
            if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            int dockN = adapter.dockCount(), total = adapter.getItemCount();
            boolean last = position < dockN ? position == dockN - 1
                    : (position - dockN) % COLUMNS == COLUMNS - 1 || position == total - 1;
            if (!last) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) showControlCenter();
            return true;
        }
        int key = event.getKeyCode();
        boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (ok) editArmed = true;
            return true;
        }
        if (event.getRepeatCount() > 0) return true;
        String pkg = adapter.pkgAt(position);
        int dock = adapter.dockCount(), count = adapter.getItemCount();
        boolean docked = position < dock;
        boolean moved = false, tried = false;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (editArmed) stopEdit();
                return true;
            case KeyEvent.KEYCODE_BACK:
                stopEdit();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                int dir = key == KeyEvent.KEYCODE_DPAD_LEFT ? Order.LEFT : key == KeyEvent.KEYCODE_DPAD_RIGHT ? Order.RIGHT
                        : key == KeyEvent.KEYCODE_DPAD_UP ? Order.UP : Order.DOWN;
                int[] to = Order.step(dir, docked, docked ? position : position - dock, dock, count - dock, COLUMNS);
                if (to == null) break;
                tried = to[0] == 1 && !docked;          // heading into the dock: it may be full
                moved = adapter.place(pkg, to[0] == 1, to[1]);
                break;
            }
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_DEL:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MENU:
                if (Profiles.kid(this)) return true;       // a child may move apps, never remove, hide or open their settings
                if (key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) return toMoreApps(position, pkg);
                if (key == KeyEvent.KEYCODE_MENU) {
                    if (HomeChannels.is(pkg)) {           // not an app: the system has no page for it
                        notice("A channel has no app info. Play/Pause takes it off the home screen");
                        return true;
                    }
                    if (pkg.startsWith("tvhome.folder")) {   // nor for a folder: say so, as Play/Pause on it does
                        notice("A folder has no app info. Open the folder to manage its apps");
                        return true;
                    }
                    stopEdit();
                    open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
                    return true;
                }
                removeApp(position, pkg);
                return true;
            default:
                return true;
        }
        if (moved) focusAfterLayout(pkg);
        else if (tried) notice(pkg.startsWith("tvhome.folder") ? "Folders stay below the dock" : getString(R.string.dock_full));
        return true;
    }

    /** Edit mode, Fast forward: off the home screen and into More apps (Control Center). Hold OK on it there to bring it back. */
    private boolean toMoreApps(final int position, String pkg) {
        if (pkg.startsWith("tvhome.folder")) return true;
        if (HomeChannels.is(pkg)) {
            // More apps lists apps only: a channel sent there stayed on the home screen under a notice saying it had moved.
            notice("Channels stay on the home screen. Play/Pause takes one off");
            return true;
        }
        String name = adapter.labelAt(position);
        stopEdit();
        adapter.sendToUtilities(pkg);
        notice(name + " moved to More apps, in the Control Center");
        grid.post(() -> focusTile(Math.min(position, adapter.getItemCount() - 1)));
        return true;
    }

    /** Home's news line under the weather: final scores and new episodes (HomeNews). */
    private TextView news;
    private TextView noticeView;

    /**
     * A short message in a capsule of glass that drops in under the top edge and lifts away again: the
     * launcher's own notice, in place of Android's grey toast.
     */
    void notice(String message) {
        final ViewGroup content = findViewById(android.R.id.content);
        // With the Control Center open the capsule sits over the free part of the screen, left of the sheet.
        final int sheetW = sheet != null && sheet.isOpen() ? sheet.widthPx() : 0;
        TextView t = noticeView;
        final boolean fresh = t == null;
        if (fresh) {
            t = new TextView(this);
            t.setTextColor(0xFFFFFFFF);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
            t.setShadowLayer(6f, 0f, 1f, 0x80000000);
            t.setPadding((int) (22 * density), (int) (11 * density), (int) (22 * density), (int) (11 * density));
            t.setBackground(Frost.panel(t, -1));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = (int) (26 * density);
            content.addView(t, lp);
            noticeView = t;
            t.setAlpha(0f);
            t.setTranslationY(-18 * density);
        }
        final TextView v = t;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        lp.rightMargin = sheetW;
        v.setLayoutParams(lp);
        v.setText(message);
        v.removeCallbacks(noticeEnd);
        noticeEnd = () -> v.animate().alpha(0f).translationY(-12 * density).setDuration(320).setInterpolator(Ui.ease())
                .withEndAction(() -> {
                    if (v.getAlpha() > 0.01f) return;           // cancelled by a newer notice: it stays
                    content.removeView(v);
                    if (noticeView == v) noticeView = null;
                }).start();
        // A notice already showing keeps its place and only changes its words, with a short dip so the change reads.
        v.animate().cancel();
        if (fresh) v.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(Ui.ease()).start();
        else {
            v.setAlpha(0.35f);
            v.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(Ui.ease()).start();
        }
        v.postDelayed(noticeEnd, 3200);
    }

    private Runnable noticeEnd;

    /** Edit mode, Play/Pause: uninstall a downloaded app (Android asks to confirm) or hide a built-in one. */
    private void removeApp(int position, String pkg) {
        if (pkg.startsWith("tvhome.folder")) {
            notice("Open the folder to manage its apps");
            return;
        }
        boolean system = adapter.isSystemAt(position);
        String name = adapter.labelAt(position);
        stopEdit();
        if (HomeChannels.is(pkg)) {
            // A channel is not an installed app: it is taken off the home screen, as its own menu does (the system
            // uninstaller was opened for it before).
            HomeChannels.remove(this, pkg);
            adapter.unpin(pkg);                    // also reloads the tiles
            notice(name + " removed from the home screen");
            grid.post(() -> focusTile(Math.min(position, adapter.getItemCount() - 1)));
            return;
        }
        if (system) {
            adapter.hide(pkg);
            notice(name + " hidden. Bring it back from Edit apps in the Control Center");
            grid.post(() -> focusTile(Math.min(position, adapter.getItemCount() - 1)));
        } else {
            open(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
        }
    }


    /** After the dock changes, focus the app's new tile once the grid has re-laid out. */
    private void focusAfterLayout(String pkg) {
        hideHero();
        ((GridLayoutManager) grid.getLayoutManager()).getSpanSizeLookup().invalidateSpanIndexCache();
        grid.invalidateItemDecorations();
        grid.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                grid.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                int pos = adapter.positionOf(pkg);
                RecyclerView.ViewHolder vh = pos >= 0 ? grid.findViewHolderForAdapterPosition(pos) : null;
                if (vh == null) {
                    focusTile(Math.max(pos, 0));
                    return;
                }
                View c = vh.itemView.findViewById(R.id.card);
                // The tile usually kept the selection while it moved; then only its surroundings need telling.
                if (!c.isFocused()) c.requestFocus();
                else onTileFocused(pos, c);
            }
        });
    }

    void focusTile(int position) {
        if (adapter.getItemCount() == 0) return;
        final int pos = Math.max(0, Math.min(position, adapter.getItemCount() - 1));
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            View card = vh.itemView.findViewById(R.id.card);
            boolean had = card.isFocused();
            card.requestFocus();
            if (had) onTileFocused(pos, card);     // focus that does not move sends no news: show its name and glow again
            return;
        }
        // Not laid out yet: scroll there, then focus once the scroll settles.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;
                rv.removeOnScrollListener(this);
                RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(pos);
                View target = h != null ? h.itemView.findViewById(R.id.card) : rv.getChildAt(0);
                if (target != null) target.requestFocus();
            }
        });
        grid.smoothScrollToPosition(pos);
    }

    // ---- top bar ---------------------------------------------------------------------------------

    // Morning 5-12, afternoon 12-17, evening 17-22, night 22-5. Indexes GREETINGS and BACKGROUNDS.
    private static final int[] GREETINGS = {
            R.string.good_morning, R.string.good_afternoon, R.string.good_evening, R.string.good_night};
    private static final int[] BACKGROUNDS = {
            R.drawable.bg_morning, R.drawable.bg_afternoon, R.drawable.bg_evening, R.drawable.bg_night};

    private static int dayPart() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour < 5) return 3;
        if (hour < 12) return 0;
        if (hour < 17) return 1;
        if (hour < 22) return 2;
        return 3;
    }

    /**
     * Draws the active profile's face on the top bar's round button, and greets them by name. Again after a
     * rename or a new picture, which change neither by themselves until the next rebuild.
     */
    void showWho() {
        if (!(btnProfile instanceof FrameLayout)) return;
        FrameLayout who = (FrameLayout) btnProfile;
        who.removeAllViews();
        View face = Profiles.face(this, Profiles.current(this), 16);   // the same photo or coloured initials as on "Who's watching?"
        FrameLayout.LayoutParams faceAt = new FrameLayout.LayoutParams(-1, -1);
        int inset = (int) (3.5f * density);          // inside the ring, so the ring is never drawn over
        faceAt.setMargins(inset, inset, inset, inset);
        who.addView(face, faceAt);
        if (greeting != null) updateGreeting();
    }

    private void updateGreeting() {
        String text = getString(GREETINGS[dayPart()]);
        String name = Profiles.current(this)[1];
        greeting.setText(name.isEmpty() ? text : text + ", " + name);
    }

    /**
     * The wallpapers. The first fourteen keep their original positions (a pinned photo is saved by position);
     * the fifteen added later follow. Credits and licences are in CREDITS.md.
     * The last two are "Day and night" (DayNight): their pictures here are only the picker's cards; the screen
     * shows the scene in the light of the hour, and the second of them moves slowly (the strong stick only).
     */
    static final int[] WALLPAPERS = {
            R.drawable.bg_morning, R.drawable.wp_01, R.drawable.wp_02, R.drawable.bg_afternoon, R.drawable.wp_03,
            R.drawable.wp_04, R.drawable.wp_05, R.drawable.bg_evening, R.drawable.wp_06, R.drawable.wp_07,
            R.drawable.wp_08, R.drawable.bg_night, R.drawable.wp_09, R.drawable.wp_10,
            R.drawable.wp_11, R.drawable.wp_12, R.drawable.wp_13, R.drawable.wp_14, R.drawable.wp_15,
            R.drawable.wp_16, R.drawable.wp_17, R.drawable.wp_18, R.drawable.wp_19, R.drawable.wp_20,
            R.drawable.wp_21, R.drawable.wp_22, R.drawable.wp_23, R.drawable.wp_24, R.drawable.wp_25,
            R.drawable.dn_thumb, R.drawable.dn_live_thumb};
    /** Positions in WALLPAPERS of "Day and night", still and moving. */
    static final int WP_DAY_NIGHT = 29, WP_DAY_NIGHT_LIVE = 30;
    /** Folders in the wallpaper picker, and the positions in WALLPAPERS that belong to each. */
    static final String[] FOLDERS = {"All", "Nature", "City", "Vibrant", "Dark"};
    static final int[][] FOLDER_ITEMS = {
            withDayNight(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28),
            withDayNight(1, 2, 6, 8, 9, 10, 12, 13, 20),           // canyon, peaks, pier, fern, meadow, valley, ...
            {0, 3, 7, 11},                                         // the four skylines
            {14, 15, 16, 17, 18, 21, 22, 23, 24, 25, 26, 27, 28},  // illustrated and colourful
            {4, 5, 11, 12, 19, 20}};                               // easy on the eyes at night

    /** "Day and night" first in a folder, its moving version too where the stick is strong enough for it. */
    private static int[] withDayNight(int... rest) {
        int[] head = DayNight.liveCapable() ? new int[]{WP_DAY_NIGHT, WP_DAY_NIGHT_LIVE} : new int[]{WP_DAY_NIGHT};
        int[] out = new int[head.length + rest.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(rest, 0, out, head.length, rest.length);
        return out;
    }

    /** The picture to put on the screen for a position in WALLPAPERS (Day and night: the light of the hour). */
    private int wallpaperRes(int index) {
        if (index == WP_DAY_NIGHT || index == WP_DAY_NIGHT_LIVE) return DayNight.pictureNow(prefs());
        return WALLPAPERS[Math.max(0, Math.min(WALLPAPERS.length - 1, index))];
    }

    /** The moving wallpaper runs only on the strong stick, out of Lite mode, and while the home screen is in view. */
    private boolean liveWanted(int index) {
        return index == WP_DAY_NIGHT_LIVE && DayNight.liveCapable() && !lite(prefs()) && !Frost.flat;
    }

    /** Anything over the home screen (an app, the Control Center, a side page, search, "Who's watching?"). */
    private boolean homeCovered() {
        return !resumed || !hasWindowFocus() || sheet.isOpen() || today.isOpen() || search.isOpen() || picker.isOpen();
    }

    /** The main profile starts on "Day and night" until someone picks another wallpaper. */
    private void seedWallpaper() {
        android.content.SharedPreferences p = prefs();
        if (!p.contains("wallpaper_mode") && Profiles.isMain(Profiles.current(this)))
            p.edit().putInt("wallpaper_mode", WP_DAY_NIGHT).apply();
    }

    private DayNight.Drift drift;
    private static final long WALLPAPER_EVERY_MS = 15 * 60_000;
    /** Position being previewed in the picker, or -1. */
    private int previewing = -1;

    android.content.SharedPreferences prefs() {
        return Profiles.prefs(this);
    }

    /**
     * Lite mode (a switch in the Control Center): only the clock and the apps. No wallpaper photo, no glass
     * effects, no weather, no Movies or News pages and nothing fetched in the background.
     */
    static boolean lite(android.content.SharedPreferences p) {
        return p.getBoolean("lite", false);
    }

    /**
     * Switches Lite mode. On: saved headlines, charts, logos and posters are deleted, apps idling in the
     * background are closed to free memory (not the one on the Resume button), and the home screen is rebuilt
     * bare. Off: the home screen is rebuilt in full and fetches its data again.
     */
    void setLite(boolean on) {
        prefs().edit().putBoolean("lite", on).apply();
        if (on) {
            Today.purge(this);
            Charts.purge(prefs());
            String keep = prefs().getString("last_app", "");
            final android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            final android.content.pm.PackageManager pm = getPackageManager();
            final String self = getPackageName();
            // Off the main thread: it is one call per installed app.
            new Thread(() -> {
                for (android.content.pm.ApplicationInfo app : pm.getInstalledApplications(0)) {
                    if (app.packageName.equals(self) || app.packageName.equals(keep)) continue;
                    try {
                        am.killBackgroundProcesses(app.packageName);     // only processes Android itself counts as idle
                    } catch (Exception ignored) {
                    }
                }
            }, "lite-kill").start();
        }
        recreate();
        System.gc();
    }

    void updateBackground() {
        seedWallpaper();
        int mode = prefs().getInt("wallpaper_mode", WALLPAPER_ROTATE);
        int[] pool = FOLDER_ITEMS[Math.max(0, Math.min(FOLDER_ITEMS.length - 1, prefs().getInt("wallpaper_folder", 0)))];
        int index = previewing >= 0 ? previewing
                : mode == WALLPAPER_DARK || lite(prefs()) ? -1
                : mode >= 0 && mode < WALLPAPERS.length ? mode
                : pool[(int) (System.currentTimeMillis() / WALLPAPER_EVERY_MS % pool.length)];
        int res = index < 0 ? -1 : wallpaperRes(index);
        if (drift == null) drift = new DayNight.Drift(bgPhoto, this::homeCovered);
        drift.set(liveWanted(index));
        if (res == bgRes) return;
        boolean first = bgRes == 0;
        int was = bgRes;
        bgRes = res;
        if (first) {
            showWallpaper(res);
            return;
        }
        // Day and night moving to its next light: a slow cross-fade, not a dip through black.
        if (DayNight.isLight(was) && DayNight.isLight(res) && bgPhoto.getDrawable() != null) {
            crossFade(res);
            return;
        }
        // Fade through black so the swap isn't a jump cut. The photo (1920 x 1080, 8 MB in memory) is decoded in
        // the background while the old one fades: on the main thread that held the screen for a moment each time.
        final android.graphics.Bitmap[] got = new android.graphics.Bitmap[1];
        final boolean[] faded = {false};
        final Runnable both = () -> {
            if (!faded[0] || (res != -1 && got[0] == null) || res != bgRes) return;
            if (res == -1) showWallpaper(res);
            else showPhoto(got[0]);
            bgPhoto.animate().alpha(1f).setDuration(600);
        };
        if (res != -1) {
            final android.content.res.Resources r = getResources();
            final int screenW = getResources().getDisplayMetrics().widthPixels;
            Ui.work(() -> {
                if (res != bgRes) return;                // the picker has moved on: not decoded for nothing
                android.graphics.Bitmap b = decodeWallpaper(r, res, screenW);
                runOnUiThread(() -> {
                    got[0] = b != null ? b : android.graphics.BitmapFactory.decodeResource(r, res);
                    both.run();
                });
            });
        }
        bgPhoto.animate().alpha(0f).setDuration(350).withEndAction(() -> {
            faded[0] = true;
            both.run();
        });
    }

    /** A wallpaper photo decoded no wider than the screen (they are made at 1920 x 1080), in full colour. */
    static android.graphics.Bitmap decodeWallpaper(android.content.res.Resources r, int res, int screenW) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeResource(r, res, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (screenW > 0 && o.outWidth / (o.inSampleSize * 2) >= screenW) o.inSampleSize *= 2;
            o.inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888;     // a 565 photo bands in the sky
            return android.graphics.BitmapFactory.decodeResource(r, res, o);
        } catch (Throwable e) {                          // out of memory too: the main thread tries once more
            return null;
        }
    }

    /**
     * The same scene in its next light, faded over the last one in two seconds. The new picture is decoded in the
     * background; once the fade is done it is put up on its own and the glass behind everything is made again.
     */
    private void crossFade(final int res) {
        final android.content.res.Resources r = getResources();
        final int screenW = r.getDisplayMetrics().widthPixels;
        Ui.work(() -> {
            if (res != bgRes) return;
            android.graphics.Bitmap b = decodeWallpaper(r, res, screenW);
            runOnUiThread(() -> {
                if (res != bgRes || isDestroyed()) return;
                final android.graphics.Bitmap got = b != null ? b : android.graphics.BitmapFactory.decodeResource(r, res);
                android.graphics.drawable.Drawable from = bgPhoto.getDrawable();
                if (from instanceof android.graphics.drawable.TransitionDrawable)
                    from = ((android.graphics.drawable.TransitionDrawable) from).getDrawable(1);
                if (from == null || got == null) {
                    showPhoto(got);
                    return;
                }
                final android.graphics.drawable.TransitionDrawable fade = new android.graphics.drawable.TransitionDrawable(
                        new android.graphics.drawable.Drawable[]{from, new android.graphics.drawable.BitmapDrawable(r, got)});
                fade.setCrossFadeEnabled(true);
                bgPhoto.setImageDrawable(fade);
                fade.startTransition(2000);
                bgPhoto.postDelayed(() -> {
                    if (bgPhoto.getDrawable() == fade) showPhoto(got);
                }, 2100);
            });
        });
    }

    private void showPhoto(android.graphics.Bitmap b) {
        if (b == null) return;
        bgPhoto.setImageDrawable(new android.graphics.drawable.BitmapDrawable(getResources(), b));
        applyContrast();
    }

    private void showWallpaper(int res) {
        if (res == -1) {
            // Plain dark: a tiny near-black bitmap, so text colours and glass still have something to sample.
            android.graphics.Bitmap dark;
            if (lite(prefs())) {
                dark = liteTexture();
            } else {
                dark = android.graphics.Bitmap.createBitmap(16, 9, android.graphics.Bitmap.Config.RGB_565);
                dark.eraseColor(0xFF0C0C0F);
            }
            bgPhoto.setImageDrawable(new android.graphics.drawable.BitmapDrawable(getResources(), dark));
        } else {
            bgPhoto.setImageResource(res);
        }
        applyContrast();
    }

    /**
     * Lite mode's background: black with a little texture, made in code (no image file, about 2 MB while shown).
     * A fine grain like matte paper, slightly lifted toward the upper left as if lit from there, so the screen
     * reads as a surface and not as a switched-off panel.
     */
    private static android.graphics.Bitmap liteTexture() {
        final int w = 960, h = 540;
        int[] px = new int[w * h];
        java.util.Random r = new java.util.Random(7);          // the same grain every time
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double dx = (x - w * 0.28) / w, dy = (y - h * 0.22) / h;
                double lift = Math.max(0, 1 - Math.sqrt(dx * dx + dy * dy) * 1.25) * 9;   // soft light, upper left
                int grain = r.nextInt(9) - 4;                                             // the texture
                int fibre = (x * 3 + y * 5) % 23 == 0 ? 2 : 0;                            // faint diagonal weave
                int v = Math.max(0, Math.min(255, (int) (7 + lift) + grain + fibre));
                px[y * w + x] = 0xFF000000 | v << 16 | v << 8 | Math.min(255, v + 2);     // a hint of cool blue
            }
        }
        return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
    }

    String wallpaperLabel() {
        int mode = prefs().getInt("wallpaper_mode", WALLPAPER_ROTATE);
        if (mode == WP_DAY_NIGHT || mode == WP_DAY_NIGHT_LIVE)
            return liveWanted(mode) ? "Day and night, live" : "Day and night";
        return mode == WALLPAPER_DARK ? "Dark" : mode >= 0 ? "Pinned"
                : "Rotate " + FOLDERS[Math.max(0, Math.min(FOLDERS.length - 1, prefs().getInt("wallpaper_folder", 0)))];
    }

    /** Wallpaper picker: show this photo on the screen now, without saving it. */
    void previewWallpaper(int index) {
        previewing = index < WALLPAPERS.length ? index : -1;
        updateBackground();
    }

    /** Wallpaper picker closed or a choice was made: back to whatever is saved. */
    void endWallpaperPreview() {
        if (previewing < 0) {
            updateBackground();
            return;
        }
        previewing = -1;
        updateBackground();
    }

    // ---- night dim -------------------------------------------------------------------------------

    static final int NIGHT_NOW = -1;
    static final int[] NIGHT_HOURS = {0, NIGHT_NOW, 20, 21, 22, 23};

    String nightLabel() {
        int h = prefs().getInt("night_hour", 0);
        return h == 0 ? "Off" : h == NIGHT_NOW ? "On" : (h - 12) + " PM";
    }

    /** Between the chosen hour and 6 AM the home screen gets a warm, darker veil. Other apps are not affected. */
    void updateNightVeil() {
        int from = prefs().getInt("night_hour", 0), hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean on = from == NIGHT_NOW || (from != 0 && (hour >= from || hour < 6));
        if (nightVeil == null) {
            if (!on) return;
            nightVeil = new View(this);
            nightVeil.setBackgroundColor(0x66160A00);
            nightVeil.setAlpha(0f);
            ((ViewGroup) findViewById(android.R.id.content)).addView(nightVeil, new FrameLayout.LayoutParams(-1, -1));
            nightVeil.bringToFront();
        }
        nightVeil.animate().alpha(on ? 1f : 0f).setDuration(800).start();
    }

    // ---- quiet mode ------------------------------------------------------------------------------

    String quietLabel() {
        return prefs().getBoolean("quiet_mode", true) ? "On" : "Off";
    }

    void armQuiet() {
        handler.removeCallbacks(goQuiet);
        if (!resumed) return;                    // not while an app is in front: onResume arms it again
        if (prefs().getBoolean("quiet_mode", true)) handler.postDelayed(goQuiet, prefs().getInt("quiet_seconds", 25) * 1000L);
    }

    /** Quiet: only the clock and the wallpaper stay. Any key brings the home screen back. */
    private void setQuiet(boolean quiet) {
        // Not under Search either: its keys never reach armQuiet (they go to the pane first), so the screen went quiet
        // while someone typed, and the first key after closing it only woke the screen. The VPN question is the same.
        if (quiet && (!resumed || editMode || sheet.isOpen() || today.isOpen() || picker.isOpen() || search.isOpen()
                || vpnAsk != null)) {
            armQuiet();
            return;
        }
        if (quiet == quietNow) return;
        quietNow = quiet;
        long ms = quiet ? 900 : 220;
        float a = quiet ? 0f : 1f;
        grid.animate().alpha(a).setDuration(ms).withEndAction(this::updateTray).start();
        if (quiet) dockTray.animate().alpha(0f).setDuration(ms).start();
        ((View) findViewById(R.id.btnSettings).getParent()).animate().alpha(a).setDuration(ms).start();
        weather.setHidden(quiet, quiet ? 900 : 220);
        if (quiet) {
            hideGlass();
            hideHero();
            hideWayHint(ms);
        } else {
            View f = getCurrentFocus();
            if (f != null && f.getId() == R.id.card) onTileFocused(lastFocused, f);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (Reminders.key(this, event)) return true;      // OK on a reminder's notice tunes in
        UiAudit.move(this, event, sheet == null || !sheet.isOpen());   // no words from the sheet: its rows name the weather place and saved keywords          // notes any odd jump of the selector in the log
        if (sheet.isClosing()) return true;       // sliding away: its rows no longer act, and nothing else is for now
        if (vpnAsk != null) return vpnKey(event);
        if (search.isOpen()) return search.onKey(event);
        if (picker.isOpen()) return picker.onKey(event);
        if (today.isOpen() && !sheet.isOpen()) return today.onKey(event);
        if (sheet.isOpen() && event.getAction() == KeyEvent.ACTION_DOWN) {
            // Up from the sheet's first row and Down from its last stay put: the pages behind it are not for now.
            int k = event.getKeyCode();
            if ((k == KeyEvent.KEYCODE_DPAD_DOWN && sheet.wouldLeave(View.FOCUS_DOWN))
                    || (k == KeyEvent.KEYCODE_DPAD_UP && sheet.wouldLeave(View.FOCUS_UP))) return true;
        }
        if (quietNow) {
            // The first press only wakes the screen; it does not also act on a tile nobody could see.
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                setQuiet(false);
                armQuiet();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) armQuiet();
        return super.dispatchKeyEvent(event);
    }

    // ---- apps that should only be used with the VPN on --------------------------------------------------------

    /** The owner does not want these used without the VPN: opening one while it is off asks first. */
    static final java.util.Set<String> NEEDS_VPN = new java.util.HashSet<>(java.util.Arrays.asList("com.netflix.ninja"));

    private View vpnAsk;
    private final java.util.List<TextView> vpnButtons = new java.util.ArrayList<>();
    private int vpnAt;
    private Runnable vpnGo;

    /** Runs `go` at once, or, for an app in NEEDS_VPN while no VPN is connected, asks first. */
    void vpnGate(String pkg, String name, Runnable go) {
        if (pkg == null || !NEEDS_VPN.contains(pkg) || Vpn.on(this)) {
            go.run();
            return;
        }
        showVpnAsk(name == null || name.isEmpty() ? "this app" : name, go);
    }

    /** The package an intent would open, or null. */
    String packageOf(Intent i) {
        if (i == null) return null;
        if (i.getComponent() != null) return i.getComponent().getPackageName();
        if (i.getPackage() != null) return i.getPackage();
        android.content.pm.ResolveInfo r = getPackageManager().resolveActivity(i, 0);
        return r == null || r.activityInfo == null ? null : r.activityInfo.packageName;
    }

    private void showVpnAsk(String name, Runnable go) {
        final ViewGroup content = findViewById(android.R.id.content);
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(0xB3050608);
        layer.setClickable(true);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding((int) (34 * density), (int) (28 * density), (int) (34 * density), (int) (28 * density));
        panel.setBackground(Frost.panel(panel, 28 * density));
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ms_vpn);
        shield.setColorFilter(0xFFFF6961);
        panel.addView(shield, new LinearLayout.LayoutParams((int) (40 * density), (int) (40 * density)));
        TextView title = new TextView(this);
        title.setText("The VPN is off");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setPadding(0, (int) (14 * density), 0, 0);
        panel.addView(title);
        TextView say = new TextView(this);
        say.setText("Are you sure you want to open " + name + " without it? Turn the VPN on first to watch with it.");
        say.setTextColor(0xD9FFFFFF);
        say.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        say.setLineSpacing(0f, 1.25f);
        say.setPadding(0, (int) (8 * density), 0, (int) (22 * density));
        panel.addView(say, new LinearLayout.LayoutParams((int) (470 * density), -2));
        LinearLayout row = new LinearLayout(this);
        // The selected button grows 5%: the row and the panel let it, instead of cutting its rounded ends.
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding((int) (4 * density), (int) (4 * density), (int) (4 * density), (int) (4 * density));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        vpnButtons.clear();
        String[] words = {"Turn on the VPN", "Open " + name + " anyway", "Cancel"};
        for (int i = 0; i < words.length; i++) {
            TextView b = new TextView(this);
            b.setText(words[i]);
            b.setTextColor(i == 1 ? 0xFFFF8A80 : 0xFFFFFFFF);         // going on without it is the one in red
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
            b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            b.setSingleLine(true);
            b.setGravity(Gravity.CENTER);
            b.setPadding((int) (22 * density), (int) (11 * density), (int) (22 * density), (int) (11 * density));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
            bl.setMarginEnd((int) (12 * density));
            row.addView(b, bl);
            vpnButtons.add(b);
        }
        panel.addView(row);
        layer.addView(panel, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        content.addView(layer, new FrameLayout.LayoutParams(-1, -1));
        vpnAsk = layer;
        vpnGo = go;
        vpnAt = 0;                                   // the safe choice first
        paintVpnAsk();
        layer.setAlpha(0f);
        panel.setScaleX(0.96f);
        panel.setScaleY(0.96f);
        layer.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
        panel.animate().scaleX(1f).scaleY(1f).setDuration(Ui.MOVE_MS).setInterpolator(Ui.ease()).start();
    }

    private void paintVpnAsk() {
        for (int i = 0; i < vpnButtons.size(); i++) {
            TextView b = vpnButtons.get(i);
            b.setBackground(Frost.glass(b, -1, i == vpnAt, Ui.FOCUS));
            // On the lit (white) button the words are dark; the red of "anyway" is only for when it is not selected,
            // where it reads on the glass (red on white was hard to read).
            b.setTextColor(i == vpnAt ? 0xFF111114 : i == 1 ? 0xFFFF8A80 : 0xFFFFFFFF);
            b.animate().scaleX(i == vpnAt ? 1.05f : 1f).scaleY(i == vpnAt ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
        }
    }

    private void closeVpnAsk() {
        if (vpnAsk == null) return;
        ((ViewGroup) findViewById(android.R.id.content)).removeView(vpnAsk);
        vpnAsk = null;
        vpnButtons.clear();
        vpnGo = null;
    }

    /** Every key while the VPN question is up: Left and Right choose, OK does it, Back cancels. */
    private boolean vpnKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return true;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                vpnAt = Math.max(0, vpnAt - 1);
                paintVpnAsk();
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                vpnAt = Math.min(vpnButtons.size() - 1, vpnAt + 1);
                paintVpnAsk();
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: {
                int at = vpnAt;
                Runnable go = vpnGo;
                closeVpnAsk();
                if (at == 0) {
                    Intent vpn = null;
                    for (String[] app : Vpn.APPS) if (vpn == null) vpn = Vpn.launch(this, app);
                    if (vpn != null) open(vpn);
                    else notice("No VPN app is on this TV");
                } else if (at == 1 && go != null) go.run();
                break;
            }
            case KeyEvent.KEYCODE_BACK:
                closeVpnAsk();
                break;
            default:
                break;
        }
        return true;
    }

    private android.graphics.Bitmap contrastSrc, contrastSmall;

    /** Re-picks text colours and the frosted-glass backdrop for whatever fills the screen now. */
    private void applyContrast() {
        bgPhoto.post(() -> {
            android.graphics.drawable.Drawable d = bgPhoto.getDrawable();
            if (!(d instanceof android.graphics.drawable.BitmapDrawable) || weather == null) return;
            android.graphics.Bitmap src = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            // The small copy is kept per picture: coming back from an app no longer rescales the wallpaper.
            if (contrastSrc != src || contrastSmall == null) {
                contrastSmall = android.graphics.Bitmap.createScaledBitmap(src, 96, 54, true);
                contrastSrc = src;
            }
            final android.graphics.Bitmap small = contrastSmall;
            final Runnable redraw = () -> {
                sheet.refresh();
                today.refresh();
                dockTray.invalidate();
                findViewById(R.id.btnSettings).invalidate();
                btnResume.invalidate();
            };
            // On the strong stick the blur is made in the background and the glass redrawn when it is ready.
            Frost.setBackdrop(this, ((android.graphics.drawable.BitmapDrawable) d).getBitmap(), () -> {
                if (isDestroyed()) return;
                redraw.run();
                Frost.refreshGlass(getWindow().getDecorView());
            });
            redraw.run();
            weather.applyContrast(small, bgPhoto, greeting, findViewById(R.id.clock), findViewById(R.id.ampm),
                    findViewById(R.id.date));
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (sheet.isOpen()) sheet.close();
            else showControlCenter();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** A menu panel with the frosted-glass background. */
    private View glassPanel() {
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        panel.setBackground(Frost.panel(panel, 26 * density));
        // The glass shows the wallpaper behind wherever the panel is, so it must redraw while the panel slides;
        // otherwise it keeps the picture from where the slide started and looks only partly filled.
        panel.animate().setUpdateListener(a -> panel.invalidate());
        return panel;
    }

    // ---- side pages ------------------------------------------------------------------------------

    /** The glass sheet on the right (Control Center and its pages) and the Today page on the left. */
    Sheet sheet;
    Today today;

    MusicBackdrop music;
    /** Whether the Resume button is shown for the last app (it says what is playing instead while music plays). */
    private boolean resumeShown;
    private boolean musicOnBar;
    private final NowPlaying.Listener musicWatch = this::musicChanged;

    /** Music started, changed or stopped: the wallpaper and the top bar's button follow. */
    private void musicChanged(NowPlaying.Song s) {
        boolean wanted = s != null && Extras.on(prefs(), "x_music");
        if (music != null) {
            music.changed(wanted ? s : null);
            if (drift != null) {
                if (wanted) drift.pause();       // hidden under the song: no need to keep it moving
                else if (resumed) drift.resume();
            }
        }
        if (s != null) {
            musicOnBar = true;
            btnResume.setText((s.playing ? "\u266A   " : "\u2016   ") + s.title);
            btnResume.setMaxWidth((int) (260 * density));
            btnResume.setSingleLine(true);
            btnResume.setEllipsize(android.text.TextUtils.TruncateAt.END);
            btnResume.setCompoundDrawables(null, null, null, null);
            btnResume.setVisibility(View.VISIBLE);
        } else if (musicOnBar) {
            musicOnBar = false;
            btnResume.setMaxWidth(Integer.MAX_VALUE);
            resumeWords(Profiles.prefs(this).getString("last_app", ""));
            btnResume.setVisibility(resumeShown ? View.VISIBLE : View.GONE);
        }
    }

    /** The Control Center opened on the music's buttons (the top bar's Now playing button). */
    void showMusic() {
        if (editMode || today.isOpen()) return;
        sheet.focusMusic = true;
        showControlCenter();
    }

    void showControlCenter() {
        if (editMode || today.isOpen()) return;
        // In a child's profile the Control Center (apps, settings, switching profile) is for a grown-up.
        if (Profiles.kid(this)) picker.askPin(() -> sheet.show(sheet::mainPage, null));
        else sheet.show(sheet::mainPage, null);
    }

    private TextView btnTonight;

    /** Set on a morning wake when the Morning screen extra is on: the Daily Brief opens once the picker is done. */
    private static boolean morning;
    /** The screen going off anywhere (also inside another app) counts as sleep: "Who's watching?" next time. */
    private static boolean watchingScreen;

    /** The "Who's watching?" screen was dismissed without changing profile. */
    /** The home screen's entrance after a profile is chosen: it comes forward out of the dark and settles. */
    void arrive(boolean fromDark) {
        final View all = root;                  // the home screen itself; "Who's watching?" sits above it and fades away
        all.animate().cancel();
        if (fromDark) all.setAlpha(0f);
        all.setScaleX(1.07f);
        all.setScaleY(1.07f);
        all.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(fromDark ? 460 : 620)
                .setInterpolator(Ui.ease()).start();
    }

    void afterPicker() {
        if (!morning) return;
        morning = false;
        if (Today.enabled(prefs())) today.show(Today.NEWS, false);
    }

    /**
     * The Tonight button: after 6 PM (until 2 AM) it names one thing to watch: a series with new episodes
     * first, then the top of the watchlist that is not yet watched, then the first recommendation.
     */
    private boolean tonightWanted;
    /** While Tonight is up, Resume says only the app's name (after a play mark), to leave Tonight its words. */
    private boolean tonightShort;

    /** How far the top bar has had to give way to the date: 0 none, 1 Resume shorter, 2 Search a mark, 3 no Tonight, 4 Resume a play mark. */
    private int topLevel;
    private String lastResumePkg = "";

    /**
     * Search, Tonight, Resume, the face and the gear must never reach the date: when the bar is wider than the room
     * beside it, they give way one step at a time (each layout pass takes one more step until they fit).
     */
    private void fitTopBar(View topRow, View dateBlock, View bar) {
        int room = topRow.getWidth() - dateBlock.getRight() - (int) (24 * density);
        if (topRow.getWidth() == 0 || bar.getWidth() <= room || topLevel >= 4) return;
        topLevel++;
        btnResume.post(() -> {
            applyTopLevel();
            if (topLevel >= 4) resumeWords(lastResumePkg);
        });
    }

    private void applyTopLevel() {
        int most = (int) ((topLevel >= 1 ? 140 : 230) * density);
        if (btnResume.getMaxWidth() != most) btnResume.setMaxWidth(most);
        if (btnSearch != null && topLevel >= 2 && !"\u2315".contentEquals(btnSearch.getText())) {
            btnSearch.setText("\u2315");
            btnSearch.setContentDescription("Search");
        }
        if (topLevel >= 3 && btnTonight.getVisibility() == View.VISIBLE) btnTonight.setVisibility(View.GONE);
    }

    /** Gives the Tonight pill the width left beside the date, or hides it when that is too little. */
    private void fitTonight(View dateBlock, View bar) {
        if (btnTonight == null || !tonightWanted) return;
        if (topLevel >= 3 && btnTonight.getVisibility() != View.VISIBLE) return;
        int others = bar.getWidth() - (btnTonight.getVisibility() == View.VISIBLE ? btnTonight.getWidth() : 0);
        int room = bar.getRight() - others - dateBlock.getRight() - (int) (28 * density);
        int most = Math.min(room, (int) (300 * density));
        boolean fits = most >= (int) (110 * density) && topLevel < 3;
        if (fits && btnTonight.getMaxWidth() != most) btnTonight.setMaxWidth(most);
        int want = fits ? View.VISIBLE : View.GONE;
        if (btnTonight.getVisibility() != want) btnTonight.post(() -> btnTonight.setVisibility(want));
    }

    /** What the Resume button goes back to ("Dune: Part Two · 1h 12m left"), shown under it while selected; "" for none. */
    private String resumeDetail = "";
    private TextView resumeTip;

    /** The label under the Resume button: shown while the button is selected and has a title to say, else hidden. */
    private void showResumeTip(boolean on) {
        android.widget.FrameLayout content = findViewById(android.R.id.content);
        if (resumeTip == null) {
            if (!on) return;
            resumeTip = new TextView(this);
            resumeTip.setTextColor(0xF2FFFFFF);
            resumeTip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
            resumeTip.setSingleLine(true);
            resumeTip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            resumeTip.setMaxWidth((int) (440 * density));
            resumeTip.setPadding((int) (14 * density), (int) (7 * density), (int) (14 * density), (int) (8 * density));
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(12 * density);
            g.setColor(0xE6141519);
            g.setStroke(Math.max(1, (int) density), 0x2EFFFFFF);
            resumeTip.setBackground(g);
            resumeTip.setAlpha(0f);
            content.addView(resumeTip, new android.widget.FrameLayout.LayoutParams(-2, -2));
        }
        final boolean show = on && !resumeDetail.isEmpty() && btnResume.getVisibility() == View.VISIBLE && !musicOnBar;
        resumeTip.animate().cancel();
        if (!show) {
            resumeTip.animate().alpha(0f).setDuration(120).start();
            return;
        }
        resumeTip.setText(resumeDetail);
        resumeTip.measure(View.MeasureSpec.makeMeasureSpec((int) (440 * density), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
        int[] b = new int[2], c = new int[2];
        btnResume.getLocationInWindow(b);
        content.getLocationInWindow(c);
        float x = b[0] - c[0] + btnResume.getWidth() / 2f - resumeTip.getMeasuredWidth() / 2f;
        x = Math.max(24 * density, Math.min(x, content.getWidth() - resumeTip.getMeasuredWidth() - 24 * density));
        resumeTip.setX(x);
        resumeTip.setY(b[1] - c[1] + btnResume.getHeight() + 10 * density);
        resumeTip.bringToFront();
        resumeTip.animate().alpha(1f).setDuration(160).start();
    }

    /** What IPTV played last, when the Resume button goes back to it (see resumeWords); else null. */
    private IptvStore.Seen resumeIptv;

    /**
     * The Resume button's words. For this app's own IPTV player, what it played last: "Resume · Dune: Part Two ·
     * 1h 12m left", "Resume · Pokémon S25 E1223 · 4m left", "Resume · Star Sports 1", or "Next · Pokémon S25
     * E1224" after an episode watched to its end; a film watched to its end gives the app's name again. Other
     * apps: "Resume Netflix". Kept to one line, cut short with "…".
     */
    private void resumeWords(String lastPkg) {
        String label = Profiles.prefs(this).getString("last_app_label", "");
        lastResumePkg = lastPkg;
        boolean small = (tonightShort && tonightWanted) || topLevel >= 4;
        resumeIptv = null;
        String words = null;
        if (lastPkg.equals(getPackageName())) {               // the history is the profile's own, a child's too
            IptvStore.Seen last = null;
            for (IptvStore.Seen s : IptvStore.seenAll(this).values()) if (last == null || s.at > last.at) last = s;
            words = last == null ? null : iptvResumeWords(last.name, last.sub, last.pos, last.dur);
            if (words != null) resumeIptv = last;
            if (words != null && small) words = "\u25B6  " + (last.dur <= 0 ? HomeChannels.shortName(last.name) : last.name);
        }
        if (words == null) words = (small ? "\u25B6  " : "Resume ") + label;
        // IPTV: the button says just "Resume" (or "Next"); the title and time left show under it while it is selected.
        resumeDetail = "";
        if (resumeIptv != null && !small) {
            int dot = words.indexOf(" \u00B7 ");
            if (dot > 0) {
                resumeDetail = words.substring(dot + 3);
                words = words.substring(0, dot);
            }
        } else if (resumeIptv != null) {
            resumeDetail = words.substring(3);
            words = "\u25B6  Resume";
        }
        if (!words.contentEquals(btnResume.getText())) btnResume.setText(words);
        if (btnResume.isFocused()) showResumeTip(true);
        btnResume.setSingleLine(true);
        btnResume.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Short enough that Search, Resume, the face and the gear all fit beside the date on a 960 dp wide screen
        // (fitTopBar takes it down further when the date is long).
        int most = (int) ((topLevel >= 1 ? 140 : 230) * density);
        if (btnResume.getMaxWidth() != most) btnResume.setMaxWidth(most);
    }

    /**
     * What the Resume button says for what the IPTV player played last (`name`, `sub` "S25 E1223 · title" for an
     * episode, `pos` and `dur` in ms, `dur` 0 for a live channel), or null when it should name the app instead
     * (a film or a series' last episode watched to its end, nothing known).
     */
    static String iptvResumeWords(String name, String sub, long pos, long dur) {
        if (name == null || name.trim().isEmpty()) return null;
        if (dur <= 0 && pos != IptvStore.UP_NEXT) return "Resume \u00B7 " + HomeChannels.compactName(HomeChannels.shortName(name)); // a live channel, "CNBC" not "NO: CNBC HD"
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^S(\\d+)\\s*E(\\d+)").matcher(sub == null ? "" : sub);
        String ep = m.find() ? " S" + m.group(1) + " E" + m.group(2) : "";
        if (pos == IptvStore.UP_NEXT) return ep.isEmpty() ? null : "Next \u00B7 " + name + ep;
        if (dur > 0 && pos > dur * 0.93) return null;                                       // watched to its end
        return "Resume \u00B7 " + name + ep + " \u00B7 " + IptvActivity.shortLeft(Math.max(0, dur - pos)) + " left";
    }

    /**
     * Fresh recommendations came (Charts.refreshPicks, after a mark here or in the IPTV player): Encore and
     * Home's Tonight button show them now. The IPTV screens read them when they are next drawn.
     */
    void picksChanged() {
        if (today != null) today.picksCame();
        updateTonight();
    }

    private void updateTonight() {
        topLevel = 0;               // the bar is measured afresh: fitTopBar steps in again if the date needs the room
        android.content.SharedPreferences p = prefs();
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        String[] pick = null;
        String lead = "Tonight: ";
        if (Extras.on(p, "x_tonight") && !lite(p) && !Profiles.kid(this) && (h >= 18 || h < 2)) {
            java.util.List<String[]> fresh = Extras.on(p, "x_episodes") ? Charts.newEpisodes(p) : new java.util.ArrayList<String[]>();
            if (!fresh.isEmpty()) {
                pick = fresh.get(0);
                lead = "New episodes: ";
            }
            for (String[] t : Library.list(p, Library.WATCHLIST)) {
                if (pick == null && (Library.flags(p, t[3]) & Library.WATCHED) == 0) pick = t;
            }
            java.util.List<String[]> picks = Charts.picks();
            if (pick == null && picks != null && !picks.isEmpty()) pick = picks.get(0);
        }
        if (pick == null) {
            tonightWanted = false;
            btnTonight.setVisibility(View.GONE);
            if (btnSearch != null && !"\u2315   Search".contentEquals(btnSearch.getText())) btnSearch.setText("\u2315   Search");
            if (btnResume.getMaxWidth() != (int) (230 * density)) btnResume.setMaxWidth((int) (230 * density));
            return;
        }
        // Tonight needs room beside the date: Search gives up its word and keeps its mark meanwhile.
        if (btnSearch != null) {
            btnSearch.setText("\u2315");
            btnSearch.setContentDescription("Search");
        }
        tonightShort = true;
        final String[] item = pick;
        tonightWanted = true;
        btnTonight.setText(lead + item[0]);
        btnTonight.setVisibility(View.VISIBLE);
        btnTonight.setOnClickListener(v -> today.openTitleNow(item));
    }

    Profiles.Picker picker;
    /** The round profile picture on the home screen's top bar. */
    private View btnProfile;
    /** True until the home screen has been shown once in this process (not after a rebuild for a profile switch). */
    private static boolean firstShow = true;
    /** Set when the stick went to sleep with the launcher up: the next time it shows, it asks who is watching. */
    private static boolean slept;           // kept across recreate()

    /**
     * Clears the home screen for a side page (or brings it back): apps, tray, top-bar buttons and the weather
     * line fade, and the apps drift `shiftDp` toward the side they are making room on. While hidden, the home
     * screen cannot take focus.
     */
    /**
     * Puts the selected tile's look (scale, ring, name, dock magnify) where the tile is now. After a side page or the
     * Control Center goes, the selector comes back to a tile that may not change focus at all, so nothing else would
     * place the ring: it stayed where the tile was before the grid slid back (seen on the TV after Home).
     */
    /**
     * Back in front (Home pressed, "Who's watching?" closed, back from an app): a tile that kept the selector gets no
     * focus news, so its name above it and its glow are shown again here.
     */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && grid != null) grid.postDelayed(this::refreshFocusLookIfHome, 180);
    }

    void refreshFocusLookIfHome() {
        if (!homeCleared && !quietNow && (picker == null || !picker.isOpen()) && (sheet == null || !sheet.isOpen())) refreshFocusLook();
    }

    private void refreshFocusLook() {
        View f = getCurrentFocus();
        if (f == null || f.getId() != R.id.card || lastFocused < 0 || editMode) return;
        if (!adapter.isDocked(lastFocused)) {
            f.setScaleX(AppAdapter.FOCUS_SCALE);
            f.setScaleY(AppAdapter.FOCUS_SCALE);
        }
        onTileFocused(lastFocused, f);
    }

    void setHomeHidden(boolean hidden, float shiftDp) {
        View bar = (View) findViewById(R.id.btnSettings).getParent();
        handler.removeCallbacks(goQuiet);
        if (hidden) {
            if (!homeCleared) {                    // remember what had the selector, to hand it back (the face button, Resume, Search)
                View f = getCurrentFocus();
                focusBeforeHide = f != null && f != root ? f : null;
                pkgBeforeHide = adapter.pkgAt(lastFocused);
            }
            homeCleared = true;
            hideGlass();
            hideHero();
            grid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            // A RecyclerView can take focus itself, and with its tiles blocked it did: the selector went to the
            // invisible grid and nothing on screen looked selected.
            grid.setFocusable(false);
            findViewById(R.id.btnSettings).setFocusable(false);
            btnResume.setFocusable(false);
            btnProfile.setFocusable(false);
            btnTonight.setFocusable(false);
            if (btnSearch != null) btnSearch.setFocusable(false);
            grid.animate().alpha(0f).translationX(shiftDp * density).setStartDelay(0).setDuration(260)
                    .setInterpolator(Ui.ease()).start();
            dockTray.animate().alpha(0f).setDuration(200).start();
            bar.animate().alpha(0f).setStartDelay(0).setDuration(200).start();
            hideWayHint(200);
            weather.setHidden(today != null && today.isOpen(), 200);
        } else {
            if (sheet.isOpen() || today.isOpen()) return;      // another side page is still up
            grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            grid.setFocusableInTouchMode(true);            // as RecyclerView makes itself (this also sets focusable)
            findViewById(R.id.btnSettings).setFocusable(true);
            btnResume.setFocusable(true);
            btnProfile.setFocusable(true);
            btnTonight.setFocusable(true);
            if (btnSearch != null) btnSearch.setFocusable(true);
            grid.animate().alpha(1f).translationX(0f).setStartDelay(0).setDuration(260).setInterpolator(Ui.ease())
                    .withEndAction(() -> {
                        updateTray();
                        refreshFocusLook();
                    }).start();
            bar.animate().alpha(1f).setStartDelay(0).setDuration(220).start();
            weather.setHidden(false, 220);
            armQuiet();
            homeCleared = false;
            View back = focusBeforeHide;
            focusBeforeHide = null;
            boolean isTile = back != null && back.getId() == R.id.card;
            // A tile only if it still shows the same app (the grid may have been rebuilt while a page was up).
            boolean had = back != null && back.isFocused();
            if (back != null && back.isAttachedToWindow() && (!isTile || adapter.pkgAt(lastFocused).equals(pkgBeforeHide))
                    && back.requestFocus()) {
                if (had && isTile) onTileFocused(lastFocused, back);   // the same tile: no focus news, so its name again
                return;
            }
            focusTile(lastFocused);
        }
    }

    /**
     * The Control Center has started to slide away: the grid and the bar begin fading back in (after a short wait, so
     * they do not fight the sheet) instead of appearing only once it is gone. The selector is handed back later, in
     * setHomeHidden(false), when the sheet is removed.
     */
    void homeComingBack() {
        if (!homeCleared || quietNow || today == null || today.isOpen()) return;
        View bar = (View) findViewById(R.id.btnSettings).getParent();
        // A start delay stays on a view's animator: it is cleared when this ends or is replaced (by setHomeHidden).
        grid.animate().alpha(1f).translationX(0f).setStartDelay(120).setDuration(Ui.PAGE_OUT_MS - 120)
                .setInterpolator(Ui.ease()).withEndAction(() -> grid.animate().setStartDelay(0)).start();
        bar.animate().alpha(1f).setStartDelay(120).setDuration(Ui.PAGE_OUT_MS - 120).setInterpolator(Ui.ease())
                .withEndAction(() -> bar.animate().setStartDelay(0)).start();
    }

    private boolean homeCleared;
    private View focusBeforeHide;
    private String pkgBeforeHide = "";

    /** OK on the Utilities tile: its apps in a glass list above the tile. */
    @Override
    public void onFolderOpen(View card, String title, List<AppAdapter.Entry> apps) {
        View panel = glassPanel();
        LinearLayout rows = panel.findViewById(R.id.rows);
        int width = (int) (250 * density);
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        for (AppAdapter.Entry e : apps) {
            View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
            ImageView icon = row.findViewById(R.id.icon);
            icon.setImageTintList(null);            // real app icons keep their colours
            icon.setImageDrawable(e.icon);
            ((TextView) row.findViewById(R.id.title)).setText(e.label);
            row.findViewById(R.id.status).setVisibility(View.GONE);
            row.findViewById(R.id.dot).setVisibility(View.GONE);
            row.setOnClickListener(v -> {
                popup.dismiss();
                adapter.launch(e);
            });
            rows.addView(row);
        }
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int x = (int) Math.max(12 * density, Math.min(root.getWidth() - width - 12 * density, r.exactCenterX() - width / 2f));
        int y = (int) Math.max(12 * density, r.top - 12 * density - panel.getMeasuredHeight());
        panel.setAlpha(0f);
        panel.setTranslationY(8 * density);
        popup.showAtLocation(root, Gravity.NO_GRAVITY, x, y);
        panel.animate().alpha(1f).translationY(0f).setDuration(200).start();
        if (rows.getChildCount() > 0) rows.getChildAt(0).requestFocus();
    }

    /** Shows the Wi-Fi network name on the button when we can read it, otherwise the connection type. */
    // Signal bars only (no network name, so screenshots stay private); text only when something is wrong.
    private void updateWifiLabel() {
        if (btnWifi.getVisibility() != View.VISIBLE) return;      // gone from the home screen: nothing to lay out
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        Network net = cm != null ? cm.getActiveNetwork() : null;
        NetworkCapabilities caps = net != null ? cm.getNetworkCapabilities(net) : null;
        if (caps == null) {
            setWifiPill(R.drawable.ic_wifi_off, getString(R.string.offline), COLOR_ERROR);
            return;
        }
        boolean online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            setWifiPill(R.drawable.ic_ethernet, online ? getString(R.string.ethernet) : getString(R.string.no_internet),
                    online ? 0 : COLOR_WARN);
            return;
        }
        WifiManager wm = getApplicationContext().getSystemService(WifiManager.class);
        WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
        int bars = info != null ? WifiManager.calculateSignalLevel(info.getRssi(), WIFI_ICONS.length) : 0;
        if (!online) {
            setWifiPill(WIFI_ICONS[bars], getString(R.string.no_internet), COLOR_WARN);
            return;
        }
        setWifiPill(WIFI_ICONS[bars], getString(R.string.wifi), 0);
    }

    private void setWifiPill(int icon, String label, int alertColor) {
        btnWifi.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        btnWifi.setContentDescription(label);
        // Healthy: a round icon button like Inputs and Settings. Alert: a pill with the status text.
        boolean iconOnly = alertColor == 0;
        ViewGroup.LayoutParams lp = btnWifi.getLayoutParams();
        lp.width = iconOnly ? (int) (42 * density) : ViewGroup.LayoutParams.WRAP_CONTENT;
        btnWifi.setLayoutParams(lp);
        btnWifi.setPaddingRelative((int) ((iconOnly ? 10 : 16) * density), 0, (int) ((iconOnly ? 10 : 20) * density), 0);
        btnWifi.setCompoundDrawablePadding(iconOnly ? 0 : (int) (9 * density));
        if (iconOnly) {
            btnWifi.setText("");
            return;
        }
        SpannableString text = new SpannableString("\u25CF  " + label);
        text.setSpan(new ForegroundColorSpan(alertColor), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        btnWifi.setText(text);
    }

    void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            notice("Not available on this TV");
        } catch (RuntimeException e) {
            // A settings screen Fire OS keeps to itself (SecurityException): a notice, not a crash of Home.
            notice("Not available on this TV");
        }
    }

    /** True for the first visible pill in the top bar: Left stops there. */
    private static boolean isLeftmostPill(View v) {
        ViewGroup bar = (ViewGroup) v.getParent();
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE) return c == v;
        }
        return false;
    }

    /** Dropdown menu under the Inputs pill: HDMI ports (with connection state), AV and Live TV. */
    private void showInputs() {
        View anchor = findViewById(R.id.btnSettings);
        View panel = glassPanel();
        LinearLayout rows = panel.findViewById(R.id.rows);

        // Compact: as wide as the Inputs pill (a touch wider so "HDMI 1" fits), hanging right below it.
        int width = Math.max(anchor.getWidth(), (int) (150 * density));
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        boolean sawNonHdmi = false;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput()) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase().contains("HDMI")) label = "HDMI " + label;
                final String id = info.getId();
                int state = tim.getInputState(id);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) addSeparator(rows);
                if (!hdmi) sawNonHdmi = true;
                addInputRow(rows, popup, hdmi ? R.drawable.ic_input : R.drawable.ic_av, label, state,
                        () -> open(new Intent(Intent.ACTION_VIEW).setDataAndType(
                                TvContract.buildChannelUriForPassthroughInput(id), "vnd.android.cursor.item/channel")));
            }
        }
        Intent liveTv = liveTvPkg.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
        if (liveTv != null) {
            if (rows.getChildCount() > 0) addSeparator(rows);
            addInputRow(rows, popup, R.drawable.ic_livetv, getString(R.string.live_tv), -1, () -> open(liveTv));
        }
        if (rows.getChildCount() == 0) {
            notice(getString(R.string.no_inputs));
            return;
        }

        // Drop in: fade and unfold from the top edge.
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.showAsDropDown(anchor, 0, (int) (10 * density), Gravity.START);
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(220)
                .setInterpolator(Ui.ease()).start();
        rows.getChildAt(0).requestFocus();
    }

    private void addSeparator(LinearLayout rows) {
        View line = new View(this);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
    }

    private void addInputRow(LinearLayout rows, PopupWindow popup, int iconRes, String title, int state, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        TextView status = row.findViewById(R.id.status);
        View dot = row.findViewById(R.id.dot);
        // This TV reports "standby" for every port whether or not something is plugged in, so only
        // definite states are shown.
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            dot.setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            dot.setVisibility(View.GONE);
        } else {
            status.setVisibility(View.GONE);
            dot.setVisibility(View.GONE);
        }
        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        rows.addView(row);
    }
}
