package dev.cbui;

import dev.cbui.feature.cheatwatch.CheatWatch;
import dev.cbui.feature.cheatwatch.CheatWatch.Check;
import dev.cbui.feature.cheatwatch.CheatWatch.Item;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Cheater Alerts against simulated players: movement, knockback and sprint slowdown as in 1.8.9, seen through a copy of
 * the server's entity tracker (every second tick, 1/8 block, 5.6 degrees, one swing in three ticks) and an uneven line.
 */
public final class CheatWatchChecks {
  private static final class Kind {
    double reach = 3;
    boolean noKnockback, block, keepSprint, blind, noSlow, blockHit, prey, lock, snap, eats;
  }

  private static final class Body {
    final int id;
    final UUID uuid = UUID.randomUUID();
    final Kind kind;
    final Deque<double[]> past = new ArrayDeque<>();
    final List<double[]> knock = new ArrayList<>();
    double x, y = 64, z, vx, vy, vz, sentX, sentY = 64, sentZ, seenX, seenY = 64, seenZ;
    float yaw, pitch, sentYaw, sentPitch, seenYaw, seenPitch;
    boolean ground = true, sprint, sneak, use, seenGround = true, seenSprint, seenSneak, seenUse, slowed;
    int hurt = -100, swung = -100, useLeft, nextClick, strafe = 1;
    Item item = Item.SWORD;

    Body(int id, Kind kind, double x, double z) {
      this.id = id;
      this.kind = kind;
      this.x = sentX = seenX = x;
      this.z = sentZ = seenZ = z;
    }

    void move(double forward, double side, boolean jump) {
      if (kind.noSlow && use) { /* full speed */ } else if (use) { forward *= 0.2; side *= 0.2; }
      if (sneak) { forward *= 0.3; side *= 0.3; }
      if (jump && ground) {
        vy = 0.42;
        if (sprint) { vx -= Math.sin(Math.toRadians(yaw)) * 0.2; vz += Math.cos(Math.toRadians(yaw)) * 0.2; }
        ground = false;
      }
      double accel = ground ? (sprint ? 0.13 : 0.1) : (sprint ? 0.026 : 0.02), friction = ground ? 0.546 : 0.91;
      forward *= 0.98;
      side *= 0.98;
      double len = Math.max(1, Math.sqrt(forward * forward + side * side)), sin = Math.sin(Math.toRadians(yaw)), cos = Math.cos(Math.toRadians(yaw));
      vx += (side * cos - forward * sin) / len * accel;
      vz += (forward * cos + side * sin) / len * accel;
      x += vx;
      y += vy;
      z += vz;
      if (y <= 64) { y = 64; vy = 0; ground = true; } else ground = false;
      vx *= friction;
      vz *= friction;
      vy = ground ? 0 : (vy - 0.08) * 0.98;
      past.addFirst(new double[] {x, y, z});
      if (past.size() > 20) past.removeLast();
    }

    double[] ago(int ticks) {
      int i = 0;
      for (double[] p : past) if (i++ == ticks) return p;
      return new double[] {x, y, z};
    }
  }

  private interface Event { void run(CheatWatch w); }

  private final Random random;
  private final Map<Check, Integer> found = new EnumMap<>(Check.class);
  private final List<String> who = new ArrayList<>();
  private final CheatWatch watch;
  private final List<Body> bodies = new ArrayList<>();
  private final Deque<List<Event>> line = new ArrayDeque<>();
  private int time;
  private boolean deep;

  private CheatWatchChecks(long seed) {
    random = new Random(seed);
    watch = new CheatWatch(new CheatWatch.Blocks() {
      @Override public boolean full(int x, int y, int z) { return solid(x, y, z); }
      @Override public boolean solid(int x, int y, int z) { return deep ? y == 63 : y <= 63; }
      @Override public boolean special(int x, int y, int z) { return false; }
    }, (p, check, why) -> { found.merge(check, 1, Integer::sum); who.add(p.name + " " + check + " " + why); });
  }

