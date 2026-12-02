package dev.luka.launcher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * "Send logs": the logs luka's team needs to look into a problem, zipped and sent to api.luka.wtf (/v1/report/logs),
 * which hands them to luka's team on Discord. Only when the player presses the button; nothing is sent otherwise.
 *
 * <p>What goes in: report.json (luka and Minecraft version, renderer, operating system, Java, processor and graphics
 * card names, memory, the mod file names, the player's note), the game log of this and the two sessions before (lines
 * of game chat taken out), crash reports and Java crash files of the last week, the newest FPS profiler results,
 * the in-game replay mod's render logs, the launcher log, and the game's video options. No account data, passwords
 * or tokens (the launcher keeps those in other files, which are never read here).
 */
final class LogReport {
  /** What the player can choose to send (all ticked to start with). report.json always goes, smaller without SYSTEM. */
  enum Part {
    GAME_LOG("Game log (last 3 sessions, without chat)"),
    CRASHES("Crash reports (last week)"),
    PROFILER("FPS Profiler results"),
    RENDERS("Replay render logs"),
    LAUNCHER_LOG("Launcher log"),
    SETTINGS("Video and replay settings"),
    SYSTEM("System and mod list (OS, Java, CPU and GPU names, memory, mod files)"),
    DEBUG("Debug session (GPU, CPU and FPS over time)");

    final String label;

    Part(String label) {
      this.label = label;
    }
  }

  /** The API refuses more; the zip is kept a little under it. */
  static final int MAX_ZIP = 7 * 1024 * 1024;
  private static final int MAX_TEXT = 2 * 1024 * 1024;
  private static final long WEEK_MS = 7L * 24 * 3600 * 1000;

  private final File root;
  private final Settings settings;
  private final String launcherVersion;
  private final String hardware;
  private final List<String> included = new ArrayList<>();

  LogReport(File root, Settings settings, String launcherVersion, String hardware) {
    this.root = root;
    this.settings = settings;
    this.launcherVersion = launcherVersion;
    this.hardware = hardware == null ? "" : hardware;
  }

  /**
   * The console of the last game that ended with an error (GameRunner.outputTail: its last 400 lines), or null.
   * 2026-12-02 (reports HK2FRDWK / WX7PAY4F): the Vulkan renderer's "Render thread failed: ..." only went there.
   */
  static volatile String lastConsole;

  /** The file names that went into the last zip (shown to the player). */
  List<String> included() {
    return included;
  }

  /** Builds the zip with every part. */
  byte[] build(String note) throws IOException {
    return build(note, java.util.EnumSet.allOf(Part.class));
  }

