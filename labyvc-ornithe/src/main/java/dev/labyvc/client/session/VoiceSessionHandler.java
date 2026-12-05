package dev.labyvc.client.session;

import com.google.gson.JsonObject;
import dev.labyvc.VoiceChatModule;
import dev.labyvc.channel.VoiceChatController;
import dev.labyvc.client.VoiceSessionManager;
import dev.labyvc.client.user.MuteReason;
import dev.labyvc.client.user.VoiceUserInfo;
import dev.labyvc.client.user.VoiceUserInfoCache;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.protocol.type.ConnectionState;
import dev.labyvc.util.ChatNotify;
import java.nio.ByteBuffer;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.util.Session;

public final class VoiceSessionHandler implements VoiceSessionListener {
    public final VoiceChatModule module;
    public final VoiceUserInfoCache users;
    public final VoiceChatController controller;
    public VoiceSessionManager sessionManager;
    public AudioStreamManager audioStreams;
    public String disconnectReason;
    public boolean authenticated;

    public VoiceSessionHandler(VoiceChatModule module, VoiceUserInfoCache users, VoiceChatController controller) {
        this.module = module;
        this.users = users;
        this.controller = controller;
    }

    @Override public void onAuthenticated(boolean success) {
        if (sessionManager == null) sessionManager = VoiceChatModule.INSTANCE.getSessionManager();
        Session session = sessionManager.session;
        if (session == null) throw new IllegalStateException("Session is null");
        if (session.getProfile() != null && session.getProfile().getId() != null) {
            users.getOrCreate(session.getProfile().getId());
        }
        authenticated = true;
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.getCurrentServerData() != null) {
            sessionManager.sender.sendServerAddress(ServerAddress.fromString(minecraft.getCurrentServerData().serverIP));
        }
        VoiceChatController channels = VoiceChatController.INSTANCE;
        if (channels != null && VoiceChatModule.INSTANCE.isEnabled()) {
            channels.currentChannelId = VoiceUserInfo.NO_CHANNEL;
            channels.channelRegistry.clear();
        }
        if (VoiceChatModule.INSTANCE.isEnabled()) {
            VoiceChatModule.INSTANCE.onAuthenticated(session);
        }
    }

    @Override public void onModeratorWarning(String message) {
        String fallback = MuteReason.fromId(message);
        String display = message != null ? message : fallback;
        ChatNotify.error("LabyMod moderator warning: " + display);
    }

    @Override public void onDisconnect(ConnectionState state, String reason) {
        disconnectReason = state.name() + ": " + reason;
        authenticated = false;
        users.users.clear();
        VoiceChatController channels = VoiceChatController.INSTANCE;
        if (channels != null && VoiceChatModule.INSTANCE.isEnabled()) {
            channels.currentChannelId = VoiceUserInfo.NO_CHANNEL;
            channels.channelRegistry.clear();
        }
    }

    @Override public void onUserInfo(UUID userId, JsonObject info) {
        users.getOrCreate(userId).read(info);
    }

    @Override public void onAudio(UUID senderId, byte[] data) {
        if (VoiceChatModule.INSTANCE.settings.micTester) return;
        if (VoiceChatModule.INSTANCE.watchedPlayers.contains(senderId)) return;
        VoiceUserInfo info = users.get(senderId);
        if (info == null || info.isMuted()) return;
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long sequence = buffer.getLong();
        byte[] payload = new byte[buffer.remaining()];
        buffer.get(payload);
        if (audioStreams == null) audioStreams = VoiceChatModule.INSTANCE.getAudioStreamManager();
        audioStreams.accept(senderId, payload, sequence);
    }
}
