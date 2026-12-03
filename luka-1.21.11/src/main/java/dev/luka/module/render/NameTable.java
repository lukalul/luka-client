package dev.luka.module.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sound names mapped to values, by full name or by the start of the name. A full-name entry wins; otherwise the longest
 * matching start. Case does not matter and a leading "minecraft:" is ignored.
 */
public final class NameTable<V> {
    private final Map<String, V> whole = new HashMap<>();
    private final Map<String, V> starts = new HashMap<>();
    /** Every start in {@link #starts}, longest first, so the first hit is the most specific one. */
    private final List<String> startOrder = new ArrayList<>();

    public void whole(String name, V value) { whole.put(normal(name), value); }

    public void startingWith(String start, V value) {
        String key = normal(start);
        if (starts.put(key, value) != null) return;
        int at = 0;
        while (at < startOrder.size() && startOrder.get(at).length() >= key.length()) at++;
        startOrder.add(at, key);
    }

    public boolean isEmpty() { return whole.isEmpty() && starts.isEmpty(); }

    /** The value for this sound name, or null when nothing matches. */
    public V find(String name) {
        if (name == null) return null;
        String key = normal(name);
        V hit = whole.get(key);
        if (hit != null) return hit;
        for (String start : startOrder) if (key.startsWith(start)) return starts.get(start);
        return null;
    }

    public static String normal(String name) {
        String s = name.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring("minecraft:".length());
        return s;
    }
}
