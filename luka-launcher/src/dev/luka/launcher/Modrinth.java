package dev.luka.launcher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Modrinth browsing and installation, the way Prism Launcher does it: the mods that fit the chosen Minecraft version, a
 * search, what is already installed, and one INSTALL that writes the newest matching jar (plus the dependencies the mod
 * requires) into this version's mods folder. Nothing is downloaded before the player presses INSTALL.
 *
 * Only jars this class installed are listed as installed (modrinth-mods.json next to the game files), and luka's own mods
 * are never touched: the installer's mod sync leaves player-added jars alone and this class leaves luka's names alone.
 */
final class Modrinth {
  /** Modrinth asks every app to say who it is. */
  static final String USER_AGENT = "luka-launcher/" + LauncherFrame.VERSION + " (client.luka.wtf)";
  private static final String API = "https://api.modrinth.com/v2";
  /** The loaders a Fabric/Ornithe Minecraft client loads; a mod must list one of them. */
  private static final String LOADERS = "[\"fabric\",\"ornithe\",\"legacy-fabric\"]";
  /** Where the launcher remembers what it installed, next to the version's files. */
  private static final String INDEX = "modrinth-mods.json";

  private Modrinth() {}

  /** Where an install says what it is doing (the download thread calls it). */
  interface Progress {
    void update(String text);
  }

  /** One Modrinth search result. */
  static final class Mod {
    final String id, slug, title, author, description;
    final long downloads;

    Mod(String id, String slug, String title, String author, String description, long downloads) {
      this.id = id;
      this.slug = slug;
      this.title = title;
      this.author = author;
      this.description = description;
      this.downloads = downloads;
    }
  }

  /** A mod this launcher installed from Modrinth and whose jar is still in the mods folder. */
  static final class Installed {
    final String projectId, slug, title, versionNumber, fileName;

    Installed(String projectId, String slug, String title, String versionNumber, String fileName) {
      this.projectId = projectId;
      this.slug = slug;
      this.title = title;
      this.versionNumber = versionNumber;
      this.fileName = fileName;
    }
  }

  /** The mods Modrinth offers for a Minecraft version, best match first. An empty query lists the most downloaded ones. */
  static List<Mod> search(String query, String gameVersion) throws IOException {
    String facets = "[[\"project_type:mod\"],[\"versions:" + gameVersion + "\"],"
        + "[\"categories:fabric\",\"categories:ornithe\",\"categories:legacy-fabric\"]]";
    String json = Http.get(API + "/search?limit=24&index=relevance&query=" + enc(query) + "&facets=" + enc(facets), null);
    List<Mod> mods = new ArrayList<Mod>();
    for (Object value : list(map(Installer.Json.parse(json)).get("hits"))) {
      Map<String,Object> hit = map(value);
      mods.add(new Mod(text(hit.get("project_id")), text(hit.get("slug")), text(hit.get("title")),
          text(hit.get("author")), text(hit.get("description")), (long) number(hit.get("downloads"))));
    }
    return mods;
  }

