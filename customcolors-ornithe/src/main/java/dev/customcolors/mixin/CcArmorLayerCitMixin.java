package dev.customcolors.mixin;

import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    /**
     * The texture is swapped where it is bound, not where it is looked up: a performance mod in the pack keeps the
     * looked-up armor texture per material, so a swap in the lookup would only count the first time.
     */
    @ModifyArg(method = "renderLayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/RendererLivingEntity;bindTexture(Lnet/minecraft/util/ResourceLocation;)V"),
        require = 0)
    private ResourceLocation customcolors$armorTexture(ResourceLocation loc) {
        return CustomItems.armor(loc);
    }
}
