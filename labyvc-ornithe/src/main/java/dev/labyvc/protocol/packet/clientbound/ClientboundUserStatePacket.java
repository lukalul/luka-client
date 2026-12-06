package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.client.session.VoiceSessionHandler;
import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ClientboundUserStatePacket extends ClientboundVoicePacket {
    public final List<UUID> userIds = new ArrayList<>();

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        for (UUID userId : userIds) {
            if (client.listener instanceof VoiceSessionHandler) {
                ((VoiceSessionHandler) client.listener).users.get(userId);
            }
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        int count = (byte) in.read();
        for (int i = 0; i < count; i++) userIds.add(VoicePacket.readUUID(in));
    }
}
