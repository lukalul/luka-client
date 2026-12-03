package dev.luka.mixin.render;

import dev.luka.module.render.ParticlesModule;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles: the dust under sprinting entities (client world only). */
@Mixin(Entity.class)
public abstract class ParticlesEntityMixin {
    @Inject(method = "spawnSprintParticle", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$sprintDust(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level() != null && self.level().isClientSide() && ParticlesModule.hideSprint()) ci.cancel();
    }
}
