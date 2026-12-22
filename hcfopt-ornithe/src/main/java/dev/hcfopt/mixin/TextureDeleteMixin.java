package dev.hcfopt.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla frees a deleted texture on the graphics card but keeps its entry, so the pixels of every icon, map and preview
 * picture that was ever shown stayed in memory until the game closed. The next resource reload also deleted the old number
 * again, which by then could belong to another texture.
 */
@Mixin(TextureManager.class)
public abstract class TextureDeleteMixin {
    @Shadow @Final private Map mapTextureObjects;
    @Shadow @Final private List listTickables;

    @Inject(method = "deleteTexture", at = @At("RETURN"), require = 0)
    private void hcfopt$forget(ResourceLocation location, CallbackInfo ci) {
        ITextureObject gone = (ITextureObject) this.mapTextureObjects.remove(location);
        if (gone != null) {
            this.listTickables.remove(gone);
        }
    }
}
