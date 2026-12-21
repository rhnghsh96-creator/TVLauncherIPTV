package com.gathin.tvhome;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import java.util.Calendar;

/**
 * The days most people have off (in the United States), and the few others a TV is on for. On one of them the
 * IPTV screens open with a faint wash of the day's two colours behind them and one line of greeting; nothing
 * else changes. An extra ("Holiday touch"), on unless switched off.
 */
final class Holidays {

    /** One special day: the line shown once on opening, and its two colours. */
    static final class Day {
        final String greeting;
        final int first, second;

        Day(String greeting, int first, int second) {
            this.greeting = greeting;
            this.first = first;
            this.second = second;
        }
    }

    private static final int RED = 0xFFD9434E, GREEN = 0xFF2F9E6A, GOLD = 0xFFE8C15A, BLUE = 0xFF3D6FD9, ORANGE = 0xFFF08A2B,
            PURPLE = 0xFF7B4FD0, AMBER = 0xFFD98B2F, BROWN = 0xFF8A5A33, WHITE = 0xFFDCE3F0;

    private Holidays() {
    }

    static Day today() {
        return on(Calendar.getInstance());
    }

    /** The special day `c` falls on (in its own time zone), or null on an ordinary day. */
    static Day on(Calendar c) {
        int month = c.get(Calendar.MONTH) + 1, day = c.get(Calendar.DAY_OF_MONTH), dow = c.get(Calendar.DAY_OF_WEEK);
        int nth = (day - 1) / 7 + 1;                               // the first, second... of its weekday this month
        boolean last = day + 7 > c.getActualMaximum(Calendar.DAY_OF_MONTH);
        boolean monday = dow == Calendar.MONDAY;
        if (month == 1 && day == 1) return new Day("Happy New Year", GOLD, BLUE);
        if (month == 1 && monday && nth == 3) return new Day("Martin Luther King Jr. Day", BLUE, GOLD);
        if (month == 2 && monday && nth == 3) return new Day("Presidents' Day", BLUE, RED);
        if (month == 5 && monday && last) return new Day("Memorial Day", BLUE, RED);
        if (month == 6 && day == 19) return new Day("Juneteenth", RED, GREEN);
        if (month == 7 && day == 4) return new Day("Happy Fourth of July", RED, BLUE);
        if (month == 9 && monday && nth == 1) return new Day("Happy Labor Day", BLUE, RED);
        if (month == 10 && day == 31) return new Day("Happy Halloween", ORANGE, PURPLE);
        if (month == 11 && day == 11) return new Day("Veterans Day", BLUE, RED);
        if (month == 11 && dow == Calendar.THURSDAY && nth == 4) return new Day("Happy Thanksgiving", AMBER, BROWN);
        // The Friday after the fourth Thursday: most people are still off.
        if (month == 11 && dow == Calendar.FRIDAY && day >= 23 && day <= 29) return new Day("Enjoy the long weekend", AMBER, BROWN);
        if (month == 12 && day == 24) return new Day("Merry Christmas Eve", RED, GREEN);
        if (month == 12 && day == 25) return new Day("Merry Christmas", RED, GREEN);
        if (month == 12 && day >= 26 && day <= 30) return new Day("Happy Holidays", GREEN, WHITE);
        if (month == 12 && day == 31) return new Day("Happy New Year's Eve", GOLD, BLUE);
        return null;
    }

    /**
     * What a special day lays over the screen's backdrop: the day's first colour faintly in the top left corner
     * and its second, fainter still, in the bottom right; clear in between. Text reads on it as on the plain one.
     */
    static Drawable wash(Day day) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{faint(day.first, 0.30f), faint(day.first, 0.08f), 0x00000000, faint(day.second, 0.16f)});
    }

    /** `colour` at `part` of its strength (the rest shows what is behind). */
    static int faint(int colour, float part) {
        return Math.round(255 * part) << 24 | (colour & 0xFFFFFF);
    }

    /** `base` with `part` of `tint` in it; opaque. */
    static int mix(int base, int tint, float part) {
        int r = Math.round((base >> 16 & 0xFF) * (1 - part) + (tint >> 16 & 0xFF) * part);
        int gr = Math.round((base >> 8 & 0xFF) * (1 - part) + (tint >> 8 & 0xFF) * part);
        int b = Math.round((base & 0xFF) * (1 - part) + (tint & 0xFF) * part);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }
}
