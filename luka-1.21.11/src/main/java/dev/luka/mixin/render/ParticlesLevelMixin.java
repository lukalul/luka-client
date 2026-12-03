package dev.luka.mixin.render;

import dev.luka.module.render.ParticlesModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles: the bits of a block being mined (cracking) and broken. The breaking sound is played elsewhere and stays. */
@Mixin(ClientLevel.class)
public abstract class ParticlesLevelMixin {
    @Inject(method = "addDestroyBlockEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$blockDestroy(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (ParticlesModule.hideBlockBreak()) ci.cancel();
    }

    @Inject(method = "addBreakingBlockEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$blockCrack(BlockPos pos, Direction side, CallbackInfo ci) {
        if (ParticlesModule.hideBlockBreak()) ci.cancel();
    }
}
