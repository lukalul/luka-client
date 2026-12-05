package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.cbui.Cbui;
import dev.cbui.feature.steadycam.SteadyCamModule;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * the steady camera card: lets each bob and hurt-tilt call of the world pass and the hand pass be skipped on its own, and zeroes
 * the sideways part of the bob. Conditions, not cancels, so zoom's and BetterHurtCam's hooks on the same calls still run.
 */
@Mixin(EntityRenderer.class)
public abstract class SteadyCamEntityRendererMixin {
  @WrapWithCondition(method = "setupCameraTransform",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;setupViewBobbing(F)V"), require = 0)
  private boolean cbui$steadyViewBob(EntityRenderer self, float partialTicks) {
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module == null || module.keepsViewBob();
    } catch (Throwable error) {
      Cbui.reportOnce("shake tweaks view bob", error);
      return true;
    }
  }

  @WrapWithCondition(method = "setupCameraTransform",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;hurtCameraEffect(F)V"), require = 0)
  private boolean cbui$steadyViewHurt(EntityRenderer self, float partialTicks) {
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module == null || module.keepsViewHurt();
    } catch (Throwable error) {
      Cbui.reportOnce("shake tweaks view hurt", error);
      return true;
    }
  }

  @WrapWithCondition(method = "renderHand",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;setupViewBobbing(F)V"), require = 0)
  private boolean cbui$steadyHandBob(EntityRenderer self, float partialTicks) {
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module == null || module.keepsHandBob();
    } catch (Throwable error) {
      Cbui.reportOnce("shake tweaks hand bob", error);
      return true;
    }
  }

  @WrapWithCondition(method = "renderHand",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/EntityRenderer;hurtCameraEffect(F)V"), require = 0)
  private boolean cbui$steadyHandHurt(EntityRenderer self, float partialTicks) {
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module == null || module.keepsHandHurt();
    } catch (Throwable error) {
      Cbui.reportOnce("shake tweaks hand hurt", error);
      return true;
    }
  }

  /** The first translation of the bob: its X is the sideways shift. */
  @ModifyArg(method = "setupViewBobbing",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 0),
      index = 0, require = 0)
  private float cbui$steadySideShift(float x) {
    return cbui$vertical() ? 0f : x;
  }

  /** The first rotation of the bob is the roll around the view axis. */
  @ModifyArg(method = "setupViewBobbing",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;rotate(FFFF)V", ordinal = 0),
      index = 0, require = 0)
  private float cbui$steadyRoll(float angle) {
    return cbui$vertical() ? 0f : angle;
  }

  /**
   * Parallax Fix (MC-1846): in first person, orientCamera steps the camera 0.1 block back from the eyes (its only -0.1F,
   * checked in the bytecode of both versions). The option drops that step, so the view starts at the eyes.
   * The F3 axis crosshair (renderWorldDirections) is drawn at the eyes through orientCamera too; without the step it would
   * sit inside the near clip plane and vanish, so the step is kept while it is drawn (it looks exactly as in vanilla).
   */
  @ModifyConstant(method = "orientCamera", constant = @Constant(floatValue = -0.1F), require = 0)
  private float cbui$parallaxFix(float back) {
    if (cbui$drawingAxes) return back;
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module != null && module.parallaxFix() ? 0f : back;
    } catch (Throwable error) {
      Cbui.reportOnce("camera parallax fix", error);
      return back;
    }
  }

  /** True while the F3 axis crosshair is being drawn (see {@link #cbui$parallaxFix}). */
  @Unique private static boolean cbui$drawingAxes;

  @Inject(method = "renderWorldDirections", at = @At("HEAD"), require = 0)
  private void cbui$axesStart(float partialTicks, CallbackInfo ci) { cbui$drawingAxes = true; }

  @Inject(method = "renderWorldDirections", at = @At("RETURN"), require = 0)
  private void cbui$axesEnd(float partialTicks, CallbackInfo ci) { cbui$drawingAxes = false; }

  private static boolean cbui$vertical() {
    try {
      SteadyCamModule module = SteadyCamModule.active();
      return module != null && module.verticalBobOnly();
    } catch (Throwable error) {
      Cbui.reportOnce("shake tweaks vertical bob", error);
      return false;
    }
  }
}
