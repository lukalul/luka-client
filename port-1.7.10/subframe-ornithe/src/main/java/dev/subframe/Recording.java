package dev.subframe;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

/** A recording loaded fully into memory for offline playback. */
final class Recording {
    static final class Pkt {
        long t;
        int tick;
        int id;
        byte[] data;
    }

    String playerName;
    UUID playerId;
    float fov;
    int renderDistance;
    boolean viewBobbing;
    /** Client ticks completed when the world first existed; replay world ticks start counting here. */
    int joinTick;
    long seed;
    /** Every particle class in the recording, and those that hold a reference that cannot be recorded. */
    final java.util.HashSet<String> classSeen = new java.util.HashSet<String>();
    final java.util.HashSet<String> nonInjectable = new java.util.HashSet<String>();
    /** Particle bucket keys ("tick|class") by tick, to find the unclaimed ones once a tick is safely past. */
    final java.util.TreeMap<Integer, java.util.HashSet<String>> keysByTick =
            new java.util.TreeMap<Integer, java.util.HashSet<String>>();
    /** Emitter calls by tick: {entityId, particleTypeId, consumed}. */
    final java.util.HashMap<Integer, java.util.List<int[]>> emitters = new java.util.HashMap<Integer, java.util.List<int[]>>();
    /** Recorded particles by tick, class and quantised position; several can share a key. */
    final java.util.HashMap<String, java.util.ArrayList<ParticleState.Rec>> particles =
            new java.util.HashMap<String, java.util.ArrayList<ParticleState.Rec>>();
    /** Every recorded particle in file order; matching and rebuilding use up {@link #particles}, this refills it. */
    private final java.util.ArrayList<ParticleState.Rec> allParticles = new java.util.ArrayList<ParticleState.Rec>();

    final List<Pkt> packets = new ArrayList<Pkt>();
    /** Packets that start a new client world (every join, a respawn into another dimension), and the joins; built on first use. */
    private int[] worldResets, joins;

    private synchronized void indexWorlds() {
        if (worldResets != null) {
            return;
        }
        List<Integer> r = new ArrayList<Integer>(), j = new ArrayList<Integer>();
        int dim = Integer.MIN_VALUE;
        for (int i = 0; i < packets.size(); i++) {
            Pkt p = packets.get(i);
            if (p.id == 0x01 && p.data.length > 5) {
                dim = p.data[5];
                r.add(i);
                j.add(i);
            } else if (p.id == 0x07 && p.data.length >= 4) {
                int d = (p.data[0] & 255) << 24 | (p.data[1] & 255) << 16 | (p.data[2] & 255) << 8 | p.data[3] & 255;
                if (d != dim) {
                    r.add(i);
                }
                dim = d;
            }
        }
        joins = toArray(j);
        worldResets = toArray(r);
    }

