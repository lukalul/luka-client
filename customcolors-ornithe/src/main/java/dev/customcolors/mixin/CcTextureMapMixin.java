package dev.customcolors.mixin;

import dev.customcolors.CustomColorsMod;
import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Custom item texture pictures go into the block atlas: registered before it loads, flat models made after. */
@Mixin(TextureMap.class)
public abstract class CcTextureMapMixin {
    @Inject(method = "loadTextureAtlas", at = @At("HEAD"), require = 0)
    private void customcolors$citSprites(IResourceManager manager, CallbackInfo ci) {
        try {
            CustomItems.beforeAtlas((TextureMap) (Object) this);
        } catch (Throwable t) {
            CustomColorsMod.reportOnce("custom item pictures", t);
        }
    }

    @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 0)
    private void customcolors$citModels(IResourceManager manager, CallbackInfo ci) {
        try {
            CustomItems.afterAtlas((TextureMap) (Object) this);
        } catch (Throwable t) {
            CustomColorsMod.reportOnce("custom item models", t);
        }
    }

    /** A picture outside textures/ (a cit/ folder) is loaded from where it is. */
    @Inject(method = "completeResourceLocation", at = @At("HEAD"), cancellable = true, require = 0)
    private void customcolors$citPath(ResourceLocation sprite, int mip, CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation raw = CustomItems.rawSprite(sprite, mip);
        if (raw != null) {
            cir.setReturnValue(raw);
        }
    }
}
