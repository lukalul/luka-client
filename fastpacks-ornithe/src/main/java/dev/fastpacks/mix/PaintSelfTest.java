package dev.fastpacks.mix;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Checks drawing textures: the tools, going back, the player's own folder and what a mix makes of it. Run by {@link MixSelfTest}. */
final class PaintSelfTest {
    private static final String A = "assets/minecraft/", SWORD = "textures/items/diamond_sword.png", STONE = "textures/blocks/stone.png", ICONS = "textures/gui/icons.png";
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;
    private static int checks;
    private static File root;

    private PaintSelfTest() {}

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    static void run(File folder) throws Exception {
        root = folder;
        tools();
        steps();
        areas();
        colours();
        frames();
        for (boolean modern : new boolean[] {true, false}) {
            store(modern);
            mix(modern);
            lend(modern);
        }
        rules();
        System.out.println("Painter checks: " + checks + " PASS");
    }

    private static Texture texture(String id) {
        Catalogue c = Catalogue.of(true);
        for (Slot s : c.slots) {
            Texture t = Texture.of(s, c);
            if (t != null && t.id.equals(id)) return t;
        }
        throw new AssertionError("no texture " + id);
    }

    private static Texture sword() {
        return texture("textures/items/diamond_sword");
    }

    private static Png noise(int w, int h, int seed) {
        Random r = new Random(seed);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = r.nextInt(4) == 0 ? 0 : 0xFF000000 | r.nextInt(1 << 24);
        return new Png(w, h, px);
    }

    private static Drawing empty() {
        return Drawing.of(sword(), null, null, 16, 16);
    }

    private static int count(Drawing d, int colour) {
        int n = 0;
        for (int c : d.argb(0)) if (c == colour) n++;
        return n;
    }

    private static void tools() {
        Drawing d = empty();
        check(d.width() == 16 && d.height() == 16 && d.frames() == 1, "empty size");
        d.begin(0);
        d.dot(0, 3, 4, 1, RED, false);
        check(d.end() && d.pixel(0, 3, 4) == RED && count(d, RED) == 1, "one pixel");
        d.begin(0);
        d.dot(0, 0, 0, 3, BLUE, true);
        d.end();
        check(count(d, BLUE) == 8 && d.pixel(0, 15, 1) == BLUE, "a dot at the edge, mirrored");
        d.begin(0);
        d.clear(0);
        d.line(0, 1, 2, 14, 9, 1, RED, false);
        d.end();
        check(count(d, RED) == 14 && d.pixel(0, 1, 2) == RED && d.pixel(0, 14, 9) == RED, "line");
        d.begin(0);
        d.clear(0);
        d.line(0, -30, 5, 40, 5, 1, RED, false);
        d.line(0, -100000, 5, 100000, 5, 1, BLUE, false);
        d.end();
        check(count(d, RED) == 16, "line from outside to outside");
        d.begin(0);
        d.clear(0);
        d.box(0, 12, 3, 4, 9, 1, RED, false, false);
        d.end();
        check(count(d, RED) == 2 * 9 + 2 * 5, "box");
        d.begin(0);
        d.fill(0, 6, 6, BLUE, false);
        d.end();
        check(count(d, BLUE) == 7 * 5 && d.pixel(0, 0, 0) == 0, "fill stops at the edge of a colour");
        d.begin(0);
        d.fill(0, 6, 6, BLUE, false);
        check(!d.end(), "filling with the same colour is no step");
        d.begin(0);
        d.fill(0, 0, 0, RED, true);
        d.end();
        check(count(d, RED) == 256 - 35, "fill everywhere");
        Drawing n = Drawing.of(sword(), noise(16, 16, 5), null, 16, 16), was = n.copy();
        n.begin(0);
        n.flip(0);
        check(!n.samePixels(was) && n.pixel(0, 0, 3) == was.pixel(0, 15, 3), "flip");
        n.flip(0);
        check(!n.end() && n.samePixels(was), "flip twice");
        n.begin(0);
        n.shift(0, 3, -2);
        check(n.pixel(0, 3, 14) == was.pixel(0, 0, 0), "shift comes in at the other side");
        n.shift(0, -3, 2);
        check(!n.end(), "shift back");
        n.begin(Drawing.ALL);
        n.resize(64, 64);
        n.end();
        check(n.width() == 64 && n.pixel(0, 7, 9) == was.pixel(0, 1, 2), "larger");
        n.begin(Drawing.ALL);
        n.resize(16, 16);
        n.end();
        check(n.samePixels(was), "smaller again");
        StringBuilder sizes = new StringBuilder();
        for (int[] s : Drawing.of(sword(), noise(48, 48, 1), null, 16, 16).sizes()) sizes.append(s[0]).append(' ');
        check(sizes.toString().equals("16 32 48 64 128 256 512 "), "sizes " + sizes);
        check(n.sizeName().equals("16x"), "size name");
    }

