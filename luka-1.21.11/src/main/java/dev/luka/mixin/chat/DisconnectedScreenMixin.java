package dev.luka.mixin.chat;

import dev.luka.Luka;
import dev.luka.module.chat.AutoReconnectModule;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Auto Reconnect: a countdown / reconnect button under the disconnect screen's own buttons. */
@Mixin(DisconnectedScreen.class)
public abstract class DisconnectedScreenMixin {
    @Shadow @Final private LinearLayout layout;

    @Inject(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/layouts/LinearLayout;arrangeElements()V"), require = 0)
    private void luka$reconnectButton(CallbackInfo ci) {
        try {
            Button button = AutoReconnectModule.createButton();
            if (button != null) layout.addChild(button);
        } catch (Throwable t) {
            Luka.report("auto reconnect button", t);
        }
    }
}