  /** Builds the zip. note: what the player wrote about the problem (may be empty); parts: what they chose to send. */
  byte[] build(String note, java.util.Set<Part> parts) throws IOException {
    included.clear();
    GameVersion version = settings.version();
    File home = version.home(root);
    File game = new File(home, "game");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      if (parts.contains(Part.GAME_LOG)) {
        // this session and the two before (older sessions are gzipped by the game)
        addText(zip, "game/latest.log", new File(game, "logs/latest.log"), true);
        for (File f : newest(new File(game, "logs"), n -> n.endsWith(".log.gz"), 2, 0)) addFile(zip, "game/" + f.getName(), f);
        String console = lastConsole;
        if (console != null && !console.isEmpty()) {
          putText(zip, "game/console.txt", withoutChat(console));
          included.add("game/console.txt");
        }
      }
      if (parts.contains(Part.CRASHES)) {
        for (File f : newest(new File(game, "crash-reports"), n -> n.endsWith(".txt"), 3, WEEK_MS)) addText(zip, "crash-reports/" + f.getName(), f, false);
        for (File f : newest(game, n -> n.startsWith("hs_err_pid") && n.endsWith(".log"), 2, WEEK_MS)) addText(zip, "java-crashes/" + f.getName(), f, false);
      }
      if (parts.contains(Part.PROFILER)) {
        // luka menu > Settings > Performance > FPS Profiler
        for (File f : newest(new File(game, "config"), n -> n.startsWith("luka-profile-") && n.endsWith(".txt"), 3, 0)) addText(zip, "fps-profiler/" + f.getName(), f, false);
      }
      if (parts.contains(Part.RENDERS)) {
        for (File f : newest(new File(game, "subframe/logs"), n -> n.endsWith(".log"), 5, 0)) addText(zip, "replay-renders/" + f.getName(), f, false);
      }
      if (parts.contains(Part.SETTINGS)) {
        addText(zip, "settings/options.txt", new File(game, "options.txt"), false);
        addText(zip, "settings/subframe.properties", new File(game, "config/subframe.properties"), false);
      }
      if (parts.contains(Part.LAUNCHER_LOG)) addText(zip, "launcher/launcher.log", new File(root, "launcher.log"), false);
      if (parts.contains(Part.DEBUG)) {
        // SEND LOGS > "Record a debug session first": the launcher's side (DebugSession) and the game's (cbui DebugRecorder)
        File session = newestDebugSession(new File(root, "debug"));
        if (session != null) {
          addText(zip, "debug/system.csv", new File(session, "system.csv"), false);
          addText(zip, "debug/system-info.txt", new File(session, "system-info.txt"), false);
        }
        for (File f : newest(new File(game, "logs"), n -> n.startsWith("luka-debug-") && n.endsWith(".csv"), 1, WEEK_MS)) addText(zip, "debug/" + f.getName(), f, false);
      }
      putText(zip, "report.json", reportJson(note, game, home, parts));
    }
    byte[] out = bytes.toByteArray();
    if (out.length > MAX_ZIP) throw new IOException("the logs are too large to send (" + (out.length >> 20) + " MB)");
    return out;
  }

  /** Sends the zip; returns the report id the service answers with (to tell luka's team which one is yours). */
  static String send(String apiBase, String installId, String lukaVersion, byte[] zip) throws IOException {
    return send(apiBase, installId, lukaVersion, zip, false, null);
  }

  /**
   * As above; crash marks a report sent from the "your game crashed" prompt, and discord (from the Discord app, when it
   * runs) names the player's Discord account so luka's team sees who to answer.
   */
  static String send(String apiBase, String installId, String lukaVersion, byte[] zip, boolean crash, DiscordIpc.User discord)
      throws IOException {
    String query = "installId=" + URLEncoder.encode(installId, "UTF-8") + "&version=" + URLEncoder.encode(lukaVersion, "UTF-8")
        + "&source=launcher" + (crash ? "&kind=crash" : "");
    if (discord != null && discord.id != null) {
      query += "&discordId=" + URLEncoder.encode(discord.id, "UTF-8");
      String name = discord.username == null ? "" : discord.username;
      if (!name.isEmpty()) query += "&discordName=" + URLEncoder.encode(name, "UTF-8");
    }
    HttpURLConnection c = (HttpURLConnection) new URL(apiBase + "/v1/report/logs?" + query).openConnection();
    c.setRequestMethod("POST");
    c.setConnectTimeout(15_000);
    c.setReadTimeout(60_000);
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", "application/zip");
    c.setFixedLengthStreamingMode(zip.length);
    try (OutputStream o = c.getOutputStream()) {
      o.write(zip);
    }
    int code = c.getResponseCode();
    String body = read(code < 400 ? c.getInputStream() : c.getErrorStream());
    if (code != 200) {
      String error = field(body, "error");
      throw new IOException(error.isEmpty() ? "the service answered " + code : error);
    }
    String id = field(body, "report");
    if (id.isEmpty()) throw new IOException("the service gave no report id");
    return id;
  }

  // ---- building ----

  private String reportJson(String note, File game, File home, java.util.Set<Part> parts) {
    boolean system = parts.contains(Part.SYSTEM);
    StringBuilder j = new StringBuilder("{\n");
    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
    iso.setTimeZone(TimeZone.getTimeZone("UTC"));
    kv(j, "created", iso.format(new Date()));
    kv(j, "source", "launcher");
    kv(j, "launcher", launcherVersion);
    kv(j, "minecraft", settings.version().id);
    kv(j, "renderer", settings.renderer());
    kv(j, "luka", lukaVersion(root));
    if (system) {
      kv(j, "os", System.getProperty("os.name", "") + " " + System.getProperty("os.version", "") + " " + System.getProperty("os.arch", ""));
      kv(j, "launcherJava", System.getProperty("java.version", ""));
      kv(j, "hardware", hardware);
      kv(j, "memoryMb", Long.toString(totalMemoryMb()));
      kv(j, "gameRamMb", Integer.toString(settings.ramMb()));
    }
    kv(j, "note", note == null ? "" : note.trim());
    j.append("  \"parts\": [");
    int k = 0;
    for (Part p : parts) j.append(k++ == 0 ? "" : ", ").append(quote(p.name().toLowerCase(Locale.ROOT)));
    j.append("],\n  \"mods\": [");
    List<String> mods = new ArrayList<>();
    if (system) {
      mods.addAll(names(new File(game, "mods")));
      mods.addAll(names(new File(home, "renderers/" + settings.renderer())));
    }
    for (int i = 0; i < mods.size(); i++) j.append(i == 0 ? "" : ", ").append(quote(mods.get(i)));
    j.append("],\n  \"files\": [");
    for (int i = 0; i < included.size(); i++) j.append(i == 0 ? "" : ", ").append(quote(included.get(i)));
    j.append("]\n}\n");
    return j.toString();
  }

  /**
   * The newest luka version in the installed update list, or "" when unknown. The list is saved as
   * {"manifest": "<JSON string>", "signature": ...}; the newest release is the first "changelog" entry's "version".
   * Older lists had "## 1.6.5" headings, still accepted. (Until 2026-11-29 only those were looked for: always "".)
   */
  static String lukaVersion(File root) {
    try {
      String m = new String(Files.readAllBytes(new File(root, "manifest.json").toPath()), StandardCharsets.UTF_8);
      try {
        Object outer = Installer.Json.parse(m);
        Object inner = outer instanceof Map ? ((Map<?, ?>) outer).get("manifest") : null;
        Object list = inner instanceof String ? Installer.Json.parse((String) inner) : (inner != null ? inner : outer);
        Object changelog = list instanceof Map ? ((Map<?, ?>) list).get("changelog") : null;
        if (changelog instanceof List && !((List<?>) changelog).isEmpty() && ((List<?>) changelog).get(0) instanceof Map) {
          Object v = ((Map<?, ?>) ((List<?>) changelog).get(0)).get("version");
          if (v instanceof String && ((String) v).matches("[0-9][0-9.]*")) return (String) v;
        }
      } catch (IOException | RuntimeException notTheJsonList) {
        // fall through to the old text form
      }
      java.util.regex.Matcher v = java.util.regex.Pattern.compile("## ([0-9][0-9.]*)").matcher(m);
      return v.find() ? v.group(1) : "";
    } catch (IOException | RuntimeException e) {
      return "";
    }
  }

  private static List<String> names(File dir) {
    List<String> out = new ArrayList<>();
    String[] list = dir.list();
    if (list != null) {
      Arrays.sort(list);
      for (String n : list) if (n.endsWith(".jar")) out.add(n);
    }
    return out;
  }

  private static long totalMemoryMb() {
    try {
      Object os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
      java.lang.reflect.Method m = os.getClass().getMethod("getTotalPhysicalMemorySize");
      m.setAccessible(true);
      return ((Number) m.invoke(os)).longValue() >> 20;
    } catch (Throwable t) {
      return 0;
    }
  }

  /** The newest debug/session-<time> folder of the last week, or null. */
  private static File newestDebugSession(File dir) {
    File[] sessions = dir.listFiles(f -> f.isDirectory() && f.getName().startsWith("session-"));
    if (sessions == null || sessions.length == 0) return null;
    Arrays.sort(sessions, Comparator.comparing(File::getName).reversed());
    return System.currentTimeMillis() - sessions[0].lastModified() > WEEK_MS ? null : sessions[0];
  }

  private interface NameTest {
    boolean test(String name);
  }

  /** The newest files in dir whose name passes, at most count, none older than maxAgeMs (0: any age). */
  private static List<File> newest(File dir, NameTest test, int count, long maxAgeMs) {
    File[] files = dir.listFiles(f -> f.isFile() && test.test(f.getName()));
    List<File> out = new ArrayList<>();
    if (files == null) return out;
    Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
    long now = System.currentTimeMillis();
    for (File f : files) {
      if (out.size() >= count) break;
      if (maxAgeMs > 0 && now - f.lastModified() > maxAgeMs) continue;
      out.add(f);
    }
    return out;
  }

  /** A text file, its last MAX_TEXT bytes; withoutChat: lines of game chat taken out. */
  private void addText(ZipOutputStream zip, String name, File f, boolean withoutChat) throws IOException {
    if (!f.isFile()) return;
    String text = new String(tail(f, MAX_TEXT), StandardCharsets.UTF_8);
    if (withoutChat) text = withoutChat(text);
    putText(zip, name, text);
    included.add(name);
  }

  /** A gzipped older game log: unpacked, game chat and sign-in secrets taken out, packed again. */
  private void addFile(ZipOutputStream zip, String name, File f) throws IOException {
    if (!f.isFile() || f.length() > MAX_TEXT) return;
    byte[] data = LogScrub.gzipText(Files.readAllBytes(f.toPath()), text -> personal(LogScrub.clean(withoutChat(text))));
    zip.putNextEntry(new ZipEntry(name));
    zip.write(data);
    zip.closeEntry();
    included.add(name);
  }

  private static void putText(ZipOutputStream zip, String name, String text) throws IOException {
    text = personal(LogScrub.clean(text));
    zip.putNextEntry(new ZipEntry(name));
    zip.write(text.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  // ---- personal details (2026-11-30, crash reports): on top of LogScrub's sign-in secrets ----

  private static final String HOME_TAG = "<home>", USER_TAG = "<user>";
  private static final java.util.regex.Pattern USER_DIR = java.util.regex.Pattern.compile(
      "(?i)([A-Z]:(?:\\\\|/)+(?:Users|Documents and Settings)(?:\\\\|/)+|/home/|/Users/)(?!<)([^\\\\/:*?\"<>|\\r\\n]+)");
  private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile(
      "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  private static final java.util.regex.Pattern IPV4 = java.util.regex.Pattern.compile(
      "(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?![\\d.])");
  private static final java.util.regex.Pattern IPV6 = java.util.regex.Pattern.compile(
      "(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?![0-9a-f:])");

  /**
   * Takes personal details out of a text that is about to be sent: the Windows/macOS/Linux user name in folder paths
   * (and the account's user name and computer name anywhere), e-mail addresses and IP addresses (loopback kept). The
   * Minecraft name stays: luka's team needs it to help, and it is public anyway.
   */
  static String personal(String text) {
    if (text == null || text.isEmpty()) return text;
    String s = text;
    String home = System.getProperty("user.home", "");
    if (home.length() > 3) {
      s = s.replace(home, HOME_TAG).replace(home.replace('\\', '/'), HOME_TAG).replace(home.replace("\\", "\\\\"), HOME_TAG);
    }
    s = USER_DIR.matcher(s).replaceAll("$1" + java.util.regex.Matcher.quoteReplacement(USER_TAG));
    for (String name : new String[] {System.getProperty("user.name", ""), System.getenv("USERNAME"), System.getenv("COMPUTERNAME")}) {
      if (name != null && name.length() >= 3) s = s.replaceAll("(?i)(?<![A-Za-z0-9])" + java.util.regex.Pattern.quote(name) + "(?![A-Za-z0-9])", USER_TAG);
    }
    s = EMAIL.matcher(s).replaceAll("<email>");
    java.util.regex.Matcher m = IPV4.matcher(s);
    StringBuffer out = new StringBuffer();
    while (m.find()) {
      String ip = m.group();
      boolean keep = ip.startsWith("127.") || ip.equals("0.0.0.0");
      m.appendReplacement(out, keep ? ip : "<ip>");
    }
    m.appendTail(out);
    return IPV6.matcher(out.toString()).replaceAll("<ip>");
  }

  /** Game chat (what players wrote) stays private: those log lines become a marker. */
  static String withoutChat(String log) {
    StringBuilder out = new StringBuilder(log.length());
    int removed = 0;
    for (String line : log.split("\r?\n", -1)) {
      if (line.contains("[CHAT]")) {
        removed++;
        continue;
      }
      out.append(line).append('\n');
    }
    if (removed > 0) out.append("[luka: ").append(removed).append(" lines of game chat left out]\n");
    return out.toString();
  }

  private static byte[] tail(File f, int max) throws IOException {
    try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
      long len = r.length();
      int n = (int) Math.min(len, max);
      byte[] b = new byte[n];
      r.seek(len - n);
      r.readFully(b);
      return b;
    }
  }

  private static void kv(StringBuilder j, String key, String value) {
    j.append("  ").append(quote(key)).append(": ").append(quote(value)).append(",\n");
  }

  static String quote(String s) {
    StringBuilder q = new StringBuilder("\"");
    for (char ch : s.toCharArray()) {
      if (ch == '"' || ch == '\\') q.append('\\').append(ch);
      else if (ch < 0x20) q.append(String.format("\\u%04x", (int) ch));
      else q.append(ch);
    }
    return q.append('"').toString();
  }

  private static String read(InputStream in) throws IOException {
    if (in == null) return "";
    try (InputStream i = in) {
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      for (int n; (n = i.read(buf)) > 0; ) b.write(buf, 0, n);
      return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  /** A string field of a small flat JSON answer ({"ok":true,"report":"ABC"}). */
  static String field(String json, String name) {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
    return m.find() ? m.group(1) : "";
  }
}
