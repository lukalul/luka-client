package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.enchantglint.EnchantGlintModule;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Enchantment Glint: colour and speed of the shine on armour. */
@Mixin(LayerArmorBase.class)
public abstract class EnchantGlintArmorMixin {
  @WrapOperation(method = "renderGlint", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;color(FFFF)V", ordinal = 1), require = 0)
  private void cbui$glintColour(float red, float green, float blue, float alpha, Operation<Void> original) {
    int usual = 0xFF000000 | Math.round(red * 255F) << 16 | Math.round(green * 255F) << 8 | Math.round(blue * 255F);
    int tint = EnchantGlintModule.colour(usual, 0.76F);
    if (tint == usual) original.call(red, green, blue, alpha);
    else original.call((tint >> 16 & 255) / 255F, (tint >> 8 & 255) / 255F, (tint & 255) / 255F, alpha);
  }

  @ModifyArg(method = "renderGlint", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V"), index = 1, require = 0)
  private float cbui$glintSpeed(float way) {
    return EnchantGlintModule.moved(way);
  }
}
