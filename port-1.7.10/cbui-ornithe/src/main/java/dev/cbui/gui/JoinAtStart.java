package dev.cbui.gui;

import dev.cbui.Cbui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;

/** {@code -Dluka.join=address}: the launcher's Join buttons. The server is joined once, from the first title screen. */
public final class JoinAtStart {
  private static String address = System.getProperty("luka.join", "").trim();

  private JoinAtStart() {}

  public static void tick(GuiScreen from) {
    if (address.isEmpty()) return;
    String to = address;
    address = "";
    Minecraft mc = Minecraft.getMinecraft();
    ServerData server = null;
    try { // the saved entry knows the server's name and what was answered about its resource pack
      ServerList list = new ServerList(mc);
      list.loadServerList();
      for (int i = 0; i < list.countServers() && server == null; i++) {
        if (to.equalsIgnoreCase(list.getServerData(i).serverIP)) server = list.getServerData(i);
      }
    } catch (Throwable error) { Cbui.reportOnce("join at start", error); }
    mc.displayGuiScreen(new GuiConnecting(from, mc, server != null ? server : new ServerData(to, to, false)));
  }
}
