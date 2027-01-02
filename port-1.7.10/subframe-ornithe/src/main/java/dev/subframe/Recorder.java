package dev.subframe;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.PacketBuffer;
import dev.subframe.mixin.NetworkManagerAccessor;
import dev.subframe.mixin.DataWatcherAccessor;
import dev.subframe.mixin.S26PacketMapChunkBulkAccessor;
import net.minecraft.network.play.server.S21PacketChunkData;
import net.minecraft.network.play.server.S26PacketMapChunkBulk;
import net.minecraft.util.ChatComponentText;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * One connection. While connected it quietly spools every clientbound play packet to a temporary file (deleted
 * when you leave unless you recorded). Pressing the start key begins a take: the local player's client-only
 * state per tick, the camera per frame, particles and so on. Pressing stop (or leaving) writes the recording:
 * the spooled packets (so the world is complete when the take starts) plus the take.
 */
final class Recorder {
    static final int MAGIC = 0x53463137; // "SF17": packet formats, ids and particle fields are the 1.7.10 ones
    /** Written by the 1.8.9 build; those packets cannot be decoded here. */
    static final int MAGIC_1_8_9 = 0x53465231; // "SFR1"
    static final int VERSION = 16;
    static final int REC_PACKET = 1, REC_TICK = 2, REC_FRAME = 3, REC_JOIN = 4, REC_TICKSTART = 5, REC_PARTICLE = 6, REC_EMITTER = 7;
    /** luka HUD input (keys, clicks, mouse, block breaking), see InputBridge; older readers skip it. */
    static final int REC_INPUT = 8;
    /** luka users shown while recording (JSON, see LukaBridge): {long t; UTF json}. */
    static final int REC_LUKA = 9;
    /** A small picture of the view for the timeline: its time, then a JPEG (TimelineShots). Older versions skip it. */
    static final int REC_PICTURE = 10;
    /**
     * The aim between two frames from every mouse report (AimPoints): byte version 1, short count, then per point
     * long time, float yaw, float pitch. Older versions skip it.
     */
    static final int REC_AIM = 11;

    static volatile Recorder active;

    private final long t0 = System.nanoTime();
    private final long seed = new java.util.Random().nextLong();
    private final File dir;
    private final File spoolFile;
    /** The game's own connection this recorder listens to (other connections, such as server list pings, come and go). */
    private NetworkManager manager;
    private final RecordWriter spool;
    private volatile boolean capturing;
    private RecordWriter take;
    private File takeFile;
    private TakeRescue rescue;
    /** A take could not be saved: its parts stay for the next start of the game. */
    private volatile boolean keepSpool;
    private File finalFile;
    private Thread assembler;
    /** Instant replay's rolling take while it is switched on (luka's Instant Replay card), else null. */
    private volatile InstantRing ring;
    /** Desktop sound and microphone while connected (settings), or null. */
    private volatile AudioCapture audio;
    private long lastRingFrameNs;
    private final java.util.List<Thread> clipSavers = new java.util.ArrayList<Thread>();

    private volatile int tick;
    private boolean sawWorld;
    private boolean autoStarted;
    private int particleTick = -1, particleSeq;
    private int frameCount;
    private long renderStart;
    /** When this frame's game state and aim were settled: its first tick's start, else its render start; 0 between frames. */
    private long settled;

    // statistics for the recording log
    private volatile int packetsSaved, packetsFailed;
    private int particlesSaved, takeFrames, gapsOver33, gapsOver100;
    private long takeStartNs, lastFrameNs, maxGapNs, takeEndTick, takeStartTick;
    private final StringBuilder takeNotes = new StringBuilder();

    // header values of the take that is being recorded
    private String playerName = "";
    private String playerId = "";
    /** This take's picture for the replay list is taken. */
    private boolean coverTaken;
    private float fov;
    private int renderDistance;
    private boolean viewBobbing;

    private interface Body {
        void write(DataOutputStream d) throws IOException;
    }

    private Recorder(File dir, File spoolFile) throws IOException {
        this.dir = dir;
        this.spoolFile = spoolFile;
        this.spool = new RecordWriter(spoolFile);
        SideFiles.hide(spoolFile);
    }

