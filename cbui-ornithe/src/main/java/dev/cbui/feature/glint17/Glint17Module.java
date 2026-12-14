package dev.cbui.feature.glint17;

import dev.cbui.feature.FeatureModule;

/**
 * The 1.7 enchantment glint on its own card: the same drawing as Old Animations' "Glint Rendering"
 * ({@link dev.cbui.feature.oldanimations.LegacyGlint}), without switching on the rest of the old animations.
 */
public final class Glint17Module extends FeatureModule {
  private static volatile Glint17Module instance;

  public Glint17Module() {
    super("1.7 Glint", false);
    instance = this;
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "glint enchant enchantment shine old 1.7 legacy"; }

  /** True while the card is on. */
  public static boolean on() {
    Glint17Module m = instance;
    return m != null && m.enabled();
  }
}
