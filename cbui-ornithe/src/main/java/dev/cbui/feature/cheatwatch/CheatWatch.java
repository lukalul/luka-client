package dev.cbui.feature.cheatwatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Judges other players by what a 1.8.9 server sends about them. That is little: positions every second tick and only
 * after 1/8 block, angles in steps of about 6 degrees, at most one arm swing every third tick, and never who hit whom.
 * So click speed and small aim help cannot be judged and have no check, a hit is only counted when exactly one player
 * can have made it (or the server told of the swing and the hurt in one breath), and every check needs the same thing several times. Knows nothing of the game's classes.
 */
public final class CheatWatch {
  public enum Check {
    KILL_AURA("Kill aura", 4), AUTOBLOCK("Autoblock", 5), REACH("Reach", 3), KNOCKBACK("Less knockback", 5),
    KEEP_SPRINT("Keep sprint", 4), NO_SLOW("No slowdown", 3), SCAFFOLD("Scaffold", 2), BRIDGE_ASSIST("Bridge assist", 9),
    SILENT_AIM("Silent aim", 4), AIM_LOCK("Aim lock", 3), FAST_MINING("Fast mining", 4), MINE_THROUGH("Mines through players", 4),
    SPEED("Speed", 3), FLY("Fly", 2),
    // judged in MoreChecks, which counts in its own way
    HOP("Bunny hop", 0), SAFE_WALK("Safewalk", 0), NUKER("Bed breaker", 0), AUTO_POTION("Auto potion", 0), FAKE_LAG("Fake lag", 0),
    NO_FALL("No fall", 0), STEP("Step", 0), PHASE("Phase", 0), WATER("Water walk", 0), VIEW("Impossible view", 0);

    public final String label;
    final double need;

    Check(String label, double need) {
      this.label = label;
      this.need = need;
    }
  }

  public enum Item { SWORD, BLOCK, USABLE, THROWN, POTION, OTHER, NONE }

  public interface Blocks {
    /** A full block that stops players and sight. */
    boolean full(int x, int y, int z);
    /** Anything a player can stand on or bump into. */
    boolean solid(int x, int y, int z);
    /** Water, webs, ladders, ice, slime and the like: movement here is not judged. */
    boolean special(int x, int y, int z);
    /** Anything a crosshair stops at: everything but air and liquids. */
    default boolean any(int x, int y, int z) { return solid(x, y, z); }
    /** Water or lava. */
    default boolean liquid(int x, int y, int z) { return false; }
    /** Half of a bed. */
    default boolean bed(int x, int y, int z) { return false; }
  }

  public interface Alerts { void alert(Player who, Check check, String why); }

  private static final int KEPT = 64;
  /** How far back the player hit may have been where the attacker saw them (ping), in ticks. */
  private static final int PING = 12;
  private static final int AIM_DELAYS = 8;

  static final class State {
    double x, y, z;
    float yaw, pitch;
    boolean ground, sprint, sneak, use;
    Item item = Item.OTHER;
    /** The last tick a new position arrived. */
    int moved;
    /** Potion, fire, vehicle, water, ice ...: nothing about movement is judged. */
    boolean odd;
    /** Of those, what is about the player and not about the place: potion, fire, vehicle, bed. */
    boolean busy;
  }

  public static final class Player {
    public final int id;
    public final UUID uuid;
    public final String name;
    final boolean self;
    private final State[] states = new State[KEPT];
    private final double[] score = new double[Check.values().length];
    private final int[] scoredAt = new int[Check.values().length], alertedAt = new int[Check.values().length];
    int swung = -1000, hurt = -1000, jumped = -1000, seen;
    private int since = -1, fought = -100000, using, sneakSince;
    final MoreChecks.Track more = new MoreChecks.Track();
    final MoveChecks.Track way = new MoveChecks.Track();
    /** For the alert's text: how many signs since when. */
    private final int[] signs = new int[Check.values().length], signsSince = new int[Check.values().length];
    private int slowWindow, speedWindow, flyWindow, scaffoldWindow, climbWindow, viewWindow, placedAt = -1000;
    /** The player last fought with, and the last player hit. */
    private Player rival, struck;
    private int rivalAt = -1000, struckAt = -1000;
    /** Aim against the rival: the errors for each delay, how often looked at, how far the rival moved round. */
    private final double[] miss = new double[AIM_DELAYS];
    private int looks, evenTurns, turnedAt;
    private double round, lastStep;
    /** For the first signs: ticks in a row, a meal's swings, the last three sneaks (newest first). */
    private int blockTicks, sprintTicks, mealSwings, sneakFrom, sneakEnd = -1000;
    /** The last meals that spoke against them, for the slow and for the quick rule. */
    private int mealAt = -1000, quickMealAt = -100000, slowMealAt = -1000, quickSprintAt = -100000;
    private final int[] sneaks = {99, 99, 99};
    /** The block being mined: the furthest the server's own count got. */
    private int digX, digY, digZ, digFrom, digMost = -1, digEnded = -1;

    Player(int id, UUID uuid, String name, boolean self) {
      this.id = id;
      this.uuid = uuid;
      this.name = name;
      this.self = self;
      for (int i = 0; i < KEPT; i++) states[i] = new State();
      java.util.Arrays.fill(alertedAt, -100000);
    }

    State at(int tick) { return states[tick & KEPT - 1]; }
    /** Only the last 64 ticks are kept. */
    boolean has(int tick) { return since >= 0 && tick >= since && tick > seen - KEPT; }
  }

  private static final class Hit {
    Player attacker, victim;
    int tick;
    /** The server told of the swing and the hurt directly after each other. */
    boolean sure;
  }

