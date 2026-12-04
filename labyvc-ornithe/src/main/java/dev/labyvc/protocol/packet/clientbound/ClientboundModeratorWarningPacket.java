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

public final class ClientboundModeratorWarningPacket extends ClientboundVoicePacket {
    public String message;

    @Override public void handle(VoicePacketListener listener) {
        ((VoiceChatClient) listener).listener.onModeratorWarning(message);
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        message = VoicePacket.readString(java.nio.charset.StandardCharsets.UTF_8, in);
        if (message.isEmpty()) message = null;
    }
}
