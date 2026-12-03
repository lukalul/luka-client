package dev.hcfopt.mixin;

import dev.hcfopt.TickCull;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks a living entity as drawn when its renderer runs to the end. A renderer cancelled at its start (luka's entity
 * culling behind walls) never gets here, so the entity counts as not drawn.
 */
@Mixin(RendererLivingEntity.class)
abstract class TickCullDrawnMixin {
    @Inject(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V", at = @At("RETURN"))
    private void hcfopt$drawn(EntityLivingBase entity, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
        TickCull.drawn(entity);
    }
}
