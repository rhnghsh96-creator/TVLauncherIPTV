package com.gathin.tvhome;

import static org.junit.Assert.fail;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import org.robolectric.Robolectric;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.List;

/**
 * A TV screen for the screen tests: 1920×1080 at the Fire TV's density, a dark backdrop, and the same per-frame
 * rule the app's screens run (Ui.keepInk: selected things get dark words). Views are measured, laid out and drawn
 * for real (Robolectric's native graphics), so cut-off buttons, lists over headings and white-on-white show up
 * here as they would on the TV.
 *
 * Test classes need: @RunWith(RobolectricTestRunner.class), @GraphicsMode(NATIVE) and
 * @Config(sdk = 30, qualifiers = TvScreen.TV).
 */
final class TvScreen {

    static final String TV = "w960dp-h540dp-land-television-xhdpi";

    final Activity activity;
    final FrameLayout root;

    TvScreen() {
        // A TV has no touch screen: the whole system out of touch mode, as on the Fire TV, so buttons can be selected.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        root.setBackgroundColor(0xFF050507);
        root.setClipChildren(false);
        activity.setContentView(root);
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            Ui.keepInk();
            return true;
        });
        settle();
    }

    /** Lets layout, animations and posted work finish, then draws a frame (which runs the per-frame rule). */
    void settle() {
        for (int i = 0; i < 3; i++) {
            ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
            View d = activity.getWindow().getDecorView();
            d.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
            d.layout(0, 0, 1920, 1080);
            picture();
        }
    }

    /**
     * Selects a view the way the first remote press does: a TV is never in touch mode, but tests start in it, and in
     * touch mode buttons can't be selected.
     */
    boolean focus(View v) {
        settle();                                   // a view takes focus only once it is laid out
        boolean ok = v.requestFocus();
        settle();
        return ok && v.isFocused() && !v.isInTouchMode();
    }

    /** A remote key press (down and up), then the screen settles. */
    void press(int keyCode) {
        boolean used = activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        // What Android's window does with an arrow nobody used: move the selection to the next thing that way.
        int dir = keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : keyCode == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                : keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT : 0;
        View f = focused();
        if (!used && dir != 0 && f != null) {
            View next = f.focusSearch(dir);
            if (next != null) next.requestFocus(dir);
        }
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        settle();
    }

    /** What is selected now (Robolectric's Activity.getCurrentFocus doesn't follow the selection; the window does). */
    View focused() {
        return activity.getWindow().getDecorView().findFocus();
    }

    Bitmap picture() {
        Bitmap b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        activity.getWindow().getDecorView().draw(new Canvas(b));
        return b;
    }

    /** Saves what the screen looks like now, for a person to look at: app/build/screen-tests/<name>.png. */
    void save(String name) {
        try {
            File dir = new File("build/screen-tests");
            dir.mkdirs();
            try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
                picture().compress(Bitmap.CompressFormat.PNG, 100, o);
            }
        } catch (Exception ignored) {
            // a picture is for looking at; a failed save doesn't fail the test
        }
    }

    /** Fails with every finding of the shared layout checker. */
    void assertClean(String where) {
        List<String> found = LayoutChecker.check(activity.getWindow().getDecorView());
        if (!found.isEmpty()) {
            save("FAILED-" + where);
            fail(where + ":\n  " + String.join("\n  ", found));
        }
    }

    int px(float dp) {
        return (int) (dp * activity.getResources().getDisplayMetrics().density);
    }

    static Duration ms(long n) {
        return Duration.ofMillis(n);
    }
}
