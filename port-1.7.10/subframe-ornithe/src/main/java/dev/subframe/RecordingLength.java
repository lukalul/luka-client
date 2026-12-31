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

    /** Lengths found in earlier games ({@code data/lengths.txt}: name, size, time and seconds between tabs): reading 70 recordings took a minute. */
    private static File kept;

    private static void readKept(File folder) {
        kept = new File(new File(folder, SideFiles.FOLDER), "lengths.txt");
        if (!kept.isFile()) {
            return;
        }
        try {
            java.util.List<String> lines = java.nio.file.Files.readAllLines(kept.toPath(), java.nio.charset.StandardCharsets.UTF_8);
            for (String l : lines) {
                String[] p = l.split("\t");
                if (p.length == 4) {
                    KNOWN.put(new File(folder, p[0]).getAbsolutePath() + "|" + p[1] + "|" + p[2], Double.parseDouble(p[3]));
                }
            }
            if (lines.size() > 5000) {
                kept.delete(); // mostly recordings that are gone; it fills again
            }
        } catch (Exception e) {
            SubFrameMod.LOG.warn("Could not read " + kept + ": " + e);
        }
    }

    private static void keep(File f, double seconds) {
        try {
            if (!f.getAbsoluteFile().getParentFile().equals(kept.getParentFile().getParentFile())) {
                return;
            }
            kept.getParentFile().mkdirs();
            java.nio.file.Files.write(kept.toPath(), (f.getName() + "\t" + f.length() + "\t" + f.lastModified() + "\t" + seconds + "\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Exception e) {
            // read again next time
        }
    }

    /** The length in seconds, -1 for a file that cannot be read, null while it is not known yet. */
    static Double of(final File f) {
        final String key = key(f);
        synchronized (KNOWN) {
            if (kept == null) {
                readKept(f.getAbsoluteFile().getParentFile());
            }
            Double s = KNOWN.get(key);
            if (s != null || !ASKED.add(key)) {
                return s;
            }
        }
        WORKER.execute(() -> {
            double s = -1;
            try {
                s = read(f);
                keep(f, s);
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
        return read(f, null);
    }

    /** The length; the timeline pictures by their time from the start too, when {@code pictures} is given. */
    static double read(File f, java.util.TreeMap<Long, byte[]> pictures) throws IOException {
        try (RecordStream records = new RecordStream(f)) {
            DataInputStream in = new DataInputStream(records);
            if (in.readInt() != Recorder.MAGIC || in.readInt() != Recorder.VERSION) {
                throw new IOException("not a recording of this version");
            }
            in.readUTF();
            in.readUTF();
            in.readFully(new byte[4 + 4 + 1 + 8]);
            long first = 0, last = 0;
            java.util.TreeMap<Long, byte[]> found = new java.util.TreeMap<Long, byte[]>();
            int frames = 0, len;
            while ((len = records.next()) >= 0) {
                int type = records.buf[records.off];
                if (len <= 9) {
                    continue;
                }
                if (type == Recorder.REC_PICTURE && pictures != null) {
                    found.put(records.int64(1), java.util.Arrays.copyOfRange(records.buf, records.off + 9, records.off + len));
                } else if (type == Recorder.REC_FRAME) {
                    last = records.int64(1);
                    if (frames++ == 0) {
                        first = last;
                    }
                }
            }
            if (frames < 2) {
                throw new IOException("no frames in it");
            }
            if (pictures != null) {
                for (java.util.Map.Entry<Long, byte[]> p : found.entrySet()) {
                    pictures.put(p.getKey() - first, p.getValue());
                }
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
