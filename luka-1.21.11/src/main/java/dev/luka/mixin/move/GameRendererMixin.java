package dev.luka.mixin.move;

import dev.luka.module.move.ZoomModule;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom's steady head-bob: the walking bob shrinks as the magnification grows. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** The second float local of bobView is the bob strength (the first is the walk distance). */
    @ModifyVariable(method = "bobView", at = @At("STORE"), ordinal = 1, require = 0)
    private float luka$bob(float bob) {
        return bob * ZoomModule.bobScale();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), require = 0)
    private void luka$handStart(CallbackInfo ci) {
        ZoomModule.handPass(true);
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"), require = 0)
    private void luka$handEnd(CallbackInfo ci) {
        ZoomModule.handPass(false);
    }
}
