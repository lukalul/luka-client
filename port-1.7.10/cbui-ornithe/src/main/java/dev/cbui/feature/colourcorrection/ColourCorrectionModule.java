package dev.cbui.feature.colourcorrection;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;

/**
 * Card "Colour Correction": saturation, vibrance, contrast, brightness, gamma and a colour tint over the world picture, applied after
 * the world is drawn and before the HUD and menus, so those keep their own colours. The drawing is in {@link ColourCorrection}.
 * With every row at its default the pass is skipped. The preset row writes a set of values into the rows below it; changing
 * one of those rows by hand turns the preset to Custom.
 */
public final class ColourCorrectionModule extends FeatureModule implements Features.Synced {
  static final String NONE = "None", VIVID = "Vivid", WARM = "Warm", COOL = "Cool", CINEMATIC = "Cinematic", SUNSET = "Sunset",
      PASTEL = "Pastel", FADED = "Faded", NIGHT = "Night", GREYSCALE = "Greyscale", CUSTOM = "Custom";
  private static final int WHITE = 0xFFFFFFFF;

  final Setting.Choice preset = add(Setting.tip(new Setting.Choice("Preset", NONE, NONE, VIVID, WARM, COOL, CINEMATIC, SUNSET, PASTEL, FADED, NIGHT, GREYSCALE, CUSTOM),
      "Sets the rows below to a ready-made look. None puts them back to normal"));
  final Setting.Slider saturation = add(new Setting.Slider("Saturation (%)", 100, 0, 200, 5,
      "0 is black and white, 100 is normal, 200 is very vivid"));
  final Setting.Slider vibrance = add(new Setting.Slider("Vibrance (%)", 0, -100, 100, 5,
      "Like saturation, but mostly boosts dull colours and leaves already strong ones alone. 0 does nothing"));
  final Setting.Slider contrast = add(new Setting.Slider("Contrast (%)", 100, 50, 150, 5,
      "Below 100 flattens the picture, above 100 makes darks darker and lights lighter"));
  final Setting.Slider brightness = add(new Setting.Slider("Brightness (%)", 100, 50, 150, 5,
      "Scales every colour: below 100 darker, above 100 brighter"));
  final Setting.Slider gamma = add(new Setting.Slider("Gamma", 1.0F, 0.5F, 2.0F, 0.05F,
      "Above 1 lifts dark and middle tones, below 1 deepens them. Pure black and white stay"));
  final Setting.Color tint = add(new Setting.Color("Tint colour", WHITE,
      "Pulls every colour towards this one (yellow or orange for warmer, blue for colder). White does nothing"));
  final Setting.Slider tintStrength = add(new Setting.Slider("Tint strength (%)", 0, 0, 100, 5,
      "How strongly the tint colour is applied; brightness is kept"));

  /** The preset and row values seen on the previous tick, to tell a picked preset from a row moved by hand. */
  private String seenPreset;
  private final float[] seen = new float[7];

  public ColourCorrectionModule() {
    super("Colour Correction", true);
  }

  @Override
  public String category() {
    return "VISUALS";
  }

  @Override
  public String searchWords() {
    return "color correction colour grading saturation vibrance vibrancy contrast brightness gamma tint vivid warm cool cinematic sunset pastel faded night greyscale grayscale filter";
  }

  /** The module when it exists and is switched on, else null. */
  static ColourCorrectionModule active() {
    ColourCorrectionModule module = Features.get(ColourCorrectionModule.class);
    return module != null && module.enabled() ? module : null;
  }

  /** True when every value leaves the picture as it is, so the pass can be skipped. */
  boolean neutral() {
    return Math.round(saturation.get()) == 100 && Math.round(vibrance.get()) == 0 && Math.round(contrast.get()) == 100 && Math.round(brightness.get()) == 100
        && Math.abs(gamma.get() - 1.0F) < 0.001F && !tinted();
  }

  /** True when the tint changes anything: some strength and a colour other than white. */
  boolean tinted() {
    return tintStrength.get() > 0.001F && (tint.get() & 0xFFFFFF) != 0xFFFFFF;
  }

  @Override
  public void sync() {
    String now = preset.get();
    if (seenPreset == null) {
      // first tick: the values as the config loaded them
      seenPreset = now;
      remember();
    } else if (!now.equals(seenPreset)) {
      seenPreset = now;
      apply(now);
      remember();
    } else if (rowsMoved()) {
      remember();
      if (!CUSTOM.equals(now) && !matches(now)) {
        preset.set(CUSTOM);
        seenPreset = CUSTOM;
      }
    }
    if (active() == null || neutral()) ColourCorrection.release();
  }

  private void apply(String name) {
    float[] values = values(name);
    if (values == null) return;
    saturation.set(values[0]);
    contrast.set(values[1]);
    brightness.set(values[2]);
    gamma.set(values[3]);
    tint.set((int) values[4] | 0xFF000000);
    tintStrength.set(values[5]);
    vibrance.set(values[6]);
  }

  private boolean matches(String name) {
    float[] values = values(name);
    if (values == null) return true;
    float[] rows = rows();
    for (int i = 0; i < rows.length; i++) {
      if (i == 4 ? ((int) rows[i] & 0xFFFFFF) != ((int) values[i] & 0xFFFFFF) : Math.abs(rows[i] - values[i]) > 0.001F) return false;
    }
    return true;
  }

  /** Saturation, contrast, brightness, gamma, tint RGB, tint strength and vibrance of a preset; null for Custom. */
  private static float[] values(String name) {
    if (NONE.equals(name)) return new float[] {100, 100, 100, 1.0F, 0xFFFFFF, 0, 0};
    if (VIVID.equals(name)) return new float[] {150, 110, 100, 1.0F, 0xFFFFFF, 0, 0};
    if (WARM.equals(name)) return new float[] {110, 100, 100, 1.0F, 0xFFA040, 25, 0};
    if (COOL.equals(name)) return new float[] {95, 100, 100, 1.0F, 0x60A0FF, 25, 0};
    if (CINEMATIC.equals(name)) return new float[] {90, 115, 100, 1.0F, 0xFFC890, 15, 20};
    if (SUNSET.equals(name)) return new float[] {115, 105, 100, 1.0F, 0xFF8058, 30, 10};
    if (PASTEL.equals(name)) return new float[] {90, 85, 105, 1.15F, 0xFFD8F0, 20, 10};
    if (FADED.equals(name)) return new float[] {70, 85, 105, 1.1F, 0xFFE4C0, 20, 0};
    if (NIGHT.equals(name)) return new float[] {80, 110, 80, 1.0F, 0x6080FF, 30, 0};
    if (GREYSCALE.equals(name)) return new float[] {0, 105, 100, 1.0F, 0xFFFFFF, 0, 0};
    return null;
  }

  private float[] rows() {
    return new float[] {saturation.get(), contrast.get(), brightness.get(), gamma.get(), tint.get() & 0xFFFFFF, tintStrength.get(), vibrance.get()};
  }

  private void remember() {
    System.arraycopy(rows(), 0, seen, 0, seen.length);
  }

  private boolean rowsMoved() {
    float[] rows = rows();
    for (int i = 0; i < rows.length; i++) if (rows[i] != seen[i]) return true;
    return false;
  }
}
