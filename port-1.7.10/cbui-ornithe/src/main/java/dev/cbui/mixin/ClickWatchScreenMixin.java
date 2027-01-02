package dev.cbui.mixin;

import dev.cbui.ClickWatch;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes mouse presses the screen receives. */
@Mixin(GuiScreen.class)
public abstract class ClickWatchScreenMixin {
  @Inject(method = "handleMouseInput", at = @At("HEAD"), require = 0)
  private void cbui$clickWatch(CallbackInfo ci) {
    if (org.lwjgl.input.Mouse.getEventButton() == 0 && org.lwjgl.input.Mouse.getEventButtonState()) ClickWatch.sawPress();
  }
}
