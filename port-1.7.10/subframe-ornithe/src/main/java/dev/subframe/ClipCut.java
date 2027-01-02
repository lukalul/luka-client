package dev.subframe;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Writes the In..Out part of a recording as a recording of its own, next to it. Like an instant-replay clip it keeps
 * every packet up to the end of the part (the world has to be rebuilt before the part starts) and the take records
 * (ticks, frames, particles, inputs) of the part only. The clock stays the recording's own, so the desktop and
 * microphone tracks are copied as they are and still line up.
 */
final class ClipCut {
    private ClipCut() {
    }

    /** Cuts {@code [inNs, outNs]} (from the recording start) out of {@code src}; returns the new file. */
    static File cut(File src, Recording rec, long inNs, long outNs) throws IOException {
        long tIn = rec.startTime() + inNs, tOut = rec.startTime() + outNs;
        int first = -1, last = -1;
        for (int k = 0; k < rec.frameCount; k++) {
            long t = rec.frameT[k];
            if (t >= tIn && first < 0) first = k;
            if (t <= tOut) last = k;
        }
        if (first < 0 || last <= first) throw new IOException("the part is too short");
        int inTick = (int) Math.floor(rec.frameG[first]);
        int outTick = (int) Math.floor(rec.frameG[last]) + 1;
        File out = freeName(src, inNs, outNs);
        File tmp = new File(out.getPath() + ".tmp");
        DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(src), 1 << 16), 1 << 16));
        DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(new FileOutputStream(tmp), 1 << 16), 1 << 16));
        try {
            try {
                if (in.readInt() != Recorder.MAGIC) throw new IOException("not a SubFrame recording");
                int version = in.readInt();
                if (version != Recorder.VERSION) throw new IOException("recording version " + version);
                o.writeInt(Recorder.MAGIC);
                o.writeInt(version);
                o.writeUTF(in.readUTF());
                o.writeUTF(in.readUTF());
                o.writeFloat(in.readFloat());
                o.writeInt(in.readInt());
                o.writeBoolean(in.readBoolean());
                o.writeLong(in.readLong());
                copy(in, o, inTick, outTick, tIn, tOut);
            } finally {
                o.close();
                in.close();
            }
            Recording.load(tmp); // throws when the result would not play
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
        copyAudio(src, out);
        return out;
    }

    private static void copy(DataInputStream in, DataOutputStream o, int inTick, int outTick, long tIn, long tOut)
            throws IOException {
        boolean started = false;
        try {
            while (true) {
                int len = in.readInt();
                if (len <= 0 || len > (64 << 20)) break;
                byte[] rec = new byte[len];
                in.readFully(rec);
                int type = rec[0];
                boolean keep;
                if (type == Recorder.REC_PACKET) {
                    keep = len >= 13 && intAt(rec, 9) <= outTick;
                } else if (type == Recorder.REC_LUKA) {
                    keep = len >= 9 && longAt(rec, 1) <= tOut; // states: the ones before the part still apply in it
                } else if (type == Recorder.REC_JOIN) {
                    keep = true;
                } else if (type == Recorder.REC_TICK || type == Recorder.REC_TICKSTART
                        || type == Recorder.REC_PARTICLE || type == Recorder.REC_EMITTER) {
                    int n = len >= 5 ? intAt(rec, 1) : Integer.MIN_VALUE;
                    if (!started && type == Recorder.REC_TICK && n >= inTick) started = true; // the take starts on a tick
                    keep = started && n >= inTick && n <= outTick;
                } else if (type == Recorder.REC_FRAME) {
                    keep = started && len >= 17 && longAt(rec, 1) <= tOut && Math.floor(doubleAt(rec, 9)) >= inTick;
                } else if (type == Recorder.REC_AIM) {
                    keep = false;
                    if (started && len >= 4 && (rec[1] & 0xFF) == 1) {
                        int n = (short) (((rec[2] & 0xFF) << 8) | (rec[3] & 0xFF));
                        if (n >= 0 && len >= 4 + n * 16) {
                            int kept = 0;
                            for (int i = 0; i < n; i++) {
                                long t = longAt(rec, 4 + i * 16);
                                if (t >= tIn && t <= tOut) {
                                    kept++;
                                }
                            }
                            if (kept > 0) {
                                // one record can straddle the edge: keep only the points in range
                                byte[] cut = new byte[4 + kept * 16];
                                cut[0] = rec[0];
                                cut[1] = rec[1];
                                cut[2] = (byte) (kept >> 8);
                                cut[3] = (byte) kept;
                                int k = 0;
                                for (int i = 0; i < n; i++) {
                                    long t = longAt(rec, 4 + i * 16);
                                    if (t >= tIn && t <= tOut) {
                                        System.arraycopy(rec, 4 + i * 16, cut, 4 + k * 16, 16);
                                        k++;
                                    }
                                }
                                o.writeInt(cut.length);
                                o.write(cut);
                            }
                        }
                    }
                    continue;
                } else if (type == Recorder.REC_PICTURE) {
                    keep = started && len >= 9 && longAt(rec, 1) >= tIn && longAt(rec, 1) <= tOut;
                } else if (type == Recorder.REC_INPUT) {
                    long t = len >= 9 ? longAt(rec, 1) : Long.MIN_VALUE;
                    keep = started && t >= tIn - 1_000_000_000L && t <= tOut;
                } else {
                    keep = true;
                }
                if (keep) {
                    o.writeInt(len);
                    o.write(rec);
                }
            }
        } catch (EOFException end) {
            // end of the recording
        } catch (java.util.zip.ZipException truncated) {
            // a recording that ends abruptly: what was read is kept
        }
    }

    /** The desktop and microphone tracks with their time stamp, copied to the new recording's name. */
    private static void copyAudio(File src, File out) {
        try {
            if (AudioTracks.load(src) == null) return;
            for (String t : AudioTracks.NAMES) {
                File f = AudioTracks.trackFile(src, t);
                if (f.isFile()) Files.copy(f.toPath(), SideFiles.toWrite(out, t + ".opus").toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            File side = AudioTracks.sidecar(src);
            if (side.isFile()) Files.copy(side.toPath(), SideFiles.toWrite(out, "audio").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            SubFrameMod.LOG.warn("Clip saved without its sound tracks: " + e);
        }
    }

    /** name-cut-0m12s-0m30s.sfr next to the recording (-2, -3 ... when taken). */
    private static File freeName(File src, long inNs, long outNs) {
        String base = src.getName().endsWith(".sfr") ? src.getName().substring(0, src.getName().length() - 4) : src.getName();
        String stem = base + "-cut-" + tag(inNs) + "-" + tag(outNs);
        File f = new File(src.getParentFile(), stem + ".sfr");
        for (int i = 2; f.exists(); i++) f = new File(src.getParentFile(), stem + "-" + i + ".sfr");
        return f;
    }

    private static String tag(long ns) {
        long s = ns / 1_000_000_000L;
        return (s / 60) + "m" + (s % 60 < 10 ? "0" : "") + (s % 60) + "s";
    }

    private static int intAt(byte[] b, int i) {
        return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    private static long longAt(byte[] b, int i) {
        return ((long) intAt(b, i) << 32) | (intAt(b, i + 4) & 0xFFFFFFFFL);
    }

    private static double doubleAt(byte[] b, int i) {
        return Double.longBitsToDouble(longAt(b, i));
    }
}
