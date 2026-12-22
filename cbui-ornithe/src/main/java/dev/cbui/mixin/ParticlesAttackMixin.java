package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import dev.cbui.hud.module.ReachModule;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes whom you hit before the game handles it: the Particles card ("Show when attacking"), the Reach label and kills. */
@Mixin(PlayerControllerMP.class)
public abstract class ParticlesAttackMixin {
  @Inject(method = "attackEntity", at = @At("HEAD"), require = 0)
  private void cbui$particlesAttack(EntityPlayer player, Entity target, CallbackInfo ci) {
    ParticlesModule.onAttack(player, target);
    ReachModule.onAttack(player, target);
    dev.cbui.feature.kills.Kills.onAttack(player, target);
    dev.cbui.hud.module.TechniquesModule.onAttack(player, target);
  }
}
