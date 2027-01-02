package dev.fastpacks;

import dev.fastpacks.mixin.SheetInvoker;
import dev.fastpacks.mixin.SpriteAccessor;
import dev.fastpacks.mixin.TextureMapAccessor;
import java.lang.reflect.Constructor;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.renderer.texture.TextureCompass;
import net.minecraft.client.renderer.texture.TextureClock;
import net.minecraft.client.Minecraft;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockModelShapes;
import net.minecraft.client.renderer.StitcherException;
import net.minecraft.client.renderer.texture.IIconCreator;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IResource;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.client.resources.data.TextureMetadataSection;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.IRegistry;
import net.minecraft.util.ResourceLocation;

/**
 * The sheet of blocks and items for other packs, put together beforehand in the background with all models made from it.
 * While it is {@link #active} the game's own sheet loads as usual, with everyone who has a say in it, but takes the
 * pictures and their places from here instead of making them.
 */
public final class ReadySheet extends TextureMap {
    /** The game's sheet cannot be made from what is ready. */
    public static final class NotReady extends RuntimeException {
        NotReady(String why) {
            super(why, null, false, false);
        }
    }

    /** Told how far it is. */
    interface Watch {
        void at(float done) throws Exception;
    }

    /** What the game's sheet takes its pictures from while it loads. Client thread only. */
    public static ReadySheet active;
    /** Every name that was ever on the game's sheet: with other packs some come back that no list of files has. */
    public static final Set<String> SEEN = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** The thread that makes models from pictures the game's sheet still needs. */
    private static volatile Thread baking;

    // the places in the game's code where this class steps in: all of them have to be there
    public static final int REGISTER = 1, ADD = 2, STITCH = 4, SLOTS = 8, WIDTH = 16, HEIGHT = 32, LOAD = 64, MIPMAPS = 128, MODELS = 256, ALL = 511;
    public static int hooks;

    private static final int BATCH = 96;
    private static final ModelResourceLocation MISSING = new ModelResourceLocation("builtin/missing", "missing");

    private final Prepared files;
    private final Collection<String> more;
    private final int most;
    private final Watch watch;
    private final Map<String, TextureAtlasSprite> sprites = new LinkedHashMap<String, TextureAtlasSprite>();
    private final Map<TextureAtlasSprite, Boolean> placed = new IdentityHashMap<TextureAtlasSprite, Boolean>();
    /** Pictures that are of a class of their own (they load in another way), by name. */
    private final Map<String, Class<?>> kinds = new HashMap<String, Class<?>>();
    /** Pictures that others made anew when the game's sheet loaded, with ours that they stand for. */
    private final Map<TextureAtlasSprite, TextureAtlasSprite> others = new IdentityHashMap<TextureAtlasSprite, TextureAtlasSprite>();
    private Set<String> ofModels = new LinkedHashSet<String>();
    private int levels, width, height;
    private IRegistry<ModelResourceLocation, IBakedModel> models;
    public ItemShapes.Made shapes;
    private final long[] times = new long[3];
    /** How long the parts of {@link #make} took, for the log. */
    String took = "";

    /** Client thread only. @param more names of pictures that may be wanted besides those of the models, @param most the largest side a sheet may have */
    ReadySheet(Prepared files, Collection<String> more, int levels, int most, Watch watch) {
        super("textures");
        this.files = files;
        this.more = more;
        this.levels = levels;
        this.most = most;
        this.watch = watch;
        for (Map.Entry<String, TextureAtlasSprite> e : ((TextureMapAccessor) Minecraft.getMinecraft().getTextureMapBlocks()).fastpacks$registered().entrySet()) {
            Class<?> kind = e.getValue().getClass();
            if (kind != TextureAtlasSprite.class && kind != TextureClock.class && kind != TextureCompass.class) kinds.put(e.getKey(), kind);
        }
    }

    private TextureAtlasSprite sprite(ResourceLocation name) {
        Class<?> kind = kinds.get(name.toString());
        if (kind == null) return SpriteAccessor.fastpacks$make(name);
        try {
            Constructor<?> make = kind.getDeclaredConstructor(String.class);
            make.setAccessible(true);
            return (TextureAtlasSprite) make.newInstance(name.toString());
        } catch (Exception other) {
            throw new NotReady("an unknown kind of picture, " + kind.getName());
        }
    }

    /** Reads the pictures, gives them their places and makes the models; not on the client thread. */
    void make(BlockModelShapes shapes) {
        baking = Thread.currentThread();
        try {
            long from = System.nanoTime();
            models = new ModelBakery(files, this, shapes).setupModelRegistry();
            took = "model files " + (times[0] - from) / 1000000 + ", pictures " + (times[1] - times[0]) / 1000000 + ", places " + (times[2] - times[1]) / 1000000 + ", models " + (System.nanoTime() - times[2]) / 1000000;
        } finally {
            baking = null;
        }
    }

