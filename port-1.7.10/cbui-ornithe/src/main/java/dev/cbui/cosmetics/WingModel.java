package dev.cbui.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** Skin pixels, degrees, cycles per second. Frame rectangles repeat horizontally. */
public final class WingModel {
  public final JsonObject config;
  public final String emissive;
  final boolean legacy;
  final int frames, frameMs, landTicks, openTicks;
  final float root, top, back, speed;
  final Joint[] joints;
  final Part[] parts;
  final float[] wave = new float[256], settle = new float[65];

  static final class Joint {
    float length, rest, flap, glide, sneak, sprint, hurt, land, open;
    int lag;
  }

  static final class Part {
    int joint, u, v, w, h, depth, layers;
    float x, y, z, offset;
    boolean box;
  }

  private static float value(JsonElement e, float min, float max) {
    float f = e.getAsFloat();
    if (!(f >= min && f <= max)) throw new IllegalArgumentException();
    return f;
  }

  private static int integer(JsonElement e, int min, int max) {
    float f = value(e, min, max);
    if ((int) f != f) throw new IllegalArgumentException();
    return (int) f;
  }

  private static float angle(JsonObject o, String name) {
    return value(o.get(name), -150, 150);
  }

  private WingModel(JsonObject o) {
    config = o;
    legacy = !o.has("version");
    if (!legacy) integer(o.get("version"), 2, 2);
    JsonArray chain = o.getAsJsonArray(legacy ? "widths" : "joints");
    if (chain.size() < 1 || chain.size() > 4) throw new IllegalArgumentException();
    joints = new Joint[chain.size()];
    JsonObject motion = legacy ? o : o.getAsJsonObject("motion");
    speed = value(motion.get("speed"), 0, 4);
    float lag = legacy ? .11f : value(motion.get("lag"), 0, 1);
    frames = legacy ? 1 : integer(o.get("frames"), 1, 4);
    frameMs = legacy ? 100 : integer(o.get("frameMs"), 20, 10000);
    landTicks = legacy ? 7 : integer(motion.get("landTicks"), 1, 60);
    openTicks = legacy ? 12 : integer(motion.get("openTicks"), 1, 60);
    emissive = o.has("emissive") ? o.get("emissive").getAsString() : "";
    if (!emissive.isEmpty() && !emissive.matches("[a-f0-9]{64}")) throw new IllegalArgumentException();
    for (int i = 0; i < wave.length; i++) wave[i] = (float) Math.sin(i * Math.PI / 128);
    for (int i = 0; i <= 64; i++) {
      float t = i / 64f;
      settle[i] = 1 - t * t * (3 - 2 * t);
    }
    for (int i = 0; i < joints.length; i++) {
      Joint j = joints[i] = new Joint();
      j.lag = Math.round(256 * i * lag);
      if (legacy) {
        j.length = value(chain.get(i), 1, 16);
        j.rest = value(o.getAsJsonArray("rest").get(i), -150, 150);
        j.sneak = value(o.getAsJsonArray("sneak").get(i), -150, 150);
        j.glide = value(o.getAsJsonArray("flight").get(i), -150, 150);
        j.sprint = j.rest + (i == 0 ? 10 : 0);
        j.flap = angle(o, "amplitude") * (i == 0 ? 1 : .28f);
      } else {
        JsonObject a = chain.get(i).getAsJsonObject();
        j.length = integer(a.get("length"), 1, 32);
        j.rest = angle(a, "rest");
        j.flap = angle(a, "flap");
        j.glide = angle(a, "glide");
        j.sneak = angle(a, "sneak");
        j.sprint = angle(a, "sprint");
        j.hurt = angle(a, "hurt");
        j.land = angle(a, "land");
        j.open = angle(a, "open");
      }
    }
    if (legacy) {
      root = value(o.get("root"), 0, 8);
      top = value(o.get("top"), -24, 12);
      back = value(o.get("back"), 2, 10);
      parts = new Part[0];
      return;
    }
    JsonArray mount = o.getAsJsonArray("mount");
    root = value(mount.get(0), 0, 8);
    top = value(mount.get(1), -8, 12);
    back = value(mount.get(2), 3, 12);
    JsonArray elements = o.getAsJsonArray("parts");
    if (elements.size() < 1 || elements.size() > 24) throw new IllegalArgumentException();
    parts = new Part[elements.size()];
    int count = 0;
    for (int i = 0; i < parts.length; i++) {
      JsonObject e = elements.get(i).getAsJsonObject();
      Part p = parts[i] = new Part();
      String type = e.get("type").getAsString();
      p.box = type.equals("box");
      boolean stack = type.equals("stack");
      if (!(stack || p.box || type.equals("slab"))) throw new IllegalArgumentException();
      p.joint = integer(e.get("joint"), 0, joints.length - 1);
      JsonArray at = e.getAsJsonArray("at"), uv = e.getAsJsonArray("uv"), size = e.getAsJsonArray("size");
      p.x = value(at.get(0), -32, 32);
      p.y = value(at.get(1), -32, 32);
      p.z = value(at.get(2), -12, 12);
      if (size.size() != (p.box ? 3 : 2) || uv.size() != 2 || at.size() != 3) throw new IllegalArgumentException();
      p.u = integer(uv.get(0), 0, 127);
      p.v = integer(uv.get(1), 0, 63);
      p.w = integer(size.get(0), 1, 64);
      p.h = integer(size.get(1), 1, 64);
      p.depth = p.box ? integer(size.get(2), 1, 16) : 1;
      p.layers = stack ? integer(e.get("layers"), 2, 12) : 1;
      p.offset = stack ? value(e.get("offset"), .05f, 1) : 0;
      count += p.layers;
      if (count > 24) throw new IllegalArgumentException();
    }
  }

