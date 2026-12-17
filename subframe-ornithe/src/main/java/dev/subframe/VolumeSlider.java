package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

/**
 * A volume row of the viewer's menu (game sound, desktop audio, microphone), 0% to 200%, drawn like the game's own
 * option sliders. Saved to subframe.properties when let go.
 */
final class VolumeSlider extends GuiButton {
    static final int GAME = 0, DESKTOP = 1, MIC = 2;
    private final int which;
    private boolean dragging;

    VolumeSlider(int id, int which, int x, int y, int w) {
        super(id, x, y, w, 20, "");
        this.which = which;
        label();
    }

    static float get(int which) {
        return which == GAME ? SubFrameMod.volGame : which == DESKTOP ? SubFrameMod.volDesktop : SubFrameMod.volMic;
    }

    static void set(int which, float v) {
        if (which == GAME) SubFrameMod.volGame = v;
        else if (which == DESKTOP) SubFrameMod.volDesktop = v;
        else SubFrameMod.volMic = v;
    }

    static String name(int which) {
        return which == GAME ? "Game sound" : which == DESKTOP ? "Desktop audio" : "Microphone";
    }

    void label() {
        float v = get(which);
        displayString = !enabled ? name(which) + ": not recorded" : name(which) + ": " + (v <= 0f ? "Off" : Math.round(v * 100) + "%");
    }

    @Override
    protected int getHoverState(boolean mouseOver) {
        return 0;
    }

    @Override
    protected void mouseDragged(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        if (dragging) moveTo(mouseX);
        if (!enabled) return;
        mc.getTextureManager().bindTexture(buttonTextures);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        int knob = xPosition + (int) (get(which) / 2f * (width - 8));
        drawTexturedModalRect(knob, yPosition, 0, 66, 4, 20);
        drawTexturedModalRect(knob + 4, yPosition, 196, 66, 4, 20);
        int textWidth = mc.fontRendererObj.getStringWidth(displayString);
        int textLeft = xPosition + width / 2 - textWidth / 2 - 1, textTop = yPosition + (height - 8) / 2 - 1;
        int left = Math.max(knob, textLeft), right = Math.min(knob + 8, textLeft + textWidth + 2);
        if (left < right) Gui.drawRect(left, textTop, right, textTop + 10, 0xA0000000);
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        if (!super.mousePressed(mc, mouseX, mouseY)) return false;
        dragging = true;
        moveTo(mouseX);
        return true;
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY) {
        if (dragging) {
            dragging = false;
            SubFrameMod.saveConfig();
        }
    }

    private void moveTo(int mouseX) {
        float p = Math.max(0f, Math.min(1f, (mouseX - (xPosition + 4)) / (float) (width - 8)));
        // steps of 5%, and 100% is easy to hit
        float v = Math.round(p * 40) / 20f;
        if (Math.abs(v - 1f) < 0.06f) v = 1f;
        set(which, v);
        label();
    }
}
