package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** The player's round 6: what is kept per series, Encore's marks from the player, the ask-later queue, now/next. */
public class FeatR6PlayerTest {

    private static final long DAY = 24 * 3600_000L;

    // ---- kept per series / film ----

    @Test
    public void lookRoundTrips() {
        assertArrayEquals(new int[]{2, 750, PictureMode.DYNAMIC}, IptvStore.readLook(IptvStore.writeLook(2, 750, PictureMode.DYNAMIC)));
        assertArrayEquals(new int[]{0, -1250, -1}, IptvStore.readLook(IptvStore.writeLook(0, -1250, -1)));
    }

    @Test
    public void nothingKeptStartsMediumOnTimeAndNoPicture() {
        assertArrayEquals(new int[]{1, 0, -1}, IptvStore.readLook(""));
        assertArrayEquals(new int[]{1, 0, -1}, IptvStore.readLook(null));
        assertArrayEquals(new int[]{1, 0, -1}, IptvStore.readLook("x,y"));
    }

    @Test
    public void keptValuesAreKeptInRange() {
        assertArrayEquals(new int[]{2, SubDelay.MAX_MS, PictureMode.NAMES.length - 1}, IptvStore.readLook("9,99999,99"));
        assertEquals(250, SubDelay.clamp(260));
        assertEquals(-SubDelay.MAX_MS, SubDelay.clamp(-20_000));
    }

    @Test
    public void aSeriesPictureWinsOverTheLastOneChosen() {
        assertEquals(PictureMode.WARM, IptvStore.pictureFor(PictureMode.WARM, PictureMode.DYNAMIC));
        assertEquals(PictureMode.DYNAMIC, IptvStore.pictureFor(-1, PictureMode.DYNAMIC));
        assertEquals(PictureMode.NORMAL, IptvStore.pictureFor(-1, 42));
    }

    @Test
    public void forgettingCoversAudioSubtitlesAndTheRest() {
        assertEquals(Arrays.asList("iptv_track_a_2:9", "iptv_track_s_2:9", "iptv_look_2:9"), Arrays.asList(IptvStore.keptFor("2:9")));
    }

    // ---- Encore marks ----

    @Test
    public void onlyAFilmPastItsCreditsIsMarkedWatched() {
        assertTrue(IptvStore.filmDone(false, false, 94, 100));
        assertFalse(IptvStore.filmDone(false, false, 90, 100));
        assertFalse(IptvStore.filmDone(false, true, 99, 100));      // an episode: the series is not watched
        assertFalse(IptvStore.filmDone(true, false, 99, 100));
        assertFalse(IptvStore.filmDone(false, false, 99, 0));
    }

    @Test
    public void theQuestionIsNotForLiveKidsAnsweredOrMarked() {
        assertTrue(IptvStore.mayAsk(false, false, false, Library.WATCHED | Library.WATCHLIST));
        assertFalse(IptvStore.mayAsk(true, false, false, 0));
        assertFalse(IptvStore.mayAsk(false, true, false, 0));
        assertFalse(IptvStore.mayAsk(false, false, true, 0));
        assertFalse(IptvStore.mayAsk(false, false, false, Library.LIKED));
        assertFalse(IptvStore.mayAsk(false, false, false, Library.DISLIKED | Library.WATCHED));
    }

    @Test
    public void answersSetLikeDislikeOrNothing() {
        assertEquals(Library.LIKED, IptvStore.answerFlag(0));
        assertEquals(Library.DISLIKED, IptvStore.answerFlag(1));
        assertEquals(0, IptvStore.answerFlag(2));
    }

    // ---- ask later ----

    private static String[] film(String key) {
        return new String[]{key, "Name " + key, "film", "2020", ""};
    }

    @Test
    public void fortyPercentIsEnough() {
        assertTrue(IptvStore.watchedEnough(40, 100));
        assertFalse(IptvStore.watchedEnough(39, 100));
        assertFalse(IptvStore.watchedEnough(50, 0));
    }

