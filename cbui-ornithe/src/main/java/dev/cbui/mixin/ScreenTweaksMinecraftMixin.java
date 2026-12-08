package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks, keep cursor: the cursor position is noted whenever an open screen is closed or replaced, and put back
 * right after setIngameNotInFocus has released the mouse to the window centre for a newly opened screen.
 */
@Mixin(Minecraft.class)
public abstract class ScreenTweaksMinecraftMixin {
  @Shadow public GuiScreen currentScreen;

  @Inject(method = "displayGuiScreen", at = @At("HEAD"), require = 0)
  private void cbui$screenClosing(GuiScreen screen, CallbackInfo ci) {
    if (currentScreen != null) ScreenTweaksModule.screenClosing();
  }

  @Inject(method = "setIngameNotInFocus", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/util/MouseHelper;ungrabMouseCursor()V", shift = At.Shift.AFTER))
  private void cbui$cursorReleased(CallbackInfo ci) {
    ScreenTweaksModule.cursorReleased(currentScreen);
  }
}
