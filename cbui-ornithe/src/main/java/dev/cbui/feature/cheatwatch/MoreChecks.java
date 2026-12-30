/*
 * Based on the 1.8.9 checks of Vigil, copyright the HungerNet contributors (https://github.com/HungerNet/Vigil),
 * GNU General Public License version 3, with its additional permission for Minecraft and its loaders. Rewritten in Java
 * and changed for luka in 2026: fewer signs, stricter where good players look the same. This file is under GPL-3.0.
 */
package dev.cbui.feature.cheatwatch;

import dev.cbui.feature.cheatwatch.CheatWatch.Check;
import dev.cbui.feature.cheatwatch.CheatWatch.Item;
import dev.cbui.feature.cheatwatch.CheatWatch.Player;
import dev.cbui.feature.cheatwatch.CheatWatch.State;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/** Signs that need a longer look at one player. Each keeps its own evidence, which halves again and again with time. */
final class MoreChecks {
  /** What the evidence is about, how much it takes, how often at the least, and after how many ticks half of it is gone. */
  enum Sign {
    HOP(Check.HOP, 2.2, 3, 600), JUMP_SCAFFOLD(Check.SCAFFOLD, 3, 3, 600), FLAT(Check.SCAFFOLD, 2, 3, 600), EDGE(Check.BRIDGE_ASSIST, 2, 2, 1200),
    HELD(Check.SAFE_WALK, 2.2, 3, 2400), NUKER(Check.NUKER, 2.2, 3, 6000), LAG(Check.FAKE_LAG, 2, 3, 6000), POTION(Check.AUTO_POTION, 1.6, 2, 6000),
    CUT(Check.KNOCKBACK, 1.7, 3, 900), TIMED(Check.AUTOBLOCK, 2, 3, 800), LENGTH(Check.AUTOBLOCK, 2, 3, 800),
    // judged in MoveChecks
    NO_FALL(Check.NO_FALL, 2, 3, 2400), STEP(Check.STEP, 2.2, 3, 2400), PHASE(Check.PHASE, 1.7, 2, 2400), WATER(Check.WATER, 1.7, 2, 1200),
    VIEW(Check.VIEW, 2.5, 3, 600);

    final Check check;
    final double need;
    final int times, half;

    Sign(Check check, double need, int times, int half) {
      this.check = check;
      this.need = need;
      this.times = times;
      this.half = half;
    }
  }

  private static final double DRAG = 0.91, CONTROL = 0.026, WALK = 0.2159;

  /** What is remembered of one player. */
  static final class Track {
    private final double[] score = new double[Sign.values().length];
    private final int[] times = new int[Sign.values().length], at = new int[Sign.values().length], since = new int[Sign.values().length];

    // the jump going on
    private boolean air, clean, jumped, ceiling, away;
    private int left, ground, stood, gaps, longest, chain, chainAt, chainTold = -1000, stepUp = -1000, lowRoof = -1000;
    private double leftY, top, way, fell;
    private double[] start;

    // bridging
    private int placing = -1000, sneakAt = -1, newEdges, newStops, flatAt = -1000;
    private final Deque<Integer> feet = new ArrayDeque<>();
    private double began = Double.NaN;
    private final Deque<double[]> edges = new ArrayDeque<>();
    private final Deque<Boolean> stops = new ArrayDeque<>();

    // the way through the air after a hit
    private Flight flight;
    private final Deque<Boolean> cuts = new ArrayDeque<>();

    // blocking
    private final Deque<Integer> raised = new ArrayDeque<>(), landed = new ArrayDeque<>(), waiting = new ArrayDeque<>(), lengths = new ArrayDeque<>();
    private final Deque<int[]> fight = new ArrayDeque<>(), taken = new ArrayDeque<>(), letGo = new ArrayDeque<>();
    private int up = -1, newLengths;

    // the block being mined
    private int blows, looked, covered;
    private double past;
    private boolean said;

    // potions
    private int emptied = -1000, threw = -1, newThrows;
    private final Deque<int[]> thrown = new ArrayDeque<>();

    // connection
    private int teleport = -1000, sign = -1, silenceEnd = -1000;
    private double[] seen;
    private int[] ended;
    private double[] endedAt;
    private final Deque<Silence> silences = new ArrayDeque<>();
    /** Ticks on the move and pauses in them: before the fight, in it, after it. */
    private int beforeMoved, beforeHeld, fightMoved, fightHeld, afterMoved, afterHeld;
    private final Deque<double[]> fights = new ArrayDeque<>();
  }

  private static final class Flight {
    int hurt, at, walls;
    double x, y, z, y0, top, runX, runZ;
    double[] first;
    boolean judged;
    final List<Boolean> near = new ArrayList<>();
  }

  private static final class Silence {
    int from, to;
    double way;
    boolean far, known;
  }

  private final CheatWatch w;

  MoreChecks(CheatWatch w) { this.w = w; }

  void proof(Player p, Sign sign, double weight, String why) {
    Track t = p.more;
    int i = sign.ordinal();
    if (t.times[i] > 0) t.score[i] *= Math.pow(0.5, (w.tick - t.at[i]) / (double) sign.half);
    if (t.score[i] < 0.05) t.times[i] = 0;
    if (t.times[i] == 0) t.since[i] = w.tick;
    t.at[i] = w.tick;
    t.score[i] += weight;
    t.times[i]++;
    w.count(sign.check);
    if (t.times[i] < sign.times || t.score[i] < sign.need * w.care) return;
    int times = t.times[i];
    t.score[i] = 0;
    t.times[i] = 0;
    w.tell(p, sign.check, CheatWatch.counted(why, times, w.tick - t.since[i]), 2400);
  }

