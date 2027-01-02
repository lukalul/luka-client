package dev.cbui.feature.oldanimations;

import dev.cbui.feature.FeatureModule;
import dev.cbui.hud.Setting;

/**
 * 1.7 style animations (port of the Old Animations mod): the 1.7 enchantment glint, health flashing, smooth sneaking, block hitting,
 * 1.7 item angles in first and third person and "always swing". Every option of the original is its own switch; the card's own
 * on/off switch is the original's "Enabled" master option. The work is done by mixins that call {@link OldAnimationsHooks}.
 */
public final class OldAnimationsModule extends FeatureModule {
  public final Setting.Toggle glintRendering = grouped("Animations",
      add(new Setting.Toggle("Glint Rendering", true, "Enchanted items use the 1.7 glint.")));
  public final Setting.Toggle healthFlashing = grouped("Animations",
      add(new Setting.Toggle("Health Flashing", true, "Hearts blink after damage, as in 1.7.")));
  public final Setting.Toggle smoothSneaking = grouped("Animations",
      add(new Setting.Toggle("Smooth Sneaking", true, "The camera and the player models lower and rise gradually; sneaking players use the 1.7 pose.")));
  /** How far sneaking lowers the player models, as a multiple of the game's own drop. The camera keeps the real eye height. */
  public final Setting.Slider sneakDepth = Setting.showWhen(grouped("Animations",
      add(new Setting.Slider("Sneak depth", 2F, 1F, 3F, .25F, "How far sneaking lowers player models; 1 is the game's own drop. Your camera stays at your real eye height, so aim matches the crosshair. Needs Smooth Sneaking."))),
      () -> smoothSneaking.get());
  public final Setting.Toggle longerUnsneak = Setting.showWhen(grouped("Animations",
      add(new Setting.Toggle("Longer Unsneak", true, "The camera rises slowly after sneaking. Needs Smooth Sneaking."))),
      () -> smoothSneaking.get());
  public final Setting.Toggle blockHitting = grouped("Items",
      add(new Setting.Toggle("Block Hitting", true, "Swings your arm even if you're using an item.")));
  public final Setting.Toggle firstPersonTransforms = grouped("Items",
      add(new Setting.Toggle("Item Transforms", true, "Held items use their 1.7 angle and size in first person.")));
  public final Setting.Toggle packPlacement = grouped("Items",
      add(new Setting.Toggle("Pack's item position", true, "A texture pack that moves the sword or another item in your hand decides where it is, as in 1.8. Off: always the 1.7 position.")));
  public final Setting.Toggle thirdPersonTransforms = grouped("Items",
      add(new Setting.Toggle("Third Person Item Transforms", true, "Players and mobs hold items the way they did in 1.7.")));
  public final Setting.Toggle alwaysSwing = grouped("Miscellaneous",
      add(new Setting.Toggle("Always Swing", false, "Swing on every left click, even when 1.8 would skip it.")));

  private static volatile OldAnimationsModule instance;

  public OldAnimationsModule() {
    super("Old Animations", true);
    instance = this;
  }

  @Override public String category() { return "VISUALS"; }

  /** The module when it exists and is switched on, otherwise null. Cheap enough for per-frame use. */
  public static OldAnimationsModule active() {
    OldAnimationsModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** The module only when it is on and the given option is on as well. */
  public static OldAnimationsModule active(Setting.Toggle option) {
    OldAnimationsModule m = active();
    return m != null && option.get() ? m : null;
  }
}
