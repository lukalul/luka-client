package dev.luka.module.render;

import dev.luka.gui.Txt;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;
import org.joml.Matrix4f;

import java.util.Comparator;
import java.util.Optional;

/**
 * "Fast name tags" (Render Tweaks, 2026-12-03). Every frame 1.21.11 builds each entity's name tag Component anew
 * (Entity.getDisplayName: copy, style, hover event), measures it (NameTagFeatureRenderer.Storage.add) and lays it out twice
 * (see-through and normal pass: one glyph object per letter, style and glyph lookups per character). In a crowd of 48 named
 * mobs that was ~12 % of the render thread and over half of its garbage.
 *
 * Here an entity keeps last frame's component while the new one is equal to it (Component.equals: same text, styles and
 * parts, so any change to the name, team prefix or colour shows the same frame). That component carries an Entry with its
 * width and its laid-out text for the colours/position/shadow it was drawn with, made again after a font change
 * (Txt.fontGeneration). Text with obfuscated (§k) parts is laid out every frame as before (random letters). The far-first
 * sort of the see-through pass uses a comparator without boxing. Pictures are the same: the same glyphs, positions and
 * colours are drawn, only not worked out again.
 */
public final class NameTagCache {
    private NameTagCache() { }

    private static final boolean FAST_ORDER = !"false".equals(System.getProperty("luka.fastNameTags"));
    private static final Optional<Boolean> STOP = Optional.of(Boolean.TRUE);

    /** Same order as Comparator.comparing(NameTagSubmit::distanceToCameraSq).reversed(), without a Double per compare. */
    public static final Comparator<SubmitNodeStorage.NameTagSubmit> FAR_FIRST =
            (a, b) -> Double.compare(b.distanceToCameraSq(), a.distanceToCameraSq());

    /** Kept layouts drawn / layouts made (render thread; for tests). */
    public static long drawHits, drawMisses;

    /** What one name tag component keeps (render thread only). */
    public static final class Entry {
        // shape of the component when the entry was made: a component changed in place is not taken for the old one
        Object contents;
        Style style;
        int parts;
        // width (Font.width), per font object and font generation
        Font widthFont;
        int widthGen;
        int width;
        // two laid-out versions (see-through and normal pass use different colours/backgrounds)
        final Prepared[] prepared = {new Prepared(), new Prepared()};
        int next;
        int obfuscated = -1; // -1 unknown, 0 no, 1 yes
        /** The colourless copy Nametags' "Force this colour" draws instead (NametagsSubmitMixin). */
        public Component forced;
    }

    static final class Prepared {
        Font font;
        int gen;
        float x, y;
        int color, background;
        boolean shadow;
        Font.PreparedText text;
    }

    public static boolean on() { return RenderTweaks.fastNameTags(); }

    /**
     * EntityRenderer.extractRenderState: the component to show for this entity this frame. Returns last frame's component
     * when the new one equals it (so its kept width and layout apply), else marks the new one for keeping.
     */
    public static Component stable(Object entity, int slot, Component fresh) {
        if (fresh == null || !(fresh instanceof TagText t) || !(entity instanceof TagText.Holder h) || !on()) return fresh;
        Component last = h.luka$lastTag(slot);
        if (last != null && last != fresh && last.equals(fresh) && cacheOf(last) != null) return last;
        if (last == fresh && cacheOf(fresh) != null) return fresh;
        Entry e = new Entry();
        t.luka$setTagCache(e);
        h.luka$setLastTag(slot, fresh);
        return fresh;
    }

    /** Marks a component made once from a kept one (Nametags' colourless copy) as kept too. */
    public static Component keep(Component c) {
        if (c instanceof TagText t && t.luka$tagCache() == null) t.luka$setTagCache(new Entry());
        return c;
    }

