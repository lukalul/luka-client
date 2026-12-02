package dev.luka.launcher;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Plain-words reasons for the problems players hit most (2026-12-02, report DRPV5CAK: an ATI Radeon HD 4500, which
 * has no Vulkan at all, was switched back to Normal with only a log line, and the player did not know why).
 * Reads what the game left behind (its output, latest.log, crash reports, Java crash files written since the start)
 * and matches known failures. Returns null when nothing known matched, so the caller keeps its generic text.
 */
final class Diagnosis {
  private Diagnosis() {}

  /** One known problem: a short line for the status bar and a longer explanation for the pop-up and the log. */
  static final class Problem {
    final String title;
    final String help;
    /** True when the problem is Vulkan itself, so the Normal renderer is the way out. */
    final boolean vulkan;

    Problem(String title, String help, boolean vulkan) {
      this.title = title;
      this.help = help;
      this.vulkan = vulkan;
    }
  }

  static Problem vulkanUnsupported() {
    String gpu = gpuName();
    return new Problem(
        (gpu.isEmpty() ? "Your graphics card" : gpu) + " does not support Vulkan",
        (gpu.isEmpty() ? "Your graphics card" : "Your graphics card (" + gpu + ")")
            + " or its driver does not support Vulkan, so luka uses the Normal renderer. Normal works on every PC and"
            + " plays the same. If your card is from 2016 or newer, updating its driver from NVIDIA, AMD or Intel may"
            + " add Vulkan; then pick VULKAN again.",
        true);
  }

  /** What went wrong in the game that just closed, or null. started: when PLAY started the game (ms). */
  static Problem explain(File gameDir, long started, String output) {
    StringBuilder text = new StringBuilder(output == null ? "" : output);
    text.append('\n').append(tail(new File(gameDir, "logs/latest.log"), started));
    File[] reports = new File(gameDir, "crash-reports").listFiles((d, n) -> n.endsWith(".txt"));
    if (reports != null) for (File f : reports) text.append('\n').append(tail(f, started));
    File[] java = gameDir.listFiles((d, n) -> n.startsWith("hs_err_pid") && n.endsWith(".log"));
    if (java != null) for (File f : java) text.append('\n').append(head(f, started));
    return match(text.toString());
  }

  /** The matching itself, kept apart so it can be checked without a game. */
  static Problem match(String text) {
    String t = text.toLowerCase(Locale.ROOT);
    if (any(t, "no vulkan device can present", "vkcreateinstance failed", "vkenumeratephysicaldevices failed",
        "vk_error_incompatible_driver", "vkresult -9", "vkcreatedevice failed with vkresult -7",
        "vkcreatedevice failed with vkresult -8", "could not load vulkan")
        || (any(t, "unsatisfiedlinkerror") && any(t, "vulkan-1", "libvulkan")))
      return vulkanUnsupported();
    if (any(t, "vkresult -4", "vk_error_device_lost", "dxgi_error_device_removed", "dxgi_error_device_hung"))
      return new Problem("The graphics driver stopped responding",
          "The graphics driver stopped responding (the screen may have flickered black). Update your graphics driver"
              + " from NVIDIA, AMD or Intel. If it keeps happening on Vulkan, pick NORMAL under RENDERER.", false);
    if (any(t, "vkresult -2", "vk_error_out_of_device_memory"))
      return new Problem("Your graphics card ran out of memory",
          "Your graphics card ran out of its own memory. Lower the render distance or use a smaller resource pack,"
              + " and close other games or video apps.", false);
    if (any(t, "pixel format not accelerated", "does not appear to support opengl", "glfw error 65542",
        "glfw error 65543", "wgl: the driver", "opengl 2.1 is not supported", "no opengl context"))
      return new Problem("Your graphics driver is missing or too old",
          "Minecraft could not use your graphics card: its driver is missing or too old. Install the newest driver"
              + " from your graphics card's maker (NVIDIA, AMD or Intel; on a laptop, the laptop maker's site), then press PLAY.",
          false);
    if (any(t, "could not reserve enough space for",
        "insufficient memory for the java runtime", "native memory allocation (malloc) failed",
        "native memory allocation (mmap) failed"))
      return new Problem("Not enough free memory for the RAM you set",
          "This PC did not have enough free memory for the RAM set in SETTINGS. Lower it (2 GB is plenty for most"
              + " players) and close programs you do not need, then press PLAY.", false);
    if (any(t, "java.lang.outofmemoryerror"))
      return new Problem("The game ran out of memory",
          "The game ran out of memory. Raise RAM in SETTINGS a little (3-4 GB is enough even with big resource"
              + " packs), or use a smaller resource pack.", false);
    if (any(t, "there is not enough space on the disk", "no space left on device"))
      return new Problem("Your disk is full",
          "Your disk is full. Free up some space (empty the Recycle Bin, delete old downloads), then press PLAY.", false);
    if (any(t, "unrecognized vm option", "invalid maximum heap size", "invalid initial heap size",
        "could not create the java virtual machine", "unrecognized option:"))
      return new Problem("Java refused one of your Java arguments",
          "Java refused one of the Java arguments typed under SETTINGS. Clear SETTINGS > Java arguments and press PLAY.",
          false);
    // 2026-12-02 (Intel Arc reports): any other error that stopped the Vulkan renderer's thread; the reason is in the
    // console and in crash-reports/crash-*-luka-renderer.txt, which SEND LOGS includes
    if (any(t, "render thread failed"))
      return new Problem("luka's Vulkan renderer stopped",
          "luka's Vulkan renderer stopped with an error on your graphics card. Pick NORMAL under RENDERER to keep playing,"
              + " update your graphics driver (NVIDIA, AMD or Intel), and press SEND LOGS so luka's team can fix it.", true);
    if (any(t, "exception_access_violation") && any(t, "atio6axx", "nvoglv", "ig9icd", "ig7icd", "ig75icd", "ig8icd", "amdxc"))
      return new Problem("The graphics driver crashed",
          "The game crashed inside your graphics driver. Update the driver from NVIDIA, AMD or Intel; if it keeps"
              + " happening, try the other renderer under RENDERER.", false);
    return null;
  }

