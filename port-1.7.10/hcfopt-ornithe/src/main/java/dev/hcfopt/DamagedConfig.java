package dev.hcfopt;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Ornithe Standard Libraries read the settings files of the mods that use them while the game starts. They expect a
 * missing file, but not a damaged one: a PC that loses power while the file is saved leaves it empty or full of zeros,
 * and from then on the game crashed at every start. Such a file is now renamed to "name.broken" and the mod starts with
 * its default settings, which are saved again when the game closes.
 */
public final class DamagedConfig {
  private DamagedConfig() {
  }

  public static void setAside(Object manager, Object config, RuntimeException why) {
    HcfOptMod.problemOnce("osl-config-read", why);
    try {
      // part of the file may have been read already
      Class.forName("net.ornithemc.osl.config.api.config.Config", false, config.getClass().getClassLoader()).getMethod("resetAll").invoke(config);
      for (Method m : manager.getClass().getDeclaredMethods()) {
        if (!m.getName().equals("getFilePath")) continue;
        m.setAccessible(true);
        Path file = (Path) m.invoke(manager, config);
        Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        return;
      }
    } catch (Exception e) {
      HcfOptMod.problemOnce("osl-config-reset", e);
    }
  }
}
