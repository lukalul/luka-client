package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hcfopt.TickCull;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Runs the cheap tick instead of onUpdate for a hidden far mob (see {@link TickCull}). */
@Mixin(World.class)
abstract class TickCullWorldMixin {
    @WrapOperation(method = "updateEntityWithOptionalForce",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;onUpdate()V"))
    private void hcfopt$tickCull(Entity entity, Operation<Void> original) {
        if (TickCull.cull(entity)) {
            if (TickCull.rigWatch) TickCull.watch(entity, true);
            return;
        }
        original.call(entity);
        if (TickCull.rigWatch) TickCull.watch(entity, false);
    }
}
