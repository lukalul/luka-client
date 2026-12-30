package dev.cbui.feature.cheatwatch;

import dev.cbui.feature.cheatwatch.CheatWatch.Player;
import dev.cbui.feature.cheatwatch.CheatWatch.State;
import dev.cbui.feature.cheatwatch.MoreChecks.Sign;

/**
 * Ways of moving that the game itself never produces, whatever the player does: standing on the ground while falling,
 * going up a whole block without a jump, walking inside blocks or on top of water, and a head bent over backwards.
 */
final class MoveChecks {
  /** What is remembered of one player. */
  static final class Track {
    private int fellAt = -1000, waterAt = -1000, bent;
    private double inside;
  }

  private final CheatWatch w;

  MoveChecks(CheatWatch w) { this.w = w; }

  void tick(Player p) {
    if (!p.has(w.tick - 22)) return;
    State s = p.at(w.tick), b = p.at(w.tick - 1);
    view(p, s);
    if (w.tick - p.jumped < 20 || w.tick - w.exploded < 40) {
      p.way.inside = 0;
      return;
    }
    if (s.moved == w.tick) {
      int ticks = w.tick - b.moved; // since the place before this one arrived
      if (ticks >= 1 && ticks <= 4) {
        fall(p, s, b, ticks);
        step(p, s, b, ticks);
      }
      inside(p, s, b);
    }
    water(p, s);
  }

  /** The server passes on whether a player's own game says it stands. While falling through open air it never does. */
  private void fall(Player p, State s, State b, int ticks) {
    double speed = (b.y - s.y) / ticks;
    if (!s.ground || speed < 0.5 || w.odd(p, 10) || !open(s)) return;
    boolean again = w.tick - p.way.fellAt <= 5;
    p.way.fellAt = w.tick;
    w.more.proof(p, Sign.NO_FALL, again ? 1 : 0.5, "claims to stand while falling");
  }

  /** Nothing at all from the feet down to a block and a half below them. */
  private boolean open(State s) {
    for (double dx = -0.4; dx <= 0.4; dx += 0.4) for (double dz = -0.4; dz <= 0.4; dz += 0.4)
      for (int y = floor(s.y - 1.5); y <= floor(s.y + 0.2); y++) if (w.blocks.any(floor(s.x + dx), y, floor(s.z + dz))) return false;
    return true;
  }

  /** A jump onto a block takes eight ticks and leaves the ground in between; stairs and slabs are gone up without one. */
  private void step(Player p, State s, State b, int ticks) {
    double up = s.y - b.y;
    if (up < 0.9 || up > 2.6 || ticks > 3 || !s.ground || !b.ground || w.tick - p.hurt < 12 || w.odd(p, 10)) return;
    if (!stands(s) || !stands(b) || w.caughtUp(p, w.tick - 12)) return;
    for (int x = floor(Math.min(s.x, b.x) - 0.8); x <= floor(Math.max(s.x, b.x) + 0.8); x++)
      for (int z = floor(Math.min(s.z, b.z) - 0.8); z <= floor(Math.max(s.z, b.z) + 0.8); z++)
        for (int y = floor(b.y - 0.1); y <= floor(s.y + 0.1); y++) if (w.blocks.any(x, y, z) && !w.blocks.full(x, y, z)) return;
    w.more.proof(p, Sign.STEP, 1, "walks up a whole block without jumping");
  }

  private boolean stands(State s) {
    if (Math.abs(s.y - Math.rint(s.y)) > 0.05) return false;
    int y = (int) Math.rint(s.y) - 1;
    for (double dx = -0.3; dx <= 0.3; dx += 0.3) for (double dz = -0.3; dz <= 0.3; dz += 0.3) if (w.blocks.full(floor(s.x + dx), y, floor(s.z + dz))) return true;
    return false;
  }

  /** Legs and head in full blocks, and still going. Somebody a block fell on or closed round does not get far. */
  private void inside(Player p, State s, State b) {
    int x = floor(s.x), z = floor(s.z);
    if (!w.blocks.full(x, floor(s.y + 0.3), z) || !w.blocks.full(x, floor(s.y + 1.4), z)) {
      p.way.inside = 0;
      return;
    }
    p.way.inside += Math.hypot(s.x - b.x, s.z - b.z);
    if (p.way.inside < 1.2) return;
    p.way.inside = 0;
    w.more.proof(p, Sign.PHASE, 1, "walks through blocks");
  }

  /** On top of the water at one height for a second. A swimmer's feet hang half a block below it and bob. */
  private void water(Player p, State s) {
    if (w.tick - p.way.waterAt < 20 || !onWater(s)) return;
    double low = s.y, high = s.y, way = 0;
    for (int i = w.tick - 20; i <= w.tick; i++) {
      State o = p.at(i), before = p.at(i - 1);
      if (o.busy || !onWater(o)) return;
      low = Math.min(low, o.y);
      high = Math.max(high, o.y);
      way += Math.hypot(o.x - before.x, o.z - before.z);
    }
    if (high - low > 0.15 || way < 2.5) return;
    p.way.waterAt = w.tick;
    w.more.proof(p, Sign.WATER, 1, "walks on water");
  }

  private boolean onWater(State s) {
    if (!w.blocks.liquid(floor(s.x), floor(s.y - 0.2), floor(s.z)) || w.blocks.liquid(floor(s.x), floor(s.y + 0.3), floor(s.z))) return false;
    for (double dx = -0.8; dx <= 0.8; dx += 0.8) for (double dz = -0.8; dz <= 0.8; dz += 0.8) for (double dy = -0.2; dy <= 0.1; dy += 0.3)
      if (w.blocks.any(floor(s.x + dx), floor(s.y + dy), floor(s.z + dz))) return false; // a lily pad, a shore
    return true;
  }

  /** The game stops the view at straight up and straight down. */
  private void view(Player p, State s) {
    if (Math.abs(s.pitch) <= 91.5) return;
    if (++p.way.bent % 5 == 0) w.more.proof(p, Sign.VIEW, 1, "looks further up or down than the game allows");
  }

  private static int floor(double v) { return (int) Math.floor(v); }
}