    @Test
    public void queueIsNewestFirstAndAtMostThree() {
        String q = "";
        for (int i = 1; i <= 5; i++) q = IptvStore.queued(q, "", film("1:" + i), i * 1000L);
        List<String[]> got = IptvStore.pending(q, "", 6000L, IptvStore.ASK_MOST, e -> false);
        assertEquals(3, got.size());
        assertEquals("1:5", got.get(0)[0]);
        assertEquals("1:3", got.get(2)[0]);
        assertArrayEquals(new String[]{"1:5", "Name 1:5", "film", "2020", ""}, got.get(0));
    }

    @Test
    public void aTitleIsQueuedOnceAndKeepsItsDay() {
        String q = IptvStore.queued("", "", film("2:7"), 1000L);
        assertEquals(q, IptvStore.queued(q, "", film("2:7"), 5 * DAY));
        assertEquals(1, IptvStore.pending(q, "", 2000L, 3, e -> false).size());
    }

    @Test
    public void entriesExpireAfterFourteenDays() {
        String q = IptvStore.queued("", "", film("1:1"), 0L);
        assertEquals(1, IptvStore.pending(q, "", 13 * DAY, 3, e -> false).size());
        assertEquals(0, IptvStore.pending(q, "", 14 * DAY, 3, e -> false).size());
        // and they go when the queue is next written
        String later = IptvStore.queued(q, "", film("1:2"), 15 * DAY);
        assertFalse(later.contains("1:1\t"));
    }

    @Test
    public void askedTitlesNeverComeBack() {
        String asked = IptvStore.withKey("", "2:9", IptvStore.ASKED_KEEP);
        assertTrue(IptvStore.hasKey(asked, "2:9"));
        assertFalse(IptvStore.hasKey(asked, "2:"));
        assertEquals("", IptvStore.queued("", asked, new String[]{"2:9", "Show", "series", "", ""}, 1L));
        String q = IptvStore.queued("", "", new String[]{"2:9", "Show", "series", "", ""}, 1L);
        assertEquals(0, IptvStore.pending(q, asked, 2L, 3, e -> false).size());
        assertEquals("", IptvStore.without(q, "2:9"));
    }

    @Test
    public void markedTitlesAreLeftOutAtReadTime() {
        String q = IptvStore.queued(IptvStore.queued("", "", film("1:1"), 1L), "", film("1:2"), 2L);
        List<String[]> got = IptvStore.pending(q, "", 3L, 3, e -> e[0].equals("1:2"));
        assertEquals(1, got.size());
        assertEquals("1:1", got.get(0)[0]);
    }

    @Test
    public void askedListKeepsTheNewestAndNoTwins() {
        String l = "";
        for (int i = 0; i < 5; i++) l = IptvStore.withKey(l, "k" + i, 3);
        l = IptvStore.withKey(l, "k3", 3);
        assertEquals("k3\nk4\nk2", l);
    }

    // ---- now and next, versions ----

    private static IptvDb.Show show(String t, long start, long stop) {
        IptvDb.Show s = new IptvDb.Show();
        s.title = t;
        s.start = start;
        s.stop = stop;
        return s;
    }

    @Test
    public void nowAndNextInWords() {
        java.text.SimpleDateFormat at = new java.text.SimpleDateFormat("h:mm", java.util.Locale.US);
        at.setTimeZone(TimeZone.getTimeZone("UTC"));
        long h = 3600_000L;
        List<IptvDb.Show> l = new ArrayList<>(Arrays.asList(show("Old", 0, 8 * h), show("News", 8 * h, 9 * h), show("Film", 9 * h, 11 * h)));
        assertEquals("Now: News until 9:00   ·   Next: Film", IptvStore.nowNext(l, 8 * h + 5, at));
        assertEquals("Next: News", IptvStore.nowNext(l.subList(1, 2), 7 * h, at));
        assertEquals("", IptvStore.nowNext(new ArrayList<>(), 0, at));
    }

    @Test
    public void versionsInAFewWords() {
        assertEquals("English   ·   4K", IptvStore.versionWords("english", 3, ""));
        assertEquals("Filmed in a cinema", IptvStore.versionWords("", -1, ""));
        assertEquals("Tamil", IptvStore.versionWords("", 0, "Tamil"));
        assertEquals("Standard", IptvStore.versionWords("", 0, ""));
    }
}
