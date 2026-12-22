package dev.cbui.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;

/**
 * A hat as luka's service describes it: boxes in the head's own space (pixels, y down, the head is x -4..4, y -8..0,
 * z -4..4 with the face at -z), each unfolded on the texture the way the game unfolds a box.
 */
public final class HatModel {
  public static final int MAX_BOXES = 64;
  private static final int SCENE = 256;

  static final class Box {
    final float[] at = new float[3], turn = new float[3], about = new float[3];
    final int[] size = new int[3];
    int u, v;
    boolean turned, glow;
  }

  public final JsonObject config;
  final Box[] boxes;
  /** Head pixels per texture pixel. */
  final float unit;
  /** How far it floats up and down (pixels) and how fast it turns (degrees a second). */
  final float bob, spin;
  /** Sits on the head: a helmet pushes it outwards. Otherwise it floats and a helmet only lifts it. */
  final boolean tight;
  /** Pixels its highest corner stands above the head, floating included. */
  final float top;

  private HatModel(JsonObject o) {
    config = o;
    unit = number(o, "unit", 0.5f, 0.125f, 2);
    bob = number(o, "bob", 0, 0, 4);
    spin = number(o, "spin", 0, -720, 720);
    tight = !o.has("tight") || o.get("tight").getAsBoolean();
    JsonArray list = o.getAsJsonArray("boxes");
    if (list.size() < 1 || list.size() > MAX_BOXES) throw new IllegalArgumentException("boxes");
    boxes = new Box[list.size()];
    for (int i = 0; i < boxes.length; i++) {
      JsonObject b = list.get(i).getAsJsonObject();
      Box box = boxes[i] = new Box();
      triple(b.getAsJsonArray("at"), box.at, 40);
      JsonArray size = b.getAsJsonArray("size"), uv = b.getAsJsonArray("uv");
      for (int k = 0; k < 3; k++) {
        box.size[k] = size.get(k).getAsInt();
        if (box.size[k] < 1 || box.size[k] > 64) throw new IllegalArgumentException("size");
      }
      box.u = uv.get(0).getAsInt();
      box.v = uv.get(1).getAsInt();
      if (box.u < 0 || box.v < 0) throw new IllegalArgumentException("uv");
      box.glow = b.has("glow") && b.get("glow").getAsBoolean();
      if (b.has("turn")) {
        box.turned = true;
        triple(b.getAsJsonArray("turn"), box.turn, 360);
        triple(b.getAsJsonArray("about"), box.about, 40);
      }
    }
    final float[] high = {-8};
    Quads corners = new Quads() {
      @Override public void quad(float[] c, float nx, float ny, float nz, int u, int v, int w, int h) {
        for (int i = 1; i < 12; i += 3) high[0] = Math.min(high[0], c[i]);
      }
    };
    for (Box b : boxes) faces(b, unit, corners);
    top = -8 - high[0] + bob;
  }

  private static float number(JsonObject o, String key, float otherwise, float min, float max) {
    float n = o.has(key) ? o.get(key).getAsFloat() : otherwise;
    if (!(n >= min && n <= max)) throw new IllegalArgumentException(key);
    return n;
  }

  private static void triple(JsonArray from, float[] to, float limit) {
    for (int k = 0; k < 3; k++) {
      to[k] = from.get(k).getAsFloat();
      if (!(Math.abs(to[k]) <= limit)) throw new IllegalArgumentException("range");
    }
  }

  /** The model, or null for anything that cannot be drawn. */
  public static HatModel parse(JsonElement e) {
    if (e == null || !e.isJsonObject()) return null;
    try {
      return new HatModel(e.getAsJsonObject());
    } catch (RuntimeException bad) {
      return null;
    }
  }

  /** The texture is 64 or 128 square and holds every box. */
  public boolean valid(BufferedImage image) {
    int w = image.getWidth();
    if (w != image.getHeight() || w != 64 && w != 128) return false;
    for (Box b : boxes) if (b.u + 2 * (b.size[0] + b.size[2]) > w || b.v + b.size[1] + b.size[2] > w) return false;
    return true;
  }

  interface Quads {
    /** One face: four corners (x, y, z each) around its normal, and its texture rectangle, first corner and then downwards. */
    void quad(float[] corners, float nx, float ny, float nz, int u, int v, int w, int h);
  }

