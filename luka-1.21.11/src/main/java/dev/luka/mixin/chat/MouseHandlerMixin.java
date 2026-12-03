package dev.luka.mixin.chat;

import dev.luka.module.chat.ChatMacrosModule;
import dev.luka.module.chat.ScrollTweaksModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.ScrollWheelHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scroll Tweaks (hotbar wheel step) and Chat Macros bound to mouse buttons while a menu is open. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Redirect(method = "onScroll",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ScrollWheelHandler;getNextScrollWheelSelection(DII)I"),
            require = 0)
    private int luka$hotbarWheel(double delta, int slot, int slots) {
        int tweaked = -1;
        try {
            tweaked = ScrollTweaksModule.slotAfter(delta, slot, slots);
        } catch (Throwable ignored) {
            // vanilla step
        }
        return tweaked >= 0 ? tweaked : ScrollWheelHandler.getNextScrollWheelSelection(delta, slot, slots);
    }

    @Inject(method = "onButton", at = @At("HEAD"), require = 0)
    private void luka$macroButton(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        if (action == 1 && Minecraft.getInstance().screen != null) ChatMacrosModule.inMenu(-info.button());
    }
}