  /** How much of the needed evidence there is for a check, 0 to 1. */
  double share(Player p, Check check) {
    double most = 0;
    for (Sign s : Sign.values()) {
      int i = s.ordinal();
      if (s.check != check || p.more.times[i] == 0) continue;
      double score = p.more.score[i] * Math.pow(0.5, (w.tick - p.more.at[i]) / (double) s.half);
      most = Math.max(most, Math.min(score / (s.need * w.care), p.more.times[i] / (double) s.times));
    }
    return Math.min(1, most);
  }

  void forget(Player p) {
    java.util.Arrays.fill(p.more.score, 0);
    java.util.Arrays.fill(p.more.times, 0);
  }

  /** Nothing can be judged now, and what goes on is not known to its end. */
  void pause(Player p) {
    Track t = p.more;
    t.flight = null;
    t.air = t.clean = t.away = false;
    t.chain = t.ground = 0;
    t.up = t.sneakAt = t.sign = t.threw = -1;
    t.began = Double.NaN;
    t.waiting.clear();
    t.silences.clear();
    t.ended = null;
  }

  void tick(Player p) {
    if (!p.has(w.tick - 20)) return;
    State s = p.at(w.tick), b = p.at(w.tick - 1);
    if (s.moved == w.tick && (flat(s, b) > 4 || Math.abs(s.y - b.y) > 4)) p.more.teleport = w.tick;
    if (p.swung == w.tick && s.item == Item.BLOCK && s.pitch >= 60) p.more.placing = w.tick;
    jumps(p, s, b);
    bridge(p, s, b);
    held(p, s);
    flight(p, s, b);
    lengths(p, s, b);
    timed(p, s, b);
    potions(p, s, b);
    paused(p, s, b);
    silent(p, s, b);
  }

  // ---- jumps ----

  /** Something other than their own legs may have moved them. */
  private boolean moved(Player p) {
    return w.tick - p.jumped < 25 || w.tick - p.hurt < 30 || w.tick - w.exploded < 40 || w.odd(p, 40);
  }

  private double[] speed(Player p, int from, int span, int late) {
    int a = from, b = from - span;
    while (p.has(b - 1) && b > from - span - 4 && p.at(b).moved == p.at(a).moved) b--;
    if (!p.has(b)) return null;
    State x = p.at(a), y = p.at(b);
    int ticks = x.moved - y.moved;
    if (ticks <= 0) return null;
    return new double[] {(x.x - y.x) / ticks, (x.z - y.z) / ticks, ticks / (double) Math.max(1, ticks + late)};
  }

  private void jumps(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    boolean moves = s.moved == now, hurt = p.hurt == now, touched = false;
    if (roof(s)) t.lowRoof = now;
    if (moves) {
      // they fell and now they rise: the ground they touched in between was never shown
      double rise = s.y - b.y;
      touched = t.air && !s.ground && t.fell < -0.15 && rise > 0.15 && !moved(p);
      t.fell = rise;
    }
    if (t.air) {
      if (hurt || moved(p)) t.clean = false;
      t.top = Math.max(t.top, s.y);
      t.way += flat(s, b);
      if (!moves) t.gaps++;
      t.longest = Math.max(t.longest, now - s.moved);
      t.away &= turned(p, now) > 90;
      if (now - t.left == 5) t.start = speed(p, now, 4, -1);
      if (!s.ground && !touched) return;
      double landY = touched ? t.leftY : s.y;
      if (touched) t.clean = false;
      t.air = false;
      t.ground = 1;
      if (landY > t.leftY + 0.4) t.stepUp = now;
      landed(p, now - t.left, landY);
      if (touched) {
        takeOff(p, b, landY);
        t.clean = false;
      }
    } else if (!s.ground) {
      takeOff(p, b, b.y);
      t.jumped = s.y > b.y + 0.1;
      t.top = Math.max(s.y, b.y);
      t.clean = !hurt && !moved(p);
    } else t.ground++;
  }

  private void takeOff(Player p, State from, double y) {
    Track t = p.more;
    t.air = t.jumped = true;
    t.left = w.tick - 1;
    t.stood = t.ground;
    t.ground = 0;
    t.leftY = t.top = y;
    t.way = 0;
    t.gaps = t.longest = 0;
    t.start = null;
    t.away = from.item == Item.BLOCK && from.pitch >= 55;
    for (int i = w.tick - 4; i <= w.tick; i++) t.away &= turned(p, i) > 90;
  }

