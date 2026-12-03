package dev.luka.perf;

import dev.luka.module.render.RenderTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelHeightAccessor;

/**
 * Per-entity block-check cache (luka's own code, ported from hcfopt's 1.8.9/1.7.10 one).
 *
 * <p>What a 1.21.11 client entity looks up in the blocks around it on every tick: water and lava in its box
 * ({@code Entity.updateFluidHeightAndDoFluidPushing}, called twice from baseTick, with the loaded-chunk check before it) and
 * the fluid at its eyes ({@code updateFluidOnEyes}). Only the "none there" answers are kept (the common case; then vanilla
 * stores height 0 and pushes nothing, which the cache does too); the entity mixin keeps them until the box, position, eye
 * height or noPhysics change, or a block changes within 2 blocks. Other client checks have no real cost on 1.21.11: the
 * inside-a-wall test only runs on the server, client mobs do not move themselves (no fire/lava test in move), and
 * vanilla's client world already answers the push query without a search (only the local player can be pushed).
 *
 * <p>Block changes are counted per 16x16x16 section in a small hashed table (two sections may share a counter: that only
 * throws answers away early); an entity compares the sum of the counters of the sections within 2 blocks of its box with
 * the sum it saw when it stored its answers. Counters only grow, so any change near it changes the sum. Chunk data,
 * chunk drops and view-centre/radius changes bump every section of the chunk (or the epoch); a new level bumps the epoch.
 * Only client levels are counted and cached (all on the client thread). The local player and what it rides are left to
 * vanilla: their checks feed the movement the server sees.
 */
public final class BlockCheckCache {
    private BlockCheckCache() { }

    /** Live switch: Render Tweaks "Block check cache" or -Dluka.blockcache; the rig flips it. Changes are counted either way. */
    public static boolean on;
    /** Answers served from the cache and answers computed (rig counters). */
    public static long hits, misses;
    /** Rig check: with rigVerify on, every stored answer is also computed the vanilla way (and that one is used). */
    public static boolean rigVerify;
    public static long rigChecked, rigMismatches;

    private static final Boolean PROPERTY = TickCull.property("luka.blockcache");
    private static Boolean lastWanted;

    public static final long NO_CACHE = Long.MIN_VALUE;
    private static final int MASK = (1 << 14) - 1;
    private static final int[] SECTIONS = new int[MASK + 1];
    /** Grows with every counted change: an entity that saw the current value skips adding up its sections. */
    private static int changes;
    private static int epoch;

    static void sync() {
        boolean wanted = PROPERTY != null ? PROPERTY : RenderTweaks.blockCheckCache();
        if (lastWanted == null || lastWanted != wanted) {
            lastWanted = wanted;
            on = wanted;
        }
    }

    static void resetCounters() {
        hits = misses = rigChecked = rigMismatches = 0;
    }

    /** Rig only: the vanilla answer is returned; a stored one that differs from it is counted. */
    public static boolean verify(int stored, boolean real) {
        if (stored >= 0) {
            rigChecked++;
            if ((stored == 1) != real) rigMismatches++;
        }
        return real;
    }

    public static int changes() {
        return changes;
    }

    public static void blockChanged(int x, int y, int z) {
        bump(x >> 4, y >> 4, z >> 4);
    }

    public static void chunkChanged(LevelHeightAccessor level, int chunkX, int chunkZ) {
        int min = level.getMinSectionY(), max = level.getMaxSectionY();
        for (int sy = min - 1; sy <= max + 1; sy++) bump(chunkX, sy, chunkZ);
    }

    public static void worldChanged() {
        epoch++;
        changes++;
    }

    private static void bump(int sx, int sy, int sz) {
        SECTIONS[slot(sx, sy, sz)]++;
        changes++;
    }

    private static int slot(int sx, int sy, int sz) {
        int h = sx * 0x6A09E667 ^ sy * 0x3C6EF372 ^ sz * 0x510E527F;
        return (h ^ (h >>> 15)) & MASK;
    }

    /** Sum of the change counters around a box (2 blocks wider), or NO_CACHE for boxes too large to bother. */
    public static long stamp(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        int x0 = (Mth.floor(minX) - 2) >> 4, x1 = (Mth.floor(maxX) + 2) >> 4;
        int z0 = (Mth.floor(minZ) - 2) >> 4, z1 = (Mth.floor(maxZ) + 2) >> 4;
        int y0 = (Mth.floor(minY) - 2) >> 4, y1 = (Mth.floor(maxY) + 2) >> 4;
        if (x1 - x0 > 2 || z1 - z0 > 2 || y1 - y0 > 2) return NO_CACHE;
        long sum = (long) epoch << 32;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) sum += SECTIONS[slot(x, y, z)] & 0xFFFFFFFFL;
            }
        }
        return sum;
    }

    /** Whether this entity's checks may be cached at all right now. */
    public static boolean usable(Entity entity) {
        if (!on || !(entity.level() instanceof ClientLevel) || entity.isPassenger()) return false;
        LocalPlayer player = Minecraft.getInstance().player;
        return entity != player && (player == null || player.getVehicle() != entity);
    }
}
