package dev.cbui.feature.emotes;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One animation: a smooth curve per body part through its keyframes (assets/cbui/emotes.json). Angles in degrees, moves
 * in model pixels. The curves never swing past a key, so holds stay still and quick key pairs stay crisp.
 */
public final class Emote {
  public static final int HEAD = 0, BODY = 1, RIGHT_ARM = 2, LEFT_ARM = 3, RIGHT_LEG = 4, LEFT_LEG = 5, ROOT = 6, PARTS = 7;
  private static final String[] NAMES = {"head", "body", "ra", "la", "rl", "ll", "root"};

  public final String id, name;
  /** Seconds. */
  public final float length;
  public final boolean loop;
  /** Goes on while the player walks, runs or jumps: only the upper body plays it then. */
  public final boolean walk;
  /** Per part: the key times, and [key][value]; null for a part that does not move. */
  private final float[][] times = new float[PARTS][];
  private final float[][][] values = new float[PARTS][][];
  private final float[][][] slopes = new float[PARTS][][];

  Emote(JsonObject o) {
    id = o.get("id").getAsString();
    name = o.get("name").getAsString();
    length = Math.max(0.1f, o.get("length").getAsFloat());
    loop = o.has("loop") && o.get("loop").getAsBoolean();
    walk = o.has("walk") && o.get("walk").getAsBoolean();
    JsonObject keys = o.getAsJsonObject("keys");
    for (int p = 0; p < PARTS; p++) {
      JsonElement e = keys.get(NAMES[p]);
      if (e == null || e.getAsJsonArray().size() == 0) continue;
      JsonArray list = e.getAsJsonArray();
      int n = list.size(), width = p == ROOT ? 6 : 3;
      float[] t = new float[n];
      float[][] v = new float[n][width];
      for (int k = 0; k < n; k++) {
        JsonArray key = list.get(k).getAsJsonArray();
        t[k] = key.get(0).getAsFloat();
        for (int c = 0; c < width; c++) v[k][c] = key.get(c + 1).getAsFloat();
      }
      times[p] = t;
      values[p] = v;
      slopes[p] = slopes(t, v, width, loop);
    }
  }

  public boolean moves(int part) {
    return times[part] != null;
  }

  /** How far (blocks) a figure sitting or lying on the floor must be raised to stand in the middle of a picture. */
  float lift() {
    if (values[ROOT] == null) return 0;
    float[] first = values[ROOT][0];
    return Math.abs(first[3]) > 45 ? 0.65f : Math.max(0, -first[1]) / 32;
  }

  /** The slope at each key: none at a turning point, else the gentler mean of both sides. */
  private static float[][] slopes(float[] t, float[][] v, int width, boolean loop) {
    int n = t.length;
    float[][] out = new float[n][width];
    if (n < 2) return out;
    for (int k = 0; k < n; k++) {
      boolean first = k == 0, last = k == n - 1;
      if ((first || last) && !loop) continue;
      int a = first ? n - 2 : k - 1, b = first ? n - 1 : k, c = last ? 0 : k, d = last ? 1 : k + 1;
      for (int i = 0; i < width; i++) {
        float before = (v[b][i] - v[a][i]) / Math.max(1e-4f, t[b] - t[a]), after = (v[d][i] - v[c][i]) / Math.max(1e-4f, t[d] - t[c]);
        out[k][i] = before * after <= 0 ? 0 : 2 * before * after / (before + after);
      }
    }
    return out;
  }

  /** The part's values at {@code time} seconds into {@code out}. */
  public void sample(int part, float time, float[] out) {
    float[] t = times[part];
    float[][] v = values[part];
    int n = t.length;
    if (loop) time %= length;
    if (time <= t[0] || n == 1) { System.arraycopy(v[0], 0, out, 0, v[0].length); return; }
    if (time >= t[n - 1]) { System.arraycopy(v[n - 1], 0, out, 0, v[0].length); return; }
    int k = 0;
    while (time >= t[k + 1]) k++;
    float h = Math.max(1e-4f, t[k + 1] - t[k]), u = (time - t[k]) / h, u2 = u * u, u3 = u2 * u;
    float a = 2 * u3 - 3 * u2 + 1, b = (u3 - 2 * u2 + u) * h, c = -2 * u3 + 3 * u2, d = (u3 - u2) * h;
    float[][] m = slopes[part];
    for (int i = 0; i < v[0].length; i++) out[i] = a * v[k][i] + b * m[k][i] + c * v[k + 1][i] + d * m[k + 1][i];
  }
}
