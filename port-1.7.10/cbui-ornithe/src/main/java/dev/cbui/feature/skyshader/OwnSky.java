package dev.cbui.feature.skyshader;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.cbui.config.ProfileCode;
import dev.cbui.feature.shotchat.ShotDesktop;
import dev.cbui.hud.Setting;
import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.fabricmc.loader.api.FabricLoader;

/** What a player makes for the Sky Shader card: the folder with own pictures, codes to send a sky, and a sky by chance. */
final class OwnSky {
  static final String NO_PICTURE = "None yet";
  private static final String CODE = "luka-sky-";

  private OwnSky() {}

  private static File folder() {
    File folder = FabricLoader.getInstance().getGameDir().resolve("luka").resolve("skies").toFile();
    if (!folder.isDirectory()) folder.mkdirs();
    return folder;
  }

  /** The pictures in the folder, the newest first; one entry that says so when there is none. */
  static String[] pictures() {
    File[] files = folder().listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpg|jpeg)"));
    if (files == null || files.length == 0) return new String[] {NO_PICTURE};
    Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
    String[] names = new String[Math.min(200, files.length)];
    for (int i = 0; i < names.length; i++) names[i] = files[i].getName();
    return names;
  }

  static String path(String name) {
    return NO_PICTURE.equals(name) ? "" : new File(folder(), name).getAbsolutePath();
  }

  static void openFolder() {
    File folder = folder();
    Thread opener = new Thread(() -> {
      try {
        ShotDesktop.open(folder);
      } catch (Throwable error) {
        dev.cbui.Cbui.reportOnce("sky folder", error);
      }
    }, "luka sky folder");
    opener.setDaemon(true);
    opener.start();
  }

  /** The look of the sky as text to send: every setting in {@code look} that is not as luka ships it. */
  static String write(List<Setting<?>> look) throws IOException {
    JsonObject out = new JsonObject();
    for (Setting<?> s : look) {
      Object now = s.get();
      if (now.equals(s.defaultValue())) continue;
      if (now instanceof Boolean) out.addProperty(s.name(), (Boolean) now);
      else if (now instanceof Number) out.addProperty(s.name(), (Number) now);
      else out.addProperty(s.name(), String.valueOf(now));
    }
    return CODE + ProfileCode.zip(out);
  }

  /** Sets the look to what a code says; false when there is no whole code in {@code text}. */
  static boolean read(String text, List<Setting<?>> look) {
    int at = text == null || text.length() > 20_000 ? -1 : text.indexOf(CODE);
    if (at < 0) return false;
    int from = at + CODE.length(), to = from;
    while (to < text.length() && (Character.isLetterOrDigit(text.charAt(to)) || text.charAt(to) == '+' || text.charAt(to) == '/')) to++;
    JsonObject code;
    try {
      code = ProfileCode.unzip(text.substring(from, to));
    } catch (Exception cut) {
      return false;
    }
    for (Setting<?> s : look) s.reset();
    for (Map.Entry<String, JsonElement> e : code.entrySet())
      for (Setting<?> s : look) if (s.name().equals(e.getKey())) put(s, e.getValue());
    return true;
  }

  private static void put(Setting<?> s, JsonElement value) {
    try {
      if (s instanceof Setting.Slider) {
        float v = value.getAsFloat();
        if (!Float.isNaN(v)) ((Setting.Slider) s).set(v);
      } else if (s instanceof Setting.Color) ((Setting.Color) s).set(value.getAsInt() | 0xFF000000);
      else if (s instanceof Setting.Toggle) ((Setting.Toggle) s).set(value.getAsBoolean());
      else if (s instanceof Setting.Choice) ((Setting.Choice) s).set(value.getAsString());
    } catch (RuntimeException otherKind) {
      // that one stays as luka ships it
    }
  }

  /** Colours that go together and a random share of each part, in the order of {@link SkyShaderModule}'s own rows. */
  static void surprise(List<Setting.Color> colours, List<Setting.Slider> parts) {
    Random r = new Random();
    float hue = r.nextFloat(), step = (r.nextBoolean() ? 1 : -1) * (0.08f + 0.27f * r.nextFloat());
    boolean day = r.nextInt(4) == 0;
    float[][] hsb = {
        {hue, 0.55f + 0.3f * r.nextFloat(), day ? 0.75f : 0.04f + 0.16f * r.nextFloat()}, {hue + step * 0.5f, 0.45f + 0.4f * r.nextFloat(), day ? 0.95f : 0.12f + 0.3f * r.nextFloat()},
        {hue + step, day ? 0.1f : 0.5f + 0.4f * r.nextFloat(), 1}, {hue + step * 2, day ? 0.2f : 0.5f + 0.4f * r.nextFloat(), 1},
        {hue + step, 0.7f, 1}, {hue + step * 2, 0.7f, 1}, {hue - step, 0.25f, 1}, {hue + step * 1.5f, 0.6f, 1}};
    for (int i = 0; i < hsb.length; i++) colours.get(i).set(Color.HSBtoRGB(hsb[i][0], hsb[i][1], hsb[i][2]));
    int main = r.nextInt(3);
    int[] share = {main == 0 || r.nextBoolean() ? 30 + r.nextInt(56) : 0, r.nextInt(101), 15 + r.nextInt(86), r.nextInt(81),
        main == 1 || !day && r.nextInt(3) == 0 ? 40 + r.nextInt(61) : 0, main == 2 || !day && r.nextInt(3) == 0 ? 50 + r.nextInt(51) : 0, r.nextInt(101), r.nextInt(81)};
    for (int i = 0; i < share.length; i++) parts.get(i).slide(share[i]);
  }
}
