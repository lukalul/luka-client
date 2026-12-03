package dev.subframe.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recording: the player closing a chest or the inventory themselves (the server never sends that back). */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Inject(method = "closeContainer", at = @At("HEAD"), require = 0)
    private void subframe$close(CallbackInfo ci) {
        dev.subframe.Hooks.clientUi(5);
    }
}
