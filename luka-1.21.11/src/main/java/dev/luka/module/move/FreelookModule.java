package dev.luka.module.move;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;

/**
 * Freelook: while active the mouse turns the camera and the player keeps facing (and walking) where it did. The camera
 * takes its angles from {@link #cameraYaw}/{@link #cameraPitch} (CameraMixin), the mouse goes to {@link #turn}
 * (MouseHandlerMixin).
 *
 * <p>Servers that forbid it, as in 1.8.9: Hypixel always, and any server that sends "freelook:disable" (the community
 * freelook switch; luka registers that channel and says hello on "freelook:handshake" when it joins, except on Shotbow).
 */
public final class FreelookModule extends Module {
    private static final String[] VIEWS = {"Own eyes", "Behind you", "Facing you"};
    private static final String HELD = "While held", TAP_OR_HOLD = "Tap or hold", TOGGLE = "Press on / press off";
    private static final String F5_KEEP_LOOKING = "Switch view, keep looking", F5_END_KEEP = "End and keep new view",
            F5_IGNORE = "Ignore the view key", F5_END_RESTORE = "End and restore old view";
    public static final String QUIT_CHANNEL = "freelook:disable";
    private static final String HELLO_CHANNEL = "freelook:handshake";
    /** Seconds the camera takes to glide out to its normal distance at the start. */
    private static final double GLIDE_SECONDS = 0.66;
    private static volatile FreelookModule instance;

    private final Setting.Key key = add(new Setting.Key("Look-around key", 0, "Click, then press a key; Escape clears it"));
    private final Setting.Choice view = add(new Setting.Choice("Camera view while looking", VIEWS[1], "View used while freelook is on", VIEWS));
    private final Setting.Choice keyStyle = add(new Setting.Choice("Key behaviour", HELD, "How the key starts and ends it", HELD, TAP_OR_HOLD, TOGGLE));
    private final Setting.Slider longPress = add(new Setting.Slider("Long-press time (ms)", 300, 50, 1000, 50,
            "Tap or hold: a press longer than this ends on release"));
    private final Setting.Choice viewKey = add(new Setting.Choice("When F5 is pressed", F5_END_KEEP, "What the view key does while looking around",
            F5_KEEP_LOOKING, F5_END_KEEP, F5_IGNORE, F5_END_RESTORE));

    private final Setting.Toggle glide = add(new Setting.Toggle("Glide out at start", true, "The camera eases out instead of jumping back"));
    private final Setting.Slider speed = add(new Setting.Slider("Mouse speed (%)", 100, 10, 200, 5, "100 matches the normal mouse speed"));
    private final Setting.Slider smoothing = add(new Setting.Slider("Cinematic smoothing (%)", 0, 0, 100, 5,
            "0 is off; above 0 uses vanilla's cinematic camera while looking"));

    private final Setting.Toggle sideways = add(new Setting.Toggle("Turn sideways", true, "Mouse can turn the camera left and right"));
    private final Setting.Toggle flipSideways = add(new Setting.Toggle("Reverse sideways", false, ""));
    private final Setting.Toggle upDown = add(new Setting.Toggle("Turn up and down", true, "Mouse can tilt the camera"));
    private final Setting.Toggle flipUpDown = add(new Setting.Toggle("Reverse up and down", false, ""));
    private final Setting.Toggle stopAtVertical = add(new Setting.Toggle("Stop at straight up/down", true, "The camera cannot tilt past vertical"));

    private boolean looking;
    private CameraType viewBefore = CameraType.FIRST_PERSON, viewNow = CameraType.THIRD_PERSON_BACK;
    private volatile float yaw, pitch;
    private long glideFrom;
    private long pressedAt;
    private boolean mayEndOnRelease;
    private int presses;
    private Object connection;
    private boolean serverSaidNo;
    private static volatile boolean disableReceived;

    public FreelookModule() {
        super("Freelook", "UTILITY", "Look around without turning, on a key you choose", true);
        instance = this;
    }

    @Override
    protected void onDisable() {
        if (looking) finish(true);
    }

    @Override
    public boolean onKey(int code) {
        if (code != 0 && code == key.code()) presses++;
        return false;
    }

    // ---- tick ----

    @Override
    public void tick() {
        watchConnection();
        if (disableReceived) {
            disableReceived = false;
            serverMessage();
        }
        int pressed = presses;
        presses = 0;
        if (!usable()) {
            if (looking) finish(true);
            return;
        }
        readKey(pressed);
        if (looking && mc.options.getCameraType() != viewNow) viewChanged(mc.options.getCameraType());
    }

    private boolean usable() {
        return enabled() && mc.player != null && mc.level != null && !serverForbids();
    }

    private boolean serverForbids() {
        if (serverSaidNo) return true;
        String host = host();
        return host.equals("hypixel.net") || host.endsWith(".hypixel.net");
    }

    private void readKey(int pressed) {
        boolean down = key.code() != 0 && key.isDown() && mc.screen == null;
        String style = keyStyle.get();
        if (HELD.equals(style)) {
            if (down && !looking) begin();
            else if (!down && looking) finish(true);
        } else if (TOGGLE.equals(style)) {
            for (int i = 0; i < pressed; i++) {
                if (looking) finish(true);
                else begin();
            }
        } else {
            if (pressed > 0) {
                if (looking) {
                    finish(true);
                    mayEndOnRelease = false;
                } else {
                    begin();
                    pressedAt = System.currentTimeMillis();
                    mayEndOnRelease = looking;
                }
            }
            if (looking && mayEndOnRelease && !down) {
                mayEndOnRelease = false;
                if (System.currentTimeMillis() - pressedAt > longPress.get()) finish(true);
            }
        }
    }

