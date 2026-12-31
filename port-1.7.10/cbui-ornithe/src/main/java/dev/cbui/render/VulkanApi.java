package dev.cbui.render;

import dev.cbui.Cbui;
import java.util.List;

/**
 * The way to the Vulkan renderer, whichever of the two is in the game: luka's own ({@code dev.lukarender.api.RendererApi},
 * one class with static methods) or the Astatine fork (several classes). Found by name, so nothing here needs either.
 */
public final class VulkanApi {
  private static final String OWN = "dev.lukarender.api.RendererApi", FORK = "yt.ren.astatine.Native";
  private static final String FORK_PACKS = "yt.ren.astatine.shaderpack.ShaderpackApi", FORK_OPTIONS = "yt.ren.astatine.shaderpack.ShaderpackOptions";
  private static final Class<?>[] NONE = new Class<?>[0];
  private static final Class<?> own = find(OWN);
  private static final boolean fork = own == null && find(FORK) != null;

  private VulkanApi() {}

  private static Class<?> find(String name) {
    try {
      return Class.forName(name, false, VulkanApi.class.getClassLoader());
    } catch (Throwable notThere) {
      return null;
    }
  }

  /** True when luka's own renderer is in the game. */
  public static boolean own() {
    return own != null;
  }

  /** True on either Vulkan renderer. */
  public static boolean loaded() {
    return own != null || fork;
  }

  /** A method of luka's own renderer; null when it is not there or fails (reported once). */
  public static Object call(String name, Class<?>[] types, Object... args) {
    return own == null ? null : invoke(own, name, types, args);
  }

  public static Object call(String name) {
    return call(name, NONE);
  }

  private static Object invoke(Class<?> type, String name, Class<?>[] types, Object... args) {
    try {
      return type.getMethod(name, types).invoke(null, args);
    } catch (Throwable error) {
      Cbui.reportOnce("renderer " + name, error);
      return null;
    }
  }

  private static java.lang.invoke.MethodHandle afterPack;
  private static boolean afterPackLooked;

  /**
   * For something drawn into the world. A shader pack drops faint pixels and lights the rest, so with one on the renderer
   * runs {@code draw} after the pack's last pass, with the matrices of now. True when it does; false: draw at once.
   */
  public static boolean afterPack(Runnable draw) {
    if (!afterPackLooked) {
      afterPackLooked = true;
      try {
        Class<?> packs = find(FORK_PACKS);
        if (packs != null) afterPack = java.lang.invoke.MethodHandles.publicLookup().unreflect(packs.getMethod("afterPack", Runnable.class));
      } catch (ReflectiveOperationException | LinkageError older) {
        // a renderer without it
      }
    }
    if (afterPack == null) return false;
    try {
      return (boolean) afterPack.invokeExact(draw);
    } catch (Throwable error) {
      afterPack = null;
      Cbui.reportOnce("drawing after the shader pack", error);
      return false;
    }
  }

  private static java.lang.invoke.MethodHandle packOn;
  private static boolean packOnLooked;

  /** Whether a shader pack draws the world, cheap enough for every frame. */
  public static boolean packDraws() {
    if (!packOnLooked) {
      packOnLooked = true;
      try {
        Class<?> type = own != null ? own : find(FORK_PACKS);
        if (type != null) {
          java.lang.reflect.Method asked = type.getMethod(own != null ? "shaderPackActive" : "active");
          if (asked.getReturnType() == boolean.class) packOn = java.lang.invoke.MethodHandles.publicLookup().unreflect(asked);
        }
      } catch (ReflectiveOperationException | LinkageError older) {
        // a renderer without it
      }
    }
    if (packOn == null) return false;
    try {
      return (boolean) packOn.invokeExact();
    } catch (Throwable error) {
      packOn = null;
      Cbui.reportOnce("asking for the shader pack", error);
      return false;
    }
  }

  /** The same question to either renderer: its name on luka's own, and class and name on the fork. */
  private static Object ask(String ownName, String forkClass, String forkName) {
    if (own != null) return call(ownName);
    Class<?> type = find(forkClass);
    return type == null ? null : invoke(type, forkName, NONE);
  }

