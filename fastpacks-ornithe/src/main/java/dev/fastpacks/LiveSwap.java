package dev.fastpacks;

import dev.fastpacks.mix.Changes;
import dev.fastpacks.mixin.MinecraftAccessor;
import dev.fastpacks.mixin.SoundHandlerAccessor;
import dev.fastpacks.mixin.SpriteAccessor;
import dev.fastpacks.mixin.TextureManagerAccessor;
import dev.fastpacks.mixin.TextureMapAccessor;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.LayeredTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.FoliageColorReloadListener;
import net.minecraft.client.resources.GrassColorReloadListener;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.util.ResourceLocation;

/**
 * Puts another mix into the running game by loading only the files that differ. The files are compared and the pictures
 * read in the background; the game thread gets them in slices short enough not to be seen. Anything this class is not
 * sure about ends in the game's own complete reload, which is always right, only slow.
 */
public class LiveSwap {
    /** Set while the list of sounds is read again: the sound engine keeps running (see SoundManagerMixin). */
    public static boolean onlySoundList;
    /** How long the game thread works on a swap within one frame. */
    static final long SLICE = 4_000_000L;

    /** A piece of work for the game thread. */
    interface Step {
        void run() throws Exception;
    }

    /** This swap cannot be done in parts. */
    static final class Unfit extends Exception {
        Unfit(String why) {
            super(why, null, false, false);
        }
    }

    /** Everything was loaded anew meanwhile (another pack was chosen): nothing is left to do. */
    static final class Over extends Exception {
        Over() {
            super(null, null, false, false);
        }
    }

    private static final class Picture {
        final String name;
        final BufferedImage image;
        final AnimationMetadataSection animation;

        Picture(String name, BufferedImage image, AnimationMetadataSection animation) {
            this.name = name;
            this.image = image;
            this.animation = animation;
        }

        /** The side of one frame. */
        int side() {
            return image.getWidth();
        }

        boolean fits(TextureAtlasSprite slot) {
            // chests and signs lie on the sheet in a square of their longer side
            int side = animation == null ? Math.max(image.getWidth(), image.getHeight()) : side();
            return slot.getIconWidth() == slot.getIconHeight() && side > 0 && slot.getIconWidth() % side == 0;
        }
    }

    final Minecraft mc = Minecraft.getMinecraft();
    private final IResourcePack after;
    final List<IResourceManagerReloadListener> listeners = Listeners.of(mc.getResourceManager());
    private final File beforeFile, afterFile;
    private int made = ItemShapes.made();
    final StringBuilder times = new StringBuilder();
    long longest;
    /** Pictures on the sheet whose pixels are still kept, to be let go at the end. */
    private final Set<String> open = new LinkedHashSet<String>();

    /** For a change of the packs themselves. */
    LiveSwap() {
        this(null, null, null);
    }

    private LiveSwap(File beforeFile, File afterFile, IResourcePack after) {
        this.beforeFile = beforeFile;
        this.afterFile = afterFile;
        this.after = after;
    }

    /** Replaces the mix in {@code beforeFile} by {@code after} (either null: none); {@code then} runs when the game shows it. Client thread only. */
    static void start(File beforeFile, File afterFile, IResourcePack after, final Runnable then) {
        final LiveSwap swap = new LiveSwap(beforeFile, afterFile, after);
        Thread worker = new Thread("luka mix swap") {
            @Override public void run() {
                long from = System.nanoTime();
                try {
                    swap.work();
                    FastPacks.LOG.info("Pack Maker: mix changed in {} ms, at most {} ms at once ({})", (System.nanoTime() - from) / 1000000, swap.longest / 1000000, swap.times);
                } catch (Throwable error) {
                    Prepared.over();
                    if (error instanceof Over) {
                        LiveMix.onGameThread(then);
                        return;
                    }
                    if (error instanceof Unfit) FastPacks.LOG.info("Pack Maker: loading everything again, {}", error.getMessage());
                    else FastPacks.LOG.warn("Pack Maker: the mix could not be swapped, loading everything again", error);
                    LiveMix.onGameThread(new Runnable() { @Override public void run() { Minecraft.getMinecraft().refreshResources(); } });
                }
                Prepared.over();
                LiveMix.onGameThread(then);
            }
        };
        worker.setDaemon(true);
        worker.setPriority(Thread.NORM_PRIORITY - 1);
        worker.start();
    }

    /** Before every step: throws when it is not to be done any more. */
    void check() throws Exception {
        if (ItemShapes.made() != made) throw new Over();
    }

