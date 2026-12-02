package dev.luka.launcher;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** The launcher's own settings (username, memory, java), kept next to the game files. */
final class Settings {
  private final File file;
  private final Properties values = new Properties();

  Settings(File file) {
    this.file = file;
    if (file.isFile()) {
      try (InputStream in = new FileInputStream(file)) {
        values.load(in);
      } catch (IOException ignored) {
        // start from defaults
      }
    }
  }

  String username() {
    return values.getProperty("username", System.getProperty("user.name", "Player").replaceAll("[^A-Za-z0-9_]", ""));
  }

  int ramMb() {
    try {
      String set = values.getProperty("ramMb");
      return set == null ? defaultRamMb() : Integer.parseInt(set.trim());
    } catch (NumberFormatException e) {
      return defaultRamMb();
    }
  }

  /**
   * RAM for a player who never moved the slider: 3 GB, but at most half of this PC's memory in 512 MB steps and at
   * least 1 GB (2026-12-02, report DRPV5CAK: 3 GB of a 4 GB laptop left Windows about 580 MB and the menu ran at 15-25 FPS).
   */
  static int defaultRamMb() {
    long total = 0;
    try {
      java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
      if (os instanceof com.sun.management.OperatingSystemMXBean)
        total = ((com.sun.management.OperatingSystemMXBean) os).getTotalPhysicalMemorySize();
    } catch (Throwable unknown) {
      total = 0;
    }
    if (total <= 0) return 3072;
    long half = total / 2 / 1048576L / 512 * 512;
    return (int) Math.max(1024, Math.min(3072, half));
  }

  /** Where launcher, mod and dependency updates are announced; the player can change or clear it in launcher.properties. */
  String updateUrl() { return System.getProperty("luka.manifest", values.getProperty("updateUrl", "https://client.luka.wtf/update.json")).trim(); }

  /** Which graphics path the game starts with: "normal" (OpenGL) or "vulkan". */
  String renderer() { return "vulkan".equals(values.getProperty("renderer", "normal").trim()) ? "vulkan" : "normal"; }

  /** Which Minecraft version Play starts: 1.8.9 (the default), 1.7.10 or 26.3. */
  GameVersion version() { return GameVersion.of(values.getProperty("mcVersion", GameVersion.V1_8_9.id).trim()); }

  /** The newest release whose notes this player has been shown. */
  String seenChangelog() { return values.getProperty("seenChangelog", "").trim(); }

  String syncFolder() { return values.getProperty("syncFolder", "").trim(); }

  /** The client ID open-source Minecraft tools use for Microsoft sign-in; it works through login.live.com. */
  private static final String DEFAULT_MS_CLIENT_ID = "00000000402b5328";

  /** True when the sign-in app only works through login.live.com (see MicrosoftAuth). */
  boolean msLiveFlow() {
    String set = values.getProperty("msLiveFlow");
    return set != null ? Boolean.parseBoolean(set.trim()) : DEFAULT_MS_CLIENT_ID.equals(msClientId());
  }

  String msClientId() {
    return values.getProperty("msClientId", DEFAULT_MS_CLIENT_ID);
  }

  /** What the launcher does once the game is running: "close", "hide" or "keep". */
  String onLaunch() {
    return values.getProperty("onLaunch", "keep");
  }

  boolean viaPrism() {
    return Boolean.parseBoolean(values.getProperty("viaPrism", "false"));
  }

  /** Use Nvidia's faster present method for luka's Java (see NvidiaProfile). */
  boolean nvOptimize() { return Boolean.parseBoolean(values.getProperty("nvOptimize", "true")); }

  /** True while luka's Nvidia profile is in place, so turning the option off knows there is something to remove. */
  boolean nvApplied() { return Boolean.parseBoolean(values.getProperty("nvApplied", "false")); }

  /**
   * Extra Java options the player typed under SETTINGS, as typed ("javaArgs" in launcher.properties). Kept here, not in
   * jvmargs.txt: the installer rewrites that file on every install and repair.
   */
  String javaArgsText() { return values.getProperty("javaArgs", "").trim(); }

