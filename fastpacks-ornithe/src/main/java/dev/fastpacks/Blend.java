package dev.fastpacks;

/** Smaller versions of a picture, to the pixel as the game or our renderer makes them, but on any number of threads at once. */
final class Blend {
    /** The game's way with holes, and the renderer's (what shows more of itself counts more); SOLID: the game's way with a picture that has none. */
    static final int GAME = 1, WEIGHTED = 2, SOLID = 3;
    private static final float[] LIGHT = new float[256];
    /** Whether four of this give this again (rounding takes one off some). */
    private static final boolean[] SAME = new boolean[256];
    static {
        for (int i = 0; i < 256; i++) LIGHT[i] = (float) Math.pow(i / 255.0F, 2.2);
        for (int i = 0; i < 256; i++) SAME[i] = part(i, i, i, i, 0) == i;
    }

    private Blend() {}

    /** The picture itself and {@code levels} versions, each half as wide as the one before. */
    static int[][] smaller(int[] argb, int side, int levels, int way) {
        int[][] all = new int[levels + 1][];
        all[0] = argb;
        for (int level = 1; level <= levels; level++) {
            int[] from = all[level - 1], to = new int[from.length >> 2];
            int w = side >> level, h = w == 0 ? 0 : to.length / w, row = w * 2;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int at = 2 * (x + y * row);
                to[x + y * w] = way == SOLID ? solid(from[at], from[at + 1], from[at + row], from[at + 1 + row]) : one(from[at], from[at + 1], from[at + row], from[at + 1 + row], way == WEIGHTED);
            }
            all[level] = to;
        }
        return all;
    }

    /** Whether the game takes a picture for one with holes: it looks at the first few pixels only, one for each size there is. */
    static boolean holes(int[] argb, int sizes) {
        for (int i = 0; i < sizes && i < argb.length; i++) if (argb[i] >>> 24 == 0) return true;
        return false;
    }

    private static int solid(int p, int q, int r, int s) {
        if (p == q && p == r && p == s && SAME[p >>> 24] && SAME[p >> 16 & 255] && SAME[p >> 8 & 255] && SAME[p & 255]) return p;
        return part(p, q, r, s, 24) << 24 | part(p, q, r, s, 16) << 16 | part(p, q, r, s, 8) << 8 | part(p, q, r, s, 0);
    }

    private static int part(int p, int q, int r, int s, int at) {
        float light = LIGHT[p >> at & 255] + LIGHT[q >> at & 255] + LIGHT[r >> at & 255] + LIGHT[s >> at & 255];
        return (int) ((double) (float) Math.pow((double) light * 0.25, 0.45454545454545453) * 255.0);
    }

    private static int one(int p, int q, int r, int s, boolean weighted) {
        boolean empty = (p | q | r | s) >>> 24 == 0;
        if (empty && !weighted) return 0;
        float a = 0, red = 0, green = 0, blue = 0, all = weighted && !empty ? 0 : 4;
        for (int i = 0; i < 4; i++) {
            int c = i == 0 ? p : i == 1 ? q : i == 2 ? r : s;
            if (c >>> 24 == 0 && !empty) continue;
            float weight = 1;
            if (weighted && !empty) all += weight = (c >>> 24) / 255.0F;
            a += LIGHT[c >>> 24];
            red += LIGHT[c >> 16 & 255] * weight;
            green += LIGHT[c >> 8 & 255] * weight;
            blue += LIGHT[c & 255] * weight;
        }
        int alpha = back(a, 4);
        return (alpha < 96 ? 0 : alpha) << 24 | back(red, all) << 16 | back(green, all) << 8 | back(blue, all);
    }

    private static int back(float light, float parts) {
        return (int) (Math.pow(light / parts, 0.45454545454545453) * 255.0);
    }
}
