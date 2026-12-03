package dev.luka.perf;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Particles in chunk sections the terrain renderer did not draw this frame are not drawn either (luka 1.21.11, 2026-12-03;
 * luka's own code from the behaviour notes). Vanilla only tests each particle's point against the view frustum, so
 * particles behind walls or inside hills are still extracted and drawn. VulkanMod already does this test itself; on
 * Sodium luka asks Sodium's section visibility ({@code SodiumWorldRenderer.isBoxVisible}, the test Sodium uses for
 * entities: a box 0.5 wider, any visible section is enough, outside the world height always visible). Neighbouring
 * particles mostly share sections, so the answer for each set of touched sections is kept for the rest of the group's
 * pass in a small table.
 */
public final class ParticleSectionCull {
    private ParticleSectionCull() { }

    /** Live switch (Performance module "Particle culling", -Dluka.particleCull). */
    public static volatile boolean wanted = true;
    private static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    /** Rig counters (only culled particles and table misses are counted: the test runs for every particle every frame). */
    public static long culled, sodiumCalls;

    private static final int SLOTS = 256;
    private static final long[] KEYS = new long[SLOTS];
    private static final int[] PASS = new int[SLOTS];
    private static final boolean[] ANSWER = new boolean[SLOTS];
    private static int pass = 1;

    /** Start of a particle group's extraction (one pass): the switch is read once here, not per particle. */
    public static void begin() {
        if (++pass == 0) pass = 1;
        on = wanted && SODIUM;
        lastPass = 0;
    }

    private static boolean on;
    private static long lastKey;
    private static int lastPass;
    private static boolean lastAnswer;

    public static boolean active() {
        return on;
    }

    /** Whether the particle at x, y, z is in (or within 0.5 of) a section Sodium drew this frame. */
    public static boolean visible(double x, double y, double z) {
        // the test only depends on which sections the particle's +-0.5 box touches: its lowest section and whether it
        // reaches into the next one on each axis (the box is 1 block wide, so at most one more)
        int bx = floor(x), by = floor(y), bz = floor(z);
        int lx = x - bx < 0.5 ? bx - 1 : bx, ly = y - by < 0.5 ? by - 1 : by, lz = z - bz < 0.5 ? bz - 1 : bz;
        int sx0 = lx >> 4, sy0 = ly >> 4, sz0 = lz >> 4;
        long key = ((long) sx0 & 0x1FFFFF) | (((long) sz0 & 0x1FFFFF) << 21) | (((long) sy0 & 0x3FFF) << 42)
                | (long) (((lx + 1) >> 4) - sx0) << 56 | (long) (((ly + 1) >> 4) - sy0) << 57 | (long) (((lz + 1) >> 4) - sz0) << 58;
        boolean v;
        if (lastPass == pass && lastKey == key) {
            v = lastAnswer; // neighbouring particles of a group are mostly in the same sections
        } else {
            int slot = (int) (key ^ (key >>> 17) ^ (key >>> 31) ^ (key >>> 56)) & (SLOTS - 1);
            if (PASS[slot] == pass && KEYS[slot] == key) {
                v = ANSWER[slot];
            } else {
                sodiumCalls++;
                v = SodiumVisibility.boxVisible(x, y, z);
                KEYS[slot] = key;
                PASS[slot] = pass;
                ANSWER[slot] = v;
            }
            lastKey = key;
            lastPass = pass;
            lastAnswer = v;
        }
        if (!v) culled++;
        return v;
    }

    private static int floor(double d) {
        int i = (int) d;
        return d < i ? i - 1 : i;
    }

    public static String rigStats() {
        return "culled " + culled + " sodium " + sodiumCalls + " on " + active();
    }
}