    /** Which model a block shows, once {@link #make} is through. */
    Function<IBlockState, IBakedModel> models(BlockModelShapes shapes) {
        final Map<IBlockState, ModelResourceLocation> names = shapes.getBlockStateMapper().putAllStateModelLocations();
        final IBakedModel missing = models.getObject(MISSING);
        return new Function<IBlockState, IBakedModel>() {
            @Override public IBakedModel apply(IBlockState state) {
                IBakedModel model = models.getObject(names.get(state));
                return model == null ? missing : model;
            }
        };
    }

    // ---- in the background: what the model maker asks its sheet for

    @Override public TextureAtlasSprite registerSprite(ResourceLocation name) {
        TextureAtlasSprite known = sprites.get(name.toString());
        if (known == null) sprites.put(name.toString(), known = sprite(name));
        return known;
    }

    @Override public TextureAtlasSprite getAtlasSprite(String name) {
        TextureAtlasSprite known = sprites.get(name);
        return known == null ? getMissingSprite() : known;
    }

    @Override public void loadSprites(IResourceManager from, IIconCreator creator) {
        creator.registerSprites(this);
        times[0] = System.nanoTime();
        ofModels = new LinkedHashSet<String>(sprites.keySet());
        for (String name : more) registerSprite(new ResourceLocation(name));
        List<String> names = new ArrayList<String>(sprites.keySet());
        List<TextureAtlasSprite> loaded = new ArrayList<TextureAtlasSprite>();
        int smallest = 1 << levels;
        try {
            java.util.concurrent.CountDownLatch read = files.ahead(names.subList(0, Math.min(names.size(), BATCH)), levels);
            for (int at = 0; at < names.size(); at += BATCH) {
                watch.at((float) at / names.size());
                List<String> some = names.subList(at, Math.min(names.size(), at + BATCH));
                read.await();
                // the next ones are read while these are taken over
                if (at + BATCH < names.size()) read = files.ahead(names.subList(at + BATCH, Math.min(names.size(), at + 2 * BATCH)), levels);
                for (String name : some) {
                    TextureAtlasSprite sprite = sprites.get(name);
                    if (!load(name, sprite)) continue;
                    loaded.add(sprite);
                    smallest = Math.min(smallest, Math.min(Integer.lowestOneBit(sprite.getIconWidth()), Integer.lowestOneBit(sprite.getIconHeight())));
                }
                // those of a class of their own look at the picture once more when the game loads them
                List<String> done = new ArrayList<String>(some);
                done.removeAll(kinds.keySet());
                files.pixelsTaken(done);
            }
            watch.at(1);
            times[1] = System.nanoTime();
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new Stopped(error);
        }
        levels = Math.min(levels, Integer.numberOfTrailingZeros(smallest));
        for (TextureAtlasSprite sprite : loaded) {
            List<int[][]> frames = ((SpriteAccessor) sprite).fastpacks$frames();
            for (int i = 0; i < frames.size(); i++) if (frames.get(i) != null && frames.get(i).length > levels + 1) frames.set(i, Arrays.copyOf(frames.get(i), levels + 1));
        }
        setMipmapLevels(levels);
        ((SheetInvoker) (TextureMap) this).fastpacks$missing();
        getMissingSprite().generateMipmaps(levels);
        Stitcher stitcher = new Stitcher(most, most, true, 0, levels);
        for (TextureAtlasSprite sprite : loaded) stitcher.addSprite(sprite);
        stitcher.addSprite(getMissingSprite());
        try {
            stitcher.doStitch();
        } catch (StitcherException full) {
            throw new NotReady("the pictures do not fit on one sheet");
        }
        for (Object one : stitcher.getStichSlots()) placed.put((TextureAtlasSprite) one, true);
        width = stitcher.getCurrentWidth();
        height = stitcher.getCurrentHeight();
        for (TextureAtlasSprite sprite : sprites.values()) if (!placed.containsKey(sprite)) sprite.copyFrom(getMissingSprite());
        times[2] = System.nanoTime();
        // others look here for what lies on a sheet
        Map<String, TextureAtlasSprite> all = ((TextureMapAccessor) (TextureMap) this).fastpacks$uploaded();
        all.clear();
        for (TextureAtlasSprite sprite : placed.keySet()) all.put(sprite.getIconName(), sprite);
    }

    /** Wraps what stops the work, through the game's code that knows nothing of it. */
    static final class Stopped extends RuntimeException {
        Stopped(Exception why) {
            super(why);
        }
    }

    /** As the game's sheet does it; false: the picture cannot be read and the missing one stands for it. */
    private boolean load(String name, TextureAtlasSprite sprite) {
        try {
            IResource file = files.getResource(Prepared.file(name));
            BufferedImage[] images = new BufferedImage[1 + levels];
            images[0] = TextureUtil.readBufferedImage(file.getInputStream());
            TextureMetadataSection texture = (TextureMetadataSection) file.getMetadata("texture");
            if (texture != null && !texture.getListMipmaps().isEmpty()) throw new NotReady(name + " has smaller versions of its own");
            sprite.loadSprite(images, (AnimationMetadataSection) file.getMetadata("animation"));
        } catch (NotReady unfit) {
            throw unfit;
        } catch (IOException missing) {
            return false;
        } catch (RuntimeException broken) {
            return false;
        }
        sprite.generateMipmaps(Math.min(levels, Integer.numberOfTrailingZeros(sprite.getIconWidth() | sprite.getIconHeight())));
        return true;
    }

