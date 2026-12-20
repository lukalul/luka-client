package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cbui.cosmetics.CapeLayer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Cosmetics: the cape the player chose replaces the game's own cape. RenderPlayer asks hasCape right before drawing it. */
@Mixin(RenderPlayer.class)
public abstract class CosmeticsCapeMixin {
  @ModifyExpressionValue(
      method = "renderEquippedItems(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;hasCape()Z"),
      require = 0)
  private boolean cbui$cape(boolean hasCape, @Local(argsOnly = true) AbstractClientPlayer player, @Local(argsOnly = true) float partialTicks) {
    boolean custom = false;
    long start = dev.cbui.cosmetics.WingLayer.timing ? System.nanoTime() : 0;
    try {
      custom = CapeLayer.render(player, partialTicks);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("cape", error);
    }
    try {
      dev.cbui.cosmetics.WingLayer.render(player, partialTicks, custom || hasCape && !player.getHideCape());
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("wings", error);
    }
    if (start != 0) dev.cbui.cosmetics.WingLayer.timed(System.nanoTime() - start);
    if (custom) return false;
    return hasCape;
  }
}
