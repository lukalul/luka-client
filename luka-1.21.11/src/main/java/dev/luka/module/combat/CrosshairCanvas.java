package dev.luka.module.combat;

import java.util.Arrays;

/**
 * A crosshair painted by hand on a square, odd-sized grid of on/off cells (1.8.9's "Custom (canvas)"). Saved in the config
 * as text: {@code "<size>:<hex>"}, the cells row by row from the top left, four cells per hex digit, highest bit first, the
 * last digit padded with zeros. Example: a 15x15 canvas is "15:" plus 57 hex digits.
 */
final class CrosshairCanvas {
    /** Canvas sizes the editor offers; odd so there is a middle cell. */
    static final int[] SIZES = {11, 15, 21};
    static final int MIN_SIZE = 3;
    static final int MAX_SIZE = 63;
    /** A plain cross, 4 cells each way with a 1 cell gap. */
    static final String DEFAULT = defaultText();

    final int size;
    final boolean[] cells;

    CrosshairCanvas(int size) {
        this.size = size;
        this.cells = new boolean[size * size];
    }

    CrosshairCanvas copy() {
        CrosshairCanvas c = new CrosshairCanvas(size);
        System.arraycopy(cells, 0, c.cells, 0, cells.length);
        return c;
    }

    boolean get(int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && cells[y * size + x];
    }

    void set(int x, int y, boolean on) {
        if (x >= 0 && y >= 0 && x < size && y < size) cells[y * size + x] = on;
    }

    int middle() {
        return size / 2;
    }

    void clear() {
        Arrays.fill(cells, false);
    }

    /** Makes the left and right halves match: every cell is also set on its mirror side. */
    void mirrorLeftRight() {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (get(x, y)) set(size - 1 - x, y, true);
            }
        }
    }

    /** Makes the top and bottom halves match. */
    void mirrorUpDown() {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (get(x, y)) set(x, size - 1 - y, true);
            }
        }
    }

    /** The same drawing on another size, kept centred; cells that no longer fit are dropped. */
    CrosshairCanvas resized(int newSize) {
        CrosshairCanvas c = new CrosshairCanvas(newSize);
        int shift = (newSize - size) / 2;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (get(x, y)) c.set(x + shift, y + shift, true);
            }
        }
        return c;
    }

    String encode() {
        StringBuilder out = new StringBuilder(size + ":");
        for (int i = 0; i < cells.length; i += 4) {
            int digit = 0;
            for (int b = 0; b < 4; b++) {
                digit <<= 1;
                if (i + b < cells.length && cells[i + b]) digit |= 1;
            }
            out.append(Character.forDigit(digit, 16));
        }
        return out.toString();
    }

    /** Reads a saved canvas; anything unreadable gives the default cross so the crosshair never disappears by accident. */
    static CrosshairCanvas decode(String text) {
        CrosshairCanvas c = tryDecode(text);
        return c != null ? c : tryDecode(DEFAULT);
    }

    private static CrosshairCanvas tryDecode(String text) {
        if (text == null) return null;
        int colon = text.indexOf(':');
        if (colon <= 0) return null;
        int size;
        try {
            size = Integer.parseInt(text.substring(0, colon).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (size < MIN_SIZE || size > MAX_SIZE || size % 2 == 0) return null;
        CrosshairCanvas c = new CrosshairCanvas(size);
        String hex = text.substring(colon + 1).trim();
        for (int d = 0; d < hex.length(); d++) {
            int digit = Character.digit(hex.charAt(d), 16);
            if (digit < 0) return null;
            for (int b = 0; b < 4; b++) {
                int i = d * 4 + b;
                if (i < c.cells.length && (digit >> (3 - b) & 1) != 0) c.cells[i] = true;
            }
        }
        return c;
    }

    private static String defaultText() {
        CrosshairCanvas c = new CrosshairCanvas(15);
        int m = c.middle();
        for (int d = 2; d <= 5; d++) {
            c.set(m + d, m, true);
            c.set(m - d, m, true);
            c.set(m, m + d, true);
            c.set(m, m - d, true);
        }
        return c.encode();
    }
}
