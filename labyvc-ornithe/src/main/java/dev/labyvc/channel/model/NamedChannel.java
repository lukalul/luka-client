package dev.labyvc.channel.model;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.protocol.property.ChannelProperty;
import dev.labyvc.util.SessionHelper;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

public final class NamedChannel extends Channel {
    public NamedChannel(UUID id) { super(id); }

    @Override public String getName() {
        return (String) properties.properties.get(ChannelProperty.NAME);
    }

    @Override public boolean isOwner() {
        UUID owner = (UUID) properties.properties.get(ChannelProperty.OWNER);
        Session session = VoiceChatModule.INSTANCE.getSessionManager().session;
        if (session == null) session = Minecraft.getMinecraft().getSession();
        return owner != null && Objects.equals(owner, SessionHelper.resolveSessionUuid(session));
    }
}
