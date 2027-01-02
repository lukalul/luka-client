package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.feature.particles.ParticleKind;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;

/** Particles card: every world particle spawn carries its kind and runs again for amounts above 1. */
@Mixin(RenderGlobal.class)
public abstract class ParticleMultiplierMixin {
  @WrapMethod(method = "spawnParticle(Ljava/lang/String;DDDDDD)V", require = 0)
  private void cbui$particleKind(String name, double x, double y, double z, double vx, double vy, double vz, Operation<Void> original) {
    if (ParticlesModule.allOne()) {
      original.call(name, x, y, z, vx, vy, vz);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticlesModule.kindForName(name));
    try {
      original.call(name, x, y, z, vx, vy, vz);
    } finally {
      ParticlesModule.popKind(previous);
    }
  }

  @WrapMethod(method = "doSpawnParticle(Ljava/lang/String;DDDDDD)Lnet/minecraft/client/particle/EntityFX;", require = 0)
  private EntityFX cbui$particleMultiplier(String name, double x, double y, double z, double vx, double vy, double vz, Operation<EntityFX> original) {
    if (ParticlesModule.allOne()) return original.call(name, x, y, z, vx, vy, vz);
    ParticleKind previous = ParticlesModule.pushKind(ParticlesModule.kindForName(name));
    try {
      EntityFX particle = original.call(name, x, y, z, vx, vy, vz);
      if (particle == null || ParticlesModule.isCarrier(particle)) return particle;
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) ParticlesModule.splashExtra(particle, original.call(name, x, y, z, vx, vy, vz), vx, vz);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
      return particle;
    } finally {
      ParticlesModule.popKind(previous);
    }
  }
}
