package dev.cbui.feature.crosshair;

/** The restyled plain crosshair stays on whole pixels and in the middle, at every window size and GUI scale. */
public final class CrosshairChecks {
  private CrosshairChecks() {}

  public static void run() {
    for (int screen : new int[] {854, 480, 1280, 720, 1366, 768, 1440, 900, 1920, 1080, 1919, 1079, 2560, 3440, 3840, 2160}) {
      for (int pixel = 1; pixel <= 8; pixel++) {
        int middle = CrosshairShapes.iconStart(screen, pixel) + 7 * pixel;
        int off = 2 * middle + pixel - screen; // twice the distance of the middle pixel's centre from the screen's
        int want = (screen - pixel) % 2 == 0 ? 0 : -1;
        if (off != want) throw new AssertionError("crosshair off centre: screen " + screen + ", pixel " + pixel + ", twice off " + off);
      }
    }
    float[][] sizes = {{0.5f, 1}, {1, 1}, {1.5f, 2}, {2, 2}, {2.5f, 3}, {6, 6}, {0, 1}};
    for (float[] s : sizes) {
      if (CrosshairShapes.wholePixels(s[0]) != (int) s[1]) throw new AssertionError("crosshair size " + s[0]);
    }
  }
}
