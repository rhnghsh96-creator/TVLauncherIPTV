package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The home order is an explicit ranking, so any mix of pinned, placed, plain and channel tiles sorts without error. */
public class HomeRankTest {
    private static final String CH = HomeChannels.PREFIX;

    private static List<String> rank(List<String> in, List<String> pinned, List<String> order, List<String> chOrder) {
        List<String> l = new ArrayList<>(in);
        // label = id; "s." prefix marks a system app
        AppAdapter.rank(l, p -> p, p -> p.startsWith("s."), p -> p, pinned, order, chOrder);
        return l;
    }

    @Test
    public void mixThatUsedToFormACycle() {
        // Channel A and B are not in `order`, app X is: the old rules put channels by their added order, an
        // ordered app before a channel not in `order`, yet two plain apps by name, which together formed cycles.
        List<String> all = Arrays.asList(CH + "a", "x", CH + "b", "d.zed", "s.cam", "d.alpha");
        List<String> got = rank(all, Collections.emptyList(), Arrays.asList("x"), Arrays.asList(CH + "b", CH + "a"));
        assertEquals(Arrays.asList("x", "d.alpha", "d.zed", "s.cam", CH + "b", CH + "a"), got);
    }

    @Test
    public void pinnedThenOrderedThenRestThenChannels() {
        List<String> all = Arrays.asList(CH + "n", "o2", "p2", "z", "o1", "p1", CH + "placed");
        List<String> got = rank(all, Arrays.asList("p1", "p2"), Arrays.asList("o1", "o2", CH + "placed"), Arrays.asList(CH + "n"));
        assertEquals(Arrays.asList("p1", "p2", "o1", "o2", CH + "placed", "z", CH + "n"), got);
    }

    @Test
    public void neverThrowsAndIsSameForAnyStartingOrder() {
        Random r = new Random(7);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 60; i++) ids.add((i % 3 == 0 ? CH : i % 3 == 1 ? "s." : "d.") + i);
        List<String> pinned = new ArrayList<>(ids.subList(0, 4));
        List<String> order = new ArrayList<>(ids.subList(10, 30));
        Collections.shuffle(order, r);
        List<String> chOrder = new ArrayList<>();
        for (String s : ids) if (s.startsWith(CH)) chOrder.add(s);
        List<String> first = rank(ids, pinned, order, chOrder);
        for (int k = 0; k < 20; k++) {
            List<String> shuffled = new ArrayList<>(ids);
            Collections.shuffle(shuffled, r);
            assertEquals(first, rank(shuffled, pinned, order, chOrder));
        }
    }
}