  private void landed(Player p, int air, double landY) {
    Track t = p.more;
    int now = w.tick;
    double level = Math.abs(landY - t.leftY);
    if (t.away && t.jumped && !moved(p) && air > 0 && level <= 0.3) {
      int placed = 0;
      for (int at : t.feet) if (at > t.left) placed++;
      // sprinting works forwards only, so a jump backwards is never this fast
      if (placed >= 3 && t.way / air >= 0.25 && t.longest <= 4) proof(p, Sign.JUMP_SCAFFOLD, 1, "jumps backwards at sprint speed while bridging");
    }
    if (!t.clean || !t.jumped || moved(p)) { t.chain = 0; return; }
    if (t.gaps > air / 2 + 1) return;
    if (t.longest > 4) { t.chain = 0; return; }
    boolean low = now - t.lowRoof <= 25;
    if (level < 0.1 && !low && air >= 2 && air <= 8)
      proof(p, Sign.HOP, 1.2 * clamp((9.0 - air) / 4, 0.35, 1), "jumps land too early");
    if (t.stood <= 2) {
      if (t.chain == 0) t.chainAt = now - air;
      t.chain++;
    } else {
      t.chain = 1;
      t.chainAt = now - air;
    }
    if (t.chain >= 3 && !low && now - t.chainTold > 40) {
      int window = Math.min(now - t.chainAt, 60);
      double[] v = window >= 20 ? speed(p, now, Math.min(window, 58), 2) : null;
      double fast = v == null ? 0 : Math.hypot(v[0], v[1]) * v[2], limit = 0.4 * (now - t.stepUp <= 20 ? 1.12 : 1);
      if (fast > limit) {
        t.chainTold = now;
        proof(p, Sign.HOP, clamp((fast / limit - 1) / 0.25 + 0.3, 0.3, 1), String.format(Locale.ROOT, "hops at %.1f blocks a second", fast * 20));
      }
    }
    // what the keys can change in the air between the first and the last ticks of a jump
    double[] a = t.start, z = air >= 9 ? speed(p, now - 1, 4, 1) : null;
    int n = air - 6;
    if (a == null || z == null || n < 3 || low) return;
    double v0 = Math.hypot(a[0], a[1]), v1 = Math.hypot(z[0], z[1]);
    if (v0 < 0.18 || v1 == 0 || stopped(a[0], z[0]) || stopped(a[1], z[1])) return;
    double decay = Math.pow(DRAG, n), control = CONTROL * (1 - decay) / (1 - DRAG), along = (z[0] * a[0] + z[1] * a[1]) / v0;
    double aside = Math.sqrt(Math.max(0, v1 * v1 - along * along));
    if (aside * z[2] > control + 0.06 && v1 >= 0.85 * v0)
      proof(p, Sign.HOP, 1.3 * clamp((aside - control - 0.06) / 0.15 + 0.4, 0.4, 1), "changes direction in the air");
    else if (v1 * z[2] > v0 * a[2] * decay + control + 0.06)
      proof(p, Sign.HOP, clamp((v1 - v0 * decay - control - 0.06) / 0.15 + 0.4, 0.4, 1), "speeds up in the air");
  }

  private static boolean stopped(double before, double after) { return Math.abs(before) > 0.08 && Math.abs(after) < 0.012; }

  private boolean roof(State s) {
    for (int up = 2; up <= 3; up++) for (double dx = -0.3; dx <= 0.3; dx += 0.6) for (double dz = -0.3; dz <= 0.3; dz += 0.6)
      if (w.blocks.solid(floor(s.x + dx), floor(s.y + 0.1) + up, floor(s.z + dz))) return true;
    return false;
  }

  /** How far the view is turned from the way they go, in degrees; 0 when they hardly move. */
  private double turned(Player p, int at) {
    if (!p.has(at - 4)) return 0;
    State s = p.at(at), o = p.at(at - 4);
    if (flat(s, o) < 0.4) return 0;
    return Math.abs(CheatWatch.wrap(CheatWatch.bearing(o, s) - s.yaw));
  }

  // ---- bridges ----

  /** A block that this player placed right under themselves. */
  void placedUnder(Player p) {
    Deque<Integer> feet = p.more.feet;
    feet.addLast(w.tick);
    while (feet.size() > 24) feet.removeFirst();
  }

  /** How far past the edge of a block somebody is who goes straight along one axis; NaN when they do not. */
  private double pastEdge(Player p, int back) {
    if (!p.has(w.tick - back)) return Double.NaN;
    State s = p.at(w.tick), o = p.at(w.tick - back);
    double dx = s.x - o.x, dz = s.z - o.z;
    boolean x = Math.abs(dx) > Math.abs(dz);
    double along = x ? dx : dz, across = x ? dz : dx, at = x ? s.x : s.z;
    if (Math.abs(along) <= 0.2 || Math.abs(across) >= 0.35 * Math.abs(along)) return Double.NaN;
    return part(at * Math.signum(along));
  }

  private void bridge(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (moved(p)) {
      t.began = Double.NaN;
      return;
    }
    if (s.sneak && !b.sneak) t.began = s.ground && s.item == Item.BLOCK && s.pitch >= 65 && w.bridging(p) ? pastEdge(p, 6) : Double.NaN;
    if (!s.sneak && b.sneak && !Double.isNaN(t.began)) {
      double began = t.began;
      t.began = Double.NaN;
      if (now - t.placing <= 6) {
        t.edges.addLast(new double[] {began, now - t.placing});
        if (t.edges.size() > 16) t.edges.removeFirst();
        t.newEdges++;
        edges(p);
      }
    }
    // along the ground without sneaking, block after block, faster than anybody walks
    if (now - t.flatAt < 20 || !s.ground || s.sneak || s.item != Item.BLOCK || t.feet.size() < 3 || !w.bridging(p)) return;
    int lately = 0;
    double down = 0;
    for (int at : t.feet) if (now - at <= 20) lately++;
    if (!p.has(now - 27)) return;
    for (int i = now - 23; i <= now; i++) {
      State o = p.at(i);
      if (o.sneak || !o.ground) return;
      down += o.pitch / 24;
    }
    if (lately < 3 || down < 65 || flat(s, p.at(now - 24)) / 26 <= 0.25 || w.caughtUp(p, now - 26)) return;
    t.flatAt = now;
    proof(p, Sign.FLAT, 1, "bridges at sprint speed without sneaking");
  }

