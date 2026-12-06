package dev.labyvc;

import dev.labyvc.audio.VoiceAudioManager;
import dev.labyvc.audio.device.DeviceInfo;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.channel.VoiceChatController;
import dev.labyvc.channel.VoiceUser;
import dev.labyvc.channel.model.Channel;
import dev.labyvc.channel.model.DefaultChannel;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.client.VoiceSessionManager;
import dev.labyvc.client.session.VoiceSessionHandler;
import dev.labyvc.client.user.VoiceUserInfoCache;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.protocol.packet.serverbound.ServerboundDisconnectPacket;
import dev.labyvc.protocol.property.ChannelProperty;
import dev.labyvc.protocol.type.ConnectionState;
import dev.labyvc.util.LogLevel;
import dev.labyvc.util.MinecraftInstance;
import dev.labyvc.util.ModLog;
import java.net.IDN;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.multiplayer.ServerAddress;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.Session;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

public final class VoiceChatModule implements MinecraftInstance {
    public static VoiceChatModule INSTANCE;
    public final VoiceChatSettings settings = new VoiceChatSettings();
    public VoiceSessionHandler sessionHandler;
    public VoiceSessionManager sessionManager;
    public VoiceUserInfoCache userInfoCache;
    public AudioStreamManager audioStreamManager;
    public VoiceAudioManager audioManager;
    public VoiceChatController controller;
    public KeyBinding pushToTalkBinding;

    public final AtomicBoolean playersDirty = new AtomicBoolean();
    public final Set<UUID> watchedPlayers = ConcurrentHashMap.newKeySet();
    public int playerUpdateTicks;
    public long updateDeadline;
    private long deviceRetryDeadline;
    private boolean initializedAudio;

    public VoiceChatModule() {
        INSTANCE = this;
    }

    public boolean isEnabled() {
        return settings.enabled;
    }

    public void setEnabled(boolean enable) {
        if (settings.enabled == enable) return;
        settings.enabled = enable;
        settings.save();
        dev.labyvc.luka.LukaBridge.onEnabledChanged(enable);
        if (enable) onEnable();
        else onDisable();
    }

