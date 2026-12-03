package dev.subframe.mixin;

import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** During a replay the partial tick is the replay's. */
@Mixin(DeltaTracker.Timer.class)
public abstract class TimerMixin {
    @Inject(method = "getGameTimeDeltaPartialTick", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$partial(boolean runsNormally, CallbackInfoReturnable<Float> cir) {
        float p = dev.subframe.Hooks.partialTick();
        if (p >= 0) {
            cir.setReturnValue(p);
        }
    }
}
