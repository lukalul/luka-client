package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.client.session.VoiceSessionHandler;
import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.protocol.property.UserProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ClientboundAddUsersPacket extends ClientboundVoicePacket {
    public List<AddedUserEntry> users;

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        if (!(client.listener instanceof VoiceSessionHandler)) return;
        VoiceSessionHandler handler = (VoiceSessionHandler) client.listener;
        for (AddedUserEntry user : users) {
            handler.controller.addUserToChannel(user.userId, user.channelId, user.properties);
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        int count = VoicePacket.readShort(in);
        users = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID userId = VoicePacket.readUUID(in);
            UUID channelId = VoicePacket.readUUID(in);
            UserProperties properties = new UserProperties();
            properties.read(in);
            users.add(new AddedUserEntry(userId, channelId, properties));
        }
    }
}
