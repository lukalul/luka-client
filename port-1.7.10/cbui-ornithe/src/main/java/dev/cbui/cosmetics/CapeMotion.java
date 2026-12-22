package dev.cbui.cosmetics;

/**
 * How one wearer's cape moves. The cape is a sheet that carries a wave: what the shoulders do now reaches the rows below
 * later, and softer the nearer they are to the hem. Each game tick turns the shoulders' movement into a pull (back, side, down)
 * and a direction, both followed by a quick and a slow spring; row s of the sheet reads those springs s * DELAY ticks ago.
 * A frame only blends the last three ticks smoothly, so the shape depends on the moment shown and not on the frame rate.
 * No game types here: {@link CapeSheet} turns the rows into a mesh and {@link CapeLayer} draws it. Render thread only.
 */
public final class CapeMotion {
  /** Rows of the sheet, and the lines between them. One row is one sixteenth of a block. */
  public static final int ROWS = 16, LINES = ROWS + 1;

  // what a line is pulled by: backwards, sideways (towards the left arm), downwards, and how much the sheet turns about its length
  static final int BACK = 0, SIDE = 1, DOWN = 2, TWIST = 3, KINDS = 4;
  /** After the lines in a key: the strength of the wind and the place of the running ripple. */
  static final int WIND = LINES * KINDS, PHASE = WIND + 1, KEY = PHASE + 1;

  /** Ticks a movement needs from the neck to the hem. */
  private static final float DELAY = 3.2f;
  /** Ticks after a break (not drawn, far away) that are played one by one; more start afresh. */
  private static final int CATCH_UP = 10;
  /** Blocks in one tick that only a teleport makes: across, and up or down. */
  private static final float JUMP_ACROSS = 3, JUMP_DOWN = 5;
  /** How far the cape stands off the back when nothing moves. */
  static final float REST = 0.09f;
  /** The ripple's phase goes back by this when it grows large: a whole number of turns for every ripple of the sheet. */
  static final float TURNS = (float) (Math.PI * 2 * 10);

  // springs: back, side, down, heading, wind
  private static final int HEADING = 3, GUST = 4, SPRINGS = 5;
  private static final int PAST = 8;
  private final float[] want = new float[SPRINGS];
  private final float[] quick = new float[SPRINGS], quickSpeed = new float[SPRINGS];
  private final float[] slow = new float[SPRINGS], slowSpeed = new float[SPRINGS];
  /** The springs of the last ticks: a ring of quick and slow values. */
  private final float[] past = new float[PAST * SPRINGS * 2];
  private int newest;
  private float heading, phase;

  /** The rows as they were at the last three ticks, newest first at {@code latest}. */
  private final float[][] keys = new float[3][KEY];
  private int latest;

  private boolean started;
  private int lastTick;
  private double lastX, lastY, lastZ;
  private float lastYaw;

  /** Which wearer this is for, and when it was last asked for (CapeFlow's pool). */
  int id, stamp;
  int identity;

  /** Forgets everything: the next update starts from the shape the movement of that moment gives. */
  public void reset() {
    started = false;
  }

  /**
   * Brings the cape to this tick. Position and yaw (degrees) are the ones of the last tick and of this one; calling it again
   * in the same tick changes nothing.
   */
  public void update(int tick, double fromX, double fromY, double fromZ, double x, double y, double z, float fromYaw, float yaw,
      boolean sneaking, boolean riding) {
    int passed = tick - lastTick;
    if (started && passed == 0) return;
    float mx = (float) (x - fromX), my = (float) (y - fromY), mz = (float) (z - fromZ);
    boolean jump = far(mx, my, mz);
    if (!started || passed < 0 || passed > CATCH_UP || jump
        || far((float) (fromX - lastX) / passed, (float) (fromY - lastY) / passed, (float) (fromZ - lastZ) / passed)) {
      if (jump || !(mx * mx + my * my + mz * mz < 1e6f)) mx = my = mz = 0;
      settle(mx, my, mz, yaw, sneaking, riding);
    } else {
      // ticks no frame was drawn in: spread what happened in them evenly
      int unseen = passed - 1;
      if (unseen > 0) {
        float part = 1f / unseen, turn = wrap(fromYaw - lastYaw) * part;
        float ax = (float) (fromX - lastX) * part, ay = (float) (fromY - lastY) * part, az = (float) (fromZ - lastZ) * part;
        for (int i = 1; i <= unseen; i++) step(ax, ay, az, lastYaw + turn * i, turn, sneaking, riding);
      }
      step(mx, my, mz, yaw, wrap(yaw - fromYaw), sneaking, riding);
    }
    started = true;
    lastTick = tick;
    lastX = x;
    lastY = y;
    lastZ = z;
    lastYaw = yaw;
  }

