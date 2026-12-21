package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Apple's dark frosted glass, drawn cheaply enough for a TV stick.
 *
 *   - the wallpaper shows through blurred, its colour lifted only slightly (saturation 1.15), so a vivid
 *     wallpaper does not turn a panel into a blob of its colour;
 *   - a neutral black covers it at about 35-45 % (a little more over a bright or busy picture), so the glass
 *     reads as dark glass on any wallpaper and white text on it always reads;
 *   - on that lie an even faint veil, a hairline rim at low alpha and a subtle highlight under the top edge;
 *   - each piece is slightly magnified, as a lens (on the old stick a little more along its edge).
 *
 * Nothing here blurs at draw time. The wallpaper is copied once per change at 480x270; stretching that back up
 * is the softening. Each piece then draws the part of that copy that lies behind it, on every frame it moves.
 */
final class Frost {

    /** The wallpaper, lightly blurred: what clear glass shows. */
    private static Bitmap backdrop;
    /** The wallpaper, heavily blurred: what a reading surface (the Today page) sits on. */
    private static Bitmap deep;
    /** How bright the picture behind the glass is, 0..1; drives the adaptive tint. */
    private static float brightness = 0.3f;

    private Frost() {
    }

    /**
     * Call when the wallpaper (or whatever fills the screen) changes. Any size; it is resampled here and given
     * a proper blur: three passes of a box blur, which is a close and cheap stand-in for a Gaussian and has none
     * of the blockiness of simply stretching a small copy.
     */
    /** Lite mode: no blurred picture behind anything. Glass is drawn as plain dark panes, which costs almost nothing. */
    static boolean flat;

    static void setBackdrop(Bitmap screen) {
        if (screen == null || flat) {
            backdrop = null;
            deep = null;
            if (flat) {
                brightness = 0.08f;
                sheetBright = 0.08f;
                sheetBusy = 0f;
            }
            return;
        }
        backdrop = blur(Bitmap.createScaledBitmap(screen, 480, 270, true), 3, 3);
        deep = blur(Bitmap.createScaledBitmap(screen, 240, 135, true), 7, 3);
        float[] m = measure(screen);
        brightness = m[0];
        sheetBright = m[1];
        sheetBusy = m[2];
    }

    /**
     * The newer sticks (API 30 and later, out of Lite mode): the glass is real frosted glass. The blur is
     * RenderScript's Gaussian (ScriptIntrinsicBlur) made in the background from a 480x270 copy, once per
     * wallpaper, and each piece is one anti-aliased rounded shape filled with that picture (a BitmapShader moved
     * to where the piece is on the screen), so its corners are smooth and nothing is clipped or allocated per frame.
     */
    static boolean modern() {
        return android.os.Build.VERSION.SDK_INT >= 30 && !flat;
    }

    /** The picture the current backdrop was made from, so the same wallpaper is never blurred twice. */
    private static Bitmap source;
    private static int generation;
    private static android.renderscript.RenderScript rs;
    private static final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * As setBackdrop(screen), but on the newer sticks the work is done off the main thread; `ready` runs on the
     * main thread once the new glass can be drawn (until then the glass keeps showing the previous blur).
     * On the old stick this is setBackdrop(screen) as before, done at once.
     */
    static void setBackdrop(android.content.Context c, final Bitmap screen, final Runnable ready) {
        setBackdrop(c, screen, null, ready);
    }

    /**
     * As above; `id` names the wallpaper (null: it is known by a sample of its pixels). The blurs made are saved
     * on the stick by wallpaper, size and path (RenderScript or box), and read back instead of made again.
     */
    static void setBackdrop(android.content.Context c, final Bitmap screen, String id, final Runnable ready) {
        warm(c);
        if (screen == null || flat) {
            source = null;
            setBackdrop(screen);
            return;
        }
        final String key = diskKey(id != null ? id : fingerprint(screen), screen.getWidth(), screen.getHeight(), modern());
        if (!modern()) {
            source = null;
            if (key.equals(loadedKey) && backdrop != null) return;      // read from the stick at start: already right
            ++generation;
            Object[] kept = readBlurs(key);
            if (kept != null) {
                show(key, kept);
                return;
            }
            setBackdrop(screen);
            final Bitmap soft = backdrop, calm = deep;
            final float[] m = {brightness, sheetBright, sheetBusy};
            loadedKey = key;
            Ui.work(() -> saveBlurs(key, soft, calm, m));
            return;
        }
        if (screen == source && backdrop != null) return;
        source = screen;
        final int gen = ++generation;
        if (key.equals(loadedKey) && backdrop != null) return;          // the glass read at start is this wallpaper's
        final android.content.Context app = c.getApplicationContext();
        Ui.work(() -> {
            Object[] kept = readBlurs(key);
            if (kept == null) {
                final Bitmap soft, calm;
                final float[] m;
                try {
                    soft = gauss(app, Bitmap.createScaledBitmap(screen, 480, 270, true), 22f, 1);
                    calm = gauss(app, Bitmap.createScaledBitmap(screen, 240, 135, true), 25f, 2);
                    m = measure(screen);
                } catch (Throwable e) {          // out of memory, or no RenderScript: the glass stays as it was
                    return;
                }
                kept = new Object[]{soft, calm, m};
                saveBlurs(key, soft, calm, m);
            }
            final Object[] ok = kept;
            main.post(() -> {
                if (gen != generation || flat) return;
                show(key, ok);
                if (ready != null) ready.run();
            });
        });
    }

