package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Profiles: each person has their own wallpaper, dock, settings, lists and recommendations, kept in their own
 * settings file on the stick. A child's profile shows only the apps chosen for it and only children's titles,
 * and can be locked with a PIN so that leaving it (or opening the Control Center) needs a grown-up.
 *
 * The launcher cannot switch who is signed in inside Netflix and the other apps: those keep their own profiles.
 */
final class Profiles {

    /** Settings shared by everyone: who is active, and the PIN. */
    static final String GLOBAL = "tvhome_global";

    /** {id, name, "1" for a child's profile, picture resource name or ""}. The first is the main profile. */
    static final String[][] ALL = people(BuildConfig.PROFILES);

    /** "id|name|child|picture;..." (from build.gradle: each build's own family) as rows of ALL. */
    static String[][] people(String spec) {
        String[] each = spec.split(";");
        String[][] out = new String[each.length][];
        for (int i = 0; i < each.length; i++) out[i] = each[i].split("\\|", -1);
        return out;
    }

    private Profiles() {
    }

    /** The most profiles a family can have: their pictures must fit across the screen. */
    static final int MAX = 6;
    /** The pictures a profile can wear, besides coloured initials. */
    static final String[] PICTURES = pictures(BuildConfig.PICTURES);

    /**
     * The photos a profile can wear here: the build's own, then those kept on this TV from an earlier personal
     * build (Person), so a public build replacing a personal one still offers that family's faces.
     */
    static String[] choices() {
        List<String> out = new ArrayList<>(java.util.Arrays.asList(PICTURES));
        for (String k : Person.keptFaces) if (!out.contains(k)) out.add(k);
        return out.toArray(new String[0]);
    }

    /** "a;b" as its names; a build with no pictures ("") has none, not one empty name. */
    static String[] pictures(String spec) {
        List<String> out = new ArrayList<>();
        for (String s : spec.split(";")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out.toArray(new String[0]);
    }
    /** Coloured initials: a profile's picture "c0".."c5" draws its first letter on one of these. */
    static final int[][] COLOURS = {{0xFF5E5CE6, 0xFF0A84FF}, {0xFFFF7EB3, 0xFFFFB347}, {0xFF30D158, 0xFF0FB5AE},
            {0xFFFF9F0A, 0xFFFF453A}, {0xFFBF5AF2, 0xFF5E5CE6}, {0xFF64D2FF, 0xFF30D158}};
    static final String[] COLOUR_NAMES = {"Blue", "Pink", "Green", "Orange", "Purple", "Sky blue"};

    /** The text the profile list was last read from, and what it gave: read again only when it changes. */
    private static String readFrom;
    private static List<String[]> read;

    /**
     * Every profile, the main one first: {id, name, "1" for a child's profile, picture, "1"
     * when it shares the main profile's lists}. Until the family changes anything this is ALL.
     */
    static synchronized List<String[]> all(Context c) {
        String raw = c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).getString("profiles", "");
        if (read == null || !raw.equals(readFrom)) {
            read = decode(raw);
            readFrom = raw;
        }
        return read;
    }

    /** The stored list as profiles. Empty (never changed) gives ALL; the main profile is always there. */
    static List<String[]> decode(String raw) {
        List<String[]> out = new ArrayList<>();
        if (raw != null) {
            for (String line : raw.split("\n")) {
                String[] f = line.split("\t", -1);
                if (f.length < 4 || f[0].isEmpty() || f[1].isEmpty() || find(out, f[0]) != null) continue;
                if ("guest".equals(f[0])) continue;      // the guest card of old (removed 30 Nov) is left out
                out.add(new String[]{f[0], softCaps(f[1]), "1".equals(f[2]) ? "1" : "0", f[3], f.length > 4 && "1".equals(f[4]) ? "1" : "0"});
            }
        }
        if (out.isEmpty()) for (String[] p : ALL) out.add(new String[]{p[0], p[1], p[2], p[3], "0"});
        if (find(out, "main") == null) out.add(0, new String[]{"main", ALL[0][1], "0", ALL[0][3], "0"});
        return out;
    }

