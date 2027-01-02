package dev.fastpacks;

import dev.fastpacks.mix.Changes;
import dev.fastpacks.mixin.MinecraftAccessor;
import dev.fastpacks.mixin.SoundHandlerAccessor;
import dev.fastpacks.mixin.TextureManagerAccessor;
import dev.fastpacks.mixin.TextureMapAccessor;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.LayeredTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.FoliageColorReloadListener;
import net.minecraft.client.resources.GrassColorReloadListener;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.LanguageManager;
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

    final Minecraft mc = Minecraft.getMinecraft();
    private final IResourcePack after;
    final List<IResourceManagerReloadListener> listeners = Listeners.of(mc.getResourceManager());
    private final File beforeFile, afterFile;
    private final int loads = MixSlot.loads();
    final StringBuilder times = new StringBuilder();
    long longest;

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
        if (MixSlot.loads() != loads) throw new Over();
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
        // the sheet of blocks and the sheet of items, each with the files of its pictures when it changes
        final Map<ResourceLocation, Set<ResourceLocation>> sheets = new LinkedHashMap<ResourceLocation, Set<ResourceLocation>>();
        final int[] levels = {0};
        final Queue<ResourceLocation> textures = new ArrayDeque<ResourceLocation>();
        game("packs", new Step() {
            @Override public void run() throws Exception {
                if (!MixSlot.put(after)) throw new Unfit("the mix has no place among the packs");
                Set<ResourceLocation> changed = new LinkedHashSet<ResourceLocation>();
                for (Collection<String> paths : java.util.Arrays.asList(changes.sprites, changes.textures)) for (String path : paths) changed.add(new ResourceLocation(path));
                for (ResourceLocation sheet : new ResourceLocation[] {TextureMap.locationBlocksTexture, TextureMap.locationItemsTexture}) {
                    TextureMapAccessor map = sheet(sheet);
                    Set<ResourceLocation> files = new LinkedHashSet<ResourceLocation>();
                    for (String name : map.fastpacks$registered().keySet()) files.add(map.fastpacks$file(new ResourceLocation(name), 0));
                    if (!changes.sheet && java.util.Collections.disjoint(files, changed)) continue;
                    // pictures the sheet gets now, too
                    for (ResourceLocation file : changed) if (file.getResourcePath().contains(sheet == TextureMap.locationBlocksTexture ? "/ctm/" : "/cit/")) files.add(file);
                    sheets.put(sheet, files);
                }
                levels[0] = Math.max(sheet(TextureMap.locationBlocksTexture).fastpacks$mipmaps(), mc.gameSettings.mipmapLevels);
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
        final boolean blocks = sheets.containsKey(TextureMap.locationBlocksTexture);
        final boolean ownSky = changes.sky && hasSky();
        final Queue<IResourceManagerReloadListener> rest = new ArrayDeque<IResourceManagerReloadListener>();
        for (IResourceManagerReloadListener l : listeners) if (concerned(l, changes) && !(ownSky && isSky(l))) rest.add(l);
        if (!sheets.isEmpty()) {
            long from = System.nanoTime();
            for (Map.Entry<ResourceLocation, Set<ResourceLocation>> e : sheets.entrySet()) ready.sprites(e.getValue(), e.getKey() == TextureMap.locationBlocksTexture ? levels[0] : 0);
            times.append(", read ").append((System.nanoTime() - from) / 1000000);
            // in one go: until its chunks are made anew the world shows wrong places of the new sheet
            game("sheet", new Step() {
                @Override public void run() {
                    // an 8x8 picture lowers this for good, also after it is gone
                    if (blocks && levels[0] > sheet(TextureMap.locationBlocksTexture).fastpacks$mipmaps()) ((TextureMap) mc.getTextureManager().getTexture(TextureMap.locationBlocksTexture)).setMipmapLevels(levels[0]);
                    for (ResourceLocation sheet : sheets.keySet()) load(sheet, mc.getTextureManager().getTexture(sheet), ready);
                    if (!blocks) return;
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
        if (changes.colours && !blocks) game("world", new Step() {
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

    final TextureMapAccessor sheet(ResourceLocation which) {
        return (TextureMapAccessor) mc.getTextureManager().getTexture(which);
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
        load(key, texture, ready);
        ready.forget(key);
    }

    /** Loads a picture or sheet from the files read beforehand. */
    final void load(ResourceLocation key, ITextureObject texture, Prepared ready) {
        TextureManager all = mc.getTextureManager();
        TextureManagerAccessor inside = (TextureManagerAccessor) all;
        IResourceManager from = inside.fastpacks$resources();
        inside.fastpacks$resources(ready);
        try {
            all.loadTexture(key, texture);
        } finally {
            inside.fastpacks$resources(from);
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

    // ---- the larger parts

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
    static boolean concerned(IResourceManagerReloadListener l, Changes c) {
        if (l instanceof TextureManager || l instanceof SoundHandler || l instanceof EntityRenderer) return false;
        if (l instanceof LanguageManager) return c.language;
        if (l instanceof FontRenderer) return c.fonts;
        if (l instanceof GrassColorReloadListener || l instanceof FoliageColorReloadListener) return c.colours;
        String name = l.getClass().getName();
        if (name.startsWith("dev.customcolors.")) return c.rules || c.fonts;
        if (name.startsWith("dev.customsky.")) return c.sky;
        return true;
    }
}
