import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Three options for Stage's art, all in liquid glass now (the IPTV app's dock banner and icon), after the owner's wall print: a cinema
 * admit-one ticket, cream on near-black, notched corners, perforated ends, a thin inset line, bold geometric caps
 * and a serial set upright at each end.
 *
 *   A  one flat cream ticket, STAGE in bold caps, serials at both ends, on charcoal
 *   B  the same ticket tilted a little, a soft shadow, on a charcoal-to-plum gradient
 *   C  a minimal mark: a ticket silhouette with a dotted tear line, cream on black, "Stage" beside it
 *
 * Everything is drawn at 4x and reduced by area averaging.
 *
 *   java tools/art/StageOptions.java preview [outDir]      writes stage-icon-A.png, -B.png, -C.png (dock mock-ups)
 *   java tools/art/StageOptions.java all [resDir]          writes all three into the app, as the app uses them now:
 *        resDir/drawable-nodpi/stage_banner_a|b|c.png and stage_icon_a|b|c.png (chosen in Settings, Look, Stage icon)
 *   java tools/art/StageOptions.java A|B|C [resDir]        writes the chosen art into the app:
 *        resDir/drawable-nodpi/iptv_banner.png (640x360, the manifest's android:banner)
 *        resDir/drawable-nodpi/iptv_icon.png   (432x432, android:icon and the mark inside Stage)
 * resDir defaults to launcher/app/src/main/res (run from the repository's root). macOS fonts (Futura, DIN) are used
 * when present, else the app's own Outfit.
 */
public class StageOptions {
    static final int S = 4;
    static final Color CREAM = new Color(0xF4E7DC), CREAM_SHADE = new Color(0xE9D6C9), INK = new Color(0x2B2523),
            LINE = new Color(0x9C8473);
    static Font bold, digits, word;

    public static void main(String[] a) throws Exception {
        String what = a.length > 0 ? a[0] : "preview";
        fonts();
        if (what.equalsIgnoreCase("preview")) {
            File out = new File(a.length > 1 ? a[1] : System.getProperty("user.home") + "/Pictures/tvhome-art");
            out.mkdirs();
            for (char o : new char[]{'A', 'B', 'C'}) {
                File f = new File(out, "stage-icon-" + o + ".png");
                ImageIO.write(preview(o), "png", f);
                System.out.println(f);
            }
            return;
        }
        if (what.equalsIgnoreCase("all")) {
            File dir = new File(new File(a.length > 1 ? a[1] : "launcher/app/src/main/res"), "drawable-nodpi");
            if (!dir.isDirectory()) throw new IllegalArgumentException("no " + dir);
            for (char x : new char[]{'A', 'B', 'C'}) {
                String k = String.valueOf(Character.toLowerCase(x));
                ImageIO.write(banner(x, 640, 360), "png", new File(dir, "stage_banner_" + k + ".png"));
                ImageIO.write(icon(x, 432), "png", new File(dir, "stage_icon_" + k + ".png"));
            }
            System.out.println("A, B and C written to " + dir + " (stage_banner_*.png, stage_icon_*.png)");
            return;
        }
        char o = Character.toUpperCase(what.charAt(0));
        if (what.length() != 1 || o < 'A' || o > 'C') throw new IllegalArgumentException("preview, A, B or C");
        File res = new File(a.length > 1 ? a[1] : "launcher/app/src/main/res"), dir = new File(res, "drawable-nodpi");
        if (!dir.isDirectory()) throw new IllegalArgumentException("no " + dir);
        ImageIO.write(banner(o, 640, 360), "png", new File(dir, "iptv_banner.png"));
        ImageIO.write(icon(o, 432), "png", new File(dir, "iptv_icon.png"));
        System.out.println("option " + o + " written to " + dir + "/iptv_banner.png and iptv_icon.png");
    }

    // ---- fonts ----------------------------------------------------------------------------------------------

    static void fonts() throws Exception {
        Map<String, Font> all = new HashMap<>();
        for (String p : new String[]{"/System/Library/Fonts/Supplemental/Futura.ttc", "/System/Library/Fonts/Supplemental/DIN Condensed Bold.ttf",
                "/System/Library/Fonts/Supplemental/DIN Alternate Bold.ttf", "/System/Library/Fonts/Avenir Next.ttc"}) {
            File f = new File(p);
            if (!f.exists()) continue;
            for (Font x : Font.createFonts(f)) all.put(x.getPSName(), x);
        }
        Font outfit = null;
        File of = new File("launcher/app/src/main/res/font/outfit.ttf");
        if (of.exists()) outfit = Font.createFont(Font.TRUETYPE_FONT, of);
        if (outfit == null) outfit = new Font(Font.SANS_SERIF, Font.BOLD, 10);
        bold = pick(all, outfit, "Futura-Bold", "AvenirNext-Bold");
        digits = pick(all, outfit, "DINCondensed-Bold", "DINAlternate-Bold", "AvenirNextCondensed-Medium");
        word = pick(all, outfit, "AvenirNext-DemiBold", "Futura-Medium");
    }

    static Font pick(Map<String, Font> all, Font fallback, String... names) {
        for (String n : names) if (all.containsKey(n)) return all.get(n);
        return fallback;
    }

    // ---- the ticket -----------------------------------------------------------------------------------------

    /** The ticket's outline, centred on 0,0, `w` x `h`: notched corners and small perforation bites along both ends. */
    static Area ticketShape(double w, double h, boolean bites) {
        double x = -w / 2, y = -h / 2, notch = h * 0.13;
        Area t = new Area(new RoundRectangle2D.Double(x, y, w, h, h * 0.02, h * 0.02));
        for (double cx : new double[]{x, x + w}) for (double cy : new double[]{y, y + h})
            t.subtract(new Area(new Ellipse2D.Double(cx - notch, cy - notch, notch * 2, notch * 2)));
        if (bites) {
            // The torn ends: a row of tiny round bites between the notches.
            double r = h * 0.012, from = y + notch + r * 3, to = y + h - notch - r * 3;
            int n = (int) Math.round((to - from) / (r * 3.2));
            for (int i = 0; i <= n; i++) {
                double cy = from + (to - from) * i / n;
                for (double cx : new double[]{x, x + w}) t.subtract(new Area(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2)));
            }
        }
        return t;
    }

    /** The full ticket (A and B): cream paper, inset line, end stubs with serials, STAGE across the middle. */
    static void ticket(Graphics2D g, double w, double h, boolean sheen) {
        Area shape = ticketShape(w, h, true);
        g.setPaint(sheen ? new LinearGradientPaint(new Point2D.Double(-w / 2, -h / 2), new Point2D.Double(w / 2, h / 2),
                new float[]{0f, 0.45f, 1f}, new Color[]{new Color(0xFBF1E8), CREAM, CREAM_SHADE}) : CREAM);
        g.fill(shape);
        // The inset line, with the two stubs ruled off.
        double in = h * 0.075, notch = h * 0.13;
        double l = -w / 2 + in + notch * 0.35, r = w / 2 - in - notch * 0.35, t = -h / 2 + in, b = h / 2 - in;
        double stub = h * 0.25;
        g.setColor(LINE);
        g.setStroke(new BasicStroke((float) (h * 0.012), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new RoundRectangle2D.Double(l, t, r - l, b - t, h * 0.06, h * 0.06));
        g.draw(new Line2D.Double(l + stub, t, l + stub, b));
        g.draw(new Line2D.Double(r - stub, t, r - stub, b));
        // The serials, upright, reading top to bottom at both ends (as on the print).
        Font d = digits.deriveFont((float) (stub * 0.62));
        for (double cx : new double[]{l + stub / 2, r - stub / 2}) {
            Shape s = text("249731", d, 0.06f);
            Rectangle2D sb = s.getBounds2D();
            double scale = Math.min(1, (b - t) * 0.78 / sb.getWidth());
            AffineTransform at = new AffineTransform();
            at.translate(cx, 0);
            at.rotate(Math.PI / 2);
            at.scale(scale, scale);
            at.translate(-sb.getCenterX(), -sb.getCenterY());
            g.setColor(INK);
            g.fill(at.createTransformedShape(s));
        }
        // STAGE, as large as the middle holds.
        Shape s = text("STAGE", bold.deriveFont((float) h), 0.04f);
        Rectangle2D sb = s.getBounds2D();
        double room = (r - l) - 2 * stub - h * 0.14, scale = Math.min(room / sb.getWidth(), (b - t) * 0.42 / sb.getHeight());
        AffineTransform at = AffineTransform.getScaleInstance(scale, scale);
        at.translate(-sb.getCenterX(), -sb.getCenterY());
        g.setColor(INK);
        g.fill(at.createTransformedShape(s));
    }

    /** C's mark: the silhouette, with a dotted tear line near its right end and a faint inset line. */
    static void mark(Graphics2D g, double w, double h, Color ground) {
        g.setColor(CREAM);
        g.fill(ticketShape(w, h, false));
        double tear = w / 2 - h * 0.42, dot = h * 0.05;
        int n = 7;
        g.setColor(ground);
        for (int i = 0; i < n; i++) {
            double cy = -h * 0.34 + h * 0.68 * i / (n - 1);
            g.fill(new Ellipse2D.Double(tear - dot / 2, cy - dot / 2, dot, dot));
        }
        // A small star in the stub: the one thing on the ticket.
        g.setColor(INK);
        g.fill(star(-h * 0.12, 0, h * 0.22, h * 0.095));
    }

    /**
     * C in liquid glass: the ticket as a pane of frosted glass over a glowing ground. A milky see-through body, a
     * bright edge that is strongest at the top-left (where the light comes from) and fades round the shape, a soft
     * curved highlight across its upper part, a faint darker lower lip, the tear line as clear holes, and the star as
     * a brighter piece of glass.
     */
    static void glassMark(Graphics2D g, double w, double h) {
        Area shape = ticketShape(w, h, false);
        double tear = w / 2 - h * 0.42, dot = h * 0.05;
        int n = 7;
        for (int i = 0; i < n; i++) {
            double cy = -h * 0.34 + h * 0.68 * i / (n - 1);
            shape.subtract(new Area(new Ellipse2D.Double(tear - dot / 2, cy - dot / 2, dot, dot)));
        }
        glassPane(g, shape, w, h);
        // The star: a brighter piece of glass with its own rim.
        Shape st = star(-h * 0.12, 0, h * 0.22, h * 0.095);
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, -h * 0.22), new Point2D.Double(0, h * 0.22), new float[]{0f, 1f},
                new Color[]{new Color(255, 255, 255, 250), new Color(255, 236, 228, 200)}));
        g.fill(st);
        g.setStroke(new BasicStroke((float) (h * 0.01), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setPaint(new Color(255, 255, 255, 140));
        g.draw(st);
    }

    /** A and B in liquid glass: the full ticket as frosted glass; its lines, serials and STAGE lit white on it. */
    static void glassTicket(Graphics2D g, double w, double h) {
        glassPane(g, ticketShape(w, h, true), w, h);
        double in = h * 0.075, notch = h * 0.13;
        double l = -w / 2 + in + notch * 0.35, r = w / 2 - in - notch * 0.35, t = -h / 2 + in, b = h / 2 - in;
        double stub = h * 0.25;
        g.setColor(new Color(255, 255, 255, 80));
        g.setStroke(new BasicStroke((float) (h * 0.010), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new RoundRectangle2D.Double(l, t, r - l, b - t, h * 0.06, h * 0.06));
        g.draw(new Line2D.Double(l + stub, t, l + stub, b));
        g.draw(new Line2D.Double(r - stub, t, r - stub, b));
        Font d = digits.deriveFont((float) (stub * 0.62));
        for (double cx : new double[]{l + stub / 2, r - stub / 2}) {
            Shape s = text("249731", d, 0.06f);
            Rectangle2D sb = s.getBounds2D();
            double scale = Math.min(1, (b - t) * 0.78 / sb.getWidth());
            AffineTransform at = new AffineTransform();
            at.translate(cx, 0);
            at.rotate(Math.PI / 2);
            at.scale(scale, scale);
            at.translate(-sb.getCenterX(), -sb.getCenterY());
            g.setColor(new Color(255, 255, 255, 150));
            g.fill(at.createTransformedShape(s));
        }
        Shape s = text("STAGE", bold.deriveFont((float) h), 0.04f);
        Rectangle2D sb = s.getBounds2D();
        double room = (r - l) - 2 * stub - h * 0.14, scale = Math.min(room / sb.getWidth(), (b - t) * 0.42 / sb.getHeight());
        AffineTransform at = AffineTransform.getScaleInstance(scale, scale);
        at.translate(-sb.getCenterX(), -sb.getCenterY());
        Shape word = at.createTransformedShape(s);
        Rectangle2D wb = word.getBounds2D();
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, wb.getMinY()), new Point2D.Double(0, wb.getMaxY()), new float[]{0f, 1f},
                new Color[]{new Color(255, 255, 255, 252), new Color(255, 238, 230, 215)}));
        g.fill(word);
        g.setStroke(new BasicStroke((float) (h * 0.006)));
        g.setPaint(new Color(255, 255, 255, 120));
        g.draw(word);
    }

    /** The glass itself, for any shape centred on 0,0 within `w` x `h`. */
    static void glassPane(Graphics2D g, Shape shape, double w, double h) {
        // Body: milky glass, lighter at the top.
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, -h / 2), new Point2D.Double(0, h / 2), new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(255, 255, 255, 92), new Color(255, 250, 246, 52), new Color(255, 240, 236, 34)}));
        g.fill(shape);
        // A wash of the ground's colour through the glass, warmer to the right.
        g.setPaint(new LinearGradientPaint(new Point2D.Double(-w / 2, 0), new Point2D.Double(w / 2, 0), new float[]{0f, 1f},
                new Color[]{new Color(150, 170, 255, 26), new Color(255, 150, 200, 30)}));
        g.fill(shape);
        // The highlight: a soft curved band across the top third, clipped to the glass.
        Shape keep = g.getClip();
        g.clip(shape);
        Path2D band = new Path2D.Double();
        band.moveTo(-w * 0.62, -h * 0.62);
        band.lineTo(w * 0.62, -h * 0.62);
        band.lineTo(w * 0.62, -h * 0.20);
        band.curveTo(w * 0.2, -h * 0.02, -w * 0.2, -h * 0.30, -w * 0.62, -h * 0.06);
        band.closePath();
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, -h / 2), new Point2D.Double(0, -h * 0.05), new float[]{0f, 1f},
                new Color[]{new Color(255, 255, 255, 70), new Color(255, 255, 255, 0)}));
        g.fill(band);
        // A faint lower lip: the glass's thickness catching less light.
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, h * 0.30), new Point2D.Double(0, h / 2), new float[]{0f, 1f},
                new Color[]{new Color(20, 10, 30, 0), new Color(20, 10, 30, 46)}));
        g.fill(new Rectangle2D.Double(-w, h * 0.30, w * 2, h));
        g.setClip(keep);
        // The edge: bright at the top-left, fading to faint at the bottom-right.
        g.setStroke(new BasicStroke((float) (h * 0.022), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setPaint(new LinearGradientPaint(new Point2D.Double(-w / 2, -h / 2), new Point2D.Double(w / 2, h / 2), new float[]{0f, 0.5f, 1f},
                new Color[]{new Color(255, 255, 255, 235), new Color(255, 255, 255, 110), new Color(255, 255, 255, 60)}));
        g.draw(shape);
        // An inner hairline, a touch inside the edge, for the glass's depth.
        g.setStroke(new BasicStroke((float) (h * 0.008)));
        g.setPaint(new Color(255, 255, 255, 50));
        g.draw(AffineTransform.getScaleInstance(0.965, 0.93).createTransformedShape(shape));
    }

    /** C's ground: deep night with two soft coloured glows, so the glass has something to show through it. */
    static void glassGround(Graphics2D g, double w, double h) {
        glassGround(g, w, h, new Color(98, 86, 230), 120, new Color(236, 92, 150), 105);
    }

    static void glassGround(Graphics2D g, double w, double h, Color one, int a1, Color two, int a2) {
        g.setPaint(new GradientPaint(0, 0, new Color(0x15121C), 0, (float) h, new Color(0x09080C)));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        g.setPaint(new RadialGradientPaint(new Point2D.Double(w * 0.22, h * 0.25), (float) (Math.max(w, h) * 0.55), new float[]{0f, 1f},
                new Color[]{alpha(one, a1), alpha(one, 0)}));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        g.setPaint(new RadialGradientPaint(new Point2D.Double(w * 0.80, h * 0.85), (float) (Math.max(w, h) * 0.55), new float[]{0f, 1f},
                new Color[]{alpha(two, a2), alpha(two, 0)}));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static Shape star(double cx, double cy, double outer, double inner) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double r = i % 2 == 0 ? outer : inner, ang = -Math.PI / 2 + i * Math.PI / 5;
            double x = cx + r * Math.cos(ang), y = cy + r * Math.sin(ang);
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    static Shape text(String s, Font f, float tracking) {
        Map<TextAttribute, Object> at = new HashMap<>();
        at.put(TextAttribute.TRACKING, tracking);
        Font tf = f.deriveFont(at);
        GlyphVector gv = tf.createGlyphVector(new FontRenderContext(null, true, true), s);
        return gv.getOutline();
    }

    // ---- the art ----------------------------------------------------------------------------------------------

    /** The banner for option `o`, `w` x `h` (Fire TV draws it in the dock at about 320 x 180, its corners rounded). */
    static BufferedImage banner(char o, int w, int h) {
        BufferedImage big = new BufferedImage(w * S, h * S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(big);
        double W = w * S, H = h * S;
        ground(g, o, W, H);
        if (o == 'A') {
            g.translate(W / 2, H / 2);
            glassTicket(g, W * 0.72, H * 0.60);
        } else if (o == 'B') {
            double tw = W * 0.70, th = H * 0.58, tilt = Math.toRadians(-7);
            shadow(g, W, H, tw, th, tilt);
            g.translate(W / 2, H / 2 - H * 0.01);
            g.rotate(tilt);
            glassTicket(g, tw, th);
        } else {
            double th = H * 0.40, tw = th * 1.62;
            Shape wd = text("Stage", word.deriveFont((float) (H * 0.25)), -0.005f);
            Rectangle2D wb = wd.getBounds2D();
            double gap = H * 0.09, total = tw + gap + wb.getWidth(), x0 = (W - total) / 2;
            AffineTransform keep = g.getTransform();
            g.translate(x0 + tw / 2, H / 2);
            glassMark(g, tw, th);
            g.setTransform(keep);
            g.setColor(CREAM);
            AffineTransform at = AffineTransform.getTranslateInstance(x0 + tw + gap - wb.getX(), H / 2 - wb.getCenterY());
            g.fill(at.createTransformedShape(wd));
        }
        g.dispose();
        return shrink(big, S);
    }

    /** The square icon: the ticket alone, a little turned for B; C's mark without its word. */
    static BufferedImage icon(char o, int px) {
        BufferedImage big = new BufferedImage(px * S, px * S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(big);
        double P = px * S;
        ground(g, o, P, P);
        if (o == 'C') {
            g.translate(P / 2, P / 2);
            glassMark(g, P * 0.74, P * 0.46);
        } else {
            double tw = P * 0.80, th = P * 0.50;
            if (o == 'B') {
                shadow(g, P, P, tw, th, Math.toRadians(-9));
                g.translate(P / 2, P / 2);
                g.rotate(Math.toRadians(-9));
            } else g.translate(P / 2, P / 2);
            glassTicket(g, tw, th);
        }
        g.dispose();
        return shrink(big, S);
    }

    static void ground(Graphics2D g, char o, double w, double h) {
        if (o == 'C') {
            glassGround(g, w, h);
            return;
        }
        if (o == 'A') {            // cool: teal and blue
            glassGround(g, w, h, new Color(40, 170, 200), 110, new Color(70, 90, 230), 110);
            return;
        }
        if (o == 'B') {            // warm: plum and amber, as B was plum
            glassGround(g, w, h, new Color(190, 70, 170), 120, new Color(240, 150, 80), 95);
            return;
        }
        if (o == 'B') {
            g.setPaint(new LinearGradientPaint(new Point2D.Double(0, 0), new Point2D.Double(w, h), new float[]{0f, 0.55f, 1f},
                    new Color[]{new Color(0x161315), new Color(0x2C1A29), new Color(0x4A2141)}));
            g.fill(new Rectangle2D.Double(0, 0, w, h));
            // A soft light from above the ticket.
            g.setPaint(new RadialGradientPaint(new Point2D.Double(w * 0.45, h * 0.1), (float) (w * 0.6), new float[]{0f, 1f},
                    new Color[]{new Color(255, 230, 240, 34), new Color(255, 230, 240, 0)}));
            g.fill(new Rectangle2D.Double(0, 0, w, h));
        } else {
            Color top = o == 'A' ? new Color(0x221F21) : new Color(0x121112), bottom = o == 'A' ? new Color(0x141213) : new Color(0x0A0909);
            g.setPaint(new GradientPaint(0, 0, top, 0, (float) h, bottom));
            g.fill(new Rectangle2D.Double(0, 0, w, h));
        }
    }

    /** B's shadow: the ticket's shape, blurred, a little below it. */
    static void shadow(Graphics2D g, double W, double H, double tw, double th, double tilt) {
        int q = 4;                                         // blurred at a quarter size, then drawn up
        int sw = (int) (W / q), sh = (int) (H / q);
        BufferedImage s = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D sg = gfx(s);
        sg.translate(sw / 2.0, sh / 2.0 + H * 0.035 / q);
        sg.rotate(tilt);
        sg.setColor(new Color(0, 0, 0, 170));
        sg.fill(ticketShape(tw / q, th / q, false));
        sg.dispose();
        int rad = Math.max(2, (int) (H * 0.035 / q));
        for (int pass = 0; pass < 3; pass++) s = blur(s, rad);
        g.drawImage(s, 0, 0, (int) W, (int) H, null);
    }

    static BufferedImage blur(BufferedImage src, int r) {
        int n = r * 2 + 1;
        float[] k = new float[n];
        java.util.Arrays.fill(k, 1f / n);
        BufferedImage pad = new BufferedImage(src.getWidth() + 2 * n, src.getHeight() + 2 * n, BufferedImage.TYPE_INT_ARGB);
        pad.createGraphics().drawImage(src, n, n, null);
        BufferedImage x = new ConvolveOp(new Kernel(n, 1, k), ConvolveOp.EDGE_NO_OP, null).filter(pad, null);
        BufferedImage y = new ConvolveOp(new Kernel(1, n, k), ConvolveOp.EDGE_NO_OP, null).filter(x, null);
        return y.getSubimage(n, n, src.getWidth(), src.getHeight());
    }

    // ---- the preview: the banner in the dock, among other apps ------------------------------------------------

    static BufferedImage preview(char o) {
        int W = 1480, H = 560, tw = 320, th = 180;
        BufferedImage big = new BufferedImage(W * S, H * S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(big);
        g.scale(S, S);
        // A wallpaper-like backdrop: deep blue night with two soft glows.
        g.setPaint(new GradientPaint(0, 0, new Color(0x0D1424), 0, H, new Color(0x05070C)));
        g.fillRect(0, 0, W, H);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(W * 0.78, H * 0.05), W * 0.5f, new float[]{0f, 1f},
                new Color[]{new Color(70, 110, 190, 90), new Color(70, 110, 190, 0)}));
        g.fillRect(0, 0, W, H);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(W * 0.12, H * 0.95), W * 0.4f, new float[]{0f, 1f},
                new Color[]{new Color(150, 70, 120, 60), new Color(150, 70, 120, 0)}));
        g.fillRect(0, 0, W, H);
        g.setFont(word.deriveFont(22f));
        g.setColor(new Color(255, 255, 255, 200));
        g.drawString("Option " + o, 48, 56);
        g.setFont(word.deriveFont(15f));
        g.setColor(new Color(255, 255, 255, 120));
        g.drawString(o == 'A' ? "The full ticket in liquid glass over a cool teal glow"
                : o == 'B' ? "The ticket tilted, in liquid glass, over a warm plum glow"
                : "The ticket in liquid glass over a soft glow, and the word", 48, 82);
        // The dock: Stage focused (a little larger, a white rim) between the others.
        int gap = 28, y = 150, x = (W - (4 * tw + 3 * gap)) / 2;
        String[] names = {"Apple TV", "Stage", "YouTube", "Netflix"};
        for (int i = 0; i < 4; i++) {
            int tx = x + i * (tw + gap);
            if (i == 1) {
                BufferedImage b = banner(o, 640, 360);
                double grow = 1.08, gw = tw * grow, gh = th * grow, gx = tx - (gw - tw) / 2, gy = y - (gh - th) / 2;
                Shape clip = new RoundRectangle2D.Double(gx, gy, gw, gh, 22, 22);
                for (int k = 4; k >= 1; k--) {
                    g.setColor(new Color(255, 255, 255, 12 * (5 - k)));
                    g.setStroke(new BasicStroke(k * 3f));
                    g.draw(clip);
                }
                Shape old = g.getClip();
                g.clip(clip);
                g.drawImage(b, (int) Math.round(gx), (int) Math.round(gy), (int) Math.round(gw), (int) Math.round(gh), null);
                g.setClip(old);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(2.5f));
                g.draw(clip);
                g.setFont(word.deriveFont(17f));
                g.setColor(Color.WHITE);
                g.drawString("Stage", (float) gx + 4, (float) (gy + gh + 30));
            } else neighbour(g, tx, y, tw, th, names[i]);
        }
        // Underneath: the icon, and the banner at the size the dock shows it unfocused, without the focus.
        int by = 400;
        BufferedImage b = banner(o, 640, 360);
        Shape clip = new RoundRectangle2D.Double(x, by, 213, 120, 16, 16);
        Shape old = g.getClip();
        g.clip(clip);
        g.drawImage(b, x, by, 213, 120, null);
        g.setClip(old);
        BufferedImage ic = icon(o, 432);
        Shape ic2 = new RoundRectangle2D.Double(x + 240, by, 120, 120, 26, 26);
        g.clip(ic2);
        g.drawImage(ic, x + 240, by, 120, 120, null);
        g.setClip(old);
        g.setFont(word.deriveFont(14f));
        g.setColor(new Color(255, 255, 255, 120));
        g.drawString("smaller banner", x, by + 142);
        g.drawString("icon", x + 240, by + 142);
        g.dispose();
        return shrink(big, S);
    }

    static void neighbour(Graphics2D g, int x, int y, int w, int h, String name) {
        Shape r = new RoundRectangle2D.Double(x, y, w, h, 20, 20);
        Color bg = name.equals("YouTube") ? new Color(0xE62117) : name.equals("Netflix") ? new Color(0x0B0B0B) : new Color(0x1C1C1E);
        g.setColor(bg);
        g.fill(r);
        g.setColor(new Color(255, 255, 255, 30));
        g.setStroke(new BasicStroke(1f));
        g.draw(r);
        Color fg = name.equals("Netflix") ? new Color(0xE50914) : Color.WHITE;
        Font f = word.deriveFont(name.equals("Netflix") ? 40f : 34f);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        String s = name.equals("Netflix") ? "NETFLIX" : name;
        g.setColor(fg);
        g.drawString(s, x + (w - fm.stringWidth(s)) / 2, y + h / 2 + fm.getAscent() / 2 - 4);
        g.setFont(word.deriveFont(17f));
        g.setColor(new Color(255, 255, 255, 150));
        g.drawString(name, x + 4, y + h + 30);
    }

    // ---- drawing --------------------------------------------------------------------------------------------

    static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** Reduces by `f` in each direction, each pixel the average of its f x f block (alpha-weighted). */
    static BufferedImage shrink(BufferedImage big, int f) {
        int w = big.getWidth() / f, h = big.getHeight() / f;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[big.getWidth() * f];
        for (int y = 0; y < h; y++) {
            big.getRGB(0, y * f, big.getWidth(), f, row, 0, big.getWidth());
            for (int x = 0; x < w; x++) {
                long A = 0, R = 0, G = 0, B = 0;
                for (int dy = 0; dy < f; dy++) for (int dx = 0; dx < f; dx++) {
                    int p = row[dy * big.getWidth() + x * f + dx], al = p >>> 24;
                    A += al;
                    R += ((p >> 16) & 255) * al;
                    G += ((p >> 8) & 255) * al;
                    B += (p & 255) * al;
                }
                int n = f * f;
                int al = (int) (A / n);
                out.setRGB(x, y, A == 0 ? 0 : al << 24 | (int) (R / A) << 16 | (int) (G / A) << 8 | (int) (B / A));
            }
        }
        return out;
    }
}
