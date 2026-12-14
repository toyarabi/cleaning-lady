import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Draws the app icon, the "Order" mark from the design's App Icon page: a guide line and three sheets,
 * the top one still crooked, on a dark rounded tile. Each size is drawn on its own, with the design's
 * thicker strokes for the small ones, and written as:
 *
 *   icon.png (512, Linux and the README), icon.icns (macOS, made with its iconutil), icon.ico (Windows),
 *   ../src/jvmMain/resources/app-icon.png (256, the window and Dock icon while running)
 *
 * Run from the project folder: java composeApp/icons/RenderIcon.java composeApp/icons
 */
public class RenderIcon {
    static final Color INK = new Color(0x9F, 0xE3, 0xEE);
    static final Color TOP = new Color(0x16, 0x22, 0x2A);
    static final Color BOTTOM = new Color(0x07, 0x0C, 0x0E);
    static final Color BORDER = new Color(0x1F, 0x35, 0x39);

    /** The design's tile: 8% clear space around it, corners 22% of it, the mark 62% of it. */
    static final double CLEAR = 0.08, RADIUS = 0.22, MARK = 0.62;

    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args.length > 0 ? args[0] : ".");
        Files.createDirectories(dir);

        write(render(512, 512), dir.resolve("icon.png"));
        Path resources = dir.resolve("../src/jvmMain/resources").normalize();
        Files.createDirectories(resources);
        write(render(256, 256), resources.resolve("app-icon.png"));

        // macOS: an icon set, made into icon.icns by the system's iconutil (on macOS only).
        Path iconset = Files.createTempDirectory("icon").resolve("icon.iconset");
        Files.createDirectories(iconset);
        for (int size : new int[] {16, 32, 128, 256, 512}) {
            write(render(size, size), iconset.resolve("icon_" + size + "x" + size + ".png"));
            write(render(size * 2, size), iconset.resolve("icon_" + size + "x" + size + "@2x.png"));
        }
        try {
            Process p = new ProcessBuilder("iconutil", "-c", "icns", iconset.toString(), "-o", dir.resolve("icon.icns").toString())
                .inheritIO().start();
            if (p.waitFor() != 0) throw new IOException("iconutil failed");
        } catch (IOException | InterruptedException e) {
            System.err.println("icon.icns not made (iconutil is macOS only): " + e.getMessage());
        }

        // Windows: PNG entries.
        int[] sizes = {16, 32, 48, 256};
        byte[][] images = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) images[i] = png(render(sizes[i], sizes[i]));
        Files.write(dir.resolve("icon.ico"), ico(sizes, images));
    }

    /** The icon [pixels] wide, drawn to be seen at [points] (the size before a Retina @2x). */
    static BufferedImage render(int pixels, int points) {
        BufferedImage image = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        double inset = pixels * CLEAR;
        double tile = pixels - 2 * inset;
        double arc = 2 * RADIUS * tile;
        RoundRectangle2D shape = new RoundRectangle2D.Double(inset, inset, tile, tile, arc, arc);
        // linear-gradient(160deg, TOP, BOTTOM): from near the top, slightly left, to the bottom.
        double dx = Math.sin(Math.toRadians(160)) * tile / 2, dy = -Math.cos(Math.toRadians(160)) * tile / 2;
        double c = pixels / 2.0;
        g.setPaint(new GradientPaint((float) (c - dx), (float) (c - dy), TOP, (float) (c + dx), (float) (c + dy), BOTTOM));
        g.fill(shape);
        // The design's 1px border on a 128 tile.
        double tilePoints = tile * points / pixels;
        double border = Math.max(1, tilePoints / 128.0) * pixels / points;
        if (points >= 32) {
            g.setColor(BORDER);
            g.setStroke(new BasicStroke((float) border));
            double h = border / 2;
            g.draw(new RoundRectangle2D.Double(inset + h, inset + h, tile - border, tile - border, arc - border, arc - border));
        }

        // The mark on its 64-unit grid, centred, MARK of the tile.
        double markPoints = points * (1 - 2 * CLEAR) * MARK;
        double scale = tile * MARK / 64;
        AffineTransform at = new AffineTransform();
        at.translate(c - 32 * scale, c - 32 * scale);
        at.scale(scale, scale);
        g.transform(at);

        float sheet = sheetStroke(markPoints), guide = sheet * 2.11f / 3.4f;
        g.setColor(INK);
        g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, 0.65f));
        g.setStroke(new BasicStroke(guide, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(12, 11, 12, 53));

        g.setStroke(new BasicStroke(sheet, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        AffineTransform straight = g.getTransform();
        g.rotate(Math.toRadians(-7), 37, 17);
        g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, 0.6f));
        g.draw(new RoundRectangle2D.Double(20, 13, 34, 8, 4, 4));
        g.setTransform(straight);
        g.setComposite(java.awt.AlphaComposite.SrcOver);
        g.draw(new RoundRectangle2D.Double(18, 28, 36, 8, 4, 4));
        g.draw(new RoundRectangle2D.Double(18, 43, 36, 8, 4, 4));
        g.dispose();
        return image;
    }

    /** The sheets' stroke on the 64 grid, by how big the mark is seen: the design's 3.4 from 40pt up, 5.98 at 20pt, 7 at 10pt and less. */
    static float sheetStroke(double markPoints) {
        if (markPoints >= 40) return 3.4f;
        if (markPoints >= 20) return (float) (5.98 + (3.4 - 5.98) * (markPoints - 20) / 20);
        if (markPoints >= 10) return (float) (7 + (5.98 - 7) * (markPoints - 10) / 10);
        return 7f;
    }

    static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    static void write(BufferedImage image, Path file) throws IOException {
        Files.write(file, png(image));
    }

    /** An .ico file with PNG entries: a 6-byte header, a 16-byte directory entry each (little-endian), the images. */
    static byte[] ico(int[] sizes, byte[][] images) {
        int offset = 6 + 16 * sizes.length;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(offset + java.util.Arrays.stream(images).mapToInt(i -> i.length).sum())
            .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i] >= 256 ? 0 : sizes[i];
            b.put((byte) s).put((byte) s).put((byte) 0).put((byte) 0);
            b.putShort((short) 1).putShort((short) 32).putInt(images[i].length).putInt(offset);
            offset += images[i].length;
        }
        for (byte[] image : images) b.put(image);
        return b.array();
    }
}
