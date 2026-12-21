package com.gathin.tvhome;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The IPTV player's browser. A bar of tabs across the top (Home, Live TV, Movies, Series, Search, Settings);
 * under it, the chosen tab. A film's or series' page opens over the tabs and adds what the home screen's Watch
 * Next knows about it (scores, director and cast, a trailer), sharing its watchlist and marks.
 *
 * The look follows Apple TV quietly: artwork carries the screen, text is sparse, the selected thing grows a
 * little, and a selected button turns white. Nothing here reads the whole library: lists come from IptvDb a
 * screenful at a time.
 */
public class IptvActivity extends Activity implements Reminders.Busy {

    private static final String TAG = "Iptv";
    private static final String[] TABS = {"Home", "Live TV", "Guide", "Movies", "Series", "Sports", "Search", "Settings"};
    /**
     * Guide and Sports are their own pages (GuideActivity, SportsActivity): their tabs open those pages rather than
     * filling this screen. The three libraries' tabs are LIVE_TAB, MOVIES_TAB and SERIES_TAB (see tabOf, kindOf).
     */
    private static final int HOME = 0, LIVE_TAB = 1, GUIDE = 2, MOVIES_TAB = 3, SERIES_TAB = 4, SPORTS = 5, SEARCH = 6, SETTINGS = 7;

    /** The tab of a library (Xtream.LIVE, MOVIES, SERIES). */
    static int tabOf(int kind) {
        return kind == Xtream.LIVE ? LIVE_TAB : kind == Xtream.MOVIES ? MOVIES_TAB : SERIES_TAB;
    }

    /** The library a tab shows, or -1 for a tab that is not a library. */
    static int kindOf(int tab) {
        return tab == LIVE_TAB ? Xtream.LIVE : tab == MOVIES_TAB ? Xtream.MOVIES : tab == SERIES_TAB ? Xtream.SERIES : -1;
    }
    private FrameLayout root, content;
    private float d;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Screens opened over the tabs (a title's page, a confirmation); Back returns to the one underneath. */
    private final List<Runnable> stack = new ArrayList<>();
    private Runnable current;
    private int tab = HOME;
    private final View[] tabButtons = new View[TABS.length];
    private final Object tabToken = new Object();
    private TextView statusLine, noticeView;
    private RefreshPill refreshPill;
    private LinearLayout statusBar;
    private IptvDb db;
    /** Where each library's screen was left: the category, and the place in its list. */
    private final int[] leftCat = new int[3];
    /** Where in each library's list a title was last opened from; -1 when nowhere (0 is its first title). */
    private final int[] leftPos = {-1, -1, -1};
    private String lastSearch = "";
    private int gen;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        UiAudit.attach(this);
        d = getResources().getDisplayMetrics().density;
        db = IptvDb.get(this);
        Ui.FOCUS = Extras.themeColor(Profiles.prefs(this));
        root = new FrameLayout(this) {
            /**
             * Left and Right move within the screen under the tabs and stop at its edges. Without this the
             * selector, at the end of a row of posters, jumped up to Search or the profile picture, and landing
             * on a tab shows that tab's screen. The tabs are reached by going Up (or Back).
             */
            @Override
            public View focusSearch(View focused, int direction) {
                View next = super.focusSearch(focused, direction);
                if ((direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT) && content != null && focused != null
                        && within(focused, content) && (next == null || !within(next, content))) return focused;
                // Up and Down never fall into a section's categories from its list or buttons: past the last row (or
                // above the first, where nothing of the list is nearer) the categories, slid away but still in their
                // place, were the nearest thing, so the selector jumped into them and they opened by themselves. The
                // search is made again without them; with nothing else that way the selector stays. The categories
                // are reached by Left from a row's first title, or by Back.
                if ((direction == View.FOCUS_UP || direction == View.FOCUS_DOWN) && next != null && focused != null
                        && sideList instanceof ViewGroup && sideList.isAttachedToWindow()
                        && within(next, sideList) && !within(focused, sideList) && focused != sideList) {
                    ViewGroup s = (ViewGroup) sideList;
                    int was = s.getDescendantFocusability();
                    boolean focusable = s.isFocusable(), touch = s.isFocusableInTouchMode();
                    s.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                    s.setFocusable(false);
                    try {
                        next = super.focusSearch(focused, direction);
                    } finally {
                        s.setDescendantFocusability(was);
                        s.setFocusable(focusable);
                        s.setFocusableInTouchMode(touch);
                    }
                    return next == null || next == sideList || within(next, sideList) ? focused : next;
                }
                // And the other way: Down from the last category stays on it. The nearest thing below was a poster
                // or a channel further down the list beside it, so the selector left the categories by itself (and
                // on Live TV a preview started). The list is entered with Right. Up still reaches the tabs.
                if (direction == View.FOCUS_DOWN && next != null && focused != null && sideList != null
                        && sideList.isAttachedToWindow() && within(focused, sideList) && !within(next, sideList)) return focused;
                return next;
            }
        };
        root.setBackgroundColor(0xFF0B0B10);
        readHoliday();
        // Nothing is cut at its own box: a selected piece grows a little and its rim must stay whole.
        root.setClipChildren(false);
        root.setClipToPadding(false);
        setContentView(root);
        // What a refresh of the lists is doing: beside the menu bubble, where the old "Updating" box was.
        refreshPill = RefreshPill.attach(this, Gravity.TOP | Gravity.START, 200, 20);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            // Not on every layout pass (a glide lays out each frame): at most every 300 ms, with one last run after.
            long now = android.os.SystemClock.uptimeMillis();
            if (now - freeAt >= 300) {
                freeAt = now;
                free(root);
            } else if (!freePending) {
                freePending = true;
                main.postDelayed(() -> {
                    freePending = false;
                    freeAt = android.os.SystemClock.uptimeMillis();
                    if (root != null) free(root);
                }, 300);
            }
        });
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> {
            shadeHeads();
            showTip(now);
            // The preview is for the channel the selector is on: anywhere else, it stops.
            if ((preview != null || previewFor != null) && (now == null || previewKeep == null || !within(now, previewKeep))) stopPreview();
            // On Home's picture at the top, the page goes all the way up, so the whole picture shows.
            if (now != null && heroView != null && within(now, heroView)) {
                ScrollView sc = findScroll(content != null ? content : root);
                if (sc != null && sc.getScrollY() != 0) glidePage(sc, 0);
            }
        });
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            Ui.keepInk();                  // the one rule for the selected look: see Ui.select()
            return true;
        });
        root.getViewTreeObserver().addOnScrollChangedListener(this::hideTipIfCovered);
        testAccount(getIntent());
        final Intent first = getIntent();
        if (Xtream.signedIn(this)) {
            // The welcome is the first thing drawn. The tabs, the database and the first rows are built right after
            // that first frame, behind it, so opening the app shows something at once instead of a dark wait.
            if (saved == null) welcome();
            main.post(() -> {
                go(this::tabs);
                fetchIfDue();
                open(first);
                // Home tells when its rows are in; any other first screen is ready once drawn.
                if (tab != HOME || homeGen == gen) main.post(this::welcomeReady);
                else Ui.work(() -> {
                    if (libraryCount() == 0) main.post(this::welcomeReady);        // nothing for Home to draw: ready now
                });
            });
        } else {
            go(this::signIn);
            open(first);
        }
        main.post(watch);
    }

    /**
     * When the screen is no longer in view (the player is up, or another app), the pictures held in memory are let
     * go. While it is in view and the stick runs low, only the least recently used go (half, or three quarters when
     * critical): letting all go made every poster scrolled back to blank and load again, and freed little, since the
     * ones on screen stay held by their views.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            IptvStore.trimPictures(0f);                     // all of memory; what failed lately stays known
            metaNear.evictAll();
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            IptvStore.trimPictures(0.25f);
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            IptvStore.trimPictures(0.5f);
        }
    }

    /**
     * The welcome, full screen, while the first screen fills behind it: the picture Home last opened on (read from
     * the stick's own store, never the network), darkened from the left and the foot, drifting slowly closer; over
     * it, large, "Welcome back" and the profile's name, and under them what the picture is. It goes as soon as Home
     * is ready (see welcomeReady), but never before 600 ms, so it never just flashes; and after 5 s whatever
     * happens. It lies over the screen and takes no keys, so nothing waits for it.
     */
    private void welcome() {
        final FrameLayout over = new FrameLayout(this);
        over.setBackgroundColor(0xFF08080C);
        View page = new View(this);                    // the wallpaper, until (or where there is no) picture
        try {
            page.setBackground(Frost.page(page));
        } catch (Throwable ignored) {
        }
        over.addView(page, new FrameLayout.LayoutParams(-1, -1));
        final ImageView picture = new ImageView(this);
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setAlpha(0f);
        over.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackgroundColor(0x59050508);
        over.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        View fromLeft = new View(this);
        fromLeft.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF0050508, 0xA6050508, 0x00050508}));
        over.addView(fromLeft, new FrameLayout.LayoutParams(px(620), -1));
        View fromBottom = new View(this);
        fromBottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF2050508, 0x80050508, 0x00050508}));
        over.addView(fromBottom, new FrameLayout.LayoutParams(-1, px(300), Gravity.BOTTOM));

        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        final ImageView mark = new ImageView(this);
        mark.setImageResource(StageArt.icon(this));
        round(mark, 9);
        brand.addView(mark, new LinearLayout.LayoutParams(px(34), px(34)));
        TextView app = text("STAGE", 13, 0xB3FFFFFF);
        app.setLetterSpacing(0.24f);
        app.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        app.setPadding(px(12), 0, 0, 0);
        brand.addView(app);
        col.addView(brand);
        String who = "";
        try {
            who = Profiles.current(this)[1];
        } catch (Throwable ignored) {
        }
        final TextView hello = text(who.isEmpty() ? "Welcome back" : "Welcome back,", who.isEmpty() ? 58 : 30, 0xE6FFFFFF);
        hello.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        hello.setSingleLine(true);
        hello.setPadding(0, px(26), 0, 0);
        col.addView(hello, new LinearLayout.LayoutParams(-2, -2));
        final TextView name = text(who, 62, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setShadowLayer(px(10), 0, px(2), 0x80000000);
        name.setVisibility(who.isEmpty() ? View.GONE : View.VISIBLE);
        col.addView(name, new LinearLayout.LayoutParams(-2, -2));
        final SharedPreferences wp = Profiles.prefs(this);
        final String featured = wp.getString("iptv_welcome_name", "");
        final TextView about = text("", 15, 0x99FFFFFF);
        about.setSingleLine(true);
        about.setEllipsize(TextUtils.TruncateAt.END);
        about.setLetterSpacing(0.03f);
        about.setPadding(0, px(14), 0, 0);
        col.addView(about, new LinearLayout.LayoutParams(px(560), -2));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        cl.setMargins(px(72), 0, px(72), px(84));
        over.addView(col, cl);
        // The other half of the welcome: beside what is recommended (the picture), what was being watched last,
        // on a small glass card at the right: its poster, its name, the episode, and how much is left.
        final LinearLayout last = new LinearLayout(this);
        last.setGravity(Gravity.CENTER_VERTICAL);
        last.setPadding(px(12), px(12), px(22), px(12));
        last.setBackground(shape(18, 0xB3101016, 0x33FFFFFF));
        last.setVisibility(View.GONE);
        final Art lastPic = new Art(this);
        lastPic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        round(lastPic, 8);
        last.addView(lastPic, new LinearLayout.LayoutParams(px(58), px(86)));
        final LinearLayout lastWords = new LinearLayout(this);
        lastWords.setOrientation(LinearLayout.VERTICAL);
        lastWords.setPadding(px(16), 0, 0, 0);
        TextView lastHead = text("CONTINUE WATCHING", 11, 0x99FFFFFF);
        lastHead.setLetterSpacing(0.16f);
        lastWords.addView(lastHead);
        final TextView lastName = text("", 19, 0xFFFFFFFF);
        lastName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lastName.setSingleLine(true);
        lastName.setEllipsize(TextUtils.TruncateAt.END);
        lastName.setPadding(0, px(5), 0, 0);
        lastWords.addView(lastName, new LinearLayout.LayoutParams(px(300), -2));
        final TextView lastSub = text("", 13, 0xB3FFFFFF);
        lastSub.setSingleLine(true);
        lastSub.setEllipsize(TextUtils.TruncateAt.END);
        lastSub.setPadding(0, px(3), 0, 0);
        lastWords.addView(lastSub, new LinearLayout.LayoutParams(px(300), -2));
        final LinearLayout lastBar = new LinearLayout(this);
        lastBar.setBackground(shape(-1, 0x33FFFFFF, 0));
        final View lastDone = new View(this);
        lastDone.setBackground(shape(-1, 0xFFFFFFFF, 0));
        lastBar.addView(lastDone, new LinearLayout.LayoutParams(0, -1, 0f));
        lastBar.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams lbl = new LinearLayout.LayoutParams(px(300), px(3));
        lbl.topMargin = px(11);
        lastWords.addView(lastBar, lbl);
        last.addView(lastWords);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        ll.setMargins(0, 0, px(72), px(84));
        over.addView(last, ll);
        final android.content.Context appCtx = getApplicationContext();
        Ui.work(() -> {
            IptvStore.Seen found = null;
            try {
                List<IptvStore.Seen> open = IptvStore.unfinished(appCtx, 1);
                if (!open.isEmpty()) found = open.get(0);
            } catch (Throwable ignored) {
            }
            final IptvStore.Seen s = found;
            main.post(() -> {
                if (welcomeView != over || s == null || s.name.isEmpty()) return;
                // The last one watched is the recommended one too (the picture, named at the left): no second
                // card saying the same title.
                if (same(s.name, featured) && welcomeOwnPicture) return;
                lastName.setText(s.name);
                String left = s.pos == IptvStore.UP_NEXT ? "Next episode"
                        : s.dur > 0 && s.pos > 0 && s.pos < s.dur ? shortLeft(s.dur - s.pos) + " left" : "";
                lastSub.setText(s.sub.isEmpty() ? left : left.isEmpty() ? s.sub : s.sub + "   \u00B7   " + left);
                lastSub.setVisibility(lastSub.getText().length() == 0 ? View.GONE : View.VISIBLE);
                float done = s.dur > 0 ? Math.max(0.02f, Math.min(1f, s.pos / (float) s.dur)) : 0f;
                ((LinearLayout.LayoutParams) lastDone.getLayoutParams()).weight = done;
                ((LinearLayout.LayoutParams) lastBar.getChildAt(1).getLayoutParams()).weight = 1f - done;
                lastBar.setVisibility(s.dur > 0 && s.pos > 0 ? View.VISIBLE : View.GONE);
                lastBar.requestLayout();
                if (s.icon != null && s.icon.startsWith("http")) IptvStore.picture(s.icon, lastPic, px(58));
                else lastPic.setVisibility(View.GONE);
                last.setVisibility(View.VISIBLE);
                last.setAlpha(0f);
                last.setTranslationY(px(18));
                last.animate().alpha(1f).translationY(0f).setDuration(650)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)).start();
            });
        });
        addContentView(over, new FrameLayout.LayoutParams(-1, -1));
        welcomeView = over;
        welcomeAt = android.os.SystemClock.uptimeMillis();

        // In: slow at the end, each piece a beat after the one above it.
        final android.view.animation.Interpolator settle = new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f);
        int beat = 0;
        for (View v : new View[]{brand, hello, name, about}) {
            v.setAlpha(0f);
            v.setTranslationY(px(18));
            v.animate().alpha(1f).translationY(0f).setStartDelay(80 + 110 * beat++).setDuration(650).setInterpolator(settle).start();
        }
        // The picture, from the stick's own store only: it arrives in a moment or not at all. With none kept for the
        // welcome yet (the first run after an install), any wide picture already in the store; with none at all, a
        // calm gradient with the IPTV mark, never a black screen.
        final String url = wp.getString("iptv_welcome_pic", "");
        final int wide = getResources().getDisplayMetrics().widthPixels;
        Ui.work(() -> {
            android.graphics.Bitmap kept = url.startsWith("http")
                    ? IptvStore.stored(getApplicationContext(), url, IptvStore.decodeWidth(wide, 0, 0, IptvStore.BIG_HEAP)) : null;
            final boolean own = kept != null;
            welcomeOwnPicture = own;
            final android.graphics.Bitmap b = own ? kept : anyStoredWide(Math.min(wide, 1280));
            main.post(() -> {
                if (welcomeView != over) return;
                if (b == null) {
                    over.addView(calmWelcome(), 1);
                    return;
                }
                picture.setImageBitmap(b);
                if (own && !featured.isEmpty()) about.setText("For you   \u00B7   " + featured);
                picture.animate().alpha(1f).setDuration(500).start();
                // A slow drift closer (Ken Burns), all the time the welcome shows; drawn by the render thread.
                picture.setScaleX(1.02f);
                picture.setScaleY(1.02f);
                picture.setPivotX(wide * 0.62f);
                picture.animate().scaleX(1.12f).scaleY(1.12f).setDuration(9000)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.2f)).start();
            });
        });
        main.postDelayed(this::welcomeReady, 5000);       // whatever happens, it never stays
    }

    private View welcomeView;
    private long welcomeAt;

    /** The newest wide picture in the stick's picture store (no network), about `widthPx` wide; null if there is none. */
    private android.graphics.Bitmap anyStoredWide(int widthPx) {
        try {
            java.io.File[] all = new java.io.File(getCacheDir(), "iptv_img").listFiles();
            if (all == null) return null;
            java.util.Arrays.sort(all, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            for (int k = 0; k < all.length && k < 40; k++) {
                o.inJustDecodeBounds = true;
                o.inSampleSize = 1;
                android.graphics.BitmapFactory.decodeFile(all[k].getPath(), o);
                if (o.outWidth < 640 || o.outWidth < o.outHeight * 1.4f) continue;        // a backdrop, not a poster or logo
                o.inJustDecodeBounds = false;
                while (o.outWidth / (o.inSampleSize * 2) >= widthPx) o.inSampleSize *= 2;
                android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(all[k].getPath(), o);
                if (b != null) return b;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** The welcome with no picture to show: a calm, deep gradient and the IPTV mark, large and faint, at the right. */
    private View calmWelcome() {
        FrameLayout calm = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF0A0B14, 0xFF141A33, 0xFF231A3A});
        calm.setBackground(g);
        ImageView mark = new ImageView(this);
        mark.setImageResource(StageArt.icon(this));
        round(mark, 40);
        mark.setAlpha(0.22f);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(px(240), px(240), Gravity.CENTER_VERTICAL | Gravity.END);
        ml.rightMargin = px(140);
        calm.addView(mark, ml);
        calm.setAlpha(0f);
        calm.animate().alpha(1f).setDuration(400).start();
        return calm;
    }

    /** The first screen is ready: the welcome opens onto it (after 600 ms from its start at the earliest). */
    private void welcomeReady() {
        final View over = welcomeView;
        if (over == null) return;
        long wait = 600 - (android.os.SystemClock.uptimeMillis() - welcomeAt);
        if (wait > 0) {
            main.postDelayed(this::welcomeReady, wait);
            return;
        }
        welcomeView = null;
        // Out: it comes forward a touch and thins away as the screen behind is uncovered.
        over.animate().alpha(0f).scaleX(1.04f).scaleY(1.04f).setDuration(520).setInterpolator(Ui.ease()).withEndAction(() -> {
            if (over.getParent() instanceof ViewGroup) ((ViewGroup) over.getParent()).removeView(over);
            Frost.refreshGlass(root);
        }).start();
    }

    /** The account settings a test run may disturb. The account itself (server, name, password) is never among them. */
    private static final String[] KEPT = {"langs", "lang_unknown", "hidden", "auto_days"};

    /**
     * Keeps a copy of the settings a test run may change, or puts that copy back: the language choices, hidden
     * categories, refresh interval, and this profile's IPTV settings (orders, the quick language, favourites,
     * what was watched). The copy lives beside them on the stick; nothing leaves it, and the account is untouched.
     */
    private void snapshot(boolean restore) {
        SharedPreferences account = Xtream.prefs(this), profile = Profiles.prefs(this), copy = getSharedPreferences("iptv_test", 0);
        int n = 0;
        if (!restore) {
            SharedPreferences.Editor e = copy.edit().clear();
            for (String k : KEPT) if (account.contains(k)) n += put(e, "a." + k, account.getAll().get(k));
            for (java.util.Map.Entry<String, ?> en : profile.getAll().entrySet()) {
                if (en.getKey().startsWith("iptv_")) n += put(e, "p." + en.getKey(), en.getValue());
            }
            e.apply();
        } else if (!copy.getAll().isEmpty()) {
            SharedPreferences.Editor a = account.edit(), p = profile.edit();
            for (String k : KEPT) a.remove(k);
            for (String k : profile.getAll().keySet()) if (k.startsWith("iptv_")) p.remove(k);
            for (java.util.Map.Entry<String, ?> en : copy.getAll().entrySet()) {
                n += put(en.getKey().startsWith("a.") ? a : p, en.getKey().substring(2), en.getValue());
            }
            a.apply();
            p.apply();
            for (int k = 0; k < 3; k++) fQuality[k] = fRating[k] = fYears[k] = 0;
            fGenre[0] = fGenre[1] = fGenre[2] = "";
            if (current != null) rebuild();
        }
        Log.i("UiAudit", "settings " + (restore ? "restored" : "saved") + ": " + n);
    }

    private static int put(SharedPreferences.Editor e, String key, Object v) {
        if (v instanceof String) e.putString(key, (String) v);
        else if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else if (v instanceof Long) e.putLong(key, (Long) v);
        else if (v instanceof Float) e.putFloat(key, (Float) v);
        else return 0;
        return 1;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // The Sports page's "Your teams" pill comes back here for the teams page: open() below does it.
        // Opened again, so the player started earlier was left some other way (Home pressed in it): that player's
        // marks are over. Kept, they closed IPTV the moment it showed (see onResume). Its progress is drawn now.
        tunedFromHome = false;
        if (returning) {
            returning = false;
            // Not when this open tunes a home-screen channel: the player covers the screen at once, and a rebuild
            // behind it (posters and all) only slows the tune.
            boolean tuning = intent != null && intent.getBooleanExtra("tune", false);
            if (current != null && root.getChildCount() > 0 && !tuning) redrawAfterPlayer();
        }
        testAccount(intent);
        open(intent);
    }

    /** Fetches the libraries only when one has never been fetched, or they are older than the owner allows. */
    private void fetchIfDue() {
        Ui.work(() -> Xtream.checkAccount(this));
        Ui.work(() -> {
            IptvStore.tidy(this);                 // the saved pictures stay within their allowance
            db.ensureIndexes();                   // once: lets titles be looked up by name and year without a scan
        });
        if (!Xtream.prefs(this).getBoolean("folded_names2", false)) Ui.work(() -> {
            try {
                db.foldLanguageNames();
                db.clearMeta();                  // scores matched under the old rule (a year either side) may belong to another film
                metaNear.evictAll();
                Xtream.prefs(this).edit().putBoolean("folded_names2", true).apply();
            } catch (Exception e) {
                Log.w(TAG, "folding names failed: " + e.getClass().getSimpleName());
            }
        });
        // A library that is empty on disk (a new version of the app rebuilt its store) counts as never fetched,
        // unless the provider itself had nothing in it last time (no series, say): that one waits for the usual refresh.
        // The counts are read off the main thread (a cold start reads the store); the refresh is decided after them.
        Ui.work(() -> {
            for (int k = 0; k < 3; k++)
                if (!Xtream.busy && db.count(k) == 0 && !Xtream.emptyAtProvider(this, k)) Xtream.prefs(this).edit().remove("at" + k).apply();
            main.post(() -> {
                if (isFinishing() || Xtream.busy || !Xtream.due(this)) return;
                boolean first = false;
                for (int k = 0; k < 3; k++) if (Xtream.fetchedAt(this, k) == 0) first = true;
                Xtream.refresh(this, first, null);
            });
        });
    }

    /** Titles in the three libraries; 0 for none. Read off the main thread; once some were seen, `libSeen` answers at once. */
    private int libraryCount() {
        int n = db.count(0) + db.count(1) + db.count(2);
        if (n > 0) libSeen = true;
        return n;
    }

    private volatile boolean libSeen;

    /**
     * The door the test hooks come through: `am start -n com.gathin.tvhome/.IptvHooks ...` (an alias of this screen
     * only the adb shell can open). The same extras on an ordinary start do nothing.
     */
    static final String HOOKS = "IptvHooks";

    /**
     * For testing against the stand-in provider only: an account passed in when none is saved yet, and a way to
     * sign that stand-in account out. A real account is never added, replaced or removed this way.
     */
    private void testAccount(Intent i) {
        if (!Kit.fromAdb(i, HOOKS)) return;
        if (i != null && i.getBooleanExtra("test_signout", false) && Xtream.user(this).equals("test")) {
            Xtream.signOut(this);
            stack.clear();
            current = null;
            go(this::signIn);
            return;
        }
        if (i == null || Xtream.signedIn(this) || i.getStringExtra("test_server") == null) return;
        final String server = i.getStringExtra("test_server"), user = i.getStringExtra("test_user"), pass = i.getStringExtra("test_pass");
        Ui.work(() -> {
            final String wrong = Xtream.signIn(this, server, user == null ? "" : user, pass == null ? "" : pass);
            main.post(() -> {
                if (wrong != null) {
                    notice(wrong);
                    return;
                }
                stack.clear();
                current = null;
                go(this::tabs);
                fetchIfDue();
            });
        });
    }

    /** Opened from elsewhere: on a title this account has (the home screen's Watch Next), or on a tab. */
    private void open(Intent i) {
        if (i == null || !Xtream.signedIn(this)) return;
        // A title is opened, tuned or played only for this app's own start (MainActivity.iptvIntent) or a test
        // from a computer: this screen is open to other apps (its tile), and they must not start a title.
        final String key = MainActivity.ownStart(i) || Kit.fromAdb(i, HOOKS) ? i.getStringExtra("item") : null;
        if (key != null) {
            final Xtream.Item found = db.byKey(key), x = allowed(found);
            // From a channel's tile on the home screen: the player tunes to it, Up and Down step through the
            // other channels on the home screen, and Back from the player goes back to the home screen.
            final boolean tune = i.getBooleanExtra("tune", false);
            List<Xtream.Item> around = null;
            if (tune) {
                around = new ArrayList<>();
                for (String[] ch : HomeChannels.list(this)) {
                    Xtream.Item c = allowed(db.byKey(ch[0]));
                    if (c != null) around.add(c);
                }
            }
            final List<Xtream.Item> near = around;
            if (x != null) tunedFromHome = tune;              // only when a channel is actually tuned
            // From the home screen's Resume: the film (or the series' episode to watch next) plays at once from where
            // it was left, over its title page, so Back from the player lands on that page, as from Continue Watching.
            final boolean playNow = !tune && i.getBooleanExtra("play", false) && x != null && x.kind != Xtream.LIVE;
            i.removeExtra("play");                           // once: a screen made again later never starts it again
            // Opened for something (a title, a channel, a film to play): the welcome steps aside at once.
            if (x != null) main.post(this::welcomeReady);
            if (playNow) main.post(() -> {
                activate(x, null);
                if (x.kind == Xtream.SERIES) playSeries(x);
                else playFilm(x, false);
            });
            else if (x != null) main.post(() -> activate(x, near));
            else if (found != null) notice("That isn't in this profile's lists");
            else if (tune) notice("That channel is no longer in your provider's list");
        }
        // The Sports page's "Your teams" pill, when this screen was not already open (onNewIntent handles the rest).
        if ("teams".equals(i.getStringExtra("sports_open")) ) {
            i.removeExtra("sports_open");
            main.post(() -> {
                welcomeReady();
                go(this::teamsPage);
            });
        }
        // A search from the home screen: an ordinary start, from this app itself.
        final String find = i.getStringExtra("find");
        if (find != null) {
            lastSearch = find;
            main.postDelayed(() -> {
                stack.clear();
                tab = SEARCH;
                current = this::tabs;
                rebuild();
            }, 600);
        }
        // Everything below is for testing from a computer, and only through the IptvHooks door.
        if (!Kit.fromAdb(i, HOOKS)) return;
        // `--es focustext "words"`: stands on the row or tile with these words (for quick screenshots).
        final String focusWords = i.getStringExtra("focustext");
        if (focusWords != null) Kit.focusTextSoon(this, focusWords);
        // `--ei newest 1` (or 2): what a Home row's See all does for films (or series), for checking from a computer.
        final int newestOf = i.getIntExtra("newest", -1);
        if (newestOf == Xtream.MOVIES || newestOf == Xtream.SERIES) main.postDelayed(() -> {
            if (stack.isEmpty() && content != null) newest(newestOf);
        }, 1500);
        // For test runs from a computer, so that no test needs a guessed key press:
        //   --es snapshot save|restore   keeps the settings a test may disturb, and puts them back (never the account)
        //   --es menu sort|filter|category|version   opens that drop-down on the screen in front
        //   --ei pick N                   chooses row N of the open drop-down;  --ez closemenu true  closes it
        //   --es transfer receive|send            opens that screen
        //   --es transfer receive_test --es code N   waits for a test stand-in only (a real setup is refused); N is
        //                                            eight digits (this TV's address part is added) or all eleven
        //   --es transfer send_test --es code N      sends a test stand-in (nothing of the owner's) to the TV whose
        //                                            eleven-digit code is N (the last three: its address's last part)
        final String move = i.getStringExtra("transfer"), moveCode = i.getStringExtra("code");
        if ("receive".equals(move)) main.post(() -> go(this::receiveSetup));
        if ("send".equals(move)) main.post(() -> go(this::sendSetup));
        if ("receive_test".equals(move) && moveCode != null) {
            String full = moveCode.length() == 8 ? Transfer.withHost(moveCode, LocalAdb.wifiAddress(this)) : moveCode;
            boolean on = full != null && Transfer.waitFor(full, true, setup -> {
                Log.i("UiAudit", "transfer: test stand-in received and unlocked");
                return true;
            }, timedOut -> Log.i("UiAudit", "transfer: " + (timedOut ? "ten minutes passed" : "twenty tries used") + ", waiting stopped"));
            Log.i("UiAudit", "transfer: waiting for a test stand-in: " + on);
        }
        if ("send_test".equals(move) && moveCode != null) Ui.work(() -> {
            try {
                String wrong = Transfer.send(this, moveCode, Transfer.pack(this, true));
                Log.i("UiAudit", "transfer: test stand-in " + (wrong == null ? "accepted by the other side" : "not delivered: " + wrong));
            } catch (Exception e) {
                Log.i("UiAudit", "transfer: test send failed: " + e.getClass().getSimpleName());
            }
        });
        // `--es forget kind:id` takes one title out of Continue Watching (to undo a test's playback).
        if (i.getStringExtra("forget") != null) {
            IptvStore.forget(this, i.getStringExtra("forget"));
            Log.i("UiAudit", "forgotten: " + i.getStringExtra("forget"));
        }
        final String snap = i.getStringExtra("snapshot");
        if (snap != null) snapshot("restore".equals(snap));
        final String which = i.getStringExtra("menu");
        if (which != null) main.postDelayed(() -> {
            Runnable open = "sort".equals(which) ? openSort : "filter".equals(which) ? openFilter : "category".equals(which) ? openCategory
                    : "version".equals(which) ? openVersion : null;
            Log.i("UiAudit", "menu " + which + (open == null ? ": not on this screen" : ": opened"));
            if (open != null) open.run();
        }, 300);
        final int pickRow = i.getIntExtra("pick", -1);
        if (pickRow >= 0) main.postDelayed(() -> {
            boolean can = menuView != null && pickRow < menuRows.size();
            Log.i("UiAudit", "pick " + pickRow + (can ? ": chosen" : ": no such row"));
            if (can) menuRows.get(pickRow).performClick();
        }, 300);
        if (i.getBooleanExtra("closemenu", false)) main.post(this::closeMenu);
        if (i.getBooleanExtra("score_alert", false)) Ui.work(() -> {          // for checking: how an alert looks
            final List<Sports.Game> gs = Sports.load(getApplicationContext());
            if (!gs.isEmpty()) main.postDelayed(() -> scoreAlert(gs.get(0), "Score"), 1500);
        });
        final int section = i.getIntExtra("section", -1);
        // 0 Live TV, 1 Movies, 2 Series, 3 Search, 4 Settings (numbers kept as they were before the Guide tab);
        // 5 opens the Guide. Guide and Sports are their own pages, never a tab here.
        if (find == null && section == 5) main.postDelayed(this::openGuide, 600);
        if (find == null && section >= 0 && section <= 4) {
            main.postDelayed(() -> {
                stack.clear();
                tab = section <= 2 ? tabOf(section) : section == 3 ? SEARCH : SETTINGS;
                current = this::tabs;
                rebuild();
            }, 600);
        }
    }

    /** Opened by a channel's tile on the home screen: once the player closes, so does this, back to the home screen. */
    private boolean tunedFromHome;

    @Override
    protected void onResume() {
        super.onResume();
        if (Bedtime.now(this)) {               // a child's profile past its bedtime: back to Home, which asks who's watching
            finish();
            return;
        }
        if (tunedFromHome && returning) {
            tunedFromHome = false;
            returning = false;
            finish();
            return;
        }
        if (profileChanged()) returning = false;                                      // drawn afresh for the new profile
        else if (receiveLeft && current != null && root.getChildCount() > 0) rebuild();   // the Receive screen waits again, with a new code
        receiveLeft = false;
        if (current != null && root.getChildCount() > 0 && returning) redrawAfterPlayer();       // back from the player: progress has moved
        returning = false;
        fillScores();
        inFront = true;
        main.removeCallbacks(watch);
        main.post(watch);
        Reminders.inFront(this);
        main.removeCallbacks(sportsWatch);
        main.postDelayed(sportsWatch, 3000);
        // A new day since these screens were last in front: the backdrop is drawn again with or without the wash.
        boolean hadHoliday = holiday != null;
        if (readHoliday() && (hadHoliday || holiday != null) && current != null && root.getChildCount() > 0 && stack.isEmpty()
                && menuView == null) rebuild();
        if (holiday != null && !greeted) {
            final Holidays.Day day = holiday;
            // A moment after the screen is up, and only if it still is (a tile that went straight to the player
            // keeps the greeting for the next time the screens show).
            main.postDelayed(() -> {
                if (!inFront || isFinishing() || greeted || holiday != day) return;
                greeted = true;
                notice(day.greeting);
            }, 900);
        }
    }

    /**
     * Back from the player: the screen is drawn again (progress has moved) as Back from a page draws it, so a
     * library's list keeps the selector on what was played, not on its categories.
     */
    private void redrawAfterPlayer() {
        if (refreshContinue()) return;
        backing = true;
        try {
            rebuild();
        } finally {
            backing = false;
        }
    }

    /** The profile these screens were drawn for (its id); another one chosen meanwhile means they are redrawn. */
    private String drawnFor;

    /**
     * True when the profile changed since these screens were last in front (on the home screen, with IPTV left
     * open behind it): they are drawn again from the tabs for the new one, in its colour, with nothing of the
     * last person's pages or search left. A child's profile thereby gets its filters at once.
     */
    private boolean profileChanged() {
        String who = Profiles.current(this)[0];
        Charts.kid = Profiles.kid(this);          // the recommendations follow the profile even when the home screen is not running
        if (drawnFor == null || who.equals(drawnFor)) {
            drawnFor = who;
            return false;
        }
        drawnFor = who;
        Ui.FOCUS = Extras.themeColor(Profiles.prefs(this));
        lastSearch = "";
        for (int k = 0; k < 3; k++) sectionSearch[k] = "";
        // The last profile's teams and games are not shown to the next one (a child's profile above all).
        lastGames = null;
        lastBig = null;
        bigShown = null;
        gameWords.clear();
        alertSeen.clear();
        lastSportsAt = 0;
        if (current == null || root.getChildCount() == 0 || !Xtream.signedIn(this)) return false;
        stack.clear();
        leftOn.clear();
        current = this::tabs;
        rebuild();
        return true;
    }

    @Override
    protected void onPause() {
        filling = false;
        inFront = false;
        Reminders.gone(this);
        trailerAsk++;                    // a trailer still being looked up never opens after leaving
        main.removeCallbacks(sportsWatch);
        stopPreview();
        breathStop(null);                // no breathing behind the player
        super.onPause();
    }

    /** The Receive screen is showing and waiting for a setup (see receiveSetup). */
    private boolean receiving;
    /** It was left by Home or another app: its wait was stopped, and a new code is made on return. */
    private boolean receiveLeft;

    @Override
    protected void onStop() {
        main.removeCallbacks(watch);          // its half-second look at the refresh stops while another app or the player is in front
        // A TV accepts nothing unless its receive screen is in front: a send that came later would replace the
        // account behind whatever is playing.
        if (receiving) {
            stopReceiving();
            receiveLeft = true;
        }
        // The player (or another screen) is in front: the pictures in memory drop to a quarter. The ones on this
        // screen stay drawn in their views, so coming back shows them at once.
        IptvStore.trimForPlayer();
        super.onStop();
    }

    private boolean returning;
    /** Today's holiday, if it is one and the extra is on; its greeting is said once, when the screens first show. */
    private Holidays.Day holiday;
    private boolean greeted;
    private int holidayStamp;

    // ---- Sport: one watcher for the whole app (never over a video: the player is a screen of its own) ----------

    /** What each tracked game's alert last saw (`Sports.alertKey`), so a change can be told; the first look tells nothing. */
    private final java.util.Map<String, String> alertSeen = new java.util.HashMap<>();
    /** Between onResume and onPause. */
    private boolean inFront;
    private View scoreNote;
    /** Home's two places for games while Home is showing, and the Home they belong to. */
    private LinearLayout homeTrack, homeTeams, homeBig;
    private int homeGen = -1;

    /**
     * Every minute while a followed team's game is on (or about to start), else every five: fetches the games, tells
     * the tracked ones' changes in a small note, and keeps Home's Tracking and Your Teams rows current.
     */
    private final Runnable sportsWatch = new Runnable() {
        @Override
        public void run() {
            main.removeCallbacks(this);
            final SharedPreferences p = Profiles.prefs(IptvActivity.this);
            if (!p.getBoolean("sport_on", true)) {
                main.postDelayed(this, 5 * 60_000L);
                return;
            }
            // One fetch at a time: a Home built (or a return) while one is under way asks again a little later.
            if (sportsBusy) {
                main.postDelayed(this, 5000);
                return;
            }
            sportsBusy = true;
            lastSportsAt = android.os.SystemClock.uptimeMillis();
            final Runnable again = this;
            // The big leagues and Formula 1 only for Home, where their row is.
            final boolean wantBig = tab == HOME && stack.isEmpty();
            final long[] next = {5 * 60_000L};
            Ui.work(() -> {
                List<Sports.Game> got;
                try {
                    got = Sports.load(getApplicationContext());
                } catch (Exception e) {
                    Log.w("Sports", "load failed: " + e.getClass().getSimpleName());
                    got = null;
                }
                final List<Sports.Game> games = got;
                GuideData.noteGames(games);           // for the Guide's details and the search's ON TV row
                // The followed teams first (their alerts and rows never wait for the big leagues), then the last row.
                main.post(() -> {
                    if (isFinishing() || !inFront) return;
                    if (games != null) {
                        java.util.Set<String> tracked = Sports.trackedIds(p, games);
                        for (Sports.Game g : games) {
                            // Also a game past its listed start but not begun yet (a late kick-off), so its start is told;
                            // and one on whose score is stale (ESPN not answering): asked again soon, not in five minutes.
                            if (g.playing() || Sports.aboutToStart(g, System.currentTimeMillis())) next[0] = 60_000L;
                            // A game that was tracked stays watched until its end, so its Final is told.
                            if (!tracked.contains(g.id) && !(g.done() && alertSeen.containsKey(g.id))) {
                                alertSeen.remove(g.id);
                                continue;
                            }
                            String key = Sports.alertKey(g), was = alertSeen.put(g.id, key);
                            if (was != null && !was.equals(key)) {
                                String head = Sports.alertHead(was, key);
                                scoreAlert(g, head);
                                // The game chosen with Track has begun: tune to it, unless something plays or a
                                // child is watching (Settings: "Tune to tracked games"). Once per game.
                                if ("Started".equals(head) && g.id.equals(Sports.tracked(p)) && Extras.on(p, "x_autotune")
                                        && !Profiles.kid(IptvActivity.this) && !Updater.busy(IptvActivity.this) && hasWindowFocus() && autoTuned.add(g.id))
                                    startTune(g);
                            }
                        }
                        showGames(games, tracked);
                    }
                });
                List<Sports.Game> gotBig = null;
                if (wantBig) {
                    try {
                        gotBig = Sports.loadBig(getApplicationContext());
                    } catch (Exception e) {
                        Log.w("Sports", "big load failed: " + e.getClass().getSimpleName());
                    }
                }
                final List<Sports.Game> big = gotBig;
                GuideData.noteGames(big);
                main.post(() -> {
                    sportsBusy = false;
                    if (isFinishing() || !inFront) return;          // left meanwhile: onResume starts it again
                    if (big != null) {
                        // A big-league game on now, with Home showing: its score on the last row a minute old at most
                        // (its board is read again only then).
                        if (tab == HOME && stack.isEmpty()) for (Sports.Game g : big) if (g.playing()) next[0] = 60_000L;
                        showBig(big);
                    }
                    main.postDelayed(again, next[0]);
                });
            });
        }
    };

    /** A fetch of the games is under way (main thread only). */
    private boolean sportsBusy;
    /** When the last fetch of the games began (uptime ms; 0 for none): a Home drawn again within a minute of it does not ask again. */
    private long lastSportsAt;

    /** A small note at the lower right for six seconds: "SCORE · Tennessee 21 – 14 Louisville · 2nd 4:12". */
    /** Games already tuned to by themselves at their start: never twice. */
    private final java.util.Set<String> autoTuned = new java.util.HashSet<>();
    /** The "switching in 10" card while it counts; null otherwise. */
    private TextView tuneNote;
    private Runnable tuneTick;

    /** Counts ten seconds on a card at the bottom, then plays the game. Back stays; OK goes now. */
    private Sports.Game currentTuneGame;

    private void startTune(final Sports.Game g) {
        cancelTune();
        currentTuneGame = g;
        final TextView n = text("", 15, 0xFFFFFFFF);
        n.setPadding(px(22), px(14), px(22), px(14));
        n.setBackground(Frost.panel(n, px(16)));
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setMaxWidth(px(760));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = px(40);
        root.addView(n, lp);
        tuneNote = n;
        final int[] left = {10};
        tuneTick = new Runnable() {
            @Override
            public void run() {
                if (tuneNote != n) return;
                if (left[0] <= 0 || isFinishing()) {
                    goTune(g);
                    return;
                }
                n.setText(Sports.gameName(g) + " is starting   \u00B7   Switching in " + left[0] + "   \u00B7   Back to stay");
                left[0]--;
                main.postDelayed(this, 1000);
            }
        };
        tuneTick.run();
    }

    private void goTune(Sports.Game g) {
        cancelTune();
        if (Updater.busy(this) || isFinishing()) return;     // something began playing meanwhile
        IptvPlayer.autoTunedAt = android.os.SystemClock.uptimeMillis();
        Sports.watch(this, g, this::notice);
    }

    private void cancelTune() {
        if (tuneTick != null) main.removeCallbacks(tuneTick);
        tuneTick = null;
        if (tuneNote != null) root.removeView(tuneNote);
        tuneNote = null;
    }

    private void scoreAlert(Sports.Game g, String head) {
        if (scoreNote != null) root.removeView(scoreNote);
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(20), px(12), px(22), px(12));
        n.setBackground(Frost.panel(n, px(16)));
        TextView k = text((g.live() ? "\u25CF  " : "") + head.toUpperCase(Locale.US) + "   \u00B7   " + g.leagueName.toUpperCase(Locale.US), 10,
                g.live() ? LIVE_RED : 0xB3FFFFFF);
        k.setLetterSpacing(0.1f);
        n.addView(k);
        // The two teams with their logos, as on the game cards: [logo] Away 21 – 14 Home [logo].
        boolean scored = g.live() || g.done();
        LinearLayout m = new LinearLayout(this);
        m.setGravity(Gravity.CENTER_VERTICAL);
        m.setPadding(0, px(6), 0, 0);
        m.addView(teamMark(g.away, 22));
        TextView mid = text(scored ? g.away.name + "  " + g.away.score + "  \u2013  " + g.home.score + "  " + g.home.name
                : g.away.name + "  at  " + g.home.name, 16, 0xFFFFFFFF);
        mid.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mid.setPadding(px(10), 0, px(10), 0);
        m.addView(mid);
        m.addView(teamMark(g.home, 22));
        n.addView(m);
        TextView d = text(Sports.when(g) + (g.channel != null ? "   \u00B7   " + g.channel.name : !g.app.isEmpty() ? "   \u00B7   " + g.app : ""), 12, 0xB3FFFFFF);
        d.setPadding(0, px(2), 0, 0);
        n.addView(d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, px(40), px(30));
        root.addView(n, lp);
        scoreNote = n;
        n.setAlpha(0f);
        n.setTranslationX(px(30));
        n.animate().alpha(1f).translationX(0f).setDuration(Ui.REVEAL_MS).start();
        main.postDelayed(() -> {
            if (scoreNote == n) n.animate().alpha(0f).setDuration(Ui.REVEAL_MS).withEndAction(() -> root.removeView(n)).start();
        }, 6000);
    }

    /** Every half second while lists are being fetched: how far it has got, and a redraw when it finishes. */
    private boolean wasBusy;
    /** The lists finished while a drop-down was open: drawn again once it closes (the old rows point at deleted ones). */
    private boolean redrawDue;
    /** IptvDb.replaced as last seen by `watch`, per library. */
    /** The tab that was drawn again for its library landing during the refresh now running; -1 for none. */
    private int drawnForRefresh = -1;
    /** Some library was replaced during the refresh now running: only then is there anything new to draw at its end. */
    private boolean changedThisRefresh;
    private final int[] seenReplaced = {IptvDb.replaced.get(0), IptvDb.replaced.get(1), IptvDb.replaced.get(2)};
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (statusLine != null) statusLine.setText(Xtream.busy ? Xtream.status : "");
            if (statusBar != null) {
                ((View) statusBar.getParent()).setVisibility(View.GONE);
                LinearLayout.LayoutParams fl = (LinearLayout.LayoutParams) statusBar.getChildAt(0).getLayoutParams();
                fl.weight = Math.max(0.02f, Math.min(1f, Xtream.progress));
                statusBar.getChildAt(0).setLayoutParams(fl);
            }
            // A library that has just been replaced: the list on its own tab holds row numbers that no longer exist
            // (blank places, a channel that plays alone), so that tab is drawn again as soon as its library lands,
            // not only when all three are done. Home holds no such list: it waits for the end, as before.
            boolean landed = false;
            for (int k = 0; k < 3; k++) {
                int n = IptvDb.replaced.get(k);
                if (n != seenReplaced[k]) {
                    seenReplaced[k] = n;
                    changedThisRefresh = true;
                    if (tab == tabOf(k)) landed = true;
                }
            }
            if (landed) drawnForRefresh = tab;
            boolean done = wasBusy && !Xtream.busy;
            // At the end everything is drawn once more, unless this tab was already drawn with its new list (a
            // second redraw would only take the selector back to the start again). A refresh that brought nothing
            // new (the provider or the network down) draws nothing: the screen keeps its selector and its preview,
            // and the notice below says what went wrong.
            boolean again = landed || (done && changedThisRefresh && drawnForRefresh != tab);
            if (done) {
                drawnForRefresh = -1;
                changedThisRefresh = false;
            }
            // Not while something is being typed (the Search tab keeps what is there) or a page is open over the
            // tabs (Back draws the tab afresh).
            // Signed out meanwhile: the sign-in screen is left as it is (what was typed in it stays), and nothing is said.
            if (!Xtream.signedIn(IptvActivity.this)) again = done = false;
            // Nor while a phone is typing into the Search tab (Type on phone): the words would land in a box that is gone.
            if (again && stack.isEmpty() && current != null && !(root.findFocus() instanceof EditText) && !PhoneType.showing()) redrawDue = true;
            // A drop-down only puts it off until it closes. Behind the player nothing is drawn: coming back does it.
            if (redrawDue && inFront && stack.isEmpty() && current != null && menuView == null && navView == null
                    && !(root.findFocus() instanceof EditText)) {
                // Drawn again with the selector where it was, not thrown back to the top of the screen.
                String was = identity(root.findFocus());
                backing = true;
                rebuild();
                backing = false;
                returnTo(was);
            }
            // Said after the redraw, which clears the screen (said before it, the line was wiped at once).
            // How it ended (what the lists hold now, or what went wrong) is said by the pill at the top (RefreshPill).
            wasBusy = Xtream.busy;
            main.postDelayed(this, 500);
        }
    };

    /** The welcome's picture is the recommended title's own (so its name is on screen), not a stand-in. */
    private volatile boolean welcomeOwnPicture = true;

    /** A drop-down or the menu of screens is open: OK there chooses in it, not a reminder's channel. */
    @Override
    public boolean choosing() {
        return menuView != null || navView != null;
    }

    /** Two titles that are the same one: case, the year in brackets and punctuation aside. */
    static boolean same(String a, String b) {
        if (a == null || b == null) return false;
        String x = a.replaceAll("\\(\\d{4}\\)", "").replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.US);
        String y = b.replaceAll("\\(\\d{4}\\)", "").replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.US);
        return !x.isEmpty() && x.equals(y);
    }

    /** Refresh lists now, from Settings or the menu of screens. The pill at the top shows it working and how it ends. */
    private void startRefresh() {
        if (Xtream.busy && Xtream.kindsNow == 0b111) {
            notice("Already refreshing: " + Math.round(Xtream.progress * 100) + "% done");
            return;
        }
        if (Xtream.busy) notice("Refreshing all the lists as soon as the live channels are in");
        if (!Xtream.signedIn(this)) {
            notice("Sign in first: Settings, Account");
            return;
        }
        Xtream.refresh(getApplicationContext(), false, null);
    }

    @Override
    protected void onDestroy() {
        UiAudit.detach(this);
        lookups.shutdownNow();
        pageReader.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ---- the screen stack ------------------------------------------------------------------------------

    /** For each screen left by going deeper: what was selected on it, so Back returns to that very thing. */
    private final java.util.Map<Runnable, String> leftOn = new java.util.IdentityHashMap<>();

    /** A selected thing's identity on its screen: the words it shows (a card's name, a button's label). */
    private static String identity(View v) {
        if (v == null) return null;
        StringBuilder b = new StringBuilder();
        collectWords(v, b);
        return b.length() == 0 ? null : b.toString();
    }

    private static void collectWords(View v, StringBuilder b) {
        if (b.length() > 120) return;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.length() > 0) b.append(t).append('|');
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectWords(g.getChildAt(i), b);
        }
    }

    /** Finds the focusable thing on screen that shows these words. */
    private View findIdentity(View in, String want) {
        if (in == null || want == null || in.getVisibility() != View.VISIBLE) return null;
        if (in.isFocusable() && want.equals(identity(in))) return in;
        if (in instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) in;
            for (int i = 0; i < g.getChildCount(); i++) {
                View got = findIdentity(g.getChildAt(i), want);
                if (got != null) return got;
            }
        }
        return null;
    }

    /**
     * Back returns to exactly what was selected before going deeper. Screens such as Home fill in over a moment,
     * so this looks again a few times, and gives up as soon as the viewer has moved the selector themselves.
     */
    private void returnTo(final String want) {
        if (want == null) return;
        final int mine = gen;
        final boolean[] done = {false};
        // Looked for every 40 ms: at set moments (120, 300, 600 ms...) the selector waited for the next one after
        // its place was already there, up to half a second with nothing selected.
        for (long wait = 0; wait <= 2400; wait += wait < 800 ? 40 : 200) {
            main.postDelayed(() -> {
                if (done[0] || mine != gen) return;
                View now = root.findFocus();
                if (now != null && want.equals(identity(now))) {
                    navLog("selector back (was there)");
                    done[0] = true;
                    return;
                }
                // Only where the screen put the selector by itself (its first thing, the menu bubble, nowhere):
                // anything else means the viewer has moved on, and is left alone.
                if (now != null && now != capsule && !"first".equals(now.getTag())) {
                    done[0] = true;
                    return;
                }
                View v = findIdentity(root, want);
                if (v != null) {
                    v.requestFocus();
                    navLog("selector back");
                    done[0] = true;
                }
            }, wait);
        }
    }

    private void go(Runnable screen) {
        if (current != null) {
            stack.add(current);
            leftOn.put(current, identity(root.findFocus()));
        }
        current = screen;
        rebuild();
        arrive(1);
    }

    /**
     * A screen's entrance: it fades in while settling a short way, from the right when going deeper and from
     * the left when coming back, so a change of screen reads as a movement, not a cut.
     */
    private void arrive(int direction) {
        for (int i = 2; i < root.getChildCount(); i++) {              // everything above the picture and its shade
            View v = root.getChildAt(i);
            if ("stage".equals(v.getTag())) continue;
            v.setAlpha(0.25f);                // never fully gone: a change of screen should not blink
            v.setTranslationX(direction * px(28));
            v.animate().alpha(1f).translationX(0f).setDuration(Ui.MOVE_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                    .withEndAction(() -> Frost.refreshGlass(v)).start();
        }
    }

    private void rebuild() {
        redrawDue = false;
        gen++;
        if (menuView != null) {                  // a drop-down of the old screen must not keep taking the keys
            menuView = null;
            menuRows.clear();
        }
        menuBack = null;
        stopPreview();
        previewFrame = null;
        stopReceiving();
        sectionBack = null;
        openSort = openFilter = openCategory = openVersion = null;
        titleFill = null;
        titleEpisodes = null;
        titleWide = null;
        avRefresh = null;                        // the last title page's tag refresh and side list are not kept
        sideList = null;
        heads.clear();
        root.removeAllViews();
        noticeView = null;
        statusLine = null;
        statusBar = null;
        content = null;
        capsule = null;
        capHost = null;
        navView = null;
        addBackdrop();
        current.run();
        View first = root.findViewWithTag("first");
        if (first != null) first.requestFocus();
        // A screen whose list fills in a moment later: the capsule holds the selection until it has.
        if (root.findFocus() == null && capsule != null) focusFirstSoon();
    }

    /** The home screen's picture, blurred, under a shade deep enough that any wallpaper stays quiet behind text. */
    private void addBackdrop() {
        View picture = new View(this);
        try {
            picture.setBackground(Frost.page(picture));
        } catch (Throwable ignored) {
        }
        root.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        // On a holiday (an extra) the day's two colours lie faintly over the shade, in two corners. Here, and not
        // on the root: the picture above covers the root's own background entirely.
        if (holiday == null) shade.setBackgroundColor(0x4D06060A);
        else shade.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.ColorDrawable(0x4D06060A), Holidays.wash(holiday)}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
    }

    /**
     * Works out whether today is a holiday. These screens stay alive for days, so it is asked again each time they
     * come to the front. True when the day has changed since it was last asked.
     */
    private boolean readHoliday() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int stamp = c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR);
        Holidays.Day now = Extras.on(Profiles.prefs(this), "x_holidays") && !Profiles.kid(this) ? Holidays.on(c) : null;
        boolean newDay = stamp != holidayStamp;
        holidayStamp = stamp;
        if (newDay) greeted = false;
        holiday = now;
        return newDay;
    }

    @Override
    public void onBackPressed() {
        if (menuView != null) {
            Runnable back = menuBack;
            closeMenu();
            if (back != null) back.run();
            return;
        }
        // Deep in a long page (a title, Home, Settings), Back first returns to its top.
        if (!stack.isEmpty() || tab == HOME || tab == SETTINGS || tab == SEARCH) {
            View scope = stack.isEmpty() && content != null ? content : root;
            ScrollView sc = findScroll(scope);
            if (sc != null && sc.getScrollY() > px(80)) {
                glidePage(sc, 0);
                View first = scope.findViewWithTag("first");
                if (first != null) first.requestFocus();
                return;
            }
        }
        if (!stack.isEmpty()) {
            current = stack.remove(stack.size() - 1);
            navAt = android.os.SystemClock.uptimeMillis();
            backing = true;
            rebuild();
            backing = false;
            navLog("screen built");
            arrive(-1);
            returnTo(leftOn.remove(current));
            return;
        }
        if (sectionBack != null && sectionBack.getAsBoolean()) return;
        // On a screen's own level, Back opens the menu of screens; Back on the menu goes Home (see dispatchKeyEvent).
        if (navView == null && capsule != null && capsule.isAttachedToWindow()) openNav();
        else finish();
    }

    // ---- small pieces ----------------------------------------------------------------------------------

    private int px(float dp) {
        return (int) (dp * d);
    }

    private TextView text(String s, int sp, int color) {
        return Kit.text(this, s, sp, color);
    }

    private GradientDrawable shape(float radiusDp, int fill, int rim) {
        return Kit.shape(this, radiusDp, fill, rim);
    }

    private static final int INK = Ui.INK, INK_SOFT = Ui.INK_SOFT;

    /**
     * What is selected, as on an Apple TV: it turns white and its words turn dark, so there is never a doubt
     * where the selector is. Everything else stays quiet glass.
     *
     * The rule, kept in one place: every view given this background is remembered, and before each frame is
     * drawn (keepInk) each one still wearing it has all its words, marks and scores made dark, whatever set
     * their colours and whenever; each one that has lost it gets its own colours back. So no order of calls,
     * late arrival or repaint can leave light words on white.
     */
    private android.graphics.drawable.Drawable lit(View v, float radiusDp, int glow) {
        return Ui.select(v, radiusDp < 0 ? px(200) : px(radiusDp));
    }

    // ---- Apple TV pieces: the wide Play, round buttons, badges, faces, still cards, row headings --------------

    /** Time left in the short form Apple uses: 3m, 1h 12m. */
    static String shortLeft(long ms) {
        long min = Math.max(1, Math.round(ms / 60000.0));
        return min >= 60 ? min / 60 + "h" + (min % 60 == 0 ? "" : " " + min % 60 + "m") : min + "m";
    }

    /** The one wide button of a title: a play mark, how far along when begun, and a few words. */
    private LinearLayout playButton(String label, float done, final Runnable press) {
        final LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(px(22), 0, px(26), 0);
        b.setFocusable(true);
        b.setClickable(true);
        b.setBackground(idle(b, -1));
        setPlay(b, label, done);
        b.setOnFocusChangeListener((v, f) -> {
            b.setBackground(f ? lit(b, -1, Ui.FOCUS) : idle(b, -1));
            b.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        b.setOnClickListener(v -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(46));
        lp.setMarginEnd(px(14));
        b.setLayoutParams(lp);
        return b;
    }

    /** Fills (or refills) the wide Play button's mark, line and words. */
    private void setPlay(LinearLayout b, String label, float done) {
        b.removeAllViews();
        ImageView mark = new ImageView(this);
        mark.setImageDrawable(new Glyph(Glyph.PLAY, 0xFFFFFFFF));
        b.addView(mark, new LinearLayout.LayoutParams(px(18), px(18)));
        if (done > 0f) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(34), px(4));
            ll.setMarginStart(px(8));
            b.addView(new Line(this, done), ll);
        }
        TextView t = text(label, 15, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setPadding(px(10), 0, 0, 0);
        b.addView(t);
        if (b.getBackground() instanceof Ui.Lit) Ui.ink(b);
    }

    /** A round button with a drawn mark; its name shows in `hint` while it is selected. */
    private FrameLayout roundButton(int glyph, String name, final TextView hint, final Runnable press) {
        final FrameLayout b = new FrameLayout(this);
        b.setFocusable(true);
        b.setClickable(true);
        b.setBackground(idle(b, -1));
        ImageView im = new ImageView(this);
        b.addView(im, new FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER));
        setRound(b, glyph, name, hint);
        b.setOnFocusChangeListener((v, f) -> {
            b.setBackground(f ? lit(b, -1, Ui.FOCUS) : idle(b, -1));
            b.animate().scaleX(f ? 1.1f : 1f).scaleY(f ? 1.1f : 1f).setDuration(Ui.FOCUS_MS).start();
            if (hint == null) return;
            if (f) hint.setText(b.getContentDescription());
            else if (TextUtils.equals(hint.getText(), b.getContentDescription())) hint.setText(" ");
        });
        b.setOnClickListener(v -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(46), px(46));
        lp.setMarginEnd(px(12));
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * A round button with its name always written under it (so the marks are seen and used): returns the
     * column to put in a row. The circle inside is what is selected.
     */
    private LinearLayout captioned(final FrameLayout b) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        b.setLayoutParams(new LinearLayout.LayoutParams(px(46), px(46)));
        col.addView(b);
        final TextView caption = text(String.valueOf(b.getContentDescription()), 11, 0x99FFFFFF);
        caption.setGravity(Gravity.CENTER_HORIZONTAL);
        caption.setMaxLines(2);
        caption.setEllipsize(TextUtils.TruncateAt.END);              // never wider than its column
        caption.setPadding(0, px(7), 0, 0);
        col.addView(caption, new LinearLayout.LayoutParams(px(70), -2));
        b.setTag(R.id.label, caption);
        final View.OnFocusChangeListener was = b.getOnFocusChangeListener();
        b.setOnFocusChangeListener((v, f) -> {
            if (was != null) was.onFocusChange(v, f);
            caption.setTextColor(f ? 0xFFFFFFFF : 0x99FFFFFF);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(4));
        col.setLayoutParams(lp);
        return col;
    }

    /** Changes a round button's mark and name (a heart filling in, a plus turning into a tick). */
    private void setRound(FrameLayout b, int glyph, String name, TextView hint) {
        if (b == null) return;
        Object cap = b.getTag(R.id.label);
        if (cap instanceof TextView) ((TextView) cap).setText(name);
        ImageView im = (ImageView) b.getChildAt(0);
        im.setImageDrawable(new Glyph(glyph, 0xFFFFFFFF));
        im.clearColorFilter();
        im.setTag(R.id.shine, null);                     // the selected look colours the new mark again
        if (b.getBackground() instanceof Ui.Lit) Ui.ink(b);
        boolean showing = hint != null && TextUtils.equals(hint.getText(), b.getContentDescription());
        b.setContentDescription(name);
        if (showing && b.isFocused()) hint.setText(name);
    }

    /** A person as a round face with their initials, their name under it, and a second line (Director). */
    private View personCircle(String who, String role, final Runnable press) {
        final LinearLayout v = Kit.face(this, who, role);
        final View ring = v.getChildAt(0);
        v.setFocusable(true);
        v.setClickable(true);
        v.setOnFocusChangeListener((x, f) -> {
            ring.setBackground(f ? lit(ring, -1, Ui.FOCUS) : null);      // a white ring round the face
            ring.animate().scaleX(f ? 1.1f : 1f).scaleY(f ? 1.1f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        v.setOnClickListener(x -> press.run());
        return v;
    }

    /** The series whose episodes are on the page, so its name can be taken off the front of each episode's name. */
    private String seriesName = "";


    /** Row headings, each with the row it names: white while the selector is in that row, grey otherwise. */
    private final List<View[]> heads = new ArrayList<>();

    private TextView rowHeading(String words) {
        TextView h = text(words, 17, 0x80FFFFFF);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setPadding(0, px(22), 0, px(6));
        return h;
    }

    private void head(View heading, View row) {
        heads.add(new View[]{heading, row});
        shadeHeads();
    }

    private void shadeHeads() {
        View f = root == null ? null : root.findFocus();
        for (View[] h : heads) {
            boolean in = f != null && (f == h[1] || within(f, h[1]));
            ((TextView) h[0]).setTextColor(in ? 0xFFFFFFFF : 0x80FFFFFF);
        }
    }

    /** The same glass at rest: clear, a little milky, with a fine rim. */
    private android.graphics.drawable.Drawable idle(View v, float radiusDp) {
        // Neutral smoked glass: a little lighter at the top where light falls on it, a fine bright rim. It takes
        // no colour from the wallpaper, so a button reads the same on any picture.
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x30FFFFFF, 0x1CFFFFFF});
        g.setCornerRadius(radiusDp < 0 ? px(200) : px(radiusDp));
        g.setStroke(Math.max(1, px(0.75f)), 0x3DFFFFFF);
        return g;
    }

    // ---- Live TV: a preview, with sound, of the channel the selector rests on ---------------------------------

    private androidx.media3.exoplayer.ExoPlayer preview;
    private FrameLayout previewFrame;
    private android.view.TextureView previewPicture;
    private TextView previewSay;
    /** The list the preview belongs to: while the selector is in it, the preview may run. */
    private View previewKeep;
    private Xtream.Item previewFor;
    private final Runnable previewStart = this::startPreview;
    private final Runnable previewGaveUp = () -> {
        previewSays("Not responding right now");
        if (previewFor != null) markDeadNow(previewFor);
    };

    /** A channel whose preview failed is marked in the list for the rest of the day. */
    private void markDeadNow(Xtream.Item x) {
        if (IptvStore.dead(this, x.id)) return;
        IptvStore.markDead(this, x.id, true);
        refreshChannelRow(x);
    }

    /** Redraws the list row of a channel (its mark changed). */
    private void refreshChannelRow(Xtream.Item x) {
        // The row is rewritten in place (no rebind), so the selector stays where it is.
        for (java.util.Map.Entry<TextView, Xtream.Item> e : rowNames.entrySet()) {
            if (e.getValue() == null || !e.getValue().id.equals(x.id) || !e.getKey().isAttachedToWindow()) continue;
            boolean dead = IptvStore.dead(this, x.id);
            e.getKey().setText(x.name + (IptvStore.favourite(this, x.key()) ? "   \u2605" : "") + (dead ? "   \u00B7  not working today" : ""));
            e.getKey().setAlpha(dead ? 0.5f : 1f);
        }
    }

    /** Each channel row's name, with the channel it shows now, for rewriting one in place. */
    private final java.util.WeakHashMap<TextView, Xtream.Item> rowNames = new java.util.WeakHashMap<>();

    /** The box above the schedule where the preview shows: black, rounded, with a line of words over it. */
    private View previewBox() {
        previewFrame = new FrameLayout(this);
        previewFrame.setBackground(shape(14, 0xFF050507, 0x33FFFFFF));
        Kit.clip(previewFrame, px(14));
        previewPicture = new android.view.TextureView(this);
        previewPicture.setAlpha(0f);
        previewFrame.addView(previewPicture, new FrameLayout.LayoutParams(-1, -1));
        previewSay = text("Rest on a channel to see it", 12, 0x99FFFFFF);
        previewSay.setGravity(Gravity.CENTER);
        previewSay.setPadding(px(12), 0, px(12), 0);
        previewFrame.addView(previewSay, new FrameLayout.LayoutParams(-1, -1));
        return previewFrame;
    }

    /** The selector is on a channel: in a second, unless it moves on, the channel plays in the box. */
    private void previewSoon(Xtream.Item x) {
        if (previewFrame == null || !previewFrame.isAttachedToWindow()) return;
        previewKeep = (View) previewFrame.getParent().getParent();             // the whole section, list included
        main.removeCallbacks(previewStart);
        if (preview != null && previewFor != null && previewFor.id.equals(x.id)) return;   // same channel: its give-up timer keeps running
        main.removeCallbacks(previewGaveUp);
        releasePreview();
        previewFor = x;
        previewPicture.setAlpha(0f);
        previewSays("");
        main.postDelayed(previewStart, 1000);
    }

    private void startPreview() {
        if (previewFor == null || previewFrame == null || !previewFrame.isAttachedToWindow() || isFinishing()) return;
        previewSays("Tuning in…");
        androidx.media3.datasource.DefaultHttpDataSource.Factory http = new androidx.media3.datasource.DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true).setUserAgent("Mozilla/5.0 (Linux; Android 7.1) tvhome-iptv")
                .setConnectTimeoutMs(8000).setReadTimeoutMs(10000);
        preview = new androidx.media3.exoplayer.ExoPlayer.Builder(this)
                .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this)
                        .setDataSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, http))).build();
        preview.setVolume(0f);                   // with sound, faded in over a second once the picture shows
        preview.setVideoTextureView(previewPicture);
        final Xtream.Item x = previewFor;
        final boolean[] triedAlt = {false};
        preview.addListener(new androidx.media3.common.Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                main.removeCallbacks(previewGaveUp);
                previewSays("");
                previewPicture.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
                if (IptvStore.dead(IptvActivity.this, x.id)) {        // it works again: the mark goes
                    IptvStore.markDead(IptvActivity.this, x.id, false);
                    refreshChannelRow(x);
                }
                final androidx.media3.exoplayer.ExoPlayer pv = preview;
                android.animation.ValueAnimator up = android.animation.ValueAnimator.ofFloat(0f, 0.7f).setDuration(1000);
                up.addUpdateListener(an -> {
                    if (preview == pv && pv != null) pv.setVolume((Float) an.getAnimatedValue());
                });
                up.start();
            }

            @Override
            public void onPlayerError(@NonNull androidx.media3.common.PlaybackException error) {
                if (preview == null || previewFor != x) return;
                String alt = Xtream.url(IptvActivity.this, x, true);
                if (!triedAlt[0] && alt != null && !alt.isEmpty()) {         // the other address the provider gives
                    triedAlt[0] = true;
                    preview.setMediaItem(androidx.media3.common.MediaItem.fromUri(alt));
                    preview.prepare();
                    return;
                }
                main.removeCallbacks(previewGaveUp);
                previewSays("Not working right now");
                markDeadNow(x);
            }
        });
        preview.setMediaItem(androidx.media3.common.MediaItem.fromUri(Xtream.url(this, x, false)));
        preview.prepare();
        preview.play();
        main.postDelayed(previewGaveUp, 8000);
    }

    private void previewSays(String words) {
        if (previewSay == null) return;
        previewSay.setText(words);
        previewSay.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void releasePreview() {
        main.removeCallbacks(previewGaveUp);
        if (preview != null) {
            preview.release();
            preview = null;
        }
    }

    /** Stops the preview and lets go of the provider's connection. */
    private void stopPreview() {
        main.removeCallbacks(previewStart);
        releasePreview();
        previewFor = null;
        if (previewPicture != null) previewPicture.setAlpha(0f);
        previewSays(previewFrame != null ? "Rest on a channel to see it" : "");
    }

    // ---- the shortcut line: what the Menu button does on the thing selected, shown small at the bottom -------

    /** What Menu does on each selectable thing that has a shortcut (a favourite, a removal), as words. */
    private final java.util.WeakHashMap<View, java.util.function.Supplier<String>> tips = new java.util.WeakHashMap<>();
    private LinearLayout tipView;
    private final Runnable tipAway = () -> {
        if (tipView != null) tipView.animate().alpha(0f).setDuration(400).start();
    };
    private TextView tipWords;

    /** `v` has a Menu shortcut, described by `words` (asked each time, so it can say Add or Remove). */
    private void tip(View v, java.util.function.Supplier<String> words) {
        tips.put(v, words);
        if (v.isFocused()) showTip(v);
    }

    /** Shows the shortcut of the thing selected, at the bottom right; hides it when that thing has none. */
    private void showTip(View now) {
        java.util.function.Supplier<String> w = now == null || menuView != null || navView != null || tipCovered(now) ? null : tips.get(now);
        if (tipView == null) {
            if (w == null) return;
            tipView = new LinearLayout(this);
            tipView.setGravity(Gravity.CENTER_VERTICAL);
            tipView.setPadding(px(12), px(6), px(16), px(6));
            tipView.setBackground(shape(-1, 0xD91C1C22, 0x33FFFFFF));
            ImageView k = new ImageView(this);
            k.setImageDrawable(new Glyph(Glyph.KEY_MENU, 0xFFFFFFFF));
            tipView.addView(k, new LinearLayout.LayoutParams(px(18), px(18)));
            tipWords = text("", 12, 0xF2FFFFFF);
            tipWords.setPadding(px(8), 0, 0, 0);
            tipView.addView(tipWords);
            // Top centre, level with the menu bubble: empty on every page (at the bottom right it sat over Live
            // TV's schedule card; at the top right over Home's Language button). It fades after a few seconds,
            // so on a scrolled page it does not stay over the titles.
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.setMargins(0, px(26), 0, 0);
            ((FrameLayout) findViewById(android.R.id.content)).addView(tipView, lp);
            tipView.setAlpha(0f);
        }
        if (w != null) {
            tipWords.setText(w.get());
            placeTip();
        }
        tipView.animate().cancel();
        tipView.animate().alpha(w == null ? 0f : 1f).setDuration(Ui.FOCUS_MS).start();
        main.removeCallbacks(tipAway);
        if (w != null) main.postDelayed(tipAway, 3000);
    }

    /**
     * The tip sits at the top centre; with the "Updating ..." pill showing, it moves right to start after the
     * pill's measured right edge (never over it), and its words are cut to what is left of the screen.
     */
    private void placeTip() {
        final View pill = refreshPill;
        if (tipView == null || pill == null) return;
        tipView.post(() -> {
            if (tipView == null || !(tipView.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tipView.getLayoutParams();
            int screen = ((View) tipView.getParent()).getWidth();
            if (screen == 0) return;
            int tw = tipView.getWidth();
            boolean shown = pill.getVisibility() == View.VISIBLE && pill.getWidth() > 0;
            int right = shown ? pill.getRight() + px(14) : 0;
            boolean hit = shown && right > (screen - tw) / 2;
            int gravity = hit ? Gravity.TOP | Gravity.START : Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            int left = hit ? right : 0;
            if (lp.gravity != gravity || lp.leftMargin != left) {
                lp.gravity = gravity;
                lp.leftMargin = left;
                tipView.setLayoutParams(lp);
            }
        });
    }

    /**
     * The tip's place at the top centre is free only while the page of the selected thing is at its top. Scrolled
     * (Home's lower rows), titles pass up under it, and it showed between the posters there, faint as it faded.
     */
    private boolean tipCovered(View v) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null)
            if (p instanceof ScrollView && p.getScrollY() > 0) return true;
        return false;
    }

    /** A page scrolled while the tip shows (the selector moved down a row): the tip goes at once. */
    private void hideTipIfCovered() {
        if (tipView == null || tipView.getAlpha() == 0f || !tipCovered(root.findFocus())) return;
        main.removeCallbacks(tipAway);
        tipView.animate().cancel();
        tipView.animate().alpha(0f).setDuration(Ui.FOCUS_MS).start();
    }

    /** The category list at the left of the section in front (Live TV, Movies, Series), if one is showing. */
    private View sideList;

    /** The two overlap in height on the screen: they sit in the same row. Shared rule with Watch Next. */
    static boolean sameRow(View x, View y) {
        int[] a = new int[2], b = new int[2];
        x.getLocationOnScreen(a);
        y.getLocationOnScreen(b);
        return Math.min(a[1] + x.getHeight(), b[1] + y.getHeight()) > Math.max(a[1], b[1]);
    }

    /** The sideways row `v` is in, or null. */
    private static Row stripOf(View v) {
        if (v == null) return null;
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p instanceof Row) return (Row) p;
        return null;
    }

    private static boolean within(View v, View of) {
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == of) return true;
        return false;
    }

    /** Nothing in a row is cut at the row's padding: a selected button grows a little past it, and its rim must stay whole. */
    private long freeAt;
    private boolean freePending;

    private static void free(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        if (g.getClipToPadding()) g.setClipToPadding(false);
        for (int i = 0; i < g.getChildCount(); i++) free(g.getChildAt(i));
    }

    // ---- smooth moving: one glide for every page, row and list ---------------------------------------------

    /** How long a glide to the selector takes: a single press, and a held key (each move follows the last). */
    static final int GLIDE_MS = 220, HELD_MS = 150;
    /** The least time between moves while a key is held: pages, poster grids, and lists of short rows. */
    static final int REPEAT_MS = 110, REPEAT_GRID_MS = 90, REPEAT_LIST_MS = 45;
    /** The last move key let through, when, and whether it was a held key's repeat. */
    private long movedAt;
    private int movedKey;
    private boolean held;
    private android.view.animation.Interpolator glideCurve;

    private android.view.animation.Interpolator glideCurve() {
        if (glideCurve == null) glideCurve = new android.view.animation.DecelerateInterpolator(1.6f);
        return glideCurve;
    }

    /**
     * How far to scroll so that [start, end) lies within [lo, hi]: nothing when it already does. Something larger
     * than the room keeps its start at lo. With hi - lo the size of the thing, it always lands at lo: a fixed band.
     */
    static int shiftInto(int start, int end, int lo, int hi) {
        if (end - start > hi - lo || start < lo) return start - lo;
        if (end > hi) return end - hi;
        return 0;
    }

    /** A held key's repeat is let through only once the last move is `gap` ms old: holding moves steadily, never in bursts. */
    static boolean repeatDue(long now, long last, int gap) {
        return now - last >= gap;
    }

    /** True when the last move key was Up or Down (`vertical`) or Left or Right, pressed just now. */
    private boolean moving(boolean vertical) {
        boolean upDown = movedKey == KeyEvent.KEYCODE_DPAD_UP || movedKey == KeyEvent.KEYCODE_DPAD_DOWN;
        return movedKey != 0 && upDown == vertical && android.os.SystemClock.uptimeMillis() - movedAt < 400;
    }

    private int glideMs() {
        return held ? HELD_MS : GLIDE_MS;
    }

    /**
     * A held move key, let through at a steady pace. Repeats come every 40-50 ms; taken all, a page's rows were
     * asked to move faster than they could be drawn, so the screen moved in bursts and the selector ran ahead of
     * what was laid out. A list waiting on a layout or an update takes no repeat until it has caught up.
     */
    private boolean dropRepeat(KeyEvent e) {
        int k = e.getKeyCode();
        if (k < KeyEvent.KEYCODE_DPAD_UP || k > KeyEvent.KEYCODE_DPAD_RIGHT || e.getAction() != KeyEvent.ACTION_DOWN) return false;
        long now = android.os.SystemClock.uptimeMillis();
        if (e.getRepeatCount() > 0) {
            View f = root == null ? null : root.findFocus();
            RecyclerView rv = listOf(f);
            int gap = REPEAT_MS;
            if (rv != null && rv.getLayoutManager() instanceof GlideGrid) gap = REPEAT_GRID_MS;
            else if (rv != null && rv.getLayoutManager() instanceof GlideList && ((GlideList) rv.getLayoutManager()).getOrientation() == RecyclerView.VERTICAL) gap = REPEAT_LIST_MS;
            boolean behind = now - movedAt < 400 && (root.isLayoutRequested() || (rv != null && (rv.hasPendingAdapterUpdates() || rv.isComputingLayout())));
            if (!repeatDue(now, movedAt, gap) || behind) return true;
        }
        movedAt = now;
        movedKey = k;
        held = e.getRepeatCount() > 0;
        return false;
    }

    /** The list `v` is a row of, or null. */
    private static RecyclerView listOf(View v) {
        for (android.view.ViewParent p = v == null ? null : v.getParent(); p instanceof View; p = p.getParent())
            if (p instanceof RecyclerView) return (RecyclerView) p;
        return null;
    }

    /**
     * A list's glide to the row the selector moved to, by a key: a vertical list puts that row at one height (its
     * place `band` of the way down the free room: 0 for poster grids, whose rows are tall), a sideways one keeps
     * it clear of both edges. Android's own scroll took the least it could, so a row hugged the bottom going down
     * and the top going up, and each move began its scroll at a different speed. False: Android's own way.
     */
    private boolean glideList(RecyclerView rv, View child, android.graphics.Rect rect, boolean immediate, boolean vertical, float band) {
        if (immediate || !rv.isLaidOut() || !moving(vertical)) return false;
        int d;
        if (vertical) {
            int start = child.getTop() + rect.top, h = rect.height();
            int room = rv.getHeight() - rv.getPaddingTop() - rv.getPaddingBottom();
            int lo = rv.getPaddingTop() + Math.max(0, Math.round((room - h) * band));
            d = shiftInto(start, start + h, lo, lo + h);
        } else {
            int start = child.getLeft() + rect.left, w = rv.getWidth();
            int inset = Math.round(w * 0.15f);
            d = shiftInto(start, start + rect.width(), Math.max(rv.getPaddingLeft(), inset), w - Math.max(rv.getPaddingRight(), inset));
        }
        if (d != 0) rv.smoothScrollBy(vertical ? 0 : d, vertical ? d : 0, glideCurve(), glideMs());
        return true;
    }

    /** A poster grid that glides (see glideList). */
    private final class GlideGrid extends GridLayoutManager {
        GlideGrid(int columns) {
            super(IptvActivity.this, columns);
        }

        @Override
        public boolean requestChildRectangleOnScreen(@NonNull RecyclerView rv, @NonNull View child, @NonNull android.graphics.Rect rect, boolean immediate, boolean focusedChildVisible) {
            return glideList(rv, child, rect, immediate, true, 0f) || super.requestChildRectangleOnScreen(rv, child, rect, immediate, focusedChildVisible);
        }
    }

    /** A list that glides (see glideList); a vertical one keeps the selected row `band` of the way down. */
    private final class GlideList extends LinearLayoutManager {
        private final float band;

        GlideList(int orientation, float band) {
            super(IptvActivity.this, orientation, false);
            this.band = band;
        }

        @Override
        public boolean requestChildRectangleOnScreen(@NonNull RecyclerView rv, @NonNull View child, @NonNull android.graphics.Rect rect, boolean immediate, boolean focusedChildVisible) {
            return glideList(rv, child, rect, immediate, getOrientation() == RecyclerView.VERTICAL, band)
                    || super.requestChildRectangleOnScreen(rv, child, rect, immediate, focusedChildVisible);
        }
    }

    /**
     * A page that scrolls up and down: Kit.Scroller's sure Up and Down, and a glide that puts the row the selector
     * moved to at one height, a little under the top (its heading shows above it). Android's own way scrolled the
     * least it could, at once when two presses came within a quarter second, so holding Down jumped in bursts.
     */
    private final class Page extends ScrollView {
        private View only;
        private boolean placing;
        private android.animation.ValueAnimator run;
        private int runTo, wrote;

        Page(android.content.Context c) {
            super(c);
        }

        @Override
        public boolean arrowScroll(int direction) {
            View f = findFocus();
            only = Kit.nextWithin(this, f, direction);
            placing = moving(true);
            try {
                // While it glides, the press is answered from where the glide is heading (Kit.glidingArrow).
                if (run != null && f != null && f != this) {
                    View next = only != null ? only : android.view.FocusFinder.getInstance().findNextFocus(this, f, direction);
                    return Kit.glidingArrow(this, f, next == f ? null : next, direction, runTo, range(), getMaxScrollAmount(),
                            to -> glide(to, glideMs()));
                }
                return super.arrowScroll(direction);
            } finally {
                only = null;
                placing = false;
            }
        }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
            if (only != null) views.add(only);
            else super.addFocusables(views, direction, focusableMode);
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            boolean glide = placing && isLaidOut() && !isLayoutRequested();
            super.requestChildFocus(child, focused);
            if (!glide) return;
            android.graphics.Rect r = new android.graphics.Rect();
            focused.getDrawingRect(r);
            offsetDescendantRectToMyCoords(focused, r);
            glide(r.top - Math.max(px(80), Math.round(getHeight() * 0.22f)), glideMs());
        }

        /** While the page glides (or a move is placing it), Android's own small scroll to the selector is left out. */
        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return placing || run != null ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
        }

        /** Android's own scroll never moves the page while it glides: the two pulled it back and forth. */
        @Override
        public void computeScroll() {
            if (run == null) {
                super.computeScroll();
                return;
            }
            int x = getScrollX(), y = getScrollY();
            super.computeScroll();
            if (getScrollY() != y) scrollTo(x, y);
        }

        private int range() {
            View c = getChildAt(0);
            return c == null ? 0 : Math.max(0, c.getHeight() - (getHeight() - getPaddingTop() - getPaddingBottom()));
        }

        /** Glides to `y` (kept within the page) in `ms`, on from wherever it is now. */
        void glide(int y, int ms) {
            if (getChildAt(0) == null) return;
            final int to = Math.max(0, Math.min(range(), y));
            if (run != null && runTo == to) return;
            if (run != null) run.cancel();
            run = null;
            if (to == getScrollY()) return;
            fling(0);                                     // ends a scroll of Android's own: it finishes during the glide
            final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofInt(getScrollY(), to);
            a.setDuration(ms);
            a.setInterpolator(glideCurve());
            wrote = getScrollY();
            a.addUpdateListener(an -> {
                if (run != an) return;
                if (getScrollY() != wrote) {              // moved by something else meanwhile: that wins
                    an.cancel();
                    return;
                }
                wrote = (Integer) an.getAnimatedValue();
                scrollTo(getScrollX(), wrote);
            });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator an) {
                    if (run == an) run = null;
                }
            });
            run = a;
            runTo = to;
            a.start();
        }
    }

    /** Scrolls a page to `y`: by its glide when it is one, so it moves as a key's move does. */
    private static void glidePage(ScrollView sc, int y) {
        if (sc instanceof Page) ((Page) sc).glide(y, GLIDE_MS);
        else sc.smoothScrollTo(0, y);
    }

    /**
     * A sideways row with no scroll bar that lets selected pieces grow past its edges: Kit.Strip's sure Left and
     * Right, and a glide that keeps the selected card clear of both edges (the next card always peeks in), at
     * the same pace for every press. Android's own way slid it only once the card touched the edge, at once when
     * two presses came close together.
     */
    private final class Row extends HorizontalScrollView {
        private View only;
        private boolean placing;
        private android.animation.ValueAnimator run;
        private int runTo, wrote;

        Row(android.content.Context c) {
            super(c);
            setHorizontalScrollBarEnabled(false);
            setClipChildren(false);
            setClipToPadding(false);
        }

        /** The card a Left or Right press leads to from `focused`, or null when there is none (or the caller set one). */
        View next(View focused, int direction) {
            return Kit.nextWithin(this, focused, direction);
        }

        @Override
        public boolean arrowScroll(int direction) {
            View f = findFocus();
            only = next(f, direction);
            placing = moving(false);
            try {
                // While it glides, the press is answered from where the glide is heading (Kit.glidingArrow).
                if (run != null && f != null && f != this) {
                    View next = only != null ? only : android.view.FocusFinder.getInstance().findNextFocus(this, f, direction);
                    return Kit.glidingArrow(this, f, next == f ? null : next, direction, runTo, range(), getMaxScrollAmount(),
                            this::glide);
                }
                return super.arrowScroll(direction);
            } finally {
                only = null;
                placing = false;
            }
        }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
            if (only != null) views.add(only);
            else super.addFocusables(views, direction, focusableMode);
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            boolean glide = placing && isLaidOut() && !isLayoutRequested();
            super.requestChildFocus(child, focused);
            if (!glide) return;
            android.graphics.Rect r = new android.graphics.Rect();
            focused.getDrawingRect(r);
            offsetDescendantRectToMyCoords(focused, r);
            int w = getWidth(), inset = Math.round(w * 0.15f), x = getScrollX();
            glide(x + shiftInto(r.left - x, r.right - x, inset, w - inset));
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return placing || run != null ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
        }

        @Override
        public void computeScroll() {
            if (run == null) {
                super.computeScroll();
                return;
            }
            int x = getScrollX(), y = getScrollY();
            super.computeScroll();
            if (getScrollX() != x) scrollTo(x, y);
        }

        private int range() {
            View c = getChildAt(0);
            return c == null ? 0 : Math.max(0, c.getWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
        }

        private void glide(int x) {
            if (getChildAt(0) == null) return;
            final int to = Math.max(0, Math.min(range(), x));
            if (run != null && runTo == to) return;
            if (run != null) run.cancel();
            run = null;
            if (to == getScrollX()) return;
            fling(0);
            final android.animation.ValueAnimator a = android.animation.ValueAnimator.ofInt(getScrollX(), to);
            a.setDuration(glideMs());
            a.setInterpolator(glideCurve());
            wrote = getScrollX();
            a.addUpdateListener(an -> {
                if (run != an) return;
                if (getScrollX() != wrote) {
                    an.cancel();
                    return;
                }
                wrote = (Integer) an.getAnimatedValue();
                scrollTo(wrote, getScrollY());
            });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator an) {
                    if (run == an) run = null;
                }
            });
            run = a;
            runTo = to;
            a.start();
        }
    }

    /** A sideways row (see Row). */
    private HorizontalScrollView sideways() {
        return new Row(this);
    }

    /**
     * A button: a quiet capsule of glass that fills with the theme's light and grows a touch when selected.
     */
    private TextView button(String label, Runnable press) {
        // A label that starts with the play mark gets it drawn, in the text's colour, so it sits level with the words.
        final boolean play = label.startsWith("\u25B6");
        final TextView b = text(play ? label.substring(1).trim() : label, 14, 0xFFFFFFFF);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setSingleLine(true);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(px(18), px(9), px(18), px(9));
        b.setFocusable(true);
        b.setClickable(true);
        b.setBackground(idle(b, -1));
        final Glyph mark = play ? new Glyph(Glyph.PLAY, 0xFFFFFFFF) : null;
        if (mark != null) {
            mark.setBounds(0, 0, px(15), px(15));
            b.setCompoundDrawables(mark, null, null, null);
            b.setCompoundDrawablePadding(px(7));
        }
        b.setOnFocusChangeListener((v, f) -> {
            b.setBackground(f ? lit(b, -1, Ui.FOCUS) : idle(b, -1));
            b.animate().scaleX(f ? 1.06f : 1f).scaleY(f ? 1.06f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        b.setOnClickListener(v -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(12));
        b.setLayoutParams(lp);
        return b;
    }

    private TextView caption(String s) {
        TextView t = text(s, 12, 0xB8FFFFFF);
        t.setLetterSpacing(0.12f);
        return t;
    }

    /** A short message in a capsule near the bottom edge. */
    void notice(String message) {
        if (noticeView != null) root.removeView(noticeView);
        final TextView t = text(message, 13, 0xFFFFFFFF);
        t.setPadding(px(22), px(11), px(22), px(11));
        t.setBackground(Frost.panel(t, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = px(30);
        root.addView(t, lp);
        noticeView = t;
        t.setAlpha(0f);
        t.setTranslationY(px(14));
        t.animate().alpha(1f).translationY(0f).setDuration(Ui.REVEAL_MS).start();
        main.postDelayed(() -> {
            if (noticeView == t) t.animate().alpha(0f).setDuration(Ui.REVEAL_MS).withEndAction(() -> root.removeView(t)).start();
        }, 3600);
    }

    // ---- drop-down menus -------------------------------------------------------------------------------

    /** Where Back leads from a menu opened out of another menu (a filter's choices): back to that menu. */
    private Runnable menuBack;
    /** The row of the Filter menu to stand on when it opens again after a choice. */
    private int filterRow = -1;
    private FrameLayout menuView;
    private final List<View> menuRows = new ArrayList<>();
    private int menuAt;
    private View menuFrom;

    /**
     * A drop-down: a short list over the screen's upper right, the current choice ticked. Up and Down move,
     * OK chooses, Back or Left closes without choosing.
     */
    private void menu(String heading, String[] options, int selected, final java.util.function.IntConsumer pick) {
        menu(heading, options, selected, null, pick);
    }

    /** The colour of something switched on (a filter in force): the system blue of Apple's dark interfaces, lightened to read as text. */
    private static final int ACCENT = 0xFF4DA3FF;
    /** The row that removes every filter, and its colour: the red Apple gives an action that takes things away. */
    private static final String CLEAR = "Clear all filters";
    private static final int REMOVE = 0xFFFF6961;

    /** As above; rows flagged in `marked` are drawn in the accent colour: the filters that are in force. */
    private void menu(String heading, String[] options, int selected, boolean[] marked, final java.util.function.IntConsumer pick) {
        closeMenu();
        menuBack = null;
        menuFrom = root.findFocus();
        menuView = new FrameLayout(this);
        menuView.setBackgroundColor(0x4D000000);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(10), px(14), px(10), px(12));
        panel.setBackground(new Behind(blurredScreen(), panel, px(20)));
        TextView h = caption(heading.toUpperCase(Locale.US));
        h.setPadding(px(12), 0, 0, px(8));
        panel.addView(h);
        final ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list);
        panel.addView(sc);
        menuRows.clear();
        for (int i = 0; i < options.length; i++) {
            final int at = i;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(14), px(10), px(14), px(10));
            boolean on = marked != null && i < marked.length && marked[i], clear = CLEAR.equals(options[i]);
            boolean any = false;
            if (clear && marked != null) for (boolean m : marked) any |= m;
            // Clearing is red while there is something to clear, and quiet when there is not.
            TextView n = text((on ? "\u25CF   " : "") + options[i], 15, on ? ACCENT : clear ? (any ? REMOVE : 0x80FFFFFF) : 0xFFFFFFFF);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
            r.addView(text(i == selected ? "\u2713" : "", 15, ACCENT));
            r.setOnClickListener(v -> {
                closeMenu();
                pick.accept(at);
            });
            list.addView(r);
            menuRows.add(r);
        }
        // The menu opens beside the button that opened it (below it, or above it when there is no room below).
        final android.graphics.Rect from = new android.graphics.Rect();
        boolean anchored = menuFrom != null && menuFrom.isAttachedToWindow() && root.getWidth() > 0;
        if (anchored) {
            from.set(0, 0, menuFrom.getWidth(), menuFrom.getHeight());
            root.offsetDescendantRectToMyCoords(menuFrom, from);
        }
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(px(330), -2, Gravity.TOP | Gravity.START);
        if (anchored) {
            pl.setMargins(Math.max(px(40), Math.min(root.getWidth() - px(370), from.left)), px(24), 0, px(24));
            panel.setVisibility(View.INVISIBLE);
            panel.post(() -> {
                int tall = panel.getHeight(), below = from.bottom + px(10);
                boolean down = below + tall <= root.getHeight() - px(24);
                panel.setY(down ? below : Math.max(px(24), from.top - px(10) - tall));
                panel.setPivotX(Math.min(panel.getWidth(), Math.max(0, from.centerX() - panel.getLeft())));
                panel.setPivotY(down ? 0 : tall);
                panel.setScaleX(0.94f);
                panel.setScaleY(0.94f);
                panel.setVisibility(View.VISIBLE);
                panel.animate().scaleX(1f).scaleY(1f).setDuration(Ui.MOVE_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
            });
        } else {
            pl.gravity = Gravity.TOP | Gravity.END;
            pl.setMargins(0, px(116), px(60), px(40));
        }
        menuView.addView(panel, pl);
        root.addView(menuView, new FrameLayout.LayoutParams(-1, -1));
        menuView.setAlpha(0f);
        menuView.animate().alpha(1f).setDuration(Ui.FOCUS_MS).start();
        menuAt = Math.max(0, Math.min(options.length - 1, selected));
        paintMenu();
        final View here = menuRows.isEmpty() ? null : menuRows.get(menuAt);
        if (here != null) sc.post(() -> sc.scrollTo(0, Math.max(0, here.getTop() - px(120))));
    }

    /** The screen as it is at this moment, small and blurred: what the glass of a drop-down shows behind it. */
    private android.graphics.Bitmap blurredScreen() {
        try {
            int w = root.getWidth() / 8, h = root.getHeight() / 8;
            if (w <= 0 || h <= 0) return null;
            android.graphics.Bitmap small = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(small);
            c.scale(1 / 8f, 1 / 8f);
            root.draw(c);
            return Frost.blur(small, 4, 2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Smoked glass over a blurred picture of the screen, cut to a rounded shape, with a fine bright rim. */
    private final class Behind extends android.graphics.drawable.Drawable {
        private final android.graphics.Bitmap shot;
        private final View host;
        private final float r;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();
        private android.graphics.BitmapShader glass;

        Behind(android.graphics.Bitmap shot, View host, float r) {
            this.shot = shot;
            this.host = host;
            this.r = r;
        }

        @Override
        public void draw(@NonNull android.graphics.Canvas c) {
            box.set(getBounds());
            if (shot != null) {
                if (glass == null) {
                    int[] at = new int[2], base = new int[2];
                    host.getLocationInWindow(at);
                    root.getLocationInWindow(base);
                    glass = new android.graphics.BitmapShader(shot, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.setScale(8f, 8f);
                    m.postTranslate(base[0] - at[0], base[1] - at[1]);
                    glass.setLocalMatrix(m);
                }
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                p.setShader(glass);
                c.drawRoundRect(box, r, r, p);
                p.setShader(null);
            }
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(shot == null ? 0xF21A1A20 : 0x9E17171D);
            c.drawRoundRect(box, r, r, p);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(px(1));
            p.setColor(0x40FFFFFF);
            box.inset(px(0.5f), px(0.5f));
            c.drawRoundRect(box, r, r, p);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private void paintMenu() {
        for (int i = 0; i < menuRows.size(); i++) {
            LinearLayout r = (LinearLayout) menuRows.get(i);
            boolean on = i == menuAt;
            r.setBackground(on ? lit(r, 12, Ui.FOCUS) : Kit.clear());
        }
    }

    private void closeMenu() {
        if (menuView == null) return;
        root.removeView(menuView);
        menuView = null;
        menuRows.clear();
        if (menuFrom != null && menuFrom.isAttachedToWindow()) menuFrom.requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (welcomeView != null && e.getKeyCode() != KeyEvent.KEYCODE_HOME) {
            // The welcome is over the screen: a key takes it away, and does nothing blind on what is behind it.
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) welcomeReady();
            return true;
        }
        if (Reminders.key(this, e)) return true;                     // OK on a reminder's notice tunes in
        if (tuneNote != null && e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BACK) {
                cancelTune();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                main.removeCallbacks(tuneTick);
                goTune(currentTuneGame);
                return true;
            }
        }
        if (menuView == null && dropRepeat(e)) return true;          // a held key moves at a steady pace
        UiAudit.move(this, e, tab != SETTINGS && tab != SEARCH);   // notes any odd jump of the selector in the log (never words from Settings)
        if (navView != null && menuView == null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BACK) {
                // Back on the menu goes to Home, and on Home just closes the menu: only the Home button leaves IPTV.
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    closeNav();
                    if (tab != HOME) {
                        main.removeCallbacksAndMessages(tabToken);
                        showTab(HOME);
                    }
                    focusFirstSoon();
                }
                return true;
            }
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                View f = root.findFocus();
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT || (f != null && !within(f, navView))) {
                    closeNav();
                    focusFirstSoon();
                    return true;
                }
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) return true;
                if ((k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP) && f != null
                        && android.view.FocusFinder.getInstance().findNextFocus((ViewGroup) navView, f,
                        k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : View.FOCUS_UP) == null) return true;
            }
        }
        if (menuView == null && navView == null && e.getAction() == KeyEvent.ACTION_DOWN
                && (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT || e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            // The rule shared with Watch Next: Left and Right keep to the row. Something further across but in
            // another row is not "to the right", so at the end of a row the key does nothing instead of throwing
            // the selector somewhere else on the screen. The one crossing allowed is a section's categories at
            // the left and its list beside them.
            View f = root.findFocus();
            int dir = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
            // In a sideways row with a card that way, the row moves to it (Row). Android's own search, asked
            // here, picked a card far along on a long row (or one in another row) and the key did nothing.
            Row strip = stripOf(f);
            if (strip != null && strip.next(f, dir) != null) f = null;
            if (f != null) {
                View next = f.focusSearch(dir);
                boolean sides = sideList != null && sideList.isAttachedToWindow() && (within(f, sideList) || within(next == null ? f : next, sideList));
                if (next != null && next != f && !sides && !sameRow(f, next)) return true;
            }
        }
        if (menuView == null) {
            boolean done = super.dispatchKeyEvent(e);
            if (!done && navView == null && e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                    && capsule != null && capsule.isAttachedToWindow() && stack.isEmpty()) {
                View f = root.findFocus();
                // Not from Home's big picture (its Play and round buttons look and work as a title page's): Up
                // there jumped to the capsule by surprise. The capsule is reached from it with Back.
                if (f != null && heroView != null && heroView.isAttachedToWindow() && within(f, heroView)) return true;
                if (f != null && f != capsule && android.view.FocusFinder.getInstance().findNextFocus(root, f, View.FOCUS_UP) == null) {
                    capsule.requestFocus();
                    return true;
                }
            }
            return done;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int key = e.getKeyCode();
        if (key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_UP) {
            if (menuRows.isEmpty()) return true;                // a menu with no rows: nothing to move over
            menuAt = Math.max(0, Math.min(menuRows.size() - 1, menuAt + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1)));
            paintMenu();
            View r = menuRows.get(menuAt);
            ScrollView sc = (ScrollView) r.getParent().getParent();
            if (r.getBottom() > sc.getScrollY() + sc.getHeight()) sc.scrollTo(0, r.getBottom() - sc.getHeight());
            else if (r.getTop() < sc.getScrollY()) sc.scrollTo(0, r.getTop());
        } else if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (e.getRepeatCount() == 0 && !menuRows.isEmpty()) menuRows.get(menuAt).performClick();
        } else if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_MENU) {
            if (e.getRepeatCount() == 0) {
                Runnable back = menuBack;
                closeMenu();
                if (back != null) back.run();              // out of a filter's choices: back to the Filter menu
            }
        }
        return true;
    }

    // ---- filters for a library's list ----------------------------------------------------------------

    /** What each library's list is narrowed to: quality, lowest rating, years, genre. Kept while the app is open. */
    private final int[] fQuality = new int[3], fRating = new int[3], fYears = new int[3];
    private final String[] fGenre = {"", "", ""};
    private static final String[] QUALITIES = {"Any quality", "4K", "Full HD", "HD", "No cinema-camera copies"};
    private static final String[] RATINGS = {"Any rating", "IMDb 6 and up", "IMDb 7 and up", "IMDb 8 and up", "Rotten Tomatoes 60% and up", "Rotten Tomatoes 80% and up"};
    private static final String[] YEARS = {"Any year", "This year and last", "2020s", "2010s", "2000s", "Before 2000"};

    /** The filters of one library as a condition for its list, with the values the condition needs. */
    private String filterSql(int kind, List<String> args) {
        List<String> parts = new ArrayList<>();
        if (kind != Xtream.LIVE) {
            String langs = Xtream.languageFilter(this);          // the Settings choice, or the one language picked for now
            if (!langs.isEmpty()) parts.add(langs);
        }
        String[] q = {"", "q=3", "q=2", "q=1", "q<>-1"};
        if (fQuality[kind] > 0) parts.add(q[fQuality[kind]]);
        // IMDb where it has been looked up, the provider's own rating where it has not yet; Rotten Tomatoes only where known.
        if (fRating[kind] >= 1 && fRating[kind] <= 3) parts.add(IptvDb.BEST_SCORE + ">=" + (5 + fRating[kind]));
        if (fRating[kind] >= 4) parts.add("CAST(NULLIF(m.tomato,'') AS INTEGER)>=" + (fRating[kind] == 4 ? 60 : 80));
        int now = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
        String[] y = {"", "year>=" + (now - 1), "year>=2020", "year BETWEEN 2010 AND 2019", "year BETWEEN 2000 AND 2009", "year>0 AND year<2000"};
        if (fYears[kind] > 0) parts.add(y[fYears[kind]]);
        if (!fGenre[kind].isEmpty()) {
            if (kind == Xtream.MOVIES) {
                // Films: the genres from the score lookups (the provider lists none for films).
                parts.add("m.genres LIKE ?");
                args.add("%" + fGenre[kind] + "%");
            } else {
                parts.add("genre LIKE ?");
                args.add("%" + fGenre[kind] + "%");
            }
        }
        return TextUtils.join(" AND ", parts);
    }

    /** The Language drop-down: the Settings choice, or one language for now. `then` runs after a change. */
    private void pickLanguage(final Runnable then) {
        final List<String[]> found = db.languages();
        String[] tongues = new String[found.size() + 1];
        List<String> usual = Xtream.chosen(this);
        tongues[0] = "As in Settings   \u00B7   " + (usual.isEmpty() ? "all languages" : capitalised(usual));
        int at = 0;
        for (int i = 0; i < found.size(); i++) {
            tongues[i + 1] = capitalised(java.util.Collections.singletonList(found.get(i)[0])) + " only";
            if (found.get(i)[0].equals(Xtream.quick(this))) at = i + 1;
        }
        menu("Language", tongues, at, c -> {
            Xtream.setQuick(this, c == 0 ? "" : found.get(c - 1)[0]);
            then.run();
        });
    }

    /** How many filters narrow one library's list right now. */
    private int filtersOn(int kind) {
        return (fQuality[kind] > 0 ? 1 : 0) + (fRating[kind] > 0 ? 1 : 0) + (fYears[kind] > 0 ? 1 : 0) + (fGenre[kind].isEmpty() ? 0 : 1)
                + (kind != Xtream.LIVE && !Xtream.quick(this).isEmpty() ? 1 : 0);
    }

    /** The filters in words, for the line above the list; empty when none is set. */
    private String filterWords(int kind) {
        List<String> parts = new ArrayList<>();
        if (fQuality[kind] > 0) parts.add(QUALITIES[fQuality[kind]]);
        if (fRating[kind] > 0) parts.add(RATINGS[fRating[kind]]);
        if (fYears[kind] > 0) parts.add(YEARS[fYears[kind]]);
        if (kind != Xtream.LIVE && !Xtream.quick(this).isEmpty()) parts.add(capitalised(java.util.Collections.singletonList(Xtream.quick(this))) + " only");
        if (!fGenre[kind].isEmpty()) parts.add(fGenre[kind]);
        return TextUtils.join(", ", parts);
    }

    /** A screen opened over the tabs: a large heading, a quiet note at the right, the body below. */
    private LinearLayout page(String heading, String note) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(64), px(40), px(64), 0);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.BOTTOM);
        TextView h = text(heading, 32, 0xFFFFFFFF);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView n = text(note, 12, 0x99FFFFFF);
        n.setPadding(px(20), 0, 0, px(7));
        head.addView(n);
        col.addView(head);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        return col;
    }

    private LinearLayout scrolling(ViewGroup into, int topDp) {
        // The list is clipped to its own area (so it never runs over a heading), but that area reaches a little
        // past the column at both sides and the top, so a selected thing can grow and glow without being cut.
        // Page (as Kit.scroller): Up and Down reach the next row however long the list is (Hide categories can hold hundreds).
        ScrollView scroll = new Page(this);
        scroll.setVerticalScrollBarEnabled(false);
        int spill = px(40);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(spill, px(topDp) + px(14), spill, px(60));
        scroll.addView(body);
        // A view is cut to its own box only when its parent clips its children. The window does that for the
        // scroller, while the things inside stay free to grow past their own boxes.
        FrameLayout window = new FrameLayout(this);
        window.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        if (into instanceof LinearLayout) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
            lp.setMargins(-spill, -px(14), -spill, 0);
            into.addView(window, lp);
        } else {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
            lp.setMargins(-spill, -px(14), -spill, 0);
            into.addView(window, lp);
        }
        return body;
    }

    private void round(View v, final float radiusDp) {
        Kit.clip(v, px(radiusDp));
    }

    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private List<String> favourites(int kind) {
        List<String> out = new ArrayList<>();
        for (String k : Profiles.prefs(this).getString("iptv_fav", "").split(",")) if (k.startsWith(kind + ":")) out.add(k.substring(2));
        return out;
    }

    /** The categories the owner has hidden in one library (their ids). */
    private List<String> hidden(int kind) {
        List<String> out = new ArrayList<>();
        for (String k : Xtream.prefs(this).getString("hidden", "").split(",")) if (k.startsWith(kind + ":")) out.add(k.substring(2));
        return out;
    }

    /**
     * The categories of a library that are kept out of its lists: the hidden ones, and in a child's profile also
     * those whose names say they are for adults (in every library, not only Live TV). `cats` may be null.
     */
    private List<String> shut(int kind, List<Xtream.Cat> cats) {
        List<String> out = hidden(kind);
        out.addAll(adultCats(kind, cats));
        return out;
    }

    /** In a child's profile, the ids of a library's categories named for adults; empty in any other profile. */
    private List<String> adultCats(int kind, List<Xtream.Cat> cats) {
        List<String> out = new ArrayList<>();
        if (!Profiles.kid(this)) return out;
        for (Xtream.Cat c : cats != null ? cats : db.cats(kind)) if (ADULT.matcher(c.name).find()) out.add(c.id);
        return out;
    }

    /**
     * `x`, or null in a child's profile when its category is one kept from the child (hidden, or for adults): a
     * title opened by its key (the home screen's tiles, Resume) skips the lists that leave those out.
     */
    private Xtream.Item allowed(Xtream.Item x) {
        if (x == null || !Profiles.kid(this)) return x;
        return shut(x.kind, null).contains(x.cat) ? null : x;
    }

    /** Search results without the titles and channels of the categories kept from a child (see adultCats). */
    private List<Xtream.Item> forProfile(List<Xtream.Item> found, int kind) {
        // What the lists leave out (categories hidden in Settings, and adult ones in a child's profile), search does too.
        List<String> adult = shut(kind, null);
        if (adult.isEmpty()) return found;
        List<Xtream.Item> out = new ArrayList<>();
        for (Xtream.Item x : found) if (!adult.contains(x.cat)) out.add(x);
        return out;
    }

    // ---- OpenSubtitles: the viewer's own key and account, typed here -----------------------------------------

    /**
     * Where the viewer types their OpenSubtitles API key (from their profile on opensubtitles.com, API Consumers)
     * and, for more downloads a day, their username and password. Kept only on this TV; sent only to OpenSubtitles.
     */
    private void openSubsPage() {
        LinearLayout col = page("Subtitles from OpenSubtitles", "Back: done");
        TextView say = text("For films and episodes with no subtitles: Find subtitles in the player's options (Menu) looks them up on OpenSubtitles, "
                + "and asks before each download. Each person sets up their own: make an account at opensubtitles.com, create a key under "
                + "your profile, API Consumers, and type it here while your profile is the one watching. A free key gets "
                + OpenSubs.FREE_A_DAY + " downloads a day; a paid plan on OpenSubtitles gets more with the same key. "
                + "A subtitle is kept on this TV, so the same episode never counts twice.", 13, 0xD9FFFFFF);
        say.setLineSpacing(0f, 1.25f);
        say.setPadding(0, px(14), px(300), px(16));
        col.addView(say);
        final EditText key = field(OpenSubs.ready(this) ? "Your key is saved (type a new one to change it)" : "API key", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setTag("first");
        // The box, and beside it Type on phone: the key is long, and a phone can paste it.
        LinearLayout keyRow = new LinearLayout(this);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        keyRow.setClipChildren(false);
        keyRow.addView(key, new LinearLayout.LayoutParams(px(520), px(48)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.bottomMargin = px(10);
        col.addView(keyRow, lp);
        final TextView state = text(OpenSubs.ready(this) ? OpenSubs.leftWords(this) : "", 13, 0xD9FFFFFF);
        final Runnable save = () -> {
            String k = key.getText().toString().trim();
            if (k.isEmpty() && !OpenSubs.ready(this)) {
                state.setText("Type the API key first.");
                return;
            }
            OpenSubs.saveTyped(this, k);
            key.setText("");
            key.setHint("Your key is saved (type a new one to change it)");
            state.setText("Checking with OpenSubtitles\u2026");
            Ui.work(() -> {
                final String said = OpenSubs.check(this);
                main.post(() -> state.setText(said));
            });
        };
        TextView phone = button("Type on phone", () -> PhoneType.open(this, "OpenSubtitles API key",
                new PhoneType.Box[]{new PhoneType.Box(key, "API key", PhoneType.SECRET)}, save));
        ((LinearLayout.LayoutParams) phone.getLayoutParams()).setMarginStart(px(12));
        keyRow.addView(phone);
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        acts.setPadding(0, px(10), 0, px(14));
        acts.addView(button("Save and check", save));
        acts.addView(button("Remove my key", () -> {
            OpenSubs.forget(this);
            key.setHint("API key");
            state.setText("Your key is gone from this TV.");
        }));
        col.addView(acts);
        col.addView(state);
        TextView tip = text("Long key? Type on phone shows a code: scan it with a phone on the same Wi-Fi, paste the key there and press Send. "
                + "The key is saved and checked straight away.", 12, 0x99FFFFFF);
        tip.setPadding(0, px(18), px(300), 0);
        col.addView(tip);
    }

    // ---- signing in ------------------------------------------------------------------------------------

    private void signIn() {
        LinearLayout col = page("Stage", "");
        TextView say = text("Sign in with the details your IPTV provider gave you. They are kept only on this TV and sent only to your provider.", 15, 0xD9FFFFFF);
        say.setPadding(0, px(14), px(300), px(20));
        col.addView(say);
        final EditText server = field("Server address, for example http://example.com:8080", InputType.TYPE_TEXT_VARIATION_URI);
        final EditText user = field("Username", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText pass = field("Password", InputType.TYPE_TEXT_VARIATION_PASSWORD);
        server.setTag("first");
        for (EditText e : new EditText[]{server, user, pass}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(520), px(48));
            lp.bottomMargin = px(10);
            col.addView(e, lp);
        }
        final TextView problem = text("", 13, 0xFFFFB4A8);
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        acts.setPadding(0, px(10), 0, px(14));
        final Runnable signIn = () -> {
            problem.setTextColor(0xD9FFFFFF);
            problem.setText("Checking with your provider…");
            final String s = server.getText().toString(), u = user.getText().toString(), p = pass.getText().toString();
            Ui.work(() -> {
                final String wrong = Xtream.signIn(this, s, u, p);
                main.post(() -> {
                    if (wrong != null) {
                        problem.setTextColor(0xFFFFB4A8);
                        problem.setText(wrong);
                        return;
                    }
                    stack.clear();
                    current = null;
                    tab = HOME;
                    go(this::tabs);
                    fetchIfDue();
                });
            });
        };
        acts.addView(button("Sign in", signIn));
        // All three boxes on the phone at once; Send there signs in here.
        acts.addView(button("Type on phone", () -> PhoneType.open(this, "Sign in to Stage", new PhoneType.Box[]{
                PhoneType.Box.of(server, "Server address"), PhoneType.Box.of(user, "Username"), PhoneType.Box.of(pass, "Password")}, signIn)));
        // A TV in the same home that is already set up can hand everything over: nothing to type here.
        acts.addView(button("Receive from another TV", () -> go(this::receiveSetup)));
        col.addView(acts);
        col.addView(problem);
        TextView tip = text("Typing is quicker on a phone: Type on phone shows a code to scan with a phone on the same Wi-Fi, and Send there signs in here.", 12, 0x99FFFFFF);
        tip.setPadding(0, px(18), px(300), 0);
        col.addView(tip);
    }

    /**
     * `box` (`width` wide) with a Type on phone button beside it (Right from the box reaches it). The phone's words
     * land in the box, then its keyboard's action runs (Search), as if typed here.
     */
    private LinearLayout phoneRow(EditText box, int width, String title, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.addView(box, new LinearLayout.LayoutParams(width, px(48)));
        TextView phone = button("Type on phone", () -> PhoneType.open(this, title, new PhoneType.Box[]{new PhoneType.Box(box, label, PhoneType.TEXT)}, null));
        ((LinearLayout.LayoutParams) phone.getLayoutParams()).setMarginStart(px(12));
        row.addView(phone);
        return row;
    }

    private EditText field(String hint, int type) {
        final EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0x80FFFFFF);
        e.setTextColor(0xFFFFFFFF);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | type);
        e.setPadding(px(18), 0, px(18), 0);
        e.setBackground(shape(14, 0x33000000, 0x33FFFFFF));
        e.setOnFocusChangeListener((v, f) -> e.setBackground(shape(14, f ? 0x4D000000 : 0x33000000, f ? 0xF2FFFFFF : 0x33FFFFFF)));
        return e;
    }

    // ---- the tabs --------------------------------------------------------------------------------------

    /**
     * The top of every main screen: the four libraries in one strip of glass at the centre, Search in a capsule
     * of its own beside them, and at the far right who is watching, which opens Settings.
     */
    /** The capsule at the top left that names the screen; OK on it opens the menu of screens (as the Apple TV app does). */
    private LinearLayout capsule;
    /** What the capsule sits in: its glass is drawn there (and the two fade together). */
    private View capHost;
    private TextView capName;
    private ImageView capIcon;
    private View navView;
    private static final int[] TAB_GLYPH = {Glyph.HOME, Glyph.TV, Glyph.TIMER, Glyph.FILM, Glyph.STACK, Glyph.STAR, Glyph.SEARCH, Glyph.GEAR};

    private void tabs() {
        final LinearLayout cap = new LinearLayout(this);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(px(10), px(6), px(18), px(6));
        cap.setFocusable(true);
        cap.setClickable(true);
        TextView chev = text("‹", 16, 0x99FFFFFF);
        chev.setPadding(0, 0, px(8), px(2));
        cap.addView(chev);
        ImageView ic = new ImageView(this);
        cap.addView(ic, new LinearLayout.LayoutParams(px(16), px(16)));
        TextView name = text(TABS[tab], 14, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setPadding(px(8), 0, 0, 0);
        cap.addView(name);
        capsule = cap;
        capName = name;
        capIcon = ic;
        // Encore's glass capsule (Kit.GlassCapsule) under the capsule rather than the capsule turning white: quiet
        // glass at rest, the same glass a little bigger and brighter while it has the selector.
        final LinearLayout host = new LinearLayout(this);
        host.setPadding(px(4), px(4), px(4), px(4));
        host.setClipChildren(false);
        host.setClipToPadding(false);
        final Kit.GlassCapsule capGlass = new Kit.GlassCapsule(this);
        host.setBackground(capGlass);
        host.addView(cap);
        host.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> capGlass.moveTo(cap, cap.isFocused()));
        capHost = host;
        cap.setOnFocusChangeListener((v, f) -> {
            if (f) host.animate().alpha(1f).setDuration(Ui.FOCUS_MS).start();
            capGlass.moveTo(cap, f);
        });
        cap.setOnClickListener(v -> openNav());
        for (int i = 0; i < tabButtons.length; i++) tabButtons[i] = cap;
        paintTab(tab);

        // While the lists are being fetched: which one, and a bar showing how far it has got (top, beside the
        // menu bubble, clear of the Menu shortcut line in the centre).
        LinearLayout statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.setPadding(px(12), px(8), px(12), px(9));
        statusBox.setBackground(shape(12, 0xD9101016, 0x26FFFFFF));
        statusLine = text(Xtream.busy ? Xtream.status : "", 12, 0xE6FFFFFF);
        statusLine.setSingleLine(true);                        // one line, cut with an ellipsis: the pill stays narrow
        statusLine.setEllipsize(TextUtils.TruncateAt.END);
        statusLine.setMaxWidth(px(180));
        statusBox.addView(statusLine);
        statusBar = (LinearLayout) progress(Xtream.progress);
        LinearLayout.LayoutParams pbl = new LinearLayout.LayoutParams(px(180), px(4));
        pbl.topMargin = px(6);
        statusBox.addView(statusBar, pbl);
        statusBox.setVisibility(View.GONE);          // the RefreshPill says it now; this stays for the tip's placing
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        sl.setMargins(px(200), px(20), 0, 0);
        root.addView(statusBox, sl);
        content = new FrameLayout(this);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -1);
        cl.topMargin = tab == HOME ? 0 : px(84);
        root.addView(content, cl);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        // The capsule (inside the glass's 4 dp) starts at the TV's 48 dp safe edge, as the pages' words do.
        tl.setMargins(px(44), px(23), 0, 0);         // and inside the 27 dp at the top
        root.addView(host, tl);                      // over the screen, so Home's picture runs under it
        fill();
    }

    /** The capsule names the screen now showing. */
    private void paintTab(int ignored) {
        if (capsule == null) return;
        capName.setText(TABS[tab]);
        capIcon.setImageDrawable(new Glyph(TAB_GLYPH[tab], 0xFFFFFFFF));
        capIcon.clearColorFilter();
        capIcon.setTag(R.id.shine, null);
        if (capsule.getBackground() instanceof Ui.Lit) Ui.ink(capsule);
    }

    /** The menu of screens: who is watching and the time at its top, then Search, Home, Live TV, Movies, Series, Settings. */
    private void openNav() {
        if (navView != null || capsule == null) return;
        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(10), px(12), px(10), px(12));
        panel.setBackground(shape(22, 0xFC1E1E24, 0x33FFFFFF));
        panel.setElevation(px(16));
        LinearLayout me = new LinearLayout(this);
        me.setGravity(Gravity.CENTER_VERTICAL);
        me.setPadding(px(8), 0, px(8), px(12));
        String[] who = {"", "", "", ""};
        try {
            who = Profiles.current(this);
        } catch (Throwable ignored) {
        }
        // The profile's own face, as on "Who's watching?": its photo, or its letter on its chosen colour.
        View face = Profiles.face(this, who, 14);
        me.addView(face, new LinearLayout.LayoutParams(px(30), px(30)));
        TextView n = text(who[1], 13, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(px(10), 0, px(8), 0);
        me.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        me.addView(text(new java.text.SimpleDateFormat("h:mm a", Locale.US).format(new java.util.Date()), 12, 0x99FFFFFF));
        panel.addView(me);
        View here = null;
        // One glass capsule behind the screens' names that glides from one to the next, as Encore's section bar,
        // instead of each name turning white in its turn. The panel's own dark glass stays under it.
        final Kit.GlassCapsule navGlass = new Kit.GlassCapsule(this);
        panel.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                shape(22, 0xFC1E1E24, 0x33FFFFFF), navGlass}));
        final View ghost = new View(this);           // where the glass is drawn while it glides (see glideGlass)
        final List<View> navRows = new ArrayList<>();
        for (final int at : new int[]{SEARCH, HOME, LIVE_TAB, GUIDE, MOVIES_TAB, SERIES_TAB, SPORTS, SETTINGS}) {
            final LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(px(12), px(9), px(16), px(9));
            r.setFocusable(true);
            r.setClickable(true);
            ImageView ic = new ImageView(this);
            ic.setImageDrawable(new Glyph(TAB_GLYPH[at], 0xFFFFFFFF));
            r.addView(ic, new LinearLayout.LayoutParams(px(17), px(17)));
            TextView t = text(TABS[at], 14, 0xFFFFFFFF);
            t.setPadding(px(12), 0, 0, 0);
            r.addView(t);
            final boolean current = at == tab;
            r.setBackground(Kit.clear());
            if (current) {
                // The screen showing now: a small dot at the end of its name.
                TextView dot = text("\u25CF", 8, 0xCCFFFFFF);
                dot.setPadding(px(10), 0, 0, 0);
                r.addView(dot);
            }
            r.setAlpha(0.7f);
            navRows.add(r);
            r.setOnFocusChangeListener((v, f) -> {
                if (f) glideGlass(navGlass, ghost, r);
                for (View o : navRows) {
                    float want = o.isFocused() ? 1f : 0.7f;
                    if (o.getAlpha() != want) o.animate().alpha(want).setDuration(180).start();
                }
            });
            r.setOnClickListener(v -> {
                closeNav();
                if (at == SPORTS) {
                    if (capsule != null) capsule.requestFocus();      // the selector has a place to come back to
                    SportsActivity.open(this);
                    return;
                }
                if (at == GUIDE) {
                    if (capsule != null) capsule.requestFocus();
                    openGuide();
                    return;
                }
                if (at != tab) {
                    main.removeCallbacksAndMessages(tabToken);
                    showTab(at);
                }
                focusFirstSoon();
            });
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.bottomMargin = px(2);
            panel.addView(r, rl);
            if (current) here = r;
        }
        if (Xtream.signedIn(this)) {
            // Refresh lists, one press from anywhere: under the screens, with when the lists were last fetched.
            long oldest = Long.MAX_VALUE;
            for (int k = 0; k < 3; k++) oldest = Math.min(oldest, Xtream.fetchedAt(this, k));
            final LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(px(12), px(8), px(16), px(8));
            r.setFocusable(true);
            r.setClickable(true);
            r.setBackground(Kit.clear());
            r.addView(text(Xtream.busy ? "\u21BB   Refreshing\u2026 " + Math.round(Xtream.progress * 100) + "%" : "\u21BB   Refresh lists", 14, 0xFFFFFFFF));
            TextView when = text(oldest > 0 && oldest != Long.MAX_VALUE ? "Last  " + new SimpleDateFormat("d MMM, h:mm a", Locale.US).format(new Date(oldest)) : "Never fetched", 11, 0x99FFFFFF);
            when.setPadding(px(29), px(1), 0, 0);
            r.addView(when);
            r.setAlpha(0.7f);
            navRows.add(r);
            r.setOnFocusChangeListener((v, f) -> {
                if (f) glideGlass(navGlass, ghost, r);
                for (View o : navRows) {
                    float want = o.isFocused() ? 1f : 0.7f;
                    if (o.getAlpha() != want) o.animate().alpha(want).setDuration(180).start();
                }
            });
            r.setOnClickListener(v -> {
                closeNav();
                focusFirstSoon();
                startRefresh();
            });
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = px(6);
            panel.addView(r, rl);
        }
        panel.addView(ghost, new LinearLayout.LayoutParams(0, 0));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(232), -2, Gravity.TOP | Gravity.START);
        lp.setMargins(px(26), px(14), 0, 0);
        root.addView(panel, lp);
        navView = panel;
        panel.setPivotX(0f);
        panel.setPivotY(0f);
        panel.setAlpha(0f);
        panel.setScaleX(0.94f);
        panel.setScaleY(0.94f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Ui.REVEAL_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
        (here != null ? here : panel.getChildAt(1)).requestFocus();
    }

    /**
     * Glides `glass` (a Kit.GlassCapsule drawn behind a column) to `to`. The capsule slides sideways on its own
     * springs and takes a row's height at once; for a column it is moved instead through `ghost`, a view of the
     * column laid out frame by frame between the two rows, on the same eased curve as the posters.
     */
    private void glideGlass(final Kit.GlassCapsule glass, final View ghost, final View to) {
        if (to.getWidth() == 0) {
            to.post(() -> glideGlass(glass, ghost, to));          // the first one, before the panel is laid out
            return;
        }
        // The ghost's tag: {the glide under way, {the glass's top, bottom} as last drawn}. Its own bounds are not
        // kept: the column lays it out again (at nothing) whenever it is laid out.
        Object[] st = ghost.getTag() instanceof Object[] ? (Object[]) ghost.getTag() : new Object[]{null, null};
        ghost.setTag(st);
        if (st[0] instanceof android.animation.Animator) ((android.animation.Animator) st[0]).cancel();
        final int[] at = st[1] instanceof int[] ? (int[]) st[1] : null;
        if (!glass.placed() || at == null) {
            glass.moveTo(to, true);
            st[1] = new int[]{to.getTop(), to.getBottom()};
            return;
        }
        final int t0 = at[0], b0 = at[1];
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(260);
        a.setInterpolator(Ui.ease());
        a.addUpdateListener(an -> {
            float k = (float) an.getAnimatedValue();
            at[0] = Math.round(t0 + (to.getTop() - t0) * k);
            at[1] = Math.round(b0 + (to.getBottom() - b0) * k);
            ghost.layout(to.getLeft(), at[0], to.getRight(), at[1]);
            glass.moveTo(ghost, true);
        });
        st[0] = a;
        a.start();
    }

    private void closeNav() {
        if (navView == null) return;
        root.removeView(navView);
        navView = null;
    }

    /** After choosing a screen: the selector goes to its first thing once it is there (Home fills in a moment later). */
    private void focusFirstSoon() {
        if (capsule != null) capsule.requestFocus();
        final int mine = gen;
        for (long wait : new long[]{0, 250, 600, 1200, 2000, 3200, 4800}) {
            main.postDelayed(() -> {
                if (mine != gen && wait > 0 && gen - mine > 1) return;
                View f = root.findFocus();
                if (f != null && f != capsule) return;
                View first = content == null ? null : content.findViewWithTag("first");
                if (first != null) first.requestFocus();
            }, wait);
        }
    }

    private void showTab(int at) {
        if (at == SPORTS) {                       // never a tab of this screen: tab stays where it was
            if (capsule != null) capsule.requestFocus();
            SportsActivity.open(this);
            return;
        }
        if (at == GUIDE) {                        // the same: its own page
            if (capsule != null) capsule.requestFocus();
            openGuide();
            return;
        }
        if (tab == at || content == null) return;
        int was = tab;
        tab = at;
        paintTab(at);
        gen++;
        content.removeAllViews();
        fill();
        // The new tab slides in from the side it lies on.
        content.setAlpha(0.25f);
        content.setTranslationX((at > was ? 1 : -1) * px(36));
        final View moved = content;
        content.animate().alpha(1f).translationX(0f).setDuration(Ui.MOVE_MS).setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                .withEndAction(() -> Frost.refreshGlass(moved)).start();
    }

    private void fill() {
        heads.clear();
        if (content != null && content.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) content.getLayoutParams();
            int want = tab == HOME ? 0 : px(84);          // Home's picture runs to the top; the other screens start under the capsule
            if (cl.topMargin != want) {
                cl.topMargin = want;
                content.setLayoutParams(cl);
            }
        }
        sectionBack = null;
        openSort = openFilter = openCategory = openVersion = null;
        if (tab == HOME) homeTab();
        else if (tab == SEARCH) searchTab();
        else if (tab == SETTINGS) settingsTab();
        else if (kindOf(tab) >= 0) sectionTab(kindOf(tab));
        else homeTab();
    }

    /** The Live TV category last shown ({id as IptvDb.select takes it, its name}), and what it left out: the Guide opens on it. */
    private String guideCat, guideLabel;
    private List<String> guideHide;

    /** Opens the Live TV Guide: the favourite channels, then the Live TV category last chosen (else every channel). */
    private void openGuide() {
        ArrayList<String> hide = new ArrayList<>(guideHide != null ? guideHide : shut(Xtream.LIVE, null));
        GuideActivity.open(this, guideCat != null ? guideCat : "*", guideLabel != null ? guideLabel : "All", hide);
    }

    private void empty(String say, String act, Runnable press) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(64), px(104)   /* clear of the section bar and the update pill that float above */, px(300), 0);
        col.setClipChildren(false);
        TextView t = text(say, 16, 0xE6FFFFFF);
        t.setLineSpacing(0f, 1.3f);
        col.addView(t);
        if (act != null) {
            LinearLayout acts = new LinearLayout(this);
            acts.setClipChildren(false);
            acts.setPadding(0, px(18), 0, 0);
            acts.addView(button(act, press));
            col.addView(acts);
        }
        content.addView(col);
    }

    // ---- Home ------------------------------------------------------------------------------------------

    private void homeTab() {
        final int mine = gen;
        if (libSeen) {
            homeRows(mine);
            return;
        }
        // The first Home of this run: the count is read off the main thread.
        Ui.work(() -> {
            final boolean none = libraryCount() == 0;
            main.post(() -> {
                if (mine != gen || tab != HOME || content == null || !stack.isEmpty()) return;
                if (none) homeEmpty(mine);
                else homeRows(mine);
            });
        });
    }

    /** Home with nothing fetched yet. */
    private void homeEmpty(final int mine) {
        {
            empty(Xtream.busy ? "Getting your library from your provider. This happens once; after that the app opens at once.\n\n" + Xtream.status
                    : "Your lists have not been fetched yet.", Xtream.busy ? null : "Fetch them now", () -> {
                Xtream.refresh(this, false, null);
                rebuild();
            });
            if (Xtream.busy) main.postDelayed(() -> {
                if (mine == gen && tab == HOME && stack.isEmpty() && content != null) {
                    content.removeAllViews();
                    homeTab();
                }
            }, 1000);
        }
    }

    private void homeRows(final int mine) {
        final LinearLayout body = scrolling(content, 6);
        // The capsule belongs to the top of Home: it fades while the rows are scrolled up under it.
        ((ScrollView) body.getParent()).setOnScrollChangeListener((v, sx, sy, ox, oy) -> {
            if (capsule == null) return;
            float want = sy > px(40) ? 0f : 1f;
            View fades = capHost != null ? capHost : capsule;
            if (fades.getAlpha() != want && !capsule.isFocused()) fades.animate().alpha(want).setDuration(Ui.FOCUS_MS).start();
        });
        Ui.work(() -> {
            // What was watched to the end while nobody answered the player's question (the TV turned off): asked here.
            final List<String[]> toAsk = Profiles.kid(this) ? new ArrayList<String[]>() : new ArrayList<>(askQueue());
            final List<IptvStore.Seen> going = IptvStore.unfinished(this, 10);
            final List<Xtream.Item> goingItems = new ArrayList<>();
            // A title the provider no longer lists is left out of the row (it comes back if the provider adds it again).
            for (java.util.Iterator<IptvStore.Seen> it = going.iterator(); it.hasNext(); ) {
                Xtream.Item x = db.byKey(it.next().itemKey);
                if (x == null) it.remove();
                else goingItems.add(x);
            }
            final List<Xtream.Item> favs = new ArrayList<>(), channels = new ArrayList<>();
            for (String key : Profiles.prefs(this).getString("iptv_fav", "").split(",")) {
                Xtream.Item x = key.isEmpty() ? null : db.byKey(key);
                if (x == null) continue;
                if (x.kind == Xtream.LIVE) {
                    if (channels.size() < 60) channels.add(x);        // all of them, within reason
                } else if (favs.size() < 16) favs.add(x);
            }
            // Channels not working today go to the end of the row (a stable sort: the rest keep their order).
            final java.util.Set<String> deadNow = new java.util.HashSet<>(IptvStore.deadToday(this));
            java.util.Collections.sort(channels, (x, y) -> Boolean.compare(deadNow.contains(x.id), deadNow.contains(y.id)));
            // Each channel's proper logo and what is on it now, as the home screen's channel tiles have them.
            final java.util.Map<String, Object[]> chanLooks = new java.util.HashMap<>();
            for (Xtream.Item x : channels) chanLooks.put(x.key(), channelLook(x));
            final String langs = Xtream.languageFilter(this), rank = Xtream.rank(this);
            final List<Xtream.Item> films = db.recent(Xtream.MOVIES, 18, shut(Xtream.MOVIES, null), langs, rank), shows = db.recent(Xtream.SERIES, 18, shut(Xtream.SERIES, null), langs, rank);
            // New This Week: the last 7 days of both libraries, less what this profile has seen (NewThisWeek).
            final List<Xtream.Item> week = new ArrayList<>();
            if (Extras.on(Profiles.prefs(this), "x_newweek")) {
                List<Xtream.Item> pool = new ArrayList<>(db.recent(Xtream.MOVIES, 400, shut(Xtream.MOVIES, null), langs, rank));
                pool.addAll(db.recent(Xtream.SERIES, 400, shut(Xtream.SERIES, null), langs, rank));
                java.util.Set<String> seenKeys = new java.util.HashSet<>();
                for (IptvStore.Seen sn : IptvStore.seenAll(this).values()) {
                    seenKeys.add(sn.key);
                    if (sn.itemKey != null && !sn.itemKey.isEmpty()) seenKeys.add(sn.itemKey);
                }
                week.addAll(NewThisWeek.pick(pool, System.currentTimeMillis() / 1000, seenKeys, NewThisWeek.perDay(pool)));
            }
            // From the home screen's Watch Next: its watchlist and its recommendations, where this account has the title.
            Charts.load(Profiles.prefs(this));            // the home screen's own lists, if it has not loaded them in this run
            final List<Xtream.Item> saved = matched(Library.list(Profiles.prefs(this), Library.WATCHLIST), 16), picks = playable(Charts.picks(), 16),
                    pickFilms = playable(Charts.picksOf(false), 20), pickShows = playable(Charts.picksOf(true), 20),
                    // The people's titles: kept from an earlier visit, so asked again here (a child's profile, or
                    // Follow people off since, showed them still).
                    followed = peopleOn() ? playable(Charts.cached(Charts.PEOPLE), 16) : new ArrayList<Xtream.Item>();
            // The charts' Top 10 are everyone's, not chosen for a child: not on a child's Home.
            final boolean child = Profiles.kid(this);
            final List<Xtream.Item> topFilms = child ? new ArrayList<Xtream.Item>() : playable(Charts.top(Profiles.prefs(this), "top_movies"), 10),
                    topShows = child ? new ArrayList<Xtream.Item>() : playable(Charts.top(Profiles.prefs(this), "top_series"), 10);
            // The picture at the top: recommendations this account has, else the newest films.
            final List<Object[]> heroes = new ArrayList<>();
            List<String[]> pk = Library.unwatched(Profiles.prefs(this), Charts.picks());
            if (pk != null) for (String[] t : pk) {
                if (heroes.size() >= 6) break;
                try {
                    List<Xtream.Item> have = db.matches(t[0], t[1], t[3].startsWith("ts"), rank);
                    if (!have.isEmpty()) heroes.add(new Object[]{have.get(0), t, "Recommended for you"});
                } catch (Exception ignored) {
                }
            }
            for (Xtream.Item f : films) {
                if (heroes.size() >= 5) break;
                heroes.add(new Object[]{f, null, "New on your provider"});
            }
            main.post(() -> {
                if (mine != gen) return;
                boolean first = true;
                FrameLayout heroFrame = null;
                if (!heroes.isEmpty()) {
                    heroFrame = homeHero(body, heroes, mine);
                    first = false;
                }
                // Which language the rows are in: the Settings choice, or one picked here for now.
                LinearLayout pick = new LinearLayout(this);
                pick.setGravity(Gravity.END);
                pick.setClipChildren(false);
                pick.setPadding(0, 0, px(60), 0);
                String now = Xtream.quick(this);
                List<String> usual = Xtream.chosen(this);
                TextView lang = button("Language   \u00B7   " + (!now.isEmpty() ? capitalised(java.util.Collections.singletonList(now)) + " only"
                        : usual.isEmpty() ? "All" : capitalised(usual)) + "   \u25BE", () -> pickLanguage(() -> {
                    wantFocus = "Language";
                    refill();
                }));
                lang.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                lang.setPadding(px(14), px(6), px(14), px(6));
                pick.addView(lang);
                if (heroFrame != null) {
                    // Over the picture, at the top right, level with the capsule. Its words carry a soft dark shadow,
                    // so they read over a bright banner too.
                    pick.setPadding(0, 0, 0, 0);
                    lang.setShadowLayer(px(4), 0, 0, 0xE6000000);
                    FrameLayout.LayoutParams pl2 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
                    pl2.setMargins(0, px(42), px(60), 0);
                    heroFrame.addView(pick, pl2);
                } else {
                    body.addView(pick);
                    ((LinearLayout.LayoutParams) pick.getLayoutParams()).bottomMargin = -px(30);       // it shares the first heading's line
                }
                // A game the viewer chose to track sits at the top; the followed teams' games at the end of Home.
                // Both arrive after the rest of Home, from the network.
                final LinearLayout trackBox = new LinearLayout(this), teamsBox = new LinearLayout(this), bigBox = new LinearLayout(this);
                trackBox.setOrientation(LinearLayout.VERTICAL);
                trackBox.setClipChildren(false);
                teamsBox.setOrientation(LinearLayout.VERTICAL);
                teamsBox.setClipChildren(false);
                bigBox.setOrientation(LinearLayout.VERTICAL);
                bigBox.setClipChildren(false);
                body.addView(trackBox);
                homeAsk = toAsk.isEmpty() ? null : toAsk;
                homeNow.clear();
                if (!toAsk.isEmpty()) askCard(body, toAsk);
                // Continue Watching in a box of its own: back from the player only this box is filled again.
                final LinearLayout cwBox = new LinearLayout(this);
                cwBox.setOrientation(LinearLayout.VERTICAL);
                cwBox.setClipChildren(false);
                body.addView(cwBox);
                homeCw = cwBox;
                if (continueRow(cwBox, going, goingItems, first)) first = false;
                if (!channels.isEmpty()) {
                    LinearLayout row = strip(body, "Favourite Channels");
                    final java.util.Map<String, ImageView[]> tiles = new java.util.HashMap<>();
                    final List<String[]> bare = new ArrayList<>();
                    for (final Xtream.Item x : channels) {
                        Object[] look = chanLooks.get(x.key());
                        View card = channelCard(x, look, tiles, () -> activate(x, channels));
                        if (look == null || look[0] == null) bare.add(new String[]{x.key(), x.name, x.icon});
                        quickOnMenu(card, x, () -> activate(x, channels), null);
                        if (first) {
                            card.setTag("first");
                            first = false;
                        }
                        row.addView(card);
                    }
                    // Favourites with no logo kept yet: looked for (off the main thread), and their tiles redrawn if found.
                    if (!bare.isEmpty()) {
                        final android.content.Context app = getApplicationContext();
                        Ui.work(() -> {
                            if (!ChannelLogos.refresh(app, bare, null)) return;
                            final java.util.Map<String, Object[]> got = new java.util.HashMap<>();
                            for (String[] ch : bare) {
                                android.graphics.Bitmap b = ChannelLogos.kept(app, ch[0], ch[1]);
                                if (b != null) got.put(ch[0], new Object[]{b, ChannelLogos.glass(ChannelLogos.measure(b)[0])});
                            }
                            main.post(() -> {
                                if (mine != gen) return;
                                for (java.util.Map.Entry<String, Object[]> e : got.entrySet()) {
                                    ImageView[] t = tiles.get(e.getKey());
                                    if (t != null) showLogo(t, (android.graphics.Bitmap) e.getValue()[0], (int[]) e.getValue()[1]);
                                }
                            });
                        });
                    }
                }
                // Each row ends in See all: the whole list as a grid, or for the new arrivals the library itself, newest first.
                final java.util.concurrent.Callable<List<Xtream.Item>> allSaved = () -> matched(Library.list(Profiles.prefs(this), Library.WATCHLIST), 200);
                final java.util.concurrent.Callable<List<Xtream.Item>> allFavs = () -> {
                    List<Xtream.Item> out = new ArrayList<>();
                    for (String key : Profiles.prefs(this).getString("iptv_fav", "").split(",")) {
                        Xtream.Item x = key.isEmpty() || key.startsWith("0:") ? null : db.byKey(key);
                        if (x != null) out.add(x);
                    }
                    return out;
                };
                final java.util.concurrent.Callable<List<Xtream.Item>> allFollowed = () -> playable(Charts.cached(Charts.PEOPLE), 200);
                Object[][] rows = {{"Your Watchlist", saved, (Runnable) () -> go(() -> shelf("Your Watchlist", allSaved))},
                        {"Recommended Films", pickFilms, (Runnable) () -> go(() -> shelf("Recommended Films", () -> playable(Charts.picksOf(false), 200)))},
                        {"Recommended Series", pickShows, (Runnable) () -> go(() -> shelf("Recommended Series", () -> playable(Charts.picksOf(true), 200)))},
                        {"Top 10 Films", topFilms, null}, {"Top 10 Series", topShows, null},
                        {"From People You Follow", followed, (Runnable) () -> go(() -> shelf("From People You Follow", allFollowed))},
                        {"Favourites", favs, (Runnable) () -> go(() -> shelf("Favourites", allFavs))},
                        {"New This Week", week, (Runnable) () -> newest(Xtream.MOVIES)},
                        {"New Films", films, (Runnable) () -> newest(Xtream.MOVIES)}, {"New Series", shows, (Runnable) () -> newest(Xtream.SERIES)}};
                final List<String> lower = new ArrayList<>();       // pictures of the rows below the first two
                int shownRows = 0;
                for (Object[] r : rows) {
                    @SuppressWarnings("unchecked") List<Xtream.Item> list = (List<Xtream.Item>) r[1];
                    if (list.isEmpty()) continue;
                    if (++shownRows > 2) for (Xtream.Item t : list) if (lower.size() < 60 && t.icon != null && t.icon.startsWith("http")) lower.add(t.icon);
                    LinearLayout row = strip(body, (String) r[0]);
                    final Runnable all = (Runnable) r[2];
                    int rank10 = 0;
                    for (final Xtream.Item x : list) {
                        Cell c = posterCell(px(118));
                        bindPoster(c, x);
                        if (all == null && c.frame instanceof FrameLayout) {
                            // A Top 10 row: the place, large, at the top left of the poster.
                            TextView place = text(String.valueOf(++rank10), 34, 0xF2FFFFFF);
                            place.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
                            place.setShadowLayer(10f, 0f, 2f, 0xB3000000);
                            FrameLayout.LayoutParams ql = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
                            ql.setMargins(px(8), 0, 0, 0);
                            ((FrameLayout) c.frame).addView(place, ql);
                        }
                        c.itemView.setOnClickListener(v -> activate(x, null));
                        if (first) {
                            c.itemView.setTag("first");
                            first = false;
                        }
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(130), -2);
                        lp.setMarginEnd(px(8));
                        row.addView(c.itemView, lp);
                    }
                    if (all != null && list.size() >= 6) row.addView(seeAll(all));
                }
                if (!lower.isEmpty()) IptvStore.prefetch(this, lower, IptvStore.decodeWidth(px(150), 0, 0, IptvStore.RICH));
                body.addView(teamsBox);
                body.addView(bigBox);           // the last row: every game of the big leagues, and Formula 1
                homeTrack = trackBox;
                homeTeams = teamsBox;
                homeBig = bigBox;
                bigShown = null;                // a new, empty row: built in full
                homeGen = mine;
                if (Profiles.prefs(this).getBoolean("sport_on", true)) {
                    if (lastGames != null) showGames(lastGames, Sports.trackedIds(Profiles.prefs(this), lastGames));
                    if (lastBig != null) showBig(lastBig);
                    // Fresh scores now, then on its own timer; not when they were asked for under a minute ago.
                    if (android.os.SystemClock.uptimeMillis() - lastSportsAt > 60_000L || lastGames == null) main.post(sportsWatch);
                }
                if (heroFrame != null) quickJumps(heroFrame, body);
                welcomeReady();
                if (wantFocus != null) {
                    View again = findButton(content, wantFocus);
                    if (again != null) again.requestFocus();
                    wantFocus = null;
                }
            });
        });
    }

    /** The questions Home's "Did you like it?" card is still to ask (the card's own live list), null when it has none. */
    private List<String[]> homeAsk;
    /** Each Favourite Channels card's "now on" line and its channel, so the lines can be rewritten in place. */
    private final java.util.Map<TextView, Xtream.Item> homeNow = new java.util.WeakHashMap<>();

    /** True when the questions to ask now are not those Home's card shows (something was finished meanwhile). */
    static boolean askChanged(List<String[]> shown, List<String[]> fresh) {
        int a = shown == null ? 0 : shown.size(), b = fresh == null ? 0 : fresh.size();
        if (a != b) return true;
        for (int i = 0; i < a; i++) if (!shown.get(i)[0].equals(fresh.get(i)[0])) return true;
        return false;
    }

    /** Home's Continue Watching box (see continueRow), while that Home is showing. */
    private LinearLayout homeCw;
    /** Which title each Continue Watching card stands for, so the selector can stay on it when the row is filled again. */
    private final java.util.Map<View, String> cwKeys = new java.util.WeakHashMap<>();

    /**
     * Fills `box` with the Continue Watching row (nothing when `going` is empty), inside one holder so the row can
     * be swapped whole. True when its first card took the "first" tag (`first` says it is still free).
     */
    private boolean continueRow(LinearLayout box, List<IptvStore.Seen> going, List<Xtream.Item> goingItems, boolean first) {
        if (going.isEmpty()) return false;
        boolean took = false;
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setClipChildren(false);
        box.addView(holder);
        LinearLayout row = strip(holder, "Continue Watching");
        for (int i = 0; i < going.size(); i++) {
            final IptvStore.Seen s = going.get(i);
            final Xtream.Item x = goingItems.get(i);
            boolean upNext = s.pos == IptvStore.UP_NEXT;
            View card = Kit.stillCard(this, s.name, upNext ? upNextLine(s.sub) : episodeLine(s.sub, s.dur - s.pos), s.icon,
                    !upNext && s.dur > 0 ? s.pos / (float) s.dur : 0f, () -> {
                if (x == null) notice("That title is not in your lists right now");
                else go(() -> title(x));
            });
            if (first) {
                card.setTag("first");
                first = false;
                took = true;
            }
            cwKeys.put(card, s.itemKey);
            // Menu on a card: its quick menu, with Resume where it was left and a row that takes it
            // out of this row.
            // The card leaves the row where it is and the selector moves to its neighbour; only the
            // last card redraws Home (the row goes). The notice comes after: a redraw clears notices.
            final Runnable drop = () -> {
                IptvStore.forgetTitle(this, s.itemKey);
                ViewGroup in = (ViewGroup) card.getParent();
                int at = in == null ? -1 : in.indexOfChild(card);
                View near = at < 0 ? null : in.getChildAt(at + 1) != null ? in.getChildAt(at + 1) : in.getChildAt(at - 1);
                if (near != null && near.isFocusable()) {
                    // The neighbour takes the first card's place as where the selector lands on Home.
                    if ("first".equals(card.getTag())) near.setTag("first");
                    near.requestFocus();
                    in.removeView(card);
                } else rebuild();
                notice(s.name + " removed from Continue Watching");
            };
            final String removeWords = "Remove from Continue Watching";
            tip(card, () -> "Options");
            if (x != null) {
                final Runnable play = x.kind == Xtream.SERIES ? () -> playSeries(x) : () -> playFilm(x, false);
                card.setOnKeyListener((v, code, e) -> quickKey(code, e, x, IptvStore.playWords(s, false), play, null,
                        java.util.Collections.singletonList(removeWords), java.util.Collections.singletonList(drop)));
            } else {
                // A title gone from the lists cannot be played or marked, but it can still be taken out.
                card.setOnKeyListener((v, code, e) -> {
                    if (code != KeyEvent.KEYCODE_MENU) return false;
                    if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0)
                        menu(s.name, new String[]{removeWords}, -1, c -> drop.run());
                    return true;
                });
            }
            row.addView(card);
        }
        // The heading's space above it as on any row but the first (the box itself is never the body's first).
        View h = holder.getChildAt(0);
        if (h != null) h.setPadding(px(64), px(22), 0, px(8));
        return took;
    }

    /**
     * Back from the player on Home: only Continue Watching is read and filled again (progress moved, a title may have
     * finished or begun); every other row, the picture, the scroll and the selector stay as they are. Drawing all
     * of Home again here left the screen bare for a second or more: the rows wait on a dozen reads of the store and
     * the recommendation lists, and every poster was decoded again (the player let the pictures in memory go).
     * False when Home is not what is showing, and the caller draws the screen again as before.
     */
    private boolean refreshContinue() {
        final LinearLayout box = homeCw;
        if (tab != HOME || !stack.isEmpty() || content == null || box == null || !box.isAttachedToWindow() || homeGen != gen
                || menuView != null) return false;
        final int mine = gen;
        final List<Object[]> chans = new ArrayList<>();
        for (java.util.Map.Entry<TextView, Xtream.Item> e : homeNow.entrySet())
            if (e.getKey() != null && e.getValue() != null && e.getKey().isAttachedToWindow()) chans.add(new Object[]{e.getKey(), e.getValue(), null});
        Ui.work(() -> {
            final List<String[]> ask = Profiles.kid(this) ? new ArrayList<String[]>() : new ArrayList<>(askQueue());
            for (Object[] c : chans) c[2] = HomeChannels.nowOn(this, ((Xtream.Item) c[1]).key());
            final List<IptvStore.Seen> going = IptvStore.unfinished(this, 10);
            final List<Xtream.Item> items = new ArrayList<>();
            for (java.util.Iterator<IptvStore.Seen> it = going.iterator(); it.hasNext(); ) {
                Xtream.Item x = db.byKey(it.next().itemKey);
                if (x == null) it.remove();
                else items.add(x);
            }
            main.post(() -> {
                if (mine != gen || homeCw != box || !box.isAttachedToWindow()) return;
                // Something was finished while it played: the "Did you like it?" card changes, so Home is drawn again
                // (only then; a return that changed no question stays the quick one).
                if (askChanged(homeAsk, ask)) {
                    backing = true;
                    try {
                        rebuild();
                    } finally {
                        backing = false;
                    }
                    return;
                }
                // What is on each favourite channel now, in place.
                for (Object[] c : chans) {
                    String on = c[2] instanceof String ? (String) c[2] : "";
                    ((TextView) c[0]).setText(on.isEmpty() ? "Channel " + ((Xtream.Item) c[1]).num : on);
                }
                // The games rows, from what was last fetched (a fresh fetch follows on its own timer).
                if (homeTrack != null && Profiles.prefs(this).getBoolean("sport_on", true)) {
                    if (lastGames != null) showGames(lastGames, Sports.trackedIds(Profiles.prefs(this), lastGames));
                    if (lastBig != null) showBig(lastBig);
                }
                View old = box.getChildCount() > 0 ? box.getChildAt(0) : null;
                View f = root.findFocus();
                boolean focusIn = f != null && old != null && within(f, old);
                String onKey = null;
                int onAt = -1;
                if (focusIn) {
                    for (View v = f; v != null && v != old; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                        if (cwKeys.containsKey(v)) {
                            onKey = cwKeys.get(v);
                            onAt = v.getParent() instanceof ViewGroup ? ((ViewGroup) v.getParent()).indexOfChild(v) : -1;
                            break;
                        }
                    }
                }
                boolean hadFirst = old != null && old.findViewWithTag("first") != null;
                if (old != null) for (java.util.Iterator<View[]> it = heads.iterator(); it.hasNext(); ) if (within(it.next()[0], old)) it.remove();
                // The new row goes in beside the old one, takes the selector if the old one had it, and only then
                // does the old one go: the selector never falls out of the page (which scrolled it).
                continueRow(box, going, items, hadFirst);
                View fresh = box.getChildCount() > (old != null ? 1 : 0) ? box.getChildAt(box.getChildCount() - 1) : null;
                if (focusIn) {
                    View to = null;
                    if (fresh != null) {
                        List<View> cards = new ArrayList<>();
                        for (java.util.Map.Entry<View, String> e : cwKeys.entrySet()) if (within(e.getKey(), fresh)) cards.add(e.getKey());
                        for (View c : cards) if (c.isAttachedToWindow() && cwKeys.get(c).equals(onKey)) to = c;
                        if (to == null) {
                            ViewGroup row = firstRow(fresh);
                            if (row != null && row.getChildCount() > 0) to = row.getChildAt(Math.max(0, Math.min(onAt, row.getChildCount() - 1)));
                        }
                    }
                    if (to != null) to.requestFocus();
                    else if (capsule != null) {
                        // The row is gone (everything was finished): the selector goes to what follows it.
                        View next = old.focusSearch(View.FOCUS_DOWN);
                        if (next != null && !within(next, old)) next.requestFocus();
                        else capsule.requestFocus();
                    }
                }
                if (old != null) box.removeView(old);
                shadeHeads();
            });
        });
        return true;
    }

    /** The first row of cards in a Continue Watching holder: the LinearLayout inside its sideways scroller. */
    private static ViewGroup firstRow(View holder) {
        if (!(holder instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) holder;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            if (v instanceof HorizontalScrollView && ((ViewGroup) v).getChildCount() > 0) return (ViewGroup) ((ViewGroup) v).getChildAt(0);
        }
        return null;
    }

    // ---- Did you like it? A quiet line on Home for what was finished while nobody answered ------------------

    /** Up to three of {key, name, kind "film"/"series", year, poster address or ""} still to ask about. */
    private List<String[]> askQueue() {
        return IptvStore.toAsk(this);
    }

    /** `key` was answered (or skipped): it is not asked about again. */
    private void askDone(String key) {
        IptvStore.asked(this, key);
    }

    /**
     * One line on Home, above Continue Watching: the poster small, "You watched X — did you like it?", and Liked,
     * Not for me, Skip. Never the selector's first place (Play on the picture keeps it); Up or Down reaches it.
     * An answer shows the next one in the same place, and after the last the line folds away, the selector
     * going on to the row below first, so nothing jumps.
     */
    private void askCard(final LinearLayout body, final List<String[]> queue) {
        final LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setPadding(px(14), px(10), px(14), px(10));
        card.setBackground(idle(card, 16));
        final Art thumb = new Art(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        round(thumb, 6);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(px(32), px(48));
        tl.setMarginEnd(px(14));
        card.addView(thumb, tl);
        final TextView say = text("", 14, 0xE6FFFFFF);
        say.setSingleLine(true);
        say.setEllipsize(TextUtils.TruncateAt.END);
        say.setMaxWidth(px(460));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.setMarginEnd(px(18));
        card.addView(say, sl);
        final TextView[] answers = new TextView[3];
        final String[] words = {"Liked", "Not for me", "Skip"};
        final int[] flags = {Library.LIKED, Library.DISLIKED, 0};
        final Runnable[] show = new Runnable[1];
        for (int i = 0; i < 3; i++) {
            final int flag = flags[i];
            answers[i] = button(words[i], () -> {
                if (queue.isEmpty()) return;
                String[] t = queue.remove(0);
                askDone(t[0]);
                if (flag != 0) likeFromHome(t, flag);
                show[0].run();
            });
            answers[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            answers[i].setPadding(px(14), px(6), px(14), px(6));
            card.addView(answers[i]);
        }
        LinearLayout holder = new LinearLayout(this);
        holder.setClipChildren(false);
        holder.setClipToPadding(false);
        holder.setPadding(px(64), px(18), px(60), px(2));
        holder.addView(card, new LinearLayout.LayoutParams(-2, -2));
        body.addView(holder);
        show[0] = () -> {
            if (queue.isEmpty()) {
                foldAway(holder);
                return;
            }
            String[] t = queue.get(0);
            say.setText(askWords(t[1]));
            thumb.setImageDrawable(null);
            if (t.length > 4 && !t[4].isEmpty()) IptvStore.picture(t[4], thumb, px(64));
        };
        show[0].run();
    }

    /** "You watched Dune: Part Two — did you like it?" */
    static String askWords(String name) {
        return "You watched " + name + " \u2014 did you like it?";
    }

    /**
     * Takes the line away without a jump: the selector, if on it, first goes to what is below (the first row),
     * then the line folds to nothing over a moment.
     */
    private void foldAway(final View v) {
        View f = root.findFocus();
        if (f != null && (f == v || within(f, v))) {
            View next = f.focusSearch(View.FOCUS_DOWN);
            if (next != null && !within(next, v)) next.requestFocus();
            else {
                View first = content == null ? null : content.findViewWithTag("first");
                if (first != null) first.requestFocus();
            }
        }
        final int h = v.getHeight();
        v.setFocusable(false);
        if (v instanceof ViewGroup) ((ViewGroup) v).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofInt(h, 0);
        a.setDuration(Ui.REVEAL_MS);
        a.addUpdateListener(an -> {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            lp.height = (Integer) an.getAnimatedValue();
            v.setLayoutParams(lp);
            v.setAlpha(h == 0 ? 0f : lp.height / (float) h);
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                v.setVisibility(View.GONE);
            }
        });
        a.start();
    }

    /**
     * Liked or Not for me from Home's question: the mark is Encore's, on the title Watch Next's catalogue has for
     * it (as the title page's buttons put it), found off the main thread when the viewer's own lists do not have
     * it. A mark already on stays on: an answer never takes one off.
     */
    private void likeFromHome(final String[] t, final int flag) {
        final Xtream.Item x = db.byKey(t[0]);
        if (x == null) {
            notice("That title is not in your lists right now");
            return;
        }
        final String[] known = markedEntry(x);
        Ui.work(() -> {
            String[] m = known;
            Charts.Info details = null;
            try {
                if (m == null) m = catalogueEntry(x);
                if (m != null) details = Charts.infoKept(m);
            } catch (Exception e) {
                Log.w(TAG, "like lookup failed: " + e.getClass().getSimpleName());
            }
            final String[] found = m;
            final Charts.Info i = details;
            main.post(() -> {
                if (found == null) {
                    notice("Could not find " + x.clean + " in Encore's catalogue");
                    return;
                }
                SharedPreferences p = Profiles.prefs(this);
                if ((Library.flags(p, found[3]) & flag) != 0) {
                    notice(IptvStore.markNotice(flag, 0, Library.flags(p, found[3]), false));
                    return;
                }
                markTitle(x, found, flag, i, null);
            });
        });
    }

    // ---- Quick jumps: small circles on Home's picture that take the selector to a row ----------------------

    /** At the lower right of Home's picture: Continue Watching, the watchlist, films, series and Your Teams. */
    private void quickJumps(FrameLayout hero, final LinearLayout body) {
        String films = firstHeading(body, "Recommended Films", "Top 10 Films", "New Films");
        String series = firstHeading(body, "Recommended Series", "Top 10 Series", "New Series");
        // In the order of the rows on the page.
        Object[][] want = {{Glyph.PLAY, "Continue \u2193", "Continue Watching"}, {Glyph.TV, "Channels \u2193", "Favourite Channels"},
                {Glyph.PLUS, "Watchlist \u2193", "Your Watchlist"}, {Glyph.FILM, "Films \u2193", films}, {Glyph.STACK, "Series \u2193", series},
                {Glyph.STAR, "Teams \u2193", "Your Teams"}};
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (Object[] w : want) {
            final String heading = (String) w[2];
            if (heading == null || (!"Your Teams".equals(heading) && headingView(body, heading) == null)) continue;
            if ("Your Teams".equals(heading) && !Profiles.prefs(this).getBoolean("sport_on", true)) continue;
            final View[] mineCol = {null};
            FrameLayout b = roundButton((Integer) w[0], (String) w[1], null, () -> jumpTo(body, heading, mineCol[0]));
            LinearLayout col = captioned(b);
            mineCol[0] = col;
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(62), -2);
            col.setLayoutParams(cl);
            row.addView(col);
        }
        if (row.getChildCount() == 0) return;
        // A label over the circles says what they are: shortcuts down the page, not things to play.
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        TextView label = text("JUMP TO", 10, 0xB3FFFFFF);
        label.setLetterSpacing(0.15f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(px(10), 0, 0, px(8));
        label.setShadowLayer(px(4), 0, 0, 0xE6000000);
        group.addView(label);
        group.addView(row);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        rl.setMargins(0, 0, px(52), px(22));
        hero.addView(group, rl);
        // Right from the last of the picture's own buttons goes to the first circle (not up to Language).
        final View firstCircle = firstFocusable(row);
        final FrameLayout h = hero;
        main.postDelayed(() -> {
            if (firstCircle == null || !firstCircle.isAttachedToWindow()) return;
            int[] c = new int[2];
            firstCircle.getLocationOnScreen(c);
            int mid = c[1] + firstCircle.getHeight() / 2;
            View best = null;
            int bestRight = -1;
            for (View v : h.getFocusables(View.FOCUS_FORWARD)) {
                if (isInside(v, row)) continue;
                int[] o = new int[2];
                v.getLocationOnScreen(o);
                int vm = o[1] + v.getHeight() / 2, right = o[0] + v.getWidth();
                if (Math.abs(vm - mid) < px(40) && right < c[0] && right > bestRight) {
                    best = v;
                    bestRight = right;
                }
            }
            if (best == null) return;
            if (best.getId() == View.NO_ID) best.setId(View.generateViewId());
            if (firstCircle.getId() == View.NO_ID) firstCircle.setId(View.generateViewId());
            best.setNextFocusRightId(firstCircle.getId());
            firstCircle.setNextFocusLeftId(best.getId());
        }, 700);
    }

    private String firstHeading(LinearLayout body, String... names) {
        for (String n : names) if (headingView(body, n) != null) return n;
        return null;
    }

    /** A row's heading on Home (inside the body, or inside the boxes the games fill in later). */
    private TextView headingView(ViewGroup in, String name) {
        for (int i = 0; i < in.getChildCount(); i++) {
            View v = in.getChildAt(i);
            if (v instanceof TextView && name.contentEquals(((TextView) v).getText())) return (TextView) v;
            if (v instanceof LinearLayout && !(v.isFocusable())) {
                TextView t = headingView((ViewGroup) v, name);
                if (t != null) return t;
            }
        }
        return null;
    }

    /** Scrolls Home to a row and puts the selector on its first card. */
    private void jumpTo(LinearLayout body, String heading, View circle) {
        TextView h = headingView(body, heading);
        if (h == null) {
            if ("Your Teams".equals(heading)) notice("No games of your teams this week");
            else if (circle != null && circle.getVisibility() == View.VISIBLE) {
                // The row it led to is gone (a title was taken out meanwhile): the circle goes, the selector to its neighbour.
                View f = root.findFocus();
                if (f != null && within(f, circle)) {
                    View next = f.focusSearch(View.FOCUS_RIGHT);
                    if (next == null || within(next, circle)) next = f.focusSearch(View.FOCUS_LEFT);
                    if (next != null && !within(next, circle)) next.requestFocus();
                }
                circle.setVisibility(View.GONE);
            }
            return;
        }
        ViewGroup parent = (ViewGroup) h.getParent();
        View row = parent.getChildAt(parent.indexOfChild(h) + 1);
        View first = row == null ? null : firstFocusable(row);
        // The page's glide starts first: the selector's move then waits for it, instead of jumping the page there.
        ScrollView sv = (ScrollView) body.getParent();
        int y = 0;
        for (View v = h; v != body && v != null; v = (View) v.getParent()) y += v.getTop();
        glidePage(sv, Math.max(0, y - px(90)));
        if (first != null) first.requestFocus();
    }

    private static View firstFocusable(View v) {
        if (v.isFocusable() && v.getVisibility() == View.VISIBLE) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = firstFocusable(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    // ---- Games: the followed teams' games at the end of Home; a tracked game at its top ---------------------

    /** The score and status words of each game card, by game, so a live score changes in place. */
    private final java.util.Map<String, TextView[]> gameWords = new java.util.HashMap<>();
    private static final int LIVE_RED = 0xFFFF5A5F, STAR = 0xFFFFC94D;

    /** The games as last fetched, so a Home built again shows them at once. */
    private List<Sports.Game> lastGames;

    /**
     * Puts the games on Home, if Home is showing. With the selector on a game only the scores and times change. The
     * Tracking row at the top is added or taken away only while the page is at its top, so nothing jumps.
     */
    private void showGames(List<Sports.Game> games, java.util.Set<String> tracked) {
        lastGames = games;
        keepTeamLogos(games);
        if (homeGen != gen || tab != HOME || !stack.isEmpty() || homeTrack == null || !homeTrack.isAttachedToWindow()) return;
        View now = getCurrentFocus();
        boolean onGame = now != null && (isInside(now, homeTrack) || isInside(now, homeTeams));
        if (onGame) {
            for (Sports.Game g : games) {
                TextView[] w = gameWords.get(g.id + "@top");
                if (w != null) fillGame(w, g);
                w = gameWords.get(g.id);
                if (w != null) fillGame(w, g);
            }
            return;
        }
        ScrollView sc = homeTrack.getParent() != null && homeTrack.getParent().getParent() instanceof ScrollView ? (ScrollView) homeTrack.getParent().getParent() : null;
        boolean atTop = sc == null || sc.getScrollY() < px(40);
        // The Tracking row is drawn again at the top of the page, or when it neither comes nor goes.
        boolean sameShape = (homeTrack.getChildCount() == 0) == tracked.isEmpty();
        if (atTop || sameShape) {
            for (java.util.Iterator<String> it = gameWords.keySet().iterator(); it.hasNext(); ) if (it.next().endsWith("@top")) it.remove();
            homeTrack.removeAllViews();
            LinearLayout row = null;
            for (Sports.Game g : games) {
                if (!tracked.contains(g.id)) continue;
                if (row == null) row = strip(homeTrack, "Tracking");
                row.addView(gameCard(g, true));
            }
        } else {
            for (Sports.Game g : games) {
                TextView[] w = gameWords.get(g.id + "@top");
                if (w != null) fillGame(w, g);
            }
        }
        for (java.util.Iterator<String> it = gameWords.keySet().iterator(); it.hasNext(); ) {
            String k = it.next();
            if (!k.endsWith("@top") && !k.endsWith("@big")) it.remove();
        }
        homeTeams.removeAllViews();
        LinearLayout row = strip(homeTeams, "Your Teams");
        for (Sports.Game g : games) row.addView(gameCard(g, false));
        row.addView(wide("Edit teams", games.isEmpty() ? "No games this week" : "Add or remove teams", "", 0f, () -> go(this::teamsPage)));
    }

    /** The big leagues' games and Formula 1's sessions as last fetched, so a Home built again shows them at once. */
    private List<Sports.Game> lastBig;

    /**
     * Home's last row, after the Apple TV app's sports rows: every game on now, still to come today and tomorrow, or
     * finished today in the big football leagues, and the current Formula 1 weekend's sessions, each card with a
     * badge (LIVE, Final, the day and time) and opening its channel; in Sports.order's order. A game of a followed
     * team is left to Your Teams. With the selector on the row only the scores and badges change.
     */
    private void showBig(List<Sports.Game> games) {
        lastBig = games;
        if (homeGen != gen || tab != HOME || !stack.isEmpty() || homeBig == null || !homeBig.isAttachedToWindow()) return;
        java.util.Set<String> mine = new java.util.HashSet<>();
        if (lastGames != null) for (Sports.Game g : lastGames) mine.add(g.id.substring(g.id.lastIndexOf(':') + 1));
        // A game kept off the row (a practice just over) is not put on it; one already there gets its Final in place (below).
        List<Sports.Game> show = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (Sports.Game g : games)
            if (g.onRow && !mine.contains(g.id.substring(g.id.lastIndexOf(':') + 1))) show.add(g);
        show = capBig(show, g -> g.playing());
        for (Sports.Game g : show) ids.add(g.id);
        View now = getCurrentFocus();
        // With the selector on the row, or the same games as the row has, only the words change: the row is not
        // built again every minute while a game is on.
        if ((now != null && isInside(now, homeBig)) || ids.equals(bigShown)) {
            for (Sports.Game g : games) {
                TextView[] w = gameWords.get(g.id + "@big");
                if (w != null) fillGame(w, g);
            }
            return;
        }
        bigShown = ids;
        for (java.util.Iterator<String> it = gameWords.keySet().iterator(); it.hasNext(); ) if (it.next().endsWith("@big")) it.remove();
        homeBig.removeAllViews();
        if (show.isEmpty()) return;
        LinearLayout row = strip(homeBig, Sports.bigTitle(Profiles.prefs(this)));
        for (Sports.Game g : show) row.addView(gameCard(g, false, true));
    }

    /** The most cards on the last row: the games on now first, then the rest in their order. */
    static final int BIG_MAX = 24;

    /** At most BIG_MAX of `games`, those playing now first (the rest keep their order). */
    static <T> List<T> capBig(List<T> games, java.util.function.Predicate<T> live) {
        List<T> out = new ArrayList<>();
        for (T g : games) if (live.test(g) && out.size() < BIG_MAX) out.add(g);
        for (T g : games) if (!live.test(g) && out.size() < BIG_MAX) out.add(g);
        return out;
    }

    /** The games on the last row as built, in order, so a fetch with the same ones only changes their words. */
    private List<String> bigShown;

    private static boolean isInside(View v, View box) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (p == box) return true;
        return false;
    }

    /** A team's logo, `sizeDp` square; its short name shows until the logo arrives (and stays if it has none). */
    private View teamMark(Sports.Team t, int sizeDp) {
        FrameLayout mark = new FrameLayout(this);
        TextView letters = text(t.abbr, 11, 0xB3FFFFFF);
        letters.setGravity(Gravity.CENTER);
        letters.setSingleLine(true);
        mark.addView(letters, new FrameLayout.LayoutParams(-1, -1));
        Art logo = new Art(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.shown = () -> letters.setVisibility(View.INVISIBLE);
        mark.addView(logo, new FrameLayout.LayoutParams(-1, -1));
        if (!t.logo.isEmpty()) IptvStore.picture(t.logo, logo, px(sizeDp * 2));
        mark.setLayoutParams(new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp)));
        return mark;
    }

    /** A game: the league, both teams with their logos and scores, when, and where it is on. */
    private View gameCard(final Sports.Game g, final boolean top) {
        return gameCard(g, top, false);
    }

    /**
     * `big`: a card on the last row (a game of the big leagues or an F1 session): OK watches it, Menu only says where;
     * there is no Track, as only followed teams' games are tracked. A race card shows the Grand Prix and the session.
     */
    private View gameCard(final Sports.Game g, final boolean top, final boolean big) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(16), px(12), px(16), px(12));
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackground(idle(card, 16));
        // On the last row a race card is headed by its Grand Prix, and the time or state is a badge at the top left.
        TextView league = text((big && g.race() ? g.away.name : g.leagueName).toUpperCase(Locale.US), 10, 0x99FFFFFF);
        league.setLetterSpacing(0.08f);
        league.setSingleLine(true);
        league.setEllipsize(TextUtils.TruncateAt.END);
        TextView badge = null;
        if (big) {
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            badge = text("", 11, 0xFFFFFFFF);
            badge.setSingleLine(true);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setPadding(px(8), px(2), px(8), px(2));
            badge.setTag("badge");
            head.addView(badge);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginStart(px(10));
            head.addView(league, lp);
            card.addView(head);
        } else {
            card.addView(league);
        }
        TextView[] words = new TextView[6];
        Sports.Team[] both = {g.away, g.home};
        boolean session = big && g.race();
        for (int i = 0; i < 2; i++) {
            Sports.Team t = both[i];
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, px(i == 0 ? 8 : 5), 0, 0);
            View mark = teamMark(t, 24);
            ((LinearLayout.LayoutParams) mark.getLayoutParams()).setMarginEnd(px(10));
            // A session card: the F1 mark and the session in large type, then the leader or the circuit beneath it.
            if (session && i == 1) mark.setVisibility(View.INVISIBLE);
            line.addView(mark);
            String rank = t.rank <= 25 ? t.rank + "  " : "";
            TextView name = text(rank + t.name + (t.fav ? "  \u2605" : ""), session ? (i == 0 ? 19 : 13) : 15, 0xFFFFFFFF);
            if (session && i == 0) name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            if (t.fav) {
                android.text.SpannableString sp = new android.text.SpannableString(name.getText());
                sp.setSpan(new android.text.style.ForegroundColorSpan(STAR), sp.length() - 1, sp.length(), 0);
                name.setText(sp);
            }
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView score = text("", 17, 0xFFFFFFFF);
            score.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            score.setPadding(px(10), 0, 0, 0);
            line.addView(score);
            words[i * 2] = name;
            words[i * 2 + 1] = score;
            card.addView(line);
        }
        TextView status = badge;
        if (status == null) {
            status = text("", 12, 0xD9FFFFFF);
            status.setSingleLine(true);
            status.setPadding(0, px(9), 0, 0);
            card.addView(status);
        }
        TextView where = text("", 12, 0x99FFFFFF);
        where.setSingleLine(true);
        where.setEllipsize(TextUtils.TruncateAt.END);
        where.setPadding(0, px(big ? 9 : 2), 0, 0);
        card.addView(where);
        words[4] = status;
        words[5] = where;
        words[0].setTag(g);
        fillGame(words, g);
        gameWords.put(big ? g.id + "@big" : top ? g.id + "@top" : g.id, words);
        card.setOnFocusChangeListener((v, f) -> {
            card.setBackground(f ? lit(card, 16, Ui.FOCUS) : idle(card, 16));
            // On the light selected card the words turn dark; a live game's time stays red, a deeper red.
            card.setTag(R.id.btnResume, f);
            league.setTextColor(f ? 0x99000000 : 0x99FFFFFF);
            fillGame(words, (Sports.Game) words[0].getTag(), f);
            card.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        // OK on a game opens its page, as OK on a film opens the film's: the score, Watch, and where to watch it.
        // (It used to start whatever was found, and with nothing found it left for an app.) Menu still plays at once.
        card.setOnClickListener(v -> {
            Sports.Game tagged = (Sports.Game) words[0].getTag();
            if (tagged == null) return;
            stopPreview();
            SportsActivity.open(this, tagged);
        });
        boolean tracking = g.id.equals(Sports.tracked(Profiles.prefs(this)));
        if (big) tip(card, () -> "Where to watch");
        else tip(card, () -> tracking ? "Stop tracking" : autoTracked(g) ? "Tracked: Track live games is on" : "Track: pull this game to the top");
        card.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_MENU) return false;
            // Opened as the key goes down: Menu pressed again closes the menu on its way down, and opened on the way
            // up it came straight back. Its release while the menu is open is taken by the menu.
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                if (big) watchMenu((Sports.Game) words[0].getTag());
                else gameMenu(g);
            }
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(290), -2);
        lp.setMarginEnd(px(14));
        card.setLayoutParams(lp);
        return card;
    }

    /** Writes a game's scores, time and channel into its card; a live game's time is red, a beaten team grey. */
    private void fillGame(TextView[] w, Sports.Game g) {
        View card = (View) w[0].getParent().getParent();
        fillGame(w, g, Boolean.TRUE.equals(card.getTag(R.id.btnResume)));
    }

    private void fillGame(TextView[] w, Sports.Game g, boolean lit) {
        w[0].setTag(g);
        int ink = lit ? 0xFF111111 : 0xFFFFFFFF, faint = lit ? 0x80000000 : 0x80FFFFFF;
        w[0].setTextColor(ink);
        w[2].setTextColor(ink);
        w[1].setTextColor(ink);
        w[3].setTextColor(ink);
        boolean scored = (g.live() || g.done()) && !g.race();
        boolean badge = "badge".equals(w[4].getTag());
        if (g.race() && badge) {
            // The session in large type; beneath it the leader while it runs, else where it is raced.
            int at = g.home.name.indexOf("   ·   Leader ");
            w[0].setText(at > 0 ? g.home.name.substring(0, at) : g.home.name);
            String place = g.home.nick.isEmpty() || g.away.nick.isEmpty() ? g.home.nick + g.away.nick : g.home.nick + ", " + g.away.nick;
            w[2].setText(at > 0 ? g.home.name.substring(at + 7) : place.isEmpty() ? "Formula 1" : place);
            w[2].setTextColor(lit ? 0x99000000 : 0x99FFFFFF);
        } else if (g.race()) {
            w[2].setText(g.home.name);                    // the session, and the leader while it runs
        }
        w[1].setText(scored ? g.away.score : "");
        w[3].setText(scored ? g.home.score : "");
        if (g.done()) {
            double a = number(g.away.score), h = number(g.home.score);
            w[0].setAlpha(a < h ? 0.55f : 1f);
            w[1].setTextColor(a < h ? faint : ink);
            w[2].setAlpha(h < a ? 0.55f : 1f);
            w[3].setTextColor(h < a ? faint : ink);
        }
        if (badge) {
            // A small pill: red with a dot while on, grey once over, plain for a time to come.
            w[4].setText(g.live() ? "\u25CF  " + Sports.badge(g) : Sports.badge(g));
            w[4].setTextColor(g.live() ? (lit ? 0xFFC62828 : LIVE_RED) : g.done() ? (lit ? 0x8C000000 : 0x8CFFFFFF) : lit ? 0xD9000000 : 0xE6FFFFFF);
            w[4].setBackground(shape(9, lit ? 0x14000000 : 0x24FFFFFF, 0));
        } else {
            w[4].setText(g.live() ? "\u25CF  LIVE   \u00B7   " + Sports.when(g) : Sports.when(g));
            w[4].setTextColor(g.live() ? (lit ? 0xFFC62828 : LIVE_RED) : lit ? 0xD9000000 : 0xD9FFFFFF);
        }
        w[5].setTextColor(lit ? 0x99000000 : 0x99FFFFFF);
        String on = g.channel != null ? g.channel.name : !g.done() && Sports.appInstalled(this, g) ? g.app + " app" : !g.done() && !Sports.leagueWord(g.path).isEmpty() ? Sports.leagueWord(g.path) + " channels" : !g.app.isEmpty() ? g.app + " app" : g.on.isEmpty() ? "No TV listing yet" : g.on.get(0) + " \u00B7 not in your channels";
        // A finished one has no channel looked for: no "not in your channels" under its Final, only who showed it.
        if (badge && g.done() && g.channel == null && g.app.isEmpty()) w[5].setText(g.on.isEmpty() ? "" : "Was on " + g.on.get(0));
        else w[5].setText("\u25B6  " + on);
    }

    private static double number(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** OK on a game: its channel, else the streaming app (or the app's Appstore page). */
    private void watchGame(Sports.Game g) {
        watchGame(g, false);
    }

    /** `channels`: the viewer chose "Try <league> channels", so those are tried before any app. */
    private void watchGame(Sports.Game g, boolean channels) {
        if (g.done() && g.channel == null) {
            notice(g.race() ? "This session is over" : "This game is over");
            return;
        }
        // The preview stops, and Home's rows are drawn again on the way back, only when something really starts.
        Sports.watch(this, g, this::notice, () -> {
            stopPreview();
            returning = true;
        }, channels);
    }

    /** Whether a game is tracked only because "Track live games" is on (not chosen with Track). */
    private boolean autoTracked(Sports.Game g) {
        SharedPreferences p = Profiles.prefs(this);
        if (g.id.equals(Sports.tracked(p)) || lastGames == null) return false;
        return Sports.trackedIds(p, lastGames).contains(g.id);
    }

    /** Menu on a last-row card: its channel and its streaming app, whichever there are. */
    private void watchMenu(final Sports.Game g) {
        final List<String> words = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (g.channel != null) {
            words.add("Watch on " + g.channel.name);
            acts.add(() -> watchGame(g));
        } else if (!g.done() && !Sports.leagueWord(g.path).isEmpty()) {
            words.add("Try " + Sports.leagueWord(g.path) + " channels");
            acts.add(() -> watchGame(g, true));
        }
        if (!g.app.isEmpty()) {
            words.add("Open " + g.app);
            acts.add(() -> {
                stopPreview();
                if (!Sports.openApp(this, g)) notice("The " + g.app + " app is not on this TV");
            });
        }
        if (words.isEmpty()) {
            // A finished game or session stays on the row with its Final; no channel is looked for, as it is over.
            words.add(g.done() ? (g.race() ? "This session is over" : "This game is over")
                    : g.on.isEmpty() ? "No TV listing yet" : "On " + TextUtils.join(", ", g.on) + ", not in your channels");
            acts.add(() -> {
            });
        }
        menu(g.race() ? g.away.name + "   ·   " + g.home.name : g.away.name + " at " + g.home.name,
                words.toArray(new String[0]), 0, c -> acts.get(c).run());
    }

    /** Menu on a game: track it (pull it to the top of Home), where to watch it, edit teams. */
    private void gameMenu(final Sports.Game g) {
        final SharedPreferences p = Profiles.prefs(this);
        final boolean tracking = g.id.equals(Sports.tracked(p));
        final List<String> words = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (!tracking && autoTracked(g)) {
            // Tracked by the setting, not by Track: "Track this game" would change nothing, and Stop could not stop it.
            words.add("Tracked because Track live games is on (Stage Settings)");
            acts.add(() -> {
            });
        } else {
            words.add(tracking ? "Stop tracking" : "Track this game");
            acts.add(() -> {
                Sports.track(p, tracking ? null : g);
                notice(tracking ? "No longer tracking" : "Tracking " + g.away.name + " at " + g.home.name + ": it is at the top of Home");
                rebuild();
            });
        }
        if (g.channel != null) {
            words.add("Watch on " + g.channel.name);
            acts.add(() -> watchGame(g));
        } else if (!g.done() && !Sports.leagueWord(g.path).isEmpty()) {
            words.add("Try " + Sports.leagueWord(g.path) + " channels");
            acts.add(() -> watchGame(g, true));
        }
        if (!g.app.isEmpty()) {
            words.add("Open " + g.app);
            acts.add(() -> {
                stopPreview();
                if (!Sports.openApp(this, g)) notice("The " + g.app + " app is not on this TV");
            });
        }
        words.add("Edit teams");
        acts.add(() -> go(this::teamsPage));
        menu(g.away.name + " at " + g.home.name, words.toArray(new String[0]), 0, c -> acts.get(c).run());
    }

    /**
     * Your teams and leagues: the leagues one can follow whole, two to a line with their logos and an On/Off
     * capsule; then the teams followed, each with its crest (OK removes one); then Add a team.
     */
    private void teamsPage() {
        LinearLayout col = page("Your teams and leagues", "OK changes   ·   Back: done");
        final LinearLayout body = scrolling(col, 14);
        final SharedPreferences p = Profiles.prefs(this);
        // Whole leagues: every game of the day on Home's leagues row (with the big soccer leagues and Formula 1).
        // Whole leagues, grouped by sport so 24 of them read at a glance: soccer, then racing, then the US leagues
        // and the rest, each group under its own small heading, two tiles a line.
        View firstTile = null;
        String[][] groups = {{"SOCCER", "soccer/"}, {"MOTOR RACING", "racing/"}, {"BASKETBALL, FOOTBALL, HOCKEY, BASEBALL", ""}};
        for (String[] grp : groups) {
            List<String[]> in = new ArrayList<>();
            for (String[] l : Sports.FOLLOWABLE) {
                boolean soccer = l[0].startsWith("soccer/"), racing = l[0].startsWith("racing/");
                if (grp[1].isEmpty() ? !soccer && !racing : l[0].startsWith(grp[1])) in.add(l);
            }
            if (in.isEmpty()) continue;
            TextView lc = caption(grp[0]);
            lc.setPadding(px(4), firstTile == null ? 0 : px(10), 0, px(8));
            body.addView(lc);
            LinearLayout line = null;
            for (int i = 0; i < in.size(); i++) {
                final String[] l = in.get(i);
                if (i % 2 == 0) {
                    line = new LinearLayout(this);
                    line.setClipChildren(false);
                    LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(640), -2);
                    ll.bottomMargin = px(8);
                    body.addView(line, ll);
                }
                final TextView[] pill = new TextView[1];
                final LinearLayout tile = choice(leagueMark(l[0], l[1]), l[1], null, () -> {
                    boolean on = !Sports.leagues(p).contains(l[0]);
                    Sports.followLeague(p, l[0], on);
                    onOff(pill[0], on);
                    notice(on ? "Every " + l[1] + " game is on Home now" : l[1] + " games taken off Home");
                });
                pill[0] = onOffPill(Sports.leagues(p).contains(l[0]));
                tile.addView(pill[0]);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
                if (i % 2 == 0) tl.rightMargin = px(8);
                line.addView(tile, tl);
                if (firstTile == null) firstTile = tile;
            }
            // An odd count leaves the last line half full: an empty half keeps the tiles the same width.
            if (in.size() % 2 == 1 && line != null) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        TextView cap = caption("YOUR TEAMS");
        cap.setPadding(px(4), px(18), 0, px(8));
        body.addView(cap);
        final LinearLayout[] add = new LinearLayout[1];
        List<String[]> mine = Sports.teams(p);
        if (mine.isEmpty()) {
            TextView none = text("No teams yet. Add one below.", 13, 0x99FFFFFF);
            none.setPadding(px(4), 0, 0, px(10));
            body.addView(none);
        }
        for (final String[] t : mine) {
            final LinearLayout[] r = new LinearLayout[1];
            r[0] = choice(crest(t), t[2], t[3], () -> {
                Sports.remove(p, t);
                notice(t[2] + " (" + t[3] + ") removed");
                int at = body.indexOfChild(r[0]);
                body.removeView(r[0]);
                // The team after it, else the nearest focusable one before it (the note under the list never takes it).
                View next = at < body.getChildCount() ? body.getChildAt(at) : null;
                for (int k = Math.min(at, body.getChildCount()) - 1; (next == null || !next.isFocusable()) && k >= 0; k--) next = body.getChildAt(k);
                if (next != null && next.isFocusable()) next.requestFocus();
                else add[0].requestFocus();
            });
            TextView rm = text("Remove", 13, 0x80FFFFFF);
            rm.setPadding(px(12), 0, 0, 0);
            r[0].addView(rm);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(px(640), -2);
            rl.bottomMargin = px(8);
            body.addView(r[0], rl);
        }
        FrameLayout plus = markTile("+", 36);
        ((TextView) plus.getChildAt(0)).setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        add[0] = choice(plus, "Add a team", "Search every sport ESPN covers", () -> go(this::addTeam));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(px(640), -2);
        al.bottomMargin = px(8);
        body.addView(add[0], al);
        (firstTile != null ? firstTile : add[0]).setTag("first");
        TextView note = text("Each team's game on now or next shows in Your Teams at the end of Home. Menu on a game tracks it: that game moves to the top. Scores and fixtures: ESPN.", 12, 0x99FFFFFF);
        note.setLineSpacing(0f, 1.25f);
        note.setPadding(px(4), px(10), px(340), px(18));
        body.addView(note);
    }

    /** A row or tile of the teams page: a mark at the left, a name (and a quieter line under it), white when selected. */
    private LinearLayout choice(View mark, String name, String under, final Runnable press) {
        final LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(12), px(10), px(16), px(10));
        r.setMinimumHeight(px(56));
        r.addView(mark, new LinearLayout.LayoutParams(px(36), px(36)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(12), 0, 0, 0);
        TextView n = text(name, 15, 0xFFFFFFFF);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(n);
        if (under != null && !under.isEmpty()) {
            TextView u = text(under, 12, 0x99FFFFFF);
            u.setSingleLine(true);
            u.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(u);
        }
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setBackground(idle(r, 14));
        r.setFocusable(true);
        r.setClickable(true);
        r.setOnFocusChangeListener((x, f) -> r.setBackground(f ? lit(r, 14, Ui.FOCUS) : idle(r, 14)));
        r.setOnClickListener(x -> press.run());
        return r;
    }

    /** A small capsule saying whether a league is followed: green when On, quiet grey when Off. */
    private TextView onOffPill(boolean on) {
        TextView t = text("", 12, 0xFFFFFFFF);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(px(44));
        t.setPadding(px(10), px(3), px(10), px(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = px(8);
        t.setLayoutParams(lp);
        onOff(t, on);
        return t;
    }

    private void onOff(TextView t, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(200));
        if (on) g.setColor(0xFF30D158);
        else {
            g.setColor(0x268E8E93);
            g.setStroke(Math.max(1, px(0.75f)), 0x668E8E93);
        }
        t.setBackground(g);
        t.setText(on ? "On" : "Off");
        // Dark words on the green read on a white (selected) tile too; Off's grey words are inked like the rest.
        t.setTextColor(on ? 0xFF0B2E14 : 0xB8FFFFFF);
    }

    /** A rounded tile holding a name's initials, `sizeDp` square: the mark until (or unless) a logo arrives. */
    private FrameLayout markTile(String initials, int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x26FFFFFF);
        bg.setCornerRadius(px(sizeDp / 4f));
        bg.setStroke(Math.max(1, px(0.75f)), 0x558E8E93);
        f.setBackground(bg);
        TextView t = text(initials, initials.length() > 2 ? 10 : 12, 0xD9FFFFFF);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    /** Up to three initials of a name ("Men's College Basketball" gives MCB); a short all-capitals name stays whole (NBA). */
    static String initials(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) return "?";
        if (n.length() <= 4 && n.indexOf(' ') < 0 && n.equals(n.toUpperCase(Locale.US))) return n;
        StringBuilder b = new StringBuilder();
        for (String w : n.split("[\\s\\-/]+")) {
            if (w.isEmpty() || !Character.isLetterOrDigit(w.charAt(0))) continue;
            b.append(Character.toUpperCase(w.charAt(0)));
            if (b.length() == 3) break;
        }
        return b.length() == 0 ? n.substring(0, 1).toUpperCase(Locale.US) : b.toString();
    }

    /** League badges already read this run, by address. */
    private static final android.util.LruCache<String, android.graphics.Bitmap> LEAGUE_BADGES = new android.util.LruCache<>(48);

    /** A league's logo on its tile: kept by ChannelLogos (the channel tiles' badges), fetched off the main thread; initials meanwhile. */
    private FrameLayout leagueMark(String path, String name) {
        final FrameLayout f = markTile(initials(name), 36);
        final String url = Sports.leagueLogoUrl(path);       // the dark-background logo: the plain one is rejected as one colour
        if (url.isEmpty()) return f;
        final ImageView im = new ImageView(this);
        im.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER);
        f.addView(im, lp);
        android.graphics.Bitmap b = LEAGUE_BADGES.get(url);
        if (b != null) {
            showMark(f, im, b, DARK_BADGES.contains(url));
            return f;
        }
        // Read as the Sports page reads its league logos (and from the same store): the channel badges' loader
        // turns a logo of one flat colour away as broken, and the Premier League's, La Liga's and others are such.
        final java.io.File dir = new java.io.File(getCacheDir(), "sport_logos");
        Ui.work(() -> {
            final android.graphics.Bitmap kept = SportsActivity.logoFile(dir, url);
            if (kept == null) return;
            final boolean dark = GuideActivity.darkLogo(ChannelLogos.measure(kept)[0]);
            main.post(() -> {
                LEAGUE_BADGES.put(url, kept);
                if (dark) DARK_BADGES.add(url);
                showMark(f, im, kept, dark);
            });
        });
        return f;
    }

    /** League logos too dark for the dark tile (navy, black): they are shown on a light one. */
    private static final java.util.Set<String> DARK_BADGES = new java.util.HashSet<>();

    private void showMark(FrameLayout f, ImageView im, android.graphics.Bitmap b, boolean dark) {
        im.setImageBitmap(b);
        f.getChildAt(0).setVisibility(View.INVISIBLE);
        if (dark) {
            int[] glass = ChannelLogos.glass(0f);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, glass);
            g.setCornerRadius(px(36 / 4f));
            f.setBackground(g);
        }
    }

    /** A followed team's crest, from the logo ESPN gave with its games (kept for when it has none this week); initials meanwhile. */
    private FrameLayout crest(String[] team) {
        FrameLayout f = markTile(initials(team[2]), 36);
        String url = teamLogo(team);
        if (url.isEmpty()) return f;
        final View letters = f.getChildAt(0);
        Art logo = new Art(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.shown = () -> letters.setVisibility(View.INVISIBLE);
        f.addView(logo, new FrameLayout.LayoutParams(px(26), px(26), Gravity.CENTER));
        IptvStore.picture(url, logo, px(52));
        return f;
    }

    /** Where a followed team's logo is kept: one key per team and league (a football club's in any competition). */
    static String teamLogoKey(String path, String id) {
        return "sport_logo:" + (path.startsWith("soccer/") ? "soccer" : path) + ":" + id;
    }

    /** A followed team's logo: from the games read this run, else the one kept when last seen; "" if never seen. */
    private String teamLogo(String[] team) {
        SharedPreferences p = Profiles.prefs(this);
        String key = teamLogoKey(team[0], team[1]);
        for (List<Sports.Game> games : java.util.Arrays.asList(lastGames, lastBig)) {
            if (games == null) continue;
            for (Sports.Game g : games)
                for (Sports.Team t : new Sports.Team[]{g.away, g.home})
                    if (team[1].equals(t.id) && !t.logo.isEmpty() && key.equals(teamLogoKey(g.path, t.id))) {
                        if (!t.logo.equals(p.getString(key, ""))) p.edit().putString(key, t.logo).apply();
                        return t.logo;
                    }
        }
        return p.getString(key, "");
    }

    /** Keeps the logo of each followed team in `games`, so the teams page has its crest in a week without games. */
    private void keepTeamLogos(List<Sports.Game> games) {
        SharedPreferences p = Profiles.prefs(this);
        SharedPreferences.Editor e = null;
        for (Sports.Game g : games)
            for (Sports.Team t : new Sports.Team[]{g.away, g.home}) {
                if (!t.fav || t.logo.isEmpty() || t.id.isEmpty()) continue;
                String key = teamLogoKey(g.path, t.id);
                if (t.logo.equals(p.getString(key, ""))) continue;
                if (e == null) e = p.edit();
                e.putString(key, t.logo);
            }
        if (e != null) e.apply();
    }

    /** A box for words and the teams that match, from every sport ESPN covers. */
    private void addTeam() {
        LinearLayout col = page("Add a team", "Type a team, then pick it   \u00B7   Back: done");
        final LinearLayout body = scrolling(col, 14);
        final EditText box = field("Team or city, for example Knicks, Arsenal, Gonzaga", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.bottomMargin = px(14);
        body.addView(phoneRow(box, px(640), "Add a team", "Team or city"), bl);
        box.setTag("first");
        final LinearLayout found = new LinearLayout(this);
        found.setOrientation(LinearLayout.VERTICAL);
        body.addView(found);
        final SharedPreferences p = Profiles.prefs(this);
        // OK on the keyboard (Search) asked for these results: once they are in, the selector goes to the first.
        final boolean[] focusAfter = {false};
        final Runnable look = () -> {
            final String q = box.getText().toString().trim();
            if (q.length() < 2) {
                focusAfter[0] = false;
                return;
            }
            Ui.work(() -> {
                final List<String[]> teams = Sports.search(q);
                main.post(() -> {
                    if (!q.equals(box.getText().toString().trim())) return;
                    found.removeAllViews();
                    if (teams == null) {
                        focusAfter[0] = false;
                        found.addView(text("Couldn't reach ESPN. Check the connection and search again.", 13, 0x99FFFFFF));
                        return;
                    }
                    if (teams.isEmpty()) {
                        focusAfter[0] = false;
                        found.addView(text("No teams found for " + q, 13, 0x99FFFFFF));
                        return;
                    }
                    for (final String[] t : teams) {
                        boolean have = false;
                        for (String[] f : Sports.teams(p)) have |= f[0].equals(t[0]) && f[1].equals(t[1]);
                        final LinearLayout[] r = new LinearLayout[1];
                        r[0] = setting(found, t[2], t[3] + (have ? "   \u00B7   Following" : ""), () -> {
                            Sports.add(p, t);
                            value(r[0], t[3] + "   \u00B7   Following");
                            notice(t[2] + " added to Your Teams");
                        });
                    }
                    if (focusAfter[0]) {
                        focusAfter[0] = false;
                        found.getChildAt(0).requestFocus();
                    }
                });
            });
        };
        box.setOnEditorActionListener((v, id, e) -> {
            // The results come in a moment later (off the screen's thread): the selector moves when they are in,
            // not to whatever the search before left here.
            focusAfter[0] = true;
            look.run();
            return false;
        });
        box.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                focusAfter[0] = false;               // still typing: the selector stays in the box
                main.removeCallbacks(look);
                main.postDelayed(look, 500);
            }
        });
    }

    /** "S1, E3 · 12m" for an episode, "1h 12m left" for a film: what a Continue Watching card says on its picture. */
    /** "Up next · S1, E3" for the episode after one watched to its end. */
    private static String upNextLine(String sub) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^S(\\d+)\\s*E(\\d+)").matcher(sub == null ? "" : sub);
        return m.find() ? "Up next · S" + m.group(1) + ", E" + m.group(2) : "Up next";
    }

    private static String episodeLine(String sub, long left) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^S(\\d+)\\s*E(\\d+)").matcher(sub == null ? "" : sub);
        return m.find() ? "S" + m.group(1) + ", E" + m.group(2) + " · " + shortLeft(left) : shortLeft(left) + " left";
    }

    /**
     * Home's picture at the top, as on the Apple TV app: a wide still of one title at a time, its name and a line
     * at the lower left, Play and two round buttons, and dots for which one this is. It moves on by itself every
     * few seconds, but never while the selector is on it.
     */
    /** Home's picture at the top, while Home is showing. */
    private View heroView;

    private FrameLayout homeHero(LinearLayout body, final List<Object[]> heroes, final int mine) {
        final FrameLayout hero = new FrameLayout(this);
        heroView = hero;
        hero.setClipChildren(false);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, px(336));
        hl.setMargins(0, -px(20), 0, px(4));
        body.addView(hero, hl);
        final Art still = new Art(this);
        still.cropFromTop(0.2f);                      // as on a title's page: heads stay in the picture
        still.setCropToPadding(true);                 // the picture stays inside its own box
        still.setAlpha(0f);
        // The picture itself fades out at its foot, into whatever page is behind it: a shade painted over it in a
        // fixed dark colour ended in a hard line where the picture stopped. The cut wipes the picture away there
        // (it is drawn "out" of the picture's own layer), so the wallpaper shows through.
        FrameLayout picture = new FrameLayout(this);
        picture.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        picture.addView(still, new FrameLayout.LayoutParams(-1, -1));
        View fromLeft = new View(this);              // in the layer too: the cut fades its dark edge with the picture
        fromLeft.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xE6060609, 0x99060609, 0x00060609}));
        picture.addView(fromLeft, new FrameLayout.LayoutParams(px(640), -1));
        View cut = new View(this);
        cut.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xFF000000, 0x99000000, 0x00000000}));
        android.graphics.Paint out = new android.graphics.Paint();
        out.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
        cut.setLayerType(View.LAYER_TYPE_HARDWARE, out);
        picture.addView(cut, new FrameLayout.LayoutParams(-1, px(150), Gravity.BOTTOM));
        hero.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        View fromBottom = new View(this);
        fromBottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x00090A0E, 0x8C090A0E, 0x00090A0E}));
        hero.addView(fromBottom, new FrameLayout.LayoutParams(-1, px(170), Gravity.BOTTOM));   // clear at its foot too: no line
        View fromTop = new View(this);
        fromTop.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x99060609, 0x00060609}));
        hero.addView(fromTop, new FrameLayout.LayoutParams(-1, px(90), Gravity.TOP));

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setGravity(Gravity.BOTTOM);
        words.setClipChildren(false);
        words.setClipToPadding(false);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(px(600), -1, Gravity.BOTTOM | Gravity.START);
        wl.setMargins(px(64), 0, 0, px(22));
        hero.addView(words, wl);
        final TextView why = text(" ", 12, 0xB3FFFFFF);
        why.setSingleLine(true);
        words.addView(why);
        final TextView title = text(" ", 30, 0xFFFFFFFF);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setLines(2);
        title.setGravity(Gravity.BOTTOM);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setShadowLayer(12f, 0f, 2f, 0x80000000);
        words.addView(title, new LinearLayout.LayoutParams(px(560), -2));
        final TextView facts = text(" ", 13, 0xD9FFFFFF);
        facts.setSingleLine(true);
        facts.setPadding(0, px(6), 0, 0);
        words.addView(facts, new LinearLayout.LayoutParams(px(560), -2));
        LinearLayout acts = new LinearLayout(this);
        acts.setGravity(Gravity.CENTER_VERTICAL);
        acts.setClipChildren(false);
        acts.setClipToPadding(false);
        acts.setPadding(0, px(16), 0, 0);
        words.addView(acts);
        final TextView hint = text(" ", 12, 0x99FFFFFF);
        hint.setSingleLine(true);
        hint.setPadding(px(2), px(8), 0, 0);
        words.addView(hint, new LinearLayout.LayoutParams(px(300), -2));
        final int[] at = {0};
        final LinearLayout dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < heroes.size(); i++) {
            View dot = new View(this);
            dot.setBackground(shape(-1, 0xFFFFFFFF, 0));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(6), px(6));
            dl.setMargins(px(3), 0, px(3), 0);
            dots.addView(dot, dl);
        }
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dlp.bottomMargin = px(14);
        hero.addView(dots, dlp);

        final LinearLayout[] play = new LinearLayout[1];
        final java.util.function.IntConsumer[] show = new java.util.function.IntConsumer[1];
        show[0] = i -> {
            at[0] = (i + heroes.size()) % heroes.size();
            final Object[] h = heroes.get(at[0]);
            final Xtream.Item x = (Xtream.Item) h[0];
            final String[] jw = (String[]) h[1];
            why.setText((String) h[2]);
            title.setText(x.clean);
            List<String> f = new ArrayList<>();
            f.add(x.kind == Xtream.SERIES ? "Series" : "Film");
            String year = jw != null && !jw[1].isEmpty() ? jw[1] : x.year;
            if (!year.isEmpty()) f.add(year);
            if (!x.lang.isEmpty()) f.add(capitalised(java.util.Collections.singletonList(x.lang)));
            android.text.SpannableStringBuilder line = new android.text.SpannableStringBuilder(TextUtils.join("   ·   ", f));
            CharSequence sc = jw == null ? "" : scoreWords(jw.length > 5 ? jw[5] : "", jw[2], 2, "    ");
            if (sc.length() > 0) line.append("      ").append(sc);
            facts.setText(line);
            IptvStore.Seen left = x.kind == Xtream.SERIES ? null : IptvStore.seen(this, x.key());
            boolean resume = left != null && !left.finished() && left.pos > 30_000;
            setPlay(play[0], resume ? shortLeft(left.dur - left.pos) + " left" : x.kind == Xtream.SERIES ? "Episodes" : "Play",
                    resume ? left.pos / (float) left.dur : 0f);
            for (int k = 0; k < dots.getChildCount(); k++) dots.getChildAt(k).setAlpha(k == at[0] ? 1f : 0.35f);
            still.animate().cancel();
            still.setAlpha(0f);
            still.shown = null;
            final int which = at[0];
            Ui.work(() -> {
                String wide = jw != null ? Charts.backdrop(jw) : "";
                if (wide.isEmpty() && Xtream.WIDE.containsKey(x.key())) wide = Xtream.WIDE.get(x.key());
                final String pic = wide.isEmpty() ? x.icon : wide;
                final boolean poster = wide.isEmpty();
                main.post(() -> {
                    if (mine != gen || which != at[0]) return;
                    // The first wide picture is what the next welcome opens on (from the stick's own store).
                    if (!poster && which == 0) {
                        SharedPreferences wp = Profiles.prefs(this);
                        if (!pic.equals(wp.getString("iptv_welcome_pic", "")))
                            wp.edit().putString("iptv_welcome_pic", pic).putString("iptv_welcome_name", x.clean).apply();
                    }
                    still.shown = () -> still.post(() -> {
                        still.animate().cancel();
                        still.setAlpha(0f);
                        still.animate().alpha(poster ? 0.4f : 1f).setDuration(Ui.REVEAL_MS).start();
                    });
                    IptvStore.picture(pic, still, poster ? px(200) : getResources().getDisplayMetrics().widthPixels);   // the still fills the screen: decoded that wide
                });
            });
        };
        play[0] = playButton("Play", 0f, () -> {
            Xtream.Item x = (Xtream.Item) heroes.get(at[0])[0];
            if (x.kind == Xtream.SERIES) go(() -> title(x));
            else playFilm(x, false);
        });
        play[0].setTag("first");
        acts.addView(play[0]);
        acts.addView(roundButton(Glyph.INFO, "About this title", hint, () -> {
            final Xtream.Item x = (Xtream.Item) heroes.get(at[0])[0];
            go(() -> title(x));
        }));
        if (heroes.size() > 1) acts.addView(roundButton(Glyph.CHEVRON, "Next", hint, () -> show[0].accept(at[0] + 1)));
        show[0].accept(0);
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (mine != gen || !hero.isAttachedToWindow()) return;
            View f = root.findFocus();
            // Only while IPTV is in front: behind the player or another app it must not fetch pictures every few seconds.
            if (heroes.size() > 1 && hasWindowFocus() && (f == null || !within(f, hero))) show[0].accept(at[0] + 1);
            main.postDelayed(tick[0], 9000);
        };
        main.postDelayed(tick[0], 9000);
        return hero;
    }

    /** The titles of a Watch Next list that this account has, in the list's order: at most sixteen. */
    /**
     * As below, without the titles marked Watched when Watch Next's "Hide what I've watched" is on: for the
     * recommendation, chart and followed-people rows (never the watchlist, which goes through `matched`).
     */
    private List<Xtream.Item> playable(List<String[]> titles, int most) {
        return matched(Library.unwatched(Profiles.prefs(this), titles), most);
    }

    private List<Xtream.Item> matched(List<String[]> titles, int most) {
        List<Xtream.Item> out = new ArrayList<>();
        if (titles == null) return out;

        for (String[] t : titles) {
            if (out.size() >= most) break;
            try {
                // The account may have the title in several languages and qualities: the best one for this owner stands for it.
                List<Xtream.Item> have = db.matches(t[0], t[1], t[3].startsWith("ts"), Xtream.rank(this));
                // In a child's profile, only titles from categories the child may see (as the lists do).
                if (Profiles.kid(this)) {
                    List<Xtream.Item> ok = new ArrayList<>();
                    for (Xtream.Item v : have) if (allowed(v) != null) ok.add(v);
                    have = ok;
                }
                if (have.isEmpty()) continue;
                int same = 0;
                for (Xtream.Item v : have) if (v.year.equals(have.get(0).year)) same++;
                have.get(0).versions = Math.max(1, same);
                out.add(have.get(0));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** The card that ends a row: the size of a poster, in glass, opening the whole list. */
    private View seeAll(final Runnable open) {
        return seeAll(open, "See all");
    }

    /** As above, with its own words under the arrow. */
    private View seeAll(final Runnable open, String label) {
        final FrameLayout card = new FrameLayout(this);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackground(idle(card, 10));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setGravity(Gravity.CENTER);
        TextView arrow = text("\u203A", 30, 0xFFFFFFFF);
        arrow.setGravity(Gravity.CENTER);
        words.addView(arrow);
        TextView say = text(label, 14, 0xE6FFFFFF);
        say.setGravity(Gravity.CENTER);
        say.setMaxLines(2);                     // "More in Encore" is wider than the card: it wraps, never cut
        say.setPadding(px(6), 0, px(6), 0);
        words.addView(say);
        card.addView(words, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        card.setOnFocusChangeListener((v, f) -> {
            card.setBackground(f ? lit(card, 10, Ui.FOCUS) : idle(card, 10));
            card.animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        card.setOnClickListener(v -> open.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(118), px(177));
        lp.setMargins(px(5), px(5), px(8), 0);
        card.setLayoutParams(lp);
        return card;
    }

    /** Opens a library on everything, newest first, with the selector in its list. */
    private void newest(int kind) {
        Profiles.prefs(this).edit().putInt("iptv_order" + kind, 0).apply();
        leftCat[kind] = 0;
        leftPos[kind] = -1;
        intoList = true;
        // The selector goes to the library's own tab first. Left on a card that is about to vanish, it would fall
        // onto whichever tab is first, and that tab would then show its own screen.
        if (tabButtons[tabOf(kind)] != null) tabButtons[tabOf(kind)].requestFocus();
        main.removeCallbacksAndMessages(tabToken);
        showTab(tabOf(kind));
    }

    /**
     * Draws the current tab's screen again (a language or a filter changed what belongs on it). The selector
     * waits on the tab's own button meanwhile, so it cannot wander onto another tab and change the screen.
     */
    private void refill() {
        gen++;
        if (tabButtons[tab] != null) tabButtons[tab].requestFocus();
        content.removeAllViews();
        fill();
        main.removeCallbacksAndMessages(tabToken);
    }

    private int shelfAt;

    /**
     * Puts the selector on item `at` of `rv` as soon as a layout has made it (a jump to a far place lays it out a
     * frame or two later), trying for about half a second; then `otherwise`, if given. Given up when the screen
     * changes, or when the viewer has already moved the selector somewhere of their own.
     */
    private void focusWhenBound(final RecyclerView rv, final int at, final Runnable otherwise) {
        final int mine = gen;
        final int[] tries = {0};
        final Runnable[] look = new Runnable[1];
        look[0] = () -> {
            if (mine != gen || !rv.isAttachedToWindow()) return;
            View now = root.findFocus();
            if (now != null && now != capsule && !within(now, rv)) return;        // moved by hand meanwhile
            RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(at);
            if (h != null && h.itemView.requestFocus()) {
                navLog("selector on poster " + at);
                return;
            }
            if (++tries[0] < 12) rv.postDelayed(look[0], 40);
            else if (otherwise != null) otherwise.run();
        };
        rv.post(look[0]);
    }

    /** A whole list as a grid on a page of its own: what See all opens. */
    private void shelf(String heading, final java.util.concurrent.Callable<List<Xtream.Item>> source) {
        final int mine = gen;
        final boolean back = backing;
        LinearLayout col = page(heading, "Menu: options   \u00B7   Back: return");
        final RecyclerView grid = new RecyclerView(this);
        grid.setLayoutManager(new GlideGrid(6));
        grid.setHasFixedSize(true);
        grid.setItemViewCacheSize(12);
        grid.getRecycledViewPool().setMaxRecycledViews(0, 18);          // see sectionTab: no poster built per row
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        int spill = px(24);
        grid.setPadding(spill, px(18), spill, px(60));
        grid.setItemAnimator(null);
        // In a window that cuts what scrolls past its top (as scrolling() does): the row scrolled away was drawn
        // over the heading. The window reaches past the grid's sides, so a selected poster still grows whole.
        FrameLayout window = new FrameLayout(this);
        window.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, 0, 1f);
        gl.setMargins(-px(8) - spill, 0, -px(8) - spill, 0);
        col.addView(window, gl);
        final TextView wait = text("One moment\u2026", 14, 0xB8FFFFFF);
        col.addView(wait, 1);
        final Runnable screen = current;
        // Back: the page as it was, at once. Not the lists the viewer changes from a title's page (the watchlist,
        // favourites, people followed): a title just taken off one must be gone from it.
        final boolean own = heading.equals("Your Watchlist") || heading.equals("Favourites") || heading.equals("From People You Follow");
        final List<Xtream.Item> had = back && !own ? keptShelf.get(screen) : null;
        final Runnable ask = () -> {
            List<Xtream.Item> got = had;
            if (got == null) {
                try {
                    got = source.call();
                } catch (Exception e) {
                    got = new ArrayList<>();
                }
            }
            final List<Xtream.Item> all = got;
            final Runnable show = () -> {
                if (mine != gen) return;
                keptShelf.put(screen, all);
                navLog("shelf " + all.size() + (had != null ? " kept" : " asked"));
                wait.setText(all.isEmpty() ? "Nothing here yet." : "");
                wait.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
                grid.setAdapter(new RecyclerView.Adapter<Cell>() {
                    @NonNull
                    @Override
                    public Cell onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                        Cell c = posterCell(-1);
                        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
                        lp.setMargins(px(4), px(4), px(4), px(10));
                        c.itemView.setLayoutParams(lp);
                        return c;
                    }

                    @Override
                    public void onBindViewHolder(@NonNull final Cell h, int position) {
                        final Xtream.Item x = all.get(position);
                        bindPoster(h, x);
                        h.itemView.setOnClickListener(v -> {
                            shelfAt = h.getBindingAdapterPosition();
                            activate(x, null);
                        });
                        // Menu keeps the place as OK does, so Back from what its Play started comes back to it.
                        h.itemView.setOnKeyListener((v, code, e) -> {
                            if (code == KeyEvent.KEYCODE_MENU) shelfAt = h.getBindingAdapterPosition();
                            return quickKey(code, e, x, null, null, () -> notifyItemChanged(h.getBindingAdapterPosition()), null, null);
                        });
                        tip(h.itemView, () -> "Options");        // the bottom-right hint, as quickOnMenu gives every other card
                    }

                    @Override
                    public int getItemCount() {
                        return all.size();
                    }
                });
                final int at = back ? Math.min(shelfAt, all.size() - 1) : 0;
                if (at > 0) grid.scrollToPosition(at);
                focusWhenBound(grid, Math.max(0, at), null);
            };
            if (had != null) show.run();
            else main.post(show);
        };
        if (had != null) ask.run();
        else Ui.work(ask);
    }

    /** A titled row that scrolls sideways. Returns the row to put cards in. */
    private LinearLayout strip(LinearLayout body, String heading) {
        TextView h = text(heading, 17, 0x80FFFFFF);
        h.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.setPadding(px(64), px(body.getChildCount() == 0 ? 4 : 22), 0, px(8));
        h.setTranslationX(0);
        body.addView(h);
        HorizontalScrollView hs = sideways();
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(58), px(10), px(58), px(12));
        hs.addView(row);
        body.addView(hs);
        head(h, hs);
        return row;
    }

    /** A landscape card for Continue Watching and channels: a small picture, a name, a line, a progress line. */
    private View wide(String name, String sub, String icon, float done, final Runnable press) {
        final LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(px(12), px(12), px(18), px(12));
        t.setFocusable(true);
        t.setClickable(true);
        t.setBackground(idle(t, 16));
        // A channel's logo, whole (logos are wide or square, so never cropped), on a soft tile; the channel's
        // initials show until a logo arrives, and stay when it has none.
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundColor(0x1FFFFFFF);
        round(tile, 10);
        final TextView letters = text(IptvStore.monogram(name), 18, 0xD9FFFFFF);
        letters.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        letters.setGravity(Gravity.CENTER);
        tile.addView(letters, new FrameLayout.LayoutParams(-1, -1));
        final Art pic = new Art(this);
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setPadding(px(6), px(6), px(6), px(6));
        pic.shown = () -> letters.setVisibility(View.INVISIBLE);
        tile.addView(pic, new FrameLayout.LayoutParams(-1, -1));
        IptvStore.picture(icon, pic, px(84));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(84), px(64));
        pl.setMarginEnd(px(14));
        t.addView(tile, pl);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        final TextView n = text(name, 15, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(n);
        final TextView s = text(sub, 12, 0xB8FFFFFF);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(0, px(3), 0, 0);
        words.addView(s);
        if (done > 0f) {
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(3));
            bl.topMargin = px(9);
            words.addView(progress(done), bl);
        }
        t.addView(words, new LinearLayout.LayoutParams(px(200), -2));
        t.setOnFocusChangeListener((v, f) -> {
            t.setBackground(f ? lit(t, 16, Ui.FOCUS) : idle(t, 16));
            t.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
        });
        t.setOnClickListener(v -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(14));
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * A channel's look for its card, read off the main thread: {its logo (the home screen's kept one, else the
     * provider's picture kept on the stick) or null, the glass behind it {top, bottom}, what is on now or ""}.
     */
    private Object[] channelLook(Xtream.Item x) {
        android.graphics.Bitmap logo = null;
        try {
            logo = ChannelLogos.kept(this, x.key(), x.name);
            if (logo == null) logo = IptvStore.stored(this, x.icon, 240);
        } catch (Throwable ignored) {
        }
        int[] glass = ChannelLogos.glass(logo != null ? ChannelLogos.measure(logo)[0] : 1f);
        return new Object[]{logo, glass, HomeChannels.nowOn(this, x.key())};
    }

    /**
     * A channel on Home, as the home screen's own tiles show it: its logo whole on glass light or dark against the
     * logo (its initials until one is found), its name without the provider's country and quality marks, and what
     * is on now under it (its number when that is not known). `tiles` keeps its {logo, letters} by key.
     */
    private View channelCard(Xtream.Item x, Object[] look, java.util.Map<String, ImageView[]> tiles, Runnable press) {
        String nowOn = look != null && look[2] instanceof String ? (String) look[2] : "";
        String plain = HomeChannels.shortName(x.name);
        if (plain.length() > 16) plain = HomeChannels.compactName(plain);     // "Sky Sports PL", as on Home
        final LinearLayout t = (LinearLayout) wide(plain, nowOn.isEmpty() ? "Channel " + x.num : nowOn, "", 0f, press);
        FrameLayout tile = (FrameLayout) t.getChildAt(0);
        TextView letters = (TextView) tile.getChildAt(0);
        ImageView pic = (ImageView) tile.getChildAt(1);
        // A long name gets smaller before it is cut short.
        TextView n = (TextView) ((LinearLayout) t.getChildAt(1)).getChildAt(0);
        if (plain.length() > 18) n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        // Kept so the logo can be set later; the tile remembers its initials, which the logo replaces.
        tiles.put(x.key(), new ImageView[]{pic});
        homeNow.put((TextView) ((LinearLayout) t.getChildAt(1)).getChildAt(1), x);       // its "now on" line, rewritten in place on return
        tile.setTag(R.id.icon, letters);
        if (look != null && look[0] != null) showLogo(new ImageView[]{pic}, (android.graphics.Bitmap) look[0], (int[]) look[1]);
        else {
            letters.setTextColor(0xF2FFFFFF);
            tile.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF34343C, 0xFF1E1E24}));
        }
        return t;
    }

    /** Puts a found logo on a channel card's tile, on its glass, and hides the initials. */
    private void showLogo(ImageView[] t, android.graphics.Bitmap logo, int[] glass) {
        ImageView pic = t[0];
        FrameLayout tile = (FrameLayout) pic.getParent();
        pic.setTag(R.id.icon, null);                  // no picture load of its own may replace it
        pic.setImageBitmap(logo);
        pic.setPadding(px(10), px(9), px(10), px(9));
        if (tile != null) {
            tile.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{glass[0], glass[1]}));
            Object letters = tile.getTag(R.id.icon);
            if (letters instanceof View) ((View) letters).setVisibility(View.INVISIBLE);
        }
    }

    private View progress(float done) {
        LinearLayout bar = new LinearLayout(this);
        bar.setWeightSum(1f);
        bar.setBackground(shape(2, 0x40808080, 0));
        View fill = new View(this);
        fill.setBackground(shape(2, Ui.FOCUS | 0xFF000000, 0));
        bar.addView(fill, new LinearLayout.LayoutParams(0, -1, Math.max(0.02f, Math.min(1f, done))));
        return bar;
    }

    // ---- a library: categories at the left, its titles at the right --------------------------------------

    /** One row or card in a list, with the parts a binder fills in. */
    private static final class Cell extends RecyclerView.ViewHolder {
        TextView name, sub, number, blank, score, marks;
        ImageView picture;
        View frame;

        Cell(View v) {
            super(v);
        }
    }

    /** A selection held as row numbers, read from the database a screenful at a time. */
    /** Of a list's pages read from the store, those kept once there are many: within three of the one in view. */
    static boolean keepPage(int page, int at) {
        return Math.abs(page - at) <= 3;
    }

    private final class Pager {
        long[] ids = new long[0];
        private final SparseArray<List<Xtream.Item>> pages = new SparseArray<>();

        /** The title at `position` only if its page is already read (never reads on the main thread). */
        Xtream.Item peek(int position) {
            List<Xtream.Item> rows = pages.get(position / 48);
            int i = position % 48;
            return rows != null && i < rows.size() ? rows.get(i) : null;
        }

        Xtream.Item at(int position) {
            int page = position / 48;
            List<Xtream.Item> rows = pages.get(page);
            if (rows == null) {
                // Read here, on the main thread, only when the reads ahead have not kept up.
                rows = read(ids, versions, page);
                pages.put(page, rows);
            }
            // Only the far pages go: clearing them all dropped the ones beside this, and the next rows were read
            // again on the main thread while scrolling.
            if (pages.size() > 10) for (int k = pages.size() - 1; k >= 0; k--) if (!keepPage(pages.keyAt(k), page)) pages.removeAt(k);
            // Two pages ahead each way: a held key in the channel list crosses a page in about a second.
            ahead(page + 1);
            ahead(page + 2);
            if (page > 0) ahead(page - 1);
            if (page > 1) ahead(page - 2);
            int i = position % 48;
            return i < rows.size() ? rows.get(i) : null;
        }

        private List<Xtream.Item> read(long[] from, byte[] counts, int page) {
            List<Xtream.Item> rows = db.rows(from, page * 48, 48);
            for (int k = 0; k < rows.size() && counts != null && page * 48 + k < counts.length; k++) rows.get(k).versions = counts[page * 48 + k];
            return rows;
        }

        private final java.util.Set<Integer> coming = new java.util.HashSet<>();

        /** Reads a neighbouring screenful before it is needed, so scrolling into it never waits on the store. */
        private void ahead(final int page) {
            if (page * 48 >= ids.length || pages.get(page) != null || !coming.add(page)) return;
            final long[] from = ids;
            final byte[] counts = versions;
            pageReader.execute(() -> {
                final List<Xtream.Item> rows = read(from, counts, page);
                main.post(() -> {
                    coming.remove(page);
                    if (from == ids && pages.get(page) == null) pages.put(page, rows);
                });
            });
        }

        private byte[] versions;

        void set(IptvDb.Sel now) {
            ids = now.ids;
            versions = now.versions;
            coming.clear();
            pages.clear();
        }
    }

    private int loadGen;
    private final java.util.concurrent.ExecutorService pageReader = java.util.concurrent.Executors.newSingleThreadExecutor();
    /** On a library's screen: Back from the lists returns to the categories first. Null elsewhere. */
    private java.util.function.BooleanSupplier sectionBack;
    /** True while a screen is being rebuilt because Back returned to it. */
    private boolean backing;
    /** Set by See all: the library about to open puts the selector in its list, not on its categories. */
    private boolean intoList;
    /** The drop-down buttons of the screen in front, for opening them from a computer without key presses. */
    private Runnable openSort, openFilter, openCategory, openVersion;
    /** A button (by its first words) to put the selector on once a screen that fills later has filled. */
    private String wantFocus;
    /** True when a list should put the selector back on the title that was opened from it. */
    private boolean restore;
    /** Each section's list as last shown and what it was asked with, for Back (see the section's load). */
    private final IptvDb.Sel[] keptSel = new IptvDb.Sel[3];
    private final String[] keptSelKey = new String[3];
    /** A See-all page's titles as last shown, by its screen, for Back. Gone with the screen. */
    private final java.util.WeakHashMap<Runnable, List<Xtream.Item>> keptShelf = new java.util.WeakHashMap<>();

    /** Back was pressed at this moment (0: not timing): the log says how long each step of coming back took. */
    private long navAt;

    private void navLog(String what) {
        if (navAt == 0) return;
        long took = android.os.SystemClock.uptimeMillis() - navAt;
        if (took > 5000) navAt = 0;
        else Log.i(TAG, "back +" + took + " ms: " + what);
    }

    private void sectionTab(final int kind) {
        final int mine = gen;
        if (db.count(kind) == 0) {
            // Fetched, and the provider had none (an account without series): said so. Fetching only what is
            // missing skipped this library, as it counts as fetched, so the button asks for everything again.
            final boolean none = !Xtream.busy && Xtream.emptyAtProvider(this, kind);
            empty(Xtream.busy ? "Getting " + Xtream.NAMES[kind] + " from your provider…\n\n" + Xtream.status
                    : none ? "Your provider has no " + Xtream.NAMES[kind] + "."
                    : Xtream.NAMES[kind] + " has not been fetched yet.", Xtream.busy ? null : none ? "Ask again" : "Fetch it now", () -> {
                Xtream.refresh(this, !none, null);
                rebuild();
            });
            if (Xtream.busy) main.postDelayed(() -> {
                if (mine == gen && tab == tabOf(kind) && stack.isEmpty() && content != null) {
                    content.removeAllViews();
                    sectionTab(kind);
                }
            }, 1000);
            return;
        }
        final boolean posters = kind != Xtream.LIVE;
        final SharedPreferences store = Profiles.prefs(this);
        final List<Xtream.Cat> cats = db.cats(kind);
        final List<String> hide = shut(kind, cats);
        final List<String[]> names = new ArrayList<>();           // {category id, name}
        names.add(new String[]{"*", "All"});
        names.add(new String[]{"+", "Favourites"});
        // Live TV: what each entry at the left holds, as the provider's own categories (for the Category button).
        final java.util.Map<String, List<Xtream.Cat>> within = new java.util.HashMap<>();
        if (posters) {
            // Categories in a language the owner has not chosen are left out, like the hidden ones.
            final List<String> want = Xtream.wanted(this);
            for (Xtream.Cat c : cats) {
                boolean wrongLanguage = !want.isEmpty() && (c.lang.isEmpty() ? !(Xtream.quick(this).isEmpty() && Xtream.prefs(this).getBoolean("lang_unknown", false)) : !want.contains(c.lang));
                if (hide.contains(c.id) || wrongLanguage) continue;
                names.add(new String[]{c.id, c.name});
            }
        } else {
            // A provider may have well over a hundred channel categories. They are gathered into a few sections
            // by what they are (sport, news, a country); a section's own categories are one button away.
            final boolean kid = Profiles.kid(this);
            List<Xtream.Cat> shown = new ArrayList<>();
            for (Xtream.Cat c : cats) if (!hide.contains(c.id) && !(kid && ADULT.matcher(c.name).find())) shown.add(c);
            if (kid) names.get(0)[0] = sectionId(shown);
            within.put(names.get(0)[0], shown);
            names.add(new String[]{"~", "Recent"});
            for (Object[] sec : liveSections(shown, Xtream.chosen(this))) {
                @SuppressWarnings("unchecked") List<Xtream.Cat> in = (List<Xtream.Cat>) sec[1];
                String id = sectionId(in);
                names.add(new String[]{id, (String) sec[0]});
                within.put(id, in);
            }
        }
        final String[] sub = {null, ""};                         // Live TV: one category picked inside the section {id, name}
        final int[] picked = {Math.min(leftCat[kind], names.size() - 1)};
        // Which orders this library offers (positions in IptvDb.SORTS): channels have no year, rating or date.
        final int[] orders = posters ? new int[]{0, 1, 2, 3, 4, 5, 6} : new int[]{6, 4, 5};
        final int[] sort = {store.getInt("iptv_order" + kind, posters ? 0 : 6)};
        boolean known = false;
        for (int o : orders) if (o == sort[0]) known = true;
        if (!known) sort[0] = orders[0];
        final Pager pager = new Pager();

        // The lists are laid out across the whole width. While the categories show, the lists are pushed aside
        // to make room; moving into them slides the categories away and the lists take the screen.
        final int sideW = px(posters ? 232 : 214), COLUMNS = 6;
        final FrameLayout row = new FrameLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(52), 0, px(52), 0);
        content.addView(row, new FrameLayout.LayoutParams(-1, -1));
        final LinearLayout right = new LinearLayout(this);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        row.addView(right, new FrameLayout.LayoutParams(-1, -1));
        final RecyclerView side = new RecyclerView(this);
        sideList = side;
        side.setLayoutManager(new GlideList(RecyclerView.VERTICAL, 0.4f));
        side.setHasFixedSize(true);
        side.setClipToPadding(false);
        // In a window of its own, as the list is: a category scrolled half away was drawn whole above the column,
        // under the capsule. The window reaches a little past the column at the left and the top (the column's
        // rows start where they did), so a selected category's glow is not cut.
        final int sideSpill = px(8);
        side.setPadding(sideSpill, px(4) + sideSpill, px(10), px(60));
        side.setItemAnimator(null);
        final FrameLayout sideWin = new FrameLayout(this);
        sideWin.addView(side, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(sideW + sideSpill, -1);
        sl.setMargins(-sideSpill, -sideSpill, 0, 0);
        row.addView(sideWin, sl);

        // The list has the whole height: its first row starts under the line of buttons, and as it scrolls the
        // buttons fade and the rows pass up to the top bar, where the list's window cuts them.
        final FrameLayout mid = new FrameLayout(this);
        mid.setClipChildren(false);
        mid.setClipToPadding(false);
        right.addView(mid, new LinearLayout.LayoutParams(0, -1, 1f));
        final int spill = px(40), headH = px(46);
        final LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        head.setPadding(px(16), px(4), px(8), px(10));
        final TextView count = text("", 13, 0xC7FFFFFF);
        count.setSingleLine(true);
        count.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(count, new LinearLayout.LayoutParams(0, -2, 1f));
        final RecyclerView list = new RecyclerView(this);
        list.setLayoutManager(posters ? new GlideGrid(COLUMNS) : new GlideList(RecyclerView.VERTICAL, 0.4f));
        list.setClipChildren(false);
        list.setClipToPadding(false);
        list.setPadding(px(8) + spill, px(14) + headH, px(8) + spill, px(60));
        list.setItemAnimator(null);
        list.setHasFixedSize(true);                                  // its size never depends on its rows: no extra layout passes
        list.setItemViewCacheSize(posters ? 12 : 8);                 // a row or two kept ready when scrolling back
        // Android keeps five spare cards: a grid row of six scrolled away lost one, and a new poster was built for
        // every row that came in. Three rows' worth (a long jump of channels' rows) are kept to be filled again.
        list.getRecycledViewPool().setMaxRecycledViews(0, posters ? COLUMNS * 3 : 24);
        FrameLayout window = new FrameLayout(this);
        window.addView(list, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(-1, -1);
        wl.setMargins(-spill, -px(14), -spill, 0);
        mid.addView(window, wl);
        mid.addView(head, new FrameLayout.LayoutParams(-1, -2));
        final Runnable headFade = () -> head.setAlpha(Math.max(0f, 1f - list.computeVerticalScrollOffset() / (float) px(40)));

        // Live TV: the selected channel's schedule, at the right.
        final LinearLayout guide = new LinearLayout(this);
        guide.setOrientation(LinearLayout.VERTICAL);
        // Live TV: the column of the preview and the schedule. While the categories show it is pushed past the
        // right edge, so it is faded out with them: shown, its preview box peeked in there ("Rest c…").
        final LinearLayout col = new LinearLayout(this);
        if (!posters) {
            // Above the schedule: the channel itself, small, with sound, once the selector rests on it a second.
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(246), -1);
            cl.setMargins(px(10), px(2), 0, px(26));
            right.addView(col, cl);
            col.addView(previewBox(), new LinearLayout.LayoutParams(-1, px(138)));
            guide.setPadding(px(20), px(16), px(20), px(16));
            guide.setBackground(Frost.glass(guide, px(18), false, Ui.FOCUS));
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, 0, 1f);
            gl.topMargin = px(10);
            col.addView(guide, gl);
            guide.addView(text("Select a channel to see what is on.", 13, 0x99FFFFFF));
        }

        final List<View> pinned = new ArrayList<>();             // the buttons above the list: they keep to the screen's right
        final float[] open = {backing && leftPos[kind] >= 0 ? 0f : 1f};   // 1: categories showing, 0: slid away
        final int[] lastAt = {Math.max(0, leftPos[kind])};
        final Runnable place = () -> {
            float f = open[0];
            sideWin.setTranslationX(-(sideW + px(52)) * (1f - f));
            sideWin.setAlpha(f);
            right.setTranslationX(sideW * f);
            if (posters) for (View b : pinned) b.setTranslationX(-sideW * f);
            if (!posters) col.setAlpha(1f - f);
        };
        final android.animation.ValueAnimator[] slide = new android.animation.ValueAnimator[1];
        final boolean[] wantOpen = {open[0] > 0.5f};
        final java.util.function.Consumer<Boolean> showSide = show -> {
            if (wantOpen[0] == show) return;
            wantOpen[0] = show;
            if (slide[0] != null) slide[0].cancel();
            if (!show) count.setPadding(0, 0, 0, 0);
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(open[0], show ? 1f : 0f);
            a.setDuration(320);
            a.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
            a.addUpdateListener(an -> {
                open[0] = (Float) an.getAnimatedValue();
                place.run();
            });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (posters && wantOpen[0] && open[0] > 0.99f) count.setPadding(0, 0, sideW, 0);
                    Frost.refreshGlass(row);
                }
            });
            slide[0] = a;
            a.start();
        };
        // Wherever the selector goes, by any route, the categories follow: in view while it is on them, away while it is in the lists.
        final android.view.ViewTreeObserver.OnGlobalFocusChangeListener follow = (old, now) -> {
            for (View v = now; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                if (v == side) {
                    showSide.accept(true);
                    return;
                }
                if (v.getParent() == list) {
                    int at = list.getChildAdapterPosition(v);
                    if (at >= 0) lastAt[0] = at;
                }
                if (v == right) {
                    showSide.accept(false);
                    return;
                }
            }
        };
        row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.getViewTreeObserver().addOnGlobalFocusChangeListener(follow);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.getViewTreeObserver().removeOnGlobalFocusChangeListener(follow);
                if (slide[0] != null) slide[0].cancel();
            }
        });
        if (row.isAttachedToWindow()) row.getViewTreeObserver().addOnGlobalFocusChangeListener(follow);
        final int[] picked0 = picked;
        final Runnable toSide = () -> {
            RecyclerView.ViewHolder h = side.findViewHolderForAdapterPosition(picked0[0]);
            if (h == null || !h.itemView.requestFocus()) side.requestFocus();
        };
        sectionBack = () -> {
            if (wantOpen[0] || !right.hasFocus()) return false;
            toSide.run();
            return true;
        };

        final RecyclerView.Adapter<Cell> titles = new RecyclerView.Adapter<Cell>() {
            @NonNull
            @Override
            public Cell onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                if (!posters) return channelCell();
                Cell c = posterCell(-1);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
                lp.setMargins(px(4), px(4), px(4), px(10));
                c.itemView.setLayoutParams(lp);
                return c;
            }

            @Override
            public void onBindViewHolder(@NonNull final Cell h, int position) {
                final Xtream.Item x = pager.at(position);
                if (x == null) {
                    // Not loaded yet (or gone in a refresh): an empty cell, never a recycled one's title and action.
                    // Its keys, Menu tip, in-place rewrites and late picture or score go with it.
                    h.itemView.setOnClickListener(null);
                    h.itemView.setOnKeyListener(null);
                    tips.remove(h.itemView);
                    if (h.name != null) {
                        rowNames.remove(h.name);
                        h.name.setText("");
                        h.name.setAlpha(1f);
                    }
                    if (h.sub != null) h.sub.setText("");
                    if (h.number != null) h.number.setText("");
                    if (h.blank != null) h.blank.setText("");
                    if (h.score != null) {
                        h.score.setTag(null);
                        h.score.setText("");
                        h.score.setVisibility(View.GONE);
                    }
                    if (h.picture != null) {
                        h.picture.setTag(R.id.icon, null);
                        h.picture.setImageDrawable(null);
                    }
                    // A channel row still shows it is selected, but no longer opens a guide or a preview.
                    if (!posters) h.itemView.setOnFocusChangeListener((v, f) -> v.setBackground(f ? lit(v, 12, Ui.FOCUS) : Kit.clear()));
                    return;
                }
                if (posters) {
                    bindPoster(h, x);
                } else {
                    // A channel whose preview failed today says so, quietly, so it can be skipped.
                    boolean dead = IptvStore.dead(IptvActivity.this, x.id);
                    h.name.setText(x.name + (IptvStore.favourite(IptvActivity.this, x.key()) ? "   \u2605" : "") + (dead ? "   \u00B7  not working today" : ""));
                    h.name.setAlpha(dead ? 0.5f : 1f);
                    rowNames.put(h.name, x);
                    h.number.setText(String.valueOf(x.num));
                    if (x.icon == null || !x.icon.startsWith("http")) h.picture.setImageDrawable(HomeChannels.letters(IptvActivity.this, x.name));
                    else {
                        IptvStore.picture(x.icon, h.picture, px(60));
                        // Until (or unless) the logo arrives, the initials: a logo address that does not load left a gap.
                        if (h.picture.getDrawable() == null) {
                            h.picture.setImageDrawable(HomeChannels.letters(IptvActivity.this, x.name));
                            h.picture.setAlpha(1f);
                        }
                    }
                }
                h.itemView.setOnClickListener(v -> {
                    leftPos[kind] = h.getBindingAdapterPosition();
                    if (posters) {
                        activate(x, null);
                    } else {
                        // The channels around this one, so Up and Down in the player change channel. Its place is
                        // looked up in the list as it is now: pressed while the list reloads, the row's own place is
                        // unknown or another channel's, and the neighbours (and what played) came from the top.
                        int at = IptvStore.placeOf(pager.ids, x.row, h.getBindingAdapterPosition());
                        activate(x, at < 0 ? null : db.rows(pager.ids, Math.max(0, at - 100), 200));
                    }
                });
                h.itemView.setOnKeyListener((v, code, e) -> {
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT && (!posters || h.getBindingAdapterPosition() % COLUMNS == 0)) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) toSide.run();
                        return true;
                    }
                    // Menu: the quick menu. Its Play on a channel is OK's, with the channels around it. On a poster
                    // its place is kept as OK keeps it, so Back from the player (or its page) comes back to it.
                    if (posters && code == KeyEvent.KEYCODE_MENU) leftPos[kind] = h.getBindingAdapterPosition();
                    return quickKey(code, e, x, null, posters ? null : h.itemView::performClick, () -> notifyItemChanged(h.getBindingAdapterPosition()), null, null);
                });
                tip(h.itemView, () -> "Options");
                if (!posters) {
                    h.itemView.setOnFocusChangeListener((v, f) -> {
                        v.setBackground(f ? lit(v, 12, Ui.FOCUS) : Kit.clear());
                        if (f) {
                            showGuide(x, guide);
                            previewSoon(x);
                        }
                    });
                }
            }

            @Override
            public int getItemCount() {
                return pager.ids.length;
            }
        };
        list.setAdapter(titles);
        // Once the viewer has stopped scrolling for a second: the pictures of the next two pages of the grid are
        // fetched to the stick ahead (IptvStore.prefetch holds them until the stick is idle on Wi-Fi).
        final Runnable fetchAhead = () -> {
            if (!posters || mine != gen || !(list.getLayoutManager() instanceof GridLayoutManager)) return;
            int last = ((GridLayoutManager) list.getLayoutManager()).findLastVisibleItemPosition();
            if (last < 0) return;
            List<String> urls = new ArrayList<>();
            for (int i = last + 1; i <= last + 2 * 3 * COLUMNS && i < pager.ids.length && urls.size() < 60; i++) {
                Xtream.Item t = pager.peek(i);
                if (t != null && t.icon != null && t.icon.startsWith("http")) urls.add(t.icon);
            }
            int cell = (list.getWidth() - list.getPaddingLeft() - list.getPaddingRight()) / COLUMNS - px(8);
            if (!urls.isEmpty()) IptvStore.prefetch(this, urls, IptvStore.decodeWidth(px(150), Math.max(0, cell), 0, IptvStore.RICH));
        };
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                headFade.run();
                if (posters) {
                    main.removeCallbacks(fetchAhead);
                    main.postDelayed(fetchAhead, 1200);
                }
            }
        });


        final Runnable load = () -> {
            final int ask = ++loadGen;
            final String section = names.get(picked[0])[0];
            final String id = sub[0] != null ? sub[0] : section, label = names.get(picked[0])[1] + (sub[0] != null ? "   \u00B7   " + sub[1] : "");
            final int order = sort[0];
            if (kind == Xtream.LIVE) {                // the Guide opens on the category chosen here
                guideCat = id;
                guideLabel = label;
                guideHide = hide;
                // Remembered past this run: the Guide opens on the section last opened ("All" and Favourites are no section).
                if ((picked[0] != 0 || sub[0] != null) && !"*".equals(id) && !"+".equals(id))
                    store.edit().putString("live_last_cat", id).putString("live_last_label", names.get(picked[0])[1] + (sub[0] != null ? " · " + sub[1] : "")).apply();
            }
            final List<String> args = new ArrayList<>();
            final String filter = filterSql(kind, args), words = filterWords(kind), rank = Xtream.rank(this);
            // The scores table is joined for a rating filter, and for films' genres (which come from it).
            final boolean wantScores = fRating[kind] > 0 || (kind == Xtream.MOVIES && !fGenre[kind].isEmpty());
            // Back from a title: the list it was opened from, as it was, at once. Asking the library again (every id
            // of the section, sorted and filtered) left the page empty for a moment each time. Favourites and Recent
            // are always asked again: what was done on the title's page may have changed them.
            final String keptKey = id.equals("+") || id.equals("~") ? null
                    : kind + "|" + id + "|" + order + "|" + filter + "|" + args + "|" + rank + "|" + wantScores + "|" + hide + "|" + IptvDb.replaced.get(kind);
            final IptvDb.Sel[] ready = {restore && keptKey != null && keptKey.equals(keptSelKey[kind]) ? keptSel[kind] : null};
            final Runnable ask2 = () -> {
                // Channels not working today go to the end of a Live list; nothing moves until the list is opened again.
                final IptvDb.Sel got = ready[0] != null ? ready[0] : db.select(kind, id, id.equals("+") ? favourites(kind) : id.equals("~") ? IptvStore.recentChannels(this, 40) : null,
                        hide, order, filter, args, rank, posters && (wantScores || order == 3), kind == Xtream.LIVE ? IptvStore.deadToday(this) : null);
                final long[] ids = got.ids;
                final Runnable show = () -> {
                    if (ask != loadGen || mine != gen) return;
                    keptSel[kind] = got;
                    keptSelKey[kind] = keptKey;
                    navLog("list " + ids.length + (ready[0] != null ? " kept" : " asked"));
                    final boolean held = list.hasFocus() || intoList;
                    intoList = false;
                    pager.set(got);
                    titles.notifyDataSetChanged();
                    main.removeCallbacks(fetchAhead);
                    main.postDelayed(fetchAhead, 1500);
                    // An empty list's sentence may take two lines: beside the categories one line holds about half
                    // of it ("No favourites yet. Press Me…"). The list is empty, so nothing is under the second.
                    count.setSingleLine(ids.length > 0);
                    if (ids.length == 0) count.setMaxLines(2);
                    count.setText(ids.length == 0 ? (id.equals("+") ? "No favourites yet. Press Menu on a title to add one."
                            : id.equals("~") ? "Channels you watch will be listed here."
                            : words.isEmpty() ? "Nothing here." : "Nothing here matches: " + words)
                            : String.format(Locale.US, "%s   \u00B7   %,d", label, ids.length) + (words.isEmpty() ? "" : "   \u00B7   " + words));
                    if ((leftPos[kind] > 0 || (restore && leftPos[kind] == 0)) && leftPos[kind] < ids.length) {
                        final int at = leftPos[kind];
                        list.scrollToPosition(at);
                        // Back from a title's page: the very poster it was opened from, once the jump has laid it out
                        // (asked at once, it was often not there yet, and the selector was left on the categories).
                        if (restore) focusWhenBound(list, at, toSide);
                    } else {
                        list.scrollToPosition(0);
                        if (held) list.post(() -> {
                            RecyclerView.ViewHolder h = list.findViewHolderForAdapterPosition(0);
                            if (h != null) h.itemView.requestFocus();
                            else toSide.run();
                        });
                    }
                    // Shown at once (the kept list), the categories have not bound yet: they read `restore` to keep
                    // the selector off themselves, so it is cleared only after that first layout.
                    if (ready[0] != null) list.post(() -> restore = false);
                    else restore = false;
                    list.post(headFade);
                };
                if (ready[0] != null) show.run();
                else main.post(show);
            };
            if (ready[0] != null) ask2.run();
            else Ui.work(ask2);
        };

        // Search within this section only, as well as the Search screen that looks through everything.
        final TextView findButton = button("Search", () -> go(() -> searchIn(kind)));
        findButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        findButton.setPadding(px(14), px(6), px(14), px(6));
        head.addView(findButton);
        pinned.add(findButton);

        // Sorting, and for Live TV fetching the schedules of the channels in view.
        final TextView[] sortButton = new TextView[1];
        final Runnable[] resetSub = {null};
        if (!posters) {
            // Live TV: the provider's categories inside the section at the left.
            final TextView[] catButton = new TextView[1];
            catButton[0] = button("Category   \u25BE", () -> {
                final List<Xtream.Cat> in = within.get(names.get(picked[0])[0]);
                if (in == null || in.size() < 2) {
                    notice(in == null ? "This list has no categories of its own" : "This section is a single category");
                    return;
                }
                String[] options = new String[in.size() + 1];
                options[0] = "Everything in " + names.get(picked[0])[1];
                int at = 0;
                for (int i = 0; i < in.size(); i++) {
                    options[i + 1] = in.get(i).name + "   \u00B7   " + in.get(i).count;
                    if (in.get(i).id.equals(sub[0])) at = i + 1;
                }
                menu("Category", options, at, c -> {
                    sub[0] = c == 0 ? null : in.get(c - 1).id;
                    sub[1] = c == 0 ? "" : in.get(c - 1).name;
                    catButton[0].setText(c == 0 ? "Category   \u25BE" : "\u2022  " + sub[1] + "   \u25BE");
                    leftPos[kind] = -1;
                    load.run();
                });
            });
            catButton[0].setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            catButton[0].setPadding(px(14), px(6), px(14), px(6));
            catButton[0].setMaxWidth(px(230));
            catButton[0].setEllipsize(TextUtils.TruncateAt.MIDDLE);
            head.addView(catButton[0]);
            openCategory = () -> {            // the menu opens beside its own button, as when pressed
                catButton[0].requestFocus();
                catButton[0].performClick();
            };
            pinned.add(catButton[0]);
            resetSub[0] = () -> {
                sub[0] = null;
                sub[1] = "";
                catButton[0].setText("Category   \u25BE");
            };
        }
        sortButton[0] = button("Sort   \u00B7   " + SHORT_SORTS[sort[0]] + "   \u25BE", () -> {
            String[] options = new String[orders.length];
            int at = 0;
            for (int i = 0; i < orders.length; i++) {
                options[i] = IptvDb.SORTS[orders[i]];
                if (orders[i] == sort[0]) at = i;
            }
            menu("Sort by", options, at, choice -> {
                sort[0] = orders[choice];
                store.edit().putInt("iptv_order" + kind, sort[0]).apply();
                sortButton[0].setText("Sort   \u00B7   " + SHORT_SORTS[sort[0]] + "   \u25BE");
                leftPos[kind] = -1;
                load.run();
            });
        });
        sortButton[0].setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sortButton[0].setPadding(px(14), px(6), px(14), px(6));
        head.addView(sortButton[0]);
        openSort = () -> {
            sortButton[0].requestFocus();
            sortButton[0].performClick();
        };
        pinned.add(sortButton[0]);
        if (posters) {
            // Filter: first what to filter by, then its choices.
            final TextView[] filterB = new TextView[1];
            // A filter that is on shows on the button itself: a mark and how many.
            final Runnable filterLabel = () -> {
                int on = filtersOn(kind);
                filterB[0].setText(on == 0 ? "Filter   \u25BE" : "\u2022  Filter   \u00B7   " + on + " on   \u25BE");
                int quiet = on == 0 ? 0xFFFFFFFF : ACCENT;
                if (filterB[0].isFocused()) {
                    // Selected, the button is white: its words stay dark, and take this colour when the selector leaves.
                    filterB[0].setTag(R.id.icon, quiet);
                    filterB[0].setTextColor(INK);
                } else {
                    filterB[0].setTextColor(quiet);
                }
            };
            TextView filterButton = button("Filter   \u25BE", () -> Ui.work(() -> {
                // The genres are read off the main thread (a grouped scan of the library); the menu opens when they are in.
                final List<String> genres = new ArrayList<>();
                int lookedUp = 0;
                try {
                    if (kind == Xtream.SERIES) genres.addAll(db.genres(kind, 16));
                    else if (kind == Xtream.MOVIES) {
                        List<String[]> g = db.lookedUpGenres(kind, 19);
                        lookedUp = Integer.parseInt(g.get(0)[1]);
                        for (int i = 1; i < g.size(); i++) genres.add(g.get(i)[0]);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "genres failed: " + e.getClass().getSimpleName());
                    genres.clear();
                }
                final int filmsKnown = lookedUp;
                main.post(() -> {
                if (isFinishing() || filterB[0] == null || !filterB[0].isAttachedToWindow()) return;
                List<String> rows = new ArrayList<>(Arrays.asList("Quality   \u00B7   " + QUALITIES[fQuality[kind]], "Rating   \u00B7   " + RATINGS[fRating[kind]],
                        "Year   \u00B7   " + YEARS[fYears[kind]],
                        "Language   \u00B7   " + (Xtream.quick(this).isEmpty() ? "As in Settings" : capitalised(java.util.Collections.singletonList(Xtream.quick(this))))));
                if (!genres.isEmpty()) rows.add("Genre   \u00B7   " + (fGenre[kind].isEmpty() ? "Any genre" : fGenre[kind]));
                rows.add(CLEAR);
                final int last = rows.size() - 1, genreRow = genres.isEmpty() ? -1 : 4;
                // The filters in force are picked out in the same colour as the button that reports them.
                boolean[] inForce = new boolean[rows.size()];
                inForce[0] = fQuality[kind] > 0;
                inForce[1] = fRating[kind] > 0;
                inForce[2] = fYears[kind] > 0;
                inForce[3] = !Xtream.quick(this).isEmpty();
                if (genreRow > 0) inForce[genreRow] = !fGenre[kind].isEmpty();
                menu("Filter", rows.toArray(new String[0]), -1, inForce, what -> {
                    // After each choice the Filter menu comes back, standing on the row just set, so several
                    // filters can be set in one visit. Back closes it.
                    final Runnable reopen = () -> {
                        filterRow = what;
                        if (openFilter != null) openFilter.run();
                    };
                    final Runnable done = () -> {
                        leftPos[kind] = -1;
                        filterLabel.run();
                        load.run();
                        reopen.run();
                    };
                    // A change of language changes the categories too: the whole library is drawn again, then the menu returns.
                    final Runnable again = () -> {
                        leftPos[kind] = -1;
                        leftCat[kind] = 0;
                        refill();
                        main.post(reopen);
                    };
                    if (what == last) {
                        fQuality[kind] = fRating[kind] = fYears[kind] = 0;
                        fGenre[kind] = "";
                        boolean had = !Xtream.quick(this).isEmpty();
                        Xtream.setQuick(this, "");
                        if (had) again.run();
                        else done.run();
                        return;
                    } else if (what == 0) {
                        menu("Quality", QUALITIES, fQuality[kind], c -> {
                            fQuality[kind] = c;
                            done.run();
                        });
                    } else if (what == 1) {
                        menu("Rating", RATINGS, fRating[kind], c -> {
                            fRating[kind] = c;
                            done.run();
                        });
                    } else if (what == 2) {
                        menu("Year", YEARS, fYears[kind], c -> {
                            fYears[kind] = c;
                            done.run();
                        });
                    } else if (what == 3) {
                        pickLanguage(again);
                    } else if (what == genreRow) {
                        final List<String> all = new ArrayList<>(genres);
                        all.add(0, "Any genre");
                        // Films' genres are filled in as their scores are looked up: the heading says how far that has got.
                        String genreHead = kind == Xtream.MOVIES ? String.format(Locale.US, "Genre   \u00B7   %,d %s known so far", filmsKnown, filmsKnown == 1 ? "film" : "films") : "Genre";
                        menu(genreHead, all.toArray(new String[0]), Math.max(0, all.indexOf(fGenre[kind])), c -> {
                            fGenre[kind] = c == 0 ? "" : all.get(c);
                            done.run();
                        });
                    }
                    menuBack = reopen;                     // Back out of the choices returns to the Filter menu
                });
                // Closing the Filter menu puts the selector back on its button, wherever it was parked meanwhile.
                menuFrom = filterB[0];
                if (filterRow >= 0 && !menuRows.isEmpty()) {
                    menuAt = Math.min(filterRow, menuRows.size() - 1);
                    paintMenu();
                }
                filterRow = -1;
                });
            }));
            filterB[0] = filterButton;
            openFilter = () -> {
                filterButton.requestFocus();
                filterButton.performClick();
            };
            filterLabel.run();
            filterButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            filterButton.setPadding(px(14), px(6), px(14), px(6));
            head.addView(filterButton);
            pinned.add(filterButton);
        }
        if (!posters) {
            TextView get = button("Schedules", () -> fetchGuides(pager.ids));
            get.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            get.setPadding(px(14), px(6), px(14), px(6));
            head.addView(get);
            pinned.add(get);
        }

        // Right at the end of the line of buttons stays there: it does not jump up to the profile picture.
        if (!pinned.isEmpty()) {
            View last = pinned.get(pinned.size() - 1);
            last.setId(View.generateViewId());
            last.setNextFocusRightId(last.getId());
        }
        side.setAdapter(new RecyclerView.Adapter<Cell>() {
            @NonNull
            @Override
            public Cell onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                TextView t = text("", 14, 0xFFFFFFFF);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(px(14), px(9), px(12), px(9));
                t.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                t.setFocusable(true);
                t.setClickable(true);
                Cell c = new Cell(t);
                c.name = t;
                return c;
            }

            @Override
            public void onBindViewHolder(@NonNull final Cell h, int position) {
                final int at = position;
                h.name.setText(names.get(at)[1]);
                final Runnable paint = () -> {
                    boolean f = h.name.isFocused();
                    h.name.setBackground(f ? lit(h.name, 10, Ui.FOCUS) : at == picked[0] ? shape(10, 0x33FFFFFF, 0) : Kit.clear());
                    h.name.setTextColor(f ? INK : at == picked[0] ? 0xFFFFFFFF : 0xB8FFFFFF);
                };
                paint.run();
                final Runnable choose = () -> {
                    if (picked[0] == at) return;
                    int was = picked[0];
                    if (resetSub[0] != null) resetSub[0].run();
                    picked[0] = at;
                    leftCat[kind] = at;
                    leftPos[kind] = -1;
                    lastAt[0] = 0;
                    load.run();
                    notifyItemChanged(was);
                };
                h.name.setOnFocusChangeListener((v, f) -> {
                    paint.run();
                    if (f && picked[0] != at) {
                        // Moving down the categories fills the list for the one under the selector, after a beat.
                        main.removeCallbacksAndMessages(side);
                        main.postAtTime(choose, side, android.os.SystemClock.uptimeMillis() + 220);
                    }
                });
                final Runnable into = () -> {
                    main.removeCallbacksAndMessages(side);
                    choose.run();
                    if (pager.ids.length == 0 && picked[0] == at && count.getText().length() > 0) {
                        sortButton[0].requestFocus();
                        return;
                    }
                    RecyclerView.ViewHolder to = list.findViewHolderForAdapterPosition(lastAt[0]);
                    if (to == null || !to.itemView.requestFocus()) list.requestFocus();
                };
                h.name.setOnClickListener(v -> into.run());
                h.name.setOnKeyListener((v, code, e) -> {
                    if (code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                    if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) into.run();
                    return true;
                });
                // Coming Back to a poster, the category is not where the selector lands: taking it even for a moment
                // slid the categories open (and the selector often stayed there). The poster takes it (see load).
                h.name.setTag(at == picked[0] && !restore ? "first" : null);
            }

            @Override
            public int getItemCount() {
                return names.size();
            }
        });
        side.scrollToPosition(picked[0]);
        restore = backing && leftPos[kind] >= 0;
        place.run();
        if (posters && wantOpen[0]) count.setPadding(0, 0, sideW, 0);
        load.run();
    }

    /** A poster: the artwork, with the title and a quiet line under it. `widthPx` below zero fills its column. */
    private Cell posterCell(int widthPx) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        final FrameLayout frame = new FrameLayout(this);
        frame.setBackground(shape(10, 0x24FFFFFF, 0));
        final ImageView pic = new Art(this);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        round(pic, 10);
        final TextView blank = text("", 13, 0xD9FFFFFF);        // the title, where there is no artwork
        blank.setGravity(Gravity.CENTER);
        blank.setPadding(px(8), 0, px(8), 0);
        blank.setMaxLines(4);
        frame.addView(blank, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
        // Scores, on a small dark tab at the foot of the artwork.
        final TextView score = text("", 11, 0xFFFFFFFF);
        score.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        score.setSingleLine(true);
        score.setEllipsize(TextUtils.TruncateAt.END);
        score.setPadding(px(6), px(2), px(6), px(2));
        score.setBackground(shape(6, 0xB3101014, 0));
        score.setVisibility(View.GONE);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        sl.setMargins(px(5), 0, px(5), px(5));
        frame.addView(score, sl);
        card.addView(frame, new LinearLayout.LayoutParams(widthPx < 0 ? -1 : widthPx, px(widthPx < 0 ? 186 : 177)));
        final TextView n = text("", 13, 0xD9FFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        // The name and its marks (favourite, watched, liked, on the watchlist) side by side, as on Encore's
        // posters: a long name is cut short, never the marks. The line is as wide as its words, so the name only
        // gives way (its weight) when both do not fit.
        final TextView mk = text("", 13, 0xD9FFFFFF);
        mk.setSingleLine(true);
        LinearLayout nameLine = new LinearLayout(this);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        nameLine.setPadding(px(2), px(8), px(2), 0);
        nameLine.addView(n, new LinearLayout.LayoutParams(-2, -2, 1f));
        nameLine.addView(mk, new LinearLayout.LayoutParams(-2, -2));
        card.addView(nameLine, new LinearLayout.LayoutParams(-2, -2));
        final TextView s = text("", 11, 0x99FFFFFF);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(px(2), px(1), px(2), 0);
        card.addView(s);
        card.setPadding(px(5), px(5), px(5), px(4));
        final Cell c = new Cell(card);
        c.name = n;
        c.marks = mk;
        c.sub = s;
        c.picture = pic;
        c.blank = blank;
        c.frame = frame;
        c.score = score;
        // The edge and the halo are attached once and shown by their opacity. Attaching a foreground or swapping a
        // background asks Android to lay the whole screen out again; done on every move of the selector, that made
        // nine frames in ten late while scrolling.
        // Selected, the poster wears a crisp white rim just outside its edge (a hair of gap, so the artwork keeps
        // its own edge) over a soft pool of light: light, not a shadow, since a black shadow vanishes on the dark
        // backdrops and a coloured glow alone vanished on pictures of the same colour. White on any picture reads.
        final android.graphics.drawable.BitmapDrawable halo = new android.graphics.drawable.BitmapDrawable(getResources(), haloMask());
        halo.setAlpha(0);
        final GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(px(13));
        edge.setColor(0x00000000);
        edge.setStroke(Math.max(2, px(2.5f)), 0xFFFFFFFF);
        edge.setAlpha(0);
        final android.graphics.drawable.LayerDrawable under = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{halo, edge});
        card.setBackground(under);
        // In front of its neighbours while it is bigger, without the black shadow an elevation casts.
        card.setOutlineProvider(null);
        final int[] placedFor = {0, 0};
        card.setOnFocusChangeListener((v, f) -> {
            edge.setAlpha(f ? 255 : 0);
            n.setTextColor(f ? 0xFFFFFFFF : 0xD9FFFFFF);
            mk.setTextColor(f ? 0xFFFFFFFF : 0xD9FFFFFF);
            card.animate().scaleX(f ? FOCUS_SCALE : 1f).scaleY(f ? FOCUS_SCALE : 1f)
                    .setDuration(f ? 220 : Ui.FOCUS_MS).setInterpolator(Ui.ease()).start();
            card.setTranslationZ(f ? px(12) : 0);
            if (!f) {
                breathStop(halo);
                halo.setAlpha(0);
                return;
            }
            // The mask's solid middle is half its width and five eighths of its height: placed so that middle sits on the poster.
            int fw = frame.getWidth(), fh = frame.getHeight();
            if (fw > 0 && (fw != placedFor[0] || fh != placedFor[1])) {
                int ex = Math.round(fw * 0.5f), ey = Math.round(fh * 0.3f);
                under.setLayerInset(0, card.getPaddingLeft() - ex, card.getPaddingTop() - ey, card.getPaddingLeft() - ex,
                        card.getHeight() - card.getPaddingTop() - fh - ey);
                int o = px(3.5f);           // the rim's outer edge, this far outside the artwork's
                under.setLayerInset(1, card.getPaddingLeft() - o, card.getPaddingTop() - o,
                        card.getWidth() - card.getPaddingLeft() - fw - o, card.getHeight() - card.getPaddingTop() - fh - o);
                placedFor[0] = fw;
                placedFor[1] = fh;
            }
            // The light is the picture's colour washed most of the way to white: bright on any backdrop.
            halo.setColorFilter(towardWhite(colourOf(pic), 0.55f), android.graphics.PorterDuff.Mode.SRC_IN);
            int rest = pic.getDrawable() == null ? 60 : 130;          // no artwork yet: a fainter plain light
            halo.setAlpha(rest);
            breathStart(halo);
        });
        return c;
    }

    /** How much bigger the selected poster is. */
    static final float FOCUS_SCALE = 1.08f;

    /** Quick to leave, slow to settle, never past the mark: no bounce. */

    /** `c` moved toward white by `t` (0 none, 1 white), opaque. */
    static int towardWhite(int c, float t) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r += Math.round((255 - r) * t);
        g += Math.round((255 - g) * t);
        b += Math.round((255 - b) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * The selected poster's light breathes, very slowly and a little (one breath in 2.4 s), once the selector has
     * rested on it a moment: while the selector is moving through a row no breath ever starts, so it costs no frame
     * while scrolling. One poster is selected at a time, so one animator serves them all.
     */
    private android.animation.ValueAnimator breath;
    private int breathRest;
    private android.graphics.drawable.Drawable breathOn;
    private final Handler breathClock = new Handler(android.os.Looper.getMainLooper());
    private final Runnable breathGo = () -> {
        if (breathOn == null || isFinishing()) return;
        final android.graphics.drawable.Drawable d = breathOn;
        final int rest = d.getAlpha();
        breathRest = rest;
        if (breath == null) {
            breath = android.animation.ValueAnimator.ofFloat(0f, 1f);
            breath.setDuration(1200);
            breath.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            breath.setRepeatCount(5);                 // a few breaths, then still at its resting light (an odd count ends where it began)
            breath.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        }
        breath.removeAllUpdateListeners();
        breath.addUpdateListener(a -> {
            if (breathOn != d) return;
            d.setAlpha(Math.round(rest * (1f - 0.3f * (float) a.getAnimatedValue())));
        });
        breath.start();
    };

    private void breathStart(android.graphics.drawable.Drawable halo) {
        breathStop(null);
        breathOn = halo;
        breathClock.postDelayed(breathGo, 700);
    }

    /** Stops the breath of `halo` (any, when null). */
    private void breathStop(android.graphics.drawable.Drawable halo) {
        if (halo != null && breathOn != halo) return;
        breathClock.removeCallbacks(breathGo);
        if (breath != null) {
            boolean was = breath.isRunning();
            breath.removeAllUpdateListeners();
            breath.cancel();
            if (was && breathOn != null) breathOn.setAlpha(breathRest);       // never left dim mid-breath
        }
        breathOn = null;
    }

    private static android.graphics.Bitmap halo;

    /**
     * The shape of a poster's glow, made once: a rounded rectangle blurred until its edge fades to nothing well
     * inside the picture's bounds, so the glow never ends in a hard line. Only its transparency is used.
     */
    private static android.graphics.Bitmap haloMask() {
        if (halo == null) {
            halo = android.graphics.Bitmap.createBitmap(160, 216, android.graphics.Bitmap.Config.ALPHA_8);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setMaskFilter(new android.graphics.BlurMaskFilter(22f, android.graphics.BlurMaskFilter.Blur.NORMAL));
            new android.graphics.Canvas(halo).drawRoundRect(new android.graphics.RectF(40, 40.5f, 120, 175.5f), 12, 12, p);
        }
        return halo;
    }

    /** The colour a picture mostly is, made a little more vivid: what its glow is lit with. Theme colour if none yet. */
    private static int colourOf(ImageView pic) {
        try {
            android.graphics.drawable.Drawable dr = pic.getDrawable();
            if (!(dr instanceof android.graphics.drawable.BitmapDrawable)) return 0xFFFFFFFF;
            android.graphics.Bitmap b = ((android.graphics.drawable.BitmapDrawable) dr).getBitmap();
            // Worked out once per picture: a new small bitmap on every move of the selector was made on the main thread.
            Integer had = colours.get(b);
            if (had != null) return had;
            android.graphics.Bitmap one = android.graphics.Bitmap.createScaledBitmap(b, 1, 1, true);
            float[] hsv = new float[3];
            android.graphics.Color.colorToHSV(one.getPixel(0, 0), hsv);
            if (one != b) one.recycle();
            hsv[1] = Math.min(1f, hsv[1] * 1.6f + 0.15f);
            hsv[2] = Math.max(0.75f, hsv[2]);
            int c = android.graphics.Color.HSVToColor(hsv);
            colours.put(b, c);
            return c;
        } catch (Throwable t) {
            return 0xFFFFFFFF;
        }
    }

    /** Each picture's glow colour, as colourOf found it; forgotten with the picture. */
    private static final java.util.Map<android.graphics.Bitmap, Integer> colours = new java.util.WeakHashMap<>();

    /** What stands for a title whichever version of it is shown: its kind, name and year. */
    private static String titleKey(Xtream.Item x) {
        return x.kind + "|" + Xtream.identity(x.clean) + "|" + x.year;
    }

    private final android.util.LruCache<String, String[]> metaNear = new android.util.LruCache<>(600);
    private final java.util.concurrent.ExecutorService lookups = java.util.concurrent.Executors.newFixedThreadPool(2);

    /**
     * What Watch Next's source says about a title: {IMDb score, Tomatometer, poster address, genres}, each possibly
     * empty. Looked up once per title and kept on the stick. May use the network: call it off the main thread.
     * Null when the lookup could not be made (offline): nothing is remembered then, so it is tried again.
     */
    private String[] meta(Xtream.Item x) {
        return meta(x, false);
    }

    /**
     * As above. `forGenres` (the background score filler only): a film looked up before genres were kept is asked
     * once more, so it can be found by genre; its saved scores stay if that cannot be done or finds nothing now.
     */
    private String[] meta(Xtream.Item x, boolean forGenres) {
        String key = titleKey(x);
        String[] had = metaNear.get(key);
        if (had == null) had = db.meta(key);
        final String[] old = had;
        if (forGenres && had != null && x.kind == Xtream.MOVIES && had.length > 3 && had[3] == null) had = null;
        if (had == null) {
            try {
                String[] h = pick(x, x.clean, Charts.lookup(Profiles.prefs(this), x.clean));
                if (h == null) {
                    // A name that ends in a language ("Satya Hindi") is asked for again without it.
                    String shorter = withoutLanguage(x.clean);
                    if (shorter != null) h = pick(x, shorter, Charts.lookup(Profiles.prefs(this), shorter));
                }
                if (h != null) had = new String[]{h[5], h[2], h.length > 6 ? h[6] : "", h.length > 7 ? h[7] : ""};
                else if (old != null) had = new String[]{old[0], old[1], old[2], ""};     // no match now: the old scores stay
                else had = new String[]{"", "", "", ""};
                db.saveMeta(key, had[0], had[1], had[2], had[3]);
            } catch (Exception e) {
                // Could not be asked (offline, slowed down): a screen keeps what was known; the filler is told it
                // failed (null), so it backs off instead of asking again at once.
                return forGenres ? null : old;
            }
        }
        metaNear.put(key, had);
        return had;
    }

    /** `name` without a language's name at its end ("Satya Hindi" gives "Satya"), or null if it has none. */
    static String withoutLanguage(String name) {
        String low = name.toLowerCase(Locale.US);
        for (String w : Xtream.languageWords()) {
            if (low.endsWith(" " + w) && low.length() > w.length() + 3) return name.substring(0, name.length() - w.length() - 1).trim();
        }
        return null;
    }

    /**
     * The catalogue's entry for the title `x`, from what a search for `name` returned; null if none fits. The same
     * name and the same year first. Then the same name a year either side or with no year (catalogues disagree by
     * a year; but a film and its remake a year apart are different films, so the exact year always wins). Last,
     * the same year with a name that only adds or drops a subtitle.
     */
    static String[] pick(Xtream.Item x, String name, List<String[]> hits) {
        String want = Xtream.plain(name);
        // The same name: the same year wins outright. A year either side (or no year given) counts only when
        // exactly one entry is that close; between two it would be a guess, and a wrong film is worse than none.
        String[] close = null;
        int closeOnes = 0;
        for (String[] h : hits) {
            if (h[3].startsWith("ts") != (x.kind == Xtream.SERIES) || !Xtream.plain(h[0]).equals(want)) continue;
            if (!x.year.isEmpty() && x.year.equals(h[1])) return h;
            if (x.year.isEmpty() || h[1].isEmpty() || Math.abs(Integer.parseInt(x.year) - Integer.parseInt(h[1])) == 1) {
                close = h;
                closeOnes++;
            }
        }
        if (closeOnes == 1) return close;
        if (closeOnes > 1) return null;
        // A subtitle added or dropped ("Dune" for "Dune: Part One"): only with the same year, only when exactly one
        // entry fits, and never when the difference starts with a number (that is a sequel, a different film).
        String[] only = null;
        int fits = 0;
        for (String[] h : hits) {
            if (h[3].startsWith("ts") != (x.kind == Xtream.SERIES) || x.year.isEmpty() || !x.year.equals(h[1])) continue;
            String theirs = Xtream.plain(h[0]);
            String longer = theirs.length() > want.length() ? theirs : want, shorter = longer == theirs ? want : theirs;
            if (shorter.length() < 4 || longer.length() == shorter.length() || !longer.startsWith(shorter)) continue;
            if (Character.isDigit(longer.charAt(shorter.length()))) continue;
            only = h;
            fits++;
        }
        return fits == 1 ? only : null;
    }

    /** Where the provider gives a title no artwork (or a dead address), the poster Watch Next's source has for it. */
    private java.util.concurrent.Callable<String> art(final Xtream.Item x) {
        return () -> {
            String[] m = meta(x);
            return m == null ? "" : m[2];
        };
    }

    private volatile boolean filling;
    /** Counts searches typed, so only the latest one's answer is drawn. */
    private int searchGen;
    /** Which run of the score filler is the current one: an older run that wakes up stops itself. */
    private final java.util.concurrent.atomic.AtomicInteger fillRun = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile long fillNotBefore;

    /**
     * Looks up the scores of the titles that have none yet, newest additions first, about one a second, for as
     * long as this screen is in front (not during playback). With them, lists can be filtered and ordered by
     * IMDb and Rotten Tomatoes across the whole library, not only the titles whose posters have been seen.
     */
    private void fillScores() {
        if (filling || System.currentTimeMillis() < fillNotBefore || !Xtream.signedIn(this)
                || !Profiles.prefs(this).getBoolean("iptv_scores_fill", true)) return;
        filling = true;
        final int run = fillRun.incrementAndGet();
        Ui.work(() -> {
            int failed = 0;
            try {
                Thread.sleep(6000);                                 // the screen settles first
                while (filling && run == fillRun.get() && failed < 3) {
                    List<Xtream.Item> next = db.lacking(40, Xtream.languageFilter(this));
                    if (next.isEmpty()) break;
                    for (Xtream.Item x : next) {
                        if (!filling || run != fillRun.get() || failed >= 3) break;
                        failed = meta(x, true) == null ? failed + 1 : 0;   // null: the lookup could not be made (offline, or asked to slow down)
                        Thread.sleep(1100);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                // Three lookups in a row could not be made (offline, or asked to slow down): leave it for ten minutes.
                if (failed >= 3) fillNotBefore = System.currentTimeMillis() + 10 * 60_000L;
                if (run == fillRun.get()) filling = false;          // a newer run carries on
            }
        });
    }

    private static final String[] QUALITY = {"", "HD", "Full HD", "4K"};
    /** The orders in a word or two, for the Sort button (as IptvDb.SORTS). */
    private static final String[] SHORT_SORTS = {"Newest added", "Newest year", "Oldest year", "Best rated", "A to Z", "Z to A", "Provider's"};

    static final java.util.regex.Pattern ADULT =java.util.regex.Pattern.compile("adult|xxx|18\\s*\\+", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** Live TV's sections: a name and what a category's name must contain to belong. A category may sit in several. */
    private static final String[][] LIVE_SECTIONS = {
            {"Sports", "sport|\\bepl\\b|\\bnfl\\b|\\bmlb\\b|\\bnba\\b|\\bnhl\\b|ppv|\\bufc\\b|cricket|football|league pass"},
            {"News", "news"},
            {"Kids", "kids|cartoon|children"},
            {"Movies", "movie|cinema|film"},
            {"Music", "music|singers|songs"},
            {"Entertainment", "entertainment|general|web series|drama|bigg boss|\\| tv$"},
            {"Documentary", "documentary|docu"},
            {"4K", "\\b4k\\b|2160|\\buhd\\b"},
            {"India", "^(india|hindi|punjabi|tamil|telugu|malayalam|kannada|marathi|gujarati|bengali|odia|assamese|bhojpuri|bigg boss)\\b|sports \\| india|cricket"},
            {"Pakistan", "^pakistan"},
            {"UK", "^uk\\b|uk sports|uk mix|sky uk|\\bepl\\b|\\buk\\b"},
            {"USA", "^usa\\b|\\bnfl\\b|\\bmlb\\b|\\bnba\\b|espn|^english"},
            {"Canada", "^canada|\\btsn\\b|\\bcbc\\b"},
            {"Europe", "^europe"},
            {"Middle East", "^middle east|arabic"},
            {"Asia & Pacific", "^asia"},
            {"Africa & Americas", "^africa|^south america|caribbean|brasil|latin"},
            {"Religious", "religious|islamic|christian|devotional"},
    };

    /** A set of categories as one selection for the store: "#id,id,id". */
    static String sectionId(List<Xtream.Cat> in) {
        StringBuilder b = new StringBuilder("#");
        for (Xtream.Cat c : in) b.append(b.length() > 1 ? "," : "").append(c.id);
        return b.toString();
    }

    /**
     * Channel categories gathered into sections: first one for each language the owner chose, then by what the
     * channels are, then by where they are from, and last whatever fits nowhere. Each is {name, its categories}.
     */
    private static List<Object[]> liveSections(List<Xtream.Cat> cats, List<String> languages) {
        List<Object[]> out = new ArrayList<>();
        java.util.Set<String> placed = new java.util.HashSet<>();
        for (String l : languages) {
            List<Xtream.Cat> in = new ArrayList<>();
            for (Xtream.Cat c : cats) if (!ADULT.matcher(c.name).find() && Xtream.language(c.name, true).equals(l)) in.add(c);
            if (in.isEmpty()) continue;
            out.add(new Object[]{capitalised(java.util.Collections.singletonList(l)), in});
            for (Xtream.Cat c : in) placed.add(c.id);
        }
        for (String[] sec : LIVE_SECTIONS) {
            java.util.regex.Pattern want = java.util.regex.Pattern.compile(sec[1], java.util.regex.Pattern.CASE_INSENSITIVE);
            List<Xtream.Cat> in = new ArrayList<>();
            for (Xtream.Cat c : cats) if (!ADULT.matcher(c.name).find() && want.matcher(c.name.trim()).find()) in.add(c);
            if (in.isEmpty()) continue;
            out.add(new Object[]{sec[0], in});
            for (Xtream.Cat c : in) placed.add(c.id);
        }
        List<Xtream.Cat> rest = new ArrayList<>();
        for (Xtream.Cat c : cats) if (!placed.contains(c.id)) rest.add(c);
        if (!rest.isEmpty()) out.add(new Object[]{"Other", rest});
        return out;
    }

    /**
     * What the Guide lists after the favourites when no Live TV section was opened: the channels in the owner's
     * languages (with none chosen, English), sports first. A category counts when its name states one of those
     * languages, or, for English, when it is from an English-speaking country (UK, USA, Canada) and states none.
     * Each is {name, its categories}; empty when nothing matches.
     */
    static List<Object[]> guideSections(List<Xtream.Cat> cats, List<String> languages) {
        List<String> langs = languages == null || languages.isEmpty() ? java.util.Collections.singletonList("english") : languages;
        java.util.regex.Pattern sport = null;
        List<java.util.regex.Pattern> english = new ArrayList<>();
        for (String[] sec : LIVE_SECTIONS) {
            java.util.regex.Pattern pt = java.util.regex.Pattern.compile(sec[1], java.util.regex.Pattern.CASE_INSENSITIVE);
            if (sec[0].equals("Sports")) sport = pt;
            if (sec[0].equals("UK") || sec[0].equals("USA") || sec[0].equals("Canada")) english.add(pt);
        }
        List<Xtream.Cat> sports = new ArrayList<>(), rest = new ArrayList<>();
        for (Xtream.Cat c : cats) {
            if (ADULT.matcher(c.name).find()) continue;
            String lang = Xtream.language(c.name, true);
            boolean ok = langs.contains(lang);
            if (!ok && lang.isEmpty() && langs.contains("english"))
                for (java.util.regex.Pattern pt : english) if (pt.matcher(c.name.trim()).find()) ok = true;
            if (!ok) continue;
            if (sport != null && sport.matcher(c.name.trim()).find()) sports.add(c);
            else rest.add(c);
        }
        List<Object[]> out = new ArrayList<>();
        if (!sports.isEmpty()) out.add(new Object[]{"Sports", sports});
        StringBuilder name = new StringBuilder();
        for (String l : langs) if (!l.isEmpty()) name.append(name.length() > 0 ? ", " : "").append(l.substring(0, 1).toUpperCase(Locale.US)).append(l.substring(1));
        if (!rest.isEmpty()) out.add(new Object[]{name.toString(), rest});
        return out;
    }

    /** One version of a title in a few words: its language and its picture quality. */
    /** The same, short enough to sit under a round button: the language over the quality ("English" / "4K"). */
    private static String versionCaption(Xtream.Item x) {
        String lang = x.lang.isEmpty() ? "" : capitalised(java.util.Collections.singletonList(x.lang));
        String q = x.q < 0 ? "Cinema copy" : x.q > 0 ? QUALITY[x.q] : "";
        if (lang.isEmpty() && q.isEmpty()) return "Version";
        return lang.isEmpty() ? q : q.isEmpty() ? lang : lang + "\n" + q;
    }

    private static String versionLabel(Xtream.Item x) {
        List<String> parts = new ArrayList<>();
        if (!x.lang.isEmpty()) parts.add(capitalised(java.util.Collections.singletonList(x.lang)));
        if (x.q < 0) parts.add("Filmed in a cinema");
        else if (x.q > 0) parts.add(QUALITY[x.q]);
        if (parts.isEmpty()) {
            String notes = Xtream.notes(x.name);
            parts.add(notes.isEmpty() ? "Standard" : notes);
        }
        return TextUtils.join("   \u00B7   ", parts);
    }

    /** IMDb's yellow; Rotten Tomatoes' red for a fresh score (60% and up) and green for a rotten one. */
    private static final int IMDB = 0xFFF5C518, FRESH = 0xFFFF6B5E, ROTTEN = 0xFF8FD16A;

    private static void tint(android.text.SpannableStringBuilder b, String words, int colour) {
        int at = b.length();
        b.append(words);
        b.setSpan(new Ui.Tint(colour), at, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** The two scores as coloured words; `labels` 2 writes the names in full, 1 short, 0 leaves only the numbers. */
    private static CharSequence scoreWords(String imdb, String tomato, int labels, String gap) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        if (imdb != null && !imdb.isEmpty()) tint(b, (labels > 0 ? "IMDb" + (labels == 3 ? "  " : " ") : "") + imdb, IMDB);
        if (tomato != null && !tomato.isEmpty()) {
            if (b.length() > 0) b.append(gap);
            int colour = Integer.parseInt(tomato) >= 60 ? FRESH : ROTTEN;
            tint(b, (labels == 3 ? "Rotten Tomatoes  " : labels == 2 ? "RT " : "") + tomato + "%", colour);
        }
        return b;
    }

    private void showScore(Cell h, Xtream.Item x, String[] m) {
        String imdb = m == null ? "" : m[0], tomato = m == null ? "" : m[1];
        CharSequence words = scoreWords(imdb, tomato, 2, "  \u00B7  ");
        if (words.length() == 0 && x.rating > 0) words = "\u2605 " + String.format(Locale.US, "%.1f", x.rating);
        // The tab never runs past the artwork. Where both names do not fit it keeps "IMDb" and lets the percentage
        // speak for Rotten Tomatoes by its colour; on the narrowest posters, the two coloured numbers alone.
        float room = (h.frame != null && h.frame.getWidth() > 0 ? h.frame.getWidth() : px(108)) - px(23);
        for (int labels = 1; labels >= 0 && h.score.getPaint().measureText(words, 0, words.length()) > room; labels--) {
            words = scoreWords(imdb, tomato, labels, labels == 1 ? " \u00B7 " : "  \u00B7  ");
        }
        h.score.setText(words);
        h.score.setVisibility(words.length() == 0 ? View.GONE : View.VISIBLE);
    }

    // ---- the quick menu: Menu on a poster or a channel -----------------------------------------------------

    /**
     * The one Menu shortcut for a title or a channel, wherever it is shown: its quick menu (see quick). `play`
     * plays it as OK on it would (a channel with its neighbours), or null for the usual; `after` redraws what a
     * favourite shows (the heart after a name). The shortcut line at the top says Menu has options.
     */
    private void quickOnMenu(final View v, final Xtream.Item x, final Runnable play, final Runnable after) {
        v.setOnKeyListener((view, code, e) -> quickKey(code, e, x, null, play, after, null, null));
        tip(v, () -> "Options");
    }

    /** Menu, as a card's key listener sees it: the quick menu opens as the key goes down (its release is spent). */
    private boolean quickKey(int code, KeyEvent e, Xtream.Item x, String playWords, Runnable play, Runnable after,
                             List<String> extras, List<Runnable> extraRuns) {
        if (code != KeyEvent.KEYCODE_MENU) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) quick(x, playWords, play, after, extras, extraRuns);
        return true;
    }

    /**
     * Menu on a poster or a channel, as in Encore: what can be done to it without opening it, each row worded for
     * its state now ("Resume  ·  12m left", "Remove from favourites", "Unlike"). A list's own rows (`extras`, run
     * by `extraRuns`) come after Play. Back or Menu closes it; a choice leaves the selector on the poster, and a
     * mark changes nothing else on the screen: it is said in a notice.
     */
    private void quick(final Xtream.Item x, String playWords, Runnable play, final Runnable after,
                       final List<String> extras, final List<Runnable> extraRuns) {
        final boolean live = x.kind == Xtream.LIVE;
        final List<String> more = extras == null ? new ArrayList<>() : extras;
        final String[] known = markedEntry(x);
        // No entry with the very same year (a provider title with no year, or one a year off): the rows are
        // worded from the one near entry, so a mark made from elsewhere can still be taken off here.
        final String[] near = known != null ? known : markedEntry(x, true);
        final int flags = near == null ? 0 : Library.flags(Profiles.prefs(this), near[3]);
        final Runnable plays = play != null ? play : live ? () -> activate(x, null)
                : x.kind == Xtream.SERIES ? () -> playSeries(x) : () -> playFilm(x, false);
        if (playWords == null) playWords = IptvStore.playWords(x.kind == Xtream.MOVIES ? IptvStore.seen(this, x.key()) : null, live);
        final SharedPreferences pr = Profiles.prefs(this);
        final boolean likeOn = Extras.on(pr, "x_similar") && !kidNow(), homeOn = live && !Profiles.kid(this);
        final List<Integer> order = quickRows(IptvStore.quickOrder(live, true, more.size()), likeOn, homeOn);
        final boolean onHome = homeOn && HomeChannels.has(this, x.key());
        String[] names = new String[order.size()];
        for (int i = 0; i < names.length; i++) {
            int row = order.get(i);
            names[i] = row == Q_LIKE ? "More like this" : row == Q_HOME ? (onHome ? "Take off the home screen" : "Add to the home screen")
                    : IptvStore.quickWord(row, playWords, IptvStore.favourite(this, x.key()), flags, more);
        }
        menu(x.title(), names, -1, c -> {
            int row = order.get(c);
            if (row == Q_LIKE) moreLike(x);
            else if (row == Q_HOME) {
                boolean on = HomeChannels.toggle(this, x.key(), x.name, x.icon);
                notice(HomeChannels.shortName(x.name) + (on ? " is on the home screen now" : " taken off the home screen"));
            } else if (row == IptvStore.Q_PLAY) plays.run();
            else if (row == IptvStore.Q_PAGE) activate(x, null);
            else if (row <= IptvStore.Q_EXTRA) extraRuns.get(IptvStore.Q_EXTRA - row).run();
            else if (row == IptvStore.Q_FAV) {
                notice(IptvStore.favouriteNotice(IptvStore.toggleFavourite(this, x.key())));
                if (after != null) after.run();
            } else quickMark(x, known, row, IptvStore.alreadyOn(flags, row), after);
        });
    }

    /** The quick menu's own rows besides IptvStore's: More like this (titles), Add to the home screen (channels). */
    static final int Q_LIKE = -4, Q_HOME = -5;

    /**
     * The quick menu's rows: IptvStore's `base`, with More like this before "Open its page" (as Encore's menu has
     * it) when `like`, and for a channel Add to the home screen after Favourite when `home`.
     */
    static List<Integer> quickRows(List<Integer> base, boolean like, boolean home) {
        List<Integer> out = new ArrayList<>(base);
        int page = out.indexOf(IptvStore.Q_PAGE);
        if (like && page >= 0) out.add(page, Q_LIKE);
        int fav = out.indexOf(IptvStore.Q_FAV);
        if (home && page < 0 && fav >= 0) out.add(fav + 1, Q_HOME);
        return out;
    }

    /** "More like <title>": the account's own titles most like `x`, as a page of posters (the title page's row, in full). */
    private void moreLike(final Xtream.Item x) {
        final String langs = Xtream.languageFilter(this), rank = Xtream.rank(this);
        final List<String> hiddenCats = hidden(x.kind);
        go(() -> shelf("More like " + x.clean, () -> likeThis(x, "", langs, rank, hiddenCats, 60)));
    }

    /**
     * Switches one of Encore's marks on `x` from the quick menu. A title not known by its exact year is first found
     * in Watch Next's source (the network; a moment). `offeredOn`: the row said the mark was on ("Remove …").
     */
    private void quickMark(final Xtream.Item x, String[] known, final int flag, final boolean offeredOn, final Runnable after) {
        if (known != null) {
            markTitle(x, known, flag, Charts.knownInfo(known[3]), after);
            return;
        }
        final int mine = gen;
        Ui.work(() -> {
            String[] found = null;
            Charts.Info details = null;
            boolean failed = false;
            try {
                found = catalogueEntry(x);
            } catch (Exception e) {
                Log.w(TAG, "lookup failed: " + e.getClass().getSimpleName());
                failed = true;
            }
            // Its genres, people and length, so the mark counts for recommendations and badges as a title
            // page's does. Without them the mark is still made.
            try {
                if (found != null) details = Charts.infoKept(found);
            } catch (Exception e) {
                Log.w(TAG, "details failed: " + e.getClass().getSimpleName());
            }
            final String[] m = found;
            final Charts.Info i = details;
            final boolean offline = failed;
            main.post(() -> {
                if (mine != gen) return;                   // the viewer has gone to another screen meanwhile
                if (m == null) notice(offline ? "Could not reach Encore's catalogue. Try again in a moment." : "This title was not found in Encore's catalogue");
                else if (!quickSwitches(offeredOn, Library.flags(Profiles.prefs(this), m[3]), flag))
                    notice(IptvStore.markNotice(flag, 0, Library.flags(Profiles.prefs(this), m[3]), false));   // already as the row asked: say so
                else markTitle(x, m, flag, i, after);
            });
        });
    }

    /** Charts.Info's leading people as Library keeps them: names joined by "|"; "" when unknown. */
    static String peopleOf(Charts.Info details) {
        StringBuilder s = new StringBuilder();
        if (details != null) for (String[] who : details.people) s.append(s.length() == 0 ? "" : "|").append(who[0]);
        return s.toString();
    }

    /**
     * Switches mark `flag` on Watch Next's entry `m` for `x` and says what it did; watched leaves Continue Watching.
     * `details` (null when not known) are kept with the mark, as a title page keeps them.
     */
    private void markTitle(Xtream.Item x, String[] m, int flag, Charts.Info details, Runnable then) {
        SharedPreferences p = Profiles.prefs(this);
        int before = Library.flags(p, m[3]);
        Library.toggle(p, m, details == null ? "" : details.genreCodes, flag, peopleOf(details), details == null ? 0 : details.minutes);
        int after = Library.flags(p, m[3]);
        boolean left = flag == Library.WATCHED && (after & Library.WATCHED) != 0 && IptvStore.forgetTitle(this, x.key());
        notice(IptvStore.markNotice(flag, before, after, left));
        afterMark(p);
        if (then != null) then.run();             // the poster's marks, in place
    }

    /** After a mark here: Encore's You count is asked again. */
    private void afterMark(SharedPreferences p) {
        markIndex = null;                      // the posters' marks are read afresh
        Yours.markedElsewhere();
    }

    /** Plays a series from the quick menu: its episodes are fetched, then the one to watch next plays. */
    private void playSeries(final Xtream.Item x) {
        final int mine = gen;
        notice("Loading the episodes\u2026");
        Ui.work(() -> {
            List<Xtream.Episode> got = null;
            try {
                got = Xtream.episodes(this, x.id);
            } catch (Exception e) {
                Log.w(TAG, "episodes failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address
            }
            final List<Xtream.Episode> list = got;
            main.post(() -> {
                // Not over something else: the viewer may have started a film, or left, while these loaded.
                if (mine != gen || !inFront || isFinishing()) return;
                Xtream.Episode e = nextEpisode(list);
                if (e != null) playEpisode(x, list, e);
                else notice(list == null ? "Could not load the episodes. Try again in a moment." : "Your provider lists no episodes for this series");
            });
        });
    }

    /** Encore's marks on the viewer's own titles by name and year, made once per screen (see marksOf). */
    private java.util.Map<String, Integer> markIndex;
    private int markIndexGen = -1;

    /** Encore's marks (Library flags) on `x`: its own entry of the same name and year, as ownEntry finds it. */
    private int marksOf(Xtream.Item x) {
        if (markIndex == null || markIndexGen != gen) {
            List<String[]> mine = new ArrayList<>();
            for (org.json.JSONArray t : Library.raw(Profiles.prefs(this))) {
                mine.add(new String[]{t.optString(0), t.optString(1), t.optString(2), t.optString(3), String.valueOf(t.optInt(6))});
            }
            markIndex = markIndex(mine);
            markIndexGen = gen;
        }
        return marksFrom(markIndex, x);
    }

    /** The key a title is filed under in the mark index: film or series, its plain name, its year. */
    private static String markKey(boolean series, String name, String year) {
        String plain = Xtream.plain(name);
        return plain.isEmpty() || year.isEmpty() ? null : (series ? "s|" : "f|") + plain + "|" + year;
    }

    /** `mine` ({title, year, tomato, id, flags}) by markKey, the titles that carry a mark only. */
    static java.util.Map<String, Integer> markIndex(List<String[]> mine) {
        java.util.Map<String, Integer> out = new java.util.HashMap<>();
        for (String[] t : mine) {
            int flags;
            try {
                flags = Integer.parseInt(t[4]);
            } catch (NumberFormatException e) {
                continue;
            }
            String k = markKey(t[3].startsWith("ts"), t[0], t[1]);
            if (flags != 0 && k != null && !out.containsKey(k)) out.put(k, flags);
        }
        return out;
    }

    /** The marks of `x` in `index`: by its name, else its name without a language at its end ("Satya Hindi"). */
    static int marksFrom(java.util.Map<String, Integer> index, Xtream.Item x) {
        if (x.kind == Xtream.LIVE) return 0;
        boolean series = x.kind == Xtream.SERIES;
        String k = markKey(series, x.clean, x.year);
        Integer f = k == null ? null : index.get(k);
        String shorter = f == null ? withoutLanguage(x.clean) : null;
        if (shorter != null) {
            k = markKey(series, shorter, x.year);
            f = k == null ? null : index.get(k);
        }
        return f == null ? 0 : f;
    }

    /** What follows a poster's name: a star for a favourite (a heart is Encore's Liked), then Encore's marks. */
    static String posterMarks(boolean favourite, int flags) {
        return (favourite ? "  \u2605" : "") + Today.marksOf(flags);
    }

    private void bindPoster(final Cell h, final Xtream.Item x) {
        // A change from the quick menu (favourite, or one of Encore's marks) shows on this poster at once.
        final Runnable marks = () -> {
            if (h.marks != null) h.marks.setText(posterMarks(IptvStore.favourite(this, x.key()), marksOf(x)));
        };
        quickOnMenu(h.itemView, x, null, marks);
        h.name.setText(x.clean);
        marks.run();
        // Under the name: the year, then either how many versions there are or what this one is.
        String what = x.versions > 1 ? x.versions + " versions" : Xtream.notes(x.name);
        h.sub.setText(x.year + (what.isEmpty() ? "" : (x.year.isEmpty() ? "" : "   ·   ") + what));
        h.blank.setText(x.clean);
        IptvStore.picture(x.icon, h.picture, px(150), titleKey(x), art(x));
        if (h.score == null) return;
        final String key = titleKey(x);
        h.score.setTag(key);
        String[] near = metaNear.get(key);
        showScore(h, x, near);
        if (near != null) return;
        // Scores are asked for only once the poster has stayed on screen for a moment, two at a time.
        main.postDelayed(() -> {
            if (!key.equals(h.score.getTag()) || !h.itemView.isAttachedToWindow()) return;
            lookups.execute(() -> {
                // Queued while it scrolled: a poster that has gone (recycled, or off the screen) is not looked up.
                if (!key.equals(h.score.getTag()) || !h.itemView.isAttachedToWindow()) return;
                final String[] got = meta(x);
                main.post(() -> {
                    if (got != null && key.equals(h.score.getTag())) showScore(h, x, got);
                });
            });
        }, 400);
    }

    private Cell channelCell() {
        final LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(12), px(8), px(14), px(8));
        r.setFocusable(true);
        r.setClickable(true);
        r.setBackground(Kit.clear());                 // a background from the start: the first selection asks no layout
        TextView num = text("", 12, 0x99FFFFFF);
        num.setGravity(Gravity.END);
        r.addView(num, new LinearLayout.LayoutParams(px(44), -2));
        // Art: a logo arriving does not ask for a layout of the whole screen (its box never changes size). A plain
        // picture did, for every logo that came in while the list scrolled.
        ImageView pic = new Art(this);
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(40), px(28));
        pl.setMargins(px(12), 0, px(12), 0);
        r.addView(pic, pl);
        TextView n = text("", 15, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        Cell c = new Cell(r);
        c.name = n;
        c.number = num;
        c.picture = pic;
        return c;
    }

    /** The selected channel's schedule, once the selector has rested on it for a moment. */
    private void showGuide(final Xtream.Item x, final LinearLayout pane) {
        main.removeCallbacksAndMessages(pane);
        pane.setTag(R.id.still_id, x.id);                 // the channel this card is for now
        main.postAtTime(() -> Ui.work(() -> {
            final List<IptvDb.Show> shows = Xtream.schedule(this, x.id, false);
            main.post(() -> {
                // A slow answer for a channel the selector has left must not cover the one it is on now.
                if (!pane.isAttachedToWindow() || !x.id.equals(pane.getTag(R.id.still_id))) return;
                pane.removeAllViews();
                TextView name = text(x.name, 16, 0xFFFFFFFF);
                name.setMaxLines(2);
                pane.addView(name);
                if (shows.isEmpty()) {
                    TextView none = text("Your provider has no schedule for this channel.", 13, 0x99FFFFFF);
                    none.setPadding(0, px(10), 0, 0);
                    pane.addView(none);
                    return;
                }
                SimpleDateFormat at = new SimpleDateFormat("h:mm a", Locale.US);
                long now = System.currentTimeMillis();
                boolean later = false;
                for (int i = 0; i < Math.min(7, shows.size()); i++) {
                    IptvDb.Show s = shows.get(i);
                    boolean on = s.start <= now;
                    if (on || !later) {
                        TextView cap = caption(on ? "NOW" : "NEXT");
                        cap.setPadding(0, px(i == 0 ? 14 : 16), 0, px(4));
                        cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                        pane.addView(cap);
                        if (!on) later = true;
                    }
                    TextView t = text(s.title, on ? 15 : 13, on ? 0xFFFFFFFF : 0xD9FFFFFF);
                    t.setMaxLines(2);
                    t.setPadding(0, on ? 0 : px(6), 0, 0);
                    pane.addView(t);
                    TextView when = text(at.format(new Date(s.start)) + (on ? "  to  " + at.format(new Date(s.stop)) : ""), 11, 0x99FFFFFF);
                    when.setPadding(0, px(2), 0, 0);
                    pane.addView(when);
                    if (on) {
                        if (s.stop > s.start) {
                            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(3));
                            bl.topMargin = px(8);
                            pane.addView(progress((now - s.start) / (float) (s.stop - s.start)), bl);
                        }
                        if (!s.about.isEmpty()) {
                            TextView about = text(s.about, 12, 0xB8FFFFFF);
                            about.setMaxLines(4);
                            about.setEllipsize(TextUtils.TruncateAt.END);
                            about.setLineSpacing(0f, 1.2f);
                            about.setPadding(0, px(8), 0, 0);
                            pane.addView(about);
                        }
                    }
                }
            });
        }), pane, android.os.SystemClock.uptimeMillis() + 450);
    }

    /** Downloads the schedules of the channels in the list showing (up to 150), so they are there offline. */
    private void fetchGuides(final long[] ids) {
        if (ids.length == 0) return;
        final int n = Math.min(150, ids.length);
        notice("Downloading schedules for " + n + " channels…");
        Ui.work(() -> {
            final List<Xtream.Item> channels = db.rows(ids, 0, n);
            final java.util.concurrent.atomic.AtomicInteger found = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(3);
            for (final Xtream.Item x : channels) {
                pool.execute(() -> {
                    if (!Xtream.schedule(this, x.id, true).isEmpty()) found.incrementAndGet();
                });
            }
            pool.shutdown();
            try {
                pool.awaitTermination(4, java.util.concurrent.TimeUnit.MINUTES);
            } catch (InterruptedException ignored) {
            }
            main.post(() -> notice(found.get() == 0 ? "Your provider has no schedules for these channels"
                    : "Schedules saved for " + found.get() + " of " + n + " channels"));
        });
    }

    /** OK on something: a channel plays (with its neighbours, for channel up and down); a title opens its page. */
    private void activate(Xtream.Item x, List<Xtream.Item> around) {
        stopPreview();                    // the player needs the provider's connection the preview was using
        if (x.kind != Xtream.LIVE) {
            go(() -> title(x));
            return;
        }
        List<IptvPlayer.Entry> queue = new ArrayList<>();
        int index = 0;
        List<Xtream.Item> channels = around == null || around.isEmpty() ? java.util.Collections.singletonList(x) : around;
        boolean found = false;
        for (Xtream.Item c : channels) {
            if (c.kind != Xtream.LIVE) continue;
            if (c.id.equals(x.id)) {
                index = queue.size();
                found = true;
            }
            queue.add(IptvPlayer.Entry.live(this, c));
        }
        // The channel pressed is always the one that plays: missing from its neighbours, it leads them.
        if (!found) queue.add(0, IptvPlayer.Entry.live(this, x));
        returning = true;
        IptvPlayer.start(this, queue, index);
    }

    // ---- Search ----------------------------------------------------------------------------------------

    private void searchTab() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        content.addView(col, new FrameLayout.LayoutParams(-1, -1));
        searchInto(col, -1, 64);
    }

    /** What was last looked for inside Live TV, Movies and Series (by kind), each kept apart from the Search screen's. */
    private final String[] sectionSearch = {"", "", ""};

    /** Search inside one section (Live TV, Movies or Series), from the Search button on its line of buttons. */
    private void searchIn(int kind) {
        String what = kind == Xtream.LIVE ? "Live TV" : kind == Xtream.MOVIES ? "Movies" : "Series";
        LinearLayout col = page("Search " + what, "Back: return");
        searchInto(col, kind, 0);
        final View box = col.findViewWithTag("first");
        if (box != null) main.post(box::requestFocus);
    }

    /** A search box and its results; `only` is one kind, or -1 for channels, films and series together. */
    private void searchInto(LinearLayout col, final int only, int leftDp) {
        final int mine = gen;
        // Back from a result's page: the results come again and Back's own return (returnTo) puts the selector on
        // the one that was opened; taking it to the first result here sent it to the start instead.
        final boolean[] cameBack = {backing};
        final boolean all = only < 0;
        final EditText box = field(all ? "Search channels, films and series" : only == Xtream.LIVE ? "Search channels"
                : only == Xtream.MOVIES ? "Search films" : "Search series", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setText(all ? lastSearch : sectionSearch[only]);
        box.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.setTag("first");
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.setMargins(px(leftDp), px(all ? 4 : 18), 0, 0);
        col.addView(phoneRow(box, px(560), "Search", "Search for"), bl);
        final TextView tip = text("Press OK to type, or hold the microphone button on the remote and say it.", 12, 0x99FFFFFF);
        tip.setPadding(px(leftDp + 2), px(10), 0, px(4));
        col.addView(tip);
        final FrameLayout results = new FrameLayout(this);
        results.setClipChildren(false);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, 0, 1f);
        rl.setMargins(-px(64 - leftDp), 0, -px(64 - leftDp), 0);        // the rows bring their own left margin
        col.addView(results, rl);
        // OK on the keyboard searches and takes the selector to the results; a pause in typing searches too
        // (live), leaving the selector in the box.
        final boolean[] toResults = {true};
        final Runnable run = () -> {
            final String q = box.getText().toString().trim();
            final boolean take = toResults[0];
            toResults[0] = true;
            if (q.length() < 2) {
                // Deleted back to nothing (or one letter): the old results go, and one still on its way is dropped.
                ++searchGen;
                results.removeAllViews();
                tip.setText("Press OK to type, or hold the microphone button on the remote and say it.");
                if (all) lastSearch = q;
                else sectionSearch[only] = q;
                return;
            }
            if (all) lastSearch = q;
            else sectionSearch[only] = q;
            tip.setText("Searching…");
            final int asked = ++searchGen;
            Ui.work(() -> {
                // A search looks at the whole library, whatever languages the lists are narrowed to: asking for a
                // title by name is reason enough to show it. The owner's languages still decide which version leads.
                final String rank = Xtream.rank(this);
                final int most = all ? 30 : 60;
                final List<Xtream.Item> none = new ArrayList<>();
                // In a child's profile, nothing from the categories its lists leave out (adultCats).
                final List<Xtream.Item> films = all || only == Xtream.MOVIES ? forProfile(db.search(q, Xtream.MOVIES, most, "", rank), Xtream.MOVIES) : none,
                        shows = all || only == Xtream.SERIES ? forProfile(db.search(q, Xtream.SERIES, most, "", rank), Xtream.SERIES) : none,
                        live = all || only == Xtream.LIVE ? forProfile(db.search(q, Xtream.LIVE, most), Xtream.LIVE) : none;
                main.post(() -> {
                    // Only the latest words: a slower search for "ba" must not cover the one for "batman".
                    if (mine != gen || asked != searchGen || !results.isAttachedToWindow()) return;
                    results.removeAllViews();
                    int total = films.size() + shows.size() + live.size();
                    tip.setText(total == 0 ? "Nothing in your lists matches “" + q + "”." : "Results for “" + q + "”");
                    LinearLayout body = scrolling(results, 0);
                    if (total == 0) {
                        encoreRow(body, q);
                        return;
                    }
                    View firstHit = null;
                    Object[][] rows = {{"Films", films}, {"Series", shows}};
                    for (Object[] r : rows) {
                        @SuppressWarnings("unchecked") List<Xtream.Item> list = (List<Xtream.Item>) r[1];
                        if (list.isEmpty()) continue;
                        LinearLayout strip = strip(body, (String) r[0]);
                        for (final Xtream.Item x : list) {
                            Cell c = posterCell(px(118));
                            bindPoster(c, x);
                            c.itemView.setOnClickListener(v -> activate(x, null));
                            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(130), -2);
                            lp.setMarginEnd(px(8));
                            strip.addView(c.itemView, lp);
                            if (firstHit == null) firstHit = c.itemView;
                        }
                    }
                    if (!live.isEmpty()) {
                        LinearLayout strip = strip(body, "Channels");
                        for (final Xtream.Item x : live) {
                            View card = wide(x.name, "Channel " + x.num, x.icon, 0f, () -> activate(x, live));
                        quickOnMenu(card, x, () -> activate(x, live), null);
                            strip.addView(card);
                            if (firstHit == null) firstHit = card;
                        }
                    }
                    encoreRow(body, q);
                    View held = root.findFocus();             // not from the tab capsule, or anything outside this page, if the viewer moved there meanwhile
                    if (firstHit != null && !cameBack[0] && take && (held == null || within(held, col))) firstHit.requestFocus();
                    cameBack[0] = false;                  // a new search typed after coming back starts on its first result
                });
            });
        };
        box.setOnEditorActionListener((v, action, e) -> {
            main.removeCallbacksAndMessages(box);
            run.run();
            return true;
        });
        if (box.getText().toString().trim().length() >= 2) run.run();
        box.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence t, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence t, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable t) {
                main.removeCallbacksAndMessages(box);
                if (mine != gen || t.toString().trim().length() < 2) return;
                main.postAtTime(() -> {
                    if (mine != gen || !box.isAttachedToWindow()) return;
                    toResults[0] = false;
                    run.run();
                }, box, android.os.SystemClock.uptimeMillis() + LIVE_SEARCH_MS);
            }
        });
    }

    /** How long typing must pause before what is in the search box is looked for. */
    static final long LIVE_SEARCH_MS = 700;

    /** Under the results (or alone, with none): a capsule that looks for the same words in Encore, across every service. */
    private void encoreRow(LinearLayout body, final String q) {
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setPadding(px(64), px(22), 0, px(12));
        line.addView(pill("Search Encore for \u201C" + q + "\u201D  \u203A", () -> searchEncore(q)));
        body.addView(line);
    }

    // ---- Settings --------------------------------------------------------------------------------------

    /** A settings row: its name at the left, its value at the right; white when selected. Not selectable without `press`. */
    private LinearLayout setting(LinearLayout body, String name, String value, final Runnable press) {
        final LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(18), px(13), px(18), px(13));
        final TextView n = text(name, 15, 0xFFFFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView v = text(value, 14, 0xB8FFFFFF);
        v.setPadding(px(20), 0, 0, 0);
        r.addView(v);
        if (press != null) {
            TextView arrow = text("›", 18, 0x80FFFFFF);
            arrow.setPadding(px(14), 0, 0, px(2));
            r.addView(arrow);
        }
        r.setBackground(idle(r, 14));
        r.setFocusable(press != null);
        r.setClickable(press != null);
        r.setOnFocusChangeListener((x, f) -> {
            r.setBackground(f ? lit(r, 14, Ui.FOCUS) : idle(r, 14));
        });
        if (press != null) r.setOnClickListener(x -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(640), -2);
        lp.bottomMargin = px(8);
        body.addView(r, lp);
        return r;
    }

    private static void value(LinearLayout row, String s) {
        ((TextView) row.getChildAt(1)).setText(s);
    }

    /**
     * A settings row with a short line under its name saying what it does, and its value at the right. Every such
     * row is the same height, and a value never runs past its own width (it shortens with an ellipsis instead).
     */
    private LinearLayout setting(LinearLayout body, String name, String about, String value, final Runnable press) {
        LinearLayout r = setting(body, name, value, press);
        View n = r.getChildAt(0);
        r.removeViewAt(0);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(n, new LinearLayout.LayoutParams(-1, -2));
        TextView a = text(about, 12, 0x99FFFFFF);
        a.setSingleLine(true);
        a.setEllipsize(TextUtils.TruncateAt.END);
        a.setPadding(0, px(2), 0, 0);
        words.addView(a, new LinearLayout.LayoutParams(-1, -2));
        r.addView(words, 0, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setPadding(px(18), px(9), px(18), px(9));
        r.setMinimumHeight(px(SETTING_ROW_DP));
        TextView v = (TextView) r.getChildAt(1);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setMaxWidth(px(SETTING_VALUE_DP));
        return r;
    }

    /** The height of a settings row with its line of words, and the widest its value may be. */
    static final int SETTING_ROW_DP = 60, SETTING_VALUE_DP = 230;

    /** A section's title on the settings page; the first one has no gap above it. */
    private void section(LinearLayout body, String title, boolean first) {
        TextView cap = caption(title);
        cap.setPadding(px(4), first ? 0 : px(20), 0, px(8));
        body.addView(cap);
    }

    /** The sections of the settings page, in order. */
    static final String[] SETTING_SECTIONS = {"ACCOUNT", "WATCHING", "LIBRARY", "SPORTS", "STORAGE"};

    private void settingsTab() {
        LinearLayout body = scrolling(content, 0);
        body.setPadding(px(64) + px(40), px(18), px(40), px(60));
        final SharedPreferences store = Profiles.prefs(this);

        // ACCOUNT: who is signed in, moving the setup between TVs, signing out.
        section(body, SETTING_SECTIONS[0], true);
        String until = Xtream.accountLine(this).replace(Xtream.user(this), "").replace("   ·   ", "").trim();
        int streams = Xtream.connections(this);
        setting(body, Xtream.user(this), "Signed in   ·   " + streams + (streams == 1 ? " stream at a time" : " streams at a time"), until, null);
        // A child's profile can see the account but not send it, replace it, or remove it.
        final boolean kid = Profiles.kid(this);
        if (!kid) {
            LinearLayout first = setting(body, "Send this setup to another TV", "The account and your choices, over Wi-Fi", "", () -> go(this::sendSetup));
            first.setTag("first");
            setting(body, "Receive a setup from another TV", "Shows a code to enter on the other TV", "", () -> go(this::receiveSetup));
            setting(body, "Sign out", "Removes the account from this TV", "", this::confirmSignOut);
        }

        // WATCHING: how each title plays.
        section(body, SETTING_SECTIONS[1], false);
        // Which audio and subtitles every title starts with (a title's own choice, once made, still wins).
        final List<String> langNames = new ArrayList<>();
        langNames.add("english");
        for (String l : Xtream.chosen(this)) if (!langNames.contains(l)) langNames.add(l);
        final LinearLayout[] audioRow = new LinearLayout[1], subRow = new LinearLayout[1];
        audioRow[0] = setting(body, "Audio language", "What every title starts in", langWord(store.getString("iptv_audio_lang", ""), "As the stream says"), () -> {
            final String[] langLabels = new String[langNames.size() + 1];
            final String[] langIsos = new String[langLabels.length];
            langLabels[0] = "As the stream says";
            langIsos[0] = "";
            for (int i = 0; i < langNames.size(); i++) {
                langLabels[i + 1] = capitalised(java.util.Collections.singletonList(langNames.get(i)));
                langIsos[i + 1] = isoOf(langNames.get(i));
            }
            int now = java.util.Arrays.asList(langIsos).indexOf(store.getString("iptv_audio_lang", ""));
            menu("Audio language", langLabels, Math.max(0, now), c -> {
                store.edit().putString("iptv_audio_lang", langIsos[c]).apply();
                value(audioRow[0], langLabels[c]);
            });
        });
        subRow[0] = setting(body, "Subtitles", "Turned on when a title has this language", langWord(store.getString("iptv_sub_lang", ""), "Off"), () -> {
            final String[] langLabels = new String[langNames.size() + 1];
            final String[] langIsos = new String[langLabels.length];
            langLabels[0] = "Off";
            langIsos[0] = "";
            for (int i = 0; i < langNames.size(); i++) {
                langLabels[i + 1] = capitalised(java.util.Collections.singletonList(langNames.get(i))) + ", when there are some";
                langIsos[i + 1] = isoOf(langNames.get(i));
            }
            int now = java.util.Arrays.asList(langIsos).indexOf(store.getString("iptv_sub_lang", ""));
            menu("Subtitles", langLabels, Math.max(0, now), c -> {
                store.edit().putString("iptv_sub_lang", langIsos[c]).apply();
                value(subRow[0], c == 0 ? "Off" : capitalised(java.util.Collections.singletonList(langNames.get(c - 1))));
            });
        });
        setting(body, "Subtitles from OpenSubtitles", "For titles that come without any", OpenSubs.ready(this) ? "Key set" : "Not set up",
                () -> go(this::openSubsPage));
        final boolean can = Xtream.connections(this) >= 2;
        final LinearLayout[] previews = new LinearLayout[1];
        previews[0] = setting(body, "Previews while scrubbing", "Small pictures above the bar as you seek", can ? (store.getBoolean("iptv_previews", true) ? "On" : "Off")
                : store.getBoolean("iptv_previews_try", false) ? "Trying anyway" : "Off: 1-stream account", () -> {
            if (!can) {
                // A preview is read over a second connection. On a one-stream account that may fail, or may cut the film.
                boolean on = !store.getBoolean("iptv_previews_try", false);
                store.edit().putBoolean("iptv_previews_try", on).apply();
                value(previews[0], on ? "Trying anyway" : "Off: 1-stream account");
                if (on) notice("Previews will be tried. If a film stops while you scrub, switch this off again.");
                return;
            }
            boolean on = !store.getBoolean("iptv_previews", true);
            store.edit().putBoolean("iptv_previews", on).apply();
            value(previews[0], on ? "On" : "Off");
        });
        final LinearLayout[] scoreRow = new LinearLayout[1];
        scoreRow[0] = setting(body, "IMDb and Rotten Tomatoes scores", String.format(Locale.US, "Looked up for %,d titles so far", db.metaCount()),
                store.getBoolean("iptv_scores_fill", true) ? "On" : "Off", () -> {
            boolean on = !store.getBoolean("iptv_scores_fill", true);
            store.edit().putBoolean("iptv_scores_fill", on).apply();
            if (on) fillScores();
            else filling = false;
            value(scoreRow[0], on ? "On" : "Off");
        });

        // LIBRARY: the lists, and what of them is shown.
        section(body, SETTING_SECTIONS[2], false);
        final SimpleDateFormat day = new SimpleDateFormat("d MMM, h:mm a", Locale.US);
        long oldest = Long.MAX_VALUE;
        for (int k = 0; k < 3; k++) oldest = Math.min(oldest, Xtream.fetchedAt(this, k));
        setting(body, "Refresh lists now", "Fetches channels, films and series again", Xtream.busy ? "Working…" : oldest > 0 ? "Last  " + day.format(new Date(oldest)) : "Never fetched", () -> {
            startRefresh();
        });
        final int[] choices = {0, 3, 7};
        final String[] names = {"Never", "Every 3 days", "Every week"};
        final LinearLayout[] auto = new LinearLayout[1];
        int have = Xtream.autoDays(this);
        auto[0] = setting(body, "Refresh by itself", "Opening the app never fetches the lists", names[have == 0 ? 0 : have <= 3 ? 1 : 2], () -> {
            int now = Xtream.autoDays(this), at = ((now == 0 ? 0 : now <= 3 ? 1 : 2) + 1) % 3;
            Xtream.prefs(this).edit().putInt("auto_days", choices[at]).apply();
            value(auto[0], names[at]);
        });
        List<String> speak = Xtream.chosen(this);
        setting(body, "Languages", "Films and series shown in lists and search", speak.isEmpty() ? "All" : speak.size() <= 3 ? capitalised(speak) : speak.size() + " chosen", () -> go(this::languages));
        if (!kid) setting(body, "Hide categories", "Take categories out of the sidebar", hidden(0).size() + hidden(1).size() + hidden(2).size() + " hidden", () -> go(this::hideCategories));

        // SPORTS: the teams and leagues followed, and their games on Home.
        section(body, SETTING_SECTIONS[3], false);
        int teams = Sports.teams(store).size(), leagues = Sports.leagues(store).size();
        setting(body, "Your teams and leagues", "Whose games show at the end of Home", teams + (teams == 1 ? " team" : " teams")
                + (leagues == 0 ? "" : ", " + leagues + (leagues == 1 ? " league" : " leagues")), () -> go(this::teamsPage));
        final LinearLayout[] sportRow = new LinearLayout[1];
        sportRow[0] = setting(body, "Sports scores on Home", "Your teams' games at the end of Home", store.getBoolean("sport_on", true) ? "On" : "Off", () -> {
            boolean on = !store.getBoolean("sport_on", true);
            store.edit().putBoolean("sport_on", on).apply();
            value(sportRow[0], on ? "On" : "Off");
        });
        final LinearLayout[] autoRow = new LinearLayout[1];
        autoRow[0] = setting(body, "Track live games by themselves", "A live game of your teams moves to the top", Sports.autoTrack(store) ? "On" : "Off", () -> {
            boolean on = !Sports.autoTrack(store);
            store.edit().putBoolean("sport_auto", on).apply();
            value(autoRow[0], on ? "On" : "Off");
        });

        // STORAGE: what is kept on this TV.
        section(body, SETTING_SECTIONS[4], false);
        setting(body, "Clear Continue Watching", "Empties the Continue Watching row", "", () -> {
            store.edit().remove("iptv_seen").apply();
            notice("Continue Watching is empty");
        });
        setting(body, "Clear saved pictures", "Posters are fetched again when shown", "", () -> {
            IptvStore.clearPictureStore(this);
            notice("Saved pictures cleared");
        });
    }

    /** A language's two-letter code from its English name ("hindi" gives "hi"), or "" when unknown. */
    private static String isoOf(String name) {
        for (Locale l : Locale.getAvailableLocales()) if (l.getDisplayLanguage(Locale.ENGLISH).equalsIgnoreCase(name)) return l.getLanguage();
        return "";
    }

    private static String langWord(String iso, String none) {
        return iso == null || iso.isEmpty() ? none : new Locale(iso).getDisplayLanguage(Locale.ENGLISH);
    }

    private static String capitalised(List<String> keys) {
        List<String> out = new ArrayList<>();
        for (String k : keys) out.add(k.isEmpty() ? k : k.substring(0, 1).toUpperCase(Locale.US) + k.substring(1));
        return TextUtils.join(", ", out);
    }

    /** Which languages of films and series to show. Titles whose language the provider does not say always stay. */
    private void languages() {
        LinearLayout col = page("Languages", "OK chooses   \u00B7   Back: done");
        LinearLayout body = scrolling(col, 14);
        final SharedPreferences p = Xtream.prefs(this);
        TextView say = text("Only films and series in the languages you choose are shown in lists, the Home rows and search. With nothing chosen, "
                + "everything is shown. Some titles and categories do not say their language; the first row decides whether those stay.", 13, 0xB8FFFFFF);
        say.setLineSpacing(0f, 1.25f);
        say.setPadding(px(4), 0, px(300), px(14));
        body.addView(say);
        final List<String[]> found = db.languages();
        boolean first = true;
        final LinearLayout[] unknown = new LinearLayout[1];
        unknown[0] = setting(body, "Titles with no language stated", p.getBoolean("lang_unknown", false) ? "\u2713  Shown" : "Hidden while languages are chosen", () -> {
            boolean now = !p.getBoolean("lang_unknown", false);
            p.edit().putBoolean("lang_unknown", now).apply();
            value(unknown[0], now ? "\u2713  Shown" : "Hidden while languages are chosen");
        });
        unknown[0].setTag("first");
        first = false;
        for (final String[] l : found) {
            final String key = l[0];
            final LinearLayout[] r = new LinearLayout[1];
            final String count = String.format(Locale.US, "%,d titles", Integer.parseInt(l[1]));
            r[0] = setting(body, capitalised(java.util.Collections.singletonList(key)), (Xtream.chosen(this).contains(key) ? "\u2713  Shown   \u00B7   " : "") + count, () -> {
                List<String> all = Xtream.chosen(this);
                boolean now = !all.remove(key);
                if (now) all.add(key);
                p.edit().putString("langs", TextUtils.join(",", all)).apply();
                value(r[0], (now ? "\u2713  Shown   \u00B7   " : "") + count);
            });
            if (first) {
                r[0].setTag("first");
                first = false;
            }
        }
        if (found.isEmpty()) body.addView(text("Your provider's lists do not say what language anything is in.", 14, 0xD9FFFFFF));
    }

    private boolean isHidden(String key) {
        return ("," + Xtream.prefs(this).getString("hidden", "") + ",").contains("," + key + ",");
    }

    private void setHidden(List<String> keys, boolean hide) {
        SharedPreferences p = Xtream.prefs(this);
        List<String> all = new ArrayList<>(Arrays.asList(p.getString("hidden", "").split(",")));
        all.remove("");
        for (String k : keys) {
            all.remove(k);
            if (hide) all.add(k);
        }
        p.edit().putString("hidden", TextUtils.join(",", all)).apply();
    }

    /** The part of a category's name that groups it with its neighbours: what stands before " | ", else its first word. */
    private static String groupOf(String name) {
        String n = name.trim();
        int bar = n.indexOf('|');
        if (bar > 0) return n.substring(0, bar).trim().toUpperCase(Locale.US);
        int colon = n.indexOf(':');
        if (colon > 0 && colon <= 4) return n.substring(0, colon).trim().toUpperCase(Locale.US);
        int space = n.indexOf(' ');
        return (space > 2 ? n.substring(0, space) : n).toUpperCase(Locale.US);
    }

    /** Hide categories, first step: which library. Hundreds of categories are never shown as one list. */
    private void hideCategories() {
        LinearLayout col = page("Hide categories", "Back: done");
        LinearLayout body = scrolling(col, 14);
        TextView say = text("Hidden categories leave the sidebar and the All list. Choose a library, then a group: you can hide a whole group at once or pick inside it.", 13, 0xB8FFFFFF);
        say.setLineSpacing(0f, 1.25f);
        say.setPadding(px(4), 0, px(300), px(14));
        body.addView(say);
        for (int k = 0; k < 3; k++) {
            final int kind = k;
            List<Xtream.Cat> cats = db.cats(k);
            int off = 0;
            for (Xtream.Cat c : cats) if (isHidden(kind + ":" + c.id)) off++;
            LinearLayout r = setting(body, Xtream.NAMES[k], cats.size() + " categories" + (off > 0 ? "   \u00B7   " + off + " hidden" : ""), () -> go(() -> hideGroups(kind)));
            if (k == 0) r.setTag("first");
        }
    }

    /** Second step: the library's categories gathered into groups by the start of their names. */
    private void hideGroups(final int kind) {
        LinearLayout col = page(Xtream.NAMES[kind], "OK opens a group   \u00B7   Back: return");
        LinearLayout body = scrolling(col, 14);
        final java.util.LinkedHashMap<String, List<Xtream.Cat>> groups = new java.util.LinkedHashMap<>();
        for (Xtream.Cat c : db.cats(kind)) {
            String g = groupOf(c.name);
            if (!groups.containsKey(g)) groups.put(g, new ArrayList<Xtream.Cat>());
            groups.get(g).add(c);
        }
        boolean first = true;
        for (final java.util.Map.Entry<String, List<Xtream.Cat>> e : groups.entrySet()) {
            final List<Xtream.Cat> in = e.getValue();
            int off = 0, titles = 0;
            for (Xtream.Cat c : in) {
                if (isHidden(kind + ":" + c.id)) off++;
                titles += c.count;
            }
            String state = off == 0 ? "" : off == in.size() ? "Hidden   \u00B7   " : off + " hidden   \u00B7   ";
            final LinearLayout[] r = new LinearLayout[1];
            if (in.size() == 1) {
                // A group of one is the category itself: OK hides or shows it here.
                final String key = kind + ":" + in.get(0).id;
                final String count = String.format(Locale.US, "%,d", titles);
                r[0] = setting(body, in.get(0).name, state + count, () -> {
                    boolean now = !isHidden(key);
                    setHidden(java.util.Collections.singletonList(key), now);
                    value(r[0], (now ? "Hidden   \u00B7   " : "") + count);
                });
            } else {
                r[0] = setting(body, e.getKey(), state + in.size() + " categories  \u203A", () -> go(() -> hideWithin(kind, e.getKey(), in)));
            }
            if (first) {
                r[0].setTag("first");
                first = false;
            }
        }
    }

    /** Third step: one group. Its first row hides or shows the whole group; the rest are its categories. */
    private void hideWithin(final int kind, final String group, final List<Xtream.Cat> in) {
        LinearLayout col = page(group, "OK hides or shows   \u00B7   Back: return");
        LinearLayout body = scrolling(col, 14);
        final List<String> keys = new ArrayList<>();
        for (Xtream.Cat c : in) keys.add(kind + ":" + c.id);
        int off = 0;
        for (String k : keys) if (isHidden(k)) off++;
        final boolean allOff = off == keys.size();
        LinearLayout whole = setting(body, allOff ? "Show the whole group" : "Hide the whole group", in.size() + " categories", () -> {
            setHidden(keys, !allOff);
            rebuildKeepingFocus();
        });
        whole.setTag("first");
        for (final Xtream.Cat c : in) {
            final String key = kind + ":" + c.id;
            final String count = String.format(Locale.US, "%,d", c.count);
            final LinearLayout[] r = new LinearLayout[1];
            r[0] = setting(body, c.name, (isHidden(key) ? "Hidden   \u00B7   " : "") + count, () -> {
                boolean now = !isHidden(key);
                setHidden(java.util.Collections.singletonList(key), now);
                value(r[0], (now ? "Hidden   \u00B7   " : "") + count);
            });
        }
    }

    // ---- moving the setup between the TVs of one home ---------------------------------------------------

    /** The receiving side: a code to enter on the other TV, and the wait for it. */
    private void receiveSetup() {
        // The code names this TV's address too, so the other TV talks to this one and no other.
        final String code = Transfer.withHost(Transfer.newCode(), LocalAdb.wifiAddress(this));
        LinearLayout col = page("Receive a setup", "Back cancels");
        TextView say = text("On the TV that already has everything: open Stage, select the profile picture, choose "
                + "\u201CSend this setup to another TV\u201D and enter this code. Both TVs must be on the same Wi-Fi.", 15, 0xD9FFFFFF);
        say.setLineSpacing(0f, 1.3f);
        say.setPadding(0, px(16), px(260), px(10));
        col.addView(say);
        TextView big = text(code == null ? "" : Transfer.shown(code), 58, 0xFFFFFFFF);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        big.setLetterSpacing(0.06f);
        big.setPadding(0, px(10), 0, px(10));
        col.addView(big);
        final TextView state = text("Waiting for the other TV\u2026", 14, 0xB8FFFFFF);
        state.setPadding(0, 0, 0, px(18));
        col.addView(state);
        TextView what = text("It will replace this TV's IPTV account, language choices, watchlist, marks, favourites and home screen settings "
                + "with the other TV's. Lists of channels and titles are then fetched here (about a minute and a half).", 12, 0x99FFFFFF);
        what.setLineSpacing(0f, 1.25f);
        what.setPadding(0, 0, px(300), px(18));
        col.addView(what);
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        TextView cancel = button("Cancel", this::onBackPressed);
        cancel.setTag("first");
        acts.addView(cancel);
        col.addView(acts);
        if (code == null) {
            state.setText("This TV is not on Wi-Fi. Connect it to the same Wi-Fi as the other TV, then open this screen again.");
            return;
        }
        boolean listening = Transfer.waitFor(code, false, setup -> {
            try {
                final String got = Transfer.apply(this, setup);
                main.post(() -> received(got));
                return true;
            } catch (Exception e) {
                Log.w(TAG, "a setup arrived but could not be used: " + e.getClass().getSimpleName());
                return false;
            }
        }, timedOut -> main.post(() -> {
            // Twenty tries came and none had the code, or ten minutes passed: this code is done with. The screen
            // closes (a dead code left showing would only be typed in vain); opening it again makes a new code.
            if (col.isAttachedToWindow()) onBackPressed();
            notice(gaveUpNotice(timedOut));
        }));
        if (!listening) state.setText("This TV could not start waiting. Close and open this screen again.");
        receiving = listening;
        // The wait can take minutes: the screensaver must not start meanwhile, as leaving the screen stops the
        // wait (onStop) and the code shown would change on waking.
        if (listening) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** What the Receive screen says as it closes by itself: why the wait ended. */
    static String gaveUpNotice(boolean timedOut) {
        return timedOut ? "Stopped waiting after ten minutes. Open Receive again when the other TV is ready."
                : "Too many tries with a wrong code. Open Receive again for a new code.";
    }

    /** The Receive screen's wait is over: the screensaver may come again. */
    private void stopReceiving() {
        Transfer.stopWaiting();
        receiving = false;
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** A setup has arrived and is in place: start again from the top with it. */
    private void received(String what) {
        IptvStore.forgetPictures();
        metaNear.evictAll();
        for (int k = 0; k < 3; k++) fQuality[k] = fRating[k] = fYears[k] = leftCat[k] = 0;
        java.util.Arrays.fill(leftPos, -1);
        stack.clear();
        current = null;
        tab = HOME;
        go(Xtream.signedIn(this) ? this::tabs : this::signIn);
        notice("Received " + what + ". Fetching your lists\u2026");
        if (Xtream.signedIn(this)) Xtream.refresh(this, false, null);
        MainActivity home = MainActivity.instance == null ? null : MainActivity.instance.get();
        if (home != null) home.recreate();                             // the home screen takes up its new settings
    }

    /** The sending side: the other TV's code, then the handing over. */
    private void sendSetup() {
        final LinearLayout col = page("Send this setup", "");
        TextView say = text("On the other TV open Stage. If it has no account yet, choose \u201CReceive from another TV\u201D on its sign-in "
                + "screen; otherwise select its profile picture and choose \u201CReceive a setup from another TV\u201D. Then enter the code it shows.", 15, 0xD9FFFFFF);
        say.setLineSpacing(0f, 1.3f);
        say.setPadding(0, px(16), px(260), px(16));
        col.addView(say);
        final EditText code = field("The 11 digits shown on the other TV", InputType.TYPE_CLASS_NUMBER);
        code.setTag("first");
        // Type on phone beside it, as the search box has: the digits typed on a phone land in the box.
        col.addView(phoneRow(code, px(420), "Send this setup", "The code on the other TV"));
        final TextView state = text(Xtream.connections(this) == 1 ? "Note: this IPTV account plays on one TV at a time." : "", 13, 0xB8FFFFFF);
        LinearLayout acts = new LinearLayout(this);
        acts.setClipChildren(false);
        acts.setPadding(0, px(14), 0, px(14));
        final boolean[] thenLeave = {false};
        final Runnable hand = () -> {
            final String digits = code.getText().toString().replaceAll("\\D", "");
            if (digits.length() != 11) {
                state.setTextColor(0xFFFFB4A8);
                state.setText("The code is eleven digits.");
                return;
            }
            state.setTextColor(0xD9FFFFFF);
            state.setText("Looking for the other TV\u2026");
            Ui.work(() -> {
                String wrong;
                try {
                    wrong = Transfer.send(this, digits, Transfer.pack(this, false));
                } catch (Exception e) {
                    wrong = "Could not prepare the setup on this TV.";
                }
                final String said = wrong;
                main.post(() -> {
                    state.setTextColor(said == null ? 0xFF8FD16A : 0xFFFFB4A8);
                    state.setText(said == null ? "Sent. The other TV has this setup now and is fetching its lists. Nothing was removed here." : said);
                    if (said == null && thenLeave[0] && !col.isAttachedToWindow()) {
                        // The screen was left while it was sent: this TV stays signed in, and says so.
                        notice("Sent. This TV is still signed in");
                    } else if (said == null && thenLeave[0]) {
                        // Asked for by name: the account leaves this TV now that the other has it. Lists, marks and settings stay.
                        Xtream.signOut(this);
                        IptvStore.forgetPictures();
                        stack.clear();
                        current = null;
                        go(this::signIn);
                        notice("Sent, and this TV is signed out of Stage");
                    }
                });
            });
        };
        acts.addView(button("Send a copy", () -> {
            thenLeave[0] = false;
            hand.run();
        }));
        acts.addView(button("Send, then sign out here", () -> {
            thenLeave[0] = true;
            hand.run();
        }));
        col.addView(acts);
        col.addView(state);
        TextView what = text("What is sent: the IPTV account, your languages and hidden categories, and each profile's watchlist, marks, "
                + "favourites, followed people and home screen settings. It is locked with the code and goes straight to the other TV "
                + "over your Wi-Fi, to that TV alone; it replaces what that TV has. "
                + "This TV keeps everything unless you choose \u201CSend, then sign out here\u201D.", 12, 0x99FFFFFF);
        what.setLineSpacing(0f, 1.25f);
        what.setPadding(0, px(14), px(300), 0);
        col.addView(what);
    }

    private void confirmSignOut() {
        go(() -> {
            LinearLayout col = page("Sign out?", "");
            TextView say = text("This forgets the account and the saved lists on this TV. Your favourites and where you left each title are kept for when you sign in again.", 15, 0xD9FFFFFF);
            say.setLineSpacing(0f, 1.3f);
            say.setPadding(0, px(16), px(300), px(22));
            col.addView(say);
            LinearLayout acts = new LinearLayout(this);
            acts.setClipChildren(false);
            TextView no = button("Cancel", this::onBackPressed);
            no.setTag("first");
            acts.addView(no);
            acts.addView(button("Sign out", () -> {
                Xtream.signOut(this);
                IptvStore.forgetPictures();
                stack.clear();
                current = null;
                go(this::signIn);
            }));
            col.addView(acts);
        });
    }

    // ---- a film's or a series' own page ----------------------------------------------------------------

    /** What Watch Next knows about the title being shown, once found: its list item and its details. */
    private String[] match;
    private Charts.Info matchInfo;
    private String matchFor = "";
    private boolean matchTried;
    private String[] provider;
    private List<Xtream.Episode> episodes;
    private String episodesFor = "";
    private long episodesAt;
    /** The last ask for the episodes failed (no network, provider down): not the same as a series with none. */
    private boolean episodesFailed;
    private int season = -1;

    /** Set while a title's own page is showing: they fill in what has been looked up, in place. Null on other screens. */
    private Runnable titleFill, titleEpisodes;

    /**
     * A film's or a series' own page. It is built once, with a place kept for everything that is still being
     * looked up; scores, cast and episodes then appear in their places, so nothing on the page jumps.
     */
    private void title(final Xtream.Item x) {
        final boolean series = x.kind == Xtream.SERIES;
        if (!matchFor.equals(titleKey(x))) {
            matchFor = titleKey(x);
            match = null;
            matchInfo = null;
            provider = null;
            matchWide = "";
            lookUp(x);
        }
        // Asked again after ten minutes as well: a weekly series gains an episode while the app stays open for days.
        if (series && (!episodesFor.equals(x.key()) || android.os.SystemClock.uptimeMillis() - episodesAt > 600_000)) {
            episodesFor = x.key();
            episodesAt = android.os.SystemClock.uptimeMillis();
            episodes = null;
            episodesFailed = false;
            season = -1;
            Ui.work(() -> {
                List<Xtream.Episode> got = new ArrayList<>();
                boolean failed = false;
                try {
                    got = Xtream.episodes(this, x.id);
                } catch (Exception e) {
                    Log.w(TAG, "episodes failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
                    failed = true;
                }
                final List<Xtream.Episode> list = got;
                final boolean tryAgain = failed;
                main.post(() -> {
                    if (!episodesFor.equals(x.key())) return;
                    if (tryAgain) {
                        episodesFor = "";                       // asked again on the next visit, or on Play
                        notice("Could not load the episodes. Press Play to try again.");
                    }
                    episodes = list;
                    episodesFailed = tryAgain;
                    if (titleFill != null && matchFor.equals(titleKey(x))) titleFill.run();
                    if (titleEpisodes != null && matchFor.equals(titleKey(x))) titleEpisodes.run();
                });
            });
        }
        // As on an Apple TV: the title's own picture fills the screen, its words sit at the lower left with one
        // wide Play and a few round buttons, and the rest of the page (episodes, cast, about) scrolls up over it.
        // The picture and its shades stand still while the page's words slide in (arrive() leaves the stage alone).
        final FrameLayout stage = new FrameLayout(this);
        stage.setTag("stage");
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        final Art poster = new Art(this), wide = new Art(this);
        for (Art v : new Art[]{poster, wide}) {
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setAlpha(0f);
            stage.addView(v, new FrameLayout.LayoutParams(-1, -1));
        }
        poster.shown = () -> poster.post(() -> {
            poster.animate().cancel();
            poster.setAlpha(wide.getDrawable() == null ? 0.45f : 0f);
        });
        wide.shown = () -> {
            wide.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
            poster.animate().alpha(0f).setDuration(Ui.REVEAL_MS).start();
        };
        IptvStore.picture(x.icon, poster, px(200), x.key(), art(x));
        wide.cropFromTop(0.2f);                       // heads stay in: the cut comes mostly from the bottom
        titleWide = wide;
        String known = !matchWide.isEmpty() ? matchWide : Xtream.WIDE.get(x.key());
        if (known != null && !known.isEmpty()) IptvStore.picture(known, wide, getResources().getDisplayMetrics().widthPixels);
        View fromLeft = new View(this);
        fromLeft.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xF2060609, 0xB3060609, 0x00060609}));
        stage.addView(fromLeft, new FrameLayout.LayoutParams(px(680), -1));
        View fromBottom = new View(this);
        fromBottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xFF060609, 0x99060609, 0x00060609}));
        stage.addView(fromBottom, new FrameLayout.LayoutParams(-1, px(320), Gravity.BOTTOM));
        final View dim = new View(this);
        dim.setBackgroundColor(0xEB08080B);
        dim.setAlpha(0f);
        stage.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(px(64), 0, px(64), 0);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        final LinearLayout body = scrolling(col, 0);
        final ScrollView pageScroll = (ScrollView) body.getParent();
        // Scrolling down darkens the picture, so the rows below read as a page of their own.
        pageScroll.setOnScrollChangeListener((v, sx, sy, ox, oy) -> dim.setAlpha(Math.min(1f, sy / (float) px(300))));

        final LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.BOTTOM);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        body.addView(hero, new LinearLayout.LayoutParams(-1, px(404)));
        final LinearLayout info = hero;
        TextView name = text(x.clean, 34, 0xFFFFFFFF);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setShadowLayer(12f, 0f, 2f, 0x80000000);
        hero.addView(name, new LinearLayout.LayoutParams(px(600), -2));
        // Line one: what it is and its genres, with the age rating in a small box. Kept in place while it fills in.
        LinearLayout line1 = new LinearLayout(this);
        line1.setGravity(Gravity.CENTER_VERTICAL);
        line1.setPadding(0, px(8), 0, 0);
        final TextView meta = text(series ? "Series" : "Film", 13, 0xD9FFFFFF);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        line1.addView(meta);
        final LinearLayout ageBox = new LinearLayout(this);
        line1.addView(ageBox);
        hero.addView(line1, new LinearLayout.LayoutParams(px(600), -2));
        final TextView about = text(" ", 14, 0xC7FFFFFF);
        about.setLineSpacing(0f, 1.25f);
        about.setLines(3);
        about.setEllipsize(TextUtils.TruncateAt.END);
        about.setPadding(0, px(10), 0, 0);
        hero.addView(about, new LinearLayout.LayoutParams(px(560), -2));
        // Line two: year and length, the two scores in their colours, then this copy's quality and language as badges.
        LinearLayout line2 = new LinearLayout(this);
        line2.setGravity(Gravity.CENTER_VERTICAL);
        line2.setPadding(0, px(10), 0, 0);
        final TextView facts = text(x.year.isEmpty() ? " " : x.year, 13, 0xD9FFFFFF);
        facts.setSingleLine(true);
        line2.addView(facts);
        final TextView sc = text(" ", 13, 0xD9FFFFFF);
        sc.setSingleLine(true);
        sc.setPadding(px(14), 0, 0, 0);
        line2.addView(sc);
        // Picture and sound: what this title last played with, else what the provider's file says, else its name.
        final TextView picTag = Kit.badge(this, x.q > 0 ? QUALITY[x.q] : "Cinema copy");
        picTag.setVisibility(x.q != 0 ? View.VISIBLE : View.GONE);
        line2.addView(picTag);
        final TextView sndTag = Kit.badge(this, " ");
        sndTag.setVisibility(View.GONE);
        line2.addView(sndTag);
        final Runnable avTags = () -> {
            String[] av = null;
            String played = Profiles.prefs(this).getString("iptv_av_" + x.key(), "");
            if (played.contains("\t")) av = played.split("\t", -1);
            if (av == null) av = Xtream.AV.get(x.key());
            if (av == null) {
                String n = x.name.toLowerCase(Locale.ROOT);
                String s2 = n.contains("atmos") ? "Dolby Atmos" : n.matches(".*\\b(ddp|dd\\+|eac3)\\s?5\\.?1.*") ? "Dolby 5.1"
                        : n.matches(".*\\b7\\.1\\b.*") ? "7.1" : n.matches(".*\\b5\\.1\\b.*") ? "5.1" : "";
                av = new String[]{"", s2};
            }
            if (!av[0].isEmpty() && x.q >= 0) {
                picTag.setText(av[0]);
                picTag.setVisibility(View.VISIBLE);
            }
            if (av.length > 1 && !av[1].isEmpty()) {
                sndTag.setText(av[1]);
                sndTag.setVisibility(View.VISIBLE);
            }
        };
        avTags.run();
        avRefresh = avTags;
        final TextView langTag = x.lang.isEmpty() ? null : Kit.badge(this, capitalised(java.util.Collections.singletonList(x.lang)));
        if (langTag != null) line2.addView(langTag);
        sc.setEllipsize(TextUtils.TruncateAt.END);
        hero.addView(line2, new LinearLayout.LayoutParams(px(640), -2));
        // The line is 640 dp wide at most: measured once the words are in, the language badge is dropped when it does
        // not fit, then the sound badge, and the scores are cut with an ellipsis to what is left.
        final int[] fitFor = {-1};
        final Runnable fit = () -> {
            boolean sound = sndTag.getText().toString().trim().length() > 0;
            int gap = px(10), avail = px(640);
            int used = Math.round(facts.getPaint().measureText(facts.getText().toString())) + px(14);   // the scores' own padding
            boolean pic = picTag.getVisibility() != View.GONE;
            int picW = 0, sndW = 0, langW = 0;
            if (pic) picW = Math.round(picTag.getPaint().measureText(picTag.getText().toString())) + px(10) + gap;
            if (sound) sndW = Math.round(sndTag.getPaint().measureText(sndTag.getText().toString())) + px(10) + gap;
            if (langTag != null) langW = Math.round(langTag.getPaint().measureText(langTag.getText().toString())) + px(10) + gap;
            int scW = Math.round(sc.getPaint().measureText(sc.getText().toString()));
            boolean showLang = langTag != null, showSound = sound;
            if (used + scW + picW + sndW + langW > avail && showLang) showLang = false;
            if (used + scW + picW + sndW + (showLang ? langW : 0) > avail && showSound) showSound = false;
            int room = Math.max(px(100), avail - used - picW - (showSound ? sndW : 0) - (showLang ? langW : 0));
            // Set every time (the sound tag is shown again by avTags when the provider's details arrive); a view
            // already in that state asks for no layout.
            if (langTag != null && langTag.getVisibility() != (showLang ? View.VISIBLE : View.GONE)) langTag.setVisibility(showLang ? View.VISIBLE : View.GONE);
            if (sound && sndTag.getVisibility() != (showSound ? View.VISIBLE : View.GONE)) sndTag.setVisibility(showSound ? View.VISIBLE : View.GONE);
            if (fitFor[0] != room) {
                fitFor[0] = room;
                sc.setMaxWidth(room);
            }
        };
        line2.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(fit));
        line2.post(fit);

        // One wide Play, then round buttons; the selected round button's name shows under the row.
        final LinearLayout acts = new LinearLayout(this);
        acts.setGravity(Gravity.CENTER_VERTICAL);
        acts.setClipChildren(false);
        acts.setClipToPadding(false);
        acts.setPadding(0, px(20), 0, 0);
        hero.addView(acts);
        final TextView hint = text(" ", 12, 0x99FFFFFF);
        hint.setSingleLine(true);
        hint.setPadding(px(2), px(10), 0, 0);
        hero.addView(hint, new LinearLayout.LayoutParams(px(400), -2));
        final IptvStore.Seen left = series ? null : IptvStore.seen(this, x.key());
        final boolean resume = left != null && !left.finished() && left.pos > 30_000;
        final LinearLayout play = playButton(resume ? shortLeft(left.dur - left.pos) + " left" : "Play", resume ? left.pos / (float) left.dur : 0f, () -> {
            if (!series) {
                playFilm(x, false);
                return;
            }
            Xtream.Episode e = nextEpisode();
            if (e != null) playEpisode(x, e);
            else if (episodesFailed) rebuild();                // asks for the episodes again (episodesFor was cleared)
            else notice(episodes == null ? "The episodes are still loading" : "Your provider lists no episodes for this series");
        });
        play.setTag("first");
        acts.addView(play);
        acts.setGravity(Gravity.TOP);
        hint.setVisibility(View.GONE);                 // every round button now carries its own name
        acts.addView(captioned(roundButton(Glyph.TRAILER, "Trailer", null,
                () -> trailer(x.clean + " " + (match != null && !match[1].isEmpty() ? match[1] : x.year)))));
        // Each button's name says what OK will do now ("Add to favourites", "Unlike"), as on Encore's pages; its
        // mark fills in or turns into a tick when it is on. A press changes them in place: the selector stays.
        final FrameLayout[] fav = new FrameLayout[1];
        final Runnable favLabel = () -> {
            boolean on = IptvStore.favourite(this, x.key());
            setRound(fav[0], on ? Glyph.STAR_FULL : Glyph.STAR, IptvStore.favouriteLabel(on), null);
        };
        fav[0] = roundButton(Glyph.STAR, "", null, () -> {
                    notice(IptvStore.favouriteNotice(IptvStore.toggleFavourite(this, x.key())));
                    favLabel.run();
                });
        favLabel.run();
        acts.addView(captioned(fav[0]));
        final SharedPreferences p = Profiles.prefs(this);
        // Already marked by the viewer: known on the stick at once, before (or without) the catalogue's answer.
        final String[] ownMark = markedEntry(x);
        final FrameLayout[] saved = new FrameLayout[1], seenB = new FrameLayout[1], likeB = new FrameLayout[1], dislikeB = new FrameLayout[1];
        final Runnable relabel = () -> {
            String[] m = match != null ? match : ownMark;
            int flags = m == null ? 0 : Library.flags(p, m[3]);
            boolean on = (flags & Library.WATCHLIST) != 0, done = (flags & Library.WATCHED) != 0;
            boolean liked = (flags & Library.LIKED) != 0, disliked = (flags & Library.DISLIKED) != 0;
            setRound(saved[0], on ? Glyph.CHECK : Glyph.PLUS, Today.markLabel(Library.WATCHLIST, on), null);
            setRound(likeB[0], liked ? Glyph.HEART_FULL : Glyph.HEART, Today.markLabel(Library.LIKED, liked), null);
            setRound(dislikeB[0], disliked ? Glyph.DONE : Glyph.CROSS, Today.markLabel(Library.DISLIKED, disliked), null);
            setRound(seenB[0], done ? Glyph.DONE : Glyph.EYE, Today.markLabel(Library.WATCHED, done), null);
        };
        // The watchlist and the marks are the home screen's own (Watch Next): they work once the title is found there.
        // Marking it watched (a like or a dislike does too) takes it out of Continue Watching only when asked for.
        final java.util.function.IntConsumer markIt = flag -> {
            final String[] m = match != null ? match : ownMark;
            if (m == null) {
                notice(matchTried ? "This title was not found in Encore's catalogue" : "Still looking this title up");
                return;
            }
            final Charts.Info details = match != null ? matchInfo : null;
            int before = Library.flags(p, m[3]);
            Library.toggle(p, m, details == null ? "" : details.genreCodes, flag, peopleOf(details), details == null ? 0 : details.minutes);
            int after = Library.flags(p, m[3]);
            boolean gone = flag == Library.WATCHED && (after & Library.WATCHED) != 0 && IptvStore.forgetTitle(this, x.key());
            notice(IptvStore.markNotice(flag, before, after, gone));
            afterMark(p);
            relabel.run();
        };
        saved[0] = roundButton(Glyph.PLUS, "", null, () -> markIt.accept(Library.WATCHLIST));
        likeB[0] = roundButton(Glyph.HEART, "", null, () -> markIt.accept(Library.LIKED));
        dislikeB[0] = roundButton(Glyph.CROSS, "", null, () -> markIt.accept(Library.DISLIKED));
        // Marking a title watched also takes it out of Continue Watching, even when Watch Next does not know it.
        seenB[0] = roundButton(Glyph.EYE, "", null, () -> {
            if (match != null || ownMark != null) markIt.accept(Library.WATCHED);
            else if (IptvStore.forgetTitle(this, x.key())) notice(x.title() + " removed from Continue Watching");
            else markIt.accept(Library.WATCHED);        // says why it cannot be marked yet
        });
        relabel.run();
        acts.addView(captioned(saved[0]));
        acts.addView(captioned(likeB[0]));
        acts.addView(captioned(dislikeB[0]));
        acts.addView(captioned(seenB[0]));
        // Other versions of the same title (languages, qualities): one button chooses among them.
        final List<Xtream.Item> every = db.versions(x, Xtream.rank(this)), versions = new ArrayList<>();
        {
            // Copies with the same language and quality cannot be told apart: each kind is offered once.
            List<String> labels = new ArrayList<>();
            int here = -1;
            for (int i = 0; i < every.size(); i++) {
                labels.add(versionLabel(every.get(i)));
                if (every.get(i).key().equals(x.key())) here = i;
            }
            for (int i : IptvStore.once(labels, here)) versions.add(every.get(i));
        }
        final Runnable chooseVersion = () -> {
            String[] names = new String[versions.size()];
            int at = 0;
            for (int i = 0; i < names.length; i++) {
                names[i] = versionLabel(versions.get(i));
                if (versions.get(i).key().equals(x.key())) at = i;
            }
            menu("Version", names, at, c -> {
                final Xtream.Item v = versions.get(c);
                if (v.key().equals(x.key())) return;
                current = () -> title(v);                      // the same page, for the other version
                rebuild();
                View again = root.findViewWithTag("first");
                if (again != null) again.requestFocus();
            });
        };
        if (versions.size() > 1) openVersion = chooseVersion;
        // Everything else, in one short menu: start over, another version, like or dislike.
        // Other copies (languages, qualities): a button of its own, named after the copy that is open.
        if (versions.size() > 1) acts.addView(captioned(roundButton(Glyph.STACK, versionCaption(x), null, chooseVersion)));
        // A series part-watched has one too: its episode in progress from the beginning.
        final boolean seriesGoing = series && partWatched(IptvStore.seenAll(this).values(), x.key());
        if (resume || seriesGoing) acts.addView(captioned(roundButton(Glyph.DOTS, "More", null, () -> {
            final List<String> names = new ArrayList<>();
            final List<Runnable> does = new ArrayList<>();
            if (resume) {
                names.add("Start over");
                does.add(() -> playFilm(x, true));
            } else {
                names.add("Start this episode over");
                does.add(() -> {
                    Xtream.Episode e = nextEpisode();
                    if (e != null) playEpisode(x, episodes, e, true);
                    else notice(episodes == null ? "The episodes are still loading" : "Your provider lists no episodes for this series");
                });
            }
            menu("More", names.toArray(new String[0]), -1, c -> does.get(c).run());
        })));

        // Below the picture: the episodes of a series, the people in it, and what it is about.
        final LinearLayout below = new LinearLayout(this);
        below.setOrientation(LinearLayout.VERTICAL);
        below.setClipChildren(false);
        below.setClipToPadding(false);
        body.addView(below);
        final LinearLayout peopleBlock = new LinearLayout(this), watchBlock = new LinearLayout(this), aboutBlock = new LinearLayout(this);
        // Part of and Connections (asked of Wikidata after the details) come after About; last on the page, More Like
        // This. Each waits for the one above it, so nothing that fills in late ever moves what is already there.
        final LinearLayout setsBlock = new LinearLayout(this);
        final LinearLayout likeBlock = new LinearLayout(this);
        for (LinearLayout blk : new LinearLayout[]{peopleBlock, watchBlock, aboutBlock, setsBlock, likeBlock}) {
            blk.setOrientation(LinearLayout.VERTICAL);
            blk.setClipChildren(false);
            blk.setClipToPadding(false);
            blk.setVisibility(View.GONE);
            body.addView(blk);
        }

        final boolean[] built = {false};
        final boolean cameBack = backing;
        final boolean likeOn = Extras.on(Profiles.prefs(this), "x_similar") && !Charts.kid && !Profiles.kid(this);
        final boolean[] likeAsked = {!likeOn};
        final boolean[] setsDone = {false};
        // Asked once the rows above it are in (the lookup's, Part of and Connections, and a series' episodes): read
        // from the stick only.
        final Runnable likeRow = () -> {
            if (likeAsked[0] || !built[0] || !setsDone[0] || (series && (episodes == null || !episodesFor.equals(x.key())))) return;
            likeAsked[0] = true;
            final int pageGen = gen;
            final Charts.Info details = matchInfo;
            final String genres = details != null && !details.genres.isEmpty() ? details.genres : provider != null ? provider[3] : "";
            final String langs = Xtream.languageFilter(this), rank = Xtream.rank(this);
            final List<String> hiddenCats = hidden(x.kind);
            Ui.work(() -> {
                List<Xtream.Item> got;
                try {
                    got = likeThis(x, genres, langs, rank, hiddenCats, 16);
                } catch (Exception e) {
                    Log.w(TAG, "more like this failed: " + e.getClass().getSimpleName());
                    got = new ArrayList<>();
                }
                final List<Xtream.Item> similar = got;
                main.post(() -> {
                    // With none of its own, the row still comes for its "More in Encore" card (Encore has the whole catalogue).
                    if (pageGen != gen) return;
                    showLike(likeBlock, aboutBlock.getVisibility() == View.VISIBLE || setsBlock.getVisibility() == View.VISIBLE, x, similar, cameBack);
                });
            });
        };

        final Runnable fillTop = () -> {
            final String[] m = match;
            final Charts.Info details = matchInfo;
            String genres = details != null && !details.genres.isEmpty() ? details.genres : provider != null ? provider[3] : "";
            String[] gl = genres.split("\\s*,\\s*");                       // three at most: the line stays on one line
            if (gl.length > 3) genres = gl[0] + ", " + gl[1] + ", " + gl[2];
            // A series says how many seasons it has as soon as its episodes are in: "Series · 9 Seasons · Comedy".
            int nSeasons = 0;
            if (series && episodes != null && episodes.size() > 0 && episodesFor.equals(x.key())) {
                List<Integer> had = new ArrayList<>();
                for (Xtream.Episode e : episodes) if (e.season != 0 && !had.contains(e.season)) had.add(e.season);   // Specials are not a season
                nSeasons = had.size();
            }
            meta.setText((series ? "Series" : "Film") + (nSeasons > 0 ? "   ·   " + nSeasons + (nSeasons == 1 ? " Season" : " Seasons") : "")
                    + (genres.isEmpty() ? "" : "   ·   " + genres));
            if (details != null && !details.age.isEmpty() && ageBox.getChildCount() == 0) ageBox.addView(Kit.badge(this, details.age));
            List<String> f = new ArrayList<>();
            String year = released(m, x);
            if (!year.isEmpty()) f.add(year);
            if (details != null && details.minutes > 0) f.add(details.minutes + " min");
            facts.setText(f.isEmpty() ? " " : TextUtils.join("   ·   ", f));
            CharSequence scores = m == null ? "" : scoreWords(m.length > 5 ? m[5] : "", m[2], 2, "    ");
            if (scores.length() == 0 && x.rating > 0) scores = "Rated " + String.format(Locale.US, "%.1f", x.rating);
            sc.setText(scores.length() == 0 ? " " : scores);
            final String plot = details != null && !details.about.isEmpty() ? details.about : provider != null && !provider[0].isEmpty() ? provider[0] : "";
            boolean waiting = plot.isEmpty() && m == null && !matchTried;
            about.setText(waiting ? "Looking up scores, cast and the story…" : plot.isEmpty() ? " " : plot);
            about.setTextColor(waiting ? 0x80FFFFFF : 0xC7FFFFFF);
            relabel.run();
            if (built[0] || (m == null && !matchTried)) return;
            built[0] = true;
            // Cast and crew as round faces with their initials (the catalogue gives no photos); each opens the person's page.
            // Not on a child's profile, nor with Follow people off: as on Encore's pages.
            if (details != null && !details.people.isEmpty() && peopleOn()) {
                TextView h = rowHeading("Cast & Crew");
                peopleBlock.addView(h);
                HorizontalScrollView hs = sideways();
                LinearLayout faces = new LinearLayout(this);
                faces.setClipChildren(false);
                faces.setClipToPadding(false);
                faces.setPadding(0, px(6), px(20), px(10));
                hs.addView(faces);
                int n = 0;
                // One circle per person: someone who directs and acts is shown once, as the director.
                List<String> shown = new ArrayList<>();
                for (final String[] who : details.people) {
                    String id = who.length > 2 && who[2] != null && !who[2].isEmpty() ? who[2] : who[0];
                    if (shown.contains(id)) continue;
                    shown.add(id);
                    if (n++ >= 12) break;
                    faces.addView(personCircle(who[0], "Director".equals(who[1]) ? "Director" : "", () -> startActivity(MainActivity.personIntent(this, who))));
                }
                peopleBlock.addView(hs);
                head(h, hs);
                peopleBlock.setVisibility(View.VISIBLE);
                // One id per circle, in the circles' own order (a person shown once has one circle).
                final List<String> ids = new ArrayList<>();
                List<String> seenIds = new ArrayList<>();
                for (String[] who : details.people) {
                    String id = who.length > 2 && who[2] != null && !who[2].isEmpty() ? who[2] : who[0];
                    if (seenIds.contains(id)) continue;
                    seenIds.add(id);
                    if (ids.size() >= faces.getChildCount()) break;
                    ids.add(who.length > 2 ? who[2] : "");
                }
                final int pageGen = gen;
                Ui.work(() -> {
                    final java.util.Map<String, String> got = Charts.portraits(Profiles.prefs(this), ids);
                    main.post(() -> {
                        if (pageGen != gen) return;
                        for (int k = 0; k < faces.getChildCount() && k < ids.size(); k++) {
                            String u = got.get(ids.get(k));
                            Object ph = faces.getChildAt(k).getTag(R.id.icon);
                            if (u != null && !u.isEmpty() && ph instanceof Art) IptvStore.picture(u, (Art) ph, px(80));
                        }
                    });
                });
            }
            if (details != null && m != null) whereToWatch(watchBlock, m, details);
            // Part of and Connections: asked now (once a visit), drawn under About when they come; then More Like This.
            if (details != null && m != null && !details.imdbId.isEmpty()) setsAndConnections(setsBlock, m, details, () -> {
                setsDone[0] = true;
                likeRow.run();
            });
            else setsDone[0] = true;
            // About: the whole story (the picture's lines cut it short) and the plain facts beside it.
            if (!plot.isEmpty() || details != null) {
                TextView h = rowHeading("About");
                aboutBlock.addView(h);
                LinearLayout cards = new LinearLayout(this);
                cards.setClipChildren(false);
                cards.setPadding(0, px(6), 0, px(40));
                final LinearLayout story = new LinearLayout(this);
                story.setOrientation(LinearLayout.VERTICAL);
                story.setPadding(px(18), px(14), px(18), px(16));
                story.setFocusable(true);
                story.setBackground(idle(story, 16));
                TextView sn = text(x.clean, 15, 0xFFFFFFFF);
                sn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                sn.setSingleLine(true);
                sn.setEllipsize(TextUtils.TruncateAt.END);
                story.addView(sn);
                TextView st = text(plot.isEmpty() ? "No story was found for this title." : plot, 13, 0xC7FFFFFF);
                st.setLineSpacing(0f, 1.25f);
                st.setMaxLines(6);
                st.setEllipsize(TextUtils.TruncateAt.END);
                st.setPadding(0, px(6), 0, 0);
                story.addView(st);
                story.setOnFocusChangeListener((v, f2) -> story.setBackground(f2 ? lit(story, 16, Ui.FOCUS) : idle(story, 16)));
                LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(px(520), -2);
                stl.setMarginEnd(px(14));
                cards.addView(story, stl);
                List<String> plain = new ArrayList<>();
                if (details != null && !details.age.isEmpty()) plain.add("Rated " + details.age);
                if (details != null && details.minutes > 0) plain.add(details.minutes + " minutes");
                String yr = released(m, x);
                if (!yr.isEmpty()) plain.add("Released " + yr);
                if (!x.lang.isEmpty()) plain.add(capitalised(java.util.Collections.singletonList(x.lang)));
                if (details != null) for (String[] who : details.people) if ("Director".equals(who[1])) {
                    plain.add("Directed by " + who[0]);
                    break;
                }
                if (!plain.isEmpty()) {
                    final LinearLayout factsCard = new LinearLayout(this);
                    factsCard.setOrientation(LinearLayout.VERTICAL);
                    factsCard.setPadding(px(18), px(14), px(18), px(16));
                    factsCard.setFocusable(true);
                    factsCard.setBackground(idle(factsCard, 16));
                    for (String line : plain) {
                        TextView t = text(line, 13, 0xD9FFFFFF);
                        t.setPadding(0, px(2), 0, px(2));
                        factsCard.addView(t);
                    }
                    factsCard.setOnFocusChangeListener((v, f2) -> factsCard.setBackground(f2 ? lit(factsCard, 16, Ui.FOCUS) : idle(factsCard, 16)));
                    cards.addView(factsCard, new LinearLayout.LayoutParams(px(240), -2));
                }
                aboutBlock.addView(cards);
                head(h, cards);
                aboutBlock.setVisibility(View.VISIBLE);
            }
        };
        titleFill = () -> {
            fillTop.run();
            likeRow.run();
        };
        titleFill.run();
        if (!series) return;

        // A series: its seasons, then the chosen season's episodes as wide pictures with their words under them.
        final RecyclerView[] list = new RecyclerView[1];
        seriesName = x.clean;
        titleEpisodes = () -> {
            below.removeAllViews();
            String w2 = Xtream.WIDE.get(x.key());
            if (w2 != null && titleWide == wide && wide.getTag(R.id.icon) == null) IptvStore.picture(w2, wide, getResources().getDisplayMetrics().widthPixels);
            if (episodes == null || episodes.isEmpty()) {
                TextView wait = text(episodes == null ? "Loading episodes…" : episodesFailed
                        ? "Couldn't reach your provider for the episodes. Press Play to try again."
                        : "Your provider lists no episodes for this series.", 14, 0xC7FFFFFF);
                wait.setPadding(0, px(26), 0, 0);
                below.addView(wait);
                return;
            }
            final java.util.Map<String, IptvStore.Seen> seen = IptvStore.seenAll(this);
            final List<Integer> seasons = new ArrayList<>();
            for (Xtream.Episode e : episodes) if (!seasons.contains(e.season)) seasons.add(e.season);
            final Xtream.Episode next = nextEpisode();
            if (season < 0 || !seasons.contains(season)) season = next != null ? next.season : seasons.get(0);
            // Play names the episode to watch next; told again after an episode is marked from its Menu.
            final Runnable playLabel = () -> {
                Xtream.Episode n = nextEpisode();
                if (n == null) return;
                IptvStore.Seen s = seen.get("e:" + n.id);
                boolean on = s != null && s.dur > 0 && !s.finished() && s.pos > 30_000;
                setPlay(play, (n.season == 0 ? "Special" : "S" + n.season) + " · E" + n.num + (on ? "   ·   " + shortLeft(s.dur - s.pos) + " left" : ""),
                        on ? s.pos / (float) s.dur : 0f);
            };
            playLabel.run();
            TextView h = rowHeading(seasonName(season));
            below.addView(h);
            View firstOfRow = null;
            LinearLayout pills = null;
            if (seasons.size() > 1) {
                HorizontalScrollView hs = sideways();
                pills = new LinearLayout(this);
                pills.setClipChildren(false);
                pills.setClipToPadding(false);
                pills.setPadding(0, px(4), px(20), px(10));
                hs.addView(pills);
                for (final int sn : seasons) {
                    TextView pill = button((sn == season ? "•  " : "") + seasonName(sn), () -> {
                        if (season == sn) return;
                        season = sn;
                        titleEpisodes.run();
                        View again = below.findViewWithTag("season" + sn);
                        if (again != null) again.requestFocus();
                    });
                    pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    pill.setPadding(px(16), px(7), px(16), px(7));
                    pill.setTag("season" + sn);
                    pills.addView(pill);
                }
                below.addView(hs);
            }
            final List<Xtream.Episode> mine = new ArrayList<>();
            for (Xtream.Episode e : episodes) if (e.season == season) mine.add(e);
            final RecyclerView row = new RecyclerView(this);
            row.setLayoutManager(new GlideList(RecyclerView.HORIZONTAL, 0f));
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setPadding(0, px(8), px(20), px(14));
            row.setItemAnimator(null);
            row.setHasFixedSize(true);
            row.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                @NonNull
                @Override
                public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                    return new RecyclerView.ViewHolder(Kit.episodeCard(IptvActivity.this)) {
                    };
                }

                @Override
                public void onBindViewHolder(@NonNull RecyclerView.ViewHolder hold, int position) {
                    final Xtream.Episode e = mine.get(position);
                    Kit.bindEpisode(IptvActivity.this, seriesName, hold.itemView, e, seen.get("e:" + e.id), x.icon, () -> playEpisode(x, e));
                    // Menu: play it, from the beginning, or mark it watched, as on Encore. A mark changes this card
                    // and Play's words in place; the selector stays on the card.
                    final RecyclerView.Adapter<?> self = this;
                    hold.itemView.setOnKeyListener((v, code, ev) -> {
                        if (code != KeyEvent.KEYCODE_MENU) return false;
                        if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) episodeMenu(x, e, seen.get("e:" + e.id), () -> {
                            seen.clear();
                            seen.putAll(IptvStore.seenAll(IptvActivity.this));
                            int at = hold.getBindingAdapterPosition();
                            if (at >= 0) self.notifyItemChanged(at);
                            playLabel.run();
                        });
                        return true;
                    });
                    tip(hold.itemView, () -> "Options");
                }

                @Override
                public int getItemCount() {
                    return mine.size();
                }
            });
            list[0] = row;
            below.addView(row, new LinearLayout.LayoutParams(-1, -2));
            head(h, below);
            // Open on the episode to watch next.
            int at = 0;
            for (int i = 0; i < mine.size(); i++) if (next != null && mine.get(i).id.equals(next.id)) at = i;
            if (at > 0) row.scrollToPosition(at);
            row.setAlpha(0.2f);
            row.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
        };
        titleEpisodes.run();
    }

    /** The title page and the More Like This card left from it ("page key>card key"), for Back to come back to. */
    private String likeLeft = "";

    /**
     * More Like This: the account's own films or series most like `x` (see IptvStore.likeness), its best version
     * of each, without the titles the viewer disliked or has watched (as Watch Next leaves them out). `genres` are
     * the page's own (the catalogue's or the provider's). Reads the stick only: off the main thread.
     */
    private List<Xtream.Item> likeThis(Xtream.Item x, String genres, String langs, String rank, List<String> hidden, int most) {
        String[] meta = db.meta(titleKey(x));
        String own = db.genreOf(x);
        String all = genres + "," + own + (genres.isEmpty() && meta != null && meta[3] != null ? "," + meta[3] : "");
        IptvStore.Like t = new IptvStore.Like(x, all, x.rating);
        List<IptvStore.Like> ranked = IptvStore.mostLike(t, db.likeCandidates(x, t.genres, t.base, langs, hidden), most * 2);
        SharedPreferences p = Profiles.prefs(this);
        List<String[]> mine = new ArrayList<>();
        for (org.json.JSONArray m : Library.raw(p)) {
            mine.add(new String[]{m.optString(0), m.optString(1), m.optString(2), m.optString(3), m.optString(4), m.optString(11)});
        }
        List<Xtream.Item> out = new ArrayList<>();
        for (IptvStore.Like c : ranked) {
            if (out.size() >= most) break;
            String[] h = mine.isEmpty() ? null : ownEntry(c.item, mine);
            int flags = h == null ? 0 : Library.flags(p, h[3]);
            if ((flags & Library.DISLIKED) != 0 || Library.hidden(p, flags)) continue;
            // The best version for this owner stands for the title, as on every other row.
            List<Xtream.Item> v = db.versions(c.item, rank);
            Xtream.Item best = v.isEmpty() ? c.item : v.get(0);
            best.versions = Math.max(1, v.size());
            out.add(best);
        }
        return out;
    }

    /**
     * Fills the title page's last row: posters as on Home, each opening its own page. Coming Back from one of
     * them, the selector returns to that poster, unless the viewer has moved it meanwhile.
     */
    private void showLike(LinearLayout block, boolean afterAbout, Xtream.Item x, List<Xtream.Item> similar, boolean cameBack) {
        TextView h = rowHeading("More Like This");
        if (afterAbout) h.setPadding(0, 0, 0, px(6));             // the About cards above already leave a gap
        block.addView(h);
        HorizontalScrollView hs = sideways();
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(0, px(6), px(20), px(40));
        hs.addView(row);
        final String page = titleKey(x) + ">";
        View back = null;
        for (final Xtream.Item y : similar) {
            Cell c = posterCell(px(118));
            bindPoster(c, y);
            c.itemView.setOnClickListener(v -> {
                likeLeft = page + y.key();
                activate(y, null);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(130), -2);
            lp.setMarginEnd(px(8));
            row.addView(c.itemView, lp);
            if (cameBack && likeLeft.equals(page + y.key())) back = c.itemView;
        }
        // Last, Encore's own More like page for this title: the same idea across every service.
        View enc = seeAll(() -> {
            likeLeft = page + "encore";
            moreInEncore(x);
        }, "More in Encore");
        row.addView(enc);
        if (cameBack && likeLeft.equals(page + "encore")) back = enc;
        block.addView(hs);
        head(h, hs);
        block.setVisibility(View.VISIBLE);
        View now = root.findFocus();
        if (back != null && (now == null || "first".equals(now.getTag()))) back.requestFocus();
    }

    /**
     * Opens Encore on its More like page for `x`, by the entry the lookup found, else found now by name and year.
     * Back from that page comes back here, on the same card (Today.backToIptv).
     */
    private void moreInEncore(final Xtream.Item x) {
        if (match != null && matchFor.equals(titleKey(x))) {
            startActivity(MainActivity.likeIntent(this, match));
            return;
        }
        notice("Finding " + x.clean + " in Encore\u2026");
        final int pageGen = gen;
        Ui.work(() -> {
            String[] found = null;
            try {
                found = catalogueEntry(x);
            } catch (Exception e) {
                Log.w(TAG, "encore lookup failed: " + e.getClass().getSimpleName());
            }
            final String[] t = found;
            main.post(() -> {
                if (pageGen != gen || !inFront) return;          // the viewer has moved on meanwhile
                if (t == null) notice("Encore does not know " + x.clean);
                else startActivity(MainActivity.likeIntent(this, t));
            });
        });
    }

    // ---- what Encore knows of a title: release month, where to watch, what it is part of -------------------

    /** "March 2024" when Encore's catalogue knows the month (as its own pages say it), else the year; "" if neither. */
    private static String released(String[] m, Xtream.Item x) {
        String year = m != null && !m[1].isEmpty() ? m[1] : x.year;
        return m == null ? year : Charts.released(m[3], year);
    }

    /** Cast and the people followed show only with Follow people on, and never on a child's profile (as in Encore). */
    private boolean peopleOn() {
        return Extras.on(Profiles.prefs(this), "x_people") && !Charts.kid && !Profiles.kid(this);
    }

    /** A child's profile, by either of the two ways it is known (this screen's, and Encore's when it set it). */
    private boolean kidNow() {
        return Charts.kid || Profiles.kid(this);
    }

    /**
     * The word that tells MainActivity a start is this app's own (its likeIntent carries it): another app cannot
     * open Encore's pages this way. Read from that intent, so it stays MainActivity's alone.
     */
    private String ownWord() {
        return MainActivity.likeIntent(this, new String[0]).getStringExtra("own_word");
    }

    /** A start of Encore (MainActivity) on one of its pages: `extra` names the page, with this app's own word. */
    private Intent encoreIntent(String extra, String[] payload) {
        return new Intent(this, MainActivity.class).putExtra(extra, payload).putExtra("own_word", ownWord())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /**
     * Opens Encore on the title page of `item` (Watch Next's entry {title, year, tomato, id, ...}), "open_title".
     * Back there comes back here, as from a cast face (Today.backToIptv).
     */
    private void openInEncore(String[] item) {
        startActivity(encoreIntent("open_title", item));
    }

    /**
     * Opens Encore on a collection's page, "open_collection": a series, universe, character or studio as Franchise
     * gives it ({kind, Wikidata id, name, count, word}), or a connection as {"connection", kind, label, key}.
     */
    private void openCollectionInEncore(String[] c) {
        startActivity(encoreIntent("open_collection", c));
    }

    /** Opens Encore's own search on `words` ("open_search", the words as the one string of the array). */
    private void searchEncore(String words) {
        startActivity(encoreIntent("open_search", new String[]{words}));
    }

    /** A small capsule of words on a title page (Part of, Connections), as a season's. */
    private TextView pill(String words, Runnable press) {
        TextView p = button(words, press);
        p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        p.setPadding(px(16), px(7), px(16), px(7));
        p.setMaxWidth(px(420));
        p.setEllipsize(TextUtils.TruncateAt.END);
        return p;
    }

    /** One line of capsules under its heading, in `block`. */
    private void pillRow(LinearLayout block, String heading, List<String> words, List<Runnable> does) {
        TextView h = rowHeading(heading);
        block.addView(h);
        HorizontalScrollView hs = sideways();
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.setPadding(0, px(4), px(20), px(10));
        hs.addView(line);
        for (int i = 0; i < words.size(); i++) line.addView(pill(words.get(i), does.get(i)));
        block.addView(hs);
        head(h, hs);
    }

    /**
     * Where to Watch, as on Encore's page: each service with its logo and how (included, rent, buy). OK opens the
     * service's app where it is on this TV; Netflix while the VPN is off opens the title in Encore instead, whose
     * page asks about the VPN first. A service whose app is missing is listed, quiet, and cannot be chosen.
     */
    private void whereToWatch(LinearLayout block, final String[] m, Charts.Info details) {
        List<String[]> ordered = new ArrayList<>();
        for (String kindOf : new String[]{"STREAM", "RENT", "BUY"}) for (String[] o : details.offers) if (o[1].equals(kindOf)) ordered.add(o);
        if (ordered.isEmpty()) return;
        TextView h = rowHeading("Where to Watch");
        block.addView(h);
        HorizontalScrollView hs = sideways();
        LinearLayout line = new LinearLayout(this);
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.setPadding(0, px(4), px(20), px(10));
        hs.addView(line);
        int n = 0;
        for (final String[] o : ordered) {
            if (n++ >= 8) break;
            final Intent i = o[2].isEmpty() ? null : offerIntent(o[2]);
            final String pkg = i == null ? null : appFor(i);
            Runnable press = pkg == null ? null : () -> {
                if (MainActivity.NEEDS_VPN.contains(pkg) && !Vpn.on(this)) {
                    openInEncore(m);                     // its Where to Watch asks about the VPN first
                    return;
                }
                Charts.started(Profiles.prefs(this), m);
                try {
                    startActivity(i);
                } catch (Exception e) {
                    notice("Could not open " + o[0]);
                }
            };
            line.addView(offerCard(o[0], o.length > 3 ? o[3] : "", "STREAM".equals(o[1]) ? "Included" : "RENT".equals(o[1]) ? "Rent" : "Buy", press));
        }
        block.addView(hs);
        head(h, hs);
        block.setVisibility(View.VISIBLE);
    }

    /** A service under Where to Watch: its logo, its name and how; quiet and not selectable when `press` is null. */
    private View offerCard(String name, String icon, String how, final Runnable press) {
        final LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(icon.isEmpty() ? 18 : 12), px(10), px(18), px(10));
        c.setBackground(idle(c, 14));
        if (!icon.isEmpty()) {
            ImageView logo = new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            logo.setBackground(shape(8, 0x1FFFFFFF, 0));
            Kit.clip(logo, px(8));
            if (press == null) logo.setImageAlpha(115);
            IptvStore.picture(icon, logo, px(36));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(36), px(36));
            il.setMarginEnd(px(12));
            c.addView(logo, il);
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 14, press != null ? 0xFFFFFFFF : 0x80FFFFFF);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        n.setSingleLine(true);
        words.addView(n);
        TextView hw = text(press != null ? how : how + "   ·   app not on this TV", 12, press != null ? 0xA6FFFFFF : 0x73FFFFFF);
        hw.setSingleLine(true);
        hw.setPadding(0, px(2), 0, 0);
        words.addView(hw);
        c.addView(words);
        if (press != null) {
            c.setFocusable(true);
            c.setClickable(true);
            c.setOnClickListener(v -> press.run());
            c.setOnFocusChangeListener((v, f) -> {
                c.setBackground(f ? lit(c, 14, Ui.FOCUS) : idle(c, 14));
                c.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).setDuration(Ui.FOCUS_MS).start();
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(12));
        c.setLayoutParams(lp);
        return c;
    }

    /** The app a where-to-watch link opens on this TV, or null when only the browser or Amazon's link helper would. */
    private String appFor(Intent i) {
        android.content.pm.ResolveInfo r = getPackageManager().resolveActivity(i, 0);
        if (r == null || r.activityInfo == null) return null;
        String pkg = r.activityInfo.packageName;
        return "android".equals(pkg) || "com.amazon.cloud9".equals(pkg) || "com.amazon.tv.intentsupport".equals(pkg) ? null : pkg;
    }

    /** The intent a where-to-watch link stands for, limited to an ordinary activity start (as Encore's); null if unreadable. */
    private static Intent offerIntent(String link) {
        try {
            Intent i = Intent.parseUri(link, Intent.URI_INTENT_SCHEME);
            i.setComponent(null);
            i.setSelector(null);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);       // set, not added: no flag of the link's own reaches the app
            i.setClipData(null);
            return i;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Part of (its series, its universe, a character, one studio) and Connections, each a line of capsules opening
     * that page in Encore; asked of Wikidata off the main thread, drawn into `block` when they come (nothing if
     * nothing came), then `done` runs. A child's profile: only a studio for children, and only the connections
     * whose lists hold a title for children, as on Encore's pages.
     */
    private void setsAndConnections(final LinearLayout block, final String[] m, final Charts.Info details, final Runnable done) {
        final int pageGen = gen;
        final boolean kid = kidNow();
        final SharedPreferences p = Profiles.prefs(this);
        final String imdb = details.imdbId, tmdb = details.tmdbId;
        final boolean show = m[3].startsWith("ts");
        Ui.work(() -> {
            Franchise.Links sets = null;
            Connections.Facts conns = null;
            try {
                sets = Franchise.linksFor(p, Franchise.linksKey(imdb, m[3]), imdb, tmdb, m[0], show);
            } catch (Exception e) {
                Log.w(TAG, "sets failed: " + e.getClass().getSimpleName());
            }
            try {
                conns = Connections.of(p, imdb);
                if (conns != null && kid) Connections.capsules(p, conns, true);   // which lists hold a title for children
            } catch (Exception e) {
                Log.w(TAG, "connections failed: " + e.getClass().getSimpleName());
            }
            final List<String[]> partOf = partOfCapsules(sets, kid);
            final List<Connections.Connection> caps = conns == null ? new ArrayList<Connections.Connection>() : Connections.shown(conns, kid, false);
            main.post(() -> {
                if (pageGen != gen) return;
                List<String> words = new ArrayList<>();
                List<Runnable> does = new ArrayList<>();
                for (final String[] c : partOf) {
                    words.add(Franchise.word(c) + ": " + c[2] + "  ›");
                    does.add(() -> openCollectionInEncore(c));
                }
                if (!words.isEmpty()) pillRow(block, "Part of", words, does);
                words = new ArrayList<>();
                does = new ArrayList<>();
                for (final Connections.Connection c : caps) {
                    if (words.size() >= 4) break;
                    words.add(c.label + "  ›");
                    does.add(() -> startActivity(MainActivity.collectionIntent(this, c)));   // Encore's own connection form
                }
                if (!words.isEmpty()) pillRow(block, "Connections", words, does);
                if (block.getChildCount() > 0) block.setVisibility(View.VISIBLE);
                done.run();
            });
        });
    }

    /**
     * The Part of capsules for a page with no series row of its own (the IPTV title page), three at most: the
     * series, the bigger universe unless it has the series' own name, a character or work several titles share,
     * one studio (which is always kept). A child's profile: only a studio for children (Encore's rule).
     */
    static List<String[]> partOfCapsules(Franchise.Links sets, boolean kid) {
        List<String[]> out = new ArrayList<>();
        if (sets == null) return out;
        if (!kid) {
            String[] row = sets.row(), wide = sets.also();
            if (row != null) out.add(row);
            if (wide != null && (row == null || !Franchise.plain(row[2]).equals(Franchise.plain(wide[2])))) out.add(wide);
            if (sets.extra != null) out.add(sets.extra);
        }
        boolean studio = false;
        for (String[] st : sets.studios) {
            if (kid && !familyStudio(st[1])) continue;
            out.add(st);
            studio = true;
            break;
        }
        while (out.size() > 3) out.remove(studio ? out.size() - 2 : out.size() - 1);
        return out;
    }

    /** A studio Encore counts as one for children (Franchise.STUDIOS marks them). */
    static boolean familyStudio(String id) {
        for (String[] s : Franchise.STUDIOS) if (s[0].equals(id)) return "1".equals(s[2]);
        return false;
    }

    /** The wide picture of the title page now showing, for the lookup to fill; and the address the lookup found. */
    private Art titleWide;
    private String matchWide = "";

    /** "Season 2"; season 0 is the provider's Specials. */
    static String seasonName(int season) {
        return season == 0 ? "Specials" : "Season " + season;
    }

    /** The episode to watch next: the one left unfinished, else the one after the last finished, else the first. */
    private Xtream.Episode nextEpisode() {
        return nextEpisode(episodes);
    }

    /** As above, among `episodes` (a series' list fetched for the quick menu, not the page's). */
    private Xtream.Episode nextEpisode(List<Xtream.Episode> episodes) {
        if (episodes == null || episodes.isEmpty()) return null;
        java.util.Map<String, IptvStore.Seen> seen = IptvStore.seenAll(this);
        int last = -1;
        long newest = 0;
        for (int i = 0; i < episodes.size(); i++) {
            IptvStore.Seen s = seen.get("e:" + episodes.get(i).id);
            if (s != null && s.at > newest) {
                newest = s.at;
                last = i;
            }
        }
        if (last < 0) return episodes.get(0);
        if (!seen.get("e:" + episodes.get(last).id).finished()) return episodes.get(last);
        return episodes.get(Math.min(episodes.size() - 1, last + 1));
    }

    /** Watch Next's entry for `x`, or null if it has none; asks the network: off the main thread. */
    private String[] catalogueEntry(Xtream.Item x) throws Exception {
        String[] found = pick(x, x.clean, Charts.search(Profiles.prefs(this), x.clean));
        String shorter = withoutLanguage(x.clean);
        if (found == null && shorter != null) found = pick(x, shorter, Charts.search(Profiles.prefs(this), shorter));
        return found;
    }

    /**
     * The viewer's own entry in Watch Next's lists for `x`, when they have marked it: found on the stick, so a
     * button or a menu row can say "Remove from watchlist" at once. Null when it carries no mark.
     */
    private String[] markedEntry(Xtream.Item x) {
        return markedEntry(x, false);
    }

    /** As above; `near` also takes the one entry a year either side or with no year (nearOwnEntry). */
    private String[] markedEntry(Xtream.Item x, boolean near) {
        if (x.kind == Xtream.LIVE) return null;
        List<String[]> mine = new ArrayList<>();
        for (org.json.JSONArray t : Library.raw(Profiles.prefs(this))) {
            mine.add(new String[]{t.optString(0), t.optString(1), t.optString(2), t.optString(3), t.optString(4), t.optString(11)});
        }
        return near ? nearOwnEntry(x, mine) : ownEntry(x, mine);
    }

    /**
     * The viewer's own entry that is probably `x` when ownEntry finds none: the same name, a year either side or
     * with no year, and only when exactly one entry is that close (as pick does). Good enough to word a menu row
     * ("Remove from watchlist"), never to act on: the catalogue, which sees every show of that name, decides then.
     */
    static String[] nearOwnEntry(Xtream.Item x, List<String[]> mine) {
        try {
            String[] h = pick(x, x.clean, mine);
            String shorter = withoutLanguage(x.clean);
            if (h == null && shorter != null) h = pick(x, shorter, mine);
            return h;
        } catch (RuntimeException e) {               // a year that is not a number: no match, rather than a crash
            return null;
        }
    }

    /**
     * Whether the quick menu's mark row, worded as `offeredOn` (it said "Remove …"), should switch mark `flag` now
     * that the catalogue's entry has `flags`: only when it is still as the menu showed it. Otherwise it is already
     * as asked, and that is said instead (a menu that offered to add it never takes it away).
     */
    static boolean quickSwitches(boolean offeredOn, int flags, int flag) {
        return IptvStore.alreadyOn(flags, flag) == offeredOn;
    }

    /**
     * Which of the viewer's own entries `mine` is `x`: the same name and the very same year only. The viewer's
     * small library often holds just one of two shows with one name (The Office, US and UK), so a single near
     * hit there, as pick allows for the catalogue, would put the mark on the wrong one.
     */
    static String[] ownEntry(Xtream.Item x, List<String[]> mine) {
        if (x.year.isEmpty()) return null;
        try {
            String[] h = pick(x, x.clean, mine);
            String shorter = withoutLanguage(x.clean);
            if (h == null && shorter != null) h = pick(x, shorter, mine);
            return h != null && x.year.equals(h[1]) ? h : null;
        } catch (RuntimeException e) {               // a year that is not a number: no match, rather than a crash
            return null;
        }
    }

    /** Finds the title in Watch Next's source and fetches its details and the provider's own notes. */
    private void lookUp(final Xtream.Item x) {
        matchTried = false;
        Ui.work(() -> {
            String[] found = null;
            Charts.Info details = null;
            String[] own = null;
            boolean failed = false;
            try {
                if (x.kind == Xtream.MOVIES) own = Xtream.movieInfo(this, x.id);
            } catch (Exception e) {
                failed = true;
                Log.w(TAG, "provider info failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
            }
            try {
                found = catalogueEntry(x);
                if (found != null) details = Charts.info(found);
            } catch (Exception e) {
                failed = true;
                Log.w(TAG, "lookup failed: " + e.getClass().getSimpleName());   // never the message: it can hold the address, with the account in it
            }
            // The wide picture: the catalogue's own, else the provider's.
            String wideAt = found != null ? Charts.backdrop(found) : "";
            if (wideAt.isEmpty() && Xtream.WIDE.containsKey(x.key())) wideAt = Xtream.WIDE.get(x.key());
            final String wideFinal = wideAt;
            final String[] m = found, o = own;
            final boolean offline = failed;
            final Charts.Info i = details;
            main.post(() -> {
                if (!matchFor.equals(titleKey(x))) return;
                match = m;
                matchInfo = i;
                provider = o;
                matchTried = true;
                matchWide = wideFinal;
                if (titleWide != null && !wideFinal.isEmpty() && titleWide.getTag(R.id.icon) == null) IptvStore.picture(wideFinal, titleWide, getResources().getDisplayMetrics().widthPixels);
                if (titleFill != null) titleFill.run();
                if (avRefresh != null) avRefresh.run();
                if (offline) matchFor = "";            // an answer that failed (offline) is not kept: the next visit asks again
            });
        });
    }

    /** Puts a title page's picture and sound tags up to date once the provider's details are in. */
    private Runnable avRefresh;

    /** Redraws the screen with the selector on the same button as before, where it still exists. */
    private void rebuildKeepingFocus() {
        View f = root.findFocus();
        final String was = f instanceof TextView ? label(((TextView) f).getText()) : null;
        ScrollView sc = findScroll(root);
        final int y = sc == null ? 0 : sc.getScrollY();
        rebuild();
        if (was != null) {
            View again = findButton(root, was);
            if (again != null) again.requestFocus();
        }
        final ScrollView now = findScroll(root);
        if (now != null) now.post(() -> now.scrollTo(0, y));
    }

    /** A button's words without the marks that come and go in front of them. */
    private static String label(CharSequence s) {
        return s.toString().replaceAll("^[✓♥♡•]\\s+", "").split("   ·")[0].replaceAll("\\s+\u2605$", "");
    }

    private static ScrollView findScroll(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                ScrollView s = findScroll(((ViewGroup) v).getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    private static View findButton(View v, String label) {
        if (v instanceof TextView && v.isFocusable() && label(((TextView) v).getText()).equals(label)) return v;
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                View s = findButton(((ViewGroup) v).getChildAt(i), label);
                if (s != null) return s;
            }
        }
        return null;
    }

    private void playFilm(Xtream.Item x, boolean fromStart) {
        List<IptvPlayer.Entry> queue = new ArrayList<>();
        IptvPlayer.Entry e = IptvPlayer.Entry.film(this, x);
        e.fromStart = fromStart;
        queue.add(e);
        returning = true;
        IptvPlayer.start(this, queue, 0);
    }

    /** Plays an episode with the rest of the series queued after it, so the next one follows by itself. */
    private void playEpisode(Xtream.Item series, Xtream.Episode chosen) {
        playEpisode(series, episodes, chosen);
    }

    private void playEpisode(Xtream.Item series, List<Xtream.Episode> episodes, Xtream.Episode chosen) {
        playEpisode(series, episodes, chosen, false);
    }

    /** As above; `fromStart` plays the chosen one from its beginning, whatever was watched of it. */
    private void playEpisode(Xtream.Item series, List<Xtream.Episode> episodes, Xtream.Episode chosen, boolean fromStart) {
        List<IptvPlayer.Entry> queue = new ArrayList<>();
        int index = 0;
        for (Xtream.Episode e : episodes) {
            IptvPlayer.Entry en = IptvPlayer.Entry.episode(this, series, e);
            if (e == chosen) {
                index = queue.size();
                en.fromStart = fromStart;
            }
            queue.add(en);
        }
        returning = true;
        IptvPlayer.start(this, queue, index);
    }

    /** True when an episode of series `seriesKey` is begun and not finished (more than half a minute in). */
    static boolean partWatched(java.util.Collection<IptvStore.Seen> seen, String seriesKey) {
        for (IptvStore.Seen s : seen) {
            if (s.key.startsWith("e:") && s.itemKey.equals(seriesKey) && s.dur > 0 && !s.finished() && s.pos > 30_000) return true;
        }
        return false;
    }

    /** The length an episode marked watched by hand is kept with: its own, or a token one when unknown (it counts as finished). */
    static long markedLength(int secs) {
        return secs > 0 ? secs * 1000L : 1L;
    }

    /**
     * Menu on an episode card: Play (or Resume), Play from beginning when it was begun, and Mark watched (or
     * unwatched). Marked watched, it counts as finished, so Play moves on to the next one; `changed` redraws.
     */
    private void episodeMenu(final Xtream.Item series, final Xtream.Episode e, IptvStore.Seen s, final Runnable changed) {
        final boolean finished = s != null && s.finished(), going = s != null && s.dur > 0 && !finished && s.pos > 30_000;
        final List<String> names = new ArrayList<>();
        final List<Runnable> does = new ArrayList<>();
        names.add(going ? "Resume   \u00B7   " + shortLeft(s.dur - s.pos) + " left" : "Play");
        does.add(() -> playEpisode(series, e));
        if (going) {
            names.add("Play from beginning");
            does.add(() -> playEpisode(series, episodes, e, true));
        }
        names.add(finished ? "Mark unwatched" : "Mark watched");
        does.add(() -> {
            String key = "e:" + e.id;
            if (finished) IptvStore.forget(this, key);
            else {
                long dur = markedLength(e.secs);
                IptvStore.markByHand(this, key, series.key(), series.clean, "S" + e.season + " E" + e.num + (e.title.isEmpty() ? "" : "   \u00B7   " + e.title),
                        series.icon, dur, dur);
            }
            notice("Episode " + e.num + (finished ? " marked unwatched" : " marked watched"));
            changed.run();
        });
        menu(seasonName(e.season) + "  \u00B7  Episode " + e.num, names.toArray(new String[0]), -1, c -> does.get(c).run());
    }

    /** Bumped by each trailer asked for and each time IPTV leaves the front: an older search's answer is dropped. */
    private int trailerAsk;

    private void trailer(final String words) {
        notice("Finding the trailer…");
        final int ask = ++trailerAsk, mine = gen;
        Ui.work(() -> {
            final String address = Charts.youtube(words + " official trailer");
            main.post(() -> {
                // Only on the page it was asked from: once a film has started, Back or Home was pressed, or another
                // page is open, YouTube opening on top would end the film or pop up over something else.
                if (ask != trailerAsk || mine != gen || !inFront || isFinishing()) return;
                if (!Charts.openYouTube(this, address)) notice("YouTube is not installed");
            });
        });
    }
}
