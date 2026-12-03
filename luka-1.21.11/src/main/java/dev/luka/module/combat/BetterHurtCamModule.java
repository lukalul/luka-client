package dev.luka.module.combat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * Configurable hurt-camera strength and style, with an on/off hotkey. While the module is on, its multiplier takes the place of
 * the vanilla "Damage Tilt" option (GameRenderer.bobHurt), so 1 is vanilla's full tilt whatever that option says.
 */
public final class BetterHurtCamModule extends Module {
    public static final String OLD = "OLD", YAW_BASED = "YAW_BASED";

    private final Setting.Toggle enableHurtCam = add(new Setting.Toggle("Enable HurtCam", true,
            "Turn the damage-camera rotation on or off"));
    private final Setting.Slider multiplier = add(new Setting.Slider("HurtCam multiplier", 1f, -10f, 10f, .1f,
            "0 removes the tilt, negative reverses it (replaces Damage Tilt)"));
    private final Setting.Toggle heartBlink = add(new Setting.Toggle("Health bar blinking", true,
            "Allow the vanilla hearts to blink after damage"));
    private final Setting.Choice type = add(new Setting.Choice("HurtCam type", OLD,
            "OLD always tilts sideways like 1.8; YAW_BASED tilts toward where the hit came from (modern vanilla)", OLD, YAW_BASED));
    private final Setting.Key toggleKey = add(new Setting.Key("Toggle HurtCam", 0,
            "Turns the hurt camera on or off in game, even with the card off"));

    private static BetterHurtCamModule instance;

    public BetterHurtCamModule() {
        super("BetterHurtCam", "VISUALS", "Hurt camera strength and style", true);
        instance = this;
    }

    private static BetterHurtCamModule active() {
        BetterHurtCamModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    @Override
    public boolean onKey(int code) {
        if (code == 0 || code != toggleKey.code()) return false;
        enableHurtCam.set(!enableHurtCam.on());
        try {
            dev.luka.config.Config.save();
        } catch (Throwable t) {
            dev.luka.Luka.report("hurtcam key save", t);
        }
        Combat.actionBar("BetterHurtCam " + (enableHurtCam.on() ? "enabled" : "disabled"));
        return false;
    }

    /** bobHurt HEAD: true cancels the whole hurt camera (death roll included, like 1.8). */
    public static boolean cancel() {
        BetterHurtCamModule m = active();
        return m != null && !m.enableHurtCam.on();
    }

    /** Replaces OptionsRenderState.damageTiltStrength inside bobHurt. */
    public static double strength(double vanilla) {
        BetterHurtCamModule m = active();
        return m == null ? vanilla : m.multiplier.get();
    }

    /** The two yaw turns around the tilt (hurt direction); 0 for the OLD type. */
    public static float yaw(float vanilla) {
        BetterHurtCamModule m = active();
        return m != null && OLD.equals(m.type.get()) ? 0f : vanilla;
    }

    /** Heart blinking after damage. */
    public static boolean blink(boolean vanilla) {
        BetterHurtCamModule m = active();
        return vanilla && (m == null || m.heartBlink.on());
    }
}