  private static boolean any(String text, String... needles) {
    for (String n : needles) if (text.contains(n)) return true;
    return false;
  }

  /** The last 256 KB of a file changed since the start, else "". */
  private static String tail(File f, long started) {
    if (!f.isFile() || f.lastModified() < started - 2000) return "";
    try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
      long length = in.length();
      int size = (int) Math.min(length, 256 * 1024);
      byte[] bytes = new byte[size];
      in.seek(length - size);
      in.readFully(bytes);
      return new String(bytes, StandardCharsets.ISO_8859_1);
    } catch (IOException unreadable) {
      return "";
    }
  }

  /** The first 16 KB of a Java crash file written since the start (the reason and the crashing library come first). */
  private static String head(File f, long started) {
    if (!f.isFile() || f.lastModified() < started - 2000) return "";
    try (RandomAccessFile in = new RandomAccessFile(f, "r")) {
      byte[] bytes = new byte[(int) Math.min(in.length(), 16 * 1024)];
      in.readFully(bytes);
      return new String(bytes, StandardCharsets.ISO_8859_1);
    } catch (IOException unreadable) {
      return "";
    }
  }

  private static String gpuName;

  /** The graphics card's name as Windows lists it ("" when unknown or not Windows); several cards are joined with " / ". */
  static synchronized String gpuName() {
    if (gpuName != null) return gpuName;
    gpuName = "";
    if (!Platform.windows()) return gpuName;
    try {
      Process p = new ProcessBuilder("reg", "query",
          "HKLM\\SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}", "/s", "/v", "DriverDesc")
          .redirectErrorStream(true).start();
      byte[] out = readAll(p.getInputStream());
      if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
      List<String> names = new ArrayList<>();
      for (String line : new String(out, StandardCharsets.UTF_8).split("\r?\n")) {
        line = line.trim();
        if (!line.startsWith("DriverDesc")) continue;
        int at = line.indexOf("REG_SZ");
        if (at < 0) continue;
        String name = line.substring(at + 6).trim();
        // virtual adapters every PC has are not the graphics card
        if (name.isEmpty() || name.contains("Basic Display") || name.contains("Basic Render") || name.contains("Remote")
            || names.contains(name)) continue;
        names.add(name);
      }
      gpuName = String.join(" / ", names);
    } catch (Exception unknown) {
      gpuName = "";
    }
    return gpuName;
  }

  private static byte[] readAll(java.io.InputStream in) throws IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    return out.toByteArray();
  }
}
