package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Bug hunt 3, IPTV: the pure logic behind the fixes. */
public class HuntFix3IptvTest {

    @Test
    public void bigRowIsCappedWithLiveFirst() {
        List<Integer> games = new ArrayList<>();
        for (int i = 0; i < 40; i++) games.add(i);
        List<Integer> out = IptvActivity.capBig(games, g -> g >= 35);       // 35..39 are live
        assertEquals(IptvActivity.BIG_MAX, out.size());
        assertEquals(Arrays.asList(35, 36, 37, 38, 39, 0), out.subList(0, 6));
    }

    @Test
    public void aShortBigRowKeepsItsOrder() {
        assertEquals(Arrays.asList(1, 2, 3), IptvActivity.capBig(Arrays.asList(1, 2, 3), g -> false));
    }

    @Test
    public void likeQueueChangeIsSeen() {
        List<String[]> shown = new ArrayList<>(Collections.singletonList(new String[]{"a"}));
        assertFalse(IptvActivity.askChanged(shown, new ArrayList<>(Collections.singletonList(new String[]{"a"}))));
        assertTrue(IptvActivity.askChanged(shown, new ArrayList<String[]>()));
        assertTrue(IptvActivity.askChanged(null, shown));
        assertFalse(IptvActivity.askChanged(null, new ArrayList<String[]>()));
        assertTrue(IptvActivity.askChanged(shown, new ArrayList<>(Collections.singletonList(new String[]{"b"}))));
    }
}
