package dev.fastpacks.mixin;

import dev.fastpacks.Prepared;
import net.minecraft.client.renderer.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TextureUtil.class)
public abstract class TextureUtilMixin {
    @Inject(method = "generateMipmapData", at = @At("HEAD"), cancellable = true, require = 0)
    private static void fastpacks$readyMipmaps(int levels, int side, int[][] frame, CallbackInfoReturnable<int[][]> cir) {
        int[][] ready = Prepared.mipmaps(levels, side, frame);
        if (ready != null) cir.setReturnValue(ready);
    }
}
