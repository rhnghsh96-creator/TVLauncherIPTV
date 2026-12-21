package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Bug hunt 2 (29 Nov), the changes left between files: a collection found with one title in the catalogue is
 * asked again within the hour, a follow keeps the person's role, and an IPTV mark asks for the You count again.
 */
public class HuntFix2LeftTest {

    @Test
    public void aThinCollectionIsAskedAgainSoon() {
        // Breaking Bad's universe answered with only Breaking Bad itself: kept an hour, not two weeks.
        assertEquals(Franchise.THIN_AGE_MS, Franchise.maxAge("Q113461786", 1));
        assertEquals(Franchise.THIN_AGE_MS, Franchise.maxAge("Q113461786", 0));
        assertTrue(Franchise.maxAge("Q113461786", 4) > 24 * 3600_000L);
    }

    @Test
    public void theCataloguesOwnSeriesKeepsItsTime() {
        assertTrue(Franchise.maxAge("jw:ironman:m", 1) > 24 * 3600_000L);
    }

    @Test
    public void aFollowEntryGivesItsRole() {
        assertEquals("Director", Today.roleIn(new Object[]{"Denis Villeneuve", "tp1", null, "Director"}));
        assertEquals("", Today.roleIn(new Object[]{"Someone", "tp2", null, ""}));
        // A followed series or studio has no role.
        assertEquals("", Today.roleIn(new Object[]{"Dune", "Q1", new String[]{"series", "Q1", "Dune"}}));
    }

    @Test
    public void anIptvMarkIsCounted() {
        int was = Yours.marksElsewhere();
        Yours.markedElsewhere();
        assertEquals(was + 1, Yours.marksElsewhere());
    }
}
