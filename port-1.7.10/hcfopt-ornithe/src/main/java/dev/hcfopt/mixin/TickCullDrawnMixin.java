package dev.hcfopt.mixin;

import dev.hcfopt.TickCull;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks a living entity as drawn when its renderer starts. The priority puts this between two others that may cancel the
 * renderer there: after the entity culling behind walls (1000), so an entity it leaves out counts as not drawn, and before
 * the Vulkan renderer's recorded bodies (1500), which are drawn without the rest of the method.
 */
@Mixin(value = RendererLivingEntity.class, priority = 1400)
abstract class TickCullDrawnMixin {
    @Inject(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At("HEAD"), require = 0)
    private void hcfopt$drawn(EntityLivingBase entity, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
        TickCull.drawn(entity);
    }
}
