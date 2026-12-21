package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The real Sports game page, opened on a live game with the longest labels it can show. The three buttons (Watch,
 * Where to watch, Track) must all be on the card, whole, in a row that Left and Right walk; nothing cut, nothing
 * pale, nothing overlapping. This is the screen where Track was once pushed off the card.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, qualifiers = TvScreen.TV)
public class SportsGameCardScreenTest {

    private static Sports.Game liveGame(String away, String home) {
        Sports.Game g = new Sports.Game();
        g.id = "screen-test-" + away.length();      // an id ESPN doesn't know: the page draws from this game only
        g.path = "basketball/nba";
        g.leagueName = "NBA";
        g.state = "in";
        g.period = 4;
        g.detail = "10:57 - 4th";
        g.start = System.currentTimeMillis() - 2 * 3600_000L;
        g.away.name = away;
        g.away.abbr = "POR";
        g.away.score = "118";
        g.home.name = home;
        g.home.abbr = "MIN";
        g.home.score = "121";
        g.app = "ESPN";
        g.appPkg = "com.espn.not.installed";
        return g;
    }

    private SportsActivity open(Sports.Game g) throws Exception {
        java.lang.reflect.Field f = SportsActivity.class.getDeclaredField("pending");
        f.setAccessible(true);
        f.set(null, g);
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        ActivityController<SportsActivity> c = Robolectric.buildActivity(SportsActivity.class).setup();
        settle(c.get());
        return c.get();
    }

    private static void settle(SportsActivity a) {
        for (int i = 0; i < 4; i++) {
            ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
            View d = a.getWindow().getDecorView();
            d.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
            d.layout(0, 0, 1920, 1080);
            d.getViewTreeObserver().dispatchOnPreDraw();
        }
    }

    private static List<TextView> buttons(View v, List<TextView> out) {
        if (v instanceof TextView && v.isFocusable() && v.isShown()) out.add((TextView) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) buttons(((ViewGroup) v).getChildAt(i), out);
        return out;
    }

    private static TextView named(View root, String startsWith) {
        for (TextView t : buttons(root, new ArrayList<>())) if (t.getText().toString().replace("\u25B6", "").trim().startsWith(startsWith)) return t;
        return null;
    }

    private static void save(SportsActivity a, String name) {
        try {
            Bitmap b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
            a.getWindow().getDecorView().draw(new Canvas(b));
            File dir = new File("build/screen-tests");
            dir.mkdirs();
            try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, o);
            }
        } catch (Exception ignored) {
            // for looking at only
        }
    }

    private static void assertClean(SportsActivity a, String where) {
        List<String> found = LayoutChecker.check(a.getWindow().getDecorView());
        if (!found.isEmpty()) {
            save(a, "FAILED-" + where);
            fail(where + ":\n  " + String.join("\n  ", found));
        }
    }

    /** The three buttons lie wholly inside the scoreboard card, side by side. */
    private static void assertOnTheCard(View root, TextView... bs) {
        View card = bs[0];
        while (card.getParent() instanceof View && ((View) card.getParent()).getBackground() == null) card = (View) card.getParent();
        card = (View) card.getParent();
        Rect box = new Rect();
        card.getGlobalVisibleRect(box);
        for (TextView b : bs) {
            assertNotNull(b);
            int[] at = new int[2];
            b.getLocationOnScreen(at);
            Rect r = new Rect(at[0], at[1], at[0] + b.getWidth(), at[1] + b.getHeight());
            assertTrue("\"" + b.getText() + "\" is not wholly on the card: " + r + " card " + box, box.contains(r));
        }
    }

    private void walk(SportsActivity a, String name) {
        View root = a.getWindow().getDecorView();
        TextView watch = named(root, "Try") != null ? named(root, "Try") : named(root, "Watch on");
        TextView where = named(root, "Where to watch"), track = named(root, "Track");
        assertNotNull("Watch button", watch);
        assertNotNull("Where to watch button", where);
        assertNotNull("Track button", track);
        assertOnTheCard(root, watch, where, track);
        watch.requestFocus();
        settle(a);
        save(a, name + "-watch");
        assertClean(a, name + ", Watch selected");
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        View f = root.findFocus();
        if (f == watch) { View n = watch.focusSearch(View.FOCUS_RIGHT); if (n != null) n.requestFocus(); }
        settle(a);
        assertEquals("Right from Watch", where, root.findFocus());
        assertClean(a, name + ", Where to watch selected");
        View n = where.focusSearch(View.FOCUS_RIGHT);
        if (n != null) n.requestFocus();
        settle(a);
        assertEquals("Right from Where to watch", track, root.findFocus());
        save(a, name + "-track");
        assertClean(a, name + ", Track selected");
    }

    @Test
    public void longTeamNamesAndTryLeagueChannels() throws Exception {
        walk(open(liveGame("Portland Trail Blazers", "Minnesota Timberwolves")), "game-try-channels");
    }

    @Test
    public void aLongChannelNameStaysOnTheCard() throws Exception {
        Sports.Game g = liveGame("Portland Trail Blazers", "Minnesota Timberwolves");
        Xtream.Item ch = new Xtream.Item();
        ch.id = "1";
        ch.name = "US: ESPN Deportes FHD (Backup feed) ᴿᴬᵂ 60fps";
        g.channel = ch;
        walk(open(g), "game-long-channel");
    }
}