    static String encode(List<String[]> profiles) {
        StringBuilder sb = new StringBuilder();
        for (String[] p : profiles) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(p[0]).append('\t').append(p[1]).append('\t').append(p[2]).append('\t').append(p[3]).append('\t')
                    .append(p.length > 4 ? p[4] : "0");
        }
        return sb.toString();
    }

    private static synchronized void save(Context c, List<String[]> profiles) {
        c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().putString("profiles", encode(profiles)).apply();
    }

    static String[] find(List<String[]> profiles, String id) {
        for (String[] p : profiles) if (p[0].equals(id)) return p;
        return null;
    }

    static String[] find(Context c, String id) {
        return find(all(c), id);
    }

    /** A copy of the list to change and save, so the one being read is never changed under a reader. */
    private static List<String[]> editable(Context c) {
        List<String[]> out = new ArrayList<>();
        for (String[] p : all(c)) out.add(p.clone());
        return out;
    }

    static String[] current(Context c) {
        String id = c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).getString("profile", ALL[0][0]);
        List<String[]> all = all(c);
        String[] p = find(all, id);
        return p != null ? p : all.get(0);
    }

    /**
     * Whether the profile `id` (read with current() when a background refresh began) is still the active one. A
     * refresh that finishes after a switch must drop what it got: it belongs to the profile that was left.
     */
    static boolean still(Context c, String id) {
        return current(c)[0].equals(id);
    }

    /** After this many wrong PINs in a row the pad ignores digits for PAD_LOCK_MS (a child cannot just try them all). */
    private static final int PAD_TRIES = 5;
    private static final long PAD_LOCK_MS = 30_000;
    private static int padWrong;
    private static long padLockedUntil;

    /** The PIN typed so far without its last digit (Back on the pad when some are in). */
    static String takeBack(String entered) {
        return entered.isEmpty() ? entered : entered.substring(0, entered.length() - 1);
    }

    static boolean kid(Context c) {
        return "1".equals(current(c)[2]);
    }

    static boolean isMain(String[] p) {
        return "main".equals(p[0]);
    }

    /** Only a grown-up's own profile can use the main profile's lists: a child sees only children's titles. */
    static boolean canShare(String[] p) {
        return !isMain(p) && !"1".equals(p[2]);
    }

    /** True when the profile reads and writes the main profile's watchlist, likes, watched and disliked titles. */
    static boolean shares(String[] p) {
        return canShare(p) && p.length > 4 && "1".equals(p[4]);
    }

    /** The settings file of a profile. The main profile keeps the original file, so nothing is lost. */
    static String file(String id) {
        return "main".equals(id) ? "tvhome" : "tvhome_" + id;
    }

    /** The active profile's settings. */
    static SharedPreferences prefs(Context c) {
        String[] p = current(c);
        SharedPreferences sp = c.getSharedPreferences(file(p[0]), Context.MODE_PRIVATE);
        if ("1".equals(p[2]) && !sp.getBoolean("kid_seeded", false)) seedKid(c, sp);
        // Every list read with these settings goes to the main profile's lists while sharing is on.
        Library.share(sp, shares(p) ? c.getSharedPreferences(file("main"), Context.MODE_PRIVATE) : null);
        return sp;
    }

    /** A child's profile starts simple: no news page, a colourful wallpaper folder, and three family services. */
    private static void seedKid(Context c, SharedPreferences sp) {
        List<String> dock = new ArrayList<>();
        for (String pkg : new String[]{"com.netflix.ninja", "com.disney.disneyplus", "com.amazon.firebat"}) {
            if (c.getPackageManager().getLaunchIntentForPackage(pkg) != null
                    || c.getPackageManager().getLeanbackLaunchIntentForPackage(pkg) != null) dock.add(pkg);
        }
        sp.edit().putBoolean("kid_seeded", true).putBoolean("today_on", false).putInt("wallpaper_folder", 3)
                .putString("dock", android.text.TextUtils.join(",", dock)).apply();
    }

    /** The Kids lock: the PIN to leave a child's profile. */
    static String pin(Context c) {
        return c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).getString("kid_pin", "");
    }

    static void setPin(Context c, String pin) {
        c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().putString("kid_pin", pin).apply();
    }

    /** A profile's own PIN, asked when switching to it; "" for none. */
    static String pinOf(Context c, String id) {
        return c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).getString("pin_" + id, "");
    }

    static void setPinOf(Context c, String id, String pin) {
        c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().putString("pin_" + id, pin).apply();
    }

    // ---- adding, changing and removing profiles ----------------------------------------------------------

    /**
     * A typed name made safe to keep: one line, no tabs, at most 20 characters as a person counts them. A flag or
     * a family emoji (several code points joined) is one character and is never cut in half. "" when nothing is left.
     */
    static String cleanName(String typed) {
        if (typed == null) return "";
        String s = typed.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (graphemes(s) > NAME_MAX) s = firstGraphemes(s, NAME_MAX).trim();
        return softCaps(s);
    }

    /** How many characters a person sees in `s`: a flag or an emoji made of joined parts counts once. */
    static int graphemes(CharSequence s) {
        java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
        it.setText(s.toString());
        int n = 0;
        while (it.next() != java.text.BreakIterator.DONE) n++;
        return n;
    }

    /** The first `n` characters of `s` as a person sees them (all of it when shorter), never cut inside one. */
    static String firstGraphemes(String s, int n) {
        java.text.BreakIterator it = java.text.BreakIterator.getCharacterInstance();
        it.setText(s);
        int end = 0;
        for (int i = 0; i < n; i++) {
            int next = it.next();
            if (next == java.text.BreakIterator.DONE) return s;
            end = next;
        }
        return s.substring(0, end);
    }

    /**
     * A name typed with the keyboard's capitals on ("SAM") as people write it ("Sam"): the Control
     * Center and the IPTV menu show the name as kept. Words under four letters ("AJ", "MOM") stay as typed.
     */
    static String softCaps(String name) {
        if (name == null) return "";
        StringBuilder out = new StringBuilder();
        String[] words = name.split(" ", -1);
        for (int k = 0; k < words.length; k++) {
            String w = words[k];
            if (k > 0) out.append(' ');
            boolean shouting = w.codePointCount(0, w.length()) >= 4;
            for (int i = 0; i < w.length() && shouting; i++) shouting = Character.isLetter(w.charAt(i)) && !Character.isLowerCase(w.charAt(i));
            int first = w.isEmpty() ? 0 : Character.charCount(w.codePointAt(0));
            out.append(shouting ? w.substring(0, first) + w.substring(first).toLowerCase(java.util.Locale.ROOT) : w);
        }
        return out.toString();
    }

    /** The longest name kept, in characters (cleanName cuts what is longer; the name box stops there too). */
    static final int NAME_MAX = 20;

    /**
     * Why a typed name cannot be kept for profile `id` (null for a new one), or null when it can: nothing but
     * spaces, or another profile already has it, so two cards would look the same.
     */
    static String nameProblem(List<String[]> profiles, String typed, String id) {
        String clean = cleanName(typed);
        if (clean.isEmpty()) return "Type a name first";
        for (String[] p : profiles) {
            if (!p[0].equals(id) && p[1].equalsIgnoreCase(clean)) return "There is already a profile called " + p[1] + ". Type another name.";
        }
        return null;
    }

    /** The first coloured initials no profile wears yet ("c0".."c5"), so a new profile does not start as someone else's photo. */
    static String freeColour(List<String[]> profiles) {
        for (int i = 0; i < COLOURS.length; i++) {
            boolean used = false;
            for (String[] p : profiles) if (("c" + i).equals(p[3])) used = true;
            if (!used) return "c" + i;
        }
        return "c0";
    }

    /** An id no profile has, made from the time: it names the new profile's settings file. */
    static String newId(List<String[]> profiles, long now) {
        String id = "p" + Long.toString(now, 36);
        while (find(profiles, id) != null) id = "p" + Long.toString(++now, 36);
        return id;
    }

    /** Whether another profile fits. */
    static boolean canAdd(List<String[]> profiles) {
        return profiles.size() < MAX;
    }

    /** Adds a profile at the end and returns it, or null when the family is full. Lists start separate. */
    static String[] add(Context c, String name, String picture, boolean child) {
        List<String[]> list = editable(c);
        String clean = cleanName(name);
        if (nameProblem(list, clean, null) != null || !canAdd(list)) return null;
        String[] p = {newId(list, System.currentTimeMillis()), clean, child ? "1" : "0", picture, "0"};
        list.add(p);
        save(c, list);
        return p;
    }

    private static void change(Context c, String id, int field, String value) {
        List<String[]> list = editable(c);
        String[] p = find(list, id);
        if (p == null) return;
        p[field] = value;
        save(c, list);
    }

    /** A blank name, or one another profile has, is never kept: the old name stays. */
    static void rename(Context c, String id, String name) {
        if (nameProblem(all(c), name, id) == null) change(c, id, 1, cleanName(name));
    }

    static void setPicture(Context c, String id, String picture) {
        change(c, id, 3, picture);
    }

    /** Switches sharing the main profile's lists on or off. The active profile's lists are then read afresh. */
    static void setShare(Context c, String id, boolean on) {
        change(c, id, 4, on ? "1" : "0");
        prefs(c);                   // the active profile's settings are pointed at the right lists now
        if (still(c, id)) stale = true;
    }

    /**
     * Removes a profile (never the main one) and deletes its settings file and PIN. The active
     * profile cannot be removed: the caller switches away first.
     */
    static boolean remove(Context c, String id) {
        List<String[]> list = editable(c);
        String[] p = find(list, id);
        if (p == null || isMain(p) || still(c, id)) return false;
        list.remove(p);
        save(c, list);
        forget(c, id);
        return true;
    }

    /**
     * What a profile that is no longer on the list left on this stick: its settings file (history, lists, dock),
     * its PIN and its saved files. Used by remove(), and when a setup received from another TV leaves it out.
     */
    static void forget(Context c, String id) {
        if ("main".equals(id)) return;           // the main profile is always on the list
        SharedPreferences sp = c.getSharedPreferences(file(id), Context.MODE_PRIVATE);
        Library.share(sp, null);
        final String listsPath = sp.getString("charts_file", null);   // read before the settings are emptied
        sp.edit().clear().commit();          // the copy kept in memory is emptied too, not only the file
        c.deleteSharedPreferences(file(id));
        c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().remove("pin_" + id).apply();
        forgetFiles(c, id, listsPath);
    }

    /**
     * The profile list to keep when a setup from another TV brings `received`: the sender's list, plus the
     * profile in use here (`active`) when the sender's leaves it out. Whoever is watching is never moved
     * without asking: a child stays in their own profile with its limits, rather than landing in the main one
     * with none, and leaving it goes through the PINs as always. It can be removed afterwards as usual.
     */
    static List<String[]> received(List<String[]> before, String received, String active) {
        List<String[]> after = decode(received);
        String[] now = find(before, active);
        if (now != null && find(after, active) == null) after.add(now.clone());
        return after;
    }

    /** The ids in `before` that `after` no longer has (never the main profile): their leftovers go. */
    static List<String> dropped(List<String[]> before, List<String[]> after) {
        List<String> out = new ArrayList<>();
        for (String[] p : before) if (!isMain(p) && find(after, p[0]) == null) out.add(p[0]);
        return out;
    }

    /**
     * What a removed profile left in files, deleted off the main thread: its saved Encore lists (and their half-written
     * .new copy) and the profile files exported from it (profile-<id>-*.json), in the private folder and on the shared one.
     */
    private static void forgetFiles(final Context c, final String id, final String listsPath) {
        final Context app = c.getApplicationContext();
        Ui.work(() -> {
            try {
                java.io.File kept = new java.io.File(app.getCacheDir(), "kept");
                String lists = Charts.listsFile(id);
                new java.io.File(kept, lists).delete();
                new java.io.File(kept, lists + ".new").delete();
                if (listsPath != null) {
                    new java.io.File(listsPath).delete();
                    new java.io.File(listsPath + ".new").delete();
                }
                String prefix = "profile-" + id.replaceAll("[^A-Za-z0-9_]", "") + "-";
                for (java.io.File dir : new java.io.File[]{ProfileMove.dir(app), ProfileMove.outbox(app)}) {
                    java.io.File[] all = dir == null ? null : dir.listFiles();
                    if (all == null) continue;
                    for (java.io.File f : all) {
                        if (f.getName().startsWith(prefix) && ProfileMove.profileFile(f.getName())) f.delete();
                    }
                }
            } catch (Throwable ignored) {        // leftovers only; the profile itself is already gone
            }
        });
    }

    /**
     * Once, after the Guest profile was removed (30 Nov): what a visitor left on the stick goes, off the main
     * thread: its settings file (its history and lists), its PIN, and its saved Encore lists. Nothing reads them
     * any more, but a visitor's history should not stay on the TV.
     */
    static void forgetGuest(final Context c) {
        final Context app = c.getApplicationContext();
        Ui.work(() -> {
            SharedPreferences g = app.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE);
            if (g.getBoolean(GUEST_GONE, false)) return;
            app.deleteSharedPreferences(file(GUEST));
            java.io.File kept = new java.io.File(app.getCacheDir(), "kept");
            String lists = Charts.listsFile(GUEST);
            new java.io.File(kept, lists).delete();
            new java.io.File(kept, lists + ".new").delete();
            g.edit().remove("pin_" + GUEST).putBoolean(GUEST_GONE, true).apply();
        });
    }

    /** The old guest's id, and the note that what it left has been deleted (see forgetGuest). */
    static final String GUEST = "guest", GUEST_GONE = "guest_gone";

    /** What a picture setting is called in a list. */
    static String pictureName(String picture) {
        String[] all = choices();
        for (int i = 0; i < all.length; i++) if (all[i].equals(picture)) return "Photo " + (i + 1);
        int colour = colourOf(picture);
        return colour >= 0 ? COLOUR_NAMES[colour] + " initials" : "Initials";
    }

    /** The colour number of coloured initials ("c0".."c5"), or -1. */
    static int colourOf(String picture) {
        if (picture == null || picture.length() != 2 || picture.charAt(0) != 'c') return -1;
        int i = picture.charAt(1) - '0';
        return i >= 0 && i < COLOURS.length ? i : -1;
    }

    /** The first letter of a name, as a capital (a flag or joined emoji is kept whole, not cut to its first part). */
    static String initial(String name) {
        if (name == null || name.isEmpty()) return "?";
        return firstGraphemes(name, 1).toUpperCase(java.util.Locale.getDefault());
    }

    /** A profile's round face: its photo, or its first letter on a coloured disc. `letterSp` sizes the letter. */
    static View face(Context c, String[] p, float letterSp) {
        int res = p[3].isEmpty() || colourOf(p[3]) >= 0 ? 0 : c.getResources().getIdentifier(p[3], "drawable", c.getPackageName());
        // Not in this build (a public build over a personal one): the copy kept on this TV.
        android.graphics.Bitmap kept = res == 0 && colourOf(p[3]) < 0 ? keptFace(c, p[3]) : null;
        View face;
        if (res != 0 || kept != null) {
            ImageView pic = new ImageView(c);
            if (res != 0) pic.setImageResource(res);
            else pic.setImageBitmap(kept);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face = pic;
        } else {
            TextView letter = new TextView(c);
            letter.setText(initial(p[1]));
            letter.setTextColor(0xFFFFFFFF);
            letter.setTextSize(TypedValue.COMPLEX_UNIT_SP, letterSp);
            letter.setGravity(Gravity.CENTER);
            int colour = colourOf(p[3]);
            GradientDrawable disc = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    colour >= 0 ? COLOURS[colour] : "1".equals(p[2]) ? COLOURS[1] : COLOURS[0]);
            disc.setShape(GradientDrawable.OVAL);
            letter.setBackground(disc);
            face = letter;
        }
        Kit.oval(face);
        return face;
    }

    private static final java.util.Map<String, android.graphics.Bitmap> keptFaces = new java.util.HashMap<>();

    /** A photo kept on this TV (Person.face), read once: they are small (384 px squares). */
    private static synchronized android.graphics.Bitmap keptFace(Context c, String name) {
        if (keptFaces.containsKey(name)) return keptFaces.get(name);
        java.io.File f = Person.face(c, name);
        android.graphics.Bitmap b = f == null ? null : android.graphics.BitmapFactory.decodeFile(f.getPath());
        keptFaces.put(name, b);
        return b;
    }

    /** The width in dp of each picture on "Who's watching?" when `cards` are shown: smaller as more must fit. */
    static int pictureDp(int cards) {
        return Math.min(150, 900 / Math.max(1, cards) - 10 - 2 * cardPadDp(cards));
    }

    static int cardPadDp(int cards) {
        return cards <= 4 ? 30 : 14;
    }

    /**
     * Set when the active profile started or stopped sharing the main profile's lists: the home screen is
     * built again (as on a switch) so every row shows the lists now in use.
     */
    static boolean stale;

    /** Builds the active profile's home screen again with its lists read afresh. */
    static void reload(MainActivity a) {
        stale = false;
        switchTo(a, current(a)[0]);
    }

    /** Set when a profile was just chosen: the home screen that is built next makes an entrance. */
    static boolean entering;

    /** Makes another profile the active one and rebuilds the home screen as theirs. */
    static void switchTo(MainActivity a, String id) {
        entering = true;
        stale = false;
        a.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().putString("profile", id).apply();
        Library.reset();
        Charts.reset();
        Today.reset();
        Yours.reset();                 // the next profile never sees the last one's You page
        a.recreate();
    }

    /**
     * The "Who's watching?" screen, and the PIN pad it turns into. Drawn over the home screen; it takes every
     * key while it is up.
     */
    static final class Picker {
        private final MainActivity a;
        private final float d;
        private FrameLayout view;
        private final List<View> cards = new ArrayList<>();
        /** The profiles on screen, in card order. */
        private final List<String[]> shown = new ArrayList<>();
        private int sel;
        // PIN pad
        private String need, entered = "";
        private Runnable onPin, onCancel;
        /** Menu on the Kids lock's pad: the way back in for a grown-up who forgot that PIN (see forgotPin). */
        private Runnable onForgot;
        private java.util.function.Consumer<String> onChosen;
        private String wrong;
        private TextView dots, prompt;
        private final List<TextView> digits = new ArrayList<>();
        private int digit;

        Picker(MainActivity a) {
            this.a = a;
            this.d = a.getResources().getDisplayMetrics().density;
        }

        boolean isOpen() {
            return view != null;
        }

        private int px(float dp) {
            return (int) (dp * d);
        }

        private TextView text(String s, float sp, int color) {
            TextView t = new TextView(a);
            t.setText(s);
            t.setTextColor(color);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setShadowLayer(8f, 0f, 1f, 0x80000000);
            t.setGravity(Gravity.CENTER);              // everything on this screen is centred
            return t;
        }

        private LinearLayout open(String heading) {
            close();
            view = new FrameLayout(a);
            view.setBackground(Frost.page(view));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setClipChildren(false);                // the chosen picture grows a little past its row
            col.setClipToPadding(false);
            view.setClipChildren(false);
            TextView h = text(heading, 30, 0xFFFFFFFF);
            h.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            col.addView(h);
            view.addView(col, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            ((ViewGroup) a.findViewById(android.R.id.content)).addView(view, new FrameLayout.LayoutParams(-1, -1));
            view.setAlpha(0f);
            view.animate().alpha(1f).setDuration(220).start();
            return col;
        }

        /** True while the chosen picture is growing and the screen is fading: keys wait. */
        private boolean leaving;

        /**
         * The way out of "Who's watching?": the chosen picture grows and the others fall away while the whole
         * screen fades, then `then` runs (the home screen arrives underneath, or the other profile is loaded).
         */
        private void leave(final Runnable then) {
            if (view == null || leaving) return;
            leaving = true;
            for (int i = 0; i < cards.size(); i++) {
                View c = cards.get(i);
                if (i == sel) c.animate().scaleX(1.22f).scaleY(1.22f).setDuration(300).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
                else c.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(200).start();
            }
            view.animate().alpha(0f).setStartDelay(140).setDuration(260).withEndAction(() -> {
                leaving = false;
                then.run();
            }).start();
        }

        void close() {
            leaving = false;
            if (view == null) return;
            ((ViewGroup) a.findViewById(android.R.id.content)).removeView(view);
            view = null;
            a.findViewById(android.R.id.content).postDelayed(a::refreshFocusLookIfHome, 180);   // the selected app's name again
            cards.clear();
            digits.clear();
            onPin = null;
            onCancel = null;
            onChosen = null;
            onForgot = null;
            okDown = false;
        }

        /** The "+ Add profile" card's place in `shown`. */
        private static final String[] ADD = {"+", "Add profile", "0", "", "0"};

        /**
         * True when "Who's watching?" was opened on purpose (the top-bar face, Settings' Profile): Back then stays
         * in the current profile. On wake or start it is the way in, so Back does nothing there.
         */
        private boolean backStays;

        /** Opens "Who's watching?"; `onPurpose` lets Back leave it (see backStays). */
        void show(boolean onPurpose) {
            backStays = onPurpose;
            show();
        }

        /** Who's watching? One round picture per profile; Left and Right choose, OK goes, hold OK or Menu edits. */
        void show() {
            LinearLayout col = open("Who’s watching?");
            LinearLayout row = new LinearLayout(a);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setPadding(0, px(40), 0, 0);
            String[] now = current(a);
            boolean child = kid(a);
            shown.clear();
            sel = 0;
            List<String[]> all = all(a);
            shown.addAll(all);
            if (!child && canAdd(all)) shown.add(ADD);
            int size = pictureDp(shown.size()), pad = cardPadDp(shown.size());
            for (int i = 0; i < shown.size(); i++) {
                String[] p = shown.get(i);
                LinearLayout card = new LinearLayout(a);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                card.setPadding(px(pad), 0, px(pad), 0);
                card.setClipChildren(false);
                FrameLayout ring = new FrameLayout(a);
                ring.setPadding(px(5), px(5), px(5), px(5));
                View face;
                if (p == ADD) {
                    // A quiet glass disc with a plus: the way to add someone, in the row where they will appear.
                    TextView plus = text("+", 60f * size / 150, 0xE6FFFFFF);
                    GradientDrawable disc = new GradientDrawable();
                    disc.setShape(GradientDrawable.OVAL);
                    disc.setColor(0x26FFFFFF);
                    plus.setBackground(disc);
                    face = plus;
                } else {
                    face = face(a, p, 60f * size / 150);
                }
                ring.addView(face, new FrameLayout.LayoutParams(px(size), px(size)));
                card.addView(ring);
                TextView name = text(p[1], 17, 0xFFFFFFFF);
                name.setPadding(0, px(14), 0, 0);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setMaxWidth(px(size + 10 + pad));
                card.addView(name);
                if ("1".equals(p[2])) card.addView(text("Kids", 11, 0xB3FFFFFF));
                card.setTag(ring);
                cards.add(card);
                row.addView(card);
                if (p[0].equals(now[0])) sel = i;
            }
            col.addView(row);
            TextView hint = text((child ? "Left and Right to choose, OK to start"
                    : "Left and Right to choose, OK to start, hold OK to change a profile")
                    + (backStays ? ", Back to stay" : ""), 11, 0x99FFFFFF);
            hint.setPadding(0, px(30), 0, 0);
            col.addView(hint);
            paintCards();
        }

        private void paintCards() {
            for (int i = 0; i < cards.size(); i++) {
                View card = cards.get(i), ring = (View) card.getTag();
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(0x00000000);
                g.setStroke(px(3), i == sel ? 0xF2FFFFFF : 0x00FFFFFF);
                ring.setBackground(g);
                card.animate().scaleX(i == sel ? 1.1f : 0.94f).scaleY(i == sel ? 1.1f : 0.94f).alpha(i == sel ? 1f : 0.6f)
                        .setDuration(160).start();
            }
        }

        /** Asks for the Kids lock PIN, then runs `then`. With no PIN set it runs at once. Back closes the pad. */
        void askPin(Runnable then) {
            askPin(then, null);
        }

        /** As above; Back on the pad runs `cancel` (when not null) after closing it. */
        void askPin(Runnable then, Runnable cancel) {
            if (pin(a).isEmpty()) {
                then.run();
                return;
            }
            pad("Enter the PIN", pin(a), null, then, cancel, "That is not the PIN. Try again, press Back, or Menu if it is forgotten.");
            onForgot = () -> forgotPin(then, cancel);
            prompt.setText(prompt.getText() + ", Menu if the PIN is forgotten");
        }

        /**
         * A forgotten Kids lock PIN would otherwise lock the family in a child's profile for good (clearing the
         * app's data on the Fire TV would also lose every profile and the IPTV account). So Menu on its pad offers
         * a way that a grown-up can take and a young child is unlikely to: the main profile's own PIN when it has
         * one, otherwise a sum a child cannot do in their head (two two-digit numbers multiplied). Right, the Kids
         * lock is switched off and what was asked for goes on; a new PIN is set in Settings. Wrong answers count
         * towards the pad's 30-second wait, as wrong PINs do.
         */
        private void forgotPin(final Runnable then, final Runnable cancel) {
            Runnable clear = () -> {
                setPin(a, "");
                a.notice("Kids lock is off. Set a new PIN in Settings, at the foot of the Control Center");
                if (then != null) then.run();
            };
            String mainPin = pinOf(a, "main");
            if (!mainPin.isEmpty()) {
                pad("Forgot the PIN? Enter " + all(a).get(0)[1] + "’s own PIN", mainPin, null, clear, cancel,
                        "That is not the PIN. Try again, or press Back.");
                return;
            }
            java.util.Random r = new java.security.SecureRandom();
            int x = 32 + r.nextInt(68), y = 32 + r.nextInt(68);    // 32 × 32 = 1024 to 99 × 99 = 9801: always four digits
            pad("Forgot the PIN? A grown-up: what is " + x + " × " + y + "?", String.valueOf(x * y), null, clear, cancel,
                    "That is not the answer. Try again, or press Back.");
        }

        /**
         * Sets a new four-digit Kids lock PIN, typed twice: one slip would otherwise keep a grown-up out of their own
         * profile once a child's is in use. Back on either pad runs `cancel` (when not null) and sets nothing.
         */
        void choosePin(final Runnable then, final Runnable cancel) {
            pad("Choose a 4-digit PIN", null, first -> pad("Enter the same PIN again", first, null, () -> {
                setPin(a, first);
                then.run();
            }, cancel, "The two PINs were not the same. Try again, or press Back."), null, cancel, null);
        }

        /** Asks for profile `p`'s own PIN, then runs `then`; with none set it runs at once. */
        void askPinFor(String[] p, Runnable then, Runnable cancel) {
            String need = pinOf(a, p[0]);
            if (need.isEmpty()) {
                then.run();
                return;
            }
            pad("Enter " + p[1] + "’s PIN", need, null, then, cancel, "That is not the PIN. Try again, or press Back.");
        }

        /** Sets a new PIN for profile `p`: typed twice, so a slip of the finger cannot lock anyone out. */
        void choosePinFor(final String[] p, final Runnable then, final Runnable cancel) {
            pad("Choose a 4-digit PIN for " + p[1], null, first -> pad("Enter the same PIN again", first, null, () -> {
                setPinOf(a, p[0], first);
                then.run();
            }, cancel, "The two PINs were not the same. Try again, or press Back."), null, cancel, null);
        }

        /**
         * The PIN pad. With `chosen` the four digits are a new PIN, handed to it; otherwise they must equal
         * `expected`, and `wrongText` says so when they do not.
         */
        private void pad(String heading, String expected, java.util.function.Consumer<String> chosen, Runnable then,
                         Runnable cancel, String wrongText) {
            LinearLayout col = open(heading);
            need = expected;
            entered = "";
            digit = 0;
            dots = text("", 34, 0xFFFFFFFF);
            dots.setLetterSpacing(0.4f);
            dots.setPadding(0, px(22), 0, px(18));
            col.addView(dots);
            LinearLayout row = new LinearLayout(a);
            for (int i = 0; i < 10; i++) {
                TextView t = text(String.valueOf(i), 22, 0xFFFFFFFF);
                t.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(52), px(52));
                lp.setMargins(px(5), 0, px(5), 0);
                row.addView(t, lp);
                digits.add(t);
            }
            col.addView(row);
            prompt = text("Left and Right to choose a digit, OK to enter it, Back to take one back or cancel", 11, 0x99FFFFFF);
            prompt.setPadding(0, px(26), 0, 0);
            col.addView(prompt);
            onPin = then;              // after open(), which clears them
            onChosen = chosen;
            onCancel = cancel;
            wrong = wrongText;
            paintPad();
        }

        private void paintPad() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(i < entered.length() ? '●' : '○');
            dots.setText(sb);
            for (int i = 0; i < digits.size(); i++) {
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(i == digit ? 0x402E8CFF : 0x1FFFFFFF);
                g.setStroke(px(i == digit ? 2 : 1), i == digit ? 0xF2FFFFFF : 0x33FFFFFF);
                digits.get(i).setBackground(g);
            }
        }

        /** The four digits are in. */
        private void padDone() {
            Runnable then = onPin;
            java.util.function.Consumer<String> chosen = onChosen;
            String got = entered;
            if (chosen != null) {
                close();
                chosen.accept(got);
                if (then != null) then.run();
            } else if (got.equals(need)) {
                padWrong = 0;
                close();
                if (then != null) then.run();
            } else {
                entered = "";
                if (++padWrong >= PAD_TRIES) {                    // five misses in a row: the pad waits a while
                    padWrong = 0;
                    padLockedUntil = android.os.SystemClock.elapsedRealtime() + PAD_LOCK_MS;
                    prompt.setText("Too many tries. Wait 30 seconds, or press Back.");
                } else {
                    prompt.setText(wrong);
                }
            }
        }

        /** True while the pad is waiting out its lockout: digits are ignored, Back still leaves. */
        private boolean padLocked() {
            return android.os.SystemClock.elapsedRealtime() < padLockedUntil;
        }

        /** True between OK going down on a card and coming up: OK acts when it is let go, unless it was held. */
        private boolean okDown;

        /** Every key while the screen is up. */
        boolean onKey(KeyEvent e) {
            if (leaving) return true;
            int key = e.getKeyCode();
            boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER;
            if (ok && digits.isEmpty() && !cards.isEmpty()) {
                // On the cards OK starts a profile when let go; held, it opens that profile's settings.
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) okDown = true;
                else if (e.getAction() == KeyEvent.ACTION_DOWN && okDown && e.getRepeatCount() >= 1) {
                    okDown = false;
                    manage(shown.get(sel));
                } else if (e.getAction() == KeyEvent.ACTION_UP && okDown) {
                    okDown = false;
                    choose();
                }
                return true;
            }
            if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return true;
            if (!digits.isEmpty()) {                              // the PIN pad
                if (key == KeyEvent.KEYCODE_DPAD_LEFT) digit = (digit + 9) % 10;
                else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) digit = (digit + 1) % 10;
                else if (key == KeyEvent.KEYCODE_BACK && !entered.isEmpty()) {
                    entered = takeBack(entered);                   // one wrong digit: only that one goes
                } else if (key == KeyEvent.KEYCODE_BACK) {
                    Runnable back = onCancel;
                    close();
                    if (back != null) back.run();                  // one step back: to where the pad was asked from
                    return true;
                } else if (key == KeyEvent.KEYCODE_MENU && onForgot != null) {
                    onForgot.run();                                // the Kids lock's pad only: forgot the PIN
                    return true;
                } else if (ok && onChosen == null && padLocked()) {
                    return true;                                   // locked out: the key is ignored
                } else if (ok) {
                    entered += digit;
                    if (entered.length() == 4) {
                        padDone();
                        return true;
                    }
                }
                paintPad();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) sel = Math.max(0, sel - 1);
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) sel = Math.min(cards.size() - 1, sel + 1);
            else if (key == KeyEvent.KEYCODE_MENU && !cards.isEmpty()) {
                manage(shown.get(sel));
                return true;
            } else if (key == KeyEvent.KEYCODE_BACK && backStays && !cards.isEmpty()) {
                stay();
                return true;
            }
            paintCards();
            return true;
        }

        /** Back: as OK on the profile already in use, with no PIN (nobody is changing who watches). */
        private void stay() {
            String now = current(a)[0];
            for (int i = 0; i < shown.size(); i++) {
                if (shown.get(i) != ADD && shown.get(i)[0].equals(now)) {
                    sel = i;
                    enter(shown.get(i), true);
                    return;
                }
            }
        }

        /** OK on a card: the Kids lock to leave a child's profile, then the chosen profile's own PIN, then in. */
        private void choose() {
            final String[] target = shown.get(sel);
            if (target == ADD) {
                manage(ADD);
                return;
            }
            if (kid(a) && !still(a, target[0])) {
                askPin(() -> askPinFor(target, () -> enter(target, false), this::show), this::show);
            } else if (!pinOf(a, target[0]).isEmpty()) {
                askPinFor(target, () -> enter(target, false), this::show);
            } else {
                enter(target, true);
            }
        }

        /** Goes into `target`'s home screen; `animate` when "Who's watching?" is still showing (no PIN pad came between). */
        private void enter(final String[] target, boolean animate) {
            if (still(a, target[0]) && !stale) {
                a.arrive(false);                 // the home screen settles into place as this screen fades off it
                Runnable done = () -> {
                    close();
                    a.afterPicker();
                };
                if (animate) leave(done);
                else done.run();
            } else if (animate) {
                leave(() -> switchTo(a, target[0]));
            } else {
                switchTo(a, target[0]);
            }
        }

        /**
         * Hold OK or Menu on a card (or OK on "Add profile"): that profile's settings, on the settings sheet. Back
         * from there comes back here. Not in a child's profile.
         */
        private void manage(String[] p) {
            if (kid(a)) return;
            final String id = p[0];
            final Runnable back = a.sheet.backToPicker;
            Runnable open = () -> {
                close();
                a.sheet.show(p == ADD ? () -> a.sheet.addProfile(back) : () -> a.sheet.profilePage(id, back), null);
            };
            // A profile's page can rename it, change its picture and save its history to a file: someone else's
            // locked profile asks its PIN first, as switching to it does. The one in use was unlocked on the way in.
            if (p != ADD && !still(a, id) && !pinOf(a, id).isEmpty()) askPinFor(p, open, this::show);
            else open.run();
        }
    }
}
