package dev.luka.module.chat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * Changes what one turn of the mouse wheel does to the hotbar selection while playing. With every option off the game's
 * own wheel step runs untouched ({@code MouseHandlerMixin} redirects vanilla's call only to ask this module).
 */
public final class ScrollTweaksModule extends Module {
    static volatile ScrollTweaksModule instance;

    public final Setting.Toggle locked = add(new Setting.Toggle("Wheel does not change slot", false,
            "Turning the wheel leaves the selected hotbar slot alone"));
    public final Setting.Toggle flipped = add(new Setting.Toggle("Flip wheel direction", false,
            "Wheel up goes right along the hotbar, wheel down goes left"));
    public final Setting.Toggle clamped = add(new Setting.Toggle("Stop at the ends", false,
            "Stay on the first or last slot instead of wrapping to the other side"));

    public ScrollTweaksModule() {
        super("Scroll Tweaks", "UTILITY", "Hotbar mouse wheel: lock, flip or stop at the ends", true);
        instance = this;
    }

    /** The slot after a wheel event, or -1 to let vanilla decide. */
    public static int slotAfter(double delta, int slot, int slots) {
        ScrollTweaksModule m = instance;
        if (m == null || !m.enabled()) return -1;
        boolean lock = m.locked.on(), flip = m.flipped.on(), clamp = m.clamped.on();
        if (!lock && !flip && !clamp) return -1;
        if (lock || delta == 0) return slot;
        int step = delta > 0 ? -1 : 1;
        if (flip) step = -step;
        int target = slot + step;
        if (clamp) return Math.max(0, Math.min(slots - 1, target));
        return ((target % slots) + slots) % slots;
    }
}
