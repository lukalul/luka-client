package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * How item entities lying on the ground are drawn: no bobbing, one copy per item, and size (with a separate size for a
 * hand-picked list of valuable items). Only the picture changes; pickup and physics stay vanilla.
 */
public final class DroppedItemTweaks extends Module {
    private static DroppedItemTweaks instance;
    private static final String PICK_TIP = "Use the picked-items size for this item";

    private final Setting.Toggle holdStill = add(new Setting.Toggle("Hold items still", false, "Dropped items stop bobbing up and down"));
    private final Setting.Slider copyCap = add(new Setting.Slider("Copies per stack", 0, 0, 64, 1,
            "One copy per item up to this; 0 is vanilla. High values cost FPS"));
    private final Setting.Slider size = add(new Setting.Slider("Item size", 1, 0, 3, 0.1f, ""));
    private final Setting.Slider pickedSize = add(new Setting.Slider("Size for picked items", 0, 0, 3, 0.1f,
            "Size for the items ticked below. 0 turns it off"));

    /** Row label, default, and the 26.3 item ids it covers (the 1.8.9 item, plus its newer relatives). */
    private static final Object[][] KINDS = {
            {"Apples", true, new String[] {"apple"}},
            {"Golden apples", true, new String[] {"golden_apple", "enchanted_golden_apple"}},
            {"Gold ingots", true, new String[] {"gold_ingot"}},
            {"Gold nuggets", true, new String[] {"gold_nugget"}},
            {"Gold blocks", true, new String[] {"gold_block"}},
            {"Mob heads", true, new String[] {"player_head", "zombie_head", "skeleton_skull", "wither_skeleton_skull",
                    "creeper_head", "dragon_head", "piglin_head"}},
            {"Ender pearls", false, new String[] {"ender_pearl"}},
            {"Diamonds", false, new String[] {"diamond"}},
            {"Emeralds", false, new String[] {"emerald"}},
            {"Iron ingots", false, new String[] {"iron_ingot"}},
            {"Golden carrots", false, new String[] {"golden_carrot"}},
            {"Potions", false, new String[] {"potion", "splash_potion", "lingering_potion"}},
            {"Bottles o' enchanting", false, new String[] {"experience_bottle"}},
            {"Arrows", false, new String[] {"arrow", "spectral_arrow", "tipped_arrow"}},
            {"Diamond swords", false, new String[] {"diamond_sword"}},
            {"Diamond helmets", false, new String[] {"diamond_helmet"}},
            {"Diamond chestplates", false, new String[] {"diamond_chestplate"}},
            {"Diamond leggings", false, new String[] {"diamond_leggings"}},
            {"Diamond boots", false, new String[] {"diamond_boots"}},
            {"Gold ore blocks", false, new String[] {"gold_ore", "deepslate_gold_ore"}},
    };

    private final Setting.Toggle[] picks = new Setting.Toggle[KINDS.length];
    /** Items whose toggle is on, rebuilt only when the toggles change. */
    private Map<Item, Boolean> picked = new IdentityHashMap<>();
    private long pickedMask = -1L;

    public DroppedItemTweaks() {
        super("Dropped Item Tweaks", "VISUALS", "Items on the ground: no bobbing, one copy per item, and their size", false);
        for (int i = 0; i < KINDS.length; i++) {
            picks[i] = add(new Setting.Toggle((String) KINDS[i][0], (Boolean) KINDS[i][1], PICK_TIP));
        }
        instance = this;
    }

    public static DroppedItemTweaks active() {
        DroppedItemTweaks m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** True when the bob should be pinned to the bottom of its float. */
    public static boolean holdStill() {
        DroppedItemTweaks m = active();
        return m != null && m.holdStill.on();
    }

    /** Size multiplier for this stack (1 = vanilla, 0 = not drawn). */
    public static float sizeFor(ItemStack stack) {
        DroppedItemTweaks m = active();
        if (m == null) return 1f;
        float p = m.pickedSize.get();
        if (p > 0f && stack != null && m.isPicked(stack.getItem())) return p;
        return m.size.get();
    }

    /** Copies to draw for this stack: vanilla's count unless a cap is set, then the real count up to the cap. */
    public static int copies(ItemStack stack, int vanilla) {
        DroppedItemTweaks m = active();
        if (m == null || stack == null) return vanilla;
        int cap = Math.round(m.copyCap.get());
        if (cap <= 0) return vanilla;
        return Math.max(1, Math.min(stack.getCount(), cap));
    }

    private boolean isPicked(Item item) {
        if (item == null) return false;
        long mask = 0L;
        for (int i = 0; i < picks.length; i++) if (picks[i].on()) mask |= 1L << i;
        if (mask != pickedMask) rebuild(mask);
        return picked.containsKey(item);
    }

    private void rebuild(long mask) {
        Map<Item, Boolean> items = new IdentityHashMap<>();
        for (int i = 0; i < KINDS.length; i++) {
            if ((mask & (1L << i)) == 0) continue;
            for (String id : (String[]) KINDS[i][2]) {
                try {
                    Identifier key = Identifier.withDefaultNamespace(id);
                    if (BuiltInRegistries.ITEM.containsKey(key)) items.put(BuiltInRegistries.ITEM.getValue(key), Boolean.TRUE);
                } catch (Throwable t) {
                    dev.luka.Luka.report("Dropped Item Tweaks item " + id, t);
                }
            }
        }
        picked = items;
        pickedMask = mask;
    }
}