    // ---- the blurs kept on the stick, so the glass is right from the first frame of a cold start ----------

    private static java.io.File frostDir;
    /** The key of the blurs now showing when they were read from (or saved to) the stick; "" if not. */
    private static String loadedKey = "";
    private static boolean warmed;
    /** How many wallpapers' blurs are kept. */
    static final int KEEP_SETS = 8;

    /** The file key for one wallpaper's blurs: the wallpaper, its size and how it was blurred (RenderScript or box). */
    static String diskKey(String id, int w, int h, boolean renderScript) {
        return IptvStore.sha1("frost2|" + id + "|" + w + "x" + h + "|" + (renderScript ? "rs" : "box")).substring(0, 20);
    }

    /** A wallpaper known by its size and a grid of 9x6 of its pixels: cheap (54 reads), and different for any two photos. */
    static String fingerprint(Bitmap b) {
        try {
            return sample(b);
        } catch (RuntimeException e) {                // pixels that cannot be read: this bitmap alone
            return "g" + System.identityHashCode(b) + "_" + b.getGenerationId();
        }
    }

    private static String sample(Bitmap b) {
        StringBuilder s = new StringBuilder().append(b.getWidth()).append('x').append(b.getHeight()).append(b.getConfig());
        int w = b.getWidth(), h = b.getHeight();
        for (int y = 0; y < 6; y++)
            for (int x = 0; x < 9; x++) s.append(',').append(Integer.toHexString(b.getPixel((2 * x + 1) * w / 18, (2 * y + 1) * h / 12)));
        return IptvStore.sha1(s.toString());
    }

    private static void show(String key, Object[] kept) {
        backdrop = (Bitmap) kept[0];
        deep = (Bitmap) kept[1];
        float[] m = (float[]) kept[2];
        brightness = m[0];
        sheetBright = m[1];
        sheetBusy = m[2];
        loadedKey = key;
    }

