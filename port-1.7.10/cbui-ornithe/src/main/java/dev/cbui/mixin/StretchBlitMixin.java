package dev.cbui.mixin;

import dev.cbui.config.Resolution;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The Resolution setting on the normal renderer: the game is drawn at the chosen size, and each frame its framebuffer is
 * drawn over the window's real size, so the picture fills the window (stretched). The Vulkan renderer stretches by
 * itself; see {@link Resolution#blitWidth}.
 */
@Mixin(Minecraft.class)
public abstract class StretchBlitMixin {
  @ModifyArg(method = "runGameLoop()V", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/shader/Framebuffer;framebufferRender(II)V"), index = 0, require = 0)
  private int cbui$stretchWidth(int width) {
    return Resolution.blitWidth(width);
  }

  @ModifyArg(method = "runGameLoop()V", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/shader/Framebuffer;framebufferRender(II)V"), index = 1, require = 0)
  private int cbui$stretchHeight(int height) {
    return Resolution.blitHeight(height);
  }
}
