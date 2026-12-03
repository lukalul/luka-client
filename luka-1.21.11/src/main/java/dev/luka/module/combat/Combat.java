package dev.luka.module.combat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Small helpers shared by the combat mods. */
final class Combat {
    private Combat() { }

    /** A line in the action bar (above the hotbar). */
    static void actionBar(String text) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) mc.gui.setOverlayMessage(Component.literal(text), false);
        } catch (Throwable t) {
            dev.luka.Luka.report("combat action bar", t);
        }
    }

    /** True when a Setting.Key code (keyboard scancode, or mouse button as a negative number) is the game's attack key. */
    static boolean isAttackKey(int code) {
        Minecraft mc = Minecraft.getInstance();
        if (code == 0 || mc.options == null) return false;
        try {
            if (code < 0) {
                return mc.options.keyAttack.matchesMouse(new net.minecraft.client.input.MouseButtonEvent(0, 0,
                        new net.minecraft.client.input.MouseButtonInfo(-code, 0)));
            }
            return mc.options.keyAttack.matches(new net.minecraft.client.input.KeyEvent(code, 0, 0));
        } catch (Throwable t) {
            return false;
        }
    }

    /** The colour, or the rainbow at the colour's own opacity. */
    static int chroma(int argb, boolean on, float speed) {
        if (!on) return argb;
        double hue = (System.currentTimeMillis() * speed / 4000.0) % 1.0;
        return (argb & 0xFF000000) | (net.minecraft.util.Mth.hsvToRgb((float) hue, 0.8f, 1f) & 0xFFFFFF);
    }
}
