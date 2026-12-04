package dev.labyvc.gui;

import dev.labyvc.VoiceChatModule;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Simple drag-to-reposition screen for the standalone Voice Chat HUD.
 */
public final class VoiceChatHudMoveScreen extends GuiScreen {
    private final GuiScreen parent;
    private boolean dragging;
    private int dragOffsetX;
    private int dragOffsetY;

    public VoiceChatHudMoveScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        buttonList.add(new GuiButton(1, width / 2 - 104, height - 28, 100, 18, "Reset Pos"));
        buttonList.add(new GuiButton(2, width / 2 + 4, height - 28, 100, 18, "Done"));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (button.id == 1 && mod != null) {
            mod.settings.hudX = 6;
            mod.settings.hudY = 6;
            mod.settings.save();
        } else if (button.id == 2) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton != 0) return;
        int[] b = VoiceChatHud.computeBounds(mc, true);
        if (mouseX >= b[0] && mouseX <= b[0] + b[2] && mouseY >= b[1] && mouseY <= b[1] + b[3]) {
            dragging = true;
            dragOffsetX = mouseX - b[0];
            dragOffsetY = mouseY - b[1];
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        if (!dragging) return;
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;
        int[] b = VoiceChatHud.computeBounds(mc, true);
        int nx = Math.max(0, Math.min(width - b[2], mouseX - dragOffsetX));
        int ny = Math.max(0, Math.min(height - b[3], mouseY - dragOffsetY));
        mod.settings.hudX = nx;
        mod.settings.hudY = ny;
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (dragging) {
            dragging = false;
            if (VoiceChatModule.INSTANCE != null) {
                VoiceChatModule.INSTANCE.settings.save();
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "\u00a7fDrag the Voice Chat HUD to move it", width / 2, 10, 0xFFFFFF);
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod != null) {
            VoiceChatHud.renderAt(mod.settings.hudX, mod.settings.hudY, true, true);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public void onGuiClosed() {
        if (VoiceChatModule.INSTANCE != null) {
            VoiceChatModule.INSTANCE.settings.save();
        }
    }
}
