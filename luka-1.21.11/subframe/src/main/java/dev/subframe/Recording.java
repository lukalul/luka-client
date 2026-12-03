package dev.subframe;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

/**
 * A recording loaded into memory. {@link #pre} holds what the world needs before the take (login result, configuration and
 * play packets, in order). The take is a list of frames; frame k carries the packets and client ticks that the live game
 * handled since frame k-1 ({@link #events} from {@code evEnd[k-1]} to {@code evEnd[k]}), then its own time, partial tick
 * and camera.
 */
final class Recording {
    static final class Ev {
        final byte type;
        final byte[] data;
        /** For ticks: the tick number counted from the start of the take (1 = the first tick). */
        final int tick;

        Ev(byte type, byte[] data, int tick) {
            this.type = type;
            this.data = data;
            this.tick = tick;
        }
    }

    final File file;
    String gameVersion = "", playerName = "", playerId = "";
    final List<byte[]> pre = new ArrayList<>();
    final List<Ev> events = new ArrayList<>();
    List<String> schema = new ArrayList<>();
    byte[] startState = new byte[0];
    int fov = 70, cameraType;

    int frames;
    long[] t = new long[0];
    float[] partial = new float[0], yaw = new float[0], pitch = new float[0];
    byte[] cam = new byte[0];
    boolean[] hideGui = new boolean[0];
    /** Game time of each frame: ticks run in the take so far + partial tick. */
    double[] g = new double[0];
    /** Index into {@link #events} just past frame k's events. */
    int[] evEnd = new int[0];
    int ticks;
    /** Effects of the own block breaking in the take. */
    int clientEffects;

    private Recording(File file) {
        this.file = file;
    }

    static Recording load(File f) throws IOException {
        Recording r = new Recording(f);
        List<byte[]> all = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(f), 1 << 16), 1 << 16))) {
            if (in.readInt() != Recorder.MAGIC) {
                throw new IOException("Not a SubFrame 26.x recording (1.8.9 and 1.7.10 recordings play in those versions)");
            }
            int version = in.readInt();
            if (version > Recorder.VERSION) {
                throw new IOException("Made by a newer SubFrame (format " + version + ")");
            }
            r.gameVersion = in.readUTF();
            r.playerName = in.readUTF();
            r.playerId = in.readUTF();
            try {
                while (true) {
                    int len = in.readInt();
                    if (len <= 0 || len > (256 << 20)) {
                        break;
                    }
                    byte[] rec = new byte[len];
                    in.readFully(rec);
                    all.add(rec);
                }
            } catch (EOFException end) {
                // normal end
            } catch (ZipException cut) {
                SubFrameMod.LOG.warn("Recording ends abruptly: " + cut.getMessage());
            }
        }
        int takeStart = -1;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i)[0] == Recorder.TAKE_START) {
                takeStart = i;
                break;
            }
        }
        if (takeStart < 0) {
            throw new IOException("The recording has no take");
        }
        for (int i = 0; i < takeStart; i++) {
            byte type = all.get(i)[0];
            if (type == Recorder.LOGIN || type == Recorder.CONFIG || type == Recorder.PLAY) {
                r.pre.add(all.get(i));
            }
        }
        DataInputStream st = body(all.get(takeStart));
        st.readLong();
        int n = st.readInt();
        for (int i = 0; i < n; i++) {
            r.schema.add(st.readUTF());
        }
        r.startState = st.readAllBytes();
        try {
            DataInputStream tail = new DataInputStream(new ByteArrayInputStream(r.startState));
            int k = tail.readUnsignedShort();
            tail.skipNBytes(k * 10L);
            r.fov = tail.readInt();
            r.cameraType = tail.readByte();
        } catch (IOException ignored) {
        }
        int cap = 1024;
        r.t = new long[cap];
        r.partial = new float[cap];
        r.yaw = new float[cap];
        r.pitch = new float[cap];
        r.cam = new byte[cap];
        r.hideGui = new boolean[cap];
        r.g = new double[cap];
        r.evEnd = new int[cap];
        for (int i = takeStart + 1; i < all.size(); i++) {
            byte[] rec = all.get(i);
            byte type = rec[0];
            if (type == Recorder.TAKE_END) {
                break;
            }
            if (type == Recorder.CLIENT_FX) {
                r.clientEffects++;
            }
            if (type == Recorder.PLAY || type == Recorder.CONFIG || type == Recorder.CLIENT_FX || type == Recorder.LUKA || type == Recorder.INPUT) {
                r.events.add(new Ev(type, Arrays.copyOfRange(rec, 1, rec.length), 0));
            } else if (type == Recorder.TICK) {
                r.ticks++;
                r.events.add(new Ev(type, Arrays.copyOfRange(rec, 1, rec.length), r.ticks));
            } else if (type == Recorder.FRAME) {
                if (r.frames == r.t.length) {
                    r.grow();
                }
                DataInputStream d = body(rec);
                int k = r.frames++;
                r.t[k] = d.readLong();
                r.partial[k] = d.readFloat();
                r.yaw[k] = d.readFloat();
                r.pitch[k] = d.readFloat();
                r.cam[k] = d.readByte();
                r.hideGui[k] = d.readBoolean();
                r.g[k] = r.ticks + r.partial[k];
                r.evEnd[k] = r.events.size();
            }
        }
        if (r.frames < 2) {
            throw new IOException("The recording has no frames");
        }
        // events after the last frame were never shown
        while (r.events.size() > r.evEnd[r.frames - 1]) {
            Ev last = r.events.remove(r.events.size() - 1);
            if (last.type == Recorder.TICK) {
                r.ticks--;
            }
        }
        return r;
    }

    private void grow() {
        int n = t.length * 2;
        t = Arrays.copyOf(t, n);
        partial = Arrays.copyOf(partial, n);
        yaw = Arrays.copyOf(yaw, n);
        pitch = Arrays.copyOf(pitch, n);
        cam = Arrays.copyOf(cam, n);
        hideGui = Arrays.copyOf(hideGui, n);
        g = Arrays.copyOf(g, n);
        evEnd = Arrays.copyOf(evEnd, n);
    }

    private static DataInputStream body(byte[] rec) {
        return new DataInputStream(new ByteArrayInputStream(rec, 1, rec.length - 1));
    }

    long start() {
        return t[0];
    }

    long end() {
        return t[frames - 1];
    }

    double seconds() {
        return (end() - start()) / 1e9;
    }

    /** Frame k with t[k-1] < time <= t[k] (1 for anything at or before the first frame). */
    int segment(long time) {
        int lo = 1, hi = frames - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (t[mid] < time) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    private double frac(int k, long time) {
        double span = t[k] - t[k - 1];
        return span <= 0 ? 1 : Math.max(0, Math.min(1, (time - t[k - 1]) / span));
    }

    double gameTimeAt(long time) {
        if (time <= t[0]) return g[0];
        int k = segment(time);
        return g[k - 1] + (g[k] - g[k - 1]) * frac(k, time);
    }

    float yawAt(long time) {
        if (time <= t[0]) return yaw[0];
        int k = segment(time);
        float a = yaw[k - 1], b = yaw[k];
        return (float) (a + (b - a) * frac(k, time)); // the player's yaw is not wrapped, so a turn interpolates as is
    }

    float pitchAt(long time) {
        if (time <= t[0]) return pitch[0];
        int k = segment(time);
        return (float) (pitch[k - 1] + (pitch[k] - pitch[k - 1]) * frac(k, time));
    }

    /** The frame whose settings (camera type, hidden GUI) hold at this time. */
    int frameAt(long time) {
        return time <= t[0] ? 0 : segment(time);
    }
}
