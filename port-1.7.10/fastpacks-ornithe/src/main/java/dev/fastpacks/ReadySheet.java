package dev.fastpacks;

import dev.fastpacks.mixin.SpriteAccessor;
import dev.fastpacks.mixin.TextureMapAccessor;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.StitcherException;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureClock;
import net.minecraft.client.renderer.texture.TextureCompass;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.resources.data.TextureMetadataSection;
import net.minecraft.util.ResourceLocation;

/**
 * One of the game's two sheets (blocks, items) put together in the background from other packs. Blocks and items keep their
 * pictures' objects for good, so here every picture has a double: it is loaded, made smaller and given its place, and when the
 * game's sheet loads, the real one takes everything over from it (see SheetMixin and SpriteMixin).
 */
public final class ReadySheet {
    /** While the game's sheet loads from here; client thread only. */
    public static ReadySheet active;

    // the places in the game's code where this class steps in: all of them have to be there
    public static final int ADD = 1, STITCH = 2, SLOTS = 4, WIDTH = 8, HEIGHT = 16, LOAD = 32, MIPMAPS = 64, ALL = 127;
    public static int hooks;

    private static final int BATCH = 96;

    /** Told how far it is; may throw to end the work. */
    interface Watch {
        void at(float done) throws Exception;
    }

    /** The game's sheet has to be made the long way. */
    static final class NotReady extends RuntimeException {
        NotReady(String why) {
            super(why, null, false, false);
        }
    }

    private final TextureMapAccessor map;
    private final Prepared files;
    private final Collection<ResourceLocation> pictures;
    private final int most, missingSide;
    private final boolean aniso;
    /** By file: some mods give their pictures names that do not say where they are. */
    private final Map<ResourceLocation, TextureAtlasSprite> doubles = new LinkedHashMap<ResourceLocation, TextureAtlasSprite>();
    /** Pictures that are of a class of their own (they load in another way), by file. */
    private final Map<ResourceLocation, Class<?>> kinds = new HashMap<ResourceLocation, Class<?>>();
    /** The game's pictures that have been given their double's. */
    private final Map<TextureAtlasSprite, TextureAtlasSprite> taken = new IdentityHashMap<TextureAtlasSprite, TextureAtlasSprite>();
    private TextureAtlasSprite missing;
    private int levels, width, height;

    /** Client thread only. @param pictures the files that may be wanted, @param most the largest side a sheet may have */
    ReadySheet(TextureMap sheet, Prepared files, Collection<ResourceLocation> pictures, int levels, int most) {
        this.files = files;
        this.pictures = pictures;
        this.levels = levels;
        this.most = most;
        map = (TextureMapAccessor) sheet;
        aniso = map.fastpacks$anisotropy() > 1;
        missingSide = aniso ? 32 : 16;
        for (Map.Entry<String, TextureAtlasSprite> e : map.fastpacks$registered().entrySet()) {
            Class<?> kind = e.getValue().getClass();
            if (kind != TextureAtlasSprite.class && kind != TextureClock.class && kind != TextureCompass.class) kinds.put(map.fastpacks$file(new ResourceLocation(e.getKey()), 0), kind);
        }
    }

    /** Whether the game's code has every place this class needs, seen when the game loaded its sheets at the start. */
    static boolean possible() {
        return hooks == ALL;
    }

    // ---- in the background

    void make(Watch watch) throws Exception {
        List<ResourceLocation> all = new ArrayList<ResourceLocation>(pictures);
        int smallest = 1 << levels;
        java.util.concurrent.CountDownLatch read = files.ahead(all.subList(0, Math.min(all.size(), BATCH)), levels);
        for (int at = 0; at < all.size(); at += BATCH) {
            watch.at((float) at / all.size());
            List<ResourceLocation> some = all.subList(at, Math.min(all.size(), at + BATCH));
            read.await();
            // the next ones are read while these are taken over
            if (at + BATCH < all.size()) read = files.ahead(all.subList(at + BATCH, Math.min(all.size(), at + 2 * BATCH)), levels);
            for (ResourceLocation file : some) {
                TextureAtlasSprite sprite = sprite(file);
                if (!load(file, sprite)) continue;
                doubles.put(file, sprite);
                smallest = Math.min(smallest, Math.min(sprite.getIconWidth(), sprite.getIconHeight()));
            }
            // those of a class of their own look at the picture once more when the game loads them
            List<ResourceLocation> done = new ArrayList<ResourceLocation>(some);
            done.removeAll(kinds.keySet());
            files.pixelsTaken(done);
        }
        watch.at(1);
        levels = Math.min(levels, 31 - Integer.numberOfLeadingZeros(Math.max(1, smallest)));
        for (TextureAtlasSprite sprite : doubles.values()) sprite.generateMipmaps(levels);
        files.blended();
        missing = SpriteAccessor.fastpacks$make("missingno");
        missing.setIconWidth(missingSide);
        missing.setIconHeight(missingSide);
        Stitcher stitcher = new Stitcher(most, most, true, 0, levels);
        for (TextureAtlasSprite sprite : doubles.values()) stitcher.addSprite(sprite);
        stitcher.addSprite(missing);
        try {
            stitcher.doStitch();
        } catch (StitcherException full) {
            throw new NotReady("the pictures do not fit on one sheet");
        }
        stitcher.getStichSlots();
        width = stitcher.getCurrentWidth();
        height = stitcher.getCurrentHeight();
    }

