package dev.fastpacks;

import dev.fastpacks.mix.Changes;
import dev.fastpacks.mixin.MinecraftAccessor;
import dev.fastpacks.mixin.ResourcePackEntryInvoker;
import dev.fastpacks.mixin.TextureManagerAccessor;
import dev.fastpacks.mixin.TextureMapAccessor;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.AbstractResourcePack;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.LanguageManager;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.ResourcePackRepository$Entry;
import net.minecraft.client.resources.SimpleReloadableResourceManager;
import net.minecraft.util.ResourceLocation;

/**
 * Other chosen packs in the running game. What differs is found, read and put together in the background while the game goes
 * on with the old packs; then the game reads from the new ones, and one step gives it the sheets of blocks and
 * items. Everything else follows in short slices. What cannot be done this way ends in the game's own complete reload.
 */
public final class LivePacks extends LiveSwap {
    private static final boolean ON = !"false".equals(System.getProperty("luka.livePacks"));

    /** Another choice was made meanwhile: this one is not wanted any more. */
    private static final class Newer extends Exception {
        Newer() {
            super(null, null, false, false);
        }
    }

    private static int wanted;
    private static boolean busy;
    private static volatile float progress = -1;
    /** The change the game is to take when it asks for its packs now. */
    private static LivePacks armed;

    private final int mine = wanted;
    private final List<PackStack.Pack> before = MixSlot.packs(), after = new ArrayList<PackStack.Pack>();
    private final List<Object> entries = new ArrayList<Object>(mc.getResourcePackRepository().getRepositoryEntries());
    private final List<IResourcePack> packs;
    private final SimpleReloadableResourceManager reading;
    private final IResourcePack mix;
    private int loads = MixSlot.loads();
    private boolean taken;
    private String unfit;
    private Changes changes;
    private Prepared files;
    private final Map<ResourceLocation, ReadySheet> sheets = new LinkedHashMap<ResourceLocation, ReadySheet>();
    private boolean ownSky;
    private final Queue<IResourceManagerReloadListener> rest = new ArrayDeque<IResourceManagerReloadListener>();

    /** The chosen packs are others now (the game's list and options already say so). Client thread only. */
    public static void apply() {
        wanted++;
        if (!ON) {
            Minecraft.getMinecraft().refreshResources();
            return;
        }
        if (busy) return;
        busy = true;
        progress = 0;
        LiveMix.alone(new Runnable() { @Override public void run() { begin(); } });
    }

    private static void begin() {
        final LivePacks change;
        try {
            change = new LivePacks();
        } catch (Throwable error) {
            FastPacks.LOG.warn("Packs: loading everything", error);
            over();
            Minecraft.getMinecraft().refreshResources();
            return;
        }
        Thread worker = new Thread("luka packs") {
            @Override public void run() {
                change.run();
            }
        };
        worker.setDaemon(true);
        worker.setPriority(Thread.NORM_PRIORITY - 1);
        worker.start();
    }

    private static void over() {
        busy = false;
        progress = -1;
        LiveMix.free();
    }

    private LivePacks() {
        ResourcePackRepository chosen = mc.getResourcePackRepository();
        List<IResourcePack> own = new ArrayList<IResourcePack>();
        for (Object o : chosen.getRepositoryEntries()) {
            ResourcePackRepository$Entry entry = (ResourcePackRepository$Entry) o;
            after.add(new PackStack.Pack(((ResourcePackEntryInvoker) entry).fastpacks$file()));
            own.add(entry.getResourcePack());
        }
        mix = LiveMix.pack() != null && own.remove(LiveMix.pack()) ? LiveMix.pack() : null;
        packs = MixSlot.with(own);
        reading = new SimpleReloadableResourceManager(((MinecraftAccessor) mc).fastpacks$sections());
        if (packs == null) unfit = "the game has not said which packs it reads";
        if (unfit == null) unfit = PackSwitch.problem(((MinecraftAccessor) mc).fastpacks$manager());
        if (unfit == null && listeners.isEmpty()) unfit = "nobody to tell about it was found";
    }

