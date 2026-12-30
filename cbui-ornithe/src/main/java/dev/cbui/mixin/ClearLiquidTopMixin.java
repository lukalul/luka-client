package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.feature.hideblocks.HideBlocksModule;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Overlay Tweaks' "Clear water" and "Clear lava": the top of the liquid is left out when the world is built. */
@Mixin(BlockLiquid.class)
public abstract class ClearLiquidTopMixin {
  @ModifyReturnValue(method = "shouldSideBeRendered", at = @At("RETURN"), require = 0)
  private boolean cbui$noTop(boolean drawn, IBlockAccess world, BlockPos pos, EnumFacing side) {
    return drawn && !(side == EnumFacing.UP && HideBlocksModule.topless((Block) (Object) this));
  }
}
