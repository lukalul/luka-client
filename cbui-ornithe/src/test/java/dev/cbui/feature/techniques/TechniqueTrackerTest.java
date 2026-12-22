package dev.cbui.feature.techniques;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plays block-ins, falls, bridges and fights into {@link TechniqueTracker}; run as a program. */
public final class TechniqueTrackerTest {
  private static final Set<String> BLOCKS = new HashSet<String>();
  private static final List<String> DONE = new ArrayList<String>();
  private static long now;
  private static TechniqueTracker tracker;

  public static void main(String[] args) {
    blockIn();
    alreadyWalled();
    slowWalls();
    clutch(true, 1);
    clutch(false, 0);
    lowClutch();
    telly(6, 180, 1);
    telly(2, 180, 0);
    telly(6, 20, 0);
    combos();
    bridge("speed", 180, -1, 0, false, 1, TechniqueTracker.SPEED);
    bridge("sneaking all the way", 180, -1, 0, false, 2, -1);
    bridge("god", 135, -1, 1, false, 0, TechniqueTracker.GOD);
    bridge("breezily", 180, -1, 2, false, 0, TechniqueTracker.BREEZILY);
    bridge("moonwalk", 180, -1, 0, false, 0, TechniqueTracker.MOONWALK);
    bridge("andromeda", 135, -1, 1, true, 0, TechniqueTracker.ANDROMEDA);
    bridge("walking forward", 0, 1, 0, false, 0, -1);
    climb("tower", 0, TechniqueTracker.TOWER);
    climb("stairs", 1, TechniqueTracker.STAIRS);
    diagonal();
    System.out.println("TechniqueTracker checks passed");
  }

  /** Twelve blocks along +x, one every five ticks. {@code strafe} 2: left and right in turn; {@code sneak} 1 tapped, 2 held. */
  private static void bridge(String what, float back, int forward, int strafe, boolean roof, int sneak, int kind) {
    start();
    solid(0, 63, 0);
    for (int i = 0; i < 12; i++) {
      for (int t = 0; t < 5; t++) {
        int side = strafe == 2 ? (i / 2 % 2 == 0 ? 1 : -1) : strafe;
        tracker.keys(forward, side, sneak == 2 || sneak == 1 && t < 2);
        tick(i + 0.5 + t * 0.2, 64, 0.5, true, -90 + back, 0);
      }
      place(i + 1, 63, 0);
      if (roof) place(i + 1, 66, 0);
    }
    for (int t = 0; t < 30; t++) tick(12.5, 64, 0.5, true, -90 + back, 0);
    if (kind < 0) expect(what); else expect(what, kind + ":1200:400");
  }

  private static void diagonal() {
    start();
    solid(0, 63, 0);
    for (int i = 0; i < 12; i++) {
      for (int t = 0; t < 5; t++) {
        tracker.keys(-1, 0, false);
        tick(i / 2.0 + 0.5, 64, i / 2.0 + 0.5, true, 135, 0);
      }
      place((i + 2) / 2, 63, (i + 1) / 2);
    }
    for (int t = 0; t < 30; t++) tick(6.5, 64, 6.5, true, 135, 0);
    expect("diagonal", TechniqueTracker.DIAGONAL + ":1200:400");
  }

  private static void climb(String what, int along, int kind) {
    start();
    solid(0, 63, 0);
    for (int i = 0; i < 6; i++) {
      tick(i * along + 0.5, 64 + i, 0.5, true, 90, 0);
      tick(i * along + 0.5, 64.6 + i, 0.5, false, 90, 0);
      for (int t = 0; t < 7; t++) tick(i * along + 0.5, 65.1 + i, 0.5, false, 90, 0);
      place((i + 1) * along, 64 + i, 0);
      tick((i + 1) * along + 0.5, 65 + i, 0.5, true, 90, 0);
    }
    for (int t = 0; t < 30; t++) tick(6 * along + 0.5, 70, 0.5, true, 90, 0);
    expect(what, kind + ":600:200");
  }

  private static void start() {
    BLOCKS.clear();
    DONE.clear();
    now = 1_000_000;
    tracker = new TechniqueTracker(new TechniqueTracker.World() {
      @Override public boolean solid(int x, int y, int z) { return BLOCKS.contains(x + "," + y + "," + z); }
    }, new TechniqueTracker.Listener() {
      @Override public void done(int kind, float value, float extra) { DONE.add(kind + ":" + Math.round(value * 100) + ":" + Math.round(extra * 100)); }
    });
  }

  private static void solid(int x, int y, int z) { BLOCKS.add(x + "," + y + "," + z); }

  private static void place(int x, int y, int z) {
    solid(x, y, z);
    tracker.place(x, y, z, now);
  }

  private static void tick(double x, double y, double z, boolean ground, float yaw, int hurt) {
    tracker.tick(x, y, z, ground, false, yaw, hurt, now);
    now += 50;
  }

  private static void expect(String what, String... wanted) {
    if (!DONE.equals(java.util.Arrays.asList(wanted))) throw new AssertionError(what + ": wanted " + java.util.Arrays.toString(wanted) + " got " + DONE);
  }

