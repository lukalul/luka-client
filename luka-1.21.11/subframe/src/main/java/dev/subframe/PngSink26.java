package dev.subframe;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import javax.imageio.ImageIO;

/** Writes each finished frame as frames/000000.png ... from its own thread (no ffmpeg needed). */
final class PngSink26 implements FrameOut {
    private static final byte[] END = new byte[0];
    private final File dir;
    private final int w, h;
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(4);
    private final Thread writer;
    private volatile IOException failure;
    private int written;

    PngSink26(File dir, int w, int h) throws IOException {
        this.dir = dir;
        this.w = w;
        this.h = h;
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot make " + dir);
        }
        writer = new Thread(() -> {
            try {
                while (true) {
                    byte[] rgb = queue.take();
                    if (rgb == END) {
                        break;
                    }
                    if (failure != null) {
                        continue;
                    }
                    try {
                        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR);
                        byte[] px = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
                        for (int i = 0; i < px.length; i += 3) {
                            px[i] = rgb[i + 2];
                            px[i + 1] = rgb[i + 1];
                            px[i + 2] = rgb[i];
                        }
                        ImageIO.write(img, "png", new File(dir, String.format("%06d.png", written++)));
                    } catch (IOException e) {
                        failure = e;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "SubFrame-png");
        writer.setDaemon(true);
        writer.start();
    }

    @Override
    public void write(byte[] rgb) throws IOException, InterruptedException {
        if (failure != null) {
            throw failure;
        }
        queue.put(rgb);
    }

    @Override
    public int close() {
        try {
            queue.put(END);
            writer.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
        return failure == null ? 0 : -1;
    }

    @Override
    public void abort() {
        writer.interrupt();
    }
}