    /** Random work can be taken back completely and done again. */
    private static void steps() {
        Random r = new Random(11);
        Drawing d = Drawing.of(sword(), noise(32, 32, 9), null, 16, 16), first = d.copy();
        check(!d.changed() && d.undo() == -2 && d.redo() == -2, "nothing to take back");
        int steps = 0;
        for (int i = 0; i < 300; i++) {
            boolean all = i % 40 == 7;
            d.begin(all ? Drawing.ALL : 0);
            int x = r.nextInt(d.width()), y = r.nextInt(d.height()), c = r.nextInt();
            switch (all ? 5 : r.nextInt(5)) {
                case 0: d.dot(0, x, y, 1 + r.nextInt(4), c, r.nextBoolean()); break;
                case 1: d.line(0, x, y, r.nextInt(40) - 4, r.nextInt(40) - 4, 1, c, false); break;
                case 2: d.fill(0, x, y, c, r.nextBoolean()); break;
                case 3: d.shift(0, 1, 1); break;
                case 4: d.box(0, x, y, r.nextInt(32), r.nextInt(32), 2, c, false, r.nextBoolean()); break;
                default: if (d.width() == 32) d.resize(16, 16); else d.resize(32, 32);
            }
            if (d.end()) steps++;
        }
        Drawing last = d.copy();
        check(d.changed(), "changed");
        d.saved();
        int back = 0;
        while (d.undo() != -2) back++;
        check(back == steps && d.samePixels(first) && d.changed(), "back to the start");
        int again = 0;
        while (d.redo() != -2) again++;
        check(again == steps && d.samePixels(last) && !d.changed(), "and forth to the saved state");
        d.undo();
        d.begin(0);
        d.dot(0, 0, 0, 1, d.pixel(0, 0, 0) ^ 0xFF, false);
        d.end();
        check(!d.canRedo() && d.changed(), "a new step ends the way forth");
        d.begin(0);
        d.clear(0);
        d.cancel();
        check(!d.busy() && d.pixel(0, 0, 0) != 0, "a cancelled step");
        // large pictures keep fewer steps, never none
        Drawing big = Drawing.of(texture("textures/entity/steve"), noise(1024, 1024, 3), null, 64, 64);
        for (int i = 0; i < 12; i++) {
            big.begin(Drawing.ALL);
            big.recolour(20, 1, 1);
            big.end();
        }
        int kept = 0;
        while (big.undo() != -2) kept++;
        check(kept >= 1 && kept < 12, "steps kept for a large picture: " + kept);
    }

