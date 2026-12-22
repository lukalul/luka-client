package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.screentweaks.ScreenSizes;
import net.minecraft.client.gui.GuiEnchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Screen Tweaks sizes: the enchanting table places its book with a viewport worked out from a fresh ScaledResolution.
 * While the screen draws at its own GUI scale, that resolution reports the screen's scale and size instead, so the book
 * stays on the page.
 */
@Mixin(GuiEnchantment.class)
public abstract class ScreenTweaksEnchantMixin {
  @ModifyExpressionValue(method = "drawGuiContainerBackgroundLayer", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/ScaledResolution;getScaleFactor()I"))
  private int cbui$bookScale(int vanilla) {
    return ScreenSizes.drawScale(vanilla);
  }

  @ModifyExpressionValue(method = "drawGuiContainerBackgroundLayer", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/ScaledResolution;getScaledWidth()I"))
  private int cbui$bookWidth(int vanilla) {
    return ScreenSizes.drawWidth(vanilla);
  }

  @ModifyExpressionValue(method = "drawGuiContainerBackgroundLayer", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/ScaledResolution;getScaledHeight()I"))
  private int cbui$bookHeight(int vanilla) {
    return ScreenSizes.drawHeight(vanilla);
  }

  @WrapOperation(method = "drawGuiContainerBackgroundLayer", require = 0, at = {
      @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;viewport(IIII)V"),
      @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false)})
  private void cbui$bookViewport(int x, int y, int width, int height, Operation<Void> original) {
    original.call(ScreenSizes.book(x, width, height), ScreenSizes.book(y, width, height),
        ScreenSizes.book(width, width, height), ScreenSizes.book(height, width, height));
  }
}
