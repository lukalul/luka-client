package dev.cbui.mixin;

import dev.cbui.feature.borders.BlockBorders;
import java.util.Map;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Borders: a square of the block sheet for its own pictures. */
@Mixin(TextureMap.class)
public abstract class BlockBordersTextureMapMixin {
  @Shadow private int mipmapLevels;
  @Shadow @Final private Map<?, ?> mapRegisteredSprites;

  @Shadow public abstract int getTextureType();

  /** The game names its pictures only once, at the start, so the square comes and goes with each load. */
  @Inject(method = "loadTextureAtlas", at = @At("HEAD"), require = 0)
  private void cbui$square(IResourceManager manager, CallbackInfo ci) {
    if (getTextureType() != 0) return;
    mapRegisteredSprites.keySet().removeIf(name -> String.valueOf(name).startsWith("cbui:borders_"));
    BlockBorders.stitching((TextureMap) (Object) this);
  }

  @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 0)
  private void cbui$paint(IResourceManager manager, CallbackInfo ci) {
    if (getTextureType() == 0) BlockBorders.stitched((TextureMap) (Object) this, mipmapLevels);
  }
}
