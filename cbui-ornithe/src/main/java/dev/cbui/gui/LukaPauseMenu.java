package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.GameSkin;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.gui.onyx.OnyxOptions;
import dev.cbui.gui.onyx.PausePanel;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiScreen;

/**
 * The pause screen: Back to Game, Mods & HUD, Friends, Rejoin, the logo and the server. Settings > Menus > "Pause menu" gives the game's own back, with one
 * extra button, Mods, in the free row between the statistics and the options. The game's buttons stay the game's, so the confirm-disconnect feature and other mods hooking the screen keep working.
 */
public final class LukaPauseMenu extends GuiIngameMenu {
    private static final int HUD_BUTTON = 9101, FRIENDS_BUTTON = 9102, REJOIN_BUTTON = 9103;

    /** Pause screens made by the game are swapped for ours; anything else (ours already, a subclass from another mod) is left alone. */
    public static GuiScreen swap(GuiScreen screen) {
        if (screen == null || screen.getClass() != GuiIngameMenu.class) return screen;
        try { return new LukaPauseMenu(); }
        catch (Throwable error) { Cbui.reportOnce("pause menu construction", error); return screen; }
    }

    @Override public void initGui() {
        super.initGui();
        try {
            // vanilla rows sit at height/4 + 24 (back to game), + 48 (achievements / statistics), + 96 (options / LAN), + 120 (disconnect)
            int row = this.height / 4 + 72 - 16;
            if (!GameSkin.on()) {
                this.buttonList.add(new GuiButton(HUD_BUTTON, this.width / 2 - 100, row, 200, 20, "Mods"));
            } else if (dev.cbui.Release.SOCIAL) {
                this.buttonList.add(new GuiButton(HUD_BUTTON, this.width / 2 - 100, row, 98, 20, "Mods & HUD"));
                this.buttonList.add(new GuiButton(FRIENDS_BUTTON, this.width / 2 + 2, row, 98, 20, "Friends"));
            } else {
                this.buttonList.add(new GuiButton(HUD_BUTTON, this.width / 2 - 100, row, 200, 20, "Mods & HUD"));
            }
        } catch (Throwable error) { Cbui.reportOnce("pause menu HUD button", error); }
        try { if (GameSkin.on()) { if (gamePlaces()) rejoinPlace(); else column(); } }
        catch (Throwable error) { Cbui.reportOnce("pause menu layout", error); }
    }

    /** Settings > Menus > "Pause menu": Minecraft's own pause menu instead of luka's. */
    public static boolean plain() {
        return "minecraft".equalsIgnoreCase(OnyxOptions.text("pauseMenu", "luka"));
    }

    /** Settings > Menus > "Pause menu buttons": the buttons where the game puts them, instead of luka's column. */
    private static boolean gamePlaces() {
        return "minecraft".equalsIgnoreCase(OnyxOptions.text("pauseButtons", "luka"));
    }

    /** The game's places: only Rejoin is new, where Open to LAN would be greyed out. */
    private void rejoinPlace() {
        PausePanel.place(0, 0, 0, 0);
        if (mc.isIntegratedServerRunning() || mc.getCurrentServerData() == null) return;
        GuiButton lan = null;
        for (Object o : this.buttonList) if (((GuiButton) o).id == 7) lan = (GuiButton) o;
        if (lan == null) return;
        lan.visible = false;
        this.buttonList.add(new GuiButton(REJOIN_BUTTON, lan.xPosition, lan.yPosition, 98, 20, "Rejoin"));
    }

