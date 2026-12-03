package dev.luka.module.chat;

import dev.luka.Luka;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;

/** The small "are you sure" screen between the pause menu's leave button and actually leaving. */
final class ConfirmDisconnectScreen extends net.minecraft.client.gui.screens.Screen {
    private final ConfirmDisconnectModule module;
    private final PauseScreen pauseMenu;
    private final Button pauseLeaveButton;
    private final boolean local;
    private int wait;
    private Button leaveButton;

    ConfirmDisconnectScreen(ConfirmDisconnectModule module, PauseScreen pauseMenu, Button pauseLeaveButton, boolean local) {
        super(Component.literal(local ? "Save and leave this world?" : "Leave this server?"));
        this.module = module;
        this.pauseMenu = pauseMenu;
        this.pauseLeaveButton = pauseLeaveButton;
        this.local = local;
        this.wait = module.waitTicks();
    }

    @Override
    protected void init() {
        int top = height / 4 + 36;
        int leftX = width / 2 - 102;
        int rightX = width / 2 + 2;
        boolean leaveLeft = module.leaveFirst.on();
        leaveButton = addRenderableWidget(Button.builder(Component.literal(local ? "Save and quit" : "Disconnect"), b -> leave())
                .bounds(leaveLeft ? leftX : rightX, top, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(leaveLeft ? rightX : leftX, top, 100, 20).build());
        leaveButton.active = wait <= 0;
    }

    private void leave() {
        if (wait > 0) return;
        try {
            module.leaveNow(pauseMenu, pauseLeaveButton);
        } catch (Throwable t) {
            Luka.report("Confirm Disconnect leave", t);
        }
    }

    @Override
    public void tick() {
        if (wait > 0 && --wait <= 0 && leaveButton != null) leaveButton.active = true;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(pauseMenu);
    }

    @Override
    public boolean isPauseScreen() {
        return pauseMenu == null || pauseMenu.isPauseScreen();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(font, title, width / 2, height / 4 + 10, 0xFFFFFFFF);
    }
}