  final Blocks blocks;
  private final Alerts alerts;
  final Map<Integer, Player> players = new HashMap<>();
  private final List<Player> hurtNow = new ArrayList<>();
  private final List<Hit> hits = new ArrayList<>();
  /** Hurt players and whose swing came directly before. */
  private final Map<Player, Player> paired = new HashMap<>();
  private Player lastSwing;
  /** Swings of players who were using an item: the player, the tick and the check it speaks for. */
  private final List<Object[]> blockSwings = new ArrayList<>();
  /** Blocks placed under the feet, waiting for {@link #lookedDown}. */
  private final List<Object[]> looks = new ArrayList<>();
  private final Set<Player> pushed = new HashSet<>(), unmoved = new HashSet<>();
  int tick, exploded = -1000;
  private int quietUntil;
  final MoreChecks more = new MoreChecks(this);
  private final MoveChecks moves = new MoveChecks(this);
  /** Splash potions that nobody has thrown yet: the place and the tick. */
  private final List<double[]> potions = new ArrayList<>();
  /** For tests: how often each check said yes and no, and the alerts. */
  private final int[] yes = new int[Check.values().length], no = new int[Check.values().length], told = new int[Check.values().length];
  private int hurts, attributed;
  /** What the needed evidence is multiplied with; larger is more careful. */
  public double care = 1;
  /** Also alert at the first sign, by the simple rules in {@link #first}. */
  public boolean instant;

  public CheatWatch(Blocks blocks, Alerts alerts) {
    this.blocks = blocks;
    this.alerts = alerts;
  }

  public String stats() {
    StringBuilder s = new StringBuilder("tick " + tick + (quiet() ? " quiet" : "") + ", " + players.size() + " players, " + hurts + " hurts, " + attributed + " judged hits");
    for (Check c : Check.values()) s.append(" | ").append(c).append(' ').append(yes[c.ordinal()]).append(" yes ").append(no[c.ordinal()]).append(" no ").append(told[c.ordinal()]).append(" alerts");
    return s.toString();
  }

  public void clear() {
    potions.clear();
    players.clear();
    looks.clear();
    hurtNow.clear();
    hits.clear();
    paired.clear();
    lastSwing = null;
    pushed.clear();
    unmoved.clear();
    quietUntil = tick + 40;
  }

  /** Lag: what arrives now is bunched up, so nothing is judged for a while. */
  public void lag(int ticks) { quietUntil = Math.max(quietUntil, tick + ticks); }

  public void explosion() { exploded = tick; }

  /** A splash potion began to fly. */
  public void potion(double x, double y, double z) { if (potions.size() < 40) potions.add(new double[] {x, y, z, tick}); }

  /** Something else about players or mobs arrived: a swing before it has nothing to do with a hurt after it. */
  public void other() { lastSwing = null; }

  public void swing(int id) {
    Player p = players.get(id);
    lastSwing = p;
    if (p == null) return;
    p.swung = tick;
    State before = p.at(tick - 1);
    // the 1.8 client cannot swing while an item is in use: a legit block-hit lets go for at least one tick
    boolean digging = p.digMost >= 0 && p.digEnded < 0; // older games can mine while they eat or block
    if (!p.self && !quiet() && !digging && p.has(tick - 6) && p.using >= 4 && before.use && before.item != Item.THROWN && before.item != Item.POTION)
      blockSwings.add(new Object[] {p, tick, before.item == Item.USABLE ? Check.KILL_AURA : Check.AUTOBLOCK});
  }

  public void hurt(int id) {
    Player p = players.get(id);
    if (p != null && !hurtNow.contains(p)) {
      hurtNow.add(p);
      // the server handles a swing and its hit one after the other, and tells of them in that order
      if (lastSwing != null && lastSwing != p) paired.put(p, lastSwing);
    }
    lastSwing = null;
  }

  /** A block appeared. It belongs to a player when only one can have placed it. */
  public void placed(int x, int y, int z) {
    Player by = null;
    for (Player p : players.values()) {
      if (tick - p.swung > 4 || !p.has(tick - 7) || p.seen < tick - 1 || !holdsBlock(p)) continue;
      State s = p.at(tick - 1);
      if (sq(s.x - x - 0.5) + sq(s.y + 1 - y) + sq(s.z - z - 0.5) > 36) continue;
      if (by != null) return;
      by = p;
    }
    if (by == null || by.self) return;
    State s = by.at(tick - 1);
    int below = floor(s.y) - y;
    if (below < 1 || below > 2 || Math.abs(s.x - x - 0.5) > 1.3 || Math.abs(s.z - z - 0.5) > 1.3) return;
    by.placedAt = tick;
    more.placedUnder(by);
    if (quiet() || tick - by.jumped < 20 || tick - by.hurt < 20 || s.odd) return;
    looks.add(new Object[] {by, tick});
  }

  /** A view arrives up to a few ticks after the block it placed, so a quick look down is waited for. */
  private void lookedDown() {
    for (Iterator<Object[]> it = looks.iterator(); it.hasNext(); ) {
      Object[] look = it.next();
      Player p = (Player) look[0];
      int at = (Integer) look[1];
      if (tick - at < 5) continue;
      it.remove();
      if (!p.has(at - 6) || p.seen < tick - 1) continue;
      float down = -90;
      for (int i = at - 6; i <= tick; i++) down = Math.max(down, p.at(i).pitch);
      if (down < 25) bad(p, Check.SCAFFOLD, 1, "places blocks below without looking down");
    }
  }

  private boolean holdsBlock(Player p) {
    for (int i = tick - 4; i < tick; i++) if (p.at(i).item == Item.BLOCK) return true;
    return false;
  }

  /** How far a player's block is mined by the server's own count, 0 to 10; anything else: stopped or done. */
  public void mining(int id, int x, int y, int z, int stage) {
    Player p = players.get(id);
    if (p == null || p.self) return;
    boolean there = p.digX == x && p.digY == y && p.digZ == z, same = p.digMost >= 0 && there;
    if (stage < 0 || stage > 10) {
      if (same && p.digEnded < 0) p.digEnded = tick;
      return;
    }
    if (!same || p.digEnded >= 0) {
      more.blow(p, x, y, z, !there, true);
      p.digX = x; p.digY = y; p.digZ = z;
      p.digFrom = tick;
      p.digMost = stage;
      p.digEnded = -1;
      return;
    }
    if (stage <= p.digMost) return;
    more.blow(p, x, y, z, false, false);
    p.digMost = stage;
    if (stage < 2 || quiet() || tick - p.jumped < 20 || !p.has(tick - PING - 2)) return;
    if (hidden(p.at(tick - 1), p, null, x + 0.5, y, z + 0.5, 0.45, 1, tick - 1)) bad(p, Check.MINE_THROUGH, 1, "mines a block behind another player");
    else good(p, Check.MINE_THROUGH, 1);
  }

