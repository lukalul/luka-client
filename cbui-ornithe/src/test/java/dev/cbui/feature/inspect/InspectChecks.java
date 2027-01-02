package dev.cbui.feature.inspect;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The inspect moves start and end in the normal hold without a jump, can be restarted at any moment, and make way for anything that matters more. */
public final class InspectChecks {
  private static final InspectMove SWORD = InspectMove.named("sword.axle"), FOOD = InspectMove.named("food.cascade");
  private static final InspectMove BOW = InspectMove.named("bow.compass");

  private InspectChecks() {}

  public static void run() {
    routines();
    picks();
    reads();
    for (InspectMove move : InspectMove.all()) {
      float length = move.length();
      check(length >= 2400 && length <= (move.rare() ? 4500 : 3000), move + " takes a sensible time: " + length);
      check(move.again() > 0 && move.again() < 100, move + " starts over early in its opening: " + move.again());
      float[] a = new float[10], b = new float[10];
      move.sample(0, a);
      rests(move, "start", a);
      move.sample(length, a);
      rests(move, "end", a);
      move.sample(length + 500, a);
      rests(move, "after the end", a);
      boolean moved = false;
      move.sample(0, a);
      for (float t = 4; t <= length; t += 4) {
        move.sample(t, b);
        for (int i = 0; i < 10; i++) {
          check(!Float.isNaN(b[i]) && !Float.isInfinite(b[i]), move + " is a number at " + t);
          check(Math.abs(b[i] - a[i]) <= (place(i) ? 0.065f : 11), move + " jumps at " + t + " in value " + i);
          if (place(i)) check(Math.abs(b[i]) <= 1.3f, move + " stays near the hand at " + t);
        }
        moved |= Math.abs(b[3]) + Math.abs(b[4]) + Math.abs(b[5]) + Math.abs(b[9]) > 60;
        System.arraycopy(b, 0, a, 0, 10);
      }
      check(moved, move + " turns the item");
    }

    arm();
    reaches();
    clear();
    timing();
    for (InspectMove move : InspectMove.all()) {
      restarts(move);
      leaves(move);
    }
    for (InspectKind kind : InspectKind.values()) spam(kind);
    handsNeverEmpty();
  }

  private static void timing() {
    InspectRun run = new InspectRun();
    check(!run.running(1000), "nothing runs at first");
    check(!run.press(1000, null, 1) && !run.running(1000), "no move, no run");
    check(run.press(1000, SWORD, 1), "the first press starts it");
    check(run.running(1000) && run.move() == SWORD && run.time(1100) == 100, "it runs");
    check(run.press(1200, SWORD, 1) && run.time(1200) == SWORD.again() && run.time(1300) == SWORD.again() + 100, "a second press starts it again");
    double end = 1200 + SWORD.length() - SWORD.again();
    check(run.running(end - 1) && !run.running(end + 1), "it ends by itself");
    check(run.press(end + 1, FOOD, 1) && run.move() == FOOD, "another one can follow");

    run = new InspectRun();
    run.press(0, BOW, 2);
    check(run.time(100) == 200 && !run.running(BOW.length() / 2 + 1), "double speed takes half the time");

    run = new InspectRun();
    run.press(0, SWORD, 1);
    run.cancel(500);
    check(run.running(501), "it eases out");
    run.cancel(600);
    check(!run.running(651), "a second cancel does not prolong it");
    check(run.press(652, SWORD, 1), "and it can start again right away");

    run = new InspectRun();
    run.press(0, SWORD, 1);
    run.hit(500);
    run.hit(540);
    check(!run.running(561), "a hit ends it within 60 ms, and holding it does not prolong that");
    run.press(1000, SWORD, 1);
    run.cancel(1500);
    run.hit(1510);
    check(!run.running(1571), "a hit also hurries one that is already leaving");
    run.press(2000, SWORD, 1);
    run.hit(2500);
    run.cancel(2510);
    check(!run.running(2561), "a cancel does not slow a hit down");

    run = new InspectRun();
    run.press(0, SWORD, 1);
    run.stop();
    check(!run.running(1), "stop ends it at once");
    float[] v = new float[11], w = new float[11];
    for (float t = 0; t <= BOW.length(); t += 50) {
      run.press(5000, BOW, 1);
      run.pose(5000 + t, v);
      InspectRun.plain(BOW, t, w);
      for (int i = 0; i < 11; i++) check(Math.abs(v[i] - w[i]) < 1e-3f, "a first press shows the plain move at " + t);
      run.stop();
    }
  }

