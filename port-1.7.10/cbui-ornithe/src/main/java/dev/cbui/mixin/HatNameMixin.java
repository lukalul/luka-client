package dev.cbui.mixin;

import dev.cbui.cosmetics.HatLayer;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Cosmetics: the name of a player with a hat goes above the hat. */
@Mixin(RendererLivingEntity.class)
public abstract class HatNameMixin {
  @ModifyArg(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;passSpecialRender(Lnet/minecraft/entity/EntityLivingBase;DDD)V"), index = 2, require = 0)
  private double cbui$aboveHat(EntityLivingBase entity, double x, double y, double z) {
    return y + HatLayer.nameLift(entity);
  }
}