    private static int[] toArray(List<Integer> l) {
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = l.get(i);
        }
        return a;
    }

    private static int lastBefore(int[] a, int end) {
        int k = java.util.Arrays.binarySearch(a, end);
        k = k >= 0 ? k - 1 : -k - 2;
        return k >= 0 ? a[k] : -1;
    }

    /** Index of the last packet before {@code end} that starts a new world, or -1. */
    int lastWorldResetBefore(int end) {
        indexWorlds();
        return lastBefore(worldResets, end);
    }

    /** Index of the last join packet before {@code end}, or -1. */
    int lastJoinBefore(int end) {
        indexWorlds();
        return lastBefore(joins, end);
    }
    final TreeMap<Integer, PlayerState> ticks = new TreeMap<Integer, PlayerState>();
    /** luka HUD input entries (InputBridge), in recording order. */
    long[] inputT = new long[0];
    int[][] inputData = new int[0][];
    int inputCount;
    long[] lukaT = new long[0];
    String[] lukaData = new String[0];
    int lukaCount;
    /** Wall-clock time at which each client tick started in the live game. */
    final java.util.HashMap<Integer, Long> tickStart = new java.util.HashMap<Integer, Long>();

    long[] frameT = new long[0];
    long[] frameStart = new long[0];
    /** Instant at which the live loop had applied everything for this frame: first tick start, else frame start. */
    long[] frameApplied = new long[0];
    double[] frameG = new double[0];
    float[] frameYaw = new float[0];
    float[] framePitch = new float[0];
    float[] frameVignette = new float[0];
    double[] frameProbe = new double[0];
    int frameCount;
    /** Aim points between frames, from every mouse report (Recorder.REC_AIM). */
    long[] aimT = new long[0];
    float[] aimYaw = new float[0];
    float[] aimPitch = new float[0];
    int aimCount;
    /**
     * Live frame number of each kept frame. Players at tens of thousands of fps record that many frames a second (a
     * recording with 5.3 million frames in a 224 s take at 23,850 fps; the loader kept 25 probe values per frame and
     * ran out of a 3 GB heap). Frames closer than {@link #MIN_FRAME_GAP_NS} to the last kept one, in the same tick, are
     * left out on loading: the camera between kept frames is interpolated, packets wait at most that long.
     */
    int[] frameNo = new int[0];
    /** The first frame record's own frame number (Recorder.liveFrameNo), when the recording has them. */
    private int firstLiveNo = Integer.MIN_VALUE;
    private int liveFrames;
    static final long MIN_FRAME_GAP_NS = 250_000L;
    /** The live-diff tool compares every recorded frame with the live capture: it needs every frame and its probes. */
    private static final boolean KEEP_ALL = Boolean.getBoolean("subframe.diff");
    /** The last frame read and left out, so the recording's real last frame can still be kept. */
    private boolean droppedPending;
    private long dT, dStart;
    private double dG;
    private float dYaw, dPitch, dVig;
    private int dNo;

    private static final Object SHARED_LOCK = new Object();
    private static final java.util.HashSet<String> sharedLoading = new java.util.HashSet<String>();
    private static String sharedKey;
    private static java.lang.ref.SoftReference<Recording> shared;

    /**
     * The recording, read once and kept (the last one, softly): the replay list reads it for its info line when it is
     * picked, and Watch then opens it without reading it again. A read of the same file already running is waited for.
     */
    static Recording loadShared(File f) throws IOException {
        String key = f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
        synchronized (SHARED_LOCK) {
            while (sharedLoading.contains(key)) {
                try {
                    SHARED_LOCK.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            Recording r = key.equals(sharedKey) && shared != null ? shared.get() : null;
            if (r != null) {
                return r;
            }
            sharedLoading.add(key);
        }
        Recording r = null;
        try {
            r = load(f);
            return r;
        } finally {
            synchronized (SHARED_LOCK) {
                sharedLoading.remove(key);
                if (r != null) {
                    sharedKey = key;
                    shared = new java.lang.ref.SoftReference<Recording>(r);
                }
                SHARED_LOCK.notifyAll();
            }
        }
    }

    static Recording load(File f) throws IOException {
        Recording r = new Recording();
        RecordStream records = new RecordStream(f);
        DataInputStream in = new DataInputStream(records);
        try {
            int magic = in.readInt();
            if (magic == Recorder.MAGIC_1_8_9) {
                throw new IOException("Recorded on Minecraft 1.8.9, which this build cannot read: " + f);
            }
            if (magic != Recorder.MAGIC) {
                throw new IOException("Not a SubFrame recording: " + f);
            }
            int version = in.readInt();
            if (version != Recorder.VERSION) {
                throw new IOException("Unsupported recording version " + version);
            }
            r.playerName = in.readUTF();
            String uuid = in.readUTF();
            r.playerId = uuid.isEmpty() ? null : UUID.fromString(uuid);
            r.fov = in.readFloat();
            r.renderDistance = in.readInt();
            r.viewBobbing = in.readBoolean();
            r.seed = in.readLong();
            r.readRecords(records);
        } finally {
            in.close();
        }
        r.foldBeforeTake();
        r.computeApplied();
        if (r.frameCount < 2) {
            throw new IOException("Recording has no rendered frames");
        }
        return r;
    }

    /**
     * Leaves out what the part before the take does not need any more (PacketFold). Clips are saved without it; a take
     * of a whole session and recordings from before that carry it.
     */
    private void foldBeforeTake() {
        if (ticks.isEmpty() || KEEP_ALL) {
            return;
        }
        PacketFold fold = new PacketFold(ticks.firstKey(), PacketFold.TAIL, true);
        int n = packets.size();
        for (int i = 0; i < n; i++) {
            Pkt p = packets.get(i);
            if (!fold.scan(i, p.tick, p.id, p.data, 0, p.data.length)) {
                break;
            }
        }
        int kept = 0;
        for (int i = 0; i < n; i++) {
            Pkt p = packets.get(i);
            if (!fold.drop(i, p.tick, p.id, p.data, 0, p.data.length)) {
                packets.set(kept++, p);
            }
        }
        packets.subList(kept, n).clear();
        ((ArrayList<Pkt>) packets).trimToSize();
    }

    private void readRecords(RecordStream in) throws IOException {
        try {
            int len;
            while ((len = in.next()) >= 0) {
                if (in.buf[in.off] == Recorder.REC_PACKET && len >= 21) {
                    Pkt p = new Pkt();
                    p.t = in.int64(1);
                    p.tick = in.int32(9);
                    p.id = in.int32(13);
                    p.data = java.util.Arrays.copyOfRange(in.buf, in.off + 21, in.off + 21 + Math.min(len - 21, Math.max(0, in.int32(17))));
                    packets.add(p);
                    continue;
                }
                if (in.buf[in.off] == Recorder.REC_FRAME) {
                    readFrame(in, len);
                    continue;
                }
                if (in.buf[in.off] == Recorder.REC_AIM) {
                    readAim(in, len);
                    continue;
                }
                DataInputStream d = new DataInputStream(new java.io.ByteArrayInputStream(in.buf, in.off, len));
                switch (d.readByte()) {
                    case Recorder.REC_TICK: {
                        int n = d.readInt();
                        ticks.put(n, PlayerState.read(d));
                        break;
                    }
                    case Recorder.REC_TICKSTART: {
                        int n = d.readInt();
                        tickStart.put(n, d.readLong());
                        break;
                    }
                    case Recorder.REC_PARTICLE:
                        readParticle(d);
                        break;
                    case Recorder.REC_EMITTER:
                        readEmitter(d);
                        break;
                    case Recorder.REC_INPUT:
                        readInput(d);
                        break;
                    case Recorder.REC_LUKA:
                        readLuka(d);
                        break;
                    case Recorder.REC_JOIN:
                        joinTick = d.readInt();
                        break;
                    default:
                        break;
                }
            }
        } catch (EOFException end) {
            // a record shorter than it should be: reading stops there
        }
        if (in.broken != null) {
            SubFrameMod.LOG.warn("Recording ends abruptly after " + frameCount + " frames: " + in.broken);
        }
        if (droppedPending) {
            addFrame(dT, dG, dYaw, dPitch, dVig); // the last frame always counts: it is where the recording ends
            frameStart[frameCount - 1] = dStart;
            frameNo[frameCount - 1] = dNo;
            droppedPending = false;
        }
    }

    /** One frame of the player's game: when it was drawn and where they looked. Thousands of these per second, so read in place. */
    private void readFrame(RecordStream in, int len) throws IOException {
        if (len < 37) {
            throw new EOFException();
        }
        long ft = in.int64(1);
        double fg = Double.longBitsToDouble(in.int64(9));
        float fy = Float.intBitsToFloat(in.int32(17)), fp = Float.intBitsToFloat(in.int32(21)), fv = Float.intBitsToFloat(in.int32(25));
        long fs = in.int64(29);
        // the player's own frame number when the record has it (37 fixed bytes, 8-byte probes, then an int):
        // instant replay keeps at most 4,000 frame records a second, so counting records alone capped the FPS
        int no;
        if ((len - 37) % 8 == 4) {
            int c = in.int32(len - 4);
            if (firstLiveNo == Integer.MIN_VALUE) firstLiveNo = c;
            no = c - firstLiveNo;
            liveFrames = Math.max(liveFrames, no + 1);
        } else {
            no = liveFrames++;
        }
        if (!KEEP_ALL && frameCount > 0 && ft - frameT[frameCount - 1] < MIN_FRAME_GAP_NS
                && Math.floor(fg) == Math.floor(frameG[frameCount - 1])) {
            droppedPending = true; // too close to the last kept frame: left out (see frameNo)
            dT = ft;
            dG = fg;
            dYaw = fy;
            dPitch = fp;
            dVig = fv;
            dStart = fs;
            dNo = no;
            return;
        }
        droppedPending = false;
        addFrame(ft, fg, fy, fp, fv);
        frameStart[frameCount - 1] = fs;
        frameNo[frameCount - 1] = no;
        if (KEEP_ALL) {
            for (int i = 0; i < Probe.SIZE; i++) {
                frameProbe[(frameCount - 1) * Probe.SIZE + i] = Double.longBitsToDouble(in.int64(37 + 8 * i));
            }
        }
    }

    /** The aim points between frames: version, count, then time, yaw and pitch of each. Broken ones are ignored. */
    private void readAim(RecordStream in, int len) throws IOException {
        if (len < 4 || (in.buf[in.off + 1] & 0xFF) != 1) {
            return;
        }
        int n = (short) (((in.buf[in.off + 2] & 0xFF) << 8) | (in.buf[in.off + 3] & 0xFF));
        if (n < 0 || len < 4 + n * 16) {
            return;
        }
        for (int i = 0; i < n; i++) {
            long t = in.int64(4 + i * 16);
            float y = Float.intBitsToFloat(in.int32(12 + i * 16));
            float p = Float.intBitsToFloat(in.int32(16 + i * 16));
            if (aimCount > 0 && t <= aimT[aimCount - 1]) {
                continue; // times must go forward
            }
            addAim(t, y, p);
        }
    }

    private void addAim(long t, float yaw, float pitch) {
        if (aimCount == aimT.length) {
            int n = Math.max(1024, aimCount + (aimCount >> 1));
            aimT = java.util.Arrays.copyOf(aimT, n);
            aimYaw = java.util.Arrays.copyOf(aimYaw, n);
            aimPitch = java.util.Arrays.copyOf(aimPitch, n);
        }
        aimT[aimCount] = t;
        aimYaw[aimCount] = yaw;
        aimPitch[aimCount] = pitch;
        aimCount++;
    }

    /** A particle as it was made, by the tick and class that made it. */
    private void readParticle(DataInputStream d) throws IOException {
        int tk = d.readInt();
        String cls = d.readUTF();
        String key = tk + "|" + cls;
        int qx = d.readInt(), qy = d.readInt(), qz = d.readInt();
        long pseed = d.readLong();
        java.util.ArrayList<ParticleState.Rec> q = particles.get(key);
        if (q == null) {
            q = new java.util.ArrayList<ParticleState.Rec>();
            particles.put(key, q);
        }
        ParticleState.Rec pr = ParticleState.read(d, pseed);
        pr.cls = cls;
        pr.tick = tk;
        classSeen.add(cls);
        if (!pr.injectable) {
            nonInjectable.add(cls);
        }
        java.util.HashSet<String> ks = keysByTick.get(tk);
        if (ks == null) {
            ks = new java.util.HashSet<String>();
            keysByTick.put(tk, ks);
        }
        ks.add(key);
        pr.x = qx / 1024.0;
        pr.y = qy / 1024.0;
        pr.z = qz / 1024.0;
        q.add(pr);
        allParticles.add(pr);
    }

    /** A particle emitter on an entity. */
    private void readEmitter(DataInputStream d) throws IOException {
        int tk = d.readInt();
        java.util.List<int[]> l = emitters.get(tk);
        if (l == null) {
            l = new java.util.ArrayList<int[]>();
            emitters.put(tk, l);
        }
        l.add(new int[]{d.readInt(), d.readInt(), 0});
    }

    /** Keys and mouse at one moment. */
    private void readInput(DataInputStream d) throws IOException {
        long it = d.readLong();
        int n = d.readShort();
        int[] v = new int[Math.max(0, n)];
        for (int i = 0; i < v.length; i++) {
            v[i] = d.readInt();
        }
        if (inputCount == inputT.length) {
            inputT = java.util.Arrays.copyOf(inputT, Math.max(64, inputCount * 2));
            inputData = java.util.Arrays.copyOf(inputData, inputT.length);
        }
        inputT[inputCount] = it;
        inputData[inputCount] = v;
        inputCount++;
    }

    /** What luka's cards showed at one moment. */
    private void readLuka(DataInputStream d) throws IOException {
        long lt = d.readLong();
        String json = d.readUTF();
        if (lukaCount == lukaT.length) {
            lukaT = java.util.Arrays.copyOf(lukaT, Math.max(16, lukaCount * 2));
            lukaData = java.util.Arrays.copyOf(lukaData, lukaT.length);
        }
        lukaT[lukaCount] = lt;
        lukaData[lukaCount] = json;
        lukaCount++;
    }

    private void addFrame(long t, double g, float yaw, float pitch, float vignette) {
        if (frameCount == frameT.length) {
            int n = Math.max(1024, frameCount + (frameCount >> 1));
            frameT = java.util.Arrays.copyOf(frameT, n);
            frameG = java.util.Arrays.copyOf(frameG, n);
            frameYaw = java.util.Arrays.copyOf(frameYaw, n);
            framePitch = java.util.Arrays.copyOf(framePitch, n);
            frameVignette = java.util.Arrays.copyOf(frameVignette, n);
            frameStart = java.util.Arrays.copyOf(frameStart, n);
            frameNo = java.util.Arrays.copyOf(frameNo, n);
            if (KEEP_ALL) {
                frameProbe = java.util.Arrays.copyOf(frameProbe, n * Probe.SIZE);
            }
        }
        frameVignette[frameCount] = vignette;
        frameT[frameCount] = t;
        frameG[frameCount] = g;
        frameYaw[frameCount] = yaw;
        framePitch[frameCount] = pitch;
        frameCount++;
    }

    /**
     * The live loop applies queued packets at the start of an iteration, then runs ticks, then renders. So the
     * moment a frame's world state was settled is the start of its first tick, or its render start if no tick ran.
     */
    void computeApplied() {
        frameApplied = new long[frameCount];
        for (int k = 0; k < frameCount; k++) {
            long applied = frameStart[k];
            if (k > 0) {
                int firstTick = (int) Math.floor(frameG[k - 1]) + 1;
                if (Math.floor(frameG[k]) >= firstTick) {
                    long s = tickStartTime(firstTick);
                    if (s >= 0 && s < applied) {
                        applied = s;
                    }
                }
            }
            if (k > 0 && applied < frameApplied[k - 1]) {
                applied = frameApplied[k - 1];
            }
            frameApplied[k] = applied;
        }
        stallNs = Math.max(3_000_000L, 4 * usualGap());
    }

    /** The usual time between two frames: the middle one of up to 4,096 spread over the recording. */
    private long usualGap() {
        int n = Math.min(4096, frameCount - 1);
        if (n < 1) {
            return 0;
        }
        long[] gaps = new long[n];
        for (int i = 0; i < n; i++) {
            int k = (int) ((long) i * (frameCount - 1) / n);
            gaps[i] = frameApplied[k + 1] - frameApplied[k];
        }
        java.util.Arrays.sort(gaps);
        return gaps[n / 2];
    }

    long startTime() {
        return frameT[0];
    }

    long endTime() {
        return frameT[frameCount - 1];
    }

    /** Frames the live game drew in the second up to t: the frame rate the player had at that moment. */
    int fpsAt(long t) {
        return frameCount < 2 ? 0 : liveUpTo(framesUpTo(t)) - liveUpTo(framesUpTo(t - 1_000_000_000L));
    }

    /** Live frames up to and including kept frame (n - 1): the kept count turned back into the player's real count. */
    private int liveUpTo(int n) {
        return n <= 0 ? 0 : frameNo[n - 1] + 1;
    }

    /** Frames the player's game really drew during the take (more than {@link #frameCount} when some were left out). */
    int liveFrameCount() {
        return liveFrames;
    }

    /** How many recorded frames have frameT <= t. */
    private int framesUpTo(long t) {
        int lo = 0, hi = frameCount;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (frameT[mid] <= t) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /**
     * Index i such that at[i] <= t < at[i+1], clamped. Game time and aim belong to frameApplied, the moment the game
     * read its clock and the mouse, not to frameT, when the frame was done: with frameT a frame that took 10 ms (a
     * placed block, a new chunk) stood still for 10 ms in the replay and then jumped.
     */
    private int segment(long[] at, long t) {
        int lo = 0, hi = frameCount - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (at[mid] <= t) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    private double frac(int i, long t) {
        double span = frameApplied[i + 1] - frameApplied[i];
        if (span <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, (t - frameApplied[i]) / span));
    }

    /** Continuous game time (ticks completed + partial tick) at wall-clock time t. */
    double gameTimeAt(long t) {
        int i = segment(frameApplied, t);
        double f = frac(i, t);
        return frameG[i] + (frameG[i + 1] - frameG[i]) * f;
    }

    /** The recording time (ns, the frames' clock) when the game time first reached g ticks: the inverse of {@link #gameTimeAt}, clamped. */
    long timeAtGame(double g) {
        if (frameCount < 2 || g <= frameG[0]) {
            return frameT[0];
        }
        if (g >= frameG[frameCount - 1]) {
            return frameT[frameCount - 1];
        }
        // the first frame whose game time is past g; game time never goes back within a recording
        int lo = 0, hi = frameCount - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (frameG[mid] > g) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }
        int i = Math.max(0, lo - 1);
        double span = frameG[lo] - frameG[i];
        double f = span <= 0 ? 0 : (g - frameG[i]) / span;
        long t = frameApplied[i] + (long) ((frameApplied[lo] - frameApplied[i]) * f);
        return Math.max(frameT[0], t);
    }

    /**
     * Packets the live game had processed when it drew the frame at time t. The live loop processes
     * packets at the start of an iteration, i.e. roughly when the previous frame ended, so the cutoff
     * is the last recorded frame strictly before t.
     */
    long packetCutoff(long t) {
        int lo = 0, hi = frameCount - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (frameApplied[mid] <= t) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return frameApplied[lo];
    }

    /** Vignette brightness going into the live frame drawn at t: the value the previous frame ended with. */
    float vignetteAt(long t) {
        return frameVignette[segment(frameT, t - 1)];
    }

    /** Packets processed before tick n ran: those that arrived before it started. -1 if unknown. */
    long tickStartTime(int n) {
        Long t = tickStart.get(n);
        return t == null ? -1 : t;
    }

    /**
     * Puts every recorded particle and emitter back, unused. A replay run uses them up (matched or rebuilt),
     * so each restart (seeking back, starting a render) must refill them or the next run has no particles.
     */
    void resetParticles() {
        particles.clear();
        keysByTick.clear();
        for (ParticleState.Rec pr : allParticles) {
            String key = pr.tick + "|" + pr.cls;
            java.util.ArrayList<ParticleState.Rec> q = particles.get(key);
            if (q == null) {
                q = new java.util.ArrayList<ParticleState.Rec>();
                particles.put(key, q);
            }
            q.add(pr);
            java.util.HashSet<String> ks = keysByTick.get(pr.tick);
            if (ks == null) {
                ks = new java.util.HashSet<String>();
                keysByTick.put(pr.tick, ks);
            }
            ks.add(key);
        }
        for (java.util.List<int[]> l : emitters.values()) {
            for (int[] e : l) {
                e[2] = 0;
            }
        }
    }

    /** Removes and returns the recorded particles up to this tick that no replayed spawn claimed. */
    java.util.List<ParticleState.Rec> dueParticles(int upToTick) {
        java.util.List<ParticleState.Rec> out = new java.util.ArrayList<ParticleState.Rec>();
        java.util.Iterator<java.util.Map.Entry<Integer, java.util.HashSet<String>>> it =
                keysByTick.headMap(upToTick, true).entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<Integer, java.util.HashSet<String>> e = it.next();
            for (String key : e.getValue()) {
                java.util.ArrayList<ParticleState.Rec> q = particles.remove(key);
                if (q != null) {
                    out.addAll(q);
                }
            }
            it.remove();
        }
        return out;
    }

    /** The next recorded particle for this key, or null. */
    ParticleState.Rec takeParticle(int tick, String cls, double x, double y, double z, double maxDist) {
        java.util.ArrayList<ParticleState.Rec> q = particles.get(tick + "|" + cls);
        if (q == null) {
            return null;
        }
        int best = -1;
        double bestD = maxDist * maxDist;
        for (int i = 0; i < q.size(); i++) {
            ParticleState.Rec r = q.get(i);
            double d = (r.x - x) * (r.x - x) + (r.y - y) * (r.y - y) + (r.z - z) * (r.z - z);
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best < 0 ? null : q.remove(best);
    }

    /** -Dsubframe.smoothAim=true: the old look, the aim blended between two recorded frames. */
    static final boolean SMOOTH_AIM = Boolean.getBoolean("subframe.smoothAim");

    /** The last recorded frame at or before t: the aim stays as the player's screen showed it until their next frame. */
    private int shown(long t) {
        int i = segment(frameApplied, t);
        return i + 1 < frameCount && frameApplied[i + 1] <= t ? i + 1 : i;
    }

    /** From this gap between two frames on, the game stalled: the aim moves on through it, as the hand did. */
    private long stallNs;

    /** The aim at t: each frame's own, in between the mouse reports, and a straight way through a stall without any. */
    private float aimAt(long t, float[] ofFrame, float[] ofReport) {
        int i = shown(t);
        int j = AimPoints.at(aimT, aimCount, t);
        if (j >= 0 && aimT[j] > frameApplied[i]) {
            return ofReport[j];
        }
        if (i + 1 < frameCount) {
            long gap = frameApplied[i + 1] - frameApplied[i];
            boolean reports = j + 1 < aimCount && aimT[j + 1] < frameApplied[i + 1];
            if (!reports && gap >= stallNs && gap <= 250_000_000L) {
                return (float) (ofFrame[i] + (ofFrame[i + 1] - ofFrame[i]) * frac(i, t));
            }
        }
        return ofFrame[i];
    }

    float yawAt(long t) {
        if (!SMOOTH_AIM) {
            return aimAt(t, frameYaw, aimYaw);
        }
        int i = segment(frameApplied, t);
        return (float) (frameYaw[i] + (frameYaw[i + 1] - frameYaw[i]) * frac(i, t));
    }

    float pitchAt(long t) {
        if (!SMOOTH_AIM) {
            return aimAt(t, framePitch, aimPitch);
        }
        int i = segment(frameApplied, t);
        return (float) (framePitch[i] + (framePitch[i + 1] - framePitch[i]) * frac(i, t));
    }

    PlayerState stateAt(int tick) {
        java.util.Map.Entry<Integer, PlayerState> e = ticks.floorEntry(tick);
        return e == null ? null : e.getValue();
    }
}
