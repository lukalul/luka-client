package dev.subframe;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;

/**
 * One small picture per recording for the replay list ({@code subframe/.covers/<name>.jpg}, 256 x 144): what the game
 * showed three seconds into a take, when a clip was saved, or a moment into the first watch of a recording that has none.
 * The frame is read into a graphics buffer and fetched a few frames later, so taking it does not hold the game up.
 */
final class ReplayCovers {
    static final int W = 256, H = 144;
    private static final int PACK = 0x88EB, LATER = 4;

    private static File wanted, reading;
    private static int width, height, buffer, wait;
    private static ByteBuffer direct;

    private ReplayCovers() {
    }

    static File dir() {
        return new File(ReplayManagerScreen.dir(), ".covers");
    }

    static File file(File recording) {
        return new File(dir(), recording.getName().replaceAll("\\.sfr$", "") + ".jpg");
    }

    static void renamed(File from, File to) {
        File old = file(from);
        if (old.isFile()) {
            old.renameTo(file(to));
        }
    }

    static void deleted(File recording) {
        file(recording).delete();
    }

    /** The next finished frame becomes this recording's picture. */
    static void take(File recording) {
        wanted = recording;
    }

    /** End of a frame, with the game's framebuffer bound. */
    static void frame() {
        if (reading != null) {
            if (--wait <= 0) {
                fetch();
            }
        } else if (wanted != null) {
            File f = wanted;
            wanted = null;
            read(f);
        }
    }

    private static void read(File f) {
        Framebuffer fb = Minecraft.getMinecraft().getFramebuffer();
        width = fb == null || fb.framebufferWidth <= 0 ? Minecraft.getMinecraft().displayWidth : fb.framebufferWidth;
        height = fb == null || fb.framebufferHeight <= 0 ? Minecraft.getMinecraft().displayHeight : fb.framebufferHeight;
        if (width < 16 || height < 16) {
            return;
        }
        reading = f;
        wait = LATER;
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        try {
            buffer = GL15.glGenBuffers();
            GL15.glBindBuffer(PACK, buffer);
            GL15.glBufferData(PACK, (long) width * height * 3, GL15.GL_STREAM_READ);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, 0L);
            GL15.glBindBuffer(PACK, 0);
        } catch (Throwable noBuffers) {
            buffer = 0;
            direct = BufferUtils.createByteBuffer(width * height * 3);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, direct);
        }
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
    }

    private static void fetch() {
        final File f = reading;
        reading = null;
        int[] picture = null;
        if (buffer == 0) {
            picture = shrink(direct);
            direct = null;
        } else {
            GL15.glBindBuffer(PACK, buffer);
            try {
                ByteBuffer mapped = GL15.glMapBuffer(PACK, GL15.GL_READ_ONLY, (long) width * height * 3, null);
                if (mapped != null) {
                    picture = shrink(mapped);
                    GL15.glUnmapBuffer(PACK);
                }
            } finally {
                GL15.glBindBuffer(PACK, 0);
                GL15.glDeleteBuffers(buffer);
                buffer = 0;
            }
        }
        if (picture == null) {
            return;
        }
        final int[] px = picture;
        Thread t = new Thread(() -> save(px, f), "SubFrame cover");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** The middle 16:9 of the frame, each small pixel the average of up to 16 of the frame's, top row first. */
    private static int[] shrink(ByteBuffer b) {
        int w = Math.min(width, height * 16 / 9), h = Math.min(height, width * 9 / 16);
        int x0 = (width - w) / 2, y0 = (height - h) / 2;
        int[] out = new int[W * H];
        byte[] row = new byte[width * 3];
        int[] sum = new int[W * 3];
        for (int y = 0; y < H; y++) {
            java.util.Arrays.fill(sum, 0);
            for (int j = 0; j < 4; j++) {
                int sy = y0 + (int) (((H - 1 - y) + (j + 0.5) / 4) * h / H);
                b.position(sy * width * 3);
                b.get(row);
                for (int x = 0; x < W; x++) {
                    for (int i = 0; i < 4; i++) {
                        int at = (x0 + (int) ((x + (i + 0.5) / 4) * w / W)) * 3;
                        sum[x * 3] += row[at] & 255;
                        sum[x * 3 + 1] += row[at + 1] & 255;
                        sum[x * 3 + 2] += row[at + 2] & 255;
                    }
                }
            }
            for (int x = 0; x < W; x++) {
                out[y * W + x] = sum[x * 3] / 16 << 16 | sum[x * 3 + 1] / 16 << 8 | sum[x * 3 + 2] / 16;
            }
        }
        return out;
    }

    private static void save(int[] px, File recording) {
        try {
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, W, H, px, 0, W);
            dir().mkdirs();
            File to = file(recording), part = new File(dir(), to.getName() + ".tmp");
            if (ImageIO.write(img, "jpg", part)) {
                java.nio.file.Files.move(part.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable e) {
            SubFrameMod.LOG.warn("Could not save the picture of " + recording.getName() + ": " + e);
        }
    }
}