    private void run() {
        long from = System.nanoTime();
        boolean everything = false, newer = false;
        try {
            work();
            FastPacks.LOG.info("Packs: changed in {} ms, at most {} ms at once ({})", (System.nanoTime() - from) / 1000000, longest / 1000000, times);
        } catch (Throwable error) {
            Throwable why = error;
            if (why instanceof Newer) {
                newer = true;
                FastPacks.LOG.info("Packs: chosen anew while loading");
            } else if (why instanceof Over) FastPacks.LOG.info("Packs: everything was loaded meanwhile");
            else {
                everything = true;
                if (why instanceof Unfit || why instanceof ReadySheet.NotReady) FastPacks.LOG.info("Packs: loading everything, {}", why.getMessage());
                else FastPacks.LOG.warn("Packs: loading everything", why);
            }
        }
        final boolean reload = everything, again = newer;
        LiveMix.onGameThread(new Runnable() {
            @Override public void run() {
                Prepared.over();
                try {
                    if (reload && wanted == mine) mc.refreshResources();
                } finally {
                    if (wanted == mine && !again) over();
                    else begin();
                }
            }
        });
    }

    @Override void check() throws Exception {
        if (MixSlot.loads() != loads) throw new Over();
        if (!taken && wanted != mine) throw new Newer();
    }

    private long began;

    /** For the log: how long after the start this was reached. */
    private void mark(String what) {
        times.append(" | ").append((System.nanoTime() - began) / 1000000).append(" ms ").append(what).append(": ");
    }

    private void at(float done) throws Exception {
        progress = done;
        check();
    }

    @Override void work() throws Exception {
        if (unfit != null) throw new Unfit(unfit);
        long from = began = System.nanoTime();
        for (IResourcePack p : packs) if (!(p instanceof MixSlot)) reading.reloadResourcePack(p);
        else if (mix != null) reading.reloadResourcePack(mix);
        Map<String, Long> now = new PackStack(after).looks();
        changes = Changes.between(new PackStack(before).looks(), now);
        times.append("compared ").append((System.nanoTime() - from) / 1000000);
        FastPacks.LOG.info("Packs: {} to change", changes);
        files = new Prepared(reading);
        ownSky = changes.sky && hasSky();
        final boolean whole = changes.sheet || !changes.sprites.isEmpty();
        at(0.05F);
        if (!whole) early(free() / 3);
        if (whole) sheets(now.keySet());
        at(0.8F);
        mark("ready");
        game("packs", new Step() {
            @Override public void run() throws Exception {
                // the list is changed a moment before apply() is called
                if (!entries.equals(mc.getResourcePackRepository().getRepositoryEntries())) throw new Newer();
                armed = LivePacks.this;
                try {
                    mc.refreshResources();
                } finally {
                    armed = null;
                    ReadySheet.active = null;
                }
                loads = MixSlot.loads();
            }
        });
        if (!taken) return;
        final Queue<ResourceLocation> textures = new ArrayDeque<ResourceLocation>(), skies = new ArrayDeque<ResourceLocation>(), gone = new ArrayDeque<ResourceLocation>();
        game("", new Step() {
            @Override public void run() {
                Map<ResourceLocation, ITextureObject> all = ((TextureManagerAccessor) mc.getTextureManager()).fastpacks$textures();
                for (Map.Entry<ResourceLocation, ITextureObject> e : all.entrySet()) if (shows(e.getKey(), e.getValue(), changes)) textures.add(e.getKey());
                for (String path : changes.textures) if (path.contains("/sky/world") && !all.containsKey(new ResourceLocation(path))) textures.add(new ResourceLocation(path));
            }
        });
        sort(textures, skies, gone, reading);
        mark("shown, " + textures.size() + " pictures");
        int count = textures.size() + skies.size();
        load(textures, files);
        progress = count == 0 ? 0.95F : 0.8F + 0.15F * (count - skies.size()) / count;
        if (!changes.sounds.isEmpty() || changes.soundList) game("sounds", new Step() { @Override public void run() { sounds(changes); } });
        while (!rest.isEmpty()) game("", new Step() { @Override public void run() { tell(rest, System.nanoTime() + SLICE); } });
        files.earlyDone();
        mark("sky read");
        final Runnable sky = ownSky ? sky(files) : null;
        mark("sky");
        load(skies, files);
        if (sky != null) game("sky", new Step() { @Override public void run() { sky.run(); } });
        remove(gone);
    }

