package com.gathin.tvhome;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

/**
 * A label that changes its words without asking for a layout of the whole screen: it measures and places itself.
 * The app name above the dock changes on every move along it, and each change used to lay out the home screen.
 */
public class QuietText extends TextView {
    private boolean hold;

    public QuietText(Context c, AttributeSet a) {
        super(c, a);
    }

    /** New words, sized in place (the label is positioned with setX/setY, so only its size matters). */
    void setTextInPlace(CharSequence s) {
        hold = true;
        setText(s);
        hold = false;
        // Marks only this label as needing a new size (the request was not passed up), so measure really re-measures
        // the new words instead of keeping the last name's width (which cut "Netflix" to "Netfl").
        forceLayout();
        measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        layout(getLeft(), getTop(), getLeft() + getMeasuredWidth(), getTop() + getMeasuredHeight());
        invalidate();
    }

    @Override
    public void requestLayout() {
        if (!hold) super.requestLayout();
    }
}
