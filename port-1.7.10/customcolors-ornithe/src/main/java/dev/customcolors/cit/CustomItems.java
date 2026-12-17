package dev.customcolors.cit;

import dev.customcolors.Switches;
import dev.customcolors.core.CitSpec;
import dev.customcolors.core.IntRanges;
import dev.customcolors.pack.OwnTextures;
import dev.customcolors.pack.PackAccess;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;

/**
 * Custom item textures in the MCPatcher/OptiFine pack format ({@code mcpatcher/cit/} and {@code optifine/cit/}).
 * Item rules swap the item's icon (single-pass items in the item atlas); armor rules swap the worn armor texture.
 * Rule pictures are added to the item atlas each time it loads. Render thread only.
 */
public final class CustomItems {
    private static final long RECHECK_NS = 500_000_000L;
    private static final int COMPOUND = 10;
    private static final int STRING = 8;

    /** A rule whose items are known. */
    public static final class Rule {
        final CitSpec spec;
        final int[] enchantIds;
        /** Item rules: texture name ("" plain, "*" the file-named default) to its icon in the item atlas. */
        final Map<String, IIcon> icons = new HashMap<String, IIcon>();
        /** Armor rules: texture name ("" plain) to the picture. */
        final Map<String, ResourceLocation> armor = new HashMap<String, ResourceLocation>();

        Rule(CitSpec spec, int[] enchantIds) {
            this.spec = spec;
            this.enchantIds = enchantIds;
        }

        IIcon icon(String iconName) {
            IIcon s = iconName == null ? null : icons.get(iconName);
            if (s == null) {
                s = icons.get("");
            }
            if (s == null) {
                s = icons.get("*");
            }
            return s;
        }
    }

    private static Map<Item, Rule[]> itemRules = new IdentityHashMap<Item, Rule[]>();
    private static Map<Item, Rule[]> armorRules = new IdentityHashMap<Item, Rule[]>();
    private static boolean anyItem;
    private static boolean anyArmor;
    private static int generation;
    private static int ruleCount;
    /** Icon names this mod added to the item atlas (taken out again before the next load). */
    private static final Set<String> REGISTERED = new HashSet<String>();
    /** Icon names that are whole paths (not under textures/items/), loaded as written. */
    private static final Set<String> RAW_SPRITES = new HashSet<String>();
    private static ItemStack armorStack;

    private CustomItems() {
    }

    public static int count() {
        return ruleCount;
    }

    public static int itemModels() {
        return REGISTERED.size();
    }

