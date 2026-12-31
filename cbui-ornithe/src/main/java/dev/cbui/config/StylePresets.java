package dev.cbui.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.GlobalStyle;
import dev.cbui.hud.Setting;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * HUD presets: which boxes are on the HUD, where they stand, how big they are and how they look, with the text shadow and the
 * menus' colours; one JSON file each in {@code config/cbui/style-presets/} (next to the profiles). A preset from before holds
 * only the look every box shares ({@link GlobalStyle}) and changes nothing else. The preset put on or saved last is kept in
 * {@code active.txt} in the same folder. Dark and Light are written the first time the folder is made.
 */
public final class StylePresets {
  /** The client-wide shadow switch shown on the STYLE tab; also every module's own "Text shadow". */
  public static final String TEXT_SHADOW = "Text shadow";
  private static ProfileFiles files;
  private static String active = "";

  private StylePresets() {}

  private static synchronized ProfileFiles files() {
    if (files != null) return files;
    File dir = new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/style-presets");
    files = new ProfileFiles(dir, "Preset");
    if (!dir.isDirectory()) {
      try {
        files.save("Dark", dark());
        files.save("Light", light());
      } catch (IOException error) {
        Cbui.reportOnce("style presets: defaults", error);
      }
    }
    try {
      File marker = activeFile();
      if (marker.isFile()) active = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim();
    } catch (IOException error) {
      Cbui.reportOnce("style presets: active", error);
    }
    return files;
  }

  private static File activeFile() {
    return new File(files.directory(), "active.txt");
  }

  public static List<String> list() {
    try {
      return files().list();
    } catch (Throwable error) {
      Cbui.reportOnce("style presets: list", error);
      return Collections.emptyList();
    }
  }

  /** The preset last applied or saved, or "" when none. */
  public static String active() {
    files();
    return active;
  }

  private static void active(String name) {
    active = name == null ? "" : name;
    try {
      ProfileFiles f = files();
      File dir = f.directory();
      if (!dir.isDirectory() && !dir.mkdirs()) return;
      Files.write(activeFile().toPath(), active.getBytes(StandardCharsets.UTF_8));
    } catch (Throwable error) {
      Cbui.reportOnce("style presets: active", error);
    }
  }

  /** Saves the current look as a new preset and marks it active. */
  public static void create(String name, List<AbstractHudModule> modules) throws IOException {
    files().create(name, snapshot(modules));
    active(name);
  }

  /** Writes the HUD of now into a preset that exists. */
  public static void update(String name, List<AbstractHudModule> modules) throws IOException {
    files().save(name, snapshot(modules));
    active(name);
  }

  // ---- the boxes ----

  /** The menus' colours a preset carries (kept in onyx.json). */
  private static final String[] MENUS = {"menuTheme", "menuLook", "menuOwnAccent", "menuAccent", "menuOpacity", "menuRadius"};
  private static JsonObject before;
  private static String beforeName = "";
  /** The shared look settings of cards without a box (Chat), which a plain style changes too: {setting, value}. */
  private static final List<Object[]> beforeLooks = new java.util.ArrayList<>();

  private static void looks(List<AbstractHudModule> modules) {
    beforeLooks.clear();
    for (Setting<?> global : GlobalStyle.build(modules))
      for (AbstractHudModule m : modules)
        if (!m.hasHud()) for (Setting<?> s : m.settings()) if (s.name().equals(global.name())) beforeLooks.add(new Object[] {s, s.get()});
  }

  private static List<AbstractHudModule> boxes(List<AbstractHudModule> modules) {
    List<AbstractHudModule> out = new java.util.ArrayList<>();
    for (AbstractHudModule m : modules) if (m.hasHud()) out.add(m);
    return out;
  }

  private static JsonObject all() {
    return Cbui.config().snapshot(Cbui.hud());
  }

  /** Takes the boxes of a preset over into the settings as they are; keys stay the player's own. */
  private static void put(JsonObject hud, List<AbstractHudModule> modules) {
    JsonObject mine = all(), cards = mine.getAsJsonObject("modules");
    CardRenames.moveCards(hud);
    for (AbstractHudModule box : boxes(modules)) {
      JsonObject from = hud.has(box.name()) && hud.get(box.name()).isJsonObject() ? hud.getAsJsonObject(box.name()) : null;
      JsonObject to = cards.getAsJsonObject(box.name());
      if (from == null || to == null) continue;
      for (String key : new String[] {"enabled", "hudVisible", "anchor", "x", "y", "scale"}) if (from.has(key)) to.add(key, from.get(key));
      JsonObject saved = from.has("settings") && from.get("settings").isJsonObject() ? from.getAsJsonObject("settings") : null, now = to.getAsJsonObject("settings");
      if (saved == null || now == null) continue;
      for (Setting<?> s : box.settings()) if (!(s instanceof Setting.Key) && saved.has(s.name())) now.add(s.name(), saved.get(s.name()));
    }
    Cbui.config().apply(Cbui.hud(), mine);
  }

