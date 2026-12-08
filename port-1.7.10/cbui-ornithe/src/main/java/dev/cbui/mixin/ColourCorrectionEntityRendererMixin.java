package dev.cbui.mixin;

import dev.cbui.feature.colourcorrection.ColourCorrection;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Colour Correction (feature/colourcorrection): its pass runs where the frame switches from the world to the HUD (the
 * profiler's "gui" section), after the world, the hand and the post shaders, before anything of the HUD is drawn.
 * Not required: without the hook the card simply does nothing.
 */
@Mixin(EntityRenderer.class)
public abstract class ColourCorrectionEntityRendererMixin {
  @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", shift = At.Shift.BEFORE), require = 0)
  private void cbui$colourCorrection(CallbackInfo ci) {
    ColourCorrection.afterWorld();
  }
}