  /** Hands begin to sneak too early now and then, for who begins too late falls. Software is always there at the same spot. */
  private void edges(Player p) {
    Track t = p.more;
    int elsewhere = 0, i = 0, n = t.edges.size();
    double low = 1, high = 0, lateLow = 1, lateHigh = 0;
    boolean allThere = true;
    List<Double> after = new ArrayList<>();
    for (double[] e : t.edges) {
      boolean there = e[0] >= 0.12 && e[0] <= 0.32;
      if (!there) elsewhere++;
      low = Math.min(low, e[0]);
      high = Math.max(high, e[0]);
      if (i++ < n - 10) continue;
      allThere &= there;
      lateLow = Math.min(lateLow, e[0]);
      lateHigh = Math.max(lateHigh, e[0]);
      after.add(e[1]);
    }
    if (t.newEdges >= 5 && after.size() == 10 && allThere && lateHigh - lateLow <= 0.16) {
      int same = 0;
      for (double from : after) {
        int k = 0;
        for (double x : after) if (x >= from && x <= from + 1) k++;
        same = Math.max(same, k);
      }
      if (same >= 9) {
        t.newEdges = 0;
        proof(p, Sign.EDGE, 1.1, "sneaks at the same spot of every block");
        return;
      }
    }
    if (n < 16 || t.newEdges < 8 || elsewhere > 1) return;
    t.newEdges = 0;
    proof(p, Sign.EDGE, elsewhere > 0 ? 0.48 : high - low <= 0.13 ? 1.1 : 0.66, "sneaks at the same spot of every block");
  }

  /** Who walks over an edge without sneaking falls. Software holds them there, so they get slow at one place of a block only. */
  private void held(Player p, State s) {
    Track t = p.more;
    int now = w.tick;
    if (s.moved != now || now - t.placing > 20 || s.pitch < 60 || moved(p) || !w.bridging(p)) return;
    for (int i = now - 8; i <= now; i++) if (p.at(i).sneak || !p.at(i).ground) return;
    int last = p.at(now - 1).moved, ticks = now - last;
    if (ticks < 1 || !p.has(last - 4)) return;
    double edge = pastEdge(p, ticks + 4), way = flat(s, p.at(last));
    if (Double.isNaN(edge) || way > 0.88 * WALK * ticks) return;
    int on = ticks > 3 ? (int) clamp(Math.round(way / WALK), 0, 3) : ticks - 1;
    boolean stop = false;
    for (int n = 0; n <= on; n++) {
      double at = part(edge - n * WALK);
      stop |= at >= 0.22 && at <= 0.33;
    }
    t.stops.addLast(stop);
    if (t.stops.size() > 14) t.stops.removeFirst();
    t.newStops++;
    int such = 0;
    for (boolean x : t.stops) if (x) such++;
    if (t.stops.size() < 14 || t.newStops < 6 || such < 13) return;
    t.newStops = 0;
    proof(p, Sign.HELD, 0.8, "stops at every edge without sneaking");
  }

  // ---- mining ----

  /** The server's count for this player's block went up. {@code fresh}: another block, or begun again. */
  void blow(Player p, int x, int y, int z, boolean other, boolean again) {
    Track t = p.more;
    if (other || again) {
      if (other) t.looked = 0; // who looked at it before may have left the server to finish it
      t.blows = t.covered = 0;
      t.past = 180;
      t.said = false;
    }
    int now = w.tick;
    if (t.said || w.quiet() || now - p.jumped < 20 || !p.has(now - 7)) return;
    State s = p.at(now - 1);
    if (distance(s, x, y, z) > 8) return;
    double past = 180;
    for (int i = now - 7; i < now; i++) past = Math.min(past, past(p.at(i), x, y, z));
    t.past = Math.min(t.past, past);
    t.blows++;
    if (past < 30) t.looked++;
    if (covered(x, y, z)) t.covered++;
    if (t.blows < 3) return;
    if (t.covered == t.blows) {
      t.said = true;
      proof(p, Sign.NUKER, 1, "breaks a block that is covered on every side");
    } else if (t.looked == 0) {
      t.said = true;
      proof(p, Sign.NUKER, clamp(0.5 + (t.past - 30) / 120, 0.5, 1), "breaks a block without looking at it");
    }
  }

  /** Whole blocks on every side of a block; of a bed, of both its halves. */
  private boolean covered(int x, int y, int z) {
    int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
    int[] other = null;
    if (w.blocks.bed(x, y, z)) for (int i = 0; i < 4 && other == null; i++)
      if (w.blocks.bed(x + sides[i][0], y, z + sides[i][2])) other = new int[] {x + sides[i][0], y, z + sides[i][2]};
    for (int half = 0; half < (other == null ? 1 : 2); half++)
      for (int[] d : sides) {
        int bx = (half == 0 ? x : other[0]) + d[0], by = y + d[1], bz = (half == 0 ? z : other[2]) + d[2];
        if (other != null && by == y && (bx == x && bz == z || bx == other[0] && bz == other[2])) continue;
        if (!w.blocks.full(bx, by, bz)) return false;
      }
    return true;
  }

