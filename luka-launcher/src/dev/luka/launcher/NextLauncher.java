package dev.luka.launcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/**
 * The move to luka's new launcher (Tauri, luka-launcher-next) on Windows. The signed update list's {@code nextLauncher}
 * entry names its installer ({@code version}, {@code file}, {@code url}, {@code sha512}); this launcher downloads it, checks
 * the SHA-512 from the signed list, runs it as an ordinary silent per-user install ({@code /S /MIGRATE}: no administrator,
 * the installer's own hooks point the "luka" Start menu and desktop shortcuts to the new launcher), starts the new
 * launcher with {@code --moved} and closes. Both launchers use the same luka folder (settings, accounts, game files), so
 * nothing is copied. Anything that fails leaves this launcher as it was; the next try is a day later.
 *
 * <p>Afterwards a start of this launcher (an old pinned Luka.exe, say) opens the new one instead ({@link #forward}),
 * except for the game's account window ({@code --accounts}). If the new launcher was uninstalled, this one stays and never
 * moves again. If the new launcher does not open, starting luka a second time within two minutes opens this one.
 * State: {@code <luka folder>/next-launcher.properties}.
 */
final class NextLauncher {
  private static final String STATE = "next-launcher.properties";
  private static final long RETRY_MS = 24L * 60 * 60 * 1000;
  private static final long SECOND_START_MS = 2L * 60 * 1000;

  private NextLauncher() {}

  /** At start: a player who already moved gets the new launcher. True when it was started (this one should quit). */
  static boolean forward(File root) {
    if (!Platform.windows() && !Platform.linux()) return false;
    Properties state = load(root);
    String exe = state.getProperty("exe", "");
    if (exe.isEmpty() || "true".equals(state.getProperty("removed"))) return false;
    if (!new File(exe).isFile()) {
      // the player uninstalled the new launcher: stay on this one for good
      state.setProperty("removed", "true");
      save(root, state);
      return false;
    }
    long last = number(state.getProperty("forwardedAt"));
    long now = System.currentTimeMillis();
    state.setProperty("forwardedAt", Long.toString(now));
    save(root, state);
    if (now - last < SECOND_START_MS) return false; // second start in a row: the new one may not open, so this one does
    try {
      start(new File(exe), root, false);
      return true;
    } catch (IOException failed) {
      return false;
    }
  }

  /** The list's nextLauncher entry when this launcher should move now, else null. {@code body} is the checked list. */
  static Map<String,String> due(File root, String body) {
    if (body == null || (!Platform.windows() && !Platform.linux())) return null;
    // Linux (2026-12-04, owner: Linux players move too): its own entry, a .tar.gz of the new launcher's folder
    String listKey = Platform.windows() ? "nextLauncher" : "nextLauncherLinux", ext = Platform.windows() ? ".exe" : ".tar.gz";
    Map<String,Object> entry;
    try {
      Object list = Installer.Json.parse(body);
      if (!(list instanceof Map)) return null;
      Object e = ((Map<?,?>) list).get(listKey);
      if (!(e instanceof Map)) return null;
      @SuppressWarnings("unchecked") Map<String,Object> m = (Map<String,Object>) e;
      entry = m;
    } catch (Exception unreadable) {
      return null;
    }
    Map<String,String> out = new HashMap<String,String>();
    for (String key : new String[] {"version", "file", "url", "sha512"}) {
      Object value = entry.get(key);
      if (!(value instanceof String) || ((String) value).trim().isEmpty()) return null;
      out.put(key, ((String) value).trim());
    }
    String file = out.get("file");
    if (!file.toLowerCase(java.util.Locale.ROOT).endsWith(ext) || !file.equals(new File(file).getName()) || file.contains("..")) return null;
    if (out.get("sha512").length() != 128) return null;
    Properties state = load(root);
    if (!state.getProperty("exe", "").isEmpty() || "true".equals(state.getProperty("removed"))) return null;
    if (System.currentTimeMillis() - number(state.getProperty("failedAt")) < RETRY_MS) return null;
    return out;
  }

  /** The new launcher's installer, downloaded and checked (kept for the install step). */
  static File download(File root, Map<String,String> entry) throws IOException {
    File target = new File(new File(root, "downloads"), entry.get("file"));
    if (Updater.matches(target, entry.get("sha512"))) return target;
    File part = new File(target.getPath() + ".download");
    Updater.download(entry.get("url"), part, entry.get("sha512"), false);
    if (target.isFile() && !target.delete()) throw new IOException("Could not replace " + target.getName());
    if (!part.renameTo(target)) throw new IOException("Could not save " + target.getName());
    if (!Updater.matches(target, entry.get("sha512"))) throw new IOException("SHA-512 mismatch for " + target.getName());
    return target;
  }

