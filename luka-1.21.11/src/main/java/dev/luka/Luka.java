package dev.luka;

import dev.luka.config.Config;
import dev.luka.gui.HudEditor;
import dev.luka.gui.LukaMenu;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.module.hud.CpsModule;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** luka for Minecraft 26.3: entry point and the hooks the mixins call. */
public final class Luka implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("luka");
    public static final String VERSION = "2.0.0";
    /** Right Shift, the luka menu key (GLFW key codes on 1.21.11; 26.x used SDL scancodes). */
    public static final int MENU_KEY = com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT;
    private static boolean configLoaded;

    @Override
    public void onInitializeClient() {
        Modules.init();
        LOG.info("luka " + VERSION + " for Minecraft 1.21.11: " + Modules.all().size() + " modules");
    }

    private static void ensureConfig() {
        if (!configLoaded && Minecraft.getInstance().gameDirectory != null) {
            configLoaded = true;
            dev.luka.config.OptimalPreset.noticeConfig(); // before load: was there a luka.json already?
            Config.load();
            dev.luka.config.OptimalPreset.firstLaunch();
        }
    }

    /**
     * 26.x needed the window's text input switched on for luka's own text boxes. 1.21.11 (GLFW) always delivers typed
     * characters, so there is nothing to do; kept so the shared screens need no change.
     */
    public static void textInput(Object owner, boolean on) {
    }

    /** End of every client tick. */
    public static void tick() {
        ensureConfig();
        for (Module m : Modules.all()) {
            try {
                m.tick();
            } catch (Throwable t) {
                report("tick " + m.name(), t);
            }
        }
    }

    /** After the vanilla HUD: luka's HUD boxes. */
    public static void hud(GuiGraphics g) {
        ensureConfig();
        Minecraft mc = Minecraft.getInstance();
        boolean free = mc.screen == null;
        for (Module m : Modules.all()) {
            if (m instanceof HudModule hm) {
                int code = hm.holdKey.code();
                hm.hold(free && code != 0 && isDown(code));
            }
        }
        try {
            dev.luka.module.info.FpsProfiler.indicator(g, mc, dev.luka.module.info.FpsProfilerModule.indicatorShown());
        } catch (Throwable t) {
            report("profiler line", t);
        }
        if (mc.options.hideGui || mc.screen instanceof HudEditor) return;
        // F3 open: the boxes would cover the debug text (as in 1.8.9, they step aside); boss bars stay, as in vanilla
        boolean debug = debugScreen(mc);
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        // luka's boxes on a layer of their own: each new GUI element is checked for overlap against the elements of its layer
        // (GuiRenderState.hasIntersection, 5 % of the main thread with every module on), so they need not be checked against
        // the whole vanilla HUD. Draw order is unchanged (luka's boxes were above the vanilla HUD already). Rig, every module
        // on, uncapped, 2 runs: avg frame 0.425 -> 0.419 ms, p99 0.74-0.78 -> 0.71-0.73 ms; a layer per box gained nothing.
        g.nextStratum();
        dev.luka.gui.Txt.hudPass = true;
        try {
            for (Module m : Modules.all()) {
                if (m instanceof HudModule hm && hm.shownOnHud() && (!debug || m instanceof dev.luka.module.chat.BossBarModule)) {
                    try {
                        hm.render(g, w, h, false);
                    } catch (Throwable t) {
                        report("hud " + m.name(), t);
                    }
                }
            }
        } finally {
            dev.luka.gui.Txt.hudPass = false;
        }
    }

    private static boolean debugScreen(Minecraft mc) {
        try {
            return mc.gui.getDebugOverlay().showDebugScreen();
        } catch (Throwable t) {
            return false;
        }
    }

    /** A key went down (before the game sees it). Returns true when luka used it. */
    public static boolean keyPressed(int key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return false;
        if (key == MENU_KEY) {
            openMenu();
            return true;
        }
        return dispatchKey(key);
    }

    private static boolean dispatchKey(int code) {
        boolean used = false;
        for (Module m : Modules.all()) {
            try {
                used |= m.onKey(code);
            } catch (Throwable t) {
                report("key " + m.name(), t);
            }
        }
        return used;
    }

    private static final boolean[] MOUSE_DOWN = new boolean[16];

    /**
     * A mouse button changed (GLFW numbers on 1.21.11: 0 left, 1 right, 2 middle). luka keeps 26.x's numbers inside (1 left,
     * 2 middle, 3 right, stored as -1/-2/-3 in Key settings), so saved keys mean the same button on every version.
     * Returns true when luka used the press.
     */
    public static boolean mouseButton(int glfwButton, boolean down) {
        int button = glfwButton == 0 ? 1 : glfwButton == 1 ? 3 : glfwButton == 2 ? 2 : glfwButton + 1;
        if (button >= 0 && button < MOUSE_DOWN.length) MOUSE_DOWN[button] = down;
        if (!down) return false;
        CpsModule.click(glfwButton);
        if (Minecraft.getInstance().screen != null) return false;
        return dispatchKey(-button);
    }

    /** Whether a Setting.Key code is held: keyboard by scancode, mouse buttons from the last presses seen. */
    /** Keys the dev test bot holds down (never used in play: nothing else adds to it). */
    public static final java.util.Set<Integer> SIMULATED_DOWN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public static boolean isDown(int code) {
        if (SIMULATED_DOWN.contains(code)) return true;
        if (code > 0) return com.mojang.blaze3d.platform.InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), code);
        if (code < 0 && -code < MOUSE_DOWN.length) return MOUSE_DOWN[-code];
        return false;
    }

    /** "R", "Left Shift", "Mouse 4" ... for a Setting.Key code. */
    public static String keyName(int code) {
        if (code == 0) return "None";
        if (code < 0) return switch (-code) {
            case 1 -> "Left click";
            case 2 -> "Middle click";
            case 3 -> "Right click";
            default -> "Mouse " + (-code);
        };
        try {
            return com.mojang.blaze3d.platform.InputConstants.getKey(new net.minecraft.client.input.KeyEvent(code, 0, 0)).getDisplayName().getString();
        } catch (Throwable t) {
            return "Key " + code;
        }
    }

    public static void openMenu() {
        ensureConfig();
        Minecraft.getInstance().setScreen(new LukaMenu(null));
    }

    private static final java.util.Set<String> REPORTED = new java.util.HashSet<>();

    /** Logs an error once per place, so a broken module cannot flood the log or stop the game. */
    /** Luka Online's Streamer mode (hides the server you are on): read by name so the core does not need that part of luka. */
    public static boolean streamerMode() {
        dev.luka.module.Module m = dev.luka.module.Modules.get("Luka Online");
        if (m == null) return false;
        dev.luka.setting.Setting<?> s = m.setting("Streamer mode");
        return s instanceof dev.luka.setting.Setting.Toggle t && t.on();
    }

    /** Every report counts here (the log only gets the first per place); the dev test bot reads it. */
    public static final java.util.concurrent.atomic.AtomicInteger ERRORS = new java.util.concurrent.atomic.AtomicInteger();
    public static volatile String lastError = "";

    public static void report(String where, Throwable t) {
        ERRORS.incrementAndGet();
        lastError = where + ": " + t;
        if (REPORTED.add(where)) LOG.error("luka: " + where + " failed", t);
    }
}
