package dev.subframe;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Picture strips for the studio timeline: the background render game renders each recording once as small pictures,
 * one per second of the recording ({@code subframe/.studio-thumbs/<name>-<size>-<time>-frames/000001.jpg} is second 0;
 * strips made before 3.4.2 are PNG), and the studio draws them along each clip. Pictures load on a worker thread and
 * upload a few per frame; the newest few hundred stay on the graphics card. Once a game, strips of recordings that are
 * gone or changed are deleted, and the oldest unused ones go while the folder is over {@link #CAP_BYTES}.
 */
final class StudioThumbs {
    static final int W = 256, H = 144;
    private static final int KEEP = 400, UPLOADS_PER_FRAME = 6;
    static final long CAP_BYTES = 500L << 20;
    /** A strip folder with no recording is left alone this long (a cut or a rename may still be on its way). */
    private static final long ORPHAN_GRACE_MS = 3_600_000L;
    private static boolean tidied;

    static final class Strip {
        final File frames;
        final File status;
        int count;
        String ext = "jpg";
        boolean done, failed, queued;
        /** The recording's own pictures (TimelineShots): 0 not looked for yet, 1 looking, 2 there are none. */
        volatile int own;
        long lastCount;

        Strip(File frames, File status) {
            this.frames = frames;
            this.status = status;
        }
    }

    private static final Map<String, Strip> strips = new HashMap<String, Strip>();
    private static final LinkedHashMap<String, ResourceLocation> textures = new LinkedHashMap<String, ResourceLocation>(64, 0.75f, true);
    private static final Map<String, DynamicTexture> owned = new HashMap<String, DynamicTexture>();
    /** Width over height of each uploaded picture. */
    private static final Map<ResourceLocation, Float> aspects = new HashMap<ResourceLocation, Float>();
    private static final java.util.Set<String> loading = new java.util.HashSet<String>();
    private static final ConcurrentLinkedQueue<Object[]> decoded = new ConcurrentLinkedQueue<Object[]>();
    private static ExecutorService worker;
    private static int uploadsThisFrame;
    private static long frameMark;

    private StudioThumbs() {
    }

    static File dir() {
        return new File(ReplayManagerScreen.dir(), ".studio-thumbs");
    }

    private static String key(File rec) {
        String base = rec.getName().replaceAll("\\.sfr$", "");
        return base + "-" + rec.length() + "-" + rec.lastModified() / 1000;
    }

    /** The strip of a recording; queues its pictures with the background render game the first time it is asked for. */
    static Strip strip(File rec) {
        String key = key(rec);
        Strip s = strips.get(key);
        if (s == null) {
            s = new Strip(new File(dir(), key + "-frames"), new File(BackgroundRender.dir(), "thumbs-" + Integer.toHexString(key.hashCode()) + ".status"));
            s.done = new File(s.frames, "done").isFile();
            if (s.frames.isDirectory()) {
                // last used now: the size cap removes the strips used longest ago first
                s.frames.setLastModified(System.currentTimeMillis());
            }
            strips.put(key, s);
            tidyOnce();
        }
        long now = System.currentTimeMillis();
        if (now - s.lastCount > (s.done ? 60_000 : 1000)) {
            s.lastCount = now;
            if (!s.done && !s.failed) {
                poll(s, rec, key);
            }
            if (new File(s.frames, "000001.png").isFile()) {
                s.ext = "png";
            }
            s.count = count(s.frames);
        }
        return s;
    }

    private static void poll(Strip s, File rec, String key) {
        if (s.own < 2) {
            if (s.own == 0) {
                s.own = 1;
                Thread t = new Thread(() -> {
                    boolean found = false;
                    try {
                        found = unpack(rec, s.frames);
                    } catch (Throwable e) {
                        SubFrameMod.LOG.warn("[studio] could not read the pictures of " + rec.getName() + ": " + e);
                    }
                    if (found) {
                        s.done = true;
                        s.lastCount = 0;
                    } else {
                        s.own = 2;
                    }
                }, "SubFrame timeline pictures");
                t.setDaemon(true);
                t.start();
            }
            return;
        }
        if (!s.queued) {
            s.queued = true;
            Properties job = new Properties();
            job.setProperty("preview", "true");
            job.setProperty("clips", "1");
            job.setProperty("clip.0.file", rec.getAbsolutePath());
            job.setProperty("clip.0.out", new File(dir(), key + ".mp4").getAbsolutePath());
            job.setProperty("status", s.status.getAbsolutePath());
            job.setProperty("fps", "1");
            job.setProperty("width", String.valueOf(W));
            job.setProperty("height", String.valueOf(H));
            job.setProperty("blend", "false");
            job.setProperty("subframes", "1");
            job.setProperty("hide.hud", "true");
            s.status.delete();
            dir().mkdirs();
            if (BackgroundRender.submit(job, "t") == null) {
                s.failed = true;
                SubFrameMod.LOG.warn("[studio] picture strip not queued for " + rec.getName() + ": " + BackgroundRender.failure());
            }
            return;
        }
        String state = BackgroundRender.read(s.status).getProperty("state", "");
        if ("done".equals(state)) {
            s.done = true;
            BackgroundRender.touch(new File(s.frames, "done"));
        } else if ("error".equals(state)) {
            s.failed = true;
        }
    }

    /**
     * Writes the pictures taken while recording as this strip's files, one per second of the recording. False when the
     * recording has none (made before 5.2, or on a graphics card that could not).
     */
    static boolean unpack(File rec, File frames) throws java.io.IOException {
        java.util.TreeMap<Long, byte[]> pictures = new java.util.TreeMap<Long, byte[]>();
        double seconds = RecordingLength.read(rec, pictures);
        if (pictures.isEmpty()) {
            return false;
        }
        frames.mkdirs();
        int n = Math.max(1, (int) Math.ceil(seconds));
        for (int i = 0; i < n; i++) {
            // the one nearest to the middle of this second
            long t = i * 1_000_000_000L + 500_000_000L;
            Long a = pictures.floorKey(t), b = pictures.ceilingKey(t);
            byte[] jpeg = pictures.get(a == null || b != null && b - t < t - a ? b : a);
            java.nio.file.Files.write(new File(frames, String.format(java.util.Locale.ROOT, "%06d.jpg", i + 1)).toPath(), jpeg);
        }
        BackgroundRender.touch(new File(frames, "done"));
        return true;
    }

    private static int count(File frames) {
        String[] names = frames.list();
        int n = 0;
        if (names != null) {
            for (String name : names) {
                if (name.endsWith(".png") || name.endsWith(".jpg")) {
                    n++;
                }
            }
        }
        // the newest picture may still be being written
        return n > 0 && !new File(frames, "done").isFile() ? n - 1 : n;
    }

    /** While a strip has no pictures yet: the recording's cover, or null. */
    static ResourceLocation meanwhile(File rec) {
        File cover = ReplayCovers.file(rec);
        return cover.isFile() ? picture(cover.getPath()) : null;
    }

    /** The picture for a second of the recording, or null while it is not made or loaded yet. */
    static ResourceLocation at(Strip s, double second) {
        if (s.count <= 0) {
            return null;
        }
        int n = Math.max(1, Math.min(s.count, (int) Math.floor(second) + 1));
        return picture(new File(s.frames, String.format(java.util.Locale.ROOT, "%06d.", n) + s.ext).getPath());
    }

    /** The recording's strip when all its pictures are made already, else null; never starts the background game. */
    static Strip finished(File rec) {
        if (!new File(dir(), key(rec) + "-frames/done").isFile()) {
            return null;
        }
        Strip s = strip(rec);
        return s.count > 0 ? s : null;
    }

    /** A picture file as a texture, or null while it is not loaded yet. */
    static ResourceLocation picture(String path) {
        ResourceLocation loc = textures.get(path);
        if (loc != null) {
            return loc;
        }
        upload();
        loc = textures.get(path);
        if (loc == null && loading.add(path)) {
            final String p = path;
            if (worker == null) {
                worker = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "SubFrame studio pictures");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                });
            }
            worker.execute(() -> {
                BufferedImage img = null;
                try {
                    img = ImageIO.read(new File(p));
                } catch (Throwable ignored) {
                    // a half-written picture: tried again later
                }
                decoded.add(new Object[] {p, img});
            });
        }
        return loc;
    }

    /** Puts a few decoded pictures on the graphics card (a few per frame, so scrolling stays smooth). */
    private static void upload() {
        long now = System.nanoTime();
        if (now - frameMark > 8_000_000L) {
            frameMark = now;
            uploadsThisFrame = 0;
        }
        Object[] d;
        while (uploadsThisFrame < UPLOADS_PER_FRAME && (d = decoded.poll()) != null) {
            String path = (String) d[0];
            loading.remove(path);
            BufferedImage img = (BufferedImage) d[1];
            if (img == null) {
                continue;
            }
            uploadsThisFrame++;
            DynamicTexture tex = new DynamicTexture(img);
            smooth(tex.getGlTextureId());
            ResourceLocation loc = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("subframe_thumb", tex);
            textures.put(path, loc);
            owned.put(path, tex);
            aspects.put(loc, img.getWidth() / (float) Math.max(1, img.getHeight()));
            while (textures.size() > KEEP) {
                Iterator<Map.Entry<String, ResourceLocation>> it = textures.entrySet().iterator();
                Map.Entry<String, ResourceLocation> old = it.next();
                it.remove();
                Minecraft.getMinecraft().getTextureManager().deleteTexture(old.getValue());
                owned.remove(old.getKey());
                aspects.remove(old.getValue());
            }
        }
    }

    /** Starts the tidy-up of the strip folder once a game, on a background thread. */
    private static void tidyOnce() {
        if (tidied) {
            return;
        }
        tidied = true;
        final java.util.Set<String> live = new java.util.HashSet<String>(strips.keySet());
        Thread t = new Thread(() -> {
            try {
                tidy(dir(), ReplayManagerScreen.dir(), live, CAP_BYTES, System.currentTimeMillis());
            } catch (Throwable e) {
                SubFrameMod.LOG.warn("[studio] could not tidy the picture strips: " + e);
            }
        }, "SubFrame strip tidy");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /**
     * Deletes strips (and their render logs) of recordings that are no longer in the recordings folder (deleted, renamed
     * or changed: the key holds the size and time), the sound files older versions left in strips, and then the strips
     * used longest ago while the folder is over the cap. Strips in {@code keep} stay. Returns the bytes freed.
     */
    static long tidy(File thumbs, File recordings, java.util.Set<String> keep, long cap, long now) {
        File[] entries = thumbs.listFiles();
        if (entries == null) {
            return 0;
        }
        java.util.Set<String> wanted = new java.util.HashSet<String>(keep);
        File[] recs = recordings.listFiles();
        if (recs != null) {
            for (File r : recs) {
                if (r.isFile() && r.getName().endsWith(".sfr")) {
                    wanted.add(key(r));
                }
            }
        }
        long freed = 0;
        java.util.List<File> kept = new java.util.ArrayList<File>();
        for (File e : entries) {
            String name = e.getName();
            if (e.isDirectory() && name.endsWith("-frames")) {
                String key = name.substring(0, name.length() - "-frames".length());
                if (!wanted.contains(key) && now - e.lastModified() > ORPHAN_GRACE_MS) {
                    freed += delete(e);
                    continue;
                }
                File wav = new File(e, "sound.wav");
                if (wav.isFile()) {
                    long n = wav.length();
                    if (wav.delete()) {
                        freed += n;
                    }
                }
                kept.add(e);
            } else if (e.isDirectory() && name.equals("logs")) {
                File[] logs = e.listFiles();
                if (logs != null) {
                    for (File l : logs) {
                        String n = l.getName();
                        String key = n.startsWith("render-") && n.endsWith(".log") ? n.substring(7, n.length() - 4) : null;
                        if ((key == null || !wanted.contains(key)) && now - l.lastModified() > ORPHAN_GRACE_MS) {
                            freed += delete(l);
                        }
                    }
                }
            }
        }
        long total = 0;
        for (File e : kept) {
            total += size(e);
        }
        kept.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File e : kept) {
            if (total <= cap) {
                break;
            }
            String name = e.getName();
            if (keep.contains(name.substring(0, name.length() - "-frames".length()))) {
                continue;
            }
            long n = delete(e);
            total -= n;
            freed += n;
            File log = new File(new File(thumbs, "logs"), "render-" + name.substring(0, name.length() - "-frames".length()) + ".log");
            freed += delete(log);
        }
        if (freed > 0) {
            SubFrameMod.LOG.info("[studio] picture strips tidied: " + (freed >> 10) + " KB freed, " + (total >> 10) + " KB kept");
        }
        return freed;
    }

    private static long size(File f) {
        File[] kids = f.listFiles();
        if (kids == null) {
            return f.length();
        }
        long n = 0;
        for (File k : kids) {
            n += size(k);
        }
        return n;
    }

    /** Deletes a file or folder; returns the bytes it held. */
    private static long delete(File f) {
        if (!f.exists()) {
            return 0;
        }
        long n = 0;
        File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) {
            for (File k : kids) {
                n += delete(k);
            }
        } else {
            n = f.length();
        }
        f.delete();
        return n;
    }

    /** Frees the pictures (the studio closed). */
    static void clear() {
        for (ResourceLocation loc : textures.values()) {
            Minecraft.getMinecraft().getTextureManager().deleteTexture(loc);
        }
        textures.clear();
        owned.clear();
        aspects.clear();
        loading.clear();
        decoded.clear();
        for (Strip s : strips.values()) {
            s.lastCount = 0;
        }
    }

    /** Width over height of an uploaded picture (16:9 if it is not known). */
    static float aspect(ResourceLocation loc) {
        Float a = aspects.get(loc);
        return a != null && a > 0 ? a : 16f / 9f;
    }

    /**
     * Smooth sampling for a texture that is bound: linear filtering with mipmaps (the pictures are drawn a few times
     * smaller than they are), and clamped edges so a cut tile does not pick up the opposite edge.
     */
    static void smooth(int id) {
        GlStateManager.bindTexture(id);
        int t = org.lwjgl.opengl.GL11.GL_TEXTURE_2D;
        boolean mip = generateMipmaps(4);
        org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER,
                mip ? org.lwjgl.opengl.GL11.GL_LINEAR_MIPMAP_LINEAR : org.lwjgl.opengl.GL11.GL_LINEAR);
        org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
        org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
        org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
    }

    /** Makes the mipmaps (up to {@code levels} below the picture) of the bound 2D texture; false where the driver cannot. */
    private static final boolean VULKAN = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("astatine");

    static boolean generateMipmaps(int levels) {
        int t = org.lwjgl.opengl.GL11.GL_TEXTURE_2D;
        try {
            org.lwjgl.opengl.ContextCapabilities caps = org.lwjgl.opengl.GLContext.getCapabilities();
            // the Vulkan renderer makes no mipmaps from glGenerateMipmap: the levels below the picture stay unfilled
            // and drawing it smaller shows whatever memory they hold
            if (VULKAN || !caps.OpenGL30 && !caps.GL_EXT_framebuffer_object) {
                org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 0);
                return false;
            }
            org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL12.GL_TEXTURE_BASE_LEVEL, 0);
            org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, levels);
            org.lwjgl.opengl.GL11.glTexParameterf(t, org.lwjgl.opengl.GL12.GL_TEXTURE_MIN_LOD, 0f);
            org.lwjgl.opengl.GL11.glTexParameterf(t, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LOD, levels);
            if (caps.OpenGL30) {
                org.lwjgl.opengl.GL30.glGenerateMipmap(t);
            } else {
                org.lwjgl.opengl.EXTFramebufferObject.glGenerateMipmapEXT(t);
            }
            return true;
        } catch (Throwable e) {
            org.lwjgl.opengl.GL11.glTexParameteri(t, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 0);
            return false;
        }
    }

    /** Draws a picture (or part of it: u0..u1 across, all of it down) in screen pixels. */
    static void blit(ResourceLocation loc, float x0, float y0, float x1, float y1, float u0, float u1, int alpha) {
        blit(loc, x0, y0, x1, y1, u0, 0, u1, 1, alpha);
    }

    /** Draws part of a picture (u0..u1 across, v0..v1 down, 0..1) in screen pixels. */
    static void blit(ResourceLocation loc, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int alpha) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(loc);
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 1f, 1f, alpha / 255f);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer wr = t.getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        wr.pos(x0, y1, 0).tex(u0, v1).endVertex();
        wr.pos(x1, y1, 0).tex(u1, v1).endVertex();
        wr.pos(x1, y0, 0).tex(u1, v0).endVertex();
        wr.pos(x0, y0, 0).tex(u0, v0).endVertex();
        t.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }
}
