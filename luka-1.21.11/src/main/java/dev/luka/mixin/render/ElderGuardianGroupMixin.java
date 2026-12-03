package dev.luka.mixin.render;

import dev.luka.module.render.OverlayTweaks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Overlay Tweaks: curse flash strength 0 draws no elder guardian face at all. */
@Mixin(targets = "net.minecraft.client.particle.ElderGuardianParticleGroup$State")
public abstract class ElderGuardianGroupMixin {
    @Inject(method = "submit", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$skipCurse(SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (OverlayTweaks.skipCurse()) ci.cancel();
    }
}
