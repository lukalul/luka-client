package dev.cbui.mixin;

import dev.cbui.Cbui;
import dev.cbui.feature.cheatwatch.CheatWatchModule;
import net.minecraft.client.gui.GuiScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cheater Alerts: a click on "Forget" is answered here, before chat history or the server see it. */
@Mixin(GuiScreen.class)
public abstract class CheatWatchChatMixin {
  @Inject(method = "sendChatMessage(Ljava/lang/String;Z)V", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$forgetFlagged(String message, boolean addToChat, CallbackInfo ci) {
    try {
      if (CheatWatchModule.command(message)) ci.cancel();
    } catch (Throwable error) {
      Cbui.reportOnce("cheater alerts command", error);
    }
  }
}
