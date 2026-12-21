package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Control Center fixes: the Wi-Fi tile's words. */
public class SheetFixTest {

    @Test
    public void networkWordsForTheWifiTile() {
        assertEquals("Home5G", Sheet.networkName("Wi-Fi Home5G  ·  4.1 GB free  ·  RAM 300 MB free"));
        assertEquals("Connected", Sheet.networkName("Wi-Fi  ·  4.1 GB free"));
        assertEquals("Offline", Sheet.networkName("Wi-Fi  ·  Offline  ·  4.1 GB free"));
        assertEquals("Ethernet", Sheet.networkName("Ethernet  ·  4.1 GB free"));
    }

    /** The clocks keep a line of their own and are never cut: each clock is held together, breaks fall between them. */
    @Test
    public void clocksBreakOnlyBetweenClocks() {
        String nb = " ";
        assertEquals("India" + nb + "12:14" + nb + "PM  ·  New" + nb + "York" + nb + "1:44" + nb + "AM",
                Sheet.wholeClocks("India  12:14 PM   ·   New York 1:44 AM"));
        assertEquals("London" + nb + "9:48" + nb + "PM" + nb + "Wed", Sheet.wholeClocks("London 9:48 PM Wed"));
        assertEquals("", Sheet.wholeClocks(""));
        assertEquals("", Sheet.wholeClocks(null));
    }

    /** Apple's dark frosted glass: only a slight colour lift, and a neutral (not blue) shade. */
    @Test
    public void glassIsNeutralAndBarelySaturated() throws Exception {
        Class<?> glass = Class.forName("com.gathin.tvhome.Frost$Glass");
        java.lang.reflect.Field sat = glass.getDeclaredField("SATURATION");
        sat.setAccessible(true);
        float s = sat.getFloat(null);
        org.junit.Assert.assertTrue(s >= 1f && s <= 1.2f);
        java.lang.reflect.Field tint = glass.getDeclaredField("TINT");
        tint.setAccessible(true);
        int t = tint.getInt(null);
        org.junit.Assert.assertTrue((t >> 16 & 0xff) < 0x10 && (t >> 8 & 0xff) < 0x10 && (t & 0xff) < 0x10);
    }
}
