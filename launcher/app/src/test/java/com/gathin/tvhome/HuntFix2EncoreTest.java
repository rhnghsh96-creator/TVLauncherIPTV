package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bug hunt 2 (29 Nov) fixes in Encore: a title marked in a list newest-change-first stays in its place, the
 * Manage page names a person's role, and picture addresses in carrier-grade NAT or 0.0.0.0/8 count as home.
 */
public class HuntFix2EncoreTest {

    private static String[] t(String id) {
        return new String[]{"Title " + id, "2024", "", id, "IN"};
    }

    private static List<String> ids(List<String[]> l) {
        List<String> out = new ArrayList<>();
        for (String[] x : l) out.add(x[3]);
        return out;
    }

    private static Set<String> set(String... s) {
        return new HashSet<>(Arrays.asList(s));
    }

    // ---- a marked title in a watchlist or liked list keeps its place ------------------------------------------

    @Test
    public void heldTitleMovedToTheFrontGoesBackToItsPlace() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"), t("d"), t("e"));
        // e was marked watched (still on the watchlist): the list, newest change first, now starts with it.
        List<String[]> now = Arrays.asList(t("e"), t("a"), t("b"), t("c"), t("d"));
        assertEquals(Arrays.asList("a", "b", "c", "d", "e"), ids(Kit.keepPlaces(before, now, set("e"))));
    }

    @Test
    public void heldTitleKeepsTheFreshCopyAndNewTitlesStay() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"));
        String[] freshB = t("b");
        freshB[0] = "Fresh";
        List<String[]> now = Arrays.asList(t("n"), freshB, t("a"), t("c"));
        List<String[]> out = Kit.keepPlaces(before, now, set("b"));
        assertEquals(Arrays.asList("n", "b", "a", "c"), ids(out));
        assertSame(freshB, out.get(1));
    }

    @Test
    public void heldTitleAlreadyInPlaceLeavesTheListAsItIs() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"));
        List<String[]> now = Arrays.asList(t("a"), t("b"), t("c"));
        assertSame(now, Kit.keepPlaces(before, now, set("b")));
        // At the end of a list that got shorter: the end is its place.
        List<String[]> shorter = Arrays.asList(t("a"), t("c"));
        assertSame(shorter, Kit.keepPlaces(Arrays.asList(t("a"), t("b"), t("x"), t("c")), shorter, set("c")));
    }

    @Test
    public void heldTitlesGoneAndMovedTogether() {
        List<String[]> before = Arrays.asList(t("a"), t("b"), t("c"), t("d"));
        // b taken off (gone), d marked (moved to the front).
        List<String[]> now = Arrays.asList(t("d"), t("a"), t("c"));
        assertEquals(Arrays.asList("a", "b", "c", "d"), ids(Kit.keepPlaces(before, now, set("b", "d"))));
    }

    // ---- the Manage page's second line ---------------------------------------------------------------------

    @Test
    public void managePageNamesTheRoleWhenKnown() {
        assertEquals("Director", Today.personWord(new Object[]{"Denis Villeneuve", "tp1", null, "Director"}));
        assertEquals("Person", Today.personWord(new Object[]{"Someone", "tp2", null, ""}));
        assertEquals("Person", Today.personWord(new Object[]{"Someone", "tp2", null}));
    }

    // ---- picture addresses at home ---------------------------------------------------------------------------

    private static InetAddress ip(int a, int b, int c, int d) throws Exception {
        return InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
    }

    @Test
    public void carrierGradeNatAndThisNetworkAreHome() throws Exception {
        assertTrue(Kit.homeAddress(ip(100, 64, 0, 1)));
        assertTrue(Kit.homeAddress(ip(100, 127, 255, 254)));
        assertTrue(Kit.homeAddress(ip(0, 1, 2, 3)));
        assertFalse(Kit.homeAddress(ip(100, 63, 0, 1)));
        assertFalse(Kit.homeAddress(ip(100, 128, 0, 1)));
        assertFalse(Kit.homeAddress(ip(8, 8, 8, 8)));
        assertTrue(Kit.homeAddress(ip(192, 168, 1, 1)));
    }
}
