package dev.luka.module.move;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

/**
 * Snap Tap (SOCD cleaning), as on 1.8.9: when both keys of an opposite pair are held (A+D or W+S), vanilla adds them up to
 * zero and you stop. With this on, the key pressed last wins (or the one held first, in that mode); letting go of it hands
 * control back to the other key if it is still held. Only the result of the movement input is changed (the losing key is
 * left out of this tick's input, so the movement and the input the server gets agree); no key presses are faked. Nothing
 * changes while a screen is open (vanilla lets go of the keys there).
 *
 * <p>Servers can switch it off the way they switch off Freelook: a plugin message on "snaptap:disable" or "socd:disable"
 * (both ids are registered in luka's minecraft:register, see DiscardedPayloadMixin) turns it off until you reconnect.
 */
public final class SnapTapModule extends Module {
    private static final String LAST = "Last pressed";
    private static final String FIRST = "First pressed";
    /** The plugin channels servers use to switch it off (the module's own id and the other name for the same thing). */
    public static final String[] QUIT_CHANNELS = {"snaptap:disable", "socd:disable"};

    private static volatile SnapTapModule instance;
    private static volatile boolean disableReceived;

    private final Setting.Toggle strafe = add(new Setting.Toggle(
            "Strafe (A/D)", true, "Holding both moves you one way instead of stopping"));
    private final Setting.Toggle forward = add(new Setting.Toggle(
            "Forward/back (W/S)", false, "Holding both moves you one way instead of stopping"));
    private final Setting.Choice mode = add(new Setting.Choice("Which key wins", LAST,
            "Last pressed: the newer key takes over. First pressed: the key you were already holding keeps control.", LAST, FIRST));

    private final Axis strafeAxis = new Axis();
    private final Axis forwardAxis = new Axis();

    private ClientPacketListener connection;
    private boolean serverSaidNo;

    public SnapTapModule() {
        super("Snap Tap", "UTILITY", "Holding two opposite movement keys moves you toward the last (or first) one pressed instead of stopping", false);
        instance = this;
    }

    /** A plugin message on one of {@link #QUIT_CHANNELS} arrived (any thread; handled on the next tick). */
    public static void disableFromServer() {
        disableReceived = true;
    }

    /** Whether {@code channel} is one of the ids servers use to switch Snap Tap off. */
    public static boolean isQuitChannel(String channel) {
        for (String c : QUIT_CHANNELS) if (c.equals(channel)) return true;
        return false;
    }

    @Override
    public void tick() {
        ClientPacketListener now = mc.getConnection();
        if (now != connection) {
            connection = now;
            serverSaidNo = false;
            disableReceived = false;
        }
        if (disableReceived) {
            disableReceived = false;
            boolean first = !serverSaidNo;
            serverSaidNo = true;
            if (first && enabled() && mc.player != null) {
                mc.player.displayClientMessage(Component.literal("This server has switched Snap Tap off until you reconnect.").withStyle(ChatFormatting.RED), false);
            }
        }
    }

    /**
     * Called at the end of KeyboardInput.tick, after vanilla has read the keys. Returns the move vector to use, or null to keep
     * vanilla's; {@code input} is replaced through {@code out[0]} when a key is left out.
     */
    public static Vec2 apply(Input input, Input[] out) {
        SnapTapModule m = instance;
        if (m == null || input == null) return null;
        if (!m.enabled() || m.serverSaidNo || m.mc.screen != null || m.mc.player == null) {
            m.strafeAxis.reset();
            m.forwardAxis.reset();
            return null;
        }
        boolean left = input.left(), right = input.right(), ahead = input.forward(), back = input.backward();
        boolean lastWins = !FIRST.equals(m.mode.get());
        int side = m.strafeAxis.track(left, right);
        int straight = m.forwardAxis.track(ahead, back);
        boolean changed = false;
        if (m.strafe.on() && left && right) {
            int pick = lastWins ? side : -side;
            if (pick != 0) {
                left = pick > 0;
                right = pick < 0;
                changed = true;
            }
        }
        if (m.forward.on() && ahead && back) {
            int pick = lastWins ? straight : -straight;
            if (pick != 0) {
                ahead = pick > 0;
                back = pick < 0;
                changed = true;
            }
        }
        if (!changed) return null;
        out[0] = new Input(ahead, back, left, right, input.jump(), input.shift(), input.sprint());
        // as KeyboardInput.calculateImpulse: x is the strafe (left positive), y forward
        return new Vec2(impulse(left, right), impulse(ahead, back)).normalized();
    }

    private static float impulse(boolean plus, boolean minus) {
        return plus == minus ? 0f : plus ? 1f : -1f;
    }

    /** Press order of one pair of opposite keys, followed tick by tick from when each key goes down. */
    private static final class Axis {
        private boolean wasPlus;
        private boolean wasMinus;
        /** +1 when the plus key went down most recently, -1 for the minus key, 0 when unknown (both in the same tick). */
        private int newest;

        /** Updates the order with this tick's key states and returns which key went down last. */
        int track(boolean plus, boolean minus) {
            boolean plusNew = plus && !wasPlus;
            boolean minusNew = minus && !wasMinus;
            if (plusNew && !minusNew) newest = 1;
            else if (minusNew && !plusNew) newest = -1;
            else if (plusNew) newest = 0; // both went down in the same tick: no order, stay neutral like vanilla
            wasPlus = plus;
            wasMinus = minus;
            return newest;
        }

        void reset() {
            wasPlus = false;
            wasMinus = false;
            newest = 0;
        }
    }
}
