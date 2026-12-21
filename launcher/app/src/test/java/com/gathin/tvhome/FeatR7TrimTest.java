package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The glide that follows the selector lands where Android's own ScrollView sum would (Kit.deltaToShow). */
public class FeatR7TrimTest {

    @Test
    public void somethingInViewNeedsNoMove() {
        assertEquals(0, Kit.deltaToShow(100, 200, 0, 500, 2000, 0));
    }

    @Test
    public void belowMovesJustEnoughToShowItsBottom() {
        assertEquals(100, Kit.deltaToShow(500, 600, 0, 500, 2000, 0));
        // never past the end of the page
        assertEquals(50, Kit.deltaToShow(1900, 2000, 1450, 500, 2000, 0));
    }

    @Test
    public void aboveMovesJustEnoughToShowItsTop() {
        assertEquals(-100, Kit.deltaToShow(300, 400, 400, 500, 2000, 0));
        assertEquals(-50, Kit.deltaToShow(-20, 80, 50, 500, 2000, 0));       // never before the start
    }

    @Test
    public void tallerThanTheScreenShowsItsTop() {
        assertEquals(400, Kit.deltaToShow(400, 1200, 0, 500, 2000, 0));
    }

    @Test
    public void fadingEdgesKeepTheirRoom() {
        assertEquals(120, Kit.deltaToShow(500, 600, 0, 500, 2000, 20));
        assertEquals(0, Kit.deltaToShow(0, 100, 0, 500, 2000, 20));           // the very top has no edge
    }

    @Test
    public void noSavedListsGiveNone() {                // (org.json is a stand-in here: the parsing itself is not run)
        assertEquals(0, Charts.parseLists("").size());
        assertEquals(0, Charts.parseLists(null).size());
    }
}
