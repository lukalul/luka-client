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
import dev.labyvc.protocol.type.VoiceProtocolEnumH;

public final class ClientboundAudioPacket extends ClientboundVoicePacket {
    public ClientboundAudioPacket() {
        reliability = dev.labyvc.protocol.type.VoiceProtocolEnumH.UDP;
    }

    public UUID senderId;
    public byte[] data;

    @Override public void handle(VoicePacketListener listener) {
        ((VoiceChatClient) listener).listener.onAudio(senderId, data);
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        senderId = VoicePacket.readUUID(in);
        int length = VoicePacket.readInt(in);
        if (length > 1024) throw new IllegalStateException("Packet too large");
        data = new byte[length];
        in.read(data);
    }
}
