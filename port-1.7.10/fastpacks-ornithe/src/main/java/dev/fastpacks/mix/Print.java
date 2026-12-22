package dev.fastpacks.mix;

import java.util.Arrays;

/**
 * The fingerprint of one picture (or of a slot's rectangles in a sheet). Two pictures get the same numbers when they show
 * the same thing: colour under fully transparent pixels is ignored and a picture that is only an enlarged small one is
 * reduced to the small one first. The coarse colours find pictures that differ by a little re-saving noise; those are then
 * compared pixel by pixel.
 */
final class Print {
    /** How far a channel may be off in a picture that was only saved again. */
    static final int TOLERANCE = 3;
    /** Lossy tools leave larger errors in a few places; those pass when the average stays below one step. */
    private static final int ROUGH = 8;
    /** The crosshair's inverting hardly changes anything below this brightness. */
    private static final int FAINT = 16;
    /** A file that is no usable picture; remembered so it is not read again and again. */
    static final Print BROKEN = new Print(0, 0, 0, 0, 0, 0, new byte[0]);

    final long a, b;
    /** Size after the reduction. */
    final int width, height;
    /** Size of the whole file. */
    final int fileWidth, fileHeight;
    final byte[] coarse;

    Print(long a, long b, int width, int height, int fileWidth, int fileHeight, byte[] coarse) {
        this.a = a;
        this.b = b;
        this.width = width;
        this.height = height;
        this.fileWidth = fileWidth;
        this.fileHeight = fileHeight;
        this.coarse = coarse;
    }

    boolean usable() {
        return width > 0;
    }

    boolean same(Print o) {
        return a == o.a && b == o.b && width == o.width && height == o.height;
    }

    /** False when the coarse colours already prove that the two differ by more than re-saving. */
    boolean maybeClose(Print o) {
        if (coarse.length == 0 || o.coarse.length == 0 || !(width < o.width ? steps(o.width, o.height, width, height) : steps(width, height, o.width, o.height))) return false;
        byte[] c = coarse.length > o.coarse.length ? halve(coarse) : coarse, d = o.coarse.length > coarse.length ? halve(o.coarse) : o.coarse;
        // cells of a small picture that does not divide evenly cover other places than those of the large one
        int off = width != o.width && (Math.min(width, o.width) % 4 | Math.min(height, o.height) % 4) != 0 ? 32 : TOLERANCE + 1;
        for (int i = 0; i < c.length; i++) if (Math.abs((c[i] & 255) - (d[i] & 255)) > off) return false;
        return true;
    }

    /** Whether the first size is a whole number of times the second; a picture of a few pixels proves nothing. */
    private static boolean steps(int w, int h, int sw, int sh) {
        return w == sw && h == sh || sw * sh >= 64 && w % sw == 0 && (long) w * sh == (long) h * sw;
    }

    /** The coarse colours of a large picture as a small one has them. */
    private static byte[] halve(byte[] fine) {
        byte[] out = new byte[fine.length / 4];
        for (int cell = 0; cell < 16; cell++) for (int c = 0; c < 4; c++) {
            int at = cell / 4 * 16 + cell % 4 * 2, sum = 0;
            for (int k = 0; k < 4; k++) sum += fine[(at + k / 2 * 8 + k % 2) * 4 + c] & 255;
            out[cell * 4 + c] = (byte) (sum / 4);
        }
        return out;
    }

    /** For files that are not pictures: only the exact contents count. */
    static Print ofBytes(byte[] data) {
        return new Print(Hash.of(data), Hash.mix(data.length, Arrays.hashCode(data)), 1, 1, 0, 0, new byte[0]);
    }

    static Print of(Png whole, Slot slot) {
        return hash(reduce(cut(whole, slot)), whole.width, whole.height);
    }

    private static Print hash(Png p, int fileWidth, int fileHeight) {
        long a = Hash.mix(p.width, p.height), b = Hash.mix(p.height, 77);
        for (int v : p.argb) {
            a = (a ^ v) * 0x9E3779B97F4A7C15L;
            a ^= a >>> 31;
            b = (Long.rotateLeft(b, 7) + v) * 0xD6E8FEB86659FD93L;
        }
        return new Print(a, b ^ b >>> 29, p.width, p.height, fileWidth, fileHeight, coarse(p));
    }

    /**
     * The fingerprint of a sky picture, taken from its small version: skies are the largest pictures there are, and two
     * copies in different sizes show the same sky.
     */
    static Print ofSmall(Png small, int fileWidth, int fileHeight) {
        return hash(small, fileWidth, fileHeight);
    }

    /** What the player sees of a slot; without a slot the whole picture. */
    static Png cut(Png whole, Slot slot) {
        if (slot == null) return whole;
        Png p = cut(whole, slot.view);
        return slot.inverts() ? inverting(p) : p;
    }

    /**
     * The crosshair as it shows: inverting by black changes nothing, however solid the black is, so only opacity times
     * brightness counts. Packs have the same crosshair on black as well as on nothing.
     */
    static Png inverting(Png p) {
        int[] out = new int[p.argb.length];
        for (int i = 0; i < out.length; i++) {
            int v = p.argb[i], a = v >>> 24, r = (v >> 16 & 255) * a / 255, g = (v >> 8 & 255) * a / 255, b = (v & 255) * a / 255;
            if (Math.max(r, Math.max(g, b)) > FAINT) out[i] = 0xFF000000 | r << 16 | g << 8 | b;
        }
        return new Png(p.width, p.height, out);
    }

