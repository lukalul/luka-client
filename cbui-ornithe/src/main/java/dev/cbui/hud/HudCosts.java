package dev.cbui.hud;

import dev.cbui.gui.onyx.OnyxOptions;
import java.util.IdentityHashMap;
import java.util.Map;

/** Expert mode: what each HUD box costs the game thread, counted over a second. Nothing is timed while it is off. */
public final class HudCosts {
  private static long version = -1, since;
  private static boolean on;
  private static Map<AbstractHudModule, long[]> now = new IdentityHashMap<>(), last = new IdentityHashMap<>();

  /** Once per pass over the boxes; whether to time them. */
  static boolean begin() {
    long v = OnyxOptions.version();
    if (v != version) {
      version = v;
      on = OnyxOptions.flag("expert", false);
    }
    if (!on) return false;
    long t = System.nanoTime();
    if (t - since > 1_000_000_000L) {
      Map<AbstractHudModule, long[]> old = last;
      last = now;
      now = old;
      now.clear();
      since = t;
    }
    return true;
  }

  static void add(AbstractHudModule module, long nanos) {
    long[] c = now.get(module);
    if (c == null) now.put(module, c = new long[2]);
    c[0] += nanos;
    c[1]++;
  }

  /** "12 us a draw, 60 draws a second", or "" when it was not drawn in the last second. */
  public static String text(AbstractHudModule module) {
    long[] c = last.get(module);
    if (!on || c == null || c[1] == 0) return "";
    return String.format(java.util.Locale.ROOT, "%.0f \u00b5s a draw, %d draws a second", c[0] / 1000.0 / c[1], c[1]);
  }

  /** Every box drawn in the last second, dearest first (test aid: {@code callstatic dev.cbui.hud.HudCosts report}). */
  public static String report() {
    java.util.List<Map.Entry<AbstractHudModule, long[]>> all = new java.util.ArrayList<>(last.entrySet());
    all.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
    StringBuilder out = new StringBuilder();
    for (Map.Entry<AbstractHudModule, long[]> e : all) out.append(e.getKey().name()).append(' ').append(text(e.getKey())).append("; ");
    return out.toString();
  }

  private HudCosts() { }
}
