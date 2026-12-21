package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** IPTV's title-page buttons and quick menu, worded as Encore's (29 Nov). `./gradlew testDebugUnitTest` */
public class IptvUxTest {

    @Test
    public void favouriteSaysWhatOkWillDo() {
        assertEquals("Add to favourites", IptvStore.favouriteLabel(false));
        assertEquals("Remove from favourites", IptvStore.favouriteLabel(true));
        assertEquals("Added to your favourites", IptvStore.favouriteNotice(true));
        assertEquals("Removed from your favourites", IptvStore.favouriteNotice(false));
    }

    @Test
    public void quickMenuOfATitle() {
        List<Integer> order = IptvStore.quickOrder(false, true, 0);
        assertEquals(Arrays.asList(IptvStore.Q_PLAY, IptvStore.Q_FAV, Library.WATCHLIST, Library.LIKED, Library.DISLIKED,
                Library.WATCHED, IptvStore.Q_PAGE), order);
        int flags = Library.WATCHLIST | Library.WATCHED;
        String[] want = {"Play", "Remove from favourites", "Remove from watchlist", "Like", "Dislike", "Mark unwatched", "Open its page"};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i], IptvStore.quickWord(order.get(i), "Play", true, flags, Collections.<String>emptyList()));
        }
    }

    @Test
    public void quickMenuOfAChannelHasNoMarks() {
        assertEquals(Arrays.asList(IptvStore.Q_PLAY, IptvStore.Q_FAV), IptvStore.quickOrder(true, true, 0));
        assertEquals("Add to favourites", IptvStore.quickWord(IptvStore.Q_FAV, "Play", false, 0, Collections.<String>emptyList()));
    }

    @Test
    public void continueWatchingKeepsItsOwnRowAfterPlay() {
        List<String> extras = Collections.singletonList("Remove from Continue Watching");
        List<Integer> order = IptvStore.quickOrder(false, true, 1);
        assertEquals(IptvStore.Q_PLAY, (int) order.get(0));
        assertEquals("Remove from Continue Watching", IptvStore.quickWord(order.get(1), "Play", false, 0, extras));
        assertEquals(IptvStore.Q_FAV, (int) order.get(2));
    }

    @Test
    public void playSaysResumeWithTimeLeft() {
        assertEquals("Play", IptvStore.playWords(null, false));
        assertEquals("Play", IptvStore.playWords(null, true));
        IptvStore.Seen begun = new IptvStore.Seen();
        begun.pos = 30 * 60_000L;
        begun.dur = 102 * 60_000L;
        assertEquals("Resume  ·  1h 12m left", IptvStore.playWords(begun, false));
        IptvStore.Seen barely = new IptvStore.Seen();
        barely.pos = 10_000;
        barely.dur = 102 * 60_000L;
        assertEquals("Play", IptvStore.playWords(barely, false));             // as the page's Play: not begun yet
        IptvStore.Seen next = new IptvStore.Seen();
        next.pos = IptvStore.UP_NEXT;
        next.dur = 1;
        assertEquals("Play the next episode", IptvStore.playWords(next, false));
    }

    @Test
    public void likeOrDislikeSaysItMarkedWatched() {
        int liked = Library.marked(0, Library.LIKED);
        assertEquals("Liked  ·  marked watched", IptvStore.markNotice(Library.LIKED, 0, liked, false));
        int disliked = Library.marked(0, Library.DISLIKED);
        assertEquals("Disliked  ·  marked watched", IptvStore.markNotice(Library.DISLIKED, 0, disliked, false));
        assertEquals("Marked watched  ·  removed from Continue Watching",
                IptvStore.markNotice(Library.WATCHED, 0, Library.WATCHED, true));
        assertEquals("Removed from your watchlist", IptvStore.markNotice(Library.WATCHLIST, Library.WATCHLIST, 0, false));
    }

    // The viewer's own marks are found on the stick by name and year, as the catalogue's answer is.
    @Test
    public void markedTitleIsFoundAmongTheViewersOwn() {
        Xtream.Item x = new Xtream.Item();
        x.kind = Xtream.MOVIES;
        x.clean = "Dune Part Two";
        x.year = "2024";
        String[] dune = {"Dune: Part Two", "2024", "92", "tm693134", "US", ""};
        String[] show = {"Dune: Part Two", "2024", "", "ts1", "US", ""};
        String[] old = {"Dune", "1984", "", "tm841", "US", ""};
        List<String[]> mine = Arrays.asList(old, show, dune);
        assertSame(dune, IptvActivity.pick(x, x.clean, mine));
        x.clean = "Arrival";
        assertNull(IptvActivity.pick(x, x.clean, mine));
    }
}
