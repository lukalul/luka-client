package dev.cbui.report;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;

/**
 * Everything that changes how the picture looks, in one text block: renderer and GPU, the shader pack with the options
 * picked for it, the video options, every luka card that is on with its settings, and the weather and biome where the
 * player stands. Written at the top of each FPS Profiler result and as render-setup.txt in every log report, so a
 * picture problem can be matched to its cause without asking for config files. Text settings (macros, messages) are
 * left out; only their length is written.
 */
public final class RenderSetup {
  /** The box style rows every HUD card has; they never change the world picture. */
  private static final Set<String> STYLE = new HashSet<>(Arrays.asList("Hold to show", "Background", "Background color",
      "Background colour", "Corner radius", "Padding", "Border", "Border color", "Chroma border", "Text color", "Chroma text",
      "Chroma speed", "Text shadow", "Minecraft font"));
  /** options.txt keys that change the picture or the frame rate. */
  private static final List<String> VIDEO = Arrays.asList("guiScale", "renderDistance", "maxFps", "enableVsync", "fancyGraphics",
      "ao", "mipmapLevels", "gamma", "fov", "renderClouds", "particles", "useVbo", "fboEnable", "fullscreen", "bobView",
      "anaglyph3d", "resourcePacks", "incompatibleResourcePacks");

  private RenderSetup() {}

  /** The whole block as text; never throws. */
  public static String text() {
    StringWriter out = new StringWriter();
    try (PrintWriter w = new PrintWriter(out)) {
      write(w);
    }
    return out.toString();
  }

  public static void write(PrintWriter w) {
    w.println("== RENDER SETUP ==");
    section(w, "luka", () -> w.println("luka " + Cbui.VERSION + ", Minecraft " + minecraftVersion()));
    section(w, "renderer", () -> renderer(w));
    section(w, "shader pack", () -> shaderPack(w));
    section(w, "video options", () -> video(w));
    section(w, "world", () -> world(w));
    section(w, "luka cards on", () -> cards(w));
    w.println();
  }

  private interface Part { void run() throws Throwable; }

  private static void section(PrintWriter w, String name, Part part) {
    try {
      part.run();
    } catch (Throwable failure) {
      w.println(name + ": could not be read (" + failure.getClass().getSimpleName() + ")");
    }
  }

  private static String minecraftVersion() {
    return System.getProperty("fabric.gameVersion", "?");
  }

  private static void renderer(PrintWriter w) {
    Minecraft mc = Minecraft.getMinecraft();
    String vulkan = null;
    try {
      Class<?> n = Class.forName("yt.ren.astatine.Native");
      vulkan = String.valueOf(n.getMethod("deviceName").invoke(null));
    } catch (Throwable notVulkan) {
      // the Normal (OpenGL) renderer
    }
    w.println("renderer: " + (vulkan != null ? "luka Vulkan on " + vulkan : "Normal (OpenGL)"));
    w.println("window: " + mc.displayWidth + "x" + mc.displayHeight + (mc.isFullScreen() ? ", fullscreen" : ""));
    File renderer = new File(mc.mcDataDir, "config/astatine.json");
    if (renderer.isFile()) w.println("astatine.json: " + oneLine(read(renderer), 600));
  }

  private static void shaderPack(PrintWriter w) throws Throwable {
    Class<?> api;
    try {
      api = Class.forName("yt.ren.astatine.shaderpack.ShaderpackApi");
    } catch (Throwable none) {
      w.println("shader pack: none (no Vulkan renderer)");
      return;
    }
    Object current = api.getMethod("current").invoke(null);
    Object active = api.getMethod("active").invoke(null);
    Object error = api.getMethod("lastError").invoke(null);
    w.println("shader pack: " + (current == null ? "none" : current) + ", running " + active + (error != null ? ", last error: " + oneLine(String.valueOf(error), 300) : ""));
    if (current == null) return;
    File folder = (File) api.getMethod("folder").invoke(null);
    File options = new File(folder, current + ".txt");
    if (options.isFile()) {
      String text = read(options).trim();
      w.println("pack options changed from its defaults (" + options.getName() + "): " + (text.isEmpty() ? "none" : oneLine(text.replace('\n', ';'), 1500)));
    } else {
      w.println("pack options: all at the pack's defaults");
    }
  }

  private static void video(PrintWriter w) {
    File options = new File(Minecraft.getMinecraft().mcDataDir, "options.txt");
    if (!options.isFile()) {
      w.println("video options: no options.txt");
      return;
    }
    StringBuilder b = new StringBuilder();
    for (String line : read(options).split("\\r?\\n")) {
      int colon = line.indexOf(':');
      if (colon > 0 && VIDEO.contains(line.substring(0, colon))) {
        if (b.length() > 0) b.append(", ");
        b.append(line.trim());
      }
    }
    w.println("video options: " + oneLine(b.toString(), 1200));
  }

  private static void world(PrintWriter w) {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || mc.thePlayer == null) {
      w.println("world: not in a world");
      return;
    }
    w.printf(Locale.ROOT, "world: dimension %d, biome %s, rain %.2f, thunder %.2f, time of day %d, player at %.0f %.0f %.0f%n",
        mc.theWorld.provider.dimensionId, biome(mc), mc.theWorld.getRainStrength(1F), mc.theWorld.getWeightedThunderStrength(1F),
        mc.theWorld.getWorldTime() % 24000L, mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
  }

  private static String biome(Minecraft mc) {
    try {
      return mc.theWorld.getBiomeGenForCoords(net.minecraft.util.MathHelper.floor_double(mc.thePlayer.posX), net.minecraft.util.MathHelper.floor_double(mc.thePlayer.posZ)).biomeName;
    } catch (Throwable unknown) {
      return "?";
    }
  }

  private static void cards(PrintWriter w) {
    for (AbstractHudModule module : Cbui.hud().modules()) {
      if (!module.enabled()) continue;
      StringBuilder b = new StringBuilder();
      for (Setting<?> setting : module.settings()) {
        if (STYLE.contains(setting.name())) continue;
        if (b.length() > 0) b.append(", ");
        b.append(setting.name()).append(" = ").append(value(setting));
      }
      w.println("  " + module.name() + (b.length() > 0 ? ": " + b : ""));
    }
  }

  private static String value(Setting<?> setting) {
    Object v = setting.get();
    if (setting instanceof Setting.Text) return "(text, " + String.valueOf(v).length() + " characters)";
    if (setting instanceof Setting.Color) return String.format(Locale.ROOT, "#%08X", (Integer) v);
    if (v instanceof Float) {
      float f = (Float) v;
      return f == Math.rint(f) ? String.valueOf((long) f) : String.format(Locale.ROOT, "%.2f", f);
    }
    return String.valueOf(v);
  }

  private static String read(File file) {
    try {
      byte[] bytes = Files.readAllBytes(file.toPath());
      return new String(bytes, 0, Math.min(bytes.length, 64 * 1024), StandardCharsets.UTF_8);
    } catch (Throwable unreadable) {
      return "";
    }
  }

  private static String oneLine(String text, int max) {
    String flat = text.replaceAll("\\s+", " ").trim();
    return flat.length() <= max ? flat : flat.substring(0, max) + " ...";
  }
}
