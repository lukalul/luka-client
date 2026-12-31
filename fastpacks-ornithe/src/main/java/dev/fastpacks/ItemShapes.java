package dev.fastpacks;

import dev.fastpacks.mixin.ModelBlockAccessor;
import dev.fastpacks.mixin.ModelManagerAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.ModelBlock;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.util.RegistrySimple;
import net.minecraft.util.ResourceLocation;

/** The items whose shape is cut out of their picture (swords, food, tools), and how to make one of them again. */
public final class ItemShapes {
    /** What the game's model maker can do for this class (see ModelBakeryMixin). */
    public interface Bakery {
        IBakedModel fastpacks$bake(ModelBlock flat, Map<ResourceLocation, TextureAtlasSprite> pictures);
    }

    static final class Shape {
        final String item;
        final Map<String, String> textures;
        final ItemCameraTransforms transforms;

        Shape(String item, Map<String, String> textures, ItemCameraTransforms transforms) {
            this.item = item;
            this.textures = textures;
            this.transforms = transforms;
        }

        /** The names its pictures have on the sheet. */
        Set<String> sprites() {
            Set<String> out = new HashSet<String>();
            for (String t : textures.values()) out.add(sprite(t));
            return out;
        }
    }

    private static volatile List<Shape> shapes = Collections.emptyList();
    private static int made;

    private ItemShapes() { }

    /** What is to be remembered of one making of all models. */
    public static final class Made {
        private final List<Shape> shapes = new ArrayList<Shape>();
        private final List<ResourceLocation> models, states;

        /** @param models names of the models, @param states files of the block states that were read */
        public Made(Collection<ResourceLocation> models, Collection<ResourceLocation> states) {
            this.models = new ArrayList<ResourceLocation>(models);
            this.states = new ArrayList<ResourceLocation>(states);
        }

        public void add(String item, Map<String, String> textures, ItemCameraTransforms transforms) {
            shapes.add(new Shape(item, new HashMap<String, String>(textures), transforms));
        }

        /** These models are the ones the game shows from now on. */
        public void use() {
            start();
            ItemShapes.shapes = shapes;
            ItemShapes.models = models;
            ItemShapes.states = states;
        }
    }

    /** All models are being made anew. */
    public static void start() {
        shapes = new ArrayList<Shape>();
        made++;
        LiveSwap.newSheet();
    }

    private static volatile List<ResourceLocation> models = Collections.emptyList(), states = Collections.emptyList();

    /** Reads what the models are made from; not on the client thread. */
    static void prepare(Prepared ready) throws InterruptedException {
        ready.models(models, states);
    }

    /** A number that changes whenever the sheet and the models are made anew. */
    static int made() {
        return made;
    }

    static boolean known() {
        return !shapes.isEmpty();
    }

    /** The name a picture has on the sheet. */
    private static String sprite(String texture) {
        return new ResourceLocation(texture).toString();
    }

    /** The items that show one of these pictures. */
    static List<Shape> showing(Collection<String> sprites) {
        List<Shape> out = new ArrayList<Shape>();
        for (Shape s : shapes) for (String t : s.textures.values()) if (sprites.contains(sprite(t))) {
            out.add(s);
            break;
        }
        return out;
    }

    /** Makes one item again; its pictures must have their pixels at hand. */
    static boolean remake(ModelManager manager, IResourceManager resources, Shape s) {
        TextureMap sheet = manager.getTextureMap();
        Map<ResourceLocation, TextureAtlasSprite> pictures = new HashMap<ResourceLocation, TextureAtlasSprite>();
        for (String t : s.textures.values()) pictures.put(new ResourceLocation(t), sheet.getAtlasSprite(sprite(t)));
        IBakedModel model = ((Bakery) new ModelBakery(resources, sheet, manager.getBlockModelShapes()))
                .fastpacks$bake(ModelBlockAccessor.fastpacks$create(Collections.<BlockPart>emptyList(), s.textures, false, false, s.transforms), pictures);
        if (model == null) return false;
        ((RegistrySimple<ModelResourceLocation, IBakedModel>) ((ModelManagerAccessor) manager).fastpacks$models()).putObject(new ModelResourceLocation(s.item, "inventory"), model);
        return true;
    }
}
