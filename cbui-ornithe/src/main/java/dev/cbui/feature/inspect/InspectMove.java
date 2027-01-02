package dev.cbui.feature.inspect;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One inspect routine: a smooth curve through its keyframes (view-space blocks and degrees). The curves never swing
 * past a key, so holds stay still and quick key pairs stay crisp.
 */
public final class InspectMove {
  private static final String FILE = "/assets/cbui/inspect.txt";

  private final String name;
  private final InspectKind kind;
  private final boolean rare;
  private final float again;
  private volatile KeyData data;

  private InspectMove(String name, InspectKind kind, boolean rare, float again, KeyData data) {
    this.name = name;
    this.kind = kind;
    this.rare = rare;
    this.again = again;
    this.data = data;
  }

  public String name() {
    return name;
  }

  public InspectKind kind() {
    return kind;
  }

  public boolean rare() {
    return rare;
  }

  /** Where in the routine a restart begins, in ms. */
  public float again() {
    return again;
  }

  /** Time of the last key, in ms. */
  public float length() {
    float[] t = data.times;
    return t.length == 0 ? 0F : t[t.length - 1];
  }

  /** The ten values at {@code ms} into {@code out}: x, y, z, rx, ry, rz, hx, hy, hz, roll. Clamped outside the keys. */
  public void sample(float ms, float[] out) {
    KeyData d = data;
    float[] t = d.times;
    float[][] v = d.values;
    float[][] m = d.slopes;
    int n = t.length;
    if (n == 0) {
      for (int i = 0; i < 10; i++) out[i] = 0F;
      return;
    }
    if (ms <= t[0] || n == 1) {
      System.arraycopy(v[0], 0, out, 0, 10);
      return;
    }
    if (ms >= t[n - 1]) {
      System.arraycopy(v[n - 1], 0, out, 0, 10);
      return;
    }
    int k = 0;
    while (ms >= t[k + 1]) k++;
    float h = Math.max(1e-4F, t[k + 1] - t[k]);
    float u = (ms - t[k]) / h;
    float u2 = u * u, u3 = u2 * u, u4 = u3 * u, u5 = u4 * u;
    float a = 1 - 10 * u3 + 15 * u4 - 6 * u5;
    float b = (u - 6 * u3 + 8 * u4 - 3 * u5) * h;
    float c = 10 * u3 - 15 * u4 + 6 * u5;
    float d2 = (-4 * u3 + 7 * u4 - 3 * u5) * h;
    for (int i = 0; i < 10; i++) {
      out[i] = a * v[k][i] + b * m[k][i] + c * v[k + 1][i] + d2 * m[k + 1][i];
    }
  }

  @Override public String toString() {
    return name;
  }

  /** Every routine in file order. */
  public static List<InspectMove> all() {
    return Holder.ALL;
  }

  /** The routines of one kind in file order, the rare one included. */
  public static List<InspectMove> of(InspectKind kind) {
    if (kind == null) return Collections.emptyList();
    return Holder.BY_KIND.get(kind.ordinal());
  }

  /** The routine with this name, or null when unknown. */
  public static InspectMove named(String name) {
    if (name == null) return null;
    return Holder.BY_NAME.get(name);
  }

  /** Why the file could not be read, or null when it was fine. */
  public static Throwable failure() {
    return Holder.FAILURE;
  }

