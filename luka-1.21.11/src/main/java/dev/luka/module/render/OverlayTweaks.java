package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.material.FogType;

/**
 * Knobs for the pictures the game lays over the first-person view: the hand with F1, the arm while invisible, the elder
 * guardian flash, the water ripple, clear water and lava, the flames (on screen and on burning entities), the block texture when stuck in a wall, the portal
 * swirl and the pumpkin mask. Every default leaves vanilla's picture untouched. The hooks are in dev.luka.mixin.render.
 */
public final class OverlayTweaks extends Module {
    private static OverlayTweaks instance;

    private final Setting.Toggle handWithoutHud = add(new Setting.Toggle(
            "Draw arm when F1 hides HUD", false, "Your hand and held item stay visible while the HUD is hidden."));
    private final Setting.Slider invisibleArm = add(new Setting.Slider(
            "Invisible arm visibility", 0, 0, 100, 1, "How much of your bare arm shows while invisible; 0 is vanilla"));
    private final Setting.Slider curseStrength = add(new Setting.Slider(
            "Curse flash strength", 100, 0, 100, 1, "How strongly the elder guardian's face shows. 0 hides it."));
    private final Setting.Slider curseSize = add(new Setting.Slider(
            "Curse flash size", 1, 0.1f, 2, 0.1f, "Size of the elder guardian's face compared to vanilla."));
    private final Setting.Toggle clearWaterTexture = add(new Setting.Toggle(
            "Clear underwater view", false, "Drops the rippling texture over the screen underwater."));
    private final Setting.Toggle clearWater = add(new Setting.Toggle(
            "Clear water", false, "No blue fog or short view in water; the water itself still shows"));
    private final Setting.Toggle clearLava = add(new Setting.Toggle(
            "Clear lava", false, "No red fog or short view in lava; the lava itself still shows"));
    private final Setting.Toggle fireproofNoFlames = add(new Setting.Toggle(
            "No flames when fireproof", false, "Skips the flames on screen in creative mode or with fire resistance."));
    private final Setting.Slider flameStrength = add(new Setting.Slider(
            "Flame strength", 100, 0, 100, 1, "How visible the on-screen flames are. 0 never draws them."));
    private final Setting.Slider flameDrop = add(new Setting.Slider(
            "Lower the flames", 0, 0, 50, 1, "Pushes the on-screen flames further down."));
    private final Setting.Toggle entityFire = add(new Setting.Toggle(
            "Fire on other entities", true, "Flames on burning players and mobs (you too in third person)"));
    private final Setting.Slider blockBrightness = add(new Setting.Slider(
            "Block view brightness", 10, 0, 100, 1, "How light the block texture is when your head is stuck in a block."));
    private final Setting.Slider portalStrength = add(new Setting.Slider(
            "Swirl strength", 100, 0, 100, 1, "How strong the purple portal overlay gets. 0 hides it."));
    private final Setting.Slider pumpkinStrength = add(new Setting.Slider(
            "Pumpkin mask strength", 100, 0, 100, 1, "How visible the pumpkin view is. 0 hides it."));

    public OverlayTweaks() {
        super("Overlay Tweaks", "VISUALS",
                "Hand with F1, invisible arm, guardian curse, clear water and lava, flames, in-block view, portal and pumpkin overlays", true);
        instance = this;
    }

    /** The module while it is switched on, otherwise null. */
    public static OverlayTweaks active() {
        OverlayTweaks m = instance;
        return m != null && m.enabled() ? m : null;
    }

    private static float fraction(Setting.Slider slider) {
        return Math.max(0f, Math.min(1f, slider.get() / 100f));
    }