    /**
     * Reads the blurs last shown, once, before anything is computed (main thread, two small pictures): the glass
     * of a cold start is right at once instead of grey until the new blur is made. Glass calls it itself.
     */
    static void warm(android.content.Context c) {
        if (warmed || c == null) return;
        warmed = true;
        frostDir = new java.io.File(c.getApplicationContext() != null ? c.getApplicationContext().getCacheDir() : c.getCacheDir(), "frost");
        if (flat || backdrop != null) return;
        try {
            java.io.File last = new java.io.File(frostDir, "last");
            if (!last.isFile()) return;
            String key;
            try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(last))) {
                key = in.readLine();
            }
            if (key == null || !key.matches("[0-9a-f]{20}")) return;
            Object[] kept = readBlurs(key);
            if (kept != null && backdrop == null && !flat) show(key, kept);
        } catch (Throwable ignored) {
        }
    }

    /** {soft, deep, measures} saved for `key`, or null. */
    private static Object[] readBlurs(String key) {
        java.io.File d = frostDir;
        if (d == null) return null;
        try {
            java.io.File m = new java.io.File(d, key + ".m"), s = new java.io.File(d, key + ".soft.png"), p = new java.io.File(d, key + ".deep.png");
            if (!m.isFile() || !s.isFile() || !p.isFile()) return null;
            float[] f = new float[3];
            try (java.io.BufferedReader in = new java.io.BufferedReader(new java.io.FileReader(m))) {
                String[] v = in.readLine().split(" ");
                for (int i = 0; i < 3; i++) f[i] = Float.parseFloat(v[i]);
            }
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap soft = android.graphics.BitmapFactory.decodeFile(s.getPath(), o);
            Bitmap calm = android.graphics.BitmapFactory.decodeFile(p.getPath(), o);
            if (soft == null || calm == null) return null;
            long now = System.currentTimeMillis();
            m.setLastModified(now);
            return new Object[]{soft, calm, f};
        } catch (Throwable e) {
            return null;
        }
    }

    /** Saves one wallpaper's blurs (lossless) and notes them as the last shown; keeps KEEP_SETS sets. Off the main thread. */
    private static synchronized void saveBlurs(String key, Bitmap soft, Bitmap calm, float[] m) {
        java.io.File d = frostDir;
        if (d == null || soft == null || calm == null) return;
        try {
            if (!d.exists()) d.mkdirs();
            java.io.File mf = new java.io.File(d, key + ".m");
            if (!mf.isFile()) {
                if (!writePng(soft, new java.io.File(d, key + ".soft.png")) || !writePng(calm, new java.io.File(d, key + ".deep.png"))) return;
                writeText(mf, m[0] + " " + m[1] + " " + m[2]);
            }
            writeText(new java.io.File(d, "last"), key);
            java.io.File[] sets = d.listFiles((dir, name) -> name.endsWith(".m"));
            if (sets != null && sets.length > KEEP_SETS) {
                final long[] when = new long[sets.length];
                Integer[] order = new Integer[sets.length];
                for (int i = 0; i < sets.length; i++) {
                    when[i] = sets[i].lastModified();
                    order[i] = i;
                }
                java.util.Arrays.sort(order, (a, b) -> Long.compare(when[b], when[a]));
                for (int i = KEEP_SETS; i < order.length; i++) {
                    String k = sets[order[i]].getName().replace(".m", "");
                    if (k.equals(key)) continue;
                    new java.io.File(d, k + ".m").delete();
                    new java.io.File(d, k + ".soft.png").delete();
                    new java.io.File(d, k + ".deep.png").delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean writePng(Bitmap b, java.io.File to) throws java.io.IOException {
        java.io.File part = new java.io.File(to.getPath() + ".tmp");
        boolean ok;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(part)) {
            java.io.BufferedOutputStream buf = new java.io.BufferedOutputStream(out, 16384);
            ok = b.compress(Bitmap.CompressFormat.PNG, 100, buf);
            buf.flush();
        }
        if (ok && part.renameTo(to)) return true;
        part.delete();
        return false;
    }

    private static void writeText(java.io.File to, String s) throws java.io.IOException {
        java.io.File part = new java.io.File(to.getPath() + ".tmp");
        try (java.io.FileWriter out = new java.io.FileWriter(part)) {
            out.write(s + "\n");
        }
        if (!part.renameTo(to)) part.delete();
    }

    /** A Gaussian blur by RenderScript, `passes` times; the old box blur if RenderScript fails. */
    @SuppressWarnings("deprecation")
    private static synchronized Bitmap gauss(android.content.Context c, Bitmap in, float radius, int passes) {
        if (in.getConfig() != Bitmap.Config.ARGB_8888) in = in.copy(Bitmap.Config.ARGB_8888, false);
        try {
            if (rs == null) rs = android.renderscript.RenderScript.create(c);
            Bitmap out = Bitmap.createBitmap(in.getWidth(), in.getHeight(), Bitmap.Config.ARGB_8888);
            android.renderscript.Allocation a = android.renderscript.Allocation.createFromBitmap(rs, in);
            android.renderscript.Allocation b = android.renderscript.Allocation.createTyped(rs, a.getType());
            android.renderscript.ScriptIntrinsicBlur s =
                    android.renderscript.ScriptIntrinsicBlur.create(rs, android.renderscript.Element.U8_4(rs));
            s.setRadius(Math.min(25f, radius));
            for (int p = 0; p < passes; p++) {
                s.setInput(p % 2 == 0 ? a : b);
                s.forEach(p % 2 == 0 ? b : a);
            }
            (passes % 2 == 1 ? b : a).copyTo(out);
            a.destroy();
            b.destroy();
            s.destroy();
            return out;
        } catch (RuntimeException e) {
            return blur(in, Math.max(2, (int) (radius / 3)), 3);
        }
    }

    /** {overall brightness, brightness of where the sheet sits, how busy it is there}, each 0..1. */
    private static float[] measure(Bitmap screen) {
        Bitmap tiny = Bitmap.createScaledBitmap(screen, 8, 5, true);
        double sum = 0;
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 8; x++) {
                int c = tiny.getPixel(x, y);
                sum += (0.2126 * (c >> 16 & 0xff) + 0.7152 * (c >> 8 & 0xff) + 0.0722 * (c & 0xff)) / 255.0;
            }
        }
        float bright = (float) (sum / 40);
        // The right-hand part of the picture, where the sheet sits: how bright it is and how busy (how much its
        // brightness varies). A bright or busy picture gets a deeper blur and more shade under the sheet.
        Bitmap part = Bitmap.createScaledBitmap(screen, 40, 22, true);
        double s1 = 0, s2 = 0;
        int n = 0;
        for (int y = 0; y < 22; y++) {
            for (int x = 24; x < 40; x++) {
                int c = part.getPixel(x, y);
                double l = (0.2126 * (c >> 16 & 0xff) + 0.7152 * (c >> 8 & 0xff) + 0.0722 * (c & 0xff)) / 255.0;
                s1 += l;
                s2 += l * l;
                n++;
            }
        }
        double peak = 0, colour = 0;
        for (int y = 0; y < 22; y++) {
            for (int x = 24; x < 40; x++) {
                int c = part.getPixel(x, y), r = c >> 16 & 0xff, g = c >> 8 & 0xff, bl = c & 0xff;
                peak = Math.max(peak, (0.2126 * r + 0.7152 * g + 0.0722 * bl) / 255.0);
                // Strong colour (a saturated orange, say) fights white text as much as brightness does.
                colour = Math.max(colour, (Math.max(r, Math.max(g, bl)) - Math.min(r, Math.min(g, bl))) / 255.0
                        * Math.max(r, Math.max(g, bl)) / 255.0);
            }
        }
        return new float[]{bright, (float) Math.max(s1 / n, Math.max(0.7 * peak, 0.8 * colour)),
                (float) Math.min(1.0, Math.sqrt(Math.max(0, s2 / n - (s1 / n) * (s1 / n))) / 0.22)};
    }

    private static float sheetBright = 0.3f, sheetBusy = 0.3f;

    /** `passes` box blurs of the given radius, horizontally then vertically each time. Returns a new bitmap. */
    static Bitmap blur(Bitmap src, int radius, int passes) {
        int w = src.getWidth(), h = src.getHeight();
        int[] a = new int[w * h], b = new int[w * h];
        src.getPixels(a, 0, w, 0, 0, w, h);
        for (int p = 0; p < passes; p++) {
            boxPass(a, b, w, h, radius, true);
            boxPass(b, a, w, h, radius, false);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(a, 0, w, 0, 0, w, h);
        return out;
    }

    /** One running-sum box blur along rows (or columns), edges clamped. */
    private static void boxPass(int[] in, int[] out, int w, int h, int r, boolean rows) {
        int lines = rows ? h : w, len = rows ? w : h, win = 2 * r + 1;
        for (int line = 0; line < lines; line++) {
            int sr = 0, sg = 0, sb = 0;
            for (int k = -r; k <= r; k++) {
                int i = Math.max(0, Math.min(len - 1, k));
                int c = in[rows ? line * w + i : i * w + line];
                sr += c >> 16 & 0xff;
                sg += c >> 8 & 0xff;
                sb += c & 0xff;
            }
            for (int i = 0; i < len; i++) {
                out[rows ? line * w + i : i * w + line] = 0xFF000000 | (sr / win) << 16 | (sg / win) << 8 | (sb / win);
                int add = Math.min(len - 1, i + r + 1), sub = Math.max(0, i - r);
                int ca = in[rows ? line * w + add : add * w + line], cs = in[rows ? line * w + sub : sub * w + line];
                sr += (ca >> 16 & 0xff) - (cs >> 16 & 0xff);
                sg += (ca >> 8 & 0xff) - (cs >> 8 & 0xff);
                sb += (ca & 0xff) - (cs & 0xff);
            }
        }
    }

    /**
     * A full-screen surface for reading (the Today page): the wallpaper heavily blurred and darkened, so lines of
     * text sit on something calm. No rim.
     */
    static Drawable page(View host) {
        return new Glass(host, 0f, Glass.PAGE);
    }

    /** A free-floating piece of glass behind `host` (a menu, a label, a hint bar). radius < 0 means a capsule. */
    static Drawable panel(View host, float radiusPx) {
        return new Glass(host, radiusPx, Glass.PANEL);
    }

    /** A pane attached to the right edge of the screen: its two left corners rounded, thick along that edge. */
    static Drawable sheet(View host, float leftRadiusPx) {
        Glass g = new Glass(host, leftRadiusPx, Glass.SHEET);
        g.onSheet = true;
        return g;
    }

    /**
     * A piece of glass resting on glass (a module, a round button, an option row). Focus is shown the way the
     * dock tray shows it: the glass stays clear, a pool of `glow`-coloured light gathers inside it, and its whole
     * rim lights up. It is never filled white. radius < 0 means a capsule.
     */
    static Drawable glass(View host, float radiusPx, boolean focused, int glow) {
        return glass(host, radiusPx, focused, glow, false);
    }

    /**
     * The same, for a control that can be switched on: while on (and not focused) a fainter pool of its colour
     * rests in the glass, so its state reads at a glance without a badge.
     */
    static Drawable glass(View host, float radiusPx, boolean focused, int glow, boolean on) {
        // Selected: white with dark words, the same everywhere (Apple TV's convention, the owner's choice).
        if (focused) return Ui.select(host, radiusPx < 0 ? 2000f : radiusPx);
        Glass g = new Glass(host, radiusPx, Glass.TILE);
        g.glow = glow;
        g.on = on;
        g.onSheet = true;
        return g;
    }

    /** While the wallpaper picker is open the sheet drops its tint, so the photo being previewed shows through. */
    static void setSheetClear(boolean clear) {
        sheetClear = clear;
    }

    private static boolean sheetClear;
    /** How much of the usual shade the sheet keeps while the wallpaper picker is showing a photo through it. */
    private static final float CLEAR = 0.7f;

    /** Redraws `v` and everything in it: glass shows what is behind it, so it must repaint whenever it moves. */
    static void refresh(View v) {
        v.invalidate();
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) refresh(g.getChildAt(i));
        }
    }

    private static final Rect visible = new Rect();

    /** As refresh, but only the pieces that are glass: plain text and plain cards are left alone. For scrolling. */
    static void refreshGlass(View v) {
        if (!v.getGlobalVisibleRect(visible)) return;          // scrolled out of the list: nothing to repaint
        if (v.getBackground() instanceof Glass) v.invalidate();
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) refreshGlass(g.getChildAt(i));
        }
    }

    private static final class Glass extends Drawable {
        static final int PANEL = 0, SHEET = 1, TILE = 2, PAGE = 4;

        private final View host;
        private final float radius, d;
        private final int kind;
        int glow = 0xFFFFFFFF;
        boolean on;
        /** True for the sheet itself and for glass resting on it. */
        boolean onSheet;
        private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] at = new int[2];
        private final Path shape = new Path(), band = new Path();
        // Gradients depend only on the piece's size, so they are made once per size, not once per frame.
        private Shader sPool, sBody, sEdge, sRim;
        private Path rimLine;

        @Override
        protected void onBoundsChange(Rect bounds) {
            sPool = sBody = sEdge = sRim = null;
            rimLine = null;
            sTop = sInner = null;
            sheetShape = null;
            shapeReady = false;
        }

        // The old glass's outline and edge band: made once per size (see draw), never per frame.
        private boolean shapeReady;
        private final RectF faceBox = new RectF(), bandBox = new RectF();
        private final float screenW, screenH;

        // ---- the newer sticks' glass (see Frost.modern) ----
        private final Paint pane = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final android.graphics.Matrix where = new android.graphics.Matrix(), was = new android.graphics.Matrix();
        private final RectF box = new RectF(), inset = new RectF();
        private android.graphics.BitmapShader picture;
        private Bitmap pictureOf;
        /** The shade folded into the picture's colour filter, so the pane is one draw; -1 until the first. */
        private int filterDim = -1;
        private Shader sTop, sInner;
        private Path sheetShape;
        private boolean drewModern;

        /**
         * The slight saturation lift and the neutral shade in one colour matrix: out = in * (1 - a) + a * TINT.
         * Made only when the shade changes (a new wallpaper), never per frame.
         */
        private void filter(int dim) {
            if (dim == filterDim) return;
            filterDim = dim;
            float a = dim / 255f, k = 1 - a;
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(SATURATION);
            cm.postConcat(new ColorMatrix(new float[]{
                    k, 0, 0, 0, a * (TINT >> 16 & 0xff),
                    0, k, 0, 0, a * (TINT >> 8 & 0xff),
                    0, 0, k, 0, a * (TINT & 0xff),
                    0, 0, 0, 1, 0}));
            pane.setColorFilter(new ColorMatrixColorFilter(cm));
        }

        /** The piece's outline: a rounded rectangle, or for the sheet one rounded on its left only (made once per size). */
        private void fill(Canvas c, RectF r, float rad, Paint p) {
            if (kind == SHEET) {
                if (sheetShape == null) {
                    sheetShape = new Path();
                    sheetShape.addRoundRect(r, new float[]{rad, rad, 0, 0, 0, 0, rad, rad}, Path.Direction.CW);
                }
                c.drawPath(sheetShape, p);
            } else {
                c.drawRoundRect(r, rad, rad, p);
            }
        }

        private void drawModern(Canvas c) {
            Rect b = getBounds();
            box.set(b);
            float rad = corner(box);
            boolean calm = kind == PAGE || (kind != PANEL && !sheetClear && onSheet);
            Bitmap bg = calm && deep != null ? deep : backdrop;
            if (bg != pictureOf) {
                pictureOf = bg;
                picture = new android.graphics.BitmapShader(bg, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                was.reset();
                pane.setShader(picture);
            }
            host.getLocationOnScreen(at);
            if (kind == PAGE) at[0] = at[1] = 0;
            float zoom = kind == PAGE ? 1f : kind == SHEET ? 1.03f : 1.08f;   // a little magnified, as a lens
            where.setScale(screenW / bg.getWidth(), screenH / bg.getHeight());
            where.postTranslate(b.left - at[0], b.top - at[1]);
            where.postScale(zoom, zoom, b.exactCenterX(), b.exactCenterY());
            if (!where.equals(was)) {
                was.set(where);
                picture.setLocalMatrix(where);
            }

            if (kind == PAGE) {
                filter((int) (0x80 + Math.min(1f, brightness * 1.5f) * 0x40));
                c.drawRect(box, pane);
                return;
            }
            // The neutral dark shade (see shade): the same on any wallpaper, a little deeper over a bright one.
            filter(shade(kind, onSheet));
            fill(c, box, rad, pane);                      // the frosted picture: one smooth rounded draw

            // The glass body: an even, faint veil (a little lighter on a tile, as tvOS's are), a touch of shade at the foot.
            if (sBody == null) sBody = body(box);
            paint.setShader(sBody);
            fill(c, box, rad, paint);
            if (kind == TILE && on) {
                if (sPool == null) sPool = pool(box, 0.15f, 0.8f, 0x66, 0x1F);
                paint.setShader(sPool);
                fill(c, box, rad, paint);
            }
            if (kind == SHEET) {
                if (sEdge == null) sEdge = new LinearGradient(box.left, 0, box.left + 22 * d, 0, EDGE, 0x00FFFFFF, Shader.TileMode.CLAMP);
                paint.setShader(sEdge);
                fill(c, box, rad, paint);
            }

            float half = rim.getStrokeWidth() / 2f;
            if (kind == SHEET) {
                drawSheetRim(c, b, rad, half);
                return;
            }
            inset.set(box);
            inset.inset(half, half);
            float er = Math.max(0, rad - half);
            // The rim: one even hairline at low alpha, a little brighter where light would catch it ...
            if (sRim == null) sRim = rimSweep(inset);
            rim.setShader(sRim);
            c.drawRoundRect(inset, er, er, rim);
            // ... and a subtle highlight just inside the top edge (concentric: its corner is the rim's less the inset).
            float in2 = 1.0f * d;
            inset.inset(in2, in2);
            if (sInner == null) sInner = new LinearGradient(0, box.top, 0, box.top + Math.min(box.height() * 0.35f, 24 * d),
                    INNER, 0x00FFFFFF, Shader.TileMode.CLAMP);
            rim.setShader(sInner);
            float ir = Math.max(0, er - in2);
            c.drawRoundRect(inset, ir, ir, rim);
        }

        // ---- the look shared by both kinds of glass: Apple's dark frosted glass ----
        // The picture behind is blurred, its colour lifted only slightly (Apple's materials stay near 1.1-1.2, a
        // stronger lift is what turned panels into a vivid blob of the wallpaper's colour), then covered by a
        // neutral black at about 35-45 %, so the glass reads as dark frosted glass on any wallpaper. On it lie an
        // even faint veil, a hairline rim at low alpha, and a soft highlight under the top edge.
        static final float SATURATION = 1.15f;
        /** The shade's colour: black with the faintest cool cast, so it never reads as tinted. */
        static final int TINT = 0x050507;
        private static final int RIM_LO = 0x1AFFFFFF, RIM_HI = 0x3DFFFFFF, INNER = 0x1FFFFFFF, EDGE = 0x14FFFFFF;

        /**
         * How much black covers the picture, 0..255. About 35 % over a dark picture up to 45 % over a bright or busy
         * one (the sheet, which carries the most text, a little more at most); a tile resting on the sheet keeps a
         * little less, so it sits lighter than the sheet, as tvOS's tiles do. Lite mode's flat glass is not drawn here.
         */
        static int shade(int kind, boolean onSheet) {
            float lift = Math.min(1f, brightness * 1.4f);
            int dim;
            if (kind == SHEET) {
                dim = (int) Math.min(0x80, 0x5A + sheetBright * 0x1C + sheetBusy * 0x0C);
                if (sheetClear) dim = (int) (dim * CLEAR);
            } else if (kind == TILE && onSheet) {
                dim = (int) (Math.min(0x6E, 0x48 + sheetBright * 0x1C + sheetBusy * 0x0A) * (sheetClear ? CLEAR : 1f));
            } else {
                dim = (int) (0x5A + lift * 0x1A);
            }
            return dim;
        }

        /** The faint veil over the frosted picture (made once per size). */
        private Shader body(RectF r) {
            return new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{kind == TILE ? 0x1CFFFFFF : 0x0FFFFFFF, kind == TILE ? 0x12FFFFFF : 0x06FFFFFF, 0x14000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }

        /** The rim's light: even and low, a little brighter at the upper left and lower right (made once per size). */
        private static Shader rimSweep(RectF e) {
            // Sweep angles run clockwise from 3 o'clock: 0.125 is lower right, 0.625 is upper left.
            int lo = RIM_LO, mid = 0x26FFFFFF, hi = RIM_HI;
            return new SweepGradient(e.centerX(), e.centerY(),
                    new int[]{lo, mid, lo, lo, hi, lo, lo}, new float[]{0f, 0.125f, 0.27f, 0.48f, 0.625f, 0.78f, 1f});
        }

        /** The sheet's hairline down its free edge: a little brighter at the top and the foot. */
        private static Shader sheetRim(Rect b) {
            return new LinearGradient(0, b.top, 0, b.bottom,
                    new int[]{0x4DFFFFFF, 0x1AFFFFFF, 0x1AFFFFFF, 0x33FFFFFF}, new float[]{0f, 0.25f, 0.8f, 1f},
                    Shader.TileMode.CLAMP);
        }

        /** The sheet's rim: a hairline down its free (left) edge, bright at the top and foot. */
        private void drawSheetRim(Canvas c, Rect b, float rad, float half) {
            if (rimLine == null) {
                Path line = rimLine = new Path();
                line.moveTo(b.left + rad, b.top + half);
                line.arcTo(new RectF(b.left + half, b.top + half, b.left + 2 * rad, b.top + 2 * rad), 270, -90);
                line.lineTo(b.left + half, b.bottom - rad);
                line.arcTo(new RectF(b.left + half, b.bottom - 2 * rad, b.left + 2 * rad, b.bottom - half), 180, -90);
                sRim = sheetRim(b);
            }
            rim.setShader(sRim);
            c.drawPath(rimLine, rim);
        }

        /** Coloured light pooled low inside a piece. On a wide piece it is a low ellipse, not a full-width fill. */
        private Shader pool(RectF r, float lift, float reach, int a0, int a1) {
            int g = glow & 0x00FFFFFF;
            float w = r.width(), h = r.height(), cy = r.bottom - h * lift;
            boolean wide = w > 2.2f * h;
            float rad = wide ? h * 1.05f : Math.max(w, h) * reach;
            if (wide) a0 = a0 * 3 / 4;
            android.graphics.RadialGradient rg = new android.graphics.RadialGradient(r.centerX(), cy, rad,
                    new int[]{a0 << 24 | g, a1 << 24 | g, g}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            if (wide) {
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setScale(w * 0.56f / rad, 1f, r.centerX(), cy);
                rg.setLocalMatrix(m);
            }
            return rg;
        }

        Glass(View host, float radius, int kind) {
            this.host = host;
            this.radius = radius;
            this.kind = kind;
            warm(host.getContext());                          // the last wallpaper's blur, read once before the first frame
            android.util.DisplayMetrics dm = host.getResources().getDisplayMetrics();
            this.d = dm.density;
            this.screenW = dm.widthPixels;
            this.screenH = dm.heightPixels;
            ColorMatrix vivid = new ColorMatrix();
            vivid.setSaturation(SATURATION);                  // only a slight lift: see SATURATION
            image.setColorFilter(new ColorMatrixColorFilter(vivid));
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(1.0f * d);
        }

        private float corner(RectF r) {
            return radius < 0 ? r.height() / 2f : radius;
        }

        private void outline(Path p, RectF r, float rad) {
            p.reset();
            if (kind == SHEET) p.addRoundRect(r, new float[]{rad, rad, 0, 0, 0, 0, rad, rad}, Path.Direction.CW);
            else p.addRoundRect(r, rad, rad, Path.Direction.CW);
        }

        /** Draws the wallpaper that lies behind this piece, magnified by `zoom` about the piece's centre. */
        private void lens(Canvas c, Rect b, float zoom) {
            // A reading page always sits on the deep blur; the sheet (and what rests on it) switches to it when the
            // picture behind is busy, unless the wallpaper picker has asked for a clear view.
            boolean calm = kind == PAGE || (kind != PANEL && !sheetClear && onSheet);
            Bitmap bg = calm && deep != null ? deep : backdrop;
            if (bg == null) {
                c.drawColor(0xFF202024);
                return;
            }
            host.getLocationOnScreen(at);
            // A full-screen page always shows the whole picture, wherever it is in its slide. That lets the
            // page be drawn once and moved as a single layer.
            if (kind == PAGE) at[0] = at[1] = 0;
            float sw = screenW, sh = screenH;
            c.save();
            c.scale(zoom, zoom, b.exactCenterX(), b.exactCenterY());
            c.translate(b.left - at[0], b.top - at[1]);
            c.scale(sw / bg.getWidth(), sh / bg.getHeight());
            c.drawBitmap(bg, 0, 0, image);
            c.restore();
        }

        @Override
        public void draw(Canvas c) {
            boolean m = modern() && backdrop != null;
            if (m != drewModern) {               // the two kinds of glass keep different gradients
                drewModern = m;
                onBoundsChange(getBounds());
            }
            if (m) {
                paint.setColor(0xFFFFFFFF);
                drawModern(c);
                return;
            }
            Rect b = getBounds();
            RectF r = faceBox;
            r.set(b);
            float rad = corner(r);
            if (!shapeReady) {                    // the outline and the edge band depend only on the size
                shapeReady = true;
                outline(shape, r, rad);
                if (kind != PAGE) {
                    float bw = (kind == SHEET ? 11f : 7f) * d;
                    RectF inner = bandBox;
                    inner.set(r);
                    if (kind == SHEET) inner.left += bw;
                    else inner.inset(bw, bw);
                    band.reset();
                    band.addRoundRect(inner, Math.max(0, rad - bw), Math.max(0, rad - bw), Path.Direction.CW);
                    band.op(shape, band, Path.Op.DIFFERENCE);
                }
            }

            if (kind == PAGE) {
                lens(c, b, 1.0f);
                paint.setShader(null);
                paint.setColor((int) (0x80 + Math.min(1f, brightness * 1.5f) * 0x40) << 24 | 0x0A0A0E);
                c.drawRect(r, paint);
                return;
            }
            c.save();
            c.clipPath(shape);
            // The body: the picture behind, slightly magnified.
            lens(c, b, kind == SHEET ? 1.03f : 1.10f);
            // The edge band: the same picture magnified a little more, so shapes bend gently under the rim.
            c.save();
            c.clipPath(band);
            lens(c, b, kind == SHEET ? 1.08f : 1.18f);
            c.restore();
            // The same neutral dark shade as the newer sticks' glass (see shade).
            int dim = shade(kind, onSheet);
            if (dim > 0) {
                paint.setShader(null);
                paint.setColor(dim << 24 | TINT);
                c.drawRect(r, paint);
            }
            // The glass itself: an even faint veil, a touch of shade at the foot.
            if (sBody == null) sBody = body(r);
            paint.setShader(sBody);
            c.drawRect(r, paint);
            if (kind == TILE && on) {
                if (sPool == null) sPool = pool(r, 0.15f, 0.8f, 0x66, 0x1F);
                paint.setShader(sPool);
                c.drawRect(r, paint);
            }
            if (kind == SHEET) {
                // Thickness along the free edge: a soft glow fading inward.
                if (sEdge == null) sEdge = new LinearGradient(r.left, 0, r.left + 22 * d, 0, EDGE, 0x00FFFFFF, Shader.TileMode.CLAMP);
                paint.setShader(sEdge);
                c.drawRect(r.left, r.top, r.left + 22 * d, r.bottom, paint);
            }
            c.restore();

            // The rim: a hairline at low alpha, a little brighter where light would catch it.
            float half = rim.getStrokeWidth() / 2f;
            if (kind == SHEET) {
                if (rimLine == null) {
                    Path line = rimLine = new Path();
                    line.moveTo(b.left + rad, b.top + half);
                    line.arcTo(new RectF(b.left + half, b.top + half, b.left + 2 * rad, b.top + 2 * rad), 270, -90);
                    line.lineTo(b.left + half, b.bottom - rad);
                    line.arcTo(new RectF(b.left + half, b.bottom - 2 * rad, b.left + 2 * rad, b.bottom - half), 180, -90);
                    sRim = sheetRim(b);
                }
                rim.setShader(sRim);
                c.drawPath(rimLine, rim);
                return;
            }
            RectF e = bandBox;
            e.set(r);
            e.inset(half, half);
            float er = Math.max(0, rad - half);
            if (sRim == null) sRim = rimSweep(e);
            rim.setShader(sRim);
            c.drawRoundRect(e, er, er, rim);
            // The subtle highlight just inside the top edge, concentric with the rim.
            float in2 = 1.0f * d;
            e.inset(in2, in2);
            if (sInner == null) sInner = new LinearGradient(0, r.top, 0, r.top + Math.min(r.height() * 0.35f, 24 * d),
                    INNER, 0x00FFFFFF, Shader.TileMode.CLAMP);
            rim.setShader(sInner);
            float ir = Math.max(0, er - in2);
            c.drawRoundRect(e, ir, ir, rim);
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            float rad = radius < 0 ? b.height() / 2f : radius;
            outline.setRoundRect(b, rad);
            outline.setAlpha(0f);          // no cast shadow: a shadow would show through clear glass as a smudge
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
