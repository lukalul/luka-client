package dev.customcolors.mixin;

import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Worn armor: the custom item texture for the armor piece being drawn. */
@Mixin(LayerArmorBase.class)
public abstract class CcArmorLayerCitMixin {
    @ModifyVariable(method = "renderLayer", at = @At(value = "STORE", ordinal = 0), require = 0)
    private ItemStack customcolors$armorStack(ItemStack stack) {
        CustomItems.armorStack(stack);
        return stack;
    }

    @Inject(method = "renderLayer", at = @At("RETURN"), require = 0)
    private void customcolors$armorDone(CallbackInfo ci) {
        CustomItems.armorStack(null);
    }

    @Inject(method = "getArmorResource(Lnet/minecraft/item/ItemArmor;ZLjava/lang/String;)Lnet/minecraft/util/ResourceLocation;",
        at = @At("RETURN"), cancellable = true, require = 0)
    private void customcolors$armorTexture(ItemArmor armor, boolean legs, String overlay, CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation swap = CustomItems.armor(cir.getReturnValue());
        if (swap != cir.getReturnValue()) {
            cir.setReturnValue(swap);
        }
    }
}