    private static void areas() {
        Texture hearts = texture("textures/gui/icons@hearts.normal");
        check(hearts.sheet() && hearts.unitsWide == 72 && hearts.unitsHigh == 9 && hearts.label.equals("Health hearts"), "hearts area");
        Png sheet = noise(512, 512, 8);
        Drawing d = Drawing.of(hearts, sheet, null, 0, 0);
        check(d.width() == 144 && d.height() == 18 && d.sizeName().equals("32x"), "area size");
        check(d.pixel(0, 0, 0) == sheet.argb[32] && d.pixel(0, 72, 5) == sheet.argb[5 * 512 + 104], "area pixels");
        check(d.editable(0, 0) && !d.editable(40, 3) && d.editable(72, 3) && d.pixel(0, 40, 3) == 0, "between the hearts nothing is drawn");
        d.begin(0);
        d.line(0, 0, 4, 143, 4, 1, RED, false);
        d.end();
        check(count(d, RED) == 36 + 72, "a line leaves the gap alone");
        d.begin(0);
        d.shift(0, 1, 0);
        d.flip(0);
        d.end();
        check(d.pixel(0, 40, 4) == 0 && count(d, RED) == 108, "moving stays inside the areas");
        d.begin(Drawing.ALL);
        d.resize(72, 9);
        d.end();
        check(d.sizeName().equals("16x") && !d.editable(20, 3) && d.editable(36, 3), "area after another size");
        Picture shown = Previews.board(hearts, d, sheet);
        check(shown.width == 29 && shown.height == 19, "the hearts as the game shows them");
        Texture poison = texture("textures/gui/icons@hearts.poison");
        Picture p = Previews.board(poison, Drawing.of(poison, null, null, 0, 0), sheet);
        check(p.argb[0] == Drawing.at(sheet, 16.5, 0.5), "the background of poison hearts comes from the sheet");
        for (Part part : Catalogue.of(true).all) for (Slot s : part.own) {
            Texture t = Texture.of(s, Catalogue.of(true));
            if (t == null || !t.sheet()) continue;
            check(Previews.board(t, Drawing.of(t, sheet, null, 0, 0), sheet).argb.length > 0, t.id);
        }
    }

    private static void colours() {
        Random r = new Random(2);
        float[] hsv = new float[3];
        for (int i = 0; i < 2000; i++) {
            int c = 0xFF000000 | r.nextInt(1 << 24);
            Drawing.hsv(c, hsv);
            check(Drawing.rgb(hsv[0], hsv[1], hsv[2]) == c, "colour there and back " + Integer.toHexString(c));
        }
        check(Drawing.hex("#ff8000") == 0xFFFF8000 && Drawing.hex("80ff8000") == 0x80FF8000 && Drawing.hex("ff80") == null && Drawing.hex("gg8000") == null, "typed colours");
        check(Drawing.hex(0xFF01AB20).equals("#01AB20") && Drawing.hex(0x1001AB20).equals("#1001AB20"), "written colours");
        Drawing d = Drawing.of(sword(), new Png(16, 16, new int[256]), null, 16, 16);
        d.begin(0);
        d.box(0, 0, 0, 15, 7, 1, RED, false, true);
        d.box(0, 0, 8, 3, 9, 1, 0xFF010101, false, true);
        d.end();
        check(Arrays.equals(d.palette(0, 8), new int[] {0xFF010101, RED}), "palette");
        d.begin(0);
        d.recolour(120, 1, 1);
        check(d.pixel(0, 1, 1) == 0xFF00FF00 && d.pixel(0, 9, 9) == 0, "red turned to green");
        d.restore();
        d.recolour(0, 0, 1);
        check(d.pixel(0, 1, 1) == 0xFFFFFFFF, "no colour left");
        d.restore();
        d.recolour(0, 1, 1);
        check(!d.end(), "sliders in the middle change nothing");
    }

