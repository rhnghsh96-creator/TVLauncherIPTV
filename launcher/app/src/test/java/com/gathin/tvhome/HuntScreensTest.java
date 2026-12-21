package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks for the IPTV screen fixes of the 28 Nov hunt (items 56-78). */
public class HuntScreensTest {

    /** A row of `n` cards `pitch` px apart, each `w` x `h`. */
    private static List<int[]> row(int n, int pitch, int w, int h) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new int[]{i * pitch, 0, i * pitch + w, h});
        return out;
    }

    /** The cards other than `at`, and which index in the full row each is. */
    private static int step(List<int[]> all, int at, int dir) {
        List<int[]> others = new ArrayList<>();
        List<Integer> index = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) if (i != at) {
            others.add(all.get(i));
            index.add(i);
        }
        int got = Kit.nextInDirection(all.get(at), others, dir);
        return got < 0 ? -1 : index.get(got);
    }

    @Test
    public void longSoccerRowMovesOneCardEachWay() {
        // 46 game cards 608 px apart (item 56): far past Android 7's int overflow at about 12,850 px.
        List<int[]> games = row(46, 608, 580, 330);
        for (int i = 0; i < 45; i++) assertEquals(i + 1, step(games, i, View.FOCUS_RIGHT));
        for (int i = 1; i < 46; i++) assertEquals(i - 1, step(games, i, View.FOCUS_LEFT));
        assertEquals(-1, step(games, 45, View.FOCUS_RIGHT));
        assertEquals(-1, step(games, 0, View.FOCUS_LEFT));
    }

    @Test
    public void longCategoryListMovesOneRowDown() {
        // Hide categories with 300 rows 108 px apart (item 75).
        List<int[]> rows = new ArrayList<>();
        for (int i = 0; i < 300; i++) rows.add(new int[]{0, i * 108, 900, i * 108 + 100});
        for (int i = 0; i < 299; i++) assertEquals(i + 1, step(rows, i, View.FOCUS_DOWN));
        for (int i = 1; i < 300; i++) assertEquals(i - 1, step(rows, i, View.FOCUS_UP));
    }

    private static Xtream.Episode ep(int season, int num) {
        Xtream.Episode e = new Xtream.Episode();
        e.season = season;
        e.num = num;
        e.id = season + "x" + num;
        return e;
    }

    @Test
    public void specialsComeLastAndEpisodesInOrder() {
        // Item 62: the provider's "0" group is the Specials, and episodes may come out of order.
        List<Xtream.Episode> eps = new ArrayList<>(Arrays.asList(ep(0, 1), ep(0, 2), ep(1, 3), ep(1, 1), ep(2, 1), ep(1, 2)));
        Xtream.sortEpisodes(eps);
        List<String> ids = new ArrayList<>();
        for (Xtream.Episode e : eps) ids.add(e.id);
        assertEquals(Arrays.asList("1x1", "1x2", "1x3", "2x1", "0x1", "0x2"), ids);
        assertEquals("Specials", IptvActivity.seasonName(0));
        assertEquals("Season 3", IptvActivity.seasonName(3));
    }

    private static IptvDb.Show show(long start, long stop) {
        IptvDb.Show s = new IptvDb.Show();
        s.start = start;
        s.stop = stop;
        return s;
    }

    @Test
    public void unsavedScheduleIsShownAsTheSavedOneWouldBe() {
        // Item 63: while a library is written the fetched schedule is returned as is, ended shows left out.
        List<IptvDb.Show> got = Arrays.asList(show(300, 400), show(100, 200), show(200, 300), show(400, 500));
        List<IptvDb.Show> up = IptvDb.upcoming(got, 2, 250);
        assertEquals(2, up.size());
        assertEquals(200, up.get(0).start);
        assertEquals(300, up.get(1).start);
    }

    @Test
    public void accountMarkTellsAccountsApartWithoutShowingThem() {
        // Item 60: only a fingerprint of the account is kept, to see that a different one signed in.
        String a = Xtream.accountMark("http://one.example:80", "alice");
        assertEquals(a, Xtream.accountMark("http://one.example:80", "alice"));
        assertEquals(24, a.length());
        org.junit.Assert.assertNotEquals(a, Xtream.accountMark("http://two.example:80", "alice"));
        org.junit.Assert.assertNotEquals(a, Xtream.accountMark("http://one.example:80", "bob"));
        org.junit.Assert.assertFalse(a.contains("alice"));
    }
}
