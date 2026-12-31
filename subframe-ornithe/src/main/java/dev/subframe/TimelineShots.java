package dev.subframe;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

/**
 * The timeline's pictures, taken while recording: once a second the finished view (before the HUD is drawn) is shrunk on
 * the graphics card to {@link StudioThumbs#W} x {@link StudioThumbs#H}, fetched a few frames later, and written into the
 * recording as a small JPEG with its time ({@link Recorder#REC_PICTURE}). The editor then shows the timeline at once
 * instead of having the recording played through in the background first.
 */
final class TimelineShots {
    private static final int W = StudioThumbs.W, H = StudioThumbs.H, PACK = 0x88EB, LATER = 4;
    private static final int READ = 0x8CA8, DRAW = 0x8CA9, READ_BOUND = 0x8CAA, DRAW_BOUND = 0x8CA6;
    /** Halved step by step, so that no part of the frame is skipped. */
    private static final int[][] STEPS = {{W * 4, H * 4}, {W * 2, H * 2}, {W, H}};
    private static final long EVERY_NS = 1_000_000_000L;
    private static final boolean ON = !"false".equals(System.getProperty("subframe.timelineShots"));

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SubFrame timeline pictures");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private static final int[] textures = new int[STEPS.length], targets = new int[STEPS.length];
    private static int buffer, wait;
    private static boolean broken, due;
    private static Recorder owner;
    private static long takenAt, lastNs;

    private TimelineShots() {
    }

    /** Start of a take: its first frame gets a picture. */
    static void restart() {
        lastNs = 0;
    }

    /** Before the HUD is drawn, with the game's framebuffer bound. */
    static void beforeHud() {
        if (due) {
            take();
        }
    }

    /** End of a frame of a game that is being recorded ({@code recorder} is null when nothing is). */
    static void frameEnd(Recorder recorder) {
        if (wait > 0 && --wait == 0) {
            fetch();
        }
        if (due && recorder != null && Minecraft.getMinecraft().gameSettings.hideGUI) {
            take(); // no HUD is drawn, so nothing asked for it
        }
        long now = System.nanoTime();
        due = ON && !broken && recorder != null && wait == 0 && now - lastNs >= EVERY_NS && Minecraft.getMinecraft().theWorld != null;
        if (due) {
            owner = recorder;
        }
    }

    private static void take() {
        due = false;
        Recorder r = owner;
        if (r == null || Replay.active != null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Framebuffer fb = mc.getFramebuffer();
        int w = fb == null || fb.framebufferWidth <= 0 ? mc.displayWidth : fb.framebufferWidth;
        int h = fb == null || fb.framebufferHeight <= 0 ? mc.displayHeight : fb.framebufferHeight;
        if (w < W || h < H) {
            return;
        }
        lastNs = System.nanoTime();
        takenAt = r.clock();
        int read = GL11.glGetInteger(READ_BOUND), draw = GL11.glGetInteger(DRAW_BOUND);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            if (buffer == 0) {
                make();
            }
            if (scissor) {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
            // the middle 16:9 of the view
            int cw = Math.min(w, h * 16 / 9), ch = Math.min(h, w * 9 / 16), x = (w - cw) / 2, y = (h - ch) / 2;
            // with the HUD hidden this runs after the frame was shown, when the window is bound and holds nothing certain
            int from = draw == 0 && fb != null && net.minecraft.client.renderer.OpenGlHelper.isFramebufferEnabled() ? fb.framebufferObject : draw;
            for (int i = 0; i < STEPS.length; i++) {
                int[] to = STEPS[i];
                GL30.glBindFramebuffer(READ, from);
                GL30.glBindFramebuffer(DRAW, targets[i]);
                GL30.glBlitFramebuffer(x, y, x + cw, y + ch, 0, 0, to[0], to[1], GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
                from = targets[i];
                x = y = 0;
                cw = to[0];
                ch = to[1];
            }
            GL30.glBindFramebuffer(READ, from);
            GL15.glBindBuffer(PACK, buffer);
            GL11.glReadPixels(0, 0, W, H, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
            GL15.glBindBuffer(PACK, 0);
            wait = LATER;
        } catch (Throwable e) {
            broken = true;
            SubFrameMod.LOG.warn("No timeline pictures while recording on this graphics card (the editor makes them itself): " + e);
        } finally {
            GL30.glBindFramebuffer(READ, read);
            GL30.glBindFramebuffer(DRAW, draw);
            if (scissor) {
                GL11.glEnable(GL11.GL_SCISSOR_TEST);
            }
        }
    }

    private static void make() {
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        for (int i = 0; i < STEPS.length; i++) {
            textures[i] = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[i]);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, STEPS[i][0], STEPS[i][1], 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            targets[i] = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targets[i]);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, textures[i], 0);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        buffer = GL15.glGenBuffers();
        GL15.glBindBuffer(PACK, buffer);
        GL15.glBufferData(PACK, W * H * 4L, GL15.GL_STREAM_READ);
        GL15.glBindBuffer(PACK, 0);
    }

    private static void fetch() {
        final Recorder r = owner;
        final long time = takenAt;
        final byte[] px = new byte[W * H * 4];
        GL15.glBindBuffer(PACK, buffer);
        try {
            ByteBuffer mapped = GL15.glMapBuffer(PACK, GL15.GL_READ_ONLY, px.length, null);
            if (mapped == null) {
                return;
            }
            mapped.get(px);
            GL15.glUnmapBuffer(PACK);
        } finally {
            GL15.glBindBuffer(PACK, 0);
        }
        WORKER.execute(() -> {
            try {
                r.picture(time, jpeg(px));
            } catch (Throwable e) {
                SubFrameMod.LOG.warn("Timeline picture not saved: " + e);
            }
        });
    }

    /** The picture (bottom row first, as read) as a JPEG of about 10 KB. */
    static byte[] jpeg(byte[] px) throws java.io.IOException {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[W];
        for (int y = 0; y < H; y++) {
            int at = (H - 1 - y) * W * 4;
            for (int x = 0; x < W; x++, at += 4) {
                row[x] = (px[at] & 255) << 16 | (px[at + 1] & 255) << 8 | px[at + 2] & 255;
            }
            img.setRGB(0, y, W, 1, row, 0, W);
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        try (javax.imageio.stream.ImageOutputStream o = new javax.imageio.stream.MemoryCacheImageOutputStream(out)) {
            ImageWriteParam p = writer.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.8f);
            writer.setOutput(o);
            writer.write(null, new IIOImage(img, null, null), p);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
