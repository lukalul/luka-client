package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** How many ender pearls, golden apples and arrows are in the inventory (the other half of the HCF kit next to the potion counter). */
public final class ItemCounterModule extends AbstractHudModule {
  private static final float DEFAULT_WARN = 2;
  private final Setting.Toggle pearls = grouped("Count", add(new Setting.Toggle("Ender pearls", true, "Show how many ender pearls you carry")));
  private final Setting.Toggle apples = grouped("Count", add(new Setting.Toggle("Golden apples", true, "Show how many golden apples you carry (enchanted ones included)")));
  private final Setting.Toggle arrows = grouped("Count", add(new Setting.Toggle("Arrows", false, "Show how many arrows you carry")));
  private final Setting.Slider pearlsBelow = Setting.showWhen(grouped("Warning", add(new Setting.Slider("Pearls warn below", DEFAULT_WARN, 0, 16, 1,
      "Turn the pearl count red when you hold fewer than this (0: never)"))), () -> pearls.get());
  private final Setting.Slider applesBelow = Setting.showWhen(grouped("Warning", add(new Setting.Slider("Apples warn below", DEFAULT_WARN, 0, 64, 1,
      "Turn the golden apple count red when you hold fewer than this (0: never)"))), () -> apples.get());
  private final Setting.Slider arrowsBelow = Setting.showWhen(grouped("Warning", add(new Setting.Slider("Arrows warn below", DEFAULT_WARN, 0, 256, 1,
      "Turn the arrow count red when you hold fewer than this (0: never)"))), () -> arrows.get());
  private final Setting.Color warnColor = grouped("Warning", adv(new Setting.Color("Warning color", 0xFFFF5555, "Colour of a count that is low")));
  /**
   * The one shared value of older versions, kept (never listed) so a saved config can be read: the first time the
   * per-item values are used they start from it, unless one was already changed.
   */
  private final Setting.Slider legacyWarnBelow = Setting.showWhen(add(new Setting.Slider("Warn below", DEFAULT_WARN, 0, 16, 1,
      "Older shared warning value, copied into the per-item values once")), () -> false);
  private final Setting.Toggle migrated = Setting.showWhen(add(new Setting.Toggle("Per-item warnings", false,
      "Set once the shared warning value was copied into the per-item values")), () -> false);

  private int pearlCount = -1, appleCount = -1, arrowCount = -1;
  private String pearlText = "", appleText = "", arrowText = "";

  public ItemCounterModule() { super("Item counter", false, Anchor.CENTER_LEFT, 5, 28, 90, 11); }

  /** One-time copy of the old shared Warn below into each per-item value that is still at its default. */
  private void migrate() {
    if (migrated.get()) return;
    migrated.set(true);
    float old = legacyWarnBelow.get();
    if (old == DEFAULT_WARN) return;
    if (pearlsBelow.get() == DEFAULT_WARN) pearlsBelow.set(old);
    if (applesBelow.get() == DEFAULT_WARN) applesBelow.set(old);
    if (arrowsBelow.get() == DEFAULT_WARN) arrowsBelow.set(old);
  }

  /** The menu lists the per-item values: copy the old shared value in first, even while the module is off. */
  @Override public java.util.List<Setting<?>> basicSettings() {
    migrate();
    return super.basicSettings();
  }

  @Override public void tick() {
    migrate();
    int p = 0, a = 0, r = 0;
    if (mc.thePlayer != null) {
      for (ItemStack stack : mc.thePlayer.inventory.mainInventory) {
        if (stack == null) continue;
        Item item = stack.getItem();
        if (item == Items.ender_pearl) p += stack.stackSize;
        else if (item == Items.golden_apple) a += stack.stackSize;
        else if (item == Items.arrow) r += stack.stackSize;
      }
    }
    if (p != pearlCount) { pearlCount = p; pearlText = "Ender pearls: " + p; }
    if (a != appleCount) { appleCount = a; appleText = "Golden apples: " + a; }
    if (r != arrowCount) { arrowCount = r; arrowText = "Arrows: " + r; }
    int lines = 0;
    float widest = 0;
    if (pearls.get()) { lines++; widest = Math.max(widest, textWidth("Ender pearls: 16")); }
    if (apples.get()) { lines++; widest = Math.max(widest, textWidth("Golden apples: 64")); }
    if (arrows.get()) { lines++; widest = Math.max(widest, textWidth("Arrows: 256")); }
    size(Math.max(widest, 20), linesHeight(Math.max(lines, 1)));
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    float y = 0;
    if (pearls.get()) { line(pearlText, pearlCount, pearlsBelow, y, editor); y += lineStep(); }
    if (apples.get()) { line(appleText, appleCount, applesBelow, y, editor); y += lineStep(); }
    if (arrows.get()) line(arrowText, arrowCount, arrowsBelow, y, editor);
  }

  private void line(String text, int count, Setting.Slider warnBelow, float y, boolean editor) {
    text(text, 0, y, !editor && count < warnBelow.get() ? warnColor.get() : textColor.get());
  }
}
