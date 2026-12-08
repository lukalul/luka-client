package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S2EPacketCloseWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks, keep screens open: the close-window packet ends in closeScreenAndDropStack, which also closes whatever
 * screen is open. With a non-container screen open the module resets the container state itself and the call is skipped.
 */
@Mixin(NetHandlerPlayClient.class)
public abstract class ScreenTweaksNetHandlerMixin {
  @Inject(method = "handleCloseWindow", cancellable = true, require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/entity/EntityPlayerSP;closeScreenAndDropStack()V"))
  private void cbui$keepScreenOpen(S2EPacketCloseWindow packet, CallbackInfo ci) {
    if (ScreenTweaksModule.keepScreenOnServerClose()) ci.cancel();
  }
}