  /** Pressed again at any moment: what is shown goes on from there, at the same pace, and ends up on the plain move. */
  private static void restarts(InspectMove from) {
    for (InspectMove move : InspectMove.of(from.kind())) for (float speed : new float[] {0.5f, 1, 2}) for (float t = 1; t < from.length() / speed; t += 83) {
      final float at = t;
      InspectRun run = new InspectRun();
      run.press(0, from, speed);
      float[] v = new float[11], w = new float[11];
      smooth(run, 0, at, at + 200, () -> run.press(at, move, speed), 0.4f * Math.max(1, speed * speed), move + " after " + from + " at " + at);
      run.pose(at + 200, v);
      InspectRun.plain(move, 200 * speed + move.again(), w);
      for (int i = 0; i < 10; i++) check(Math.abs(turn(i, v[i] - w[i])) < 1e-2f, move + " follows its curve again, value " + i);
    }
  }

  /** Cancelled or hit at any moment: no jump on the way back, and at rest when it is over. */
  private static void leaves(InspectMove move) {
    for (boolean hit : new boolean[] {false, true}) for (float t = 1; t < move.length(); t += 23) {
      final float at = t;
      InspectRun run = new InspectRun();
      run.press(0, move, 1);
      double over = at + (hit ? 60 : 150);
      smooth(run, 0, at, over - 1, () -> { if (hit) run.hit(at); else run.cancel(at); }, hit ? 0.8f : 0.4f, move + (hit ? " hit at " : " cancelled at ") + at);
      float[] v = new float[11], w = new float[11];
      if (run.running(over - 0.01)) {
        run.pose(over - 0.01, v);
        move.sample(0, w);
        for (int i = 0; i < 10; i++) check(Math.abs(turn(i, v[i] - w[i])) < 1e-2f, move + " is back, value " + i);
        check(v[10] > 0.99f, move + ": the arm has left");
      }
      check(!run.running(over + 0.01), move + " is over");
    }
  }

  /** The key hit over and over, each press the next routine: always smooth, and every press still shows. */
  private static void spam(InspectKind kind) {
    boolean hands = kind == InspectKind.HANDS;
    for (int every : new int[] {50, 100, 150, 250}) {
      InspectRun run = new InspectRun();
      InspectPicker picker = new InspectPicker(new Random(5));
      run.press(0, picker.next(kind, false), 1);
      float arm = 1, least = Float.MAX_VALUE, most = -Float.MAX_VALUE;
      float[] v = new float[11];
      for (int press = 1; press <= 40; press++) {
        int at = press * every;
        InspectMove next = picker.next(kind, true);
        smooth(run, at - every, at, at + every - 1, () -> run.press(at, next, 1), 0.5f, next + " pressed every " + every + " ms");
        for (int t = at; t < at + every; t++) {
          run.pose(t, v);
          check(v[10] <= arm + 1e-4f, next + ": the arm comes in once and stays");
          arm = v[10];
          if (press <= 4) continue;
          if (hands) check(InspectRun.lower(v[1]) > 0.8f, "both hands stay in view, pressed every " + every + " ms: " + v[1]);
          int shown = hands ? 1 : 4;
          least = Math.min(least, v[shown]);
          most = Math.max(most, v[shown]);
        }
      }
      if (every >= 150) check(most - least > (hands ? 0.06f : 15), kind + " moves with every press, each " + every + " ms: " + (most - least));
    }
  }

  /** Every kind of item has its own routines; the rare ones are marked. */
  private static void routines() {
    check(InspectMove.all().size() == 23, "23 routines: " + InspectMove.all().size());
    Set<String> names = new HashSet<>();
    for (InspectMove move : InspectMove.all()) {
      check(names.add(move.name()) && move.toString().equals(move.name()), move + " has a name of its own");
      check(InspectMove.named(move.name()) == move && InspectMove.of(move.kind()).contains(move), move + " is found again");
      check(move.name().startsWith(move.kind().name().toLowerCase(java.util.Locale.ROOT) + "."), move + " is named after its kind");
    }
    check(InspectMove.named("sword.nothing") == null && InspectMove.named(null) == null, "no such routine");
    int[] normal = {4, 3, 3, 3, 3, 2}, rare = {1, 1, 1, 1, 1, 0};
    InspectKind[] kinds = {InspectKind.SWORD, InspectKind.HANDS, InspectKind.FOOD, InspectKind.BOW, InspectKind.TOOL, InspectKind.BLOCK};
    check(InspectKind.values().length == kinds.length, "six kinds");
    for (int i = 0; i < kinds.length; i++) {
      int n = 0, r = 0;
      for (InspectMove move : InspectMove.of(kinds[i])) if (move.rare()) r++; else n++;
      check(n == normal[i] && r == rare[i], kinds[i] + " has " + n + " and " + r);
    }
  }

