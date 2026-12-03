package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: notes whom you hit (for "Show when attacking") before the game handles the hit. */
@Mixin(PlayerControllerMP.class)
public abstract class ParticlesAttackMixin {
  @Inject(method = "attackEntity", at = @At("HEAD"), require = 0)
  private void cbui$particlesAttack(EntityPlayer player, Entity target, CallbackInfo ci) {
    ParticlesModule.onAttack(player, target);
  }
}
