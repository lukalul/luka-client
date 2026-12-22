package dev.cbui.feature.techniques;

/**
 * Recognises techniques after they happened: block-ins, block clutches, tellies, the ways of bridging, stairs, towers and
 * combos. Fed once a tick and with each placed block and hit; knows nothing of the game, so it can be tested alone ({@code TechniqueTrackerTest}).
 */
public final class TechniqueTracker {
  public static final int BLOCK_IN = 0, CLUTCH = 1, TELLY = 2, COMBO = 3, LOW_COMBO = 4, SPEED = 5, GOD = 6, BREEZILY = 7, MOONWALK = 8,
      DIAGONAL = 9, ANDROMEDA = 10, STAIRS = 11, TOWER = 12, KINDS = 13;

  /** Whether the block at a place stops a player. */
  public interface World {
    boolean solid(int x, int y, int z);
  }

  /** What was recognised. {@code value}: seconds, blocks fallen, jumps, hits or blocks placed; {@code extra}: blocks used, blocks a second, health. */
  public interface Listener {
    void done(int kind, float value, float extra);
  }

  private static final int KEEP = 64;
  /** The ten places around a standing player: four at the feet, four at the head, above and below. */
  private static final int[][] SHELL = {
      {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1}, {0, 2, 0}, {0, -1, 0}};
  private static final int SHELL_OWN = 4;
  private static final long SHELL_GAP = 3000, LANDED_ON = 1500, HOP_GAP = 1000, COMBO_GAP = 1500;
  private static final float CLUTCH_FALL = 3f, LOW_HEALTH = 6f, TELLY_TURN = 90f;

  private final World world;
  private final Listener listener;
  private final int[] px = new int[KEEP], py = new int[KEEP], pz = new int[KEEP];
  private final long[] placedAt = new long[KEEP];
  private int placed;
  /** When the last block-in was done: its blocks do not make a second one. */
  private long blockedIn;

  private boolean enclosed, airborne, ready;
  private double topY;
  private int hopBlocks;
  private float hopYawMin, hopYawMax;

  private int hops, telliesFrom;
  private long chainStart, landedAt;
  private double chainX, chainZ, chainDistance;

  // A line of blocks placed under the feet, each next to the one before, and what the player pressed meanwhile. The
  // counts are kept as they were at the newest block, so what follows the last one does not change what the bridge was.
  private static final int BRIDGE_FROM = 8, CLIMB_FROM = 5;
  private static final long LINE_GAP = 1000;
  private static final int TICKS = 0, BACK = 1, LEFT = 2, RIGHT = 3, SNEAK = 4, PRESSES = 5, SWITCHES = 6, ABOVE = 7, TURNED = 8, STATS = 9;
  private final int[] live = new int[STATS], kept = new int[STATS];
  private double lookX, lookZ, keptX, keptZ;
  private int line, firstX, firstY, firstZ, lastX, lastY, lastZ, beforeX, beforeZ;
  private long lineFrom, lineTo;
  private int feet, side;
  private boolean sneaking;

  /** Hits in a row before a combo counts. */
  public int comboFrom = 4;
  private int comboTarget, combo;
  private long lastHit;
  private float comboHealth;
  private int lastHurt;

  public TechniqueTracker(World world, Listener listener) {
    this.world = world;
    this.listener = listener;
    clear();
  }

  /** Another world, a teleport, a replay: nothing that was going on counts. */
  public void clear() {
    java.util.Arrays.fill(placedAt, Long.MIN_VALUE / 2);
    placed = 0;
    blockedIn = Long.MIN_VALUE / 4;
    ready = false;
    airborne = false;
    enclosed = true; // a player who starts inside walls has not built them
    hops = 0;
    line = 0;
    combo = 0;
    lastHurt = 0;
  }

  /** The player placed a block (and it is there). */
  public void place(int x, int y, int z, long now) {
    int i = placed++ % KEEP;
    px[i] = x;
    py[i] = y;
    pz[i] = z;
    placedAt[i] = now;
    if (airborne) hopBlocks++;
    line(x, y, z, now);
  }

  /** What the player presses this tick, before {@link #tick}: {@code forward} -1 back, {@code strafe} 1 left, -1 right. */
  public void keys(int forward, int strafe, boolean sneak) {
    live[TICKS]++;
    if (forward < 0) live[BACK]++;
    if (strafe > 0) live[LEFT]++;
    if (strafe < 0) live[RIGHT]++;
    if (strafe != 0) {
      if (side != 0 && side != strafe) live[SWITCHES]++;
      side = strafe;
    }
    if (sneak) {
      live[SNEAK]++;
      if (!sneaking) live[PRESSES]++;
    }
    sneaking = sneak;
  }

