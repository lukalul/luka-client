package dev.cbui.mixin;

import dev.cbui.feature.hypixel.HypixelChat;
import net.minecraft.client.gui.GuiNewChat;
import net.minecraft.util.IChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hypixel Utilities: every new chat message is read first (and may be hidden by a chat filter). */
@Mixin(GuiNewChat.class)
public abstract class HypixelChatMixin {
  @Inject(method = "printChatMessage", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$hypixelChat(IChatComponent message, CallbackInfo ci) {
    if (HypixelChat.onMessage(message)) ci.cancel();
  }
}
