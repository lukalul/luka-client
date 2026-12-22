package dev.fastpacks.mix;

/** Fast 64-bit mixing for cache keys and picture fingerprints; not meant to resist an attacker. */
final class Hash {
    private Hash() {}

    static long mix(long h, long v) {
        h ^= v * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 29) * 0xBF58476D1CE4E5B9L;
        return h ^ h >>> 32;
    }

    static long of(String s) {
        long h = 0x51_7C_C1_B7L;
        for (int i = 0; i < s.length(); i++) h = mix(h, s.charAt(i));
        return h;
    }

    static long of(byte[] b) {
        long h = b.length;
        for (int i = 0; i < b.length; i++) h = (h ^ b[i]) * 0x100000001B3L;
        return mix(h, b.length);
    }

    static String hex(long v) {
        String s = Long.toHexString(v);
        return "0000000000000000".substring(s.length()) + s;
    }
}