    public boolean isPushToTalkDown() {
        if (mc.currentScreen != null) return false;
        int code = pushToTalkBinding != null ? pushToTalkBinding.getKeyCode() : settings.pushToTalkKey;
        if (code == 0) return false;
        try {
            return code < 0 ? Mouse.isButtonDown(code + 100) : Keyboard.isKeyDown(code);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public VoiceUserInfoCache getUserInfoCache() {
        if (userInfoCache == null) userInfoCache = new VoiceUserInfoCache();
        return userInfoCache;
    }

    public VoiceAudioManager getAudioManager() {
        if (audioManager == null) {
            initializedAudio = true;
            audioManager = new VoiceAudioManager();
        }
        return audioManager;
    }

    public VoiceChatController getController() {
        if (controller == null) {
            controller = new VoiceChatController();
            VoiceChatController.INSTANCE = controller;
        }
        return controller;
    }

    public AudioStreamManager getAudioStreamManager() {
        if (audioStreamManager == null) {
            VoiceSessionManager manager = getSessionManager();
            VoiceUserInfoCache cache = getUserInfoCache();
            audioStreamManager = new AudioStreamManager(manager, cache, getController());
        }
        return audioStreamManager;
    }

    public VoiceSessionHandler getSessionHandler() {
        if (sessionHandler == null) {
            sessionHandler = new VoiceSessionHandler(this, getUserInfoCache(), getController());
        }
        return sessionHandler;
    }

    public VoiceSessionManager getSessionManager() {
        if (sessionManager == null) sessionManager = new VoiceSessionManager(getSessionHandler());
        return sessionManager;
    }

    public static ServerAddress getServerAddress() {
        return mc.getCurrentServerData() == null ? null
                : ServerAddress.fromString(mc.getCurrentServerData().serverIP);
    }

    public void updateVoiceServer(boolean currentServer) {
        VoiceSessionManager manager = getSessionManager();
        if (manager.client.udpClient == null
                || !manager.client.udpClient.open.get()
                || !manager.handler.authenticated) return;
        ServerAddress address = currentServer ? getServerAddress() : null;
        String ip = address != null ? address.getIP() : "";
        int port = address != null ? address.getPort() : 25565;
        ModLog.log(LogLevel.INFO, true, "Updating voice chat server: {}:{}", IDN.toASCII(ip), port);
        getSessionManager().sender.sendServerAddress(ip, port);
        VoiceChatController channels = getController();
        Channel channel = channels.channelRegistry.channels.get(channels.currentChannelId);
        if (channel == null || channel instanceof DefaultChannel || !channel.isOwner()) return;
        channel.properties.set(ChannelProperty.SERVER_ADDRESS, IDN.toASCII(ip) + ":" + port);
        getSessionManager().sender.client.sendProperties(channel.id, channel.properties);
    }

    public void updatePlayers() {
        VoiceAudioManager audio = getAudioManager();
        if ((audio.captureDevice == null || audio.outputDevice == null)
                && System.currentTimeMillis() >= deviceRetryDeadline) {
            deviceRetryDeadline = System.currentTimeMillis() + 5000L;
            audio.selectInitialDevices();
        }
        VoiceSessionManager manager = getSessionManager();
        if (manager.handler.authenticated) {
            if (playersDirty.get() || ++playerUpdateTicks > 100) {
                playersDirty.set(false);
                playerUpdateTicks = 0;
                Set<UUID> ids = new HashSet<>();
                if (mc.thePlayer != null && mc.theWorld != null) {
                    for (EntityPlayer player : mc.theWorld.playerEntities) {
                        if (player.getUniqueID() != null) ids.add(player.getUniqueID());
                    }
                }
                VoiceChatController channels = getController();
                if (channels.hasActiveChannel()) {
                    Channel channel = channels.channelRegistry.channels.get(channels.currentChannelId);
                    if (channel != null) {
                        for (VoiceUser user : channel.users.objects) {
                            if (user.id != null) ids.add(user.id);
                        }
                    }
                }
                ids.addAll(watchedPlayers);
                manager.sender.client.requestUserInfo(ids.toArray(new UUID[0]));
            }
        }
        if (manager.client.udpClient != null && manager.client.udpClient.open.get()) {
            updateDeadline = System.currentTimeMillis() + 4000L;
        } else if (System.currentTimeMillis() >= updateDeadline) {
            updateDeadline = System.currentTimeMillis() + 4000L;
            if (manager.session == null && mc.getSession() != null) {
                manager.switchSession(mc.getSession());
            }
            manager.reconnect();
        }
        getAudioStreamManager().update();
    }

    public void reconnect() {
        if (!isEnabled()) return;
        getSessionManager().switchSession(mc.getSession());
        getSessionManager().reconnect();
        updateVoiceServer(true);
        playersDirty.set(true);
    }

    public void disconnect() {
        if (sessionManager == null) return;
        VoiceChatClient client = getSessionManager().client;
        if (client.udpClient != null) {
            try {
                client.udpClient.sendPacket(new ServerboundDisconnectPacket("Disconnected from server"),
                        client.udpClient.connection, null);
            } catch (Exception ignored) {
            }
            client.udpClient.setState(ConnectionState.DISCONNECT);
        }
        updateVoiceServer(false);
    }

    public void onTick() {
        if (!isEnabled()) return;
        if (!initializedAudio && mc.theWorld == null && !settings.micTester) {
            // Defer opening audio devices until in-world or mic tester is active, or open on first world tick
            return;
        }
        updatePlayers();
    }

    public void onServerConnectAttempt() {
        if (!isEnabled()) return;
        updateVoiceServer(true);
    }

    public void onServerJoinComplete() {
        if (!isEnabled()) return;
        reconnect();
    }

    public void onDisconnectTeardown() {
        if (!isEnabled()) return;
        disconnect();
    }

    public void onWorldReset() {
    }

    public void onAuthenticated(Session session) {
        if (!isEnabled()) return;
        ModLog.log(LogLevel.INFO, true, "Authenticated in VoiceChat: {}",
                session.getProfile() != null ? session.getProfile().getName() : session.getUsername());
        playersDirty.set(true);
    }

    public void onEnable() {
        deviceRetryDeadline = System.currentTimeMillis() + 5000L;
        getAudioManager().getDevices(DeviceType.INPUT);
        getAudioManager().getDevices(DeviceType.OUTPUT);
        if (getSessionManager().session == null && mc.getSession() != null) {
            getSessionManager().switchSession(mc.getSession());
        }
        getSessionManager().reconnect();
        updateVoiceServer(true);
    }

    public void onDisable() {
        disconnect();
        if (audioStreamManager != null) {
            audioStreamManager.clear();
        }
    }

    public boolean toggleMute(UUID playerId) {
        if (playerId == null) return false;
        if (watchedPlayers.contains(playerId)) {
            watchedPlayers.remove(playerId);
            return false;
        }
        watchedPlayers.add(playerId);
        return true;
    }

    public void selectDeviceByIndexOrName(DeviceType type, String query) throws Exception {
        VoiceAudioManager audio = getAudioManager();
        audio.refresh(type);
        List<DeviceInfo> devices = audio.getDevices(type);
        if (devices.isEmpty()) throw new IllegalStateException("No " + type.name().toLowerCase() + " devices found");
        DeviceInfo chosen = null;
        try {
            int idx = Integer.parseInt(query.trim());
            if (idx >= 0 && idx < devices.size()) chosen = devices.get(idx);
        } catch (NumberFormatException ignored) {
        }
        if (chosen == null) {
            String lower = query.toLowerCase();
            for (DeviceInfo d : devices) {
                if (d.name.equalsIgnoreCase(query) || d.identifier.toString().equalsIgnoreCase(query)) {
                    chosen = d;
                    break;
                }
            }
            if (chosen == null) {
                for (DeviceInfo d : devices) {
                    if (d.name.toLowerCase().contains(lower)) {
                        chosen = d;
                        break;
                    }
                }
            }
        }
        if (chosen == null) throw new IllegalArgumentException("Device not found: " + query);
        audio.selectDevice(type, chosen.identifier.toString());
        settings.save();
    }
}
