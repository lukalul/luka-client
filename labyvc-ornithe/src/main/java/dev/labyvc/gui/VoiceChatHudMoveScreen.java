package dev.labyvc.gui;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.luka.LukaBridge;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Drag-to-reposition screen for the Voice Chat HUD and Speaking Icon.
 */
public final class VoiceChatHudMoveScreen extends GuiScreen {
    private final GuiScreen parent;
    // 0 = none, 1 = player HUD, 2 = speaking icon
    private int dragTarget;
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
            mod.settings.iconX = -1;
            mod.settings.iconY = -1;
            mod.settings.save();
        } else if (button.id == 2) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton != 0) return;

        if (!LukaBridge.isPresent()) {
            int[] b = VoiceChatHud.computeBounds(mc, true);
            if (b[2] > 0 && b[3] > 0
                    && mouseX >= b[0] - 3 && mouseX <= b[0] + b[2] + 3
                    && mouseY >= b[1] - 3 && mouseY <= b[1] + b[3] + 3) {
                dragTarget = 1;
                dragOffsetX = mouseX - b[0];
                dragOffsetY = mouseY - b[1];
                return;
            }
        }

        int[] ib = VoiceChatHud.computeIconBounds(mc);
        if (mouseX >= ib[0] - 2 && mouseX <= ib[0] + ib[2] + 2
                && mouseY >= ib[1] - 2 && mouseY <= ib[1] + ib[3] + 2) {
            dragTarget = 2;
            dragOffsetX = mouseX - ib[0];
            dragOffsetY = mouseY - ib[1];
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        if (dragTarget == 0) return;
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;

        if (dragTarget == 1) {
            int[] b = VoiceChatHud.computeBounds(mc, true);
            int nx = Math.max(0, Math.min(width - b[2], mouseX - dragOffsetX));
            int ny = Math.max(0, Math.min(height - b[3], mouseY - dragOffsetY));
            mod.settings.hudX = nx;
            mod.settings.hudY = ny;
        } else if (dragTarget == 2) {
            int nx = Math.max(0, Math.min(width - VoiceChatHud.ICON_SIZE, mouseX - dragOffsetX));
            int ny = Math.max(0, Math.min(height - VoiceChatHud.ICON_SIZE, mouseY - dragOffsetY));
            mod.settings.iconX = nx;
            mod.settings.iconY = ny;
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (dragTarget != 0) {
            dragTarget = 0;
            if (VoiceChatModule.INSTANCE != null) {
                VoiceChatModule.INSTANCE.settings.save();
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        String title = LukaBridge.isPresent()
                ? "\u00a7fDrag the Speaking Icon to move it \u00a77(Move Player HUD in Luka HUD editor)"
                : "\u00a7fDrag the Voice Chat HUD or Speaking Icon to move";
        drawCenteredString(fontRendererObj, title, width / 2, 10, 0xFFFFFF);
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod != null) {
            if (!LukaBridge.isPresent()) {
                VoiceChatHud.renderAt(mod.settings.hudX, mod.settings.hudY, true, true);
            }
            VoiceChatHud.renderStatusIconPreview(mc, true);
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
