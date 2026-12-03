package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

/**
 * Asks before the pause menu's leave button ("Disconnect" / "Save and Quit to Title") acts: either on a small screen of
 * its own or by turning the button into a question that needs a second press. {@code PauseScreenMixin} hands every press
 * of that button to {@link #holdBack}; every other pause-menu button keeps working as before.
 */
public final class ConfirmDisconnectModule extends Module {
    static volatile ConfirmDisconnectModule instance;

    public final Setting.Toggle onButton = add(new Setting.Toggle("Ask on the button itself", false,
            "The leave button asks on a second click instead of opening a screen"));
    public final Setting.Toggle inWorlds = add(new Setting.Toggle("Ask in singleplayer", true, "Confirm before leaving a local world"));
    public final Setting.Toggle onServers = add(new Setting.Toggle("Ask on servers", true, "Confirm before disconnecting from a server"));
    public final Setting.Slider delay = add(new Setting.Slider("Confirm delay", 0f, 0f, 10f, 0.1f, "Seconds before the confirm button can be pressed"));
    public final Setting.Toggle leaveFirst = add(new Setting.Toggle("Leave button first", false,
            "Put the leave button on the left and the back button on the right"));

    private PauseScreen questionMenu;
    private Button questionButton;
    private int questionWait;

    public ConfirmDisconnectModule() {
        super("Confirm Disconnect", "UTILITY", "Ask before leaving a server or world", true);
        instance = this;
    }

    int waitTicks() { return Math.max(0, Math.round(delay.get() * 20f)); }

    /** The leave button was pressed: true when vanilla must not act now (a question is shown instead). */
    public static boolean holdBack(PauseScreen menu, Button button) {
        ConfirmDisconnectModule m = instance;
        if (m == null || !m.enabled() || menu == null || button == null) return false;
        try {
            return m.ask(menu, button);
        } catch (Throwable t) {
            Luka.report("Confirm Disconnect", t);
            return false;
        }
    }

    private boolean ask(PauseScreen menu, Button button) {
        boolean local = mc.isLocalServer();
        if (local ? !inWorlds.on() : !onServers.on()) return false;
        if (onButton.on()) {
            if (questionMenu == menu && questionButton == button) {
                if (questionWait > 0) return true;
                leaveNow(menu, button);
                return true;
            }
            questionMenu = menu;
            questionButton = button;
            questionWait = waitTicks();
            button.setMessage(Component.literal(local ? "Really save and quit?" : "Really disconnect?").withStyle(ChatFormatting.RED));
            button.active = questionWait <= 0;
            return true;
        }
        mc.setScreen(new ConfirmDisconnectScreen(this, menu, button, local));
        return true;
    }

    @Override
    public void tick() {
        if (questionMenu == null) return;
        if (mc.screen != questionMenu) {
            questionMenu = null;
            questionButton = null;
            return;
        }
        if (questionWait > 0 && --questionWait <= 0 && questionButton != null) questionButton.active = true;
    }

    /** Does what vanilla's leave button does (a pending chat report draft is still offered first). */
    void leaveNow(PauseScreen menu, Button button) {
        questionMenu = null;
        questionButton = null;
        if (button != null) button.active = false;
        mc.getReportingContext().draftReportHandled(mc, menu, () -> mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE), true);
    }
}
