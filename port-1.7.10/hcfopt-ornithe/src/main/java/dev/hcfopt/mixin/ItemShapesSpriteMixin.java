package dev.hcfopt.mixin;

import dev.hcfopt.ItemShapes;
import java.util.List;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureAtlasSprite.class)
abstract class ItemShapesSpriteMixin implements ItemShapes.Picture {
    @Shadow protected List framesTextureData;
    @Shadow protected boolean rotated;
    @Shadow private boolean useAnisotropicFiltering;
    @Shadow protected int width;
    @Shadow protected int height;
    @Shadow private float minU;
    @Shadow private float maxU;
    @Shadow private float minV;
    @Shadow private float maxV;

    @Override
    public void hcfopt$outline() {
        // with anisotropic filtering the picture has a border that the item's corners leave out
        if (framesTextureData == null || framesTextureData.isEmpty() || rotated || useAnisotropicFiltering || maxU <= minU) return;
        ItemShapes.picture(minU, minV, maxU, maxV, width, height, framesTextureData);
    }

    @Inject(method = "clearFramesTextureData", at = @At("HEAD"), require = 0)
    private void hcfopt$beforeClear(CallbackInfo ci) {
        hcfopt$outline();
    }
}
