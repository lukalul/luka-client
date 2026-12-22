package dev.cbui.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.Map;

/**
 * Takes out of a config what cannot be read (a hand-edited or damaged profile), so one bad value costs that value and
 * not everything after it. Minecraft-free, so the checks can run it.
 */
public final class ConfigCheck {
  private ConfigCheck() {}

  /** Removes from {@code root} every entry of another kind than the one in {@code now} (the settings as they are). */
  public static JsonObject clean(JsonObject root, JsonObject now) {
    if (!sameKind(root.get("version"), new JsonPrimitive(1))) root.remove("version");
    JsonElement options = root.get("options");
    if (options != null && options.isJsonObject()) object(options.getAsJsonObject(), now.getAsJsonObject("options"));
    else root.remove("options");
    JsonElement modules = root.get("modules");
    if (modules == null || !modules.isJsonObject()) {
      root.remove("modules");
      return root;
    }
    JsonObject cards = modules.getAsJsonObject(), cardsNow = now.getAsJsonObject("modules");
    for (Map.Entry<String, JsonElement> e : new ArrayList<Map.Entry<String, JsonElement>>(cards.entrySet())) {
      if (!e.getValue().isJsonObject()) {
        cards.remove(e.getKey());
        continue;
      }
      JsonObject card = e.getValue().getAsJsonObject();
      JsonElement settings = card.get("settings");
      if (settings != null && !settings.isJsonObject()) card.remove("settings");
      JsonElement cardNow = cardsNow.get(e.getKey());
      if (cardNow == null) cardNow = anyCard(cardsNow);
      if (cardNow != null) {
        JsonObject shape = new JsonObject();
        for (Map.Entry<String, JsonElement> s : cardNow.getAsJsonObject().entrySet())
          if (!s.getKey().equals("settings")) shape.add(s.getKey(), s.getValue());
        object(card, shape);
      }
    }
    return root;
  }

  private static JsonElement anyCard(JsonObject cards) {
    for (Map.Entry<String, JsonElement> e : cards.entrySet()) return e.getValue();
    return null;
  }

  private static void object(JsonObject values, JsonObject now) {
    for (Map.Entry<String, JsonElement> e : new ArrayList<Map.Entry<String, JsonElement>>(values.entrySet())) {
      JsonElement want = now.get(e.getKey());
      if (want == null) continue; // not known here: never read
      if (!sameKind(e.getValue(), want)) {
        values.remove(e.getKey());
      } else if (want.isJsonArray()) {
        boolean numbers = e.getKey().equals("recentColors");
        JsonArray kept = new JsonArray();
        for (JsonElement v : e.getValue().getAsJsonArray())
          if (v.isJsonPrimitive() && (!numbers || number(v))) kept.add(v);
        values.add(e.getKey(), kept);
      } else if (want.isJsonObject()) { // the resource-pack switches
        JsonObject switches = e.getValue().getAsJsonObject();
        for (Map.Entry<String, JsonElement> s : new ArrayList<Map.Entry<String, JsonElement>>(switches.entrySet()))
          if (!s.getValue().isJsonPrimitive() || !s.getValue().getAsJsonPrimitive().isBoolean()) switches.remove(s.getKey());
      }
    }
  }

  private static boolean number(JsonElement v) {
    if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) return false;
    try {
      float f = v.getAsFloat();
      return !Float.isNaN(f) && !Float.isInfinite(f);
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private static boolean sameKind(JsonElement v, JsonElement want) {
    if (v == null) return false;
    if (want.isJsonArray()) return v.isJsonArray();
    if (want.isJsonObject()) return v.isJsonObject();
    if (!want.isJsonPrimitive() || !v.isJsonPrimitive()) return false;
    if (want.getAsJsonPrimitive().isBoolean()) return v.getAsJsonPrimitive().isBoolean();
    if (want.getAsJsonPrimitive().isNumber()) return number(v);
    return v.getAsJsonPrimitive().isString();
  }
}
