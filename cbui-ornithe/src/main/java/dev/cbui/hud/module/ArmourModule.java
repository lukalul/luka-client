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
  private final Setting.Choice layout = grouped("Display", add(Setting.tip(new Setting.Choice("Layout", "Vertical", "Vertical", "Horizontal"), "Stack the armour pieces in a column or lay them in a row")));
  private final Setting.Choice value = grouped("Display", add(Setting.tip(new Setting.Choice("Durability", "Percent", "Percent", "Remaining", "Hidden"), "What to show next to each piece: percent left, uses left, or nothing")));
  private final Setting.Toggle heldItem = grouped("Display", add(new Setting.Toggle("Show held item", false, "Add the item in your hand after the armour (durability for tools, the count for stacks)")));
  private final Setting.Slider lowAt = grouped("Display", adv(new Setting.Slider("Low warning at", 25, 1, 100, 1, "A piece with less than this percent of its durability left uses Low durability color")));
  private final Setting.Color lowColor = grouped("Display", adv(new Setting.Color("Low durability color", 0xFFFF5555, "Colour used when a piece is nearly broken")));
  /** Slots 0-3: helmet to boots; slot 4: the held item. */
  private static final int SLOTS = 5, HELD = 4;
  private final ItemStack[] pieces = new ItemStack[SLOTS];
  private ItemStack[] samples;
  private final String[] labels = new String[SLOTS];
  private final int[] keys = {-2, -2, -2, -2, -2};
  private final String[] modes = new String[SLOTS];
  private final int[] lowPercents = new int[SLOTS];
  private String lastLayout;
  private boolean lastHeld;
  private final boolean[] low = new boolean[SLOTS];

  public ArmourModule() {
    super("Armour status", false, Anchor.CENTER_LEFT, 5, 50, 70, 16);
    background.set(false);
  }

  @Override public void tick() {
    boolean changed = false;
    int pct = Math.round(lowAt.get());
    boolean held = heldItem.get();
    for (int i = 0; i < SLOTS; i++) {
      ItemStack stack = mc.thePlayer == null ? null
          : i == HELD ? (held ? mc.thePlayer.getHeldItem() : null) : mc.thePlayer.inventory.armorInventory[3 - i];
      pieces[i] = stack;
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
    if (changed || lay != lastLayout || held != lastHeld) { lastLayout = lay; lastHeld = held; resize(); }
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

  /** Pieces drawn: the four armour slots, plus the held item when that row is on. */
  private int slots() { return heldItem.get() ? SLOTS : 4; }

  private void resize() {
    boolean vertical = "Vertical".equals(layout.get());
    boolean text = !"Hidden".equals(value.get());
    int n = slots();
    int widest = text ? textWidth("100%") : 0;
    for (int i = 0; i < n; i++) if (labels[i] != null) widest = Math.max(widest, textWidth(labels[i]));
    if (vertical) size(ICON + (text ? 4 + widest : 0), n * ICON + (n - 1) * GAP);
    else size(Math.max(n * ICON + (n - 1) * GAP, n * Math.max(ICON, widest) + (n - 1) * GAP), ICON + (text ? 1 + lineHeight() : 0));
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (mc.thePlayer == null && !editor) return;
    boolean vertical = "Vertical".equals(layout.get());
    int n = slots();
    float cell = vertical ? ICON : (contentWidth() - (n - 1) * GAP) / (float) n;
    for (int i = 0; i < n; i++) {
      ItemStack stack = pieces[i];
      String label = labels[i];
      if (editor && stack == null) label = "Hidden".equals(value.get()) ? null : "100%";
      float x = vertical ? 0 : i * (cell + GAP), y = vertical ? i * (ICON + GAP) : 0;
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
