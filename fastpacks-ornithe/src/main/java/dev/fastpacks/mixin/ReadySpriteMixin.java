package dev.fastpacks.mixin;

import dev.fastpacks.ReadySheet;
import java.awt.image.BufferedImage;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A picture that was made ready in the background already has its pixels (see ReadySheet). */
@Mixin(TextureAtlasSprite.class)
public abstract class ReadySpriteMixin {
    @Inject(method = "loadSprite", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$loaded(BufferedImage[] images, AnimationMetadataSection animation, CallbackInfo ci) {
        ReadySheet.hooks |= ReadySheet.LOAD;
        ReadySheet from = ReadySheet.active;
        if (from != null && from.fill((TextureAtlasSprite) (Object) this)) ci.cancel();
    }

    @Inject(method = "generateMipmaps", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$smaller(int levels, CallbackInfo ci) {
        ReadySheet.hooks |= ReadySheet.MIPMAPS;
        if (fastpacks$ready()) ci.cancel();
    }

    @Inject(method = "clearFramesTextureData", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$keep(CallbackInfo ci) {
        if (ReadySheet.keepsPixels()) ci.cancel();
    }

    @Unique
    private boolean fastpacks$ready() {
        ReadySheet from = ReadySheet.active;
        return from != null && from.has((TextureAtlasSprite) (Object) this);
    }
}
