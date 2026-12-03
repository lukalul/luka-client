package dev.luka.module.render;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Window;
import dev.luka.Luka;
import dev.luka.module.Module;
import java.io.File;
import java.io.Reader;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.system.MemoryStack;

/**
 * Borderless fullscreen (1.8.9's GENERAL option, on 1.21.11 through GLFW): the kind of fullscreen the game uses. On, the
 * game's fullscreen (F11, Video Settings > Fullscreen) is a window without a frame that covers its monitor exactly, so
 * alt-tab and other windows keep working; because it matches the monitor to the pixel, Windows can hand it the screen
 * directly (lower latency, like exclusive fullscreen). Off, it is the game's own exclusive fullscreen. Off by default; lives
 * on the settings cog's GENERAL tab.
 *
 * <p>luka V2 (players: "do not change the fullscreen state when borderless fullscreen is toggled", 2026-12-03, as 1.8.9's
 * Borderless.apply): the switch only picks the kind. In a window nothing happens until the game goes fullscreen; while
 * fullscreen the game stays fullscreen, in the other kind. Start-up with it saved on is as before: the game comes up as the
 * borderless window. The game's own Window decides when to change mode (its fullscreen flag, F11 flips it); WindowMixin
 * hands each mode change to {@link #cover} / {@link #uncover} when the borderless kind is involved.
 */
public final class BorderlessModule extends Module {
    private static volatile BorderlessModule instance;
    /** luka.json's switch, read when the window is made (luka's settings are loaded on the first tick, after that). */
    private static Boolean savedOn;

    /** The first tick ran: luka's settings are loaded and the switch is the player's. */
    private boolean started;
    /** The borderless window is on the screen now (no frame, covering a monitor). */
    private boolean applied;
    /** The window from before the borderless one, put back when it ends. */
    private int savedX, savedY, savedW, savedH;

    /** The game's window (WindowMixin): {@code luka$redoMode} makes it set its mode again on the next frame. */
    public interface ModeWindow {
        void luka$redoMode();
    }

    public BorderlessModule() {
        super("Borderless fullscreen", "UTILITY",
                "Fullscreen (F11 or Video Settings) as a window without a frame that covers the monitor, instead of exclusive fullscreen (keeps alt-tab and other windows working)", false);
        instance = this;
    }

    public static BorderlessModule instance() { return instance; }

    public boolean started() { return started; }

    public boolean applied() { return applied; }

    /** The borderless kind is chosen: the switch once luka's settings are loaded, before that what luka.json says. */
    public static boolean wanted() {
        BorderlessModule m = instance;
        if (m != null && m.started) return m.enabled();
        if (savedOn == null) savedOn = readSaved();
        return savedOn;
    }

    private static boolean readSaved() {
        try {
            File f = new File(Minecraft.getInstance().gameDirectory, "config/luka.json");
            if (!f.isFile()) return false;
            try (Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                JsonObject modules = root.getAsJsonObject("modules");
                JsonElement me = modules == null ? null : modules.get("Borderless fullscreen");
                return me != null && me.isJsonObject() && me.getAsJsonObject().has("enabled") && me.getAsJsonObject().get("enabled").getAsBoolean();
            }
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void tick() {
        if (started) return;
        started = true; // Luka.tick loaded luka.json just before the modules' first tick
        if (!enabled()) return;
        try {
            // saved on: the game comes up as the borderless window, as before luka V2
            Window w = mc.getWindow();
            if (!w.isFullscreen()) {
                w.toggleFullScreen(); // the next frame enters fullscreen, of the borderless kind
                mc.options.fullscreen().set(true);
            } else {
                redo(w); // made windowed for this at start (WindowMixin): now the borderless window
            }
        } catch (Throwable t) {
            Luka.report("borderless window", t);
        }
    }

    @Override
    protected void onEnable() { switchKind(); }

    @Override
    protected void onDisable() { switchKind(); }

    /** The switch changed: in a window nothing happens; in fullscreen the game stays fullscreen, in the other kind. */
    private void switchKind() {
        if (!started) return; // the saved switch read at start: tick() handles it
        try {
            Window w = mc.getWindow();
            if (w.isFullscreen()) redo(w);
        } catch (Throwable t) {
            Luka.report("borderless window", t);
        }
    }

    private static void redo(Window w) {
        if (((Object) w) instanceof ModeWindow mw) mw.luka$redoMode();
    }

    /**
     * The borderless window: no frame, covering the monitor that holds the middle of the window (x, y, w, h: the window
     * it replaces, kept to come back to; a re-cover keeps the first one).
     */
    public void cover(long window, int x, int y, int w, int h) {
        if (!applied) {
            savedX = x;
            savedY = y;
            savedW = w;
            savedH = h;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer a = stack.mallocInt(1), b = stack.mallocInt(1);
            int cx = savedX + savedW / 2, cy = savedY + savedH / 2;
            PointerBuffer monitors = GLFW.glfwGetMonitors();
            if (monitors == null) return;
            int bx = 0, by = 0, bw = 0, bh = 0;
            for (int i = 0; i < monitors.limit(); i++) {
                long m = monitors.get(i);
                GLFWVidMode mode = GLFW.glfwGetVideoMode(m);
                if (mode == null) continue;
                GLFW.glfwGetMonitorPos(m, a, b);
                int mx = a.get(0), my = b.get(0);
                boolean inside = cx >= mx && cx < mx + mode.width() && cy >= my && cy < my + mode.height();
                if (inside || bw == 0) {
                    bx = mx;
                    by = my;
                    bw = mode.width();
                    bh = mode.height();
                    if (inside) break;
                }
            }
            if (bw <= 0 || bh <= 0) return;
            GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
            GLFW.glfwSetWindowPos(window, bx, by);
            GLFW.glfwSetWindowSize(window, bw, bh);
        }
        applied = true;
    }

    /** The frame back; returns the window from before (x, y, w, h) for the game to put back, or null if none was kept. */
    public int[] uncover(long window) {
        GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, GLFW.GLFW_TRUE);
        applied = false;
        return savedW > 0 && savedH > 0 ? new int[]{savedX, savedY, savedW, savedH} : null;
    }
}
