package dev.luka.perf;

/**
 * Block changes of the client level, counted per 16x16x16 section in a small hashed table (two sections may share a
 * counter: that only throws kept answers away early). Counters only grow, so a changed sum over the sections around a
 * block range means "look again". Block sets, chunk data and chunk drops bump their sections; a new level and the
 * client's view centre/radius changes (chunks become reachable or not) bump the epoch. Client thread only
 * ({@code dev.luka.mixin.perf.BlockChangesMixin}, {@code ClientChunkChangesMixin}). Used by {@link ParticleCollisions}.
 */
public final class BlockChanges {
    private BlockChanges() { }

    public static final long NO_STAMP = Long.MIN_VALUE;
    private static final int MASK = (1 << 14) - 1;
    private static final int[] SECTIONS = new int[MASK + 1];
    private static int changes;
    private static int epoch;

    public static int changes() {
        return changes;
    }

    public static void blockChanged(int x, int y, int z) {
        bump(x >> 4, y >> 4, z >> 4);
    }

    /** Every section of a chunk column (sections minY..maxY inclusive, plus one either side). */
    public static void chunkChanged(int chunkX, int chunkZ, int minSection, int maxSection) {
        for (int sy = minSection - 1; sy <= maxSection + 1; sy++) bump(chunkX, sy, chunkZ);
    }

    public static void everythingChanged() {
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

    /** Sum of the counters of the sections a block range touches (the range is at most a few blocks wide). */
    public static long stamp(int x0, int y0, int z0, int x1, int y1, int z1) {
        long sum = (long) epoch << 32;
        int sx1 = x1 >> 4, sy1 = y1 >> 4, sz1 = z1 >> 4;
        for (int sx = x0 >> 4; sx <= sx1; sx++) {
            for (int sz = z0 >> 4; sz <= sz1; sz++) {
                for (int sy = y0 >> 4; sy <= sy1; sy++) sum += SECTIONS[slot(sx, sy, sz)] & 0xFFFFFFFFL;
            }
        }
        return sum;
    }
}
