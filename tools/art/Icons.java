import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Original app art for the launcher ("Home") and its IPTV player, Stage: full-bleed colour, a soft glossy light from the
 * top, one bold white glyph. java Icons.java outDir fontFile
 */
public class Icons {
    static Font font;
    static final int S = 4;   // drawn at 4x, then reduced by area averaging

    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        font = Font.createFont(Font.TRUETYPE_FONT, new File(a[1]));
        // Home: warm amber to coral to rose.
        Color[] warm = {new Color(0xFFC04D), new Color(0xFF7A45), new Color(0xE8446E)};
        // Stage (the IPTV player): dark purple to violet.
        Color[] stage = {new Color(0x180630), new Color(0x44148A), new Color(0x8A3CE8)};

        save(icon(192, warm, true, false), new File(dir, "ic_launcher_192.png"));
        save(stageIcon(432, stage), new File(dir, "iptv_icon.png"));
        save(banner(320, 180, warm, false, "Home"), new File(dir, "banner_320.png"));
        save(banner(640, 360, warm, false, "Home"), new File(dir, "banner_640.png"));
        save(stageBanner(640, 360, stage, "Stage"), new File(dir, "iptv_banner.png"));
    }

    /**
     * A lit stage, `size` tall and 1.3 x `size` wide, centred on (cx, cy): a valance along the top, two curtains
     * drawn back and tied, the boards' edge, and a soft spotlight falling on the middle.
     */
    static void stage(Graphics2D g, double cx, double cy, double size) {
        double w = size * 1.3, h = size, l = cx - w / 2, r = cx + w / 2, t = cy - h / 2, b = cy + h / 2;
        double floor = b - h * 0.12;
        // The beam: from above, widening onto the boards, faint.
        Path2D beam = new Path2D.Double();
        beam.moveTo(cx - w * 0.07, t + h * 0.16);
        beam.lineTo(cx + w * 0.07, t + h * 0.16);
        beam.lineTo(cx + w * 0.26, floor);
        beam.lineTo(cx - w * 0.26, floor);
        beam.closePath();
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, t + h * 0.16), new Point2D.Double(0, floor),
                new float[]{0f, 1f}, new Color[]{new Color(255, 246, 225, 20), new Color(255, 246, 225, 92)}));
        g.fill(beam);
        // The pool of light on the boards.
        Shape pool = new Ellipse2D.Double(cx - w * 0.33, floor - h * 0.075, w * 0.66, h * 0.15);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, floor), (float) (w * 0.33), new Point2D.Double(cx, floor),
                new float[]{0f, 0.55f, 1f}, new Color[]{new Color(255, 248, 230, 235), new Color(255, 240, 215, 120), new Color(255, 240, 215, 0)},
                MultipleGradientPaint.CycleMethod.NO_CYCLE, MultipleGradientPaint.ColorSpaceType.SRGB,
                new AffineTransform(1, 0, 0, 0.23, 0, floor * (1 - 0.23))));
        g.fill(pool);

        Area solid = new Area();
        // The boards: a gently curved front edge.
        double sw = size * 0.055;
        Path2D lip = new Path2D.Double();
        lip.moveTo(l + w * 0.02, floor + h * 0.03);
        lip.quadTo(cx, floor + h * 0.11, r - w * 0.02, floor + h * 0.03);
        solid.add(new Area(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(lip)));
        // Two curtains, drawn back to the sides and tied at two thirds down.
        for (int side = -1; side <= 1; side += 2) {
            double edge = side < 0 ? l : r, inner = edge - side * w * 0.31, tieY = t + h * 0.54;
            double tieX = edge - side * w * 0.085;
            Path2D c = new Path2D.Double();
            c.moveTo(edge, t);
            c.lineTo(inner, t);
            c.curveTo(inner + side * w * 0.02, t + h * 0.3, tieX - side * w * 0.05, tieY - h * 0.12, tieX, tieY);
            c.curveTo(tieX - side * w * 0.05, tieY + h * 0.1, edge - side * w * 0.17, floor - h * 0.06, edge - side * w * 0.18, floor);
            c.lineTo(edge, floor);
            c.closePath();
            Area cur = new Area(c);
            // Its folds: thin cuts falling from the rail towards the tie.
            for (int k = 1; k <= 2; k++) {
                double fx = edge - side * w * 0.31 * k / 3.0;
                Path2D fold = new Path2D.Double();
                fold.moveTo(fx, t + h * 0.2);
                fold.quadTo(fx + side * w * 0.03 * k, tieY - h * 0.18, tieX + side * w * 0.025 * k, tieY - h * 0.04);
                cur.subtract(new Area(new BasicStroke((float) (size * 0.018), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(fold)));
            }
            solid.add(cur);
        }
        // The valance: a pelmet along the top, scalloped underneath.
        Path2D val = new Path2D.Double();
        double vb = t + h * 0.1;
        double rr = h * 0.06;
        val.moveTo(l - w * 0.02, t - h * 0.04 + rr);
        val.quadTo(l - w * 0.02, t - h * 0.04, l - w * 0.02 + rr, t - h * 0.04);
        val.lineTo(r + w * 0.02 - rr, t - h * 0.04);
        val.quadTo(r + w * 0.02, t - h * 0.04, r + w * 0.02, t - h * 0.04 + rr);
        val.lineTo(r + w * 0.02, vb);
        int n = 5;
        double step = (w * 1.04) / n;
        for (int k = 0; k < n; k++) {
            double x0 = r + w * 0.02 - k * step;
            val.quadTo(x0 - step / 2, vb + h * 0.075, x0 - step, vb);
        }
        val.closePath();
        solid.add(new Area(val));
        glyph(g, solid, size * 2);
    }

    static BufferedImage stageIcon(int px, Color[] c) {
        int n = px * S;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        double inset = n * 0.03;
        Shape shape = squircle(inset, inset, n - 2 * inset, n - 2 * inset);
        ground(g, shape, n, n, c);
        g.setClip(shape);
        stage(g, n / 2.0, n * 0.5, n * 0.5);
        g.setClip(null);
        rim(g, shape, n, n * 0.012f);
        g.dispose();
        return img;
    }

    static BufferedImage stageBanner(int w, int h, Color[] c, String word) {
        int bw = w * S, bh = h * S;
        BufferedImage img = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        ground(g, new Rectangle2D.Double(0, 0, bw, bh), bw, bh, c);
        double gs = bh * 0.40;
        Font f = font.deriveFont(Font.PLAIN, (float) (bh * 0.25));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        double textW = fm.stringWidth(word), gap = bh * 0.11, glyphW = gs * 1.3;
        double total = glyphW + gap + textW, x0 = (bw - total) / 2;
        stage(g, x0 + glyphW / 2, bh * 0.5, gs);
        java.awt.font.GlyphVector v = f.createGlyphVector(g.getFontRenderContext(), word);
        Shape text = v.getOutline((float) (x0 + glyphW + gap), (float) (bh * 0.5 + fm.getAscent() * 0.36));
        Area bold = new Area(text);
        bold.add(new Area(new BasicStroke((float) (bh * 0.017), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(text)));
        glyph(g, bold, bh);
        g.dispose();
        return img;
    }

    static void save(BufferedImage big, File f) throws Exception {
        int w = big.getWidth() / S, h = big.getHeight() / S;
        Image small = big.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(small, 0, 0, null);
        g.dispose();
        ImageIO.write(out, "png", f);
    }

    static Graphics2D gfx(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** A superellipse, the soft square of a TV icon. */
    static Shape squircle(double x, double y, double w, double h) {
        Path2D p = new Path2D.Double();
        double n = 5;
        for (int i = 0; i <= 720; i++) {
            double t = i / 720.0 * 2 * Math.PI, c = Math.cos(t), s = Math.sin(t);
            double px = x + w / 2 + w / 2 * Math.signum(c) * Math.pow(Math.abs(c), 2 / n);
            double py = y + h / 2 + h / 2 * Math.signum(s) * Math.pow(Math.abs(s), 2 / n);
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.closePath();
        return p;
    }

    /** Full-bleed colour with a gloss: a diagonal three-colour ground, light pooled at the top, a darker foot. */
    static void ground(Graphics2D g, Shape clip, int w, int h, Color[] c) {
        g.setClip(clip);
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, 0), new Point2D.Double(w * 0.55, h * 1.1),
                new float[]{0f, 0.55f, 1f}, c));
        g.fillRect(0, 0, w, h);
        // A broad soft light from the upper left.
        g.setPaint(new RadialGradientPaint(new Point2D.Double(w * 0.28, -h * 0.15), (float) Math.max(w, h) * 0.95f,
                new float[]{0f, 1f}, new Color[]{new Color(255, 255, 255, 78), new Color(255, 255, 255, 0)}));
        g.fillRect(0, 0, w, h);
        // Gloss: the top half a touch brighter, fading out before the middle.
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, 0), new Point2D.Double(0, h * 0.55),
                new float[]{0f, 1f}, new Color[]{new Color(255, 255, 255, 46), new Color(255, 255, 255, 0)}));
        g.fillRect(0, 0, w, h);
        // A darker foot for weight.
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, h * 0.6), new Point2D.Double(0, h),
                new float[]{0f, 1f}, new Color[]{new Color(0, 0, 0, 0), new Color(10, 0, 30, 60)}));
        g.fillRect(0, 0, w, h);
    }

    /** A thin bright edge along the top of the shape, as on glossy TV icons. */
    static void rim(Graphics2D g, Shape s, int h, float width) {
        g.setStroke(new BasicStroke(width));
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, 0), new Point2D.Double(0, h),
                new float[]{0f, 0.35f, 1f}, new Color[]{new Color(255, 255, 255, 120), new Color(255, 255, 255, 10), new Color(255, 255, 255, 0)}));
        g.draw(s);
    }

    /** The white glyph with a soft shadow under it. */
    static void glyph(Graphics2D g, Shape glyph, double unit) {
        for (int k = 8; k >= 1; k--) {
            AffineTransform t = AffineTransform.getTranslateInstance(0, unit * 0.022 * k / 8.0);
            g.setColor(new Color(20, 0, 40, 7));
            g.setStroke(new BasicStroke((float) (unit * 0.012 * k), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Shape sh = t.createTransformedShape(glyph);
            g.fill(sh);
            g.draw(sh);
        }
        g.setPaint(new LinearGradientPaint(new Point2D.Double(0, glyph.getBounds2D().getMinY()),
                new Point2D.Double(0, glyph.getBounds2D().getMaxY()), new float[]{0f, 1f},
                new Color[]{new Color(255, 255, 255), new Color(255, 244, 236)}));
        g.fill(glyph);
    }

    /** House: a rounded roof and body, with an arched doorway cut through. Centred on (cx, cy), `size` tall. */
    static Shape house(double cx, double cy, double size) {
        double w = size * 1.04, top = cy - size / 2, bottom = cy + size / 2, eave = top + size * 0.44;
        double sw = size * 0.13;
        Path2D roof = new Path2D.Double();
        roof.moveTo(cx - w / 2, eave);
        roof.lineTo(cx, top);
        roof.lineTo(cx + w / 2, eave);
        Area a = new Area(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(roof));
        double bw = w * 0.70, bt = top + size * 0.30;
        Path2D body = new Path2D.Double();
        body.moveTo(cx, top + size * 0.12);
        body.lineTo(cx + bw / 2, bt + size * 0.12);
        body.lineTo(cx + bw / 2, bottom);
        body.lineTo(cx - bw / 2, bottom);
        body.lineTo(cx - bw / 2, bt + size * 0.12);
        body.closePath();
        Area b = new Area(new RoundRectangle2D.Double(0, 0, 0, 0, 0, 0));
        Area bodyA = new Area(body);
        // Round the body's lower corners.
        Area corner = new Area(new RoundRectangle2D.Double(cx - bw / 2, bt, bw, bottom - bt, size * 0.16, size * 0.16));
        Area cut = new Area(new Rectangle2D.Double(cx - bw / 2, bt + size * 0.2, bw, bottom - bt));
        bodyA.subtract(cut);
        corner.intersect(new Area(new Rectangle2D.Double(cx - bw / 2, bt + size * 0.2, bw, bottom)));
        bodyA.add(corner);
        a.add(bodyA);
        // The doorway: an arch, open at the bottom.
        double dw = size * 0.24, dh = size * 0.34;
        Area door = new Area(new RoundRectangle2D.Double(cx - dw / 2, bottom - dh, dw, dh + size * 0.2, dw, dw));
        a.subtract(door);
        return a;
    }

    /** A screen with a play mark in it and a short stand. */
    static Shape screen(double cx, double cy, double size) {
        double w = size * 1.25, h = size * 0.82, top = cy - size * 0.5, sw = size * 0.1;
        Area a = new Area(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                .createStrokedShape(new RoundRectangle2D.Double(cx - w / 2, top, w, h, size * 0.26, size * 0.26)));
        double ps = size * 0.36, px = cx + ps * 0.08, py = top + h / 2;
        Path2D tri = new Path2D.Double();
        tri.moveTo(px - ps * 0.42, py - ps * 0.5);
        tri.lineTo(px + ps * 0.52, py);
        tri.lineTo(px - ps * 0.42, py + ps * 0.5);
        tri.closePath();
        Area play = new Area(tri);
        play.add(new Area(new BasicStroke((float) (ps * 0.22), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(tri)));
        a.add(play);
        double stY = top + h + sw * 1.35;
        a.add(new Area(new BasicStroke((float) (sw * 0.85), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                .createStrokedShape(new Line2D.Double(cx - w * 0.2, stY, cx + w * 0.2, stY))));
        return a;
    }

    static BufferedImage icon(int px, Color[] c, boolean home, boolean square) {
        int n = px * S;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        double inset = square ? 0 : n * 0.03;
        Shape shape = square ? new Rectangle2D.Double(0, 0, n, n) : squircle(inset, inset, n - 2 * inset, n - 2 * inset);
        ground(g, shape, n, n, c);
        g.setClip(shape);
        Shape gl = home ? house(n / 2.0, n * 0.5, n * 0.5) : screen(n / 2.0, n * 0.5, n * 0.5);
        glyph(g, gl, n);
        g.setClip(null);
        if (!square) rim(g, shape, n, n * 0.012f);
        g.dispose();
        return img;
    }

    static BufferedImage banner(int w, int h, Color[] c, boolean iptv, String word) {
        int bw = w * S, bh = h * S;
        BufferedImage img = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = gfx(img);
        Shape all = new Rectangle2D.Double(0, 0, bw, bh);
        ground(g, all, bw, bh, c);
        // A faint large echo of the glyph, for depth.
        double gs = bh * 0.42;
        Font f = font.deriveFont(Font.PLAIN, (float) (bh * 0.25));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        double textW = fm.stringWidth(word), gap = bh * 0.12;
        double glyphW = iptv ? gs * 1.25 : gs * 1.04;
        double total = glyphW + gap + textW, x0 = (bw - total) / 2;
        Shape gl = iptv ? screen(x0 + glyphW / 2, bh * 0.5 + gs * 0.02, gs) : house(x0 + glyphW / 2, bh * 0.5, gs);
        glyph(g, gl, bh);
        java.awt.font.GlyphVector v = f.createGlyphVector(g.getFontRenderContext(), word);
        Shape text = v.getOutline((float) (x0 + glyphW + gap), (float) (bh * 0.5 + fm.getAscent() * 0.36));
        // The font is light; a stroke around each letter makes it bold.
        Area bold = new Area(text);
        bold.add(new Area(new BasicStroke((float) (bh * 0.017), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(text)));
        glyph(g, bold, bh);
        g.dispose();
        return img;
    }
}
