package dev.customcolors.mixin;

import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Worn armor on zombies, skeletons and other bipeds, and the armor texture lookup every armor draw goes through. */
@Mixin(RenderBiped.class)
public abstract class CcArmorBipedCitMixin {
    @ModifyVariable(method = "shouldRenderPass(Lnet/minecraft/entity/EntityLiving;IF)I", at = @At(value = "STORE", ordinal = 0),
        require = 0)
    private ItemStack customcolors$armorStack(ItemStack stack) {
        CustomItems.armorStack(stack);
        return stack;
    }

    @Inject(method = "shouldRenderPass(Lnet/minecraft/entity/EntityLiving;IF)I", at = @At("RETURN"), require = 0)
    private void customcolors$armorDone(CallbackInfoReturnable<Integer> cir) {
        CustomItems.armorStack(null);
    }

    @Inject(method = "m_87412186(Lnet/minecraft/item/ItemArmor;ILjava/lang/String;)Lnet/minecraft/util/ResourceLocation;",
        at = @At("RETURN"), cancellable = true, require = 0)
    private static void customcolors$armorTexture(ItemArmor armor, int slot, String overlay,
            CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation swap = CustomItems.armor(cir.getReturnValue());
        if (swap != cir.getReturnValue()) {
            cir.setReturnValue(swap);
        }
    }
}
