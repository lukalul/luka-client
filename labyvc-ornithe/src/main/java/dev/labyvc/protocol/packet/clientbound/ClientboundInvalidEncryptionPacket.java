package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.type.ConnectionState;
import java.io.ByteArrayInputStream;
import dev.labyvc.protocol.type.VoiceProtocolEnumB;

public final class ClientboundInvalidEncryptionPacket extends ClientboundVoicePacket {
    public ClientboundInvalidEncryptionPacket() {
        phase = dev.labyvc.protocol.type.VoiceProtocolEnumB.HANDSHAKE;
        encryption = dev.labyvc.protocol.type.PacketEncryption.NONE;
    }

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        client.udpClient.setState(ConnectionState.AUTHENTICATION_FAILED);
        client.listener.onDisconnect(ConnectionState.AUTHENTICATION_FAILED, "Invalid encryption");
    }

    @Override public void read(ByteArrayInputStream in, int version) {}
}
