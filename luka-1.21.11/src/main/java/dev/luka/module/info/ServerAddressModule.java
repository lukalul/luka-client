package dev.luka.module.info;

import dev.luka.module.HudModule;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ServerData;

/** The address of the server you are on, or "Singleplayer". */
public final class ServerAddressModule extends HudModule {
    private String text = "play.example.net";

    public ServerAddressModule() { super("Server address", "The server you are playing on", false, 0.86f, 0.25f); }

    @Override
    public void tick() {
        if (mc.hasSingleplayerServer()) { text = "Singleplayer"; return; }
        ServerData data = mc.getCurrentServer();
        text = data != null && data.ip != null && !data.ip.isEmpty() ? (dev.luka.Luka.streamerMode() ? "Hidden (Streamer mode)" : data.ip) : "Not connected";
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        String s = editor && mc.level == null ? "play.example.net" : text;
        size(textWidth(s), 9);
        text(g, s, 0, 0, color());
    }
}
