package dev.luka.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fc;

import java.util.HashMap;

/**
 * luka 1.21.11 smoothness (2026-12-03): the chat's lines are laid out again every frame (each line a new
 * GuiTextRenderState, its glyph list made again in ensurePrepared): in a 40 s travel recording with chat lines showing
 * that was ~2 GB of the render thread's garbage. While the chat draws, a line whose text object, place, colour, shadow,
 * pose and clip are the same as in the last frame gets last frame's state back, already laid out. Lines not drawn for a
 * frame are dropped (two generations), so nothing piles up. Obfuscated (§k) text is never kept (it changes each
 * layout), and everything starts over when fonts change. Render thread only. Off with -Dluka.guiGarbage=false.
 */
public final class ChatTextCache {
    private static final boolean ON = !"false".equals(System.getProperty("luka.guiGarbage"));
    private record Key(Font font, FormattedCharSequence text, int x, int y, int color, int background, boolean shadow,
                       boolean includeEmpty, ScreenRectangle scissor) {
        // the text by identity (chat keeps one object per line); the rest by value
        @Override public boolean equals(Object o) {
            return o instanceof Key k && k.font == font && k.text == text && k.x == x && k.y == y && k.color == color
                    && k.background == background && k.shadow == shadow && k.includeEmpty == includeEmpty && java.util.Objects.equals(k.scissor, scissor);
        }
        @Override public int hashCode() {
            return ((System.identityHashCode(text) * 31 + x) * 31 + y) * 31 + color;
        }
    }
    private static HashMap<Key, GuiTextRenderState> current = new HashMap<>(), previous = new HashMap<>();
    private static int generation = -1;
    private static Thread owner;

    private ChatTextCache() { }

    /** The chat starts drawing a frame (render thread). */
    public static void begin() {
        HashMap<Key, GuiTextRenderState> t = previous;
        previous = current;
        current = t;
        current.clear();
        int g = Txt.fontGeneration();
        if (g != generation) { previous.clear(); generation = g; }
    }

    /** The text state for one chat line: last frame's when nothing about it changed, else a new one. */
    public static GuiTextRenderState state(Font font, FormattedCharSequence text, Matrix3x2fc pose, int x, int y, int color,
                                           int background, boolean shadow, boolean includeEmpty, ScreenRectangle scissor) {
        Thread t = Thread.currentThread();
        if (owner == null) owner = t;
        if (!ON || t != owner || text == null || current.size() > 400)
            return new GuiTextRenderState(font, text, pose, x, y, color, background, shadow, includeEmpty, scissor);
        Key key = new Key(font, text, x, y, color, background, shadow, includeEmpty, scissor);
        GuiTextRenderState state = previous.get(key);
        if (state == null || !state.pose.equals(pose, 0f)) {
            state = new GuiTextRenderState(font, text, pose, x, y, color, background, shadow, includeEmpty, scissor);
            if (obfuscated(text)) return state;
        }
        current.put(key, state);
        return state;
    }

    private static boolean obfuscated(FormattedCharSequence text) {
        boolean[] found = {false};
        text.accept((i, style, cp) -> { if (style.isObfuscated()) { found[0] = true; return false; } return true; });
        return found[0];
    }
}
