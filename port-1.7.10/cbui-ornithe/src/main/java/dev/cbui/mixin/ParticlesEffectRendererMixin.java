package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.feature.particles.ParticleKind;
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

  @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particleMultiplierDrop(EntityFX particle, CallbackInfo ci) {
    if (ParticlesModule.dropParticle(particle)) ci.cancel();
  }

  @WrapMethod(method = "addBlockDestroyEffects", require = 0)
  private void cbui$particleMultiplierDestroy(int x, int y, int z, Block block, int metadata, Operation<Void> original) {
    if (ParticlesModule.hideBlockBreak()) return;
    if (ParticlesModule.allOne()) {
      original.call(x, y, z, block, metadata);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticleKind.BLOCKS);
    try {
      original.call(x, y, z, block, metadata);
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) original.call(x, y, z, block, metadata);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
    } finally {
      ParticlesModule.popKind(previous);
    }
  }

  @WrapMethod(method = "addBlockHitEffects", require = 0)
  private void cbui$particleMultiplierHit(int x, int y, int z, int side, Operation<Void> original) {
    if (ParticlesModule.hideBlockBreak()) return;
    if (ParticlesModule.allOne()) {
      original.call(x, y, z, side);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticleKind.BLOCKS);
    try {
      original.call(x, y, z, side);
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) original.call(x, y, z, side);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
    } finally {
      ParticlesModule.popKind(previous);
    }
  }
}
