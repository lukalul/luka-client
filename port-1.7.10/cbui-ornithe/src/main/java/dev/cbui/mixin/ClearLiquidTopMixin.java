package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.feature.hideblocks.HideBlocksModule;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Overlay Tweaks' "Clear water" and "Clear lava": the top of the liquid is left out when the world is built. */
@Mixin(BlockLiquid.class)
public abstract class ClearLiquidTopMixin {
  @ModifyReturnValue(method = "shouldSideBeRendered", at = @At("RETURN"), require = 0)
  private boolean cbui$noTop(boolean drawn, IBlockAccess world, int x, int y, int z, int side) {
    return drawn && !(side == 1 && HideBlocksModule.topless((Block) (Object) this));
  }
}
