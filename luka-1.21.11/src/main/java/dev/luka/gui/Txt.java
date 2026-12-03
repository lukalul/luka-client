package dev.luka.gui;

import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;

/**
 * HUD text without the per-frame bidirectional-text pass. Drawing a String makes 26.x lay it out through ICU's Bidi
 * (Language.getVisualOrder) every frame when the GUI is rendered; measured on the rig that was about 7 % of the render
 * thread with luka's default HUD. luka's HUD text is left-to-right, so it goes in as an already ordered sequence with the
 * same § formatting codes the String path understands.
 */
public final class Txt {
    private Txt() { }

    /**
     * luka's text: the string with its § codes in luka's font when the player chose it ({@link UiFont#style()}), else in
     * Minecraft's. Every luka menu, title screen, HUD editor and HUD line goes through here (and measures the same sequence
     * with {@code font.width(seq(s))}), so this one place decides the font. §r goes back to this base style, not to vanilla's.
     */
    public static FormattedCharSequence seq(String text) {
        return seq(text, UiFont.style());
    }

    /** The string in a given base style (the font picker draws both fonts side by side). */
    public static FormattedCharSequence seq(String text, Style base) {
        String s = text == null ? "" : text;
        return sink -> StringDecomposer.iterateFormatted(s, base, (i, style, cp) -> sink.accept(i, UiFont.realBold(style), cp));
    }

    /** The width of luka's text as {@link #seq(String)} draws it (uncached; HUD modules use {@link #width(String)}). */
    public static int width(net.minecraft.client.gui.Font font, String text) {
        return font.width(seq(text));
    }

    /** A server's styled text (scoreboard lines) in luka's font, where the text does not pick a font of its own. */
    public static net.minecraft.network.chat.Component styled(net.minecraft.network.chat.Component text) {
        Style base = UiFont.style();
        return base == Style.EMPTY ? text : net.minecraft.network.chat.Component.empty().withStyle(base).append(text);
    }

    /** The font choice changed: widths and prepared HUD lines were made in the other font. */
    public static void styleChanged() { fontsChanged(); }

    // HUD modules measure the same strings every frame to lay out their boxes (about 4 % of the render thread with every
    // module on); widths are cached per font object, so a resource reload (a new font) starts over
    private static final java.util.HashMap<String, Integer> WIDTHS = new java.util.HashMap<>();
    private static Object widthFont;
    private static Style widthStyle;
    /** Set when the game's fonts change (resource reload, Force Unicode Font): the same Font object then measures differently. */
    private static volatile boolean fontsChanged;

    /** FontManager applied new fonts (FontManagerMixin; any thread). */
    public static void fontsChanged() { fontsChanged = true; fontGeneration++; }
    /** Goes up on every font or style change (prepared text from before must not be reused). */
    public static int fontGeneration() { return fontGeneration; }

    // ---- HUD text kept prepared between frames (1.21.11, 2026-12-02) ----
    // GuiGraphics.drawString makes a new GuiTextRenderState each call and GuiRenderState.submitText lays it out (glyph list,
    // bounds) right away, every frame. A HUD line that did not change (same text, place, colour, shadow, pose, font) is
    // submitted as the state laid out before, so only changed text is laid out and the HUD makes far less garbage per frame
    // (GC pauses are what makes frames hitch). Only during luka's HUD pass (Luka.hud), which draws without a scissor.
    private record Line(String text, int x, int y, int color, boolean shadow) { }
    private static final java.util.HashMap<Line, net.minecraft.client.gui.render.state.GuiTextRenderState> PREPARED = new java.util.HashMap<>();
    private static volatile int fontGeneration;
    private static int preparedGeneration = -1;
    private static Object preparedFont;
    private static Style preparedStyle;
    /** True while Luka.hud draws the HUD boxes (render thread). */
    public static boolean hudPass;

    /** HUD text: like GuiGraphics.drawString(font, seq(s), x, y, color, shadow), reusing an unchanged line's prepared state. */
    public static void draw(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.gui.Font font, String s, int x, int y, int color, boolean shadow) {
        // obfuscated text (§k, e.g. a server's scoreboard) picks new random glyphs each time it is laid out: never kept
        if (!hudPass || s != null && (s.contains("§k") || s.contains("§K"))) {
            g.drawString(font, seq(s), x, y, color, shadow);
            return;
        }
        if (net.minecraft.util.ARGB.alpha(color) == 0) return;
        int generation = fontGeneration;
        // the style too: the font choice, or the GUI scale picking another oversample of luka's font
        Style style = UiFont.style();
        if (font != preparedFont || generation != preparedGeneration || style != preparedStyle || PREPARED.size() > 512) {
            PREPARED.clear();
            preparedFont = font;
            preparedGeneration = generation;
            preparedStyle = style;
        }
        String text = s == null ? "" : s;
        Line key = new Line(text, x, y, color, shadow);
        net.minecraft.client.gui.render.state.GuiTextRenderState state = PREPARED.get(key);
        if (state == null || !state.pose.equals(g.pose(), 0f)) {
            state = new net.minecraft.client.gui.render.state.GuiTextRenderState(font, seq(text, style), new org.joml.Matrix3x2f(g.pose()),
                    x, y, color, 0, shadow, false, null);
            PREPARED.put(key, state);
        }
        ((dev.luka.mixin.GuiGraphicsAccessor) g).luka$guiRenderState().submitText(state);
    }

    /** The width of a HUD string in the game font, cached (render thread only). */
    public static int width(String text) {
        net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
        String s = text == null ? "" : text;
        Style style = UiFont.style();
        if (font != widthFont || fontsChanged || style != widthStyle || WIDTHS.size() > 4096) {
            fontsChanged = false;
            WIDTHS.clear();
            widthFont = font;
            widthStyle = style;
        }
        Integer w = WIDTHS.get(s);
        if (w == null) {
            w = font.width(seq(s, style));
            WIDTHS.put(s, w);
        }
        return w;
    }
}
