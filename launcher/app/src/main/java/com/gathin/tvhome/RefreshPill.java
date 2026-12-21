package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * What a refresh of the lists is doing, on any screen of Stage: a small glass pill that slides down from the top
 * edge while channels, films and series are fetched. Three rings, one for each list, fill one after another and
 * turn into a tick; beside them a line says which list and how far. At the end the pill says what the lists hold
 * now and how many are new, stays a few seconds, and slides back up.
 *
 * It keeps to the top centre, where no screen puts a button or a heading, and it never takes the selector: it
 * covers nothing that can be pressed, and the notices at the foot of the screen stay free for other things.
 * It watches Xtream by itself (twice a second while its window shows), so a screen only has to attach it.
 */
final class RefreshPill extends LinearLayout {
    private static final String[] NAMES = {"Channels", "Films", "Series"};
    /** The counts when the refresh now running was first seen, shared by every screen's pill; null when not counted. */
    private static volatile int[] before;

    private final float d;
    private final Rings rings;
    private final TextView words;
    private boolean wasBusy, showing;

    /**
     * Adds a pill to `a`, above its own content, at `gravity` with margins in dp. Each screen puts it where nothing
     * of its own is: Stage beside its menu bubble (top left, where its old "Updating" box was), Sports and the Guide
     * at the foot on the right. It slides in from the nearer edge, and stays out of sight until a refresh runs.
     */
    static RefreshPill attach(Activity a, int gravity, int sideDp, int edgeDp) {
        RefreshPill p = new RefreshPill(a);
        float d = a.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, gravity);
        p.fromTop = (gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM;
        int side = (int) (sideDp * d), edge = (int) (edgeDp * d);
        lp.setMargins(side, p.fromTop ? edge : 0, side, p.fromTop ? 0 : edge);
        a.addContentView(p, lp);
        return p;
    }

    /** Slides down from the top edge (true) or up from the foot. */
    private boolean fromTop = true;

