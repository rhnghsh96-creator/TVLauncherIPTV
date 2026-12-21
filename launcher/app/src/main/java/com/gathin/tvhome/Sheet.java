package com.gathin.tvhome;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * The glass sheet on the right edge of the screen and every page shown in it: the Control Center, the option
 * pages behind its controls (hold OK), the wallpaper picker, Utilities, and the one settings page that holds
 * every adjustable thing for weather, clocks and news.
 *
 * It is part of the home screen, not a separate window: full height, attached on the right, rounded on the
 * left. Opening it slides it in while the apps drift away; Left from a page's first column, or Back, steps back
 * one page and finally slides it out.
 */
final class Sheet {

    private static final int WIDTH_DP = 424, OVERHANG_DP = 36;

    private final MainActivity a;
    private final float d;
    private View panel;
    private LinearLayout rows;
    private TextView help;
    private Runnable back = () -> { };
    private Runnable onClosed;
    private int width;

    Sheet(MainActivity activity) {
        a = activity;
        d = activity.density;
    }

    boolean isOpen() {
        return panel != null;
    }

    /** True while the sheet slides away: it is still there, but no longer takes keys. */
    boolean isClosing() {
        return panel != null && closing;
    }

    /** The sheet's width in pixels (its overhang included), for placing things beside it. */
    int widthPx() {
        return width;
    }

    void refresh() {
        if (panel != null) Frost.refresh(panel);
    }

    /**
     * True when Up or Down from the focused row would land on something behind the sheet (a Watch Next card, the
     * home screen). A list that can still scroll is left alone: it moves first, and is asked again at its end.
     */
    boolean wouldLeave(int direction) {
        if (panel == null) return false;
        View f = panel.findFocus();
        if (f == null) return false;
        View next = f.focusSearch(direction);
        if (next == null || next == f) return false;
        for (android.view.ViewParent p = next.getParent(); p != null; p = p.getParent()) if (p == panel) return false;
        int way = direction == View.FOCUS_DOWN ? 1 : -1;
        for (android.view.ViewParent p = f.getParent(); p instanceof View && p != panel; p = p.getParent())
            if (p instanceof ScrollView && ((View) p).canScrollVertically(way)) return false;
        return true;
    }

    /** Back or Left-from-the-first-column: one step back. */
    void back() {
        up();
    }

    /** Opens the sheet on `firstPage`. `closed` (may be null) runs after it has slid away. */
    void show(Runnable firstPage, Runnable closed) {
        if (panel != null) {
            if (!closing) return;
            dismissNow();                        // still sliding out: finish that first, then open afresh
        }
        // Where the selector was when the sheet opened: it goes back there when the sheet goes, not to the first
        // app on the home screen (where Android puts it once the sheet's own buttons are gone). Reopening after the
        // PIN pad keeps the place from the first opening (the pad's own view has the selector by now).
        if (!(keepReturn && returnTo != null && returnTo.isAttachedToWindow())) returnTo = a.getCurrentFocus();
        keepReturn = false;
        closing = false;
        places.clear();
        onClosed = closed;
        panel = a.getLayoutInflater().inflate(R.layout.popup_inputs, a.root, false);
        final View p = panel;
        p.setBackground(Frost.sheet(p, 34 * d));
        p.setElevation(0f);
        rows = p.findViewById(R.id.rows);
        rows.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
        int over = px(OVERHANG_DP);
        width = px(WIDTH_DP) + over;
        ((ViewGroup) p).setClipChildren(false);
        ((ViewGroup) p).setClipToPadding(false);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        rows.setPadding(px(26), px(26), px(22) + over, px(12));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        lp.rightMargin = -over;                       // the right edge sits off-screen
        p.setTag(R.id.label, UiAudit.PANE);              // drawn over the home screen
        ((ViewGroup) a.findViewById(android.R.id.content)).addView(p, lp);
        if (a.nightVeil != null) a.nightVeil.bringToFront();   // Night dim covers the sheet as well
        a.setHomeHidden(true, -56);
        a.today.setFocusBlocked(true);          // nothing on the page behind can take the selector
        firstPage.run();
        slideIn(p);
    }

    /** The slide-in waiting for the first drawing of the page, so close() can call it off. */
    private android.view.ViewTreeObserver.OnPreDrawListener pendingSlide;
    private boolean closing, keepReturn;