    private void begin() {
        if (mc.player == null || mc.getCameraEntity() != mc.player) return;
        viewBefore = mc.options.getCameraType();
        viewNow = chosenView();
        mc.options.setCameraType(viewNow);
        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
        glideFrom = System.nanoTime();
        looking = true;
    }

    private void finish(boolean restoreView) {
        looking = false;
        mayEndOnRelease = false;
        if (restoreView && mc.options != null) mc.options.setCameraType(viewBefore);
    }

    private CameraType chosenView() {
        int index = Arrays.asList(VIEWS).indexOf(view.get());
        return CameraType.values()[index < 0 ? 1 : index];
    }

    /** The view key changed the view while looking around: apply the "When F5 is pressed" choice. */
    private void viewChanged(CameraType wanted) {
        String choice = viewKey.get();
        if (F5_KEEP_LOOKING.equals(choice)) {
            if (viewNow.isFirstPerson() && !wanted.isFirstPerson()) glideFrom = System.nanoTime();
            viewNow = wanted;
        } else if (F5_END_KEEP.equals(choice)) {
            finish(false);
        } else if (F5_IGNORE.equals(choice)) {
            mc.options.setCameraType(viewNow);
        } else {
            finish(true);
        }
    }

    // ---- connection and server rules ----

    private void watchConnection() {
        ClientPacketListener now = mc.getConnection();
        if (now == connection) return;
        connection = now;
        serverSaidNo = false;
        disableReceived = false;
        if (looking) finish(true);
        if (now != null) announce(now);
    }

    /** Fabric API's networking is installed (it owns minecraft:register then). */
    static final boolean FABRIC_NETWORKING = fabricNetworking();

    private static boolean fabricNetworking() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("fabric-networking-api-v1");
        } catch (Throwable t) {
            return false;
        }
    }

    /** Tells the server this client understands the community freelook switch (Shotbow is left alone). */
    private void announce(ClientPacketListener net) {
        String host = host();
        if (host.equals("shotbow.com") || host.endsWith(".shotbow.com") || host.equals("shotbow.net") || host.endsWith(".shotbow.net")) return;
        try {
            // the body of minecraft:register ("freelook:disable") is written by DiscardedPayloadMixin. With Fabric API installed,
            // minecraft:register belongs to Fabric's networking (its RegistrationPayload codec), and a plain payload on that
            // channel fails to encode and drops the connection (found 2026-11-28: no world or server could be joined). Then
            // luka does not register; a server's "freelook:disable" is still obeyed when it arrives (CustomPayloadMixin).
            if (!FABRIC_NETWORKING) net.send(new ServerboundCustomPayloadPacket(new DiscardedPayload(Identifier.withDefaultNamespace("register"))));
            net.send(new ServerboundCustomPayloadPacket(new DiscardedPayload(Identifier.parse(HELLO_CHANNEL))));
        } catch (Throwable t) {
            Luka.report("freelook announce", t);
        }
    }

    /** Lower-case host of the current server without port, or "" in single player. */
    private String host() {
        ServerData server = mc.getCurrentServer();
        if (server == null || server.ip == null) return "";
        String host = server.ip.trim().toLowerCase(Locale.ROOT);
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host;
    }

    /** A plugin message on "freelook:disable" arrived (any thread; handled on the next tick). */
    public static void disableFromServer() {
        disableReceived = true;
    }

    private void serverMessage() {
        boolean first = !serverSaidNo;
        serverSaidNo = true;
        if (looking) finish(true);
        if (first && mc.player != null) {
            mc.player.displayClientMessage(Component.literal("This server has switched Freelook off until you reconnect.").withStyle(ChatFormatting.RED), false);
        }
    }

    // ---- render-time questions (pure reads) ----

    private boolean steering() {
        return looking && mc.player != null && mc.getCameraEntity() == mc.player;
    }

    /** Mouse movement for the player; true when the camera took it and the player must not turn. */
    public static boolean turn(Entity entity, double dx, double dy) {
        FreelookModule m = instance;
        if (m == null || !m.steering() || entity != m.mc.player) return false;
        float scale = 0.15f * m.speed.get() / 100f;
        float y = m.yaw, p = m.pitch;
        if (m.sideways.on()) y += (float) dx * scale * (m.flipSideways.on() ? -1f : 1f);
        if (m.upDown.on()) p += (float) dy * scale * (m.flipUpDown.on() ? -1f : 1f);
        if (m.stopAtVertical.on()) p = Math.max(-90f, Math.min(90f, p));
        else if (p > 180f) p -= 360f;
        else if (p < -180f) p += 360f;
        m.yaw = y;
        m.pitch = p;
        return true;
    }

    public static float cameraYaw(Entity entity, float vanilla) {
        FreelookModule m = instance;
        return m != null && entity == m.mc.player && m.steering() ? m.yaw : vanilla;
    }

    public static float cameraPitch(Entity entity, float vanilla) {
        FreelookModule m = instance;
        return m != null && entity == m.mc.player && m.steering() ? m.pitch : vanilla;
    }

    /** Multiplier for the third-person camera distance (the glide at the start). */
    public static float orbitScale() {
        FreelookModule m = instance;
        if (m == null || !m.steering() || !m.glide.on() || m.viewNow.isFirstPerson()) return 1f;
        double t = (System.nanoTime() - m.glideFrom) / (GLIDE_SECONDS * 1.0E9);
        if (t >= 1) return 1f;
        if (t <= 0) return 0f;
        double rest = 1 - t;
        return (float) (1 - rest * rest * rest);
    }

    public static boolean forcesSmoothCamera() {
        FreelookModule m = instance;
        return m != null && m.steering() && m.smoothing.get() > 0f;
    }
}
