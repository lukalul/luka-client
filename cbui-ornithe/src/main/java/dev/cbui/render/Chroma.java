package dev.cbui.render;

/**
 * The moving rainbow of the HUD, the Block Overlay, the Hitboxes and the Crosshair, in one place: a style says how the
 * colour runs over what is drawn, a period how long one round takes. Follows a replay's shown moment ({@link ReplayClock}).
 */
public final class Chroma {
  /** Fade: one colour at a time. Pulse keeps the chosen colour and lets it glow up and down. The rest run along the shape. */
  public static final String[] STYLES = {"Fade", "Across", "Down", "Diagonal", "Wave", "Pulse"};
  public static final String HINT = "Fade: one colour at a time. Across, Down, Diagonal: a rainbow running along. Wave: colours swing back and forth. Pulse: your own colour, brighter and darker";

  /** The colour at a point of the shape. */
  public interface Paint {
    int at(float x, float y);
  }

  private Chroma() {}

  /** Whether letters beside each other differ, so text has to be drawn letter by letter. */
  public static boolean byLetter(String style) {
    return "Across".equals(style) || "Diagonal".equals(style) || "Wave".equals(style);
  }

  /**
   * The colour now at ({@code x}, {@code y}), in HUD pixels; keeps the alpha of {@code argb} (none counts as solid).
   *
   * @param period milliseconds for one round through the colours
   */
  public static int color(String style, float period, int argb, float x, float y, float saturation) {
    double turn = (ReplayClock.hudMillis() % 1000000L) / (double) period;
    int alpha = argb >>> 24 == 0 ? 0xFF : argb >>> 24;
    if ("Pulse".equals(style)) {
      double f = 0.7 + 0.3 * Math.cos(turn * 2 * Math.PI * 2);
      return alpha << 24 | (int) ((argb >> 16 & 255) * f) << 16 | (int) ((argb >> 8 & 255) * f) << 8 | (int) ((argb & 255) * f);
    }
    double hue;
    if ("Across".equals(style)) hue = turn - x * 0.010;
    else if ("Down".equals(style)) hue = turn - y * 0.016;
    else if ("Diagonal".equals(style)) hue = turn - (x + y) * 0.009;
    else if ("Wave".equals(style)) hue = turn * 0.35 + 0.17 * Math.sin(x * 0.075 + y * 0.03 - turn * 2 * Math.PI);
    else hue = turn + (x + y) * 0.004;
    hue -= Math.floor(hue);
    return alpha << 24 | java.awt.Color.HSBtoRGB((float) hue, saturation, 1f) & 0xFFFFFF;
  }
}
