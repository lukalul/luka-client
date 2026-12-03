package dev.luka.mixin;

import dev.luka.Luka;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /** Start of every frame: the FPS profiler's frame timer (one check while it is off). */
    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void luka$frame(boolean advanceGameTime, CallbackInfo ci) {
        dev.luka.module.info.FpsProfiler.frame();
    }

    @Inject(method = "tick", at = @At("TAIL"), require = 0)
    private void luka$tick(CallbackInfo ci) {
        Luka.tick();
    }
}
