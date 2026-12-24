package dev.cbui.feature.hypixel;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/**
 * "Bed Wars HUD": the resources in your inventory, the nearest diamond and emerald generator timers (read from their
 * holograms) and this game's kills, final kills and beds. Shown only during Bed Wars on Hypixel.
 */
public final class BedWarsHudModule extends AbstractHudModule implements dev.cbui.hud.Sample {
  private static final int MAX = 8;
  private final Setting.Toggle resources = grouped("Show", add(new Setting.Toggle("Resources", true, "Iron, gold, diamonds and emeralds you carry")));
  private final Setting.Toggle generators = grouped("Show", add(new Setting.Toggle("Generator timers", true, "Nearest diamond and emerald generator")));
  private final Setting.Toggle game = grouped("Show", add(new Setting.Toggle("This game", true, "Kills, final kills and beds this game")));
  private final Setting.Toggle teamHeader = grouped("Show", add(new Setting.Toggle("Team header", true, "A title line in your team's colour")));

  private final String[] lines = new String[MAX];
  private final boolean[] warn = new boolean[MAX];
  private int count;
  private int builtVersion = -1, builtLeft = Integer.MIN_VALUE, builtFlags = -1;

  public BedWarsHudModule() {
    super("Bed Wars HUD", false, Anchor.CENTER_LEFT, 5, -30, 90, 40);
  }

  @Override public void tick() {
    HypixelState.tick();
    sample();
  }

  @Override public void sample() {
    int left = 0;
    int flags = (resources.get() ? 1 : 0) | (generators.get() ? 2 : 0) | (game.get() ? 8 : 0) | (teamHeader.get() ? 16 : 0);
    boolean sample = !HypixelState.onHypixel || !HypixelState.bedWars;
    if (sample) flags |= 32;
    flags |= (textWidth("Final kills 0") * 31 + lineStep()) << 10; // another font, another size of the box
    if (builtVersion == HypixelState.version && builtLeft == left && builtFlags == flags) return;
    builtVersion = HypixelState.version;
    builtLeft = left;
    builtFlags = flags;
    rebuild(left, sample);
  }

  private void rebuild(int left, boolean sample) {
    count = 0;
    if (teamHeader.get()) put((sample ? "§c" : HypixelState.teamColour) + "§lBed Wars", false);
    if (resources.get()) {
      put("§fIron §7" + (sample ? 24 : HypixelState.iron) + "  §6Gold §7" + (sample ? 6 : HypixelState.gold), false);
      put("§bDiamonds §7" + (sample ? 2 : HypixelState.diamond) + "  §2Emeralds §7" + (sample ? 1 : HypixelState.emerald), false);
    }
    if (generators.get()) {
      int d = sample ? 23 : HypixelState.diamondSecs, e = sample ? 48 : HypixelState.emeraldSecs;
      if (d >= 0) put("§bDiamond " + tier(sample ? "II" : HypixelState.diamondTier) + "§f" + d + "s", false);
      if (e >= 0) put("§2Emerald " + tier(sample ? "I" : HypixelState.emeraldTier) + "§f" + e + "s", false);
    }
    if (game.get()) {
      put("Kills §7" + (sample ? 3 : HypixelState.gameKills) + "§r  Finals §7" + (sample ? 2 : HypixelState.gameFinals)
          + "§r  Beds §7" + (sample ? 1 : HypixelState.gameBeds), false);
    }
    float widest = 0;
    for (int i = 0; i < count; i++) widest = Math.max(widest, textWidth(lines[i]));
    size(Math.max(widest, 40), linesHeight(Math.max(count, 1)));
  }

  private static String tier(String t) {
    return t == null || t.isEmpty() ? "" : "§7" + t + " ";
  }

  private void put(String s, boolean w) {
    if (count >= MAX) return;
    lines[count] = s;
    warn[count] = w;
    count++;
  }

  @Override protected boolean nothingToShow() {
    return !HypixelState.onHypixel || !HypixelState.bedWars || count == 0;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    float y = 0;
    for (int i = 0; i < count; i++) {
      text(lines[i], 0, y, textColor.get());
      y += lineStep();
    }
  }
}
