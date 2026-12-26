package dev.customcolors.core;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import javax.imageio.ImageIO;

/**
 * Reads the rows of a picture from top to bottom, a few at a time. Animation strips can be tens of thousands of rows
 * high: unpacked at once they need hundreds of megabytes. Ordinary PNG files (8 bits, not interlaced) are read row by
 * row; every other picture is decoded whole.
 */
public final class RowReader {
    public final int width;
    public final int height;
    private int next;

    // ordinary PNG
    private byte[] file;
    private int at;
    private int left;
    private Inflater inflater;
    private int kind;
    private int bpp;
    private int[] palette;
    private int key = -1;
    private byte[] row;
    private byte[] last;
    private final byte[] one = new byte[1];

    // anything else
    private BufferedImage whole;

    public RowReader(byte[] file) throws IOException {
        this.file = file;
        int[] size = size(file);
        if (size != null && header()) {
            width = size[0];
            height = size[1];
            row = new byte[width * bpp];
            last = new byte[width * bpp];
            inflater = new Inflater();
        } else {
            whole = ImageIO.read(new ByteArrayInputStream(file));
            this.file = null;
            if (whole == null) {
                throw new IOException("not a readable image");
            }
            width = whole.getWidth();
            height = whole.getHeight();
        }
    }

    /** Width and height of a PNG file, or null for any other file. */
    public static int[] size(byte[] f) {
        if (f.length < 33 || num(f, 0) != 0x89504E47 || num(f, 12) != 0x49484452) {
            return null;
        }
        int w = num(f, 16);
        int h = num(f, 20);
        return w > 0 && h > 0 && w <= 1 << 16 && h <= 1 << 24 ? new int[] {w, h} : null;
    }

    private static int num(byte[] f, int i) {
        return (f[i] & 255) << 24 | (f[i + 1] & 255) << 16 | (f[i + 2] & 255) << 8 | f[i + 3] & 255;
    }

    /** Reads everything before the pixels; false when this is not an ordinary PNG. */
    private boolean header() {
        kind = file[25];
        if (file[24] != 8 || file[28] != 0) {
            return false;
        }
        bpp = kind == 0 || kind == 3 ? 1 : kind == 4 ? 2 : kind == 2 ? 3 : kind == 6 ? 4 : 0;
        if (bpp == 0) {
            return false;
        }
        int i = 8;
        while (i + 12 <= file.length) {
            int n = num(file, i);
            int type = num(file, i + 4);
            if (n < 0 || n > file.length - i - 12) {
                return false;
            }
            int d = i + 8;
            if (type == 0x504C5445) { // PLTE
                palette = new int[256];
                for (int k = 0; k < 256; k++) {
                    palette[k] = 0xFF000000;
                }
                for (int k = 0; k < n / 3 && k < 256; k++) {
                    palette[k] = 0xFF000000 | (file[d + k * 3] & 255) << 16 | (file[d + k * 3 + 1] & 255) << 8 | file[d + k * 3 + 2] & 255;
                }
            } else if (type == 0x74524E53) { // tRNS
                if (kind == 3 && palette != null) {
                    for (int k = 0; k < n && k < 256; k++) {
                        palette[k] = palette[k] & 0xFFFFFF | (file[d + k] & 255) << 24;
                    }
                } else if (kind == 0 && n >= 2) {
                    key = (file[d + 1] & 255) * 0x10101;
                } else if (kind == 2 && n >= 6) {
                    key = (file[d + 1] & 255) << 16 | (file[d + 3] & 255) << 8 | file[d + 5] & 255;
                }
            } else if (type == 0x49444154) { // IDAT
                at = i;
                return kind != 3 || palette != null;
            }
            i += n + 12;
        }
        return false;
    }

    /** The next {@code rows} rows as ARGB pixels into {@code out}; rows past the end of a damaged file stay empty. */
    public void read(int[] out, int rows) {
        if (whole != null) {
            whole.getRGB(0, next, width, rows, out, 0, width);
            next += rows;
            return;
        }
        for (int y = 0; y < rows; y++) {
            int base = y * width;
            if (next < height && line()) {
                turn(out, base);
            } else {
                java.util.Arrays.fill(out, base, base + width, 0);
            }
            next++;
        }
    }

    private void turn(int[] out, int o) {
        byte[] r = row;
        for (int x = 0, i = 0; x < width; x++, i += bpp) {
            int p;
            if (kind == 6) {
                p = (r[i + 3] & 255) << 24 | (r[i] & 255) << 16 | (r[i + 1] & 255) << 8 | r[i + 2] & 255;
            } else if (kind == 2) {
                p = 0xFF000000 | (r[i] & 255) << 16 | (r[i + 1] & 255) << 8 | r[i + 2] & 255;
            } else if (kind == 3) {
                p = palette[r[i] & 255];
            } else {
                p = (r[i] & 255) * 0x10101 | (kind == 4 ? (r[i + 1] & 255) << 24 : 0xFF000000);
            }
            out[o + x] = key >= 0 && (p & 0xFFFFFF) == key ? 0 : p;
        }
    }

    /** Unpacks one row and undoes its filter. */
    private boolean line() {
        byte[] swap = last;
        last = row;
        row = swap;
        if (!fill(one, 1) || !fill(row, row.length)) {
            return false;
        }
        byte[] r = row;
        byte[] up = last;
        int n = r.length;
        switch (one[0]) {
            case 1:
                for (int i = bpp; i < n; i++) {
                    r[i] += r[i - bpp];
                }
                break;
            case 2:
                for (int i = 0; i < n; i++) {
                    r[i] += up[i];
                }
                break;
            case 3:
                for (int i = 0; i < n; i++) {
                    r[i] += (byte) (((i >= bpp ? r[i - bpp] & 255 : 0) + (up[i] & 255)) >> 1);
                }
                break;
            case 4:
                for (int i = 0; i < n; i++) {
                    int a = i >= bpp ? r[i - bpp] & 255 : 0;
                    int b = up[i] & 255;
                    int c = i >= bpp ? up[i - bpp] & 255 : 0;
                    int pa = Math.abs(b - c);
                    int pb = Math.abs(a - c);
                    int pc = Math.abs(a + b - 2 * c);
                    r[i] += (byte) (pa <= pb && pa <= pc ? a : pb <= pc ? b : c);
                }
                break;
            default:
                break;
        }
        return true;
    }

    private boolean fill(byte[] to, int n) {
        int got = 0;
        try {
            while (got < n) {
                int k = inflater.inflate(to, got, n - got);
                got += k;
                if (k == 0) {
                    if (inflater.finished() || inflater.needsDictionary() || !feed()) {
                        return false;
                    }
                }
            }
            return true;
        } catch (DataFormatException e) {
            return false;
        }
    }

    /** Hands the next pixel block of the file to the inflater. */
    private boolean feed() {
        if (!inflater.needsInput()) {
            return false;
        }
        while (at + 12 <= file.length) {
            int n = num(file, at);
            if (n < 0 || n > file.length - at - 12) {
                n = file.length - at - 12;
            }
            boolean pixels = num(file, at + 4) == 0x49444154;
            int d = at + 8;
            at += n + 12;
            if (pixels && n > 0) {
                inflater.setInput(file, d, n);
                return true;
            }
        }
        return false;
    }

    public void close() {
        if (inflater != null) {
            inflater.end();
        }
        file = null;
        whole = null;
    }
}
