package dev.fastpacks.mix;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Checks the Pack Maker with generated packs. Argument: a folder to work in; it is emptied at the end. */
public final class MixSelfTest {
    private static final String A = "assets/minecraft/", SWORD = "textures/items/diamond_sword.png", IRON = "textures/items/iron_sword.png";
    private static final String ICONS = "textures/gui/icons.png", SKY = "mcpatcher/sky/world0/";
    private static int checks;
    private static File root;
    private static int caches;

    private MixSelfTest() {}

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        File base = args.length > 0 ? new File(args[0]) : new File(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(base.toPath());
        root = Files.createTempDirectory(base.toPath(), "mix-selftest-").toFile();
        dev.fastpacks.pack.SafeZips.setDirectory(new File(root, "repaired"));
        try {
            for (boolean modern : new boolean[] {true, false}) {
                pictures();
                duplicates(modern);
                crosshair(modern);
                sheets(modern);
                skies(modern);
                precedence(modern);
                pages(modern);
                wrapped(modern);
                hostile(modern);
                recipe(modern);
                damagedCache(modern);
                cancelling(modern);
            }
            models();
            connected();
            names();
            PaintSelfTest.run(root);
            System.out.println("Pack Maker checks: " + checks + " PASS");
        } finally {
            delete(root);
        }
    }

    // ---- generated pictures and packs

    private static Png noise(int w, int h, int seed) {
        Random r = new Random(seed);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = r.nextInt(4) == 0 ? 0 : 0xFF000000 | 16 + r.nextInt(224) << 16 | 16 + r.nextInt(224) << 8 | 16 + r.nextInt(224);
        return new Png(w, h, px);
    }

    /** Large soft patches, as a sky has. */
    private static Png patches(int w, int h, int seed) {
        int[] px = new int[w * h];
        Png small = noise(12, 8, seed);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = small.argb[y * 8 / h * 12 + x * 12 / w] | 0xFF000000;
        return new Png(w, h, px);
    }

    private static Png times(Png p, int k) {
        int[] px = new int[p.argb.length * k * k];
        for (int y = 0; y < p.height * k; y++) for (int x = 0; x < p.width * k; x++) px[y * p.width * k + x] = p.argb[y / k * p.width + x / k];
        return new Png(p.width * k, p.height * k, px);
    }

