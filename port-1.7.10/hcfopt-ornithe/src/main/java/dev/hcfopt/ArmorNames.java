package dev.hcfopt;

/** String.format for the few names RenderBiped asks for again and again: material, layer and overlay. */
public final class ArmorNames {
    public static boolean enabled = true;

    private static final int MOST = 64;
    private static final String[] PATTERNS = new String[MOST], NAMES = new String[MOST];
    private static final Object[][] PARTS = new Object[MOST][];
    private static int count;

    private ArmorNames() { }

    public static String format(String pattern, Object[] parts) {
        if (!enabled) return String.format(pattern, parts);
        for (int i = 0; i < count; i++) {
            if (PATTERNS[i] == pattern && same(PARTS[i], parts)) return NAMES[i];
        }
        String name = String.format(pattern, parts);
        if (count < MOST) {
            PATTERNS[count] = pattern;
            PARTS[count] = parts.clone();
            NAMES[count++] = name;
        }
        return name;
    }

    /** By identity: names and small numbers are the same objects each time. Another object is only formatted again. */
    private static boolean same(Object[] a, Object[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
        return true;
    }
}