  /** Reads routines from the data file text; throws IllegalArgumentException naming the routine and the problem. */
  public static List<InspectMove> read(String text) {
    if (text == null) throw new IllegalArgumentException("text is null");
    List<InspectMove> out = new ArrayList<>();
    String currentName = null;
    InspectKind currentKind = null;
    boolean currentRare = false;
    float currentAgain = 0F;
    List<String> keys = new ArrayList<>();
    String[] lines = text.split("\\r?\\n", -1);
    for (String raw : lines) {
      String line = raw.trim();
      if (line.isEmpty() || line.startsWith("#")) continue;
      if (line.startsWith("[")) {
        if (currentName != null) {
          out.add(build(currentName, currentKind, currentRare, currentAgain, keys));
          keys.clear();
        }
        int close = line.indexOf(']');
        if (close < 0) throw new IllegalArgumentException(line + ": missing ]");
        String inside = line.substring(1, close).trim();
        int dot = inside.indexOf('.');
        if (dot <= 0 || dot == inside.length() - 1)
          throw new IllegalArgumentException(inside + ": expected kind.name");
        String kindPart = inside.substring(0, dot);
        InspectKind kind;
        try {
          kind = InspectKind.valueOf(kindPart.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
          throw new IllegalArgumentException(inside + ": unknown kind '" + kindPart + "'");
        }
        String rest = line.substring(close + 1).trim();
        boolean hasAgain = false;
        float again = 0F;
        boolean rare = false;
        if (!rest.isEmpty()) {
          for (String token : rest.split("\\s+")) {
            if ("rare".equals(token)) {
              rare = true;
            } else if (token.startsWith("again=")) {
              String value = token.substring(6);
              try {
                again = Float.parseFloat(value);
              } catch (NumberFormatException error) {
                throw new IllegalArgumentException(inside + ": bad again '" + value + "'");
              }
              if (Float.isNaN(again) || Float.isInfinite(again) || again < 0F)
                throw new IllegalArgumentException(inside + ": again must be a number >= 0");
              hasAgain = true;
            } else {
              throw new IllegalArgumentException(inside + ": bad header field '" + token + "'");
            }
          }
        }
        if (!hasAgain) throw new IllegalArgumentException(inside + ": missing again=");
        currentName = inside;
        currentKind = kind;
        currentRare = rare;
        currentAgain = again;
      } else {
        if (currentName == null) throw new IllegalArgumentException("key line before any header: " + line);
        keys.add(line);
      }
    }
    if (currentName != null) out.add(build(currentName, currentKind, currentRare, currentAgain, keys));
    return out;
  }

  private static InspectMove build(String name, InspectKind kind, boolean rare, float again, List<String> keys) {
    KeyData data;
    try {
      data = parse(String.join("\n", keys));
    } catch (IllegalArgumentException error) {
      throw new IllegalArgumentException(name + ": " + error.getMessage());
    }
    return new InspectMove(name, kind, rare, again, data);
  }

  /** Test aid: replaces a routine's keys from "ms,x,y,z,rx,ry,rz;ms,..."; returns "ok" or the error text. */
  public static String tryKeys(String name, String keys) {
    try {
      if (name == null) return "move is null";
      InspectMove target = named(name.trim());
      if (target == null) return "unknown move: " + name;
      if (keys == null) return "keys are null";
      KeyData data = parse(keys);
      target.data = data;
      return "ok";
    } catch (Throwable error) {
      return error.getMessage() == null ? error.toString() : error.getMessage();
    }
  }

  /** The slope at each key: none at a turning point, else the gentler mean of both sides. */
  private static float[][] slopes(float[] t, float[][] v) {
    int n = t.length;
    float[][] out = new float[n][10];
    if (n < 2) return out;
    for (int k = 1; k < n - 1; k++) {
      for (int i = 0; i < 10; i++) {
        float before = (v[k][i] - v[k - 1][i]) / Math.max(1e-4F, t[k] - t[k - 1]);
        float after = (v[k + 1][i] - v[k][i]) / Math.max(1e-4F, t[k + 1] - t[k]);
        out[k][i] = before * after <= 0 ? 0 : 2 * before * after / (before + after);
      }
    }
    return out;
  }

  private static KeyData parse(String text) {
    String[] raw = text.split("[;\\n\\r]+");
    List<String> entries = new ArrayList<>();
    for (String entry : raw) {
      String trimmed = entry.trim();
      if (!trimmed.isEmpty()) entries.add(trimmed);
    }
    if (entries.size() < 2) throw new IllegalArgumentException("need at least 2 keys");
    int n = entries.size();
    float[] t = new float[n];
    float[][] v = new float[n][10];
    for (int k = 0; k < n; k++) {
      String entry = entries.get(k);
      String timePart, valuesPart;
      int colon = entry.indexOf(':');
      if (colon >= 0) {
        timePart = entry.substring(0, colon).trim();
        valuesPart = entry.substring(colon + 1).trim();
      } else {
        int comma = entry.indexOf(',');
        if (comma < 0) throw new IllegalArgumentException("key " + (k + 1) + ": expected ms,values");
        timePart = entry.substring(0, comma).trim();
        valuesPart = entry.substring(comma + 1).trim();
      }
      try {
        t[k] = Float.parseFloat(timePart);
      } catch (NumberFormatException error) {
        throw new IllegalArgumentException("key " + (k + 1) + ": bad time '" + timePart + "'");
      }
      if (Float.isNaN(t[k]) || Float.isInfinite(t[k]))
        throw new IllegalArgumentException("key " + (k + 1) + ": time is not a number");
      if (k > 0 && t[k] <= t[k - 1])
        throw new IllegalArgumentException("key " + (k + 1) + ": time must increase");
      String[] parts = valuesPart.split(",");
      if (parts.length != 6 && parts.length != 10)
        throw new IllegalArgumentException("key " + (k + 1) + ": expected 6 or 10 values, got " + parts.length);
      for (int i = 0; i < parts.length; i++) {
        try {
          v[k][i] = Float.parseFloat(parts[i].trim());
        } catch (NumberFormatException error) {
          throw new IllegalArgumentException("key " + (k + 1) + ": bad value '" + parts[i] + "'");
        }
        if (Float.isNaN(v[k][i]) || Float.isInfinite(v[k][i]))
          throw new IllegalArgumentException("key " + (k + 1) + ": value is not a number");
      }
    }
    return new KeyData(t, v, slopes(t, v));
  }

  private static List<InspectMove> load() throws Exception {
    InputStream in = InspectMove.class.getResourceAsStream(FILE);
    if (in == null) throw new IllegalStateException("missing " + FILE);
    try {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int read;
      while ((read = in.read(buffer)) >= 0) bytes.write(buffer, 0, read);
      return read(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
    } finally {
      in.close();
    }
  }

  private static final class Holder {
    static final List<InspectMove> ALL;
    static final Map<String, InspectMove> BY_NAME;
    static final List<List<InspectMove>> BY_KIND;
    static final Throwable FAILURE;

    static {
      List<InspectMove> loaded;
      Throwable failure = null;
      try {
        loaded = load();
      } catch (Throwable error) {
        loaded = Collections.emptyList();
        failure = error;
      }
      ALL = Collections.unmodifiableList(loaded);
      FAILURE = failure;
      Map<String, InspectMove> byName = new HashMap<>();
      List<List<InspectMove>> byKind = new ArrayList<>();
      for (InspectKind kind : InspectKind.values()) byKind.add(new ArrayList<InspectMove>());
      for (InspectMove move : loaded) {
        byName.put(move.name(), move);
        byKind.get(move.kind().ordinal()).add(move);
      }
      BY_NAME = Collections.unmodifiableMap(byName);
      List<List<InspectMove>> frozen = new ArrayList<>();
      for (List<InspectMove> list : byKind) frozen.add(Collections.unmodifiableList(list));
      BY_KIND = Collections.unmodifiableList(frozen);
    }
  }

  private static final class KeyData {
    final float[] times;
    final float[][] values;
    final float[][] slopes;

    KeyData(float[] times, float[][] values, float[][] slopes) {
      this.times = times;
      this.values = values;
      this.slopes = slopes;
    }
  }
}