    /** The entry of a kept name tag component, or null (any other component: drawn as before). */
    public static Entry cacheOf(Component c) {
        if (!(c instanceof MutableComponent m) || !(c instanceof TagText t)) return null;
        Entry e = t.luka$tagCache();
        if (e == null) return null;
        Object contents = m.getContents();
        Style style = m.getStyle();
        int parts = m.getSiblings().size();
        if (e.contents == null) {
            e.contents = contents; e.style = style; e.parts = parts;
        } else if (e.contents != contents || e.style != style || e.parts != parts) {
            t.luka$setTagCache(null); // changed in place since: never kept again
            return null;
        }
        return e;
    }

    /** NameTagFeatureRenderer.Storage.add: the tag's width, measured once per font. */
    public static int width(Font font, FormattedText text) {
        if (text instanceof Component c && on()) {
            Entry e = cacheOf(c);
            if (e != null) {
                int gen = Txt.fontGeneration();
                if (e.widthFont != font || e.widthGen != gen) {
                    e.width = font.width(text);
                    e.widthFont = font;
                    e.widthGen = gen;
                }
                return e.width;
            }
        }
        return font.width(text);
    }

    /**
     * Font.drawInBatch(Component, ...) for a kept name tag: draws the kept layout and returns true; false = draw as the
     * game does (not a kept tag, obfuscated text, switch off).
     */
    public static boolean draw(Font font, Component text, float x, float y, int color, boolean shadow, Matrix4f pose,
            MultiBufferSource buffers, Font.DisplayMode mode, int background, int light) {
        if (!on()) return false;
        Entry e = cacheOf(text);
        if (e == null) return false;
        if (e.obfuscated < 0) e.obfuscated = obfuscated(text) ? 1 : 0;
        if (e.obfuscated == 1) return false;
        int gen = Txt.fontGeneration();
        Prepared p = null;
        for (Prepared q : e.prepared) {
            if (q.text != null && q.font == font && q.gen == gen && q.x == x && q.y == y && q.color == color
                    && q.background == background && q.shadow == shadow) { p = q; break; }
        }
        if (p != null) drawHits++;
        if (p == null) {
            drawMisses++;
            p = e.prepared[e.next];
            e.next = (e.next + 1) & 1;
            p.text = font.prepareText(order(text), x, y, color, shadow, false, background);
            p.font = font; p.gen = gen; p.x = x; p.y = y; p.color = color; p.background = background; p.shadow = shadow;
        }
        p.text.visit(Font.GlyphVisitor.forMultiBufferSource(buffers, pose, mode, light));
        return true;
    }

    private static boolean obfuscated(Component text) {
        return text.visit((style, s) -> style.isObfuscated() ? STOP : Optional.empty(), Style.EMPTY).isPresent();
    }

    /**
     * Display order of world text drawn from a Component (NameTagOrderMixin, 2026-12-03): the game runs the full
     * bidirectional algorithm (java.text.Bidi) on it every frame. For text with no right-to-left or bidi-control characters,
     * in a left-to-right language, display order is the logical order, so the same characters and styles (§ codes parsed,
     * as the game does) are handed over directly. Anything else goes the game's way. Off with -Dluka.fastNameTags=false.
     */
    public static FormattedCharSequence order(Component text) {
        if (!FAST_ORDER || Language.getInstance().isDefaultRightToLeft() || needsBidi(text)) return text.getVisualOrderText();
        return sink -> StringDecomposer.iterateFormatted((FormattedText) text, Style.EMPTY, sink);
    }

    /** True when any part has a character that bidi reordering or shaping could change. */
    private static boolean needsBidi(Component text) {
        return text.visit(s -> {
            for (int i = 0, n = s.length(); i < n; i++) {
                char c = s.charAt(i);
                if (c >= 0x0590 && c <= 0x08FF || c >= 0xFB1D && c <= 0xFDFF || c >= 0xFE70 && c <= 0xFEFF
                        || c >= 0x200E && c <= 0x200F || c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069
                        || Character.isSurrogate(c)) return STOP;
            }
            return Optional.empty();
        }).isPresent();
    }
}
