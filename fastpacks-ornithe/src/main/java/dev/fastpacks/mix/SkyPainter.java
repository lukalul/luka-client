package dev.fastpacks.mix;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Properties;

/** Draws what a custom sky shows around the horizon at an hour: all four sides, west and north above east and south. */
final class SkyPainter {
    private static final int FACE = 64, TALL = 32;
    /** The band of a side that is looked at: from well above the horizon to a little under it. */
    private static final double TOP = 0.08, BOTTOM = 0.58;
    /** Column and row of the sides in the picture's grid of three by two. */
    private static final int[][] SIDES = {{0, 1}, {1, 1}, {2, 1}, {2, 0}};

    private SkyPainter() {}

    /** The name of a layer's small version in the cache. */
    static long key(Listing.Layer layer) {
        return Hash.mix(layer.key, 0x51DE5);
    }

    /** The band around the horizon of all four sides of a sky picture, made small. */
    static Png sides(Png p) {
        int w = FACE * 2, h = TALL * 2, fw = p.width / 3, fh = p.height / 2;
        int[] out = new int[w * h];
        if (fw > 0 && fh > 0) for (int s = 0; s < 4; s++) for (int y = 0; y < TALL; y++) for (int x = 0; x < FACE; x++) {
            int x0 = x * fw / FACE, x1 = Math.max(x0 + 1, (x + 1) * fw / FACE);
            int y0 = (int) ((TOP + (BOTTOM - TOP) * y / TALL) * fh), y1 = Math.max(y0 + 1, (int) ((TOP + (BOTTOM - TOP) * (y + 1) / TALL) * fh));
            out[(s / 2 * TALL + y) * w + s % 2 * FACE + x] = Previews.average(p.argb, p.width, SIDES[s][0] * fw + x0, SIDES[s][1] * fh + y0, x1 - x0, y1 - y0);
        }
        return new Png(w, h, out);
    }

    static Png paint(Reader reader, Reader.Source source, Store store, List<Listing.Layer> layers, int hour) throws IOException {
        int w = FACE * 2, h = TALL * 2;
        float[] sky = new float[w * h * 3];
        for (int y = 0; y < h; y++) {
            // the game's own sky behind the layers: blue by day, nearly black at night
            float t = (y % TALL) / (float) TALL;
            float[] c = hour == 12 ? new float[] {0.47f + 0.28f * t, 0.65f + 0.19f * t, 1f} : new float[] {0.01f, 0.01f, 0.03f};
            for (int x = 0; x < w; x++) System.arraycopy(c, 0, sky, (y * w + x) * 3, 3);
        }
        for (Listing.Layer l : layers) {
            Png p;
            SkyRule rule;
            try {
                Properties props = new Properties();
                props.load(new ByteArrayInputStream(source.read(l.properties, PackFiles.MAX_TEXT)));
                rule = SkyRule.parse(props, l.properties);
                if (rule == null || rule.strength(hour) <= 0.004f) continue;
                p = store.thumb(key(l));
                if (p == null) store.thumb(key(l), p = sides(reader.sky(source, l.picture)));
            } catch (IOException | IllegalArgumentException broken) {
                continue;
            }
            if (p.width != w || p.height != h) continue;
            float strength = rule.strength(hour);
            for (int i = 0; i < p.argb.length; i++) blend(sky, i * 3, p.argb[i], rule.blend, strength);
        }
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int v = 0xFF000000;
            for (int c = 0; c < 3; c++) v |= Math.round(Math.max(0, Math.min(1, sky[i * 3 + c])) * 255) << 16 - c * 8;
            out[i] = v;
        }
        return new Png(w, h, out);
    }

    /** The game's sky blend modes; an unknown one adds. */
    private static void blend(float[] sky, int at, int v, String mode, float strength) {
        float a = (v >>> 24) / 255f;
        for (int c = 0; c < 3; c++) {
            float s = (v >> 16 - c * 8 & 255) / 255f, d = sky[at + c];
            float r;
            if (mode.equals("alpha")) r = d + (s - d) * a * strength;
            else if (mode.equals("replace")) r = s;
            else if (mode.equals("subtract")) r = d * (1 - s * strength);
            else if (mode.equals("multiply")) r = d * s * strength + d * (1 - a * strength);
            else if (mode.equals("dodge")) r = d + s * strength;
            else if (mode.equals("burn")) r = d * (1 - s * strength);
            else if (mode.equals("screen")) r = s * strength + d * (1 - s * strength);
            else if (mode.equals("overlay")) r = 2 * d * s * strength;
            else r = d + s * a * strength;
            sky[at + c] = Math.max(0, Math.min(1, r));
        }
    }
}
