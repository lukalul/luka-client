package dev.hcfopt.mixin;

import dev.hcfopt.ItemShapes;
import java.util.List;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureMap.class)
abstract class ItemShapesAtlasMixin {
    @Shadow @Final private int textureType;
    @Shadow @Final private List listAnimatedSprites;

    @Inject(method = "loadTextureAtlas", at = @At("HEAD"), require = 0)
    private void hcfopt$forgetShapes(CallbackInfo ci) {
        ItemShapes.beginSheet(textureType);
    }

    /** Moving pictures keep their pixels; the others give them away while the sheet is made (ItemShapesSpriteMixin). */
    @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 0)
    private void hcfopt$movingShapes(CallbackInfo ci) {
        if (textureType == 0) return;
        for (Object sprite : listAnimatedSprites) if (sprite instanceof ItemShapes.Picture) ((ItemShapes.Picture) sprite).hcfopt$outline();
    }
}
