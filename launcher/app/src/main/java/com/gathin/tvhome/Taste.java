package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Shared pieces of the viewer's own pages (worked out in YoursData, drawn by Yours): genre names, the code that
 * carries a watchlist to another TV, and the QR view that shows it. Nothing is sent anywhere.
 */
final class Taste {

    /** Genre code -> name. (Their colours on the You page come from YoursData's ramp, by rank.) */
    private static final String[][] GENRES = {
            {"act", "Action"}, {"cmy", "Comedy"}, {"drm", "Drama"}, {"trl", "Thriller"}, {"scf", "Sci-Fi"},
            {"doc", "Documentary"}, {"hrr", "Horror"}, {"rma", "Romance"}, {"crm", "Crime"}, {"fnt", "Fantasy"},
            {"ani", "Animation"}, {"fml", "Family"}, {"hst", "History"}, {"msc", "Music"}, {"war", "War"},
            {"wsn", "Western"}, {"spt", "Sport"}, {"rly", "Reality"}, {"eur", "European"},
    };

    private Taste() {
    }

    static String genreName(String code) {
        for (String[] g : GENRES) if (g[0].equals(code)) return g[1];
        return "";
    }

    /** The keys of a count, largest first; at most `n`. */
    static List<String> top(final Map<String, Integer> m, int n) {
        List<String> keys = new ArrayList<>(m.keySet());
        Collections.sort(keys, (x, y) -> m.get(y) != m.get(x).intValue() ? m.get(y) - m.get(x) : x.compareTo(y));
        return keys.size() > n ? new ArrayList<>(keys.subList(0, n)) : keys;
    }

    /** "Drama", "Drama and Thriller", "Drama, Thriller and Crime". */
    static String join(List<String> names) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            b.append(i == 0 ? "" : i == names.size() - 1 ? " and " : ", ").append(names.get(i));
        }
        return b.toString();
    }

    // ---- the watchlist code ----------------------------------------------------------------------------

    /** A watchlist as a short code: each title's number at the source, in base 36, behind "WN1". */
    static String code(List<String[]> titles, int most) {
        StringBuilder b = new StringBuilder("WN1");
        int n = 0;
        for (String[] t : titles) {
            if (n >= most) break;
            try {
                long id = Long.parseLong(t[3].substring(2));
                b.append('-').append(Long.toString(id * 2 + (t[3].startsWith("ts") ? 1 : 0), 36).toUpperCase(java.util.Locale.US));
                n++;
            } catch (Exception ignored) {
            }
        }
        return b.toString();
    }

    /** The title ids in a code; empty if it is not one. Spaces, case and stray punctuation are forgiven. */
    static List<String> decode(String code) {
        List<String> out = new ArrayList<>();
        String c = code.toUpperCase(java.util.Locale.US).replaceAll("[^A-Z0-9-]", "");
        int at = c.indexOf("WN1-");
        if (at < 0) return out;
        for (String part : c.substring(at + 4).split("-")) {
            try {
                long v = Long.parseLong(part.toLowerCase(java.util.Locale.US), 36);
                String id = (v % 2 == 1 ? "ts" : "tm") + v / 2;
                if (v > 1 && !out.contains(id) && out.size() < 60) out.add(id);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /**
     * What a phone reads off the screen: the watchlist as plain text, then the code. As many titles are named
     * as fit in a code a phone can still read from the sofa; the code itself always carries up to forty.
     */
    static String shareText(String owner, List<String[]> titles) {
        String code = code(titles, 40);
        String head = "Watchlist from " + owner + "'s TV\n", tail = "\nCode for another TV with this home screen:\n" + code;
        StringBuilder list = new StringBuilder();
        int n = 0;
        for (String[] t : titles) {
            String line = (n + 1) + ". " + t[0] + (t[1].isEmpty() ? "" : " (" + t[1] + ")") + "\n";
            if ((head + list + line + tail).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 900 || n >= 40) break;
            list.append(line);
            n++;
        }
        return head + list + tail;
    }

    /** A QR code as a view: dark modules on a white card with the quiet margin the standard asks for. */
    static final class Code extends View {
        private final Qr qr;
        private final Paint paint = new Paint();

        Code(Context c, Qr qr) {
            super(c);
            this.qr = qr;
        }

        @Override
        protected void onDraw(Canvas c) {
            float r = getWidth() * 0.035f;
            paint.setAntiAlias(true);
            paint.setColor(0xFFFFFFFF);
            c.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), r, r, paint);
            if (qr == null) return;
            // Whole pixels per module, so every edge is sharp for the phone's camera.
            int cell = Math.max(1, Math.min(getWidth(), getHeight()) / (qr.size + 8));
            float ox = (getWidth() - cell * qr.size) / 2f, oy = (getHeight() - cell * qr.size) / 2f;
            paint.setAntiAlias(false);
            paint.setColor(0xFF000000);
            for (int y = 0; y < qr.size; y++) {
                for (int x = 0; x < qr.size; x++) {
                    if (qr.dark[y][x]) c.drawRect(ox + x * cell, oy + y * cell, ox + (x + 1) * cell, oy + (y + 1) * cell, paint);
                }
            }
        }
    }
}
