package dev.fastpacks.mix;

import dev.fastpacks.scene.SceneArt;
import dev.fastpacks.scene.SceneSource;
import dev.fastpacks.scene.SkyArt;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Properties;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Reads the pictures of the scene beside the pack list, in the background, with a small memory and disk cache.
 * The static methods do the same work on the calling thread.
 */
public final class SceneFiles implements SceneSource {
    private static final int FORMAT = 2;
    private static final int MAX_PACKS = 24;
    private static final long MAX_SKY_BYTES = 96L << 20;
    private static final int MAX_PILES = 12;
    private static final long MAX_CACHE_BYTES = 200L << 20;
    private static final int SKY_SIDE = 384;
    private static final int MAX_LAYERS = 32;
    private static final int MAX_SUN = 256;
    private static final int MAX_CACHE_PIXELS = 64 << 20;

    private static final String[] NAMES, PATHS;
    private static final int[] LIMITS;
    private static final long FILES_HASH;

    static {
        int n = SceneArt.FILES.length;
        NAMES = new String[n];
        PATHS = new String[n];
        LIMITS = new int[n];
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String[] t = SceneArt.FILES[i].split(" \\| ");
            NAMES[i] = t[0];
            PATHS[i] = t[1];
            LIMITS[i] = Integer.parseInt(t[2]);
            all.append(SceneArt.FILES[i]).append('\n');
        }
        FILES_HASH = Hash.of(all.toString());
    }

    // ---------------------------------------------------------------- static reading

    /** Reads every picture of a pile on the calling thread. */
    public static SceneArt art(List<File> packs, VanillaFiles game) {
        List<ArtPart> parts = new ArrayList<ArtPart>(packs.size());
        for (File f : packs) {
            try (PackFiles pack = PackFiles.open(f)) {
                parts.add(readArt(pack));
            } catch (IOException | RuntimeException | StackOverflowError e) {
                parts.add(ArtPart.EMPTY);
            } catch (OutOfMemoryError e) {
                parts.add(ArtPart.EMPTY);
            }
        }
        return assembleArt(parts, readGame(game));
    }

    /** Reads the sky of a pile on the calling thread. */
    public static SkyArt sky(List<File> packs, VanillaFiles game, int side) {
        List<SkyPart> parts = new ArrayList<SkyPart>(packs.size());
        for (File f : packs) {
            try (PackFiles pack = PackFiles.open(f)) {
                parts.add(readSky(pack, side));
            } catch (IOException | RuntimeException | StackOverflowError e) {
                parts.add(SkyPart.EMPTY);
            } catch (OutOfMemoryError e) {
                parts.add(SkyPart.EMPTY);
            }
        }
        return assembleSky(parts, readGame(game));
    }

    static final class ArtPart {
        final Png[] pics;
        final Integer grass;

        ArtPart(Png[] pics, Integer grass) {
            this.pics = pics;
            this.grass = grass;
        }

        static final ArtPart EMPTY = new ArtPart(new Png[NAMES.length], null);
    }

    static final class SkyPart {
        final List<SkyArt.Layer> layers;
        final SkyArt.Picture skySun, skyMoon, envSun, envMoon;
        final long bytes;

        SkyPart(List<SkyArt.Layer> layers, SkyArt.Picture skySun, SkyArt.Picture skyMoon, SkyArt.Picture envSun, SkyArt.Picture envMoon) {
            this.layers = layers;
            this.skySun = skySun;
            this.skyMoon = skyMoon;
            this.envSun = envSun;
            this.envMoon = envMoon;
            long n = 0;
            List<SkyArt.Picture> seen = new ArrayList<SkyArt.Picture>();
            for (SkyArt.Layer l : layers) if (add(seen, l.sides)) n += (long) l.sides.argb.length * 4;
            for (SkyArt.Picture p : new SkyArt.Picture[] {skySun, skyMoon, envSun, envMoon}) if (p != null && add(seen, p)) n += (long) p.argb.length * 4;
            this.bytes = n;
        }

        private static boolean add(List<SkyArt.Picture> seen, SkyArt.Picture p) {
            for (SkyArt.Picture q : seen) if (q == p) return false;
            seen.add(p);
            return true;
        }

        static final SkyPart EMPTY = new SkyPart(Collections.<SkyArt.Layer>emptyList(), null, null, null, null);
    }

    static final class GameParts {
        final Png[] pics;
        final Integer grass;
        final SkyArt.Picture sun, moon;

        GameParts(Png[] pics, Integer grass, SkyArt.Picture sun, SkyArt.Picture moon) {
            this.pics = pics;
            this.grass = grass;
            this.sun = sun;
            this.moon = moon;
        }
    }

    static final class PackParts {
        final ArtPart art;
        final SkyPart sky;

        PackParts(ArtPart art, SkyPart sky) {
            this.art = art;
            this.sky = sky;
        }
    }

    static final class LayerSpec {
        final String source, blend;
        final boolean turns;
        final float speed, ax, ay, az;
        final int[] fade;

        LayerSpec(String source, String blend, boolean turns, float speed, float ax, float ay, float az, int[] fade) {
            this.source = source;
            this.blend = blend;
            this.turns = turns;
            this.speed = speed;
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.fade = fade;
        }
    }

    static final class SkySpecs {
        final List<LayerSpec> specs;
        final String root;

        SkySpecs(List<LayerSpec> specs, String root) {
            this.specs = specs;
            this.root = root;
        }
    }

    static ArtPart readArt(PackFiles pack) {
        Png[] pics = new Png[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            try {
                byte[] data = pack.read("textures/" + PATHS[i] + ".png", PackFiles.MAX_PICTURE);
                pics[i] = fit(data, PATHS[i], LIMITS[i]);
            } catch (IOException | RuntimeException e) {
                pics[i] = null;
            }
        }
        Integer grass = null;
        try {
            byte[] data = pack.read("textures/colormap/grass.png", PackFiles.MAX_PICTURE);
            grass = grassPixel(data);
        } catch (IOException | RuntimeException e) {
            grass = null;
        }
        return new ArtPart(pics, grass);
    }

    static SkyPart readSky(PackFiles pack, int side) {
        SkySpecs specs = skySpecs(pack);
        List<SkyArt.Layer> layers = new ArrayList<SkyArt.Layer>();
        Map<String, SkyArt.Picture> decoded = new HashMap<String, SkyArt.Picture>();
        for (LayerSpec s : specs.specs) {
            SkyArt.Picture pic;
            if (decoded.containsKey(s.source)) {
                pic = decoded.get(s.source);
            } else {
                pic = null;
                try {
                    pic = skyPicture(pack.read(s.source, PackFiles.MAX_PICTURE), side);
                } catch (IOException | RuntimeException e) {
                    // the game skips a broken layer too
                }
                decoded.put(s.source, pic);
            }
            if (pic != null) layers.add(new SkyArt.Layer(pic, s.blend, s.turns, s.speed, s.ax, s.ay, s.az, s.fade));
        }
        SkyArt.Picture skySun = null, skyMoon = null;
        if (!layers.isEmpty()) {
            skySun = readSkySun(pack, specs.root);
            skyMoon = readSkyMoon(pack, specs.root);
        }
        return new SkyPart(layers, skySun, skyMoon, readEnvSun(pack), readEnvMoon(pack));
    }

    static SkySpecs skySpecs(PackFiles pack) {
        for (int root = 0; root < 2; root++) {
            String base = root == 0 ? "mcpatcher" : "optifine";
            List<LayerSpec> out = new ArrayList<LayerSpec>();
            int last = 0;
            for (int n = 0; n <= 999 && n - last <= 8; n++) {
                String path = base + "/sky/world0/sky" + n + ".properties";
                if (!pack.has(path)) continue;
                if (out.size() >= MAX_LAYERS) break;
                last = n;
                try {
                    Properties p = Props.read(pack, path);
                    SkyRule rule = SkyRule.parse(p, path);
                    if (rule == null || !PackFiles.safe(rule.source) || !pack.has(rule.source)) continue;
                    out.add(spec(p, rule));
                } catch (IOException damaged) {
                    // the game skips it too
                }
            }
            if (!out.isEmpty()) return new SkySpecs(out, base);
        }
        return new SkySpecs(Collections.<LayerSpec>emptyList(), null);
    }

    private static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    static LayerSpec spec(Properties p, SkyRule rule) {
        String blend = rule.blend;
        if (!(blend.equals("add") || blend.equals("subtract") || blend.equals("multiply") || blend.equals("dodge")
                || blend.equals("burn") || blend.equals("screen") || blend.equals("replace") || blend.equals("overlay")
                || blend.equals("alpha"))) blend = "add";
        boolean turns = !Props.get(p, "rotate").equalsIgnoreCase("false");
        float speed = 1;
        String sp = Props.get(p, "speed");
        if (!sp.isEmpty()) {
            try {
                float v = Float.parseFloat(sp);
                if (finite(v)) speed = v;
            } catch (NumberFormatException e) {
                // default speed
            }
        }
        float ax = 1, ay = 0, az = 0;
        String axis = Props.get(p, "axis");
        if (!axis.isEmpty()) {
            String[] t = axis.trim().split("\\s+");
            if (t.length == 3) {
                try {
                    float x = Float.parseFloat(t[0]), y = Float.parseFloat(t[1]), z = Float.parseFloat(t[2]);
                    if (finite(x) && finite(y) && finite(z)) {
                        float nx = z, ny = y, nz = -x;
                        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                        if (len > 0 && finite(len)) {
                            ax = nx / len;
                            ay = ny / len;
                            az = nz / len;
                        }
                    }
                } catch (NumberFormatException e) {
                    // default axis
                }
            }
        }
        return new LayerSpec(rule.source, blend, turns, speed, ax, ay, az, rule.fade());
    }

    static SkyArt.Picture readSkySun(PackFiles pack, String root) {
        String[] roots = root == null ? new String[] {"mcpatcher", "optifine"}
                : new String[] {root, root.equals("mcpatcher") ? "optifine" : "mcpatcher"};
        for (String r : roots) {
            try {
                return sunPicture(pack.read(r + "/sky/world0/sun.png", PackFiles.MAX_PICTURE));
            } catch (IOException | RuntimeException e) {
                // try the other root
            }
        }
        return null;
    }

    static SkyArt.Picture readSkyMoon(PackFiles pack, String root) {
        String[] roots = root == null ? new String[] {"mcpatcher", "optifine"}
                : new String[] {root, root.equals("mcpatcher") ? "optifine" : "mcpatcher"};
        for (String r : roots) {
            try {
                return moonPicture(pack.read(r + "/sky/world0/moon_phases.png", PackFiles.MAX_PICTURE));
            } catch (IOException | RuntimeException e) {
                // try the other root
            }
        }
        return null;
    }

    static SkyArt.Picture readEnvSun(PackFiles pack) {
        try {
            return sunPicture(pack.read("textures/environment/sun.png", PackFiles.MAX_PICTURE));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static SkyArt.Picture readEnvMoon(PackFiles pack) {
        try {
            return moonPicture(pack.read("textures/environment/moon_phases.png", PackFiles.MAX_PICTURE));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static GameParts readGame(VanillaFiles game) {
        Png[] pics = new Png[NAMES.length];
        Integer grass = null;
        SkyArt.Picture sun = null, moon = null;
        if (game != null) {
            for (int i = 0; i < NAMES.length; i++) {
                try {
                    byte[] data = readGameFile(game, "assets/minecraft/textures/" + PATHS[i] + ".png");
                    if (data != null) pics[i] = fit(data, PATHS[i], LIMITS[i]);
                } catch (IOException | RuntimeException e) {
                    pics[i] = null;
                }
            }
            try {
                byte[] data = readGameFile(game, "assets/minecraft/textures/colormap/grass.png");
                if (data != null) grass = grassPixel(data);
            } catch (IOException | RuntimeException e) {
                grass = null;
            }
            try {
                byte[] data = readGameFile(game, "assets/minecraft/textures/environment/sun.png");
                if (data != null) sun = sunPicture(data);
            } catch (IOException | RuntimeException e) {
                sun = null;
            }
            try {
                byte[] data = readGameFile(game, "assets/minecraft/textures/environment/moon_phases.png");
                if (data != null) moon = moonPicture(data);
            } catch (IOException | RuntimeException e) {
                moon = null;
            }
        }
        return new GameParts(pics, grass, sun, moon);
    }

    static byte[] readGameFile(VanillaFiles game, String path) throws IOException {
        InputStream in = game.open(path);
        if (in == null) return null;
        return PackFiles.readAll(in, PackFiles.MAX_PICTURE);
    }

    static Png fit(byte[] data, String path, int limit) throws IOException {
        int[] size = Png.size(data);
        if (size == null) throw new IOException("not a usable PNG");
        int w = size[0], h = size[1];
        boolean strip = (path.startsWith("blocks/") || path.startsWith("items/")) && h > w && h % w == 0;
        if (strip) {
            Png full = Png.read(data);
            int[] sq = new int[w * w];
            System.arraycopy(full.argb, 0, sq, 0, w * w);
            return shrinkTo(new Png(w, w, sq), limit);
        }
        return fitLimit(data, limit);
    }

    static Png fitLimit(byte[] data, int limit) throws IOException {
        int[] size = Png.size(data);
        if (size == null) throw new IOException("not a usable PNG");
        int w = size[0], h = size[1];
        int max = Math.max(w, h);
        if (max <= limit) return Png.read(data);
        int tw = Math.max(1, (int) ((long) w * limit / max));
        int th = Math.max(1, (int) ((long) h * limit / max));
        Png small = Png.shrunk(data, tw, th);
        if (small != null) return small;
        return shrinkTo(Png.read(data), limit);
    }

    static Png shrinkTo(Png p, int limit) {
        int max = Math.max(p.width, p.height);
        if (max <= limit) return p;
        int tw = Math.max(1, (int) ((long) p.width * limit / max));
        int th = Math.max(1, (int) ((long) p.height * limit / max));
        int[] out = new int[tw * th];
        for (int y = 0; y < th; y++) {
            int y0 = (int) ((long) y * p.height / th), y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * p.height / th));
            for (int x = 0; x < tw; x++) {
                int x0 = (int) ((long) x * p.width / tw), x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * p.width / tw));
                out[y * tw + x] = Previews.average(p.argb, p.width, x0, y0, x1 - x0, y1 - y0);
            }
        }
        return new Png(tw, th, out);
    }

    static int grassPixel(byte[] data) throws IOException {
        Png p = Png.read(data);
        double temp = 0.8, rain = 0.4;
        rain *= temp;
        int x = (int) ((1 - temp) * 255);
        int y = (int) ((1 - rain) * 255);
        if (x < 0) x = 0;
        if (x >= p.width) x = p.width - 1;
        if (y < 0) y = 0;
        if (y >= p.height) y = p.height - 1;
        return p.argb[y * p.width + x] | 0xFF000000;
    }

    static SkyArt.Picture sunPicture(byte[] data) throws IOException {
        Png p = fitLimit(data, MAX_SUN);
        return new SkyArt.Picture(p.width, p.height, p.argb);
    }

    static SkyArt.Picture moonPicture(byte[] data) throws IOException {
        Png full = Png.read(data);
        int cw = Math.max(1, full.width / 4), ch = Math.max(1, full.height / 2);
        int[] cell = new int[cw * ch];
        for (int y = 0; y < ch; y++) System.arraycopy(full.argb, y * full.width, cell, y * cw, cw);
        Png p = shrinkTo(new Png(cw, ch, cell), MAX_SUN);
        return new SkyArt.Picture(p.width, p.height, p.argb);
    }

    static SkyArt.Picture skyPicture(byte[] data, int side) throws IOException {
        int W = 3 * side, H = 2 * side;
        int[] size = Png.size(data);
        if (size == null) throw new IOException("not a usable PNG");
        int w = size[0], h = size[1];
        if (w <= W && h <= H) {
            Png p = Png.read(data);
            return new SkyArt.Picture(p.width, p.height, p.argb);
        }
        Png small = Png.shrunk(data, W, H);
        if (small == null) {
            Png p = Png.read(data);
            int[] out = new int[W * H];
            for (int y = 0; y < H; y++) {
                int y0 = (int) ((long) y * p.height / H), y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * p.height / H));
                for (int x = 0; x < W; x++) {
                    int x0 = (int) ((long) x * p.width / W), x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * p.width / W));
                    out[y * W + x] = Previews.average(p.argb, p.width, x0, y0, x1 - x0, y1 - y0);
                }
            }
            small = new Png(W, H, out);
        }
        return new SkyArt.Picture(small.width, small.height, small.argb);
    }

    static final class Pic {
        final String name;
        final Png p;

        Pic(String name, Png p) {
            this.name = name;
            this.p = p;
        }
    }

    static SceneArt assembleArt(List<ArtPart> parts, GameParts game) {
        List<Pic> list = new ArrayList<Pic>();
        for (int i = 0; i < NAMES.length; i++) {
            Png p = null;
            for (ArtPart a : parts) if (a != null && a.pics[i] != null) {
                p = a.pics[i];
                break;
            }
            if (p == null) p = game.pics[i];
            if (p != null) list.add(new Pic(NAMES[i], p));
        }
        int grass = 0xFF79C05A;
        boolean found = false;
        for (ArtPart a : parts) if (a != null && a.grass != null) {
            grass = a.grass;
            found = true;
            break;
        }
        if (!found && game.grass != null) grass = game.grass;
        Collections.sort(list, new Comparator<Pic>() {
            @Override
            public int compare(Pic a, Pic b) {
                if (a.p.height != b.p.height) return b.p.height - a.p.height;
                if (a.p.width != b.p.width) return b.p.width - a.p.width;
                return a.name.compareTo(b.name);
            }
        });
        int bestW = 0, bestH = 0;
        long bestArea = Long.MAX_VALUE;
        for (int w = 1; w <= 2048; w <<= 1) {
            int h = packHeight(list, w);
            if (h < 0) continue;
            int ph = 1;
            while (ph < h) ph <<= 1;
            if (ph > 2048) continue;
            long area = (long) w * ph;
            if (area < bestArea || (area == bestArea && w < bestW)) {
                bestArea = area;
                bestW = w;
                bestH = ph;
            }
        }
        if (bestW == 0) {
            bestW = 1;
            bestH = 1;
        }
        int[] argb = new int[bestW * bestH];
        Map<String, SceneArt.Area> areas = new HashMap<String, SceneArt.Area>();
        int x = 0, y = 0, rowH = 0;
        for (Pic pic : list) {
            if (x > 0 && x + pic.p.width > bestW) {
                x = 0;
                y += rowH + 1;
                rowH = 0;
            }
            for (int yy = 0; yy < pic.p.height; yy++) {
                System.arraycopy(pic.p.argb, yy * pic.p.width, argb, (y + yy) * bestW + x, pic.p.width);
            }
            areas.put(pic.name, new SceneArt.Area(x, y, pic.p.width, pic.p.height));
            x += pic.p.width + 1;
            if (pic.p.height > rowH) rowH = pic.p.height;
        }
        return new SceneArt(bestW, bestH, argb, grass, areas);
    }

    private static int packHeight(List<Pic> list, int width) {
        int x = 0, y = 0, rowH = 0;
        for (Pic pic : list) {
            int pw = pic.p.width, ph = pic.p.height;
            if (pw > width) return -1;
            if (x > 0 && x + pw > width) {
                x = 0;
                y += rowH + 1;
                rowH = 0;
            }
            x += pw + 1;
            if (ph > rowH) rowH = ph;
        }
        int h = y + rowH;
        return h > 2048 ? -1 : h;
    }

    static SkyArt assembleSky(List<SkyPart> parts, GameParts game) {
        SkyPart chosen = null;
        for (SkyPart p : parts) if (p != null && !p.layers.isEmpty()) {
            chosen = p;
            break;
        }
        List<SkyArt.Layer> layers = chosen == null ? Collections.<SkyArt.Layer>emptyList() : chosen.layers;
        SkyArt.Picture sun = chosen == null ? null : chosen.skySun;
        if (sun == null) {
            for (SkyPart p : parts) if (p != null && p.envSun != null) {
                sun = p.envSun;
                break;
            }
        }
        if (sun == null) sun = game.sun;
        SkyArt.Picture moon = chosen == null ? null : chosen.skyMoon;
        if (moon == null) {
            for (SkyPart p : parts) if (p != null && p.envMoon != null) {
                moon = p.envMoon;
                break;
            }
        }
        if (moon == null) moon = game.moon;
        return new SkyArt(layers, sun, moon);
    }

    // ---------------------------------------------------------------- disk cache format

    static long cacheKey(String path, long size, long mtime) {
        long h = Hash.mix(Hash.of(path), size);
        h = Hash.mix(h, mtime);
        h = Hash.mix(h, FILES_HASH);
        return Hash.mix(h, FORMAT);
    }

    static void writeParts(DataOutputStream out, ArtPart art, SkyPart sky) throws IOException {
        out.writeInt(FORMAT);
        for (int i = 0; i < NAMES.length; i++) {
            Png p = art.pics[i];
            out.writeBoolean(p != null);
            if (p != null) writePng(out, p);
        }
        out.writeBoolean(art.grass != null);
        if (art.grass != null) out.writeInt(art.grass);
        IdentityHashMap<SkyArt.Picture, Integer> ids = new IdentityHashMap<SkyArt.Picture, Integer>();
        List<SkyArt.Picture> table = new ArrayList<SkyArt.Picture>();
        for (SkyArt.Layer l : sky.layers) addPicture(ids, table, l.sides);
        addPicture(ids, table, sky.skySun);
        addPicture(ids, table, sky.skyMoon);
        addPicture(ids, table, sky.envSun);
        addPicture(ids, table, sky.envMoon);
        out.writeInt(table.size());
        for (SkyArt.Picture p : table) writePicture(out, p);
        out.writeInt(sky.layers.size());
        for (SkyArt.Layer l : sky.layers) {
            out.writeInt(ids.get(l.sides));
            out.writeUTF(l.blend);
            out.writeBoolean(l.turns);
            out.writeFloat(l.speed);
            out.writeFloat(l.axisX);
            out.writeFloat(l.axisY);
            out.writeFloat(l.axisZ);
            int[] fade = l.fade();
            out.writeBoolean(fade != null);
            if (fade != null) for (int v : fade) out.writeInt(v);
        }
        writeIndex(out, ids, sky.skySun);
        writeIndex(out, ids, sky.skyMoon);
        writeIndex(out, ids, sky.envSun);
        writeIndex(out, ids, sky.envMoon);
    }

    private static void addPicture(IdentityHashMap<SkyArt.Picture, Integer> ids, List<SkyArt.Picture> table, SkyArt.Picture p) {
        if (p != null && !ids.containsKey(p)) {
            ids.put(p, table.size());
            table.add(p);
        }
    }

    private static void writeIndex(DataOutputStream out, IdentityHashMap<SkyArt.Picture, Integer> ids, SkyArt.Picture p) throws IOException {
        out.writeInt(p == null ? -1 : ids.get(p));
    }

    private static void writePng(DataOutputStream out, Png p) throws IOException {
        out.writeInt(p.width);
        out.writeInt(p.height);
        writeInts(out, p.argb);
    }

    private static void writePicture(DataOutputStream out, SkyArt.Picture p) throws IOException {
        out.writeInt(p.width);
        out.writeInt(p.height);
        writeInts(out, p.argb);
    }

    private static void writeInts(DataOutputStream out, int[] a) throws IOException {
        byte[] buf = new byte[262144];
        IntBuffer ib = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN).asIntBuffer();
        int i = 0;
        while (i < a.length) {
            int n = Math.min(a.length - i, buf.length / 4);
            ib.clear();
            ib.put(a, i, n);
            out.write(buf, 0, n * 4);
            i += n;
        }
    }

    private static void readInts(DataInputStream in, int[] a) throws IOException {
        byte[] buf = new byte[262144];
        IntBuffer ib = ByteBuffer.wrap(buf).order(ByteOrder.BIG_ENDIAN).asIntBuffer();
        int i = 0;
        while (i < a.length) {
            int n = Math.min(a.length - i, buf.length / 4);
            in.readFully(buf, 0, n * 4);
            ib.clear();
            ib.get(a, i, n);
            i += n;
        }
    }

    static ArtPart readArtPart(DataInputStream in, int[] budget) throws IOException {
        if (in.readInt() != FORMAT) throw new IOException("format");
        Png[] pics = new Png[NAMES.length];
        for (int i = 0; i < NAMES.length; i++) {
            if (in.readBoolean()) pics[i] = readPng(in, budget);
        }
        Integer grass = in.readBoolean() ? in.readInt() : null;
        return new ArtPart(pics, grass);
    }

    static SkyPart readSkyPart(DataInputStream in, int[] budget) throws IOException {
        int tableSize = in.readInt();
        if (tableSize < 0 || tableSize > MAX_LAYERS + 4) throw new IOException("pictures");
        SkyArt.Picture[] table = new SkyArt.Picture[tableSize];
        for (int i = 0; i < tableSize; i++) table[i] = readPicture(in, budget);
        int n = in.readInt();
        if (n < 0 || n > MAX_LAYERS) throw new IOException("layers");
        List<SkyArt.Layer> layers = new ArrayList<SkyArt.Layer>(n);
        for (int i = 0; i < n; i++) {
            int idx = in.readInt();
            if (idx < 0 || idx >= tableSize) throw new IOException("picture index");
            SkyArt.Picture sides = table[idx];
            String blend = in.readUTF();
            if (blend.length() > 32) throw new IOException("blend");
            boolean turns = in.readBoolean();
            float speed = in.readFloat();
            float ax = in.readFloat(), ay = in.readFloat(), az = in.readFloat();
            int[] fade = null;
            if (in.readBoolean()) {
                fade = new int[4];
                for (int k = 0; k < 4; k++) fade[k] = in.readInt();
            }
            layers.add(new SkyArt.Layer(sides, blend, turns, speed, ax, ay, az, fade));
        }
        SkyArt.Picture skySun = readIndex(in, table);
        SkyArt.Picture skyMoon = readIndex(in, table);
        SkyArt.Picture envSun = readIndex(in, table);
        SkyArt.Picture envMoon = readIndex(in, table);
        return new SkyPart(layers, skySun, skyMoon, envSun, envMoon);
    }

    static PackParts readParts(DataInputStream in) throws IOException {
        int[] budget = {MAX_CACHE_PIXELS};
        ArtPart art = readArtPart(in, budget);
        SkyPart sky = readSkyPart(in, budget);
        return new PackParts(art, sky);
    }

    private static SkyArt.Picture readIndex(DataInputStream in, SkyArt.Picture[] table) throws IOException {
        int idx = in.readInt();
        if (idx == -1) return null;
        if (idx < 0 || idx >= table.length) throw new IOException("picture index");
        return table[idx];
    }

    private static Png readPng(DataInputStream in, int[] budget) throws IOException {
        int w = in.readInt(), h = in.readInt();
        if (w < 1 || h < 1 || w > 16384 || h > 16384 || (long) w * h > Png.MAX_PIXELS) throw new IOException("size");
        long px = (long) w * h;
        if (px > budget[0]) throw new IOException("too big");
        budget[0] -= (int) px;
        int[] argb = new int[w * h];
        readInts(in, argb);
        return new Png(w, h, argb);
    }

    private static SkyArt.Picture readPicture(DataInputStream in, int[] budget) throws IOException {
        Png p = readPng(in, budget);
        return new SkyArt.Picture(p.width, p.height, p.argb);
    }

    // ---------------------------------------------------------------- background source

    private static final class PackEntry {
        final String path;
        ArtPart art;
        SkyPart sky;
        boolean artDone, skyDone;
        long skyBytes;

        PackEntry(String path) {
            this.path = path;
        }
    }

    private static final class Pile {
        final SceneArt art;
        final SkyArt sky;

        Pile(SceneArt art, SkyArt sky) {
            this.art = art;
            this.sky = sky;
        }
    }

    private static final class SkyBuild {
        final String path;
        final File file;
        final long size, mtime;
        final ArtPart art;
        final boolean folder;
        final int side;
        final List<LayerSpec> specs;
        final List<String> sources;
        final int[] layerToUnique;
        final SkyArt.Picture skySun, skyMoon, envSun, envMoon;
        final SkyArt.Picture[] results;
        int pending, queued;
        boolean abandoned;

        SkyBuild(String path, File file, long size, long mtime, ArtPart art, boolean folder, int side, List<LayerSpec> specs,
                SkyArt.Picture skySun, SkyArt.Picture skyMoon, SkyArt.Picture envSun, SkyArt.Picture envMoon) {
            this.path = path;
            this.file = file;
            this.size = size;
            this.mtime = mtime;
            this.art = art;
            this.folder = folder;
            this.side = side;
            this.specs = specs;
            this.skySun = skySun;
            this.skyMoon = skyMoon;
            this.envSun = envSun;
            this.envMoon = envMoon;
            Map<String, Integer> index = new HashMap<String, Integer>();
            List<String> src = new ArrayList<String>();
            int[] map = new int[specs.size()];
            for (int i = 0; i < specs.size(); i++) {
                String s = specs.get(i).source;
                Integer u = index.get(s);
                if (u == null) {
                    u = src.size();
                    index.put(s, u);
                    src.add(s);
                }
                map[i] = u;
            }
            this.sources = src;
            this.layerToUnique = map;
            this.results = new SkyArt.Picture[src.size()];
            this.pending = src.size();
        }
    }

    private final VanillaFiles game;
    private final File cacheFolder;
    private final int threads;
    private final Object lock = new Object();
    private final Object cleanupLock = new Object();
    private final List<Thread> workers = new ArrayList<Thread>();
    private final PriorityQueue<Task> queue = new PriorityQueue<Task>();
    private long seq;
    private boolean closed;
    private List<String> currentKey;
    private Set<String> currentSet = Collections.emptySet();
    private Set<String> soonSet = Collections.emptySet();
    private SceneSource.Scene currentScene;
    private final LinkedHashMap<String, PackEntry> packCache = new LinkedHashMap<String, PackEntry>(32, 0.75f, true);
    private long skyBytes;
    private final LinkedHashMap<List<String>, Pile> pileCache = new LinkedHashMap<List<String>, Pile>(16, 0.75f, true);
    private final Set<String> inFlight = new HashSet<String>();
    private final Map<String, File> knownFiles = new HashMap<String, File>();
    private GameParts gameParts;
    private boolean gameLoaded;

    public SceneFiles(VanillaFiles game, File cacheFolder, int threads) {
        this.game = game;
        this.cacheFolder = cacheFolder;
        this.threads = Math.max(1, threads);
        for (int i = 0; i < this.threads; i++) {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    work();
                }
            }, "luka scene " + (i + 1));
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            workers.add(t);
        }
        synchronized (lock) {
            queue.add(new GameTask());
            queue.add(new CleanupTask());
        }
        for (Thread t : workers) t.start();
    }

    private abstract class Task implements Comparable<Task> {
        int priority;
        final long order;
        final String path;

        Task(int priority, String path) {
            this.priority = priority;
            this.path = path;
            synchronized (lock) {
                this.order = seq++;
            }
        }

        @Override
        public int compareTo(Task o) {
            if (priority != o.priority) return priority < o.priority ? -1 : 1;
            return order < o.order ? -1 : order > o.order ? 1 : 0;
        }

        abstract void run();
    }

    private final class PackTask extends Task {
        final File file;

        PackTask(String path, File file, int priority) {
            super(priority, path);
            this.file = file;
        }

        @Override
        void run() {
            runPack(this);
        }
    }

    private final class DecodeTask extends Task {
        final SkyBuild build;
        final int index;
        final byte[] data;

        DecodeTask(String path, int priority, SkyBuild build, int index, byte[] data) {
            super(priority, path);
            this.build = build;
            this.index = index;
            this.data = data;
        }

        @Override
        void run() {
            runDecode(this);
        }
    }

    private final class GameTask extends Task {
        GameTask() {
            super(0, null);
        }

        @Override
        void run() {
            runGame();
        }
    }

    private final class CleanupTask extends Task {
        CleanupTask() {
            super(3, null);
        }

        @Override
        void run() {
            cleanupCache();
        }
    }

    private final class CacheWriteTask extends Task {
        final File file;
        final long size, mtime;
        final ArtPart art;
        final SkyPart sky;
        final boolean folder;

        CacheWriteTask(String path, File file, long size, long mtime, ArtPart art, SkyPart sky, boolean folder) {
            super(1, path);
            this.file = file;
            this.size = size;
            this.mtime = mtime;
            this.art = art;
            this.sky = sky;
            this.folder = folder;
        }

        @Override
        void run() {
            writeDisk(path, size, mtime, art, sky, folder);
        }
    }

    private void work() {
        while (true) {
            Task task;
            synchronized (lock) {
                while (queue.isEmpty() && !closed) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (closed) return;
                task = queue.poll();
            }
            try {
                task.run();
            } catch (OutOfMemoryError e) {
                handleOom(task.path);
            } catch (RuntimeException e) {
                // a worker must not die
            }
        }
    }

    @Override
    public SceneSource.Scene scene(List<File> packs) {
        List<String> key = key(packs);
        synchronized (lock) {
            for (int i = 0; i < packs.size(); i++) knownFiles.put(key.get(i), packs.get(i));
            touch(key);
            if (key.equals(currentKey) && currentScene != null) {
                if (!closed) schedule(key, 0);
                return currentScene;
            }
            Pile pile = pileCache.get(key);
            if (pile != null) {
                currentKey = key;
                currentSet = new HashSet<String>(key);
                currentScene = new SceneSource.Scene(pile.art, pile.sky);
                return currentScene;
            }
            currentKey = key;
            currentSet = new HashSet<String>(key);
            currentScene = new SceneSource.Scene(null, null);
            if (!closed) {
                schedule(key, 0);
                bump(key);
            }
            checkAssemble();
            return currentScene;
        }
    }

    @Override
    public void soon(List<File> packs) {
        List<String> key = key(packs);
        synchronized (lock) {
            for (int i = 0; i < packs.size(); i++) knownFiles.put(key.get(i), packs.get(i));
            soonSet = new HashSet<String>(key);
            if (closed) return;
            Iterator<Task> it = queue.iterator();
            while (it.hasNext()) {
                Task t = it.next();
                if (t instanceof PackTask && t.priority > 0 && t.path != null && !wanted(t.path)) {
                    it.remove();
                    inFlight.remove(t.path);
                }
            }
            schedule(key, 2);
            checkAssemble();
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            queue.clear();
            lock.notifyAll();
        }
        for (Thread t : workers) t.interrupt();
    }

    private static List<String> key(List<File> packs) {
        List<String> out = new ArrayList<String>(packs.size());
        for (File f : packs) out.add(f.getAbsolutePath());
        return out;
    }

    private void touch(List<String> key) {
        for (String p : key) packCache.get(p);
    }

    private boolean wanted(String path) {
        return currentSet.contains(path) || soonSet.contains(path);
    }

    private void schedule(List<String> key, int priority) {
        for (String path : key) {
            PackEntry e = packCache.get(path);
            if (e != null && e.artDone && e.skyDone) continue;
            if (inFlight.contains(path)) continue;
            File file = knownFiles.get(path);
            if (file == null) continue;
            inFlight.add(path);
            queue.add(new PackTask(path, file, currentSet.contains(path) ? 0 : priority));
        }
    }

    private void bump(List<String> key) {
        Set<String> set = new HashSet<String>(key);
        List<Task> raise = new ArrayList<Task>();
        Iterator<Task> it = queue.iterator();
        while (it.hasNext()) {
            Task t = it.next();
            if (t.priority > 0 && t.path != null && set.contains(t.path)) {
                it.remove();
                raise.add(t);
            }
        }
        for (Task t : raise) {
            t.priority = 0;
            queue.add(t);
        }
    }

    private void storeArt(String path, ArtPart art) {
        PackEntry e = packCache.get(path);
        if (e == null) {
            e = new PackEntry(path);
            packCache.put(path, e);
        }
        e.art = art;
        e.artDone = true;
        evictPacks();
    }

    private void storeSky(String path, SkyPart sky) {
        PackEntry e = packCache.get(path);
        if (e == null) {
            e = new PackEntry(path);
            packCache.put(path, e);
        }
        if (e.skyDone) skyBytes -= e.skyBytes;
        e.sky = sky;
        e.skyDone = true;
        e.skyBytes = sky == null ? 0 : sky.bytes;
        skyBytes += e.skyBytes;
        evictPacks();
    }

    private void evictPacks() {
        Iterator<Map.Entry<String, PackEntry>> it = packCache.entrySet().iterator();
        while ((packCache.size() > MAX_PACKS || skyBytes > MAX_SKY_BYTES) && it.hasNext()) {
            Map.Entry<String, PackEntry> en = it.next();
            skyBytes -= en.getValue().skyBytes;
            it.remove();
        }
    }

    private void putPile(List<String> key, SceneArt art, SkyArt sky) {
        pileCache.put(new ArrayList<String>(key), new Pile(art, sky));
        while (pileCache.size() > MAX_PILES) {
            Iterator<List<String>> it = pileCache.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    private void checkAssemble() {
        if (!gameLoaded) return;
        if (currentKey != null) {
            boolean artReady = true, skyReady = true;
            for (String p : currentKey) {
                PackEntry e = packCache.get(p);
                if (e == null || !e.artDone) artReady = false;
                if (e == null || !e.skyDone) skyReady = false;
            }
            SceneArt art = currentScene == null ? null : currentScene.art;
            SkyArt sky = currentScene == null ? null : currentScene.sky;
            boolean changed = false;
            if (art == null && artReady) {
                List<ArtPart> parts = new ArrayList<ArtPart>(currentKey.size());
                for (String p : currentKey) parts.add(packCache.get(p).art);
                art = assembleArt(parts, gameParts);
                changed = true;
            }
            if (sky == null && skyReady) {
                List<SkyPart> parts = new ArrayList<SkyPart>(currentKey.size());
                for (String p : currentKey) parts.add(packCache.get(p).sky);
                sky = assembleSky(parts, gameParts);
                changed = true;
            }
            if (changed) {
                currentScene = new SceneSource.Scene(art, sky);
                if (art != null && sky != null) putPile(currentKey, art, sky);
            }
        }
    }

    private void handleOom(String path) {
        synchronized (lock) {
            packCache.clear();
            skyBytes = 0;
            pileCache.clear();
            if (path != null) {
                PackEntry e = new PackEntry(path);
                e.art = ArtPart.EMPTY;
                e.artDone = true;
                e.sky = SkyPart.EMPTY;
                e.skyDone = true;
                packCache.put(path, e);
            }
            inFlight.remove(path);
            if (currentKey != null) {
                currentScene = new SceneSource.Scene(null, null);
                if (!closed) schedule(currentKey, 0);
            }
            checkAssemble();
        }
    }

    private void runGame() {
        GameParts gp;
        try {
            gp = readGame(game);
        } catch (OutOfMemoryError e) {
            gp = new GameParts(new Png[NAMES.length], null, null, null);
        } catch (RuntimeException e) {
            gp = new GameParts(new Png[NAMES.length], null, null, null);
        }
        synchronized (lock) {
            gameParts = gp;
            gameLoaded = true;
            checkAssemble();
        }
    }

    private void runPack(PackTask task) {
        String path = task.path;
        File file = task.file;
        boolean needArt, needSky;
        synchronized (lock) {
            if (!wanted(path)) {
                inFlight.remove(path);
                return;
            }
            PackEntry e = packCache.get(path);
            needArt = e == null || !e.artDone;
            needSky = e == null || !e.skyDone;
            if (!needArt && !needSky) {
                inFlight.remove(path);
                return;
            }
        }
        boolean folder = file.isDirectory();
        long size = 0, mtime = 0;
        if (!folder) {
            size = file.length();
            mtime = file.lastModified();
        }
        if (needArt && !folder) {
            DiskReader dr = openDisk(path, size, mtime);
            if (dr != null) {
                ArtPart cachedArt = null;
                try {
                    cachedArt = readArtPart(dr.in, dr.budget);
                } catch (OutOfMemoryError e) {
                    dr.close();
                    handleOom(path);
                    return;
                } catch (IOException | RuntimeException e) {
                    cachedArt = null;
                }
                if (cachedArt != null) {
                    synchronized (lock) {
                        storeArt(path, cachedArt);
                        checkAssemble();
                    }
                    needArt = false;
                    SkyPart cachedSky = null;
                    try {
                        cachedSky = readSkyPart(dr.in, dr.budget);
                    } catch (OutOfMemoryError e) {
                        dr.close();
                        handleOom(path);
                        return;
                    } catch (IOException | RuntimeException e) {
                        cachedSky = null;
                    }
                    if (cachedSky != null) {
                        synchronized (lock) {
                            storeSky(path, cachedSky);
                            inFlight.remove(path);
                            checkAssemble();
                        }
                        dr.touch();
                        dr.close();
                        return;
                    }
                    dr.close();
                } else {
                    dr.close();
                }
            }
        }
        PackFiles pack;
        try {
            pack = PackFiles.open(file);
        } catch (OutOfMemoryError e) {
            handleOom(path);
            return;
        } catch (IOException | RuntimeException | StackOverflowError e) {
            pack = null;
        }
        if (pack == null) {
            synchronized (lock) {
                if (needArt) storeArt(path, ArtPart.EMPTY);
                if (needSky) storeSky(path, SkyPart.EMPTY);
                inFlight.remove(path);
                checkAssemble();
            }
            return;
        }
        try {
            ArtPart art;
            if (needArt) {
                art = readArt(pack);
                synchronized (lock) {
                    storeArt(path, art);
                    checkAssemble();
                }
            } else {
                synchronized (lock) {
                    PackEntry e = packCache.get(path);
                    art = e == null ? ArtPart.EMPTY : e.art;
                }
            }
            synchronized (lock) {
                if (!wanted(path)) {
                    inFlight.remove(path);
                    return;
                }
                PackEntry e = packCache.get(path);
                needSky = e == null || !e.skyDone;
            }
            if (!needSky) {
                synchronized (lock) {
                    inFlight.remove(path);
                }
                return;
            }
            SkySpecs specs = skySpecs(pack);
            SkyArt.Picture skySun = null, skyMoon = null;
            if (!specs.specs.isEmpty()) {
                skySun = readSkySun(pack, specs.root);
                skyMoon = readSkyMoon(pack, specs.root);
            }
            SkyArt.Picture envSun = readEnvSun(pack);
            SkyArt.Picture envMoon = readEnvMoon(pack);
            SkyBuild build = new SkyBuild(path, file, size, mtime, art, folder, SKY_SIDE, specs.specs, skySun, skyMoon, envSun, envMoon);
            if (build.pending == 0) {
                synchronized (lock) {
                    finalizeBuild(build);
                }
                return;
            }
            for (int i = 0; i < build.sources.size(); i++) {
                boolean abandoned;
                synchronized (lock) {
                    abandoned = build.abandoned;
                }
                if (abandoned) {
                    synchronized (lock) {
                        layerDone(build, i, null);
                    }
                    continue;
                }
                String source = build.sources.get(i);
                byte[] data;
                try {
                    data = pack.read(source, PackFiles.MAX_PICTURE);
                } catch (IOException | RuntimeException e) {
                    data = null;
                }
                if (data == null) {
                    synchronized (lock) {
                        layerDone(build, i, null);
                    }
                    continue;
                }
                boolean submit;
                synchronized (lock) {
                    if (build.abandoned) {
                        layerDone(build, i, null);
                        continue;
                    }
                    submit = build.queued < threads;
                    if (submit) build.queued++;
                }
                if (submit) {
                    synchronized (lock) {
                        queue.add(new DecodeTask(path, currentSet.contains(path) ? 0 : task.priority, build, i, data));
                    }
                } else {
                    SkyArt.Picture pic;
                    try {
                        pic = skyPicture(data, SKY_SIDE);
                    } catch (OutOfMemoryError e) {
                        synchronized (lock) {
                            build.abandoned = true;
                            layerDone(build, i, null);
                        }
                        handleOom(path);
                        return;
                    } catch (IOException | RuntimeException e) {
                        pic = null;
                    }
                    synchronized (lock) {
                        layerDone(build, i, pic);
                    }
                }
            }
        } catch (OutOfMemoryError e) {
            handleOom(path);
        } catch (RuntimeException | StackOverflowError e) {
            synchronized (lock) {
                if (needArt) storeArt(path, ArtPart.EMPTY);
                if (needSky) storeSky(path, SkyPart.EMPTY);
                inFlight.remove(path);
                checkAssemble();
            }
        } finally {
            pack.close();
        }
    }

    private void runDecode(DecodeTask task) {
        SkyBuild build = task.build;
        boolean skip;
        synchronized (lock) {
            skip = build.abandoned || !wanted(task.path);
            if (skip) build.abandoned = true;
        }
        SkyArt.Picture pic = null;
        if (!skip) {
            try {
                pic = skyPicture(task.data, build.side);
            } catch (OutOfMemoryError e) {
                synchronized (lock) {
                    build.abandoned = true;
                    build.queued--;
                    layerDone(build, task.index, null);
                }
                handleOom(task.path);
                return;
            } catch (IOException | RuntimeException e) {
                pic = null;
            }
        }
        synchronized (lock) {
            build.queued--;
            layerDone(build, task.index, pic);
        }
    }

    private void layerDone(SkyBuild build, int index, SkyArt.Picture pic) {
        build.results[index] = pic;
        build.pending--;
        if (build.pending == 0) finalizeBuild(build);
    }

    private void finalizeBuild(SkyBuild build) {
        if (build.abandoned) {
            inFlight.remove(build.path);
            return;
        }
        List<SkyArt.Layer> layers = new ArrayList<SkyArt.Layer>();
        for (int i = 0; i < build.specs.size(); i++) {
            SkyArt.Picture pic = build.results[build.layerToUnique[i]];
            if (pic == null) continue;
            LayerSpec s = build.specs.get(i);
            layers.add(new SkyArt.Layer(pic, s.blend, s.turns, s.speed, s.ax, s.ay, s.az, s.fade));
        }
        SkyPart sky = new SkyPart(layers, build.skySun, build.skyMoon, build.envSun, build.envMoon);
        storeSky(build.path, sky);
        inFlight.remove(build.path);
        checkAssemble();
        if (!closed && !build.folder && cacheFolder != null) {
            queue.add(new CacheWriteTask(build.path, build.file, build.size, build.mtime, build.art, sky, build.folder));
        }
    }

    private static final class DiskReader {
        final DataInputStream in;
        final File file;
        final int[] budget = {MAX_CACHE_PIXELS};

        DiskReader(DataInputStream in, File file) {
            this.in = in;
            this.file = file;
        }

        void close() {
            try {
                in.close();
            } catch (IOException ignored) {
                // only read from
            }
        }

        void touch() {
            file.setLastModified(System.currentTimeMillis());
        }
    }

    private DiskReader openDisk(String path, long size, long mtime) {
        if (cacheFolder == null) return null;
        File f = new File(cacheFolder, Hash.hex(cacheKey(path, size, mtime)) + ".scene");
        if (!f.isFile()) return null;
        try {
            DataInputStream in = new DataInputStream(
                    new InflaterInputStream(new BufferedInputStream(new FileInputStream(f), 65536), new java.util.zip.Inflater(), 65536));
            return new DiskReader(in, f);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void writeDisk(String path, long size, long mtime, ArtPart art, SkyPart sky, boolean folder) {
        if (folder || cacheFolder == null) return;
        String name = Hash.hex(cacheKey(path, size, mtime)) + ".scene";
        File target = new File(cacheFolder, name);
        File tmp = new File(cacheFolder, name + ".tmp");
        try {
            cacheFolder.mkdirs();
            Deflater deflater = new Deflater(Deflater.BEST_SPEED);
            try (DataOutputStream out = new DataOutputStream(
                    new DeflaterOutputStream(new FileOutputStream(tmp), deflater, 65536))) {
                writeParts(out, art, sky);
            } finally {
                deflater.end();
            }
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            return;
        }
        cleanupCache();
    }

    private void cleanupCache() {
        if (cacheFolder == null) return;
        synchronized (cleanupLock) {
            File[] files = cacheFolder.listFiles();
            if (files == null) return;
            List<File> kept = new ArrayList<File>();
            long total = 0;
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".scene")) {
                    kept.add(f);
                    total += f.length();
                }
            }
            if (total <= MAX_CACHE_BYTES) return;
            Collections.sort(kept, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    long x = a.lastModified(), y = b.lastModified();
                    return x < y ? -1 : x > y ? 1 : 0;
                }
            });
            for (File f : kept) {
                if (total <= MAX_CACHE_BYTES) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        }
    }
}
