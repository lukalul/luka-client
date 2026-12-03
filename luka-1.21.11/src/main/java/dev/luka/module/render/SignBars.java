package dev.luka.module.render;

import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;

/** Added to SignText by SignTextBarsMixin: the far-sign bars' widths and colours kept on the sign text (2026-12-03). */
public interface SignBars {
    /** {width0..3, colour0..3} of these lines (render thread). */
    int[] luka$bars(FormattedCharSequence[] lines, Font font, int base);

    /** The sign's already made render lines for this filter setting, or null (then the game makes them). */
    FormattedCharSequence[] luka$lines(boolean filtered);
}
