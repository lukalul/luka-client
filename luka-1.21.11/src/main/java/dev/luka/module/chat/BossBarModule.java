package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.mixin.chat.BossHealthOverlayAccessor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import dev.luka.module.HudModule;

/**
 * The boss bars (wither, ender dragon, and the bars servers show) as a HUD element: move it, scale it or switch it off in
 * the HUD editor like any other module. The game's own boss bar drawing runs inside this box ({@code ChatHudMixin} stops
 * it at its usual place), so server-styled bars move along with it. Switched off, no boss bar is shown.
 */
public final class BossBarModule extends HudModule {
    private static final int BAR = 182, ROW = 19;
    /** Default place: centred at the top, as vanilla. Dragging moves it off this value. */
    private static final float DEFAULT_X = 0.5f;
    static volatile BossBarModule instance;
    private volatile boolean broken;

    public BossBarModule() {
        super("Boss bar", "Boss health bars as a movable HUD element", true, DEFAULT_X, 0.005f);
        anchor(0.5f, 0f); // centred at the top, like vanilla; grows both ways
        background.setDefault(false);
        instance = this;
    }

    /** Vanilla is about to draw the boss bars: true when it must not (this module draws them, or they are switched off). */
    public static boolean takeOver() {
        BossBarModule m = instance;
        return m != null && !m.broken;
    }

    private int bars() {
        try {
            BossHealthOverlay overlay = mc.gui.getBossOverlay();
            return ((BossHealthOverlayAccessor) overlay).luka$events().size();
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    protected boolean visible(boolean editor) {
        return !broken && (editor || bars() > 0);
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        int count = bars();
        if (count == 0) {
            size(BAR, 15);
            if (editor) {
                // a sample: a bar two thirds full and a name
                g.fill(0, 9, BAR, 14, 0xFF3A1A48);
                g.fill(0, 9, BAR * 2 / 3, 14, 0xFFB43CDC);
                g.drawCenteredString(mc.font, "Boss bar", BAR / 2, 0, 0xFFFFFFFF);
            }
            return;
        }
        // vanilla stops adding bars once it reaches a third of the screen height
        int limit = g.guiHeight() / 3, shown = 0;
        for (int j = 12; shown < count; ) {
            shown++;
            j += ROW;
            if (j >= limit) break;
        }
        size(BAR, shown * ROW - 2);
        try {
            // vanilla draws the first name at y 3 and the bars from x (screen width / 2 - 91): move that onto this box
            g.pose().pushMatrix();
            g.pose().translate(-(g.guiWidth() / 2 - BAR / 2), -3);
            try {
                mc.gui.getBossOverlay().render(g);
            } finally {
                g.pose().popMatrix();
            }
        } catch (Throwable t) {
            broken = true; // vanilla's boss bar comes back
            Luka.report("boss bar", t);
        }
    }
}
