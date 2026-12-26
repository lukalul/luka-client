package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cbui.feature.enchantglint.EnchantGlintModule;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Enchantment Glint: colour and speed of the game's own shine on items. */
@Mixin(RenderItem.class)
public abstract class EnchantGlintItemMixin {
  @ModifyExpressionValue(method = "renderEffect", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getSystemTime()J"), require = 0)
  private long cbui$glintSpeed(long now) {
    return EnchantGlintModule.clock(now);
  }

  @ModifyArg(method = "renderEffect", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/entity/RenderItem;renderModel(Lnet/minecraft/client/resources/model/IBakedModel;I)V"), index = 1, require = 0)
  private int cbui$glintColour(int usual) {
    return EnchantGlintModule.colour(usual, 1F);
  }
}
