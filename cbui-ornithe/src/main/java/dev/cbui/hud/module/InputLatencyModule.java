package dev.cbui.hud.module;

import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import java.util.Locale;

/**
 * Input Latency Monitor: the time from a click arriving at the game until the first picture drawn after the game acted on it is
 * handed to the screen. The mouse's own delay, the graphics card's queue and the monitor come on top and cannot be seen
 * from here, so it is an estimate, good for comparing settings.
 */
public final class InputLatencyModule extends ValueModule {
  private static final String AVERAGE = "Average", LAST = "Last click", WORST = "Slowest";
  /** The clicks looked back on. */
  private static final int KEPT = 20;
  /** A clock further away than this is not the mouse's (or the game stood still): the click counts from when it was read. */
  private static final long BELIEVED = 500_000_000L;

  private static final long[] TOOK = new long[KEPT];
  private static int clicks;
  private static long waiting;
  private static boolean on;

  private final Setting.Choice show = grouped("Display", add(Setting.tip(new Setting.Choice("Show", AVERAGE, AVERAGE, LAST, WORST),
      "Average and Slowest look at the last 20 clicks")));
  private int shown = -1;
  private String shownAs = "";

  public InputLatencyModule() {
    super("Input Latency Monitor", false, Anchor.TOP_RIGHT, -5, 49, "ms input", "12.3", new Range(100, 1, 15, GREEN, 35, RED));
  }

  /** An attack or use press in the world, while the game is handling that very mouse event. */
  public static void press() {
    if (!on || waiting != 0) return;
    waiting = System.nanoTime() - age();
  }

  /** How long ago the mouse sent the press being handled: the game looks at clicks 20 times a second, that wait is part of the delay. */
  private static long age() {
    long at = org.lwjgl.input.Mouse.getEventNanoseconds();
    if (!clockLooked) {
      clockLooked = true;
      try {
        clock = java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("org.lwjgl.sdl.SDLTimer"), "SDL_GetTicksNS",
            java.lang.invoke.MethodType.methodType(long.class));
      } catch (Throwable noSdl) {
        clock = null;
      }
    }
    try {
      // SDL stamps presses on a clock of its own; without SDL the wait is unknown and left out
      long wait = clock == null ? 0 : (long) clock.invokeExact() - at;
      return wait >= 0 && wait < BELIEVED ? wait : 0;
    } catch (Throwable error) {
      clock = null;
      return 0;
    }
  }

  private static java.lang.invoke.MethodHandle clock;
  private static boolean clockLooked;
  /** For checks: SDL's clock now, or -1 without SDL. */
  public static long clockNow() throws Throwable {
    age();
    return clock == null ? -1 : (long) clock.invokeExact();
  }

  /** A picture was handed to the screen. */
  public static void frame() {
    if (waiting == 0) return;
    long took = System.nanoTime() - waiting;
    waiting = 0;
    if (took >= 0 && took < 2_000_000_000L) TOOK[clicks++ % KEPT] = took;
  }

  @Override public void tick() {
    on = enabled() && !dev.cbui.input.InputTrack.replaying();
    if (mc.theWorld == null) clicks = 0;
    if (!on || clicks == 0) {
      shown = -1;
      noValue("--");
      return;
    }
    String as = show.get();
    if (shown == clicks && as.equals(shownAs)) return;
    shown = clicks;
    shownAs = as;
    int n = Math.min(clicks, KEPT);
    long sum = 0, most = 0;
    for (int i = 0; i < n; i++) {
      sum += TOOK[i];
      most = Math.max(most, TOOK[i]);
    }
    double ms = (LAST.equals(as) ? TOOK[(clicks - 1) % KEPT] : WORST.equals(as) ? most : sum / n) / 1e6;
    value(ms, String.format(Locale.ROOT, "%.1f", ms));
  }
}
