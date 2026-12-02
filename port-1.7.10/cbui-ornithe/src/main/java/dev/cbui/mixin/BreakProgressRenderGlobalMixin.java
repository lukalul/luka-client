package dev.cbui.mixin;

import dev.cbui.feature.breakprogress.BreakProgressModule;
import java.util.Map;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block Break Progress: drawn once the frame's entities are drawn, with other players' break stages at hand. */
@Mixin(RenderGlobal.class)
public abstract class BreakProgressRenderGlobalMixin {
  /** 1.7.10: a raw Map of entity id to DestroyBlockProgress. */
  @Shadow @Final private Map damagedBlocks;

  @Inject(method = "renderEntities", at = @At("TAIL"), require = 0)
  private void cbui$breakProgress(EntityLivingBase viewer, ICamera camera, float partialTicks, CallbackInfo ci) {
    BreakProgressModule.render(partialTicks, damagedBlocks);
  }
}
