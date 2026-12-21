package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** Checks of the name page's rules and the new profile's first picture. `./gradlew testDebugUnitTest` */
public class ProfileFlowTest {

    private static List<String[]> family() {
        List<String[]> all = Profiles.decode("");
        all.add(new String[]{"pabc", "Ravi", "0", "c0", "0"});
        return all;
    }

    @Test
    public void blankNamesAreNeverKept() {
        assertEquals("Type a name first", Profiles.nameProblem(family(), "", null));
        assertEquals("Type a name first", Profiles.nameProblem(family(), "   \t ", "pabc"));
        assertEquals("Type a name first", Profiles.nameProblem(family(), null, null));
    }

    @Test
    public void aNameAnotherProfileHasIsRefused() {
        String taken = Profiles.nameProblem(family(), " ravi ", null);
        assertNotNull(taken);
        assertTrue(taken.contains("Ravi"));
        assertNotNull(Profiles.nameProblem(family(), "RAVI", "main"));        // renaming someone else to it
    }

    @Test
    public void aProfileMayKeepOrRecaseItsOwnName() {
        assertNull(Profiles.nameProblem(family(), "Ravi", "pabc"));
        assertNull(Profiles.nameProblem(family(), "ravi", "pabc"));
        assertNull(Profiles.nameProblem(family(), "Meera", null));
    }

    @Test
    public void longNamesAreCutToTheBoxLimit() {
        String cut = Profiles.cleanName("A very long name that goes on and on");
        assertEquals(Profiles.NAME_MAX, cut.codePointCount(0, cut.length()));
        assertNull(Profiles.nameProblem(family(), "A very long name that goes on and on", null));
    }

    @Test
    public void aNewProfileStartsWithUnusedInitials() {
        assertEquals("c1", Profiles.freeColour(family()));                    // Ravi wears c0
        assertEquals("c0", Profiles.freeColour(Profiles.decode("")));         // the fixed profiles wear photos
        List<String[]> full = Profiles.decode("");
        for (int i = 0; i < Profiles.COLOURS.length; i++) full.add(1, new String[]{"p" + i, "P" + i, "0", "c" + i, "0"});
        assertEquals("c0", Profiles.freeColour(full));                        // every colour used: the first again
    }
}
