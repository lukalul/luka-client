package dev.fastpacks.mix;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Reads and writes PNG pictures as plain ARGB numbers. The general image library needs two to three times the memory and
 * keeps global state; packs also contain files with wrong sizes and cut-off data, which here end in an IOException before
 * anything large is allocated. Colours come out as the game sees them, including its brighter reading of 8-bit grey files.
 */
public final class Png {
    /** The most pixels a picture may have (a sky of 6144x4096 fits). */
    static final int MAX_PIXELS = 26 << 20;
    private static final int MAX_SIDE = 16384;
    private static final long SIGNATURE = 0x89504E470D0A1A0AL;
    private static final int[] GREY = new int[256];

    static {
        // the game's image library takes 8-bit grey as linear light and turns it into screen colours
        for (int i = 0; i < 256; i++) {
            double v = i / 255.0;
            GREY[i] = (int) Math.round((v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055) * 255);
        }
    }

    public final int width, height;
    public final int[] argb;

    Png(int width, int height, int[] argb) {
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    private static int int32(byte[] d, int at) {
        return (d[at] & 255) << 24 | (d[at + 1] & 255) << 16 | (d[at + 2] & 255) << 8 | d[at + 3] & 255;
    }

    /** Width and height from the header alone, or null when the file is not a usable PNG. */
    static int[] size(byte[] d) {
        if (d.length < 33 || ((long) int32(d, 0) << 32 | int32(d, 4) & 0xFFFFFFFFL) != SIGNATURE || int32(d, 12) != 0x49484452) return null;
        int w = int32(d, 16), h = int32(d, 20);
        return w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS ? null : new int[] {w, h};
    }

    public static Png read(byte[] d) throws IOException {
        return read(d, null);
    }

    /** Gathers a picture row by row, so its full size never has to fit into memory. */
    private static final class Shrink {
        final int cols, rows, width, height;
        final int[] x0;
        final int[] a, r, g, b;
        final int[] out;
        int row, lines;

        Shrink(int width, int height, int cols, int rows) {
            this.width = width;
            this.height = height;
            this.cols = cols;
            this.rows = rows;
            x0 = new int[cols + 1];
            for (int i = 0; i <= cols; i++) x0[i] = (int) ((long) i * width / cols);
            a = new int[cols];
            r = new int[cols];
            g = new int[cols];
            b = new int[cols];
            out = new int[cols * rows];
        }

        void add(int y, int[] line) {
            for (int c = 0; c < cols; c++) {
                int sa = 0, sr = 0, sg = 0, sb = 0;
                for (int x = x0[c], end = x0[c + 1]; x < end; x++) {
                    int v = line[x], al = v >>> 24;
                    sa += al;
                    sr += (v >> 16 & 255) * al;
                    sg += (v >> 8 & 255) * al;
                    sb += (v & 255) * al;
                }
                a[c] += sa;
                r[c] += sr;
                g[c] += sg;
                b[c] += sb;
            }
            end(y);
        }

        /** The same straight from an unfiltered line of 8-bit colours, which nearly all skies are. */
        void add(int y, byte[] s, boolean alpha) {
            int i = 1;
            for (int c = 0; c < cols; c++) {
                int sa = 0, sr = 0, sg = 0, sb = 0, n = x0[c + 1] - x0[c];
                if (alpha) for (int end = i + n * 4; i < end; i += 4) {
                    int al = s[i + 3] & 255;
                    sa += al;
                    sr += (s[i] & 255) * al;
                    sg += (s[i + 1] & 255) * al;
                    sb += (s[i + 2] & 255) * al;
                } else {
                    for (int end = i + n * 3; i < end; i += 3) {
                        sr += s[i] & 255;
                        sg += s[i + 1] & 255;
                        sb += s[i + 2] & 255;
                    }
                    sa = n * 255;
                    sr *= 255;
                    sg *= 255;
                    sb *= 255;
                }
                a[c] += sa;
                r[c] += sr;
                g[c] += sg;
                b[c] += sb;
            }
            end(y);
        }

        private void end(int y) {
            lines++;
            if (y + 1 < (int) ((long) (row + 1) * height / rows)) return;
            for (int c = 0; c < cols; c++) {
                int n = lines * (x0[c + 1] - x0[c]), al = a[c];
                out[row * cols + c] = al < n ? 0 : al / n << 24 | r[c] / al << 16 | g[c] / al << 8 | b[c] / al;
                a[c] = r[c] = g[c] = b[c] = 0;
            }
            row++;
            lines = 0;
        }
    }

    /** The picture averaged down to exactly this size while it is unpacked; null when it is no larger than that. */
    static Png shrunk(byte[] d, int cols, int rows) throws IOException {
        int[] size = size(d);
        if (size == null) throw new IOException("not a usable PNG");
        // interlaced files do not come row by row; larger cells than this would overflow the sums
        if (size[0] < cols || size[1] < rows || d[28] != 0 || ((long) size[0] / cols + 1) * (size[1] / rows + 1) > 30000) return null;
        Shrink s = new Shrink(size[0], size[1], cols, rows);
        read(d, s);
        return new Png(cols, rows, s.out);
    }

    private static Png read(byte[] d, Shrink small) throws IOException {
        int[] size = size(d);
        if (size == null) throw new IOException("not a usable PNG");
        int w = size[0], h = size[1], depth = d[24], type = d[25], interlace = d[28];
        int channels = type == 0 || type == 3 ? 1 : type == 2 ? 3 : type == 4 ? 2 : type == 6 ? 4 : 0;
        boolean depthOk = depth == 8 || depth == 16 && type != 3 || (depth == 1 || depth == 2 || depth == 4) && channels == 1;
        if (channels == 0 || !depthOk || d[26] != 0 || d[27] != 0 || interlace < 0 || interlace > 1) throw new IOException("unknown PNG kind");
        int[] palette = null;
        byte[] trns = null;
        Inflater inflater = new Inflater();
        try {
            int at = 33;
            int bits = channels * depth, step = Math.max(1, bits / 8);
            int[] out = null;
            Rows rows = new Rows(d, inflater);
            // chunks before the picture data
            while (true) {
                if (at + 12 > d.length) throw new IOException("no picture data");
                int len = int32(d, at), kind = int32(d, at + 4);
                if (len < 0 || len > d.length - at - 8) {
                    if (kind != 0x49444154) throw new IOException("cut off");
                    len = d.length - at - 8;
                }
                if (kind == 0x49444154) break;
                if (kind == 0x504C5445) {
                    palette = new int[Math.min(256, len / 3)];
                    for (int i = 0; i < palette.length; i++)
                        palette[i] = 0xFF000000 | (d[at + 8 + i * 3] & 255) << 16 | (d[at + 9 + i * 3] & 255) << 8 | d[at + 10 + i * 3] & 255;
                } else if (kind == 0x74524E53) {
                    trns = new byte[Math.min(len, 256)];
                    System.arraycopy(d, at + 8, trns, 0, trns.length);
                }
                at += len + 12;
            }
            if (type == 3) {
                if (palette == null) throw new IOException("no palette");
                if (trns != null) for (int i = 0; i < Math.min(trns.length, palette.length); i++) palette[i] = palette[i] & 0xFFFFFF | (trns[i] & 255) << 24;
            }
            int clear = -1, clearG = 0, clearB = 0;
            if (trns != null && type == 0 && trns.length >= 2) clear = (trns[0] & 255) << 8 | trns[1] & 255;
            if (trns != null && type == 2 && trns.length >= 6) {
                clear = (trns[0] & 255) << 8 | trns[1] & 255;
                clearG = (trns[2] & 255) << 8 | trns[3] & 255;
                clearB = (trns[4] & 255) << 8 | trns[5] & 255;
            }
            rows.chunk(at);
            // one row must really unpack before room for the whole picture is made
            int[][] passes = interlace == 0 ? new int[][] {{0, 0, 1, 1}}
                    : new int[][] {{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4}, {0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}};
            for (int[] p : passes) {
                int pw = (w - p[0] + p[2] - 1) / p[2], ph = (h - p[1] + p[3] - 1) / p[3];
                if (pw <= 0 || ph <= 0) continue;
                int bytes = (int) (((long) pw * bits + 7) / 8);
                byte[] line = new byte[bytes + 1], above = new byte[bytes + 1];
                for (int y = 0; y < ph; y++) {
                    rows.fill(line);
                    if (out == null) out = new int[small == null ? w * h : w];
                    unfilter(line, above, step);
                    int target = small != null ? 0 : (p[1] + y * p[3]) * w + p[0];
                    if (small != null && depth == 8 && (type == 6 || type == 2 && clear < 0)) small.add(y, line, type == 6);
                    else {
                        row(line, pw, type, depth, palette, clear, clearG, clearB, out, target, p[2]);
                        if (small != null) small.add(y, out);
                    }
                    byte[] t = above;
                    above = line;
                    line = t;
                }
            }
            return small != null ? null : new Png(w, h, out);
        } catch (DataFormatException e) {
            throw new IOException("damaged PNG", e);
        } finally {
            inflater.end();
        }
    }

    /** Unpacks the picture data, which may be spread over many chunks. */
    private static final class Rows {
        private final byte[] d;
        private final Inflater inflater;
        private int next;

        Rows(byte[] d, Inflater inflater) {
            this.d = d;
            this.inflater = inflater;
        }

        void chunk(int at) {
            int len = Math.min(int32(d, at) < 0 ? Integer.MAX_VALUE : int32(d, at), d.length - at - 8);
            inflater.setInput(d, at + 8, len);
            next = at + 8 + len + 4;
        }

        void fill(byte[] line) throws IOException, DataFormatException {
            int done = 0;
            while (done < line.length) {
                int n = inflater.inflate(line, done, line.length - done);
                done += n;
                if (n > 0) continue;
                if (inflater.finished() || inflater.needsDictionary() || next + 8 > d.length || int32(d, next + 4) != 0x49444154) throw new IOException("cut off");
                chunk(next);
            }
        }
    }

    private static void unfilter(byte[] line, byte[] above, int step) throws IOException {
        int n = line.length;
        switch (line[0]) {
            case 0: break;
            case 1:
                for (int i = step + 1; i < n; i++) line[i] += line[i - step];
                break;
            case 2:
                for (int i = 1; i < n; i++) line[i] += above[i];
                break;
            case 3:
                for (int i = 1; i < n; i++) line[i] += ((i > step ? line[i - step] & 255 : 0) + (above[i] & 255)) >> 1;
                break;
            case 4:
                for (int i = 1; i < n; i++) {
                    int a = i > step ? line[i - step] & 255 : 0, b = above[i] & 255, c = i > step ? above[i - step] & 255 : 0;
                    int pa = Math.abs(b - c), pb = Math.abs(a - c), pc = Math.abs(a + b - 2 * c);
                    line[i] += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                }
                break;
            default: throw new IOException("damaged PNG");
        }
    }

    private static void row(byte[] s, int pw, int type, int depth, int[] palette, int clear, int clearG, int clearB, int[] out, int at, int gap) {
        if (depth < 8) {
            int mask = (1 << depth) - 1, scale = 255 / mask;
            for (int x = 0; x < pw; x++, at += gap) {
                int bit = x * depth, v = (s[1 + (bit >> 3)] & 255) >> (8 - depth - (bit & 7)) & mask;
                if (type == 3) out[at] = v < palette.length ? palette[v] : 0xFF000000;
                else out[at] = (v == clear ? 0 : 0xFF000000) | v * scale * 0x10101;
            }
            return;
        }
        int wide = depth == 16 ? 2 : 1;
        for (int x = 0, i = 1; x < pw; x++, at += gap) {
            switch (type) {
                case 0: {
                    int v = s[i] & 255, full = wide == 2 ? v << 8 | s[i + 1] & 255 : v;
                    out[at] = (full == clear ? 0 : 0xFF000000) | GREY[v] * 0x10101;
                    i += wide;
                    break;
                }
                case 2: {
                    int r = s[i] & 255, g = s[i + wide] & 255, b = s[i + 2 * wide] & 255;
                    boolean gone = clear >= 0 && (wide == 2
                            ? (r << 8 | s[i + 1] & 255) == clear && (g << 8 | s[i + 3] & 255) == clearG && (b << 8 | s[i + 5] & 255) == clearB
                            : r == clear && g == clearG && b == clearB);
                    out[at] = (gone ? 0 : 0xFF000000) | r << 16 | g << 8 | b;
                    i += 3 * wide;
                    break;
                }
                case 3: {
                    int v = s[i++] & 255;
                    out[at] = v < palette.length ? palette[v] : 0xFF000000;
                    break;
                }
                case 4:
                    out[at] = (s[i + wide] & 255) << 24 | GREY[s[i] & 255] * 0x10101;
                    i += 2 * wide;
                    break;
                default:
                    out[at] = (s[i + 3 * wide] & 255) << 24 | (s[i] & 255) << 16 | (s[i + wide] & 255) << 8 | s[i + 2 * wide] & 255;
                    i += 4 * wide;
            }
        }
    }

    /** A 32-bit PNG; the same pixels always give the same bytes. */
    static byte[] write(int w, int h, int[] argb) {
        return write(w, h, argb, 9);
    }

    static byte[] write(int w, int h, int[] argb, int level) {
        byte[] line = new byte[w * 4], above = new byte[w * 4];
        byte[][] tries = new byte[5][w * 4 + 1];
        Deflater deflater = new Deflater(level);
        ByteArrayOutputStream data = new ByteArrayOutputStream(w * h / 2 + 64);
        byte[] buffer = new byte[16384];
        for (int y = 0; y < h; y++) {
            for (int x = 0, i = 0; x < w; x++) {
                int p = argb[y * w + x];
                line[i++] = (byte) (p >> 16);
                line[i++] = (byte) (p >> 8);
                line[i++] = (byte) p;
                line[i++] = (byte) (p >>> 24);
            }
            int best = 0;
            long least = Long.MAX_VALUE;
            for (int f = 0; f < 5; f++) {
                byte[] t = tries[f];
                t[0] = (byte) f;
                long sum = 0;
                for (int i = 0; i < line.length; i++) {
                    int a = i >= 4 ? line[i - 4] & 255 : 0, b = above[i] & 255, c = i >= 4 ? above[i - 4] & 255 : 0, guess = 0;
                    if (f == 1) guess = a;
                    else if (f == 2) guess = b;
                    else if (f == 3) guess = a + b >> 1;
                    else if (f == 4) {
                        int pa = Math.abs(b - c), pb = Math.abs(a - c), pc = Math.abs(a + b - 2 * c);
                        guess = pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                    }
                    t[i + 1] = (byte) (line[i] - guess);
                    sum += Math.abs(t[i + 1]);
                }
                if (sum < least) {
                    least = sum;
                    best = f;
                }
            }
            deflater.setInput(tries[best]);
            while (!deflater.needsInput()) data.write(buffer, 0, deflater.deflate(buffer));
            byte[] t = above;
            above = line;
            line = t;
        }
        deflater.finish();
        while (!deflater.finished()) data.write(buffer, 0, deflater.deflate(buffer));
        deflater.end();
        try {
            ByteArrayOutputStream file = new ByteArrayOutputStream(data.size() + 64);
            DataOutputStream out = new DataOutputStream(file);
            out.writeLong(SIGNATURE);
            ByteArrayOutputStream head = new ByteArrayOutputStream(13);
            DataOutputStream ho = new DataOutputStream(head);
            ho.writeInt(w);
            ho.writeInt(h);
            ho.write(new byte[] {8, 6, 0, 0, 0});
            chunk(out, "IHDR", head.toByteArray());
            chunk(out, "IDAT", data.toByteArray());
            chunk(out, "IEND", new byte[0]);
            return file.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void chunk(DataOutputStream out, String kind, byte[] body) throws IOException {
        byte[] name = kind.getBytes("US-ASCII");
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(body);
        out.writeInt(body.length);
        out.write(name);
        out.write(body);
        out.writeInt((int) crc.getValue());
    }
}
