package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cbui.cosmetics.CapeLayer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;

/** Cosmetics: the cape the player chose replaces the game's own cape. RenderPlayer asks hasCape right before drawing it. */
@Mixin(RenderPlayer.class)
public abstract class CosmeticsCapeMixin {
  @Shadow public ModelBiped modelBipedMain;

  @ModifyExpressionValue(
      method = "renderEquippedItems(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;hasCape()Z"),
      require = 0)
  private boolean cbui$cape(boolean hasCape, @Local(argsOnly = true) AbstractClientPlayer player, @Local(argsOnly = true) float partialTicks) {
    boolean custom = false, drawn = false;
    long start = dev.cbui.cosmetics.WingLayer.timing ? System.nanoTime() : 0;
    try {
      custom = CapeLayer.render(player, partialTicks, modelBipedMain);
      drawn = custom || dev.cbui.cosmetics.CapeFlow.game(player, partialTicks, modelBipedMain);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("cape", error);
    }
    try {
      dev.cbui.cosmetics.WingLayer.render(player, partialTicks, custom || hasCape && !player.getHideCape());
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("wings", error);
    }
    try {
      dev.cbui.cosmetics.HatLayer.render(player, partialTicks, modelBipedMain.bipedHead);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("hats", error);
    }
    if (start != 0) dev.cbui.cosmetics.WingLayer.timed(System.nanoTime() - start);
    if (drawn) return false;
    return hasCape;
  }

  /** The game's own cape moves with an emote's torso too. */
  @Inject(method = "renderEquippedItems(Lnet/minecraft/client/entity/AbstractClientPlayer;F)V",
      slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;hasCape()Z")),
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", ordinal = 0, remap = false), require = 0)
  private void cbui$capeOnEmote(AbstractClientPlayer player, float partialTicks, CallbackInfo ci) {
    dev.cbui.feature.emotes.Emotes.attach(player);
  }
}
