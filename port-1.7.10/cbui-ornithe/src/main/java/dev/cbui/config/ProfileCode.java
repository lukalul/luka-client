package dev.cbui.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * A profile as a line of text to paste into a chat: the cards that are on, their place on the HUD and the settings that
 * differ from luka's own. What a person typed for themselves (macros, names, messages), keys and the options that depend
 * on the PC are neither written into a code nor taken from one.
 */
public final class ProfileCode {
  private ProfileCode() {}

  /** Letters, digits, + and / only behind it: a chat's bold and italic marks would eat characters. */
  private static final Pattern CODE = Pattern.compile("luka-profile-([A-Za-z0-9+/]{8,})");
  /** A HUD preset: the same, of the boxes on the HUD only. */
  private static final Pattern HUD_CODE = Pattern.compile("luka-hud-([A-Za-z0-9+/]{8,})");
  private static final int MAX_CODE = 200_000, MAX_JSON = 2_000_000;
  /** What fits into one Discord message. */
  public static final int ONE_MESSAGE = 2000;

  /** Cards that belong to the person or their PC: a code leaves them as they are. */
  private static final Set<String> OWN = new HashSet<>(Arrays.asList("Chat Macros", "Nick Hider", "Luka Online", "Discord Status",
      "FPS Profiler", "CrashPatch", "Render Scale", "Instant Replay", "Pack Maker", "Schematics", "Snap Tap"));
  /** The text settings that are only a look. */
  private static final Set<String> LOOK_TEXT = new HashSet<>(Arrays.asList("Custom keys", "Extra keys", "Format", "Other items"));
  /** The options that are only a look. */
  private static final String[] LOOK_OPTIONS = {"textShadow", "uiFont", "clearGlass"};

  private static boolean shared(AbstractHudModule card) {
    return !OWN.contains(card.name()) && !"HCF".equals(dev.cbui.gui.onyx.OnyxModMenu.categoryOf(card));
  }

  private static boolean shared(Setting<?> s) {
    if (s instanceof Setting.Key || s instanceof Setting.Toggle && ((Setting.Toggle) s).button() != null) return false;
    if (dev.cbui.feature.skyshader.SkyShaderModule.PICTURE_FILE.equals(s.name())) return false;
    return !(s instanceof Setting.Text) || LOOK_TEXT.contains(s.name()) || s.name().endsWith("canvas drawing");
  }

  /** The code of a saved profile ({@code root}: its file, or a snapshot). */
  public static String write(String name, JsonObject root, List<AbstractHudModule> cards) throws IOException {
    JsonObject out = new JsonObject(), options = new JsonObject(), on = new JsonObject();
    out.addProperty("n", name);
    JsonElement saved = root.get("options");
    if (saved != null && saved.isJsonObject())
      for (String key : LOOK_OPTIONS) if (saved.getAsJsonObject().has(key)) options.add(key, saved.getAsJsonObject().get(key));
    out.add("o", options);
    JsonObject modules = root.getAsJsonObject("modules");
    if (modules == null) throw new IOException("That profile is empty");
    CardRenames.moveCards(modules);
    for (AbstractHudModule card : cards) {
      JsonObject data = modules.getAsJsonObject(card.name());
      if (data == null || !shared(card) || !data.has("enabled") || !data.get("enabled").getAsBoolean()) continue;
      JsonObject c = new JsonObject();
      for (String key : new String[] {"hudVisible", "anchor", "x", "y", "scale"}) {
        if (!data.has(key) || !card.hasHud()) continue;
        JsonPrimitive v = data.getAsJsonPrimitive(key);
        if (key.equals("hudVisible") && v.getAsBoolean() || key.equals("scale") && v.getAsFloat() == 1) continue;
        c.add(key, v.isNumber() ? new JsonPrimitive(Math.round(v.getAsDouble() * 100) / 100.0) : v);
      }
      JsonObject settings = data.getAsJsonObject("settings"), changed = new JsonObject();
      if (settings != null)
        for (Setting<?> s : card.settings()) if (shared(s) && settings.has(s.name()) && !same(settings.get(s.name()), s.defaultValue())) changed.add(s.name(), settings.get(s.name()));
      if (!changed.entrySet().isEmpty()) c.add("s", changed);
      on.add(card.name(), c);
    }
    out.add("m", on);
    return "luka-profile-" + zip(out);
  }

