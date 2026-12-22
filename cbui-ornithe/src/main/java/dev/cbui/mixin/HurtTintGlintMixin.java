package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.model.ModelBase;
import dev.cbui.Cbui;
import dev.cbui.feature.hurttint.HurtTintModule;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * DamageTint "Leave enchant glint untinted": with Tint armour too, the hurt overlay is switched off while the armour's
 * enchantment glint is drawn and switched back on for the next armour piece, so only the armour itself takes the colour.
 * "Hide armour glint on hit": the glint is not drawn at all while the hurt overlay shows.
 */
@Mixin(LayerArmorBase.class)
public abstract class HurtTintGlintMixin {
  @Shadow @Final private RendererLivingEntity<?> renderer;
  @Unique private boolean cbui$overlayParked;
  @Unique private HurtTintModule.Collected cbui$collected;
  @Unique private float cbui$red, cbui$green, cbui$blue, cbui$alpha;

  private static final String GLINT = "Lnet/minecraft/client/renderer/entity/layers/LayerArmorBase;renderGlint"
      + "(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/client/model/ModelBase;FFFFFFF)V";

  @WrapWithCondition(method = "renderLayer", at = @At(value = "INVOKE", target = GLINT), require = 0)
  private boolean cbui$glintShown(LayerArmorBase<?> layer, EntityLivingBase entity, ModelBase model, float limbSwing,
      float limbSwingAmount, float partialTicks, float ageInTicks, float netHeadYaw, float headPitch, float scale) {
    try {
      return !HurtTintModule.hidesGlint(entity, partialTicks);
    } catch (Throwable error) {
      Cbui.reportOnce("damage tint glint", error);
      return true;
    }
  }

  @Inject(method = "renderLayer", at = @At(value = "INVOKE", target = GLINT), require = 0)
  private void cbui$glintStart(EntityLivingBase entity, float limbSwing, float limbSwingAmount, float partialTicks,
      float ageInTicks, float netHeadYaw, float headPitch, float scale, int armorSlot, CallbackInfo ci) {
    cbui$overlayParked = false;
    cbui$collected = null;
    try {
      HurtTintModule.Collected collected = HurtTintModule.collected;
      if (!HurtTintModule.overlayOn && collected == null || !HurtTintModule.glintUntinted()) return;
      if (collected != null) {
        cbui$red = HurtTintModule.overlayRed;
        cbui$green = HurtTintModule.overlayGreen;
        cbui$blue = HurtTintModule.overlayBlue;
        cbui$alpha = HurtTintModule.overlayAlpha;
        collected.cbui$overlay(0F, 0F, 0F, 0F);
        cbui$collected = collected;
        return;
      }
      ((HurtTintRendererInvoker) renderer).cbui$unsetBrightness();
      cbui$overlayParked = true;
    } catch (Throwable error) {
      Cbui.reportOnce("damage tint glint", error);
    }
  }

  @Inject(method = "renderLayer", at = @At(value = "INVOKE", target = GLINT, shift = At.Shift.AFTER), require = 0)
  private void cbui$glintEnd(EntityLivingBase entity, float limbSwing, float limbSwingAmount, float partialTicks,
      float ageInTicks, float netHeadYaw, float headPitch, float scale, int armorSlot, CallbackInfo ci) {
    if (cbui$collected != null) {
      HurtTintModule.Collected collected = cbui$collected;
      cbui$collected = null;
      try {
        collected.cbui$overlay(cbui$red, cbui$green, cbui$blue, cbui$alpha);
      } catch (Throwable error) {
        Cbui.reportOnce("damage tint glint", error);
      }
      return;
    }
    if (!cbui$overlayParked) return;
    cbui$overlayParked = false;
    try {
      ((HurtTintRendererInvoker) renderer).cbui$setBrightness(entity, partialTicks, true);
    } catch (Throwable error) {
      Cbui.reportOnce("damage tint glint", error);
    }
  }
}
