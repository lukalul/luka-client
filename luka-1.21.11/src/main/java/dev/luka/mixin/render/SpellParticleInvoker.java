package dev.luka.mixin.render;

import net.minecraft.client.particle.SpellParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Particles: SpellParticle.setAlpha also sets the alpha its tick eases back to, so a faded splash stays faded. */
@Mixin(SpellParticle.class)
public interface SpellParticleInvoker {
    @Invoker("setAlpha")
    void luka$setAlpha(float alpha);
}
