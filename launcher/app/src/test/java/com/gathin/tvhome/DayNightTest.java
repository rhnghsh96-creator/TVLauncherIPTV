package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The "Day and night" wallpaper's choice of light. `./gradlew testDebugUnitTest` */
public class DayNightTest {

    private static int at(int h, int m) {
        return h * 60 + m;
    }

    @Test
    public void readsWeatherTimes() {
        assertEquals(at(6, 42), DayNight.minutes("6:42 AM"));
        assertEquals(at(19, 0), DayNight.minutes("7 PM"));
        assertEquals(at(0, 5), DayNight.minutes("12:05 AM"));
        assertEquals(at(12, 30), DayNight.minutes("12:30 PM"));
        assertEquals(at(18, 5), DayNight.minutes("18:05"));
        assertEquals(-1, DayNight.minutes(""));
        assertEquals(-1, DayNight.minutes("soon"));
    }

    @Test
    public void fixedHoursWithoutSunTimes() {
        assertEquals(DayNight.NIGHT, DayNight.light(at(5, 59), -1, -1));
        assertEquals(DayNight.DAWN, DayNight.light(at(6, 0), -1, -1));
        assertEquals(DayNight.DAY, DayNight.light(at(9, 0), -1, -1));
        assertEquals(DayNight.DUSK, DayNight.light(at(17, 0), -1, -1));
        assertEquals(DayNight.NIGHT, DayNight.light(at(20, 0), -1, -1));
        assertEquals(DayNight.NIGHT, DayNight.light(at(0, 0), -1, -1));
    }

    @Test
    public void followsSunriseAndSunset() {
        int rise = at(7, 10), set = at(16, 40);       // a winter day
        assertEquals(DayNight.NIGHT, DayNight.light(at(6, 0), rise, set));
        assertEquals(DayNight.DAWN, DayNight.light(at(6, 15), rise, set));
        assertEquals(DayNight.DAY, DayNight.light(at(8, 45), rise, set));
        assertEquals(DayNight.DUSK, DayNight.light(at(15, 15), rise, set));
        assertEquals(DayNight.NIGHT, DayNight.light(at(17, 45), rise, set));
        // Nonsense times fall back to the fixed hours.
        assertEquals(DayNight.DAY, DayNight.light(at(12, 0), at(1, 0), at(23, 50)));
    }
}
