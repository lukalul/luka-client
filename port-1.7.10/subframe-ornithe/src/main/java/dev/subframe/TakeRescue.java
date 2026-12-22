package dev.subframe;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPOutputStream;

/**
 * Puts a take together into its .sfr file, now or at the next start. While a take runs, three hidden files hold all of
 * it: the packets since the join (.spool-*), the take (.take-*.tmp) and this header (.take-*.info). When the game ends in
 * the middle, or the disk was full while saving, they stay, and the next start makes the recording from them.
 */
final class TakeRescue {
    private static final int MAX_TRIES = 3;
    /** A file written to in the last seconds belongs to a game that is still recording. */
    private static final long BUSY_MS = 10_000L;

    String playerName = "", playerId = "";
    float fov;
    int renderDistance;
    boolean viewBobbing;
    long seed;
    int startTick;
    File out, take, spool;

    static File infoFile(File take) {
        return new File(take.getPath().replaceAll("\\.tmp$", "") + ".info");
    }

    void writeInfo() throws IOException {
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream(infoFile(take)))) {
            o.writeInt(Recorder.MAGIC);
            o.writeInt(Recorder.VERSION);
            o.writeUTF(playerName);
            o.writeUTF(playerId);
            o.writeFloat(fov);
            o.writeInt(renderDistance);
            o.writeBoolean(viewBobbing);
            o.writeLong(seed);
            o.writeInt(startTick);
            o.writeUTF(out.getName());
            o.writeUTF(spool.getName());
        }
    }

    /** Writes the recording under another name first, so a failed save never leaves half a recording in the list. */
    void assemble() throws IOException {
        File part = new File(out.getParentFile(), "." + out.getName() + ".tmp");
        try {
            try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                    new GZIPOutputStream(new FileOutputStream(part), 1 << 16), 1 << 16))) {
                o.writeInt(Recorder.MAGIC);
                o.writeInt(Recorder.VERSION);
                o.writeUTF(playerName);
                o.writeUTF(playerId);
                o.writeFloat(fov);
                o.writeInt(renderDistance);
                o.writeBoolean(viewBobbing);
                o.writeLong(seed);
                Recorder.copySpool(spool, o, startTick);
                Recorder.copyRecords(take, o);
            }
            Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            part.delete();
        }
    }

    /** The take is saved: its hidden files go (the spool stays for the next take of this connection). */
    void done() {
        take.delete();
        infoFile(take).delete();
    }

    private static TakeRescue read(File info) throws IOException {
        TakeRescue r = new TakeRescue();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(info)))) {
            if (in.readInt() != Recorder.MAGIC || in.readInt() != Recorder.VERSION) {
                throw new IOException("made by another version");
            }
            r.playerName = in.readUTF();
            r.playerId = in.readUTF();
            r.fov = in.readFloat();
            r.renderDistance = in.readInt();
            r.viewBobbing = in.readBoolean();
            r.seed = in.readLong();
            r.startTick = in.readInt();
            File dir = info.getParentFile();
            r.out = new File(dir, new File(in.readUTF()).getName());
            r.spool = new File(dir, new File(in.readUTF()).getName());
            r.take = new File(info.getPath().replaceAll("\\.info$", "") + ".tmp");
        }
        return r;
    }

    private static boolean busy(File f) {
        return System.currentTimeMillis() - f.lastModified() < BUSY_MS;
    }

    /** At the start of the game: saves takes that were cut off, then deletes what no running game uses. */
    static void atStart(final File dir) {
        final File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        Thread t = new Thread("SubFrame-Rescue") {
            @Override
            public void run() {
                java.util.Set<String> keep = new java.util.HashSet<String>();
                for (File info : files) {
                    if (info.getName().startsWith(".take-") && info.getName().endsWith(".info")) {
                        rescue(info, keep);
                    }
                }
                for (File f : files) {
                    String n = f.getName();
                    if (n.startsWith(".") && n.endsWith(".tmp") && f.isFile() && !keep.contains(n) && !busy(f)) {
                        f.delete();
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private static void rescue(File info, java.util.Set<String> keep) {
        TakeRescue r;
        try {
            r = read(info);
        } catch (IOException e) {
            SubFrameMod.LOG.warn("Could not read " + info.getName() + ": " + e);
            info.delete();
            return;
        }
        if (busy(r.take) || busy(r.spool)) {
            keep.add(r.take.getName());
            keep.add(r.spool.getName());
            return;
        }
        if (!r.take.isFile() || !r.spool.isFile()) {
            info.delete();
            return;
        }
        try {
            if (!r.out.exists()) {
                r.assemble();
            }
            Recording made = Recording.load(r.out); // throws when nothing of it would play
            SubFrameMod.LOG.info(String.format(java.util.Locale.ROOT, "Saved %s (%.0f s) from a game that ended while recording",
                    r.out.getName(), (made.endTime() - made.startTime()) / 1e9));
            r.done();
        } catch (Throwable e) {
            r.out.delete();
            int tries = tries(info);
            SubFrameMod.LOG.warn("Could not save " + r.out.getName() + " from its parts (try " + tries + " of " + MAX_TRIES + "): " + e);
            if (tries >= MAX_TRIES) {
                r.done();
            } else {
                keep.add(r.take.getName());
                keep.add(r.spool.getName());
            }
        }
    }

    /** One more byte at the end of the header file for every failed try. */
    private static int tries(File info) {
        try {
            Files.write(info.toPath(), new byte[1], StandardOpenOption.APPEND);
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(info)))) {
                in.readInt();
                in.readInt();
                in.readUTF();
                in.readUTF();
                in.skipBytes(4 + 4 + 1 + 8 + 4);
                in.readUTF();
                in.readUTF();
                int n = 0;
                while (in.read() >= 0) {
                    n++;
                }
                return n;
            }
        } catch (IOException e) {
            return 1;
        }
    }
}