    /** A connection started: begin spooling packets. Nothing is saved until the player starts a take. */
    static void start(NetworkManager nm) {
        if (active != null || Replay.active != null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        File dir = new File(mc.mcDataDir, "subframe");
        dir.mkdirs();
        InstantRing.cleanOld(dir);
        AudioCapture.cleanOld(dir);
        try {
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
            Recorder r = new Recorder(dir, new File(dir, ".spool-" + ts + ".tmp"));
            ((NetworkManagerAccessor) nm).subframe$getChannel().pipeline()
                    .addBefore("packet_handler", "subframe_tap", new PacketTap());
            Determinism.seed = r.seed;
            Determinism.active = true;
            r.manager = nm;
            r.audio = AudioCapture.start(dir, r.t0);
            active = r;
            EnvoyBridge.whenForgotten(new Runnable() {
                @Override
                public void run() {
                    Recorder now = active;
                    if (now != null) {
                        now.mark(EnvoyBridge.FORGET, new byte[0]);
                    }
                }
            });
            SubFrameMod.LOG.info("SubFrame is listening (not recording). Press the start key to record.");
        } catch (Exception e) {
            SubFrameMod.LOG.error("Could not start the packet spool", e);
        }
    }

    /**
     * A connection closed. Only the game's own connection ends the recorder: a server list ping still answering after
     * the join closes later and used to stop it, so instant replay said "join a world first" on servers.
     */
    static void stopFor(NetworkManager closed) {
        Recorder r = active;
        if (r != null && r.manager != null && closed != r.manager) {
            return;
        }
        stop();
    }

    /** The connection ended: finish any take, then delete the spool. */
    static void stop() {
        Recorder r = active;
        active = null;
        if (r == null) {
            return;
        }
        if (r.capturing) {
            r.stopCapture();
        }
        java.util.List<Thread> waits = new java.util.ArrayList<Thread>();
        if (r.assembler != null) {
            waits.add(r.assembler);
        }
        synchronized (r.clipSavers) {
            waits.addAll(r.clipSavers);
        }
        for (Thread t : waits) {
            try {
                t.join(60000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        InstantRing ring = r.ring;
        r.ring = null;
        if (ring != null) {
            ring.close();
        }
        if (r.audio != null) {
            r.audio.stop();
            r.audio = null;
        }
        r.spool.close();
        if (!r.keepSpool && !r.spoolFile.delete()) {
            r.spoolFile.deleteOnExit();
        }
        if (Replay.active == null) {
            Determinism.active = false;
        }
    }

    /** The audio settings changed: restart the sound capture of this connection (unless a take is running). */
    static void audioSettingsChanged() {
        final Recorder r = active;
        if (r == null || r.capturing) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            public void run() {
                synchronized (r) {
                    AudioCapture old = r.audio;
                    r.audio = null;
                    if (old != null) {
                        old.stop();
                    }
                    if (active == r) {
                        r.audio = AudioCapture.start(r.dir, r.t0);
                    }
                }
            }
        }, "SubFrame audio restart");
        t.setDaemon(true);
        t.start();
    }

    static boolean isCapturing() {
        Recorder r = active;
        return r != null && r.capturing;
    }

    /** Start key. */
    static void startKey() {
        Recorder r = active;
        Minecraft mc = Minecraft.getMinecraft();
        if (r == null || mc.theWorld == null || mc.thePlayer == null) {
            chat("Join a world first, then press the start key.");
        } else if (r.capturing) {
            chat("Already recording. Press the stop key to finish.");
        } else {
            r.startCapture();
        }
    }

    /** Stop key. */
    static void stopKey() {
        Recorder r = active;
        if (r == null || !r.capturing) {
            chat("Not recording.");
        } else {
            r.stopCapture();
        }
    }

    static void chat(final String message) {
        final Minecraft mc = Minecraft.getMinecraft();
        Runnable show = new Runnable() {
            public void run() {
                if (mc.thePlayer != null) {
                    mc.thePlayer.addChatMessage(new ChatComponentText("[SubFrame] " + message));
                }
            }
        };
        if (mc.isCallingFromMinecraftThread()) {
            show.run();
        } else {
            mc.addScheduledTask(show);
        }
        SubFrameMod.LOG.info(message);
    }

    /** Begins a take. Must run on the client thread. */
    synchronized void startCapture() {
        if (capturing) {
            return;
        }
        if (spool.failure() != null) {
            chat("Cannot record: the disk refused the last write (" + spool.failure().getMessage() + "). Make room, then join again.");
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        try {
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
            finalFile = new File(dir, "rec-" + ts + ".sfr");
            takeFile = new File(dir, ".take-" + ts + ".tmp");
            take = new RecordWriter(takeFile);
            GameSettings gs = mc.gameSettings;
            playerName = mc.getSession().getProfile().getName();
            playerId = mc.getSession().getProfile().getId() == null ? "" : mc.getSession().getProfile().getId().toString();
            fov = gs.fovSetting;
            renderDistance = gs.renderDistanceChunks;
            viewBobbing = gs.viewBobbing;
            frameCount = 0;
            lastAimSet = false;
            takeFrames = gapsOver33 = gapsOver100 = particlesSaved = 0;
            maxGapNs = lastFrameNs = 0;
            takeStartNs = System.nanoTime();
            TimelineShots.restart();
            takeStartTick = tick;
            takeNotes.setLength(0);
            rescue = new TakeRescue();
            rescue.playerName = playerName;
            rescue.playerId = playerId;
            rescue.fov = fov;
            rescue.renderDistance = renderDistance;
            rescue.viewBobbing = viewBobbing;
            rescue.seed = seed;
            rescue.startTick = (int) takeStartTick;
            rescue.out = finalFile;
            rescue.take = takeFile;
            rescue.spool = spoolFile;
            rescue.writeInfo();
            capturing = true;
            coverTaken = false;
            // the replay's first frame needs the player where it is right now
            final EntityPlayerSP p = mc.thePlayer;
            if (p != null) {
                final int n = tick;
                final PlayerState s = PlayerState.capture(p);
                emit(REC_TICK, new Body() {
                    public void write(DataOutputStream d) throws IOException {
                        d.writeInt(n);
                        s.write(d);
                    }
                });
            }
            chat("Recording started.");
        } catch (Exception e) {
            capturing = false;
            SubFrameMod.LOG.error("Could not start recording", e);
            chat("Could not start recording: " + e);
        }
    }

    /** Ends the take and writes the recording in the background. */
    synchronized void stopCapture() {
        if (!capturing) {
            return;
        }
        capturing = false;
        LiveCapture.close();
        if (!coverTaken && Minecraft.getMinecraft().theWorld != null) {
            ReplayCovers.take(finalFile); // a take shorter than three seconds
        }
        writeTakeLog();
        final RecordWriter t = take;
        final TakeRescue parts = rescue;
        final File outF = finalFile;
        final long audioFrom = takeStartNs - 1_000_000_000L, audioTo = System.nanoTime();
        final AudioCapture sound = audio;
        take = null;
        t.close();
        chat("Recording stopped. Saving " + outF.getName() + "...");
        assembler = new Thread(new Runnable() {
            public void run() {
                try {
                    spool.flushAndWait();
                    parts.assemble();
                    parts.done();
                    if (sound != null) {
                        sound.save(outF, audioFrom, audioTo);
                    }
                    String managerKey = SubFrameMod.keyName(SubFrameMod.managerKey);
                    chat("Saved " + outF.getName() + ". Watch it from the Replays button on the main menu" + (managerKey == null ? "." : " (or " + managerKey + " there)."));
                } catch (Exception e) {
                    SubFrameMod.LOG.error("Could not save the recording", e);
                    if (outF.exists()) {
                        chat("Saved " + outF.getName() + ", but not its sound: " + e.getMessage());
                    } else {
                        keepSpool = true;
                        chat("Could not save the recording: " + e.getMessage() + ". Its parts are kept, luka tries again at the next start.");
                    }
                }
            }
        }, "SubFrame-Assemble");
        assembler.start();
    }

    /** Writes subframe/logs/record-<name>.log: how smooth the live game was, and anything that failed to save. */
    private void writeTakeLog() {
        try {
            double secs = (System.nanoTime() - takeStartNs) / 1e9;
            FileLog log = new FileLog(new File(dir, "logs/record-" + finalFile.getName().replaceAll("\\.sfr$", "") + ".log"));
            log.line("SubFrame recording log for " + finalFile.getName());
            log.line(String.format("take: %.1f s, %d frames (%.0f per second), %d ticks (%d to %d)", secs, takeFrames,
                    takeFrames / Math.max(0.001, secs), tick - takeStartTick, takeStartTick, (long) tick));
            log.line(String.format("live frame gaps: longest %.1f ms, %d over 33 ms, %d over 100 ms (your game stalls would show here)",
                    maxGapNs / 1e6, gapsOver33, gapsOver100));
            log.line("packets saved so far this session: " + packetsSaved + ", failed to save: " + packetsFailed
                    + (packetsFailed > 0 ? "  <-- these are missing from the recording" : ""));
            log.line("particles recorded: " + particlesSaved);
            log.line("java " + System.getProperty("java.version") + ", mods: " + net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods().size());
            StringBuilder mods = new StringBuilder();
            for (net.fabricmc.loader.api.ModContainer m : net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods()) {
                mods.append(m.getMetadata().getId()).append(' ')
                        .append(m.getMetadata().getVersion().getFriendlyString()).append("; ");
            }
            log.line(mods.toString());
            if (takeNotes.length() > 0) {
                log.line(takeNotes.toString());
            }
            log.close();
            SubFrameMod.LOG.info(String.format("Take log: %.1f s, %d frames, longest live gap %.1f ms, %d packets failed",
                    secs, takeFrames, maxGapNs / 1e6, packetsFailed));
        } catch (Exception e) {
            SubFrameMod.LOG.error("Could not write the recording log", e);
        }
    }

    /** A packet could not be saved (called by the packet tap). */
    void packetFailed(String what, Throwable t) {
        packetsFailed++;
        if (takeNotes.length() < 4000) {
            takeNotes.append("packet failed: ").append(what).append(" - ").append(t).append("; ");
        }
    }

    /** The next record, or null at the end of what can be read (a file still being written, or cut off, ends anywhere). */
    private static byte[] next(DataInputStream in) {
        try {
            int len = in.readInt();
            if (len <= 0 || len > (64 << 20)) {
                return null;
            }
            byte[] rec = new byte[len];
            in.readFully(rec);
            return rec;
        } catch (IOException end) {
            return null;
        }
    }

    /**
     * Copies the spool for a take or clip that starts at tick {@code fromTick}, without the world data from before the
     * newest world change at or before that tick. The spool holds every packet since the connection started: a 30 s
     * Hypixel clip carried 80 minutes of lobbies and old games (238 MB raw, and the render replayed all of it first).
     * A join game packet starts a new world and scoreboard, and a respawn into another dimension a new world, so the
     * chunks, entities, blocks, chat and sounds from before are never seen again. Kept from before: the tab list,
     * plugin messages, difficulty, tab header and resource pack (they outlive a join), and between the newest join and
     * the newest world change also that join, the scoreboard, health, XP, inventory, held slot and abilities.
     * Measured: tema.sfr 238 -> 37 MB raw, a 30 s clip 161 -> 47 MB.
     */
    static void copySpool(File f, DataOutputStream out, int fromTick) throws IOException {
        PacketFold fold = new PacketFold(fromTick, PacketFold.TAIL, true);
        RecordStream in = new RecordStream(f);
        try {
            int len;
            for (int i = 0; (len = in.next()) >= 0;) {
                if (len >= 21 && in.buf[in.off] == REC_PACKET
                        && !fold.scan(i++, in.int32(9), in.int32(13), in.buf, in.off + 21, len - 21)) {
                    break;
                }
            }
        } finally {
            in.close();
        }
        in = new RecordStream(f);
        try {
            int len;
            for (int i = 0; (len = in.next()) >= 0;) {
                if (len >= 21 && in.buf[in.off] == REC_PACKET
                        && fold.drop(i++, in.int32(9), in.int32(13), in.buf, in.off + 21, len - 21)) {
                    continue;
                }
                out.writeInt(len);
                out.write(in.buf, in.off, len);
            }
        } finally {
            in.close();
        }
    }

    private static int intAt(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    /** Copies whole records; a file that is still open ends abruptly, which just ends the copy. */
    static void copyRecords(File f, DataOutputStream out) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(f), 1 << 16), 1 << 16));
        try {
            byte[] rec;
            while ((rec = next(in)) != null) {
                out.writeInt(rec.length);
                out.write(rec);
            }
        } finally {
            in.close();
        }
    }

