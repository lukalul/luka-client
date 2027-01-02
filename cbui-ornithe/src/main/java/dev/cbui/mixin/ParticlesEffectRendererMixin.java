package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.feature.particles.ParticleKind;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import java.util.List;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: crit and sharpness bursts, block break bits, the fade of splash potion bursts and the colour switches. */
@Mixin(EffectRenderer.class)
public abstract class ParticlesEffectRendererMixin {
  @Shadow private List<EntityFX>[][] fxLayers;

  @Inject(method = "renderParticles", at = @At("RETURN"), require = 0)
  private void cbui$particlesGlow(Entity view, float partialTicks, CallbackInfo ci) {
    dev.cbui.feature.particles.ParticleGlow.afterParticles(fxLayers, view, partialTicks);
  }

  @Inject(method = "emitParticleAtEntity", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesHitBurst(Entity entity, EnumParticleTypes type, CallbackInfo ci) {
    if (ParticlesModule.takeOverBurst(entity, type)) ci.cancel();
  }

  @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesSplashFade(EntityFX particle, CallbackInfo ci) {
    if (ParticlesModule.splashParticle(particle)) ci.cancel();
  }

  @Inject(method = {"renderParticles", "renderLitParticles"}, at = @At("HEAD"), require = 0)
  private void cbui$particlesPassStart(CallbackInfo ci) {
    ParticlesModule.beginParticlePass();
  }

  @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particleMultiplierDrop(EntityFX particle, CallbackInfo ci) {
    if (ParticlesModule.dropParticle(particle)) ci.cancel();
  }

  @WrapMethod(method = "addBlockDestroyEffects", require = 0)
  private void cbui$particleMultiplierDestroy(BlockPos pos, IBlockState state, Operation<Void> original) {
    if (ParticlesModule.hideBlockBreak()) return;
    if (ParticlesModule.allOne()) {
      original.call(pos, state);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticleKind.BLOCKS);
    try {
      original.call(pos, state);
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) original.call(pos, state);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
    } finally {
      ParticlesModule.popKind(previous);
    }
  }

  @WrapMethod(method = "addBlockHitEffects(Lnet/minecraft/util/BlockPos;Lnet/minecraft/util/EnumFacing;)V", require = 0)
  private void cbui$particleMultiplierHit(BlockPos pos, EnumFacing side, Operation<Void> original) {
    if (ParticlesModule.hideBlockBreak()) return;
    if (ParticlesModule.allOne()) {
      original.call(pos, side);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticleKind.BLOCKS);
    try {
      original.call(pos, side);
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) original.call(pos, side);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
    } finally {
      ParticlesModule.popKind(previous);
    }
  }
}
