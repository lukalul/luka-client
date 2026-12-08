package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.particle.EntityBreakingFX;
import net.minecraft.client.particle.EntityDiggingFX;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.particle.EntityFireworkOverlayFX;
import net.minecraft.client.particle.EntityLargeExplodeFX;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Particles card, "True pack colours": the vertex colour of a particle quad, where the particle's tint meets its texture.
 * EntityFX.renderParticle draws the quad of almost every particle (the others call it through super); explosion puffs and
 * the firework flash draw their own quad with the same colour call, block and item bits with the opaque one. Whatever draws
 * the particle afterwards (vanilla or another renderer) gets the colour from these vertices.
 */
@Mixin({EntityFX.class, EntityDiggingFX.class, EntityBreakingFX.class, EntityLargeExplodeFX.class, EntityFireworkOverlayFX.class})
public abstract class ParticlesPackColourMixin {
  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/Tessellator;setColorRGBA_F(FFFF)V"))
  private void cbui$packColour(Tessellator tessellator, float red, float green, float blue, float alpha) {
    ParticlesModule.packColour((EntityFX) (Object) this, tessellator, red, green, blue, alpha);
  }

  @Redirect(method = "renderParticle", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/Tessellator;setColorOpaque_F(FFF)V"))
  private void cbui$packColourOpaque(Tessellator tessellator, float red, float green, float blue) {
    ParticlesModule.packColourOpaque((EntityFX) (Object) this, tessellator, red, green, blue);
  }
}
