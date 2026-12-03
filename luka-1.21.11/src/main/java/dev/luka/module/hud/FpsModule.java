package dev.luka.module.hud;

import dev.luka.module.HudModule;
import net.minecraft.client.gui.GuiGraphics;

/** Frames per second, as the game counts them (the last whole second). */
public final class FpsModule extends HudModule {
    private String text = "0 FPS";
    private int shown = -1;

    public FpsModule() { super("FPS", "Frames per second", true, 0.005f, 0.30f); }

    @Override
    public void tick() {
        int fps = mc.getFps();
        if (fps != shown) {
            shown = fps;
            text = fps + " FPS";
        }
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        String s = editor && shown <= 0 ? "240 FPS" : text;
        size(textWidth(s), 9);
        text(g, s, 0, 0, color());
    }
}
