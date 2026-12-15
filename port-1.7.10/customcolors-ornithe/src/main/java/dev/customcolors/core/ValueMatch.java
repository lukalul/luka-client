package dev.customcolors.core;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * One NBT value test from a pack property file: the text as written, {@code pattern:} / {@code ipattern:} (shell
 * wildcards {@code *} and {@code ?}, the second ignoring case), or {@code regex:} / {@code iregex:}. Colour codes
 * ({@code §}) are part of the text and must be written to match.
 */
public final class ValueMatch {
    private final String exact;
    private final Pattern pattern;

    private ValueMatch(String exact, Pattern pattern) {
        this.exact = exact;
        this.pattern = pattern;
    }

    /** The test, or null when the value is a broken regular expression. */
    public static ValueMatch parse(String value) {
        String v = value == null ? "" : value;
        try {
            if (v.startsWith("pattern:")) {
                return new ValueMatch(null, Pattern.compile(glob(v.substring(8)), Pattern.DOTALL));
            }
            if (v.startsWith("ipattern:")) {
                return new ValueMatch(null, Pattern.compile(glob(v.substring(9)),
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            }
            if (v.startsWith("regex:")) {
                return new ValueMatch(null, Pattern.compile(v.substring(6), Pattern.DOTALL));
            }
            if (v.startsWith("iregex:")) {
                return new ValueMatch(null, Pattern.compile(v.substring(7),
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            }
        } catch (RuntimeException e) {
            return null;
        }
        return new ValueMatch(v, null);
    }

    public boolean matches(String text) {
        if (text == null) {
            return false;
        }
        return pattern == null ? exact.equals(text) : pattern.matcher(text).matches();
    }

    private static String glob(String g) {
        StringBuilder sb = new StringBuilder(g.length() + 8);
        StringBuilder lit = new StringBuilder();
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            if (c == '*' || c == '?') {
                if (lit.length() > 0) {
                    sb.append(Pattern.quote(lit.toString()));
                    lit.setLength(0);
                }
                sb.append(c == '*' ? ".*" : ".");
            } else if (c == '\\' && i + 1 < g.length()) {
                lit.append(g.charAt(++i));
            } else {
                lit.append(c);
            }
        }
        if (lit.length() > 0) {
            sb.append(Pattern.quote(lit.toString()));
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return pattern == null ? "=" + exact : "~" + pattern.pattern().toLowerCase(Locale.ROOT);
    }
}
