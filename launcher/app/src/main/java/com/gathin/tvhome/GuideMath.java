package com.gathin.tvhome;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The Live TV Guide's arithmetic: the time axis (now to six hours on, in half-hour slots), a channel's programmes
 * cut into the cells of that window (gaps filled with half-hour placeholders), which cell holds a moment, how far
 * the window scrolls to show a cell, and the words for a time. Nothing here touches Android: tested on the computer.
 */
final class GuideMath {

    private GuideMath() {
    }

    static final long MINUTE = 60_000L, SLOT = 30 * MINUTE, SPAN = 6 * 3600_000L;
    /** Gaps shorter than this between two programmes are not a cell of their own (a programme ending at 11:59:30). */
    static final long CRUMB = 2 * MINUTE;

    /** One cell on a channel's row: a programme (or the part of it inside the window), or a placeholder. */
    static final class Cell {
        /** Where the cell is drawn (clipped to the window). */
        final long start, stop;
        /** The programme's own times (outside the window too); equal to start and stop for a placeholder. */
        final long showStart, showStop;
        final String title, about;
        final boolean empty;

        Cell(long start, long stop, long showStart, long showStop, String title, String about, boolean empty) {
            this.start = start;
            this.stop = stop;
            this.showStart = showStart;
            this.showStop = showStop;
            this.title = title == null ? "" : title;
            this.about = about == null ? "" : about;
            this.empty = empty;
        }

        boolean onAt(long t) {
            return showStart <= t && t < showStop;
        }
    }

    /** The stream id inside a channel key ("0:787056" gives "787056"), as HomeChannels reads a tile's programmes. */
    static String sidOf(String key) {
        return key == null ? "" : key.substring(key.indexOf(':') + 1);
    }

    /**
     * The guide's channels, as stream ids: Home's channel tiles first, in Home's order, then the Live TV favourites
     * (`favPref`, IptvStore's "kind:id,kind:id") not already there, in the order they were made; channels only.
     */
    static List<String> favouriteSids(List<String> homeKeys, String favPref) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (homeKeys != null) for (String k : homeKeys) if (k != null && k.startsWith(Xtream.LIVE + ":") && k.length() > 2) out.add(sidOf(k));
        if (favPref != null) for (String k : favPref.split(",")) if (k.startsWith(Xtream.LIVE + ":") && k.length() > 2) out.add(sidOf(k));
        return new ArrayList<>(out);
    }

    /** A channel's schedule to keep when an answer comes: a new one with programmes, else what was had (an empty answer never hides programmes). */
    static List<IptvDb.Show> keep(List<IptvDb.Show> had, List<IptvDb.Show> got) {
        if (got != null && !got.isEmpty()) return got;
        if (had != null && !had.isEmpty()) return had;
        return got != null ? got : new ArrayList<>();
    }

    /** The start of the axis: `now` rounded down to its half hour, as the TV's clock shows it (`offsetMs` from UTC). */
    static long origin(long now, long offsetMs) {
        return now - Math.floorMod(now + offsetMs, SLOT);
    }

    /**
     * A channel's programmes as cells between `from` (a slot boundary) and `to`. Each programme is clipped to the
     * window and to the one before it (overlaps), and every gap is filled with placeholders that end on slot
     * boundaries, so Left and Right go cell by cell across a row with no guide at all.
     */
    static List<Cell> cells(List<IptvDb.Show> shows, long from, long to) {
        List<IptvDb.Show> sorted = new ArrayList<>();
        if (shows != null) for (IptvDb.Show s : shows) if (s != null && s.stop > s.start) sorted.add(s);
        Collections.sort(sorted, (a, b) -> Long.compare(a.start, b.start));
        List<Cell> out = new ArrayList<>();
        long cursor = from;
        for (IptvDb.Show s : sorted) {
            if (s.stop <= cursor || s.start >= to) continue;
            long begin = Math.max(s.start, cursor);
            if (begin - cursor < CRUMB) begin = cursor;
            long end = Math.min(s.stop, to);
            if (end - begin < CRUMB) continue;
            fill(out, cursor, begin, from);
            out.add(new Cell(begin, end, s.start, s.stop, s.title, s.about, false));
            cursor = end;
        }
        fill(out, cursor, to, from);
        return out;
    }

    private static void fill(List<Cell> out, long a, long b, long from) {
        while (b - a >= CRUMB) {
            long edge = from + ((a - from) / SLOT + 1) * SLOT;
            long end = Math.min(b, edge);
            if (b - end < CRUMB) end = b;
            out.add(new Cell(a, end, a, end, "", "", true));
            a = end;
        }
    }

    /** The cell holding the moment `t` (the first before the row starts, the last after it ends); -1 for no cells. */
    static int at(List<Cell> cells, long t) {
        if (cells == null || cells.isEmpty()) return -1;
        for (int i = 0; i < cells.size(); i++) if (t < cells.get(i).stop) return i;
        return cells.size() - 1;
    }

    /**
     * Where the window (`span` long, starting at `viewFrom`) goes to show the cell from `start` to `stop`: it stays
     * put while the cell shows whole; otherwise the cell's start comes in on a slot boundary (a cell longer than the
     * window shows its start). Kept between `min` and `max`.
     */
    static long scrollFor(long start, long stop, long viewFrom, long span, long min, long max) {
        long want = viewFrom;
        if (start < viewFrom) want = floorSlot(start, min);
        else if (stop > viewFrom + span) want = Math.min(floorSlot(start, min), ceilSlot(stop, min) - span);
        return Math.max(min, Math.min(max, want));
    }

    private static long floorSlot(long t, long base) {
        return base + Math.floorDiv(t - base, SLOT) * SLOT;
    }

    private static long ceilSlot(long t, long base) {
        long f = floorSlot(t, base);
        return f == t ? t : f + SLOT;
    }

    /** How much of a programme has been shown at `now`, 0 to 1. */
    static float progress(long start, long stop, long now) {
        if (stop <= start) return 0f;
        return Math.max(0f, Math.min(1f, (now - start) / (float) (stop - start)));
    }

    /** "12:30" (or "12:30 PM"). */
    static String clock(long t, TimeZone tz, boolean h24) {
        SimpleDateFormat f = new SimpleDateFormat(h24 ? "H:mm" : "h:mm a", Locale.UK);
        f.setTimeZone(tz);
        return f.format(new Date(t));
    }

    /** "12:30 – 14:00". */
    static String span(long start, long stop, TimeZone tz, boolean h24) {
        return clock(start, tz, h24) + " – " + clock(stop, tz, h24);
    }

    /** When a programme is on, for a card: "Now", else its day and time ("Sat 12:30"). */
    static String when(long start, long stop, long now, TimeZone tz, boolean h24) {
        if (start <= now && now < stop) return "Now";
        SimpleDateFormat f = new SimpleDateFormat(h24 ? "EEE H:mm" : "EEE h:mm a", Locale.UK);
        f.setTimeZone(tz);
        return f.format(new Date(start));
    }

    /** "Starts in 40 min", "Starts in 2 h 5 min", "" once on. */
    static String startsIn(long start, long now) {
        if (start <= now) return "";
        long m = (start - now + MINUTE - 1) / MINUTE;
        if (m < 60) return "Starts in " + m + " min";
        return "Starts in " + (m / 60) + " h" + (m % 60 == 0 ? "" : " " + (m % 60) + " min");
    }
}