    private void sheets(Set<String> names) throws Exception {
        final Set<ResourceLocation> tiles = new LinkedHashSet<ResourceLocation>(), items = new LinkedHashSet<ResourceLocation>();
        boolean rules = false, own = false;
        for (String file : names) if (file.endsWith(".properties")) {
            rules |= file.contains("/ctm/");
            own |= file.contains("/cit/");
        }
        // connected textures and items of a name may also use pictures no block or item has
        for (String file : names) if (file.startsWith("assets/minecraft/") && file.endsWith(".png")) {
            ResourceLocation at = new ResourceLocation(file.substring(17));
            if (file.contains("/ctm/") || rules && beside(file, "assets/minecraft/textures/blocks/")) tiles.add(at);
            // pictures for items of a name may also be ones of armor or a glint: those never lie on the sheet
            else if ((file.contains("/cit/") || own && beside(file, "assets/minecraft/textures/items/")) && files.square(at, 256)) items.add(at);
        }
        final Map<ResourceLocation, Set<ResourceLocation>> pictures = new LinkedHashMap<ResourceLocation, Set<ResourceLocation>>();
        final int[] most = {0};
        game("", new Step() {
            @Override public void run() throws Exception {
                if (!ReadySheet.possible()) throw new Unfit("the game's sheets are loaded by other code (" + ReadySheet.hooks + ")");
                for (ResourceLocation which : new ResourceLocation[] {TextureMap.locationBlocksTexture, TextureMap.locationItemsTexture}) {
                    TextureMapAccessor map = sheet(which);
                    Set<ResourceLocation> all = new LinkedHashSet<ResourceLocation>();
                    for (String name : map.fastpacks$registered().keySet()) all.add(map.fastpacks$file(new ResourceLocation(name), 0));
                    all.addAll(which == TextureMap.locationBlocksTexture ? tiles : items);
                    pictures.put(which, all);
                }
                most[0] = Minecraft.getGLMaximumTextureSize();
            }
        });
        long pixels = 0;
        int count = 0;
        for (java.util.Iterator<Map.Entry<ResourceLocation, Set<ResourceLocation>>> i = pictures.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<ResourceLocation, Set<ResourceLocation>> e = i.next();
            boolean other = changes.sheet;
            for (String path : changes.sprites) if (!other) other = e.getValue().contains(new ResourceLocation(path));
            if (!other) {
                i.remove();
                continue;
            }
            for (java.util.Iterator<ResourceLocation> file = e.getValue().iterator(); file.hasNext(); ) if (!there(file.next())) file.remove();
            pixels += files.pixels(e.getValue());
            count += e.getValue().size();
        }
        long need = pixels * 6 + (64L << 20), free = free();
        FastPacks.LOG.info("Packs: {} pictures for the sheets, about {} MB, {} MB free", count, need >> 20, free >> 20);
        if (need > free) throw new Unfit("too little memory");
        early((free - need) / 2);
        mark("looked");
        long from = System.nanoTime();
        final float part = pictures.isEmpty() ? 0 : 0.7F / pictures.size();
        float start = 0.05F;
        for (final Map.Entry<ResourceLocation, Set<ResourceLocation>> e : pictures.entrySet()) {
            game("", new Step() {
                @Override public void run() {
                    TextureMap map = (TextureMap) mc.getTextureManager().getTexture(e.getKey());
                    int levels = ((TextureMapAccessor) map).fastpacks$mipmaps();
                    if (e.getKey() == TextureMap.locationBlocksTexture) levels = Math.max(levels, mc.gameSettings.mipmapLevels);
                    sheets.put(e.getKey(), new ReadySheet(map, files, e.getValue(), levels, most[0]));
                }
            });
            final float first = start;
            sheets.get(e.getKey()).make(new ReadySheet.Watch() {
                @Override public void at(float done) throws Exception { LivePacks.this.at(first + part * done); }
            });
            start += part;
        }
        times.append(", sheets in the background ").append((System.nanoTime() - from) / 1000000);
    }

    private static boolean beside(String file, String folder) {
        return file.startsWith(folder) && file.indexOf('/', folder.length()) < 0;
    }

    private boolean there(ResourceLocation file) {
        for (IResourcePack p : packs) if (p.resourceExists(file)) return true;
        return MixSlot.has(file);
    }

    /** A new sky is read while the sheet is made. */
    private void early(long room) {
        List<ResourceLocation> skies = new ArrayList<ResourceLocation>();
        for (String path : changes.textures) if (path.contains("/sky/world")) skies.add(new ResourceLocation(path));
        files.early(skies, room);
    }

