package dev.fastpacks.mixin;

import dev.fastpacks.ReadySheet;
import java.awt.image.BufferedImage;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pictures on the game's sheets take over what was made ready in the background (see ReadySheet). */
@Mixin(TextureAtlasSprite.class)
public abstract class SpriteMixin {
    @Inject(method = "loadSprite", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$load(BufferedImage[] images, AnimationMetadataSection animation, boolean smooth, CallbackInfo ci) {
        ReadySheet.hooks |= ReadySheet.LOAD;
        ReadySheet from = ReadySheet.active;
        if (from != null && from.fill((TextureAtlasSprite) (Object) this)) ci.cancel();
    }

    @Inject(method = "generateMipmaps", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$smaller(int levels, CallbackInfo ci) {
        ReadySheet.hooks |= ReadySheet.MIPMAPS;
        ReadySheet from = ReadySheet.active;
        if (from != null && from.has((TextureAtlasSprite) (Object) this)) ci.cancel();
    }
}
