package dev.cbui;

import dev.cbui.config.Borderless;
import java.util.Arrays;

/** {@link Borderless#place}: where a fullscreen window has to stand. */
final class WindowPlaceChecks {
  private WindowPlaceChecks() {}

  private static void is(int[] want, int[] got, String what) {
    if (!Arrays.equals(want, got)) throw new AssertionError("window place: " + what + ": " + Arrays.toString(got));
  }

  static void run() {
    int[] main = {0, 0, 1920, 1080}, left = {-1920, 0, 0, 1080};
    int[] tall = {0, -1, 1920, 1081}, exact = {0, 0, 1920, 1080};
    is(tall, Borderless.place(main, new int[] {525, 245, 2445, 1325}, true), "fullscreen size at the old place");
    is(exact, Borderless.place(main, new int[] {525, 245, 2445, 1325}, false), "the same without the extra pixel");
    is(tall, Borderless.place(main, new int[] {0, 0, 1920, 1080}, true), "the exact size gets its extra pixel");
    is(null, Borderless.place(main, new int[] {0, -1, 1920, 1080}, true), "already right");
    is(null, Borderless.place(main, new int[] {0, 0, 1920, 1080}, false), "already right, exact");
    is(tall, Borderless.place(main, new int[] {525, 245, 1395, 764}, true), "still the size of the small window");
    is(new int[] {-1920, -1, 1920, 1081}, Borderless.place(left, new int[] {-1395, 245, 525, 1325}, true), "a screen left of the main one");
  }
}