    private static byte[] png(Png p) {
        return Png.write(p.width, p.height, p.argb);
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> files(Object... pairs) {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1] instanceof Png ? png((Png) pairs[i + 1]) : pairs[i + 1] instanceof String ? text((String) pairs[i + 1]) : (byte[]) pairs[i + 1]);
        return out;
    }

    private static PackSource zip(String name, String prefix, Map<String, byte[]> files) throws IOException {
        File f = new File(root, name + ".zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(prefix + e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return new PackSource(f, name);
    }

    private static PackSource pack(String name, Object... pairs) throws IOException {
        return zip(name, A, files(pairs));
    }

    private static final Map<String, byte[]> GAME = files(SWORD, noise(16, 16, 1), IRON, noise(16, 16, 2), ICONS, noise(256, 256, 3),
            "textures/environment/sun.png", noise(32, 32, 4), "textures/blocks/glass.png", noise(16, 16, 5),
            "models/item/diamond_sword.json", "{\"parent\":\"builtin/generated\",\"textures\":{\"layer0\":\"items/diamond_sword\"}}");

    private static VanillaFiles game() {
        return new VanillaFiles() {
            @Override
            public InputStream open(String path) {
                byte[] d = path.startsWith(A) ? GAME.get(path.substring(A.length())) : null;
                return d == null ? null : new ByteArrayInputStream(d);
            }
        };
    }

    private static PackMaker maker(boolean modern, PackSource... packs) {
        PackMaker m = new PackMaker(modern, new File(root, "cache" + caches++), game());
        m.setPacks(Arrays.asList(packs));
        return m;
    }

    private static List<Look> looks(PackMaker m, String part) throws Exception {
        final List<List<Look>> out = new ArrayList<List<Look>>();
        final CountDownLatch done = new CountDownLatch(1);
        m.looks(m.catalogue().part(part), new LookListener() {
            @Override
            public void looks(Part p, List<Look> looks, int packsDone, int packsTotal, boolean finished) {
                out.add(looks);
                if (finished) done.countDown();
            }
        });
        check(done.await(60, TimeUnit.SECONDS), "looks of " + part + " never finished");
        return out.get(out.size() - 1);
    }

    private static Look of(List<Look> looks, PackSource pack) {
        for (Look l : looks) if (l.pack != null && l.pack.path().equals(pack.path())) return l;
        throw new AssertionError("no look from " + pack.name);
    }

    private static List<Picture> draw(PackMaker m, Look look) throws Exception {
        final List<List<Picture>> out = new ArrayList<List<Picture>>();
        final CountDownLatch done = new CountDownLatch(1);
        m.pictures(look, new PictureListener() {
            @Override
            public void pictures(Look l, List<Picture> pictures) {
                out.add(pictures);
                done.countDown();
            }
        });
        check(done.await(60, TimeUnit.SECONDS), "pictures never came");
        return out.get(0);
    }

    private static Map<String, byte[]> unzip(File f) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        try (ZipFile z = new ZipFile(f)) {
            java.util.Enumeration<? extends ZipEntry> all = z.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                out.put(e.getName(), PackFiles.readAll(z.getInputStream(e), 1 << 26));
            }
        }
        return out;
    }

    private static Map<String, byte[]> build(PackMaker m, Recipe r, PackSource... below) throws IOException {
        BuildOptions o = new BuildOptions(PackMaker.freeFile(root, "built"));
        List<File> files = new ArrayList<File>();
        for (PackSource p : below) files.add(p.file);
        o.below = files;
        return unzip(m.buildNow(r, o).file);
    }

    private static boolean same(int[] rect, Png p, Png q) {
        // both in 256ths; compared at the middle of every pixel of the finer one
        int n = Math.max(p.width, q.width) / 256;
        for (int y = rect[1] * n; y < (rect[1] + rect[3]) * n; y++) for (int x = rect[0] * n; x < (rect[0] + rect[2]) * n; x++)
            if (p.argb[(2 * y + 1) * p.height / (512 * n) * p.width + (2 * x + 1) * p.width / (512 * n)] != q.argb[(2 * y + 1) * q.height / (512 * n) * q.width + (2 * x + 1) * q.width / (512 * n)]) return false;
        return true;
    }

    // ---- checks

    private static void pictures() throws Exception {
        check(Previews.wrong() == null, "a preview does not fit: " + Previews.wrong());
        for (int[] s : new int[][] {{1, 1}, {7, 3}, {64, 64}}) {
            Png p = noise(s[0], s[1], s[0]), q = Png.read(png(p));
            check(p.width == q.width && p.height == q.height && Arrays.equals(p.argb, q.argb), "a picture changed on its way through PNG");
        }
        Png sky = patches(768, 512, 9), small = Png.shrunk(png(sky), 384, 256);
        boolean right = true;
        for (int i = 0; i < small.argb.length; i++) right &= small.argb[i] == sky.argb[i / 384 * 2 * 768 + i % 384 * 2];
        check(right, "a sky was shrunk wrongly");
    }

    private static void duplicates(boolean modern) throws Exception {
        Png sword = noise(16, 16, 10), hidden = new Png(16, 16, sword.argb.clone()), near = new Png(16, 16, sword.argb.clone()), other = noise(16, 16, 11), iron = noise(16, 16, 12);
        for (int i = 0; i < 256; i++) if (sword.argb[i] == 0) hidden.argb[i] = 0x00FF00FF;
            else near.argb[i] = sword.argb[i] + 0x020102;
        PackSource a = pack("a", SWORD, sword), b = pack("b", SWORD, times(sword, 4)), c = pack("c", SWORD, hidden), d = pack("d", SWORD, near), e = pack("e", SWORD, other);
        Png large = times(sword, 4);
        for (int i = 0; i < large.argb.length; i++) if (large.argb[i] != 0) large.argb[i] += (i & 1) == 0 ? 0x010100 : -0x010100;
        check(Print.close(large, sword) && !Print.close(large, other), "the same picture in two sizes");
        PackSource plain = pack("plain", SWORD, Png.read(GAME.get(SWORD))), full = pack("full", SWORD, sword, IRON, iron), empty = pack("empty", "textures/blocks/x.txt", "x");
        try (PackMaker m = maker(modern, a, b, c, d, e, plain, empty)) {
            List<Look> l = looks(m, "swords.diamond");
            check(l.size() == 3 && l.get(0).isDefault, "expected default and two looks, got " + l);
            Look first = of(l, b);
            check(first.alsoIn.equals(Arrays.asList("a", "c", "d")), "also in " + first.alsoIn);
            check(first.resolution == 64, "resolution " + first.resolution);
            check(looks(m, "swords.diamond").get(1).id.equals(first.id), "an id changed");
            List<Picture> p = draw(m, first);
            check(p.size() == 1 && p.get(0).width == 64, "a sword's picture");
            // the same picture and one more: the fuller pack stands for both
            m.setPacks(Arrays.asList(a, full, e));
            l = looks(m, "swords");
            check(l.size() == 3 && of(l, full).alsoIn.equals(Arrays.asList("a")), "a part of a fuller look is still listed: " + l);
        }
    }

    private static void crosshair(boolean modern) throws Exception {
        Png clear = noise(256, 256, 20), black = new Png(256, 256, clear.argb.clone());
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            boolean on = x == 7 || y == 7;
            clear.argb[y * 256 + x] = on ? 0xFFFFFFFF : 0;
            black.argb[y * 256 + x] = on ? 0xFFFFFFFF : 0xFF000000;
        }
        PackSource a = pack("a", ICONS, clear), b = pack("b", ICONS, black);
        try (PackMaker m = maker(modern, a, b)) {
            check(looks(m, "crosshair").size() == 2, "a crosshair on black is the same as on nothing");
            check(looks(m, "hearts").size() == 2, "equal hearts");
        }
    }

    private static void sheets(boolean modern) throws Exception {
        Png x = noise(512, 512, 30), y = noise(768, 768, 31), z = noise(256, 256, 32);
        PackSource a = pack("a", ICONS, x), b = pack("b", ICONS, y), c = pack("c", ICONS, z);
        try (PackMaker m = maker(modern, a, b, c)) {
            Recipe r = new Recipe();
            r.choose(of(looks(m, "hearts"), a));
            r.choose(of(looks(m, "crosshair"), b));
            for (int pass = 0; pass < 2; pass++) {
                Map<String, byte[]> out = pass == 0 ? build(m, r) : build(m, r, c);
                Png made = Png.read(out.get(A + ICONS));
                check(made.width == 1536, "the sheet should fit both sizes, is " + made.width);
                check(same(new int[] {52, 0, 9, 9}, made, x) && same(new int[] {16, 45, 9, 9}, made, x), "hearts come from the chosen pack");
                check(same(new int[] {0, 0, 15, 15}, made, y), "the crosshair comes from the other pack");
                Png rest = pass == 0 ? Png.read(GAME.get(ICONS)) : z;
                check(same(new int[] {52, 27, 9, 9}, made, rest) && same(new int[] {0, 64, 182, 5}, made, rest), "what was not chosen comes from below");
            }
        }
    }

    private static final String TIMES = "startFadeIn=4:00\nendFadeIn=5:00\nstartFadeOut=18:00\nendFadeOut=19:00\nblend=add\n";

    private static void skies(boolean modern) throws Exception {
        Png day = patches(768, 512, 40), night = patches(768, 512, 41);
        PackSource a = pack("a", SKY + "sky1.properties", TIMES + "source=./cloud.png\n", SKY + "cloud.png", day);
        PackSource twice = pack("twice", "optifine/sky/world0/sky1.properties", TIMES + "source=textures/deep/my sky.png\n", "textures/deep/my sky.png", times(day, 2));
        PackSource two = pack("two", SKY + "sky1.properties", TIMES + "source=./sky1.png\n", SKY + "sky1.png", day,
                SKY + "sky2.properties", TIMES + "source=./sky2.png\n", SKY + "sky2.png", night);
        PackSource escape = pack("escape", SKY + "sky1.properties", TIMES + "source=../../../../../secret.png\n");
        try (PackMaker m = maker(modern, a, twice, two, escape)) {
            List<Look> l = looks(m, "sky.world");
            check(l.size() == 3, "expected default and two skies, got " + l);
            check(of(l, twice).alsoIn.equals(Arrays.asList("a")), "the larger copy of a sky stands for both");
            List<Picture> p = draw(m, of(l, twice));
            check(!p.isEmpty() && p.get(0).label.equals("Noon"), "a sky shows its day first");
            Recipe r = new Recipe();
            r.choose(of(l, twice));
            Map<String, byte[]> out = build(m, r, two);
            Listing made = listing(m, out);
            check(made.sky[0].size() == 1, "only the chosen layer counts");
            check(out.containsKey(A + made.sky[0].get(0).picture) && Png.size(out.get(A + made.sky[0].get(0).picture))[0] == 1536, "the sky's picture comes along");
            check(out.containsKey(A + SKY + "sky2.properties"), "a layer from below is hidden");
        }
    }

    private static Listing listing(PackMaker m, Map<String, byte[]> files) throws IOException {
        return m.listing(zip("again" + checks, "", files));
    }

    private static void precedence(boolean modern) throws Exception {
        Png d1 = noise(16, 16, 50), i1 = noise(16, 16, 51), d2 = noise(32, 32, 52), i2 = noise(32, 32, 53);
        PackSource a = pack("a", SWORD, d1, SWORD + ".mcmeta", "{\"animation\":{}}", IRON, i1), b = pack("b", SWORD, d2, IRON, i2), c = pack("c", IRON, i2);
        try (PackMaker m = maker(modern, a, b, c)) {
            Recipe r = new Recipe();
            r.name("Test");
            r.choose(of(looks(m, "swords"), b));
            r.choose(of(looks(m, "swords.diamond"), a));
            Map<String, byte[]> out = build(m, r);
            check(Arrays.equals(Png.read(out.get(A + SWORD)).argb, d1.argb) && Arrays.equals(Png.read(out.get(A + IRON)).argb, i2.argb), "the smaller part wins over its group");
            check(out.containsKey(A + SWORD + ".mcmeta"), "the animation file comes along");
            check(new String(out.get("pack.mcmeta"), StandardCharsets.UTF_8).contains("\"pack_format\":1"), "pack.mcmeta");
            check(Png.size(out.get("pack.png"))[0] == 128, "pack.png");
            check(new String(out.get("sources.txt"), StandardCharsets.UTF_8).contains(": a (a.zip)"), "sources.txt");

            Recipe d = new Recipe();
            d.choose(looks(m, "swords.diamond").get(0));
            check(Arrays.equals(Png.read(build(m, d).get(A + SWORD)).argb, Png.read(GAME.get(SWORD)).argb), "the default look writes the game's own file");

            File one = new File(root, "one.zip"), two = new File(root, "two.zip");
            BuildOptions o = new BuildOptions(one), q = new BuildOptions(two);
            o.replace = q.replace = true;
            m.buildNow(r, o);
            m.buildNow(Recipe.parse(r.text()), q);
            check(Arrays.equals(Files.readAllBytes(one.toPath()), Files.readAllBytes(two.toPath())), "the same recipe gives the same bytes");
            q.replace = false;
            try {
                m.buildNow(r, q);
                check(false, "an existing pack was replaced");
            } catch (IOException expected) {
                check(true, "");
            }

            // the chosen pack is gone, another one has the same picture
            Recipe g = new Recipe();
            PackSource gone = pack("gone", IRON, i2);
            m.setPacks(Arrays.asList(gone, a));
            g.choose(of(looks(m, "swords.iron"), gone));
            Files.delete(gone.file.toPath());
            m.setPacks(Arrays.asList(a, c));
            check(Arrays.equals(Png.read(build(m, g).get(A + IRON)).argb, i2.argb), "another pack with the same look steps in");
            for (File f : root.listFiles()) check(!f.getName().endsWith(".tmp"), "a temporary file was left");
        }
    }

    private static void pages(boolean modern) throws Exception {
        String page = "font/unicode_page_04.png", main = "textures/font/ascii.png";
        Png p1 = noise(256, 256, 55), p2 = noise(256, 256, 56);
        PackSource a = pack("a", main, noise(128, 128, 57), "mcpatcher/" + page, p1), b = pack("b", main, noise(128, 128, 58), "textures/" + page, p2);
        try (PackMaker m = maker(modern, a, b)) {
            Recipe r = new Recipe();
            r.choose(of(looks(m, "font"), a));
            r.choose(of(looks(m, "font.unicode"), b));
            Map<String, byte[]> out = build(m, r, a);
            check(Arrays.equals(Png.read(out.get(A + "textures/" + page)).argb, p2.argb), "a page comes from the smaller part's pack");
            check(Arrays.equals(Png.read(out.get(A + "mcpatcher/" + page)).argb, p2.argb), "a page from below does not win");
        }
    }

    private static void wrapped(boolean modern) throws Exception {
        PackSource w = zip("w", "My Pack v2/inner/" + A, files(SWORD, noise(16, 16, 60)));
        File dir = new File(root, "folder pack " + modern);
        File f = new File(dir, A + SWORD);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), png(noise(16, 16, 61)));
        PackSource folder = new PackSource(dir, "folder");
        try (PackMaker m = maker(modern, w, folder)) {
            List<Look> l = looks(m, "swords.diamond");
            check(l.size() == 3, "a wrapped zip and a folder pack, got " + l);
            Recipe r = new Recipe();
            r.choose(of(l, w));
            check(build(m, r).containsKey(A + SWORD), "a wrapped pack can be taken from");
            r.choose(of(l, folder));
            check(build(m, r).containsKey(A + SWORD), "a folder pack can be taken from");
        }
    }

    private static void hostile(boolean modern) throws Exception {
        byte[] good = png(noise(16, 16, 70)), huge = good.clone(), cut = Arrays.copyOf(good, good.length / 2);
        // claims 16000 x 1600 pixels but has data for 16 x 16
        huge[18] = 0x3E;
        huge[19] = (byte) 0x80;
        huge[22] = 0x06;
        huge[23] = 0x40;
        PackSource ok = pack("ok", SWORD, good), big = pack("big", SWORD, huge), half = pack("half", SWORD, cut), none = pack("none", SWORD, new byte[0]), letters = pack("letters", SWORD, "not a picture");
        PackSource bomb = pack("bomb", SWORD, new byte[60 << 20], "mcpatcher/sky/world0/sky1.properties", new byte[8 << 20], "mcpatcher/ctm/x.properties", new byte[8 << 20]);
        PackSource leave = zip("leave", "", files("../../evil.png", good, A + "../../../evil.png", good, A + SWORD, png(noise(16, 16, 71))));
        File junk = new File(root, "junk.zip"), blank = new File(root, "blank.zip"), broken = new File(root, "broken.zip");
        Files.write(junk.toPath(), new byte[5000]);
        Files.write(blank.toPath(), new byte[0]);
        byte[] whole = Files.readAllBytes(ok.file.toPath());
        Files.write(broken.toPath(), Arrays.copyOf(whole, whole.length - 30));
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 100000; i++) deep.append("[");
        PackSource nest = pack("nest", "models/item/diamond_sword.json", deep.toString(), "blockstates/stone.json", deep.toString());
        try (PackMaker m = maker(modern, ok, big, half, none, letters, bomb, leave, nest, new PackSource(junk, "junk"), new PackSource(blank, "blank"),
                new PackSource(broken, "broken"), new PackSource(new File(root, "missing.zip"), "missing"))) {
            List<Look> l = looks(m, "swords.diamond");
            check(l.size() == 3, "only the two good swords count, got " + l);
            looks(m, "sky");
            looks(m, "blocks");
            Recipe r = new Recipe();
            r.choose(of(l, leave));
            for (String name : build(m, r).keySet()) check(PackFiles.safe(name), "an unsafe name was written: " + name);
        }
    }

    private static void recipe(boolean modern) throws Exception {
        Recipe r = Recipe.parse("{\"format\":3,\"future\":{\"x\":[1,2]},\"parts\":{\"swords\":{\"look\":\"abc\",\"pack\":\"C:/x.zip\",\"note\":\"keep\"},\"later.part\":{\"look\":\"q\"}}}");
        PackSource a = pack("a", SWORD, noise(16, 16, 80));
        try (PackMaker m = maker(modern, a)) {
            r.choose(of(looks(m, "swords"), a));
            File f = new File(root, "recipe.json");
            r.save(f);
            Recipe q = Recipe.load(f);
            for (String kept : new String[] {"future", "later.part", "keep", "\"format\": 3"}) check(q.text().contains(kept), "a recipe lost " + kept);
            check(of(looks(m, "swords"), a).matches(q.choice(m.catalogue().part("swords"))), "a saved choice is found again");
            check(q.effective(m.catalogue().part("swords.diamond")).packPath.equals(a.path()), "a group's choice counts for its parts");
            q.clear(m.catalogue().part("swords"));
            check(q.choice(m.catalogue().part("swords")) == null, "a choice taken back");
        }
        check(Recipe.load(new File(root, "no such file")).isEmpty(), "no file is an empty recipe");
        Catalogue c = Catalogue.of(modern);
        Recipe old = Recipe.parse("{\"parts\":{\"particles.crit\":{\"look\":\"c\",\"pack\":\"C:/c.zip\"},\"particles.rest\":{\"look\":\"r\",\"pack\":\"C:/r.zip\"}}}");
        check("c".equals(old.choice(c.part("particles.sharpness")).look) && "r".equals(old.choice(c.part("particles.bobber")).look), "particles that were one part keep their look");
        old.clear(c.part("particles.sharpness"));
        check(Recipe.parse(old.text()).choice(c.part("particles.sharpness")) == null, "only once");
        check(c.groups().get(0).id.equals("swords") && c.part("particles").children().get(0).id.equals("particles.sharpness") && c.part("tools").children().get(2).id.equals("tools.rod"), "what is used most comes first");
        try {
            Recipe.parse("{\"parts\":");
            check(false, "a damaged recipe was accepted");
        } catch (IOException expected) {
            check(true, "");
        }
    }

    private static void damagedCache(boolean modern) throws Exception {
        PackSource a = pack("a", SWORD, noise(16, 16, 90));
        File cache = new File(root, "damaged" + modern);
        String id = null;
        for (int pass = 0; pass < 4; pass++) {
            PackMaker m = new PackMaker(modern, cache, game());
            m.setPacks(Arrays.asList(a));
            String now = of(looks(m, "swords"), a).id;
            check(id == null || id.equals(now), "the cache changed a look");
            id = now;
            m.close();
            File f = new File(cache, modern ? "looks-1.8.9.bin" : "looks-1.7.10.bin");
            for (int i = 0; i < 100 && !f.isFile(); i++) Thread.sleep(20);
            Thread.sleep(50);
            byte[] d = Files.readAllBytes(f.toPath());
            if (pass == 1) d[d.length / 2] ^= 0x55;
            if (pass == 2) d = Arrays.copyOf(d, d.length / 3);
            Files.write(f.toPath(), d);
        }
    }

    private static void cancelling(boolean modern) throws Exception {
        PackSource[] many = new PackSource[60];
        for (int i = 0; i < many.length; i++) many[i] = pack("many" + i, SWORD, noise(64, 64, 100 + i));
        try (PackMaker m = maker(modern, many)) {
            final AtomicInteger calls = new AtomicInteger();
            Request r = m.looks(m.catalogue().part("swords"), new LookListener() {
                @Override
                public void looks(Part p, List<Look> looks, int packsDone, int packsTotal, boolean finished) {
                    calls.incrementAndGet();
                }
            });
            r.cancel();
            Thread.sleep(20);
            int before = calls.get();
            Thread.sleep(200);
            check(calls.get() == before, "a cancelled search still reports");
            check(looks(m, "swords").size() == many.length + 1, "a search after a cancelled one is complete");
        }
    }

    private static void models() throws Exception {
        String model = "{\"parent\":\"item/big\",\"textures\":{\"layer0\":\"items/diamond_sword\",\"glow\":\"items/iron_sword\"}}";
        PackSource a = pack("a", SWORD, noise(16, 16, 110), IRON, noise(16, 16, 111), "models/item/diamond_sword.json", model, "models/item/big.json", "{\"parent\":\"builtin/generated\"}");
        PackSource lacking = pack("lacking", SWORD, noise(16, 16, 112), "models/item/diamond_sword.json", "{\"parent\":\"item/not_there\"}");
        try (PackMaker m = maker(true, a, lacking)) {
            List<Look> l = looks(m, "swords.diamond");
            check(of(l, a).notes.contains("Models included"), "notes " + of(l, a).notes);
            check(!of(l, lacking).notes.isEmpty() && !of(l, lacking).notes.contains("Models included"), "a model without its parent is noted");
            Recipe r = new Recipe();
            r.choose(of(l, a));
            Map<String, byte[]> out = build(m, r);
            String made = new String(out.get(A + "models/item/diamond_sword.json"), StandardCharsets.UTF_8);
            check(!out.containsKey(A + IRON) && made.contains("mix/") && made.contains("items/diamond_sword"), "a model's other textures get names of their own: " + made);
            int extra = 0;
            for (String n : out.keySet()) if (n.contains("/mix/")) extra++;
            check(extra == 2, "the parent and the other texture come along: " + out.keySet());
            Recipe q = new Recipe();
            q.choose(of(l, lacking));
            check(!build(m, q).containsKey(A + "models/item/diamond_sword.json"), "a model that cannot work stays out");
            q.choose(l.get(0));
            check(new String(build(m, q, a).get(A + "models/item/diamond_sword.json"), StandardCharsets.UTF_8).contains("builtin"), "a model from below is covered by the game's own");
        }
    }

    private static void connected() throws Exception {
        String rule = "matchTiles=glass\nmethod=ctm\ntiles=0-2\n";
        PackSource a = pack("a", "textures/blocks/glass.png", noise(16, 16, 120), "mcpatcher/ctm/glass/glass.properties", rule, "mcpatcher/ctm/glass/0.png", noise(16, 16, 121),
                "mcpatcher/ctm/glass/1.png", noise(16, 16, 122), "mcpatcher/ctm/glass/2.png", noise(16, 16, 123));
        PackSource b = pack("b", "textures/blocks/glass.png", noise(16, 16, 124));
        for (boolean modern : new boolean[] {true, false}) try (PackMaker m = maker(modern, a, b)) {
            List<Look> l = looks(m, "blocks.glass");
            Recipe r = new Recipe();
            r.choose(of(l, a));
            int rules = 0, tiles = 0;
            for (String n : build(m, r).keySet()) if (n.contains("/ctm/mix_")) {
                if (n.endsWith(".properties")) rules++;
                else tiles++;
            }
            check(rules == 1 && tiles == 3, "connected glass comes along: " + rules + ", " + tiles);
            r.choose(of(l, b));
            byte[] hidden = build(m, r, a).get(A + "mcpatcher/ctm/glass/glass.properties");
            check(hidden != null && !new String(hidden, StandardCharsets.UTF_8).contains("matchTiles"), "a rule from below is hidden");
        }
    }

    private static void names() throws IOException {
        String[][] names = {{"My mix", "My mix.zip"}, {"a<b>:c/..\\d?.zip", "abc..d.zip"}, {"CON", "_CON.zip"}, {"com1.x", "_com1.x.zip"}, {"  . ", "My mix.zip"}, {null, "My mix.zip"}, {"x...", "x.zip"}};
        for (String[] n : names) check(PackMaker.freeFile(root, n[0]).getName().equals(n[1]), n[0] + " became " + PackMaker.freeFile(root, n[0]).getName());
        File f = PackMaker.freeFile(root, "taken");
        Files.write(f.toPath(), new byte[1]);
        check(PackMaker.freeFile(root, "taken").getName().equals("taken 2.zip"), "a taken name gets a number");
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File c : in) delete(c);
        f.delete();
    }
}