    /** True while client-only records are wanted: a take is running or instant replay keeps its rolling take. */
    private boolean takeOn() {
        return capturing || ring != null;
    }

    /**
     * Packets and the join marker describe the world, so they always go to the spool; everything else only during a take
     * and/or into instant replay's rolling take.
     */
    private void emit(int type, Body body) {
        boolean world = type == REC_PACKET || type == REC_JOIN;
        InstantRing r = ring;
        if (!world && !capturing && r == null) {
            return;
        }
        try {
            Scratch s = SCRATCH.get();
            if (s.used || s.tooLarge()) {
                SCRATCH.set(s = new Scratch());
            }
            s.reset();
            byte[] rec;
            s.used = true;
            try {
                s.data.writeByte(type);
                body.write(s.data);
                rec = s.toByteArray();
            } finally {
                s.used = false;
            }
            if (world) {
                spool.add(rec);
            } else {
                boolean droppable = type == REC_FRAME || type == REC_PARTICLE || type == REC_AIM;
                RecordWriter t = take;
                if (t != null && capturing) {
                    if (droppable) {
                        t.addDroppable(rec);
                    } else {
                        t.add(rec);
                    }
                }
                if (r != null) {
                    r.add(rec, droppable);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The buffer a thread writes its records into, kept between them: thousands are made every second. */
    private static final class Scratch extends ByteArrayOutputStream {
        final DataOutputStream data = new DataOutputStream(this);
        boolean used;

        Scratch() {
            super(4096);
        }

        /** After a chunk packet: not worth keeping. */
        boolean tooLarge() {
            return buf.length > 256 * 1024;
        }
    }

    private static final ThreadLocal<Scratch> SCRATCH = new ThreadLocal<Scratch>() {
        @Override protected Scratch initialValue() {
            return new Scratch();
        }
    };

    private long now() {
        return System.nanoTime() - t0;
    }

    /** The recording's clock. */
    long clock() {
        return now();
    }

    /** True while the client's own records are kept (a take or instant replay). */
    boolean keeps() {
        return takeOn();
    }

    void picture(final long time, final byte[] jpeg) {
        emit(REC_PICTURE, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeLong(time);
                d.write(jpeg);
            }
        });
    }

    /**
     * Writes a decoded packet back to bytes. On a real server, spawn-player and spawn-mob packets arrive with their
     * entity metadata only as a list (the DataWatcher they write from is null), so writing them throws; rebuild the
     * DataWatcher from the list first. Singleplayer packets are built by the server and write fine.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    /**
     * Writing a packet out reads any data buffer it holds (a custom payload keeps its bytes in one), which would leave
     * the packet empty for the game that still has to process it. The read positions are noted and put back.
     */
    private static java.util.List<Object[]> bufferPositions(Packet p) {
        java.util.List<Object[]> out = new java.util.ArrayList<Object[]>();
        for (Class<?> c = p.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && ByteBuf.class.isAssignableFrom(f.getType())) {
                    try {
                        f.setAccessible(true);
                        Object b = f.get(p);
                        if (b instanceof ByteBuf) {
                            out.add(new Object[]{b, ((ByteBuf) b).readerIndex()});
                        }
                    } catch (Throwable ignored) {
                        // not readable: nothing to put back
                    }
                }
            }
        }
        return out;
    }

