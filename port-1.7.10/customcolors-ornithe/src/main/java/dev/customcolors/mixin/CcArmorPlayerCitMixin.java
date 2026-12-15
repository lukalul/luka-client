package dev.customcolors.mixin;

import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Worn armor on players: remembers the piece being drawn for the armor texture lookup. */
@Mixin(RenderPlayer.class)
public abstract class CcArmorPlayerCitMixin {
    @ModifyVariable(method = "shouldRenderPass(Lnet/minecraft/client/entity/AbstractClientPlayer;IF)I",
        at = @At(value = "STORE", ordinal = 0), require = 0)
    private ItemStack customcolors$armorStack(ItemStack stack) {
        CustomItems.armorStack(stack);
        return stack;
    }

    @Inject(method = "shouldRenderPass(Lnet/minecraft/client/entity/AbstractClientPlayer;IF)I", at = @At("RETURN"), require = 0)
    private void customcolors$armorDone(CallbackInfoReturnable<Integer> cir) {
        CustomItems.armorStack(null);
    }
}