    /** The rectangles under each other, or the whole picture. */
    private static Png cut(Png whole, int[][] rects) {
        if (rects == null) return whole;
        int w = 0, h = 0;
        int[][] px = new int[rects.length][];
        for (int i = 0; i < rects.length; i++) {
            px[i] = pixels(rects[i], whole.width, whole.height);
            w = Math.max(w, px[i][2]);
            h += px[i][3];
        }
        if (w < 1 || h < 1) return new Png(1, 1, new int[1]);
        int[] out = new int[w * h];
        int y = 0;
        for (int[] r : px) for (int row = 0; row < r[3]; row++, y++) System.arraycopy(whole.argb, (r[1] + row) * whole.width + r[0], out, y * w, r[2]);
        return new Png(w, h, out);
    }

    /** A rectangle of the 256x256 sheet in the pixels of a sheet of the given size. */
    static int[] pixels(int[] rect, int sheetWidth, int sheetHeight) {
        int x0 = scale(rect[0], sheetWidth), y0 = scale(rect[1], sheetHeight);
        return new int[] {x0, y0, scale(rect[0] + rect[2], sheetWidth) - x0, scale(rect[1] + rect[3], sheetHeight) - y0};
    }

    private static int scale(int v, int size) {
        return Math.min(size, (int) (((long) v * size + 128) / 256));
    }

    /** Clears hidden colour and undoes exact enlarging. */
    static Png reduce(Png p) {
        int w = p.width, h = p.height;
        int[] s = p.argb;
        int k = gcd(w, h);
        boolean flat = true;
        int first = s[0] >>> 24 == 0 ? 0 : s[0];
        for (int y = 0; y < h && (k > 1 || flat); y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int v = s[row + x];
                if (v >>> 24 == 0) v = 0;
                if (flat && v != first) flat = false;
                if (k > 1 && x > 0 && x % k != 0 && differ(v, s[row + x - 1])) k = gcd(k, x);
                if (k > 1 && y > 0 && y % k != 0 && differ(v, s[row + x - w])) k = gcd(k, y);
            }
        }
        if (flat) return new Png(1, 1, new int[] {first});
        int rw = w / k, rh = h / k;
        int[] out = new int[rw * rh];
        for (int y = 0; y < rh; y++) for (int x = 0; x < rw; x++) {
            int v = s[y * k * w + x * k];
            out[y * rw + x] = v >>> 24 == 0 ? 0 : v;
        }
        return new Png(rw, rh, out);
    }

    private static boolean differ(int v, int w) {
        return v != w && (v >>> 24 | w >>> 24) != 0;
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = a % b;
            a = b;
            b = t;
        }
        return a;
    }

    private static byte[] coarse(Png p) {
        // large pictures are costly to compare and often mostly empty, so they get finer cells
        int grid = p.width * p.height > 4096 ? 8 : 4;
        byte[] out = new byte[grid * grid * 4];
        for (int cell = 0; cell < grid * grid; cell++) {
            int cx = cell % grid, cy = cell / grid;
            // the first pixel whose share of the grid is this cell
            int x0 = (cx * p.width + grid - 1) / grid, x1 = ((cx + 1) * p.width + grid - 1) / grid;
            int y0 = (cy * p.height + grid - 1) / grid, y1 = ((cy + 1) * p.height + grid - 1) / grid;
            long count = (long) (x1 - x0) * (y1 - y0), a = 0, r = 0, g = 0, b = 0;
            if (count == 0) continue;
            for (int y = y0; y < y1; y++) for (int i = y * p.width + x0, end = y * p.width + x1; i < end; i++) {
                int v = p.argb[i], al = v >>> 24;
                a += al;
                r += (v >> 16 & 255) * al;
                g += (v >> 8 & 255) * al;
                b += (v & 255) * al;
            }
            out[cell * 4] = (byte) (a / count);
            out[cell * 4 + 1] = (byte) (r / 255 / count);
            out[cell * 4 + 2] = (byte) (g / 255 / count);
            out[cell * 4 + 3] = (byte) (b / 255 / count);
        }
        return out;
    }

    /** Whether two reduced pictures look the same but for re-saving noise or the size they were saved in: weighed by opacity, as they are drawn. */
    static boolean close(Png p, Png q) {
        if (p.width < q.width) return close(q, p);
        if (!steps(p.width, p.height, q.width, q.height)) return false;
        // the same drawing in a larger size: the larger copy will stand for both
        if (p.width != q.width) p = Previews.shrink(p, q.width, q.height);
        long sum = 0;
        boolean fine = true;
        for (int i = 0; i < p.argb.length; i++) {
            int v = p.argb[i], w = q.argb[i];
            if (v == w) continue;
            int va = v >>> 24, wa = w >>> 24, most = Math.abs(va - wa) * 255;
            for (int s = 0; s < 24; s += 8) most = Math.max(most, Math.abs((v >> s & 255) * va - (w >> s & 255) * wa));
            if (most > ROUGH * 255 + 127) return false;
            fine &= most <= TOLERANCE * 255 + 127;
            sum += most;
        }
        return fine || sum <= p.argb.length * 255L;
    }
}