  /** Splits typed Java options at spaces; "double quotes" keep the spaces inside one option (the quotes are dropped). */
  static List<String> splitArgs(String text) {
    List<String> out = new ArrayList<>();
    StringBuilder arg = new StringBuilder();
    boolean quoted = false, any = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"') {
        quoted = !quoted;
        any = true;
      } else if (Character.isWhitespace(c) && !quoted) {
        if (any) out.add(arg.toString());
        arg.setLength(0);
        any = false;
      } else {
        arg.append(c);
        any = true;
      }
    }
    if (any) out.add(arg.toString());
    return out;
  }

  /**
   * Options that take their value as the next word (--add-opens java.base/java.lang=ALL-UNNAMED). Java also takes them as
   * one word with "=", which is how Play passes them, so a value is never read as an option of its own (2026-12-02: the
   * value was dropped and Java read "-cp" as the value, so the game did not start).
   */
  private static final java.util.Set<String> TWO_WORD = new java.util.HashSet<>(java.util.Arrays.asList(
      "--add-opens", "--add-exports", "--add-reads", "--add-modules", "--enable-native-access", "--limit-modules",
      "--patch-module", "--upgrade-module-path", "--module-path", "-p"));
  /** Options that make Java print something and quit instead of starting the game. */
  private static final java.util.Set<String> QUITS = new java.util.HashSet<>(java.util.Arrays.asList(
      "-version", "--version", "-help", "--help", "-h", "-?", "-X", "--help-extra", "--dry-run", "--list-modules",
      "--describe-module", "-d", "--validate-modules"));

  /** True for an option Play leaves out: the RAM slider sets the memory sizes, the launcher sets the class path, and options that make Java quit. */
  static boolean ignoredArg(String arg) {
    return arg.startsWith("-Xmx") || arg.startsWith("-Xms") || arg.equals("-cp") || arg.equals("-classpath")
        || arg.equals("--class-path") || arg.startsWith("--class-path=") || arg.equals("-jar") || !arg.startsWith("-")
        || QUITS.contains(arg);
  }

  /** The typed options with two-word ones joined into one ("--add-opens x" becomes "--add-opens=x"). */
  private static List<String> joined(String text) {
    List<String> all = splitArgs(text), out = new ArrayList<>();
    for (int i = 0; i < all.size(); i++) {
      String arg = all.get(i);
      if (TWO_WORD.contains(arg) && i + 1 < all.size() && !all.get(i + 1).startsWith("-")) {
        out.add((arg.equals("-p") ? "--module-path" : arg) + "=" + all.get(++i));
      } else if ((arg.equals("-cp") || arg.equals("-classpath") || arg.equals("--class-path") || arg.equals("-jar")) && i + 1 < all.size()) {
        out.add(arg); // a class path option takes its value along (both left out)
        i++;
      } else {
        out.add(arg);
      }
    }
    return out;
  }

  /** A short warning naming every typed Java option Play leaves out, or "" when they are all used. */
  static String javaArgsWarning(String text) {
    List<String> memory = new ArrayList<>(), quits = new ArrayList<>(), classPath = new ArrayList<>(), other = new ArrayList<>();
    for (String arg : joined(text)) {
      if (!ignoredArg(arg)) continue;
      if (arg.startsWith("-Xmx") || arg.startsWith("-Xms")) memory.add(arg);
      else if (QUITS.contains(arg)) quits.add(arg);
      else if (arg.startsWith("-")) classPath.add(arg);
      else other.add(arg);
    }
    List<String> parts = new ArrayList<>();
    if (!memory.isEmpty()) parts.add(String.join(" ", memory) + ": memory is set with the RAM slider");
    if (!quits.isEmpty()) parts.add(String.join(" ", quits) + ": would stop the game from starting");
    if (!classPath.isEmpty()) parts.add(String.join(" ", classPath) + ": the launcher sets the class path and main class");
    if (!other.isEmpty()) parts.add(String.join(" ", other) + ": Java options start with -");
    return parts.isEmpty() ? "" : "Ignored: " + String.join("; ", parts) + ".";
  }

  /** The typed Java options Play adds, without the ones it leaves out ({@link #ignoredArg}). */
  List<String> javaArgs() {
    List<String> out = new ArrayList<>();
    for (String arg : joined(javaArgsText())) {
      if (!ignoredArg(arg)) out.add(arg);
    }
    return out;
  }

  String get(String key, String fallback) {
    return values.getProperty(key, fallback);
  }

  void set(String key, String value) {
    values.setProperty(key, value);
  }

  void save() {
    try {
      file.getParentFile().mkdirs();
      try (OutputStream out = new FileOutputStream(file)) {
        values.store(out, "luka launcher");
      }
    } catch (IOException ignored) {
      // settings are a convenience
    }
  }
}
