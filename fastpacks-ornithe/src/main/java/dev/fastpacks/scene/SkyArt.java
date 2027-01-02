package dev.fastpacks.scene;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A pack's overworld sky in a size fit for looking at it in a menu. Never changes once made. No game types. */
public final class SkyArt {
    public static final class Picture {
        public final int width, height;
        /** 0xAARRGGBB, not premultiplied, top row first. */
        public final int[] argb;

        public Picture(int width, int height, int[] argb) {
            if (argb.length != width * height) throw new IllegalArgumentException("wrong size");
            this.width = width;
            this.height = height;
            this.argb = argb;
        }
    }

    /** One picture of six sides, three beside each other in two rows: bottom, top, east / south, west, north. */
    public static final class Layer {
        public final Picture sides;
        /** add, subtract, multiply, dodge, burn, screen, replace, overlay or alpha; anything else adds. */
        public final String blend;
        public final boolean turns;
        /** Turns a day, and the axis it turns about. */
        public final float speed, axisX, axisY, axisZ;
        /** Ticks from midnight: start and end of the fade in, start and end of the fade out; null: always there. */
        private final int[] fade;

        public Layer(Picture sides, String blend, boolean turns, float speed, float axisX, float axisY, float axisZ, int[] fade) {
            this.sides = sides;
            this.blend = blend;
            this.turns = turns;
            this.speed = speed;
            this.axisX = axisX;
            this.axisY = axisY;
            this.axisZ = axisZ;
            this.fade = fade == null ? null : fade.clone();
        }

        public int[] fade() {
            return fade == null ? null : fade.clone();
        }

        /** 0 to 1. @param clock ticks from midnight, 0 to 24000 (noon is 12000) */
        public float strength(float clock) {
            if (fade == null) return 1;
            float t = clock % 24000;
            while (t < fade[0]) t += 24000;
            if (t >= fade[3]) return 0;
            if (t < fade[1]) return (t - fade[0]) / (fade[1] - fade[0]);
            return t <= fade[2] ? 1 : (fade[3] - t) / (fade[3] - fade[2]);
        }
    }

    /** The same sky with sides of at most {@code side} pixels, for small pictures of it. */
    public SkyArt smaller(int side) {
        java.util.IdentityHashMap<Picture, Picture> done = new java.util.IdentityHashMap<Picture, Picture>();
        List<Layer> out = new ArrayList<Layer>();
        for (Layer l : layers) {
            Picture p = done.get(l.sides);
            if (p == null) done.put(l.sides, p = shrunk(l.sides, side * 3, side * 2));
            out.add(new Layer(p, l.blend, l.turns, l.speed, l.axisX, l.axisY, l.axisZ, l.fade));
        }
        return new SkyArt(out, sun, moon);
    }

    private static Picture shrunk(Picture p, int w, int h) {
        if (p.width <= w || p.height <= h) return p;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int x0 = (int) ((long) x * p.width / w), x1 = (int) ((long) (x + 1) * p.width / w);
            int y0 = (int) ((long) y * p.height / h), y1 = (int) ((long) (y + 1) * p.height / h);
            long a = 0, r = 0, g = 0, b = 0;
            for (int j = y0; j < y1; j++) for (int i = x0; i < x1; i++) {
                int c = p.argb[j * p.width + i], k = c >>> 24;
                a += k;
                r += (c >> 16 & 255) * k;
                g += (c >> 8 & 255) * k;
                b += (c & 255) * k;
            }
            if (a > 0) out[y * w + x] = (int) (a / ((long) (x1 - x0) * (y1 - y0))) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
        }
        return new Picture(w, h, out);
    }

    /** In the order they are drawn; empty for the game's plain sky. */
    public final List<Layer> layers;
    /** The sun, and the moon's first phase, each square. */
    public final Picture sun, moon;

    public SkyArt(List<Layer> layers, Picture sun, Picture moon) {
        this.layers = Collections.unmodifiableList(new ArrayList<Layer>(layers));
        this.sun = sun;
        this.moon = moon;
    }
}
