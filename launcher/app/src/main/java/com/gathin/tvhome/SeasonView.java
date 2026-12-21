package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.Calendar;
import java.util.Random;

/**
 * Seasonal dress (an extra): a few flakes of snow drifting down in winter, a few leaves in autumn, drawn over
 * the wallpaper and under everything else. Two dozen small shapes, moved a little each frame; nothing in
 * spring or summer. It stops drawing whenever it is not on screen.
 */
final class SeasonView extends View {

    private static final int COUNT = 22;
    private final float[] x = new float[COUNT], y = new float[COUNT], size = new float[COUNT], speed = new float[COUNT],
            sway = new float[COUNT];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final int season;          // 0 none, 1 snow, 2 leaves
    private long last;

    SeasonView(Context c) {
        super(c);
        int month = Calendar.getInstance().get(Calendar.MONTH);
        season = month == Calendar.DECEMBER || month <= Calendar.FEBRUARY ? 1
                : month >= Calendar.SEPTEMBER && month <= Calendar.NOVEMBER ? 2 : 0;
        for (int i = 0; i < COUNT; i++) {
            x[i] = random.nextFloat();
            y[i] = random.nextFloat();
            size[i] = 0.6f + random.nextFloat();
            speed[i] = 0.02f + random.nextFloat() * 0.03f;
            sway[i] = random.nextFloat() * 6.28f;
        }
    }

    /** True when there is something to show this month. */
    boolean inSeason() {
        return season != 0;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (season == 0) return;
        if (getContext() instanceof MainActivity && ((MainActivity) getContext()).today != null
                && ((MainActivity) getContext()).today.isOpen()) {
            postInvalidateDelayed(1000);          // covered by a full page: look again in a second
            return;
        }
        long now = System.currentTimeMillis();
        float dt = last == 0 ? 0f : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        float d = getResources().getDisplayMetrics().density, w = getWidth(), h = getHeight();
        for (int i = 0; i < COUNT; i++) {
            y[i] += speed[i] * dt * (season == 1 ? 1f : 1.4f);
            sway[i] += dt * 0.8f;
            if (y[i] > 1.05f) {
                y[i] = -0.05f;
                x[i] = random.nextFloat();
            }
            float px = (x[i] + (float) Math.sin(sway[i]) * 0.012f) * w, py = y[i] * h, r = size[i] * d * (season == 1 ? 1.6f : 3.2f);
            if (season == 1) {
                paint.setColor(0x8CFFFFFF);
                c.drawCircle(px, py, r, paint);
            } else {
                paint.setColor(i % 3 == 0 ? 0x99D98A2B : i % 3 == 1 ? 0x99B5541C : 0x99E0B040);
                c.save();
                c.rotate((float) Math.toDegrees(sway[i]), px, py);
                c.drawOval(px - r, py - r * 0.55f, px + r, py + r * 0.55f, paint);
                c.restore();
            }
        }
        // Snow and leaves drift slowly: 20 frames a second is plenty, and leaves the stick time for everything
        // else on screen. While a full page covers the home screen nothing is drawn at all.
        if (!isShown()) return;
        boolean covered = getContext() instanceof MainActivity && ((MainActivity) getContext()).today != null
                && ((MainActivity) getContext()).today.isOpen();
        postInvalidateDelayed(covered ? 1000 : 50);
    }
}
