package dev.customcolors.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Plays an animation that is too big to be kept in memory: a thread of its own reads the strip from the pack over and
 * over, one picture ahead of what is shown, and works out the pictures in between when the pack asks for it. Costs a few
 * pictures of memory however long the animation is, and rests while nobody takes its pictures.
 */
public final class FrameStream implements Runnable {
    private static final int AHEAD = 3;
    private static final int MOST_ERRORS = 5;

    /** Opens the strip at its start. */
    public interface Source {
        InputStream open() throws IOException;
    }

    /** One whole picture, ready to be sent, and how many ticks it stays. */
    public static final class Picture {
        public final IntBuffer pixels;
        public int ticks;
        /** Its place in the animation: the picture of the strip, and how far on the way to the next one (0 to 255). */
        public int frame;
        public int part;

        Picture(int size) {
            pixels = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        }
    }

    public final int width;
    public final int height;
    private final Source source;
    private final int ticks;
    private final boolean smooth;
    private final ArrayBlockingQueue<Picture> ready = new ArrayBlockingQueue<Picture>(AHEAD);
    private final ArrayBlockingQueue<Picture> free = new ArrayBlockingQueue<Picture>(AHEAD);
    private volatile Thread thread;
    private volatile boolean stopped;
    private volatile boolean late;
    private volatile Throwable error;

    // only the reading thread
    private RowReader strip;
    private int frameHeight;
    private int count;
    private int next;
    private int[] rows;

    public FrameStream(Source source, int width, int height, int ticks, boolean smooth) {
        this.source = source;
        this.width = width;
        this.height = height;
        this.ticks = ticks;
        this.smooth = smooth && ticks > 1;
    }

    public void start() {
        Thread t = new Thread(this, "customcolors sky animation");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        thread = t;
        t.start();
    }

    public void stop() {
        stopped = true;
        Thread t = thread;
        if (t != null) {
            t.interrupt();
        }
    }

    /** The next picture, or null while it is not ready: then the one on screen stays, and the thread leaves out blends to catch up. */
    public Picture take() {
        Picture p = ready.poll();
        if (p == null) {
            late = true;
        }
        return p;
    }

    /** Hands a picture back once it has been sent. */
    public void give(Picture p) {
        free.offer(p);
    }

    /** Why the animation ended by itself, or null. */
    public Throwable error() {
        return error;
    }

    @Override
    public void run() {
        int errors = 0;
        try {
            while (!stopped) {
                try {
                    play();
                } catch (IOException e) {
                    // the pack may be closed and opened again by a reload
                    if (stopped || ++errors >= MOST_ERRORS) {
                        throw e;
                    }
                    Thread.sleep(1000L);
                }
            }
        } catch (InterruptedException e) {
            // stopped
        } catch (Throwable t) {
            if (!stopped) {
                error = t;
            }
        } finally {
            close();
        }
    }

    private void play() throws IOException, InterruptedException {
        close();
        int size = width * height;
        int[] now = new int[size];
        int[] then = new int[size];
        int[] mix = smooth ? new int[size] : null;
        int number = read(now);
        for (int i = ready.size() + free.size(); i < AHEAD; i++) {
            free.offer(new Picture(size));
        }
        while (!stopped) {
            int after = read(then);
            boolean hurry = late;
            late = false;
            int parts = smooth && !hurry ? ticks : 1;
            for (int k = 0; k < parts; k++) {
                Picture p = free.take();
                int part = k * 256 / parts;
                int[] from = now;
                if (part > 0) {
                    blend(now, then, part, mix);
                    from = mix;
                }
                p.pixels.clear();
                p.pixels.put(from);
                p.pixels.flip();
                p.ticks = parts == 1 ? ticks : 1;
                p.frame = number;
                p.part = part;
                ready.put(p);
            }
            int[] swap = now;
            now = then;
            then = swap;
            number = after;
        }
    }

    /** Reads the next picture of the strip, from the start again after the last; returns its number. */
    private int read(int[] out) throws IOException {
        if (strip == null || next >= count) {
            close();
            InputStream in = source.open();
            try {
                strip = new RowReader(in);
            } catch (IOException e) {
                in.close();
                throw e;
            }
            frameHeight = Math.max(1, (int) Math.round((double) strip.width * height / width));
            count = strip.height / frameHeight;
            if (count < 1) {
                count = 1;
                frameHeight = strip.height;
            }
            next = 0;
        }
        if (strip.width == width && frameHeight == height) {
            strip.read(out, height);
        } else {
            if (rows == null || rows.length != strip.width * frameHeight) {
                rows = new int[strip.width * frameHeight];
            }
            strip.read(rows, frameHeight);
            System.arraycopy(FrameCutter.fit(rows, strip.width, 0, strip.width, frameHeight, width, height), 0, out, 0, out.length);
        }
        if (strip.failed() != null) {
            throw strip.failed();
        }
        return next++;
    }

    /** {@code part} of 256 on the way from one picture to the other. */
    static void blend(int[] a, int[] b, int part, int[] out) {
        int rest = 256 - part;
        for (int i = 0; i < out.length; i++) {
            int p = a[i];
            int q = b[i];
            out[i] = p == q ? p : ((p & 0xFF00FF) * rest + (q & 0xFF00FF) * part >>> 8) & 0xFF00FF
                    | (p >>> 8 & 0xFF00FF) * rest + (q >>> 8 & 0xFF00FF) * part & 0xFF00FF00;
        }
    }

    private void close() {
        if (strip != null) {
            strip.close();
            strip = null;
        }
    }
}
