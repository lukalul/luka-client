package dev.luka.mixin.speed;

import dev.luka.perf.BlockChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every block set in a client level's chunk counts as a change of its section ({@link BlockChanges}). */
@Mixin(LevelChunk.class)
abstract class BlockChangesMixin {
    @Shadow @Final Level level;

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void luka$blockChanged(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> cir) {
        if (this.level != null && this.level.isClientSide()) BlockChanges.blockChanged(pos.getX(), pos.getY(), pos.getZ());
    }
}
