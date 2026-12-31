package dev.cbui.config;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;

/**
 * 2026-11-22: four cards got plain names (Zoom, Time Changer, Hitboxes, Crosshair) and their keys were renamed with
 * them (2026-12-02: Shake Tweaks became Camera). Settings saved under the old names are moved to the new ones when they
 * are read, so whether a card is on, its HUD place, its settings, its hold key and its bound keys carry over.
 * Minecraft-free, so the checks can run it.
 */
public final class CardRenames {
  /** {old card name, new card name}. */
  static final String[][] CARDS = {
    {"PolyZoom", "Zoom"},
    {"PolyTime", "Time Changer"},
    {"PolyHitbox", "Hitboxes"},
    {"PolyCrosshair", "Crosshair"},
    // 2026-12-02: Shake Tweaks became the Camera card (with BetterHurtCam's rows and View bobbing on it)
    {"Shake Tweaks", "Camera"},
    // 2026-12-15: the Hypixel session box became Bed Wars Stats
    {"Session Stats", "Bed Wars Stats"}
  };

  /**
   * Renames whose new name belonged to another card that is gone: the old-named entry replaces it. 2026-12-02: the
   * client-side Cooldowns box was removed and the server's cooldowns card took its name.
   */
  static final String[][] REPLACING = {
    {"Server Cooldowns", "Cooldowns"}
  };

  /** {old key description, new key description}, as written in options.txt ("key_<description>:<code>"). */
  static final String[][] KEYS = {
    {"PolyZoom: magnify", "Zoom: magnify"},
    {"PolyZoom: cinematic zoom", "Zoom: cinematic zoom"},
    {"PolyZoom: step closer", "Zoom: step closer"},
    {"PolyZoom: step back", "Zoom: step back"},
    {"PolyTime - push clock ahead", "Time Changer - push clock ahead"},
    {"PolyTime - pull clock back", "Time Changer - pull clock back"},
    {"Flip hitboxes (PolyHitbox)", "Flip hitboxes"}
  };

  private CardRenames() {}

  /** 2026-12-26: "No Glint" and "1.7 Glint" became one Enchantment Glint card, which shows what they showed. */
  private static void joinGlint(JsonObject byCard) {
    if (byCard.has("Enchantment Glint")) return;
    JsonObject none = card(byCard, "No Glint"), old = card(byCard, "1.7 Glint");
    if (none == null && old == null) return;
    boolean off = on(none, "enabled", false), was17 = on(old, "enabled", false);
    JsonObject rows = none == null ? null : card(none, "settings");
    boolean hand = off && on(rows, "Hand and inventory", true), world = off && on(rows, "Players, armour and dropped items", true);
    JsonObject settings = new JsonObject();
    if (hand && world) settings.addProperty("Style", "Off");
    else {
      if (was17) settings.addProperty("Style", "1.7");
      settings.addProperty("Hand and inventory", !hand);
      settings.addProperty("Players, armour and dropped items", !world);
    }
    if (rows != null && rows.has("Glint toggle key")) settings.add("Glint toggle key", rows.get("Glint toggle key"));
    JsonObject joined = new JsonObject();
    joined.addProperty("enabled", true);
    joined.add("settings", settings);
    byCard.add("Enchantment Glint", joined);
  }

