package dev.cbui.feature.buildguides;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.ToggleKey;
import dev.cbui.hud.Setting;

/** "Build Guides": chunk borders and the light on the ground (where mobs can spawn), drawn into the world. */
public final class BuildGuidesModule extends FeatureModule {
  static final String NUMBERS = "Numbers", CROSSES = "Crosses";

  final Setting.Toggle borders = grouped("Chunk borders", add(new Setting.Toggle("Chunk borders", true, "Lines around the chunk you are in")));
  final Setting.Toggle around = grouped("Chunk borders", add(new Setting.Toggle("Neighbor chunks", true, "Also the corners of the chunks around it")));
  final Setting.Color borderColor = grouped("Chunk borders", add(new Setting.Color("Line color", 0xFFFFD84A, "")));

  final Setting.Toggle light = grouped("Light levels", add(new Setting.Toggle("Light levels", false, "The light of torches and other blocks on the ground. Mobs spawn at 7 and lower")));
  final Setting.Choice look = grouped("Light levels", add(new Setting.Choice("Show as", NUMBERS, NUMBERS, CROSSES)));
  final Setting.Slider range = grouped("Light levels", add(new Setting.Slider("Distance", 12, 6, 24, 1, "In blocks")));
  final Setting.Color dark = grouped("Light levels", add(new Setting.Color("Mobs spawn", 0xFFFF4B4B, "")));
  final Setting.Color night = grouped("Light levels", add(new Setting.Color("Mobs spawn at night", 0xFFFFC53D, "")));
  final Setting.Toggle safe = grouped("Light levels", add(new Setting.Toggle("Safe spots too", false, "Also shows where it is too bright for mobs")));
  final Setting.Color bright = grouped("Light levels", add(new Setting.Color("Safe", 0xFF5BE37D, "")));

  private final Setting.Key key = ToggleKey.attach(this, grouped("Key", add(new Setting.Key("On/off key", 0,
      "Shows and hides the guides"))), "guides-key.txt", "Build Guides");

  public BuildGuidesModule() {
    super("Build Guides", false);
    shownWith("Chunk borders", "Neighbor chunks", "Line color");
    shownWith("Light levels", "Show as", "Distance", "Mobs spawn", "Mobs spawn at night", "Safe spots too", "Safe");
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "chunk border grid light overlay level spawn mobs torch f3 g"; }
}
