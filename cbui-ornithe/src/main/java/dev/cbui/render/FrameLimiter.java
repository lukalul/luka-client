package dev.cbui.render;

import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.opengl.Display;

/**
 * The FPS cap (luka's own code). Instead of the window library's sleep, every frame gets a fixed slot on a schedule:
 * sleep until shortly before the slot ends, then wait out the rest in a short spin, so frames come at even intervals. The
 * spin is only as long as the sleeps have recently overshot (measured, 0.2..2 ms). A frame more than one slot late starts
 * the schedule over instead of rushing the next frames. The cap value itself still comes from the game and luka's caps.
 *
 * <p>Rig counters: every frame's loop time (cap on or off, either limiter) goes into a ring; {@link #stats()} summarises it.
 */
public final class FrameLimiter {
  private static long next;
  private static int lastFps;
  private static final long[] OVERSHOOT = new long[32];
  private static int overshootAt;
  private static long margin = 1_200_000L;

  private static final long[] FRAMES = new long[1 << 16];
  private static int frameCount;
  private static long lastFrame;
  private static long spinNanos;

  private FrameLimiter() {}

  /** Replaces Display.sync(fps) at the end of the game loop. */
  public static void sync(int fps) {
    if (!dev.cbui.config.GlobalOptions.preciseFpsCap || fps <= 0 || fps > 1000) {
      next = 0;
      Display.sync(fps);
    } else {
      waitForSlot(fps);
    }
    record();
  }

  private static void waitForSlot(int fps) {
    long period = 1_000_000_000L / fps;
    long now = System.nanoTime();
    if (fps != lastFps || next == 0) {
      lastFps = fps;
      next = now;
    }
    next += period;
    if (now >= next) {
      if (now - next > period) next = now; // more than a slot late: start the schedule over
      return;
    }
    while (true) {
      long remaining = next - System.nanoTime();
      if (remaining <= 0) return;
      if (remaining > margin) {
        long sleep = remaining - margin;
        long before = System.nanoTime();
        LockSupport.parkNanos(sleep);
        noteOvershoot(System.nanoTime() - before - sleep);
      } else {
        long spinStart = System.nanoTime();
        while (next - System.nanoTime() > 0) Thread.yield();
        spinNanos += System.nanoTime() - spinStart;
        return;
      }
    }
  }

  private static void noteOvershoot(long over) {
    OVERSHOOT[overshootAt++ & 31] = Math.max(0, over);
    long worst = 0;
    for (long o : OVERSHOOT) worst = Math.max(worst, o);
    margin = Math.max(200_000L, Math.min(2_000_000L, worst + 100_000L));
  }

  private static void record() {
    long now = System.nanoTime();
    if (lastFrame != 0 && frameCount < FRAMES.length) FRAMES[frameCount++] = now - lastFrame;
    lastFrame = now;
  }

  /** Rig: clears the frame ring. */
  public static String reset() {
    frameCount = 0;
    lastFrame = 0;
    spinNanos = 0;
    return "reset";
  }

  /** Rig: frames, average / p50 / p99 / p99.9 / max loop time and its spread (ms), share of time spinning. */
  public static String stats() {
    int n = frameCount;
    if (n == 0) return "frames=0";
    long[] d = Arrays.copyOf(FRAMES, n);
    long sum = 0;
    for (long v : d) sum += v;
    double avg = sum / (double) n;
    double var = 0;
    for (long v : d) var += (v - avg) * (v - avg);
    Arrays.sort(d);
    int over1 = 0;
    for (long v : d) if (v > avg + 1_000_000L) over1++;
    return String.format(java.util.Locale.ROOT,
        "frames=%d avg=%.3f p50=%.3f p01=%.3f p99=%.3f p999=%.3f max=%.3f sd=%.3f over1ms=%d spin=%.1f%% margin=%.2f precise=%s", n,
        avg / 1e6, d[n / 2] / 1e6, d[n / 100] / 1e6, d[Math.min(n - 1, n * 99 / 100)] / 1e6, d[Math.min(n - 1, n * 999 / 1000)] / 1e6,
        d[n - 1] / 1e6, Math.sqrt(var / n) / 1e6, over1, 100.0 * spinNanos / sum, margin / 1e6, dev.cbui.config.GlobalOptions.preciseFpsCap);
  }
}
