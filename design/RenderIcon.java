import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Renders the CEC Bridge logo (same geometry as res/drawable/ic_launcher_*.xml, on the
 * 108-unit adaptive-icon grid) to the TV banner PNG and a preview sheet.
 * Usage: java RenderIcon.java <res dir> <preview png>
 */
public class RenderIcon {
    static final Color GRAD_A = new Color(0x4FA3FF);
    static final Color GRAD_B = new Color(0x1E5FE0);
    static final Color BG = new Color(0x000000);

    /** "A" = signal arcs, "B" = remote key wired into the port. */
    static String variant = "A";

    /** The white glyph: something over an HDMI port with a channel-up chevron. Units: 108 grid. */
    static void glyph(Graphics2D g) {
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // HDMI port outline
        Path2D port = new Path2D.Float();
        port.moveTo(34, 52); port.lineTo(74, 52); port.lineTo(74, 62);
        port.lineTo(68, 72); port.lineTo(40, 72); port.lineTo(34, 62); port.closePath();
        g.draw(port);
        // channel-up chevron inside the port
        Path2D chev = new Path2D.Float();
        chev.moveTo(46.5, 66); chev.lineTo(54, 58.5); chev.lineTo(61.5, 66);
        g.draw(chev);
        if (variant.equals("A")) {
            // CEC signal arcs above
            g.draw(new Arc2D.Float(54 - 8, 47 - 8, 16, 16, 45, 90, Arc2D.OPEN));
            g.draw(new Arc2D.Float(54 - 15, 47 - 15, 30, 30, 45, 90, Arc2D.OPEN));
            g.fill(new Ellipse2D.Float(54 - 2.6f, 44.4f - 2.6f, 5.2f, 5.2f));
        } else {
            // remote key (rounded square) wired down into the port
            g.draw(new RoundRectangle2D.Float(46, 30, 16, 12, 6, 6));
            g.draw(new Line2D.Float(54, 42, 54, 52));
        }
    }

    static Graphics2D hq(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    /** Full icon as a launcher would mask it (squircle-ish rounded square). */
    static void icon(Graphics2D g, float x, float y, float size) {
        AffineTransform t = g.getTransform();
        g.translate(x, y);
        g.scale(size / 108f, size / 108f);
        Shape mask = new RoundRectangle2D.Float(0, 0, 108, 108, 50, 50);
        g.setPaint(new GradientPaint(0, 0, GRAD_A, 108, 108, GRAD_B));
        g.fill(mask);
        glyph(g);
        g.setTransform(t);
    }

    static void banner(Graphics2D g, int w, int h) {
        g.setPaint(new GradientPaint(0, 0, GRAD_A, w, h, GRAD_B));
        g.fillRect(0, 0, w, h);
        // Glyph (its ink spans x 32..76, y 28..74 on the 108 grid) + name, centered as a group.
        float s = h * 0.5f / 46f;               // glyph ink height = 50% of banner height
        float glyphW = 44 * s, gap = h * 0.08f;
        g.setFont(new Font("Segoe UI Semibold", Font.PLAIN, Math.round(h * 0.17f)));
        FontMetrics fm = g.getFontMetrics();
        int textW = fm.stringWidth("CEC Bridge");
        float x0 = (w - (glyphW + gap + textW)) / 2f;
        AffineTransform t = g.getTransform();
        g.translate(x0 - 32 * s, h / 2f - 51 * s);
        g.scale(s, s);
        glyph(g);
        g.setTransform(t);
        g.setColor(Color.WHITE);
        g.drawString("CEC Bridge", Math.round(x0 + glyphW + gap),
                h / 2 + (fm.getAscent() - fm.getDescent()) / 2);
    }

    public static void main(String[] a) throws Exception {
        if (a.length > 2) variant = a[2];
        File res = new File(a[0]);
        // TV banner: 320x180 px = xhdpi for a 160x90dp banner.
        BufferedImage b = new BufferedImage(320, 180, BufferedImage.TYPE_INT_ARGB);
        banner(hq(b), 320, 180);
        File bdir = new File(res, "drawable-xhdpi");
        bdir.mkdirs();
        ImageIO.write(b, "png", new File(bdir, "banner.png"));

        // Preview sheet: large icon, small icons, banner, on One UI black.
        BufferedImage p = new BufferedImage(1400, 560, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = hq(p);
        g.setColor(BG);
        g.fillRect(0, 0, 1400, 560);
        icon(g, 60, 80, 400);
        icon(g, 500, 300, 96);
        icon(g, 620, 324, 48);
        icon(g, 690, 336, 24);
        AffineTransform t = g.getTransform();
        g.translate(800, 80);
        g.scale(1.75, 1.75);
        g.setClip(new RoundRectangle2D.Float(0, 0, 320, 180, 18, 18));
        banner(g, 320, 180);
        g.setClip(null);
        g.setTransform(t);
        g.setColor(new Color(0x9C9CA3));
        g.setFont(new Font("Segoe UI", Font.PLAIN, 22));
        g.drawString("App icon", 60, 520);
        g.drawString("Small sizes", 500, 520);
        g.drawString("Google TV banner", 800, 520);
        ImageIO.write(p, "png", new File(a[1]));
    }
}
