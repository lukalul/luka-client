package dev.cbui.gui.onyx;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;

/**
 * The Onyx menus' own client-wide options ({@code menuLook}...), read from the {@code options} block of
 * {@code config/cbui.json}, where idek keeps the same keys (re-read when the file changes); a choice made in the
 * menu is kept in {@code config/cbui/onyx.json} and wins.
 */
public final class OnyxOptions {
  private static long stamp = Long.MIN_VALUE;
  /** When the file was last looked at (nanoTime): asking for its time costs more than the options themselves. */
  private static long looked = System.nanoTime() - 1_000_000_000L;
  private static JsonObject options = new JsonObject();

  private static File file() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui.json");
  }

  private static synchronized JsonObject options() {
    long clock = System.nanoTime();
    if (clock - looked < 500_000_000L) return options;
    looked = clock;
    File f = file();
    long now = f.lastModified();
    if (now != stamp) {
      stamp = now;
      options = new JsonObject();
      if (f.isFile()) {
        try (Reader r = new InputStreamReader(Files.newInputStream(f.toPath()), StandardCharsets.UTF_8)) {
          JsonElement root = new JsonParser().parse(r);
          if (root.isJsonObject() && root.getAsJsonObject().has("options") && root.getAsJsonObject().get("options").isJsonObject())
            options = root.getAsJsonObject().getAsJsonObject("options");
        } catch (Throwable ignored) {
          // a file being written: the next look reads it again
          stamp = Long.MIN_VALUE;
        }
      }
    }
    return options;
  }

  /** The menu's own choices (the look...), in {@code config/cbui/onyx.json}: cbui.json's options block is rewritten on every save. */
  private static JsonObject own;

  private static File ownFile() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/onyx.json");
  }

  private static synchronized JsonObject own() {
    if (own == null) {
      own = new JsonObject();
      File f = ownFile();
      if (f.isFile()) {
        try (Reader r = new InputStreamReader(Files.newInputStream(f.toPath()), StandardCharsets.UTF_8)) {
          JsonElement root = new JsonParser().parse(r);
          if (root.isJsonObject()) own = root.getAsJsonObject();
        } catch (Throwable ignored) {
          // a broken file: the defaults until the next change writes it again
        }
      }
    }
    return own;
  }

  private static volatile long version;

  /** Changes with every {@link #set} and {@link #setLive} (screens rebuild what they made from the options). */
  public static long version() {
    return version;
  }

  /** A choice shown at once but not written yet (a slider or colour being dragged); {@link #set} keeps it. */
  public static synchronized void setLive(String key, String value) {
    own().addProperty(key, value);
    version++;
  }

  public static synchronized void set(String key, String value) {
    own().addProperty(key, value);
    version++;
    try {
      File f = ownFile();
      f.getParentFile().mkdirs();
      File tmp = new File(f.getPath() + ".tmp");
      Files.write(tmp.toPath(), own.toString().getBytes(StandardCharsets.UTF_8));
      Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("onyx options save", error);
    }
  }

  public static String text(String key, String fallback) {
    try {
      JsonElement mine = own().get(key);
      if (mine != null && mine.isJsonPrimitive()) return mine.getAsString();
      JsonElement v = options().get(key);
      return v != null && v.isJsonPrimitive() ? v.getAsString() : fallback;
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  /** A number option ("100" or 100). */
  public static float number(String key, float fallback) {
    try {
      return Float.parseFloat(text(key, "").trim());
    } catch (RuntimeException notNumber) {
      return fallback;
    }
  }

  /** An on/off option ("true" or true). */
  public static boolean flag(String key, boolean fallback) {
    String v = text(key, "").trim();
    return v.isEmpty() ? fallback : "true".equalsIgnoreCase(v) || "1".equals(v);
  }

  /** A colour option: "#AARRGGBB", "#RRGGBB" (opaque) or a signed ARGB number, as idek keeps it. */
  public static int colour(String key, int fallback) {
    String v = text(key, "").trim();
    if (v.isEmpty()) return fallback;
    try {
      if (v.startsWith("#")) {
        String h = v.substring(1);
        long x = Long.parseLong(h, 16);
        return h.length() <= 6 ? 0xFF000000 | (int) x : (int) x;
      }
      return (int) Long.parseLong(v.contains(".") ? v.substring(0, v.indexOf('.')) : v);
    } catch (RuntimeException bad) {
      return fallback;
    }
  }

  private OnyxOptions() { }
}