  /** While one runs the next follows in order; now and then a rare one, then the first again; from rest not the same twice. */
  private static void picks() {
    for (InspectKind kind : InspectKind.values()) {
      InspectPicker picker = new InspectPicker(new Random(1));
      List<InspectMove> moves = InspectMove.of(kind);
      int normals = 0, rares = 0;
      for (InspectMove move : moves) if (!move.rare()) normals++;
      boolean has = normals < moves.size();
      InspectMove last = picker.next(kind, false);
      for (int i = 0; i < 6000; i++) {
        InspectMove move = picker.next(kind, true);
        check(move.kind() == kind, kind + " gets its own");
        if (move.rare()) {
          check(!last.rare(), "never two rare ones in a row");
          rares++;
        } else {
          int wanted = last.rare() ? 0 : (moves.indexOf(last) + 1) % normals;
          check(moves.indexOf(move) == wanted, move + " follows " + last);
        }
        last = move;
      }
      check(has ? rares > 280 && rares < 480 : rares == 0, kind + " shows a rare one about once in 15: " + rares);
      Set<InspectMove> first = new HashSet<>();
      for (int i = 0; i < 2000; i++) {
        InspectMove move = picker.next(kind, false);
        check(move != last, "not the same twice from rest");
        first.add(last = move);
      }
      check(first.size() == moves.size(), kind + " can begin with any of them: " + first);
    }
    InspectPicker picker = new InspectPicker(new Random(2));
    picker.next(InspectKind.SWORD, false);
    Set<InspectMove> after = new HashSet<>();
    for (int i = 0; i < 300; i++) {
      after.add(picker.next(InspectKind.BOW, true));
      picker.next(InspectKind.SWORD, true);
    }
    check(after.size() == 4, "another kind of item begins anywhere: " + after);
    InspectPicker.tried = "bow.sling";
    try {
      check(picker.next(InspectKind.BOW, true) == InspectMove.named("bow.sling") && picker.next(InspectKind.BOW, false) == InspectMove.named("bow.sling"), "the one to try");
      check(picker.next(InspectKind.SWORD, true).kind() == InspectKind.SWORD, "only for its own kind");
    } finally {
      InspectPicker.tried = null;
    }
  }

  /** A broken file says where; keys can be tried and put back. */
  private static void reads() {
    String good = "# note\n[sword.a] again=40\n0:0,0,0,0,0,0\n100:1,0,0,0,0,90,0,0,0,5\n\n[food.b] again=30 rare\r\n0:0,0,0,0,0,0\r\n50:0,0,0,0,0,0\r\n";
    List<InspectMove> two = InspectMove.read(good);
    check(two.size() == 2 && two.get(0).again() == 40 && !two.get(0).rare() && two.get(1).rare() && two.get(1).kind() == InspectKind.FOOD && two.get(0).length() == 100, "two routines are read");
    for (String bad : new String[] {"[pizza.a] again=4\n0:0,0,0,0,0,0\n9:0,0,0,0,0,0", "0:0,0,0,0,0,0", "[sword.a] again=4\n0:0,0,0,0,0,0", "[sword.a] again=4\n0:0,0\n9:0,0,0,0,0,0",
        "[sword.a] again=4\n9:0,0,0,0,0,0\n9:0,0,0,0,0,0", "[sword.a] again=x\n0:0,0,0,0,0,0\n9:0,0,0,0,0,0", "[sword.a] again=4\n0:0,0,0,0,0,0\n9:0,0,NaN,0,0,0"}) {
      try {
        InspectMove.read(bad);
      } catch (IllegalArgumentException expected) {
        check(expected.getMessage() != null, "it says why");
        continue;
      }
      throw new AssertionError("read anyway: " + bad);
    }
    InspectMove one = two.get(0);
    check(!"ok".equals(InspectMove.tryKeys("sword.nothing", "0:0,0,0,0,0,0;9:0,0,0,0,0,0")) && !"ok".equals(InspectMove.tryKeys("sword.axle", "nonsense")), "a mistake is told");
    float[] v = new float[10];
    one.sample(100, v);
    check(v[0] == 1 && v[5] == 90 && v[9] == 5, "the last key");
  }

