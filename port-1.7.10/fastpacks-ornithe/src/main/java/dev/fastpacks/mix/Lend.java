package dev.fastpacks.mix;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Which items can wear another item's look: a stone sword that of a diamond sword, iron armor that of golden armor. */
final class Lend {
    private static final List<String> MATERIALS = Arrays.asList("diamond_", "iron_", "gold_", "stone_", "wood_", "chainmail_");
    /** Pictures the game colours, or draws another one over: a different picture there would not look like itself. */
    private static final List<String> COLOURED = Arrays.asList("textures/items/potion_overlay", "textures/items/potion_bottle_drinkable", "textures/items/potion_bottle_splash");

    private Lend() {}

    /** The same thing of another material has the same name here ("textures/items/sword"); null when it is not made of one. */
    private static String kind(Texture t) {
        int slash = t.id.lastIndexOf('/') + 1;
        String name = t.id.substring(slash);
        for (String m : MATERIALS) if (name.startsWith(m)) return t.id.substring(0, slash) + name.substring(m.length());
        return null;
    }

    /** For every texture of a part the one it gets from another part; null when they do not fit together. */
    static Map<Texture, Texture> pairs(List<Texture> to, List<Texture> from) {
        Map<Texture, Texture> out = new LinkedHashMap<Texture, Texture>();
        if (to.isEmpty() || from.isEmpty() || to.get(0).part == from.get(0).part) return null;
        if (to.size() == 1 && from.size() == 1 && to.get(0).item() && from.get(0).item()) {
            if (COLOURED.contains(to.get(0).id) || from.get(0).id.equals(COLOURED.get(0))) return null;
            out.put(to.get(0), from.get(0));
            return out;
        }
        Map<String, Texture> kinds = new HashMap<String, Texture>();
        for (Texture t : from) {
            String kind = kind(t);
            if (kind == null || kinds.put(kind, t) != null) return null;
        }
        for (Texture t : to) {
            String kind = kind(t);
            Texture other = kind == null ? null : kinds.get(kind);
            if (other == null) return null;
            out.put(t, other);
        }
        return out;
    }
}
