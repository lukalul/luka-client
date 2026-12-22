package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticleGlow;
import dev.cbui.feature.particles.ParticleQuad;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.particle.EntityBreakingFX;
import net.minecraft.client.particle.EntityDiggingFX;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.particle.EntityFirework;
import net.minecraft.client.particle.EntityLargeExplodeFX;
import net.minecraft.client.renderer.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Particles card, "True pack colours": the vertex colour of a particle quad, where the particle's tint meets its texture.
 * EntityFX.renderParticle draws the quad of almost every particle (the others call it through super); block bits, item bits,
 * explosion puffs and the firework flash draw their own quad and are hooked here too. Whatever draws the particle afterwards
 * (vanilla or another renderer) gets the colour from these vertices.
 */
@Mixin({EntityFX.class, EntityDiggingFX.class, EntityBreakingFX.class, EntityLargeExplodeFX.class, EntityFirework.OverlayFX.class})
public abstract class ParticlesPackColourMixin {
  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/WorldRenderer;color(FFFF)Lnet/minecraft/client/renderer/WorldRenderer;"))
  private WorldRenderer cbui$packColour(WorldRenderer buffer, float red, float green, float blue, float alpha) {
    return ParticlesModule.packColour((EntityFX) (Object) this, buffer, red, green, blue, alpha);
  }

  /** Particles card, "Glow": in the glow pass the quad's texture corners move onto the round glow spot. */
  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/WorldRenderer;tex(DD)Lnet/minecraft/client/renderer/WorldRenderer;"))
  private WorldRenderer cbui$glowTex(WorldRenderer buffer, double u, double v) {
    return ParticleGlow.tex(buffer, u, v);
  }

  /** Particles card, "Glow in the dark": in the glow pass the light of the quad is full, whatever the particle's own light. */
  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/WorldRenderer;lightmap(II)Lnet/minecraft/client/renderer/WorldRenderer;"))
  private WorldRenderer cbui$glowLight(WorldRenderer buffer, int sky, int block) {
    return ParticleGlow.light(buffer, sky, block);
  }

  /** The corner's place and its end: written straight into the buffer (ParticleQuad), like the three values above. */
  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/WorldRenderer;pos(DDD)Lnet/minecraft/client/renderer/WorldRenderer;"))
  private WorldRenderer cbui$quadPos(WorldRenderer buffer, double x, double y, double z) {
    return ParticleQuad.pos(buffer, x, y, z);
  }

  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/WorldRenderer;endVertex()V"))
  private void cbui$quadEnd(WorldRenderer buffer) {
    ParticleQuad.end(buffer);
  }
}
