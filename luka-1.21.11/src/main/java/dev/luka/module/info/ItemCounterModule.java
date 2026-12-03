package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** How many ender pearls, golden apples and arrows you carry (the other half of the HCF kit next to the potion counter). */
public final class ItemCounterModule extends HudModule {
    private final Setting.Toggle pearls = add(new Setting.Toggle("Ender pearls", true, ""));
    private final Setting.Toggle apples = add(new Setting.Toggle("Golden apples", true, "Show how many golden apples you carry (enchanted ones included)"));
    private final Setting.Toggle arrows = add(new Setting.Toggle("Arrows", false, "Show how many arrows you carry (spectral and tipped included)"));
    private final Setting.Slider warnBelow = add(new Setting.Slider("Warn below", 2, 0, 16, 1, "Turn a count red when you hold fewer than this"));
    private final Setting.Color warnColor = add(new Setting.Color("Warning colour", 0xFFFF5555, ""));

    private int pearlCount, appleCount, arrowCount;

    public ItemCounterModule() { super("Item counter", "Pearls, golden apples and arrows you carry", false, 0.86f, 0.285f); }

    @Override
    public void tick() {
        if (!enabled()) return;
        int[] n = new int[3];
        InvScan.each(stack -> {
            Item item = stack.getItem();
            if (item == Items.ENDER_PEARL) n[0] += stack.getCount();
            else if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE) n[1] += stack.getCount();
            else if (item == Items.ARROW || item == Items.SPECTRAL_ARROW || item == Items.TIPPED_ARROW) n[2] += stack.getCount();
        });
        pearlCount = n[0];
        appleCount = n[1];
        arrowCount = n[2];
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        int y = 0, w = 20;
        if (pearls.on()) { w = Math.max(w, line(g, "Ender pearls: ", pearlCount, "Ender pearls: 16", y, editor)); y += 10; }
        if (apples.on()) { w = Math.max(w, line(g, "Golden apples: ", appleCount, "Golden apples: 64", y, editor)); y += 10; }
        if (arrows.on()) { w = Math.max(w, line(g, "Arrows: ", arrowCount, "Arrows: 256", y, editor)); y += 10; }
        size(w, Math.max(9, y - 1));
    }

    private int line(GuiGraphics g, String name, int count, String widest, int y, boolean editor) {
        String s = name + count;
        text(g, s, 0, y, !editor && count < warnBelow.get() ? warnColor.get() : color());
        return Math.max(textWidth(s), textWidth(widest));
    }
}
