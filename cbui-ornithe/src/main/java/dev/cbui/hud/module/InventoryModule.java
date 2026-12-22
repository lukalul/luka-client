package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

/** "Inventory": the three rows above the hotbar, always in sight. */
public final class InventoryModule extends AbstractHudModule implements dev.cbui.hud.SearchWords {
  private static final int CELL = 18, COLUMNS = 9, ROWS = 3;
  private final Setting.Toggle cells = grouped("Display", add(new Setting.Toggle("Slots", true, "A faint square behind every place")));
  private final Setting.Toggle hideEmpty = grouped("Display", add(new Setting.Toggle("Hide when empty", true, "")));
  private final ItemStack sample = new ItemStack(Items.golden_apple, 12);
  private boolean empty = true;

  public InventoryModule() { super("Inventory", false, Anchor.BOTTOM_RIGHT, -5, -74, CELL * COLUMNS - 2, CELL * ROWS - 2); }

  public String searchWords() { return "items slots storage backpack"; }

  @Override public void tick() {
    empty = true;
    if (mc.thePlayer == null) return;
    for (int i = 9; i < 36 && empty; i++) empty = mc.thePlayer.inventory.mainInventory[i] == null;
  }

  @Override protected boolean nothingToShow() { return empty && hideEmpty.get(); }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (cells.get())
      for (int i = 0; i < COLUMNS * ROWS; i++) {
        int x = i % COLUMNS * CELL, y = i / COLUMNS * CELL;
        Draw.rect(x, y, x + 16, y + 16, 0x24FFFFFF);
      }
    if (mc.thePlayer == null && !editor) return;
    boolean sampled = editor && empty;
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableRescaleNormal();
    RenderHelper.enableGUIStandardItemLighting();
    for (int i = 0; i < COLUMNS * ROWS; i++) {
      ItemStack stack = sampled ? i % 5 == 1 ? sample : null : mc.thePlayer.inventory.mainInventory[i + 9];
      if (stack == null) continue;
      int x = i % COLUMNS * CELL, y = i / COLUMNS * CELL;
      mc.getRenderItem().renderItemAndEffectIntoGUI(stack, x, y);
      mc.getRenderItem().renderItemOverlays(mc.fontRendererObj, stack, x, y);
    }
    RenderHelper.disableStandardItemLighting();
    GlStateManager.disableRescaleNormal();
    GlStateManager.enableBlend();
  }
}
