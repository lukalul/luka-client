package dev.labyvc.protocol.packet.clientbound;

import java.util.UUID;
import dev.labyvc.protocol.property.ChannelProperties;
import dev.labyvc.protocol.property.UserProperties;

public class ShownChannelEntry {
    public UUID channelId;
    public ChannelProperties properties;

    public ShownChannelEntry(UUID channelId, ChannelProperties properties) {
        this.channelId = channelId;
        this.properties = properties;
    }
}