    /** Runs a step on the game thread and waits for it. */
    final void game(final String what, final Step step) throws Exception {
        final Throwable[] failed = {null};
        final CountDownLatch done = new CountDownLatch(1);
        LiveMix.onGameThread(new Runnable() {
            @Override public void run() {
                long from = System.nanoTime();
                try {
                    check();
                    step.run();
                } catch (Throwable error) {
                    failed[0] = error;
                } finally {
                    long took = System.nanoTime() - from;
                    longest = Math.max(longest, took);
                    if (took > 2000000 || !what.isEmpty()) times.append(times.length() == 0 ? "" : ", ").append(what.isEmpty() ? "part" : what).append(' ').append(took / 100000 / 10f);
                    done.countDown();
                }
            }
        });
        done.await();
        if (failed[0] instanceof Exception) throw (Exception) failed[0];
        if (failed[0] != null) throw new Exception(failed[0]);
    }

    void work() throws Exception {
        final Changes changes = Changes.between(beforeFile, afterFile);
        FastPacks.LOG.info("Pack Maker: {} to change", changes);
        if (listeners.isEmpty()) throw new Unfit("nobody to tell about it was found");
        FastPacks.LOG.debug("Pack Maker: {} listeners", listeners.size());
        if (changes.everything) throw new Unfit("the mix has files of an unknown kind");
        if (!ItemShapes.known() && !(changes.sprites.isEmpty() && !changes.sheet)) throw new Unfit("the shapes of items are not known");
        final Set<String> known = new HashSet<String>(), onSheet = new LinkedHashSet<String>();
        final Queue<ResourceLocation> textures = new ArrayDeque<ResourceLocation>();
        game("packs", new Step() {
            @Override public void run() throws Exception {
                if (!MixSlot.put(after)) throw new Unfit("the mix has no place among the packs");
                known.addAll(sheet().fastpacks$registered().keySet());
                for (Collection<String> paths : java.util.Arrays.asList(changes.sprites, changes.textures)) for (String path : paths) {
                    String name = "minecraft:" + (path.startsWith("textures/") ? path.substring(9, path.length() - 4) : path.substring(0, path.length() - 4));
                    if (known.contains(name)) onSheet.add(name);
                }
                Map<ResourceLocation, ITextureObject> all = ((TextureManagerAccessor) mc.getTextureManager()).fastpacks$textures();
                for (Map.Entry<ResourceLocation, ITextureObject> e : all.entrySet()) if (shows(e.getKey(), e.getValue(), changes)) textures.add(e.getKey());
                // a new sky is drawn at once: its pictures are not left to be read then
                for (String path : changes.textures) if (path.contains("/sky/world") && !all.containsKey(new ResourceLocation(path))) textures.add(new ResourceLocation(path));
            }
        });
        final Prepared ready = new Prepared(mc.getResourceManager());
        final Queue<ResourceLocation> skies = new ArrayDeque<ResourceLocation>(), gone = new ArrayDeque<ResourceLocation>();
        sort(textures, skies, gone, mc.getResourceManager());
        load(textures, ready);
        boolean sheet = changes.sheet;
        if (!sheet && !onSheet.isEmpty()) sheet = !sprites(onSheet, ready);
        final boolean whole = sheet;
        final boolean ownSky = changes.sky && hasSky();
        final Queue<IResourceManagerReloadListener> rest = new ArrayDeque<IResourceManagerReloadListener>();
        for (IResourceManagerReloadListener l : listeners) if (concerned(l, changes, whole) && !(ownSky && isSky(l))) rest.add(l);
        if (whole) {
            for (String path : changes.sprites) known.add("minecraft:" + path.substring(9, path.length() - 4));
            for (String path : changes.textures) if (path.contains("/ctm/") || path.contains("/cit/")) known.add("minecraft:" + path.substring(0, path.length() - 4));
            long from = System.nanoTime();
            ready.sprites(known, Math.max(sheet().fastpacks$mipmaps(), mc.gameSettings.mipmapLevels));
            ItemShapes.prepare(ready);
            times.append(", read ").append((System.nanoTime() - from) / 1000000);
            // in one go: until its chunks are made anew the world shows wrong places of the new sheet
            game("sheet", new Step() {
                @Override public void run() {
                    sheetAgain(ready);
                    tell(rest, Long.MAX_VALUE);
                    long from = System.nanoTime();
                    if (mc.renderGlobal != null && mc.theWorld != null) mc.renderGlobal.loadRenderers();
                    times.append(", world ").append((System.nanoTime() - from) / 100000 / 10f);
                }
            });
        }
        if (!changes.sounds.isEmpty() || changes.soundList) game("sounds", new Step() { @Override public void run() { sounds(changes); } });
        while (!rest.isEmpty()) game("", new Step() { @Override public void run() { tell(rest, System.nanoTime() + SLICE); } });
        final Runnable sky = ownSky ? sky(mc.getResourceManager()) : null;
        load(skies, ready);
        if (sky != null) game("sky", new Step() { @Override public void run() { sky.run(); } });
        remove(gone);
        if (changes.colours && !whole) game("world", new Step() {
            @Override public void run() {
                if (mc.renderGlobal == null || mc.theWorld == null) return;
                int x = (int) mc.thePlayer.posX, z = (int) mc.thePlayer.posZ, far = mc.gameSettings.renderDistanceChunks * 16 + 16;
                mc.renderGlobal.markBlockRangeForRenderUpdate(x - far, 0, z - far, x + far, 256, z + far);
            }
        });
    }

