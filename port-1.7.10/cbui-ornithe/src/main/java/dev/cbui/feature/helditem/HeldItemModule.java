package dev.cbui.feature.helditem;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;

/**
 * Item Customizer (2026-12-09): the size and place of the item in your hand in first person. The arm with nothing in
 * it, other players and the game's own angles stay as they are; the default values change nothing.
 */
public final class HeldItemModule extends FeatureModule {
  private final Setting.Slider size = add(new Setting.Slider("Item size", 1F, 0.1F, 2F, 0.05F,
      "1 is the game's size; lower makes the item in your hand smaller"));
  private final Setting.Slider sideways = grouped("Position", add(new Setting.Slider("Left / right", 0F, -0.25F, 0.25F, 0.01F,
      "Moves the item; positive is to the right")));
  private final Setting.Slider upDown = grouped("Position", add(new Setting.Slider("Up / down", 0F, -0.25F, 0.25F, 0.01F,
      "Moves the item; positive is up")));
  private final Setting.Slider depth = grouped("Position", add(new Setting.Slider("Forward / back", 0F, -0.25F, 0.25F, 0.01F,
      "Moves the item; positive is further away")));

  public HeldItemModule() {
    super("Item Customizer", false);
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() {
    return "held item hand size scale small item position viewmodel item in hand";
  }

  /** The module when it exists and is switched on, otherwise null. */
  public static HeldItemModule active() {
    HeldItemModule module = Features.get(HeldItemModule.class);
    return module != null && module.enabled() ? module : null;
  }

  /** How far the item moves before the game places it in front of the camera (view space; z positive is away). */
  public float offsetX() { return sideways.get(); }
  public float offsetY() { return upDown.get(); }
  public float offsetZ() { return depth.get(); }

  /** How far the chosen place brings the hand up in the picture, as height at the normal distance. */
  public float lift() {
    return Math.max(0F, upDown.get() + 0.72F * depth.get());
  }

  /** Size multiplier for the item (1 = the game's size). */
  public float size() { return size.get(); }
}
