package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** Names cut by what a person sees as one character, and the profile list a received setup leaves. */
public class ProfilePinFixTest {

    private static final String SMILE = "\uD83D\uDE00";            // one emoji, two UTF-16 units
    private static final String E_ACUTE = "e\u0301";               // e and a combining accent: one character

    @Test
    public void graphemesCountWhatIsSeen() {
        assertEquals(1, Profiles.graphemes(SMILE));
        assertEquals(1, Profiles.graphemes(E_ACUTE));
        assertEquals(3, Profiles.graphemes("A" + SMILE + E_ACUTE));
        assertEquals(0, Profiles.graphemes(""));
    }

    @Test
    public void firstGraphemesNeverCutsInside() {
        assertEquals(SMILE, Profiles.firstGraphemes(SMILE + "x", 1));
        assertEquals(E_ACUTE, Profiles.firstGraphemes(E_ACUTE + "va", 1));
        assertEquals("ab", Profiles.firstGraphemes("ab", 5));
    }

    @Test
    public void longNameKeepsWholeCharacters() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 25; i++) sb.append(E_ACUTE);
        String cut = Profiles.cleanName(sb.toString());
        assertEquals(Profiles.NAME_MAX, Profiles.graphemes(cut));
        assertTrue(cut.endsWith("\u0301"));                         // the last accent stays with its letter
        assertEquals(20, Profiles.cleanName("abcdefghijklmnopqrstuvwxyz").length());
    }

    @Test
    public void initialTakesTheWholeFirstCharacter() {
        assertEquals(SMILE, Profiles.initial(SMILE + "Ravi"));
        assertEquals("E\u0301", Profiles.initial(E_ACUTE + "va"));
        assertEquals("R", Profiles.initial("ravi"));
        assertEquals("?", Profiles.initial(""));
    }

    private static final String MAIN = "main\tMum\t0\t\t0";

    @Test
    public void receivedListKeepsTheProfileInUse() {
        List<String[]> before = Profiles.decode(MAIN + "\nkid1\tAnu\t1\t\t0\nold\tOld\t0\t\t0");
        List<String[]> after = Profiles.received(before, MAIN + "\nnew\tNew\t0\t\t0", "kid1");
        assertNotNull(Profiles.find(after, "kid1"));
        assertEquals("1", Profiles.find(after, "kid1")[2]);       // still a child's profile, with its limits
        assertNotNull(Profiles.find(after, "new"));
        assertEquals(Arrays.asList("old"), Profiles.dropped(before, after));
    }

    @Test
    public void receivedListWithTheActiveProfileAddsNothing() {
        List<String[]> before = Profiles.decode(MAIN + "\nkid1\tAnu\t1\t\t0");
        List<String[]> after = Profiles.received(before, MAIN + "\nkid1\tAnu\t1\t\t0", "kid1");
        assertEquals(2, after.size());
        assertTrue(Profiles.dropped(before, after).isEmpty());
    }

    @Test
    public void mainIsNeverDropped() {
        List<String[]> before = Profiles.decode(MAIN + "\nx\tX\t0\t\t0");
        List<String[]> after = Profiles.received(before, "y\tY\t0\t\t0", "main");
        assertNotNull(Profiles.find(after, "main"));
        assertEquals(Arrays.asList("x"), Profiles.dropped(before, after));
        assertNull(Profiles.find(after, "x"));
    }
}
