package dev.luka.mixin.blur;

import dev.luka.module.blur.MotionBlurModule;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Motion Blur runs once the world and its post effects are in the main target, before the GUI is drawn over it. 1.21.11
 * has no {@code applyPostEffects()}: render() runs the post chain inline and then calls {@code FogRenderer.endFrame()}
 * (every frame, with or without a world) right before it clears depth and draws the GUI.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/fog/FogRenderer;endFrame()V", shift = At.Shift.AFTER), require = 0)
    private void luka$motionBlur(CallbackInfo ci) {
        MotionBlurModule.afterWorld((GameRenderer) (Object) this);
    }
}
