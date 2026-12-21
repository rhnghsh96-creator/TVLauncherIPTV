import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Picker cards for "Day and night": the four lights side by side, and the moving one marked LIVE. */
public class Thumbs {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        Font font = Font.createFont(Font.TRUETYPE_FONT, new File(a[1]));
        String[] n = {"dawn", "day", "dusk", "night"};
        BufferedImage[] im = new BufferedImage[4];
        for (int i = 0; i < 4; i++) im[i] = ImageIO.read(new File(dir, "dn_" + n[i] + ".png"));
        int W = 1920, H = 1080;
        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        // Four slanted slices with soft seams.
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double u = (x + (H - y) * 0.18) / (W + H * 0.18) * 4;
            int k = Math.min(3, (int) u);
            double f = u - k;
            int c = im[k].getRGB(x, y);
            if (f > 0.97 && k < 3) {
                double t = (f - 0.97) / 0.03;
                c = mix(c, im[k + 1].getRGB(x, y), t * 0.5);
            } else if (f < 0.03 && k > 0) {
                double t = (0.03 - f) / 0.03;
                c = mix(c, im[k - 1].getRGB(x, y), t * 0.5);
            }
            out.setRGB(x, y, c);
        }
        pill(out, font, "DAY & NIGHT");
        ImageIO.write(out, "png", new File(dir, "dn_thumb.png"));
        BufferedImage live = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = live.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(im[2], -60, -34, W + 120, H + 68, null);       // a little zoomed: it moves
        g.dispose();
        pill(live, font, "LIVE");
        ImageIO.write(live, "png", new File(dir, "dn_live_thumb.png"));
    }

    static int mix(int a, int b, double t) {
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
        int g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }

    static void pill(BufferedImage img, Font font, String word) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font f = font.deriveFont(Font.PLAIN, 112f);
        java.awt.font.GlyphVector v = f.createGlyphVector(g.getFontRenderContext(), word);
        Rectangle2D tb = v.getVisualBounds();
        boolean dot = word.equals("LIVE"); double padX = 70, padY = 46, x = 90, dotW = dot ? 90 : 0, h = tb.getHeight() + 2 * padY, y = 1080 - 90 - h, w = tb.getWidth() + 2 * padX + dotW;
        g.setColor(new Color(10, 10, 18, 150));
        g.fill(new RoundRectangle2D.Double(x, y, w, h, h, h));
        g.setColor(new Color(255, 255, 255, 90));
        g.setStroke(new BasicStroke(5f));
        g.draw(new RoundRectangle2D.Double(x, y, w, h, h, h));
        if (dot) { g.setColor(new Color(0xFF5A52)); g.fill(new Ellipse2D.Double(x + padX - 6, y + h / 2 - 26, 52, 52)); } Shape t = v.getOutline((float) (x + padX + dotW - tb.getX()), (float) (y + padY - tb.getY()));
        Area bold = new Area(t);
        bold.add(new Area(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(t)));
        g.setColor(Color.WHITE);
        g.fill(bold);
        g.dispose();
    }
}