    /** With luka's buttons: one column in the middle, the logo over it and the server under it. The buttons and what they do stay the game's. */
    private void column() {
        boolean server = !mc.isIntegratedServerRunning();
        if (server && mc.getCurrentServerData() != null) this.buttonList.add(new GuiButton(REJOIN_BUTTON, 0, 0, 98, 20, "Rejoin"));
        // {id, row, half (0 the whole width, 1 left, 2 right)}
        int[][] places = { {4, 0, 0}, {HUD_BUTTON, 1, 0}, {FRIENDS_BUTTON, 2, 1}, {0, 2, 2}, {5, 3, 1}, {6, 3, 2}, {7, 4, 0}, {REJOIN_BUTTON, 4, 0}, {1, 5, 0} };
        float unit = 1 / Onyx.units(1000, Onyx.SCREEN) * 1000;
        int gap = Math.max(2, Math.round(8 * unit)), h = Math.max(12, Math.round(40 * unit));
        int w = Math.max(120, Math.round(PausePanel.COLUMN_W * unit)), x = (this.width - w) / 2, rows = 6 * (h + gap);
        int over = Math.round(PausePanel.ABOVE * unit), under = Math.round(PausePanel.BELOW * unit);
        // the whole stack in the middle; on a low window the buttons alone
        int top = over + rows + under <= this.height ? (this.height - over - rows - under) / 2 + over : Math.max(2, (this.height - rows) / 2);
        PausePanel.place(x, top, w, rows);
        int extra = 0, half = (w - gap) / 2;
        for (Object o : this.buttonList) {
            GuiButton b = (GuiButton) o;
            int[] place = null;
            for (int[] p : places) if (p[0] == b.id) place = p;
            if (b.id == 7 && server) b.visible = false; // always greyed out on a server: Rejoin has its place
            GameSkin.Sized size = (GameSkin.Sized) b;
            if (place == null) { // a button another mod added: its own column beside this one
                size.cbui$size(0, h);
                b.xPosition = x + w + 2 * gap;
                b.yPosition = top + extra++ * (h + gap);
                continue;
            }
            size.cbui$size(place[2] == 0 ? w : half, h);
            b.xPosition = place[2] == 2 ? x + w - half : x;
            b.yPosition = top + place[1] * (h + gap) + (place[0] == 1 ? gap : 0);
        }
    }

    private static String glyph(int id) {
        switch (id) {
            case 4: return "play";
            case HUD_BUTTON: return "list";
            case FRIENDS_BUTTON: return "people";
            case 0: return "gear";
            case 5: return "trophy";
            case 6: return "chart";
            case 7: return "signal";
            case REJOIN_BUTTON: return "reset";
            case 1: return "door";
            default: return null;
        }
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (!GameSkin.on()) { super.drawScreen(mouseX, mouseY, partialTicks); return; }
        try { PausePanel.draw(); }
        catch (Throwable error) { Onyx.recover(); Cbui.reportOnce("pause menu panel", error); }
        try {
            for (Object o : this.buttonList) {
                GuiButton b = (GuiButton) o;
                GameSkin.glyph = glyph(b.id);
                b.drawButton(this.mc, mouseX, mouseY);
            }
        } finally { GameSkin.glyph = null; }
    }

    /** Leaves and joins the same server again. */
    private void rejoin() {
        net.minecraft.client.multiplayer.ServerData data = mc.getCurrentServerData();
        if (data == null || mc.theWorld == null) return;
        mc.theWorld.sendQuittingDisconnectingPacket();
        mc.loadWorld(null);
        mc.displayGuiScreen(new net.minecraft.client.multiplayer.GuiConnecting(
            new net.minecraft.client.gui.GuiMultiplayer(new net.minecraft.client.gui.GuiMainMenu()), mc, data));
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (button.id == FRIENDS_BUTTON) {
            try { this.mc.displayGuiScreen(new FriendsScreen(this)); }
            catch (Throwable error) { Cbui.reportOnce("pause menu friends screen", error); }
            return;
        }
        if (button.id == REJOIN_BUTTON) {
            rejoin();
            return;
        }
        if (button.id == HUD_BUTTON) {
            try { this.mc.displayGuiScreen(new ModuleMenu(this)); }
            catch (Throwable error) { Cbui.reportOnce("pause menu HUD screen", error); }
            return;
        }
        super.actionPerformed(button);
    }
}
