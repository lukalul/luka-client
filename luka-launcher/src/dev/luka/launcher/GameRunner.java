package dev.luka.launcher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.FileVisitResult;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Prepares and starts the client: downloads missing Minecraft assets, unpacks the native libraries and runs the game
 * with the class path, Java flags and arguments that the bundle describes.
 */
final class GameRunner {
  static final String MAIN_CLASS = "net.fabricmc.loader.impl.launch.knot.KnotClient";
  private static final Pattern ASSET_ENTRY = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{\\s*\"hash\"\\s*:\\s*\"([0-9a-f]{40})\"");
  /** Encrypted copies of luka's mods, shipped by releases 1.4.0 and 1.4.1; this launcher no longer opens them. */
  private static final String ENCRYPTED = ".jar.enc";

  /** The identity the game starts with. */
  static final class Identity {
    String name, uuid, accessToken = "0", userType = "legacy";
  }

  private final File root; // the luka folder next to the launcher
  private final GameVersion version;
  private final File home; // this version's own files (the luka folder itself for 1.8.9)
  private Identity identity;
  private final Settings settings;
  private final Consumer<String> log;
  private final ProgressSink progress;
  private volatile Process process;
  /** Extra JVM options, after luka's own (debug mode, the Discord status file). */
  private final List<String> extraJvmArgs = new ArrayList<>();

  void addJvmArg(String arg) {
    extraJvmArgs.add(arg);
  }

  /** Told the game process as soon as it starts (debug mode records its CPU and GPU use). */
  private Consumer<Process> onStart;

  /** Called with the game's process once it started; several listeners run in the order added. */
  void onStart(Consumer<Process> listener) {
    onStart = onStart == null ? listener : onStart.andThen(listener);
  }

  interface ProgressSink {
    void update(String status, double fraction);
  }

  GameRunner(File root, Settings settings, Identity identity, Consumer<String> log, ProgressSink progress) {
    this.root = root;
    this.identity = identity;
    this.settings = settings;
    this.version = settings.version();
    this.home = version.home(root);
    this.log = log;
    this.progress = progress;
  }

  File gameDir() {
    return new File(home, "game");
  }

  boolean isGameRunning() { return process != null && process.isAlive(); }

  /** The game's last 400 output lines (Java's own start-up errors land here, not in latest.log); read by Diagnosis. */
  private final java.util.ArrayDeque<String> outputTail = new java.util.ArrayDeque<>();

  String outputTail() {
    synchronized (outputTail) {
      return String.join("\n", outputTail);
    }
  }