  /** The code of a HUD preset: {@code cards} are the HUD's, {@code menus} the menus' colours. */
  static String writeHud(String name, JsonObject root, List<AbstractHudModule> cards, JsonObject menus) throws IOException {
    try {
      JsonObject out = unzip(write(name, root, cards).substring("luka-profile-".length()));
      if (menus != null) out.add("t", menus);
      return "luka-hud-" + zip(out);
    } catch (DataFormatException own) {
      throw new IOException(own);
    }
  }

  private static boolean same(JsonElement saved, Object luka) {
    try {
      if (luka instanceof Boolean) return saved.getAsBoolean() == (Boolean) luka;
      if (luka instanceof Float) return Math.abs(saved.getAsFloat() - (Float) luka) < 1e-5f;
      if (luka instanceof Integer) return saved.getAsInt() == (Integer) luka;
      return saved.getAsString().equals(String.valueOf(luka));
    } catch (RuntimeException otherKind) {
      return true;
    }
  }

  /** Whether {@code text} has a code in it. */
  public static boolean in(String text) {
    return text != null && text.length() < MAX_CODE && CODE.matcher(text).find();
  }

  public static boolean hudIn(String text) {
    return text != null && text.length() < MAX_CODE && HUD_CODE.matcher(text).find();
  }

  static JsonObject readHud(String text) throws IOException {
    if (!hudIn(text) && in(text)) throw new IOException("That is a code of a whole profile. Import it under Profiles");
    return read(text, HUD_CODE, "There is no HUD preset code on the clipboard");
  }

  /** The code in {@code text}, which may stand in the middle of a message. */
  public static JsonObject read(String text) throws IOException {
    if (!in(text) && hudIn(text)) throw new IOException("That is a code of a HUD preset. Import it under HUD presets");
    return read(text, CODE, "There is no profile code on the clipboard");
  }

  private static JsonObject read(String text, Pattern kind, String none) throws IOException {
    Matcher m = text == null || text.length() > MAX_CODE ? null : kind.matcher(text);
    if (m == null || !m.find()) throw new IOException(none);
    try {
      JsonObject code = new JsonParser().parse(new String(unpack(Base64.getDecoder().decode(m.group(1))), StandardCharsets.UTF_8)).getAsJsonObject();
      code.getAsJsonObject("m").entrySet();
      return code;
    } catch (RuntimeException | DataFormatException | StackOverflowError cut) {
      throw new IOException("That code is not complete. Copy all of it");
    }
  }

  /** The name a code carries, made fit for a file. */
  public static String name(JsonObject code) {
    String name = "";
    try {
      name = code.get("n").getAsString();
    } catch (RuntimeException none) {
      // named below
    }
    name = name.replaceAll("[^a-zA-Z0-9 _\\-\\[\\]]", " ").replaceAll(" +", " ").trim();
    if (name.length() > 34) name = name.substring(0, 34).trim();
    try {
      ProfileFiles.ensureName(name);
    } catch (IllegalArgumentException unfit) {
      name = ("Shared " + name).trim();
    }
    return name.equalsIgnoreCase("Default") ? "Shared profile" : name;
  }

