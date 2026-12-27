package dev.customsky;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The player's own picture for the shader sky. Read on a thread of its own, and again when the file changes, so a drawing
 * can be worked on beside the game. Three kinds: one that goes all the way round (twice as wide as high), the six sides of
 * a box (three by two, the layout resource packs use), and any other picture, which hangs in front and mirrored behind.
 */
final class SkyPicture {
    static final int AROUND = 0, BOX = 1, DRAWING = 2;
    private static final Logger LOG = LogManager.getLogger("CustomSky");
    private static final long MOST_BYTES = 64L << 20, MOST_PIXELS = 160_000_000L;

    final int[] pixels;
    final int width, height, kind, number;
    /** Average colours: the highest row, the lowest row and the horizon, each as three numbers from 0 to 1. */
    final float[] top, low, level;

    private static volatile SkyPicture ready;
    private static volatile boolean busy;
    private static String askedFor = "";
    private static int count;

    private SkyPicture(BufferedImage image, int kind, int number) {
        width = image.getWidth();
        height = image.getHeight();
        pixels = image.getRGB(0, 0, width, height, null, 0, width);
        this.kind = kind;
        this.number = number;
        top = average(0, Math.max(1, height / 50));
        low = average(height - Math.max(1, height / 50), height);
        level = kind == DRAWING ? low : kind == AROUND ? average(height * 48 / 100, height * 52 / 100 + 1)
                : average(height * 73 / 100, height * 77 / 100 + 1);
    }

    /** The picture at this path once it is read; the one before until then; null when there is none. */
    static SkyPicture get(String path, String fit) {
        File file = new File(path);
        if (path.isEmpty() || !file.isFile()) {
            ready = null;
            askedFor = "";
            return null;
        }
        String wanted = path + '|' + fit + '|' + file.lastModified() + '|' + file.length();
        if (!busy && !wanted.equals(askedFor)) {
            askedFor = wanted;
            busy = true;
            int number = ++count;
            Thread reader = new Thread(() -> {
                try {
                    ready = read(file, fit, number);
                } catch (Throwable error) {
                    ready = null;
                    LOG.warn("The sky picture cannot be used: {}", error.toString());
                } finally {
                    busy = false;
                }
            }, "luka sky picture");
            reader.setDaemon(true);
            reader.setPriority(Thread.MIN_PRIORITY);
            reader.start();
        }
        return ready;
    }

    private static SkyPicture read(File file, String fit, int number) throws Exception {
        if (file.length() > MOST_BYTES) throw new java.io.IOException("the file is over 64 MB");
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new java.io.IOException("not a PNG or JPG picture");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 16 || h < 8 || (long) w * h > MOST_PIXELS) throw new java.io.IOException("too small or too big: " + w + " x " + h);
                boolean three = w * 2L == h * 3L;
                int kind = "around".equals(fit) ? AROUND : "box".equals(fit) ? BOX : "drawing".equals(fit) ? DRAWING
                        : Math.abs(w / (double) h - 2.0) < 0.03 ? AROUND : DRAWING;
                // no more pixels than the painted sky has
                int most = kind == AROUND ? 3072 : 2304, part = Math.max(1, w / most);
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(part, part, 0, 0);
                BufferedImage image = reader.read(0, param);
                if (three && "auto".equals(fit) && sixSides(image)) kind = BOX;
                int wide = Math.min(most, image.getWidth()), high = Math.max(8, (int) ((long) image.getHeight() * wide / image.getWidth()));
                if (kind == BOX) {
                    wide = wide / 3 * 3;
                    high = wide / 3 * 2;
                }
                high = Math.min(high, 4096);
                BufferedImage out = new BufferedImage(wide, high, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = out.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, 0, 0, wide, high, null);
                g.dispose();
                return new SkyPicture(out, kind, number);
            } finally {
                reader.dispose();
            }
        }
    }

    /** Whether the outer edges of the right-hand cells meet, as they do on a box and hardly ever on a photo. */
    private static boolean sixSides(BufferedImage image) {
        int cell = image.getWidth() / 3, high = image.getHeight() / 2;
        long off = 0;
        for (int y = 0; y < high; y++) {
            off += apart(image.getRGB(image.getWidth() - 1, high + y), image.getRGB(cell * 2, y));
            off += apart(image.getRGB(image.getWidth() - 1, y), image.getRGB(0, high + y));
        }
        return off / (high * 6.0) < 14.0;
    }

    private static int apart(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
    }

    private float[] average(int from, int to) {
        double r = 0.0, g = 0.0, b = 0.0;
        for (int i = from * width; i < to * width; i++) {
            r += pixels[i] >> 16 & 255;
            g += pixels[i] >> 8 & 255;
            b += pixels[i] & 255;
        }
        double all = (to - from) * (double) width * 255.0;
        return new float[] {(float) (r / all), (float) (g / all), (float) (b / all)};
    }
}
