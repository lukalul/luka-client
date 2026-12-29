package dev.hcfopt;

import java.util.Arrays;
import java.util.List;

/**
 * Which sides of an item's pixels show: those of a solid pixel with an empty one (or the end of the picture) beside it.
 * Sides in a row are one run: 2 bits side (0 -x, 1 +x, 2 -y, 3 +y), 10 bits slice, 10 bits first and 10 bits last pixel
 * along it. Counted as the shape is drawn: x from the picture's right end to its left one, y from the bottom up.
 */
public final class ItemOutline {
    /** Alpha a pixel needs to be drawn (the game's alpha test is 0.1). */
    private static final int SOLID = 26;

    public final int width, height;
    public final int[] runs;
    /** Per run, whether it ends in an inner corner (another side starts there): 1 at its first pixel, 2 at its last. */
    public final byte[] inner;

    private ItemOutline(int width, int height, int[] runs, byte[] inner) {
        this.inner = inner;
        this.width = width;
        this.height = height;
        this.runs = runs;
    }

    /** Null when the pixels are not what is expected, or when the picture has no empty pixel and that is not wanted. */
    public static ItemOutline of(List<?> frames, int width, int height, boolean onlyWithHoles) {
        if (width < 1 || height < 1 || width > 1024 || height > 1024 || frames.isEmpty()) return null;
        int[][] pixels = new int[frames.size()][];
        for (int i = 0; i < pixels.length; i++) {
            Object frame = frames.get(i);
            pixels[i] = frame instanceof int[][] && ((int[][]) frame).length > 0 ? ((int[][]) frame)[0] : null;
            if (pixels[i] == null || pixels[i].length != width * height) return null;
        }
        if (onlyWithHoles) {
            boolean hole = false;
            for (int p : pixels[0]) if (p >>> 24 < SOLID) { hole = true; break; }
            if (!hole) return null;
        }
        int[] runs = new int[64];
        byte[] inner = new byte[64];
        int count = 0;
        for (int side = 0; side < 4; side++) {
            boolean columns = side < 2;
            int slices = columns ? width : height, length = columns ? height : width, step = (side & 1) == 0 ? -1 : 1;
            for (int slice = 0; slice < slices; slice++) {
                int first = -1;
                for (int along = 0; along <= length; along++) {
                    boolean shows = along < length && (columns ? shows(pixels, width, height, slice, along, step, 0)
                        : shows(pixels, width, height, along, slice, 0, step));
                    if (shows) {
                        if (first < 0) first = along;
                    } else if (first >= 0) {
                        if (count == runs.length) {
                            runs = Arrays.copyOf(runs, count * 2);
                            inner = Arrays.copyOf(inner, count * 2);
                        }
                        int beside = slice + step;
                        boolean low = columns ? solid(pixels, width, height, beside, first - 1) : solid(pixels, width, height, first - 1, beside);
                        boolean high = columns ? solid(pixels, width, height, beside, along) : solid(pixels, width, height, along, beside);
                        inner[count] = (byte) ((low ? 1 : 0) | (high ? 2 : 0));
                        runs[count++] = side << 30 | slice << 20 | first << 10 | along - 1;
                        first = -1;
                    }
                }
            }
        }
        // a picture full of specks: the plain slices are fewer
        return count > 4 * (width + height) ? null : new ItemOutline(width, height, Arrays.copyOf(runs, count), Arrays.copyOf(inner, count));
    }

    private static boolean solid(int[][] frames, int width, int height, int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) return false;
        int at = (height - 1 - y) * width + width - 1 - x;
        for (int[] pixels : frames) if (pixels[at] >>> 24 >= SOLID) return true;
        return false;
    }

    private static boolean shows(int[][] frames, int width, int height, int x, int y, int stepX, int stepY) {
        int nextX = x + stepX, nextY = y + stepY, at = (height - 1 - y) * width + width - 1 - x;
        boolean end = nextX < 0 || nextY < 0 || nextX >= width || nextY >= height;
        int next = end ? 0 : (height - 1 - nextY) * width + width - 1 - nextX;
        for (int[] pixels : frames) {
            if (pixels[at] >>> 24 >= SOLID && (end || pixels[next] >>> 24 < SOLID)) return true;
        }
        return false;
    }
}