    private TextureAtlasSprite sprite(ResourceLocation file) {
        Class<?> kind = kinds.get(file);
        if (kind == null) return SpriteAccessor.fastpacks$make(file.toString());
        try {
            Constructor<?> make = kind.getDeclaredConstructor(String.class);
            make.setAccessible(true);
            return (TextureAtlasSprite) make.newInstance(file.toString());
        } catch (Exception other) {
            throw new NotReady("an unknown kind of picture, " + kind.getName());
        }
    }

    /** As the game's sheet does it; false: the picture cannot be read and the missing one stands for it. */
    private boolean load(ResourceLocation name, TextureAtlasSprite sprite) throws Exception {
        try {
            IResource file = files.getResource(name);
            BufferedImage[] images = new BufferedImage[1 + levels];
            java.io.InputStream in = file.getInputStream();
            images[0] = in instanceof Prepared.Stream ? ((Prepared.Stream) in).image : javax.imageio.ImageIO.read(in);
            TextureMetadataSection texture = (TextureMetadataSection) file.getMetadata("texture");
            if (texture != null && !texture.getListMipmaps().isEmpty()) throw new NotReady(name + " has smaller versions of its own");
            sprite.loadSprite(images, (AnimationMetadataSection) file.getMetadata("animation"), aniso);
            return true;
        } catch (NotReady unfit) {
            throw unfit;
        } catch (Exception broken) {
            // the game's reader throws IOExceptions its methods do not tell of
            if (broken instanceof IOException || broken instanceof RuntimeException) return false;
            throw broken;
        }
    }

    // ---- on the client thread: the game's sheet loads

    /** Gives the game's own picture what its double has; false when there is none. */
    public boolean fill(TextureAtlasSprite real) {
        ResourceLocation file = map.fastpacks$file(new ResourceLocation(real.getIconName()), 0);
        TextureAtlasSprite from = doubles.get(file);
        if (from == null || kinds.containsKey(file) && !fields(from, real)) return false;
        SpriteAccessor to = (SpriteAccessor) real, ready = (SpriteAccessor) from;
        to.fastpacks$frames(ready.fastpacks$frames());
        to.fastpacks$animation(ready.fastpacks$animation());
        to.fastpacks$smooth(aniso);
        to.fastpacks$frame(0);
        to.fastpacks$ticks(0);
        real.setIconWidth(from.getIconWidth());
        real.setIconHeight(from.getIconHeight());
        taken.put(real, from);
        return true;
    }

    /** What a kind of picture has besides the usual. */
    private boolean fields(TextureAtlasSprite from, TextureAtlasSprite to) {
        if (from.getClass() != to.getClass()) return false;
        try {
            for (Class<?> type = from.getClass(); type != TextureAtlasSprite.class; type = type.getSuperclass()) for (Field f : type.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                f.set(to, f.get(from));
            }
            return true;
        } catch (IllegalAccessException closed) {
            return false;
        }
    }

    public boolean has(TextureAtlasSprite real) {
        return taken.containsKey(real);
    }

    /** The game would now give {@code wanted} their places. */
    public void check(Collection<TextureAtlasSprite> wanted, int levels) {
        List<String> others = new ArrayList<String>();
        for (TextureAtlasSprite sprite : wanted) if (!taken.containsKey(sprite) && others.size() < 6) others.add(sprite.getIconName());
        if (!others.isEmpty()) throw new NotReady("not ready are " + others);
        if (levels != this.levels) throw new NotReady(levels + " smaller versions instead of " + this.levels);
    }

    public List<TextureAtlasSprite> slots(Collection<TextureAtlasSprite> wanted, TextureAtlasSprite missing) {
        List<TextureAtlasSprite> out = new ArrayList<TextureAtlasSprite>(wanted);
        for (TextureAtlasSprite sprite : wanted) place(sprite, taken.get(sprite));
        place(missing, this.missing);
        out.add(missing);
        return out;
    }

    private void place(TextureAtlasSprite sprite, TextureAtlasSprite as) {
        sprite.initSprite(width, height, as.getOriginX(), as.getOriginY(), ((SpriteAccessor) as).fastpacks$rotated());
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }
}
