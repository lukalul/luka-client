package dev.subframe;

import dev.subframe.mixin.MinecraftAccessor;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.login.LoginProtocols;

/**
 * Playback. The game joins a connection that has no server behind it (an embedded netty channel) and is handed the recorded
 * packets, so the real client builds the real world. The replay owns time: every frame it works out the recording time to
 * show, applies the packets and runs the client ticks that the live game had handled by then (the game's own timer runs no
 * ticks during a replay), puts the own player's recorded state back after each tick, and sets the partial tick and the camera
 * before the frame is drawn.
 */
final class Replay {
    private static Replay current;

    static boolean active() {
        return current != null;
    }

    static Replay get() {
        return current;
    }

    static boolean isReplayConnection(Connection c) {
        Replay r = current;
        return r != null && r.conn == c;
    }

    final Recording rec;
    final Screen parent;
    private final Minecraft mc = Minecraft.getInstance();
    private Connection conn;
    private EmbeddedChannel channel;
    private PlayerSnapshot.Reader state;

    /** Joining: packets before the take are in; waiting for the level and player to exist. */
    private boolean joined;
    private int evIndex, group, ticksRun;
    long time;
    private long lastWall;
    boolean playing = true;
    double speed = 1;
    private long seekTarget = -1;
    long markIn = -1, markOut = -1;
    Output output;
    String lastError;
    private ReplayScreen screen;
    private Screen overlay;
    private int failedPackets;

    // options the replay changes, put back at the end
    private final CameraType camBefore;
    private final boolean hideGuiBefore;

    private Replay(Recording rec, Screen parent) {
        this.rec = rec;
        this.parent = parent;
        this.camBefore = mc.options.getCameraType();
        this.hideGuiBefore = mc.options.hideGui;
    }

    /** Opens a recording (from the main menu). Returns an error to show, or null. */
    static String start(File file, Screen parent) {
        if (current != null) {
            return "A replay is already open";
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            return "Leave the world first";
        }
        Recording rec;
        try {
            rec = Recording.load(file);
        } catch (IOException | RuntimeException e) {
            SubFrameMod.LOG.warn("SubFrame could not open " + file, e);
            return "Could not open " + file.getName() + ": " + e.getMessage();
        }
        Replay r = new Replay(rec, parent);
        current = r;
        try {
            r.join();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("SubFrame could not start the replay", t);
            r.stop();
            return "The replay could not start: " + t;
        }
        return null;
    }

    private void join() {
        joined = false;
        evIndex = 0;
        LukaBridge.restart();
        group = 0;
        ticksRun = 0;
        failedPackets = 0;
        state = new PlayerSnapshot.Reader(rec.schema);
        conn = new Connection(PacketFlow.CLIENTBOUND);
        Connection c = conn;
        channel = new EmbeddedChannel(new ChannelInitializer<Channel>() {
            @Override
            protected void initChannel(Channel ch) {
                Connection.configureInMemoryPipeline(ch.pipeline(), PacketFlow.CLIENTBOUND);
                c.configurePacketHandler(ch.pipeline());
            }
        });
        ((MinecraftAccessor) mc).subframe$setPendingConnection(conn);
        ClientHandshakePacketListenerImpl login = new ClientHandshakePacketListenerImpl(conn, mc, null, null, false, null,
                s -> { }, new LevelLoadTracker(), null);
        conn.initiateServerboundPlayConnection("subframe-replay", 25565, login);
        channel.runPendingTasks();
        for (byte[] r : rec.pre) {
            apply(r[0], r, 1);
        }
        channel.releaseOutbound();
    }