    static byte[] serialize(Packet p) throws IOException {
        java.util.List<Object[]> positions = bufferPositions(p);
        try {
            return serializeUnguarded(p);
        } finally {
            for (Object[] o : positions) {
                try {
                    ((ByteBuf) o[0]).readerIndex((Integer) o[1]);
                } catch (Throwable ignored) {
                    // buffer already released
                }
            }
        }
    }

    private static byte[] serializeUnguarded(Packet p) throws IOException {
        ByteBuf buf = Unpooled.buffer();
        try {
            try {
                p.writePacketData(new PacketBuffer(buf));
            } catch (NullPointerException missingData) {
                buf.clear();
                // on a real server the compressed chunk data is only read into a shared buffer: compress what the packet decoded
                if (p instanceof S21PacketChunkData) {
                    writeChunk((S21PacketChunkData) p, buf);
                    return read(buf);
                }
                if (p instanceof S26PacketMapChunkBulk) {
                    writeChunkBulk((S26PacketMapChunkBulk) p, buf);
                    return read(buf);
                }
                java.lang.reflect.Field watcherField = null, listField = null;
                for (java.lang.reflect.Field f : p.getClass().getDeclaredFields()) {
                    if (f.getType() == net.minecraft.entity.DataWatcher.class) {
                        watcherField = f;
                    } else if (f.getType() == java.util.List.class) {
                        listField = f;
                    }
                }
                if (watcherField == null || listField == null) {
                    throw missingData;
                }
                watcherField.setAccessible(true);
                listField.setAccessible(true);
                java.util.List<net.minecraft.entity.DataWatcher$WatchableObject> list =
                        (java.util.List<net.minecraft.entity.DataWatcher$WatchableObject>) listField.get(p);
                net.minecraft.entity.DataWatcher watcher = new net.minecraft.entity.DataWatcher(null);
                java.util.Map<Integer, net.minecraft.entity.DataWatcher$WatchableObject> map =
                        ((DataWatcherAccessor) watcher).subframe$getWatchedObjects();
                if (list != null) {
                    for (net.minecraft.entity.DataWatcher$WatchableObject o : list) {
                        map.put(o.getDataValueId(), o);
                    }
                }
                watcherField.set(p, watcher);
                p.writePacketData(new PacketBuffer(buf));
            }
            return read(buf);
        } catch (IllegalAccessException e) {
            throw new IOException(e);
        } finally {
            buf.release();
        }
    }

    private static byte[] read(ByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.readBytes(out);
        return out;
    }

