package dev.luka.launcher;

import java.io.File;
import java.net.URISyntaxException;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Starts the luka launcher. The game files live in the "luka" folder next to this jar (or -Dluka.home=...). */
public final class Main {
  private Main() {}

  public static void main(String[] args) throws Exception {
    File root = null;
    try {
      // Linux: restart once with the desktop's cursor size and theme if the session doesn't give them to X11 programs
      if (LinuxCursor.relaunchIfNeeded(args)) return;
      root = home();
      try {
        UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
      } catch (Exception ignored) {
        // the default look is fine
      }
      final File home = root;
      final boolean accountMode = args.length > 0 && args[0].equals("--accounts");
      // moved to the new launcher (NextLauncher): open that one instead; the game's account window stays here
      if (!accountMode && NextLauncher.forward(root)) return;
      SwingUtilities.invokeLater(() -> {
        try {
          new LauncherFrame(home, accountMode).setVisible(true);
        } catch (Throwable t) {
          startFailed(home, t);
        }
      });
    } catch (Throwable t) {
      startFailed(root, t);
    }
  }

  /** Exit code meaning "the player was shown what went wrong" (Luka.exe then shows nothing more). */
  static final int TOLD_PLAYER = 75;

  /**
   * The launcher could not start: javaw has no console, so without this the player saw nothing at all (2026-12-03
   * report). Writes the error to launcher.log, shows it, and ends the launcher.
   */
  static void startFailed(File root, Throwable error) {
    File log = new File(root != null ? root : new File(System.getProperty("user.home"), "luka"), "launcher.log");
    try {
      log.getParentFile().mkdirs();
      java.io.StringWriter trace = new java.io.StringWriter();
      error.printStackTrace(new java.io.PrintWriter(trace));
      try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(log, true), java.nio.charset.StandardCharsets.UTF_8)) {
        w.write(new java.util.Date() + "  The launcher could not start: " + trace + System.lineSeparator());
      }
    } catch (Throwable ignored) {
      // the message below still tells the player
    }
    int code = 1;
    try {
      javax.swing.JOptionPane.showMessageDialog(null,
          "luka's launcher could not start:\n\n" + error + "\n\nIf this keeps happening, ask on luka's Discord and send this file:\n" + log,
          "luka", javax.swing.JOptionPane.ERROR_MESSAGE);
      code = TOLD_PLAYER;
    } catch (Throwable ignored) {
      // no window possible: Luka.exe shows its own message for exit code 1
    }
    System.exit(code);
  }

  /** The jar this launcher runs from; null when it runs from a classes folder. */
  static File launcherJar() {
    try {
      File jar = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      return jar.isFile() ? jar.getAbsoluteFile() : null;
    } catch (Exception e) {
      return null;
    }
  }

  private static File home() throws URISyntaxException {
    String override = System.getProperty("luka.home");
    if (override != null) return new File(override);
    File jar = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    File dir = jar.isFile() ? jar.getParentFile() : jar;
    return new File(dir, "luka");
  }
}
