package dev.cbui.mixin;

import dev.cbui.cosmetics.HatLayer;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Cosmetics: the name of a player with a hat goes above the hat. At the start of the name method, whoever calls it, and
 * before the others there (OverHeadMixin at 500, the nametag card at 1100).
 */
@Mixin(value = RendererLivingEntity.class, priority = 400)
public abstract class HatNameMixin {
  @ModifyVariable(method = "passSpecialRender(Lnet/minecraft/entity/EntityLivingBase;DDD)V", at = @At("HEAD"), ordinal = 1, argsOnly = true, require = 0)
  private double cbui$aboveHat(double y, EntityLivingBase entity) {
    return y + HatLayer.nameLift(entity);
  }
}