  /** While the two bare hands are out of view the normal one is in it. */
  private static void handsNeverEmpty() {
    check(InspectRun.lower(0.18f) == 0 && InspectRun.lower(0) == 0 && InspectRun.lower(0.78f) == 1, "the normal hand waits out of view only while both are up");
    for (InspectMove move : InspectMove.of(InspectKind.HANDS)) {
      float[] v = new float[10];
      for (float t = 120; t <= move.length() - 120; t += 2) {
        move.sample(t, v);
        check(InspectRun.lower(v[1]) > 0.95f, move + ": the normal hand stays away while both are up, at " + t + ": " + v[1]);
      }
    }
    float last = 0;
    for (float y = 0; y < 1; y += 0.01f) {
      float lower = InspectRun.lower(y);
      check(lower >= last && lower - last < 0.06f, "it sinks steadily");
      if (y < 0.35f) check(lower < 0.75f, "it is still in view at " + y);
      last = lower;
    }
  }

  /** From {@code from} to {@code to} in steps of 1 ms with {@code act} at {@code at}: neither the place nor the pace jumps. */
  private static void smooth(InspectRun run, double from, double at, double to, Runnable act, float bend, String what) {
    float[] a = new float[11], b = new float[11], c = new float[11];
    double start = Math.max(from, at - 20);
    boolean done = false;
    int have = 0;
    for (double t = at - Math.floor(at - start); t <= to; t++) {
      if (!done && t >= at) {
        float[] before = new float[11];
        run.pose(t, before);
        act.run();
        done = true;
        run.pose(t, c);
        for (int i = 0; i < 11; i++) check(Math.abs(turn(i, c[i] - before[i])) < 2e-3f, what + ": value " + i + " jumps by " + (c[i] - before[i]));
      } else run.pose(t, c);
      if (have >= 2) for (int i = 0; i < 10; i++) {
        float was = turn(i, b[i] - a[i]), is = turn(i, c[i] - b[i]);
        check(Math.abs(is - was) < (place(i) ? bend / 90 : bend), what + ": value " + i + " changes pace from " + was + " to " + is + " at " + t);
      }
      float[] old = a;
      a = b;
      b = c;
      c = old;
      have++;
    }
  }

  /** Angles that differ by whole turns look the same. */
  private static float turn(int i, float by) {
    return place(i) || i == 10 ? by : by - 360 * Math.round(by / 360);
  }

  /** Values 0-2 are the item's place, 3-5 its angles, 6-8 the hand's distance from the grip, 9 the arm's own turn. */
  private static boolean place(int i) {
    return i < 3 || i >= 6 && i < 9;
  }

  /** The hand is exactly at the grip, the arm points at the elbow and keeps its shape. */
  private static void arm() {
    float[][] hands = {{0.2f, -0.35f, -0.85f}, {0.6f, -0.57f, -0.74f}, {-0.3f, -0.2f, -0.7f}};
    float[] elbow = {0.8f, -1.15f, -0.45f}, m = new float[16], n = new float[16];
    float[] middles = {-1, -0.5f, 1, 0.5f};
    for (float[] hand : hands) for (float middle : middles) for (float roll = -180; roll <= 360; roll += 45) {
      InspectArm.matrix(hand, elbow, roll, 0.8f, 1, middle, m);
      float[] at = apply(m, middle / 16, 8 / 16f, 0);
      for (int i = 0; i < 3; i++) check(Math.abs(at[i] - hand[i]) < 1e-4f, "the hand is at the grip");
      float dx = hand[0] - elbow[0], dy = hand[1] - elbow[1], dz = hand[2] - elbow[2], far = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
      float[] d = {dx / far, dy / far, dz / far};
      for (int i = 0; i < 3; i++) {
        check(Math.abs(m[4 + i] - 0.8f * d[i]) < 1e-4f, "the arm comes from the elbow");
        for (int k = i; k < 3; k++) {
          float dot = m[i * 4] * m[k * 4] + m[i * 4 + 1] * m[k * 4 + 1] + m[i * 4 + 2] * m[k * 4 + 2];
          check(Math.abs(dot - (i == k ? 0.64f : 0)) < 1e-4f, "the arm is not bent or stretched");
        }
      }
      float det = m[0] * (m[5] * m[10] - m[6] * m[9]) - m[4] * (m[1] * m[10] - m[2] * m[9]) + m[8] * (m[1] * m[6] - m[2] * m[5]);
      check(det > 0, "the arm is not mirrored");
      check(m[3] == 0 && m[7] == 0 && m[11] == 0 && m[15] == 1, "a plain matrix");
      InspectArm.matrix(hand, elbow, roll + 180, 0.8f, 1, middle, n);
      for (int i = 0; i < 3; i++) check(Math.abs(m[i] + n[i]) < 1e-4f && Math.abs(m[8 + i] + n[8 + i]) < 1e-4f, "half a turn shows the other side");
    }
  }