  private static boolean far(float x, float y, float z) {
    return !(x * x + z * z < JUMP_ACROSS * JUMP_ACROSS && Math.abs(y) < JUMP_DOWN);
  }

  private static float wrap(float degrees) {
    degrees %= 360;
    return degrees >= 180 ? degrees - 360 : degrees < -180 ? degrees + 360 : degrees;
  }

  /** The shape this movement has once it lasted a while. */
  private void settle(float mx, float my, float mz, float yaw, boolean sneaking, boolean riding) {
    heading = 0;
    phase = 0;
    pull(mx, my, mz, yaw, 0, sneaking, riding);
    for (int i = 0; i < SPRINGS; i++) {
      quick[i] = slow[i] = want[i];
      quickSpeed[i] = slowSpeed[i] = 0;
    }
    for (int i = 0; i < PAST; i++) remember();
    for (int i = 0; i < 3; i++) key();
  }

  private void step(float mx, float my, float mz, float yaw, float turn, boolean sneaking, boolean riding) {
    heading += turn * (float) (Math.PI / 180);
    if (Math.abs(heading) > 50) {
      // only differences of headings matter: keep the numbers small
      float back = heading;
      heading = 0;
      quick[HEADING] -= back;
      slow[HEADING] -= back;
      for (int i = 0; i < PAST; i++) {
        past[(i * 2) * SPRINGS + HEADING] -= back;
        past[(i * 2 + 1) * SPRINGS + HEADING] -= back;
      }
    }
    pull(mx, my, mz, yaw, turn * (float) (Math.PI / 180), sneaking, riding);
    follow(quick, quickSpeed, 0.80f, 0.85f);
    follow(slow, slowSpeed, 0.44f, 0.50f);
    remember();
    phase += (float) (Math.PI * 2 / 20) * (0.35f + 2.1f * quick[GUST]);
    if (phase > TURNS * 2) {
      phase -= TURNS;
      for (float[] key : keys) key[PHASE] -= TURNS;
    }
    key();
  }

  /** The pull on the cloth in the wearer's own directions: the air it moves through, its weight, and turning. */
  private void pull(float mx, float my, float mz, float yaw, float turn, boolean sneaking, boolean riding) {
    float r = yaw * (float) (Math.PI / 180), sin = (float) Math.sin(r), cos = (float) Math.cos(r);
    float ahead = mz * cos - mx * sin, right = -mx * cos - mz * sin;
    float speed = (float) Math.sqrt(ahead * ahead + right * right);
    // grows with the square of the speed, less so at speeds no one walks
    float drag = 23 * speed / (1 + 4 * speed * speed);
    float up = Math.max(-1.2f, Math.min(0.6f, my));
    float lift = -3.2f * up * Math.abs(up);
    float spin = Math.min(0.75f, Math.abs(turn) * 1.5f);
    float back = drag * ahead;
    if (back < 0) back *= 0.5f;
    if (lift > 0) back += 0.45f * Math.min(1, lift);
    want[BACK] = back + spin + (sneaking ? 0.55f : 0) + (riding ? 0.3f : 0);
    want[SIDE] = 0.5f * drag * right;
    want[DOWN] = Math.max(-0.4f, 1 - lift);
    want[HEADING] = heading;
    want[GUST] = Math.min(1, (drag * speed + spin + 0.6f * Math.abs(lift)) / 1.5f);
  }

