package dev.cbui.social;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/** The "friends here" tag in the multiplayer server list. */
public final class ServerFriends {
  private ServerFriends() {}

  /** The address without the default port and in lower case, so "Play.Example.net:25565" and "play.example.net" match. */
  static String normalize(String address) {
    if (address == null) return "";
    String a = address.trim().toLowerCase(Locale.ROOT);
    if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
    return a;
  }

  /** Set by the server grid while it draws its narrow tiles: the tag is then only the icon and the number. */
  public static boolean compact;

  /** "Name" or "3 friends" when luka friends are on this server right now, else null. */
  public static String here(ServerData server) {
    try {
      if (server == null || server.serverIP == null) return null;
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !LukaNet.connected()) return null;
      String wanted = null, first = "";
      int count = 0;
      for (LukaNet.Person p : LukaNet.friends().friends) {
        if (!p.online) continue;
        if (wanted == null) wanted = normalize(server.serverIP);
        if (normalize(p.server).equals(wanted) && count++ == 0) first = p.name;
      }
      return count == 0 ? null : count == 1 ? first : count + " friends";
    } catch (Throwable error) {
      Cbui.reportOnce("server list friends", error);
      return null;
    }
  }

  /** Draws the tag after the server's name (the caller passes the entry's top-left corner). */
  public static void draw(ServerData server, int x, int y) {
    try {
      if (server == null || server.serverIP == null) return;
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !LukaNet.connected()) return;
      List<LukaNet.Person> friends = LukaNet.friends().friends;
      if (friends.isEmpty()) return;
      String wanted = normalize(server.serverIP);
      int count = 0;
      String first = "";
      for (LukaNet.Person p : friends) {
        if (p.online && normalize(p.server).equals(wanted)) {
          if (count++ == 0) first = p.name;
        }
      }
      if (count == 0) return;
      Minecraft mc = Minecraft.getMinecraft();
      String label = compact ? Integer.toString(count) : count == 1 ? first + " is here" : count + " friends here";
      int nameWidth = mc.fontRendererObj.getStringWidth(server.serverName == null ? "" : server.serverName);
      float lx = x + 35 + nameWidth + 8;
      RankIcon.blit(lx, y, 10, 0xB26FFF, 1f);
      dev.luka.compat.Compat.drawString(mc.fontRendererObj, label, lx + 13, y + 1, 0xFFB26FFF, true);
    } catch (Throwable error) {
      Cbui.reportOnce("server list friends", error);
    }
  }
}
