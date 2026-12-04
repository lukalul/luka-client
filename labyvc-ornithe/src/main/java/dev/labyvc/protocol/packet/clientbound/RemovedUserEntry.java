package dev.labyvc.protocol.packet.clientbound;

import java.util.UUID;
import dev.labyvc.protocol.property.ChannelProperties;
import dev.labyvc.protocol.property.UserProperties;

public class RemovedUserEntry {
    public UUID userId;
    public UUID channelId;

    public RemovedUserEntry(UUID userId, UUID channelId) {
        this.userId = userId;
        this.channelId = channelId;
    }
}