    /** Pictures only the old packs have go last: until then something may still draw them. Skies wait until all layers are there. */
    static void sort(Queue<ResourceLocation> textures, Queue<ResourceLocation> skies, Queue<ResourceLocation> gone, IResourceManager from) {
        for (java.util.Iterator<ResourceLocation> i = textures.iterator(); i.hasNext(); ) {
            ResourceLocation key = i.next();
            Queue<ResourceLocation> other = !key.getResourcePath().startsWith("textures/") && !exists(key, from) ? gone : key.getResourcePath().contains("/sky/world") ? skies : null;
            if (other == null) continue;
            other.add(key);
            i.remove();
        }
    }

    final void remove(final Queue<ResourceLocation> gone) throws Exception {
        if (!gone.isEmpty()) game("", new Step() {
            @Override public void run() {
                for (ResourceLocation key : gone) if (mc.getTextureManager().getTexture(key) != null) mc.getTextureManager().deleteTexture(key);
            }
        });
    }

    /** Loads pictures of their own, a few at a time: skies are large. */
    final void load(Queue<ResourceLocation> textures, final Prepared ready) throws Exception {
        Queue<ResourceLocation> next = some(textures);
        java.util.concurrent.CountDownLatch read = ready.textures(next);
        while (!next.isEmpty()) {
            final Queue<ResourceLocation> some = next;
            read.await();
            // the next ones are read while these go into the game
            next = some(textures);
            read = ready.textures(next);
            while (!some.isEmpty()) game("", new Step() {
                @Override public void run() {
                    long end = System.nanoTime() + SLICE;
                    do reload(some.poll(), ready); while (!some.isEmpty() && System.nanoTime() < end);
                }
            });
        }
    }

    private static Queue<ResourceLocation> some(Queue<ResourceLocation> from) {
        Queue<ResourceLocation> some = new ArrayDeque<ResourceLocation>();
        // pictures of a sky take up to 50 MB each while they are read
        while (!from.isEmpty() && some.size() < (from.peek().getResourcePath().contains("/sky/") ? 4 : 24)) some.add(from.poll());
        return some;
    }

    /** Lets others that wait for resource packs load their files, until all have or the time is over. */
    final void tell(Queue<IResourceManagerReloadListener> rest, long end) {
        while (!rest.isEmpty()) {
            IResourceManagerReloadListener l = rest.poll();
            long from = System.nanoTime();
            l.onResourceManagerReload(mc.getResourceManager());
            long now = System.nanoTime(), took = now - from;
            if (took > 1000000) times.append(times.length() == 0 ? "" : ", ").append(name(l)).append(' ').append(took / 100000 / 10f);
            if (now >= end) return;
        }
    }

    private static String name(Object listener) {
        String n = listener.getClass().getName();
        return n.substring(n.lastIndexOf('.') + 1);
    }

    final TextureMapAccessor sheet() {
        return (TextureMapAccessor) mc.getTextureMapBlocks();
    }

    // ---- pictures of their own

    static boolean shows(ResourceLocation key, ITextureObject texture, Changes changes) {
        if (changes.shows(key.getResourceDomain(), key.getResourcePath())) return true;
        if (texture instanceof LayeredTexture) for (Object layer : ((LayeredTexture) texture).layeredTextureNames) if (layer != null) {
            ResourceLocation name = new ResourceLocation((String) layer);
            if (changes.shows(name.getResourceDomain(), name.getResourcePath())) return true;
        }
        return false;
    }

