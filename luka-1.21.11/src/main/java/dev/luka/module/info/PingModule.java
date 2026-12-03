package dev.luka.module.info;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

/** Server latency as the tab list reports it for you. */
public final class PingModule extends ValueHud {
    public PingModule() {
        super("Ping", "Your latency to the server", 0.90f, 0.005f, "ms", "48", 1000, 1, 50, GREEN, 150, RED);
    }

    @Override
    public void tick() {
        ClientPacketListener net = mc.getConnection();
        PlayerInfo info = net == null || mc.player == null ? null : net.getPlayerInfo(mc.player.getUUID());
        if (info == null || mc.hasSingleplayerServer()) noValue("--");
        else value(info.getLatency());
    }
}