  private static double eye(State s) { return s.y + (s.sneak ? 1.54 : 1.62); }

  private static double distance(State s, int x, int y, int z) {
    double ey = eye(s), dx = Math.max(0, Math.abs(s.x - x - 0.5) - 0.6), dy = Math.max(0, Math.abs(ey - y - 0.5) - 0.6), dz = Math.max(0, Math.abs(s.z - z - 0.5) - 0.6);
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
  }

  /** How many degrees somebody looks past a block and a little around it. */
  private static double past(State s, int x, int y, int z) {
    if (distance(s, x, y, z) < 0.3) return 0;
    double dx = x + 0.5 - s.x, dy = y + 0.5 - eye(s), dz = z + 0.5 - s.z, d = Math.hypot(dx, dz), near = Math.max(d, 0.05);
    double side = Math.max(0, Math.abs(CheatWatch.wrap(Math.toDegrees(Math.atan2(dz, dx)) - 90 - s.yaw)) - Math.toDegrees(Math.atan2(0.6 * Math.sqrt(2), near)));
    double high = Math.max(0, Math.abs(-Math.toDegrees(Math.atan2(dy, near)) - s.pitch) - Math.toDegrees(Math.atan2(0.6, near)));
    return Math.hypot(side, high);
  }

  // ---- knockback ----

  /** How far who rises by v in one tick comes in this and the next ticks, and how fast they go on. */
  private static double[] climb(double v, int ticks) {
    double y = 0;
    for (int i = 0; i < ticks; i++) {
      y += v;
      v = (v - 0.08) * 0.98;
    }
    return new double[] {y, v};
  }

  private static double firstStep(double dy, int ticks) {
    double zero = climb(0, ticks)[0], one = climb(1, ticks)[0];
    return (dy - zero) / (one - zero);
  }

  /** The least that is left of a push of {@code first} blocks in n1 ticks over the next n2, however they steer against it. */
  private static double least(double first, int n1, int n2, boolean hits) {
    double slow = hits ? 0.6 : 1, va = 1, vb = 0, a = 0, b = 0;
    for (int n = 0; n < n1; n++) {
      a += va;
      b += vb;
      double friction = n == 0 ? DRAG * 0.6 : DRAG;
      va *= friction * slow;
      vb = vb * friction * slow + CONTROL;
    }
    double x = (first + b) / a, way = 0;
    for (int n = 0; n < n2; n++) {
      way += Math.max(0, va * x - vb);
      va *= DRAG * slow;
      vb = vb * DRAG * slow + CONTROL;
    }
    return way;
  }

  /** How a push begins is the server's doing, how it goes on is the game's, and that is the same for everybody. */
  private void flight(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (p.hurt == now) {
      t.flight = null;
      if (b.ground && !w.odd(p, 5) && now - t.teleport > 20) {
        Flight f = t.flight = new Flight();
        f.hurt = now;
        f.at = b.moved;
        f.x = b.x; f.y = b.y; f.z = b.z;
      }
    }
    Flight f = t.flight;
    if (f == null) return;
    if (now - f.hurt > 26 || s.odd || t.teleport == now || now - w.exploded < 40 || roof(s)) {
      t.flight = null;
      return;
    }
    f.near.add(nearest(p) <= 4.2);
    if (s.moved != now) return;
    double dx = s.x - f.x, dy = s.y - f.y, dz = s.z - f.z;
    int ticks = now - f.at;
    f.x = s.x; f.y = s.y; f.z = s.z;
    f.at = now;
    if (f.first == null) {
      if (dy > 0.2 && !s.ground) {
        if (now == f.hurt || now - f.hurt > 14) {
          t.flight = null;
          return;
        }
        f.y0 = s.y - dy;
        f.top = dy;
        f.first = new double[] {dx, dy, dz, ticks};
        f.judged = ticks > 3; // who ran when their positions stopped coming went on running until the push
      } else {
        f.runX = dx / Math.max(1, ticks);
        f.runZ = dz / Math.max(1, ticks);
      }
      return;
    }
    f.top = Math.max(f.top, s.y - f.y0);
    if (ticks > 4) {
      t.flight = null;
      return;
    }
    double along = Math.hypot(f.first[0], f.first[2]);
    if (!f.judged && !s.ground) {
      f.judged = true;
      boolean hits = false;
      for (int i = Math.max(0, f.near.size() - (int) f.first[3] - ticks - 1); i < f.near.size(); i++) hits |= f.near.get(i);
      hits &= now - p.swung <= ticks + 8;
      double[] kept = kept(f, dx, dy, dz, ticks, hits);
      if (kept != null && kept[2] >= 0.15) {
        boolean cut = kept[0] < 0.85 && kept[1] < 1 && !wall(p.at(now), f.first[0] / along, f.first[2] / along) && !wall(b, f.first[0] / along, f.first[2] / along);
        t.cuts.addLast(cut);
        if (t.cuts.size() > 12) t.cuts.removeFirst();
        if (cut) {
          int again = 0;
          for (boolean x : t.cuts) if (x) again++;
          // one push that is a little short can be the line's doing, the same again soon is not
          proof(p, Sign.CUT, clamp(1 - kept[0], again >= 3 ? 1 : 0.5, 1) * 0.6, "knockback stops in the air");
          t.flight = null;
          return;
        }
      }
    }
    if (!s.ground) return;
    t.flight = null;
    if (s.y > f.y0 + 0.02) return;
    for (int n = 1; n <= 3; n++) {
      double v = firstStep(f.first[1], n);
      if (v < 0.2 || v > 0.5) continue;
      double top = 0;
      for (; v > 0; v = (v - 0.08) * 0.98) top += v;
      if (f.top < top * 0.5) proof(p, Sign.CUT, clamp(1 - f.top / top, 0.5, 1) * 0.6, "knockback stops in the air");
      return;
    }
  }