  /**
   * A block vanished. The server counts along with every miner, so a block that goes long before that count is full was
   * mined too fast, whatever the tool, the enchantments or the lag.
   */
  public void gone(int x, int y, int z) {
    Player by = null;
    for (Player p : players.values()) {
      if (p.digMost < 0 || p.digX != x || p.digY != y || p.digZ != z || p.digEnded >= 0 && tick - p.digEnded > 2) continue;
      if (by != null) { // two at one block: either may have had it
        by.digMost = p.digMost = -1;
        return;
      }
      by = p;
    }
    if (by == null) return;
    int most = by.digMost;
    by.digMost = -1;
    if (tick - by.digFrom < 12 || tick - exploded <= 3) return; // a short count is too coarse
    if (most <= 7) bad(by, Check.FAST_MINING, 1, "blocks break before they are mined through");
    else if (most >= 9) good(by, Check.FAST_MINING, 1);
  }

  /** Where the server says a player is, once a tick. */
  public void sample(int id, UUID uuid, String name, boolean self, double x, double y, double z, float yaw, float pitch,
      boolean ground, boolean sprint, boolean sneak, boolean use, Item item, boolean odd) {
    Player p = players.get(id);
    if (p == null || !p.uuid.equals(uuid)) players.put(id, p = new Player(id, uuid, name, self));
    if (p.since < 0 || p.seen != tick - 1) p.since = tick;
    p.seen = tick;
    State s = p.at(tick);
    s.x = x; s.y = y; s.z = z; s.yaw = yaw; s.pitch = pitch;
    s.ground = ground; s.sprint = sprint; s.sneak = sneak; s.use = use; s.item = item;
    s.busy = odd;
    s.odd = odd || special(x, y, z);
    State last = p.at(tick - 1);
    s.moved = !p.has(tick - 1) || last.x != x || last.y != y || last.z != z ? tick : last.moved;
    if (!use && p.using >= 25 && last.item == Item.USABLE) { // a whole meal with nothing wrong: the one before was only broken off
      if (tick - p.quickMealAt > p.using) p.quickMealAt = -100000;
      if (tick - p.quickSprintAt > p.using) p.quickSprintAt = -100000;
    }
    p.using = use ? p.using + 1 : 0;
    if (p.has(tick - 1)) {
      State b = p.at(tick - 1);
      if (sq(x - b.x) + sq(z - b.z) > 2.25 || Math.abs(y - b.y) > 4) p.jumped = tick; // a teleport, or lag catching up
    }
  }

  private boolean special(double x, double y, double z) {
    int bx = floor(x), bz = floor(z);
    return blocks.special(bx, floor(y - 0.2), bz) || blocks.special(bx, floor(y + 0.1), bz) || blocks.special(bx, floor(y + 1.1), bz);
  }

  boolean quiet() { return tick < quietUntil; }

  /** After every player's {@link #sample}. */
  public void endTick() {
    for (Iterator<Player> it = players.values().iterator(); it.hasNext(); ) if (it.next().seen < tick - 200) it.remove();
    attribute();
    for (Player p : players.values()) if (!p.self && p.seen == tick) more.hand(p);
    potions.removeIf(q -> tick - q[3] > 3 || more.potion(q[0], q[1], q[2]));
    if (!quiet()) {
      for (Iterator<Object[]> it = blockSwings.iterator(); it.hasNext(); ) {
        Object[] s = it.next();
        Player p = (Player) s[0];
        int at = (Integer) s[1];
        if (tick < at + 2) continue;
        it.remove();
        // a block that has been up for ages may be stuck on the server
        Check check = (Check) s[2];
        if (p.seen == tick && p.using >= 6 && atBlock(p, at - 3, at + 1)) continue;
        if (check == Check.KILL_AURA && p.seen == tick && p.using >= 6) {
          if (slowed(p) && newMeal(p)) bad(p, check, p.using > 100 ? 0.5 : 1, "swings while eating or drinking");
        } else if (p.seen == tick && p.using >= 6)
          bad(p, check, p.using > 100 ? 0.5 : 1, "swings while blocking");
        else good(p, check, 1);
      }
      for (Player p : players.values()) if (!p.self && p.seen == tick) {
        movement(p);
        tracking(p);
        more.tick(p);
        moves.tick(p);
        if (instant) first(p);
      }
      lookedDown();
    } else {
      for (Player p : players.values()) more.pause(p);
      blockSwings.clear();
      looks.clear();
    }
    for (Iterator<Hit> it = hits.iterator(); it.hasNext(); ) {
      Hit h = it.next();
      int age = tick - h.tick;
      if (quiet() || h.attacker.seen != tick || h.victim.seen != tick) it.remove();
      else if (age == 3) aim(h);
      else if (age == 5) snap(h);
      else if (age == 7) keepSprint(h);
      else if (age >= 11) {
        it.remove();
        knockback(h);
      }
    }
    hurtNow.clear();
    paired.clear();
    lastSwing = null;
    tick++;
  }

