package dev.hcfopt;

import java.util.Arrays;

/** Puts blocks of ints that hold a position in the order far to near: small keys are sorted, then every block moves once. */
public final class FarFirst {
    /** Off: the renderer sorts by swapping whole blocks. Can be changed while the game runs, for comparisons. */
    public static boolean enabled = !"false".equalsIgnoreCase(System.getProperty("luka.farfirst"));

    private long[] keys = new long[256];
    private int[] spare = new int[0];

    /**
     * {@code count} blocks of {@code stride} ints in {@code data}, each with x, y, z as floats at {@code at}. Returns the
     * sorted blocks: {@code data} itself when nothing had to move, else another array of the same length (the old one is
     * kept for the next call). Blocks equally far away keep their order.
     */
    public int[] sort(int[] data, int count, int stride, int at) {
        if (count < 2) return data;
        if (keys.length < count) keys = new long[Math.max(count, keys.length * 2)];
        long[] keys = this.keys;
        long last = Long.MIN_VALUE;
        boolean sorted = true;
        for (int i = 0, p = at; i < count; i++, p += stride) {
            float x = Float.intBitsToFloat(data[p]), y = Float.intBitsToFloat(data[p + 1]), z = Float.intBitsToFloat(data[p + 2]);
            // the bits of floats from 0 up have the same order as the floats
            long key = (long) (0x7FFFFFFF - Float.floatToIntBits(x * x + y * y + z * z)) << 32 | i;
            sorted &= key >= last;
            last = key;
            keys[i] = key;
        }
        if (sorted) return data;
        Arrays.sort(keys, 0, count);
        if (spare.length != data.length) spare = new int[data.length];
        int[] to = spare;
        for (int i = 0, p = 0; i < count; i++, p += stride) System.arraycopy(data, (int) keys[i] * stride, to, p, stride);
        spare = data;
        return to;
    }
}