  /** What the server tells others at the end of its tick, then what arrives here. */
  private void send(List<Event> events) {
    for (Body b : bodies) {
      if (time % 2 != 0 && b.sprint == b.seenSprint && b.use == b.seenUse && b.sneak == b.seenSneak) continue;
      boolean moved = Math.abs(b.x - b.sentX) >= 0.125 || Math.abs(b.y - b.sentY) >= 0.125 || Math.abs(b.z - b.sentZ) >= 0.125 || time % 60 == 0;
      boolean turned = Math.abs(b.yaw - b.sentYaw) >= 5.625 || Math.abs(b.pitch - b.sentPitch) >= 5.625;
      if (moved) { b.sentX = Math.floor(b.x * 32) / 32; b.sentY = Math.floor(b.y * 32) / 32; b.sentZ = Math.floor(b.z * 32) / 32; }
      if (turned) { b.sentYaw = b.yaw; b.sentPitch = b.pitch; }
      final double x = b.sentX, y = b.sentY, z = b.sentZ;
      final float yaw = b.sentYaw, pitch = b.sentPitch;
      final boolean g = b.ground, sp = b.sprint, sn = b.sneak, u = b.use, any = moved || turned;
      events.add(w -> {
        b.seenX = x; b.seenY = y; b.seenZ = z; b.seenYaw = yaw; b.seenPitch = pitch;
        if (any) b.seenGround = g;
        b.seenSprint = sp; b.seenSneak = sn; b.seenUse = u;
      });
    }
    line.addLast(events);
    int waiting = random.nextInt(12) == 0 ? 2 : 1; // now and then a tick comes late and the next brings both
    while (line.size() >= waiting + (waiting == 2 ? 1 : 0)) for (Event e : line.removeFirst()) e.run(watch);
    for (Body b : bodies) watch.sample(b.id, b.uuid, "p" + b.id, false, b.seenX, b.seenY, b.seenZ, b.seenYaw, b.seenPitch, b.seenGround,
        b.seenSprint, b.seenSneak, b.seenUse, b.item, false);
    watch.endTick();
    time++;
  }

  private void swing(Body b, List<Event> events) {
    if (time - b.swung < 3) return;
    b.swung = time;
    events.add(w -> w.swing(b.id));
  }

  private static double gap(Body a, double[] v) {
    double ey = a.y + 1.62, dx = Math.max(0, Math.abs(a.x - v[0]) - 0.4), dz = Math.max(0, Math.abs(a.z - v[2]) - 0.4);
    double dy = Math.max(0, Math.max(v[1] - 0.1 - ey, ey - v[1] - 1.9));
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
  }

  private void fight(Body a, Body v, int ping, List<Event> events) {
    double[] target = v.ago(ping);
    double want = Math.toDegrees(Math.atan2(target[2] - a.z, target[0] - a.x)) - 90;
    double diff = ((want - a.yaw) % 360 + 540) % 360 - 180;
    if (a.kind.lock) a.yaw += (float) diff;
    else if (a.kind.snap) a.yaw = time % 12 < 2 ? (float) want : (float) want + 70;
    else if (a.kind.blind) a.yaw += 3; else a.yaw += (float) (diff * 0.6 + random.nextGaussian() * 3);
    a.pitch = (float) (10 + random.nextGaussian() * 4);
    for (int i = a.knock.size() - 1; i >= 0; i--) {
      double[] k = a.knock.get(i);
      if (k[0]-- > 0) continue;
      a.knock.remove(i);
      if (a.kind.noKnockback) continue;
      a.vx = k[1];
      a.vy = k[2];
      a.vz = k[3];
      a.ground = false;
    }
    boolean could = !a.use || a.kind.block || a.kind.eats;
    if (a.kind.eats) { a.use = time % 45 < 32; a.item = a.use ? Item.USABLE : Item.SWORD; }
    if (a.kind.block) a.use = true;
    else if (a.useLeft > 0 && --a.useLeft == 0) a.use = false;
    a.sprint = !a.slowed && (!a.use || a.kind.noSlow);
    a.slowed = false;
    if (could && !a.kind.prey && time >= a.nextClick) {
      a.nextClick = time + 1 + random.nextInt(3);
      swing(a, events);
      boolean aimed = a.kind.blind || (a.kind.snap ? time % 12 < 2 : Math.abs(diff) < 25);
      if (aimed && gap(a, target) <= a.kind.reach) {
        if (time - v.hurt >= 10) {
          v.hurt = time;
          events.add(w -> w.hurt(v.id));
          double dx = v.x - a.x, dz = v.z - a.z, d = Math.max(0.01, Math.sqrt(dx * dx + dz * dz)), more = a.sprint ? 0.5 : 0;
          double sin = -Math.sin(Math.toRadians(a.yaw)), cos = Math.cos(Math.toRadians(a.yaw));
          v.knock.add(new double[] {ping, v.vx / 2 + dx / d * 0.4 + sin * more, 0.4 + (more > 0 ? 0.1 : 0) - (v.ground ? 0 : 0.1), v.vz / 2 + dz / d * 0.4 + cos * more});
        }
        if (a.sprint && !a.kind.keepSprint) { a.vx *= 0.6; a.vz *= 0.6; a.sprint = false; a.slowed = random.nextBoolean(); }
        if (a.kind.blockHit && a.useLeft == 0) { a.use = true; a.useLeft = 1 + random.nextInt(4); }
      }
    }
    if (random.nextInt(25) == 0) a.strafe = random.nextInt(3) - 1;
    a.move(1, a.strafe * 0.98, random.nextInt(a.kind.blockHit ? 30 : 12) == 0);
  }

