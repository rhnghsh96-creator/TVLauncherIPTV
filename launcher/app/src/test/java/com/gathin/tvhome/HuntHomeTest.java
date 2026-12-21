package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Checks for the 28 Nov night hunt's launcher fixes (pure logic only). */
public class HuntHomeTest {

    @Test
    public void backOnThePinPadTakesOnlyTheLastDigit() {     // item 86
        assertEquals("12", Profiles.takeBack("123"));
        assertEquals("", Profiles.takeBack("1"));
        assertEquals("", Profiles.takeBack(""));
    }
}
