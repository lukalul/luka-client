package dev.fullbright;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Properties;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

/**
 * Fullbright: every block and entity is drawn at full light, with normal colours and no shadows from the light level. The game's
 * light map (a small texture the renderer samples for every light level) is filled with white instead of being computed, so unlike a
 * huge brightness value it does not wash out or tint anything. Switched on and off from the Fullbright card in the luka menu or with the
 * "Toggle Fullbright" key (Controls, luka; unbound by default). The state is remembered in config/fullbright.properties; with luka's
 * menu installed its card is the switch that counts (the key flips the card, so both stay in step).
 */
public final class Fullbright implements ClientModInitializer {
    public static final Logger LOG = LogManager.getLogger("Fullbright");

    /** Read every frame by the light map hook. */
    public static volatile boolean enabled = true;

    private static boolean registered;
    private static Boolean announced;
    private static File file;
    /** The state last written to (or read from) the properties file. */
    private static boolean saved = true;
    private static KeyBinding toggleKey;
    static final String KEY_NAME = "Toggle Fullbright";

    @Override
    public void onInitializeClient() {
        LOG.info("Fullbright initialized");
    }

    /** Called at the end of every client tick. */
    public static void tick(Minecraft mc) {
        try {
            if (mc.gameSettings == null) return;
            if (!registered) register(mc);
            if (toggleKey == null) registerKey(mc);
            boolean pressed = false;
            while (toggleKey != null && toggleKey.isPressed()) pressed = true;
            if (pressed && mc.thePlayer != null) toggle(mc);
            if (enabled != saved) {
                saved = enabled;
                save(mc);
            }
            // the Vulkan renderer meshes the world's solid blocks greedily while light is the same everywhere
            // (luka.fullbright; it never imports this mod)
            if (announced == null || announced != enabled) {
                announced = enabled;
                System.setProperty("luka.fullbright", enabled ? "true" : "false");
            }
        } catch (Throwable t) {
            report("tick", t);
        }
    }

    private static void register(Minecraft mc) {
        registered = true;
        file = new File(new File(mc.mcDataDir, "config"), "fullbright.properties");
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            p.load(in);
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
        } catch (Exception ignored) {
            // first run: stays on
        }
        saved = enabled;
        LightmapRefresh.request = true;
    }

    /** Adds the toggle key to Controls (category "luka", unbound by default). options.txt was read before it existed, so its saved code is taken from there. */
    private static void registerKey(Minecraft mc) {
        KeyBinding key = new KeyBinding(KEY_NAME, Keyboard.KEY_NONE, "luka");
        try {
            File options = new File(mc.mcDataDir, "options.txt");
            if (options.isFile()) {
                String prefix = "key_" + KEY_NAME + ":";
                for (String line : java.nio.file.Files.readAllLines(options.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    if (line.startsWith(prefix)) try { key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim())); } catch (NumberFormatException ignored) { }
                }
            }
        } catch (Exception e) {
            report("key code", e);
        }
        KeyBinding[] old = mc.gameSettings.keyBindings;
        for (KeyBinding k : old) if (k != null && KEY_NAME.equals(k.getKeyDescription())) { toggleKey = k; return; }
        KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
        all[old.length] = key;
        mc.gameSettings.keyBindings = all;
        KeyBinding.resetKeyBindingArrayAndHash();
        toggleKey = key;
    }

    /**
     * The toggle key. With luka's menu installed its Fullbright card is flipped (and luka's config saved), because the card pushes its
     * state into {@link #enabled} every tick and would undo a change made only here. Without it, {@link #enabled} is flipped directly.
     */
    private static void toggle(Minecraft mc) {
        String note = "";
        Boolean card = CardBridge.flip();
        if (card != null) {
            boolean effective = CardBridge.effective();
            if (card && !effective) note = " (blocked on this server)";
            enabled = effective;
            LightmapRefresh.request = true;
            message(mc, card, note);
            return;
        }
        enabled = !enabled;
        LightmapRefresh.request = true;
        message(mc, enabled, note);
    }

    private static void message(Minecraft mc, boolean on, String note) {
        try {
            if (mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying("Fullbright: " + (on ? "on" : "off") + note, false);
        } catch (Throwable ignored) {
            // the action bar is only a courtesy
        }
    }

    /**
     * Reaches luka's Fullbright card (cbui's FullbrightModule) by name, so this mod does not depend on cbui. Every name used here is
     * kept from obfuscation in tools/luka/obfuscate/keep-shipped.pro.
     */
    static final class CardBridge {
        private static Object module;
        private static boolean missing;

        private static Object module() {
            if (module != null || missing) return module;
            try {
                Class<?> card = Class.forName("dev.cbui.feature.fullbright.FullbrightModule");
                module = Class.forName("dev.cbui.feature.Features").getMethod("get", Class.class).invoke(null, card);
            } catch (ClassNotFoundException e) {
                missing = true;
            } catch (Throwable t) {
                missing = true;
                report("luka card lookup", t);
            }
            return module;
        }

        /** Flips the card's own switch and saves luka's config; the card's new switch, or null when there is no card. */
        static Boolean flip() {
            Object m = module();
            if (m == null) return null;
            try {
                boolean now = !(Boolean) m.getClass().getMethod("userEnabled").invoke(m);
                m.getClass().getMethod("enabled", boolean.class).invoke(m, now);
                saveLuka();
                return now;
            } catch (Throwable t) {
                report("luka card toggle", t);
                return null;
            }
        }

        /** The card's switch as it takes effect (false while a server rule turns Fullbright off). */
        static boolean effective() {
            Object m = module();
            try {
                return m != null && (Boolean) m.getClass().getMethod("enabled").invoke(m);
            } catch (Throwable t) {
                report("luka card state", t);
                return enabled;
            }
        }

        private static void saveLuka() throws Exception {
            Class<?> cbui = Class.forName("dev.cbui.Cbui");
            Object config = cbui.getMethod("config").invoke(null);
            Object hud = cbui.getMethod("hud").invoke(null);
            if (config == null || hud == null) return;
            for (java.lang.reflect.Method method : config.getClass().getMethods()) {
                if (method.getName().equals("save") && method.getParameterTypes().length == 1 && method.getParameterTypes()[0].isInstance(hud)) {
                    method.invoke(config, hud);
                    return;
                }
            }
        }
    }

    private static void save(Minecraft mc) {
        try {
            if (file == null) return;
            file.getParentFile().mkdirs();
            Properties p = new Properties();
            p.setProperty("enabled", Boolean.toString(enabled));
            try (FileOutputStream out = new FileOutputStream(file)) {
                p.store(out, "Fullbright (switch: the Fullbright card in the luka menu, or the Toggle Fullbright key)");
            }
        } catch (Exception e) {
            report("save", e);
        }
    }

    private static volatile boolean reported;

    public static void report(String where, Throwable t) {
        if (!reported) {
            reported = true;
            LOG.error("Fullbright failed in " + where + "; carrying on", t);
        }
    }

    /** Set when the light map must be rebuilt at once (after a toggle). */
    public static final class LightmapRefresh {
        public static volatile boolean request;
    }
}
