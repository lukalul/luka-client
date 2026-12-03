package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Particles card, "Hide own particles in first person": the swirls of your own potion effects ("mobSpell", "mobSpellAmbient"). */
@Mixin(EntityLivingBase.class)
public abstract class ParticlesPotionMixin {
  @Redirect(method = "updatePotionEffects", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;spawnParticle(Ljava/lang/String;DDDDDD)V"))
  private void cbui$ownSwirls(World world, String type, double x, double y, double z, double dx, double dy, double dz) {
    if (!ParticlesModule.hideOwnSwirl((Entity) (Object) this)) world.spawnParticle(type, x, y, z, dx, dy, dz);
  }
}
