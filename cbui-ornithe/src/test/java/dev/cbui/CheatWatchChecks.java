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
    boolean noKnockback, block, keepSprint, blind, noSlow, blockHit, prey, modern, near, lock, snap, eats, cut, timed, even, freezes, fightLag;
    /** Honest meals: now and then; clicking the ground meanwhile, as 1.7 players can; or broken off without the server knowing. */
    boolean meals, punches, ghosts;
    /** A bad connection: now and then nothing arrives for a while. One in so many ticks; 0 never. */
    int stutter;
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
    int hurt = -100, swung = -100, clicked = -100, useLeft, nextClick, strafe = 1;
    Item item = Item.SWORD;
    /** Ticks for which nothing more arrives from them, and since when they are in the air after a hit. */
    int held, flying = -1, liftAt = -1;
    /** Ticks left of an honest meal, when it breaks off, and whether only the server still believes in it. */
    int meal, mealBreaks, nextMeal = 60;
    boolean ghost;
    double shownX, shownY = 64, shownZ;
    float shownYaw, shownPitch;
    boolean shownGround = true, shownSprint, shownSneak, shownUse, owed;
    Item shownItem = Item.SWORD;
    java.util.function.DoubleUnaryOperator floor = at -> 64;
    /** How high they step up without a jump, and whether they claim to stand while they fall. */
    double climbs = 0.6;
    boolean claims;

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
      }
      double accel = ground ? (sprint ? 0.13 : 0.1) : (sprint ? 0.026 : 0.02);
      forward *= 0.98;
      side *= 0.98;
      double len = Math.max(1, Math.sqrt(forward * forward + side * side)), sin = Math.sin(Math.toRadians(yaw)), cos = Math.cos(Math.toRadians(yaw));
      vx += (side * cos - forward * sin) / len * accel;
      vz += (forward * cos + side * sin) / len * accel;
      x += vx;
      y += vy;
      z += vz;
      double low = floor.applyAsDouble(x);
      if (ground && vy <= 0 && low > y && low - (y - vy) <= climbs) y = low; // stairs and slabs
      if (y < low - 0.01 && y - vy < low - 0.01) { x -= vx; vx = 0; low = floor.applyAsDouble(x); } // against a step
      if (y <= low) { y = low; vy = 0; ground = true; } else ground = false;
      double friction = ground ? 0.546 : 0.91; // braked by what they stand on after the step
      vx *= friction;
      vz *= friction;
      vy = ground ? 0 : (vy - 0.08) * 0.98;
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
  private final java.util.Set<String> cover = new java.util.HashSet<>();
  private boolean roofed, pool;
  /** The height of the land by x; nothing: flat. */
  private java.util.function.DoubleUnaryOperator land;

  private CheatWatchChecks(long seed) {
    random = new Random(seed);
    watch = new CheatWatch(new CheatWatch.Blocks() {
      @Override public boolean full(int x, int y, int z) { return land == null ? solid(x, y, z) : y + 1 <= land.applyAsDouble(x + 0.5); }
      @Override public boolean liquid(int x, int y, int z) { return pool && y <= 63 && y > 58; }
      @Override public boolean solid(int x, int y, int z) {
        if (pool) return y <= 58;
        if (land != null) return y < land.applyAsDouble(x + 0.5);
        return roofed && y == 66 || cover.contains(x + " " + y + " " + z) || (deep ? y == 63 : y <= 63);
      }
      @Override public boolean special(int x, int y, int z) { return liquid(x, y, z); }
    }, (p, check, why) -> { found.merge(check, 1, Integer::sum); who.add(p.name + " " + check + " " + why); });
  }

  /** What the server tells others at the end of its tick, then what arrives here. */
  private void send(List<Event> events) {
    for (Body b : bodies) {
      if (b.held > 0) b.held--;
      else if (b.kind.stutter > 0 && random.nextInt(b.kind.stutter) == 0) b.held = 3 + random.nextInt(14);
      if (b.held == 0) { b.shownX = b.x; b.shownY = b.y; b.shownZ = b.z; b.shownYaw = b.yaw; b.shownPitch = b.pitch; b.shownGround = b.ground || b.claims && b.vy < -0.3; b.shownSprint = b.sprint; b.shownSneak = b.sneak; b.shownUse = b.use || b.ghost; b.shownItem = b.item; }
      b.past.addFirst(new double[] {b.shownX, b.shownY, b.shownZ}); // where the others see them
      if (b.past.size() > 20) b.past.removeLast();
    }
    for (Body b : bodies) {
      if (time % 2 != 0 && b.shownSprint == b.seenSprint && b.shownUse == b.seenUse && b.shownSneak == b.seenSneak) continue;
      boolean moved = Math.abs(b.shownX - b.sentX) >= 0.125 || Math.abs(b.shownY - b.sentY) >= 0.125 || Math.abs(b.shownZ - b.sentZ) >= 0.125 || time % 60 == 0;
      boolean turned = Math.abs(b.shownYaw - b.sentYaw) >= 5.625 || Math.abs(b.shownPitch - b.sentPitch) >= 5.625;
      if (moved) { b.sentX = Math.floor(b.shownX * 32) / 32; b.sentY = Math.floor(b.shownY * 32) / 32; b.sentZ = Math.floor(b.shownZ * 32) / 32; }
      if (turned) { b.sentYaw = b.shownYaw; b.sentPitch = b.shownPitch; }
      final double x = b.sentX, y = b.sentY, z = b.sentZ;
      final float yaw = b.sentYaw, pitch = b.sentPitch;
      final boolean g = b.shownGround, sp = b.shownSprint, sn = b.shownSneak, u = b.shownUse, any = moved || turned;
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
        b.seenSprint, b.seenSneak, b.seenUse, b.shownItem, false);
    watch.endTick();
    time++;
  }

  private void swing(Body b, List<Event> events) {
    if (time - b.swung < 3 || b.held > 0) return;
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
      a.flying = 0;
    }
    if (a.flying >= 0 && a.kind.cut && ++a.flying == 3) { a.vx *= 0.1; a.vz *= 0.1; }
    if (a.ground) a.flying = -1;
    boolean could = !a.use || a.kind.block || a.kind.eats;
    if (a.kind.eats) { a.use = time % 45 < 32; a.item = a.use ? Item.USABLE : Item.SWORD; }
    if (a.kind.meals) meal(a, events);
    if (a.kind.timed) { if (v.nextClick - time <= 1 && time - a.hurt >= 9) { if (!a.use) a.useLeft = 4; a.use = true; } }
    if (a.kind.block) a.use = true;
    else if (a.useLeft > 0 && --a.useLeft == 0) a.use = false;
    if (a.meal > 0) could = !a.use;
    a.sprint = !a.slowed && (!a.use || a.kind.noSlow || a.kind.modern && a.sprint);
    a.slowed = false;
    // what they did while the line was dead arrives now, wherever everybody is by then
    boolean owed = a.owed && a.held == 0 && gap(a, v.ago(0)) < 6;
    if (a.held == 0) a.owed = false;
    if (owed || could && !a.kind.prey && time >= a.nextClick && (!a.kind.near || gap(a, target) < 4)) {
      a.nextClick = time + 1 + random.nextInt(3);
      swing(a, events);
      boolean charged = !a.kind.modern || time - a.clicked >= 11; // the attack cooldown of 1.9 and newer
      a.clicked = time;
      boolean aimed = a.kind.blind || (a.kind.snap ? time % 12 < 2 : Math.abs(diff) < 25);
      if (a.held > 0) a.owed |= aimed && gap(a, target) <= a.kind.reach;
      else if (owed || aimed && gap(a, target) <= a.kind.reach) {
        if (time - v.hurt >= 10) {
          v.hurt = time;
          events.add(w -> w.hurt(v.id));
          double dx = v.x - a.x, dz = v.z - a.z, d = Math.max(0.01, Math.sqrt(dx * dx + dz * dz)), more = a.sprint ? 0.5 : 0;
          double sin = -Math.sin(Math.toRadians(a.yaw)), cos = Math.cos(Math.toRadians(a.yaw));
          v.knock.add(new double[] {ping, v.vx / 2 + dx / d * 0.4 + sin * more, 0.4 + (more > 0 ? 0.1 : 0) - (v.ground ? 0 : 0.1), v.vz / 2 + dz / d * 0.4 + cos * more});
        }
        if (a.sprint && !a.kind.keepSprint && charged) { a.vx *= 0.6; a.vz *= 0.6; a.sprint = false; a.slowed = random.nextBoolean(); }
        if (a.kind.blockHit && a.useLeft == 0) { a.use = true; a.useLeft = a.kind.even ? 4 : 1 + random.nextInt(4); }
      }
    }
    if (random.nextInt(25) == 0) a.strafe = random.nextInt(3) - 1;
    a.move(1, a.strafe * 0.98, random.nextInt(a.kind.blockHit ? 30 : 12) == 0);
  }

  private void meal(Body a, List<Event> events) {
    if (a.meal == 0) {
      if (time < a.nextMeal || a.use) return;
      a.meal = 32;
      a.mealBreaks = a.kind.ghosts && random.nextInt(6) == 0 ? 4 + random.nextInt(20) : -1;
      a.use = true;
      a.useLeft = 0;
      a.item = Item.USABLE;
      return;
    }
    if (32 - a.meal == a.mealBreaks) { a.use = false; a.ghost = true; }
    if (a.use && a.kind.punches) {
      a.pitch = 28 + (float) (random.nextGaussian() * 6);
      swing(a, events);
    }
    if (--a.meal > 0) return;
    a.use = a.ghost = false;
    a.item = Item.SWORD;
    a.nextMeal = time + 60 + random.nextInt(160);
  }

  /** Two against one, all of them eating; now and then an arrow or a fall hurts the one, which is nobody's hit. */
  private static CheatWatchChecks dinner(long seed, Kind kind, int ticks, boolean instant) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    c.watch.instant = instant;
    if (instant) c.watch.care = 0.7;
    Body a = new Body(1, kind, 0, 0), v = new Body(2, kind, 6, 0), mate = new Body(3, kind, 0, 4);
    c.bodies.add(mate);
    c.bodies.add(a);
    c.bodies.add(v);
    int ping = 1 + (int) (seed % 5);
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      c.fight(mate, v, ping, events);
      c.fight(a, v, ping, events);
      if (c.random.nextInt(400) == 0 && t - v.hurt >= 10) { v.hurt = t; events.add(w -> w.hurt(v.id)); }
      c.fight(v, a, ping, events);
      c.send(events);
    }
    return c;
  }

  /** Keep sprint is off unless somebody wants it: it cannot tell these players from cheaters. */
  private static CheatWatchChecks newer(CheatWatchChecks c) {
    c.who.removeIf(s -> s.contains(" KEEP_SPRINT "));
    return c;
  }

  private static CheatWatchChecks duel(long seed, Kind cheat, int ticks) { return duel(seed, cheat, ticks, false); }

  /** {@code prey}: the other one never hits back. */
  private static CheatWatchChecks duel(long seed, Kind cheat, int ticks, boolean prey) { return duel(seed, cheat, ticks, prey, false); }

  private static CheatWatchChecks duel(long seed, Kind cheat, int ticks, boolean prey, boolean instant) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    c.watch.instant = instant;
    if (instant) c.watch.care = 0.7;
    Kind legit = new Kind();
    legit.prey = prey;
    legit.blockHit = seed % 2 == 0;
    Body a = new Body(1, cheat, 0, 0), v = new Body(2, legit, 6, 0);
    legit.stutter = cheat.stutter;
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

  /** 0 a run with many jumps by hand, 1 up and down steps, 2 under a low roof, 3 hops too fast, 4 lands too early, 5 turns in the air. */
  private static CheatWatchChecks run(long seed, int how, int ticks, int stutter) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Kind k = new Kind();
    k.stutter = stutter;
    Body b = new Body(1, k, 0.5, 0.5);
    if (how == 1) b.floor = at -> 64 + Math.floorMod((int) Math.floor(at / 7), 3);
    c.roofed = how == 2;
    c.bodies.add(b);
    c.bodies.add(new Body(2, new Kind(), 0.5, 40));
    b.yaw = -90;
    double aim = -90, side = 0;
    int still = 0;
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      if (t % 200 == 0) events.add(w -> w.hurt(2));
      if (how != 1 && c.random.nextInt(30) == 0) aim += c.random.nextGaussian() * 60;
      b.yaw += (float) Math.max(-35, Math.min(35, (aim - b.yaw) * 0.4));
      if (c.random.nextInt(8) == 0) side = c.random.nextInt(3) - 1;
      if (how >= 3) side = 0;
      if (still > 0) still--;
      else if (c.random.nextInt(300) == 0) still = 10 + c.random.nextInt(30);
      b.sprint = still == 0;
      boolean jump = still == 0 && (how != 0 || c.random.nextInt(4) > 0);
      if (how == 5 && !b.ground && b.vy < 0 && b.vy > -0.1) { double v = Math.hypot(b.vx, b.vz); double way = Math.toRadians(b.yaw + 95); b.vx = -Math.sin(way) * v; b.vz = Math.cos(way) * v; }
      b.move(still > 0 ? 0 : 1, side, jump);
      if (how == 3 && still == 0) { b.x -= Math.sin(Math.toRadians(b.yaw)) * 0.09; b.z += Math.cos(Math.toRadians(b.yaw)) * 0.09; }
      if (how == 4 && !b.ground && b.vy < 0.1) b.vy = -0.6;
      if (c.roofed && b.y > 64.2) { b.y = 64.2; b.vy = Math.min(0, b.vy); }
      c.send(events);
    }
    return c;
  }

  /** Steps, slabs, stairs, a drop of three and one of ten, and the way up again. */
  private static double hills(double x) {
    double at = Math.floorMod((int) Math.floor(x * 2), 160) / 2.0;
    double h = at < 7 ? 0 : at < 14 ? 1 : at < 21 ? 2 : at < 22 ? 2.5 : at < 29 ? 3 : at < 36 ? 0 : at < 40 ? Math.floor((at - 36) * 2) / 2 : at < 47 ? 4 : at < 54 ? -6 : at < 78 ? -5 + Math.floor((at - 54) / 4) : 0;
    return 64 + h;
  }

  /**
   * Over land: 0 by the rules, 1 claims to stand while falling, 2 steps up whole blocks, 3 walks through hills, 4 walks on
   * water, 5 swims, 6 bends the head too far, 7 rises.
   */
  private static CheatWatchChecks hike(long seed, int how, int ticks, int stutter) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Kind k = new Kind();
    k.stutter = stutter;
    Body b = new Body(1, k, 0.5, 0.5);
    b.yaw = -90;
    if (how == 4 || how == 5) c.pool = true;
    else {
      c.land = CheatWatchChecks::hills;
      if (how != 3) b.floor = x -> Math.max(hills(x - 0.3), hills(x + 0.3));
    }
    if (how == 2) b.climbs = 1.1;
    b.claims = how == 1;
    c.bodies.add(b);
    c.bodies.add(new Body(2, new Kind(), 0.5, 40));
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      if (t % 200 == 0) events.add(w -> w.hurt(2));
      if (t % 400 == 10) events.add(w -> w.hurt(1)); // only who fought lately is looked at for speed and flying
      b.sprint = how != 5 && c.random.nextInt(400) > t % 400;
      if (how == 6) b.pitch = 120 + c.random.nextInt(50);
      if (how == 5) {
        b.x += 0.1;
        b.y = 63.45 + 0.13 * Math.sin(t * 0.5 + seed) + c.random.nextGaussian() * 0.03;
        b.ground = false;
      } else if (how == 7) {
        b.x += 0.02;
        b.y = 90 + t % 400 * 0.15;
        b.ground = false;
      } else {
        boolean ahead = how != 2 && how != 3 && hills(b.x + 1.1) > b.y + 0.6;
        b.move(1, 0, ahead || how != 4 && c.random.nextInt(25) == 0);
      }
      c.send(events);
    }
    return c;
  }

  /** Bridges straight on, one way: 0 sneaks by hand, 1 by hand and very well, 2 sneaks by machine, 3 held at the edge by a machine, 4 jumps backwards at sprint speed, 5 no sneaking, uneven. */
  private static CheatWatchChecks along(long seed, int how, int ticks, int stutter) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    c.deep = true;
    Kind k = new Kind();
    k.stutter = stutter;
    Body b = new Body(1, k, 0.5, 0.5);
    b.item = Item.BLOCK;
    b.pitch = 78;
    b.yaw = 90; // goes backwards, to +x
    c.bodies.add(b);
    int last = 0, stand = 0, rest = 0;
    double when = 0.2;
    for (int t = 0; t < ticks; t++) {
      List<Event> events = new ArrayList<>();
      double past = b.x - Math.floor(b.x);
      int block = (int) Math.floor(b.x);
      boolean at = block != last;
      if (how <= 2) {
        if (!b.sneak && at && past >= when) b.sneak = true;
        if (!b.sneak && how < 2 && !at && past > 1 + when) b.sneak = true; // too early
        if (b.sneak && at && (how == 2 || past > 0.22 || c.random.nextInt(3) == 0)) {
          last = block;
          c.swing(b, events);
          events.add(w -> w.placed(block, 63, 0));
          stand = how == 2 ? 2 : 2 + c.random.nextInt(how == 1 ? 3 : 5);
          when = how == 2 ? 0.15 : how == 1 ? 0.14 + c.random.nextGaussian() * 0.09 : 0.08 + c.random.nextGaussian() * 0.15;
        } else if (b.sneak && stand > 0 && --stand == 0) b.sneak = false;
        b.move(-1, 0, false);
      } else if (how == 4) {
        b.sprint = true;
        if (b.ground) { b.vx += 0.2; }
        b.move(-1.25, 0, true);
        if (b.ground) b.vx += 0.1;
        if (at) { last = block; c.swing(b, events); events.add(w -> w.placed(block, 63, 0)); }
      } else {
        boolean wait = how == 3 && at && past > 0.26;
        if (how == 5 && c.random.nextInt(25) == 0) rest = 1 + c.random.nextInt(6);
        if (wait) { b.vx = 0; b.x = Math.floor(b.x) + 0.28; }
        if (rest > 0) rest--;
        b.move(rest > 0 || wait ? 0 : -1, 0, false);
        if (wait && stand++ >= c.random.nextInt(3) || how == 5 && at) {
          stand = 0;
          last = block;
          c.swing(b, events);
          events.add(w -> w.placed(block, 63, 0));
        }
      }
      c.send(events);
    }
    return c;
  }

  /** Breaks beds: 0 the cover first, then the bed, 1 the bed through its cover, 2 an open bed without looking, 3 by hand but over a bad line. */
  private static CheatWatchChecks beds(long seed, int how, int beds) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Kind k = new Kind();
    k.stutter = how == 3 ? 60 : 0;
    Body b = new Body(1, k, 0.5, 0.5);
    b.item = Item.OTHER;
    c.bodies.add(b);
    for (int t = 0; t < 30; t++) c.send(new ArrayList<>());
    for (int n = 0; n < beds; n++) {
      int z = 3;
      c.cover.clear();
      c.cover.add("0 64 3");
      if (how != 2) for (String at : new String[] {"1 64 3", "-1 64 3", "0 64 4", "0 64 2", "0 65 3"}) c.cover.add(at);
      for (int part = how == 0 || how == 3 ? 0 : 1; part < 2; part++) {
        int bz = part == 0 ? 2 : z;
        b.yaw = how == 2 ? 120 : (float) (c.random.nextGaussian() * 5);
        b.pitch = part == 0 ? 30 : 20;
        for (int i = 0; i < 15; i++) c.send(new ArrayList<>());
        for (int stage = 0; stage < 10; stage++) {
          int at = stage;
          List<Event> events = new ArrayList<>();
          events.add(w -> w.mining(1, 0, 64, bz, at));
          c.swing(b, events);
          c.send(events);
          c.send(new ArrayList<>());
        }
        List<Event> events = new ArrayList<>();
        events.add(w -> w.mining(1, 0, 64, bz, -1));
        events.add(w -> w.gone(0, 64, bz));
        c.cover.remove("0 64 " + bz);
        c.send(events);
      }
      for (int i = 0; i < 100 + c.random.nextInt(200); i++) c.send(new ArrayList<>());
    }
    return c;
  }

  /** Throws potions: 0 by hand, 1 by hand and very fast, 2 by machine. */
  private static CheatWatchChecks potions(long seed, int how, int count) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Body b = new Body(1, new Kind(), 0.5, 0.5);
    b.pitch = 80;
    c.bodies.add(b);
    for (int t = 0; t < 30; t++) c.send(new ArrayList<>());
    for (int n = 0; n < count; n++) {
      int show = how == 0 ? 1 + c.random.nextInt(4) : how == 1 ? c.random.nextInt(8) == 0 ? 1 : 0 : 0;
      int empty = how == 2 ? 2 : how == 1 ? 1 + c.random.nextInt(3) : 2 + c.random.nextInt(6);
      if (show > 0) b.item = Item.POTION;
      for (int i = 0; i < show; i++) c.send(new ArrayList<>());
      List<Event> events = new ArrayList<>();
      events.add(w -> w.potion(b.x, b.y + 1.5, b.z));
      b.item = Item.NONE;
      c.send(events);
      for (int i = 1; i < empty; i++) c.send(new ArrayList<>());
      b.item = Item.SWORD;
      for (int i = 0; i < 6 + c.random.nextInt(60); i++) c.send(new ArrayList<>());
    }
    return c;
  }

  /** Two who meet, fight, part and meet again. Somebody else walks about all the time. */
  private static CheatWatchChecks meetings(long seed, Kind kind, int times) {
    CheatWatchChecks c = new CheatWatchChecks(seed);
    Kind other = new Kind();
    other.stutter = kind.stutter;
    Body a = new Body(1, kind, 0, 0), v = new Body(2, other, 6, 0), third = new Body(3, new Kind(), 30, 30);
    c.bodies.add(a);
    c.bodies.add(v);
    c.bodies.add(third);
    int ping = 1 + (int) (seed % 5);
    for (int n = 0; n < times; n++) {
      for (int t = 0; t < 1000; t++) {
        List<Event> events = new ArrayList<>();
        boolean fights = t < 400;
        if (kind.fightLag && fights && a.held == 0 && c.random.nextInt(22) == 0) a.held = 6 + c.random.nextInt(8);
        if (kind.freezes && fights && a.held == 0 && a.shownX == a.x) a.held = 14;
        if (fights) {
          c.fight(a, v, ping, events);
          c.fight(v, a, ping, events);
        } else for (Body b : new Body[] {a, v}) {
          if (t == 400) b.yaw = b == a ? 90 : -90;
          if (t == 700) b.yaw += 180;
          b.use = false;
          b.sprint = true;
          b.move(1, 0, c.random.nextInt(20) == 0);
        }
        third.yaw += 4;
        third.sprint = true;
        third.move(1, 0, false);
        c.send(events);
      }
      if (n % 1 == 0) { v.x = a.x + 6; v.z = a.z; }
    }
    return c;
  }

  private interface Run { CheatWatchChecks go(long seed); }

  private static int count(String title, Check want, int runs, Run run) {
    int hit = 0, wrong = 0;
    Map<String, Integer> all = new java.util.TreeMap<>();
    for (CheatWatchChecks c : java.util.stream.IntStream.range(0, runs).parallel().mapToObj(run::go).collect(java.util.stream.Collectors.toList())) {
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
    return want == null || wrong > 0 ? wrong : hit * 10 >= runs * 3 ? 0 : 1; // a short fight may not show enough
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
    for (int mode = 0; mode < 4; mode++) { // 1.9 and newer: only a charged hit slows, sprinting goes on while an item is in use
      final boolean near = mode % 2 == 1, instant = mode > 1;
      String on = ", newer version" + (near ? ", clicks when near" : "") + (instant ? ", instant" : "");
      bad += count("legit combos" + on, null, runs, s -> newer(duel(s, kind(k -> { k.modern = true; k.near = near; k.blockHit = s % 3 == 0; }), 12000, true, instant)));
      bad += count("legit fights" + on, null, runs, s -> newer(duel(s, kind(k -> { k.modern = true; k.near = near; k.blockHit = s % 3 == 0; }), 12000, false, instant)));
      bad += count("legit meals" + on, null, runs, s -> newer(dinner(s, kind(k -> { k.meals = k.modern = true; k.near = near; }), 12000, instant)));
    }
    bad += count("aura without aim", Check.KILL_AURA, runs, s -> duel(s, kind(k -> k.blind = true), two * 2));
    bad += count("no slowdown", Check.NO_SLOW, runs, s -> duel(s, kind(k -> { k.block = true; k.noSlow = true; }), two));
    bad += count("aim lock", Check.AIM_LOCK, runs, s -> duel(s, kind(k -> k.lock = true), two * 2));
    bad += count("silent aim", Check.SILENT_AIM, runs, s -> duel(s, kind(k -> k.snap = true), two * 2));
    bad += count("aura while eating", Check.KILL_AURA, runs, s -> duel(s, kind(k -> k.eats = true), two * 2));
    for (int mode = 0; mode < 2; mode++) {
      final boolean instant = mode == 1;
      String on = instant ? ", instant" : "";
      bad += count("legit meals" + on, null, runs * 2, s -> dinner(s, kind(k -> k.meals = true), 12000, instant));
      bad += count("legit meals, clicking the ground" + on, null, runs * 2, s -> dinner(s, kind(k -> k.meals = k.punches = true), 12000, instant));
      bad += count("legit meals, some broken off" + on, null, runs * 2, s -> dinner(s, kind(k -> k.meals = k.ghosts = true), 12000, instant));
    }
    bad += count("legit mining", null, runs, s -> mine(s, 9, two));
    bad += count("fast mining", Check.FAST_MINING, runs, s -> mine(s, 7, two));
    bad += count("bridge assist", Check.BRIDGE_ASSIST, runs, s -> bridge(s, 3, two));
    bad += count("scaffold", Check.SCAFFOLD, runs, s -> bridge(s, 4, two));
    int bad2 = 0;
    for (int line : new int[] {0, 150, 40}) {
      final int l = line;
      String on = l == 0 ? "" : ", bad line " + l;
      if (l > 0) bad2 += count("legit fights" + on, null, runs * 2, s -> duel(s, kind(k -> { k.blockHit = s % 3 == 0; k.stutter = l; }), 12000));
      for (int how = 0; how < 3; how++) { final int h = how; bad2 += count("legit run " + how + on, null, runs * 2, s -> run(s, h, 12000, l)); }
      for (int how : new int[] {0, 1, 5}) { final int h = how; bad2 += count("legit straight bridge " + how + on, null, runs * 2, s -> along(s, h, 12000, l)); }
      bad2 += count("legit meetings" + on, null, runs, s -> meetings(s, kind(k -> { k.blockHit = s % 2 == 0; k.stutter = l; }), 20));
    }
    for (int line : new int[] {0, 150, 40}) {
      final int l = line;
      bad2 += count("legit hills" + (l == 0 ? "" : ", bad line " + l), null, runs * 3, s -> hike(s, 0, 12000, l));
      bad2 += count("legit swimming" + (l == 0 ? "" : ", bad line " + l), null, runs, s -> hike(s, 5, 6000, l));
    }
    bad2 += count("stands while falling", Check.NO_FALL, runs, s -> hike(s, 1, two, 0));
    bad2 += count("steps up blocks", Check.STEP, runs, s -> hike(s, 2, two, 0));
    bad2 += count("walks through hills", Check.PHASE, runs, s -> hike(s, 3, two, 0));
    bad2 += count("walks on water", Check.WATER, runs, s -> hike(s, 4, two, 0));
    bad2 += count("head too far", Check.VIEW, runs, s -> hike(s, 6, two, 0));
    bad2 += count("rises", Check.FLY, runs, s -> hike(s, 7, two, 0));
    for (int how : new int[] {0, 3}) { final int h = how; bad2 += count("legit beds " + how, null, runs, s -> beds(s, h, 30)); }
    for (int how = 0; how < 2; how++) { final int h = how; bad2 += count("legit potions " + how, null, runs * 2, s -> potions(s, h, 100)); }
    bad2 += count("hops too fast", Check.HOP, runs, s -> run(s, 3, two, 0));
    bad2 += count("lands too early", Check.HOP, runs, s -> run(s, 4, two, 0));
    bad2 += count("turns in the air", Check.HOP, runs, s -> run(s, 5, two, 0));
    bad2 += count("sneaks by machine", Check.BRIDGE_ASSIST, runs, s -> along(s, 2, two, 0));
    bad2 += count("held at the edge", Check.SAFE_WALK, runs, s -> along(s, 3, two, 0));
    bad2 += count("jumps backwards", Check.SCAFFOLD, runs, s -> along(s, 4, two, 0));
    bad2 += count("beds through the cover", Check.NUKER, runs, s -> beds(s, 1, 6));
    bad2 += count("beds without looking", Check.NUKER, runs, s -> beds(s, 2, 6));
    bad2 += count("potions by machine", Check.AUTO_POTION, runs, s -> potions(s, 2, 40));
    bad2 += count("knockback cut short", Check.KNOCKBACK, runs, s -> duel(s, kind(k -> k.cut = true), two * 2));
    bad2 += count("sword up right before a hit", Check.AUTOBLOCK, runs, s -> duel(s, kind(k -> k.timed = true), two * 2));
    count("equal blocks (needs many, not required)", Check.AUTOBLOCK, runs, s -> duel(s, kind(k -> { k.blockHit = true; k.even = true; }), two * 2));
    bad2 += count("freezes in fights", Check.FAKE_LAG, runs, s -> meetings(s, kind(k -> k.freezes = true), 4));
    bad2 += count("lags in fights only", Check.FAKE_LAG, runs, s -> meetings(s, kind(k -> k.fightLag = true), 12));
    return bad + bad2 == 0;
  }

  public static void main(String[] args) {
    System.out.println(check(args.length > 0 ? Integer.parseInt(args[0]) : 20) ? "ok" : "NOT ok");
  }
}
