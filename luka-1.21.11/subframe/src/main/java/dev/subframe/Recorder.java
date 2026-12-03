package dev.subframe;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.zip.GZIPOutputStream;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket;
import net.minecraft.network.protocol.login.LoginProtocols;

/**
 * Recording. From the moment a world is joined, every packet the client handles goes to a spool file (so a take started
 * later still has the whole world): the login result and configuration packets as they arrive, play packets at the moment
 * the game thread handles them, in that order. During a take (F6 to F7) the spool also gets, in the same order, the own
 * player's state after each client tick and the time, partial tick and camera of each frame. Stopping writes
 * {@code subframe/rec-<time>.sfr} = gzip(header + the spool up to the end of the take). All file work is on a writer thread.
 */
final class Recorder {
    static final int MAGIC = 0x53463236; // "SF26"
    static final int VERSION = 1;
    static final byte LOGIN = 1, CONFIG = 2, PLAY = 3, TAKE_START = 4, TAKE_END = 5, TICK = 6, FRAME = 7, CLIENT_FX = 8;
    /** luka's extras (LukaBridge): LUKA {UTF json of the luka users shown}, INPUT {short n; int[n]} keys and clicks. Older readers skip them. */
    static final byte LUKA = 9, INPUT = 10;
    /** Depth of the client's own block breaking calls (MultiPlayerGameMode), reset every tick. */
    static int gameModeDepth;

    private static volatile Session session;
    private static volatile boolean startRequested, stopRequested;
    private static boolean pauseAtTickStart;
    private static long takeStartNanos;

    private Recorder() {
    }

    static boolean taking() {
        Session s = session;
        return s != null && s.taking;
    }

    static boolean recordingAvailable() {
        return session != null;
    }

    static long takeMillis() {
        return taking() ? (System.nanoTime() - takeStartNanos) / 1_000_000L : 0;
    }

    static void requestStart() {
        if (session == null) {
            SubFrameMod.chat("Nothing to record yet: join a world first (SubFrame listens from the moment you join).");
            return;
        }
        startRequested = true;
    }

    static void requestStop() {
        stopRequested = true;
    }

    static void cleanOldSpools() {
        File[] old = SubFrameMod.dir().listFiles((d, n) -> n.startsWith(".spool-") && n.endsWith(".tmp"));
        if (old != null) {
            for (File f : old) {
                f.delete();
            }
        }
    }

    // ---- hooks -------------------------------------------------------------------------------------------------------

