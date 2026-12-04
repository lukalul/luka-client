package dev.labyvc.client.session;

import java.util.UUID;
import dev.labyvc.client.user.VoiceUserInfo;

public interface VoiceSessionListener {
    void onAuthenticated(boolean success);
    void onModeratorWarning(String message);
    void onDisconnect(dev.labyvc.protocol.type.ConnectionState state, String reason);
    void onUserInfo(UUID userId, com.google.gson.JsonObject info);
    void onAudio(UUID senderId, byte[] data);
}
