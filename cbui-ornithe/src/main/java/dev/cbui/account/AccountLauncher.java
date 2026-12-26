package dev.cbui.account;

import java.io.File;
import net.minecraft.client.Minecraft;

/** Finds the luka launcher this game was started from: its accounts and the game's are one file. */
public final class AccountLauncher {

  private AccountLauncher() {}

  /** The launcher jar: the one this game was started from, else the default install. Null when there is none. */
  public static File jar() {
    // the launcher names itself when it starts the game (any version, any system)
    String given = System.getProperty("luka.launcher");
    if (given != null && new File(given).isFile()) return new File(given);
    File gameDir = Minecraft.getMinecraft().mcDataDir.getAbsoluteFile();
    // started by the launcher: game folder is <dist>/luka/game
    File fromLauncher = new File(gameDir.getParentFile() == null || gameDir.getParentFile().getParentFile() == null
        ? gameDir : gameDir.getParentFile().getParentFile(), "luka-launcher.jar");
    if (fromLauncher.isFile()) return fromLauncher;
    String override = System.getProperty("luka.launcher");
    if (override == null) return null;
    File custom = new File(override);
    return custom.isFile() ? custom : null;
  }
}
