package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The main page's parts: each keeps its section-bar names with its sections, in the order they were added. */
public class EncoreOrderTest {
    @Test
    public void aPartKeepsItsNamesAndSectionsTogether() {
        final List<String> drawn = new ArrayList<>();
        Today.Part p = new Today.Part();
        p.add("Genres", "GENRES", () -> drawn.add("heading"));
        p.add(() -> drawn.add("shelf"));
        p.add("Hindi", "IN HINDI", () -> drawn.add("hindi"));
        assertEquals(2, p.jumps.size());
        assertArrayEquals(new String[]{"Genres", "GENRES"}, p.jumps.get(0));
        assertArrayEquals(new String[]{"Hindi", "IN HINDI"}, p.jumps.get(1));
        for (Runnable r : p.sections) r.run();
        assertEquals(java.util.Arrays.asList("heading", "shelf", "hindi"), drawn);
    }
}