  private static final int[][] WALLS = {{1, 64, 0}, {-1, 64, 0}, {0, 64, 1}, {0, 64, -1}, {1, 65, 0}, {-1, 65, 0}, {0, 65, 1}, {0, 65, -1}, {0, 66, 0}};

  private static void blockIn() {
    start();
    solid(0, 63, 0);
    tick(.5, 64, .5, true, 0, 0);
    for (int[] w : WALLS) {
      place(w[0], w[1], w[2]);
      tick(.5, 64, .5, true, 0, 0);
      tick(.5, 64, .5, true, 0, 0);
    }
    expect("block-in", "0:80:900");
    BLOCKS.remove("0,66,0");
    tick(.5, 64, .5, true, 0, 0);
    place(0, 66, 0);
    tick(.5, 64, .5, true, 0, 0);
    expect("opened and closed again", "0:80:900");
  }

  private static void alreadyWalled() {
    start();
    solid(0, 63, 0);
    for (int[] w : WALLS) solid(w[0], w[1], w[2]);
    for (int i = 0; i < 5; i++) tick(.5, 64, .5, true, 0, 0);
    BLOCKS.remove("0,66,0");
    tick(.5, 64, .5, true, 0, 0);
    place(0, 66, 0);
    tick(.5, 64, .5, true, 0, 0);
    expect("walls that were there");
  }

  private static void slowWalls() {
    start();
    solid(0, 63, 0);
    tick(.5, 64, .5, true, 0, 0);
    for (int[] w : WALLS) {
      place(w[0], w[1], w[2]);
      for (int i = 0; i < 80; i++) tick(.5, 64, .5, true, 0, 0);
    }
    expect("a house, not a block-in");
  }

  private static void clutch(boolean place, int times) {
    start();
    solid(0, 79, 0);
    if (!place) solid(0, 69, 0);
    tick(.5, 80, .5, true, 0, 0);
    tick(.5, 80, .5, true, 0, 0);
    for (double y = 79; y > 70; y -= 1.5) tick(.5, y, .5, false, 0, 0);
    if (place) place(0, 69, 0);
    tick(.5, 70, .5, true, 0, 0);
    if (times == 1) expect("clutch", "1:900:0");
    else expect("a plain fall");
  }

  /** Bridging down one block on own blocks is no clutch. */
  private static void lowClutch() {
    start();
    solid(0, 79, 0);
    tick(.5, 80, .5, true, 0, 0);
    tick(.5, 80, .5, true, 0, 0);
    tick(.5, 79.5, .5, false, 0, 0);
    place(0, 78, 0);
    tick(.5, 79, .5, true, 0, 0);
    expect("one block down");
  }

  private static void telly(int jumps, float turn, int times) {
    start();
    for (int x = 0; x < 3; x++) solid(x, 63, 0);
    double x = 2.5;
    int last = 2;
    tick(x, 64, .5, true, 0, 0);
    tick(x, 64, .5, true, 0, 0);
    for (int j = 0; j < jumps; j++) {
      for (int t = 0; t < 10; t++) {
        x += 0.3;
        if (t >= 5 && Math.floor(x) > last) place(++last, 63, 0);
        tick(x, 64 + Math.sin((t + 1) / 11.0 * Math.PI) * 1.2, .5, false, t < 4 ? 0 : turn, 0);
      }
      while (last < Math.floor(x + 0.3)) place(++last, 63, 0);
      x += 0.3;
      tick(x, 64, .5, true, 0, 0);
    }
    for (int t = 0; t < 40; t++) tick(x, 64, .5, true, 0, 0);
    if (times == 0) expect("no telly: " + jumps + " jumps, turned " + turn);
    else if (DONE.size() != 1 || !DONE.get(0).startsWith("2:" + jumps * 100 + ":")) throw new AssertionError("telly: " + DONE);
    else {
      int speed = Integer.parseInt(DONE.get(0).split(":")[2]);
      if (speed < 580 || speed > 620) throw new AssertionError("telly speed " + speed); // 0.3 blocks a tick
    }
  }

  private static void combos() {
    start();
    solid(0, 63, 0);
    tick(.5, 64, .5, true, 0, 0);
    for (int i = 0; i < 6; i++) {
      tracker.hit(7, 20, now);
      for (int t = 0; t < 10; t++) tick(.5, 64, .5, true, 0, 0);
    }
    tick(.5, 64, .5, true, 0, 10); // hit back
    expect("combo of six", "3:600:2000");
    for (int t = 0; t < 40; t++) tick(.5, 64, .5, true, 0, Math.max(0, 9 - t));
    expect("nothing twice", "3:600:2000");
    DONE.clear();
    for (int i = 0; i < 3; i++) tracker.hit(7, 20, now);
    for (int t = 0; t < 40; t++) tick(.5, 64, .5, true, 0, 0);
    expect("three hits are too few");
    for (int i = 0; i < 5; i++) tracker.hit(8, 5, now);
    for (int t = 0; t < 40; t++) tick(.5, 64, .5, true, 0, 0);
    expect("on 2.5 hearts", "4:500:500");
  }
}