  /**
   * 2026-12-27: the shader sky's rows on Video Settings became the Sky Shader card. The old entry was always on and its
   * first row said whether there was a sky; in a profile code its settings are called "s". One without a sky moves nothing.
   */
  private static void moveSky(JsonObject byCard) {
    JsonObject old = card(byCard, "Shader Sky");
    if (old == null || byCard.has("Sky Shader")) return;
    String key = old.has("s") ? "s" : "settings";
    JsonObject rows = card(old, key);
    String look = text(rows, "Shader sky", "Off");
    if ("Off".equals(look) || !on(old, "enabled", true)) return;
    JsonObject settings = new JsonObject();
    settings.addProperty("Style", look);
    String[] names = {"Violet", "Blue", "Cyan", "Green", "Gold", "Red", "Pink", "White"};
    int[] colours = {0xFF7A4DFF, 0xFF2F7BFF, 0xFF18C8E0, 0xFF33FF99, 0xFFFFB030, 0xFFFF3B40, 0xFFFF5AC8, 0xFFC8D0FF};
    int colour = java.util.Arrays.asList(names).indexOf(text(rows, "Shader sky colour", "Auto"));
    if (colour >= 0) {
      settings.addProperty("Colours", "My own");
      settings.addProperty("Main colour", colours[colour]);
    }
    if (rows.has("Shader sky speed")) settings.add("Speed", rows.get("Shader sky speed"));
    if (rows.has("Shader sky size")) settings.add("Size", rows.get("Shader sky size"));
    if (on(rows, "Shader sky only at night", false)) settings.addProperty("When", "At night");
    JsonObject moved = new JsonObject();
    moved.addProperty("enabled", true);
    moved.add(key, settings);
    byCard.add("Sky Shader", moved);
  }

  /** 2026-12-30: Time Changer, Custom Weather and Fog Control became the Ambiance card, one switch and its rows for each. */
  private static void joinAmbiance(JsonObject byCard) {
    if (byCard.has("Ambiance")) return;
    String[][] parts = {{"Time Changer", "Change the time"}, {"Custom Weather", "Change the weather"}, {"Fog Control", "Change sky and fog"}};
    JsonObject settings = new JsonObject();
    String key = "settings";
    boolean any = false;
    for (String[] part : parts) {
      JsonObject old = card(byCard, part[0]);
      if (old == null) continue;
      any = true;
      if (old.has("s") || !old.has("enabled")) key = "s"; // a profile code: it names only cards that are on
      settings.addProperty(part[1], on(old, "enabled", true));
      JsonObject rows = card(old, old.has("s") ? "s" : "settings");
      if (rows != null) for (Map.Entry<String, com.google.gson.JsonElement> row : rows.entrySet())
        if (!SHARED.contains(row.getKey())) settings.add(row.getKey(), row.getValue());
    }
    if (!any) return;
    JsonObject joined = new JsonObject();
    joined.addProperty("enabled", true);
    joined.add(key, settings);
    byCard.add("Ambiance", joined);
  }

  /** The rows every card has: they do not move with a card. */
  private static final java.util.Set<String> SHARED = ConfigStore.SHARED_LOOK;

  /** 2026-12-29: FOVChanger's sprint row got a clearer name and goes past 100. */
  private static void sprintRow(JsonObject byCard) {
    JsonObject card = card(byCard, "FOVChanger"), rows = card == null ? null : card(card, card.has("s") ? "s" : "settings");
    if (rows != null && rows.has("Sprint change strength") && !rows.has("Sprint FOV increase"))
      rows.add("Sprint FOV increase", rows.remove("Sprint change strength"));
  }

  private static String text(JsonObject in, String name, String usual) {
    return in == null || !in.has(name) || !in.get(name).isJsonPrimitive() ? usual : in.get(name).getAsString();
  }

  private static JsonObject card(JsonObject in, String name) {
    return in.has(name) && in.get(name).isJsonObject() ? in.getAsJsonObject(name) : null;
  }

  private static boolean on(JsonObject in, String name, boolean usual) {
    return in == null || !in.has(name) || !in.get(name).isJsonPrimitive() ? usual : in.get(name).getAsBoolean();
  }

  /** Moves each old-named entry of an object keyed by card name (cbui.json "modules") to its new name. */
  public static void moveCards(JsonObject byCard) {
    if (byCard == null) return;
    joinGlint(byCard);
    moveSky(byCard);
    sprintRow(byCard);
    for (String[] rename : REPLACING)
      if (byCard.has(rename[0])) {
        byCard.remove(rename[1]);
        byCard.add(rename[1], byCard.remove(rename[0]));
      }
    for (String[] rename : CARDS)
      if (byCard.has(rename[0]) && !byCard.has(rename[1])) byCard.add(rename[1], byCard.remove(rename[0]));
    joinAmbiance(byCard);
  }

