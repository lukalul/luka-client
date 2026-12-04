package dev.labyvc;

import dev.labyvc.gui.VoiceChatHud;
import dev.labyvc.gui.VoiceChatHudMoveScreen;
import dev.labyvc.gui.VoiceChatScreen;
import dev.labyvc.luka.LukaBridge;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class LabyVcMod implements ClientModInitializer {
    public static final String MOD_ID = "labyvc";
    public static final String AUTHOR = "0ryz";
    public static final Logger LOGGER = LogManager.getLogger("LabyVC");

    private static boolean bootstrapped;
    private static boolean keyRegistered;
    // 0 = none, 1 = auto settings, 2 = standalone settings, 3 = move HUD
    private static volatile int pendingScreenRequest;

    public static synchronized void ensureBootstrapped() {
        if (bootstrapped) return;
        bootstrapped = true;
        VoiceChatModule mod = new VoiceChatModule();
        File configDir = FabricLoader.getInstance().getConfigDir().toFile();
        mod.settings.init(configDir);
    }

    public static void requestOpenScreen(boolean forceStandalone) {
        pendingScreenRequest = forceStandalone ? 2 : 1;
    }

    public static void requestMoveHud() {
        pendingScreenRequest = 3;
    }

    @Override
    public void onInitializeClient() {
        ensureBootstrapped();
        LOGGER.info("[LabyVC] Initialized LabyMod Voice Chat by {}", AUTHOR);
    }

    private static void ensureKeyBinding() {
        if (keyRegistered) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.gameSettings == null) return;
        keyRegistered = true;
        if (LukaBridge.isPresent()) return;
        try {
            VoiceChatModule mod = VoiceChatModule.INSTANCE;
            KeyBinding ptt = new KeyBinding("Push to Talk", mod.settings.pushToTalkKey, "LabyMod Voice Chat");
            File options = new File(mc.mcDataDir, "options.txt");
            if (options.isFile()) {
                for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
                    if (line.startsWith("key_Push to Talk:")) {
                        try {
                            int saved = Integer.parseInt(line.substring("key_Push to Talk:".length()).trim());
                            ptt.setKeyCode(saved);
                            mod.settings.pushToTalkKey = saved;
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
            KeyBinding[] old = mc.gameSettings.keyBindings;
            KeyBinding[] updated = Arrays.copyOf(old, old.length + 1);
            updated[old.length] = ptt;
            mc.gameSettings.keyBindings = updated;
            KeyBinding.resetKeyBindingArrayAndHash();
            mod.pushToTalkBinding = ptt;
        } catch (Throwable ignored) {
        }
    }

    public static void onClientTick() {
        ensureBootstrapped();
        ensureKeyBinding();
        LukaBridge.sync();

        int req = pendingScreenRequest;
        if (req != 0) {
            pendingScreenRequest = 0;
            if (req == 3) {
                Minecraft.getMinecraft().displayGuiScreen(new VoiceChatHudMoveScreen(null));
                return;
            }
            if (req == 1 && LukaBridge.openMenu()) {
                return;
            }
            Minecraft.getMinecraft().displayGuiScreen(new VoiceChatScreen());
        }

        if (VoiceChatModule.INSTANCE != null) {
            if (!LukaBridge.isPresent() && VoiceChatModule.INSTANCE.pushToTalkBinding != null) {
                int code = VoiceChatModule.INSTANCE.pushToTalkBinding.getKeyCode();
                if (VoiceChatModule.INSTANCE.settings.pushToTalkKey != code) {
                    VoiceChatModule.INSTANCE.settings.pushToTalkKey = code;
                    VoiceChatModule.INSTANCE.settings.save();
                }
            }
            VoiceChatModule.INSTANCE.onTick();
        }
    }

    public static void onRenderOverlay(float partialTicks) {
        if (!LukaBridge.isPresent()) {
            VoiceChatHud.renderStandalone(partialTicks);
        }
        VoiceChatHud.renderStatusIcon(partialTicks);
    }

    public static void onConnect() {
        if (VoiceChatModule.INSTANCE != null) VoiceChatModule.INSTANCE.onServerConnectAttempt();
    }

    public static void onJoinGame() {
        if (VoiceChatModule.INSTANCE != null) VoiceChatModule.INSTANCE.onServerJoinComplete();
    }

    public static void onDisconnect() {
        VoiceChatHud.clearTalkCache();
        if (VoiceChatModule.INSTANCE != null) VoiceChatModule.INSTANCE.onDisconnectTeardown();
    }

    public static void onWorldChange() {
        VoiceChatHud.clearTalkCache();
        if (VoiceChatModule.INSTANCE != null) VoiceChatModule.INSTANCE.onWorldReset();
    }
}
