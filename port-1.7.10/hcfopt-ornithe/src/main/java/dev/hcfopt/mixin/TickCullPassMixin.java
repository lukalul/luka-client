package dev.hcfopt.mixin;

import dev.hcfopt.TickCull;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts world render passes for {@link TickCull}: if entities are never drawn here, nothing is culled. */
@Mixin(RenderGlobal.class)
abstract class TickCullPassMixin {
    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void hcfopt$pass(EntityLivingBase camera, ICamera frustum, float partialTicks, CallbackInfo ci) {
        TickCull.renderPass();
    }
}
