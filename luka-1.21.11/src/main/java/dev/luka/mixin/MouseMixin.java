package dev.luka.mixin;

import dev.luka.Luka;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mouse presses and releases: CPS, key settings bound to mouse buttons. */
@Mixin(MouseHandler.class)
public abstract class MouseMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$button(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        if (Luka.mouseButton(info.button(), action == 1)) ci.cancel();
    }
}
