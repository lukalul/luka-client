package dev.luka.module.render;

import java.util.TreeMap;

/**
 * Test rig (2026-12-03): how many batches of each sorted render type the world's buffer source sorted since the last read
 * (BufferSortMixin counts them; the bot's "sortstats" command reads and resets). Render thread only.
 */
public final class SortStats {
    private static final TreeMap<String, int[]> COUNTS = new TreeMap<>();
    public static boolean on = Boolean.getBoolean("luka.sortStats");

    private SortStats() { }

    public static void count(String type, boolean sorted) {
        int[] c = COUNTS.computeIfAbsent(type, k -> new int[2]);
        c[sorted ? 0 : 1]++;
    }

    /** "type=sorted/skipped ..." since the last call, then starts over. */
    public static String take() {
        StringBuilder b = new StringBuilder();
        COUNTS.forEach((k, v) -> b.append(k).append('=').append(v[0]).append('/').append(v[1]).append(' '));
        COUNTS.clear();
        return b.toString().trim();
    }
}
