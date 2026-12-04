package dev.labyvc.luka;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Reflection-safe bridge to Luka Client ({@code cbui}).
 * Never references {@code dev.cbui.*} directly so standalone Ornithe never triggers {@code NoClassDefFoundError}.
 */
public final class LukaBridge {
    private static final boolean CBUI_PRESENT = FabricLoader.getInstance().isModLoaded("cbui");
    private static boolean implResolved;
    private static boolean implFailed;
    private static Method mSync;
    private static Method mOnEnabledChanged;
    private static Method mOpenMenu;

    private LukaBridge() {}

    public static boolean isPresent() {
        return CBUI_PRESENT;
    }

    public static boolean isLukaLoaded() {
        return CBUI_PRESENT;
    }

    private static boolean ready() {
        if (!CBUI_PRESENT || implFailed) return false;
        if (!implResolved) {
            implResolved = true;
            try {
                Class<?> impl = Class.forName("dev.labyvc.luka.LukaBridgeImpl");
                mSync = impl.getMethod("sync");
                mOnEnabledChanged = impl.getMethod("onEnabledChanged", boolean.class);
                mOpenMenu = impl.getMethod("openMenu");
            } catch (Throwable t) {
                implFailed = true;
                return false;
            }
        }
        return true;
    }

    public static void sync() {
        if (!ready()) return;
        try {
            mSync.invoke(null);
        } catch (Throwable ignored) {
        }
    }

    public static void onEnabledChanged(boolean enabled) {
        if (!ready()) return;
        try {
            mOnEnabledChanged.invoke(null, enabled);
        } catch (Throwable ignored) {
        }
    }

    public static boolean openMenu() {
        if (!ready()) return false;
        try {
            return Boolean.TRUE.equals(mOpenMenu.invoke(null));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
