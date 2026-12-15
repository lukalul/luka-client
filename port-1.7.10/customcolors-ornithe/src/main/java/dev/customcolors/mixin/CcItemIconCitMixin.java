package dev.customcolors.mixin;

import dev.customcolors.cit.CustomItems;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Item icons (inventory, hand, dropped, item frames): the custom item texture for the stack. */
@Mixin(Item.class)
public abstract class CcItemIconCitMixin {
    @Inject(method = "getIconIndex(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/util/IIcon;", at = @At("RETURN"),
        cancellable = true, require = 0)
    private void customcolors$citIcon(ItemStack stack, CallbackInfoReturnable<IIcon> cir) {
        IIcon original = cir.getReturnValue();
        IIcon icon = CustomItems.icon(stack, original);
        if (icon != original) {
            cir.setReturnValue(icon);
        }
    }
}
