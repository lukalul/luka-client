package dev.cbui.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;

/**
 * Video Settings > Performance > "FPS boost": one switch that lowers the distances and loading settings under it together.
 * What they were before is kept in config/cbui/fps-boost.txt; switched off, every row the player has not changed since goes
 * back to that. The rows stay ordinary rows meanwhile.
 */
public final class FpsBoost {
  public static final String[] LEVELS = {"Off", "Low", "Medium", "High"};

  /** One setting: where it lives and what Low, Medium and High make of it. {@code lower} rows are only ever lowered. */
  private static final class Row {
    final String key;
    final IntSupplier get;
    final IntConsumer set;
    final boolean lower;
    final int[] values;

    Row(String key, IntSupplier get, IntConsumer set, boolean lower, int... values) {
      this.key = key;
      this.get = get;
      this.set = set;
      this.lower = lower;
      this.values = values;
    }

    int value(int level, int before) {
      int wanted = values[level - 1];
      return lower ? Math.min(before, wanted) : Math.max(before, wanted);
    }
  }

  private static final Row[] ROWS = {
      new Row("entities", () -> GlobalOptions.entityDistance, v -> GlobalOptions.entityDistance = v, true, 48, 36, 24),
      new Row("blockEntities", () -> GlobalOptions.tileDistance, v -> GlobalOptions.tileDistance = v, true, 48, 32, 16),
      new Row("detail", () -> GlobalOptions.layerDistance, v -> GlobalOptions.layerDistance = v, true, 48, 32, 16),
      new Row("items", () -> GlobalOptions.itemDistance, v -> GlobalOptions.itemDistance = v, true, 32, 24, 16),
      new Row("names", () -> GlobalOptions.nametagDistance, v -> GlobalOptions.nametagDistance = v, true, 48, 32, 24),
      new Row("glint", () -> GlobalOptions.glintDistance, v -> GlobalOptions.glintDistance = v, true, 32, 16, 8),
      new Row("chunks", () -> GlobalOptions.chunkPace, v -> GlobalOptions.chunkPace = v, false, 1, 2, 3),
      new Row("ambient", () -> GlobalOptions.fewerAmbientEffects ? 1 : 0, v -> GlobalOptions.fewerAmbientEffects = v != 0, false, 1, 1, 1),
      new Row("stuckArrows", () -> GlobalOptions.hideStuckArrows ? 1 : 0, v -> GlobalOptions.hideStuckArrows = v != 0, false, 0, 1, 1),
      new Row("groundArrows", () -> GlobalOptions.hideGroundArrows ? 1 : 0, v -> GlobalOptions.hideGroundArrows = v != 0, false, 0, 0, 1),
  };

  private static final Map<String, Integer> BEFORE = new LinkedHashMap<>();
  private static int level;
  private static boolean loaded;

  private FpsBoost() {}

  public static int level() {
    load();
    return level;
  }

  /** Changes the settings; the caller saves luka's config. */
  public static void set(int wanted) {
    load();
    int next = Math.max(0, Math.min(LEVELS.length - 1, wanted));
    if (next == level) return;
    for (Row row : ROWS) {
      int now = row.get.getAsInt();
      Integer kept = BEFORE.get(row.key);
      // a row changed by hand since is the player's: that is what it goes back to from now on
      int before = level == 0 || kept == null || now != row.value(level, kept) ? now : kept;
      BEFORE.put(row.key, before);
      row.set.accept(next == 0 ? before : row.value(next, before));
    }
    level = next;
    if (level == 0) BEFORE.clear();
    save();
  }

  private static File file() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/fps-boost.txt");
  }

  private static void load() {
    if (loaded) return;
    loaded = true;
    try {
      File f = file();
      if (!f.isFile()) return;
      for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
        int at = line.indexOf('=');
        if (at < 0) continue;
        String key = line.substring(0, at).trim();
        int value = Integer.parseInt(line.substring(at + 1).trim());
        if (key.equals("level")) level = Math.max(0, Math.min(LEVELS.length - 1, value));
        else BEFORE.put(key, value);
      }
    } catch (IOException | RuntimeException unreadable) {
      level = 0;
      BEFORE.clear();
    }
  }

  private static void save() {
    try {
      List<String> lines = new ArrayList<>();
      lines.add("level=" + level);
      for (Map.Entry<String, Integer> row : BEFORE.entrySet()) lines.add(row.getKey() + "=" + row.getValue());
      File f = file();
      f.getParentFile().mkdirs();
      Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("fps boost", error);
    }
  }
}
