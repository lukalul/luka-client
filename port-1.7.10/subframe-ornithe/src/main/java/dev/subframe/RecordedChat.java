package dev.subframe;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.util.IChatComponent;

/**
 * Chat as the recording player saw it. Lines the server sent are in the recording already (chat packets); lines only this
 * client showed (mods, the game's own notices) are recorded as chat packets too. The open chat box and what was typed in
 * it are saved in the tick state and drawn over the replay's HUD; the arguments of sign-in commands are never saved.
 */
final class RecordedChat {
    /** True while the game adds a chat line the server sent (NetHandlerChatReplayMixin), on the game thread only. */
    private static boolean fromServer;
    /** Replay: the recording player's chat box this tick, or null while it was closed. */
    static volatile String open;
    /** At most this many characters of typed text are saved (the box takes 100; some mods allow more). */
    private static final int MAX_TYPED = 256;
    /** Commands whose arguments are passwords on some servers: only the command name is saved. */
    private static final Set<String> SECRET = new HashSet<>(Arrays.asList("login", "l", "log", "register", "reg",
            "changepassword", "changepass", "changepw", "cp", "unregister", "unreg", "auth", "2fa", "pass", "password", "premium"));

    private RecordedChat() {
    }

    static void serverLine(boolean on) {
        if (Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            fromServer = on;
        }
    }

    /** A line was added to the chat: one only this client showed is recorded as a chat packet (lines that replace others are left out). */
    static void onLine(IChatComponent line, int id) {
        Recorder r = Recorder.active;
        if (r == null || line == null || id != 0 || fromServer || Replay.active != null) {
            return;
        }
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            return;
        }
        r.ownPacket(new S02PacketChat(line));
    }

    /** What the chat box shows now, or null while it is closed (recording). */
    static String capture() {
        Minecraft mc = Minecraft.getMinecraft();
        if (!(mc.currentScreen instanceof GuiChat)) {
            return null;
        }
        String text;
        try {
            text = ((dev.subframe.mixin.GuiChatAccessor) mc.currentScreen).subframe$getInputField().getText();
        } catch (Throwable t) {
            text = "";
        }
        return hideSecrets(text == null ? "" : text.length() > MAX_TYPED ? text.substring(0, MAX_TYPED) : text);
    }

    /** "/login hunter2" becomes "/login *******": the command stays, its arguments do not. */
    static String hideSecrets(String text) {
        if (!text.startsWith("/")) {
            return text;
        }
        int space = text.indexOf(' ');
        if (space < 0) {
            return text;
        }
        String name = text.substring(1, space).toLowerCase(java.util.Locale.ROOT);
        int colon = name.lastIndexOf(':');
        if (colon >= 0) {
            name = name.substring(colon + 1);
        }
        if (!SECRET.contains(name)) {
            return text;
        }
        char[] stars = new char[text.length() - space - 1];
        Arrays.fill(stars, '*');
        return text.substring(0, space + 1) + new String(stars);
    }

    /** Replay: the open chat box with the recorded text, where the game draws its own (after the HUD). */
    static void draw() {
        String text = open;
        Minecraft mc = Minecraft.getMinecraft();
        if (text == null || Replay.active == null || mc.gameSettings.hideGUI || mc.currentScreen instanceof GuiChat) {
            return;
        }
        ScaledResolution sr = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int width = sr.getScaledWidth(), height = sr.getScaledHeight();
        Gui.drawRect(2, height - 14, width - 2, height - 2, Integer.MIN_VALUE);
        String shown = mc.fontRendererObj.trimStringToWidth(text, width - 12, true);
        boolean cursor = mc.ingameGUI.getUpdateCounter() / 6 % 2 == 0;
        mc.fontRendererObj.drawStringWithShadow(shown + (cursor ? "_" : ""), 4, height - 12, 0xE0E0E0);
    }
}