    /** Before the item atlas loads its pictures: read every rule and add the item pictures to {@code registered}. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void beforeAtlas(TextureMap map, Map registered) {
        if (map.getTextureType() != 1) {
            return;
        }
        for (String name : REGISTERED) {
            registered.remove(name);
        }
        REGISTERED.clear();
        RAW_SPRITES.clear();
        generation++;
        Map<Item, List<Rule>> items = new IdentityHashMap<Item, List<Rule>>();
        Map<Item, List<Rule>> armors = new IdentityHashMap<Item, List<Rule>>();
        int count = 0;
        int setAside = 0;
        if (Switches.customItems()) {
            List<CitSpec> specs = new ArrayList<CitSpec>();
            for (String path : PackAccess.listSelected("cit")) {
                if (!path.endsWith(".properties")) {
                    continue;
                }
                Properties p = PackAccess.properties(PackAccess.at(path));
                CitSpec spec = p == null ? null : CitSpec.parse(p, path);
                if (spec != null && spec.type != CitSpec.ENCHANTMENT) {
                    specs.add(spec);
                }
            }
            // higher weight first; equal weights keep file order
            Collections.sort(specs, new Comparator<CitSpec>() {
                @Override
                public int compare(CitSpec a, CitSpec b) {
                    return Integer.compare(b.weight, a.weight);
                }
            });
            for (CitSpec spec : specs) {
                Rule rule = new Rule(spec, enchantIds(spec.enchantments));
                if (!textures(rule, map, registered)) {
                    continue;
                }
                boolean used = false;
                int own = PackAccess.rank(PackAccess.at(spec.owner));
                for (String name : spec.items) {
                    Item item = item(name);
                    if (item == null) {
                        continue;
                    }
                    if (replacedAbove(item, spec.type == CitSpec.ARMOR, own)) {
                        setAside++;
                        continue;
                    }
                    Map<Item, List<Rule>> into = spec.type == CitSpec.ARMOR ? armors : items;
                    List<Rule> list = into.get(item);
                    if (list == null) {
                        list = new ArrayList<Rule>();
                        into.put(item, list);
                    }
                    if (!list.contains(rule)) {
                        list.add(rule);
                    }
                    used = true;
                }
                if (used) {
                    count++;
                }
            }
        }
        itemRules = freeze(items);
        armorRules = freeze(armors);
        anyItem = !itemRules.isEmpty();
        anyArmor = !armorRules.isEmpty();
        ruleCount = count;
        if (setAside > 0) {
            dev.customcolors.CustomColorsMod.LOG.info("customcolors: {} custom item rule(s) left out for items a higher pack retextures", setAside);
        }
    }

    private static Map<Item, Rule[]> freeze(Map<Item, List<Rule>> in) {
        Map<Item, Rule[]> out = new IdentityHashMap<Item, Rule[]>();
        for (Map.Entry<Item, List<Rule>> e : in.entrySet()) {
            out.put(e.getKey(), e.getValue().toArray(new Rule[0]));
        }
        return out;
    }

    /** Finds the rule's pictures; false when it has none that exist. */
    @SuppressWarnings("rawtypes")
    private static boolean textures(Rule rule, TextureMap map, Map registered) {
        CitSpec spec = rule.spec;
        Map<String, String[]> all = new HashMap<String, String[]>(spec.textures);
        if (spec.defaultTexture != null && spec.type == CitSpec.ITEM) {
            all.put("*", spec.defaultTexture);
        }
        for (Map.Entry<String, String[]> e : all.entrySet()) {
            ResourceLocation loc = new ResourceLocation(e.getValue()[0], e.getValue()[1]);
            if (!PackAccess.exists(loc)) {
                continue;
            }
            if (spec.type == CitSpec.ARMOR) {
                rule.armor.put(e.getKey(), loc);
                OwnTextures.note(loc);
                OwnTextures.usable(loc);
            } else {
                String path = e.getValue()[1];
                String bare = path.substring(0, path.length() - 4);
                String name;
                if (bare.startsWith("textures/items/")) {
                    name = e.getValue()[0] + ":" + bare.substring(15);
                } else {
                    name = e.getValue()[0] + ":" + bare;
                    RAW_SPRITES.add(name);
                }
                // a picture the game already has in the atlas is shared, not added again
                boolean had = registered.containsKey(name);
                rule.icons.put(e.getKey(), icon(map, registered, name));
                if (!had) {
                    REGISTERED.add(name);
                }
            }
        }
        return spec.type == CitSpec.ARMOR ? !rule.armor.isEmpty() : !rule.icons.isEmpty();
    }

    /** The atlas file for an icon this mod registered, or null for the game's own icons. */
    public static ResourceLocation rawSprite(ResourceLocation sprite, int mip) {
        if (RAW_SPRITES.isEmpty() || !RAW_SPRITES.contains(sprite.toString())) {
            return null;
        }
        String path = sprite.getResourcePath();
        return new ResourceLocation(sprite.getResourceDomain(), mip == 0 ? path + ".png" : path + "." + mip + ".png");
    }

    /** The icon to draw for this stack: a matching rule's picture, or {@code original}. */
    public static IIcon icon(ItemStack stack, IIcon original) {
        if (!anyItem || stack == null || original == null) {
            return original;
        }
        try {
            Item item = stack.getItem();
            if (item == null || !itemRules.containsKey(item)) {
                return original;
            }
            Rule rule = state(stack).itemRule;
            if (rule == null) {
                return original;
            }
            IIcon icon = rule.icon(iconName(original.getIconName()));
            return icon == null ? original : icon;
        } catch (Throwable t) {
            dev.customcolors.CustomColorsMod.reportOnce("custom item icon", t);
            return original;
        }
    }

    /** Remembers the armor stack being drawn (its texture is asked for by material only). */
    public static void armorStack(ItemStack stack) {
        armorStack = stack;
    }

    /** The armor texture to bind instead of {@code loc} for the stack being drawn. */
    public static ResourceLocation armor(ResourceLocation loc) {
        ItemStack stack = armorStack;
        if (!anyArmor || stack == null || loc == null) {
            return loc;
        }
        try {
            Item item = stack.getItem();
            if (item == null || !armorRules.containsKey(item)) {
                return loc;
            }
            Rule rule = state(stack).armorRule;
            if (rule == null) {
                return loc;
            }
            String path = loc.getResourcePath();
            int slash = path.lastIndexOf('/');
            String name = path.substring(slash + 1);
            if (name.endsWith(".png")) {
                name = name.substring(0, name.length() - 4);
            }
            ResourceLocation swap = rule.armor.get(name);
            if (swap == null && !name.endsWith("_overlay")) {
                swap = rule.armor.get("");
            }
            return swap == null ? loc : swap;
        } catch (Throwable t) {
            dev.customcolors.CustomColorsMod.reportOnce("custom armor texture", t);
            return loc;
        }
    }

