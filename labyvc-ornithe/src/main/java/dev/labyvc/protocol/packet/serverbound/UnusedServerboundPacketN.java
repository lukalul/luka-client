package dev.labyvc.protocol.packet.serverbound;

import dev.labyvc.protocol.packet.ServerboundVoicePacket;
import java.io.ByteArrayOutputStream;

public final class UnusedServerboundPacketN extends ServerboundVoicePacket {
    @Override public void write(ByteArrayOutputStream out, int version) { }
}
