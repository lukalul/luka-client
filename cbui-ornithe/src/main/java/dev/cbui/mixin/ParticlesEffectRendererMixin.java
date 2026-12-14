package dev.cbui.mixin;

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
    if (ParticlesModule.dropByMultiplier()) ci.cancel();
  }

  @Inject(method = "addBlockDestroyEffects", at = @At("RETURN"), require = 0)
  private void cbui$particleMultiplierDestroy(BlockPos pos, IBlockState state, CallbackInfo ci) {
    int n = ParticlesModule.beginRepeat();
    try {
      for (int i = 0; i < n; i++) ((EffectRenderer) (Object) this).addBlockDestroyEffects(pos, state);
    } finally {
      if (n > 0) ParticlesModule.endRepeat();
    }
  }

  @Inject(method = "addBlockHitEffects(Lnet/minecraft/util/BlockPos;Lnet/minecraft/util/EnumFacing;)V", at = @At("RETURN"), require = 0)
  private void cbui$particleMultiplierHit(BlockPos pos, EnumFacing side, CallbackInfo ci) {
    int n = ParticlesModule.beginRepeat();
    try {
      for (int i = 0; i < n; i++) ((EffectRenderer) (Object) this).addBlockHitEffects(pos, side);
    } finally {
      if (n > 0) ParticlesModule.endRepeat();
    }
  }

  @Inject(method = "addBlockDestroyEffects", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesBlockDestroy(BlockPos pos, IBlockState state, CallbackInfo ci) {
    if (ParticlesModule.hideBlockBreak()) ci.cancel();
  }

  @Inject(method = "addBlockHitEffects(Lnet/minecraft/util/BlockPos;Lnet/minecraft/util/EnumFacing;)V", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesBlockHit(BlockPos pos, EnumFacing side, CallbackInfo ci) {
    if (ParticlesModule.hideBlockBreak()) ci.cancel();
  }
}
