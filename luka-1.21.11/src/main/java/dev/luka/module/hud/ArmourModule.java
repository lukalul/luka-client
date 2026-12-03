package dev.luka.module.hud;

import dev.luka.mixin.info.CooldownInstanceAccessor;
import dev.luka.mixin.info.ItemCooldownsAccessor;
import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Your armour pieces, held item and shield with how much durability is left. The shield row can also show the shield's
 * state: the time left while an axe has disabled it (a draining bar and seconds) and a marker while you block. Items are
 * drawn by the game's own item renderer, so a shield shows its banner pattern and colours.
 */
public final class ArmourModule extends HudModule {
    private final Setting.Choice show = add(new Setting.Choice("Durability", "Percent", "How durability is shown", "Percent", "Left", "Off"));
    private final Setting.Toggle helmet = add(Setting.grouped("Pieces", new Setting.Toggle("Helmet", true, "Show the helmet")));
    private final Setting.Toggle chestplate = add(Setting.grouped("Pieces", new Setting.Toggle("Chestplate", true, "Show the chestplate")));
    private final Setting.Toggle leggings = add(Setting.grouped("Pieces", new Setting.Toggle("Leggings", true, "Show the leggings")));
    private final Setting.Toggle boots = add(Setting.grouped("Pieces", new Setting.Toggle("Boots", true, "Show the boots")));
    private final Setting.Toggle held = add(Setting.grouped("Pieces", new Setting.Toggle("Show held item", true, "The item in your main hand too")));
    private final Setting.Toggle shield = add(Setting.grouped("Pieces", new Setting.Toggle("Shield", false,
            "Your shield (off hand, or main hand) with its durability")));
    private final Setting.Toggle shieldStatus = add(Setting.grouped("Shield", new Setting.Toggle("Shield status", false,
            "Time left while an axe disabled it; a marker while you block")));
    private final Setting.Color disabledColour = add(Setting.grouped("Shield", new Setting.Color("Disabled colour", 0xFFFF5555,
            "Bar and seconds while the shield is disabled")));
    private final Setting.Color blockingColour = add(Setting.grouped("Shield", new Setting.Color("Blocking colour", 0xFF55FFFF,
            "Marker and text while you block")));
    private final Setting.Choice layout = add(new Setting.Choice("Layout", "Vertical", "Stack the pieces in a column or lay them in a row", "Vertical", "Horizontal"));
    private final Setting.Color lowColor = add(new Setting.Color("Low durability colour", 0xFFFF5555, "Text colour when a piece has less than a quarter of its durability left"));

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
    /** Rows: the five slots, then the shield. */
    private static final int HELD = 4, SHIELD = 5, ROWS = 6;
    /** The editor's diamond set when you wear none of the shown pieces (same order as the rows); made on first use. */
    private ItemStack[] samples;

    /** Rig: true makes each drawn shield row write its state to {@link #rigShield}. */
    public static boolean rig;
    public static volatile String rigShield = "";

    public ArmourModule() { super("Armour status", "Armour durability", true, 0.005f, 0.52f); }

    /** The piece switches: a switched-off piece is left out (no gap). */
    private boolean on(int row) {
        return switch (row) {
            case 0 -> helmet.on();
            case 1 -> chestplate.on();
            case 2 -> leggings.on();
            case 3 -> boots.on();
            case HELD -> held.on();
            case SHIELD -> shield.on();
            default -> false;
        };
    }

    private static boolean isShield(ItemStack stack) {
        return !stack.isEmpty() && stack.has(DataComponents.BLOCKS_ATTACKS);
    }

    /** The shield: the off hand's, else the main hand's. */
    private ItemStack shieldStack() {
        ItemStack off = mc.player.getOffhandItem();
        if (isShield(off)) return off;
        ItemStack main = mc.player.getMainHandItem();
        return isShield(main) ? main : ItemStack.EMPTY;
    }

    /** What a row shows now (empty = left out). A main-hand shield shows in the shield row only. */
    private ItemStack stack(int row) {
        if (mc.player == null) return ItemStack.EMPTY;
        if (row == SHIELD) return shieldStack();
        ItemStack s = mc.player.getItemBySlot(SLOTS[row]);
        if (row == HELD && shield.on() && !s.isEmpty() && s == shieldStack()) return ItemStack.EMPTY;
        return s;
    }

