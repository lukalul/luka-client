package dev.subframe.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the client's own block breaking, whose effects the server never sends back to this player. */
@Mixin(MultiPlayerGameMode.class)
public abstract class GameModeMixin {
    @Inject(method = {"startDestroyBlock", "continueDestroyBlock", "destroyBlock"}, at = @At("HEAD"), require = 0)
    private void subframe$in(CallbackInfoReturnable<Boolean> cir) {
        dev.subframe.Hooks.gameModeIn();
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock", "destroyBlock"}, at = @At("RETURN"), require = 0)
    private void subframe$out(CallbackInfoReturnable<Boolean> cir) {
        dev.subframe.Hooks.gameModeOut();
    }

    @Inject(method = "stopDestroyBlock", at = @At("HEAD"), require = 0)
    private void subframe$stopIn(CallbackInfo ci) {
        dev.subframe.Hooks.gameModeIn();
    }

    @Inject(method = "stopDestroyBlock", at = @At("RETURN"), require = 0)
    private void subframe$stopOut(CallbackInfo ci) {
        dev.subframe.Hooks.gameModeOut();
    }
}
