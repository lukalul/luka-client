package dev.labyvc.client;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.playback.PlayerAudioStream;
import dev.labyvc.protocol.packet.serverbound.ServerboundAudioPacket;
import dev.labyvc.protocol.packet.serverbound.ServerboundServerAddressPacket;
import java.net.IDN;
import net.minecraft.client.multiplayer.ServerAddress;

public final class VoiceSender {
    public final VoiceChatClient client;
    public AudioStreamManager audioStreams;

    public VoiceSender(VoiceChatClient client) { this.client = client; }

    public void sendServerAddress(ServerAddress address) {
        if (address == null) sendServerAddress("", 25565);
        else sendServerAddress(address.getIP(), address.getPort());
    }

    public void sendServerAddress(String ip, int port) {
        if (client.udpClient == null || !client.udpClient.open.get()) return;
        try {
            client.udpClient.sendPacket(new ServerboundServerAddressPacket(IDN.toASCII(ip == null ? "" : ip), port),
                    client.udpClient.connection, null);
        } catch (Exception ignored) {
        }
    }

    public void sendAudio(byte[] data) {
        int length = data.length;
        try {
            if (client.udpClient != null && client.udpClient.open.get()) {
                client.udpClient.sendPacket(new ServerboundAudioPacket(data), client.udpClient.connection, null);
            }
        } catch (Exception ignored) {
        }
        if (audioStreams == null) audioStreams = VoiceChatModule.INSTANCE.getAudioStreamManager();
        for (PlayerAudioStream stream : audioStreams.streams.values()) {
            stream.field40 += length;
            ++stream.field56;
        }
    }
}