  /** A hurt belongs to a player when nobody else can have done it. */
  private void attribute() {
    if (hurtNow.isEmpty()) return;
    Map<Player, Integer> victims = new HashMap<>();
    for (Player v : hurtNow) {
      hurts++;
      boolean fresh = tick - v.hurt >= 8;
      v.hurt = tick;
      v.fought = tick;
      if (!fresh || quiet() || tick - exploded <= 3 || !v.has(tick - PING - 2) || v.at(tick).odd || falling(v)) continue;
      Player by = null;
      int could = 0;
      for (Player a : players.values()) {
        if (a == v || a.seen != tick || tick - a.swung > 3 || !a.has(tick - PING - 2) || distance(a, v) > 7) continue;
        could++;
        by = a;
      }
      Player told = paired.get(v);
      boolean sure = told != null && told.seen == tick && told.has(tick - PING - 2) && distance(told, v) <= 7;
      if (sure) {
        if (could > 1 && another(told, v)) continue;
        by = told;
      } else if (could != 1) continue;
      by.fought = tick;
      if (!by.self && (thrown(by) || placing(by))) continue;
      attributed++;
      Hit h = new Hit();
      h.attacker = by;
      h.victim = v;
      h.tick = tick;
      h.sure = sure;
      hits.add(h);
      by.rival = v;
      v.rival = by;
      by.rivalAt = v.rivalAt = tick;
      if (!by.self && by.struck != null && by.struck != v && by.struck.seen == tick && tick - by.struckAt >= 1 && tick - by.struckAt <= 3
          && tick - by.jumped > 20 && flat(by, by.struck) > 1 && flat(by, v) > 1
          && Math.abs(wrap(bearing(by.at(tick), by.struck.at(tick)) - bearing(by.at(tick), v.at(tick)))) > 70)
        bad(by, Check.KILL_AURA, sure ? 1 : 0.5, "hits players on different sides at the same time");
      by.struck = v;
      by.struckAt = tick;
      more.landedHit(by);
      if (!by.self) victims.merge(by, 1, Integer::sum);
    }
    for (Map.Entry<Player, Integer> e : victims.entrySet())
      if (e.getValue() > 1) bad(e.getKey(), Check.KILL_AURA, 1.5, "hits " + e.getValue() + " players at once");
  }

  /**
   * The server only tells of one swing in three ticks. When the one whose swing came right before the hurt stood too far
   * away or looked elsewhere, and somebody close who swung a moment ago did not, it was that one's hit.
   */
  private boolean another(Player told, Player v) {
    if (distance(told, v) <= 3.2 && off(told, v, tick - 2, tick) < 20) return false;
    for (Player a : players.values())
      if (a != told && a != v && a.seen == tick && tick - a.swung <= 3 && a.has(tick - PING - 2) && distance(a, v) <= 3.35 && off(a, v, tick - 2, tick) < 20) return true;
    return false;
  }

  private boolean falling(Player v) { return v.at(tick - 3).y - v.at(tick).y > 1.2; }

  /** A swing with blocks in the hand is nearly always a block being placed, not a hit. */
  private boolean placing(Player a) {
    for (int t = tick - 4; t <= tick; t++) if (a.has(t) && a.at(t).item == Item.BLOCK) return true;
    return false;
  }

  private boolean thrown(Player a) {
    for (int t = tick - 20; t <= tick; t++) if (a.has(t) && (a.at(t).item == Item.THROWN || a.at(t).item == Item.POTION)) return true;
    return false;
  }

  /** The smallest distance between any place the attacker and any place the victim can have been for this hit. */
  private double distance(Player a, Player v) {
    double best = 1e9;
    for (int i = tick - 2; i <= tick; i++) {
      if (!a.has(i)) continue;
      State s = a.at(i);
      double ey = s.y + (s.sneak ? 1.54 : 1.62);
      for (int j = tick - PING; j <= tick; j++) {
        if (!v.has(j)) continue;
        State o = v.at(j);
        double dx = Math.max(0, Math.abs(s.x - o.x) - 0.4), dz = Math.max(0, Math.abs(s.z - o.z) - 0.4);
        double dy = Math.max(0, Math.max(o.y - 0.1 - ey, ey - o.y - 1.9));
        best = Math.min(best, dx * dx + dy * dy + dz * dz);
      }
    }
    return Math.sqrt(best);
  }

  /** Nothing came from them for a while and then all of it at once: what they did meanwhile belongs to an older moment. */
  boolean caughtUp(Player p, int from) {
    for (int i = Math.max(from, tick - KEPT + 2); i <= tick; i++)
      if (p.has(i - 1) && p.at(i).moved == i && i - p.at(i - 1).moved >= 5 && flat(p, i - 1, i) > 0.5) return true;
    return false;
  }

  /** Reach, looking away, walls and snapping, three ticks after the hit. */
  private void aim(Hit h) {
    Player a = h.attacker, v = h.victim;
    if (a.self || tick - a.jumped < 20 || tick - v.jumped < 20 || caughtUp(a, tick - 12)) return;
    int now = tick;
    tick = h.tick;
    double far = distance(a, v);
    boolean through = far > 0.8 && walled(a.at(tick), v);
    double off = far < 0.8 ? 0 : off(a, v, tick - 2, tick + 1);
    tick = now;

    // 1/8 block may be missing from each of the two positions
    if (far > 3.35 && off < 30) bad(a, Check.REACH, far > 3.8 ? 1.5 : 1, String.format(java.util.Locale.ROOT, "hits from %.1f blocks", far));
    else good(a, Check.REACH, 0.25);

    boolean eating = true; // the game cannot attack during a meal; the ends of one may arrive late
    for (int i = h.tick - 6; i <= h.tick + 2; i++) eating &= a.at(i).use && a.at(i).item == Item.USABLE;
    if (eating && atBlock(a, h.tick - 3, h.tick + 1)) return; // the swing was for the block, the hurt came from elsewhere
    if (off > 35) bad(a, Check.KILL_AURA, 1, "hits without looking at the player");
    else if (through) bad(a, Check.KILL_AURA, 1, "hits through walls");
    else if (far > 0.8 && behind(a.at(h.tick), a, v, h.tick)) bad(a, Check.KILL_AURA, 0.5, "hits through another player");
    else if (eating) { if (a.using < 40 && slowed(a) && newMeal(a)) bad(a, Check.KILL_AURA, 1, "hits while eating or drinking"); }
    else good(a, Check.KILL_AURA, 0.5);
  }

