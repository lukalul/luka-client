package dev.cbui.render;

import java.lang.reflect.Method;

/**
 * The HUD's clock (2026-12-02). In a SubFrame replay (watched or rendered to video) the HUD follows the replay: chroma
 * colours and blinking run on the shown moment (SubFrameMod.replayMillis), the Clock box shows when that moment was
 * recorded (SubFrameMod.replayWallMillis). On the wall clock they ran at the speed the replay happened to be drawn, so
 * rendered videos and paused or jumping replays showed them racing and flickering. Outside replays: the wall clock.
 */
public final class ReplayClock {
  private static Method replayMillis, replayWallMillis;
  private static boolean looked;

  private ReplayClock() {
  }

  private static void look() {
    if (looked) return;
    looked = true;
    try {
      Class<?> mod = Class.forName("dev.subframe.SubFrameMod");
      replayMillis = mod.getMethod("replayMillis");
      replayWallMillis = mod.getMethod("replayWallMillis");
    } catch (Throwable noSubFrame) {
      replayMillis = replayWallMillis = null;
    }
  }

  private static long call(Method m) {
    if (m == null) return -1;
    try { return (Long) m.invoke(null); } catch (Throwable e) { return -1; }
  }

  /** Milliseconds for animations (chroma, blinking): the replay's shown moment in a replay, else the wall clock. */
  public static long hudMillis() {
    look();
    long t = call(replayMillis);
    return t >= 0 ? t : System.currentTimeMillis();
  }

  /** The date and time to show (Clock box): when the shown replay moment was recorded, else now. */
  public static long wallMillis() {
    look();
    long t = call(replayWallMillis);
    return t >= 0 ? t : System.currentTimeMillis();
  }
}
