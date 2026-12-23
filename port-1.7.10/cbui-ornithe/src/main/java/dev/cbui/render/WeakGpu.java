package dev.cbui.render;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Whether the graphics chip is an integrated or entry-level one (luka's own list, by the name the driver reports). Used
 * once, for a new player's first settings: such PCs get a shorter render distance. Never changes saved settings.
 * {@code -Dluka.weakGpu=true|false} forces the answer, {@code -Dluka.gpuName=...} tests a name.
 */
public final class WeakGpu {
  private static final Pattern WEAK = Pattern.compile(String.join("|",
      // Intel integrated graphics (discrete Arc cards are "Arc(TM) A770" / "Arc B580": not matched)
      "intel.*\\b(hd|uhd|iris|gma)\\b", "intel.*\\barc(\\(tm\\))? graphics", "mesa intel",
      // AMD APUs: "AMD Radeon(TM) Graphics", "Radeon Vega 8 Graphics", "Radeon 780M Graphics", "Radeon R7 Graphics"
      "radeon(\\(tm\\))? graphics", "radeon(\\(tm\\))? vega \\d+ graphics", "vega \\d+ graphics", "radeon(\\(tm\\))? \\d{3}m\\b",
      "radeon(\\(tm\\))? r[2-7] graphics", "radeon(\\(tm\\))? (hd )?\\d{4}[dg]\\b",
      // entry-level NVIDIA
      "geforce gt \\d{3,4}\\b", "geforce mx ?\\d{3}", "\\bmx\\d{3}\\b", "geforce \\d{3}mx?\\b", "\\bnvs\\b",
      // software and phone-class chips
      "llvmpipe", "lavapipe", "softpipe", "swiftshader", "microsoft basic render", "gdi generic", "adreno", "mali", "powervr", "apple m\\d"));

  private WeakGpu() {}

  public static boolean isWeak(String name) {
    String forced = System.getProperty("luka.weakGpu");
    if (forced != null) return Boolean.parseBoolean(forced);
    if (name == null) return false;
    return WEAK.matcher(name.toLowerCase(Locale.ROOT)).find();
  }

  /** The renderer string of the current GL context (the Vulkan renderer answers with its device's name). */
  public static String currentName() {
    String test = System.getProperty("luka.gpuName");
    if (test != null) return test;
    try {
      return org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
    } catch (Throwable noContext) {
      return null;
    }
  }

  /**
   * One line in the log about the graphics chip and its driver: a game that the driver ends leaves no other trace of them.
   */
  public static void log() {
    String version = null;
    try {
      version = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION);
    } catch (Throwable noContext) {
      // the name alone will do
    }
    System.out.println("[CBUI] graphics: " + currentName() + ", driver " + version);
  }
}
