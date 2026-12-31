package dev.fastpacks;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import net.minecraft.client.renderer.block.model.ModelBlock;
import net.minecraft.client.renderer.block.model.ModelBlockDefinition;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.util.ResourceLocation;

/**
 * The game's files with those for the sheet of blocks and items read, unpacked and parsed beforehand in the background,
 * so putting the sheet together again keeps the game thread only for what has to happen there.
 */
public final class Prepared implements IResourceManager {
    private static final int THREADS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 3));

    private final IResourceManager real;
    private final Map<ResourceLocation, IResource> pictures = new ConcurrentHashMap<ResourceLocation, IResource>();
    private final Map<ResourceLocation, ModelBlock> models = new ConcurrentHashMap<ResourceLocation, ModelBlock>();
    private final Map<ResourceLocation, ModelBlockDefinition> states = new ConcurrentHashMap<ResourceLocation, ModelBlockDefinition>();

    /** The smaller versions of pictures on the sheet by what the picture looks like, while a mix is being changed. */
    private static volatile Map<Long, int[][]> mipmaps;
    private static final Object BLENDING = new Object();

    Prepared(IResourceManager real) {
        this.real = real;
    }

    /** Reads single pictures. */
    void textures(Collection<ResourceLocation> files) throws InterruptedException {
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final ResourceLocation file : files) work.add(new Runnable() { @Override public void run() { picture(file, -1); } });
        run(work);
    }

    /** Reads pictures for the sheet, by their names on it, with {@code levels} smaller versions. */
    void sprites(Collection<String> sprites, final int levels) throws InterruptedException {
        if (mipmaps == null) mipmaps = new ConcurrentHashMap<Long, int[][]>();
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final String name : sprites) work.add(new Runnable() { @Override public void run() { picture(file(name), levels); } });
        run(work);
    }

    /** Reads what the last models were made from. */
    void models(Collection<ResourceLocation> modelNames, Collection<ResourceLocation> stateFiles) throws InterruptedException {
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final ResourceLocation name : modelNames) work.add(new Runnable() { @Override public void run() { model(name); } });
        for (final ResourceLocation file : stateFiles) work.add(new Runnable() { @Override public void run() { state(file); } });
        run(work);
    }

    /** The mix is in the game. */
    static void over() {
        mipmaps = null;
    }

    private static void run(final ConcurrentLinkedQueue<Runnable> work) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(THREADS);
        for (int i = 0; i < THREADS; i++) {
            Thread t = new Thread("luka mix reader") {
                @Override public void run() {
                    for (Runnable r; (r = work.poll()) != null; ) try {
                        r.run();
                    } catch (Throwable broken) {
                        // the game reads this one itself then, and says what is wrong with it
                    }
                    done.countDown();
                }
            };
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            t.start();
        }
        done.await();
    }

    /** The file of a picture on the sheet; tiles of connected textures lie outside the textures folder. */
    static ResourceLocation file(String sprite) {
        ResourceLocation id = new ResourceLocation(sprite);
        String path = id.getResourcePath();
        return new ResourceLocation(id.getResourceDomain(), (path.startsWith("mcpatcher/") || path.startsWith("optifine/") ? "" : "textures/") + path + ".png");
    }

    private static byte[] bytes(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private void picture(ResourceLocation file, int levels) {
        try {
            IResource r = real.getResource(file);
            byte[] data = bytes(r.getInputStream());
            BufferedImage read = TextureUtil.readBufferedImage(new ByteArrayInputStream(data));
            int w = read.getWidth(), h = read.getHeight();
            Pixels image = new Pixels(read.getRGB(0, 0, w, h, null, 0, w), w, h);
            IMetadataSection animation = r.getMetadata("animation");
            if (levels > 0) for (int y = 0; y + w <= h && (y == 0 || animation != null); y += w) mipmap(java.util.Arrays.copyOfRange(image.argb, y * w, (y + w) * w), w, levels);
            pictures.put(file, new Picture(r, data, image, r.getMetadata("texture"), animation));
        } catch (Exception broken) {
            // see above
        }
    }

    private static void mipmap(int[] argb, int side, int levels) {
        int[][] frame = new int[levels + 1][];
        frame[0] = argb;
        long before = look(argb, side);
        boolean holes = false;
        for (int c : argb) holes |= c >>> 24 == 0;
        int[][] made;
        // the game blends see-through pixels in one shared place
        if (holes) synchronized (BLENDING) { made = TextureUtil.generateMipmapData(levels, side, frame); }
        else made = TextureUtil.generateMipmapData(levels, side, frame);
        Map<Long, int[][]> all = mipmaps;
        if (all == null) return;
        all.put(before, made);
        // a renderer may give the see-through pixels a colour first
        all.put(look(made[0], side), made);
    }

    private static long look(int[] argb, int side) {
        long h = side * 31L;
        for (int c : argb) h = (h ^ c) * 0x100000001B3L ^ h >>> 47;
        return h;
    }

    /** The smaller versions of this picture if they are ready, else null (see TextureUtilMixin). */
    public static int[][] mipmaps(int levels, int side, int[][] frame) {
        Map<Long, int[][]> all = mipmaps;
        if (all == null || levels < 1 || frame[0] == null) return null;
        for (int i = 1; i < frame.length; i++) if (frame[i] != null) return null;
        int[][] made = all.get(look(frame[0], side));
        // a picture of 8x8 on the sheet leaves all others with fewer steps; the first ones stay the same
        return made == null || made.length <= levels ? null : made.length == levels + 1 ? made : java.util.Arrays.copyOf(made, levels + 1);
    }

    private void model(ResourceLocation name) {
        if (name.getResourcePath().startsWith("builtin/")) return;
        InputStreamReader in = null;
        try {
            in = new InputStreamReader(real.getResource(new ResourceLocation(name.getResourceDomain(), "models/" + name.getResourcePath() + ".json")).getInputStream(), StandardCharsets.UTF_8);
            ModelBlock m = ModelBlock.deserialize(in);
            m.name = name.toString();
            models.put(name, m);
        } catch (Exception broken) {
            // see above
        } finally {
            close(in);
        }
    }

    private void state(ResourceLocation file) {
        try {
            List<ModelBlockDefinition> all = new ArrayList<ModelBlockDefinition>();
            for (IResource r : real.getAllResources(file)) {
                InputStreamReader in = new InputStreamReader(r.getInputStream(), StandardCharsets.UTF_8);
                try {
                    all.add(ModelBlockDefinition.parseFromReader(in));
                } finally {
                    close(in);
                }
            }
            states.put(file, new ModelBlockDefinition(all));
        } catch (Exception broken) {
            // see above
        }
    }

    private static void close(InputStreamReader in) {
        try {
            if (in != null) in.close();
        } catch (IOException ignored) {
            // it was only read
        }
    }

    /** This picture is in the game: its memory can go. */
    void forget(ResourceLocation file) {
        pictures.remove(file);
    }

    /** Of these pictures for the sheet the pixels are in good hands: from now on they only say that they are there. */
    void pixelsTaken(Collection<String> sprites) {
        for (String name : sprites) {
            ResourceLocation file = file(name);
            IResource r = pictures.get(file);
            if (r instanceof Picture) pictures.put(file, new Picture(((Picture) r).real, null, NOTHING, ((Picture) r).texture, ((Picture) r).animation));
        }
        Map<Long, int[][]> all = mipmaps;
        if (all != null) all.clear();
    }

    /** How many pixels these pictures for the sheet have together; reads only the beginning of each file. */
    long pixels(Collection<String> sprites) throws InterruptedException {
        final java.util.concurrent.atomic.AtomicLong all = new java.util.concurrent.atomic.AtomicLong();
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final String name : sprites) work.add(new Runnable() {
            @Override public void run() {
                int[] size = size(name);
                if (size != null) all.addAndGet((long) size[0] * size[1]);
            }
        });
        run(work);
        return all.get();
    }

    /** Whether it is a square picture, at most this large. */
    boolean square(String sprite, int most) {
        int[] size = size(sprite);
        return size != null && size[0] == size[1] && size[0] <= most;
    }

    private int[] size(String sprite) {
        InputStream in = null;
        try {
            in = real.getResource(file(sprite)).getInputStream();
            java.io.DataInputStream data = new java.io.DataInputStream(in);
            data.readFully(new byte[16]);
            return new int[] {data.readInt(), data.readInt()};
        } catch (Exception none) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (IOException ignored) {
                // it was only read
            }
        }
    }

    /** Everything is read from the packs again. */
    void forgetAll() {
        pictures.clear();
    }

    private static final BufferedImage NOTHING = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

    /** Each may be taken once: the game changes it. */
    public ModelBlock takeModel(ResourceLocation name) {
        return models.remove(name);
    }

    public ModelBlockDefinition takeState(ResourceLocation file) {
        return states.remove(file);
    }

    @Override public Set<String> getResourceDomains() {
        return real.getResourceDomains();
    }

    @Override public IResource getResource(ResourceLocation name) throws IOException {
        IResource ready = pictures.get(name);
        return ready != null ? ready : real.getResource(name);
    }

    @Override public List<IResource> getAllResources(ResourceLocation name) throws IOException {
        return real.getAllResources(name);
    }

    /** A file of a picture that also has the picture itself (see TextureUtilMixin). */
    public static final class Stream extends ByteArrayInputStream {
        public final BufferedImage image;

        Stream(byte[] data, BufferedImage image) {
            super(data);
            this.image = image;
        }
    }

    /** A picture that hands out its pixels as they are. */
    private static final class Pixels extends BufferedImage {
        private static final int[] MASKS = {0xFF0000, 0xFF00, 0xFF, 0xFF000000};
        final int[] argb;

        Pixels(int[] argb, int w, int h) {
            super(ColorModel.getRGBdefault(), Raster.createPackedRaster(new DataBufferInt(argb, w * h), w, h, w, MASKS, null), false, null);
            this.argb = argb;
        }

        @Override public int[] getRGB(int x, int y, int w, int h, int[] to, int offset, int scan) {
            if (x < 0 || y < 0 || x + w > getWidth() || y + h > getHeight()) return super.getRGB(x, y, w, h, to, offset, scan);
            if (to == null) to = new int[offset + h * scan];
            for (int row = 0; row < h; row++) System.arraycopy(argb, (y + row) * getWidth() + x, to, offset + row * scan, w);
            return to;
        }
    }

    private static final class Picture implements IResource {
        private final IResource real;
        private final byte[] data;
        private final BufferedImage image;
        private final IMetadataSection texture, animation;

        Picture(IResource real, byte[] data, BufferedImage image, IMetadataSection texture, IMetadataSection animation) {
            this.real = real;
            this.data = data;
            this.image = image;
            this.texture = texture;
            this.animation = animation;
        }

        @Override public ResourceLocation getResourceLocation() {
            return real.getResourceLocation();
        }

        @Override public InputStream getInputStream() {
            return new Stream(data == null ? new byte[0] : data, image);
        }

        @Override public boolean hasMetadata() {
            return real.hasMetadata();
        }

        @SuppressWarnings("unchecked")
        @Override public <T extends IMetadataSection> T getMetadata(String section) {
            return section.equals("texture") ? (T) texture : section.equals("animation") ? (T) animation : real.<T>getMetadata(section);
        }

        @Override public String getResourcePackName() {
            return real.getResourcePackName();
        }
    }
}
