package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.client.session.VoiceSessionHandler;
import dev.labyvc.protocol.type.ConnectionState;
import dev.labyvc.protocol.property.UserProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ClientboundDisconnectPacket extends ClientboundVoicePacket {
    public String reason;

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        client.udpClient.setState(ConnectionState.KICK);
        client.listener.onDisconnect(ConnectionState.KICK, reason);
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        reason = VoicePacket.readString(java.nio.charset.StandardCharsets.UTF_8, in);
        if (reason.isEmpty()) reason = null;
    }
}
