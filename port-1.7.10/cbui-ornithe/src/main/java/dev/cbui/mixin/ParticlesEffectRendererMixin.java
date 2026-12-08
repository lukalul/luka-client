package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.block.Block;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: block break bits, the fade of splash potion bursts and the colour switches. */
@Mixin(EffectRenderer.class)
public abstract class ParticlesEffectRendererMixin {
  @Inject(method = {"renderParticles", "renderLitParticles"}, at = @At("HEAD"), require = 0)
  private void cbui$particlesPassStart(CallbackInfo ci) {
    ParticlesModule.beginParticlePass();
  }

  @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesSplashFade(EntityFX particle, CallbackInfo ci) {
    if (ParticlesModule.splashParticle(particle)) ci.cancel();
  }

  @Inject(method = "addBlockDestroyEffects", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesBlockDestroy(int x, int y, int z, Block block, int metadata, CallbackInfo ci) {
    if (ParticlesModule.hideBlockBreak()) ci.cancel();
  }

  @Inject(method = "addBlockHitEffects", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesBlockHit(int x, int y, int z, int side, CallbackInfo ci) {
    if (ParticlesModule.hideBlockBreak()) ci.cancel();
  }
}