    private static void frames() {
        Texture fire = texture("textures/blocks/fire_layer_0");
        String text = "{\"animation\":{\"frametime\":2,\"frames\":[2,{\"index\":0,\"time\":5},1]}}";
        Drawing d = Drawing.of(fire, noise(16, 48, 4), text, 16, 16);
        check(d.frames() == 3 && d.height() == 16, "frames of a strip");
        check(d.frameAt(0) == 2 && d.frameAt(2) == 0 && d.frameAt(6) == 0 && d.frameAt(7) == 1 && d.frameAt(9) == 2, "order of the frames");
        Drawing was = d.copy();
        d.begin(1);
        d.clear(1);
        d.end();
        check(Arrays.equals(d.argb(0), was.argb(0)) && Arrays.equals(d.argb(2), was.argb(2)) && !Arrays.equals(d.argb(1), was.argb(1)), "only the chosen frame");
        check(d.undo() == 1 && d.samePixels(was), "back in that frame");
        d.begin(Drawing.ALL);
        d.line(Drawing.ALL, 2, 3, 9, 3, 1, 0xFF123456, true);
        d.fill(Drawing.ALL, 2, 3, 0xFF654321, false);
        d.end();
        boolean painted = true;
        for (int f = 0; f < 3; f++) painted &= d.pixel(f, 5, 3) == 0xFF654321 && d.pixel(f, 13, 3) == 0xFF654321 && d.pixel(f, 5, 9) == was.pixel(f, 5, 9);
        check(painted, "tools reach every frame");
        check(d.undo() == Drawing.ALL && d.samePixels(was), "one step back for all frames");
        d.begin(Drawing.ALL);
        d.repeat(1);
        d.end();
        check(Arrays.equals(d.argb(0), was.argb(1)) && Arrays.equals(d.argb(2), was.argb(1)), "one frame copied to all");
        d.undo();
        Drawing single = Drawing.of(fire, noise(16, 16, 6), null, 16, 16), one = single.copy();
        single.begin(Drawing.ALL);
        single.become(was);
        single.end();
        check(single.frames() == 3 && single.frameAt(0) == 2, "an original with frames brings its timing");
        single.undo();
        check(single.samePixels(one) && single.animation() == null && single.frameAt(5) == 0, "and takes it away again");
        check(Drawing.of(fire, noise(16, 48, 4), "{broken", 16, 16).frameAt(1) == 1, "a damaged animation file");
        check(Drawing.of(fire, noise(16, 48, 4), null, 16, 16).animation() != null, "a strip always gets its animation file");
        check(Drawing.of(sword(), noise(2048, 2048, 4), null, 16, 16).width() == 1024, "a huge picture is made smaller");
    }

