package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card, Particle multiplier above 1: every world particle spawn runs again that many more times. */
@Mixin(RenderGlobal.class)
public abstract class ParticleMultiplierMixin {
  @Inject(method = "spawnParticle(Ljava/lang/String;DDDDDD)V", at = @At("RETURN"), require = 0)
  private void cbui$particleMultiplier(String name, double x, double y, double z, double vx, double vy, double vz, CallbackInfo ci) {
    int n = ParticlesModule.beginRepeat();
    try {
      for (int i = 0; i < n; i++) ((RenderGlobal) (Object) this).spawnParticle(name, x, y, z, vx, vy, vz);
    } finally {
      if (n > 0) ParticlesModule.endRepeat();
    }
  }
}
