import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import javax.imageio.ImageIO;

/** "Day and night": one lake-and-mountains scene in four lights. Original procedural art. java Scene.java outDir */
public class Scene {
    static final int W = 1920, H = 1080, HZ = 707;
    static float[] R = new float[W * H], G = new float[W * H], B = new float[W * H];

    static class P {
        int top, mid, hor; double midAt;
        int sun; double sx, sy, sr, glow, halo; int haloCol; boolean moon; double lightDir, lightAmt;
        int cLit, cDark; double cover, cAmt;
        int[] layer; double[] haze;
        int snow, snowShade; int mist; double mistAmt, mistH;
        int water; double stars, lights, bright;
    }

    static P dawn() {
        P p = new P();
        p.top = 0x1F2A55; p.mid = 0x9A6E9E; p.hor = 0xFFC9A0; p.midAt = 0.55;
        p.sun = 0xFFEAC0; p.sx = 0.285 * W; p.sy = HZ - 300; p.sr = 40; p.glow = 0.9; p.halo = 0.6; p.haloCol = 0xFFB07A;
        p.lightDir = -1; p.lightAmt = 0.55;
        p.cLit = 0xFFC8AC; p.cDark = 0x7C5E8A; p.cover = 0.55; p.cAmt = 0.85;
        p.layer = new int[]{0x6C5C88, 0x5A4C78, 0x3A3256, 0x1C1828}; p.haze = new double[]{0.26, 0.24, 0.16, 0};
        p.snow = 0xFFE6E0; p.snowShade = 0x9C8BB2; p.mist = 0xFFD8C4; p.mistAmt = 0.8; p.mistH = 75;
        p.water = 0x3A3552; p.stars = 0.18; p.lights = 0.25; p.bright = 1.0;
        return p;
    }

    static P day() {
        P p = new P();
        p.top = 0x1F62BE; p.mid = 0x5EA2E4; p.hor = 0xD6EAF6; p.midAt = 0.55;
        p.sun = 0xFFFDF4; p.sx = 0.80 * W; p.sy = 0.12 * H; p.sr = 44; p.glow = 1.0; p.halo = 0.4; p.haloCol = 0xFFF4D6;
        p.lightDir = 1; p.lightAmt = 0.45;
        p.cLit = 0xFFFFFF; p.cDark = 0xA4BAD4; p.cover = 0.56; p.cAmt = 0.92;
        p.layer = new int[]{0x7393B4, 0x4F7388, 0x2D5244, 0x15261E}; p.haze = new double[]{0.32, 0.22, 0.1, 0};
        p.snow = 0xFAFDFF; p.snowShade = 0xA6BAD6; p.mist = 0xE6F0F8; p.mistAmt = 0.35; p.mistH = 55;
        p.water = 0x295B80; p.stars = 0; p.lights = 0; p.bright = 1.0;
        return p;
    }

    static P dusk() {
        P p = new P();
        p.top = 0x1A1A48; p.mid = 0x823C70; p.hor = 0xFF9456; p.midAt = 0.5;
        p.sun = 0xFFD490; p.sx = 0.665 * W; p.sy = HZ - 150; p.sr = 52; p.glow = 1.0; p.halo = 0.75; p.haloCol = 0xFF7A3C;
        p.lightDir = 1; p.lightAmt = 0.6;
        p.cLit = 0xFFA474; p.cDark = 0x4E2A58; p.cover = 0.52; p.cAmt = 0.9;
        p.layer = new int[]{0x6E3C66, 0x4E2B54, 0x2C1A3A, 0x120A18}; p.haze = new double[]{0.32, 0.24, 0.12, 0};
        p.snow = 0xFFC6A4; p.snowShade = 0x7A5A88; p.mist = 0xFFA080; p.mistAmt = 0.45; p.mistH = 60;
        p.water = 0x2A1F3C; p.stars = 0.25; p.lights = 0.6; p.bright = 1.0;
        return p;
    }