    private void reload(ResourceLocation key, Prepared ready) {
        TextureManager all = mc.getTextureManager();
        ITextureObject texture = all.getTexture(key);
        // one that was missing until now is not tried again by itself
        if (texture == null || texture == TextureUtil.missingTexture) texture = new SimpleTexture(key);
        TextureManagerAccessor inside = (TextureManagerAccessor) all;
        IResourceManager from = inside.fastpacks$resources();
        inside.fastpacks$resources(ready);
        try {
            all.loadTexture(key, texture);
        } finally {
            inside.fastpacks$resources(from);
            ready.forget(key);
        }
    }

    private static boolean exists(ResourceLocation key, IResourceManager from) {
        try {
            from.getResource(key).getInputStream().close();
            return true;
        } catch (Exception gone) {
            return false;
        }
    }

    // ---- pictures on the sheet of blocks and items

    /** Changes pictures where they lie on the sheet. False when the sheet has to be put together again. */
    private boolean sprites(Set<String> names, Prepared ready) throws Exception {
        final Set<String> all = new LinkedHashSet<String>(names);
        final List<ItemShapes.Shape> shapes = new ArrayList<ItemShapes.Shape>();
        // an item is cut out of all its pictures: a potion of the bottle and what is in it
        for (ItemShapes.Shape s : ItemShapes.showing(names)) {
            shapes.add(s);
            all.addAll(s.sprites());
        }
        ready.sprites(all, sheet().fastpacks$mipmaps());
        final Map<String, Picture> pictures = new HashMap<String, Picture>();
        for (String name : all) {
            Picture p = read(name, ready);
            if (p == null) return false;
            pictures.put(name, p);
        }
        final boolean[] fits = {true};
        game("", new Step() {
            @Override public void run() {
                Room room = null;
                for (Picture p : pictures.values()) {
                    TextureAtlasSprite slot = sheet().fastpacks$uploaded().get(p.name);
                    if (slot == null) { fits[0] = false; return; }
                    if (p.fits(slot)) continue;
                    // a larger picture of an item can move to a free place; those of blocks are all over the world's meshes
                    if (!p.name.startsWith("minecraft:items/") || p.animation == null && p.image.getWidth() != p.image.getHeight()) { fits[0] = false; return; }
                    if (room == null) room = new Room(sheet().fastpacks$uploaded().values());
                    if (!room.move(p.side())) { fits[0] = false; return; }
                }
            }
        });
        if (!fits[0]) return false;
        final Queue<String> left = new ArrayDeque<String>(all);
        final Set<String> placed = new HashSet<String>();
        while (!left.isEmpty() || !shapes.isEmpty()) game("", new Step() {
            @Override public void run() throws Exception {
                long end = System.nanoTime() + SLICE;
                List<TextureAtlasSprite> now = new ArrayList<TextureAtlasSprite>();
                boolean items = false;
                do {
                    ItemShapes.Shape ready = null;
                    for (ItemShapes.Shape s : shapes) if (placed.containsAll(s.sprites())) { ready = s; break; }
                    if (ready != null) {
                        shapes.remove(ready);
                        if (!ItemShapes.remake(mc.getRenderItem().getItemModelMesher().getModelManager(), mc.getResourceManager(), ready)) throw new Unfit("an item has no shape");
                        items = true;
                    } else if (!left.isEmpty()) {
                        String name = left.poll();
                        now.add(place(pictures.get(name)));
                        placed.add(name);
                    } else break;
                } while (System.nanoTime() < end);
                if (items) mc.getRenderItem().getItemModelMesher().rebuildCache();
                Renderer.changed(mc.getTextureMapBlocks(), now);
            }
        });
        game("", new Step() {
            @Override public void run() {
                // as after a complete reload: only pictures that move keep their pixels
                for (String name : open) {
                    TextureAtlasSprite s = sheet().fastpacks$uploaded().get(name);
                    if (s != null && !s.hasAnimationMetadata()) s.clearFramesTextureData();
                }
            }
        });
        return true;
    }

    private static Picture read(String name, IResourceManager from) {
        try {
            IResource r = from.getResource(Prepared.file(name));
            BufferedImage image = TextureUtil.readBufferedImage(r.getInputStream());
            return new Picture(name, image, (AnimationMetadataSection) r.getMetadata("animation"));
        } catch (Exception broken) {
            return null;
        }
    }

