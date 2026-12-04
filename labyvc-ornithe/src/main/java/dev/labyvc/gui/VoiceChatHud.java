package dev.labyvc.gui;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.client.VoiceSessionManager;
import dev.labyvc.playback.AudioStream;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.playback.PlayerAudioStream;
import dev.labyvc.util.SessionHelper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;

/**
 * Shared HUD data collector and Simple Voice Chat-style HUD & status icon renderer.
 */
public final class VoiceChatHud {
    public static final ResourceLocation TALK_OUTLINE = new ResourceLocation("labyvc", "textures/gui/talk_outline.png");
    public static final ResourceLocation MICROPHONE_ICON = new ResourceLocation("labyvc", "textures/gui/microphone.png");
    public static final ResourceLocation MICROPHONE_OFF_ICON = new ResourceLocation("labyvc", "textures/gui/microphone_off.png");
    public static final ResourceLocation SPEAKER_OFF_ICON = new ResourceLocation("labyvc", "textures/gui/speaker_off.png");
    public static final ResourceLocation DISCONNECT_ICON = new ResourceLocation("labyvc", "textures/gui/disconnected.png");

    public static final int HEAD_BOX = 20;
    public static final int SKIN_SIZE = 16;
    public static final int ROW_STEP = 22;
    public static final int NAME_OFFSET_X = 24;
    public static final int NAME_OFFSET_Y = 6;
    public static final int ICON_SIZE = 16;

    private static final long TALK_OUTLINE_TIMEOUT_MS = 500L;
    private static final long TALK_HUD_TIMEOUT_MS = 5000L;

    private static final Map<UUID, Long> RECENT_TALK = new ConcurrentHashMap<>();

    public static final class Entry {
        public final UUID uuid;
        public final String name;
        public final ResourceLocation skin;
        public final boolean self;
        public final boolean muted;
        public final boolean talking;

        public Entry(UUID uuid, String name, ResourceLocation skin, boolean self, boolean muted, boolean talking) {
            this.uuid = uuid;
            this.name = name;
            this.skin = skin;
            this.self = self;
            this.muted = muted;
            this.talking = talking;
        }
    }

    private VoiceChatHud() {}

    public static void recordTalk(UUID playerId) {
        if (playerId != null) {
            RECENT_TALK.put(playerId, System.currentTimeMillis());
        }
    }

    public static void clearTalkCache() {
        RECENT_TALK.clear();
    }

    public static boolean isLocalTalking(VoiceChatModule mod) {
        if (mod == null) return false;
        if (mod.audioManager != null && mod.audioManager.microphone != null && mod.audioManager.microphone.isTalking()) {
            return true;
        }
        AudioStream local = mod.audioStreamManager != null ? mod.audioStreamManager.getLocalStream() : null;
        return local != null && local.isTalking();
    }

    public static List<Entry> collectEntries(Minecraft mc, boolean previewIfEmpty) {
        List<Entry> entries = new ArrayList<>();
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return entries;

        long now = System.currentTimeMillis();
        if (mc.thePlayer == null || mc.theWorld == null) {
            if (previewIfEmpty) {
                addPreviewEntries(mc, entries);
            }
            return entries;
        }

        UUID selfEntityId = mc.thePlayer.getUniqueID();
        UUID selfSessionId = SessionHelper.resolveSessionUuid(mc.getSession());
        AudioStreamManager streams = mod.getAudioStreamManager();
        for (PlayerAudioStream s : streams.streams.values()) {
            if (s.playerId != null && s.lastPacketTime > 0L) {
                Long prev = RECENT_TALK.get(s.playerId);
                if (prev == null || s.lastPacketTime > prev) {
                    RECENT_TALK.put(s.playerId, s.lastPacketTime);
                }
            }
        }

        Map<UUID, Entry> byId = new LinkedHashMap<>();

        if (mod.settings.displayAllPlayers) {
            boolean selfTalking = isLocalTalking(mod);
            byId.put(selfEntityId, new Entry(
                    selfEntityId,
                    resolveName(mc, selfEntityId, mc.thePlayer),
                    resolveSkin(mc, selfEntityId, mc.thePlayer),
                    true,
                    false,
                    selfTalking));

            for (EntityPlayer player : mc.theWorld.playerEntities) {
                if (player == mc.thePlayer) continue;
                UUID id = player.getUniqueID();
                if (id == null) continue;
                boolean muted = mod.watchedPlayers.contains(id);
                boolean talking = isPlayerTalking(streams, id, now);
                byId.put(id, new Entry(
                        id,
                        resolveName(mc, id, player),
                        resolveSkin(mc, id, player),
                        false,
                        muted,
                        talking));
            }
        }

        for (Map.Entry<UUID, Long> talkEntry : RECENT_TALK.entrySet()) {
            UUID id = talkEntry.getKey();
            long lastTalk = talkEntry.getValue();
            if (now - lastTalk >= TALK_HUD_TIMEOUT_MS) {
                RECENT_TALK.remove(id);
                continue;
            }
            if (id.equals(selfEntityId) || id.equals(selfSessionId)) {
                continue;
            }
            if (byId.containsKey(id)) continue;

            EntityPlayer entity = mc.theWorld.getPlayerEntityByUUID(id);
            boolean muted = mod.watchedPlayers.contains(id);
            boolean talking = (now - lastTalk) < TALK_OUTLINE_TIMEOUT_MS || isPlayerTalking(streams, id, now);
            byId.put(id, new Entry(
                    id,
                    resolveName(mc, id, entity),
                    resolveSkin(mc, id, entity),
                    false,
                    muted,
                    talking));
        }

        entries.addAll(byId.values());
        if (entries.isEmpty() && previewIfEmpty) {
            addPreviewEntries(mc, entries);
        }
        return entries;
    }

