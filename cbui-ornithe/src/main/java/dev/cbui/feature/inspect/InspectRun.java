package dev.cbui.feature.inspect;

/**
 * The timing and shown pose of one inspect move. Times are in ms. A pose is eleven values: the ten of
 * {@link InspectMove#sample} plus the entry, how far the arm is still out of view (1 = out, 0 = in place).
 */
public final class InspectRun {
  private static final double RESTART_MS = 120.0;
  private static final double CANCEL_MS = 150.0;
  private static final double HIT_MS = 60.0;
  private static final double ENTRY_MS = 180.0;

  private boolean active;
  private InspectMove move;
  private double start;
  private float speed;
  private int leaveKind; // 0 none, 1 cancel, 2 hit
  private double leaveStart;
  private double leaveDuration;
  private double frozenTime;
  private boolean blending;
  private double blendStart;
  private double blendDuration;
  private float entryFrom;
  private float entryBegin;

  private final float[] x0 = new float[10];
  private final float[] v0 = new float[10];
  private final float[] target = new float[10];
  private final float[] next = new float[10];
  private final float[] p0 = new float[11];
  private final float[] p1 = new float[11];

  /** Starts {@code move} at {@code now}; false only for a null move. */
  public boolean press(double now, InspectMove move, float speed) {
    if (move == null) return false;
    boolean carry = running(now) && ((this.move.kind() == InspectKind.HANDS) == (move.kind() == InspectKind.HANDS));
    if (carry) capture(now);
    active = true;
    this.move = move;
    start = now;
    this.speed = speed;
    leaveKind = 0;
    leaveStart = 0;
    leaveDuration = 0;
    frozenTime = 0;
    if (carry) {
      float again = move.again();
      start = now - again / speed;
      entryBegin = again;
      move.sample(again + speed, next);
      move.sample(again, target);
      startBlend(now, RESTART_MS);
      for (int i = 0; i < 10; i++) v0[i] -= next[i] - target[i];
    } else {
      blending = false;
      entryFrom = 1F;
      entryBegin = 0F;
    }
    return true;
  }

  /** Leaves towards the rest pose in 150 ms. */
  public void cancel(double now) {
    if (!active || leaveKind != 0) return;
    if (!running(now)) {
      stop();
      return;
    }
    capture(now);
    leaveKind = 1;
    leaveStart = now;
    leaveDuration = CANCEL_MS;
    frozenTime = (now - start) * speed;
    move.sample(0F, target);
    startBlend(now, CANCEL_MS);
  }

  /** Leaves towards the rest pose in 60 ms. */
  public void hit(double now) {
    if (!active || leaveKind == 2) return;
    if (leaveKind == 1) {
      if (leaveStart + leaveDuration - now <= HIT_MS) return;
      capture(now);
      leaveKind = 2;
      leaveStart = now;
      leaveDuration = HIT_MS;
      move.sample(0F, target);
      startBlend(now, HIT_MS);
      return;
    }
    if (!running(now)) {
      stop();
      return;
    }
    capture(now);
    leaveKind = 2;
    leaveStart = now;
    leaveDuration = HIT_MS;
    frozenTime = (now - start) * speed;
    move.sample(0F, target);
    startBlend(now, HIT_MS);
  }

  /** Ends it at once. */
  public void stop() {
    active = false;
    move = null;
    start = 0;
    speed = 0;
    leaveKind = 0;
    leaveStart = 0;
    leaveDuration = 0;
    frozenTime = 0;
    blending = false;
    blendStart = 0;
    blendDuration = 0;
    entryFrom = 0F;
  }

  public boolean running(double now) {
    if (!active) return false;
    if (leaveKind != 0) return now < leaveStart + leaveDuration;
    return (now - start) * speed < move.length();
  }

  /** ms into the move with speed applied; stands still while leaving. */
  public double time(double now) {
    if (!active) return 0;
    if (leaveKind != 0) return frozenTime;
    return (now - start) * speed;
  }

  public InspectMove move() {
    return move;
  }

  /** The pose shown at {@code now}. */
  public void pose(double now, float[] out) {
    if (!active) {
      for (int i = 0; i < 11; i++) out[i] = 0F;
      return;
    }
    double ms;
    if (leaveKind != 0) {
      move.sample(0F, target);
      ms = frozenTime;
    } else {
      ms = (now - start) * speed;
      move.sample((float) ms, target);
    }
    if (blending) {
      double u = (now - blendStart) / blendDuration;
      if (u < 0) u = 0;
      if (u > 1) u = 1;
      double u2 = u * u, u3 = u2 * u;
      double h00 = 2 * u3 - 3 * u2 + 1;
      double h10 = u3 - 2 * u2 + u;
      for (int i = 0; i < 10; i++) {
        out[i] = (float) (target[i] + x0[i] * h00 + v0[i] * blendDuration * h10);
      }
      if (leaveKind != 0) {
        out[10] = (float) (entryFrom + (1.0 - entryFrom) * smoothstep(u));
      } else {
        out[10] = entryAt(ms);
      }
    } else {
      for (int i = 0; i < 10; i++) out[i] = target[i];
      out[10] = entryAt(ms);
    }
  }

  /** The undisturbed move: sample plus the entry in the first and last 180 ms. */
  public static void plain(InspectMove move, float ms, float[] out) {
    move.sample(ms, out);
    double length = move.length();
    double e;
    if (ms < ENTRY_MS) e = 1.0 - smoothstep(ms / ENTRY_MS);
    else if (ms > length - ENTRY_MS) e = smoothstep((ms - (length - ENTRY_MS)) / ENTRY_MS);
    else e = 0;
    out[10] = (float) e;
  }

  /** How far the normal empty hand has sunk while the two bare hands are at height {@code y}. */
  public static float lower(float y) {
    float q = (y - 0.18F) / 0.39F;
    if (q < 0F) q = 0F;
    if (q > 1F) q = 1F;
    float r = 1F - q;
    return 1F - r * r;
  }

  private void capture(double now) {
    pose(now, p0);
    pose(now + 1.0, p1);
  }

  private void startBlend(double now, double duration) {
    blending = true;
    blendStart = now;
    blendDuration = duration;
    for (int i = 0; i < 10; i++) {
      float x = p0[i] - target[i];
      if (i == 3 || i == 4 || i == 5 || i == 9) x -= 360F * Math.round(x / 360F);
      x0[i] = x;
      v0[i] = p1[i] - p0[i];
    }
    entryFrom = p0[10];
  }

  private float entryAt(double ms) {
    double in = (ms - entryBegin) / ENTRY_MS;
    if (in < 1) return (float) (entryFrom * (1.0 - smoothstep(in)));
    double length = move.length();
    if (ms > length - ENTRY_MS) return (float) smoothstep((ms - (length - ENTRY_MS)) / ENTRY_MS);
    return 0F;
  }

  private static double smoothstep(double t) {
    if (t <= 0) return 0;
    if (t >= 1) return 1;
    return t * t * (3 - 2 * t);
  }
}
