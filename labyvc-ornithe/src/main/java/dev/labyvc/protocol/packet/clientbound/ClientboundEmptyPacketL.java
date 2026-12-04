package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.type.ConnectionState;
import java.io.ByteArrayInputStream;

public final class ClientboundEmptyPacketL extends ClientboundVoicePacket {
    @Override public void handle(VoicePacketListener listener) {
    }

    @Override public void read(ByteArrayInputStream in, int version) {}
}
