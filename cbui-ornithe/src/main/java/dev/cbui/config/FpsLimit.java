package dev.cbui.config;

import java.io.File;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;

/**
 * Max FPS reaches past the game's own top of 260. The top of the slider means unlimited, as 260 did: the game checks "below
 * the option's maximum" before it caps; FpsLimitMixin answers that check against {@link #MAX}. SubFrame reads luka.fpsMax. A saved 260 (unlimited
 * before) becomes {@link #MAX} once.
 */
public final class FpsLimit {
  /** The top of the Max FPS slider: unlimited. Every lower value is a cap. */
  public static final int MAX = 2000;

  private FpsLimit() {}

  public static boolean unlimited(int limit) {
    return limit >= MAX || limit <= 0;
  }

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
      File marker = new File(mc.mcDataDir, "config/cbui/fps-limit-" + MAX + ".txt");
      if (marker.exists()) return;
      if (mc.gameSettings.limitFramerate >= 260) {
        mc.gameSettings.limitFramerate = MAX;
        mc.gameSettings.saveOptions();
      }
      marker.getParentFile().mkdirs();
      marker.createNewFile();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("fps limit", error);
    }
  }
}
