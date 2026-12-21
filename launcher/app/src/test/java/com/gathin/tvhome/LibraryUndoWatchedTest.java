package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** A like or dislike taken back at once takes the watched mark it brought with it; a later one leaves it. */
public class LibraryUndoWatchedTest {

    private static int press(String key, int before, int flag, long at) {
        return Library.undoWatched(key, before, Library.marked(before, flag), flag, at);
    }

    @Test
    public void likeThenUnlikeAtOnceLeavesNothing() {
        int liked = press("a", 0, Library.LIKED, 1000);
        assertEquals(Library.LIKED | Library.WATCHED, liked);
        assertEquals(0, press("a", liked, Library.LIKED, 5000));
    }

    @Test
    public void dislikeThenUndoAtOnceLeavesNothing() {
        int disliked = press("b", 0, Library.DISLIKED, 1000);
        assertEquals(0, press("b", disliked, Library.DISLIKED, 2000));
    }

    @Test
    public void likeSwappedForDislikeThenUndoneLeavesNothing() {
        int liked = press("c", 0, Library.LIKED, 1000);
        int disliked = press("c", liked, Library.DISLIKED, 2000);
        assertEquals(Library.DISLIKED | Library.WATCHED, disliked);
        assertEquals(0, press("c", disliked, Library.DISLIKED, 3000));
    }

    @Test
    public void unlikedLaterStaysWatched() {
        int liked = press("d", 0, Library.LIKED, 1000);
        assertEquals(Library.WATCHED, press("d", liked, Library.LIKED, 1000 + Library.UNDO_MS + 1));
    }

    @Test
    public void watchedBeforeTheLikeStaysWatched() {
        int liked = press("e", Library.WATCHED, Library.LIKED, 1000);
        assertEquals(Library.WATCHED, press("e", liked, Library.LIKED, 2000));
    }

    @Test
    public void watchedMarkedByHandIsTheViewersOwn() {
        int liked = press("f", 0, Library.LIKED, 1000);
        int unwatched = press("f", liked, Library.WATCHED, 1500);
        int again = press("f", unwatched, Library.WATCHED, 1600);
        assertEquals(Library.LIKED | Library.WATCHED, again);
        assertEquals(Library.WATCHED, press("f", again, Library.LIKED, 2000));
    }
}
