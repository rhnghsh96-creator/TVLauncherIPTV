package com.gathin.tvhome;

import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks a laid-out screen for the layout mistakes we keep making. One checker, used in two places: the screen
 * tests on the Mac (Robolectric, real measuring and drawing) and the on-TV audit (LayoutAudit). Findings:
 * <ul>
 *   <li>CUT: a button whose words end in "…" or don't fit, or a button partly outside its card or the screen;</li>
 *   <li>PALE: words on a selected (white) thing with too little contrast to read (WCAG ratio under 4.5);</li>
 *   <li>SPILL: a list that nothing clips, so scrolled rows can draw over what's above it;</li>
 *   <li>OVERLAP: words drawn on top of other words.</li>
 * </ul>
 * A view tagged {@link #MAY_TRUNCATE} (a long title on a card, say) may end in "…".
 */
final class LayoutChecker {

    /** View tag key: this text may end in "…" on purpose. */
    static final int MAY_TRUNCATE = R.id.may_truncate;

    private LayoutChecker() {}

    static List<String> check(View root) {
        Set<String> out = new LinkedHashSet<>();
        List<TextView> texts = new ArrayList<>();
        walk(root, texts, out);
        Rect a = new Rect(), b = new Rect();
        for (int i = 0; i < texts.size(); i++) {
            TextView x = texts.get(i);
            if (!x.getGlobalVisibleRect(a)) continue;
            Rect ia = ink(x);
            for (int j = i + 1; j < texts.size(); j++) {
                TextView y = texts.get(j);
                if (!y.getGlobalVisibleRect(b) || !Rect.intersects(a, b)) continue;
                Rect in = new Rect(ia);
                if (in.intersect(ink(y)) && in.width() > dp(x, 4) && in.height() > dp(x, 4)) {
                    out.add("OVERLAP · \"" + words(x) + "\" and \"" + words(y) + "\"");
                }
            }
        }
        return new ArrayList<>(out);
    }

    private static void walk(View v, List<TextView> texts, Set<String> out) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f) return;
        if (v instanceof TextView && ((TextView) v).length() > 0 && shownOnScreen(v)) {
            TextView t = (TextView) v;
            texts.add(t);
            Layout l = t.getLayout();
            if (inSelectable(t) && t.getTag(MAY_TRUNCATE) == null && l != null && l.getLineCount() > 0) {
                int room = t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight();
                boolean cut = false;
                for (int i = 0; i < l.getLineCount() && !cut; i++)
                    cut = l.getEllipsisCount(i) > 0 || l.getLineWidth(i) > room + 1;
                if (cut) out.add("CUT · words don't fit: \"" + words(t) + "\"");
            }
        }
        if (v.isFocusable() && shownOnScreen(v) && !insideScroller(v)) {
            Rect r = new Rect();
            boolean any = v.getGlobalVisibleRect(r);
            if (!any || r.width() < v.getWidth() - 2 || r.height() < v.getHeight() - 2) {
                out.add("CUT · partly outside its card or the screen: " + name(v));
            }
        }
        if (v.getBackground() instanceof Ui.Lit && shownOnScreen(v)) pale(v, out);
        // Only the parent's clipping counts: a list's own outline clip is skipped by some drawing paths.
        if (isScroller(v) && v.getParent() instanceof ViewGroup && !((ViewGroup) v.getParent()).getClipChildren()
                && v.getClipBounds() == null) {
            out.add("SPILL · a list nothing clips can draw over what's above it: " + name(v));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), texts, out);
        }
    }

    /** Words on a selected white thing: the darker end of the white is the background they're read against. */
    private static void pale(View v, Set<String> out) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.length() > 0 && contrast(t.getCurrentTextColor(), 0xFFE6E6EC) < 4.5) {
                out.add("PALE · hard to read on the selected white: \"" + words(t) + "\" #"
                        + Integer.toHexString(t.getCurrentTextColor()));
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                Drawable own = c.getBackground();
                // A child with its own solid background is read against that, not the white.
                if (c.getVisibility() == View.VISIBLE && !(own instanceof ColorDrawable && ((ColorDrawable) own).getAlpha() > 200)) pale(c, out);
            }
        }
    }

    /** WCAG contrast ratio of a colour (blended over the background by its alpha) against the background. */
    static double contrast(int fg, int bg) {
        float a = (fg >>> 24) / 255f;
        int r = Math.round((fg >> 16 & 0xff) * a + (bg >> 16 & 0xff) * (1 - a));
        int g = Math.round((fg >> 8 & 0xff) * a + (bg >> 8 & 0xff) * (1 - a));
        int b = Math.round((fg & 0xff) * a + (bg & 0xff) * (1 - a));
        double l1 = lum(r, g, b), l2 = lum(bg >> 16 & 0xff, bg >> 8 & 0xff, bg & 0xff);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    private static double lum(int r, int g, int b) {
        return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b);
    }

    private static double ch(int c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static boolean shownOnScreen(View v) {
        if (!v.isShown()) return false;
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (((View) p).getAlpha() < 0.05f) return false;
        }
        return true;
    }

    static boolean isScroller(View v) {
        return v instanceof ScrollView || v instanceof HorizontalScrollView || v instanceof AbsListView
                || v.getClass().getName().endsWith("RecyclerView");
    }

    private static boolean insideScroller(View v) {
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (isScroller((View) p)) return true;
        }
        return false;
    }

    /**
     * A text on something selectable: itself, or inside a focusable card up to three levels up (a card's title
     * sits in a column in the card). The search stops at a scroller: a list is not one item.
     */
    static boolean inSelectable(View t) {
        View v = t;
        for (int up = 0; up <= 3 && v != null; up++) {
            if (v.isFocusable()) return true;
            if (!(v.getParent() instanceof View)) return false;
            v = (View) v.getParent();
            if (v instanceof android.widget.ScrollView || v instanceof android.widget.HorizontalScrollView
                    || v instanceof android.widget.AdapterView || v.getClass().getName().endsWith("RecyclerView")) return false;
        }
        return false;
    }

    /** Where a text view's words are drawn: its box less padding, as wide and tall as the words. */
    private static Rect ink(TextView t) {
        Rect r = new Rect();
        t.getGlobalVisibleRect(r);
        Layout l = t.getLayout();
        if (l != null && l.getLineCount() > 0) {
            // Each line from where it starts to where it ends: centred and right-aligned words aren't at the left.
            float minL = Float.MAX_VALUE, maxR = 0;
            for (int i = 0; i < l.getLineCount(); i++) {
                minL = Math.min(minL, l.getLineLeft(i));
                maxR = Math.max(maxR, l.getLineRight(i));
            }
            int[] at = new int[2];
            t.getLocationOnScreen(at);
            int base = at[0] + t.getTotalPaddingLeft(), top = at[1] + t.getTotalPaddingTop();
            Rect words = new Rect(base + (int) Math.floor(minL), top, base + (int) Math.ceil(maxR), top + l.getHeight());
            if (!words.intersect(r)) words.setEmpty();
            return words;
        }
        return r;
    }

    private static String words(TextView t) {
        String s = t.getText().toString().replace('\n', ' ');
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }

    static String name(View v) {
        if (v instanceof TextView) return "\"" + words((TextView) v) + "\"";
        CharSequence d = v.getContentDescription();
        if (d != null) return "\"" + d + "\"";
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                String n = name(g.getChildAt(i));
                if (n.startsWith("\"")) return n;
            }
        }
        return v.getClass().getSimpleName();
    }

    private static int dp(View v, int d) {
        return (int) (d * v.getResources().getDisplayMetrics().density);
    }
}
