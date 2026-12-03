package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Warnings you do not want to miss in a fight: low health, armour about to break and a helpful potion running out. Each
 * shows as a coloured line (the box is hidden while there is nothing to warn about) and a new warning plays one short note.
 */
public final class AlertsModule extends HudModule {
    private static final String[] PIECES = {"Helmet", "Chestplate", "Leggings", "Boots"};
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int MAX_LINES = 8;

    private final Setting.Toggle health = add(new Setting.Toggle("Low health", true, ""));
    private final Setting.Slider healthAt = add(new Setting.Slider("Low health at", 4, 1, 10, 0.5f, "Warn at this many hearts or fewer"));
    private final Setting.Toggle armour = add(new Setting.Toggle("Armour breaking", true, "Warn when a worn armour piece is nearly broken"));
    private final Setting.Slider armourAt = add(new Setting.Slider("Armour warning at", 12, 3, 40, 1, "Warn at this percent of durability left or less"));
    private final Setting.Toggle potions = add(new Setting.Toggle("Potion ending", true, "Warn when a helpful potion effect is about to run out"));
    private final Setting.Slider potionSecs = add(new Setting.Slider("Potion warning at", 8, 2, 30, 1, "Warn when this many seconds are left or fewer"));
    private final Setting.Toggle sound = add(new Setting.Toggle("Warning sound", true, "A short note when a new warning starts"));
    private final Setting.Color healthColor = add(new Setting.Color("Health colour", 0xFFFF5555, ""));
    private final Setting.Color armourColor = add(new Setting.Color("Armour colour", 0xFFFFAA33, ""));
    private final Setting.Color potionColor = add(new Setting.Color("Potion colour", 0xFF55D5FF, ""));

    private final String[] lines = new String[MAX_LINES];
    private final int[] colors = new int[MAX_LINES];
    private int count, ticks;
    private boolean wasLow;
    private final boolean[] armourWasLow = new boolean[4];
    /** Effects already warned about in their current run. */
    private Set<Holder<MobEffect>> potionWarned = new HashSet<>();

    public AlertsModule() {
        super("Alerts", "Warns about low health, breaking armour and ending potions", false, 0.70f, 0.005f);
        background.setDefault(false);
    }

    @Override
    public void tick() {
        if (!enabled() || mc.player == null || mc.player.isDeadOrDying()) {
            count = 0;
            return;
        }
        // a few times a second is plenty for warnings
        if (ticks++ % 4 != 0) return;
        int n = 0;
        boolean newWarning = false;
        float hp = mc.player.getHealth();
        boolean low = health.on() && hp > 0 && hp <= healthAt.get() * 2f;
        if (low) {
            lines[n] = "LOW HEALTH  " + (Math.round(hp * 5f) / 10f);
            colors[n++] = healthColor.get();
            if (!wasLow) newWarning = true;
        }
        wasLow = low;
        for (int i = 0; i < 4; i++) {
            ItemStack stack = mc.player.getItemBySlot(SLOTS[i]);
            boolean breaking = false;
            if (armour.on() && !stack.isEmpty() && stack.isDamageableItem() && stack.getMaxDamage() > 0) {
                int left = stack.getMaxDamage() - stack.getDamageValue();
                int pct = left * 100 / stack.getMaxDamage();
                if (pct <= armourAt.get()) {
                    breaking = true;
                    if (n < MAX_LINES) {
                        lines[n] = PIECES[i] + " breaking  " + pct + "%";
                        colors[n++] = armourColor.get();
                    }
                    if (!armourWasLow[i]) newWarning = true;
                }
            }
            armourWasLow[i] = breaking;
        }
        Set<Holder<MobEffect>> seen = new HashSet<>();
        if (potions.on()) {
            for (MobEffectInstance e : mc.player.getActiveEffects()) {
                if (e.isInfiniteDuration() || e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) continue;
                int ticksLeft = e.getDuration();
                if (ticksLeft > 20 * 3600 || ticksLeft > potionSecs.get() * 20f) continue;
                seen.add(e.getEffect());
                if (n < MAX_LINES) {
                    lines[n] = e.getEffect().value().getDisplayName().getString() + " ends in " + (ticksLeft / 20 + 1) + "s";
                    colors[n++] = potionColor.get();
                }
                if (!potionWarned.contains(e.getEffect())) newWarning = true;
            }
        }
        potionWarned = seen;
        count = n;
        if (newWarning && sound.on()) {
            try {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.7f));
            } catch (Throwable t) {
                dev.luka.Luka.report("alerts sound", t);
            }
        }
    }

    @Override
    protected boolean visible(boolean editor) { return editor || count > 0; }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        String[] show;
        int[] col;
        int n;
        if (count == 0 && editor) {
            show = new String[]{"LOW HEALTH  3.5", "Boots breaking  9%", "Speed ends in 6s"};
            col = new int[]{healthColor.get(), armourColor.get(), potionColor.get()};
            n = 3;
        } else {
            show = lines;
            col = colors;
            n = count;
        }
        int w = 40;
        for (int i = 0; i < n; i++) w = Math.max(w, textWidth(show[i]));
        size(w, Math.max(9, n * 10 - 1));
        for (int i = 0; i < n; i++) text(g, show[i], (w - textWidth(show[i])) / 2, i * 10, col[i]);
    }
}
