package dev.subframe;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Instant replay's rolling take (luka's Instant Replay card): the client-only records a take would hold (ticks, frames,
 * particles, emitters) are written all the time into short segment files under {@code subframe/.ring-<time>/}, about 10
 * seconds each, and segments older than the clip length are deleted. Saving a clip cuts the current segment and hands
 * the segments that cover the clip to the assembler, which copies them after the packet spool, the way a take is saved.
 *
 * Nothing grows in memory with play time: records go straight to the writers' threads and to disk, and the number of
 * segments is bounded by the clip length. A segment in use by a clip being saved is not deleted until that clip is done.
 */
final class InstantRing {
    /** Ticks per segment (10 s at 20 ticks per second). */
    static final int SEG_TICKS = 200;

    static final class Segment {
        final File file;
        final int firstTick;
        volatile int lastTick;
        final RecordWriter writer;
        int pins;
        boolean dropped;

        Segment(File file, int firstTick) throws IOException {
            this.file = file;
            this.firstTick = firstTick;
            this.lastTick = firstTick;
            this.writer = new RecordWriter(file);
        }
    }

    private static final ExecutorService CLEANER = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "SubFrame-Ring");
            t.setDaemon(true);
            return t;
        }
    });

    private final File folder;
    private final ArrayDeque<Segment> segments = new ArrayDeque<Segment>();
    private final int startTick;
    private Segment current;
    private int counter;
    private boolean closed;

    InstantRing(File dir, String stamp, int tick) throws IOException {
        folder = new File(dir, ".ring-" + stamp);
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("could not make " + folder);
        }
        SideFiles.hide(folder);
        startTick = tick;
        open(tick);
    }

    /** The first tick this ring has records for (a clip cannot reach back further). */
    int startTick() {
        return startTick;
    }

    private void open(int tick) throws IOException {
        current = new Segment(new File(folder, "seg-" + (counter++) + ".tmp"), tick);
        segments.addLast(current);
    }

    /** A record from the game or network thread. Frames and particles may be dropped when the disk falls far behind. */
    synchronized void add(byte[] record, boolean droppable) {
        if (closed || current == null) {
            return;
        }
        if (droppable) {
            current.writer.addDroppable(record);
        } else {
            current.writer.add(record);
        }
    }

    /** End of client tick n: starts a new segment every SEG_TICKS and drops the ones older than keepTicks. */
    synchronized void tick(int n, int keepTicks) {
        if (closed || current == null) {
            return;
        }
        current.lastTick = n;
        if (n - current.firstTick >= SEG_TICKS) {
            roll(n);
        }
        int oldest = n - keepTicks - SEG_TICKS;
        while (segments.size() > 1) {
            Segment s = segments.peekFirst();
            if (s.lastTick >= oldest || s.pins > 0) {
                break;
            }
            segments.removeFirst();
            dispose(s);
        }
    }

    private void roll(int n) {
        final Segment old = current;
        try {
            open(n);
        } catch (IOException e) {
            SubFrameMod.LOG.error("Instant replay: could not start a new segment", e);
            current = old; // keep writing into the old one
            return;
        }
        CLEANER.execute(new Runnable() {
            public void run() {
                old.writer.close();
            }
        });
    }

    private void dispose(final Segment s) {
        s.dropped = true;
        CLEANER.execute(new Runnable() {
            public void run() {
                s.writer.close();
                if (!s.file.delete()) {
                    s.file.deleteOnExit();
                }
            }
        });
    }

    /**
     * Saving a clip from {@code fromTick} on: closes the current segment (a new one takes over), pins and returns the
     * segments that reach into the clip, oldest first. Call {@link #release} when they have been copied.
     */
    synchronized List<Segment> cut(int fromTick, int nowTick) {
        List<Segment> out = new ArrayList<Segment>();
        if (closed) {
            return out;
        }
        current.lastTick = nowTick;
        roll(nowTick + 1);
        for (Segment s : segments) {
            if (s != current && s.lastTick >= fromTick) {
                s.pins++;
                out.add(s);
            }
        }
        return out;
    }

    /** The clip that used these segments is saved: they may be deleted again once they are old. */
    synchronized void release(List<Segment> used) {
        for (Segment s : used) {
            s.pins--;
            if (s.pins <= 0 && s.dropped) {
                dispose(s);
            }
        }
    }

    /** Leaving the world or turning instant replay off: everything is deleted. */
    synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        final List<Segment> free = new ArrayList<Segment>();
        for (Segment s : segments) {
            s.dropped = true; // a pinned one is deleted by release() once its clip is saved
            if (s.pins <= 0) {
                free.add(s);
            } else {
                final Segment pinned = s;
                CLEANER.execute(new Runnable() {
                    public void run() {
                        pinned.writer.close();
                    }
                });
            }
        }
        segments.clear();
        current = null;
        CLEANER.execute(new Runnable() {
            public void run() {
                for (Segment s : free) {
                    s.writer.close();
                    if (!s.file.delete()) {
                        s.file.deleteOnExit();
                    }
                }
                deleteIfEmpty(folder);
            }
        });
    }

    private static void deleteIfEmpty(File f) {
        String[] left = f.list();
        if (left == null || left.length == 0) {
            f.delete();
        }
    }

    /** Leftover ring folders of a game that did not close cleanly. */
    static void cleanOld(File dir) {
        File[] old = dir.listFiles();
        if (old == null) {
            return;
        }
        for (File f : old) {
            if (f.isDirectory() && f.getName().startsWith(".ring-")) {
                File[] kids = f.listFiles();
                if (kids != null) {
                    for (File k : kids) {
                        k.delete();
                    }
                }
                f.delete();
            }
        }
    }
}
