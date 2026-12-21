package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.util.MathHelper;

/**
 * Position readout. Horizontal is the one-line "(x, y, z)"; vertical stacks X / Y / Z. Both can show the compass facing
 * (vertical: its own line; horizontal: at the end of the line) and mark each axis with + or - for the way that coordinate
 * changes when you walk (or look up/down for Y) the way you are facing (vertical: after the number; horizontal: right
 * after it).
 *
 * <p>Any set of values can be shown (only X, X and Z, only Y, ...): each axis has its
 * own switch. Two or three shown read "(x, z)"; one shown alone reads "Y: 64", so it is clear which it is. "Numbers only" drops the names and brackets ("64", "-1200, 1200").
 */
public final class CoordinatesModule extends AbstractHudModule {
  private static final String[] COMPASS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
  private static final String[] AXES = {"X", "Y", "Z"};
  private static final int UP = 0xFF55FF55, DOWN = 0xFFFF6666;
  /** The editor's sample until a player is seen: X +, Y level, Z -, facing N. */
  private static final int[] SAMPLE = {-1200, 64, 1200}, SAMPLE_DIR = {1, 0, -1};

  private final Setting.Choice layout = grouped("Display", add(Setting.tip(new Setting.Choice("Layout", "Horizontal", "Horizontal", "Vertical"), "One line (x, y, z), or stacked lines")));
  private final Setting.Toggle showX = grouped("Display", add(new Setting.Toggle("Show X", true, "")));
  private final Setting.Toggle showY = grouped("Display", add(new Setting.Toggle("Show Y", true, "Your height")));
  private final Setting.Toggle showZ = grouped("Display", add(new Setting.Toggle("Show Z", true, "")));
  private final Setting.Toggle facing = grouped("Display", add(new Setting.Toggle("Show facing", true, "Compass direction (e.g. NE): its own line when vertical, at the end of the line when horizontal")));
  private final Setting.Toggle numbersOnly = grouped("Display", add(new Setting.Toggle("Numbers only", false, "Just the numbers: no X/Y/Z names and no brackets")));
  private final Setting.Toggle trend = grouped("Display", add(new Setting.Toggle("Show +/- trend", true, "Whether each number goes up or down as you walk forward (Y: as you look up or down)")));

  private final int[] value = new int[3], dir = new int[3];
  private int compass;
  /** One-line layout: the line and its pieces per axis (null when that axis is hidden). */
  private String line = "";
  private final String[] part = new String[3];
  private final int[] built = new int[3];
  private int builtMask = -1;
  private boolean builtSample, builtPlain;
  private boolean live;

  public CoordinatesModule() { super("Coordinates", false, Anchor.TOP_LEFT, 5, 27, 90, 11); }

  private boolean vertical() { return "Vertical".equals(layout.get()); }

  private boolean shown(int axis) { return (axis == 0 ? showX : axis == 1 ? showY : showZ).get(); }

  private int mask() { return (showX.get() ? 1 : 0) | (showY.get() ? 2 : 0) | (showZ.get() ? 4 : 0); }

  private int count() { return Integer.bitCount(mask()); }

  @Override public void tick() {
    if (mc.thePlayer != null) {
      live = true;
      value[0] = MathHelper.floor_double(mc.thePlayer.posX);
      value[1] = MathHelper.floor_double(mc.thePlayer.getEntityBoundingBox().minY);
      value[2] = MathHelper.floor_double(mc.thePlayer.posZ);
      double yaw = Math.toRadians(mc.thePlayer.rotationYaw), pitch = Math.toRadians(mc.thePlayer.rotationPitch);
      double fx = -Math.sin(yaw) * Math.cos(pitch), fz = Math.cos(yaw) * Math.cos(pitch), fy = -Math.sin(pitch);
      dir[0] = sign(fx);
      dir[1] = sign(fy);
      dir[2] = sign(fz);
      double deg = (MathHelper.wrapAngleTo180_double(mc.thePlayer.rotationYaw) + 180 + 22.5) % 360;
      compass = (int) (deg / 45) % 8;
    }
    build();
    resize();
  }

  private int shownValue(int axis) { return live ? value[axis] : SAMPLE[axis]; }

  private int shownDir(int axis) { return live ? dir[axis] : SAMPLE_DIR[axis]; }