  /**
   * Whether their crosshair may have been on a block in reach. 1.7 players can click and mine blocks while they eat or
   * block, and every click swings the arm: such a swing proves nothing. The angles are only known to about 6 degrees.
   */
  private boolean atBlock(Player p, int from, int to) {
    for (int i = from; i <= Math.min(to, tick); i++) {
      if (!p.has(i)) continue;
      State s = p.at(i);
      double ey = s.y + (s.sneak ? 1.54 : 1.62);
      for (int up = -6; up <= 6; up += 6)
        for (int side = -6; side <= 6; side += 6) {
          double yaw = Math.toRadians(s.yaw + side), pitch = Math.toRadians(Math.max(-90, Math.min(90, s.pitch + up)));
          double dx = -Math.sin(yaw) * Math.cos(pitch), dy = -Math.sin(pitch), dz = Math.cos(yaw) * Math.cos(pitch);
          for (double t = 0.2; t <= 4.8; t += 0.2)
            if (blocks.any(floor(s.x + dx * t), floor(ey + dy * t), floor(s.z + dz * t))) return true;
        }
    }
    return false;
  }

  /**
   * Whether they move as slowly as a meal makes them. When the server sends the held item again, the player's game stops
   * eating and the server does not learn of it: then they run and hit like anybody while the server shows a meal.
   */
  private boolean slowed(Player p) { return p.has(tick - 6) && flat(p, tick - 6, tick) / 6 < 0.14; }

  /** One meal counts once, however often they swing during it. */
  private boolean newMeal(Player p) {
    if (tick - p.mealAt < 33) return false;
    p.mealAt = tick;
    return true;
  }

  /** How many degrees the attacker looked past the victim at the least, the coarse angles taken off. */
  private static double off(Player a, Player v, int from, int to) {
    double best = 180;
    for (int i = from; i <= to; i++) {
      if (!a.has(i)) continue;
      State s = a.at(i);
      for (int j = to - PING; j <= to; j++) {
        if (!v.has(j)) continue;
        State o = v.at(j);
        double dx = o.x - s.x, dz = o.z - s.z, d = Math.sqrt(dx * dx + dz * dz);
        double span = d < 0.8 ? 90 : Math.toDegrees(Math.atan2(0.7, d)) + 6;
        best = Math.min(best, Math.max(0, Math.abs(wrap(Math.toDegrees(Math.atan2(dz, dx)) - 90 - s.yaw)) - span));
      }
    }
    return best;
  }

  /** A view that jumps onto the player for the hit and back again, which the one playing never sees on their screen. */
  private void snap(Hit h) {
    Player a = h.attacker, v = h.victim;
    int t = h.tick;
    if (a.self || tick - a.jumped < 20 || tick - v.jumped < 20 || flat(a, v) < 1 || caughtUp(a, tick - 14)) return;
    float before = a.at(t - 4).yaw, after = a.at(tick).yaw;
    double turn = 0;
    for (int i = t - 1; i <= t + 1; i++) turn = Math.max(turn, Math.abs(wrap(a.at(i).yaw - before)));
    boolean calm = Math.abs(wrap(a.at(t - 8).yaw - before)) < 12, onto = off(a, v, t - 1, t + 1) == 0;
    double missed = off(a, v, t - 4, t - 4);
    if (calm && onto && turn > 30 && missed > 15 && Math.abs(wrap(after - before)) < 12) bad(a, Check.SILENT_AIM, 1.5, "view jumps to the player and back");
    else if (calm && onto && missed > 45) bad(a, Check.SILENT_AIM, 0.5, "view jumps onto the player for the hit");
    else good(a, Check.SILENT_AIM, 0.25);
  }

  /** How a player's view follows the one they fight, looked at whenever new angles arrive. */
  private void tracking(Player p) {
    if (!p.has(tick - 20)) return;
    State s = p.at(tick), b = p.at(tick - 1);
    double step = wrap(s.yaw - b.yaw);
    if (step == 0) return;
    boolean steady = tick - p.turnedAt == 2 && Math.abs(step) >= 12 && Math.abs(step - p.lastStep) <= 1.5;
    p.evenTurns = steady ? p.evenTurns + 1 : 0;
    p.turnedAt = tick;
    p.lastStep = step;
    if (p.evenTurns >= 8 && tick - p.swung < 20) {
      p.evenTurns = 0;
      bad(p, Check.SILENT_AIM, 0.5, "turns like a machine");
    }

    Player v = p.rival;
    if (v == null || tick - p.rivalAt > 60 || v.seen != tick || !v.has(tick - AIM_DELAYS - 2) || s.odd || tick - p.jumped < 20 || tick - v.jumped < 20
        || tick - p.swung > 20) {
      forgetAim(p);
      return;
    }
    double d = flat(p, v);
    if (d < 1.8 || d > 6) return;
    for (int i = 0; i < AIM_DELAYS; i++) p.miss[i] += Math.abs(wrap(bearing(s, v.at(tick - i)) - s.yaw));
    p.round += Math.abs(wrap(bearing(s, v.at(tick)) - bearing(p.at(tick - 2), v.at(tick - 2))));
    if (++p.looks < 14) return;
    double best = 180;
    for (double m : p.miss) best = Math.min(best, m / p.looks);
    if (p.round / p.looks >= 6) { // easy to follow somebody who stays in front
      if (best < 1.8) bad(p, Check.AIM_LOCK, 1, "view stays exactly on the player");
      else if (best > 3) good(p, Check.AIM_LOCK, 0.5);
    }
    forgetAim(p);
  }

  private static void forgetAim(Player p) {
    java.util.Arrays.fill(p.miss, 0);
    p.looks = 0;
    p.round = 0;
  }

  static double bearing(State from, State to) { return Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90; }

  private double flat(Player a, Player b) { return Math.sqrt(sq(a.at(tick).x - b.at(tick).x) + sq(a.at(tick).z - b.at(tick).z)); }

  /** Another player stood in front of the one hit, wherever the lag may have put the two. */
  private boolean behind(State eye, Player a, Player v, int at) {
    for (int j = at - PING; j <= at; j += 3) {
      if (!v.has(j)) return false;
      State o = v.at(j);
      if (!hiddenAt(eye, a, v, o.x, o.y + 0.1, o.z, 0.35, 1.6, j)) return false;
    }
    return true;
  }