    // ---- packets -----------------------------------------------------------------------------------------------------

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void apply(byte type, byte[] data, int offset) {
        PacketListener l = conn.getPacketListener();
        if (l == null) {
            return;
        }
        Packet<?> p;
        try {
            ProtocolInfo<?> info;
            if (type == Recorder.LOGIN) {
                info = LoginProtocols.CLIENTBOUND;
            } else if (type == Recorder.CONFIG) {
                info = ConfigurationProtocols.CLIENTBOUND;
            } else if (l instanceof ClientPacketListener cpl) {
                info = Recorder.playInfo(cpl.registryAccess());
            } else {
                return; // a play packet while the client is not in play (cannot happen in a whole recording)
            }
            p = (Packet<?>) ((net.minecraft.network.codec.StreamCodec) info.codec()).decode(Unpooled.wrappedBuffer(data, offset, data.length - offset));
        } catch (Throwable t) {
            if (failedPackets++ < 20) {
                SubFrameMod.LOG.warn("SubFrame could not read a recorded packet: " + t);
            }
            return;
        }
        try {
            ((Packet) p).handle(l);
        } catch (Throwable t) {
            if (failedPackets++ < 20) {
                SubFrameMod.LOG.warn("SubFrame: replayed " + p.getClass().getSimpleName() + " failed: " + t);
            }
        }
        channel.runPendingTasks();
    }

    // ---- the clock ---------------------------------------------------------------------------------------------------

    /** Minecraft.runTick, in place of the timer's tick count: runs the replay's ticks itself and returns 0. */
    static int onAdvanceTime() {
        Replay r = current;
        if (r == null) {
            return -1;
        }
        try {
            r.frame();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("SubFrame replay failed", t);
            r.lastError = String.valueOf(t);
            r.stop();
        }
        return 0;
    }

    private void frame() {
        if (!joined) {
            if (mc.level == null || mc.player == null) {
                return;
            }
            joined = true;
            try {
                state.readDelta(new DataInputStream(new ByteArrayInputStream(rec.startState)));
            } catch (IOException ignored) {
            }
            state.apply(mc.player);
            if (screen == null) {
                screen = new ReplayScreen(this);
            }
            findMarkers();
            ensureScreen();
            time = rec.start();
            advanceTo(time);
            if (seekTarget >= 0) {
                time = seekTarget;
                seekTarget = -1;
                advanceTo(time);
            }
            lastWall = System.nanoTime();
            return;
        }
        long now = System.nanoTime();
        if (output != null) {
            time = output.nextTime();
        } else if (playing) {
            time += (long) ((now - lastWall) * speed);
            long end = markOut >= 0 ? markOut : rec.end();
            if (time >= end) {
                time = end;
                playing = false;
            }
        }
        lastWall = now;
        advanceTo(time);
        channel.releaseOutbound();
        ensureScreen();
    }

    /**
     * Screens that recorded packets open (the loading screen after a dimension change or respawn, the death screen, chests)
     * would cover the replay and stop it: the viewer takes their place again.
     */
    private void ensureScreen() {
        if (screen == null || current != this) {
            return;
        }
        Screen now = mc.screen;
        if (now != screen) {
            if (now instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>
                    || now instanceof net.minecraft.client.gui.screens.DeathScreen) {
                overlay = now; // drawn under the viewer (and into renders), as the player saw it
            }
            mc.setScreen(screen);
        }
        if (overlay instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> c
                && (mc.player == null || mc.player.containerMenu != c.getMenu())) {
            overlay = null; // closed (by the server, or the player: the close goes to the server and comes back as a packet)
        } else if (overlay instanceof net.minecraft.client.gui.screens.DeathScreen && mc.player != null && mc.player.isAlive()) {
            overlay = null;
        }
    }

    /** A chest, furnace... or the death screen the recorded packets opened, or null. */
    Screen overlay() {
        return overlay;
    }