  /** Rebuilds the one-line text when a number or an axis switch changed. */
  private void build() {
    int mask = mask();
    boolean sample = !live, plain = numbersOnly.get();
    if (mask == builtMask && sample == builtSample && plain == builtPlain && built[0] == shownValue(0) && built[1] == shownValue(1) && built[2] == shownValue(2)) return;
    builtMask = mask;
    builtSample = sample;
    builtPlain = plain;
    int count = Integer.bitCount(mask);
    StringBuilder all = new StringBuilder();
    boolean first = true;
    for (int axis = 0; axis < 3; axis++) {
      built[axis] = shownValue(axis);
      if (!shown(axis)) {
        part[axis] = null;
        continue;
      }
      String p = plain ? (first ? "" : ", ") + built[axis]
          : count == 1 ? AXES[axis] + ": " + built[axis] : (first ? "(" : ", ") + built[axis];
      first = false;
      part[axis] = p;
      all.append(p);
    }
    if (count > 1 && !plain) all.append(')');
    line = all.toString();
  }

  private void resize() {
    if (vertical()) {
      int lines = count() + (facing.get() ? 1 : 0);
      int w = count() > 0 ? textWidth("X: -1200  +") : 0;
      if (facing.get()) w = Math.max(w, textWidth("SW"));
      size(Math.max(w, textWidth("-")), linesHeight(Math.max(1, lines)));
    } else {
      size(Math.max(lineWidth(), textWidth("-")), lineHeight());
    }
  }

  /**
   * Width of the one-line layout. Room for every shown +/- and for the widest compass label is always kept, so the box
   * does not change size while you turn.
   */
  private int lineWidth() {
    int w = textWidth(line);
    if (trend.get()) w += count() * signWidth();
    if (facing.get()) w += (line.isEmpty() ? 0 : textWidth(" ")) + facingWidth();
    return w;
  }

  private boolean onRight() {
    Anchor a = anchor();
    return a == Anchor.TOP_RIGHT || a == Anchor.CENTER_RIGHT || a == Anchor.BOTTOM_RIGHT;
  }

  /** Width of the one-line text as drawn right now: only the signs and the compass label that are showing. */
  private int shownLineWidth(String facingText) {
    int w = textWidth(line);
    if (trend.get()) {
      for (int axis = 0; axis < 3; axis++) {
        int d = shownDir(axis);
        if (part[axis] != null && d != 0) w += textWidth(d > 0 ? "+" : "-");
      }
    }
    if (facing.get()) w += (line.isEmpty() ? 0 : textWidth(" ")) + textWidth(facingText);
    return w;
  }

  private int signWidth() { return Math.max(textWidth("+"), textWidth("-")); }

  private int facingWidth() {
    int w = 0;
    for (String c : COMPASS) w = Math.max(w, textWidth(c));
    return w;
  }

  private static int sign(double v) { return v > 0.35 ? 1 : v < -0.35 ? -1 : 0; }

  @Override protected boolean nothingToShow() { return count() == 0 && !facing.get(); }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (editor) { // the module only ticks while on: an editor preview follows the switches here
      build();
      resize();
    }
    boolean sample = editor && !live;
    String facingText = sample ? "N" : COMPASS[compass];
    int color = textColor.get();
    if (!vertical()) {
      // the box keeps room for every sign and the widest compass label; on the right side of the screen that spare
      // room goes on the left, so the text sits against the screen edge and grows to the left
      float end = onRight() ? Math.max(0, lineWidth() - shownLineWidth(facingText)) : 0;
      if (trend.get()) {
        for (int axis = 0; axis < 3; axis++) if (part[axis] != null) end = piece(part[axis], end, shownDir(axis));
        if (count() > 1 && !numbersOnly.get()) {
          text(")", end, 0, color);
          end += textWidth(")");
        }
      } else {
        text(line, end, 0, color);
        end += textWidth(line);
      }
      if (facing.get()) text(facingText, end + (line.isEmpty() ? 0 : textWidth(" ")), 0, color);
      return;
    }
    int step = lineStep(), row = 0;
    for (int axis = 0; axis < 3; axis++) {
      if (!shown(axis)) continue;
      axis(AXES[axis], shownValue(axis), shownDir(axis), step * row++);
    }
    if (facing.get()) text(facingText, 0, step * row, color);
  }

  /**
   * One number of the one-line layout, then its coloured + or - right after it (nothing when you face along that axis's
   * crossing direction); returns where the next piece starts. The text stays compact; the box keeps room for all of them.
   */
  private float piece(String s, float at, int dir) {
    text(s, at, 0, textColor.get());
    at += textWidth(s);
    if (dir == 0) return at;
    String sign = dir > 0 ? "+" : "-";
    text(sign, at, 0, dir > 0 ? UP : DOWN);
    return at + textWidth(sign);
  }

  private void axis(String name, int value, int dir, int yPos) {
    String s = numbersOnly.get() ? Integer.toString(value) : name + ": " + value;
    text(s, 0, yPos, textColor.get());
    if (trend.get() && dir != 0) text(dir > 0 ? "+" : "-", textWidth(s) + textWidth(" "), yPos, dir > 0 ? UP : DOWN);
  }
}
