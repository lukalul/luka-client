package dev.hcfopt.mixin;

import dev.hcfopt.BlockCheckCache;
import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts block and metadata changes in client chunks for {@link BlockCheckCache} (chunk-local coordinates in 1.7.10). */
@Mixin(Chunk.class)
abstract class BlockChangeChunkMixin {
    @Shadow public World worldObj;
    @Shadow @Final public int xPosition;
    @Shadow @Final public int zPosition;

    @Inject(method = "setBlockIDWithMetadata", at = @At("HEAD"))
    private void hcfopt$blockChanged(int x, int y, int z, Block block, int meta, CallbackInfoReturnable<Boolean> cir) {
        if (worldObj != null && worldObj.isRemote) BlockCheckCache.blockChanged((xPosition << 4) + x, y, (zPosition << 4) + z);
    }

    @Inject(method = "setBlockMetadata", at = @At("HEAD"))
    private void hcfopt$metaChanged(int x, int y, int z, int meta, CallbackInfoReturnable<Boolean> cir) {
        if (worldObj != null && worldObj.isRemote) BlockCheckCache.blockChanged((xPosition << 4) + x, y, (zPosition << 4) + z);
    }

    @Inject(method = "fillChunk", at = @At("RETURN"))
    private void hcfopt$chunkFilled(byte[] data, int sections, int addSections, boolean full, CallbackInfo ci) {
        if (worldObj != null && worldObj.isRemote) BlockCheckCache.chunkChanged(xPosition, zPosition);
    }
}
