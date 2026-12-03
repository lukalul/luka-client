package dev.luka.mixin;

import dev.luka.Luka;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The luka menu key (Right Shift) outside menus. */
@Mixin(KeyboardHandler.class)
public abstract class InputMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$key(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (action == 1 && Luka.keyPressed(event.key())) ci.cancel();
    }
}
