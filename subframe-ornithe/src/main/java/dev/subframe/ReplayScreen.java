package dev.subframe;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Transparent screen that keeps game input away from the replayed world. In the viewer it carries the controls
 * ({@link ReplayControls}: the bar at the bottom and what opens over it)
 * and the viewer's keys. While rendering or diffing, Esc aborts.
 */
class ReplayScreen extends GuiScreen {
    final ReplayControls controls = new ReplayControls(this);

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Replay r = Replay.active;
        if (r == null || !r.isPreview()) {
            return;
        }
        controls.draw(fontRendererObj, mouseX, mouseY);
    }

    // ---- mouse ----

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (ReplayControls.overlay()) {
            controls.mouseClicked(x, y, button);
            return;
        }
        Replay r = Replay.active;
        if (button == 1 && controls.rightClickKey(x, y)) {
            return;
        }
        if (r != null && r.isPreview() && Freecam.on() && button == 1) {
            if (!r.pathOn()) {
                Freecam.rightClick();
            }
            return;
        }
        if (r != null && r.isPreview() && Freecam.on() && button == 2 && !r.pathOn()) {
            Freecam.middleClick();
            return;
        }
        if (!controls.mouseClicked(x, y, button) && r != null && button == 0) {
            controls.pressWorld(r);
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long timeSinceLastClick) {
        controls.mouseDragged(x, y);
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        controls.mouseReleased();
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && getClass() == ReplayScreen.class && !ReplayControls.overlay()) {
            controls.wheel(wheel, Mouse.getEventX() * width / mc.displayWidth);
        }
    }

    // ---- keys ----

    /**
     * The game reports key presses to other mods (their hotkeys, HUD editors, ...) only while no screen is open, and
     * this screen is always open. So pass every key event on the way the game itself would: update the key binding
     * state and fire Forge's key input event.
     */
    @Override
    public void handleKeyboardInput() {
        boolean held = ReplayControls.overlay();
        super.handleKeyboardInput();
        if (held || ReplayControls.overlay()) {
            return; // the menu and the tour keep the keys from the camera and the game
        }
        try {
            int key = Keyboard.getEventKey() == 0 ? Keyboard.getEventCharacter() + 256 : Keyboard.getEventKey();
            boolean down = Keyboard.getEventKeyState();
            KeyBinding.setKeyBindState(key, down);
            if (down) {
                KeyBinding.onTick(key);
            }
            mc.dispatchKeypresses();
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("Could not pass a key press on to other mods: " + t);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        if (!r.isPreview()) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                Replay.abort();
            }
            return;
        }
        if (controls.overlayKey(typedChar, keyCode)) {
            return;
        }
        long step = isShiftKeyDown() ? 1_000_000_000L : 5_000_000_000L;
        controls.poke();
        if (keyCode == Keyboard.KEY_F) {
            controls.toggleFree(r);
        } else if (keyCode == Keyboard.KEY_N) {
            controls.addPathKey(r);
        } else if (keyCode == Keyboard.KEY_M) {
            controls.removePathKey(r, isShiftKeyDown());
        } else if (keyCode == Keyboard.KEY_P) {
            if (isShiftKeyDown()) {
                controls.togglePath(r);
            } else {
                controls.playMove(r);
            }
        } else if (isCtrlKeyDown() && (keyCode == Keyboard.KEY_Z || keyCode == Keyboard.KEY_Y)) {
            controls.undo(r, keyCode == Keyboard.KEY_Y || isShiftKeyDown());
        } else if (keyCode == Keyboard.KEY_DELETE) {
            controls.deletePicked(r);
        } else if (keyCode == Keyboard.KEY_TAB) {
            Freecam.toggleCursor();
        } else if (keyCode == mc.gameSettings.keyBindTogglePerspective.getKeyCode()) {
            cyclePerspective();
        } else if (keyCode == Keyboard.KEY_ESCAPE) {
            controls.openMenu();
        } else if (keyCode == SubFrameMod.clientMenuKey) {
            r.releaseForClientMenu();
        } else if (keyCode == Keyboard.KEY_SPACE) {
            r.togglePause();
        } else if (keyCode == Keyboard.KEY_R) {
            r.restartPreview();
        } else if (keyCode == Keyboard.KEY_I) {
            controls.setIn(r);
        } else if (keyCode == Keyboard.KEY_O) {
            controls.setOut(r);
        } else if (keyCode == Keyboard.KEY_X) {
            controls.clearRange(r);
        } else if (keyCode == Keyboard.KEY_C) {
            controls.saveCut(r);
        } else if (keyCode == Keyboard.KEY_L) {
            controls.toggleLoop(r);
        } else if (keyCode == Keyboard.KEY_LEFT) {
            r.seekRel(r.posNs() - step);
        } else if (keyCode == Keyboard.KEY_RIGHT) {
            r.seekRel(r.posNs() + step);
        } else if (keyCode == Keyboard.KEY_K || keyCode == Keyboard.KEY_J) {
            controls.killJump(r, keyCode == Keyboard.KEY_K);
        } else if (keyCode == Keyboard.KEY_HOME) {
            r.seekRel(0);
        } else if (keyCode == Keyboard.KEY_H) {
            ReplayControls.showKeys = !ReplayControls.showKeys;
        }
    }

    /** The perspective key (F5 by default): as recorded, first person, behind, in front. Not while the free camera is on. */
    private void cyclePerspective() {
        if (Freecam.on()) {
            return;
        }
        Replay.cycleView();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
