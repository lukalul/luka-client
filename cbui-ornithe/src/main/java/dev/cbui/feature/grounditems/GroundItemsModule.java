package dev.cbui.feature.grounditems;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * How item entities lying on the ground are drawn: no bobbing, one copy per item, and size, with a size of its own for
 * single items (a list of valuable items, plus any item typed by name). Only the picture changes; pickup and physics
 * stay vanilla.
 */
public final class GroundItemsModule extends FeatureModule implements Features.Synced {
  private static final String SINGLE = "Sizes for single items";
  private static final String SINGLE_TIP = "Size of this item on the ground; 0 uses Item size";

  private final Setting.Toggle holdStill = add(new Setting.Toggle(
      "Hold items still", false, "Dropped items stop bobbing up and down"));
  private final Setting.Slider copyCap = add(new Setting.Slider(
      "Copies per stack", 0, 0, 64, 1,
      "0 keeps vanilla. High values cost FPS where many items lie around"));
  private final Setting.Slider size = add(new Setting.Slider(
      "Item size", 1, 0, 3, 0.1f, ""));
  /** Before 2026-12-09 one size for a ticked list; kept hidden so old configs move to the per-item sizes once. */
  private final Setting.Slider pickedSize = Setting.showWhen(add(new Setting.Slider(
      "Size for picked items", 0, 0, 3, 0.1f, "")), () -> false);
  private final Setting.Text otherSizes = add(new Setting.Text("Other items", "",
      "More items by name and size, for example: tnt=2, diamond_pickaxe=1.5"));

  /** Row label, registry name and default of every pickable item kind, in menu order. */
  private static final Object[][] KINDS = {
      {"Apples", "minecraft:apple", true},
      {"Golden apples", "minecraft:golden_apple", true},
      {"Gold ingots", "minecraft:gold_ingot", true},
      {"Gold nuggets", "minecraft:gold_nugget", true},
      {"Gold blocks", "minecraft:gold_block", true},
      {"Mob heads", "minecraft:skull", true},
      {"Ender pearls", "minecraft:ender_pearl", false},
      {"Diamonds", "minecraft:diamond", false},
      {"Emeralds", "minecraft:emerald", false},
      {"Iron ingots", "minecraft:iron_ingot", false},
      {"Golden carrots", "minecraft:golden_carrot", false},
      {"Potions", "minecraft:potion", false},
      {"Bottles o' enchanting", "minecraft:experience_bottle", false},
      {"Arrows", "minecraft:arrow", false},
      {"Diamond swords", "minecraft:diamond_sword", false},
      {"Diamond helmets", "minecraft:diamond_helmet", false},
      {"Diamond chestplates", "minecraft:diamond_chestplate", false},
      {"Diamond leggings", "minecraft:diamond_leggings", false},
      {"Diamond boots", "minecraft:diamond_boots", false},
      {"Gold ore blocks", "minecraft:gold_ore", false},
  };

  /** The old tick boxes (hidden, read once by {@link #sync}). */
  private final Setting.Toggle[] picks = new Setting.Toggle[KINDS.length];
  private final Setting.Slider[] kindSizes = new Setting.Slider[KINDS.length];

  /** Item -> size from the sliders and the typed list, rebuilt when any of them changes. */
  private Map<Item, Float> sizes = Collections.emptyMap();
  private String sizesKey;

  public GroundItemsModule() {
    super("Dropped Item Tweaks", false);
    for (int i = 0; i < KINDS.length; i++) {
      picks[i] = Setting.showWhen(add(new Setting.Toggle((String) KINDS[i][0], (Boolean) KINDS[i][2], "")), () -> false);
      kindSizes[i] = grouped(SINGLE, add(new Setting.Slider(KINDS[i][0] + " size", 0, 0, 3, 0.1f, SINGLE_TIP)));
    }
    otherSizes.setGroup(SINGLE);
    fold(SINGLE);
  }

  /** An old config with "Size for picked items" set: each ticked item gets that size as its own, once. */
  @Override
  public void sync() {
    float old = pickedSize.get();
    if (old <= 0f) return;
    for (int i = 0; i < KINDS.length; i++) if (picks[i].get() && kindSizes[i].get() <= 0f) kindSizes[i].set(old);
    pickedSize.set(0f);
    if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
  }

  @Override public String category() { return "VISUALS"; }

  /** The module when it exists and is switched on, otherwise null. */
  public static GroundItemsModule active() {
    try {
      GroundItemsModule module = Features.get(GroundItemsModule.class);
      return module != null && module.enabled() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  /** The bob's sine value: -1 pins the item to the bottom of its float. */
  public float bobWave(float vanillaWave) {
    return holdStill.get() ? -1f : vanillaWave;
  }

  /** True when this stack should not be drawn at all (its size is 0). */
  public boolean hidden(ItemStack stack) {
    return sizeFor(stack) <= 0f;
  }

  /**
   * Called right after vanilla moved the matrix to the item's resting point. Vanilla raises that point a quarter of
   * the model's ground height above the entity, so the model's foot sits on the ground; scaling around the entity's
   * own position (lift first, then scale) keeps it there at any size.
   */
  public void resize(ItemStack stack, IBakedModel model) {
    float factor = sizeFor(stack);
    if (factor <= 0f || Math.abs(factor - 1f) < 1e-3f) return;
    float groundHeight = model == null ? 1f
        : model.getItemCameraTransforms().getTransform(ItemCameraTransforms.TransformType.GROUND).scale.y;
    GlStateManager.translate(0f, 0.25f * groundHeight * (factor - 1f), 0f);
    GlStateManager.scale(factor, factor, factor);
  }

  /** Copies to draw for this stack: vanilla's count unless a cap is set, then the real count up to the cap. */
  public int copies(ItemStack stack, int vanillaCopies) {
    int cap = Math.round(copyCap.get());
    if (cap <= 0 || stack == null) return vanillaCopies;
    return Math.max(1, Math.min(stack.stackSize, cap));
  }

  /** Size multiplier for this stack (1 = vanilla). */
  public float sizeFor(ItemStack stack) {
    if (stack != null) {
      Float own = sizes().get(stack.getItem());
      if (own != null) return own;
    }
    return size.get();
  }

  private Map<Item, Float> sizes() {
    StringBuilder key = new StringBuilder(otherSizes.get());
    for (Setting.Slider s : kindSizes) key.append('|').append(s.get());
    String k = key.toString();
    if (!k.equals(sizesKey)) {
      sizes = buildSizes();
      sizesKey = k;
    }
    return sizes;
  }

  private Map<Item, Float> buildSizes() {
    Map<Item, Float> out = new IdentityHashMap<Item, Float>();
    // typed first, so a slider for the same item wins
    for (String part : otherSizes.get().split("[,;\n]")) {
      int eq = part.indexOf('=');
      if (eq <= 0) continue;
      String name = part.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_');
      if (!name.contains(":")) name = "minecraft:" + name;
      try {
        float value = Float.parseFloat(part.substring(eq + 1).trim());
        Item item = Item.getByNameOrId(name);
        if (item != null && value >= 0f && value <= 10f) out.put(item, value);
      } catch (NumberFormatException ignored) {
        // a half-typed entry; skipped until it reads as a number
      }
    }
    for (int i = 0; i < KINDS.length; i++) {
      float v = kindSizes[i].get();
      if (v <= 0f) continue;
      Item item = Item.getByNameOrId((String) KINDS[i][1]);
      if (item != null) out.put(item, v);
    }
    return out;
  }
}