  private static final int[][] FACES = {
      // the corner at the texture's top left, the axis texture x runs along (sign), the axis texture y runs along (sign)
      {0, 0, 1, 1, -3}, {0, 1, 0, 1, 3}, {0, 0, 1, -3, 2}, {0, 0, 0, 1, 2}, {1, 0, 0, 3, 2}, {1, 0, 1, -1, 2}};
  private static final int[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}};

  void faces(Box b, float unit, Quads out) {
    int w = b.size[0], h = b.size[1], d = b.size[2];
    int[][] at = {{b.u + d, b.v, w, d}, {b.u + d + w, b.v, w, d}, {b.u, b.v + d, d, h}, {b.u + d, b.v + d, w, h},
        {b.u + d + w, b.v + d, d, h}, {b.u + 2 * d + w, b.v + d, w, h}};
    float[] p = new float[3];
    for (int f = 0; f < 6; f++) {
      float[] corners = new float[12];
      for (int i = 0; i < 4; i++) {
        boolean right = i >= 2, down = i == 1 || i == 2;
        for (int k = 0; k < 3; k++) {
          boolean far = FACES[f][k] == 1;
          if (right && Math.abs(FACES[f][3]) == k + 1) far = !far;
          if (down && Math.abs(FACES[f][4]) == k + 1) far = !far;
          p[k] = b.at[k] + (far ? b.size[k] * unit : 0);
        }
        turn(b, p, true);
        System.arraycopy(p, 0, corners, i * 3, 3);
      }
      for (int k = 0; k < 3; k++) p[k] = NORMALS[f][k];
      turn(b, p, false);
      out.quad(corners, p[0], p[1], p[2], at[f][0], at[f][1], at[f][2], at[f][3]);
    }
  }

  /** Turns a point about X, then Y, then Z, around the box's own pivot (a direction: around the origin). */
  private static void turn(Box b, float[] p, boolean point) {
    if (!b.turned) return;
    if (point) for (int k = 0; k < 3; k++) p[k] -= b.about[k];
    spin(p, 1, 2, b.turn[0]);
    spin(p, 2, 0, b.turn[1]);
    spin(p, 0, 1, b.turn[2]);
    if (point) for (int k = 0; k < 3; k++) p[k] += b.about[k];
  }

  private static void spin(float[] p, int a, int b, double degrees) {
    if (degrees == 0) return;
    float c = (float) Math.cos(Math.toRadians(degrees)), s = (float) Math.sin(Math.toRadians(degrees));
    float x = p[a], y = p[b];
    p[a] = x * c - y * s;
    p[b] = x * s + y * c;
  }

  /** A square picture of the hat on a plain head, seen from the front and a little above. */
  public BufferedImage thumbnail(final BufferedImage sheet) {
    final int[] colours = new int[SCENE * SCENE];
    final float[] depth = new float[SCENE * SCENE];
    java.util.Arrays.fill(depth, Float.MAX_VALUE);
    final int[] plain = {0};
    final boolean[] glow = {false};
    final float yaw = (float) Math.toRadians(-28), pitch = (float) Math.toRadians(16);
    final float cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw), cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch);
    final float scale = SCENE / 20f;
    Quads draw = new Quads() {
      @Override public void quad(float[] c, float nx, float ny, float nz, int u, int v, int w, int h) {
        float light = glow[0] ? 1 : 0.62f + 0.38f * Math.max(0, -ny * 0.8f - nz * 0.45f + nx * 0.25f);
        float across = Math.abs(c[9] - c[0]) + Math.abs(c[10] - c[1]) + Math.abs(c[11] - c[2]);
        float down = Math.abs(c[3] - c[0]) + Math.abs(c[4] - c[1]) + Math.abs(c[5] - c[2]);
        int nu = (int) (across * scale * 1.6f) + 1, nv = (int) (down * scale * 1.6f) + 1;
        for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) {
          float a = (i + .5f) / nu, b = (j + .5f) / nv;
          float x = c[0] + (c[9] - c[0]) * a + (c[3] - c[0]) * b;
          float y = c[1] + (c[10] - c[1]) * a + (c[4] - c[1]) * b;
          float z = c[2] + (c[11] - c[2]) * a + (c[5] - c[2]) * b;
          float px = x * cy + z * sy, pz = -x * sy + z * cy, py = y * cp - pz * sp;
          pz = y * sp + pz * cp;
          int sx = (int) (SCENE / 2f + px * scale), ys = (int) (SCENE * 0.93f + py * scale);
          if (sx < 0 || ys < 0 || sx >= SCENE || ys >= SCENE || pz >= depth[ys * SCENE + sx]) continue;
          int rgb = plain[0] != 0 ? plain[0] : sheet.getRGB(u + Math.min(w - 1, (int) (a * w)), v + Math.min(h - 1, (int) (b * h)));
          if (rgb >= 0) continue;
          depth[ys * SCENE + sx] = pz;
          colours[ys * SCENE + sx] = 0xFF000000 | (int) ((rgb >> 16 & 255) * light) << 16 | (int) ((rgb >> 8 & 255) * light) << 8 | (int) ((rgb & 255) * light);
        }
      }
    };
    Box head = new Box();
    head.at[0] = head.at[2] = -4;
    head.at[1] = -8;
    head.size[0] = head.size[1] = head.size[2] = 8;
    plain[0] = 0xFF6E6A7C;
    faces(head, 1, draw);
    plain[0] = 0;
    for (Box b : boxes) {
      glow[0] = b.glow;
      faces(b, unit, draw);
    }
    int half = SCENE / 2;
    BufferedImage out = new BufferedImage(half, half, BufferedImage.TYPE_INT_ARGB);
    for (int y = 0; y < half; y++) for (int x = 0; x < half; x++) {
      int n = 0, r = 0, g = 0, b = 0;
      for (int k = 0; k < 4; k++) {
        int c = colours[(y * 2 + k / 2) * SCENE + x * 2 + k % 2];
        if (c == 0) continue;
        n++;
        r += c >> 16 & 255;
        g += c >> 8 & 255;
        b += c & 255;
      }
      if (n > 0) out.setRGB(x, y, n * 255 / 4 << 24 | r / n << 16 | g / n << 8 | b / n);
    }
    return out;
  }
}
