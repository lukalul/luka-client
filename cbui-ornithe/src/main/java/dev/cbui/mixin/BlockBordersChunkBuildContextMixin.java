package dev.cbui.mixin;

import dev.cbui.feature.borders.BlockBorders;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Block Borders in the Normal renderer: it looks at a face's picture to see whether the face needs blending. The borders'
 * square was empty when it looked, so its pieces keep what the block itself asks for (stained glass was solid otherwise).
 */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.impl.render.terrain.compile.ArgentumChunkBuildContext", remap = false)
public abstract class BlockBordersChunkBuildContextMixin {
  @SuppressWarnings({"unchecked", "rawtypes"})
  @Inject(method = "selectMaterial", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$keep(@Coerce Object material, TextureAtlasSprite sprite, CallbackInfoReturnable cir) {
    if (BlockBorders.isSquare(sprite)) cir.setReturnValue(material);
  }
}
