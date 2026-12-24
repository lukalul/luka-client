package dev.schematics;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.BlockPos;

/**
 * What another mod may ask of the building in the world, and tell about it, so that several players can build it together. This mod
 * sends nothing itself. Everything is for the client thread; a place is a BlockPos as a number, in the world unless it says otherwise.
 */
public final class Share {
    private static final long[] NONE = new long[0];
    private static Class<?> team;
    private static boolean looked;

    private Share() { }

    /** The building: {itself, file, name, x, y, z, turns, mirrored, width, height, length, blocks}; or null. It is another object after every change but a move. */
    public static Object[] building() {
        Building b = Schematics.building();
        return b == null ? null : new Object[] {b, new File(Schematics.folder(), b.file), b.shape.name, b.x, b.y, b.z, b.turns, b.mirrored, b.shape.width, b.shape.height, b.shape.length, b.shape.blocks};
    }

    public static boolean busy() {
        return Schematics.busy;
    }

    /** Opens a file of the schematics folder at this place instead of what stands there now. */
    public static void stand(String file, boolean mirrored, int turns, int x, int y, int z) {
        Settings.on = true;
        Schematics.load(file, mirrored, turns & 3, new int[] {x, y, z}, Building.ALL, 0);
    }

    /** How many blocks each layer has. */
    public static int[] layers() {
        Building b = Schematics.building();
        int[] n = new int[b.shape.height];
        for (int i = 0; i < b.shape.cubes.length; i++) {
            char[] cube = b.shape.cubes[i];
            if (cube == null) continue;
            int from = i / (b.shape.cubesX * b.shape.cubesZ) << 4;
            for (int k = 0; k < cube.length; k++) if (cube[k] != 0) n[from + (k >> 8)]++;
        }
        return n;
    }

    /**
     * Looks at a part of a layer, from one place to another; a place in it is z * width + x. Sets a bit (counted from {@code from}) in
     * {@code seen} for each block of the building the world is loaded for, and in {@code stands} when it stands there.
     */
    public static void look(int layer, int from, int to, byte[] stands, byte[] seen) {
        Building b = Schematics.building();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = from; i < to; i++) {
            int x = i % b.shape.width, z = i / b.shape.width, id = b.shape.get(x, layer, z), at = i - from;
            if (id == 0 || !b.world.isBlockLoaded(pos.set(b.x + x, b.y + layer, b.z + z), false)) continue;
            seen[at >> 3] |= 1 << (at & 7);
            if (b.compare(id, pos) == Building.DONE) stands[at >> 3] |= 1 << (at & 7);
        }
    }

    private static final int MOST = 2048;
    private static long[] heard;
    private static int hears;

    static void changed(BlockPos p) {
        if (heard != null && hears < MOST) heard[hears++] = p.toLong();
    }

    /** The places of the building that changed since the last call; not all of them after a very large change. */
    public static long[] changes() {
        long[] out = hears == 0 ? NONE : java.util.Arrays.copyOf(heard, hears);
        if (heard == null) heard = new long[MOST];
        hears = 0;
        return out;
    }

    /** The layers the guide leads the player through; null for all of them. */
    public static void mine(boolean[] layers) {
        if (Schematics.building() != null) Schematics.building().only = layers;
    }

    /** Places others work on now: the guide leads the player to different ones. */
    public static void taken(long[] places) {
        Building b = Schematics.building();
        long[] in = new long[b == null ? 0 : places.length];
        for (int i = 0; i < in.length; i++) in[i] = BlockPos.fromLong(places[i]).add(-b.x, -b.y, -b.z).toLong();
        Guide.taken = in;
    }

    /** What the guide shows the player now, the one to do first in front; empty without a guide. */
    public static long[] steps() {
        Guide g = Schematics.guide();
        int[] next = new int[Guide.SHOWN];
        int n = g == null ? 0 : g.next(next);
        long[] out = new long[n];
        for (int i = 0; i < n; i++) {
            int[] p = g.at(next[i]);
            out[i] = new BlockPos(Schematics.building().x + p[0], Schematics.building().y + p[1], Schematics.building().z + p[2]).toLong();
        }
        return out;
    }

    /** One layer's blocks that stand, a bit each: for the guide, where the player's own game does not have the world loaded. */
    public static void stands(int layer, byte[] bits) {
        Guide g = Schematics.guide();
        if (g != null && g.ready()) g.told(layer, bits);
    }

    /** Whether there is a guide that leads. Before that it knows nothing of what {@link #stands} says. */
    public static Object guide() {
        Guide g = Schematics.guide();
        return g != null && g.ready() ? g : null;
    }

    /** The filler blocks that stand, as far as this player knows of them. */
    public static long[] fillers() {
        if (Schematics.building() == null) return NONE;
        Schematics.fillersHere();
        Set<BlockPos> all = Guide.fillers();
        long[] out = new long[all.size()];
        int i = 0;
        for (BlockPos p : all) out[i++] = p.toLong();
        return out;
    }

    /**
     * Filler blocks others placed or broke. When all blocks stand, the guide works out its order anew if it does not know of some, so
     * the player is led to break them too.
     */
    public static void fillers(long[] placed, long[] broken) {
        if (Schematics.building() == null) return;
        Schematics.fillersHere();
        List<BlockPos> more = new ArrayList<BlockPos>();
        for (long p : placed) more.add(BlockPos.fromLong(p));
        for (long p : broken) Guide.fillers().remove(BlockPos.fromLong(p));
        Guide.fillers().addAll(more);
        Guide.keepFillers();
        if (!more.isEmpty() && Schematics.guide() != null) Schematics.guide().others = true;
    }

    // ---- the other way: a button on the screen, when there is such a mod

    /** The class that shares buildings, or null. It has {@code open(String page, GuiScreen parent)}. */
    public static boolean team() {
        if (!looked) {
            looked = true;
            try {
                team = Class.forName("dev.teamsync.TeamSync");
            } catch (ClassNotFoundException | LinkageError without) {
                team = null;
            }
        }
        return team != null;
    }

    public static void open(GuiScreen parent) {
        try {
            team.getMethod("open", String.class, GuiScreen.class).invoke(null, "Building", parent);
        } catch (ReflectiveOperationException error) {
            Schematics.once("the team screen", error);
        }
    }
}
