package dev.cbui.mixin;

import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mob being drawn, for {@link dev.cbui.render.MobVariants}: instancing is told its model and texture, not the mob. */
@Mixin(value = RendererLivingEntity.class, priority = 500)
public abstract class MobVariantsCurrentMixin {
  @Inject(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At("HEAD"), require = 0)
  private void cbui$current(EntityLivingBase mob, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
    dev.cbui.render.MobVariants.current = mob;
  }

  @Inject(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At("RETURN"), require = 0)
  private void cbui$done(EntityLivingBase mob, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
    dev.cbui.render.MobVariants.current = null;
  }
}