    /** Applies the events due at this recording time, in their recorded order. */
    private void advanceTo(long t) {
        double gt = rec.gameTimeAt(t);
        int dueTicks = (int) Math.floor(gt + 1e-6);
        while (evIndex < rec.events.size()) {
            while (rec.evEnd[group] <= evIndex) {
                group++;
            }
            if (group > 0 && t <= rec.t[group - 1]) {
                break; // these happened after the frame before this one was drawn
            }
            Recording.Ev e = rec.events.get(evIndex);
            if (e.type == Recorder.TICK) {
                if (e.tick > dueTicks) {
                    break;
                }
                runTick(e);
            } else if (e.type == Recorder.CLIENT_FX) {
                clientEffect(e.data);
            } else if (e.type == Recorder.LUKA) {
                LukaBridge.applyUsers(e.data);
            } else if (e.type == Recorder.INPUT) {
                LukaBridge.applyInput(e.data);
            } else {
                apply(e.type, e.data, 0);
            }
            evIndex++;
        }
    }

    private void clientEffect(byte[] data) {
        if (mc.level == null) {
            return;
        }
        try {
            DataInputStream d = new DataInputStream(new ByteArrayInputStream(data));
            int kind = d.readByte();
            int a = d.readInt();
            net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.of(d.readLong());
            int b = d.readInt();
            int dir = d.readByte();
            boolean flag = d.readBoolean();
            switch (kind) {
                case 1 -> mc.level.levelEvent(null, a, pos, b);
                case 2 -> {
                    if (dir >= 0) mc.level.addBreakingBlockEffect(pos, net.minecraft.core.Direction.values()[dir]); // 1.21.11 has no flag
                }
                case 3 -> mc.level.destroyBlockProgress(a, pos, b);
                case 4 -> mc.level.addDestroyBlockEffect(pos, net.minecraft.world.level.block.Block.stateById(b));
                case 5 -> {
                    overlay = null;
                    if (mc.player != null) mc.player.clientSideCloseContainer();
                }
                case 6 -> {
                    if (mc.player != null) {
                        overlay = new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player);
                        overlay.init(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                    }
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            if (failedPackets++ < 20) {
                SubFrameMod.LOG.warn("SubFrame: a recorded block effect failed: " + t);
            }
        }
    }

    private void runTick(Recording.Ev e) {
        boolean pause = false;
        try {
            DataInputStream d = new DataInputStream(new ByteArrayInputStream(e.data));
            pause = d.readBoolean();
            state.readDelta(d);
        } catch (IOException ignored) {
        }
        MinecraftAccessor acc = (MinecraftAccessor) mc;
        acc.subframe$setPause(pause);
        try (var gizmos = mc.collectPerTickGizmos()) {
            mc.tick();
        }
        acc.subframe$setPause(false);
        LocalPlayer p = mc.player;
        if (p != null) {
            state.apply(p);
        }
        ticksRun = e.tick;
    }

    /** The partial tick to draw with, or -1 when no replay is shown. */
    static float partialTick() {
        Replay r = current;
        if (r == null || !r.joined) {
            return -1;
        }
        double f = r.rec.gameTimeAt(r.time) - r.ticksRun;
        return (float) Math.max(0, Math.min(1, f));
    }

    /** Minecraft.renderFrame HEAD: the recorded camera for this moment. */
    static void onFrameStart() {
        Replay r = current;
        if (r == null || !r.joined || r.mc.player == null) {
            return;
        }
        LocalPlayer p = r.mc.player;
        float yaw = r.rec.yawAt(r.time), pitch = r.rec.pitchAt(r.time);
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        int k = r.rec.frameAt(r.time);
        CameraType[] types = CameraType.values();
        // third person draws the own player and leaves the hand out; the camera itself is put in place by CameraMixin
        int ci = r.freecam ? CameraType.THIRD_PERSON_BACK.ordinal() : r.rec.cam[k];
        if (ci >= 0 && ci < types.length && r.mc.options.getCameraType() != types[ci]) {
            r.mc.options.setCameraType(types[ci]);
        }
        r.updateCamera();
        if (r.mc.options.hideGui != r.rec.hideGui[k]) {
            r.mc.options.hideGui = !r.mc.options.hideGui;
        }
    }

    /** Minecraft.renderFrame, after the frame is drawn and before it is shown: frame capture for a render. */
    static void onFrameDrawn() {
        Replay r = current;
        if (r != null && r.output != null) {
            r.output.afterDraw();
        }
    }

    // ---- kill markers ------------------------------------------------------------------------------------------------

    /** Recording times of deaths in the take (own deaths, and death messages in chat), for the timeline and [ ]. */
    final java.util.List<Long> markers = new java.util.ArrayList<>();
    private boolean markersFound;

    /** Looks through the take's play packets once (the first join): death screens and "death." chat messages. */
    private void findMarkers() {
        if (markersFound || !(conn.getPacketListener() instanceof ClientPacketListener cpl)) {
            return;
        }
        markersFound = true;
        try {
            ProtocolInfo<?> info = Recorder.playInfo(cpl.registryAccess());
            net.minecraft.network.chat.Component empty = net.minecraft.network.chat.Component.empty();
            int killId = packetId(Recorder.encode(info, new net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket(0, empty)));
            int chatId = packetId(Recorder.encode(info, new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(empty, false)));
            int k = 0;
            for (int i = 0; i < rec.events.size(); i++) {
                while (rec.evEnd[k] <= i) {
                    k++;
                }
                Recording.Ev e = rec.events.get(i);
                if (e.type != Recorder.PLAY || e.data.length == 0) {
                    continue;
                }
                int id = packetId(e.data);
                boolean death = id == killId;
                if (!death && id == chatId) {
                    Object p = ((net.minecraft.network.codec.StreamCodec) info.codec()).decode(Unpooled.wrappedBuffer(e.data));
                    if (p instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket chat && !chat.overlay()
                            && chat.content().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc) {
                        death = tc.getKey().startsWith("death.");
                    }
                }
                long t = rec.t[k];
                if (death && (markers.isEmpty() || t - markers.get(markers.size() - 1) > 500_000_000L)) {
                    markers.add(t);
                }
            }
            if (!markers.isEmpty()) {
                SubFrameMod.LOG.info("SubFrame: " + markers.size() + " deaths marked on the timeline");
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("SubFrame could not look for deaths in the recording: " + t);
        }
    }

    private static int packetId(byte[] data) {
        int v = 0;
        for (int i = 0; i < 5 && i < data.length; i++) {
            v |= (data[i] & 0x7F) << (7 * i);
            if ((data[i] & 0x80) == 0) {
                return v;
            }
        }
        return -1;
    }

    /** [ and ]: to the previous or next death, two seconds before it. */
    void jumpMarker(boolean next) {
        long lead = 2_000_000_000L;
        Long target = null;
        for (long m : markers) {
            long at = Math.max(rec.start(), m - lead);
            if (next && at > time + 100_000_000L) {
                target = at;
                break;
            }
            if (!next && at < time - 100_000_000L) {
                target = at;
            }
        }
        if (target != null) {
            seek(target);
        }
    }

    // ---- free camera -------------------------------------------------------------------------------------------------

    boolean freecam;
    private double camX, camY, camZ;
    float camYaw, camPitch;
    private long camLast;

    /** F in the viewer: a camera that flies on its own (WASD, Space up, Shift down, Ctrl faster, drag to look). */
    void toggleFreecam() {
        if (!joined || mc.player == null) {
            return;
        }
        freecam = !freecam;
        if (freecam) {
            LocalPlayer p = mc.player;
            camX = p.getX();
            camY = p.getEyeY();
            camZ = p.getZ();
            camYaw = p.getYRot();
            camPitch = p.getXRot();
            camLast = System.nanoTime();
        }
    }

    void look(double dx, double dy) {
        camYaw += (float) dx * 0.3f;
        camPitch = Math.max(-90, Math.min(90, camPitch + (float) dy * 0.3f));
    }

    /** For tests: moves the free camera by this much (blocks, degrees). */
    void moveCamera(double dx, double dy, double dz, float dyaw, float dpitch) {
        camX += dx;
        camY += dy;
        camZ += dz;
        camYaw += dyaw;
        camPitch = Math.max(-90, Math.min(90, camPitch + dpitch));
    }

    private void updateCamera() {
        if (!freecam) {
            return;
        }
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - camLast) / 1e9);
        camLast = now;
        if (screen != null && mc.screen == screen && screen.takesCameraKeys()) {
            double speed = (down(com.mojang.blaze3d.platform.InputConstants.KEY_LCONTROL) ? 24 : 6) * dt;
            double yawRad = Math.toRadians(camYaw);
            double fx = -Math.sin(yawRad), fz = Math.cos(yawRad);
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_W)) { camX += fx * speed; camZ += fz * speed; }
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_S)) { camX -= fx * speed; camZ -= fz * speed; }
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_A)) { camX += fz * speed; camZ -= fx * speed; }
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_D)) { camX -= fz * speed; camZ += fx * speed; }
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_SPACE)) camY += speed;
            if (down(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT)) camY -= speed;
        }
    }

    /** x, y, z, yaw, pitch of the free camera, or null when the camera is the player's. */
    double[] freeCamera() {
        return freecam && joined ? new double[]{camX, camY, camZ, camYaw, camPitch} : null;
    }

    private static boolean down(int key) {
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), key);
    }

    // ---- control -----------------------------------------------------------------------------------------------------

    boolean joined() {
        return joined;
    }

    double seconds() {
        return (time - rec.start()) / 1e9;
    }

    void togglePause() {
        if (!playing && time >= (markOut >= 0 ? markOut : rec.end())) {
            seek(markIn >= 0 ? markIn : rec.start());
        }
        playing = !playing;
        lastWall = System.nanoTime();
    }

    /** Jumps to a recording time: forward by playing the events through, backward by joining the world again. */
    void seek(long t) {
        t = Math.max(rec.start(), Math.min(rec.end(), t));
        if (t >= time) {
            time = t;
            advanceTo(t);
            ensureScreen();
        } else {
            rejoin(t);
        }
        lastWall = System.nanoTime();
    }

    private void rejoin(long target) {
        Screen screen = mc.screen;
        closeWorld(screen);
        seekTarget = target;
        join();
    }

    private void closeWorld(Screen next) {
        overlay = null;
        try {
            mc.disconnect(next, false);
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("SubFrame: leaving the replay world: " + t);
        }
        if (channel != null) {
            channel.close();
            channel.releaseInbound();
            channel.releaseOutbound();
        }
        ((MinecraftAccessor) mc).subframe$setPendingConnection(null);
        joined = false;
    }

    void startRender(File out) {
        long a = markIn >= 0 ? markIn : rec.start();
        long b = markOut >= 0 ? markOut : rec.end();
        if (b <= a) {
            b = rec.end();
            a = rec.start();
        }
        try {
            output = new Output(this, a, b, out);
        } catch (Throwable t) {
            lastError = "Render could not start: " + t.getMessage();
            SubFrameMod.LOG.warn("SubFrame render could not start", t);
            output = null;
            return;
        }
        playing = false;
        if (a < time) {
            rejoin(a);
        } else {
            seek(a);
        }
    }

    void renderFinished(String message) {
        output = null;
        lastError = message;
        mc.getWindow().setTitle("Minecraft " + net.minecraft.SharedConstants.getCurrentVersion().name());
    }

    void stop() {
        if (output != null) {
            output.cancel("Render cancelled");
            output = null;
        }
        closeWorld(parent);
        mc.options.setCameraType(camBefore);
        if (mc.options.hideGui != hideGuiBefore) {
            mc.options.hideGui = !mc.options.hideGui;
        }
        current = null;
        LukaBridge.end();
        if (parent != null && mc.screen != parent) {
            mc.setScreen(parent);
        }
    }
}
