package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Small weather glyphs drawn in code: no image files, crisp at any size. */
final class WeatherIcon extends Drawable {

    static final int CLEAR = 0, PARTLY = 1, CLOUDY = 2, FOG = 3, RAIN = 4, SNOW = 5, STORM = 6;

    /** Added to a kind for an hour after dark: the sun becomes a moon. */
    static final int NIGHT = 10;

    private final int kind;
    private final boolean night;
    private final Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG), cloud = new Paint(Paint.ANTI_ALIAS_FLAG),
            drop = new Paint(Paint.ANTI_ALIAS_FLAG);

    WeatherIcon(int kind) {
        this.kind = kind % NIGHT;
        this.night = kind >= NIGHT;
        sun.setColor(night ? 0xFFE9EEF8 : 0xFFFFC857);
        cloud.setColor(0xF2FFFFFF);
        drop.setColor(0xFF7CC4FF);
        drop.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Category for a WMO weather code. */
    static int kindOf(int code) {
        if (code <= 1) return CLEAR;
        if (code == 2) return PARTLY;
        if (code == 3) return CLOUDY;
        if (code == 45 || code == 48) return FOG;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return SNOW;
        if (code >= 95) return STORM;
        return RAIN;
    }

    static String name(int kind) {
        return new String[]{"Clear", "Partly cloudy", "Cloudy", "Fog", "Rain", "Snow", "Storms"}[kind % NIGHT];
    }

    @Override
    public void draw(Canvas c) {
        float s = Math.min(getBounds().width(), getBounds().height());
        c.save();
        c.translate(getBounds().left, getBounds().top);
        if (kind == CLEAR) {
            sun(c, s * 0.5f, s * 0.5f, s * 0.24f, s);
        } else if (kind == PARTLY) {
            sun(c, s * 0.66f, s * 0.34f, s * 0.17f, s);
            cloud(c, s, 0.06f, 0.40f, 0.78f);
        } else {
            boolean wet = kind == RAIN || kind == SNOW || kind == STORM;
            cloud(c, s, 0.10f, wet ? 0.16f : 0.26f, 0.80f);
            if (kind == FOG) {
                drop.setColor(0xCCFFFFFF);
                drop.setStrokeWidth(s * 0.06f);
                c.drawLine(s * 0.2f, s * 0.80f, s * 0.8f, s * 0.80f, drop);
                c.drawLine(s * 0.3f, s * 0.92f, s * 0.7f, s * 0.92f, drop);
            } else if (kind == RAIN) {
                drop.setStrokeWidth(s * 0.07f);
                for (float x : new float[]{0.34f, 0.52f, 0.70f}) c.drawLine(s * x, s * 0.72f, s * (x - 0.07f), s * 0.90f, drop);
            } else if (kind == SNOW) {
                drop.setColor(0xFFFFFFFF);
                for (float x : new float[]{0.32f, 0.50f, 0.68f}) c.drawCircle(s * x, s * 0.82f, s * 0.05f, drop);
            } else if (kind == STORM) {
                Path bolt = new Path();
                bolt.moveTo(s * 0.54f, s * 0.60f);
                bolt.lineTo(s * 0.38f, s * 0.80f);
                bolt.lineTo(s * 0.50f, s * 0.80f);
                bolt.lineTo(s * 0.42f, s * 0.98f);
                bolt.lineTo(s * 0.66f, s * 0.73f);
                bolt.lineTo(s * 0.54f, s * 0.73f);
                bolt.close();
                c.drawPath(bolt, sun);
            }
        }
        c.restore();
    }

    private void sun(Canvas c, float cx, float cy, float r, float s) {
        if (night) {      // a crescent moon: a disc with a bite taken from its upper right
            Path moon = new Path(), bite = new Path();
            moon.addCircle(cx, cy, r * 1.35f, Path.Direction.CW);
            bite.addCircle(cx + r * 0.62f, cy - r * 0.48f, r * 1.12f, Path.Direction.CW);
            moon.op(bite, Path.Op.DIFFERENCE);
            c.drawPath(moon, sun);
            return;
        }
        c.drawCircle(cx, cy, r, sun);
        sun.setStrokeWidth(s * 0.055f);
        sun.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4;
            float x = (float) Math.cos(a), y = (float) Math.sin(a);
            c.drawLine(cx + x * r * 1.4f, cy + y * r * 1.4f, cx + x * r * 1.85f, cy + y * r * 1.85f, sun);
        }
    }

    /** A cloud whose box starts at (left, top) and is `width` wide, all as fractions of the icon size. */
    private void cloud(Canvas c, float s, float left, float top, float width) {
        float l = s * left, t = s * top, w = s * width, h = w * 0.55f;
        c.drawRoundRect(new RectF(l, t + h * 0.45f, l + w, t + h), h * 0.28f, h * 0.28f, cloud);
        c.drawCircle(l + w * 0.34f, t + h * 0.48f, h * 0.34f, cloud);
        c.drawCircle(l + w * 0.62f, t + h * 0.36f, h * 0.42f, cloud);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