  private static JsonObject menus() {
    JsonObject out = new JsonObject();
    for (String key : MENUS) {
      String value = dev.cbui.gui.onyx.OnyxOptions.text(key, "");
      if (!value.isEmpty()) out.addProperty(key, value);
    }
    return out;
  }

  /** The menus' colours of a preset; what it does not name goes back to luka's own. */
  private static void menus(JsonObject from) {
    String[] own = {"luka", dev.cbui.gui.onyx.Onyx.LOOK, "false", String.format("#%08X", dev.cbui.gui.onyx.Onyx.DEFAULT_ACCENT), "100", String.valueOf(Math.round(dev.cbui.gui.onyx.Onyx.RADIUS))};
    for (int i = 0; i < MENUS.length; i++) {
      String value = own[i];
      try {
        if (from.has(MENUS[i])) value = from.get(MENUS[i]).getAsString();
      } catch (RuntimeException badValue) {
        // a hand-edited file: luka's own
      }
      if (value.length() > 24) value = own[i];
      if (!value.equals(dev.cbui.gui.onyx.OnyxOptions.text(MENUS[i], own[i]))) dev.cbui.gui.onyx.OnyxOptions.set(MENUS[i], value);
    }
  }

  /** Whether there is a HUD to go back to from the preset put on last. */
  public static boolean canUndo() {
    return before != null;
  }

  @SuppressWarnings("unchecked")
  public static void undo(List<AbstractHudModule> modules) {
    JsonObject was = before;
    before = null;
    if (was == null) return;
    apply(was, modules);
    for (Object[] look : beforeLooks) ((Setting<Object>) look[0]).set(look[1]);
    beforeLooks.clear();
    active(beforeName);
  }

  /** The preset as a line of text for a friend. */
  public static String code(String name, List<AbstractHudModule> modules) throws IOException {
    JsonObject root = files().load(name);
    if (root == null) throw new IOException("Not a preset: " + name);
    JsonObject whole = all();
    if (root.has("hud")) {
      whole.add("modules", root.getAsJsonObject("hud"));
      shadowInto(whole, root);
    } else { // one from before: the look on the boxes of now
      JsonObject now = snapshot(modules);
      try {
        apply(root, modules);
        whole = all();
      } finally {
        apply(now, modules);
      }
    }
    return ProfileCode.writeHud(name, whole, boxes(modules), root.has("menus") ? root.getAsJsonObject("menus") : null);
  }

  private static void shadowInto(JsonObject whole, JsonObject root) {
    JsonObject style = root.getAsJsonObject("style"), options = whole.getAsJsonObject("options");
    if (style != null && options != null && style.has(TEXT_SHADOW) && options.has("textShadow")) options.add("textShadow", style.get(TEXT_SHADOW));
  }

  /** Makes a preset of the code in {@code text}; returns its name. */
  public static String add(String text, List<AbstractHudModule> modules) throws IOException {
    JsonObject code = ProfileCode.readHud(text);
    String clean = ProfileCode.name(code), name = clean;
    for (int n = 2; files().existing(name) != null; n++) name = clean + " " + n;
    JsonObject mine = ProfileCode.profile(code, all(), boxes(modules)), root = new JsonObject(), style = new JsonObject();
    root.addProperty("version", 2);
    JsonObject options = mine.getAsJsonObject("options");
    if (options != null && options.has("textShadow")) style.add(TEXT_SHADOW, options.get("textShadow"));
    root.add("style", style);
    root.add("hud", only(mine.getAsJsonObject("modules"), modules));
    if (code.has("t") && code.get("t").isJsonObject()) root.add("menus", code.getAsJsonObject("t"));
    files().create(name, root);
    return name;
  }

  private static JsonObject only(JsonObject cards, List<AbstractHudModule> modules) {
    JsonObject out = new JsonObject();
    for (AbstractHudModule box : boxes(modules)) if (cards.has(box.name())) out.add(box.name(), cards.get(box.name()));
    return out;
  }

  public static void rename(String from, String to) throws IOException {
    files().rename(from, to);
    if (from.equals(active)) active(to);
  }

  public static void delete(String name) throws IOException {
    files().delete(name);
    if (name.equals(active)) active("");
  }

  /** Writes a preset's values to every HUD module (and the text shadow switch) and marks it active. */
  public static void apply(String name, List<AbstractHudModule> modules) throws IOException {
    JsonObject root = files().load(name);
    if (root == null || root.getAsJsonObject("style") == null) throw new IOException("Not a preset: " + name);
    before = snapshot(modules);
    looks(modules);
    beforeName = active();
    apply(root, modules);
    active(name);
  }