    /** Chunk data rebuilt from a decoded packet. Fastest level: this runs on the netty thread. */
    private static byte[] deflate(byte[] data, int[] size) {
        java.util.zip.Deflater d = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_SPEED);
        try {
            d.setInput(data);
            d.finish();
            byte[] out = new byte[data.length + data.length / 1000 + 64];
            size[0] = d.deflate(out);
            return out;
        } finally {
            d.end();
        }
    }

    private static void writeChunk(S21PacketChunkData p, ByteBuf buf) {
        byte[] data = p.m_24958206();
        int[] size = new int[1];
        byte[] deflated = deflate(data, size);
        buf.writeInt(p.m_57439980());
        buf.writeInt(p.m_99922600());
        buf.writeBoolean(p.m_66605964());
        buf.writeShort((short) (p.m_60153920() & 65535));
        buf.writeShort((short) (p.m_58952797() & 65535));
        buf.writeInt(size[0]);
        buf.writeBytes(deflated, 0, size[0]);
    }

    /** The bulk packet's inflated chunks in order, deflated together, in the layout readPacketData expects. */
    private static void writeChunkBulk(S26PacketMapChunkBulk p, ByteBuf buf) {
        int count = p.m_32243293();
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < count; i++) {
            byte[] chunk = p.m_33751292(i);
            all.write(chunk, 0, chunk.length);
        }
        int[] size = new int[1];
        byte[] deflated = deflate(all.toByteArray(), size);
        buf.writeShort(count);
        buf.writeInt(size[0]);
        buf.writeBoolean(((S26PacketMapChunkBulkAccessor) p).subframe$hasSkyLight());
        buf.writeBytes(deflated, 0, size[0]);
        int[] primary = p.m_79746807();
        int[] add = p.m_25527430();
        for (int i = 0; i < count; i++) {
            buf.writeInt(p.m_08161416(i));
            buf.writeInt(p.m_12740538(i));
            buf.writeShort((short) (primary[i] & 65535));
            buf.writeShort((short) (add[i] & 65535));
        }
    }

    /** One of the player's own changes the server does not send them (own sounds), as its packet (2026-11-30). */
    void ownPacket(Packet p) {
        try {
            packet(p);
        } catch (Throwable t) {
            packetFailed("own " + p.getClass().getSimpleName(), t);
        }
    }

    /** Called on the netty thread, before the packet is processed, so the packet is still unmodified. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    void packet(Packet p) throws IOException {
        final Integer id = PacketIds.idOf(p.getClass());
        if (id == null) {
            return;
        }
        final byte[] data = serialize(p);
        packetsSaved++;
        final long t = now();
        final int tk = tick;
        emit(REC_PACKET, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeLong(t);
                d.writeInt(tk);
                d.writeInt(id);
                d.writeInt(data.length);
                d.write(data);
            }
        });
    }

    /** Start of a rendered frame, after this loop iteration's packets and ticks have run. */
    void onRenderStart() {
        renderStart = now();
        if (settled == 0) {
            settled = renderStart;
        }
        MouseReports.frameBegins();
    }

    int currentTick() {
        return tick;
    }

    /** A particle emitter (crit sparks etc.) was created, by a packet or by the player's own hit. */
    void emitter(final int tk, final int entityId, final int typeId) {
        emit(REC_EMITTER, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeInt(tk);
                d.writeInt(entityId);
                d.writeInt(typeId);
            }
        });
    }

    /** Called for every particle the client creates: seeds its own Random and records its random-derived fields. */
    void particle(net.minecraft.client.particle.EntityFX fx) throws IOException {
        final int tk = tick;
        if (tk != particleTick) {
            particleTick = tk;
            particleSeq = 0;
        }
        final long pseed = Determinism.mix(Determinism.mix(seed, tk), particleSeq++);
        ParticleState.reseed(fx, pseed);
        if (!takeOn()) {
            return;
        }
        particlesSaved++;
        final int kx = ParticleState.quantise(fx.posX), ky = ParticleState.quantise(fx.posY), kz = ParticleState.quantise(fx.posZ);
        final String cls = fx.getClass().getName();
        emit(REC_PARTICLE, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeInt(tk);
                d.writeUTF(cls);
                d.writeInt(kx);
                d.writeInt(ky);
                d.writeInt(kz);
                d.writeLong(pseed);
                ParticleState.write(d, fx);
            }
        });
    }

    /**
     * Start of a client tick. The live loop processes queued packets right before running ticks, so a packet that
     * arrived before this instant was applied before this tick and one that arrived after it was applied after.
     */
    void onTickStart() {
        AudioCapture a = audio;
        if (a != null) {
            // keep what a take in progress or an instant replay clip can still need
            long now = System.nanoTime();
            long keep = now - (ring != null ? SubFrameMod.instantSeconds + 30L : 30L) * 1_000_000_000L;
            if (capturing) keep = Math.min(keep, takeStartNs - 2_000_000_000L);
            a.prune(keep);
        }
        if (!takeOn()) {
            return;
        }
        final int n = tick + 1;
        final long t = now();
        if (settled == 0) {
            settled = t;
        }
        emit(REC_TICKSTART, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeInt(n);
                d.writeLong(t);
            }
        });
    }

    /** Window id of the container (chest, furnace, ...) open in the live game; 0 = none. */
    private int liveWindow;
    /** The player's own inventory screen is open in the live game. */
    private boolean liveInventory;
    /** The SCREENS_TRACKED marker is in the packets. */
    private boolean screensMarked;

    /**
     * Closing a chest and opening or closing your own inventory happen in the client only: the server sends no packet
     * for them, so a replay could not tell. They are written into the recorded packets: a close-window packet for the
     * container, and an empty custom-payload packet on a SubFrame channel (Replay.INVENTORY_OPEN / _CLOSED) for the
     * inventory, which the game ignores, so older versions play these recordings as before.
     */
    private void trackScreens(Minecraft mc, net.minecraft.entity.player.EntityPlayer p) {
        try {
            if (!screensMarked) {
                screensMarked = true;
                packet(new net.minecraft.network.play.server.S3FPacketCustomPayload(Replay.SCREENS_TRACKED, new byte[0]));
            }
            int window = p.openContainer != null && p.openContainer != p.inventoryContainer ? p.openContainer.windowId : 0;
            // only a real close: a window that replaced the last one (shop pages) came with the server's open packet,
            // and the game would close the new one on this packet whatever window it names (older viewers)
            if (liveWindow != 0 && window == 0) {
                // window 0: closes whatever is open in every viewer. The window closed may not be the last one seen here
                // (opened and closed between two ticks), and a close naming another window is skipped by 3.4.1 and older
                packet(new net.minecraft.network.play.server.S2EPacketCloseWindow(0));
            }
            liveWindow = window;
            boolean inventory = mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiInventory
                    || mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiContainerCreative;
            if (inventory != liveInventory) {
                liveInventory = inventory;
                String channel = inventory ? Replay.INVENTORY_OPEN : Replay.INVENTORY_CLOSED;
                packet(new net.minecraft.network.play.server.S3FPacketCustomPayload(channel, new byte[0]));
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Recording a screen change failed", t);
        }
    }

    /** The player's own waypoints as last written into the recording. */
    private String liveWaypoints;

    /** The player's own waypoints are drawn from a file the recording does not have: they are written when they change. */
    private void trackWaypoints() {
        String now = EnvoyBridge.ownWaypoints();
        if (now == null || now == liveWaypoints) {
            return;
        }
        boolean none = liveWaypoints == null && now.equals("[]");
        liveWaypoints = now;
        if (!none) {
            mark(EnvoyBridge.OWN, now.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** A message of the recorder's own among the packets; the game ignores its channel. */
    private void mark(String channel, byte[] data) {
        try {
            packet(new net.minecraft.network.play.server.S3FPacketCustomPayload(channel, data));
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Recording " + channel + " failed", t);
        }
    }

    /** The player's inventory slots (crafting grid left out) as last written into the recording. */
    private final net.minecraft.item.ItemStack[] liveSlots = new net.minecraft.item.ItemStack[45];
    private boolean slotsSeen;

    /**
     * The player's own inventory as the client has it (a moved pickaxe showed as blocks in the
     * replay). Moving items in the own inventory changes the client at once and the server accepts the click without
     * sending the slots back, so a recording kept the old layout and the replay held the wrong item. Every tick, each
     * slot that differs from what the recording last got is written as the set-slot packet the server would send.
     */
    private void trackInventory(net.minecraft.entity.player.EntityPlayer p) {
        try {
            net.minecraft.inventory.Container c = p.inventoryContainer;
            if (c == null) return;
            // while a chest or menu is open the client drops window-0 slot packets for anything but the hotbar, so its
            // slots go in as that window's (trackContainer); what changed is written here once it is closed again
            if (p.openContainer != null && p.openContainer != c && p.openContainer.windowId != 0) return;
            int n = Math.min(liveSlots.length, c.inventorySlots.size());
            for (int i = 5; i < n; i++) {
                net.minecraft.item.ItemStack now = c.getSlot(i).getStack();
                if (slotsSeen && net.minecraft.item.ItemStack.areItemStacksEqual(now, liveSlots[i])) continue;
                liveSlots[i] = now == null ? null : now.copy();
                packet(new net.minecraft.network.play.server.S2FPacketSetSlot(0, i, liveSlots[i]));
            }
            slotsSeen = true;
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Recording an inventory change failed", t);
        }
    }

    /** The open chest or menu (not the own inventory) whose slots are tracked, and its slots as last written. */
    private net.minecraft.inventory.Container liveContainer;
    private net.minecraft.item.ItemStack[] liveContainerSlots;
    /** The item held on the mouse as last written. */
    private net.minecraft.item.ItemStack liveCursor;
    private boolean cursorSeen;
    /** Mouse position last written (GUI pixels from the screen centre); MIN_VALUE = none since the window opened. */
    private int livePtrX = Integer.MIN_VALUE, livePtrY = Integer.MIN_VALUE;
    private long lastPointerNs;

    /**
     * Moving items in a chest or shop (chest moves never showed in the replay). The client
     * moves the stacks at once and the server only confirms the click, so the recording kept the window as the server
     * last sent it. Every tick, each slot of the open window that differs from what the recording last got is written
     * as the set-slot packet the server would send; the player's own slots are part of that window, so they move with
     * it. The item held on the mouse is written as the server's cursor packet (window -1).
     */
    private void trackContainer(net.minecraft.entity.player.EntityPlayer p) {
        try {
            net.minecraft.inventory.Container c = p.openContainer;
            // the creative menu is a window of its own with id 0: its item list is not the player's inventory
            if (c == null || c == p.inventoryContainer || c.windowId == 0) {
                liveContainer = null;
                liveContainerSlots = null;
            } else {
                int n = c.inventorySlots.size();
                if (c != liveContainer || liveContainerSlots == null || liveContainerSlots.length != n) {
                    // a new window: what it holds came with the server's packets, which are recorded already
                    liveContainer = c;
                    liveContainerSlots = new net.minecraft.item.ItemStack[n];
                    for (int i = 0; i < n; i++) {
                        net.minecraft.item.ItemStack s = c.getSlot(i).getStack();
                        liveContainerSlots[i] = s == null ? null : s.copy();
                    }
                } else {
                    for (int i = 0; i < n; i++) {
                        net.minecraft.item.ItemStack now = c.getSlot(i).getStack();
                        if (net.minecraft.item.ItemStack.areItemStacksEqual(now, liveContainerSlots[i])) continue;
                        liveContainerSlots[i] = now == null ? null : now.copy();
                        packet(new net.minecraft.network.play.server.S2FPacketSetSlot(c.windowId, i, liveContainerSlots[i]));
                    }
                }
            }
            net.minecraft.item.ItemStack cursor = p.inventory.getItemStack();
            if (!cursorSeen || !net.minecraft.item.ItemStack.areItemStacksEqual(cursor, liveCursor)) {
                cursorSeen = true;
                liveCursor = cursor == null ? null : cursor.copy();
                packet(new net.minecraft.network.play.server.S2FPacketSetSlot(-1, -1, liveCursor));
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Recording a window change failed", t);
        }
    }

    /**
     * Where the mouse is while a chest, menu or the own inventory is open, so a replay can draw the item held on the
     * mouse and the slot under it as the player saw them. An empty custom-payload packet on Replay.POINTER with two
     * shorts: GUI pixels from the screen centre (windows are centred, so this holds at any window size or GUI scale).
     */
    private void trackPointer(Minecraft mc) {
        try {
            if (!(mc.currentScreen instanceof net.minecraft.client.gui.inventory.GuiContainer) || mc.displayWidth <= 0 || mc.displayHeight <= 0) {
                livePtrX = livePtrY = Integer.MIN_VALUE;
                return;
            }
            net.minecraft.client.gui.GuiScreen s = mc.currentScreen;
            int x = (int) (org.lwjgl.input.Mouse.getX() * (float) s.width / mc.displayWidth);
            int y = (int) (s.height - org.lwjgl.input.Mouse.getY() * (float) s.height / mc.displayHeight - 1);
            int dx = Math.max(-32000, Math.min(32000, x - s.width / 2)), dy = Math.max(-32000, Math.min(32000, y - s.height / 2));
            if (dx == livePtrX && dy == livePtrY) return;
            livePtrX = dx;
            livePtrY = dy;
            packet(new net.minecraft.network.play.server.S3FPacketCustomPayload(Replay.POINTER,
                    new byte[] {(byte) (dx >> 8), (byte) dx, (byte) (dy >> 8), (byte) dy}));
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Recording the mouse in a window failed", t);
        }
    }

    /** End of a client tick: the state after tick n is stored as snapshot n. */
    void onTick() {
        RecordWriter w = take;
        if (capturing && w != null && (w.failure() != null || spool.failure() != null)) {
            Exception why = w.failure() != null ? w.failure() : spool.failure();
            chat("The disk refused the recording (" + why.getMessage() + "). Saving what is there.");
            stopCapture();
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld != null) {
            // singleplayer pauses the world while the loading-terrain screen is open; those ticks do not count
            if (!sawWorld && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiDownloadTerrain)) {
                // ticks completed before the world existed: the live game ran no world ticks during them
                final int joinTick = tick;
                emit(REC_JOIN, new Body() {
                    public void write(DataOutputStream d) throws IOException {
                        d.writeInt(joinTick);
                    }
                });
            }
            if (!(mc.currentScreen instanceof net.minecraft.client.gui.GuiDownloadTerrain)) {
                sawWorld = true;
            }
        } else if (sawWorld) {
            // the disconnect event does not reach us on every exit path (e.g. leaving a singleplayer world)
            stop();
            return;
        }
        final EntityPlayerSP p = mc.thePlayer;
        final int n = ++tick;
        if (SubFrameMod.autoRecord && !autoStarted && sawWorld && p != null) {
            autoStarted = true;
            startCapture();
        }
        if (p != null) {
            trackScreens(mc, p);
            trackWaypoints();
            trackContainer(p);
            trackInventory(p);
            trackPointer(mc);
        }
        updateRing(n);
        if (p == null || !takeOn()) {
            return;
        }
        final PlayerState s = PlayerState.capture(p);
        emit(REC_TICK, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeInt(n);
                s.write(d);
            }
        });
    }

    /** End of a rendered frame: the camera angles are applied by the mouse during the frame, so read them now. */
    /** Frames the game drew since the recorder started (see onFrame). */
    private int liveFrameNo;
    /** Aim points between the last written frame and this one, from every mouse report (see AimPoints). */
    private final AimPoints aim = new AimPoints();
    private final long[] reportT = new long[MouseReports.CAPACITY];
    private final double[] reportDx = new double[MouseReports.CAPACITY];
    private final double[] reportDy = new double[MouseReports.CAPACITY];
    private long lastAimT;
    private float lastAimYaw, lastAimPitch;
    private EntityPlayerSP lastAimPlayer;
    private net.minecraft.world.World lastAimWorld;
    private boolean lastAimSet;

    void onFrame(float partial) {
        final long aimed = settled; // the frame shows the aim of this moment, however long it then took to draw
        settled = 0;
        EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
        if (p == null || !takeOn()) {
            return;
        }
        long nowNs = System.nanoTime();
        // every frame the game draws is counted, also the ones left out below: a replay shows the player's real FPS from
        // this (instant replay clips showed ~4,000 FPS, the record cap, instead of the in-game FPS)
        final int liveNo = liveFrameNo++;
        // the mouse in a window at frame rate (at most every 4 ms, only when it moved), not only once a tick
        if (nowNs - lastPointerNs >= 4_000_000L) {
            lastPointerNs = nowNs;
            trackPointer(Minecraft.getMinecraft());
        }
        if (!capturing) {
            // instant replay only: at most one frame record per 0.25 ms (4,000 a second), as the loader keeps anyway
            if (nowNs - lastRingFrameNs < 250_000L) {
                return;
            }
            lastRingFrameNs = nowNs;
        }
        if (capturing && !coverTaken && nowNs - takeStartNs > 3_000_000_000L && Minecraft.getMinecraft().currentScreen == null) {
            coverTaken = true;
            ReplayCovers.take(finalFile);
        }
        if (capturing && lastFrameNs != 0) {
            long gap = nowNs - lastFrameNs;
            maxGapNs = Math.max(maxGapNs, gap);
            if (gap > 33_000_000L) {
                gapsOver33++;
            }
            if (gap > 100_000_000L) {
                gapsOver100++;
            }
        }
        if (capturing) {
            lastFrameNs = nowNs;
            takeFrames++;
        }
        final long t = now();
        final double g = tick + partial;
        final float yaw = p.prevRotationYaw + (p.rotationYaw - p.prevRotationYaw) * partial;
        final float pitch = p.prevRotationPitch + (p.rotationPitch - p.prevRotationPitch) * partial;
        // the vignette adapts a little on every rendered frame, so its value depends on frame count, not time
        final float vignette = Minecraft.getMinecraft().ingameGUI.prevVignetteBrightness;
        final double[] probe = Probe.capture(partial);
        final long start = renderStart;
        // the aim between the last written frame and this one, from every mouse report in between
        final int reports = MouseReports.drain(reportT, reportDx, reportDy);
        final Minecraft mc = Minecraft.getMinecraft();
        if (reports >= 2 && lastAimSet && lastAimPlayer == p && lastAimWorld == mc.theWorld
                && mc.currentScreen == null && mc.renderViewEntity == p
                && aimed - lastAimT <= 250_000_000L) {
            AimPoints.place(reportT, reports, lastAimT, aimed);
            double s = mc.gameSettings.mouseSensitivity * 0.6 + 0.2;
            final int count = aim.build(lastAimT, lastAimYaw, lastAimPitch, aimed, yaw, pitch,
                    reportT, reportDx, reportDy, reports, s * s * s * 8 * 0.15);
            if (count > 0) {
                emit(REC_AIM, new Body() {
                    public void write(DataOutputStream d) throws IOException {
                        d.writeByte(1);
                        d.writeShort(count);
                        for (int i = 0; i < count; i++) {
                            d.writeLong(aim.t[i]);
                            d.writeFloat(aim.yaw[i]);
                            d.writeFloat(aim.pitch[i]);
                        }
                    }
                });
            }
        }
        lastAimT = aimed;
        lastAimYaw = yaw;
        lastAimPitch = pitch;
        lastAimPlayer = p;
        lastAimWorld = mc.theWorld;
        lastAimSet = true;
        emit(REC_FRAME, new Body() {
            public void write(DataOutputStream d) throws IOException {
                d.writeLong(t);
                d.writeDouble(g);
                d.writeFloat(yaw);
                d.writeFloat(pitch);
                d.writeFloat(vignette);
                d.writeLong(start);
                for (double x : probe) {
                    d.writeDouble(x);
                }
                d.writeInt(liveNo); // last: older SubFrame versions ignore it (Recording reads it by the record's length)
            }
        });
        final String luka = LukaBridge.capture();
        if (luka != null) {
            emit(REC_LUKA, new Body() {
                public void write(DataOutputStream d) throws IOException {
                    d.writeLong(t);
                    d.writeUTF(luka);
                }
            });
        }
        final int[] input = InputBridge.capture(nowNs);
        if (input != null) {
            emit(REC_INPUT, new Body() {
                public void write(DataOutputStream d) throws IOException {
                    d.writeLong(t);
                    d.writeShort(input.length);
                    for (int v : input) {
                        d.writeInt(v);
                    }
                }
            });
        }
        if (capturing) {
            int index = frameCount++;
            if (SubFrameMod.captureLive) {
                LiveCapture.capture(finalFile, index);
            }
        }
    }

    // ---- instant replay ----

    /** End of client tick n: instant replay's rolling take follows the card's switch and length. */
    private void updateRing(int n) {
        boolean want = SubFrameMod.instantReplay && sawWorld && Replay.active == null;
        InstantRing r = ring;
        if (want && r == null) {
            try {
                ring = new InstantRing(dir, new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()), n);
                lastRingFrameNs = 0;
                lastAimSet = false;
                SubFrameMod.LOG.info("Instant replay is keeping the last " + SubFrameMod.instantSeconds + " s");
            } catch (IOException e) {
                SubFrameMod.LOG.error("Instant replay could not start", e);
                SubFrameMod.instantReplay = false;
            }
        } else if (!want && r != null) {
            ring = null;
            r.close();
        } else if (r != null) {
            r.tick(n, SubFrameMod.instantSeconds * 20);
        }
    }

    /** The save-clip key (from luka's Instant Replay card). Client thread. */
    static void saveClipKey() {
        Recorder r = active;
        Minecraft mc = Minecraft.getMinecraft();
        if (r == null || mc.theWorld == null || mc.thePlayer == null) {
            chat("Join a world first: instant replay keeps the last moments of the world you are in.");
        } else if (r.ring == null) {
            chat("Instant replay is off. Turn on the Instant Replay card in the luka menu.");
        } else {
            r.saveClip();
        }
    }

    /** Writes subframe/clip-<time>.sfr: the packets so far plus the last clip-length seconds of the rolling take. */
    private void saveClip() {
        final InstantRing r = ring;
        Minecraft mc = Minecraft.getMinecraft();
        final int now = tick;
        final int from = Math.max(r.startTick(), now - SubFrameMod.instantSeconds * 20);
        final java.util.List<InstantRing.Segment> used = r.cut(from, now);
        if (used.isEmpty()) {
            chat("Nothing to save yet.");
            return;
        }
        GameSettings gs = mc.gameSettings;
        final String name = mc.getSession().getProfile().getName();
        final String id = mc.getSession().getProfile().getId() == null ? "" : mc.getSession().getProfile().getId().toString();
        final float clipFov = gs.fovSetting;
        final int clipDistance = gs.renderDistanceChunks;
        final boolean clipBobbing = gs.viewBobbing;
        final File out = new File(dir, "clip-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".sfr");
        final int seconds = Math.max(1, (now - from + 10) / 20);
        final long audioTo = System.nanoTime(), audioFrom = audioTo - (long) (((now - from) / 20.0 + 1.5) * 1e9);
        final AudioCapture sound = audio;
        ReplayCovers.take(out);
        chat("Saving the last " + clipLength(seconds) + "...");
        Thread saver = new Thread(new Runnable() {
            public void run() {
                File part = new File(dir, "." + out.getName() + ".tmp");
                try {
                    spool.flushAndWait();
                    for (InstantRing.Segment s : used) {
                        s.writer.close(); // already closed or closing: waits until it is all on disk
                    }
                    DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                            new GZIPOutputStream(new FileOutputStream(part), 1 << 16), 1 << 16));
                    try {
                        o.writeInt(MAGIC);
                        o.writeInt(VERSION);
                        o.writeUTF(name);
                        o.writeUTF(id);
                        o.writeFloat(clipFov);
                        o.writeInt(clipDistance);
                        o.writeBoolean(clipBobbing);
                        o.writeLong(seed);
                        copySpool(spoolFile, o, from);
                        boolean started = false;
                        for (InstantRing.Segment s : used) {
                            started = copyClipRecords(s.file, o, from, started);
                        }
                    } finally {
                        o.close();
                    }
                    java.nio.file.Files.move(part.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    if (sound != null) {
                        sound.save(out, audioFrom, audioTo);
                    }
                    chat("Saved " + out.getName() + " (" + clipLength(seconds) + "). Watch it from the Replays button on the main menu.");
                } catch (Exception e) {
                    SubFrameMod.LOG.error("Could not save the clip", e);
                    chat("Could not save the clip: " + e.getMessage());
                    part.delete();
                } finally {
                    r.release(used);
                    synchronized (clipSavers) {
                        clipSavers.remove(Thread.currentThread());
                    }
                }
            }
        }, "SubFrame-Clip");
        synchronized (clipSavers) {
            clipSavers.add(saver);
        }
        saver.start();
    }

    static String clipLength(int seconds) {
        return seconds >= 60 ? String.format("%d:%02d", seconds / 60, seconds % 60) : seconds + " s";
    }

    /**
     * Copies a segment's records, starting at the first tick snapshot of tick {@code from} or later (a take starts with
     * the player's state, like {@link #startCapture} writes it). Returns whether that start has been reached.
     */
    private static boolean copyClipRecords(File f, DataOutputStream out, int from, boolean started) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(f), 1 << 16), 1 << 16));
        try {
            byte[] rec;
            while ((rec = next(in)) != null) {
                int len = rec.length;
                if (!started) {
                    if (len < 5 || rec[0] != REC_TICK) {
                        continue;
                    }
                    int n = ((rec[1] & 0xFF) << 24) | ((rec[2] & 0xFF) << 16) | ((rec[3] & 0xFF) << 8) | (rec[4] & 0xFF);
                    if (n < from) {
                        continue;
                    }
                    started = true;
                }
                out.writeInt(len);
                out.write(rec);
            }
        } finally {
            in.close();
        }
        return started;
    }
}