  /** Two switches of a card shared one saved name: the second one gets its own, starting from what was saved. */
  static void splitSetting(JsonObject byCard, String card, String shared, String own) {
    if (!byCard.has(card) || !byCard.get(card).isJsonObject()) return;
    JsonObject data = byCard.getAsJsonObject(card);
    if (!data.has("settings") || !data.get("settings").isJsonObject()) return;
    JsonObject settings = data.getAsJsonObject("settings");
    if (settings.has(shared) && !settings.has(own)) settings.add(own, settings.get(shared));
  }

  /**
   * "Clear water" and "Clear lava" took away the fog until they took away the top of the liquid. What was saved before that
   * goes to the switches for the fog, so nothing looks different until somebody wants it to.
   */
  public static void liquidFog(JsonObject byCard) {
    String[][] moved = {{"Clear water", "No fog underwater"}, {"Clear lava", "No fog in lava"}};
    if (!byCard.has("Overlay Tweaks") || !byCard.get("Overlay Tweaks").isJsonObject()) return;
    JsonObject data = byCard.getAsJsonObject("Overlay Tweaks");
    if (!data.has("settings") || !data.get("settings").isJsonObject()) return;
    JsonObject settings = data.getAsJsonObject("settings");
    for (String[] names : moved)
      if (settings.has(names[0]) && !settings.has(names[1])) {
        settings.add(names[1], settings.get(names[0]));
        settings.addProperty(names[0], false);
      }
  }

  /**
   * Until Keystrokes had a "Key background", every HUD style also switched on the box behind all its keys. A look saved
   * before that starts without the box; it shows again once somebody switches it on.
   */
  public static void keysBackground(JsonObject byCard) {
    if (!byCard.has("Keystrokes") || !byCard.get("Keystrokes").isJsonObject()) return;
    JsonObject data = byCard.getAsJsonObject("Keystrokes");
    if (!data.has("settings") || !data.get("settings").isJsonObject()) return;
    JsonObject settings = data.getAsJsonObject("settings");
    if (settings.has("Background") && !settings.has("Key background")) settings.addProperty("Background", false);
  }

  /** The same for a plain map keyed by card name (hold keys). */
  public static <V> void moveCards(Map<String, V> byCard) {
    if (byCard == null) return;
    for (String[] rename : REPLACING)
      if (byCard.containsKey(rename[0])) {
        byCard.remove(rename[1]);
        byCard.put(rename[1], byCard.remove(rename[0]));
      }
    for (String[] rename : CARDS)
      if (byCard.containsKey(rename[0]) && !byCard.containsKey(rename[1])) byCard.put(rename[1], byCard.remove(rename[0]));
  }

  /** The description a key had before the rename, or null when it was not renamed. */
  public static String oldKey(String description) {
    for (String[] rename : KEYS) if (rename[1].equals(description)) return rename[0];
    return null;
  }

  /** The description a renamed key has now, or null when {@code description} is not an old one. */
  public static String newKey(String description) {
    for (String[] rename : KEYS) if (rename[0].equals(description)) return rename[1];
    return null;
  }

  /**
   * The key code saved in options.txt lines for {@code description}, falling back to the line of its old description;
   * null when neither is there (or the line is damaged).
   */
  public static Integer savedKeyCode(List<String> optionsLines, String description) {
    Integer code = keyCode(optionsLines, description);
    String old = code == null ? oldKey(description) : null;
    return old == null ? code : keyCode(optionsLines, old);
  }

  private static Integer keyCode(List<String> lines, String description) {
    String prefix = "key_" + description + ":";
    Integer found = null;
    for (String line : lines) {
      if (!line.startsWith(prefix)) continue;
      try {
        found = Integer.valueOf(line.substring(prefix.length()).trim());
      } catch (NumberFormatException ignored) {
        // a damaged line counts as missing
      }
    }
    return found;
  }
}
