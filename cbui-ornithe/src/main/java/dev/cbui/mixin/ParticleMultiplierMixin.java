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
  @WrapMethod(method = "spawnParticle(IZDDDDDD[I)V", require = 0)
  private void cbui$particleKind(int id, boolean ignoreRange, double x, double y, double z, double vx, double vy, double vz, int[] params, Operation<Void> original) {
    if (ParticlesModule.allOne()) {
      original.call(id, ignoreRange, x, y, z, vx, vy, vz, params);
      return;
    }
    ParticleKind previous = ParticlesModule.pushKind(ParticlesModule.kindForId(id));
    try {
      original.call(id, ignoreRange, x, y, z, vx, vy, vz, params);
    } finally {
      ParticlesModule.popKind(previous);
    }
  }

  @WrapMethod(method = "spawnEntityFX(IZDDDDDD[I)Lnet/minecraft/client/particle/EntityFX;", require = 0)
  private EntityFX cbui$particleMultiplier(int id, boolean ignoreRange, double x, double y, double z, double vx, double vy, double vz, int[] params, Operation<EntityFX> original) {
    if (ParticlesModule.allOne()) return original.call(id, ignoreRange, x, y, z, vx, vy, vz, params);
    ParticleKind previous = ParticlesModule.pushKind(ParticlesModule.kindForId(id));
    try {
      EntityFX particle = original.call(id, ignoreRange, x, y, z, vx, vy, vz, params);
      if (particle == null || ParticlesModule.isCarrier(particle)) return particle;
      int n = ParticlesModule.beginRepeat();
      try {
        for (int i = 0; i < n; i++) ParticlesModule.splashExtra(particle, original.call(id, ignoreRange, x, y, z, vx, vy, vz, params), vx, vz);
      } finally {
        if (n > 0) ParticlesModule.endRepeat();
      }
      return particle;
    } finally {
      ParticlesModule.popKind(previous);
    }
  }
}
