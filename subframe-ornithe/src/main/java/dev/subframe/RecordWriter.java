package dev.subframe;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

/** Writes length-prefixed records to a gzip file on its own thread, so game and network threads never block on disk. */
final class RecordWriter {
    private static final Object END = new Object();

    private final LinkedBlockingQueue<Object> queue = new LinkedBlockingQueue<Object>();
    private final DataOutputStream out;
    private final Thread thread;
    private volatile Exception failure;

    RecordWriter(File file) throws IOException {
        out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(new FileOutputStream(file), 1 << 16, true), 1 << 16));
        thread = new Thread(new Runnable() {
            public void run() {
                try {
                    while (true) {
                        Object o = queue.take();
                        if (o == END) {
                            break;
                        }
                        if (o instanceof CountDownLatch) {
                            out.flush();
                            ((CountDownLatch) o).countDown();
                            continue;
                        }
                        byte[] rec = (byte[]) o;
                        out.writeInt(rec.length);
                        out.write(rec);
                        if (queue.isEmpty()) {
                            out.flush();
                        }
                    }
                } catch (Exception e) {
                    failure = e;
                    SubFrameMod.LOG.error("Recording writer failed", e);
                    drain();
                } finally {
                    try {
                        out.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }, "SubFrame-Writer");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Records waiting for the disk, at most, before droppable ones (frames, particles) are left out. A slow disk at very high
     * FPS must never fill the heap ("Java heap space"); ticks and packets are always kept. About 200 bytes per frame record,
     * so the cap is roughly 20 MB.
     */
    private static final int DROP_ABOVE = 100_000;
    private volatile int dropped;

    /** After a write error (disk full, drive gone): nothing may pile up in memory, and nobody may wait for it. */
    private void drain() {
        Object o;
        while ((o = queue.poll()) != null) {
            if (o instanceof CountDownLatch) {
                ((CountDownLatch) o).countDown();
            }
        }
    }

    /** Why nothing is written any more, or null. */
    Exception failure() {
        return failure;
    }

    void add(byte[] record) {
        if (failure == null) {
            queue.add(record);
        }
    }

    /** Like {@link #add}, but left out while the queue is longer than {@link #DROP_ABOVE}. */
    void addDroppable(byte[] record) {
        if (failure != null) {
            return;
        }
        if (queue.size() > DROP_ABOVE) {
            if (dropped++ == 0) {
                SubFrameMod.LOG.warn("SubFrame: the disk is behind, leaving out some frame and particle records");
            }
            return;
        }
        queue.add(record);
    }

    int dropped() {
        return dropped;
    }

    /** Blocks until everything added so far is flushed to disk, so the file can be read while still open. */
    void flushAndWait() {
        CountDownLatch latch = new CountDownLatch(1);
        queue.add(latch);
        if (failure != null) {
            drain();
        }
        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void close() {
        queue.add(END);
        try {
            thread.join(15000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
