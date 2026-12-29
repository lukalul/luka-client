package dev.cbui.mixin;

import dev.cbui.render.ItemStitching;
import java.util.List;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.ItemModelGenerator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Item stitching (Video Settings): the walls of flat item models close up with the picture. */
@Mixin(ItemModelGenerator.class)
abstract class ItemStitchingMixin {
  @Inject(method = "m_91295955", at = @At("RETURN"), cancellable = true, require = 0)
  private void cbui$closeWalls(TextureAtlasSprite sprite, String layer, int tint, CallbackInfoReturnable<List<BlockPart>> cir) {
    List<BlockPart> walls = ItemStitching.walls(sprite, layer, tint);
    if (walls != null) cir.setReturnValue(walls);
  }
}