  /** Runs the whole sequence and waits for the game to close. Returns the game's exit code. */
  int play() throws Exception {
    File libs = new File(home, "libs");
    if (!libs.isDirectory()) throw new IOException("Missing the game files (" + libs + "). Run build-launcher.ps1 first.");
    progress.update("Checking game files", 0.02);
    File assets = new File(root, "assets");
    ensureAssets(assets);
    progress.update("Unpacking natives", 0.9);
    File natives = version.modern ? modernNatives() : unpackNatives();
    progress.update("Starting luka", 0.95);
    sweepOldLaunchTempDirs();
    List<String> command = command(libs, assets, natives);
    log.accept("Command: " + String.join(" ", command).replace(identity.accessToken, "***"));
    NvidiaProfile.apply(settings, new File(command.get(0)), log);
    gameDir().mkdirs();
    int scrubbed = LogScrub.scrubGameFolder(gameDir());
    if (scrubbed > 0) log.accept("Removed sign-in secrets from " + scrubbed + " old log file(s)");
    ProcessBuilder builder = new ProcessBuilder(command).directory(gameDir()).redirectErrorStream(true);
    process = builder.start();
    if (onStart != null) onStart.accept(process);
    progress.update("Playing", 1.0);
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        line = LogScrub.clean(line);
        synchronized (outputTail) {
          outputTail.addLast(line);
          if (outputTail.size() > 400) outputTail.removeFirst();
        }
        log.accept(line);
      }
    }
    int code = process.waitFor();
    process = null;
    LogScrub.scrubGameFolder(gameDir()); // a Java crash file lists the whole command line, sign-in token included
    return code;
  }

  /**
   * Launchers of releases 1.4.0 and 1.4.1 opened encrypted mods into luka-launch-* temp folders: deletes any they left
   * behind, except those a game still has open (on Windows a folder with open files cannot be renamed; on Linux a
   * running process names the folder on its command line).
   */
  private static void sweepOldLaunchTempDirs() {
    File[] old = new File(System.getProperty("java.io.tmpdir")).listFiles((dir, name) -> name.startsWith("luka-launch-"));
    if (old == null) return;
    for (File dir : old) {
      if (!dir.isDirectory() || inUseByGame(dir)) continue;
      deleteTree(dir);
    }
  }

  private static boolean inUseByGame(File dir) {
    if (Platform.windows()) {
      File probe = new File(dir.getParentFile(), dir.getName() + ".sweep");
      if (!dir.renameTo(probe)) return true;   // something holds a file inside open
      if (!probe.renameTo(dir)) deleteTree(probe); // could not put it back: it is free, so delete it under that name
      return false;
    }
    File[] procs = new File("/proc").listFiles((d, name) -> name.chars().allMatch(Character::isDigit));
    if (procs == null) return true;            // cannot tell: leave it
    byte[] needle = dir.getAbsolutePath().getBytes(StandardCharsets.UTF_8);
    for (File p : procs) {
      try {
        byte[] cmd = Files.readAllBytes(new File(p, "cmdline").toPath());
        if (indexOf(cmd, needle) >= 0) return true;
      } catch (IOException | SecurityException gone) {
        // the process ended or is not ours
      }
    }
    return false;
  }

  private static int indexOf(byte[] hay, byte[] needle) {
    outer:
    for (int i = 0; i + needle.length <= hay.length; i++) {
      for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
      return i;
    }
    return -1;
  }

  private static void deleteTree(File root) {
    try {
      Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
        @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
          Files.deleteIfExists(file);
          return FileVisitResult.CONTINUE;
        }
        @Override public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
          Files.deleteIfExists(dir);
          return FileVisitResult.CONTINUE;
        }
      });
    } catch (IOException ignored) {
      // best-effort: what is left (a file still open) goes on the next launch's sweep
    }
  }

  /**
   * Tests only (test/.../DryRunInstall): the command play() would run, after the same preparation except the asset
   * download. Nothing is started.
   */
  List<String> dryRunCommand() throws Exception {
    File libs = new File(home, "libs");
    if (!libs.isDirectory()) throw new IOException("Missing the game files (" + libs + ")");
    File natives = version.modern ? modernNatives() : unpackNatives();
    return command(libs, new File(root, "assets"), natives);
  }

  /** A modern version's asset index id (from its install), or the fixed one of the old versions. */
  private String assetIndex() {
    return version.modern ? Installer.launchProperties(home).getProperty("assetIndex", "") : version.assetIndex;
  }

  private String assetIndexUrl() {
    return version.modern ? Installer.launchProperties(home).getProperty("assetIndexUrl", "") : version.assetIndexUrl;
  }

  /** LWJGL 3 unpacks its own natives (from the classifier jars on the class path) into the folder its flag names. */
  private File modernNatives() {
    File natives = new File(home, "natives");
    natives.mkdirs();
    return natives;
  }

  /**
   * A modern version's command: Mojang's and Fabric's Java flags from the install (jvmargs.txt, ${...} filled in here),
   * luka's own flags as for the old versions, the generated class path, Fabric's main class and the game arguments
   * modern Minecraft takes (no --userType or --userProperties), then the
   * arguments of the chosen renderer from the update list (gameargs-<renderer>.txt: --graphicsBackend).
   */
  private List<String> modernCommand(File libs, File assets, File natives) throws Exception {
    java.util.Properties launch = Installer.launchProperties(home);
    List<String> command = new ArrayList<>();
    command.add(javaExecutable());
    // IPv4 sockets for the game's connections (2026-12-03, players: ExitLag lowers ping on Lunar but not on luka): without
    // this Java on Windows opens IPv6 dual-stack sockets even to IPv4 servers, and ping-reducing tunnels (ExitLag, WTFast,
    // Mudfish ...) only redirect plain IPv4 ones. It was dropped once because server lookups failed with it; the real
    // cause of those was Mojang's blocklist breaking JNDI on Java 25, fixed in hcfopt (SrvLookup). A player who needs
    // IPv6 can put -Djava.net.preferIPv4Stack=false in the Java options: theirs come later and win.
    command.add("-Djava.net.preferIPv4Stack=true");
    StringBuilder classpath = new StringBuilder();
    for (String entry : lines(new File(home, "classpath.txt"))) {
      if (classpath.length() > 0) classpath.append(File.pathSeparatorChar);
      classpath.append(new File(libs, entry).getAbsolutePath());
    }
    java.util.Map<String, String> vars = new java.util.HashMap<>();
    vars.put("natives_directory", natives.getAbsolutePath());
    vars.put("launcher_name", "luka");
    vars.put("launcher_version", LauncherFrame.VERSION);
    vars.put("library_directory", libs.getAbsolutePath());
    vars.put("classpath_separator", File.pathSeparator);
    vars.put("version_name", "luka");
    for (String arg : lines(new File(home, "jvmargs.txt"))) {
      if (!Platform.windows() && arg.contains("sun.awt.windows")) continue;
      String filled = fill(arg, vars);
      command.add(filled);
      // the folders Mojang's flags put under the natives folder (java, jna, lwjgl, netty) have to exist
      int eq = filled.indexOf('=');
      if (filled.startsWith("-D") && eq > 0 && filled.substring(eq + 1).startsWith(natives.getAbsolutePath())) new File(filled.substring(eq + 1)).mkdirs();
    }
    int ram = Math.max(1024, settings.ramMb());
    command.add("-Xms" + ram + "m");
    command.add("-Xmx" + ram + "m");
    // Class metadata and compiled code grow fast while 26.x starts and loads a world; at the JVM's default thresholds each
    // step is a GC pause (rig, 2026-11-28, JFR, two runs each: 21 pauses / ~370 ms in the first 25 s, 16 of them
    // "Metadata/CodeCache GC Threshold"; with these two flags 7 pauses / ~215 ms, and steady pauses 3-4 ms instead of 9-11).
    command.add("-XX:MetaspaceSize=256m");
    command.add("-XX:ReservedCodeCacheSize=512m");
    // jvmargs.txt carries Mojang's -XX:StackShadowPages=32 for 26.x: it must stay. Without it 26.3 dies natively at start in
    // most starts (the JVM's stack check on a resource-loading thread hits uncommitted stack; no crash report). Tested
    // 2026-11-28. Mojang's 1.21.11 json does not pass it; 1.21.11 on Java 25 started 16/16 without it on the rig
    // (2026-12-02, Sodium and VulkanMod), but it is added anyway: same Java, same kind of threads, and it costs nothing.
    boolean shadowPages = false;
    for (String arg : command) if (arg.startsWith("-XX:StackShadowPages=")) shadowPages = true;
    if (!shadowPages) command.add("-XX:StackShadowPages=32");
    // Generational ZGC instead of Java's default G1 (2026-12-03, rig travel test on 1.21.11: loading chunks while moving,
    // G1 paused 10-15 ms every ~2 s = 14-17 frames over 10 ms in 30 s, worst 16-24 ms; ZGC 0 over 10 ms, worst 8-9 ms,
    // same average FPS, also with a 2 GB heap). Only on PCs with 8+ CPU threads: limited to 4 threads ZGC stuttered as
    // much as G1 and was ~5 % slower; with 8 it was 0 frames over 10 ms vs 17-21 at ~3 % lower average FPS.
    // A GC the player picks in SETTINGS replaces it (addPlayerJavaArgs).
    boolean gc = false;
    for (String arg : command) if (arg.matches("-XX:\\+Use\\w*GC")) gc = true;
    if (!gc && Runtime.getRuntime().availableProcessors() >= 8) command.add("-XX:+UseZGC");
    File launcherJar = Main.launcherJar();
    if (launcherJar != null) command.add("-Dluka.launcher=" + launcherJar.getAbsolutePath());
    command.add("-Dluka.home=" + root.getAbsolutePath());
    command.add("-Dluka.accounts=" + new File(root, "accounts.properties").getAbsolutePath());
    command.add("-Dluka.installId=" + installId());
    File renderer = new File(home, "renderers/" + settings.renderer());
    File mods = new File(gameDir(), "mods");
    if (!encryptedJars(mods).isEmpty() || !encryptedJars(renderer).isEmpty())
      throw new IOException("This luka download is from an older release. Press Play again in a few minutes, or use Repair.");
    if (renderer.isDirectory()) command.add("-Dfabric.addMods=" + renderer.getAbsolutePath());
    command.addAll(extraJvmArgs);
    addPlayerJavaArgs(command);
    command.add("-cp");
    command.add(classpath.toString());
    command.add(launch.getProperty("mainClass", MAIN_CLASS));
    command.add("--username");
    command.add(identity.name);
    command.add("--version");
    command.add("luka");
    command.add("--gameDir");
    command.add(gameDir().getAbsolutePath());
    command.add("--assetsDir");
    command.add(assets.getAbsolutePath());
    command.add("--assetIndex");
    command.add(assetIndex());
    command.add("--uuid");
    command.add(identity.uuid);
    command.add("--accessToken");
    command.add(identity.accessToken);
    command.add("--versionType");
    command.add(launch.getProperty("versionType", "release"));
    for (String arg : lines(new File(home, "gameargs.txt"))) command.add(fill(arg, vars));
    command.addAll(lines(new File(home, "gameargs-" + settings.renderer() + ".txt")));
    return command;
  }

  /**
   * The Java options the player typed under SETTINGS (Settings.javaArgs), after luka's own so a -D the player sets wins.
   * Memory sizes and class path options are left out (the RAM slider and the launcher set those) and the log says so.
   */
  private void addPlayerJavaArgs(List<String> command) {
    List<String> args = settings.javaArgs();
    String warning = Settings.javaArgsWarning(settings.javaArgsText());
    if (!warning.isEmpty()) log.accept("Java arguments: " + warning);
    if (args.isEmpty()) return;
    log.accept("Java arguments from SETTINGS: " + String.join(" ", args));
    // a garbage collector the player picks replaces luka's: Java refuses to start with two
    boolean ownGc = false;
    for (String arg : args) if (arg.matches("-XX:\\+Use\\w*GC")) ownGc = true;
    if (ownGc) command.removeIf(arg -> arg.matches("-XX:\\+Use\\w*GC"));
    // an -XX option this Java does not know (typo, older or newer Java) is skipped instead of stopping the game
    command.add("-XX:+IgnoreUnrecognizedVMOptions");
    command.addAll(args);
  }

  /** Fills in ${name} placeholders of version json arguments; unknown ones are left as they are. */
  private static String fill(String arg, java.util.Map<String, String> vars) {
    StringBuilder out = new StringBuilder();
    int at = 0;
    while (true) {
      int start = arg.indexOf("${", at);
      int end = start < 0 ? -1 : arg.indexOf('}', start);
      if (end < 0) break;
      String value = vars.get(arg.substring(start + 2, end));
      out.append(arg, at, start).append(value != null ? value : arg.substring(start, end + 1));
      at = end + 1;
    }
    return out.append(arg.substring(at)).toString();
  }

  private List<String> command(File libs, File assets, File natives) throws Exception {
    if (version.modern) return modernCommand(libs, assets, natives);
    List<String> command = new ArrayList<>();
    command.add(javaExecutable());
    // IPv4 sockets for the game's connections (2026-12-03, players: ExitLag lowers ping on Lunar but not on luka): without
    // this Java on Windows opens IPv6 dual-stack sockets even to IPv4 servers, and ping-reducing tunnels (ExitLag, WTFast,
    // Mudfish ...) only redirect plain IPv4 ones. It was dropped once because server lookups failed with it; the real
    // cause of those was Mojang's blocklist breaking JNDI on Java 25, fixed in hcfopt (SrvLookup). A player who needs
    // IPv6 can put -Djava.net.preferIPv4Stack=false in the Java options: theirs come later and win.
    command.add("-Djava.net.preferIPv4Stack=true");
    for (String arg : lines(new File(home, "jvmargs.txt"))) {
      // the Windows toolkit package only exists on Windows; opening it elsewhere only prints a warning
      if (!Platform.windows() && arg.contains("sun.awt.windows")) continue;
      // set once above (older installs also have it in their jvmargs.txt)
      if (arg.startsWith("-Djava.net.preferIPv4Stack")) continue;
      command.add(arg);
    }
    int ram = Math.max(1024, settings.ramMb());
    command.add("-Xms" + ram + "m");
    command.add("-Xmx" + ram + "m");
    command.add("-Djava.library.path=" + natives.getAbsolutePath());
    // where the game's account screen finds this launcher, its home folder and the shared account list
    File launcherJar = Main.launcherJar();
    if (launcherJar != null) command.add("-Dluka.launcher=" + launcherJar.getAbsolutePath());
    command.add("-Dluka.home=" + root.getAbsolutePath());
    command.add("-Dluka.accounts=" + new File(root, "accounts.properties").getAbsolutePath());
    String installId = installId();
    command.add("-Dluka.installId=" + installId);
    File renderer = new File(home, "renderers/" + settings.renderer());
    File mods = new File(gameDir(), "mods");
    // An encrypted mod left here means the update list still names one (an older release): Fabric cannot load it, so
    // stop Play instead of starting a game with luka's mods missing
    if (!encryptedJars(mods).isEmpty() || !encryptedJars(renderer).isEmpty())
      throw new IOException("This luka download is from an older release. Press Play again in a few minutes, or use Repair.");
    if (renderer.isDirectory()) command.add("-Dfabric.addMods=" + renderer.getAbsolutePath());
    command.addAll(extraJvmArgs);
    addPlayerJavaArgs(command);
    StringBuilder classpath = new StringBuilder();
    for (String entry : lines(new File(home, "classpath.txt"))) {
      File path = new File(libs, entry);
      if (classpath.length() > 0) classpath.append(File.pathSeparatorChar);
      classpath.append(path.getAbsolutePath());
    }
    command.add("-cp");
    command.add(classpath.toString());
    command.add(MAIN_CLASS);
    command.add("--username");
    command.add(identity.name);
    command.add("--version");
    command.add("luka");
    command.add("--gameDir");
    command.add(gameDir().getAbsolutePath());
    command.add("--assetsDir");
    command.add(assets.getAbsolutePath());
    command.add("--assetIndex");
    command.add(version.assetIndex);
    command.add("--uuid");
    command.add(identity.uuid);
    command.add("--accessToken");
    command.add(identity.accessToken);
    command.add("--userProperties");
    command.add("{}");
    command.add("--userType");
    command.add(identity.userType);
    return command;
  }

  private String javaExecutable() throws Exception {
    File selected = Installer.findUsableRuntime(root, settings);
    if (selected == null) selected = Installer.ensureRuntime(root, (status, fraction) -> progress.update(status, fraction));
    return selected.getAbsolutePath();
  }

  private static List<String> lines(File file) throws IOException {
    if (!file.isFile()) return Collections.emptyList();
    List<String> out = new ArrayList<>();
    for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
      line = line.trim();
      if (!line.isEmpty() && !line.startsWith("#")) out.add(line);
    }
    return out;
  }

  /** Unpacks the platform libraries of natives/*.jar into a fresh folder. */
  private File unpackNatives() throws IOException {
    File target = new File(home, "natives-unpacked");
    target.mkdirs();
    File[] jars = new File(home, "natives").listFiles();
    if (jars == null) return target;
    for (File jar : jars) {
      if (!jar.getName().endsWith(".jar")) continue;
      try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(jar.toPath()))) {
        ZipEntry entry;
        while ((entry = zip.getNextEntry()) != null) {
          String name = entry.getName();
          if (entry.isDirectory() || name.startsWith("META-INF") || name.contains("/")) continue;
          File out = new File(target, name);
          if (out.isFile() && out.length() > 0) continue; // already unpacked (and possibly in use)
          try (FileOutputStream stream = new FileOutputStream(out)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = zip.read(buffer)) > 0) stream.write(buffer, 0, n);
          }
        }
      }
    }
    return target;
  }

  // ---- Minecraft assets (sounds, language files) ----

  private void ensureAssets(File assets) throws Exception {
    File index = new File(assets, "indexes/" + assetIndex() + ".json");
    if (!index.isFile()) {
      progress.update("Downloading asset index", 0.03);
      download(assetIndexUrl(), index);
    }
    String json = new String(Files.readAllBytes(index.toPath()), StandardCharsets.UTF_8);
    List<String> hashes = new ArrayList<>();
    Matcher m = ASSET_ENTRY.matcher(json);
    while (m.find()) hashes.add(m.group(2));
    List<String> missing = new ArrayList<>();
    for (String hash : hashes) if (!new File(assets, "objects/" + hash.substring(0, 2) + "/" + hash).isFile()) missing.add(hash);
    if (missing.isEmpty()) return;
    log.accept("Downloading " + missing.size() + " missing assets");
    ExecutorService pool = Executors.newFixedThreadPool(24);
    AtomicInteger done = new AtomicInteger();
    final int total = missing.size();
    List<Exception> failures = Collections.synchronizedList(new ArrayList<Exception>());
    for (final String hash : missing) {
      pool.submit(() -> {
        try {
          String prefix = hash.substring(0, 2);
          download("https://resources.download.minecraft.net/" + prefix + "/" + hash, new File(assets, "objects/" + prefix + "/" + hash));
        } catch (Exception e) {
          failures.add(e);
        }
        int n = done.incrementAndGet();
        if (n % 20 == 0 || n == total) progress.update("Downloading assets " + n + "/" + total, 0.05 + 0.8 * n / total);
      });
    }
    pool.shutdown();
    pool.awaitTermination(30, TimeUnit.MINUTES);
    if (!failures.isEmpty()) throw new IOException("Could not download " + failures.size() + " assets: " + failures.get(0).getMessage());
  }

  // ---- leftovers of releases 1.4.0 and 1.4.1, which shipped encrypted mods (*.jar.enc) ----

  /** The *.jar.enc files directly inside dir, sorted by name (none when dir is missing). */
  private static List<File> encryptedJars(File dir) {
    File[] found = dir.listFiles((d, name) -> name.toLowerCase(java.util.Locale.ROOT).endsWith(ENCRYPTED));
    if (found == null) return Collections.emptyList();
    List<File> out = new ArrayList<>();
    Collections.addAll(out, found);
    out.sort((a, b) -> a.getName().compareTo(b.getName()));
    return out;
  }

  // ---- a random per-install id (never a Minecraft account), handed to the game for its crash reports ----

  /** Generated once and kept next to the other luka files; the same id every launch, this install only. */
  private String installId() {
    return installId(root);
  }

  /** The install id of the luka folder root (made on first use). */
  static String installId(File root) {
    File file = new File(root, "install-id.txt");
    try {
      if (file.isFile()) {
        String existing = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim().toLowerCase();
        if (existing.matches("[0-9a-f-]{36}")) return existing;
      }
      String id = UUID.randomUUID().toString();
      Files.write(file.toPath(), id.getBytes(StandardCharsets.UTF_8));
      return id;
    } catch (IOException cannotPersist) {
      return UUID.randomUUID().toString(); // a fresh id this one launch beats failing to start over a write error
    }
  }

  private static void download(String address, File target) throws IOException {
    IOException last = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      try {
        target.getParentFile().mkdirs();
        File part = new File(target.getPath() + ".part");
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("User-Agent", "luka-launcher/1.0");
        if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode() + " from " + address);
        try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
          byte[] buffer = new byte[16384];
          int n;
          while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        }
        if (part.length() == 0) throw new IOException("Empty download from " + address);
        Files.move(part.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return;
      } catch (IOException e) {
        last = e;
        try { Thread.sleep(700L * (attempt + 1)); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IOException("Interrupted", interrupted); }
      }
    }
    throw last;
  }
}
