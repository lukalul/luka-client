package dev.labyvc.protocol.packet.serverbound;

import dev.labyvc.protocol.packet.ServerboundVoicePacket;
import dev.labyvc.protocol.property.PropertyContainer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

public final class ServerboundPropertiesPacket extends ServerboundVoicePacket {
    public final UUID target;
    public final PropertyContainer<?> properties;
    public ServerboundPropertiesPacket(UUID target, PropertyContainer<?> properties) { this.target = target; this.properties = properties; }
    @Override public void write(ByteArrayOutputStream out, int version) throws IOException {
        writeUUID(target, out);
        properties.write(out);
    }
}