    private static boolean isPlayerTalking(AudioStreamManager streams, UUID id, long now) {
        if (id == null) return false;
        Long lastTalk = RECENT_TALK.get(id);
        if (lastTalk != null && (now - lastTalk) < TALK_OUTLINE_TIMEOUT_MS) {
            return true;
        }
        AudioStream stream = streams.get(id);
        return stream != null && stream.isTalking();
    }

    private static void addPreviewEntries(Minecraft mc, List<Entry> entries) {
        UUID selfId = mc.thePlayer != null ? mc.thePlayer.getUniqueID() : SessionHelper.resolveSessionUuid(mc.getSession());
        if (selfId == null) selfId = new UUID(0L, 0L);
        String selfName = mc.thePlayer != null ? mc.thePlayer.getName()
                : (mc.getSession() != null ? mc.getSession().getUsername() : "You");
        ResourceLocation selfSkin = mc.thePlayer != null ? resolveSkin(mc, selfId, mc.thePlayer)
                : DefaultPlayerSkin.getDefaultSkin(selfId);
        entries.add(new Entry(selfId, selfName, selfSkin, true, false, true));
        UUID mateId = new UUID(0L, 1L);
        entries.add(new Entry(mateId, "Teammate", DefaultPlayerSkin.getDefaultSkin(mateId), false, false, false));
    }

    public static ResourceLocation resolveSkin(Minecraft mc, UUID uuid, EntityPlayer entity) {
        if (entity instanceof AbstractClientPlayer) {
            ResourceLocation skin = ((AbstractClientPlayer) entity).getLocationSkin();
            if (skin != null) return skin;
        }
        if (mc.getNetHandler() != null && uuid != null) {
            NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(uuid);
            if (info != null && info.getLocationSkin() != null) {
                return info.getLocationSkin();
            }
        }
        return DefaultPlayerSkin.getDefaultSkin(uuid != null ? uuid : new UUID(0L, 0L));
    }

    private static String resolveName(Minecraft mc, UUID uuid, EntityPlayer entity) {
        if (entity != null) {
            if (entity.getDisplayName() != null) {
                return entity.getDisplayName().getFormattedText();
            }
            return entity.getName();
        }
        if (mc.getNetHandler() != null && uuid != null) {
            NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(uuid);
            if (info != null) {
                if (info.getDisplayName() != null) {
                    return info.getDisplayName().getFormattedText();
                }
                if (info.getGameProfile() != null && info.getGameProfile().getName() != null) {
                    return info.getGameProfile().getName();
                }
            }
        }
        return uuid != null ? uuid.toString().substring(0, 8) : "Player";
    }

