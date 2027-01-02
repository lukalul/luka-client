package dev.fastpacks.mix;

import dev.fastpacks.scene.SceneArt;
import dev.fastpacks.scene.SceneSource;
import dev.fastpacks.scene.SkyArt;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Checks what the scene beside the pack list is made from. Arguments: a folder to work in, the game's own jar. */
public final class SceneSelfTest {
    private static final String A = "assets/minecraft/", T = A + "textures/";
    private static int checks;
    private static File root;

    private SceneSelfTest() {}

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static Png noise(int w, int h, long seed) {
        Random r = new Random(seed);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = r.nextInt() | 0xFF000000;
        return new Png(w, h, px);
    }

    private static byte[] bytes(Png p) {
        return Png.write(p.width, p.height, p.argb);
    }

    private static Png plain(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return new Png(w, h, px);
    }

    /** Names and contents (bytes or text) in turn. */
    private static File pack(String name, Object... files) throws IOException {
        File f = new File(root, name + ".zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(f))) {
            for (int i = 0; i < files.length; i += 2) {
                out.putNextEntry(new ZipEntry((String) files[i]));
                out.write(files[i + 1] instanceof byte[] ? (byte[]) files[i + 1] : ((String) files[i + 1]).getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return f;
    }

    private static int[] cut(SceneArt art, String name) {
        SceneArt.Area a = art.area(name);
        check(a != null, "no " + name);
        int[] out = new int[a.w * a.h];
        for (int y = 0; y < a.h; y++) System.arraycopy(art.argb, (a.y + y) * art.width + a.x, out, y * a.w, a.w);
        return out;
    }

    private static boolean same(SceneArt art, String name, Png p) {
        return Arrays.equals(cut(art, name), p.argb);
    }

    private static List<File> packs(File... packs) {
        return Arrays.asList(packs);
    }

    public static void main(String[] args) throws Exception {
        root = new File(args[0]);
        root.mkdirs();
        try (ZipFile jar = new ZipFile(args[1])) {
            final ZipFile game = jar;
            VanillaFiles vanilla = new VanillaFiles() {
                @Override public InputStream open(String path) throws IOException {
                    ZipEntry e = game.getEntry(path);
                    return e == null ? null : game.getInputStream(e);
                }
            };
            art(vanilla);
            sky(vanilla);
            source(vanilla);
        }
        System.out.println("Scene checks: " + checks + " PASS");
    }

    private static void art(VanillaFiles game) throws Exception {
        SceneArt none = SceneFiles.art(Collections.<File>emptyList(), game);
        check(none.width <= 2048 && none.height <= 2048 && Integer.bitCount(none.width) == 1 && Integer.bitCount(none.height) == 1, "a sheet of " + none.width + "x" + none.height);
        boolean[] taken = new boolean[none.width * none.height];
        for (String line : SceneArt.FILES) {
            SceneArt.Area a = none.area(line.split(" \\| ")[0]);
            check(a != null && a.w > 0 && a.h > 0 && a.x >= 0 && a.y >= 0 && a.x + a.w <= none.width && a.y + a.h <= none.height, "the game's own " + line);
            for (int y = a.y; y < a.y + a.h; y++) for (int x = a.x; x < a.x + a.w; x++) {
                if (taken[y * none.width + x]) check(false, line + " lies on another picture");
                taken[y * none.width + x] = true;
            }
        }
        check(none.area("sword").w == 16 && none.area("armor_1").w == 64 && none.area("armor_1").h == 32 && none.area("icons").w == 256, "pictures are never made larger");
        check((none.grass >>> 24) == 255 && (none.grass >> 8 & 255) > (none.grass & 255), "grass is green");

        Png sword = noise(128, 128, 1), huge = plain(512, 512, 0xFF336699), strip = noise(16, 64, 2), armor = noise(256, 128, 3), stone = noise(32, 32, 4);
        File top = pack("top", T + "items/diamond_sword.png", bytes(sword), T + "blocks/stone.png", bytes(huge), T + "blocks/dirt.png", bytes(strip),
                T + "blocks/cobblestone.png", "no picture", A + "textures/colormap/grass.png", bytes(plain(256, 256, 0xFF112233)));
        File low = pack("low", "My pack/" + T + "blocks/stone.png", bytes(stone), "My pack/" + T + "models/armor/diamond_layer_1.png", bytes(armor),
                "My pack/" + T + "blocks/cobblestone.png", bytes(stone), "My pack/pack.mcmeta", "{}");
        SceneArt both = SceneFiles.art(packs(top, low), game);
        check(same(both, "sword", sword), "the strongest pack's sword");
        check(same(both, "stone", plain(64, 64, 0xFF336699)), "a large picture is averaged down");
        check(Arrays.equals(cut(both, "dirt"), Arrays.copyOf(strip.argb, 256)), "the first frame of a strip");
        check(same(both, "cobblestone", stone), "a broken picture is taken from the next pack");
        check(same(both, "armor_1", armor), "a pack inside a folder of its zip");
        check(both.grass == 0xFF112233, "the pack's own colour of grass, " + Integer.toHexString(both.grass));
        check(Arrays.equals(cut(both, "pearl"), cut(none, "pearl")), "what no pack has comes from the game");
        check(same(SceneFiles.art(packs(low, top), game), "stone", stone), "the order of the packs counts");
        check(SceneFiles.art(packs(new File(root, "gone.zip")), game).area("sword").w == 16, "a pack that is gone");
        File folder = new File(root, "folder/" + T + "items");
        folder.mkdirs();
        Files.write(new File(folder, "diamond_sword.png").toPath(), bytes(stone));
        check(same(SceneFiles.art(packs(new File(root, "folder")), game), "sword", stone), "a pack that is a folder");
    }

    private static void sky(VanillaFiles game) throws Exception {
        SkyArt none = SceneFiles.sky(Collections.<File>emptyList(), game, 64);
        check(none.layers.isEmpty() && none.sun.width == 32 && none.moon.width == 32 && none.moon.height == 32, "the game's own sun and first moon");
        String s = A + "mcpatcher/sky/world0/";
        Png day = noise(192, 128, 5), sun = noise(64, 64, 6), moons = noise(256, 128, 7);
        File pack = pack("sky", s + "sky10.properties", "blend=add\nrotate=false", s + "sky10.png", bytes(plain(300, 200, 0xFF000011)),
                s + "sky1.properties", "startFadeIn=18:00\nendFadeIn=19:00\nendFadeOut=6:00\nblend=replace\nspeed=0.5\naxis=0.0 1.0 0.0\nsource=./night.png", s + "night.png", bytes(day),
                s + "sky2.properties", "source=./missing.png", s + "sky3.properties", "speed=-1", s + "sky3.png", bytes(day),
                s + "sun.png", bytes(sun), s + "moon_phases.png", bytes(moons));
        SkyArt art = SceneFiles.sky(packs(pack), game, 64);
        check(art.layers.size() == 2, "two layers can be shown, not " + art.layers.size());
        SkyArt.Layer first = art.layers.get(0), last = art.layers.get(1);
        check(first.blend.equals("replace") && first.turns && first.speed == 0.5F && !last.turns && last.blend.equals("add"), "in the order of their numbers");
        check(first.axisX == 0 && Math.abs(first.axisY - 1) < 1e-6 && first.axisZ == 0, "the axis as the game turns it");
        check(last.axisX == 1 && last.axisY == 0 && last.axisZ == 0, "the axis the game takes without one");
        check(first.strength(0) == 1 && first.strength(12000) == 0 && Math.abs(first.strength(18500) - 0.5F) < 0.01F && last.strength(12000) == 1, "the hours of a layer");
        check(Arrays.equals(first.sides.argb, day.argb), "a small sky stays as it is");
        check(last.sides.width == 192 && last.sides.height == 128 && last.sides.argb[500] == 0xFF000011, "a large one is made smaller");
        check(Arrays.equals(art.sun.argb, sun.argb) && art.moon.width == 64 && art.moon.argb[64] == moons.argb[256], "the pack's sun and first moon");
        File plain = pack("plain", T + "items/diamond_sword.png", bytes(noise(16, 16, 8)));
        check(SceneFiles.sky(packs(plain, pack), game, 64).layers.size() == 2, "the sky of a weaker pack");
    }

    private static SceneSource.Scene wait(SceneSource from, List<File> packs) throws Exception {
        for (int i = 0; i < 1000; i++) {
            long at = System.nanoTime();
            SceneSource.Scene s = from.scene(packs);
            check(System.nanoTime() - at < 50_000_000L, "asking never waits");
            if (s.art != null && s.sky != null) return s;
            Thread.sleep(5);
        }
        throw new AssertionError("nothing came");
    }

    private static void source(VanillaFiles game) throws Exception {
        File cache = new File(root, "scenes");
        File[] old = cache.listFiles();
        if (old != null) for (File f : old) f.delete();
        File top = new File(root, "top.zip"), low = new File(root, "low.zip"), sky = new File(root, "sky.zip");
        SceneSource from = new SceneFiles(game, cache, 3);
        SceneSource.Scene a = wait(from, packs(top));
        SceneSource.Scene again = from.scene(packs(top));
        check(again.art == a.art && again.sky == a.sky, "the same objects while nothing changes");
        from.soon(packs(sky, low));
        Thread.sleep(5000);
        SceneSource.Scene ready = from.scene(packs(sky));
        check(ready.art != null && ready.sky != null && ready.sky.layers.size() == 2, "what was likely is there at once");
        SceneSource.Scene pile = wait(from, packs(low, top));
        check(Arrays.equals(pile.art.argb, SceneFiles.art(packs(low, top), game).argb), "a pile looks as when it is read alone");
        from.close();
        from.close();
        File[] kept = cache.listFiles();
        check(kept != null && kept.length > 0, "packs are kept for the next time");

        from = new SceneFiles(game, cache, 3);
        SceneSource.Scene b = wait(from, packs(top));
        check(Arrays.equals(b.art.argb, a.art.argb), "and look the same then");
        from.close();

        for (File f : cache.listFiles()) Files.write(f.toPath(), new byte[] {1, 2, 3});
        from = new SceneFiles(game, cache, 3);
        check(Arrays.equals(wait(from, packs(top)).art.argb, a.art.argb), "damaged files are read from the pack again");
        from.close();

        Png other = noise(32, 32, 20);
        pack("top", T + "items/diamond_sword.png", bytes(other));
        top.setLastModified(top.lastModified() + 5000);
        from = new SceneFiles(game, cache, 3);
        check(same(wait(from, packs(top)).art, "sword", other), "a pack that changed is read again");
        from.close();
        int mine = 0;
        for (int i = 0; i < 100; i++) {
            mine = 0;
            for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().startsWith("luka scene") && t.isAlive()) mine++;
            if (mine == 0) break;
            Thread.sleep(20);
        }
        check(mine == 0, "closing ends its threads");
    }
}
