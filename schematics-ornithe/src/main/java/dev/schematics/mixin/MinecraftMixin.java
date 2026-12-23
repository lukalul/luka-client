package dev.schematics.mixin;

import dev.schematics.Schematics;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "startGame", at = @At("RETURN"), require = 0)
    private void schematics$start(CallbackInfo ci) {
        Schematics.start();
    }

    @Inject(method = "runTick", at = @At("RETURN"), require = 0)
    private void schematics$tick(CallbackInfo ci) {
        Schematics.tick();
    }

    /** While corners are picked, clicks belong to the picking and never reach the game. */
    @Inject(method = "clickMouse", at = @At("HEAD"), cancellable = true, require = 0)
    private void schematics$attack(CallbackInfo ci) {
        if (Schematics.attack()) ci.cancel();
    }

    @Inject(method = "sendClickBlockToController", at = @At("HEAD"), cancellable = true, require = 0)
    private void schematics$held(boolean down, CallbackInfo ci) {
        if (down && Schematics.held()) ci.cancel();
    }

    @Inject(method = "rightClickMouse", at = @At("HEAD"), cancellable = true, require = 0)
    private void schematics$use(CallbackInfo ci) {
        if (Schematics.use()) ci.cancel();
    }
}