    /** Draws a picture into its slot of the sheet, whole pixels larger when the slot is larger. */
    private TextureAtlasSprite place(Picture p) throws Exception {
        TextureMapAccessor sheet = sheet();
        TextureAtlasSprite slot = sheet.fastpacks$uploaded().get(p.name);
        SpriteAccessor inside = (SpriteAccessor) slot;
        int size = slot.getIconWidth(), levels = sheet.fastpacks$mipmaps();
        boolean fits = p.fits(slot);
        if (!fits) {
            Room room = new Room(sheet.fastpacks$uploaded().values());
            size = p.side();
            if (!room.move(size)) throw new Unfit("no room on the sheet");
            LEFT.add(new int[] {slot.getOriginX(), slot.getOriginY(), slot.getIconWidth()});
            BufferedImage[] images = new BufferedImage[1 + levels];
            images[0] = p.image;
            slot.loadSprite(images, p.animation);
            slot.initSprite(room.width, room.height, room.x, room.y, false);
        } else {
            BufferedImage[] images = new BufferedImage[1 + levels];
            images[0] = p.image;
            slot.loadSprite(images, p.animation);
            int side = slot.getIconWidth();
            if (side != size) {
                List<int[][]> frames = inside.fastpacks$frames();
                for (int[][] frame : frames) if (frame != null) frame[0] = larger(frame[0], side, size);
                slot.setIconWidth(size);
                slot.setIconHeight(size);
            }
        }
        inside.fastpacks$between(null);
        slot.generateMipmaps(levels);
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        TextureUtil.uploadTextureMipmap(slot.getFrameTextureData(0), size, size, slot.getOriginX(), slot.getOriginY(), false, false);
        List<TextureAtlasSprite> moving = sheet.fastpacks$animated();
        moving.remove(slot);
        if (slot.hasAnimationMetadata()) moving.add(slot);
        open.add(p.name);
        return slot;
    }

