package dev.cbui.mixin;

import dev.cbui.feature.renderscale.RenderScale;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Render scale (feature/renderscale), 1.7.10: the world pass of a frame goes into a scaled framebuffer, then onto the real one
 * before the post shaders and HUD. updateCameraAndRender calls renderWorld from two places (with and without a frame limit); both
 * are hooked. Not required: if a hook is missing the feature notices and stays at 100 %.
 */
@Mixin(EntityRenderer.class)
public abstract class RenderScaleEntityRendererMixin {
  @Inject(method = "updateCameraAndRender", at = @At("HEAD"), require = 0)
  private void cbui$scaleFrameStart(CallbackInfo ci) {
    RenderScale.frameStart();
  }

  @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/EntityRenderer;renderWorld(FJ)V"), require = 0)
  private void cbui$scaleBegin(CallbackInfo ci) {
    RenderScale.beginWorld();
  }

  @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/EntityRenderer;renderWorld(FJ)V", shift = At.Shift.AFTER), require = 0)
  private void cbui$scaleEnd(CallbackInfo ci) {
    RenderScale.endWorld();
  }

  @Inject(method = "renderWorld", at = @At(value = "INVOKE",
      target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", shift = At.Shift.AFTER, remap = false), require = 0)
  private void cbui$scaleViewport(CallbackInfo ci) {
    RenderScale.worldViewport();
  }
}
