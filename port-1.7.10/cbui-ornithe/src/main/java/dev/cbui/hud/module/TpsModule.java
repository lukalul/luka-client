package dev.cbui.hud.module;

import dev.cbui.feature.serverfeatures.TickRate;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.cbui.hud.SearchWords;
import java.util.Locale;

/** Ticks per second of the server you are on (20 is full speed), from {@link TickRate}. */
public final class TpsModule extends ValueModule implements SearchWords {
  private final Setting.Slider over = grouped("Display", add(new Setting.Slider("Seconds looked back", 10, 3, 60, 1,
      "Short: shows a lag spike sooner. Long: a calmer number")));
  private Object world;

  public TpsModule() {
    super("TPS", false, Anchor.TOP_RIGHT, -5, 71, "TPS", "20.0", new Range(20, .5f, 15, RED, 19, GREEN));
  }

  @Override public String searchWords() { return "tps server ticks per second lag tick rate speed"; }

  @Override public void tick() {
    if (mc.theWorld != world) {
      world = mc.theWorld;
      TickRate.clear();
    }
    double tps = world == null ? Double.NaN : TickRate.rate(Math.round(over.get()), System.nanoTime());
    if (Double.isNaN(tps)) noValue("--"); else value(tps, String.format(Locale.ROOT, "%.1f", tps));
  }
}