    /** Connection.channelRead0 HEAD (network thread): the login result and configuration packets. */
    static void onReceive(Connection c, Packet<?> p) {
        if (Replay.isReplayConnection(c) || c.getReceiving() != PacketFlow.CLIENTBOUND) {
            return;
        }
        PacketListener l = c.getPacketListener();
        if (l == null) {
            return;
        }
        try {
            ConnectionProtocol proto = l.protocol();
            if (proto == ConnectionProtocol.LOGIN && p instanceof ClientboundLoginFinishedPacket) {
                Session old = session;
                if (old != null) {
                    old.end();
                }
                Session s = new Session(c);
                session = s;
                s.put(LOGIN, encode(LoginProtocols.CLIENTBOUND, p));
                SubFrameMod.LOG.info("SubFrame is listening (not recording): press F6 in game to record");
            } else if (proto == ConnectionProtocol.CONFIGURATION) {
                Session s = session;
                if (s != null && s.conn == c) {
                    s.put(CONFIG, encode(ConfigurationProtocols.CLIENTBOUND, p));
                }
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("SubFrame could not record " + p.getClass().getSimpleName() + ": " + t);
        }
    }

    /** PacketProcessor$ListenerAndPacket.handle HEAD (game thread): play packets, at the moment they take effect. */
    static void onHandle(PacketListener l, Packet<?> p) {
        Session s = session;
        if (s == null || !(l instanceof ClientPacketListener cpl) || cpl.getConnection() != s.conn) {
            return;
        }
        if (p instanceof ClientboundBundlePacket bundle) {
            for (Packet<?> sub : bundle.subPackets()) {
                s.play(cpl, sub);
            }
        } else {
            s.play(cpl, p);
        }
    }

    /** Minecraft.runTick HEAD (game thread): starts and stops takes, ends the session when the world is left. */
    static void onRunTick() {
        Session s = session;
        if (s == null) {
            startRequested = stopRequested = false;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean gone = !s.conn.isConnected() && !s.conn.isConnecting();
        if (s.taking && (stopRequested || gone || mc.player == null)) {
            s.taking = false;
            s.put(TAKE_END, new byte[0]);
            s.queue.add(new Save(s.playerName, s.playerId));
            SubFrameMod.chat("Recording stopped, saving...");
        }
        stopRequested = false;
        if (gone) {
            s.end();
            session = null;
            startRequested = false;
            return;
        }
        if (startRequested && !s.taking && mc.player != null) {
            startRequested = false;
            LocalPlayer p = mc.player;
            s.playerName = p.getGameProfile().name();
            s.playerId = p.getUUID().toString();
            s.lastState = PlayerSnapshot.capture(p);
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                out.writeLong(System.nanoTime());
                List<String> names = PlayerSnapshot.schema();
                out.writeInt(names.size());
                for (String n : names) {
                    out.writeUTF(n);
                }
                PlayerSnapshot.writeDelta(out, null, s.lastState);
                out.writeInt(mc.options.fov().get());
                out.writeByte(mc.options.getCameraType().ordinal());
                s.put(TAKE_START, bytes.toByteArray());
                s.taking = true;
                takeStartNanos = System.nanoTime();
                SubFrameMod.chat("Recording (F7 to stop)");
            } catch (IOException e) {
                SubFrameMod.LOG.warn("SubFrame could not start the take", e);
            }
        }
    }

    /**
     * An effect of the client's own block breaking (the server sends these to everyone but the breaker): 1 level event
     * (type, pos, data), 2 breaking particles (pos, side, flag), 3 crack overlay (id, pos, progress), 4 destroy particles (pos, state).
     */
    static void onClientEffect(int kind, int a, net.minecraft.core.BlockPos pos, int b, net.minecraft.core.Direction dir, boolean flag) {
        Session s = session;
        if (s == null || !s.taking || (kind < 5 && gameModeDepth <= 0)) {
            return; // 1-4 only from the own block breaking; 5 (closed a window) and 6 (opened the inventory) always
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(24);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(kind);
            out.writeInt(a);
            out.writeLong(pos.asLong());
            out.writeInt(b);
            out.writeByte(dir == null ? -1 : dir.ordinal());
            out.writeBoolean(flag);
            s.put(CLIENT_FX, bytes.toByteArray());
        } catch (IOException ignored) {
        }
    }

    /** Minecraft.tick HEAD. */
    static void onTickStart() {
        gameModeDepth = 0;
        pauseAtTickStart = Minecraft.getInstance().isPaused();
    }

    /** Minecraft.tick RETURN: the own player's state after the tick. */
    static void onTickEnd() {
        Session s = session;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || !s.taking || mc.player == null) {
            return;
        }
        long[] now = PlayerSnapshot.capture(mc.player);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeBoolean(pauseAtTickStart);
            PlayerSnapshot.writeDelta(out, s.lastState, now);
            s.put(TICK, bytes.toByteArray());
        } catch (IOException ignored) {
        }
        s.lastState = now;
    }

    /** Minecraft.renderFrame HEAD: time, partial tick and camera of the frame about to be drawn. */
    static void onFrame() {
        Session s = session;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || !s.taking || mc.player == null) {
            return;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(32);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeLong(System.nanoTime());
            out.writeFloat(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
            out.writeFloat(mc.player.getYRot());
            out.writeFloat(mc.player.getXRot());
            out.writeByte(mc.options.getCameraType().ordinal());
            out.writeBoolean(mc.options.hideGui);
            s.put(FRAME, bytes.toByteArray());
            String users = LukaBridge.captureUsers();
            if (users != null) {
                ByteArrayOutputStream u = new ByteArrayOutputStream(users.length() + 4);
                new DataOutputStream(u).writeUTF(users);
                s.put(LUKA, u.toByteArray());
            }
            int[] input = LukaBridge.captureInput();
            if (input != null) {
                ByteArrayOutputStream in = new ByteArrayOutputStream(4 + input.length * 4);
                DataOutputStream d = new DataOutputStream(in);
                d.writeShort(input.length);
                for (int v : input) {
                    d.writeInt(v);
                }
                s.put(INPUT, in.toByteArray());
            }
        } catch (IOException ignored) {
        }
    }

    // ---- encoding ----------------------------------------------------------------------------------------------------

    @SuppressWarnings({"unchecked", "rawtypes"})
    static byte[] encode(ProtocolInfo<?> info, Packet<?> p) {
        ByteBuf buf = Unpooled.buffer(256);
        try {
            ((net.minecraft.network.codec.StreamCodec) info.codec()).encode(buf, p);
            byte[] b = new byte[buf.readableBytes()];
            buf.readBytes(b);
            return b;
        } finally {
            buf.release();
        }
    }

    private static final Map<RegistryAccess, ProtocolInfo<?>> playInfos = new IdentityHashMap<>();

    static synchronized ProtocolInfo<?> playInfo(RegistryAccess access) {
        return playInfos.computeIfAbsent(access, a -> GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(a)));
    }

    // ---- the spool ---------------------------------------------------------------------------------------------------

    private record Deferred(ProtocolInfo<?> info, Packet<?> packet) {
    }

    private record Save(String name, String id) {
    }

    private static final Object END = new Object();

    private static final class Session {
        final Connection conn;
        final File spool;
        final LinkedBlockingQueue<Object> queue = new LinkedBlockingQueue<>();
        volatile boolean taking;
        long[] lastState;
        String playerName = "", playerId = "";
        private long written;
        private DataOutputStream out;

        Session(Connection conn) {
            this.conn = conn;
            this.spool = new File(SubFrameMod.dir(), ".spool-" + System.currentTimeMillis() + ".tmp");
            Thread t = new Thread(this::run, "SubFrame-recorder");
            t.setDaemon(true);
            t.start();
        }

        void put(byte type, byte[] body) {
            byte[] rec = new byte[body.length + 1];
            rec[0] = type;
            System.arraycopy(body, 0, rec, 1, body.length);
            queue.add(rec);
        }

        void play(ClientPacketListener cpl, Packet<?> p) {
            try {
                ProtocolInfo<?> info = playInfo(cpl.registryAccess());
                if (p instanceof ClientboundLevelChunkWithLightPacket || p instanceof ClientboundLightUpdatePacket
                        || p instanceof ClientboundChunksBiomesPacket) {
                    queue.add(new Deferred(info, p)); // big and never changed afterwards: encoded on the writer thread
                } else {
                    put(PLAY, encode(info, p));
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.debug("SubFrame could not record " + p.getClass().getSimpleName() + ": " + t);
            }
        }

        void end() {
            queue.add(END);
        }

        private void run() {
            try {
                SubFrameMod.dir().mkdirs();
                out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(spool), 1 << 16));
                while (true) {
                    Object o = queue.take();
                    if (o == END) {
                        break;
                    }
                    if (o instanceof byte[] rec) {
                        write(rec);
                    } else if (o instanceof Deferred d) {
                        try {
                            byte[] body = encode(d.info, d.packet);
                            byte[] rec = new byte[body.length + 1];
                            rec[0] = PLAY;
                            System.arraycopy(body, 0, rec, 1, body.length);
                            write(rec);
                        } catch (Throwable t) {
                            SubFrameMod.LOG.debug("SubFrame could not record a chunk: " + t);
                        }
                    } else if (o instanceof Save s) {
                        out.flush();
                        save(s);
                    }
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.error("SubFrame recorder stopped", t);
            } finally {
                try {
                    if (out != null) out.close();
                } catch (IOException ignored) {
                }
                spool.delete();
            }
        }

        private void write(byte[] rec) throws IOException {
            out.writeInt(rec.length);
            out.write(rec);
            written += 4 + rec.length;
        }

        private void save(Save s) {
            File file = new File(SubFrameMod.dir(), "rec-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".sfr");
            try (OutputStream o = new GZIPOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 16), 1 << 16);
                 InputStream in = new FileInputStream(spool)) {
                DataOutputStream h = new DataOutputStream(o);
                h.writeInt(MAGIC);
                h.writeInt(VERSION);
                h.writeUTF(SharedConstants.getCurrentVersion().name());
                h.writeUTF(s.name == null ? "" : s.name);
                h.writeUTF(s.id == null ? "" : s.id);
                h.flush();
                byte[] buf = new byte[1 << 16];
                long left = written;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) break;
                    o.write(buf, 0, n);
                    left -= n;
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.error("SubFrame could not save " + file, t);
                Minecraft.getInstance().execute(() -> SubFrameMod.chat("Saving failed: " + t));
                return;
            }
            SubFrameMod.LOG.info("SubFrame saved " + file.getName() + " (" + (file.length() / 1024) + " KB)");
            Minecraft.getInstance().execute(() -> SubFrameMod.chat("Saved " + file.getName() + " (Replays on the title screen, or F8 there)"));
        }
    }
}
