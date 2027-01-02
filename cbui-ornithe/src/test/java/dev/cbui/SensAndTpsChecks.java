package dev.cbui;

import dev.cbui.feature.mousesens.Sensitivity;
import dev.cbui.feature.serverfeatures.TickRate;

/** Plain-Java checks: centimetres for a full turn against the game's sensitivity, and ticks per second from time packets. */
final class SensAndTpsChecks {
  private static final long SECOND = 1_000_000_000L;

  private SensAndTpsChecks() {}

  static void run() {
    sensitivity();
    ticks();
  }

  private static void sensitivity() {
    // 100% in the game (0.5) turns 0.15 degrees a count: 2,400 counts for a turn
    near(Sensitivity.cm(0.5, 800), 2400 / 800.0 * 2.54, 0.001, "100% at 800 DPI");
    for (double dpi : new double[] {400, 800, 1600, 26000})
      for (double cm : new double[] {5, 10, 25, 40}) {
        float s = Sensitivity.of(cm, dpi);
        if (s > 0 && s < 1) near(Sensitivity.cm(s, dpi), cm, 0.001 * cm, cm + " cm at " + dpi);
      }
    near(Sensitivity.of(500, 400), 0, 0, "slower than the game can");
    near(Sensitivity.of(0.1, 400), 1, 0, "faster than the game can");
    near(Sensitivity.shared(Float.NaN, 800, 1600), 1600, 0, "only the second card was ever set");
    near(Sensitivity.shared(Float.NaN, 400, 1600), 400, 0, "both set differently before they were one");
    near(Sensitivity.shared(800, 1600, 800), 1600, 0, "changed on the first card");
    near(Sensitivity.shared(1600, 1600, 800), 800, 0, "changed on the second card");
    near(Sensitivity.shared(1600, 400, 400), 400, 0, "a profile that changes both");
    dev.cbui.hud.Setting.Choice key = new dev.cbui.hud.Setting.Choice("Key", "Hold", "Hold", "Toggle").was("Press on / press off", "Toggle").was("While held", "Hold");
    key.set("Press on / press off");
    if (!key.get().equals("Toggle")) throw new AssertionError("an old name of a choice: " + key.get());
    key.set("nonsense");
    if (!key.get().equals("Toggle")) throw new AssertionError("an unknown choice changes nothing");
  }

  private static void ticks() {
    TickRate.clear();
    long t = 5 * SECOND;
    if (!Double.isNaN(TickRate.rate(10, t))) throw new AssertionError("a rate from nothing");
    long age = 1000;
    for (int i = 0; i < 200; i++) TickRate.packet(age += 20, t += SECOND);
    near(TickRate.rate(10, t), 20, 0.01, "on time");
    for (int i = 0; i < 30; i++) TickRate.packet(age += 20, t += 2 * SECOND);
    near(TickRate.rate(10, t), 10, 0.01, "half speed");
    near(TickRate.rate(60, t), 10, 0.01, "half speed over a minute");
    double hanging = TickRate.rate(10, t + 10 * SECOND);
    if (!(hanging < 6)) throw new AssertionError("a hanging server still shows " + hanging);
    for (int i = 0; i < 20; i++) TickRate.packet(age += 20, t += SECOND * 9 / 10);
    near(TickRate.rate(10, t), 20, 0, "never above 20");
    TickRate.packet(50, t += SECOND);
    if (!Double.isNaN(TickRate.rate(10, t))) throw new AssertionError("another world starts over");
  }

  private static void near(double value, double wanted, double off, String what) {
    if (Math.abs(value - wanted) > off) throw new AssertionError(what + ": " + value + ", wanted " + wanted);
  }
}
