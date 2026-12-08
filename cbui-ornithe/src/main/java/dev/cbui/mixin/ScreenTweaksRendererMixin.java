package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.screentweaks.ScreenSizes;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Screen Tweaks sizes: a container laid out at its own GUI scale draws under the projection of that scale, with the
 * cursor position worked out in its units. Any other screen draws exactly as before.
 */
@Mixin(EntityRenderer.class)
public abstract class ScreenTweaksRendererMixin {
  @WrapOperation(method = "updateCameraAndRender", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiScreen;drawScreen(IIF)V"))
  private void cbui$sizedScreen(GuiScreen screen, int mouseX, int mouseY, float partialTicks, Operation<Void> original) {
    if (!ScreenSizes.beginScreen(screen)) {
      original.call(screen, mouseX, mouseY, partialTicks);
      return;
    }
    try {
      original.call(screen, ScreenSizes.mouseX(screen), ScreenSizes.mouseY(screen), partialTicks);
    } finally {
      ScreenSizes.endScreen();
    }
  }
}
