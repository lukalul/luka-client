package dev.fastpacks.mixin;

import dev.fastpacks.Prepared;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import net.minecraft.client.renderer.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TextureUtil.class)
public abstract class TextureUtilMixin {
    @Inject(method = "readBufferedImage", at = @At("HEAD"), cancellable = true, require = 0)
    private static void fastpacks$ready(InputStream in, CallbackInfoReturnable<BufferedImage> cir) {
        if (in instanceof Prepared.Stream) cir.setReturnValue(((Prepared.Stream) in).image);
    }

    @Inject(method = "generateMipmapData", at = @At("HEAD"), cancellable = true, require = 0)
    private static void fastpacks$readyMipmaps(int levels, int side, int[][] frame, CallbackInfoReturnable<int[][]> cir) {
        int[][] ready = Prepared.mipmaps(levels, side, frame);
        if (ready != null) cir.setReturnValue(ready);
    }
}
