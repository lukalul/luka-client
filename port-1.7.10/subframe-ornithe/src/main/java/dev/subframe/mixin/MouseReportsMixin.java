package dev.subframe.mixin;

import dev.subframe.MouseReports;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps every mouse report the window library delivers, so the aim between frames is not lost. */
@Pseudo
@Mixin(targets = "pl.tomgirl.pylon.window.MouseSdl", remap = false)
abstract class MouseReportsMixin {
    @Shadow(remap = false)
    private boolean grabbed;

    @Inject(method = "putMouseMotionEvent(DDJ)V", at = @At("HEAD"), require = 0, remap = false)
    private void subframe$mouseReport(double x, double y, long nanos, CallbackInfo ci) {
        if (grabbed) {
            MouseReports.add(x, y, nanos);
        }
    }
}
