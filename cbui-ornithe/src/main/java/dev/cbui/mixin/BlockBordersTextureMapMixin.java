package dev.cbui.mixin;

import dev.cbui.feature.borders.BlockBorders;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Borders: a square of the block sheet for its own pictures. */
@Mixin(TextureMap.class)
public abstract class BlockBordersTextureMapMixin {
  @Shadow private int mipmapLevels;

  @Inject(method = "loadTextureAtlas", at = @At("HEAD"), require = 0)
  private void cbui$square(IResourceManager manager, CallbackInfo ci) {
    BlockBorders.stitching((TextureMap) (Object) this);
  }

  @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 0)
  private void cbui$paint(IResourceManager manager, CallbackInfo ci) {
    BlockBorders.stitched((TextureMap) (Object) this, mipmapLevels);
  }
}