  /**
   * Runs the installer (silent, per user), finds the new launcher and starts it. Returns the started launcher's exe.
   * A launcher started by hand (a developer's test run, no -Dluka.app) never touches the PC's shortcuts.
   */
  static File install(File root, File installer, Map<String,String> entry) throws Exception {
    if (!Updater.matches(installer, entry.get("sha512"))) throw new IOException("SHA-512 mismatch for " + installer.getName());
    if (Platform.linux()) return installLinux(root, installer, entry);
    File installed = new File(installer.getParentFile(), "luka-launcher-installed.txt");
    installed.delete();
    ProcessBuilder run = Dev.allowed()
        ? new ProcessBuilder(installer.getAbsolutePath(), "/S", "/NS", "/MIGRATE", "/NOLINKS")
        : new ProcessBuilder(installer.getAbsolutePath(), "/S", "/MIGRATE");
    run.directory(installer.getParentFile()).redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.appendTo(new File(installer.getParentFile(), "installer-output.txt")));
    Process process = run.start();
    if (!process.waitFor(3, TimeUnit.MINUTES)) {
      process.destroy();
      throw new IOException("The new launcher's installer did not finish");
    }
    if (process.exitValue() != 0) throw new IOException("The new launcher's installer stopped (exit code " + process.exitValue() + ")");
    File exe = installed.isFile() ? new File(new String(Files.readAllBytes(installed.toPath()), StandardCharsets.UTF_16).trim()) : null;
    installed.delete();
    if (exe == null || !exe.isFile()) throw new IOException("The new launcher was not found after its install");
    start(exe, root, true);
    Properties state = load(root);
    state.setProperty("version", entry.get("version"));
    state.setProperty("exe", exe.getAbsolutePath());
    state.setProperty("movedAt", Long.toString(System.currentTimeMillis()));
    state.setProperty("forwardedAt", "0");
    state.remove("failedAt");
    state.remove("failure");
    save(root, state);
    return exe;
  }

  /**
   * Linux: the archive (one folder "luka-launcher" with the program "luka" and its icon) is unpacked with the system's tar
   * into ${XDG_DATA_HOME:-~/.local/share}/luka-launcher (the old copy is swapped out only after a good unpack), a menu
   * entry "luka launcher" is written to applications/, and the new launcher is started with the same check as on
   * Windows: if it cannot run here (WebKitGTK missing, say) it closes at once, the move counts as failed and this
   * launcher stays. Both use the same luka folder (${XDG_DATA_HOME:-~/.local/share}/luka).
   */
  private static File installLinux(File root, File archive, Map<String,String> entry) throws Exception {
    String xdg = System.getenv("XDG_DATA_HOME");
    File data = xdg != null && !xdg.trim().isEmpty() ? new File(xdg.trim()) : new File(System.getProperty("user.home"), ".local/share");
    File dir = new File(data, "luka-launcher"), staging = new File(archive.getParentFile(), "luka-launcher-unpack");
    deleteTree(staging);
    if (!staging.mkdirs()) throw new IOException("Could not create " + staging);
    Process tar = new ProcessBuilder("tar", "-xzf", archive.getAbsolutePath(), "-C", staging.getAbsolutePath()).redirectErrorStream(true).start();
    if (!tar.waitFor(2, TimeUnit.MINUTES) || tar.exitValue() != 0) throw new IOException("Could not unpack the new launcher (tar)");
    File unpacked = new File(staging, "luka-launcher");
    File program = new File(unpacked, "luka");
    if (!program.isFile()) throw new IOException("The new launcher's archive has no program in it");
    program.setExecutable(true, false);
    File old = new File(data, "luka-launcher.old");
    deleteTree(old);
    if (dir.exists() && !dir.renameTo(old)) throw new IOException("Could not replace " + dir);
    if (!unpacked.renameTo(dir)) {
      old.renameTo(dir);
      throw new IOException("Could not move the new launcher into " + dir);
    }
    deleteTree(staging);
    deleteTree(old);
    File exe = new File(dir, "luka");
    if (!Dev.allowed()) {
      File apps = new File(data, "applications");
      apps.mkdirs();
      String desktop = "[Desktop Entry]\nType=Application\nName=luka launcher\nComment=luka client for Minecraft\n"
          + "Exec=\"" + exe.getAbsolutePath() + "\"\nIcon=" + new File(dir, "luka.png").getAbsolutePath()
          + "\nTerminal=false\nCategories=Game;\n";
      Files.write(new File(apps, "luka-launcher.desktop").toPath(), desktop.getBytes(StandardCharsets.UTF_8));
    }
    start(exe, root, true);
    Properties state = load(root);
    state.setProperty("version", entry.get("version"));
    state.setProperty("exe", exe.getAbsolutePath());
    state.setProperty("movedAt", Long.toString(System.currentTimeMillis()));
    state.setProperty("forwardedAt", "0");
    state.remove("failedAt");
    state.remove("failure");
    save(root, state);
    return exe;
  }

  private static void deleteTree(File f) {
    File[] kids = f.listFiles();
    if (kids != null) for (File k : kids) deleteTree(k);
    f.delete();
  }

  /** Records a failed move: this launcher stays, the next try is a day later. */
  static void failed(File root, String why) {
    Properties state = load(root);
    state.setProperty("failedAt", Long.toString(System.currentTimeMillis()));
    state.setProperty("failure", why == null ? "" : why);
    save(root, state);
  }

  /** Starts the new launcher on the same luka folder; with {@code check}, fails when it closes within a few seconds. */
  private static void start(File exe, File root, boolean check) throws IOException {
    ProcessBuilder pb = check
        ? new ProcessBuilder(exe.getAbsolutePath(), "--moved", "--home", root.getAbsolutePath())
        : new ProcessBuilder(exe.getAbsolutePath(), "--home", root.getAbsolutePath());
    Process p = pb.directory(exe.getParentFile()).start();
    if (!check) return;
    try {
      if (p.waitFor(5, TimeUnit.SECONDS)) throw new IOException("The new launcher closed right after starting (exit code " + p.exitValue() + ")");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  private static Properties load(File root) {
    Properties p = new Properties();
    File file = new File(root, STATE);
    if (file.isFile()) try (InputStream in = new FileInputStream(file)) { p.load(in); } catch (IOException unreadable) { p.clear(); }
    return p;
  }

  private static void save(File root, Properties p) {
    root.mkdirs();
    try (OutputStream out = new FileOutputStream(new File(root, STATE))) {
      p.store(out, "luka: the move to the new launcher (NextLauncher.java)");
    } catch (IOException ignored) {
      // next start tries again
    }
  }

  private static long number(String text) {
    try { return text == null ? 0 : Long.parseLong(text.trim()); } catch (NumberFormatException bad) { return 0; }
  }
}
