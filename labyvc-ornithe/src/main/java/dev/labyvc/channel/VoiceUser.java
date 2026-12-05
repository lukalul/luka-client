package dev.labyvc.channel;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.channel.registry.Identifiable;
import dev.labyvc.playback.VoicePlaybackState;
import dev.labyvc.protocol.property.UserProperties;
import java.util.UUID;

public final class VoiceUser implements Identifiable {
    public final UUID id;
    public final UserProperties properties;

    public VoiceUser(UUID id, UserProperties properties) {
        this.id = id;
        this.properties = properties;
    }

    @Override public UUID getId() { return id; }

    public VoicePlaybackState getAudioStream() {
        return VoiceChatModule.INSTANCE.getAudioStreamManager().getPlaybackState(id, true);
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (other == null || getClass() != other.getClass()) return false;
        return id.equals(((VoiceUser) other).id);
    }

    @Override public int hashCode() { return id.hashCode(); }
}
