package dev.cbui.feature.skyhorizon;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.entity.Entity;
import net.minecraft.util.Vec3;

/**
 * How the sky is drawn near and under the horizon: where the dark lower part starts, whether it (and the black walls
 * drawn with it) is drawn at all, the dawn/dusk glow, and no sky at all below the world.
 */
public final class SkyHorizonModule extends FeatureModule implements Features.Synced {
  private static final String HORIZON = "Horizon";
  private static final String MORE = "More";
  /** Eye height under which the whole sky is skipped when "No sky below the world" is on. */
  private static final double VOID_EYE_Y = -1.5;

  private final Setting.Toggle horizonAtZero = grouped(HORIZON, add(new Setting.Toggle(
      "Darken only below the world", true,
      "The lower sky turns dark below the world only, not in caves")));
  private final Setting.Toggle hideLowerDome = grouped(HORIZON, add(new Setting.Toggle(
      "Hide the dark lower sky", true, "")));
  private final Setting.Toggle hideGlow = grouped(MORE, add(new Setting.Toggle(
      "Hide sunrise and sunset glow", false, "")));
  private final Setting.Toggle noVoidSky = grouped(MORE, add(new Setting.Toggle(
      "No sky below the world", false, "")));

  public SkyHorizonModule() {
    super("Smooth Skies", true);
  }

  @Override public String category() { return "VISUALS"; }

  /**
   * No card since 2026-12-09: the four switches are rows on Video Settings > Details and always apply. A config saved
   * with the old card switched off turns into all four switches off once ({@link #sync}).
   */
  @Override public boolean visible() { return false; }

  @Override
  public void sync() {
    if (userEnabled()) return;
    horizonAtZero.set(false);
    hideLowerDome.set(false);
    hideGlow.set(false);
    noVoidSky.set(false);
    enabled(true);
    if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
  }

  private java.util.List<Setting.Toggle> rows() {
    return java.util.Arrays.asList(horizonAtZero, hideLowerDome, hideGlow, noVoidSky);
  }

  /** Copies of the four switches for Video Settings > Details, written back by {@link #applyVideoRow}. */
  public static java.util.List<Setting<?>> videoRows() {
    java.util.List<Setting<?>> out = new java.util.ArrayList<>();
    SkyHorizonModule module = Features.get(SkyHorizonModule.class);
    if (module == null) return out;
    for (Setting.Toggle t : module.rows()) {
      Setting.Toggle copy = new Setting.Toggle(t.name(), t.defaultValue(), t.tooltip().isEmpty() ? "Sky near and under the horizon" : t.tooltip());
      copy.set(t.get());
      out.add(copy);
    }
    return out;
  }

  /** True when the row is one of the sky rows above; applies it if so. */
  public static boolean applyVideoRow(Setting<?> s) {
    SkyHorizonModule module = Features.get(SkyHorizonModule.class);
    if (module == null || !(s instanceof Setting.Toggle)) return false;
    for (Setting.Toggle t : module.rows()) {
      if (t.name().equals(s.name())) {
        t.set((Boolean) s.get());
        return true;
      }
    }
    return false;
  }

  /** The module when it exists and is switched on, else null. */
  public static SkyHorizonModule active() {
    SkyHorizonModule module = Features.get(SkyHorizonModule.class);
    return module != null && module.enabled() ? module : null;
  }

  /** The horizon height the client sky should use instead of the world's own. */
  public double horizon(double worldHorizon) {
    return horizonAtZero.get() ? 0.0 : worldHorizon;
  }

  /** True when the dark lower dome and the black walls under the horizon are not drawn. */
  public boolean hidesLowerSky() { return hideLowerDome.get(); }

  /** True when the sunrise/sunset fan is not drawn. */
  public boolean hidesGlow() { return hideGlow.get(); }

  /** True when the whole sky should be skipped this frame because the camera is below the world. */
  public boolean skipsWholeSky(float partialTicks) {
    if (!noVoidSky.get()) return false;
    Entity view = mc.getRenderViewEntity();
    if (view == null) return false;
    Vec3 eyes = view.getPositionEyes(partialTicks);
    return eyes != null && eyes.yCoord < VOID_EYE_Y;
  }
}
