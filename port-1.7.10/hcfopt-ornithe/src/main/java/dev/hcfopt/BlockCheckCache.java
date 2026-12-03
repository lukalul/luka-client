package dev.hcfopt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;

/**
 * Per-entity block-check cache (luka's own code, written from the behaviour notes only).
 *
 * <p>An entity's "inside an opaque block", "in lava", "eyes in water/lava", "no water pushing it" and "in fire or lava"
 * answers depend only on its box, its eye height and the blocks around it. The entity mixin keeps each answer until the
 * box moves or a block changes near it. Block changes are counted per 16x16x16 section of the client world (in a small
 * hashed table, so two sections may share a counter: that only throws answers away early); an entity compares the sum
 * of the counters of the sections within 2 blocks of its box with the sum it saw when it stored its answers. Counters
 * only ever grow, so any change near it changes the sum. Chunk loads, unloads and full chunk data bump all 16 sections
 * of the chunk; a new world bumps the epoch.
 *
 * <p>Only client worlds are counted and cached (all on the client thread). The local player and what it rides are left
 * to vanilla: their checks feed the movement the server sees.
 */
public final class BlockCheckCache {
    /** Live switch: config plus -Dluka.blockcache; the rig flips it with setfield. Changes are counted either way. */
    public static boolean on;
    /** Answers served from the cache and answers computed (rig counters). */
    public static long hits, misses;
    /** Rig check: with rigVerify on, every stored answer is also computed the vanilla way (and that one is used). */
    public static boolean rigVerify;
    public static long rigChecked, rigMismatches;

    /** Rig only: the vanilla answer is returned; a stored one that differs from it is counted. */
    public static boolean verify(int stored, boolean real) {
        if (stored >= 0) {
            rigChecked++;
            if ((stored == 1) != real) rigMismatches++;
        }
        return real;
    }

    public static final long NO_CACHE = Long.MIN_VALUE;
    private static final int MASK = (1 << 14) - 1;
    private static final int[] SECTIONS = new int[MASK + 1];
    /** Grows with every counted change: an entity that saw the current value skips adding up its sections. */
    private static int changes;
    private static int epoch;

    private BlockCheckCache() { }

    public static int changes() {
        return changes;
    }

    public static void blockChanged(int x, int y, int z) {
        bump(x >> 4, y >> 4, z >> 4);
    }

    public static void chunkChanged(int chunkX, int chunkZ) {
        for (int sy = 0; sy < 16; sy++) bump(chunkX, sy, chunkZ);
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
        int x0 = (MathHelper.floor_double(minX) - 2) >> 4, x1 = (MathHelper.floor_double(maxX) + 2) >> 4;
        int z0 = (MathHelper.floor_double(minZ) - 2) >> 4, z1 = (MathHelper.floor_double(maxZ) + 2) >> 4;
        int y0 = Math.max(0, (MathHelper.floor_double(minY) - 2) >> 4), y1 = Math.min(15, (MathHelper.floor_double(maxY) + 2) >> 4);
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
        // particles have their own cache keyed by block range (ParticleCollisions): their box moves every tick
        if (!on || entity.worldObj == null || !entity.worldObj.isRemote || entity instanceof EntityFX) return false;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        return entity != player && (player == null || player.ridingEntity != entity);
    }
}
