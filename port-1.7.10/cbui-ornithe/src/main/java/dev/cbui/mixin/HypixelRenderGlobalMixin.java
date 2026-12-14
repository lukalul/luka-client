package dev.cbui.mixin;

import dev.cbui.feature.hypixel.HeightLayer;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hypixel Utilities: the Bed Wars build-limit layer, drawn once the frame's entities are drawn. */
@Mixin(RenderGlobal.class)
public abstract class HypixelRenderGlobalMixin {
  @Inject(method = "renderEntities", at = @At("TAIL"), require = 0)
  private void cbui$hypixelHeightLayer(EntityLivingBase viewer, ICamera camera, float partialTicks, CallbackInfo ci) {
    try {
      HeightLayer.render(partialTicks);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("hypixel height layer", error);
    }
  }
}
