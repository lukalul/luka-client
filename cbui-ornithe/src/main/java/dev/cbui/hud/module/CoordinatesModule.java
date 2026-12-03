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
 */
public final class CoordinatesModule extends AbstractHudModule {
  private static final String[] COMPASS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
  private static final int UP = 0xFF55FF55, DOWN = 0xFFFF6666;

  private final Setting.Choice layout = grouped("Display", add(Setting.tip(new Setting.Choice("Layout", "Horizontal", "Horizontal", "Vertical"), "One line (x, y, z), or three stacked lines")));
  private final Setting.Toggle facing = grouped("Display", add(new Setting.Toggle("Show facing", true, "Compass direction (e.g. NE): its own line when vertical, at the end of the line when horizontal")));
  private final Setting.Toggle trend = grouped("Display", add(new Setting.Toggle("Show +/- trend", true, "Whether each number goes up or down as you walk forward (Y: as you look up or down)")));

  private static final String SAMPLE = "(-1200, 64, 1200)";
  private int x, y, z;
  private int dirX, dirY, dirZ; // -1, 0, +1
  private int compass;
  /** One-line layout: the whole line and its three pieces ("(x", ", y", ", z"); the editor sample until a player is seen. */
  private String line = SAMPLE, partX = "(-1200", partY = ", 64", partZ = ", 1200";
  private int builtX, builtY, builtZ;
  private boolean live;

  public CoordinatesModule() { super("Coordinates", false, Anchor.TOP_LEFT, 5, 27, 90, 11); }

  private boolean vertical() { return "Vertical".equals(layout.get()); }

  @Override public void tick() {
    if (mc.thePlayer != null) {
      x = MathHelper.floor_double(mc.thePlayer.posX);
      y = MathHelper.floor_double(mc.thePlayer.getEntityBoundingBox().minY);
      z = MathHelper.floor_double(mc.thePlayer.posZ);
      double yaw = Math.toRadians(mc.thePlayer.rotationYaw), pitch = Math.toRadians(mc.thePlayer.rotationPitch);
      double fx = -Math.sin(yaw) * Math.cos(pitch), fz = Math.cos(yaw) * Math.cos(pitch), fy = -Math.sin(pitch);
      dirX = sign(fx);
      dirZ = sign(fz);
      dirY = sign(fy);
      double deg = (MathHelper.wrapAngleTo180_double(mc.thePlayer.rotationYaw) + 180 + 22.5) % 360;
      compass = (int) (deg / 45) % 8;
      if (!live || x != builtX || y != builtY || z != builtZ) {
        live = true;
        builtX = x;
        builtY = y;
        builtZ = z;
        partX = "(" + x;
        partY = ", " + y;
        partZ = ", " + z;
        line = partX + partY + partZ + ")";
      }
    }
    resize();
  }

  private void resize() {
    size(vertical() ? Math.max(textWidth("X: -1200  +"), facing.get() ? textWidth("SW") : 0) : lineWidth(),
        vertical() ? linesHeight(facing.get() ? 4 : 3) : lineHeight());
  }

  /**
   * Width of the one-line layout. Room for all three +/- and for the widest compass label is always kept, so the box does
   * not change size while you turn.
   */
  private int lineWidth() {
    int w = textWidth(line);
    if (trend.get()) w += 3 * signWidth();
    if (facing.get()) w += textWidth(" ") + facingWidth();
    return w;
  }

  private int signWidth() { return Math.max(textWidth("+"), textWidth("-")); }

  private int facingWidth() {
    int w = 0;
    for (String c : COMPASS) w = Math.max(w, textWidth(c));
    return w;
  }

  private static int sign(double v) { return v > 0.35 ? 1 : v < -0.35 ? -1 : 0; }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (editor) resize(); // the module only ticks while on: an editor preview follows the switches here
    if (!vertical()) {
      boolean sample = editor && !live; // same sample as the vertical layout: X +, Y level, Z -, facing N
      int color = textColor.get();
      float end;
      if (trend.get()) {
        end = piece(partZ, piece(partY, piece(partX, 0, sample ? 1 : dirX), sample ? 0 : dirY), sample ? -1 : dirZ);
        text(")", end, 0, color);
        end += textWidth(")");
      } else {
        text(line, 0, 0, color);
        end = textWidth(line);
      }
      if (facing.get()) text(sample ? "N" : COMPASS[compass], end + textWidth(" "), 0, color);
      return;
    }
    int step = lineStep();
    axis("X", editor ? -1200 : x, editor ? 1 : dirX, 0);
    axis("Y", editor ? 64 : y, editor ? 0 : dirY, step);
    axis("Z", editor ? 1200 : z, editor ? -1 : dirZ, step * 2);
    if (facing.get()) text(editor ? "N" : COMPASS[compass], 0, step * 3, textColor.get());
  }

  /**
   * One number of the one-line layout, then its coloured + or - right after it (nothing when you face along that axis's
   * crossing direction); returns where the next piece starts. The text stays compact; the box keeps room for all three.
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
    String s = name + ": " + value;
    text(s, 0, yPos, textColor.get());
    if (trend.get() && dir != 0) text(dir > 0 ? "+" : "-", textWidth(s) + textWidth(" "), yPos, dir > 0 ? UP : DOWN);
  }
}
