package dev.luka.module.chat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

/**
 * After a kick, a server restart or a lost connection, joins the same server again after a short countdown. The
 * disconnect screen gets a button ({@code DisconnectedScreenMixin}) that shows the countdown and reconnects at once when
 * clicked; Escape on that screen stops the countdown.
 */
public final class AutoReconnectModule extends Module {
    static volatile AutoReconnectModule instance;

    public final Setting.Slider delay = add(new Setting.Slider("Delay", 5f, 1f, 60f, 1f, "Seconds to wait on the disconnect screen before trying again"));
    public final Setting.Slider attempts = add(new Setting.Slider("Attempts", 5f, 1f, 30f, 1f, "How many times in a row to try before giving up"));

    private ServerData last;
    private int ticksLeft = -1;
    private int tries;
    private boolean cancelled;
    private Button button;

    public AutoReconnectModule() {
        super("Auto Reconnect", "UTILITY", "Join the server again after being disconnected", true);
        instance = this;
    }

    private int maxTries() { return Math.round(attempts.get()); }

    /** The disconnect screen is being built: the button to add to it, or null for none. */
    public static Button createButton() {
        AutoReconnectModule m = instance;
        if (m == null || !m.enabled() || m.last == null) return null;
        m.button = Button.builder(m.label(), b -> m.reconnect()).width(200).build();
        return m.button;
    }

    /** Escape on the disconnect screen: stop counting. True when a countdown was running. */
    public static boolean escape() {
        AutoReconnectModule m = instance;
        if (m == null || m.ticksLeft < 0) return false;
        m.cancelled = true;
        m.ticksLeft = -1;
        m.relabel();
        return true;
    }

    private Component label() {
        if (ticksLeft >= 0) return Component.literal("Reconnect in " + (ticksLeft + 19) / 20 + "s");
        if (!cancelled && tries < maxTries() && enabled()) {
            return Component.literal("Reconnect in " + Math.round(delay.get()) + "s");
        }
        return Component.literal("Reconnect");
    }

    private void relabel() {
        if (button != null) button.setMessage(label());
    }

    @Override
    public void tick() {
        if (mc.level != null && mc.player != null) {
            ServerData data = mc.getCurrentServer();
            if (data != null) last = data;
            tries = 0;
            cancelled = false;
            ticksLeft = -1;
            button = null;
            return;
        }
        if (!(mc.screen instanceof DisconnectedScreen)) {
            ticksLeft = -1;
            button = null;
            return;
        }
        if (!enabled() || last == null || cancelled || tries >= maxTries()) {
            if (ticksLeft >= 0) {
                ticksLeft = -1;
                relabel();
            }
            return;
        }
        if (ticksLeft < 0) {
            ticksLeft = Math.round(delay.get() * 20);
            relabel(); // a countdown that starts on an open screen (Attempts raised) shows at once
        }
        if (--ticksLeft > 0) {
            if (ticksLeft % 20 == 0) relabel();
            return;
        }
        ticksLeft = -1;
        reconnect();
    }

    private void reconnect() {
        ServerData data = last;
        if (data == null) return;
        tries++;
        ticksLeft = -1;
        button = null;
        try {
            ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc, ServerAddress.parseString(data.ip), data, false, null);
        } catch (Throwable t) {
            Luka.report("auto reconnect", t);
        }
    }
}
