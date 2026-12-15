package dev.customcolors.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * One custom item texture rule ({@code cit/*.properties}) as written, before item names are looked up. Supported keys:
 * {@code type} (item, armor; enchantment is read but not drawn), {@code items} / {@code matchItems}, {@code damage},
 * {@code damageMask}, {@code stackSize}, {@code enchantmentIDs} / {@code enchantments}, {@code enchantmentLevels},
 * {@code nbt.<path>}, {@code weight}, {@code texture} and {@code texture.<name>}.
 */
public final class CitSpec {
    public static final int ITEM = 0;
    public static final int ARMOR = 1;
    public static final int ENCHANTMENT = 2;

    /** One {@code nbt.a.b.c=value} test. A path part may be a list index or {@code *} (any list entry). */
    public static final class NbtTest {
        public final String[] path;
        public final ValueMatch match;

        NbtTest(String[] path, ValueMatch match) {
            this.path = path;
            this.match = match;
        }
    }

    public final String owner;
    public final int type;
    public final String[] items;
    public final IntRanges damage;
    public final int damageMask;
    public final IntRanges stackSize;
    public final String[] enchantments;
    public final IntRanges enchantmentLevels;
    public final List<NbtTest> nbt;
    public final int weight;
    /** Texture name ("" for the plain {@code texture} key) to {namespace, path ending in .png}. */
    public final Map<String, String[]> textures;
    /** The picture named like the properties file, used when the rule names no plain texture. */
    public final String[] defaultTexture;

    private CitSpec(String owner, int type, String[] items, IntRanges damage, int damageMask, IntRanges stackSize,
            String[] enchantments, IntRanges enchantmentLevels, List<NbtTest> nbt, int weight,
            Map<String, String[]> textures, String[] defaultTexture) {
        this.owner = owner;
        this.type = type;
        this.items = items;
        this.damage = damage;
        this.damageMask = damageMask;
        this.stackSize = stackSize;
        this.enchantments = enchantments;
        this.enchantmentLevels = enchantmentLevels;
        this.nbt = nbt;
        this.weight = weight;
        this.textures = textures;
        this.defaultTexture = defaultTexture;
    }

    /**
     * Reads one rule. {@code owner} is the file's path in the minecraft namespace, e.g.
     * {@code optifine/cit/crusher/crusher_chest.properties}. Returns null for a rule that cannot apply (unknown type,
     * no items, a broken nbt test).
     */
    public static CitSpec parse(Properties p, String owner) {
        String typeText = get(p, "type", "item").toLowerCase(Locale.ROOT);
        int type;
        if (typeText.equals("item")) {
            type = ITEM;
        } else if (typeText.equals("armor")) {
            type = ARMOR;
        } else if (typeText.equals("enchantment")) {
            type = ENCHANTMENT;
        } else {
            return null;
        }
        String itemText = get(p, "items", get(p, "matchItems", ""));
        String[] items = words(itemText);
        if (items.length == 0) {
            return null;
        }
        int mask = -1;
        String maskText = get(p, "damageMask", "");
        if (!maskText.isEmpty()) {
            try {
                mask = Integer.parseInt(maskText);
            } catch (NumberFormatException e) {
                mask = -1;
            }
        }
        int weight = 0;
        try {
            weight = Integer.parseInt(get(p, "weight", "0"));
        } catch (NumberFormatException e) {
            weight = 0;
        }
        String enchText = get(p, "enchantmentIDs", get(p, "enchantments", ""));
        List<NbtTest> nbt = new ArrayList<NbtTest>();
        Map<String, String[]> textures = new LinkedHashMap<String, String[]>();
        for (String key : p.stringPropertyNames()) {
            String value = p.getProperty(key);
            if (key.startsWith("nbt.") && key.length() > 4) {
                ValueMatch m = ValueMatch.parse(value);
                if (m == null) {
                    return null;
                }
                nbt.add(new NbtTest(key.substring(4).split("\\."), m));
            } else if (key.equals("texture") || key.equals("tile")) {
                if (!value.trim().isEmpty()) {
                    textures.put("", texturePath(value, owner));
                }
            } else if (key.startsWith("texture.") && key.length() > 8) {
                if (!value.trim().isEmpty()) {
                    String name = key.substring(8);
                    if (name.endsWith(".png")) {
                        name = name.substring(0, name.length() - 4);
                    }
                    textures.put(name, texturePath(value, owner));
                }
            }
        }
        String[] fallback = null;
        if (!textures.containsKey("")) {
            int slash = owner.lastIndexOf('/');
            String file = owner.substring(slash + 1);
            int dot = file.lastIndexOf('.');
            fallback = texturePath(dot > 0 ? file.substring(0, dot) : file, owner);
        }
        return new CitSpec(owner, type, items, IntRanges.parse(get(p, "damage", "")), mask,
            IntRanges.parse(get(p, "stackSize", "")), words(enchText), IntRanges.parse(get(p, "enchantmentLevels", "")),
            Collections.unmodifiableList(nbt), weight, textures, fallback);
    }

    /**
     * Where a texture value points, as {namespace, path ending in .png}: a bare name sits next to the properties file,
     * {@code ./} and {@code ~/} as elsewhere in packs, {@code ns:path} as written, any other path from the namespace root.
     */
    public static String[] texturePath(String value, String owner) {
        String v = value.trim().replace('\\', '/');
        if (!v.endsWith(".png")) {
            v = v + ".png";
        }
        if (v.indexOf('/') < 0 && v.indexOf(':') < 0) {
            v = "./" + v;
        }
        return PackPaths.resolve(v, owner);
    }

    /** The texture for a name (an armor layer like {@code diamond_layer_1}, or an item icon), then the plain one. */
    public String[] texture(String name) {
        String[] t = name == null ? null : textures.get(name);
        if (t == null) {
            t = textures.get("");
        }
        return t;
    }

    private static final String[] ENCHANTMENT_NAMES = {
        "protection", "0", "fire_protection", "1", "feather_falling", "2", "blast_protection", "3",
        "projectile_protection", "4", "respiration", "5", "aqua_affinity", "6", "thorns", "7", "depth_strider", "8",
        "sharpness", "16", "smite", "17", "bane_of_arthropods", "18", "knockback", "19", "fire_aspect", "20",
        "looting", "21", "efficiency", "32", "silk_touch", "33", "unbreaking", "34", "fortune", "35", "power", "48",
        "punch", "49", "flame", "50", "infinity", "51", "luck_of_the_sea", "61", "lure", "62"};

    /** An enchantment's number from its number or its name ({@code sharpness}, {@code minecraft:sharpness}); -1 if unknown. */
    public static int enchantmentId(String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        try {
            return Integer.parseInt(n);
        } catch (NumberFormatException e) {
            // a name
        }
        if (n.startsWith("minecraft:")) {
            n = n.substring(10);
        }
        for (int i = 0; i < ENCHANTMENT_NAMES.length; i += 2) {
            if (ENCHANTMENT_NAMES[i].equals(n)) {
                return Integer.parseInt(ENCHANTMENT_NAMES[i + 1]);
            }
        }
        return -1;
    }

    private static String get(Properties p, String key, String fallback) {
        String v = p.getProperty(key);
        return v == null ? fallback : v.trim();
    }

    private static String[] words(String text) {
        String t = text.trim();
        return t.isEmpty() ? new String[0] : t.split("[\\s,]+");
    }
}
