package dev.fastpacks.mixin;

import dev.fastpacks.FastPacks;
import dev.fastpacks.ItemShapes;
import dev.fastpacks.Prepared;
import dev.fastpacks.ReadySheet;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.block.model.ModelBlock;
import net.minecraft.client.renderer.block.model.ModelBlockDefinition;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.ModelRotation;
import net.minecraft.util.IRegistry;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers which items get their shape from their picture, so one of them can be made again without all the others. */
@Mixin(ModelBakery.class)
public abstract class ModelBakeryMixin implements ItemShapes.Bakery {
    @Shadow @Final private Map<ResourceLocation, TextureAtlasSprite> sprites;
    @Shadow @Final private Map<ResourceLocation, ModelBlock> models;
    @Shadow private Map<String, ResourceLocation> itemLocations;
    @Shadow @Final private IResourceManager resourceManager;
    @Shadow @Final private TextureMap textureMap;
    @Shadow @Final private Map<ResourceLocation, ModelBlockDefinition> blockDefinitions;
    @Unique private Map<ModelBlock, Boolean> fastpacks$fromPicture;

    @Shadow protected abstract ModelBlock makeItemModel(ModelBlock model);

    @Shadow protected abstract IBakedModel bakeModel(ModelBlock model, ModelRotation rotation, boolean uvLocked);

    @Shadow protected abstract ResourceLocation getBlockStateLocation(ResourceLocation name);

    @Inject(method = "loadModel", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$readyModel(ResourceLocation name, CallbackInfoReturnable<ModelBlock> cir) {
        ModelBlock ready = resourceManager instanceof Prepared ? ((Prepared) resourceManager).takeModel(name) : null;
        if (ready != null) cir.setReturnValue(ready);
    }

    @Inject(method = "getModelBlockDefinition", at = @At("HEAD"), require = 0)
    private void fastpacks$readyState(ResourceLocation name, CallbackInfoReturnable<ModelBlockDefinition> cir) {
        if (!(resourceManager instanceof Prepared)) return;
        ResourceLocation file = getBlockStateLocation(name);
        ModelBlockDefinition ready = ((Prepared) resourceManager).takeState(file);
        if (ready != null) blockDefinitions.put(file, ready);
    }

    @Inject(method = "makeItemModel", at = @At("RETURN"), require = 0)
    private void fastpacks$shape(ModelBlock from, CallbackInfoReturnable<ModelBlock> cir) {
        if (cir.getReturnValue() == null) return;
        if (fastpacks$fromPicture == null) fastpacks$fromPicture = new IdentityHashMap<ModelBlock, Boolean>();
        fastpacks$fromPicture.put(cir.getReturnValue(), true);
    }

    /** Models that were made ready in the background, with the sheet they belong to. */
    @Inject(method = "setupModelRegistry", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$ready(CallbackInfoReturnable<IRegistry<ModelResourceLocation, IBakedModel>> cir) {
        ReadySheet.hooks |= ReadySheet.MODELS;
        if (ReadySheet.active == null || textureMap instanceof ReadySheet) return;
        IRegistry<ModelResourceLocation, IBakedModel> ready = ReadySheet.active.into(textureMap, resourceManager);
        if (ready != null) cir.setReturnValue(ready);
    }

    @Inject(method = "setupModelRegistry", at = @At("RETURN"), require = 0)
    private void fastpacks$shapes(CallbackInfoReturnable<IRegistry<ModelResourceLocation, IBakedModel>> cir) {
        if (ReadySheet.active != null && !(textureMap instanceof ReadySheet)) return;
        try {
            ItemShapes.Made made = new ItemShapes.Made(models.keySet(), blockDefinitions.keySet());
            if (fastpacks$fromPicture != null) for (Map.Entry<String, ResourceLocation> e : itemLocations.entrySet()) {
                ModelBlock m = models.get(e.getValue());
                if (m != null && fastpacks$fromPicture.containsKey(m)) made.add(e.getKey(), ((ModelBlockAccessor) m).fastpacks$textures(), m.getAllTransforms());
            }
            fastpacks$fromPicture = null;
            if (textureMap instanceof ReadySheet) ((ReadySheet) textureMap).shapes = made;
            else made.use();
        } catch (Throwable error) {
            if (!(textureMap instanceof ReadySheet)) ItemShapes.start();
            FastPacks.reportOnce("item shapes", error);
        }
    }

    @Override
    public IBakedModel fastpacks$bake(ModelBlock flat, Map<ResourceLocation, TextureAtlasSprite> pictures) {
        sprites.putAll(pictures);
        ModelBlock shape = makeItemModel(flat);
        return shape == null ? null : bakeModel(shape, ModelRotation.X0_Y0, false);
    }
}
