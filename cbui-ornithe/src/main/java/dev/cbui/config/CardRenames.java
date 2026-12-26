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
    for (String[] rename : REPLACING)
      if (byCard.has(rename[0])) {
        byCard.remove(rename[1]);
        byCard.add(rename[1], byCard.remove(rename[0]));
      }
    for (String[] rename : CARDS)
      if (byCard.has(rename[0]) && !byCard.has(rename[1])) byCard.add(rename[1], byCard.remove(rename[0]));
  }

  /** Two switches of a card shared one saved name: the second one gets its own, starting from what was saved. */
  static void splitSetting(JsonObject byCard, String card, String shared, String own) {
    if (!byCard.has(card) || !byCard.get(card).isJsonObject()) return;
    JsonObject data = byCard.getAsJsonObject(card);
    if (!data.has("settings") || !data.get("settings").isJsonObject()) return;
    JsonObject settings = data.getAsJsonObject("settings");
    if (settings.has(shared) && !settings.has(own)) settings.add(own, settings.get(shared));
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