  /** How much is left of a push after its first step: along its way, in any way, and the least there must be. */
  private static double[] kept(Flight f, double dx, double dy, double dz, int then, boolean hits) {
    double[] first = f.first, found = null;
    if (Math.hypot(first[0], first[2]) < 0.2) return null;
    for (int n1 = 1; n1 <= 3; n1++) {
      double v = firstStep(first[1], n1);
      if (v < 0.2 || v > 0.9) continue;
      double on = climb(v, n1)[1];
      for (int n2 = Math.max(1, then - 1); n2 <= then + 1; n2++) {
        if (Math.abs(climb(on, n2)[0] - dy) > 0.065) continue;
        for (int before : new int[] {0, Math.max(0, (int) first[3] - n1)}) {
          double px = first[0] - f.runX * before, pz = first[2] - f.runZ * before, far = Math.max(1e-6, Math.hypot(px, pz));
          double least = Math.max(1e-6, least(far, n1, n2, hits));
          double along = Math.max(0, ((dx * px + dz * pz) / far + 0.04) / least);
          if (found == null || found[0] < along) found = new double[] {along, (Math.hypot(dx, dz) + 0.04) / least, least};
        }
      }
    }
    return found;
  }

  /** Something solid in this direction or half to its side. */
  private boolean wall(State s, double dx, double dz) {
    for (int side = -1; side <= 1; side++) {
      double turn = side * Math.PI / 4, x = dx * Math.cos(turn) - dz * Math.sin(turn), z = dx * Math.sin(turn) + dz * Math.cos(turn);
      for (double far = 0.5; far <= 1; far += 0.5) for (double up = 0.1; up < 2; up += 0.8)
        if (w.blocks.solid(floor(s.x + x * far), floor(s.y + up), floor(s.z + z * far))) return true;
    }
    return false;
  }

  // ---- blocking ----

  private double nearest(Player p) {
    double best = 1e9;
    State s = p.at(w.tick);
    for (Player o : w.players.values()) if (o != p && o.seen == w.tick) best = Math.min(best, flat(s, o.at(w.tick)));
    return best;
  }

  /** The sword is up for the same time again and again, to the tick, though a hand is a little off each time. */
  private void lengths(Player p, State s, State b) {
    Track t = p.more;
    if (s.item != Item.SWORD) {
      t.up = -1;
      return;
    }
    if (s.use && !b.use) t.up = w.tick;
    if (p.hurt == w.tick) t.up = -1;
    if (s.use || t.up < 0) return;
    int held = w.tick - t.up;
    t.up = -1;
    if (held < 3) return;
    t.lengths.addLast(held);
    if (t.lengths.size() > 40) t.lengths.removeFirst();
    t.newLengths++;
    int such = 0;
    for (int x : t.lengths) if (x == held) such++;
    double likely = chance(such, t.lengths.size(), 0.7);
    if (likely > 1e-3 || t.newLengths < 3) return;
    t.newLengths = 0;
    proof(p, Sign.LENGTH, likely < 1e-3 / 30 ? 1.1 : 0.7, "every block is equally long");
  }

  void landedHit(Player p) {
    Deque<Integer> landed = p.more.landed;
    landed.addLast(w.tick);
    while (landed.peekFirst() < w.tick - 60) landed.removeFirst();
  }

  /** The sword goes up right before most hits on them, though nobody can know when a hit comes. */
  private void timed(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (s.item == Item.SWORD && nearest(p) <= 6) {
      if (!t.fight.isEmpty() && t.fight.peekLast()[1] == now - 1) t.fight.peekLast()[1] = now;
      else t.fight.addLast(new int[] {now, now});
      if (s.use && !b.use) t.raised.addLast(now);
      if (p.hurt == now) t.waiting.addLast(now);
    }
    if (t.fight.size() > 200) t.fight.removeFirst();
    if (t.raised.size() > 2000) t.raised.removeFirst();
    if (t.waiting.isEmpty() || now - t.waiting.peekFirst() < 8) return;
    int hit = t.waiting.removeFirst(), before = -1;
    for (int x : t.raised) if (x <= hit && hit - x <= 4) before = x;
    if (before >= 0) for (int own : t.landed) if (before - own >= 0 && before - own <= 5) return; // a block after an own hit is habit
    t.taken.addLast(new int[] {hit, before >= 0 ? 1 : 0});
    if (t.taken.size() > 30) t.taken.removeFirst();
    if (before >= 0) for (int i = hit; i <= now; i++) if (!p.at(i).use && p.at(i - 1).use) {
      t.letGo.addLast(new int[] {i - hit, i - before});
      if (t.letGo.size() > 30) t.letGo.removeFirst();
      break;
    }
    int since = t.taken.peekFirst()[0] - 9, ticks = 0, all = t.taken.size(), such = 0;
    while (!t.raised.isEmpty() && t.raised.peekFirst() < since) t.raised.removeFirst();
    while (!t.fight.isEmpty() && t.fight.peekFirst()[1] < since) t.fight.removeFirst();
    for (int[] x : t.fight) ticks += x[1] - Math.max(since, x[0]) + 1;
    for (int[] x : t.taken) such += x[1];
    if (before < 0 || all < 10 || such < all * 0.6) return;
    double usual = 1 - Math.pow(1 - Math.min(1, t.raised.size() / Math.max(1.0, ticks)), 5);
    double likely = chance(such, all, usual) * alike(t.letGo);
    if (likely > 3e-4) return;
    proof(p, Sign.TIMED, likely < 1e-5 ? 1.1 : 0.7, "raises the sword right before every hit");
  }

