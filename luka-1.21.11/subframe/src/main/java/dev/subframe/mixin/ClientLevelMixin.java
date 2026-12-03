package dev.subframe.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recording: the effects of the client's own block breaking (particles, the crack overlay, the break event). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "levelEvent(Lnet/minecraft/world/entity/Entity;ILnet/minecraft/core/BlockPos;I)V", at = @At("HEAD"), require = 0)
    private void subframe$event(Entity source, int type, BlockPos pos, int data, CallbackInfo ci) {
        dev.subframe.Hooks.clientEffect(1, type, pos, data, null, false);
    }

    // 1.21.11: addBreakingBlockEffect(pos, dir) (26.3 had a flag; recorded as false)
    @Inject(method = "addBreakingBlockEffect", at = @At("HEAD"), require = 0)
    private void subframe$breaking(BlockPos pos, Direction dir, CallbackInfo ci) {
        dev.subframe.Hooks.clientEffect(2, 0, pos, 0, dir, false);
    }

    @Inject(method = "destroyBlockProgress", at = @At("HEAD"), require = 0)
    private void subframe$progress(int id, BlockPos pos, int progress, CallbackInfo ci) {
        dev.subframe.Hooks.clientEffect(3, id, pos, progress, null, false);
    }

    @Inject(method = "addDestroyBlockEffect", at = @At("HEAD"), require = 0)
    private void subframe$destroy(BlockPos pos, BlockState state, CallbackInfo ci) {
        dev.subframe.Hooks.clientEffect(4, 0, pos, net.minecraft.world.level.block.Block.getId(state), null, false);
    }
}