    /**
     * True when a pack above the one holding the rule replaces this item's normal look (its picture or model, or for
     * armor its worn texture). The rule then steps aside for that item, so an overlay pack placed over a main pack
     * shows its own item, as it did before custom item rules were read.
     */
    private static boolean replacedAbove(Item item, boolean armor, int own) {
        try {
            for (ResourceLocation loc : looks(item, armor)) {
                if (PackAccess.rank(loc) > own) {
                    return true;
                }
            }
        } catch (Throwable t) {
            dev.customcolors.CustomColorsMod.reportOnce("custom item pack order", t);
        }
        return false;
    }

    /** The worn armor sheet prefix for a vanilla armor item name, or null. */
    private static String armorPrefix(String name) {
        String[] known = {"leather", "chainmail", "iron", "diamond", "golden"};
        for (String k : known) {
            if (name.startsWith(k + "_")) {
                return k.equals("golden") ? "gold" : k;
            }
        }
        return null;
    }

    private static String registryName(Item item) {
        Object key = Item.itemRegistry.getNameForObject(item);
        return key == null ? null : iconName(String.valueOf(key));
    }

    private static List<ResourceLocation> looks(Item item, boolean armor) {
        List<ResourceLocation> out = new ArrayList<ResourceLocation>();
        String name = registryName(item);
        if (name == null) {
            return out;
        }
        if (armor) {
            String prefix = armorPrefix(name);
            if (prefix != null) {
                out.add(PackAccess.at("textures/models/armor/" + prefix + "_layer_1.png"));
                out.add(PackAccess.at("textures/models/armor/" + prefix + "_layer_2.png"));
            }
            return out;
        }
        // the item's icon was registered just before the atlas loads; its name is the picture's file name
        net.minecraft.util.IIcon icon = item.getIconFromDamage(0);
        String file = icon != null && icon.getIconName() != null ? iconName(icon.getIconName()) : name;
        out.add(PackAccess.at("textures/items/" + file + ".png"));
        return out;
    }

    /**
     * The atlas picture for {@code name}. Names with a slash (pictures in a cit/ folder) are put in the atlas's table
     * directly, since registerIcon refuses them on this version; completeResourceLocation then loads them from their
     * own path.
     */
    @SuppressWarnings("unchecked")
    private static net.minecraft.util.IIcon icon(TextureMap map, Map registered, String name) {
        if (name.indexOf('/') < 0) {
            return map.registerIcon(name);
        }
        Object have = registered.get(name);
        if (have instanceof net.minecraft.util.IIcon) {
            return (net.minecraft.util.IIcon) have;
        }
        CitSprite sprite = new CitSprite(name);
        registered.put(name, sprite);
        return sprite;
    }

    private static String iconName(String icon) {
        if (icon == null) {
            return null;
        }
        int slash = icon.lastIndexOf('/');
        int colon = icon.lastIndexOf(':');
        return icon.substring(Math.max(slash, colon) + 1);
    }

    private static CitState state(ItemStack stack) {
        CitHolder holder = (CitHolder) (Object) stack;
        CitState st = holder.customcolors$cit();
        long now = System.nanoTime();
        Item item = stack.getItem();
        NBTTagCompound tag = stack.getTagCompound();
        int damage = stack.getMetadata();
        if (st != null && st.generation == generation && st.item == item && st.tag == tag && st.damage == damage
                && st.size == stack.stackSize && now - st.checkedNs < RECHECK_NS) {
            return st;
        }
        if (st == null) {
            st = new CitState();
            holder.customcolors$cit(st);
        }
        st.generation = generation;
        st.item = item;
        st.tag = tag;
        st.damage = damage;
        st.size = stack.stackSize;
        st.checkedNs = now;
        st.itemRule = first(itemRules.get(item), stack);
        st.armorRule = first(armorRules.get(item), stack);
        return st;
    }

    private static Rule first(Rule[] rules, ItemStack stack) {
        if (rules == null) {
            return null;
        }
        for (Rule r : rules) {
            if (matches(r, stack)) {
                return r;
            }
        }
        return null;
    }

