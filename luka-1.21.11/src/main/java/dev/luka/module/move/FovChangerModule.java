package dev.luka.module.move;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;

/**
 * FOVChanger: how far movement, sprinting, flying, bow drawing and water widen or narrow the view. Either keeps a share
 * of each vanilla change, or swaps each state for an exact angle in degrees. Hooks: AbstractClientPlayerMixin (the
 * player FOV multiplier) and CameraMixin (the underwater narrowing). The spyglass is left to vanilla.
 */
public final class FovChangerModule extends Module {
    /** Id of the speed bonus the game adds to the movement attribute while sprinting. */
    private static final Identifier SPRINT_BONUS = Identifier.withDefaultNamespace("sprinting");
    /** Vanilla's FOV numbers: flying adds a tenth, a full bow draw takes 15 % off, water scales by 60/70. */
    private static final float FLY_GAIN = 0.1f, BOW_CUT = 0.15f, WATER_VANILLA = 0.85714287f;
    private static volatile FovChangerModule instance;

    private final Setting.Toggle exact = add(new Setting.Toggle("Use fixed angles", false,
            "Set an exact angle for each state instead of scaling vanilla's changes"));

    private final Setting.Slider keepSpeed = share("Speed change strength", "Share of vanilla's FOV change from speed and slowness effects that is kept");
    private final Setting.Slider keepSprint = share("Sprint change strength", "Share of the sprinting FOV change that is kept");
    private final Setting.Slider keepBow = share("Bow draw strength", "Share of the bow zoom-in that is kept");
    private final Setting.Slider keepFlight = share("Flight change strength", "Share of the flying FOV change that is kept");
    private final Setting.Slider keepWater = share("Underwater change strength", "Share of the underwater narrowing that is kept");

    private final Setting.Slider angleSpeed = angle("Angle when sped up", 85, "View angle while a speed change is active (fixed angles only)");
    private final Setting.Slider angleSprint = angle("Angle when sprinting", 80, "View angle while sprinting (fixed angles only)");
    private final Setting.Slider angleBow = angle("Angle at full bow draw", 60, "View angle once the bow is fully drawn (fixed angles only)");
    private final Setting.Slider angleFlight = angle("Angle when flying", 77, "View angle while flying (fixed angles only)");
    private final Setting.Slider angleWater = angle("Angle under water", 60, "View angle with the camera under water (fixed angles only)");

    public FovChangerModule() {
        super("FOVChanger", "VISUALS", "Change or remove the FOV changes from speed, sprinting, flying, bows and water", true);
        instance = this;
    }

    private Setting.Slider share(String label, String tip) {
        return add(new Setting.Slider(label, 100, 0, 100, 0.5f, tip));
    }

    private Setting.Slider angle(String label, float value, String tip) {
        return add(new Setting.Slider(label, value, 30, 110, 1, tip));
    }

    public static FovChangerModule active() {
        FovChangerModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    private float ownFov() {
        try {
            return mc.options.fov().get();
        } catch (Throwable t) {
            return 70f;
        }
    }

    /** The multiplier the player FOV method should return, or NaN to leave vanilla's. */
    public float playerMultiplier(AbstractClientPlayer player, boolean firstPerson, float effectScale) {
        if (firstPerson && player.isScoping()) return Float.NaN; // the spyglass stays vanilla
        AttributeInstance speedAttr = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr == null) return Float.NaN;
        float walk = player.getAbilities().getWalkingSpeed();
        double total = speedAttr.getValue();
        double sprintFactor = 1;
        AttributeModifier bonus = speedAttr.getModifier(SPRINT_BONUS);
        if (bonus != null && bonus.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) sprintFactor = 1 + bonus.amount();
        double ratio = walk == 0f ? 1 : total / sprintFactor / walk;
        float draw = bowDraw(player);
        if (exact.on()) return fixedMultiplier(player, ratio, sprintFactor > 1 || player.isSprinting(), draw);
        return Mth.lerp(effectScale, 1f, scaledMultiplier(player, walk, ratio, sprintFactor, draw));
    }

    private float scaledMultiplier(AbstractClientPlayer player, float walk, double ratio, double sprintFactor, float draw) {
        double out = 1;
        if (player.getAbilities().flying) out *= 1 + FLY_GAIN * part(keepFlight);
        double effects = 1 + part(keepSpeed) * (ratio - 1);
        double sprint = 1 + part(keepSprint) * (sprintFactor - 1);
        out *= (effects * sprint + 1) / 2;
        if (walk == 0f || Double.isNaN(out) || Double.isInfinite(out)) out = 1;
        out *= 1 - draw * BOW_CUT * part(keepBow);
        return (float) out;
    }

    private float fixedMultiplier(AbstractClientPlayer player, double ratio, boolean sprinting, float draw) {
        float own = ownFov();
        if (!(own > 0f)) return 1f;
        float target = own;
        if (Math.abs(ratio - 1) > 1.0E-4) target = angleSpeed.get();
        else if (sprinting) target = angleSprint.get();
        else if (player.getAbilities().flying) target = angleFlight.get();
        target += (angleBow.get() - target) * draw;
        float out = target / own;
        return Float.isNaN(out) || Float.isInfinite(out) ? 1f : out;
    }

    /** How far the bow is drawn, eased like vanilla (0 = not drawing, 1 = full). */
    private static float bowDraw(AbstractClientPlayer player) {
        if (!player.isUsingItem() || !player.getUseItem().is(Items.BOW)) return 0f;
        float charge = Math.min(player.getTicksUsingItem() / 20f, 1f);
        return charge * charge;
    }

    /** Replaces vanilla's underwater factor (60/70 at full FOV effects). */
    public static float waterFactor(float vanilla) {
        FovChangerModule m = active();
        if (m == null) return vanilla;
        if (m.exact.on()) {
            float own = m.ownFov();
            return own > 0f ? m.angleWater.get() / own : vanilla;
        }
        return 1f - (1f - WATER_VANILLA) * part(m.keepWater);
    }

    private static float part(Setting.Slider slider) {
        return slider.get() / 100f;
    }
}
