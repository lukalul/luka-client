package dev.subframe;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/** How long a recording is, read by skipping from frame to frame, one file after another on one thread. */
final class RecordingLength {
    /** Seconds, or -1 when the file cannot be read; no entry while it is still being read. */
    private static final Map<String, Double> KNOWN = new HashMap<String, Double>();
    private static final java.util.Set<String> ASKED = new java.util.HashSet<String>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "luka-recording-length");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private RecordingLength() {
    }

    private static String key(File f) {
        return f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
    }

    /** The length in seconds, -1 for a file that cannot be read, null while it is not known yet. */
    static Double of(final File f) {
        final String key = key(f);
        synchronized (KNOWN) {
            Double s = KNOWN.get(key);
            if (s != null || !ASKED.add(key)) {
                return s;
            }
        }
        WORKER.execute(() -> {
            double s = -1;
            try {
                s = read(f);
            } catch (Throwable e) {
                SubFrameMod.LOG.warn("Could not read the length of " + f.getName() + ": " + e);
            }
            synchronized (KNOWN) {
                KNOWN.put(key, s);
            }
        });
        return null;
    }

    static double read(File f) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(f), 1 << 16), 1 << 16))) {
            if (in.readInt() != Recorder.MAGIC || in.readInt() != Recorder.VERSION) {
                throw new IOException("not a recording of this version");
            }
            in.readUTF();
            in.readUTF();
            skip(in, 4 + 4 + 1 + 8);
            long first = 0, last = 0;
            int frames = 0;
            try {
                while (true) {
                    int len = in.readInt();
                    if (len <= 0 || len > (64 << 20)) {
                        break;
                    }
                    int rest = len - 1;
                    if (in.readByte() == Recorder.REC_FRAME && rest >= 8) {
                        last = in.readLong();
                        if (frames++ == 0) {
                            first = last;
                        }
                        rest -= 8;
                    }
                    skip(in, rest);
                }
            } catch (EOFException end) {
                // a take that was cut off: everything up to here counts
            }
            if (frames < 2) {
                throw new IOException("no frames in it");
            }
            return (last - first) / 1e9;
        }
    }

    private static void skip(DataInputStream in, int n) throws IOException {
        while (n > 0) {
            int k = in.skipBytes(n);
            if (k <= 0) {
                in.readByte();
                k = 1;
            }
            n -= k;
        }
    }
}
