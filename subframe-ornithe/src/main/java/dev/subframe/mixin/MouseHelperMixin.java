package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.util.MouseHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the pointer where it is while a replay is open (see SubFrameMod.replayHoldsPointer). */
@Mixin(MouseHelper.class)
abstract class MouseHelperMixin {
    @Inject(method = "grabMouseCursor", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$noGrabInReplay(CallbackInfo ci) {
        if (SubFrameMod.replayHoldsPointer()) {
            ci.cancel();
        }
    }

    @Inject(method = "ungrabMouseCursor", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$noReleaseInReplay(CallbackInfo ci) {
        if (SubFrameMod.replayHoldsPointer()) {
            ci.cancel();
        }
    }
}
