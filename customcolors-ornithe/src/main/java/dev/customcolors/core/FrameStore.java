package dev.customcolors.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The pictures of one animation, kept as small square pieces. Equal pieces are kept once, so a huge texture in which
 * only a corner moves costs little more than that corner, and a step only has to send the pieces that differ.
 */
public final class FrameStore {
    public static final int SIDE = 32;
    public final int width;
    public final int height;
    public final int across;
    public final int down;
    private final long limit;
    private final List<int[][]> frames = new ArrayList<int[][]>();
    private Map<Piece, int[]> known = new HashMap<Piece, int[]>();
    private long bytes;
    private int stride = 1;
    private int seen;

    /** {@code limit}: bytes the pieces may take; past it every other picture is left out. */
    public FrameStore(int width, int height, long limit) {
        this.width = width;
        this.height = height;
        this.limit = limit;
        this.across = (width + SIDE - 1) / SIDE;
        this.down = (height + SIDE - 1) / SIDE;
    }

    private static final class Piece {
        final int[] px;
        final int hash;

        Piece(int[] px) {
            this.px = px;
            this.hash = Arrays.hashCode(px);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Piece && ((Piece) o).hash == hash && Arrays.equals(((Piece) o).px, px);
        }
    }

    /** Adds the next picture, {@code width * height} ARGB pixels. */
    public void add(int[] argb) {
        int number = seen++;
        if (number % stride != 0) {
            return;
        }
        int[][] before = frames.isEmpty() ? null : frames.get(frames.size() - 1);
        int[][] now = new int[across * down][];
        for (int ty = 0; ty < down; ty++) {
            for (int tx = 0; tx < across; tx++) {
                int i = ty * across + tx;
                if (before != null && same(before[i], argb, tx, ty)) {
                    now[i] = before[i];
                    continue;
                }
                int w = pieceWidth(tx);
                int h = pieceHeight(ty);
                int[] px = new int[w * h];
                for (int y = 0; y < h; y++) {
                    System.arraycopy(argb, (ty * SIDE + y) * width + tx * SIDE, px, y * w, w);
                }
                Piece piece = new Piece(px);
                int[] kept = known.get(piece);
                if (kept == null) {
                    known.put(piece, px);
                    kept = px;
                    bytes += px.length * 4L + 16;
                }
                now[i] = kept;
            }
        }
        frames.add(now);
        while (bytes > limit && frames.size() > 2) {
            thin();
        }
    }

    private boolean same(int[] piece, int[] argb, int tx, int ty) {
        int w = pieceWidth(tx);
        int h = pieceHeight(ty);
        for (int y = 0, i = 0; y < h; y++) {
            int o = (ty * SIDE + y) * width + tx * SIDE;
            for (int x = 0; x < w; x++) {
                if (piece[i++] != argb[o + x]) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Leaves out every other picture. */
    private void thin() {
        stride *= 2;
        List<int[][]> keep = new ArrayList<int[][]>();
        for (int i = 0; i < frames.size(); i += 2) {
            keep.add(frames.get(i));
        }
        frames.clear();
        frames.addAll(keep);
        known = new HashMap<Piece, int[]>();
        bytes = 0;
        for (int[][] f : frames) {
            for (int i = 0; i < f.length; i++) {
                Piece piece = new Piece(f[i]);
                if (known.put(piece, f[i]) == null) {
                    bytes += f[i].length * 4L + 16;
                }
            }
        }
    }

    /** Call when the last picture is in. */
    public void done() {
        known = null;
    }

    public int pieceWidth(int tx) {
        return Math.min(SIDE, width - tx * SIDE);
    }

    public int pieceHeight(int ty) {
        return Math.min(SIDE, height - ty * SIDE);
    }

    /** Pictures added so far (also those left out). */
    public int count() {
        return seen;
    }

    public long bytes() {
        return bytes;
    }

    /** The kept picture that stands for picture {@code number}. */
    public int kept(int number) {
        return Math.min(number / stride, frames.size() - 1);
    }

    public int[] piece(int kept, int index) {
        return frames.get(kept)[index];
    }

    /** Receives the areas that have to be drawn anew; x, y, w and h count pieces. */
    public interface Area {
        void area(int x, int y, int w, int h);
    }

    /** The areas in which picture {@code to} differs from {@code from} (-1: everything); returns how many. */
    public int differences(int from, int to, Area area) {
        if (from < 0) {
            area.area(0, 0, across, down);
            return 1;
        }
        if (from == to) {
            return 0;
        }
        int[][] a = frames.get(from);
        int[][] b = frames.get(to);
        boolean[] open = new boolean[across * down];
        for (int i = 0; i < open.length; i++) {
            open[i] = a[i] != b[i];
        }
        int found = 0;
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                if (!open[y * across + x]) {
                    continue;
                }
                int w = 1;
                while (x + w < across && open[y * across + x + w]) {
                    w++;
                }
                int h = 1;
                while (y + h < down && row(open, x, y + h, w)) {
                    h++;
                }
                for (int r = 0; r < h; r++) {
                    Arrays.fill(open, (y + r) * across + x, (y + r) * across + x + w, false);
                }
                area.area(x, y, w, h);
                found++;
                x += w - 1;
            }
        }
        return found;
    }

    private boolean row(boolean[] open, int x, int y, int w) {
        for (int i = 0; i < w; i++) {
            if (!open[y * across + x + i]) {
                return false;
            }
        }
        return true;
    }

    /** One row of pixels of a picture, from piece column {@code tx} over {@code w} pieces. */
    public void line(int kept, int tx, int w, int y, java.nio.IntBuffer out) {
        int[][] f = frames.get(kept);
        int ty = y / SIDE;
        int in = y % SIDE;
        for (int i = tx; i < tx + w; i++) {
            int n = pieceWidth(i);
            out.put(f[ty * across + i], in * n, n);
        }
    }

    /** Cuts a vertical strip into pictures of the animated area, reading only one picture at a time. */
    public static FrameStore of(RowReader strip, int w, int h, long limit) {
        int sw = strip.width;
        int frameHeight = Math.max(1, (int) Math.round((double) sw * h / w));
        int count = strip.height / frameHeight;
        if (count < 1) {
            count = 1;
            frameHeight = strip.height;
        }
        FrameStore out = new FrameStore(w, h, limit);
        int[] rows = new int[sw * frameHeight];
        boolean fits = sw == w && frameHeight == h;
        for (int i = 0; i < count; i++) {
            strip.read(rows, frameHeight);
            if (fits) {
                for (int k = 0; k < rows.length; k++) {
                    if (rows[k] >>> 24 == 0) {
                        rows[k] = 0;
                    }
                }
                out.add(rows);
            } else {
                out.add(FrameCutter.fit(rows, sw, 0, sw, frameHeight, w, h));
            }
        }
        out.done();
        return out;
    }
}
