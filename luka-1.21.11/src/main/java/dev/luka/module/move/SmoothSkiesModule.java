package dev.luka.module.move;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Smooth Skies: how the sky is drawn near and under the horizon: where the dark lower disc starts, whether it is drawn at
 * all, the dawn/dusk glow, and no sky at all below the world. Hooks in SkyRendererMixin.
 */
public final class SmoothSkiesModule extends Module {
    /** Eye height under the bottom of the world below which the whole sky is skipped when "No sky below the world" is on. */
    private static final double VOID_EYE_DEPTH = 1.5;
    private static volatile SmoothSkiesModule instance;

    private final Setting.Toggle horizonAtBottom = add(new Setting.Toggle("Darken only below the world", true,
            "The lower sky turns dark only below the world, not in every cave"));
    private final Setting.Toggle hideLowerDisc = add(new Setting.Toggle("Hide the dark lower sky", true,
            "Do not draw the dark disc of the sky under the horizon"));
    private final Setting.Toggle hideGlow = add(new Setting.Toggle("Hide sunrise and sunset glow", false,
            "No orange glow on the horizon at dawn and dusk"));
    private final Setting.Toggle noVoidSky = add(new Setting.Toggle("No sky below the world", false,
            "Stop drawing the sky once you fall out of the bottom of the world"));

    public SmoothSkiesModule() {
        super("Smooth Skies", "VISUALS", "A cleaner horizon: no dark lower sky in caves, optional glow and void sky removal", true);
        instance = this;
    }

    public static SmoothSkiesModule active() {
        SmoothSkiesModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** The horizon height the dark-disc check should use instead of the level's own. */
    public static double horizon(ClientLevel level, double vanilla) {
        SmoothSkiesModule m = active();
        if (m == null || !m.horizonAtBottom.on() || level == null) return vanilla;
        return level.getMinY();
    }

    public static boolean hidesLowerSky() {
        SmoothSkiesModule m = active();
        return m != null && m.hideLowerDisc.on();
    }

    public static boolean hidesGlow() {
        SmoothSkiesModule m = active();
        return m != null && m.hideGlow.on();
    }

    /** True when the whole sky should be skipped this frame because the camera is below the world. */
    public static boolean skipsWholeSky() {
        SmoothSkiesModule m = active();
        if (m == null || !m.noVoidSky.on() || m.mc.level == null) return false;
        Entity view = m.mc.getCameraEntity();
        if (view == null) return false;
        Vec3 eyes = view.getEyePosition(1f);
        return eyes != null && eyes.y < m.mc.level.getMinY() - VOID_EYE_DEPTH;
    }
}