  /** What this launcher installed for a version and can still see in its mods folder. */
  static List<Installed> installed(File home) {
    List<Installed> mods = new ArrayList<Installed>();
    File file = new File(home, INDEX);
    if (!file.isFile()) return mods;
    File folder = modsDir(home);
    try {
      for (Object value : list(Installer.Json.parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)))) {
        Map<String,Object> row = map(value);
        Installed mod = new Installed(text(row.get("projectId")), text(row.get("slug")), text(row.get("title")),
            text(row.get("versionNumber")), safeName(text(row.get("fileName"))));
        if (!mod.fileName.isEmpty() && new File(folder, mod.fileName).isFile()) mods.add(mod);
      }
    } catch (Exception broken) {
      // a half-written or hand-edited list starts over; the jars themselves stay
    }
    return mods;
  }

  /**
   * Installs the newest version of a project that fits gameVersion, then the versions of the dependencies it marks as
   * required (one chain, so a mod and what it needs are installed together, as Prism does).
   */
  static void install(File home, Mod mod, String gameVersion, Progress progress) throws Exception {
    File mods = modsDir(home);
    if (!mods.isDirectory() && !mods.mkdirs()) throw new IOException("Could not create " + mods);
    List<Map<String,Object>> chosen = new ArrayList<Map<String,Object>>();
    collect(mod.id, gameVersion, chosen, new HashSet<String>(), 0);
    List<Installed> index = installed(home);
    int number = 0;
    for (Map<String,Object> version : chosen) {
      number++;
      progress.update(chosen.size() == 1 ? "Downloading " + mod.title : "Downloading mod " + number + " of " + chosen.size());
      File jar = download(version, mods, number, chosen.size(), progress);
      String projectId = text(version.get("project_id"));
      String title = projectId.equals(mod.id) ? mod.title : text(version.get("name"));
      String slug = projectId.equals(mod.id) ? mod.slug : projectId;
      // an earlier install of the same mod must not stay beside the new jar, or the game loads both
      for (Iterator<Installed> it = index.iterator(); it.hasNext(); ) {
        Installed old = it.next();
        if (!old.projectId.equals(projectId)) continue;
        it.remove();
        if (!old.fileName.equals(jar.getName())) Files.deleteIfExists(new File(mods, old.fileName).toPath());
      }
      index.add(new Installed(projectId, slug, title, text(version.get("version_number")), jar.getName()));
    }
    save(home, index);
  }

  /** Removes one mod's jar. Its dependencies stay, since a second mod may need them too. */
  static void remove(File home, Installed mod) throws IOException {
    File jar = new File(modsDir(home), mod.fileName);
    if (jar.isFile() && !jar.delete()) throw new IOException("Could not delete " + jar.getName());
    List<Installed> index = installed(home);
    for (Iterator<Installed> it = index.iterator(); it.hasNext(); ) {
      if (it.next().fileName.equals(mod.fileName)) it.remove();
    }
    save(home, index);
  }

  /** The newest version of projectId for gameVersion, with the required dependencies after it. */
  private static void collect(String projectId, String gameVersion, List<Map<String,Object>> out, Set<String> seen, int depth)
      throws IOException {
    if (depth > 4 || projectId.isEmpty() || !seen.add(projectId)) return;
    Map<String,Object> version = bestVersion(projectId, gameVersion);
    out.add(version);
    for (Object value : list(version.get("dependencies"))) {
      Map<String,Object> dependency = map(value);
      if (!"required".equals(text(dependency.get("dependency_type")))) continue;
      String id = text(dependency.get("project_id"));
      if (id.isEmpty()) continue;
      try {
        collect(id, gameVersion, out, seen, depth + 1);
      } catch (IOException missing) {
        // a required dependency that has no release for this version cannot be installed either
      }
    }
  }

  private static Map<String,Object> bestVersion(String projectId, String gameVersion) throws IOException {
    String url = API + "/project/" + enc(projectId) + "/version?game_versions=" + enc("[\"" + gameVersion + "\"]")
        + "&loaders=" + enc(LOADERS);
    List<Object> versions = list(Installer.Json.parse(Http.get(url, null)));
    if (versions.isEmpty()) throw new IOException("There is no version of this mod for Minecraft " + gameVersion);
    return map(versions.get(0));
  }

  /** Downloads a version's main file into the mods folder, after checking its size and SHA-1. */
  private static File download(Map<String,Object> version, File mods, int number, int total, Progress progress) throws Exception {
    Map<String,Object> file = mainFile(version);
    String url = text(file.get("url")), name = safeName(text(file.get("filename")));
    if (url.isEmpty() || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
      throw new IOException("Modrinth returned a version without a jar");
    }
    String sha1 = text(map(file.get("hashes")).get("sha1"));
    long size = (long) number(file.get("size"));
    File target = new File(mods, name);
    if (target.isFile() && (size <= 0 || target.length() == size)
        && (sha1.isEmpty() || sha1.equalsIgnoreCase(sha1(target)))) return target;
    progress.update("Downloading " + name + " (" + number + "/" + total + ")");
    File part = new File(mods, name + ".part");
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(60000);
    c.setRequestProperty("User-Agent", USER_AGENT);
    int code = c.getResponseCode();
    if (code != 200) {
      c.disconnect();
      throw new IOException("HTTP " + code + " while downloading " + name);
    }
    MessageDigest digest = MessageDigest.getInstance("SHA-1");
    try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
      byte[] buffer = new byte[32768];
      for (int n; (n = in.read(buffer)) > 0; ) {
        out.write(buffer, 0, n);
        digest.update(buffer, 0, n);
      }
    } finally {
      c.disconnect();
    }
    if (size > 0 && part.length() != size) {
      Files.deleteIfExists(part.toPath());
      throw new IOException("The download of " + name + " was incomplete; try again");
    }
    if (!sha1.isEmpty() && !sha1.equalsIgnoreCase(hex(digest.digest()))) {
      Files.deleteIfExists(part.toPath());
      throw new IOException("The download of " + name + " did not match its checksum; try again");
    }
    Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    return target;
  }

  private static Map<String,Object> mainFile(Map<String,Object> version) {
    List<Object> files = list(version.get("files"));
    for (Object value : files) {
      Map<String,Object> file = map(value);
      if (Boolean.TRUE.equals(file.get("primary"))) return file;
    }
    return files.isEmpty() ? map(null) : map(files.get(0));
  }

  /** The mods folder of a version: the same one the game and the installer's mod sync use. */
  static File modsDir(File home) {
    return new File(Installer.gameDir(home), "mods");
  }

  private static void save(File home, List<Installed> mods) throws IOException {
    StringBuilder json = new StringBuilder("[");
    for (int i = 0; i < mods.size(); i++) {
      Installed mod = mods.get(i);
      if (i > 0) json.append(',');
      json.append("{\"projectId\":\"").append(quote(mod.projectId))
          .append("\",\"slug\":\"").append(quote(mod.slug))
          .append("\",\"title\":\"").append(quote(mod.title))
          .append("\",\"versionNumber\":\"").append(quote(mod.versionNumber))
          .append("\",\"fileName\":\"").append(quote(mod.fileName)).append("\"}");
    }
    json.append(']');
    File file = new File(home, INDEX), part = new File(home, INDEX + ".part");
    Files.write(part.toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
    Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
  }

  /** A file name from Modrinth, reduced to one plain name inside the mods folder. */
  private static String safeName(String name) {
    String plain = name.replace('\\', '/');
    int slash = plain.lastIndexOf('/');
    if (slash >= 0) plain = plain.substring(slash + 1);
    plain = plain.replaceAll("[^A-Za-z0-9._+() -]", "_").trim();
    return plain.equals(".") || plain.equals("..") ? "" : plain;
  }

  private static String quote(String text) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"' || c == '\\') out.append('\\').append(c);
      else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
      else out.append(c);
    }
    return out.toString();
  }

  private static String enc(String text) {
    try {
      return URLEncoder.encode(text, "UTF-8").replace("+", "%20");
    } catch (java.io.UnsupportedEncodingException e) {
      return text;
    }
  }

  private static String sha1(File file) throws Exception {
    MessageDigest digest = MessageDigest.getInstance("SHA-1");
    try (InputStream in = new java.io.FileInputStream(file)) {
      byte[] buffer = new byte[32768];
      for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
    }
    return hex(digest.digest());
  }

  private static String hex(byte[] bytes) {
    StringBuilder text = new StringBuilder();
    for (byte b : bytes) text.append(String.format("%02x", b & 255));
    return text.toString();
  }

  @SuppressWarnings("unchecked")
  private static Map<String,Object> map(Object value) {
    return value instanceof Map ? (Map<String,Object>) value : java.util.Collections.<String,Object>emptyMap();
  }

  @SuppressWarnings("unchecked")
  private static List<Object> list(Object value) {
    return value instanceof List ? (List<Object>) value : java.util.Collections.<Object>emptyList();
  }

  private static String text(Object value) {
    return value instanceof String ? (String) value : "";
  }

  private static double number(Object value) {
    return value instanceof Number ? ((Number) value).doubleValue() : 0;
  }
}