    public static String connectionStatus() {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled()) return "Disabled";
        VoiceSessionManager sm = mod.getSessionManager();
        if (sm.client.udpClient == null || !sm.client.udpClient.open.get()) return "Disconnected";
        if (!sm.handler.authenticated) return "Authenticating...";
        return "Connected";
    }

    public static ResourceLocation activeStatusIcon(VoiceChatModule mod) {
        if (mod == null || !mod.isEnabled()) return null;
        boolean connected = "Connected".equals(connectionStatus());
        if (mod.settings.iconOnlyWhenSpeaking) {
            return (connected || mod.settings.micTester) && isLocalTalking(mod) ? MICROPHONE_ICON : null;
        }
        if (!connected) {
            return DISCONNECT_ICON;
        }
        if (mod.audioManager != null && (!mod.audioManager.isMicrophoneReady() || mod.settings.microphoneVolume == 0)) {
            return MICROPHONE_OFF_ICON;
        }
        if (isLocalTalking(mod)) {
            return MICROPHONE_ICON;
        }
        return null;
    }

    public static int[] computeBounds(Minecraft mc, boolean preview) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return new int[] {6, 6, 0, 0};
        List<Entry> entries = collectEntries(mc, preview);
        if (entries.isEmpty()) {
            return new int[] {mod.settings.hudX, mod.settings.hudY, 0, 0};
        }
        FontRenderer fr = mc.fontRendererObj;
        int width = 0;
        for (Entry e : entries) {
            int nw = fr != null ? fr.getStringWidth(e.name) : e.name.length() * 6;
            int rowW = NAME_OFFSET_X + nw;
            if (rowW > width) width = rowW;
        }
        int height = entries.size() * ROW_STEP - (ROW_STEP - HEAD_BOX);
        return new int[] {mod.settings.hudX, mod.settings.hudY, width, height};
    }

    public static int[] computeIconBounds(Minecraft mc) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        ScaledResolution sr = new ScaledResolution(mc);
        int sw = sr.getScaledWidth();
        int sh = sr.getScaledHeight();
        int ix = (mod != null && mod.settings.iconX >= 0) ? Math.min(Math.max(0, sw - ICON_SIZE), mod.settings.iconX) : 16;
        int iy = (mod != null && mod.settings.iconY >= 0) ? Math.min(Math.max(0, sh - ICON_SIZE), mod.settings.iconY) : Math.max(0, sh - 32);
        return new int[] {ix, iy, ICON_SIZE, ICON_SIZE};
    }

    public static void renderStandalone(float partialTicks) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled() || !mod.settings.hudEnabled) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || mc.gameSettings.showDebugInfo) return;
        renderAt(mod.settings.hudX, mod.settings.hudY, false, false);
    }

    public static void renderStatusIcon(float partialTicks) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled() || !mod.settings.showSpeakingIcon) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || mc.gameSettings.showDebugInfo) return;
        ResourceLocation icon = activeStatusIcon(mod);
        if (icon == null) return;
        int[] b = computeIconBounds(mc);
        drawIcon(mc, icon, b[0], b[1], false);
    }

    public static void renderStatusIconPreview(Minecraft mc, boolean showOutline) {
        int[] b = computeIconBounds(mc);
        drawIcon(mc, MICROPHONE_ICON, b[0], b[1], showOutline);
    }

    public static void drawIcon(Minecraft mc, ResourceLocation texture, int x, int y, boolean showOutline) {
        if (showOutline) {
            drawOutlineBox(x - 2, y - 2, ICON_SIZE + 4, ICON_SIZE + 4);
        }
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.enableAlpha();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(texture);
        Gui.drawScaledCustomSizeModalRect(x, y, 0.0F, 0.0F, 16, 16, ICON_SIZE, ICON_SIZE, 16.0F, 16.0F);
    }

    public static void drawPlayerHead(Minecraft mc, ResourceLocation skin, int x, int y, boolean talking, boolean muted) {
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.enableAlpha();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        if (talking) {
            mc.getTextureManager().bindTexture(TALK_OUTLINE);
            Gui.drawScaledCustomSizeModalRect(x, y, 0.0F, 0.0F, 10, 10, HEAD_BOX, HEAD_BOX, 16.0F, 16.0F);
        }

        ResourceLocation tex = skin != null ? skin : DefaultPlayerSkin.getDefaultSkinLegacy();
        mc.getTextureManager().bindTexture(tex);
        Gui.drawScaledCustomSizeModalRect(x + 2, y + 2, 8.0F, 8.0F, 8, 8, SKIN_SIZE, SKIN_SIZE, 64.0F, 64.0F);
        Gui.drawScaledCustomSizeModalRect(x + 2, y + 2, 40.0F, 8.0F, 8, 8, SKIN_SIZE, SKIN_SIZE, 64.0F, 64.0F);

        if (muted) {
            mc.getTextureManager().bindTexture(SPEAKER_OFF_ICON);
            Gui.drawScaledCustomSizeModalRect(x + 12, y + 12, 0.0F, 0.0F, 16, 16, 8, 8, 16.0F, 16.0F);
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void renderAt(int x, int y, boolean preview, boolean showOutline) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer fr = mc.fontRendererObj;
        if (fr == null) return;

        List<Entry> entries = collectEntries(mc, preview);
        if (entries.isEmpty()) return;

        if (showOutline) {
            int maxW = 0;
            for (Entry e : entries) {
                int w = NAME_OFFSET_X + fr.getStringWidth(e.name);
                if (w > maxW) maxW = w;
            }
            int totalH = entries.size() * ROW_STEP - (ROW_STEP - HEAD_BOX);
            drawOutlineBox(x - 3, y - 3, maxW + 6, totalH + 6);
        }

        int cy = y;
        for (Entry e : entries) {
            drawPlayerHead(mc, e.skin, x, cy, e.talking, e.muted);
            fr.drawStringWithShadow(e.name, x + NAME_OFFSET_X, cy + NAME_OFFSET_Y, 0xFFFFFFFF);
            cy += ROW_STEP;
        }
    }

    private static void drawOutlineBox(int x, int y, int w, int h) {
        Gui.drawRect(x, y, x + w, y + h, 0x45000000);
        Gui.drawRect(x, y, x + w, y + 1, 0x90FFFFFF);
        Gui.drawRect(x, y + h - 1, x + w, y + h, 0x90FFFFFF);
        Gui.drawRect(x, y, x + 1, y + h, 0x90FFFFFF);
        Gui.drawRect(x + w - 1, y, x + w, y + h, 0x90FFFFFF);
    }
}
