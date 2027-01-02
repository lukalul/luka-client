package dev.cbui.mixin;

import dev.cbui.config.LinuxWindow;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Copy and paste in a Wayland window, see {@link LinuxWindow#clipboard}. */
@Mixin(GuiScreen.class)
public abstract class ClipboardMixin {
  @Inject(method = "getClipboardString", at = @At("HEAD"), cancellable = true)
  private static void cbui$paste(CallbackInfoReturnable<String> cir) {
    String text = LinuxWindow.clipboard();
    if (text != null) cir.setReturnValue(text);
  }

  @Inject(method = "setClipboardString", at = @At("HEAD"), cancellable = true)
  private static void cbui$copy(String text, CallbackInfo ci) {
    if (LinuxWindow.copy(text)) ci.cancel();
  }
}