    private static boolean matches(Rule rule, ItemStack stack) {
        CitSpec spec = rule.spec;
        if (spec.damage != null) {
            int d = stack.getMetadata();
            if (spec.damageMask >= 0) {
                d &= spec.damageMask;
            }
            if (spec.damage.percent()) {
                int max = stack.getMaxDurability();
                if (max <= 0) {
                    return false;
                }
                d = (int) (100L * d / max);
            }
            if (!spec.damage.contains(d)) {
                return false;
            }
        }
        if (spec.stackSize != null && !spec.stackSize.contains(stack.stackSize)) {
            return false;
        }
        if (rule.enchantIds != null || spec.enchantmentLevels != null) {
            if (!enchanted(rule.enchantIds, spec.enchantmentLevels, stack)) {
                return false;
            }
        }
        if (!spec.nbt.isEmpty()) {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag == null) {
                return false;
            }
            for (CitSpec.NbtTest test : spec.nbt) {
                if (!nbt(tag, test, 0)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean enchanted(int[] ids, IntRanges levels, ItemStack stack) {
        NBTTagList list;
        if (stack.getItem() == Items.enchanted_book) {
            NBTTagCompound tag = stack.getTagCompound();
            list = tag == null ? null : tag.getTagList("StoredEnchantments", COMPOUND);
        } else {
            list = stack.getEnchantmentTagList();
        }
        if (list == null) {
            return false;
        }
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound e = list.getCompoundTagAt(i);
            int id = e.getShort("id");
            int lvl = e.getShort("lvl");
            boolean idOk = ids == null;
            if (!idOk) {
                for (int want : ids) {
                    if (want == id) {
                        idOk = true;
                        break;
                    }
                }
            }
            if (idOk && (levels == null || levels.contains(lvl))) {
                return true;
            }
        }
        return false;
    }

    private static boolean nbt(NBTBase at, CitSpec.NbtTest test, int depth) {
        if (depth == test.path.length) {
            return test.match.matches(text(at));
        }
        String part = test.path[depth];
        if (at instanceof NBTTagCompound) {
            NBTBase next = ((NBTTagCompound) at).getTag(part);
            return next != null && nbt(next, test, depth + 1);
        }
        if (at instanceof NBTTagList) {
            NBTTagList list = (NBTTagList) at;
            if ("*".equals(part)) {
                for (int i = 0; i < list.tagCount(); i++) {
                    if (listEntry(list, i, test, depth + 1)) {
                        return true;
                    }
                }
                return false;
            }
            int index;
            try {
                index = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                return false;
            }
            return index >= 0 && index < list.tagCount() && listEntry(list, index, test, depth + 1);
        }
        return false;
    }

    /** Lists only hand out compounds and strings by index here; other list entries are not matched. */
    private static boolean listEntry(NBTTagList list, int index, CitSpec.NbtTest test, int depth) {
        int type = list.getTagType();
        if (type == COMPOUND) {
            return nbt(list.getCompoundTagAt(index), test, depth);
        }
        if (type == STRING && depth == test.path.length) {
            return test.match.matches(list.getStringTagAt(index));
        }
        return false;
    }

    private static String text(NBTBase tag) {
        if (tag instanceof NBTTagString) {
            return ((NBTTagString) tag).getString();
        }
        if (tag == null) {
            return null;
        }
        String s = tag.toString();
        int id = tag.getId();
        if (id >= 1 && id <= 6 && !s.isEmpty()) {
            // numbers print with a type letter (5b, 5s, 5L, 5.0f, 5.0d): compare the plain number
            char last = s.charAt(s.length() - 1);
            if (Character.isLetter(last)) {
                s = s.substring(0, s.length() - 1);
            }
            if (tag instanceof NBTTagFloat || tag instanceof NBTTagDouble) {
                try {
                    double d = Double.parseDouble(s);
                    return d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString((long) d) : Double.toString(d);
                } catch (NumberFormatException e) {
                    return s;
                }
            }
        }
        return s;
    }

    private static Item item(String name) {
        try {
            Object o = Item.itemRegistry.getObject(name.indexOf(':') < 0 ? "minecraft:" + name : name);
            if (o instanceof Item) {
                return (Item) o;
            }
            return Item.getItemById(Integer.parseInt(name));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int[] enchantIds(String[] names) {
        if (names.length == 0) {
            return null;
        }
        int[] ids = new int[names.length];
        int n = 0;
        for (String name : names) {
            int id = CitSpec.enchantmentId(name);
            if (id >= 0) {
                ids[n++] = id;
            }
        }
        return Arrays.copyOf(ids, n);
    }
}
