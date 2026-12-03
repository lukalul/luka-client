package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: the dust under sprinting entities (client world only). */
@Mixin(Entity.class)
public abstract class ParticlesEntityMixin {
  @Inject(method = "createRunningParticles", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesSprintDust(CallbackInfo ci) {
    Entity self = (Entity) (Object) this;
    if (self.worldObj != null && self.worldObj.isRemote && ParticlesModule.hideSprint()) ci.cancel();
  }
}
