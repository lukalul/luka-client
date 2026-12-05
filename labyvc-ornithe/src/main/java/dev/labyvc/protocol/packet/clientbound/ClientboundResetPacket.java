package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.type.ConnectionState;
import java.io.ByteArrayInputStream;

public final class ClientboundResetPacket extends ClientboundVoicePacket {
    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        if (client.listener instanceof dev.labyvc.client.session.VoiceSessionHandler) {
            dev.labyvc.client.session.VoiceSessionHandler handler = (dev.labyvc.client.session.VoiceSessionHandler) client.listener;
            handler.controller.reset();
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) {}
}
