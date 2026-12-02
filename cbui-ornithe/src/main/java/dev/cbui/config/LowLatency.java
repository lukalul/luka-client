package dev.cbui.config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;

/**
 * Performance > Frame rate > "Low latency" (2026-12-01, owner's list: a Reflex-style mode). Only the Vulkan renderer
 * acts on it: it reads the system property luka.lowLatency and, before each frame's input, waits until the GPU has
 * finished the frame before. Kept in config/cbui/low-latency.txt ("true"/"false") so the shared config file is not
 * touched; read once at start.
 */
public final class LowLatency {
  private static boolean on;

  private LowLatency() {}

  public static boolean on() {
    return on;
  }

  private static File file() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/low-latency.txt");
  }

  public static void load() {
    try {
      File f = file();
      on = f.isFile() && "true".equals(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim());
    } catch (Throwable ignored) {
      on = false;
    }
    System.setProperty("luka.lowLatency", on ? "true" : "false");
  }

  public static void set(boolean value) {
    on = value;
    System.setProperty("luka.lowLatency", on ? "true" : "false");
    try {
      File f = file();
      f.getParentFile().mkdirs();
      Files.write(f.toPath(), (on ? "true" : "false").getBytes(StandardCharsets.UTF_8));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("low latency setting", error);
    }
  }
}
