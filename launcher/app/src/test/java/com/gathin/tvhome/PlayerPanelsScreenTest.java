package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;

/**
 * The player's side panels, built the way the player builds them, walked with the remote from the first row to
 * the last. After every press: no finding from the layout checker, the heading's pixels unchanged (nothing drawn
 * over it), the selected row wholly inside the list with the next row showing.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, qualifiers = TvScreen.TV)
public class PlayerPanelsScreenTest {

    /** The Options sheet as it is for a film with several tracks: long enough to scroll. */
    private List<View> optionsSheet(TvScreen s, LinearLayout[] panelOut) {
        LinearLayout p = PlayerPanels.panel(s.activity, "Options");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s.px(360), -2, Gravity.END | Gravity.TOP);
        lp.setMargins(s.px(24), s.px(24), s.px(24), s.px(24));
        s.root.addView(p, lp);
        LinearLayout body = PlayerPanels.listIn(p);
        List<View> rows = new ArrayList<>();
        PlayerPanels.label(body, "AUDIO");
        for (String a : new String[]{"English · 5.1 · Dolby Digital Plus", "English · Stereo", "Hindi · Stereo · Dubbed"}) rows.add(PlayerPanels.row(body, a, rows.isEmpty(), () -> {}));
        PlayerPanels.label(body, "SUBTITLES");
        for (String a : new String[]{"Off", "English", "English · for the hard of hearing", "Find subtitles…"}) rows.add(PlayerPanels.row(body, a, false, () -> {}));
        rows.add(PlayerPanels.row(body, "Size · Medium", false, () -> {}));
        rows.add(PlayerPanels.row(body, "Timing · 0.0 s ‹ ›", false, () -> {}));
        PlayerPanels.label(body, "SOUND");
        for (String a : new String[]{"Normal", "Clear voices", "More bass", "Night: quiet and even", "Louder"}) rows.add(PlayerPanels.row(body, a, a.equals("Clear voices"), () -> {}));
        PlayerPanels.label(body, "PICTURE   ·   DYNAMIC SUGGESTED");
        for (String a : PictureMode.NAMES) rows.add(PlayerPanels.row(body, a, a.equals("Normal"), () -> {}));
        PlayerPanels.label(body, "PICTURE SIZE");
        for (String a : new String[]{"Fit the screen", "Fill the screen", "Stretch"}) rows.add(PlayerPanels.row(body, a, a.startsWith("Fit"), () -> {}));
        PlayerPanels.label(body, "SPEED");
        for (String a : new String[]{"0.75×", "Normal", "1.25×", "1.5×"}) rows.add(PlayerPanels.row(body, a, a.equals("Normal"), () -> {}));
        panelOut[0] = p;
        return rows;
    }

    @Test
    public void optionsSheetStaysReadableFromTopToBottom() {
        TvScreen s = new TvScreen();
        LinearLayout[] panel = new LinearLayout[1];
        List<View> rows = optionsSheet(s, panel);
        assertTrue("first row takes focus", s.focus(rows.get(0)));
        View heading = panel[0].getChildAt(0);
        ScrollView list = (ScrollView) ((android.view.ViewGroup) panel[0].getChildAt(1)).getChildAt(0);
        Rect head = new Rect();
        heading.getGlobalVisibleRect(head);
        Bitmap before = crop(s.picture(), head);
        s.save("player-options-top");
        s.assertClean("Options, first row");

        for (int i = 1; i < rows.size(); i++) {
            s.press(KeyEvent.KEYCODE_DPAD_DOWN);
            View f = s.focused();
            assertNotNull("focus lost after " + i + " presses", f);
            assertEquals("Down moves one row at a time", rows.get(i), f);
            s.assertClean("Options, row " + (i + 1) + " of " + rows.size());
            assertTrue("heading drawn over at row " + (i + 1), same(before, crop(s.picture(), head)));
            assertWhollyShown(list, f, "row " + (i + 1));
            if (i < rows.size() - 1) assertPeeks(list, rows.get(i + 1), "row " + (i + 2));
            if (i == rows.size() / 2) s.save("player-options-middle");
        }
        s.save("player-options-bottom");
    }

    @Test
    public void backupListWithALongTitleKeepsItsHeadingOnOneLine() {
        TvScreen s = new TvScreen();
        LinearLayout p = PlayerPanels.panel(s.activity, "Backup options for ESPN Deportes HD · Real Madrid at Barcelona");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s.px(360), -2, Gravity.START | Gravity.TOP);
        lp.setMargins(s.px(24), s.px(24), s.px(24), s.px(24));
        s.root.addView(p, lp);
        LinearLayout body = PlayerPanels.listIn(p);
        List<View> rows = new ArrayList<>();
        for (int i = 1; i <= 25; i++) rows.add(PlayerPanels.row(body, "US: ESPN Deportes FHD backup " + i + " · the longest channel name the provider sends", i == 1, () -> {}));
        assertTrue("first row takes focus", s.focus(rows.get(0)));
        s.save("player-backups-top");
        s.assertClean("Backups, first row");
        for (int i = 1; i < rows.size(); i++) {
            s.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("Down moves one row at a time", rows.get(i), s.focused());
            s.assertClean("Backups, row " + (i + 1));
        }
        s.save("player-backups-bottom");
    }

    /** The selected row lies wholly inside the list's box. */
    private static void assertWhollyShown(ScrollView list, View row, String which) {
        Rect box = new Rect(), r = new Rect();
        list.getGlobalVisibleRect(box);
        int[] at = new int[2];
        row.getLocationOnScreen(at);
        r.set(at[0], at[1], at[0] + row.getWidth(), at[1] + row.getHeight());
        assertTrue(which + " is cut by the list's edge: row " + r + " list " + box, box.top <= r.top && r.bottom <= box.bottom);
    }

    /** At least a quarter of the next row shows below the selected one. */
    private static void assertPeeks(ScrollView list, View next, String which) {
        Rect box = new Rect();
        list.getGlobalVisibleRect(box);
        int[] at = new int[2];
        next.getLocationOnScreen(at);
        int shown = Math.min(box.bottom, at[1] + next.getHeight()) - Math.max(box.top, at[1]);
        assertTrue(which + " doesn't show below the selected row (" + shown + " px)", shown >= next.getHeight() / 4);
    }

    private static Bitmap crop(Bitmap b, Rect r) {
        return Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height());
    }

    private static boolean same(Bitmap a, Bitmap b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) if (a.getPixel(x, y) != b.getPixel(x, y)) return false;
        return true;
    }
}
