package dev.labyvc.protocol.packet.clientbound;

import java.util.UUID;
import dev.labyvc.protocol.property.ChannelProperties;
import dev.labyvc.protocol.property.UserProperties;

public class AddedUserEntry {
    public UUID userId;
    public UUID channelId;
    public UserProperties properties;

    public AddedUserEntry(UUID userId, UUID channelId, UserProperties properties) {
        this.userId = userId;
        this.channelId = channelId;
        this.properties = properties;
    }
}
