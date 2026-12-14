package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.LoadingScreenRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No dirt loading screen when a replay swaps worlds (opening one, jumping back): the picture just carries on. */
@Mixin(LoadingScreenRenderer.class)
abstract class LoadingScreenMixin {
    @Inject(method = "setLoadingProgress", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$noLoadingScreen(int progress, CallbackInfo ci) {
        if (SubFrameMod.replaySwapsWorld()) {
            ci.cancel();
        }
    }
}
