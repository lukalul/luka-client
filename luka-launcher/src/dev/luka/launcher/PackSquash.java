package dev.luka.launcher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * "Optimize resource packs" (YOUR GAME panel): writes a smaller copy of one resource pack with PackSquash
 * (https://github.com/ComunidadAylas/PackSquash, by ComunidadAylas, AGPL-3.0-or-later). luka does not contain any
 * PackSquash code: the first use downloads the pinned Windows build from PackSquash's GitHub release, checks its
 * SHA-256 and size, keeps only packsquash.exe in the launcher folder, and runs it as a separate program. A smaller
 * pack loads faster and takes less memory to unpack; it does not raise FPS. Nothing here runs unless the player asks.
 *
 * The pack itself is never changed: a zip is unpacked (a folder is copied) into a temporary folder, PackSquash reads
 * that copy, and its zip is moved next to the original as "&lt;name&gt; (optimized).zip". The options file keeps
 * PackSquash's defaults except where they could change how the pack looks or sounds (see {@link #options}).
 * Windows only for now (the launcher pins one build); other systems are told it is not available.
 */
final class PackSquash {
  /** The pinned release: the newest stable PackSquash when this was written (v0.4.1, published 2026-01-01). */
  static final String VERSION = "0.4.1";
  /** The launcher button is held back until the owner wants it (2026-12-01); the code stays ready and tested. */
  static final boolean SHOWN = false;
  static final String ASSET = "packsquash.exe-x86_64-pc-windows-gnu.zip";
  static final String URL_ZIP = "https://github.com/ComunidadAylas/PackSquash/releases/download/v0.4.1/" + ASSET;
  /** From the GitHub release API's "digest" field for the asset. */
  static final String SHA256 = "88acfe76003d188baf2421d18f0e818f19157504cbd058857d62c8d9c3a596e9";
  static final long SIZE = 3522857L;
  static final String SOURCE_URL = "https://github.com/ComunidadAylas/PackSquash";
  /** A big pack with thousands of textures takes minutes; anything past this is stuck. */
  static final long TIMEOUT_MINUTES = 30;
  static final String SUFFIX = " (optimized).zip";

  private PackSquash() {}

  /** The running PackSquash, stopped if the launcher closes first. */
  private static volatile Process current;

  static {
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      Process p = current;
      if (p != null) p.destroyForcibly();
    }, "packsquash-stop"));
  }

  /** Where the downloaded copy lives: &lt;luka folder&gt;/tools/packsquash-0.4.1/. */
  static File folder(File root) {
    return new File(root, "tools" + File.separator + "packsquash-" + VERSION);
  }

  static File exe(File root) {
    return new File(folder(root), "packsquash.exe");
  }

  /** Written after a checked install: the release zip's SHA-256, then the exe's own SHA-256. */
  private static File stamp(File root) {
    return new File(folder(root), "installed.txt");
  }

  /** True when packsquash.exe came from the pinned, checked download and has not changed since. */
  static boolean installed(File root) {
    try {
      File exe = exe(root), stamp = stamp(root);
      if (!exe.isFile() || !stamp.isFile()) return false;
      List<String> lines = Files.readAllLines(stamp.toPath(), StandardCharsets.UTF_8);
      return lines.size() >= 2 && SHA256.equals(lines.get(0).trim()) && lines.get(1).trim().equals(sha256(exe));
    } catch (IOException e) {
      return false;
    }
  }

  /** The packs in a resourcepacks folder that can be optimized: zips and folders, not earlier optimized copies. */
  static List<File> packs(File dir) {
    List<File> out = new ArrayList<>();
    File[] all = dir.listFiles();
    if (all == null) return out;
    java.util.Arrays.sort(all, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
    for (File f : all) {
      String name = f.getName();
      if (name.startsWith(".") || name.endsWith(SUFFIX)) continue;
      if (f.isDirectory() || (f.isFile() && name.toLowerCase(Locale.ROOT).endsWith(".zip"))) out.add(f);
    }
    return out;
  }

  /** "Faithful.zip" and the folder "Faithful" both become "Faithful (optimized).zip" beside them. */
  static File target(File pack) {
    String name = pack.getName();
    if (pack.isFile() && name.toLowerCase(Locale.ROOT).endsWith(".zip")) name = name.substring(0, name.length() - 4);
    return new File(pack.getParentFile(), name + SUFFIX);
  }

  /** Bytes in a file, or in everything under a folder. */
  static long size(File f) {
    if (f.isFile()) return f.length();
    long total = 0;
    File[] kids = f.listFiles();
    if (kids != null) for (File k : kids) total += size(k);
    return total;
  }

  /** Downloads, checks and unpacks the pinned PackSquash; progress goes to {@code progress} (0 to 1). */
  static void install(File root, Installer.Progress progress) throws IOException {
    File dir = folder(root);
    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
    File zip = new File(dir, ASSET + ".part");
    try {
      MessageDigest sha = digest();
      HttpURLConnection c = (HttpURLConnection) new URL(URL_ZIP).openConnection();
      c.setConnectTimeout(20000);
      c.setReadTimeout(60000);
      c.setInstanceFollowRedirects(true); // GitHub answers with a redirect to its file host (https to https)
      c.setRequestProperty("User-Agent", "luka-launcher/1.0");
      if (c.getResponseCode() != 200) throw new IOException("the PackSquash download answered " + c.getResponseCode());
      long done = 0;
      try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(zip)) {
        byte[] b = new byte[1 << 16];
        int n;
        while ((n = in.read(b)) > 0) {
          done += n;
          if (done > SIZE) throw new IOException("the PackSquash download is larger than expected");
          out.write(b, 0, n);
          sha.update(b, 0, n);
          progress.update("Downloading PackSquash " + VERSION + "...", 0.3 * done / SIZE);
        }
      }
      if (done != SIZE) throw new IOException("the PackSquash download is incomplete (" + done + " of " + SIZE + " bytes)");
      if (!hex(sha.digest()).equals(SHA256)) throw new IOException("the PackSquash download did not match its checksum");
      File exe = exe(root), tmp = new File(dir, "packsquash.exe.part");
      boolean found = false;
      try (ZipFile z = new ZipFile(zip)) {
        Enumeration<? extends ZipEntry> entries = z.entries();
        while (entries.hasMoreElements()) {
          ZipEntry e = entries.nextElement();
          String name = e.getName().replace('\\', '/');
          if (e.isDirectory() || !name.substring(name.lastIndexOf('/') + 1).equalsIgnoreCase("packsquash.exe")) continue;
          try (InputStream in = z.getInputStream(e)) {
            Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
          }
          found = true;
          break;
        }
      }
      if (!found) throw new IOException("packsquash.exe was not in the download");
      Files.move(tmp.toPath(), exe.toPath(), StandardCopyOption.REPLACE_EXISTING);
      Files.write(stamp(root).toPath(), (SHA256 + "\n" + sha256(exe) + "\n").getBytes(StandardCharsets.UTF_8));
    } finally {
      zip.delete();
    }
  }

  /**
   * Writes target(pack) from pack with PackSquash and returns it. The pack is only read. Lines PackSquash prints go
   * to {@code log}; {@code progress} gets a status line and the share of the pack's files done so far.
   */
  static File optimize(File root, File pack, Installer.Progress progress, Consumer<String> log) throws IOException, InterruptedException {
    if (!installed(root)) {
      install(root, progress);
      if (!installed(root)) throw new IOException("PackSquash could not be checked after the download");
    }
    File target = target(pack);
    Path work = Files.createTempDirectory("luka-packsquash-");
    try {
      File copy = new File(work.toFile(), "pack");
      progress.update(pack.isFile() ? "Unpacking " + pack.getName() + "..." : "Copying " + pack.getName() + "...", 0.3);
      if (pack.isFile()) unzip(pack, copy);
      else copyFolder(pack.toPath(), copy.toPath());
      if (!new File(copy, "pack.mcmeta").isFile()) {
        throw new IOException("this is not a resource pack: pack.mcmeta is not at its top level");
      }
      final int total = Math.max(1, countFiles(copy));
      File out = new File(work.toFile(), "out.zip");
      File options = new File(work.toFile(), "options.toml");
      Files.write(options.toPath(), options(copy, out).getBytes(StandardCharsets.UTF_8));

      ProcessBuilder pb = new ProcessBuilder(exe(root).getAbsolutePath(), options.getAbsolutePath());
      pb.directory(work.toFile());
      pb.redirectErrorStream(true); // PackSquash logs to stderr
      // plain text: no colours or emoji in the lines read below
      pb.environment().put("NO_COLOR", "1");
      pb.environment().put("NO_EMOJI", "1");
      pb.environment().remove("PACKSQUASH_LOG");
      pb.environment().remove("RUST_LOG");
      progress.update("Optimizing " + pack.getName() + " with PackSquash...", 0.35);
      final Process p = pb.start();
      current = p;
      p.getOutputStream().close();
      final LinkedList<String> errors = new LinkedList<>(), tail = new LinkedList<>();
      final int[] files = {0};
      Thread reader = new Thread(() -> {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
          for (String line; (line = in.readLine()) != null; ) {
            line = line.replaceAll("\u001B\\[[0-9;]*m", "");
            log.accept("[PackSquash] " + line);
            synchronized (tail) {
              tail.add(line);
              if (tail.size() > 12) tail.removeFirst();
              // "! ..." are errors; "! path: why" names the file that failed
              if (line.startsWith("! ") && errors.size() < 4) errors.add(line.substring(2).trim());
            }
            // one line per pack file: "> path: what was done", "* path: skipped because..." or "! path: error"
            if (line.length() > 2 && ">*!".indexOf(line.charAt(0)) >= 0 && line.charAt(1) == ' ' && line.indexOf(": ") > 2) {
              files[0]++;
              progress.update("Optimizing " + pack.getName() + " (" + Math.min(files[0], total) + " of " + total + " files)...",
                  0.35 + 0.6 * Math.min(1.0, files[0] / (double) total));
            } else if (line.startsWith("- Finishing up ZIP")) {
              progress.update("Writing " + target.getName() + "...", 0.96);
            }
          }
        } catch (IOException ignored) {
          // the process was stopped
        }
      }, "packsquash-output");
      reader.setDaemon(true);
      reader.start();
      boolean ended = p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES);
      if (!ended) {
        p.destroyForcibly();
        p.waitFor(10, TimeUnit.SECONDS);
      }
      current = null;
      reader.join(5000);
      if (!ended) throw new IOException("PackSquash took longer than " + TIMEOUT_MINUTES + " minutes and was stopped");
      int code = p.exitValue();
      if (code != 0 || !out.isFile()) {
        String why;
        synchronized (tail) {
          why = !errors.isEmpty() ? String.join("\n", errors) : tail.isEmpty() ? "no output" : tail.getLast();
        }
        throw new IOException("PackSquash stopped with an error (exit code " + code + "):\n" + why);
      }
      Files.move(out.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
      progress.update("Done", 1);
      return target;
    } finally {
      deleteTree(work.toFile());
    }
  }

  /**
   * The options file. Kept to PackSquash's defaults (lossless ZIP and JSON work, no obfuscation) except:
   * - allow_mods OptiFine: otherwise PackSquash leaves out .properties files, which hold custom sky, connected
   *   textures and custom colours (luka reads all three);
   * - PNGs are only recompressed losslessly: the default "auto" colour quantization can reduce a texture to 256
   *   colours, and the alpha optimization rewrites the colour of fully transparent pixels, which mipmaps and
   *   blending can still show at texture edges;
   * - sounds that are already Ogg are not encoded again (the default re-encodes them at a lower quality);
   * - any file PackSquash does not know (fonts' glyph_sizes.bin, text files) is copied as it is instead of left out.
   *   PackSquash picks the first pattern whose options fit the file type, so the catch-all only reaches those.
   */
  static String options(File pack, File out) {
    return "# Written by the luka launcher for one PackSquash " + VERSION + " run. See " + SOURCE_URL + "\n"
        + "pack_directory = " + toml(pack.getAbsolutePath()) + "\n"
        + "output_file_path = " + toml(out.getAbsolutePath()) + "\n"
        + "allow_mods = ['OptiFine']\n"
        + "\n"
        + "['**/*?.png']\n"
        + "color_quantization_target = 'none'\n"
        + "skip_alpha_optimizations = true\n"
        + "\n"
        + "['**/*?.og[ga]']\n"
        + "transcode_ogg = false\n"
        + "\n"
        + "['**/*']\n"
        + "force_include = true\n";
  }

  /** A TOML basic string: Windows paths keep their backslashes, and a quote in a folder name cannot end it. */
  static String toml(String s) {
    StringBuilder b = new StringBuilder("\"");
    for (char c : s.toCharArray()) {
      if (c == '\\') b.append("\\\\");
      else if (c == '"') b.append("\\\"");
      else if (c < 0x20 || c == 0x7f) b.append(String.format("\\u%04X", (int) c));
      else b.append(c);
    }
    return b.append('"').toString();
  }

  /** Unpacks a pack zip; entries that would land outside {@code dest} are refused. Old zips may not use UTF-8 names. */
  private static void unzip(File zip, File dest) throws IOException {
    try {
      unzip(zip, dest, StandardCharsets.UTF_8);
    } catch (ZipException | IllegalArgumentException badNames) {
      deleteTree(dest);
      unzip(zip, dest, Charset.forName("IBM437"));
    }
  }

  private static void unzip(File zip, File dest, Charset names) throws IOException {
    Path base = dest.toPath().toAbsolutePath().normalize();
    Files.createDirectories(base);
    try (ZipFile z = new ZipFile(zip, names)) {
      Enumeration<? extends ZipEntry> entries = z.entries();
      while (entries.hasMoreElements()) {
        ZipEntry e = entries.nextElement();
        Path to = base.resolve(e.getName().replace('\\', '/')).normalize();
        if (!to.startsWith(base) || to.equals(base)) continue;
        if (e.isDirectory()) {
          Files.createDirectories(to);
          continue;
        }
        Files.createDirectories(to.getParent());
        try (InputStream in = z.getInputStream(e)) {
          Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
        }
      }
    }
  }

  private static void copyFolder(Path from, Path to) throws IOException {
    Files.createDirectories(to);
    try (java.util.stream.Stream<Path> all = Files.walk(from)) {
      for (Path p : (Iterable<Path>) all::iterator) {
        Path dest = to.resolve(from.relativize(p).toString());
        if (Files.isDirectory(p)) Files.createDirectories(dest);
        else Files.copy(p, dest, StandardCopyOption.REPLACE_EXISTING);
      }
    }
  }

  private static int countFiles(File dir) {
    int n = 0;
    File[] kids = dir.listFiles();
    if (kids != null) for (File k : kids) n += k.isDirectory() ? countFiles(k) : k.getName().startsWith(".") ? 0 : 1;
    return n;
  }

  private static void deleteTree(File f) {
    File[] kids = f.listFiles();
    if (kids != null && !Files.isSymbolicLink(f.toPath())) for (File k : kids) deleteTree(k);
    f.delete();
  }

  private static MessageDigest digest() throws IOException {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  private static String sha256(File f) throws IOException {
    MessageDigest sha = digest();
    try (InputStream in = new FileInputStream(f)) {
      byte[] b = new byte[1 << 16];
      int n;
      while ((n = in.read(b)) > 0) sha.update(b, 0, n);
    }
    return hex(sha.digest());
  }

  private static String hex(byte[] bytes) {
    StringBuilder s = new StringBuilder();
    for (byte x : bytes) s.append(String.format("%02x", x & 255));
    return s.toString();
  }
}
