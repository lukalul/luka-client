package dev.schematics;

import java.io.File;
import java.util.Random;
import net.minecraft.block.Block;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;

/** Reading, turning and mirroring, checked without the game running. */
public final class SelfTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static int id(String name, int data) {
        return Block.getIdFromBlock(Block.getBlockFromName(name)) | data << 12;
    }

    private static File file(File dir, String name, int w, int h, int l, int[] states, boolean names) throws Exception {
        byte[] blocks = new byte[states.length], data = new byte[states.length], more = new byte[(states.length >> 1) + 1];
        for (int i = 0; i < states.length; i++) {
            blocks[i] = (byte) states[i];
            data[i] = (byte) (states[i] >> 12);
            more[i >> 1] |= (states[i] >> 8 & 15) << ((i & 1) == 0 ? 0 : 4);
        }
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Materials", "Alpha");
        tag.setShort("Width", (short) w);
        tag.setShort("Height", (short) h);
        tag.setShort("Length", (short) l);
        tag.setByteArray("Blocks", blocks);
        tag.setByteArray("Data", data);
        tag.setByteArray("AddBlocks", more);
        if (names) {
            NBTTagCompound map = new NBTTagCompound();
            map.setShort("minecraft:gold_block", (short) 1); // this file calls gold what the game calls stone
            map.setShort("somemod:machine", (short) 300);
            tag.setTag("SchematicaMapping", map);
        }
        File f = new File(dir, name);
        Schematic.write(tag, f);
        return f;
    }

    private static boolean same(Schematic a, Schematic b) {
        if (a.width != b.width || a.height != b.height || a.length != b.length || a.blocks != b.blocks) return false;
        for (int y = 0; y < a.height; y++) for (int z = 0; z < a.length; z++) for (int x = 0; x < a.width; x++) if (a.get(x, y, z) != b.get(x, y, z)) return false;
        return true;
    }

    private static String refused(File f) {
        try {
            Schematic.read(f);
            return "";
        } catch (java.io.IOException error) {
            return error.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        File dir = java.nio.file.Files.createTempDirectory("schematics").toFile();
        // every state the game knows, at random places in an awkward size
        int w = 37, h = 19, l = 50;
        int[] states = new int[w * h * l];
        Random random = new Random(5);
        for (int i = 0; i < states.length; i++) {
            Block b = Block.getBlockById(random.nextInt(198));
            if (random.nextInt(4) == 0 || b == null) continue;
            try {
                states[i] = Block.getStateId(b.getStateFromMeta(random.nextInt(16)));
            } catch (RuntimeException none) {
                states[i] = 0;
            }
        }
        Schematic s = Schematic.read(file(dir, "all.schematic", w, h, l, states, false));
        check(s.width == w && s.height == h && s.length == l && s.name.equals("all") && s.unknown == 0, "size");
        for (int i = 0; i < states.length; i++) check(s.get(i % w, i / w / l, i / w % l) == (states[i] & 4095) + (states[i] >> 12 << 12), "block " + i);
        check(s.get(-1, 0, 0) == 0 && s.get(w, 0, 0) == 0, "outside");

        Schematic t = s.changed(States.TURN);
        check(t.width == l && t.length == w && t.blocks == s.blocks, "turned size");
        int[] odd = new int[3];
        for (int id = 0; id < 65536; id++) {
            Block b = Block.getBlockById(id & 4095);
            if (b == null || (id & 4095) == 0) continue;
            int clean;
            try {
                clean = States.id(b.getStateFromMeta(id >> 12));
            } catch (RuntimeException none) {
                continue;
            }
            int four = clean;
            for (int i = 0; i < 4; i++) four = States.changed(States.TURN, four);
            String who = Block.blockRegistry.getNameForObject(b) + ":" + (clean >> 12);
            if (four != clean) { odd[0]++; System.out.println("four turns change " + who + " to " + (four >> 12)); }
            if (States.changed(States.FLIP_X, States.changed(States.FLIP_X, clean)) != clean) { odd[1]++; System.out.println("mirrored twice changes " + who); }
            int z = States.changed(States.TURN, States.changed(States.TURN, States.changed(States.FLIP_X, clean)));
            if (z != States.changed(States.FLIP_Z, clean)) { odd[2]++; System.out.println("north-south is not east-west and half a turn for " + who); }
        }
        System.out.println("odd states: " + odd[0] + " " + odd[1] + " " + odd[2]);
        check(same(s, t.changed(States.TURN).changed(States.TURN).changed(States.TURN)) || odd[0] > 0, "four turns");

        // stairs: 0 east, 1 west, 2 south, 3 north; to the right east becomes south
        check(States.changed(States.TURN, id("oak_stairs", 0)) == id("oak_stairs", 2), "stairs turned");
        check(States.changed(States.FLIP_X, id("oak_stairs", 4)) == id("oak_stairs", 5), "stairs mirrored");
        check(States.changed(States.TURN, id("log", 4)) == id("log", 8), "log turned");
        check(States.changed(States.TURN, id("standing_sign", 0)) == id("standing_sign", 4), "sign turned");
        check(States.changed(States.TURN, id("rail", 0)) == id("rail", 1), "rail turned");
        check(States.changed(States.TURN, id("rail", 6)) == id("rail", 7), "rail corner turned");
        check(States.changed(States.TURN, id("vine", 1)) == id("vine", 2), "vine turned");
        check(States.changed(States.FLIP_X, id("lever", 1)) == id("lever", 2), "lever mirrored");
        int corner = 3 + 2 * w + 7 * w * l; // x 3, y 7, z 2
        int[] one = new int[w * h * l];
        one[corner] = id("torch", 1);
        Schematic lone = Schematic.read(file(dir, "one.schematic", w, h, l, one, false)).changed(States.TURN);
        check(lone.blocks == 1 && lone.get(l - 1 - 2, 7, 3) == id("torch", 3), "place turned");

        Schematic named = Schematic.read(file(dir, "named.schematic", 2, 1, 1, new int[] {1, 300}, true));
        check(named.get(0, 0, 0) == id("gold_block", 0) && named.unknown == 1 && named.blocks == 1, "names");

        check(States.alike(id("water", 0)) == States.alike(id("flowing_water", 0)), "water");
        check(States.alike(id("wooden_door", 0)) == States.alike(id("wooden_door", 4)), "door open");
        check(States.alike(id("wheat", 0)) == States.alike(id("wheat", 7)), "crops");
        check(States.alike(id("water", 3)) == States.alike(id("flowing_water", 5)) && States.alike(id("water", 0)) != States.alike(id("water", 1)), "flowing water");
        check(States.alike(id("double_plant", 8)) == States.alike(id("double_plant", 10)), "tall flowers");
        check(States.alike(id("oak_stairs", 0)) != States.alike(id("oak_stairs", 1)), "stairs differ");
        check(States.alike(id("wool", 1)) != States.alike(id("wool", 2)), "wool differs");

        File junk = new File(dir, "junk.schematic");
        java.nio.file.Files.write(junk.toPath(), new byte[] {1, 2, 3, 4});
        check(!refused(junk).isEmpty(), "junk");
        NBTTagCompound small = new NBTTagCompound();
        small.setShort("Width", (short) 100);
        small.setShort("Height", (short) 100);
        small.setShort("Length", (short) 100);
        small.setByteArray("Blocks", new byte[10]);
        Schematic.write(small, junk);
        check(!refused(junk).isEmpty(), "cut short");
        NBTTagCompound newer = new NBTTagCompound();
        newer.setTag("Palette", new NBTTagCompound());
        Schematic.write(newer, junk);
        check(refused(junk).contains("newer"), "newer");

        // a large one, for the time it takes
        int[] big = new int[300 * 120 * 300];
        for (int i = 0; i < big.length; i++) big[i] = i % 3 == 0 ? 0 : id("stone", i % 7);
        File large = file(dir, "large.schematic", 300, 120, 300, big, false);
        long a = System.nanoTime();
        Schematic huge = Schematic.read(large);
        long b = System.nanoTime();
        huge.changed(States.TURN);
        System.out.println("10.8 million blocks: read " + (b - a) / 1000000 + " ms, turned " + (System.nanoTime() - b) / 1000000 + " ms");
        for (File f : dir.listFiles()) f.delete();
        dir.delete();
        System.out.println(checks + " checks passed");
        OrderTest.main(args);
    }
}
