package dev.customcolors.mixin;

import dev.customcolors.CustomColorsMod;
import java.util.List;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An animation whose "frames" list leaves out a picture of its file. The game keeps an empty slot for that picture, then
 * drops it while making the mip levels: every later picture moves up one place, so the animation stands still or shows the
 * wrong ones. The slot gets a neighbour's pixels instead; nothing ever shows it.
 */
@Mixin(TextureAtlasSprite.class)
public abstract class CcAnimationGapMixin {
    @Shadow protected List<int[][]> framesTextureData;

    @Inject(method = "generateMipmaps", at = @At("HEAD"), require = 0)
    private void customcolors$fillGaps(int levels, CallbackInfo ci) {
        try {
            if (framesTextureData == null || framesTextureData.size() < 2) return;
            int[][] any = null;
            boolean gap = false;
            for (int[][] frame : framesTextureData) {
                if (frame == null) gap = true;
                else if (any == null) any = frame;
            }
            if (!gap || any == null) return;
            for (int i = 0; i < framesTextureData.size(); i++) {
                if (framesTextureData.get(i) == null) framesTextureData.set(i, any);
            }
        } catch (Throwable t) {
            CustomColorsMod.reportOnce("animation frames", t);
        }
    }
}