  /**
   * The whole profile: {@code mine} (a snapshot of the settings as they are) with every shared card set to what the code
   * says, or off and as luka ships it when the code does not name it.
   */
  public static JsonObject profile(JsonObject code, JsonObject mine, List<AbstractHudModule> cards) {
    JsonObject on = code.getAsJsonObject("m"), modules = mine.getAsJsonObject("modules");
    CardRenames.moveCards(on);
    if (code.has("o") && code.get("o").isJsonObject())
      for (String key : LOOK_OPTIONS) if (fits(code.getAsJsonObject("o").get(key), mine.getAsJsonObject("options").get(key))) mine.getAsJsonObject("options").add(key, code.getAsJsonObject("o").get(key));
    for (AbstractHudModule card : cards) {
      JsonObject data = modules.getAsJsonObject(card.name());
      if (data == null || !shared(card)) continue;
      JsonObject c = on.has(card.name()) && on.get(card.name()).isJsonObject() ? on.getAsJsonObject(card.name()) : null;
      data.addProperty("enabled", c != null);
      if (c != null && card.hasHud()) {
        data.addProperty("hudVisible", true);
        data.addProperty("scale", 1f);
        for (String key : new String[] {"hudVisible", "anchor", "x", "y", "scale"}) if (c.has(key) && fits(c.get(key), data.get(key))) data.add(key, c.get(key));
      }
      JsonObject settings = data.getAsJsonObject("settings");
      JsonObject changed = c != null && c.has("s") && c.get("s").isJsonObject() ? c.getAsJsonObject("s") : new JsonObject();
      for (Setting<?> s : card.settings()) {
        if (!shared(s) || !settings.has(s.name())) continue;
        Object luka = s.defaultValue();
        if (changed.has(s.name()) && fits(changed.get(s.name()), settings.get(s.name()))) settings.add(s.name(), changed.get(s.name()));
        else if (luka instanceof Boolean) settings.addProperty(s.name(), (Boolean) luka);
        else if (luka instanceof Number) settings.addProperty(s.name(), (Number) luka);
        else if (luka instanceof String) settings.addProperty(s.name(), (String) luka);
      }
    }
    return mine;
  }

  /** A value of the same kind as the one luka has there; numbers no setting could mean are left out. */
  private static boolean fits(JsonElement value, JsonElement now) {
    if (value == null || now == null || !value.isJsonPrimitive() || !now.isJsonPrimitive()) return false;
    JsonPrimitive v = value.getAsJsonPrimitive(), n = now.getAsJsonPrimitive();
    if (n.isNumber()) return v.isNumber() && Math.abs(v.getAsDouble()) <= 0xFFFFFFFFL;
    return n.isBoolean() ? v.isBoolean() : v.isString();
  }

  /** Any small object as letters and digits, for codes of one card. */
  public static String zip(JsonObject what) {
    return Base64.getEncoder().withoutPadding().encodeToString(pack(what.toString().getBytes(StandardCharsets.UTF_8)));
  }

  public static JsonObject unzip(String code) throws IOException, DataFormatException {
    return new JsonParser().parse(new String(unpack(Base64.getDecoder().decode(code)), StandardCharsets.UTF_8)).getAsJsonObject();
  }

