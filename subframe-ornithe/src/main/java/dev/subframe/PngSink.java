package dev.subframe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Writes every frame as frames/000001.png, 000002.png ... so any other tool (ffmpeg, Blender, Smoothie,
 * After Effects) can blend or edit them. PNG encoding runs on a worker thread so the game keeps rendering.
 * Studio picture strips are written as JPEG instead (000001.jpg ...): about a sixth of the size.
 */
final class PngSink implements FrameSink {
    private static final byte[] END = new byte[0];

    private final File dir;
    private final int w, h;
    private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<byte[]>(8);
    private final Thread worker;
    private int index;
    private long lastHash;
    private int lastGlError;
    private final boolean jpg;
    private volatile IOException failure;

    PngSink(File dir, int w, int h, int fps, boolean jpg) throws IOException {
        this.dir = dir;
        this.w = w;
        this.h = h;
        this.jpg = jpg;
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        if (jpg) {
            worker = writer();
            return;
        }
        PrintWriter pw = new PrintWriter(new File(dir, "README.txt"), "UTF-8");
        pw.println("SubFrame frame sequence: " + w + "x" + h + " at " + fps + " fps, numbered from 000001.png.");
        pw.println();
        pw.println("Turn it into a video at the same speed:");
        // BT.709 conversion and tags, so players show the colours as the game drew them (see Encoders.colorFilter)
        String color = " -colorspace bt709 -color_primaries bt709 -color_trc bt709 -color_range tv";
        pw.println("  ffmpeg -framerate " + fps + " -i %06d.png -vf scale=out_color_matrix=bt709:out_range=tv -c:v libx264 -crf 16 -pix_fmt yuv420p" + color + " out.mp4");
        pw.println();
        int k = Math.max(1, fps / 60);
        pw.println("Blend every " + k + " frames into one (" + fps + " fps -> 60 fps, tested with ffmpeg 7):");
        pw.println("  ffmpeg -framerate " + fps + " -i %06d.png -vf \"tmix=frames=" + k + ",select='not(mod(n\\," + k
                + "))',setpts=N/(60*TB),scale=out_color_matrix=bt709:out_range=tv\" -r 60 -c:v libx264 -crf 16 -pix_fmt yuv420p" + color + " blended.mp4");
        pw.close();
        worker = writer();
    }

    private Thread writer() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    int n = 0;
                    while (true) {
                        byte[] px = queue.take();
                        if (px == END) {
                            break;
                        }
                        if (failure != null) {
                            continue; // keep taking pictures, or the game would wait for room in the queue for ever
                        }
                        File f = new File(PngSink.this.dir, String.format("%06d." + (jpg ? "jpg" : "png"), ++n));
                        try {
                            if (jpg) {
                                writeJpeg(toImage(px), f);
                            } else {
                                ImageIO.write(toImage(px), "png", f);
                            }
                        } catch (Throwable e) {
                            failure = e instanceof IOException ? (IOException) e : new IOException(e);
                            SubFrameMod.LOG.error("Could not write " + f, e);
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }, "SubFrame-PNG");
        t.start();
        return t;
    }

    private static void writeJpeg(BufferedImage img, File f) throws IOException {
        javax.imageio.ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        javax.imageio.ImageWriteParam param = w.getDefaultWriteParam();
        param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.85f);
        // written under another name, so a reader never sees half a picture
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        javax.imageio.stream.ImageOutputStream out = ImageIO.createImageOutputStream(tmp);
        try {
            w.setOutput(out);
            w.write(null, new javax.imageio.IIOImage(img, null, null), param);
        } finally {
            out.close();
            w.dispose();
        }
        if (!tmp.renameTo(f)) {
            tmp.delete();
            throw new IOException("Cannot write " + f);
        }
    }

    /** GL rows run bottom-up, so flip. */
    private BufferedImage toImage(byte[] px) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            int o = y * w * 3;
            for (int x = 0; x < w; x++, o += 3) {
                row[x] = ((px[o] & 255) << 16) | ((px[o + 1] & 255) << 8) | (px[o + 2] & 255);
            }
            img.setRGB(0, h - 1 - y, w, 1, row, 0, w);
        }
        return img;
    }

    public void writeFrame() throws IOException {
        if (failure != null) {
            throw failure;
        }
        byte[] px = LiveCapture.readFramebuffer(w, h);
        lastGlError = org.lwjgl.opengl.GL11.glGetError();
        lastHash = RenderDiag.hash(px);
        try {
            queue.put(px);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
        index++;
    }

    public String failure() {
        return failure == null ? null : String.valueOf(failure.getMessage());
    }

    public long lastHash() {
        return lastHash;
    }

    public int lastGlError() {
        return lastGlError;
    }

    public void close() {
        try {
            queue.put(END);
            worker.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        SubFrameMod.LOG.info("Wrote " + index + " PNG frames to " + dir);
    }
}
