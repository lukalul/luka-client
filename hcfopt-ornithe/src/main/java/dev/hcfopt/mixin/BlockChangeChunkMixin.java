package dev.hcfopt.mixin;

import dev.hcfopt.BlockCheckCache;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts block changes in client chunks for {@link BlockCheckCache}. */
@Mixin(Chunk.class)
abstract class BlockChangeChunkMixin {
    @Shadow @Final private World worldObj;
    @Shadow @Final public int xPosition;
    @Shadow @Final public int zPosition;

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void hcfopt$blockChanged(BlockPos pos, IBlockState state, CallbackInfoReturnable<IBlockState> cir) {
        if (worldObj != null && worldObj.isRemote) BlockCheckCache.blockChanged(pos.getX(), pos.getY(), pos.getZ());
    }

    @Inject(method = "fillChunk", at = @At("RETURN"))
    private void hcfopt$chunkFilled(byte[] data, int sections, boolean full, CallbackInfo ci) {
        if (worldObj != null && worldObj.isRemote) BlockCheckCache.chunkChanged(xPosition, zPosition);
    }
}
