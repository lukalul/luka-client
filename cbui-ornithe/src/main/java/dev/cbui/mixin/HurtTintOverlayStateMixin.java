package dev.cbui.mixin;

import dev.cbui.feature.hurttint.HurtTintModule;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Remembers whether the hurt or flash overlay is set up, so the armour glint knows whether to step out of it. */
@Mixin(RendererLivingEntity.class)
public abstract class HurtTintOverlayStateMixin {
  @Inject(method = "setBrightness", at = @At("RETURN"), require = 0)
  private void cbui$overlaySet(CallbackInfoReturnable<Boolean> cir) {
    if (cir.getReturnValueZ()) HurtTintModule.overlayOn = true;
  }

  @Inject(method = "unsetBrightness", at = @At("HEAD"), require = 0)
  private void cbui$overlayUnset(CallbackInfo ci) {
    HurtTintModule.overlayOn = false;
  }
}
