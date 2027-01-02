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
import net.minecraft.client.Minecraft;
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
    private static final int CORES = Runtime.getRuntime().availableProcessors();

    private final IResourceManager real;
    private final Map<ResourceLocation, IResource> pictures = new ConcurrentHashMap<ResourceLocation, IResource>();
    private final Map<ResourceLocation, ModelBlock> models = new ConcurrentHashMap<ResourceLocation, ModelBlock>();
    private final Map<ResourceLocation, ModelBlockDefinition> states = new ConcurrentHashMap<ResourceLocation, ModelBlockDefinition>();

    /** The smaller versions of pictures on the sheet by what the picture looks like, while a mix is being changed. */
    private static volatile Map<Long, Smaller> mipmaps;
    private static final Object BLENDING = new Object();
    private static volatile int way = -1;
    /** Whether {@link Blend#SOLID} gives the very pixels too. */
    private static volatile boolean solid;
    /** Which lot of pictures for the sheet is being read. */
    private int lot;
    private CountDownLatch early;
    /** How many threads read, 0: as many as the moment allows. */
    private int most;

    Prepared(IResourceManager real) {
        this.real = real;
    }

    /** Reads single pictures while the caller goes on. */
    CountDownLatch textures(Collection<ResourceLocation> files) {
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final ResourceLocation file : files) work.add(new Runnable() { @Override public void run() { picture(file, -1, 0); } });
        return start(work);
    }

    /** Reads pictures for the sheet, by their names on it, with {@code levels} smaller versions. */
    void sprites(Collection<String> sprites, int levels) throws InterruptedException {
        ahead(sprites, levels).await();
    }

    /** The same while the caller goes on; wait for the result before these pictures are used. */
    CountDownLatch ahead(Collection<String> sprites, final int levels) {
        if (mipmaps == null) mipmaps = new ConcurrentHashMap<Long, Smaller>();
        final int lot = ++this.lot;
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final String name : sprites) work.add(new Runnable() { @Override public void run() { picture(file(name), levels, lot); } });
        return start(work);
    }

    /** Reads what the last models were made from. */
    void models(Collection<ResourceLocation> modelNames, Collection<ResourceLocation> stateFiles) throws InterruptedException {
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final ResourceLocation name : modelNames) work.add(new Runnable() { @Override public void run() { model(name); } });
        for (final ResourceLocation file : stateFiles) work.add(new Runnable() { @Override public void run() { state(file); } });
        run(work);
    }

    /**
     * The game is about to read the pictures of a sheet one after the other, as at the start: they are read and made smaller on
     * all cores first. The caller waits, and calls {@link #over} once the sheet is made.
     *
     * @return where the game reads from then; {@code real} when this is not the time or there is not the memory for it
     */
    public static IResourceManager whole(IResourceManager real, Collection<String> sprites, int levels) {
        if (real instanceof Prepared || mipmaps != null || CORES < 3 || sprites.size() < 64) return real;
        long from = System.nanoTime();
        Prepared files = new Prepared(real);
        files.most = Math.min(12, CORES - 1);
        try {
            Runtime r = Runtime.getRuntime();
            // the pictures, what the game copies from them, and the smaller ones
            if (files.pixels(sprites) * 4 * 4 > (r.maxMemory() - r.totalMemory() + r.freeMemory()) / 2) return real;
            files.sprites(sprites, levels);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            mipmaps = null;
            return real;
        }
        FastPacks.LOG.info("Packs: {} pictures read on {} threads in {} ms", files.pictures.size(), files.most, (System.nanoTime() - from) / 1000000);
        return files;
    }

    /** The mix is in the game. */
    public static void over() {
        mipmaps = null;
    }

    private void run(ConcurrentLinkedQueue<Runnable> work) throws InterruptedException {
        start(work).await();
    }

    /** In a menu nearly the whole processor may read; while someone plays most of it stays with the game. */
    private static int threads() {
        return Math.max(1, Minecraft.getMinecraft().currentScreen != null ? Math.min(8, CORES - 2) : Math.min(4, CORES / 3));
    }

    private CountDownLatch start(ConcurrentLinkedQueue<Runnable> work) {
        return start(work, most > 0 ? most : threads());
    }

    private static CountDownLatch start(final ConcurrentLinkedQueue<Runnable> work, int most) {
        int threads = Math.min(most, work.size());
        final CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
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
        return done;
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

    private static Pixels pixels(byte[] data) throws IOException {
        try {
            dev.fastpacks.mix.Png own = dev.fastpacks.mix.Png.read(data);
            return new Pixels(own.argb, own.width, own.height);
        } catch (IOException unknown) {
            BufferedImage read = TextureUtil.readBufferedImage(new ByteArrayInputStream(data));
            int w = read.getWidth(), h = read.getHeight();
            return new Pixels(read.getRGB(0, 0, w, h, null, 0, w), w, h);
        }
    }

    /**
     * Starts on the largest of these pictures (skies take longest) while other things are made ready, as many as {@code room}
     * bytes hold. {@link #earlyDone} waits for them; after that they are not read again.
     */
    void early(Collection<ResourceLocation> files, long room) {
        final Map<ResourceLocation, Long> sizes = new java.util.HashMap<ResourceLocation, Long>();
        for (ResourceLocation file : files) {
            int[] size = size(file);
            if (size != null) sizes.put(file, size[0] * 4L * size[1]);
        }
        java.util.List<ResourceLocation> largest = new java.util.ArrayList<ResourceLocation>(sizes.keySet());
        java.util.Collections.sort(largest, new java.util.Comparator<ResourceLocation>() {
            @Override public int compare(ResourceLocation a, ResourceLocation b) { return sizes.get(b).compareTo(sizes.get(a)); }
        });
        ConcurrentLinkedQueue<Runnable> work = new ConcurrentLinkedQueue<Runnable>();
        for (final ResourceLocation file : largest) if ((room -= sizes.get(file)) > 0) work.add(new Runnable() { @Override public void run() { picture(file, -1, 0); } });
        else break;
        early = start(work, Math.max(1, threads() / 2));
    }

    void earlyDone() throws InterruptedException {
        if (early != null) early.await();
    }

    private void picture(ResourceLocation file, int levels, int lot) {
        if (levels < 0 && pictures.containsKey(file)) return;
        try {
            IResource r = real.getResource(file);
            byte[] data = bytes(r.getInputStream());
            Pixels image = pixels(data);
            int w = image.getWidth(), h = image.getHeight();
            IMetadataSection animation = r.getMetadata("animation");
            if (levels > 0) for (int y = 0; y + w <= h && (y == 0 || animation != null); y += w) mipmap(java.util.Arrays.copyOfRange(image.argb, y * w, (y + w) * w), w, levels, lot);
            pictures.put(file, new Picture(r, data, image, r.getMetadata("texture"), animation));
        } catch (Exception broken) {
            // see above
        }
    }

    private static void mipmap(int[] argb, int side, int levels, int lot) {
        int[][] frame = new int[levels + 1][];
        frame[0] = argb;
        long before = look(argb, side);
        boolean holes = Blend.holes(argb, levels + 1);
        int[][] made;
        // the game blends see-through pixels in one shared place
        int way = way();
        if (holes && way > 0) {
            // without smaller versions: only what a renderer does to the picture before
            TextureUtil.generateMipmapData(0, side, new int[][] {argb});
            made = Blend.smaller(argb, side, levels, way);
        } else if (!holes && solid) {
            TextureUtil.generateMipmapData(0, side, new int[][] {argb});
            made = Blend.smaller(argb, side, levels, Blend.SOLID);
        } else if (holes) synchronized (BLENDING) { made = TextureUtil.generateMipmapData(levels, side, frame); }
        else made = TextureUtil.generateMipmapData(levels, side, frame);
        Map<Long, Smaller> all = mipmaps;
        if (all == null) return;
        Smaller ready = new Smaller(made, lot);
        all.put(before, ready);
        // a renderer may give the see-through pixels a colour first
        all.put(look(made[0], side), ready);
    }

    private static final class Smaller {
        final int[][] levels;
        final int lot;

        Smaller(int[][] levels, int lot) {
            this.levels = levels;
            this.lot = lot;
        }
    }

    /** The way of {@link Blend} that gives the very pixels this game does, 0 when none (another mod may have changed it): looked at once. */
    private static int way() {
        if (way >= 0) return way;
        synchronized (BLENDING) {
            if (way >= 0) return way;
            java.util.Random any = new java.util.Random(7);
            int[] one = new int[64 * 64];
            for (int i = 0; i < one.length; i++) one[i] = any.nextInt(3) == 0 ? any.nextInt() & 0xFFFFFF : any.nextInt(3) == 0 ? any.nextInt() : any.nextInt() | 0xFF000000;
            one[0] &= 0xFFFFFF;
            int[] two = one.clone();
            TextureUtil.generateMipmapData(0, 64, new int[][] {two});
            int[][] game = TextureUtil.generateMipmapData(4, 64, new int[][] {one, null, null, null, null});
            int found = 0;
            for (int w = Blend.WEIGHTED; w > 0 && found == 0; w--) if (java.util.Arrays.deepEquals(game, Blend.smaller(two, 64, 4, w))) found = w;
            one = two.clone();
            for (int i = 0; i < 5; i++) one[i] |= 0xFF000000;
            two = one.clone();
            TextureUtil.generateMipmapData(0, 64, new int[][] {two});
            solid = java.util.Arrays.deepEquals(TextureUtil.generateMipmapData(4, 64, new int[][] {one, null, null, null, null}), Blend.smaller(two, 64, 4, Blend.SOLID));
            if (found == 0 || !solid) FastPacks.LOG.info("Packs: smaller pictures are made in another way here, one after the other");
            return way = found;
        }
    }

    private static long look(int[] argb, int side) {
        long h = side * 31L;
        for (int c : argb) h = (h ^ c) * 0x100000001B3L ^ h >>> 47;
        return h;
    }

    /** The smaller versions of this picture if they are ready, else null (see TextureUtilMixin). */
    public static int[][] mipmaps(int levels, int side, int[][] frame) {
        Map<Long, Smaller> all = mipmaps;
        if (all == null || levels < 1 || frame[0] == null) return null;
        for (int i = 1; i < frame.length; i++) if (frame[i] != null) return null;
        Smaller ready = all.get(look(frame[0], side));
        int[][] made = ready == null ? null : ready.levels;
        if (made != null && made.length != frame.length && Blend.holes(frame[0], made.length) != Blend.holes(frame[0], frame.length)) return null;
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
        Map<Long, Smaller> all = mipmaps;
        // what is read ahead stays
        if (all != null) for (java.util.Iterator<Smaller> i = all.values().iterator(); i.hasNext(); ) if (i.next().lot < lot) i.remove();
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
        return size(file(sprite));
    }

    private int[] size(ResourceLocation file) {
        InputStream in = null;
        try {
            in = real.getResource(file).getInputStream();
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
    public static final class Stream extends ByteArrayInputStream implements java.util.function.Supplier<BufferedImage> {
        public final BufferedImage image;

        Stream(byte[] data, BufferedImage image) {
            super(data);
            this.image = image;
        }

        /** For other mods that read pictures (Custom Sky): they need not unpack them again. */
        @Override public BufferedImage get() {
            return image;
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
