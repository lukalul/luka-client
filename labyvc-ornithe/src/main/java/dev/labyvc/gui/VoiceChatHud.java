package dev.labyvc.gui;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.client.VoiceSessionManager;
import dev.labyvc.playback.AudioStream;
import dev.labyvc.playback.AudioStreamManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.entity.player.EntityPlayer;

/**
 * Shared HUD data collector and standalone HUD renderer.
 */
public final class VoiceChatHud {
    public static final class Entry {
        public final String name;
        public final boolean self;
        public final boolean muted;
        public final boolean talking;
        public final float level;

        public Entry(String name, boolean self, boolean muted, boolean talking, float level) {
            this.name = name;
            this.self = self;
            this.muted = muted;
            this.talking = talking;
            this.level = level;
        }
    }

    private VoiceChatHud() {}

    public static List<Entry> collectEntries(Minecraft mc, boolean previewIfEmpty) {
        List<Entry> entries = new ArrayList<>();
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return entries;
        if (mc.thePlayer == null || mc.theWorld == null) {
            if (previewIfEmpty) {
                entries.add(new Entry(mc.getSession() != null ? mc.getSession().getUsername() : "You", true, false, true, 0.7f));
                entries.add(new Entry("Teammate", false, false, false, 0.0f));
            }
            return entries;
        }
        AudioStreamManager streams = mod.getAudioStreamManager();
        AudioStream local = streams.getLocalStream();
        if (local != null || mod.settings.displayAllPlayers) {
            entries.add(new Entry(mc.thePlayer.getName(), true, false, local != null && local.isTalking(), peakLevel(local)));
        }
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (player == mc.thePlayer) continue;
            AudioStream stream = player.getUniqueID() != null ? streams.get(player.getUniqueID()) : null;
            boolean known = player.getUniqueID() != null && mod.getUserInfoCache().get(player.getUniqueID()) != null;
            if (stream != null || known || mod.settings.displayAllPlayers) {
                boolean muted = player.getUniqueID() != null && mod.watchedPlayers.contains(player.getUniqueID());
                boolean talking = stream != null && stream.isTalking();
                entries.add(new Entry(player.getName(), false, muted, talking, peakLevel(stream)));
            }
        }
        if (entries.isEmpty() && previewIfEmpty) {
            entries.add(new Entry(mc.thePlayer.getName(), true, false, true, 0.7f));
            entries.add(new Entry("Teammate", false, false, false, 0.0f));
        }
        return entries;
    }

    private static float peakLevel(AudioStream stream) {
        if (stream == null || !stream.isTalking() || stream.levelMeter.levels == null) return 0.0f;
        float[] levels = stream.levelMeter.levels;
        float max = 0.0f;
        for (int i = 0; i < levels.length; i += 8) {
            float v = Math.abs(levels[i]);
            if (v > max) max = v;
        }
        return Math.min(1.0f, max * 1.5f);
    }

    public static String connectionStatus() {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled()) return "Disabled";
        VoiceSessionManager sm = mod.getSessionManager();
        if (sm.client.udpClient == null || !sm.client.udpClient.open.get()) return "Disconnected";
        if (!sm.handler.authenticated) return "Authenticating...";
        return "Connected";
    }

    public static int[] computeBounds(Minecraft mc, boolean preview) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return new int[] {6, 6, 136, 32};
        FontRenderer fr = mc.fontRendererObj;
        List<Entry> entries = collectEntries(mc, preview);
        int pad = 5;
        int rowStep = 11;
        int dotSize = 4;
        int barW = 28;
        int fh = fr != null ? fr.FONT_HEIGHT : 9;

        String status = connectionStatus();
        boolean connected = preview || "Connected".equals(status);
        String header = "Voice Chat \u00a77(" + entries.size() + ")";

        int width = Math.max(132, (fr != null ? fr.getStringWidth(header) : 80) + pad * 2 + 8);
        if (!connected) {
            width = Math.max(width, (fr != null ? fr.getStringWidth(status) : 70) + pad * 2);
        } else {
            for (Entry e : entries) {
                int nw = fr != null ? fr.getStringWidth(e.name) : e.name.length() * 6;
                int needed = pad * 2 + dotSize + 5 + nw + 10 + barW;
                if (needed > width) width = needed;
            }
        }

        int bodyRows = connected ? Math.max(1, entries.size()) : 1;
        int bodyHeight = (bodyRows - 1) * rowStep + fh;
        int height = pad + 12 + bodyHeight + pad;
        return new int[] {mod.settings.hudX, mod.settings.hudY, width, height};
    }

    public static void renderStandalone(float partialTicks) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null || !mod.isEnabled() || !mod.settings.hudEnabled) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || mc.gameSettings.showDebugInfo) return;
        renderAt(mod.settings.hudX, mod.settings.hudY, false, false);
    }

    public static void renderAt(int x, int y, boolean preview, boolean showOutline) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer fr = mc.fontRendererObj;
        if (fr == null) return;

        List<Entry> entries = collectEntries(mc, preview);
        int pad = 5;
        int rowStep = 11;
        int dotSize = 4;
        int barW = 28;
        int fh = fr.FONT_HEIGHT;

        String status = connectionStatus();
        boolean connected = preview || "Connected".equals(status);
        String header = "Voice Chat \u00a77(" + entries.size() + ")";

        int width = Math.max(132, fr.getStringWidth(header) + pad * 2 + 8);
        if (!connected) {
            width = Math.max(width, fr.getStringWidth(status) + pad * 2);
        } else {
            for (Entry e : entries) {
                int needed = pad * 2 + dotSize + 5 + fr.getStringWidth(e.name) + 10 + barW;
                if (needed > width) width = needed;
            }
        }

        int bodyRows = connected ? Math.max(1, entries.size()) : 1;
        int bodyHeight = (bodyRows - 1) * rowStep + fh;
        int height = pad + 12 + bodyHeight + pad;

        Gui.drawRect(x, y, x + width, y + height, 0x90100C16);
        if (showOutline) {
            Gui.drawRect(x, y, x + width, y + 1, 0x80FFFFFF);
            Gui.drawRect(x, y + height - 1, x + width, y + height, 0x80FFFFFF);
            Gui.drawRect(x, y, x + 1, y + height, 0x80FFFFFF);
            Gui.drawRect(x + width - 1, y, x + width, y + height, 0x80FFFFFF);
        }

        int cy = y + pad;
        fr.drawStringWithShadow(header, x + pad, cy, 0xFFFFFFFF);
        cy += 12;

        if (!connected) {
            fr.drawStringWithShadow("\u00a7c" + status, x + pad, cy, 0xFFFF6B6B);
            return;
        }
        if (entries.isEmpty()) {
            fr.drawStringWithShadow("\u00a77No speakers nearby", x + pad, cy, 0xFF9EA4B0);
            return;
        }
        for (Entry e : entries) {
            int dotColor = e.muted ? 0xFFFF5555 : (e.talking ? 0xFF55FF55 : 0xFF7D8390);
            int dotY = cy + (fh - dotSize) / 2;
            Gui.drawRect(x + pad, dotY, x + pad + dotSize, dotY + dotSize, dotColor);

            String label = fr.trimStringToWidth(e.name, width - pad * 2 - dotSize - barW - 14);
            fr.drawStringWithShadow(label, x + pad + dotSize + 5, cy, e.self ? 0xFFB57BFF : 0xFFFFFFFF);

            int barX = x + width - pad - barW;
            int barY = cy + (fh - 3) / 2;
            Gui.drawRect(barX, barY, barX + barW, barY + 3, 0x38FFFFFF);
            int fill = (int) (barW * e.level);
            if (fill > 0) {
                Gui.drawRect(barX, barY, barX + fill, barY + 3, e.muted ? 0xFFFF5555 : 0xFF55FF55);
            }
            cy += rowStep;
        }
    }
}
