package dev.cbui.mixin;

import dev.cbui.feature.emotes.Emotes;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Emotes: jumps, turns, sitting and lying move the whole drawn character. */
@Mixin(RenderPlayer.class)
public abstract class EmoteRenderPlayerMixin {
  @Inject(method = "preRenderCallback(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V", at = @At("RETURN"), require = 0)
  private void cbui$emoteRoot(AbstractClientPlayer player, float partialTicks, CallbackInfo ci) {
    if (Emotes.active(player))
      Emotes.root(player, player.prevLimbSwingAmount + (player.limbSwingAmount - player.prevLimbSwingAmount) * partialTicks);
  }
}