    // ---- the folder and the mix

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] png(Png p) {
        return Png.write(p.width, p.height, p.argb);
    }

    private static final Map<String, byte[]> GAME = new HashMap<String, byte[]>();

    static {
        GAME.put(SWORD, png(noise(16, 16, 21)));
        GAME.put(STONE, png(noise(16, 16, 22)));
        GAME.put(ICONS, png(noise(256, 256, 23)));
        GAME.put("models/item/diamond_sword.json", text("{\"parent\":\"builtin/generated\",\"textures\":{\"layer0\":\"items/diamond_sword\"}}"));
    }

    private static PackMaker maker(boolean modern) {
        return new PackMaker(modern, new File(root, "paint-cache" + checks), new VanillaFiles() {
            @Override
            public InputStream open(String path) {
                byte[] d = path.startsWith(A) ? GAME.get(path.substring(A.length())) : null;
                return d == null ? null : new ByteArrayInputStream(d);
            }
        });
    }

    private static File pack(String name, Object... files) throws IOException {
        File f = new File(root, "paint-" + name + ".zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(f.toPath()))) {
            for (int i = 0; i < files.length; i += 2) {
                z.putNextEntry(new ZipEntry(A + files[i]));
                z.write(files[i + 1] instanceof Png ? png((Png) files[i + 1]) : text((String) files[i + 1]));
                z.closeEntry();
            }
        }
        return f;
    }

    private static Original open(PackMaker m, Texture t, Recipe r, List<File> below, Drawn drawn) throws Exception {
        final Object[] out = new Object[1];
        final CountDownLatch done = new CountDownLatch(1);
        m.open(t, null, r, below, drawn.on(), new OriginalListener() {
            @Override
            public void opened(Original original) {
                out[0] = original;
                done.countDown();
            }

            @Override
            public void failed(IOException error) {
                out[0] = error;
                done.countDown();
            }
        });
        check(done.await(30, TimeUnit.SECONDS) && out[0] instanceof Original, "opened " + t + " " + out[0]);
        return (Original) out[0];
    }

    private static Map<String, byte[]> build(PackMaker m, Recipe r, List<File> below, Drawn drawn) throws IOException {
        BuildOptions o = new BuildOptions(PackMaker.freeFile(root, "painted"));
        o.below = below;
        o.drawn = drawn.on();
        File f = m.buildNow(r, o).file;
        Map<String, byte[]> out = new HashMap<String, byte[]>();
        try (ZipFile z = new ZipFile(f)) {
            for (ZipEntry e : Collections.list(z.entries())) out.put(e.getName(), PackFiles.readAll(z.getInputStream(e), 1 << 26));
        }
        return out;
    }

    private static Texture in(PackMaker m, String part) {
        return m.textures(m.catalogue().part(part)).get(0);
    }

    private static void store(boolean modern) throws Exception {
        PackMaker m = maker(modern);
        File folder = new File(root, "drawn-store" + modern);
        Drawn drawn = new Drawn(m.catalogue(), folder);
        Texture sword = in(m, "swords.diamond"), hearts = in(m, "hearts.normal"), fire = in(m, "blocks.fire");
        check(drawn.isEmpty() && drawn.stamp().isEmpty() && drawn.on().isEmpty(), "nothing drawn yet");
        check(m.textures(m.catalogue().part("sounds")).isEmpty() && m.textures(m.catalogue().part("tools.diamond")).size() == 4, "textures of a part");
        Drawing d = Drawing.of(sword, noise(32, 32, 1), null, 16, 16), f = Drawing.of(fire, noise(16, 64, 2), "{\"animation\":{\"frametime\":3}}", 16, 16);
        drawn.save(sword, d);
        drawn.save(hearts, Drawing.of(hearts, noise(256, 256, 3), null, 0, 0));
        drawn.save(fire, f);
        String stamp = drawn.stamp();
        Drawn again = new Drawn(m.catalogue(), folder);
        check(again.on().size() == 3 && again.stamp().equals(stamp), "read again");
        Original o = open(m, sword, new Recipe(), Collections.<File>emptyList(), again);
        check(o.own && o.drawing.samePixels(d) && !o.plain.samePixels(d), "the drawing comes back");
        o = open(m, fire, new Recipe(), Collections.<File>emptyList(), again);
        check(o.drawing.samePixels(f) && o.drawing.animation().contains("frametime"), "with its frames");
        o = open(m, hearts, new Recipe(), Collections.<File>emptyList(), again);
        check(o.drawing.width() == 72 && o.shown(o.drawing).width == 29 && !o.drawing.canUndo(), "and an area of a sheet");
        check(again.use(m.catalogue().part("swords"), false) && !again.on(sword) && again.has(sword) && !again.stamp().equals(stamp), "left out");
        check(!new Drawn(m.catalogue(), folder).on(sword), "and still left out next time");
        check(again.use(sword.part, true) && again.stamp().equals(stamp) && !again.use(sword.part, true), "used again");
        again.remove(fire);
        Texture crit = in(m, "particles.crit"), sharp = in(m, "particles.sharpness"), water = in(m, "particles.water");
        File sheets = new File(root, "drawn-split" + modern), dir = new File(sheets, "textures/particle");
        check(dir.mkdirs() || dir.isDirectory(), "a folder");
        Png both = noise(64, 32, 9), rest = noise(256, 256, 10);
        Files.write(new File(dir, "particles@particles.crit.png").toPath(), Png.write(64, 32, both.argb));
        Files.write(new File(dir, "particles@particles.rest.png").toPath(), Png.write(256, 256, rest.argb));
        for (int turn = 0; turn < 2; turn++) {
            Drawn parted = new Drawn(m.catalogue(), sheets);
            check(parted.on().size() == 10, "drawings of several particles are parted, " + parted.on().size());
            Drawing left = open(m, crit, new Recipe(), Collections.<File>emptyList(), parted).drawing, right = open(m, sharp, new Recipe(), Collections.<File>emptyList(), parted).drawing;
            check(left.width() == 32 && left.pixel(0, 3, 5) == both.argb[5 * 64 + 3] && right.pixel(0, 3, 5) == both.argb[5 * 64 + 35], "each with its own pixels");
            check(open(m, water, new Recipe(), Collections.<File>emptyList(), parted).drawing.pixel(0, 2, 20) == rest.argb[36 * 256 + 2], "and the others");
        }
        check(again.of(m.catalogue().part("blocks")).isEmpty() && new Drawn(m.catalogue(), folder).on().size() == 2, "forgotten");
        final List<String> thumbs = Collections.synchronizedList(new ArrayList<String>());
        Request r = m.thumbs(m.textures(m.catalogue().part("swords")), null, new Recipe(), Collections.<File>emptyList(), again.on(), new ThumbListener() {
            @Override
            public void thumb(Texture t, Picture p) {
                thumbs.add(t.id + p.width);
            }
        });
        for (int i = 0; i < 500 && !r.finished(); i++) Thread.sleep(10);
        check(thumbs.equals(Collections.singletonList(sword.id + 32)), "small pictures " + thumbs);
        m.close();
    }

    private static void mix(boolean modern) throws Exception {
        PackMaker m = maker(modern);
        Png there = noise(16, 16, 31), sheet = noise(512, 512, 32);
        File below = pack("below" + modern, SWORD, there, SWORD + ".mcmeta", "{}", ICONS, sheet);
        List<File> packs = Collections.singletonList(below);
        Drawn drawn = new Drawn(m.catalogue(), new File(root, "drawn-mix" + modern));
        Texture sword = in(m, "swords.diamond"), hearts = in(m, "hearts.normal"), cross = in(m, "crosshair");
        Original o = open(m, sword, new Recipe(), packs, drawn);
        check(!o.own && o.from != null && Arrays.equals(o.drawing.argb(0), there.argb), "starts from the pack that is on");
        o.drawing.begin(0);
        o.drawing.dot(0, 8, 8, 2, RED, false);
        o.drawing.end();
        drawn.save(sword, o.drawing);
        Original h = open(m, hearts, new Recipe(), packs, drawn), c = open(m, cross, new Recipe(), packs, drawn);
        check(h.drawing.width() == 144 && c.drawing.width() == 32, "areas in the size of the pack");
        h.drawing.begin(0);
        h.drawing.fill(0, 0, 0, RED, true);
        h.drawing.end();
        c.drawing.begin(Drawing.ALL);
        c.drawing.resize(64, 64);
        c.drawing.box(0, 0, 0, 63, 63, 3, BLUE, false, false);
        c.drawing.end();
        drawn.save(hearts, h.drawing);
        drawn.save(cross, c.drawing);
        Map<String, byte[]> out = build(m, new Recipe(), packs, drawn);
        check(Arrays.equals(Png.read(out.get(A + SWORD)).argb, o.drawing.argb(0)) && !out.containsKey(A + SWORD + ".mcmeta"), "the drawn sword is in the mix");
        Png made = Png.read(out.get(A + ICONS));
        check(made.width == 1024 && Drawing.at(made, 0.1, 0.1) == BLUE && Drawing.at(made, 15.9, 15.9) == BLUE, "the crosshair in its own size");
        check(Drawing.at(made, 16.1, 0.1) == RED && Drawing.at(made, 16.2, 9.2) == Drawing.at(sheet, 16.2, 9.2) && Drawing.at(made, 40, 3) == Drawing.at(sheet, 40, 3), "the hearts, and nothing beside them");
        check(new String(out.get("sources.txt"), StandardCharsets.UTF_8).contains("Diamond sword: drawn"), "the list names it");
        // a drawing beats a chosen look, and the look comes back without it
        Recipe r = Recipe.parse("{\"parts\":{\"swords\":{\"look\":\"x\",\"pack\":\"" + pack("chosen" + modern, SWORD, noise(32, 32, 33), ICONS, noise(256, 256, 34)).getPath().replace('\\', '/') + "\"}}}");
        check(Arrays.equals(Png.read(build(m, r, packs, drawn).get(A + SWORD)).argb, o.drawing.argb(0)), "drawing over a look");
        drawn.use(sword.part, false);
        check(Png.read(build(m, r, packs, drawn).get(A + SWORD)).width == 32, "the look without the drawing");
        drawn.use(sword.part, true);
        Files.write(new File(root, "drawn-mix" + modern + "/" + sword.id + ".png").toPath(), text("no picture"));
        check(Png.read(build(m, r, packs, drawn).get(A + SWORD)).width == 32, "a damaged drawing is left out");
        drawn.remove(sword);
        drawn.remove(hearts);
        drawn.remove(cross);
        boolean nothing = false;
        try {
            build(m, new Recipe(), packs, drawn);
        } catch (IOException e) {
            nothing = true;
        }
        check(nothing, "nothing drawn and nothing chosen");
        m.close();
    }

    /** One item in the look of another. */
    private static void lend(boolean modern) throws Exception {
        PackMaker m = maker(modern);
        Catalogue c = m.catalogue();
        Part stone = c.part("swords.stone"), diamond = c.part("swords.diamond");
        List<Part> from = m.lenders(stone);
        check(from.get(0) == diamond && from.size() > 8 && !from.contains(stone) && !from.contains(c.part("potions.liquid")) && from.indexOf(c.part("throwables.pearl")) > 3, "who lends to a sword " + from);
        check(m.lenders(c.part("swords")).isEmpty() && m.lenders(c.part("potions.splash")).isEmpty() && m.lenders(c.part("armor.leather")).isEmpty() && m.lenders(c.part("sky")).isEmpty(), "and to whom nobody does");
        check(m.lenders(c.part("tools.iron")).size() == 4 && m.lenders(c.part("armor.chain")).size() == 3, "tools and armor of other materials");
        Map<Texture, Texture> tools = m.lent(c.part("tools.stone"), c.part("tools.gold")), armor = m.lent(c.part("armor.iron"), c.part("armor.diamond"));
        check(tools.size() == 4 && armor.size() == 6, "every picture of them");
        for (Map<Texture, Texture> all : Arrays.asList(tools, armor)) for (Map.Entry<Texture, Texture> e : all.entrySet())
            check(e.getValue().id.equals(e.getKey().id.replace("stone_", "gold_").replace("iron_", "diamond_")), e.toString());

        // the look of a diamond sword with frames, from a pack that is not on, for the stone sword
        String to = "textures/items/stone_sword.png";
        Png look = noise(32, 96, 41), own = noise(16, 16, 42);
        File pack = pack("lend" + modern, SWORD, look, SWORD + ".mcmeta", "{\"animation\":{\"frametime\":2}}"), below = pack("lend-below" + modern, to, own, SWORD, noise(16, 16, 43));
        File folder = new File(root, "drawn-lend" + modern);
        Drawn drawn = new Drawn(c, folder);
        Recipe r = Recipe.parse("{\"parts\":{\"swords.diamond\":{\"look\":\"x\",\"pack\":\"" + pack.getPath().replace('\\', '/') + "\"}}}");
        Map.Entry<Texture, Texture> pair = m.lent(stone, diamond).entrySet().iterator().next();
        Texture target = pair.getKey();
        Original o = open(m, pair.getValue(), r, Collections.singletonList(below), drawn);
        drawn.save(target, o.drawing, new Drawn.Origin(diamond.id, "abc", "Some pack"));
        Map<String, byte[]> out = build(m, new Recipe(), Collections.singletonList(below), drawn);
        check(Arrays.equals(Png.read(out.get(A + to)).argb, look.argb) && text(out, A + to + ".mcmeta").contains("frametime") && !out.containsKey(A + SWORD), "the stone sword looks like the other one");
        check(text(out, "sources.txt").contains("Stone sword: the look of Diamond sword from Some pack"), "the list says so");
        Drawn again = new Drawn(c, folder);
        check(again.origin(target).equals(new Drawn.Origin("swords.diamond", "abc", "Some pack")) && again.origin(in(m, "swords.iron")) == null, "known next time");
        again.save(target, o.drawing);
        check(again.origin(target) == null && new Drawn(c, folder).origin(target) == null, "drawn on by hand it is the player's own");
        again.save(target, o.drawing, new Drawn.Origin("swords.diamond", "", ""));
        again.remove(target);
        check(again.origin(target) == null && !new File(folder, target.id + ".png.from").exists(), "nothing is left of it");
        m.close();
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.get(name), StandardCharsets.UTF_8);
    }

    /** Rules and models of the packs below that would show something else are switched off, the others stay. */
    private static void rules() throws Exception {
        PackMaker m = maker(true);
        String ctm = "mcpatcher/ctm/", cit = "mcpatcher/cit/";
        File below = pack("rules", STONE, noise(16, 16, 41), SWORD, noise(16, 16, 42), ctm + "a.properties", "matchTiles=stone\nmethod=random\ntiles=0-1", ctm + "b.properties",
                "matchBlocks=1\nmethod=random\ntiles=0-1", ctm + "glass.properties", "matchBlocks=20\nmethod=ctm\ntiles=0-1", ctm + "0.png", noise(16, 16, 43), ctm + "1.png", noise(16, 16, 44),
                cit + "s.properties", "type=item\nitems=diamond_sword\ntexture=x", cit + "named.properties", "type=item\nitems=276\nnbt.display.Name=Best\ntexture=x", cit + "x.png", noise(16, 16, 45), "textures/items/other_sword.png", noise(16, 16, 48),
                "models/item/diamond_sword.json", "{\"parent\":\"builtin/generated\",\"textures\":{\"layer0\":\"items/other_sword\"}}");
        List<File> packs = Collections.singletonList(below);
        Drawn drawn = new Drawn(m.catalogue(), new File(root, "drawn-rules"));
        Texture stone = null;
        for (Texture t : m.textures(m.catalogue().part("blocks.stone"))) if (t.id.endsWith("/stone")) stone = t;
        Texture sword = in(m, "swords.diamond");
        drawn.save(stone, Drawing.of(stone, noise(16, 16, 46), null, 16, 16));
        drawn.save(sword, Drawing.of(sword, noise(16, 16, 47), null, 16, 16));
        for (Recipe r : new Recipe[] {new Recipe(), Recipe.parse("{\"parts\":{\"blocks\":{\"look\":\"x\",\"pack\":\"" + below.getPath().replace('\\', '/') + "\"}}}")}) {
            Map<String, byte[]> out = build(m, r, packs, drawn);
            check(new String(out.get(A + ctm + "a.properties"), StandardCharsets.UTF_8).contains("hidden") && out.containsKey(A + ctm + "b.properties"), "connected stone is off");
            for (String name : out.keySet()) if (name.contains("/ctm/mix_") && name.endsWith(".properties")) check(name.endsWith("glass.properties"), "only the glass came along, not " + name);
            check(out.containsKey(A + cit + "s.properties") && !out.containsKey(A + cit + "named.properties"), "only the plain sword rule is off");
            check(new String(out.get(A + "models/item/diamond_sword.json"), StandardCharsets.UTF_8).contains("items/diamond_sword"), "the game's own model shows the drawing");
        }
        m.close();
    }
}
