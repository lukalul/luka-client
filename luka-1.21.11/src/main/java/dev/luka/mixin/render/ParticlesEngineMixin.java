package dev.luka.mixin.render;

import dev.luka.module.render.ParticlesModule;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles: crit and sharpness bursts on entities, and the fade of splash potion bursts as they are added. */
@Mixin(ParticleEngine.class)
public abstract class ParticlesEngineMixin {
    @Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hitBurst(Entity entity, ParticleOptions options, CallbackInfo ci) {
        try {
            if (ParticlesModule.takeOverBurst(entity, options)) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("particles burst", t);
        }
    }

    @Inject(method = "add", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$splashFade(Particle particle, CallbackInfo ci) {
        try {
            float alpha = ParticlesModule.splashAlpha(particle);
            if (alpha < 0f) return;
            if (alpha <= 0f) ci.cancel();
            else ((SpellParticleInvoker) particle).luka$setAlpha(alpha);
        } catch (Throwable t) {
            dev.luka.Luka.report("particles splash fade", t);
        }
    }
}