  public static WingModel parse(JsonElement element) {
    if (element == null || !element.isJsonObject()) return null;
    try { return new WingModel(element.getAsJsonObject()); }
    catch (RuntimeException invalid) { return null; }
  }

  public boolean valid(BufferedImage sheet, int n) {
    int w = sheet.getWidth(), h = sheet.getHeight();
    if (legacy) return n == 1 && w % 3 == 0 && w <= 1024 && h <= 1024;
    if (n != frames || (w != 64 && w != 128) || h != 64 || w % n != 0) return false;
    for (Part p : parts) {
      if (p.u + (p.box ? 2 * (p.w + p.depth) : p.w) > w / n
          || p.v + (p.box ? p.h + p.depth : p.h * p.layers) > h) return false;
    }
    return true;
  }

  public BufferedImage thumbnail(BufferedImage sheet, int n) {
    BufferedImage pair = new BufferedImage(160, 120, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = pair.createGraphics();
    try {
      float span = root;
      for (Joint j : joints) span += j.length;
      float scale = Math.min(78 / span, 116f / (legacy ? config.get("height").getAsFloat() : 16));
      int center = legacy ? 2 : 60;
      for (int side = -1; side <= 1; side += 2) {
        float x = root;
        for (int i = 0; i < joints.length; i++) {
          if (legacy) {
            int cell = sheet.getWidth() / 3;
            g.drawImage(sheet, 80 + side * Math.round(x * scale), center, 80 + side * Math.round((x + joints[i].length) * scale),
                118, i * cell, 0, (i+1)*cell, sheet.getHeight(), null);
          }
          for (Part p : parts) if (p.joint == i) {
            int u = p.u + (p.box ? p.depth : 0), v = p.v + (p.box ? p.depth : 0);
            for (int k = 0; k < p.layers; k++, v += p.h) {
              g.drawImage(sheet, 80 + side * Math.round((x+p.x)*scale), center + Math.round(p.y*scale),
                  80 + side * Math.round((x+p.x+p.w)*scale), center + Math.round((p.y+p.h)*scale),
                  u, v, u+p.w, v+p.h, null);
            }
          }
          x += joints[i].length;
        }
      }
    } finally { g.dispose(); }
    return pair;
  }
}