  private static CheatWatchChecks duel(long seed, Kind cheat, int ticks) { return duel(seed, cheat, ticks, false); }

  /** {@code prey}: the other one never hits back. */
  private static CheatWatchChecks duel(long seed, Kind cheat, int ticks, boolean prey) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Kind legit = new Kind();
    legit.prey = prey;
    legit.blockHit = seed % 2 == 0;
    Body a = new Body(1, cheat, 0, 0), v = new Body(2, legit, 6, 0);
    c.bodies.add(a);
    c.bodies.add(v);
    int ping = 1 + (int) (seed % 5);
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      c.fight(a, v, ping, events);
      c.fight(v, a, ping, events);
      c.send(events);
    }
    return c;
  }

  /** 0 sneaking by hand, 1 without sneaking, 2 turning in the air at a run, 3 bridge assist, 4 scaffold. */
  private static CheatWatchChecks bridge(long seed, int how, int ticks) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    c.deep = true;
    Body b = new Body(1, new Kind(), 0.5, 0.5);
    b.item = Item.BLOCK;
    b.pitch = 78;
    c.bodies.add(b);
    int left = 0, last = 0;
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      if (how == 0 || how == 3) {
        if (left-- <= 0) {
          b.sneak = !b.sneak;
          left = b.sneak ? (how == 3 ? c.random.nextInt(2) : 1 + c.random.nextInt(5)) : 3 + c.random.nextInt(4);
        }
      }
      if (t % 5 == 0) c.swing(b, events);
      if (how == 2) {
        b.sprint = b.ground || b.vy > 0;
        b.yaw = b.sprint ? 0 : 180;
        b.pitch = b.sprint ? 20 : 78;
        b.move(b.sprint ? 1 : -1, 0, true);
      } else if (how == 4) {
        b.sprint = true;
        b.move(-1, 0, false);
      } else b.move(-1, 0.98 * (seed % 2), false);
      int block = (int) Math.floor(b.x) * 4096 + (int) Math.floor(b.z);
      if (block != last && (how != 2 || b.pitch > 45)) { // a block under the feet is only placed looking down
        last = block;
        int x = (int) Math.floor(b.x), z = (int) Math.floor(b.z);
        if (t % 5 != 0) c.swing(b, events);
        events.add(w -> w.placed(x, 63, z));
      }
      c.send(events);
    }
    return c;
  }

  /** Somebody mining one block after another; {@code full} is how far the server has counted when each one goes. */
  private static CheatWatchChecks mine(long seed, int full, int ticks) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Body b = new Body(1, new Kind(), 0.5, 0.5);
    b.item = Item.OTHER;
    c.bodies.add(b);
    int each = 20 + (int) (seed % 5) * 10;
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      int n = t / (each + 6), at = t % (each + 6), stage = at * 10 / each;
      if (stage <= full && at <= each) events.add(w -> w.mining(1, 2, 64, n, stage));
      if (at == each * full / 10 + 1) {
        events.add(w -> w.mining(1, 2, 64, n, -1));
        events.add(w -> w.gone(2, 64, n));
      }
      c.send(events);
    }
    return c;
  }

  private interface Run { CheatWatchChecks go(long seed); }

  private static int count(String title, Check want, int runs, Run run) {
    int hit = 0, wrong = 0;
    Map<String, Integer> all = new java.util.TreeMap<>();
    for (int i = 0; i < runs; i++) {
      CheatWatchChecks c = run.go(i);
      boolean ok = false;
      for (String s : c.who) {
        boolean right = want != null && s.startsWith("p1 " + want + " ");
        ok |= right;
        if (!s.startsWith("p1 ") || want == null) wrong++;
        all.merge(s.replaceAll("[0-9.]+ b", "N b"), 1, Integer::sum);
      }
      if (ok) hit++;
    }
    System.out.println(title + ": " + (want == null ? "" : "found in " + hit + " of " + runs + ", ") + "wrong alerts " + wrong + (all.isEmpty() ? "" : "  " + all));
    return want == null || wrong > 0 ? wrong : hit * 10 >= runs * 7 ? 0 : 1; // a short fight may not show enough
  }

  private static Kind kind(java.util.function.Consumer<Kind> set) {
    Kind k = new Kind();
    set.accept(k);
    return k;
  }

  /** True when nobody legit is accused and clear cheats are nearly always found. */
  public static boolean check(int runs) {
    int two = 2400; // two minutes
    int bad = count("legit fights", null, runs * 4, s -> duel(s, kind(k -> k.blockHit = s % 3 == 0), 12000));
    bad += count("legit combos", null, runs * 4, s -> duel(s, kind(k -> k.blockHit = s % 3 == 0), 12000, true));
    for (int how = 0; how < 3; how++) { final int h = how; bad += count("legit bridging " + how, null, runs, s -> bridge(s, h, 6000)); }
    bad += count("no knockback", Check.KNOCKBACK, runs, s -> duel(s, kind(k -> k.noKnockback = true), two));
    bad += count("autoblock", Check.AUTOBLOCK, runs, s -> duel(s, kind(k -> k.block = true), two));
    bad += count("reach 4.5", Check.REACH, runs, s -> duel(s, kind(k -> k.reach = 4.5), two * 2));
    count("reach 3.5 (not required)", Check.REACH, runs, s -> duel(s, kind(k -> k.reach = 3.5), two));
    bad += count("keep sprint", Check.KEEP_SPRINT, runs, s -> duel(s, kind(k -> k.keepSprint = true), two * 2, true));
    bad += count("aura without aim", Check.KILL_AURA, runs, s -> duel(s, kind(k -> k.blind = true), two * 2));
    bad += count("no slowdown", Check.NO_SLOW, runs, s -> duel(s, kind(k -> { k.block = true; k.noSlow = true; }), two));
    bad += count("aim lock", Check.AIM_LOCK, runs, s -> duel(s, kind(k -> k.lock = true), two * 2));
    bad += count("silent aim", Check.SILENT_AIM, runs, s -> duel(s, kind(k -> k.snap = true), two * 2));
    bad += count("aura while eating", Check.KILL_AURA, runs, s -> duel(s, kind(k -> k.eats = true), two * 2));
    bad += count("legit mining", null, runs, s -> mine(s, 9, two));
    bad += count("fast mining", Check.FAST_MINING, runs, s -> mine(s, 7, two));
    bad += count("bridge assist", Check.BRIDGE_ASSIST, runs, s -> bridge(s, 3, two));
    bad += count("scaffold", Check.SCAFFOLD, runs, s -> bridge(s, 4, two));
    return bad == 0;
  }

  public static void main(String[] args) {
    System.out.println(check(args.length > 0 ? Integer.parseInt(args[0]) : 20) ? "ok" : "NOT ok");
  }
}
