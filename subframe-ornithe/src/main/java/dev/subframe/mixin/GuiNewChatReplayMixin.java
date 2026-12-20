package dev.subframe.mixin;

import net.minecraft.client.gui.GuiNewChat;
import net.minecraft.util.IChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Chat in recordings: lines only this client showed are recorded; in a replay the chat is open while it was open. */
@Mixin(GuiNewChat.class)
abstract class GuiNewChatReplayMixin {
    @Inject(method = "printChatMessageWithOptionalDeletion", at = @At("HEAD"), require = 0)
    private void subframe$clientLine(IChatComponent line, int id, CallbackInfo ci) {
        dev.subframe.SubFrameMod.chatLineShown(line, id);
    }

    @Inject(method = "getChatOpen", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$recordedOpen(CallbackInfoReturnable<Boolean> cir) {
        if (dev.subframe.SubFrameMod.recordedChatOpen()) {
            cir.setReturnValue(true);
        }
    }
}
