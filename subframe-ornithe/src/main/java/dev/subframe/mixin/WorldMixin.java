package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
abstract class WorldMixin {
    @Inject(method = "spawnEntityInWorld", at = @At("HEAD"), require = 0)
    private void subframe$entityJoined(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        SubFrameMod.onEntityJoined(entity, (World) (Object) this);
    }

    /** The own crack stages (the server never sends a player their own): see SubFrameMod.onBreakProgress. */
    @Inject(method = "sendBlockBreakProgress", at = @At("HEAD"), require = 0)
    private void subframe$breakProgress(int breakerId, net.minecraft.util.BlockPos pos, int progress, CallbackInfo ci) {
        SubFrameMod.onBreakProgress((World) (Object) this, breakerId, pos, progress);
    }
}
