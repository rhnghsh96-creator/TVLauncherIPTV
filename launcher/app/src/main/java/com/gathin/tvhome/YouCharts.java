package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import static com.gathin.tvhome.YoursData.COOL;
import static com.gathin.tvhome.YoursData.SAND;
import static com.gathin.tvhome.YoursData.WARM;

/**
 * What the You page draws for itself, all on a Canvas (no pictures, no libraries): the ink glass its cards are
 * made of, the genre ring, rounded bars, the twelve months with their line, and the 24-hour clock. Colours come
 * from YoursData (ink, one warm accent, one cool, and the genres' ramp). Charts grow in once, when the page opens.
 */
final class YouCharts {

    private YouCharts() {
    }

    static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    static float sp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().scaledDensity;
    }

    /** `color` at `alpha` (0 to 255). */
    static int alpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /** The count-up or growth now running on a view: starting another stops it first (they used to overlap and fight). */
    private static final java.util.WeakHashMap<View, ValueAnimator> running = new java.util.WeakHashMap<>();

    /** Cancels what `v` is running (if anything) and remembers `a` as its one animation. */
    static void only(View v, ValueAnimator a) {
        ValueAnimator old = running.put(v, a);
        if (old != null) old.cancel();
    }

    /** Runs `grow` from 0 to 1 over `ms`, after the page has slid in; `ms` 0 draws it whole at once. */
    private static void growIn(final View v, final float[] grown, int ms) {
        growIn(v, grown, ms, Ui.SLIDE_IN_MS);
    }

    /** As above, starting after `delay` ms: a replay starts at once, from nothing (it used to blank for the slide's 0.3 s). */
    private static void growIn(final View v, final float[] grown, int ms, int delay) {
        if (ms <= 0) {
            grown[0] = 1f;
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f).setDuration(ms);
        only(v, a);
        a.setStartDelay(delay);
        a.setInterpolator(new DecelerateInterpolator(2f));
        a.addUpdateListener(x -> {
            grown[0] = (Float) x.getAnimatedValue();
            v.invalidate();
        });
        a.start();
    }

    // ---- glass ------------------------------------------------------------------------------------------

    /**
     * A card of ink glass: a deep navy fill that lets a little of Encore's backdrop through, a soft light along
     * its top edge, a thin rim, and (with `tint`) a wash of one accent from its top left. Lit (selected), its
     * rim turns white and thicker and the fill brightens a little, so a chart inside stays readable.
     */
    static final class Glass extends Drawable {
        private final float radius, d;
        private final int tint;
        private final boolean lit;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), wash = new Paint(Paint.ANTI_ALIAS_FLAG),
                shine = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Glass(Context c, float radiusDp, int tint, boolean lit) {
            d = c.getResources().getDisplayMetrics().density;
            radius = radiusDp * d;
            this.tint = tint;
            this.lit = lit;
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth((lit ? 2.5f : 1f) * d);
            rim.setColor(lit ? 0xF2FFFFFF : 0x33C8D4FF);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            float inset = rim.getStrokeWidth() / 2f;
            box.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            fill.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    lit ? 0xEB1C2550 : 0xD9141B3D, lit ? 0xE6111836 : 0xCC0B1026, Shader.TileMode.CLAMP));
            wash.setShader(tint == 0 ? null : new LinearGradient(b.left, b.top, b.left + b.width() * 0.7f, b.top + b.height(),
                    alpha(tint, 0x40), 0x00000000, Shader.TileMode.CLAMP));
            shine.setShader(new LinearGradient(0, b.top, 0, b.top + Math.min(b.height() * 0.45f, 90 * d),
                    0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas c) {
            c.drawRoundRect(box, radius, radius, fill);
            if (tint != 0) c.drawRoundRect(box, radius, radius, wash);
            c.drawRoundRect(box, radius, radius, shine);         // its light fades out within the top half
            c.drawRoundRect(box, radius, radius, rim);
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ---- the genre ring -----------------------------------------------------------------------------------

    /**
     * The genre mix as a ring: one arc per genre, its share of the taste, in the ramp's colours with rounded ends
     * and a small gap between; what the top six leave over is a faint arc. In the middle, the largest share large
     * and its genre in small capitals under it.
     */
    static final class Donut extends View {
        private final float[] shares;
        private final int[] colors;
        private final String big, small;
        private final float[] grown = {0f};
        private final float d;
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
                label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();

        Donut(Context c, float[] shares, int[] colors, String big, String small, boolean animate) {
            super(c);
            this.shares = shares;
            this.colors = colors;
            this.big = big;
            this.small = small;
            d = c.getResources().getDisplayMetrics().density;
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFFFFFFFF);
            text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            text.setTextSize(sp(c, 44));
            label.setTextAlign(Paint.Align.CENTER);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setTextSize(sp(c, 15));
            label.setLetterSpacing(0.14f);
            label.setColor(colors.length > 0 ? colors[0] : WARM);
            growIn(this, grown, animate ? 1000 : 0);
        }

        /** Plays the ring's growth again (OK on its card). */
        void replay() {
            grown[0] = 0f;
            growIn(this, grown, 1000, 0);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float size = Math.min(getWidth(), getHeight()), stroke = size * 0.12f, r = size / 2f - stroke / 2f - 2 * d;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            box.set(cx - r, cy - r, cx + r, cy + r);
            arc.setStrokeWidth(stroke);
            arc.setColor(0x14FFFFFF);
            c.drawCircle(cx, cy, r, arc);
            // A rounded end reaches past its arc by half the stroke: leave that much, and a small gap, between arcs.
            float capDeg = (float) Math.toDegrees(stroke / 2f / r), gapDeg = shares.length > 1 ? 3f : 0f;
            float at = -90f, total = 0f;
            for (float s : shares) total += s;
            for (int i = 0; i <= shares.length; i++) {
                boolean rest = i == shares.length;
                float share = rest ? Math.max(0f, 1f - total) : shares[i];
                float sweep = 360f * share * grown[0];
                if (sweep <= 0.5f) continue;
                float drawn = sweep - 2 * capDeg - gapDeg;
                arc.setColor(rest ? 0x26FFFFFF : colors[i]);
                if (drawn > 0) c.drawArc(box, at + capDeg + gapDeg / 2, drawn, false, arc);
                else c.drawArc(box, at + sweep / 2, 0.1f, false, arc);         // a sliver: a round dot
                at += sweep;
            }
            if (big.isEmpty()) return;
            c.drawText(big, cx, cy + text.getTextSize() * 0.2f, text);
            c.drawText(small, cx, cy + text.getTextSize() * 0.2f + label.getTextSize() * 1.6f, label);
        }
    }

    // ---- rounded bars -----------------------------------------------------------------------------------

    /**
     * Horizontal bars, one row each: the name on the left, a rounded bar (its colour fading to a lighter end) on a
     * faint track, and the count on the right. Used for the eras the viewer's titles were made in.
     */
    static final class Bars extends View {
        private final String[] names, values;
        private final float[] sizes;
        private final int[] colors;
        private final float[] grown = {0f};
        private final float d, row;
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), name = new Paint(Paint.ANTI_ALIAS_FLAG),
                value = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        /** One gradient per bar, made once and moved and stretched to the bar's length each frame (not made anew). */
        private final LinearGradient[] shaders;
        private final android.graphics.Matrix fit = new android.graphics.Matrix();

        /** `sizes` 0 to 1 (the largest 1). */
        Bars(Context c, String[] names, float[] sizes, String[] values, int[] colors, boolean animate) {
            super(c);
            this.names = names;
            this.sizes = sizes;
            this.values = values;
            this.colors = colors;
            shaders = new LinearGradient[names.length];
            d = c.getResources().getDisplayMetrics().density;
            row = 38 * d;
            name.setTextSize(sp(c, 18));
            name.setColor(0xE6F4F6FF);
            value.setTextSize(sp(c, 17));
            value.setColor(0xB3C8D0EE);
            value.setTextAlign(Paint.Align.RIGHT);
            growIn(this, grown, animate ? 800 : 0);
        }

        void replay() {
            grown[0] = 0f;
            growIn(this, grown, 800, 0);
            invalidate();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), (int) (row * names.length));
        }

        @Override
        protected void onDraw(Canvas c) {
            float labelW = 64 * d, valueW = 44 * d, thick = 12 * d;
            float x0 = labelW, x1 = getWidth() - valueW - 8 * d;
            for (int i = 0; i < names.length; i++) {
                float mid = row * i + row / 2f;
                c.drawText(names[i], 0, mid + name.getTextSize() * 0.35f, name);
                box.set(x0, mid - thick / 2, x1, mid + thick / 2);
                bar.setShader(null);
                bar.setColor(0x14FFFFFF);
                c.drawRoundRect(box, thick / 2, thick / 2, bar);
                float len = Math.max(thick, (x1 - x0) * sizes[i] * grown[0]);
                box.set(x0, mid - thick / 2, x0 + len, mid + thick / 2);
                if (shaders[i] == null) shaders[i] = new LinearGradient(0, 0, 1, 0, alpha(colors[i], 0xB3), colors[i], Shader.TileMode.CLAMP);
                fit.setScale(len, 1f);
                fit.postTranslate(x0, 0f);
                shaders[i].setLocalMatrix(fit);
                bar.setShader(shaders[i]);
                c.drawRoundRect(box, thick / 2, thick / 2, bar);
                c.drawText(values[i], getWidth(), mid + value.getTextSize() * 0.35f, value);
            }
        }
    }

    // ---- the twelve months -----------------------------------------------------------------------------------

    /**
     * The year by month: a rounded column per month (warm at the top, cooling to its foot), a soft line joining
     * their tops, the busiest month's dot larger with its count above it, and the initials underneath. Months
     * still to come this year are only a faint track.
     */
    static final class Months extends View {
        private final int[] values;
        private final int busiest, upTo;
        private final float[] grown = {0f};
        private final float d;
        private final Paint col = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                dot = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG),
                count = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final Path path = new Path();
        /** One column gradient per month, made once and stretched to the column's height each frame. */
        private final LinearGradient[] shaders = new LinearGradient[12];
        private final float[] xs = new float[12], ys = new float[12];
        private final android.graphics.Matrix fit = new android.graphics.Matrix();
        private static final String[] INITIALS = {"J", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"};

        /** `upTo`: the months that have begun (12 for a past year). */
        Months(Context c, int[] values, int busiest, int upTo, boolean animate) {
            super(c);
            this.values = values;
            this.busiest = busiest;
            this.upTo = upTo;
            d = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.5f * d);
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setColor(0xCCFFFFFF);
            label.setTextAlign(Paint.Align.CENTER);
            label.setTextSize(sp(c, 16));
            count.setTextAlign(Paint.Align.CENTER);
            count.setTextSize(sp(c, 18));
            count.setColor(0xFFFFFFFF);
            count.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            growIn(this, grown, animate ? 900 : 0);
        }

        void replay() {
            grown[0] = 0f;
            growIn(this, grown, 900, 0);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int max = 1;
            for (int v : values) max = Math.max(max, v);
            float slot = getWidth() / 12f, w = Math.min(slot * 0.5f, 30 * d), base = getHeight() - 26 * d, top = 30 * d;
            for (int i = 0; i < 12; i++) {
                float x = slot * i + slot / 2, h = (base - top) * values[i] / max * grown[0];
                xs[i] = x;
                ys[i] = base - h;
                col.setShader(null);
                col.setColor(i < upTo ? 0x14FFFFFF : 0x0AFFFFFF);
                box.set(x - w / 2, top, x + w / 2, base);
                c.drawRoundRect(box, w / 2, w / 2, col);
                if (values[i] > 0) {
                    h = Math.max(h, w);
                    box.set(x - w / 2, base - h, x + w / 2, base);
                    if (shaders[i] == null) shaders[i] = new LinearGradient(0, 0, 0, 1, i == busiest ? WARM : alpha(WARM, 0xD9),
                            alpha(COOL, 0x8C), Shader.TileMode.CLAMP);
                    fit.setScale(1f, h);
                    fit.postTranslate(0f, base - h);
                    shaders[i].setLocalMatrix(fit);
                    col.setShader(shaders[i]);
                    c.drawRoundRect(box, w / 2, w / 2, col);
                }
                label.setColor(i == busiest ? 0xFFFFFFFF : i < upTo ? 0x99C8D0EE : 0x4DC8D0EE);
                c.drawText(INITIALS[i], x, getHeight() - 4 * d, label);
            }
            // The line over the tops, through the months that have begun: smooth, not a zigzag.
            path.reset();
            int n = Math.max(1, Math.min(12, upTo));
            path.moveTo(xs[0], ys[0]);
            for (int i = 1; i < n; i++) {
                float mx = (xs[i - 1] + xs[i]) / 2;
                path.cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i]);
            }
            if (n > 1) c.drawPath(path, line);
            for (int i = 0; i < n; i++) {
                boolean peak = i == busiest;
                dot.setColor(peak ? WARM : 0xFFFFFFFF);
                c.drawCircle(xs[i], ys[i], (peak ? 6f : 3f) * d, dot);
                if (peak && values[i] > 0 && grown[0] > 0.6f) c.drawText(String.valueOf(values[i]), xs[i], ys[i] - 12 * d, count);
            }
        }
    }

    // ---- the clock -------------------------------------------------------------------------------------------

    /**
     * When plays began, round a 24-hour clock: a rounded bar per hour, longest where most, midnight at the top.
     * Night hours are the cool accent, evenings the warm one, the day sand.
     */
    static final class Clock extends View {
        private final int[] hours;
        private final float d;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);

        Clock(Context c, int[] hours) {
            super(c);
            this.hours = hours;
            d = c.getResources().getDisplayMetrics().density;
            paint.setStrokeCap(Paint.Cap.ROUND);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(sp(c, 14));
            text.setColor(0x99C8D0EE);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, outer = Math.min(cx, cy) - 16 * d, inner = outer * 0.42f;
            int max = 1;
            for (int v : hours) max = Math.max(max, v);
            paint.setStrokeWidth(5f * d);
            for (int h = 0; h < 24; h++) {
                double ang = Math.toRadians(h * 15 - 90);
                float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
                float reach = inner + (outer - inner) * Math.max(0.06f, hours[h] / (float) max);
                paint.setColor(hours[h] == 0 ? 0x1AFFFFFF : h >= 22 || h < 5 ? COOL : h >= 17 ? WARM : SAND);
                c.drawLine(cx + dx * inner, cy + dy * inner, cx + dx * reach, cy + dy * reach, paint);
            }
            float lr = outer + 9 * d, mid = text.getTextSize() * 0.35f;
            c.drawText("0", cx, cy - lr + mid, text);
            c.drawText("12", cx, cy + lr + mid, text);
            c.drawText("6", cx + lr, cy + mid, text);
            c.drawText("18", cx - lr, cy + mid, text);
        }
    }
}
