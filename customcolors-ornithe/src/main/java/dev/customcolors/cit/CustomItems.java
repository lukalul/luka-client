package dev.customcolors.cit;

import dev.customcolors.CustomColorsMod;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.BlockPartFace;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.block.model.ItemModelGenerator;
import net.minecraft.client.renderer.block.model.ModelBlock;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelRotation;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.item.Item;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

/**
 * Custom item textures in the MCPatcher/OptiFine pack format ({@code mcpatcher/cit/} and {@code optifine/cit/}).
 * Item rules swap the item's model for a flat model of the rule's picture (inventory, hand, dropped, item frames);
 * armor rules swap the worn armor texture. Rules are read while the block atlas is being built, so their pictures
 * are stitched into it; the flat models are made right after. Render thread only.
 */
public final class CustomItems {
    private static final long RECHECK_NS = 500_000_000L;
    private static final EnumFacing[] FACES = EnumFacing.values();

    /** A rule whose items are known. */
    public static final class Rule {
        final CitSpec spec;
        final int[] enchantIds;
        /** Item rules: texture name ("" plain, "*" the file-named default) to atlas sprite name. */
        final Map<String, String> sprites = new HashMap<String, String>();
        /** Armor rules: texture name ("" plain) to the picture. */
        final Map<String, ResourceLocation> armor = new HashMap<String, ResourceLocation>();

        Rule(CitSpec spec, int[] enchantIds) {
            this.spec = spec;
            this.enchantIds = enchantIds;
        }

