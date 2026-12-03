package dev.luka.mixin.tickcull;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.luka.perf.TickCull;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tick culling in the client world: the cheap tick instead of Entity.tick for a hidden far mob (see TickCull). */
@Mixin(ClientLevel.class)
public abstract class TickCullLevelMixin {
    @Inject(method = "tickEntities", at = @At("HEAD"))
    private void luka$entityTickStart(CallbackInfo ci) {
        TickCull.tickStart((ClientLevel) (Object) this);
    }

    @Inject(method = "tickEntities", at = @At("RETURN"))
    private void luka$entityTickEnd(CallbackInfo ci) {
        TickCull.tickEnd();
    }

    @WrapOperation(method = "tickNonPassenger", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V"))
    private void luka$tickCull(Entity entity, Operation<Void> original) {
        if (TickCull.cull(entity)) {
            if (TickCull.rigWatch) TickCull.watch(entity, true);
            return;
        }
        original.call(entity);
        if (TickCull.rigWatch) TickCull.watch(entity, false);
    }
}
