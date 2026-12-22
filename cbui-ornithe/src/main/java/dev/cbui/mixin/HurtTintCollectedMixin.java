package dev.cbui.mixin;

import dev.cbui.feature.hurttint.HurtTintModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remembers the hurt overlay set on the mob being collected, so the armour glint can step out of it (see HurtTintGlintMixin). */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.impl.render.entity.instancing.EntityCapture", remap = false)
public abstract class HurtTintCollectedMixin implements HurtTintModule.Collected {
  @Shadow public abstract void setOverlayColor(float red, float green, float blue, float alpha);

  @Inject(method = "setOverlayColor", at = @At("HEAD"), require = 0)
  private void cbui$overlaySet(float red, float green, float blue, float alpha, CallbackInfo ci) {
    HurtTintModule.collected = alpha == 0F ? null : this;
    HurtTintModule.overlayRed = red;
    HurtTintModule.overlayGreen = green;
    HurtTintModule.overlayBlue = blue;
    HurtTintModule.overlayAlpha = alpha;
  }

  @Override
  public void cbui$overlay(float red, float green, float blue, float alpha) {
    setOverlayColor(red, green, blue, alpha);
  }
}