  /** However high the hand goes, the arm's open end is out of the picture and its front end stays at the grip. */
  private static void reaches() {
    float[] m = new float[16], plain = new float[16];
    for (float up : new float[] {0, 0.25f}) for (float back : new float[] {0, 0.25f}) for (float x = -0.5f; x <= 0.7f; x += 0.1f) for (float z = -1.3f; z <= -0.6f; z += 0.1f) {
      float last = 0;
      for (float y = -0.9f; y <= 0.25f; y += 0.01f) {
        float[] hand = {x, y, z}, elbow = {0.8f + 0.5f * (x - 0.631f), -1.15f, -0.45f};
        float reach = InspectArm.reach(hand, elbow, 0.8f, up + 0.72f * back);
        check(reach >= last - 1e-4f && (last == 0 || reach - last < 0.05f) && reach <= 2.6f, "the arm grows steadily as the hand rises: " + last + " to " + reach);
        last = reach;
        InspectArm.matrix(hand, elbow, 30, 0.8f, reach, -1, m);
        InspectArm.matrix(hand, elbow, 30, 0.8f, 1, -1, plain);
        float[] end = apply(m, 0, -2 / 16f, 0), front = apply(m, 0, 10 / 16f, 0), before = apply(plain, 0, 10 / 16f, 0);
        end[1] += up;
        end[2] -= back;
        check(end[2] > -0.05f || end[1] < 0.7f * end[2], "its end shows at " + x + " " + y + " " + z + ": " + end[1] / -end[2]);
        for (int i = 0; i < 3; i++) check(Math.abs(front[i] - before[i]) < 1e-4f, "only the far end moves");
      }
    }
    check(InspectArm.reach(new float[] {0.63f, -0.57f, -0.74f}, new float[] {0.8f, -1.15f, -0.45f}, 0.8f, 0) == 1, "normal length at the normal hold");
  }

  /** The arm behind the item looks the same and is farther away; two arms meet in the middle and no further. */
  private static void clear() {
    float[] view = new float[16], m = new float[16], out = new float[16], elbow = {0.62f, -1.75f, -0.45f};
    InspectArm.matrix(new float[] {0.05f, -0.06f, -1}, new float[] {0.1f, -0.2f, -2}, 10, 1, 1, 0, view); // any view
    for (float x = -0.1f; x <= 0.4f; x += 0.05f) for (float roll = 0; roll < 360; roll += 15) {
      float[] hand = {x, -0.2f, -0.9f};
      InspectArm.matrix(hand, elbow, roll, 0.8f, 1.2f, -1, m);
      InspectArm.behind(view, m, 5, out);
      for (float y = -2; y <= 10; y += 6) {
        float[] a = apply(m, 0.1f, y / 16, 0.1f), b = apply(view, a[0], a[1], a[2]), c = apply(out, 0.1f, y / 16, 0.1f);
        for (int i = 0; i < 3; i++) check(Math.abs(c[i] - 5 * b[i]) < 1e-3f, "the same place in the picture, five times as far");
      }
      m[12] += InspectArm.across(m, -1, false);
      check(InspectArm.across(m, -1, false) < 1e-5f, "the right arm stays on its side");
      if (x >= 0.35f) {
        InspectArm.matrix(hand, elbow, roll, 0.8f, 1.2f, -1, out);
        check(Math.abs(out[12] - m[12]) < 1e-6f, "an arm that is clear is not moved");
      }
    }
  }

  private static float[] apply(float[] m, float x, float y, float z) {
    float[] out = new float[3];
    for (int i = 0; i < 3; i++) out[i] = m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i];
    return out;
  }

  /** At rest: as the game draws it; both bare hands wait just below the screen's edge instead. */
  private static void rests(InspectMove move, String when, float[] v) {
    if (move.kind() == InspectKind.HANDS) {
      check(v[1] >= 0 && v[1] <= 0.2f, move + " waits out of view at the " + when);
      v = v.clone();
      v[1] = 0;
    }
    for (int i = 0; i < 10; i++) {
      float off = place(i) ? v[i] : v[i] - 360 * Math.round(v[i] / 360);
      check(Math.abs(off) < 1e-3f, move + " " + when + ": value " + i + " is " + v[i]);
    }
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