  /**
   * A frame died half way: ends what the fork had begun for the world. Draws it was still collecting would never be
   * shown, and with them every text drawn later.
   */
  public static void frameDied() {
    if (!fork) return;
    invoke(find(FORK), "endCapture", NONE);
    Class<?> packs = find("yt.ren.astatine.shaderpack.Shaderpacks");
    if (packs != null) invoke(packs, "endWorld", NONE);
  }

  /** The graphics card in use, or null on the Normal renderer. */
  public static String deviceName() {
    Object name = loaded() ? ask("deviceName", FORK, "deviceName") : null;
    return name == null ? null : String.valueOf(name);
  }

  /** Nanoseconds the card spent on frames (-1: it cannot tell) and the frames shown, since the start; null on Normal. */
  public static long[] counters() {
    if (!loaded()) return null;
    Object timed = ask("gpuTimestamps", FORK, "gpuTimestamps"), frames = ask("shownFrames", FORK, "presentedFrames");
    if (!(frames instanceof Long)) return null;
    Object time = Boolean.TRUE.equals(timed) ? ask("gpuTime", FORK, "gpuTime") : null;
    return new long[] {time instanceof Long ? (Long) time : -1L, (Long) frames};
  }

  // ---------- shader packs ----------

  public static boolean shaderPacks() {
    return own != null ? Boolean.TRUE.equals(call("shaderPacksSupported")) : find(FORK_PACKS) != null;
  }

  public static Object packs() {
    return ask("shaderPacks", FORK_PACKS, "packs");
  }

  public static Object currentPack() {
    return ask("currentShaderPack", FORK_PACKS, "current");
  }

  public static Object packFolder() {
    return ask("shaderPackFolder", FORK_PACKS, "folder");
  }

  public static Object packError() {
    return ask("shaderPackError", FORK_PACKS, "lastError");
  }

  public static Object packActive() {
    return ask("shaderPackActive", FORK_PACKS, "active");
  }

  /** Chooses a pack (null: off). The answer is what went wrong, or null. */
  public static Object selectPack(String name) {
    Class<?>[] types = {String.class};
    if (own != null) {
      if (Boolean.TRUE.equals(call("selectShaderPack", types, name))) return null;
      Object error = packError();
      return error != null ? error : "This pack could not be loaded.";
    }
    Class<?> type = find(FORK_PACKS);
    return type == null ? null : invoke(type, "select", types, name);
  }

  public static boolean packOptions() {
    if (own != null) return Boolean.TRUE.equals(call("shaderOptionsAvailable"));
    Class<?> type = find(FORK_OPTIONS);
    return type != null && Boolean.TRUE.equals(invoke(type, "available", NONE));
  }

  public static Object packOptionScreen(String screen) {
    Class<?>[] types = {String.class};
    if (own != null) return call("shaderOptionScreen", types, screen);
    Class<?> type = find(FORK_OPTIONS);
    return type == null ? null : invoke(type, "screen", types, screen);
  }

  public static int pendingPackOptions() {
    Object n = ask("pendingShaderOptions", FORK_OPTIONS, "pendingCount");
    return n instanceof Integer ? (Integer) n : 0;
  }

  public static void applyPackOptions() {
    ask("applyShaderOptions", FORK_OPTIONS, "apply");
  }

  public static void resetPackOptions() {
    ask("resetShaderOptions", FORK_OPTIONS, "reset");
  }

  /** One step on or back for a row of {@link #packOptionScreen}. */
  public static void changePackOption(String[] row, boolean back) {
    if (own != null) {
      call("changeShaderOption", new Class<?>[] {String.class, int.class}, row[1], back ? -1 : 1);
      return;
    }
    Class<?> type = find(FORK_OPTIONS);
    if (type == null) return;
    if ("profile".equals(row[0])) invoke(type, "cycleProfile", new Class<?>[] {boolean.class}, back);
    else invoke(type, "cycle", new Class<?>[] {String.class, boolean.class}, row[1], back);
  }

  // ---------- options of luka's own renderer ----------

  /** {key, kind, value, min, max, step, default} of one option, or null. */
  @SuppressWarnings("unchecked")
  public static String[] option(String key) {
    Object list = call("options");
    if (!(list instanceof List)) return null;
    for (String[] row : (List<String[]>) list) if (key.equals(row[0])) return row;
    return null;
  }
}
