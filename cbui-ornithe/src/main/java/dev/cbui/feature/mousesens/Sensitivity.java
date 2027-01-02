package dev.cbui.feature.mousesens;

/** The game's sensitivity (0 to 1, shown as 0% to 200%) against centimetres for a full turn. */
public final class Sensitivity {
  private static final double CM_PER_INCH = 2.54, TURN = 360;

  private Sensitivity() {}

  /** Degrees the camera turns for one count of the mouse, as the game works it out. */
  static double degrees(double sensitivity) {
    double f = sensitivity * 0.6 + 0.2;
    return f * f * f * 8 * 0.15;
  }

  public static double cm(double sensitivity, double dpi) {
    return TURN / degrees(sensitivity) / dpi * CM_PER_INCH;
  }

  /** What a mouse is set to before anyone says so. */
  public static final float DPI = 800;

  /**
   * The mouse's DPI from the two cards that ask for it: {@code last} is what both had (NaN at the start). The one that changed
   * counts; when both did (a profile, or values from before they were one), {@code first} does unless it was never set.
   */
  public static float shared(float last, float first, float second) {
    if (first == second) return first;
    boolean a = first != last, b = second != last;
    if (a && b) return first == DPI ? second : first;
    return a ? first : second;
  }

  public static float of(double cm, double dpi) {
    double degrees = TURN * CM_PER_INCH / (cm * dpi);
    double value = (Math.cbrt(degrees / (8 * 0.15)) - 0.2) / 0.6;
    return (float) Math.max(0, Math.min(1, value));
  }
}