  private void line(int x, int y, int z, long at) {
    if (y >= feet) { // not under the feet: over the head it belongs to an andromeda, anywhere else it is something else
      if (line > 0 && y == feet + 2 && Math.abs(x - lastX) <= 2 && Math.abs(z - lastZ) <= 2) live[ABOVE]++;
      return;
    }
    boolean next = line > 0 && at - lineTo <= LINE_GAP && (y == lastY || y == lastY + 1)
        && (Math.abs(x - lastX) <= 1 && Math.abs(z - lastZ) <= 1 || Math.abs(x - beforeX) <= 1 && Math.abs(z - beforeZ) <= 1);
    if (!next) {
      endLine();
      java.util.Arrays.fill(live, 0);
      lookX = lookZ = 0;
      side = 0;
      firstX = lastX = x;
      firstY = y;
      firstZ = lastZ = z;
      lineFrom = at;
    }
    line++;
    beforeX = lastX;
    beforeZ = lastZ;
    lastX = x;
    lastY = y;
    lastZ = z;
    lineTo = at;
    System.arraycopy(live, 0, kept, 0, STATS);
    keptX = lookX;
    keptZ = lookZ;
  }

  private void endLine() {
    int n = line;
    line = 0;
    if (n < CLIMB_FROM) return;
    int dx = lastX - firstX, dz = lastZ - firstZ, up = lastY - firstY, along = Math.max(Math.abs(dx), Math.abs(dz));
    float speed = (float) ((n - 1) / Math.max(0.05, (lineTo - lineFrom) / 1000.0));
    if (up >= CLIMB_FROM - 1) {
      if (along == 0) listener.done(TOWER, n, speed);
      else if (along >= up / 2 && along <= up * 2) listener.done(STAIRS, n, speed);
      return;
    }
    int ticks = Math.max(1, kept[TICKS]);
    // walking forward, or turning in every jump: a telly has its own count
    if (n < BRIDGE_FROM || along < 4 || up > n / 6 || kept[TURNED] >= 2 || kept[BACK] < ticks * 0.6f) return;
    int kind;
    if (kept[ABOVE] >= n / 3) kind = ANDROMEDA;
    else if (kept[SNEAK] > ticks * 0.1f) {
      if (kept[PRESSES] < n / 4) return; // sneaking all the way is no technique
      kind = SPEED;
    } else if (Math.min(Math.abs(dx), Math.abs(dz)) >= along * 0.6f) kind = DIAGONAL;
    else if (kept[SWITCHES] >= Math.max(3, n / 4)) kind = BREEZILY;
    else if (Math.max(kept[LEFT], kept[RIGHT]) >= ticks * 0.7f && aside(dx, dz)) kind = GOD;
    else kind = MOONWALK;
    listener.done(kind, n, speed);
  }

  /** Whether the player looked past the bridge at an angle (a god bridge) and not straight back along it. */
  private boolean aside(int dx, int dz) {
    double look = Math.sqrt(keptX * keptX + keptZ * keptZ), way = Math.sqrt(dx * dx + dz * dz);
    return look > 0 && (keptX * dx + keptZ * dz) / (look * way) > -0.94; // more than 20 degrees off
  }

  /** A hit of ours that the server confirmed. */
  public void hit(int target, float health, long now) {
    if (combo > 0 && (target != comboTarget || now - lastHit > COMBO_GAP)) endCombo();
    if (combo == 0) comboHealth = health;
    comboHealth = Math.min(comboHealth, health);
    comboTarget = target;
    combo++;
    lastHit = now;
  }

