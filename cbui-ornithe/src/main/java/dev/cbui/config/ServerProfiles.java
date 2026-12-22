package dev.cbui.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.cbui.Cbui;
import java.io.File;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/**
 * Profiles that switch by themselves: a profile can list servers ("hypixel.net, minemen.club"); joining one of them
 * switches to it, leaving goes back to the profile from before. Kept in {@code config/cbui/profile-servers.json}, with
 * the profile to go back to, so closing the game on the server does not lose it.
 */
public final class ServerProfiles {
  private static final Minecraft mc = Minecraft.getMinecraft();
  /** Ticks without a world before a server counts as left (a server change inside a network has short gaps). */
  private static final int LEFT_AFTER = 40;
  private static JsonObject data;
  private static String server = "";
  private static int away;

  private static File file() {
    return new File(mc.mcDataDir, "config/cbui/profile-servers.json");
  }

  private static JsonObject data() {
    if (data == null) {
      data = new JsonObject();
      File f = file();
      try {
        if (f.isFile() && f.length() < 1 << 20) data = JsonFiles.read(f);
      } catch (Throwable error) {
        Cbui.reportOnce("server profiles load", error);
      }
      if (!data.has("servers") || !data.get("servers").isJsonObject()) data.add("servers", new JsonObject());
    }
    return data;
  }

  private static JsonObject servers() {
    return data().getAsJsonObject("servers");
  }

  private static void write() {
    try {
      JsonFiles.writeAtomic(file(), data());
    } catch (Throwable error) {
      Cbui.reportOnce("server profiles save", error);
    }
  }

  /** The servers of a profile as typed ("hypixel.net, minemen.club"), or "". */
  public static String of(String profile) {
    JsonElement e = servers().get(profile);
    return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
  }

  public static void set(String profile, String text) {
    StringBuilder clean = new StringBuilder();
    for (String part : text.split("[,;\\s]+")) {
      String host = host(part);
      if (host.isEmpty()) continue;
      // a server belongs to one profile: the last one that asked for it
      for (Map.Entry<String, JsonElement> e : new java.util.ArrayList<>(servers().entrySet())) {
        if (!e.getKey().equals(profile)) servers().addProperty(e.getKey(), without(e.getValue().getAsString(), host));
      }
      clean.append(clean.length() == 0 ? "" : ", ").append(host);
    }
    servers().addProperty(profile, clean.toString());
    prune();
    server = ""; // the server being played on is looked at again
  }

  private static String without(String list, String host) {
    StringBuilder out = new StringBuilder();
    for (String h : list.split(", ")) if (!h.isEmpty() && !h.equals(host)) out.append(out.length() == 0 ? "" : ", ").append(h);
    return out.toString();
  }

  private static void prune() {
    for (Map.Entry<String, JsonElement> e : new java.util.ArrayList<>(servers().entrySet()))
      if (e.getValue().getAsString().isEmpty()) servers().remove(e.getKey());
    write();
  }

  public static void renamed(String from, String to) {
    String list = of(from);
    if (from.equals(back())) data().addProperty("back", to);
    if (!list.isEmpty()) {
      servers().remove(from);
      servers().addProperty(to, list);
    }
    write();
  }

  public static void deleted(String profile) {
    if (profile.equals(back())) data().addProperty("back", "Default");
    servers().remove(profile);
    write();
  }

  /** The player picked a profile by hand: nothing to go back to. */
  public static void chosen() {
    if (back().isEmpty()) return;
    data().remove("back");
    write();
  }

  private static String back() {
    JsonElement e = data().get("back");
    return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
  }

  /** An address as it is compared: lower case, without the usual port and a trailing dot. */
  static String host(String address) {
    String h = address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    if (h.endsWith(":25565")) h = h.substring(0, h.length() - 6);
    while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    return h.matches("[a-z0-9._\\-:\\[\\]]+") ? h : "";
  }

  /** Whether {@code host} is {@code entry} or lies under it (mc.hypixel.net under hypixel.net); an entry without a port takes any port. */
  static boolean covers(String entry, String host) {
    if (entry.indexOf(':') < 0 && host.indexOf(':') == host.lastIndexOf(':')) host = host.replaceFirst(":\\d+$", "");
    return !entry.isEmpty() && (host.equals(entry) || host.endsWith("." + entry));
  }

  /** The profile for this server; the longest matching entry wins, null when there is none. */
  static String forHost(JsonObject servers, String host) {
    String best = null;
    int length = 0;
    for (Map.Entry<String, JsonElement> e : servers.entrySet())
      for (String entry : e.getValue().getAsString().split(", "))
        if (entry.length() > length && covers(entry, host)) {
          best = e.getKey();
          length = entry.length();
        }
    return best;
  }

  /** The server being played on, or "" (menus, singleplayer, a replay). */
  public static String here() {
    if (mc.theWorld == null || mc.isSingleplayer() || dev.cbui.input.InputTrack.replaying()) return "";
    ServerData d = mc.getCurrentServerData();
    return d == null ? "" : host(d.serverIP);
  }

  /** Every client tick. */
  public static void tick() {
    if (servers().entrySet().isEmpty() && back().isEmpty()) return;
    String now = here();
    if (now.isEmpty()) {
      if (away < LEFT_AFTER) away++;
      else {
        server = "";
        goBack();
      }
      return;
    }
    away = 0;
    if (now.equals(server)) return;
    server = now;
    String wanted = forHost(servers(), now), active = ConfigStore.activeProfile();
    if (wanted == null) {
      goBack();
    } else if (!wanted.equals(active)) {
      if (back().isEmpty()) {
        data().addProperty("back", active);
        write();
      }
      if (use(wanted)) say("Profile " + wanted + " for " + now);
    }
  }

  private static void goBack() {
    String back = back();
    if (back.isEmpty()) return;
    data().remove("back");
    write();
    if (!back.equals(ConfigStore.activeProfile()) && use(back) && mc.theWorld != null) say("Profile " + back);
  }

  private static boolean use(String profile) {
    try {
      switchTo(profile);
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("server profile switch", error);
      return false;
    }
  }

  /** Saves the active profile, then loads this one ("Default" = config/cbui.json). */
  public static void switchTo(String profile) throws Exception {
    if (Cbui.config() == null || Cbui.hud() == null) return;
    JsonObject loaded = profile.equals("Default") ? null
        : new ProfileFiles(new File(mc.mcDataDir, "config/cbui/profiles")).load(profile);
    Cbui.config().save(Cbui.hud());
    if (loaded == null) Cbui.config().load(Cbui.hud());
    else Cbui.config().apply(Cbui.hud(), loaded);
    Cbui.config().setActiveProfile(profile);
  }

  private static void say(String text) {
    if (mc.thePlayer != null) mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText("\u00a75[luka] \u00a7f" + text));
  }

  private ServerProfiles() { }
}
