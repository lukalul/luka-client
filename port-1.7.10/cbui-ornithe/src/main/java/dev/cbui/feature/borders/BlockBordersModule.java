package dev.cbui.feature.borders;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;

/**
 * Block Borders: glass, wool and other building blocks get a border of a chosen colour and thickness, whatever the resource
 * pack draws there, and blocks of one kind join into one shape with the border around it. The pack's own border is taken off.
 */
public final class BlockBordersModule extends FeatureModule implements Features.Synced {
  static final String CUSTOM = "Custom colour", DARKER = "Darker shade", LIGHTER = "Lighter shade";

  public final Setting.Choice style = grouped("Border", add(new Setting.Choice("Border style", DARKER, CUSTOM, DARKER, LIGHTER)));
  public final Setting.Color color = grouped("Border", add(new Setting.Color("Border color", 0xFF000000, "Less opacity lets the block show through")));
  public final Setting.Slider shade = grouped("Border", add(new Setting.Slider("Shade strength", 45f, 5f, 100f, 5f, "In percent")));
  public final Setting.Slider thickness = grouped("Border", add(new Setting.Slider("Border thickness", 1f, 0f, 8f, 0.25f, "A block is 16 wide. 0 leaves the blocks without any border")));

  public final Setting.Toggle connect = grouped("Options", add(new Setting.Toggle("Connect blocks", true, "One border around blocks of the same kind. Off: every block has its own")));
  public final Setting.Toggle clean = grouped("Options", add(new Setting.Toggle("Remove the pack's border", true, "")));

  final Setting.Toggle glass = block("Glass", true, "");
  final Setting.Toggle stainedGlass = block("Stained glass", true, "");
  final Setting.Toggle wool = block("Wool", true, "");
  final Setting.Toggle clay = block("Hardened clay", true, "Every colour");
  final Setting.Toggle planks = block("Wood planks", true, "");
  final Setting.Toggle endStone = block("End stone", true, "");
  final Setting.Toggle obsidian = block("Obsidian", true, "");
  final Setting.Toggle stone = block("Stone and bricks", false, "Stone, cobblestone, stone bricks, bricks and sandstone");
  final Setting.Toggle minerals = block("Mineral blocks", false, "Iron, gold, diamond, emerald, lapis, redstone and coal");

  public BlockBordersModule() { super("Block Borders", false); }

  private Setting.Toggle block(String name, boolean on, String tooltip) {
    return grouped("Blocks", add(new Setting.Toggle(name, on, tooltip)));
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "connected textures ctm glass wool edges edge outline frame clear bedwars"; }

  {
    Setting.showWhen(color, () -> style.get().equals(CUSTOM));
    Setting.showWhen(shade, () -> !style.get().equals(CUSTOM));
  }

  @Override public void sync() { BlockBorders.sync(this); }
}
