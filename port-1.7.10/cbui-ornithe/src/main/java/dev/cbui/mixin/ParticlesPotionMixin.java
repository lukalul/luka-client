package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Particles card, "Hide own particles in first person": the swirls of your own potion effects ("mobSpell", "mobSpellAmbient"). */
@Mixin(EntityLivingBase.class)
public abstract class ParticlesPotionMixin {
  // a condition, not a redirect: hcfopt redirects the same call to keep the swirls out of the first-person camera
  @WrapWithCondition(method = "updatePotionEffects", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;spawnParticle(Ljava/lang/String;DDDDDD)V"))
  private boolean cbui$ownSwirls(World world, String type, double x, double y, double z, double dx, double dy, double dz) {
    return !ParticlesModule.hideOwnSwirl((Entity) (Object) this);
  }
}
