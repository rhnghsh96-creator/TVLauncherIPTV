package com.gathin.tvhome;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.text.Layout;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Looks over whatever screen is showing for the faults a person would otherwise have to spot on the TV:
 * words cut off or broken in the middle, a selected button whose rim would be cut by the box it sits in,
 * labels lying on top of each other, and text too small to read from a sofa. It only reads the screen and
 * writes what it finds to the log (tag UiAudit); it changes nothing.
 *
 * From a computer: adb shell am broadcast -a com.gathin.tvhome.AUDIT, then adb logcat -d -s UiAudit.
 */
final class UiAudit {

    static final String ACTION = "com.gathin.tvhome.AUDIT";
    private static final String TAG = "UiAudit";
    /** How far a selected thing grows past its own box on each side, as a part of its size. */
    private static final float GROW = 0.04f;

    private UiAudit() {
    }

    /** A receiver for an activity to register while it is in front: on the broadcast, its screen is looked over. */
    private static final java.util.Map<Activity, BroadcastReceiver> watching = new java.util.WeakHashMap<>();

    /** Call from an activity's onCreate: from then on a broadcast looks its screen over, while it is the one in front. */
    static void attach(final Activity a) {
        NavSound.attach(a);                 // every screen that is checked also ticks as the selector moves
        listenForKeys(a);                   // ... and tells NavSound which key moved it
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (!a.hasWindowFocus()) return;
                String note = i.getStringExtra("at");
                run(a.getWindow().getDecorView(), a.getClass().getSimpleName() + (note == null ? "" : " " + note),
                        i.getBooleanExtra("stress", false));
            }
        };
        try {
            // Only a sender holding DUMP (the adb shell has it, no app does) can ask: the audit writes the screen's words to the log.
            a.registerReceiver(r, new android.content.IntentFilter(ACTION), "android.permission.DUMP", null);
            watching.put(a, r);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Wraps the window's callback so every key going down is seen first: a D-pad or OK key tells NavSound that a
     * focus move that follows was the person's. Everything is passed on unchanged; any failure leaves the window alone.
     */
    private static void listenForKeys(Activity a) {
        try {
            final android.view.Window w = a.getWindow();
            final android.view.Window.Callback inner = w.getCallback();
            if (inner == null || inner instanceof KeyWatch) return;     // already wrapped
            w.setCallback(new KeyWatch(inner));
        } catch (Throwable ignored) {
        }
    }

    /**
     * The window's own callback with one addition: a key going down is shown to NavSound first. Every method hands
     * straight on to the callback it wraps, so nothing else about the window changes.
     */
    private static final class KeyWatch implements android.view.Window.Callback {
        private final android.view.Window.Callback in;

        KeyWatch(android.view.Window.Callback in) {
            this.in = in;
        }

        @Override
        public boolean dispatchKeyEvent(android.view.KeyEvent e) {
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN && NavSound.movesFocus(e.getKeyCode())) NavSound.keyPressed();
            return in.dispatchKeyEvent(e);
        }

        @Override
        public boolean dispatchKeyShortcutEvent(android.view.KeyEvent e) {
            return in.dispatchKeyShortcutEvent(e);
        }

        @Override
        public boolean dispatchTouchEvent(android.view.MotionEvent e) {
            return in.dispatchTouchEvent(e);
        }

        @Override
        public boolean dispatchTrackballEvent(android.view.MotionEvent e) {
            return in.dispatchTrackballEvent(e);
        }

        @Override
        public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
            return in.dispatchGenericMotionEvent(e);
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(android.view.accessibility.AccessibilityEvent e) {
            return in.dispatchPopulateAccessibilityEvent(e);
        }

        @Override
        public android.view.View onCreatePanelView(int featureId) {
            return in.onCreatePanelView(featureId);
        }

        @Override
        public boolean onCreatePanelMenu(int featureId, android.view.Menu menu) {
            return in.onCreatePanelMenu(featureId, menu);
        }

        @Override
        public boolean onPreparePanel(int featureId, android.view.View view, android.view.Menu menu) {
            return in.onPreparePanel(featureId, view, menu);
        }

        @Override
        public boolean onMenuOpened(int featureId, android.view.Menu menu) {
            return in.onMenuOpened(featureId, menu);
        }

        @Override
        public boolean onMenuItemSelected(int featureId, android.view.MenuItem item) {
            return in.onMenuItemSelected(featureId, item);
        }

        @Override
        public void onWindowAttributesChanged(android.view.WindowManager.LayoutParams attrs) {
            in.onWindowAttributesChanged(attrs);
        }

        @Override
        public void onContentChanged() {
            in.onContentChanged();
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            in.onWindowFocusChanged(hasFocus);
        }

        @Override
        public void onAttachedToWindow() {
            in.onAttachedToWindow();
        }

        @Override
        public void onDetachedFromWindow() {
            in.onDetachedFromWindow();
        }

        @Override
        public void onPanelClosed(int featureId, android.view.Menu menu) {
            in.onPanelClosed(featureId, menu);
        }

        @Override
        public boolean onSearchRequested() {
            return in.onSearchRequested();
        }

        @Override
        public boolean onSearchRequested(android.view.SearchEvent searchEvent) {
            return in.onSearchRequested(searchEvent);
        }

        @Override
        public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback callback) {
            return in.onWindowStartingActionMode(callback);
        }

        @Override
        public android.view.ActionMode onWindowStartingActionMode(android.view.ActionMode.Callback callback, int type) {
            return in.onWindowStartingActionMode(callback, type);
        }

        @Override
        public void onActionModeStarted(android.view.ActionMode mode) {
            in.onActionModeStarted(mode);
        }

        @Override
        public void onActionModeFinished(android.view.ActionMode mode) {
            in.onActionModeFinished(mode);
        }

        @Override
        public void onProvideKeyboardShortcuts(java.util.List<android.view.KeyboardShortcutGroup> data, android.view.Menu menu, int deviceId) {
            in.onProvideKeyboardShortcuts(data, menu, deviceId);
        }

        @Override
        @android.annotation.TargetApi(26)
        public void onPointerCaptureChanged(boolean hasCapture) {
            in.onPointerCaptureChanged(hasCapture);
        }
    }

    /** Call from the activity's onDestroy. */
    static void detach(Activity a) {
        BroadcastReceiver r = watching.remove(a);
        try {
            if (r != null) a.unregisterReceiver(r);
        } catch (Throwable ignored) {
        }
    }

    static int run(View root, String where) {
        return run(root, where, false);
    }

    /**
     * `stress`: also asks, without changing anything, whether each fixed-width one-line label would still fit if its
     * text were 30% larger (a longer language, a larger font): `--ez stress true` on the broadcast.
     */
    static int run(View root, String where, boolean stress) {
        Set<String> found = new LinkedHashSet<>();
        List<TextView> texts = new ArrayList<>();
        float sp = root.getResources().getDisplayMetrics().scaledDensity;
        selectable = 0;
        stressing = stress;
        squeezed = 0;
        pictures.clear();
        buttons.clear();
        boxes.clear();
        long t0 = System.nanoTime();
        // It runs on the main thread, so it must stay short on any page: past the limit the walk stops and says so.
        // (It used to compare every text with every text, each time climbing both up to the window: on Prelude's
        // news page that froze the screen and never finished.)
        deadline = t0 + LIMIT_NS;
        walk(root, root, 1f, found, texts, sp);
        if (System.nanoTime() > deadline) found.add("CHECK STOPPED EARLY  (the page is too big to look over in time)");
        overPictures(root, found);
        overlaps(texts, found);
        safeArea(root, texts, found);
        boxOverText(texts, found);
        // A screen with things to select and the selector on none of them: the remote would seem dead.
        if (selectable > 0 && root.hasWindowFocus() && root.findFocus() == null) found.add("NOTHING IS SELECTED  (" + selectable + " things could be)");
        Log.i(TAG, "== " + where + ": " + found.size() + " finding" + (found.size() == 1 ? "" : "s")
                + "  (" + (System.nanoTime() - t0) / 1_000_000 + " ms)");
        int n = 0;
        for (String f : found) {
            if (n++ >= 60) break;
            Log.i(TAG, "   " + f);
        }
        return found.size();
    }

    private static int selectable;
    /** How long the walk over the views may take, and when it must stop. */
    private static final long LIMIT_NS = 600_000_000L;
    private static long deadline;
    private static final List<View> pictures = new ArrayList<>(), buttons = new ArrayList<>();
    /** Views that paint a background of their own (for BOX OVER TEXT), and whether this run asks the 130% question. */
    private static final List<View> boxes = new ArrayList<>();
    private static boolean stressing;
    private static int squeezed;

    /**
     * The jump recorder. Called with every key an activity gets: after a direction key it compares where the
     * selector was with where it is now, in the page's own terms (so a scroll does not count), and writes one line
     * to the log (tag FocusWalk) when the move was not a step: against the key, a row away on Left or Right, more
     * than most of a screen on Up or Down, or onto nothing. Reading the log then says exactly which jump it was.
     */
    static void move(final Activity a, android.view.KeyEvent e, final boolean words) {
        if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return;
        final int key = e.getKeyCode();
        if (key < android.view.KeyEvent.KEYCODE_DPAD_UP || key > android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return;
        final View was = a.getCurrentFocus();
        if (was == null) return;
        final String from = label(was, words);
        was.post(() -> {
            View now = a.getCurrentFocus();
            String k = key == android.view.KeyEvent.KEYCODE_DPAD_UP ? "UP" : key == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? "DOWN"
                    : key == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? "LEFT" : "RIGHT";
            if (now == was) return;
            if (now == null) {
                Log.w("FocusWalk", k + " from " + from + ": nothing is selected now");
                return;
            }
            if (!was.isAttachedToWindow()) {
                Log.w("FocusWalk", k + " from " + from + " (now gone from the page) to " + label(now, words));
                return;
            }
            int[] p0 = new int[2], p1 = new int[2];
            was.getLocationOnScreen(p0);
            now.getLocationOnScreen(p1);
            int dx = p1[0] + now.getWidth() / 2 - p0[0] - was.getWidth() / 2, dy = p1[1] + now.getHeight() / 2 - p0[1] - was.getHeight() / 2;
            int h = a.getResources().getDisplayMetrics().heightPixels;
            boolean vertical = key == android.view.KeyEvent.KEYCODE_DPAD_UP || key == android.view.KeyEvent.KEYCODE_DPAD_DOWN;
            int along = key == android.view.KeyEvent.KEYCODE_DPAD_UP ? -dy : key == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? dy
                    : key == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? -dx : dx;
            boolean odd = along < 0 || (vertical ? along > h * 0.7f : Math.abs(dy) > h * 0.25f);
            if (odd) Log.w("FocusWalk", k + " jumped " + dx + "," + dy + " px: " + from + " -> " + label(now, words));
        });
    }

    /**
     * What the jump recorder calls a view: its words, or only its kind when `words` is false (a screen that shows
     * the account) or when it is, or holds, a box someone types in. Nothing typed is ever written to the log.
     */
    private static String label(View v, boolean words) {
        if (!words || typed(v)) return v.getClass().getSimpleName();
        return name(v);
    }

    private static boolean typed(View v) {
        if (v instanceof android.widget.EditText) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (typed(g.getChildAt(i))) return true;
        }
        return false;
    }

    private static boolean inside(View v, View of) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (p == of) return true;
        return false;
    }

    /** A selectable thing lying over a picture it is no part of (a row that slid under a poster, say). */
    private static void overPictures(View root, Set<String> found) {
        long screen = (long) root.getWidth() * root.getHeight();
        // Each box and pane is read once; the costly checks (climbing the views) only for boxes that overlap.
        List<Rect> pics = new ArrayList<>();
        List<String> picPane = new ArrayList<>();
        for (View p : pictures) {
            Rect b = new Rect();
            boolean on = p.getGlobalVisibleRect(b) && (long) b.width() * b.height() <= screen * 0.4;   // a wallpaper lies under everything
            pics.add(on ? b : null);
            picPane.add(on ? pane(p) : "");
        }
        Rect a = new Rect();
        for (View f : buttons) {
            if (!f.getGlobalVisibleRect(a)) continue;
            String fp = pane(f);
            for (int i = 0; i < pictures.size(); i++) {
                Rect b = pics.get(i);
                if (b == null) continue;
                int w = Math.min(a.right, b.right) - Math.max(a.left, b.left), h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
                if (w <= 6 || h <= 6 || (long) w * h <= (long) a.width() * a.height() * 0.15) continue;
                View p = pictures.get(i);
                if (!fp.isEmpty() && !fp.equals(picPane.get(i))) continue;      // a pane over the home screen: the picture is behind it
                if (p == f || inside(p, f) || inside(f, p) || covered(f, p)) continue;
                if (f.getParent() == p.getParent() && f.getParent() instanceof android.widget.FrameLayout) continue;   // stacked on purpose
                found.add("BUTTON OVER A PICTURE  " + name(f));
                break;
            }
        }
    }

    private static boolean scroller(Object v) {
        return v instanceof ScrollView || v instanceof HorizontalScrollView || (v != null && v.getClass().getName().contains("RecyclerView"));
    }

    private static String name(View v) {
        if (v instanceof TextView) return "“" + clip(((TextView) v).getText()) + "”";
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                String inner = name(g.getChildAt(i));
                if (inner.startsWith("“") && inner.length() > 2) return inner;
            }
        }
        return v.getClass().getSimpleName();
    }

    private static String clip(CharSequence s) {
        String t = s.toString().replace('\n', ' ').trim();
        return t.length() > 34 ? t.substring(0, 34) + "…" : t;
    }

    private static void walk(View root, View v, float alpha, Set<String> found, List<TextView> texts, float sp) {
        if (v.getVisibility() != View.VISIBLE || System.nanoTime() > deadline) return;
        alpha *= v.getAlpha();
        if (alpha < 0.1f || v.getWidth() == 0 || v.getHeight() == 0) return;
        Rect seen = new Rect();
        boolean onScreen = v.getGlobalVisibleRect(seen) && seen.width() > 2 && seen.height() > 2;
        if (onScreen && squeezed < 12 && isSqueezed(v)) {
            squeezed++;
            found.add("SQUEEZED  " + name(v) + "  (" + v.getClass().getSimpleName() + " was given less room than it asked for)");
        }
        if (onScreen && boxes.size() < 300 && paintsBox(v)) boxes.add(v);
        if (v instanceof TextView && onScreen) text((TextView) v, found, texts, sp);
        if (v.isFocusable() && onScreen && !scroller(v)) {
            selectable++;
            buttons.add(v);
        }
        if (v instanceof android.widget.ImageView && onScreen && ((android.widget.ImageView) v).getDrawable() != null && !v.isFocusable()) pictures.add(v);
        if (v.isFocusable() && onScreen && !(v instanceof android.widget.EditText) && !scroller(v)) rim(v, found);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(root, g.getChildAt(i), alpha, found, texts, sp);
        }
    }

    /**
     * The parent gave this view less room than it asked for (MEASURED_STATE_TOO_SMALL). A label that ends in "…" by
     * design, or one a page has tagged, is not a finding.
     */
    private static boolean isSqueezed(View v) {
        if (((v.getMeasuredWidthAndState() | v.getMeasuredHeightAndState()) & View.MEASURED_STATE_TOO_SMALL) == 0) return false;
        if (v instanceof TextView && ((TextView) v).getEllipsize() != null) return false;
        return pane(v).isEmpty();
    }

    /** A view that paints its own solid-ish background (a card, a pill, a bar): see BOX OVER TEXT. */
    private static boolean paintsBox(View v) {
        if (v instanceof TextView && v.getBackground() == null) return false;
        return backAlpha(v) >= 0x60;
    }

    /** The alpha (0-255) of a view's own colour background, or 0 when it has none or is a picture. */
    private static int backAlpha(View v) {
        android.graphics.drawable.Drawable d = v.getBackground();
        if (d == null) return 0;
        if (d instanceof Ui.Lit) return 255;
        if (d instanceof android.graphics.drawable.ColorDrawable) return ((android.graphics.drawable.ColorDrawable) d).getColor() >>> 24;
        if (d instanceof android.graphics.drawable.GradientDrawable) {
            android.graphics.drawable.GradientDrawable g = (android.graphics.drawable.GradientDrawable) d;
            int[] cs = g.getColors();
            if (cs != null && cs.length > 0) return cs[0] >>> 24;
            if (g.getColor() != null) return g.getColor().getDefaultColor() >>> 24;
        }
        return 0;
    }

    /** True when `a` is drawn after `b` (so over it): at the point where their branches part, a's branch comes later. */
    private static boolean drawnAbove(View a, View b) {
        List<View> up = new ArrayList<>();
        for (View v = a; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) up.add(v);
        View lower = b;
        for (View v = b; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            int at = up.indexOf(v);
            if (at > 0) {
                if (!(v instanceof ViewGroup)) return false;
                ViewGroup g = (ViewGroup) v;
                return g.indexOfChild(up.get(at - 1)) > g.indexOfChild(lower);
            }
            lower = v;
        }
        return false;
    }

    private static boolean scrolled(View v) {
        for (ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) if (scroller(p)) return true;
        return false;
    }

    private static final int SAFE_SIDE_DP = 48, SAFE_TOP_DP = 27;

    /**
     * Words and selectable things outside the TV's safe area (48 dp at the sides, 27 dp at the top and bottom). Only
     * things shown whole and not inside a scrolling list (which slides under the edge by design); a page tags what is
     * meant to reach the edge (a wallpaper, a clock) with PANE.
     */
    private static void safeArea(View root, List<TextView> texts, Set<String> found) {
        float d = root.getResources().getDisplayMetrics().density;
        int sx = Math.round(SAFE_SIDE_DP * d), sy = Math.round(SAFE_TOP_DP * d), W = root.getWidth(), H = root.getHeight();
        if (W <= 0 || H <= 0) return;
        int hits = 0;
        for (TextView t : texts) {
            if (hits >= 12 || System.nanoTime() > deadline) break;
            Rect ink = inkBox(t);
            if (ink.isEmpty() || scrolled(t) || !pane(t).isEmpty()) continue;
            String side = ink.left < sx ? "left" : ink.right > W - sx ? "right" : ink.top < sy ? "top" : ink.bottom > H - sy ? "bottom" : null;
            if (side == null) continue;
            hits++;
            found.add("OUTSIDE SAFE AREA  " + name(t) + "  (" + side + ")");
        }
        Rect r = new Rect();
        for (View b : buttons) {
            if (hits >= 12 || System.nanoTime() > deadline) break;
            if (b instanceof TextView || scrolled(b) || !pane(b).isEmpty() || !b.getGlobalVisibleRect(r)) continue;
            if (r.width() != b.getWidth() || r.height() != b.getHeight()) continue;       // partly hidden: not whole
            if (r.width() > W * 0.9f || r.height() > H * 0.9f) continue;                  // a whole layer, not a button
            String side = r.left < sx ? "left" : r.right > W - sx ? "right" : r.top < sy ? "top" : r.bottom > H - sy ? "bottom" : null;
            if (side == null) continue;
            hits++;
            found.add("OUTSIDE SAFE AREA  " + name(b) + "  (" + side + ")");
        }
    }

    /**
     * A view with a background of its own lying over words it is no part of (not their parent or child), drawn after
     * them: the words are hidden or dimmed. A whole layer over a page (a sheet, a pane) is not a box.
     */
    private static void boxOverText(List<TextView> texts, Set<String> found) {
        int hits = 0;
        Rect r = new Rect();
        for (TextView t : texts) {
            if (hits >= 12 || System.nanoTime() > deadline) break;
            Rect ink = inkBox(t);
            if (ink.isEmpty()) continue;
            String tp = pane(t);
            for (View b : boxes) {
                if (b == t || !b.getGlobalVisibleRect(r)) continue;
                int w = Math.min(ink.right, r.right) - Math.max(ink.left, r.left), h = Math.min(ink.bottom, r.bottom) - Math.max(ink.top, r.top);
                if (w <= 6 || h <= 6) continue;
                if (inside(t, b) || inside(b, t)) continue;
                String bp = pane(b);
                if (!tp.isEmpty() || !bp.isEmpty()) { if (!tp.equals(bp)) continue; }       // different panes: one is behind the other
                if (!drawnAbove(b, t) || covered(t, b)) continue;
                found.add("BOX OVER TEXT  " + name(t) + "  under a " + b.getClass().getSimpleName());
                hits++;
                break;
            }
        }
    }

    /** Words cut off, broken in the middle, or too small. */
    private static void text(TextView t, Set<String> found, List<TextView> texts, float sp) {
        CharSequence s = t.getText();
        Layout l = t.getLayout();
        if (s == null || s.toString().trim().isEmpty() || l == null) return;
        texts.add(t);
        int roomW = t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight();
        int roomH = t.getHeight() - t.getTotalPaddingTop() - t.getTotalPaddingBottom();
        boolean dots = false;
        for (int i = 0; i < l.getLineCount(); i++) if (l.getEllipsisCount(i) > 0) dots = true;
        if (dots && s.length() <= 18) found.add("SHORT TEXT SHORTENED  " + name(t) + "  (a label this short should fit whole)");
        if (t.getEllipsize() == null && l.getLineCount() == 1 && Layout.getDesiredWidth(s, t.getPaint()) > roomW + 2)
            found.add("CUT AT THE SIDE  " + name(t));
        if (l.getHeight() > roomH + 3) found.add("CUT AT THE BOTTOM  " + name(t) + "  (" + l.getLineCount() + " lines in room for less)");
        if (!dots && !scrolled(t) && pane(t).isEmpty()) {
            // Words drawn past what shows of the view: a parent or the window edge clips them.
            Rect seen = new Rect();
            int[] at = new int[2];
            if (t.getGlobalVisibleRect(seen) && t.isShown()) {
                t.getLocationInWindow(at);
                float right = 0;
                // A single line that may scroll sideways is laid out about a million px wide, so its line's right edge
                // (centred or right-aligned) says nothing: there the words' own width from the start is used.
                boolean wideLayout = l.getWidth() > Math.max(1, roomW) * 2;
                for (int i = 0; i < l.getLineCount(); i++)
                    right = Math.max(right, wideLayout ? Math.min(l.getLineWidth(i), roomW) : l.getLineRight(i));
                int inkRight = at[0] + t.getTotalPaddingLeft() + (int) Math.ceil(right);
                int inkLeft = at[0] + t.getTotalPaddingLeft();
                if (inkRight > seen.right + 2 && inkLeft < seen.right) found.add("CUT BY CONTAINER  " + name(t) + "  (words run " + (inkRight - seen.right) + " px past what shows)");
            }
        }
        if (stressing && t.getEllipsize() == null && l.getLineCount() == 1 && t.getLayoutParams() != null && t.getLayoutParams().width >= 0) {
            android.text.TextPaint big = new android.text.TextPaint(t.getPaint());
            big.setTextSize(big.getTextSize() * 1.3f);
            if (Layout.getDesiredWidth(s, big) > roomW + 2) found.add("WOULD NOT FIT AT 130%  " + name(t));
        }
        for (int i = 0; i + 1 < l.getLineCount(); i++) {
            int end = l.getLineEnd(i);
            if (end > 0 && end < s.length() && Character.isLetter(s.charAt(end - 1)) && Character.isLetter(s.charAt(end))) {
                found.add("WORD BROKEN ACROSS LINES  " + name(t));
                break;
            }
        }
        int back = behind(t);
        if (back != 0) {
            boolean pale = !Ui.readsOnWhite(t.getCurrentTextColor());
            String what = pale ? "" : null;
            if (s instanceof android.text.Spanned) {
                android.text.Spanned sp2 = (android.text.Spanned) s;
                for (Ui.Tint x : sp2.getSpans(0, s.length(), Ui.Tint.class)) if (!x.onWhite) what = " (a coloured part)";
                for (android.text.style.ForegroundColorSpan x : sp2.getSpans(0, s.length(), android.text.style.ForegroundColorSpan.class))
                    if (!Ui.readsOnWhite(x.getForegroundColor())) what = " (a coloured part)";
            }
            if (what != null) found.add("LIGHT WORDS ON A LIGHT BACKGROUND  " + name(t) + what);
        }
        if (t.getTextSize() / sp < 9.9f) found.add("VERY SMALL TEXT  " + Math.round(t.getTextSize() / sp) + "sp  " + name(t));
    }

    /**
     * The light, solid colour these words sit on, or 0 when what is behind them is dark, see-through or a
     * picture. Looks at the view and up through its parents for the nearest solid background.
     */
    private static int behind(View t) {
        for (View v = t; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            android.graphics.drawable.Drawable d = v.getBackground();
            int c = 0;
            if (d instanceof Ui.Lit) c = 0xFFFFFFFF;
            else if (d instanceof android.graphics.drawable.ColorDrawable) c = ((android.graphics.drawable.ColorDrawable) d).getColor();
            else if (d instanceof android.graphics.drawable.GradientDrawable) {
                android.graphics.drawable.GradientDrawable g = (android.graphics.drawable.GradientDrawable) d;
                int[] cs = g.getColors();
                if (cs != null && cs.length > 0) c = cs[0];
                else if (g.getColor() != null) c = g.getColor().getDefaultColor();
            }
            if ((c >>> 24) >= 0xB0) return Ui.light(c) > 0.6f ? c : 0;
        }
        return 0;
    }

    /**
     * Would this thing's rim be cut when it is selected and grows? A view's drawing is cut by the padding box of
     * a parent that clips to padding, and by the bounds of any ancestor whose own parent clips its children.
     * Only a cut that happens at rest counts: something already scrolled part way out is left alone.
     */
    /** Tags (R.id.label) a page sets so its known false alarms are not reported. */
    static final String PANE = "audit:pane", PANE_NO_GROW = "audit:pane-no-grow";

    /** The nearest such tag on the view or above it, or "". */
    private static String pane(View v) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            Object t = p.getTag(R.id.label);
            if (PANE.equals(t) || PANE_NO_GROW.equals(t)) return (String) t;
        }
        return "";
    }

    private static void rim(View f, Set<String> found) {
        if (PANE_NO_GROW.equals(pane(f))) return;     // its pieces light up without growing: no rim can be cut
        int gx = Math.max(2, Math.round(f.getWidth() * GROW)), gy = Math.max(2, Math.round(f.getHeight() * GROW));
        Rect plain = new Rect(0, 0, f.getWidth(), f.getHeight()), grown = new Rect(-gx, -gy, f.getWidth() + gx, f.getHeight() + gy);
        View child = f;
        ViewParent up = f.getParent();
        int depth = 0;
        while (up instanceof ViewGroup && depth++ < 30) {
            ViewGroup a = (ViewGroup) up;
            int dx = child.getLeft() - a.getScrollX(), dy = child.getTop() - a.getScrollY();
            plain.offset(dx, dy);
            grown.offset(dx, dy);
            boolean padded = a.getPaddingLeft() + a.getPaddingTop() + a.getPaddingRight() + a.getPaddingBottom() > 0;
            if (a.getClipToPadding() && padded) {
                Rect box = new Rect(a.getPaddingLeft(), a.getPaddingTop(), a.getWidth() - a.getPaddingRight(), a.getHeight() - a.getPaddingBottom());
                if (box.contains(plain) && !box.contains(grown)) {
                    found.add("RIM CUT BY PADDING  " + name(f) + "  inside a " + a.getClass().getSimpleName() + " that clips to its padding");
                    return;
                }
            }
            if (a.getParent() instanceof ViewGroup && ((ViewGroup) a.getParent()).getClipChildren()) {
                Rect box = new Rect(0, 0, a.getWidth(), a.getHeight());
                if (box.contains(plain) && !box.contains(grown)) {
                    found.add("RIM CUT AT AN EDGE  " + name(f) + "  by the edge of its " + a.getClass().getSimpleName()
                            + (scroller(a) ? " (a scrolling list with no room kept at that side)" : ""));
                    return;
                }
            }
            child = a;
            up = a.getParent();
        }
    }

    /**
     * True when one of the two lies under a whole layer that holds the other: a page opened over the home screen
     * hides the home screen's words, so they are not "on" the page's words. The two branches part at some common
     * parent; if that parent stacks its children and the later branch spans it, the earlier one is hidden.
     */
    private static boolean covered(View a, View b) {
        List<View> up = new ArrayList<>();
        for (View v = a; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) up.add(v);
        View lower = b;
        for (View v = b; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            int at = up.indexOf(v);
            if (at > 0) {
                View branchA = up.get(at - 1), branchB = lower;
                if (!(v instanceof android.widget.FrameLayout) || branchA == branchB) return false;
                ViewGroup g = (ViewGroup) v;
                View top = g.indexOfChild(branchA) > g.indexOfChild(branchB) ? branchA : branchB;
                return top.getWidth() >= g.getWidth() * 0.9f && top.getHeight() >= g.getHeight() * 0.9f;
            }
            lower = v;
        }
        return false;
    }

    /** Two pieces of text lying on each other. Text stacked on purpose inside one frame is left alone. */
    private static void overlaps(List<TextView> texts, Set<String> found) {
        final int n = texts.size();
        final Rect[] where = new Rect[n];
        for (int i = 0; i < n; i++) where[i] = inkBox(texts.get(i));
        // Sorted by their tops: a text can only share a line with the ones that start above its bottom, so each is
        // compared with its few neighbours, not with every other text on the page.
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        java.util.Arrays.sort(order, (x, y) -> Integer.compare(where[x].top, where[y].top));
        int hits = 0;
        for (int oi = 0; oi < n && hits < 12; oi++) {
            Rect a = where[order[oi]];
            if (a.isEmpty()) continue;
            for (int ok = oi + 1; ok < n && hits < 12; ok++) {
                Rect b = where[order[ok]];
                if (b.top >= a.bottom) break;                 // this one and all after it start below a's last line
                if (b.isEmpty()) continue;
                int w = Math.min(a.right, b.right) - Math.max(a.left, b.left), h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
                boolean over = w > 8 && h > 8;
                // On one line with no air between them: they read as one word.
                boolean touching = !over && w <= 0 && w > -5 && h > 0.6f * Math.min(a.height(), b.height());
                if (!over && !touching) continue;
                int i = Math.min(order[oi], order[ok]), k = Math.max(order[oi], order[ok]);
                TextView ti = texts.get(i), tk = texts.get(k);
                if (ti.getParent() == tk.getParent() && ti.getParent() instanceof android.widget.FrameLayout) continue;
                if (covered(ti, tk)) continue;
                found.add((over ? "TEXT OVER TEXT  " : "TEXT TOUCHING TEXT  ") + name(ti) + "  and  " + name(tk));
                hits++;
            }
        }
    }

    /**
     * Where a text's words are actually drawn, in window coordinates and inside what is visible of it: from its
     * first letter (spaces in front are air, not words: "Obsession" and "  ✓ ♥" do not touch) to the end of its
     * longest line, its lines' height. Empty when nothing of it shows.
     */
    private static Rect inkBox(TextView t) {
        Rect seen = new Rect();
        if (!t.getGlobalVisibleRect(seen)) return new Rect();
        Layout l = t.getLayout();
        CharSequence s = t.getText();
        int[] at = new int[2];
        t.getLocationInWindow(at);
        int x0 = at[0] + t.getTotalPaddingLeft(), y0 = at[1] + t.getTotalPaddingTop();
        int room = t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight();
        int lines = l.getLineCount();
        float left = Float.MAX_VALUE, right = 0;
        for (int i = 0; i < lines; i++) {
            int j = l.getLineStart(i), end = l.getLineEnd(i);
            while (j < end && j < s.length() && Character.isWhitespace(s.charAt(j))) j++;
            if (j >= end || j >= s.length()) continue;                 // a line of spaces only
            left = Math.min(left, l.getPrimaryHorizontal(j));
            right = Math.max(right, Math.min(l.getLineRight(i), room));
        }
        if (left >= right) return new Rect();
        int bottom = Math.min(l.getLineBottom(lines - 1), t.getHeight() - t.getTotalPaddingTop() - t.getTotalPaddingBottom());
        Rect r = new Rect(x0 + (int) left, y0 + l.getLineTop(0), x0 + (int) Math.ceil(right), y0 + bottom);
        return r.intersect(seen) ? r : new Rect();
    }
}