    @Override
    protected boolean visible(boolean editor) {
        if (editor) return true;
        if (mc.player == null) return false;
        for (int i = 0; i < ROWS; i++) if (on(i) && !stack(i).isEmpty()) return true;
        return false;
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        boolean row = "Horizontal".equals(layout.get());
        // the editor shows a sample set when you wear none of the shown pieces
        boolean sample = editor;
        if (editor && mc.player != null)
            for (int i = 0; i < ROWS; i++) if (on(i) && !stack(i).isEmpty()) { sample = false; break; }
        // a row: each piece in a cell as wide as its icon or its label, label under the icon
        int x = 0, y = 0, w = 16, h = 16, shown = 0;
        for (int i = 0; i < ROWS; i++) {
            if (!on(i)) continue;
            ItemStack stack = sample ? sample(i) : stack(i);
            if (stack.isEmpty()) continue;
            shown++;
            String label = label(stack);
            int c = !sample && low(stack) ? lowColor.get() : color();
            // shield status: seconds left while disabled (with a draining bar), a marker while blocking
            float left = 0f, part = 0f;
            boolean blocking = false;
            if (i == SHIELD && !sample && shieldStatus.on() && mc.player != null) {
                ItemCooldowns cd = mc.player.getCooldowns();
                if (cd.isOnCooldown(stack)) {
                    float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
                    part = cd.getCooldownPercent(stack, partial);
                    left = secondsLeft(cd, stack, partial, part);
                    int tenths = Math.max(1, (int) Math.ceil(left * 10f));
                    String secs = tenths / 10 + "." + tenths % 10 + "s";
                    label = label.isEmpty() ? secs : label + " " + secs;
                    c = disabledColour.get();
                } else if (mc.player.isBlocking() && mc.player.getUseItem() == stack) {
                    blocking = true;
                    c = blockingColour.get();
                }
                if (rig) rigShield = "item=" + stack.getItem() + " label=" + label + " left=" + left + " part=" + part + " blocking=" + blocking
                        + " banner=" + stack.has(DataComponents.BANNER_PATTERNS) + " base=" + stack.get(DataComponents.BASE_COLOR);
            }
            int ix, iy;
            if (row) {
                int cell = Math.max(16, label.isEmpty() ? 0 : textWidth(label));
                ix = x + (cell - 16) / 2;
                iy = 0;
                g.renderItem(stack, ix, iy);
                if (!label.isEmpty()) {
                    text(g, label, x + (cell - textWidth(label)) / 2, 17, c);
                    h = 26;
                }
                x += cell + 3;
            } else {
                ix = 0;
                iy = y;
                g.renderItem(stack, 0, y);
                if (!label.isEmpty()) {
                    text(g, label, 18, y + 4, c);
                    w = Math.max(w, 18 + textWidth(label));
                }
                y += 16;
            }
            if (part > 0f) {
                // draining bar along the icon's bottom, like the game's durability bar
                g.fill(ix + 1, iy + 13, ix + 15, iy + 15, 0xFF000000);
                g.fill(ix + 1, iy + 13, ix + 1 + Math.max(1, Math.round(14 * part)), iy + 14, disabledColour.get() | 0xFF000000);
            } else if (blocking) {
                // a small square in the icon's top-right corner
                g.fill(ix + 11, iy, ix + 16, iy + 5, 0xFF000000);
                g.fill(ix + 12, iy + 1, ix + 15, iy + 4, blockingColour.get() | 0xFF000000);
            }
        }
        if (shown == 0 && editor) {
            text(g, "Armour", 0, 0, color());
            size(textWidth("Armour"), 9);
            return;
        }
        if (row) size(Math.max(16, x - 3), h);
        else size(w, Math.max(9, y));
    }

    /** Exact seconds left on the item's cooldown; from the fraction and a 5 s axe hit if the record cannot be read. */
    private static float secondsLeft(ItemCooldowns cd, ItemStack stack, float partial, float part) {
        try {
            Object entry = ((ItemCooldownsAccessor) cd).luka$cooldowns().get(cd.getCooldownGroup(stack));
            if (entry instanceof CooldownInstanceAccessor a)
                return Math.max(0f, a.luka$endTime() - (((ItemCooldownsAccessor) cd).luka$tickCount() + partial)) / 20f;
        } catch (Throwable ignored) {
            // fall through
        }
        return part * 5f;
    }

    private ItemStack sample(int i) {
        if (samples == null)
            samples = new ItemStack[] {new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.DIAMOND_LEGGINGS),
                new ItemStack(Items.DIAMOND_BOOTS), new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.SHIELD)};
        return samples[i];
    }

    /** As in 1.8.9: under a quarter of the durability left. */
    private static boolean low(ItemStack stack) {
        return stack.isDamageableItem() && (stack.getMaxDamage() - stack.getDamageValue()) * 4 < stack.getMaxDamage();
    }

    private String label(ItemStack stack) {
        if (!stack.isDamageableItem() || "Off".equals(show.get())) return stack.getCount() > 1 ? String.valueOf(stack.getCount()) : "";
        int left = stack.getMaxDamage() - stack.getDamageValue();
        return "Left".equals(show.get()) ? String.valueOf(left) : Math.round(100f * left / stack.getMaxDamage()) + "%";
    }
}
