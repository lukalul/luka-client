package dev.cbui.mixin;

import dev.cbui.cosmetics.CapeLayer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.LayerCape;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cosmetics: the cape the player chose replaces the game's cape layer for the local player. */
@Mixin(LayerCape.class)
public abstract class CosmeticsLayerCapeMixin {
  @Shadow @Final private RenderPlayer playerRenderer;

  @Inject(method = "doRenderLayer(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$cape(AbstractClientPlayer player, float limbSwing, float limbSwingAmount, float partialTicks, float ageInTicks,
      float netHeadYaw, float headPitch, float scale, CallbackInfo ci) {
    boolean custom = false, drawn = false;
    long start = dev.cbui.cosmetics.WingLayer.timing ? System.nanoTime() : 0;
    try {
      custom = CapeLayer.render(player, partialTicks, playerRenderer.getMainModel());
      drawn = custom || dev.cbui.cosmetics.CapeFlow.game(player, partialTicks, playerRenderer.getMainModel());
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("cape", error);
    }
    try {
      dev.cbui.cosmetics.WingLayer.render(player, partialTicks, custom);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("wings", error);
    }
    try {
      dev.cbui.cosmetics.HatLayer.render(player, partialTicks, playerRenderer.getMainModel().bipedHead);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("hats", error);
    }
    if (start != 0) dev.cbui.cosmetics.WingLayer.timed(System.nanoTime() - start);
    if (drawn) ci.cancel();
  }

  /** The game's own cape moves with an emote's torso too. */
  @Inject(method = "doRenderLayer(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 0), require = 0)
  private void cbui$capeOnEmote(AbstractClientPlayer player, float limbSwing, float limbSwingAmount, float partialTicks, float ageInTicks,
      float netHeadYaw, float headPitch, float scale, CallbackInfo ci) {
    dev.cbui.feature.emotes.Emotes.attach(player);
  }
}
