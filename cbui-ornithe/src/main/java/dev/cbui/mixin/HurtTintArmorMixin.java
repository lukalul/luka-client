package dev.cbui.mixin;

import dev.cbui.feature.hurttint.HurtTintModule;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * DamageTint "Tint armour too": the armour layer answers that it combines textures, so RendererLivingEntity.renderLayers
 * sets the hurt overlay (the module's colour, or the game's red) for it as it does for the body.
 */
@Mixin(LayerArmorBase.class)
public abstract class HurtTintArmorMixin {
  @Inject(method = "shouldCombineTextures", at = @At("RETURN"), cancellable = true, require = 0)
  private void cbui$tintArmour(CallbackInfoReturnable<Boolean> cir) {
    if (!cir.getReturnValueZ() && HurtTintModule.tintArmour()) cir.setReturnValue(true);
  }
}
