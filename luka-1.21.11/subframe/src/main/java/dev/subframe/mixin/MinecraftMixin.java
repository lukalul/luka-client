package dev.subframe.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The replay clock, take start/stop, per-tick and per-frame recording, and frame capture for renders. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void subframe$runTick(boolean advance, CallbackInfo ci) {
        dev.subframe.Hooks.runTick();
    }

    // 1.21.11: runTick calls Timer.advanceTime(millis, advanceGameTime) (26.3 called advanceGameTime directly)
    @Redirect(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceTime(JZ)I"), require = 0)
    private int subframe$ticks(DeltaTracker.Timer timer, long millis, boolean advanceGameTime) {
        int replay = dev.subframe.Hooks.replayTicks();
        int live = timer.advanceTime(millis, advanceGameTime);
        return replay >= 0 ? replay : live;
    }

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void subframe$tickStart(CallbackInfo ci) {
        dev.subframe.Hooks.tickStart();
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void subframe$tickEnd(CallbackInfo ci) {
        dev.subframe.Hooks.tickEnd();
    }

    // 1.21.11 has no renderFrame: runTick runs the ticks, then GameRenderer.render(DeltaTracker, boolean) draws the frame
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V"), require = 0)
    private void subframe$frame(boolean advance, CallbackInfo ci) {
        dev.subframe.Hooks.frameStart();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V", shift = At.Shift.AFTER), require = 0)
    private void subframe$drawn(boolean advance, CallbackInfo ci) {
        dev.subframe.Hooks.frameDrawn();
    }
}
