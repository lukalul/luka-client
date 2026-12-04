package dev.labyvc.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatComponentText;

public final class ChatNotify {
    private ChatNotify() {}

    public static void info(String message) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            mc.addScheduledTask(() -> {
                if (mc.thePlayer != null) {
                    mc.thePlayer.addChatMessage(new ChatComponentText("\u00a75[LabyVC] \u00a77" + message));
                }
            });
        }
    }

    public static void error(String message) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null) {
            mc.addScheduledTask(() -> {
                if (mc.thePlayer != null) {
                    mc.thePlayer.addChatMessage(new ChatComponentText("\u00a75[LabyVC] \u00a7c" + message));
                }
            });
        }
    }
}
