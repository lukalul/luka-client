package dev.cbui.feature.serverfeatures;

/**
 * How fast the server runs, worked out from its time packets: a server sends the world's age every 20 ticks, so the age that
 * passed divided by the time that passed is its ticks per second. While packets stay out, the time without them counts too,
 * so a server that hangs shows a falling number at once. Packets arrive on the network thread, the HUD asks on the game's.
 */
public final class TickRate {
  private static final int KEPT = 64;
  /** A server on time sends every 1,000 ms; later than this is a server (or a connection) standing still. */
  private static final long LATE = 1_500_000_000L, NORMAL = 1_000_000_000L;
  public static final double FULL = 20;

  private static final long[] AGE = new long[KEPT], AT = new long[KEPT];
  private static int count;

  private TickRate() {}

  public static synchronized void packet(long worldAge, long now) {
    if (count > 0) {
      int last = (count - 1) % KEPT;
      long ticks = worldAge - AGE[last];
      // another world, or a server that sets its clock: start over
      if (ticks < 0 || ticks > 20 * 60) count = 0;
      else if (ticks == 0) return;
    }
    AGE[count % KEPT] = worldAge;
    AT[count % KEPT] = now;
    count++;
    if (count >= 2 * KEPT) count -= KEPT;
  }

  public static synchronized void clear() {
    count = 0;
  }

  /** Ticks per second over the last {@code seconds}, 20 at most; NaN while too little is known. */
  public static synchronized double rate(int seconds, long now) {
    if (count < 3) return Double.NaN;
    int newest = count - 1, oldest = newest;
    long from = now - seconds * NORMAL;
    while (oldest > 0 && newest - oldest < KEPT - 1 && (AT[(oldest - 1) % KEPT] >= from || newest - oldest < 2)) oldest--;
    long ticks = AGE[newest % KEPT] - AGE[oldest % KEPT], time = AT[newest % KEPT] - AT[oldest % KEPT];
    long silent = now - AT[newest % KEPT];
    if (silent > LATE) time += silent - NORMAL;
    return time <= 0 ? Double.NaN : Math.min(FULL, ticks * 1e9 / time);
  }
}
