package dev.cbui.feature.blockoverlay;

import dev.cbui.feature.FeatureModule;
import dev.cbui.hud.Setting;

/**
 * Block Overlay: the box drawn around the block you look at, replacing vanilla's thin black outline. An outline and a translucent fill,
 * each with its own colour and opacity, an optional rainbow, and an option to show through other blocks.
 */
public final class BlockOverlayModule extends FeatureModule {
  public final Setting.Toggle outline = grouped("Outline", add(new Setting.Toggle("Outline", true, "")));
  public final Setting.Color outlineColor = grouped("Outline", add(new Setting.Color("Outline color", 0xFFFFFFFF, "")));
  public final Setting.Slider width = grouped("Outline", add(new Setting.Slider("Outline width", 2.5f, 1f, 8f, 0.5f, "In pixels.")));

  public final Setting.Toggle fill = grouped("Fill", add(new Setting.Toggle("Fill", true, "")));
  public final Setting.Color fillColor = grouped("Fill", add(new Setting.Color("Fill color", 0x33FFFFFF, "")));

  public final Setting.Toggle chroma = grouped("Colours", add(new Setting.Toggle("Chroma", false, "")));
  public final Setting.Slider chromaSpeed = grouped("Colours", add(new Setting.Slider("Chroma speed", 3f, 1f, 10f, 0.5f, "")));

  public final Setting.Toggle throughWalls = grouped("Options", add(new Setting.Toggle("Show through blocks", false, "")));
  public final Setting.Toggle hideHud = grouped("Options", add(new Setting.Toggle("Hide with the HUD", true, "")));

  public BlockOverlayModule() { super("Block Overlay", false); } // off by default: vanilla outline until switched on

  @Override public String category() { return "VISUALS"; }

  /** The colour to draw with: the chosen one, or the rainbow at the same opacity. */
  public int resolve(int argb) {
    if (!chroma.get()) return argb;
    double hue = (dev.cbui.render.ReplayClock.hudMillis() * chromaSpeed.get() / 4000.0) % 1.0;
    return (argb & 0xFF000000) | (java.awt.Color.HSBtoRGB((float) hue, 0.8f, 1f) & 0xFFFFFF);
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    shownWith("Outline", "Outline color", "Outline width");
    shownWith("Fill", "Fill color");
    shownWith("Chroma", "Chroma speed");
  }
}
