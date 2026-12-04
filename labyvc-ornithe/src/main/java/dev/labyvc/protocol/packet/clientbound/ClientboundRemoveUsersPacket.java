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

public final class ClientboundRemoveUsersPacket extends ClientboundVoicePacket {
    public List<RemovedUserEntry> users;

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        for (RemovedUserEntry user : users) {
            if (client.listener instanceof VoiceSessionHandler) {
                VoiceSessionHandler handler = (VoiceSessionHandler) client.listener;
                handler.controller.removeUserFromChannel(user.userId, user.channelId);
            }
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        int count = VoicePacket.readShort(in);
        users = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            users.add(new RemovedUserEntry(VoicePacket.readUUID(in), VoicePacket.readUUID(in)));
        }
    }
}
