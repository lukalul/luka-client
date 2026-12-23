package dev.cbui.feature.pings;

/** At most {@code most} pings in any stretch of {@code window} ms: a quick burst, then a wait. */
public final class PingLimit {
  private final long window;
  private final long[] at;
  private int count;

  public PingLimit(int most, long window) {
    this.window = window;
    at = new long[most];
  }

  /** How many ms until the next one may go out; 0: now. */
  public long left(long now) {
    if (count < at.length) return 0;
    long oldest = at[count % at.length];
    if (now < oldest) return 0; // the PC's clock was set back
    return Math.max(0, oldest + window - now);
  }

  /** Counts one if it may go out now. */
  public boolean take(long now) {
    if (left(now) > 0) return false;
    at[count % at.length] = now;
    count++;
    if (count >= 2 * at.length) count -= at.length;
    return true;
  }
}
