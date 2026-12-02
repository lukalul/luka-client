package dev.cbui.config;

import dev.cbui.Cbui;

/**
 * The Vulkan renderer's own options that only live in config/astatine.json ({@code yt.ren.astatine.config.AstatineOptions}),
 * read and written by reflection. Both are read live by the renderer: the shader shadow distance every frame, the chunk
 * update threads through the option's change listener (it resizes the builder pool). Saved to astatine.json on flush.
 * On 1.7.10 only the shadow distance has a row: the 1.7.10 renderer does not read the chunk update threads option.
 */
final class AstatineBridge {
  private static final String OPTIONS = "yt.ren.astatine.config.AstatineOptions";
  private static final String CONFIG = "yt.ren.astatine.config.AstatineConfig";
  static final String SHADOW_DISTANCE = "SHADOW_DISTANCE", CHUNK_THREADS = "CHUNK_UPDATE_THREADS";
  private static boolean dirty;

  private AstatineBridge() {}

  private static Object option(String field) {
    try {
      return Class.forName(OPTIONS).getField(field).get(null);
    } catch (Throwable notVulkan) {
      return null;
    }
  }

  /** True when the renderer has this option. */
  static boolean has(String field) {
    return option(field) != null;
  }

  static int get(String field, int fallback) {
    Object option = option(field);
    if (option == null) return fallback;
    try {
      Object value = option.getClass().getMethod("get").invoke(option);
      return value instanceof Integer ? (Integer) value : fallback;
    } catch (Throwable error) {
      Cbui.reportOnce("renderer option " + field, error);
      return fallback;
    }
  }

  static void set(String field, int value) {
    Object option = option(field);
    if (option == null) return;
    try {
      option.getClass().getMethod("set", Object.class).invoke(option, Integer.valueOf(value));
      dirty = true;
    } catch (Throwable error) {
      Cbui.reportOnce("renderer option " + field, error);
    }
  }

  /** The most chunk update threads the renderer allows (one per processor). */
  static int maxChunkThreads() {
    try {
      return Math.max(1, Class.forName(OPTIONS).getField("MAX_CHUNK_THREADS").getInt(null));
    } catch (Throwable error) {
      return Math.max(1, Runtime.getRuntime().availableProcessors());
    }
  }

  /** Writes astatine.json when a row changed. */
  static void save() {
    if (!dirty) return;
    dirty = false;
    try {
      Object config = Class.forName(CONFIG).getField("INSTANCE").get(null);
      config.getClass().getMethod("save").invoke(config);
    } catch (Throwable error) {
      Cbui.reportOnce("renderer options save", error);
    }
  }
}
