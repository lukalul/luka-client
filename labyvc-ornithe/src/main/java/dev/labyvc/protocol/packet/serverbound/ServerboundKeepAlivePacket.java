package dev.labyvc.protocol.packet.serverbound;

import dev.labyvc.protocol.packet.ServerboundVoicePacket;
import dev.labyvc.protocol.type.VoiceProtocolEnumH;
import java.io.ByteArrayOutputStream;

public final class ServerboundKeepAlivePacket extends ServerboundVoicePacket {
    public ServerboundKeepAlivePacket() { reliability = VoiceProtocolEnumH.UDP; }
    @Override public void write(ByteArrayOutputStream out, int version) {}
}
