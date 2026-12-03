package dev.luka.module.online;

import dev.luka.Luka;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ServerData;

/** The "friends here" tag after a server's name in the multiplayer list. */
public final class ServerFriends {
    private static final int TAG = 0xB26FFF;

    private ServerFriends() { }

    /** The address without the default port and in lower case, so "Play.Example.net:25565" and "play.example.net" match. */
    static String normalize(String address) {
        if (address == null) return "";
        String a = address.trim().toLowerCase(Locale.ROOT);
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        return a;
    }

    /** Draws the tag; (x, y) is the entry's content corner (vanilla draws the name at x + 35, y + 1). */
    public static void draw(GuiGraphics g, ServerData server, int x, int y) {
        try {
            if (server == null || server.ip == null) return;
            LukaOnlineModule module = LukaOnlineModule.get();
            if (module == null || !module.enabled() || !LukaNet.connected()) return;
            String wanted = normalize(server.ip);
            int count = 0;
            String first = "";
            for (LukaNet.Person p : LukaNet.friends().friends) {
                if (p.online && normalize(p.server).equals(wanted) && count++ == 0) first = p.name;
            }
            if (count == 0) return;
            Minecraft mc = Minecraft.getInstance();
            String label = count == 1 ? first + " is here" : count + " friends here";
            int lx = x + 35 + mc.font.width(server.name == null ? "" : server.name) + 8;
            RankIcon.blit(g, lx, y, 10, TAG, 1f);
            g.drawString(mc.font, label, lx + 13, y + 1, 0xFF000000 | TAG, true);
        } catch (Throwable t) {
            Luka.report("server list friends", t);
        }
    }
}
