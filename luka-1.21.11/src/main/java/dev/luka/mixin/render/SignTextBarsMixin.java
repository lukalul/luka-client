package dev.luka.mixin.render;

import dev.luka.gui.Txt;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * "Simple far sign text" (SignTextLodMixin) needs each line's width and first colour; measuring them every frame cost
 * ~9 % of the render thread near 625 signs. A SignText never changes (editing makes a new one) and keeps its rendered
 * lines, so the numbers are kept on it and worked out again only for other lines or after a font change (2026-12-03).
 */
@Mixin(SignText.class)
public abstract class SignTextBarsMixin implements dev.luka.module.render.SignBars {
    @org.spongepowered.asm.mixin.Shadow private FormattedCharSequence[] renderMessages;
    @org.spongepowered.asm.mixin.Shadow private boolean renderMessagedFiltered;

    @Override
    public FormattedCharSequence[] luka$lines(boolean filtered) {
        return renderMessages != null && renderMessagedFiltered == filtered ? renderMessages : null;
    }

    @Unique private FormattedCharSequence[] luka$for;
    @Unique private Font luka$font;
    @Unique private int luka$generation, luka$base;
    @Unique private int[] luka$values;

    @Override
    public int[] luka$bars(FormattedCharSequence[] lines, Font font, int base) {
        int generation = Txt.fontGeneration();
        if (luka$values == null || luka$for != lines || luka$font != font || luka$generation != generation || luka$base != base) {
            int[] v = new int[8];
            for (int i = 0; i < 4 && i < lines.length; i++) {
                v[i] = font.width(lines[i]);
                v[4 + i] = v[i] > 0 ? firstColour(lines[i], base) : base;
            }
            luka$values = v; luka$for = lines; luka$font = font; luka$generation = generation; luka$base = base;
        }
        return luka$values;
    }

    @Unique
    private static int firstColour(FormattedCharSequence line, int base) {
        int[] colour = {base};
        line.accept((index, style, codePoint) -> {
            if (codePoint == ' ') return true;
            TextColor c = style.getColor();
            if (c != null) colour[0] = c.getValue();
            return false;
        });
        return colour[0];
    }
}
