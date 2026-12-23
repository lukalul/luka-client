package dev.cbui.feature.betterhurtcam;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.feature.steadycam.SteadyCamModule;
import dev.cbui.hud.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.EntityLivingBase;
import org.lwjgl.input.Keyboard;

/**
 * Configurable hurt-camera strength and style and the health bar blinking. Since 2026-12-02 it has no card of its own: its
 * rows are shown on the Camera card ({@link SteadyCamModule}), whose switch turns it on and off; its values are still saved
 * under "BetterHurtCam". The "Toggle HurtCam" key flips the Camera card's two hurt tilt rows.
 */
public final class BetterHurtCamModule extends FeatureModule implements Features.Synced {
  /**
   * Old setting, never listed: off removed the damage-camera rotation, which is now the Camera card's "Camera hurt tilt off"
   * plus "Hand hurt tilt off". A saved off carries over to those once (see {@link #sync}).
   */
  public final Setting.Toggle enableHurtCam = Setting.showWhen(add(new Setting.Toggle(
      "Enable HurtCam", true, "Old setting, replaced by the Camera card's two hurt tilt rows")), () -> false);
  public final Setting.Slider multiplier = add(new Setting.Slider(
      "HurtCam multiplier", 1f, -10f, 10f, .1f,
      "0 removes the hurt tilt; negative values reverse it"));
  public final Setting.Toggle heartBlink = add(new Setting.Toggle(
      "Health bar blinking", true, ""));
  /** The old raw choice, kept only so a saved "OLD" carries over to {@link #tilt}; never listed. */
  public final Setting.Choice type = Setting.showWhen(add(Setting.tip(
      new Setting.Choice("HurtCam type", "YAW_BASED", "OLD", "YAW_BASED"),
      "Old setting, replaced by \"HurtCam tilt\"")), () -> false);
  public final Setting.Toggle oldTypeIn18 = add(new Setting.Toggle(
      "Use OLD HurtCam type", true,
      "Always tilt to the same side, whatever \"HurtCam tilt\" says"));
  public static final String SAME_SIDE = "Same side every time", TOWARD_HIT = "Away from the hit";
  public final Setting.Choice tilt = Setting.showWhen(add(Setting.tip(
      new Setting.Choice("HurtCam tilt", TOWARD_HIT, SAME_SIDE, TOWARD_HIT),
      "Same side: the old shake. Away from the hit: leans away from where it came from")),
      () -> !oldTypeIn18.get());

  /** Set once the 2026-12-02 merge into the Camera card has been applied to this config (see {@link #sync}). Never listed. */
  private final Setting.Toggle merged = Setting.showWhen(add(new Setting.Toggle(
      "Merged into Camera", false, "Old card switch and Shake Tweaks switch carried over to the Camera card")), () -> false);

  private KeyBinding toggleKey;
  private float from;
  private int fromTicks;

  public BetterHurtCamModule() {
    super("BetterHurtCam", true);
  }

  @Override public String category() { return "VISUALS"; }

  /** The rows the Camera card shows, in order (the old and hidden ones stay here). */
  public List<Setting<?>> cameraRows() {
    return Arrays.<Setting<?>>asList(multiplier, oldTypeIn18, tilt, heartBlink);
  }

  /** No card of its own: the Camera card shows its rows. */
  @Override public boolean visible() { return false; }

  /**
   * On while the Camera card is on (and no server has switched the hurt camera off). Its own saved switch only matters
   * until {@link #sync} has carried it over, right after the config is loaded.
   */
  @Override public boolean enabled() {
    if (!super.enabled()) return false;
    SteadyCamModule camera = Features.get(SteadyCamModule.class);
    return camera == null || camera.userEnabled();
  }