    /** What the heap can still take, not counting what the next collection throws away. */
    private static long free() {
        long used = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) if (pool.getType() == MemoryType.HEAP) {
            MemoryUsage kept = pool.getCollectionUsage(), now = pool.getUsage();
            used += kept != null && kept.getUsed() > 0 ? Math.min(kept.getUsed(), now.getUsed()) : now.getUsed();
        }
        return Runtime.getRuntime().maxMemory() - used;
    }

    // ---- while the game asks for its packs

    /** The game would now load everything from {@code from}. True when only what differs was loaded instead. */
    public static boolean take(IReloadableResourceManager manager, List<IResourcePack> from) {
        LivePacks change = armed;
        armed = null;
        if (change == null) return false;
        try {
            if (!same(change.packs, from)) throw new Unfit("the game reads from other packs than were made ready");
            PackSwitch.say(manager, true);
            PackSwitch.to(manager, from);
            change.taken = true;
            change.commit();
            PackSwitch.tellOthers(manager);
            PackSwitch.say(manager, false);
            return true;
        } catch (Throwable error) {
            change.taken = false;
            ReadySheet.active = null;
            if (error instanceof Unfit) FastPacks.LOG.info("Packs: loading everything, {}", error.getMessage());
            else FastPacks.LOG.warn("Packs: loading everything", error);
            return false;
        }
    }

    /** The packs of the mods are made anew every time the game asks, all others are the same objects. */
    private static boolean same(List<IResourcePack> ready, List<IResourcePack> now) {
        if (ready.size() != now.size()) {
            FastPacks.LOG.info("Packs: {} instead of {}", names(now), names(ready));
            return false;
        }
        for (int i = 0; i < now.size(); i++) {
            IResourcePack a = ready.get(i), b = now.get(i);
            if (a == b) continue;
            if (a.getClass() != b.getClass() || a instanceof AbstractResourcePack || !String.valueOf(a.getPackName()).equals(b.getPackName())) {
                FastPacks.LOG.info("Packs: {} ({}) instead of {} ({})", b.getPackName(), b.getClass().getName(), a.getPackName(), a.getClass().getName());
                return false;
            }
        }
        return true;
    }

    private static List<String> names(List<IResourcePack> packs) {
        List<String> out = new ArrayList<String>();
        for (IResourcePack p : packs) out.add(p.getPackName() + " (" + p.getClass().getSimpleName() + ")");
        return out;
    }

    /** What has to change within one frame. */
    private void commit() {
        Queue<IResourceManagerReloadListener> now = new ArrayDeque<IResourceManagerReloadListener>();
        for (IResourceManagerReloadListener l : listeners) {
            if (l instanceof EntityRenderer ? !changes.shaders : !concerned(l, changes)) continue;
            if (ownSky && isSky(l)) continue;
            (l instanceof FontRenderer || l instanceof LanguageManager || isSky(l) ? rest : now).add(l);
        }
        for (Map.Entry<ResourceLocation, ReadySheet> e : sheets.entrySet()) {
            long from = System.nanoTime();
            TextureMap map = (TextureMap) mc.getTextureManager().getTexture(e.getKey());
            // an 8x8 picture lowers this for good, also after it is gone
            if (e.getKey() == TextureMap.locationBlocksTexture && mc.gameSettings.mipmapLevels > ((TextureMapAccessor) map).fastpacks$mipmaps()) map.setMipmapLevels(mc.gameSettings.mipmapLevels);
            ReadySheet.active = e.getValue();
            try {
                load(e.getKey(), map, files);
            } finally {
                ReadySheet.active = null;
            }
            times.append(", sheet ").append((System.nanoTime() - from) / 100000 / 10f);
        }
        tell(now, Long.MAX_VALUE);
        keepsWorld = !sheets.containsKey(TextureMap.locationBlocksTexture) && !changes.colours && !changes.rules;
        times.append(", world");
    }

    private static boolean keepsWorld;

    /** The game would now make all chunks of the world again. True when they can stay as they are. */
    public static boolean keepsWorld() {
        boolean keeps = keepsWorld;
        keepsWorld = false;
        return keeps;
    }

    // ---- the line on the screen

    /** How far the packs are, or null while none load. */
    public static String line() {
        float done = progress;
        return done < 0 ? null : "Loading packs " + (int) (done * 100) + " %";
    }

    public static void draw() {
        String line = line();
        if (line == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution size = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        mc.fontRendererObj.drawStringWithShadow(line, size.getScaledWidth() - mc.fontRendererObj.getStringWidth(line) - 3, size.getScaledHeight() - 11, 0xAAAAAA);
    }
}
