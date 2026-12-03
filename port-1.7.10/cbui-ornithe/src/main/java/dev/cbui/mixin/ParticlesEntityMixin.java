package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Particles card: the dust under sprinting entities (client world only). 1.7.10 throws it inline in onEntityUpdate right
 * after its only isSprinting check, so that check reads false there while the dust is off.
 */
@Mixin(Entity.class)
public abstract class ParticlesEntityMixin {
  @WrapOperation(method = "onEntityUpdate",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;isSprinting()Z"), require = 0)
  private boolean cbui$particlesSprintDust(Entity self, Operation<Boolean> original) {
    boolean sprinting = original.call(self);
    if (sprinting && self.worldObj != null && self.worldObj.isRemote && ParticlesModule.hideSprint()) return false;
    return sprinting;
  }
}
