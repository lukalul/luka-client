package dev.luka.mixin.move;

import dev.luka.module.move.SmoothSkiesModule;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.SkyRenderState;
import net.minecraft.world.level.LevelHeightAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Smooth Skies: horizon height, dark lower disc, sunrise glow and the void sky. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
    @Redirect(method = "shouldRenderDarkDisc", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel$ClientLevelData;getHorizonHeight(Lnet/minecraft/world/level/LevelHeightAccessor;)D"), require = 0)
    private double luka$horizon(ClientLevel.ClientLevelData data, LevelHeightAccessor level) {
        double vanilla = data.getHorizonHeight(level);
        return level instanceof ClientLevel cl ? SmoothSkiesModule.horizon(cl, vanilla) : vanilla;
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"), require = 0)
    private void luka$lowerSky(ClientLevel level, float partial, Camera camera, SkyRenderState state, CallbackInfo ci) {
        if (state != null && SmoothSkiesModule.hidesLowerSky()) state.shouldRenderDarkDisc = false;
    }

    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$glow(CallbackInfo ci) {
        if (SmoothSkiesModule.hidesGlow()) ci.cancel();
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$voidSky(CallbackInfo ci) {
        try {
            if (SmoothSkiesModule.skipsWholeSky()) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("smooth skies void", t);
        }
    }
}
