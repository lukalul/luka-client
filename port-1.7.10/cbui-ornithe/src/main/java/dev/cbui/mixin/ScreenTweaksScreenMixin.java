package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.ScreenSizes;
import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks on every screen: the two colours of the in-world shade (background opacity, container screens only), and
 * the size a container screen is laid out at (its own GUI scale, see {@link ScreenSizes}).
 */
@Mixin(GuiScreen.class)
public abstract class ScreenTweaksScreenMixin {
  /**
   * A container given the window's scaled size is given the size of its own scale instead: the call is skipped and made
   * again with that size, so every hook on this method and on initGui sees the size the screen really gets.
   */
  @Inject(method = "setWorldAndResolution", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$containerSize(Minecraft mc, int width, int height, CallbackInfo ci) {
    if (!((Object) this instanceof GuiContainer)) return;
    int[] size = ScreenSizes.containerSize((GuiScreen) (Object) this, width, height);
    if (size == null) return;
    ci.cancel();
    ((GuiScreen) (Object) this).setWorldAndResolution(mc, size[0], size[1]);
  }

  @ModifyArg(method = "drawWorldBackground", index = 4, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiScreen;drawGradientRect(IIIIII)V"))
  private int cbui$shadeTop(int colour) {
    return (Object) this instanceof GuiContainer ? ScreenTweaksModule.shade(colour) : colour;
  }

  @ModifyArg(method = "drawWorldBackground", index = 5, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/GuiScreen;drawGradientRect(IIIIII)V"))
  private int cbui$shadeBottom(int colour) {
    return (Object) this instanceof GuiContainer ? ScreenTweaksModule.shade(colour) : colour;
  }
}