    private static int[] larger(int[] from, int side, int size) {
        int k = size / side;
        int[] out = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) out[y * size + x] = from[y / k * side + x / k];
        return out;
    }

    /** The places on the sheet that no picture has. */
    private static final class Room {
        private static final int CELL = 16;
        int width, height, x, y;
        private boolean[] taken = {};
        private int across, down;

        Room(Collection<TextureAtlasSprite> sprites) {
            for (TextureAtlasSprite s : sprites) if (s.getMaxU() > s.getMinU() && s.getMaxV() > s.getMinV()) {
                // the edges are drawn in by a hundredth of a pixel
                width = Integer.highestOneBit(Math.round((s.getIconWidth() - 0.02F) / (s.getMaxU() - s.getMinU())) + 8);
                height = Integer.highestOneBit(Math.round((s.getIconHeight() - 0.02F) / (s.getMaxV() - s.getMinV())) + 8);
                break;
            }
            across = width / CELL;
            down = height / CELL;
            taken = new boolean[across * down];
            for (TextureAtlasSprite s : sprites) take(s.getOriginX(), s.getOriginY(), s.getIconWidth(), s.getIconHeight());
            for (int[] old : LEFT) take(old[0], old[1], old[2], old[2]);
        }

        private void take(int x, int y, int w, int h) {
            for (int b = y / CELL; b <= (y + h - 1) / CELL && b < down; b++) for (int a = x / CELL; a <= (x + w - 1) / CELL && a < across; a++) taken[b * across + a] = true;
        }

        /** Takes a free square of this side, if there is one. */
        boolean move(int side) {
            if (side < CELL || Integer.bitCount(side) != 1) return false;
            int n = side / CELL;
            for (int b = 0; b + n <= down; b += n) next: for (int a = 0; a + n <= across; a += n) {
                for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) if (taken[(b + j) * across + a + i]) continue next;
                x = a * CELL;
                y = b * CELL;
                take(x, y, side, side);
                return true;
            }
            return false;
        }
    }

    /** Places pictures moved away from: something may still show them, so they are not given to another one until the sheet is made again. */
    private static final List<int[]> LEFT = new ArrayList<int[]>();

    /** The sheet was put together again: every place is given out anew. */
    static void newSheet() {
        LEFT.clear();
    }

    // ---- the larger parts

    final void sheetAgain(IResourceManager ready) {
        // an 8x8 picture lowers this for good, also after it is gone
        if (mc.gameSettings.mipmapLevels > sheet().fastpacks$mipmaps()) mc.getTextureMapBlocks().setMipmapLevels(mc.gameSettings.mipmapLevels);
        for (Class<?> next : new Class<?>[] {ModelManager.class, RenderItem.class, BlockRendererDispatcher.class, RenderGlobal.class})
            for (IResourceManagerReloadListener l : listeners) if (next.isInstance(l)) {
                long from = System.nanoTime();
                l.onResourceManagerReload(l instanceof ModelManager ? ready : mc.getResourceManager());
                times.append(", ").append(name(l)).append(' ').append((System.nanoTime() - from) / 100000 / 10f);
            }
        made = ItemShapes.made();
    }

    final void sounds(Changes changes) {
        SoundHandler sounds = mc.getSoundHandler();
        try {
            Object manager = ((SoundHandlerAccessor) sounds).fastpacks$manager(), engine = null;
            for (Field f : manager.getClass().getDeclaredFields()) if (paulscode.sound.SoundSystem.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                engine = f.get(manager);
            }
            // the engine keeps every sound it has played under its name
            if (engine != null) for (String path : changes.sounds) ((paulscode.sound.SoundSystem) engine).unloadSound(path.indexOf(':') < 0 ? "minecraft:" + path : path);
            // the list only has to be read again when a sound is there or missing that was not before
            if (engine != null && !changes.soundList && allKnown(changes.sounds)) return;
            onlySoundList = true;
            sounds.onResourceManagerReload(mc.getResourceManager());
        } catch (IllegalAccessException error) {
            onlySoundList = false;
            sounds.onResourceManagerReload(mc.getResourceManager());
        } finally {
            onlySoundList = false;
        }
    }

    /** Whether the game itself has all of these sounds. */
    private boolean allKnown(Set<String> sounds) {
        for (String path : sounds) if (!((MinecraftAccessor) mc).fastpacks$own().resourceExists(new ResourceLocation(path))) return false;
        return true;
    }

    static boolean isSky(Object listener) {
        return listener.getClass().getName().equals("dev.customsky.CustomSky");
    }

    /** Whether the custom sky can read its layers in the background. */
    final boolean hasSky() {
        for (Object l : listeners) if (isSky(l)) try {
            l.getClass().getMethod("prepare", IResourceManager.class);
            return true;
        } catch (NoSuchMethodException older) {
            return false;
        }
        return false;
    }

    /** Reads the layers of the custom sky here in the background. */
    final Runnable sky(IResourceManager from) throws Exception {
        for (Object l : listeners) if (isSky(l)) return (Runnable) l.getClass().getMethod("prepare", IResourceManager.class).invoke(null, from);
        return null;
    }

    /** Whether something that waits for resource packs has to look at them again. */
    static boolean concerned(IResourceManagerReloadListener l, Changes c, boolean sheet) {
        if (l instanceof TextureManager || l instanceof SoundHandler || l instanceof ModelManager || l instanceof RenderItem || l instanceof BlockRendererDispatcher
                || l instanceof RenderGlobal || l instanceof EntityRenderer) return false;
        if (l instanceof LanguageManager) return c.language;
        if (l instanceof FontRenderer) return c.fonts;
        if (l instanceof GrassColorReloadListener || l instanceof FoliageColorReloadListener) return c.colours;
        String name = l.getClass().getName();
        if (name.startsWith("dev.customcolors.")) return c.rules || c.fonts;
        if (name.startsWith("dev.customsky.")) return c.sky;
        return true;
    }

    /** The Vulkan renderer remembers which pictures are see-through. */
    private static final class Renderer {
        private static java.lang.reflect.Method changed;
        private static boolean looked, own;

        static void changed(TextureMap sheet, List<TextureAtlasSprite> sprites) {
            if (sprites.isEmpty()) return;
            try {
                if (!looked) {
                    looked = true;
                    try {
                        changed = Class.forName("dev.lukarender.api.RendererApi").getMethod("itemPicturesChanged");
                        own = true;
                    } catch (ClassNotFoundException otherRenderer) {
                        changed = Class.forName("yt.ren.astatine.render.geometry.ItemMeshes").getMethod("picturesChanged", TextureMap.class, List.class);
                    }
                }
                if (own) changed.invoke(null);
                else if (changed != null) changed.invoke(null, sheet, sprites);
            } catch (ClassNotFoundException | NoSuchMethodException without) {
                changed = null;
                own = false;
            } catch (Exception error) {
                FastPacks.reportOnce("renderer's pictures", error);
            }
        }
    }
}
