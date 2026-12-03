package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particles card: splash potions (world event 2002). With the burst off only the glass breaking sound plays; otherwise the
 * burst's opacity is applied while vanilla spawns it.
 */
@Mixin(RenderGlobal.class)
public abstract class ParticlesRenderGlobalMixin {
  @Inject(method = "playAuxSFX", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesSplashStart(EntityPlayer player, int sfx, BlockPos pos, int data, CallbackInfo ci) {
    if (!ParticlesModule.splashStart(sfx, data)) return;
    ci.cancel();
    WorldClient world = Minecraft.getMinecraft().theWorld;
    if (world != null) world.playSoundAtPos(pos, "game.potion.smash", 1f, world.rand.nextFloat() * 0.1f + 0.9f, false);
  }

  @Inject(method = "playAuxSFX", at = @At("RETURN"), require = 0)
  private void cbui$particlesSplashEnd(EntityPlayer player, int sfx, BlockPos pos, int data, CallbackInfo ci) {
    ParticlesModule.splashEnd();
  }
}