    // ---- on the client thread: the game's sheet loads

    /** Whether the game's code has every place this class needs, seen when the game loaded its sheet at the start. */
    static boolean possible() {
        return hooks == ALL;
    }

    /** Loads {@code sheet} from here and gives the models made from it; null when it has to be done the long way. */
    public IRegistry<ModelResourceLocation, IBakedModel> into(TextureMap sheet, IResourceManager from) {
        if (models == null) return null;
        try {
            sheet.loadSprites(from, new IIconCreator() {
                @Override public void registerSprites(TextureMap map) {
                    for (String name : ofModels) map.registerSprite(new ResourceLocation(name));
                    // their owners put them on the sheet themselves unless they are there already
                    for (String name : kinds.keySet()) if (sprites.containsKey(name)) ((TextureMapAccessor) map).fastpacks$registered().put(name, sprites.get(name));
                }
            });
        } catch (NotReady why) {
            FastPacks.LOG.info("Packs: the sheet is made again, {}", why.getMessage());
            active = null;
            LivePacks.Connected.use(null);
            files.forgetAll();
            return null;
        }
        for (String name : ofModels) {
            TextureAtlasSprite sprite = sprites.get(name);
            if (!sprite.hasAnimationMetadata()) sprite.clearFramesTextureData();
        }
        if (shapes != null) shapes.use();
        return models;
    }

    /** The picture of this name when it is ready. */
    public TextureAtlasSprite take(ResourceLocation name) {
        return sprites.get(name.toString());
    }

    /** Whether this picture came from here with its pixels. */
    public boolean has(TextureAtlasSprite sprite) {
        return placed.containsKey(sprite) || others.containsKey(sprite);
    }

    /** Another object for one of our pictures would now load: it gets the pixels of ours. */
    public boolean fill(TextureAtlasSprite other) {
        if (has(other)) return true;
        TextureAtlasSprite ours = sprites.get(other.getIconName());
        if (ours == null || !placed.containsKey(ours) || ours.getClass() != other.getClass() || kinds.containsKey(other.getIconName())) return false;
        SpriteAccessor from = (SpriteAccessor) ours, to = (SpriteAccessor) other;
        to.fastpacks$frames(new ArrayList<int[][]>(from.fastpacks$frames()));
        to.fastpacks$animation(from.fastpacks$animation());
        to.fastpacks$between(from.fastpacks$between());
        to.fastpacks$frame(0);
        to.fastpacks$ticks(0);
        other.setIconWidth(ours.getIconWidth());
        other.setIconHeight(ours.getIconHeight());
        others.put(other, ours);
        return true;
    }

    /** One of a class of its own has loaded itself: it only needs our place. */
    private boolean fits(TextureAtlasSprite other) {
        if (has(other)) return true;
        TextureAtlasSprite ours = sprites.get(other.getIconName());
        if (ours == null || !placed.containsKey(ours) || ours.getIconWidth() != other.getIconWidth() || ours.getIconHeight() != other.getIconHeight()) return false;
        others.put(other, ours);
        return true;
    }

    /** The game would now give {@code wanted} their places. */
    public void check(Collection<TextureAtlasSprite> wanted, int levels) {
        List<String> missing = new ArrayList<String>();
        for (TextureAtlasSprite sprite : wanted) if (!fits(sprite) && missing.size() < 6) missing.add(sprite.getIconName() + " (" + sprite.getIconWidth() + "x" + sprite.getIconHeight() + ")");
        if (!missing.isEmpty()) throw new NotReady("not ready are " + missing);
        if (levels != this.levels) throw new NotReady(levels + " smaller versions instead of " + this.levels);
    }

    public List<TextureAtlasSprite> slots(Collection<TextureAtlasSprite> wanted, TextureAtlasSprite missing) {
        TextureAtlasSprite own = getMissingSprite();
        missing.initSprite(width, height, own.getOriginX(), own.getOriginY(), false);
        for (Map.Entry<TextureAtlasSprite, TextureAtlasSprite> e : others.entrySet())
            e.getKey().initSprite(width, height, e.getValue().getOriginX(), e.getValue().getOriginY(), ((SpriteAccessor) e.getValue()).fastpacks$rotated());
        List<TextureAtlasSprite> out = new ArrayList<TextureAtlasSprite>(wanted);
        out.add(missing);
        return out;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Whether the pixels of pictures have to stay although the models are made. */
    public static boolean keepsPixels() {
        return baking == Thread.currentThread();
    }
}
