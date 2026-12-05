package dev.labyvc.protocol.packet.serverbound;

import dev.labyvc.protocol.packet.ServerboundVoicePacket;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import dev.labyvc.protocol.type.VoiceProtocolEnumH;

public final class ServerboundAudioPacket extends ServerboundVoicePacket {
    public final byte[] data;
    public ServerboundAudioPacket(byte[] data) {
        reliability = dev.labyvc.protocol.type.VoiceProtocolEnumH.UDP;
        this.data = data;
    }
    @Override public void write(ByteArrayOutputStream out, int version) throws IOException {
        writeInt(data.length, out);
        out.write(data);
    }
}