  private boolean hidden(State eye, Player a, Player v, double x, double y, double z, double wide, double high, int at) {
    for (int j = at - PING; j <= at; j += 3) if (!hiddenAt(eye, a, v, x, y, z, wide, high, j)) return false;
    return true;
  }

  /** Whether other players' bodies cover every part of a box from an eye. Bodies count smaller than they are. */
  private boolean hiddenAt(State eye, Player a, Player v, double x, double y, double z, double wide, double high, int j) {
    double ey = eye.y + (eye.sneak ? 1.54 : 1.62);
    for (double up = 0; up <= 1; up += 0.5)
      for (int side = 0; side < 5; side++) {
        double tx = x + (side == 1 ? wide : side == 2 ? -wide : 0), ty = y + up * high, tz = z + (side == 3 ? wide : side == 4 ? -wide : 0);
        boolean covered = false;
        for (Player o : players.values()) {
          if (o == a || o == v || o.self || o.seen < tick - 1 || !o.has(j)) continue;
          State s = o.at(j);
          covered |= crosses(eye.x, ey, eye.z, tx, ty, tz, s.x, s.y, s.z);
        }
        if (!covered) return false;
      }
    return true;
  }

  private static boolean crosses(double x, double y, double z, double tx, double ty, double tz, double bx, double by, double bz) {
    double from = 0, to = 0.95;
    double[] start = {x, y, z}, way = {tx - x, ty - y, tz - z}, low = {bx - 0.25, by + 0.05, bz - 0.25}, high = {bx + 0.25, by + 1.7, bz + 0.25};
    for (int i = 0; i < 3; i++) {
      if (Math.abs(way[i]) < 1e-6) {
        if (start[i] < low[i] || start[i] > high[i]) return false;
        continue;
      }
      double one = (low[i] - start[i]) / way[i], two = (high[i] - start[i]) / way[i];
      from = Math.max(from, Math.min(one, two));
      to = Math.min(to, Math.max(one, two));
    }
    return from < to;
  }

  private boolean walled(State a, Player v) {
    for (int j = tick - PING; j <= tick; j += 3) {
      if (!v.has(j)) return false;
      State o = v.at(j);
      for (double up : new double[] {0.1, 0.9, 1.7})
        for (double side : new double[] {-0.35, 0, 0.35}) {
          boolean clear = true;
          double ey = a.y + (a.sneak ? 1.54 : 1.62), dx = o.x + side - a.x, dy = o.y + up - ey, dz = o.z + side - a.z;
          for (double t = 0.05; t < 1 && clear; t += 0.05)
            clear = !blocks.full(floor(a.x + dx * t), floor(ey + dy * t), floor(a.z + dz * t));
          if (clear) return false;
        }
    }
    return true;
  }

  /**
   * A sprinting player's hit slows them to 60 %: over two ticks that shows as a dip to about 75 %. Players of 1.9 and newer
   * are slowed by a charged hit only, so whoever clicks fast there looks like this too: the check is off until switched on.
   * Sprinting while an item is in use says nothing at all, newer versions do that by themselves.
   */
  private void keepSprint(Hit h) {
    Player a = h.attacker;
    int t = h.tick;
    if (a.self || t - a.hurt < 12 || tick - a.hurt < 8 || tick - a.jumped < 20 || !a.at(t - 1).sprint) return;
    for (int i = t - 6; i <= t + 7; i++) if (a.at(i).odd || a.at(i).use) return;
    double before = path(a, t - 6, t) / 6;
    if (before < 0.25) return;
    double least = 1;
    for (int i = t - 1; i <= t + 5; i++) least = Math.min(least, flat(a, i, i + 2) / 2);
    if (least > before * 0.92) bad(a, Check.KEEP_SPRINT, 1, "keeps full speed while hitting");
    else good(a, Check.KEEP_SPRINT, least < before * 0.5 ? 0.5 : 2); // a gap in the packets proves little
  }

  /** Standing players who are hit go up and away. Somebody who does neither, hit after hit, takes no knockback. */
  private void knockback(Hit h) {
    Player v = h.victim, a = h.attacker;
    int t = h.tick;
    State s = v.at(t - 1), from = a.at(t);
    if (tick - v.jumped < 20 || v.hurt != t || !s.ground || !v.at(t - 2).ground || Math.abs(s.y - v.at(t - 4).y) > 0.05) return;
    double dx = s.x - from.x, dz = s.z - from.z, d = Math.sqrt(dx * dx + dz * dz);
    if (d < 0.4) return;
    for (int i = t; i <= tick; i++) if (v.at(i).odd) return;
    // a ceiling or a wall behind stops real knockback too
    for (double up : new double[] {1.9, 2.3})
      for (double sx : new double[] {-0.3, 0.3}) for (double sz : new double[] {-0.3, 0.3})
        if (blocks.solid(floor(s.x + sx), floor(s.y + up), floor(s.z + sz))) return;
    if (blocks.solid(floor(s.x + dx / d * 0.8), floor(s.y + 0.5), floor(s.z + dz / d * 0.8))) return;
    double rise = 0, push = 0;
    for (int i = t; i <= tick; i++) {
      State o = v.at(i);
      rise = Math.max(rise, o.y - s.y);
      push = Math.max(push, ((o.x - s.x) * dx + (o.z - s.z) * dz) / d);
    }
    if (rise < 0.2 && push < 0.25) {
      unmoved.add(v);
      // a server without knockback moves nobody: somebody else has to have been pushed here
      if (!v.self && pushed.size() >= unmoved.size()) bad(v, Check.KNOCKBACK, 1, "does not move when hit");
    } else if (push >= 0.25) { // only up: a jump of their own, or running into the hit, which says nothing
      pushed.add(v);
      unmoved.remove(v);
      good(v, Check.KNOCKBACK, 1.5);
    }
  }