    static P night() {
        P p = new P();
        p.top = 0x03050E; p.mid = 0x0B1532; p.hor = 0x1E3156; p.midAt = 0.6;
        p.sun = 0xF4F1E4; p.sx = 0.76 * W; p.sy = 0.17 * H; p.sr = 32; p.glow = 0.55; p.halo = 0.3; p.haloCol = 0x6F8CC8; p.moon = true;
        p.lightDir = 1; p.lightAmt = 0.35;
        p.cLit = 0x5A6A92; p.cDark = 0x111A32; p.cover = 0.63; p.cAmt = 0.55;
        p.layer = new int[]{0x1E2A46, 0x161F38, 0x0D1327, 0x05070F}; p.haze = new double[]{0.25, 0.2, 0.1, 0};
        p.snow = 0xB8C6E8; p.snowShade = 0x3A4868; p.mist = 0x2C4068; p.mistAmt = 0.3; p.mistH = 60;
        p.water = 0x0A1124; p.stars = 1.0; p.lights = 1.0; p.bright = 1.0;
        return p;
    }

    // ---------- noise ----------
    static double hash(int x, int y, int s) {
        long h = x * 374761393L + y * 668265263L + s * 2147483647L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0xFFFFFF;
    }

    static double vnoise(double x, double y, int s) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double fx = x - xi, fy = y - yi;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        double a = hash(xi, yi, s), b = hash(xi + 1, yi, s), c = hash(xi, yi + 1, s), d = hash(xi + 1, yi + 1, s);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
    }

    static double fbm(double x, double y, int s, int oct) {
        double sum = 0, amp = 0.5, f = 1, norm = 0;
        for (int i = 0; i < oct; i++) {
            sum += amp * vnoise(x * f, y * f, s + i * 17);
            norm += amp; amp *= 0.5; f *= 2.03;
        }
        return sum / norm;
    }

    static double[] mpd(long seed, double rough) {
        int n = 2049;
        double[] a = new double[n];
        Random r = new Random(seed);
        a[0] = r.nextDouble(); a[n - 1] = r.nextDouble();
        double amp = 0.5;
        for (int step = n - 1; step > 1; step /= 2) {
            for (int i = step / 2; i < n; i += step) a[i] = (a[i - step / 2] + a[i + step / 2]) / 2 + (r.nextDouble() * 2 - 1) * amp;
            amp *= rough;
        }
        double mn = 1e9, mx = -1e9;
        for (double v : a) { mn = Math.min(mn, v); mx = Math.max(mx, v); }
        double[] out = new double[W + 8];
        for (int x = 0; x < out.length; x++) {
            double t = x * (n - 1.0) / (W + 7);
            int i = Math.min(n - 2, (int) t);
            double f = t - i;
            out[x] = ((a[i] * (1 - f) + a[i + 1] * f) - mn) / (mx - mn);
        }
        return out;
    }

    static double g(double x, double c, double w) { double d = (x - c) / w; return Math.exp(-0.5 * d * d); }
    static double clamp(double v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static double smooth(double a, double b, double v) { double t = clamp((v - a) / (b - a)); return t * t * (3 - 2 * t); }
    static double cr(int c) { return (c >> 16 & 255) / 255.0; }
    static double cg(int c) { return (c >> 8 & 255) / 255.0; }
    static double cb(int c) { return (c & 255) / 255.0; }
    static int mix(int a, int b, double t) {
        int r = (int) Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int gg = (int) Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int bb = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | gg << 8 | bb;
    }

    static void over(int i, double r, double gg, double b, double a) {
        R[i] += (float) ((r - R[i]) * a); G[i] += (float) ((gg - G[i]) * a); B[i] += (float) ((b - B[i]) * a);
    }

    static void add(int i, double r, double gg, double b, double k) {
        R[i] += (float) (r * k); G[i] += (float) (gg * k); B[i] += (float) (b * k);
    }

    // The ridges, the same for every light.
    static double[] L1, L2, L3, L4;

    static void ridges() {
        double[] m1 = mpd(11, 0.56), m2 = mpd(23, 0.55), m3 = mpd(37, 0.6), m4 = mpd(41, 0.5);
        L1 = new double[W]; L2 = new double[W]; L3 = new double[W]; L4 = new double[W];
        for (int x = 0; x < W; x++) {
            double env = Math.max(peak(x, 0.40 * W, 0.15 * W), Math.max(0.62 * peak(x, 0.86 * W, 0.11 * W), 0.5 * peak(x, 0.05 * W, 0.09 * W)));
            double crag = ridged(x / 70.0, 7) * 34 + ridged(x / 23.0, 8) * 12 + ridged(x / 7.0, 9) * 4;
            L1[x] = HZ - (60 + 330 * env + 55 * m1[x] + crag * (0.4 + env));
            double env2 = Math.max(0.6 * peak(x, 0.27 * W, 0.12 * W), 0.5 * peak(x, 0.96 * W, 0.12 * W));
            L2[x] = HZ - (40 + 60 * m2[x] + 90 * env2 + ridged(x / 40.0, 12) * 18 + ridged(x / 11.0, 13) * 5);
            // Forested hills: low, with a fine canopy texture.
            L3[x] = HZ - (18 + 48 * m3[x] + 7 * Math.abs(fbm(x / 9.0, 0.5, 5, 2) - 0.5) * 2);
            double left = smooth(0.30 * W, 0.0, x), right = smooth(0.76 * W, 1.0 * W, x);
            double bank = 150 * Math.pow(left, 1.4) + 120 * Math.pow(right, 1.4);
            L4[x] = bank < 2 ? HZ + 40 : HZ + 4 - bank - 10 * m4[x];
        }
        spines1 = spines(L1, 110);
        spines2 = spines(L2, 70);
    }

    /** A mountain's profile: straight-ish flanks, a rounded top. */
    static double peak(double x, double c, double w) {
        double cone = Math.max(0, 1 - Math.abs(x - c) / (2 * w));
        return 0.65 * Math.pow(cone, 1.2) + 0.35 * g(x, c, w * 0.8);
    }

    /** Sharp-crested noise, 0..1, for crags along a ridge. */
    static double ridged(double x, int s) {
        double v = 1 - Math.abs(vnoise(x, 0.5, s) * 2 - 1);
        return v * v;
    }

    static double[][] spines1, spines2;

    /** Local tops of a ridge: {x, y, slant, reach}. Each throws a spine down its face; light falls on one side. */
    static double[][] spines(double[] L, double minH) {
        double[] s = new double[W];
        for (int x = 0; x < W; x++) {
            double sum = 0; int n = 0;
            for (int k = -10; k <= 10; k++) { int j = x + k; if (j >= 0 && j < W) { sum += L[j]; n++; } }
            s[x] = sum / n;
        }
        java.util.List<double[]> out = new java.util.ArrayList<>();
        Random r = new Random(77);
        for (int x = 30; x < W - 30; x++) {
            if (HZ - s[x] < minH) continue;
            boolean top = true;
            for (int k = -30; k <= 30 && top; k++) if (k != 0 && s[x + k] < s[x]) top = false;
            if (!top) continue;
            double hgt = HZ - s[x];
            out.add(new double[]{x, L[x], (r.nextDouble() - 0.5) * 0.5, hgt * (0.6 + r.nextDouble() * 0.5)});
        }
        return out.toArray(new double[0][]);
    }

    /** -1..1: which side of the nearest spine this point lies on, faded with distance down the spine. */
    static double facet(double[][] sp, int x, int y, double lightDir) {
        double sum = 0, wsum = 0;
        for (double[] s : sp) {
            double d = y - s[1];
            if (d < 0 || d > s[3]) continue;
            double sx = s[0] + d * s[2] + 18 * (vnoise(d / 35.0, s[0], 3) - 0.5) * Math.min(1, d / 40);
            double dx = x - sx;
            double fade = 1 - Math.pow(d / s[3], 2);
            double k = Math.exp(-Math.abs(dx) / 45.0) * fade;
            sum += Math.tanh(dx / 2.5) * k;
            wsum += k;
        }
        return wsum <= 0 ? 0 : sum / Math.max(wsum, 0.35) * lightDir;
    }

    static void render(P p, File out) throws Exception {
        java.util.Arrays.fill(R, 0); java.util.Arrays.fill(G, 0); java.util.Arrays.fill(B, 0);
        // ---- sky ----
        for (int y = 0; y < HZ; y++) {
            double t = y / (double) HZ;
            int c = t < p.midAt ? mix(p.top, p.mid, smooth(0, 1, t / p.midAt)) : mix(p.mid, p.hor, Math.pow((t - p.midAt) / (1 - p.midAt), 0.85));
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                R[i] = (float) cr(c); G[i] = (float) cg(c); B[i] = (float) cb(c);
            }
        }
        // ---- stars ----
        if (p.stars > 0) {
            Random r = new Random(99);
            for (int k = 0; k < 1400; k++) {
                double x = r.nextDouble() * W, y = r.nextDouble() * HZ * 0.9;
                double b = Math.pow(r.nextDouble(), 3.2) * p.stars * (1 - y / HZ) * 1.2;
                double size = 0.6 + Math.pow(r.nextDouble(), 6) * 1.4;
                double tint = r.nextDouble();
                for (int dy = -3; dy <= 3; dy++) for (int dx = -3; dx <= 3; dx++) {
                    int xx = (int) x + dx, yy = (int) y + dy;
                    if (xx < 0 || xx >= W || yy < 0 || yy >= HZ) continue;
                    double d2 = (xx + 0.5 - x) * (xx + 0.5 - x) + (yy + 0.5 - y) * (yy + 0.5 - y);
                    double v = b * Math.exp(-d2 / (size * size));
                    add(yy * W + xx, 0.9 + 0.1 * tint, 0.92, 1.0 - 0.1 * tint, v);
                }
            }
            // A faint band of the Milky Way at night.
            if (p.moon) for (int y = 0; y < HZ; y++) for (int x = 0; x < W; x++) {
                double u = (x - 0.15 * W) * 0.42 + (y - 0.1 * H) * 0.9;
                double band = Math.exp(-u * u / (2 * 110 * 110)) * (1 - y / (double) HZ);
                if (band < 0.01) continue;
                double n = fbm(x / 60.0, y / 60.0, 71, 4);
                add(y * W + x, 0.55, 0.6, 0.8, band * 0.06 * smooth(0.35, 0.8, n));
            }
        }
        // ---- glow and disc ----
        for (int y = 0; y < HZ; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            double d = Math.hypot(x - p.sx, (y - p.sy) * 1.15);
            double halo = p.halo * Math.exp(-d / 420.0) * 0.55 + p.halo * Math.exp(-d / 1100.0) * 0.18;
            double glow = p.glow * Math.exp(-Math.max(0, d - p.sr) / 70.0) * 0.6;
            add(i, cr(p.haloCol), cg(p.haloCol), cb(p.haloCol), halo);
        }
        clouds(p);
        for (int y = 0; y < HZ; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            double d = Math.hypot(x - p.sx, (y - p.sy) * 1.15);
            double glow = p.glow * Math.exp(-Math.max(0, d - p.sr) / 70.0) * 0.6;
            add(i, cr(p.sun), cg(p.sun), cb(p.sun), glow * (p.moon ? 0.35 : 1));
            double cov = clamp(p.sr + 0.8 - Math.hypot(x - p.sx, y - p.sy));
            if (cov > 0) {
                double sh = p.moon ? 1 : 1.6;
                if (p.moon) sh = 0.86 + 0.14 * smooth(0.3, 0.7, fbm(x / 9.0, y / 9.0, 3, 4)) - 0.12 * smooth(0, 1, (x - p.sx + p.sr) / (2 * p.sr)) * 0;
                over(i, cr(p.sun) * sh, cg(p.sun) * sh, cb(p.sun) * sh, cov);
            }
        }
        mountains(p, out);
    }

    static void clouds(P p) {
        for (int y = 0; y < HZ; y++) {
            double band = smooth(0.02 * H, 0.14 * H, y) * (1 - smooth(0.36 * H, 0.58 * H, y));
            if (band <= 0) continue;
            for (int x = 0; x < W; x++) {
                double wx = x / 520.0, wy = y / 95.0;
                double warp = fbm(wx * 0.7, wy * 0.7, 9, 3);
                double f = fbm(wx + warp * 1.3, wy + warp * 0.6, 13, 6);
                double dens = smooth(p.cover, p.cover + 0.2, f) * band;
                if (dens <= 0.001) continue;
                double f2 = fbm(wx + warp * 1.3, (y + 14) / 95.0 + warp * 0.6, 13, 6);
                double lit = clamp(0.55 + (f - f2) * 7 + (1 - dens) * 0.4);
                int c = mix(p.cDark, p.cLit, lit);
                double d = Math.hypot(x - p.sx, y - p.sy);
                double rimLight = Math.exp(-d / 260.0) * (p.moon ? 0.4 : 0.9);
                int i = y * W + x;
                over(i, cr(c), cg(c), cb(c), dens * p.cAmt);
                add(i, cr(p.sun), cg(p.sun), cb(p.sun), rimLight * dens * (1 - dens) * 1.6);
            }
        }
    }

    static void mountains(P p, File out) throws Exception {
        double[][] Ls = {L1, L2, L3};
        for (int l = 0; l < 3; l++) {
            double[] L = Ls[l];
            int base = mix(p.layer[l], p.hor, p.haze[l]);
            for (int x = 0; x < W; x++) {
                for (int y = Math.max(0, (int) Math.floor(L[x])); y < HZ; y++) {
                    double cov = clamp(y + 1 - L[x]);
                    double depth = y - L[x];
                    double face = l == 0 ? facet(spines1, x, y, p.lightDir) : l == 1 ? 0.5 * facet(spines2, x, y, p.lightDir) : 0;
                    double tex = l == 2 ? (fbm(x / 4.0, y / 4.0, 33, 2) - 0.5) * 0.12
                            : (fbm((x + y * 0.6) / 16.0, y / 22.0, 31, 4) - 0.5) * 0.16;
                    double lightK = p.lightAmt * face;
                    double k = 1 + (lightK > 0 ? lightK * 0.6 : lightK * 0.45) + tex;
                    // Hazier toward the foot of each range.
                    double foot = smooth(0, 1, (y - L[x]) / Math.max(30, HZ - L[x])) * (l == 2 ? 0.1 : 0.25);
                    int bc = mix(base, p.hor, foot);
                    double rr = cr(bc) * k, gg = cg(bc) * k, bb = cb(bc) * k;
                    // Light falling on the faces that look at the sun takes its colour.
                    if (lightK > 0) { rr += cr(p.haloCol) * lightK * 0.22; gg += cg(p.haloCol) * lightK * 0.22; bb += cb(p.haloCol) * lightK * 0.22; }
                    if (l == 0) {
                        double snowLine = HZ - 335 + 50 * (fbm(x / 50.0, 0.3, 51, 4) - 0.5) * 2;
                        double fingers = fbm((x + y * 0.35) / 9.0, y / 40.0, 53, 4) - 0.5 + (snowLine - y) / 160.0;
                        double sn = smooth(-0.05, 0.08, fingers) * smooth(0, 6, depth + 6);
                        if (sn > 0) {
                            int sc = mix(p.snowShade, p.snow, clamp(0.45 + face * 0.6 + tex));
                            sc = mix(sc, p.hor, p.haze[0] * 0.5);
                            rr += (cr(sc) - rr) * sn; gg += (cg(sc) - gg) * sn; bb += (cb(sc) - bb) * sn;
                        }
                    }
                    over(y * W + x, rr, gg, bb, cov);
                }
            }
            // Haze in the valleys after each far range: the next range stands clear of it.
            if (l < 2) for (int y = 0; y < HZ; y++) {
                double m = p.mistAmt * 0.45 * Math.exp(-(HZ - y) / (p.mistH * (l == 0 ? 1.6 : 1.0)));
                if (m < 0.005) continue;
                for (int x = 0; x < W; x++) over(y * W + x, cr(p.mist), cg(p.mist), cb(p.mist), m);
            }
        }
        // Low mist lying on the water line.
        for (int y = 0; y < HZ; y++) {
            for (int x = 0; x < W; x++) {
                double m = p.mistAmt * Math.exp(-(HZ - y) / p.mistH) * (0.6 + 0.4 * fbm(x / 160.0, y / 30.0, 61, 3));
                if (m > 0.004) over(y * W + x, cr(p.mist), cg(p.mist), cb(p.mist), Math.min(0.85, m));
            }
        }
        // ---- near shores and pines ----
        BufferedImage mask = new BufferedImage(W, H, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g2 = mask.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setColor(Color.WHITE);
        Path2D hill = new Path2D.Double();
        hill.moveTo(0, HZ + 14);
        for (int x = 0; x < W; x++) hill.lineTo(x, Math.min(L4[x], HZ + 14));
        hill.lineTo(W, HZ + 14);
        hill.closePath();
        g2.fill(hill);
        Random tr = new Random(5);
        for (int pass = 0; pass < 2; pass++) {
            for (double x = 0; x < W; x += 9 + tr.nextDouble() * 22) {
                double onShore = HZ + 4 - L4[(int) x];
                if (onShore < 20) continue;
                double edge = Math.min(x, W - x) / W;
                double h = (60 + tr.nextDouble() * 90) * (1.3 - edge * 2.2) + onShore * 0.55;
                if (pass == 1) h *= 1.25;
                pine(g2, x + tr.nextDouble() * 6, L4[(int) x] + 6, h, tr);
            }
        }
        g2.dispose();
        int[] mrow = new int[W];
        int c4 = p.layer[3];
        for (int y = 0; y < HZ + 14; y++) {
            mask.getRaster().getPixels(0, y, W, 1, mrow);
            for (int x = 0; x < W; x++) {
                if (mrow[x] == 0) continue;
                double k = 1 + (fbm(x / 5.0, y / 5.0, 81, 2) - 0.5) * 0.25;
                if (y < HZ) over(y * W + x, cr(c4) * k, cg(c4) * k, cb(c4) * k, mrow[x] / 255.0);
            }
        }
        // ---- lake ----
        for (int y = HZ; y < H; y++) {
            double dist = (y - HZ) / (double) (H - HZ);
            double fres = 0.92 - 0.42 * Math.pow(dist, 0.8);
            int ry0 = HZ - 1 - (int) ((y - HZ) * 1.0);
            double rip = Math.sin(y * 0.55) * (1.5 + dist * 9) + Math.sin(y * 0.13 + 1.7) * (1 + dist * 6);
            int spread = 1 + (int) (dist * 10);
            for (int x = 0; x < W; x++) {
                double sr = 0, sg = 0, sb = 0;
                int n = 0;
                double wob = (vnoise(x / 70.0, y / 2.2, 91) - 0.5) * (2 + dist * 14);
                for (int k = -spread; k <= spread; k += Math.max(1, spread / 2)) {
                    int sx = (int) Math.round(x + rip + wob + k * 1.5);
                    sx = Math.max(0, Math.min(W - 1, sx));
                    int ry = Math.max(0, Math.min(HZ - 1, ry0 + (int) (wob * 0.6)));
                    int j = ry * W + sx;
                    sr += R[j]; sg += G[j]; sb += B[j]; n++;
                }
                sr /= n; sg /= n; sb /= n;
                double rr = sr * fres + cr(p.water) * (1 - fres), gg = sg * fres + cg(p.water) * (1 - fres), bb = sb * fres + cb(p.water) * (1 - fres);
                double dark = 0.86 - dist * 0.12;
                int i = y * W + x;
                R[i] = (float) (rr * dark); G[i] = (float) (gg * dark); B[i] = (float) (bb * dark);
                // Glitter: the sun's (or moon's) path on the water.
                if (p.sy < HZ) {
                    double w = 18 + (y - HZ) * 0.55 * (p.moon ? 0.7 : 1);
                    double col = Math.exp(-Math.pow((x - p.sx) / w, 2));
                    if (col > 0.01) {
                        double sp = smooth(0.52, 0.72, vnoise(x / 16.0, y / 1.7, 93));
                        double fall = p.sy > HZ - 260 ? 1.0 : 0.55;
                        add(i, cr(p.sun), cg(p.sun), cb(p.sun), col * sp * fall * (p.moon ? 0.55 : 0.85) * (1 - dist * 0.5));
                        add(i, cr(p.haloCol), cg(p.haloCol), cb(p.haloCol), col * 0.08 * p.halo);
                    }
                }
            }
        }
        // The shore lip in front of the water, and a faint bright water line.
        for (int y = HZ; y < HZ + 14; y++) {
            mask.getRaster().getPixels(0, y, W, 1, mrow);
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                if (y == HZ + 1 && p.bright > 0) add(i, cr(p.hor), cg(p.hor), cb(p.hor), 0.06);
                if (mrow[x] > 0) over(i, cr(c4) * 0.8, cg(c4) * 0.8, cb(c4) * 0.8, mrow[x] / 255.0);
            }
        }
        // ---- cabin lights on the far shore ----
        if (p.lights > 0) {
            double[] lx = {0.335, 0.553, 0.566, 0.578, 0.905};
            for (double fx : lx) {
                double x0 = fx * W, y0 = L3[(int) x0] + Math.min(26, HZ - L3[(int) x0] - 4);
                y0 = Math.min(y0, HZ - 5);
                for (int y = (int) y0 - 30; y < Math.min(H, (int) y0 + 30 + 260); y++) for (int x = (int) x0 - 30; x < x0 + 30; x++) {
                    if (x < 0 || x >= W || y < 0) continue;
                    int i = y * W + x;
                    if (y < HZ) {
                        double d = Math.hypot(x - x0, y - y0);
                        add(i, 1.0, 0.72, 0.38, p.lights * (Math.exp(-d * d / 3.2) * 0.9 + Math.exp(-d / 9) * 0.12));
                    } else {
                        double ry = 2 * HZ - y0;
                        double d = Math.hypot((x - x0) * 2.2, (y - ry) * 0.12);
                        double sp = 0.5 + 0.5 * smooth(0.4, 0.7, vnoise(x / 3.0, y / 1.6, 97));
                        add(i, 1.0, 0.7, 0.36, p.lights * Math.exp(-d / 9) * 0.35 * sp);
                    }
                }
            }
        }
        // ---- vignette, grain, out ----
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Random gr = new Random(1234);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            double dx = (x - W / 2.0) / (W / 2.0), dy = (y - H * 0.45) / (H / 2.0);
            double v = 1 - 0.16 * Math.pow(Math.min(1.4, dx * dx * 0.7 + dy * dy), 1.3);
            double n = (gr.nextDouble() + gr.nextDouble() - 1) * 1.6;
            int r = (int) Math.max(0, Math.min(255, Math.pow(Math.max(0, R[i] * v), 1.0) * 255 + n));
            int gg = (int) Math.max(0, Math.min(255, G[i] * v * 255 + n));
            int b = (int) Math.max(0, Math.min(255, B[i] * v * 255 + n));
            img.setRGB(x, y, r << 16 | gg << 8 | b);
        }
        ImageIO.write(img, "png", out);
    }

    static void pine(Graphics2D g, double x, double base, double h, Random r) {
        Path2D p = new Path2D.Double();
        int tiers = 7 + r.nextInt(4);
        double w = h * (0.2 + r.nextDouble() * 0.08);
        p.moveTo(x, base - h);
        for (int t = 1; t <= tiers; t++) {
            double f = t / (double) tiers, yy = base - h + h * 0.92 * f, ww = w * f * (0.85 + r.nextDouble() * 0.3);
            p.lineTo(x + ww, yy);
            p.lineTo(x + ww * 0.35, yy - h * 0.03);
        }
        p.lineTo(x + w * 0.06, base);
        p.lineTo(x - w * 0.06, base);
        for (int t = tiers; t >= 1; t--) {
            double f = t / (double) tiers, yy = base - h + h * 0.92 * f, ww = w * f * (0.85 + r.nextDouble() * 0.3);
            p.lineTo(x - ww * 0.35, yy - h * 0.03);
            p.lineTo(x - ww, yy);
        }
        p.closePath();
        g.fill(p);
    }

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        ridges();
        String only = a.length > 1 ? a[1] : "";
        if (only.isEmpty() || only.equals("dawn")) render(dawn(), new File(dir, "dn_dawn.png"));
        if (only.isEmpty() || only.equals("day")) render(day(), new File(dir, "dn_day.png"));
        if (only.isEmpty() || only.equals("dusk")) render(dusk(), new File(dir, "dn_dusk.png"));
        if (only.isEmpty() || only.equals("night")) render(night(), new File(dir, "dn_night.png"));
    }
}
