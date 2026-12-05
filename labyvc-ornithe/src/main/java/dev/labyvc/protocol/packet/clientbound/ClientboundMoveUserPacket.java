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

public final class ClientboundMoveUserPacket extends ClientboundVoicePacket {
    public UUID userId;
    public UUID fromChannelId;
    public UUID toChannelId;
    public UserProperties properties;

    @Override public void handle(VoicePacketListener listener) {
        if (((VoiceChatClient) listener).listener instanceof VoiceSessionHandler) {
            VoiceSessionHandler handler = (VoiceSessionHandler) ((VoiceChatClient) listener).listener;
            handler.controller.moveUser(userId, fromChannelId, toChannelId, properties);
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        userId = VoicePacket.readUUID(in);
        fromChannelId = VoicePacket.readUUID(in);
        toChannelId = VoicePacket.readUUID(in);
        UserProperties decoded = new UserProperties();
        decoded.read(in);
        properties = decoded;
    }
}
