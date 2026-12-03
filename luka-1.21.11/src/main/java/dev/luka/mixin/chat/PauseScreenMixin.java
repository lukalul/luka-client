package dev.luka.mixin.chat;

import dev.luka.module.chat.ConfirmDisconnectModule;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Confirm Disconnect: the pause menu's leave button. Its press handler is the lambda {@code lambda$createPauseMenu$10}
 * (sets the button inactive, then offers a pending report draft and disconnects).
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin {
    @Inject(method = "method_19836", at = @At("HEAD"), cancellable = true, require = 0) // 1.21.11 leave-button lambda (26.3: lambda$createPauseMenu$10)
    private void luka$confirmLeave(Button button, CallbackInfo ci) {
        if (ConfirmDisconnectModule.holdBack((PauseScreen) (Object) this, button)) ci.cancel();
    }
}