  /**
   * The first sign is enough: four simple rules about what the game does not let anyone do for long, and three very short
   * sneaks in a row. Quick, and wrong more often: good players sneak like that too.
   */
  private void first(Player p) {
    State s = p.at(tick), b = p.at(tick - 1);
    if (!p.has(tick - 8)) return;
    boolean swinging = tick - p.swung < 6;
    boolean clicks = swinging && s.use && atBlock(p, p.swung - 3, p.swung + 1);
    p.blockTicks = swinging && !clicks && s.use && s.item == Item.SWORD ? p.blockTicks + 1 : 0;
    if (p.blockTicks > 10) {
      p.blockTicks = 0;
      tell(p, Check.AUTOBLOCK, "swings while blocking", 200);
    }
    p.sprintTicks = s.sprint && s.use && !s.odd && tick - p.hurt >= 25 && tick - p.jumped >= 25 && runs(p, 8) ? p.sprintTicks + 1 : 0;
    if (p.sprintTicks > 20) {
      p.sprintTicks = 0;
      int since = tick - p.quickSprintAt;
      p.quickSprintAt = tick;
      if (s.item != Item.USABLE || since >= 33 && since <= 2400) tell(p, Check.NO_SLOW, "sprints while using an item", 200);
    }
    boolean meal = swinging && !clicks && slowed(p) && s.use && s.item == Item.USABLE && p.using > 6 && !s.odd && !(p.digMost >= 0 && p.digEnded < 0);
    p.mealSwings = meal ? p.mealSwings + 1 : Math.max(0, p.mealSwings - 1);
    if (p.mealSwings >= 8) {
      p.mealSwings = 0;
      // one meal may have been broken off without the server knowing
      int since = tick - p.quickMealAt;
      if (since >= 33) p.quickMealAt = tick;
      if (since >= 33 && since <= 2400) tell(p, Check.KILL_AURA, "swings while eating or drinking", 200);
    }
    if (s.sneak && !b.sneak) p.sneakFrom = tick;
    else if (!s.sneak && b.sneak) {
      p.sneakEnd = tick;
      p.sneaks[2] = p.sneaks[1];
      p.sneaks[1] = p.sneaks[0];
      p.sneaks[0] = tick - p.sneakFrom;
    }
    int since = tick - p.sneakEnd;
    if (s.item == Item.BLOCK && s.pitch >= 60 && s.ground && since <= 10 && p.swung >= p.sneakEnd && p.swung <= p.sneakEnd + 3
        && p.sneaks[0] <= 2 && p.sneaks[1] <= 3 && p.sneaks[2] <= 3) {
      p.sneaks[0] = p.sneaks[1] = p.sneaks[2] = 99;
      tell(p, Check.BRIDGE_ASSIST, "three instant sneaks in a row", 200);
    }
  }

