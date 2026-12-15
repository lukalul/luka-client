package dev.cbui.mixin;

import dev.cbui.config.Resolution;
import net.minecraft.client.LoadingScreenRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * As {@link StretchBlitMixin}, for the loading screens (joining a world, changing dimension), which draw their own
 * framebuffer to the window.
 */
@Mixin(LoadingScreenRenderer.class)
public abstract class StretchLoadingMixin {
  @ModifyArg(method = "setLoadingProgress(I)V", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/shader/Framebuffer;framebufferRender(II)V"), index = 0, require = 0)
  private int cbui$stretchWidth(int width) {
    return Resolution.blitWidth(width);
  }

  @ModifyArg(method = "setLoadingProgress(I)V", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/shader/Framebuffer;framebufferRender(II)V"), index = 1, require = 0)
  private int cbui$stretchHeight(int height) {
    return Resolution.blitHeight(height);
  }
}