    private RefreshPill(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(px(14), px(9), px(20), px(9));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(200));
        g.setColor(0xF01A1A20);
        g.setStroke(Math.max(1, px(1)), 0x33FFFFFF);
        setBackground(g);
        setElevation(px(8));
        rings = new Rings(c);
        addView(rings, new LayoutParams(px(22 * 3 + 8 * 2), px(22)));
        words = Kit.text(c, "", 13, 0xFFFFFFFF);
        words.setSingleLine(true);
        words.setPadding(px(12), 0, 0, 0);
        addView(words);
        setFocusable(false);
        setVisibility(GONE);
    }

    private int px(float dp) {
        return (int) (dp * d);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            look();
            if (getWindowVisibility() == VISIBLE) postDelayed(this, 500);
        }
    };

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        removeCallbacks(tick);
        if (visibility == VISIBLE) {
            wasBusy = Xtream.busy && Xtream.kindsNow == 0b111;   // one that ended while away is not announced late
            if (!wasBusy) {
                before = null;                     // counts from a refresh that ended elsewhere are no use to the next
                if (showing) hide();
            }
            post(tick);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(away);
        super.onDetachedFromWindow();
    }

    private void look() {
        // Only a refresh of all the lists: the Sports page's quiet fetch of live channels alone is not announced.
        boolean busy = Xtream.busy && Xtream.kindsNow == 0b111;
        if (busy) {
            if (!wasBusy || before == null) countBefore();
            float p = Math.max(0f, Math.min(1f, Xtream.progress));
            int k = Math.min(2, (int) (p * 3));
            rings.set(p * 3f, true);
            words.setText(String.format(Locale.US, "Refreshing   \u00B7   %s  %d%%", NAMES[k], Math.round((p * 3f - k) * 100)));
            show();
        } else if (wasBusy) {
            final String problem = Xtream.problem;
            if (problem != null && !problem.isEmpty()) {
                before = null;
                rings.set(rings.at, false);
                words.setText(problem);
                show();
                removeCallbacks(away);
                postDelayed(away, 6000);
            } else {
                rings.set(3f, false);
                words.setText("\u2713  Up to date");
                show();
                summarise();
            }
        }
        wasBusy = busy;
    }

    private void countBefore() {
        final Context app = getContext().getApplicationContext();
        before = new int[]{-1, -1, -1};
        Ui.work(() -> {
            int[] had = new int[3];
            try {
                IptvDb db = IptvDb.get(app);
                for (int k = 0; k < 3; k++) had[k] = db.count(k);
                before = had;
            } catch (Throwable ignored) {
            }
        });
    }

    /** "Up to date · 14,912 channels (+12) · 23,410 films · 6,120 series", then the pill goes after a few seconds. */
    private void summarise() {
        final Context app = getContext().getApplicationContext();
        final int[] had = before;
        before = null;
        Ui.work(() -> {
            String said = "\u2713  Up to date";
            try {
                IptvDb db = IptvDb.get(app);
                String[] names = {"channels", "films", "series"};
                StringBuilder b = new StringBuilder(said);
                for (int k = 0; k < 3; k++) {
                    int now = db.count(k);
                    b.append("   \u00B7   ").append(String.format(Locale.US, "%,d", now)).append(' ').append(names[k]);
                    if (had != null && had[k] >= 0 && now != had[k])
                        b.append(now > had[k] ? " (+" : " (").append(String.format(Locale.US, "%,d", now - had[k])).append(')');
                }
                said = b.toString();
            } catch (Throwable ignored) {
            }
            final String text = said;
            post(() -> {
                if (Xtream.busy) return;                   // another refresh began meanwhile: its own line shows
                words.setText(text);
                removeCallbacks(away);
                postDelayed(away, 6000);
            });
        });
    }

    private final Runnable away = this::hide;

    private void show() {
        removeCallbacks(away);
        if (showing) return;
        showing = true;
        animate().cancel();
        setVisibility(VISIBLE);
        setAlpha(0f);
        setTranslationY(fromTop ? -px(70) : px(70));
        animate().alpha(1f).translationY(0f).setDuration(420)
                .setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)).start();
    }

    private void hide() {
        if (!showing) return;
        showing = false;
        animate().cancel();
        animate().alpha(0f).translationY(fromTop ? -px(70) : px(70)).setDuration(320)
                .setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f))
                .withEndAction(() -> setVisibility(GONE)).start();
    }

    /** Three rings in a row. `at` runs from 0 to 3: ring k is full once it passes k + 1, and filling in between. */
    private final class Rings extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final Path check = new Path();
        float at;
        private float drawn;
        private boolean busy;

        Rings(Context c) {
            super(c);
            float w = 2.4f * d;
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(w);
            track.setColor(0x33FFFFFF);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(w);
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setColor(0xFFFFFFFF);
            mark.setStyle(Paint.Style.STROKE);
            mark.setStrokeWidth(2f * d);
            mark.setStrokeCap(Paint.Cap.ROUND);
            mark.setStrokeJoin(Paint.Join.ROUND);
            mark.setColor(0xFFFFFFFF);
        }

        void set(float to, boolean working) {
            at = Math.max(0f, Math.min(3f, to));
            busy = working;
            if (at < drawn) drawn = at;            // a new refresh starts from empty at once
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            // Eased towards where it should be, so a list that lands in one step still fills smoothly.
            drawn += (at - drawn) * 0.12f;
            if (at - drawn < 0.002f) drawn = at;
            float size = getHeight(), gap = 8 * d, pad = 2.5f * d;
            long t = android.os.SystemClock.uptimeMillis();
            for (int k = 0; k < 3; k++) {
                float left = k * (size + gap);
                box.set(left + pad, pad, left + size - pad, size - pad);
                float f = Math.max(0f, Math.min(1f, drawn - k));
                c.drawOval(box, track);
                if (f >= 1f) {
                    c.drawOval(box, arc);
                    float cx = box.centerX(), cy = box.centerY(), r = box.width() / 2f;
                    check.reset();
                    check.moveTo(cx - r * 0.42f, cy + r * 0.02f);
                    check.lineTo(cx - r * 0.1f, cy + r * 0.34f);
                    check.lineTo(cx + r * 0.46f, cy - r * 0.32f);
                    c.drawPath(check, mark);
                } else if (f > 0f || (busy && k == Math.min(2, (int) drawn))) {
                    // The list being fetched now: its arc grows with how far it is, and turns slowly while it works.
                    float turn = busy ? (t % 1600L) / 1600f * 360f : 0f;
                    c.drawArc(box, -90f + turn, Math.max(18f, 360f * f), false, arc);
                }
            }
            if (busy || drawn != at) postInvalidateOnAnimation();
        }
    }
}
