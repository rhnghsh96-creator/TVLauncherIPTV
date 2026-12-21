package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** What the Guide lists after the favourites when no Live TV section was opened, and which logos go on light tiles. */
public class GuideSectionsTest {

    private static Xtream.Cat cat(String id, String name) {
        Xtream.Cat c = new Xtream.Cat();
        c.id = id;
        c.name = name;
        return c;
    }

    private static List<String> ids(Object[] sec) {
        List<String> out = new ArrayList<>();
        @SuppressWarnings("unchecked") List<Xtream.Cat> in = (List<Xtream.Cat>) sec[1];
        for (Xtream.Cat c : in) out.add(c.id);
        return out;
    }

    private final List<Xtream.Cat> cats = Arrays.asList(cat("1", "Bulgaria"), cat("2", "UK | Entertainment"), cat("3", "UK Sports"),
            cat("4", "Hindi Movies"), cat("5", "USA | News"), cat("6", "Bulgaria Sport"), cat("7", "Hindi Sports"));

    @Test
    public void withNoLanguageChosenEnglishChannelsSportsFirstAndNoForeignOnes() {
        List<Object[]> secs = IptvActivity.guideSections(cats, Collections.<String>emptyList());
        assertEquals(2, secs.size());
        assertEquals("Sports", secs.get(0)[0]);
        assertEquals(Collections.singletonList("3"), ids(secs.get(0)));
        assertEquals("English", secs.get(1)[0]);
        assertEquals(Arrays.asList("2", "5"), ids(secs.get(1)));
    }

    @Test
    public void theOwnersLanguagesDecide() {
        List<Object[]> secs = IptvActivity.guideSections(cats, Collections.singletonList("hindi"));
        assertEquals("Sports", secs.get(0)[0]);
        assertEquals(Collections.singletonList("7"), ids(secs.get(0)));
        assertEquals(Collections.singletonList("4"), ids(secs.get(1)));
    }

    @Test
    public void nothingInThoseLanguagesGivesNoSections() {
        assertTrue(IptvActivity.guideSections(Collections.singletonList(cat("1", "Bulgaria")), Collections.<String>emptyList()).isEmpty());
    }

    @Test
    public void darkLogosGoOnALightTile() {
        assertTrue(GuideActivity.darkLogo(0.1f));
        assertFalse(GuideActivity.darkLogo(0.8f));
        assertFalse(GuideActivity.darkLogo(0.5f));
    }
}