  /** How likely the sword goes down in the same tick after the hit so often, for a hand that lets go after about as long as always. */
  private static double alike(Deque<int[]> letGo) {
    if (letGo.size() < 8) return 1;
    int[] most = new int[2];
    for (int k = 0; k < 2; k++) for (int[] x : letGo) {
      int n = 0;
      for (int[] y : letGo) if (y[k] == x[k]) n++;
      most[k] = Math.max(most[k], n);
    }
    return chance(most[0], letGo.size(), clamp(most[1] / (double) letGo.size(), 0.45, 0.99));
  }

  // ---- potions ----

  void hand(Player p) {
    if (p.has(w.tick - 1) && p.at(w.tick).item == Item.NONE && p.at(w.tick - 1).item != Item.NONE) p.more.emptied = w.tick;
  }

  /** A splash potion appeared. It belongs to a player when only one just emptied their hand there. True: settled. */
  boolean potion(double x, double y, double z) {
    Player by = null;
    for (Player p : w.players.values()) {
      if (p.self || p.seen != w.tick || w.tick - p.more.emptied > 10 || !p.has(w.tick - 1)) continue;
      State s = p.at(w.tick);
      if (Math.sqrt((x - s.x) * (x - s.x) + (z - s.z) * (z - s.z) + (y - s.y - 1.5) * (y - s.y - 1.5)) > 3.5) continue;
      if (by != null) return true;
      by = p;
    }
    if (by == null || w.quiet()) return false;
    Track t = by.more;
    int now = w.tick, since = t.threw < 0 ? 20 : Math.min(20, now - t.threw) - 1;
    boolean seen = false;
    for (int i = now; i >= now - since && by.has(i); i--) seen |= by.at(i).item == Item.POTION;
    if (t.threw >= 0 && !seen && now - t.threw <= 12 && !t.thrown.isEmpty()) t.thrown.peekLast()[1] = now - t.threw;
    t.thrown.addLast(new int[] {seen ? 1 : 0, 0});
    if (t.thrown.size() > 30) t.thrown.removeFirst();
    t.newThrows++;
    t.threw = t.emptied = now;
    return true;
  }

  /** Potions nobody saw in the hand, each followed by the next thing after the same time. */
  private void potions(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (t.threw < 0 || t.threw == now || s.item == Item.NONE && now - t.threw <= 12) return;
    int next = now - t.threw;
    t.threw = -1;
    if (s.item != Item.NONE && s.item != Item.POTION && next <= 20) t.thrown.peekLast()[1] = Math.max(1, next);
    int row = 0, all = 0, such = 0;
    for (int[] x : t.thrown) {
      row = x[0] == 0 ? row + 1 : 0;
      if (x[1] > 0) all++;
    }
    for (int[] x : t.thrown) {
      int n = 0;
      for (int[] y : t.thrown) if (y[1] > 0 && y[1] == x[1]) n++;
      such = Math.max(such, n);
    }
    double likely = chance(such, all, 0.6);
    if (row < 12 || likely > 5e-3 || t.newThrows < 4) return;
    t.newThrows = 0;
    proof(p, Sign.POTION, likely < 5e-4 ? 1 : 0.85, "throws potions that are never seen in the hand");
  }

  // ---- connection ----

  /** Stands still and then is where they would have been: in fights only, and hardly ever right before and after them. */
  private void paused(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (s.moved != now || s.odd || b.odd || now - t.teleport < 20 || w.odd(p, 10)) return;
    int last = b.moved, pause = now - last;
    double jump = flat(s, b);
    if (pause < 1 || pause > 40 || jump / pause > 1.2) return;
    int moved = 0, held = 0;
    if (pause < 5) moved = jump / pause > 0.12 ? pause : 0;
    else {
      if (!p.has(last - 8)) return;
      double before = flat(p.at(last), p.at(last - 8)) / 8;
      if (before < 0.12 || jump <= 0.8 || jump <= 0.7 * before * pause || allPaused(p, last, now)) return;
      moved = pause;
      held = 1;
    }
    if (nearest(p) <= 6) {
      if (t.afterMoved >= 160) {
        t.beforeMoved = t.afterMoved;
        t.beforeHeld = t.afterHeld;
        t.fightMoved = t.fightHeld = 0;
      } else {
        t.beforeMoved += t.afterMoved;
        t.beforeHeld += t.afterHeld;
      }
      t.afterMoved = t.afterHeld = 0;
      t.fightMoved += moved;
      t.fightHeld += held;
      return;
    }
    boolean known = t.afterMoved >= 160;
    t.afterMoved += moved;
    t.afterHeld += held;
    if (known || t.afterMoved < 160) {
      if (t.afterMoved > 1200) {
        t.afterMoved /= 2;
        t.afterHeld /= 2;
      }
      return;
    }
    if (t.fightMoved < 60 || t.beforeMoved < 160) return;
    double usual = Math.max(0.002, (t.beforeHeld + t.afterHeld + 1.0) / (t.beforeMoved + t.afterMoved)), expected = usual * t.fightMoved;
    double likely = poisson(t.fightHeld, expected);
    t.fights.addLast(new double[] {likely <= 0.002 ? 1 : 0, t.fightHeld, expected});
    if (t.fights.size() > 6) t.fights.removeFirst();
    int stood = 0;
    for (double[] x : t.fights) stood += (int) x[0];
    if (t.fightHeld == 0 || likely > 0.002 || stood < 2 || stood * 2 < t.fights.size()) return;
    proof(p, Sign.LAG, likely < 4e-5 ? 0.9 : 0.6, "lags only in fights");
  }

