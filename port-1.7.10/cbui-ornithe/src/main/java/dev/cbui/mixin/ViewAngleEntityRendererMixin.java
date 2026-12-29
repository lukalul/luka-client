package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.Cbui;
import dev.cbui.config.OptionSteps;
import dev.cbui.feature.viewangle.ViewAngleModule;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** FOV Changer: the underwater step inside the FOV method; its return value only gets a top, zoom divides it. */
@Mixin(EntityRenderer.class)
public abstract class ViewAngleEntityRendererMixin {
  @ModifyReturnValue(method = "getFOVModifier", at = @At("RETURN"), require = 0)
  private float cbui$widest(float fov) {
    return fov > OptionSteps.WIDEST ? OptionSteps.WIDEST : fov;
  }

  @ModifyConstant(method = "getFOVModifier", constant = @Constant(floatValue = 60.0F), require = 0)
  private float cbui$viewAngleWater(float vanilla) {
    ViewAngleModule module = ViewAngleModule.active();
    if (module == null) return vanilla;
    try {
      return module.waterNumerator(vanilla);
    } catch (Throwable error) {
      Cbui.reportOnce("FOV changer water", error);
      return vanilla;
    }
  }
}
