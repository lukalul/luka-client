package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Worn armour (helmet first) with its remaining durability, and optionally the held item under it. */
public final class ArmourModule extends AbstractHudModule {
  private static final int ICON = 16, GAP = 2;
  private final Setting.Choice layout = grouped("Display", add(Setting.tip(new Setting.Choice("Layout", "Vertical", "Vertical", "Horizontal"), "")));
  private final Setting.Choice value = grouped("Display", add(Setting.tip(new Setting.Choice("Durability", "Percent", "Percent", "Remaining", "Hidden"), "")));
  private final Setting.Toggle helmet = grouped("Pieces", add(new Setting.Toggle("Helmet", true, "Show the helmet")));
  private final Setting.Toggle chestplate = grouped("Pieces", add(new Setting.Toggle("Chestplate", true, "Show the chestplate")));
  private final Setting.Toggle leggings = grouped("Pieces", add(new Setting.Toggle("Leggings", true, "Show the leggings")));
  private final Setting.Toggle boots = grouped("Pieces", add(new Setting.Toggle("Boots", true, "Show the boots")));
  private final Setting.Toggle heldItem = grouped("Pieces", add(new Setting.Toggle("Show held item", false, "Durability for tools, the count for stacks")));
  private final Setting.Slider lowAt = grouped("Display", adv(new Setting.Slider("Low warning at", 25, 1, 100, 1, "Percent of durability left")));
  private final Setting.Color lowColor = grouped("Display", adv(new Setting.Color("Low durability color", 0xFFFF5555, "")));
  /** Slots 0-3: helmet to boots; slot 4: the held item. */
  private static final int SLOTS = 5, HELD = 4;
  private final ItemStack[] pieces = new ItemStack[SLOTS];
  private ItemStack[] samples;
  private final String[] labels = new String[SLOTS];
  private final int[] keys = {-2, -2, -2, -2, -2};
  private final String[] modes = new String[SLOTS];
  private final int[] lowPercents = new int[SLOTS];
  /** The switched-on slots in draw order (helmet first); switched-off pieces leave no gap. */
  private final int[] order = new int[SLOTS];
  private int count;
  private String lastLayout;
  private int lastMask = -1;
  private final boolean[] low = new boolean[SLOTS];

  public ArmourModule() {
    super("Armour status", false, Anchor.CENTER_LEFT, 5, 50, 70, 16);
    background.setDefault(false);
  }

  private boolean shown(int slot) {
    switch (slot) {
      case 0: return helmet.get();
      case 1: return chestplate.get();
      case 2: return leggings.get();
      case 3: return boots.get();
      default: return heldItem.get();
    }
  }

  @Override public void tick() {
    boolean changed = false;
    int pct = Math.round(lowAt.get());
    int mask = 0;
    for (int i = 0; i < SLOTS; i++) {
      boolean on = shown(i);
      if (on) mask |= 1 << i;
      ItemStack stack = mc.thePlayer == null || !on ? null
          : i == HELD ? mc.thePlayer.getHeldItem() : mc.thePlayer.inventory.armorInventory[3 - i];
      pieces[i] = stack;
      if (stack == null) low[i] = false; // a switched-off or empty slot never warns
      int key = stack == null ? -1 : stack.getMaxDamage() * 4096 + stack.getItemDamage();
      // the held item also changes with the item itself and the stack size
      if (i == HELD && stack != null) key = key * 31 + Item.getIdFromItem(stack.getItem()) * 128 + stack.stackSize;
      String mode = value.get();
      if (key == keys[i] && mode == modes[i] && pct == lowPercents[i]) continue;
      keys[i] = key;
      modes[i] = mode;
      lowPercents[i] = pct;
      labels[i] = stack == null ? null : label(stack, i, pct);
      changed = true;
    }
    String lay = layout.get();
    if (syncOrder(mask) | changed || lay != lastLayout) {
      lastLayout = lay;
      resize();
    }
  }

  private int mask() {
    int mask = 0;
    for (int i = 0; i < SLOTS; i++) if (shown(i)) mask |= 1 << i;
    return mask;
  }

  /** Rebuilds the draw order when the piece switches changed; true if it did. */
  private boolean syncOrder(int mask) {
    if (mask == lastMask) return false;
    lastMask = mask;
    count = 0;
    for (int i = 0; i < SLOTS; i++) if ((mask & 1 << i) != 0) order[count++] = i;
    return true;
  }

  private String label(ItemStack stack, int i, int lowPercent) {
    int max = stack.getMaxDamage();
    low[i] = false;
    if ("Hidden".equals(value.get())) return null;
    if (max <= 0) return i == HELD && stack.stackSize > 1 ? Integer.toString(stack.stackSize) : null;
    int left = max - stack.getItemDamage();
    low[i] = left * 100 < max * lowPercent;
    return "Remaining".equals(value.get()) ? Integer.toString(left) : left * 100 / max + "%";
  }

  private void resize() {
    boolean vertical = "Vertical".equals(layout.get());
    boolean text = !"Hidden".equals(value.get());
    int n = count;
    if (n == 0) { size(0, 0); return; } // every piece switched off: no box, like Toggle Sprint without its label
    int widest = text ? textWidth("100%") : 0;
    for (int k = 0; k < n; k++) if (labels[order[k]] != null) widest = Math.max(widest, textWidth(labels[order[k]]));
    if (vertical) size(ICON + (text ? 4 + widest : 0), n * ICON + (n - 1) * GAP);
    else size(Math.max(n * ICON + (n - 1) * GAP, n * Math.max(ICON, widest) + (n - 1) * GAP), ICON + (text ? 1 + lineHeight() : 0));
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (mc.thePlayer == null && !editor) return;
    // the module only ticks while on: an editor preview of a switched-off module follows the switches here
    if (syncOrder(mask())) resize();
    boolean vertical = "Vertical".equals(layout.get());
    int n = count;
    if (n == 0) return;
    float cell = vertical ? ICON : (contentWidth() - (n - 1) * GAP) / (float) n;
    for (int k = 0; k < n; k++) {
      int i = order[k];
      ItemStack stack = pieces[i];
      String label = labels[i];
      if (editor && stack == null) label = "Hidden".equals(value.get()) ? null : "100%";
      float x = vertical ? 0 : k * (cell + GAP), y = vertical ? k * (ICON + GAP) : 0;
      float iconX = vertical ? x : x + (cell - ICON) / 2f;
      if (stack != null) item(stack, (int) iconX, (int) y);
      else if (editor) item(sample(i), (int) iconX, (int) y);
      if (label == null) continue;
      int color = low[i] && stack != null ? lowColor.get() : textColor.get();
      if (vertical) text(label, ICON + 4, y + (ICON - lineHeight()) / 2f + 1, color);
      else text(label, x + (cell - textWidth(label)) / 2f, ICON + 1, color);
    }
  }

  /** Editor-only placeholder armour so an unequipped preview looks like the real thing. */
  private ItemStack sample(int slot) {
    if (samples == null)
      samples = new ItemStack[] {new ItemStack(Items.diamond_helmet), new ItemStack(Items.diamond_chestplate), new ItemStack(Items.diamond_leggings), new ItemStack(Items.diamond_boots), new ItemStack(Items.diamond_sword)};
    return samples[slot];
  }

  private void item(ItemStack stack, int x, int y) {
    GlStateManager.enableRescaleNormal();
    RenderHelper.enableGUIStandardItemLighting();
    mc.getRenderItem().renderItemAndEffectIntoGUI(stack, x, y);
    RenderHelper.disableStandardItemLighting();
    GlStateManager.disableRescaleNormal();
    GlStateManager.enableBlend();
  }
}
