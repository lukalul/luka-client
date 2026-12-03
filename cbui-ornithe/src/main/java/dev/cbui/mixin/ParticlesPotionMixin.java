package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Particles card, "Hide own particles in first person": the swirls of your own potion effects. */
@Mixin(EntityLivingBase.class)
public abstract class ParticlesPotionMixin {
  @Redirect(method = "updatePotionEffects", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;spawnParticle(Lnet/minecraft/util/EnumParticleTypes;DDDDDD[I)V"))
  private void cbui$ownSwirls(World world, EnumParticleTypes type, double x, double y, double z, double dx, double dy, double dz, int... args) {
    if (!ParticlesModule.hideOwnSwirl((Entity) (Object) this)) world.spawnParticle(type, x, y, z, dx, dy, dz, args);
  }
}
