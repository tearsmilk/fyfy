package me.tearsmilk.startyfy.motd;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;

/** A picture of the owner as the 64x64 icon of the server. */
final class IconFile {

    static final int SIZE = 64;
    private static final int MOST = 8192;
    /** Less solid than this is nothing the eye sees. */
    private static final int FAINT = 16;

    private IconFile() {}

    /** @throws IOException when Java cannot read it, for example WebP */
    static BufferedImage read(File file) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                throw new IOException("not a PNG, JPG, GIF or BMP");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                if (reader.getWidth(0) > MOST || reader.getHeight(0) > MOST) { // before it is unpacked into the memory
                    throw new IOException("larger than " + MOST + "x" + MOST);
                }
                return fit(reader.read(0));
            } finally {
                reader.dispose();
            }
        } catch (RuntimeException e) { // damaged files make the readers throw all sorts of things
            throw new IOException("damaged: " + e, e);
        }
    }

    /** The picture without its empty margins, whole and in the middle of a square; what is left over stays see-through. */
    static BufferedImage fit(BufferedImage given) {
        BufferedImage now = crop(given);
        double scale = Math.min(SIZE / (double) now.getWidth(), SIZE / (double) now.getHeight());
        int width = Math.max(1, (int) Math.round(now.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(now.getHeight() * scale));
        // in halves: a big step at once looks only at a few of the pixels
        while (now.getWidth() / 2 >= width && now.getHeight() / 2 >= height && now.getWidth() > 2 && now.getHeight() > 2) {
            now = draw(now, now.getWidth() / 2, now.getHeight() / 2, now.getWidth() / 2, now.getHeight() / 2);
        }
        now = draw(now, width, height, SIZE, SIZE);
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB); // what a PNG file wants
        out.setRGB(0, 0, SIZE, SIZE, now.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE), 0, SIZE);
        return out;
    }

    private static BufferedImage crop(BufferedImage given) {
        if (!given.getColorModel().hasAlpha()) {
            return given;
        }
        int left = given.getWidth();
        int top = given.getHeight();
        int right = -1;
        int bottom = -1;
        int[] row = new int[given.getWidth()];
        for (int y = 0; y < given.getHeight(); y++) {
            given.getRGB(0, y, row.length, 1, row, 0, row.length);
            for (int x = 0; x < row.length; x++) {
                if (row[x] >>> 24 >= FAINT) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = y;
                }
            }
        }
        return right < 0 ? given : given.getSubimage(left, top, right - left + 1, bottom - top + 1);
    }

    private static BufferedImage draw(BufferedImage from, int width, int height, int canvasWidth, int canvasHeight) {
        // colours weighed by how solid they are, otherwise see-through edges get a dark rim
        BufferedImage out = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(from, (canvasWidth - width) / 2, (canvasHeight - height) / 2, width, height, null);
        g.dispose();
        return out;
    }
}
