package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Particles card: splash potions (world event 2002). With the burst off only the glass breaking sound plays; otherwise the
 * burst's opacity is applied while vanilla spawns it.
 */
@Mixin(RenderGlobal.class)
public abstract class ParticlesRenderGlobalMixin {
  @WrapMethod(method = "playAuxSFX", require = 0)
  private void cbui$particlesSplash(EntityPlayer player, int sfx, BlockPos pos, int data, Operation<Void> original) {
    if (ParticlesModule.splashStart(sfx, data)) {
      WorldClient world = Minecraft.getMinecraft().theWorld;
      if (world != null) world.playSoundAtPos(pos, "game.potion.smash", 1f, world.rand.nextFloat() * 0.1f + 0.9f, false);
      return;
    }
    try {
      original.call(player, sfx, pos, data);
    } finally {
      ParticlesModule.splashEnd();
    }
  }
}