  private static byte[] pack(byte[] json) {
    Deflater d = new Deflater(9);
    d.setDictionary(WORDS);
    d.setInput(json);
    d.finish();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] part = new byte[4096];
    while (!d.finished()) out.write(part, 0, d.deflate(part));
    d.end();
    return out.toByteArray();
  }

  private static byte[] unpack(byte[] packed) throws DataFormatException, IOException {
    Inflater i = new Inflater();
    try {
      i.setInput(packed);
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] part = new byte[4096];
      while (!i.finished()) {
        int n = i.inflate(part);
        if (n == 0) {
          if (i.needsDictionary()) i.setDictionary(WORDS);
          else if (i.needsInput()) throw new DataFormatException("cut off");
        }
        out.write(part, 0, n);
        if (out.size() > MAX_JSON) throw new IOException("That code is too big");
      }
      return out.toByteArray();
    } finally {
      i.end();
    }
  }

  /** Words most codes have, so they need not be spelled out. Never change this: every code made so far needs it. */
  private static final byte[] WORDS = (""
      + "Techniques\",\"Kill Effects\",\"Session\",\"Now Playing\",\"Hypixel Notifications\",\"Bed Wars Stats\",\"Build Height\",\"Be"
      + "d Wars HUD\",\"Hypixel Utilities\",\"Screen Tweaks\",\"Colour Correction\",\"Snaplook\",\"Hide Blocks\",\"Team Pings\",\"Tab"
      + " List\",\"Chat\",\"Fullbright\",\"Auto Reconnect\",\"Zoom\",\"Containers\",\"Auto Center Inventory\",\"Confirm Disconnect\",\""
      + "Motion Blur\",\"Combat 1.7 Feel\",\"Cooldowns\",\"Colored Fire\",\"Server TNT Timer\",\"Titles\",\"Boss Bars\",\"Notificatio"
      + "ns\",\"World Border\",\"Beams\",\"Holograms\",\"Team View\",\"Waypoints\",\"Staff nametags (server)\",\"Nametags (server)\",\""
      + "Server features\",\"Screenshot Message Enhancer\",\"Raw Input\",\"No Glint\",\"Old Animations\",\"Build Guide\",\"Crosshai"
      + "r\",\"Hitboxes\",\"Nametags\",\"TNTCountdown\",\"Sounds\",\"SoundTweaks\",\"Fog Control\",\"Custom Weather\",\"Time Changer\",\""
      + "Build Guides\",\"Block Break Progress\",\"Block Borders\",\"Block Overlay\",\"Numerical Enchantments\",\"Item Customizer"
      + "\",\"Dropped Item Tweaks\",\"1.7 Glint\",\"Particles\",\"Overlay Tweaks\",\"Render Tweaks\",\"Shader Sky\",\"Smooth Skies\",\""
      + "DamageTint\",\"Camera\",\"BetterHurtCam\",\"Scroll Tweaks\",\"FOVChanger\",\"Emotes\",\"Freelook\",\"Saturation\",\"Inventory\""
      + ",\"Stopwatch\",\"Speed\",\"Paper Doll\",\"Alerts\",\"Team HUD\",\"Menu Blur\",\"Boss bar\",\"Scoreboard\",\"Jump Reset\",\"Reach\""
      + ",\"Combo\",\"Ping\",\"Item counter\",\"Potion counter\",\"Toggle sprint\",\"Potion status\",\"Armour status\",\"Coordinates\","
      + "\"FPS\",\"CPS\",\"Mouse Movement\",\"Keystrokes\",\"Hide when\",\"Show label\",\"Format\",\"Brackets\",\"Layout\",\"Key behaviour"
      + "\",\"Hold to show\",\"Chroma text\":true,\"Chroma speed\":\"Chroma border\":true,\"Minecraft font\":true,\"Padding\":\"Corne"
      + "r radius\":0.0,\"Border color\":-16777216,\"Border\":true,\"Text color\":-1,\"Background color\":-1879048192,\"Backgroun"
      + "d\":false,\"Text shadow\":true}},{\"anchor\":\"CENTER_LEFT\",\"anchor\":\"CENTER_RIGHT\",\"anchor\":\"BOTTOM_LEFT\",\"anchor\":"
      + "\"BOTTOM_CENTER\",\"anchor\":\"BOTTOM_RIGHT\",\"anchor\":\"TOP_CENTER\",\"anchor\":\"TOP_RIGHT\",\"hudVisible\":false,\"anchor\""
      + ":\"TOP_LEFT\",\"x\":1.0,\"y\":1.0,\"scale\":1.0,\"s\":{\"{\"n\":\"\",\"o\":{\"textShadow\":true,\"uiFont\":0,\"clearGlass\":0},\"m\":{\"").getBytes(StandardCharsets.US_ASCII);
}
