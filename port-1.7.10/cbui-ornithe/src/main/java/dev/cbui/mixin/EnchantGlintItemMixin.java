package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.enchantglint.EnchantGlintModule;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** Enchantment Glint: colour and speed of the shine on dropped items and in menus. */
@Mixin(RenderItem.class)
public abstract class EnchantGlintItemMixin {
  @WrapOperation(method = "renderDroppedItem", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V", ordinal = 0), slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/RenderItem;RES_ITEM_GLINT:Lnet/minecraft/util/ResourceLocation;")),
      require = 0)
  private void cbui$droppedColour(float red, float green, float blue, float alpha, Operation<Void> original) {
    int usual = 0xFF000000 | Math.round(red * 255F) << 16 | Math.round(green * 255F) << 8 | Math.round(blue * 255F);
    int tint = EnchantGlintModule.colour(usual, 0.76F);
    if (tint == usual) original.call(red, green, blue, alpha);
    else original.call((tint >> 16 & 255) / 255F, (tint >> 8 & 255) / 255F, (tint & 255) / 255F, alpha);
  }

  @WrapOperation(method = "renderItemAndEffectIntoGUI(Lnet/minecraft/client/gui/FontRenderer;Lnet/minecraft/client/renderer/texture/TextureManager;Lnet/minecraft/item/ItemStack;II)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V", ordinal = 0), slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/RenderItem;RES_ITEM_GLINT:Lnet/minecraft/util/ResourceLocation;")),
      require = 0)
  private void cbui$menuColour(float red, float green, float blue, float alpha, Operation<Void> original) {
    int usual = 0xFF000000 | Math.round(red * 255F) << 16 | Math.round(green * 255F) << 8 | Math.round(blue * 255F);
    int tint = EnchantGlintModule.colour(usual, 1F);
    if (tint == usual) original.call(red, green, blue, alpha);
    else original.call((tint >> 16 & 255) / 255F, (tint >> 8 & 255) / 255F, (tint & 255) / 255F, alpha);
  }

  @ModifyExpressionValue(method = {"renderDroppedItem", "renderGlint"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getSystemTime()J"), require = 0)
  private long cbui$glintSpeed(long now) {
    return EnchantGlintModule.clock(now);
  }
}
