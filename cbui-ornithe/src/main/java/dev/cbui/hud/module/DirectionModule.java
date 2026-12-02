package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.util.MathHelper;

/**
 * Compass strip: the facing in the middle, the neighbouring directions dimmed on each side. Optionally the facing also
 * shows the axis you move along (like +X/-Z) and the compass bearing in degrees (north 0, east 90).
 */
public final class DirectionModule extends AbstractHudModule {
  private static final String[] DIRECTIONS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
  private static final String[] LONG = {"North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West"};
  private static final String[] AXES = {"-Z", "+X/-Z", "+X", "+X/+Z", "+Z", "-X/+Z", "-X", "-X/-Z"};
  static final String SHORT_NAMES = "Short", LONG_NAMES = "Long";
  private final Setting.Choice names = grouped("Display", add(Setting.tip(new Setting.Choice("Names", SHORT_NAMES, SHORT_NAMES, LONG_NAMES),
      "Short: N, NE, E... Long: North, North-East, East...")));
  private final Setting.Toggle showAxis = grouped("Display", add(new Setting.Toggle("Show axis", false,
      "Add the coordinate axis you face, like +X/-Z (the numbers that grow as you walk forward)")));
  private final Setting.Toggle showDegrees = grouped("Display", add(new Setting.Toggle("Show degrees", false,
      "Add the compass bearing in degrees: north 0, east 90, south 180, west 270")));
  private int index, degrees;
  /** The middle text and what it was built from (rebuilt only when one of them changes). */
  private String middle = "N";
  private int builtIndex = -1, builtDegrees = -1, builtFlags = -1;

  public DirectionModule() { super("Direction", false, Anchor.TOP_CENTER, 0, 5, 60, 11); }

  @Override public void tick() {
    if (mc.thePlayer == null) return;
    double wrapped = MathHelper.wrapAngleTo180_double(mc.thePlayer.rotationYaw);
    double yaw = (wrapped + 202.5) % 360;
    if (yaw < 0) yaw += 360;
    index = (int) (yaw / 45) % 8;
    // yaw 0 faces south (+Z); the bearing counts from north, clockwise
    int bearing = (int) Math.round(wrapped + 180) % 360;
    degrees = bearing < 0 ? bearing + 360 : bearing;
    rebuild(index, degrees);
    String[] set = labels();
    int widestSide = 0;
    for (String s : set) widestSide = Math.max(widestSide, textWidth(s));
    int mid = Math.max(textWidth(middle), widestMiddle(set));
    size(Math.max(60, widestSide * 2 + mid + 24), lineHeight());
  }

  private String[] labels() { return LONG_NAMES.equals(names.get()) ? LONG : DIRECTIONS; }

  /** The middle text: the facing, then the axis and the degrees when those are on. */
  private void rebuild(int i, int deg) {
    int flags = (LONG_NAMES.equals(names.get()) ? 1 : 0) | (showAxis.get() ? 2 : 0) | (showDegrees.get() ? 4 : 0);
    if (i == builtIndex && flags == builtFlags && ((flags & 4) == 0 || deg == builtDegrees)) return;
    builtIndex = i;
    builtFlags = flags;
    builtDegrees = deg;
    StringBuilder b = new StringBuilder(labels()[i]);
    if ((flags & 2) != 0) b.append(" (").append(AXES[i]).append(')');
    if ((flags & 4) != 0) b.append(' ').append(deg).append('°');
    middle = b.toString();
  }

  /** Width the middle can reach with the current options, so the strip does not jitter while turning. */
  private int widestMiddle(String[] set) {
    int widest = 0;
    for (String s : set) widest = Math.max(widest, textWidth(s));
    if (showAxis.get()) widest += textWidth(" (+X/-Z)");
    if (showDegrees.get()) widest += textWidth(" 360°");
    return widest;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    int i = editor ? 7 : index;
    if (editor) rebuild(7, 315);
    String[] set = labels();
    float w = contentWidth();
    String left = set[(i + 7) % 8], right = set[(i + 1) % 8];
    int dim = (textColor.get() & 0xFFFFFF) | ((textColor.get() >>> 24) * 9 / 16) << 24;
    text(left, 0, 0, dim);
    centered(middle, 0);
    text(right, w - textWidth(right), 0, dim);
    if (editor) builtIndex = -1;
  }
}
