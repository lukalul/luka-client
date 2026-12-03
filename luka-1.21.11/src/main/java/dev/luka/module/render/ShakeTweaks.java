package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Separate switches for the movements vanilla adds to the view and the first-person hand: the walking bob, the tilt when
 * hurt and the lag of the held item behind quick turns. Every switch only removes an effect. 26.3's own options (View
 * Bobbing, Damage Tilt) work on view and hand together and still apply; these switches pick one of the two.
 */
public final class ShakeTweaks extends Module {
    private static ShakeTweaks instance;

    private final Setting.Toggle viewBobOff = add(new Setting.Toggle("Camera walking bob off", false, "Keep the view steady while you walk"));
    private final Setting.Toggle handBobOff = add(new Setting.Toggle("Hand walking bob off", false, "Keep the held item steady while you walk"));
    private final Setting.Toggle mapHandStill = add(new Setting.Toggle("Hand still while holding a map", false, "No hand bob while a map is in your hand"));
    private final Setting.Toggle verticalBobOnly = add(new Setting.Toggle("Up-and-down bob only", false, "Remove the side-to-side sway of the bob, for view and hand"));
    private final Setting.Toggle viewHurtOff = add(new Setting.Toggle("Camera hurt tilt off", false, "The view does not tilt when you take damage"));
    private final Setting.Toggle handHurtOff = add(new Setting.Toggle("Hand hurt tilt off", false, "The held item does not jolt when you take damage"));
    private final Setting.Toggle rigidHand = add(new Setting.Toggle("Hand follows the view rigidly", false, "The held item no longer trails behind quick mouse turns"));

    public ShakeTweaks() {
        super("Shake Tweaks", "UTILITY", "Separate switches for the walking bob, hurt tilt and hand lag of view and hand", true);
        instance = this;
    }

    public static ShakeTweaks active() {
        ShakeTweaks m = instance;
        return m != null && m.enabled() ? m : null;
    }

    public static boolean keepsViewBob() {
        ShakeTweaks m = active();
        return m == null || !m.viewBobOff.on();
    }

    public static boolean keepsHandBob() {
        ShakeTweaks m = active();
        if (m == null) return true;
        if (m.handBobOff.on()) return false;
        return !(m.mapHandStill.on() && m.holdsMap());
    }

    public static boolean verticalOnly() {
        ShakeTweaks m = active();
        return m != null && m.verticalBobOnly.on();
    }

    public static boolean keepsViewHurt() {
        ShakeTweaks m = active();
        return m == null || !m.viewHurtOff.on();
    }

    public static boolean keepsHandHurt() {
        ShakeTweaks m = active();
        return m == null || !m.handHurtOff.on();
    }

    public static boolean keepsHandLag() {
        ShakeTweaks m = active();
        return m == null || !m.rigidHand.on();
    }

    private boolean holdsMap() {
        LocalPlayer p = mc.player;
        if (p == null) return false;
        return isMap(p.getMainHandItem()) || isMap(p.getOffhandItem());
    }

    private static boolean isMap(ItemStack s) {
        return s != null && !s.isEmpty() && s.getItem() == Items.FILLED_MAP;
    }
}