  /** {@code free}: flying, in water, on a ladder or riding, where neither falls nor jumps count. */
  public void tick(double x, double y, double z, boolean onGround, boolean free, float yaw, int hurtTime, long now) {
    int fx = floor(x), fy = floor(y + 0.01), fz = floor(z);
    feet = onGround || line == 0 ? fy : Math.max(fy, Math.min(feet, lastY + 1));
    lookX -= Math.sin(Math.toRadians(yaw));
    lookZ += Math.cos(Math.toRadians(yaw));
    if (line > 0 && now - lineTo > LINE_GAP) endLine();
    if (hurtTime > lastHurt) endCombo();
    lastHurt = hurtTime;
    if (combo > 0 && now - lastHit > COMBO_GAP) endCombo();

    boolean around = true;
    for (int[] s : SHELL) if (!world.solid(fx + s[0], fy + s[1], fz + s[2])) { around = false; break; }
    if (around && !enclosed) blockIn(fx, fy, fz, now);
    enclosed = around;

    if (free || !ready) {
      ready = !free;
      airborne = false;
      endTelly();
      topY = y;
      return;
    }
    if (!onGround) {
      if (!airborne) {
        airborne = true;
        topY = y;
        hopBlocks = placedSince(now - 60);
        hopYawMin = hopYawMax = yaw;
      }
      topY = Math.max(topY, y);
      hopYawMin = Math.min(hopYawMin, yaw);
      hopYawMax = Math.max(hopYawMax, yaw);
    } else {
      if (airborne) landed(x, y, z, now);
      airborne = false;
      topY = y;
      if (hops > 0 && now - landedAt > HOP_GAP) endTelly();
    }
  }

  private void blockIn(int x, int y, int z, long now) {
    int own = 0;
    long[] at = new long[SHELL.length];
    for (int[] s : SHELL) {
      long t = ownAt(x + s[0], y + s[1], z + s[2]);
      if (t > blockedIn && world.solid(x + s[0], y + s[1], z + s[2])) at[own++] = t;
    }
    java.util.Arrays.sort(at, 0, own);
    int used = 0;
    long first = now;
    for (int i = own - 1; i >= 0 && first - at[i] <= SHELL_GAP; i--) {
      first = at[i];
      used++;
    }
    if (used < SHELL_OWN) return;
    blockedIn = now;
    listener.done(BLOCK_IN, (now - first) / 1000f, used);
  }

  private void landed(double x, double y, double z, long now) {
    int bx = 0, by = floor(y - 0.01), bz = 0;
    long own = Long.MIN_VALUE;
    // the feet can stand on the edge of a block next to the one under the middle of the player
    for (int dx = -1; dx <= 1; dx++) {
      for (int dz = -1; dz <= 1; dz++) {
        int cx = floor(x + dx * 0.3), cz = floor(z + dz * 0.3);
        if (!world.solid(cx, by, cz)) continue;
        long t = ownAt(cx, by, cz);
        if (t < Long.MIN_VALUE / 4) t = Long.MIN_VALUE / 2;
        if (t > own) {
          own = t;
          bx = cx;
          bz = cz;
        }
      }
    }
    boolean onOwn = now - own <= LANDED_ON;
    double fell = topY - y;
    if (onOwn && fell >= CLUTCH_FALL && !world.solid(bx, by - 1, bz) && !world.solid(bx, by - 2, bz) && !world.solid(bx, by - 3, bz)) {
      listener.done(CLUTCH, (float) fell, 0);
    }
    if (onOwn && hopBlocks > 0 && hopYawMax - hopYawMin >= TELLY_TURN && fell < CLUTCH_FALL) {
      if (hops == 0) {
        chainStart = now;
        chainDistance = 0;
      } else {
        chainDistance += Math.sqrt((x - chainX) * (x - chainX) + (z - chainZ) * (z - chainZ));
      }
      hops++;
      live[TURNED]++;
      chainX = x;
      chainZ = z;
      landedAt = now;
    } else {
      endTelly();
    }
  }

  private void endTelly() {
    int count = hops;
    hops = 0;
    if (count >= 3) listener.done(TELLY, count, (float) (chainDistance / Math.max(0.05, (landedAt - chainStart) / 1000.0)));
  }

  private void endCombo() {
    int count = combo;
    combo = 0;
    if (count < comboFrom) return;
    listener.done(comboHealth <= LOW_HEALTH ? LOW_COMBO : COMBO, count, comboHealth);
  }

  /** When the player placed the block there, or a time long ago. */
  private long ownAt(int x, int y, int z) {
    long best = Long.MIN_VALUE / 2;
    for (int i = 0; i < KEEP; i++) if (px[i] == x && py[i] == y && pz[i] == z && placedAt[i] > best) best = placedAt[i];
    return best;
  }

  private int placedSince(long time) {
    int n = 0;
    for (long t : placedAt) if (t >= time) n++;
    return n;
  }

  private static int floor(double v) {
    return (int) Math.floor(v);
  }
}
