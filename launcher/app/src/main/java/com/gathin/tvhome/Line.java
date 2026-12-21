package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A thin line showing how much has been watched; dark while it sits on something selected (white). */
final class Line extends View {
    final float done;
    boolean dark;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Line(Context c, float done) {
        super(c);
        this.done = done;
    }

    void setDark(boolean on) {
        if (dark == on) return;
        dark = on;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float h = getHeight(), w = getWidth(), r = h / 2f;
        paint.setColor(dark ? 0x4016161A : 0x66FFFFFF);
        c.drawRoundRect(0, 0, w, h, r, r, paint);
        paint.setColor(dark ? 0xFF16161A : 0xFFFFFFFF);
        c.drawRoundRect(0, 0, Math.max(h, w * Math.max(0f, Math.min(1f, done))), h, r, r, paint);
    }
}
