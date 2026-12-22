package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.util.Timer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow private Timer timer;

    /** Every world change runs a full garbage collection; a replay changes worlds on each jump back. */
    @org.spongepowered.asm.mixin.injection.Redirect(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/System;gc()V"), require = 0)
    private void subframe$noGcInReplay() {
        if (!SubFrameMod.replaySwapsWorld()) {
            System.gc();
        }
    }

    /**
     * The game opens its pause menu when the window has no focus and no screen is open. A render (and the hidden
     * background render game, which never has focus) would then draw that menu into every frame of the video.
     */
    @Inject(method = "displayInGameMenu", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$noPauseMenuInRender(CallbackInfo ci) {
        if (SubFrameMod.keepPauseMenuShut()) {
            ci.cancel();
        }
    }

    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void subframe$tickStart(CallbackInfo ci) {
        SubFrameMod.onClientTickStart();
    }

    @Inject(method = "runTick", at = @At("RETURN"), require = 0)
    private void subframe$tickEnd(CallbackInfo ci) {
        SubFrameMod.onClientTickEnd();
    }

    @Inject(method = "runGameLoop", at = @At("HEAD"), require = 0)
    private void subframe$renderStart(CallbackInfo ci) {
        SubFrameMod.onRenderStart();
    }

    @Inject(method = "runGameLoop", at = @At("RETURN"), require = 0)
    private void subframe$renderEnd(CallbackInfo ci) {
        SubFrameMod.onRenderEnd(timer.renderPartialTicks);
    }

    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;)V", at = @At("HEAD"), require = 0)
    private void subframe$worldLoaded(WorldClient world, CallbackInfo ci) {
        if (world != null) {
            SubFrameMod.onWorldLoaded(world);
        }
    }
}
