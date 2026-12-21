package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The player's side panels (Options, Channels, Backup options, subtitles): a fixed heading over a list that
 * scrolls under it. Built here, outside the player, so the screen tests can build the same panel the player does.
 */
final class PlayerPanels {

    private PlayerPanels() {}

    static int px(Context c, float dp) {
        return (int) (dp * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    /** Glass that floats over moving video: a dark surface with a hairline of light at its rim. */
    static GradientDrawable glass(Context c, float radiusDp, int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(c, radiusDp));
        g.setColor(fill);
        g.setStroke(Math.max(1, px(c, 0.75f)), 0x40FFFFFF);
        return g;
    }

    /** The panel with its heading; the caller places it on screen. */
    static LinearLayout panel(Context c, String heading) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setClipChildren(false);                 // a selected row grows a little: its rim is not cut
        p.setClipToPadding(false);
        p.setPadding(px(c, 22), px(c, 24), px(c, 22), px(c, 18));
        p.setBackground(glass(c, 30, 0xF5101014));        // solid enough that a film's own words never show through
        TextView h = text(c, heading, 22, 0xFFFFFFFF);
        h.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        h.setSingleLine(true);
        h.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.setPadding(px(c, 6), 0, 0, px(c, 10));
        p.addView(h);
        return p;
    }

    /** The scrolling list under the heading; rows go in the returned body. */
    static LinearLayout listIn(LinearLayout p) {
        Context c = p.getContext();
        ScrollView s = new Rows(c);
        s.setVerticalScrollBarEnabled(false);
        s.setClipToPadding(false);                    // the selected row's rim is not cut at the sides
        s.setPadding(px(c, 4), 0, px(c, 4), 0);
        // Moving keeps the selected row clear of the edge with the next row showing, even past a section label:
        // a list scrolls the fading edge's length beyond the selected row, so that length is a label and half a
        // row. The fade itself is drawn shorter (Rows), so rows only soften at the very edge.
        s.setVerticalFadingEdgeEnabled(true);
        s.setFadingEdgeLength(px(c, 96));
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setPadding(0, px(c, 2), 0, px(c, 8));
        s.addView(body);
        // The panel lets a selected row's rim spill (clipChildren off), and Android clips a list to its own box only
        // when the list's parent asks. So the list sits in a frame that does: scrolled rows stop at the list's top
        // and bottom edges instead of drawing over the heading or past the panel's foot. (Clipping to the list's
        // outline isn't enough: some drawing paths ignore it.)
        android.widget.FrameLayout clip = new android.widget.FrameLayout(c);
        clip.setClipChildren(true);
        clip.addView(s, new android.widget.FrameLayout.LayoutParams(-1, -2));
        p.addView(clip, new LinearLayout.LayoutParams(-1, -2));
        return body;
    }

    /** The panel's list: scrolls a label and half a row past the selection, but draws only a short fade. */
    private static final class Rows extends ScrollView {
        Rows(Context c) {
            super(c);
        }

        @Override
        protected float getTopFadingEdgeStrength() {
            return super.getTopFadingEdgeStrength() * 0.4f;
        }

        @Override
        protected float getBottomFadingEdgeStrength() {
            return super.getBottomFadingEdgeStrength() * 0.4f;
        }
    }

    static void label(LinearLayout body, String s) {
        Context c = body.getContext();
        TextView t = text(c, s, 11, 0xB3FFFFFF);
        t.setLetterSpacing(0.14f);
        t.setPadding(px(c, 8), px(c, body.getChildCount() == 0 ? 2 : 16), 0, px(c, 6));
        body.addView(t);
    }

    static View row(LinearLayout body, String name, boolean chosen, final Runnable pick) {
        Context c = body.getContext();
        final LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(c, 14), px(c, 9), px(c, 14), px(c, 9));
        r.setFocusable(true);
        r.setClickable(true);
        TextView n = text(c, name, 15, 0xFFFFFFFF);
        n.setSingleLine(true);
        // A name longer than the panel (a provider's long channel name) ends in "…", and scrolls to show the whole
        // name while its row is selected.
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setMarqueeRepeatLimit(-1);
        n.setTag(LayoutChecker.MAY_TRUNCATE, Boolean.TRUE);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(text(c, chosen ? "✓" : "", 15, Ui.GREEN));
        r.setOnFocusChangeListener((v, f) -> {
            r.setBackground(f ? Ui.select(r, px(c, 12)) : new android.graphics.drawable.ColorDrawable(0));
            n.setEllipsize(f ? android.text.TextUtils.TruncateAt.MARQUEE : android.text.TextUtils.TruncateAt.END);
            n.setSelected(f);
        });
        r.setOnClickListener(v -> pick.run());
        body.addView(r);
        return r;
    }
}
