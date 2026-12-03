package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

/**
 * HCF-style potion counter: how many healing potions (drinkable, splash and lingering, any strength) you carry, optionally
 * with speed and fire resistance potions too. Counted on the tick; the count turns red below the warning level.
 */
public final class PotionCounterModule extends HudModule {
    private final Setting.Slider warnBelow = add(new Setting.Slider("Warn below", 8, 0, 36, 1, "Turn the health potion count red when you hold fewer than this"));
    private final Setting.Color warnColor = add(new Setting.Color("Warning colour", 0xFFFF5555, ""));
    private final Setting.Toggle numbersOnly = add(new Setting.Toggle("Numbers only", false, "Show just the count (12) instead of \"Health potions: 12\""));
    private final Setting.Toggle showSpeed = add(new Setting.Toggle("Count speed potions", false, ""));
    private final Setting.Toggle showFireRes = add(new Setting.Toggle("Count fire resistance potions", false, ""));

    private int health, speed, fireRes;

    public PotionCounterModule() {
        super("Potion counter", "Healing potions you carry", false, 0.995f, 0.375f);
        // right edge, top: extra lines (speed, fire resistance) grow downward, away from Item counter just above
        anchor(1f, 0f);
    }

    @Override
    public void tick() {
        if (!enabled()) return;
        int[] n = new int[3];
        InvScan.each(stack -> {
            net.minecraft.world.item.Item item = stack.getItem();
            if (item != Items.POTION && item != Items.SPLASH_POTION && item != Items.LINGERING_POTION) return;
            PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
            if (contents == null) return;
            for (MobEffectInstance e : contents.getAllEffects()) {
                if (e.is(MobEffects.INSTANT_HEALTH)) n[0] += stack.getCount();
                else if (e.is(MobEffects.SPEED)) n[1] += stack.getCount();
                else if (e.is(MobEffects.FIRE_RESISTANCE)) n[2] += stack.getCount();
            }
        });
        health = n[0];
        speed = n[1];
        fireRes = n[2];
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        boolean numbers = numbersOnly.on();
        String h = numbers ? Integer.toString(health) : "Health potions: " + health;
        text(g, h, 0, 0, !editor && health < warnBelow.get() ? warnColor.get() : color());
        int w = Math.max(textWidth(h), textWidth(numbers ? "36" : "Health potions: 36")), y = 10;
        if (showSpeed.on()) {
            String s = numbers ? Integer.toString(speed) : "Speed potions: " + speed;
            text(g, s, 0, y, color());
            w = Math.max(w, textWidth(s));
            y += 10;
        }
        if (showFireRes.on()) {
            String s = numbers ? Integer.toString(fireRes) : "Fire res potions: " + fireRes;
            text(g, s, 0, y, color());
            w = Math.max(w, textWidth(s));
            y += 10;
        }
        size(w, y - 1);
    }
}