  /** Everybody else who was on the move stood still too: then it was the server or this computer. */
  private boolean allPaused(Player p, int from, int to) {
    boolean any = false;
    for (Player o : w.players.values()) {
      if (o == p || o.self || o.seen != w.tick || !o.has(from - 5)) continue;
      boolean before = false, meanwhile = false;
      for (int i = from - 4; i <= from; i++) before |= o.at(i).moved == i;
      for (int i = from + 1; i < to - 1; i++) meanwhile |= o.at(i).moved == i;
      if (before && meanwhile) return false;
      any |= before;
    }
    return any;
  }

  private boolean othersWentOn(Player p, int from, int to) {
    for (Player o : w.players.values()) {
      if (o == p || o.self || !o.has(from)) continue;
      for (int i = from + 3; i < to - 1; i++) if (o.at(i).moved == i || o.hurt == i) return true;
    }
    return false;
  }

  /** Nothing at all comes from them, then everything at once, and the next silence begins: again and again, equally long. */
  private void silent(Player p, State s, State b) {
    Track t = p.more;
    int now = w.tick;
    if (s.odd) {
      t.silences.clear();
      t.sign = -1;
      t.ended = null;
      return;
    }
    if (p.swung == now || s.moved == now || s.yaw != b.yaw || s.pitch != b.pitch || s.sneak != b.sneak || s.sprint != b.sprint || s.use != b.use || s.item != b.item) {
      if (t.sign >= 0 && now - t.sign >= 10) {
        if (t.sign - t.silenceEnd > 3) t.silences.clear();
        t.ended = new int[] {t.sign, now};
        t.endedAt = t.seen;
        t.silenceEnd = now;
      }
      t.sign = now;
      t.seen = new double[] {s.x, s.z};
    }
    if (t.ended == null || now - t.ended[1] < 3) return;
    Silence q = new Silence();
    q.from = t.ended[0];
    q.to = t.ended[1];
    q.way = Math.hypot(s.x - t.endedAt[0], s.z - t.endedAt[1]);
    t.ended = null;
    int ticks = q.to - q.from;
    if (ticks > 50 || q.way / ticks > 1.2 || allPaused(p, q.from, q.to)) {
      t.silences.clear();
      return;
    }
    q.far = ticks > 11 && q.way > 11 * (now - p.hurt < ticks + 10 ? 0.5 : 0.36);
    q.known = othersWentOn(p, q.from, q.to);
    t.silences.addLast(q);
    if (t.silences.size() > 12) t.silences.removeFirst();
    int silent = 0, known = 0, far = 0, hits = 0, n = t.silences.size();
    List<Integer> last = new ArrayList<>();
    for (Silence x : t.silences) {
      silent += x.to - x.from;
      if (x.known) known++;
      if (x.far) far++;
      boolean hit = false;
      for (int own : t.landed) hit |= own >= x.to - 1 && own <= x.to + 2;
      if (hit && x.way > 0.8) hits++;
      last.add(x.to - x.from);
    }
    while (last.size() > 6) last.remove(0);
    java.util.Collections.sort(last);
    int middle = last.get(last.size() / 2), near = 0;
    for (int x : last) if (Math.abs(x - middle) <= 0.2 * middle) near++;
    if (n < 5 || silent < 100 || near + 1 < last.size() || known < 2 || far < 2 && (hits < 4 || hits * 2 < n)) return;
    proof(p, Sign.LAG, 1.4 * clamp(0.1 * n, 0.5, 1), "freezes again and again");
  }

  // ---- sums ----

  /** How likely at least n of all are, where each is with a chance of p. */
  static double chance(int n, int all, double p) {
    if (p <= 0 || p >= 1) return n <= 0 || p >= 1 ? 1 : 0;
    double one = Math.pow(1 - p, all), fewer = 0;
    for (int k = 0; k < n; k++) {
      fewer += one;
      one *= p / (1 - p) * (all - k) / (k + 1);
    }
    return Math.max(0, 1 - fewer);
  }

  /** How likely at least n are where so many are usual. */
  static double poisson(int n, double expected) {
    double one = Math.exp(-expected), fewer = 0;
    for (int k = 0; k < n; k++) {
      fewer += one;
      one *= expected / (k + 1);
    }
    return Math.max(0, 1 - fewer);
  }

  private static double flat(State a, State b) { return Math.hypot(a.x - b.x, a.z - b.z); }

  private static double part(double v) { return v - Math.floor(v); }

  private static int floor(double v) { return (int) Math.floor(v); }

  private static double clamp(double v, double low, double high) { return Math.max(low, Math.min(high, v)); }
}
