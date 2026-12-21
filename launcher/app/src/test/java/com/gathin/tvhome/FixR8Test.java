package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/** Kept files keep the newest text and stay gone once deleted. */
public class FixR8Test {

    private static File keptDir() throws Exception {
        File cache = Files.createTempDirectory("kept-test").toFile();
        Connections.Kept.at(cache);
        return new File(cache, "kept");
    }

    @Test
    public void aSecondTextAskedForWithinTheWaitIsTheOneWritten() throws Exception {
        File d = keptDir();
        Connections.Kept.later("lists-a.json", () -> "old");
        Connections.Kept.later("lists-a.json", () -> "new");
        Connections.Kept.write("lists-a.json");
        assertEquals("new", new String(Files.readAllBytes(new File(d, "lists-a.json").toPath()), "UTF-8"));
    }

    @Test
    public void aDeleteDropsTheWriteStillWaiting() throws Exception {
        File d = keptDir();
        Connections.Kept.later("lists-b.json", () -> "text");
        Connections.Kept.delete("lists-b.json");
        Connections.Kept.write("lists-b.json");     // what the waiting write does when its time comes
        assertFalse(new File(d, "lists-b.json").exists());
    }

    @Test
    public void aWriteAskedForAfterADeleteStillHappens() throws Exception {
        File d = keptDir();
        Connections.Kept.delete("lists-c.json");
        Connections.Kept.later("lists-c.json", () -> "again");
        Connections.Kept.write("lists-c.json");
        assertTrue(new File(d, "lists-c.json").exists());
    }

    // ---- a gliding page's far step (Kit.glidingArrow) ----

    @Test
    public void aFarStepGoesHalfAScreenOnFromWhereTheGlideIsHeading() {
        // Heading to 1000 on a 1000-tall screen: the selected row still shows after a 500 step either way.
        assertEquals(1500, Kit.arrowStep(1000, 1000, 500, 5000, 1600, 1700, true, true));
        assertEquals(500, Kit.arrowStep(1000, 1000, 500, 5000, 1200, 1300, false, true));
    }

    @Test
    public void aStepThatWouldLoseTheSelectionSelectsTheNextThingInstead() {
        assertEquals(-1, Kit.arrowStep(1000, 1000, 500, 5000, 1000, 1100, true, true));
    }

    @Test
    public void withNothingNextTheStepStopsWhereTheSelectionStillShows() {
        assertEquals(1000, Kit.arrowStep(1000, 1000, 500, 5000, 1000, 1100, true, false));
        assertEquals(1200, Kit.arrowStep(1000, 1000, 500, 5000, 1200, 1300, true, false));
        assertEquals(800, Kit.arrowStep(1000, 1000, 500, 5000, 1700, 1800, false, false));
    }

    @Test
    public void theStepKeepsToThePage() {
        assertEquals(1200, Kit.arrowStep(1000, 1000, 500, 1200, 1500, 1600, true, true));
        assertEquals(0, Kit.arrowStep(200, 1000, 500, 5000, 300, 400, false, true));
    }

    @Test
    public void nearIsWithinHalfAScreenOfWhatShows() {
        assertTrue(Kit.within(2400, 2500, 1000, 1000, 500));
        assertFalse(Kit.within(2600, 2700, 1000, 1000, 500));
    }

    // ---- the old guest's files ----

    @Test
    public void theGuestFilesDeletedAreTheOnesItUsed() {
        assertEquals("charts-guest.json", Charts.listsFile(Profiles.GUEST));
        // The guest's card is gone from the list, so its id is never a profile of the family again.
        assertEquals(null, Profiles.find(Profiles.decode("guest\tGuest\t0\t\t0"), Profiles.GUEST));
    }
}