  /** One tick of springs after {@code want}: {@code pace} is their frequency times the tick, {@code damping} 1 does not swing past. */
  private void follow(float[] at, float[] speed, float pace, float damping) {
    float pull = pace * pace, hold = 1 / (1 + 2 * damping * pace);
    for (int i = 0; i < SPRINGS; i++) {
      speed[i] = (speed[i] + pull * (want[i] - at[i])) * hold;
      at[i] += speed[i];
    }
  }

  private void remember() {
    newest = (newest + 1) % PAST;
    System.arraycopy(quick, 0, past, newest * 2 * SPRINGS, SPRINGS);
    System.arraycopy(slow, 0, past, (newest * 2 + 1) * SPRINGS, SPRINGS);
  }

  /** Spring {@code i} for a line at {@code s} (0 neck, 1 hem), {@code ago} ticks back. */
  private float past(int i, float s, float ago) {
    int whole = (int) ago;
    float part = ago - whole;
    int a = ((newest - whole + PAST) % PAST) * 2 * SPRINGS + i, b = ((newest - whole - 1 + PAST) % PAST) * 2 * SPRINGS + i;
    float q = past[a] + (past[b] - past[a]) * part;
    float w = past[a + SPRINGS] + (past[b + SPRINGS] - past[a + SPRINGS]) * part;
    return q + (w - q) * s;
  }

  /** Works out what pulls on every line at this tick. */
  private void key() {
    latest = (latest + 1) % 3;
    float[] key = keys[latest];
    for (int i = 0; i < LINES; i++) {
      float s = i / (float) ROWS, ago = s * DELAY;
      // the wind fills the upper part most, the hem hangs from it
      float back = REST + 0.05f * s + past(BACK, s, ago) * (1.2f - 0.4f * s), side = past(SIDE, s, ago), down = past(DOWN, s, ago);
      // the cloth still points where the back was a moment ago; near the neck it is held
      float held = Math.min(1, s * 2.5f);
      float off = 0.85f * held * (past(HEADING, s, ago) - heading);
      float cos = 1 / (float) Math.sqrt(1 + off * off), sin = off * cos;
      float late = 0.85f * held * (past(HEADING, s, ago + 1.3f) - heading);
      int at = i * KINDS;
      key[at + BACK] = back * cos - side * sin;
      key[at + SIDE] = side * cos + back * sin;
      // held by the shoulders, the upper part neither flies up nor is pressed down as much
      key[at + DOWN] = 1 + (down - 1) * (0.45f + 0.55f * s);
      key[at + TWIST] = 0.45f * s * late / (float) Math.sqrt(1 + late * late) + 0.12f * s * side;
    }
    key[WIND] = Math.max(0, quick[GUST]);
    key[PHASE] = phase;
  }

  /** The pulls at this part of the tick, into {@code out}. */
  void at(float partial, float[] out) {
    float p = partial < 0 ? 0 : partial > 1 ? 1 : partial;
    float c = p * p * 0.5f, a = (1 - p) * (1 - p) * 0.5f, b = 1 - a - c;
    float[] first = keys[(latest + 1) % 3], second = keys[(latest + 2) % 3], third = keys[latest];
    for (int i = 0; i < KEY; i++) out[i] = first[i] * a + second[i] * b + third[i] * c;
  }

  /** The pulls of a cape nobody moves, for previews: a light breath of air. */
  static void idle(double seconds, float[] out) {
    float breath = (float) Math.sin(seconds % 3600 * 1.1);
    for (int i = 0; i < LINES; i++) {
      float s = i / (float) ROWS;
      int at = i * KINDS;
      out[at + BACK] = REST + 0.04f + 0.06f * s * breath;
      out[at + SIDE] = 0.03f * s * (float) Math.sin(seconds % 3600 * 0.7 - s);
      out[at + DOWN] = 1;
      out[at + TWIST] = 0.03f * s * (float) Math.sin(seconds % 3600 * 0.5 - s * 2);
    }
    out[WIND] = 0.12f;
    out[PHASE] = (float) (seconds * Math.PI * 2 * 0.45 % TURNS);
  }
}
