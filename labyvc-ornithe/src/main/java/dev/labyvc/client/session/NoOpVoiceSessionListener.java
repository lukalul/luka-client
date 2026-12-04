package dev.labyvc.client.session;

import java.util.UUID;
import dev.labyvc.client.user.VoiceUserInfo;

public class NoOpVoiceSessionListener implements VoiceSessionListener {
    public void onAuthenticated(boolean success) {}
    public void onModeratorWarning(String message) {}
    public void onDisconnect(dev.labyvc.protocol.type.ConnectionState state, String reason) {}
    public void onUserInfo(UUID userId, com.google.gson.JsonObject info) {}
    public void onAudio(UUID senderId, byte[] data) {}
}
