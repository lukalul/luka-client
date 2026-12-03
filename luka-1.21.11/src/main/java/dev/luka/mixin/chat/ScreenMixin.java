package dev.luka.mixin.chat;

import dev.luka.module.chat.AutoReconnectModule;
import dev.luka.module.chat.ScreenshotModule;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Screenshot buttons (hidden client command from a chat click) and Escape on the disconnect screen (Auto Reconnect). */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Inject(method = "clickCommandAction", at = @At("HEAD"), cancellable = true, require = 0)
    private static void luka$clientCommand(LocalPlayer player, String command, Screen screen, CallbackInfo ci) {
        if (ScreenshotModule.command(command)) ci.cancel();
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$escape(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof DisconnectedScreen && event.isEscape() && AutoReconnectModule.escape()) cir.setReturnValue(true);
    }
}
