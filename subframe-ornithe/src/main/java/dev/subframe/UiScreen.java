package dev.subframe;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** A replay screen drawn with {@link Ui}: it says what it looks like, the clicks and keys find their way by themselves. */
abstract class UiScreen extends GuiScreen {
    final Ui ui = new Ui();

    /** Draws the screen (between the look's begin and end). */
    abstract void paint();

    /** Esc. */
    abstract void back();

    /** A key no box took; Esc comes to {@link #back}. */
    void pressed(char c, int key) {
    }

    /** Runs before anything is drawn; false when it opened another screen. */
    boolean ready() {
        return mc.currentScreen == this;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (!ready()) {
            return;
        }
        ui.begin(this, mouseX, mouseY);
        try {
            ui.backdrop();
            paint();
        } finally {
            ui.end();
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button == 0) {
            ui.layout();
            ui.pointer(this, x, y);
            ui.click();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            ui.wheel(wheel);
        }
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (ui.key(c, key)) {
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            back();
        } else {
            pressed(c, key);
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