  private void movement(Player p) {
    State s = p.at(tick), b = p.at(tick - 1);
    if (!p.has(tick - 45)) return;
    if (s.sneak != b.sneak) {
      if (s.sneak) p.sneakSince = tick;
      else if (s.item == Item.BLOCK && s.pitch > 60 && tick - p.placedAt <= 12 && bridging(p) && !caughtUp(p, tick - 12)) {
        if (tick - p.sneakSince <= 2) bad(p, Check.BRIDGE_ASSIST, 1, "sneaks for an instant at every edge");
        else good(p, Check.BRIDGE_ASSIST, 2);
      }
    }
    if (tick - p.jumped < 25 || tick - p.hurt < 25 || tick - exploded < 40) return;

    if (p.using >= 20 && p.using <= 200 && s.item != Item.OTHER && s.item != Item.NONE && tick - p.slowWindow >= 10) {
      p.slowWindow = tick;
      double speed = flat(p, tick - 10, tick) / 10;
      if (!odd(p, 20)) {
        if (runs(p, 10)) {
          if (s.item != Item.USABLE || tick - p.slowMealAt >= 33) bad(p, Check.NO_SLOW, 1, "runs while blocking or using an item");
          if (s.item == Item.USABLE && tick - p.slowMealAt >= 33) p.slowMealAt = tick;
        }
        else if (speed > 0.03) good(p, Check.NO_SLOW, 1);
      }
    }
    // a jump gains one block in nine ticks at best; 1.25 may be missing at either end
    if (s.item == Item.BLOCK && tick - p.climbWindow >= 40 && tick - p.placedAt <= 12 && !odd(p, 40) && s.y - p.at(tick - 40).y > 6.2 && bridging(p)) {
      p.climbWindow = tick;
      bad(p, Check.SCAFFOLD, 1, "climbs on blocks faster than anyone can jump");
    }
    if (s.item == Item.BLOCK && tick - p.scaffoldWindow >= 12 && !odd(p, 26) && bridging(p) && tick - p.placedAt <= 12 && !caughtUp(p, tick - 26)) {
      boolean ground = true;
      for (int i = tick - 25; i <= tick; i++) ground &= p.at(i).ground;
      State o = p.at(tick - 24); // a position that comes a few ticks late must not look like speed
      double speed = flat(p, tick - 24, tick) / 26, way = Math.toDegrees(Math.atan2(s.z - o.z, s.x - o.x)) - 90;
      if (ground && speed > 0.1) {
        p.scaffoldWindow = tick;
        double turned = 180;
        for (int i = tick - 24; i <= tick; i++) turned = Math.min(turned, Math.abs(wrap(way - p.at(i).yaw)));
        if (speed > 0.245 && turned > 70) bad(p, Check.SCAFFOLD, 1, "bridges backwards at sprint speed");
        else good(p, Check.SCAFFOLD, 0.5);
      }
    }
    // lobby flight and spectators are none of our business: only players who were in a fight lately
    if (tick - p.fought > 1200 || odd(p, 40)) return;
    if (tick - p.viewWindow >= 10 && s.item != Item.BLOCK) {
      p.viewWindow = tick;
      boolean plain = true;
      for (int i = tick - 10; i <= tick; i++) {
        State o = p.at(i);
        plain &= o.sprint && o.ground && !o.use && Math.abs(wrap(o.yaw - s.yaw)) < 8;
      }
      State o = p.at(tick - 8);
      // sprinting works forwards only, straight or half to the side
      if (plain && flat(p, tick - 8, tick) > 1.6) {
        if (Math.abs(wrap(bearing(o, s) - s.yaw)) > 70) bad(p, Check.SILENT_AIM, 0.5, "sprints another way than they look");
        else good(p, Check.SILENT_AIM, 0.1);
      }
    }
    if (tick - p.speedWindow >= 20) {
      p.speedWindow = tick;
      double speed = flat(p, tick - 20, tick) / 20;
      boolean low = false;
      for (int i = tick - 20; i <= tick; i += 2) low |= blocks.solid(floor(p.at(i).x), floor(p.at(i).y + 2.6), floor(p.at(i).z));
      if (speed > 0.46 && !low && !caughtUp(p, tick - 20)) bad(p, Check.SPEED, 1, String.format(java.util.Locale.ROOT, "moves %.1f blocks a second", speed * 20));
      else good(p, Check.SPEED, 0.34);
    }
    if (tick - p.flyWindow >= 30) {
      double low = 1e9, high = -1e9;
      boolean air = true;
      for (int i = tick - 30; i <= tick && air; i++) {
        State o = p.at(i);
        low = Math.min(low, o.y);
        high = Math.max(high, o.y);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy <= 2; dy++)
          air &= !blocks.solid(floor(o.x + dx * 0.8), floor(o.y - dy + 0.1), floor(o.z + dz * 0.8));
      }
      if (air && s.y > p.at(tick - 30).y + 3) {
        p.flyWindow = tick;
        bad(p, Check.FLY, 1, "rises through the air");
      } else if (air && flat(p, tick - 30, tick) > 1.5) { // somebody whose connection froze hangs in the air too, but stays put
        p.flyWindow = tick;
        if (s.y > p.at(tick - 30).y - 1) bad(p, Check.FLY, 1, "stays in the air");
      }
    }
  }

  /** Faster than anyone moves with an item in use. Newer versions jump at a sprint meanwhile, which carries them further. */
  private boolean runs(Player p, int ticks) {
    if (!p.has(tick - ticks - 6)) return false;
    boolean hops = false;
    for (int i = tick - ticks - 6; i <= tick; i++) hops |= !p.at(i).ground;
    return flat(p, tick - ticks, tick) / ticks > (hops ? 0.26 : 0.19);
  }

  boolean odd(Player p, int ticks) {
    for (int i = tick - ticks; i <= tick; i++) if (p.at(i).odd) return true;
    return false;
  }

  /** Something to stand on, and nothing for three blocks below it on at least one side of the way. */
  boolean bridging(Player p) {
    int open = 0;
    for (int i = tick - 12; i <= tick; i += 4) {
      State o = p.at(i);
      int x = floor(o.x), y = floor(o.y - 0.5), z = floor(o.z);
      if (!blocks.solid(x, y - 1, z) && !blocks.solid(x, y - 2, z) && !blocks.solid(x, y - 3, z)) open++;
    }
    return open >= 3;
  }

  private static double flat(Player p, int from, int to) {
    State a = p.at(from), b = p.at(to);
    return Math.sqrt(sq(a.x - b.x) + sq(a.z - b.z));
  }

  private static double path(Player p, int from, int to) {
    double sum = 0;
    for (int i = from; i < to; i += 2) sum += flat(p, i, i + 2);
    return sum;
  }

  private void bad(Player p, Check check, double weight, String why) {
    int i = check.ordinal();
    yes[i]++;
    fade(p, i);
    p.score[i] += weight;
    if (p.signs[i]++ == 0) p.signsSince[i] = tick;
    if (p.score[i] >= check.need * care) tell(p, check, counted(why, p.signs[i], tick - p.signsSince[i]), 2400);
  }

  static String counted(String why, int signs, int ticks) { return signs < 2 ? why : why + ", " + signs + " signs in " + Math.max(1, Math.round(ticks / 20f)) + " s"; }

  /** How much of the needed evidence there is against somebody, 0 to 1; -1 when they are not here. */
  public double share(UUID id, Check check) {
    for (Player p : players.values()) if (p.uuid.equals(id)) {
      int i = check.ordinal();
      double own = check.need == 0 || tick - p.scoredAt[i] > 2400 ? 0 : p.score[i] / (check.need * care);
      return Math.min(1, Math.max(own, more.share(p, check)));
    }
    return -1;
  }

  /** Everybody here except the one playing. */
  public Map<UUID, String> others() {
    Map<UUID, String> all = new java.util.LinkedHashMap<>();
    for (Player p : players.values()) if (!p.self) all.put(p.uuid, p.name);
    return all;
  }

  /** Starts over with one player. */
  public void forget(UUID id) {
    for (Player p : players.values()) if (p.uuid.equals(id)) {
      java.util.Arrays.fill(p.score, 0);
      java.util.Arrays.fill(p.signs, 0);
      java.util.Arrays.fill(p.alertedAt, -100000);
      more.forget(p);
    }
  }

  void count(Check check) { yes[check.ordinal()]++; }

  void tell(Player p, Check check, String why, int pause) {
    int i = check.ordinal();
    if (tick - p.alertedAt[i] < pause) return;
    p.score[i] = p.signs[i] = 0;
    p.alertedAt[i] = tick;
    told[i]++;
    alerts.alert(p, check, why);
  }

  private void good(Player p, Check check, double weight) {
    int i = check.ordinal();
    no[i]++;
    fade(p, i);
    p.score[i] = Math.max(0, p.score[i] - weight);
    if (p.score[i] == 0) p.signs[i] = 0;
  }

  /** Evidence is worth nothing any more after two minutes. */
  private void fade(Player p, int i) {
    if (tick - p.scoredAt[i] > 2400) p.score[i] = p.signs[i] = 0;
    p.scoredAt[i] = tick;
  }

  private static double sq(double v) { return v * v; }

  private static int floor(double v) { return (int) Math.floor(v); }

  static double wrap(double angle) {
    angle %= 360;
    return angle >= 180 ? angle - 360 : angle < -180 ? angle + 360 : angle;
  }
}
