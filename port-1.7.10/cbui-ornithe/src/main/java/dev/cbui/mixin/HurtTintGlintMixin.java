package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cbui.Cbui;
import dev.cbui.feature.hurttint.HurtTintModule;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * DamageTint "Hide armour glint on hit": an armour pass answers 15 in its low bits when the piece shines. While the hurt
 * colour shows the answer becomes 1 (armour without a shine); the bits above (dyed leather) stay.
 */
@Mixin(RendererLivingEntity.class)
public abstract class HurtTintGlintMixin {
  @ModifyExpressionValue(method = "doRender(Lnet/minecraft/entity/EntityLivingBase;DDDFF)V",
      at = @At(value = "INVOKE",
          target = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;shouldRenderPass(Lnet/minecraft/entity/EntityLivingBase;IF)I"),
      require = 0)
  private int cbui$glintShown(int pass, @Local(argsOnly = true) EntityLivingBase entity,
      @Local(argsOnly = true, ordinal = 1) float partialTicks) {
    if (pass < 0 || (pass & 15) != 15) return pass;
    try {
      return HurtTintModule.hidesGlint(entity, partialTicks) ? pass & ~15 | 1 : pass;
    } catch (Throwable error) {
      Cbui.reportOnce("damage tint glint", error);
      return pass;
    }
  }
}
