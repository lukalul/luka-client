package dev.cbui.config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/**
 * Max FPS reaches past the game's own top of 260. The top of the slider means unlimited, as 260 did: the game checks "below
 * the option's maximum" before it caps; FpsLimitMixin answers that check against {@link #MAX}. SubFrame reads luka.fpsMax. A saved 260 (unlimited
 * before) is read as unlimited, see {@link #OLD_UNLIMITED}.
 */
public final class FpsLimit {
  /** The top of the Max FPS slider: unlimited. Every lower value is a cap. */
  public static final int MAX = 2000;

  private FpsLimit() {}

  public static boolean unlimited(int limit) {
    return limit >= MAX || limit <= 0;
  }

  /**
   * The game's own top of the slider, which meant "Unlimited" before luka raised it. A saved 260 is read as unlimited on
   * every start and every options load (FpsLimitOptionsMixin), not once: an options.txt written later with 260 (a fresh
   * install, an older copy put back) held players at 260 FPS.
   */
  public static final int OLD_UNLIMITED = 260;

  /** At start, before anything sets the limit. */
  public static void install() {
    System.setProperty("luka.fpsMax", String.valueOf(MAX));
    try {
      GameSettings.Options.FRAMERATE_LIMIT.setValueMax(MAX);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("fps limit", error);
    }
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (mc.gameSettings.limitFramerate == OLD_UNLIMITED) {
        mc.gameSettings.limitFramerate = MAX;
        mc.gameSettings.saveOptions();
      }
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("fps limit", error);
    }
  }
}