    /** An ARGB colour with its alpha multiplied by {@code factor} (0..1). */
    public static int scaleAlpha(int argb, float factor) {
        if (factor >= 1f) return argb;
        int a = Math.round((argb >>> 24) * Math.max(0f, factor));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    // ---- hand and arm ----

    /** What the hand pass should see as "HUD hidden". */
    public static boolean handSeesHiddenHud(boolean hidden) {
        OverlayTweaks m = active();
        return hidden && (m == null || !m.handWithoutHud.on());
    }

    /** What the bare-arm pass should see as "player is invisible". Above 0 % the arm is drawn, faded by {@link #armTint}. */
    public static boolean armSeesInvisible(boolean invisible) {
        OverlayTweaks m = active();
        return invisible && (m == null || m.invisibleArm.get() <= 0f);
    }

    /** Tint for your own first-person arm (-1 = vanilla white, opaque). */
    public static int armTint() {
        OverlayTweaks m = active();
        if (m == null) return -1;
        LocalPlayer p = m.mc.player;
        if (p == null || !p.isInvisible()) return -1;
        return scaleAlpha(-1, fraction(m.invisibleArm));
    }

    // ---- guardian curse ----

    public static boolean skipCurse() {
        OverlayTweaks m = active();
        return m != null && m.curseStrength.get() <= 0f;
    }

    public static float curseAlpha(float vanilla) {
        OverlayTweaks m = active();
        return m == null ? vanilla : vanilla * fraction(m.curseStrength);
    }

    /** The face is drawn at a fixed distance in front of the camera; dividing that distance makes it look bigger. */
    public static float curseDistance(float vanilla) {
        OverlayTweaks m = active();
        if (m == null) return vanilla;
        float size = Math.max(0.1f, m.curseSize.get());
        return Math.abs(size - 1f) < 1e-3f ? vanilla : vanilla / size;
    }

    // ---- water and lava ----

    public static boolean skipWaterTexture() {
        OverlayTweaks m = active();
        return m != null && (m.clearWaterTexture.on() || m.clearWater.on());
    }

    /**
     * The fluid the fog (and the sky check) should think the camera is in: {@code air} when Clear water or Clear lava covers
     * the fluid, so the game fogs as in the open. The liquid blocks are drawn as always.
     */
    public static FogType fogType(FogType vanilla, FogType air) {
        if (vanilla != FogType.WATER && vanilla != FogType.LAVA) return vanilla;
        OverlayTweaks m = active();
        if (m == null) return vanilla;
        if (vanilla == FogType.WATER ? m.clearWater.on() : m.clearLava.on()) return air;
        return vanilla;
    }

    // ---- fire ----

    public static boolean skipFlames() {
        OverlayTweaks m = active();
        if (m == null) return false;
        if (m.flameStrength.get() <= 0f) return true;
        if (!m.fireproofNoFlames.on()) return false;
        LocalPlayer p = m.mc.player;
        return p != null && (p.isCreative() || p.hasEffect(MobEffects.FIRE_RESISTANCE));
    }

    public static int flameColor(int vanilla) {
        OverlayTweaks m = active();
        return m == null ? vanilla : scaleAlpha(vanilla, fraction(m.flameStrength));
    }

    /** The flame quad is one unit tall; the slider moves it down by that share of its height (up to a half). */
    public static float flameY(float vanilla) {
        OverlayTweaks m = active();
        if (m == null) return vanilla;
        float drop = Math.max(0f, Math.min(0.5f, m.flameDrop.get() / 100f));
        return vanilla - drop;
    }

    /** "Fire on other entities" off: burning entities in the world are drawn without their flames. */
    public static boolean hideEntityFire() {
        OverlayTweaks m = active();
        return m != null && !m.entityFire.on();
    }

    // ---- inside a block ----

    /** Colour of the in-block texture; vanilla's own value while the slider is at its default (10 %). */
    public static int blockShade(int vanilla) {
        OverlayTweaks m = active();
        if (m == null) return vanilla;
        float wanted = fraction(m.blockBrightness);
        if (Math.abs(wanted - 0.1f) < 1e-4f) return vanilla;
        int g = Math.round(wanted * 255f);
        return (vanilla & 0xFF000000) | (g << 16) | (g << 8) | g;
    }

    // ---- portal and pumpkin ----

    public static boolean skipPortal() {
        OverlayTweaks m = active();
        return m != null && m.portalStrength.get() <= 0f;
    }

    public static int portalColor(int vanilla) {
        OverlayTweaks m = active();
        return m == null ? vanilla : scaleAlpha(vanilla, fraction(m.portalStrength));
    }

    public static boolean skipPumpkin() {
        OverlayTweaks m = active();
        return m != null && m.pumpkinStrength.get() <= 0f;
    }

    public static int pumpkinColor(int vanilla) {
        OverlayTweaks m = active();
        return m == null ? vanilla : scaleAlpha(vanilla, fraction(m.pumpkinStrength));
    }
}
