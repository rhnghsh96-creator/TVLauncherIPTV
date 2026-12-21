package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** The pieces the home screen's pages and IPTV both draw the same way: badges and round faces. */
final class Kit {
    private Kit() {
    }

    private static int px(Context c, float dp) {
        return (int) (dp * c.getResources().getDisplayMetrics().density);
    }

    /** A small outlined box of words: a rating, a quality, a language, a chart place. */
    static TextView badge(Context c, String words) {
        TextView t = new TextView(c);
        t.setText(words);
        t.setTextColor(0xD9FFFFFF);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setPadding(px(c, 5), px(c, 1), px(c, 5), px(c, 1));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(c, 3));
        g.setStroke(Math.max(1, px(c, 0.75f)), 0x99FFFFFF);
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(px(c, 10));
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * A person as a round face: initials on grey until their portrait arrives (put it in the Art kept in the
     * column's R.id.icon tag), the name under it, and a second line (Director, Following). The ring (child 0)
     * is what turns white when selected; the caller makes the column focusable and lights the ring.
     */
    static LinearLayout face(Context c, String who, String line) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setClipChildren(false);
        FrameLayout ring = circle(c, who, 24);
        v.setTag(R.id.icon, ring.getTag(R.id.icon));
        v.addView(ring, new LinearLayout.LayoutParams(px(c, 78), px(c, 78)));
        TextView n = new TextView(c);
        n.setText(who);
        n.setTextColor(0xFFFFFFFF);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        n.setGravity(Gravity.CENTER_HORIZONTAL);
        // Always two lines high, so the second lines of a row stay level when one name wraps and its neighbour's not.
        n.setLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(0, px(c, 8), 0, 0);
        v.addView(n, new LinearLayout.LayoutParams(px(c, 104), -2));
        TextView r = new TextView(c);
        r.setText(line == null || line.isEmpty() ? " " : line);
        r.setTextColor(0x8CFFFFFF);
        r.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        r.setGravity(Gravity.CENTER_HORIZONTAL);
        r.setSingleLine(true);
        r.setEllipsize(TextUtils.TruncateAt.END);         // "In <a long title>" ends in "…", not cut mid-letter
        v.addView(r, new LinearLayout.LayoutParams(px(c, 104), -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(px(c, 10));
        v.setLayoutParams(lp);
        return v;
    }

    /**
     * Just the round face: initials on grey (at `letterSp`), and over them the portrait once it is put in the Art
     * kept in its R.id.icon tag. Used by face, and on its own beside a name in a list.
     */
    static FrameLayout circle(Context c, String who, int letterSp) {
        String[] parts = who.trim().split("\\s+");
        String initials = (parts[0].isEmpty() ? "?" : parts[0].substring(0, 1))
                + (parts.length > 1 && !parts[parts.length - 1].isEmpty() ? parts[parts.length - 1].substring(0, 1) : "");
        FrameLayout ring = new FrameLayout(c);
        ring.setPadding(px(c, 3), px(c, 3), px(c, 3), px(c, 3));
        TextView letters = new TextView(c);
        letters.setText(initials.toUpperCase(Locale.US));
        letters.setTextColor(0xE6FFFFFF);
        letters.setTextSize(TypedValue.COMPLEX_UNIT_SP, letterSp);
        letters.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        letters.setGravity(Gravity.CENTER);
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(0xFF3A3A42);
        letters.setBackground(disc);
        ring.addView(letters, new FrameLayout.LayoutParams(-1, -1));
        final Art photo = new Art(c);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        oval(photo);
        photo.setAlpha(0f);
        photo.shown = () -> photo.post(() -> {
            photo.animate().cancel();
            photo.setAlpha(0f);
            photo.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
        });
        ring.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        ring.setTag(R.id.icon, photo);
        return ring;
    }

    /**
     * Pure part of the people row: which of the entries shown before (`before`, by key) stay although they are no
     * longer in `now` (they were let go on this page, `kept`): put back at their old places, so the row does not
     * shift under the selector. Entries are {name, key, ...}.
     */
    static java.util.List<Object[]> keepEntries(java.util.List<Object[]> before, java.util.List<Object[]> now, java.util.Set<String> kept) {
        if (before == null || kept == null || kept.isEmpty()) return now;
        java.util.Set<String> have = new java.util.HashSet<>();
        for (Object[] e : now) have.add((String) e[1]);
        java.util.List<Object[]> out = new java.util.ArrayList<>(now);
        for (int i = 0; i < before.size(); i++) {
            Object[] e = before.get(i);
            if (!kept.contains((String) e[1]) || have.contains((String) e[1])) continue;
            out.add(Math.min(i, out.size()), e);
            have.add((String) e[1]);
        }
        return out;
    }

    /**
     * True when `i` came through the hooks door named `alias` (an activity-alias in the manifest that only a sender
     * holding DUMP can open: the adb shell, never an app). The test hooks are honoured only then; an ordinary
     * start of the same screen opens it as usual and any hook extras it carries are ignored.
     */
    static boolean fromAdb(android.content.Intent i, String alias) {
        return i != null && i.getComponent() != null && hookDoor(i.getComponent().getClassName(), alias);
    }

    /**
     * For screenshots from a computer: stands on the row whose text is `words` (the first such, anywhere on the
     * screen, dialogs aside), scrolling it into view. Nothing happens when there is none.
     */
    static void focusText(android.app.Activity a, String words) {
        android.view.View hit = findText(a.getWindow().getDecorView(), words);
        if (hit == null) return;
        android.view.View v = hit;
        while (v != null && !v.isFocusable()) v = v.getParent() instanceof android.view.View ? (android.view.View) v.getParent() : null;
        (v == null ? hit : v).requestFocus();
        android.graphics.Rect r = new android.graphics.Rect(0, 0, hit.getWidth(), hit.getHeight());
        hit.requestRectangleOnScreen(r, true);
    }

    /** focusText once the screen has settled: tries every half second for 12 s, then twice more after it lands. */
    static void focusTextSoon(final android.app.Activity a, final String words) {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] tries = {0}, landed = {0};
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (a.isFinishing() || tries[0]++ > 24) return;
                boolean found = findText(a.getWindow().getDecorView(), words) != null;
                if (found) focusText(a, words);
                if (!found || ++landed[0] < 6) h.postDelayed(this, 500);   // again after it lands: a page may still take focus
            }
        }, 600);
    }

    private static android.view.View findText(android.view.View v, String words) {
        if (v instanceof android.widget.TextView && v.isShown() && words.contentEquals(((android.widget.TextView) v).getText())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View hit = findText(g.getChildAt(i), words);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /** True when a started screen's class name is the hooks alias `alias` (not the screen's own name). */
    static boolean hookDoor(String className, String alias) {
        return ("com.gathin.tvhome." + alias).equals(className);
    }

    /** All of a stream, stopping once `cap` bytes are in (Integer.MAX_VALUE: no limit). */
    static byte[] readAll(InputStream in, int cap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0 && out.size() < cap; ) out.write(b, 0, n);
        return out.toByteArray();
    }

    /**
     * All of a reply held in memory, or an IOException once it passes `cap` bytes: a server answering without end
     * must not fill the stick's memory, and a reply cut short would only fail later as broken text.
     */
    static byte[] readCapped(InputStream in, int cap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        for (int n; (n = in.read(b)) > 0; ) {
            if (out.size() + n > cap) throw new IOException("reply too big");
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }

    /**
     * True for an address inside this TV or its home network (loopback, the home's private ranges, link-local,
     * multicast, "any"): a picture's address from a provider's list or a web page is never fetched from there, so
     * a list cannot make the TV poke at the router or the other devices at home.
     */
    static boolean homeAddress(java.net.InetAddress a) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isMulticastAddress()
                || a.isAnyLocalAddress()) return true;
        byte[] b = a.getAddress();
        // IPv4 "this network" (0.0.0.0/8) and carrier-grade NAT (100.64.0.0/10, also Tailscale's devices).
        if (b.length == 4) return b[0] == 0 || b[0] == 100 && (b[1] & 0xC0) == 64;
        return b.length == 16 && (b[0] & 0xFE) == 0xFC;                    // IPv6 unique local (fc00::/7)
    }

    /** True when `host` names (or resolves to) any address homeAddress() refuses. A name that does not resolve fails later anyway. */
    static boolean homeHost(String host) {
        if (host == null || host.isEmpty()) return true;
        try {
            for (java.net.InetAddress a : java.net.InetAddress.getAllByName(host)) if (homeAddress(a)) return true;
            return false;
        } catch (java.net.UnknownHostException e) {
            return false;
        }
    }

    /**
     * A connection for a picture at `address`, following up to four redirects itself so each place it is sent to
     * is checked by homeHost() too. Throws IOException for an address in the home network, except `trusted` (the
     * IPTV provider's own host, which may well be a server at home).
     */
    static java.net.HttpURLConnection openPicture(String address, int connectMs, int readMs, String agent, String trusted) throws IOException {
        return openPicture(address, connectMs, readMs, agent, trusted, false);
    }

    /** As above; `cache`: the answer may come from, and goes to, the stick's web cache (see netCache). */
    static java.net.HttpURLConnection openPicture(String address, int connectMs, int readMs, String agent, String trusted,
                                                  boolean cache) throws IOException {
        java.net.URL url = new java.net.URL(address);
        for (int hop = 0; hop < 5; hop++) {
            String scheme = url.getProtocol();
            if (!"http".equals(scheme) && !"https".equals(scheme)) throw new IOException("not a web address");
            if (!url.getHost().equalsIgnoreCase(trusted == null ? "" : trusted) && homeHost(url.getHost())) throw new IOException("home network address");
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(cache);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            if (agent != null) c.setRequestProperty("User-Agent", agent);
            int code = c.getResponseCode();
            String next = code >= 300 && code < 400 ? c.getHeaderField("Location") : null;
            if (next == null) return c;
            c.disconnect();
            url = new java.net.URL(url, next);
        }
        throw new IOException("too many redirects");
    }

    /**
     * The stick's web cache (32 MB in the cache folder, 128 MB when more than 2 GB is free): an answer the server says may be kept is not fetched
     * again while fresh (pictures, Wikidata), and Weather.get's always-asked answers are checked with
     * If-Modified-Since / ETag, so an unchanged one is not sent whole. Nothing
     * uses it unless it asks (setUseCaches(true)): only public, account-free addresses do (Wikidata's GET
     * questions, the weather, ESPN, Yahoo's prices and news feeds through Weather.get, and Encore's posters and
     * news pictures). The IPTV provider, its pictures and its video, OpenSubtitles and everything else are never
     * kept. The default is switched off at once, on the main thread, before any connection is made.
     */
    static void netCache(final java.io.File cacheDir) {
        netCacheOn(cacheDir);
    }

    /** The web cache's size: storage is there to be used, so 128 MB when more than 2 GB is free, else 32 MB. */
    static long netCacheBytes(long freeBytes) {
        return freeBytes > IptvStore.ROOMY_FREE ? 128L << 20 : 32L << 20;
    }

    private static void netCacheOn(final java.io.File cacheDir) {
        try {
            new java.net.URL("http://127.0.0.1/").openConnection().setDefaultUseCaches(false);   // opens nothing
        } catch (IOException e) {
            return;                                  // not switched off: then no cache is installed either
        }
        Ui.work(() -> {
            try {
                long free = 0;
                try {
                    free = new android.os.StatFs(cacheDir.getPath()).getAvailableBytes();
                } catch (Throwable ignored) {
                }
                if (android.net.http.HttpResponseCache.getInstalled() == null)
                    android.net.http.HttpResponseCache.install(new java.io.File(cacheDir, "http"), netCacheBytes(free));
            } catch (Exception e) {
                android.util.Log.w("Kit", "web cache: " + e.getClass().getSimpleName());
            }
        });
    }

    /** A sideways-scrolling row with no scroll bar that lets selected pieces grow past its edges. */
    static HorizontalScrollView strip(Context c) {
        HorizontalScrollView hs = new Strip(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        return hs;
    }

    /** As strip(), but following the selector with one smooth glide (see Glide): Encore's rows. */
    static HorizontalScrollView glidingStrip(Context c) {
        HorizontalScrollView hs = strip(c);
        ((Strip) hs).glide = new Glide(hs, true);
        return hs;
    }

    /**
     * Moves a scroller to keep the selector in view with one gliding animation instead of Android's own: a
     * ScrollView jumps when a child is selected (scrollToChild uses scrollBy) and jumps again when asked to scroll
     * within 250 ms of the last time, so a held key moved the page in bursts. Here each new request takes over
     * from where the page is now, aiming at the place the last request was heading for plus the new distance, so
     * a held key moves it steadily and never backwards. The place the page comes to rest is the same as before.
     */
    static final class Glide {
        static final int MS = 220;
        private final View v;
        private final boolean across;
        private android.animation.ValueAnimator run;
        private int target;
        private boolean moving;       // our own scrollTo: any other one (a page put back in place) stops the glide

        Glide(View v, boolean across) {
            this.v = v;
            this.across = across;
        }

        /** True while a glide runs. */
        boolean running() {
            return run != null;
        }

        /** Where the page is heading: the glide's end while one runs, else where it is. */
        int base() {
            return run != null ? target : across ? v.getScrollX() : v.getScrollY();
        }

        /** Glides by `delta` from base(), kept within `max`. */
        void by(int delta, int max) {
            int to = Math.max(0, Math.min(max, base() + delta));
            int from = across ? v.getScrollX() : v.getScrollY();
            if (run != null) run.cancel();
            run = null;
            if (to == from) return;
            target = to;
            final android.animation.ValueAnimator an = android.animation.ValueAnimator.ofInt(from, to).setDuration(MS);
            an.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            an.addUpdateListener(x -> {
                if (run != an) return;
                moving = true;
                int at = (Integer) x.getAnimatedValue();
                if (across) v.scrollTo(at, v.getScrollY());
                else v.scrollTo(v.getScrollX(), at);
                moving = false;
            });
            an.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator x) {
                    if (run == an) run = null;
                }
            });
            run = an;
            an.start();
        }

        /** Someone else set the scroll: the glide gives way. */
        void otherScroll() {
            if (moving || run == null) return;
            android.animation.ValueAnimator an = run;
            run = null;
            an.cancel();
        }
    }

    /** Glide's version of ScrollView's own sum: how far to move so `r` (in content coordinates) shows, from `at`. */
    static int deltaToShow(int start, int end, int at, int size, int content, int fade) {
        int screenStart = at, screenEnd = at + size, d = 0;
        if (start > 0) screenStart += fade;
        if (end < content) screenEnd -= fade;
        if (end > screenEnd && start > screenStart) {
            d = end - start > size ? start - screenStart : end - screenEnd;
            d = Math.min(d, content - screenEnd);
        } else if (start < screenStart && end < screenEnd) {
            d = end - start > size ? -(screenEnd - end) : -(screenStart - start);
            d = Math.max(d, -at);
        }
        return d;
    }

    /**
     * An arrow press on a page that glides, answered whole here: Android's own arrowScroll, when the next thing is
     * more than half a screen off (or there is none), started a scroll of its own measured from mid-glide, and
     * the two fought (the page shook, the selection could be lost). The next thing near: it is selected (its
     * selection glides the page). Else the page glides a step (`max`) that way from where the glide is heading
     * (`at`); when that step would leave the selected thing `f` off the screen, the next thing is selected instead,
     * and with no next thing the step stops where `f` still shows. False: nothing moved.
     */
    static boolean glidingArrow(ViewGroup s, View f, View next, int direction, int at, int range, int max, IntTo glideTo) {
        boolean across = direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT;
        int size = across ? s.getWidth() : s.getHeight();
        android.graphics.Rect r = new android.graphics.Rect();
        if (next != null) {
            next.getDrawingRect(r);
            s.offsetDescendantRectToMyCoords(next, r);
            if (within(across ? r.left : r.top, across ? r.right : r.bottom, at, size, max)) return next.requestFocus(direction);
        }
        f.getDrawingRect(r);
        s.offsetDescendantRectToMyCoords(f, r);
        boolean forward = direction == View.FOCUS_DOWN || direction == View.FOCUS_RIGHT;
        int to = arrowStep(at, size, max, range, across ? r.left : r.top, across ? r.right : r.bottom, forward, next != null);
        if (to < 0) return next.requestFocus(direction);
        if (to == at) return false;
        glideTo.to(to);
        return true;
    }

    /** Where a gliding page goes to (see glidingArrow). */
    interface IntTo {
        void to(int at);
    }

    /** As ScrollView's own test: the span start..end is within `max` of what shows from `at` (`size` long). */
    static boolean within(int start, int end, int at, int size, int max) {
        return end + max >= at && start - max <= at + size;
    }

    /**
     * Where glidingArrow's step goes: `max` on (or back) from `at`, kept within 0..range; -1 when the next thing
     * should be selected instead, as the step would leave the selected span fStart..fEnd short of showing whole
     * (`hasNext`); with nothing next, no further than keeps that span showing whole (and never backwards).
     */
    static int arrowStep(int at, int size, int max, int range, int fStart, int fEnd, boolean forward, boolean hasNext) {
        int to = Math.max(0, Math.min(range, at + (forward ? max : -max)));
        boolean fits = fEnd - fStart <= size;
        boolean leaves = fits ? fStart < to || fEnd > to + size : fEnd <= to || fStart >= to + size;
        if (!leaves) return to;
        if (hasNext) return -1;
        if (!fits) return at;
        return forward ? Math.max(at, Math.min(to, fStart)) : Math.min(at, Math.max(to, fEnd - size));
    }

    /** A plain up-and-down scroller whose Up and Down always reach the next thing, however long its page is. */
    static ScrollView scroller(Context c) {
        return new Scroller(c);
    }

    /** A scroller that glides to the selected thing (see Glide): Encore's page. */
    static ScrollView glidingPage(Context c) {
        Scroller s = new Scroller(c);
        s.glide = new Glide(s, false);
        return s;
    }

    /** Where `s` is coming to rest: a glide's end while one runs, else where it is. */
    static int restingY(ScrollView s) {
        return s instanceof Scroller && ((Scroller) s).glide != null ? ((Scroller) s).glide.base() : s.getScrollY();
    }

    /** As glidingPage, with Android's own choice of the next row: the Control Center's pages and the search. */
    static ScrollView glidingList(Context c) {
        Scroller s = new Scroller(c);
        s.glide = new Glide(s, false);
        s.ownSearch = false;
        return s;
    }

    /**
     * A sideways row whose Left and Right always reach the card beside the selected one. Android 7 measures the
     * distance to each card squared in an int: on a row over about 12,850 px (two dozen game cards) a card far
     * along came out "nearest", the row slid a screen away and the selector vanished. The scroller still moves
     * and selects as Android does; only its choice of card is made with the distance in longs.
     */
    static final class Strip extends HorizontalScrollView {
        private View only;               // while choosing: the one card Android's search may see
        Glide glide;                     // set: the row glides to the selected card (glidingStrip)

        Strip(Context c) {
            super(c);
        }

        private int range() {
            return getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
        }

        private boolean glideTo(android.graphics.Rect r) {
            int d = deltaToShow(r.left, r.right, glide.base(), getWidth(), getChildCount() == 0 ? 0 : getChildAt(0).getRight(),
                    getHorizontalFadingEdgeLength());
            if (d != 0) glide.by(d, range());
            return d != 0;
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            if (glide == null || focused == null || !isLaidOut()) {
                super.requestChildFocus(child, focused);
                return;
            }
            android.graphics.Rect r = new android.graphics.Rect();
            focused.getDrawingRect(r);
            offsetDescendantRectToMyCoords(focused, r);
            settle = true;                  // Android's own jump to the card is left out: the glide does it
            try {
                super.requestChildFocus(child, focused);
            } finally {
                settle = false;
            }
            glideTo(r);
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rect, boolean immediate) {
            if (glide == null || immediate) return super.requestChildRectangleOnScreen(child, rect, immediate);
            android.graphics.Rect r = new android.graphics.Rect(rect);
            r.offset(child.getLeft() - child.getScrollX(), child.getTop() - child.getScrollY());
            return glideTo(r);
        }

        private boolean settle;

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return settle ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
        }

        @Override
        public void scrollTo(int x, int y) {
            // Not for a layout's own call with the place it already has: only a real move elsewhere stops the glide.
            if (glide != null && (x != getScrollX() || y != getScrollY())) glide.otherScroll();
            super.scrollTo(x, y);
        }

        /** The card a Left or Right press leads to from `focused`, or null when there is none (or the caller set one). */
        View next(View focused, int direction) {
            return nextWithin(this, focused, direction);
        }

        @Override
        public boolean arrowScroll(int direction) {
            only = next(findFocus(), direction);
            try {
                return super.arrowScroll(direction);
            } finally {
                only = null;
            }
        }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
            if (only != null) views.add(only);
            else super.addFocusables(views, direction, focusableMode);
        }
    }

    /** The same for Up and Down on a long list (Settings' categories, a long page): see Strip. */
    static final class Scroller extends ScrollView {
        private View only;
        Glide glide;                     // set: the page glides to the selected thing (glidingPage)

        Scroller(Context c) {
            super(c);
        }

        private int range() {
            return getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getHeight() - (getHeight() - getPaddingTop() - getPaddingBottom()));
        }

        private boolean glideTo(android.graphics.Rect r) {
            int d = deltaToShow(r.top, r.bottom, glide.base(), getHeight(), getChildCount() == 0 ? 0 : getChildAt(0).getBottom(),
                    getVerticalFadingEdgeLength());
            if (d != 0) glide.by(d, range());
            return d != 0;
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            if (glide == null || focused == null || !isLaidOut()) {
                super.requestChildFocus(child, focused);
                return;
            }
            android.graphics.Rect r = new android.graphics.Rect();
            focused.getDrawingRect(r);
            offsetDescendantRectToMyCoords(focused, r);
            settle = true;                  // Android's own jump to the thing is left out: the glide does it
            try {
                super.requestChildFocus(child, focused);
            } finally {
                settle = false;
            }
            glideTo(r);
        }

        @Override
        public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rect, boolean immediate) {
            if (glide == null || immediate) return super.requestChildRectangleOnScreen(child, rect, immediate);
            android.graphics.Rect r = new android.graphics.Rect(rect);
            r.offset(child.getLeft() - child.getScrollX(), child.getTop() - child.getScrollY());
            return glideTo(r);
        }

        private boolean settle;

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
            return settle ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
        }

        @Override
        public void scrollTo(int x, int y) {
            // Not for a layout's own call with the place it already has: only a real move elsewhere stops the glide.
            if (glide != null && (x != getScrollX() || y != getScrollY())) glide.otherScroll();
            super.scrollTo(x, y);
        }

        /** False: Android's own choice of the next thing (Sheet, search), only the movement is the glide's. */
        boolean ownSearch = true;

        @Override
        public boolean arrowScroll(int direction) {
            View f = findFocus();
            only = ownSearch ? nextWithin(this, f, direction) : null;
            try {
                // Gliding: the next thing is chosen as Android does (or as above), and selecting it moves the page
                // (requestChildFocus). Android's own arrowScroll would start a second, jumpy scroll of its own.
                if (glide != null && f != null && f != this) {
                    View next = only != null ? only : android.view.FocusFinder.getInstance().findNextFocus(this, f, direction);
                    final int at = glide.base(), range = range();
                    return glidingArrow(this, f, next == f ? null : next, direction, at, range, getMaxScrollAmount(),
                            to -> glide.by(to - at, range));
                }
                return super.arrowScroll(direction);
            } finally {
                only = null;
            }
        }

        @Override
        public void addFocusables(java.util.ArrayList<View> views, int direction, int focusableMode) {
            if (only != null) views.add(only);
            else super.addFocusables(views, direction, focusableMode);
        }
    }

    /**
     * Of the selectable things in `group`, the one a direction key leads to from `focused` (see nextInDirection),
     * or null: when there is none that way, or the screen names its own next one (setNextFocus…Id), which
     * Android's search then keeps to.
     */
    static View nextWithin(ViewGroup group, View focused, int direction) {
        if (focused == null || focused == group || !group.isLaidOut()) return null;
        if (userNext(focused, direction) != View.NO_ID) return null;
        java.util.ArrayList<View> all = new java.util.ArrayList<>();
        group.addFocusables(all, direction, View.FOCUSABLES_ALL);
        android.graphics.Rect r = new android.graphics.Rect();
        int[] from = rectIn(group, focused, r);
        if (from == null) return null;
        java.util.List<View> can = new java.util.ArrayList<>();
        java.util.List<int[]> rects = new java.util.ArrayList<>();
        for (View v : all) {
            if (v == focused || v == group || !v.isShown()) continue;
            int[] at = rectIn(group, v, r);
            if (at == null) continue;
            can.add(v);
            rects.add(at);
        }
        int i = nextInDirection(from, rects, direction);
        return i < 0 ? null : can.get(i);
    }

    private static int userNext(View v, int direction) {
        switch (direction) {
            case View.FOCUS_LEFT:
                return v.getNextFocusLeftId();
            case View.FOCUS_RIGHT:
                return v.getNextFocusRightId();
            case View.FOCUS_UP:
                return v.getNextFocusUpId();
            case View.FOCUS_DOWN:
                return v.getNextFocusDownId();
            default:
                return View.NO_ID;
        }
    }

    /** {left, top, right, bottom} of `v` in `group`'s coordinates, as Android's own search measures it. */
    private static int[] rectIn(ViewGroup group, View v, android.graphics.Rect r) {
        if (!v.isLaidOut()) return null;
        for (android.view.ViewParent p = v.getParent(); p != group; p = p.getParent()) if (!(p instanceof View)) return null;
        v.getFocusedRect(r);
        group.offsetDescendantRectToMyCoords(v, r);
        return new int[]{r.left, r.top, r.right, r.bottom};
    }

    // ---- small helpers for the pieces below --------------------------------------------------------------

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (sp >= 20) t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return t;
    }

    static GradientDrawable shape(Context c, float radiusDp, int fill, int rim) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(radiusDp < 0 ? px(c, 200) : px(c, radiusDp));
        g.setColor(fill);
        if (rim != 0) g.setStroke(Math.max(1, px(c, 0.75f)), rim);
        return g;
    }

    static void round(Context c, View v, final float radiusDp) {
        clip(v, radiusDp * c.getResources().getDisplayMetrics().density);
    }

    /** Clips a view to a rounded rectangle, the radius in pixels. */
    static void clip(View v, final float radiusPx) {
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    /** Clips a view to the oval that fills it: a round face. */
    static void oval(View v) {
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline o) {
                o.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        v.setClipToOutline(true);
    }

    /** Nothing, as a background. Swapping a background for none asks for a layout; swapping it for this does not. */
    static GradientDrawable clear() {
        return new GradientDrawable();
    }

    // ---- IPTV's picture cards: Continue Watching and episodes ----------------------------------------------


    /**
     * A wide card for Continue Watching: the picture, with a play mark, how far along and what is left written on
     * the picture itself, and the name under it. Selected, the picture grows and lifts; nothing turns white.
     */
    static View stillCard(Context c, String name, String line, String icon, float done, final Runnable press) {
        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        final FrameLayout frame = new FrameLayout(c);
        frame.setBackground(shape(c, 12, 0x24FFFFFF, 0));
        round(c, frame, 12);
        Art pic = new Art(c);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
        IptvStore.picture(icon, pic, px(c, 240));
        View fade = new View(c);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD9000000, 0x00000000}));
        frame.addView(fade, new FrameLayout.LayoutParams(-1, px(c, 60), Gravity.BOTTOM));
        LinearLayout foot = new LinearLayout(c);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(c);
        mark.setImageDrawable(new Glyph(Glyph.PLAY, 0xFFFFFFFF));
        foot.addView(mark, new LinearLayout.LayoutParams(px(c, 11), px(c, 11)));
        if (done > 0f) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(c, 30), px(c, 3));
            ll.setMarginStart(px(c, 6));
            foot.addView(new Line(c, done), ll);
        }
        TextView t = text(c, line, 11, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setPadding(px(c, 6), 0, 0, 0);
        foot.addView(t);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        fl.setMargins(px(c, 10), 0, px(c, 10), px(c, 9));
        frame.addView(foot, fl);
        card.addView(frame, new LinearLayout.LayoutParams(px(c, 224), px(c, 126)));
        TextView n = text(c, name, 13, 0xD9FFFFFF);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(px(c, 2), px(c, 9), px(c, 2), 0);
        card.addView(n, new LinearLayout.LayoutParams(px(c, 224), -2));
        card.setOnFocusChangeListener((v, f) -> {
            frame.animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f).translationZ(f ? px(c, 10) : 0f).setDuration(Ui.FOCUS_MS).start();
            n.setTextColor(f ? 0xFFFFFFFF : 0xD9FFFFFF);
        });
        card.setOnClickListener(v -> press.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(c, 4), px(c, 4), px(c, 18), 0);
        card.setLayoutParams(lp);
        return card;
    }

    /** An episode's card: built once per place in the list, filled by bindEpisode. */
    static View episodeCard(Context c) {
        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setClipChildren(false);
        final FrameLayout frame = new FrameLayout(c);
        frame.setBackground(shape(c, 12, 0x24FFFFFF, 0));
        round(c, frame, 12);
        Art pic = new Art(c);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(pic, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(c);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD9000000, 0x00000000}));
        frame.addView(fade, new FrameLayout.LayoutParams(-1, px(c, 56), Gravity.BOTTOM));
        LinearLayout foot = new LinearLayout(c);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        fl.setMargins(px(c, 10), 0, px(c, 10), px(c, 8));
        frame.addView(foot, fl);
        card.addView(frame, new LinearLayout.LayoutParams(px(c, 236), px(c, 133)));
        final LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(c, 10), px(c, 8), px(c, 10), px(c, 10));
        words.setBackground(clear());
        TextView num = text(c, "", 11, 0x8CFFFFFF);
        num.setLetterSpacing(0.06f);
        num.setSingleLine(true);
        words.addView(num);
        TextView t = text(c, "", 14, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(t);
        TextView plot = text(c, "", 12, 0xA6FFFFFF);
        plot.setLines(3);
        plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setPadding(0, px(c, 3), 0, 0);
        words.addView(plot);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(px(c, 236), -2);
        wl.topMargin = px(c, 6);
        card.addView(words, wl);
        card.setOnFocusChangeListener((v, f) -> {
            frame.animate().scaleX(f ? 1.05f : 1f).scaleY(f ? 1.05f : 1f).translationZ(f ? px(c, 10) : 0f).setDuration(Ui.FOCUS_MS).start();
            words.setBackground(f ? shape(c, 12, 0x29FFFFFF, 0) : clear());
        });
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-2, -2);
        lp.setMarginEnd(px(c, 18));
        card.setLayoutParams(lp);
        return card;
    }
    static void bindEpisode(Context c, String seriesName, View card, Xtream.Episode e, IptvStore.Seen s, String fallback, final Runnable press) {
        LinearLayout cardCol = (LinearLayout) card;
        FrameLayout frame = (FrameLayout) cardCol.getChildAt(0);
        LinearLayout words = (LinearLayout) cardCol.getChildAt(1);
        IptvStore.picture(e.image.isEmpty() ? fallback : e.image, (ImageView) frame.getChildAt(0), px(c, 240));
        LinearLayout foot = (LinearLayout) frame.getChildAt(2);
        foot.removeAllViews();
        boolean finished = s != null && s.finished(), going = s != null && s.dur > 0 && !finished && s.pos > 30_000;
        ImageView mark = new ImageView(c);
        mark.setImageDrawable(new Glyph(finished ? Glyph.CHECK : Glyph.PLAY, 0xFFFFFFFF));
        foot.addView(mark, new LinearLayout.LayoutParams(px(c, 11), px(c, 11)));
        if (going) {
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(px(c, 30), px(c, 3));
            ll.setMarginStart(px(c, 6));
            foot.addView(new Line(c, s.pos / (float) s.dur), ll);
        }
        String when = finished ? "Watched" : going ? IptvActivity.shortLeft(s.dur - s.pos) + " left" : e.secs > 0 ? IptvActivity.shortLeft(e.secs * 1000L) : "";
        TextView t = text(c, when, 11, 0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(px(c, 6), 0, 0, 0);
        foot.addView(t);
        ((TextView) words.getChildAt(0)).setText("EPISODE " + e.num);
        ((TextView) words.getChildAt(1)).setText(IptvStore.episodeName(e.title, seriesName, e.num));
        ((TextView) words.getChildAt(2)).setText(e.plot.isEmpty() ? " " : e.plot);
        card.setOnClickListener(v -> press.run());
    }

    // ---- moving the selector on a long page ---------------------------------------------------------------

    /**
     * Which of `rects` (each {left, top, right, bottom}, in one page's own coordinates) a direction key moves to
     * from `src`, or -1 when there is none that way. The same rules as Android's own focus search (a thing in line
     * with the selected one comes first, then the nearest), with one difference: the distance is counted in longs.
     * Android squares it in an int, so on a page over about 12,850 px long a thing that far away came out "nearer"
     * than the one just below: one press of Down on Encore's top row jumped to the last section.
     */
    static int nextInDirection(int[] src, java.util.List<int[]> rects, int direction) {
        int best = -1;
        for (int i = 0; i < rects.size(); i++) {
            int[] r = rects.get(i);
            if (!candidate(src, r, direction)) continue;
            if (best < 0 || better(direction, src, r, rects.get(best))) best = i;
        }
        return best;
    }

    /**
     * As nextInDirection, for a page whose bar is pinned above its scrolling part. Up or Down from a thing in the
     * scrolling part (`fromBody`) stays in it while anything there lies that way: a row scrolled off the top is
     * measured above the bar, so the bar's buttons used to win and Up jumped to them instead of the row above.
     * The bar (the entries of `inBody` that are false) is reached only from the first row.
     */
    static int nextKeepingToBody(int[] src, boolean fromBody, java.util.List<int[]> rects,
                                 java.util.List<Boolean> inBody, int direction) {
        if (!fromBody || across(direction)) return nextInDirection(src, rects, direction);
        java.util.List<int[]> body = new java.util.ArrayList<>();
        java.util.List<Integer> at = new java.util.ArrayList<>();
        for (int i = 0; i < rects.size(); i++) {
            if (!inBody.get(i)) continue;
            body.add(rects.get(i));
            at.add(i);
        }
        int i = nextInDirection(src, body, direction);
        return i >= 0 ? at.get(i) : nextInDirection(src, rects, direction);
    }

    private static boolean across(int d) {
        return d == View.FOCUS_LEFT || d == View.FOCUS_RIGHT;
    }

    /** Lies that way from the selected thing (rects are {left, top, right, bottom}). */
    private static boolean candidate(int[] s, int[] d, int dir) {
        switch (dir) {
            case View.FOCUS_LEFT:
                return (s[2] > d[2] || s[0] >= d[2]) && s[0] > d[0];
            case View.FOCUS_RIGHT:
                return (s[0] < d[0] || s[2] <= d[0]) && s[2] < d[2];
            case View.FOCUS_UP:
                return (s[3] > d[3] || s[1] >= d[3]) && s[1] > d[1];
            case View.FOCUS_DOWN:
                return (s[1] < d[1] || s[3] <= d[1]) && s[3] < d[3];
            default:
                return false;
        }
    }

    /** In line with the selected thing: overlapping it across the direction of travel. */
    private static boolean inBeam(int dir, int[] s, int[] d) {
        return across(dir) ? d[3] >= s[1] && d[1] <= s[3] : d[2] >= s[0] && d[0] <= s[2];
    }

    /** Wholly beyond the selected thing's leading edge. */
    private static boolean beyond(int dir, int[] s, int[] d) {
        switch (dir) {
            case View.FOCUS_LEFT:
                return s[0] >= d[2];
            case View.FOCUS_RIGHT:
                return s[2] <= d[0];
            case View.FOCUS_UP:
                return s[1] >= d[3];
            default:
                return s[3] <= d[1];
        }
    }

    private static long gap(int dir, int[] s, int[] d) {
        long g = dir == View.FOCUS_LEFT ? s[0] - d[2] : dir == View.FOCUS_RIGHT ? d[0] - s[2]
                : dir == View.FOCUS_UP ? s[1] - d[3] : d[1] - s[3];
        return Math.max(0, g);
    }

    private static long farEdge(int dir, int[] s, int[] d) {
        long g = dir == View.FOCUS_LEFT ? s[0] - d[0] : dir == View.FOCUS_RIGHT ? d[2] - s[2]
                : dir == View.FOCUS_UP ? s[1] - d[1] : d[3] - s[3];
        return Math.max(1, g);
    }

    private static long sideways(int dir, int[] s, int[] d) {
        return across(dir) ? Math.abs((s[1] + (s[3] - s[1]) / 2L) - (d[1] + (d[3] - d[1]) / 2L))
                : Math.abs((s[0] + (s[2] - s[0]) / 2L) - (d[0] + (d[2] - d[0]) / 2L));
    }

    private static boolean beamBeats(int dir, int[] s, int[] r1, int[] r2) {
        boolean in1 = inBeam(dir, s, r1), in2 = inBeam(dir, s, r2);
        if (in2 || !in1) return false;
        if (!beyond(dir, s, r2)) return true;
        if (across(dir)) return true;
        return gap(dir, s, r1) < farEdge(dir, s, r2);
    }

    private static boolean better(int dir, int[] s, int[] r1, int[] r2) {
        if (beamBeats(dir, s, r1, r2)) return true;
        if (beamBeats(dir, s, r2, r1)) return false;
        long g1 = gap(dir, s, r1), g2 = gap(dir, s, r2), m1 = sideways(dir, s, r1), m2 = sideways(dir, s, r2);
        return 13 * g1 * g1 + m1 * m1 < 13 * g2 * g2 + m2 * m2;
    }

    /**
     * Where the selector goes when a page is drawn again: in `now` (the keys of the new page's selectable things,
     * in page order), the thing that was selected (`want`, at `oldAt` in `oldKeys`). Of several with the same key
     * (two "All 20" cards), the same one counting from the top. When `oldKeys` is null (a place remembered from
     * another page), the one nearest `oldAt`. When it is gone, the place beside its nearest neighbour on the old page
     * that is still there, so the selector never lands far from where it was. -1: nothing to go to.
     */
    static int restoreAt(java.util.List<String> oldKeys, int oldAt, String want, java.util.List<String> now) {
        if (now.isEmpty()) return -1;
        int at = find(oldKeys, oldAt, want, now);
        if (at >= 0 || oldAt < 0) return at;
        if (oldKeys != null && oldAt < oldKeys.size()) {
            // Gone (or its words changed: "Watchlist 5" is now "Watchlist 6"): placed by its nearest neighbour still
            // here, as far from that neighbour as it was. Of two as near, the one before it: then the thing that
            // took its place is chosen.
            for (int d = 1; d < Math.min(oldKeys.size(), 40); d++) {         // a near one, or none
                if (oldAt - d >= 0 && (at = find(oldKeys, oldAt - d, oldKeys.get(oldAt - d), now)) >= 0)
                    return Math.min(now.size() - 1, at + d);
                if (oldAt + d < oldKeys.size() && (at = find(oldKeys, oldAt + d, oldKeys.get(oldAt + d), now)) >= 0)
                    return Math.max(0, at - d);
            }
        }
        return Math.min(now.size() - 1, oldAt);
    }

    /** The thing with key `want` in `now` (see restoreAt), or -1. */
    private static int find(java.util.List<String> oldKeys, int oldAt, String want, java.util.List<String> now) {
        if (want == null) return -1;
        if (oldKeys != null && oldAt >= 0 && oldAt < oldKeys.size()) {
            int nth = 0;
            for (int i = 0; i < oldAt; i++) if (want.equals(oldKeys.get(i))) nth++;
            int last = -1;
            for (int i = 0; i < now.size(); i++) {
                if (!want.equals(now.get(i))) continue;
                if (nth-- == 0) return i;
                last = i;
            }
            return last;
        }
        int best = -1;
        for (int i = 0; i < now.size(); i++)
            if (want.equals(now.get(i)) && (best < 0 || Math.abs(i - oldAt) < Math.abs(best - oldAt))) best = i;
        return best;
    }

    /**
     * A list as drawn again after the viewer marked some of its titles (`held`, by id): each held title that
     * `before` showed and `now` has lost (watched and so hidden, taken off the watchlist) is put back at its old
     * place, so nothing leaves the row under the selector. A held title `now` still has but somewhere else (a
     * list newest change first moved it to the front) goes back to its old place too. New titles in `now` stay
     * where they are.
     */
    static java.util.List<String[]> keepPlaces(java.util.List<String[]> before, java.util.List<String[]> now, java.util.Set<String> held) {
        if (before == null || now == null || held == null || held.isEmpty()) return now;
        java.util.Set<String> wasShown = new java.util.HashSet<>();
        for (String[] t : before) if (t != null && t.length > 3 && held.contains(t[3])) wasShown.add(t[3]);
        if (wasShown.isEmpty()) return now;
        // The held titles are taken out (their fresh copies kept), then each put back at its old place, in order.
        java.util.Map<String, String[]> fresh = new java.util.HashMap<>();
        java.util.List<String[]> out = new java.util.ArrayList<>(now.size() + wasShown.size());
        for (String[] t : now) {
            if (t != null && t.length > 3 && wasShown.contains(t[3])) fresh.put(t[3], t);
            else out.add(t);
        }
        java.util.Set<String> placed = new java.util.HashSet<>();
        for (int i = 0; i < before.size(); i++) {
            String[] t = before.get(i);
            if (t == null || t.length < 4 || !wasShown.contains(t[3]) || !placed.add(t[3])) continue;
            String[] keep = fresh.containsKey(t[3]) ? fresh.get(t[3]) : t;     // the fresh copy when it is still there
            out.add(Math.min(i, out.size()), keep);
        }
        return out.equals(now) ? now : out;               // unchanged: the very same list, as before
    }

    /**
     * Which titles to look up ahead of time, and when (pure scheduling; the caller does the asking). Two kinds:
     * the picture the viewer has just stopped on (`want`: one slot, the newest replaces the older, done first and
     * without waiting), and the quiet warm-up while nothing is pressed (`idle`: a queue, one step at most every
     * `gapMs`). One step at a time in all; nothing at all while backed off (Wikidata said "too many").
     */
    static final class Warmer<T> {
        private final long gapMs;
        private String wantKey;
        private T wantItem;
        private final java.util.LinkedHashMap<String, T> idle = new java.util.LinkedHashMap<>();
        private String running;
        private boolean runningIdle;
        private T runningItem;
        private long nextIdleAt, quietUntil;
        /** Counts stopIdle and clear calls: a warm-up step that started before one is not queued again after it. */
        private int idleStops, runningStops;

        Warmer(long gapMs) {
            this.gapMs = gapMs;
        }

        /** The selected title: it goes before everything, and replaces the one wanted before it. */
        synchronized void want(String key, T item) {
            wantKey = key;
            wantItem = item;
        }

        /** A title for the quiet warm-up, once, after those already waiting; at most `most` wait. */
        synchronized void addIdle(String key, T item, int most) {
            if (key == null || idle.containsKey(key) || idle.size() >= most || key.equals(running)) return;
            idle.put(key, item);
        }

        /** A key was pressed or the page went: the quiet warm-up stops (the selected title is still done). */
        synchronized void stopIdle() {
            idle.clear();
            idleStops++;
        }

        /** Everything forgotten (the page closed). A step running now still ends, but nothing follows it. */
        synchronized void clear() {
            idle.clear();
            idleStops++;
            wantKey = null;
            wantItem = null;
        }

        /** Asked too often: nothing starts for `ms`. */
        synchronized void backOff(long now, long ms) {
            quietUntil = Math.max(quietUntil, now + ms);
        }

        /** {key, item} of the step to do now, or null (one is running, backed off, too soon, or nothing waits). */
        synchronized Object[] take(long now) {
            if (running != null || now < quietUntil) return null;
            if (wantKey != null) {
                running = wantKey;
                runningIdle = false;
                runningItem = wantItem;
                return new Object[]{wantKey, wantItem};
            }
            if (idle.isEmpty() || now < nextIdleAt) return null;
            java.util.Map.Entry<String, T> e = idle.entrySet().iterator().next();
            idle.remove(e.getKey());
            running = e.getKey();
            runningIdle = true;
            runningItem = e.getValue();
            runningStops = idleStops;
            return new Object[]{e.getKey(), e.getValue()};
        }

        /**
         * The step taken has ended; `more` when that title has another step to do. A selected title keeps its slot
         * for it unless a newer one took the slot meanwhile; a warm-up title goes back to the head of the queue,
         * unless the warm-up was stopped while it ran (a key was pressed: it used to carry on with this one title).
         */
        synchronized void done(long now, boolean more) {
            if (running == null) return;
            if (runningIdle) {
                nextIdleAt = now + gapMs;
                if (more && runningStops == idleStops) {
                    java.util.LinkedHashMap<String, T> again = new java.util.LinkedHashMap<>();
                    again.put(running, runningItem);
                    again.putAll(idle);
                    idle.clear();
                    idle.putAll(again);
                }
            } else if (!more && running.equals(wantKey)) {
                wantKey = null;
                wantItem = null;
            }
            running = null;
            runningItem = null;
        }

        /** How long until a step could start (0: now), or -1 when nothing waits. */
        synchronized long waitMs(long now) {
            if (wantKey == null && idle.isEmpty()) return -1;
            long at = Math.max(quietUntil, wantKey != null ? now : Math.max(now, nextIdleAt));
            return Math.max(0, at - now);
        }

        synchronized boolean busy() {
            return running != null;
        }
    }

    // ---- the section bar's glass capsule ------------------------------------------------------------------

    /** How stiff the capsule's edges spring when it moves: the edge in front (leading) arrives first. */
    static final float LEADING_STIFFNESS = 900f, TRAILING_STIFFNESS = 320f;

    /** {left edge's stiffness, right edge's} for a move to the right (`toRight`) or to the left. */
    static float[] edgeStiffness(boolean toRight) {
        return toRight ? new float[]{TRAILING_STIFFNESS, LEADING_STIFFNESS} : new float[]{LEADING_STIFFNESS, TRAILING_STIFFNESS};
    }

    /**
     * One frosted capsule drawn behind a row of pills (Encore's section bar), as a background of the row: a
     * translucent white body, a soft highlight across its top half and a thin bright rim; no blur, so it costs a
     * few rounded rectangles a frame on the stick. It slides between pills on springs, its leading edge first and
     * the trailing one catching up, so for a moment it stretches across the way it went. `lift` (0 resting, 1 the
     * bar has the selector) makes it a little bigger and brighter: then it is the selector itself.
     */
    static final class GlassCapsule extends android.graphics.drawable.Drawable {
        private final float grow, rimW;
        private float left, right, top, bottom, lift;
        private boolean placed;
        private final android.graphics.Paint body = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                shine = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                rim = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),
                shade = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private final androidx.dynamicanimation.animation.SpringAnimation springL, springR, springLift;
        private final android.graphics.LinearGradient shineShader = new android.graphics.LinearGradient(0, 0, 0, 1,
                0x55FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP);
        private final android.graphics.Matrix shineAt = new android.graphics.Matrix();

        GlassCapsule(Context c) {
            grow = px(c, 3);
            rimW = Math.max(1, px(c, 1));
            rim.setStyle(android.graphics.Paint.Style.STROKE);
            rim.setStrokeWidth(rimW);
            shade.setColor(0x26000000);
            springL = spring(new Edge("left") {
                @Override public float getValue(GlassCapsule g) { return g.left; }
                @Override public void setValue(GlassCapsule g, float v) { g.left = v; g.invalidateSelf(); }
            });
            springR = spring(new Edge("right") {
                @Override public float getValue(GlassCapsule g) { return g.right; }
                @Override public void setValue(GlassCapsule g, float v) { g.right = v; g.invalidateSelf(); }
            });
            springLift = spring(new Edge("lift") {
                @Override public float getValue(GlassCapsule g) { return g.lift * 100f; }
                @Override public void setValue(GlassCapsule g, float v) { g.lift = v / 100f; g.invalidateSelf(); }
            });
            springLift.getSpring().setStiffness(600f).setDampingRatio(0.7f);
        }

        private abstract static class Edge extends androidx.dynamicanimation.animation.FloatPropertyCompat<GlassCapsule> {
            Edge(String name) {
                super(name);
            }
        }

        private androidx.dynamicanimation.animation.SpringAnimation spring(Edge e) {
            androidx.dynamicanimation.animation.SpringAnimation s = new androidx.dynamicanimation.animation.SpringAnimation(this, e);
            s.setSpring(new androidx.dynamicanimation.animation.SpringForce().setDampingRatio(0.82f));
            s.setMinimumVisibleChange(androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS);
            return s;
        }

        /** Goes to pill `v` (a child of the row it is drawn behind); `lifted` while the bar has the selector. */
        void moveTo(View v, boolean lifted) {
            if (v == null || v.getWidth() == 0) return;
            top = v.getTop();
            bottom = v.getBottom();
            float l = v.getLeft(), rr = v.getRight();
            if (!placed) {                       // the first time it is simply there
                placed = true;
                left = l;
                right = rr;
                lift = lifted ? 1f : 0f;
                invalidateSelf();
                return;
            }
            if (l != springTarget(springL, left) || rr != springTarget(springR, right)) {
                float[] k = edgeStiffness(l > left);
                springL.getSpring().setStiffness(k[0]);
                springR.getSpring().setStiffness(k[1]);
                springL.animateToFinalPosition(l);
                springR.animateToFinalPosition(rr);
            }
            springLift.animateToFinalPosition(lifted ? 100f : 0f);
            invalidateSelf();
        }

        private static float springTarget(androidx.dynamicanimation.animation.SpringAnimation s, float now) {
            return s.isRunning() && s.getSpring() != null ? s.getSpring().getFinalPosition() : now;
        }

        /** Placed already (the first moveTo found its pill laid out). */
        boolean placed() {
            return placed;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            if (!placed || right <= left) return;
            float g = grow * lift;
            // Grown, but never past the row's own edges (the row is drawn as a layer, which would cut it off).
            android.graphics.Rect b = getBounds();
            r.set(Math.max(b.left, left - g), top - g * 0.6f, Math.min(b.right, right + g), bottom + g * 0.6f);
            float rad = r.height() / 2f;
            // A faint shade a little below: the capsule sits on the page rather than in it.
            r.offset(0, rimW * 1.5f);
            c.drawRoundRect(r, rad, rad, shade);
            r.offset(0, -rimW * 1.5f);
            body.setColor(blend(0x2EFFFFFF, 0x52FFFFFF, lift));
            c.drawRoundRect(r, rad, rad, body);
            // The highlight across the top half, as light catching curved glass.
            // One unit gradient, moved and stretched to the capsule each frame: nothing is allocated while it lifts.
            shineAt.setScale(1f, r.height() * 0.6f);
            shineAt.postTranslate(0, r.top);
            shineShader.setLocalMatrix(shineAt);
            shine.setShader(shineShader);
            c.drawRoundRect(r, rad, rad, shine);
            r.inset(rimW / 2f, rimW / 2f);
            rim.setColor(blend(0x66FFFFFF, 0xE6FFFFFF, lift));
            c.drawRoundRect(r, rad, rad, rim);
        }

        private static int blend(int x, int y, float t) {
            t = Math.max(0f, Math.min(1f, t));
            int a = (int) (((x >>> 24) & 0xFF) + (((y >>> 24) & 0xFF) - ((x >>> 24) & 0xFF)) * t);
            return (a << 24) | (x & 0x00FFFFFF);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