  /**
   * Every tick, cheap once done: carries saved values from before the Camera card over (an old config, a profile, a Lunar
   * import), then saves.
   */
  @Override
  public void sync() {
    if (merged.get() && userEnabled() && enableHurtCam.get() && !"OLD".equals(type.get())) return;
    SteadyCamModule camera = Features.get(SteadyCamModule.class);
    if (camera == null) return;
    boolean wasOn = userEnabled();
    if (!merged.get()) {
      // the Camera card's switch now covers this card too: a player who had Shake Tweaks off but this card on keeps
      // the hurt camera, so Camera goes on with every Shake Tweaks switch off (which is what Shake Tweaks off did)
      if (!camera.userEnabled() && wasOn) {
        camera.clearShakeSwitches();
        camera.enabled(true);
      }
      merged.set(true);
    }
    if (!wasOn) {
      // this card's own switch is gone: off becomes the values that give the game's own hurt camera and blinking
      multiplier.set(1f);
      oldTypeIn18.set(false);
      tilt.set(TOWARD_HIT);
      type.reset();
      heartBlink.set(true);
      enableHurtCam.set(true);
      enabled(true);
    }
    if (!enableHurtCam.get()) {
      // "Enable HurtCam" off removed the rotation of the view and the hand: the Camera card's two hurt tilt rows
      camera.hurtTilt(false);
      enableHurtCam.set(true);
    }
    if ("OLD".equals(type.get())) {
      // a config from before the readable names: carry the choice over once
      tilt.set(SAME_SIDE);
      type.reset();
    }
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  /** True when the sideways (direction-of-hit) part of the hurt camera is dropped. */
  public boolean sameSideTilt() {
    return oldTypeIn18.get() || SAME_SIDE.equals(tilt.get()) || "OLD".equals(type.get());
  }

  /**
   * The game never tells the client where a hit came from ({@code attackedAtYaw} is always 0, the left side), so the
   * direction is read from the knockback, which points away from the attacker. A hit without knockback keeps the old side.
   */
  public void onKnockback(EntityLivingBase player) {
    double x = player.motionX, z = player.motionZ;
    if (x * x + z * z < .0025) return;
    from = worldAngle(x, z);
    fromTicks = 3;
    applySide(player);
  }

  /** Each tick: the hurt packet may come after the knockback and put the side back to 0. */
  public void tickSide(EntityLivingBase player) {
    if (fromTicks <= 0) return;
    fromTicks--;
    applySide(player);
  }

  private void applySide(EntityLivingBase player) {
    if (!enabled() || sameSideTilt() || player.hurtTime < player.maxHurtTime - 3 || player.hurtTime <= 0) return;
    player.attackedAtYaw = from - player.rotationYaw;
  }

  /** The direction the hit came from, in degrees as the game counts them here: 90 more than a yaw. */
  public static float worldAngle(double motionX, double motionZ) {
    return (float) Math.toDegrees(Math.atan2(-motionZ, -motionX));
  }

  /** Called independently of module enablement: the "Toggle HurtCam" key shows or removes the hurt tilt of view and hand. */
  public void pollKeys() {
    ensureKeys();
    if (toggleKey != null) while (toggleKey.isPressed()) {
      SteadyCamModule camera = Features.get(SteadyCamModule.class);
      if (camera == null) continue;
      boolean shown = !camera.hurtTiltShown();
      camera.hurtTilt(shown);
      status("Hurt camera " + (shown ? "on" : "off"));
    }
  }

  private void status(String message) {
    try {
      if (mc.thePlayer != null && mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying(message, false);
    } catch (Throwable ignored) { }
  }

  private void ensureKeys() {
    if (toggleKey != null || mc.gameSettings == null) return;
    try {
      KeyBinding toggle = new KeyBinding("Toggle HurtCam", Keyboard.KEY_NONE, "BetterHurtCam");
      restoreCodes(toggle);
      KeyBinding[] old = mc.gameSettings.keyBindings;
      KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
      all[old.length] = toggle;
      mc.gameSettings.keyBindings = all;
      KeyBinding.resetKeyBindingArrayAndHash();
      toggleKey = toggle;
    } catch (Throwable ignored) {
      toggleKey = null;
    }
  }

  private void restoreCodes(KeyBinding... keys) throws Exception {
    File options = new File(mc.mcDataDir, "options.txt");
    if (!options.isFile()) return;
    for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
      for (KeyBinding key : keys) {
        String prefix = "key_" + key.getKeyDescription() + ":";
        if (line.startsWith(prefix)) try {
          key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim()));
        } catch (NumberFormatException ignored) { }
      }
    }
  }
}
