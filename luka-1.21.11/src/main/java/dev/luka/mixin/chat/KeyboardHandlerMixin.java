package dev.luka.mixin.chat;

import dev.luka.module.chat.ChatMacrosModule;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chat Macros keys while a menu is open (outside menus the core hands keys to Module.onKey). */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), require = 0)
    private void luka$macroKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (action == 1 && Minecraft.getInstance().screen != null) ChatMacrosModule.inMenu(event.key());
    }
}
