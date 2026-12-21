package com.gathin.tvhome;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * A picture of a fixed size on a page (a poster, a still, a face). An ImageView asks for a layout of the whole
 * screen each time it is given a picture of a different size; these never change size, so that request is
 * dropped. `shown` runs once a picture has been set, to fade it in. Shared by the home screen and IPTV.
 */
final class Art extends ImageView {
    private boolean changing;
    /** Run once a picture has been set (to fade it in). */
    Runnable shown;

    Art(Context c) {
        super(c);
    }

    @Override
    public void setImageDrawable(Drawable d) {
        changing = true;
        super.setImageDrawable(d);
        changing = false;
        fit();
        if (d != null && shown != null) shown.run();
    }

    @Override
    public void requestLayout() {
        if (!changing) super.requestLayout();
    }

    /**
     * Fills the box like a centre crop, but takes the cut more from the bottom than the top: 0 keeps the very top
     * of the picture, 0.5 is an even centre crop. Wide stills of people read best around 0.2 (heads stay in).
     */
    void cropFromTop(float at) {
        topAt = Math.max(0f, Math.min(1f, at));
        setScaleType(ScaleType.MATRIX);
        fit();
    }

    private float topAt = -1f;

    @Override
    protected boolean setFrame(int l, int t, int r, int b) {
        boolean changed = super.setFrame(l, t, r, b);
        fit();
        return changed;
    }

    private void fit() {
        Drawable d = getDrawable();
        if (topAt < 0 || d == null) return;
        int vw = getWidth() - getPaddingLeft() - getPaddingRight(), vh = getHeight() - getPaddingTop() - getPaddingBottom();
        int dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        if (vw <= 0 || vh <= 0 || dw <= 0 || dh <= 0) return;
        float scale = Math.max(vw / (float) dw, vh / (float) dh);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(scale, scale);
        m.postTranslate((vw - dw * scale) / 2f, (vh - dh * scale) * topAt);
        setImageMatrix(m);
    }
}