        String sprite(String iconName) {
            String s = iconName == null ? null : sprites.get(iconName);
            if (s == null) {
                s = sprites.get("");
            }
            if (s == null) {
                s = sprites.get("*");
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
    private static TextureMap atlas;
    /** Sprite names that are whole paths (not under textures/), loaded as written. */
    private static final Set<String> RAW_SPRITES = new HashSet<String>();
    /** Sprite name to the quads of its flat item model, made once the atlas is built. */
    private static final Map<String, List<BakedQuad>> QUADS = new HashMap<String, List<BakedQuad>>();
    /** Sprite name to (vanilla model to the flat model with that model's hand and GUI positions). */
    private static final Map<String, Map<IBakedModel, IBakedModel>> MODELS = new HashMap<String, Map<IBakedModel, IBakedModel>>();
    private static ItemStack armorStack;

    private CustomItems() {
    }

    public static int count() {
        return ruleCount;
    }

    public static int itemModels() {
        return QUADS.size();
    }

    /** Before the block atlas loads its pictures: read every rule and register the item pictures. */
    public static void beforeAtlas(TextureMap map) {
        if (map != Minecraft.getMinecraft().getTextureMapBlocks()) {
            return;
        }
        atlas = map;
        generation++;
        RAW_SPRITES.clear();
        QUADS.clear();
        MODELS.clear();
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
                if (!textures(rule, map)) {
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
            CustomColorsMod.LOG.info("customcolors: {} custom item rule(s) left out for items a higher pack retextures", setAside);
        }
    }

    /** After the block atlas is built: make the flat item models' quads. */
    public static void afterAtlas(TextureMap map) {
        if (map != atlas || !anyItem) {
            return;
        }
        ItemModelGenerator generator = new ItemModelGenerator();
        FaceBakery bakery = new FaceBakery();
        TextureAtlasSprite missing = map.getMissingSprite();
        Set<String> names = new HashSet<String>();
        for (Rule[] rules : itemRules.values()) {
            for (Rule r : rules) {
                names.addAll(r.sprites.values());
            }
        }
        for (String name : names) {
            try {
                TextureAtlasSprite sprite = map.getAtlasSprite(name);
                if (sprite == null || sprite == missing) {
                    continue;
                }
                ModelBlock block = ModelBlock.deserialize("{\"parent\":\"builtin/generated\",\"textures\":{\"layer0\":"
                    + new com.google.gson.JsonPrimitive(name).toString() + "}}");
                ModelBlock flat = generator.makeItemModel(map, block);
                if (flat == null) {
                    continue;
                }
                List<BakedQuad> quads = new ArrayList<BakedQuad>();
                for (BlockPart part : flat.getElements()) {
                    for (Map.Entry<EnumFacing, BlockPartFace> face : part.mapFaces.entrySet()) {
                        quads.add(bakery.makeBakedQuad(part.positionFrom, part.positionTo, face.getValue(), sprite,
                            face.getKey(), ModelRotation.X0_Y0, part.partRotation, false, part.shade));
                    }
                }
                QUADS.put(name, quads);
            } catch (Throwable t) {
                CustomColorsMod.reportOnce("custom item " + name, t);
            }
        }
    }

    /** The model to draw for this stack: a flat model of a matching rule's picture, or {@code original}. */
    public static IBakedModel model(ItemStack stack, IBakedModel original) {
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
            TextureAtlasSprite particle = original.getParticleTexture();
            String sprite = rule.sprite(particle == null ? null : iconName(particle.getIconName()));
            if (sprite == null) {
                return original;
            }
            Map<IBakedModel, IBakedModel> made = MODELS.get(sprite);
            if (made == null) {
                made = new IdentityHashMap<IBakedModel, IBakedModel>();
                MODELS.put(sprite, made);
            }
            IBakedModel flat = made.get(original);
            if (flat == null) {
                List<BakedQuad> quads = QUADS.get(sprite);
                if (quads == null) {
                    flat = original;
                } else {
                    List<List<BakedQuad>> faces = new ArrayList<List<BakedQuad>>(FACES.length);
                    for (int i = 0; i < FACES.length; i++) {
                        faces.add(Collections.<BakedQuad>emptyList());
                    }
                    flat = new SimpleBakedModel(quads, faces, false, false, atlas.getAtlasSprite(sprite),
                        original.getItemCameraTransforms());
                }
                made.put(original, flat);
            }
            return flat;
        } catch (Throwable t) {
            CustomColorsMod.reportOnce("custom item model", t);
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
            CustomColorsMod.reportOnce("custom armor texture", t);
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
            CustomColorsMod.reportOnce("custom item pack order", t);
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
        ResourceLocation model = PackAccess.at("models/item/" + name + ".json");
        out.add(model);
        String layer = layer0(model);
        out.add(PackAccess.at("textures/" + (layer != null ? layer : "items/" + name) + ".png"));
        return out;
    }

    private static final java.util.regex.Pattern LAYER0 = java.util.regex.Pattern.compile("\"layer0\"\\s*:\\s*\"([^\"]+)\"");

    /** The model's first texture layer ("items/gold_sword"), from the model the selected packs give, or null. */
    private static String layer0(ResourceLocation model) {
        java.io.InputStream in = null;
        try {
            in = Minecraft.getMinecraft().getResourceManager().getResource(model).getInputStream();
            java.util.Scanner sc = new java.util.Scanner(in, "UTF-8").useDelimiter("\\A");
            java.util.regex.Matcher m = LAYER0.matcher(sc.hasNext() ? sc.next() : "");
            if (!m.find()) {
                return null;
            }
            String v = m.group(1);
            return v.startsWith("minecraft:") ? v.substring("minecraft:".length()) : v;
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (java.io.IOException ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static String iconName(String icon) {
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
        int damage = stack.getItemDamage();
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
            int d = stack.getItemDamage();
            if (spec.damageMask >= 0) {
                d &= spec.damageMask;
            }
            if (spec.damage.percent()) {
                int max = stack.getMaxDamage();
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
        NBTTagList list = stack.getItem() instanceof ItemEnchantedBook
            ? ((ItemEnchantedBook) stack.getItem()).getEnchantments(stack) : stack.getEnchantmentTagList();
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
                    if (nbt(list.get(i), test, depth + 1)) {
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
            return index >= 0 && index < list.tagCount() && nbt(list.get(index), test, depth + 1);
        }
        return false;
    }

    private static String text(NBTBase tag) {
        if (tag instanceof NBTTagString) {
            return ((NBTTagString) tag).getString();
        }
        if (tag instanceof NBTTagFloat || tag instanceof NBTTagDouble) {
            double d = ((NBTBase.NBTPrimitive) tag).getDouble();
            return d == Math.rint(d) && !Double.isInfinite(d) ? Long.toString((long) d) : Double.toString(d);
        }
        if (tag instanceof NBTBase.NBTPrimitive) {
            return Long.toString(((NBTBase.NBTPrimitive) tag).getLong());
        }
        return tag == null ? null : tag.toString();
    }

    private static Map<Item, Rule[]> freeze(Map<Item, List<Rule>> in) {
        Map<Item, Rule[]> out = new IdentityHashMap<Item, Rule[]>();
        for (Map.Entry<Item, List<Rule>> e : in.entrySet()) {
            out.put(e.getKey(), e.getValue().toArray(new Rule[0]));
        }
        return out;
    }

    /** Finds the rule's pictures; false when it has none that exist. */
    private static boolean textures(Rule rule, TextureMap map) {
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
            } else {
                String path = e.getValue()[1];
                String bare = path.substring(0, path.length() - 4);
                String name;
                if (bare.startsWith("textures/")) {
                    name = e.getValue()[0] + ":" + bare.substring(9);
                } else {
                    name = e.getValue()[0] + ":" + bare;
                    RAW_SPRITES.add(name);
                }
                map.registerSprite(new ResourceLocation(name));
                rule.sprites.put(e.getKey(), name);
            }
        }
        return spec.type == CitSpec.ARMOR ? !rule.armor.isEmpty() : !rule.sprites.isEmpty();
    }

    /** The atlas file for a sprite this mod registered, or null for the game's own sprites. */
    public static ResourceLocation rawSprite(ResourceLocation sprite, int mip) {
        if (RAW_SPRITES.isEmpty() || !RAW_SPRITES.contains(sprite.toString())) {
            return null;
        }
        String path = sprite.getResourcePath();
        return new ResourceLocation(sprite.getResourceDomain(), mip == 0 ? path + ".png" : path + "." + mip + ".png");
    }

    private static Item item(String name) {
        try {
            return Item.getByNameOrId(name);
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
            if (id < 0) {
                try {
                    Enchantment ench = Enchantment.getEnchantmentByLocation(name);
                    id = ench == null ? -1 : ench.effectId;
                } catch (RuntimeException ignored) {
                    id = -1;
                }
            }
            if (id >= 0) {
                ids[n++] = id;
            }
        }
        return Arrays.copyOf(ids, n);
    }
}
