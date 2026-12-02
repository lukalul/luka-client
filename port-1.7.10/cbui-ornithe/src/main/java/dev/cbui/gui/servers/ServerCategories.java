package dev.cbui.gui.servers;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.cbui.Cbui;
import dev.cbui.config.JsonFiles;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;

/**
 * The multiplayer screen's own settings (2026-12-01, owner: "a compact grid server list ... or server list categories, or
 * both"): grid or list view, the open category, and the categories with the servers in each. Kept in
 * config/cbui/server-categories.json, apart from servers.dat, so the server list itself stays vanilla and every other
 * client still reads it. A server belongs to a category by its address (lower case, without ":25565"), so the same
 * server saved twice is in the same categories.
 */
public final class ServerCategories {
  private static boolean loaded;
  private static boolean grid = true;
  private static String open;
  private static final Map<String, Set<String>> CATEGORIES = new LinkedHashMap<String, Set<String>>();

  private ServerCategories() {}

  public static String key(String address) {
    if (address == null) return "";
    String a = address.trim().toLowerCase(Locale.ROOT);
    if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
    if (a.endsWith(".")) a = a.substring(0, a.length() - 1);
    return a;
  }

  private static File file() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/server-categories.json");
  }

  private static void load() {
    if (loaded) return;
    loaded = true;
    try {
      File f = file();
      if (!f.isFile()) return;
      JsonObject root = JsonFiles.read(f);
      if (root.has("view")) grid = !"list".equals(root.get("view").getAsString());
      if (root.has("categories")) {
        for (JsonElement e : root.getAsJsonArray("categories")) {
          JsonObject c = e.getAsJsonObject();
          String name = c.get("name").getAsString().trim();
          if (name.isEmpty() || find(name) != null) continue;
          Set<String> servers = new LinkedHashSet<String>();
          if (c.has("servers")) for (JsonElement s : c.getAsJsonArray("servers")) servers.add(key(s.getAsString()));
          CATEGORIES.put(name, servers);
        }
      }
      if (root.has("open")) open = find(root.get("open").getAsString());
    } catch (Throwable error) {
      Cbui.reportOnce("server categories (read)", error);
    }
  }

  private static void save() {
    try {
      JsonObject root = new JsonObject();
      root.addProperty("view", grid ? "grid" : "list");
      if (open != null) root.addProperty("open", open);
      JsonArray list = new JsonArray();
      for (Map.Entry<String, Set<String>> c : CATEGORIES.entrySet()) {
        JsonObject o = new JsonObject();
        o.addProperty("name", c.getKey());
        JsonArray servers = new JsonArray();
        for (String s : c.getValue()) servers.add(new JsonPrimitive(s));
        o.add("servers", servers);
        list.add(o);
      }
      root.add("categories", list);
      File f = file();
      f.getParentFile().mkdirs();
      JsonFiles.writeAtomic(f, root);
    } catch (Throwable error) {
      Cbui.reportOnce("server categories (write)", error);
    }
  }

  /** The stored spelling of a category name, matched without regard to case; null if there is none. */
  public static String find(String name) {
    for (String n : CATEGORIES.keySet()) if (n.equalsIgnoreCase(name.trim())) return n;
    return null;
  }

  public static boolean grid() {
    load();
    return grid;
  }

  public static void setGrid(boolean value) {
    load();
    grid = value;
    save();
  }

  /** The open category, or null for all servers. */
  public static String open() {
    load();
    return open;
  }

  public static void setOpen(String name) {
    load();
    open = name == null ? null : find(name);
    save();
  }

  public static List<String> names() {
    load();
    return new ArrayList<String>(CATEGORIES.keySet());
  }

  public static boolean contains(String category, String address) {
    load();
    Set<String> s = CATEGORIES.get(category);
    return s != null && s.contains(key(address));
  }

  /** Adds a category; returns its name, or null if the name is empty or taken. */
  public static String create(String name) {
    load();
    name = name.trim();
    if (name.isEmpty() || find(name) != null) return null;
    CATEGORIES.put(name, new LinkedHashSet<String>());
    save();
    return name;
  }

  public static boolean rename(String from, String to) {
    load();
    to = to.trim();
    String existing = find(to);
    if (to.isEmpty() || !CATEGORIES.containsKey(from) || existing != null && !existing.equals(from)) return false;
    Map<String, Set<String>> copy = new LinkedHashMap<String, Set<String>>(CATEGORIES);
    CATEGORIES.clear();
    for (Map.Entry<String, Set<String>> c : copy.entrySet()) CATEGORIES.put(c.getKey().equals(from) ? to : c.getKey(), c.getValue());
    if (from.equals(open)) open = to;
    save();
    return true;
  }

  public static void delete(String name) {
    load();
    if (CATEGORIES.remove(name) == null) return;
    if (name.equals(open)) open = null;
    save();
  }

  /** Moves a category one place left (-1) or right (+1) among the tabs. */
  public static void move(String name, int by) {
    load();
    List<String> order = names();
    int from = order.indexOf(name), to = from + by;
    if (from < 0 || to < 0 || to >= order.size()) return;
    order.remove(from);
    order.add(to, name);
    Map<String, Set<String>> copy = new LinkedHashMap<String, Set<String>>(CATEGORIES);
    CATEGORIES.clear();
    for (String n : order) CATEGORIES.put(n, copy.get(n));
    save();
  }

  public static void set(String category, String address, boolean in) {
    load();
    Set<String> s = CATEGORIES.get(category);
    if (s == null) return;
    if (in ? s.add(key(address)) : s.remove(key(address))) save();
  }

  /** A saved server's address changed (edited): it stays in its categories. */
  public static void readdress(String from, String to) {
    load();
    String a = key(from), b = key(to);
    if (a.equals(b)) return;
    boolean changed = false;
    for (Set<String> s : CATEGORIES.values()) {
      if (s.remove(a)) {
        s.add(b);
        changed = true;
      }
    }
    if (changed) save();
  }

  /** A server was deleted and no other saved server has its address: it leaves every category. */
  public static void forget(String address) {
    load();
    String a = key(address);
    boolean changed = false;
    for (Set<String> s : CATEGORIES.values()) changed |= s.remove(a);
    if (changed) save();
  }
}