  private static void apply(JsonObject root, List<AbstractHudModule> modules) {
    JsonObject values = root.getAsJsonObject("style");
    if (root.has("hud")) {
      put(root.getAsJsonObject("hud"), modules);
      if (root.has("menus")) menus(root.getAsJsonObject("menus"));
      if (values.has(TEXT_SHADOW)) GlobalOptions.textShadow = !"false".equals(values.get(TEXT_SHADOW).getAsString());
      return;
    }
    for (Setting<?> global : GlobalStyle.build(modules)) {
      if (!values.has(global.name())) continue;
      if (read(global, values.get(global.name()))) GlobalStyle.apply(global, modules);
    }
    if (values.has(TEXT_SHADOW))
      try {
        textShadow(values.get(TEXT_SHADOW).getAsBoolean(), modules);
      } catch (RuntimeException badValue) {
        // a hand-edited file: keep the current shadow
      }
  }

  /** The STYLE tab's text shadow row: the client-wide switch plus every module's own shadow. */
  public static void textShadow(boolean on, List<AbstractHudModule> modules) {
    GlobalOptions.textShadow = on;
    for (AbstractHudModule m : modules)
      for (Setting<?> s : m.settings())
        if (s instanceof Setting.Toggle && s.name().equals(TEXT_SHADOW)) ((Setting.Toggle) s).set(on);
  }

  /** Sets one copy from a saved value; false when the value does not fit the setting (e.g. a toggle that became a choice). */
  @SuppressWarnings({"rawtypes", "unchecked"})
  private static boolean read(Setting setting, JsonElement value) {
    try {
      if (setting instanceof Setting.Toggle) {
        if (!value.getAsJsonPrimitive().isBoolean()) return false;
        setting.set(value.getAsBoolean());
      } else if (setting instanceof Setting.Slider) setting.set(value.getAsFloat());
      else if (setting instanceof Setting.Color) setting.set(value.getAsInt());
      else if (setting instanceof Setting.Choice || setting instanceof Setting.Text) setting.set(value.getAsString());
      else return false;
      return true;
    } catch (RuntimeException badValue) {
      return false;
    }
  }

  private static JsonObject snapshot(List<AbstractHudModule> modules) {
    JsonObject values = new JsonObject();
    for (Setting<?> s : GlobalStyle.build(modules)) {
      Object v = s.get();
      if (v instanceof Boolean) values.addProperty(s.name(), (Boolean) v);
      else if (v instanceof Number) values.addProperty(s.name(), (Number) v);
      else if (v instanceof String) values.addProperty(s.name(), (String) v);
    }
    values.addProperty(TEXT_SHADOW, GlobalOptions.textShadow);
    JsonObject root = wrap(values);
    root.addProperty("version", 2);
    root.add("hud", only(all().getAsJsonObject("modules"), modules));
    root.add("menus", menus());
    return root;
  }

  private static JsonObject wrap(JsonObject values) {
    JsonObject root = new JsonObject();
    root.addProperty("version", 1);
    root.add("style", values);
    return root;
  }

  /** luka's own look: dark see-through boxes, white text. */
  private static JsonObject dark() {
    JsonObject v = new JsonObject();
    v.addProperty("Background", true);
    v.addProperty("Background color", 0x6F000000);
    v.addProperty("Corner radius", 2f);
    v.addProperty("Padding", 4f);
    v.addProperty("Border", false);
    v.addProperty("Border color", 0x9F8641D5);
    v.addProperty("Border width", 1f);
    v.addProperty("Chroma border", false);
    v.addProperty("Text color", 0xFFFFFFFF);
    v.addProperty("Chroma text", false);
    v.addProperty("Chroma style", "Fade");
    v.addProperty("Chroma speed", 4f);
    v.addProperty("Minecraft font", true);
    v.addProperty(TEXT_SHADOW, true);
    return wrap(v);
  }

  /** Light boxes with dark text and a soft outline; no shadow, which smears dark letters. */
  private static JsonObject light() {
    JsonObject v = new JsonObject();
    v.addProperty("Background", true);
    v.addProperty("Background color", 0xC8F0F0F4);
    v.addProperty("Corner radius", 3f);
    v.addProperty("Padding", 4f);
    v.addProperty("Border", true);
    v.addProperty("Border color", 0x60FFFFFF);
    v.addProperty("Border width", 1f);
    v.addProperty("Chroma border", false);
    v.addProperty("Text color", 0xFF1C1A22);
    v.addProperty("Chroma text", false);
    v.addProperty("Chroma style", "Fade");
    v.addProperty("Chroma speed", 4f);
    v.addProperty("Minecraft font", true);
    v.addProperty(TEXT_SHADOW, false);
    return wrap(v);
  }
}
