package dev.subframe;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.zip.GZIPInputStream;

/**
 * Reads a recording's records quickly: another thread unpacks the file ahead, and a record is a piece of one buffer
 * instead of an array and streams of its own. A file that ends in the middle just ends.
 */
final class RecordStream extends InputStream {
    private static final byte[] END = new byte[0];
    private static final int BLOCK = 1 << 18;

    private final ArrayBlockingQueue<Object> blocks = new ArrayBlockingQueue<Object>(8);
    private final Thread worker;
    private volatile boolean closed;
    private boolean ended;
    /** Why reading stopped early, or null. */
    String broken;

    /** The record's bytes are {@code buf[off .. off + next())}, valid until the next call. */
    byte[] buf = new byte[BLOCK * 2];
    int off;
    private int pos, end;

    RecordStream(final File f) throws IOException {
        final InputStream in = new GZIPInputStream(new FileInputStream(f), 1 << 16);
        worker = new Thread(() -> {
            try {
                try {
                    while (!closed) {
                        byte[] b = new byte[BLOCK];
                        int n = 0, r;
                        try {
                            while (n < BLOCK && (r = in.read(b, n, BLOCK - n)) > 0) {
                                n += r;
                            }
                        } catch (IOException e) {
                            blocks.put(n == 0 ? END : java.util.Arrays.copyOf(b, n)); // what came out before it broke counts
                            blocks.put(e);
                            return;
                        }
                        blocks.put(n == BLOCK ? b : java.util.Arrays.copyOf(b, n));
                        if (n < BLOCK) {
                            blocks.put(new EOFException());
                            return;
                        }
                    }
                } finally {
                    in.close();
                }
            } catch (InterruptedException | IOException stopped) {
                // closed by the reader
            } catch (Throwable e) { // out of memory: the reader must not wait for blocks that never come
                try {
                    blocks.put(new IOException(e.toString()));
                } catch (InterruptedException stopped) {
                    // closed by the reader
                }
            }
        }, "SubFrame reader");
        worker.setDaemon(true);
        worker.start();
    }

    /** Makes {@code n} more bytes available from {@link #pos}; false at the end. */
    private boolean want(int n) throws IOException {
        while (end - pos < n) {
            if (ended) {
                return false;
            }
            Object o;
            try {
                o = blocks.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.io.InterruptedIOException();
            }
            if (o instanceof IOException) {
                ended = true;
                if (!(o instanceof EOFException)) {
                    broken = ((IOException) o).getMessage();
                }
                return false;
            }
            byte[] b = (byte[]) o;
            if (end + b.length > buf.length) {
                int left = end - pos;
                byte[] to = left + b.length > buf.length ? new byte[Math.max(buf.length * 2, left + b.length)] : buf;
                System.arraycopy(buf, pos, to, 0, left);
                buf = to;
                pos = 0;
                end = left;
            }
            System.arraycopy(b, 0, buf, end, b.length);
            end += b.length;
        }
        return true;
    }

    /** Goes to the next record and returns its length, or -1 at the end. */
    int next() throws IOException {
        if (!want(4)) {
            return -1;
        }
        int len = PacketFold.int32(buf, pos);
        if (len <= 0 || len > (64 << 20)) {
            broken = "a broken record (" + len + " bytes)";
            ended = true;
            pos = end;
            return -1;
        }
        if (!want(4 + len)) {
            return -1;
        }
        off = pos + 4;
        pos = off + len;
        return len;
    }

    int int32(int at) {
        return PacketFold.int32(buf, off + at);
    }

    long int64(int at) {
        return (long) int32(at) << 32 | int32(at + 4) & 0xFFFFFFFFL;
    }

    @Override
    public int read() throws IOException {
        return want(1) ? buf[pos++] & 255 : -1;
    }

    @Override
    public int read(byte[] to, int at, int n) throws IOException {
        if (n == 0) {
            return 0;
        }
        if (!want(1)) {
            return -1;
        }
        int k = Math.min(n, end - pos);
        System.arraycopy(buf, pos, to, at, k);
        pos += k;
        return k;
    }

    @Override
    public void close() {
        closed = true;
        worker.interrupt();
        blocks.clear();
        // the worker closes the file: a file that is still open cannot be renamed or deleted on Windows
        try {
            worker.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
