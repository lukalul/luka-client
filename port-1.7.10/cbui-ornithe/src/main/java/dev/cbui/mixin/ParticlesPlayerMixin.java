package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: the crit and sharpness bursts your own client draws on a player you hit. */
@Mixin(EntityPlayerSP.class)
public abstract class ParticlesPlayerMixin {
  @Inject(method = "onCriticalHit", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesCrit(Entity target, CallbackInfo ci) {
    if (ParticlesModule.takeOverBurst(target, false)) ci.cancel();
  }

  @Inject(method = "onEnchantmentCritical", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesSharp(Entity target, CallbackInfo ci) {
    if (ParticlesModule.takeOverBurst(target, true)) ci.cancel();
  }
}
