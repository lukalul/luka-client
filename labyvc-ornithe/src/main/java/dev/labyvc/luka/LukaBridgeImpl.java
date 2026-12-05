package dev.labyvc.luka;

import dev.cbui.Cbui;
import dev.cbui.gui.ModuleMenu;
import dev.cbui.hud.HudManager;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * Only loaded by {@link LukaBridge} when {@code cbui} is verified present.
 */
public final class LukaBridgeImpl {
    private static LukaVoiceChatModule registeredModule;
    private static boolean fallbackAttempted;

    private LukaBridgeImpl() {}

    static void markRegistered(LukaVoiceChatModule module) {
        registeredModule = module;
    }

    private static void ensureRegistered() {
        if (registeredModule != null || fallbackAttempted) return;
        fallbackAttempted = true;
        try {
            HudManager hud = Cbui.hud();
            if (hud == null) return;
            Object existing = hud.find("Voice Chat");
            if (existing instanceof LukaVoiceChatModule) {
                registeredModule = (LukaVoiceChatModule) existing;
                return;
            }
            LukaVoiceChatModule module = new LukaVoiceChatModule();
            try {
                hud.registerExternal(module);
            } catch (NoSuchMethodError oldCbui) {
                Field f = HudManager.class.getDeclaredField("modules");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) f.get(hud);
                list.add(module);
            }
            if (Cbui.config() != null) {
                Cbui.config().load(hud);
            }
            registeredModule = module;
        } catch (Throwable ignored) {
        }
    }

    public static void sync() {
        ensureRegistered();
        if (registeredModule != null) {
            registeredModule.syncFromCard();
        }
    }

    public static void onEnabledChanged(boolean enabled) {
        if (registeredModule != null) {
            registeredModule.pushEnabledToCard(enabled);
        }
    }

    public static boolean openMenu() {
        ensureRegistered();
        try {
            ModuleMenu menu;
            try {
                menu = new ModuleMenu(null, false).openModule("Voice Chat");
            } catch (NoSuchMethodError oldCbui) {
                menu = new ModuleMenu();
            }
            Minecraft.getMinecraft().displayGuiScreen(menu);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
