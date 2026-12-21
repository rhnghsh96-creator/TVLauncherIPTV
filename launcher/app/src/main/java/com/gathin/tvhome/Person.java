package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Who this TV's person is, before they choose anything themselves: the teams followed, the countries switched on in
 * Prelude and Encore, the Markets list, Celsius or Fahrenheit, and the profile photos.
 *
 * <p>Kept on the TV, not only in the build. A personal build (family, or one person's) carries its person in its
 * resources (src/&lt;who&gt;/res) and, the first time it runs, copies them into the app's own storage: the values to
 * the "tvhome_person" settings, the photos to files/faces. The public build carries no one, so when it updates a
 * personal build (same app, same key) it finds them there and the TV stays as it was: same teams, same place,
 * same faces. On a TV that only ever had the public build, everything starts empty and the viewer chooses.
 *
 * <p>Read once when the app starts (App); until then, and in the unit tests where there are no resources, these are
 * the family's.
 */
final class Person {
    private Person() {
    }

    static final String FILE = "tvhome_person";

    /** Sports.teams until the viewer changes it: lines of path|id|name|league, or "" to follow no team. */
    static volatile String teams = Sports.DEFAULT_TEAMS;
    /** Charts.countryOn and Today.countryOn until the viewer changes it, in the order of Charts.COUNTRY_IDS. */
    static volatile boolean[] countries = {true, true, false, false, false};
    /** Markets.symbols until the viewer changes it. */
    static volatile String markets = Markets.DEFAULTS;
    /** "fahrenheit" or "celsius". */
    static volatile String weatherUnit = "fahrenheit";
    /** Photos kept on this TV (files/faces/&lt;name&gt;.jpg) that a profile can wear, besides the build's own. */
    static volatile String[] keptFaces = new String[0];

    /** True for a build that carries a person (family, or one person's); false for the public build. */
    static boolean personal() {
        return !"public".equals(BuildConfig.WHO);
    }

    static void load(Context c) {
        try {
            SharedPreferences s = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            boolean keep = personal();
            teams = kept(s, "teams", android.text.TextUtils.join("\n", c.getResources().getStringArray(R.array.default_teams)), keep);
            markets = kept(s, "markets", c.getString(R.string.default_markets).trim(), keep);
            countries = countries(kept(s, "countries", c.getString(R.string.default_countries), keep));
            weatherUnit = kept(s, "weather_unit", c.getString(R.string.weather_unit).trim(), keep);
            keptFaces = onDisk(c);
            // The profile list: a personal build's fixed profiles exist only in the build until someone edits the
            // list, so it is written down here, or a public build would find no list and show only its own.
            if (keep) {
                SharedPreferences g = c.getSharedPreferences(Profiles.GLOBAL, Context.MODE_PRIVATE);
                if (g.getString("profiles", "").isEmpty())
                    g.edit().putString("profiles", Profiles.encode(Profiles.decode(""))).apply();
            }
            if (keep) new Thread(() -> keepFaces(c.getApplicationContext()), "keep-faces").start();
        } catch (RuntimeException e) {
            Log.w("Person", "defaults: " + e.getClass().getSimpleName());
        }
    }

    /**
     * The value kept on this TV under `key`; with none kept yet, the build's own, which a personal build also keeps
     * (so a later public build finds it). A public build never writes: it has no one to keep.
     */
    static String kept(SharedPreferences s, String key, String fromBuild, boolean keep) {
        if (s.contains(key)) return s.getString(key, fromBuild);
        if (keep) s.edit().putString(key, fromBuild).apply();
        return fromBuild;
    }

    /** Copies the build's own profile photos to files/faces once, so they outlive a public build replacing this one. */
    static synchronized void keepFaces(Context c) {
        File dir = new File(c.getFilesDir(), "faces");
        for (String name : Profiles.PICTURES) {
            File f = new File(dir, name + ".jpg");
            if (f.exists() || !name.matches("[a-z0-9_]+")) continue;
            int res = c.getResources().getIdentifier(name, "drawable", c.getPackageName());
            if (res == 0) continue;
            Bitmap b = BitmapFactory.decodeResource(c.getResources(), res);
            if (b == null) continue;
            dir.mkdirs();
            File tmp = new File(dir, name + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                b.compress(Bitmap.CompressFormat.JPEG, 92, o);
            } catch (Exception e) {
                Log.w("Person", "face " + name + ": " + e.getClass().getSimpleName());
                tmp.delete();
                continue;
            } finally {
                b.recycle();                  // one photo in memory at a time, at start
            }
            if (!tmp.renameTo(f)) tmp.delete();
        }
        keptFaces = onDisk(c);
    }

    /** The photos kept on this TV, read from the folder itself (a list saved beside it could fall out of step). */
    static String[] onDisk(Context c) {
        File[] files = new File(c.getFilesDir(), "faces").listFiles();
        List<String> out = new ArrayList<>();
        if (files != null) for (File f : files) {
            String n = f.getName();
            if (n.endsWith(".jpg") && n.substring(0, n.length() - 4).matches("[a-z0-9_]+")) out.add(n.substring(0, n.length() - 4));
        }
        java.util.Collections.sort(out);
        return out.toArray(new String[0]);
    }

    /** A kept photo, or null: for a profile whose picture is no longer in this build. */
    static File face(Context c, String name) {
        if (name == null || !name.matches("[a-z0-9_]+")) return null;
        File f = new File(new File(c.getFilesDir(), "faces"), name + ".jpg");
        return f.isFile() ? f : null;
    }

    /** "US,IN" as on/off for each of Charts.COUNTRY_IDS (Today's countries are the same ones in the same order). */
    static boolean[] countries(String spec) {
        boolean[] on = new boolean[Charts.COUNTRY_IDS.length];
        for (String s : spec.split(","))
            for (int i = 0; i < on.length; i++) if (Charts.COUNTRY_IDS[i].equalsIgnoreCase(s.trim())) on[i] = true;
        return on;
    }
}
