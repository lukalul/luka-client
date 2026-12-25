package dev.cbui.config;

import dev.cbui.Cbui;
import dev.cbui.render.VulkanApi;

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

  /** The same option's name on luka's own renderer. */
  private static String ownKey(String field) {
    return SHADOW_DISTANCE.equals(field) ? "shadowDistance" : "chunkThreads";
  }

  /** True when the renderer has this option. */
  static boolean has(String field) {
    if (VulkanApi.own()) return VulkanApi.option(ownKey(field)) != null;
    return option(field) != null;
  }

  static int get(String field, int fallback) {
    if (VulkanApi.own()) {
      Object value = VulkanApi.call("getOption", new Class<?>[] {String.class}, ownKey(field));
      try {
        return value == null ? fallback : Integer.parseInt(value.toString());
      } catch (NumberFormatException noNumber) {
        return fallback;
      }
    }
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
    if (VulkanApi.own()) {
      dirty |= Boolean.TRUE.equals(VulkanApi.call("setOption", new Class<?>[] {String.class, String.class}, ownKey(field), Integer.toString(value)));
      return;
    }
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
    if (VulkanApi.own()) {
      String[] row = VulkanApi.option(ownKey(CHUNK_THREADS));
      try {
        if (row != null) return Math.max(1, Integer.parseInt(row[4]));
      } catch (RuntimeException noNumber) {
        // no upper end given: one per processor
      }
      return Math.max(1, Runtime.getRuntime().availableProcessors());
    }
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
    if (VulkanApi.own()) {
      VulkanApi.call("saveOptions");
      return;
    }
    try {
      Object config = Class.forName(CONFIG).getField("INSTANCE").get(null);
      config.getClass().getMethod("save").invoke(config);
    } catch (Throwable error) {
      Cbui.reportOnce("renderer options save", error);
    }
  }
}
