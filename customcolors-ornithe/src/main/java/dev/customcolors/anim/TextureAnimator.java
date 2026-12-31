package dev.customcolors.anim;

import dev.customcolors.CustomColorsMod;
import dev.customcolors.core.AnimSpec;
import dev.customcolors.core.FrameClock;
import dev.customcolors.core.FrameStore;
import dev.customcolors.core.FrameStream;
import dev.customcolors.core.PackPaths;
import dev.customcolors.core.RowReader;
import dev.customcolors.pack.PackAccess;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Properties;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * Pack texture animations ({@code anim/*.properties}), stepped once per client tick. The pictures are unpacked on a
 * thread of their own and kept as pieces ({@link FrameStore}); a step sends only the pieces that changed. Skies change
 * everywhere in every picture, so none of that helps: they are read from the pack while they play ({@link FrameStream}).
 */
public final class TextureAnimator {
    private static final int BUFFER_PIXELS = 1 << 18;
    /** Skies with more pixels than this are not blended between two pictures: every tick would send all of it. */
    private static final int MOST_BLENDED = 1 << 21;
    private static volatile List<Clip> clips = new ArrayList<Clip>();
    private static volatile int generation;
    private static volatile int found;
    private static volatile List<Sky> skies = new ArrayList<Sky>();
    private static IntBuffer buffer;

    private TextureAnimator() {
    }

    /** An animation whose pictures are not unpacked yet. */
    private static final class Waiting {
        String name;
        AnimSpec spec;
        ResourceLocation target;
        ResourceLocation source;
        /** The packed pictures; null when they are read while they play. */
        byte[] file;
    }

    /** One running animation. */
    private static final class Clip {
        final String name;
        final ResourceLocation target;
        final int x;
        final int y;
        final FrameStore frames;
        final FrameClock clock;
        final boolean screenOnly;
        int shownFrame = -1;
        int shownTexture = -1;

        Clip(Waiting from, FrameStore frames) {
            this.name = from.name;
            this.target = from.target;
            this.x = from.spec.x;
            this.y = from.spec.y;
            this.frames = frames;
            this.clock = new FrameClock(from.spec.steps(frames.count()), from.spec.stepTicks(frames.count()));
            String path = target.getResourcePath();
            // the hot bar, hearts and boss bar are drawn while playing; every other menu picture only with a menu open
            this.screenOnly = path.startsWith("textures/gui/") && !path.equals("textures/gui/widgets.png") && !path.equals("textures/gui/icons.png");
        }
    }

    /** One sky read from the pack while it plays. */
    private static final class Sky {
        final String name;
        final ResourceLocation target;
        final int x;
        final int y;
        final FrameStream stream;
        int left;
        String shown = "-";

        Sky(Waiting from, FrameStream stream) {
            this.name = from.name;
            this.target = from.target;
            this.x = from.spec.x;
            this.y = from.spec.y;
            this.stream = stream;
        }
    }

    public static int count() {
        return found;
    }

    /** Drops the running animations and starts unpacking those of the selected packs. */
    public static void reload() {
        final int mine = ++generation;
        clips = new ArrayList<Clip>();
        for (Sky sky : skies) {
            sky.stream.stop();
        }
        List<Sky> playing = new ArrayList<Sky>();
        final List<Waiting> list = new ArrayList<Waiting>();
        for (String path : PackAccess.listSelected("anim")) {
            String file = path.substring(path.lastIndexOf('/') + 1);
            if (!file.endsWith(".properties") || file.startsWith("._")) {
                continue;
            }
            try {
                Waiting next = find(path);
                if (next != null && next.file == null) {
                    playing.add(sky(next));
                } else if (next != null) {
                    list.add(next);
                }
            } catch (Exception e) {
                CustomColorsMod.LOG.info("customcolors: skipping animation {}: {}", path, e.getMessage());
            }
        }
        found = list.size() + playing.size();
        skies = playing;
        for (Sky sky : playing) {
            sky.stream.start();
        }
        if (list.isEmpty()) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                unpack(list, mine);
            }
        }, "customcolors animations");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static Waiting find(String path) throws Exception {
        Properties props = PackAccess.properties(PackAccess.at(path));
        if (props == null) {
            return null;
        }
        Waiting w = new Waiting();
        w.name = path;
        w.spec = AnimSpec.parse(props);
        String[] from = PackPaths.resolve(w.spec.from, path);
        String[] to = PackPaths.resolve(w.spec.to, path);
        ResourceLocation source = new ResourceLocation(from[0], from[1]);
        w.target = new ResourceLocation(to[0], to[1]);
        int[] size = imageSize(w.target);
        if (size == null) {
            throw new IllegalArgumentException("cannot read target " + w.target);
        }
        if (w.spec.x + w.spec.w > size[0] || w.spec.y + w.spec.h > size[1]) {
            throw new IllegalArgumentException("area lies outside " + w.target);
        }
        w.source = source;
        if (w.target.getResourcePath().contains("/sky/world") && w.spec.tiles == null && RowReader.streams(PackAccess.open(source))) {
            return w;
        }
        w.file = PackAccess.bytes(source);
        if (w.file == null) {
            throw new IllegalArgumentException("cannot read " + source);
        }
        return w;
    }

    private static Sky sky(final Waiting w) {
        boolean smooth = w.spec.smooth && w.spec.w * (long) w.spec.h <= MOST_BLENDED;
        return new Sky(w, new FrameStream(new FrameStream.Source() {
            @Override
            public InputStream open() throws IOException {
                return PackAccess.open(w.source);
            }
        }, w.spec.w, w.spec.h, w.spec.ticks, smooth));
    }

    private static void unpack(List<Waiting> list, int mine) {
        long room = Math.max(64L << 20, Math.min(192L << 20, Runtime.getRuntime().maxMemory() / 16));
        long used = 0;
        for (Waiting w : list) {
            if (generation != mine) {
                return;
            }
            RowReader strip = null;
            try {
                strip = new RowReader(w.file);
                w.file = null;
                Clip clip = new Clip(w, FrameStore.of(strip, w.spec.w, w.spec.h, Math.max(4L << 20, (room - used) / 2)));
                used += clip.frames.bytes();
                synchronized (TextureAnimator.class) {
                    if (generation != mine) {
                        return;
                    }
                    List<Clip> next = new ArrayList<Clip>(clips);
                    next.add(clip);
                    clips = next;
                }
            } catch (Throwable t) {
                w.file = null;
                CustomColorsMod.LOG.warn("customcolors: skipping animation {}: {}", w.name, t.toString());
            } finally {
                if (strip != null) {
                    strip.close();
                }
            }
        }
        CustomColorsMod.LOG.info("customcolors: {} animations ready, {} MB", clips.size(), used >> 20);
    }

    /** Width and height of an image resource without decoding the pixels. */
    private static int[] imageSize(ResourceLocation loc) {
        InputStream in = null;
        ImageInputStream iis = null;
        try {
            in = Minecraft.getMinecraft().getResourceManager().getResource(loc).getInputStream();
            iis = ImageIO.createImageInputStream(in);
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis);
                return new int[] {reader.getWidth(0), reader.getHeight(0)};
            } finally {
                reader.dispose();
            }
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (iis != null) {
                    iis.close();
                }
                if (in != null) {
                    in.close();
                }
            } catch (Exception ignored) {
                // nothing to do
            }
        }
    }

    /** Steps every animation and writes changed frames into their (loaded) target textures. */
    public static void tick() {
        if (!skies.isEmpty()) {
            tickSkies(skies);
        }
        List<Clip> list = clips;
        if (list.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        TextureManager textures = mc.getTextureManager();
        if (textures == null) {
            return;
        }
        boolean screenOpen = mc.currentScreen != null;
        for (int i = 0; i < list.size(); i++) {
            Clip clip = list.get(i);
            clip.clock.tick();
            ITextureObject tex = textures.getTexture(clip.target);
            if (tex == null || (clip.screenOnly && !screenOpen)) {
                continue;
            }
            int id = tex.getGlTextureId();
            int frame = clip.frames.kept(clip.clock.frame());
            if (frame == clip.shownFrame && id == clip.shownTexture) {
                continue;
            }
            try {
                GlStateManager.bindTexture(id);
                send(clip, id == clip.shownTexture ? clip.shownFrame : -1, frame);
                clip.shownFrame = frame;
                clip.shownTexture = id;
            } catch (Exception e) {
                CustomColorsMod.reportOnce("animation " + clip.name, e);
            }
        }
    }

    /** A sky nobody sees stands still: its thread rests and nothing is sent. */
    private static void tickSkies(List<Sky> list) {
        Minecraft mc = Minecraft.getMinecraft();
        TextureManager textures = mc.getTextureManager();
        if (textures == null || mc.theWorld == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Sky sky = list.get(i);
            ITextureObject tex = textures.getTexture(sky.target);
            if (tex == null || hidden(sky.target) || --sky.left > 0) {
                continue;
            }
            FrameStream.Picture next = sky.stream.take();
            if (next == null) {
                if (sky.stream.error() != null) {
                    CustomColorsMod.reportOnce("animation " + sky.name, sky.stream.error());
                }
                continue;
            }
            try {
                GlStateManager.bindTexture(tex.getGlTextureId());
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, sky.x, sky.y, sky.stream.width, sky.stream.height, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, next.pixels);
                sky.left = next.ticks;
                sky.shown = next.frame + "+" + next.part;
            } catch (Exception e) {
                CustomColorsMod.reportOnce("animation " + sky.name, e);
            } finally {
                sky.stream.give(next);
            }
        }
    }

    /** For checks: every sky that is read while it plays, and the picture it shows. */
    public static String debug() {
        StringBuilder b = new StringBuilder();
        for (Sky sky : skies) {
            b.append(sky.target.getResourcePath()).append(' ').append(sky.shown).append(hidden(sky.target) ? " hidden; " : "; ");
        }
        return b.toString();
    }

    private static MethodHandle hidden;
    private static boolean looked;

    /** Whether the sky mod has a layer with this picture and does not draw it now. It is asked by name; without it: no. */
    private static boolean hidden(ResourceLocation picture) {
        if (!looked) {
            looked = true;
            try {
                hidden = MethodHandles.publicLookup().findStatic(Class.forName("dev.customsky.CustomSky"), "hidden", MethodType.methodType(boolean.class, ResourceLocation.class));
            } catch (ReflectiveOperationException e) {
                hidden = null;
            } catch (LinkageError e) {
                hidden = null;
            }
        }
        if (hidden == null) {
            return false;
        }
        try {
            return (boolean) hidden.invokeExact(picture);
        } catch (Throwable t) {
            hidden = null;
            return false;
        }
    }

    private static void send(final Clip clip, int from, final int to) {
        final FrameStore store = clip.frames;
        store.differences(from, to, new FrameStore.Area() {
            @Override
            public void area(int px, int py, int pw, int ph) {
                int left = px * FrameStore.SIDE;
                int width = Math.min(store.width - left, pw * FrameStore.SIDE);
                int top = py * FrameStore.SIDE;
                int bottom = Math.min(store.height, top + ph * FrameStore.SIDE);
                IntBuffer b = buffer(width);
                int most = Math.max(1, b.capacity() / width);
                while (top < bottom) {
                    int rows = Math.min(most, bottom - top);
                    b.clear();
                    for (int y = 0; y < rows; y++) {
                        store.line(to, px, pw, top + y, b);
                    }
                    b.flip();
                    GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, clip.x + left, clip.y + top, width, rows, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, b);
                    top += rows;
                }
            }
        });
    }

    private static IntBuffer buffer(int width) {
        if (buffer == null || buffer.capacity() < width) {
            buffer = ByteBuffer.allocateDirect(Math.max(BUFFER_PIXELS, width) * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        }
        return buffer;
    }
}
