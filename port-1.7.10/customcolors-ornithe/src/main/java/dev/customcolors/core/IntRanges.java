package dev.customcolors.core;

/**
 * A list of whole-number ranges as written in pack property files: {@code 3}, {@code 0-50}, {@code 10-} (and up),
 * {@code -5} (up to), several separated by spaces or commas. A trailing {@code %} (on the whole value) marks the
 * numbers as percentages.
 */
public final class IntRanges {
    private final int[] from;
    private final int[] to;
    private final boolean percent;

    private IntRanges(int[] from, int[] to, boolean percent) {
        this.from = from;
        this.to = to;
        this.percent = percent;
    }

    /** The ranges, or null when the value is empty or has no readable range. */
    public static IntRanges parse(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        boolean percent = false;
        if (v.endsWith("%")) {
            percent = true;
            v = v.substring(0, v.length() - 1).trim();
        }
        if (v.isEmpty()) {
            return null;
        }
        String[] parts = v.split("[\\s,]+");
        int[] from = new int[parts.length];
        int[] to = new int[parts.length];
        int n = 0;
        for (String raw : parts) {
            String p = raw.trim();
            if (p.endsWith("%")) {
                percent = true;
                p = p.substring(0, p.length() - 1);
            }
            if (p.isEmpty()) {
                continue;
            }
            try {
                int dash = p.indexOf('-', 1);
                if (p.startsWith("-") && p.length() > 1 && dash < 0) {
                    from[n] = Integer.MIN_VALUE;
                    to[n] = Integer.parseInt(p.substring(1));
                } else if (dash < 0) {
                    from[n] = Integer.parseInt(p);
                    to[n] = from[n];
                } else {
                    from[n] = Integer.parseInt(p.substring(0, dash));
                    String rest = p.substring(dash + 1);
                    to[n] = rest.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(rest);
                }
                n++;
            } catch (NumberFormatException e) {
                // an unreadable part is left out
            }
        }
        if (n == 0) {
            return null;
        }
        int[] f = new int[n];
        int[] t = new int[n];
        System.arraycopy(from, 0, f, 0, n);
        System.arraycopy(to, 0, t, 0, n);
        return new IntRanges(f, t, percent);
    }

    public boolean percent() {
        return percent;
    }

    public boolean contains(int value) {
        for (int i = 0; i < from.length; i++) {
            if (value >= from[i] && value <= to[i]) {
                return true;
            }
        }
        return false;
    }
}
