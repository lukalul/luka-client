package dev.cbui.mixin;

import dev.cbui.config.Resolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A stretched resolution on the normal renderer: LWJGL's window reports the chosen size, as {@link PylonDisplayMixin} does
 * for the Vulkan renderer's window. The library's own mouse code gets the real size ({@link LwjglMouseMixin}).
 */
@Pseudo
@Mixin(targets = "org.lwjgl.opengl.Display", remap = false)
public abstract class LwjglDisplayMixin {
  @Inject(method = "getWidth", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
  private static void cbui$width(CallbackInfoReturnable<Integer> cir) {
    if (!Resolution.lwjgl) return;
    Resolution.realWidth = cir.getReturnValueI();
    cir.setReturnValue(Resolution.borderlessWidth);
  }

  @Inject(method = "getHeight", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
  private static void cbui$height(CallbackInfoReturnable<Integer> cir) {
    if (!Resolution.lwjgl) return;
    Resolution.realHeight = cir.getReturnValueI();
    cir.setReturnValue(Resolution.borderlessHeight);
  }
}
