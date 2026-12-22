package dev.hcfopt.mixin;

import dev.hcfopt.ItemShapes;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureMap.class)
abstract class ItemShapesAtlasMixin {
    @Inject(method = "loadTextureAtlas", at = @At("HEAD"), require = 0)
    private void hcfopt$forgetShapes(CallbackInfo ci) {
        ItemShapes.clear();
    }
}
