package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.type.ConnectionState;
import java.io.ByteArrayInputStream;
import dev.labyvc.protocol.type.VoiceProtocolEnumH;

public final class ClientboundKeepAlivePacket extends ClientboundVoicePacket {
    public ClientboundKeepAlivePacket() {
        reliability = dev.labyvc.protocol.type.VoiceProtocolEnumH.UDP;
    }

    @Override public void handle(VoicePacketListener listener) {
    }

    @Override public void read(ByteArrayInputStream in, int version) {}
}
