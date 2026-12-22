package dev.hcfopt.mixin;

import dev.hcfopt.HcfOptHooks;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(EffectRenderer.class)
abstract class EffectRendererMixin {
    @Shadow private List[] fxLayers;
    @Shadow protected net.minecraft.world.World worldObj;

    @Inject(method = "addEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void hcfopt$particleAdmission(EntityFX particle, CallbackInfo ci) {
        if (!HcfOptHooks.allowParticle(particle, fxLayers)) ci.cancel();
    }

    @org.spongepowered.asm.mixin.Unique private long hcfopt$updateStart;

    @Inject(method = "updateEffects", at = @At("HEAD"), require = 0)
    private void hcfopt$updateStart(CallbackInfo ci) {
        hcfopt$updateStart = System.nanoTime();
        dev.hcfopt.ParticleFreeMove.begin(worldObj);
    }

    @Inject(method = "updateEffects", at = @At("RETURN"), require = 0)
    private void hcfopt$updateEnd(CallbackInfo ci) {
        dev.hcfopt.ParticleBench.updateNanos += System.nanoTime() - hcfopt$updateStart;
        dev.hcfopt.ParticleBench.updates++;
        dev.hcfopt.ParticleFreeMove.end();
    }

    /** Particles outside the view: the light lookup and the quad are both skipped (see ParticleFrustum). */
    @Inject(method = "renderParticles", at = @At("HEAD"), require = 0)
    private void hcfopt$frustumBegin(net.minecraft.entity.Entity camera, float tickDelta, CallbackInfo ci) {
        dev.hcfopt.ParticleFrustum.begin(ClippingHelperAccessor.hcfopt$current());
    }

    @Inject(method = "renderParticles", at = @At("RETURN"), require = 0)
    private void hcfopt$frustumEnd(net.minecraft.entity.Entity camera, float tickDelta, CallbackInfo ci) {
        dev.hcfopt.ParticleFrustum.end();
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "renderParticles", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/EntityFX;getBrightnessForRender(F)I"))
    private int hcfopt$frustumLight(EntityFX particle, float tickDelta) {
        return dev.hcfopt.ParticleFrustum.decide(particle) ? particle.getBrightnessForRender(tickDelta) : 0;
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "renderParticles", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/EntityFX;renderParticle(Lnet/minecraft/client/renderer/Tessellator;FFFFFF)V"))
    private void hcfopt$frustumDraw(EntityFX particle, net.minecraft.client.renderer.Tessellator tessellator, float t, float a, float b, float c, float d, float e) {
        if (dev.hcfopt.ParticleFrustum.decided()) particle.renderParticle(tessellator, t, a, b, c, d, e);
    }
}
