package dev.luka.mixin.speed;

import dev.luka.perf.ParticleSectionCull;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Quad particles on Sodium (SpeedPlugin applies this only with Sodium installed): vanilla's frustum test, then the section
 * test of {@link ParticleSectionCull}. A redirect, not a wrap: it runs for every particle every frame (a wrap made an
 * operation object per call).
 */
@Mixin(QuadParticleGroup.class)
abstract class QuadParticleCullMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void luka$pass(Frustum frustum, Camera camera, float partialTick, CallbackInfoReturnable<?> cir) {
        ParticleSectionCull.begin();
    }

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;pointInFrustum(DDD)Z"))
    private boolean luka$visible(Frustum frustum, double x, double y, double z) {
        if (!frustum.pointInFrustum(x, y, z)) return false;
        return !ParticleSectionCull.active() || ParticleSectionCull.visible(x, y, z);
    }
}