    /**
     * Slides the freshly built sheet in from the right without a hardware layer. The page is drawn once off-screen
     * first and the movement starts on the frame after, so the costly first drawing does not eat the start of it.
     * The glass is repainted each frame only while this slide runs (it shows the picture behind it, which moves).
     */
    private void slideIn(final View p) {
        p.setTranslationX(width);
        pendingSlide = new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                p.getViewTreeObserver().removeOnPreDrawListener(this);
                if (pendingSlide == this) pendingSlide = null;
                if (panel != p || closing) return true;
                p.animate().translationX(0f).setStartDelay(16).setDuration(Ui.PAGE_IN_MS - 60).setInterpolator(Ui.ease())
                        .setUpdateListener(an -> Frost.refresh(p))
                        .withEndAction(() -> {
                            if (!closing) p.animate().setUpdateListener(null);
                            if (panel == p) Frost.refresh(p);
                        }).start();
                return true;
            }
        };
        p.getViewTreeObserver().addOnPreDrawListener(pendingSlide);
    }

    /** Slides the sheet back off the right edge. */
    void close() {
        if (panel == null || closing) return;
        final View p = panel;
        closing = true;
        if (pendingSlide != null) {              // not drawn yet: the slide-in has not begun and never will
            p.getViewTreeObserver().removeOnPreDrawListener(pendingSlide);
            pendingSlide = null;
        }
        a.homeComingBack();                      // the home screen fades in as the sheet leaves, not after it is gone
        // Starting this cancels a slide-in that is running; the glass is repainted as it moves out too.
        p.animate().translationX(width).setStartDelay(0).setDuration(Ui.PAGE_OUT_MS - 40).setInterpolator(Ui.easeOut())
                .setUpdateListener(an -> Frost.refresh(p))
                .withEndAction(() -> {
                    p.animate().setUpdateListener(null);
                    if (panel == p) dismissNow();
                }).start();
    }

    /** Removes the sheet at once, for modules that open another screen. */
    void dismissNow() {
        if (panel == null) return;
        // The page behind can take the selector again before the sheet goes: removed first, the sheet left the
        // selector with nowhere to land, and on the pages that do not ask for it themselves it was lost.
        a.today.setFocusBlocked(false);
        final View gone = panel;
        ((ViewGroup) a.findViewById(android.R.id.content)).removeView(gone);
        panel = null;
        closing = false;
        if (pendingSlide != null) {
            gone.getViewTreeObserver().removeOnPreDrawListener(pendingSlide);
            pendingSlide = null;
        }
        gone.animate().cancel();                 // its end action sees panel != gone and does nothing
        Frost.setSheetClear(false);
        a.endWallpaperPreview();
        a.setHomeHidden(false, 0);
        boolean kept = handingOver;
        if (handingOver) {                   // stepping aside for the PIN pad or "Who's watching?": nothing rebuilt yet
            handingOver = false;
            keepReturn = true;               // the sheet may come back: it remembers where the selector was
        } else if (Profiles.stale) {         // the active profile's lists changed: its home screen is built afresh
            themeChanged = false;
            Profiles.reload(a);
        } else if (themeChanged) {           // the colour of focus light is set when the home screen is built
            themeChanged = false;
            a.recreate();
        }
        if (!kept) {
            final View back = returnTo;
            returnTo = null;
            if (back != null && back.isAttachedToWindow() && back.isShown() && !Profiles.stale) back.requestFocus();
        }
        Runnable r = onClosed;
        onClosed = null;
        if (r != null) r.run();
    }

    /** The view that had the selector when the sheet opened (see show). */
    private View returnTo;

    // =============================== the Control Center ===============================

    /**
     * Laid out the way Apple's Control Center is: one row of small, equal glass tiles for the things switched most
     * (each a rounded square with one symbol, its name and state underneath, white while on), then small switches
     * in labelled groups, and everything set once behind Settings at the bottom.
     *
     * Top to bottom: the title; five tiles (Sleep timer, Night dim, Quiet, VPN or Wi-Fi, Profile); the groups
     * (Home & pages, Apps & watching, Look, System); Settings. The list scrolls if it must; the help line, the world
     * clocks (whole, on their own line) and the device status stay at the foot. Inputs and the weather place are on
     * Settings. OK on a tile switches it on or off; holding OK opens its options. Up and Down go between rows, Left
     * and Right along them; Left from the first one, or Back, closes.
     */
    void mainPage() {
        start(this::close);
        wide(false);
        // The TV's safe area: nothing nearer than 48 dp to the right edge or 27 dp to the top and bottom.
        rows.setPadding(px(26), px(27), px(48) + px(OVERHANG_DP), px(27));
        title("Control Center");
        final LinearLayout body = scrollBody();
        body.setPadding(px(6), px(10), 0, px(10));         // room for a selected tile to grow, and its halo
        // The rows keep a 10 dp gap of their own on the right: the list reaches past it, so their edge is the safe one.
        ((ViewGroup.MarginLayoutParams) ((View) body.getParent()).getLayoutParams()).setMarginEnd(-px(10));
        final String device = a.weather.deviceStatus();    // one reading for the Wi-Fi tile and the foot
        final String net = networkName(device);
        final SharedPreferences p = a.prefs();
        final boolean lite = MainActivity.lite(p);
        final boolean vpn = Extras.on(p, "x_vpn");
        final int vpnApps = vpn ? Vpn.installed(a) : 0;      // counted once: the tile asks for its state on every paint

        // ---- what is playing, first, while music plays ----
        final View musicFirst = musicCard(body);
        // ---- the tiles: one row, all one size, edges in line with the strips below ----
        LinearLayout r1 = row(body, 0);
        ((LinearLayout.LayoutParams) r1.getLayoutParams()).setMarginEnd(px(10));
        View first = tile(r1, R.drawable.ms_timer, null, "Sleep timer",
                () -> SleepTimer.minutesLeft() == 0 ? "Off" : SleepTimer.minutesLeft() + " min",
                () -> SleepTimer.minutesLeft() > 0,
                "Sleep timer. OK: sleep in 30 minutes, or cancel. Hold OK for other times.",
                () -> SleepTimer.set(a, SleepTimer.minutesLeft() > 0 ? 0 : 30), this::sleepPage);
        tile(r1, R.drawable.ms_bedtime, null, "Night dim", a::nightLabel,
                () -> p.getInt("night_hour", 0) != 0,
                "Night dim. OK: a warmer, darker screen on or off. Hold OK to schedule it.",
                () -> {
                    p.edit().putInt("night_hour", p.getInt("night_hour", 0) != 0 ? 0 : MainActivity.NIGHT_NOW).apply();
                    a.updateNightVeil();
                }, this::nightPage);
        tile(r1, R.drawable.ms_visibility_off, null, "Quiet", a::quietLabel,
                () -> p.getBoolean("quiet_mode", true),
                "Quiet. OK: show only the clock when idle. Hold OK to set the delay.",
                () -> {
                    p.edit().putBoolean("quiet_mode", !p.getBoolean("quiet_mode", true)).apply();
                    a.armQuiet();
                }, this::quietPage);
        if (vpn) tile(r1, R.drawable.ms_vpn, null, "VPN", () -> Vpn.state(a, vpnApps), () -> Vpn.on(a),
                "VPN: Surfshark and NordVPN. OK opens the app, or shows how to get it. Hold OK: Wi-Fi settings.", () -> {
                    android.content.Intent only = null;
                    for (String[] app : Vpn.APPS) if (Vpn.launch(a, app) != null) only = Vpn.launch(a, app);
                    if (Vpn.installed(a) == 1 && only != null) {
                        dismissNow();
                        a.open(only);
                    } else {
                        vpnPage();
                    }
                }, this::openWifi);
        else tile(r1, R.drawable.ms_wifi, null, "Wi-Fi", () -> net, () -> false,
                "Wi-Fi" + (net.isEmpty() ? "" : ": " + net) + ". OK opens network settings.", this::openWifi, null);
        final String who = Profiles.current(a)[1];
        tile(r1, 0, Profiles.face(a, Profiles.current(a), 15), who, () -> "", () -> false,
                who + " is watching. OK switches profile.", () -> {
                    dismissNow();
                    a.picker.show(true);
                }, null);

        // ---- the switches, in groups ----
        final int tools = a.adapter.utilities().size(), hiddenN = a.adapter.hiddenCount();
        Tray home = tray(body, "HOME & PAGES", false, false);
        if (!lite) {                                         // Lite mode has neither page
            toggleChip(home, Today.NAME_MOVIES, true, () -> Today.moviesOn(p) ? "On" : "Off", () -> Today.moviesOn(p), Ui.GREEN,
                    "Movies and series, left of the apps. OK: on/off. Hold OK: customize.",
                    () -> {
                        p.edit().putBoolean("movies_on", !Today.moviesOn(p)).apply();
                        say(Today.moviesOn(p) ? "Encore on: press Left from the first app." : "Encore off.");
                    }, () -> settingsPage(this::mainPage));
            toggleChip(home, Today.NAME_NEWS, true, () -> Today.enabled(p) ? "On" : "Off", () -> Today.enabled(p), Ui.GREEN,
                    "News and weather, left of Encore. OK: on/off. Hold OK: customize.",
                    () -> {
                        p.edit().putBoolean("today_on", !Today.enabled(p)).apply();
                        say(Today.enabled(p) ? (Today.moviesOn(p) ? "Prelude on: it is left of Encore."
                                : "Prelude on: press Left from the first app.") : "Prelude off.");
                    }, () -> settingsPage(this::mainPage));
        }
        toggleChip(home, "Lite", true, () -> lite ? "On" : "Off", () -> lite, Ui.GREEN,
                "Only the clock and your apps, on a plain dark background. OK says what it does first.", () -> {
                    if (lite) {
                        dismissNow();
                        a.setLite(false);
                    } else {
                        litePage();                          // says what it will do, and asks first
                    }
                }, null);
        padTray(home, 3);

        Tray apps = tray(body, "APPS & WATCHING", false, false);
        toggleChip(apps, "More apps", false, () -> tools + (tools == 1 ? " app" : " apps"), () -> false, Ui.UTILITIES,
                "Every app kept off the home screen. Hold OK on one to move it back.", this::utilitiesPage, null);
        toggleChip(apps, "Edit apps", false, () -> hiddenN > 0 ? hiddenN + " hidden" : "", () -> false, Ui.EDIT,
                "Move, pin, hide or uninstall apps." + (hiddenN > 0 ? " Hold OK: unhide all." : ""),
                () -> {
                    dismissNow();
                    a.grid.postDelayed(a::startEdit, 380);
                }, hiddenN > 0 ? () -> {
                    dismissNow();
                    a.adapter.unhideAll();
                    int n = a.adapter.lastUnhidden;
                    a.notice(n == 1 ? "1 app is back on the home screen" : n + " apps are back on the home screen");
                } : null);
        if (!lite) toggleChip(apps, "Customize", false, () -> "", () -> false, Ui.CYAN,
                "What Encore and Prelude show: weather place, markets, news, countries and services.",
                () -> settingsPage(this::mainPage), null);
        padTray(apps, 3);

        // Look and System are short: side by side on one line, each with its own heading.
        LinearLayout pair = row(body, 0);
        Tray look = tray(pair, "LOOK", false, true);
        if (!lite) toggleChip(look, "Wallpaper", false, () -> "", () -> false, Ui.WALLPAPER,
                "Folders, live preview, rotate or pin a photo.",
                () -> wallpaperPage(p.getInt("wallpaper_folder", 0)), null);     // range-checked in wallpaperPage
        toggleChip(look, "Theme", false, () -> Extras.THEMES[Extras.theme(p)], () -> false, Ui.FOCUS,
                "The colour of the light on whatever is selected. OK: the next one; the home screen takes it on closing.",
                () -> {
                    p.edit().putInt("x_theme", (Extras.theme(p) + 1) % Extras.THEMES.length).apply();
                    Ui.FOCUS = Extras.themeColor(p);
                    themeChanged = true;
                }, null);
        padTray(look, 2);
        Tray system = tray(pair, "SYSTEM", true, false);
        if (vpn) toggleChip(system, "Wi-Fi", false, () -> "", () -> false, Ui.UTILITIES,
                "Wi-Fi: opens network settings.", this::openWifi, null);
        toggleChip(system, "Fire TV", false, () -> "", () -> false, Ui.UTILITIES,
                "Fire TV's own settings: display, sound, network, remotes.", () -> {
                    dismissNow();
                    a.open(new Intent(Settings.ACTION_SETTINGS));
                }, null);
        padTray(system, 2);

        // ---- everything set once ----
        ImageView gear = new ImageView(a);
        gear.setImageDrawable(a.getDrawable(R.drawable.ms_settings).mutate());
        final LinearLayout last = row(body, 14);
        squeeze.add(() -> ((LinearLayout.LayoutParams) last.getLayoutParams()).topMargin = px(4));
        wideModule(last, gear, "SETTINGS", "Profiles, inputs, weather, clocks", null, 1f,
                "Everything set once: profiles and the kids lock, the TV's inputs, the weather place, world clocks and the extras.",
                this::extrasPage);

        // What the focused control does (two lines: the hold-OK hints are long), then the foot: the world clocks on
        // a line of their own (always whole: they may take a second line, never "…"), daylight in Lite mode, and
        // the device status.
        helpLine(2);
        String sun = p.getString("wx_sun", "");
        footLine("CLOCKS", wholeClocks(a.weather.clocksLine()), 6, true);
        if (lite) footLine("SUN", sun.startsWith("Sun") ? sun.substring(3).trim() : sun, 4);
        footLine("DEVICE", device, 4);
        // Taller than the list's room (it scrolls, and Settings would sit under the fading edge): tighter spacing.
        final View scroll = (View) body.getParent();
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            private boolean done;

            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (done || b - t <= 0 || body.getHeight() <= 0 || panel == null) return;
                done = true;
                if (body.getHeight() <= (b - t) - v.getPaddingTop() - v.getPaddingBottom()) return;
                for (Runnable q : squeeze) q.run();
                body.requestLayout();
            }
        });
        if (musicFirst != null && focusMusic) first = musicFirst;
        focusMusic = false;
        focus(first);
    }

    /** Opens the system's Wi-Fi settings. */
    private void openWifi() {
        dismissNow();
        a.open(new Intent(Settings.ACTION_WIFI_SETTINGS));
    }

    /** The network in a word or two for the Wi-Fi tile: its name, "Ethernet", or "No network". */
    static String networkName(String s) {
        int cut = s.indexOf("  ·  ");
        String net = cut < 0 ? s : s.substring(0, cut);
        if (s.contains("  ·  Offline")) return "Offline";
        if (net.startsWith("Wi-Fi ")) net = net.substring(6);
        else if (net.equals("Wi-Fi")) net = "Connected";     // Fire OS 8 hides the network's name
        return net;
    }

    /** Tweaks that fit a tall Control Center to its list: run once if it is taller (see mainPage). */
    private final java.util.ArrayList<Runnable> squeeze = new java.util.ArrayList<>();

    /** A quiet heading over a group, in the same letters as the settings pages' cards. */
    private void section(LinearLayout parent, String heading) {
        final TextView h = text(heading, 11, 0xB3FFFFFF);
        h.setLetterSpacing(0.16f);
        h.setPadding(px(6), px(14), 0, px(6));
        parent.addView(h);
        squeeze.add(() -> h.setPadding(px(6), px(6), 0, px(4)));
    }

    private LinearLayout footLine(String name, String value, int topDp) {
        return footLine(name, value, topDp, false);
    }

    /** A line at the foot: a quiet name, then its words. `whole`: the words wrap rather than end in "…". */
    private LinearLayout footLine(String name, String value, int topDp, boolean whole) {
        if (value.isEmpty()) return null;
        LinearLayout r = row(rows, topDp);
        r.setGravity(whole ? Gravity.TOP : Gravity.CENTER_VERTICAL);
        TextView n = text(name, 11, 0x99FFFFFF);
        n.setLetterSpacing(0.18f);
        r.addView(n, new LinearLayout.LayoutParams(px(62), -2));
        TextView v = text(value, 11, 0xE6FFFFFF);
        if (whole) {
            v.setMaxLines(2);
            v.setLineSpacing(0f, 1.15f);
        } else {
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
        }
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    /**
     * The clocks line with each clock held together ("New York 1:44 AM" never breaks inside), so when three
     * clocks need a second line it breaks only between clocks.
     */
    static String wholeClocks(String line) {
        if (line == null || line.trim().isEmpty()) return "";
        String[] parts = line.trim().split("\\s*\u00B7\\s*");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append("  \u00B7  ");
            sb.append(part.trim().replaceAll("\\s+", "\u00A0"));
        }
        return sb.toString();
    }

    /**
     * A group of small switches: its heading, then one quiet strip of glass holding the switches side by side.
     * One frosted capsule (Kit.GlassCapsule, as Encore's section bar has) is the selector inside the strip: it
     * appears under the switch the selector lands on and flows along the strip as it moves, and goes when the
     * selector leaves. `hasLeft` / `hasRight`: another group sits beside this one on the same line, so Left or
     * Right at this strip's end goes on to it rather than closing the sheet or stopping.
     */
    private Tray tray(LinearLayout parent, String heading, boolean hasLeft, boolean hasRight) {
        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        section(column, heading);
        Tray t = new Tray();
        t.hasLeft = hasLeft;
        t.hasRight = hasRight;
        column.addView(t, new LinearLayout.LayoutParams(-1, -2));
        boolean beside = hasLeft || hasRight;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(beside ? 0 : -1, -2, beside ? 1f : 0f);
        lp.setMarginEnd(px(10));                         // lines up with the right edge of the tiles above
        parent.addView(column, lp);
        return t;
    }

    /** The strip a group's switches sit in, and the capsule that is its selector while it has the selector. */
    private final class Tray extends LinearLayout {
        static final int PAD = 4, CHIP = 32;             // the strip's corner is the chip's (16) plus this padding: concentric
        final GradientDrawable surface = new GradientDrawable();
        Kit.GlassCapsule glass;
        boolean hasLeft, hasRight;

        Tray() {
            super(a);
            setGravity(Gravity.CENTER_VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);
            setPadding(px(PAD), px(PAD), px(PAD), px(PAD));
            surface.setCornerRadius(px(CHIP / 2f + PAD));
            surface.setColor(0x38000000);
            surface.setStroke(Math.max(1, px(0.5f)), 0x26FFFFFF);
            setBackground(surface);
        }

        /** The selector landed on `chip`: the capsule appears there (or flows there from the switch it was on). */
        void select(View chip) {
            if (glass == null) {
                glass = new Kit.GlassCapsule(a);
                setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{surface, glass}));
            }
            glass.moveTo(chip, true);                    // not laid out yet (a page just built): see onLayout
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            // The selector can land before the switches have their places (a page rebuilt with the selector kept):
            // the capsule is put under it as soon as they do.
            if (glass == null || glass.placed()) return;
            View f = getFocusedChild();
            if (f != null) glass.moveTo(f, true);
        }

        /** The selector left a switch: once it is plain that it left the strip altogether, the capsule goes. */
        void left() {
            post(() -> {
                if (glass == null) return;
                for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).isFocused()) return;
                glass = null;
                setBackground(surface);
            });
        }
    }

    /** Set before showing: the Control Center opens with the selector on the music's play/pause. */
    boolean focusMusic;

    /**
     * Now playing: the cover, the title and the artist, and Previous, Play or Pause, Next. Shown only while something
     * plays (or is paused a little while). Returns its play/pause switch, or null when there is nothing.
     */
    private View musicCard(LinearLayout body) {
        final NowPlaying np = NowPlaying.get(a);
        final NowPlaying.Song s = np.song();
        if (s == null) return null;
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView art = new android.widget.ImageView(a);
        art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        if (s.art != null) art.setImageBitmap(s.art);
        else art.setBackgroundColor(0xFF2A2340);
        art.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(8));
            }
        });
        art.setClipToOutline(true);
        head.addView(art, new LinearLayout.LayoutParams(px(52), px(52)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(s.title, 15, 0xFFFFFFFF);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        TextView by = text((s.artist.isEmpty() ? "" : s.artist + "  \u00B7  ") + s.appName, 12, 0xB3FFFFFF);
        by.setSingleLine(true);
        by.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(t);
        words.addView(by);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, -2, 1f);
        wl.setMarginStart(px(12));
        head.addView(words, wl);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.setMargins(px(6), px(4), px(16), px(2));
        body.addView(head, hl);

        Tray keys = tray(body, "NOW PLAYING", false, false);
        toggleChip(keys, "Previous", false, () -> "", () -> false, Ui.CYAN, "The song before.", np::previous, null);
        View play = toggleChip(keys, s.playing ? "Pause" : "Play", false, () -> "", () -> false, Ui.CYAN,
                "Play or pause. Hold OK: open " + (s.appName.isEmpty() ? "the app" : s.appName) + ".", () -> {
                    np.playPause();
                }, () -> {
                    android.content.Intent go = np.appIntent();
                    if (go != null) {
                        dismissNow();
                        a.open(go);
                    }
                });
        toggleChip(keys, "Next", false, () -> "", () -> false, Ui.CYAN, "The next song.", np::next, null);
        // The words follow the music while the Control Center is open.
        final TextView playWord = (TextView) ((LinearLayout) play).getChildAt(0);
        final NowPlaying.Listener follow = now -> {
            if (now == null) return;
            playWord.setText(now.playing ? "Pause" : "Play");
            t.setText(now.title);
            if (now.art != null) art.setImageBitmap(now.art);
        };
        np.listen(follow);
        head.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                np.stopListening(follow);
            }
        });
        return play;
    }

    /** Fills a strip out to `columns` equal places, so switches are the same width in every group. */
    private void padTray(Tray t, int columns) {
        for (int i = t.getChildCount(); i < columns; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
            if (i > 0) lp.setMarginStart(px(Tray.PAD));
            t.addView(new View(a), lp);
        }
    }

    /**
     * A switch in a group: its name, a small lamp when it is one (lit in its colour while on), and its value.
     * While on, a little of its colour rests in it too. Selected, the group's capsule sits under it.
     */
    private View toggleChip(final Tray parent, String name, boolean isSwitch, Callable<String> value, Callable<Boolean> on, int color,
                            String helpText, Runnable press, Runnable hold) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER);
        c.setFocusable(true);
        c.setClickable(true);
        // Two trays side by side have half the width each: a little less padding keeps "Wallpaper" from being cut.
        int chipPad = parent.hasLeft || parent.hasRight ? 6 : 10;
        c.setPadding(px(chipPad), 0, px(chipPad), 0);
        TextView n = text(name, 12, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(n, new LinearLayout.LayoutParams(-2, -2, 0f));
        // A switch shows its state as a small lamp beside a white label, which reads on any wallpaper.
        final GradientDrawable lamp = new GradientDrawable();
        lamp.setShape(GradientDrawable.OVAL);
        if (isSwitch) {
            View dot = new View(a);
            dot.setBackground(lamp);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(6), px(6));
            dl.setMarginStart(px(7));
            c.addView(dot, dl);
        }
        TextView v = text("", 11, 0xCCFFFFFF);
        v.setSingleLine(true);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-2, -2);
        vl.setMarginStart(px(6));
        c.addView(v, vl);
        final GradientDrawable chipBody = new GradientDrawable();
        chipBody.setCornerRadius(px(Tray.CHIP / 2f));
        c.setBackground(chipBody);
        // In a narrow chip the value is left out rather than cut off: the name is what the chip is.
        final Runnable fitValue = () -> {
            if (v.getText().length() == 0 || c.getWidth() == 0) return;
            float need = n.getPaint().measureText(n.getText().toString()) + px(6) + v.getPaint().measureText(v.getText().toString())
                    + (isSwitch ? px(13) : 0);
            boolean fits = need <= c.getWidth() - c.getPaddingLeft() - c.getPaddingRight();
            if ((v.getVisibility() == View.VISIBLE) != fits) v.setVisibility(fits ? View.VISIBLE : View.GONE);
        };
        c.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) c.post(fitValue);
        });
        final Runnable paint = () -> {
            boolean lit = false;
            String val = "";
            try {
                lit = on.call();
                val = value.call();
            } catch (Exception ignored) {
            }
            v.setText(val);
            // Whether the value fits is decided now, not a frame later: shown and then hidden, it made the name jump
            // each time the selector landed (More apps).
            if (val.isEmpty()) v.setVisibility(View.GONE);
            else if (c.getWidth() == 0) {
                v.setVisibility(View.VISIBLE);
                c.post(fitValue);
            } else fitValue.run();
            lamp.setColor(lit ? brighten(color) : 0x59FFFFFF);
            // Selected, the capsule under it is the whole look; otherwise a faint body, tinted while on.
            chipBody.setColor(c.isFocused() ? 0 : lit ? 0x2E000000 | (color & 0xFFFFFF) : 0x12FFFFFF);
        };
        c.setOnFocusChangeListener((view, f) -> {
            paint.run();
            if (f) {
                parent.select(c);
                say(helpText);
            } else {
                parent.left();
            }
        });
        c.setOnClickListener(view -> {
            press.run();
            if (panel != null && c.getParent() != null) paint.run();
        });
        if (hold != null) {
            c.setOnLongClickListener(view -> {
                hold.run();
                return true;
            });
        }
        c.setOnKeyListener(chipKeys);
        paint.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(Tray.CHIP), 1f);
        if (parent.getChildCount() > 0) lp.setMarginStart(px(Tray.PAD));
        parent.addView(c, lp);
        return c;
    }

    /**
     * Keys on a switch in a group: as on any row (Back, or Left from the first, steps back; Right from the last
     * stays), except that a group with another beside it hands Left or Right at its end on to that group.
     */
    private final View.OnKeyListener chipKeys = (v, key, e) -> {
        Tray t = (Tray) v.getParent();
        int at = t.indexOfChild(v);
        boolean firstOne = true, lastOne = true;
        for (int i = 0; i < at; i++) if (t.getChildAt(i).isFocusable()) firstOne = false;
        for (int i = at + 1; i < t.getChildCount(); i++) if (t.getChildAt(i).isFocusable()) lastOne = false;
        if (key == KeyEvent.KEYCODE_BACK || (key == KeyEvent.KEYCODE_DPAD_LEFT && firstOne && !t.hasLeft)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) up();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        return key == KeyEvent.KEYCODE_DPAD_RIGHT && lastOne && !t.hasRight;
    };

    /**
     * A broad module on one line: a picture or a big figure at the left, then a small heading over one line of
     * words (Settings). `weight` shares a line between two. Its height and corners are the
     * strips' family: the same corner as the strips of switches above it (20 dp).
     */
    private View wideModule(LinearLayout parent, View art, String heading, final String words, final String shortWords,
                            float weight, String helpText, Runnable press) {
        LinearLayout m = new LinearLayout(a);
        m.setGravity(Gravity.CENTER_VERTICAL);
        m.setFocusable(true);
        m.setClickable(true);
        m.setPadding(px(14), 0, px(14), 0);
        if (art instanceof ImageView) {
            ImageView im = (ImageView) art;
            if (im.getDrawable() != null) im.getDrawable().setTint(0xFFFFFFFF);
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(px(24), px(24));
            al.setMarginEnd(px(12));
            m.addView(art, al);
        } else {
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2);
            al.setMarginEnd(px(12));
            m.addView(art, al);
        }
        LinearLayout lines = new LinearLayout(a);
        lines.setOrientation(LinearLayout.VERTICAL);
        TextView h = text(heading, 10, 0xB3FFFFFF);
        h.setLetterSpacing(0.14f);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        lines.addView(h);
        final TextView w = text(words, 13, 0xFFFFFFFF);
        w.setSingleLine(true);
        w.setEllipsize(TextUtils.TruncateAt.END);
        w.setPadding(0, px(2), 0, 0);
        lines.addView(w);
        if (shortWords != null) {                // the short form when the long one does not fit the room it has
            w.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int room = r - l - w.getPaddingLeft() - w.getPaddingRight();
                if (room <= 0) return;
                final String want = w.getPaint().measureText(words) > room ? shortWords : words;
                if (!want.contentEquals(w.getText())) w.post(() -> w.setText(want));
            });
        }
        m.addView(lines, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView go = text("›", 17, 0x99FFFFFF);
        go.setPadding(px(6), 0, 0, px(2));
        m.addView(go);
        final Runnable paint = () -> m.setBackground(Frost.glass(m, px(Tray.CHIP / 2f + Tray.PAD), m.isFocused(), Ui.FOCUS));
        m.setOnFocusChangeListener((v, f) -> {
            paint.run();
            m.animate().scaleX(f ? 1.03f : 1f).scaleY(f ? 1.03f : 1f).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
            if (f) say(helpText);
        });
        m.setOnClickListener(v -> press.run());
        m.setOnKeyListener(keys);
        paint.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(56), weight);
        lp.setMarginEnd(px(10));
        parent.addView(m, lp);
        return m;
    }

    // =============================== option pages (hold OK on a control) ===============================

    /**
     * Settings, at the foot of the Control Center: everything that is set once. Locks and clocks, look and sound,
     * and the extras, each with its own switch.
     */
    void extrasPage() {
        start(this::mainPage);
        wide(true);
        title("Settings");
        final LinearLayout body = scrollBody();
        final SharedPreferences p = a.prefs();
        final boolean lite = MainActivity.lite(p);

        LinearLayout general = card(body, "GENERAL");
        View first = setting(general, "World clocks", "Up to " + Weather.MAX_CLOCKS + " cities under the Control Center",
                Weather.clockZones(a).size() + " of " + Weather.MAX_CLOCKS, row -> clocksPage(this::extrasPage));
        if (!lite) {                                  // Lite mode fetches no weather
            String place = Weather.isAutomatic(a) ? "Automatic" : a.weather.place().split(",")[0].trim();
            setting(general, "Weather place", "The city the forecast and the weather on Prelude are for",
                    place, row -> locationPage(this::extrasPage, null));
        }
        if (!Profiles.kid(a)) setting(general, "Fire TV's own home", "Amazon's home screen; the Home button brings this one back", null, row -> {
            dismissNow();
            SafeMode.openFireHome(a);
        });
        setting(general, "Inputs", "The TV's HDMI ports and Live TV", null, row -> {
            dismissNow();
            View inputs = a.findViewById(R.id.btnInputs);      // the same list the top bar's Inputs opens
            if (inputs != null) inputs.performClick();
        });
        setting(general, "Lite mode", "Only the clock and your apps, on a plain dark background", lite, row -> {
            if (lite) {
                dismissNow();
                a.setLite(false);
            } else {
                litePage();               // says what it will do, and asks first
            }
        });
        final boolean fast = HomeWatchService.homeFast(a);
        setting(general, "Home button", "How quickly Home brings this screen back",
                !HomeWatchService.homeKnown(a) ? "Not checked" : fast ? "Instant" : HomeCover.allowed(a) ? "Instant cover" : "5 seconds",
                row -> homePage());

        // A child's profile has no profile settings at all: not the profiles (it cannot change them), and not the
        // Kids lock either, or a child could set a PIN nobody else knows and keep everyone in their profile.
        if (!Profiles.kid(a)) {
            LinearLayout profiles = card(body, "PROFILES");
            profileRows(profiles, this::extrasPage);
            // The pad comes back to this page when done, and Back on it does too (it used to drop to the home screen).
            setting(profiles, "Kids lock", "A PIN to leave a child's profile", Profiles.pin(a).isEmpty() ? "Off" : "On", row -> {
                if (Profiles.pin(a).isEmpty()) viaPad((done, back) -> a.picker.choosePin(() -> {
                    a.notice("Kids lock is on");
                    done.run();
                }, back), this::extrasPage);
                else viaPad((done, back) -> a.picker.askPin(() -> {
                    Profiles.setPin(a, "");
                    a.notice("Kids lock is off");
                    done.run();
                }, back), this::extrasPage);
            });
        }

        LinearLayout look = card(body, "LOOK");
        setting(look, "Theme", "The colour of the light on whatever is selected", Extras.THEMES[Extras.theme(p)], row -> {
            // Cycles in place. The home screen takes the new colour when this sheet closes.
            p.edit().putInt("x_theme", (Extras.theme(p) + 1) % Extras.THEMES.length).apply();
            Ui.FOCUS = Extras.themeColor(p);
            themeChanged = true;
            row.value(Extras.THEMES[Extras.theme(p)]);
        });
        setting(look, "Stage icon", "Three liquid glass designs: OK shows the next one on the dock", StageArt.NAMES[StageArt.pick(a)], row -> {
            int i = StageArt.next(a);
            row.value(StageArt.NAMES[i]);
            a.adapter.stageArtChanged();
            a.adapter.reload();
            a.notice("Stage icon: " + StageArt.NAMES[i]);
        });
        switches(look, p, "look");

        switches(card(body, "HOME SCREEN"), p, "home");
        switches(card(body, "ENCORE"), p, "watch");
        switches(card(body, "YOUR PAGES"), p, "yours");
        if (!Profiles.kid(a)) {
            LinearLayout app = card(body, "THIS APP");
            setting(app, "Check for update", "Gets the newest version from GitHub, checks it, then the TV asks before installing",
                    BuildConfig.VERSION_NAME.replaceFirst("^3\\.", "").replaceFirst("-.*$", ""), row -> {
                row.value("Checking…");
                Updater.check(a, false, (words, installing) -> {
                    row.value(installing ? "Installing…" : BuildConfig.VERSION_NAME.replaceFirst("^3\\.", "").replaceFirst("-.*$", ""));
                    a.notice(words);
                });
            });
            setting(app, "Early updates", "Take new versions a few days before the other TVs, to try them first",
                    Updater.early(a), row -> {
                boolean on = !Updater.early(a);
                Updater.setEarly(a, on);
                row.on(on);
            });
            int kept = Reports.count();
            setting(app, "Something's wrong", "Saves a problem report on this TV for whoever looks after it. Never your account",
                    kept == 0 ? "" : kept + " saved", row -> {
                int n = Reports.saveNow("Settings");
                row.value(n + " saved");
                a.notice("Saved a problem report");
            });
            setting(app, "Send a problem report", "A code for your phone's camera: it opens the newest report on GitHub to send", null,
                    row -> ReportQr.show(a));
        }
        focus(first);
    }

    // =============================== profiles ===============================

    /** True while the sheet steps aside for the PIN pad or "Who's watching?" and comes back (or hands over) after. */
    private boolean handingOver;

    /** Back to "Who's watching?", where these profile pages were opened from (hold OK on a card). */
    void toPicker() {
        if (panel != null) {
            handingOver = true;
            dismissNow();
        }
        a.picker.show();
    }

    /** The way back to "Who's watching?" for pages opened from it (one object, so it can be told apart). */
    final Runnable backToPicker = this::toPicker;

    /** Shows `page` in a fresh sheet after the PIN pad, or "Who's watching?" when that is where it leads. */
    private void reopen(Runnable page) {
        if (page == backToPicker) toPicker();
        else show(page, null);
    }

    /**
     * Runs one step on the PIN pad (which is drawn by "Who's watching?"), then shows `page` again in the sheet.
     * Back on the pad also comes back to `page`. `step` gets what to run when done and what to run on Back.
     */
    private void viaPad(java.util.function.BiConsumer<Runnable, Runnable> step, final Runnable page) {
        handingOver = true;
        dismissNow();
        Runnable back = () -> reopen(page);
        step.accept(back, back);
    }

    /** One row per profile, then Add profile. */
    private void profileRows(LinearLayout card, final Runnable from) {
        final List<String[]> all = Profiles.all(a);
        for (final String[] p : all) {
            // Its page can rename it and save its history to a file: someone else's locked profile asks its PIN
            // first, as switching to it does. The one in use was unlocked on the way in.
            setting(card, p[1], profileWords(p), null, row -> {
                if (Profiles.still(a, p[0]) || Profiles.pinOf(a, p[0]).isEmpty()) profilePage(p[0], from);
                else viaPad((done, back) -> a.picker.askPinFor(p, () -> reopen(() -> profilePage(p[0], from)), back), from);
            });
        }
        if (Profiles.canAdd(all)) setting(card, "Add profile", "Someone new: a name, a picture, and whether it is a child's",
                null, row -> addProfile(from));
    }

    /** What a profile is, in a few words: whose, locked, and whose lists it uses. */
    private String profileWords(String[] p) {
        String main = Profiles.all(a).get(0)[1];
        return (Profiles.isMain(p) ? "Main profile" : "1".equals(p[2]) ? "Child's profile" : "Grown-up's profile")
                + (Profiles.pinOf(a, p[0]).isEmpty() ? "" : " \u00B7 PIN")
                + (Profiles.shares(p) ? " \u00B7 lists shared with " + main : "");
    }

    /** One profile's page: name, picture, PIN, sharing the main profile's lists, and removing it. */
    void profilePage(final String id, final Runnable from) {
        final String[] p = Profiles.find(a, id);
        if (p == null || Profiles.kid(a)) {
            from.run();
            return;
        }
        final Runnable here = () -> profilePage(id, from);
        start(from);
        wide(true);
        title(p[1]);
        final LinearLayout body = scrollBody();
        LinearLayout card = card(body, "PROFILE");
        View first = setting(card, "Name", "Shown on Who's watching? and the home screen", p[1],
                row -> askName("Rename " + p[1], p[1], id, "Save", here, name -> {
                    Profiles.rename(a, id, name);
                    if (Profiles.still(a, id)) a.showWho();       // the top bar's face and greeting say the new name
                    here.run();
                }));
        setting(card, "Picture", "A photo, or the first letter on a colour", Profiles.pictureName(p[3]),
                row -> picturePage("Picture for " + p[1], p[1], p[3], p[3], here, pic -> {
                    Profiles.setPicture(a, id, pic);
                    if (Profiles.still(a, id)) a.showWho();
                    here.run();
                }));
        if ("1".equals(p[2])) {
            // A child's bedtime: from then until 6 am this profile plays nothing (Bedtime).
            final SharedPreferences kidPrefs = a.getSharedPreferences(Profiles.file(id), android.content.Context.MODE_PRIVATE);
            setting(card, "Bedtime", "From this time until 6 am, " + p[1] + "'s profile plays nothing", Bedtime.words(Bedtime.of(kidPrefs)), row -> {
                int next = Bedtime.next(Bedtime.of(kidPrefs));
                kidPrefs.edit().putInt("bedtime", next).apply();
                row.value(Bedtime.words(next));
            });
        }
        boolean locked = !Profiles.pinOf(a, id).isEmpty();
        setting(card, "PIN", "Four digits asked when switching to " + p[1], locked ? "On" : "Off", row -> {
            if (Profiles.pinOf(a, id).isEmpty()) {
                viaPad((done, back) -> a.picker.choosePinFor(p, () -> {
                    a.notice("PIN set for " + p[1]);
                    done.run();
                }, back), here);
            } else {
                pinPage(id, here);
            }
        });
        if (Profiles.canShare(p)) {
            final String main = Profiles.all(a).get(0)[1];
            setting(card, "Share lists with " + main, "Uses " + main + "'s watchlist, likes and watched titles, and "
                    + "recommendations follow them. Off: " + p[1] + " keeps their own.", Profiles.shares(p), row -> {
                boolean on = !Profiles.shares(Profiles.find(a, id));
                Profiles.setShare(a, id, on);
                row.on(on);
            });
        }
        // The profile's lists and settings in a file, for a TV in another home: never the IPTV account or PINs.
        setting(card, "Save to a file for another TV", "Lists and settings, without the IPTV account or PINs", "", row -> {
            row.value("Saving…");
            ProfileMove.exportLater(a, id, row::value);
        });
        if (!Profiles.isMain(p)) {
            setting(card, "Remove profile", "Deletes " + p[1] + "'s settings, dock and lists from this stick", null, row -> {
                if (Profiles.still(a, id)) a.notice("Switch to another profile first, then remove this one");
                else removePage(id, here, from);
            });
        }
        focus(first);
    }

    /** Change or remove a profile's PIN: the PIN itself is asked first. */
    private void pinPage(final String id, final Runnable from) {
        final String[] p = Profiles.find(a, id);
        start(from);
        title("PIN for " + p[1]);
        blurb("Asked when anyone switches to " + p[1] + " on Who's watching?.");
        View change = option(rows, "Change PIN", false, Ui.GREEN, () -> viaPad((done, back) ->
                a.picker.askPinFor(p, () -> a.picker.choosePinFor(p, () -> {
                    a.notice("PIN changed for " + p[1]);
                    done.run();
                }, back), back), from));
        option(rows, "Remove PIN", false, Ui.GREEN, () -> viaPad((done, back) -> a.picker.askPinFor(p, () -> {
            Profiles.setPinOf(a, id, "");
            a.notice("PIN removed for " + p[1]);
            done.run();
        }, back), from));
        focus(change);
    }

    /** Asks before removing a profile: its settings go for good. Its own PIN is asked first when it has one. */
    private void removePage(final String id, final Runnable from, final Runnable after) {
        final String[] p = Profiles.find(a, id);
        start(from);
        title("Remove " + p[1] + "?");
        blurb("This deletes " + p[1] + "'s settings, dock, wallpaper and PIN from this stick"
                + (Profiles.shares(p) ? ". The lists shared with " + Profiles.all(a).get(0)[1] + " are kept." : ", with their watchlist and likes.")
                + " It cannot be undone.");
        View no = option(rows, "Cancel", false, Ui.GREEN, from);
        option(rows, "Remove " + p[1], false, Ui.GREEN, () -> {
            final String name = p[1];
            Runnable gone = () -> {
                if (Profiles.remove(a, id)) a.notice(name + " removed");
            };
            if (Profiles.pinOf(a, id).isEmpty()) {
                gone.run();
                after.run();
            } else {
                viaPad((done, back) -> a.picker.askPinFor(p, () -> {
                    gone.run();
                    reopen(after);
                }, back), from);
            }
        });
        focus(no);
    }

    /**
     * A new profile: its name first, then its picture, then whether it is a child's. Back on the name page drops
     * the whole add and returns to `from`; Back on a later step goes one step back, keeping what was chosen.
     */
    void addProfile(final Runnable from) {
        addProfile(from, "");
    }

    private void addProfile(final Runnable from, String typed) {
        if (Profiles.kid(a) || !Profiles.canAdd(Profiles.all(a))) {
            if (!Profiles.kid(a)) a.notice("There are already " + Profiles.MAX + " profiles, the most there can be");
            from.run();
            return;
        }
        askName("Add profile", typed, null, "Next", from, name -> addPicture(name, from));
    }

    private void addPicture(final String name, final Runnable from) {
        picturePage("Picture for " + name, name, "", Profiles.freeColour(Profiles.all(a)), () -> addProfile(from, name),
                pic -> addKind(name, pic, from));
    }

    private void addKind(final String name, final String pic, final Runnable from) {
        start(() -> addPicture(name, from));
        title("Is " + name + " a child?");
        blurb("A child's profile shows only the apps chosen for it and children's titles, and the Kids lock PIN "
                + "(Settings, at the foot of the Control Center) is needed to leave it.");
        View grown = option(rows, "No, a grown-up's profile", false, Ui.GREEN, () -> made(name, pic, false, from));
        option(rows, "Yes, a child's profile", false, Ui.GREEN, () -> made(name, pic, true, from));
        focus(grown);
    }

    private void made(String name, String pic, boolean child, Runnable from) {
        if (Profiles.add(a, name, pic, child) != null) a.notice(name + " added");
        else a.notice(name + " was not added: the name is taken, or there are " + Profiles.MAX + " profiles");
        from.run();
    }

    /**
     * The pictures a profile can have: the photos, then coloured initials. The current one is ticked and
     * selected; with none (a new profile) `suggest` is selected.
     */
    private void picturePage(String heading, String name, String current, String suggest, Runnable from,
                             final java.util.function.Consumer<String> pick) {
        start(from);
        title(heading);
        final LinearLayout body = scrollBody();
        List<String> choices = new java.util.ArrayList<>(java.util.Arrays.asList(Profiles.choices()));
        for (int i = 0; i < Profiles.COLOURS.length; i++) choices.add("c" + i);
        View f = null;
        for (final String pic : choices) {
            View face = Profiles.face(a, new String[]{"", name, "0", pic}, 13);
            face.setLayoutParams(new LinearLayout.LayoutParams(px(28), px(28)));
            View o = iconOption(body, face, Profiles.pictureName(pic), pic.equals(current), Ui.GREEN, () -> pick.accept(pic));
            if (f == null || pic.equals(suggest)) f = o;
        }
        focus(f);
    }

    /** The on/off extras of one group, as rows in its card. Each switches in place. */
    private void switches(LinearLayout card, final SharedPreferences p, String group) {
        for (final String[] x : Extras.ALL) {
            if (!group.equals(x[4])) continue;
            if (x[0].equals("x_tick")) {
                // Navigation sound: a list to choose from (and Off), not a switch.
                setting(card, x[1], "The quiet sound as the selector moves",
                        Extras.on(p, x[0]) ? NavSound.STYLES[NavSound.style(p)] : "Off", row -> navSoundPage());
                continue;
            }
            setting(card, x[1], x[2], Extras.on(p, x[0]), row -> {
                p.edit().putBoolean(x[0], !Extras.on(p, x[0])).apply();
                row.on(Extras.on(p, x[0]));
                if (x[0].equals("x_family")) Charts.rebuild(p);
            });
        }
    }

    /** The sheet's two widths: the Control Center's, and a broader one for pages of settings with descriptions. */
    private static final int WIDE_DP = 560;
    private android.animation.ValueAnimator widening;

    /** Glides the sheet to its broad or its usual width. */
    private void wide(boolean broad) {
        if (panel == null) return;
        final int to = px(broad ? WIDE_DP : WIDTH_DP) + px(OVERHANG_DP);
        if (to == width && widening == null) return;
        if (widening != null) widening.cancel();
        final View p = panel;
        widening = android.animation.ValueAnimator.ofInt(p.getLayoutParams().width, to).setDuration(Ui.SLIDE_IN_MS);
        widening.setInterpolator(Ui.ease());
        widening.addUpdateListener(an -> {
            if (panel != p) return;
            p.getLayoutParams().width = (Integer) an.getAnimatedValue();
            p.requestLayout();
            Frost.refresh(p);
        });
        widening.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator an) {
                if (widening == an) widening = null;
                if (panel == p) p.post(() -> Frost.refresh(p));
            }
        });
        width = to;
        widening.start();
    }

    /** True once the theme was changed on this visit: the home screen is rebuilt in the new colour on closing. */
    private boolean themeChanged;

    /** A group in a settings list: a quiet heading, then one sheet of glass that holds the group's rows. */
    private LinearLayout card(LinearLayout body, String heading) {
        TextView h = text(heading, 11, 0xC7FFFFFF);
        h.setLetterSpacing(0.14f);
        h.setPadding(px(14), px(body.getChildCount() == 0 ? 4 : 20), 0, px(8));
        body.addView(h);
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(px(3), px(3), px(3), px(3));
        // One even, quiet surface for every group, whatever the picture behind: text on it always reads the same.
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(px(16));
        g.setColor(0x47000000);
        g.setStroke(Math.max(1, px(0.5f)), 0x2EFFFFFF);
        c.setBackground(g);
        body.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    /** What a settings row can be told after it is pressed: its switch position, or its value text. */
    private static final class Row extends LinearLayout {
        Toggle toggle;
        TextView value;

        Row(android.content.Context c) {
            super(c);
        }

        void on(boolean on) {
            if (toggle != null) toggle.set(on, true);
        }

        void value(String s) {
            if (value != null) value.setText(s);
        }
    }

    /** A switch drawn as a capsule with a knob: green and to the right when on. */
    private static final class Toggle extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float at;                 // 0 off, 1 on

        Toggle(android.content.Context c) {
            super(c);
        }

        void set(boolean on, boolean animate) {
            if (!animate) {
                at = on ? 1f : 0f;
                invalidate();
                return;
            }
            android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(at, on ? 1f : 0f).setDuration(180);
            an.addUpdateListener(v -> {
                at = (Float) v.getAnimatedValue();
                invalidate();
            });
            an.start();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        private final android.graphics.RectF rectF = new android.graphics.RectF();

        private android.graphics.RectF rect(float w, float h) {
            rectF.set(0, 0, w, h);
            return rectF;
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f, pad = h * 0.1f;
            int green = Ui.GREEN;
            boolean lit = false;               // on a selected row the glass is white: an off switch is drawn dark
            for (int st : getDrawableState()) if (st == android.R.attr.state_focused) lit = true;
            if (lit && at < 1f) {
                paint.setColor(0x40000000);
                c.drawRoundRect(rect(w, h), r, r, paint);
                paint.setColor(0xFF8A8A92);
                c.drawCircle(r + (w - 2 * r) * at, r, r - pad, paint);
                if (at > 0f) { paint.setColor((int) (0xFF * at) << 24 | (green & 0xFFFFFF)); c.drawRoundRect(rect(w, h), r, r, paint);
                    paint.setColor(0xFFFFFFFF); c.drawCircle(r + (w - 2 * r) * at, r, r - pad, paint); }
                return;
            }
            int rr = (int) (0xFF * (1 - at) + (green >> 16 & 0xff) * at), gg = (int) (0xFF * (1 - at) + (green >> 8 & 0xff) * at),
                    bb = (int) (0xFF * (1 - at) + (green & 0xff) * at), alpha = (int) (0x38 + (0xFF - 0x38) * at);
            paint.setColor(alpha << 24 | rr << 16 | gg << 8 | bb);
            c.drawRoundRect(rect(w, h), r, r, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(r + (w - 2 * r) * at, r, r - pad, paint);
        }
    }

    /**
     * One row in a settings card: its name, a line or two saying what it does, and at the right either a switch
     * (`state` true or false), a value with a chevron (`state` a String), or just a chevron (null). Rows are
     * separated by a hairline; the focused row lights up as glass.
     */
    private View setting(LinearLayout card, String name, String what, Object state, final java.util.function.Consumer<Row> pick) {
        if (card.getChildCount() > 0) {
            View line = new View(a);
            line.setBackgroundColor(0x1FFFFFFF);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, Math.max(1, px(0.5f)));
            ll.setMarginStart(px(13));
            ll.setMarginEnd(px(13));
            card.addView(line, ll);
        }
        final Row r = new Row(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setPadding(px(14), px(10), px(13), px(11));
        r.setMinimumHeight(px(50));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 15, 0xFFFFFFFF);
        n.setShadowLayer(0f, 0f, 0f, 0);       // on an even dark card text needs no shadow, and shadows slow scrolling
        words.addView(n);
        if (what != null && !what.isEmpty()) {
            TextView w = text(what, 12, 0xC7FFFFFF);
            w.setShadowLayer(0f, 0f, 0f, 0);
            w.setLineSpacing(0f, 1.15f);
            w.setMaxLines(2);
            w.setEllipsize(TextUtils.TruncateAt.END);
            w.setPadding(0, px(2), 0, 0);
            words.addView(w);
        }
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, -2, 1f);
        wl.setMarginEnd(px(12));
        r.addView(words, wl);
        if (state instanceof Boolean) {
            r.toggle = new Toggle(a);
            r.toggle.setDuplicateParentStateEnabled(true);   // knows when its row is selected (white)
            r.toggle.set((Boolean) state, false);
            r.addView(r.toggle, new LinearLayout.LayoutParams(px(38), px(22)));
        } else {
            if (state != null) {
                r.value = text((String) state, 13, 0xD9FFFFFF);
                r.value.setShadowLayer(0f, 0f, 0f, 0);
                r.addView(r.value);
            }
            TextView go = text("\u203A", 17, 0x99FFFFFF);
            go.setPadding(px(7), 0, 0, px(2));
            r.addView(go);
        }
        r.setOnFocusChangeListener((v, f) -> {
            r.setBackground(f ? Frost.glass(r, px(13), true, Ui.FOCUS) : null);
            r.animate().scaleX(f ? 1.01f : 1f).scaleY(f ? 1.01f : 1f).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
        });
        r.setOnClickListener(v -> {
            pick.accept(r);
            if (r.isFocused() && r.getParent() != null) r.setBackground(Frost.glass(r, px(13), true, Ui.FOCUS));   // a new theme colour shows at once
        });
        r.setOnKeyListener(listKeys);
        card.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    /** Asks before switching Lite mode on: it clears saved data and closes background apps. */
    private void litePage() {
        start(this::mainPage);
        title("Turn on Lite mode?");
        blurb("For the smoothest, lightest home screen: just the clock and your apps on a plain dark background.\n\n"
                + "Turning it on will:\n"
                + "\u2022  remove the wallpaper, glass effects, weather, and the Encore and Prelude pages\n"
                + "\u2022  delete the saved headlines, charts, logos and posters\n"
                + "\u2022  close apps idling in the background to free memory (they reopen normally; the app on the Resume button is kept)\n"
                + "\u2022  stop all background downloading\n\n"
                + "Your watchlist, likes, dock and settings are kept. Turning Lite mode off brings everything back, "
                + "and the deleted data downloads again over the next minute or so.");
        View yes = option(rows, "Turn on Lite mode", false, Ui.GREEN, () -> {
            dismissNow();
            a.setLite(true);
        });
        option(rows, "Cancel", false, Ui.GREEN, this::mainPage);
        focus(yes);
    }

    /**
     * The quick menu for one app (hold OK on it): open it, move it, send it to More apps, stop it, clear what it
     * has saved, or see the system's page for it. Stopping and clearing use the stick's own debugging service
     * when it is on; otherwise they fall back to what an ordinary app may do.
     */
    /** A TV channel's tile: open it, move it, or take it off the home screen. Nothing about apps applies. */
    private void channelMenu(final String id) {
        start(this::close);
        int at = a.adapter.positionOf(id);
        final String name = at >= 0 ? a.adapter.labelAt(at) : "Channel";
        title(name);
        View first = option(rows, "Watch", false, Ui.GREEN, () -> {
            dismissNow();
            HomeChannels.open(a, id);
        });
        option(rows, "Move on the home screen", false, Ui.GREEN, () -> {
            dismissNow();
            a.grid.postDelayed(() -> a.startEditFor(id), 380);
        });
        option(rows, "Remove from Home Screen", false, Ui.GREEN, () -> {
            dismissNow();
            HomeChannels.remove(a, id);
            a.adapter.reload();
            a.notice(name + " removed from the home screen");
        });
        focus(first);
    }

    void appMenu(final String pkg) {
        if (HomeChannels.is(pkg)) {
            channelMenu(pkg);
            return;
        }
        start(this::close);
        final android.content.pm.PackageManager pm = a.getPackageManager();
        String found = pkg;
        boolean system = true;
        try {
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            found = String.valueOf(pm.getApplicationLabel(ai));
            system = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Exception ignored) {
        }
        final String name = found;
        title(name);
        View first = option(rows, "Open", false, Ui.GREEN, () -> {
            dismissNow();
            a.adapter.launchPackage(pkg);
        });
        option(rows, "Move on the home screen", false, Ui.GREEN, () -> {
            dismissNow();
            a.grid.postDelayed(() -> a.startEditFor(pkg), 380);
        });
        option(rows, "Send to More apps", false, Ui.GREEN, () -> {
            dismissNow();
            a.adapter.sendToUtilities(pkg);
            a.notice(name + " moved to More apps");
        });
        if (!pkg.equals(a.getPackageName())) {
            // This stick refuses debugging connections from itself, so the launcher works without them: it closes
            // the app the way any app may, and for a full stop or a reset it opens the system's own page.
            final boolean own = !LocalAdb.refused();
            option(rows, own ? "Stop it completely"
                    : "Close it in the background", false, Ui.GREEN, () -> {
                dismissNow();
                a.runShell("am force-stop " + pkg, name + " stopped", () -> {
                    ((android.app.ActivityManager) a.getSystemService(android.content.Context.ACTIVITY_SERVICE)).killBackgroundProcesses(pkg);
                    a.notice(name + " closed in the background");
                });
            });
            if (own) option(rows, "Clear saved data\u2026", false, Ui.GREEN, () -> clearPage(pkg, name));
            if (!system) {
                option(rows, "Uninstall\u2026", false, Ui.GREEN, () -> {
                    dismissNow();
                    try {
                        a.startActivity(new android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:" + pkg)));
                    } catch (Exception e) {
                        a.notice("Can't open the uninstall page");
                    }
                });
            }
        }
        option(rows, !LocalAdb.refused() ? "App info"
                : "Force stop or clear data\u2026", false, Ui.GREEN, () -> {
            dismissNow();
            a.openAppInfo(pkg);
        });
        focus(first);
    }

    /** Why the Home button is fast or slow, and the one command that makes it fast again after a restart. */
    void homePage() {
        start(this::extrasPage);
        title("The Home button");
        String address = LocalAdb.wifiAddress(a);
        if (address == null) address = "the stick's address";
        blurb("Everything on this home screen works by itself. One thing does not survive a restart of the stick: the "
                + "small helper that makes the Home button open this screen at once. Without it, Home shows Amazon's "
                + "screen for about 5 seconds first. Fire OS on this stick does not let an app start the helper itself.\n\n"
                + (!HomeWatchService.homeKnown(a) ? "Press Home once and this page will say whether the helper is running.\n\n"
                : HomeWatchService.homeFast(a) ? "Right now the helper is running: Home is instant.\n\n"
                : "Right now the helper is not running.\n\n")
                + "To start it after a restart (a power cut, an update), run one command from any phone or computer on the "
                + "same Wi-Fi with an ADB app (on Android phones: Bugjaeger or Remote ADB Shell):\n\n"
                + "    connect to  " + address + ":5555\n"
                + "    run         sh /data/local/tmp/fast-home.sh\n\n"
                + "Leaving the stick plugged into a wall adapter, not the TV's USB port, keeps restarts rare.");
        focus(option(rows, "Done", false, Ui.GREEN, this::extrasPage));
    }

    /** The VPN services this screen knows: open the one that is installed, or go and get one. */
    private void vpnPage() {
        start(this::mainPage);
        title("VPN");
        blurb((Vpn.on(a) ? "A VPN is connected right now." : "No VPN is connected right now.")
                + "\n\nOn a Fire TV a VPN runs inside its provider's own app: you sign in there once and switch it on there. "
                + "This opens the app. If it is not on the stick yet, it opens the app's page in Amazon's Appstore, where you install it.");
        View first = null;
        for (final String[] app : Vpn.APPS) {
            final android.content.Intent open = Vpn.launch(a, app);
            View o = option(rows, open != null ? "Open " + app[0] : "Get " + app[0] + " from the Appstore", false, Ui.GREEN, () -> {
                dismissNow();
                a.open(open != null ? open : Vpn.store(app));
            });
            if (first == null) first = o;
        }
        option(rows, "Done", false, Ui.GREEN, this::mainPage);
        focus(first);
    }

    /** Asks before clearing an app's saved data: it cannot be undone. */
    private void clearPage(final String pkg, final String name) {
        start(() -> appMenu(pkg));
        title("Clear " + name + "'s saved data?");
        blurb("This erases everything " + name + " has saved on this stick: you will be signed out of it, and its settings and "
                + "downloads are removed. The app itself stays installed. This cannot be undone.");
        View no = option(rows, "Cancel", false, Ui.GREEN, () -> appMenu(pkg));
        option(rows, "Clear saved data", false, Ui.GREEN, () -> {
            dismissNow();
            a.runShell("pm clear " + pkg, name + "'s saved data cleared", () -> {
                a.notice("Opening the system's page: choose Clear data there");
                a.openAppInfo(pkg);
            });
        });
        focus(no);
    }

    private void sleepPage() {
        final int[] mins = {0, 15, 30, 60, 90};
        int left = SleepTimer.minutesLeft(), sel = 0;
        for (int i = 1; i < mins.length; i++) if (left > 0 && Math.abs(mins[i] - left) <= 1) sel = i;
        if (left > 0 && sel == 0) sel = -1;
        options("Sleep timer", "Pauses whatever is playing and puts the stick to sleep.", Ui.SLEEP,
                new String[]{"Off", "15 minutes", "30 minutes", "1 hour", "1 hour 30 minutes", "Sleep now"}, sel, i -> {
                    if (i == 5) {
                        dismissNow();
                        SleepTimer.now(a);
                    } else {
                        SleepTimer.set(a, mins[i]);
                        sleepPage();
                    }
                });
    }

    private void nightPage() {
        int h = a.prefs().getInt("night_hour", 0), sel = 0;
        for (int i = 0; i < MainActivity.NIGHT_HOURS.length; i++) if (MainActivity.NIGHT_HOURS[i] == h) sel = i;
        options("Night dim", "A warmer, darker veil over this home screen. Scheduled times run until 6 AM. Other apps are not affected.",
                Ui.NIGHT, new String[]{"Off", "On now", "From 8 PM", "From 9 PM", "From 10 PM", "From 11 PM"}, sel, i -> {
                    a.prefs().edit().putInt("night_hour", MainActivity.NIGHT_HOURS[i]).apply();
                    a.updateNightVeil();
                    nightPage();
                });
    }

    private void quietPage() {
        boolean on = a.prefs().getBoolean("quiet_mode", true);
        int secs = a.prefs().getInt("quiet_seconds", 25), sel = 0;
        for (int i = 0; i < MainActivity.QUIET_SECONDS.length; i++) if (on && MainActivity.QUIET_SECONDS[i] == secs) sel = i + 1;
        options("Quiet", "After the pause you choose with no key press, the apps fade away and only the clock and wallpaper remain. Any key brings everything back.",
                Ui.QUIET, new String[]{"Off", "After 15 seconds", "After 25 seconds", "After 1 minute"}, sel, i -> {
                    SharedPreferences.Editor e = a.prefs().edit().putBoolean("quiet_mode", i != 0);
                    if (i != 0) e.putInt("quiet_seconds", MainActivity.QUIET_SECONDS[i - 1]);
                    e.apply();
                    a.armQuiet();
                    quietPage();
                });
    }

    /** Navigation sound: Off or one of the sounds. OK picks it and plays it; the list stays so others can be tried. */
    private void navSoundPage() {
        final SharedPreferences p = a.prefs();
        start(this::extrasPage);
        title("Navigation sound");
        blurb("Plays softly as the selector moves, under Fire TV's own click. OK plays a sound and keeps it.");
        int sel = Extras.on(p, "x_tick") ? NavSound.style(p) + 1 : 0;
        View f = null;
        for (int i = 0; i <= NavSound.STYLES.length; i++) {
            final int index = i;
            View o = option(rows, i == 0 ? "Off" : NavSound.STYLES[i - 1], i == sel, Ui.CYAN, () -> {
                if (index == 0) p.edit().putBoolean("x_tick", false).apply();
                else {
                    p.edit().putBoolean("x_tick", true).putInt("tick_style", index - 1).apply();
                    NavSound.play(index - 1, 1f);
                }
                navSoundPage();
            });
            if (i == sel || f == null) f = o;
        }
        focus(f);
    }

    private void options(String title, String blurb, int color, String[] labels, int selected, java.util.function.IntConsumer pick) {
        start(this::mainPage);
        title(title);
        blurb(blurb);
        View f = null;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            View o = option(rows, labels[i], i == selected, color, () -> pick.accept(index));
            if (i == selected || f == null) f = o;
        }
        focus(f);
    }

    // =============================== wallpaper picker ===============================

    /**
     * Folders across the top, then the folder's photos. Moving over a photo shows it on the screen straight away,
     * and the sheet turns clear so the preview is not hidden behind tint. OK keeps the photo; leaving without
     * choosing puts the saved wallpaper back.
     */
    /** The wallpapers made small for the picker, kept for the run. */
    private static final android.graphics.Bitmap[] thumbs = new android.graphics.Bitmap[MainActivity.WALLPAPERS.length];

    void wallpaperPage(int asked) {
        final int folder = Math.max(0, Math.min(MainActivity.FOLDER_ITEMS.length - 1, asked));   // a saved value from an older layout
        start(() -> {
            Frost.setSheetClear(false);
            a.endWallpaperPreview();
            mainPage();
        });
        Frost.setSheetClear(true);
        a.prefs().edit().putInt("wallpaper_folder", folder).apply();
        title("Wallpaper");
        blurb("Move over a photo to preview it. OK keeps it.");
        final int mode = a.prefs().getInt("wallpaper_mode", MainActivity.WALLPAPER_ROTATE);

        LinearLayout chips = row(rows, 0);
        View current = null;
        for (int i = 0; i < MainActivity.FOLDERS.length; i++) {
            final int index = i;
            View c = chip(chips, MainActivity.FOLDERS[i], i == folder, () -> wallpaperPage(index));
            if (i == folder) current = c;
        }

        boolean rotating = mode == MainActivity.WALLPAPER_ROTATE;
        option(rows, "Rotate " + (folder == 0 ? "all photos" : "this folder") + " every 15 minutes", rotating, Ui.WALLPAPER, () -> {
            a.prefs().edit().putInt("wallpaper_mode", MainActivity.WALLPAPER_ROTATE).apply();
            a.endWallpaperPreview();
            wallpaperPage(folder);
        });
        option(rows, "Plain dark", mode == MainActivity.WALLPAPER_DARK, Ui.WALLPAPER, () -> {
            a.prefs().edit().putInt("wallpaper_mode", MainActivity.WALLPAPER_DARK).apply();
            a.endWallpaperPreview();
            wallpaperPage(folder);
        });

        ScrollView scroll = Kit.glidingList(a);      // moves to the selected row in one glide (Kit.Glide)
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(px(8), px(8), 0, px(8));
        scroll.addView(grid);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0, 1f);
        sl.topMargin = px(8);
        rows.addView(scroll, sl);

        final int gen = pageGen;
        int[] items = MainActivity.FOLDER_ITEMS[folder];
        LinearLayout r = null;
        View picked = null;
        for (int k = 0; k < items.length; k++) {
            if (k % 3 == 0) {
                if (r != null) pad(r, 3);
                r = row(grid, k == 0 ? 0 : 9);
            }
            final int index = items[k];
            // Each photo is made small once per run (about 130 KB each), not on every press on this page.
            // Not yet decoded: a dark placeholder now, the photo when a background thread has made it.
            Drawable thumb = thumbs[index] != null
                    ? new android.graphics.drawable.BitmapDrawable(a.getResources(), thumbs[index])
                    : new android.graphics.drawable.ColorDrawable(0xFF1C1C1E);
            View t = card(r, thumb, true, 0, mode == index, 56, "OK keeps this photo.", () -> a.previewWallpaper(index), () -> {
                a.prefs().edit().putInt("wallpaper_mode", index).apply();
                a.endWallpaperPreview();
                wallpaperPage(folder);
            });
            if (mode == index) picked = t;
            if (thumbs[index] == null) {
                final ImageView art = (ImageView) ((FrameLayout) t).getChildAt(0);
                Ui.work(() -> {
                    if (thumbs[index] == null) {
                        android.graphics.BitmapFactory.Options small = new android.graphics.BitmapFactory.Options();
                        small.inSampleSize = 8;
                        small.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
                        thumbs[index] = android.graphics.BitmapFactory.decodeResource(a.getResources(),
                                MainActivity.WALLPAPERS[index], small);
                    }
                    final android.graphics.Bitmap b = thumbs[index];
                    if (b == null) return;
                    a.runOnUiThread(() -> {
                        if (panel == null || pageGen != gen) return;       // the page was left meanwhile
                        art.setImageDrawable(new android.graphics.drawable.BitmapDrawable(a.getResources(), b));
                        art.setAlpha(0f);
                        art.animate().alpha(1f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
                    });
                });
            }
        }
        if (r != null) pad(r, 3);
        helpLine(1);
        focus(picked != null ? picked : current);
    }

    // =============================== utilities ===============================

    private void utilitiesPage() {
        start(this::mainPage);
        title("More apps");
        blurb("OK opens an app. Hold OK moves it to the home screen.");
        LinearLayout body = scrollBody();          // as many apps as you like: the list scrolls
        LinearLayout r = null;
        View first = null;
        int n = 0;
        for (AppAdapter.Entry e : a.adapter.utilities()) {
            if (n % 3 == 0) {
                if (r != null) pad(r, 3);
                r = row(body, 12);
            }
            n++;
            View t = appCard(r, e, "OK opens " + e.label + ". Hold OK: move it to the home screen.", () -> {
                dismissNow();
                a.adapter.launch(e);
            });
            t.setOnLongClickListener(v -> {
                a.adapter.sendToHome(e.pkg);
                if (a.adapter.utilities().isEmpty()) {
                    // That was the last one: nothing is left here to select, so back to the Control Center.
                    up();
                    a.notice(e.label + " is now on the home screen, at the end of the apps");
                    return true;
                }
                utilitiesPage();                     // the list is one shorter; focus keeps its place
                say(e.label + " is now on the home screen, at the end of the apps.");
                return true;
            });
            if (first == null) first = t;
        }
        if (r != null) pad(r, 3);
        if (n == 0) {
            TextView none = text("Nothing here yet. Hold OK on an app and choose Send to More apps.", 12, 0xB3FFFFFF);
            none.setPadding(px(2), px(10), 0, 0);
            body.addView(none);
        }
        helpLine(1);
        focus(first);
    }

    /**
     * An app as it looks on the home screen: its full banner (or its icon on its own colour) as a rounded
     * tile, with the name underneath. Focus lights the tile's rim and lifts it.
     */
    private View appCard(LinearLayout parent, final AppAdapter.Entry e, String helpText, Runnable press) {
        final LinearLayout tile = new LinearLayout(a);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setPadding(px(4), px(4), px(4), px(6));
        final ImageView art = new ImageView(a);
        boolean banner = e.square != null && e.wide;
        art.setImageDrawable(e.square != null ? e.square : e.icon);
        art.setScaleType(banner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        if (!banner) {
            int inset = px(e.square != null ? 6 : 12);
            art.setPadding(inset, inset, inset, inset);
        }
        final android.graphics.drawable.GradientDrawable plate = new android.graphics.drawable.GradientDrawable();
        plate.setColor(banner ? 0xFF1C1C1E : e.backing);
        plate.setCornerRadius(Ui.TILE * d);
        art.setBackground(plate);
        Kit.clip(art, Ui.TILE * d);
        tile.addView(art, new LinearLayout.LayoutParams(-1, px(64)));
        TextView name = text(e.label, 11, 0xF2FFFFFF);
        name.setPadding(0, px(8), 0, 0);              // room between the tile and its name
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
        tile.setOnFocusChangeListener((v, f) -> {
            plate.setStroke(f ? px(2) : 0, 0xF2FFFFFF);          // a plain white rim when selected, nothing tinted
            art.setForeground(null);
            tile.animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f).setDuration(Ui.FOCUS_MS).start();
            name.setTextColor(f ? 0xFFFFFFFF : 0xCCFFFFFF);
            if (f) say(helpText);
        });
        tile.setOnClickListener(v -> press.run());
        tile.setOnKeyListener(keys);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginEnd(px(10));
        parent.addView(tile, lp);
        return tile;
    }

    // =============================== settings: one page, in sections ===============================

    /**
     * Everything adjustable about the Today page, grouped under headings: the weather place, which countries'
     * news to show, which topics, and which outlet to use for each. `from` is where Back returns.
     */
    void settingsPage(Runnable from) {
        settingsPage(from, null);
    }

    /**
     * Customize: four groups, each row saying how it is set now and opening its own short page. `on` names the group
     * to stand on first (the one the viewer came from: News from the Daily Brief, Watch Next from Watch Next).
     */
    void settingsPage(final Runnable from, String on) {
        start(from);
        title("Customize");
        LinearLayout body = scrollBody();
        SharedPreferences p = a.prefs();
        int countries = 0, topics = 0, wnCountries = 0, services = 0;
        for (int c = 0; c < Today.COUNTRIES.length; c++) if (Today.countryOn(p, c)) countries++;
        for (int t = 0; t < Today.TOPICS.length; t++) if (p.getBoolean("topic_" + Today.TOPIC_IDS[t], true)) topics++;
        java.util.Set<String> counted = new java.util.HashSet<>();      // a service offered in two countries counts once
        for (int c = 0; c < Charts.COUNTRIES.length; c++) {
            if (!Charts.countryOn(p, c)) continue;
            wnCountries++;
            for (String[] sv : Charts.SERVICES[c])
                if (!Charts.CINEMA.equals(sv[1]) && Charts.serviceOn(p, sv) && counted.add(Charts.serviceKey(sv))) services++;
        }
        String sep = "   \u00B7   ";
        View[] rowsOf = {
                option(body, "Weather" + sep + a.weather.place() + (Weather.isAutomatic(a) ? " (automatic)" : ""), false, Ui.CYAN,
                        () -> locationPage(() -> settingsPage(from, "Weather"), null)),
                option(body, "Markets" + sep + (p.getBoolean("topic_markets", true) ? Markets.symbols(p).size() + " on Prelude" : "Off"), false, Ui.CYAN,
                        () -> marketsGroup(from)),
                option(body, "News" + sep + countries + (countries == 1 ? " country" : " countries") + sep + topics + " topics", false, Ui.CYAN,
                        () -> newsGroup(from)),
                option(body, "Encore" + sep + wnCountries + (wnCountries == 1 ? " country" : " countries") + sep + services + " services"
                        + (Library.hidesWatched(p) ? sep + "watched hidden" : ""), false, Ui.CYAN, () -> watchGroup(from))};
        String[] names = {"Weather", "Markets", "News", "Encore"};
        View first = rowsOf[0];
        for (int i = 0; i < names.length; i++) if (names[i].equals(on)) first = rowsOf[i];
        focus(first);
    }

    /** Customize > Markets: whether the row shows, and what is in it. */
    private void marketsGroup(final Runnable from) {
        start(() -> settingsPage(from, "Markets"));
        title("Markets");
        LinearLayout body = scrollBody();
        final SharedPreferences p = a.prefs();
        final View[] show = new View[1];
        show[0] = option(body, "Show Markets on Prelude", p.getBoolean("topic_markets", true), Ui.GREEN, () -> {
            boolean now = !p.getBoolean("topic_markets", true);
            p.edit().putBoolean("topic_markets", now).apply();
            ((TextView) show[0].getTag()).setText(now ? "\u2713" : "");
        });
        option(body, "Add to Markets\u2026   \u00B7   stocks, indices, crypto, currencies, gold", false, Ui.GREEN, () -> marketsPage(() -> marketsGroup(from)));
        focus(show[0]);
    }

    /** Customize > News: the Daily Brief's countries, keywords, topics, the papers and the outlets. */
    private void newsGroup(final Runnable from) {
        start(() -> settingsPage(from, "News"));
        title("News");
        LinearLayout body = scrollBody();
        SharedPreferences p = a.prefs();
        View first = null;
        label(body, "COUNTRIES");
        for (int c = 0; c < Today.COUNTRIES.length; c++) {
            final int ci = c;
            final String key = "country_" + Today.COUNTRY_IDS[c];
            View o = option(body, Today.COUNTRIES[c], Today.countryOn(p, c), Ui.GREEN, () -> {
                p.edit().putBoolean(key, !Today.countryOn(p, ci)).apply();
                newsGroup(from);
            });
            if (first == null) first = o;
        }

        // The viewer's own subjects: each becomes a button on the Daily Brief listing every headline about it.
        label(body, "MY KEYWORDS");
        final List<String> words = Today.keywords(p);
        for (final String w : words) {
            option(body, w, true, Ui.GREEN, () -> {            // OK removes it
                List<String> left = new java.util.ArrayList<>(words);
                left.remove(w);
                p.edit().putString("news_keywords", TextUtils.join(",", left)).apply();
                newsGroup(from);
            });
        }
        option(body, "Add a keyword\u2026", false, Ui.GREEN, () -> askText("Add a keyword",
                "A name or subject (AI, Tesla, cricket)", () -> newsGroup(from), q -> {
                    List<String> more = new java.util.ArrayList<>(words);
                    if (!more.contains(q)) more.add(q.replace(",", " "));
                    p.edit().putString("news_keywords", TextUtils.join(",", more)).apply();
                    newsGroup(from);
                }));

        label(body, "TOPICS");
        for (int t = 0; t < Today.TOPICS.length; t++) {
            final String key = "topic_" + Today.TOPIC_IDS[t];
            option(body, Today.TOPICS[t], p.getBoolean(key, true), Ui.GREEN, () -> {
                p.edit().putBoolean(key, !p.getBoolean(key, true)).apply();
                newsGroup(from);
            });
        }
        final View[] papers = new View[1];
        papers[0] = option(body, "The papers (NYT, WSJ, FT)", p.getBoolean("topic_papers", true), Ui.GREEN, () -> {
            boolean now = !p.getBoolean("topic_papers", true);
            p.edit().putBoolean("topic_papers", now).apply();
            ((TextView) papers[0].getTag()).setText(now ? "\u2713" : "");
        });

        // One row per country and topic that has a choice of outlets, showing the current outlet's logo.
        for (int c = 0; c < Today.COUNTRIES.length; c++) {
            if (!Today.countryOn(p, c)) continue;
            boolean headed = false;
            for (int t = 0; t < Today.TOPICS.length; t++) {
                final String[][] choices = Today.SOURCES[c][t];
                if (choices.length < 2 || !p.getBoolean("topic_" + Today.TOPIC_IDS[t], true)) continue;
                if (!headed) {
                    label(body, "SOURCES \u00B7 " + Today.COUNTRIES[c].toUpperCase(java.util.Locale.US));
                    headed = true;
                }
                final int ci = c, ti = t;
                String[] src = Today.source(p, c, t);
                iconOption(body, Today.logoView(a, d, src[2], src[0], 22), Today.TOPICS[t] + ":  " + src[0], false, Ui.GREEN,
                        () -> sourcePage(from, ci, ti));
            }
        }
        focus(first);
    }

    /** Customize > Watch Next: hide watched, its countries, the viewer's services, the smart picks and genres. */
    private void watchGroup(final Runnable from) {
        start(() -> settingsPage(from, "Encore"));
        title("Encore");
        LinearLayout body = scrollBody();
        final SharedPreferences p = a.prefs();
        final View[] hide = new View[1];
        hide[0] = option(body, "Hide what I've watched", Library.hidesWatched(p), Ui.GREEN, () -> {
            boolean now = !Library.hidesWatched(p);
            p.edit().putBoolean("hide_watched", now).apply();
            ((TextView) hide[0].getTag()).setText(now ? "\u2713" : "");
        });
        label(body, "COUNTRIES");
        for (int c = 0; c < Charts.COUNTRIES.length; c++) {
            final int ci = c;
            final String key = "chart_country_" + Charts.COUNTRY_IDS[c];
            option(body, Charts.COUNTRIES[c], Charts.countryOn(p, c), Ui.GREEN, () -> {
                p.edit().putBoolean(key, !Charts.countryOn(p, ci)).apply();
                watchGroup(from);
            });
        }
        // Every service offered in the countries switched on, each listed once.
        List<String> seen = new java.util.ArrayList<>();
        boolean svcHeaded = false;
        for (int c = 0; c < Charts.COUNTRIES.length; c++) {
            if (!Charts.countryOn(p, c)) continue;
            for (final String[] s : Charts.SERVICES[c]) {
                final String key = Charts.serviceKey(s);
                if (Charts.CINEMA.equals(s[1]) || seen.contains(key)) continue;    // cinemas are a list of their own now
                seen.add(key);
                if (!svcHeaded) {
                    label(body, "MY SERVICES");
                    svcHeaded = true;
                }
                View logo = Today.logoView(a, d, s[2], s[2].isEmpty() ? "\u25B6" : s[0], 22);
                final View row = iconOption(body, logo, s[0], Charts.serviceOn(p, s), Ui.GREEN, null);
                row.setOnClickListener(v -> {            // ticks in place: nothing else on the page depends on it
                    p.edit().putBoolean(key, !Charts.serviceOn(p, s)).apply();
                    ((TextView) row.getTag()).setText(Charts.serviceOn(p, s) ? "\u2713" : "");
                });
            }
        }

        // Which lists the Watch Next page shows: the smart picks, then the plain genres. Ticked in place.
        for (String[] group : new String[][]{{"smart", "SMART PICKS"}, {"genre", "GENRES"}}) {
            label(body, group[1]);
            for (final String[] cat : Charts.CATS) {
                if (!group[0].equals(cat[2])) continue;
                final String key = "cat_" + cat[0];
                final View[] row = new View[1];
                String when = cat[6].isEmpty() ? "" : Charts.inSeason(cat) ? "   \u00B7   in season now" : "   \u00B7   seasonal, hidden for now";
                row[0] = option(body, cat[1] + (cat[3].isEmpty() ? "" : "   \u00B7   " + cat[3]) + when, Charts.catOn(p, cat), Ui.GREEN, () -> {
                    p.edit().putBoolean(key, !Charts.catOn(p, cat)).apply();
                    ((TextView) row[0].getTag()).setText(Charts.catOn(p, cat) ? "\u2713" : "");
                });
            }
        }

        focus(hide[0]);
    }

    /** The outlets available for one topic in one country, each with its logo. */
    private void sourcePage(Runnable from, int country, int topic) {
        start(() -> newsGroup(from));
        title(Today.TOPICS[topic]);
        blurb(Today.COUNTRIES[country] + ". Choose where these headlines come from.");
        SharedPreferences p = a.prefs();
        final String key = "src_" + Today.COUNTRY_IDS[country] + "_" + Today.TOPIC_IDS[topic];
        String[][] choices = Today.SOURCES[country][topic];
        int at = Math.min(p.getInt(key, 0), choices.length - 1);
        View f = null;
        for (int i = 0; i < choices.length; i++) {
            final int index = i;
            View o = iconOption(rows, Today.logoView(a, d, choices[i][2], choices[i][0], 24), choices[i][0], i == at, Ui.GREEN, () -> {
                p.edit().putInt(key, index).apply();
                sourcePage(from, country, topic);
            });
            if (i == at) f = o;
        }
        focus(f);
    }

    /** Automatic, or search for a city by name. `results` is null until a search has run. */
    /** A page with one text box. `done` gets what was typed when Next or Search is pressed on the keyboard. */
    void askText(String heading, String hint, Runnable from, final java.util.function.Consumer<String> done) {
        start(from);
        title(heading);
        final EditText box = new EditText(a);
        box.setHint(hint);
        box.setHintTextColor(0x99FFFFFF);
        box.setTextColor(0xFFFFFFFF);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        box.setSingleLine(true);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.setPadding(px(18), 0, px(16), 0);
        box.setBackground(Frost.glass(box, -1, false, Ui.CYAN));
        // Selected, the box turns white: its words turn dark so they stay readable.
        box.setOnFocusChangeListener((v, f) -> {
            box.setBackground(Frost.glass(box, -1, f, Ui.CYAN));
            box.setTextColor(f ? 0xFF16161C : 0xFFFFFFFF);
            box.setHintTextColor(f ? 0x8C16161C : 0x99FFFFFF);
        });
        box.setOnEditorActionListener((v, action, e) -> {
            String q = box.getText().toString().trim();
            if (!q.isEmpty()) {
                hideKeyboard(box);
                done.accept(q);
            }
            return true;
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, px(42));
        sl.topMargin = px(10);
        rows.addView(box, sl);
        // A long code is quicker from a phone: its words land in the box and go on as if Next was pressed.
        option(rows, "Type on phone", false, Ui.CYAN, () -> PhoneType.open(a, heading,
                new PhoneType.Box[]{new PhoneType.Box(box, hint, PhoneType.TEXT)}, null));
        blurb("Type, or hold the microphone button on the remote and say it. Press Next on the keyboard when done. "
                + "Or press Back, then Down to Type on phone.");
        focus(box);
        // The keyboard comes up by itself, so the remote's microphone button can dictate straight away
        // (Fire TV's keyboard takes speech while a text box is being edited).
        box.postDelayed(() -> {
            if (panel == null || !box.isAttachedToWindow()) return;
            box.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(box, 0);
        }, 450);
    }

    /**
     * A page for typing a profile's name: the box (holding `current`, the cursor after it), then `go` ("Save" or
     * "Next") and Cancel below it. Back closes the keyboard first, then leaves for `from` with nothing changed,
     * as Cancel does. A blank name is never kept: renaming (`current` not empty) then keeps the old name, adding
     * says to type one and stays. A name another profile has (other than `id`'s own) is refused the same way.
     */
    void askName(String heading, final String current, final String id, String go, final Runnable from,
                 final java.util.function.Consumer<String> done) {
        start(from);
        title(heading);
        final int gen = pageGen;
        final EditText box = new EditText(a);
        box.setHint("Their name");
        box.setHintTextColor(0x99FFFFFF);
        box.setTextColor(0xFFFFFFFF);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        // A person's name: the keyboard starts each word with a capital and goes on in small letters.
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.setSingleLine(true);
        // At most NAME_MAX characters as a person counts them: a flag or a joined emoji is one, and is never cut.
        box.setFilters(new android.text.InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            String kept = dest.subSequence(0, dstart).toString() + dest.subSequence(dend, dest.length());
            String typed = source.subSequence(start, end).toString();
            if (Profiles.graphemes(kept + typed) <= Profiles.NAME_MAX) return null;     // fits as typed
            int room = Profiles.NAME_MAX - Profiles.graphemes(kept);
            return room <= 0 ? "" : Profiles.firstGraphemes(typed, room);
        }});
        box.setImeOptions("Next".equals(go) ? android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
                : android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        box.setText(current);
        box.setSelection(box.length());               // typing goes on after the name, not before it
        box.setPadding(px(18), 0, px(16), 0);
        box.setBackground(Frost.glass(box, -1, false, Ui.CYAN));
        box.setOnFocusChangeListener((v, f) -> {
            box.setBackground(Frost.glass(box, -1, f, Ui.CYAN));
            box.setTextColor(f ? 0xFF16161C : 0xFFFFFFFF);
            box.setHintTextColor(f ? 0x8C16161C : 0x99FFFFFF);
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, px(42));
        sl.topMargin = px(10);
        rows.addView(box, sl);
        final TextView note = blurb("Type, or hold the microphone button on the remote and say it. Back puts the "
                + "keyboard away; then Down reaches " + go + " and Cancel.");
        final Runnable leave = () -> {
            hideKeyboard(box);
            leaving = true;                           // as Back does: this page is forgotten, not remembered
            try {
                from.run();
            } finally {
                leaving = false;
            }
        };
        final Runnable submit = () -> {
            if (pageGen != gen) return;               // the keyboard can report its button twice: once is enough
            String typed = box.getText().toString();
            String problem = Profiles.nameProblem(Profiles.all(a), typed, id);
            if (problem != null && Profiles.cleanName(typed).isEmpty() && !current.isEmpty()) {
                leave.run();                          // renaming to nothing: the old name stays
            } else if (problem != null) {
                note.setText(problem);                // stays on this page, the box still selected
                box.requestFocus();
            } else if (Profiles.cleanName(typed).equals(current)) {
                leave.run();                          // nothing changed
            } else {
                hideKeyboard(box);
                done.accept(Profiles.cleanName(typed));
            }
        };
        box.setOnEditorActionListener((v, action, e) -> {
            if (e == null || e.getAction() == KeyEvent.ACTION_DOWN) submit.run();
            return true;
        });
        // With the keyboard down the box takes Back itself, so it always leaves (and never waits on the keyboard).
        box.setOnKeyListener((v, key, e) -> {
            if (key != KeyEvent.KEYCODE_BACK) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) leave.run();
            return true;
        });
        option(rows, go, false, Ui.GREEN, submit);
        option(rows, "Cancel", false, Ui.GREEN, leave);
        option(rows, "Type on phone", false, Ui.GREEN, () -> PhoneType.open(a, heading,
                new PhoneType.Box[]{PhoneType.Box.of(box, "Their name")}, null));
        places.remove(pageKey());                     // always opens on the box, even after leaving from a button
        focus(box);
        // The keyboard comes up by itself, so the remote's microphone button can dictate straight away. Not when
        // the page has gone, or the selector has already been moved down to the buttons.
        box.postDelayed(() -> {
            if (panel == null || !box.isAttachedToWindow() || pageGen != gen) return;
            View f = rows.findFocus();
            if (f != null && f != box) return;
            box.requestFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(box, 0);
        }, 450);
    }

    /** Puts the on-screen keyboard away, so it does not stay up over the page that comes next. */
    private void hideKeyboard(View box) {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(box.getWindowToken(), 0);
    }

    private void locationPage(Runnable from, List<Weather.Place> results) {
        start(from);
        title("Weather place");
        blurb("Automatic uses the approximate city of your internet connection. Or search for a city.");
        View first = option(rows, "Automatic", Weather.isAutomatic(a), Ui.CYAN, () -> {
            Weather.useAutomatic(a);
            a.weather.refresh(true);
            from.run();
        });
        EditText search = new EditText(a);
        search.setHint("Search for a city, then press Next");
        search.setHintTextColor(0x99FFFFFF);
        search.setTextColor(0xFFFFFFFF);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setSingleLine(true);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(px(18), 0, px(16), 0);
        search.setBackground(Frost.glass(search, -1, false, Ui.CYAN));
        // Selected, the box turns white: its words turn dark so they stay readable.
        search.setOnFocusChangeListener((v, f) -> {
            search.setBackground(Frost.glass(search, -1, f, Ui.CYAN));
            search.setTextColor(f ? 0xFF16161C : 0xFFFFFFFF);
            search.setHintTextColor(f ? 0x8C16161C : 0x99FFFFFF);
        });
        search.setOnEditorActionListener((v, action, e) -> {
            final String q = search.getText().toString().trim();
            if (q.isEmpty()) return true;
            final int asked = pageGen;
            hideKeyboard(search);
            label(rows, "SEARCHING\u2026");                // the answer comes over the network: say so meanwhile
            Ui.work(() -> {
                List<Weather.Place> found;
                try {
                    found = Weather.search(q);
                } catch (Exception ex) {
                    found = new java.util.ArrayList<>();
                }
                final List<Weather.Place> f = found;
                a.runOnUiThread(() -> {
                    if (panel != null && pageGen == asked) locationPage(from, f);     // not over a page opened since
                });
            });
            return true;
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, px(42));
        sl.topMargin = px(7);
        rows.addView(search, sl);
        option(rows, "Type on phone", false, Ui.CYAN, () -> PhoneType.open(a, "Weather place",
                new PhoneType.Box[]{new PhoneType.Box(search, "City", PhoneType.TEXT)}, null));
        if (results != null) {
            label(rows, results.isEmpty() ? "NO PLACES FOUND" : "RESULTS");
            for (Weather.Place pl : results) {
                View o = option(rows, pl.full, false, Ui.CYAN, () -> {
                    Weather.usePlace(a, pl);
                    a.weather.refresh(true);
                    from.run();
                });
                if (first == null) first = o;
            }
        }
        focus(first);
    }

    /**
     * "Add to Markets": a search for any stock, fund or currency, then ready lists to switch on (indices, crypto,
     * currencies, commodities). Each row's tick changes in place. Opened from the Daily Brief and from Customize.
     */
    void marketsPage() {
        marketsPage(this::close);
    }

    void marketsPage(final Runnable from) {
        start(from);
        title("Add to Markets");
        blurb("Switch on what to follow in Prelude's markets row. Menu on a card there takes it off.");
        final SharedPreferences p = a.prefs();
        LinearLayout body = scrollBody();
        View first = option(body, "Search for a stock, fund or currency\u2026", false, Ui.GREEN, () -> askText("Search markets",
                "A company, fund, currency or symbol (Apple, NVDA, gold, euro)", () -> marketsPage(from), q -> {
                    blurb("Searching\u2026");
                    final int asked = pageGen;
                    Ui.work(() -> {
                        final List<String[]> found = Markets.search(q);
                        a.runOnUiThread(() -> {
                            if (panel != null && pageGen == asked) stockResults(q, found, from);
                        });
                    });
                }));
        // The viewer's own picks (found by search) first: OK takes one off.
        boolean ownHeading = false;
        for (final String sym : Markets.symbols(p)) {
            if (Markets.readyName(sym) != null) continue;
            if (!ownHeading) {
                label(body, "YOUR STOCKS");
                ownHeading = true;
            }
            Markets.Quote q = Markets.get(sym);
            final View[] r = new View[1];
            r[0] = option(body, (q == null ? sym : Markets.label(q)) + "   \u00B7   " + sym, true, Ui.GREEN, () -> {
                boolean on = !Markets.has(p, sym);
                if (on) Markets.add(p, sym);
                else Markets.remove(p, sym);
                ((TextView) r[0].getTag()).setText(on ? "\u2713" : "");
            });
        }
        String group = "";
        for (final String[] ready : Markets.READY) {
            if (!ready[0].equals(group)) {
                group = ready[0];
                label(body, group);
            }
            final View[] r = new View[1];
            r[0] = option(body, ready[2], Markets.has(p, ready[1]), Ui.GREEN, () -> {
                boolean on = !Markets.has(p, ready[1]);
                if (on) Markets.add(p, ready[1]);
                else Markets.remove(p, ready[1]);
                ((TextView) r[0].getTag()).setText(on ? "\u2713" : "");
            });
        }
        focus(first);
    }

    private void stockResults(String q, List<String[]> found, final Runnable from) {
        start(() -> marketsPage(from));
        title("Search markets");
        blurb(found.isEmpty() ? "Nothing found for \u201C" + q + "\u201D. Try the company's name or its symbol."
                : "OK adds it to the markets row in Prelude.");
        View first = null;
        LinearLayout body = scrollBody();
        for (final String[] x : found) {
            boolean have = Markets.has(a.prefs(), x[0]);
            View o = option(body, x[1] + "   \u00B7   " + x[0] + (x[2].isEmpty() ? "" : "   \u00B7   " + x[2]), have, Ui.GREEN, () -> {
                Markets.add(a.prefs(), x[0]);
                say(x[1] + " added to Markets");
                marketsPage(from);
            });
            if (first == null) first = o;
        }
        if (first == null) first = option(body, "Search again", false, Ui.GREEN, () -> marketsPage(from));
        focus(first);
    }

    private void clocksPage(Runnable from) {
        start(from);
        title("World clocks");
        final TextView note = blurb("");
        LinearLayout body = scrollBody();
        final List<View> items = new java.util.ArrayList<>();
        // Ticks, dimming and the note are updated where they stand: the list never rebuilds or moves.
        final Runnable paint = () -> {
            List<String> on = Weather.clockZones(a);
            boolean full = on.size() >= Weather.MAX_CLOCKS;
            note.setText(full ? on.size() + " of " + Weather.MAX_CLOCKS + " on, which is all the foot of the Control Center "
                    + "has room for. Switch one off to choose another."
                    : on.size() + " of " + Weather.MAX_CLOCKS + " on. They show at the foot of the Control Center.");
            for (int i = 0; i < items.size(); i++) {
                boolean isOn = on.contains(Weather.CLOCKS[i][1]);
                ((TextView) items.get(i).getTag()).setText(isOn ? "\u2713" : "");
                items.get(i).setAlpha(full && !isOn ? 0.38f : 1f);
            }
        };
        for (String[] c : Weather.CLOCKS) {
            items.add(option(body, c[0], false, Ui.CYAN, () -> {
                Weather.toggleClock(a, c[1]);          // does nothing when the limit is reached
                paint.run();
            }));
        }
        paint.run();
        focus(items.get(0));
    }

    // =============================== building blocks ===============================

    /** Where focus and scroll were on each page, so a page that is rebuilt or returned to keeps its place. */
    private final java.util.HashMap<String, int[]> places = new java.util.HashMap<>();
    /** True while stepping back to a parent page: the page being left is then forgotten, not remembered. */
    private boolean leaving;

    /** Counts the pages shown, so an answer that arrives late (a search) is not drawn over a page opened since. */
    private int pageGen;

    private void start(Runnable backTo) {
        pageGen++;
        if (rows.getChildCount() > 0) {
            String key = pageKey();
            java.util.ArrayList<View> fs = new java.util.ArrayList<>();
            collect(rows, fs);
            int at = fs.indexOf(rows.findFocus());
            ScrollView sc = scroller(rows);
            if (leaving || at < 0) places.remove(key);
            else places.put(key, new int[]{at, sc == null ? 0 : Kit.restingY(sc)});
        }
        rows.removeAllViews();
        rows.setPadding(px(26), px(26), px(22) + px(OVERHANG_DP), px(12));     // a page may change it (the Control Center)
        squeeze.clear();
        back = backTo;
        help = null;
    }

    /** Steps back to the parent page. */
    private void up() {
        leaving = true;
        try {
            back.run();
        } finally {
            leaving = false;
        }
    }

    private String pageKey() {
        View v = rows.getChildAt(0);
        return v instanceof TextView ? ((TextView) v).getText().toString() : "main";
    }

    private void collect(ViewGroup g, List<View> out) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof ScrollView || !(v.isFocusable() && v.isClickable())) {
                if (v instanceof ViewGroup) collect((ViewGroup) v, out);
            } else {
                out.add(v);
            }
        }
    }

    private ScrollView scroller(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i) instanceof ScrollView) return (ScrollView) g.getChildAt(i);
        return null;
    }

    /** Focuses `v`, unless this page was showing a moment ago: then the item that had focus gets it back. */
    private void focus(View v) {
        final int[] place = places.remove(pageKey());
        if (place != null) {
            java.util.ArrayList<View> fs = new java.util.ArrayList<>();
            collect(rows, fs);
            int at = keptPlace(place[0], fs.size());
            if (at >= 0) {
                final View keep = fs.get(at);
                final ScrollView sc = scroller(rows);
                keep.requestFocus();
                if (sc != null) {
                    sc.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            sc.getViewTreeObserver().removeOnPreDrawListener(this);
                            sc.scrollTo(0, place[1]);
                            return true;
                        }
                    });
                }
                return;
            }
        }
        if (v != null) v.post(v::requestFocus);
    }

    /**
     * Where focus goes back to on a page rebuilt with `count` things: the same place, or the new last one when the
     * list got shorter under it (the last app moved out of More apps went to the first app); -1 if nothing is left.
     */
    static int keptPlace(int was, int count) {
        if (was < 0 || count <= 0) return -1;
        return Math.min(was, count - 1);
    }

    private int px(float dpv) {
        return (int) (dpv * d);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setShadowLayer(6f, 0f, 1f, 0x66000000);
        return t;
    }

    private void title(String s) {
        TextView t = text(s, 21, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        rows.addView(t);
    }

    private TextView blurb(String s) {
        TextView t = text(s, 11, 0xCCFFFFFF);
        t.setLineSpacing(0f, 1.3f);
        t.setPadding(0, px(4), 0, px(8));
        rows.addView(t);
        return t;
    }

    private void label(LinearLayout parent, String s) {
        TextView t = text(s, 11, 0x99FFFFFF);
        t.setLetterSpacing(0.2f);
        t.setPadding(px(2), px(12), 0, px(6));
        parent.addView(t);
    }

    private LinearLayout row(LinearLayout parent, int topDp) {
        LinearLayout r = new LinearLayout(a);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(topDp);
        parent.addView(r, lp);
        return r;
    }

    /** Takes up the free height, so what follows sits at the bottom of the sheet. */
    private void spacer() {
        rows.addView(new View(a), new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    /** A scrolling area filling the rest of the sheet; returns the column to add to. */
    private LinearLayout scrollBody() {
        ScrollView scroll = Kit.glidingList(a);      // moves to the selected row in one glide (Kit.Glide)
        scroll.setVerticalScrollBarEnabled(false);
        // Keeps scrolled rows inside the list's own area (a little padding switches the clipping on; the sheet
        // itself does not clip, so that focused buttons can grow past their rows), and fades them out at the
        // top and bottom edges instead of running under the heading and the help line.
        scroll.setPadding(0, 1, 0, 1);
        scroll.setClipToPadding(true);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(px(22));
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(px(6), px(2), px(6), px(8));
        scroll.addView(body);
        // Glass shows the picture behind it, so every piece must repaint as the list moves under it.
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> Frost.refreshGlass(body));
        rows.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return body;
    }

    private void helpLine(int lines) {
        help = text("", 11, 0xD9FFFFFF);
        help.setLineSpacing(0f, 1.25f);
        help.setLines(lines);
        help.setEllipsize(TextUtils.TruncateAt.END);
        help.setPadding(px(2), px(8), 0, 0);
        rows.addView(help);
    }

    private void say(String s) {
        if (help == null) return;
        if (help.getText().toString().equals(s)) return;
        // A soft dip: the new line fades up from a little below full, so a change reads without flashing.
        help.animate().cancel();
        help.setText(s);
        help.setAlpha(0.45f);
        help.animate().alpha(1f).setDuration(120).setInterpolator(Ui.ease()).start();
    }

    /** Left from the first focusable thing in a row, or Back, steps back; Right from the last stays put. */
    private final View.OnKeyListener keys = (v, key, e) -> {
        ViewGroup r = (ViewGroup) v.getParent();
        int at = r.indexOfChild(v);
        boolean leftmost = true;
        for (int i = 0; i < at; i++) if (r.getChildAt(i).isFocusable()) leftmost = false;
        if (key == KeyEvent.KEYCODE_BACK || (key == KeyEvent.KEYCODE_DPAD_LEFT && leftmost)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) up();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            for (int i = at + 1; i < r.getChildCount(); i++) if (r.getChildAt(i).isFocusable()) return false;
            return true;
        }
        return false;
    };

    /** In a vertical list, Left and Back both step back; Right does nothing. */
    private final View.OnKeyListener listKeys = (v, key, e) -> {
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) up();
            return true;
        }
        return key == KeyEvent.KEYCODE_DPAD_RIGHT;
    };

    /** One choice: a glass capsule with its label, and a tick when it is the current setting. */
    private View option(LinearLayout parent, String labelText, boolean selected, int color, Runnable pick) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setPadding(px(18), 0, px(16), 0);
        TextView t = text(labelText, 14, 0xFFFFFFFF);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView tick = text(selected ? "✓" : "", 15, color);
        r.addView(tick);
        r.setTag(tick);                           // so a list can change the tick without rebuilding the page
        final Runnable paint = () -> r.setBackground(Frost.glass(r, -1, r.isFocused(), color));
        r.setOnFocusChangeListener((v, f) -> {
            paint.run();
            tick.setTextColor(f ? 0xFFFFFFFF : color);
            r.animate().scaleX(f ? 1.03f : 1f).scaleY(f ? 1.03f : 1f).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
        });
        r.setOnClickListener(v -> pick.run());
        r.setOnKeyListener(listKeys);
        paint.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(40));
        lp.topMargin = px(6);
        parent.addView(r, lp);
        return r;
    }

    /** An option row with a small picture in front of its label (an outlet's logo). */
    private View iconOption(LinearLayout parent, View icon, String labelText, boolean selected, int color, Runnable pick) {
        LinearLayout r = (LinearLayout) option(parent, labelText, selected, color, pick);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) icon.getLayoutParams();
        lp.setMarginEnd(px(10));
        r.addView(icon, 0, lp);
        r.setPadding(px(12), 0, px(16), 0);
        return r;
    }

    /** A folder chip in the wallpaper picker. */
    private View chip(LinearLayout parent, String name, boolean current, Runnable pick) {
        TextView c = text(name, 12, 0xFFFFFFFF);
        c.setFocusable(true);
        c.setClickable(true);
        c.setGravity(Gravity.CENTER);
        c.setPadding(px(12), 0, px(12), 0);
        final Runnable paint = () -> c.setBackground(Frost.glass(c, -1, c.isFocused() || current, c.isFocused() ? Ui.FOCUS : Ui.WALLPAPER));
        c.setOnFocusChangeListener((v, f) -> {
            paint.run();
            c.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        c.setOnClickListener(v -> pick.run());
        c.setOnKeyListener(keys);
        paint.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(30));
        lp.setMarginEnd(px(6));
        parent.addView(c, lp);
        return c;
    }

    /** A picture card: a recent app's banner or a wallpaper thumbnail. `selected` rings it in blue. */
    private View card(LinearLayout parent, Drawable picture, boolean fill, int backing, boolean selected, int heightDp,
                      String helpText, Runnable onFocus, Runnable press) {
        FrameLayout c = new FrameLayout(a);
        c.setFocusable(true);
        c.setClickable(true);
        ImageView art = new ImageView(a);
        art.setImageDrawable(picture);
        art.setScaleType(fill ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        if (!fill) art.setBackgroundColor(backing);
        c.addView(art, new FrameLayout.LayoutParams(-1, -1));
        final float radius = Ui.CARD * d;
        Kit.clip(c, radius);
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(radius);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(px(2.5f), selected ? Ui.BLUE : 0x33FFFFFF);
        c.setForeground(ring);
        c.setOnFocusChangeListener((v, f) -> {
            ring.setStroke(px(2.5f), f ? 0xFFFFFFFF : selected ? Ui.BLUE : 0x33FFFFFF);
            c.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(Ui.FOCUS_MS).start();
            if (f) {
                say(helpText);
                if (onFocus != null) onFocus.run();
            }
        });
        c.setOnClickListener(v -> press.run());
        c.setOnKeyListener(keys);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(heightDp), 1f);
        lp.setMarginEnd(px(10));
        parent.addView(c, lp);
        return c;
    }

    /** The gutter between tiles, and the tiles' corner as a part of their side (tvOS: about 22-24 %). */
    private static final int GUTTER_DP = 12;
    private static final float TILE_CORNER = 0.23f;

    /**
     * One Control Center tile, as tvOS draws them: a rounded square of dark frosted glass holding one centred
     * symbol (or, for Profile, the face filling it), with its name small and quiet underneath and its state under
     * that. A switch that is on fills white and its symbol turns dark. Selected, the square grows a little, gets
     * brighter and gathers a soft halo of light; nothing is ever written inside it.
     *
     * The column (square, name, state) is what takes the selector, so the row's keys work on it as on any row.
     * Tiles share a row equally with GUTTER_DP between them; the square is as tall as the column is wide.
     */
    private View tile(LinearLayout parent, int iconRes, View picture, String name, Callable<String> value,
                      Callable<Boolean> on, String helpText, Runnable press, Runnable hold) {
        final LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setFocusable(true);
        col.setClickable(true);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        final Face face = new Face(picture != null);
        final ImageView symbol = new ImageView(a);
        final Drawable glyph = picture != null ? null : a.getDrawable(iconRes).mutate();
        if (picture != null) {
            picture.setDuplicateParentStateEnabled(false);
            face.addView(picture, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        } else {
            symbol.setImageDrawable(glyph);
            face.addView(symbol, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        }
        col.addView(face, new LinearLayout.LayoutParams(-1, -2));
        // The words may use half the gutter on each side: a name like "Sleep timer" is wider than the square.
        final TextView label = text(name, 11, 0xD9FFFFFF);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, px(7), 0, 0);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.setMarginStart(-px(GUTTER_DP / 2f));
        ll.setMarginEnd(-px(GUTTER_DP / 2f));
        col.addView(label, ll);
        final TextView state = text("", 10, 0x99FFFFFF);
        state.setSingleLine(true);
        state.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.setMarginStart(-px(GUTTER_DP / 2f));
        sl.setMarginEnd(-px(GUTTER_DP / 2f));
        col.addView(state, sl);
        // Never "…" on words this short: a name that is too wide (a long profile name) becomes "Profile", a state
        // that is too wide (a long network name) is left out. Checked once the column has its width.
        final Runnable fit = () -> {
            int room = col.getWidth() + px(GUTTER_DP) - 2;
            if (room <= 0) return;
            if (picture != null && label.getPaint().measureText(label.getText().toString()) > room) label.setText("Profile");
            if (state.length() > 0 && state.getPaint().measureText(state.getText().toString()) > room) state.setVisibility(View.GONE);
        };
        col.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) col.post(fit);
        });
        final Runnable paint = () -> {
            boolean lit = false;
            String v = "";
            try {
                lit = on.call();
                v = value.call();
            } catch (Exception ignored) {
            }
            state.setText(v);
            state.setVisibility(v.isEmpty() ? View.GONE : View.VISIBLE);
            if (!v.isEmpty()) col.post(fit);
            boolean f = col.isFocused();
            face.set(lit, f);
            label.setTextColor(f ? 0xFFFFFFFF : 0xD9FFFFFF);
            state.setTextColor(f ? 0xD9FFFFFF : 0x99FFFFFF);
            if (glyph != null) {
                glyph.setTint(lit ? 0xFF1C1C1E : f ? 0xFFFFFFFF : 0xEBFFFFFF);
                symbol.invalidate();
            }
        };
        col.setOnFocusChangeListener((v, f) -> {
            paint.run();
            face.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
            if (f) say(helpText);
        });
        col.setOnClickListener(v -> {
            press.run();
            if (panel != null && col.getParent() != null) paint.run();
        });
        if (hold != null) {
            col.setOnLongClickListener(v -> {
                hold.run();
                return true;
            });
        }
        col.setOnKeyListener(keys);
        paint.run();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (parent.getChildCount() > 0) lp.setMarginStart(px(GUTTER_DP));
        parent.addView(col, lp);
        return col;
    }

    /**
     * A tile's square: as tall as it is wide, its glass corner TILE_CORNER of its side. Under the symbol it draws the
     * white fill of a switch that is on, and while selected a little more light, a brighter hairline, and a soft
     * halo just outside (concentric with the square). Paints and shapes are made once; drawing allocates nothing.
     */
    private final class Face extends FrameLayout {
        private final boolean avatar;
        private final android.graphics.Paint fillPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                linePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();
        private boolean lit, focused;
        private int side = -1;

        Face(boolean avatar) {
            super(a);
            this.avatar = avatar;
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
            linePaint.setStyle(android.graphics.Paint.Style.STROKE);
            // A first glass, replaced by one with the right corner once the side is known (onMeasure). Being the same
            // kind of drawable, the swap asks for no new layout.
            setBackground(Frost.glass(this, 0f, false, Ui.FOCUS));
        }

        void set(boolean on, boolean focus) {
            if (on == lit && focus == focused) return;
            lit = on;
            focused = focus;
            invalidate();
        }

        private float corner() {
            return getWidth() * TILE_CORNER;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            if (w != side && getChildCount() > 0) {
                side = w;
                // A symbol about 42 % of the side; a face fills the square but for a ring of glass.
                int g = avatar ? w - 2 * px(5) : Math.round(w * 0.42f);
                ViewGroup.LayoutParams lp = getChildAt(0).getLayoutParams();
                lp.width = lp.height = Math.max(1, g);
                // The glass's own corner follows the side (made here, once per size).
                setBackground(Frost.glass(this, w * TILE_CORNER, false, Ui.FOCUS));
            }
            int exact = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
            super.onMeasure(exact, exact);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight(), r = corner();
            if (w <= 0) return;
            if (focused) {
                // The halo: hairlines stepping outward, each fainter, concentric with the square (corner + offset).
                float step = 0.6f * a.density;
                for (int i = 1; i <= 5; i++) {
                    float o = i * step;
                    box.set(-o, -o, w + o, h + o);
                    linePaint.setStrokeWidth(step + 0.5f);
                    linePaint.setColor((0x48 - i * 0x08) << 24 | 0xFFFFFF);
                    c.drawRoundRect(box, r + o, r + o, linePaint);
                }
            }
            box.set(0, 0, w, h);
            if (lit) {
                fillPaint.setColor(focused ? 0xFFFFFFFF : 0xEBFFFFFF);
                c.drawRoundRect(box, r, r, fillPaint);
            } else if (focused) {
                fillPaint.setColor(0x52FFFFFF);          // clearly lit, yet not white (white means "on")
                c.drawRoundRect(box, r, r, fillPaint);
            }
            if (focused) {
                // A clear rim: the selected tile must read at a glance from the sofa.
                float hw = Math.max(1f, 1.5f * a.density) / 2f;
                linePaint.setStrokeWidth(hw * 2);
                linePaint.setColor(lit ? 0x99FFFFFF : 0xE6FFFFFF);
                box.inset(hw, hw);
                c.drawRoundRect(box, r - hw, r - hw, linePaint);
            }
        }
    }

    /** A system colour lifted a little, so a coloured symbol stays clear on dark glass. */
    private static int brighten(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] *= 0.80f;
        hsv[2] = 1f;
        return Color.HSVToColor(hsv);
    }

    /** Pads a row to `columns` equal cells, so every item in the sheet is the same size. */
    private void pad(LinearLayout r, int columns) {
        for (int i = r.getChildCount(); i < columns; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
            lp.setMarginEnd(px(10));
            r.addView(new View(a), lp);
        }
    }
}
