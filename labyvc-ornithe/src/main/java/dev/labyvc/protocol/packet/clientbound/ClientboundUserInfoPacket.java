package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class ClientboundUserInfoPacket extends ClientboundVoicePacket {
    public UUID userId;
    public JsonObject info;

    @Override public void handle(VoicePacketListener listener) {
        ((VoiceChatClient) listener).listener.onUserInfo(userId, info);
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        userId = VoicePacket.readUUID(in);
        info = new JsonParser().parse(VoicePacket.readString(StandardCharsets.UTF_8, in)).getAsJsonObject();
    }
}
